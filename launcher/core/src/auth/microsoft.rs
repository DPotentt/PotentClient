//! Microsoft's part of the sign-in: the authorization code flow with PKCE, and refresh tokens.
//! <https://learn.microsoft.com/entra/identity-platform/v2-oauth2-auth-code-flow>

use base64::Engine;
use base64::prelude::BASE64_URL_SAFE_NO_PAD;
use reqwest::Url;
use serde::Deserialize;
use sha2::{Digest, Sha256};

use super::problem::AccountProblem;
use super::session::Secret;
use super::{MICROSOFT_CLIENT_ID, REDIRECT_URI, SCOPE};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::http::network_error;

/// One sign-in: the page to open, and the values that tie the browser's answer to it.
#[derive(Debug)]
pub struct Attempt {
    /// Microsoft's sign-in page for this attempt.
    pub url: String,
    /// Comes back with the answer. An answer without it wasn't meant for this attempt.
    pub state: String,
    /// Proves to Microsoft that whoever redeems the code also started the sign-in. Another program
    /// that got hold of the code couldn't use it.
    verifier: Secret,
    redirect_uri: String,
}

/// What Microsoft gives for a finished sign-in.
#[derive(Debug)]
pub struct Tokens {
    pub access: Secret,
    /// Gets new tokens later without asking the user. Microsoft replaces it on every use.
    pub refresh: Secret,
}

/// Random text, safe to use in an address.
fn random_text(bytes: usize) -> Result<String> {
    let mut random = vec![0; bytes];
    getrandom::fill(&mut random)
        .map_err(|e| CoreError::Invalid(format!("The system couldn't provide random numbers: {e}")))?;
    Ok(BASE64_URL_SAFE_NO_PAD.encode(random))
}

fn challenge(verifier: &str) -> String {
    BASE64_URL_SAFE_NO_PAD.encode(Sha256::digest(verifier))
}

impl Attempt {
    /// Prepare a sign-in whose answer arrives on `port`.
    pub fn new(endpoints: &Endpoints, port: u16) -> Result<Self> {
        let (state, verifier) = (random_text(16)?, random_text(32)?);
        let redirect_uri = format!("{REDIRECT_URI}:{port}");
        let url = Url::parse_with_params(
            &endpoints.microsoft_authorize,
            [
                ("client_id", MICROSOFT_CLIENT_ID),
                ("response_type", "code"),
                ("redirect_uri", &redirect_uri),
                ("response_mode", "query"),
                ("scope", SCOPE),
                ("state", &state),
                ("code_challenge", &challenge(&verifier)),
                ("code_challenge_method", "S256"),
                // Always ask which account, so a second one can be added.
                ("prompt", "select_account"),
            ],
        )
        .map_err(|e| CoreError::Invalid(format!("Could not build the sign-in address: {e}")))?;
        Ok(Self { url: url.into(), state, verifier: Secret::new(verifier), redirect_uri })
    }
}

/// Exchange the code from the browser for tokens.
pub async fn redeem(
    client: &reqwest::Client,
    endpoints: &Endpoints,
    attempt: &Attempt,
    code: &Secret,
) -> Result<Tokens> {
    let form = [
        ("grant_type", "authorization_code"),
        ("code", code.expose()),
        ("redirect_uri", &attempt.redirect_uri),
        ("code_verifier", attempt.verifier.expose()),
    ];
    request_tokens(client, endpoints, &form).await
}

/// Get new tokens for an account that signed in before.
/// [`AccountProblem::Expired`] means the user has to sign in again.
pub async fn refresh(client: &reqwest::Client, endpoints: &Endpoints, token: &Secret) -> Result<Tokens> {
    let form = [("grant_type", "refresh_token"), ("refresh_token", token.expose())];
    request_tokens(client, endpoints, &form).await
}

async fn request_tokens(client: &reqwest::Client, endpoints: &Endpoints, form: &[(&str, &str)]) -> Result<Tokens> {
    #[derive(Deserialize)]
    struct Granted {
        access_token: String,
        refresh_token: String,
    }
    #[derive(Deserialize)]
    struct Refused {
        error: String,
        #[serde(default)]
        error_description: String,
    }

    let url = &endpoints.microsoft_token;
    let network = |e: reqwest::Error| network_error(url, &e);
    let common = [("client_id", MICROSOFT_CLIENT_ID), ("scope", SCOPE)];
    let form: Vec<_> = common.iter().chain(form).collect();
    let response = client.post(url).form(&form).send().await.map_err(network)?;
    let status = response.status();
    let body = response.bytes().await.map_err(network)?;
    if status.is_success() {
        // Not the parser's own message: it could quote part of a token.
        let granted: Granted = serde_json::from_slice(&body)
            .map_err(|_| CoreError::Parse { what: url.clone(), message: "no tokens in the answer".to_string() })?;
        return Ok(Tokens { access: Secret::new(granted.access_token), refresh: Secret::new(granted.refresh_token) });
    }
    match serde_json::from_slice::<Refused>(&body) {
        Ok(refused) => {
            // Microsoft's descriptions name the problem and some tracing ids, never tokens.
            tracing::warn!("Microsoft refused: {}: {}", refused.error, refused.error_description);
            Err(match refused.error.as_str() {
                "invalid_grant" | "interaction_required" | "login_required" | "consent_required" => {
                    AccountProblem::Expired.into()
                }
                other => CoreError::Invalid(format!("Microsoft refused the sign-in ({other}). Try again later.")),
            })
        }
        Err(_) => Err(CoreError::Http { url: url.clone(), status: status.as_u16() }),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn challenge_matches_the_standards_example() {
        // RFC 7636, appendix B.
        assert_eq!(
            challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        );
    }

    #[test]
    fn the_address_asks_for_exactly_what_is_needed() {
        let attempt = Attempt::new(&Endpoints::default(), 54321).unwrap();
        let url = Url::parse(&attempt.url).unwrap();
        assert_eq!(url.host_str(), Some("login.microsoftonline.com"));
        assert_eq!(url.path(), "/consumers/oauth2/v2.0/authorize");
        let get = |name: &str| url.query_pairs().find(|(key, _)| key == name).map(|(_, value)| value.into_owned());
        assert_eq!(get("client_id").as_deref(), Some(MICROSOFT_CLIENT_ID));
        assert_eq!(get("redirect_uri").as_deref(), Some("http://localhost:54321"));
        assert_eq!(get("scope").as_deref(), Some("XboxLive.signin offline_access"));
        assert_eq!(get("state"), Some(attempt.state.clone()));
        assert_eq!(get("code_challenge"), Some(challenge(attempt.verifier.expose())));
        assert!(!attempt.url.contains(attempt.verifier.expose()), "the verifier stays here until the code is redeemed");
        // RFC 7636 wants at least 43 characters.
        assert!(attempt.verifier.expose().len() >= 43);
    }

    #[test]
    fn every_attempt_is_different() {
        let (a, b) = (Attempt::new(&Endpoints::default(), 1).unwrap(), Attempt::new(&Endpoints::default(), 1).unwrap());
        assert!(a.state != b.state && a.verifier != b.verifier);
    }
}
