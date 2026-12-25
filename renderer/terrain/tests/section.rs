//! Small sections whose result is easy to imagine. Whether everything is as the game does it, `TerrainTest.java` finds out in
//! the game itself.

use potent_terrain::area::{Blocks, Data, Input, Light};
use potent_terrain::direction;
use potent_terrain::facts::{Facts, LessonError, cover, flag, model};
use potent_terrain::layer;
use potent_terrain::mesher::{Mesher, Outcome, Question, Tint};

const AIR: u32 = 0;
const STONE: u32 = 1;
/// Covers a part of each side, like a slab or stairs do.
const STEP: u32 = 2;
/// Its sides have the first of its colours.
const GRASS: u32 = 3;
const SHULKER_BOX: u32 = 4;

/// The corners of the six sides of a block, as the game's models have them.
const SIDES: [[[f32; 3]; 4]; 6] = [
    [[0.0, 0.0, 1.0], [0.0, 0.0, 0.0], [1.0, 0.0, 0.0], [1.0, 0.0, 1.0]],
    [[0.0, 1.0, 0.0], [0.0, 1.0, 1.0], [1.0, 1.0, 1.0], [1.0, 1.0, 0.0]],
    [[1.0, 1.0, 0.0], [1.0, 0.0, 0.0], [0.0, 0.0, 0.0], [0.0, 1.0, 0.0]],
    [[0.0, 1.0, 1.0], [0.0, 0.0, 1.0], [1.0, 0.0, 1.0], [1.0, 1.0, 1.0]],
    [[0.0, 1.0, 0.0], [0.0, 0.0, 0.0], [0.0, 0.0, 1.0], [0.0, 1.0, 1.0]],
    [[1.0, 1.0, 1.0], [1.0, 0.0, 1.0], [1.0, 0.0, 0.0], [1.0, 1.0, 0.0]],
];

fn state(number: u32, flags: u32, covers: u8, tints: u32, model: u32) -> Vec<u32> {
    // Whole blocks make corners darker, as in the game.
    let shade = if flags & flag::FULL != 0 { 0.2_f32 } else { 1.0 };
    let covers = u32::from_le_bytes([covers; 4]);
    vec![4, number, flags, 0, shade.to_bits(), covers, covers, 0, 0, 0, 0, 0, tints, model]
}

/// What Java would tell about the blocks above.
fn facts() -> Facts {
    let mut lesson = Vec::new();
    for tint in [-1, 0] {
        for (side, corners) in SIDES.iter().enumerate() {
            lesson.extend([1, 1]);
            for corner in corners {
                lesson.extend(corner.map(f32::to_bits));
                lesson.extend([0; 5]);
            }
            lesson.extend([side as u32, layer::SOLID as u32, tint as u32, side as u32, 0]);
        }
    }
    for part in 0..2 {
        lesson.extend([2, 1]);
        (0..6).for_each(|side| lesson.extend([1, part * 6 + side]));
        lesson.push(0);
        lesson.extend([3, 2, model::PART, part]);
    }
    let whole = flag::COVERS | flag::HAS_MODEL | flag::NO_OWN_RULE | flag::FULL | flag::ONLY_SIDES;
    lesson.extend(state(AIR, flag::AIR | flag::NO_OWN_RULE | flag::LETS_LIGHT_THROUGH, cover::NOTHING, 0, 0));
    lesson.extend(state(STONE, whole, cover::EVERYTHING, 0, 0));
    lesson.extend(state(STEP, flag::HAS_MODEL | flag::NO_OWN_RULE | flag::ONLY_SIDES, cover::SOMETHING, 0, 0));
    lesson.extend(state(GRASS, whole, cover::EVERYTHING, 1, 2));
    lesson.extend(state(SHULKER_BOX, flag::HAS_ENTITY | flag::ONLY_JAVA, cover::NOTHING, 0, 0));
    let mut facts = Facts::default();
    facts.learn(&lesson).expect("this is a good lesson");
    facts
}

/// Blocks in a world of air, which is lit by the sky.
struct World {
    blocks: Vec<([i32; 3], u32)>,
    filled_with: u32,
    options: u32,
}

impl World {
    fn of(blocks: &[([i32; 3], u32)]) -> Self {
        Self { blocks: blocks.to_vec(), filled_with: AIR, options: 0 }
    }

    fn mesh(&self, mesher: &mut Mesher, facts: &Facts) -> Outcome {
        let mut input = Input {
            origin: [0; 3],
            options: self.options,
            shading: [0.5, 1.0, 0.8, 0.8, 0.6, 0.6],
            blocks: [Blocks::default(); 27],
            light: [[Light::default(), Light { kind: 15, ..Light::default() }]; 27],
            filler: 0,
        };
        let mut data = Vec::new();
        for (number, blocks) in input.blocks.iter_mut().enumerate() {
            let corner = [number % 3, number / 3 % 3, number / 9].map(|part| part as i32 * 16 - 16);
            let mut packed = [u64::from(self.filled_with) * 0x1111_1111_1111_1111; 256];
            for (place, state) in &self.blocks {
                let [x, y, z]: [i32; 3] = std::array::from_fn(|axis| place[axis] - corner[axis]);
                if [x, y, z].iter().all(|part| (0..16).contains(part)) {
                    let shift = x * 4;
                    let long = &mut packed[(y << 4 | z) as usize];
                    *long = *long & !(15 << shift) | u64::from(*state) << shift;
                }
            }
            *blocks = Blocks {
                palette: data.len() as u32 * 2,
                count: 5,
                bits: 4,
                storage: data.len() as u32 + 3,
                skipped: 0,
            };
            data.extend([1 << 32, 3 << 32 | 2, 4]);
            data.extend(packed);
        }
        mesher.mesh(facts, &input, Data::new(&data))
    }
}

/// All faces of the solid layer, as the graphics card gets them, and the different ones after them.
fn written(mesher: &Mesher, facts: &Facts, colours: &[u32]) -> (Vec<[u32; 8]>, Vec<[u32; 32]>) {
    let (faces, shapes) = mesher.count(layer::SOLID);
    let mut target = vec![0; faces * 8 + shapes * 32];
    mesher.write(facts, layer::SOLID, colours, &mut target);
    let (records, corners) = target.split_at(faces * 8);
    (records.as_chunks().0.to_vec(), corners.as_chunks().0.to_vec())
}

#[test]
fn a_block_in_the_air_has_six_faces() {
    let (facts, mut mesher) = (facts(), Mesher::default());
    let world = World::of(&[([3, 0, 15], STONE)]);
    // Twice, because everything has to be fresh the second time.
    for _ in 0..2 {
        assert_eq!(world.mesh(&mut mesher, &facts), Outcome::Done);
        assert_eq!(mesher.count(layer::SOLID), (6, 6));
        assert_eq!((mesher.count(layer::CUTOUT), mesher.count(layer::TRANSLUCENT)), ((0, 0), (0, 0)));
        let (records, shapes) = written(&mesher, &facts, &[]);
        let place = (3 * 15 + 7) | 7 << 8 | (15 * 15 + 7) << 16;
        let sides = [0.5_f32, 1.0, 0.8, 0.8, 0.6, 0.6];
        for (side, record) in records.iter().enumerate() {
            let brightness = (sides[side] * 255.0) as u32;
            // White, and all four corners equally bright and lit by the sky.
            assert_eq!(record[..2], [place, u32::MAX], "side {side}");
            assert_eq!(record[2], brightness * 0x0101_0101, "side {side}");
            assert_eq!(record[3..6], [0xf000_f000, 0xf000_f000, side as u32], "side {side}");
            assert_eq!(shapes[side][0..3], SIDES[side][0].map(f32::to_bits), "side {side}");
        }
        assert_eq!(mesher.visibility.count_ones(), 36);
    }
}

#[test]
fn a_wall_darkens_the_corners_next_to_it() {
    let (facts, mut mesher) = (facts(), Mesher::default());
    let mut world = World::of(&[([5, 5, 5], STONE), ([6, 6, 5], STONE)]);
    // The game and Fabric API agree about simple walls.
    for options in [Input::SOFT_SHADOWS, Input::SOFT_SHADOWS | Input::FABRIC] {
        world.options = options;
        assert_eq!(world.mesh(&mut mesher, &facts), Outcome::Done);
        let (records, shapes) = written(&mesher, &facts, &[]);
        assert_eq!((records.len(), shapes.len()), (12, 6));
        let top = records[direction::UP];
        let dark = ((1.0_f32 + 0.2 + 1.0 + 1.0) * 0.25 * 255.0) as u32;
        // The two corners in the west are bright, the two in the east aren't.
        assert_eq!(top[2], u32::from_le_bytes([255, 255, dark as u8, dark as u8]), "options {options}");
        assert_eq!(top[3..5], [0xf000_f000; 2], "options {options}");
    }
}

#[test]
fn neighbours_hide_each_other() {
    let (facts, mut mesher) = (facts(), Mesher::default());
    assert_eq!(World::of(&[([3, 5, 7], STONE), ([4, 5, 7], STONE)]).mesh(&mut mesher, &facts), Outcome::Done);
    assert_eq!(mesher.count(layer::SOLID), (10, 6));
    // One of them is in the next section.
    assert_eq!(World::of(&[([15, 5, 7], STONE), ([16, 5, 7], STONE)]).mesh(&mut mesher, &facts), Outcome::Done);
    assert_eq!(mesher.count(layer::SOLID), (5, 5));
    let stone = World { filled_with: STONE, ..World::of(&[]) };
    assert_eq!(stone.mesh(&mut mesher, &facts), Outcome::Done);
    assert_eq!(mesher.count(layer::SOLID), (0, 0));
    assert_eq!(mesher.visibility, 0);
}

#[test]
fn what_only_java_knows_is_asked_once() {
    let (mut facts, mut mesher) = (facts(), Mesher::default());
    let world = World::of(&[([3, 5, 7], STEP), ([4, 5, 7], STEP)]);
    assert_eq!(world.mesh(&mut mesher, &facts), Outcome::Asks);
    let question = |direction| Question::Pair { state: STEP, other: STEP, direction };
    assert_eq!(mesher.questions, [question(direction::EAST as u32), question(direction::WEST as u32)]);
    facts.learn(&[6, STEP, STEP, 5, 0, 6, STEP, STEP, 4, 1]).expect("these are good answers");
    assert_eq!(world.mesh(&mut mesher, &facts), Outcome::Done);
    assert_eq!(mesher.count(layer::SOLID), (11, 6));
}

#[test]
fn colours_of_the_place_are_filled_in_later() {
    let (facts, mut mesher) = (facts(), Mesher::default());
    let world = World::of(&[([1, 2, 3], GRASS), ([9, 9, 9], STONE), ([5, 5, 5], GRASS)]);
    assert_eq!(world.mesh(&mut mesher, &facts), Outcome::Done);
    // In the order in which the game goes through the section: x first, then y, then z.
    assert_eq!(mesher.tints, [0x321, 0x555].map(|place| Tint { place, state: GRASS, index: 0 }));
    let (records, _) = written(&mesher, &facts, &[0xff11_2233, 0xff44_5566]);
    let colours: Vec<u32> = records.iter().map(|record| record[1] >> 8).collect();
    assert_eq!(colours, [[0x33_2211; 6], [0x66_5544; 6], [0xff_ffff; 6]].concat());
}

#[test]
fn a_block_for_java_matters_only_if_it_is_near() {
    let (facts, mut mesher) = (facts(), Mesher::default());
    let mut outcome = |place| World::of(&[([3, 5, 7], STONE), (place, SHULKER_BOX)]).mesh(&mut mesher, &facts);
    assert_eq!(outcome([8, 8, 8]), Outcome::OnlyJava);
    assert_eq!(outcome([8, 16, 8]), Outcome::OnlyJava);
    assert_eq!(outcome([8, 17, 8]), Outcome::Done);
    assert_eq!(outcome([8, 8, -2]), Outcome::Done);
}

#[test]
fn a_damaged_lesson_is_noticed() {
    let mut facts = facts();
    assert_eq!(facts.learn(&[4, 1, 2]), Err(LessonError::Short));
    assert_eq!(facts.learn(&[1_090_519_040]), Err(LessonError::Unknown(1_090_519_040)));
    // A part with a face that nobody has told about.
    assert_eq!(facts.learn(&[2, 0, 1, 99, 0, 0, 0, 0, 0, 0]), Err(LessonError::Missing(99)));
}
