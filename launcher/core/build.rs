//! Puts the client mod into the launcher, once for each Minecraft version that needs its own. `./gradlew bundle` in `client/` builds it.

use std::path::{Path, PathBuf};
use std::time::SystemTime;

use serde::Deserialize;

/// The note that `./gradlew bundle` writes next to the mod.
#[derive(Deserialize)]
struct Note {
    version: String,
    minecraft: Vec<String>,
    fabric_loader: String,
    file: String,
    bytes: u64,
}

fn main() {
    let client = PathBuf::from(env("CARGO_MANIFEST_DIR")).join("../../client");
    let bundle = client.join("build/bundle");
    let out = PathBuf::from(env("OUT_DIR"));
    println!("cargo::rerun-if-changed=build.rs");

    let note = bundle.join("client-mod.json");
    let code = if note.is_file() {
        println!("cargo::rerun-if-changed={}", bundle.display());
        println!("cargo::rerun-if-changed={}", client.join("src/main").display());
        embed(&bundle, &note, &client, &out)
    } else {
        // Notices when it is built.
        println!("cargo::rerun-if-changed={}", client.display());
        println!("cargo::warning=This launcher won't have the client mod. To add it, run ./gradlew bundle in client/.");
        "pub const BUNDLED: &[ClientMod] = &[];\n".to_string()
    };
    std::fs::write(out.join("client_mod.rs"), code).expect("the build folder is writable");
}

fn embed(bundle: &Path, note: &Path, client: &Path, out: &Path) -> String {
    let again = "Run ./gradlew bundle in client/ again.";
    let text = std::fs::read(note).expect("the client mod's note is readable");
    let mut notes: Vec<Note> =
        serde_json::from_slice(&text).unwrap_or_else(|e| panic!("{} is damaged: {e}. {again}", note.display()));
    // The launcher offers the newest one, which it takes from the end.
    notes.sort_by_key(|note| note.minecraft.last().map(|version| numbers(version)));
    if newest(&client.join("src/main")) > modified(note) {
        println!("cargo::warning=The client mod has changed since it was built. {again}");
    }

    let launcher = env("CARGO_PKG_VERSION");
    let mods = notes.iter().map(|Note { version, minecraft, fabric_loader, file, bytes }| {
        let release = version.split('+').next().unwrap_or_default();
        assert!(release == launcher, "The client mod is version {release}, the launcher {launcher}. {again}");
        let jar = std::fs::read(bundle.join(file)).unwrap_or_else(|e| panic!("{file} is missing: {e}. {again}"));
        assert!(jar.len() as u64 == *bytes, "{file} is incomplete. {again}");
        std::fs::write(out.join(file), jar).expect("the build folder is writable");
        format!(
            "    ClientMod {{\n        version: {version:?},\n        minecraft: &{minecraft:?},\n        \
             fabric_loader: {fabric_loader:?},\n        jar: include_bytes!(concat!(env!(\"OUT_DIR\"), \"/{file}\")),\n    }},\n"
        )
    });
    format!("pub const BUNDLED: &[ClientMod] = &[\n{}];\n", mods.collect::<String>())
}

/// `26.4.1` as numbers, to sort versions.
fn numbers(version: &str) -> Vec<u32> {
    version.split('.').map(|part| part.parse().unwrap_or(0)).collect()
}

fn env(name: &str) -> String {
    std::env::var(name).unwrap_or_else(|_| panic!("Cargo sets {name}"))
}

fn modified(path: &Path) -> SystemTime {
    path.metadata().and_then(|meta| meta.modified()).unwrap_or(SystemTime::UNIX_EPOCH)
}

/// When something in a folder was last changed.
fn newest(folder: &Path) -> SystemTime {
    let entries = std::fs::read_dir(folder).into_iter().flatten().flatten();
    entries
        .map(|entry| if entry.path().is_dir() { newest(&entry.path()) } else { modified(&entry.path()) })
        .max()
        .unwrap_or(SystemTime::UNIX_EPOCH)
}
