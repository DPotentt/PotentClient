//! The player's modules: small additions to the game that our server's AI makes from what they wish for.
//!
//! They are kept here, with their earlier versions. The game gets a file with those that are switched on, and takes over every change
//! while it runs. Everybody can have a few made. What was made with Potent+ only works with Potent+: without it, it stays here, but the
//! game doesn't get it.

use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use potent_shared::modules::{self, Allowance, MOST_EARLIER, Made, Wish};
use potent_shared::paths::DataDir;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};
use tokio::sync::watch;

use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::plus::Plus;

/// Raised, here and in the mod (`modules/Modules.java`), when an older reader would misunderstand the file.
const FORMAT: u32 = 1;
const MOST_MODULES: usize = 60;
const MOST_VERSIONS: usize = 20;

/// A module as it was before the player had it changed.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Version {
    module: Value,
    wishes: Vec<String>,
    says: String,
    #[serde(default = "modules::with_plus")]
    plus: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct Saved {
    id: String,
    on: bool,
    module: Value,
    /// What the player has chosen for its options.
    #[serde(default)]
    values: Map<String, Value>,
    #[serde(default)]
    wishes: Vec<String>,
    /// What the AI said about it at last.
    #[serde(default)]
    says: String,
    #[serde(default)]
    before: Vec<Version>,
    /// It was made with Potent+, and only works with it.
    #[serde(default = "modules::with_plus")]
    plus: bool,
}

impl Saved {
    /// Choices for options that are still there and can still be that.
    fn keep_what_fits(&mut self) {
        let options = self.module["options"].as_array().cloned().unwrap_or_default();
        self.values.retain(|id, value| options.iter().any(|one| one["id"] == **id && modules::fits(one, value)));
    }
}

/// One module, as the launcher shows it.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct ModuleView {
    pub id: String,
    pub on: bool,
    pub name: String,
    pub about: String,
    pub options: Value,
    pub values: Map<String, Value>,
    pub wishes: Vec<String>,
    pub says: String,
    /// There is an earlier version to go back to.
    pub can_undo: bool,
    /// It was made with Potent+, which the player doesn't have any more.
    pub locked: bool,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
pub struct ModulesView {
    /// The newest first.
    pub modules: Vec<ModuleView>,
    /// Nothing until the server has said so.
    pub allowance: Option<Allowance>,
    /// Goes up with every change.
    pub version: u64,
}

/// What the player can do with a module without the AI.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "do", rename_all = "snake_case")]
pub enum ModuleChange {
    Switch {
        on: bool,
    },
    /// Without a value, the option is as it was at first.
    Set {
        option: String,
        value: Option<Value>,
    },
    /// Back to how it was before the last wish.
    Undo,
    Delete,
}

/// What came of a wish.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct WishDone {
    pub says: String,
    /// The module that was made or changed. Nothing if the AI only had something to say.
    pub module: Option<String>,
}

#[derive(Debug)]
pub struct Modules {
    data: DataDir,
    plus: Arc<Plus>,
    saved: Mutex<Vec<Saved>>,
    allowance: Mutex<Option<Allowance>>,
    view: watch::Sender<ModulesView>,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

fn gone() -> CoreError {
    CoreError::Invalid("That module isn't there any more.".into())
}

impl Modules {
    pub fn new(data: DataDir, plus: Arc<Plus>) -> Self {
        let modules = Self {
            data,
            plus,
            saved: Mutex::default(),
            allowance: Mutex::default(),
            view: watch::Sender::new(ModulesView::default()),
        };
        *lock(&modules.saved) = modules.read();
        modules.show();
        modules
    }

    fn file(&self) -> PathBuf {
        self.data.root().join("modules.json")
    }

    fn read(&self) -> Vec<Saved> {
        let file = self.file();
        let Ok(bytes) = std::fs::read(&file) else { return Vec::new() };
        match serde_json::from_slice(&bytes) {
            Ok(saved) => saved,
            Err(e) => {
                tracing::warn!("{} can't be read, so it is kept beside the new one: {e}", file.display());
                let _ = std::fs::rename(&file, file.with_extension("json.damaged"));
                Vec::new()
            }
        }
    }

    pub fn view(&self) -> ModulesView {
        self.view.borrow().clone()
    }

    pub fn watch(&self) -> watch::Receiver<ModulesView> {
        self.view.subscribe()
    }

    /// Whether the player has Potent+. Nothing until that is known.
    fn member(&self) -> Option<bool> {
        let plus = self.plus.view();
        (plus.member || plus.offer.is_some()).then_some(plus.member)
    }

    fn show(&self) {
        let locked = self.member() == Some(false);
        let text = |module: &Value, name: &str| module[name].as_str().unwrap_or_default().to_string();
        let view = |one: &Saved| ModuleView {
            id: one.id.clone(),
            on: one.on,
            name: text(&one.module, "name"),
            about: text(&one.module, "about"),
            options: one.module["options"].as_array().map_or_else(|| json!([]), |all| json!(all)),
            values: one.values.clone(),
            wishes: one.wishes.clone(),
            says: one.says.clone(),
            can_undo: !one.before.is_empty(),
            locked: one.plus && locked,
        };
        let modules = lock(&self.saved).iter().rev().map(view).collect();
        let allowance = lock(&self.allowance).clone();
        self.view.send_modify(|view| *view = ModulesView { modules, allowance, version: view.version + 1 });
    }

    /// Give the game what is switched on. Until it is known whether the player has Potent+, it keeps what it has got from it.
    fn tell_the_game(&self) {
        let file = self.data.client_dir().join("modules.json");
        let member = self.member();
        let there: Value = match member {
            None => std::fs::read(&file).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default(),
            Some(_) => Value::Null,
        };
        let has = |id: &str| there["modules"].as_array().is_some_and(|all| all.iter().any(|one| one["id"] == id));
        let on: Vec<Value> = lock(&self.saved)
            .iter()
            // Another release may know fewer pieces.
            .filter(|one| one.on && (!one.plus || member.unwrap_or_else(|| has(&one.id))))
            .filter(|one| modules::problems(&one.module).is_empty())
            .map(|one| json!({ "id": one.id, "values": one.values, "module": one.module }))
            .collect();
        if on.is_empty() && !file.exists() {
            return;
        }
        let bytes = serde_json::to_vec(&json!({ "format": FORMAT, "modules": on })).unwrap_or_default();
        if !std::fs::read(&file).is_ok_and(|there| there == bytes)
            && let Err(e) = fsutil::write_atomic(&file, &bytes)
        {
            tracing::warn!("{} can't be written: {e}", file.display());
        }
    }

    /// Change the list, save it, and tell the game and the launcher's window.
    async fn change<T: Send + 'static>(
        self: &Arc<Self>,
        work: impl FnOnce(&mut Vec<Saved>) -> Result<T> + Send + 'static,
    ) -> Result<T> {
        let modules = Arc::clone(self);
        let done = tokio::task::spawn_blocking(move || {
            let done = {
                let mut saved = lock(&modules.saved);
                let mut next = saved.clone();
                let done = work(&mut next)?;
                let file = modules.file();
                let bytes = serde_json::to_vec_pretty(&next).unwrap_or_default();
                fsutil::write_atomic(&file, &bytes).map_err(|e| CoreError::io(&file, e))?;
                *saved = next;
                done
            };
            modules.tell_the_game();
            modules.show();
            Ok(done)
        });
        done.await.map_err(|e| CoreError::Invalid(e.to_string()))?
    }

    /// Keep the game right when the player gets Potent+, or has it no more, for as long as the launcher runs.
    pub async fn run(self: Arc<Self>) {
        let mut plus = self.plus.watch();
        loop {
            plus.borrow_and_update();
            let modules = Arc::clone(&self);
            let told = tokio::task::spawn_blocking(move || {
                modules.tell_the_game();
                modules.show();
            });
            let _ = told.await;
            if plus.changed().await.is_err() {
                return;
            }
        }
    }

    fn learned(&self, allowance: Option<Allowance>) {
        *lock(&self.allowance) = allowance;
        self.show();
    }

    /// Ask the server how many wishes are left. It only knows players who have wished for something before, or been on the page Potent+.
    pub async fn check(&self) -> Result<()> {
        self.learned(self.plus.look::<Allowance>("/v1/modules/allowance").await?);
        Ok(())
    }

    /// Have a module made, or changed if `id` is one. It takes the AI up to some minutes.
    pub async fn wish(self: &Arc<Self>, text: String, id: Option<String>) -> Result<WishDone> {
        let text = text.trim().to_string();
        if text.is_empty() {
            return Err(CoreError::Invalid("Say what you would like to have.".into()));
        }
        if text.chars().count() > modules::LONGEST_WISH {
            return Err(CoreError::Invalid(format!(
                "That is too long. {} letters are possible.",
                modules::LONGEST_WISH
            )));
        }
        let mut wish = Wish { text: text.clone(), ..Wish::default() };
        {
            let saved = lock(&self.saved);
            if let Some(id) = &id {
                let one = saved.iter().find(|one| one.id == *id).ok_or_else(gone)?;
                if one.plus && self.member() == Some(false) {
                    return Err(CoreError::Invalid(
                        "This module was made with Potent+, so it can only be changed with Potent+.".into(),
                    ));
                }
                wish.module = Some(one.module.clone());
                wish.earlier = one.wishes[one.wishes.len().saturating_sub(MOST_EARLIER)..].to_vec();
            } else if saved.len() >= MOST_MODULES {
                return Err(CoreError::Invalid(format!("You have {MOST_MODULES} modules. Delete some of them first.")));
            }
        }
        let Made { says, module, allowance, plus } = self.plus.ask("/v1/modules/make", &wish).await?;
        self.learned(Some(allowance));
        let Some(module) = module else { return Ok(WishDone { says, module: None }) };
        if let Some(problem) = modules::problems(&module).first() {
            tracing::warn!("the server sent a module that can't be used: {problem}");
            return Err(CoreError::Invalid("That module needs a newer Potent Client. Update it first.".into()));
        }
        let words = says.clone();
        let made = self.change(move |all| {
            if let Some(one) = id.as_ref().and_then(|id| all.iter_mut().find(|one| one.id == *id)) {
                let module = std::mem::replace(&mut one.module, module);
                one.before.push(Version {
                    module,
                    wishes: one.wishes.clone(),
                    says: std::mem::replace(&mut one.says, words),
                    plus: std::mem::replace(&mut one.plus, plus),
                });
                if one.before.len() > MOST_VERSIONS {
                    one.before.remove(0);
                }
                one.wishes.push(text);
                one.on = true;
                one.keep_what_fits();
                return Ok(one.id.clone());
            }
            // Or the player has deleted it while they waited. Then it is a new one.
            let number =
                all.iter().filter_map(|one| one.id.strip_prefix('m')?.parse::<u64>().ok()).max().unwrap_or(0) + 1;
            let id = format!("m{number}");
            all.push(Saved {
                id: id.clone(),
                on: true,
                module,
                values: Map::new(),
                wishes: vec![text],
                says: words,
                before: Vec::new(),
                plus,
            });
            Ok(id)
        });
        Ok(WishDone { says, module: Some(made.await?) })
    }

    async fn change_one(
        self: &Arc<Self>,
        id: String,
        work: impl FnOnce(&mut Saved) -> Result<()> + Send + 'static,
    ) -> Result<()> {
        self.change(move |all| work(all.iter_mut().find(|one| one.id == id).ok_or_else(gone)?)).await
    }

    pub async fn switch(self: &Arc<Self>, id: String, on: bool) -> Result<()> {
        self.change_one(id, move |one| {
            one.on = on;
            Ok(())
        })
        .await
    }

    /// Choose something for one of a module's options. `None` is what it begins with.
    pub async fn set(self: &Arc<Self>, id: String, option: String, value: Option<Value>) -> Result<()> {
        self.change_one(id, move |one| {
            let Some(value) = value else {
                one.values.remove(&option);
                return Ok(());
            };
            let about = one.module["options"].as_array().into_iter().flatten().find(|about| about["id"] == *option);
            if !about.is_some_and(|about| modules::fits(about, &value)) {
                return Err(CoreError::Invalid("That can't be chosen here.".into()));
            }
            one.values.insert(option, value);
            Ok(())
        })
        .await
    }

    /// Back to how it was before the last wish.
    pub async fn undo(self: &Arc<Self>, id: String) -> Result<()> {
        self.change_one(id, |one| {
            let Version { module, wishes, says, plus } =
                one.before.pop().ok_or_else(|| CoreError::Invalid("There is nothing before this.".into()))?;
            (one.module, one.wishes, one.says, one.plus) = (module, wishes, says, plus);
            one.keep_what_fits();
            Ok(())
        })
        .await
    }

    pub async fn delete(self: &Arc<Self>, id: String) -> Result<()> {
        self.change(move |all| {
            all.retain(|one| one.id != id);
            Ok(())
        })
        .await
    }
}
