//! Puts the faces of a section into groups by the direction that they look into. A face can only be seen from its front, so
//! from any place about half of them are never visible. The graphics card finds that out for each face, after it has worked
//! out where its corners are. Whole groups can be left out before that.
//!
//! It works on the finished bytes of a layer, so it doesn't matter who has made them.

use crate::corners::{Place, places};
use crate::facts::Corners;
use crate::game::unpack_place;
use crate::mesher::Record;

/// The directions in their order in memory: down, once around, and up. From most places, two axes and the two diagonals next to
/// them are visible, which are neighbours in the circle, so the visible groups are in one or two pieces. Grass, flowers and
/// other plants consist of diagonal faces.
pub const DIRECTIONS: [Place; 10] = [
    [0.0, -1.0, 0.0],
    [-1.0, 0.0, 0.0],
    [-1.0, 0.0, -1.0],
    [0.0, 0.0, -1.0],
    [1.0, 0.0, -1.0],
    [1.0, 0.0, 0.0],
    [1.0, 0.0, 1.0],
    [0.0, 0.0, 1.0],
    [-1.0, 0.0, 1.0],
    [0.0, 1.0, 0.0],
];
/// The last group is for faces that look somewhere else. They are always drawn.
pub const OTHERS: usize = DIRECTIONS.len();
pub const COUNT: usize = OTHERS + 1;

/// Models are made of numbers that aren't exact, in parts of a block.
const ROUNDING: f32 = 1e-4;
/// Places along a direction are compared in steps of this part of a block.
const STEPS: f32 = 32.0;
/// There are this many steps, with zero in the middle. That's enough for faces that reach out of the section.
const MOST_STEPS: f32 = 4096.0;

/// Where the groups of a layer are.
#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Groups {
    /// The number of the first face behind each group.
    pub ends: [u32; COUNT],
    /// Only from beyond this, along the group's direction, the front of any of its faces can be seen. Infinite for empty groups.
    pub limits: [f32; OTHERS],
}

fn dot(a: Place, b: Place) -> f32 {
    a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
}

fn minus(a: Place, b: Place) -> Place {
    [a[0] - b[0], a[1] - b[1], a[2] - b[2]]
}

/// The group of a face, and where its plane is along the group's direction.
fn group(corners: [Place; 4]) -> (usize, f32) {
    let first = corners[0];
    let (a, b) = (minus(corners[2], first), minus(corners[3], corners[1]));
    let normal = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
    let length = dot(normal, normal).sqrt();
    if length < ROUNDING {
        return (OTHERS, 0.0);
    }
    let normal = normal.map(|part| part / length);
    if corners[1..].iter().any(|corner| dot(minus(*corner, first), normal).abs() > ROUNDING) {
        // It is bent.
        return (OTHERS, 0.0);
    }
    let fits = |direction: &Place| {
        let length = dot(*direction, *direction).sqrt();
        let difference = minus(direction.map(|part| part / length), normal);
        dot(difference, difference) < ROUNDING * ROUNDING
    };
    DIRECTIONS.iter().position(fits).map_or((OTHERS, 0.0), |found| (found, dot(DIRECTIONS[found], first)))
}

/// In what [`room`] returns: the size is known.
const KNOWN: u32 = 1 << 30;

/// How much room the faces of a layer take in their section, in whole blocks: six numbers of five bits for the lowest x, y and
/// z, and the highest ones. They count from the block before the section on, because some models are bigger than their block.
/// Without the bit [`KNOWN`], it's more than that.
pub fn room(faces: &[Record], shapes: &[Corners]) -> u32 {
    let shapes: Vec<(Place, Place)> = shapes
        .iter()
        .map(|corners| {
            let along = |axis: usize| (0..4).map(move |number| f32::from_bits(corners[number * 8 + axis]));
            let low = std::array::from_fn(|axis| along(axis).fold(f32::INFINITY, f32::min));
            (low, std::array::from_fn(|axis| along(axis).fold(f32::NEG_INFINITY, f32::max)))
        })
        .collect();
    let (mut low, mut high) = ([f32::INFINITY; 3], [f32::NEG_INFINITY; 3]);
    for face in faces {
        let Some((shape_low, shape_high)) = shapes.get(face[5] as usize) else {
            return 0;
        };
        for axis in 0..3 {
            let block = unpack_place(face[0] >> (8 * axis));
            low[axis] = low[axis].min(block + shape_low[axis]);
            high[axis] = high[axis].max(block + shape_high[axis]);
        }
    }
    pack_room(low, high)
}

/// The same for faces as they are before Minecraft 26.4.
pub fn room_of_corners(faces: &[u32], corner_words: usize) -> u32 {
    let (mut low, mut high) = ([f32::INFINITY; 3], [f32::NEG_INFINITY; 3]);
    for corner in faces.chunks_exact(corner_words) {
        for axis in 0..3 {
            let place = f32::from_bits(corner[axis]);
            low[axis] = low[axis].min(place);
            high[axis] = high[axis].max(place);
        }
    }
    pack_room(low, high)
}

fn pack_room(low: Place, high: Place) -> u32 {
    let mut packed = KNOWN;
    for axis in 0..3 {
        let (low, high) = (low[axis].floor() + 1.0, high[axis].ceil() + 1.0);
        if !(low >= 0.0 && low <= high && high < 32.0) {
            return 0;
        }
        packed |= (low as u32) << (5 * axis) | (high as u32) << (15 + 5 * axis);
    }
    packed
}

/// Sorts one layer after the other. Each thread has its own.
#[derive(Default)]
pub struct Sorter {
    /// For each different face its group and where its plane is.
    shapes: Vec<(usize, f32)>,
    /// The number of each face, and above it (from the 32nd bit on) by what it's sorted.
    order: Vec<u64>,
    spare: Vec<u64>,
    faces: Vec<Record>,
    corners: Vec<u32>,
}

/// By what a face of a group is sorted, if its plane is there along the group's direction.
fn step(place: f32) -> u64 {
    (MOST_STEPS / 2.0 - place * STEPS).clamp(0.0, MOST_STEPS - 1.0) as u64
}

impl Groups {
    fn new() -> Self {
        Self { ends: [0; COUNT], limits: [f32::INFINITY; OTHERS] }
    }

    /// Counts a face, and returns its entry for [`Sorter::order`]. `place` is where its plane is along the group's direction.
    fn add(&mut self, number: usize, group: usize, place: f32) -> u64 {
        self.ends[group] += 1;
        let mut order = 0;
        if group != OTHERS {
            self.limits[group] = self.limits[group].min(place);
            order = step(place);
        }
        (group as u64 * MOST_STEPS as u64 + order) << 32 | number as u64
    }

    /// Turns the numbers of faces into where they end.
    fn finish(mut self) -> Self {
        for group in 1..COUNT {
            self.ends[group] += self.ends[group - 1];
        }
        self
    }
}

impl Sorter {
    /// Puts the faces of a layer into another order. Inside of a group, those that are the farthest in its direction come first:
    /// whoever sees them sees them in front of the others, and the graphics card doesn't have to work out the colours of what
    /// is hidden behind them. Faces in the same plane stay in their order, because some lie on top of others.
    pub fn sort(&mut self, faces: &mut [Record], shapes: &[Corners]) -> Groups {
        self.shapes.clear();
        self.shapes.extend(shapes.iter().map(|corners| group(places(corners))));
        let mut groups = Groups::new();
        self.order.clear();
        self.order.extend(faces.iter().enumerate().map(|(number, face)| {
            let (group, place) = self.shapes.get(face[5] as usize).copied().unwrap_or((OTHERS, 0.0));
            let block = [face[0], face[0] >> 8, face[0] >> 16].map(unpack_place);
            let moved = DIRECTIONS.get(group).map_or(0.0, |direction| dot(*direction, block));
            groups.add(number, group, place + moved)
        }));
        self.sort_order();
        self.faces.clear();
        self.faces.extend(self.order.iter().map(|entry| faces[*entry as u32 as usize]));
        faces.copy_from_slice(&self.faces);
        groups.finish()
    }

    /// The same for faces as they are before Minecraft 26.4.
    pub fn sort_corners(&mut self, faces: &mut [u32], corner_words: usize) -> Groups {
        let words = 4 * corner_words;
        let mut groups = Groups::new();
        self.order.clear();
        self.order.extend(faces.chunks_exact(words).enumerate().map(|(number, face)| {
            let (group, place) = group(places(face));
            groups.add(number, group, place)
        }));
        self.sort_order();
        self.corners.clear();
        for entry in &self.order {
            self.corners.extend_from_slice(&faces[*entry as u32 as usize * words..][..words]);
        }
        faces[..self.corners.len()].copy_from_slice(&self.corners);
        groups.finish()
    }

    /// Sorts by the upper half, eight bits at a time. What is equal stays in its order.
    fn sort_order(&mut self) {
        for shift in [32, 40] {
            let digit = |entry: u64| (entry >> shift) as usize & 0xff;
            let mut next = [0_usize; 257];
            self.order.iter().for_each(|entry| next[digit(*entry) + 1] += 1);
            for number in 1..next.len() {
                next[number] += next[number - 1];
            }
            self.spare.clear();
            self.spare.resize(self.order.len(), 0);
            for entry in &self.order {
                let place = &mut next[digit(*entry)];
                self.spare[*place] = *entry;
                *place += 1;
            }
            std::mem::swap(&mut self.order, &mut self.spare);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::game::pack_place;

    fn shape(corners: [Place; 4]) -> Corners {
        let mut shape = [0; 32];
        for (number, corner) in corners.into_iter().enumerate() {
            shape[number * 8..][..3].copy_from_slice(&corner.map(f32::to_bits));
        }
        shape
    }

    /// The last number tells the faces apart.
    fn face([x, y, z]: Place, shape: u32, name: u32) -> Record {
        [pack_place(z) << 16 | pack_place(y) << 8 | pack_place(x), 0, 0, 0, 0, shape, 0, name]
    }

    const TOP: [Place; 4] = [[0.0, 1.0, 0.0], [0.0, 1.0, 1.0], [1.0, 1.0, 1.0], [1.0, 1.0, 0.0]];
    const BOTTOM: [Place; 4] = [[0.0, 0.0, 1.0], [0.0, 0.0, 0.0], [1.0, 0.0, 0.0], [1.0, 0.0, 1.0]];
    /// One half of a flower, seen from the south-east.
    const FLOWER: [Place; 4] = [[0.1, 1.0, 0.9], [0.1, 0.0, 0.9], [0.9, 0.0, 0.1], [0.9, 1.0, 0.1]];
    const SLOPE: [Place; 4] = [[0.0, 0.5, 0.0], [0.0, 1.0, 1.0], [1.0, 1.0, 1.0], [1.0, 0.5, 0.0]];

    #[test]
    fn knows_where_faces_look() {
        let found = [TOP, BOTTOM, FLOWER, SLOPE].map(group);
        assert_eq!(found.map(|(group, _)| group), [9, 0, 6, OTHERS]);
        assert_eq!((found[0].1, found[1].1), (1.0, 0.0));
        assert!((found[2].1 - 1.0).abs() < ROUNDING);
        // Nothing can be said about a face with a bend, or one without any size.
        let bent = [TOP[0], TOP[1], TOP[2], [1.0, 1.1, 0.0]];
        assert_eq!([bent, [TOP[0]; 4]].map(|corners| group(corners).0), [OTHERS; 2]);
    }

    #[test]
    fn sorts_faces_from_the_front_to_the_back() {
        let shapes = [TOP, BOTTOM, SLOPE].map(shape);
        let mut faces = [
            face([3.0, 2.0, 0.0], 0, 1),
            face([3.0, 2.0, 0.0], 2, 2),
            face([3.0, 2.0, 0.0], 1, 3),
            face([0.0, 7.0, 5.0], 0, 4),
            face([0.0, 7.0, 5.0], 1, 5),
            // On top of each other.
            face([0.0, 7.0, 5.0], 0, 6),
            // Its shape doesn't exist, which mustn't matter to anybody else.
            face([0.0, 0.0, 0.0], 99, 7),
        ];
        let groups = Sorter::default().sort(&mut faces, &shapes);
        assert_eq!(faces.map(|face| face[7]), [3, 5, 4, 6, 1, 2, 7]);
        assert_eq!(groups.ends, [2, 2, 2, 2, 2, 2, 2, 2, 2, 5, 7]);
        // The undersides can be seen from below 7 and 2, the upper sides from above 3 and 8.
        assert_eq!((groups.limits[0], groups.limits[9]), (-7.0, 3.0));
        assert_eq!(groups.limits[1..9], [f32::INFINITY; 8]);
    }

    #[test]
    fn knows_how_much_room_faces_take() {
        let shapes = [TOP, FLOWER, [[-0.5, 0.0, 0.0], [1.5, 0.0, 0.0], [1.5, 2.0, 1.0], [-0.5, 2.0, 1.0]]].map(shape);
        let packed = |low: [u32; 3], high: [u32; 3]| {
            let all = low.into_iter().chain(high).enumerate();
            Some(all.fold(1 << 30, |packed, (number, value)| packed | (value + 1) << (5 * number)))
        };
        let room = |faces: &[Record]| Some(room(faces, &shapes)).filter(|room| *room != 0);
        assert_eq!(room(&[face([3.0, 2.0, 0.0], 0, 0)]), packed([3, 3, 0], [4, 3, 1]));
        assert_eq!(
            room(&[face([3.0, 2.0, 0.0], 0, 0), face([15.0, 9.0, 15.0], 1, 0)]),
            packed([3, 3, 0], [16, 10, 16])
        );
        // Sticks out in front of the section, and behind it.
        assert_eq!(
            room(&[face([0.0, 0.0, 0.0], 2, 0)]),
            Some(1 << 30 | 1 << 5 | 1 << 10 | 3 << 15 | 3 << 20 | 2 << 25)
        );
        assert_eq!(room(&[face([15.0, 15.0, 15.0], 2, 0)]), packed([14, 15, 15], [17, 17, 16]));
        // Too far away, or unknown.
        let far = shape(TOP.map(|[x, y, z]| [x - 3.0, y, z]));
        assert_eq!(super::room(&[face([0.0, 0.0, 0.0], 0, 0)], &[far]), 0);
        assert_eq!(room(&[face([0.0, 0.0, 0.0], 7, 0)]), None);
        assert_eq!(room(&[]), None);
    }

    /// What is known since Minecraft 26.4 only by a face's shape is the same for whole faces.
    #[test]
    fn treats_whole_faces_the_same() {
        let shapes = [TOP, BOTTOM, FLOWER, SLOPE];
        let blocks = [[3.0, 2.0, 0.0], [0.0, 7.0, 5.0], [15.0, 7.0, 15.0]];
        let (mut faces, mut whole) = (Vec::new(), Vec::new());
        for (number, block) in blocks.into_iter().cycle().take(40).enumerate() {
            let corners = shapes[number * 3 % 4];
            faces.push(face(block, number as u32 * 3 % 4, number as u32));
            for corner in corners {
                whole.extend([0, 1, 2].map(|axis| (corner[axis] + block[axis]).to_bits()));
                whole.extend([number as u32, 0, 0, 0]);
            }
        }
        let shapes = shapes.map(shape);
        assert_eq!(room_of_corners(&whole, 7), room(&faces, &shapes));
        let groups = Sorter::default().sort(&mut faces, &shapes);
        let same = Sorter::default().sort_corners(&mut whole, 7);
        assert_eq!(same.ends, groups.ends);
        assert!(same.limits.iter().zip(groups.limits).all(|(one, other)| *one == other || (one - other).abs() < 1e-5));
        let names: Vec<_> = whole.as_chunks::<28>().0.iter().map(|face| face[3]).collect();
        assert_eq!(names, faces.iter().map(|face| face[7]).collect::<Vec<_>>());
    }

    #[test]
    fn sorts_many_faces() {
        // More than one digit in every part of what it sorts by.
        let shapes = [TOP, BOTTOM].map(shape);
        let mut faces: Vec<_> =
            (0..5000_u32).map(|number| face([0.0, (number * 7 % 16) as f32, 0.0], number % 2, number)).collect();
        let groups = Sorter::default().sort(&mut faces, &shapes);
        assert_eq!(groups.ends[0], 2500);
        let height = |face: &Record| unpack_place(face[0] >> 8);
        let (down, up) = faces.split_at(2500);
        assert!(down.windows(2).all(|pair| (height(&pair[0]), pair[0][7]) < (height(&pair[1]), pair[1][7])));
        assert!(up.windows(2).all(|pair| (-height(&pair[0]), pair[0][7]) < (-height(&pair[1]), pair[1][7])));
    }
}
