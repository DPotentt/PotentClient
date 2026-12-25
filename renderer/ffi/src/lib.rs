//! The functions that the client mod calls. The other side is `RendererLibrary.java`.
//!
//! Errors are always told in the same way: a function returns a value that means "failed" (0, unless its comment
//! says otherwise), and [`potent_failure`] tells the reason if it's called on the same thread right after that.
//!
//! # Safety
//!
//! All functions expect that `renderer` comes from [`potent_open`] and wasn't closed yet, and that addresses lead to
//! as much memory as the number after them says.
#![allow(clippy::missing_safety_doc, clippy::too_many_arguments)]

mod failure;
mod terrain;

use std::borrow::Cow;
use std::sync::{Arc, Mutex, Once, PoisonError, Weak};
use std::time::Duration;

use potent_renderer::constants::{ADDRESS_MODES, FILTER_MODES, Named, PRESENT_MODES};
use potent_renderer::gpu::Options;
use potent_renderer::handles::Handle;
use potent_renderer::messages::{Messages, Severity};
use potent_renderer::queries::Queries;
use potent_renderer::renderer::Renderer;
use potent_renderer::resources::{Buffer, Sampler, SamplerOptions, Texture, TextureSize, View};
use potent_renderer::surface::{Surface, Window};

use failure::{Failure, Kind, run};

/// wgpu makes many short lists in every frame, and the C library takes several times as long for that.
#[global_allocator]
static MEMORY: mimalloc::MiMalloc = mimalloc::MiMalloc;

/// Goes up when anything changes that both sides have to agree on.
const VERSION: u32 = 4;

/// The value of a time that isn't known yet.
const NO_TIME: u64 = u64::MAX;

fn unknown(text: &str) -> Failure {
    Failure::new(Kind::Failed, text)
}

unsafe fn open<'a>(renderer: *const Renderer) -> Result<&'a Renderer, Failure> {
    // SAFETY: The caller promises that it's one from `potent_open`, or it's null.
    unsafe { renderer.as_ref() }.ok_or_else(|| unknown("the renderer is closed"))
}

unsafe fn text<'a>(address: *const u8, length: u32) -> Cow<'a, str> {
    if address.is_null() {
        return Cow::Borrowed("");
    }
    // SAFETY: The caller promises that there are this many bytes.
    String::from_utf8_lossy(unsafe { std::slice::from_raw_parts(address, length as usize) })
}

/// Writes as much of the text as there is room for, and returns the number of bytes.
unsafe fn answer(text: &str, target: *mut u8, capacity: u32) -> u32 {
    let mut length = text.len().min(capacity as usize);
    while !text.is_char_boundary(length) {
        length -= 1;
    }
    // SAFETY: The caller promises that there is this much room.
    unsafe { target.copy_from_nonoverlapping(text.as_ptr(), length) };
    length as u32
}

fn constant<T: Copy>(constants: &[Named<T>], position: u32) -> Result<T, Failure> {
    let constant = constants.get(position as usize);
    constant.map(|(_, value)| *value).ok_or_else(|| unknown("the game uses a constant that the renderer doesn't know"))
}

#[unsafe(no_mangle)]
pub extern "C" fn potent_version() -> u32 {
    VERSION
}

/// Connects to the graphics card. Bit 0: names and checks for people who look for mistakes. Bit 1: also accept
/// drivers that draw with the processor. Bit 2: tell regularly where the graphics card spends its time. Bit 3: look for
/// things that are missing because they were thought to be hidden. Bit 4: always leave out what is hidden, even if there
/// is nothing to gain.
#[unsafe(no_mangle)]
pub extern "C" fn potent_open(options: u32) -> *const Renderer {
    run(std::ptr::null(), || {
        let messages = Arc::new(Messages::default());
        collect_log(&messages);
        let has = |bit: u32| options & 1 << bit != 0;
        let options = Options { debug: has(0), allow_software: has(1), profile: has(2), check: has(3), eager: has(4) };
        Ok(Box::into_raw(Box::new(Renderer::open(options, messages)?)).cast_const())
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_close(renderer: *const Renderer) {
    run((), || {
        // SAFETY: The caller promises that it's one from `potent_open`, which isn't used any more.
        drop(unsafe { Box::from_raw(renderer.cast_mut()) });
        Ok(())
    });
}

/// Writes what went wrong last on this thread. Returns the kind in the upper and the length in the lower half.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_failure(target: *mut u8, capacity: u32) -> u64 {
    let failure = failure::last().unwrap_or_else(|| unknown("there is no reason"));
    // SAFETY: As promised by the caller.
    u64::from(failure.kind as u32) << 32 | u64::from(unsafe { answer(&failure.text, target, capacity) })
}

/// Writes the next message for the game's log. Returns how serious it is (1 to 3) in the upper and the length in the
/// lower half, or 0 if there is no message.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_message(renderer: *const Renderer, target: *mut u8, capacity: u32) -> u64 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let messages = &unsafe { open(renderer) }?.gpu.messages;
        let Some((severity, text)) = messages.any().then(|| messages.next()).flatten() else {
            return Ok(0);
        };
        let severity: u64 = match severity {
            Severity::Info => 1,
            Severity::Warning => 2,
            Severity::Error => 3,
        };
        // SAFETY: As promised by the caller.
        Ok(severity << 32 | u64::from(unsafe { answer(&text, target, capacity) }))
    })
}

/// Writes what the game wants to know about the graphics card, one `name=value` per line. Returns the length.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_describe(renderer: *const Renderer, target: *mut u8, capacity: u32) -> u32 {
    // SAFETY: As promised by the caller.
    run(0, || Ok(unsafe { answer(&open(renderer)?.gpu.describe(), target, capacity) }))
}

/// Returns the handle. If the processor can see the buffer, `memory` gets its address.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_buffer(
    renderer: *const Renderer,
    usage: u32,
    size: u64,
    label: *const u8,
    label_length: u32,
    memory: *mut *mut u8,
) -> u64 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let (renderer, label) = unsafe { (open(renderer)?, text(label, label_length)) };
        renderer.with_tables(|gpu, tables| {
            let buffer = Buffer::new(gpu, usage, size, &label)?;
            if let Some(address) = buffer.memory {
                // SAFETY: As promised by the caller.
                unsafe { memory.write(address.as_ptr()) };
            }
            Ok(tables.buffers.insert(buffer).bits())
        })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_texture(
    renderer: *const Renderer,
    usage: u32,
    format: u32,
    width: u32,
    height: u32,
    layers: u32,
    mips: u32,
    label: *const u8,
    label_length: u32,
) -> u64 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let (renderer, label) = unsafe { (open(renderer)?, text(label, label_length)) };
        renderer.with_tables(|gpu, tables| {
            let texture = Texture::new(gpu, usage, format, TextureSize { width, height, layers, mips }, &label)?;
            Ok(tables.textures.insert(texture).bits())
        })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_view(renderer: *const Renderer, texture: u64, first_mip: u32, mips: u32) -> u64 {
    run(0, || {
        // SAFETY: As promised by the caller.
        unsafe { open(renderer) }?.with_tables(|gpu, tables| {
            let texture =
                tables.textures.get(Handle::from_bits(texture)).map_err(|error| unknown(&error.to_string()))?;
            let view = View::new(gpu, texture, first_mip, mips)?;
            Ok(tables.views.insert(view).bits())
        })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_sampler(
    renderer: *const Renderer,
    address_u: u32,
    address_v: u32,
    min: u32,
    mag: u32,
    anisotropy: u32,
    max_lod: f32,
) -> u64 {
    run(0, || {
        let options = SamplerOptions {
            address_u: constant(&ADDRESS_MODES, address_u)?,
            address_v: constant(&ADDRESS_MODES, address_v)?,
            min: constant(&FILTER_MODES, min)?,
            mag: constant(&FILTER_MODES, mag)?,
            anisotropy: anisotropy.min(16) as u16,
            max_lod,
        };
        // SAFETY: As promised by the caller.
        unsafe { open(renderer) }?
            .with_tables(|gpu, tables| Ok(tables.samplers.insert(Sampler::new(gpu, options)?).bits()))
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_queries(renderer: *const Renderer, count: u32) -> u64 {
    // SAFETY: As promised by the caller.
    run(0, || {
        unsafe { open(renderer) }?
            .with_tables(|gpu, tables| Ok(tables.queries.insert(Queries::new(gpu, count)?).bits()))
    })
}

/// `data` is what `PipelineWriter.java` writes. May be called on any thread.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_pipeline(renderer: *const Renderer, data: *const u8, length: u64) -> u64 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let (renderer, data) = unsafe { (open(renderer)?, std::slice::from_raw_parts(data, length as usize)) };
        Ok(renderer.create_pipeline(data)?.bits())
    })
}

/// Hands commands to the graphics card. Returns the number of the last submission that it's done with, or -1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_submit(renderer: *const Renderer, commands: *const u32, count: u64) -> i64 {
    run(-1, || {
        // SAFETY: As promised by the caller.
        let (renderer, commands) = unsafe { (open(renderer)?, std::slice::from_raw_parts(commands, count as usize)) };
        Ok(renderer.submit(commands)? as i64)
    })
}

/// Waits until the graphics card is done with a submission, or until the time is over. Returns the number of the last
/// submission that it's done with, or -1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_wait(renderer: *const Renderer, submission: u64, nanoseconds: u64) -> i64 {
    // SAFETY: As promised by the caller.
    run(-1, || Ok(unsafe { open(renderer) }?.wait(submission, Duration::from_nanos(nanoseconds)) as i64))
}

/// Writes the measured times, or -1 where there is none yet. Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_times(
    renderer: *const Renderer,
    queries: u64,
    first: u32,
    count: u32,
    target: *mut u64,
) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let times = unsafe { open(renderer) }?.times(Handle::from_bits(queries), first, count);
        for (index, time) in times.into_iter().enumerate() {
            // SAFETY: As promised by the caller.
            unsafe { target.add(index).write(time.unwrap_or(NO_TIME)) };
        }
        Ok(1)
    })
}

/// The time of the graphics card right now. Waits for it, so this isn't something for every frame.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_time(renderer: *const Renderer) -> u64 {
    // SAFETY: As promised by the caller.
    run(0, || Ok(unsafe { open(renderer) }?.time()?))
}

/// `kind` is 0 for no window at all, 1 for X11 (display, window), 2 for Wayland (display, surface), 3 for Windows
/// (window, instance). The window has to exist until the surface is destroyed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_create_surface(renderer: *const Renderer, kind: u32, first: u64, second: u64) -> u64 {
    run(0, || {
        let address = |number: u64| std::ptr::with_exposed_provenance_mut(number as usize);
        let window = match kind {
            0 => Window::None,
            1 => Window::X11 { display: address(first), window: second },
            2 => Window::Wayland { display: address(first), surface: address(second) },
            3 => Window::Windows { window: first as isize, instance: second as isize },
            _ => return Err(unknown("the renderer doesn't know this kind of window")),
        };
        // SAFETY: As promised by the caller.
        unsafe { open(renderer) }?.with_tables(|gpu, tables| {
            // SAFETY: As promised by the caller.
            Ok(tables.surfaces.insert(unsafe { Surface::new(gpu, window) }?).bits())
        })
    })
}

/// Which of the game's ways to wait for the screen are possible: one bit for each.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_surface_modes(renderer: *const Renderer, surface: u64) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller.
        unsafe {
            with_surface(renderer, surface, |_, surface| {
                let modes = PRESENT_MODES.iter().enumerate();
                Ok(modes.fold(0, |bits, (index, (_, mode))| bits | u32::from(surface.supports(*mode)) << index))
            })
        }
    })
}

/// Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_configure_surface(
    renderer: *const Renderer,
    surface: u64,
    width: u32,
    height: u32,
    mode: u32,
) -> u32 {
    run(0, || {
        let mode = constant(&PRESENT_MODES, mode)?;
        // SAFETY: As promised by the caller.
        unsafe {
            with_surface(renderer, surface, |gpu, surface| {
                surface.configure(gpu, width, height, mode)?;
                Ok(1)
            })
        }
    })
}

/// Gets the next picture of the window. Returns 1 if everything fits, and 2 if the surface should be configured again
/// at the next opportunity.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_acquire(renderer: *const Renderer, surface: u64) -> u32 {
    // SAFETY: As promised by the caller.
    run(0, || unsafe { with_surface(renderer, surface, |_, surface| Ok(if surface.acquire()? { 1 } else { 2 })) })
}

/// Shows what was drawn into the picture. Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_present(renderer: *const Renderer, surface: u64) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller.
        unsafe {
            with_surface(renderer, surface, |gpu, surface| {
                surface.present(gpu);
                Ok(1)
            })
        }
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_destroy_surface(renderer: *const Renderer, surface: u64) {
    run((), || {
        // SAFETY: As promised by the caller.
        let removed = unsafe { open(renderer) }?
            .with_tables(|_, tables| tables.surfaces.remove(Handle::from_bits(surface)).map(drop));
        removed.map_err(|error| unknown(&error.to_string()))
    });
}

unsafe fn with_surface<T>(
    renderer: *const Renderer,
    surface: u64,
    action: impl FnOnce(&potent_renderer::gpu::Gpu, &mut Surface) -> Result<T, Failure>,
) -> Result<T, Failure> {
    // SAFETY: As promised by the caller.
    unsafe { open(renderer) }?.with_tables(|gpu, tables| {
        let surface = tables.surfaces.get_mut(Handle::from_bits(surface));
        action(gpu, surface.map_err(|error| unknown(&error.to_string()))?)
    })
}

/// Where wgpu's warnings go. There is one log for the whole library, but never more than one renderer.
static LOG: Mutex<Weak<Messages>> = Mutex::new(Weak::new());

struct Log;

impl log::Log for Log {
    fn enabled(&self, metadata: &log::Metadata) -> bool {
        metadata.level() <= log::Level::Warn
    }

    fn log(&self, record: &log::Record) {
        if !self.enabled(record.metadata()) {
            return;
        }
        let severity = if record.level() == log::Level::Error { Severity::Error } else { Severity::Warning };
        let messages = LOG.lock().unwrap_or_else(PoisonError::into_inner).upgrade();
        if let Some(messages) = messages {
            messages.add(severity, format!("{}: {}", record.target(), record.args()));
        }
    }

    fn flush(&self) {}
}

fn collect_log(messages: &Arc<Messages>) {
    static START: Once = Once::new();
    *LOG.lock().unwrap_or_else(PoisonError::into_inner) = Arc::downgrade(messages);
    START.call_once(|| {
        if log::set_logger(&Log).is_ok() {
            log::set_max_level(log::LevelFilter::Warn);
        }
    });
}
