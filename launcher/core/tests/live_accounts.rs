//! Checks against the real system and the real Microsoft, without signing in. Ignored by default. Run with:
//! cargo test -p potent-launcher-core --test live_accounts -- --ignored --nocapture

use potent_launcher_core::auth::microsoft::Attempt;
use potent_launcher_core::auth::session::Secret;
use potent_launcher_core::auth::token_store::{SystemKeyring, TokenStore};
use potent_launcher_core::endpoints::Endpoints;

/// Saves, reads and deletes one entry in the user's real keyring.
#[tokio::test]
#[ignore = "uses the real keyring"]
async fn the_system_keyring_works() {
    let work = || {
        let name = format!("self-test-{}", std::process::id());
        let keyring = SystemKeyring;
        assert_eq!(keyring.load(&name).unwrap(), None);
        // About as long as Microsoft's refresh tokens.
        let secret = Secret::new("M.C5_".to_string() + &"x!*$".repeat(350));
        keyring.save(&name, &Secret::new("replaced below")).unwrap();
        keyring.save(&name, &secret).unwrap();
        let loaded = keyring.load(&name);
        keyring.delete(&name).unwrap();
        assert_eq!(loaded.unwrap(), Some(secret));
        assert_eq!(keyring.load(&name).unwrap(), None);
        keyring.delete(&name).unwrap();
    };
    // The launcher uses it from a worker thread of its async runtime.
    tokio::task::spawn_blocking(work).await.unwrap();
}

/// Microsoft answers with its sign-in page if the registration, the redirect address and the scopes
/// fit together, and with an error page if not.
#[tokio::test]
#[ignore = "asks Microsoft's real sign-in page"]
async fn microsoft_accepts_the_registration() {
    let attempt = Attempt::new(&Endpoints::default(), 50123).unwrap();
    let client = reqwest::Client::builder().user_agent("Mozilla/5.0").build().unwrap();
    let problem = async |url: &str| {
        let response = client.get(url).send().await.unwrap();
        let (status, host) = (response.status(), response.url().host_str().unwrap().to_string());
        let page = response.text().await.unwrap();
        let known = ["AADSTS", "invalid_request", "unauthorized_client", "invalid_scope", "invalid_client"];
        let found = known.iter().find(|word| page.contains(**word));
        println!("{host}: HTTP {status}, {} bytes, problem: {found:?}", page.len());
        found.is_some() || !status.is_success()
    };
    assert!(!problem(&attempt.url).await, "the real registration");
    // To know that the check notices something: the same with values nobody registered.
    assert!(problem(&attempt.url.replace("8124c72f", "8124c72e")).await, "an unknown client id");
    assert!(problem(&attempt.url.replace("localhost%3A50123", "example.com")).await, "an unknown redirect");
}
