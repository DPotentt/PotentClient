// No console window on Windows release builds.
#![cfg_attr(all(not(debug_assertions), target_os = "windows"), windows_subsystem = "windows")]

mod commands;
mod logging;
mod windows;

use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

use potent_launcher_core::{Launcher, client_mod, gpu, report};
use potent_shared::paths::DataDir;
use tauri::webview::PageLoadEvent;
use tauri::{AppHandle, Emitter, Manager};

const _: () = assert!(
    cfg!(debug_assertions) || !potent_launcher_core::TEST_SERVERS,
    "a release build must not be able to talk to stand-in servers (feature `test-servers`)"
);
const _: () = assert!(
    cfg!(debug_assertions) || cfg!(feature = "without-client-mod") || !client_mod::BUNDLED.is_empty(),
    "the client mod is missing: run `./gradlew bundle` in client/, or build with the feature `without-client-mod`"
);

/// If the interface hasn't finished loading by then, the window is shown anyway, so a broken page
/// can't leave an invisible launcher running.
const SHOW_WINDOW_FALLBACK: Duration = Duration::from_secs(3);

fn main() {
    commands::mark_start();

    // The launcher runs itself with this flag to detect the GPU in a separate process, so a faulty
    // graphics driver can't crash the window. In that mode it only prints a report and exits.
    if std::env::args().any(|arg| arg == gpu::PROBE_FLAG) {
        std::process::exit(gpu::probe_main());
    }

    let Some(data) = DataDir::locate() else {
        eprintln!("Potent Client could not find a folder for its data. Set POTENT_DATA_DIR to choose one.");
        std::process::exit(1);
    };
    logging::init(&data.logs_dir());
    note_crashes(data.logs_dir());
    tracing::info!("Potent Client launcher {} starting, data folder {}", potent_shared::VERSION, data.root().display());
    // The webview's cache and storage live in the data folder too, so POTENT_DATA_DIR isolates
    // everything and deleting the data folder removes everything.
    let webview_dir = data.webview_dir();

    let launcher = match Launcher::new(data) {
        Ok(launcher) => Arc::new(launcher),
        Err(e) => {
            tracing::error!("could not start: {e}");
            eprintln!("Potent Client could not start: {e}");
            std::process::exit(1);
        }
    };

    tauri::async_runtime::block_on(async {
        launcher.find_running_game();
        launcher.start_friends();
        launcher.start_plus();
        launcher.start_discord();
    });
    tracing::debug!("startup: core ready at +{} ms", commands::since_start_ms());

    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .manage(launcher)
        .manage(windows::WebviewFolder(webview_dir.clone()))
        .setup(move |app| {
            tracing::debug!("startup: app setup at +{} ms", commands::since_start_ms());
            // tauri.conf.json marks the window `"create": false`, so it is created here, where the
            // webview's data folder can be set.
            let config = app
                .config()
                .app
                .windows
                .iter()
                .find(|window| window.label == "main")
                .cloned()
                .ok_or("tauri.conf.json has no window labelled \"main\"")?;
            tauri::WebviewWindowBuilder::from_config(app.handle(), &config)?.data_directory(webview_dir).build()?;

            tauri::async_runtime::spawn(report_game_status(app.handle().clone()));
            tauri::async_runtime::spawn(report_accounts(app.handle().clone()));
            tauri::async_runtime::spawn(report_friends(app.handle().clone()));
            tauri::async_runtime::spawn(report_plus(app.handle().clone()));
            tauri::async_runtime::spawn(report_modules(app.handle().clone()));

            let handle = app.handle().clone();
            std::thread::spawn(move || {
                std::thread::sleep(SHOW_WINDOW_FALLBACK);
                if let Some(window) = handle.get_webview_window("main")
                    && !window.is_visible().unwrap_or(true)
                {
                    tracing::warn!("the interface did not finish loading; showing the window anyway");
                    // The buttons for closing it are part of the page that is missing.
                    let _ = window.set_decorations(true);
                    let _ = window.show();
                }
            });
            Ok(())
        })
        .on_window_event(windows::on_event)
        // The window starts hidden (see tauri.conf.json) and is shown once the page has loaded.
        // Showing it earlier makes WebKitGTK's main process wait for the page process while that
        // process is still starting, which cost about 0.5 s on the development machine, and shows
        // an empty window first.
        .on_page_load(|webview, payload| {
            let finished = matches!(payload.event(), PageLoadEvent::Finished);
            let stage = if finished { "finished" } else { "started" };
            tracing::debug!("startup: page load {stage} at +{} ms", commands::since_start_ms());
            if finished && let Err(e) = webview.window().show() {
                tracing::warn!("could not show the window: {e}");
            }
        })
        .invoke_handler(tauri::generate_handler![
            commands::ui_ready,
            commands::app_info,
            commands::get_settings,
            commands::check_settings,
            commands::save_settings,
            commands::reset_settings,
            commands::preset_settings,
            commands::versions,
            commands::version_details,
            commands::news,
            commands::patch_notes,
            commands::system_info,
            commands::java_installs,
            commands::inspect_java,
            commands::gpu_report,
            commands::accounts,
            commands::start_sign_in,
            commands::finish_sign_in,
            commands::cancel_sign_in,
            commands::select_account,
            commands::sign_out,
            commands::account_skin,
            commands::friends,
            commands::friend_chat,
            commands::send_to_friend,
            commands::change_friends,
            commands::delete_friends,
            commands::friend_skin,
            commands::plus,
            commands::check_plus,
            commands::change_plus,
            commands::modules,
            commands::check_modules,
            commands::wish_module,
            commands::change_module,
            commands::picture,
            commands::set_picture,
            commands::game_status,
            commands::dismiss_game_message,
            commands::installed_versions,
            commands::instances,
            commands::create_instance,
            commands::edit_instance,
            commands::remove_instance,
            commands::play_instance,
            commands::install_instance,
            commands::content,
            commands::set_content_enabled,
            commands::remove_content,
            commands::content_problems,
            commands::content_updates,
            commands::update_content,
            commands::search_modrinth,
            commands::install_from_modrinth,
            commands::logs,
            commands::read_log,
            commands::open_console,
            commands::storage,
            commands::clear_cache,
            commands::clear_logs,
            commands::repair_version,
            commands::update_fabric,
            commands::remove_version,
            commands::cancel_install,
            commands::stop_game,
            commands::crash_report,
            commands::forget_launcher_crash,
            commands::check_update,
            commands::install_update,
            commands::update_loaded,
            commands::restart,
            commands::licences,
            commands::open_link,
            commands::open_folder,
            commands::open_game_file,
        ])
        .run(tauri::generate_context!())
        .expect("error while running the Potent Client launcher");
}

/// A mistake in the program goes to the log. On the main thread it also ends the launcher, so the next start tells about it.
fn note_crashes(logs: PathBuf) {
    let usual = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        let what = info.to_string();
        if std::thread::current().name() == Some("main") {
            report::note_launcher_crash(&logs, &what);
        }
        tracing::error!("{what}");
        usual(info);
    }));
}

/// Tell the interface what the player does with the accounts in the running game.
async fn report_accounts(app: AppHandle) {
    let mut events = app.state::<Arc<Launcher>>().watch_accounts();
    while let Some(event) = events.next().await {
        if let Err(e) = app.emit("accounts", event) {
            tracing::warn!("could not tell the interface about the accounts: {e}");
        }
    }
}

/// Tell the interface about friends and messages.
async fn report_friends(app: AppHandle) {
    let mut friends = app.state::<Arc<Launcher>>().watch_friends();
    while friends.changed().await.is_ok() {
        let now = friends.borrow_and_update().clone();
        if let Err(e) = app.emit("friends", now) {
            tracing::warn!("could not tell the interface about friends: {e}");
        }
    }
}

/// Tell the interface about Potent+.
async fn report_modules(app: AppHandle) {
    let mut modules = app.state::<Arc<Launcher>>().watch_modules();
    while modules.changed().await.is_ok() {
        let now = modules.borrow_and_update().clone();
        if let Err(e) = app.emit("modules", now) {
            tracing::warn!("the window doesn't get the modules: {e}");
        }
    }
}

async fn report_plus(app: AppHandle) {
    let mut plus = app.state::<Arc<Launcher>>().watch_plus();
    while plus.changed().await.is_ok() {
        let now = plus.borrow_and_update().clone();
        if let Err(e) = app.emit("plus", now) {
            tracing::warn!("could not tell the interface about Potent+: {e}");
        }
    }
}

/// Tell the interface about installs and the running game as they change.
async fn report_game_status(app: AppHandle) {
    let mut status = app.state::<Arc<Launcher>>().watch_game();
    let mut before = status.borrow_and_update().clone();
    while status.changed().await.is_ok() {
        let now = status.borrow_and_update().clone();
        windows::follow_game(&app, &before, &now);
        before = now.clone();
        if let Err(e) = app.emit("game-status", now) {
            tracing::warn!("could not report the game's status: {e}");
        }
    }
}
