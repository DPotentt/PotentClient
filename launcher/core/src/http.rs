//! HTTPS client with an on-disk cache, so the launcher keeps working offline.

use std::path::PathBuf;
use std::time::Duration;

use serde::Serialize;
use serde::de::DeserializeOwned;

use crate::error::{CoreError, Result, describe, file_at};
use crate::fsutil;

/// Responses larger than this are refused.
const MAX_BODY_BYTES: usize = 16 * 1024 * 1024;
/// Attempts per request when a server is busy or breaks off.
const MAX_ATTEMPTS: u32 = 3;
/// Pause before the second attempt; it doubles after that. Stand-in servers need no rest.
const FIRST_RETRY_DELAY: Duration = Duration::from_millis(if cfg!(feature = "test-servers") { 10 } else { 300 });

/// Where a piece of data came from.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum Origin {
    /// Downloaded just now.
    Network,
    /// Read from the cache. `stale` is true when a refresh failed; `error` says why.
    Cache { stale: bool, error: Option<String> },
}

/// Data plus where it came from and when it was fetched (Unix seconds).
#[derive(Debug, Clone, Serialize)]
pub struct Fetched<T> {
    pub data: T,
    pub origin: Origin,
    pub fetched_at: u64,
}

impl<T> Fetched<T> {
    pub fn map<U>(self, f: impl FnOnce(T) -> U) -> Fetched<U> {
        Fetched { data: f(self.data), origin: self.origin, fetched_at: self.fetched_at }
    }
}

/// One cached JSON request.
#[derive(Debug, Clone, Copy)]
pub struct Request<'a> {
    pub url: &'a str,
    /// File name inside the cache folder. May contain `/` for subfolders.
    pub cache_name: &'a str,
    /// A cached copy younger than this is used without a network request (unless `refresh`).
    pub max_age: Duration,
    /// Expected SHA-1 of the body. Checked on download and when reading the cache.
    pub sha1: Option<&'a str>,
    /// Skip the fresh-cache shortcut and try the network first.
    pub refresh: bool,
}

/// Which connections are allowed.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Transport {
    /// Encrypted connections only. The desktop app always uses this.
    HttpsOnly,
    /// Also plain HTTP, for stand-in servers on this computer.
    #[cfg(feature = "test-servers")]
    TestServers,
}

impl Transport {
    fn builder(self) -> reqwest::ClientBuilder {
        reqwest::Client::builder()
            .user_agent(concat!("PotentClient/", env!("CARGO_PKG_VERSION")))
            .https_only(self == Self::HttpsOnly)
            .connect_timeout(Duration::from_secs(10))
    }

    fn build(builder: reqwest::ClientBuilder) -> Result<reqwest::Client> {
        builder.build().map_err(|e| CoreError::Invalid(format!("Could not start the HTTP client: {}", describe(&e))))
    }

    /// For the many files of an install. There is no limit on the total time, only on silence, so a
    /// slow connection still finishes. Files arrive exactly as stored, because their checksums are
    /// of the stored bytes.
    pub fn download_client(self) -> Result<reqwest::Client> {
        Self::build(self.builder().read_timeout(Duration::from_secs(30)).no_gzip())
    }

    /// For sign-in. These services never redirect API calls, so following one would only ever send
    /// tokens somewhere unexpected.
    pub fn account_client(self) -> Result<reqwest::Client> {
        Self::build(self.builder().timeout(Duration::from_secs(20)).redirect(reqwest::redirect::Policy::none()))
    }

    /// For an answer that never ends. `silence` is how long nothing may arrive.
    pub fn line_client(self, silence: Duration) -> Result<reqwest::Client> {
        Self::build(self.builder().read_timeout(silence).no_gzip().redirect(reqwest::redirect::Policy::none()))
    }
}

#[derive(Debug, Clone)]
pub struct Http {
    client: reqwest::Client,
    cache_dir: PathBuf,
}

impl Http {
    pub fn new(cache_dir: PathBuf, transport: Transport) -> Result<Self> {
        let client = Transport::build(transport.builder().timeout(Duration::from_secs(20)))?;
        Ok(Self { client, cache_dir })
    }

    pub fn cache_dir(&self) -> &std::path::Path {
        &self.cache_dir
    }

    /// Fetch a file and check its SHA-1, without caching.
    pub async fn get_checked(&self, url: &str, sha1: &str) -> Result<Vec<u8>> {
        self.download(url, Some(sha1), None).await
    }

    /// Ask with a list in the body, for questions that are too long for an address. The answer isn't kept.
    pub async fn post_json<T: DeserializeOwned>(&self, url: &str, body: &serde_json::Value) -> Result<T> {
        let bytes = self.download(url, None, Some(body)).await?;
        serde_json::from_slice(&bytes).map_err(|e| CoreError::Parse { what: url.to_string(), message: e.to_string() })
    }

    /// Fetch a short text, without caching.
    pub async fn get_text(&self, url: &str) -> Result<String> {
        let bytes = self.download(url, None, None).await?;
        String::from_utf8(bytes).map_err(|e| CoreError::Parse { what: url.to_string(), message: e.to_string() })
    }

    /// Fetch a small file and keep it in the cache folder for good. For files whose address contains
    /// their hash, so they never change.
    ///
    /// Only what starts like `start` is kept, and a copy that doesn't is downloaded again.
    pub async fn get_bytes_forever(&self, url: &str, cache_name: &str, start: &[u8]) -> Result<Vec<u8>> {
        let path = self.cache_dir.join(cache_name);
        if let Ok(bytes) = tokio::fs::read(&path).await
            && bytes.starts_with(start)
        {
            return Ok(bytes);
        }
        let bytes = self.download(url, None, None).await?;
        if !bytes.starts_with(start) {
            return Err(CoreError::Parse {
                what: url.to_string(),
                message: "it is not the expected kind of file".into(),
            });
        }
        let copy = bytes.clone();
        let written = tokio::task::spawn_blocking(move || fsutil::write_atomic(&path, &copy)).await;
        if !matches!(written, Ok(Ok(()))) {
            tracing::warn!("could not cache {cache_name}");
        }
        Ok(bytes)
    }

    /// Fetch JSON with caching:
    /// 1. A cached copy younger than `max_age` is returned without a request (unless `refresh`).
    /// 2. Otherwise the URL is downloaded, checked, parsed and cached.
    /// 3. If that fails, any cached copy is returned and marked stale. With no cache, the error is
    ///    returned.
    pub async fn get_json<T: DeserializeOwned>(&self, req: Request<'_>) -> Result<Fetched<T>> {
        let path = self.cache_dir.join(req.cache_name);
        let cached: Option<(T, u64)> = read_cache(&path, req.sha1).await;

        if let Some((_, fetched_at)) = &cached {
            let age = fsutil::unix_now().saturating_sub(*fetched_at);
            if !req.refresh && age < req.max_age.as_secs() {
                let (data, fetched_at) = cached.expect("checked above");
                return Ok(Fetched { data, origin: Origin::Cache { stale: false, error: None }, fetched_at });
            }
        }

        let downloaded = match self.download(req.url, req.sha1, None).await {
            Ok(bytes) => serde_json::from_slice::<T>(&bytes)
                .map(|data| (data, bytes))
                .map_err(|e| CoreError::Parse { what: req.url.to_string(), message: e.to_string() }),
            Err(e) => Err(e),
        };

        match downloaded {
            Ok((data, bytes)) => {
                let write_path = path.clone();
                let write = tokio::task::spawn_blocking(move || fsutil::write_atomic(&write_path, &bytes)).await;
                if let Ok(Err(e)) | Err(e) = write.map_err(std::io::Error::other) {
                    tracing::warn!("could not cache {}: {e}", path.display());
                }
                Ok(Fetched { data, origin: Origin::Network, fetched_at: fsutil::unix_now() })
            }
            Err(error) => match cached {
                Some((data, fetched_at)) => {
                    tracing::warn!("using cached {} after error: {error}", req.cache_name);
                    Ok(Fetched {
                        data,
                        origin: Origin::Cache { stale: true, error: Some(error.to_string()) },
                        fetched_at,
                    })
                }
                None => Err(error),
            },
        }
    }

    /// Download a small file, trying again when a server is busy or breaks off. Being offline fails
    /// at once, so saved copies show up without a wait.
    async fn download(&self, url: &str, sha1: Option<&str>, body: Option<&serde_json::Value>) -> Result<Vec<u8>> {
        let mut delay = FIRST_RETRY_DELAY;
        for attempt in 1.. {
            let error = match self.download_once(url, sha1, body).await {
                Ok(body) => return Ok(body),
                Err(error) => error,
            };
            let temporary = match &error {
                CoreError::Http { status, .. } => is_temporary(*status),
                CoreError::Network { reason, .. } => reason == INTERRUPTED,
                CoreError::Checksum { .. } => true,
                _ => false,
            };
            if !temporary || attempt == MAX_ATTEMPTS {
                tracing::warn!("{url} failed: {error:?}");
                return Err(error);
            }
            tracing::warn!("{url} failed (attempt {attempt}), trying again: {error:?}");
            tokio::time::sleep(delay).await;
            delay *= 2;
        }
        unreachable!("the loop returns by the last attempt")
    }

    async fn download_once(&self, url: &str, sha1: Option<&str>, body: Option<&serde_json::Value>) -> Result<Vec<u8>> {
        let network = |e: reqwest::Error| network_error(url, &e);
        let request = match body {
            Some(body) => self.client.post(url).json(body),
            None => self.client.get(url),
        };
        let mut response = request.send().await.map_err(network)?;
        let status = response.status();
        if !status.is_success() {
            return Err(CoreError::Http { url: url.to_string(), status: status.as_u16() });
        }
        let too_large = || CoreError::Invalid(format!("{} is larger than {MAX_BODY_BYTES} bytes.", file_at(url)));
        if response.content_length().is_some_and(|len| len > MAX_BODY_BYTES as u64) {
            return Err(too_large());
        }
        let mut body = Vec::new();
        while let Some(chunk) = response.chunk().await.map_err(network)? {
            if body.len() + chunk.len() > MAX_BODY_BYTES {
                return Err(too_large());
            }
            body.extend_from_slice(&chunk);
        }
        if let Some(expected) = sha1 {
            let actual = fsutil::sha1_hex(&body);
            if !actual.eq_ignore_ascii_case(expected) {
                return Err(CoreError::Checksum { url: url.to_string(), expected: expected.to_string(), actual });
            }
        }
        Ok(body)
    }
}

/// Whether a server that answers with this HTTP status may do better in a moment.
pub(crate) fn is_temporary(status: u16) -> bool {
    status >= 500 || matches!(status, 408 | 429)
}

const INTERRUPTED: &str = "the download was interrupted";

/// A short, readable network error. The whole cause chain goes to the log for troubleshooting.
pub(crate) fn network_error(url: &str, err: &reqwest::Error) -> CoreError {
    tracing::warn!("request to {url} failed: {}", describe(err));
    let reason = if err.is_timeout() {
        "the connection timed out"
    } else if err.is_connect() {
        "could not connect"
    } else if err.is_body() || err.is_decode() {
        INTERRUPTED
    } else {
        "the request failed"
    };
    let host =
        reqwest::Url::parse(url).ok().and_then(|u| u.host_str().map(str::to_owned)).unwrap_or_else(|| url.to_owned());
    CoreError::Network { host, reason: reason.to_owned() }
}

/// Read and parse a cached file. Missing, unreadable, corrupt or checksum-failing files count as no
/// cache.
async fn read_cache<T: DeserializeOwned>(path: &std::path::Path, sha1: Option<&str>) -> Option<(T, u64)> {
    let meta = tokio::fs::metadata(path).await.ok()?;
    let bytes = tokio::fs::read(path).await.ok()?;
    if let Some(expected) = sha1
        && !fsutil::sha1_hex(&bytes).eq_ignore_ascii_case(expected)
    {
        tracing::warn!("cached {} failed its checksum; ignoring it", path.display());
        return None;
    }
    let data = serde_json::from_slice(&bytes).ok()?;
    Some((data, fsutil::modified_unix(&meta).unwrap_or(0)))
}

#[cfg(test)]
mod tests {
    use super::*;

    // Nothing listens on port 9 locally, so this fails fast without using the internet.
    const UNREACHABLE: &str = "https://127.0.0.1:9/data.json";

    fn request(refresh: bool, sha1: Option<&str>) -> Request<'_> {
        Request { url: UNREACHABLE, cache_name: "data.json", max_age: Duration::from_secs(600), sha1, refresh }
    }

    #[tokio::test]
    async fn no_network_and_no_cache_is_an_error() {
        let dir = tempfile::tempdir().unwrap();
        let http = Http::new(dir.path().to_path_buf(), Transport::HttpsOnly).unwrap();
        let err = http.get_json::<Vec<u32>>(request(true, None)).await.unwrap_err();
        assert!(matches!(err, CoreError::Network { .. }), "{err:?}");
        // Users see a short sentence naming the host; the technical chain only goes to the log.
        assert_eq!(err.to_string(), "Could not reach 127.0.0.1 (could not connect). Check your internet connection.");
    }

    #[tokio::test]
    async fn fresh_cache_is_used_without_network() {
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(dir.path().join("data.json"), b"[1,2,3]").unwrap();
        let http = Http::new(dir.path().to_path_buf(), Transport::HttpsOnly).unwrap();
        let got = http.get_json::<Vec<u32>>(request(false, None)).await.unwrap();
        assert_eq!(got.data, [1, 2, 3]);
        assert_eq!(got.origin, Origin::Cache { stale: false, error: None });
    }

    #[tokio::test]
    async fn failed_refresh_falls_back_to_stale_cache() {
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(dir.path().join("data.json"), b"[4]").unwrap();
        let http = Http::new(dir.path().to_path_buf(), Transport::HttpsOnly).unwrap();
        let got = http.get_json::<Vec<u32>>(request(true, None)).await.unwrap();
        assert_eq!(got.data, [4]);
        assert!(matches!(got.origin, Origin::Cache { stale: true, error: Some(_) }));
    }

    #[tokio::test]
    async fn cache_with_wrong_checksum_is_ignored() {
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(dir.path().join("data.json"), b"[5]").unwrap();
        let http = Http::new(dir.path().to_path_buf(), Transport::HttpsOnly).unwrap();
        let wrong = "0000000000000000000000000000000000000000";
        assert!(http.get_json::<Vec<u32>>(request(false, Some(wrong))).await.is_err());
        let right = fsutil::sha1_hex(b"[5]");
        assert_eq!(http.get_json::<Vec<u32>>(request(false, Some(&right))).await.unwrap().data, [5]);
    }

    #[tokio::test]
    async fn plain_http_is_refused() {
        let dir = tempfile::tempdir().unwrap();
        let http = Http::new(dir.path().to_path_buf(), Transport::HttpsOnly).unwrap();
        let req = Request { url: "http://example.com/", ..request(true, None) };
        assert!(http.get_json::<serde_json::Value>(req).await.is_err());
    }
}
