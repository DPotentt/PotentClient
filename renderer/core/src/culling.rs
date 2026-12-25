//! Leaves out the parts of the world that are hidden behind others.
//!
//! The game only knows roughly what can be seen: it follows the air from section to section. Among trees and behind
//! hills, more than half of what it draws is completely behind something else. The graphics card finds that out by
//! itself:
//!
//! 1. Before the pass, it makes a guess: what wasn't hidden in the last picture is drawn first.
//! 2. It makes small pictures of the depth of that. A point of the first one is the farthest of 4x4 pixels, and one of
//!    each next one the farthest of 2x2 points before it. So a few points are enough to know about a large area.
//! 3. It looks up in there where each section would be. What wasn't drawn yet, but isn't hidden, is drawn as well.
//!
//! So a wrong guess costs a bit of time, but nothing is ever missing. The processor doesn't take part in this, because
//! it would only know the answers one or two pictures later. That is early enough to say whether all of this is worth
//! it, though: on a mountain with a wide view, hardly anything is hidden. Then it pauses.

use wgpu::{
    BindGroupDescriptor, BindGroupEntry, BindGroupLayoutEntry, BindingResource, BindingType, BufferBindingType,
    BufferUsages, CommandEncoder, ComputePassDescriptor, ShaderStages, StorageTextureAccess, TextureFormat,
    TextureSampleType, TextureUsages, TextureViewDimension,
};

use crate::check::Check;
use crate::commands::CommandError;
use crate::gpu::Gpu;
use crate::handles::Handle;
use crate::resources::{Buffer, ResourceError, View, buffer_usage};

/// How many pixels in each direction a point of the first small picture has.
const PIXELS: u32 = 4;
/// This many points in each direction are done together. They make one point of the last small picture.
const GROUP: u32 = 16;
const LEVELS: u32 = 5;
/// The bytes of one draw in a list, and how many of its indices make how many vertices.
const DRAW: u64 = 20;
const INDICES: u64 = 6;
const VERTICES: u64 = 4;
/// This many draws are looked at together.
const TOGETHER: u32 = 64;
/// What the shader reads of the game's `Projection`, `TerrainUniform` and `Globals`, in bytes.
const CAMERA: [u64; 3] = [64, 64, 32];
/// The numbers for one run of the shader, in words.
const TASK: usize = 8;
/// While one submission is recorded, the graphics card can still be busy with the one before it.
const SUBMISSIONS: usize = 2;
/// Places for sections in the shader's memory: 64 in both directions, and 32 above each other.
const PLACES: u64 = 64 * 64 * 32;
/// After this many pictures, it's time to look again whether there is something to gain.
const PAUSE: u32 = 32;

/// Which list the draws are taken from.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Step {
    /// What was visible in the picture before.
    Guess,
    /// What else is visible now.
    Rest,
    /// Everything that was left out, to see whether that was right.
    Check,
}

/// One for each step.
const LISTS: u64 = 3;

/// What the game wants to draw of the world. Offsets are in bytes.
pub struct Wanted<'a> {
    pub draws: (Handle<Buffer>, &'a Buffer, u64),
    pub count: u32,
    /// This many draws, at the beginning, can't be looked through.
    pub solid: u32,
    /// Each draw belongs to one of these. They begin with the place of the section in the world.
    pub sections: (&'a Buffer, u64),
    /// How many numbers of 32 bits there are about each section.
    pub section_words: u32,
    /// For each of them, how much room it really takes. `renderer/terrain/src/groups.rs` explains the bits.
    pub boxes: &'a [u32],
}

/// The lists for the world in one submission.
pub struct Terrain {
    draws: Handle<Buffer>,
    offset: u64,
    count: u32,
    solid: u32,
    /// Where the sections and the boxes begin, in words.
    sections: u32,
    boxes: u32,
    section_words: u32,
    chosen: wgpu::Buffer,
    lists: wgpu::BindGroup,
    gains: wgpu::Buffer,
    /// Whether the second list is there, too.
    pub is_complete: bool,
    /// Counts what is missing, if somebody wants to know that.
    pub missing: Option<wgpu::QuerySet>,
}

impl Terrain {
    /// Where the draws are that the game wants to take from its own list. None if they have nothing to do with this.
    pub fn chosen(&self, step: Step, draws: Handle<Buffer>, offset: u64, count: u32) -> Option<(&wgpu::Buffer, u64)> {
        let start = offset.checked_sub(self.offset)?;
        let all = u64::from(self.count) * DRAW;
        let is_known = self.draws.bits() == draws.bits() && start + u64::from(count) * DRAW <= all;
        is_known.then(|| (&self.chosen, start + step as u64 * all))
    }
}

/// The attachment with the depth of what was drawn in the first step.
pub struct Depth<'a> {
    pub handle: Handle<View>,
    pub view: &'a wgpu::TextureView,
    pub width: u32,
    pub height: u32,
}

/// The small pictures.
struct Pyramid {
    width: u32,
    height: u32,
    levels: Vec<wgpu::TextureView>,
    all: wgpu::TextureView,
    /// For making them from this attachment.
    source: Option<(Handle<View>, wgpu::BindGroup)>,
}

struct Ready {
    source_layout: wgpu::BindGroupLayout,
    lists_layout: wgpu::BindGroupLayout,
    picture_layout: wgpu::BindGroupLayout,
    shrink: wgpu::ComputePipeline,
    guess: wgpu::ComputePipeline,
    look: wgpu::ComputePipeline,
    list_hidden: wgpu::ComputePipeline,
    sampler: wgpu::Sampler,
    chosen: wgpu::Buffer,
    /// What was hidden in the last picture. In the beginning, nothing.
    hidden: wgpu::Buffer,
    pyramid: Option<Pyramid>,
}

/// What the processor and the graphics card tell each other in one submission.
#[derive(Default)]
struct Shared {
    /// How much room the sections take, and how many of the numbers the current submission has written.
    boxes: Option<Buffer>,
    used: u64,
    /// For each draw, how many indices were left out.
    gains: Option<Buffer>,
    /// How many draws that are, if it was looked at all.
    looked: u32,
    /// The buffers that the shader got the last time, and what tells it so.
    lists: Option<([wgpu::Buffer; 6], wgpu::BindGroup)>,
}

#[derive(Default)]
pub struct Culling {
    ready: Option<Ready>,
    shared: [Shared; SUBMISSIONS],
    submission: u64,
    /// Whether enough was hidden when it was looked the last time, and how many pictures ago that was.
    is_worth_it: bool,
    waited: u32,
    pub check: Option<Check>,
}

/// Which features the graphics card needs for this.
pub fn is_possible(gpu: &Gpu) -> bool {
    gpu.has(wgpu::Features::IMMEDIATES)
        && gpu.limits.max_immediate_size as usize >= TASK * 4
        && gpu.limits.max_storage_textures_per_shader_stage >= LEVELS
}

/// So many vertices take as long as finding out what is hidden. Measured with an Iris Xe, where a million of them need
/// 1.1 ms. Part of the work grows with the number of pixels.
fn costs(pixels: u64) -> u64 {
    60_000 + pixels / 12
}

fn too_short(what: &str) -> CommandError {
    CommandError::Unsupported(format!("{what} that aren't in their buffer"))
}

fn words_before(offset: u64, what: &str) -> Result<u32, CommandError> {
    offset.is_multiple_of(4).then_some((offset / 4) as u32).ok_or_else(|| too_short(what))
}

/// A buffer with room for this many numbers, which may be the one from before.
fn room(gpu: &Gpu, before: &mut Option<Buffer>, usage: u32, numbers: u64, label: &str) -> Result<bool, ResourceError> {
    let is_enough = before.as_ref().is_some_and(|buffer| buffer.size >= numbers * 4);
    if !is_enough {
        *before = Some(Buffer::new(gpu, usage, (numbers * 4).next_power_of_two().max(4096), label)?);
    }
    Ok(!is_enough)
}

impl Ready {
    fn new(gpu: &Gpu) -> Self {
        let device = &gpu.device;
        let layout = |types: &[BindingType]| {
            let entries: Vec<_> = (0..)
                .zip(types)
                .map(|(binding, ty)| BindGroupLayoutEntry {
                    binding,
                    visibility: ShaderStages::COMPUTE,
                    ty: *ty,
                    count: None,
                })
                .collect();
            device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor { label: None, entries: &entries })
        };
        let buffer = |ty| BindingType::Buffer { ty, has_dynamic_offset: false, min_binding_size: None };
        let (read, write) =
            (BufferBindingType::Storage { read_only: true }, BufferBindingType::Storage { read_only: false });
        let texture = |sample_type| BindingType::Texture {
            sample_type,
            view_dimension: TextureViewDimension::D2,
            multisampled: false,
        };
        let level = BindingType::StorageTexture {
            access: StorageTextureAccess::WriteOnly,
            format: TextureFormat::R32Float,
            view_dimension: TextureViewDimension::D2,
        };
        let mut source =
            vec![texture(TextureSampleType::Depth), BindingType::Sampler(wgpu::SamplerBindingType::NonFiltering)];
        source.extend([level; LEVELS as usize]);
        let source_layout = layout(&source);
        let lists_layout = layout(&[read, read, read, write, write, write].map(buffer));
        let mut picture = vec![texture(TextureSampleType::Float { filterable: false })];
        picture.extend([buffer(BufferBindingType::Uniform); CAMERA.len()]);
        let picture_layout = layout(&picture);

        let shaders = device.create_shader_module(wgpu::include_wgsl!("culling.wgsl"));
        let pipeline = |entry_point, groups: &[Option<&wgpu::BindGroupLayout>], immediate_size| {
            let layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
                label: None,
                bind_group_layouts: groups,
                immediate_size,
            });
            device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
                label: gpu.label(entry_point),
                layout: Some(&layout),
                module: &shaders,
                entry_point: Some(entry_point),
                compilation_options: Default::default(),
                cache: None,
            })
        };
        let task = TASK as u32 * 4;
        Self {
            shrink: pipeline("shrink", &[Some(&source_layout)], 0),
            guess: pipeline("guess", &[Some(&lists_layout)], task),
            look: pipeline("look", &[Some(&lists_layout), Some(&picture_layout)], task),
            list_hidden: pipeline("list_hidden", &[Some(&lists_layout)], task),
            sampler: device.create_sampler(&Default::default()),
            chosen: Self::chosen(gpu, 1024),
            hidden: device.create_buffer(&wgpu::BufferDescriptor {
                label: gpu.label("Hidden sections"),
                size: PLACES * 4,
                usage: BufferUsages::STORAGE,
                mapped_at_creation: false,
            }),
            pyramid: None,
            source_layout,
            lists_layout,
            picture_layout,
        }
    }

    /// Room for all lists, with this many draws each.
    fn chosen(gpu: &Gpu, draws: u32) -> wgpu::Buffer {
        gpu.device.create_buffer(&wgpu::BufferDescriptor {
            label: gpu.label("Chosen draws"),
            size: u64::from(draws.next_power_of_two()) * DRAW * LISTS,
            usage: BufferUsages::STORAGE | BufferUsages::INDIRECT | BufferUsages::COPY_SRC,
            mapped_at_creation: false,
        })
    }
}

/// Lets the shader go through all draws.
fn go_through(pass: &mut wgpu::ComputePass, pipeline: &wgpu::ComputePipeline, terrain: &Terrain, size: [u32; 2]) {
    let size = size.map(|pixels| (pixels as f32 / PIXELS as f32).to_bits());
    let draws = (terrain.offset / 4) as u32;
    let task: [u32; TASK] =
        [size[0], size[1], terrain.count, terrain.solid, draws, terrain.sections, terrain.boxes, terrain.section_words];
    let bytes: Vec<u8> = task.into_iter().flat_map(u32::to_ne_bytes).collect();
    pass.set_pipeline(pipeline);
    pass.set_bind_group(0, &terrain.lists, &[]);
    pass.set_immediates(0, &bytes);
    pass.dispatch_workgroups(terrain.count.div_ceil(TOGETHER), 1, 1);
}

impl Pyramid {
    fn new(gpu: &Gpu, width: u32, height: u32) -> Self {
        // Every point of a level comes from four whole points.
        let points = |pixels: u32| pixels.div_ceil(PIXELS).next_multiple_of(GROUP);
        let texture = gpu.device.create_texture(&wgpu::TextureDescriptor {
            label: gpu.label("Farthest depths"),
            size: wgpu::Extent3d { width: points(width), height: points(height), depth_or_array_layers: 1 },
            mip_level_count: LEVELS,
            sample_count: 1,
            dimension: wgpu::TextureDimension::D2,
            format: TextureFormat::R32Float,
            usage: TextureUsages::STORAGE_BINDING | TextureUsages::TEXTURE_BINDING,
            view_formats: &[],
            texture_binding_view_dimension: None,
        });
        let level = |level| {
            texture.create_view(&wgpu::TextureViewDescriptor {
                base_mip_level: level,
                mip_level_count: Some(1),
                ..Default::default()
            })
        };
        Self {
            width,
            height,
            levels: (0..LEVELS).map(level).collect(),
            all: texture.create_view(&Default::default()),
            source: None,
        }
    }
}

impl Culling {
    /// All lists of the last picture, one behind the other.
    pub fn chosen(&self) -> Option<&wgpu::Buffer> {
        self.ready.as_ref().map(|ready| &ready.chosen)
    }

    /// Decides what is drawn first, and records that. Has to come before the pass. None if it isn't worth it to leave
    /// anything out.
    pub fn guess(
        &mut self,
        gpu: &Gpu,
        encoder: &mut CommandEncoder,
        wanted: &Wanted,
        submission: u64,
    ) -> Result<Option<Terrain>, CommandError> {
        if !is_possible(gpu) {
            return Err(CommandError::Unsupported("this graphics card can't leave out what is hidden".to_owned()));
        }
        if self.submission != submission {
            self.submission = submission;
            self.begin();
        }
        if !self.is_worth_it && self.waited < PAUSE && !gpu.is_eager {
            self.waited += 1;
            return Ok(None);
        }

        let (draws, draws_buffer, offset) = wanted.draws;
        let (sections_buffer, sections_offset) = wanted.sections;
        let is_there = |buffer: &Buffer, offset: u64, bytes: u64| {
            buffer.raw.usage().contains(BufferUsages::STORAGE) && offset + bytes <= buffer.size
        };
        if !is_there(draws_buffer, offset, u64::from(wanted.count) * DRAW) || wanted.solid > wanted.count {
            return Err(too_short("draws"));
        }
        if !is_there(sections_buffer, sections_offset, wanted.boxes.len() as u64 * u64::from(wanted.section_words) * 4)
        {
            return Err(too_short("sections"));
        }
        words_before(offset, "draws")?;
        let sections = words_before(sections_offset, "sections")?;
        let shared = &mut self.shared[submission as usize % SUBMISSIONS];
        let boxes = shared.write_boxes(gpu, wanted.boxes)?;
        let usage = buffer_usage::MAP_READ | buffer_usage::WRITTEN_BY_SHADERS;
        room(gpu, &mut shared.gains, usage, u64::from(wanted.count), "Hidden indices")?;
        let (Some(boxes_buffer), Some(gains)) = (&shared.boxes, &shared.gains) else {
            return Err(too_short("boxes"));
        };

        let ready = self.ready.get_or_insert_with(|| Ready::new(gpu));
        if ready.chosen.size() < u64::from(wanted.count) * DRAW * LISTS {
            ready.chosen = Ready::chosen(gpu, wanted.count);
        }
        let buffers =
            [&draws_buffer.raw, &sections_buffer.raw, &boxes_buffer.raw, &ready.chosen, &ready.hidden, &gains.raw];
        if shared.lists.as_ref().is_none_or(|(before, _)| !before.iter().eq(buffers)) {
            let entries: Vec<_> = (0..)
                .zip(buffers)
                .map(|(binding, buffer)| BindGroupEntry { binding, resource: buffer.as_entire_binding() })
                .collect();
            let descriptor = BindGroupDescriptor { label: None, layout: &ready.lists_layout, entries: &entries };
            shared.lists = Some((buffers.map(Clone::clone), gpu.device.create_bind_group(&descriptor)));
        }
        let (_, lists) = shared.lists.as_ref().expect("it was just created");
        let terrain = Terrain {
            draws,
            offset,
            count: wanted.count,
            solid: wanted.solid,
            sections,
            boxes,
            section_words: wanted.section_words,
            chosen: ready.chosen.clone(),
            lists: lists.clone(),
            gains: gains.raw.clone(),
            is_complete: false,
            missing: self.check.as_mut().and_then(|check| check.queries(submission)),
        };
        let label = gpu.label("Guess what is hidden");
        let mut pass = encoder.begin_compute_pass(&ComputePassDescriptor { label, timestamp_writes: None });
        go_through(&mut pass, &ready.guess, &terrain, [0, 0]);
        Ok(Some(terrain))
    }

    /// Nothing was recorded yet of the current submission. The one before the last one is done, so its numbers are known.
    fn begin(&mut self) {
        let shared = &mut self.shared[self.submission as usize % SUBMISSIONS];
        shared.used = 0;
        let looked = std::mem::take(&mut shared.looked);
        let pyramid = self.ready.as_ref().and_then(|ready| ready.pyramid.as_ref());
        if let (1.., Some(gains), Some(pyramid)) = (looked, &shared.gains, pyramid) {
            let memory = gains.memory.expect("the processor can read this buffer").cast::<u32>();
            // SAFETY: The buffer was made for this many draws, and the graphics card is done writing.
            let indices = (0..looked as usize).map(|draw| u64::from(unsafe { memory.add(draw).read_volatile() }));
            let pixels = u64::from(pyramid.width) * u64::from(pyramid.height);
            self.is_worth_it = indices.sum::<u64>() / INDICES * VERTICES > costs(pixels);
        }
    }

    /// Decides what has to be drawn after the first step, and records that. The camera is what the game's shader
    /// reads: buffers and offsets of `Projection`, `TerrainUniform` and `Globals`.
    pub fn look(
        &mut self,
        gpu: &Gpu,
        encoder: &mut CommandEncoder,
        terrain: &mut Terrain,
        camera: [(&Buffer, u64); 3],
        depth: Depth,
    ) -> Result<(), CommandError> {
        let ready = self.ready.as_mut().ok_or_else(|| CommandError::Missing("what is drawn first".to_owned()))?;
        if !depth.view.texture().usage().contains(TextureUsages::TEXTURE_BINDING) {
            return Err(CommandError::Unsupported("a depth attachment that can't be read".to_owned()));
        }
        let alignment = u64::from(gpu.limits.min_uniform_buffer_offset_alignment);
        for ((buffer, offset), bytes) in camera.into_iter().zip(CAMERA) {
            if !buffer.raw.usage().contains(BufferUsages::UNIFORM)
                || !offset.is_multiple_of(alignment)
                || offset + bytes > buffer.size
            {
                return Err(too_short("numbers of the camera"));
            }
        }

        let is_right_size = |pyramid: &Pyramid| (pyramid.width, pyramid.height) == (depth.width, depth.height);
        if !ready.pyramid.as_ref().is_some_and(is_right_size) {
            ready.pyramid = None;
        }
        let pyramid = ready.pyramid.get_or_insert_with(|| Pyramid::new(gpu, depth.width, depth.height));
        if pyramid.source.as_ref().is_none_or(|(handle, _)| handle.bits() != depth.handle.bits()) {
            let mut resources =
                vec![BindingResource::TextureView(depth.view), BindingResource::Sampler(&ready.sampler)];
            resources.extend(pyramid.levels.iter().map(BindingResource::TextureView));
            let entries: Vec<_> =
                (0..).zip(resources).map(|(binding, resource)| BindGroupEntry { binding, resource }).collect();
            let descriptor = BindGroupDescriptor { label: None, layout: &ready.source_layout, entries: &entries };
            pyramid.source = Some((depth.handle, gpu.device.create_bind_group(&descriptor)));
        }
        let (_, source) = pyramid.source.as_ref().expect("it was just created");
        let mut entries = vec![BindGroupEntry { binding: 0, resource: BindingResource::TextureView(&pyramid.all) }];
        entries.extend((1..).zip(camera).zip(CAMERA).map(|((binding, (buffer, offset)), bytes)| BindGroupEntry {
            binding,
            resource: BindingResource::Buffer(wgpu::BufferBinding {
                buffer: &buffer.raw,
                offset,
                size: std::num::NonZeroU64::new(bytes),
            }),
        }));
        let descriptor = BindGroupDescriptor { label: None, layout: &ready.picture_layout, entries: &entries };
        let picture = gpu.device.create_bind_group(&descriptor);

        let label = gpu.label("Look what is hidden");
        let mut pass = encoder.begin_compute_pass(&ComputePassDescriptor { label, timestamp_writes: None });
        pass.set_pipeline(&ready.shrink);
        pass.set_bind_group(0, source, &[]);
        let groups = [depth.width, depth.height].map(|pixels| pixels.div_ceil(PIXELS).div_ceil(GROUP));
        pass.dispatch_workgroups(groups[0], groups[1], 1);

        pass.set_bind_group(1, &picture, &[]);
        go_through(&mut pass, &ready.look, terrain, [depth.width, depth.height]);
        if terrain.missing.is_some() {
            go_through(&mut pass, &ready.list_hidden, terrain, [0, 0]);
        }
        terrain.is_complete = true;
        self.shared[self.submission as usize % SUBMISSIONS].looked = terrain.count;
        self.waited = 0;
        Ok(())
    }

    /// The last thing in a submission. Returns the buffers that the processor wants to read then.
    pub fn finish(
        &mut self,
        gpu: &Gpu,
        encoder: &mut CommandEncoder,
        terrain: &Terrain,
    ) -> Result<Vec<wgpu::Buffer>, ResourceError> {
        let mut buffers = Vec::new();
        if terrain.is_complete {
            buffers.push(terrain.gains.clone());
        }
        if let Some(check) = &mut self.check {
            buffers.extend(check.finish(gpu, encoder, self.submission, (&terrain.chosen, terrain.count))?);
        }
        Ok(buffers)
    }
}

impl Shared {
    /// Puts the boxes where the graphics card sees them. Returns how many are before them.
    fn write_boxes(&mut self, gpu: &Gpu, boxes: &[u32]) -> Result<u32, CommandError> {
        let usage = buffer_usage::MAP_WRITE | buffer_usage::UNIFORM_TEXEL_BUFFER;
        if room(gpu, &mut self.boxes, usage, self.used + boxes.len() as u64, "Boxes")? {
            self.used = 0;
        }
        let memory = self.boxes.as_ref().and_then(|buffer| buffer.memory).ok_or_else(|| too_short("boxes"))?;
        let first = self.used;
        // SAFETY: The buffer is big enough. The graphics card doesn't read this part of it: the submission that used it
        // before is done, and what this one has written is in front.
        unsafe {
            let target = memory.as_ptr().cast::<u32>().add(first as usize);
            target.copy_from_nonoverlapping(boxes.as_ptr(), boxes.len());
        }
        self.used += boxes.len() as u64;
        Ok(first as u32)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn costs_more_with_more_pixels() {
        assert_eq!(costs(1920 * 1080), 232_800);
        assert!(costs(3840 * 2160) > 3 * costs(1920 * 1080));
    }
}
