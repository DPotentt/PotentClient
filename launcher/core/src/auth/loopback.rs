//! The last step in the browser: Microsoft sends it to `http://localhost:<port>/?code=...`, where the
//! launcher is listening. The port is reachable from this computer only and is open only while a
//! sign-in is.

use std::net::{Ipv4Addr, Ipv6Addr};
use std::time::Duration;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::task::JoinSet;

use super::problem::AccountProblem;
use super::session::Secret;
use crate::error::{CoreError, Result};

/// A browser's request is well below this.
const MAX_REQUEST: usize = 32 * 1024;
const REQUEST_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Debug)]
pub struct Loopback {
    v4: TcpListener,
    /// Browsers may try either address for `localhost`. Missing on computers without IPv6.
    v6: Option<TcpListener>,
    port: u16,
}

/// What the browser brought back.
#[derive(Debug)]
enum Answer {
    Code(Secret),
    Declined,
    Failed(String),
}

impl Loopback {
    /// Listen on a free port.
    pub async fn open() -> Result<Self> {
        let failed =
            |e: std::io::Error| CoreError::Invalid(format!("Could not open a local port for the sign-in: {e}"));
        let v4 = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.map_err(failed)?;
        let port = v4.local_addr().map_err(failed)?.port();
        let v6 = TcpListener::bind((Ipv6Addr::LOCALHOST, port)).await.ok();
        Ok(Self { v4, v6, port })
    }

    pub fn port(&self) -> u16 {
        self.port
    }

    /// Wait for the browser to bring the answer to the sign-in with this `state`. Anything else that
    /// connects is turned away.
    pub async fn wait(self, state: &str) -> Result<Secret> {
        // Browsers open spare connections that stay silent, so each one is handled on its own.
        let mut connections: JoinSet<Option<Answer>> = JoinSet::new();
        loop {
            let v6 = async {
                match &self.v6 {
                    Some(listener) => listener.accept().await,
                    None => std::future::pending().await,
                }
            };
            let accepted = tokio::select! {
                accepted = self.v4.accept() => accepted,
                accepted = v6 => accepted,
                Some(answer) = connections.join_next() => match answer.ok().flatten() {
                    Some(Answer::Code(code)) => return Ok(code),
                    Some(Answer::Declined) => return Err(AccountProblem::Declined.into()),
                    Some(Answer::Failed(error)) => {
                        return Err(CoreError::Invalid(format!("Microsoft couldn't sign you in ({error}). Try again.")));
                    }
                    None => continue,
                },
            };
            match accepted {
                Ok((stream, _)) => {
                    let state = state.to_string();
                    connections.spawn(async move {
                        tokio::time::timeout(REQUEST_TIMEOUT, handle(stream, &state)).await.ok().flatten()
                    });
                }
                Err(e) => {
                    tracing::warn!("sign-in: a connection failed: {e}");
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            }
        }
    }
}

/// Read one request and reply with a page for the user. `None` if it isn't the awaited answer.
async fn handle(mut stream: TcpStream, state: &str) -> Option<Answer> {
    let mut request = Vec::new();
    while !request.windows(4).any(|end| end == b"\r\n\r\n") {
        if request.len() > MAX_REQUEST || stream.read_buf(&mut request).await.ok()? == 0 {
            return None;
        }
    }
    let answer = read_answer(&String::from_utf8_lossy(&request), state);
    let (status, title, text) = match &answer {
        Some(Answer::Code(_)) => ("200 OK", "Almost done", "You can close this page and go back to Potent Client."),
        Some(Answer::Declined) => ("200 OK", "Sign-in cancelled", "You can close this page."),
        Some(Answer::Failed(_)) => ("200 OK", "Sign-in failed", "Go back to Potent Client and try again."),
        None => ("404 Not Found", "Nothing here", "This page only finishes a Potent Client sign-in."),
    };
    let page = format!(
        "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><title>{title} - Potent Client</title>\
         <style>body{{margin:0;min-height:100vh;display:grid;place-content:center;text-align:center;\
         background:#000;color:#fff;font:16px system-ui,sans-serif}}h1{{color:#b98cff;font-size:28px;\
         margin:0 0 8px}}p{{margin:0;color:#c9c4d4}}</style><h1>{title}</h1><p>{text}</p></html>"
    );
    let response = format!(
        "HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\n\
         Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\nReferrer-Policy: no-referrer\r\n\
         Cache-Control: no-store\r\nConnection: close\r\n\r\n{page}",
        page.len()
    );
    // The answer counts even if the browser is gone before the page arrives.
    let _ = stream.write_all(response.as_bytes()).await;
    let _ = stream.shutdown().await;
    answer
}

/// The answer in a request like `GET /?code=...&state=... HTTP/1.1`, if it belongs to this sign-in.
fn read_answer(request: &str, state: &str) -> Option<Answer> {
    let target = request.lines().next()?.strip_prefix("GET ")?.split(' ').next()?;
    let url = reqwest::Url::parse("http://localhost").ok()?.join(target).ok()?;
    let get = |name: &str| url.query_pairs().find(|(key, _)| key == name).map(|(_, value)| value.into_owned());
    if url.path() != "/" || get("state")? != state {
        return None;
    }
    match (get("code"), get("error")) {
        (Some(code), None) => Some(Answer::Code(Secret::new(code))),
        (_, Some(error)) if error == "access_denied" => Some(Answer::Declined),
        // Shown to the user, so keep to what an OAuth error code can look like.
        (_, Some(error)) => {
            let code = error.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '_').take(60).collect();
            Some(Answer::Failed(code))
        }
        (None, None) => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn answer(target: &str) -> Option<Answer> {
        read_answer(&format!("GET {target} HTTP/1.1\r\nHost: localhost\r\n\r\n"), "right")
    }

    #[test]
    fn only_the_answer_to_this_sign_in_counts() {
        assert!(matches!(answer("/?code=a%2Bb&state=right"), Some(Answer::Code(code)) if code.expose() == "a+b"));
        assert!(answer("/?code=abc&state=wrong").is_none());
        assert!(answer("/?code=abc").is_none());
        assert!(answer("/favicon.ico").is_none());
        assert!(answer("/other?code=abc&state=right").is_none());
        assert!(read_answer("POST /?code=abc&state=right HTTP/1.1\r\n\r\n", "right").is_none());
        assert!(read_answer("", "right").is_none());
    }

    #[test]
    fn a_refusal_is_recognised() {
        assert!(matches!(answer("/?error=access_denied&state=right"), Some(Answer::Declined)));
        let failed = answer("/?error=server_error%3Cb%3E&state=right");
        assert!(matches!(failed, Some(Answer::Failed(error)) if error == "server_errorb"));
    }

    #[tokio::test]
    async fn silent_and_wrong_connections_dont_get_in_the_way() {
        let loopback = Loopback::open().await.unwrap();
        let port = loopback.port();
        let waiting = tokio::spawn(async move { loopback.wait("right").await });
        // A browser's spare connection that never sends anything.
        let _silent = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).await.unwrap();
        let client = reqwest::Client::new();
        let get = |path: &str| client.get(format!("http://127.0.0.1:{port}{path}")).send();
        assert_eq!(get("/?code=stolen&state=wrong").await.unwrap().status(), 404);
        assert_eq!(get("/favicon.ico").await.unwrap().status(), 404);
        let done = get("/?code=good&state=right").await.unwrap();
        assert_eq!(done.status(), 200);
        assert!(done.text().await.unwrap().contains("go back to Potent Client"));
        assert_eq!(waiting.await.unwrap().unwrap().expose(), "good");
    }
}
