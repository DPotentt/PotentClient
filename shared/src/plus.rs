//! What the launcher and the server (`friends/server`) say to each other about Potent+.
//!
//! Signing in works as for friends ([`crate::friends::Hello`]), but the token is another one: Potent+ has nothing to do with
//! whether somebody uses friends.

use serde::{Deserialize, Serialize};

/// Potent Client's number at Discord, where the owner has registered it. It is public.
pub const DISCORD_APPLICATION: &str = "1585684577756643419";

/// What the liquid in the bottle can look like.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
pub struct Colour {
    pub id: &'static str,
    pub name: &'static str,
    pub hex: &'static str,
    /// How many months somebody must have had Potent+. They don't have to be in a row.
    pub months: u32,
}

const fn colour(id: &'static str, name: &'static str, hex: &'static str, months: u32) -> Colour {
    Colour { id, name, hex, months }
}

/// The first one is everybody's. `tools/flasks.py` paints the bottles in the game with the same colours.
pub const COLOURS: [Colour; 8] = [
    colour("purple", "Purple", "#a855f7", 1),
    colour("blue", "Blue", "#3b82f6", 2),
    colour("green", "Green", "#22c55e", 3),
    colour("pink", "Pink", "#ec4899", 4),
    colour("orange", "Orange", "#f97316", 6),
    colour("red", "Red", "#ef4444", 9),
    colour("gold", "Gold", "#facc15", 12),
    colour("diamond", "Diamond", "#67e8f9", 24),
];

/// A colour, if somebody with so many months may have it.
pub fn unlocked(id: &str, months: u32) -> Option<&'static Colour> {
    COLOURS.iter().find(|colour| colour.id == id && (colour.months <= months || colour.months == 1))
}

/// Whatever the server can also give to everybody, without Potent+.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Perk {
    /// The filled bottle next to the name.
    Bottle,
    /// An own picture behind the game's menus.
    Title,
    /// An own picture behind the launcher.
    Launcher,
}

impl Perk {
    pub const ALL: [Self; 3] = [Self::Bottle, Self::Title, Self::Launcher];
}

/// What there is to buy. Everybody may ask.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Offer {
    /// For a month, such as `$5`.
    pub price: String,
    pub on_sale: bool,
    /// PayPal only takes pretend money, because the owner is trying it out.
    #[serde(default)]
    pub test: bool,
    pub free: Vec<Perk>,
    /// There is a role on Discord.
    pub discord: bool,
    /// The way into our server there.
    #[serde(default)]
    pub invite: Option<String>,
}

/// Somebody who has Potent+. Everybody may ask for the list: that way, no launcher has to tell the server whom its player meets.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Member {
    pub id: String,
    /// Id of a [`Colour`].
    pub colour: String,
}

/// How things are for one player. Only they get to know it.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Status {
    pub active: bool,
    pub months: u32,
    /// Until when it is paid. Unix milliseconds.
    pub until: Option<u64>,
    /// It goes on by itself, and is paid again.
    pub renews: bool,
    /// The player went to pay, and the money hasn't arrived.
    pub waiting: bool,
    pub colour: String,
    pub discord: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "do", rename_all = "snake_case")]
pub enum PlusAction {
    /// Answers with the page where the player pays.
    Subscribe,
    /// It stays until the end of what is paid.
    Cancel,
    Colour {
        colour: String,
    },
    /// Answers with the page where Discord asks the player.
    LinkDiscord,
    UnlinkDiscord,
    SignOut,
}

/// The answer to a [`PlusAction`].
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlusDone {
    pub status: Status,
    /// A page to open in the browser.
    pub open: Option<String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn colours_open_with_time() {
        assert!(unlocked("purple", 0).is_some(), "the first one is there at once");
        assert!(unlocked("blue", 1).is_none());
        assert!(unlocked("blue", 2).is_some());
        assert!(unlocked("sparkling", 99).is_none());
        assert!(COLOURS.is_sorted_by_key(|colour| colour.months));
    }
}
