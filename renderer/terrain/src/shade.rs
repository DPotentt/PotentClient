//! How bright each corner of a face is: soft shadows and mixed light, or one brightness for the whole face.

use crate::area::{Area, STEPS, step};
use crate::direction::{COUNT, DOWN, EAST, NORTH, SOUTH, UP, WEST};
use crate::facts::{Face, Facts, State, flag};
use crate::game::light;

/// How much each of the four surrounding places counts for each corner.
pub type Weights = [[f32; 4]; 4];

/// Between these, something counts as being on the edge of its block.
const EDGE: f32 = 1.0e-4;
const FAR_EDGE: f32 = 0.9999;

/// How far a face reaches in each direction.
pub struct Shape {
    low: [f32; 3],
    high: [f32; 3],
}

/// Which of the axes (0 for x, 1 for y, 2 for z) a direction is on.
pub(crate) const fn axis(direction: usize) -> usize {
    [1, 1, 2, 2, 0, 0][direction]
}

/// Whether a direction leads to smaller numbers.
pub(crate) const fn is_low(direction: usize) -> bool {
    direction & 1 == 0
}

impl Shape {
    pub fn of(corners: [[f32; 3]; 4]) -> Self {
        let (mut low, mut high) = ([32.0_f32; 3], [-32.0_f32; 3]);
        for corner in corners {
            for axis in 0..3 {
                low[axis] = low[axis].min(corner[axis]);
                high[axis] = high[axis].max(corner[axis]);
            }
        }
        Self { low, high }
    }

    pub fn is_partial(&self, direction: usize) -> bool {
        (0..3)
            .filter(|other| *other != axis(direction))
            .any(|axis| self.low[axis] >= EDGE || self.high[axis] <= FAR_EDGE)
    }

    pub fn is_flat(&self, direction: usize) -> bool {
        self.low[axis(direction)] == self.high[axis(direction)]
    }

    /// Whether the face is on the outside of its block, if it's flat.
    pub fn is_outside(&self, direction: usize) -> bool {
        let axis = axis(direction);
        if is_low(direction) { self.low[axis] < EDGE } else { self.high[axis] > FAR_EDGE }
    }

    /// How far it reaches towards one of the directions, or, with [`FLIP`] added, how much is missing.
    fn size(&self, name: usize) -> f32 {
        let direction = name % COUNT;
        let reach = if is_low(direction) { self.low } else { self.high }[axis(direction)];
        if name >= FLIP { 1.0 - reach } else { reach }
    }

    pub fn weights(&self, direction: usize) -> Weights {
        SIZES[direction].map(|corner| corner.map(|[one, other]| self.size(one) * self.size(other)))
    }
}

const FLIP: usize = COUNT;

/// The four neighbours of a face that decide on its corners, in the game's order.
pub(crate) const NEIGHBOURS: [[usize; 4]; COUNT] = [
    [WEST, EAST, NORTH, SOUTH],
    [EAST, WEST, NORTH, SOUTH],
    [UP, DOWN, EAST, WEST],
    [WEST, EAST, DOWN, UP],
    [UP, DOWN, NORTH, SOUTH],
    [DOWN, UP, NORTH, SOUTH],
];

/// Which corner of the face each of the four results belongs to.
pub(crate) const CORNERS: [[usize; 4]; COUNT] =
    [[0, 1, 2, 3], [2, 3, 0, 1], [3, 0, 1, 2], [0, 1, 2, 3], [3, 0, 1, 2], [1, 2, 3, 0]];

/// Which sizes are multiplied for the weights: for each direction, corner and surrounding place.
#[rustfmt::skip]
const SIZES: [[[[usize; 2]; 4]; 4]; COUNT] = {
    const fn around(a: usize, b: usize) -> [[usize; 2]; 4] {
        // The second goes from near to far and back, and the first follows one step later.
        let (far_a, far_b) = ((a + FLIP) % (2 * FLIP), (b + FLIP) % (2 * FLIP));
        [[a, b], [a, far_b], [far_a, far_b], [far_a, b]]
    }
    const FAR_WEST: usize = WEST + FLIP;
    const FAR_EAST: usize = EAST + FLIP;
    const FAR_DOWN: usize = DOWN + FLIP;
    const FAR_UP: usize = UP + FLIP;
    [
        [around(FAR_WEST, SOUTH), around(FAR_WEST, NORTH), around(FAR_EAST, NORTH), around(FAR_EAST, SOUTH)],
        [around(EAST, SOUTH), around(EAST, NORTH), around(WEST, NORTH), around(WEST, SOUTH)],
        [around(UP, FAR_WEST), around(UP, FAR_EAST), around(DOWN, FAR_EAST), around(DOWN, FAR_WEST)],
        [
            [[UP, FAR_WEST], [FAR_UP, FAR_WEST], [FAR_UP, WEST], [UP, WEST]],
            [[DOWN, FAR_WEST], [FAR_DOWN, FAR_WEST], [FAR_DOWN, WEST], [DOWN, WEST]],
            [[DOWN, FAR_EAST], [FAR_DOWN, FAR_EAST], [FAR_DOWN, EAST], [DOWN, EAST]],
            [[UP, FAR_EAST], [FAR_UP, FAR_EAST], [FAR_UP, EAST], [UP, EAST]],
        ],
        [around(UP, SOUTH), around(UP, NORTH), around(DOWN, NORTH), around(DOWN, SOUTH)],
        [around(FAR_DOWN, SOUTH), around(FAR_DOWN, NORTH), around(FAR_UP, NORTH), around(FAR_UP, SOUTH)],
    ]
};

/// What the corners of a face get.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Shading {
    /// One byte for each corner.
    pub brightness: u32,
    /// The same from 0 to 1. Minecraft 1.21.11 never rounds it.
    pub exact: [f32; 4],
    /// Two bytes for each corner: light from blocks and from the sky.
    pub light: u64,
}

impl Shading {
    pub fn even(brightness: f32, light: u32) -> Self {
        Self {
            brightness: (to_byte(brightness) as u32 & 0xff) * 0x0101_0101,
            exact: [brightness; 4],
            light: light::for_card(light) * 0x0001_0001_0001_0001,
        }
    }
}

/// From 0 to 1 becomes 0 to 255.
pub(crate) fn to_byte(value: f32) -> i32 {
    f64::from(value * 255.0).floor() as i32
}

fn scale(brightness: i32, factor: f32) -> u32 {
    // The game keeps it in 16 bits in between.
    ((f32::from(brightness as i16) * factor) as i32).clamp(0, 255) as u32
}

/// The light that a state of a block has in a place where there is `raw` light.
pub fn lit(state: &State, raw: u32) -> u32 {
    if state.is(flag::GLOWS) {
        light::FULL
    } else if light::block(raw) < state.emission {
        light::with_block(raw, state.emission)
    } else {
        raw
    }
}

/// Whether the face counts as being on the outside of its block, so that the place in front of it decides on its light.
fn is_cubic(state: &State, face: &Face) -> bool {
    face.flat && (face.outside || state.is(flag::FULL))
}

/// The same brightness and light for all corners. `light` is known already for faces on the outside.
pub fn even(area: &Area, state: &State, cell: usize, face: &Face, light: Option<u32>) -> Shading {
    let light = light.unwrap_or_else(|| {
        let place = if is_cubic(state, face) { step(cell, STEPS[face.direction as usize]) } else { cell };
        lit(state, area.light(place))
    });
    let light = light::with_emission(light, u32::from(face.emission));
    Shading::even(area.shading[face.shading as usize], light)
}

/// Soft shadows and light that changes from corner to corner.
pub fn smooth(area: &Area, facts: &Facts, state: &State, cell: usize, face: &Face) -> Shading {
    let direction = face.direction as usize;
    let forward = STEPS[direction];
    let cubic = is_cubic(state, face);
    let front = step(cell, forward);
    let base = if cubic { front } else { cell };

    let around = NEIGHBOURS[direction].map(|side| STEPS[side]);
    let look = |place: usize| {
        let state = area.state(facts, place);
        (lit(state, area.light(place)), state.shade)
    };
    let sides = around.map(|side| look(step(base, side)));
    let open = around.map(|side| area.state(facts, step(step(base, side), forward)).is(flag::LETS_LIGHT_THROUGH));
    // The places between two sides. If both sides are closed, nobody can see what is there. For the second pair, the game
    // takes the first side then, which is a mistake, but one that everybody is used to.
    let between = |one: usize, other: usize| {
        if open[one] || open[other] { look(step(step(base, around[one]), around[other])) } else { sides[0] }
    };
    let (corner_02, corner_03) = (between(0, 2), between(0, 3));
    let (corner_12, corner_13) = (between(1, 2), between(1, 3));

    let in_front = area.state(facts, front);
    let center_light = if cubic || !in_front.is(flag::COVERS) {
        lit(in_front, area.light(front))
    } else {
        lit(state, area.light(cell))
    };
    let center_shade = area.state(facts, base).shade;

    let shades = [
        (sides[3].1 + sides[0].1 + corner_03.1 + center_shade) * 0.25,
        (sides[2].1 + sides[0].1 + corner_02.1 + center_shade) * 0.25,
        (sides[2].1 + sides[1].1 + corner_12.1 + center_shade) * 0.25,
        (sides[3].1 + sides[1].1 + corner_13.1 + center_shade) * 0.25,
    ];
    let lights = [
        light::blend(area.edition, sides[3].0, sides[0].0, corner_03.0, center_light),
        light::blend(area.edition, sides[2].0, sides[0].0, corner_02.0, center_light),
        light::blend(area.edition, sides[2].0, sides[1].0, corner_12.0, center_light),
        light::blend(area.edition, sides[3].0, sides[1].0, corner_13.0, center_light),
    ];

    let factor = area.shading[face.shading as usize];
    let mut result = Shading::default();
    for (index, corner) in CORNERS[direction].into_iter().enumerate() {
        let (brightness, light) = if face.partial {
            let weights = facts.weights[face.weights as usize][index];
            let sum = shades[0] * weights[0] + shades[1] * weights[1] + shades[2] * weights[2] + shades[3] * weights[3];
            (sum.clamp(0.0, 1.0), light::weigh(lights, weights))
        } else {
            (shades[index], lights[index])
        };
        let light = light::with_emission(light, u32::from(face.emission));
        result.brightness |= scale(to_byte(brightness), factor) << (8 * corner);
        result.exact[corner] = brightness * factor;
        result.light |= light::for_card(light) << (16 * corner);
    }
    result
}
