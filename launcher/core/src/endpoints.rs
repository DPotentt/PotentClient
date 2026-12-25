//! The addresses of the services the launcher talks to, in one place.

use crate::discord::Discord;
use crate::updates::UpdateSource;

/// Every remote address except the news feed. The desktop app always uses [`Endpoints::default`];
/// only tests and the browser preview can choose others (feature `test-servers`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Endpoints {
    /// Mojang's list of Minecraft versions.
    pub version_manifest: String,
    /// Mojang's list of Java runtimes.
    pub java_runtimes: String,
    /// Mojang's asset files, stored by hash.
    pub assets: String,
    /// Fabric's metadata API.
    pub fabric_meta: String,
    /// Microsoft's sign-in page, opened in the browser.
    pub microsoft_authorize: String,
    /// Where a finished sign-in is exchanged for tokens.
    pub microsoft_token: String,
    pub xbox_user: String,
    pub xbox_xsts: String,
    /// Minecraft's account API.
    pub minecraft_services: String,
    /// Where a player proves to a server who they are, and everybody's public profile.
    pub minecraft_sessions: String,
    /// Player skins, stored by hash.
    pub textures: String,
    /// Modrinth's public API.
    pub modrinth: String,
    /// The only place that mods and packs are downloaded from.
    pub modrinth_files: String,
    /// Where new versions of the launcher are announced. `None` in a build that doesn't look for them.
    pub updates: Option<UpdateSource>,
    /// Potent Client's own server for friends and chat. `None` in a build without one.
    pub friends: Option<String>,
    /// The Discord on this computer. `None` leaves it alone.
    pub discord: Option<Discord>,
}

impl Default for Endpoints {
    fn default() -> Self {
        let authority = crate::auth::MICROSOFT_AUTHORITY;
        Self {
            version_manifest: "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json".into(),
            java_runtimes: "https://piston-meta.mojang.com/v1/products/java-runtime/\
                            2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json"
                .into(),
            assets: "https://resources.download.minecraft.net".into(),
            fabric_meta: "https://meta.fabricmc.net/v2".into(),
            microsoft_authorize: format!("{authority}/oauth2/v2.0/authorize"),
            microsoft_token: format!("{authority}/oauth2/v2.0/token"),
            xbox_user: "https://user.auth.xboxlive.com/user/authenticate".into(),
            xbox_xsts: "https://xsts.auth.xboxlive.com/xsts/authorize".into(),
            minecraft_services: "https://api.minecraftservices.com".into(),
            minecraft_sessions: "https://sessionserver.mojang.com/session/minecraft".into(),
            textures: "https://textures.minecraft.net".into(),
            modrinth: "https://api.modrinth.com/v2".into(),
            modrinth_files: "https://cdn.modrinth.com".into(),
            updates: UpdateSource::built_in(),
            friends: option_env!("POTENT_FRIENDS_URL").map(|url| url.trim_end_matches('/').to_string()),
            discord: Some(Discord::built_in()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::Endpoints;

    #[test]
    fn everything_uses_https() {
        let e = Endpoints::default();
        for url in [
            e.version_manifest,
            e.java_runtimes,
            e.assets,
            e.fabric_meta,
            e.microsoft_authorize,
            e.microsoft_token,
            e.xbox_user,
            e.xbox_xsts,
            e.minecraft_services,
            e.minecraft_sessions,
            e.textures,
            e.modrinth,
            e.modrinth_files,
        ] {
            assert!(url.starts_with("https://") && !url.ends_with('/') && !url.contains(' '), "{url}");
        }
    }
}
