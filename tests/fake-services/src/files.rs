//! Mojang's and Fabric's downloads: version files, libraries, assets, Java runtimes. The formats are
//! the real ones; the contents are random bytes.

use std::collections::HashMap;
use std::io::Write;

use serde_json::{Value, json};

use crate::{FABRIC, NEWEST, OLDEST, TOO_OLD};

/// Stands in for the `java` program: notes how it was started, then "plays" until it is asked to
/// close or until `end-with.txt` appears in the game folder with an exit code. Ends by itself after
/// ten minutes. A client mod is run as a shell script, with the path of the launcher's message.
const JAVA: &str = r#"#!/bin/sh
printf '%s\n' "$@" > started-with.txt
printf '%s\n' "$0" > started-by.txt
echo "[Render thread/INFO]: The pretend game has started"
for arg in "$@"; do
  case "$arg" in
    -Dfabric.addMods=*) mod="${arg#*=}" ;;
    -Dpotent.launch=*) launch="${arg#*=}" ;;
  esac
done
[ -n "$mod" ] && sh "$mod" "$launch" &
trap 'echo "[Render thread/INFO]: Saving worlds"; echo saved > saved.txt; exit 143' TERM
tenths=0
while [ ! -f end-with.txt ] && [ "$tenths" -lt 6000 ]; do sleep 0.1; tenths=$((tenths + 1)); done
code=$(cat end-with.txt 2>/dev/null || echo 0)
echo "[Render thread/INFO]: The pretend game ends with code $code"
exit "$code"
"#;

fn sha1(bytes: &[u8]) -> String {
    sha1_smol::Sha1::from(bytes).digest().to_string()
}

/// Random-looking bytes that are the same on every run.
fn bytes(seed: &str, length: usize) -> Vec<u8> {
    let mut state =
        seed.bytes().fold(0x9E37_79B9_7F4A_7C15_u64, |s, b| (s ^ u64::from(b)).wrapping_mul(0x100_0000_01B3)) | 1;
    let next = || {
        state ^= state << 13;
        state ^= state >> 7;
        state ^= state << 17;
        state.to_le_bytes()
    };
    std::iter::repeat_with(next).flatten().take(length).collect()
}

struct Files {
    base: String,
    by_path: HashMap<String, Vec<u8>>,
}

impl Files {
    fn url(&self, path: &str) -> String {
        format!("{}{path}", self.base)
    }

    /// Offer a file and describe it the way Mojang does.
    fn add(&mut self, path: &str, contents: Vec<u8>) -> Value {
        let entry = json!({ "url": self.url(path), "sha1": sha1(&contents), "size": contents.len() });
        self.by_path.insert(path.to_string(), contents);
        entry
    }

    fn add_json(&mut self, path: &str, value: &Value) -> Value {
        self.add(path, serde_json::to_vec_pretty(value).expect("plain JSON"))
    }

    /// A library in Mojang's version file.
    fn library(&mut self, name: &str, size: usize, rules: Value) -> Value {
        let parts: Vec<&str> = name.split(':').collect();
        let classifier = parts.get(3).map(|c| format!("-{c}")).unwrap_or_default();
        let (group, artifact, version) = (parts[0].replace('.', "/"), parts[1], parts[2]);
        let path = format!("{group}/{artifact}/{version}/{artifact}-{version}{classifier}.jar");
        let mut artifact = self.add(&format!("/mojang/libraries/{path}"), bytes(name, size));
        artifact["path"] = path.into();
        let mut library = json!({ "name": name, "downloads": { "artifact": artifact } });
        if !rules.is_null() {
            library["rules"] = rules;
        }
        library
    }

    fn java_runtime(&mut self, component: &str, version: &str, big_file: usize) -> Value {
        let mut file = |name: &str, contents: Vec<u8>, executable: bool| {
            let raw = self.add(&format!("/mojang/java/{component}/{name}"), contents);
            json!({ "type": "file", "executable": executable, "downloads": { "raw": raw } })
        };
        let files = json!({
            "bin": { "type": "directory" },
            "bin/java": file("bin/java", JAVA.into(), true),
            "bin/javaw.exe": file("bin/javaw.exe", b"not a real program".to_vec(), true),
            "legal/java.base": { "type": "directory" },
            "legal/java.base/LICENSE": file("legal/java.base/LICENSE", b"pretend licence\n".to_vec(), false),
            "legal/java.sql": { "type": "directory" },
            "legal/java.sql/LICENSE": { "type": "link", "target": "../java.base/LICENSE" },
            "lib": { "type": "directory" },
            "lib/modules": file("lib/modules", bytes(component, big_file), false),
        });
        let manifest = self.add_json(&format!("/mojang/java/{component}.json"), &json!({ "files": files }));
        json!([{
            "availability": { "group": 1, "progress": 100 },
            "manifest": manifest,
            "version": { "name": version, "released": "2026-11-20T10:00:00+00:00" },
        }])
    }

    /// Everything about one Minecraft version. Returns its entry for the version list.
    fn version(
        &mut self,
        id: &str,
        kind: &str,
        released: &str,
        java: (&str, u32),
        assets: &str,
        big_file: usize,
    ) -> Value {
        let mut jar = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
        let stored = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored);
        jar.start_file("version.json", stored).expect("in memory");
        jar.write_all(json!({ "id": id, "world_version": 5141 }).to_string().as_bytes()).expect("in memory");
        jar.start_file("net/minecraft/client/main/Main.class", stored).expect("in memory");
        jar.write_all(&bytes(id, big_file)).expect("in memory");
        let jar = jar.finish().expect("in memory").into_inner();
        let client = self.add(&format!("/mojang/{id}/client.jar"), jar);

        // Mostly shared between versions, as in reality.
        let mut objects = serde_json::Map::new();
        for i in 0..150 {
            let owner = if i % 10 == 0 { assets } else { "shared" };
            let size = if i == 1 || i == 10 { big_file } else { 200 + i * 7 };
            let contents = bytes(&format!("{owner}-{i}"), size);
            let hash = sha1(&contents);
            objects
                .insert(format!("minecraft/sounds/{owner}/{i}.ogg"), json!({ "hash": hash, "size": contents.len() }));
            self.add(&format!("/mojang/assets/{}/{hash}", &hash[..2]), contents);
        }
        let mut asset_index = self.add_json(&format!("/mojang/indexes/{assets}.json"), &json!({ "objects": objects }));
        asset_index["id"] = assets.into();

        let only = |os: &str| json!([{ "action": "allow", "os": { "name": os } }]);
        let libraries = vec![
            self.library("com.mojang:logging:1.6.11", 4_000, Value::Null),
            self.library("org.ow2.asm:asm:9.6", 5_000, Value::Null),
            self.library(&format!("org.lwjgl:lwjgl:{assets}.0.0"), 9_000, Value::Null),
            self.library(&format!("org.lwjgl:lwjgl:{assets}.0.0:natives-linux"), 7_000, only("linux")),
            self.library(&format!("org.lwjgl:lwjgl:{assets}.0.0:natives-windows"), 7_000, only("windows")),
            self.library(&format!("org.lwjgl:lwjgl:{assets}.0.0:natives-macos"), 7_000, only("osx")),
        ];
        let file = json!({
            "id": id,
            "type": kind,
            "time": released,
            "releaseTime": released,
            "mainClass": "net.minecraft.client.main.Main",
            "assets": assets,
            "assetIndex": asset_index,
            "downloads": { "client": client },
            "javaVersion": { "component": java.0, "majorVersion": java.1 },
            "libraries": libraries,
            "arguments": {
                "game": [
                    "--username", "${auth_player_name}", "--version", "${version_name}",
                    "--gameDir", "${game_directory}", "--assetsDir", "${assets_root}",
                    "--assetIndex", "${assets_index_name}", "--uuid", "${auth_uuid}",
                    "--accessToken", "${auth_access_token}", "--clientId", "${clientid}",
                    "--xuid", "${auth_xuid}", "--versionType", "${version_type}",
                    { "rules": [{ "action": "allow", "features": { "is_demo_user": true } }], "value": "--demo" },
                    {
                        "rules": [{ "action": "allow", "features": { "has_custom_resolution": true } }],
                        "value": ["--width", "${resolution_width}", "--height", "${resolution_height}"],
                    },
                ],
                "jvm": [
                    "-Djava.library.path=${natives_directory}/java",
                    "-Dminecraft.launcher.brand=${launcher_name}",
                    "-cp", "${classpath}",
                ],
            },
        });
        let entry = self.add_json(&format!("/mojang/{id}/{id}.json"), &file);
        json!({
            "id": id, "type": kind, "url": entry["url"], "sha1": entry["sha1"],
            "time": released, "releaseTime": released, "complianceLevel": 1,
        })
    }

    fn fabric(&mut self, games: &[&str], loaders: &[(&str, bool)]) {
        let game_list: Vec<Value> = games.iter().map(|id| json!({ "version": id, "stable": true })).collect();
        self.add_json("/fabric/v2/versions/game", &json!(game_list));
        let loader_list: Vec<Value> = loaders
            .iter()
            .map(|(version, stable)| {
                json!({ "separator": ".", "build": 1, "maven": format!("net.fabricmc:fabric-loader:{version}"),
                        "version": version, "stable": stable })
            })
            .collect();
        self.add_json("/fabric/v2/versions/loader", &json!(loader_list));

        // Newer than Mojang's, so Fabric's copy has to win.
        let asm = bytes("fabric asm", 6_000);
        let (asm_sha1, asm_size) = (sha1(&asm), asm.len());
        self.add("/fabric/maven/org/ow2/asm/asm/9.9/asm-9.9.jar", asm);
        for (loader, _) in loaders {
            let jar = bytes(loader, 20_000);
            let path = format!("/fabric/maven/net/fabricmc/fabric-loader/{loader}/fabric-loader-{loader}.jar");
            self.by_path.insert(format!("{path}.sha1"), sha1(&jar).into_bytes());
            self.add(&path, jar);
            for game in games {
                let maven = self.url("/fabric/maven/");
                let profile = json!({
                    "id": format!("fabric-loader-{loader}-{game}"),
                    "inheritsFrom": game,
                    "type": "release",
                    "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
                    "arguments": { "game": [], "jvm": ["-DFabricMcEmu= net.minecraft.client.main.Main "] },
                    "libraries": [
                        { "name": "org.ow2.asm:asm:9.9", "url": maven, "sha1": asm_sha1, "size": asm_size },
                        // Like the real one, without a checksum.
                        { "name": format!("net.fabricmc:fabric-loader:{loader}"), "url": maven },
                    ],
                });
                self.add_json(&format!("/fabric/v2/versions/loader/{game}/{loader}/profile/json"), &profile);
            }
        }
    }
}

/// Every file by path.
pub fn build(base: &str, big_file: usize) -> HashMap<String, Vec<u8>> {
    let mut files = Files { base: base.to_string(), by_path: HashMap::new() };
    let (java_25, java_21) = (("java-runtime-epsilon", 25), ("java-runtime-delta", 21));
    let versions = [
        files.version("26.5-snapshot-2", "snapshot", "2026-12-21T12:00:00+00:00", java_25, "37", big_file),
        files.version(NEWEST, "release", "2026-12-17T14:34:37+00:00", java_25, "36", big_file),
        files.version(OLDEST, "release", "2025-12-09T12:23:30+00:00", java_21, "29", big_file),
        files.version(TOO_OLD, "release", "2025-10-07T09:17:23+00:00", java_21, "27", 1_000),
    ];
    let latest = json!({ "release": NEWEST, "snapshot": "26.5-snapshot-2" });
    files.add_json("/mojang/versions.json", &json!({ "latest": latest, "versions": versions }));

    let runtimes = json!({
        java_25.0: files.java_runtime(java_25.0, "25.0.5", big_file),
        java_21.0: files.java_runtime(java_21.0, "21.0.12", big_file),
    });
    let platforms = ["linux", "mac-os", "mac-os-arm64", "windows-x64", "windows-arm64"];
    let all: serde_json::Map<String, Value> =
        platforms.iter().map(|platform| (platform.to_string(), runtimes.clone())).collect();
    files.add_json("/mojang/java.json", &all.into());

    files.fabric(&[NEWEST, OLDEST, TOO_OLD], &[("0.21.0-beta.1", false), (FABRIC, true), ("0.19.2", true)]);

    for (name, colors) in [
        ("AlexTester", [[0xE0, 0xA8, 0x7A], [0x8A, 0x4F, 0xFF], [0x2B, 0x20, 0x3D], [0xF2, 0xC2, 0x5C]]),
        ("SamTester", [[0xA8, 0x74, 0x52], [0x2F, 0x9E, 0x8F], [0x1E, 0x2A, 0x3A], [0x2A, 0x1C, 0x14]]),
        ("KimTester", [[0xF0, 0xC8, 0xA0], [0xC8, 0x3C, 0x5A], [0x30, 0x30, 0x34], [0x5A, 0x34, 0x20]]),
    ] {
        files.by_path.insert(format!("/textures/texture/{}", skin_name(name)), skin(colors));
    }
    files.by_path
}

/// Skins are named by a hash.
pub fn skin_name(player: &str) -> String {
    format!("{}{}", sha1(player.as_bytes()), sha1(player.as_bytes()))
}

/// A 64x64 player skin with a simple face, drawn from four colours: skin, shirt, trousers, hair.
fn skin([face, shirt, trousers, hair]: [[u8; 3]; 4]) -> Vec<u8> {
    let mut pixels = vec![[0u8; 4]; 64 * 64];
    let mut fill = |x: usize, y: usize, width: usize, height: usize, [r, g, b]: [u8; 3]| {
        for row in y..y + height {
            for column in x..x + width {
                // A little shading, so edges show.
                let light = 100 - 6 * ((column + row) % 3) as u16;
                let shade = |c: u8| (u16::from(c) * light / 100) as u8;
                pixels[row * 64 + column] = [shade(r), shade(g), shade(b), 255];
            }
        }
    };
    fill(0, 0, 32, 16, face); // Head
    fill(0, 0, 32, 8, hair); // Top of the head
    fill(0, 8, 32, 2, hair); // Fringe, all around
    fill(9, 12, 2, 1, [255, 255, 255]); // Eyes
    fill(13, 12, 2, 1, [255, 255, 255]);
    fill(10, 12, 1, 1, [40, 40, 60]);
    fill(13, 12, 1, 1, [40, 40, 60]);
    fill(16, 16, 24, 16, shirt); // Body
    fill(40, 16, 16, 16, shirt); // Right arm
    fill(40, 26, 16, 6, face);
    fill(32, 48, 16, 16, shirt); // Left arm
    fill(32, 58, 16, 6, face);
    fill(0, 16, 16, 16, trousers); // Right leg
    fill(16, 48, 16, 16, trousers); // Left leg
    png(64, 64, &pixels)
}

/// A PNG file with uncompressed contents.
fn png(width: u32, height: u32, pixels: &[[u8; 4]]) -> Vec<u8> {
    let mut raw = Vec::new();
    for row in pixels.chunks(width as usize) {
        raw.push(0); // No filter
        raw.extend(row.iter().flatten());
    }
    // A zlib stream of one stored block, which is enough for a skin (16 KB).
    let length = u16::try_from(raw.len()).expect("a small picture");
    let mut data = vec![0x78, 0x01, 0x01];
    data.extend(length.to_le_bytes());
    data.extend((!length).to_le_bytes());
    let (mut a, mut b) = (1u32, 0u32);
    for byte in &raw {
        a = (a + u32::from(*byte)) % 65_521;
        b = (b + a) % 65_521;
    }
    data.extend(raw);
    data.extend((b << 16 | a).to_be_bytes());

    let mut header = Vec::new();
    header.extend(width.to_be_bytes());
    header.extend(height.to_be_bytes());
    header.extend([8, 6, 0, 0, 0]); // 8 bits per channel, RGBA
    let mut file = b"\x89PNG\r\n\x1a\n".to_vec();
    for (name, contents) in [(b"IHDR", header), (b"IDAT", data), (b"IEND", Vec::new())] {
        file.extend((contents.len() as u32).to_be_bytes());
        let checked = [name.as_slice(), &contents].concat();
        file.extend(&checked);
        file.extend(crc32(&checked).to_be_bytes());
    }
    file
}

fn crc32(bytes: &[u8]) -> u32 {
    !bytes.iter().fold(u32::MAX, |crc, byte| {
        (0..8).fold(crc ^ u32::from(*byte), |crc, _| if crc & 1 == 1 { crc >> 1 ^ 0xEDB8_8320 } else { crc >> 1 })
    })
}
