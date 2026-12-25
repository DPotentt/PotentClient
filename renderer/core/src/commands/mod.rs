//! What the game wants to have done.
//!
//! The client mod writes everything that happens in a frame into one piece of memory, and hands it over when the
//! game submits its work. That is one call for thousands of commands. Every command begins with a word that has the
//! command in the lowest eight bits, and in the others, how many words follow. All numbers have four bytes, handles
//! and sizes of buffers have eight.

mod copies;
mod passes;
mod recorder;

pub use passes::{Area, color_of};
pub use recorder::{Garbage, Recorder, Tables};

use crate::handles::{Handle, UnknownHandle};
use crate::resources::ResourceError;

/// The commands with their numbers and names. `WgpuCommands.java` has the same list, and `renderer/constants.json`
/// is there so that both sides can be tested against it.
macro_rules! commands {
    ($($(#[$comment:meta])* $name:ident),* $(,)?) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq)]
        #[repr(u8)]
        pub enum Command {
            $($(#[$comment])* $name),*
        }

        impl Command {
            pub const ALL: &'static [Command] = &[$(Command::$name),*];

            pub fn name(self) -> &'static str {
                match self {
                    $(Command::$name => stringify!($name)),*
                }
            }
        }
    };
}

commands! {
    /// Source, offset, target, offset, bytes.
    CopyBuffer,
    /// The same, but before everything else that is submitted together with it. For buffers that are created with
    /// data, which may also happen in the middle of a pass.
    FillBuffer,
    /// Buffer, offset, pixels from one row to the next, texture, level, layer, x, y, width, height.
    CopyBufferToTexture,
    /// Texture, level, x, y, width, height, buffer, offset.
    CopyTextureToBuffer,
    /// Source, target, level, x and y in the target, x and y in the source, width, height.
    CopyTexture,
    /// Texture, red, green, blue, alpha.
    ClearColor,
    /// Texture, depth.
    ClearDepth,
    /// Texture, value.
    ClearStencil,
    /// The area (x, y, width, height), the attachments, the subpasses, the name. See `passes::Plan`.
    BeginPass,
    NextSubpass,
    EndPass,
    SetPipeline,
    /// The game's binding number, buffer, offset, bytes.
    SetBuffer,
    /// The game's binding number, view, sampler (0 for an input attachment).
    SetTexture,
    /// Up to 128 bytes.
    SetImmediates,
    /// X, y, width, height.
    SetViewport,
    /// X, y, width, height.
    SetScissor,
    /// Back to the area of the pass.
    ResetScissor,
    /// Slot, buffer, offset, bytes.
    SetVertexBuffer,
    /// Buffer, type.
    SetIndexBuffer,
    /// Vertices, instances, first vertex, first instance.
    Draw,
    /// Indices, instances, first index, what to add to each index, first instance.
    DrawIndexed,
    /// Instances, first instance, and for each draw: first vertex, vertices.
    MultiDraw,
    /// Instances, first instance, and for each draw: first index, indices, what to add to each index.
    MultiDrawIndexed,
    /// Buffer, offset, number of draws.
    DrawIndirect,
    /// Buffer, offset, number of draws.
    DrawIndexedIndirect,
    /// Tells what will be drawn of the world, so that hidden parts can be left out: a buffer with a list of draws and
    /// the offset, how many there are, how many of them (at the beginning) can't be looked through, the buffer and
    /// the offset of the sections that they belong to, and then a word for each section with its real size.
    PrepareTerrain,
    /// From here on, draws of that list may be left out. 1 if they can't be looked through, 0 for the others. Then
    /// buffer and offset of `Projection`, `TerrainUniform` and `Globals`.
    BeginTerrain,
    EndTerrain,
    /// List, position.
    WriteTimestamp,
    /// Name.
    PushGroup,
    PopGroup,
    /// Surface, view.
    DrawToSurface,
    DestroyBuffer,
    DestroyTexture,
    DestroyView,
    DestroySampler,
    DestroyPipeline,
    DestroyQueries,
}

impl Command {
    /// Whether it only changes what is drawn in a pass, and does the same if it's done once more.
    fn can_be_repeated(self) -> bool {
        let number = self as u8;
        (Self::SetPipeline as u8..=Self::DrawIndexedIndirect as u8).contains(&number)
            || matches!(self, Self::PushGroup | Self::PopGroup)
    }
}

/// Why a command wasn't done. The others are done all the same.
#[derive(Debug, thiserror::Error)]
pub enum CommandError {
    #[error(transparent)]
    Unknown(#[from] UnknownHandle),
    #[error(transparent)]
    Resource(#[from] ResourceError),
    #[error("the command is too short")]
    TooShort,
    #[error("there is no pass")]
    NoPass,
    #[error("a pass is still going on")]
    InPass,
    #[error("nothing was set for {0}")]
    Missing(String),
    #[error("{0}")]
    Unsupported(String),
}

/// The words of one command.
pub struct Words<'a>(&'a [u32]);

impl<'a> Words<'a> {
    pub fn word(&mut self) -> Result<u32, CommandError> {
        let (first, rest) = self.0.split_first().ok_or(CommandError::TooShort)?;
        self.0 = rest;
        Ok(*first)
    }

    pub fn words<const COUNT: usize>(&mut self) -> Result<[u32; COUNT], CommandError> {
        let (first, rest) = self.0.split_first_chunk().ok_or(CommandError::TooShort)?;
        self.0 = rest;
        Ok(*first)
    }

    pub fn decimals<const COUNT: usize>(&mut self) -> Result<[f32; COUNT], CommandError> {
        Ok(self.words()?.map(f32::from_bits))
    }

    pub fn long(&mut self) -> Result<u64, CommandError> {
        let [low, high] = self.words()?;
        Ok(u64::from(high) << 32 | u64::from(low))
    }

    pub fn handle<T>(&mut self) -> Result<Handle<T>, CommandError> {
        self.long().map(Handle::from_bits)
    }

    /// Everything that is left.
    pub fn rest(&mut self) -> &'a [u32] {
        std::mem::take(&mut self.0)
    }

    /// A number of bytes, then the bytes, filled up with zeros to a multiple of four.
    pub fn text(&mut self) -> Result<String, CommandError> {
        let length = self.word()? as usize;
        let words = self.0.split_at_checked(length.div_ceil(4)).ok_or(CommandError::TooShort)?;
        self.0 = words.1;
        let mut bytes: Vec<u8> = words.0.iter().flat_map(|word| word.to_ne_bytes()).collect();
        bytes.truncate(length);
        Ok(String::from_utf8_lossy(&bytes).into_owned())
    }
}

/// Goes through the commands. Ends early if what comes next isn't one.
#[derive(Clone, Copy)]
pub struct Commands<'a>(pub &'a [u32]);

impl<'a> Iterator for Commands<'a> {
    type Item = Result<(Command, Words<'a>), CommandError>;

    fn next(&mut self) -> Option<Self::Item> {
        let (first, rest) = self.0.split_first()?;
        let command = Command::ALL.get((first & 0xff) as usize).copied();
        let (Some(command), Some((words, rest))) = (command, rest.split_at_checked((first >> 8) as usize)) else {
            self.0 = &[];
            return Some(Err(CommandError::TooShort));
        };
        self.0 = rest;
        Some(Ok((command, Words(words))))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn commands_are_read_one_after_the_other() {
        let words = [
            Command::DestroyBuffer as u32 | 2 << 8,
            5,
            1,
            Command::PopGroup as u32,
            Command::PushGroup as u32 | 3 << 8,
            5,
            u32::from_ne_bytes(*b"name"),
            u32::from_ne_bytes(*b"s\0\0\0"),
        ];
        let mut commands = Commands(&words);
        let (command, mut operands) = commands.next().unwrap().unwrap();
        assert_eq!(command, Command::DestroyBuffer);
        assert_eq!(operands.handle::<crate::resources::Buffer>().unwrap().bits(), 1 << 32 | 5);
        assert!(matches!(operands.word(), Err(CommandError::TooShort)));
        assert_eq!(commands.next().unwrap().unwrap().0, Command::PopGroup);
        assert_eq!(commands.next().unwrap().unwrap().1.text().unwrap(), "names");
        assert!(commands.next().is_none());
    }

    #[test]
    fn an_unknown_command_ends_the_reading() {
        for words in [[250, 1], [Command::DestroyBuffer as u32 | 9 << 8, 1]] {
            let mut commands = Commands(&words);
            assert!(commands.next().unwrap().is_err());
            assert!(commands.next().is_none());
        }
    }
}
