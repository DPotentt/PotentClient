//! SPIR-V at its lowest level: a header of five words, then instructions. The first word of an instruction
//! holds its length and its number (the "opcode"), the others are ids and values.

use super::ShaderError;

/// The numbers of the instructions that the rewriter looks at, from the SPIR-V specification.
pub mod op {
    pub const SOURCE_CONTINUED: u16 = 2;
    pub const SOURCE: u16 = 3;
    pub const SOURCE_EXTENSION: u16 = 4;
    pub const NAME: u16 = 5;
    pub const MEMBER_NAME: u16 = 6;
    pub const STRING: u16 = 7;
    pub const LINE: u16 = 8;
    pub const EXTENSION: u16 = 10;
    pub const ENTRY_POINT: u16 = 15;
    pub const CAPABILITY: u16 = 17;
    pub const TYPE_INT: u16 = 21;
    pub const TYPE_FLOAT: u16 = 22;
    pub const TYPE_VECTOR: u16 = 23;
    pub const TYPE_IMAGE: u16 = 25;
    pub const TYPE_SAMPLER: u16 = 26;
    pub const TYPE_SAMPLED_IMAGE: u16 = 27;
    pub const TYPE_RUNTIME_ARRAY: u16 = 29;
    pub const TYPE_STRUCT: u16 = 30;
    pub const TYPE_POINTER: u16 = 32;
    pub const TYPE_FUNCTION: u16 = 33;
    pub const CONSTANT: u16 = 43;
    pub const FUNCTION: u16 = 54;
    pub const FUNCTION_PARAMETER: u16 = 55;
    pub const FUNCTION_END: u16 = 56;
    pub const FUNCTION_CALL: u16 = 57;
    pub const VARIABLE: u16 = 59;
    pub const LOAD: u16 = 61;
    pub const STORE: u16 = 62;
    pub const COPY_MEMORY: u16 = 63;
    pub const ACCESS_CHAIN: u16 = 65;
    pub const DECORATE: u16 = 71;
    pub const MEMBER_DECORATE: u16 = 72;
    pub const VECTOR_SHUFFLE: u16 = 79;
    pub const COMPOSITE_CONSTRUCT: u16 = 80;
    pub const SAMPLED_IMAGE: u16 = 86;
    pub const IMAGE_SAMPLE_IMPLICIT_LOD: u16 = 87;
    pub const IMAGE_SAMPLE_PROJ_DREF_EXPLICIT_LOD: u16 = 94;
    pub const IMAGE_FETCH: u16 = 95;
    pub const IMAGE_GATHER: u16 = 96;
    pub const IMAGE_DREF_GATHER: u16 = 97;
    pub const IMAGE_READ: u16 = 98;
    pub const IMAGE_WRITE: u16 = 99;
    pub const IMAGE: u16 = 100;
    pub const IMAGE_QUERY_SIZE_LOD: u16 = 103;
    pub const IMAGE_QUERY_SIZE: u16 = 104;
    pub const IMAGE_QUERY_LOD: u16 = 105;
    pub const IMAGE_QUERY_LEVELS: u16 = 106;
    pub const IMAGE_QUERY_SAMPLES: u16 = 107;
    pub const CONVERT_F_TO_S: u16 = 110;
    pub const F_NEGATE: u16 = 127;
    pub const I_ADD: u16 = 128;
    pub const SHIFT_RIGHT_LOGICAL: u16 = 194;
    pub const SHIFT_LEFT_LOGICAL: u16 = 196;
    pub const BITWISE_AND: u16 = 199;
    pub const BIT_FIELD_S_EXTRACT: u16 = 202;
    pub const BIT_FIELD_U_EXTRACT: u16 = 203;
    pub const LOOP_MERGE: u16 = 246;
    pub const SELECTION_MERGE: u16 = 247;
    pub const LABEL: u16 = 248;
    pub const RETURN: u16 = 253;
    pub const UNREACHABLE: u16 = 255;
    pub const NO_LINE: u16 = 317;
    pub const MODULE_PROCESSED: u16 = 330;
    pub const EXECUTION_MODE_ID: u16 = 331;
    pub const DECORATE_ID: u16 = 332;
}

pub const MAGIC: u32 = 0x0723_0203;
pub const VERSION_1_4: u32 = 0x0001_0400;
pub const HEADER: usize = 5;

#[derive(Debug, Clone, Copy)]
pub struct Instruction<'a> {
    pub op: u16,
    /// Everything after the first word.
    pub words: &'a [u32],
}

impl<'a> Instruction<'a> {
    /// One of the words. A shader that is too short for its instruction is broken.
    pub fn word(&self, index: usize) -> Result<u32, ShaderError> {
        self.words.get(index).copied().ok_or(ShaderError::Broken("an instruction is too short"))
    }

    pub fn from(&self, index: usize) -> &'a [u32] {
        self.words.get(index..).unwrap_or_default()
    }

    /// The id that this instruction gives to its result, if it has one. Only for instructions in functions.
    pub fn result_in_function(&self) -> Option<u32> {
        match self.op {
            op::LABEL => self.words.first().copied(),
            op::STORE | op::COPY_MEMORY | op::IMAGE_WRITE | op::LINE | op::NO_LINE | op::FUNCTION_END => None,
            // Branches, returns and the merge instructions before them.
            op::LOOP_MERGE | op::SELECTION_MERGE | op::LABEL..=op::UNREACHABLE => None,
            _ => self.words.get(1).copied(),
        }
    }
}

/// Goes through the instructions of a module.
pub struct Instructions<'a> {
    rest: &'a [u32],
}

impl<'a> Instructions<'a> {
    pub fn new(module: &'a [u32]) -> Result<Self, ShaderError> {
        if module.len() < HEADER || module[0] != MAGIC {
            return Err(ShaderError::Broken("it doesn't start like SPIR-V"));
        }
        Ok(Self { rest: &module[HEADER..] })
    }

    /// Goes on with instructions that aren't a complete module, for example with one function.
    pub fn continue_with(&mut self, instructions: &'a [u32]) {
        self.rest = instructions;
    }

    pub fn next(&mut self) -> Result<Option<Instruction<'a>>, ShaderError> {
        let Some(&first) = self.rest.first() else {
            return Ok(None);
        };
        let length = (first >> 16) as usize;
        if length == 0 || length > self.rest.len() {
            return Err(ShaderError::Broken("an instruction has an impossible length"));
        }
        let (now, rest) = self.rest.split_at(length);
        self.rest = rest;
        Ok(Some(Instruction { op: first as u16, words: &now[1..] }))
    }
}

/// Adds an instruction made of several parts.
pub fn push(out: &mut Vec<u32>, op: u16, parts: &[&[u32]]) {
    let length = 1 + parts.iter().map(|part| part.len()).sum::<usize>();
    out.push((length as u32) << 16 | u32::from(op));
    for part in parts {
        out.extend_from_slice(part);
    }
}
