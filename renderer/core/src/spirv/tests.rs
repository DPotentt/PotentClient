//! Small shaders, written by hand, for each thing that the rewriter changes. What the results mean is judged by naga.
//! `tests/recorded_pipelines.rs` does the same with the shaders of the game.

use std::collections::HashMap;

use naga::{AddressSpace, Binding, BuiltIn, ImageDimension, Module, TypeInner};

use super::words::{Instructions, MAGIC, op, push};
use super::*;

const RGBA32_UINT: TexelFormat = TexelFormat { component: Component::Uint, bytes: 4, count: 4 };
const R8_SINT: TexelFormat = TexelFormat { component: Component::Sint, bytes: 1, count: 1 };

/// The number of an instruction, and whether its result has a type.
const INSTRUCTIONS: &[(&str, u16, bool)] = &[
    ("Name", op::NAME, false),
    ("Line", op::LINE, false),
    ("String", op::STRING, false),
    ("MemoryModel", 14, false),
    ("EntryPoint", op::ENTRY_POINT, false),
    ("ExecutionMode", 16, false),
    ("Capability", op::CAPABILITY, false),
    ("TypeVoid", 19, false),
    ("TypeInt", op::TYPE_INT, false),
    ("TypeFloat", op::TYPE_FLOAT, false),
    ("TypeVector", op::TYPE_VECTOR, false),
    ("TypeImage", op::TYPE_IMAGE, false),
    ("TypeSampledImage", op::TYPE_SAMPLED_IMAGE, false),
    ("TypeStruct", op::TYPE_STRUCT, false),
    ("TypePointer", op::TYPE_POINTER, false),
    ("TypeFunction", op::TYPE_FUNCTION, false),
    ("Constant", op::CONSTANT, true),
    ("ConstantComposite", 44, true),
    ("Function", op::FUNCTION, true),
    ("FunctionParameter", op::FUNCTION_PARAMETER, true),
    ("FunctionEnd", op::FUNCTION_END, false),
    ("FunctionCall", op::FUNCTION_CALL, true),
    ("Variable", op::VARIABLE, true),
    ("Load", op::LOAD, true),
    ("Store", op::STORE, false),
    ("AccessChain", op::ACCESS_CHAIN, true),
    ("Decorate", op::DECORATE, false),
    ("MemberDecorate", op::MEMBER_DECORATE, false),
    ("SampledImage", op::SAMPLED_IMAGE, true),
    ("ImageSampleImplicitLod", op::IMAGE_SAMPLE_IMPLICIT_LOD, true),
    ("ImageFetch", op::IMAGE_FETCH, true),
    ("ImageRead", op::IMAGE_READ, true),
    ("Image", op::IMAGE, true),
    ("ImageQuerySizeLod", op::IMAGE_QUERY_SIZE_LOD, true),
    ("ConvertUToF", 112, true),
    ("FAdd", 129, true),
    ("Label", op::LABEL, false),
    ("Return", op::RETURN, false),
    ("ReturnValue", 254, false),
];

/// Turns lines like `%sum = FAdd %float %a %b` into SPIR-V.
fn assemble(text: &str) -> Vec<u32> {
    let mut ids = HashMap::new();
    let mut id = |name: &str| {
        let next = ids.len() as u32 + 1;
        *ids.entry(name.to_owned()).or_insert(next)
    };
    let mut body = Vec::new();
    for line in text.lines().map(str::trim).filter(|line| !line.is_empty()) {
        let (result, rest) = match line.split_once(" = ") {
            Some((result, rest)) => (Some(id(result)), rest),
            None => (None, line),
        };
        let mut words = rest.split_whitespace();
        let name = words.next().unwrap();
        let &(_, op, typed) = INSTRUCTIONS.iter().find(|(known, ..)| *known == name).expect(name);
        let mut operands = Vec::new();
        for word in words {
            if word.starts_with('%') {
                operands.push(id(word));
            } else if let Some(text) = word.strip_prefix('"') {
                let mut bytes = text.trim_end_matches('"').as_bytes().to_vec();
                bytes.resize((bytes.len() / 4 + 1) * 4, 0);
                operands.extend(bytes.chunks(4).map(|four| u32::from_le_bytes(four.try_into().unwrap())));
            } else if word.contains('.') {
                operands.push(word.parse::<f32>().unwrap().to_bits());
            } else {
                operands.push(word.parse().unwrap());
            }
        }
        if let Some(result) = result {
            operands.insert(usize::from(typed), result);
        }
        push(&mut body, op, &[&operands]);
    }
    let mut module = vec![MAGIC, 0x0001_0500, 0, ids.len() as u32 + 1, 0];
    module.extend(body);
    module
}

fn understand(words: &[u32]) -> Module {
    let options = naga::front::spv::Options { adjust_coordinate_space: false, ..Default::default() };
    let module = naga::front::spv::Frontend::new(words.iter().copied(), &options).parse().expect("naga reads it");
    let flags = naga::valid::ValidationFlags::all();
    naga::valid::Validator::new(flags, naga::valid::Capabilities::all()).validate(&module).expect("naga accepts it");
    module
}

/// The name, kind and place of everything that a shader gets from outside.
fn resources(module: &Module) -> Vec<(String, &'static str, u32, u32)> {
    let mut found: Vec<_> = module
        .global_variables
        .iter()
        .filter_map(|(_, variable)| {
            let place = variable.binding.as_ref()?;
            let kind = match (&module.types[variable.ty].inner, variable.space) {
                (TypeInner::Image { dim: ImageDimension::Cube, .. }, _) => "cube",
                (TypeInner::Image { .. }, _) => "texture",
                (TypeInner::Sampler { .. }, _) => "sampler",
                (_, AddressSpace::Uniform) => "uniform",
                (_, AddressSpace::Storage { access }) if access == naga::StorageAccess::LOAD => "storage",
                _ => "something else",
            };
            Some((variable.name.clone().unwrap_or_default(), kind, place.group, place.binding))
        })
        .collect();
    found.sort_by_key(|(.., group, binding)| (*group, *binding));
    found
}

fn found(name: &str, kind: &'static str, group: u32, binding: u32) -> (String, &'static str, u32, u32) {
    (name.to_owned(), kind, group, binding)
}

/// A picture that is sampled in a function, with `texelFetch` and `textureSize` as well. The function `unused` is in
/// the file but never called.
const PICTURES: &str = r#"
    Capability 1
    Capability 50
    MemoryModel 0 1
    EntryPoint 4 %main "main" %uv %color %first %second
    ExecutionMode %main 7
    %file = String "someone's/file.fsh"
    Name %first "First"
    Name %second "Second"
    Name %unused "unused"
    Name %forgotten "forgotten"
    Decorate %uv 30 0
    Decorate %color 30 0
    Decorate %first 34 0
    Decorate %first 33 3
    Decorate %second 34 0
    Decorate %second 33 1
    Decorate %forgotten 0
    %void = TypeVoid
    %plain = TypeFunction %void
    %float = TypeFloat 32
    %int = TypeInt 32 1
    %vec2 = TypeVector %float 2
    %vec4 = TypeVector %float 4
    %ivec2 = TypeVector %int 2
    %image = TypeImage %float 1 0 0 0 1 0
    %pair = TypeSampledImage %image
    %pair_pointer = TypePointer 0 %pair
    %uv_pointer = TypePointer 1 %vec2
    %color_pointer = TypePointer 3 %vec4
    %sampling = TypeFunction %vec4 %pair_pointer %uv_pointer
    %first = Variable %pair_pointer 0
    %second = Variable %pair_pointer 0
    %uv = Variable %uv_pointer 1
    %color = Variable %color_pointer 3
    %zero = Constant %int 0
    %corner = ConstantComposite %ivec2 %zero %zero
    %main = Function %void 0 %plain
    %start = Label
    Line %file 10 1
    %a = FunctionCall %vec4 %sample %first %uv
    %b = FunctionCall %vec4 %sample %second %uv
    %loaded = Load %pair %second
    %alone = Image %image %loaded
    %c = ImageFetch %vec4 %alone %corner 2 %zero
    %again = Load %pair %first
    %also_alone = Image %image %again
    %size = ImageQuerySizeLod %ivec2 %also_alone %zero
    %ab = FAdd %vec4 %a %b
    %abc = FAdd %vec4 %ab %c
    Store %color %abc
    Return
    FunctionEnd
    %sample = Function %vec4 0 %sampling
    %texture = FunctionParameter %pair_pointer
    %where = FunctionParameter %uv_pointer
    %sample_start = Label
    %here = Load %pair %texture
    %at = Load %vec2 %where
    %result = ImageSampleImplicitLod %vec4 %here %at
    ReturnValue %result
    FunctionEnd
    %unused = Function %vec4 0 %sampling
    %forgotten = FunctionParameter %pair_pointer
    %unused_where = FunctionParameter %uv_pointer
    %unused_start = Label
    %unused_here = Load %pair %forgotten
    %unused_at = Load %vec2 %unused_where
    %unused_result = ImageSampleImplicitLod %vec4 %unused_here %unused_at
    ReturnValue %unused_result
    FunctionEnd
"#;

#[test]
fn textures_are_separated_from_their_samplers() {
    let layout = Layout::new([(0, Resource::UniformBuffer), (1, Resource::Texture), (3, Resource::Texture)]);
    let shader = rewrite(&assemble(PICTURES), &layout).unwrap();
    let module = understand(&shader.words);
    assert_eq!(
        resources(&module),
        [
            found("Second", "texture", TEXTURES, 0),
            found("", "sampler", TEXTURES, 1),
            found("First", "texture", TEXTURES, 2),
            found("", "sampler", TEXTURES, 3),
        ]
    );
    let flat = TextureShape { cube: false, component: Component::Float };
    assert_eq!(shader.textures, [(3, flat), (1, flat)]);
    let functions: Vec<_> = module.functions.iter().filter_map(|(_, function)| function.name.as_deref()).collect();
    assert!(!functions.contains(&"unused"), "{functions:?}");
}

/// A vertex shader that reads a texel buffer through two functions, and writes a position.
fn texels(sampled: &str, component: &str, vector: &str) -> Vec<u32> {
    let text = r#"
        Capability 1
        Capability 46
        MemoryModel 0 1
        EntryPoint 0 %main "main" %index %output %numbers
        Name %numbers "Numbers"
        Decorate %index 11 42
        Decorate %numbers 34 0
        Decorate %numbers 33 2
        Decorate %block 2
        MemberDecorate %block 0 11 0
        MemberDecorate %block 1 11 1
        %void = TypeVoid
        %plain = TypeFunction %void
        %float = TypeFloat 32
        %int = TypeInt 32 1
        %uint = TypeInt 32 0
        %vec4 = TypeVector %float 4
        %numbers4 = TypeVector %COMPONENT 4
        %image = TypeImage %COMPONENT 5 0 0 0 1 0
        SAMPLED
        %pointer = TypePointer 0 %KIND
        %index_pointer = TypePointer 1 %int
        %block = TypeStruct %vec4 %float
        %block_pointer = TypePointer 3 %block
        %position_pointer = TypePointer 3 %vec4
        %reading = TypeFunction %numbers4 %pointer %int
        %numbers = Variable %pointer 0
        %index = Variable %index_pointer 1
        %output = Variable %block_pointer 3
        %zero = Constant %int 0
        %main = Function %void 0 %plain
        %start = Label
        %i = Load %int %index
        %got = FunctionCall %numbers4 %outer %numbers %i
        %position = VECTOR %vec4 %got
        %target = AccessChain %position_pointer %output %zero
        Store %target %position
        Return
        FunctionEnd
        %outer = Function %numbers4 0 %reading
        %outer_buffer = FunctionParameter %pointer
        %outer_i = FunctionParameter %int
        %outer_start = Label
        %passed = FunctionCall %numbers4 %inner %outer_buffer %outer_i
        ReturnValue %passed
        FunctionEnd
        %inner = Function %numbers4 0 %reading
        %buffer = FunctionParameter %pointer
        %inner_i = FunctionParameter %int
        %inner_start = Label
        %loaded = Load %KIND %buffer
        IMAGE
        %texel = ImageFetch %numbers4 %FETCHED %inner_i
        ReturnValue %texel
        FunctionEnd
    "#;
    // Older compilers combine buffers with a sampler, although there is none.
    let combined = sampled == "combined";
    assemble(
        &text
            .replace("SAMPLED", if combined { "%pair = TypeSampledImage %image" } else { "" })
            .replace("%KIND", if combined { "%pair" } else { "%image" })
            .replace("IMAGE", if combined { "%alone = Image %image %loaded" } else { "" })
            .replace("%FETCHED", if combined { "%alone" } else { "%loaded" })
            .replace("%COMPONENT", component)
            .replace("VECTOR", vector),
    )
}

#[test]
fn texel_buffers_become_storage_buffers() {
    for (kind, component, format) in [("combined", "%uint", RGBA32_UINT), ("alone", "%uint", RGBA32_UINT)] {
        let layout = Layout::new([(0, Resource::UniformBuffer), (2, Resource::TexelBuffer(format))]);
        let shader = rewrite(&texels(kind, component, "ConvertUToF"), &layout).unwrap();
        let module = understand(&shader.words);
        assert_eq!(resources(&module), [found("Numbers", "storage", BUFFERS, 1)]);
        assert_eq!(shader.textures, []);
    }
}

#[test]
fn small_texels_are_cut_out_of_bigger_numbers() {
    let layout = Layout::new([(2, Resource::TexelBuffer(R8_SINT))]);
    let shader = rewrite(&texels("combined", "%int", "ConvertUToF").clone(), &layout).unwrap();
    let mut operations = Vec::new();
    let mut instructions = Instructions::new(&shader.words).unwrap();
    while let Some(instruction) = instructions.next().unwrap() {
        operations.push(instruction.op);
    }
    for needed in [op::SHIFT_RIGHT_LOGICAL, op::BITWISE_AND, op::SHIFT_LEFT_LOGICAL, op::BIT_FIELD_S_EXTRACT] {
        assert_eq!(operations.iter().filter(|op| **op == needed).count(), 1, "{needed}");
    }
    let unusual = TexelFormat { component: Component::Float, bytes: 1, count: 1 };
    let layout = Layout::new([(2, Resource::TexelBuffer(unusual))]);
    let problem = rewrite(&texels("combined", "%float", "FAdd"), &layout).unwrap_err();
    assert_eq!(problem, ShaderError::Unsupported("a texel buffer with an unusual format"));
}

#[test]
fn the_y_of_the_position_is_negated_at_the_end() {
    let layout = Layout::new([(2, Resource::TexelBuffer(RGBA32_UINT))]);
    let shader = rewrite(&texels("combined", "%uint", "ConvertUToF"), &layout).unwrap();
    let mut instructions = Instructions::new(&shader.words).unwrap();
    let mut entry = Vec::new();
    while let Some(instruction) = instructions.next().unwrap() {
        entry.push(instruction.op);
        if instruction.op == op::FUNCTION_END {
            break;
        }
    }
    let end = [op::STORE, op::ACCESS_CHAIN, op::LOAD, op::F_NEGATE, op::STORE, op::RETURN, op::FUNCTION_END];
    assert!(entry.ends_with(&end), "{entry:?}");
}

const SUBPASS: &str = r#"
    Capability 1
    Capability 40
    MemoryModel 0 1
    EntryPoint 4 %main "main" %color %before
    ExecutionMode %main 7
    Name %before "Before"
    Decorate %color 30 0
    Decorate %before 34 0
    Decorate %before 33 0
    Decorate %before 43 1
    %void = TypeVoid
    %plain = TypeFunction %void
    %float = TypeFloat 32
    %int = TypeInt 32 1
    %vec4 = TypeVector %float 4
    %ivec2 = TypeVector %int 2
    %image = TypeImage %float 6 0 0 0 2 0
    %pointer = TypePointer 0 %image
    %color_pointer = TypePointer 3 %vec4
    %before = Variable %pointer 0
    %color = Variable %color_pointer 3
    %zero = Constant %int 0
    %here = ConstantComposite %ivec2 %zero %zero
    %main = Function %void 0 %plain
    %start = Label
    %loaded = Load %image %before
    %pixel = ImageRead %vec4 %loaded %here
    Store %color %pixel
    Return
    FunctionEnd
"#;

#[test]
fn input_attachments_are_read_at_the_position_of_the_pixel() {
    let shader = rewrite(&assemble(SUBPASS), &Layout::new([(0, Resource::InputAttachment)])).unwrap();
    let module = understand(&shader.words);
    assert_eq!(resources(&module), [found("Before", "texture", TEXTURES, 0)]);
    let inputs: Vec<_> = module.entry_points[0].function.arguments.iter().map(|input| &input.binding).collect();
    assert!(matches!(inputs[..], [Some(Binding::BuiltIn(BuiltIn::Position { .. }))]), "{inputs:?}");
}

#[test]
fn a_binding_that_the_pipeline_does_not_have_is_an_error() {
    let problem = rewrite(&assemble(PICTURES), &Layout::new([(1, Resource::Texture)])).unwrap_err();
    assert_eq!(problem, ShaderError::UnknownBinding(3));
    let problem = rewrite(&texels("combined", "%uint", "ConvertUToF"), &Layout::new([(2, Resource::Texture)]));
    assert_eq!(problem.unwrap_err(), ShaderError::Broken("a texel buffer isn't one for its pipeline"));
}

#[test]
fn a_damaged_shader_never_stops_the_program() {
    let layout = Layout::new([
        (0, Resource::InputAttachment),
        (1, Resource::Texture),
        (2, Resource::TexelBuffer(R8_SINT)),
        (3, Resource::Texture),
    ]);
    // Numbers that look random but are the same every time.
    let mut state = 1u32;
    let mut random = || {
        state = state.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        state >> 8
    };
    for whole in [assemble(PICTURES), assemble(SUBPASS), texels("combined", "%int", "ConvertUToF")] {
        for length in 0..whole.len() {
            let _ = rewrite(&whole[..length], &layout);
        }
        for _ in 0..20_000 {
            let mut damaged = whole.clone();
            for _ in 0..1 + random() % 3 {
                let at = random() as usize % damaged.len();
                damaged[at] = match random() % 4 {
                    0 => random() % 80,
                    1 => damaged[at] ^ 1 << (random() % 32),
                    2 => u32::MAX,
                    _ => damaged[random() as usize % whole.len()],
                };
            }
            let _ = rewrite(&damaged, &layout);
        }
    }
}
