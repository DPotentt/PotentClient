//! A pretend Discord that asks who somebody is, as strict as the real one: no secret, but the password of the attempt.

use base64::Engine;
use base64::prelude::BASE64_URL_SAFE_NO_PAD;
use serde_json::json;
use sha2::{Digest, Sha256};

use crate::http::{Reply, Request};

struct Question {
    back: String,
    challenge: String,
    used: bool,
}

#[derive(Default)]
pub struct Discord {
    questions: Vec<Question>,
}

impl Discord {
    pub fn answer(&mut self, request: &Request) -> Option<Reply> {
        let path = request.path.strip_prefix("/discord")?;
        match path {
            // The page only looks like Discord's in what it is for.
            "/oauth2/authorize" => {
                let query = request.query();
                let get = |name: &str| query.get(name).cloned().unwrap_or_default();
                if get("scope") != "identify"
                    || get("response_type") != "code"
                    || get("code_challenge_method") != "S256"
                {
                    return Some(Reply::text(400, "not a question that Discord knows"));
                }
                self.questions.push(Question {
                    back: get("redirect_uri"),
                    challenge: get("code_challenge"),
                    used: false,
                });
                let to = format!("{}?state={}", get("redirect_uri"), get("state"));
                Some(Reply::html(format!(
                    "<!doctype html><title>Pretend Discord</title><h1>Pretend Discord</h1><p>Potent Client wants to know who you are.</p>\
                     <p><a href=\"{to}&code=D-{}\">Authorise</a></p><p><a href=\"{to}&error=access_denied\">Cancel</a></p>",
                    self.questions.len()
                )))
            }
            "/api/oauth2/token" => {
                let form = request.form();
                let get = |name: &str| form.get(name).cloned().unwrap_or_default();
                let number =
                    get("code").strip_prefix("D-").and_then(|number| number.parse::<usize>().ok()).unwrap_or(0);
                let question = number.checked_sub(1).and_then(|number| self.questions.get_mut(number));
                let hash = BASE64_URL_SAFE_NO_PAD.encode(Sha256::digest(get("code_verifier")));
                Some(match question {
                    Some(one) if !one.used && one.challenge == hash && one.back == get("redirect_uri") => {
                        one.used = true;
                        Reply::json(
                            200,
                            &json!({ "access_token": "pretend Discord", "token_type": "Bearer", "scope": "identify" }),
                        )
                    }
                    _ => Reply::json(400, &json!({ "error": "invalid_grant" })),
                })
            }
            "/api/oauth2/token/revoke" => Some(Reply::json(200, &json!({}))),
            "/api/users/@me" if request.bearer() == Some("pretend Discord") => {
                Some(Reply::json(200, &json!({ "id": "42", "username": "alex" })))
            }
            _ => Some(Reply::json(401, &json!({ "message": "401: Unauthorized", "code": 0 }))),
        }
    }
}
