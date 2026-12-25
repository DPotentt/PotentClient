//! Switching accounts while the game runs. The tests ask the way the client mod does, with the same samples.

use std::time::Duration;

use potent_fake_services::Person;
use potent_launcher_core::Launcher;
use potent_launcher_core::account_line::AccountEvent;
use potent_launcher_core::auth::token_store::TokenStore;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

use crate::play::{end_with, running};
use crate::{Computer, Usual};

const ALEX: &str = "11111111111141118111111111111111";
const SAM: &str = "22222222222242228222222222222222";

pub const ASK_ACCOUNTS: &str = include_str!("../../../../client/src/test/resources/accounts/ask-accounts.json");
const ASK_SWITCH: &str = include_str!("../../../../client/src/test/resources/accounts/ask-switch.json");
const ASK_SIGN_IN: &str = include_str!("../../../../client/src/test/resources/accounts/ask-sign-in.json");
const ACCOUNTS: &str = include_str!("../../../../client/src/test/resources/accounts/accounts.json");
const SESSION: &str = include_str!("../../../../client/src/test/resources/accounts/session.json");
const SIGN_IN: &str = include_str!("../../../../client/src/test/resources/accounts/sign-in.json");
const PROBLEM: &str = include_str!("../../../../client/src/test/resources/accounts/problem.json");

fn sample(text: &str) -> Value {
    serde_json::from_str(text).unwrap()
}

/// Port and password, as the mod finds them.
fn line(computer: &Computer) -> (u16, String) {
    let file = std::fs::read_to_string(computer.data.client_dir().join("launch.json")).unwrap();
    let line = &sample(&file)["accounts"];
    (line["port"].as_u64().unwrap().try_into().unwrap(), line["password"].as_str().unwrap().to_string())
}

/// Sends exactly this. Returns what comes back until the launcher hangs up.
async fn send(port: u16, text: &str) -> String {
    let mut stream = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
    stream.write_all(text.as_bytes()).await.unwrap();
    let mut answer = String::new();
    let read = stream.read_to_string(&mut answer);
    // A connection that is closed without reading everything can end with an error.
    let _ = tokio::time::timeout(Duration::from_secs(20), read).await.expect("an answer in time");
    answer
}

/// Asks one of the samples with the real password.
pub async fn ask(computer: &Computer, question: &str) -> Value {
    let (port, password) = line(computer);
    let mut question = sample(question);
    question["password"] = password.into();
    let answer = send(port, &format!("{question}\n")).await;
    assert!(answer.ends_with('\n'), "{answer:?}");
    sample(&answer)
}

/// A launcher where Alex and Sam are signed in, Alex plays, and the game runs.
async fn alex_plays(computer: &Computer) -> Launcher {
    let launcher = computer.launcher();
    computer.sign_in(&launcher, Person::SecondOwner).await.unwrap();
    computer.sign_in(&launcher, Person::Owner).await.unwrap();
    launcher.play().await.unwrap();
    running(&launcher).await;
    launcher
}

#[tokio::test]
async fn the_game_switches_to_another_account() {
    let computer = Computer::new();
    let launcher = alex_plays(&computer).await;
    let mut events = launcher.watch_accounts();

    let mut known = ask(&computer, ASK_ACCOUNTS).await;
    known["accounts"].as_array_mut().unwrap().sort_by_key(|account| account["id"].to_string());
    assert_eq!(known, sample(ACCOUNTS));

    let mut session = ask(&computer, ASK_SWITCH).await;
    let token = session["session"]["access_token"].take();
    assert!(token.as_str().unwrap().len() > 10);
    let mut expected = sample(SESSION);
    expected["session"]["access_token"] = Value::Null;
    assert_eq!(session, expected);
    assert_eq!(launcher.accounts().list.active.as_deref(), Some(SAM), "the next start is Sam's too");
    assert_eq!(events.next().await, Some(AccountEvent::Changed));
    // It is the session that a new game would get.
    assert_eq!(launcher.session_for_tests().await.unwrap().access_token().expose(), token.as_str().unwrap());

    assert_eq!(ask(&computer, ASK_SIGN_IN).await, sample(SIGN_IN));
    assert_eq!(events.next().await, Some(AccountEvent::SignInWanted));
    end_with(&computer, &launcher, "0").await;

    for file in computer.files() {
        let content = std::fs::read(computer.data.root().join(&file)).unwrap_or_default();
        let found =
            content.windows(token.as_str().unwrap().len()).any(|part| part == token.as_str().unwrap().as_bytes());
        assert!(!found, "Sam's token is in {}", file.display());
    }
}

#[tokio::test]
async fn an_account_that_does_not_work_changes_nothing() {
    let computer = Computer::new();
    let launcher = alex_plays(&computer).await;
    end_with(&computer, &launcher, "0").await;
    // Sam's saved sign-in gets lost, and the launcher was opened again since.
    drop(launcher);
    computer.keyring.delete(SAM).unwrap();
    std::fs::remove_file(computer.data.game_dir().join("end-with.txt")).unwrap();
    std::fs::remove_file(computer.data.game_dir().join("started-with.txt")).unwrap();
    let launcher = computer.launcher();
    launcher.play().await.unwrap();
    running(&launcher).await;
    let mut events = launcher.watch_accounts();

    assert_eq!(ask(&computer, ASK_SWITCH).await, sample(PROBLEM));
    assert_eq!(launcher.accounts().list.active.as_deref(), Some(ALEX));
    assert_eq!(events.next().await, Some(AccountEvent::Changed), "one has to sign in again");
    let known = ask(&computer, ASK_ACCOUNTS).await;
    let sam = known["accounts"].as_array().unwrap().iter().find(|account| account["id"] == SAM).unwrap();
    assert_eq!(sam["needs_sign_in"], true);

    let mut stranger = sample(ASK_SWITCH);
    stranger["account"] = "33333333333343338333333333333333".into();
    let answer = ask(&computer, &stranger.to_string()).await;
    assert_eq!(answer, json!({ "problem": "That account isn't signed in." }));
    end_with(&computer, &launcher, "0").await;
}

#[tokio::test]
async fn nobody_else_gets_an_answer() {
    let computer = Computer::new();
    let launcher = alex_plays(&computer).await;
    let (port, password) = line(&computer);
    let mut wrong = password.clone();
    wrong.replace_range(..1, if password.starts_with('0') { "1" } else { "0" });
    for question in [
        json!({ "password": wrong, "ask": "accounts" }),
        json!({ "password": "", "ask": "accounts" }),
        json!({ "ask": "accounts" }),
        json!({ "password": password, "ask": "something new" }),
    ] {
        assert_eq!(send(port, &format!("{question}\n")).await, "", "{question}");
    }
    assert_eq!(send(port, "GET / HTTP/1.1\r\nHost: localhost\r\n\r\n").await, "");
    assert_eq!(send(port, &"x".repeat(100_000)).await, "");
    assert_eq!(launcher.accounts().list.active.as_deref(), Some(ALEX));
    assert!(ask(&computer, ASK_ACCOUNTS).await["accounts"].is_array(), "the line still works");
    end_with(&computer, &launcher, "0").await;

    drop(launcher);
    // The port closes a moment later, when the runtime comes to it.
    let closed = async {
        while TcpStream::connect(("127.0.0.1", port)).await.is_ok() {
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
    };
    tokio::time::timeout(Duration::from_secs(5), closed).await.expect("it ends with the launcher");
}
