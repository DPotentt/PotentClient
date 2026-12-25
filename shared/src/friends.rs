//! What the launcher and the friends server (`friends/server`) say to each other.
//!
//! The launcher sends an [`Action`] to do something, and keeps one long answer open on which the server writes an
//! [`Event`] per line. Empty lines only show that it is still there.

use serde::{Deserialize, Serialize};

/// In characters.
pub const LONGEST_TEXT: usize = 500;
/// Friends and open requests together.
pub const MOST_PEOPLE: usize = 200;
/// How many messages of a chat are sent at once.
pub const CHAT_PART: usize = 50;
/// After this many days a message is deleted.
pub const KEPT_DAYS: u64 = 30;
/// The server writes at least an empty line this often, in seconds.
pub const HEARTBEAT: u64 = 20;
/// The launcher tells what the player does at least this often, in seconds. Whoever says nothing for much longer is gone.
pub const STILL_HERE: u64 = 60;

/// The first question of a sign-in.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Hello {
    pub name: String,
}

/// The server's answer: random text. The launcher tells Mojang that the player joins [`join_id`] of it, which only
/// somebody with the player's session can do. Then the server asks Mojang whether that happened. So the session
/// itself never leaves the player's computer, except to Mojang.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Challenge {
    pub proof: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SignIn {
    pub name: String,
    pub proof: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SignedIn {
    /// Proves from now on who somebody is, to the friends server only.
    pub token: String,
    pub id: String,
    pub name: String,
}

/// What Mojang gets to hear. It is made from the server's text and never just that text: a bad server could
/// otherwise hand out what a Minecraft server has asked for, and join that one as the player.
pub fn join_id(proof: &str) -> String {
    sha1_smol::Sha1::from(format!("Potent Client friends\n{proof}")).digest().to_string()
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Relation {
    Friend,
    /// The player has asked them.
    Asked,
    /// They have asked the player.
    Asking,
    Blocked,
}

/// What somebody does right now. Only friends get to know it.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "state", rename_all = "snake_case")]
pub enum Presence {
    #[default]
    Offline,
    Online,
    /// Minecraft, in this version. Never on which server.
    Playing {
        version: String,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Message {
    pub id: i64,
    /// Ids of players.
    pub from: String,
    pub to: String,
    pub text: String,
    /// Unix milliseconds.
    pub at: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Person {
    pub id: String,
    pub name: String,
    pub relation: Relation,
    pub presence: Presence,
    /// The newest message, whoever wrote it.
    pub last: Option<Message>,
    /// Messages of theirs that the player hasn't seen.
    pub unread: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "event", rename_all = "snake_case")]
pub enum Event {
    /// Everybody, at the beginning and whenever somebody comes or goes.
    People {
        people: Vec<Person>,
        hidden: bool,
    },
    Presence {
        id: String,
        presence: Presence,
    },
    Message {
        message: Message,
    },
    /// The player has seen all of a chat, here or in another launcher of theirs.
    Read {
        with: String,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "do", rename_all = "snake_case")]
pub enum Action {
    /// Ask somebody, by their name.
    Add {
        name: String,
    },
    /// Say yes to somebody who asks.
    Accept {
        id: String,
    },
    /// Say no to somebody, take back a request, or end a friendship. That also deletes the chat.
    Remove {
        id: String,
    },
    Block {
        id: String,
    },
    /// Show the owner of the server what somebody has written to the player, and block them.
    Report {
        id: String,
    },
    Unblock {
        id: String,
    },
    /// `key` is new for every message, so that one that is sent twice only arrives once.
    Send {
        to: String,
        text: String,
        key: String,
    },
    Read {
        with: String,
    },
    /// The version of Minecraft that runs, if one does. Also says that the launcher is still there.
    Here {
        playing: Option<String>,
    },
    /// Look offline to everybody.
    Hide {
        hidden: bool,
    },
    /// Make the token worthless.
    SignOut,
    /// Delete everything the server knows about the player.
    DeleteAll,
}

/// The answer to an [`Action`].
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Done {
    /// What was sent, with its number and time.
    pub message: Option<Message>,
}

/// Why something didn't work, in words for the player.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Problem {
    pub problem: String,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn they_look_as_agreed() {
        let json = |value: &Event| serde_json::to_string(value).unwrap();
        let presence = Presence::Playing { version: "26.4.1".into() };
        assert_eq!(
            json(&Event::Presence { id: "1".into(), presence }),
            r#"{"event":"presence","id":"1","presence":{"state":"playing","version":"26.4.1"}}"#
        );
        let action: Action = serde_json::from_str(r#"{"do":"here","playing":null}"#).unwrap();
        assert_eq!(action, Action::Here { playing: None });
        assert_eq!(serde_json::to_string(&Action::SignOut).unwrap(), r#"{"do":"sign_out"}"#);
    }

    #[test]
    fn what_mojang_hears_is_not_what_the_server_said() {
        let id = join_id("abc");
        assert_eq!(id.len(), 40);
        assert_ne!(id, sha1_smol::Sha1::from("abc").digest().to_string());
    }
}
