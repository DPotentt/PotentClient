//! A pretend Claude. What it answers depends on some words in the question.

use serde_json::{Value, json};

use crate::http::{Reply, Request};

const COLOURS: [(&str, &str); 6] = [
    ("green", "#22C55E"),
    ("blue", "#3B82F6"),
    ("pink", "#EC4899"),
    ("red", "#EF4444"),
    ("gold", "#FACC15"),
    ("purple", "#A855F7"),
];

fn module(wish: &str) -> Value {
    let color = COLOURS.iter().find(|(name, _)| wish.contains(name)).map_or("#A855F7", |(_, hex)| hex);
    json!({
        "format": 1,
        "name": "Bright crits",
        "about": "Critical hits throw large sparks, and a counter shows your combo.",
        "options": [
            { "id": "main_color", "name": "Colour", "type": "color", "start": color },
            { "id": "size", "name": "Size of the sparks", "type": "number", "start": 2, "from": 1, "to": 5, "step": 0.5 },
            { "id": "loud", "name": "Sound", "type": "switch", "start": true },
            { "id": "words", "name": "Text", "type": "text", "start": "Combo" },
            { "id": "style", "name": "Corners", "type": "choice", "start": "round", "choices": ["round", "square"] },
        ],
        "looks": { "particles.crit.color": "main_color", "particles.crit.size": "size" },
        "hud": [{ "name": "Combo", "width": 70, "height": 18, "at": "top", "y": 30, "if": "combo > 1", "draw": [
            { "shape": "box", "x": 0, "y": 0, "w": 70, "h": 18, "color": "#99000000", "radius": "style == 'round' ? 4 : 0" },
            { "shape": "text", "text": "words + ' ' + combo", "x": 35, "y": 9, "align": "center", "color": "main_color" },
        ] }],
        "on": [{ "event": "crit", "if": "loud", "do": [{ "action": "sound", "sound": "'block.note_block.pling'", "volume": 0.4 }] }],
    })
}

/// As Anthropic's API does it. `broken` in the question gives a module with a mistake that is only corrected when it is told, `never
/// right` one that stays wrong, `cheat` only words, `refuse` a refusal, and `slow` takes some seconds.
pub fn answer(request: &Request) -> Option<Reply> {
    let path = request.path.strip_prefix("/claude/v1/")?;
    let error = |status, kind: &str| {
        Some(Reply::json(status, &json!({ "type": "error", "error": { "type": kind, "message": "pretend" } })))
    };
    if request.header("x-api-key") != Some("pretend key") {
        return error(401, "authentication_error");
    }
    if let Some(model) = path.strip_prefix("models/") {
        let known = model.starts_with("claude-");
        return if known { Some(Reply::json(200, &json!({ "id": model }))) } else { error(404, "not_found_error") };
    }
    if path != "messages" {
        return None;
    }
    let body = request.json();
    let messages = body["messages"].as_array()?;
    let system = body["system"][0]["text"].as_str().unwrap_or_default();
    if request.header("anthropic-version").is_none() || body["max_tokens"].as_u64().is_none() || system.len() < 1000 {
        return error(400, "invalid_request_error");
    }
    let whole = messages.first()?["content"].as_str().unwrap_or_default().to_lowercase();
    // The last paragraph is what the player wants now.
    let wish = whole.rsplit('\n').next().unwrap_or_default();
    if wish.contains("slow") {
        std::thread::sleep(std::time::Duration::from_secs(4));
    }
    let mut made = module(wish);
    if wish.contains("never right") || wish.contains("broken") && messages.len() == 1 {
        made["looks"]["world.moon"] = json!("main_color");
    }
    let text = if wish.contains("cheat") {
        "I can't make something that shows ores, because that would get you banned. I could make blocks that you look at show their name.".into()
    } else {
        format!("Your critical hits are bright now, and a counter shows your combo.\n\n```json\n{made}\n```")
    };
    let refused = wish.contains("refuse");
    Some(Reply::json(
        200,
        &json!({
            "id": "msg_1", "type": "message", "role": "assistant", "model": body["model"],
            "content": if refused { json!([]) } else { json!([{ "type": "thinking", "thinking": "", "signature": "x" }, { "type": "text", "text": text }]) },
            "stop_reason": if refused { "refusal" } else { "end_turn" },
            "usage": { "input_tokens": 200, "cache_read_input_tokens": 12_000, "cache_creation_input_tokens": 0, "output_tokens": 2_000 },
        }),
    ))
}
