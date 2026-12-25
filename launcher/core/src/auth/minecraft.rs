//! From a Microsoft token to a Minecraft session: Xbox Live, Xbox's security token service, and
//! Minecraft's account API, which also says whether the account owns the game.
//! There is no official documentation; <https://minecraft.wiki/w/Microsoft_authentication> describes it.

use base64::Engine;
use base64::prelude::BASE64_URL_SAFE_NO_PAD;
use reqwest::RequestBuilder;
use serde::Deserialize;
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

use super::problem::AccountProblem;
use super::session::{Profile, Secret, Session, Skin};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::http::network_error;

/// Entitlements that include Minecraft: Java Edition: bought, or through a Game Pass subscription.
/// The list can also contain other games, such as Bedrock Edition or Dungeons, which don't count.
const JAVA_EDITION: [&str; 4] =
    ["product_minecraft", "game_minecraft", "product_game_pass_pc", "product_game_pass_ultimate"];

/// A refusal, with whatever explanation came with it.
struct Refusal {
    status: u16,
    body: Value,
}

/// Send a request. The outer error is a network problem or an answer that makes no sense; the inner
/// one is the service saying no.
async fn send<T: DeserializeOwned>(url: &str, request: RequestBuilder) -> Result<Result<T, Refusal>> {
    let network = |e: reqwest::Error| network_error(url, &e);
    let response = request.header("Accept", "application/json").send().await.map_err(network)?;
    let status = response.status();
    let body = response.bytes().await.map_err(network)?;
    if status.is_success() {
        // Not the parser's own message: it could quote part of a token.
        return serde_json::from_slice(&body).map(Ok).map_err(|_| CoreError::Parse {
            what: url.to_string(),
            message: "the answer has an unknown format".to_string(),
        });
    }
    if status.as_u16() == 429 {
        return Err(CoreError::Invalid(
            "There were too many sign-ins in a short time. Wait a few minutes, then try again.".to_string(),
        ));
    }
    if status.is_server_error() {
        let host = url.split('/').nth(2).unwrap_or(url);
        return Err(CoreError::Invalid(format!(
            "{host} has a problem right now (HTTP {}). Try again later.",
            status.as_u16()
        )));
    }
    Ok(Err(Refusal { status: status.as_u16(), body: serde_json::from_slice(&body).unwrap_or(Value::Null) }))
}

fn unexpected(url: &str) -> impl Fn(Refusal) -> CoreError {
    move |refusal| CoreError::Http { url: url.to_string(), status: refusal.status }
}

/// Exchange a Microsoft token for a Minecraft session, for an account that owns the game.
pub async fn sign_in(client: &reqwest::Client, endpoints: &Endpoints, microsoft: &Secret) -> Result<Session> {
    #[derive(Deserialize)]
    #[serde(rename_all = "PascalCase")]
    struct Xbox {
        token: String,
        display_claims: Claims,
    }
    #[derive(Deserialize)]
    struct Claims {
        xui: Vec<User>,
    }
    #[derive(Deserialize)]
    struct User {
        /// "User hash": names the account in the next request.
        uhs: String,
    }
    #[derive(Deserialize)]
    struct Minecraft {
        access_token: String,
        expires_in: u64,
    }

    let url = &endpoints.xbox_user;
    let body = json!({
        "Properties": {
            "AuthMethod": "RPS",
            "SiteName": "user.auth.xboxlive.com",
            "RpsTicket": format!("d={}", microsoft.expose()),
        },
        "RelyingParty": "http://auth.xboxlive.com",
        "TokenType": "JWT",
    });
    let user: Xbox = send(url, client.post(url).json(&body)).await?.map_err(unexpected(url))?;

    let url = &endpoints.xbox_xsts;
    let body = json!({
        "Properties": { "SandboxId": "RETAIL", "UserTokens": [user.token] },
        "RelyingParty": "rp://api.minecraftservices.com/",
        "TokenType": "JWT",
    });
    let xsts: Xbox = send(url, client.post(url).json(&body)).await?.map_err(|refusal| {
        match refusal.body.get("XErr").and_then(Value::as_u64) {
            Some(code) => AccountProblem::from_xerr(code).into(),
            None => unexpected(url)(refusal),
        }
    })?;
    let hash = xsts
        .display_claims
        .xui
        .first()
        .map(|user| user.uhs.as_str())
        .ok_or_else(|| CoreError::Parse { what: url.clone(), message: "the answer names no user".to_string() })?;

    let url = &format!("{}/authentication/login_with_xbox", endpoints.minecraft_services);
    let body = json!({ "identityToken": format!("XBL3.0 x={hash};{}", xsts.token) });
    let minecraft: Minecraft = send(url, client.post(url).json(&body)).await?.map_err(|refusal| {
        let reason = refusal.body.get("errorMessage").and_then(Value::as_str).unwrap_or_default();
        tracing::warn!("Minecraft refused the sign-in: HTTP {} {reason}", refusal.status);
        if refusal.status == 403 && reason.contains("app registration") {
            AccountProblem::NotApproved.into()
        } else {
            unexpected(url)(refusal)
        }
    })?;
    let token = Secret::new(minecraft.access_token);

    check_ownership(client, endpoints, &token).await?;
    let profile = profile(client, endpoints, &token).await?;
    Ok(Session {
        profile,
        xuid: xuid(token.expose()),
        access_token: token,
        expires_at: fsutil::unix_now() + minecraft.expires_in,
    })
}

async fn check_ownership(client: &reqwest::Client, endpoints: &Endpoints, token: &Secret) -> Result<()> {
    #[derive(Deserialize)]
    struct Entitlements {
        #[serde(default)]
        items: Vec<Item>,
    }
    #[derive(Deserialize)]
    struct Item {
        name: String,
    }
    let url = &format!("{}/entitlements/mcstore", endpoints.minecraft_services);
    let owned: Entitlements = send(url, client.get(url).bearer_auth(token.expose())).await?.map_err(unexpected(url))?;
    if owned.items.iter().any(|item| JAVA_EDITION.contains(&item.name.as_str())) {
        Ok(())
    } else {
        Err(AccountProblem::NotOwned.into())
    }
}

async fn profile(client: &reqwest::Client, endpoints: &Endpoints, token: &Secret) -> Result<Profile> {
    #[derive(Deserialize)]
    struct Answer {
        id: String,
        name: String,
        #[serde(default)]
        skins: Vec<AnswerSkin>,
    }
    #[derive(Deserialize)]
    struct AnswerSkin {
        state: String,
        url: String,
        #[serde(default)]
        variant: String,
    }
    let url = &format!("{}/minecraft/profile", endpoints.minecraft_services);
    let answer: Answer = send(url, client.get(url).bearer_auth(token.expose())).await?.map_err(|refusal| {
        if refusal.status == 404 { AccountProblem::NoProfile.into() } else { unexpected(url)(refusal) }
    })?;
    // Both end up in a command line, a file and the interface.
    let id_ok = answer.id.len() == 32 && answer.id.bytes().all(|b| b.is_ascii_hexdigit());
    let name_ok = (1..=25).contains(&answer.name.chars().count()) && !answer.name.contains(char::is_control);
    if !id_ok || !name_ok {
        return Err(CoreError::Parse { what: url.clone(), message: "the player profile makes no sense".to_string() });
    }
    let skin = answer.skins.into_iter().find(|skin| skin.state == "ACTIVE");
    Ok(Profile {
        id: answer.id,
        name: answer.name,
        skin: skin.map(|skin| Skin { slim: skin.variant == "SLIM", url: skin.url }),
    })
}

/// The Xbox user id inside a Minecraft token (a JWT). The game passes it on when it reports usage
/// data; it isn't needed to play.
fn xuid(token: &str) -> Option<String> {
    #[derive(Deserialize)]
    struct Payload {
        xuid: String,
    }
    let payload = BASE64_URL_SAFE_NO_PAD.decode(token.split('.').nth(1)?.trim_end_matches('=')).ok()?;
    let payload: Payload = serde_json::from_slice(&payload).ok()?;
    payload.xuid.bytes().all(|b| b.is_ascii_digit()).then_some(payload.xuid)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_the_xuid_from_a_token() {
        let token = |payload: &str| format!("h.{}.s", BASE64_URL_SAFE_NO_PAD.encode(payload));
        assert_eq!(xuid(&token(r#"{"xuid":"2533274790000000","sub":"x"}"#)).as_deref(), Some("2533274790000000"));
        assert_eq!(xuid(&token(r#"{"xuid":"--demo"}"#)), None, "it becomes a program argument");
        assert_eq!(xuid(&token("{}")), None);
        assert_eq!(xuid("not a token"), None);
    }
}
