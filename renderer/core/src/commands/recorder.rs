//! Turns the game's commands into wgpu's.

use std::sync::{Arc, Mutex, PoisonError};

use wgpu::{BufferTransition, BufferUses, CommandBuffer, CommandEncoder};

use super::copies::Waiting;
use super::passes::Pass;
use super::{Command, CommandError, Commands, Words};
use crate::bindings::BindGroups;
use crate::culling::{Step, Terrain, Wanted};
use crate::gpu::Gpu;
use crate::handles::{Handle, Table};
use crate::messages::Severity;
use crate::pipeline::Pipeline;
use crate::profile::Sheet;
use crate::queries::Queries;
use crate::resources::{Buffer, Sampler, Texture, View};
use crate::surface::Surface;
use crate::tools::Tools;

/// Everything that the game has created and not destroyed yet, except for pipelines.
#[derive(Default)]
pub struct Tables {
    pub buffers: Table<Buffer>,
    pub textures: Table<Texture>,
    pub views: Table<View>,
    pub samplers: Table<Sampler>,
    pub queries: Table<Queries>,
    pub surfaces: Table<Surface>,
    /// Textures that have to be cleared before they are used the next time.
    pub(super) clears: Vec<Waiting>,
}

/// Records one submission.
pub struct Recorder<'a> {
    pub(super) gpu: &'a Gpu,
    pub(super) tables: &'a mut Tables,
    pub(super) pipelines: &'a Mutex<Table<Arc<Pipeline>>>,
    pub(super) bind_groups: &'a mut BindGroups,
    pub(super) tools: &'a mut Tools,
    /// What is drawn of the world.
    pub(super) terrain: Option<Terrain>,
    /// Which of its lists the draws come from at the moment. None for the game's own.
    pub(super) step: Option<Step>,
    /// Buffers and offsets of what the game's shader for the world reads about the camera.
    pub(super) camera: Option<[(Handle<Buffer>, u64); 3]>,
    /// The number of this submission.
    pub(super) submission: u64,
    /// For what comes before everything else.
    first: Option<CommandEncoder>,
    pub(super) encoder: Option<CommandEncoder>,
    pub(super) pass: Option<Pass>,
    /// A pass that couldn't be started. What it should have drawn is left out without further words.
    pub(super) is_in_broken_pass: bool,
    /// Buffers with something new that the processor wants to read.
    pub(super) read_back: Vec<wgpu::Buffer>,
    garbage: Garbage,
    /// For noting down when each part was done.
    pub(super) sheet: Option<&'a mut Sheet>,
}

/// What the game has destroyed while the commands were recorded. The same submission may still use it.
#[derive(Default)]
pub struct Garbage {
    buffers: Vec<wgpu::Buffer>,
    textures: Vec<wgpu::Texture>,
}

impl Garbage {
    /// Gives the memory back as soon as the graphics card is done with it, even if something else in here still
    /// refers to it, like a bind group from earlier. May only be called after the submission.
    pub fn clear(self) {
        self.buffers.iter().for_each(wgpu::Buffer::destroy);
        self.textures.iter().for_each(wgpu::Texture::destroy);
    }
}

impl<'a> Recorder<'a> {
    pub fn new(
        gpu: &'a Gpu,
        tables: &'a mut Tables,
        pipelines: &'a Mutex<Table<Arc<Pipeline>>>,
        bind_groups: &'a mut BindGroups,
        tools: &'a mut Tools,
        submission: u64,
        sheet: Option<&'a mut Sheet>,
    ) -> Self {
        Self {
            gpu,
            tables,
            pipelines,
            bind_groups,
            tools,
            terrain: None,
            step: None,
            camera: None,
            submission,
            first: None,
            encoder: None,
            pass: None,
            is_in_broken_pass: false,
            read_back: Vec::new(),
            garbage: Garbage::default(),
            sheet,
        }
    }

    /// Records everything and returns what has to be submitted, in this order. Commands that can't be done are left
    /// out and reported.
    pub fn record(mut self, commands: &[u32]) -> (Vec<CommandBuffer>, Garbage) {
        self.run_all(Commands(commands));
        if self.pass.take().is_some() {
            self.gpu.messages.add(Severity::Error, "the last pass wasn't ended");
        }
        self.finish()
    }

    fn run_all(&mut self, mut commands: Commands) {
        // What comes after the beginning of the terrain.
        let mut terrain = Commands(&[]);
        while let (rest, Some(command)) = (commands, commands.next()) {
            let result = command.and_then(|(command, mut words)| {
                let result = match command {
                    Command::BeginTerrain => {
                        terrain = commands;
                        self.begin_terrain(&mut words)
                    }
                    Command::EndTerrain => {
                        let terrain = Commands(&terrain.0[..terrain.0.len() - rest.0.len()]);
                        self.end_terrain().map(|has_rest| self.draw_rest(terrain, has_rest))
                    }
                    Command::BeginPass => self.settle_for_pass(commands).and_then(|()| self.begin_pass(&mut words)),
                    _ => self.run(command, &mut words),
                };
                result.map_err(|error| {
                    let place = self.pass.as_ref().map(|pass| pass.describe()).unwrap_or_default();
                    CommandError::Unsupported(format!("{}{place}: {error}", command.name()))
                })
            });
            if let Err(error) = result {
                self.gpu.messages.add(Severity::Error, error.to_string());
            }
        }
    }

    /// Draws the world with the other lists.
    fn draw_rest(&mut self, commands: Commands, has_rest: bool) {
        if has_rest {
            self.repeat(commands);
            self.end_rest();
        }
        if self.begin_check() {
            self.repeat(commands);
            self.end_check();
        }
        self.step = None;
    }

    fn repeat(&mut self, commands: Commands) {
        for (command, mut words) in commands.flatten().filter(|(command, _)| command.can_be_repeated()) {
            // If something is wrong, that was already reported the first time.
            let _ = self.run(command, &mut words);
        }
    }

    fn run(&mut self, command: Command, words: &mut Words) -> Result<(), CommandError> {
        match command {
            Command::CopyBuffer => self.copy_buffer(words, false),
            Command::FillBuffer => self.copy_buffer(words, true),
            Command::CopyBufferToTexture => self.copy_buffer_to_texture(words),
            Command::CopyTextureToBuffer => self.copy_texture_to_buffer(words),
            Command::CopyTexture => self.copy_texture(words),
            Command::ClearColor => self.clear_color(words),
            Command::ClearDepth => self.clear_depth(words),
            Command::ClearStencil => self.clear_stencil(words),
            Command::NextSubpass => self.next_subpass(),
            Command::EndPass => self.end_pass(),
            Command::PrepareTerrain => self.prepare_terrain(words),
            Command::WriteTimestamp => self.write_timestamp(words),
            Command::DrawToSurface => self.draw_to_surface(words),
            Command::DestroyBuffer => {
                self.garbage.buffers.push(self.tables.buffers.remove(words.handle()?)?.raw);
                Ok(())
            }
            Command::DestroyTexture => {
                let texture = self.tables.textures.remove(words.handle()?)?.raw;
                self.tables.clears.retain(|waiting| waiting.texture != texture);
                self.garbage.textures.push(texture);
                Ok(())
            }
            Command::DestroyView => {
                self.tables.views.remove(words.handle()?)?;
                Ok(())
            }
            Command::DestroySampler => {
                self.tables.samplers.remove(words.handle()?)?;
                Ok(())
            }
            Command::DestroyQueries => {
                self.garbage.buffers.push(self.tables.queries.remove(words.handle()?)?.values.raw);
                Ok(())
            }
            Command::DestroyPipeline => {
                let mut pipelines = self.pipelines.lock().unwrap_or_else(PoisonError::into_inner);
                pipelines.remove(words.handle()?)?;
                Ok(())
            }
            _ => self.run_in_pass(command, words),
        }
    }

    /// An error in the middle of a pass, where nothing but drawing is possible.
    pub(super) fn encoder_is_free(&self) -> Result<(), CommandError> {
        if self.pass.is_some() { Err(CommandError::InPass) } else { Ok(()) }
    }

    pub(super) fn encoder(&mut self) -> Result<&mut CommandEncoder, CommandError> {
        self.encoder_is_free()?;
        let new = || {
            let mut encoder = self.gpu.device.create_command_encoder(&Default::default());
            if let Some(sheet) = &mut self.sheet {
                sheet.mark(&mut encoder, "start");
            }
            encoder
        };
        Ok(self.encoder.get_or_insert_with(new))
    }

    /// Notes down what was done outside of passes since the last time.
    pub(super) fn mark<T: Into<String>>(&mut self, part: impl FnOnce() -> T) {
        if let (Some(sheet), Some(encoder)) = (&mut self.sheet, &mut self.encoder) {
            sheet.mark(encoder, part());
        }
    }

    pub(super) fn first_encoder(&mut self) -> &mut CommandEncoder {
        let new = || self.gpu.device.create_command_encoder(&Default::default());
        self.first.get_or_insert_with(new)
    }

    fn prepare_terrain(&mut self, words: &mut Words) -> Result<(), CommandError> {
        self.terrain = None;
        self.encoder()?;
        self.mark(|| "before choosing");
        let (draws, offset) = (words.handle()?, words.long()?);
        let [count, solid] = words.words()?;
        let (sections, sections_offset) = (self.tables.buffers.get(words.handle()?)?, words.long()?);
        let wanted = Wanted {
            draws: (draws, self.tables.buffers.get(draws)?, offset),
            count,
            solid,
            sections: (sections, sections_offset),
            section_words: words.word()?,
            boxes: words.rest(),
        };
        let encoder = self.encoder.as_mut().expect("it was just created");
        self.terrain = self.tools.culling.guess(self.gpu, encoder, &wanted, self.submission)?;
        self.mark(|| "choosing");
        Ok(())
    }

    fn write_timestamp(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (handle, index): (Handle<Queries>, u32) = (words.handle()?, words.word()?);
        self.tables.queries.get_mut(handle)?.start(index, self.submission)?;
        let raw = self.tables.queries.get(handle)?.raw.clone();
        match &mut self.pass {
            Some(pass) => pass.raw.write_timestamp(&raw, index),
            None => self.encoder()?.write_timestamp(&raw, index),
        }
        Ok(())
    }

    fn draw_to_surface(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (surface, view): (Handle<Surface>, Handle<View>) = (words.handle()?, words.handle()?);
        let texture = self.tables.views.get(view)?.texture.clone();
        self.settle(&texture)?;
        self.encoder()?;
        self.mark(|| "before the window");
        let encoder = self.encoder.as_mut().expect("it was just created");
        let shown = (view, self.tables.views.get(view)?);
        self.tools.draw_to_surface(self.gpu, encoder, self.tables.surfaces.get(surface)?, shown);
        self.mark(|| "window");
        Ok(())
    }

    fn finish(mut self) -> (Vec<CommandBuffer>, Garbage) {
        for queries in self.tables.queries.iter_mut() {
            if queries.has_new(self.submission) {
                let new = || self.gpu.device.create_command_encoder(&Default::default());
                queries.collect(self.encoder.get_or_insert_with(new), self.submission);
                self.read_back.push(queries.values.raw.clone());
            }
        }
        if let (Some(terrain), Some(encoder)) = (&self.terrain, &mut self.encoder) {
            match self.tools.culling.finish(self.gpu, encoder, terrain) {
                Ok(buffers) => self.read_back.extend(buffers),
                Err(error) => self.gpu.messages.add(Severity::Error, format!("checking the world: {error}")),
            }
        }
        self.mark(|| "at the end");
        if let (Some(sheet), Some(encoder)) = (&mut self.sheet, &mut self.encoder) {
            self.read_back.extend(sheet.finish(encoder));
        }
        if let Some(encoder) = &mut self.encoder
            && !self.read_back.is_empty()
        {
            let transitions =
                self.read_back.iter().map(|buffer| BufferTransition { buffer, state: BufferUses::MAP_READ });
            encoder.transition_resources(transitions, std::iter::empty());
        }
        (self.first.into_iter().chain(self.encoder).map(CommandEncoder::finish).collect(), self.garbage)
    }
}
