use std::sync::Arc;

use potent_fake_services::{Fault, Person};
use potent_launcher_core::auth::problem::AccountProblem;
use potent_launcher_core::auth::session::Secret;
use potent_launcher_core::auth::token_store::TokenStore;
use potent_launcher_core::{CoreError, Launcher};

use crate::{Computer, Usual, browse, endpoints, finished, logs};

const ALEX: &str = "11111111111141118111111111111111";
const SAM: &str = "22222222222242228222222222222222";

fn problem(error: CoreError) -> AccountProblem {
    match error {
        CoreError::Account(problem) => problem,
        other => panic!("not an account problem: {other:?}"),
    }
}

#[tokio::test]
async fn an_owner_signs_in() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    assert!(launcher.accounts().list.accounts.is_empty());

    let accounts = computer.sign_in(&launcher, Person::Owner).await.unwrap();
    assert_eq!(accounts.list.active.as_deref(), Some(ALEX));
    assert_eq!(accounts.list.accounts.len(), 1);
    assert_eq!(accounts.list.accounts[0].profile.name, "AlexTester");
    assert_eq!(accounts.notice, None);
    assert!(computer.keyring.load(ALEX).unwrap().is_some(), "stays signed in through the keyring");

    let skin = launcher.account_skin(ALEX).await.unwrap().unwrap();
    assert!(skin.starts_with("data:image/png;base64,iVBORw0KGgo"), "{skin:.60}");
    // The second time it comes from disk.
    computer.services.take_requests();
    assert_eq!(launcher.account_skin(ALEX).await.unwrap().as_ref(), Some(&skin));
    assert!(computer.services.take_requests().is_empty());

    // A file that isn't a picture doesn't stay for good.
    let kept = std::fs::read_dir(computer.data.cache_dir().join("skins")).unwrap().next().unwrap().unwrap().path();
    std::fs::write(&kept, "<html>").unwrap();
    assert_eq!(launcher.account_skin(ALEX).await.unwrap(), Some(skin));
    assert!(std::fs::read(kept).unwrap().starts_with(b"\x89PNG"));
}

#[tokio::test]
async fn the_browser_shows_a_closing_page() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    computer.services.sign_in_as(Some(Person::Owner));
    let browser = tokio::spawn(browse(launcher.start_sign_in().await.unwrap()));
    launcher.finish_sign_in().await.unwrap();
    assert!(browser.await.unwrap().contains("go back to Potent Client"));
}

#[tokio::test]
async fn a_restarted_launcher_stays_signed_in() {
    let computer = Computer::new();
    drop(computer.signed_in().await);
    let first_token = computer.keyring.load(ALEX).unwrap().unwrap();

    for _ in 0..2 {
        let launcher = computer.launcher();
        assert_eq!(launcher.accounts().list.active.as_deref(), Some(ALEX));
        let session = launcher.session_for_tests().await.unwrap();
        assert_eq!(session.profile().name, "AlexTester");
        assert_eq!(session.xuid(), Some("2533274790000001"));
    }
    // Microsoft hands out a new refresh token every time. The old one is worthless here, so the
    // second restart only works if the new one was kept.
    assert_ne!(computer.keyring.load(ALEX).unwrap().unwrap(), first_token);
}

#[tokio::test]
async fn a_session_is_reused_while_it_is_fresh() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    computer.services.take_requests();
    let (a, b) = tokio::join!(launcher.session_for_tests(), launcher.session_for_tests());
    assert_eq!(a.unwrap().access_token(), b.unwrap().access_token());
    assert!(computer.services.take_requests().is_empty());
}

#[tokio::test]
async fn a_withdrawn_sign_in_asks_to_sign_in_again() {
    let computer = Computer::new();
    drop(computer.signed_in().await);
    computer.services.revoke_sign_ins();

    let launcher = computer.launcher();
    assert_eq!(problem(launcher.session_for_tests().await.unwrap_err()), AccountProblem::Expired);
    assert!(launcher.accounts().list.accounts[0].needs_sign_in);
    // Still known after a restart, and fixed by signing in again.
    let launcher = computer.launcher();
    assert!(launcher.accounts().list.accounts[0].needs_sign_in);
    let accounts = computer.sign_in(&launcher, Person::Owner).await.unwrap();
    assert_eq!(accounts.list.accounts.len(), 1);
    assert!(!accounts.list.accounts[0].needs_sign_in);
}

/// Accounts that can't play are told why, and nothing about them is kept.
#[tokio::test]
async fn refused_accounts_leave_no_trace() {
    let cases = [
        (Person::BedrockOnly, AccountProblem::NotOwned),
        (Person::NoProfile, AccountProblem::NoProfile),
        (Person::XboxRefuses(2148916227), AccountProblem::XboxBanned),
        (Person::XboxRefuses(2148916233), AccountProblem::NoXboxProfile),
        (Person::XboxRefuses(2148916235), AccountProblem::XboxCountry),
        (Person::XboxRefuses(2148916236), AccountProblem::XboxAge),
        (Person::XboxRefuses(2148916238), AccountProblem::XboxChild),
        (Person::XboxRefuses(42), AccountProblem::XboxOther(42)),
    ];
    let computer = Computer::new();
    let launcher = computer.launcher();
    for (person, expected) in cases {
        let error = computer.sign_in(&launcher, person).await.unwrap_err();
        assert_eq!(problem(error), expected, "{person:?}");
    }
    assert!(launcher.accounts().list.accounts.is_empty());
    assert!(!computer.data.accounts_file().exists());
    assert_eq!(format!("{:?}", computer.keyring), "MemoryStore(Mutex { data: {}, poisoned: false, .. })");
}

/// What happens until Mojang approves the launcher's registration.
#[tokio::test]
async fn an_unapproved_launcher_says_so() {
    let computer = Computer::new();
    computer.services.set_approved(false);
    let launcher = computer.launcher();
    let error = computer.sign_in(&launcher, Person::Owner).await.unwrap_err();
    assert!(error.to_string().contains("Mojang hasn't approved Potent Client yet"), "{error}");
    assert_eq!(problem(error), AccountProblem::NotApproved);
    assert!(launcher.accounts().list.accounts.is_empty());

    computer.services.set_approved(true);
    computer.sign_in(&launcher, Person::Owner).await.unwrap();
}

#[tokio::test]
async fn game_pass_counts_as_owning_the_game_while_it_lasts() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let accounts = computer.sign_in(&launcher, Person::GamePass).await.unwrap();
    assert_eq!(accounts.list.accounts[0].profile.name, "KimTester");

    computer.services.set_game_pass(false);
    let launcher = computer.launcher();
    assert_eq!(problem(launcher.session_for_tests().await.unwrap_err()), AccountProblem::NotOwned);
}

#[tokio::test]
async fn cancelling_in_the_browser_or_the_launcher() {
    let computer = Computer::new();
    let launcher = Arc::new(computer.launcher());
    let page = launcher.start_sign_in().await.unwrap();
    let browser = tokio::spawn(browse(format!("{page}&person=cancel")));
    assert_eq!(problem(launcher.finish_sign_in().await.unwrap_err()), AccountProblem::Declined);
    assert!(browser.await.unwrap().contains("Sign-in cancelled"));

    launcher.start_sign_in().await.unwrap();
    let waiting = Arc::clone(&launcher);
    let waiting = tokio::spawn(async move { waiting.finish_sign_in().await });
    tokio::time::sleep(std::time::Duration::from_millis(50)).await;
    launcher.cancel_sign_in();
    assert!(matches!(waiting.await.unwrap(), Err(CoreError::Cancelled)));

    // A page that is opened late, for a sign-in that was replaced, finds nobody listening.
    let old = launcher.start_sign_in().await.unwrap();
    computer.sign_in(&launcher, Person::Owner).await.unwrap();
    assert!(reqwest::get(old).await.is_err());
    assert_eq!(launcher.accounts().list.accounts.len(), 1);
}

#[tokio::test]
async fn switching_and_signing_out() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    computer.sign_in(&launcher, Person::SecondOwner).await.unwrap();
    assert_eq!(launcher.accounts().list.active.as_deref(), Some(SAM), "the newest one plays");

    launcher.select_account(ALEX).unwrap();
    assert_eq!(launcher.session_for_tests().await.unwrap().profile().name, "AlexTester");
    assert!(launcher.select_account("nobody").is_err());

    let accounts = launcher.sign_out(ALEX).await.unwrap();
    assert_eq!(accounts.list.active.as_deref(), Some(SAM));
    assert!(computer.keyring.load(ALEX).unwrap().is_none(), "nothing stays behind");
    assert!(computer.keyring.load(SAM).unwrap().is_some());
    launcher.sign_out(SAM).await.unwrap();
    assert_eq!(problem(launcher.session_for_tests().await.unwrap_err()), AccountProblem::SignedOut);
    assert!(computer.launcher().accounts().list.accounts.is_empty());
}

/// A computer whose keyring doesn't work.
#[derive(Debug)]
struct NoKeyring;

impl TokenStore for NoKeyring {
    fn save(&self, _: &str, _: &Secret) -> Result<(), String> {
        Err("no keyring".to_string())
    }
    fn load(&self, _: &str) -> Result<Option<Secret>, String> {
        Err("no keyring".to_string())
    }
    fn delete(&self, _: &str) -> Result<(), String> {
        Err("no keyring".to_string())
    }
}

#[tokio::test]
async fn without_a_keyring_the_sign_in_lasts_until_the_launcher_closes() {
    let computer = Computer::new();
    let start =
        || Launcher::with_test_servers(computer.data.clone(), endpoints(&computer.services), Arc::new(NoKeyring), &[]);
    let launcher = start().unwrap();
    let accounts = computer.sign_in(&launcher, Person::Owner).await.unwrap();
    assert!(accounts.notice.unwrap().contains("sign in again the next time"));
    launcher.session_for_tests().await.unwrap();
    // It never pretends to have deleted something it couldn't reach.
    assert!(launcher.sign_out(ALEX).await.unwrap_err().to_string().contains("You are still signed in"));

    let error = start().unwrap().session_for_tests().await.unwrap_err();
    assert!(error.to_string().contains("could not be read (no keyring)"), "{error}");
}

#[tokio::test]
async fn service_problems_are_not_blamed_on_the_account() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    for (path, status, expected) in [
        ("/xbox/user", 503, "has a problem right now (HTTP 503)"),
        ("/minecraft/minecraft/profile", 500, "has a problem right now (HTTP 500)"),
        ("/minecraft/authentication", 429, "too many sign-ins"),
        ("/minecraft/authentication", 403, "HTTP 403"),
        ("/microsoft/token", 502, "HTTP 502"),
    ] {
        computer.services.fail(path, Fault::Status(status), 1);
        let error = computer.sign_in(&launcher, Person::Owner).await.unwrap_err();
        assert!(!matches!(error, CoreError::Account(_)), "{error:?}");
        assert!(error.to_string().contains(expected), "{error}");
    }
    // An outage while renewing keeps the account signed in.
    drop(computer.signed_in().await);
    let launcher = computer.launcher();
    computer.services.fail("/xbox/user", Fault::Status(503), 1);
    assert!(launcher.session_for_tests().await.is_err());
    assert!(!launcher.accounts().list.accounts[0].needs_sign_in);
    launcher.session_for_tests().await.unwrap();
}

#[tokio::test]
async fn a_damaged_account_list_is_set_aside() {
    let computer = Computer::new();
    drop(computer.signed_in().await);
    std::fs::write(computer.data.accounts_file(), b"{ not json").unwrap();
    let launcher = computer.launcher();
    assert!(launcher.accounts().list.accounts.is_empty());
    assert!(launcher.accounts().notice.unwrap().contains("sign in again"));
    assert!(computer.files().iter().any(|file| file.to_string_lossy().starts_with("accounts.json.broken-")));
}

/// The promise that matters most: codes and tokens are in the keyring and in memory, nowhere else.
#[tokio::test]
async fn no_secret_reaches_a_file_or_a_log() {
    let computer = Computer::new();
    drop(computer.signed_in().await);
    let launcher = computer.launcher();
    computer.sign_in(&launcher, Person::SecondOwner).await.unwrap();
    launcher.select_account(ALEX).unwrap();
    launcher.play().await.unwrap();
    #[cfg(unix)]
    {
        crate::play::running(&launcher).await;
        std::fs::write(computer.data.game_dir().join("end-with.txt"), "0").unwrap();
    }
    // Windows can't start the pretend game, which is a script. What the launcher writes about that counts here as well.
    let error = finished(&launcher).await.error;
    assert_eq!(error.is_some(), cfg!(windows), "{error:?}");
    // Failing requests are logged, so make one fail while it carries a token.
    computer.services.fail("/minecraft/minecraft/profile", Fault::Status(401), 1);
    assert!(computer.sign_in(&launcher, Person::Owner).await.is_err());

    let secrets = computer.services.secrets();
    assert!(secrets.len() > 15, "{}", secrets.len());
    let leaks = |text: &[u8]| {
        let text = String::from_utf8_lossy(text);
        secrets.iter().find(|secret| text.contains(secret.as_str())).cloned()
    };
    assert_eq!(leaks(&logs().lock().unwrap()), None, "in the log");
    let mut checked = 0;
    for file in computer.files() {
        // Written by the pretend game, to show how it was started.
        if !file.ends_with("started-with.txt") {
            assert_eq!(leaks(&std::fs::read(computer.data.root().join(&file)).unwrap()), None, "in {file:?}");
            checked += 1;
        }
    }
    assert!(checked > 100, "{checked}");
}
