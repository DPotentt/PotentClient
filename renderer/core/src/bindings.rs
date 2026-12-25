//! Bind groups that were used before, so that the same buffers and textures don't need a new one in every frame.

use std::collections::HashMap;

use wgpu::{BindGroupEntry, BindingResource, BufferBinding, BufferSize};

use crate::commands::{CommandError, Tables};
use crate::gpu::Gpu;
use crate::handles::Handle;
use crate::pipeline::{Entry, Group};
use crate::resources::{Buffer, Sampler, View};

/// What the game has set for one of its binding numbers.
#[derive(Clone, Copy, Default)]
pub enum Bound {
    #[default]
    Nothing,
    Buffer {
        buffer: Handle<Buffer>,
        offset: u64,
        bytes: u64,
    },
    Texture {
        view: Handle<View>,
        sampler: Handle<Sampler>,
    },
}

struct Known {
    raw: wgpu::BindGroup,
    last_used: u64,
}

#[derive(Default)]
pub struct BindGroups {
    known: HashMap<Box<[u64]>, Known>,
    /// The number of the current submission.
    now: u64,
    key: Vec<u64>,
    offsets: Vec<u32>,
}

/// A bind group that wasn't needed for this many submissions is forgotten.
const KEEP: u64 = 240;

impl BindGroups {
    /// Finds or creates the bind group for what is set, together with the offsets into its buffers.
    pub fn get(
        &mut self,
        gpu: &Gpu,
        tables: &Tables,
        group: &Group,
        bound: &[Bound],
    ) -> Result<(&wgpu::BindGroup, &[u32]), CommandError> {
        self.key.clear();
        self.offsets.clear();
        self.key.push(group.layout.id);
        for (entry, source) in group.layout.entries.iter().zip(&group.sources) {
            match (entry, bound.get(*source as usize).copied().unwrap_or_default()) {
                (Entry::Uniform { moves: true }, Bound::Buffer { buffer, offset, bytes }) => {
                    self.key.extend([buffer.bits(), bytes]);
                    self.offsets.push(offset as u32);
                }
                (Entry::Uniform { moves: false } | Entry::Texels, Bound::Buffer { buffer, offset, bytes }) => {
                    self.key.extend([buffer.bits(), bytes, offset]);
                }
                (Entry::Texture(_), Bound::Texture { view, sampler }) => {
                    self.key.extend([view.bits(), sampler.bits()]);
                }
                (Entry::InputAttachment(_), Bound::Texture { view, .. }) => self.key.push(view.bits()),
                (entry, _) => return Err(CommandError::Missing(format!("the binding {source} ({entry:?})"))),
            }
        }
        // Looked up twice if it's there, because otherwise the borrow checker doesn't let us insert it.
        if !self.known.contains_key(self.key.as_slice()) {
            let raw = Self::create(gpu, tables, group, bound)?;
            self.known.insert(self.key.as_slice().into(), Known { raw, last_used: self.now });
        }
        let known = self.known.get_mut(self.key.as_slice()).expect("it was just inserted");
        known.last_used = self.now;
        Ok((&known.raw, &self.offsets))
    }

    fn create(gpu: &Gpu, tables: &Tables, group: &Group, bound: &[Bound]) -> Result<wgpu::BindGroup, CommandError> {
        let mut entries: Vec<BindGroupEntry> = Vec::with_capacity(group.sources.len() * 2);
        for (entry, source) in group.layout.entries.iter().zip(&group.sources) {
            let binding = entries.len() as u32;
            match bound[*source as usize] {
                Bound::Buffer { buffer, offset, bytes } => {
                    let buffer = tables.buffers.get(buffer)?;
                    let offset = if *entry == (Entry::Uniform { moves: true }) { 0 } else { offset };
                    // Storage buffers have whole groups of four bytes. The real buffer has room for them.
                    let bytes = if *entry == Entry::Texels { bytes.next_multiple_of(4) } else { bytes };
                    let resource = BindingResource::Buffer(BufferBinding {
                        buffer: &buffer.raw,
                        offset,
                        size: BufferSize::new(bytes),
                    });
                    entries.push(BindGroupEntry { binding, resource });
                }
                Bound::Texture { view, sampler } => {
                    let view = BindingResource::TextureView(&tables.views.get(view)?.sampled);
                    entries.push(BindGroupEntry { binding, resource: view });
                    if let Entry::Texture(_) = entry {
                        let sampler = BindingResource::Sampler(&tables.samplers.get(sampler)?.0);
                        entries.push(BindGroupEntry { binding: binding + 1, resource: sampler });
                    }
                }
                Bound::Nothing => unreachable!("that was checked for the key"),
            }
        }
        Ok(gpu.device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: None,
            layout: &group.layout.raw,
            entries: &entries,
        }))
    }

    /// Goes on to the next submission. Things that were destroyed are never asked for again, because their numbers
    /// don't come back, so their bind groups go away here as well.
    pub fn next_submission(&mut self) {
        self.now += 1;
        if self.now.is_multiple_of(KEEP) {
            self.known.retain(|_, known| known.last_used + KEEP > self.now);
        }
    }

    pub fn len(&self) -> usize {
        self.known.len()
    }

    pub fn is_empty(&self) -> bool {
        self.known.is_empty()
    }
}
