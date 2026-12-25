//! The connection to the graphics card.

use std::fmt::{Display, Write};
use std::pin::pin;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::task::{Context, Poll, Waker};

use wgpu::hal::api::Vulkan;
use wgpu::{Adapter, Backends, Device, Features, Instance, InstanceFlags, Limits, Queue};

use crate::messages::{Messages, Severity};

/// Without these, the game can't be drawn. Every graphics card with a current Vulkan driver has them.
const NEEDED: Features =
    Features::PASSTHROUGH_SHADERS.union(Features::UNRESTRICTED_BYTES_PER_ROW).union(Features::INDIRECT_FIRST_INSTANCE);

/// Used where the graphics card has them.
const WANTED: Features = Features::TIMESTAMP_QUERY
    .union(Features::TIMESTAMP_QUERY_INSIDE_ENCODERS)
    .union(Features::TIMESTAMP_QUERY_INSIDE_PASSES)
    .union(Features::POLYGON_MODE_LINE)
    .union(Features::IMMEDIATES)
    .union(Features::MULTI_DRAW_INDIRECT_COUNT)
    .union(Features::TEXTURE_ADAPTER_SPECIFIC_FORMAT_FEATURES)
    .union(Features::TEXTURE_FORMAT_16BIT_NORM)
    .union(Features::FLOAT32_FILTERABLE)
    .union(Features::FLOAT32_BLENDABLE)
    .union(Features::DEPTH32FLOAT_STENCIL8)
    .union(Features::RG11B10UFLOAT_RENDERABLE);

#[derive(Debug, Clone, Copy, Default)]
pub struct Options {
    /// Give things their names in tools like RenderDoc, and use the Vulkan validation layer if it's installed.
    pub debug: bool,
    /// Also accept drivers that draw with the processor.
    pub allow_software: bool,
    /// Tell regularly where the graphics card spends its time.
    pub profile: bool,
    /// Look for things that are missing because they were thought to be hidden.
    pub check: bool,
    /// Always leave out what is hidden, even if there is nothing to gain. For tests.
    pub eager: bool,
}

/// Why the renderer can't be used on this computer. The game then uses one of its own.
#[derive(Debug, thiserror::Error)]
pub enum OpenError {
    #[error("no graphics card with a Vulkan driver was found ({0})")]
    NoVulkan(String),
    #[error("the driver of {card} doesn't have: {missing}")]
    MissingFeatures { card: String, missing: String },
    #[error("the graphics card can't be used: {0}")]
    Refused(String),
}

pub struct Gpu {
    pub instance: Instance,
    pub adapter: Adapter,
    pub device: Device,
    pub queue: Queue,
    pub limits: Limits,
    pub debug: bool,
    pub is_eager: bool,
    /// The names of passes are of use to somebody.
    needs_names: bool,
    pub messages: Arc<Messages>,
    lost: Arc<AtomicBool>,
}

/// wgpu can also run in browsers, so it answers in futures. Outside of them, the answers are there at once.
pub fn answer<T>(future: impl Future<Output = T>) -> T {
    match pin!(future).poll(&mut Context::from_waker(Waker::noop())) {
        Poll::Ready(value) => value,
        Poll::Pending => unreachable!("wgpu answers at once"),
    }
}

impl Gpu {
    pub fn open(options: Options, messages: Arc<Messages>) -> Result<Self, OpenError> {
        // Without any flags, wgpu doesn't check the contents of buffers with drawing commands on the graphics card.
        let flags =
            if options.debug { InstanceFlags::DEBUG | InstanceFlags::VALIDATION } else { InstanceFlags::empty() };
        let instance = Instance::new(wgpu::InstanceDescriptor {
            backends: Backends::VULKAN,
            flags,
            ..wgpu::InstanceDescriptor::new_without_display_handle()
        });
        let adapter = answer(instance.request_adapter(&wgpu::RequestAdapterOptions {
            power_preference: wgpu::PowerPreference::HighPerformance,
            ..Default::default()
        }))
        .map_err(|error| OpenError::NoVulkan(error.to_string()))?;
        let info = adapter.get_info();
        if info.device_type == wgpu::DeviceType::Cpu && !options.allow_software {
            return Err(OpenError::NoVulkan(format!("only {}, which draws with the processor", info.name)));
        }

        let missing = NEEDED.difference(adapter.features());
        if !missing.is_empty() {
            return Err(OpenError::MissingFeatures { card: info.name, missing: missing.to_string() });
        }
        let limits = adapter.limits();
        let counting = if options.profile { Features::PIPELINE_STATISTICS_QUERY } else { Features::empty() };
        let (device, queue) = answer(adapter.request_device(&wgpu::DeviceDescriptor {
            label: Some("Potent Client"),
            required_features: NEEDED | adapter.features() & (WANTED | counting),
            required_limits: limits.clone(),
            ..Default::default()
        }))
        .map_err(|error| OpenError::Refused(error.to_string()))?;

        let reported = messages.clone();
        device.on_uncaptured_error(Arc::new(move |error: wgpu::Error| {
            reported.add(Severity::Error, error.to_string());
        }));
        let lost = Arc::new(AtomicBool::new(false));
        let (is_lost, reported) = (lost.clone(), messages.clone());
        device.set_device_lost_callback(move |reason, message| {
            if reason != wgpu::DeviceLostReason::Destroyed {
                reported.add(Severity::Error, format!("The graphics card was lost: {message}"));
                is_lost.store(true, Ordering::Release);
            }
        });
        let needs_names = options.debug || options.profile;
        let (debug, is_eager) = (options.debug, options.eager || options.check);
        Ok(Self { instance, adapter, device, queue, limits, debug, is_eager, needs_names, messages, lost })
    }

    pub fn has(&self, features: Features) -> bool {
        self.device.features().contains(features)
    }

    /// Whether the graphics card stopped working, for example because its driver crashed.
    pub fn is_lost(&self) -> bool {
        self.lost.load(Ordering::Acquire)
    }

    /// What the game wants to know about the graphics card, one `name=value` per line. `WgpuDevice.java` reads it.
    pub fn describe(&self) -> String {
        let info = self.adapter.get_info();
        let mut lines = String::new();
        let mut line = |name: &str, value: &dyn Display| {
            let _ = writeln!(lines, "{name}={value}");
        };
        let mut version = String::new();
        // SAFETY: These only read what the driver said when the connection was made.
        if let Some(adapter) = unsafe { self.adapter.as_hal::<Vulkan>() } {
            let properties = adapter.physical_device_capabilities().properties();
            let api = properties.api_version;
            version = format!("{}.{}.{} ", api >> 22 & 0x7f, api >> 12 & 0x3ff, api & 0xfff);
            line("max_indirect_draws", &properties.limits.max_draw_indirect_count.min(i32::MAX as u32));
        }
        // SAFETY: As above.
        if let Some(device) = unsafe { self.device.as_hal::<Vulkan>() } {
            let names: Vec<_> = device.enabled_device_extensions().iter().map(|name| name.to_string_lossy()).collect();
            line("extensions", &names.join(","));
        }
        line("name", &info.name);
        line("vendor", &info.vendor);
        line("driver", &format_args!("{version}{} {}", info.driver, info.driver_info));
        let kind = match info.device_type {
            wgpu::DeviceType::Other => "OTHER",
            wgpu::DeviceType::IntegratedGpu => "INTEGRATED",
            wgpu::DeviceType::DiscreteGpu => "DISCRETE",
            wgpu::DeviceType::VirtualGpu => "VIRTUAL",
            wgpu::DeviceType::Cpu => "CPU",
        };
        line("type", &kind);
        line("timestamp_period", &self.queue.get_timestamp_period());
        // wgpu's own limit, which every graphics card reaches.
        line("max_anisotropy", &16);
        line("uniform_alignment", &self.limits.min_uniform_buffer_offset_alignment);
        line("max_texture_size", &self.limits.max_texture_dimension_2d);
        line("max_buffer_size", &self.limits.max_buffer_size);
        // Texel buffers become storage buffers. The biggest texels that the game uses have 16 bytes.
        line("max_texels", &(self.limits.max_storage_buffer_binding_size / 16).min(i32::MAX as _));
        line("wireframe", &self.has(Features::POLYGON_MODE_LINE));
        line("culling", &crate::culling::is_possible(self));
        line("debug", &self.needs_names);
        lines
    }

    /// The label if labels are of use to somebody.
    pub fn label<'a>(&self, label: &'a str) -> Option<&'a str> {
        (self.debug && !label.is_empty()).then_some(label)
    }

    /// Runs something that creates a thing, and returns what wgpu has to say against it.
    pub fn checked<T>(&self, create: impl FnOnce() -> T) -> Result<T, String> {
        let scopes = [wgpu::ErrorFilter::Validation, wgpu::ErrorFilter::OutOfMemory, wgpu::ErrorFilter::Internal]
            .map(|filter| self.device.push_error_scope(filter));
        let value = create();
        let mut problem = None;
        for scope in scopes.into_iter().rev() {
            problem = answer(scope.pop()).or(problem);
        }
        match problem {
            None => Ok(value),
            Some(error) => Err(error.to_string()),
        }
    }
}
