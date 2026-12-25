//! Makes the file that tells launchers about a new version, and signs it. See `launcher/core/src/updates.rs` for who reads it.

use std::collections::BTreeMap;
use std::io::Cursor;
use std::path::Path;

use minisign::{KeyPair, PublicKey, SecretKey, SecretKeyBox};
use potent_launcher_core::updates::{Release, ReleaseFile, hex};
use sha2::{Digest, Sha256};

type Failure = Box<dyn std::error::Error>;

/// A new pair of keys as text: the secret one, and the public one as the launcher needs it. The secret one is locked with the
/// password.
pub fn make_keys(password: &str) -> Result<(String, String), Failure> {
    let pair = KeyPair::generate_encrypted_keypair(Some(password.to_string()))?;
    let secret = pair.sk.to_box(Some("Potent Client, secret key for updates. Never publish it"))?.to_string();
    Ok((secret, pair.pk.to_base64()))
}

pub fn unlock(secret: &str, password: &str) -> Result<SecretKey, Failure> {
    Ok(SecretKeyBox::from_string(secret)?.into_secret_key(Some(password.to_string()))?)
}

/// Which package a file is, by its name.
pub fn package_of(file: &str) -> Option<&'static str> {
    match file {
        _ if file.ends_with(".deb") => Some("linux-x86_64-deb"),
        _ if file.ends_with(".exe") => Some("windows-x86_64-setup"),
        _ if !file.contains('.') => Some("linux-x86_64-portable"),
        _ => None,
    }
}

/// `latest.json` for these files, which will lie at `address`.
pub fn describe(version: &str, notes: &str, address: &str, files: &[&Path]) -> Result<String, Failure> {
    let mut release = Release { version: version.to_string(), notes: notes.to_string(), files: BTreeMap::new() };
    for file in files {
        let name = file.file_name().and_then(|name| name.to_str()).ok_or("a file without a name")?;
        let package =
            package_of(name).ok_or_else(|| format!("{name} is neither a .deb, an .exe nor the bare program"))?;
        let bytes = std::fs::read(file).map_err(|e| format!("{}: {e}", file.display()))?;
        let url = format!("{}/{}", address.trim_end_matches('/'), name.replace(' ', "%20"));
        let described = ReleaseFile { url, size: bytes.len() as u64, sha256: hex(&Sha256::digest(&bytes)) };
        if release.files.insert(package.to_string(), described).is_some() {
            return Err(format!("two files for {package}").into());
        }
    }
    Ok(serde_json::to_string_pretty(&release)?)
}

/// The signature, as it lies next to the file.
pub fn sign(secret: &SecretKey, text: &str, version: &str) -> Result<String, Failure> {
    let comment = format!("Potent Client {version}");
    let public = PublicKey::from_secret_key(secret)?;
    Ok(minisign::sign(Some(&public), secret, Cursor::new(text), Some(&comment), Some(&comment))?.into_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn describes_and_signs() {
        let folder = tempfile::tempdir().unwrap();
        let program = folder.path().join("potent-client");
        let deb = folder.path().join("Potent Client_0.2.0_amd64.deb");
        std::fs::write(&program, "abc").unwrap();
        std::fs::write(&deb, "package").unwrap();
        let text = describe("0.2.0", "New", "https://example.org/v0.2.0/", &[&program, &deb]).unwrap();
        let release: Release = serde_json::from_str(&text).unwrap();
        assert_eq!(release.files.len(), 2);
        assert_eq!(release.files["linux-x86_64-deb"].url, "https://example.org/v0.2.0/Potent%20Client_0.2.0_amd64.deb");
        let bare = &release.files["linux-x86_64-portable"];
        assert_eq!((bare.size, &bare.sha256[..8]), (3, "ba7816bf"));
        assert!(describe("0.2.0", "", "https://example.org", &[&program, &program]).is_err());

        let (secret, _) = make_keys("a password").unwrap();
        assert!(unlock(&secret, "another one").is_err());
        let signature = sign(&unlock(&secret, "a password").unwrap(), &text, "0.2.0").unwrap();
        assert!(signature.contains("trusted comment: Potent Client 0.2.0"));
    }
}
