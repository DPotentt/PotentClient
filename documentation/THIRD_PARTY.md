# Work of others in Potent Client

What was taken over or followed closely, and under which licence. Libraries that are only used as they are stand in `Cargo.toml`,
`launcher/package.json` and `client/gradle.properties` with their own licences.

| What | Where | From | Licence | Changes |
|---|---|---|---|---|
| Calculations of light and soft shadows for faces of blocks | `renderer/terrain/src/fabric.rs` | [Fabric API](https://github.com/FabricMC/fabric), module `fabric-renderer-indigo`, copyright FabricMC | Apache License 2.0; the text is in the mod's jar, `assets/potent-client/licences/fabric-api.txt` | Written anew in Rust, only for faces of the game's own models and with Fabric API's usual settings |
| Manrope, the font of the menus | `client/src/main/resources/assets/potent-client/font/` | [The Manrope Project Authors](https://github.com/googlefonts/manrope) | SIL Open Font Licence 1.1; the text is next to it | None. The files are "500Medium" and "800ExtraBold" of the npm package `@expo-google-fonts/manrope` 0.4.3 |
| Manrope, the same font in the launcher and on the website | `launcher/src/assets/`, `website/public/fonts/` | [The Manrope Project Authors](https://github.com/googlefonts/manrope) | SIL Open Font Licence 1.1; the text is next to it | None. The files are weights 300, 500 and 700, Latin, of the npm package `@fontsource/manrope` |
| shaderc, a compiler for shaders, with SPIRV-Tools and glslang | In the mod's jars for Minecraft 26.1.2 and 1.21.11 only, `natives/`. Newer versions of the game bring it along | [Google](https://github.com/google/shaderc), built by [LWJGL](https://www.lwjgl.org) (`org.lwjgl:lwjgl-shaderc`) | Apache License 2.0; glslang also BSD, MIT and others. All texts are in `client/src/licences/shaderc.txt` and in the jars | None |

Nothing was taken from Sodium, VulkanMod, Nvidium, wgpu-mc, Lunar Client, Badlion or OneClient. Minecraft's own code isn't part of this
repository either. Where Rust has to come to exactly the same result as the game (`renderer/terrain`), the game's calculations were
studied and written anew.
