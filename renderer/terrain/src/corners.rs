//! How a face is kept in memory for the graphics card until Minecraft 26.3: four corners, one after the other, and each of them has
//! everything that is needed to draw it. Since 26.4 it's shorter, and faces that look the same share what they have in common
//! ([`crate::mesher::Record`]).

use crate::facts::Corners;
use crate::game::to_abgr;
use crate::shade::Shading;

/// What a corner consists of: its place, its colour, where its picture is, and its light.
pub const WORDS: usize = 7;
/// Until 1.21.11, a corner also says where its face looks. No shader for the world wants to know that.
pub const WORDS_WITH_DIRECTION: usize = 8;

pub type Place = [f32; 3];

/// What [`crate::mesher::Record`] doesn't have, because it's rounded there.
#[derive(Clone, Copy, Debug)]
pub struct Exact {
    pub place: Place,
    pub brightness: Brightness,
    /// Where it looks.
    pub way: [i8; 3],
}

/// Where a face looks that belongs to a side of its block.
pub fn straight(direction: usize) -> [i8; 3] {
    crate::direction::STEPS[direction].map(|step| (step * 127) as i8)
}

/// How the brightness of a corner and its colour are put together.
#[derive(Clone, Copy, Debug)]
pub enum Brightness {
    /// In whole numbers, which are already there.
    Rounded,
    /// The whole face of a fluid has this one.
    Fluid(f32),
    /// For each corner. Minecraft 1.21.11 only rounds at the end.
    Exact([f32; 4]),
    /// For each corner, too, as Fabric API does it there: like a fluid.
    Scaled([f32; 4]),
}

/// The game multiplies colours in whole numbers.
fn multiply(brightness: u32, colour: u32) -> u32 {
    let part = |shift: u32| (brightness * (colour >> shift & 0xff) / 255) << shift;
    colour & 0xff00_0000 | part(16) | part(8) | part(0)
}

/// For fluids, it does the same in another way.
fn scale(colour: u32, brightness: f32) -> u32 {
    let part =
        |shift: u32| (((colour >> shift & 0xff) as f32 * brightness) as i32).clamp(0, 255).cast_unsigned() << shift;
    colour & 0xff00_0000 | part(16) | part(8) | part(0)
}

/// Minecraft 1.21.11 doesn't care how solid a colour is.
fn mix(colour: u32, brightness: f32) -> u32 {
    let part =
        |shift: u32| ((brightness * ((colour >> shift & 0xff) as f32 / 255.0) * 255.0) as i32).cast_unsigned() << shift;
    0xff00_0000 | part(16) | part(8) | part(0)
}

/// Writes a face. `colour` is its own one, as the game keeps it. `target` has room for four corners.
pub fn write(target: &mut [u32], corners: &Corners, exact: &Exact, shading: Shading, colour: u32) {
    let words = target.len() / 4;
    for (number, (target, corner)) in target.chunks_exact_mut(words).zip(corners.as_chunks::<8>().0).enumerate() {
        for axis in 0..3 {
            target[axis] = (f32::from_bits(corner[axis]) + exact.place[axis]).to_bits();
        }
        let colour = match exact.brightness {
            Brightness::Rounded => multiply(shading.brightness >> (8 * number) & 0xff, colour),
            Brightness::Fluid(brightness) => scale(colour, brightness),
            Brightness::Exact(brightness) => mix(colour, brightness[number]),
            Brightness::Scaled(brightness) => scale(0xff00_0000 | colour, brightness[number]),
        };
        target[3] = to_abgr(colour);
        target[4..6].copy_from_slice(&corner[3..5]);
        let light = (shading.light >> (16 * number)) as u32;
        target[6] = light & 0xff | (light & 0xff00) << 8;
        if words == WORDS_WITH_DIRECTION {
            let way = exact.way.map(i8::cast_unsigned);
            target[7] = u32::from_le_bytes([way[0], way[1], way[2], 0]);
        }
    }
}

/// Where the corners of a finished face are.
pub fn places(face: &[u32]) -> [Place; 4] {
    let words = face.len() / 4;
    std::array::from_fn(|corner| std::array::from_fn(|axis| f32::from_bits(face[corner * words + axis])))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mixes_colours_as_the_game_does() {
        assert_eq!(multiply(255, 0xff12_3456), 0xff12_3456);
        assert_eq!(multiply(153, u32::MAX), 0xff99_9999);
        // 0x5b * 204 / 255 is 72.8.
        assert_eq!(multiply(204, 0x805b_00ff), 0x8048_00cc);
        // 63 * 0.8 is 50.4, and 255 * 0.6 as 32 bits is a little more than 153.
        assert_eq!(scale(0xff3f_ff00, 0.8), 0xff32_cc00);
        assert_eq!(scale(u32::MAX, 0.6), 0xff99_9999);
        assert_eq!(mix(0x003f_ff00, 0.8), 0xff32_cc00);
        // Rounding the brightness first would give 0x7e.
        assert_eq!(mix(u32::MAX, 0.75 * 0.75 * 0.9), 0xff81_8181);
    }

    #[test]
    fn writes_all_corners() {
        let mut corners = [0; 32];
        for number in 0..4 {
            let numbers = [number as f32 * 0.25, 1.0, 0.5, 0.125, 0.75];
            corners[number * 8..][..5].copy_from_slice(&numbers.map(f32::to_bits));
        }
        let way = straight(crate::direction::NORTH);
        let exact = Exact { place: [3.0, 0.5, 15.0], brightness: Brightness::Rounded, way };
        let shading = Shading { brightness: 0xff80_4000, light: 0xf0f0_00f0_f000_1020, ..Shading::default() };
        let mut face = [0; 4 * WORDS_WITH_DIRECTION];
        write(&mut face, &corners, &exact, shading, 0xff00_80ff);
        assert_eq!(places(&face), [3.0, 3.25, 3.5, 3.75].map(|x| [x, 1.5, 15.5]));
        let corner = |number: usize| &face[number * WORDS_WITH_DIRECTION + 3..][..5];
        let picture = [0.125, 0.75].map(f32::to_bits);
        assert_eq!(corner(0), [0xff00_0000, picture[0], picture[1], 0x0010_0020, 0x0081_0000]);
        assert_eq!(corner(1), [0xff40_2000, picture[0], picture[1], 0x00f0_0000, 0x0081_0000]);
        assert_eq!(corner(3), [0xffff_8000, picture[0], picture[1], 0x00f0_00f0, 0x0081_0000]);

        let mut short = [0; 4 * WORDS];
        write(&mut short, &corners, &exact, shading, 0xff00_80ff);
        assert_eq!(short[WORDS..][..WORDS], face[WORDS_WITH_DIRECTION..][..WORDS]);
    }
}
