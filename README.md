# Indexers

An Android app that searches the indexers you add and gives them to your other programs as one
[Torznab](https://torznab.github.io/spec-1.3-draft/) feed.

It comes with one indexer, the Internet Archive's public-domain films and TV. Every other one is yours to add: from a list
the app fetches from the [Jackett](https://github.com/Jackett/Jackett) project when you ask for it, or by the address of a
Torznab feed. The app hosts and provides no content, and you are responsible for what you add and for having the right to
what you download.

The feed answers programs on the same device only, with its own key.

## Install

Download the APK from [Releases](https://github.com/c4Entertainment/Indexers/releases) and open it. It needs Android 11 or
later on a 64-bit ARM device. To update, install the newer APK over the old one.

## Build

It needs JDK 21 and the Android SDK.

```sh
./gradlew :app:installDebug
```

- `indexers-servable/`: the feed and its pages, in plain Kotlin. `./gradlew :indexers-servable:test` runs its tests; those
  that need the engine run with `INDEXERS_ENGINE` set to a build of it for your computer.
- `app/`: the Android app, on [ServableKit](https://servablekit.github.io/docs/).
- `engine/`: the search engine, with its source and what was changed in it.

## Connecting from another app

An app on the same device can ask to search this one. Start the activity for the action `torznab.action.CONNECT` with
`startActivityForResult`, and list the action in your manifest's `<queries>`. Once the owner allows it, the answer is
`RESULT_OK` with two text extras: `torznab.extra.ADDRESS` and `torznab.extra.API_KEY`.

## Licence

The search engine in `engine/source` is under the GNU General Public License, version 2 only. No licence has been chosen yet
for the rest.
