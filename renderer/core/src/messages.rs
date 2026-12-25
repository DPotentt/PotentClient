//! What the renderer has to say. The game fetches it regularly and writes it into its log.

use std::collections::VecDeque;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Severity {
    Info,
    Warning,
    /// Something wasn't drawn or done the way the game asked for.
    Error,
}

/// More than this isn't kept. Something that goes wrong usually does so in every frame.
const LIMIT: usize = 64;

#[derive(Default)]
pub struct Messages {
    waiting: Mutex<VecDeque<(Severity, String)>>,
    any: AtomicBool,
}

impl Messages {
    pub fn add(&self, severity: Severity, text: impl Into<String>) {
        let mut waiting = self.waiting.lock().unwrap_or_else(|error| error.into_inner());
        if waiting.len() < LIMIT {
            waiting.push_back((severity, text.into()));
        }
        self.any.store(true, Ordering::Release);
    }

    pub fn any(&self) -> bool {
        self.any.load(Ordering::Acquire)
    }

    pub fn next(&self) -> Option<(Severity, String)> {
        let mut waiting = self.waiting.lock().unwrap_or_else(|error| error.into_inner());
        let message = waiting.pop_front();
        self.any.store(!waiting.is_empty(), Ordering::Release);
        message
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_the_first_messages_in_order() {
        let messages = Messages::default();
        assert!(!messages.any());
        for number in 0..100 {
            messages.add(Severity::Warning, number.to_string());
        }
        assert!(messages.any());
        for number in 0..LIMIT {
            assert_eq!(messages.next(), Some((Severity::Warning, number.to_string())));
        }
        assert!(!messages.any());
        assert_eq!(messages.next(), None);
    }
}
