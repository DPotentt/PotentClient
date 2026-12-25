//! Talking to Potent Client's own server (`friends/server`), for friends and for Potent+.

use std::time::Duration;

use potent_shared::friends::{Challenge, Hello, Problem, SignIn, SignedIn, join_id};
use serde::Serialize;
use serde::de::DeserializeOwned;
use serde_json::json;

use crate::auth::session::{Secret, Session};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::http::{Transport, network_error};

/// A little longer than the server itself waits for the AI, corrections included.
const PATIENCE: Duration = Duration::from_secs(8 * 60);

/// The server's answer to something that needs a token.
pub(crate) enum Refused {
    /// The token isn't good any more.
    Token,
    Other(CoreError),
}

impl From<CoreError> for Refused {
    fn from(error: CoreError) -> Self {
        Self::Other(error)
    }
}

pub(crate) fn plain(refused: Refused) -> CoreError {
    match refused {
        Refused::Token => {
            CoreError::Invalid("The friends server doesn't know you any more. Turn friends off and on.".into())
        }
        Refused::Other(error) => error,
    }
}

#[derive(Debug)]
pub(crate) struct OwnServer {
    /// `None` if this launcher was built without one.
    address: Option<String>,
    /// Minecraft's session server.
    sessions: String,
    client: reqwest::Client,
}

impl OwnServer {
    pub fn new(endpoints: &Endpoints, transport: Transport) -> Result<Self> {
        Ok(Self {
            address: endpoints.friends.clone(),
            sessions: endpoints.minecraft_sessions.clone(),
            client: transport.account_client()?,
        })
    }

    pub fn exists(&self) -> bool {
        self.address.is_some()
    }

    pub fn address(&self) -> &str {
        self.address.as_deref().unwrap_or_default()
    }

    /// Show the server who the player is, and get a token from it. Mojang confirms it, and the session goes to nobody else.
    pub async fn sign_in(&self, session: &Session, path: &str) -> Result<Secret> {
        let profile = session.profile();
        let name = profile.name.clone();
        let Challenge { proof } = self.post("/v1/hello", &Hello { name: name.clone() }, None).await.map_err(plain)?;
        let url = format!("{}/join", self.sessions);
        let join = json!({
            "accessToken": session.access_token().expose(),
            "selectedProfile": profile.id,
            "serverId": join_id(&proof),
        });
        let joined = self.client.post(&url).json(&join).send().await.map_err(|e| network_error(&url, &e))?;
        match joined.status().as_u16() {
            200..=299 => {}
            403 => {
                return Err(CoreError::Invalid(
                    "Minecraft's servers say that this account can't play with others.".to_string(),
                ));
            }
            status => return Err(CoreError::Http { url, status }),
        }
        let SignedIn { token, id, .. } = self.post(path, &SignIn { name, proof }, None).await.map_err(plain)?;
        if id != profile.id {
            return Err(CoreError::Invalid("The server takes the player for somebody else.".to_string()));
        }
        Ok(Secret::new(token))
    }

    pub async fn accepted(&self, answer: reqwest::Response, url: &str) -> Result<reqwest::Response, Refused> {
        let status = answer.status();
        if status.is_success() {
            return Ok(answer);
        }
        if status == reqwest::StatusCode::UNAUTHORIZED {
            return Err(Refused::Token);
        }
        let body = answer.bytes().await.unwrap_or_default();
        Err(Refused::Other(match serde_json::from_slice::<Problem>(&body) {
            Ok(Problem { problem }) => CoreError::Invalid(problem),
            Err(_) => CoreError::Http { url: url.to_string(), status: status.as_u16() },
        }))
    }

    pub async fn post<T: DeserializeOwned>(
        &self,
        path: &str,
        what: &impl Serialize,
        token: Option<&Secret>,
    ) -> Result<T, Refused> {
        let url = format!("{}{path}", self.address());
        let mut request = self.client.post(&url).json(what);
        if let Some(token) = token {
            request = request.bearer_auth(token.expose());
        }
        self.read(request, &url).await
    }

    /// For answers that somebody has to think about.
    pub async fn post_patiently<T: DeserializeOwned>(
        &self,
        path: &str,
        what: &impl Serialize,
        token: &Secret,
    ) -> Result<T, Refused> {
        let url = format!("{}{path}", self.address());
        let request = self.client.post(&url).timeout(PATIENCE).json(what).bearer_auth(token.expose());
        self.read(request, &url).await
    }

    pub async fn read<T: DeserializeOwned>(&self, request: reqwest::RequestBuilder, url: &str) -> Result<T, Refused> {
        let answer = request.send().await.map_err(|e| network_error(url, &e))?;
        let body = self.accepted(answer, url).await?.bytes().await.map_err(|e| network_error(url, &e))?;
        serde_json::from_slice(&body)
            .map_err(|e| CoreError::Parse { what: url.to_string(), message: e.to_string() }.into())
    }
}
