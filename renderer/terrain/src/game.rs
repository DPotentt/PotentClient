//! The game's own way of doing mathematics. Its results have to be met exactly, so nothing here is "nearly the same".

use std::sync::OnceLock;

/// Java's `Random`, as the game uses it to choose between the models of a block.
pub struct Random {
    seed: u64,
}

impl Random {
    const MASK: u64 = (1 << 48) - 1;
    const MULTIPLIER: u64 = 25_214_903_917;

    pub fn new(seed: i64) -> Self {
        Self { seed: (seed as u64 ^ Self::MULTIPLIER) & Self::MASK }
    }

    fn next(&mut self, bits: u32) -> i32 {
        self.seed = self.seed.wrapping_mul(Self::MULTIPLIER).wrapping_add(11) & Self::MASK;
        (self.seed >> (48 - bits)) as i32
    }

    /// From 0 up to, but not including, `bound`.
    pub fn below(&mut self, bound: i32) -> i32 {
        if bound & (bound - 1) == 0 {
            return ((i64::from(bound) * i64::from(self.next(31))) >> 31) as i32;
        }
        loop {
            let sample = self.next(31);
            let result = sample % bound;
            if sample.wrapping_sub(result).wrapping_add(bound - 1) >= 0 {
                return result;
            }
        }
    }

    pub fn long(&mut self) -> i64 {
        let upper = i64::from(self.next(32)) << 32;
        upper.wrapping_add(i64::from(self.next(32)))
    }
}

/// The number that decides what a block in this place looks like, if it has several looks.
pub fn seed(x: i32, y: i32, z: i32) -> i64 {
    let seed = i64::from(x.wrapping_mul(3_129_871)) ^ i64::from(z).wrapping_mul(116_129_781) ^ i64::from(y);
    seed.wrapping_mul(seed).wrapping_mul(42_317_861).wrapping_add(seed.wrapping_mul(11)) >> 16
}

/// How far plants stand away from the middle of their block, so that they don't look planted by a machine.
pub fn offset(x: i32, z: i32, down_too: bool, horizontal: f32, vertical: f32) -> [f64; 3] {
    let seed = seed(x, 0, z);
    let part = |shift: u32| f64::from(((seed >> shift) & 15) as f32 / 15.0);
    let horizontal = f64::from(horizontal);
    let sideways = |shift| ((part(shift) - 0.5) * 0.5).clamp(-horizontal, horizontal);
    let y = if down_too { (part(4) - 1.0) * f64::from(vertical) } else { 0.0 };
    [sideways(0), y, sideways(8)]
}

/// `Math.round`: the nearest whole number, and the higher one if there are two.
pub fn round(value: f32) -> i32 {
    (f64::from(value) + 0.5).floor() as i32
}

/// Places inside of a section are kept in steps of a fifteenth of a block, in one byte.
pub fn pack_place(value: f32) -> u32 {
    (round(value * 15.0).wrapping_add(7) & 0xff) as u32
}

pub fn unpack_place(value: u32) -> f32 {
    ((value & 0xff) as i32 - 7) as f32 / 15.0
}

/// Colours are ARGB in the game, and ABGR for the graphics card.
pub fn to_abgr(argb: u32) -> u32 {
    argb & 0xff00_ff00 | (argb & 0xff_0000) >> 16 | (argb & 0xff) << 16
}

/// The game's tables for angles. Java gives them to us, because its own functions made them.
pub struct Angles {
    /// Whether the nearest number of the table counts (from Minecraft 26.4 on), and not the one below.
    pub nearest: bool,
    pub sine: Box<[f32]>,
    pub arc_sine: Box<[f64]>,
    pub cosine: Box<[f64]>,
}

static ANGLES: OnceLock<Angles> = OnceLock::new();

impl Angles {
    pub const SINES: usize = 65_536;
    pub const ARCS: usize = 257;
    /// Adding this to a number below 1 leaves the number of its 256th part in the lowest bits.
    const BIAS: f64 = f64::from_bits(4_805_340_802_404_319_232);
    const TURN: f64 = 10_430.378_350_470_453;

    /// They never change, so only the first ones are kept.
    pub fn keep(self) {
        ANGLES.get_or_init(|| self);
    }

    /// `None` as long as Java hasn't told them.
    pub fn get() -> Option<&'static Self> {
        ANGLES.get()
    }

    fn at(&self, position: f64) -> f32 {
        self.sine[(position as i64 & 0xffff) as usize]
    }

    pub fn sin(&self, angle: f32) -> f32 {
        let angle = f64::from(angle);
        if !self.nearest {
            return self.at(angle * Self::TURN);
        }
        if angle >= 0.0 { self.at(angle * Self::TURN + 0.5) } else { -self.at(-angle * Self::TURN + 0.5) }
    }

    pub fn cos(&self, angle: f32) -> f32 {
        let angle = f64::from(angle);
        if !self.nearest {
            return self.at(angle * Self::TURN + 16_384.0);
        }
        self.at(angle.abs() * Self::TURN + 16_384.0 + 0.5)
    }

    pub fn atan2(&self, y: f64, x: f64) -> f64 {
        let square = x * x + y * y;
        if square.is_nan() {
            return f64::NAN;
        }
        let (below, left) = (y < 0.0, x < 0.0);
        let (mut x, mut y) = (if left { -x } else { x }, if below { -y } else { y });
        let steep = y > x;
        if steep {
            std::mem::swap(&mut x, &mut y);
        }
        let inverse = inverse_root(square);
        x *= inverse;
        y *= inverse;
        let biased = Self::BIAS + y;
        let index = biased.to_bits() as u32 as usize;
        let (arc_sine, cosine) = (self.arc_sine[index], self.cosine[index]);
        let sine = biased - Self::BIAS;
        let rest = y * cosine - x * sine;
        let mut angle = arc_sine + (6.0 + rest * rest) * rest * 0.166_666_666_666_666_66;
        if steep {
            angle = std::f64::consts::FRAC_PI_2 - angle;
        }
        if left {
            angle = std::f64::consts::PI - angle;
        }
        if below { -angle } else { angle }
    }
}

fn inverse_root(value: f64) -> f64 {
    let guess = f64::from_bits((6_910_469_410_427_058_090_i64 - (value.to_bits() as i64 >> 1)) as u64);
    guess * (1.5 - 0.5 * value * guess * guess)
}

/// Two amounts of light in one number, as the game keeps them: from blocks and from the sky, each from 0 to 15, but with
/// room for sixteenths.
pub mod light {
    use crate::area::Edition;

    pub const FULL: u32 = 15_728_880;
    const SKY: u32 = 0xff_0000;

    pub fn pack(block: u32, sky: u32) -> u32 {
        block << 4 | sky << 20
    }

    pub fn block(light: u32) -> u32 {
        light >> 4 & 15
    }

    pub fn sky(light: u32) -> u32 {
        light >> 20 & 15
    }

    /// The light in a place where something shines by itself.
    pub fn with_block(light: u32, block: u32) -> u32 {
        light & SKY | block << 4
    }

    pub fn brighter(one: u32, other: u32) -> u32 {
        pack(block(one).max(block(other)), sky(one).max(sky(other)))
    }

    /// For faces that are drawn brighter than their surroundings.
    pub fn with_emission(light: u32, emission: u32) -> u32 {
        if emission == 0 { light } else { pack(block(light).max(emission), sky(light).max(emission)) }
    }

    /// Between three neighbours and the middle. A neighbour without light is inside of something, and doesn't count.
    pub fn blend(edition: Edition, one: u32, two: u32, three: u32, center: u32) -> u32 {
        let lit = edition == Edition::V1_21 || sky(center) > 2 || block(center) > 2;
        let fill = |light: u32| {
            if !lit {
                return light;
            }
            match edition {
                Edition::Latest | Edition::V1_21 if light == 0 => center,
                Edition::V1_21 => light,
                Edition::Latest => light | if sky(light) == 0 { center & SKY } else { 0 },
                Edition::V26_1 => {
                    let light = light | if sky(light) == 0 { center & SKY } else { 0 };
                    light | if block(light) == 0 { center & 0xff } else { 0 }
                }
            }
        };
        fill(one).wrapping_add(fill(two)).wrapping_add(fill(three)).wrapping_add(center) >> 2 & 0xff_00ff
    }

    pub fn weigh(lights: [u32; 4], weights: [f32; 4]) -> u32 {
        let part = |shift: u32| {
            let of = |index: usize| (lights[index] >> shift & 0xff) as i32 as f32 * weights[index];
            (of(0) + of(1) + of(2) + of(3)) as i32 as u32 & 0xff
        };
        part(0) | part(16) << 16
    }

    /// As the graphics card gets it: one byte each.
    pub fn for_card(light: u32) -> u64 {
        u64::from(light & 0xff | light >> 8 & 0xff00)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::area::Edition;

    /// Everything here was calculated by Java.
    #[test]
    fn numbers_are_the_same_as_in_java() {
        type Case = ([i32; 3], i64, [i32; 5], i64);
        let cases: [Case; 4] = [
            ([0, 0, 0], 0, [0, 13, 29, 651_058_223, 663_681_053], -8_292_973_307_042_192_125),
            ([7, 70, -13], -21_487_313_226_741, [2, 1, 324, 555_698_292, 652_855_211], 3_771_210_771_148_542_567),
            ([-1234, -61, 987], 73_156_133_049_338, [0, 15, 283, 235_189_263, 246_334_877], -8_417_693_031_905_741_012),
            (
                [29_999_983, 319, -29_999_979],
                80_171_981_060_742,
                [0, 13, 70, 885_185_998, 966_503_273],
                -3_313_873_984_089_300_961,
            ),
        ];
        for ([x, y, z], expected, numbers, long) in cases {
            assert_eq!(seed(x, y, z), expected);
            let mut random = Random::new(expected);
            let bounds = [3, 16, 1000, 1 << 30, (1 << 30) + 1];
            assert_eq!(bounds.map(|bound| random.below(bound)), numbers);
            assert_eq!(random.long(), long);
        }
        let rounded = [
            (0.5, 1),
            (-0.5, 0),
            (1.5, 2),
            (-1.5, -1),
            (2.499_999_8, 2),
            (0.499_999_97, 0),
            (-7.500_001, -8),
            (239.5, 240),
        ];
        for (value, expected) in rounded {
            assert_eq!(round(value), expected, "{value}");
        }
    }

    #[test]
    fn colours_change_the_order_of_their_parts() {
        assert_eq!(to_abgr(0x1122_3344), 0x1144_3322);
    }

    #[test]
    fn a_neighbour_without_light_does_not_darken_a_lit_corner() {
        let bright = light::pack(0, 15);
        for edition in [Edition::Latest, Edition::V26_1, Edition::V1_21] {
            assert_eq!(light::blend(edition, bright, 0, bright, bright), bright);
        }
        // Where it's dark, everything counts, but not for the old game.
        let dark = light::pack(0, 2);
        assert_eq!(light::blend(Edition::Latest, 0, 0, 0, dark), dark >> 2);
        assert_eq!(light::blend(Edition::V26_1, 0, 0, 0, dark), dark >> 2);
        assert_eq!(light::blend(Edition::V1_21, 0, 0, 0, dark), dark);
    }

    #[test]
    fn in_26_1_the_light_of_blocks_and_of_the_sky_are_filled_in_one_by_one() {
        let (sky, both) = (light::pack(0, 12), light::pack(8, 12));
        assert_eq!(light::blend(Edition::Latest, sky, sky, sky, both), light::pack(2, 12));
        assert_eq!(light::blend(Edition::V26_1, sky, sky, sky, both), both);
        assert_eq!(light::blend(Edition::V1_21, sky, sky, sky, both), light::pack(2, 12));
    }
}
