//! What the game says about a pipeline, as `PipelineWriter.java` has written it.

use wgpu::{
    BlendComponent, BlendState, ColorTargetState, ColorWrites, DepthBiasState, DepthStencilState, PolygonMode,
    StencilFaceState, StencilState, TextureFormat, VertexAttribute, VertexStepMode,
};

use crate::constants::{
    BLEND_FACTORS, BLEND_OPERATIONS, COMPARISONS, FORMATS, Format, Named, POLYGON_MODES, SHADER_TYPES,
    STENCIL_OPERATIONS, Shapes, Stage, TOPOLOGIES, UNIFORM_TYPES, UniformKind,
};
use crate::packet::{Packet, PacketError};
use crate::spirv::Resource;

/// Goes up together with `PipelineWriter.FORMAT`.
const FORMAT: u32 = 2;

#[derive(Debug, Clone, PartialEq, thiserror::Error)]
pub enum DescriptionError {
    #[error(transparent)]
    Packet(#[from] PacketError),
    #[error("{0} isn't supported")]
    Unsupported(&'static str),
}

#[derive(Debug)]
pub struct ShaderCode<'a> {
    pub stage: Stage,
    pub name: &'a str,
    pub entry_point: &'a str,
    /// SPIR-V as it came out of the game's compiler.
    pub words: Vec<u32>,
}

#[derive(Debug)]
pub struct VertexBuffer {
    pub slot: u32,
    pub stride: u64,
    pub step: VertexStepMode,
    pub attributes: Vec<VertexAttribute>,
}

#[derive(Debug)]
pub struct Description<'a> {
    pub name: &'a str,
    pub shaders: Vec<ShaderCode<'a>>,
    pub vertex_buffers: Vec<VertexBuffer>,
    /// By the game's binding numbers.
    pub resources: Vec<(u32, Resource)>,
    /// Also called push constants.
    pub immediate_bytes: u32,
    pub depth_stencil: Option<DepthStencilState>,
    pub stencil_reference: u32,
    /// It may also draw into pictures without depth, as every pipeline before Minecraft 26.4.
    pub works_without_depth: bool,
    pub polygon_mode: PolygonMode,
    pub cull: bool,
    pub shapes: Shapes,
    pub targets: Vec<Option<ColorTargetState>>,
}

fn second<T: Copy>((_, value): Named<T>) -> T {
    value
}

impl<'a> Description<'a> {
    pub fn read(data: &'a [u8]) -> Result<Self, DescriptionError> {
        let mut packet = Packet::new(data);
        let format = packet.number()?;
        if format != FORMAT {
            return Err(PacketError::OtherFormat { found: format, wanted: FORMAT }.into());
        }
        let name = packet.text()?;
        let shaders = packet.list(shader)?;
        let mut vertex_buffers = packet.list(vertex_buffer)?;
        for (slot, attribute) in packet.list(attribute)? {
            let buffer = vertex_buffers.iter_mut().find(|buffer| buffer.slot == slot);
            buffer
                .ok_or(PacketError::UnknownValue { what: "a vertex buffer", value: slot })?
                .attributes
                .push(attribute);
        }
        let resources = packet.list(resource)?;
        let immediate_bytes = packet.number()?;
        let depth = depth(&mut packet)?;
        let polygon_mode = packet.one_of("a way to fill shapes", &POLYGON_MODES).map(second)?;
        let cull = packet.flag("culling")?;
        let shapes = packet.one_of("a kind of shapes", &TOPOLOGIES).map(second)?;
        let targets = packet.list(target)?;
        let formats = packet.list(picture)?;
        let depth_format = picture(&mut packet)?;
        let works_without_depth = packet.flag("a picture without depth")?;
        if !packet.is_at_end() {
            return Err(DescriptionError::Unsupported("a description with more data than expected"));
        }

        let targets = formats
            .into_iter()
            .enumerate()
            .map(|(index, format)| {
                // A picture that the pipeline doesn't mention stays as it is.
                let (blend, write_mask) = targets.get(index).copied().flatten().unwrap_or((None, ColorWrites::empty()));
                format.map(|format| ColorTargetState { format, blend, write_mask })
            })
            .collect();
        let (depth_stencil, stencil_reference) = match depth_format {
            // Without a picture for it, there is no depth test, whatever the pipeline says.
            None => (None, 0),
            Some(format) => {
                let (state, reference) = depth.unwrap_or_else(|| (no_depth_test(format), 0));
                (Some(DepthStencilState { format, ..state }), reference)
            }
        };
        Ok(Self {
            name,
            shaders,
            vertex_buffers,
            resources,
            immediate_bytes,
            depth_stencil,
            stencil_reference,
            works_without_depth,
            polygon_mode,
            cull,
            shapes,
            targets,
        })
    }
}

fn shader<'a>(packet: &mut Packet<'a>) -> Result<ShaderCode<'a>, DescriptionError> {
    let stage = packet.one_of("a kind of shader", &SHADER_TYPES).map(second)?;
    let (name, entry_point, code) = (packet.text()?, packet.text()?, packet.data()?);
    let (words, []) = code.as_chunks() else {
        return Err(PacketError::TooShort.into());
    };
    Ok(ShaderCode { stage, name, entry_point, words: words.iter().map(|word| u32::from_ne_bytes(*word)).collect() })
}

fn vertex_buffer(packet: &mut Packet) -> Result<VertexBuffer, DescriptionError> {
    let (slot, stride) = (packet.number()?, packet.number()?.into());
    let step = match packet.number()? {
        0 => VertexStepMode::Vertex,
        1 => VertexStepMode::Instance,
        _ => return Err(DescriptionError::Unsupported("a vertex buffer that moves on after several instances")),
    };
    Ok(VertexBuffer { slot, stride, step, attributes: Vec::new() })
}

fn attribute(packet: &mut Packet) -> Result<(u32, VertexAttribute), DescriptionError> {
    let (slot, shader_location, offset) = (packet.number()?, packet.number()?, packet.number()?.into());
    let format = packet.one_of("a format", &FORMATS).map(second)?.vertex;
    let format = format.ok_or(DescriptionError::Unsupported("the format of a vertex attribute"))?;
    Ok((slot, VertexAttribute { format, offset, shader_location }))
}

fn resource(packet: &mut Packet) -> Result<(u32, Resource), DescriptionError> {
    let binding = packet.number()?;
    let kind = packet.one_of("a kind of uniform", &UNIFORM_TYPES).map(second)?;
    let format = packet.maybe_one_of("a format", &FORMATS)?.map(second);
    packet.text()?;
    let resource = match kind {
        UniformKind::Texture => Resource::Texture,
        UniformKind::UniformBuffer => Resource::UniformBuffer,
        UniformKind::InputAttachment => Resource::InputAttachment,
        UniformKind::TexelBuffer => match format {
            Some(Format { texels: Some(texels), .. }) => Resource::TexelBuffer(texels),
            _ => return Err(DescriptionError::Unsupported("the format of a texel buffer")),
        },
    };
    Ok((binding, resource))
}

fn no_depth_test(format: TextureFormat) -> DepthStencilState {
    let has_depth = format.has_depth_aspect();
    DepthStencilState {
        format,
        depth_write_enabled: has_depth.then_some(false),
        depth_compare: has_depth.then_some(wgpu::CompareFunction::Always),
        stencil: StencilState::default(),
        bias: DepthBiasState::default(),
    }
}

/// The state with a format that doesn't matter yet, and the number for the stencil test.
fn depth(packet: &mut Packet) -> Result<Option<(DepthStencilState, u32)>, DescriptionError> {
    if !packet.flag("a depth test")? {
        return Ok(None);
    }
    let compare = packet.one_of("a comparison", &COMPARISONS).map(second)?;
    let write = packet.flag("writing depth")?;
    let (slope_scale, constant) = (packet.decimal()?, packet.decimal()?);
    let mut state = DepthStencilState {
        depth_write_enabled: Some(write),
        depth_compare: Some(compare),
        bias: DepthBiasState { constant: constant.round() as i32, slope_scale, clamp: 0.0 },
        ..no_depth_test(TextureFormat::Depth32Float)
    };
    let mut reference = 0;
    if packet.flag("a stencil test")? {
        let (front, masks) = stencil_face(packet)?;
        let (back, back_masks) = stencil_face(packet)?;
        if masks != back_masks {
            return Err(DescriptionError::Unsupported("a stencil test with different numbers for both sides"));
        }
        let [read_mask, write_mask, number] = masks;
        state.stencil = StencilState { front, back, read_mask, write_mask };
        reference = number;
    }
    Ok(Some((state, reference)))
}

fn stencil_face(packet: &mut Packet) -> Result<(StencilFaceState, [u32; 3]), DescriptionError> {
    let mut operation = || packet.one_of("a stencil operation", &STENCIL_OPERATIONS).map(second);
    let (fail_op, pass_op, depth_fail_op) = (operation()?, operation()?, operation()?);
    let compare = packet.one_of("a comparison", &COMPARISONS).map(second)?;
    let masks = [packet.number()?, packet.number()?, packet.number()?];
    Ok((StencilFaceState { compare, fail_op, depth_fail_op, pass_op }, masks))
}

fn target(packet: &mut Packet) -> Result<Option<(Option<BlendState>, ColorWrites)>, DescriptionError> {
    if !packet.flag("a target")? {
        return Ok(None);
    }
    // Red, green, blue and alpha have the same bits in wgpu.
    let mask = ColorWrites::from_bits_truncate(packet.number()?);
    let blend = match packet.flag("blending")? {
        true => Some(BlendState { color: blend_component(packet)?, alpha: blend_component(packet)? }),
        false => None,
    };
    Ok(Some((blend, mask)))
}

fn blend_component(packet: &mut Packet) -> Result<BlendComponent, DescriptionError> {
    Ok(BlendComponent {
        src_factor: packet.one_of("a blend factor", &BLEND_FACTORS).map(second)?,
        dst_factor: packet.one_of("a blend factor", &BLEND_FACTORS).map(second)?,
        operation: packet.one_of("a blend operation", &BLEND_OPERATIONS).map(second)?,
    })
}

fn picture(packet: &mut Packet) -> Result<Option<TextureFormat>, DescriptionError> {
    match packet.maybe_one_of("a format", &FORMATS)? {
        None => Ok(None),
        Some((_, format)) => match format.texture {
            Some(texture) => Ok(Some(texture)),
            None => Err(DescriptionError::Unsupported("the format of a picture")),
        },
    }
}
