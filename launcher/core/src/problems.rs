//! What is wrong with the mods of an instance, before the game is started: what is missing, what doesn't fit, and what
//! doesn't get along. It comes from what the mods say about themselves, which is also what Fabric decides by.

use std::collections::{BTreeMap, HashMap};
use std::io::{Cursor, Read, Seek};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::SystemTime;

use serde::Serialize;
use serde_json::Value;

use crate::content::{Content, Item, Kind};
use crate::fabric_version::{Version, fits};

const ABOUT: &str = "fabric.mod.json";
const MAX_ABOUT_BYTES: u64 = 512 * 1024;
/// Mods bring others inside them, and those too. More than this is no mod.
const MAX_DEPTH: usize = 4;
const MAX_INSIDE_BYTES: u64 = 64 * 1024 * 1024;

/// Modrinth's id of Fabric API, which nearly every mod needs.
const FABRIC_API: &str = "P7dR8mSH";
/// Mods that others need to show their settings: names in Fabric, id on Modrinth, and title. Hardly any mod says that it
/// depends on one, because it runs without. But then its settings can't be opened.
const FOR_SETTINGS: [(&[&str], &str, &str); 2] = [
    (&["cloth-config", "cloth-config2"], "9s6osm5g", "Cloth Config API"),
    (&["yet_another_config_lib_v3", "yet-another-config-lib"], "1eAoo2KR", "YetAnotherConfigLib"),
];
/// Mods that draw the world themselves. Potent Client then leaves the world to them (`Improvements.java`).
const RENDERERS: [&str; 3] = ["sodium", "vulkanmod", "canvas"];

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Level {
    /// Fabric won't start the game like this.
    Stops,
    /// It starts, but something may not work.
    Careful,
    /// Good to know.
    Info,
}

/// What helps against a problem.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum Fix {
    SwitchOn {
        file: String,
        name: String,
    },
    SwitchOff {
        file: String,
        name: String,
    },
    /// Something whose place on Modrinth is known.
    Install {
        project: String,
        name: String,
    },
    /// Something that the player has to look for.
    Search {
        text: String,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Problem {
    pub level: Level,
    pub text: String,
    /// The mods it is about.
    pub files: Vec<String>,
    pub fixes: Vec<Fix>,
}

/// What the game is played with.
#[derive(Debug, Clone, Copy)]
pub struct Game<'a> {
    pub minecraft: &'a str,
    /// Nothing if it isn't installed yet. The newest one comes then.
    pub fabric_loader: Option<&'a str>,
    /// Potent Client's own mod is in the game.
    pub with_client_mod: bool,
}

type Wishes = Vec<(String, Vec<String>)>;

/// Whether this project on Modrinth is one that others need to show their settings.
pub fn is_for_settings(project: &str) -> bool {
    FOR_SETTINGS.iter().any(|(_, id, _)| *id == project)
}

/// What a mod says about itself.
#[derive(Debug, Default)]
struct About {
    id: String,
    version: String,
    provides: Vec<String>,
    depends: Wishes,
    breaks: Wishes,
    conflicts: Wishes,
    /// What it works better with.
    likes: Vec<String>,
    /// It has settings that Mod Menu can open.
    has_settings: bool,
    /// It does nothing in a game that isn't a server.
    is_for_servers: bool,
    /// The mods inside it: id and version.
    inside: Vec<(String, String)>,
}

fn wishes(about: &Value) -> Wishes {
    let ranges = |value: &Value| match value {
        Value::Array(any) => any.iter().filter_map(Value::as_str).map(str::to_string).collect(),
        value => value.as_str().map(str::to_string).into_iter().collect::<Vec<_>>(),
    };
    about.as_object().into_iter().flatten().map(|(id, value)| (id.clone(), ranges(value))).collect()
}

fn read<R: Read + Seek>(file: R, depth: usize) -> Option<About> {
    let mut archive = zip::ZipArchive::new(file).ok()?;
    let mut text = String::new();
    archive.by_name(ABOUT).ok()?.take(MAX_ABOUT_BYTES).read_to_string(&mut text).ok()?;
    let text = text.trim_start_matches('\u{feff}').replace(['\n', '\r', '\t'], " ");
    let json: Value = serde_json::from_str(&text).ok()?;
    let provides = json["provides"].as_array().into_iter().flatten().filter_map(Value::as_str);
    let mut about = About {
        id: json["id"].as_str()?.to_string(),
        version: json["version"].as_str().unwrap_or_default().to_string(),
        provides: provides.map(str::to_string).collect(),
        depends: wishes(&json["depends"]),
        breaks: wishes(&json["breaks"]),
        conflicts: wishes(&json["conflicts"]),
        likes: ["recommends", "suggests"].iter().flat_map(|key| wishes(&json[*key])).map(|(id, _)| id).collect(),
        has_settings: json["entrypoints"]["modmenu"].as_array().is_some_and(|all| !all.is_empty()),
        is_for_servers: json["environment"] == "server",
        inside: Vec::new(),
    };
    for jar in json["jars"].as_array().into_iter().flatten().filter_map(|jar| jar["file"].as_str()) {
        let Ok(entry) = archive.by_name(jar) else { continue };
        let mut bytes = Vec::new();
        if depth >= MAX_DEPTH || entry.take(MAX_INSIDE_BYTES).read_to_end(&mut bytes).is_err() {
            continue;
        }
        if let Some(inner) = read(Cursor::new(bytes), depth + 1) {
            let names = [inner.id].into_iter().chain(inner.provides);
            about.inside.extend(names.map(|id| (id, inner.version.clone())));
            about.inside.extend(inner.inside);
        }
    }
    Some(about)
}

type Known = HashMap<PathBuf, (u64, Option<SystemTime>, Option<Arc<About>>)>;

/// Some mods have fifty others inside. They are only opened again when the file is another one.
static KNOWN: Mutex<Option<Known>> = Mutex::new(None);

fn about(path: &Path) -> Option<Arc<About>> {
    let meta = std::fs::metadata(path).ok()?;
    let (size, time) = (meta.len(), meta.modified().ok());
    let known = |known: &Option<Known>| known.as_ref()?.get(path).filter(|k| k.0 == size && k.1 == time).cloned();
    if let Some((_, _, about)) = known(&KNOWN.lock().unwrap_or_else(PoisonError::into_inner)) {
        return about;
    }
    let about = read(std::fs::File::open(path).ok()?, 0).map(Arc::new);
    let mut known = KNOWN.lock().unwrap_or_else(PoisonError::into_inner);
    known.get_or_insert_default().insert(path.to_path_buf(), (size, time, about.clone()));
    about
}

/// Fabric API comes in many parts, and mods ask for the parts.
fn is_fabric_api(id: &str) -> bool {
    let is_part =
        |id: &str| id.starts_with("fabric-") && id.rsplit_once("-v").is_some_and(|(_, n)| n.parse::<u32>().is_ok());
    matches!(id, "fabric" | "fabric-api" | "fabric-api-base") || is_part(id)
}

/// How a mod that isn't there is called.
fn readable(id: &str) -> String {
    let words = id.split(['-', '_']).filter(|word| !word.is_empty()).map(|word| {
        let mut letters = word.chars();
        letters.next().map(|first| first.to_uppercase().chain(letters).collect::<String>()).unwrap_or_default()
    });
    words.collect::<Vec<_>>().join(" ")
}

/// A range in words, as far as it is a simple one.
fn in_words(ranges: &[String]) -> String {
    let one = |range: &String| {
        let range = range.trim().trim_end_matches('-');
        match range.strip_prefix(">=") {
            Some(least) if !least.contains(' ') => format!("{least} or newer"),
            _ if range.contains(['<', '>', '^']) => range.replace("- ", " "),
            _ => range.trim_start_matches(['=', '~']).to_string(),
        }
    };
    ranges.iter().map(one).collect::<Vec<_>>().join(" or ")
}

fn listed(names: &[&str]) -> String {
    match names {
        [] => String::new(),
        [one] => (*one).to_string(),
        [first, second] => format!("{first} and {second}"),
        [first, second, third] => format!("{first}, {second} and {third}"),
        [first, second, rest @ ..] => format!("{first}, {second} and {} others", rest.len()),
    }
}

/// Whether one of the ranges fits. One that makes no sense isn't held against anybody.
fn any_fits(version: &str, ranges: &[String]) -> bool {
    let version = Version::parse(version);
    ranges.is_empty() || ranges.iter().any(|range| fits(&version, range).unwrap_or(true))
}

struct Mod<'a> {
    item: &'a Item,
    about: Arc<About>,
}

impl Mod<'_> {
    fn name(&self) -> &str {
        &self.item.name
    }

    fn switch_off(&self) -> Fix {
        Fix::SwitchOff { file: self.item.file.clone(), name: self.item.name.clone() }
    }

    /// The version of a mod that this file is or brings.
    fn has(&self, id: &str) -> Vec<&str> {
        let about = &self.about;
        let itself = (about.id == id || about.provides.iter().any(|other| other == id)).then_some(&about.version);
        let inside = about.inside.iter().filter(|(other, _)| other == id).map(|(_, version)| version);
        itself.into_iter().chain(inside).map(String::as_str).collect()
    }
}

/// Everything that is known to be wrong, the worst first.
pub fn problems(content: &Content<'_>, game: Game<'_>) -> Vec<Problem> {
    let items = content.list();
    let mods = items.iter().filter(|item| item.kind == Kind::Mod);
    let mods = mods.filter_map(|item| {
        let about = about(&content.path(Kind::Mod, &item.file).ok()?);
        Some((item, about))
    });
    let (mut on, mut off, mut unreadable) = (Vec::new(), Vec::new(), Vec::new());
    for (item, about) in mods {
        match about {
            Some(about) if about.is_for_servers => {}
            Some(about) if item.enabled => on.push(Mod { item, about }),
            Some(about) => off.push(Mod { item, about }),
            None if item.enabled => unreadable.push(item),
            None => {}
        }
    }
    let mut found: Vec<Problem> = unreadable
        .into_iter()
        .map(|item| Problem {
            level: Level::Careful,
            text: format!(
                "{} isn't a Fabric mod, so nothing happens with it. It may be for Forge or NeoForge.",
                item.name
            ),
            files: vec![item.file.clone()],
            fixes: vec![Fix::SwitchOff { file: item.file.clone(), name: item.name.clone() }],
        })
        .collect();
    duplicates(&on, &mut found);
    needs(&on, &off, game, &mut found);
    settings(&on, &off, &mut found);
    quarrels(&on, &mut found);
    if game.with_client_mod {
        for one in on.iter().filter(|one| RENDERERS.contains(&one.about.id.as_str())) {
            found.push(Problem {
                level: Level::Info,
                text: format!(
                    "{} draws the world itself, so Potent Client leaves that to it and its own speed-ups for the world \
                     are off. The two have not been tested together yet.",
                    one.name()
                ),
                files: vec![one.item.file.clone()],
                fixes: vec![one.switch_off()],
            });
        }
    }
    found.sort_by_key(|problem| problem.level);
    found
}

fn duplicates(on: &[Mod<'_>], found: &mut Vec<Problem>) {
    let mut by_id: BTreeMap<&str, Vec<&Mod<'_>>> = BTreeMap::new();
    for one in on {
        by_id.entry(&one.about.id).or_default().push(one);
    }
    for same in by_id.into_values().filter(|same| same.len() > 1) {
        let files: Vec<&str> = same.iter().map(|one| one.item.file.as_str()).collect();
        found.push(Problem {
            level: Level::Careful,
            text: format!("{} is there more than once: {}. One is enough.", same[0].name(), listed(&files)),
            files: files.iter().map(|file| (*file).to_string()).collect(),
            fixes: same
                .iter()
                .map(|one| Fix::SwitchOff { file: one.item.file.clone(), name: one.item.file.clone() })
                .collect(),
        });
    }
}

fn needs(on: &[Mod<'_>], off: &[Mod<'_>], game: Game<'_>, found: &mut Vec<Problem>) {
    /// Missing mods, with those that need them.
    #[derive(Default)]
    struct Missing<'a> {
        by: Vec<&'a Mod<'a>>,
        ranges: Vec<String>,
    }
    let mut missing: BTreeMap<String, Missing<'_>> = BTreeMap::new();
    for one in on {
        let mut stops = |text: String, fixes| {
            found.push(Problem { level: Level::Stops, text, files: vec![one.item.file.clone()], fixes });
        };
        for (id, ranges) in &one.about.depends {
            match id.as_str() {
                "minecraft" if !any_fits(game.minecraft, ranges) => stops(
                    format!("{} is for Minecraft {}, not for {}.", one.name(), in_words(ranges), game.minecraft),
                    vec![one.switch_off()],
                ),
                "fabricloader" if game.fabric_loader.is_some_and(|loader| !any_fits(loader, ranges)) => stops(
                    format!(
                        "{} needs Fabric {}, but this instance has {}.",
                        one.name(),
                        in_words(ranges),
                        game.fabric_loader.unwrap_or_default()
                    ),
                    vec![one.switch_off()],
                ),
                // The launcher picks a Java that fits, and Fabric brings MixinExtras.
                "minecraft" | "fabricloader" | "java" | "mixinextras" => {}
                "potent-client" if game.with_client_mod => {}
                id => {
                    let there: Vec<&str> = on.iter().flat_map(|other| other.has(id)).collect();
                    if there.is_empty() {
                        // One hint for all parts of Fabric API.
                        let id = if is_fabric_api(id) { "fabric-api" } else { id };
                        let missing = missing.entry(id.to_string()).or_default();
                        if !missing.by.iter().any(|other| other.item.file == one.item.file) {
                            missing.by.push(one);
                        }
                        missing.ranges.clone_from(ranges);
                    } else if !there.iter().any(|version| any_fits(version, ranges)) {
                        let other = on.iter().find(|other| !other.has(id).is_empty());
                        let name = other.filter(|other| other.about.id == id).map(|other| other.name().to_string());
                        let name = name.unwrap_or_else(|| readable(id));
                        let (wanted, has) = (in_words(ranges), there[0]);
                        stops(
                            format!("{} needs {name} {wanted}, but {has} is there.", one.name()),
                            vec![one.switch_off()],
                        );
                    }
                }
            }
        }
    }
    for (id, Missing { by, ranges }) in missing {
        let names: Vec<&str> = by.iter().map(|one| one.name()).collect();
        let verb = if by.len() == 1 { "needs" } else { "need" };
        let files = by.iter().map(|one| one.item.file.clone()).collect();
        let switched_off = off.iter().find(|other| other.has(&id).iter().any(|version| any_fits(version, &ranges)));
        let (text, fix) = match switched_off {
            Some(other) => (
                format!("{} {verb} {}, which is switched off.", listed(&names), other.name()),
                Fix::SwitchOn { file: other.item.file.clone(), name: other.name().to_string() },
            ),
            None if id == "fabric-api" => (
                format!("{} {verb} Fabric API, which isn't there.", listed(&names)),
                Fix::Install { project: FABRIC_API.to_string(), name: "Fabric API".to_string() },
            ),
            None => (
                format!("{} {verb} {}, which isn't there.", listed(&names), readable(&id)),
                Fix::Search { text: readable(&id) },
            ),
        };
        found.push(Problem { level: Level::Stops, text, files, fixes: vec![fix] });
    }
}

/// Mods whose settings can't be opened, because what shows them isn't there.
fn settings(on: &[Mod<'_>], off: &[Mod<'_>], found: &mut Vec<Problem>) {
    for (ids, project, title) in FOR_SETTINGS {
        let brings = |one: &Mod<'_>| ids.iter().any(|id| !one.has(id).is_empty());
        if on.iter().any(brings) {
            continue;
        }
        let likes = |one: &&Mod<'_>| one.about.has_settings && one.about.likes.iter().any(|id| ids.contains(&&**id));
        let by: Vec<&Mod<'_>> = on.iter().filter(likes).collect();
        if by.is_empty() {
            continue;
        }
        let names: Vec<&str> = by.iter().map(|one| one.name()).collect();
        let (why, fix) = match off.iter().find(|one| brings(one)) {
            Some(other) => {
                ("is switched off", Fix::SwitchOn { file: other.item.file.clone(), name: other.name().to_string() })
            }
            None => ("isn't there", Fix::Install { project: project.to_string(), name: title.to_string() }),
        };
        found.push(Problem {
            level: Level::Careful,
            text: format!("The settings of {} can't be opened without {title}, which {why}.", listed(&names)),
            files: by.iter().map(|one| one.item.file.clone()).collect(),
            fixes: vec![fix],
        });
    }
}

/// Mods that say that they don't work with another one.
fn quarrels(on: &[Mod<'_>], found: &mut Vec<Problem>) {
    for one in on {
        for (wishes, level) in [(&one.about.breaks, Level::Stops), (&one.about.conflicts, Level::Careful)] {
            for (id, ranges) in wishes {
                for other in on.iter().filter(|other| other.item.file != one.item.file) {
                    let hit = other.has(id).into_iter().find(|version| any_fits(version, ranges));
                    let Some(version) = hit else { continue };
                    let verb = if level == Level::Stops { "doesn't work with" } else { "may have trouble with" };
                    let which = match ranges.iter().all(|range| range.trim() == "*" || range.is_empty()) {
                        true => String::new(),
                        false => format!(" {version}. It says so about {}", in_words(ranges)),
                    };
                    found.push(Problem {
                        level,
                        text: format!("{} {verb} {}{which}.", one.name(), other.name()),
                        files: vec![one.item.file.clone(), other.item.file.clone()],
                        fixes: vec![one.switch_off(), other.switch_off()],
                    });
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use potent_shared::paths::DataDir;
    use serde_json::json;
    use std::io::Write;

    const GAME: Game<'_> = Game { minecraft: "26.4.1", fabric_loader: Some("0.20.1"), with_client_mod: true };

    fn jar(about: &Value, inside: &[(&str, Vec<u8>)]) -> Vec<u8> {
        let mut zip = zip::ZipWriter::new(Cursor::new(Vec::new()));
        let options = zip::write::SimpleFileOptions::default();
        zip.start_file(ABOUT, options).unwrap();
        zip.write_all(about.to_string().as_bytes()).unwrap();
        for (name, bytes) in inside {
            zip.start_file(*name, options).unwrap();
            zip.write_all(bytes).unwrap();
        }
        zip.finish().unwrap().into_inner()
    }

    /// The texts for these mods, each with its file name.
    fn check(game: Game<'_>, mods: &[(&str, Value)]) -> Vec<Problem> {
        let folder = tempfile::tempdir().unwrap();
        let content = Content::new(DataDir::at(folder.path()), game.minecraft);
        std::fs::create_dir_all(content.folder(Kind::Mod)).unwrap();
        for (file, about) in mods {
            std::fs::write(content.folder(Kind::Mod).join(file), jar(about, &[])).unwrap();
        }
        problems(&content, game)
    }

    fn texts(problems: &[Problem]) -> Vec<&str> {
        problems.iter().map(|problem| problem.text.as_str()).collect()
    }

    #[test]
    fn nothing_is_wrong_with_mods_that_fit() {
        let api = json!({ "id": "fabric-api", "version": "0.160.0+26.4.1", "provides": ["fabric"] });
        let map = json!({ "id": "map", "name": "Map", "version": "1.0", "depends": {
            "fabricloader": ">=0.19", "minecraft": ["26.4.x"], "java": ">=25", "fabric": "*", "fabric-api": ">=0.150" } });
        let server = json!({ "id": "s", "version": "1", "environment": "server", "depends": { "nothing": "*" } });
        assert_eq!(check(GAME, &[("api.jar", api), ("map.jar", map), ("server.jar", server)]), []);
    }

    #[test]
    fn missing_mods_are_named_once() {
        let needs = |id: &str, depends: Value| json!({ "id": id, "name": id, "version": "1", "depends": depends });
        let found = check(
            GAME,
            &[
                ("a.jar", needs("Map", json!({ "fabric-screen-api-v1": "*", "fabric-key-binding-api-v1": "*" }))),
                ("b.jar", needs("Zoom", json!({ "fabric-api": "*", "cloth-config": ">=16" }))),
                ("c.jar", needs("Fly", json!({ "lib": ">=2" }))),
                ("lib.jar.disabled", json!({ "id": "lib", "name": "Lib", "version": "2.1" })),
            ],
        );
        let expected = [
            "Zoom needs Cloth Config, which isn't there.",
            "Map and Zoom need Fabric API, which isn't there.",
            "Fly needs Lib, which is switched off.",
        ];
        assert_eq!(texts(&found), expected);
        assert!(found.iter().all(|problem| problem.level == Level::Stops));
        assert_eq!(found[0].fixes, [Fix::Search { text: "Cloth Config".into() }]);
        assert_eq!(found[1].files, ["a.jar", "b.jar"]);
        assert_eq!(found[2].fixes, [Fix::SwitchOn { file: "lib.jar".into(), name: "Lib".into() }]);
    }

    #[test]
    fn settings_that_cannot_be_opened_are_found() {
        let heads = json!({ "id": "heads", "name": "Heads", "version": "1", "suggests": { "modmenu": "*", "cloth-config": "*" },
            "entrypoints": { "modmenu": ["a.B"] } });
        let cloth = json!({ "id": "cloth-config", "name": "Cloth Config", "version": "21" });
        let without = json!({ "id": "other", "name": "Other", "version": "1", "suggests": { "cloth-config": "*" } });
        let found = check(GAME, &[("heads.jar", heads.clone()), ("other.jar", without)]);
        let expected = ["The settings of Heads can't be opened without Cloth Config API, which isn't there."];
        assert_eq!(texts(&found), expected);
        assert_eq!(found[0].level, Level::Careful);
        assert_eq!(found[0].fixes, [Fix::Install { project: "9s6osm5g".into(), name: "Cloth Config API".into() }]);
        let found = check(GAME, &[("heads.jar", heads.clone()), ("cloth.jar.disabled", cloth.clone())]);
        assert_eq!(found[0].fixes, [Fix::SwitchOn { file: "cloth.jar".into(), name: "Cloth Config".into() }]);
        assert_eq!(check(GAME, &[("heads.jar", heads), ("cloth.jar", cloth)]), []);
    }

    #[test]
    fn what_does_not_fit_is_found() {
        let old = json!({ "id": "old", "name": "Old", "version": "1", "depends": { "minecraft": ">=1.21.11 <26" } });
        let new = json!({ "id": "new", "name": "New", "version": "3", "depends": { "fabricloader": ">=0.21", "old": ">=2" },
            "breaks": { "sodium": "<0.9" }, "conflicts": { "old": "*" } });
        let sodium = json!({ "id": "sodium", "name": "Sodium", "version": "0.8.15+mc26.4.1" });
        let twin = json!({ "id": "old", "name": "Old", "version": "0.9" });
        let mods =
            [("old.jar", old), ("new.jar", new), ("sodium.jar", sodium), ("twin.jar", twin), ("forge.jar", json!({}))];
        let expected = [
            "New needs Fabric 0.21 or newer, but this instance has 0.20.1.",
            "New needs Old 2 or newer, but 1 is there.",
            "Old is for Minecraft >=1.21.11 <26, not for 26.4.1.",
            "New doesn't work with Sodium 0.8.15+mc26.4.1. It says so about <0.9.",
            "forge isn't a Fabric mod, so nothing happens with it. It may be for Forge or NeoForge.",
            "Old is there more than once: old.jar and twin.jar. One is enough.",
            "New may have trouble with Old.",
            "New may have trouble with Old.",
        ];
        let found = check(GAME, &mods);
        assert_eq!(texts(&found)[..8], expected);
        assert_eq!(found[8].level, Level::Info);
        assert!(found[8].text.starts_with("Sodium draws the world itself"));
        assert_eq!(check(Game { with_client_mod: false, fabric_loader: None, ..GAME }, &mods).len(), 7);
    }

    #[test]
    fn mods_inside_others_count() {
        let folder = tempfile::tempdir().unwrap();
        let content = Content::new(DataDir::at(folder.path()), "26.4.1");
        std::fs::create_dir_all(content.folder(Kind::Mod)).unwrap();
        let inner = jar(&json!({ "id": "config", "version": "2.0", "provides": ["settings"] }), &[]);
        let lib = json!({ "id": "lib", "version": "1", "jars": [{ "file": "c.jar" }, { "file": "gone.jar" }] });
        let lib = jar(&lib, &[("c.jar", inner)]);
        let outer = json!({ "id": "map", "name": "Map", "version": "1", "jars": [{ "file": "META-INF/jars/lib.jar" }],
            "depends": { "config": ">=2", "settings": "*", "lib": "*" } });
        let path = content.folder(Kind::Mod).join("map.jar");
        std::fs::write(&path, jar(&outer, &[("META-INF/jars/lib.jar", lib)])).unwrap();
        assert_eq!(problems(&content, GAME), []);
        // Another file under the same name is read again.
        std::fs::write(&path, jar(&outer, &[])).unwrap();
        assert_eq!(problems(&content, GAME).len(), 3);
    }
}
