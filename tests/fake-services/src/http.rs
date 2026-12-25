//! Just enough of an HTTP/1.1 server, written by hand so an answer can also break off or crawl.

use std::collections::HashMap;
use std::io::{Read, Write};
use std::net::{Shutdown, TcpStream};
use std::time::{Duration, Instant};

use serde_json::Value;

const MAX_HEAD: usize = 64 * 1024;
const MAX_BODY: usize = 1024 * 1024;
/// How long a slow connection takes to answer anything at all.
const SLOW_ANSWER: Duration = Duration::from_millis(40);

pub struct Request {
    pub method: String,
    pub path: String,
    query: String,
    headers: HashMap<String, String>,
    body: Vec<u8>,
}

impl Request {
    pub fn read(stream: &mut TcpStream) -> Option<Self> {
        let mut data = Vec::new();
        let mut buffer = [0; 8192];
        let head_end = loop {
            if let Some(end) = data.windows(4).position(|w| w == b"\r\n\r\n") {
                break end + 4;
            }
            let read = stream.read(&mut buffer).ok()?;
            if read == 0 || data.len() > MAX_HEAD {
                return None;
            }
            data.extend_from_slice(&buffer[..read]);
        };
        let head = String::from_utf8_lossy(&data[..head_end]).into_owned();
        let mut lines = head.lines();
        let mut start = lines.next()?.split(' ');
        let (method, target) = (start.next()?.to_string(), start.next()?);
        let (path, query) = target.split_once('?').unwrap_or((target, ""));
        let headers: HashMap<String, String> = lines
            .filter_map(|line| line.split_once(':'))
            .map(|(name, value)| (name.to_ascii_lowercase(), value.trim().to_string()))
            .collect();
        let length: usize = headers.get("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);
        let mut body = data[head_end..].to_vec();
        while body.len() < length.min(MAX_BODY) {
            let read = stream.read(&mut buffer).ok()?;
            if read == 0 {
                return None;
            }
            body.extend_from_slice(&buffer[..read]);
        }
        Some(Self { method, path: path.to_string(), query: query.to_string(), headers, body })
    }

    pub fn raw_query(&self) -> &str {
        &self.query
    }

    pub fn query(&self) -> HashMap<String, String> {
        form_urlencoded::parse(self.query.as_bytes()).into_owned().collect()
    }

    pub fn form(&self) -> HashMap<String, String> {
        form_urlencoded::parse(&self.body).into_owned().collect()
    }

    pub fn json(&self) -> Value {
        serde_json::from_slice(&self.body).unwrap_or(Value::Null)
    }

    /// The name is in small letters.
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers.get(name).map(String::as_str)
    }

    pub fn bearer(&self) -> Option<&str> {
        self.headers.get("authorization")?.strip_prefix("Bearer ")
    }
}

pub struct Reply {
    status: u16,
    headers: Vec<(&'static str, String)>,
    pub body: Vec<u8>,
}

impl Reply {
    fn new(status: u16, content_type: &str, body: impl Into<Vec<u8>>) -> Self {
        Self { status, headers: vec![("Content-Type", content_type.to_string())], body: body.into() }
    }

    pub fn file(body: Vec<u8>) -> Self {
        Self::new(200, "application/octet-stream", body)
    }

    pub fn text(status: u16, text: &str) -> Self {
        Self::new(status, "text/plain; charset=utf-8", text)
    }

    pub fn html(page: String) -> Self {
        Self::new(200, "text/html; charset=utf-8", page)
    }

    pub fn json(status: u16, value: &Value) -> Self {
        Self::new(status, "application/json", value.to_string())
    }

    pub fn redirect(to: String) -> Self {
        Self { status: 302, headers: vec![("Location", to)], body: Vec::new() }
    }

    /// Send it. `cut` hangs up halfway; `pace` limits the speed in bytes per second.
    pub fn write(self, stream: &mut TcpStream, cut: bool, pace: Option<u64>) {
        let mut head =
            format!("HTTP/1.1 {} Status\r\nConnection: close\r\nContent-Length: {}\r\n", self.status, self.body.len());
        for (name, value) in &self.headers {
            head.push_str(&format!("{name}: {value}\r\n"));
        }
        head.push_str("\r\n");
        let end = if cut { self.body.len() / 2 } else { self.body.len() };
        if stream.write_all(head.as_bytes()).is_err() {
            return;
        }
        let start = Instant::now();
        if pace.is_some() {
            std::thread::sleep(SLOW_ANSWER);
        }
        let mut sent = 0;
        for chunk in self.body[..end].chunks(16 * 1024) {
            if stream.write_all(chunk).is_err() {
                return;
            }
            sent += chunk.len() as u64;
            if let Some(pace) = pace {
                let due = Duration::from_secs_f64(sent as f64 / pace as f64);
                std::thread::sleep(due.saturating_sub(start.elapsed()));
            }
        }
        let _ = stream.shutdown(Shutdown::Both);
    }
}

#[cfg(test)]
impl Request {
    pub fn get(path: &str, query: &str) -> Self {
        Self { method: "GET".into(), path: path.into(), query: query.into(), headers: HashMap::new(), body: Vec::new() }
    }

    pub fn post(path: &str, form: &str) -> Self {
        Self { method: "POST".into(), body: form.into(), ..Self::get(path, "") }
    }
}

#[cfg(test)]
impl Reply {
    pub fn status(&self) -> u16 {
        self.status
    }

    pub fn location(&self) -> Option<&str> {
        self.headers.iter().find(|(name, _)| *name == "Location").map(|(_, value)| value.as_str())
    }
}
