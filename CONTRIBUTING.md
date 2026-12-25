# Helping with Potent Client

## Something is broken
[Open an issue](https://github.com/DPotentt/PotentClient/issues/new/choose) and say what you did, what happened and which version you have. The launcher's console
has the log. If the bug could harm players, don't open an issue: see [SECURITY.md](SECURITY.md).

## You want to change something
1. For anything bigger than a small fix, open an issue first, so that nobody works for nothing.
2. Build it as the [README](README.md#build-it) says.
3. Before you open a pull request, these have to pass:

```bash
cargo fmt --all --check
cargo clippy --workspace --all-targets
cargo test --workspace
cd launcher && npm run check
```

We work in a repository of our own and copy each release here. So an accepted change is taken over there by hand, and it appears here with the next release, with your
name in the changelog.

## What we don't take
- Anything that changes what the game sends to a server, or when. Potent Client must not give an advantage or get anybody banned.
- Code, pictures or texts from other clients or mods.
- Anything that lets people play without owning Minecraft.
- Numbers about speed that nobody measured.

Your change comes under the same licence as the rest, the [GNU GPL, version 3](LICENSE).
