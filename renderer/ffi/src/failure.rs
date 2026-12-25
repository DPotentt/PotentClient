//! How Java finds out that something went wrong.

use std::cell::RefCell;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::Once;

use potent_renderer::gpu::OpenError;
use potent_renderer::pipeline::PipelineError;
use potent_renderer::renderer::SubmitError;
use potent_renderer::resources::ResourceError;
use potent_renderer::surface::SurfaceError;

/// `NativeException.java` has the same numbers.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u32)]
pub enum Kind {
    Failed = 1,
    /// The graphics card stopped working.
    Lost = 2,
    OutOfMemory = 3,
    /// The window has changed. The surface works again after it was configured anew.
    Outdated = 4,
    NoGraphicsCard = 5,
    MissingFeatures = 6,
    /// A mistake in the renderer itself.
    Bug = 7,
}

#[derive(Debug)]
pub struct Failure {
    pub kind: Kind,
    pub text: String,
}

impl Failure {
    pub fn new(kind: Kind, text: impl ToString) -> Self {
        Self { kind, text: text.to_string() }
    }
}

impl From<OpenError> for Failure {
    fn from(error: OpenError) -> Self {
        let kind = match error {
            OpenError::NoVulkan(_) => Kind::NoGraphicsCard,
            OpenError::MissingFeatures { .. } => Kind::MissingFeatures,
            OpenError::Refused(_) => Kind::Failed,
        };
        Self::new(kind, error)
    }
}

impl From<ResourceError> for Failure {
    fn from(error: ResourceError) -> Self {
        let kind = match error {
            ResourceError::OutOfMemory => Kind::OutOfMemory,
            ResourceError::Refused(_) => Kind::Failed,
        };
        Self::new(kind, error)
    }
}

impl From<PipelineError> for Failure {
    fn from(error: PipelineError) -> Self {
        Self::new(Kind::Failed, error)
    }
}

impl From<SubmitError> for Failure {
    fn from(error: SubmitError) -> Self {
        Self::new(Kind::Lost, error)
    }
}

impl From<SurfaceError> for Failure {
    fn from(error: SurfaceError) -> Self {
        let kind = match error {
            SurfaceError::Outdated(_) => Kind::Outdated,
            SurfaceError::Unusable(_) => Kind::Failed,
        };
        Self::new(kind, error)
    }
}

thread_local! {
    static LAST: RefCell<Option<Failure>> = const { RefCell::new(None) };
    static PANIC: RefCell<String> = const { RefCell::new(String::new()) };
}

/// Runs the body of a function that Java calls. If something goes wrong, the function returns `failed`, and the
/// reason waits for [`last`]. A panic must not get into Java, so it ends here and becomes a failure as well.
pub fn run<T>(failed: T, body: impl FnOnce() -> Result<T, Failure>) -> T {
    static HOOK: Once = Once::new();
    // The library has a standard library of its own, so this concerns nobody else in the process.
    HOOK.call_once(|| {
        std::panic::set_hook(Box::new(|info| PANIC.with_borrow_mut(|text| *text = info.to_string())));
    });
    let result = catch_unwind(AssertUnwindSafe(body))
        .unwrap_or_else(|_| Err(Failure::new(Kind::Bug, PANIC.with_borrow_mut(std::mem::take))));
    result.unwrap_or_else(|failure| {
        LAST.set(Some(failure));
        failed
    })
}

/// What went wrong last on this thread. It's told only once.
pub fn last() -> Option<Failure> {
    LAST.take()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_panic_becomes_a_failure() {
        assert_eq!(run(0, || Ok(5)), 5);
        assert!(last().is_none());
        assert_eq!(run(0, || panic!("this shouldn't happen")), 0);
        let failure = last().unwrap();
        assert_eq!(failure.kind, Kind::Bug);
        assert!(failure.text.contains("this shouldn't happen") && failure.text.contains("failure.rs"), "{failure:?}");
        assert!(last().is_none());
    }
}
