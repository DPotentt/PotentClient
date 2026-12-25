//! Mods, resource packs and shader packs from Modrinth, through its public API (<https://docs.modrinth.com/api>).
//! Looking and downloading need no account and no key.

use std::collections::{BTreeMap, HashSet, VecDeque};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, SystemTime};

use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::content::{Content, Item, Kind, Source};
use crate::downloads::{Check, Counters, Downloader, RemoteFile};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::http::{Http, Request};
use crate::problems;

pub const PAGE: u32 = 20;
/// How long an answer is used again.
const FRESH: Duration = Duration::from_secs(5 * 60);
/// Saved answers are only for going back and for being offline for a while.
const KEEP: Duration = Duration::from_secs(2 * 24 * 60 * 60);
const CACHE: &str = "modrinth";
/// A mod that needs more others than this isn't a mod.
const MAX_FILES: usize = 60;
const MAX_FILE_BYTES: u64 = 1024 * 1024 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Sort {
    Relevance,
    Downloads,
    Follows,
    Newest,
    Updated,
}

impl Sort {
    fn index(self) -> &'static str {
        match self {
            Sort::Relevance => "relevance",
            Sort::Downloads => "downloads",
            Sort::Follows => "follows",
            Sort::Newest => "newest",
            Sort::Updated => "updated",
        }
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct Search {
    pub kind: Kind,
    #[serde(default)]
    pub text: String,
    /// Only what works with this Minecraft version.
    pub version: Option<String>,
    /// One of Modrinth's categories, such as `optimization`.
    pub category: Option<String>,
    pub sort: Sort,
    #[serde(default)]
    pub offset: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Hits {
    pub hits: Vec<Hit>,
    pub total_hits: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Hit {
    pub project_id: String,
    pub slug: Option<String>,
    pub title: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub author: String,
    pub icon_url: Option<String>,
    #[serde(default)]
    pub downloads: u64,
    #[serde(default)]
    pub follows: u64,
    pub date_modified: Option<String>,
    #[serde(default)]
    pub display_categories: Vec<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct Project {
    id: String,
    title: String,
    icon_url: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct Version {
    id: String,
    project_id: String,
    version_number: String,
    version_type: String,
    #[serde(default)]
    date_published: String,
    #[serde(default)]
    game_versions: Vec<String>,
    files: Vec<VersionFile>,
    #[serde(default)]
    dependencies: Vec<Dependency>,
}

#[derive(Debug, Clone, Deserialize)]
struct VersionFile {
    hashes: Hashes,
    url: String,
    filename: String,
    primary: bool,
    size: u64,
}

#[derive(Debug, Clone, Deserialize)]
struct Hashes {
    sha1: String,
}

#[derive(Debug, Clone, Deserialize)]
struct Dependency {
    version_id: Option<String>,
    project_id: Option<String>,
    dependency_type: String,
}

/// What [`Modrinth::install`] did.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Installed {
    pub title: String,
    pub version: String,
    /// The names of other mods that it needs and that were downloaded with it.
    pub with: Vec<String>,
    /// It had been there already.
    pub unchanged: bool,
}

/// A newer version of something that is there.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Update {
    pub kind: Kind,
    /// As in [`crate::content::Item`].
    pub file: String,
    pub name: String,
    pub from: String,
    pub to: String,
}

/// One file to download.
struct Wanted {
    file: String,
    remote: RemoteFile,
    source: Source,
}

#[derive(Debug)]
pub struct Modrinth {
    http: Http,
    endpoints: Endpoints,
    downloader: Downloader,
    /// Old answers have been thrown away.
    is_tidy: AtomicBool,
    /// Two downloads at once could both bring the same library.
    one: tokio::sync::Mutex<()>,
}

/// Text as it may stand in an address.
fn encode(text: &str) -> String {
    let mut encoded = String::with_capacity(text.len());
    for byte in text.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => encoded.push(char::from(byte)),
            _ => encoded.push_str(&format!("%{byte:02X}")),
        }
    }
    encoded
}

/// Ids are short words. Anything else could change the address.
fn checked_id(id: &str) -> Result<&str> {
    let fine =
        !id.is_empty() && id.len() <= 64 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_');
    if fine { Ok(id) } else { Err(CoreError::Invalid("Modrinth answered with a project that has no valid id.".into())) }
}

/// Finished versions first, then betas, then alphas.
fn rank(version: &Version) -> u8 {
    match version.version_type.as_str() {
        "release" => 0,
        "beta" => 1,
        _ => 2,
    }
}

/// Whoever has a finished version doesn't want a beta.
fn is_update(new: &Version, old: &Version) -> bool {
    // The dates are all written in the same way, so the later one is also the greater text.
    new.id != old.id && new.date_published > old.date_published && rank(new) <= rank(old)
}

impl Modrinth {
    pub fn new(http: Http, endpoints: Endpoints, downloader: Downloader) -> Self {
        Self { http, endpoints, downloader, is_tidy: AtomicBool::new(false), one: tokio::sync::Mutex::new(()) }
    }

    async fn get<T: serde::de::DeserializeOwned>(&self, path: &str) -> Result<T> {
        if !self.is_tidy.swap(true, Ordering::Relaxed) {
            let folder = self.http.cache_dir().join(CACHE);
            tokio::task::spawn_blocking(move || throw_away_old(&folder));
        }
        let url = format!("{}{path}", self.endpoints.modrinth);
        let cache_name = format!("{CACHE}/{}.json", fsutil::sha1_hex(url.as_bytes()));
        let request = Request { url: &url, cache_name: &cache_name, max_age: FRESH, sha1: None, refresh: false };
        Ok(self.http.get_json(request).await?.data)
    }

    pub async fn search(&self, search: &Search) -> Result<Hits> {
        let mut facets = vec![vec![format!("project_type:{}", project_type(search.kind))]];
        if search.kind == Kind::Mod {
            facets.push(vec!["categories:fabric".to_string()]);
        }
        facets.extend(search.version.iter().map(|version| vec![format!("versions:{version}")]));
        facets.extend(search.category.iter().map(|category| vec![format!("categories:{category}")]));
        let facets = serde_json::to_string(&facets).unwrap_or_default();
        let (text, facets, index) = (encode(search.text.trim()), encode(&facets), search.sort.index());
        self.get(&format!("/search?query={text}&facets={facets}&index={index}&offset={}&limit={PAGE}", search.offset))
            .await
    }

    /// The newest version for this Minecraft: a finished one if there is any.
    async fn newest(&self, kind: Kind, project_id: &str, minecraft: &str) -> Result<Option<Version>> {
        let mut query = format!("game_versions={}", encode(&format!("[\"{minecraft}\"]")));
        if kind == Kind::Mod {
            query.push_str(&format!("&loaders={}", encode("[\"fabric\"]")));
        }
        let mut versions: Vec<Version> =
            self.get(&format!("/project/{}/version?{query}", checked_id(project_id)?)).await?;
        versions.retain(|version| version.files.iter().any(|file| has_ending(kind, file)));
        // They come newest first.
        let finished = versions.iter().position(|version| version.version_type == "release").unwrap_or(0);
        Ok((!versions.is_empty()).then(|| versions.swap_remove(finished)))
    }

    async fn post<T: serde::de::DeserializeOwned>(&self, path: &str, body: &serde_json::Value) -> Result<T> {
        self.http.post_json(&format!("{}{path}", self.endpoints.modrinth), body).await
    }

    /// Finds out which versions the files of an instance are, also those that the player has put there. Modrinth is only
    /// told the checksums. Files that it doesn't know are left out.
    async fn identify(&self, content: &Content<'_>) -> Result<Vec<(Item, String, Version)>> {
        let items = content.list();
        let paths: Vec<_> = items.iter().map(|item| content.path(item.kind, &item.file)).collect();
        let hashes = tokio::task::spawn_blocking(move || {
            paths.into_iter().map(|path| path.ok().and_then(|path| fsutil::sha1_file(&path).ok())).collect::<Vec<_>>()
        });
        let hashes = hashes.await.map_err(|e| CoreError::Invalid(format!("The files can't be read: {e}")))?;
        let files: Vec<(Item, String)> =
            items.into_iter().zip(hashes).filter_map(|(item, hash)| Some((item, hash?))).collect();
        if files.is_empty() {
            return Ok(Vec::new());
        }
        let all: Vec<&String> = files.iter().map(|(_, hash)| hash).collect();
        let body = serde_json::json!({ "hashes": all, "algorithm": "sha1" });
        let known: BTreeMap<String, Version> = self.post("/version_files", &body).await?;

        // Those without a source came without the launcher.
        let strangers: Vec<_> = files
            .iter()
            .filter(|(item, _)| item.source.is_none())
            .filter_map(|(item, hash)| Some((item.kind, item.file.clone(), known.get(hash)?.clone())))
            .collect();
        if !strangers.is_empty() {
            let ids: HashSet<&str> = strangers.iter().map(|(_, _, version)| version.project_id.as_str()).collect();
            let ids = serde_json::to_string(&ids).unwrap_or_default();
            let projects: Vec<Project> = self.get(&format!("/projects?ids={}", encode(&ids))).await?;
            let found = strangers.into_iter().filter_map(|(kind, file, version)| {
                let project = projects.iter().find(|project| project.id == version.project_id)?.clone();
                Some((kind, file, source_of(project, version)))
            });
            content.recognize(found.collect())?;
        }
        let known = |(item, hash): (Item, String)| known.get(&hash).cloned().map(|version| (item, hash, version));
        Ok(files.into_iter().filter_map(known).collect())
    }

    async fn find_updates(&self, content: &Content<'_>, minecraft: &str) -> Result<Vec<(Update, Version)>> {
        let files = self.identify(content).await?;
        let mut updates = Vec::new();
        for kind in Kind::ALL {
            let files: Vec<_> = files.iter().filter(|(item, _, _)| item.kind == kind).collect();
            if files.is_empty() {
                continue;
            }
            let hashes: Vec<&String> = files.iter().map(|(_, hash, _)| hash).collect();
            let mut body = serde_json::json!({ "hashes": hashes, "algorithm": "sha1", "game_versions": [minecraft] });
            if kind == Kind::Mod {
                body["loaders"] = serde_json::json!(["fabric"]);
            }
            let newest: BTreeMap<String, Version> = self.post("/version_files/update", &body).await?;
            for (item, hash, old) in files {
                let Some(mut new) = newest.get(hash).cloned() else { continue };
                if new.id != old.id && rank(&new) > rank(old) {
                    match self.newest(kind, &old.project_id, minecraft).await? {
                        Some(finished) => new = finished,
                        None => continue,
                    }
                }
                if is_update(&new, old) {
                    let update = Update {
                        kind,
                        file: item.file.clone(),
                        name: item.name.clone(),
                        from: old.version_number.clone(),
                        to: new.version_number.clone(),
                    };
                    updates.push((update, new));
                }
            }
        }
        Ok(updates)
    }

    /// What has a newer version for this Minecraft.
    pub async fn updates(&self, content: &Content<'_>, minecraft: &str) -> Result<Vec<Update>> {
        let _one = self.one.lock().await;
        Ok(self.find_updates(content, minecraft).await?.into_iter().map(|(update, _)| update).collect())
    }

    /// Bring files up to date, with the mods that the new versions need. The old ones go into the trash.
    pub async fn update(
        &self,
        content: &Content<'_>,
        minecraft: &str,
        files: &[(Kind, String)],
    ) -> Result<Vec<Update>> {
        let _one = self.one.lock().await;
        let mut done = Vec::new();
        for (update, version) in self.find_updates(content, minecraft).await? {
            if files.iter().any(|(kind, file)| *kind == update.kind && *file == update.file) {
                let project_id = version.project_id.clone();
                self.bring(content, update.kind, &project_id, minecraft, Some(version)).await?;
                done.push(update);
            }
        }
        Ok(done)
    }

    /// Download the newest fitting version of a project into an instance, with the mods it needs. One that is there
    /// already is brought up to date.
    pub async fn install(
        &self,
        content: &Content<'_>,
        kind: Kind,
        project_id: &str,
        minecraft: &str,
    ) -> Result<Installed> {
        let _one = self.one.lock().await;
        // Otherwise a library that the player has put there would come a second time.
        if kind == Kind::Mod
            && content.list().iter().any(|item| item.kind == Kind::Mod && item.source.is_none())
            && let Err(e) = self.identify(content).await
        {
            tracing::warn!("the mods that are there can't be recognized: {e}");
        }
        self.bring(content, kind, project_id, minecraft, None).await
    }

    /// `chosen` is the version, if it isn't simply the newest.
    async fn bring(
        &self,
        content: &Content<'_>,
        kind: Kind,
        project_id: &str,
        minecraft: &str,
        mut chosen: Option<Version>,
    ) -> Result<Installed> {
        let mut wanted: Vec<Wanted> = Vec::new();
        let mut seen = HashSet::from([project_id.to_string()]);
        let mut open: VecDeque<(String, Option<String>)> = VecDeque::from([(project_id.to_string(), None)]);
        // What the mod only calls optional, although nobody could open its settings without it.
        let mut extra: HashSet<String> = HashSet::new();
        // Somebody who threw it away later doesn't get it again with every update.
        let is_new = content.from_project(kind, project_id).is_none();
        let mut first: Option<(String, String)> = None;
        while let Some((project_id, version_id)) = open.pop_front() {
            let project: Project = self.get(&format!("/project/{}", checked_id(&project_id)?)).await?;
            let mut version = match chosen.take() {
                Some(version) => Some(version),
                None => self.newest(kind, &project_id, minecraft).await?,
            };
            // Some mods ask for one certain version. It is only better than the newest if that doesn't exist here.
            if version.is_none()
                && let Some(id) = version_id
            {
                let exact: Version = self.get(&format!("/version/{}", checked_id(&id)?)).await?;
                version = Some(exact).filter(|exact| exact.game_versions.iter().any(|v| v == minecraft));
            }
            if version.is_none() && extra.contains(&project_id) {
                continue;
            }
            let Some(version) = version else {
                let needed = match &first {
                    Some((title, _)) => format!("{title} needs {}, which has no version", project.title),
                    None => format!("{} has no version", project.title),
                };
                return Err(CoreError::Invalid(format!("{needed} for Minecraft {minecraft} yet.")));
            };
            first.get_or_insert_with(|| (project.title.clone(), version.version_number.clone()));
            for dependency in version.dependencies.iter().filter(|_| kind == Kind::Mod) {
                let for_settings = is_new
                    && dependency.dependency_type == "optional"
                    && dependency.project_id.as_deref().is_some_and(problems::is_for_settings);
                if dependency.dependency_type != "required" && !for_settings {
                    continue;
                }
                let id = match (&dependency.project_id, &dependency.version_id) {
                    (Some(id), _) => id.clone(),
                    (None, Some(id)) => self.get::<Version>(&format!("/version/{}", checked_id(id)?)).await?.project_id,
                    // A file from elsewhere. Fabric will say what is missing.
                    (None, None) => continue,
                };
                if !for_settings {
                    extra.remove(&id);
                }
                if seen.insert(id.clone()) {
                    if for_settings {
                        extra.insert(id.clone());
                    }
                    open.push_back((id, dependency.version_id.clone()));
                }
            }
            if seen.len() > MAX_FILES {
                return Err(CoreError::Invalid(format!("{} needs too many other mods.", project.title)));
            }
            let is_first = first.as_ref().is_some_and(|(title, _)| *title == project.title);
            let is_there = content.from_project(kind, &project.id).is_some_and(|(_, has)| {
                // What others need may also be newer than the newest finished version.
                has.version_id == version.id
                    || !is_first && has.published.is_some_and(|published| published >= version.date_published)
            });
            if !is_there {
                wanted.push(self.file_of(content, kind, project, version)?);
            }
        }

        let files = wanted.iter().map(|one| one.remote.clone()).collect();
        let (counters, cancel) = (Arc::<Counters>::default(), CancellationToken::new());
        self.downloader.ensure(files, Check::Full, &counters, &cancel).await?;
        let (title, version) = first.expect("the project itself is the first");
        let unchanged = wanted.is_empty();
        let with = wanted.iter().map(|one| one.source.title.clone()).filter(|name| *name != title).collect();
        for one in wanted {
            content.add(kind, &one.file, one.source)?;
        }
        Ok(Installed { title, version, with, unchanged })
    }

    fn file_of(&self, content: &Content<'_>, kind: Kind, project: Project, version: Version) -> Result<Wanted> {
        let refused = |why: &str| CoreError::Invalid(format!("{} can't be downloaded: {why}.", project.title));
        let mut files: Vec<&VersionFile> = version.files.iter().filter(|file| has_ending(kind, file)).collect();
        files.sort_by_key(|file| !file.primary);
        let file = files.first().ok_or_else(|| refused("it has no file of the right kind"))?;
        if !file.url.starts_with(&format!("{}/", self.endpoints.modrinth_files)) {
            return Err(refused("its file isn't on Modrinth's own server"));
        }
        if file.size > MAX_FILE_BYTES {
            return Err(refused("its file is larger than 1 GB"));
        }
        let path = fsutil::safe_join(&content.folder(kind), &file.filename).filter(|_| !file.filename.contains('/'));
        let path = path.ok_or_else(|| refused("its file has a name that isn't safe"))?;
        let remote = RemoteFile {
            url: file.url.clone(),
            path,
            sha1: file.hashes.sha1.clone(),
            size: Some(file.size),
            executable: false,
        };
        let file = file.filename.clone();
        Ok(Wanted { file, remote, source: source_of(project, version) })
    }
}

fn source_of(project: Project, version: Version) -> Source {
    Source {
        project_id: project.id,
        version_id: version.id,
        version_number: version.version_number,
        title: project.title,
        icon_url: project.icon_url,
        published: Some(version.date_published).filter(|date| !date.is_empty()),
    }
}

fn has_ending(kind: Kind, file: &VersionFile) -> bool {
    file.filename.to_ascii_lowercase().ends_with(kind.ending())
}

fn project_type(kind: Kind) -> &'static str {
    match kind {
        Kind::Mod => "mod",
        Kind::ResourcePack => "resourcepack",
        Kind::Shader => "shader",
    }
}

fn throw_away_old(folder: &std::path::Path) {
    let now = SystemTime::now();
    for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
        let modified = entry.metadata().and_then(|meta| meta.modified()).ok();
        if modified.and_then(|time| now.duration_since(time).ok()).is_some_and(|age| age > KEEP) {
            let _ = std::fs::remove_file(entry.path());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn text_in_an_address_stays_text() {
        assert_eq!(encode("a b&c=[\"ü\"]"), "a%20b%26c%3D%5B%22%C3%BC%22%5D");
        assert!(checked_id("P7dR8mSH").is_ok() && checked_id("fabric-api").is_ok());
        for bad in ["", "a/b", "..", "a?b", "a b"] {
            assert!(checked_id(bad).is_err(), "{bad}");
        }
    }
}
