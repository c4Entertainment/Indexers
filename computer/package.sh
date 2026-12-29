#!/bin/sh
# Makes what is released for computers, on a Mac with Rust and Docker, into build/release:
#
#   computer/package.sh        everything: the engine for each computer, a download for each, and install.sh with their sums
#
# Each download has Java of its own, so nothing else has to be installed.
set -eu
cd "$(dirname "$0")/.."
fail() { echo "$*" >&2; exit 1; }
out="$PWD/build/release" kept="$PWD/build/package"
version="$(sed -n 's/^version = "\(.*\)"/\1/p' computer/build.gradle.kts)"
java=21.0.13.1+2
modules=java.base,java.logging,java.management,java.naming,java.sql,java.xml,jdk.crypto.ec,jdk.net,jdk.unsupported
rm -rf "$out"; mkdir -p "$out" "$kept"

echo "The engine"
# Without the folders of the computer it is built on, which the compiler would leave in it.
(cd engine/source && RUSTFLAGS="--remap-path-prefix=$HOME=/build" CARGO_TARGET_DIR="$kept/cargo" cargo build --release --locked --target aarch64-apple-darwin --target x86_64-apple-darwin) >"$kept/engine-macos.log" 2>&1 || fail "It does not build: $kept/engine-macos.log"
for computer in macos-arm64:aarch64 macos-x64:x86_64; do
    cp "$kept/cargo/${computer#*:}-apple-darwin/release/rackett" "$kept/rackett-${computer%%:*}"
    strip "$kept/rackett-${computer%%:*}"
done
for computer in linux-arm64:arm64 linux-x64:amd64; do
    docker build --platform "linux/${computer#*:}" -f computer/engine.Dockerfile -o "type=local,dest=$kept/${computer%%:*}" engine/source >"$kept/engine-${computer%%:*}.log" 2>&1 || fail "It does not build: $kept/engine-${computer%%:*}.log"
    mv "$kept/${computer%%:*}/rackett" "$kept/rackett-${computer%%:*}"
done

echo "The program"
./gradlew :computer:clean :computer:installDist --console=plain -Dmaven.repo.local="$kept/none" >"$kept/gradle.log" 2>&1 || fail "It does not build: $kept/gradle.log"

jdk() { # computer: its JDK's folder, fetched once and checked
    case "$1" in macos-*) os=mac ;; *) os=linux ;; esac
    case "$1" in *-arm64) arch=aarch64 ;; *) arch=x64 ;; esac
    if [ ! -d "$kept/jdk-$java-$1" ]; then
        name="OpenJDK21U-jdk_${arch}_${os}_hotspot_$(echo "$java" | tr + _).tar.gz"
        from="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-$(echo "$java" | sed 's/+/%2B/')/$name"
        curl -fsSL -o "$kept/$name" "$from" && curl -fsSL -o "$kept/$name.sha256.txt" "$from.sha256.txt" || fail "Java could not be fetched: $from"
        (cd "$kept" && shasum -a 256 -c "$name.sha256.txt" >/dev/null) || fail "Java is not what it should be: $name"
        mkdir "$kept/unpacked" && tar -xzf "$kept/$name" -C "$kept/unpacked" --strip-components 1 && mv "$kept/unpacked" "$kept/jdk-$java-$1"
        rm "$kept/$name" "$kept/$name.sha256.txt"
    fi
    if [ "$os" = mac ]; then echo "$kept/jdk-$java-$1/Contents/Home"; else echo "$kept/jdk-$java-$1"; fi
}
case "$(uname -m)" in arm64) here=macos-arm64 ;; *) here=macos-x64 ;; esac
jlink="$(jdk "$here")/bin/jlink"
sums=""
for computer in macos-arm64 macos-x64 linux-arm64 linux-x64; do
    folder="$kept/$computer/indexers"
    rm -rf "$kept/$computer"; mkdir -p "$folder"
    jmods="$(jdk "$computer")/jmods"
    "$jlink" --module-path "$jmods" --add-modules "$modules" --strip-java-debug-attributes --no-header-files --no-man-pages --compress zip-6 --output "$folder/java"
    cp computer/indexers computer/NOTICE "$folder/"
    case "$computer" in macos-*) cp computer/Indexers.icns "$folder/" ;; esac
    cp engine/source/LICENSE "$folder/rackett-LICENSE"
    cp "$kept/rackett-$computer" "$folder/rackett"
    cp -R computer/build/install/indexers/lib "$folder/lib"
    tar --no-xattrs --no-mac-metadata -czf "$out/indexers-$version-$computer.tar.gz" --uid 0 --gid 0 -C "$kept/$computer" indexers
    sums="$sums $computer:$(shasum -a 256 "$out/indexers-$version-$computer.tar.gz" | cut -d' ' -f1)"
    echo "  $computer $(du -h "$out/indexers-$version-$computer.tar.gz" | cut -f1)"
done
sed -e "s|^VERSION=.*|VERSION=$version|" -e "s|^SUMS=.*|SUMS=\"${sums# }\"|" computer/install.sh >"$out/install.sh"
chmod +x "$out/install.sh"
for made in "$out"/*.tar.gz; do
    if tar -xzOf "$made" | LC_ALL=C grep -aq "$HOME"; then fail "$made names the person who built it."; fi
done
echo "$out"
