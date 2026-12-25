//! Pipelines: the shaders together with everything else that the graphics card has to know to draw with them.

pub mod description;

use std::borrow::Cow;
use std::collections::HashMap;
use std::sync::{Arc, Mutex, PoisonError};

use wgpu::{BindGroupLayoutEntry, BindingType, ShaderStages, TextureSampleType, TextureViewDimension};

use crate::constants::Shapes;
use crate::gpu::Gpu;
use crate::handles::Named;
use crate::spirv::{BUFFERS, Component, Layout, Resource, ShaderError, TEXTURES, TextureShape, rewrite};
use description::{Description, DescriptionError};

#[derive(Debug, thiserror::Error)]
pub enum PipelineError {
    #[error("the pipeline can't be read: {0}")]
    Description(#[from] DescriptionError),
    #[error("{pipeline}: the shader {shader} can't be used: {error}")]
    Shader { pipeline: String, shader: String, error: ShaderError },
    #[error("{pipeline}: {error}")]
    Refused { pipeline: String, error: String },
}

/// One thing that the game binds, as a part of a bind group.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Entry {
    /// `moves` if the position in the buffer may change without a new bind group.
    Uniform {
        moves: bool,
    },
    Texels,
    /// Has two binding numbers: the texture's and the sampler's.
    Texture(TextureShape),
    InputAttachment(TextureShape),
}

/// Which kinds of things a bind group has. Pipelines with the same kinds share it, and so also the bind groups.
pub struct GroupLayout {
    pub id: u64,
    pub raw: wgpu::BindGroupLayout,
    pub entries: Vec<Entry>,
}

pub struct Group {
    pub layout: Arc<GroupLayout>,
    /// The game's binding number for each entry.
    pub sources: Vec<u32>,
}

/// A pipeline for one kind of pass.
pub struct Variant {
    pub raw: wgpu::RenderPipeline,
    /// The same for indices of 32 bits, if the pipeline draws strips. wgpu wants to know that in advance.
    wide_strips: Option<wgpu::RenderPipeline>,
}

pub struct Pipeline {
    usual: Variant,
    /// For passes that have no depth, if there may be some.
    without_depth: Option<Variant>,
    pub name: String,
    pub groups: [Option<Group>; 2],
    /// wgpu has no fans, they are drawn as triangles with an index buffer.
    pub is_fan: bool,
    pub stencil_reference: u32,
}

impl Named for Arc<Pipeline> {
    const NAME: &'static str = "pipeline";
}

#[derive(Default)]
pub struct GroupLayouts {
    known: Mutex<HashMap<Vec<Entry>, Arc<GroupLayout>>>,
}

fn sample_type(component: Component) -> TextureSampleType {
    match component {
        Component::Uint => TextureSampleType::Uint,
        Component::Sint => TextureSampleType::Sint,
        // wgpu then accepts depth textures, too, and leaves it to the graphics card whether it can mix pixels.
        Component::Float => TextureSampleType::Float { filterable: false },
    }
}

impl GroupLayouts {
    fn get(&self, gpu: &Gpu, entries: Vec<Entry>) -> Arc<GroupLayout> {
        let mut known = self.known.lock().unwrap_or_else(PoisonError::into_inner);
        if let Some(layout) = known.get(&entries) {
            return layout.clone();
        }
        let buffer = |ty, has_dynamic_offset| BindingType::Buffer { ty, has_dynamic_offset, min_binding_size: None };
        let texture = |shape: TextureShape| BindingType::Texture {
            sample_type: sample_type(shape.component),
            view_dimension: if shape.cube { TextureViewDimension::Cube } else { TextureViewDimension::D2 },
            multisampled: false,
        };
        let mut raw_entries = Vec::new();
        let mut add = |ty| {
            let binding = raw_entries.len() as u32;
            raw_entries.push(BindGroupLayoutEntry {
                binding,
                visibility: ShaderStages::VERTEX_FRAGMENT,
                ty,
                count: None,
            });
        };
        for entry in &entries {
            match *entry {
                Entry::Uniform { moves } => add(buffer(wgpu::BufferBindingType::Uniform, moves)),
                Entry::Texels => add(buffer(wgpu::BufferBindingType::Storage { read_only: true }, false)),
                Entry::InputAttachment(shape) => add(texture(shape)),
                Entry::Texture(shape) => {
                    add(texture(shape));
                    add(BindingType::Sampler(wgpu::SamplerBindingType::Filtering));
                }
            }
        }
        let raw = gpu
            .device
            .create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor { label: None, entries: &raw_entries });
        let layout = Arc::new(GroupLayout { id: known.len() as u64, raw, entries: entries.clone() });
        known.insert(entries, layout.clone());
        layout
    }
}

impl Pipeline {
    /// Takes long: the driver compiles the shaders. May run on any thread.
    pub fn new(gpu: &Gpu, layouts: &GroupLayouts, data: &[u8]) -> Result<Self, PipelineError> {
        let description = Description::read(data)?;
        let name = description.name.to_owned();
        let layout = Layout::new(description.resources.iter().copied());
        let mut shapes = HashMap::new();
        let mut modules = [None, None];
        for shader in &description.shaders {
            let rewritten = rewrite(&shader.words, &layout).map_err(|error| PipelineError::Shader {
                pipeline: name.clone(),
                shader: shader.name.to_owned(),
                error,
            })?;
            shapes.extend(rewritten.textures);
            // SAFETY: The game's shaders are compiled from its own files, or from a resource pack's, by its own
            // compiler, just like for the game's own Vulkan renderer. The bindings are the ones of the layout below.
            let module = unsafe {
                gpu.device.create_shader_module_passthrough(wgpu::ShaderModuleDescriptorPassthrough {
                    label: gpu.label(shader.name),
                    entry_points: Cow::Owned(vec![wgpu::PassthroughShaderEntryPoint {
                        name: Cow::Borrowed(shader.entry_point),
                        workgroup_size: (0, 0, 0),
                    }]),
                    spirv: Some(Cow::Owned(rewritten.words)),
                    ..Default::default()
                })
            };
            modules[shader.stage as usize] = Some((module, shader.entry_point));
        }
        let [vertex, fragment] = &modules;
        let refused = |error: String| PipelineError::Refused { pipeline: name.clone(), error };
        let (vertex, vertex_entry) = vertex.as_ref().ok_or_else(|| refused("it has no vertex shader".to_owned()))?;

        let groups = [BUFFERS, TEXTURES].map(|group| Self::group(gpu, layouts, &layout, &shapes, group));
        let raw_layouts: Vec<_> = groups.iter().map(|group| group.as_ref().map(|group| &group.layout.raw)).collect();
        let used = raw_layouts.iter().rposition(Option::is_some).map_or(0, |last| last + 1);
        let slots = description.vertex_buffers.iter().map(|buffer| buffer.slot as usize + 1).max().unwrap_or(0);
        let mut buffers = vec![None; slots];
        for buffer in &description.vertex_buffers {
            buffers[buffer.slot as usize] = Some(wgpu::VertexBufferLayout {
                array_stride: buffer.stride,
                step_mode: buffer.step,
                attributes: &buffer.attributes,
            });
        }
        let (topology, is_fan) = match description.shapes {
            Shapes::Plain(topology) => (topology, false),
            Shapes::Fan => (wgpu::PrimitiveTopology::TriangleList, true),
        };
        let raw_layout = gpu.checked(|| {
            gpu.device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
                label: gpu.label(&name),
                bind_group_layouts: &raw_layouts[..used],
                immediate_size: description.immediate_bytes,
            })
        });
        let raw_layout = raw_layout.map_err(refused)?;
        let create = |strip_index_format, depth_stencil: &Option<wgpu::DepthStencilState>| {
            let descriptor = wgpu::RenderPipelineDescriptor {
                label: gpu.label(&name),
                layout: Some(&raw_layout),
                vertex: wgpu::VertexState {
                    module: vertex,
                    entry_point: Some(vertex_entry),
                    compilation_options: Default::default(),
                    buffers: &buffers,
                },
                primitive: wgpu::PrimitiveState {
                    topology,
                    strip_index_format,
                    // The first row of a picture is the lowest one, so what is counterclockwise on the screen is
                    // clockwise here.
                    front_face: wgpu::FrontFace::Cw,
                    cull_mode: description.cull.then_some(wgpu::Face::Back),
                    polygon_mode: description.polygon_mode,
                    ..Default::default()
                },
                depth_stencil: depth_stencil.clone(),
                multisample: Default::default(),
                fragment: fragment.as_ref().map(|(module, entry_point)| wgpu::FragmentState {
                    module,
                    entry_point: Some(entry_point),
                    compilation_options: Default::default(),
                    targets: &description.targets,
                }),
                multiview_mask: None,
                cache: None,
            };
            gpu.checked(|| gpu.device.create_render_pipeline(&descriptor)).map_err(refused)
        };
        let is_strip = topology.is_strip();
        let variant = |depth: &Option<wgpu::DepthStencilState>| -> Result<_, PipelineError> {
            let raw = create(is_strip.then_some(wgpu::IndexFormat::Uint16), depth)?;
            let wide_strips = is_strip.then(|| create(Some(wgpu::IndexFormat::Uint32), depth)).transpose()?;
            Ok(Variant { raw, wide_strips })
        };
        let usual = variant(&description.depth_stencil)?;
        // Something has to be drawn into.
        let is_possible = description.works_without_depth && description.targets.iter().any(Option::is_some);
        let without_depth = is_possible.then(|| variant(&None)).transpose()?;
        Ok(Self { usual, without_depth, name, groups, is_fan, stencil_reference: description.stencil_reference })
    }

    /// The pipeline for a pass with or without depth.
    pub fn variant(&self, has_depth: bool) -> &Variant {
        self.without_depth.as_ref().filter(|_| !has_depth).unwrap_or(&self.usual)
    }

    fn group(
        gpu: &Gpu,
        layouts: &GroupLayouts,
        layout: &Layout,
        shapes: &HashMap<u32, TextureShape>,
        group: u32,
    ) -> Option<Group> {
        let mut places: Vec<_> = layout.places().filter(|(_, place)| place.group == group).collect();
        if places.is_empty() {
            return None;
        }
        places.sort_by_key(|(_, place)| place.binding);
        let mut moving = gpu.limits.max_dynamic_uniform_buffers_per_pipeline_layout;
        let entries = places.iter().map(|(source, place)| {
            // A texture that no shader reads can be of any kind.
            let shape = shapes.get(source).copied();
            let shape = shape.unwrap_or(TextureShape { cube: false, component: Component::Float });
            match place.resource {
                Resource::UniformBuffer => {
                    let moves = moving > 0;
                    moving -= u32::from(moves);
                    Entry::Uniform { moves }
                }
                Resource::TexelBuffer(_) => Entry::Texels,
                Resource::Texture => Entry::Texture(shape),
                Resource::InputAttachment => Entry::InputAttachment(shape),
            }
        });
        let layout = layouts.get(gpu, entries.collect());
        Some(Group { layout, sources: places.iter().map(|(source, _)| *source).collect() })
    }
}

impl Variant {
    /// What has to be set before something is drawn with these indices. None if [`Self::raw`] is always right.
    pub fn for_strips(&self, indices: wgpu::IndexFormat) -> Option<&wgpu::RenderPipeline> {
        let wide = self.wide_strips.as_ref()?;
        Some(if indices == wgpu::IndexFormat::Uint32 { wide } else { &self.raw })
    }
}
