# Indexers

Searches the indexers you add and gives them to your other programs as one
[Torznab](https://torznab.github.io/spec-1.3-draft/) feed. For a Mac, Linux, a Raspberry Pi and Android.

**[c4entertainment.github.io/Indexers](https://c4entertainment.github.io/Indexers/)**

It comes with one indexer, the Internet Archive's public-domain films and TV. Every other one is yours to add: from a list
it fetches from the [Jackett](https://github.com/Jackett/Jackett) project when you ask for it, or by the address of a
Torznab feed. Indexers hosts and provides no content, and you are responsible for what you add and for having the right to
what you download.

## Install on a Mac, Linux or a Raspberry Pi

```sh
curl -fsSL https://github.com/c4Entertainment/Indexers/releases/latest/download/install.sh | sh
```

It asks for a username and password, then prints the address to open. Nothing else has to be installed, and it does not use
Docker. It starts with the computer: on a Mac, when you sign in.

It needs a 64-bit system. On Linux that is one with systemd and glibc, such as Raspberry Pi OS (64-bit), Debian, Ubuntu or
Fedora. Run it as yourself, not with `sudo`.

| | |
|---|---|
| Update | Run the same command again. Everything is kept. |
| New password | `curl -fsSL https://github.com/c4Entertainment/Indexers/releases/latest/download/install.sh \| sh -s -- --password` |
| Another port | the same, with `--port 8000` (it is 7985, or the next one free) |
| See whether it runs, stop it, start it | `--status`, `--stop`, `--start` |
| Remove it | `--uninstall` |

Everything is in `~/.indexers`. On a Mac, Indexers is also in your Applications folder and opens its page. Its feed answers the programs on your network that have its key. Do not open its port to the
internet.

A site that asks for a Cloudflare check cannot be searched on a computer. On Android you can pass the check in the app.

## Install on Android

Download [indexers.apk](https://github.com/c4Entertainment/Indexers/releases/latest/download/indexers.apk) and open it. It needs Android 11 or
later on a 64-bit ARM device. To update, install the newer APK over the old one.

On a Xiaomi, Redmi or POCO phone, allow `Autostart` when the app asks, or Indexers stays off after an update or a restart.

On Android the feed answers programs on the same device only, with its key.

## Updates

Once a day, while it is on, Indexers reads its latest version from [versions.json](https://c4entertainment.github.io/Indexers/versions.json). It sends
nothing, and installs nothing by itself. `Check Now`, on `Updates` in its settings, looks at once.

## Connect a program

Open Indexers, sign in, and press `Add indexer`. The Torznab address and the API key are on the same page: give both to any
program that takes a Torznab feed.

## Build

It needs JDK 21, and the Android SDK for the app.

```sh
./gradlew :app:installDebug     # the Android app
computer/package.sh             # the downloads for computers, on a Mac with Rust and Docker
```

- `indexers-servable/`: the feed and its pages, in plain Kotlin. `./gradlew :indexers-servable:test` runs its tests; those
  that need the engine run with `INDEXERS_ENGINE` set to a build of it for your computer.
- `app/`: the Android app, on [ServableKit](https://servablekit.github.io/docs/).
- `computer/`: the program for computers, on ServableKit too, with its installer.
- `docs/`: the web page.
- `engine/`: the search engine, with its source and what was changed in it.

## Connecting from another Android app

An app on the same device can ask to search this one. Start the activity for the action `torznab.action.CONNECT` with
`startActivityForResult`, and list the action in your manifest's `<queries>`. Once the owner allows it, the answer is
`RESULT_OK` with two text extras: `torznab.extra.ADDRESS` and `torznab.extra.API_KEY`.

## Licence

The search engine in `engine/source` is under the GNU General Public License, version 2 only. No licence has been chosen yet
for the rest.
