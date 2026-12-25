//! Through which sides of a section one can look to which others. The game uses that to leave out what is behind hills
//! and under the ground.

use crate::direction::{COUNT, DOWN, EAST, NORTH, SOUTH, UP, WEST};

/// For every place in a section whether nobody can look through it. One number for each row from west to east, sorted by
/// height and then from north to south.
pub type Solid = [u16; 256];

/// With fewer solid blocks than this, the game doesn't look any closer.
const FEW: u32 = 256;

/// One bit for each pair of sides, `one + 6 * other`.
pub fn between_sides(solid: &Solid) -> u64 {
    const ALL: u64 = (1 << (COUNT * COUNT)) - 1;
    let count: u32 = solid.iter().map(|row| row.count_ones()).sum();
    if count < FEW {
        return ALL;
    }
    if count == 4096 {
        return 0;
    }
    let mut open = solid.map(|row| !row);
    let mut result = 0;
    let mut waiting = Vec::with_capacity(256);
    for y in 0..16 {
        for z in 0..16 {
            let row = y << 4 | z;
            // Only what reaches a side matters, so it's enough to begin there.
            let edge = if y == 0 || y == 15 || z == 0 || z == 15 { 0xffff } else { 0x8001 };
            while open[row] & edge != 0 {
                let start = 1_u16 << (open[row] & edge).trailing_zeros();
                result |= pairs(flood(&mut open, row, start, &mut waiting));
            }
        }
    }
    result
}

/// Spreads from one place as far as it can, and closes what it has reached. Returns the sides that it has touched.
fn flood(open: &mut Solid, row: usize, start: u16, waiting: &mut Vec<(usize, u16)>) -> u32 {
    let mut sides = 0;
    waiting.push((row, start));
    while let Some((row, wanted)) = waiting.pop() {
        let mut reached = wanted & open[row];
        if reached == 0 {
            continue;
        }
        // Along the row, until nothing new comes.
        loop {
            let wider = (reached | reached << 1 | reached >> 1) & open[row];
            if wider == reached {
                break;
            }
            reached = wider;
        }
        open[row] &= !reached;
        let (y, z) = (row >> 4, row & 15);
        sides |= u32::from(reached & 1 != 0) << WEST | u32::from(reached & 0x8000 != 0) << EAST;
        let mut go = |outside: bool, side: usize, next: usize| {
            if outside {
                sides |= 1 << side;
            } else if open[next] & reached != 0 {
                waiting.push((next, reached));
            }
        };
        go(y == 0, DOWN, row.wrapping_sub(16));
        go(y == 15, UP, row + 16);
        go(z == 0, NORTH, row.wrapping_sub(1));
        go(z == 15, SOUTH, row + 1);
    }
    sides
}

fn pairs(sides: u32) -> u64 {
    (0..COUNT).filter(|side| sides >> side & 1 != 0).fold(0, |all, side| all | u64::from(sides) << (side * COUNT))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::direction::STEPS;
    use crate::game::Random;

    /// The same question answered without any tricks, block by block.
    fn simple(solid: &Solid) -> u64 {
        let is_open = |[x, y, z]: [i32; 3]| solid[(y << 4 | z) as usize] >> x & 1 == 0;
        let mut done = vec![false; 4096];
        let mut result = 0;
        for start in 0..4096 {
            let first = [start & 15, start >> 8, start >> 4 & 15];
            if done[start as usize] || !is_open(first) {
                continue;
            }
            done[start as usize] = true;
            let (mut sides, mut waiting) = (Vec::new(), vec![first]);
            while let Some(place) = waiting.pop() {
                for (side, step) in STEPS.iter().enumerate() {
                    let next: [i32; 3] = std::array::from_fn(|axis| place[axis] + step[axis]);
                    if next.iter().any(|part| !(0..16).contains(part)) {
                        sides.push(side);
                        continue;
                    }
                    let number = (next[1] << 8 | next[2] << 4 | next[0]) as usize;
                    if is_open(next) && !done[number] {
                        done[number] = true;
                        waiting.push(next);
                    }
                }
            }
            for one in &sides {
                for other in &sides {
                    result |= 1 << (one + 6 * other);
                }
            }
        }
        result
    }

    #[test]
    fn caves_connect_the_same_sides_as_when_searched_block_by_block() {
        let mut random = Random::new(4);
        let mut results = std::collections::HashSet::new();
        for turn in 0..600 {
            // From rather empty to nearly full. Around two thirds, few connections are left.
            let share = 10 + turn % 85;
            let solid: Solid =
                std::array::from_fn(|_| (0..16).fold(0, |row, x| row | u16::from(random.below(100) < share) << x));
            let count: u32 = solid.iter().map(|row| row.count_ones()).sum();
            let found = between_sides(&solid);
            if count >= FEW {
                assert_eq!(found, simple(&solid), "turn {turn}");
                results.insert(found);
            }
        }
        assert!(results.len() > 50, "the test should see many different results, not {}", results.len());
    }

    #[test]
    fn a_nearly_empty_section_is_open_and_a_full_one_is_closed() {
        assert_eq!(between_sides(&[0; 256]).count_ones(), 36);
        assert_eq!(between_sides(&[u16::MAX; 256]), 0);
    }
}
