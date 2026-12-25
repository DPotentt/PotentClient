//! What the running game can ask about the accounts: which ones are signed in, a session for another one of
//! them, and a sign-in for a new one. That is how the main menu of the client mod switches accounts.
//!
//! The mod connects to a port of this computer, sends one line of JSON and gets one back. The port, and a
//! password that is new for every start of the launcher, are in `launch.json`, which only the user can read.
//! A session only ever goes through this connection, never into a file or a log. The tests of both sides use
//! the same samples, in `client/src/test/resources/accounts`.

use std::net::Ipv4Addr;
use std::sync::Arc;
use std::time::Duration;

use potent_shared::friends::Action;
use serde::{Deserialize, Serialize};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::broadcast::error::RecvError;
use tokio::sync::{OnceCell, broadcast};
use tokio_util::sync::CancellationToken;

use crate::auth::accounts::{Account, Accounts};
use crate::auth::session::{Secret, Session};
use crate::error::{CoreError, Result};
use crate::friends::{Chat, Friends, FriendsView};
use crate::plus::{DiscordLink, DiscordWish, Plus};

/// A question is well below this.
const MAX_REQUEST: usize = 4 * 1024;
const REQUEST_TIMEOUT: Duration = Duration::from_secs(5);
/// How long a question about friends stays open if nothing happens.
const WAITING: Duration = Duration::from_secs(25);

/// What the running game did, or wants done, with the accounts.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum AccountEvent {
    /// Another account is the active one now, or one has to sign in again.
    Changed,
    /// The player wants to sign in to one more account.
    SignInWanted,
}

/// Every [`AccountEvent`] from now on.
#[derive(Debug)]
pub struct AccountEvents(broadcast::Receiver<AccountEvent>);

impl AccountEvents {
    /// Wait for the next one. `None` once the launcher closes.
    pub async fn next(&mut self) -> Option<AccountEvent> {
        match self.0.recv().await {
            Ok(event) => Some(event),
            // Whatever was missed, the list may be another one now.
            Err(RecvError::Lagged(_)) => Some(AccountEvent::Changed),
            Err(RecvError::Closed) => None,
        }
    }
}

/// How the mod reaches the launcher.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Address {
    pub port: u16,
    pub password: Secret,
}

#[derive(Debug)]
pub struct AccountLine {
    desk: Arc<Desk>,
    /// Opened for the first game. `None` if that failed; everything else works without it.
    port: OnceCell<Option<u16>>,
    closed: CancellationToken,
}

#[derive(Debug)]
struct Desk {
    accounts: Arc<Accounts>,
    friends: Arc<Friends>,
    plus: Arc<Plus>,
    password: Secret,
    events: broadcast::Sender<AccountEvent>,
}

#[derive(Deserialize)]
struct Request {
    password: String,
    #[serde(flatten)]
    ask: Ask,
}

#[derive(Deserialize)]
#[serde(tag = "ask", rename_all = "snake_case")]
enum Ask {
    Accounts,
    Switch {
        account: String,
    },
    SignIn,
    /// The friends, once they aren't as in the version that the game has. Until then the game waits, but not forever.
    Friends {
        seen: u64,
    },
    Chat {
        with: String,
        more: bool,
    },
    Send {
        to: String,
        text: String,
    },
    /// Something else about friends.
    Friend(Action),
    /// The player's account on Discord.
    Discord(DiscordWish),
}

#[derive(Serialize)]
#[serde(rename_all = "snake_case")]
enum Reply {
    Accounts(Vec<Player>),
    Session {
        id: String,
        name: String,
        access_token: String,
        xuid: Option<String>,
    },
    SignIn {},
    Friends(FriendsView),
    Chat(Chat),
    Discord(DiscordLink),
    Done {},
    /// Why it didn't work, for the player.
    Problem(String),
}

#[derive(Serialize)]
struct Player {
    id: String,
    name: String,
    needs_sign_in: bool,
}

impl From<Account> for Player {
    fn from(account: Account) -> Self {
        Self { id: account.profile.id, name: account.profile.name, needs_sign_in: account.needs_sign_in }
    }
}

impl Reply {
    fn problem(error: CoreError) -> Self {
        Self::Problem(error.to_string())
    }

    fn done((): ()) -> Self {
        Self::Done {}
    }
}

impl From<Session> for Reply {
    fn from(session: Session) -> Self {
        Self::Session {
            id: session.profile().id.clone(),
            name: session.profile().name.clone(),
            access_token: session.access_token().expose().to_string(),
            xuid: session.xuid().map(str::to_string),
        }
    }
}

impl AccountLine {
    pub fn new(accounts: Arc<Accounts>, friends: Arc<Friends>, plus: Arc<Plus>) -> Result<Self> {
        let mut random = [0u8; 32];
        getrandom::fill(&mut random)
            .map_err(|e| CoreError::Invalid(format!("The system gives no random numbers: {e}")))?;
        let password = Secret::new(random.iter().map(|byte| format!("{byte:02x}")).collect::<String>());
        let desk = Desk { accounts, friends, plus, password, events: broadcast::Sender::new(16) };
        Ok(Self { desk: Arc::new(desk), port: OnceCell::new(), closed: CancellationToken::new() })
    }

    pub fn watch(&self) -> AccountEvents {
        AccountEvents(self.desk.events.subscribe())
    }

    /// Where the mod can ask. The first call opens the port.
    pub async fn address(&self) -> Option<Address> {
        let open = async {
            let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await;
            match listener.and_then(|listener| Ok((listener.local_addr()?.port(), listener))) {
                Ok((port, listener)) => {
                    tokio::spawn(
                        self.closed.clone().run_until_cancelled_owned(Arc::clone(&self.desk).listen(listener)),
                    );
                    Some(port)
                }
                Err(e) => {
                    tracing::warn!("accounts can't be switched in the game: no local port ({e})");
                    None
                }
            }
        };
        let port = *self.port.get_or_init(|| open).await;
        port.map(|port| Address { port, password: self.desk.password.clone() })
    }
}

impl Drop for AccountLine {
    fn drop(&mut self) {
        self.closed.cancel();
    }
}

impl Desk {
    async fn listen(self: Arc<Self>, listener: TcpListener) {
        loop {
            match listener.accept().await {
                Ok((stream, _)) => {
                    let desk = Arc::clone(&self);
                    tokio::spawn(async move { desk.serve(stream).await });
                }
                Err(e) => {
                    tracing::warn!("the game's question about accounts got lost: {e}");
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            }
        }
    }

    async fn serve(&self, mut stream: TcpStream) {
        let Ok(Some(line)) = tokio::time::timeout(REQUEST_TIMEOUT, read_line(&mut stream)).await else { return };
        let Ok(request) = serde_json::from_slice::<Request>(&line) else {
            tracing::warn!("somebody asked about accounts in a way this launcher doesn't understand");
            return;
        };
        if !same(&request.password, self.password.expose()) {
            tracing::warn!("somebody asked about accounts without the right password");
            return;
        }
        let Ok(mut reply) = serde_json::to_vec(&self.reply(request.ask).await) else { return };
        reply.push(b'\n');
        // If the game is gone by now, there is nobody to tell.
        let _ = stream.write_all(&reply).await;
        let _ = stream.shutdown().await;
    }

    async fn reply(&self, ask: Ask) -> Reply {
        match ask {
            Ask::Accounts => {
                Reply::Accounts(self.accounts.view().list.accounts.into_iter().map(Player::from).collect())
            }
            Ask::Switch { account } => {
                let reply = match self.accounts.switch_to(&account).await {
                    Ok(session) => {
                        tracing::info!("the running game plays with another account now");
                        session.into()
                    }
                    Err(e) => {
                        tracing::warn!("the running game can't switch accounts: {e}");
                        Reply::Problem(e.to_string())
                    }
                };
                // Also after a failure: it can be that the account has to sign in again.
                let _ = self.events.send(AccountEvent::Changed);
                reply
            }
            Ask::SignIn => {
                let _ = self.events.send(AccountEvent::SignInWanted);
                Reply::SignIn {}
            }
            Ask::Friends { seen } => {
                let mut friends = self.friends.watch();
                let _ = tokio::time::timeout(WAITING, friends.wait_for(|view| view.version != seen)).await;
                Reply::Friends(self.friends.view())
            }
            Ask::Chat { with, more } => self.friends.chat(&with, more).await.map_or_else(Reply::problem, Reply::Chat),
            Ask::Send { to, text } => self.friends.send(to, text).await.map_or_else(Reply::problem, Reply::done),
            Ask::Friend(action) => self.friends.act(action).await.map_or_else(Reply::problem, Reply::done),
            Ask::Discord(wish) => self.plus.discord(wish).await.map_or_else(Reply::problem, Reply::Discord),
        }
    }
}

/// `None` if there is none, or a far too long one.
async fn read_line(stream: &mut TcpStream) -> Option<Vec<u8>> {
    let mut line = Vec::new();
    loop {
        if let Some(end) = line.iter().position(|&byte| byte == b'\n') {
            line.truncate(end);
            return Some(line);
        }
        if line.len() > MAX_REQUEST || stream.read_buf(&mut line).await.ok()? == 0 {
            return None;
        }
    }
}

/// Compares all of it whatever is found, so the time it takes says nothing about the password.
fn same(given: &str, password: &str) -> bool {
    given.len() == password.len() && given.bytes().zip(password.bytes()).fold(0, |found, (a, b)| found | (a ^ b)) == 0
}
