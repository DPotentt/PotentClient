//! Copies between buffers and textures, and clearing.

use wgpu::{
    CommandEncoder, Extent3d, LoadOp, Operations, Origin3d, StoreOp, TexelCopyBufferInfo, TexelCopyBufferLayout,
    TexelCopyTextureInfo, TextureAspect,
};

use super::passes::color_of;
use super::{Command, CommandError, Commands, Recorder, Words};
use crate::handles::Handle;
use crate::resources::{Buffer, Texture, target};
use crate::tools::BYTES_WIDTH;

/// wgpu copies only whole groups of this many bytes from buffer to buffer.
const GROUP: u64 = wgpu::COPY_BUFFER_ALIGNMENT;

fn pixels(texture: &wgpu::Texture, mip_level: u32, [x, y, z]: [u32; 3]) -> TexelCopyTextureInfo<'_> {
    TexelCopyTextureInfo { texture, mip_level, origin: Origin3d { x, y, z }, aspect: TextureAspect::All }
}

fn area(width: u32, height: u32) -> Extent3d {
    Extent3d { width, height, depth_or_array_layers: 1 }
}

/// What to put into a texture.
#[derive(Clone, Copy)]
pub(super) enum Clearing {
    Color([f32; 4]),
    Depth(f32),
    Stencil(u32),
}

/// A texture that has to be cleared before it's used the next time.
pub struct Waiting {
    pub(super) texture: wgpu::Texture,
    pub(super) with: Clearing,
}

impl Recorder<'_> {
    pub(super) fn copy_buffer(&mut self, words: &mut Words, first: bool) -> Result<(), CommandError> {
        let (source, source_offset): (Handle<Buffer>, _) = (words.handle()?, words.long()?);
        let (target, target_offset, bytes): (Handle<Buffer>, _, _) = (words.handle()?, words.long()?, words.long()?);
        let (source, target) = (self.tables.buffers.get(source)?.clone(), self.tables.buffers.get(target)?.clone());
        if bytes == 0 {
            return Ok(());
        }

        // Whole groups of bytes can be copied directly. The end of a buffer counts as one: behind it is some room.
        let is_even = source_offset.is_multiple_of(GROUP) && target_offset.is_multiple_of(GROUP);
        let whole = if !is_even {
            0
        } else if target_offset + bytes >= target.size {
            bytes.next_multiple_of(GROUP).min(source.raw.size() - source_offset) / GROUP * GROUP
        } else {
            bytes / GROUP * GROUP
        };
        let scratch = (whole < bytes).then(|| self.tools.bytes(self.gpu));
        let encoder = if first { self.first_encoder() } else { self.encoder()? };
        if whole > 0 {
            encoder.copy_buffer_to_buffer(&source.raw, source_offset, &target.raw, target_offset, whole);
        }
        if let Some(scratch) = scratch {
            let (source, target) = ((&source.raw, source_offset), (&target.raw, target_offset));
            copy_bytes(encoder, &scratch, source, target, whole..bytes);
        }
        if target.is_read {
            self.read_back.push(target.raw);
        }
        Ok(())
    }

    pub(super) fn copy_buffer_to_texture(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (buffer, offset, row): (Handle<Buffer>, _, _) = (words.handle()?, words.long()?, words.word()?);
        let (texture, [mip, layer, x, y, width, height]): (Handle<Texture>, _) = (words.handle()?, words.words()?);
        let (buffer, texture) = (self.tables.buffers.get(buffer)?.clone(), self.tables.textures.get(texture)?.clone());
        let bytes_per_row = Some(row * texture.pixel_bytes);
        self.settle(&texture.raw)?;
        self.encoder()?.copy_buffer_to_texture(
            TexelCopyBufferInfo {
                buffer: &buffer.raw,
                layout: TexelCopyBufferLayout { offset, bytes_per_row, rows_per_image: None },
            },
            pixels(&texture.raw, mip, [x, y, layer]),
            area(width, height),
        );
        Ok(())
    }

    pub(super) fn copy_texture_to_buffer(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (texture, [mip, x, y, width, height]): (Handle<Texture>, _) = (words.handle()?, words.words()?);
        let (buffer, offset): (Handle<Buffer>, _) = (words.handle()?, words.long()?);
        let (buffer, texture) = (self.tables.buffers.get(buffer)?.clone(), self.tables.textures.get(texture)?.clone());
        let bytes_per_row = Some(width * texture.pixel_bytes);
        self.settle(&texture.raw)?;
        self.encoder()?.copy_texture_to_buffer(
            pixels(&texture.raw, mip, [x, y, 0]),
            TexelCopyBufferInfo {
                buffer: &buffer.raw,
                layout: TexelCopyBufferLayout { offset, bytes_per_row, rows_per_image: None },
            },
            area(width, height),
        );
        if buffer.is_read {
            self.read_back.push(buffer.raw);
        }
        Ok(())
    }

    pub(super) fn copy_texture(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (source, target): (Handle<Texture>, Handle<Texture>) = (words.handle()?, words.handle()?);
        let [mip, target_x, target_y, source_x, source_y, width, height] = words.words()?;
        let (source, target) = (self.tables.textures.get(source)?.clone(), self.tables.textures.get(target)?.clone());
        let (from, to) = (source.raw.format(), target.raw.format());
        if from.remove_srgb_suffix() != to.remove_srgb_suffix() {
            return Err(CommandError::Unsupported(format!("copying from {from:?} to {to:?}")));
        }
        self.settle(&source.raw)?;
        self.settle(&target.raw)?;
        self.encoder()?.copy_texture_to_texture(
            pixels(&source.raw, mip, [source_x, source_y, 0]),
            pixels(&target.raw, mip, [target_x, target_y, 0]),
            area(width, height),
        );
        Ok(())
    }

    pub(super) fn clear_color(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (texture, color) = (words.handle()?, words.decimals()?);
        self.clear(texture, Clearing::Color(color))
    }

    pub(super) fn clear_depth(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (texture, [depth]) = (words.handle()?, words.decimals()?);
        self.clear(texture, Clearing::Depth(depth))
    }

    pub(super) fn clear_stencil(&mut self, words: &mut Words) -> Result<(), CommandError> {
        let (texture, value) = (words.handle()?, words.word()?);
        self.clear(texture, Clearing::Stencil(value))
    }

    /// Clears a texture, but only when it's used the next time. Many are cleared twice before anybody looks, and for a
    /// pass that draws into it, clearing it first costs nothing.
    fn clear(&mut self, texture: Handle<Texture>, with: Clearing) -> Result<(), CommandError> {
        let texture = self.tables.textures.get(texture)?.clone();
        self.encoder_is_free()?;
        let (raw, format) = (&texture.raw, texture.raw.format());
        let is_simple = raw.mip_level_count() == 1 && raw.depth_or_array_layers() == 1;
        if !is_simple || format.has_depth_aspect() && format.has_stencil_aspect() {
            return self.clear_now(&texture.raw, with);
        }
        self.tables.clears.retain(|waiting| waiting.texture != texture.raw);
        self.tables.clears.push(Waiting { texture: texture.raw, with });
        Ok(())
    }

    /// Clears a texture now if that was put off.
    pub(super) fn settle(&mut self, texture: &wgpu::Texture) -> Result<(), CommandError> {
        match self.tables.clears.iter().position(|waiting| waiting.texture == *texture) {
            Some(index) => {
                let with = self.tables.clears.swap_remove(index).with;
                self.clear_now(texture, with)
            }
            None => Ok(()),
        }
    }

    /// The same for every texture that is read in the pass that begins now. In the middle of it, that isn't possible.
    pub(super) fn settle_for_pass(&mut self, commands: Commands) -> Result<(), CommandError> {
        if self.tables.clears.is_empty() {
            return Ok(());
        }
        let mut read = Vec::new();
        for (command, mut words) in commands.flatten().take_while(|(command, _)| *command != Command::EndPass) {
            if command == Command::SetTexture {
                let _binding = words.word()?;
                if let Ok(view) = self.tables.views.get(words.handle()?)
                    && self.tables.clears.iter().any(|waiting| waiting.texture == view.texture)
                {
                    read.push(view.texture.clone());
                }
            }
        }
        read.iter().try_for_each(|texture| self.settle(texture))
    }

    /// Clears all levels. A pass that draws nothing is the fastest way to do that on every graphics card.
    fn clear_now(&mut self, texture: &wgpu::Texture, with: Clearing) -> Result<(), CommandError> {
        fn put<V>(value: V) -> Option<Operations<V>> {
            Some(Operations { load: LoadOp::Clear(value), store: StoreOp::Store })
        }
        for mip in 0..texture.mip_level_count() {
            let view = &target(texture, mip);
            let mut colors = [None];
            let mut depth_stencil = None;
            match with {
                Clearing::Color(color) => {
                    let ops = Operations { load: LoadOp::Clear(color_of(color)), store: StoreOp::Store };
                    let depth_slice = None;
                    colors[0] = Some(wgpu::RenderPassColorAttachment { view, depth_slice, resolve_target: None, ops });
                }
                // The other half of a texture with both stays as it is.
                Clearing::Depth(_) | Clearing::Stencil(_) => {
                    let format = texture.format();
                    let keep = Operations { load: LoadOp::Load, store: StoreOp::Store };
                    let mut depth_ops = format.has_depth_aspect().then_some(keep);
                    let keep = Operations { load: LoadOp::Load, store: StoreOp::Store };
                    let mut stencil_ops = format.has_stencil_aspect().then_some(keep);
                    match with {
                        Clearing::Depth(depth) => depth_ops = put(depth),
                        Clearing::Stencil(value) => stencil_ops = put(value),
                        Clearing::Color(_) => unreachable!("that is the other case"),
                    }
                    depth_stencil = Some(wgpu::RenderPassDepthStencilAttachment { view, depth_ops, stencil_ops });
                }
            }
            let color_attachments: &[_] = if depth_stencil.is_some() { &[] } else { &colors };
            drop(self.encoder()?.begin_render_pass(&wgpu::RenderPassDescriptor {
                color_attachments,
                depth_stencil_attachment: depth_stencil,
                ..Default::default()
            }));
        }
        Ok(())
    }
}

/// Copies single bytes, which wgpu only does between a buffer and a texture. That is slow, but the game has uneven
/// numbers of bytes almost never, and never many of them.
fn copy_bytes(
    encoder: &mut CommandEncoder,
    scratch: &wgpu::Texture,
    (source, source_offset): (&wgpu::Buffer, u64),
    (target, target_offset): (&wgpu::Buffer, u64),
    range: std::ops::Range<u64>,
) {
    for start in range.clone().step_by(BYTES_WIDTH as usize) {
        let size = area((range.end - start).min(BYTES_WIDTH.into()) as u32, 1);
        let place = |buffer, offset| TexelCopyBufferInfo {
            buffer,
            layout: TexelCopyBufferLayout { offset: offset + start, bytes_per_row: None, rows_per_image: None },
        };
        encoder.copy_buffer_to_texture(place(source, source_offset), pixels(scratch, 0, [0; 3]), size);
        encoder.copy_texture_to_buffer(pixels(scratch, 0, [0; 3]), place(target, target_offset), size);
    }
}
