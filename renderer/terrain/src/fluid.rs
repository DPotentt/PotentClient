//! Water and lava. Unlike blocks they have no models: their faces are made for each place, because their heights
//! depend on what is around them.

use crate::area::{Area, Edition, STEPS, step};
use crate::direction::{COUNT, DOWN, EAST, NORTH, SOUTH, STEPS as WAYS, UP, WEST};
use crate::facts::{COLOUR, Corners, Facts, Fluid, Sprite, State, cover, flag};
use crate::game::{Angles, light, round};
use crate::mesher::Question;
use crate::shade::{Shading, lit};

/// The height of a source, which is a ninth lower than its block.
const FULL: f32 = 0.888_888_9;
/// Faces of fluids stand back a little from what is next to them.
const GAP: f32 = 0.001;

/// The sides in the game's order for fluids.
const SIDES: [usize; 4] = [NORTH, EAST, SOUTH, WEST];

/// A face of a fluid.
pub struct Surface {
    pub corners: Corners,
    pub direction: usize,
    pub shading: Shading,
}

/// What is needed to look around.
pub struct View<'a> {
    pub area: &'a Area,
    pub facts: &'a Facts,
    pub angles: &'a Angles,
    pub questions: &'a mut Vec<Question>,
}

fn corners(places: [[f32; 3]; 4], pictures: [[f32; 2]; 4]) -> Corners {
    let mut corners = [0; 32];
    for (index, ([x, y, z], [u, v])) in places.into_iter().zip(pictures).enumerate() {
        corners[index * 8..index * 8 + 5].copy_from_slice(&[x, y, z, u, v].map(f32::to_bits));
        corners[index * 8 + COLOUR] = u32::MAX;
    }
    corners
}

/// The game adds up heights so that high ones count more.
#[derive(Default)]
struct Average {
    sum: f32,
    weight: f32,
}

impl Average {
    fn add(&mut self, height: f32) {
        if height >= 0.8 {
            self.sum += height * 10.0;
            self.weight += 10.0;
        } else if height >= 0.0 {
            self.sum += height;
            self.weight += 1.0;
        }
    }
}

impl View<'_> {
    fn state(&self, cell: usize) -> &State {
        self.area.state(self.facts, cell)
    }

    fn fluid(&self, cell: usize) -> &Fluid {
        &self.facts.fluids[self.state(cell).fluid as usize]
    }

    /// Whether the block in this place hides a side of the fluid. `direction` leads from the fluid to the block.
    fn is_covered(&mut self, direction: usize, height: f32, cell: usize) -> bool {
        match self.state(cell).covers[direction ^ 1] {
            cover::NOTHING => false,
            cover::EVERYTHING => direction != UP || height == 1.0,
            _ => {
                let state = self.area.cells[cell];
                self.facts.side(state, direction, height).unwrap_or_else(|| {
                    self.questions.push(Question::Side {
                        state,
                        direction: direction as u32,
                        height: height.to_bits(),
                    });
                    false
                })
            }
        }
    }

    /// How high the fluid stands in a place. Negative if there is something solid.
    fn height(&self, kind: u32, cell: usize) -> f32 {
        let fluid = self.fluid(cell);
        if fluid.kind == kind {
            if self.fluid(step(cell, STEPS[UP])).kind == kind { 1.0 } else { fluid.height }
        } else if self.state(cell).is(flag::HOLDS_FLUID) {
            -1.0
        } else {
            0.0
        }
    }

    /// The height of a corner between four places.
    fn corner(&self, kind: u32, own: f32, two: f32, one: f32, corner: usize) -> f32 {
        if one >= 1.0 || two >= 1.0 {
            return 1.0;
        }
        let mut average = Average::default();
        if one > 0.0 || two > 0.0 {
            let height = self.height(kind, corner);
            if height >= 1.0 {
                return 1.0;
            }
            average.add(height);
        }
        average.add(own);
        average.add(one);
        average.add(two);
        average.sum / average.weight
    }

    fn sticks(&self, kind: u32, cell: usize, side: usize) -> bool {
        self.fluid(cell).kind != kind && self.state(cell).is(flag::STICKY_NORTH << (side - NORTH))
    }

    /// Where the fluid flows to, along x and z.
    fn flow(&self, fluid: &Fluid, cell: usize) -> [f64; 2] {
        let (mut x, mut z) = (0.0_f64, 0.0_f64);
        let joins = |other: &Fluid| other.kind == 0 || other.kind == fluid.kind;
        for side in SIDES {
            let place = step(cell, STEPS[side]);
            let other = self.fluid(place);
            if !joins(other) {
                continue;
            }
            let mut distance = 0.0_f32;
            if other.height == 0.0 {
                if !self.state(place).is(flag::BLOCKS_FLOW) {
                    let below = self.fluid(step(place, STEPS[DOWN]));
                    if joins(below) && below.height > 0.0 {
                        distance = fluid.height - (below.height - FULL);
                    }
                }
            } else if other.height > 0.0 {
                distance = fluid.height - other.height;
            }
            if distance != 0.0 {
                x += f64::from(WAYS[side][0] as f32 * distance);
                z += f64::from(WAYS[side][2] as f32 * distance);
            }
        }
        let normalize = |[x, y, z]: [f64; 3]| {
            let length = (x * x + y * y + z * z).sqrt();
            if length < f64::from(1.0e-5_f32) { [0.0; 3] } else { [x / length, y / length, z / length] }
        };
        let mut flow = [x, 0.0, z];
        if fluid.falls {
            let sticks = SIDES.into_iter().any(|side| {
                let place = step(cell, STEPS[side]);
                self.sticks(fluid.kind, place, side) || self.sticks(fluid.kind, step(place, STEPS[UP]), side)
            });
            if sticks {
                let [x, y, z] = normalize(flow);
                flow = [x, y - 6.0, z];
            }
        }
        let [x, _, z] = normalize(flow);
        [x, z]
    }

    fn light(&self, cell: usize) -> u32 {
        let above = step(cell, STEPS[UP]);
        let lit = |cell: usize| lit(self.state(cell), self.area.light(cell));
        light::brighter(lit(cell), lit(above))
    }

    /// Whether one can see the surface from below.
    fn has_lower_side(&self, kind: u32, above: usize) -> bool {
        (-1..=1).any(|x: isize| {
            (-1..=1).any(|z: isize| {
                let place = step(above, x * STEPS[EAST] + z * STEPS[SOUTH]);
                self.fluid(place).kind != kind && !self.state(place).is(flag::COVERS)
            })
        })
    }

    /// Makes the faces of the fluid in one place. `place` is where that is in the section.
    pub fn surfaces(&mut self, cell: usize, place: [usize; 3], mut out: impl FnMut(Surface)) {
        let fluid = *self.fluid(cell);
        let kind = fluid.kind;
        let next = STEPS.map(|by| step(cell, by));

        let mut shows = [false; COUNT];
        for direction in 0..COUNT {
            shows[direction] = self.fluid(next[direction]).kind != kind
                && (direction == UP || !self.is_covered(direction ^ 1, 1.0, cell));
        }
        shows[DOWN] = shows[DOWN] && !self.is_covered(DOWN, FULL, next[DOWN]);
        if shows == [false; COUNT] {
            return;
        }

        let own = self.height(kind, cell);
        let (mut north_east, mut north_west, mut south_east, mut south_west) = (1.0, 1.0, 1.0, 1.0);
        if own < 1.0 {
            let [north, south, east, west] = [NORTH, SOUTH, EAST, WEST].map(|side| self.height(kind, next[side]));
            north_east = self.corner(kind, own, north, east, step(next[NORTH], STEPS[EAST]));
            north_west = self.corner(kind, own, north, west, step(next[NORTH], STEPS[WEST]));
            south_east = self.corner(kind, own, south, east, step(next[SOUTH], STEPS[EAST]));
            south_west = self.corner(kind, own, south, west, step(next[SOUTH], STEPS[WEST]));
        }

        let shading = self.area.shading;
        let floor = if shows[DOWN] { GAP } else { 0.0 };
        let to_byte = |brightness: f32| (round(brightness * 255.0) & 0xff) as u32;
        let mut face = |places: [[f32; 3]; 4], pictures: [[f32; 2]; 4], direction, brightness, light, both_sides| {
            let even = to_byte(brightness) * 0x0101_0101;
            let shading = Shading { brightness: even, ..Shading::even(brightness, light) };
            out(Surface { corners: corners(places, pictures), direction, shading });
            if both_sides {
                let order = match self.area.edition {
                    Edition::Latest => [0, 3, 2, 1],
                    Edition::V1_21 if direction == UP => [0, 3, 2, 1],
                    Edition::V26_1 | Edition::V1_21 => [3, 2, 1, 0],
                };
                let back = corners(order.map(|corner| places[corner]), order.map(|corner| pictures[corner]));
                out(Surface { corners: back, direction: direction ^ 1, shading });
            }
        };

        let lowest = north_west.min(south_west).min(south_east.min(north_east));
        if shows[UP] && !self.is_covered(UP, lowest, next[UP]) {
            for height in [&mut north_west, &mut south_west, &mut south_east, &mut north_east] {
                *height -= GAP;
            }
            let [x, z] = self.flow(&fluid, cell);
            let pictures = if x == 0.0 && z == 0.0 {
                let Sprite { u: [left, right], v: [top, bottom] } = fluid.still;
                [[left, top], [left, bottom], [right, bottom], [right, top]]
            } else {
                let angle = self.angles.atan2(z, x) as f32 - std::f32::consts::FRAC_PI_2;
                let sine = self.angles.sin(angle) * 0.25;
                let cosine = self.angles.cos(angle) * 0.25;
                let at = |u: f32, v: f32| [fluid.flowing.u(0.5 + u), fluid.flowing.v(0.5 + v)];
                [
                    at(-cosine - sine, -cosine + sine),
                    at(-cosine + sine, cosine + sine),
                    at(cosine + sine, cosine - sine),
                    at(cosine - sine, -cosine - sine),
                ]
            };
            let places =
                [[0.0, north_west, 0.0], [0.0, south_west, 1.0], [1.0, south_east, 1.0], [1.0, north_east, 0.0]];
            face(places, pictures, UP, shading[UP], self.light(cell), self.has_lower_side(kind, next[UP]));
        }

        if shows[DOWN] {
            let Sprite { u: [left, right], v: [top, bottom] } = fluid.still;
            let mut places = [[0.0, floor, 0.0], [1.0, floor, 0.0], [1.0, floor, 1.0], [0.0, floor, 1.0]];
            let mut pictures = [[left, top], [right, top], [right, bottom], [left, bottom]];
            if self.area.edition == Edition::V1_21 {
                places.rotate_right(1);
                pictures.rotate_right(1);
            }
            face(places, pictures, DOWN, shading[DOWN], self.light(next[DOWN]), false);
        }

        let light = self.light(cell);
        // The game counts from the section's corner first and takes that away again, which isn't quite the same as not doing it.
        let [x, _, z] = place.map(|part| part as f32);
        for side in SIDES {
            let (first, second, from, to) = match side {
                NORTH => (north_west, north_east, [x, z + GAP], [x + 1.0, z + GAP]),
                SOUTH => (south_east, south_west, [x + 1.0, z + 1.0 - GAP], [x, z + 1.0 - GAP]),
                WEST => (south_west, north_west, [x + GAP, z + 1.0], [x + GAP, z]),
                _ => (north_east, south_east, [x + 1.0 - GAP, z], [x + 1.0 - GAP, z + 1.0]),
            };
            if !shows[side] || self.is_covered(side, first.max(second), next[side]) {
                continue;
            }
            let overlay = fluid.overlay.filter(|_| self.state(next[side]).is(flag::OVERLAY));
            let sprite = overlay.unwrap_or(fluid.flowing);
            let (left, right, bottom) = (sprite.u(0.0), sprite.u(0.5), sprite.v(0.5));
            let places = [
                [from[0] - x, first, from[1] - z],
                [to[0] - x, second, to[1] - z],
                [to[0] - x, floor, to[1] - z],
                [from[0] - x, floor, from[1] - z],
            ];
            let pictures = [
                [left, sprite.v((1.0 - first) * 0.5)],
                [right, sprite.v((1.0 - second) * 0.5)],
                [right, bottom],
                [left, bottom],
            ];
            let beside = if side == NORTH || side == SOUTH { shading[NORTH] } else { shading[WEST] };
            face(places, pictures, side, shading[UP] * beside, light, overlay.is_none());
        }
    }
}
