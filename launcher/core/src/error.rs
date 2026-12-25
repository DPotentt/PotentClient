use std::path::Path;

use crate::auth::problem::AccountProblem;

/// Errors from launcher operations. They are shown to the user, so messages are plain sentences.
#[derive(Debug, thiserror::Error)]
pub enum CoreError {
    /// The full technical cause is written to the log; the message stays short.
    #[error("Could not reach {host} ({reason}). Check your internet connection.")]
    Network { host: String, reason: String },
    #[error("{}", refusal(url, *status))]
    Http { url: String, status: u16 },
    /// `what` is an address or a description.
    #[error("Unexpected data in {}: {message}", file_at(what))]
    Parse { what: String, message: String },
    #[error("{} arrived damaged: its checksum is wrong. Try again later.", file_at(url))]
    Checksum { url: String, expected: String, actual: String },
    #[error("File problem at {path}: {message}")]
    Io { path: String, message: String },
    #[error(transparent)]
    Account(#[from] AccountProblem),
    /// The user stopped it. Not a failure, so it is never shown as one.
    #[error("Cancelled.")]
    Cancelled,
    #[error("{0}")]
    Invalid(String),
}

impl CoreError {
    pub(crate) fn io(path: &Path, err: std::io::Error) -> Self {
        Self::Io { path: path.display().to_string(), message: err.to_string() }
    }
}

/// Errors cross the IPC boundary as their message.
impl serde::Serialize for CoreError {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        serializer.serialize_str(&self.to_string())
    }
}

pub type Result<T, E = CoreError> = std::result::Result<T, E>;

/// `asm-9.9.jar from maven.fabricmc.net` for an address; anything else stays as it is.
pub(crate) fn file_at(address: &str) -> String {
    match host_and_file(address) {
        Some((host, Some(file))) => format!("{file} from {host}"),
        Some((host, None)) => format!("the answer from {host}"),
        None => address.to_owned(),
    }
}

/// Why a server didn't deliver, and whether waiting helps.
fn refusal(url: &str, status: u16) -> String {
    let (host, file) = host_and_file(url).unwrap_or_else(|| (url.to_owned(), None));
    let file = file.unwrap_or_else(|| "this address".to_owned());
    match status {
        404 | 410 => format!("{host} doesn't have {file} (HTTP {status})."),
        429 => format!("{host} is too busy right now (HTTP {status}). Try again in a few minutes."),
        408 | 500.. => format!("{host} has a problem right now (HTTP {status}). Try again later."),
        _ => format!("{host} refused the request for {file} (HTTP {status})."),
    }
}

fn host_and_file(address: &str) -> Option<(String, Option<String>)> {
    let url = reqwest::Url::parse(address).ok()?;
    let file = url.path_segments().and_then(|mut parts| parts.next_back()).filter(|name| !name.is_empty());
    Some((url.host_str()?.to_owned(), file.map(str::to_owned)))
}

/// An error message that includes its chain of causes, without repeats.
pub(crate) fn describe(err: &dyn std::error::Error) -> String {
    let mut message = err.to_string();
    let mut source = err.source();
    while let Some(cause) = source {
        let text = cause.to_string();
        if !message.contains(&text) {
            message.push_str(": ");
            message.push_str(&text);
        }
        source = cause.source();
    }
    message
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn messages_name_the_file_and_the_server_but_not_the_whole_address() {
        let url = "https://maven.fabricmc.net/org/ow2/asm/asm/9.9/asm-9.9.jar";
        let answer = |status| CoreError::Http { url: url.to_owned(), status }.to_string();
        assert_eq!(answer(404), "maven.fabricmc.net doesn't have asm-9.9.jar (HTTP 404).");
        assert_eq!(answer(403), "maven.fabricmc.net refused the request for asm-9.9.jar (HTTP 403).");
        assert_eq!(answer(503), "maven.fabricmc.net has a problem right now (HTTP 503). Try again later.");
        assert_eq!(answer(429), "maven.fabricmc.net is too busy right now (HTTP 429). Try again in a few minutes.");
        let damaged = CoreError::Checksum { url: url.to_owned(), expected: "aa".to_owned(), actual: "bb".to_owned() };
        assert_eq!(
            damaged.to_string(),
            "asm-9.9.jar from maven.fabricmc.net arrived damaged: its checksum is wrong. Try again later."
        );
        // Descriptions and paths aren't addresses.
        assert_eq!(file_at("Fabric's profile"), "Fabric's profile");
        assert_eq!(file_at("/home/someone/file.json"), "/home/someone/file.json");
        assert_eq!(file_at("https://example.com/"), "the answer from example.com");
    }
}
