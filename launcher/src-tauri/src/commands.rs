//! IPC commands the frontend can call. Each is a thin wrapper around `potent_launcher_core`.

use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock};
use std::time::{Instant, SystemTime, UNIX_EPOCH};

use potent_launcher_core::auth::accounts::AccountsView;
use potent_launcher_core::content::{Item, Kind};
use potent_launcher_core::friends::{Chat, FriendsView};
use potent_launcher_core::game::GameStatus;
use potent_launcher_core::game_log::{LogFile, LogPart};
use potent_launcher_core::gpu::GpuReport;
use potent_launcher_core::http::Fetched;
use potent_launcher_core::install::InstallRecord;
use potent_launcher_core::instances::{Choices, Instance};
use potent_launcher_core::java::JavaInstall;
use potent_launcher_core::modrinth::{Hits, Installed, Search, Update};
use potent_launcher_core::modules::{ModuleChange, ModulesView, WishDone};
use potent_launcher_core::news::{NewsItem, PatchNote};
use potent_launcher_core::plus::{Place, PlusView};
use potent_launcher_core::problems::Problem;
use potent_launcher_core::storage::Storage;
use potent_launcher_core::system::SystemInfo;
use potent_launcher_core::updates::{NewVersion, Next};
use potent_launcher_core::versions::{VersionCatalog, VersionDetails};
use potent_launcher_core::{AppInfo, CoreError, Folder, GameFile, Launcher, SettingsCheck, SettingsView};
use potent_shared::friends::Action;
use potent_shared::plus::{PlusAction, PlusDone};
use potent_shared::settings::{Preset, Settings};
use tauri::{AppHandle, State, WebviewWindow};
use tauri_plugin_opener::OpenerExt;

use crate::windows;

type LauncherState<'a> = State<'a, Arc<Launcher>>;
type CommandResult<T> = Result<T, CoreError>;

/// Sites the interface may open in the system browser: where news links point, the page where Microsoft lists the apps
/// that may use an account, and the pages of mods.
const ALLOWED_LINK_HOSTS: &[&str] = &[
    "minecraft.net",
    "minecraft.wiki",
    "mojang.com",
    "fabricmc.net",
    "account.live.com",
    "modrinth.com",
    "discord.gg",
    "potentclient.com",
    "youtube.com",
    "github.com",
];
/// Where Potent+ is paid, and where Discord asks who the player is. Only our server's answer leads there.
const PAYPAL: &[&str] = &["paypal.com"];
const DISCORD: &[&str] = &["discord.com"];

/// Made by tools/licences.py.
const LICENCES: &str = include_str!("../../licences.json");

/// When `main` started: a monotonic clock for measuring, and wall-clock milliseconds since the Unix
/// epoch for lining up the interface's timestamps (which use the wall clock).
static STARTED: OnceLock<(Instant, f64)> = OnceLock::new();
static READY_LOGGED: AtomicBool = AtomicBool::new(false);

/// Record the start time. `main` calls this first, so startup can be measured.
pub fn mark_start() {
    STARTED.get_or_init(|| {
        let wall = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs_f64() * 1000.0).unwrap_or(0.0);
        (Instant::now(), wall)
    });
}

/// Milliseconds since `main` started.
pub fn since_start_ms() -> u64 {
    STARTED.get().map_or(0, |(start, _)| u64::try_from(start.elapsed().as_millis()).unwrap_or(u64::MAX))
}

/// Run a command and log how long it took: debug level when it works or the user cancels it, warn
/// level when it fails.
async fn timed<T>(name: &str, work: impl Future<Output = CommandResult<T>>) -> CommandResult<T> {
    let start = Instant::now();
    let result = work.await;
    let ms = start.elapsed().as_millis();
    match &result {
        Ok(_) => tracing::debug!("{name}: ok in {ms} ms"),
        Err(CoreError::Cancelled) => tracing::debug!("{name}: cancelled after {ms} ms"),
        Err(e) => tracing::warn!("{name}: failed after {ms} ms: {e}"),
    }
    result
}

/// The interface calls this once its first frame has been painted, with its startup milestones
/// (name, wall-clock ms since the Unix epoch). Logs the startup time and the milestones (once) and
/// returns the milliseconds since `main` started.
#[tauri::command]
pub fn ui_ready(marks: Vec<(String, f64)>) -> Option<u64> {
    let (_, wall_start) = STARTED.get()?;
    let ms = since_start_ms();
    if !READY_LOGGED.swap(true, Ordering::Relaxed) {
        tracing::info!("interface ready: first frame painted {ms} ms after start");
        let timeline: Vec<String> = marks
            .iter()
            .take(32)
            .map(|(name, at)| format!("{} +{:.0} ms", name.chars().take(40).collect::<String>(), at - wall_start))
            .collect();
        tracing::debug!("startup timeline (interface): {}", timeline.join(", "));
    }
    Some(ms)
}

#[tauri::command]
pub fn app_info(launcher: LauncherState<'_>) -> AppInfo {
    launcher.app_info()
}

#[tauri::command]
pub async fn get_settings(launcher: LauncherState<'_>) -> CommandResult<SettingsView> {
    timed("get_settings", async { Ok(launcher.settings().await) }).await
}

#[tauri::command]
pub fn check_settings(launcher: LauncherState<'_>, settings: Settings) -> SettingsCheck {
    launcher.check(&settings)
}

#[tauri::command]
pub async fn save_settings(launcher: LauncherState<'_>, settings: Settings) -> CommandResult<SettingsView> {
    timed("save_settings", launcher.save_settings(settings)).await
}

#[tauri::command]
pub async fn reset_settings(launcher: LauncherState<'_>) -> CommandResult<SettingsView> {
    timed("reset_settings", launcher.reset_settings()).await
}

#[tauri::command]
pub fn preset_settings(launcher: LauncherState<'_>, settings: Settings, preset: Preset) -> Settings {
    launcher.with_preset(settings, preset)
}

#[tauri::command]
pub async fn versions(launcher: LauncherState<'_>, refresh: bool) -> CommandResult<VersionCatalog> {
    timed("versions", launcher.versions(refresh)).await
}

#[tauri::command]
pub async fn version_details(launcher: LauncherState<'_>, id: String) -> CommandResult<VersionDetails> {
    timed("version_details", launcher.version_details(&id)).await
}

#[tauri::command]
pub async fn news(launcher: LauncherState<'_>, refresh: bool) -> CommandResult<Fetched<Vec<NewsItem>>> {
    timed("news", launcher.news(refresh)).await
}

#[tauri::command]
pub async fn patch_notes(launcher: LauncherState<'_>, refresh: bool) -> CommandResult<Fetched<Vec<PatchNote>>> {
    timed("patch_notes", launcher.patch_notes(refresh)).await
}

#[tauri::command]
pub async fn system_info(launcher: LauncherState<'_>) -> CommandResult<SystemInfo> {
    timed("system_info", launcher.system_info()).await
}

#[tauri::command]
pub async fn java_installs(launcher: LauncherState<'_>) -> CommandResult<Vec<JavaInstall>> {
    timed("java_installs", async { Ok(launcher.java_installs().await) }).await
}

#[tauri::command]
pub async fn inspect_java(launcher: LauncherState<'_>, path: String) -> CommandResult<JavaInstall> {
    timed("inspect_java", launcher.inspect_java(&path)).await
}

#[tauri::command]
pub async fn gpu_report(launcher: LauncherState<'_>, refresh: bool) -> CommandResult<GpuReport> {
    timed("gpu_report", launcher.gpu_report(launcher.program(), refresh)).await
}

#[tauri::command]
pub fn accounts(launcher: LauncherState<'_>) -> AccountsView {
    launcher.accounts()
}

/// Open Microsoft's sign-in page in the browser. The interface then calls [`finish_sign_in`].
#[tauri::command]
pub async fn start_sign_in(app: AppHandle, launcher: LauncherState<'_>) -> CommandResult<()> {
    timed("start_sign_in", async {
        let page = launcher.start_sign_in().await?;
        app.opener().open_url(page, None::<&str>).map_err(|e| {
            launcher.cancel_sign_in();
            CoreError::Invalid(format!("Could not open the browser for signing in: {e}"))
        })
    })
    .await
}

/// Wait until the user is done on the sign-in page, then bring the launcher back to the front.
#[tauri::command]
pub async fn finish_sign_in(window: WebviewWindow, launcher: LauncherState<'_>) -> CommandResult<AccountsView> {
    let result = timed("finish_sign_in", launcher.finish_sign_in()).await;
    if !matches!(result, Err(CoreError::Cancelled)) {
        let _ = window.unminimize();
        let _ = window.set_focus();
    }
    result
}

#[tauri::command]
pub fn cancel_sign_in(launcher: LauncherState<'_>) {
    launcher.cancel_sign_in();
}

#[tauri::command]
pub async fn select_account(launcher: LauncherState<'_>, id: String) -> CommandResult<AccountsView> {
    timed("select_account", async { launcher.select_account(&id) }).await
}

#[tauri::command]
pub async fn sign_out(launcher: LauncherState<'_>, id: String) -> CommandResult<AccountsView> {
    timed("sign_out", launcher.sign_out(&id)).await
}

#[tauri::command]
pub async fn account_skin(launcher: LauncherState<'_>, id: String) -> CommandResult<Option<String>> {
    timed("account_skin", launcher.account_skin(&id)).await
}

/// Changes after this call arrive as `modules` events.
#[tauri::command]
pub fn modules(launcher: LauncherState<'_>) -> ModulesView {
    launcher.modules()
}

#[tauri::command]
pub async fn check_modules(launcher: LauncherState<'_>) -> CommandResult<()> {
    timed("check_modules", launcher.check_modules()).await
}

/// Have the AI make a module, or change the one with that id.
#[tauri::command]
pub async fn wish_module(launcher: LauncherState<'_>, text: String, id: Option<String>) -> CommandResult<WishDone> {
    timed("wish_module", launcher.wish_module(text, id)).await
}

#[tauri::command]
pub async fn change_module(launcher: LauncherState<'_>, id: String, change: ModuleChange) -> CommandResult<()> {
    timed("change_module", launcher.change_module(id, change)).await
}

/// Changes after this call arrive as `plus` events.
#[tauri::command]
pub fn plus(launcher: LauncherState<'_>) -> PlusView {
    launcher.plus()
}

#[tauri::command]
pub async fn check_plus(launcher: LauncherState<'_>, sign_in: bool) -> CommandResult<()> {
    timed("check_plus", launcher.check_plus(sign_in)).await
}

/// Do something with Potent+. PayPal's and Discord's pages are opened in the browser.
#[tauri::command]
pub async fn change_plus(app: AppHandle, launcher: LauncherState<'_>, action: PlusAction) -> CommandResult<PlusDone> {
    timed("change_plus", async {
        let (hosts, whose) = if action == PlusAction::LinkDiscord { (DISCORD, "Discord") } else { (PAYPAL, "PayPal") };
        let mut done = launcher.change_plus(action).await?;
        if let Some(page) = done.open.take() {
            if !link_leads_to(&page, hosts) {
                return Err(CoreError::Invalid(format!(
                    "The server leads to a page that isn't {whose}'s. Nothing was opened."
                )));
            }
            open_page(&app, page)?;
        }
        Ok(done)
    })
    .await
}

#[tauri::command]
pub async fn picture(launcher: LauncherState<'_>, place: Place) -> CommandResult<Option<String>> {
    Ok(launcher.picture(place).await)
}

#[tauri::command]
pub async fn set_picture(launcher: LauncherState<'_>, place: Place, picture: Option<String>) -> CommandResult<()> {
    timed("set_picture", launcher.set_picture(place, picture)).await
}

/// Changes after this call arrive as `friends` events.
#[tauri::command]
pub fn friends(launcher: LauncherState<'_>) -> FriendsView {
    launcher.friends()
}

#[tauri::command]
pub async fn friend_chat(launcher: LauncherState<'_>, id: String, more: bool) -> CommandResult<Chat> {
    timed("friend_chat", launcher.friend_chat(&id, more)).await
}

#[tauri::command]
pub async fn send_to_friend(launcher: LauncherState<'_>, id: String, text: String) -> CommandResult<()> {
    timed("send_to_friend", launcher.send_to_friend(id, text)).await
}

#[tauri::command]
pub async fn change_friends(launcher: LauncherState<'_>, action: Action) -> CommandResult<()> {
    timed("change_friends", launcher.change_friends(action)).await
}

#[tauri::command]
pub async fn delete_friends(launcher: LauncherState<'_>) -> CommandResult<SettingsView> {
    timed("delete_friends", launcher.delete_friends()).await
}

#[tauri::command]
pub async fn friend_skin(launcher: LauncherState<'_>, id: String) -> CommandResult<Option<String>> {
    timed("friend_skin", launcher.friend_skin(&id)).await
}

/// Changes after this call arrive as `game-status` events.
#[tauri::command]
pub fn game_status(launcher: LauncherState<'_>) -> GameStatus {
    launcher.game_status()
}

#[tauri::command]
pub fn dismiss_game_message(launcher: LauncherState<'_>) {
    launcher.dismiss_game_message();
}

#[tauri::command]
pub async fn installed_versions(launcher: LauncherState<'_>) -> CommandResult<Vec<InstallRecord>> {
    timed("installed_versions", launcher.installed_versions()).await
}

#[tauri::command]
pub fn instances(launcher: LauncherState<'_>) -> Vec<Instance> {
    launcher.instances()
}

#[tauri::command]
pub async fn create_instance(launcher: LauncherState<'_>, choices: Choices) -> CommandResult<Instance> {
    timed("create_instance", launcher.create_instance(choices)).await
}

#[tauri::command]
pub async fn edit_instance(launcher: LauncherState<'_>, id: String, choices: Choices) -> CommandResult<Instance> {
    timed("edit_instance", launcher.edit_instance(&id, choices)).await
}

#[tauri::command]
pub async fn remove_instance(launcher: LauncherState<'_>, id: String) -> CommandResult<()> {
    timed("remove_instance", async { launcher.remove_instance(&id) }).await
}

#[tauri::command]
pub async fn play_instance(launcher: LauncherState<'_>, id: String) -> CommandResult<()> {
    timed("play_instance", launcher.play_instance(&id)).await
}

#[tauri::command]
pub async fn install_instance(launcher: LauncherState<'_>, id: String) -> CommandResult<()> {
    timed("install_instance", async { launcher.install_instance(&id) }).await
}

#[tauri::command]
pub async fn content(launcher: LauncherState<'_>, id: String) -> CommandResult<Vec<Item>> {
    timed("content", async { launcher.content(&id) }).await
}

#[tauri::command]
pub async fn set_content_enabled(
    launcher: LauncherState<'_>,
    id: String,
    kind: Kind,
    file: String,
    enabled: bool,
) -> CommandResult<Vec<Item>> {
    timed("set_content_enabled", async { launcher.set_content_enabled(&id, kind, &file, enabled) }).await
}

#[tauri::command]
pub async fn remove_content(
    launcher: LauncherState<'_>,
    id: String,
    kind: Kind,
    file: String,
) -> CommandResult<Vec<Item>> {
    timed("remove_content", async { launcher.remove_content(&id, kind, &file) }).await
}

#[tauri::command]
pub async fn search_modrinth(launcher: LauncherState<'_>, search: Search) -> CommandResult<Hits> {
    timed("search_modrinth", launcher.search_modrinth(&search)).await
}

#[tauri::command]
pub async fn install_from_modrinth(
    launcher: LauncherState<'_>,
    id: String,
    kind: Kind,
    project: String,
) -> CommandResult<Installed> {
    timed("install_from_modrinth", launcher.install_from_modrinth(&id, kind, &project)).await
}

#[tauri::command]
pub async fn content_problems(launcher: LauncherState<'_>, id: String) -> CommandResult<Vec<Problem>> {
    timed("content_problems", async { launcher.content_problems(&id) }).await
}

#[tauri::command]
pub async fn content_updates(launcher: LauncherState<'_>, id: String) -> CommandResult<Vec<Update>> {
    timed("content_updates", launcher.content_updates(&id)).await
}

#[tauri::command]
pub async fn update_content(
    launcher: LauncherState<'_>,
    id: String,
    files: Vec<(Kind, String)>,
) -> CommandResult<Vec<Update>> {
    timed("update_content", launcher.update_content(&id, &files)).await
}

#[tauri::command]
pub async fn logs(launcher: LauncherState<'_>) -> CommandResult<Vec<LogFile>> {
    Ok(launcher.logs())
}

#[tauri::command]
pub async fn read_log(launcher: LauncherState<'_>, name: String, from: Option<u64>) -> CommandResult<LogPart> {
    launcher.read_log(&name, from)
}

// Asynchronous, because a window can't be made on Windows while the main thread waits for the command.
#[tauri::command]
pub async fn open_console(app: AppHandle) -> CommandResult<()> {
    windows::open_console(&app).map_err(|e| CoreError::Invalid(format!("The console could not be opened: {e}")))
}

#[tauri::command]
pub async fn storage(launcher: LauncherState<'_>) -> CommandResult<Storage> {
    timed("storage", launcher.storage()).await
}

#[tauri::command]
pub async fn clear_cache(launcher: LauncherState<'_>) -> CommandResult<u64> {
    timed("clear_cache", launcher.clear_cache()).await
}

#[tauri::command]
pub async fn clear_logs(launcher: LauncherState<'_>) -> CommandResult<u64> {
    timed("clear_logs", async { Ok(launcher.clear_logs()) }).await
}

#[tauri::command]
pub async fn repair_version(launcher: LauncherState<'_>, version: String) -> CommandResult<()> {
    timed("repair_version", launcher.repair_version(version)).await
}

#[tauri::command]
pub async fn update_fabric(launcher: LauncherState<'_>, version: String) -> CommandResult<()> {
    timed("update_fabric", launcher.update_fabric(version)).await
}

// Asynchronous although it only starts the work: the core needs the async runtime for that, and
// commands that aren't `async` run outside it.
#[tauri::command]
pub async fn remove_version(launcher: LauncherState<'_>, version: String) -> CommandResult<()> {
    timed("remove_version", async { launcher.remove_version(version) }).await
}

#[tauri::command]
pub fn cancel_install(launcher: LauncherState<'_>) {
    launcher.cancel_install();
}

#[tauri::command]
pub fn stop_game(launcher: LauncherState<'_>, force: bool) {
    launcher.stop_game(force);
}

/// Everything about the last crash. The interface shows it before anything can be copied.
#[tauri::command]
pub async fn crash_report(launcher: LauncherState<'_>) -> CommandResult<String> {
    timed("crash_report", async { Ok(launcher.crash_report().await) }).await
}

#[tauri::command]
pub fn forget_launcher_crash(launcher: LauncherState<'_>) {
    launcher.forget_launcher_crash();
}

#[tauri::command]
pub async fn check_update(launcher: LauncherState<'_>) -> CommandResult<Option<NewVersion>> {
    timed("check_update", launcher.check_update()).await
}

#[tauri::command]
pub async fn install_update(app: AppHandle, launcher: LauncherState<'_>) -> CommandResult<Next> {
    let next = timed("install_update", launcher.install_update()).await?;
    if next == Next::Close {
        app.exit(0);
    }
    Ok(next)
}

#[tauri::command]
pub fn update_loaded(launcher: LauncherState<'_>) -> u64 {
    launcher.update_loaded()
}

/// Start the launcher again, which is the new one after an update. A running game goes on, and the new one finds it.
#[tauri::command]
pub fn restart(app: AppHandle, launcher: LauncherState<'_>) -> CommandResult<()> {
    std::process::Command::new(launcher.program())
        .spawn()
        .map_err(|e| CoreError::Invalid(format!("Could not start the new launcher: {e}. Open it yourself.")))?;
    app.exit(0);
    Ok(())
}

/// The libraries inside and their licences, as JSON.
#[tauri::command]
pub fn licences() -> &'static str {
    LICENCES
}

/// Open an HTTPS link in the system browser. Only known sites are allowed.
#[tauri::command]
pub fn open_link(app: AppHandle, url: String) -> CommandResult<()> {
    if !link_allowed(&url) {
        return Err(CoreError::Invalid(format!("The launcher does not open links to {url}.")));
    }
    open_page(&app, url)
}

fn open_page(app: &AppHandle, url: String) -> CommandResult<()> {
    app.opener().open_url(url, None::<&str>).map_err(|e| CoreError::Invalid(format!("Could not open the browser: {e}")))
}

/// Show one of the launcher's folders in the file manager.
#[tauri::command]
pub async fn open_folder(
    app: AppHandle,
    launcher: LauncherState<'_>,
    folder: Folder,
    instance: Option<String>,
) -> CommandResult<()> {
    timed("open_folder", async { open_path(&app, &launcher.folder(folder, instance.as_deref())?) }).await
}

/// Open the last game's log or crash report.
#[tauri::command]
pub async fn open_game_file(app: AppHandle, launcher: LauncherState<'_>, file: GameFile) -> CommandResult<()> {
    timed("open_game_file", async { open_path(&app, &launcher.last_game_file(file)?) }).await
}

fn open_path(app: &AppHandle, path: &Path) -> CommandResult<()> {
    app.opener()
        .open_path(path.display().to_string(), None::<&str>)
        .map_err(|e| CoreError::Invalid(format!("Could not open {}: {e}", path.display())))
}

fn link_allowed(url: &str) -> bool {
    link_leads_to(url, ALLOWED_LINK_HOSTS)
}

fn link_leads_to(url: &str, hosts: &[&str]) -> bool {
    let Some(rest) = url.strip_prefix("https://") else { return false };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    if authority.contains('@') {
        return false;
    }
    let host = authority.split(':').next().unwrap_or("").to_ascii_lowercase();
    hosts.iter().any(|allowed| host == *allowed || host.ends_with(&format!(".{allowed}")))
}

#[cfg(test)]
mod tests {
    use super::{DISCORD, PAYPAL, link_allowed, link_leads_to};

    #[test]
    fn only_https_links_to_known_sites_are_allowed() {
        assert!(link_allowed("https://www.minecraft.net/article/farm-it?OCID=Launcher"));
        assert!(link_allowed("https://minecraft.wiki/w/Java_Edition_26.4.1"));
        assert!(link_allowed("https://account.live.com/consent/Manage"));
        assert!(link_allowed("https://modrinth.com/project/P7dR8mSH"));
        assert!(link_allowed("https://potentclient.com/discord"));
        assert!(link_allowed("https://www.youtube.com/@PotentClient"));
        assert!(!link_allowed("https://login.live.com/"));
        assert!(!link_allowed("http://www.minecraft.net/"));
        assert!(!link_allowed("https://minecraft.net.evil.example/"));
        assert!(!link_allowed("https://www.minecraft.net@evil.example/"));
        assert!(!link_allowed("https://evilminecraft.net/"));
        assert!(!link_allowed("file:///etc/passwd"));
        assert!(link_leads_to("https://www.paypal.com/webapps/billing/subscriptions?ba_token=BA-1", PAYPAL));
        assert!(link_leads_to("https://www.sandbox.paypal.com/x", PAYPAL));
        assert!(link_leads_to("https://discord.com/oauth2/authorize?client_id=1", DISCORD));
        assert!(!link_leads_to("https://discord.com/oauth2/authorize", PAYPAL));
        assert!(!link_leads_to("https://paypal.com.evil.example/", PAYPAL) && !link_allowed("https://www.paypal.com/"));
    }
}
