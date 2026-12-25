//! A few made-up projects behind Modrinth's API. Its answers have the real form; the files are small archives.

use std::io::Write;

use serde_json::{Value, json};

use crate::http::{Reply, Request};
use crate::{NEWEST, OLDEST};

struct Project {
    id: &'static str,
    kind: &'static str,
    title: &'static str,
    description: &'static str,
    category: &'static str,
    downloads: u64,
    /// Number, type, Minecraft version and required projects, the newest first. A question mark is before optional ones.
    versions: &'static [(&'static str, &'static str, &'static str, &'static [&'static str])],
}

const PROJECTS: &[Project] = &[
    Project {
        id: "minimap1",
        kind: "mod",
        title: "Tiny Minimap",
        description: "A small map in the corner that shows where you are.",
        category: "utility",
        downloads: 5_400_000,
        versions: &[
            ("2.1-beta", "beta", NEWEST, &["library1"]),
            ("2.0", "release", NEWEST, &["library1"]),
            ("1.9", "release", NEWEST, &[]),
            ("1.0", "release", OLDEST, &[]),
        ],
    },
    Project {
        id: "library1",
        kind: "mod",
        title: "Common Library",
        description: "Parts that other mods need.",
        category: "library",
        downloads: 48_000_000,
        // It needs itself in a circle, as some real ones do.
        versions: &[("5.3", "release", NEWEST, &["library2"]), ("5.2-beta", "beta", NEWEST, &[])],
    },
    Project {
        id: "library2",
        kind: "mod",
        title: "Library Core",
        description: "Parts that other libraries need.",
        category: "library",
        downloads: 39_000_000,
        versions: &[("0.9", "release", NEWEST, &["library1"])],
    },
    Project {
        id: "oldonly1",
        kind: "mod",
        title: "Only For The Old",
        description: "Nobody has brought this one up to date.",
        category: "utility",
        downloads: 900,
        versions: &[("1.0", "release", OLDEST, &[])],
    },
    Project {
        id: "lonely01",
        kind: "mod",
        title: "Lonely",
        description: "It needs a mod that doesn't exist for this version.",
        category: "utility",
        downloads: 12,
        versions: &[("1.0", "release", NEWEST, &["oldonly1"])],
    },
    Project {
        id: "escape01",
        kind: "mod",
        title: "Escape",
        description: "Its file wants to go somewhere else.",
        category: "utility",
        downloads: 1,
        versions: &[("../../../evil", "release", NEWEST, &[])],
    },
    Project {
        id: "elsewhere",
        kind: "mod",
        title: "Elsewhere",
        description: "Its file is on another server.",
        category: "utility",
        downloads: 2,
        versions: &[("1.0", "release", NEWEST, &[])],
    },
    // The id of the real one: the launcher knows that others need it to show their settings.
    Project {
        id: "9s6osm5g",
        kind: "mod",
        title: "Cloth Config API",
        description: "Shows the settings of other mods.",
        category: "library",
        downloads: 30,
        versions: &[("26.4", "release", NEWEST, &[])],
    },
    Project {
        id: "1eAoo2KR",
        kind: "mod",
        title: "YetAnotherConfigLib",
        description: "It has no version for the newest Minecraft.",
        category: "library",
        downloads: 20,
        versions: &[("3.8", "release", OLDEST, &[])],
    },
    Project {
        id: "options1",
        kind: "mod",
        title: "Many Options",
        description: "It has settings.",
        category: "utility",
        downloads: 10,
        versions: &[("1.0", "release", NEWEST, &["?9s6osm5g", "?1eAoo2KR"])],
    },
    Project {
        id: "stones01",
        kind: "resourcepack",
        title: "Soft Stones",
        description: "Calmer stone, dirt and wood.",
        category: "simplistic",
        downloads: 730_000,
        versions: &[("3", "release", NEWEST, &[])],
    },
    Project {
        id: "sunny001",
        kind: "shader",
        title: "Sunny Days",
        description: "Long shadows and warm light.",
        category: "realistic",
        downloads: 2_100_000,
        versions: &[("r7", "release", NEWEST, &[])],
    },
];

pub struct Modrinth {
    base: String,
}

fn version_id(project: &Project, number: &str) -> String {
    format!("{}-{}", project.id, number.replace(['.', '/'], "_"))
}

fn file_name(project: &Project, number: &str) -> String {
    let ending = if project.kind == "mod" { "jar" } else { "zip" };
    format!("{}-{number}.{ending}", project.id)
}

fn contents(project: &Project, number: &str) -> Vec<u8> {
    let (entry, about) = match project.kind {
        "mod" => (
            "fabric.mod.json",
            json!({ "id": project.id, "name": project.title, "version": number, "description": project.description }),
        ),
        _ => ("pack.mcmeta", json!({ "pack": { "description": project.description, "pack_format": 1 } })),
    };
    let mut zip = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
    zip.start_file(entry, zip::write::SimpleFileOptions::default()).expect("in memory");
    zip.write_all(about.to_string().as_bytes()).expect("in memory");
    zip.finish().expect("in memory").into_inner()
}

fn about(project: &Project) -> Value {
    json!({
        "id": project.id, "slug": project.id, "title": project.title, "icon_url": null, "project_type": project.kind
    })
}

fn checksum(file: &[u8]) -> String {
    sha1_smol::Sha1::from(file).digest().to_string()
}

/// The file of one version, for tests that put it somewhere themselves.
pub fn file(project: &str, number: &str) -> Vec<u8> {
    contents(PROJECTS.iter().find(|one| one.id == project).expect("a project of this server"), number)
}

impl Modrinth {
    pub fn new(base: &str) -> Self {
        Self { base: base.to_string() }
    }

    pub fn answer(&self, request: &Request) -> Option<Reply> {
        let path = request.path.strip_prefix("/modrinth/")?;
        if request.method == "POST" {
            return self.by_checksum(path, &request.json());
        }
        let parts: Vec<&str> = path.split('/').collect();
        let find = |id: &str| PROJECTS.iter().find(|project| project.id == id);
        match parts.as_slice() {
            ["v2", "search"] => Some(Reply::json(200, &self.search(request))),
            ["v2", "project", id] => Some(Reply::json(200, &about(find(id)?))),
            ["v2", "projects"] => {
                let ids: Vec<String> = serde_json::from_str(request.query().get("ids")?).ok()?;
                Some(Reply::json(200, &ids.iter().filter_map(|id| find(id)).map(about).collect::<Value>()))
            }
            ["v2", "project", id, "version"] => {
                let query = request.query();
                let wanted = query.get("game_versions").cloned().unwrap_or_default();
                let project = find(id)?;
                let versions = project.versions.iter().filter(|version| wanted.contains(&format!("\"{}\"", version.2)));
                Some(Reply::json(200, &versions.map(|version| self.version(project, version)).collect::<Value>()))
            }
            ["v2", "version", id] => PROJECTS.iter().find_map(|project| {
                let version = project.versions.iter().find(|version| version_id(project, version.0) == *id)?;
                Some(Reply::json(200, &self.version(project, version)))
            }),
            ["cdn", id, name] => {
                let project = find(id)?;
                let version = project.versions.iter().find(|version| file_name(project, version.0) == *name)?;
                Some(Reply::file(contents(project, version.0)))
            }
            _ => None,
        }
    }

    /// What files are, and what is newer. Like the real one, it doesn't care whether a newer one is a beta.
    fn by_checksum(&self, path: &str, question: &Value) -> Option<Reply> {
        let mut answer = serde_json::Map::new();
        for hash in question["hashes"].as_array()?.iter().filter_map(Value::as_str) {
            let found = PROJECTS.iter().find_map(|project| {
                project.versions.iter().find(|v| checksum(&contents(project, v.0)) == hash).map(|v| (project, v))
            });
            let version = match (found, path) {
                (Some((project, version)), "v2/version_files") => self.version(project, version),
                (Some((project, _)), "v2/version_files/update") => {
                    let wanted = question["game_versions"].as_array()?;
                    let Some(newest) = project.versions.iter().find(|v| wanted.contains(&json!(v.2))) else { continue };
                    self.version(project, newest)
                }
                _ => continue,
            };
            answer.insert(hash.to_string(), version);
        }
        Some(Reply::json(200, &Value::Object(answer)))
    }

    fn version(&self, project: &Project, (number, kind, minecraft, needs): &(&str, &str, &str, &[&str])) -> Value {
        let file = contents(project, number);
        let age = project.versions.iter().position(|version| version.0 == *number).unwrap_or(0);
        let name = file_name(project, number);
        let server = if project.id == "elsewhere" { "http://127.0.0.1:9/files" } else { "" };
        let url = match server {
            "" => format!("{}/modrinth/cdn/{}/{name}", self.base, project.id),
            other => format!("{other}/{name}"),
        };
        let needs: Vec<Value> = needs
            .iter()
            .map(|id| {
                let kind = if id.starts_with('?') { "optional" } else { "required" };
                json!({ "version_id": null, "project_id": id.trim_start_matches('?'), "file_name": null, "dependency_type": kind })
            })
            .chain([json!({ "version_id": null, "project_id": "oldonly1", "file_name": null, "dependency_type": "optional" })])
            .collect();
        json!({
            "id": version_id(project, number), "project_id": project.id, "name": number, "version_number": number,
            "version_type": kind, "date_published": format!("2026-12-{:02}T08:00:00.123456Z", 20 - age), "game_versions": [minecraft], "loaders": ["fabric"], "dependencies": needs,
            "files": [{
                "hashes": { "sha1": checksum(&file), "sha512": "" },
                "url": url, "filename": name, "primary": true, "size": file.len()
            }]
        })
    }

    fn search(&self, request: &Request) -> Value {
        let query = request.query();
        let get = |name: &str| query.get(name).cloned().unwrap_or_default();
        let facets: Vec<Vec<String>> = serde_json::from_str(&get("facets")).unwrap_or_default();
        let text = get("query").to_lowercase();
        let mut found: Vec<&Project> = PROJECTS
            .iter()
            .filter(|project| project.title.to_lowercase().contains(&text))
            .filter(|project| {
                facets.iter().all(|any| {
                    any.iter().any(|facet| match facet.split_once(':') {
                        Some(("project_type", kind)) => kind == project.kind,
                        Some(("versions", version)) => project.versions.iter().any(|v| v.2 == version),
                        Some(("categories", category)) => category == "fabric" || category == project.category,
                        _ => false,
                    })
                })
            })
            .collect();
        found.sort_by_key(|project| std::cmp::Reverse(project.downloads));
        let offset = get("offset").parse().unwrap_or(0);
        let limit = get("limit").parse().unwrap_or(10);
        let hits: Vec<Value> = found
            .iter()
            .skip(offset)
            .take(limit)
            .map(|project| {
                json!({
                    "project_id": project.id, "slug": project.id, "title": project.title,
                    "description": project.description, "author": "somebody", "icon_url": null,
                    "downloads": project.downloads, "follows": project.downloads / 900,
                    "date_modified": "2026-12-22T14:27:32.620610Z", "display_categories": [project.category]
                })
            })
            .collect();
        json!({ "hits": hits, "offset": offset, "limit": limit, "total_hits": found.len() })
    }
}
