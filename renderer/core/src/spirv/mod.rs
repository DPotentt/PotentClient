//! Makes the game's shaders fit wgpu.
//!
//! The game compiles its GLSL files to SPIR-V for a plain Vulkan renderer. Four things in there work differently
//! in wgpu, and [`rewrite`] replaces them without touching anything else:
//!
//! | In the game's shader | Afterwards |
//! |---|---|
//! | a texture together with its sampler | a texture, and a sampler with the next binding number |
//! | a texel buffer (`samplerBuffer`) | a storage buffer |
//! | an input attachment (`subpassInput`) | a texture that is read at the position of the pixel |
//! | a position for Mojang's upside-down pictures | the same position with a negated Y |
//!
//! About the last one: like in OpenGL, the first row of the game's pictures is the lowest one. Vulkan gives them
//! that for free, but wgpu always puts Y = 1 into the first row. Negating Y cancels that out, so every picture has
//! the same rows as with Mojang's own renderers, and the shaders may read them as they always do.

mod rewrite;
#[cfg(test)]
mod tests;
mod words;

pub use rewrite::{Shader, rewrite};

/// The bind group with the buffers, and the one with the textures. Textures change more often than buffers, and
/// this way only their group has to be set again.
pub const BUFFERS: u32 = 0;
pub const TEXTURES: u32 = 1;

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum ShaderError {
    #[error("it isn't valid SPIR-V: {0}")]
    Broken(&'static str),
    #[error("it uses {0}, which this renderer doesn't support")]
    Unsupported(&'static str),
    #[error("it uses the binding {0}, which its pipeline doesn't have")]
    UnknownBinding(u32),
}

/// What the numbers in a texel buffer are.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Component {
    Uint,
    Sint,
    Float,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TexelFormat {
    pub component: Component,
    /// How many bytes one number takes.
    pub bytes: u32,
    /// How many numbers one texel has.
    pub count: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Resource {
    UniformBuffer,
    TexelBuffer(TexelFormat),
    /// The sampler that belongs to it has the next binding number.
    Texture,
    InputAttachment,
}

/// Where wgpu finds something that a shader uses.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Place {
    pub resource: Resource,
    pub group: u32,
    pub binding: u32,
}

/// The places of everything that the shaders of one pipeline use, by the game's binding numbers.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Layout {
    places: Vec<Option<Place>>,
}

impl Layout {
    /// The binding numbers of each group count up without gaps. wgpu's Vulkan side numbers them that way in any
    /// case, and shaders that it doesn't translate itself have to use the same numbers.
    pub fn new(resources: impl IntoIterator<Item = (u32, Resource)>) -> Self {
        let mut places = Vec::new();
        let mut next = [0; 2];
        for (binding, resource) in resources {
            let (group, count) = match resource {
                Resource::UniformBuffer | Resource::TexelBuffer(_) => (BUFFERS, 1),
                Resource::Texture => (TEXTURES, 2),
                Resource::InputAttachment => (TEXTURES, 1),
            };
            let index = binding as usize;
            if places.len() <= index {
                places.resize(index + 1, None);
            }
            places[index] = Some(Place { resource, group, binding: next[group as usize] });
            next[group as usize] += count;
        }
        Self { places }
    }

    pub fn place(&self, binding: u32) -> Option<Place> {
        self.places.get(binding as usize).copied().flatten()
    }

    /// The game's binding numbers with their places.
    pub fn places(&self) -> impl Iterator<Item = (u32, Place)> {
        self.places.iter().enumerate().filter_map(|(binding, place)| Some((binding as u32, (*place)?)))
    }
}

/// What kind of texture a shader expects.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct TextureShape {
    pub cube: bool,
    pub component: Component,
}
