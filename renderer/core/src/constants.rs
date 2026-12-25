//! The constants of Mojang's enums and what they are in wgpu. They travel as their position in the enum. The names
//! are only here for people and for a test: `renderer/constants.json` has them as well, and the tests of the client
//! mod compare that file with the game.

use wgpu::{
    AddressMode, BlendFactor, BlendOperation, CompareFunction, FilterMode, IndexFormat, PresentMode, PrimitiveTopology,
    StencilOperation, TextureFormat, VertexFormat,
};

use crate::spirv::{Component, TexelFormat};

/// A constant's name with its meaning.
pub type Named<T> = (&'static str, T);

/// What one of the game's formats can be used for. wgpu has no formats with three small numbers, for example.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Format {
    pub texture: Option<TextureFormat>,
    pub vertex: Option<VertexFormat>,
    pub texels: Option<TexelFormat>,
    /// How many bytes one pixel or one vertex attribute has.
    pub bytes: u32,
}

const fn format(bytes: u32, texture: Option<TextureFormat>, vertex: Option<VertexFormat>) -> Format {
    Format { texture, vertex, texels: None, bytes }
}

/// A format that may be used in a texel buffer.
const fn texels(
    texture: TextureFormat,
    vertex: VertexFormat,
    component: Component,
    component_bytes: u32,
    count: u32,
) -> Format {
    Format {
        texture: Some(texture),
        vertex: Some(vertex),
        texels: Some(TexelFormat { component, bytes: component_bytes, count }),
        bytes: component_bytes * count,
    }
}

#[rustfmt::skip]
pub const FORMATS: [Named<Format>; 56] = {
    use Component::{Float, Sint, Uint};
    use TextureFormat as T;
    use VertexFormat as V;
    [
        ("R8_UNORM", format(1, Some(T::R8Unorm), Some(V::Unorm8))),
        ("R8_SNORM", format(1, Some(T::R8Snorm), Some(V::Snorm8))),
        ("RG8_UNORM", format(2, Some(T::Rg8Unorm), Some(V::Unorm8x2))),
        ("RG8_SNORM", format(2, Some(T::Rg8Snorm), Some(V::Snorm8x2))),
        ("RGB8_UNORM", format(3, None, None)),
        ("RGB8_SNORM", format(3, None, None)),
        ("RGBA8_UNORM", format(4, Some(T::Rgba8Unorm), Some(V::Unorm8x4))),
        ("RGBA8_SNORM", format(4, Some(T::Rgba8Snorm), Some(V::Snorm8x4))),
        ("R16_UNORM", format(2, Some(T::R16Unorm), Some(V::Unorm16))),
        ("R16_SNORM", format(2, Some(T::R16Snorm), Some(V::Snorm16))),
        ("RG16_UNORM", format(4, Some(T::Rg16Unorm), Some(V::Unorm16x2))),
        ("RG16_SNORM", format(4, Some(T::Rg16Snorm), Some(V::Snorm16x2))),
        ("RGB16_UNORM", format(6, None, None)),
        ("RGB16_SNORM", format(6, None, None)),
        ("RGBA16_UNORM", format(8, Some(T::Rgba16Unorm), Some(V::Unorm16x4))),
        ("RGBA16_SNORM", format(8, Some(T::Rgba16Snorm), Some(V::Snorm16x4))),
        ("R8_UINT", texels(T::R8Uint, V::Uint8, Uint, 1, 1)),
        ("R8_SINT", texels(T::R8Sint, V::Sint8, Sint, 1, 1)),
        ("RG8_UINT", format(2, Some(T::Rg8Uint), Some(V::Uint8x2))),
        ("RG8_SINT", format(2, Some(T::Rg8Sint), Some(V::Sint8x2))),
        ("RGB8_UINT", format(3, None, None)),
        ("RGB8_SINT", format(3, None, None)),
        ("RGBA8_UINT", format(4, Some(T::Rgba8Uint), Some(V::Uint8x4))),
        ("RGBA8_SINT", format(4, Some(T::Rgba8Sint), Some(V::Sint8x4))),
        ("R16_UINT", texels(T::R16Uint, V::Uint16, Uint, 2, 1)),
        ("R16_SINT", texels(T::R16Sint, V::Sint16, Sint, 2, 1)),
        ("RG16_UINT", format(4, Some(T::Rg16Uint), Some(V::Uint16x2))),
        ("RG16_SINT", format(4, Some(T::Rg16Sint), Some(V::Sint16x2))),
        ("RGB16_UINT", format(6, None, None)),
        ("RGB16_SINT", format(6, None, None)),
        ("RGBA16_UINT", format(8, Some(T::Rgba16Uint), Some(V::Uint16x4))),
        ("RGBA16_SINT", format(8, Some(T::Rgba16Sint), Some(V::Sint16x4))),
        ("R32_UINT", texels(T::R32Uint, V::Uint32, Uint, 4, 1)),
        ("R32_SINT", texels(T::R32Sint, V::Sint32, Sint, 4, 1)),
        ("RG32_UINT", format(8, Some(T::Rg32Uint), Some(V::Uint32x2))),
        ("RG32_SINT", format(8, Some(T::Rg32Sint), Some(V::Sint32x2))),
        ("RGB32_UINT", format(12, None, Some(V::Uint32x3))),
        ("RGB32_SINT", format(12, None, Some(V::Sint32x3))),
        ("RGBA32_UINT", texels(T::Rgba32Uint, V::Uint32x4, Uint, 4, 4)),
        ("RGBA32_SINT", texels(T::Rgba32Sint, V::Sint32x4, Sint, 4, 4)),
        ("R16_FLOAT", format(2, Some(T::R16Float), Some(V::Float16))),
        ("RG16_FLOAT", format(4, Some(T::Rg16Float), Some(V::Float16x2))),
        ("RGB16_FLOAT", format(6, None, None)),
        ("RGBA16_FLOAT", format(8, Some(T::Rgba16Float), Some(V::Float16x4))),
        ("R32_FLOAT", texels(T::R32Float, V::Float32, Float, 4, 1)),
        ("RG32_FLOAT", format(8, Some(T::Rg32Float), Some(V::Float32x2))),
        ("RGB32_FLOAT", format(12, None, Some(V::Float32x3))),
        ("RGBA32_FLOAT", texels(T::Rgba32Float, V::Float32x4, Float, 4, 4)),
        ("RGB10A2_UNORM", format(4, Some(T::Rgb10a2Unorm), None)),
        ("RGB10A2_UINT", format(4, Some(T::Rgb10a2Uint), None)),
        ("RG11B10_FLOAT", format(4, Some(T::Rg11b10Ufloat), None)),
        ("D32_FLOAT", format(4, Some(T::Depth32Float), None)),
        ("D32_FLOAT_S8_UINT", format(8, Some(T::Depth32FloatStencil8), None)),
        ("D24_UNORM_S8_UINT", format(4, Some(T::Depth24PlusStencil8), None)),
        ("D16_UNORM", format(2, Some(T::Depth16Unorm), None)),
        ("S8_UINT", format(1, Some(T::Stencil8), None)),
    ]
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Stage {
    Vertex,
    Fragment,
}

pub const SHADER_TYPES: [Named<Stage>; 2] = [("VERTEX", Stage::Vertex), ("FRAGMENT", Stage::Fragment)];

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum UniformKind {
    Texture,
    UniformBuffer,
    TexelBuffer,
    InputAttachment,
}

pub const UNIFORM_TYPES: [Named<UniformKind>; 4] = [
    ("COMBINED_IMAGE_SAMPLER", UniformKind::Texture),
    ("UNIFORM_BUFFER", UniformKind::UniformBuffer),
    ("TEXEL_BUFFER", UniformKind::TexelBuffer),
    ("INPUT_ATTACHMENT", UniformKind::InputAttachment),
];

/// How vertices become shapes. wgpu has no fans, so those are drawn as a list of triangles with an index buffer.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Shapes {
    Plain(PrimitiveTopology),
    Fan,
}

pub const TOPOLOGIES: [Named<Shapes>; 8] = [
    // The game draws its thick lines and its quads as triangles with index buffers of its own.
    ("LINES", Shapes::Plain(PrimitiveTopology::TriangleList)),
    ("DEBUG_LINES", Shapes::Plain(PrimitiveTopology::LineList)),
    ("DEBUG_LINE_STRIP", Shapes::Plain(PrimitiveTopology::LineStrip)),
    ("POINTS", Shapes::Plain(PrimitiveTopology::PointList)),
    ("TRIANGLES", Shapes::Plain(PrimitiveTopology::TriangleList)),
    ("TRIANGLE_STRIP", Shapes::Plain(PrimitiveTopology::TriangleStrip)),
    ("TRIANGLE_FAN", Shapes::Fan),
    ("QUADS", Shapes::Plain(PrimitiveTopology::TriangleList)),
];

pub const POLYGON_MODES: [Named<wgpu::PolygonMode>; 2] =
    [("FILL", wgpu::PolygonMode::Fill), ("WIREFRAME", wgpu::PolygonMode::Line)];

pub const COMPARISONS: [Named<CompareFunction>; 8] = [
    ("ALWAYS_PASS", CompareFunction::Always),
    ("LESS_THAN", CompareFunction::Less),
    ("LESS_THAN_OR_EQUAL", CompareFunction::LessEqual),
    ("EQUAL", CompareFunction::Equal),
    ("NOT_EQUAL", CompareFunction::NotEqual),
    ("GREATER_THAN_OR_EQUAL", CompareFunction::GreaterEqual),
    ("GREATER_THAN", CompareFunction::Greater),
    ("NEVER_PASS", CompareFunction::Never),
];

pub const STENCIL_OPERATIONS: [Named<StencilOperation>; 8] = [
    ("KEEP", StencilOperation::Keep),
    ("ZERO", StencilOperation::Zero),
    ("REPLACE", StencilOperation::Replace),
    ("INCREMENT_CLAMP", StencilOperation::IncrementClamp),
    // Spelled like this in the game.
    ("DECREEMENT_CLAMP", StencilOperation::DecrementClamp),
    ("INVERT", StencilOperation::Invert),
    ("INCREMENT_WRAP", StencilOperation::IncrementWrap),
    ("DECREMENT_WRAP", StencilOperation::DecrementWrap),
];

/// The game never sets the constant colour of blending, so it's always 0 and its alpha is the same as its colour.
pub const BLEND_FACTORS: [Named<BlendFactor>; 15] = [
    ("CONSTANT_ALPHA", BlendFactor::Constant),
    ("CONSTANT_COLOR", BlendFactor::Constant),
    ("DST_ALPHA", BlendFactor::DstAlpha),
    ("DST_COLOR", BlendFactor::Dst),
    ("ONE", BlendFactor::One),
    ("ONE_MINUS_CONSTANT_ALPHA", BlendFactor::OneMinusConstant),
    ("ONE_MINUS_CONSTANT_COLOR", BlendFactor::OneMinusConstant),
    ("ONE_MINUS_DST_ALPHA", BlendFactor::OneMinusDstAlpha),
    ("ONE_MINUS_DST_COLOR", BlendFactor::OneMinusDst),
    ("ONE_MINUS_SRC_ALPHA", BlendFactor::OneMinusSrcAlpha),
    ("ONE_MINUS_SRC_COLOR", BlendFactor::OneMinusSrc),
    ("SRC_ALPHA", BlendFactor::SrcAlpha),
    ("SRC_ALPHA_SATURATE", BlendFactor::SrcAlphaSaturated),
    ("SRC_COLOR", BlendFactor::Src),
    ("ZERO", BlendFactor::Zero),
];

pub const BLEND_OPERATIONS: [Named<BlendOperation>; 5] = [
    ("ADD", BlendOperation::Add),
    ("SUBTRACT", BlendOperation::Subtract),
    ("REVERSE_SUBTRACT", BlendOperation::ReverseSubtract),
    ("MIN", BlendOperation::Min),
    ("MAX", BlendOperation::Max),
];

pub const INDEX_TYPES: [Named<IndexFormat>; 2] = [("SHORT", IndexFormat::Uint16), ("INT", IndexFormat::Uint32)];

pub const ADDRESS_MODES: [Named<AddressMode>; 2] =
    [("REPEAT", AddressMode::Repeat), ("CLAMP_TO_EDGE", AddressMode::ClampToEdge)];

pub const FILTER_MODES: [Named<FilterMode>; 2] = [("NEAREST", FilterMode::Nearest), ("LINEAR", FilterMode::Linear)];

pub const PRESENT_MODES: [Named<PresentMode>; 4] = [
    ("IMMEDIATE", PresentMode::Immediate),
    ("MAILBOX", PresentMode::Mailbox),
    ("FIFO", PresentMode::Fifo),
    ("FIFO_RELAXED", PresentMode::FifoRelaxed),
];

#[cfg(test)]
mod tests {
    use super::*;

    fn names<T>(constants: &[Named<T>]) -> Vec<&'static str> {
        constants.iter().map(|(name, _)| *name).collect()
    }

    #[test]
    fn the_tables_have_the_order_of_the_shared_list() {
        let shared: serde_json::Value = serde_json::from_str(include_str!("../../constants.json")).unwrap();
        let mut ours = serde_json::Map::new();
        let mut add = |name: &str, names: Vec<&'static str>| ours.insert(name.to_owned(), names.into());
        add("GpuFormat", names(&FORMATS));
        add("ShaderType", names(&SHADER_TYPES));
        add("UniformType", names(&UNIFORM_TYPES));
        add("PrimitiveTopology", names(&TOPOLOGIES));
        add("PolygonMode", names(&POLYGON_MODES));
        add("CompareOp", names(&COMPARISONS));
        add("StencilTest.Op", names(&STENCIL_OPERATIONS));
        add("BlendFactor", names(&BLEND_FACTORS));
        add("BlendOp", names(&BLEND_OPERATIONS));
        add("IndexType", names(&INDEX_TYPES));
        add("AddressMode", names(&ADDRESS_MODES));
        add("FilterMode", names(&FILTER_MODES));
        add("GpuSurface.PresentMode", names(&PRESENT_MODES));
        add("Command", crate::commands::Command::ALL.iter().map(|command| command.name()).collect());
        assert_eq!(shared, serde_json::Value::Object(ours));
    }

    #[test]
    fn formats_have_the_size_that_wgpu_gives_them() {
        for (name, format) in FORMATS {
            if let Some(size) = format.texture.and_then(|texture| texture.block_copy_size(None)) {
                assert_eq!(size, format.bytes, "{name}");
            }
            if let Some(vertex) = format.vertex {
                assert_eq!(vertex.size(), u64::from(format.bytes), "{name}");
            }
        }
    }
}
