//! Makes the faces of a section, in the same order as the game does it.

use crate::area::{Area, Data, Edition, Input, SIDE, STEPS, cell, step};
use crate::corners::{self, Brightness, Exact, straight};
use crate::direction::{COUNT, UP};
use crate::fabric::{self, Look};
use crate::facts::{Corners, Facts, State, Table, cover, flag, model};
use crate::fluid::{Surface, View};
use crate::game::{Angles, Random, offset, pack_place, seed, to_abgr};
use crate::layer;
use crate::shade::{self, Shading};
use crate::visibility::{Solid, between_sides};

/// Something that only Java knows. When it has answered, the section has to be made again.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Question {
    /// Is a face of `state` in this direction drawn if `other` is next to it?
    Pair { state: u32, other: u32, direction: u32 },
    /// Does `state` cover the side of a fluid with this height? `direction` leads from the fluid to the block.
    Side { state: u32, direction: u32, height: u32 },
}

/// A colour that depends on the place, such as that of grass.
#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Tint {
    /// Where the block is in the section: `x | y << 4 | z << 8`.
    pub place: u32,
    pub state: u32,
    /// Which of the block's colours. [`Tint::FLUID`]: that of its fluid.
    pub index: u32,
}

impl Tint {
    pub const FLUID: u32 = u32::MAX;
    /// For faces that aren't coloured.
    const NONE: u32 = u32::MAX;
}

/// A face as the graphics card gets it, without what it shares with others that look the same.
pub type Record = [u32; 8];

/// The number of a face that a fluid made for this section begins here.
const OWN: u32 = 1 << 31;

/// One of the kinds of terrain.
#[derive(Default)]
struct Layer {
    records: Vec<Record>,
    /// For each record which of the [`Mesher::tints`] it has, or [`Tint::NONE`].
    tints: Vec<u32>,
    /// The different faces: numbers in [`Facts::corners`], or, from [`OWN`] on, in [`Mesher::own`].
    faces: Vec<u32>,
    /// For each record, what is only needed for versions before Minecraft 26.4.
    exact: Vec<Exact>,
}

impl Layer {
    fn clear(&mut self) {
        self.records.clear();
        self.tints.clear();
        self.faces.clear();
        self.exact.clear();
    }

    fn add(&mut self, [x, y, z]: [f32; 3], face: u32, shading: Shading, tint: u32) {
        let place = pack_place(z) << 16 | pack_place(y) << 8 | pack_place(x);
        let light = shading.light;
        // The colour is filled in later. White is what most faces have.
        self.records.push([place, u32::MAX, shading.brightness, light as u32, (light >> 32) as u32, face, 0, 0]);
        self.tints.push(tint);
    }
}

/// How it went.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Outcome {
    Done,
    /// There are [`Mesher::questions`] to be answered first.
    Asks,
    /// There is something in the section that only the game itself can draw.
    OnlyJava,
}

/// Remembers which faces a section has had already. Clearing it costs nothing.
#[derive(Default)]
struct Seen {
    turn: u32,
    /// For every face the turn in which it was used last, and its number in its layer.
    faces: Vec<(u32, u32)>,
}

impl Seen {
    fn next_turn(&mut self, faces: usize) {
        if self.turn == u32::MAX {
            self.faces.fill((0, 0));
            self.turn = 0;
        }
        self.turn += 1;
        self.faces.resize(self.faces.len().max(faces), (0, 0));
    }

    fn number(&mut self, face: u32, layer: &mut Vec<u32>) -> u32 {
        let (turn, number) = &mut self.faces[face as usize];
        if *turn != self.turn {
            *turn = self.turn;
            *number = layer.len() as u32;
            layer.push(face);
        }
        *number
    }
}

/// Everything that is needed to make one section after the other. Each thread has its own.
#[derive(Default)]
pub struct Mesher {
    area: Area,
    layers: [Layer; layer::COUNT],
    seen: Seen,
    /// Faces of fluids, which exist only in this section.
    own: Vec<Corners>,
    own_numbers: Table<(Corners, u32), u32>,
    /// The parts of the model of the block that is being made.
    parts: Vec<u32>,
    pub questions: Vec<Question>,
    pub tints: Vec<Tint>,
    /// The places of blocks with something that is drawn in another way, as in [`Tint::place`].
    pub entities: Vec<u32>,
    /// Between which sides one can look through the section.
    pub visibility: u64,
}

/// A block and where it is.
struct Block<'a> {
    state: &'a State,
    number: u32,
    cell: usize,
    place: [usize; 3],
}

impl Block<'_> {
    fn packed_place(&self) -> u32 {
        (self.place[0] | self.place[1] << 4 | self.place[2] << 8) as u32
    }
}

impl Mesher {
    /// Makes the faces of a section. What came out is there until the next call.
    pub fn mesh(&mut self, facts: &Facts, input: &Input, data: Data) -> Outcome {
        self.layers.iter_mut().for_each(Layer::clear);
        self.questions.clear();
        self.tints.clear();
        self.entities.clear();
        self.own.clear();
        self.own_numbers.clear();
        self.seen.next_turn(facts.faces.len());
        if !self.area.read(input, data, facts) {
            return Outcome::OnlyJava;
        }

        let mut solid = [0_u32; SIDE * SIDE];
        let mut together = 0;
        // The outermost ones decide on shadows only.
        for y in 1..SIDE - 1 {
            for z in 1..SIDE - 1 {
                let row = y * SIDE + z;
                for (x, state) in self.area.cells[row * SIDE..][..SIDE].iter().enumerate() {
                    let flags = facts.states[*state as usize].flags;
                    together |= flags;
                    solid[row] |= u32::from(flags & flag::COVERS != 0) << x;
                }
            }
        }
        if together & flag::ONLY_JAVA != 0 {
            return Outcome::OnlyJava;
        }
        let rows: Solid =
            std::array::from_fn(|row| (solid[cell(0, row >> 4, row & 15) / SIDE] >> crate::area::BORDER) as u16);
        self.visibility = between_sides(&rows);

        for z in 0..16 {
            for y in 0..16 {
                let row = cell(0, y, z) / SIDE;
                let here = solid[row];
                // Blocks between solid ones can't be seen, whatever they are, unless they aren't quite where they belong.
                let hidden =
                    here << 1 & here >> 1 & solid[row + 1] & solid[row - 1] & solid[row + SIDE] & solid[row - SIDE];
                for x in 0..16 {
                    let cell = cell(x, y, z);
                    let number = self.area.cells[cell];
                    let state = &facts.states[number as usize];
                    if state.is(flag::AIR) || state.is(flag::ONLY_SIDES) && hidden >> (x + crate::area::BORDER) & 1 != 0
                    {
                        continue;
                    }
                    let block = Block { state, number, cell, place: [x, y, z] };
                    if state.is(flag::HAS_ENTITY) {
                        self.entities.push(block.packed_place());
                    }
                    if state.fluid != 0 {
                        self.fluid(facts, &block);
                    }
                    if state.is(flag::HAS_MODEL) {
                        self.model(facts, &block);
                    }
                }
            }
        }
        if self.questions.is_empty() { Outcome::Done } else { Outcome::Asks }
    }

    fn fluid(&mut self, facts: &Facts, block: &Block) {
        let Some(angles) = Angles::get() else {
            return;
        };
        let fluid = &facts.fluids[block.state.fluid as usize];
        let layer = &mut self.layers[fluid.layer as usize];
        let (tints, own, own_numbers) = (&mut self.tints, &mut self.own, &mut self.own_numbers);
        let mut tint = Tint::NONE;
        let place = block.place.map(|part| part as f32);
        let (fabric, edition) = (self.area.fabric, self.area.edition);
        let mut view = View { area: &self.area, facts, angles, questions: &mut self.questions };
        view.surfaces(block.cell, block.place, |Surface { corners, direction, shading }| {
            if fluid.tinted && tint == Tint::NONE {
                tint = tints.len() as u32;
                tints.push(Tint { place: block.packed_place(), state: block.number, index: Tint::FLUID });
            }
            // The game tells faces apart that look the same but belong to different sides.
            let kind = fluid.layer << 3 | if fabric { 0 } else { direction as u32 };
            let number = *own_numbers.entry((corners, kind)).or_insert_with(|| {
                let number = layer.faces.len() as u32;
                layer.faces.push(OWN | own.len() as u32);
                own.push(corners);
                number
            });
            layer.add(place, number, shading, tint);
            if facts.corner_words != 0 {
                let (brightness, direction) = match edition {
                    // All faces of a fluid say that they look up.
                    Edition::V1_21 => (Brightness::Exact(shading.exact), UP),
                    _ => (Brightness::Fluid(shading.exact[0]), direction),
                };
                layer.exact.push(Exact { place, brightness, way: straight(direction) });
            }
        });
    }

    /// Finds out which parts the block's model has in this place.
    fn choose(&mut self, facts: &Facts, block: &Block) {
        self.parts.clear();
        let root = block.state.model as usize;
        if facts.models[root] == model::PART {
            self.parts.push(facts.models[root + 1]);
            return;
        }
        let place: [i32; 3] = std::array::from_fn(|axis| {
            self.area.origin[axis] + block.place[axis] as i32 + i32::from(block.state.seed[axis])
        });
        let mut random = Random::new(seed(place[0], place[1], place[2]));
        self.collect(facts, root, &mut random);
    }

    fn collect(&mut self, facts: &Facts, at: usize, random: &mut Random) {
        let words = &facts.models[at..];
        match words[0] {
            model::PART => self.parts.push(words[1]),
            model::CHOICE => {
                let choice = random.below(words[1] as i32) as u32;
                let (choices, _) = words[3..][..words[2] as usize * 2].as_chunks();
                if let Some([_, chosen]) = choices.iter().find(|[weight, _]| choice < *weight) {
                    self.collect(facts, *chosen as usize, random);
                }
            }
            model::ALL => {
                let seed = random.long();
                for index in 0..words[1] as usize {
                    self.collect(facts, words[2 + index] as usize, &mut Random::new(seed));
                }
            }
            _ => {}
        }
    }

    /// Whether the face of a block towards a neighbour can be seen.
    fn shows(&mut self, facts: &Facts, block: &Block, direction: usize) -> bool {
        let neighbour = self.area.cells[step(block.cell, STEPS[direction])];
        let other = &facts.states[neighbour as usize];
        let covered = other.covers[direction ^ 1];
        if covered == cover::EVERYTHING {
            return false;
        }
        let simple = covered == cover::NOTHING || block.state.covers[direction] == cover::NOTHING;
        if simple && block.state.is(flag::NO_OWN_RULE) {
            return true;
        }
        facts.pair(block.number, neighbour, direction).unwrap_or_else(|| {
            self.questions.push(Question::Pair { state: block.number, other: neighbour, direction: direction as u32 });
            false
        })
    }

    fn model(&mut self, facts: &Facts, block: &Block) {
        self.choose(facts, block);
        let Some(first) = self.parts.first().copied() else {
            return;
        };
        let may_be_smooth = self.area.soft_shadows && block.state.emission == 0;
        let first_is_smooth = facts.parts[first as usize].smooth;
        let mut place = block.place.map(|part| part as f32);
        if block.state.offset != 0 {
            let [x, z] = [0, 2].map(|axis| self.area.origin[axis] + block.place[axis] as i32);
            let [horizontal, vertical] = block.state.reach;
            let moved = offset(x, z, block.state.offset == 2, horizontal, vertical);
            for axis in 0..3 {
                // Since Minecraft 26.1, Fabric API only rounds the sum.
                place[axis] = if self.area.fabric && self.area.edition != Edition::V1_21 {
                    (f64::from(place[axis]) + moved[axis]) as f32
                } else {
                    place[axis] + moved[axis] as f32
                };
            }
        }

        let mut known = [None; COUNT];
        let mut colours = [Tint::NONE; 4];
        for part in 0..self.parts.len() {
            let part = facts.parts[self.parts[part] as usize];
            // The game goes by the first part for all of them.
            let smooth = may_be_smooth && if self.area.fabric { part.smooth } else { first_is_smooth };
            for (side, list) in part.lists.into_iter().enumerate() {
                if list.count == 0 {
                    continue;
                }
                let mut light = None;
                if side < COUNT {
                    let shows = known[side].unwrap_or_else(|| self.shows(facts, block, side));
                    known[side] = Some(shows);
                    if !shows {
                        continue;
                    }
                    if !smooth && !self.area.fabric {
                        light = Some(shade::lit(block.state, self.area.light(step(block.cell, STEPS[side]))));
                    }
                }
                for number in &facts.lists[list.first as usize..][..list.count as usize] {
                    let face = &facts.faces[*number as usize];
                    let (area, state, cell) = (&self.area, block.state, block.cell);
                    let shading = match (area.fabric, smooth) {
                        (false, true) => shade::smooth(area, facts, state, cell, face),
                        (false, false) => shade::even(area, state, cell, face, light),
                        (true, true) => fabric::smooth(area, facts, state, cell, *number),
                        (true, false) => {
                            fabric::even(area, facts, state, cell, *number, (side < COUNT).then_some(side))
                        }
                    };
                    let tint = self.tint(block, face.tint, &mut colours);
                    let layer = &mut self.layers[face.layer as usize];
                    let Look { same, way, .. } = facts.fabric[*number as usize];
                    let number = if self.area.fabric { same } else { *number };
                    let number = self.seen.number(number, &mut layer.faces);
                    layer.add(place, number, shading, tint);
                    if facts.corner_words != 0 {
                        // The game's own code says what the model says. Fabric API looks for itself.
                        let way = if self.area.fabric { way } else { straight(face.direction as usize) };
                        let brightness = match self.area.edition {
                            Edition::V1_21 if self.area.fabric => Brightness::Scaled(shading.exact),
                            Edition::V1_21 => Brightness::Exact(shading.exact),
                            _ => Brightness::Rounded,
                        };
                        layer.exact.push(Exact { place, brightness, way });
                    }
                }
            }
        }
    }

    /// Asks for a colour of a block, but only once.
    fn tint(&mut self, block: &Block, index: i8, known: &mut [u32; 4]) -> u32 {
        if index < 0 || index as u8 >= block.state.tints {
            return Tint::NONE;
        }
        let slot = known.get_mut(index as usize);
        if let Some(tint) = slot.as_deref().filter(|tint| **tint != Tint::NONE) {
            return *tint;
        }
        let tint = self.tints.len() as u32;
        self.tints.push(Tint { place: block.packed_place(), state: block.number, index: index as u32 });
        if let Some(slot) = slot {
            *slot = tint;
        }
        tint
    }

    /// How many faces a layer has, and how many different ones.
    pub fn count(&self, layer: usize) -> (usize, usize) {
        (self.layers[layer].records.len(), self.layers[layer].faces.len())
    }

    /// Writes a layer for versions before Minecraft 26.4: all faces, one after the other ([`corners`]).
    ///
    /// # Panics
    ///
    /// If `target` doesn't have the right size, or colours are missing.
    pub fn write_corners(&self, facts: &Facts, layer: usize, colours: &[u32], target: &mut [u32]) {
        let layer = &self.layers[layer];
        assert_eq!(target.len(), layer.records.len() * 4 * facts.corner_words, "the wrong size");
        let targets = target.chunks_exact_mut(4 * facts.corner_words);
        for (((record, tint), exact), target) in layer.records.iter().zip(&layer.tints).zip(&layer.exact).zip(targets) {
            let colour = if *tint == Tint::NONE { u32::MAX } else { colours[*tint as usize] };
            let light = u64::from(record[3]) | u64::from(record[4]) << 32;
            let shading = Shading { brightness: record[2], light, ..Shading::default() };
            corners::write(target, self.corners(facts, layer.faces[record[5] as usize]), exact, shading, colour);
        }
    }

    fn corners<'a>(&'a self, facts: &'a Facts, face: u32) -> &'a Corners {
        if face & OWN != 0 { &self.own[(face ^ OWN) as usize] } else { &facts.corners[face as usize] }
    }

    /// Writes a layer as the graphics card gets it: first all faces, then the different ones that they refer to.
    /// `colours` are the answers to [`Mesher::tints`], as the game keeps them.
    ///
    /// # Panics
    ///
    /// If `target` doesn't have the right size, or colours are missing.
    pub fn write(&self, facts: &Facts, layer: usize, colours: &[u32], target: &mut [u32]) {
        let layer = &self.layers[layer];
        let (records, faces) = target.split_at_mut(layer.records.len() * 8);
        let (records, faces) = (records.as_chunks_mut().0, faces.as_chunks_mut().0);
        assert_eq!((records.len(), faces.len()), (layer.records.len(), layer.faces.len()), "the wrong size");
        for ((record, tint), target) in layer.records.iter().zip(&layer.tints).zip(records) {
            *target = *record;
            if *tint != Tint::NONE {
                // The last part, which only Fabric API's shader looks at, comes first.
                target[1] = to_abgr(colours[*tint as usize]).rotate_left(8);
            }
        }
        for (face, target) in layer.faces.iter().zip(faces) {
            *target = *self.corners(facts, *face);
        }
    }
}
