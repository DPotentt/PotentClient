//! Lets the graphics card of this computer do small things, and looks at the results.
//!
//! Without a graphics card that the renderer can use, these tests do nothing.

use std::sync::Arc;
use std::time::Duration;

use naga::back::spv;
use naga::valid::{Capabilities, ValidationFlags, Validator};
use potent_renderer::commands::Command;
use potent_renderer::constants::{
    BLEND_FACTORS, BLEND_OPERATIONS, COMPARISONS, FORMATS, INDEX_TYPES, Named, POLYGON_MODES, SHADER_TYPES, TOPOLOGIES,
    UNIFORM_TYPES,
};
use potent_renderer::gpu::Options;
use potent_renderer::handles::Handle;
use potent_renderer::messages::Messages;
use potent_renderer::queries::Queries;
use potent_renderer::renderer::Renderer;
use potent_renderer::resources::{Buffer, Texture, TextureSize, View, buffer_usage, texture_usage};

/// The commands of one submission, written like the client mod does it.
#[derive(Default)]
struct Commands(Vec<u32>);

/// One operand of a command.
enum Word {
    Number(u32),
    Long(u64),
    Decimal(f32),
}

macro_rules! words {
    ($($word:expr),* $(,)?) => { [$(Word::from($word)),*] };
}

impl From<u32> for Word {
    fn from(number: u32) -> Self {
        Self::Number(number)
    }
}

/// Numbers without a type are this.
impl From<i32> for Word {
    fn from(number: i32) -> Self {
        Self::Number(number as u32)
    }
}

impl From<u64> for Word {
    fn from(number: u64) -> Self {
        Self::Long(number)
    }
}

impl From<f32> for Word {
    fn from(number: f32) -> Self {
        Self::Decimal(number)
    }
}

impl<T> From<Handle<T>> for Word {
    fn from(handle: Handle<T>) -> Self {
        Self::Long(handle.bits())
    }
}

impl Commands {
    fn add(mut self, command: Command, words: impl IntoIterator<Item = Word>) -> Self {
        let start = self.0.len();
        self.0.push(0);
        for word in words {
            match word {
                Word::Number(number) => self.0.push(number),
                Word::Long(number) => self.0.extend([number as u32, (number >> 32) as u32]),
                Word::Decimal(number) => self.0.push(number.to_bits()),
            }
        }
        self.0[start] = command as u32 | ((self.0.len() - start - 1) as u32) << 8;
        self
    }
}

fn place<T>(constants: &[Named<T>], name: &str) -> u32 {
    constants.iter().position(|(known, _)| *known == name).expect(name) as u32
}

const LOAD: u32 = 1;
const STORE: u32 = 2;
const CLEAR: u32 = 4;
const NONE: u32 = u32::MAX;

struct Test {
    renderer: Renderer,
    messages: Arc<Messages>,
}

impl Test {
    fn new() -> Option<Self> {
        Self::with(Options { eager: true, ..Options::default() })
    }

    fn with(options: Options) -> Option<Self> {
        let messages = Arc::new(Messages::default());
        match Renderer::open(options, messages.clone()) {
            Ok(renderer) => Some(Self { renderer, messages }),
            Err(error) => {
                eprintln!("Nothing was tested: {error}");
                None
            }
        }
    }

    fn buffer(&self, usage: u32, size: u64) -> Handle<Buffer> {
        self.renderer.with_tables(|gpu, tables| tables.buffers.insert(Buffer::new(gpu, usage, size, "").unwrap()))
    }

    /// A buffer that the processor wrote these bytes to.
    fn with_bytes(&self, usage: u32, bytes: &[u8]) -> Handle<Buffer> {
        let handle = self.buffer(usage | buffer_usage::MAP_WRITE, bytes.len() as u64);
        self.renderer.with_tables(|_, tables| {
            let memory = tables.buffers.get(handle).unwrap().memory.unwrap();
            // SAFETY: The buffer has this size, and the graphics card doesn't know it yet.
            unsafe { memory.as_ptr().copy_from_nonoverlapping(bytes.as_ptr(), bytes.len()) };
        });
        handle
    }

    fn read(&self, handle: Handle<Buffer>) -> Vec<u8> {
        self.renderer.wait(u64::MAX, Duration::from_secs(5));
        self.renderer.with_tables(|_, tables| {
            let buffer = tables.buffers.get(handle).unwrap();
            // SAFETY: The graphics card is done, and the buffer has this size.
            unsafe { std::slice::from_raw_parts(buffer.memory.unwrap().as_ptr(), buffer.size as usize) }.to_vec()
        })
    }

    fn texture(&self, format: &str, usage: u32, (width, height): (u32, u32)) -> (Handle<Texture>, Handle<View>) {
        self.renderer.with_tables(|gpu, tables| {
            let size = TextureSize { width, height, layers: 1, mips: 1 };
            let texture = Texture::new(gpu, usage, place(&FORMATS, format), size, "").unwrap();
            let view = tables.views.insert(View::new(gpu, &texture, 0, 1).unwrap());
            (tables.textures.insert(texture), view)
        })
    }

    fn picture(&self, size: (u32, u32)) -> (Handle<Texture>, Handle<View>) {
        let usage = texture_usage::COPY_DST | texture_usage::COPY_SRC | texture_usage::RENDER_ATTACHMENT;
        self.texture("RGBA8_UNORM", usage, size)
    }

    /// Fails if there is anything to complain about.
    fn submit(&self, commands: Commands) {
        self.renderer.submit(&commands.0).unwrap();
        // How much of the world is missing is told every few seconds, so it only comes on a slow computer. The tests ask for
        // the number instead.
        let mut texts = std::iter::from_fn(|| self.messages.next())
            .filter(|(_, text)| !text.starts_with("Hidden parts of the world"))
            .peekable();
        assert!(texts.peek().is_none(), "{:#?}", texts.collect::<Vec<_>>());
    }

    /// All bytes of a picture after these commands.
    fn pixels(&self, commands: Commands, (texture, (width, height)): (Handle<Texture>, (u32, u32))) -> Vec<u8> {
        let target = self.buffer(buffer_usage::MAP_READ, u64::from(width * height * 4));
        let copy = words![texture, 0, 0, 0, width, height, target, 0u64];
        self.submit(commands.add(Command::CopyTextureToBuffer, copy));
        self.read(target)
    }

    /// This many draws from the lists for the world.
    fn chosen(&self, draws: usize) -> Vec<[u32; 5]> {
        let target = self.buffer(buffer_usage::MAP_READ, draws as u64 * 20);
        let raw = self.renderer.with_tables(|_, tables| tables.buffers.get(target).unwrap().raw.clone());
        let mut encoder = self.renderer.gpu.device.create_command_encoder(&Default::default());
        encoder.copy_buffer_to_buffer(&self.renderer.chosen_draws().unwrap(), 0, &raw, 0, raw.size());
        self.renderer.gpu.queue.submit([encoder.finish()]);
        self.renderer.gpu.device.poll(wgpu::PollType::wait_indefinitely()).unwrap();
        let bytes = self.read(target);
        let words: Vec<u32> = bytes.as_chunks().0.iter().map(|word| u32::from_ne_bytes(*word)).collect();
        words.as_chunks().0.to_vec()
    }

    /// The first byte of each pixel, row by row. The first row is the lowest one.
    fn reds(&self, commands: Commands, (texture, (width, height)): (Handle<Texture>, (u32, u32))) -> Vec<Vec<u8>> {
        let bytes = self.pixels(commands, (texture, (width, height)));
        bytes.chunks(width as usize * 4).map(|row| row.chunks(4).map(|pixel| pixel[0]).collect()).collect()
    }
}

/// The operands of a pass with one subpass.
fn pass(
    [x, y, width, height]: [u32; 4],
    color: (Handle<View>, u32, f32),
    depth: Option<(Handle<View>, u32, f32)>,
) -> Vec<Word> {
    let mut words = Vec::from(words![x, y, width, height, 1 + u32::from(depth.is_some())]);
    let (view, contents, red) = color;
    words.extend(words![view, contents, red, 0.0, 0.0, 1.0, 0.0, 0]);
    if let Some((view, contents, value)) = depth {
        words.extend(words![view, contents, 0.0, 0.0, 0.0, 0.0, value, 0]);
    }
    words.extend(words![1, 0, 1, 0, if depth.is_some() { 1 } else { NONE }, 0]);
    words
}

/// Writes a pipeline like `PipelineWriter.java`.
struct PipelineText {
    vertex: &'static str,
    fragment: &'static str,
    topology: &'static str,
    cull: bool,
    /// The game's bindings with uniform buffers.
    uniforms: Vec<u32>,
    depth: Option<&'static str>,
    works_without_depth: bool,
    adds: bool,
}

impl PipelineText {
    fn compile(text: &str, stage: naga::ShaderStage) -> Vec<u8> {
        let module = naga::front::wgsl::parse_str(text).unwrap();
        let info = Validator::new(ValidationFlags::all(), Capabilities::all()).validate(&module).unwrap();
        let options = spv::Options { flags: spv::WriterFlags::empty(), ..Default::default() };
        let entry = spv::PipelineOptions { shader_stage: stage, entry_point: "main".to_owned() };
        let words = spv::write_vec(&module, &info, &options, Some(&entry)).unwrap();
        words.into_iter().flat_map(u32::to_ne_bytes).collect()
    }

    fn write(&self) -> Vec<u8> {
        let mut data = Vec::new();
        let mut number = |number: u32| data.extend(number.to_ne_bytes());
        let blob = |number: &mut dyn FnMut(u32), bytes: &[u8]| {
            number(bytes.len() as u32);
            for four in bytes.chunks(4) {
                let mut whole = [0; 4];
                whole[..four.len()].copy_from_slice(four);
                number(u32::from_ne_bytes(whole));
            }
        };
        number(2);
        blob(&mut number, b"test");
        number(2);
        let vertex = Self::compile(self.vertex, naga::ShaderStage::Vertex);
        let fragment = Self::compile(self.fragment, naga::ShaderStage::Fragment);
        for (kind, code) in [("VERTEX", vertex), ("FRAGMENT", fragment)] {
            number(place(&SHADER_TYPES, kind));
            blob(&mut number, b"test");
            blob(&mut number, b"main");
            blob(&mut number, &code);
        }
        // No vertex buffers and attributes.
        number(0);
        number(0);
        number(self.uniforms.len() as u32);
        for binding in &self.uniforms {
            number(*binding);
            number(place(&UNIFORM_TYPES, "UNIFORM_BUFFER"));
            number(NONE);
            blob(&mut number, b"uniform");
        }
        number(0);
        number(self.depth.is_some().into());
        if self.depth.is_some() {
            number(place(&COMPARISONS, "GREATER_THAN_OR_EQUAL"));
            number(1);
            number(0);
            number(0);
            number(0);
        }
        number(place(&POLYGON_MODES, "FILL"));
        number(self.cull.into());
        number(place(&TOPOLOGIES, self.topology));
        number(1);
        number(1);
        number(15);
        number(self.adds.into());
        if self.adds {
            for _ in 0..2 {
                number(place(&BLEND_FACTORS, "ONE"));
                number(place(&BLEND_FACTORS, "ONE"));
                number(place(&BLEND_OPERATIONS, "ADD"));
            }
        }
        number(1);
        number(place(&FORMATS, "RGBA8_UNORM"));
        number(self.depth.map_or(NONE, |format| place(&FORMATS, format)));
        number(self.works_without_depth.into());
        data
    }
}

#[test]
fn buffers_are_copied_to_the_byte() {
    let Some(test) = Test::new() else { return };
    let bytes: Vec<u8> = (0..1000u32).map(|number| (number * 7 % 251) as u8).collect();
    let source = test.with_bytes(0, &bytes);
    // Every way that a copy can lie across groups of four bytes, short and long.
    for (from, to, count) in
        [(0u64, 0u64, 1000u64), (0, 0, 6), (4, 8, 7), (1, 0, 5), (3, 2, 600), (0, 1, 1), (8, 12, 988), (5, 5, 0)]
    {
        let target = test.buffer(buffer_usage::MAP_READ, 1000);
        let blank = test.with_bytes(0, &[255; 1000]);
        test.submit(
            Commands::default()
                .add(Command::CopyBuffer, words![blank, 0u64, target, 0u64, 1000u64])
                .add(Command::CopyBuffer, words![source, from, target, to, count]),
        );
        let mut expected = vec![255; 1000];
        expected[to as usize..(to + count) as usize].copy_from_slice(&bytes[from as usize..(from + count) as usize]);
        assert!(test.read(target) == expected, "{count} bytes from {from} to {to}");
    }
}

#[test]
fn buffers_are_filled_before_everything_else() {
    let Some(test) = Test::new() else { return };
    let (first, second) = (test.with_bytes(0, &[1; 8]), test.with_bytes(0, &[2; 4]));
    let target = test.buffer(buffer_usage::MAP_READ, 8);
    test.submit(
        Commands::default()
            .add(Command::CopyBuffer, words![second, 0u64, target, 0u64, 4u64])
            .add(Command::FillBuffer, words![first, 0u64, target, 0u64, 8u64]),
    );
    assert_eq!(test.read(target), [2, 2, 2, 2, 1, 1, 1, 1]);
}

#[test]
fn pictures_are_copied_and_cleared() {
    let Some(test) = Test::new() else { return };
    let size = (5, 3);
    let (texture, _) = test.picture(size);
    let (other, _) = test.picture(size);
    // A picture that is 7 pixels wide, of which the part from (2, 1) is copied.
    let bytes: Vec<u8> = (0..7 * 4).flat_map(|pixel| [pixel, 0, 0, 255]).collect();
    let source = test.with_bytes(0, &bytes);
    let commands = Commands::default()
        .add(Command::ClearColor, words![texture, 1.0, 0.0, 0.0, 1.0])
        .add(Command::CopyBufferToTexture, words![source, (7 + 2) * 4u64, 7, texture, 0, 0, 1, 1, 3, 2])
        .add(Command::ClearColor, words![other, 0.0, 0.0, 0.0, 1.0])
        .add(Command::CopyTexture, words![texture, other, 0, 0, 0, 1, 0, 4, 3]);
    let rows = test.reds(commands, (other, size));
    assert_eq!(rows, [[255, 255, 255, 255, 0], [9, 10, 11, 255, 0], [16, 17, 18, 255, 0]]);
}

/// Covers everything below a line from the upper left to the lower right corner, with Y upwards as in OpenGL.
const TRIANGLE: &str = "
    @vertex fn main(@builtin(vertex_index) index: u32) -> @builtin(position) vec4f {
        let corners = array(vec2f(-1.0, -1.0), vec2f(1.0, -1.0), vec2f(-1.0, 1.0));
        return vec4f(corners[index], 0.5, 1.0);
    }
";

/// The corners of a square, one after the other. A fan makes two triangles out of four of them. The first vertex
/// moves the square to the right.
const SQUARE: &str = "
    @vertex fn main(@builtin(vertex_index) index: u32) -> @builtin(position) vec4f {
        let corners = array(vec2f(-1.0, -1.0), vec2f(-0.5, -1.0), vec2f(-0.5, 1.0), vec2f(-1.0, 1.0));
        return vec4f(corners[index % 4] + vec2f(f32(index / 4) * 0.5, 0.0), 0.5, 1.0);
    }
";

const ONE_COLOR: &str = "
    @group(0) @binding(0) var<uniform> color: vec4f;
    @fragment fn main() -> @location(0) vec4f { return color; }
";

fn one_color(vertex: &'static str) -> PipelineText {
    let (topology, uniforms) = ("TRIANGLES", vec![0]);
    PipelineText {
        vertex,
        fragment: ONE_COLOR,
        topology,
        cull: true,
        uniforms,
        depth: None,
        works_without_depth: false,
        adds: false,
    }
}

/// A buffer with a red of 20/255, 40/255 and so on, each at the next possible position. Returns the steps, too.
fn reds(test: &Test) -> (Handle<Buffer>, u64) {
    let step = test.renderer.gpu.limits.min_uniform_buffer_offset_alignment.max(16) as usize;
    let mut bytes = vec![0; step * 8];
    for (number, color) in bytes.chunks_mut(step).enumerate() {
        color[..4].copy_from_slice(&((number + 1) as f32 * 20.0 / 255.0).to_ne_bytes());
    }
    (test.with_bytes(buffer_usage::UNIFORM, &bytes), step as u64)
}

#[test]
fn drawing_has_the_directions_of_opengl() {
    let Some(test) = Test::new() else { return };
    let size = (4, 4);
    let (texture, view) = test.picture(size);
    let (colors, step) = reds(&test);
    let pipeline = test.renderer.create_pipeline(&one_color(TRIANGLE).write()).unwrap();
    let start = |contents| {
        Commands::default()
            .add(Command::BeginPass, pass([0, 0, 4, 4], (view, contents, 0.0), None))
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, step, 16u64])
    };
    let whole = start(CLEAR | STORE).add(Command::Draw, words![3, 1, 0, 0]).add(Command::EndPass, []);
    // The first row is the lowest one, and that is the longest one of the triangle.
    let expected = [[40, 40, 40, 40], [40, 40, 40, 0], [40, 40, 0, 0], [40, 0, 0, 0]];
    let rows = test.reds(whole, (texture, size));
    // The pixels on the long side belong to it or not, as the graphics card likes.
    for (y, (row, expected)) in rows.iter().zip(expected).enumerate() {
        for (x, (red, expected)) in row.iter().zip(expected).enumerate() {
            assert!(*red == expected || x + y == 3, "{x}, {y}: {rows:?}");
        }
    }

    // Only a part of it, and then the whole picture squeezed into the upper right corner.
    let parts = start(LOAD | STORE)
        .add(Command::SetBuffer, words![0, colors, step * 2, 16u64])
        .add(Command::SetScissor, words![1, 0, 2, 1])
        .add(Command::Draw, words![3, 1, 0, 0])
        .add(Command::ResetScissor, [])
        .add(Command::SetViewport, words![2, 2, 2, 2])
        .add(Command::SetBuffer, words![0, colors, step * 3, 16u64])
        .add(Command::Draw, words![3, 1, 0, 0])
        .add(Command::EndPass, []);
    let rows = test.reds(parts, (texture, size));
    assert_eq!(rows[0], [40, 60, 60, rows[0][3]]);
    assert_eq!((rows[2][2], rows[3][3]), (80, 0), "{rows:?}");

    // Seen from behind, it isn't drawn.
    let behind = TRIANGLE.replace("corners[index]", "corners[2 - index]");
    let pipeline = test.renderer.create_pipeline(&one_color(behind.leak()).write()).unwrap();
    let hidden = Commands::default()
        .add(Command::BeginPass, pass([0, 0, 4, 4], (view, CLEAR | STORE, 1.0), None))
        .add(Command::SetPipeline, words![pipeline])
        .add(Command::SetBuffer, words![0, colors, 0u64, 16u64])
        .add(Command::Draw, words![3, 1, 0, 0])
        .add(Command::EndPass, []);
    assert_eq!(test.reds(hidden, (texture, size)), [[255; 4]; 4]);
}

#[test]
fn fans_are_drawn_as_triangles() {
    let Some(test) = Test::new() else { return };
    let size = (4, 2);
    let (texture, view) = test.picture(size);
    let (colors, _) = reds(&test);
    let fan = PipelineText { topology: "TRIANGLE_FAN", adds: true, ..one_color(SQUARE) };
    let pipeline = test.renderer.create_pipeline(&fan.write()).unwrap();
    // One square twice, then two others with one command. Every pixel is drawn exactly once each time.
    let commands = Commands::default()
        .add(Command::BeginPass, pass([0, 0, 4, 2], (view, CLEAR | STORE, 0.0), None))
        .add(Command::SetPipeline, words![pipeline])
        .add(Command::SetBuffer, words![0, colors, 0u64, 16u64])
        .add(Command::Draw, words![4, 2, 0, 0])
        .add(Command::MultiDraw, words![1, 0, 4, 4, 12, 4])
        .add(Command::EndPass, []);
    assert_eq!(test.reds(commands, (texture, size)), [[40, 20, 0, 20]; 2]);
}

#[test]
fn strips_can_have_both_kinds_of_indices() {
    let Some(test) = Test::new() else { return };
    let size = (4, 2);
    let (texture, view) = test.picture(size);
    let (colors, step) = reds(&test);
    let strip = PipelineText { topology: "TRIANGLE_STRIP", adds: true, ..one_color(SQUARE) };
    let pipeline = test.renderer.create_pipeline(&strip.write()).unwrap();
    // The square on the left with short indices, the next one with long indices, and both again.
    let short = test.with_bytes(buffer_usage::INDEX, &[0u16, 1, 3, 2].map(u16::to_ne_bytes).concat());
    let long = test.with_bytes(buffer_usage::INDEX, &[4u32, 5, 7, 6].map(u32::to_ne_bytes).concat());
    let mut commands = Commands::default()
        .add(Command::BeginPass, pass([0, 0, 4, 2], (view, CLEAR | STORE, 0.0), None))
        .add(Command::SetPipeline, words![pipeline]);
    for color in [0, step] {
        commands = commands.add(Command::SetBuffer, words![0, colors, color, 16u64]);
        for (indices, kind) in [(short, "SHORT"), (long, "INT")] {
            commands = commands
                .add(Command::SetIndexBuffer, words![indices, place(&INDEX_TYPES, kind)])
                .add(Command::DrawIndexed, words![4, 1, 0, 0, 0]);
        }
    }
    let commands = commands.add(Command::EndPass, []);
    assert_eq!(test.reds(commands, (texture, size)), [[60, 60, 0, 0]; 2]);
}

#[test]
fn a_pipeline_can_work_with_and_without_depth() {
    let Some(test) = Test::new() else { return };
    let size = (4, 2);
    let (texture, view) = test.picture(size);
    let (_, depth) = test.texture("D32_FLOAT", texture_usage::RENDER_ATTACHMENT, size);
    let (colors, _) = reds(&test);
    let strip = PipelineText { topology: "TRIANGLE_STRIP", depth: Some("D32_FLOAT"), adds: true, ..one_color(SQUARE) };
    let strip = PipelineText { works_without_depth: true, ..strip };
    let pipeline = test.renderer.create_pipeline(&strip.write()).unwrap();
    let short = test.with_bytes(buffer_usage::INDEX, &[0u16, 1, 3, 2].map(u16::to_ne_bytes).concat());
    let long = test.with_bytes(buffer_usage::INDEX, &[4u32, 5, 7, 6].map(u32::to_ne_bytes).concat());
    // With depth, everything is too far away the first time, and near enough the second time.
    let mut commands = Commands::default();
    for (contents, before) in [(CLEAR, Some(0.9)), (LOAD, None), (LOAD, Some(0.1))] {
        let depth = before.map(|value| (depth, CLEAR | STORE, value));
        commands = commands
            .add(Command::BeginPass, pass([0, 0, 4, 2], (view, contents | STORE, 0.0), depth))
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, 0u64, 16u64]);
        for (indices, kind) in [(short, "SHORT"), (long, "INT")] {
            commands = commands
                .add(Command::SetIndexBuffer, words![indices, place(&INDEX_TYPES, kind)])
                .add(Command::DrawIndexed, words![4, 1, 0, 0, 0]);
        }
        commands = commands.add(Command::EndPass, []);
    }
    assert_eq!(test.reds(commands, (texture, size)), [[40, 40, 0, 0]; 2]);
}

#[test]
fn a_part_of_a_picture_is_cleared() {
    let Some(test) = Test::new() else { return };
    let size = (4, 4);
    let (texture, view) = test.picture(size);
    let (_, depth) = test.texture("D32_FLOAT", texture_usage::RENDER_ATTACHMENT, size);
    let (colors, _) = reds(&test);
    let near = PipelineText { depth: Some("D32_FLOAT"), adds: true, ..one_color(SQUARE) };
    let near = PipelineText { topology: "TRIANGLE_FAN", ..near };
    let pipeline = test.renderer.create_pipeline(&near.write()).unwrap();
    let everything = |commands: Commands| {
        commands
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, 0u64, 16u64])
            .add(Command::MultiDraw, words![1, 0, 0, 4, 4, 4, 8, 4, 12, 4])
            .add(Command::EndPass, [])
    };
    // At first everything is nearer than what is drawn. Then a part is cleared with something farther away.
    let first = pass([0, 0, 4, 4], (view, CLEAR | STORE, 1.0), Some((depth, CLEAR | STORE, 0.9)));
    let part = pass([1, 2, 2, 1], (view, CLEAR | STORE, 60.0 / 255.0), Some((depth, CLEAR | STORE, 0.1)));
    let last = pass([0, 0, 4, 4], (view, LOAD | STORE, 0.0), Some((depth, LOAD, 0.0)));
    let commands = everything(Commands::default().add(Command::BeginPass, first))
        .add(Command::BeginPass, part)
        .add(Command::EndPass, []);
    let commands = everything(commands.add(Command::BeginPass, last));
    let untouched = [255; 4];
    assert_eq!(test.reds(commands, (texture, size)), [untouched, untouched, [255, 80, 80, 255], untouched]);
}

#[test]
fn clearing_can_wait_until_a_picture_is_used() {
    let Some(test) = Test::new() else { return };
    let size = (4, 1);
    let (texture, view) = test.picture(size);
    let usage = texture_usage::RENDER_ATTACHMENT | texture_usage::COPY_DST;
    let (depth, depth_view) = test.texture("D32_FLOAT", usage, size);
    let (colors, _) = reds(&test);
    let fan = PipelineText { topology: "TRIANGLE_FAN", depth: Some("D32_FLOAT"), ..one_color(SQUARE) };
    let pipeline = test.renderer.create_pipeline(&fan.write()).unwrap();
    let new = Commands::default;
    let clear = |commands: Commands, red: f32| commands.add(Command::ClearColor, words![texture, red, 0.0, 0.0, 1.0]);
    // Draws into the second pixel.
    let draw = |commands: Commands, width: u32, contents: u32| {
        let depth = Some((depth_view, contents, 0.1));
        commands
            .add(Command::BeginPass, pass([0, 0, width, 1], (view, contents, 60.0 / 255.0), depth))
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, 0u64, 16u64])
            .add(Command::Draw, words![4, 1, 4, 0])
            .add(Command::EndPass, [])
    };
    let after = |commands: Commands| test.reds(commands, (texture, size));

    // Only the last time counts, and it isn't forgotten until the next submission.
    test.submit(clear(clear(new(), 1.0), 0.0).add(Command::ClearDepth, words![depth, 0.1]));
    assert_eq!(after(new()), [[0, 0, 0, 0]]);
    // It becomes a part of the pass, unless that clears the picture itself.
    assert_eq!(after(draw(clear(new(), 1.0), 4, LOAD | STORE)), [[255, 20, 255, 255]]);
    assert_eq!(after(draw(clear(new(), 1.0), 4, CLEAR | STORE)), [[60, 20, 60, 60]]);
    // A pass that has only a part of the picture leaves the rest as it is after clearing.
    assert_eq!(after(draw(clear(new(), 1.0), 2, LOAD | STORE)), [[255, 20, 255, 255]]);
    assert_eq!(after(draw(clear(new(), 1.0), 2, CLEAR | STORE)), [[60, 20, 255, 255]]);
    // Now everything is nearer than what is drawn, until the pass clears that, too.
    let nearer = |commands: Commands| clear(commands, 1.0).add(Command::ClearDepth, words![depth, 0.9]);
    assert_eq!(after(draw(nearer(new()), 4, LOAD | STORE)), [[255; 4]]);
    assert_eq!(after(draw(nearer(new()), 4, CLEAR | STORE)), [[60, 20, 60, 60]]);
    // Something that doesn't exist any more needn't be cleared.
    let end = nearer(new())
        .add(Command::DestroyView, words![view])
        .add(Command::DestroyTexture, words![texture])
        .add(Command::DestroyTexture, words![depth]);
    test.submit(end);
    test.submit(new());
}

#[test]
fn a_pass_can_have_several_parts() {
    let Some(test) = Test::new() else { return };
    let size = (4, 1);
    let ((first, first_view), (second, second_view)) = (test.picture(size), test.picture(size));
    let (colors, step) = reds(&test);
    let fan = PipelineText { topology: "TRIANGLE_FAN", ..one_color(SQUARE) };
    let pipeline = test.renderer.create_pipeline(&fan.write()).unwrap();
    // Two attachments, and two subpasses that draw into one of them each. The scissor stays the same in both.
    let mut words = Vec::from(words![0, 0, 4, 1, 2]);
    words.extend(words![first_view, CLEAR | STORE, 1.0, 0.0, 0.0, 1.0, 0.0, 0]);
    words.extend(words![second_view, CLEAR | STORE, 0.0, 0.0, 0.0, 1.0, 0.0, 0]);
    words.extend(words![2, 0, 1, 0, NONE, 0, 1, 1, NONE, 0]);
    let square = |commands: Commands, color: u64| {
        commands
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, color * step, 16u64])
            .add(Command::MultiDraw, words![1, 0, 0, 4, 4, 4])
    };
    let commands = Commands::default().add(Command::BeginPass, words).add(Command::SetScissor, words![1, 0, 3, 1]);
    let commands = square(square(commands, 0).add(Command::NextSubpass, []), 1).add(Command::EndPass, []);
    assert_eq!(test.reds(commands, (first, size)), [[255, 20, 255, 255]]);
    assert_eq!(test.reds(Commands::default(), (second, size)), [[0, 40, 0, 0]]);
}

#[test]
fn times_are_measured() {
    let Some(test) = Test::new() else { return };
    let queries = test.renderer.with_tables(|gpu, tables| Queries::new(gpu, 6).map(|new| tables.queries.insert(new)));
    let queries = queries.unwrap();
    let (texture, view) = test.picture((512, 512));
    assert_eq!(test.renderer.times(queries, 0, 6), [None; 6]);
    let commands = Commands::default()
        .add(Command::WriteTimestamp, words![queries, 2])
        .add(Command::ClearColor, words![texture, 1.0, 0.0, 0.0, 1.0])
        .add(Command::BeginPass, pass([0, 0, 512, 512], (view, CLEAR | STORE, 1.0), None))
        .add(Command::WriteTimestamp, words![queries, 5])
        .add(Command::EndPass, []);
    test.submit(commands);
    test.renderer.wait(1, Duration::from_secs(5));
    let times = test.renderer.times(queries, 0, 6);
    let [None, None, Some(start), None, None, Some(end)] = times[..] else { panic!("{times:?}") };
    assert!(start < end, "{times:?}");
    assert!(test.renderer.time().unwrap() > end);
}

#[test]
fn things_can_be_used_until_they_are_destroyed() {
    let Some(test) = Test::new() else { return };
    let size = (2, 2);
    let ((texture, view), (other, _)) = (test.picture(size), test.picture(size));
    let (colors, _) = reds(&test);
    let pipeline = test.renderer.create_pipeline(&one_color(TRIANGLE).write()).unwrap();
    let source = test.with_bytes(0, &[7; 16]);
    let draw = |commands: Commands| {
        commands
            .add(Command::BeginPass, pass([0, 0, 2, 2], (view, CLEAR | STORE, 1.0), None))
            .add(Command::SetPipeline, words![pipeline])
            .add(Command::SetBuffer, words![0, colors, 0u64, 16u64])
            .add(Command::Draw, words![3, 1, 0, 0])
            .add(Command::EndPass, [])
    };
    test.submit(draw(Commands::default()));
    // The second time, the bind group is an old one.
    let commands = draw(Commands::default())
        .add(Command::DestroyPipeline, words![pipeline])
        .add(Command::DestroyBuffer, words![colors])
        .add(Command::CopyTexture, words![texture, other, 0, 0, 0, 0, 0, 2, 2])
        .add(Command::DestroyView, words![view])
        .add(Command::DestroyTexture, words![texture])
        .add(Command::CopyBufferToTexture, words![source, 0u64, 2, other, 0, 0, 1, 1, 1, 1])
        .add(Command::DestroyBuffer, words![source]);
    let rows = test.reds(commands, (other, size));
    assert_eq!((rows[0][0], rows[1][1]), (20, 7), "{rows:?}");
    // And now everything is gone.
    test.submit(Commands::default());
    test.renderer.with_tables(|_, tables| {
        assert_eq!((tables.textures.len(), tables.views.len(), tables.buffers.len()), (1, 1, 1));
    });
}

#[test]
fn a_wrong_command_is_reported_and_the_others_are_done() {
    let Some(test) = Test::new() else { return };
    let size = (2, 1);
    let (texture, view) = test.picture(size);
    let unknown = Handle::<Buffer>::from_bits(77 << 32);
    let commands = Commands::default()
        .add(Command::DestroyBuffer, words![unknown])
        .add(Command::BeginPass, pass([0, 0, 2, 1], (view, CLEAR | STORE, 1.0), None))
        .add(Command::Draw, words![3, 1, 0, 0])
        .add(Command::EndPass, []);
    assert_eq!(test.renderer.submit(&commands.0).unwrap(), 0);
    let texts: Vec<_> = std::iter::from_fn(|| test.messages.next()).map(|(_, text)| text).collect();
    assert_eq!(
        texts,
        [
            "DestroyBuffer: there is no buffer with the number 0x4d00000000 (any more)",
            "Draw in the pass \"\": nothing was set for the pipeline"
        ]
    );
    assert_eq!(test.reds(Commands::default(), (texture, size)), [[255, 255]]);
}

/// Boxes as big as the room that is given for each section, in the color of the section's number.
const SECTIONS: &str = "
    struct Globals { block: vec3i, glint: f32, inside: vec3f, time: f32 }
    struct Section { place: vec3i, room: u32 }
    struct Corner { @builtin(position) position: vec4f, @interpolate(flat) @location(0) color: vec4f }
    @group(0) @binding(0) var<uniform> projection: mat4x4f;
    @group(0) @binding(1) var<uniform> view: mat4x4f;
    @group(0) @binding(2) var<uniform> globals: Globals;
    @group(0) @binding(3) var<uniform> sections: array<Section, 512>;

    @vertex fn main(@builtin(vertex_index) index: u32, @builtin(instance_index) number: u32) -> Corner {
        let section = sections[number];
        let low = vec3f((vec3u(section.room) >> vec3u(0, 5, 10)) & vec3u(31)) - 1.0;
        let high = vec3f((vec3u(section.room) >> vec3u(15, 20, 25)) & vec3u(31)) - 1.0;
        let across = array(vec2f(0, 0), vec2f(1, 0), vec2f(1, 1), vec2f(0, 0), vec2f(1, 1), vec2f(0, 1))[index % 6];
        let side = f32(index / 6 % 2);
        let corners = array(vec3f(side, across), vec3f(across.x, side, across.y), vec3f(across, side));
        let place = mix(low, high, corners[index / 12]) + vec3f(section.place - globals.block) + globals.inside;
        let color = vec4f(f32(number % 256) / 255.0, f32(number / 256) / 255.0, f32(index / 6) / 255.0, 1.0);
        return Corner(projection * view * vec4f(place, 1.0), color);
    }
";

const GIVEN_COLOR: &str = "
    @fragment fn main(@interpolate(flat) @location(0) color: vec4f) -> @location(0) vec4f { return color; }
";

/// Numbers that look random, but are the same each time.
struct Random(u64);

impl Random {
    fn next(&mut self, below: u32) -> u32 {
        self.0 = self.0.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1_442_695_040_888_963_407);
        ((self.0 >> 33) % u64::from(below)) as u32
    }

    fn between(&mut self, low: f32, high: f32) -> f32 {
        low + (high - low) * self.next(1 << 20) as f32 / (1 << 20) as f32
    }
}

/// What the game's shader for the world reads: `Projection`, `TerrainUniform` and `Globals`, one after the other.
fn camera([x, y, z]: [f32; 3], yaw: f32, pitch: f32, aspect: f32) -> [Vec<u8>; 3] {
    let zoom = 1.3;
    let projection = [zoom / aspect, 0.0, 0.0, 0.0, 0.0, zoom, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.05, 0.0];
    let ((a, b), (c, d)) = (yaw.sin_cos(), pitch.sin_cos());
    let view = [b, c * a, -d * a, 0.0, 0.0, d, c, 0.0, a, -c * b, d * b, 0.0, 0.0, 0.0, 0.0, 1.0_f32];
    let block = [x, y, z].map(|place| place.floor() as i32);
    let inside = [0.0, x.floor() - x, y.floor() - y, z.floor() - z, 0.0];
    let decimals = |numbers: &[f32]| numbers.iter().copied().flat_map(f32::to_ne_bytes).collect::<Vec<u8>>();
    let globals = block.into_iter().flat_map(i32::to_ne_bytes).chain(decimals(&inside)).collect();
    [decimals(&projection), decimals(&view), globals]
}

/// How many draws a picture of the world has, and how many of those can't be looked through.
const DRAWS: usize = 256;
const SOLID: usize = 200;

/// Rooms of different sizes with solid walls, and a camera that moves between them.
struct World<'a> {
    test: &'a Test,
    random: Random,
    size: (u32, u32),
    texture: Handle<Texture>,
    color: Handle<View>,
    depth: Handle<View>,
    pipeline: Handle<Arc<potent_renderer::pipeline::Pipeline>>,
    indices: Handle<Buffer>,
    /// How often each room is drawn at once, so that it's more work.
    times: u32,
    /// The section and the box of each room.
    rooms: Vec<([i32; 3], u32)>,
    place: [f32; 3],
    yaw: f32,
    pitch: f32,
    /// How many numbers there are about a section. Before Minecraft 26.4, there were only four.
    section_words: u32,
}

/// What is the same for all ways of drawing a picture.
struct Picture {
    camera: [Handle<Buffer>; 3],
    in_shader: Handle<Buffer>,
    draws: Handle<Buffer>,
    sections: Handle<Buffer>,
    boxes: Vec<u32>,
}

impl Picture {
    /// Says that each room is much smaller than it is. So if anything is left out, that can be seen.
    fn with_wrong_boxes(mut self) -> Self {
        for room in &mut self.boxes {
            *room = *room & !(0x7fff << 15) | (*room & 0x7fff) << 15;
        }
        self
    }
}

impl<'a> World<'a> {
    fn new(test: &'a Test, size: (u32, u32), times: u32) -> Self {
        let usage = texture_usage::COPY_SRC | texture_usage::RENDER_ATTACHMENT;
        let (texture, color) = test.texture("RGBA8_UNORM", usage, size);
        let (_, depth) = test.texture("D32_FLOAT", usage | texture_usage::TEXTURE_BINDING, size);
        let pipeline = PipelineText {
            vertex: SECTIONS,
            fragment: GIVEN_COLOR,
            cull: false,
            uniforms: vec![0, 1, 2, 3],
            depth: Some("D32_FLOAT"),
            ..one_color("")
        };
        let indices: Vec<u8> = (0..times).flat_map(|_| 0..36_u32).flat_map(u32::to_ne_bytes).collect();
        let mut random = Random(5);
        // Two times as many as in one picture.
        let rooms = (0..2 * DRAWS as i32).map(|number| {
            let low = [0; 3].map(|_| random.next(8));
            let high = low.map(|low| low + 1 + random.next(15 - low));
            let packed = low.into_iter().chain(high).enumerate();
            let room = packed.fold(1 << 30, |packed, (number, value)| packed | (value + 1) << (5 * number));
            ([number % 8, number / 8 % 8, number / 64].map(|place| (place - 4) * 16), room)
        });
        Self {
            rooms: rooms.collect(),
            test,
            random,
            size,
            texture,
            color,
            depth,
            pipeline: test.renderer.create_pipeline(&pipeline.write()).unwrap(),
            indices: test.with_bytes(buffer_usage::INDEX, &indices),
            times,
            place: [1.0, 2.0, 3.0],
            yaw: 0.0,
            pitch: 0.0,
            section_words: 6,
        }
    }

    /// The camera moves and turns a bit, or it's suddenly somewhere else.
    fn go(&mut self, distance: f32) {
        let random = &mut self.random;
        self.place = self.place.map(|place| (place + random.between(-distance, distance)).clamp(-70.0, 70.0));
        self.yaw += random.between(-0.3, 0.3);
        self.pitch = (self.pitch + random.between(-0.2, 0.2)).clamp(-1.5, 1.5);
    }

    /// Chooses which of the rooms are in the next picture.
    fn next(&mut self) -> Picture {
        let start = self.random.next(DRAWS as u32) as usize;
        let shown = &self.rooms[start..start + DRAWS];
        let words = |(place, room): &([i32; 3], u32), more: &[u32]| {
            let words = place.iter().map(|place| *place as u32).chain([*room]).chain(more.iter().copied());
            words.flat_map(u32::to_ne_bytes).collect::<Vec<_>>()
        };
        let aspect = self.size.0 as f32 / self.size.1 as f32;
        // There is something in front of these, too.
        let camera = camera(self.place, self.yaw, self.pitch, aspect)
            .map(|part| self.test.with_bytes(buffer_usage::UNIFORM, &[vec![7; 256], part].concat()));
        let in_shader: Vec<u8> = shown.iter().chain(&self.rooms[..DRAWS]).flat_map(|room| words(room, &[])).collect();
        // There is something else in front of the lists.
        let mut sections = vec![7; 48];
        sections.extend(shown.iter().flat_map(|room| words(room, &[0, 0][..self.section_words as usize - 4])));
        let mut draws = vec![7; 20];
        let indices = 36 * self.times;
        draws.extend((0..DRAWS as u32).flat_map(|section| [indices, 1, 0, 0, section]).flat_map(u32::to_ne_bytes));
        Picture {
            camera,
            in_shader: self.test.with_bytes(buffer_usage::UNIFORM, &in_shader),
            draws: self.test.with_bytes(buffer_usage::INDIRECT_PARAMETERS, &draws),
            sections: self.test.with_bytes(buffer_usage::VERTEX, &sections),
            boxes: shown.iter().map(|(_, room)| *room).collect(),
        }
    }

    fn draw(&self, picture: &Picture, leaves_out: bool) -> Vec<u8> {
        let (width, height) = self.size;
        let mut commands = Commands::default();
        if leaves_out {
            let (count, solid) = (DRAWS as u32, SOLID as u32);
            let mut words =
                Vec::from(words![picture.draws, 20u64, count, solid, picture.sections, 48u64, self.section_words]);
            words.extend(picture.boxes.iter().map(|room| Word::from(*room)));
            commands = commands.add(Command::PrepareTerrain, words);
        }
        let color = (self.color, CLEAR | STORE, 1.0);
        let pass = pass([0, 0, width, height], color, Some((self.depth, CLEAR, 0.0)));
        commands = commands.add(Command::BeginPass, pass);
        let [projection, view, globals] = picture.camera;
        for (is_solid, draws) in [(true, 0..SOLID), (false, SOLID..DRAWS)] {
            let words = words![u32::from(is_solid), projection, 256u64, view, 256u64, globals, 256u64];
            let (start, count) = (20 * (1 + draws.start as u64), draws.len() as u32);
            // In two pieces.
            commands = commands
                .add(Command::BeginTerrain, words)
                .add(Command::SetPipeline, words![self.pipeline])
                .add(Command::SetBuffer, words![0, projection, 256u64, 64u64])
                .add(Command::SetBuffer, words![1, view, 256u64, 64u64])
                .add(Command::SetBuffer, words![2, globals, 256u64, 32u64])
                .add(Command::SetBuffer, words![3, picture.in_shader, 0u64, 8192u64])
                .add(Command::SetIndexBuffer, words![self.indices, place(&INDEX_TYPES, "INT")])
                .add(Command::DrawIndexedIndirect, words![picture.draws, start, 50])
                .add(Command::DrawIndexedIndirect, words![picture.draws, start + 50 * 20, count - 50])
                .add(Command::EndTerrain, []);
        }
        self.test.pixels(commands.add(Command::EndPass, []), (self.texture, self.size))
    }
}

#[test]
fn hidden_parts_of_the_world_are_left_out() {
    let Some(test) = Test::new() else { return };
    let (mut first, mut second, mut left_out) = (0, 0, 0);
    // Not multiples of anything.
    for (size, section_words) in [((333, 187), 6), ((190, 239), 4)] {
        let mut world = World::new(&test, size, 1);
        world.section_words = section_words;
        for number in 0..30 {
            world.go(if number % 10 == 9 { 60.0 } else { 3.0 });
            let picture = world.next();
            let expected = world.draw(&picture, false);
            // The second time, the camera stands still.
            for is_still in [false, true] {
                assert!(world.draw(&picture, true) == expected, "picture {number} is different");
                let chosen = test.chosen(DRAWS * 2);
                let (guessed, rest) = chosen.split_at(DRAWS);
                for (section, (guessed, rest)) in guessed.iter().zip(rest).enumerate() {
                    for draw in [guessed, rest] {
                        assert_eq!((draw[0], &draw[2..]), (36, [0, 0, section as u32].as_slice()));
                    }
                    let is_solid = section < SOLID;
                    match (guessed[1], rest[1]) {
                        (1, 0) if is_solid => first += 1,
                        (0, 1) if !is_solid => {}
                        (0, 1) if !is_still => second += 1,
                        (0, 0) => left_out += 1,
                        wrong => panic!("{section} in picture {number} is drawn {wrong:?} times, still: {is_still}"),
                    }
                }
            }
        }
    }
    println!("{first} were drawn at first, {second} after that, and {left_out} not at all");
    // Most of them aren't in the picture at all. The game leaves those out by itself.
    assert!(second > 50 && left_out > 1000);
}

#[test]
fn missing_parts_of_the_world_are_noticed() {
    let Some(test) = Test::with(Options { check: true, ..Options::default() }) else { return };
    let mut world = World::new(&test, (320, 180), 1);
    for _ in 0..20 {
        world.go(3.0);
        let picture = world.next();
        world.draw(&picture, true);
    }
    assert_eq!(test.renderer.missing_pixels(), Some(0));

    // Now each room is said to be smaller than it is, so some are left out that can be seen.
    for _ in 0..20 {
        world.go(3.0);
        let picture = world.next().with_wrong_boxes();
        let expected = world.draw(&picture, false);
        // They are drawn after all.
        assert!(world.draw(&picture, true) == expected);
    }
    assert!(test.renderer.missing_pixels() > Some(100));
}

#[test]
fn nothing_is_left_out_if_it_is_not_worth_it() {
    // The pictures in which something is missing, if there is hardly anything to draw, or a lot. It looks for the first
    // time after 32 pictures. Everything is drawn in that one, because it doesn't know yet what is hidden. The next one
    // is already on its way when the answer comes.
    for (times, expected) in [(1, vec![65]), (200, (34..70).collect())] {
        let Some(test) = Test::with(Options::default()) else { return };
        let mut world = World::new(&test, (320, 180), times);
        let picture = world.next().with_wrong_boxes();
        let complete = world.draw(&picture, false);
        let missing: Vec<_> = (0..70).filter(|_| world.draw(&picture, true) != complete).collect();
        assert_eq!(missing, expected, "each room drawn {times} times");
    }
}
