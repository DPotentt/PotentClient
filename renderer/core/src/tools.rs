//! Things that wgpu doesn't do by itself, done with small pipelines and textures of our own.

use std::collections::HashMap;

use wgpu::util::DeviceExt;
use wgpu::{BlendComponent, BlendFactor, BlendOperation, BlendState, ColorWrites, CommandEncoder, TextureFormat};

use crate::commands::{Area, CommandError};
use crate::culling::Culling;
use crate::gpu::Gpu;
use crate::handles::Handle;
use crate::resources::View;
use crate::surface::Surface;

/// How many bytes the texture for copying single bytes has.
pub const BYTES_WIDTH: u32 = 256;

/// Clears a part of the attachments of a pass that already goes on.
pub struct ClearInPass<'a> {
    pub colors: &'a [Option<TextureFormat>],
    pub depth: Option<TextureFormat>,
    pub area: Area,
    pub what: ClearWhat,
}

#[derive(Clone, Copy)]
pub enum ClearWhat {
    /// The position among the color attachments, and the color.
    Color(usize, [f32; 4]),
    Depth(f32),
}

/// The formats of the color attachments and of the depth in a pass, and which of them is cleared. The depth has the
/// number after the last color.
type Cleared = (Vec<Option<TextureFormat>>, Option<TextureFormat>, usize);

#[derive(Default)]
pub struct Tools {
    pub culling: Culling,
    shaders: Option<wgpu::ShaderModule>,
    bytes: Option<wgpu::Texture>,
    fan_indices: Option<wgpu::Buffer>,
    clearing: HashMap<Cleared, wgpu::RenderPipeline>,
    /// By the format of the window.
    showing: HashMap<TextureFormat, wgpu::RenderPipeline>,
    /// The picture that was shown last. It's usually the same one.
    shown: Option<(Handle<View>, wgpu::BindGroup)>,
}

fn shaders<'a>(cache: &'a mut Option<wgpu::ShaderModule>, gpu: &Gpu) -> &'a wgpu::ShaderModule {
    cache.get_or_insert_with(|| gpu.device.create_shader_module(wgpu::include_wgsl!("tools.wgsl")))
}

impl Tools {
    pub fn bytes(&mut self, gpu: &Gpu) -> wgpu::Texture {
        let new = || {
            gpu.device.create_texture(&wgpu::TextureDescriptor {
                label: gpu.label("Single bytes"),
                size: wgpu::Extent3d { width: BYTES_WIDTH, height: 1, depth_or_array_layers: 1 },
                mip_level_count: 1,
                sample_count: 1,
                dimension: wgpu::TextureDimension::D2,
                format: TextureFormat::R8Uint,
                usage: wgpu::TextureUsages::COPY_SRC | wgpu::TextureUsages::COPY_DST,
                view_formats: &[],
                texture_binding_view_dimension: None,
            })
        };
        self.bytes.get_or_insert_with(new).clone()
    }

    /// Indices that make triangles out of a fan with up to this many corners.
    pub fn fan_indices(&mut self, gpu: &Gpu, corners: u32) -> &wgpu::Buffer {
        let needed = u64::from(corners.saturating_sub(2)) * 12;
        if self.fan_indices.as_ref().is_none_or(|indices| indices.size() < needed) {
            let triangles = corners.next_power_of_two().max(256);
            let indices: Vec<u8> =
                (0..triangles).flat_map(|corner| [0, corner + 1, corner + 2]).flat_map(u32::to_ne_bytes).collect();
            self.fan_indices = Some(gpu.device.create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: gpu.label("Fans"),
                contents: &indices,
                usage: wgpu::BufferUsages::INDEX,
            }));
        }
        self.fan_indices.as_ref().expect("it was just created")
    }

    /// Changes the viewport of the pass.
    pub fn clear_in_pass(
        &mut self,
        gpu: &Gpu,
        pass: &mut wgpu::RenderPass<'static>,
        task: ClearInPass,
    ) -> Result<(), CommandError> {
        let (target, color, depth) = match task.what {
            ClearWhat::Color(target, color) => (target, color, 0.0),
            ClearWhat::Depth(depth) => (task.colors.len(), [0.0; 4], depth),
        };
        let key = (task.colors.to_vec(), task.depth, target);
        if !self.clearing.contains_key(&key) {
            let shaders = shaders(&mut self.shaders, gpu);
            // The shader draws ones. The color comes from the blending, which has a number that can be set.
            let component = BlendComponent {
                src_factor: BlendFactor::Constant,
                dst_factor: BlendFactor::Zero,
                operation: BlendOperation::Add,
            };
            let targets: Vec<_> = task
                .colors
                .iter()
                .enumerate()
                .map(|(index, format)| {
                    let is_target = index == target;
                    format.map(|format| wgpu::ColorTargetState {
                        format,
                        blend: is_target.then_some(BlendState { color: component, alpha: component }),
                        write_mask: if is_target { ColorWrites::ALL } else { ColorWrites::empty() },
                    })
                })
                .collect();
            let is_depth = target == task.colors.len();
            let depth_stencil = task.depth.map(|format| wgpu::DepthStencilState {
                format,
                depth_write_enabled: Some(is_depth),
                depth_compare: Some(wgpu::CompareFunction::Always),
                stencil: Default::default(),
                bias: Default::default(),
            });
            let pipeline = gpu.checked(|| {
                gpu.device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                    label: gpu.label("Clear a part"),
                    layout: None,
                    vertex: wgpu::VertexState {
                        module: shaders,
                        entry_point: Some("everywhere"),
                        compilation_options: Default::default(),
                        buffers: &[],
                    },
                    primitive: Default::default(),
                    depth_stencil,
                    multisample: Default::default(),
                    fragment: Some(wgpu::FragmentState {
                        module: shaders,
                        entry_point: Some("ones"),
                        compilation_options: Default::default(),
                        targets: &targets,
                    }),
                    multiview_mask: None,
                    cache: None,
                })
            });
            let pipeline = pipeline
                .map_err(|error| CommandError::Unsupported(format!("clearing a part of an attachment: {error}")))?;
            self.clearing.insert(key.clone(), pipeline);
        }
        let Area { x, y, width, height } = task.area;
        pass.set_pipeline(&self.clearing[&key]);
        pass.set_blend_constant(crate::commands::color_of(color));
        // Everything that is drawn gets this depth.
        pass.set_viewport(x as f32, y as f32, width as f32, height as f32, depth, depth);
        pass.set_scissor_rect(x, y, width, height);
        pass.draw(0..3, 0..1);
        pass.set_blend_constant(wgpu::Color::TRANSPARENT);
        Ok(())
    }

    /// Puts a picture into the window, with its last row at the top. Does nothing without a window.
    pub fn draw_to_surface(
        &mut self,
        gpu: &Gpu,
        encoder: &mut CommandEncoder,
        surface: &Surface,
        (handle, view): (Handle<View>, &View),
    ) {
        let Some(target) = surface.current() else {
            return;
        };
        let format = target.format();
        let shaders = shaders(&mut self.shaders, gpu);
        let pipeline = self.showing.entry(format).or_insert_with(|| {
            gpu.device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: gpu.label("Show in the window"),
                layout: None,
                vertex: wgpu::VertexState {
                    module: shaders,
                    entry_point: Some("everywhere_with_rows"),
                    compilation_options: Default::default(),
                    buffers: &[],
                },
                primitive: Default::default(),
                depth_stencil: None,
                multisample: Default::default(),
                fragment: Some(wgpu::FragmentState {
                    module: shaders,
                    entry_point: Some("upside_down"),
                    compilation_options: Default::default(),
                    targets: &[Some(format.into())],
                }),
                multiview_mask: None,
                cache: None,
            })
        });
        if self.shown.as_ref().is_none_or(|(shown, _)| shown.bits() != handle.bits()) {
            let bind_group = gpu.device.create_bind_group(&wgpu::BindGroupDescriptor {
                label: None,
                layout: &pipeline.get_bind_group_layout(0),
                entries: &[wgpu::BindGroupEntry {
                    binding: 0,
                    resource: wgpu::BindingResource::TextureView(&view.sampled),
                }],
            });
            self.shown = Some((handle, bind_group));
        }
        let (_, bind_group) = self.shown.as_ref().expect("it was just created");

        // While the window changes its size, the picture may still have another one.
        let (width, height) = (target.width().min(view.width), target.height().min(view.height));
        let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
            label: gpu.label("Show in the window"),
            color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                view: &target.create_view(&Default::default()),
                depth_slice: None,
                resolve_target: None,
                ops: wgpu::Operations { load: wgpu::LoadOp::Clear(wgpu::Color::BLACK), store: wgpu::StoreOp::Store },
            })],
            ..Default::default()
        });
        pass.set_pipeline(pipeline);
        pass.set_bind_group(0, bind_group, &[]);
        pass.set_viewport(0.0, 0.0, width as f32, height as f32, 0.0, 1.0);
        // The number of the instance tells the shader how many rows there are.
        pass.draw(0..3, height..height + 1);
    }
}
