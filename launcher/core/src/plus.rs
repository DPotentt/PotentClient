//! Potent+: whether the player has it, what it gives them, and their own pictures.
//!
//! Who has Potent+ is a public list, so nobody has to sign in to anything for the launcher to know. Only the page where it is
//! bought and changed needs a sign-in to our server, and that happens when the player presses a button there.

use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use base64::Engine;
use base64::prelude::BASE64_STANDARD;
use potent_shared::paths::DataDir;
use potent_shared::plus::{COLOURS, Colour, Member, Offer, Perk, PlusAction, PlusDone, Status};
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use tokio::sync::{Notify, watch};

use crate::auth::accounts::Accounts;
use crate::auth::session::Secret;
use crate::auth::token_store::TokenStore;
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::http::{Http, Request, Transport};
use crate::own_server::{OwnServer, Refused};

const LOOK_AGAIN: Duration = Duration::from_secs(10 * 60);
/// After it didn't work.
const TRY_AGAIN: Duration = Duration::from_secs(60);
const BIGGEST_PICTURE: usize = 32 * 1024 * 1024;
/// Pixels on a side.
const LARGEST_SIDE: u32 = 4096;
/// Raised, here and in the mod (`link/Bottles.java`), when an older reader would misunderstand the file.
const FORMAT: u32 = 1;

/// Which background a picture is for.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Place {
    /// Behind the game's menus.
    Title,
    Launcher,
}

impl Place {
    fn perk(self) -> Perk {
        match self {
            Self::Title => Perk::Title,
            Self::Launcher => Perk::Launcher,
        }
    }

    /// The game only reads PNG. The interface makes both kinds.
    fn file(self) -> &'static str {
        match self {
            Self::Title => "title.png",
            Self::Launcher => "launcher.jpg",
        }
    }

    fn kind(self) -> &'static str {
        match self {
            Self::Title => "image/png",
            Self::Launcher => "image/jpeg",
        }
    }
}

/// What the running game wants to do about the player's account on Discord.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(tag = "do", rename_all = "snake_case")]
pub enum DiscordWish {
    Look,
    Connect,
    Disconnect,
}

/// The answer to a [`DiscordWish`].
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct DiscordLink {
    pub connected: bool,
    /// The page where Discord asks the player. Only as an answer to [`DiscordWish::Connect`].
    pub open: Option<String>,
}

/// Everything there is to show.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct PlusView {
    /// This launcher was built with a server.
    pub available: bool,
    /// `None` until the server has answered once.
    pub offer: Option<Offer>,
    pub colours: &'static [Colour],
    /// Id of the account that all of this is about.
    pub me: Option<String>,
    /// The account has Potent+.
    pub member: bool,
    /// The colour of the bottle next to the player's name. `None` if theirs is empty.
    pub colour: Option<String>,
    /// More about it, once the player has signed in for Potent+.
    pub status: Option<Status>,
    /// What the player may use, bought or not.
    pub perks: Vec<Perk>,
    /// When the player's own pictures were last changed. Unix seconds, or `None` if there is none.
    pub title: Option<u64>,
    pub launcher: Option<u64>,
    /// Goes up with every change.
    pub version: u64,
}

/// What the server says to everybody.
#[derive(Debug, Default)]
struct Known {
    offer: Option<Offer>,
    members: Vec<Member>,
    /// What it said about one account.
    status: Option<(String, Status)>,
}

/// `plus.json`: the mod shows the bottles from it.
#[derive(Serialize)]
struct PlusFile<'a> {
    format: u32,
    /// Everybody's bottle is full.
    everybody: bool,
    /// Colours by the id of the player.
    members: BTreeMap<&'a str, &'a str>,
}

#[derive(Debug)]
pub struct Plus {
    server: OwnServer,
    client: reqwest::Client,
    http: Http,
    data: DataDir,
    accounts: Arc<Accounts>,
    keyring: Arc<dyn TokenStore>,
    known: Mutex<Known>,
    view: watch::Sender<PlusView>,
    /// Ask the server again now.
    again: Notify,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

fn entry(account: &str) -> String {
    format!("plus-{account}")
}

fn changed_at(file: &Path) -> Option<u64> {
    fsutil::modified_unix(&std::fs::metadata(file).ok()?)
}

/// Whether it is a picture that the launcher or the game can show, by what it begins with.
fn check_picture(place: Place, bytes: &[u8]) -> Result<()> {
    let wrong = |why: &str| Err(CoreError::Invalid(format!("That picture can't be used: {why}.")));
    if bytes.len() > BIGGEST_PICTURE {
        return wrong("it is too big");
    }
    match place {
        Place::Launcher if bytes.starts_with(&[0xff, 0xd8, 0xff]) => Ok(()),
        Place::Title if bytes.starts_with(b"\x89PNG\r\n\x1a\n") && bytes.len() > 24 => {
            let side = |at: usize| u32::from_be_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]]);
            if [side(16), side(20)].iter().all(|side| (1..=LARGEST_SIDE).contains(side)) {
                Ok(())
            } else {
                wrong("it has too many pixels")
            }
        }
        _ => wrong("it isn't a picture"),
    }
}

impl Plus {
    pub fn new(
        endpoints: &Endpoints,
        transport: Transport,
        http: Http,
        data: DataDir,
        accounts: Arc<Accounts>,
        keyring: Arc<dyn TokenStore>,
    ) -> Result<Self> {
        let server = OwnServer::new(endpoints, transport)?;
        let view = PlusView {
            available: server.exists(),
            offer: None,
            colours: &COLOURS,
            me: None,
            member: false,
            colour: None,
            status: None,
            perks: Vec::new(),
            title: None,
            launcher: None,
            version: 0,
        };
        Ok(Self {
            server,
            client: transport.account_client()?,
            http,
            data,
            accounts,
            keyring,
            known: Mutex::default(),
            view: watch::Sender::new(view),
            again: Notify::new(),
        })
    }

    pub fn view(&self) -> PlusView {
        self.view.borrow().clone()
    }

    pub fn watch(&self) -> watch::Receiver<PlusView> {
        self.view.subscribe()
    }

    fn picture_file(&self, place: Place) -> PathBuf {
        self.data.pictures_dir().join(place.file())
    }

    /// Put together what there is to show, and tell the mod.
    fn update(&self) {
        let me = self.accounts.active();
        let known = lock(&self.known);
        let status = known.status.as_ref().filter(|(of, _)| Some(of) == me.as_ref()).map(|(_, status)| status.clone());
        let listed = known.members.iter().find(|member| Some(&member.id) == me.as_ref());
        // What was said about the player alone is newer than the list for everybody.
        let member = status.as_ref().map_or(listed.is_some(), |status| status.active);
        let free = known.offer.as_ref().map(|offer| offer.free.clone()).unwrap_or_default();
        let perks: Vec<Perk> = Perk::ALL.into_iter().filter(|perk| member || free.contains(perk)).collect();
        let everybody = free.contains(&Perk::Bottle);
        let colour = match (&status, listed) {
            (Some(status), _) if member => Some(status.colour.clone()),
            (None, Some(listed)) => Some(listed.colour.clone()),
            _ => everybody.then(|| COLOURS[0].id.to_string()),
        };

        let mut members: BTreeMap<&str, &str> =
            known.members.iter().map(|member| (member.id.as_str(), member.colour.as_str())).collect();
        if let Some(me) = me.as_deref() {
            match (member, colour.as_deref()) {
                (true, Some(colour)) => members.insert(me, colour),
                _ => members.remove(me),
            };
        }
        self.tell_the_mod(&PlusFile { format: FORMAT, everybody, members }, perks.contains(&Perk::Title));

        let next = PlusView {
            available: self.server.exists(),
            offer: known.offer.clone(),
            colours: &COLOURS,
            me,
            member,
            colour,
            status,
            perks,
            title: changed_at(&self.picture_file(Place::Title)),
            launcher: changed_at(&self.picture_file(Place::Launcher)),
            version: 0,
        };
        self.view.send_if_modified(|view| {
            let next = PlusView { version: view.version, ..next };
            if next == *view {
                return false;
            }
            *view = PlusView { version: view.version + 1, ..next };
            true
        });
    }

    /// Nothing in the game depends on it, so a problem is only for the log.
    fn tell_the_mod(&self, file: &PlusFile<'_>, own_title: bool) {
        let write = |path: &Path, bytes: &[u8]| {
            if !std::fs::read(path).is_ok_and(|there| there == bytes)
                && let Err(e) = fsutil::write_atomic(path, bytes)
            {
                tracing::warn!("{} can't be written: {e}", path.display());
            }
        };
        let folder = self.data.client_dir();
        if self.server.exists() {
            write(&folder.join("plus.json"), &serde_json::to_vec(file).unwrap_or_default());
        }
        let picture = folder.join("title-screen.png");
        match std::fs::read(self.picture_file(Place::Title)) {
            Ok(bytes) if own_title => write(&picture, &bytes),
            _ => {
                let _ = std::fs::remove_file(picture);
            }
        }
    }

    async fn update_soon(self: &Arc<Self>) {
        let plus = Arc::clone(self);
        // It reads and writes files.
        let _ = tokio::task::spawn_blocking(move || plus.update()).await;
    }

    async fn public<T: DeserializeOwned>(&self, what: &str) -> Option<T> {
        let request = Request {
            url: &format!("{}/v1/{what}", self.server.address()),
            cache_name: &format!("{what}.json"),
            max_age: Duration::ZERO,
            sha1: None,
            refresh: true,
        };
        self.http.get_json(request).await.map(|fetched| fetched.data).ok()
    }

    /// Follow what the server says, for as long as the launcher runs.
    pub async fn run(self: Arc<Self>) {
        let mut playing = self.accounts.watch();
        if !self.server.exists() {
            return;
        }
        loop {
            playing.borrow_and_update();
            self.update_soon().await;
            let (offer, members) = tokio::join!(self.public("plus/offer"), self.public("plus/members"));
            let worked = offer.is_some();
            {
                let mut known = lock(&self.known);
                known.offer = offer.or(known.offer.take());
                if let Some(members) = members {
                    known.members = members;
                }
            }
            // Whether Discord is connected is only known to whoever has signed in for Potent+ before. Nobody is signed in for it.
            let _ = self.check(false).await;
            self.update_soon().await;
            tokio::select! {
                () = tokio::time::sleep(if worked { LOOK_AGAIN } else { TRY_AGAIN }) => {}
                () = self.again.notified() => {}
                changed = playing.changed() => if changed.is_err() { return },
            }
        }
    }

    async fn saved_token(&self, account: &str) -> Option<Secret> {
        let (keyring, entry) = (Arc::clone(&self.keyring), entry(account));
        tokio::task::spawn_blocking(move || keyring.load(&entry)).await.ok()?.ok()?
    }

    async fn sign_in(&self, account: &str) -> Result<Secret> {
        let session = self.accounts.session_for(account).await?;
        let token = self.server.sign_in(&session, "/v1/plus/sign-in").await?;
        let (keyring, entry, copy) = (Arc::clone(&self.keyring), entry(account), token.clone());
        if let Ok(Err(reason)) = tokio::task::spawn_blocking(move || keyring.save(&entry, &copy)).await {
            tracing::warn!("the keyring did not accept the sign-in for Potent+: {reason}");
        }
        Ok(token)
    }

    async fn learned(self: &Arc<Self>, account: &str, status: Status) {
        let before = lock(&self.known).status.replace((account.to_string(), status.clone()));
        self.update_soon().await;
        if before.is_some_and(|(_, before)| before.active != status.active) {
            self.again.notify_one();
        }
    }

    fn account(&self) -> Result<String> {
        if !self.server.exists() {
            return Err(CoreError::Invalid("Potent+ isn't online yet.".into()));
        }
        self.accounts.active().ok_or_else(|| CoreError::Invalid("Sign in with your Minecraft account first.".into()))
    }

    /// Ask how things are for the player. If they have never signed in for Potent+ here, that is done only if they want it.
    pub async fn check(self: &Arc<Self>, sign_in: bool) -> Result<()> {
        let account = self.account()?;
        let token = match self.saved_token(&account).await {
            Some(token) => token,
            None if sign_in => self.sign_in(&account).await?,
            None => return Ok(()),
        };
        let url = format!("{}/v1/plus/me", self.server.address());
        match self.server.read(self.client.get(&url).bearer_auth(token.expose()), &url).await {
            Ok(status) => {
                self.learned(&account, status).await;
                Ok(())
            }
            // The next thing that the player does signs them in again.
            Err(Refused::Token) => {
                let _ = self.keyring.delete(&entry(&account));
                Ok(())
            }
            Err(Refused::Other(e)) => Err(e),
        }
    }

    /// Read something that is only for the player. Nothing if they have never signed in for Potent+ here.
    pub(crate) async fn look<T: DeserializeOwned>(&self, path: &str) -> Result<Option<T>> {
        let account = self.account()?;
        let Some(token) = self.saved_token(&account).await else { return Ok(None) };
        let url = format!("{}{path}", self.server.address());
        match self.server.read(self.client.get(&url).bearer_auth(token.expose()), &url).await {
            Ok(found) => Ok(Some(found)),
            Err(Refused::Token) => Ok(None),
            Err(Refused::Other(e)) => Err(e),
        }
    }

    /// Ask for something that takes long, and sign in for it if that is needed.
    pub(crate) async fn ask<T: DeserializeOwned>(&self, path: &str, what: &impl Serialize) -> Result<T> {
        let account = self.account()?;
        let mut answer = match &self.saved_token(&account).await {
            Some(token) => self.server.post_patiently(path, what, token).await,
            None => Err(Refused::Token),
        };
        if matches!(answer, Err(Refused::Token)) {
            let token = self.sign_in(&account).await?;
            answer = self.server.post_patiently(path, what, &token).await;
        }
        answer.map_err(|refused| match refused {
            Refused::Token => CoreError::Invalid("The server doesn't accept the sign-in. Try again later.".into()),
            Refused::Other(e) => e,
        })
    }

    /// Do something, and sign in for it if that is needed.
    pub async fn act(self: &Arc<Self>, action: PlusAction) -> Result<PlusDone> {
        let account = self.account()?;
        let saved = self.saved_token(&account).await;
        let mut done = match &saved {
            Some(token) => self.server.post::<PlusDone>("/v1/plus/do", &action, Some(token)).await,
            None => Err(Refused::Token),
        };
        if matches!(done, Err(Refused::Token)) {
            let token = self.sign_in(&account).await?;
            done = self.server.post("/v1/plus/do", &action, Some(&token)).await;
        }
        let done = done.map_err(|refused| match refused {
            Refused::Token => CoreError::Invalid("The server doesn't accept the sign-in. Try again later.".into()),
            Refused::Other(e) => e,
        })?;
        self.learned(&account, done.status.clone()).await;
        self.again.notify_one();
        Ok(done)
    }

    /// The player's account on Discord. Everybody can connect one, with or without Potent+.
    pub async fn discord(self: &Arc<Self>, wish: DiscordWish) -> Result<DiscordLink> {
        let open = match wish {
            DiscordWish::Look => {
                self.check(false).await?;
                None
            }
            DiscordWish::Connect => self.act(PlusAction::LinkDiscord).await?.open,
            DiscordWish::Disconnect => self.act(PlusAction::UnlinkDiscord).await?.open,
        };
        let connected = self.view.borrow().status.as_ref().is_some_and(|status| status.discord);
        Ok(DiscordLink { connected, open })
    }

    /// The account leaves this launcher.
    pub async fn forget(&self, account: &str) {
        if let Some(token) = self.saved_token(account).await
            && self.server.exists()
        {
            let _: Result<PlusDone, _> = self.server.post("/v1/plus/do", &PlusAction::SignOut, Some(&token)).await;
        }
        let (keyring, entry) = (Arc::clone(&self.keyring), entry(account));
        let _ = tokio::task::spawn_blocking(move || keyring.delete(&entry)).await;
    }

    /// Use a picture of the player's own, or none with `None`.
    pub async fn set_picture(self: &Arc<Self>, place: Place, picture: Option<String>) -> Result<()> {
        let file = self.picture_file(place);
        if let Some(picture) = picture {
            if !self.view.borrow().perks.contains(&place.perk()) {
                return Err(CoreError::Invalid("Own backgrounds come with Potent+.".into()));
            }
            let bytes = BASE64_STANDARD
                .decode(picture)
                .map_err(|_| CoreError::Invalid("That picture can't be used: it is damaged.".into()))?;
            check_picture(place, &bytes)?;
            let write = move || fsutil::write_atomic(&file, &bytes).map_err(|e| CoreError::io(&file, e));
            tokio::task::spawn_blocking(write).await.map_err(|e| CoreError::Invalid(e.to_string()))??;
        } else if let Err(e) = tokio::fs::remove_file(&file).await
            && e.kind() != std::io::ErrorKind::NotFound
        {
            return Err(CoreError::io(&file, e));
        }
        self.update_soon().await;
        Ok(())
    }

    /// The player's own picture as a `data:` address.
    pub async fn picture(&self, place: Place) -> Option<String> {
        let bytes = tokio::fs::read(self.picture_file(place)).await.ok()?;
        Some(format!("data:{};base64,{}", place.kind(), BASE64_STANDARD.encode(bytes)))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_pictures_are_pictures() {
        let png = |side: u32| {
            let mut bytes = b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR".to_vec();
            bytes.extend([side.to_be_bytes(), side.to_be_bytes()].concat());
            bytes.push(8);
            bytes
        };
        assert!(check_picture(Place::Title, &png(1920)).is_ok());
        assert!(check_picture(Place::Title, &png(100_000)).is_err());
        assert!(check_picture(Place::Title, b"\x89PNG\r\n\x1a\n").is_err());
        assert!(check_picture(Place::Launcher, &[0xff, 0xd8, 0xff, 0xe0]).is_ok());
        assert!(check_picture(Place::Launcher, b"<svg>").is_err());
    }
}
