//! What a pretend Discord hears while somebody plays. The real one is never asked: the socket is in a folder of the test.

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use potent_fake_services::Person;
use potent_launcher_core::Launcher;
use potent_launcher_core::discord::Discord;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{UnixListener, UnixStream};
use tokio::time::timeout;

use super::*;

const SOON: Duration = Duration::from_secs(10);

struct PretendDiscord(UnixListener);

struct Caller(UnixStream);

impl PretendDiscord {
    fn start(folder: &Path) -> Self {
        let socket = folder.join("discord-ipc-0");
        let _ = std::fs::remove_file(&socket);
        Self(UnixListener::bind(socket).unwrap())
    }

    async fn caller(&self) -> Caller {
        Caller(timeout(SOON, self.0.accept()).await.expect("the launcher calls").unwrap().0)
    }

    /// The launcher introduces itself, and says what is played.
    async fn activity(&self) -> (Caller, Value) {
        let mut caller = self.caller().await;
        assert_eq!(caller.hear().await, Some((0, json!({ "v": 1, "client_id": "123" }))));
        caller
            .say(1, &json!({ "cmd": "DISPATCH", "evt": "READY", "data": { "user": { "username": "secretname" } } }))
            .await;
        let (kind, activity) = caller.hear().await.unwrap();
        assert_eq!(kind, 1);
        caller.say(1, &json!({ "cmd": "SET_ACTIVITY", "evt": null, "data": {} })).await;
        (caller, activity)
    }
}

impl Caller {
    async fn say(&mut self, kind: u32, data: &Value) {
        let text = data.to_string();
        // In pieces, as it may arrive.
        let bytes = [&kind.to_le_bytes()[..], &(text.len() as u32).to_le_bytes(), text.as_bytes()].concat();
        for part in bytes.chunks(5) {
            self.0.write_all(part).await.unwrap();
            self.0.flush().await.unwrap();
        }
    }

    /// `None` if the launcher has hung up.
    async fn hear(&mut self) -> Option<(u32, Value)> {
        let kind = timeout(SOON, self.0.read_u32_le()).await.expect("the launcher says something").ok()?;
        let length = self.0.read_u32_le().await.unwrap();
        let mut text = vec![0; length as usize];
        self.0.read_exact(&mut text).await.unwrap();
        Some((kind, serde_json::from_slice(&text).unwrap()))
    }
}

async fn with_discord(computer: &Computer, folder: &Path) -> Arc<Launcher> {
    let app =
        Discord { application: "123".into(), folders: vec![folder.into()], look_again: Duration::from_millis(100) };
    let endpoints = Endpoints { discord: Some(app), ..endpoints(&computer.services) };
    let launcher =
        Launcher::with_test_servers(computer.data.clone(), endpoints, computer.keyring.clone(), &[CLIENT_MOD]).unwrap();
    computer.sign_in(&launcher, Person::Owner).await.unwrap();
    launcher.start_discord();
    Arc::new(launcher)
}

async fn turn(launcher: &Launcher, on: bool) {
    let mut settings = launcher.settings().await.settings;
    settings.launcher.discord = on;
    launcher.save_settings(settings).await.unwrap();
}

#[tokio::test(flavor = "multi_thread")]
async fn discord_shows_the_game_while_it_runs() {
    let computer = Computer::new();
    let folder = tempfile::tempdir().unwrap();
    let discord = PretendDiscord::start(folder.path());
    let launcher = with_discord(&computer, folder.path()).await;
    let nobody = timeout(Duration::from_millis(400), discord.0.accept()).await;
    assert!(nobody.is_err(), "nothing is told while nothing is played");

    launcher.play().await.unwrap();
    let pid = play::running(&launcher).await;
    let (mut caller, activity) = discord.activity().await;
    let Activity::Running { started_at, .. } = launcher.watch_game().borrow().activity.clone() else { panic!() };
    // All of it: nothing about the account, a server or a folder.
    let expected = json!({
        "cmd": "SET_ACTIVITY",
        "nonce": "1",
        "args": { "pid": pid, "activity": { "details": "Minecraft 26.4.1", "timestamps": { "start": started_at } } },
    });
    assert_eq!(activity, expected);

    caller.say(3, &json!({ "still": "there" })).await;
    assert_eq!(caller.hear().await, Some((4, json!({ "still": "there" }))));

    turn(&launcher, false).await;
    assert_eq!(caller.hear().await, None, "switching it off takes it away at once");
    turn(&launcher, true).await;
    let (mut caller, again) = discord.activity().await;
    assert_eq!(again, expected);

    play::end_with(&computer, &launcher, "0").await;
    assert_eq!(caller.hear().await, None, "it ends with the game");
    let log = String::from_utf8(logs().lock().unwrap().clone()).unwrap();
    assert!(!log.contains("secretname"), "who uses Discord is nobody's business");
}

#[tokio::test(flavor = "multi_thread")]
async fn discord_may_start_later_and_again() {
    let computer = Computer::new();
    let folder = tempfile::tempdir().unwrap();
    let launcher = with_discord(&computer, folder.path()).await;
    launcher.play().await.unwrap();
    play::running(&launcher).await;
    tokio::time::sleep(Duration::from_millis(300)).await;

    let discord = PretendDiscord::start(folder.path());
    let (caller, first) = discord.activity().await;
    drop((caller, discord));
    let discord = PretendDiscord::start(folder.path());
    let (_caller, second) = discord.activity().await;
    assert_eq!(first, second);
    play::end_with(&computer, &launcher, "0").await;
}

#[tokio::test(flavor = "multi_thread")]
async fn a_discord_that_refuses_is_left_alone() {
    let computer = Computer::new();
    let folder = tempfile::tempdir().unwrap();
    let discord = PretendDiscord::start(folder.path());
    let launcher = with_discord(&computer, folder.path()).await;
    launcher.play().await.unwrap();
    play::running(&launcher).await;
    let mut caller = discord.caller().await;
    caller.hear().await.unwrap();
    caller.say(2, &json!({ "code": 4000, "message": "Invalid Client ID" })).await;
    assert_eq!(caller.hear().await, None);
    assert!(timeout(Duration::from_millis(500), discord.0.accept()).await.is_err(), "it isn't asked again and again");
    play::end_with(&computer, &launcher, "0").await;
}
