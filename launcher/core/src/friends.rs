//! Friends and chat: the connection to the friends server, and what the interface and the running game show of it.
//!
//! Nothing here happens before the player turns it on. The account that plays is the one that has the friends.
//! How the two sides talk is in [`potent_shared::friends`].

use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

use base64::Engine;
use base64::prelude::BASE64_STANDARD;
use potent_shared::friends::{Action, CHAT_PART, Done, Event, HEARTBEAT, Message, Person, Relation, STILL_HERE};
use potent_shared::settings::Settings;
use serde::{Deserialize, Serialize};
use tokio::sync::watch;

use crate::auth::accounts::{Accounts, Playing};
use crate::auth::session::{Secret, Session};
use crate::auth::token_store::TokenStore;
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::game::{Activity, GameStatus};
use crate::http::{Http, Request, Transport, network_error};
use crate::own_server::{OwnServer, Refused, plain};

/// Before the next try, after each one that failed. In seconds.
const WAITS: [u64; 6] = [1, 3, 10, 30, 60, 120];
/// A connection that has lasted this long was a good one.
const GOOD: Duration = Duration::from_secs(60);
/// After it, trying again soon wouldn't help: the account has to be changed first.
const LONG_WAIT: Duration = Duration::from_secs(15 * 60);
/// No line of the server is longer.
const LONGEST_LINE: usize = 1024 * 1024;

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum State {
    /// This launcher was built without a server.
    #[default]
    Unavailable,
    /// The player hasn't turned it on.
    Off,
    /// Nobody is signed in.
    NoAccount,
    Connecting,
    Online,
    /// There is no connection right now. The launcher keeps trying.
    Offline,
}

/// Everything there is to show, except the chats.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct FriendsView {
    pub state: State,
    /// Why there is no connection.
    pub reason: Option<String>,
    /// Id of the account whose friends these are.
    pub me: Option<String>,
    /// The player looks offline to everybody.
    pub hidden: bool,
    pub people: Vec<Person>,
    /// Goes up with every change.
    pub version: u64,
}

/// The newest part of a chat, the oldest message first.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct Chat {
    pub messages: Vec<Message>,
    /// There is nothing older.
    pub whole: bool,
}

/// Why there is no connection, and whether trying again may help.
struct Lost {
    reason: CoreError,
    hopeless: bool,
}

impl From<CoreError> for Lost {
    fn from(reason: CoreError) -> Self {
        let hopeless = matches!(reason, CoreError::Account(_));
        Self { reason, hopeless }
    }
}

#[derive(Debug)]
pub struct Friends {
    server: OwnServer,
    /// Minecraft's session server, for everybody's public profile.
    sessions: String,
    /// Where Minecraft says what a player may do.
    services: String,
    client: reqwest::Client,
    /// For the line that stays open.
    line: reqwest::Client,
    accounts: Arc<Accounts>,
    keyring: Arc<dyn TokenStore>,
    view: watch::Sender<FriendsView>,
    chats: Mutex<HashMap<String, Chat>>,
    /// The account that is connected, and its token.
    token: Mutex<Option<(String, Secret)>>,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The keyring has one entry for the account itself, and this one.
fn entry(account: &str) -> String {
    format!("friends-{account}")
}

/// The same, if it can be the id of a player: then it is safe in an address or the name of a file.
fn player_id(id: &str) -> Result<&str> {
    let right = id.len() == 32 && id.bytes().all(|byte| byte.is_ascii_hexdigit());
    right.then_some(id).ok_or_else(|| CoreError::Invalid("That isn't a player.".to_string()))
}

fn new_key() -> Result<String> {
    let mut random = [0u8; 16];
    getrandom::fill(&mut random).map_err(|e| CoreError::Invalid(format!("The system gives no random numbers: {e}")))?;
    Ok(random.iter().map(|byte| format!("{byte:02x}")).collect())
}

impl Friends {
    pub fn new(
        endpoints: &Endpoints,
        transport: Transport,
        accounts: Arc<Accounts>,
        keyring: Arc<dyn TokenStore>,
    ) -> Result<Self> {
        Ok(Self {
            server: OwnServer::new(endpoints, transport)?,
            sessions: endpoints.minecraft_sessions.clone(),
            services: endpoints.minecraft_services.clone(),
            client: transport.account_client()?,
            line: transport.line_client(Duration::from_secs(HEARTBEAT * 5 / 2))?,
            accounts,
            keyring,
            view: watch::Sender::default(),
            chats: Mutex::default(),
            token: Mutex::default(),
        })
    }

    pub fn view(&self) -> FriendsView {
        self.view.borrow().clone()
    }

    pub fn watch(&self) -> watch::Receiver<FriendsView> {
        self.view.subscribe()
    }

    fn change(&self, edit: impl FnOnce(&mut FriendsView)) {
        self.view.send_if_modified(|view| {
            let mut next = view.clone();
            edit(&mut next);
            if next == *view {
                return false;
            }
            next.version += 1;
            *view = next;
            true
        });
    }

    /// Without a connection and without anybody.
    fn clear(&self, state: State, me: Option<&str>) {
        lock(&self.chats).clear();
        *lock(&self.token) = None;
        self.change(|view| {
            *view = FriendsView { state, me: me.map(str::to_string), version: view.version, ..FriendsView::default() };
        });
    }

    /// Stay connected for as long as the launcher runs, as the account that plays.
    pub async fn run(self: Arc<Self>, mut settings: watch::Receiver<Settings>, game: watch::Receiver<GameStatus>) {
        let mut playing = self.accounts.watch();
        if !self.server.exists() {
            return;
        }
        loop {
            let on = settings.borrow_and_update().launcher.friends;
            let account = playing.borrow_and_update().clone();
            let stay = async {
                match &account {
                    _ if !on => self.clear(State::Off, None),
                    Some(Playing { id, .. }) => {
                        self.clear(State::Connecting, Some(id));
                        self.stay(id, game.clone()).await;
                    }
                    None => self.clear(State::NoAccount, None),
                }
                std::future::pending::<()>().await;
            };
            let gone = tokio::select! {
                () = stay => false,
                changed = settings.wait_for(|settings| settings.launcher.friends != on) => changed.is_err(),
                changed = playing.wait_for(|now| *now != account) => changed.is_err(),
            };
            if gone {
                return;
            }
        }
    }

    async fn stay(&self, account: &str, game: watch::Receiver<GameStatus>) {
        let mut failures = 0;
        loop {
            let start = Instant::now();
            let Err(Lost { reason, hopeless }) = self.connect(account, game.clone()).await else { continue };
            if start.elapsed() > GOOD {
                failures = 0;
            }
            tracing::info!("no connection to the friends server: {reason}");
            self.change(|view| {
                view.state = State::Offline;
                view.reason = Some(reason.to_string());
            });
            let wait = if hopeless { LONG_WAIT } else { Duration::from_secs(WAITS[failures.min(WAITS.len() - 1)]) };
            failures += 1;
            // After a problem of the server, not everybody comes back at the same moment.
            let mut random = [0u8; 1];
            let _ = getrandom::fill(&mut random);
            tokio::time::sleep(wait.mul_f64(1.0 + f64::from(random[0]) / 512.0)).await;
        }
    }

    /// Connect and listen until the connection ends.
    async fn connect(&self, account: &str, mut game: watch::Receiver<GameStatus>) -> Result<(), Lost> {
        let mut saved = true;
        let token = match self.saved_token(account).await {
            Some(token) => token,
            None => {
                saved = false;
                self.sign_in(account).await?
            }
        };
        *lock(&self.token) = Some((account.to_string(), token.clone()));
        let answer = match self.open(&token).await {
            Err(Refused::Token) if saved => {
                let token = self.sign_in(account).await?;
                *lock(&self.token) = Some((account.to_string(), token.clone()));
                self.open(&token).await
            }
            answer => answer,
        };
        let mut answer = answer.map_err(|refused| match refused {
            Refused::Token => CoreError::Invalid("The friends server doesn't accept the sign-in.".into()),
            Refused::Other(e) => e,
        })?;
        // From before the connection was lost.
        lock(&self.chats).clear();

        let mut line = Vec::new();
        let mut tell = Box::pin(async { Ok(Done::default()) })
            as std::pin::Pin<Box<dyn Future<Output = Result<Done>> + Send + '_>>;
        let mut told = true;
        let mut before = None;
        let mut clock = tokio::time::interval(Duration::from_secs(STILL_HERE));
        let ended = |e: Option<reqwest::Error>| match e {
            Some(e) => network_error(self.server.address(), &e),
            None => CoreError::Invalid("The friends server has closed the connection.".into()),
        };
        loop {
            let still_here = tokio::select! {
                part = answer.chunk() => {
                    let part = part.map_err(|e| ended(Some(e)))?.ok_or_else(|| ended(None))?;
                    for &byte in &part[..] {
                        if byte != b'\n' {
                            line.push(byte);
                        } else if !line.is_empty() {
                            self.hear(&line);
                            line.clear();
                        }
                    }
                    if line.len() > LONGEST_LINE {
                        return Err(CoreError::Invalid("The friends server sends nonsense.".into()).into());
                    }
                    continue;
                }
                _ = clock.tick() => true,
                changed = game.changed() => {
                    if changed.is_err() {
                        std::future::pending::<()>().await;
                    }
                    false
                }
                result = &mut tell, if !told => {
                    told = true;
                    if let Err(e) = result {
                        tracing::debug!("the friends server doesn't know what the player does: {e}");
                    }
                    continue;
                }
            };
            let playing = match &game.borrow_and_update().activity {
                Activity::Running { version, .. } => Some(version.clone()),
                _ => None,
            };
            // Downloads change the game's status all the time.
            if still_here || playing != before {
                before.clone_from(&playing);
                tell = Box::pin(async { self.ask(&Action::Here { playing }).await });
                told = false;
            }
        }
    }

    fn hear(&self, line: &[u8]) {
        // A newer server may say things that this launcher doesn't know.
        let Ok(event) = serde_json::from_slice::<Event>(line) else { return };
        match event {
            Event::People { people, hidden } => {
                // The chat with somebody who isn't a friend any more is gone.
                let is_friend = |id: &String| people.iter().any(|p| p.id == *id && p.relation == Relation::Friend);
                lock(&self.chats).retain(|id, _| is_friend(id));
                self.change(|view| {
                    view.state = State::Online;
                    view.reason = None;
                    view.people = people;
                    view.hidden = hidden;
                });
            }
            Event::Presence { id, presence } => self.change_person(&id, |person| person.presence = presence),
            Event::Message { message } => self.got(message),
            Event::Read { with } => self.change_person(&with, |person| person.unread = 0),
        }
    }

    fn change_person(&self, id: &str, edit: impl FnOnce(&mut Person)) {
        self.change(|view| {
            if let Some(person) = view.people.iter_mut().find(|person| person.id == id) {
                edit(person);
            }
        });
    }

    /// A message has arrived, or was sent. Both ways lead here for a message of the player's own.
    fn got(&self, message: Message) {
        let me = self.view.borrow().me.clone().unwrap_or_default();
        let mine = message.from == me;
        let other = if mine { message.to.clone() } else { message.from.clone() };
        if let Some(chat) = lock(&self.chats).get_mut(&other)
            && chat.messages.last().is_none_or(|last| last.id < message.id)
        {
            chat.messages.push(message.clone());
        }
        self.change_person(&other, |person| {
            if person.last.as_ref().is_none_or(|last| last.id < message.id) {
                person.last = Some(message);
                person.unread += u32::from(!mine);
            }
        });
    }

    async fn saved_token(&self, account: &str) -> Option<Secret> {
        if let Some((of, token)) = &*lock(&self.token)
            && of == account
        {
            return Some(token.clone());
        }
        let (keyring, entry) = (Arc::clone(&self.keyring), entry(account));
        tokio::task::spawn_blocking(move || keyring.load(&entry)).await.ok()?.ok()?
    }

    /// Show the server who the player is. Mojang confirms it, and the session goes to nobody else.
    async fn sign_in(&self, account: &str) -> Result<Secret> {
        let session = self.accounts.session_for(account).await?;
        self.may_chat(&session).await?;
        let token = self.server.sign_in(&session, "/v1/sign-in").await?;
        let (keyring, entry, copy) = (Arc::clone(&self.keyring), entry(account), token.clone());
        if let Ok(Err(reason)) = tokio::task::spawn_blocking(move || keyring.save(&entry, &copy)).await {
            tracing::warn!("the keyring did not accept the sign-in to the friends server: {reason}");
        }
        tracing::info!("signed in to the friends server");
        Ok(token)
    }

    /// Parents can switch off chat for a child's account. That is also true here.
    async fn may_chat(&self, session: &Session) -> Result<()> {
        let url = format!("{}/player/attributes", self.services);
        let asked = self.client.get(&url).bearer_auth(session.access_token().expose()).send();
        let answer = asked.await.map_err(|e| network_error(&url, &e))?;
        if !answer.status().is_success() {
            return Err(CoreError::Http { status: answer.status().as_u16(), url });
        }
        let body = answer.bytes().await.map_err(|e| network_error(&url, &e))?;
        let attributes: serde_json::Value = serde_json::from_slice(&body)
            .map_err(|e| CoreError::Parse { what: url.clone(), message: e.to_string() })?;
        match attributes.pointer("/privileges/onlineChat/enabled").and_then(serde_json::Value::as_bool) {
            Some(true) => Ok(()),
            Some(false) => Err(CoreError::Invalid(
                "Chat is turned off for this Microsoft account. Whoever manages it can change that in its Xbox privacy settings.".to_string(),
            )),
            None => Err(CoreError::Parse { what: url, message: "it doesn't say who may chat".to_string() }),
        }
    }

    async fn open(&self, token: &Secret) -> Result<reqwest::Response, Refused> {
        let url = format!("{}/v1/live", self.server.address());
        let sent = self.line.get(&url).bearer_auth(token.expose()).send();
        let answer = sent.await.map_err(|e| network_error(&url, &e))?;
        self.server.accepted(answer, &url).await
    }

    fn token(&self) -> Result<Secret> {
        let token = lock(&self.token).as_ref().map(|(_, token)| token.clone());
        token.ok_or_else(|| CoreError::Invalid("You aren't connected to the friends server.".to_string()))
    }

    async fn ask(&self, action: &Action) -> Result<Done> {
        self.server.post("/v1/do", action, Some(&self.token()?)).await.map_err(plain)
    }

    /// Do something, such as asking somebody to be a friend.
    pub async fn act(&self, action: Action) -> Result<()> {
        if let Some(message) = self.ask(&action).await?.message {
            self.got(message);
        }
        if let Action::Read { with } = &action {
            self.change_person(with, |person| person.unread = 0);
        }
        Ok(())
    }

    pub async fn send(&self, to: String, text: String) -> Result<()> {
        let action = Action::Send { to, text, key: new_key()? };
        match self.act(action.clone()).await {
            // It may have arrived anyway. The key makes sure that it doesn't twice.
            Err(CoreError::Network { .. }) => self.act(action).await,
            result => result,
        }
    }

    /// A chat, as far as it is loaded. With `more`, an older part as well.
    pub async fn chat(&self, with: &str, more: bool) -> Result<Chat> {
        let known = lock(&self.chats).get(with).cloned();
        let before = match &known {
            Some(chat) if !more || chat.whole => return Ok(chat.clone()),
            Some(chat) => chat.messages.first().map(|message| message.id),
            None => None,
        };
        let before = before.map(|id| format!("&before={id}")).unwrap_or_default();
        let url = format!("{}/v1/chat?with={}{before}", self.server.address(), player_id(with)?);
        let request = self.client.get(&url).bearer_auth(self.token()?.expose());
        let part: Vec<Message> = self.server.read(request, &url).await.map_err(plain)?;
        let mut chats = lock(&self.chats);
        let chat = chats.entry(with.to_string()).or_default();
        // Something may have arrived in the meantime.
        let first = chat.messages.first().map_or(i64::MAX, |message| message.id);
        chat.whole = part.len() < CHAT_PART;
        chat.messages.splice(0..0, part.into_iter().filter(|message| message.id < first));
        Ok(chat.clone())
    }

    /// Delete everything the server knows about the player.
    pub async fn delete_all(&self) -> Result<()> {
        self.ask(&Action::DeleteAll).await?;
        if let Some((account, _)) = lock(&self.token).take() {
            let _ = self.keyring.delete(&entry(&account));
        }
        Ok(())
    }

    /// The account leaves this launcher.
    pub async fn forget(&self, account: &str) {
        if let Some(token) = self.saved_token(account).await
            && self.server.exists()
        {
            // If it doesn't work, nobody has the token any more either.
            let _: Result<Done, _> = self.server.post("/v1/do", &Action::SignOut, Some(&token)).await;
        }
        let (keyring, entry) = (Arc::clone(&self.keyring), entry(account));
        let _ = tokio::task::spawn_blocking(move || keyring.delete(&entry)).await;
        let mut token = lock(&self.token);
        if token.as_ref().is_some_and(|(of, _)| of == account) {
            *token = None;
        }
    }

    /// The address of somebody's skin, or `None` if they have none of their own.
    pub async fn skin(&self, http: &Http, id: &str) -> Result<Option<String>> {
        #[derive(Clone, Deserialize)]
        struct Profile {
            properties: Vec<Property>,
        }
        #[derive(Clone, Deserialize)]
        struct Property {
            name: String,
            value: String,
        }
        let id = player_id(id)?;
        let profile = Request {
            url: &format!("{}/profile/{id}", self.sessions),
            cache_name: &format!("profiles/{id}.json"),
            max_age: Duration::from_secs(24 * 3600),
            sha1: None,
            refresh: false,
        };
        let profile = http.get_json::<Profile>(profile).await?.data;
        let textures = profile.properties.iter().find(|property| property.name == "textures");
        let url = textures
            .and_then(|property| BASE64_STANDARD.decode(&property.value).ok())
            .and_then(|json| serde_json::from_slice::<serde_json::Value>(&json).ok())
            .and_then(|value| value["textures"]["SKIN"]["url"].as_str().map(str::to_string));
        Ok(url)
    }
}
