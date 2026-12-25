//! Passes, and everything that is drawn in them.

use std::sync::{Arc, PoisonError};

use wgpu::{Color, IndexFormat, LoadOp, Operations, StoreOp};

use super::copies::Clearing;
use super::{Command, CommandError, Recorder, Words};
use crate::bindings::Bound;
use crate::constants::INDEX_TYPES;
use crate::culling::{Depth, Step};
use crate::handles::Handle;
use crate::messages::Severity;
use crate::pipeline::Pipeline;
use crate::profile::Sheet;
use crate::resources::{Buffer, View};
use crate::tools::ClearInPass;

/// The bits that say what happens with the contents of an attachment.
mod contents {
    pub const LOAD: u32 = 1;
    pub const STORE: u32 = 2;
    pub const CLEAR: u32 = 4;
}

struct Attachment {
    handle: Handle<View>,
    texture: wgpu::Texture,
    view: wgpu::TextureView,
    format: wgpu::TextureFormat,
    contents: u32,
    color: [f32; 4],
    depth: f32,
    stencil: u32,
}

/// Which attachments a subpass uses.
struct Subpass {
    reads: Vec<usize>,
    colors: Vec<Option<usize>>,
    depth: Option<usize>,
}

impl Subpass {
    fn draws_into(&self, attachment: usize) -> bool {
        self.depth == Some(attachment) || self.colors.contains(&Some(attachment))
    }

    fn uses(&self, attachment: usize) -> bool {
        self.draws_into(attachment) || self.reads.contains(&attachment)
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub struct Area {
    pub x: u32,
    pub y: u32,
    pub width: u32,
    pub height: u32,
}

impl Area {
    fn read(words: &mut Words) -> Result<Self, CommandError> {
        let [x, y, width, height] = words.words()?;
        Ok(Self { x, y, width, height })
    }
}

/// What the game said when it started the pass.
struct Plan {
    name: String,
    /// All attachments have this size.
    whole: Area,
    /// The part that is drawn into. The rest of the attachments stays as it is.
    area: Area,
    attachments: Vec<Attachment>,
    subpasses: Vec<Subpass>,
}

pub struct Pass {
    /// Doesn't borrow the encoder, so it has to be dropped before the encoder is used again.
    pub raw: wgpu::RenderPass<'static>,
    plan: Plan,
    subpass: usize,
    viewport: Area,
    scissor: Area,
    pipeline: Option<Arc<Pipeline>>,
    /// By the game's binding numbers.
    bound: Vec<Bound>,
    /// Which of the two bind groups have to be set again before the next draw.
    is_outdated: [bool; 2],
    vertex_buffers: Vec<Option<(Handle<Buffer>, u64, u64)>>,
    index_buffer: Option<(Handle<Buffer>, IndexFormat)>,
    /// Whether anything was drawn since the time was last noted down.
    has_drawn: bool,
    /// Whether it's what was missing after a guess, for the same purpose.
    is_rest: bool,
}

impl Pass {
    /// Notes down when everything until now was drawn.
    fn mark(&mut self, sheet: &mut Option<&mut Sheet>) {
        if let (Some(sheet), Some(pipeline), true) = (sheet, &self.pipeline, self.has_drawn) {
            let rest = if self.is_rest { " (rest)" } else { "" };
            sheet.mark_in_pass(&mut self.raw, format!("{}: {}{rest}", self.plan.name, pipeline.name));
            self.has_drawn = false;
        }
    }

    fn has_depth(&self) -> bool {
        self.plan.subpasses[self.subpass].depth.is_some()
    }

    /// The depth attachment, if the picture is as big as it.
    fn whole_depth(&self) -> Option<Handle<View>> {
        let depth = &self.plan.attachments[self.plan.subpasses[self.subpass].depth?];
        (self.viewport == self.plan.whole && depth.format.has_depth_aspect()).then_some(depth.handle)
    }

    /// For messages.
    pub fn describe(&self) -> String {
        match &self.pipeline {
            Some(pipeline) => format!(" in the pass \"{}\" with {}", self.plan.name, pipeline.name),
            None => format!(" in the pass \"{}\"", self.plan.name),
        }
    }
}

pub fn color_of([r, g, b, a]: [f32; 4]) -> Color {
    Color { r: r.into(), g: g.into(), b: b.into(), a: a.into() }
}

/// An attachment number, or -1 for none.
fn attachment(word: u32) -> Option<usize> {
    (word != u32::MAX).then_some(word as usize)
}

impl Recorder<'_> {
    pub(super) fn begin_pass(&mut self, words: &mut Words) -> Result<(), CommandError> {
        // Whatever goes wrong here, the commands until the end of the pass can't be done.
        self.is_in_broken_pass = true;
        let mut plan = self.read_plan(words)?;
        self.take_over_clears(&mut plan)?;
        self.encoder()?;
        // Clearing is a part of the pass, and counts for the first thing that is drawn.
        self.mark(|| format!("before the pass \"{}\"", plan.name));
        let raw = self.begin_subpass(&plan, 0, false)?;
        let (viewport, scissor) = (plan.whole, plan.area);
        let mut pass = Pass {
            raw,
            plan,
            subpass: 0,
            viewport,
            scissor,
            pipeline: None,
            bound: Vec::new(),
            is_outdated: [true; 2],
            vertex_buffers: Vec::new(),
            index_buffer: None,
            has_drawn: false,
            is_rest: false,
        };
        if scissor != viewport {
            pass.raw.set_scissor_rect(scissor.x, scissor.y, scissor.width, scissor.height);
        }
        self.pass = Some(pass);
        self.is_in_broken_pass = false;
        Ok(())
    }

    /// Clearing that was put off becomes a part of the pass, unless the pass does that anyway.
    fn take_over_clears(&mut self, plan: &mut Plan) -> Result<(), CommandError> {
        for (index, attachment) in plan.attachments.iter_mut().enumerate() {
            let Some(at) = self.tables.clears.iter().position(|waiting| waiting.texture == attachment.texture) else {
                continue;
            };
            let first = plan.subpasses.iter().find(|subpass| subpass.uses(index));
            if plan.area != plan.whole || first.is_none_or(|subpass| subpass.reads.contains(&index)) {
                self.settle(&attachment.texture)?;
                continue;
            }
            let with = self.tables.clears.swap_remove(at).with;
            if attachment.contents & (contents::CLEAR | contents::LOAD) == contents::LOAD {
                attachment.contents ^= contents::CLEAR | contents::LOAD;
                match with {
                    Clearing::Color(color) => attachment.color = color,
                    Clearing::Depth(depth) => attachment.depth = depth,
                    Clearing::Stencil(value) => attachment.stencil = value,
                }
            }
        }
        Ok(())
    }

    fn read_plan(&self, words: &mut Words) -> Result<Plan, CommandError> {
        let area = Area::read(words)?;
        let mut whole = area;
        let mut attachments = Vec::new();
        for _ in 0..words.word()? {
            let handle = words.handle()?;
            let (view, contents) = (self.tables.views.get(handle)?, words.word()?);
            let (color, [depth], stencil) = (words.decimals()?, words.decimals()?, words.word()?);
            let target = view.target.clone();
            let target = target.ok_or_else(|| CommandError::Unsupported("drawing into this texture".to_owned()))?;
            whole = Area { x: 0, y: 0, width: view.width, height: view.height };
            let format = view.format;
            let texture = view.texture.clone();
            attachments.push(Attachment { handle, texture, view: target, format, contents, color, depth, stencil });
        }
        let mut subpasses = Vec::new();
        for _ in 0..words.word()? {
            let mut list = || (0..words.word()?).map(|_| words.word()).collect::<Result<Vec<_>, _>>();
            let (reads, colors) = (list()?, list()?);
            subpasses.push(Subpass {
                reads: reads.into_iter().filter_map(attachment).collect(),
                colors: colors.into_iter().map(attachment).collect(),
                depth: attachment(words.word()?),
            });
        }
        let mut used = subpasses.iter().flat_map(|subpass| {
            subpass.reads.iter().chain(subpass.colors.iter().flatten()).chain(&subpass.depth).copied()
        });
        if subpasses.is_empty() || used.any(|attachment| attachment >= attachments.len()) {
            return Err(CommandError::Unsupported("a pass with parts that don't fit together".to_owned()));
        }
        Ok(Plan { name: words.text()?, whole, area, attachments, subpasses })
    }

    /// Starts a pass of wgpu for a subpass. wgpu knows no subpasses, and on the graphics cards that people have in
    /// their computers there is no difference. `goes_on` if a part of the subpass was already drawn.
    fn begin_subpass(
        &mut self,
        plan: &Plan,
        number: usize,
        goes_on: bool,
    ) -> Result<wgpu::RenderPass<'static>, CommandError> {
        let subpass = &plan.subpasses[number];
        let is_whole = plan.area == plan.whole;
        let is_first_use = |index: usize| !goes_on && !plan.subpasses[..number].iter().any(|before| before.uses(index));
        // Then the pass may be interrupted.
        let has_terrain = self.terrain.is_some();
        // The rest of the attachment has to stay if only a part of it is drawn, so that part is cleared by drawing.
        let clears = |index: usize| {
            let clears = plan.attachments[index].contents & contents::CLEAR != 0;
            (clears && is_first_use(index), is_whole)
        };
        let store = |index: usize| {
            let is_used_later = plan.subpasses[number + 1..].iter().any(|later| later.uses(index));
            let is_kept = plan.attachments[index].contents & contents::STORE != 0 || !is_whole || has_terrain;
            if is_kept || is_used_later { StoreOp::Store } else { StoreOp::Discard }
        };
        fn load<V: Default>(clears: (bool, bool), is_loaded: bool, value: V) -> LoadOp<V> {
            match clears {
                (true, true) => LoadOp::Clear(value),
                // What is in there doesn't matter. Clearing is faster than loading.
                (false, true) if !is_loaded => LoadOp::Clear(V::default()),
                _ => LoadOp::Load,
            }
        }
        let is_loaded = |index: usize| !is_first_use(index) || plan.attachments[index].contents & contents::LOAD != 0;

        let colors: Vec<_> = subpass
            .colors
            .iter()
            .map(|color| {
                let index = (*color)?;
                let attachment = &plan.attachments[index];
                Some(wgpu::RenderPassColorAttachment {
                    view: &attachment.view,
                    depth_slice: None,
                    resolve_target: None,
                    ops: Operations {
                        load: load(clears(index), is_loaded(index), color_of(attachment.color)),
                        store: store(index),
                    },
                })
            })
            .collect();
        let depth_stencil = subpass.depth.map(|index| {
            let attachment = &plan.attachments[index];
            let (clears, is_loaded, store) = (clears(index), is_loaded(index), store(index));
            wgpu::RenderPassDepthStencilAttachment {
                view: &attachment.view,
                depth_ops: attachment
                    .format
                    .has_depth_aspect()
                    .then(|| Operations { load: load(clears, is_loaded, attachment.depth), store }),
                stencil_ops: attachment
                    .format
                    .has_stencil_aspect()
                    .then(|| Operations { load: load(clears, is_loaded, attachment.stencil), store }),
            }
        });
        let label = self.gpu.label(&plan.name);
        let missing = self.terrain.as_ref().and_then(|terrain| terrain.missing.clone());
        let descriptor = wgpu::RenderPassDescriptor {
            label,
            color_attachments: &colors,
            depth_stencil_attachment: depth_stencil,
            occlusion_query_set: missing.as_ref(),
            ..Default::default()
        };
        let mut raw = self.encoder()?.begin_render_pass(&descriptor).forget_lifetime();

        if !is_whole {
            let formats: Vec<_> =
                subpass.colors.iter().map(|color| color.map(|index| plan.attachments[index].format)).collect();
            let depth_format = subpass.depth.map(|index| plan.attachments[index].format);
            let mut clear = |what| {
                let task = ClearInPass { colors: &formats, depth: depth_format, area: plan.area, what };
                self.tools.clear_in_pass(self.gpu, &mut raw, task)
            };
            for (slot, index) in subpass.colors.iter().enumerate() {
                if let Some(index) = index.filter(|index| clears(*index).0) {
                    clear(crate::tools::ClearWhat::Color(slot, plan.attachments[index].color))?;
                }
            }
            if let Some(index) = subpass.depth.filter(|index| clears(*index).0) {
                clear(crate::tools::ClearWhat::Depth(plan.attachments[index].depth))?;
            }
            raw.set_viewport(0.0, 0.0, plan.whole.width as f32, plan.whole.height as f32, 0.0, 1.0);
        }
        Ok(raw)
    }

    pub(super) fn next_subpass(&mut self) -> Result<(), CommandError> {
        if self.is_in_broken_pass {
            return Ok(());
        }
        self.interrupt(|recorder, plan, subpass| {
            let next = subpass + 1;
            if next >= plan.subpasses.len() {
                return Err(CommandError::Unsupported("more subpasses than announced".to_owned()));
            }
            Ok((next, recorder.begin_subpass(plan, next, false)?))
        })
    }

    /// Ends wgpu's pass, and goes on with another one for a subpass.
    fn interrupt(
        &mut self,
        next: impl FnOnce(&mut Self, &Plan, usize) -> Result<(usize, wgpu::RenderPass<'static>), CommandError>,
    ) -> Result<(), CommandError> {
        let mut pass = self.pass.take().ok_or(CommandError::NoPass)?;
        pass.mark(&mut self.sheet);
        let Pass { raw, plan, subpass, viewport, scissor, bound, vertex_buffers, index_buffer, .. } = pass;
        // This ends the old pass.
        drop(raw);
        self.is_in_broken_pass = true;
        let (subpass, mut raw) = next(self, &plan, subpass)?;
        // Everything but the pipeline stays set.
        raw.set_viewport(viewport.x as f32, viewport.y as f32, viewport.width as f32, viewport.height as f32, 0.0, 1.0);
        raw.set_scissor_rect(scissor.x, scissor.y, scissor.width, scissor.height);
        for (slot, buffer) in vertex_buffers.iter().enumerate() {
            if let Some((buffer, offset, bytes)) = *buffer {
                let buffer = self.tables.buffers.get(buffer)?;
                raw.set_vertex_buffer(slot as u32, buffer.raw.slice(offset..offset + bytes));
            }
        }
        if let Some((buffer, format)) = index_buffer {
            raw.set_index_buffer(self.tables.buffers.get(buffer)?.raw.slice(..), format);
        }
        self.pass = Some(Pass {
            raw,
            plan,
            subpass,
            viewport,
            scissor,
            pipeline: None,
            bound,
            is_outdated: [true; 2],
            vertex_buffers,
            index_buffer,
            has_drawn: false,
            is_rest: false,
        });
        self.is_in_broken_pass = false;
        Ok(())
    }

    /// The world is drawn next. What is hidden can be left out from here on, if the game has said before what it draws.
    pub(super) fn begin_terrain(&mut self, words: &mut Words) -> Result<(), CommandError> {
        self.step = None;
        let is_solid = words.word()? != 0;
        let mut source = || Ok::<_, CommandError>((words.handle()?, words.long()?));
        self.camera = Some([source()?, source()?, source()?]);
        if let (Some(pass), Some(terrain)) = (&self.pass, &self.terrain) {
            self.step = if is_solid {
                pass.whole_depth().map(|_| Step::Guess)
            } else {
                terrain.is_complete.then_some(Step::Rest)
            };
        }
        Ok(())
    }

    /// Returns whether everything since the beginning has to be done once more, for what is missing.
    pub(super) fn end_terrain(&mut self) -> Result<bool, CommandError> {
        if self.step != Some(Step::Guess) || self.is_in_broken_pass {
            return Ok(false);
        }
        self.step = None;
        let depth = self.pass.as_ref().and_then(Pass::whole_depth);
        let mut looked = Ok(());
        self.interrupt(|recorder, plan, subpass| {
            looked = recorder.look(depth);
            Ok((subpass, recorder.begin_subpass(plan, subpass, true)?))
        })?;
        match looked {
            Ok(()) => self.step = Some(Step::Rest),
            // Then all of it is drawn as the game says, so that nothing is missing.
            Err(error) => self.gpu.messages.add(Severity::Error, format!("looking for what is hidden: {error}")),
        }
        if let Some(pass) = &mut self.pass {
            pass.is_rest = true;
        }
        Ok(true)
    }

    /// Finds out what of the world is still missing in the picture.
    fn look(&mut self, depth: Option<Handle<View>>) -> Result<(), CommandError> {
        self.mark(|| "between the steps");
        let missing = |what: &str| CommandError::Missing(what.to_owned());
        let encoder = self.encoder.as_mut().ok_or(CommandError::NoPass)?;
        let terrain = self.terrain.as_mut().ok_or_else(|| missing("the world"))?;
        let camera = self.camera.ok_or_else(|| missing("the camera"))?;
        let depth = depth.ok_or_else(|| missing("the whole depth"))?;
        let [projection, view, globals] =
            camera.map(|(buffer, offset)| self.tables.buffers.get(buffer).map(|buffer| (buffer, offset)));
        let target = self.tables.views.get(depth)?;
        let depth = Depth { handle: depth, view: &target.sampled, width: target.width, height: target.height };
        self.tools.culling.look(self.gpu, encoder, terrain, [projection?, view?, globals?], depth)?;
        self.mark(|| "looking for what is missing");
        Ok(())
    }

    /// Everything that was left out is drawn after all, if somebody wants to know whether that was right.
    pub(super) fn begin_check(&mut self) -> bool {
        if self.step != Some(Step::Rest) || self.terrain.as_ref().is_none_or(|terrain| terrain.missing.is_none()) {
            return false;
        }
        let part = self.tools.culling.check.as_mut().and_then(|check| check.next_part(self.submission));
        let (Some(part), Some(pass)) = (part, &mut self.pass) else {
            return false;
        };
        pass.raw.begin_occlusion_query(part);
        self.step = Some(Step::Check);
        true
    }

    pub(super) fn end_check(&mut self) {
        if let Some(pass) = &mut self.pass {
            pass.raw.end_occlusion_query();
        }
    }

    pub(super) fn end_rest(&mut self) {
        if let Some(pass) = &mut self.pass {
            pass.mark(&mut self.sheet);
            pass.is_rest = false;
        }
    }

    pub(super) fn end_pass(&mut self) -> Result<(), CommandError> {
        if std::mem::take(&mut self.is_in_broken_pass) {
            self.pass = None;
            return Ok(());
        }
        let mut pass = self.pass.take().ok_or(CommandError::NoPass)?;
        pass.mark(&mut self.sheet);
        Ok(())
    }

    pub(super) fn run_in_pass(&mut self, command: Command, words: &mut Words) -> Result<(), CommandError> {
        if self.is_in_broken_pass {
            return Ok(());
        }
        let pass = self.pass.as_mut().ok_or(CommandError::NoPass)?;
        match command {
            Command::SetPipeline => {
                let pipelines = self.pipelines.lock().unwrap_or_else(PoisonError::into_inner);
                let pipeline = pipelines.get(words.handle()?)?.clone();
                drop(pipelines);
                pass.mark(&mut self.sheet);
                let has_depth = pass.has_depth();
                pass.raw.set_pipeline(&pipeline.variant(has_depth).raw);
                if pipeline.stencil_reference != 0 {
                    pass.raw.set_stencil_reference(pipeline.stencil_reference);
                }
                pass.pipeline = Some(pipeline);
                pass.bound.clear();
                pass.is_outdated = [true; 2];
            }
            Command::SetBuffer => {
                let binding = words.word()?;
                let (buffer, offset, bytes) = (words.handle()?, words.long()?, words.long()?);
                pass.bind(binding, Bound::Buffer { buffer, offset, bytes });
            }
            Command::SetTexture => {
                let binding = words.word()?;
                pass.bind(binding, Bound::Texture { view: words.handle()?, sampler: words.handle()? });
            }
            Command::SetImmediates => {
                let bytes: Vec<u8> = words.rest().iter().flat_map(|word| word.to_ne_bytes()).collect();
                pass.raw.set_immediates(0, &bytes);
            }
            Command::SetViewport => {
                let area = Area::read(words)?;
                pass.viewport = area;
                let [x, y, width, height] = [area.x, area.y, area.width, area.height].map(|number| number as f32);
                pass.raw.set_viewport(x, y, width, height, 0.0, 1.0);
            }
            Command::SetScissor => pass.set_scissor(Area::read(words)?),
            Command::ResetScissor => pass.set_scissor(pass.plan.area),
            Command::SetVertexBuffer => {
                let slot = words.word()?;
                let (handle, offset, bytes) = (words.handle()?, words.long()?, words.long()?);
                let buffer = self.tables.buffers.get(handle)?;
                pass.raw.set_vertex_buffer(slot, buffer.raw.slice(offset..offset + bytes));
                let index = slot as usize;
                if pass.vertex_buffers.len() <= index {
                    pass.vertex_buffers.resize(index + 1, None);
                }
                pass.vertex_buffers[index] = Some((handle, offset, bytes));
            }
            Command::SetIndexBuffer => {
                let (handle, kind) = (words.handle()?, words.word()?);
                let (_, format) = INDEX_TYPES
                    .get(kind as usize)
                    .ok_or_else(|| CommandError::Unsupported("this kind of indices".to_owned()))?;
                pass.raw.set_index_buffer(self.tables.buffers.get(handle)?.raw.slice(..), *format);
                pass.index_buffer = Some((handle, *format));
            }
            Command::PushGroup => {
                let name = words.text()?;
                if self.gpu.debug {
                    pass.raw.push_debug_group(&name);
                }
            }
            Command::PopGroup => {
                if self.gpu.debug {
                    pass.raw.pop_debug_group();
                }
            }
            _ => return self.draw(command, words),
        }
        Ok(())
    }

    fn draw(&mut self, command: Command, words: &mut Words) -> Result<(), CommandError> {
        let pass = self.pass.as_mut().ok_or(CommandError::NoPass)?;
        let pipeline = pass.pipeline.clone().ok_or_else(|| CommandError::Missing("the pipeline".to_owned()))?;
        for (index, group) in pipeline.groups.iter().enumerate() {
            if let Some(group) = group
                && pass.is_outdated[index]
            {
                let (bind_group, offsets) = self.bind_groups.get(self.gpu, self.tables, group, &pass.bound)?;
                pass.raw.set_bind_group(index as u32, bind_group, offsets);
                pass.is_outdated[index] = false;
            }
        }
        if !matches!(command, Command::Draw | Command::MultiDraw | Command::DrawIndirect)
            && let Some((_, format)) = pass.index_buffer
            && let Some(right) = pipeline.variant(pass.has_depth()).for_strips(format)
        {
            pass.raw.set_pipeline(right);
        }
        if !std::mem::replace(&mut pass.has_drawn, true)
            && let Some(sheet) = &mut self.sheet
        {
            sheet.count(&mut pass.raw);
        }
        let range = |first: u32, count: u32| first..first.saturating_add(count);
        match command {
            Command::Draw | Command::MultiDraw => {
                let single;
                let ([instances, first_instance], draws) = if command == Command::Draw {
                    let [vertices, instances, first_vertex, first_instance] = words.words()?;
                    single = [first_vertex, vertices];
                    ([instances, first_instance], single.as_slice())
                } else {
                    (words.words()?, words.rest())
                };
                let instances = range(first_instance, instances);
                let (draws, _) = draws.as_chunks();
                if pipeline.is_fan {
                    // Each triangle has the first corner of the fan, and two that follow each other.
                    let longest = draws.iter().map(|[_, vertices]| *vertices).max().unwrap_or(0);
                    let indices = self.tools.fan_indices(self.gpu, longest);
                    pass.raw.set_index_buffer(indices.slice(..), IndexFormat::Uint32);
                    for [first_vertex, vertices] in draws {
                        let indices = 0..vertices.saturating_sub(2) * 3;
                        pass.raw.draw_indexed(indices, *first_vertex as i32, instances.clone());
                    }
                    if let Some((buffer, format)) = pass.index_buffer {
                        pass.raw.set_index_buffer(self.tables.buffers.get(buffer)?.raw.slice(..), format);
                    }
                } else {
                    for [first_vertex, vertices] in draws {
                        pass.raw.draw(range(*first_vertex, *vertices), instances.clone());
                    }
                }
            }
            _ if pipeline.is_fan => {
                return Err(CommandError::Unsupported("a fan with indices or from a buffer".to_owned()));
            }
            Command::DrawIndexed => {
                let [indices, instances, first_index, offset, first_instance] = words.words()?;
                pass.raw.draw_indexed(range(first_index, indices), offset as i32, range(first_instance, instances));
            }
            Command::MultiDrawIndexed => {
                let [instances, first_instance] = words.words()?;
                let instances = range(first_instance, instances);
                let (draws, _) = words.rest().as_chunks();
                for [first_index, indices, offset] in draws {
                    pass.raw.draw_indexed(range(*first_index, *indices), *offset as i32, instances.clone());
                }
            }
            Command::DrawIndirect | Command::DrawIndexedIndirect => {
                let (buffer, offset, draws): (Handle<Buffer>, _, _) = (words.handle()?, words.long()?, words.word()?);
                if let (Command::DrawIndexedIndirect, Some(step), Some(terrain)) = (command, self.step, &self.terrain)
                    && let Some((chosen, offset)) = terrain.chosen(step, buffer, offset, draws)
                {
                    pass.raw.multi_draw_indexed_indirect(chosen, offset, draws);
                    return Ok(());
                }
                let buffer = &self.tables.buffers.get(buffer)?.raw;
                if command == Command::DrawIndirect {
                    pass.raw.multi_draw_indirect(buffer, offset, draws);
                } else {
                    pass.raw.multi_draw_indexed_indirect(buffer, offset, draws);
                }
            }
            _ => return Err(CommandError::Unsupported("this command in a pass".to_owned())),
        }
        Ok(())
    }
}

impl Pass {
    fn bind(&mut self, binding: u32, value: Bound) {
        let index = binding as usize;
        if self.bound.len() <= index {
            self.bound.resize(index + 1, Bound::Nothing);
        }
        let group = if matches!(value, Bound::Buffer { .. }) { crate::spirv::BUFFERS } else { crate::spirv::TEXTURES };
        self.is_outdated[group as usize] = true;
        self.bound[index] = value;
    }

    fn set_scissor(&mut self, area: Area) {
        self.scissor = area;
        self.raw.set_scissor_rect(area.x, area.y, area.width, area.height);
    }
}
