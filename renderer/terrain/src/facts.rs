//! What the mesher knows about blocks, their models and fluids.
//!
//! Java tells it, in messages that `Lessons.java` writes. Everything has a number: states of blocks have the game's own ones, and
//! faces, parts and models are counted by Java as it comes across them.

use std::collections::HashMap;
use std::hash::{BuildHasherDefault, Hasher};

use crate::direction;
use crate::fabric::Look;
use crate::game::Angles;
use crate::layer;
use crate::shade::Weights;

/// What is true for one state of a block. The other side is `Lessons.java`.
pub mod flag {
    /// Java has told about this state.
    pub const KNOWN: u32 = 1;
    pub const AIR: u32 = 1 << 1;
    /// Fills its whole place, so nothing behind it can be seen.
    pub const COVERS: u32 = 1 << 2;
    /// Has something that is drawn in another way, such as a chest.
    pub const HAS_ENTITY: u32 = 1 << 3;
    pub const HAS_MODEL: u32 = 1 << 4;
    /// Light gets through it, which matters for soft shadows.
    pub const LETS_LIGHT_THROUGH: u32 = 1 << 5;
    /// Looks fully lit.
    pub const GLOWS: u32 = 1 << 6;
    /// One can stand on it like on a whole block.
    pub const FULL: u32 = 1 << 7;
    /// Doesn't have its own rule for leaving out faces next to its own kind, as glass has.
    pub const NO_OWN_RULE: u32 = 1 << 8;
    /// Water next to it is drawn with its overlay picture.
    pub const OVERLAY: u32 = 1 << 9;
    /// Fluids next to it stand a little lower.
    pub const HOLDS_FLUID: u32 = 1 << 10;
    /// Fluids don't flow through it to what is below.
    pub const BLOCKS_FLOW: u32 = 1 << 11;
    /// All four sides follow: falling water sticks to it on the side towards north, south, west or east.
    pub const STICKY_NORTH: u32 = 1 << 12;
    /// Only the game itself knows what this is like in its place, so it has to draw everything next to it.
    pub const ONLY_JAVA: u32 = 1 << 16;
    /// All that can be seen of it are its sides. If its neighbours cover them, there is nothing to draw.
    pub const ONLY_SIDES: u32 = 1 << 17;
}

/// How much of one side a block covers.
pub mod cover {
    pub const NOTHING: u8 = 0;
    pub const EVERYTHING: u8 = 1;
    pub const SOMETHING: u8 = 2;
}

#[derive(Clone, Copy, Debug, Default)]
pub struct State {
    pub flags: u32,
    /// How bright it shines, from 0 to 15.
    pub emission: u32,
    /// How bright soft shadows next to it are.
    pub shade: f32,
    /// How much of each side it covers ([`cover`]).
    pub covers: [u8; direction::COUNT],
    /// 0: stands in the middle. 1: moved sideways. 2: also down.
    pub offset: u8,
    pub fluid: u16,
    pub reach: [f32; 2],
    /// Which block's place decides on the look, seen from this one. Both halves of a door look the same.
    pub seed: [i8; 3],
    /// How many colours it can have that depend on the place.
    pub tints: u8,
    /// Where its model begins in [`Facts::models`].
    pub model: u32,
}

impl State {
    pub fn is(&self, flag: u32) -> bool {
        self.flags & flag != 0
    }
}

/// A face as a model has it.
#[derive(Clone, Copy, Debug)]
pub struct Face {
    pub direction: u8,
    pub layer: u8,
    /// Which of the block's colours it has, or -1.
    pub tint: i8,
    /// Whose brightness it has. Usually its own direction.
    pub shading: u8,
    pub emission: u8,
    /// It doesn't reach all four edges of its side.
    pub partial: bool,
    /// It is parallel to its side.
    pub flat: bool,
    /// It is right on its side, not inside of the block.
    pub outside: bool,
    /// Where it is in [`Facts::weights`], if it's partial.
    pub weights: u32,
}

/// The four corners of a face as the graphics card gets them: for each one its place, where its picture is, and a colour that
/// only Fabric API's shader looks at. The rest is empty.
pub type Corners = [u32; 32];

/// Where the colour of a corner is.
pub const COLOUR: usize = 5;

/// Some faces that belong together.
#[derive(Clone, Copy, Debug, Default)]
pub struct Range {
    pub first: u32,
    pub count: u32,
}

/// The sides of a part, and then what isn't on any side.
pub const LISTS: usize = direction::COUNT + 1;

#[derive(Clone, Copy, Debug, Default)]
pub struct Part {
    pub smooth: bool,
    pub lists: [Range; LISTS],
}

/// The kinds of models in [`Facts::models`]. A number for the kind is followed by:
pub mod model {
    /// The number of a [`super::Part`].
    pub const PART: u32 = 0;
    /// The sum of all weights, the number of choices, and for each one the sum of the weights up to it, and where its model is.
    pub const CHOICE: u32 = 1;
    /// The number of models, and where they are. All of them are drawn.
    pub const ALL: u32 = 2;
    /// Nothing follows, and nothing is drawn.
    pub const NOTHING: u32 = 3;
}

/// Where a picture is in the big one that has them all.
#[derive(Clone, Copy, Debug, Default)]
pub struct Sprite {
    pub u: [f32; 2],
    pub v: [f32; 2],
}

impl Sprite {
    pub fn u(&self, part: f32) -> f32 {
        self.u[0] + (self.u[1] - self.u[0]) * part
    }

    pub fn v(&self, part: f32) -> f32 {
        self.v[0] + (self.v[1] - self.v[0]) * part
    }
}

/// One state of a fluid.
#[derive(Clone, Copy, Debug, Default)]
pub struct Fluid {
    /// The same number for all states of water.
    pub kind: u32,
    pub height: f32,
    pub falls: bool,
    pub layer: u32,
    pub tinted: bool,
    pub still: Sprite,
    pub flowing: Sprite,
    pub overlay: Option<Sprite>,
}

/// Mixes the bits of a number well enough for a table.
#[derive(Default)]
pub struct Mixer(u64);

impl Hasher for Mixer {
    fn finish(&self) -> u64 {
        self.0
    }

    fn write(&mut self, bytes: &[u8]) {
        let (chunks, rest) = bytes.as_chunks();
        chunks.iter().for_each(|chunk| self.write_u64(u64::from_le_bytes(*chunk)));
        rest.iter().for_each(|byte| self.write_u64(u64::from(*byte)));
    }

    fn write_u64(&mut self, value: u64) {
        self.0 = (self.0 ^ value).wrapping_mul(0x9e37_79b9_7f4a_7c15);
        self.0 ^= self.0 >> 32;
    }

    fn write_u32(&mut self, value: u32) {
        self.write_u64(u64::from(value));
    }
}

pub type Table<K, V> = HashMap<K, V, BuildHasherDefault<Mixer>>;

#[derive(Default)]
pub struct Facts {
    /// How many words the graphics card gets for a corner of a face ([`crate::corners`]). 0 since Minecraft 26.4.
    pub corner_words: usize,
    pub states: Vec<State>,
    pub faces: Vec<Face>,
    pub corners: Vec<Corners>,
    pub weights: Vec<Weights>,
    /// The same faces as Fabric API sees them.
    pub fabric: Vec<Look>,
    pub fabric_weights: Vec<Weights>,
    /// For the corners and the layer, the first face that has them.
    first: Table<(Corners, u8), u32>,
    /// The faces of all parts, as numbers.
    pub lists: Vec<u32>,
    pub parts: Vec<Part>,
    pub models: Vec<u32>,
    /// Number 0 is no fluid.
    pub fluids: Vec<Fluid>,
    /// Whether a face is drawn if this block is next to that one, as Java said ([`pair`]).
    pairs: Table<u64, bool>,
    /// Whether a block covers a fluid of this height that is next to it ([`side`]).
    sides: Table<u64, bool>,
}

fn pair(state: u32, other: u32, direction: usize) -> u64 {
    u64::from(state) | u64::from(other) << 28 | (direction as u64) << 56
}

fn side(state: u32, direction: usize, height: f32) -> u64 {
    u64::from(state) | (direction as u64) << 28 | u64::from(height.to_bits()) << 32
}

#[derive(Debug, thiserror::Error, PartialEq, Eq)]
pub enum LessonError {
    #[error("a lesson about the terrain ends too early")]
    Short,
    #[error("a lesson about the terrain has a part of kind {0}, which doesn't exist")]
    Unknown(u32),
    #[error("a lesson about the terrain mentions something with the number {0}, which nobody has told about")]
    Missing(u32),
}

struct Lesson<'a> {
    data: &'a [u32],
}

impl<'a> Lesson<'a> {
    fn take(&mut self, count: usize) -> Result<&'a [u32], LessonError> {
        let (taken, rest) = self.data.split_at_checked(count).ok_or(LessonError::Short)?;
        self.data = rest;
        Ok(taken)
    }

    fn array<const N: usize>(&mut self) -> Result<[u32; N], LessonError> {
        Ok(self.take(N)?.try_into().expect("take() returns as many as it is asked for"))
    }

    fn one(&mut self) -> Result<u32, LessonError> {
        Ok(self.array::<1>()?[0])
    }

    fn sprite(&mut self) -> Result<Sprite, LessonError> {
        let [left, right, top, bottom] = self.array()?.map(f32::from_bits);
        Ok(Sprite { u: [left, right], v: [top, bottom] })
    }
}

/// The parts of a lesson. The other side is `Lessons.java`.
mod about {
    pub const FACES: u32 = 1;
    pub const PART: u32 = 2;
    pub const MODEL: u32 = 3;
    pub const STATE: u32 = 4;
    pub const FLUID: u32 = 5;
    pub const PAIR: u32 = 6;
    pub const SIDE: u32 = 7;
    pub const ANGLES: u32 = 8;
}

impl Facts {
    pub fn state(&self, number: u32) -> State {
        self.states.get(number as usize).copied().unwrap_or_default()
    }

    /// What Java has said about a face of `state` towards `other`. `None` if it hasn't been asked yet.
    pub fn pair(&self, state: u32, other: u32, direction: usize) -> Option<bool> {
        self.pairs.get(&pair(state, other, direction)).copied()
    }

    /// The same about a fluid of some height, whose side in this direction may be covered by `state`.
    pub fn side(&self, state: u32, direction: usize, height: f32) -> Option<bool> {
        self.sides.get(&side(state, direction, height)).copied()
    }

    /// Reads what Java tells. If something is wrong with it, what came before is kept.
    pub fn learn(&mut self, lesson: &[u32]) -> Result<(), LessonError> {
        let mut lesson = Lesson { data: lesson };
        while !lesson.data.is_empty() {
            match lesson.one()? {
                about::FACES => {
                    for _ in 0..lesson.one()? {
                        self.learn_face(&mut lesson)?;
                    }
                }
                about::PART => self.learn_part(&mut lesson)?,
                about::MODEL => {
                    let count = lesson.one()?;
                    self.models.extend(lesson.take(count as usize)?);
                }
                about::STATE => self.learn_state(&mut lesson)?,
                about::FLUID => self.learn_fluid(&mut lesson)?,
                about::PAIR => {
                    let [state, other, direction, answer] = lesson.array()?;
                    self.pairs.insert(pair(state, other, direction as usize), answer != 0);
                }
                about::SIDE => {
                    let [state, direction, height, answer] = lesson.array()?;
                    self.sides.insert(side(state, direction as usize, f32::from_bits(height)), answer != 0);
                }
                about::ANGLES => {
                    let [nearest] = lesson.array()?;
                    let sine = lesson.take(Angles::SINES)?.iter().map(|bits| f32::from_bits(*bits)).collect();
                    let mut doubles = || -> Result<Box<[f64]>, LessonError> {
                        let (halves, _) = lesson.take(Angles::ARCS * 2)?.as_chunks();
                        let whole = |[low, high]: &[u32; 2]| f64::from_bits(u64::from(*low) | u64::from(*high) << 32);
                        Ok(halves.iter().map(whole).collect())
                    };
                    let (arc_sine, cosine) = (doubles()?, doubles()?);
                    Angles { nearest: nearest != 0, sine, arc_sine, cosine }.keep();
                }
                other => return Err(LessonError::Unknown(other)),
            }
        }
        Ok(())
    }

    fn learn_face(&mut self, lesson: &mut Lesson) -> Result<(), LessonError> {
        let mut corners: Corners = lesson.array()?;
        let [direction, layer, tint, shading, emission] = lesson.array()?;
        let direction = (direction as usize).min(direction::COUNT - 1);
        let layer = (layer as usize).min(layer::COUNT - 1) as u8;
        let (each, _) = corners.as_chunks_mut::<8>();
        let places = [0, 1, 2, 3].map(|corner| [0, 1, 2].map(|axis| f32::from_bits(each[corner][axis])));
        each.iter_mut().for_each(|corner| corner[COLOUR] = u32::MAX);
        let same = *self.first.entry((corners, layer)).or_insert(self.faces.len() as u32);
        self.fabric.push(Look::of(&places, direction, shading, same, &mut self.fabric_weights));

        let shape = crate::shade::Shape::of(places);
        let partial = shape.is_partial(direction);
        self.faces.push(Face {
            direction: direction as u8,
            layer,
            tint: tint as i32 as i8,
            // Usually its own.
            shading: if (shading as usize) < direction::COUNT { shading as u8 } else { direction as u8 },
            emission: emission as u8,
            partial,
            flat: shape.is_flat(direction),
            outside: shape.is_outside(direction),
            weights: self.weights.len() as u32,
        });
        self.corners.push(corners);
        if partial {
            self.weights.push(shape.weights(direction));
        }
        Ok(())
    }

    fn learn_part(&mut self, lesson: &mut Lesson) -> Result<(), LessonError> {
        let mut part = Part { smooth: lesson.one()? != 0, ..Part::default() };
        for list in &mut part.lists {
            let count = lesson.one()?;
            let faces = lesson.take(count as usize)?;
            if let Some(missing) = faces.iter().find(|face| **face as usize >= self.faces.len()) {
                return Err(LessonError::Missing(*missing));
            }
            *list = Range { first: self.lists.len() as u32, count };
            self.lists.extend(faces);
        }
        self.parts.push(part);
        Ok(())
    }

    fn learn_state(&mut self, lesson: &mut Lesson) -> Result<(), LessonError> {
        let [number, flags, emission, shade, covers_low, covers_high, offset, fluid] = lesson.array()?;
        let [horizontal, vertical, seed, tints, model] = lesson.array()?;
        let covers = [covers_low.to_le_bytes(), covers_high.to_le_bytes()].concat();
        let seed = seed.to_le_bytes();
        if self.states.len() <= number as usize {
            self.states.resize(number as usize + 1, State::default());
        }
        self.states[number as usize] = State {
            flags: flags | flag::KNOWN,
            emission,
            shade: f32::from_bits(shade),
            covers: covers[..direction::COUNT].try_into().expect("there are eight of them"),
            offset: offset as u8,
            fluid: fluid as u16,
            reach: [f32::from_bits(horizontal), f32::from_bits(vertical)],
            seed: [seed[0] as i8, seed[1] as i8, seed[2] as i8],
            tints: tints as u8,
            model,
        };
        Ok(())
    }

    fn learn_fluid(&mut self, lesson: &mut Lesson) -> Result<(), LessonError> {
        let [kind, height, falls, layer, tinted, has_overlay] = lesson.array()?;
        let (still, flowing, overlay) = (lesson.sprite()?, lesson.sprite()?, lesson.sprite()?);
        if self.fluids.is_empty() {
            self.fluids.push(Fluid::default());
        }
        self.fluids.push(Fluid {
            kind,
            height: f32::from_bits(height),
            falls: falls != 0,
            layer: layer.min(layer::COUNT as u32 - 1),
            tinted: tinted != 0,
            still,
            flowing,
            overlay: (has_overlay != 0).then_some(overlay),
        });
        Ok(())
    }
}
