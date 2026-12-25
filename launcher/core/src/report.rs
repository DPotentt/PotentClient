//! A report about a crash, for whoever helps the player.
//!
//! Nothing is sent anywhere. The launcher shows the whole report, and the player copies it or doesn't. What says who they are
//! or whom they talk to is taken out before: names, folders with their name in it, sign-in tokens, servers and the chat.

use std::fmt::Write;
use std::path::Path;

use crate::content::Item;
use crate::fsutil;
use crate::game::GameExit;
use crate::game_log;
use crate::gpu::GpuReport;
use crate::system::SystemInfo;
use potent_shared::settings::Settings;

/// A crash report of Java itself can be long; what matters stands at the beginning.
const MOST_OF_REPORT: usize = 60_000;
const LOG_LINES: usize = 300;

/// What the launcher left behind when it had to stop itself.
pub const LAUNCHER_CRASH: &str = "launcher-crash.txt";

/// Everything that may be of use. What isn't known is left out.
#[derive(Debug, Default)]
pub struct Facts<'a> {
    pub system: Option<&'a SystemInfo>,
    pub gpu: Option<&'a GpuReport>,
    pub settings: Option<&'a Settings>,
    /// How the game that this is about has ended, and what was in its instance.
    pub game: Option<(&'a GameExit, &'a [Item])>,
    /// What the launcher wrote when it crashed.
    pub launcher_crash: Option<&'a str>,
}

/// Who mustn't be recognised.
#[derive(Debug, Default)]
pub struct Private {
    /// Player names and account ids, and what to write instead.
    pub words: Vec<(String, &'static str)>,
    /// The player's own folder.
    pub home: Option<String>,
}

pub fn write(facts: &Facts<'_>, private: &Private) -> String {
    let mut text = String::new();
    let _ = describe(&mut text, facts);
    private.clean(&text)
}

fn describe(text: &mut String, facts: &Facts<'_>) -> std::fmt::Result {
    writeln!(text, "Potent Client {}", potent_shared::VERSION)?;
    if let Some(system) = facts.system {
        let version = system.os_version.as_deref().unwrap_or("");
        writeln!(text, "System: {} {version} ({})", system.os, system.arch)?;
        writeln!(text, "Processor: {}, {} threads", system.cpu, system.logical_cores)?;
        writeln!(text, "Memory: {} MB, {} MB free", system.total_memory_mb, system.available_memory_mb)?;
    }
    for device in facts.gpu.iter().flat_map(|gpu| &gpu.vulkan.devices) {
        let driver = device.driver_info.as_deref().unwrap_or("unknown driver");
        writeln!(text, "Graphics card: {}, Vulkan {}, {driver}", device.name, device.api_version)?;
    }
    if let Some(settings) = facts.settings {
        let graphics = serde_json::to_string(&settings.graphics).unwrap_or_default();
        writeln!(text, "Graphics settings: {graphics}")?;
        writeln!(text, "Memory for the game: {}", serde_json::to_string(&settings.memory).unwrap_or_default())?;
    }
    if let Some(crash) = facts.launcher_crash {
        writeln!(text, "\n== The launcher stopped ==\n{}", crash.trim())?;
    }
    if let Some((exit, mods)) = facts.game {
        write!(text, "\n== Minecraft {} stopped after {} s", exit.version, exit.seconds)?;
        match exit.code {
            Some(code) => writeln!(text, " with code {code} ==")?,
            None => writeln!(text, " ==")?,
        }
        if let Some(status) = &exit.client_mod {
            writeln!(text, "Client mod: {}", serde_json::to_string(status).unwrap_or_default())?;
        }
        for item in mods {
            let off = if item.enabled { "" } else { " (off)" };
            writeln!(text, "{:?}: {} {}{off}", item.kind, item.name, item.version.as_deref().unwrap_or(""))?;
        }
        if let Some(report) = exit.crash_report.as_ref().and_then(|path| std::fs::read(path).ok()) {
            let report = String::from_utf8_lossy(&report);
            writeln!(text, "\n== Crash report ==\n{}", beginning(report.trim(), MOST_OF_REPORT))?;
        }
        if let Ok(log) = game_log::read(Path::new(&exit.log), None) {
            writeln!(text, "\n== The end of the log ==\n{}", last_lines(&log.text, LOG_LINES))?;
        }
    }
    Ok(())
}

fn beginning(text: &str, most: usize) -> &str {
    let mut end = most.min(text.len());
    while !text.is_char_boundary(end) {
        end -= 1;
    }
    &text[..end]
}

fn last_lines(text: &str, most: usize) -> String {
    let lines: Vec<&str> = text.lines().collect();
    lines[lines.len().saturating_sub(most)..].join("\n")
}

impl Private {
    /// The player's folder, which often has their name in it.
    pub fn of_this_computer() -> Self {
        let home = dirs::home_dir().map(|home| home.display().to_string()).filter(|home| home.len() > 3);
        Self { words: Vec::new(), home }
    }

    /// The id is written with and without dashes.
    pub fn add_account(&mut self, name: &str, id: &str) {
        let plain = id.replace('-', "");
        if plain.len() == 32 && plain.is_ascii() {
            let dashed = [&plain[..8], &plain[8..12], &plain[12..16], &plain[16..20], &plain[20..]].join("-");
            self.words.push((dashed, "[id]"));
        }
        self.words.push((plain, "[id]"));
        self.words.push((name.to_string(), "[player]"));
    }

    pub fn clean(&self, text: &str) -> String {
        let mut text = game_log::hide_tokens(text);
        if let Some(home) = &self.home {
            // Java and JSON write the folders of Windows in several ways.
            for form in [home.replace('\\', "\\\\"), home.replace('\\', "/"), home.clone()] {
                text = replace_any_case(&text, &form, "~");
            }
        }
        for (word, instead) in &self.words {
            if !word.is_empty() {
                text = replace_any_case(&text, word, instead);
            }
        }
        let mut clean = String::with_capacity(text.len());
        let mut in_chat = false;
        for line in text.lines() {
            // A message can have several lines. The next one of the log begins with its time.
            in_chat = line.contains("[CHAT]") || (in_chat && !line.starts_with('['));
            if in_chat {
                continue;
            }
            clean.push_str(&hide_servers(line));
            clean.push('\n');
        }
        clean
    }
}

/// Only ASCII letters count as the same in both cases, so that no place in the text moves.
fn replace_any_case(text: &str, what: &str, instead: &str) -> String {
    let (lower, what) = (text.to_ascii_lowercase(), what.to_ascii_lowercase());
    let mut result = String::with_capacity(text.len());
    let mut at = 0;
    while let Some(found) = lower[at..].find(&what) {
        result.push_str(&text[at..at + found]);
        result.push_str(instead);
        at += found + what.len();
    }
    result.push_str(&text[at..]);
    result
}

fn hide_servers(line: &str) -> String {
    const CONNECTING: &str = "Connecting to ";
    if let Some(at) = line.find(CONNECTING) {
        return format!("{}[server]", &line[..at + CONNECTING.len()]);
    }
    // Addresses made of four numbers.
    let mut result = String::with_capacity(line.len());
    let mut rest = line;
    while let Some(start) = rest.find(|c: char| c.is_ascii_digit()) {
        let word = &rest[start..];
        let length = word.find(|c: char| !c.is_ascii_digit() && c != '.').unwrap_or(word.len());
        result.push_str(&rest[..start]);
        let number = word[..length].trim_end_matches('.');
        let is_local = number.starts_with("127.") || number == "0.0.0.0";
        result.push_str(if number.parse::<std::net::Ipv4Addr>().is_ok() && !is_local { "[address]" } else { number });
        result.push_str(&word[number.len()..length]);
        rest = &word[length..];
    }
    result.push_str(rest);
    result
}

/// Note down why the launcher stops, for the next start. Called while it stops, so it does as little as possible.
pub fn note_launcher_crash(logs: &Path, what: &str) {
    let text = format!("{what}\nPotent Client {}, {} s since 1970\n", potent_shared::VERSION, fsutil::unix_now());
    let _ = std::fs::write(logs.join(LAUNCHER_CRASH), text);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn private() -> Private {
        let mut private = Private { home: Some("/home/steven".into()), ..Private::default() };
        private.add_account("Steve_Real", "0123abcd0123abcd0123abcd0123abcd");
        private
    }

    #[test]
    fn nobody_can_be_recognised() {
        let log = "[10:00:00] [Render thread/INFO]: Setting user: Steve_Real\n\
            [10:00:01] [Render thread/INFO]: Folder /home/steven/.local/share, id 0123ABCD-0123-abcd-0123-abcd0123abcd, 0123abcd0123abcd0123abcd0123abcd\n\
            [10:00:02] [Server Connector #1/INFO]: Connecting to play.example.org, 25565\n\
            [10:00:03] [Render thread/INFO]: [CHAT] <Friend> meet me at\n  my place\n\
            [10:00:04] [Netty/WARN]: lost 203.0.113.7:25565, not 127.0.0.1. Fabric 0.20.1\n\
            token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijk\n";
        let clean = private().clean(log);
        for secret in ["Steve", "steven", "0123", "example.org", "Friend", "my place", "203.0", "eyJ"] {
            assert!(!clean.contains(secret), "{secret} in {clean}");
        }
        for useful in ["Setting user: [player]", "~/.local/share", "lost [address]:25565, not 127.0.0.1. Fabric 0.20.1"]
        {
            assert!(clean.contains(useful), "{useful} not in {clean}");
        }
    }

    #[test]
    fn folders_of_windows_are_found_however_they_are_written() {
        let private = Private { home: Some(r"C:\Users\Steven".into()), words: vec![] };
        let text = private.clean(r"C:\Users\Steven\a c:/users/steven/b C:\\Users\\Steven\\c");
        assert_eq!(text.trim(), r"~\a ~/b ~\\c");
    }

    #[test]
    fn tells_what_happened() {
        let folder = tempfile::tempdir().unwrap();
        let (log, crash) = (folder.path().join("game.log"), folder.path().join("crash.txt"));
        std::fs::write(&log, (0..1000).map(|i| format!("[line {i}]\n")).collect::<String>()).unwrap();
        std::fs::write(&crash, "Description: Everything broke").unwrap();
        let exit = GameExit {
            version: "26.4.1".into(),
            crashed: true,
            code: Some(255),
            seconds: 12,
            log: log.display().to_string(),
            crash_report: Some(crash.display().to_string()),
            client_mod: None,
        };
        let facts = Facts { game: Some((&exit, &[])), ..Facts::default() };
        let text = write(&facts, &private());
        assert!(text.contains("Minecraft 26.4.1 stopped after 12 s with code 255"), "{text}");
        assert!(text.contains("Everything broke") && text.contains("[line 999]") && !text.contains("[line 600]"));
    }

    #[test]
    fn long_texts_end_between_letters() {
        assert_eq!(beginning("aüb", 2), "a");
        assert_eq!(beginning("ab", 9), "ab");
    }
}
