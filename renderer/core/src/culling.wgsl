// Finds out which parts of the world are hidden behind others. culling.rs explains how that is used.
//
// The far end has the depth 0, and what is nearer has a greater one. The first row of a picture is the lowest one.

// ---- The depth of a picture in smaller and smaller pictures. A point of the first one is the farthest of 4x4 pixels, and
// ---- one of each next one the farthest of 2x2 points of the one before it.

@group(0) @binding(0) var depth: texture_depth_2d;
@group(0) @binding(1) var pixels: sampler;
@group(0) @binding(2) var first: texture_storage_2d<r32float, write>;
@group(0) @binding(3) var second: texture_storage_2d<r32float, write>;
@group(0) @binding(4) var third: texture_storage_2d<r32float, write>;
@group(0) @binding(5) var fourth: texture_storage_2d<r32float, write>;
@group(0) @binding(6) var fifth: texture_storage_2d<r32float, write>;

/// How many pixels in each direction a point of the first small picture has.
const PIXELS = 4u;
const GROUP = 16u;
/// Nearer than everything: only the farthest counts, so what is outside of the picture is never the reason to draw something.
const OUTSIDE = 2.0;

var<workgroup> points: array<f32, 256>;

fn farthest_of(four: vec4f) -> f32 {
    let two = min(four.xy, four.zw);
    return min(two.x, two.y);
}

fn farthest_pixel(point: vec2u) -> f32 {
    let size = textureDimensions(depth);
    let corner = point * PIXELS;
    if any(corner >= size) {
        return OUTSIDE;
    }
    // In the middle between four pixels, so that exactly those are gathered. Behind the edge, the last ones are repeated.
    let start = vec2f(corner) + 1.0;
    let scale = 1.0 / vec2f(size);
    var farthest = vec4f(OUTSIDE);
    for (var y = 0u; y < PIXELS; y += 2u) {
        for (var x = 0u; x < PIXELS; x += 2u) {
            farthest = min(farthest, textureGather(depth, pixels, (start + vec2f(vec2u(x, y))) * scale));
        }
    }
    return farthest_of(farthest);
}

/// Makes one point out of 2x2 that are this far apart, and puts it into the place of the first one.
fn halve(local: vec2u, distance: u32) -> vec4f {
    let place = local.x + local.y * GROUP;
    let farthest = farthest_of(vec4f(
        points[place],
        points[place + distance],
        points[place + distance * GROUP],
        points[place + distance * (GROUP + 1u)],
    ));
    points[place] = farthest;
    return vec4f(farthest);
}

@compute @workgroup_size(16, 16)
fn shrink(@builtin(global_invocation_id) id: vec3u, @builtin(local_invocation_id) local: vec3u) {
    let farthest = farthest_pixel(id.xy);
    textureStore(first, id.xy, vec4f(farthest));
    points[local.x + local.y * GROUP] = farthest;
    workgroupBarrier();
    if all((local.xy & vec2u(1u)) == vec2u(0u)) {
        textureStore(second, id.xy >> vec2u(1u), halve(local.xy, 1u));
    }
    workgroupBarrier();
    if all((local.xy & vec2u(3u)) == vec2u(0u)) {
        textureStore(third, id.xy >> vec2u(2u), halve(local.xy, 2u));
    }
    workgroupBarrier();
    if all((local.xy & vec2u(7u)) == vec2u(0u)) {
        textureStore(fourth, id.xy >> vec2u(3u), halve(local.xy, 4u));
    }
    workgroupBarrier();
    if all(local.xy == vec2u(0u)) {
        textureStore(fifth, id.xy >> vec2u(4u), halve(local.xy, 8u));
    }
}

// ---- Which draws are worth it.

struct Task {
    /// The size of the picture, in points of the first small one.
    size: vec2f,
    /// How many draws there are. The first ones of them can't be looked through.
    count: u32,
    solid: u32,
    /// Where things begin in their buffers, counted in words of four bytes.
    draws: u32,
    sections: u32,
    boxes: u32,
    /// How many of these words there are for each section.
    section_words: u32,
}

/// The beginning of the game's `Globals`.
struct Globals {
    /// The block that the camera is in.
    block: vec3i,
    glint: f32,
    /// From the camera to the corner of that block.
    inside: vec3f,
    time: f32,
}

@group(0) @binding(0) var<storage, read> draws: array<u32>;
@group(0) @binding(1) var<storage, read> sections: array<u32>;
@group(0) @binding(2) var<storage, read> boxes: array<u32>;
/// One list for each step, one behind the other.
@group(0) @binding(3) var<storage, read_write> chosen: array<u32>;
/// For each place in the world, whether the section there was hidden the last time.
@group(0) @binding(4) var<storage, read_write> hidden: array<u32>;
/// For each draw, how many indices don't have to be drawn. The processor reads this.
@group(0) @binding(5) var<storage, read_write> gains: array<u32>;

@group(1) @binding(0) var depths: texture_2d<f32>;
// What the game's own shader places the world with. The last two are the beginnings of `TerrainUniform` and `Globals`.
@group(1) @binding(1) var<uniform> projection: mat4x4f;
@group(1) @binding(2) var<uniform> view: mat4x4f;
@group(1) @binding(3) var<uniform> globals: Globals;

var<immediate> task: Task;

/// Words of a draw: indices, instances, first index, what to add to each index, first instance. That one is the section.
const DRAW = 5u;
const LEVELS = 5u;
/// This many points are looked at in each direction, at most.
const MOST = 8;
/// Nobody can say where something is in the picture that is nearer than this.
const NEAR = 0.05;
/// This bit says that the size of a section is known.
const KNOWN = 0x40000000u;
/// In blocks. More than what numbers with 32 bits are wrong by.
const MARGIN = 0.015625;

/// Whether something nearer covers all of a box, or it's outside of the picture. The corners are relative to the camera.
fn is_covered(low: vec3f, high: vec3f) -> bool {
    let matrix = projection * view;
    var start = vec2f(1e9);
    var end = vec2f(-1e9);
    var front = 0.0;
    for (var corner = 0u; corner < 8u; corner++) {
        let is_high = (vec3u(corner) & vec3u(1u, 2u, 4u)) != vec3u(0u);
        let place = matrix * vec4f(select(low, high, is_high), 1.0);
        if !(place.w > NEAR) {
            return false;
        }
        let point = place.xy / place.w;
        start = min(start, point);
        end = max(end, point);
        front = max(front, place.z / place.w);
    }
    if any(end < vec2f(-1.0)) || any(start > vec2f(1.0)) {
        return true;
    }
    let last = task.size - 0.001;
    let low_point = vec2i(clamp((start * 0.5 + 0.5) * task.size, vec2f(0.0), last));
    let high_point = vec2i(clamp((end * 0.5 + 0.5) * task.size, vec2f(0.0), last));
    var level = 0u;
    while any((high_point >> vec2u(level)) - (low_point >> vec2u(level)) >= vec2i(MOST)) {
        level++;
        if level == LEVELS {
            return false;
        }
    }
    let first_point = low_point >> vec2u(level);
    let last_point = high_point >> vec2u(level);
    for (var y = first_point.y; y <= last_point.y; y++) {
        for (var x = first_point.x; x <= last_point.x; x++) {
            if textureLoad(depths, vec2i(x, y), level).r <= front {
                return false;
            }
        }
    }
    return true;
}

fn is_section_covered(section: u32, place: vec3i) -> bool {
    let box = boxes[task.boxes + section];
    if (box & KNOWN) == 0u {
        return false;
    }
    let corner = vec3f(place - globals.block) + globals.inside;
    // Six numbers of five bits. They count from the block before the section on.
    let low = vec3f((vec3u(box) >> vec3u(0u, 5u, 10u)) & vec3u(31u)) - 1.0;
    let high = vec3f((vec3u(box) >> vec3u(15u, 20u, 25u)) & vec3u(31u)) - 1.0;
    return is_covered(corner + low - MARGIN, corner + high + MARGIN);
}

fn section_of(draw: u32) -> u32 {
    return draws[task.draws + draw * DRAW + 4u];
}

fn place_of(section: u32) -> vec3i {
    let place = task.sections + section * task.section_words;
    return vec3i(vec3u(sections[place], sections[place + 1u], sections[place + 2u]));
}

/// Where a section has its place in `hidden`. If two of them share one because they are 64 sections apart, some guesses are
/// wrong, and that only costs time.
fn slot(place: vec3i) -> u32 {
    let section = vec3u(place >> vec3u(4u));
    return (section.x & 63u) | (section.z & 63u) << 6u | (section.y & 31u) << 12u;
}

fn put(list: u32, draw: u32, is_wanted: bool) {
    let source = task.draws + draw * DRAW;
    let place = (list * task.count + draw) * DRAW;
    chosen[place] = draws[source];
    chosen[place + 1u] = select(0u, draws[source + 1u], is_wanted);
    chosen[place + 2u] = draws[source + 2u];
    chosen[place + 3u] = draws[source + 3u];
    chosen[place + 4u] = draws[source + 4u];
}

fn was_chosen(list: u32, draw: u32) -> bool {
    return chosen[(list * task.count + draw) * DRAW + 1u] != 0u;
}

/// Decides what is drawn first: what wasn't hidden the last time. What can be looked through has time until the end.
@compute @workgroup_size(64)
fn guess(@builtin(global_invocation_id) id: vec3u) {
    if id.x < task.count {
        put(0u, id.x, id.x < task.solid && hidden[slot(place_of(section_of(id.x)))] == 0u);
    }
}

/// Decides what else has to be drawn.
@compute @workgroup_size(64)
fn look(@builtin(global_invocation_id) id: vec3u) {
    if id.x < task.count {
        let section = section_of(id.x);
        let place = place_of(section);
        let is_hidden = is_section_covered(section, place);
        if id.x < task.solid {
            // Both layers of a section have the same box, so both say the same.
            hidden[slot(place)] = u32(is_hidden);
        }
        put(1u, id.x, !is_hidden && !was_chosen(0u, id.x));
        gains[id.x] = select(0u, draws[task.draws + id.x * DRAW], is_hidden);
    }
}

/// Lists everything that wasn't drawn, to see whether that was right.
@compute @workgroup_size(64)
fn list_hidden(@builtin(global_invocation_id) id: vec3u) {
    if id.x < task.count {
        put(2u, id.x, !was_chosen(0u, id.x) && !was_chosen(1u, id.x));
    }
}
