//! Microsoft, Xbox and Minecraft's account API.

use std::collections::HashMap;

use base64::Engine;
use base64::prelude::{BASE64_STANDARD, BASE64_URL_SAFE_NO_PAD};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};

use crate::files;
use crate::http::{Reply, Request};

/// The Microsoft accounts that exist here.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Person {
    /// Bought Minecraft: Java Edition.
    Owner,
    /// Another owner.
    SecondOwner,
    /// Plays through PC Game Pass.
    GamePass,
    /// Has other Minecraft games, but not Java Edition.
    BedrockOnly,
    /// Owns the game but has never chosen a player name.
    NoProfile,
    /// Xbox refuses this account with a number that says why.
    XboxRefuses(u64),
}

impl Person {
    /// The choices on the sign-in page.
    const ON_THE_PAGE: [(&'static str, &'static str, Self); 6] = [
        ("owner", "Alex, who owns Minecraft", Self::Owner),
        ("second", "Sam, who owns Minecraft too", Self::SecondOwner),
        ("gamepass", "Kim, with PC Game Pass", Self::GamePass),
        ("bedrock", "Robin, who only has Bedrock Edition", Self::BedrockOnly),
        ("noprofile", "Noor, without a player name", Self::NoProfile),
        ("child", "Mika, a child account", Self::XboxRefuses(2148916238)),
    ];

    /// Player name and id.
    fn player(self) -> Option<(&'static str, &'static str)> {
        match self {
            Self::Owner => Some(("AlexTester", "11111111111141118111111111111111")),
            Self::SecondOwner => Some(("SamTester", "22222222222242228222222222222222")),
            Self::GamePass => Some(("KimTester", "33333333333343338333333333333333")),
            Self::BedrockOnly | Self::NoProfile | Self::XboxRefuses(_) => None,
        }
    }

    fn entitlements(self) -> &'static [&'static str] {
        match self {
            Self::Owner | Self::SecondOwner | Self::NoProfile => &["product_minecraft", "game_minecraft"],
            Self::GamePass => &["product_game_pass_pc"],
            Self::BedrockOnly => &["product_minecraft_bedrock", "game_minecraft_bedrock", "product_dungeons"],
            Self::XboxRefuses(_) => &[],
        }
    }
}

/// A code that was handed to the browser and not redeemed yet.
struct Code {
    person: Person,
    challenge: String,
    redirect_uri: String,
}

pub struct AccountServices {
    client_id: String,
    pub next_person: Option<Person>,
    pub approved: bool,
    pub game_pass: bool,
    pub chat: bool,
    pub secrets: Vec<String>,
    codes: HashMap<String, Code>,
    refresh_tokens: HashMap<String, Person>,
    microsoft_tokens: HashMap<String, Person>,
    xbox_tokens: HashMap<String, Person>,
    xsts_tokens: HashMap<String, Person>,
    minecraft_tokens: HashMap<String, Person>,
    /// Who has said to Mojang that they join a server, by what the server has told them.
    joined: HashMap<String, Person>,
}

/// Somebody's public profile, as the session server has it.
fn profile(name: &str, id: &str) -> Value {
    let url = format!("http://textures.minecraft.net/texture/{}", files::skin_name(name));
    let textures = json!({ "profileId": id, "profileName": name, "textures": { "SKIN": { "url": url } } });
    let value = BASE64_STANDARD.encode(textures.to_string());
    json!({ "id": id, "name": name, "properties": [{ "name": "textures", "value": value }] })
}

fn invalid_grant(description: &str) -> Reply {
    Reply::json(400, &json!({ "error": "invalid_grant", "error_description": description }))
}

impl AccountServices {
    pub fn new(client_id: &str) -> Self {
        Self {
            client_id: client_id.to_string(),
            next_person: None,
            approved: true,
            game_pass: true,
            chat: true,
            secrets: Vec::new(),
            codes: HashMap::new(),
            refresh_tokens: HashMap::new(),
            microsoft_tokens: HashMap::new(),
            xbox_tokens: HashMap::new(),
            xsts_tokens: HashMap::new(),
            minecraft_tokens: HashMap::new(),
            joined: HashMap::new(),
        }
    }

    pub fn revoke_all(&mut self) {
        self.refresh_tokens.clear();
    }

    /// A new secret. The names make a leak easy to spot.
    fn secret(&mut self, kind: &str) -> String {
        let secret = format!("fake-{kind}-secret-{:04}", self.secrets.len());
        self.secrets.push(secret.clone());
        secret
    }

    pub fn answer(&mut self, request: &Request) -> Option<Reply> {
        Some(match (request.method.as_str(), request.path.as_str()) {
            ("GET", "/microsoft/authorize") => self.authorize(request),
            ("POST", "/microsoft/token") => self.token(request),
            ("POST", "/xbox/user") => self.xbox_user(&request.json()),
            ("POST", "/xbox/xsts") => self.xbox_xsts(&request.json()),
            ("POST", "/minecraft/authentication/login_with_xbox") => self.login(&request.json()),
            ("GET", "/minecraft/entitlements/mcstore") => match self.player(request) {
                Some(person) => {
                    let owned = if self.game_pass || person != Person::GamePass { person.entitlements() } else { &[] };
                    let items: Vec<Value> =
                        owned.iter().map(|name| json!({ "name": name, "signature": "not checked" })).collect();
                    Reply::json(200, &json!({ "items": items, "signature": "not checked", "keyId": "1" }))
                }
                None => Reply::text(401, ""),
            },
            ("GET", "/minecraft/minecraft/profile") => match self.player(request).map(Person::player) {
                Some(Some((name, id))) => Reply::json(
                    200,
                    &json!({
                        "id": id,
                        "name": name,
                        "skins": [{
                            "id": "00000000-0000-0000-0000-000000000001",
                            "state": "ACTIVE",
                            // The real service also answers with an unencrypted address.
                            "url": format!("http://textures.minecraft.net/texture/{}", files::skin_name(name)),
                            "variant": if name.starts_with("Alex") { "SLIM" } else { "CLASSIC" },
                        }],
                        "capes": [],
                    }),
                ),
                Some(None) => Reply::json(
                    404,
                    &json!({
                        "path": "/minecraft/profile", "errorType": "NOT_FOUND", "error": "NOT_FOUND",
                        "errorMessage": "The server has not found anything matching the request URI",
                    }),
                ),
                None => Reply::text(401, ""),
            },
            ("GET", "/minecraft/player/attributes") => match self.player(request) {
                Some(_) => Reply::json(200, &json!({ "privileges": { "onlineChat": { "enabled": self.chat } } })),
                None => Reply::text(401, ""),
            },
            ("POST", "/session/join") => self.join(&request.json()),
            ("GET", "/session/hasJoined") => {
                let query = request.query();
                let get = |name: &str| query.get(name).map(String::as_str).unwrap_or_default();
                // Stricter than Mojang, who tells it more than once.
                match self.joined.remove(get("serverId")).and_then(Person::player) {
                    Some((name, id)) if name == get("username") => Reply::json(200, &profile(name, id)),
                    _ => Reply::text(204, ""),
                }
            }
            ("GET", path) if path.starts_with("/minecraft/minecraft/profile/lookup/name/") => {
                let name = path.rsplit('/').next().unwrap_or_default();
                let known = Self::everybody().find(|(known, _)| known.eq_ignore_ascii_case(name));
                known.map_or_else(
                    || Reply::json(404, &json!({ "errorMessage": "Couldn't find any profile with that name" })),
                    |(name, id)| Reply::json(200, &json!({ "id": id, "name": name })),
                )
            }
            ("GET", path) if path.starts_with("/session/profile/") => {
                let known = Self::everybody().find(|(_, id)| path.ends_with(id));
                known.map_or_else(|| Reply::text(204, ""), |(name, id)| Reply::json(200, &profile(name, id)))
            }
            _ => return None,
        })
    }

    fn everybody() -> impl Iterator<Item = (&'static str, &'static str)> {
        Person::ON_THE_PAGE.iter().filter_map(|(.., person)| person.player())
    }

    fn join(&mut self, body: &Value) -> Reply {
        let get = |name: &str| body[name].as_str().unwrap_or_default();
        let person = self.minecraft_tokens.get(get("accessToken")).copied();
        match person.filter(|person| person.player().is_some_and(|(_, id)| id == get("selectedProfile"))) {
            Some(person) => {
                self.joined.insert(get("serverId").to_string(), person);
                Reply::text(204, "")
            }
            None => {
                Reply::json(403, &json!({ "error": "ForbiddenOperationException", "path": "/session/minecraft/join" }))
            }
        }
    }

    fn player(&self, request: &Request) -> Option<Person> {
        self.minecraft_tokens.get(request.bearer()?).copied()
    }

    /// Microsoft's sign-in page.
    fn authorize(&mut self, request: &Request) -> Reply {
        let query = request.query();
        let get = |name: &str| query.get(name).map(String::as_str).unwrap_or_default();
        let scopes: Vec<&str> = get("scope").split(' ').collect();
        let problem = if get("client_id") != self.client_id {
            Some("unknown client_id")
        } else if get("response_type") != "code" || get("response_mode") != "query" {
            Some("unsupported response type")
        } else if !get("redirect_uri").starts_with("http://localhost:") {
            Some("redirect_uri is not registered")
        } else if !scopes.contains(&"XboxLive.signin") || !scopes.contains(&"offline_access") {
            Some("missing scope")
        } else if get("code_challenge_method") != "S256" || get("code_challenge").len() != 43 {
            Some("PKCE is required")
        } else if get("state").is_empty() {
            Some("missing state")
        } else {
            None
        };
        if let Some(problem) = problem {
            return Reply::text(400, problem);
        }
        let back = |answer: &[(&str, &str)]| {
            let answer = form_urlencoded::Serializer::new(String::new())
                .extend_pairs(answer)
                .append_pair("state", get("state"))
                .finish();
            Reply::redirect(format!("{}/?{answer}", get("redirect_uri")))
        };
        let chosen = Person::ON_THE_PAGE.iter().find(|(id, ..)| *id == get("person")).map(|(.., person)| *person);
        if get("person") == "cancel" {
            return back(&[("error", "access_denied"), ("error_description", "The user cancelled.")]);
        }
        let Some(person) = chosen.or(self.next_person) else { return choice_page(request.raw_query()) };
        let code = self.secret("code");
        let reply = back(&[("code", &code)]);
        let (challenge, redirect_uri) = (get("code_challenge").to_string(), get("redirect_uri").to_string());
        self.codes.insert(code, Code { person, challenge, redirect_uri });
        reply
    }

    fn token(&mut self, request: &Request) -> Reply {
        let form = request.form();
        let get = |name: &str| form.get(name).map(String::as_str).unwrap_or_default();
        if get("client_id") != self.client_id || !get("scope").contains("XboxLive.signin") {
            return Reply::json(
                400,
                &json!({ "error": "invalid_request", "error_description": "bad client or scope" }),
            );
        }
        let person = match get("grant_type") {
            "authorization_code" => {
                // A code works once, even if the attempt fails.
                let Some(code) = self.codes.remove(get("code")) else { return invalid_grant("unknown code") };
                let challenge = BASE64_URL_SAFE_NO_PAD.encode(Sha256::digest(get("code_verifier")));
                if challenge != code.challenge {
                    return invalid_grant("the code_verifier doesn't match");
                }
                if get("redirect_uri") != code.redirect_uri {
                    return invalid_grant("the redirect_uri doesn't match");
                }
                code.person
            }
            // Stricter than Microsoft, where an old refresh token works for a while longer. This way
            // the tests notice if the launcher doesn't keep the new one.
            "refresh_token" => match self.refresh_tokens.remove(get("refresh_token")) {
                Some(person) => person,
                None => return invalid_grant("the refresh token has expired or was revoked"),
            },
            _ => return Reply::json(400, &json!({ "error": "unsupported_grant_type" })),
        };
        let (access, refresh) = (self.secret("microsoft"), self.secret("refresh"));
        self.microsoft_tokens.insert(access.clone(), person);
        self.refresh_tokens.insert(refresh.clone(), person);
        Reply::json(
            200,
            &json!({
                "token_type": "Bearer", "scope": "XboxLive.signin", "expires_in": 3600,
                "access_token": access, "refresh_token": refresh,
            }),
        )
    }

    fn xbox_user(&mut self, body: &Value) -> Reply {
        let properties = &body["Properties"];
        let ticket = properties["RpsTicket"].as_str().and_then(|ticket| ticket.strip_prefix("d="));
        let person = ticket.and_then(|token| self.microsoft_tokens.get(token)).copied();
        let request_ok = properties["AuthMethod"] == "RPS"
            && properties["SiteName"] == "user.auth.xboxlive.com"
            && body["RelyingParty"] == "http://auth.xboxlive.com"
            && body["TokenType"] == "JWT";
        match person {
            Some(person) if request_ok => {
                let token = self.secret("xbox");
                self.xbox_tokens.insert(token.clone(), person);
                Reply::json(200, &xbox_answer(&token, person))
            }
            _ => Reply::text(400, ""),
        }
    }

    fn xbox_xsts(&mut self, body: &Value) -> Reply {
        let token = body["Properties"]["UserTokens"][0].as_str().unwrap_or_default();
        let request_ok = body["Properties"]["SandboxId"] == "RETAIL"
            && body["RelyingParty"] == "rp://api.minecraftservices.com/"
            && body["TokenType"] == "JWT";
        match self.xbox_tokens.get(token).copied() {
            Some(Person::XboxRefuses(code)) => {
                Reply::json(401, &json!({ "Identity": "0", "XErr": code, "Message": "", "Redirect": "" }))
            }
            Some(person) if request_ok => {
                let token = self.secret("xsts");
                self.xsts_tokens.insert(token.clone(), person);
                Reply::json(200, &xbox_answer(&token, person))
            }
            _ => Reply::text(400, ""),
        }
    }

    fn login(&mut self, body: &Value) -> Reply {
        let identity = body["identityToken"].as_str().and_then(|text| text.strip_prefix("XBL3.0 x="));
        let Some((hash, token)) = identity.and_then(|text| text.split_once(';')) else {
            return Reply::text(400, "");
        };
        let Some(person) = self.xsts_tokens.get(token).copied().filter(|person| user_hash(*person) == hash) else {
            return Reply::text(401, "");
        };
        if !self.approved {
            return Reply::json(
                403,
                &json!({
                    "path": "/authentication/login_with_xbox", "errorType": "FORBIDDEN", "error": "FORBIDDEN",
                    "errorMessage": "Invalid app registration, see https://aka.ms/AppRegInfo for more information",
                }),
            );
        }
        // Shaped like the real one, a JWT whose middle part names the Xbox user.
        let secret = self.secret("minecraft");
        let payload = json!({ "xuid": format!("253327479000{}", user_hash(person)), "sub": secret });
        let token = format!("e30.{}.{secret}", BASE64_URL_SAFE_NO_PAD.encode(payload.to_string()));
        self.secrets.push(token.clone());
        self.minecraft_tokens.insert(token.clone(), person);
        Reply::json(
            200,
            &json!({
                "username": "not the player name", "roles": [], "access_token": token,
                "token_type": "Bearer", "expires_in": 86400,
            }),
        )
    }
}

fn user_hash(person: Person) -> String {
    let number = match person {
        Person::Owner => 1,
        Person::SecondOwner => 2,
        Person::GamePass => 3,
        Person::BedrockOnly => 4,
        Person::NoProfile => 5,
        Person::XboxRefuses(_) => 6,
    };
    format!("{number:04}")
}

fn xbox_answer(token: &str, person: Person) -> Value {
    json!({
        "IssueInstant": "2026-12-22T12:00:00.0000000Z",
        "NotAfter": "2027-01-05T12:00:00.0000000Z",
        "Token": token,
        "DisplayClaims": { "xui": [{ "uhs": user_hash(person) }] },
    })
}

/// The page that stands in for Microsoft's, for trying the interface by hand.
fn choice_page(query: &str) -> Reply {
    let query = query.replace('&', "&amp;").replace('"', "&quot;").replace('<', "&lt;");
    let choices: String = Person::ON_THE_PAGE
        .iter()
        .map(|(id, text, _)| (*id, *text))
        .chain([("cancel", "Cancel")])
        .map(|(id, text)| format!("<p><a href=\"/microsoft/authorize?{query}&amp;person={id}\">{text}</a></p>"))
        .collect();
    Reply::html(format!(
        "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><title>Pretend sign-in</title>\
         <body style=\"font:16px system-ui;max-width:32rem;margin:4rem auto\">\
         <h1>Pretend sign-in page</h1><p>This stands in for Microsoft's page while testing the launcher. \
         None of these accounts are real.</p>{choices}</body></html>"
    ))
}

/// The launcher's tests only prove something if these services refuse what the real ones refuse.
#[cfg(test)]
mod tests {
    use super::*;

    const VERIFIER: &str = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    /// The challenge that belongs to it (RFC 7636, appendix B).
    const CHALLENGE: &str = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    fn authorize(services: &mut AccountServices, change: (&str, &str)) -> Reply {
        let mut query = [
            ("client_id", "app"),
            ("response_type", "code"),
            ("response_mode", "query"),
            ("redirect_uri", "http://localhost:5000"),
            ("scope", "XboxLive.signin offline_access"),
            ("code_challenge", CHALLENGE),
            ("code_challenge_method", "S256"),
            ("state", "abc"),
            ("person", "owner"),
        ];
        query.iter_mut().filter(|(name, _)| *name == change.0).for_each(|pair| pair.1 = change.1);
        let query = form_urlencoded::Serializer::new(String::new()).extend_pairs(query).finish();
        services.answer(&Request::get("/microsoft/authorize", &query)).unwrap()
    }

    fn code(services: &mut AccountServices) -> String {
        let reply = authorize(services, ("", ""));
        let (_, answer) = reply.location().unwrap().split_once('?').unwrap();
        form_urlencoded::parse(answer.as_bytes()).find(|(name, _)| name == "code").unwrap().1.into_owned()
    }

    fn redeem(services: &mut AccountServices, code: &str, verifier: &str, redirect_uri: &str) -> u16 {
        let form = form_urlencoded::Serializer::new(String::new())
            .extend_pairs([
                ("client_id", "app"),
                ("scope", "XboxLive.signin offline_access"),
                ("grant_type", "authorization_code"),
                ("code", code),
                ("code_verifier", verifier),
                ("redirect_uri", redirect_uri),
            ])
            .finish();
        services.answer(&Request::post("/microsoft/token", &form)).unwrap().status()
    }

    #[test]
    fn the_page_refuses_incomplete_requests() {
        let mut services = AccountServices::new("app");
        assert_eq!(authorize(&mut services, ("", "")).status(), 302);
        for change in [
            ("client_id", "another app"),
            ("response_type", "token"),
            ("redirect_uri", "https://example.com"),
            ("scope", "XboxLive.signin"),
            ("code_challenge", ""),
            ("code_challenge_method", "plain"),
            ("state", ""),
        ] {
            assert_eq!(authorize(&mut services, change).status(), 400, "{change:?}");
        }
    }

    #[test]
    fn a_code_works_once_and_only_for_who_asked_for_it() {
        let mut services = AccountServices::new("app");
        let right = "http://localhost:5000";
        let first = code(&mut services);
        assert_eq!(redeem(&mut services, &first, VERIFIER, right), 200);
        assert_eq!(redeem(&mut services, &first, VERIFIER, right), 400, "used twice");
        let stolen = code(&mut services);
        assert_eq!(redeem(&mut services, &stolen, "a thief doesn't know the verifier", right), 400);
        let elsewhere = code(&mut services);
        assert_eq!(redeem(&mut services, &elsewhere, VERIFIER, "http://localhost:5001"), 400);
        assert_eq!(redeem(&mut services, "made up", VERIFIER, right), 400);
    }
}
