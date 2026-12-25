//! Lists of times that the graphics card notes down while it works. The game shows them as its load.

use wgpu::CommandEncoder;

use crate::gpu::Gpu;
use crate::handles::Named;
use crate::resources::{Buffer, ResourceError, buffer_usage};

/// wgpu writes results only to positions that are a multiple of this.
const STEP: u64 = wgpu::QUERY_RESOLVE_BUFFER_ALIGNMENT;

pub struct Queries {
    pub raw: wgpu::QuerySet,
    /// The results. The processor can read them as soon as the graphics card is done.
    pub values: Buffer,
    /// The number of the submission that writes the time, by its position in the list.
    written: Vec<Option<u64>>,
}

impl Named for Queries {
    const NAME: &'static str = "list of times";
}

impl Queries {
    pub fn new(gpu: &Gpu, count: u32) -> Result<Self, ResourceError> {
        let needed = wgpu::Features::TIMESTAMP_QUERY_INSIDE_ENCODERS | wgpu::Features::TIMESTAMP_QUERY_INSIDE_PASSES;
        if !gpu.has(needed) {
            return Err(ResourceError::Refused("the graphics card can't measure times".to_owned()));
        }
        let raw = gpu
            .checked(|| {
                gpu.device.create_query_set(&wgpu::QuerySetDescriptor {
                    label: None,
                    ty: wgpu::QueryType::Timestamp,
                    count,
                })
            })
            .map_err(ResourceError::Refused)?;
        let usage = buffer_usage::MAP_READ | buffer_usage::QUERY_RESOLVE;
        let values = Buffer::new(gpu, usage, u64::from(count) * STEP, "Times")?;
        Ok(Self { raw, values, written: vec![None; count as usize] })
    }

    /// Notes that a time is about to be written.
    pub fn start(&mut self, index: u32, submission: u64) -> Result<(), ResourceError> {
        let written = self.written.get_mut(index as usize);
        let written = written.ok_or_else(|| ResourceError::Refused(format!("the list has no position {index}")))?;
        *written = Some(submission);
        Ok(())
    }

    pub fn has_new(&self, submission: u64) -> bool {
        self.written.contains(&Some(submission))
    }

    /// Lets the graphics card copy the times of this submission to where the processor can read them.
    pub fn collect(&self, encoder: &mut CommandEncoder, submission: u64) {
        for (index, _) in self.written.iter().enumerate().filter(|(_, written)| **written == Some(submission)) {
            let index = index as u32;
            encoder.resolve_query_set(&self.raw, index..index + 1, &self.values.raw, u64::from(index) * STEP);
        }
    }

    /// The time in the graphics card's own unit, if it is known already.
    pub fn value(&self, index: u32, completed: u64) -> Option<u64> {
        let submission = (*self.written.get(index as usize)?)?;
        if submission > completed {
            return None;
        }
        let memory = self.values.memory.expect("the processor can read this buffer");
        // SAFETY: The position exists, and the graphics card is done with writing it.
        Some(unsafe { memory.add(index as usize * STEP as usize).cast::<u64>().read_volatile() })
    }
}
