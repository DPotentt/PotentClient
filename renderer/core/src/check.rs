//! Looks for mistakes in leaving out what is hidden (`culling.rs`). For development, with `-Dpotent.renderer.check=true`.
//!
//! Whenever a part of the world is done, everything that was left out is drawn after all, and the graphics card counts
//! the pixels that this changes. There must be none.

use std::time::{Duration, Instant};

use wgpu::{CommandEncoder, QuerySet, QueryType};

use crate::gpu::Gpu;
use crate::messages::Severity;
use crate::resources::{Buffer, ResourceError, buffer_usage};

/// How many parts of the world one submission can have.
const PARTS: u32 = 64;
/// More submissions than the graphics card is ever busy with.
const SHEETS: usize = 3;
/// How long the numbers are added up before they are told.
const INTERVAL: Duration = Duration::from_secs(2);
/// The words of one draw in a list. The second one says whether it's wanted.
const DRAW: usize = 5;
/// For what was drawn at first, after that, and not at all.
const LISTS: usize = 3;

/// The numbers of one submission.
struct Sheet {
    submission: u64,
    queries: QuerySet,
    /// For each part, how many pixels were missing.
    missing: Buffer,
    parts: u32,
    /// The lists, one behind the other, and how many draws each of them has.
    lists: Option<Buffer>,
    draws: usize,
}

pub struct Check {
    sheets: Vec<Sheet>,
    pictures: u64,
    missing: u64,
    draws: [u64; LISTS],
    since: Instant,
    /// How many pixels were missing before that.
    missing_before: u64,
}

impl Check {
    pub fn new(gpu: &Gpu) -> Result<Self, ResourceError> {
        let sheet = || {
            let descriptor = wgpu::QuerySetDescriptor { label: None, ty: QueryType::Occlusion, count: PARTS };
            let usage = buffer_usage::MAP_READ | buffer_usage::QUERY_RESOLVE;
            Ok(Sheet {
                submission: 0,
                queries: gpu.device.create_query_set(&descriptor),
                missing: Buffer::new(gpu, usage, u64::from(PARTS) * 8, "Missing pixels")?,
                parts: 0,
                lists: None,
                draws: 0,
            })
        };
        let sheets = std::iter::repeat_with(sheet).take(SHEETS).collect::<Result<_, ResourceError>>()?;
        Ok(Self::with(sheets, 0))
    }

    fn with(sheets: Vec<Sheet>, missing_before: u64) -> Self {
        Self { sheets, pictures: 0, missing: 0, draws: [0; LISTS], since: Instant::now(), missing_before }
    }

    /// In all pictures until now.
    pub fn missing(&self) -> u64 {
        self.missing_before + self.missing
    }

    fn sheet(&mut self, submission: u64) -> Option<&mut Sheet> {
        // One that isn't in use has no parts.
        let index = self.sheets.iter().position(|sheet| sheet.parts > 0 && sheet.submission == submission);
        let index = index.or_else(|| self.sheets.iter().position(|sheet| sheet.parts == 0))?;
        let sheet = &mut self.sheets[index];
        sheet.submission = submission;
        Some(sheet)
    }

    /// The passes with parts of the world need to know this.
    pub fn queries(&mut self, submission: u64) -> Option<QuerySet> {
        self.sheet(submission).map(|sheet| sheet.queries.clone())
    }

    /// The number of the query for another part, unless there are too many.
    pub fn next_part(&mut self, submission: u64) -> Option<u32> {
        let sheet = self.sheet(submission).filter(|sheet| sheet.parts < PARTS)?;
        sheet.parts += 1;
        Some(sheet.parts - 1)
    }

    /// Lets the graphics card put everything where the processor can read it. Returns the buffers.
    pub fn finish(
        &mut self,
        gpu: &Gpu,
        encoder: &mut CommandEncoder,
        submission: u64,
        (lists, draws): (&wgpu::Buffer, u32),
    ) -> Result<Vec<wgpu::Buffer>, ResourceError> {
        let Some(sheet) = self.sheets.iter_mut().find(|sheet| sheet.parts > 0 && sheet.submission == submission) else {
            return Ok(Vec::new());
        };
        encoder.resolve_query_set(&sheet.queries, 0..sheet.parts, &sheet.missing.raw, 0);
        sheet.draws = draws as usize;
        let bytes = (sheet.draws * DRAW * LISTS * 4) as u64;
        let target = match sheet.lists.take().filter(|buffer| buffer.size >= bytes) {
            Some(buffer) => buffer,
            None => Buffer::new(gpu, buffer_usage::MAP_READ, bytes.next_power_of_two(), "Draws to check")?,
        };
        encoder.copy_buffer_to_buffer(lists, 0, &target.raw, 0, bytes);
        let buffers = vec![sheet.missing.raw.clone(), target.raw.clone()];
        sheet.lists = Some(target);
        Ok(buffers)
    }

    /// Adds up what is known by now, and tells it from time to time.
    pub fn collect(&mut self, gpu: &Gpu, completed: u64) {
        for sheet in self.sheets.iter_mut().filter(|sheet| sheet.parts > 0 && sheet.submission <= completed) {
            let missing = sheet.missing.memory.expect("the processor can read this buffer").cast::<u64>();
            // SAFETY: The buffer has room for a number for each part, and the graphics card is done writing.
            self.missing +=
                (0..sheet.parts as usize).map(|part| unsafe { missing.add(part).read_volatile() }).sum::<u64>();
            if let Some(lists) = &sheet.lists {
                let lists = lists.memory.expect("the processor can read this buffer").cast::<u32>();
                for (list, sum) in self.draws.iter_mut().enumerate() {
                    let wanted = |draw| (list * sheet.draws + draw) * DRAW + 1;
                    // SAFETY: The buffer was made for this many draws, and the graphics card is done writing.
                    let is_wanted = |draw| u64::from(unsafe { lists.add(wanted(draw)).read_volatile() });
                    *sum += (0..sheet.draws).map(is_wanted).sum::<u64>();
                }
            }
            self.pictures += 1;
            sheet.parts = 0;
        }
        if self.since.elapsed() >= INTERVAL && self.pictures > 0 {
            let severity = if self.missing == 0 { Severity::Info } else { Severity::Error };
            gpu.messages.add(severity, self.report());
            *self = Self::with(std::mem::take(&mut self.sheets), self.missing());
        }
    }

    fn report(&self) -> String {
        let [first, second, left_out] = self.draws.map(|draws| draws as f64 / self.pictures as f64);
        format!(
            "Hidden parts of the world: {} pictures, each with {first:.0} draws at first, {second:.0} after that, and \
             {left_out:.0} left out. {} pixels are missing",
            self.pictures, self.missing
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tells_averages() {
        let check = Check { pictures: 4, missing: 3, draws: [400, 10, 1000], ..Check::with(Vec::new(), 0) };
        assert_eq!(
            check.report(),
            "Hidden parts of the world: 4 pictures, each with 100 draws at first, 2 after that, and 250 left out. 3 \
             pixels are missing"
        );
    }
}
