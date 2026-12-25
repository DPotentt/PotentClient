//! Light and soft shadows as Fabric API calculates them.
//!
//! With Fabric API, which nearly every mod needs, the terrain doesn't get its light from the game's own code, but from a part of
//! Fabric API with the name Indigo. It does almost the same, and repairs a few mistakes. So that nothing looks different when
//! the terrain is made here, this does what Indigo does with its usual settings.
//!
//! The calculations follow Fabric API (<https://github.com/FabricMC/fabric>, copyright FabricMC, Apache License 2.0), written anew in
//! Rust and only for what the game's own models need. See `documentation/THIRD_PARTY.md`.

use crate::area::{Area, STEPS, step};
use crate::corners::straight;
use crate::direction::{COUNT, DOWN, EAST, NORTH, SOUTH, UP, WEST};
use crate::facts::{Facts, State, flag};
use crate::game::light;
use crate::shade::{CORNERS, NEIGHBOURS, Shading, Weights, axis, is_low, lit, to_byte};

const EDGE: f32 = 1.0e-4;
const FAR_EDGE: f32 = 0.9999;

/// A face as Indigo sees it.
#[derive(Clone, Copy, Debug)]
pub struct Look {
    /// The side of the block that it looks at most.
    side: u8,
    /// Whose brightness it has.
    shading: u8,
    /// It is parallel to that side.
    flat: bool,
    /// It is right on it.
    outside: bool,
    /// Which corner of that side each of its corners is, if it has all four.
    corners: Option<[u8; 4]>,
    /// Where it is in [`Facts::fabric_weights`] otherwise.
    weights: u32,
    /// The first face that looks exactly the same, which can be this one.
    pub same: u32,
    /// Where it looks, as a corner says it (see [`crate::corners`]).
    pub way: [i8; 3],
}

type Places = [[f32; 3]; 4];

fn is_parallel(places: &Places, direction: usize) -> bool {
    let axis = axis(direction);
    places[1..].iter().all(|place| (place[axis] - places[0][axis]).abs() < 1.0e-5)
}

/// Where a tilted face looks.
fn normal(places: &Places) -> [f32; 3] {
    let across =
        |from: usize, to: usize| -> [f32; 3] { std::array::from_fn(|axis| places[to][axis] - places[from][axis]) };
    let ([x0, y0, z0], [x1, y1, z1]) = (across(0, 2), across(1, 3));
    let mut normal = [y0 * z1 - z0 * y1, z0 * x1 - x0 * z1, x0 * y1 - y0 * x1];
    let length = (normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]).sqrt();
    if length != 0.0 {
        normal = normal.map(|part| part / length);
    }
    normal
}

/// The side that a face looks at most. The model says one, too, but that isn't always the same for tilted faces.
fn main_side(places: &Places, direction: usize) -> usize {
    if is_parallel(places, direction) {
        return direction;
    }
    let [x, y, z] = normal(places);
    let sides = [(y, UP, DOWN), (x, EAST, WEST), (z, SOUTH, NORTH)];
    let (part, positive, negative) = sides
        .into_iter()
        .reduce(|best, next| if next.0.abs() > best.0.abs() { next } else { best })
        .unwrap_or_default();
    if part > 0.0 { positive } else { negative }
}

/// The two axes along a side, in the order in which Indigo's formulas have them.
fn along(side: usize) -> [usize; 2] {
    [[0, 2], [0, 2], [1, 0], [1, 0], [1, 2], [1, 2]][side]
}

/// Whether the four corners are those of the whole side.
fn is_whole(places: &Places, side: usize) -> bool {
    let mut seen = 0_u32;
    for place in places {
        let mut corner = 0;
        for axis in along(side) {
            if place[axis] > EDGE && place[axis] < FAR_EDGE {
                return false;
            }
            corner = corner << 1 | u32::from(place[axis] >= FAR_EDGE);
        }
        seen |= 1 << corner;
    }
    seen == 0b1111
}

/// Which corner of a whole side each corner of the face is.
fn whole_corners([x, y, z]: [f32; 3], side: usize) -> [u8; 4] {
    let (one, other) = match side {
        DOWN => (x > EDGE, z < FAR_EDGE),
        UP => (x > EDGE, z > EDGE),
        NORTH => (x < FAR_EDGE, y < FAR_EDGE),
        SOUTH => (x > EDGE, y < FAR_EDGE),
        WEST => (z > EDGE, y < FAR_EDGE),
        _ => (z < FAR_EDGE, y < FAR_EDGE),
    };
    let first = usize::from(one) ^ (usize::from(other) * 3);
    let mut corners = [0; 4];
    for corner in 0..4 {
        corners[CORNERS[side][(first + corner) % 4]] = corner as u8;
    }
    corners
}

fn weights(places: &Places, side: usize) -> Weights {
    places.map(|place| {
        let [u, v] = along(side).map(|axis| place[axis].clamp(0.0, 1.0));
        let (far_u, far_v) = (1.0 - u, 1.0 - v);
        match side {
            DOWN | EAST => [far_u * v, far_u * far_v, u * far_v, u * v],
            UP | WEST => [u * v, u * far_v, far_u * far_v, far_u * v],
            NORTH => [u * far_v, u * v, far_u * v, far_u * far_v],
            _ => [u * far_v, far_u * far_v, far_u * v, u * v],
        }
    })
}

impl Look {
    /// `shading`: whose brightness the model wants it to have, or anything from [`COUNT`] on if it doesn't say.
    pub fn of(places: &Places, direction: usize, shading: u32, same: u32, all_weights: &mut Vec<Weights>) -> Self {
        let side = main_side(places, direction);
        let reach = places[0][axis(side)];
        let corners = is_whole(places, side).then(|| whole_corners(places[0], side));
        let place = all_weights.len() as u32;
        if corners.is_none() {
            all_weights.push(weights(places, side));
        }
        Self {
            side: side as u8,
            shading: if (shading as usize) < COUNT { shading as u8 } else { side as u8 },
            flat: is_parallel(places, side),
            outside: if is_low(side) { reach <= EDGE } else { reach >= FAR_EDGE },
            corners,
            weights: place,
            same,
            way: if is_parallel(places, direction) {
                straight(direction)
            } else {
                normal(places).map(|part| (part.clamp(-1.0, 1.0) * 127.0) as i8)
            },
        }
    }

    /// Whether the place in front of the face decides on its light.
    fn is_on_side(&self, state: &State) -> bool {
        self.flat && (self.outside || state.is(flag::FULL))
    }
}

/// A place next to a face.
#[derive(Clone, Copy)]
struct Spot {
    light: u32,
    shade: f32,
    /// Light gets through it.
    open: bool,
}

/// Between four places. Those without light of their own get at least as much as the darkest of the open ones has.
fn mean(spots: [Spot; 4]) -> u32 {
    let least =
        |shift: u32| spots.iter().filter(|spot| spot.open).map(|spot| spot.light >> shift & 0xffff).min().unwrap_or(0);
    let (block, sky) = (least(0), least(16));
    let sum: u32 = spots.iter().map(|spot| (spot.light >> 16).max(sky) << 16 | (spot.light & 0xffff).max(block)).sum();
    sum >> 2 & 0xff_00ff
}

/// The light of a face that shines a little by itself, or completely.
fn with_emission(light: u32, emission: u32) -> u32 {
    if emission == 15 {
        return light::FULL;
    }
    let own = emission << 4;
    (light & 0xff).max(own) | (light >> 16 & 0xff).max(own) << 16
}

/// The same brightness and light for all corners. `side` is where a neighbour could have hidden the face.
pub fn even(area: &Area, facts: &Facts, state: &State, cell: usize, face: u32, side: Option<usize>) -> Shading {
    let look = &facts.fabric[face as usize];
    let place = match side {
        Some(side) => step(cell, STEPS[side]),
        None if look.is_on_side(state) => step(cell, STEPS[look.side as usize]),
        None => cell,
    };
    let light = with_emission(lit(state, area.light(place)), u32::from(facts.faces[face as usize].emission));
    Shading::even(area.shading[look.shading as usize], light)
}

/// Soft shadows and light that changes from corner to corner.
pub fn smooth(area: &Area, facts: &Facts, state: &State, cell: usize, face: u32) -> Shading {
    let look = &facts.fabric[face as usize];
    let side = look.side as usize;
    let front = step(cell, STEPS[side]);
    let on_side = look.is_on_side(state);
    let base = if on_side { front } else { cell };

    let spot = |place: usize, state: &State| Spot {
        light: lit(state, area.light(place)),
        shade: state.shade,
        open: state.is(flag::LETS_LIGHT_THROUGH),
    };
    let around = NEIGHBOURS[side].map(|side| STEPS[side]);
    let sides = around.map(|side| {
        let place = step(base, side);
        spot(place, area.state(facts, place))
    });
    // The places between two sides. If both sides are closed, nobody can see what is there.
    let between = |one: usize, other: usize| {
        if sides[one].open || sides[other].open {
            let place = step(step(base, around[one]), around[other]);
            spot(place, area.state(facts, place))
        } else {
            sides[one]
        }
    };
    let (corner_02, corner_03) = (between(0, 2), between(0, 3));
    let (corner_12, corner_13) = (between(1, 2), between(1, 3));

    let in_front = area.state(facts, front);
    let mut center = if on_side && !in_front.is(flag::COVERS) { spot(front, in_front) } else { spot(cell, state) };
    center.shade = area.state(facts, base).shade;

    let corners = [
        [sides[3], sides[0], corner_03, center],
        [sides[2], sides[0], corner_02, center],
        [sides[2], sides[1], corner_12, center],
        [sides[3], sides[1], corner_13, center],
    ];
    let factor = area.shading[look.shading as usize];
    let shades = corners.map(|[a, b, c, d]| (a.shade + b.shade + c.shade + d.shade) * 0.25 * factor);
    let lights = corners.map(mean);

    let emission = u32::from(facts.faces[face as usize].emission);
    let mut result = Shading::default();
    for corner in 0..4 {
        let (shade, light) = match look.corners {
            Some(corners) => (shades[corners[corner] as usize], lights[corners[corner] as usize]),
            None => {
                let weights = facts.fabric_weights[look.weights as usize][corner];
                let shade =
                    shades[0] * weights[0] + shades[1] * weights[1] + shades[2] * weights[2] + shades[3] * weights[3];
                (shade, light::weigh(lights, weights))
            }
        };
        result.brightness |= (to_byte(shade) as u32 & 0xff) << (8 * corner);
        result.exact[corner] = shade;
        result.light |= light::for_card(with_emission(light, emission)) << (16 * corner);
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Two corners of a side that are opposite to each other, and the other two, as in the game's models.
    fn whole_side(side: usize) -> Places {
        let reach = if is_low(side) { 0.0 } else { 1.0 };
        let [first, second] = along(side);
        [[0.0, 0.0], [0.0, 1.0], [1.0, 1.0], [1.0, 0.0]].map(|[u, v]| {
            let mut place = [reach; 3];
            (place[first], place[second]) = (u, v);
            place
        })
    }

    #[test]
    fn both_ways_to_find_the_corners_of_a_side_agree() {
        for side in 0..COUNT {
            for turned in 0..8 {
                let mut places = whole_side(side);
                places.rotate_left(turned % 4);
                if turned >= 4 {
                    places.reverse();
                }
                assert!(is_whole(&places, side));
                let weights = weights(&places, side);
                // Faces that go the other way round are only seen from behind, and don't exist on the outside of a block.
                let corners = whole_corners(places[0], side);
                let forwards = (0..4).all(|corner| weights[corner][corners[corner] as usize] == 1.0);
                let backwards = (0..4).all(|corner| weights[corner][corners[(4 - corner) % 4] as usize] == 1.0);
                assert!(forwards != backwards, "side {side}, turned {turned}");
                assert_eq!(weights.map(|corner| corner.iter().sum::<f32>()), [1.0; 4]);
            }
        }
    }

    #[test]
    fn a_tilted_face_belongs_to_the_side_that_it_looks_at_most() {
        // Rises from the south to the north, first slowly and then steeply.
        let slope = |height: f32| [[0.0, height, 0.0], [0.0, 0.0, 1.0], [1.0, 0.0, 1.0], [1.0, height, 0.0]];
        assert_eq!(main_side(&slope(0.5), NORTH), UP);
        assert_eq!(main_side(&slope(2.0), NORTH), SOUTH);
        assert_eq!(main_side(&slope(0.0), UP), UP);
        let mut weights = Vec::new();
        let look = Look::of(&slope(0.5), UP, 6, 0, &mut weights);
        assert!(!look.flat);
        assert_eq!(look.shading as usize, UP);
        let look = Look::of(&whole_side(UP), UP, NORTH as u32, 0, &mut weights);
        assert!(look.flat && look.outside);
        assert_eq!(look.shading as usize, NORTH);
        // From above, both cover the whole block, so there was nothing to weigh.
        assert!(weights.is_empty());
        let small = whole_side(UP).map(|place| place.map(|part| part / 2.0));
        let look = Look::of(&small, UP, 6, 0, &mut weights);
        assert!(look.flat && !look.outside && look.corners.is_none());
        assert_eq!(weights.len(), 1);
    }

    #[test]
    fn closed_places_do_not_darken_the_light_of_open_ones() {
        let spot = |block: u32, sky: u32, open| Spot { light: sky << 20 | block << 4, shade: 1.0, open };
        let closed = spot(0, 0, false);
        assert_eq!(mean([spot(8, 15, true), spot(4, 15, true), closed, closed]), 15 << 20 | (8 + 4 + 4 + 4) << 2);
        // Darkness counts if light could get there.
        assert_eq!(mean([spot(8, 15, true), spot(0, 15, true), closed, closed]), 15 << 20 | 8 << 2);
        assert_eq!(mean([closed; 4]), 0);
    }

    #[test]
    fn a_face_that_shines_is_at_least_as_bright_as_it_says() {
        assert_eq!(with_emission(3 << 20 | 9 << 4, 5), 5 << 20 | 9 << 4);
        assert_eq!(with_emission(3 << 20 | 9 << 4, 0), 3 << 20 | 9 << 4);
        assert_eq!(with_emission(0, 15), light::FULL);
    }
}
