//! Buffers, textures, samplers and lists of times on the graphics card.

use std::ptr::NonNull;

use wgpu::hal::{Device as _, api::Vulkan};
use wgpu::{BufferUsages, BufferUses, Extent3d, TextureAspect, TextureUsages, TextureViewDimension};

use crate::constants::FORMATS;
use crate::gpu::Gpu;
use crate::handles::Named;

/// The bits of `GpuBuffer.Usage` in the game.
pub mod buffer_usage {
    pub const MAP_READ: u32 = 1;
    pub const MAP_WRITE: u32 = 2;
    pub const VERTEX: u32 = 32;
    pub const INDEX: u32 = 64;
    pub const UNIFORM: u32 = 128;
    pub const UNIFORM_TEXEL_BUFFER: u32 = 256;
    pub const INDIRECT_PARAMETERS: u32 = 512;
    /// Our own.
    pub const QUERY_RESOLVE: u32 = 1 << 31;
    pub const WRITTEN_BY_SHADERS: u32 = 1 << 30;
}

/// The bits of `GpuTexture.Usage` in the game.
pub mod texture_usage {
    pub const COPY_DST: u32 = 1;
    pub const COPY_SRC: u32 = 2;
    pub const TEXTURE_BINDING: u32 = 4;
    pub const RENDER_ATTACHMENT: u32 = 8;
    pub const CUBEMAP_COMPATIBLE: u32 = 16;
}

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum ResourceError {
    #[error("the graphics card has no memory left")]
    OutOfMemory,
    #[error("{0}")]
    Refused(String),
}

#[derive(Clone)]
pub struct Buffer {
    pub raw: wgpu::Buffer,
    /// What the game asked for. The real buffer is a bit bigger.
    pub size: u64,
    /// Where the processor sees the contents, if it does. That stays the same for as long as the buffer exists.
    pub memory: Option<NonNull<u8>>,
    /// Whether the processor wants to read what the graphics card writes.
    pub is_read: bool,
}

// SAFETY: The address is only handed out. Nothing in here reads or writes through it.
unsafe impl Send for Buffer {}

impl Named for Buffer {
    const NAME: &'static str = "buffer";
}

/// `culling.rs` reads the lists of what is drawn, and where that is.
const FOR_CULLING: (BufferUsages, BufferUses) = (BufferUsages::STORAGE, BufferUses::STORAGE_READ_ONLY);

impl Buffer {
    /// Creates a buffer directly through Vulkan and hands it to wgpu. wgpu alone would neither let the processor
    /// write into a buffer that is in use (the game is careful about that itself), nor leave out clearing it first.
    pub fn new(gpu: &Gpu, usage: u32, size: u64, label: &str) -> Result<Self, ResourceError> {
        let mut usages = BufferUsages::COPY_SRC | BufferUsages::COPY_DST;
        let mut uses = BufferUses::COPY_SRC | BufferUses::COPY_DST;
        for (bit, more_usages, more_uses) in [
            (buffer_usage::MAP_READ, BufferUsages::MAP_READ, BufferUses::MAP_READ),
            (buffer_usage::MAP_WRITE, BufferUsages::MAP_WRITE, BufferUses::MAP_WRITE),
            (buffer_usage::VERTEX, BufferUsages::VERTEX | FOR_CULLING.0, BufferUses::VERTEX | FOR_CULLING.1),
            (buffer_usage::INDEX, BufferUsages::INDEX, BufferUses::INDEX),
            (buffer_usage::UNIFORM, BufferUsages::UNIFORM, BufferUses::UNIFORM),
            (buffer_usage::UNIFORM_TEXEL_BUFFER, BufferUsages::STORAGE, BufferUses::STORAGE_READ_ONLY),
            (
                buffer_usage::INDIRECT_PARAMETERS,
                BufferUsages::INDIRECT | FOR_CULLING.0,
                BufferUses::INDIRECT | FOR_CULLING.1,
            ),
            (buffer_usage::QUERY_RESOLVE, BufferUsages::QUERY_RESOLVE, BufferUses::QUERY_RESOLVE),
            (buffer_usage::WRITTEN_BY_SHADERS, BufferUsages::STORAGE, BufferUses::STORAGE_READ_WRITE),
        ] {
            if usage & bit != 0 {
                usages |= more_usages;
                uses |= more_uses;
            }
        }
        // wgpu copies and binds only whole groups of four bytes.
        let padded = size.max(4).next_multiple_of(4);
        if padded > gpu.limits.max_buffer_size {
            let limit = gpu.limits.max_buffer_size;
            return Err(ResourceError::Refused(format!("a buffer of {size} bytes is too big, {limit} are possible")));
        }

        let problem = |error: wgpu::hal::DeviceError| match error {
            wgpu::hal::DeviceError::OutOfMemory => ResourceError::OutOfMemory,
            other => ResourceError::Refused(other.to_string()),
        };
        let label = gpu.label(label);
        // SAFETY: The device is only used to create the buffer.
        let device = unsafe { gpu.device.as_hal::<Vulkan>() };
        let device = device.ok_or_else(|| ResourceError::Refused("the renderer doesn't use Vulkan".to_owned()))?;
        let descriptor = wgpu::hal::BufferDescriptor {
            label,
            // wgpu lets empty ranges of vertices and indices begin behind the end.
            size: padded + 4,
            usage: uses,
            memory_flags: wgpu::hal::MemoryFlags::PREFER_COHERENT,
        };
        // SAFETY: The size isn't 0 and there is at least one use.
        let (buffer, _) = unsafe { device.create_buffer(&descriptor) }.map_err(problem)?;
        let mut memory = None;
        if usage & (buffer_usage::MAP_READ | buffer_usage::MAP_WRITE) != 0 {
            // SAFETY: The buffer was just created with memory that the processor can see.
            let mapping = unsafe { device.map_buffer(&buffer, 0..padded) }.map_err(problem)?;
            if !mapping.is_coherent {
                let text = "the processor and the graphics card don't see the same memory";
                return Err(ResourceError::Refused(text.to_owned()));
            }
            memory = Some(mapping.ptr);
        }
        drop(device);
        // SAFETY: The buffer belongs to this device and has the size and uses given here. Its contents are undefined
        // until the game writes them, as in the game's own renderers.
        let raw = unsafe {
            gpu.device.create_buffer_from_hal::<Vulkan>(
                buffer,
                &wgpu::BufferDescriptor { label, size: padded, usage: usages, mapped_at_creation: false },
            )
        };
        Ok(Self { raw, size, memory, is_read: usage & buffer_usage::MAP_READ != 0 })
    }
}

#[derive(Clone)]
pub struct Texture {
    pub raw: wgpu::Texture,
    /// How many bytes one pixel has.
    pub pixel_bytes: u32,
}

impl Named for Texture {
    const NAME: &'static str = "texture";
}

#[derive(Debug, Clone, Copy)]
pub struct TextureSize {
    pub width: u32,
    pub height: u32,
    pub layers: u32,
    pub mips: u32,
}

impl Texture {
    pub fn new(gpu: &Gpu, usage: u32, format: u32, size: TextureSize, label: &str) -> Result<Self, ResourceError> {
        let format =
            FORMATS.get(format as usize).and_then(|(name, format)| Some((*name, format.texture?, format.bytes)));
        let Some((name, format, pixel_bytes)) = format else {
            return Err(ResourceError::Refused("textures with this format aren't supported".to_owned()));
        };
        let mut usages = TextureUsages::empty();
        for (bit, more) in [
            (texture_usage::COPY_DST, TextureUsages::COPY_DST),
            (texture_usage::COPY_SRC, TextureUsages::COPY_SRC),
            (texture_usage::TEXTURE_BINDING, TextureUsages::TEXTURE_BINDING),
            (texture_usage::RENDER_ATTACHMENT, TextureUsages::RENDER_ATTACHMENT),
        ] {
            if usage & bit != 0 {
                usages |= more;
            }
        }
        // Reading a texture in a shader is also how it gets onto the screen.
        let features = gpu.adapter.get_texture_format_features(format).allowed_usages;
        usages |= TextureUsages::TEXTURE_BINDING & features;
        if usage & texture_usage::COPY_DST != 0 {
            // Clearing is done by drawing.
            usages |= TextureUsages::RENDER_ATTACHMENT & features;
        }
        let is_cube = usage & texture_usage::CUBEMAP_COMPATIBLE != 0;
        let raw = gpu
            .checked(|| {
                gpu.device.create_texture(&wgpu::TextureDescriptor {
                    label: gpu.label(label),
                    size: Extent3d { width: size.width, height: size.height, depth_or_array_layers: size.layers },
                    mip_level_count: size.mips,
                    sample_count: 1,
                    dimension: wgpu::TextureDimension::D2,
                    format,
                    usage: usages,
                    view_formats: &[],
                    texture_binding_view_dimension: is_cube.then_some(TextureViewDimension::Cube),
                })
            })
            .map_err(|error| ResourceError::Refused(format!("a texture with the format {name}: {error}")))?;
        Ok(Self { raw, pixel_bytes })
    }

    /// The part with the depth, if the texture has one.
    pub fn sampled_aspect(&self) -> TextureAspect {
        if self.raw.format().has_depth_aspect() { TextureAspect::DepthOnly } else { TextureAspect::All }
    }
}

/// One level of a texture's first layer, to draw into.
pub fn target(texture: &wgpu::Texture, mip: u32) -> wgpu::TextureView {
    texture.create_view(&wgpu::TextureViewDescriptor {
        dimension: Some(TextureViewDimension::D2),
        base_mip_level: mip,
        mip_level_count: Some(1),
        array_layer_count: Some(1),
        ..Default::default()
    })
}

/// Some levels of a texture.
pub struct View {
    pub texture: wgpu::Texture,
    /// To read from in shaders.
    pub sampled: wgpu::TextureView,
    /// The first level, to draw into. Only there if that is possible.
    pub target: Option<wgpu::TextureView>,
    pub format: wgpu::TextureFormat,
    pub width: u32,
    pub height: u32,
}

impl Named for View {
    const NAME: &'static str = "view of a texture";
}

impl View {
    pub fn new(gpu: &Gpu, texture: &Texture, first_mip: u32, mips: u32) -> Result<Self, ResourceError> {
        let raw = &texture.raw;
        let is_cube = raw.depth_or_array_layers() == 6;
        gpu.checked(|| Self {
            texture: raw.clone(),
            sampled: raw.create_view(&wgpu::TextureViewDescriptor {
                dimension: Some(if is_cube { TextureViewDimension::Cube } else { TextureViewDimension::D2 }),
                aspect: texture.sampled_aspect(),
                base_mip_level: first_mip,
                mip_level_count: Some(mips),
                ..Default::default()
            }),
            target: raw.usage().contains(TextureUsages::RENDER_ATTACHMENT).then(|| target(raw, first_mip)),
            format: raw.format(),
            width: (raw.width() >> first_mip).max(1),
            height: (raw.height() >> first_mip).max(1),
        })
        .map_err(ResourceError::Refused)
    }
}

pub struct Sampler(pub wgpu::Sampler);

impl Named for Sampler {
    const NAME: &'static str = "sampler";
}

#[derive(Debug, Clone, Copy)]
pub struct SamplerOptions {
    pub address_u: wgpu::AddressMode,
    pub address_v: wgpu::AddressMode,
    pub min: wgpu::FilterMode,
    pub mag: wgpu::FilterMode,
    pub anisotropy: u16,
    /// The smallest level to use.
    pub max_lod: f32,
}

impl Sampler {
    pub fn new(gpu: &Gpu, options: SamplerOptions) -> Result<Self, ResourceError> {
        // The same rule as in the game's own Vulkan renderer: below that, there is nothing to mix.
        const NO_LEVELS: f32 = 0.25;
        let is_smooth = options.min == wgpu::FilterMode::Linear && options.mag == wgpu::FilterMode::Linear;
        let mix_levels = options.max_lod > NO_LEVELS;
        // wgpu allows this only if everything is smooth.
        let anisotropy = if is_smooth && mix_levels { options.anisotropy.max(1) } else { 1 };
        gpu.checked(|| {
            Self(gpu.device.create_sampler(&wgpu::SamplerDescriptor {
                address_mode_u: options.address_u,
                address_mode_v: options.address_v,
                mag_filter: options.mag,
                min_filter: options.min,
                mipmap_filter: if mix_levels {
                    wgpu::MipmapFilterMode::Linear
                } else {
                    wgpu::MipmapFilterMode::Nearest
                },
                lod_max_clamp: options.max_lod.max(NO_LEVELS),
                anisotropy_clamp: anisotropy,
                ..Default::default()
            }))
        })
        .map_err(ResourceError::Refused)
    }
}
