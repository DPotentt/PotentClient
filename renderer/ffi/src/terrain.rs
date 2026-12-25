//! The mesher for the world's terrain. The other side is `terrain/Mesher.java`.
//!
//! # Safety
//!
//! In addition to what is said in [`crate`]: a mesher is used by one thread at a time, and what [`Made`] leads to is there until
//! its next section.

use std::cell::RefCell;
use std::sync::{PoisonError, RwLock};

use potent_terrain::area::{Data, Input};
use potent_terrain::corners;
use potent_terrain::facts::{Facts, LessonError};
use potent_terrain::groups::{self, Groups, Sorter};
use potent_terrain::layer;
use potent_terrain::mesher::{Mesher, Outcome, Question, Tint};

use crate::failure::{Failure, Kind, run};
use crate::unknown;

thread_local! {
    static SORTER: RefCell<Sorter> = RefCell::default();
}

/// What is known about blocks. All threads share it.
pub struct Terrain(RwLock<Facts>);

/// A mesher and what Java gets to see of it.
#[derive(Default)]
pub struct Worker {
    mesher: Mesher,
    questions: Vec<[u32; 4]>,
}

/// What came out for a section.
#[repr(C)]
pub struct Made {
    /// 0: done. 1: there are questions. 2: only the game itself can do this.
    outcome: u32,
    questions: u32,
    tints: u32,
    entities: u32,
    question_list: *const [u32; 4],
    tint_list: *const Tint,
    entity_list: *const u32,
    visibility: u64,
    /// For each layer the number of faces, and how many different ones there are.
    layers: [[u32; 2]; layer::COUNT],
}

impl From<LessonError> for Failure {
    fn from(error: LessonError) -> Self {
        Self::new(Kind::Bug, error)
    }
}

unsafe fn known<'a>(terrain: *const Terrain) -> Result<&'a Terrain, Failure> {
    // SAFETY: The caller promises that it's one from `potent_terrain_open`, or it's null.
    unsafe { terrain.as_ref() }.ok_or_else(|| unknown("the terrain is closed"))
}

/// Begins with nothing known about any block. Belongs to the caller until it's given to [`potent_terrain_close`]. `corner_words` is
/// how many numbers of 32 bits a corner of a finished face has ([`potent_terrain::corners`]), or 0 for how it is since Minecraft 26.4.
#[unsafe(no_mangle)]
pub extern "C" fn potent_terrain_open(corner_words: u32) -> *mut Terrain {
    run(std::ptr::null_mut(), || {
        if ![0, corners::WORDS, corners::WORDS_WITH_DIRECTION].contains(&(corner_words as usize)) {
            return Err(Failure::new(Kind::Bug, format!("a corner can't have {corner_words} numbers")));
        }
        let mut facts = Facts::default();
        facts.corner_words = corner_words as usize;
        Ok(Box::into_raw(Box::new(Terrain(RwLock::new(facts)))))
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_terrain_close(terrain: *mut Terrain) {
    run((), || {
        if !terrain.is_null() {
            // SAFETY: As promised by the caller, and nobody uses it any more.
            drop(unsafe { Box::from_raw(terrain) });
        }
        Ok(())
    });
}

/// How many bytes an [`Input`] has, without the data after it. Java checks that.
#[unsafe(no_mangle)]
pub extern "C" fn potent_terrain_input_size() -> u32 {
    Input::SIZE as u32
}

/// Tells about blocks. Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_terrain_learn(terrain: *const Terrain, lesson: *const u32, count: u64) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let (terrain, lesson) = unsafe { (known(terrain)?, std::slice::from_raw_parts(lesson, count as usize)) };
        terrain.0.write().unwrap_or_else(PoisonError::into_inner).learn(lesson)?;
        Ok(1)
    })
}

/// Makes room for making sections. Belongs to the caller until it's given to [`potent_mesher_close`].
#[unsafe(no_mangle)]
pub extern "C" fn potent_mesher_open() -> *mut Worker {
    run(std::ptr::null_mut(), || Ok(Box::into_raw(Box::default())))
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_mesher_close(worker: *mut Worker) {
    run((), || {
        if !worker.is_null() {
            // SAFETY: As promised by the caller, and nobody uses it any more.
            drop(unsafe { Box::from_raw(worker) });
        }
        Ok(())
    });
}

/// Makes a section. After the input come `count` numbers of 64 bits, to which it refers. Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_mesher_make(
    worker: *mut Worker,
    terrain: *const Terrain,
    input: *const Input,
    count: u64,
    made: *mut Made,
) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller. An input consists of whole numbers of 64 bits.
        let (terrain, worker, input, data) = unsafe {
            let worker = worker.as_mut().ok_or_else(|| unknown("the mesher is closed"))?;
            let data = std::slice::from_raw_parts(input.add(1).cast::<u64>(), count as usize);
            (known(terrain)?, worker, &*input, Data::new(data))
        };
        let facts = terrain.0.read().unwrap_or_else(PoisonError::into_inner);
        let mesher = &mut worker.mesher;
        let outcome = match mesher.mesh(&facts, input, data) {
            Outcome::Done => 0,
            Outcome::Asks => 1,
            Outcome::OnlyJava => 2,
        };
        let has_shapes = facts.corner_words == 0;
        drop(facts);
        worker.questions.clear();
        worker.questions.extend(mesher.questions.iter().map(|question| match *question {
            Question::Pair { state, other, direction } => [0, state, other, direction],
            Question::Side { state, direction, height } => [1, state, height, direction],
        }));
        let layers = std::array::from_fn(|layer| {
            let (faces, shapes) = mesher.count(layer);
            [faces as u32, if has_shapes { shapes as u32 } else { 0 }]
        });
        // SAFETY: As promised by the caller.
        unsafe {
            made.write(Made {
                outcome,
                questions: worker.questions.len() as u32,
                tints: mesher.tints.len() as u32,
                entities: mesher.entities.len() as u32,
                question_list: worker.questions.as_ptr(),
                tint_list: mesher.tints.as_ptr(),
                entity_list: mesher.entities.as_ptr(),
                visibility: mesher.visibility,
                layers,
            });
        }
        Ok(1)
    })
}

/// Writes the section that was made last. `colours` has as many numbers as there were tints. `targets` has an address for each
/// layer with room for its faces (32 bytes each) and its different ones (128 bytes each), or before Minecraft 26.4 for all corners
/// of its faces. Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_mesher_write(
    worker: *const Worker,
    terrain: *const Terrain,
    colours: *const u32,
    targets: *const [*mut u32; layer::COUNT],
) -> u32 {
    run(0, || {
        // SAFETY: As promised by the caller.
        let (terrain, worker) =
            unsafe { (known(terrain)?, worker.as_ref().ok_or_else(|| unknown("the mesher is closed"))?) };
        let mesher = &worker.mesher;
        // SAFETY: As promised by the caller.
        let (colours, targets) = unsafe { (std::slice::from_raw_parts(colours, mesher.tints.len()), targets.read()) };
        let facts = terrain.0.read().unwrap_or_else(PoisonError::into_inner);
        for (layer, target) in targets.into_iter().enumerate() {
            let (faces, shapes) = mesher.count(layer);
            let words = if facts.corner_words == 0 { faces * 8 + shapes * 32 } else { faces * 4 * facts.corner_words };
            if faces > 0 {
                // SAFETY: As promised by the caller. The memory may be new, but every pattern of bits is a number.
                let target = unsafe { std::slice::from_raw_parts_mut(target, words) };
                if facts.corner_words == 0 {
                    mesher.write(&facts, layer, colours, target);
                } else {
                    mesher.write_corners(&facts, layer, colours, target);
                }
            }
        }
        Ok(1)
    })
}

/// How much room a finished layer takes in its section. `mesh` is the same as for [`potent_terrain_group`]. Returns 1 if that
/// can't be said, and otherwise the six numbers of [`groups::room`], which are always more.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_terrain_room(mesh: *const u32, faces: u32, shapes: u32, corner_words: u32) -> u32 {
    run(0, || {
        if corner_words != 0 {
            let words = corner_words as usize;
            // SAFETY: As promised by the caller.
            let mesh = unsafe { std::slice::from_raw_parts(mesh, faces as usize * 4 * words) };
            return Ok(groups::room_of_corners(mesh, words).max(1));
        }
        let (faces, shapes) = (faces as usize * 8, shapes as usize * 32);
        // SAFETY: As promised by the caller.
        let mesh = unsafe { std::slice::from_raw_parts(mesh, faces + shapes) };
        let (faces, shapes) = mesh.split_at(faces);
        Ok(groups::room(faces.as_chunks().0, shapes.as_chunks().0).max(1))
    })
}

/// Puts the faces of a finished layer into groups, by the direction that they look into. `mesh` leads to its faces and different
/// ones, as [`potent_mesher_write`] and the game itself write them. `corner_words` is the same as for [`potent_terrain_open`].
/// Returns 1.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn potent_terrain_group(
    mesh: *mut u32,
    faces: u32,
    shapes: u32,
    corner_words: u32,
    groups: *mut Groups,
) -> u32 {
    run(0, || {
        if corner_words != 0 {
            let words = corner_words as usize;
            // SAFETY: As promised by the caller.
            let mesh = unsafe { std::slice::from_raw_parts_mut(mesh, faces as usize * 4 * words) };
            let sorted = SORTER.with_borrow_mut(|sorter| sorter.sort_corners(mesh, words));
            // SAFETY: As promised by the caller.
            unsafe { groups.write(sorted) };
            return Ok(1);
        }
        let (faces, shapes) = (faces as usize * 8, shapes as usize * 32);
        // SAFETY: As promised by the caller.
        let mesh = unsafe { std::slice::from_raw_parts_mut(mesh, faces + shapes) };
        let (faces, shapes) = mesh.split_at_mut(faces);
        let sorted = SORTER.with_borrow_mut(|sorter| sorter.sort(faces.as_chunks_mut().0, shapes.as_chunks().0));
        // SAFETY: As promised by the caller.
        unsafe { groups.write(sorted) };
        Ok(1)
    })
}
