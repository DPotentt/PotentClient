//! Shows on the player's Discord profile that they play Potent Client.
//!
//! Discord's app listens on this computer: on a socket in a folder of the user's own, or on a named pipe with Windows.
//! Every message is two numbers (what it is, and how long) and JSON. The profile shows the activity for as long as the
//! connection is open. So the launcher only connects while a game runs, and closing the connection takes it away.
//!
//! Discord learns the version of Minecraft and since when it runs, and nothing about accounts, servers or friends. What
//! Discord tells about its user is not looked at.

use std::io::{Error, ErrorKind};
use std::path::PathBuf;
use std::time::Duration;

use potent_shared::settings::Settings;
use serde_json::{Value, json};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::sync::watch;
use tokio::time::timeout;

use crate::game::{Activity, GameStatus};

pub use potent_shared::plus::DISCORD_APPLICATION as APPLICATION_ID;

/// Discord may be started after the game, or again.
const LOOK_AGAIN: Duration = Duration::from_secs(15);
/// Discord answers at once, or something is wrong with it.
const PATIENCE: Duration = Duration::from_secs(10);
/// Of several Discords that run at the same time, each has a number.
const NUMBERS: std::ops::Range<u8> = 0..10;
/// No answer that matters here is longer.
const LONGEST: usize = 256 * 1024;

const HANDSHAKE: u32 = 0;
const FRAME: u32 = 1;
const CLOSE: u32 = 2;
const PING: u32 = 3;
const PONG: u32 = 4;

/// The application whose name the profile shows, and where Discord listens.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Discord {
    pub application: String,
    /// The folders that can have the socket. Windows has one place for all pipes.
    pub folders: Vec<PathBuf>,
    pub look_again: Duration,
}

impl Discord {
    pub fn built_in() -> Self {
        Self { application: APPLICATION_ID.to_string(), folders: folders(), look_again: LOOK_AGAIN }
    }

    /// Every place where a Discord could listen.
    fn places(&self) -> impl Iterator<Item = PathBuf> {
        self.folders.iter().flat_map(|folder| NUMBERS.map(move |number| folder.join(format!("discord-ipc-{number}"))))
    }
}

#[cfg(windows)]
fn folders() -> Vec<PathBuf> {
    vec![PathBuf::from(r"\\.\pipe")]
}

/// Discord as a normal package, from Flatpak and from Snap.
#[cfg(not(windows))]
fn folders() -> Vec<PathBuf> {
    let own = ["XDG_RUNTIME_DIR", "TMPDIR"].into_iter().filter_map(std::env::var_os).map(PathBuf::from);
    let mut folders = Vec::new();
    for folder in own.filter(|folder| folder.is_absolute()).chain([PathBuf::from("/tmp")]) {
        for inside in ["", "app/com.discordapp.Discord", "snap.discord"] {
            let folder = if inside.is_empty() { folder.clone() } else { folder.join(inside) };
            if !folders.contains(&folder) {
                folders.push(folder);
            }
        }
    }
    folders
}

#[cfg(windows)]
async fn open(place: &std::path::Path) -> std::io::Result<tokio::net::windows::named_pipe::NamedPipeClient> {
    tokio::net::windows::named_pipe::ClientOptions::new().open(place)
}

#[cfg(not(windows))]
async fn open(place: &std::path::Path) -> std::io::Result<tokio::net::UnixStream> {
    tokio::net::UnixStream::connect(place).await
}

/// What there is to show.
#[derive(Debug, Clone, PartialEq, Eq)]
struct Playing {
    version: String,
    pid: u32,
    started_at: u64,
}

impl Playing {
    fn from(activity: &Activity) -> Option<Self> {
        match activity {
            Activity::Running { version, pid, started_at, .. } => {
                Some(Self { version: version.clone(), pid: *pid, started_at: *started_at })
            }
            _ => None,
        }
    }

    /// With the number of the game's process, Discord doesn't show the same game a second time by itself.
    fn command(&self) -> Value {
        json!({
            "cmd": "SET_ACTIVITY",
            "nonce": "1",
            "args": {
                "pid": self.pid,
                "activity": {
                    "details": format!("Minecraft {}", self.version),
                    "timestamps": { "start": self.started_at },
                },
            },
        })
    }
}

/// Show every game for as long as it runs and the player wants that. Ends together with the launcher.
pub async fn run(discord: Discord, mut settings: watch::Receiver<Settings>, mut game: watch::Receiver<GameStatus>) {
    loop {
        let on = settings.borrow_and_update().launcher.discord;
        let playing = Playing::from(&game.borrow_and_update().activity);
        let show = async {
            if let Some(playing) = playing.as_ref().filter(|_| on) {
                discord.show(playing).await;
            }
            std::future::pending::<()>().await;
        };
        // Leaving `show` closes the connection.
        let gone = tokio::select! {
            () = show => false,
            changed = settings.wait_for(|settings| settings.launcher.discord != on) => changed.is_err(),
            changed = game.wait_for(|now| Playing::from(&now.activity) != playing) => changed.is_err(),
        };
        if gone {
            return;
        }
    }
}

impl Discord {
    /// Only ends if trying again is useless.
    async fn show(&self, playing: &Playing) {
        loop {
            for place in self.places() {
                let Ok(Ok(stream)) = timeout(PATIENCE, open(&place)).await else { continue };
                let Err(e) = (Line { stream, received: Vec::new() }).show(&self.application, playing).await;
                if e.kind() == ErrorKind::PermissionDenied {
                    tracing::warn!("Discord doesn't want to show the game: {e}");
                    return;
                }
                tracing::debug!("the connection to Discord has ended: {e}");
            }
            tokio::time::sleep(self.look_again).await;
        }
    }
}

struct Line<S> {
    stream: S,
    /// What has arrived of the next message.
    received: Vec<u8>,
}

impl<S: AsyncRead + AsyncWrite + Unpin> Line<S> {
    /// Stays until the connection ends.
    async fn show(&mut self, application: &str, playing: &Playing) -> std::io::Result<std::convert::Infallible> {
        self.say(HANDSHAKE, json!({ "v": 1, "client_id": application }).to_string().as_bytes()).await?;
        timeout(PATIENCE, self.hear()).await.map_err(|_| Error::from(ErrorKind::TimedOut))??;
        self.say(FRAME, playing.command().to_string().as_bytes()).await?;
        tracing::info!("Discord shows Minecraft {}", playing.version);
        loop {
            let answer = self.hear().await?;
            if answer["evt"] == "ERROR" {
                return Err(refused(&answer["data"]));
            }
        }
    }

    async fn say(&mut self, kind: u32, text: &[u8]) -> std::io::Result<()> {
        let length = u32::try_from(text.len()).map_err(|_| ErrorKind::InvalidInput)?;
        let message = [&kind.to_le_bytes()[..], &length.to_le_bytes(), text].concat();
        timeout(PATIENCE, self.stream.write_all(&message)).await.map_err(|_| ErrorKind::TimedOut)?
    }

    /// The next message with something in it.
    async fn hear(&mut self) -> std::io::Result<Value> {
        loop {
            let (kind, text) = self.message().await?;
            match kind {
                FRAME => return serde_json::from_slice(&text).map_err(Error::from),
                CLOSE => return Err(refused(&serde_json::from_slice(&text).unwrap_or_default())),
                PING => self.say(PONG, &text).await?,
                _ => {}
            }
        }
    }

    async fn message(&mut self) -> std::io::Result<(u32, Vec<u8>)> {
        self.receive(8).await?;
        let number = |at: usize| u32::from_le_bytes([0, 1, 2, 3].map(|i| self.received[at + i]));
        let (kind, length) = (number(0), number(4) as usize);
        if length > LONGEST {
            return Err(ErrorKind::InvalidData.into());
        }
        self.receive(8 + length).await?;
        let text = self.received[8..8 + length].to_vec();
        self.received.drain(..8 + length);
        Ok((kind, text))
    }

    async fn receive(&mut self, bytes: usize) -> std::io::Result<()> {
        while self.received.len() < bytes {
            if self.stream.read_buf(&mut self.received).await? == 0 {
                return Err(ErrorKind::UnexpectedEof.into());
            }
        }
        Ok(())
    }
}

/// Discord has a reason in words, and with the same question it would say the same again.
fn refused(data: &Value) -> Error {
    match data["message"].as_str() {
        Some(reason) => Error::new(ErrorKind::PermissionDenied, reason.to_string()),
        // It closes like this when Discord itself is closed.
        None => ErrorKind::ConnectionAborted.into(),
    }
}
