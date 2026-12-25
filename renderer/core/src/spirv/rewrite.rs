//! Reads a shader twice: first to learn what its ids stand for, then to write the new one.

use std::ops::Range;

use super::words::{HEADER, Instruction, Instructions, MAGIC, VERSION_1_4, op, push};
use super::{Component, Layout, Resource, ShaderError, TexelFormat, TextureShape};

// Values that are used inside of instructions, from the SPIR-V specification.
const STORAGE_UNIFORM_CONSTANT: u32 = 0;
const STORAGE_INPUT: u32 = 1;
const STORAGE_OUTPUT: u32 = 3;
const STORAGE_BUFFER: u32 = 12;
const DIM_2D: u32 = 1;
const DIM_CUBE: u32 = 3;
const DIM_BUFFER: u32 = 5;
const DIM_SUBPASS: u32 = 6;
const DECORATION_BLOCK: u32 = 2;
const DECORATION_ARRAY_STRIDE: u32 = 6;
const DECORATION_BUILT_IN: u32 = 11;
const DECORATION_NON_WRITABLE: u32 = 24;
const DECORATION_BINDING: u32 = 33;
const DECORATION_DESCRIPTOR_SET: u32 = 34;
const DECORATION_OFFSET: u32 = 35;
const DECORATION_INPUT_ATTACHMENT_INDEX: u32 = 43;
const BUILT_IN_POSITION: u32 = 0;
const BUILT_IN_FRAG_COORD: u32 = 15;
const CAPABILITY_INPUT_ATTACHMENT: u32 = 40;
const CAPABILITY_SAMPLED_BUFFER: u32 = 46;
const MODEL_VERTEX: u32 = 0;
const IMAGE_OPERAND_LOD: u32 = 2;

/// More ids than any shader needs. A broken one could ask for gigabytes of memory otherwise.
const MOST_IDS: u32 = 1 << 20;

/// A shader that wgpu can use.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Shader {
    pub words: Vec<u32>,
    /// What the textures in this shader are, by the game's binding numbers.
    pub textures: Vec<(u32, TextureShape)>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Kind {
    /// A texture together with its sampler.
    Combined,
    Texels,
    Input,
}

/// What an id stands for, as far as it matters here.
#[derive(Debug, Clone, Copy)]
enum Known {
    Nothing,
    Image {
        kind: Kind,
        component: Component,
        cube: bool,
    },
    CombinedImage {
        image: u32,
    },
    PointerType {
        kind: Kind,
        image: u32,
    },
    /// A variable or a function's parameter through which a function gets at one of the resources.
    Handle {
        kind: Kind,
        image: u32,
        sampler: u32,
    },
    /// A texture with its sampler after loading it. The sampler is only loaded where it's needed.
    Loaded {
        handle: u32,
        image: u32,
    },
}

/// The id of a function, where it is, what it gets, and what it passes on to others.
struct Function {
    id: u32,
    words: Range<usize>,
    parameters: Vec<(u32, u32)>,
    calls: Vec<(u32, Range<usize>)>,
    used: bool,
}

struct Rewriter<'a> {
    module: &'a [u32],
    layout: &'a Layout,
    known: Vec<Known>,
    /// Which function an id belongs to, counted from 1. 0 is outside of functions.
    owner: Vec<u16>,
    /// The buffer that a parameter always stands for.
    buffers: Vec<u32>,
    functions: Vec<Function>,
    bindings: Vec<(u32, u32)>,
    vectors: Vec<(u32, u32, u32)>,
    constants: Vec<(u32, u32, u32)>,
    images: Vec<(Vec<u32>, u32)>,
    function_types: Vec<(Vec<u32>, u32)>,
    /// Ids that mean the same as another one, because the module may not declare the same type twice.
    same: Vec<(u32, u32)>,
    int: u32,
    uint: u32,
    float: u32,
    sampler: u32,
    sampler_pointer: u32,
    entry_point: Vec<u32>,
    entry: u32,
    vertex: bool,
    position: Option<(u32, Option<u32>)>,
    frag_coord: u32,
    new_interface: Vec<u32>,
    texel_buffers: Vec<(u32, TexelFormat, u32)>,
    next_id: u32,

    start: Vec<u32>,
    names: Vec<u32>,
    decorations: Vec<u32>,
    types: Vec<u32>,
    /// New types, constants and variables. They come after the ones of the original.
    late: Vec<u32>,
    code: Vec<u32>,
}

pub fn rewrite(module: &[u32], layout: &Layout) -> Result<Shader, ShaderError> {
    let mut instructions = Instructions::new(module)?;
    let bound = module[3];
    if bound > MOST_IDS {
        return Err(ShaderError::Broken("it has too many ids"));
    }
    let mut rewriter = Rewriter::new(module, layout, bound);
    rewriter.survey(&mut instructions)?;
    rewriter.mark_used(rewriter.entry)?;
    rewriter.find_buffers()?;
    rewriter.write_globals()?;
    for index in 0..rewriter.functions.len() {
        if rewriter.functions[index].used {
            rewriter.write_function(index)?;
        }
    }
    rewriter.finish()
}

impl<'a> Rewriter<'a> {
    fn new(module: &'a [u32], layout: &'a Layout, bound: u32) -> Self {
        Self {
            module,
            layout,
            known: vec![Known::Nothing; bound as usize],
            owner: vec![0; bound as usize],
            buffers: vec![0; bound as usize],
            functions: Vec::new(),
            bindings: Vec::new(),
            vectors: Vec::new(),
            constants: Vec::new(),
            images: Vec::new(),
            function_types: Vec::new(),
            same: Vec::new(),
            int: 0,
            uint: 0,
            float: 0,
            sampler: 0,
            sampler_pointer: 0,
            entry_point: Vec::new(),
            entry: 0,
            vertex: false,
            position: None,
            frag_coord: 0,
            new_interface: Vec::new(),
            texel_buffers: Vec::new(),
            next_id: bound,
            start: Vec::new(),
            names: Vec::new(),
            decorations: Vec::new(),
            types: Vec::new(),
            late: Vec::new(),
            code: Vec::with_capacity(module.len()),
        }
    }

    fn new_id(&mut self) -> u32 {
        self.next_id += 1;
        self.next_id - 1
    }

    /// The ids that this rewriter hands out itself are all unknown to it, and an impossible id is as well.
    fn known(&self, id: u32) -> Known {
        self.known.get(id as usize).copied().unwrap_or(Known::Nothing)
    }

    fn learn(&mut self, id: u32, known: Known) -> Result<(), ShaderError> {
        *self.known.get_mut(id as usize).ok_or(ShaderError::Broken("an id is out of range"))? = known;
        Ok(())
    }

    fn owner(&self, id: u32) -> u16 {
        self.owner.get(id as usize).copied().unwrap_or(0)
    }

    // First reading

    fn survey(&mut self, instructions: &mut Instructions<'a>) -> Result<(), ShaderError> {
        let mut at = HEADER;
        let mut position_block = None;
        while let Some(instruction) = instructions.next()? {
            let words = instruction.words;
            let start = at;
            at += 1 + words.len();
            if let Some(function) = self.functions.last_mut().filter(|function| function.words.end == 0) {
                match instruction.op {
                    op::FUNCTION_PARAMETER => {
                        function.parameters.push((instruction.word(0)?, instruction.word(1)?));
                    }
                    op::FUNCTION_CALL => {
                        function.calls.push((instruction.word(2)?, start + 4..at));
                    }
                    op::FUNCTION_END => function.words.end = at,
                    _ => {}
                }
                if let Some(id) = instruction.result_in_function() {
                    let owner = self.functions.len() as u16;
                    *self.owner.get_mut(id as usize).ok_or(ShaderError::Broken("an id is out of range"))? = owner;
                }
                if instruction.op == op::FUNCTION_PARAMETER {
                    self.survey_parameter(instruction)?;
                }
                continue;
            }
            match instruction.op {
                op::ENTRY_POINT => {
                    if self.entry != 0 {
                        return Err(ShaderError::Unsupported("more than one entry point"));
                    }
                    self.vertex = instruction.word(0)? == MODEL_VERTEX;
                    self.entry = instruction.word(1)?;
                    self.entry_point = words.to_vec();
                }
                op::DECORATE => match instruction.word(1)? {
                    DECORATION_BINDING => self.bindings.push((instruction.word(0)?, instruction.word(2)?)),
                    DECORATION_BUILT_IN => match instruction.word(2)? {
                        BUILT_IN_POSITION => self.position = Some((instruction.word(0)?, None)),
                        BUILT_IN_FRAG_COORD => self.frag_coord = instruction.word(0)?,
                        _ => {}
                    },
                    _ => {}
                },
                op::MEMBER_DECORATE => {
                    if instruction.word(2)? == DECORATION_BUILT_IN && instruction.word(3)? == BUILT_IN_POSITION {
                        position_block = Some((instruction.word(0)?, instruction.word(1)?));
                    }
                }
                op::TYPE_INT if instruction.word(1)? == 32 => match instruction.word(2)? {
                    0 => self.uint = instruction.word(0)?,
                    _ => self.int = instruction.word(0)?,
                },
                op::TYPE_FLOAT if instruction.word(1)? == 32 => self.float = instruction.word(0)?,
                op::TYPE_VECTOR => {
                    self.vectors.push((instruction.word(1)?, instruction.word(2)?, instruction.word(0)?));
                }
                op::TYPE_SAMPLER => return Err(ShaderError::Unsupported("a sampler without a texture")),
                op::TYPE_IMAGE => self.survey_image(instruction)?,
                op::TYPE_SAMPLED_IMAGE => {
                    let image = instruction.word(1)?;
                    self.learn(instruction.word(0)?, Known::CombinedImage { image })?;
                }
                op::TYPE_POINTER => {
                    let (id, storage, target) = (instruction.word(0)?, instruction.word(1)?, instruction.word(2)?);
                    if storage == STORAGE_UNIFORM_CONSTANT {
                        let known = self.pointer_to(target)?;
                        self.learn(id, known)?;
                    } else if let Some((_, member)) = position_block.filter(|(block, _)| *block == target) {
                        // The type of the variable that holds the position. The variable itself comes later.
                        self.position = Some((id, Some(member)));
                        position_block = None;
                    }
                }
                op::CONSTANT if words.len() == 3 => {
                    self.constants.push((instruction.word(0)?, instruction.word(2)?, instruction.word(1)?));
                }
                op::VARIABLE => {
                    let (pointer, id) = (instruction.word(0)?, instruction.word(1)?);
                    if let Known::PointerType { kind, image } = self.known(pointer) {
                        let sampler = if kind == Kind::Combined { self.new_id() } else { 0 };
                        self.learn(id, Known::Handle { kind, image, sampler })?;
                        if let Some(buffer) = self.buffers.get_mut(id as usize) {
                            *buffer = id;
                        }
                    } else if let Some((id_or_type, Some(member))) = self.position
                        && id_or_type == pointer
                        && instruction.word(2)? == STORAGE_OUTPUT
                    {
                        self.position = Some((id, Some(member)));
                    }
                }
                op::FUNCTION => self.functions.push(Function {
                    id: instruction.word(1)?,
                    words: start..0,
                    parameters: Vec::new(),
                    calls: Vec::new(),
                    used: false,
                }),
                _ => {}
            }
        }
        if self.entry == 0 {
            return Err(ShaderError::Broken("it has no entry point"));
        }
        if self.functions.iter().any(|function| function.words.end == 0) {
            return Err(ShaderError::Broken("a function has no end"));
        }
        Ok(())
    }

    fn survey_image(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let component = match instruction.word(1)? {
            id if id == self.float => Component::Float,
            id if id == self.int => Component::Sint,
            id if id == self.uint => Component::Uint,
            _ => return Err(ShaderError::Unsupported("a texture with unusual numbers")),
        };
        let (dimensions, arrayed, samples) = (instruction.word(2)?, instruction.word(4)?, instruction.word(5)?);
        let sampled = instruction.word(6)? == 1;
        if arrayed != 0 || samples != 0 {
            return Err(ShaderError::Unsupported("a texture with several layers or samples"));
        }
        if instruction.word(3)? == 1 {
            return Err(ShaderError::Unsupported("a texture for shadows"));
        }
        let (kind, cube) = match dimensions {
            DIM_2D if sampled => (Kind::Combined, false),
            DIM_CUBE if sampled => (Kind::Combined, true),
            DIM_BUFFER if sampled => (Kind::Texels, false),
            DIM_SUBPASS => (Kind::Input, false),
            _ => return Err(ShaderError::Unsupported("a texture that isn't a flat picture or a cube")),
        };
        self.learn(instruction.word(0)?, Known::Image { kind, component, cube })
    }

    fn pointer_to(&self, target: u32) -> Result<Known, ShaderError> {
        let image = match self.known(target) {
            Known::CombinedImage { image } => image,
            // Newer compilers don't combine buffers with a sampler that they never use.
            Known::Image { kind: Kind::Texels | Kind::Input, .. } => target,
            _ => return Err(ShaderError::Unsupported("a list of textures or a separate one")),
        };
        match self.known(image) {
            Known::Image { kind, .. } => Ok(Known::PointerType { kind, image }),
            _ => Err(ShaderError::Broken("a texture has no type")),
        }
    }

    fn survey_parameter(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let (kind, id) = (instruction.word(0)?, instruction.word(1)?);
        match self.known(kind) {
            Known::PointerType { kind, image } => {
                let sampler = if kind == Kind::Combined { self.new_id() } else { 0 };
                self.learn(id, Known::Handle { kind, image, sampler })
            }
            Known::Image { .. } | Known::CombinedImage { .. } => {
                Err(ShaderError::Unsupported("a texture that is passed on after loading it"))
            }
            _ => Ok(()),
        }
    }

    fn function_index(&self, id: u32) -> Result<usize, ShaderError> {
        self.functions
            .iter()
            .position(|function| function.id == id)
            .ok_or(ShaderError::Broken("it calls a function that doesn't exist"))
    }

    /// Every shader contains all functions of the files that it includes. Only those that can be reached are kept.
    fn mark_used(&mut self, id: u32) -> Result<(), ShaderError> {
        let mut waiting = vec![self.function_index(id)?];
        while let Some(index) = waiting.pop() {
            if !std::mem::replace(&mut self.functions[index].used, true) {
                for call in 0..self.functions[index].calls.len() {
                    waiting.push(self.function_index(self.functions[index].calls[call].0)?);
                }
            }
        }
        Ok(())
    }

    /// Storage buffers can't be passed to functions, so each parameter that is one has to be the same buffer in
    /// every call. Then the function can use the buffer directly.
    fn find_buffers(&mut self) -> Result<(), ShaderError> {
        loop {
            let mut changed = false;
            for caller in self.functions.iter().filter(|function| function.used) {
                for (callee, arguments) in &caller.calls {
                    let callee = &self.functions[self.function_index(*callee)?];
                    for (&argument, &(_, parameter)) in self.module[arguments.clone()].iter().zip(&callee.parameters) {
                        if !matches!(self.known(parameter), Known::Handle { kind: Kind::Texels, .. }) {
                            continue;
                        }
                        let buffer = self.buffers.get(argument as usize).copied().unwrap_or(0);
                        let known = &mut self.buffers[parameter as usize];
                        if buffer == 0 || *known == buffer {
                            continue;
                        }
                        if *known != 0 {
                            return Err(ShaderError::Unsupported("one function for several texel buffers"));
                        }
                        *known = buffer;
                        changed = true;
                    }
                }
            }
            if !changed {
                return Ok(());
            }
        }
    }

    // Second reading: everything outside of functions

    fn write_globals(&mut self) -> Result<(), ShaderError> {
        let end = self.functions.first().map_or(self.module.len(), |function| function.words.start);
        let mut instructions = Instructions::new(&self.module[..end])?;
        while let Some(instruction) = instructions.next()? {
            let words = instruction.words;
            match instruction.op {
                op::CAPABILITY if [CAPABILITY_INPUT_ATTACHMENT, CAPABILITY_SAMPLED_BUFFER].contains(&words[0]) => {}
                // Notes for people. The names are kept, because tools like RenderDoc show them.
                op::SOURCE..=op::SOURCE_EXTENSION | op::SOURCE_CONTINUED | op::STRING | op::LINE | op::NO_LINE => {}
                op::MODULE_PROCESSED | op::ENTRY_POINT => {}
                op::NAME => {
                    let target = instruction.word(0)?;
                    if self.owner(target) == 0 && !self.is_gone(target) {
                        push(&mut self.names, op::NAME, &[words]);
                    }
                }
                op::MEMBER_NAME => push(&mut self.names, op::MEMBER_NAME, &[words]),
                op::DECORATE | op::DECORATE_ID => self.write_decoration(instruction)?,
                op::MEMBER_DECORATE => push(&mut self.decorations, op::MEMBER_DECORATE, &[words]),
                op::TYPE_IMAGE => self.write_image_type(instruction)?,
                op::TYPE_SAMPLED_IMAGE => {
                    let image = instruction.word(1)?;
                    if !matches!(self.known(image), Known::Image { kind: Kind::Texels, .. }) {
                        let image = self.type_of(image);
                        push(&mut self.types, op::TYPE_SAMPLED_IMAGE, &[&[words[0], image]]);
                    }
                }
                op::TYPE_POINTER => match self.known(instruction.word(0)?) {
                    Known::PointerType { kind: Kind::Texels, .. } => {}
                    Known::PointerType { image, .. } => {
                        let image = self.type_of(image);
                        let words = [words[0], STORAGE_UNIFORM_CONSTANT, image];
                        push(&mut self.types, op::TYPE_POINTER, &[&words]);
                    }
                    _ => push(&mut self.types, op::TYPE_POINTER, &[words]),
                },
                op::TYPE_FUNCTION => self.write_function_type(instruction)?,
                op::VARIABLE => self.write_variable(instruction)?,
                op::EXTENSION..=op::CAPABILITY | op::EXECUTION_MODE_ID => {
                    push(&mut self.start, instruction.op, &[words]);
                }
                _ => push(&mut self.types, instruction.op, &[words]),
            }
        }
        Ok(())
    }

    /// Whether an id isn't in the new module: it belongs to a function that is never called, or it's a parameter for
    /// a texel buffer.
    fn is_gone(&self, id: u32) -> bool {
        match self.owner(id) {
            0 => self.functions.iter().any(|function| function.id == id && !function.used),
            owner => {
                !self.functions[usize::from(owner) - 1].used
                    || matches!(self.known(id), Known::Handle { kind: Kind::Texels, .. })
            }
        }
    }

    fn write_decoration(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let (target, decoration) = (instruction.word(0)?, instruction.word(1)?);
        if self.is_gone(target) {
            return Ok(());
        }
        match decoration {
            DECORATION_DESCRIPTOR_SET | DECORATION_INPUT_ATTACHMENT_INDEX => {}
            DECORATION_BINDING => {
                let binding = instruction.word(2)?;
                let place = self.layout.place(binding).ok_or(ShaderError::UnknownBinding(binding))?;
                self.write_place(target, place.group, place.binding);
                if let Known::Handle { kind: Kind::Combined, sampler, .. } = self.known(target) {
                    self.write_place(sampler, place.group, place.binding + 1);
                }
            }
            _ => push(&mut self.decorations, instruction.op, &[instruction.words]),
        }
        Ok(())
    }

    fn write_place(&mut self, id: u32, group: u32, binding: u32) {
        push(&mut self.decorations, op::DECORATE, &[&[id, DECORATION_DESCRIPTOR_SET, group]]);
        push(&mut self.decorations, op::DECORATE, &[&[id, DECORATION_BINDING, binding]]);
    }

    /// The id under which a type exists in the new module.
    fn type_of(&self, id: u32) -> u32 {
        self.same.iter().find(|(other, _)| *other == id).map_or(id, |(_, first)| *first)
    }

    fn write_image_type(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let id = instruction.word(0)?;
        let mut description = instruction.from(1).to_vec();
        match self.known(id) {
            Known::Image { kind: Kind::Texels, .. } => return Ok(()),
            Known::Image { kind: Kind::Input, .. } => {
                // Flat, without depth comparison, layers or samples, used with a sampler or OpImageFetch, any format.
                description.splice(1.., [DIM_2D, 0, 0, 0, 1, 0]);
            }
            _ => {}
        }
        if let Some((_, first)) = self.images.iter().find(|(other, _)| *other == description) {
            self.same.push((id, *first));
        } else {
            push(&mut self.types, op::TYPE_IMAGE, &[&[id], &description]);
            self.images.push((description, id));
        }
        Ok(())
    }

    /// The type of a pointer to a sampler. It depends on nothing else, so it can be declared at any time.
    fn sampler_pointer(&mut self) -> u32 {
        if self.sampler_pointer == 0 {
            self.sampler = self.new_id();
            self.sampler_pointer = self.new_id();
            push(&mut self.types, op::TYPE_SAMPLER, &[&[self.sampler]]);
            let words = [self.sampler_pointer, STORAGE_UNIFORM_CONSTANT, self.sampler];
            push(&mut self.types, op::TYPE_POINTER, &[&words]);
        }
        self.sampler_pointer
    }

    fn write_function_type(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let id = instruction.word(0)?;
        let mut signature = vec![instruction.word(1)?];
        for &parameter in instruction.from(2) {
            match self.known(parameter) {
                Known::PointerType { kind: Kind::Texels, .. } => {}
                Known::PointerType { kind: Kind::Combined, .. } => {
                    signature.push(parameter);
                    signature.push(self.sampler_pointer());
                }
                _ => signature.push(parameter),
            }
        }
        if let Some((_, first)) = self.function_types.iter().find(|(other, _)| *other == signature) {
            self.same.push((id, *first));
        } else {
            push(&mut self.types, op::TYPE_FUNCTION, &[&[id], &signature]);
            self.function_types.push((signature, id));
        }
        Ok(())
    }

    fn write_variable(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let id = instruction.word(1)?;
        match self.known(id) {
            Known::Handle { kind: Kind::Texels, .. } => self.write_texel_buffer(id)?,
            Known::Handle { kind, sampler, .. } => {
                push(&mut self.types, op::VARIABLE, &[instruction.words]);
                if kind == Kind::Combined {
                    let words = [self.sampler_pointer(), sampler, STORAGE_UNIFORM_CONSTANT];
                    push(&mut self.types, op::VARIABLE, &[&words]);
                    self.new_interface.push(sampler);
                }
            }
            _ => push(&mut self.types, op::VARIABLE, &[instruction.words]),
        }
        Ok(())
    }

    fn write_texel_buffer(&mut self, id: u32) -> Result<(), ShaderError> {
        let binding = self.bindings.iter().find(|(variable, _)| *variable == id).map(|(_, binding)| *binding);
        let binding = binding.ok_or(ShaderError::Broken("a texel buffer has no binding"))?;
        let place = self.layout.place(binding).ok_or(ShaderError::UnknownBinding(binding))?;
        let Resource::TexelBuffer(format) = place.resource else {
            return Err(ShaderError::Broken("a texel buffer isn't one for its pipeline"));
        };
        let single = self.component_type(format.component);
        let (element, stride) = match (format.bytes, format.count) {
            (4, 4) => (self.vector(single, 4), 16),
            (4, 1) | (1 | 2, 1) if format.bytes == 4 || format.component != Component::Float => (single, 4),
            _ => return Err(ShaderError::Unsupported("a texel buffer with an unusual format")),
        };
        let (list, block, pointer, element_pointer) = (self.new_id(), self.new_id(), self.new_id(), self.new_id());
        push(&mut self.late, op::TYPE_RUNTIME_ARRAY, &[&[list, element]]);
        push(&mut self.late, op::TYPE_STRUCT, &[&[block, list]]);
        push(&mut self.late, op::TYPE_POINTER, &[&[pointer, STORAGE_BUFFER, block]]);
        push(&mut self.late, op::TYPE_POINTER, &[&[element_pointer, STORAGE_BUFFER, element]]);
        push(&mut self.late, op::VARIABLE, &[&[pointer, id, STORAGE_BUFFER]]);
        push(&mut self.decorations, op::DECORATE, &[&[list, DECORATION_ARRAY_STRIDE, stride]]);
        push(&mut self.decorations, op::DECORATE, &[&[block, DECORATION_BLOCK]]);
        push(&mut self.decorations, op::MEMBER_DECORATE, &[&[block, 0, DECORATION_OFFSET, 0]]);
        push(&mut self.decorations, op::MEMBER_DECORATE, &[&[block, 0, DECORATION_NON_WRITABLE]]);
        push(&mut self.decorations, op::DECORATE, &[&[id, DECORATION_NON_WRITABLE]]);
        self.texel_buffers.push((id, format, element_pointer));
        Ok(())
    }

    // Types and constants for the new code. They are looked up in the original first.

    fn component_type(&mut self, component: Component) -> u32 {
        let known = match component {
            Component::Uint => self.uint,
            Component::Sint => self.int,
            Component::Float => self.float,
        };
        if known != 0 {
            return known;
        }
        let id = self.new_id();
        match component {
            Component::Uint => {
                push(&mut self.late, op::TYPE_INT, &[&[id, 32, 0]]);
                self.uint = id;
            }
            Component::Sint => {
                push(&mut self.late, op::TYPE_INT, &[&[id, 32, 1]]);
                self.int = id;
            }
            Component::Float => {
                push(&mut self.late, op::TYPE_FLOAT, &[&[id, 32]]);
                self.float = id;
            }
        }
        id
    }

    fn vector(&mut self, component: u32, count: u32) -> u32 {
        if let Some((.., id)) = self.vectors.iter().find(|(of, size, _)| (*of, *size) == (component, count)) {
            return *id;
        }
        let id = self.new_id();
        push(&mut self.late, op::TYPE_VECTOR, &[&[id, component, count]]);
        self.vectors.push((component, count, id));
        id
    }

    /// A constant with these bits.
    fn constant(&mut self, component: Component, bits: u32) -> u32 {
        let kind = self.component_type(component);
        if let Some((.., id)) = self.constants.iter().find(|(of, value, _)| (*of, *value) == (kind, bits)) {
            return *id;
        }
        let id = self.new_id();
        push(&mut self.late, op::CONSTANT, &[&[kind, id, bits]]);
        self.constants.push((kind, bits, id));
        id
    }

    /// The variable with the position of the pixel.
    fn frag_coord(&mut self) -> u32 {
        if self.frag_coord == 0 {
            let float = self.component_type(Component::Float);
            let four = self.vector(float, 4);
            let (pointer, id) = (self.new_id(), self.new_id());
            push(&mut self.late, op::TYPE_POINTER, &[&[pointer, STORAGE_INPUT, four]]);
            push(&mut self.late, op::VARIABLE, &[&[pointer, id, STORAGE_INPUT]]);
            push(&mut self.decorations, op::DECORATE, &[&[id, DECORATION_BUILT_IN, BUILT_IN_FRAG_COORD]]);
            self.new_interface.push(id);
            self.frag_coord = id;
        }
        self.frag_coord
    }

    // Second reading: functions

    fn code(&mut self, op: u16, words: &[u32]) {
        push(&mut self.code, op, &[words]);
    }

    fn write_function(&mut self, index: usize) -> Result<(), ShaderError> {
        let words = self.functions[index].words.clone();
        let is_entry = self.functions[index].id == self.entry;
        // Not a module of its own, but the reader only wants to see the header.
        let mut instructions = Instructions::new(&self.module[..HEADER])?;
        instructions.continue_with(&self.module[words]);
        while let Some(instruction) = instructions.next()? {
            let words = instruction.words;
            match instruction.op {
                op::LINE | op::NO_LINE => {}
                op::FUNCTION => {
                    let kind = self.type_of(instruction.word(3)?);
                    self.code(op::FUNCTION, &[words[0], words[1], words[2], kind]);
                }
                op::FUNCTION_PARAMETER => match self.known(instruction.word(1)?) {
                    Known::Handle { kind: Kind::Texels, .. } => {}
                    Known::Handle { kind: Kind::Combined, sampler, .. } => {
                        self.code(op::FUNCTION_PARAMETER, words);
                        let pointer = self.sampler_pointer();
                        self.code(op::FUNCTION_PARAMETER, &[pointer, sampler]);
                    }
                    _ => self.code(op::FUNCTION_PARAMETER, words),
                },
                op::FUNCTION_CALL => {
                    let mut call = vec![instruction.word(0)?, instruction.word(1)?, instruction.word(2)?];
                    for &argument in instruction.from(3) {
                        match self.known(argument) {
                            Known::Handle { kind: Kind::Texels, .. } => {}
                            Known::Handle { kind: Kind::Combined, sampler, .. } => call.extend([argument, sampler]),
                            _ => call.push(argument),
                        }
                    }
                    self.code(op::FUNCTION_CALL, &call);
                }
                op::LOAD => self.write_load(instruction)?,
                op::IMAGE => {
                    // Taking the texture out of the pair. It was loaded on its own in the first place.
                    let loaded @ Known::Loaded { .. } = self.known(instruction.word(2)?) else {
                        return Err(ShaderError::Unsupported("a texture that wasn't loaded directly"));
                    };
                    self.learn(instruction.word(1)?, loaded)?;
                }
                op::IMAGE_SAMPLE_IMPLICIT_LOD..=op::IMAGE_SAMPLE_PROJ_DREF_EXPLICIT_LOD
                | op::IMAGE_GATHER
                | op::IMAGE_DREF_GATHER
                | op::IMAGE_QUERY_LOD => self.write_sample(instruction)?,
                op::IMAGE_FETCH => self.write_fetch(instruction)?,
                op::IMAGE_READ => self.write_read(instruction)?,
                op::IMAGE_WRITE => return Err(ShaderError::Unsupported("a texture that it writes to")),
                op::IMAGE_QUERY_SIZE_LOD | op::IMAGE_QUERY_SIZE | op::IMAGE_QUERY_LEVELS | op::IMAGE_QUERY_SAMPLES => {
                    let image = self.loaded_image(instruction.word(2)?)?;
                    push(&mut self.code, instruction.op, &[&words[..2], &[image], instruction.from(3)]);
                }
                op::RETURN => {
                    if is_entry && self.vertex {
                        self.write_flip();
                    }
                    self.code(op::RETURN, &[]);
                }
                _ => self.code(instruction.op, words),
            }
        }
        Ok(())
    }

    fn write_load(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let (kind, id, from) = (instruction.word(0)?, instruction.word(1)?, instruction.word(2)?);
        match self.known(from) {
            Known::Handle { kind: Kind::Texels, image, .. } => self.learn(id, Known::Loaded { handle: from, image }),
            Known::Handle { kind: Kind::Combined, image, .. } => {
                let loaded = self.new_id();
                let image = self.type_of(image);
                self.code(op::LOAD, &[image, loaded, from]);
                self.learn(id, Known::Loaded { handle: from, image: loaded })
            }
            Known::Handle { kind: Kind::Input, .. } => {
                let kind = self.type_of(kind);
                self.code(op::LOAD, &[kind, id, from]);
                Ok(())
            }
            _ => {
                self.code(op::LOAD, instruction.words);
                Ok(())
            }
        }
    }

    /// The texture itself, from a value that was loaded with its sampler.
    fn loaded_image(&self, id: u32) -> Result<u32, ShaderError> {
        let Known::Loaded { handle, image } = self.known(id) else {
            return Ok(id);
        };
        match self.known(handle) {
            Known::Handle { kind: Kind::Texels, .. } => Err(ShaderError::Unsupported("the size of a texel buffer")),
            _ => Ok(image),
        }
    }

    /// Anything that needs the sampler. The pair must be made in the same block of code that uses it, so it's made
    /// right here.
    fn write_sample(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let pair = instruction.word(2)?;
        let Known::Loaded { handle, image } = self.known(pair) else {
            return Err(ShaderError::Unsupported("a texture that wasn't loaded directly"));
        };
        let Known::Handle { kind: Kind::Combined, image: image_type, sampler } = self.known(handle) else {
            return Err(ShaderError::Broken("it samples something that isn't a texture"));
        };
        let combined = self.combined_type(image_type)?;
        let (loaded, combination) = (self.new_id(), self.new_id());
        self.code(op::LOAD, &[self.sampler, loaded, sampler]);
        self.code(op::SAMPLED_IMAGE, &[combined, combination, image, loaded]);
        push(&mut self.code, instruction.op, &[&instruction.words[..2], &[combination], instruction.from(3)]);
        Ok(())
    }

    fn combined_type(&self, image: u32) -> Result<u32, ShaderError> {
        self.known
            .iter()
            .position(|known| matches!(known, Known::CombinedImage { image: of } if *of == image))
            .map(|id| id as u32)
            .ok_or(ShaderError::Broken("a texture has no type"))
    }

    /// `texelFetch`: one pixel of a texture, or one texel of a buffer.
    fn write_fetch(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let (kind, id, at) = (instruction.word(0)?, instruction.word(1)?, instruction.word(3)?);
        let Known::Loaded { handle, image } = self.known(instruction.word(2)?) else {
            self.code(op::IMAGE_FETCH, instruction.words);
            return Ok(());
        };
        if !matches!(self.known(handle), Known::Handle { kind: Kind::Texels, .. }) {
            push(&mut self.code, op::IMAGE_FETCH, &[&[kind, id, image], instruction.from(3)]);
            return Ok(());
        }
        let buffer = self.buffers[handle as usize];
        let &(_, format, element_pointer) = self
            .texel_buffers
            .iter()
            .find(|(variable, ..)| *variable == buffer)
            .ok_or(ShaderError::Broken("it reads a texel buffer that doesn't exist"))?;
        self.write_texel(kind, id, buffer, element_pointer, format, at);
        Ok(())
    }

    fn write_texel(&mut self, kind: u32, id: u32, buffer: u32, element_pointer: u32, format: TexelFormat, at: u32) {
        let first_member = self.constant(Component::Uint, 0);
        let uint = self.component_type(Component::Uint);
        let single = self.component_type(format.component);
        // Four numbers of 32 bits are exactly what the result wants.
        if format.count == 4 {
            let pointer = self.new_id();
            self.code(op::ACCESS_CHAIN, &[element_pointer, pointer, buffer, first_member, at]);
            self.code(op::LOAD, &[kind, id, pointer]);
            return;
        }
        // Several small numbers share one of 32 bits.
        let per_word_bits = (4 / format.bytes).trailing_zeros();
        let word_at = if per_word_bits == 0 {
            at
        } else {
            let (shift, word_at) = (self.constant(Component::Uint, per_word_bits), self.new_id());
            self.code(op::SHIFT_RIGHT_LOGICAL, &[uint, word_at, at, shift]);
            word_at
        };
        let (pointer, mut value) = (self.new_id(), self.new_id());
        self.code(op::ACCESS_CHAIN, &[element_pointer, pointer, buffer, first_member, word_at]);
        self.code(op::LOAD, &[single, value, pointer]);
        if per_word_bits != 0 {
            let mask = self.constant(Component::Uint, (1 << per_word_bits) - 1);
            let shift = self.constant(Component::Uint, (format.bytes * 8).trailing_zeros());
            let size = self.constant(Component::Uint, format.bytes * 8);
            let (within, first_bit, part) = (self.new_id(), self.new_id(), self.new_id());
            self.code(op::BITWISE_AND, &[uint, within, at, mask]);
            self.code(op::SHIFT_LEFT_LOGICAL, &[uint, first_bit, within, shift]);
            let extract =
                if format.component == Component::Sint { op::BIT_FIELD_S_EXTRACT } else { op::BIT_FIELD_U_EXTRACT };
            self.code(extract, &[single, part, value, first_bit, size]);
            value = part;
        }
        // What a texel doesn't have is 0, and 1 for alpha.
        let zero = self.constant(format.component, 0);
        let one =
            self.constant(format.component, if format.component == Component::Float { 1f32.to_bits() } else { 1 });
        self.code(op::COMPOSITE_CONSTRUCT, &[kind, id, value, zero, zero, one]);
    }

    /// `subpassLoad`: the pixel of another picture at the position of this one.
    fn write_read(&mut self, instruction: Instruction) -> Result<(), ShaderError> {
        let (kind, id, image, offset) =
            (instruction.word(0)?, instruction.word(1)?, instruction.word(2)?, instruction.word(3)?);
        let frag_coord = self.frag_coord();
        let (float, int) = (self.component_type(Component::Float), self.component_type(Component::Sint));
        let (four, two, two_ints) = (self.vector(float, 4), self.vector(float, 2), self.vector(int, 2));
        let level = self.constant(Component::Sint, 0);
        let (position, flat, whole, at) = (self.new_id(), self.new_id(), self.new_id(), self.new_id());
        self.code(op::LOAD, &[four, position, frag_coord]);
        self.code(op::VECTOR_SHUFFLE, &[two, flat, position, position, 0, 1]);
        self.code(op::CONVERT_F_TO_S, &[two_ints, whole, flat]);
        self.code(op::I_ADD, &[two_ints, at, whole, offset]);
        self.code(op::IMAGE_FETCH, &[kind, id, image, at, IMAGE_OPERAND_LOD, level]);
        Ok(())
    }

    /// Negates the Y of the position at the very end of a vertex shader.
    fn write_flip(&mut self) {
        let Some((variable, member)) = self.position else {
            return;
        };
        let float = self.component_type(Component::Float);
        let y = self.constant(Component::Uint, 1);
        let pointer_type = self.new_id();
        push(&mut self.late, op::TYPE_POINTER, &[&[pointer_type, STORAGE_OUTPUT, float]]);
        let (pointer, before, after) = (self.new_id(), self.new_id(), self.new_id());
        match member {
            Some(member) => {
                let member = self.constant(Component::Uint, member);
                self.code(op::ACCESS_CHAIN, &[pointer_type, pointer, variable, member, y]);
            }
            None => self.code(op::ACCESS_CHAIN, &[pointer_type, pointer, variable, y]),
        }
        self.code(op::LOAD, &[float, before, pointer]);
        self.code(op::F_NEGATE, &[float, after, before]);
        self.code(op::STORE, &[pointer, after]);
    }

    // The end

    fn finish(mut self) -> Result<Shader, ShaderError> {
        // Older modules only list inputs and outputs here.
        if self.module[1] < VERSION_1_4 {
            let frag_coord = self.frag_coord;
            self.new_interface.retain(|id| *id == frag_coord);
        }
        let mut entry_point = Vec::new();
        push(&mut entry_point, op::ENTRY_POINT, &[&self.entry_point, &self.new_interface]);

        // Capabilities, extensions and the memory model come before the entry point, its modes come after it.
        let mut before = Vec::new();
        let mut after = Vec::new();
        let mut instructions = Instructions::new(&self.module[..HEADER])?;
        instructions.continue_with(&self.start);
        while let Some(instruction) = instructions.next()? {
            let section = if instruction.op < op::ENTRY_POINT || instruction.op == op::CAPABILITY {
                &mut before
            } else {
                &mut after
            };
            push(section, instruction.op, &[instruction.words]);
        }

        let mut words = vec![MAGIC, self.module[1], 0, self.next_id, 0];
        for section in
            [&before, &entry_point, &after, &self.names, &self.decorations, &self.types, &self.late, &self.code]
        {
            words.extend_from_slice(section);
        }

        let mut textures = Vec::new();
        for &(id, binding) in &self.bindings {
            if let Known::Handle { kind: Kind::Combined | Kind::Input, image, .. } = self.known(id)
                && let Known::Image { component, cube, .. } = self.known(image)
            {
                textures.push((binding, TextureShape { cube, component }));
            }
        }
        Ok(Shader { words, textures })
    }
}
