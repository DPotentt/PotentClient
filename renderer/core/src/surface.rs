//! The window that the game is shown in.

use std::ffi::{c_ulong, c_void};
use std::num::NonZeroIsize;
use std::ptr::NonNull;

use wgpu::rwh::{
    RawDisplayHandle, RawWindowHandle, WaylandDisplayHandle, WaylandWindowHandle, Win32WindowHandle,
    WindowsDisplayHandle, XlibDisplayHandle, XlibWindowHandle,
};
use wgpu::{CurrentSurfaceTexture, PresentMode, SurfaceTexture, TextureFormat};

use crate::gpu::Gpu;
use crate::handles::Named;

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum SurfaceError {
    /// The game can go on after it has configured the surface again.
    #[error("{0}")]
    Outdated(String),
    #[error("the window can't be used: {0}")]
    Unusable(String),
}

/// Which window it is, as the window library names it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Window {
    /// There is none, as in tests without a screen.
    None,
    X11 {
        display: *mut c_void,
        window: u64,
    },
    Wayland {
        display: *mut c_void,
        surface: *mut c_void,
    },
    Windows {
        window: isize,
        instance: isize,
    },
}

struct Shown {
    raw: wgpu::Surface<'static>,
    format: TextureFormat,
    modes: Vec<PresentMode>,
    /// The picture that is drawn next. It's there between acquiring and presenting.
    current: Option<SurfaceTexture>,
}

pub struct Surface {
    shown: Option<Shown>,
}

impl Named for Surface {
    const NAME: &'static str = "window";
}

impl Surface {
    /// # Safety
    ///
    /// The window has to exist until the surface is destroyed.
    pub unsafe fn new(gpu: &Gpu, window: Window) -> Result<Self, SurfaceError> {
        let unusable = |text: &str| SurfaceError::Unusable(text.to_owned());
        let handles: (RawDisplayHandle, RawWindowHandle) = match window {
            Window::None => return Ok(Self { shown: None }),
            Window::X11 { display, window } => {
                let screen = 0;
                let display = XlibDisplayHandle::new(NonNull::new(display), screen);
                (display.into(), XlibWindowHandle::new(window as c_ulong).into())
            }
            Window::Wayland { display, surface } => {
                let display = NonNull::new(display).ok_or_else(|| unusable("it has no display"))?;
                let surface = NonNull::new(surface).ok_or_else(|| unusable("it has no surface"))?;
                (WaylandDisplayHandle::new(display).into(), WaylandWindowHandle::new(surface).into())
            }
            Window::Windows { window, instance } => {
                let window = NonZeroIsize::new(window).ok_or_else(|| unusable("it has no handle"))?;
                let mut window = Win32WindowHandle::new(window);
                window.hinstance = NonZeroIsize::new(instance);
                (WindowsDisplayHandle::new().into(), window.into())
            }
        };
        let target =
            wgpu::SurfaceTargetUnsafe::RawHandle { raw_display_handle: Some(handles.0), raw_window_handle: handles.1 };
        // SAFETY: The caller makes sure that the window exists for long enough.
        let raw = unsafe { gpu.instance.create_surface_unsafe(target) };
        let raw = raw.map_err(|error| SurfaceError::Unusable(error.to_string()))?;
        let abilities = raw.get_capabilities(&gpu.adapter);
        // The game's colors are ready for the screen as they are.
        let format = abilities
            .formats
            .iter()
            .copied()
            .find(|format| matches!(format, TextureFormat::Bgra8Unorm | TextureFormat::Rgba8Unorm))
            .ok_or_else(|| unusable("the graphics card can't show a picture in it"))?;
        Ok(Self { shown: Some(Shown { raw, format, modes: abilities.present_modes, current: None }) })
    }

    /// Which ways of waiting for the screen are possible.
    pub fn supports(&self, mode: PresentMode) -> bool {
        self.shown.as_ref().is_none_or(|shown| shown.modes.contains(&mode))
    }

    pub fn configure(&mut self, gpu: &Gpu, width: u32, height: u32, mode: PresentMode) -> Result<(), SurfaceError> {
        let Some(shown) = &mut self.shown else {
            return Ok(());
        };
        shown.current = None;
        let limit = gpu.limits.max_texture_dimension_2d;
        if width == 0 || height == 0 || width > limit || height > limit {
            return Err(SurfaceError::Outdated(format!("a window can't be {width} x {height} pixels big")));
        }
        gpu.checked(|| {
            shown.raw.configure(
                &gpu.device,
                &wgpu::SurfaceConfiguration {
                    usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
                    format: shown.format,
                    color_space: Default::default(),
                    width,
                    height,
                    present_mode: mode,
                    // Three pictures, as with the game's own renderers.
                    desired_maximum_frame_latency: 2,
                    alpha_mode: wgpu::CompositeAlphaMode::Auto,
                    view_formats: Vec::new(),
                },
            );
        })
        .map_err(SurfaceError::Outdated)
    }

    /// Gets the next picture to draw. Returns whether the surface still fits the window perfectly.
    pub fn acquire(&mut self) -> Result<bool, SurfaceError> {
        let Some(shown) = &mut self.shown else {
            return Ok(true);
        };
        let outdated = |text: &str| Err(SurfaceError::Outdated(text.to_owned()));
        let (picture, fits) = match shown.raw.get_current_texture() {
            CurrentSurfaceTexture::Success(picture) => (picture, true),
            CurrentSurfaceTexture::Suboptimal(picture) => (picture, false),
            CurrentSurfaceTexture::Timeout => return outdated("the window didn't have a free picture for a long time"),
            CurrentSurfaceTexture::Occluded => return outdated("the window can't be seen"),
            CurrentSurfaceTexture::Outdated => return outdated("the window has changed"),
            CurrentSurfaceTexture::Lost => return outdated("the connection to the window was lost"),
            CurrentSurfaceTexture::Validation => return outdated("the window wasn't configured"),
        };
        shown.current = Some(picture);
        Ok(fits)
    }

    pub fn current(&self) -> Option<&wgpu::Texture> {
        Some(&self.shown.as_ref()?.current.as_ref()?.texture)
    }

    /// Shows the picture that was drawn since the last call to [`Self::acquire`].
    pub fn present(&mut self, gpu: &Gpu) {
        if let Some(picture) = self.shown.as_mut().and_then(|shown| shown.current.take()) {
            gpu.queue.present(picture);
        }
    }
}
