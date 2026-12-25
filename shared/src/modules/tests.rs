use serde_json::json;

use super::*;

fn with(part: &str, content: Value) -> Value {
    let mut module = json!({
        "format": 1, "name": "Test",
        "options": [{ "id": "main", "name": "Colour", "type": "color", "start": "#FF0000" }],
        "vars": { "n": "0", "word": "''" },
        "looks": { "world.sky": "main" },
    });
    module[part] = content;
    module
}

fn problem(part: &str, content: Value) -> String {
    let problems = problems(&with(part, content));
    assert!(!problems.is_empty(), "something is wrong");
    problems.join("\n")
}

fn works(formula: &str) -> bool {
    problems(&with("on", json!([{ "event": "hit", "if": formula, "do": [] }]))).is_empty()
}

#[test]
fn formulas_are_read_as_in_the_game() {
    for good in [
        "health < 5 && !on_ground",
        "since('hit') < 0.5 || key('left_shift')",
        "held == 'diamond_sword' ? true : n > -3",
        "contains('it\\'s ' + n, 'x')",
        "max(1, round(ping / 10) % 7) >= .5",
        "mix(main, #80FFFFFF, wave(2)) == rainbow(3)",
    ] {
        assert!(works(good), "{good}");
    }
    for bad in [
        "health",
        "health <",
        "health & on_ground",
        "nothing_like_this > 1",
        "min(1) > 0",
        "since('never') > 1",
        "key('any') ",
        "#12345 == main",
        "'open",
        "on_ground + 1 > 2",
        "1.2.3 > 1",
        "true true",
        "",
        "wave(2",
    ] {
        assert!(!works(bad), "{bad}");
    }
    assert!(!works(&"(".repeat(1900)));
    assert!(!works(&format!("{}1 > 0", "-".repeat(1900))));
}

#[test]
fn a_whole_module_works() {
    let module = json!({
        "format": 1, "name": "Everything", "about": "A bit of everything.",
        "options": [
            { "id": "size", "name": "Size", "type": "number", "start": 2, "from": 1, "to": 5, "step": 0.5 },
            { "id": "loud", "name": "Sound", "type": "switch", "start": true },
            { "id": "style", "name": "Style", "type": "choice", "start": "round", "choices": ["round", "square"] },
        ],
        "vars": { "n": 0, "last": "''" },
        "looks": { "particles.crit.color": "#FF00FF", "particles.crit.size": "size", "gui.hearts": "rainbow(4)" },
        "settings": { "crosshair.on": true, "hud.fps.corners": "style == 'round' ? 'rounded' : 'square'" },
        "hud": [{ "name": "Combo", "width": 60, "height": "20 * size", "at": "top", "y": 10, "if": "combo > 1", "draw": [
            { "shape": "text", "text": "combo + ' hits'", "x": 30, "y": 6, "align": "center", "opacity": "wave(1)" },
            { "shape": "repeat", "times": 3, "as": "row", "draw": [
                { "shape": "repeat", "times": 3, "draw": [{ "shape": "box", "x": "i * 4", "y": "row * 4", "w": 3, "h": 3, "color": "#FFFFFF" }] },
            ] },
            { "shape": "icon", "icon": "heart", "x": 5, "y": 5, "color": "#FF0000", "if": "health > 3" },
        ] }],
        "screen": [{ "shape": "edges", "color": "#80FF0000", "width": 20, "if": "health < 6" }],
        "on": [
            { "event": "crit", "if": "loud", "do": [
                { "action": "set", "var": "n", "to": "n + 1" },
                { "action": "sound", "sound": "'block.note_block.pling'", "pitch": "1 + n / 10" },
                { "action": "if", "if": "n > 5", "do": [{ "action": "show", "text": "'Wow'", "place": "title" }], "else": [] },
            ] },
            { "event": "every", "seconds": 5, "do": [{ "action": "set", "var": "last", "to": "held" }] },
            { "event": "key", "key": "g", "do": [{ "action": "flash", "color": "#40FFFFFF" }] },
            { "event": "when", "if": "health < 6", "do": [{ "action": "wait", "seconds": 1 }] },
        ],
    });
    assert_eq!(problems(&module), Vec::<String>::new());
}

#[test]
fn mistakes_are_named() {
    let has = |text: String, part: &str| assert!(text.contains(part), "{text}");
    has(problem("name", json!("")), "\"name\"");
    has(problem("format", json!(2)), "format");
    has(problem("servers", json!([])), "no \"servers\"");
    has(problem("looks", json!({ "world.moon": "#FFFFFF" })), "looks.world.moon");
    has(problem("looks", json!({ "world.sky": "health" })), "is a number and not a colour");
    has(problem("settings", json!({ "sprint.on": "true" })), "nothing called that");
    has(problem("settings", json!({ "hud.fps.corners": "'round'" })), "rounded");
    has(problem("settings", json!({ "hud.fps.corners": "square" })), "nothing is called square");
    has(problem("vars", json!({ "health": 1 })), "called health already");
    has(problem("vars", json!({ "a": 1, "b": "a" })), "nothing is called a");
    has(problem("vars", json!({ "main": 1 })), "called main already");
    has(problem("screen", json!([{ "shape": "star" }])), "one of bar, box");
    has(problem("screen", json!([{ "shape": "box", "x": 1, "y": 1, "w": 1, "h": 1 }])), "\"color\" is missing");
    has(
        problem("screen", json!([{ "shape": "box", "x": 1, "y": 1, "w": 1, "h": 1, "colour": "main" }])),
        "no \"colour\"",
    );
    has(problem("screen", json!([{ "shape": "text", "text": "Hello", "x": 1, "y": 1 }])), "nothing is called Hello");
    has(problem("screen", json!([{ "shape": "icon", "icon": "discord", "x": 1, "y": 1, "color": "main" }])), "no icon");
    has(problem("on", json!([{ "event": "attack", "do": [] }])), "no event \"attack\"");
    has(problem("on", json!([{ "event": "key", "key": "any", "do": [] }])), "no key");
    has(
        problem("on", json!([{ "event": "hit", "do": [{ "action": "chat", "text": "'hi'" }] }])),
        "\"action\" is one of",
    );
    has(problem("on", json!([{ "event": "hit", "do": [{ "action": "set", "var": "m", "to": "1" }] }])), "no var");
    has(
        problem("on", json!([{ "event": "hit", "do": [{ "action": "set", "var": "n", "to": "'1'" }] }])),
        "not a number",
    );
    has(
        problem("options", json!([{ "id": "a", "name": "A", "type": "number", "start": 9, "from": 1, "to": 5 }])),
        "\"start\"",
    );
    has(problem("name", json!("x".repeat(60_000))), "too large");
    let mut deep = json!([]);
    for _ in 0..20 {
        deep = json!([{ "shape": "group", "draw": deep }]);
    }
    has(problem("screen", deep), "inside of each other");
    assert!(!problems(&json!({ "format": 1, "name": "Nothing" })).is_empty());
    assert!(!problems(&json!([])).is_empty());
}

#[test]
fn options_only_take_what_fits() {
    let number = json!({ "type": "number", "from": 1, "to": 5 });
    assert!(fits(&number, &json!(3.5)) && !fits(&number, &json!(6)) && !fits(&number, &json!("3")));
    let color = json!({ "type": "color" });
    assert!(fits(&color, &json!("#80ffffff")) && !fits(&color, &json!("red")) && !fits(&color, &json!("rainbow(2)")));
    let choice = json!({ "type": "choice", "choices": ["a", "b"] });
    assert!(fits(&choice, &json!("b")) && !fits(&choice, &json!("c")) && !fits(&choice, &json!(null)));
}

#[test]
fn the_ai_learns_about_everything() {
    let text = pieces_for_ai();
    for part in [
        "health: number - 20 is ten hearts",
        "since(event): number",
        "level_up",
        "box { color: color",
        "world.sky: color",
        "crosshair:\n  ",
    ] {
        assert!(text.contains(part), "{part} is missing in\n{text}");
    }
    assert!(text.len() < 48_000, "{} bytes are expensive", text.len());
}

#[test]
#[ignore = "only to look at"]
fn show() {
    println!("{}", pieces_for_ai());
}

/// The game test uses the same file.
#[test]
fn what_the_launcher_writes_can_be_used() {
    let file: Value = serde_json::from_str(include_str!("example.json")).unwrap();
    let one = &file["modules"][0];
    assert_eq!(problems(&one["module"]), Vec::<String>::new());
    for option in one["module"]["options"].as_array().unwrap() {
        let id = option["id"].as_str().unwrap();
        assert!(one["values"].get(id).is_none_or(|value| fits(option, value)), "{id}");
    }
}

#[test]
fn single_particles_can_be_changed() {
    let with = |look: &str| json!({ "format": 1, "name": "One", "looks": { look: "2" } });
    assert_eq!(problems(&with("particles.soul_fire_flame.size")), Vec::<String>::new());
    assert_eq!(problems(&with("particles.breaking.amount")), Vec::<String>::new());
    assert!(!problems(&with("particles.blue_fire.size")).is_empty(), "there is no such particle");
}
