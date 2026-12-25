# Client mod

The in-game part of Potent Client: a Fabric mod for Minecraft 1.21.11, 26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4 and 26.4.1. The launcher
carries one jar for each version that needs its own, and starts the game with it; it is not a separate download.

What it does so far (Stages 3 to 7):

- **Main menu** with the player's character, whose head follows the mouse, and a list at the top left for switching between
  the accounts that are signed in to the launcher.
  It presses the game's own buttons, so everything works as in Minecraft, and buttons of other mods are there too.
- **Minecraft's own pause menu**, with one button more that opens our window. The loading screen is purple, and can have any other colour.
- **Right Shift** in a world opens the HUD: 25 elements (FPS, coordinates, keystrokes, armour, effects, …) can be dragged, resized, hidden and
  set up. Other mods can add theirs, see below.
- **31 features**, each a card with a switch and a page of options: food and saturation, item tooltips, zoom, free look, waypoints, sprint and
  sneak toggles, particles, fog, time and weather, block outline, hit colour, and more. What is switched off costs one comparison.
- **The flask next to names** shows who plays with Potent Client, see below.
- **A window for everything else**, from the large buttons on that screen or with Right Shift in the main menu: the
  elements, the features and the installed mods as cards, and everything from Minecraft's settings with a search through all
  of it. The key binds warn about keys that do two things.
- **Versions:** client mod, launcher, Minecraft, Fabric Loader, Java, graphics, and what the launcher set. "Copy details"
  puts the same into the clipboard for a bug report, without names or file paths. It says so if the launcher and
  the mod don't fit.
- Frame limit, VSync and fullscreen that are changed in the launcher take effect in the running game. The launcher's
  frame limit is exact: Minecraft alone keeps limits in steps of ten and turns 144 into 140.
- **A renderer of our own**, written in Rust with wgpu, in place of Mojang's Vulkan or OpenGL backend, if the player chooses it in the
  launcher. If it can't start, the game takes one of Mojang's, and the launcher says why. See [renderer/](../renderer/README.md).

- **Draws the world with less work**, and the picture stays the same: sides of blocks that face away from you are left out, sections of the
  world are built in Rust with a quarter of the processor time, and on processors with fast and slow cores, drawing gets the fast ones. That
  works with all kinds of graphics. With our own renderer, the graphics card also leaves out what is hidden behind something else.
"Draw the world
  faster" in the launcher's settings switches it off.

Main menu and settings can each be switched off, and Minecraft's own screen is back at once.

### What servers can see
The mod has no server of its own and adds nothing to worlds. One thing is sent, and only to the server you play on: the game tells it which parts of your
skin you show, as a number with eight bits of which seven are in use. The mod sets the eighth. Servers pass that number on, so others with Potent Client see a flask
next to your name, and the server could read it, too. "Show others that I use it" under Mods → Screen → Name tags switches it off. Servers that clear unknown bits hide the flask.

Some servers don't allow free look, automatic walking or similar things. Free look, sprint, sneak and walk are off until the player switches them on.


## Build and test

It needs a Java 25 JDK. The one that the launcher downloads for Minecraft 26.4.1 is one:

```bash
export JAVA_HOME=$(ls -d ~/.local/share/potent-client/runtimes/java-runtime-epsilon/*/ | head -1)
```

Everything below runs in this folder. The first run downloads Gradle, Minecraft and Fabric's build tools.

| Command | What it does |
|---|---|
| `../tools/play.py 26.2 tests:MenuTest 1.21.11 tests:MenuTest` | Everything below works for other versions, too: a version counts for all that follow it. Without one, it is the newest |
| `../tools/play.py 26.2 mixins:` | Only loads every class of the game that the mod changes, and says which change doesn't fit |
| `../tools/play.py 1.21.11 real+tests:MenuTest` | With the finished jar in the game as players have it. Only 1.21.11 needs that: its names are hidden there |
| `./gradlew test` | Unit tests of everything that works without the game |
| `../tools/play.py tests:SizesTest tests:MenuTest,PagesTest tests:HubTest,AccountsTest tests:HudTest,LauncherTest tests:FeaturesTest` | All game tests, in five games at once: starts the real game (Mojang's demo) without a window and uses all menus with mouse and keyboard. Takes about two minutes |
| `../tools/play.py twice:RestartTest` | Changes everything, and after a restart in the same folder looks whether it is still there |
| `../tools/play.py gl+tests:HudTest api+tests:HudTest` | The same test with OpenGL, and with the complete Fabric API as another mod |
| `../tools/play.py wgpu+tests:HudTest wgpu+tests:MenuTest` | The same tests with our own renderer. The first mistake that it notices ends the game |
| `../tools/play.py tests:TerrainTest,ListsTest api+tests:TerrainTest,ListsTest` | Random blocks, light and biomes, made in Rust and by the game: every byte has to be the same. Then our lists of what is drawn against the game's, from 1200 places. The second one with Fabric API, which has its own soft shadows |
| `../tools/play.py check+scenes:` | The first comparison for the worlds of the pictures |
| `../tools/play.py bare+tests:HudTest` | Without our library written in Rust, as on computers for which there is none yet, such as Windows. The game does its work by itself then |
| `../tools/play.py stranger+tests:HudTest` | Next to a mod that changes the same code of the game as ours. It has to be asked, so our parts have to step back |
| `../tools/play.py wgpu+scenes: scenes:`, then `../tools/compare.py` | The same world, where nothing moves, with our renderer and with Mojang's, and whether both drew the same |
| `../tools/play.py vanilla+scenes: scenes:`, then `../tools/compare.py` | The same with and without our changes to how the world is drawn |
| `../tools/play.py wgpu+missing+scenes:` | Draws what was left out after all, lets the graphics card count the pixels that change, and fails if there are any |
| `../tools/play.py look:main,world-hub-all,@1920x1080x4` | Only takes pictures of these screens, in this window size and GUI scale. The names are in `Look.java` |
| `../tools/play.py tests:FrameCost` | Measures what the menus cost, next to the game's own ones. Alone, or the numbers are worthless |
| `./gradlew :mc26.4.1:runClientGameTest` | All game tests in a single game with a window; `-Ptests=…` and `-Plook=…` choose some |
| `./gradlew :mc26.4.1:runClient` | Starts the demo with the mod |
| `./gradlew bundle` | Builds the mod for the launcher, for all versions. Run it before building the launcher |

Development runs have no account, so they only start Mojang's free demo.

`tools/play.py` needs no window, because Minecraft's window library (SDL 3) can draw to nowhere
(`SDL_VIDEO_DRIVER=offscreen`), on the same graphics card and with Vulkan. Minecraft 26.2 and older use another one (GLFW), and there two mixins of the
tests do the same (`-Dpotent.windowless=true`). That is only tried on Linux. Each game has a folder of its own in `versions/<version>/build/play/`, with its log and its pictures; `tools/sheet.py` puts many pictures on one sheet.

`AS_IS=1` in front of it plays what was compiled last. `API=1` compiles with Fabric API, for later runs with `AS_IS=1` and `api+`.

## One source for all versions

The source in `src/` is written for the newest version. For each older one, Gradle makes a copy (`versions/<version>/build/adapted/`) and changes it in
three ways. Each version is a project of its own: `versions/<version>/gradle.properties`.

1. **`src/renames.txt`**: what only has another name in older versions, as `pattern  =>  replacement`, below the newest version that it's for.
2. **Marks** around lines that differ. Lines for older versions are comments, so the source stays correct Java for the newest one:

   ```java
   //? if >=26.4
   this.draw(pass, frame);
   //? else
   //- this.draw(pass);
   //? end
   ```

   `//? elif <=26.2` is possible as well, several conditions behind each other must all be true, and `//? file >=26.4` in the first line leaves the whole file out.
   Marks can't be inside of other marks. In resources that aren't JSON they begin with `#`. All lines keep their numbers.
3. **`src/older/<version>/`**: whole files that replace others, or are added, in this version and all that are older. The newest folder that fits wins.

Two versions can share a jar if their compiled classes are the same: `same_jar_as` in `gradle.properties`. 26.4 has the one of 26.4.1, and 26.1 and 26.1.1 have the one of 26.1.2.

| Version | What is special |
|---|---|
| 26.4, 26.4.1 | The newest one |
| 26.3 | The world's faces have four whole corners instead of one short entry |
| 26.2 | Another interface for graphics (`com.mojang.blaze3d.systems`), another window library. Hidden sections can't be left out |
| 26.1, 26.1.1, 26.1.2 | OpenGL only. The jar brings the compiler for shaders (shaderc) |
| 1.21.11 | The same, and the game's names are hidden, so the jar is translated (Loom), and `RuntimeNames` knows the names that are looked up while playing. It runs with Java 25 instead of the game's 21 |

## Adding an element to the HUD

Any Fabric mod can do it while the game starts, in its client initializer:

```java
PotentHud.register(Identifier.fromNamespaceAndPath("my-mod", "clock"), new Clock());
```

```java
final class Clock implements HudElement {
	private final Option.Switch background = Option.onOff("background", Component.literal("Background"), true);

	public Component name() {
		return Component.literal("Clock");
	}

	public Spot start() {
		return Spot.at(Anchor.TOP_RIGHT, -4, 4);
	}

	public List<Option<?>> options() {
		return List.of(this.background);
	}

	public HudSize size(HudFrame frame) {
		return new HudSize(48, 16);
	}

	public void draw(HudFrame frame) {
		if (this.background.get()) {
			frame.canvas().box(0, 0, 48, 16, 4, 0x99000000);
		}
		frame.canvas().text(Type.STRONG, Component.literal("12:00"), 8, 8, 0xFFFFFFFF);
	}
}
```

Dragging, resizing, hiding, the options and saving come with it. A complete example is `TestElement` in the game tests. This
interface is new and can still change until the first release.

## Source

In `src/main`. The game tests are in `src/gametest`, the mod for `benchmarks/flight.py` in `src/flight`.

| Package | Content |
|---|---|
| `link` | The two files that the launcher and the mod write for each other, and the connection for the accounts. No Minecraft classes |
| `game` | Putting settings and accounts into the running game, and reading what is running |
| `settings` | The mod's own settings, and files that are never half written |
| `hud` | The HUD framework: elements, their places, the saved layout. `hud/elements` has those that come with the mod |
| `feature` | The framework for features: options, switches, keys, the saved file |
| `features` | The features themselves. Their hooks into the game are in `mixin/feature` |
| `ui/draw` | Shapes, letters, colours and movement |
| `ui/widget` | Buttons, lines, switches, sliders, lists |
| `ui/menu` | Main menu |
| `ui/hub` | The window with mods and settings, and its pages |
| `ui/editor` | What Right Shift opens in a world: the HUD and the large buttons |
| `renderer` | The Java side of our own renderer: Mojang's interfaces for graphics, and the way to the Rust library |
| `terrain` | The world's blocks: sections made in Rust with exactly the same result as the game, and what isn't drawn because nobody can see it |
| `drawing` | What the game draws over the whole screen although it changes nothing |
| `natives` | Finds and loads the library that is written in Rust |
| `mixin` | The hooks into the game |

The mod doesn't use Fabric API, because that made the game load about a second later. Minecraft only looks for texts and pictures in its own
files and in resource packs, so the mod reads its own ones itself. The game tests do have parts of Fabric API, which they
need themselves.
