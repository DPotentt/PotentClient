// One triangle that covers everything.
fn corner(index: u32) -> vec4f {
    return vec4f(f32(index & 1u) * 4.0 - 1.0, f32(index >> 1u) * 4.0 - 1.0, 0.0, 1.0);
}

@vertex
fn everywhere(@builtin(vertex_index) index: u32) -> @builtin(position) vec4f {
    return corner(index);
}

// One for each attachment that a pass of the game can have.
struct Ones {
    @location(0) first: vec4f,
    @location(1) second: vec4f,
    @location(2) third: vec4f,
    @location(3) fourth: vec4f,
}

@fragment
fn ones() -> Ones {
    return Ones(vec4f(1.0), vec4f(1.0), vec4f(1.0), vec4f(1.0));
}

struct Corner {
    @builtin(position) position: vec4f,
    @interpolate(flat, either) @location(0) rows: u32,
}

@vertex
fn everywhere_with_rows(@builtin(vertex_index) index: u32, @builtin(instance_index) rows: u32) -> Corner {
    return Corner(corner(index), rows);
}

@group(0) @binding(0) var picture: texture_2d<f32>;

// The first row of the game's pictures is the lowest one.
@fragment
fn upside_down(corner: Corner) -> @location(0) vec4f {
    let pixel = vec2u(corner.position.xy);
    return vec4f(textureLoad(picture, vec2u(pixel.x, corner.rows - 1u - pixel.y), 0).rgb, 1.0);
}
