//! The launcher's windows: what they do when the game starts and ends, and the console.

use std::path::PathBuf;
use std::sync::Arc;

use potent_launcher_core::Launcher;
use potent_launcher_core::game::{Activity, GameStatus};
use potent_shared::settings::OnGameStart;
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindowBuilder, Window, WindowEvent};

const MAIN: &str = "main";
const CONSOLE: &str = "console";

/// Where the web engine keeps its data. Every window has to use the same folder.
pub struct WebviewFolder(pub PathBuf);

/// Show the console, or bring it to the front if it is open.
pub fn open_console(app: &AppHandle) -> tauri::Result<()> {
    if let Some(window) = app.get_webview_window(CONSOLE) {
        window.unminimize()?;
        window.show()?;
        return window.set_focus();
    }
    // Hidden until its page has loaded, like the main window.
    WebviewWindowBuilder::new(app, CONSOLE, WebviewUrl::App("console.html".into()))
        .title("Potent Client console")
        .inner_size(920.0, 560.0)
        .min_inner_size(520.0, 300.0)
        .visible(false)
        // The page draws its own frame, as in the main window.
        .decorations(false)
        .data_directory(app.state::<WebviewFolder>().0.clone())
        .build()?;
    Ok(())
}

/// Without its main window the launcher is closed, also if the console is still open.
pub fn on_event(window: &Window, event: &WindowEvent) {
    if window.label() == MAIN && matches!(event, WindowEvent::Destroyed) {
        window.app_handle().exit(0);
    }
}

/// Do with the windows what the settings say when the game starts or ends.
pub fn follow_game(app: &AppHandle, before: &GameStatus, now: &GameStatus) {
    let is_running = |status: &GameStatus| matches!(status.activity, Activity::Running { .. });
    let settings = app.state::<Arc<Launcher>>().launcher_settings();
    let result = match (is_running(before), is_running(now)) {
        (false, true) => started(app, settings.open_console, settings.on_game_start),
        // How it ended is known by now.
        (true, false) => {
            let crashed = now.last_exit.as_ref().is_some_and(|exit| exit.crashed) || now.error.is_some();
            if settings.quit_after_game && !crashed {
                app.exit(0);
                return;
            }
            ended(app, settings.close_console && !crashed, settings.front_after_game || crashed)
        }
        _ => Ok(()),
    };
    if let Err(e) = result {
        tracing::warn!("a window doesn't follow the game: {e}");
    }
}

fn started(app: &AppHandle, console: bool, main: OnGameStart) -> tauri::Result<()> {
    if console {
        open_console(app)?;
    }
    let Some(window) = app.get_webview_window(MAIN) else { return Ok(()) };
    match main {
        OnGameStart::Keep => Ok(()),
        OnGameStart::Minimize => window.minimize(),
        OnGameStart::Hide => window.hide(),
    }
}

fn ended(app: &AppHandle, close_console: bool, front: bool) -> tauri::Result<()> {
    if close_console && let Some(console) = app.get_webview_window(CONSOLE) {
        console.close()?;
    }
    let Some(window) = app.get_webview_window(MAIN) else { return Ok(()) };
    // A hidden one has no other way back.
    if front || !window.is_visible()? {
        window.show()?;
        window.unminimize()?;
        window.set_focus()?;
    }
    Ok(())
}
