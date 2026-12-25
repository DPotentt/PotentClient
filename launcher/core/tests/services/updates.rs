//! Replacing the launcher itself, with a pretend program in place of it.

use std::os::unix::fs::PermissionsExt;
use std::path::PathBuf;

use potent_fake_services::Fault;
use potent_launcher_core::http::{Http, Transport};
use potent_launcher_core::updates::{Next, Package, UpdateSource, Updater};
use potent_release::{describe, make_keys, sign, unlock};

use super::Computer;

const NEW: &str = "the new launcher";

struct Release {
    computer: Computer,
    secret: String,
    source: UpdateSource,
    program: PathBuf,
}

impl Release {
    /// Version 0.2.0 has been published, and this is 0.1.0.
    fn published() -> Self {
        let computer = Computer::new();
        let (secret, key) = make_keys("a password").unwrap();
        let program = computer.data.root().join("app/potent-client");
        std::fs::create_dir_all(program.parent().unwrap()).unwrap();
        std::fs::write(&program, "the old launcher").unwrap();
        std::fs::set_permissions(&program, std::fs::Permissions::from_mode(0o755)).unwrap();
        let source = UpdateSource { address: computer.services.url("/updates/latest.json"), key };
        let release = Self { computer, secret, source, program };
        release.publish("0.2.0", NEW);
        release
    }

    fn publish(&self, version: &str, contents: &str) {
        let file = self.computer.data.root().join("potent-client");
        std::fs::write(&file, contents).unwrap();
        let text = describe(version, "Faster.", &self.computer.services.url("/updates"), &[&file]).unwrap();
        let signature = sign(&unlock(&self.secret, "a password").unwrap(), &text, version).unwrap();
        let services = &self.computer.services;
        services.put("/updates/latest.json", text);
        services.put("/updates/latest.json.minisig", signature);
        services.put("/updates/potent-client", contents);
    }

    fn updater(&self) -> Updater {
        self.updater_from(Some(self.source.clone()))
    }

    fn updater_from(&self, source: Option<UpdateSource>) -> Updater {
        let data = &self.computer.data;
        let http = Http::new(data.cache_dir(), Transport::TestServers).unwrap();
        let client = Transport::TestServers.download_client().unwrap();
        Updater::new(source, http, client, data.updates_dir(), self.program.clone(), "0.1.0")
    }

    fn installed(&self) -> String {
        std::fs::read_to_string(&self.program).unwrap()
    }
}

#[tokio::test]
async fn a_signed_version_takes_the_place_of_the_old_one() {
    let release = Release::published();
    let updater = release.updater();
    let new = updater.check().await.unwrap().unwrap();
    assert_eq!((new.version.as_str(), new.notes.as_str(), new.package), ("0.2.0", "Faster.", Package::Portable));
    assert_eq!(updater.install().await.unwrap(), Next::Restart);
    assert_eq!(release.installed(), NEW);
    assert_eq!(updater.loaded(), NEW.len() as u64);
    assert_eq!(std::fs::metadata(&release.program).unwrap().permissions().mode() & 0o777, 0o755, "it can be started");
    assert_eq!(std::fs::read_dir(release.program.parent().unwrap()).unwrap().count(), 1, "nothing is left over");
}

#[tokio::test]
async fn what_somebody_else_has_signed_is_refused() {
    let release = Release::published();
    let (_, other_key) = make_keys("a password").unwrap();
    let updater = release.updater_from(Some(UpdateSource { key: other_key, ..release.source.clone() }));
    assert!(updater.check().await.unwrap_err().to_string().contains("isn't signed by the makers"));
    assert!(updater.install().await.is_err());
    assert_eq!(release.installed(), "the old launcher");
}

#[tokio::test]
async fn a_changed_announcement_or_download_is_refused() {
    let release = Release::published();
    let updater = release.updater();
    // Somebody has got into the server, but doesn't have the key.
    release.computer.services.put("/updates/potent-client", "a bad launcher!!");
    assert!(updater.install().await.unwrap_err().to_string().contains("checksum"));
    release.computer.services.put("/updates/potent-client", "much longer than what was announced");
    assert!(updater.install().await.is_err());
    release.computer.services.put("/updates/latest.json", r#"{"version":"0.3.0","files":{}}"#);
    assert!(updater.check().await.unwrap_err().to_string().contains("isn't signed"));
    release.computer.services.put("/updates/latest.json.minisig", "no signature at all");
    assert!(updater.check().await.is_err());
    assert_eq!(release.installed(), "the old launcher");
}

#[tokio::test]
async fn older_and_equal_versions_are_not_offered() {
    let release = Release::published();
    for version in ["0.1.0", "0.0.9"] {
        release.publish(version, NEW);
        assert_eq!(release.updater().check().await.unwrap(), None);
        assert!(release.updater().install().await.is_err());
    }
    assert_eq!(release.updater_from(None).check().await.unwrap(), None, "a build without an address asks nobody");
}

#[tokio::test]
async fn a_download_that_breaks_off_changes_nothing() {
    let release = Release::published();
    release.computer.services.fail("/updates/potent-client", Fault::Cut, 1);
    let updater = release.updater();
    assert!(updater.install().await.is_err());
    assert_eq!(release.installed(), "the old launcher");
    assert_eq!(updater.install().await.unwrap(), Next::Restart, "it works the next time");
    assert_eq!(release.installed(), NEW);
}
