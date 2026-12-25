//! Turns sections of Minecraft's world (16×16×16 blocks) into what the graphics card draws.
//!
//! The game does this in Java, on several threads, for every section that comes into view or changes. This crate does the
//! same work, and its result is the same to the last byte, so everything around it stays the game's: its threads call
//! [`mesher::Mesher::mesh`] where they would have called their own code, and hand the result on as usual.
//!
//! What blocks look like, the crate learns from Java ([`facts::Facts::learn`]), one state of a block at a time, when it is seen for
//! the first time. What it can't know by itself, it asks ([`mesher::Question`]). Java answers once, and the answer is kept.
//!
//! Nothing in here knows anything about graphics cards, so it works with every renderer.

pub mod area;
pub mod corners;
pub mod fabric;
pub mod facts;
pub mod fluid;
pub mod game;
pub mod groups;
pub mod mesher;
pub mod shade;
pub mod visibility;

/// The six directions, in the game's order. The opposite one is always `direction ^ 1`.
pub mod direction {
    pub const DOWN: usize = 0;
    pub const UP: usize = 1;
    pub const NORTH: usize = 2;
    pub const SOUTH: usize = 3;
    pub const WEST: usize = 4;
    pub const EAST: usize = 5;
    pub const COUNT: usize = 6;

    /// Where each of them leads: x, y and z.
    pub const STEPS: [[i32; 3]; COUNT] = [[0, -1, 0], [0, 1, 0], [0, 0, -1], [0, 0, 1], [-1, 0, 0], [1, 0, 0]];
}

/// The kinds of terrain that the game draws one after another.
pub mod layer {
    pub const SOLID: usize = 0;
    pub const CUTOUT: usize = 1;
    pub const TRANSLUCENT: usize = 2;
    /// Only before Minecraft 26.1.
    pub const TRIPWIRE: usize = 3;
    pub const COUNT: usize = 4;
}
