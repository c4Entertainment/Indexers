# The search engine

`source/` is [Rackett](https://github.com/Vladimir-0001/rackett) at commit `67c2ab5e4b314b52ea8323ed84518c275bcbeb06`,
changed on 28 and 29 December 2026. It is under the GNU General Public License, version 2 only (`source/LICENSE`), and is a
program of its own, run by the app. `app/src/main/jniLibs/arm64-v8a/librackett.so` is built from it.

What was changed:

- Only the Internet Archive's definition is built in, for its public-domain films and TV (`vendor`, `build.rs`).
- Definitions in the data folder's `definitions` are read at start, and one that cannot be read is left out
  (`src/builtin.rs`, `src/main.rs`).
- An answer compressed with gzip is read (`Cargo.toml`, `Cargo.lock`), and a date of "right now" is one
  (`src/cardigann_exec/filters.rs`).
- Any site without a sign-in may be opened through the browser; once it has to be, every page is, and the pages that came
  in time are kept (`src/builtin_runtime.rs`).

The app fetches definitions from Jackett's project when its owner asks for the list. The engine takes the ones it was
tested with (`READY_IDS`).

To build it, with the Android NDK 28 and its compiler as cargo's linker:

```sh
cargo build --release --locked --target aarch64-linux-android
```

Strip the program and put it at `app/src/main/jniLibs/arm64-v8a/librackett.so`.
