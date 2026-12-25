//! Modules: small additions to the game that the AI in the launcher makes for a player (Potent+).
//!
//! A module is a list of pieces that the client has built in, in JSON, with formulas for what changes. There is no code in it, so
//! it can't do anything that we haven't made a piece for: nothing reaches a server, and nothing shows what the player couldn't
//! see. `pieces.json` is what there is, for the AI, for the checks here, and for a test in the game that tries each of them.
//! `settings.json` is what the client's own features have; that test makes it.

mod formula;

use std::collections::{BTreeMap, BTreeSet};
use std::sync::LazyLock;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

pub const PIECES: &str = include_str!("pieces.json");
pub const SETTINGS: &str = include_str!("settings.json");
/// Raised, here and in the mod (`modules/Module.java`), when an older reader would misunderstand a module.
pub const FORMAT: u64 = 1;
/// Bytes of JSON.
pub const LARGEST: usize = 48 * 1024;
/// Letters in what the player writes.
pub const LONGEST_WISH: usize = 2000;
/// How many earlier wishes about the same module the AI gets to see.
pub const MOST_EARLIER: usize = 12;

const MOST_PROBLEMS: usize = 12;
const MOST_SHAPES: usize = 400;
const DEEPEST: usize = 10;
const PLACES: [&str; 9] =
    ["top_left", "top", "top_right", "left", "center", "right", "bottom_left", "bottom", "bottom_right"];

/// What the player wants.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Wish {
    pub text: String,
    /// The module to change, or nothing for a new one.
    #[serde(default)]
    pub module: Option<Value>,
    /// What the player has wished for in this module before, the oldest first.
    #[serde(default)]
    pub earlier: Vec<String>,
}

/// How much the player can still ask for.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Allowance {
    /// The server has an AI.
    pub ready: bool,
    pub left: u32,
    /// In 30 days.
    pub most: u32,
    /// These are the requests that come with Potent+, and not the free ones.
    #[serde(default)]
    pub plus: bool,
}

/// The answer to a [`Wish`].
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Made {
    /// What the AI says about it.
    pub says: String,
    /// Nothing if it can't be done, and then it says why.
    pub module: Option<Value>,
    pub allowance: Allowance,
    /// It was made with Potent+, so it only works with Potent+.
    #[serde(default = "with_plus")]
    pub plus: bool,
}

/// Before there were free requests, everything was made with Potent+.
pub fn with_plus() -> bool {
    true
}

/// What comes out of a formula.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Kind {
    Number,
    Bool,
    Color,
    Text,
}

impl Kind {
    fn of(word: &str) -> Option<Self> {
        Some(match word {
            "number" => Self::Number,
            "bool" | "switch" => Self::Bool,
            "color" | "tint" | "steady color" => Self::Color,
            "text" | "event" | "choice" => Self::Text,
            _ => return None,
        })
    }

    fn word(self) -> &'static str {
        match self {
            Self::Number => "number",
            Self::Bool => "yes or no",
            Self::Color => "colour",
            Self::Text => "text",
        }
    }
}

/// What a shape or an action takes: each name with its type, and whether it has to be there.
type Takes = BTreeMap<String, (String, bool)>;

struct Pieces {
    values: BTreeMap<String, Kind>,
    functions: BTreeMap<String, (Kind, Vec<String>)>,
    events: BTreeSet<String>,
    actions: BTreeMap<String, Takes>,
    shapes: BTreeMap<String, Takes>,
    looks: BTreeMap<String, Kind>,
    icons: BTreeSet<String>,
    settings: BTreeMap<String, (Kind, Vec<String>)>,
}

fn words(list: &Value) -> impl Iterator<Item = String> + '_ {
    list.as_array().into_iter().flatten().filter_map(|word| word.as_str().map(str::to_string))
}

fn read_pieces() -> Pieces {
    let all: Value = serde_json::from_str(PIECES).expect("pieces.json is JSON");
    let own: Value = serde_json::from_str(SETTINGS).expect("settings.json is JSON");
    let part = |name: &str| all[name].as_object().expect("pieces.json has all of its parts").iter();
    let kind = |word: &Value| Kind::of(word.as_str().unwrap_or_default()).expect("a known type");
    let takes = |piece: &Value| {
        let half = |at: usize, needed: bool| {
            piece[at]
                .as_object()
                .into_iter()
                .flatten()
                .map(move |(name, of)| (name.clone(), (of.as_str().unwrap_or_default().to_string(), needed)))
        };
        half(0, true).chain(half(1, false)).collect::<Takes>()
    };
    let mut looks = BTreeMap::new();
    let mut add_particles = |group: &str| {
        looks.insert(format!("{group}.color"), Kind::Color);
        looks.insert(format!("{group}.size"), Kind::Number);
        looks.insert(format!("{group}.amount"), Kind::Number);
    };
    words(&all["particle_names"]).for_each(|name| add_particles(&format!("particles.{name}")));
    part("looks").filter_map(|(name, _)| name.strip_suffix(".*")).for_each(add_particles);
    for (name, about) in part("looks") {
        match name.strip_suffix(".*") {
            Some(_) => {}
            None => {
                looks.insert(name.clone(), kind(&about[0]));
            }
        }
    }
    Pieces {
        values: part("values").map(|(name, about)| (name.clone(), kind(&about[0]))).collect(),
        functions: part("functions")
            .map(|(name, about)| (name.clone(), (kind(&about[0]), words(&about[1]).collect())))
            .collect(),
        events: part("events").map(|(name, _)| name.clone()).collect(),
        actions: part("actions").map(|(name, piece)| (name.clone(), takes(piece))).collect(),
        shapes: part("shapes").map(|(name, piece)| (name.clone(), takes(piece))).collect(),
        looks,
        icons: words(&own["icons"]).collect(),
        settings: own["settings"]
            .as_object()
            .into_iter()
            .flatten()
            .map(|(name, about)| (name.clone(), (kind(&about["type"]), words(&about["choices"]).collect())))
            .collect(),
    }
}

fn pieces() -> &'static Pieces {
    static PIECES: LazyLock<Pieces> = LazyLock::new(read_pieces);
    &PIECES
}

/// As the game calls its keys, with `_` instead of `.`.
fn is_key(name: &str) -> bool {
    const NAMED: &str = "space tab enter escape backspace insert delete home end page_up page_down up down left right \
        caps_lock num_lock scroll_lock print_screen pause menu left_shift right_shift left_control right_control left_alt \
        right_alt left_win right_win comma period slash semicolon apostrophe left_bracket right_bracket backslash \
        grave_accent minus equal mouse_left mouse_right mouse_middle";
    let is_one = name.len() == 1 && name.bytes().all(|letter| letter.is_ascii_lowercase() || letter.is_ascii_digit());
    let is_function = name.strip_prefix('f').and_then(|n| n.parse::<u8>().ok()).is_some_and(|n| (1..=25).contains(&n));
    let is_keypad = name.strip_prefix("keypad_").is_some_and(|n| n.len() == 1 && n.as_bytes()[0].is_ascii_digit());
    is_one || is_function || is_keypad || NAMED.split_ascii_whitespace().any(|known| known == name)
}

fn is_name(name: &str) -> bool {
    name.len() <= 32
        && name.starts_with(|first: char| first.is_ascii_lowercase())
        && name.bytes().all(|letter| letter.is_ascii_lowercase() || letter.is_ascii_digit() || letter == b'_')
}

/// Everything that is wrong with a module, in words that help the AI to correct it. Nothing if it can be used.
pub fn problems(module: &Value) -> Vec<String> {
    let size = serde_json::to_string(module).map_or(usize::MAX, |text| text.len());
    if size > LARGEST {
        return vec![format!("the module is too large: {size} bytes instead of at most {LARGEST}")];
    }
    let mut check = Check { problems: Vec::new(), options: BTreeMap::new(), vars: BTreeMap::new(), shapes: 0 };
    match module.as_object() {
        Some(module) => check.module(module),
        None => check.wrong("module", "it isn't an object"),
    }
    let more = check.problems.len().saturating_sub(MOST_PROBLEMS);
    check.problems.truncate(MOST_PROBLEMS);
    if more > 0 {
        check.problems.push(format!("and {more} more"));
    }
    check.problems
}

/// Whether the player can choose that for one of the module's options.
pub fn fits(option: &Value, value: &Value) -> bool {
    match option["type"].as_str().unwrap_or_default() {
        "color" => value.as_str().is_some_and(is_color),
        "number" => value.as_f64().is_some_and(|value| {
            option["from"].as_f64().is_none_or(|from| value >= from)
                && option["to"].as_f64().is_none_or(|to| value <= to)
        }),
        "switch" => value.is_boolean(),
        "text" => value.as_str().is_some_and(|text| text.chars().count() <= 100),
        "choice" => value.is_string() && option["choices"].as_array().is_some_and(|all| all.contains(value)),
        _ => false,
    }
}

fn is_color(text: &str) -> bool {
    text.strip_prefix('#')
        .is_some_and(|digits| matches!(digits.len(), 6 | 8) && digits.bytes().all(|digit| digit.is_ascii_hexdigit()))
}

/// The names from outside of a `repeat`, and its own.
struct Names<'a> {
    name: &'a str,
    outside: Option<&'a Names<'a>>,
}

impl Names<'_> {
    fn has(&self, name: &str) -> bool {
        self.name == name || self.outside.is_some_and(|names| names.has(name))
    }
}

struct Check {
    problems: Vec<String>,
    options: BTreeMap<String, Kind>,
    vars: BTreeMap<String, Kind>,
    shapes: usize,
}

type Object = Map<String, Value>;

impl Check {
    fn wrong(&mut self, place: &str, what: impl std::fmt::Display) {
        self.problems.push(format!("{place}: {what}"));
    }

    fn known(&mut self, place: &str, object: &Object, names: &[&str]) {
        for name in object.keys().filter(|name| !names.contains(&name.as_str())) {
            self.wrong(place, format!("there is no \"{name}\" here, only {}", names.join(", ")));
        }
    }

    fn words(&mut self, place: &str, object: &Object, name: &str, most: usize, needed: bool) {
        match object.get(name) {
            Some(Value::String(text)) if text.chars().count() <= most && !(needed && text.trim().is_empty()) => {}
            None if !needed => {}
            _ => self.wrong(place, format!("\"{name}\" has to be a text with at most {most} letters")),
        }
    }

    fn list<'a>(&mut self, place: &str, object: &'a Object, name: &str, most: usize) -> &'a [Value] {
        match object.get(name) {
            None => &[],
            Some(Value::Array(list)) if list.len() <= most => list,
            Some(_) => {
                self.wrong(place, format!("\"{name}\" has to be a list with at most {most} things"));
                &[]
            }
        }
    }

    fn object<'a>(&mut self, place: &str, value: &'a Value) -> Option<&'a Object> {
        if !value.is_object() {
            self.wrong(place, "this has to be an object");
        }
        value.as_object()
    }

    fn formula(&mut self, place: &str, value: &Value, names: Option<&Names<'_>>) -> Option<Kind> {
        let found = match value {
            Value::Number(_) => Ok(Kind::Number),
            Value::Bool(_) => Ok(Kind::Bool),
            Value::String(source) => {
                let (options, vars) = (&self.options, &self.vars);
                formula::check(source, &|name| {
                    if names.is_some_and(|names| names.has(name)) {
                        return Some(Kind::Number);
                    }
                    vars.get(name).or_else(|| options.get(name)).copied()
                })
            }
            _ => Err("a formula is a text, a number, or true or false".into()),
        };
        found.map_err(|problem| self.wrong(place, problem)).ok()
    }

    fn gives(&mut self, place: &str, value: &Value, wanted: Kind, names: Option<&Names<'_>>) {
        if let Some(found) = self.formula(place, value, names)
            && found != wanted
        {
            let hint = if wanted == Kind::Text { ". Texts need single quotes inside: \"'like this'\"" } else { "" };
            self.wrong(place, format!("{value} is a {} and not a {}{hint}", found.word(), wanted.word()));
        }
    }

    fn module(&mut self, module: &Object) {
        self.known(
            "module",
            module,
            &["format", "name", "about", "options", "vars", "looks", "settings", "hud", "screen", "on"],
        );
        if module.get("format").and_then(Value::as_u64) != Some(FORMAT) {
            self.wrong("module", format!("\"format\" has to be {FORMAT}"));
        }
        self.words("module", module, "name", 40, true);
        self.words("module", module, "about", 200, false);
        for (i, option) in self.list("module", module, "options", 20).iter().enumerate() {
            self.option(&format!("options[{i}]"), option);
        }
        self.start_vars(module);
        self.changes(module, "looks", |name| pieces().looks.get(name).map(|kind| (*kind, [].as_slice())));
        self.changes(module, "settings", |name| {
            pieces().settings.get(name).map(|(kind, choices)| (*kind, choices.as_slice()))
        });
        for (i, element) in self.list("module", module, "hud", 4).iter().enumerate() {
            self.element(&format!("hud[{i}]"), element);
        }
        self.shapes("screen", module.get("screen"), None, 0);
        for (i, on) in self.list("module", module, "on", 60).iter().enumerate() {
            self.event(&format!("on[{i}]"), on);
        }
        if !["looks", "settings", "hud", "screen", "on"].iter().any(|part| {
            module.get(*part).is_some_and(|part| {
                part.as_array().is_some_and(|list| !list.is_empty())
                    || part.as_object().is_some_and(|all| !all.is_empty())
            })
        }) {
            self.wrong("module", "it doesn't do anything");
        }
    }

    fn new_name(&mut self, place: &str, name: &str) -> bool {
        let good = is_name(name) && !matches!(name, "true" | "false");
        if !good {
            self.wrong(place, format!("\"{name}\" isn't a name: small letters, digits and _ only"));
        } else if pieces().values.contains_key(name) || self.options.contains_key(name) || self.vars.contains_key(name)
        {
            self.wrong(place, format!("something else is called {name} already"));
            return false;
        }
        good
    }

    fn option(&mut self, place: &str, option: &Value) {
        let Some(about) = self.object(place, option) else { return };
        self.known(place, about, &["id", "name", "type", "start", "from", "to", "step", "choices"]);
        self.words(place, about, "name", 40, true);
        let id = option["id"].as_str().unwrap_or_default();
        let kind = option["type"].as_str().filter(|kind| *kind != "bool").and_then(Kind::of);
        let Some(kind) = kind else {
            return self.wrong(place, "\"type\" is color, number, switch, text or choice");
        };
        if self.new_name(place, id) {
            self.options.insert(id.to_string(), kind);
        }
        if option["type"] == "number" {
            let (from, to) = (option["from"].as_f64(), option["to"].as_f64());
            if !matches!((from, to), (Some(from), Some(to)) if from < to) {
                self.wrong(place, "a number needs \"from\" and \"to\"");
            }
            if !option["step"].is_null() && option["step"].as_f64().is_none_or(|step| step <= 0.0) {
                self.wrong(place, "\"step\" has to be more than 0");
            }
        }
        if option["type"] == "choice" && !(2..=20).contains(&words(&option["choices"]).count()) {
            self.wrong(place, "a choice needs \"choices\", a list of 2 to 20 texts");
        }
        if !fits(option, &option["start"]) {
            self.wrong(
                place,
                format!("\"start\" can't be {}. It is a plain value here and not a formula", option["start"]),
            );
        }
    }

    fn start_vars(&mut self, module: &Object) {
        let Some(vars) = module.get("vars") else { return };
        let Some(vars) = self.object("vars", vars) else { return };
        if vars.len() > 40 {
            self.wrong("vars", "there are more than 40");
        }
        // The order in a JSON object doesn't mean anything, so they can't use each other.
        let mut all = BTreeMap::new();
        for (name, start) in vars {
            let place = format!("vars.{name}");
            if let Some(kind) = self.formula(&place, start, None)
                && self.new_name(&place, name)
            {
                all.insert(name.clone(), kind);
            }
        }
        self.vars = all;
    }

    fn changes(&mut self, module: &Object, part: &str, find: impl Fn(&str) -> Option<(Kind, &'static [String])>) {
        let Some(all) = module.get(part) else { return };
        let Some(all) = self.object(part, all) else { return };
        for (name, value) in all {
            let place = format!("{part}.{name}");
            let Some((kind, choices)) = find(name) else {
                self.wrong(&place, "there is nothing called that");
                continue;
            };
            self.gives(&place, value, kind, None);
            if let Some(chosen) = value.as_str().and_then(formula::literal)
                && !choices.is_empty()
                && !choices.iter().any(|choice| choice == chosen)
            {
                self.wrong(&place, format!("it can only be {}", choices.join(", ")));
            }
        }
    }

    fn element(&mut self, place: &str, element: &Value) {
        let Some(about) = self.object(place, element) else { return };
        self.known(place, about, &["name", "width", "height", "at", "x", "y", "if", "draw"]);
        self.words(place, about, "name", 40, true);
        for (name, kind, needed) in [
            ("width", Kind::Number, true),
            ("height", Kind::Number, true),
            ("x", Kind::Number, false),
            ("y", Kind::Number, false),
            ("if", Kind::Bool, false),
        ] {
            match about.get(name) {
                Some(value) => self.gives(&format!("{place}.{name}"), value, kind, None),
                None if needed => self.wrong(place, format!("\"{name}\" is missing")),
                None => {}
            }
        }
        if !element["at"].is_null() && !element["at"].as_str().is_some_and(|at| PLACES.contains(&at)) {
            self.wrong(place, format!("\"at\" is one of {}", PLACES.join(", ")));
        }
        if element["draw"].as_array().is_none_or(Vec::is_empty) {
            self.wrong(place, "\"draw\" is missing");
        }
        self.shapes(&format!("{place}.draw"), about.get("draw"), None, 0);
    }

    fn shapes(&mut self, place: &str, list: Option<&Value>, names: Option<&Names<'_>>, depth: usize) {
        let Some(list) = list else { return };
        let Some(list) = list.as_array() else { return self.wrong(place, "this has to be a list of shapes") };
        self.shapes += list.len();
        if self.shapes > MOST_SHAPES || depth > DEEPEST {
            return self
                .wrong(place, format!("there are more than {MOST_SHAPES} shapes, or too many inside of each other"));
        }
        for (i, shape) in list.iter().enumerate() {
            self.piece(&format!("{place}[{i}]"), "shape", &pieces().shapes, shape, names, depth);
        }
    }

    fn actions(&mut self, place: &str, list: &Value, depth: usize) {
        let Some(list) = list.as_array() else { return self.wrong(place, "this has to be a list of actions") };
        if list.len() > 100 || depth > DEEPEST {
            return self.wrong(place, "there are too many actions");
        }
        for (i, action) in list.iter().enumerate() {
            self.piece(&format!("{place}[{i}]"), "action", &pieces().actions, action, None, depth);
        }
    }

    /// A shape or an action.
    fn piece(
        &mut self,
        place: &str,
        what: &str,
        all: &BTreeMap<String, Takes>,
        piece: &Value,
        names: Option<&Names<'_>>,
        depth: usize,
    ) {
        let Some(about) = self.object(place, piece) else { return };
        let kind = piece[what].as_str().unwrap_or_default();
        let Some(takes) = all.get(kind) else {
            let known: Vec<_> = all.keys().map(String::as_str).collect();
            return self.wrong(place, format!("\"{what}\" is one of {}", known.join(", ")));
        };
        let place = format!("{place} ({kind})");
        for (name, (_, needed)) in takes {
            if *needed && !about.contains_key(name) {
                self.wrong(&place, format!("\"{name}\" is missing"));
            }
        }
        for (name, value) in about.iter().filter(|(name, _)| *name != what) {
            let inside = format!("{place}.{name}");
            match (what, name.as_str(), takes.get(name)) {
                ("shape", "if", None) => self.gives(&inside, value, Kind::Bool, names),
                ("shape", "opacity", None) => self.gives(&inside, value, Kind::Number, names),
                (_, _, Some((wanted, _))) => self.part(&inside, piece, name, value, wanted, names, depth),
                _ => {
                    let known: Vec<_> = takes.keys().map(String::as_str).collect();
                    self.wrong(&place, format!("there is no \"{name}\" here, only {}", known.join(", ")));
                }
            }
        }
    }

    #[expect(clippy::too_many_arguments, reason = "all of them say where we are")]
    fn part(
        &mut self,
        place: &str,
        piece: &Value,
        name: &str,
        value: &Value,
        wanted: &str,
        names: Option<&Names<'_>>,
        depth: usize,
    ) {
        if let Some(kind) = Kind::of(wanted) {
            return self.gives(place, value, kind, names);
        }
        let word = value.as_str().unwrap_or_default();
        match (wanted, name) {
            ("actions", _) => self.actions(place, value, depth + 1),
            ("shapes", _) if piece["shape"] == "repeat" => {
                let own = piece["as"].as_str().unwrap_or("i");
                self.shapes(place, Some(value), Some(&Names { name: own, outside: names }), depth + 1);
            }
            ("shapes", _) => self.shapes(place, Some(value), names, depth + 1),
            (_, "var") if self.vars.contains_key(word) => {}
            (_, "var") => self.wrong(place, format!("there is no var called {value}")),
            // Whatever that var is.
            ("any", _) => {
                if let Some(kind) = piece["var"].as_str().and_then(|var| self.vars.get(var)).copied() {
                    self.gives(place, value, kind, names);
                }
            }
            (_, "icon") if pieces().icons.contains(word) => {}
            (_, "icon") => self.wrong(place, format!("there is no icon {value}. It is written without single quotes")),
            (_, "as") if is_name(word) && !pieces().values.contains_key(word) => {}
            (_, "as") => self.wrong(place, format!("{value} can't be a name")),
            (choices, _) if choices.split('|').any(|choice| choice == word) => {}
            (choices, _) => {
                self.wrong(place, format!("it is one of {}, without single quotes", choices.replace('|', ", ")));
            }
        }
    }

    fn event(&mut self, place: &str, on: &Value) {
        let Some(about) = self.object(place, on) else { return };
        let event = on["event"].as_str().unwrap_or_default();
        let own = match event {
            "every" => Some("seconds"),
            "key" => Some("key"),
            "when" => Some("if"),
            _ if pieces().events.contains(event) => None,
            _ => return self.wrong(place, format!("there is no event {}", on["event"])),
        };
        let place = &format!("{place} ({event})");
        let mut known = vec!["event", "if", "do"];
        known.extend(own.filter(|own| *own != "if"));
        self.known(place, about, &known);
        if let Some(own) = own.filter(|own| !about.contains_key(*own)) {
            self.wrong(place, format!("\"{own}\" is missing"));
        }
        if let Some(needed) = about.get("if") {
            self.gives(&format!("{place}.if"), needed, Kind::Bool, None);
        }
        match about.get(own.unwrap_or_default()) {
            Some(seconds) if event == "every" => self.gives(&format!("{place}.seconds"), seconds, Kind::Number, None),
            Some(key) if event == "key" && !key.as_str().is_some_and(is_key) => {
                self.wrong(place, format!("there is no key {key}"));
            }
            _ => {}
        }
        self.actions(&format!("{place}.do"), &on["do"], 0);
    }
}

/// Everything that a module can have, for the AI. Short, because every request pays for it.
pub fn pieces_for_ai() -> String {
    let all: Value = serde_json::from_str(PIECES).expect("pieces.json is JSON");
    let own: Value = serde_json::from_str(SETTINGS).expect("settings.json is JSON");
    let mut text = String::new();
    let part = |name: &str| all[name].as_object().into_iter().flatten();
    let line = |text: &mut String, start: String, about: &Value| {
        let about = about.as_str().unwrap_or_default();
        text.push_str(&start);
        if !about.is_empty() {
            text.push_str(" - ");
            text.push_str(about);
        }
        text.push('\n');
    };
    let of = |value: &Value| value.as_str().unwrap_or_default().to_string();
    text.push_str("## Values\n");
    part("values").for_each(|(name, about)| line(&mut text, format!("{name}: {}", of(&about[0])), &about[1]));
    text.push_str("\n## Functions\n");
    part("functions").for_each(|(name, about)| {
        let takes = words(&about[1]).collect::<Vec<_>>().join(", ");
        line(&mut text, format!("{name}({takes}): {}", of(&about[0])), &about[2]);
    });
    text.push_str("\n## Events\n");
    part("events").for_each(|(name, about)| line(&mut text, name.clone(), about));
    part("special_events").for_each(|(name, about)| line(&mut text, name.clone(), about));
    for (title, name) in [("Actions", "actions"), ("Shapes", "shapes")] {
        text.push_str(&format!("\n## {title} (what is in [brackets] can be left out)\n"));
        part(name).for_each(|(name, about)| {
            let list = |half: &Value| -> Vec<String> {
                half.as_object()
                    .into_iter()
                    .flatten()
                    .map(|(name, of)| format!("{name}: {}", of.as_str().unwrap_or_default()))
                    .collect()
            };
            let mut takes = list(&about[0]);
            takes.extend(list(&about[1]).into_iter().map(|one| format!("[{one}]")));
            line(&mut text, format!("{name} {{ {} }}", takes.join(", ")), &about[2]);
        });
    }
    text.push_str("Every shape can also have [if: bool] and [opacity: number, 0 to 1].\n\n## Icons\n");
    text.push_str(&words(&own["icons"]).collect::<Vec<_>>().join(" "));
    text.push_str("\n\n## Looks\n\"particles\" stands for three looks: .color (a color), .size and .amount (numbers, 1 is normal). \
        The game's own name of a single particle works in the same way and wins over its group, such as particles.soul_fire_flame.color, \
        and also particles.breaking.* (pieces of a broken block) and particles.mining.* (while it is mined).\n");
    part("looks").for_each(|(name, about)| line(&mut text, format!("{name}: {}", of(&about[0])), &about[1]));
    text.push_str("\n## Settings\n");
    // The options of a feature are together, so its name is only there once.
    let mut group = "";
    let settings = own["settings"].as_object();
    let mut groups: BTreeMap<&str, Vec<(&str, &Value)>> = BTreeMap::new();
    for (id, about) in settings.into_iter().flatten() {
        let (of, name) = id.rsplit_once('.').unwrap_or(("", id));
        groups.entry(of).or_default().push((name, about));
    }
    for (of, options) in groups {
        for (name, about) in options {
            if group != of {
                group = of;
                text.push_str(&format!("{of}:\n"));
            }
            let mut kind = about["type"].as_str().unwrap_or_default().to_string();
            if let (Some(from), Some(to)) = (about["from"].as_f64(), about["to"].as_f64()) {
                kind = format!("number {from}..{to}");
            } else if about["choices"].is_array() {
                kind = words(&about["choices"]).map(|choice| format!("'{choice}'")).collect::<Vec<_>>().join("|");
            }
            line(&mut text, format!("  .{name}: {kind}"), &about["name"]);
        }
    }
    text
}

#[cfg(test)]
mod tests;
