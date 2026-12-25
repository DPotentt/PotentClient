//! Potent Client's renderer. It draws Minecraft with wgpu, in place of Mojang's own Vulkan and OpenGL renderers.
//!
//! The game talks to a small set of Java interfaces for graphics. The client mod implements them and passes
//! everything on to this crate, through the C functions in `renderer/ffi`.

pub mod bindings;
pub mod check;
pub mod commands;
pub mod constants;
pub mod culling;
pub mod gpu;
pub mod handles;
pub mod messages;
pub mod packet;
pub mod pipeline;
pub mod profile;
pub mod queries;
pub mod renderer;
pub mod resources;
pub mod spirv;
pub mod surface;
pub mod tools;
