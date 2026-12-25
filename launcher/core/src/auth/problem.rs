//! Reasons an account can't be used, in words for the user.

/// Why signing in or using an account failed. Problems with the network or a server are ordinary
/// [`crate::CoreError`]s instead.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum AccountProblem {
    #[error("Sign in first, with the Microsoft account that owns Minecraft.")]
    SignedOut,
    #[error("The sign-in was cancelled in the browser.")]
    Declined,
    #[error("The sign-in wasn't finished in time. Try again.")]
    TimedOut,
    #[error("Microsoft asks you to sign in again.")]
    Expired,
    #[error(
        "Microsoft sign-in worked, but Mojang hasn't approved Potent Client yet, so Minecraft's servers turn the \
         launcher away. Nothing is wrong with your account."
    )]
    NotApproved,
    #[error("This Microsoft account doesn't own Minecraft: Java Edition.")]
    NotOwned,
    #[error(
        "This account has Minecraft but no player name yet. Open the official Minecraft Launcher once and choose a \
         name, then sign in here again."
    )]
    NoProfile,
    #[error("This account is banned from Xbox services.")]
    XboxBanned,
    #[error("This Microsoft account has no Xbox profile yet. Create one at xbox.com, then sign in again.")]
    NoXboxProfile,
    #[error("Xbox services aren't available in this account's country or region.")]
    XboxCountry,
    #[error("This account must verify its age on xbox.com first.")]
    XboxAge,
    #[error("This is a child account. An adult has to add it to a Microsoft family before it can sign in.")]
    XboxChild,
    #[error("Xbox refused the sign-in (code {0}).")]
    XboxOther(u64),
}

impl AccountProblem {
    /// The meaning of the `XErr` number that Xbox sends when it refuses an account.
    pub fn from_xerr(code: u64) -> Self {
        match code {
            2148916227 => Self::XboxBanned,
            2148916233 => Self::NoXboxProfile,
            2148916235 => Self::XboxCountry,
            2148916236 | 2148916237 => Self::XboxAge,
            2148916238 => Self::XboxChild,
            // The Microsoft token has expired or was withdrawn.
            2148916262 => Self::Expired,
            other => Self::XboxOther(other),
        }
    }
}
