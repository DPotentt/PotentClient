# Renderer and terrain (Rust)

Two things that the client mod has in Rust, in one library:

- **The renderer:** a graphics backend for Minecraft 26.4 that draws with [wgpu](https://wgpu.rs) on Vulkan. It takes the place of
  Mojang's Vulkan or OpenGL backend if the player chooses it in the launcher.
- **The terrain:** makes the sections of the world (16×16×16 blocks) for the graphics card, in place of the game's Java code and
  with exactly the same result, in a quarter of the processor time. It works with every graphics backend and is on for everybody.

| Folder | What it is |
|---|---|
| `core/` | The renderer itself. Knows nothing about Java |
| `terrain/` | Makes the sections of the world. Knows nothing about Java or graphics cards |
| `ffi/` | The functions of both for Java, as a library with a C interface |
| `constants.json` | The names of Mojang's constants, which both sides compare with their own |
| `../client/src/main/java/…/renderer/`, `terrain/` and `natives/` | The Java side, part of the client mod |

## Build and test

`./gradlew bundle` in `client/` builds the library and puts it into the mod. To try out a change, this is enough. All commands run in
the project's folder:

| Command | What it does |
|---|---|
| `cargo test -p potent-renderer -p potent-renderer-ffi` | Unit tests, and small drawings on the real graphics card |
| `cargo clippy -p potent-renderer -p potent-renderer-ffi --all-targets` | Hints about the code |
| `cargo test -p potent-terrain` | Small sections whose faces are easy to imagine |
| `tools/play.py tests:TerrainTest` | Random blocks in the real game, made in Rust and by the game, compared byte by byte |
| `tools/play.py wgpu+look:main` | A picture of the main menu, drawn by this renderer, without a window |
| `tools/play.py wgpu+tests:HudTest,LauncherTest` | Game tests with this renderer. Every mistake that it notices ends the game |
| `tools/play.py wgpu+scenes: scenes:` and `tools/compare.py` | The same frozen world with this renderer and with Mojang's, and whether the pictures differ |
| `tools/play.py wgpu+missing+scenes:` | Whether anything is missing because the renderer took it for hidden |
| `tools/play.py record+look:main` | Keeps a copy of every pipeline of the game in `client/versions/26.4.1/build/pipelines/`. The tests in `core/tests/recorded_pipelines.rs` use them. They contain Mojang's shaders, so they are not part of the repository |

Java properties for development: `-Dpotent.renderer=wgpu` chooses the renderer, `-Dpotent.renderer.library=<path>` takes another library
than the one in the jar, `-Dpotent.improvements=vanilla` leaves the world to the game (`usual,check` compares each section with the game's),
`-Dpotent.renderer.strict=true` ends the game at the first mistake, and `-Dpotent.renderer.profile=true` writes
into the log every two seconds which pass and which pipeline takes the graphics card how long.
