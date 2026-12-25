# Potent Client

A free client and launcher for Minecraft: Java Edition. Everything of ours that runs on your computer is in this repository: the launcher, the client mod,
and the renderer. Download it on [potentclient.com](https://potentclient.com).

[Download](https://potentclient.com) · [All versions](https://github.com/DPotentt/PotentClient/releases) · [What changed](CHANGELOG.md) · [Discord](https://potentclient.com/discord)

![The launcher's start page, with a player on an island of blocks](.github/media/launcher.webp)

| Part | Folder | Made with |
|---|---|---|
| Launcher | [`launcher/`](launcher) | Rust, Tauri 2, Svelte 5 |
| What launcher and client share | [`shared/`](shared) | Rust |
| Client mod, for Fabric | [`client/`](client) | Java |
| Renderer, and the code that builds the terrain | [`renderer/`](renderer) | Rust, wgpu |

## Is my account safe?
Check it yourself. This is where to look:

- **Your password.** You type it on Microsoft's own page, in your own browser. The launcher only gets Microsoft's answer:
  [`auth/microsoft.rs`](launcher/core/src/auth/microsoft.rs), [`auth/loopback.rs`](launcher/core/src/auth/loopback.rs).
- **Where your sign-in goes.** To Microsoft, Xbox and Minecraft, and to the game when you press Play, as with every launcher:
  [`auth/minecraft.rs`](launcher/core/src/auth/minecraft.rs). All addresses are in one place, [`endpoints.rs`](launcher/core/src/endpoints.rs).
- **Where it is kept.** In the password store of your system: [`auth/token_store.rs`](launcher/core/src/auth/token_store.rs).
- **What our server gets.** If you use friends or Potent+, it has to know who you are. For that, Minecraft's own session server confirms your name, the
  same way as when you join a multiplayer server. Your sign-in is never sent to us: [`own_server.rs`](launcher/core/src/own_server.rs).
- **Updates.** The launcher only installs an update that is signed with our key, and only after you say so: [`updates.rs`](launcher/core/src/updates.rs).

You can take back Potent Client's access at any time on [Microsoft's page](https://account.live.com/consent/Manage).
Found a problem? See [SECURITY.md](SECURITY.md).

## Build it
You need Rust 1.100 or newer, Java 25, Node.js 18 or newer, and on Linux
[what Tauri needs](https://tauri.app/start/prerequisites/).

```bash
cd client && ./gradlew bundle          # the client mod, for all versions of Minecraft
cd ../launcher && npm ci && npm run tauri build
```

GitHub does the same after every change, and [everybody can watch](https://github.com/DPotentt/PotentClient/actions) and download the result.

`cargo test --workspace` runs the tests. They use stand-ins for Microsoft and Mojang (`tests/fake-services`), so they need no account.
A launcher that you build yourself does not update itself, because only we can sign updates.

## What is not here
The website, the Discord bot, and the server behind friends, Potent+ and the module maker. They don't run on your computer. What the launcher sends to that
server is here, in `shared/src` and `launcher/core/src`.

The photo of the cave, one of the launcher's backgrounds, isn't ours to pass on. A plain picture is here instead.

Changes are made in our own repository, and each release is copied here. So the history here is short.

## Helping
Bugs, ideas and changes are welcome: [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence
The code is under the [GNU General Public License, version 3](LICENSE). Not under it: the name Potent Client, the logo and
the video of the title screen (`shared/media`). If you publish a version of your own, give it another
name and look. The work of others is listed in [documentation/THIRD_PARTY.md](documentation/THIRD_PARTY.md).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft. You need to own Minecraft: Java Edition. There is no offline mode.
