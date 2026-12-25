//! The blocks and the light of a section, and of as much around it as decides on how the section looks.

use crate::direction::COUNT;
use crate::facts::{Facts, State, flag};
use crate::game::light;

/// Two blocks more than the section on each side.
pub const BORDER: usize = 2;
pub const SIDE: usize = 16 + 2 * BORDER;
pub const CELLS: usize = SIDE * SIDE * SIDE;

const STEP_X: isize = 1;
const STEP_Z: isize = SIDE as isize;
const STEP_Y: isize = (SIDE * SIDE) as isize;

/// How far apart neighbours are in [`Area::cells`], by direction.
pub const STEPS: [isize; COUNT] = [-STEP_Y, STEP_Y, -STEP_Z, STEP_Z, -STEP_X, STEP_X];

/// The place of a block, counted from the section's lowest corner.
pub const fn cell(x: usize, y: usize, z: usize) -> usize {
    (y + BORDER) * SIDE * SIDE + (z + BORDER) * SIDE + x + BORDER
}

#[inline]
pub fn step(cell: usize, by: isize) -> usize {
    cell.wrapping_add_signed(by)
}

/// The blocks of one section, as the game keeps them: a list of the different ones, and small numbers that lead into it.
#[repr(C)]
#[derive(Clone, Copy, Debug, Default)]
pub struct Blocks {
    /// Where the list begins, counted in numbers of 32 bits from the beginning of the data.
    pub palette: u32,
    /// How many different blocks there are. 0: only air.
    pub count: u32,
    /// How many bits each of the small numbers has. 0: all blocks are the first one.
    pub bits: u32,
    /// Where the small numbers begin, counted in numbers of 64 bits.
    pub storage: u32,
    /// How many of those numbers of 64 bits were left out at the beginning, because nobody needs them.
    pub skipped: u32,
}

/// The light of one kind in one section.
#[repr(C)]
#[derive(Clone, Copy, Debug, Default)]
pub struct Light {
    /// Up to 15: the same everywhere. [`Light::EACH`] and [`Light::LOWEST`]: half a byte for each place.
    pub kind: u32,
    /// Where the light begins, counted in bytes.
    pub data: u32,
    /// How many bytes were left out at the beginning.
    pub skipped: u32,
}

impl Light {
    pub const EACH: u32 = 16;
    /// The section has no light of its own, so that of the lowest places in the one above counts for all heights.
    pub const LOWEST: u32 = 17;
}

/// What Java writes about a section. The data that the numbers lead to comes right after it.
#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct Input {
    /// The section's lowest corner in the world.
    pub origin: [i32; 3],
    /// [`Input::SOFT_SHADOWS`], [`Input::FABRIC`] and the [`Edition`].
    pub options: u32,
    /// How bright faces are, by direction.
    pub shading: [f32; COUNT],
    /// The section is number 13. x goes first, then y, then z.
    pub blocks: [Blocks; 27],
    /// From blocks and from the sky.
    pub light: [[Light; 2]; 27],
    /// So that the data after it begins at a whole number of 64 bits.
    pub filler: u32,
}

const _: () = assert!(Input::SIZE.is_multiple_of(8));

impl Input {
    pub const SOFT_SHADOWS: u32 = 1;
    /// The light is calculated as Fabric API does it ([`crate::fabric`]).
    pub const FABRIC: u32 = 2;
    /// Where the number of the edition begins.
    pub const EDITION: u32 = 4;
    /// Java checks that it has the same.
    pub const SIZE: usize = size_of::<Self>();
}

/// The versions of the game don't all draw the world in the same way.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Edition {
    /// Since 26.2.
    #[default]
    Latest,
    /// 26.1, 26.1.1 and 26.1.2.
    V26_1,
    /// 1.21.11.
    V1_21,
}

impl Edition {
    fn of(options: u32) -> Self {
        match options >> Input::EDITION & 3 {
            0 => Self::Latest,
            1 => Self::V26_1,
            _ => Self::V1_21,
        }
    }
}

pub struct Area {
    pub origin: [i32; 3],
    pub soft_shadows: bool,
    pub fabric: bool,
    pub edition: Edition,
    pub shading: [f32; COUNT],
    /// The state of each block.
    pub cells: Box<[u32; CELLS]>,
    light: Box<[u32; CELLS]>,
}

/// The blocks of a neighbour that belong to the area, along one axis, and where they come first in it.
fn span(neighbour: usize) -> (std::ops::Range<usize>, usize) {
    match neighbour {
        0 => (16 - BORDER..16, 0),
        1 => (0..16, BORDER),
        _ => (0..BORDER, BORDER + 16),
    }
}

/// The same for light, which is only needed one block around the section.
fn light_span(neighbour: usize) -> (std::ops::Range<usize>, usize) {
    match neighbour {
        0 => (15..16, BORDER - 1),
        1 => (0..16, BORDER),
        _ => (0..1, BORDER + 16),
    }
}

impl Default for Area {
    fn default() -> Self {
        Self {
            origin: [0; 3],
            soft_shadows: true,
            fabric: false,
            edition: Edition::Latest,
            shading: [1.0; COUNT],
            cells: Box::new([0; CELLS]),
            light: Box::new([0; CELLS]),
        }
    }
}

impl Area {
    /// Unpacks what Java has written. Says whether that was possible: not if Java hasn't told about one of the blocks.
    pub fn read(&mut self, input: &Input, data: Data, facts: &Facts) -> bool {
        self.origin = input.origin;
        self.soft_shadows = input.options & Input::SOFT_SHADOWS != 0;
        self.fabric = input.options & Input::FABRIC != 0;
        self.edition = Edition::of(input.options);
        self.shading = input.shading;
        for (number, blocks) in input.blocks.iter().enumerate() {
            let neighbour = [number % 3, number / 3 % 3, number / 9];
            if !self.read_blocks(*blocks, neighbour, data, facts) {
                return false;
            }
            let [from_blocks, from_sky] = input.light[number];
            self.read_light(from_blocks, from_sky, neighbour, data);
        }
        true
    }

    fn read_blocks(&mut self, blocks: Blocks, neighbour: [usize; 3], data: Data, facts: &Facts) -> bool {
        let [(xs, to_x), (ys, to_y), (zs, to_z)] = neighbour.map(span);
        let palette = &data.numbers()[blocks.palette as usize..][..blocks.count as usize];
        if !palette.iter().all(|state| facts.state(*state).is(flag::KNOWN)) {
            return false;
        }
        let row_at = |y: usize, z: usize| {
            let first = (to_y + y - ys.start) * SIDE * SIDE + (to_z + z - zs.start) * SIDE + to_x;
            first..first + xs.len()
        };
        if blocks.count == 0 || blocks.bits == 0 {
            // Air is always number 0.
            let state = palette.first().copied().unwrap_or(0);
            for y in ys.clone() {
                for z in zs.clone() {
                    self.cells[row_at(y, z)].fill(state);
                }
            }
            return true;
        }
        let storage = &data.longs()[blocks.storage as usize..];
        let (bits, mask) = (blocks.bits, (1_u64 << blocks.bits) - 1);
        let in_each = 64 / bits as usize;
        for y in ys.clone() {
            for z in zs.clone() {
                let first = y << 8 | z << 4 | xs.start;
                let mut long = first / in_each - blocks.skipped as usize;
                let mut left = in_each - first % in_each;
                let mut packed = storage[long] >> ((first % in_each) as u32 * bits);
                for cell in &mut self.cells[row_at(y, z)] {
                    if left == 0 {
                        long += 1;
                        packed = storage[long];
                        left = in_each;
                    }
                    *cell = palette[(packed & mask) as usize];
                    packed >>= bits;
                    left -= 1;
                }
            }
        }
        true
    }

    fn read_light(&mut self, from_blocks: Light, from_sky: Light, neighbour: [usize; 3], data: Data) {
        let [(xs, to_x), (ys, to_y), (zs, to_z)] = neighbour.map(light_span);
        let even = (from_blocks.kind < Light::EACH && from_sky.kind < Light::EACH)
            .then(|| light::pack(from_blocks.kind, from_sky.kind));
        let amount = |light: Light, x: usize, y: usize, z: usize| -> u32 {
            if light.kind < Light::EACH {
                return light.kind;
            }
            let y = if light.kind == Light::LOWEST { 0 } else { y };
            let place = y << 8 | z << 4 | x;
            let both = data.bytes()[light.data as usize + (place >> 1) - light.skipped as usize];
            u32::from(both >> (4 * (place & 1)) & 15)
        };
        for y in ys.clone() {
            for z in zs.clone() {
                let first = (to_y + y - ys.start) * SIDE * SIDE + (to_z + z - zs.start) * SIDE + to_x;
                let row = &mut self.light[first..first + xs.len()];
                if let Some(even) = even {
                    row.fill(even);
                    continue;
                }
                for (x, cell) in xs.clone().zip(row) {
                    *cell = light::pack(amount(from_blocks, x, y, z), amount(from_sky, x, y, z));
                }
            }
        }
    }

    pub fn state<'a>(&self, facts: &'a Facts, cell: usize) -> &'a State {
        &facts.states[self.cells[cell] as usize]
    }

    /// The light from blocks and from the sky, without what the block in this place adds.
    pub fn light(&self, cell: usize) -> u32 {
        self.light[cell]
    }
}

/// What follows an [`Input`]: numbers of different sizes, one after the other.
#[derive(Clone, Copy)]
pub struct Data<'a>(&'a [u64]);

impl<'a> Data<'a> {
    pub fn new(data: &'a [u64]) -> Self {
        Self(data)
    }

    fn longs(self) -> &'a [u64] {
        self.0
    }

    fn numbers(self) -> &'a [u32] {
        // SAFETY: Every pattern of bits is a number, there is as much of them, and they need less alignment.
        unsafe { std::slice::from_raw_parts(self.0.as_ptr().cast(), self.0.len() * 2) }
    }

    fn bytes(self) -> &'a [u8] {
        // SAFETY: As above.
        unsafe { std::slice::from_raw_parts(self.0.as_ptr().cast(), self.0.len() * 8) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::game::Random;

    /// Says that so many states are known, and nothing else about them.
    fn facts(states: u32) -> Facts {
        let known = State { flags: flag::KNOWN, ..State::default() };
        let mut facts = Facts::default();
        facts.states.resize(states as usize, known);
        facts
    }

    fn input() -> Input {
        Input {
            origin: [0; 3],
            options: 0,
            shading: [1.0; COUNT],
            blocks: [Blocks::default(); 27],
            light: [[Light::default(); 2]; 27],
            filler: 0,
        }
    }

    #[test]
    fn blocks_come_out_as_they_were_packed() {
        const STATES: u32 = 700;
        let mut random = Random::new(1);
        for bits in 1..=16_u32 {
            let mut input = input();
            let mut data = Vec::new();
            let mut expected = Vec::new();
            for (number, blocks) in input.blocks.iter_mut().enumerate() {
                let count = (1 << bits).min(STATES);
                let palette: Vec<u32> = (0..count).map(|_| random.below(STATES as i32) as u32).collect();
                let places: Vec<u32> = (0..4096).map(|_| random.below(count as i32) as u32).collect();
                let in_each = 64 / bits as usize;
                let packed: Vec<u64> = places
                    .chunks(in_each)
                    .map(|chunk| chunk.iter().rev().fold(0, |all, place| all << bits | u64::from(*place)))
                    .collect();
                let first = data.len() as u32;
                data.extend(
                    palette.chunks(2).map(|two| u64::from(two[0]) | u64::from(two.get(1).copied().unwrap_or(0)) << 32),
                );
                // As Java does it: below and above the section, only two rows are needed.
                let (skipped, end) = match number / 3 % 3 {
                    0 => ((14 << 8) / in_each, packed.len()),
                    1 => (0, packed.len()),
                    _ => (0, (2 << 8) / in_each + 1),
                };
                *blocks =
                    Blocks { palette: first * 2, count, bits, storage: data.len() as u32, skipped: skipped as u32 };
                data.extend(&packed[skipped..end.min(packed.len())]);
                expected.push(places.iter().map(|place| palette[*place as usize]).collect::<Vec<_>>());
            }
            let mut area = Area::default();
            assert!(area.read(&input, Data::new(&data), &facts(STATES)));
            for place in 0..CELLS {
                // Counted from the corner of the lowest neighbour.
                let [x, z, y] = [place % SIDE, place / SIDE % SIDE, place / SIDE / SIDE].map(|part| part + 16 - BORDER);
                let states = &expected[x / 16 + y / 16 * 3 + z / 16 * 9];
                assert_eq!(
                    area.cells[place],
                    states[(y % 16) << 8 | (z % 16) << 4 | (x % 16)],
                    "{bits} bits: {x} {y} {z}"
                );
            }
        }
    }

    #[test]
    fn unknown_blocks_are_refused() {
        let mut facts = facts(3);
        facts.states[2].flags = 0;
        for (state, expected) in [(0, true), (1, true), (2, false), (3, false), (u32::MAX, false)] {
            let mut input = input();
            input.blocks[13] = Blocks { count: 1, ..Blocks::default() };
            let found = Area::default().read(&input, Data::new(&[u64::from(state)]), &facts);
            assert_eq!(found, expected, "state {state}");
        }
    }

    #[test]
    fn light_can_be_even_or_different_everywhere_or_come_from_above() {
        let mut input = input();
        // Rising along x, and one more for each height.
        let amount = |x: usize, y: usize| ((x + y) & 15) as u64;
        let layer: Vec<u64> =
            (0..256).map(|long| (0..16).rev().fold(0, |all, x| all << 4 | amount(x, long >> 4))).collect();
        input.light = [[Light { kind: 3, ..Light::default() }, Light { kind: 15, ..Light::default() }]; 27];
        input.light[13][0] = Light { kind: Light::EACH, data: 0, skipped: 0 };
        input.light[13][1] = Light { kind: Light::LOWEST, data: 0, skipped: 0 };
        // Only the highest row, right after the other one.
        input.light[10][0] = Light { kind: Light::EACH, data: 2048, skipped: 15 * 128 };
        let data: Vec<u64> = layer.iter().chain(&layer[240..]).copied().collect();
        let mut area = Area::default();
        assert!(area.read(&input, Data::new(&data), &facts(1)));
        assert_eq!(area.light(cell(5, 2, 9)), light::pack(7, 5));
        assert_eq!(area.light(cell(15, 15, 0)), light::pack(14, 15));
        assert_eq!(area.light(step(cell(4, 0, 0), STEPS[crate::direction::DOWN])), light::pack(3, 15));
        assert_eq!(area.light(step(cell(15, 0, 0), STEPS[crate::direction::EAST])), light::pack(3, 15));
    }
}
