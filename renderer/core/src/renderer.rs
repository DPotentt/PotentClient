//! The whole renderer, as the game sees it.

use std::collections::VecDeque;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

use wgpu::{PollError, PollType, SubmissionIndex};

use crate::bindings::BindGroups;
use crate::check::Check;
use crate::commands::{Recorder, Tables};
use crate::gpu::{Gpu, OpenError, Options};
use crate::handles::{Handle, Table};
use crate::messages::Messages;
use crate::pipeline::{GroupLayouts, Pipeline, PipelineError};
use crate::profile::{Profile, Step};
use crate::queries::Queries;
use crate::resources::ResourceError;
use crate::tools::Tools;

#[derive(Debug, thiserror::Error)]
pub enum SubmitError {
    #[error("the graphics card stopped working")]
    Lost,
    #[error("the graphics card wasn't done after {} seconds", PATIENCE.as_secs())]
    TooSlow,
}

/// How long the graphics card may take for one submission. The game's own renderer waits this long, too.
const PATIENCE: Duration = Duration::from_secs(6);

/// What only one thread uses at a time.
#[derive(Default)]
struct State {
    tables: Tables,
    bind_groups: BindGroups,
    tools: Tools,
    submissions: Submissions,
    profile: Option<Profile>,
}

/// Counts what was handed to the graphics card, and what it's done with. The first submission has the number 1.
#[derive(Default)]
struct Submissions {
    last: u64,
    completed: u64,
    running: VecDeque<(u64, SubmissionIndex)>,
}

impl Submissions {
    /// Waits until the graphics card is done with a submission. Returns the number of the last one it's done with,
    /// which may still be smaller if the time was too short.
    fn wait(&mut self, gpu: &Gpu, submission: u64, timeout: Duration) -> u64 {
        let end = Instant::now().checked_add(timeout);
        while self.completed < submission {
            let Some((number, index)) = self.running.front() else {
                break;
            };
            let timeout = end.map(|end| end.saturating_duration_since(Instant::now()));
            match gpu.device.poll(PollType::Wait { submission_index: Some(index.clone()), timeout }) {
                Ok(_) => {
                    self.completed = *number;
                    self.running.pop_front();
                }
                Err(PollError::Timeout) => break,
                Err(_) if gpu.is_lost() => break,
                // Nothing to wait for: the submission doesn't exist (any more).
                Err(_) => {
                    self.completed = *number;
                    self.running.pop_front();
                }
            }
        }
        self.completed
    }
}

pub struct Renderer {
    // In this order: everything is gone before the connection to the graphics card is.
    state: Mutex<State>,
    pipelines: Mutex<Table<Arc<Pipeline>>>,
    layouts: GroupLayouts,
    pub gpu: Gpu,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

impl Renderer {
    pub fn open(options: Options, messages: Arc<Messages>) -> Result<Self, OpenError> {
        let gpu = Gpu::open(options, messages)?;
        let mut state = State::default();
        if options.profile {
            state.profile = Some(Profile::new(&gpu).map_err(|error| OpenError::Refused(error.to_string()))?);
        }
        if options.check {
            let check = Check::new(&gpu).map_err(|error| OpenError::Refused(error.to_string()))?;
            state.tools.culling.check = Some(check);
        }
        Ok(Self { state: Mutex::new(state), pipelines: Mutex::default(), layouts: GroupLayouts::default(), gpu })
    }

    /// Creates or changes things that the game has a handle for.
    pub fn with_tables<T>(&self, action: impl FnOnce(&Gpu, &mut Tables) -> T) -> T {
        action(&self.gpu, &mut lock(&self.state).tables)
    }

    /// May be called from any thread. Other threads don't have to wait for it.
    pub fn create_pipeline(&self, data: &[u8]) -> Result<Handle<Arc<Pipeline>>, PipelineError> {
        let pipeline = Pipeline::new(&self.gpu, &self.layouts, data)?;
        Ok(lock(&self.pipelines).insert(Arc::new(pipeline)))
    }

    /// Hands the commands to the graphics card. Then waits for the submission before this one, so that the game is
    /// never more than one frame ahead.
    pub fn submit(&self, commands: &[u32]) -> Result<u64, SubmitError> {
        let state = &mut *lock(&self.state);
        let submission = state.submissions.last + 1;
        if let Some(profile) = &mut state.profile {
            profile.begin();
        }
        let recorder = Recorder::new(
            &self.gpu,
            &mut state.tables,
            &self.pipelines,
            &mut state.bind_groups,
            &mut state.tools,
            submission,
            state.profile.as_mut().and_then(|profile| profile.sheet(submission)),
        );
        let (recorded, garbage) = recorder.record(commands);
        let done = |profile: &mut Option<Profile>, step| {
            if let Some(profile) = profile {
                profile.done(step);
            }
        };
        done(&mut state.profile, Step::Record);
        state.submissions.last = submission;
        if let Some(index) = self.gpu.queue.submit(recorded) {
            state.submissions.running.push_back((submission, index));
        }
        done(&mut state.profile, Step::Submit);
        garbage.clear();
        state.bind_groups.next_submission();
        done(&mut state.profile, Step::Clean);
        let completed = state.submissions.wait(&self.gpu, submission - 1, PATIENCE);
        done(&mut state.profile, Step::Wait);
        if let Some(profile) = &mut state.profile {
            profile.collect(&self.gpu, completed);
        }
        if let Some(check) = &mut state.tools.culling.check {
            check.collect(&self.gpu, completed);
        }
        if self.gpu.is_lost() {
            Err(SubmitError::Lost)
        } else if completed < submission - 1 {
            Err(SubmitError::TooSlow)
        } else {
            Ok(completed)
        }
    }

    /// What was drawn of the world in the last picture: a list with the first step, and behind it one with the second
    /// step. Each draw has five words, and the second one is 0 if it isn't wanted. To see whether that works.
    pub fn chosen_draws(&self) -> Option<wgpu::Buffer> {
        lock(&self.state).tools.culling.chosen().cloned()
    }

    /// How many pixels were missing in all pictures until now because something was left out that isn't hidden. Only
    /// known if somebody asked for this check.
    pub fn missing_pixels(&self) -> Option<u64> {
        let state = &mut *lock(&self.state);
        let completed = state.submissions.wait(&self.gpu, state.submissions.last, PATIENCE);
        let check = state.tools.culling.check.as_mut()?;
        check.collect(&self.gpu, completed);
        Some(check.missing())
    }

    /// Waits until the graphics card is done with a submission, but not longer than the given time. Returns the
    /// number of the last submission that it's done with.
    pub fn wait(&self, submission: u64, timeout: Duration) -> u64 {
        lock(&self.state).submissions.wait(&self.gpu, submission, timeout)
    }

    /// The times in a list, as far as they are known already.
    pub fn times(&self, queries: Handle<Queries>, first: u32, count: u32) -> Vec<Option<u64>> {
        let state = &mut *lock(&self.state);
        let last = state.submissions.last;
        let completed = state.submissions.wait(&self.gpu, last, Duration::ZERO);
        let queries = state.tables.queries.get(queries).ok();
        (first..first + count).map(|index| queries?.value(index, completed)).collect()
    }

    /// The time of the graphics card right now, in its own unit. Waits for the graphics card.
    pub fn time(&self) -> Result<u64, ResourceError> {
        let mut queries = Queries::new(&self.gpu, 1)?;
        let mut encoder = self.gpu.device.create_command_encoder(&Default::default());
        queries.start(0, 0)?;
        encoder.write_timestamp(&queries.raw, 0);
        queries.collect(&mut encoder, 0);
        let index = self.gpu.queue.submit([encoder.finish()]);
        let timeout = Some(PATIENCE);
        let waited = self.gpu.device.poll(PollType::Wait { submission_index: index, timeout });
        waited.map_err(|error| ResourceError::Refused(error.to_string()))?;
        queries.value(0, 0).ok_or_else(|| ResourceError::Refused("the time wasn't measured".to_owned()))
    }
}

impl Drop for Renderer {
    fn drop(&mut self) {
        let _ = self.gpu.device.poll(PollType::Wait { submission_index: None, timeout: Some(PATIENCE) });
    }
}
