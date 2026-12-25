//! Checks the shader rewriting with every pipeline of the real game. naga, which knows nothing about the rewriter,
//! has to understand and accept each result, and so does the driver of the graphics card.
//!
//! The pipelines come from a running game and contain Mojang's shaders, so they aren't in the repository. Without
//! them, this test does nothing. `tools/play.py record+look:main` writes them to
//! `client/versions/26.4.1/build/pipelines/`.

use std::path::PathBuf;
use std::sync::Arc;

use naga::valid::{Capabilities, EntryPointError, ValidationError, ValidationFlags, Validator, VaryingError};
use potent_renderer::gpu::Options;
use potent_renderer::messages::Messages;
use potent_renderer::pipeline::description::Description;
use potent_renderer::renderer::Renderer;
use potent_renderer::spirv::{Layout, rewrite};

fn recorded() -> Vec<(String, Vec<u8>)> {
    let folder = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../client/versions/26.4.1/build/pipelines");
    let Ok(files) = std::fs::read_dir(folder) else {
        return Vec::new();
    };
    let mut files: Vec<_> = files.map(|file| file.unwrap().path()).collect();
    files.sort();
    files
        .into_iter()
        .map(|path| (path.file_stem().unwrap().to_string_lossy().into_owned(), std::fs::read(path).unwrap()))
        .collect()
}

#[test]
fn naga_accepts_every_shader_of_the_game() {
    let pipelines = recorded();
    if pipelines.is_empty() {
        eprintln!("There are no recorded pipelines, so there is nothing to check.");
        return;
    }
    let mut problems = Vec::new();
    let mut shaders = 0;
    for (file, data) in &pipelines {
        let description = Description::read(data).unwrap_or_else(|error| panic!("{file}: {error}"));
        let layout = Layout::new(description.resources.iter().copied());
        for shader in &description.shaders {
            shaders += 1;
            if let Err(problem) = check(&shader.words, &layout) {
                problems.push(format!("{file} ({}, {:?}): {problem}", shader.name, shader.stage));
            }
        }
    }
    assert!(problems.is_empty(), "{} of {shaders} shaders:\n{}", problems.len(), problems.join("\n"));
    println!("{shaders} shaders of {} pipelines are fine.", pipelines.len());
}

#[test]
fn the_driver_accepts_every_pipeline_of_the_game() {
    let pipelines = recorded();
    let messages = Arc::new(Messages::default());
    let renderer = match Renderer::open(Options::default(), messages.clone()) {
        Ok(renderer) if !pipelines.is_empty() => renderer,
        Ok(_) => return eprintln!("There are no recorded pipelines, so there is nothing to check."),
        Err(error) => return eprintln!("Nothing was tested: {error}"),
    };
    let start = std::time::Instant::now();
    // Several at once, as the game does it.
    let problems: Vec<_> = std::thread::scope(|scope| {
        let threads: Vec<_> = pipelines
            .chunks(pipelines.len().div_ceil(4))
            .map(|some| {
                let renderer = &renderer;
                scope.spawn(move || {
                    some.iter().filter_map(|(_, data)| renderer.create_pipeline(data).err()).collect::<Vec<_>>()
                })
            })
            .collect();
        threads.into_iter().flat_map(|thread| thread.join().unwrap()).collect()
    });
    let texts: Vec<_> = problems.iter().map(ToString::to_string).collect();
    assert!(texts.is_empty(), "{} of {} pipelines:\n{}", texts.len(), pipelines.len(), texts.join("\n"));
    assert_eq!(messages.next(), None);
    println!("{} pipelines on {} in {:?}.", pipelines.len(), renderer.gpu.adapter.get_info().name, start.elapsed());
}

fn check(words: &[u32], layout: &Layout) -> Result<(), String> {
    let shader = rewrite(words, layout).map_err(|error| error.to_string())?;
    let options = naga::front::spv::Options { adjust_coordinate_space: false, ..Default::default() };
    let module = naga::front::spv::Frontend::new(shader.words.iter().copied(), &options)
        .parse()
        .map_err(|error| format!("reading: {error:?}"))?;
    let info = Validator::new(ValidationFlags::all(), Capabilities::all()).validate(&module);
    if let Err(error) = info {
        let error = error.into_inner();
        if !is_array_of_colors(&module, &error) {
            return Err(format!("checking: {error:?}"));
        }
    }

    // Every resource is where the layout says.
    for (_, variable) in module.global_variables.iter() {
        let Some(found) = &variable.binding else { continue };
        let known = layout.places().any(|(_, place)| {
            let sampler = place.resource == potent_renderer::spirv::Resource::Texture;
            place.group == found.group
                && (place.binding == found.binding || sampler && place.binding + 1 == found.binding)
        });
        if !known {
            return Err(format!("{:?} is at an unknown place: {found:?}", variable.name));
        }
    }
    Ok(())
}

/// "Improved transparency" draws into several textures at once through `out vec4 bins[4]`. Vulkan allows that, but
/// WebGPU's language doesn't, so naga refuses it. The driver's test has these shaders too.
fn is_array_of_colors(module: &naga::Module, error: &ValidationError) -> bool {
    let ValidationError::EntryPoint { stage: naga::ShaderStage::Fragment, source, .. } = error else { return false };
    let EntryPointError::Result(VaryingError::NotIOShareableType(kind)) = source else { return false };
    matches!(module.types[*kind].inner, naga::TypeInner::Array { .. })
}
