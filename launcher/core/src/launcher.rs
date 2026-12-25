//! The launcher facade: one object the UI shell holds and calls.

use std::path::{Path, PathBuf};
use std::pin::Pin;
use std::sync::{Arc, Mutex};

use potent_shared::friends::Action;
use potent_shared::paths::DataDir;
use potent_shared::plus::{PlusAction, PlusDone};
use potent_shared::settings::{
    Background, Issue, LauncherSettings, Loader, Preset, RECOMMENDED_JVM_ARGS, SCHEMA_VERSION, Settings,
    recommended_max_memory_mb,
};
use serde::{Deserialize, Serialize};
use tokio::sync::watch;

use crate::account_line::{AccountEvents, AccountLine};
use crate::auth::accounts::{Accounts, AccountsView};
use crate::auth::problem::AccountProblem;
use crate::auth::token_store::{SystemKeyring, TokenStore};
use crate::client_mod::{self, ClientMod};
use crate::content::{Content, Item, Kind};
use crate::discord;
use crate::downloads::Check;
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fabric_version;
use crate::friends::{Chat, Friends, FriendsView};
use crate::game::{Activity, Game, GameStatus, PlayOptions};
use crate::game_log::{self, LogFile, LogPart};
use crate::gpu::{self, GpuReport};
use crate::http::{Fetched, Http, Transport};
use crate::install::{FabricChoice, InstallOptions, InstallRecord, Installer};
use crate::instances::{self, Choices, Instance, Instances};
use crate::java::{self, JavaInstall};
use crate::launch::Player;
use crate::modrinth::{Hits, Installed, Modrinth, Search, Update};
use crate::modules::{ModuleChange, Modules, ModulesView, WishDone};
use crate::news::{self, NewsItem, PatchNote};
use crate::plus::{Place, Plus, PlusView};
use crate::problems::{self, Problem};
use crate::report::{self, Facts, Private};
use crate::settings_store::SettingsStore;
use crate::storage::{self, Storage};
use crate::system::{self, SystemInfo};
use crate::updates::{NewVersion, Next, Updater};
use crate::versions::{self, VersionCatalog, VersionDetails};

pub struct Launcher {
    data: DataDir,
    http: Http,
    endpoints: Endpoints,
    accounts: Arc<Accounts>,
    friends: Arc<Friends>,
    plus: Arc<Plus>,
    modules: Arc<Modules>,
    /// Lets the running game switch them, and show the friends.
    account_line: Arc<AccountLine>,
    game: Arc<Game>,
    instances: Arc<Instances>,
    modrinth: Modrinth,
    updater: Updater,
    /// Why the launcher stopped the last time, until the player has seen it.
    launcher_crash: Mutex<Option<String>>,
    store: SettingsStore,
    /// The running game follows them too.
    settings: watch::Sender<Settings>,
    client_mods: &'static [ClientMod],
    notice: Mutex<Option<String>>,
    total_memory_mb: Option<u64>,
    gpu: tokio::sync::Mutex<Option<GpuReport>>,
}

/// Settings plus the values the settings screen needs to explain them.
#[derive(Debug, Clone, Serialize)]
pub struct SettingsView {
    pub settings: Settings,
    /// A message about the settings file (for example, that it was corrupt and was reset).
    pub notice: Option<String>,
    pub total_memory_mb: Option<u64>,
    pub recommended_memory_mb: u32,
    pub effective_memory_mb: u32,
    pub recommended_jvm_args: Vec<String>,
}

/// Result of checking settings without saving them.
#[derive(Debug, Clone, Serialize)]
pub struct SettingsCheck {
    pub issues: Vec<Issue>,
    /// The preset these values match, or `custom`.
    pub preset: Preset,
    pub effective_memory_mb: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct AppInfo {
    pub launcher_version: String,
    pub data_dir: String,
    /// The client mod in this launcher. `None` in a build without it.
    pub client_mod: Option<ClientModInfo>,
    /// Current development stage.
    pub stage: u32,
    /// Whether this build knows where newer ones are announced.
    pub updates: bool,
    /// Whether this build can show the game on Discord.
    pub discord: bool,
    /// It had to stop itself the last time.
    pub crashed_before: bool,
    /// A developer build that can start Minecraft's free demo without an account.
    pub demo: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct ClientModInfo {
    pub version: String,
    /// The Minecraft versions it works in.
    pub minecraft: Vec<String>,
}

/// Folders the interface can open in the file manager.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Folder {
    Data,
    /// Worlds, screenshots and options of an instance.
    Game,
    /// Its Fabric mods.
    Mods,
    ResourcePacks,
    Shaders,
    GameLogs,
}

/// Files about the last game that the interface can open.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GameFile {
    /// What the game printed.
    Log,
    CrashReport,
}

type PlayerFuture = Pin<Box<dyn Future<Output = Result<Player>> + Send>>;

impl Launcher {
    pub fn new(data: DataDir) -> Result<Self> {
        let program = std::env::current_exe().unwrap_or_default();
        let keyring = Arc::new(SystemKeyring);
        Self::build(data, Endpoints::default(), Transport::HttpsOnly, keyring, client_mod::BUNDLED, program)
    }

    /// A launcher that talks to stand-in servers on this computer.
    #[cfg(feature = "test-servers")]
    pub fn with_test_servers(
        data: DataDir,
        endpoints: Endpoints,
        keyring: Arc<dyn TokenStore>,
        client_mods: &'static [ClientMod],
    ) -> Result<Self> {
        // Updating replaces a pretend launcher.
        let program = data.root().join("app/potent-client");
        Self::build(data, endpoints, Transport::TestServers, keyring, client_mods, program)
    }

    fn build(
        data: DataDir,
        endpoints: Endpoints,
        transport: Transport,
        keyring: Arc<dyn TokenStore>,
        client_mods: &'static [ClientMod],
        program: PathBuf,
    ) -> Result<Self> {
        data.ensure().map_err(|e| CoreError::io(data.root(), e))?;
        let http = Http::new(data.cache_dir(), transport)?;
        let account_client = transport.account_client()?;
        let friends_keyring = Arc::clone(&keyring);
        let plus_keyring = Arc::clone(&keyring);
        let accounts = Arc::new(Accounts::load(data.accounts_file(), account_client, endpoints.clone(), keyring));
        let friends = Arc::new(Friends::new(&endpoints, transport, Arc::clone(&accounts), friends_keyring)?);
        let plus = Plus::new(&endpoints, transport, http.clone(), data.clone(), Arc::clone(&accounts), plus_keyring)?;
        let plus = Arc::new(plus);
        let modules = Arc::new(Modules::new(data.clone(), Arc::clone(&plus)));
        let account_line = Arc::new(AccountLine::new(Arc::clone(&accounts), Arc::clone(&friends), Arc::clone(&plus))?);
        let installer = Installer::new(data.clone(), http.clone(), endpoints.clone(), transport.download_client()?);
        let store = SettingsStore::new(data.settings_file());
        let mut loaded = store.load();
        if loaded.saved_as < SCHEMA_VERSION {
            let notice = move_on(&mut loaded.settings, loaded.saved_as, client_mods);
            // Saved at once, so that the player's next choice isn't changed again.
            match store.save(&loaded.settings) {
                Ok(()) => loaded.notice = notice.or(loaded.notice),
                Err(e) => tracing::warn!("the settings of an older launcher could not be saved: {e}"),
            }
        }
        if let Some(notice) = &loaded.notice {
            tracing::warn!("{notice}");
        }
        installer.downloader().set_parallel(loaded.settings.launcher.parallel_downloads);
        let first = || instances::first(&installer.installed(), &loaded.settings, client_mods);
        let (instances, notice) = Instances::load(data.clone(), first);
        let instances = Arc::new(instances);
        loaded.notice = notice.or(loaded.notice);
        let modrinth = Modrinth::new(http.clone(), endpoints.clone(), installer.downloader().clone());
        let updater = Updater::new(
            endpoints.updates.clone(),
            http.clone(),
            transport.download_client()?,
            data.updates_dir(),
            program,
            potent_shared::VERSION,
        );
        let settings = watch::Sender::new(loaded.settings);
        let total_memory_mb = system::total_memory_mb();
        Ok(Self {
            total_memory_mb,
            accounts,
            friends,
            plus,
            modules,
            game: Game::new(
                data.clone(),
                installer,
                settings.subscribe(),
                total_memory_mb,
                Arc::clone(&account_line),
                Arc::clone(&instances),
            ),
            instances,
            modrinth,
            updater,
            launcher_crash: Mutex::new(take_launcher_crash(&data)),
            account_line,
            data,
            http,
            endpoints,
            store,
            settings,
            client_mods,
            notice: Mutex::new(loaded.notice),
            gpu: tokio::sync::Mutex::new(None),
        })
    }

    pub fn data_dir(&self) -> &DataDir {
        &self.data
    }

    pub fn app_info(&self) -> AppInfo {
        AppInfo {
            launcher_version: potent_shared::VERSION.to_string(),
            data_dir: self.data.root().display().to_string(),
            client_mod: self.client_mods.last().map(|newest| ClientModInfo {
                version: newest.version.to_string(),
                minecraft: self.client_mods.iter().flat_map(|part| part.minecraft).map(|v| v.to_string()).collect(),
            }),
            stage: 10,
            updates: self.updater.is_possible(),
            discord: self.endpoints.discord.is_some(),
            crashed_before: self.launcher_crash().is_some(),
            demo: cfg!(feature = "demo"),
        }
    }

    fn view(&self, settings: Settings, notice: Option<String>) -> SettingsView {
        SettingsView {
            effective_memory_mb: settings.effective_max_memory_mb(self.total_memory_mb),
            settings,
            notice,
            total_memory_mb: self.total_memory_mb,
            recommended_memory_mb: recommended_max_memory_mb(self.total_memory_mb),
            recommended_jvm_args: RECOMMENDED_JVM_ARGS.iter().map(|a| a.to_string()).collect(),
        }
    }

    fn notice(&self) -> Option<String> {
        self.notice.lock().map(|n| n.clone()).unwrap_or(None)
    }

    pub async fn settings(&self) -> SettingsView {
        self.view(self.settings.borrow().clone(), self.notice())
    }

    pub fn launcher_settings(&self) -> LauncherSettings {
        self.settings.borrow().launcher.clone()
    }

    pub fn validate(&self, settings: &Settings) -> Vec<Issue> {
        settings.validate(self.total_memory_mb)
    }

    /// Check settings for the settings screen: problems, matching preset and resulting heap size.
    pub fn check(&self, settings: &Settings) -> SettingsCheck {
        SettingsCheck {
            issues: self.validate(settings),
            preset: settings.matching_preset(),
            effective_memory_mb: settings.effective_max_memory_mb(self.total_memory_mb),
        }
    }

    /// Validate and save, and tell the client mod in the running game. The preset label is recomputed
    /// from the values, so it is always accurate.
    pub async fn save_settings(&self, mut settings: Settings) -> Result<SettingsView> {
        let issues = self.validate(&settings);
        if !issues.is_empty() {
            let messages: Vec<&str> = issues.iter().map(|i| i.message.as_str()).collect();
            return Err(CoreError::Invalid(messages.join(" ")));
        }
        settings.preset = settings.matching_preset();
        let store = self.store.clone();
        let to_save = settings.clone();
        tokio::task::spawn_blocking(move || store.save(&to_save))
            .await
            .map_err(|e| CoreError::Invalid(format!("Saving settings failed: {e}")))??;
        self.game.installer().downloader().set_parallel(settings.launcher.parallel_downloads);
        self.settings.send_replace(settings.clone());
        // Another launcher may have started the game that should hear about it.
        self.game.find_running();
        if let Ok(mut notice) = self.notice.lock() {
            *notice = None;
        }
        Ok(self.view(settings, None))
    }

    pub async fn reset_settings(&self) -> Result<SettingsView> {
        self.save_settings(Settings::default()).await
    }

    /// Return `settings` with a preset's values applied. Does not save.
    pub fn with_preset(&self, mut settings: Settings, preset: Preset) -> Settings {
        settings.apply_preset(preset);
        settings
    }

    pub async fn versions(&self, refresh: bool) -> Result<VersionCatalog> {
        versions::catalog(&self.http, &self.endpoints, refresh).await
    }

    pub async fn version_details(&self, id: &str) -> Result<VersionDetails> {
        versions::details(&self.http, &self.endpoints, id).await
    }

    pub fn accounts(&self) -> AccountsView {
        self.accounts.view()
    }

    /// Start a sign-in and return the page to open in the browser. Then call [`Self::finish_sign_in`].
    pub async fn start_sign_in(&self) -> Result<String> {
        self.accounts.start_sign_in().await
    }

    /// Wait until the user has signed in on the page.
    pub async fn finish_sign_in(&self) -> Result<AccountsView> {
        self.accounts.finish_sign_in().await
    }

    pub fn cancel_sign_in(&self) {
        self.accounts.cancel_sign_in();
    }

    pub fn select_account(&self, id: &str) -> Result<AccountsView> {
        self.accounts.select(id)
    }

    pub async fn sign_out(&self, id: &str) -> Result<AccountsView> {
        self.friends.forget(id).await;
        self.plus.forget(id).await;
        self.accounts.sign_out(id).await
    }

    /// Follow what the running game does with the accounts.
    pub fn watch_accounts(&self) -> AccountEvents {
        self.account_line.watch()
    }

    /// An account's skin as a `data:` address.
    pub async fn account_skin(&self, id: &str) -> Result<Option<String>> {
        self.accounts.skin(&self.http, id).await
    }

    /// Connect to the friends server whenever the player wants that. For the start of the launcher; it needs the
    /// async runtime.
    pub fn start_friends(&self) {
        tokio::spawn(Arc::clone(&self.friends).run(self.settings.subscribe(), self.game.watch()));
    }

    /// Show every game on the player's Discord profile, unless they don't want that. For the start of the launcher.
    pub fn start_discord(&self) {
        if let Some(discord) = self.endpoints.discord.clone() {
            tokio::spawn(discord::run(discord, self.settings.subscribe(), self.game.watch()));
        }
    }

    /// Follow who has Potent+. For the start of the launcher; it needs the async runtime.
    pub fn start_plus(&self) {
        tokio::spawn(Arc::clone(&self.plus).run());
        tokio::spawn(Arc::clone(&self.modules).run());
    }

    pub fn modules(&self) -> ModulesView {
        self.modules.view()
    }

    pub fn watch_modules(&self) -> watch::Receiver<ModulesView> {
        self.modules.watch()
    }

    /// Ask our server how many wishes the player has left. The answer is in [`Self::modules`].
    pub async fn check_modules(&self) -> Result<()> {
        self.modules.check().await
    }

    /// Have a module made, or changed if `id` is one.
    pub async fn wish_module(&self, text: String, id: Option<String>) -> Result<WishDone> {
        self.modules.wish(text, id).await
    }

    pub async fn change_module(&self, id: String, change: ModuleChange) -> Result<()> {
        match change {
            ModuleChange::Switch { on } => self.modules.switch(id, on).await,
            ModuleChange::Set { option, value } => self.modules.set(id, option, value).await,
            ModuleChange::Undo => self.modules.undo(id).await,
            ModuleChange::Delete => self.modules.delete(id).await,
        }
    }

    pub fn plus(&self) -> PlusView {
        self.plus.view()
    }

    pub fn watch_plus(&self) -> watch::Receiver<PlusView> {
        self.plus.watch()
    }

    /// Ask our server how things are for the player. The answer is in [`Self::plus`].
    pub async fn check_plus(&self, sign_in: bool) -> Result<()> {
        self.plus.check(sign_in).await
    }

    pub async fn change_plus(&self, action: PlusAction) -> Result<PlusDone> {
        self.plus.act(action).await
    }

    /// The player's own background as a `data:` address.
    pub async fn picture(&self, place: Place) -> Option<String> {
        self.plus.picture(place).await
    }

    /// Use an own background, as base64, or none.
    pub async fn set_picture(&self, place: Place, picture: Option<String>) -> Result<()> {
        self.plus.set_picture(place, picture).await
    }

    pub fn friends(&self) -> FriendsView {
        self.friends.view()
    }

    pub fn watch_friends(&self) -> watch::Receiver<FriendsView> {
        self.friends.watch()
    }

    /// A chat with a friend. With `more`, an older part of it as well.
    pub async fn friend_chat(&self, id: &str, more: bool) -> Result<Chat> {
        self.friends.chat(id, more).await
    }

    pub async fn send_to_friend(&self, id: String, text: String) -> Result<()> {
        self.friends.send(id, text).await
    }

    pub async fn change_friends(&self, action: Action) -> Result<()> {
        self.friends.act(action).await
    }

    /// Delete everything the friends server knows about the player, and turn it off.
    pub async fn delete_friends(&self) -> Result<SettingsView> {
        self.friends.delete_all().await?;
        let mut settings = self.settings.borrow().clone();
        settings.launcher.friends = false;
        self.save_settings(settings).await
    }

    /// Somebody's skin as a `data:` address.
    pub async fn friend_skin(&self, id: &str) -> Result<Option<String>> {
        match self.friends.skin(&self.http, id).await? {
            Some(url) => self.accounts.picture(&self.http, &url).await.map(Some),
            None => Ok(None),
        }
    }

    /// The session [`Self::play`] would use.
    #[cfg(feature = "test-servers")]
    pub async fn session_for_tests(&self) -> Result<crate::auth::session::Session> {
        self.accounts.session().await
    }

    /// Look for a game that an earlier launcher left running. For the start of the launcher; it needs
    /// the async runtime.
    pub fn find_running_game(&self) {
        self.game.find_running();
    }

    pub fn game_status(&self) -> GameStatus {
        self.game.status()
    }

    pub fn watch_game(&self) -> watch::Receiver<GameStatus> {
        self.game.watch()
    }

    pub fn dismiss_game_message(&self) {
        self.game.dismiss_message();
    }

    pub async fn installed_versions(&self) -> Result<Vec<InstallRecord>> {
        let installer = self.game.installer().clone();
        tokio::task::spawn_blocking(move || installer.installed())
            .await
            .map_err(|e| CoreError::Invalid(format!("Reading the installed versions failed: {e}")))
    }

    /// Fails unless somebody could play: a signed-in account or, in developer builds, the free demo.
    fn require_player(&self) -> Result<()> {
        if self.accounts.active().is_some() || cfg!(feature = "demo") {
            Ok(())
        } else {
            Err(AccountProblem::SignedOut.into())
        }
    }

    /// Who plays: the active account. In developer builds, the free demo if nobody is signed in.
    fn player(&self) -> Result<PlayerFuture> {
        self.require_player()?;
        #[cfg(feature = "demo")]
        if self.accounts.active().is_none() {
            return Ok(Box::pin(async { Ok(Player::Demo) }));
        }
        let accounts = Arc::clone(&self.accounts);
        Ok(Box::pin(async move { accounts.session().await.map(Player::Account) }))
    }

    pub fn instances(&self) -> Vec<Instance> {
        self.instances.list()
    }

    pub async fn create_instance(&self, choices: Choices) -> Result<Instance> {
        self.check_version(&choices).await?;
        self.instances.create(choices, self.total_memory_mb)
    }

    pub async fn edit_instance(&self, id: &str, choices: Choices) -> Result<Instance> {
        if self.instances.find(id)?.choices.version != choices.version {
            self.check_version(&choices).await?;
        }
        self.instances.edit(id, choices, self.total_memory_mb)
    }

    /// An instance with a version that can't be installed would be of no use.
    async fn check_version(&self, choices: &Choices) -> Result<()> {
        let manifest = versions::fetch_manifest(&self.http, &self.endpoints, false).await?.data;
        if manifest.find(&choices.version)?.supported() {
            return Ok(());
        }
        Err(CoreError::Invalid(format!("This launcher doesn't support Minecraft {}.", choices.version)))
    }

    /// Whether another instance has the same worlds, because both are from before there were instances.
    pub fn shares_folder(&self, id: &str) -> bool {
        self.instances.shares_folder(id)
    }

    /// Take an instance away. Its folder goes into the trash, unless another instance uses it as well.
    pub fn remove_instance(&self, id: &str) -> Result<()> {
        self.refuse_while_running(id)?;
        self.instances.remove(id)
    }

    fn refuse_while_running(&self, id: &str) -> Result<()> {
        self.game.find_running();
        let status = self.game.status();
        if status.activity != Activity::Idle && status.instance.as_deref() == Some(id) {
            return Err(CoreError::Invalid("This instance is running. Close Minecraft first.".to_string()));
        }
        Ok(())
    }

    /// Everything the player has added to an instance.
    pub fn content(&self, id: &str) -> Result<Vec<Item>> {
        let instance = self.instances.find(id)?;
        Ok(self.content_of(&instance).list())
    }

    pub fn set_content_enabled(&self, id: &str, kind: Kind, file: &str, enabled: bool) -> Result<Vec<Item>> {
        let instance = self.instances.find(id)?;
        self.content_of(&instance).set_enabled(kind, file, enabled)?;
        self.content(id)
    }

    pub fn remove_content(&self, id: &str, kind: Kind, file: &str) -> Result<Vec<Item>> {
        let instance = self.instances.find(id)?;
        self.content_of(&instance).remove(kind, file)?;
        self.content(id)
    }

    fn content_of<'a>(&self, instance: &'a Instance) -> Content<'a> {
        Content::new(self.data.with_game_folder(&instance.folder), &instance.choices.version)
    }

    pub async fn search_modrinth(&self, search: &Search) -> Result<Hits> {
        self.modrinth.search(search).await
    }

    /// Download the newest fitting version of a Modrinth project into an instance, with what it needs.
    pub async fn install_from_modrinth(&self, id: &str, kind: Kind, project_id: &str) -> Result<Installed> {
        let instance = self.instances.find(id)?;
        if kind == Kind::Mod && instance.choices.loader == Loader::Vanilla {
            return Err(CoreError::Invalid(format!(
                "{} is played without Fabric, which mods need. Change that in the instance's options.",
                instance.choices.name
            )));
        }
        let content = self.content_of(&instance);
        self.modrinth.install(&content, kind, project_id, &instance.choices.version).await
    }

    /// What is wrong with the mods of an instance. Nothing in one that is played without Fabric, which ignores them.
    pub fn content_problems(&self, id: &str) -> Result<Vec<Problem>> {
        let instance = self.instances.find(id)?;
        if instance.choices.loader == Loader::Vanilla {
            return Ok(Vec::new());
        }
        let settings = instance.choices.apply(&self.settings.borrow());
        let version = instance.choices.version.as_str();
        let client_mod = self.mod_for(&settings, version);
        let installed = self.game.installer().installed();
        let loader = installed.into_iter().find(|record| record.version == version).and_then(|r| r.fabric_loader);
        // An older one than Potent Client needs is brought up to date before the start.
        let is_old = |loader: &String, least: &str| {
            fabric_version::fits(&fabric_version::Version::parse(loader), &format!("<{least}")) == Some(true)
        };
        let loader = loader.filter(|loader| !client_mod.is_some_and(|m| is_old(loader, m.fabric_loader)));
        let game = problems::Game {
            minecraft: version,
            fabric_loader: loader.as_deref(),
            with_client_mod: client_mod.is_some(),
        };
        Ok(problems::problems(&self.content_of(&instance), game))
    }

    /// What has a newer version on Modrinth, also of what the player has added by hand.
    pub async fn content_updates(&self, id: &str) -> Result<Vec<Update>> {
        let instance = self.instances.find(id)?;
        self.modrinth.updates(&self.content_of(&instance), &instance.choices.version).await
    }

    /// Bring some of an instance's files up to date.
    pub async fn update_content(&self, id: &str, files: &[(Kind, String)]) -> Result<Vec<Update>> {
        self.refuse_while_running(id)?;
        let instance = self.instances.find(id)?;
        self.modrinth.update(&self.content_of(&instance), &instance.choices.version, files).await
    }

    /// The game's logs, the newest first.
    pub fn logs(&self) -> Vec<LogFile> {
        game_log::list(&self.data.game_logs_dir())
    }

    /// What a log says from a certain place on.
    pub fn read_log(&self, name: &str, from: Option<u64>) -> Result<LogPart> {
        game_log::read(&game_log::path(&self.data.game_logs_dir(), name)?, from)
    }

    pub async fn storage(&self) -> Result<Storage> {
        let data = self.data.clone();
        tokio::task::spawn_blocking(move || storage::measure(&data))
            .await
            .map_err(|e| CoreError::Invalid(format!("Measuring the folders failed: {e}")))
    }

    /// Returns the bytes freed.
    pub async fn clear_cache(&self) -> Result<u64> {
        let data = self.data.clone();
        tokio::task::spawn_blocking(move || storage::clear_cache(&data))
            .await
            .map_err(|e| CoreError::Invalid(format!("Clearing the cache failed: {e}")))
    }

    /// Returns the bytes freed. The log of a running game stays.
    pub fn clear_logs(&self) -> u64 {
        self.game.find_running();
        storage::clear_logs(&self.data, matches!(self.game.status().activity, Activity::Running { .. }))
    }

    /// The mod that a version is played with.
    fn mod_for(&self, settings: &Settings, version: &str) -> Option<ClientMod> {
        let wanted = settings.game.loader == Loader::Fabric && settings.game.client_mod;
        self.client_mods.iter().find(|client_mod| wanted && client_mod.supports(version)).copied()
    }

    fn fabric_for(&self, settings: &Settings, version: &str) -> Option<FabricChoice> {
        let choice = self.mod_for(settings, version).map(|client_mod| FabricChoice::AtLeast(client_mod.fabric_loader));
        (settings.game.loader == Loader::Fabric).then(|| choice.unwrap_or(FabricChoice::Keep))
    }

    /// Start an instance, installing its version first if necessary. Returns at once; follow
    /// [`Self::watch_game`].
    pub async fn play_instance(&self, id: &str) -> Result<()> {
        let player = self.player()?;
        let instance = self.instances.find(id)?;
        let settings = instance.choices.apply(&self.settings.borrow());
        let version = instance.choices.version.clone();
        let client_mod = self.mod_for(&settings, &version);
        let fabric = self.fabric_for(&settings, &version);
        let least_java = client_mod.map(|_| client_mod::JAVA);
        let install = InstallOptions { version, fabric, java: settings.java.path, least_java, check: Check::Quick };
        self.game.play(PlayOptions { install, client_mod, instance: Some(instance) }, player)
    }

    /// Install the version of an instance without starting it.
    pub fn install_instance(&self, id: &str) -> Result<()> {
        let instance = self.instances.find(id)?;
        let version = instance.choices.version.clone();
        let fabric = self.fabric_for(&instance.choices.apply(&self.settings.borrow()), &version);
        self.change_version(version, fabric, Check::Quick)
    }

    /// Check every file of an installed version and replace damaged or missing ones.
    pub async fn repair_version(&self, version: String) -> Result<()> {
        let has_fabric = self.record(&version).await?.fabric_loader.is_some();
        self.change_version(version, has_fabric.then_some(FabricChoice::Keep), Check::Full)
    }

    /// Install the newest Fabric Loader for an installed version, or add Fabric to it.
    pub async fn update_fabric(&self, version: String) -> Result<()> {
        self.record(&version).await?;
        self.change_version(version, Some(FabricChoice::Newest), Check::Quick)
    }

    fn change_version(&self, version: String, fabric: Option<FabricChoice>, check: Check) -> Result<()> {
        // Only for people who can play: this is not a tool for downloading the game.
        self.require_player()?;
        let settings = self.settings.borrow().clone();
        let least_java = self.mod_for(&settings, &version).map(|_| client_mod::JAVA);
        let install = InstallOptions { version, fabric, java: settings.java.path, least_java, check };
        self.game.install(install, fabric == Some(FabricChoice::Newest))
    }

    async fn record(&self, version: &str) -> Result<InstallRecord> {
        let mut installed = self.installed_versions().await?.into_iter();
        installed
            .find(|record| record.version == version)
            .ok_or_else(|| CoreError::Invalid(format!("Minecraft {version} is not installed.")))
    }

    /// Remove a version. Worlds, settings and mods stay. Returns at once, like the others above.
    pub fn remove_version(&self, version: String) -> Result<()> {
        self.game.remove(version)
    }

    pub fn cancel_install(&self) {
        self.game.cancel_install();
    }

    /// Ask the game to close, or end it at once with `force`.
    pub fn stop_game(&self, force: bool) {
        self.game.stop(force);
    }

    /// Where a folder is. It is created if it doesn't exist yet, so it can be opened. Those of an instance need its id.
    pub fn folder(&self, folder: Folder, instance: Option<&str>) -> Result<PathBuf> {
        let content = |kind| {
            let instance = self.instances.find(instance.unwrap_or_default())?;
            Ok::<_, CoreError>(self.content_of(&instance).folder(kind))
        };
        let path = match folder {
            Folder::Data => self.data.root().to_path_buf(),
            Folder::GameLogs => self.data.game_logs_dir(),
            Folder::Game => {
                let instance = self.instances.find(instance.unwrap_or_default())?;
                self.data.with_game_folder(&instance.folder).game_dir()
            }
            Folder::Mods => content(Kind::Mod)?,
            Folder::ResourcePacks => content(Kind::ResourcePack)?,
            Folder::Shaders => content(Kind::Shader)?,
        };
        std::fs::create_dir_all(&path).map_err(|e| CoreError::io(&path, e))?;
        Ok(path)
    }

    pub fn last_game_file(&self, file: GameFile) -> Result<PathBuf> {
        let exit = self.game.status().last_exit;
        let path = exit.and_then(|exit| match file {
            GameFile::Log => Some(exit.log),
            GameFile::CrashReport => exit.crash_report,
        });
        path.map(PathBuf::from)
            .filter(|path| path.is_file())
            .ok_or_else(|| CoreError::Invalid("That file doesn't exist any more.".to_string()))
    }

    fn launcher_crash(&self) -> Option<String> {
        self.launcher_crash.lock().map(|crash| crash.clone()).unwrap_or(None)
    }

    /// The player has seen that the launcher had crashed.
    pub fn forget_launcher_crash(&self) {
        if let Ok(mut crash) = self.launcher_crash.lock() {
            *crash = None;
        }
    }

    /// Everything about the last crash, of the game or of the launcher, without what says who the player is. It is shown to
    /// them, and goes nowhere by itself.
    pub async fn crash_report(&self) -> String {
        let status = self.game.status();
        let exit = status.last_exit.filter(|exit| exit.crashed);
        let instance = status.instance.and_then(|id| self.instances.find(&id).ok());
        let mods = instance.map(|instance| self.content_of(&instance).list()).unwrap_or_default();
        let mut private = Private::of_this_computer();
        for account in self.accounts.view().list.accounts {
            private.add_account(&account.profile.name, &account.profile.id);
        }
        let (system, gpu) = (self.system_info().await.ok(), self.gpu.lock().await.clone());
        let settings = self.settings.borrow().clone();
        let launcher_crash = self.launcher_crash();
        let write = move || {
            let facts = Facts {
                system: system.as_ref(),
                gpu: gpu.as_ref(),
                settings: Some(&settings),
                game: exit.as_ref().map(|exit| (exit, &mods[..])),
                launcher_crash: launcher_crash.as_deref(),
            };
            report::write(&facts, &private)
        };
        tokio::task::spawn_blocking(write).await.unwrap_or_default()
    }

    /// Ask for a newer launcher. `None` if this is the newest one, or if this build doesn't look for others.
    pub async fn check_update(&self) -> Result<Option<NewVersion>> {
        self.updater.check().await
    }

    /// Put the newest launcher in place of this one.
    pub async fn install_update(&self) -> Result<Next> {
        if matches!(self.game.status().activity, Activity::Downloading { .. } | Activity::Checking { .. }) {
            return Err(CoreError::Invalid("Wait until the installation is finished.".to_string()));
        }
        self.updater.install().await
    }

    /// How many bytes of the new launcher have arrived.
    pub fn update_loaded(&self) -> u64 {
        self.updater.loaded()
    }

    /// The file this launcher runs from. After an update, it is the new one.
    pub fn program(&self) -> &Path {
        self.updater.program()
    }

    pub async fn news(&self, refresh: bool) -> Result<Fetched<Vec<NewsItem>>> {
        news::java_news(&self.http, refresh).await
    }

    pub async fn patch_notes(&self, refresh: bool) -> Result<Fetched<Vec<PatchNote>>> {
        news::patch_notes(&self.http, refresh).await
    }

    pub async fn system_info(&self) -> Result<SystemInfo> {
        tokio::task::spawn_blocking(system::system_info)
            .await
            .map_err(|e| CoreError::Invalid(format!("Reading system information failed: {e}")))
    }

    pub async fn java_installs(&self) -> Vec<JavaInstall> {
        java::detect().await
    }

    pub async fn inspect_java(&self, path: &str) -> Result<JavaInstall> {
        java::inspect(Path::new(path), "chosen").await
    }

    /// GPU report from a child process, cached for the rest of the session unless `refresh`.
    pub async fn gpu_report(&self, exe: &Path, refresh: bool) -> Result<GpuReport> {
        let mut cached = self.gpu.lock().await;
        if !refresh && let Some(report) = cached.as_ref() {
            return Ok(report.clone());
        }
        let report = gpu::probe_in_child(exe).await?;
        *cached = Some(report.clone());
        Ok(report)
    }
}

/// What the launcher noted down when it crashed. It is told once.
fn take_launcher_crash(data: &DataDir) -> Option<String> {
    let path = data.logs_dir().join(report::LAUNCHER_CRASH);
    let text = std::fs::read_to_string(&path).ok()?;
    let _ = std::fs::remove_file(&path);
    Some(text)
}

/// Change what an older launcher saved, step by step. Returns what the player has to know.
fn move_on(settings: &mut Settings, saved_as: u32, client_mods: &[ClientMod]) -> Option<String> {
    // The cave was there without having been chosen, so the End takes its place. Who likes the cave better can take it back.
    if saved_as < 3 || (saved_as < 4 && settings.launcher.background == Background::Cave) {
        settings.launcher.background = Background::End;
    }
    if saved_as < 2 { move_to_supported_version(settings, client_mods) } else { None }
}

/// Whoever plays with the client mod but has picked a version it isn't made for gets the newest one it
/// is made for. Older launchers showed "Potent" as chosen and then started Fabric alone.
fn move_to_supported_version(settings: &mut Settings, client_mods: &[ClientMod]) -> Option<String> {
    let game = &mut settings.game;
    let wants_mod = game.loader == Loader::Fabric && game.client_mod;
    let is_supported = |version: &String| client_mods.iter().any(|client_mod| client_mod.supports(version));
    let chosen = game.version.clone().filter(|version| wants_mod && !is_supported(version))?;
    let supported = client_mods.last()?.minecraft.last()?;
    game.version = Some(supported.to_string());
    Some(format!(
        "Potent Client's menus are made for Minecraft {supported}, so that version is selected now. Minecraft {chosen} \
         started without them. It is still in the list if you want to play it."
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use potent_shared::settings::MemoryMode;

    const TEST_MODS: [ClientMod; 2] = [
        ClientMod { version: "0.1.0+26.3", minecraft: &["26.3"], fabric_loader: "0.20.1", jar: b"" },
        ClientMod { version: "0.1.0+26.4.1", minecraft: &["26.4", "26.4.1"], fabric_loader: "0.20.1", jar: b"" },
    ];

    #[test]
    fn the_end_replaces_an_older_background_once() {
        let mut settings = Settings::default();
        settings.launcher.background = Background::Waves;
        move_on(&mut settings, SCHEMA_VERSION, &TEST_MODS);
        assert_eq!(settings.launcher.background, Background::Waves, "chosen with this launcher");
        assert_eq!(move_on(&mut settings, 2, &TEST_MODS), None);
        assert_eq!(settings.launcher.background, Background::End);
        settings.launcher.background = Background::Cave;
        move_on(&mut settings, SCHEMA_VERSION, &TEST_MODS);
        assert_eq!(settings.launcher.background, Background::Cave, "chosen after the End was there");
        move_on(&mut settings, 3, &TEST_MODS);
        assert_eq!(settings.launcher.background, Background::End);
        settings.launcher.background = Background::Own;
        move_on(&mut settings, 3, &TEST_MODS);
        assert_eq!(settings.launcher.background, Background::Own, "the player's own picture stays");
    }

    #[test]
    fn a_version_without_the_mod_is_changed_only_for_those_who_want_it() {
        let moved = |version: Option<&str>, loader, client_mod| {
            let mut settings = Settings::default();
            settings.game.version = version.map(str::to_string);
            settings.game.loader = loader;
            settings.game.client_mod = client_mod;
            let before = settings.clone();
            let notice = move_to_supported_version(&mut settings, &TEST_MODS);
            assert_eq!(notice.is_some(), settings != before);
            notice.map(|notice| (settings.game.version, notice))
        };
        let (version, notice) = moved(Some("1.21.11"), Loader::Fabric, true).unwrap();
        assert_eq!(version.as_deref(), Some("26.4.1"), "the newest one it is made for");
        assert!(notice.contains("made for Minecraft 26.4.1") && notice.contains("Minecraft 1.21.11"), "{notice}");

        assert_eq!(moved(Some("26.4"), Loader::Fabric, true), None, "the mod is made for it");
        assert_eq!(moved(Some("26.3"), Loader::Fabric, true), None, "there is another one for that");
        assert_eq!(moved(Some("1.21.11"), Loader::Fabric, false), None);
        assert_eq!(moved(Some("1.21.11"), Loader::Vanilla, true), None);
        assert_eq!(moved(None, Loader::Fabric, true), None, "the latest release is no fixed choice");
    }

    #[tokio::test]
    async fn saves_settings_and_normalises_the_preset() {
        let dir = tempfile::tempdir().unwrap();
        let launcher = Launcher::new(DataDir::at(dir.path())).unwrap();
        let mut settings = launcher.settings().await.settings;
        settings.graphics.fps_limit = 60;
        settings.graphics.vsync = true;
        settings.preset = Preset::Custom;
        let view = launcher.save_settings(settings).await.unwrap();
        assert_eq!(view.settings.preset, Preset::BatterySaver);

        let reopened = Launcher::new(DataDir::at(dir.path())).unwrap();
        assert_eq!(reopened.settings().await.settings, view.settings);
    }

    #[tokio::test]
    async fn invalid_settings_are_not_saved() {
        let dir = tempfile::tempdir().unwrap();
        let launcher = Launcher::new(DataDir::at(dir.path())).unwrap();
        let mut settings = Settings::default();
        settings.graphics.fps_limit = 5;
        assert!(launcher.save_settings(settings).await.is_err());
        assert!(!dir.path().join("settings.json").exists());
    }

    #[tokio::test]
    async fn view_explains_memory() {
        let dir = tempfile::tempdir().unwrap();
        let launcher = Launcher::new(DataDir::at(dir.path())).unwrap();
        let view = launcher.settings().await;
        assert_eq!(view.settings.memory.mode, MemoryMode::Auto);
        assert_eq!(view.effective_memory_mb, view.recommended_memory_mb);
        assert!(!view.recommended_jvm_args.is_empty());
    }
}
