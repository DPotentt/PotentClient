//! Signing in, installing and playing from start to finish, through the same [`Launcher`] the desktop
//! app uses, against stand-in services on this computer (`tests/fake-services`).

#[cfg(unix)]
mod account_line;
mod accounts;
#[cfg(unix)]
mod client_mod;
#[cfg(unix)]
mod discord;
mod install;
mod instances;
// The pretend game is a shell script. On Windows, `live_launch` starts the real one instead.
#[cfg(unix)]
mod play;
#[cfg(target_os = "linux")]
mod updates;

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use potent_fake_services::{FABRIC, FakeServices, NEWEST, Person};
use potent_launcher_core::auth::MICROSOFT_CLIENT_ID;
use potent_launcher_core::auth::accounts::AccountsView;
use potent_launcher_core::auth::token_store::MemoryStore;
use potent_launcher_core::client_mod::ClientMod;
use potent_launcher_core::endpoints::Endpoints;
use potent_launcher_core::game::{Activity, GameStatus};
use potent_launcher_core::instances::Choices;
use potent_launcher_core::{Launcher, Result};
use potent_shared::paths::DataDir;

/// A pretend mod for the pretend game, which runs it as a script. It answers the launcher once a test
/// puts the answer into the game's folder, and gives up when the game ends.
const CLIENT_MOD: ClientMod = ClientMod {
    version: "0.1.0+26.4.1",
    minecraft: &[NEWEST],
    fabric_loader: FABRIC,
    jar: b"while [ ! -f mod-says.json ]; do kill -0 $PPID || exit; sleep 0.02; done\n\
        mv mod-says.json \"${1%/*}/answer.json\"\n",
};

/// A computer with nothing installed, and the services it can reach.
struct Computer {
    services: FakeServices,
    /// Where the friends server is, if there is one.
    friends: Option<String>,
    data: DataDir,
    keyring: Arc<MemoryStore>,
    _folder: tempfile::TempDir,
}

impl Computer {
    fn new() -> Self {
        Self::with_big_files(300_000)
    }

    fn with_big_files(size: usize) -> Self {
        logs();
        let folder = tempfile::tempdir().unwrap();
        let services = FakeServices::start(MICROSOFT_CLIENT_ID, size);
        Self { services, friends: None, data: DataDir::at(folder.path()), keyring: Arc::default(), _folder: folder }
    }

    /// Open the launcher. Doing it again is like restarting it.
    fn launcher(&self) -> Launcher {
        self.launcher_with(&[CLIENT_MOD])
    }

    fn launcher_with(&self, client_mods: &'static [ClientMod]) -> Launcher {
        let endpoints = Endpoints { friends: self.friends.clone(), ..endpoints(&self.services) };
        Launcher::with_test_servers(self.data.clone(), endpoints, self.keyring.clone(), client_mods).unwrap()
    }

    /// A launcher with a signed-in owner.
    async fn signed_in(&self) -> Launcher {
        let launcher = self.launcher();
        self.sign_in(&launcher, Person::Owner).await.unwrap();
        launcher
    }

    async fn sign_in(&self, launcher: &Launcher, person: Person) -> Result<AccountsView> {
        self.services.sign_in_as(Some(person));
        let page = launcher.start_sign_in().await?;
        let browser = tokio::spawn(browse(page));
        let result = launcher.finish_sign_in().await;
        browser.await.unwrap();
        result
    }

    /// Every file in the data folder, relative to it, except the launcher's cache and logs.
    fn files(&self) -> Vec<PathBuf> {
        let mut files = Vec::new();
        list(self.data.root(), &mut files);
        files.sort();
        files.iter().map(|path| path.strip_prefix(self.data.root()).unwrap().to_path_buf()).collect()
    }
}

fn list(folder: &Path, files: &mut Vec<PathBuf>) {
    for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
        if entry.file_type().unwrap().is_dir() {
            list(&entry.path(), files);
        } else {
            files.push(entry.path());
        }
    }
}

fn endpoints(services: &FakeServices) -> Endpoints {
    Endpoints {
        version_manifest: services.url("/mojang/versions.json"),
        java_runtimes: services.url("/mojang/java.json"),
        assets: services.url("/mojang/assets"),
        fabric_meta: services.url("/fabric/v2"),
        microsoft_authorize: services.url("/microsoft/authorize"),
        microsoft_token: services.url("/microsoft/token"),
        xbox_user: services.url("/xbox/user"),
        xbox_xsts: services.url("/xbox/xsts"),
        minecraft_services: services.url("/minecraft"),
        minecraft_sessions: services.url("/session"),
        textures: services.url("/textures"),
        modrinth: services.url("/modrinth/v2"),
        modrinth_files: services.url("/modrinth/cdn"),
        updates: None,
        friends: None,
        discord: None,
    }
}

/// Open a page the way a browser does, following redirects. Returns what the user ends up seeing.
async fn browse(url: String) -> String {
    let response = reqwest::get(url).await.unwrap();
    let status = response.status();
    assert!(status.is_success(), "HTTP {status}: {}", response.text().await.unwrap());
    response.text().await.unwrap()
}

/// Playing and installing what the settings say, in the folder from before there were instances: most tests are about
/// something else.
trait Usual {
    async fn play(&self) -> Result<()>;
    async fn install_version(&self, version: String) -> Result<()>;
    /// The first instance, made to match the settings.
    async fn usual(&self, version: Option<String>) -> Result<String>;
}

impl Usual for Launcher {
    async fn play(&self) -> Result<()> {
        let id = self.usual(None).await?;
        self.play_instance(&id).await
    }

    async fn install_version(&self, version: String) -> Result<()> {
        let id = self.usual(Some(version)).await?;
        self.install_instance(&id)
    }

    async fn usual(&self, version: Option<String>) -> Result<String> {
        let game = self.settings().await.settings.game;
        let instance = self.instances().into_iter().next().expect("there is one from the start");
        assert_eq!(instance.folder, "default");
        let version = version.or(game.version).unwrap_or(NEWEST.to_string());
        let (loader, client_mod) = (game.loader, game.client_mod);
        self.edit_instance(&instance.id, Choices { version, loader, client_mod, ..instance.choices }).await?;
        Ok(instance.id)
    }
}

/// Wait until the launcher reports a certain state.
async fn wait_for(launcher: &Launcher, wanted: impl FnMut(&GameStatus) -> bool) -> GameStatus {
    let mut status = launcher.watch_game();
    let found = tokio::time::timeout(Duration::from_secs(30), status.wait_for(wanted)).await;
    found.expect("the launcher got there in time").unwrap().clone()
}

/// Wait until the current job is over.
async fn finished(launcher: &Launcher) -> GameStatus {
    wait_for(launcher, |status| status.activity == Activity::Idle).await
}

/// Everything the launcher logs in any of these tests.
fn logs() -> Arc<Mutex<Vec<u8>>> {
    struct Buffer(Arc<Mutex<Vec<u8>>>);
    impl Write for Buffer {
        fn write(&mut self, bytes: &[u8]) -> std::io::Result<usize> {
            self.0.lock().unwrap().extend_from_slice(bytes);
            Ok(bytes.len())
        }
        fn flush(&mut self) -> std::io::Result<()> {
            Ok(())
        }
    }
    static LOGS: OnceLock<Arc<Mutex<Vec<u8>>>> = OnceLock::new();
    let logs = LOGS.get_or_init(|| {
        let logs = Arc::<Mutex<Vec<u8>>>::default();
        let target = Arc::clone(&logs);
        tracing_subscriber::fmt()
            .with_env_filter("potent_launcher_core=trace")
            .with_writer(move || Buffer(Arc::clone(&target)))
            .init();
        logs
    });
    Arc::clone(logs)
}
