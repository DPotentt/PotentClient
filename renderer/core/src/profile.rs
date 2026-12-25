//! Shows where the graphics card spends its time, and what the thread that hands over the commands does meanwhile. For
//! development, with `-Dpotent.renderer.profile=true`.
//!
//! The graphics card notes down the time when a submission starts, whenever the game goes on with something else, and
//! at the end. So the parts add up to the whole. It also counts how much there was to draw, if it can.

use std::collections::HashMap;
use std::fmt::Write;
use std::time::{Duration, Instant};

use wgpu::{CommandEncoder, PipelineStatisticsTypes, QuerySet, RenderPass};

use crate::gpu::Gpu;
use crate::messages::Severity;
use crate::resources::{Buffer, ResourceError, buffer_usage};

/// How many times one submission can note down.
const ROOM: u32 = 4096;
/// How often one submission can count.
const COUNTS: u32 = 1024;
/// What is counted, in this order.
const COUNTED: PipelineStatisticsTypes = PipelineStatisticsTypes::VERTEX_SHADER_INVOCATIONS
    .union(PipelineStatisticsTypes::CLIPPER_INVOCATIONS)
    .union(PipelineStatisticsTypes::CLIPPER_PRIMITIVES_OUT)
    .union(PipelineStatisticsTypes::FRAGMENT_SHADER_INVOCATIONS);
const COUNTED_NAMES: [&str; 4] = ["vertices", "triangles", "after clipping", "pixels"];
type Counts = [u64; COUNTED_NAMES.len()];
/// More submissions than the graphics card is ever busy with.
const SHEETS: usize = 3;
/// How long the times are added up before they are told.
const INTERVAL: Duration = Duration::from_secs(2);
/// More parts than this aren't listed by name.
const LINES: usize = 40;

/// The times of one submission.
pub struct Sheet {
    submission: u64,
    times: QuerySet,
    results: Buffer,
    /// What was done until each time. The first one is the start.
    parts: Vec<String>,
    counts: Option<(QuerySet, Buffer)>,
    /// For each part that was counted, its number in the other list.
    counted: Vec<usize>,
    is_counting: bool,
}

impl Sheet {
    fn next(&mut self, part: String) -> Option<u32> {
        let index = self.parts.len() as u32;
        (index < ROOM).then(|| {
            self.parts.push(part);
            index
        })
    }

    /// Notes down that something is done.
    pub fn mark(&mut self, encoder: &mut CommandEncoder, part: impl Into<String>) {
        if let Some(index) = self.next(part.into()) {
            encoder.write_timestamp(&self.times, index);
        }
    }

    /// The same in a pass, for what was drawn since [`Self::count`].
    pub fn mark_in_pass(&mut self, pass: &mut RenderPass<'_>, part: impl Into<String>) {
        if std::mem::take(&mut self.is_counting) {
            pass.end_pipeline_statistics_query();
            self.counted.push(self.parts.len());
        }
        if let Some(index) = self.next(part.into()) {
            pass.write_timestamp(&self.times, index);
        }
    }

    /// Starts to count what is drawn.
    pub fn count(&mut self, pass: &mut RenderPass<'_>) {
        let index = self.counted.len() as u32;
        if let Some((counts, _)) = self.counts.as_ref().filter(|_| index < COUNTS) {
            pass.begin_pipeline_statistics_query(counts, index);
            self.is_counting = true;
        }
    }

    /// Lets the graphics card put everything where the processor can read it. Returns the buffers.
    pub fn finish(&mut self, encoder: &mut CommandEncoder) -> Vec<wgpu::Buffer> {
        encoder.resolve_query_set(&self.times, 0..self.parts.len() as u32, &self.results.raw, 0);
        let mut buffers = vec![self.results.raw.clone()];
        if let Some((counts, results)) = self.counts.as_ref().filter(|_| !self.counted.is_empty()) {
            encoder.resolve_query_set(counts, 0..self.counted.len() as u32, &results.raw, 0);
            buffers.push(results.raw.clone());
        }
        buffers
    }
}

#[derive(Default)]
struct Part {
    ticks: u64,
    count: u64,
    counted: Counts,
}

/// The steps of handing over a submission, in their order.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Step {
    /// Turning the game's commands into wgpu's.
    Record,
    Submit,
    /// Throwing away what isn't needed any more.
    Clean,
    /// Waiting for the submission before this one.
    Wait,
}

impl Step {
    const NAMES: [&str; 4] = ["recording", "submitting", "cleaning up", "waiting"];
}

pub struct Profile {
    sheets: Vec<Sheet>,
    parts: HashMap<String, Part>,
    submissions: u64,
    since: Instant,
    /// How long each [`Step`] took, and how many submissions that were.
    steps: [Duration; Step::NAMES.len()],
    handed_over: u32,
    step_began: Instant,
}

impl Profile {
    pub fn new(gpu: &Gpu) -> Result<Self, ResourceError> {
        let needed = wgpu::Features::TIMESTAMP_QUERY_INSIDE_ENCODERS | wgpu::Features::TIMESTAMP_QUERY_INSIDE_PASSES;
        if !gpu.has(needed) {
            return Err(ResourceError::Refused("the graphics card can't measure times".to_owned()));
        }
        let queries = |ty, count| gpu.device.create_query_set(&wgpu::QuerySetDescriptor { label: None, ty, count });
        let results = |numbers| {
            Buffer::new(gpu, buffer_usage::MAP_READ | buffer_usage::QUERY_RESOLVE, u64::from(numbers) * 8, "Profile")
        };
        let sheet = || {
            let counts = if gpu.has(wgpu::Features::PIPELINE_STATISTICS_QUERY) {
                let numbers = COUNTS * COUNTED_NAMES.len() as u32;
                Some((queries(wgpu::QueryType::PipelineStatistics(COUNTED), COUNTS), results(numbers)?))
            } else {
                None
            };
            Ok(Sheet {
                submission: 0,
                times: queries(wgpu::QueryType::Timestamp, ROOM),
                results: results(ROOM)?,
                parts: Vec::new(),
                counts,
                counted: Vec::new(),
                is_counting: false,
            })
        };
        let sheets = std::iter::repeat_with(sheet).take(SHEETS).collect::<Result<_, ResourceError>>()?;
        Ok(Self::with(sheets))
    }

    fn with(sheets: Vec<Sheet>) -> Self {
        let now = Instant::now();
        Self {
            sheets,
            parts: HashMap::new(),
            submissions: 0,
            since: now,
            steps: [Duration::ZERO; _],
            handed_over: 0,
            step_began: now,
        }
    }

    /// The first step begins.
    pub fn begin(&mut self) {
        self.handed_over += 1;
        self.step_began = Instant::now();
    }

    /// One step is done, and the next one begins.
    pub fn done(&mut self, step: Step) {
        let now = Instant::now();
        self.steps[step as usize] += now - self.step_began;
        self.step_began = now;
    }

    /// Where the next submission notes its times, unless the graphics card still uses all sheets.
    pub fn sheet(&mut self, submission: u64) -> Option<&mut Sheet> {
        let sheet = self.sheets.iter_mut().find(|sheet| sheet.parts.is_empty())?;
        sheet.submission = submission;
        Some(sheet)
    }

    /// Adds up what is known by now, and tells it from time to time.
    pub fn collect(&mut self, gpu: &Gpu, completed: u64) {
        let number = |buffer: &Buffer, index: usize| {
            let memory = buffer.memory.expect("the processor can read this buffer").cast::<u64>();
            // SAFETY: The buffers have room for everything that a sheet notes, and the graphics card is done writing.
            unsafe { memory.add(index).read_volatile() }
        };
        for sheet in self.sheets.iter_mut().filter(|sheet| !sheet.parts.is_empty() && sheet.submission <= completed) {
            for (count, part) in sheet.counted.drain(..).enumerate() {
                if let (Some((_, results)), Some(part)) = (&sheet.counts, sheet.parts.get(part)) {
                    let counted = &mut self.parts.entry(part.clone()).or_default().counted;
                    for (kind, sum) in counted.iter_mut().enumerate() {
                        *sum += number(results, count * COUNTED_NAMES.len() + kind);
                    }
                }
            }
            let time = |index| number(&sheet.results, index);
            for (index, part) in sheet.parts.drain(..).enumerate().skip(1) {
                let part = self.parts.entry(part).or_default();
                part.ticks += time(index).saturating_sub(time(index - 1));
                part.count += 1;
            }
            self.submissions += 1;
        }
        if self.since.elapsed() >= INTERVAL && self.submissions > 0 {
            gpu.messages.add(Severity::Info, self.report(f64::from(gpu.queue.get_timestamp_period()) / 1e6));
            *self = Self::with(std::mem::take(&mut self.sheets));
        }
    }

    fn report(&self, milliseconds_per_tick: f64) -> String {
        let submissions = self.submissions as f64;
        let milliseconds = |ticks: u64| ticks as f64 * milliseconds_per_tick / submissions;
        let mut parts: Vec<_> = self.parts.iter().collect();
        parts.sort_by_key(|(name, part)| (std::cmp::Reverse(part.ticks), name.as_str()));
        let total = milliseconds(parts.iter().map(|(_, part)| part.ticks).sum());
        let mut text = format!("Graphics card: {total:.3} ms for each of {} submissions", self.submissions);
        if self.handed_over > 0 {
            text.push_str(". Handing over:");
            for (index, (time, name)) in self.steps.iter().zip(Step::NAMES).enumerate() {
                let comma = if index == 0 { "" } else { "," };
                let _ = write!(text, "{comma} {name} {:.3}", (*time / self.handed_over).as_secs_f64() * 1000.0);
            }
        }
        for (name, part) in parts.iter().take(LINES) {
            let _ =
                write!(text, "\n{:9.3} ms {:6.1} x  {name}", milliseconds(part.ticks), part.count as f64 / submissions);
            if part.counted != Counts::default() {
                for (index, (count, kind)) in part.counted.iter().zip(COUNTED_NAMES).enumerate() {
                    let before = if index == 0 { ':' } else { ',' };
                    let _ = write!(text, "{before} {:.1}k {kind}", *count as f64 / submissions / 1000.0);
                }
            }
        }
        text
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lists_the_longest_parts_first() {
        let part = |ticks, count, counted| Part { ticks, count, counted };
        let parts = [("sky", part(500, 2, [0; 4])), ("terrain", part(3000, 4, [4000, 2000, 1000, 700]))];
        let parts = parts.map(|(name, part)| (name.to_owned(), part));
        let mut profile = Profile { parts: parts.into(), submissions: 2, ..Profile::with(Vec::new()) };
        assert_eq!(
            profile.report(0.001),
            "Graphics card: 1.750 ms for each of 2 submissions\n    1.500 ms    2.0 x  terrain: 2.0k vertices, \
             1.0k triangles, 0.5k after clipping, 0.3k pixels\n    0.250 ms    1.0 x  sky"
        );

        profile.steps = [800, 100, 0, 1500].map(Duration::from_micros);
        profile.handed_over = 2;
        let report = profile.report(0.001);
        assert_eq!(
            report.lines().next(),
            Some(
                "Graphics card: 1.750 ms for each of 2 submissions. Handing over: recording 0.400, submitting 0.050, \
                 cleaning up 0.000, waiting 0.750"
            )
        );
    }
}
