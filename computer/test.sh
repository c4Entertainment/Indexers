#!/bin/sh
# The installer, tried for real on this computer over what package.sh made: install, update, password, a damaged download,
# an update that does not start, and removal. For a computer without Indexers, or a throwaway one.
#
#   computer/test.sh FOLDER     the folder with install.sh and the downloads (build/release)
set -eu
out="$(cd "$1" && pwd)"
[ ! -e "$HOME/.indexers" ] || { echo "Indexers is installed here: not tried."; exit 1; }
[ ! -e "$HOME/Applications/Indexers.app" ] || { echo "There is an Indexers in Applications: not tried."; exit 1; }
work="$(mktemp -d)"
export INDEXERS_FROM="file://$out" INDEXERS_OWNER=tester INDEXERS_PASSWORD=installer-test-1
finish() { INDEXERS_FROM="file://$out" sh "$out/install.sh" --uninstall --yes >/dev/null 2>&1 || true; rm -rf "$work"; }
trap finish EXIT
ok() { echo "ok: $1"; }
wrong() { echo "WRONG: $1"; tail -5 "$HOME/.indexers/indexers.log" 2>/dev/null || true; exit 1; }
run() { sh "$out/install.sh" "$@" >"$work/said" 2>&1; }
base() { echo "http://127.0.0.1:$(sed -n 's/^port=//p' "$HOME/.indexers/settings")"; }
signs_in() { rm -f "$work/jar"; [ "$(curl -s -c "$work/jar" -b "$work/jar" -H "Origin: $(base)" --data "username=tester&password=$1" -o /dev/null -w '%{redirect_url}' "$(base)/signin" | grep -cv signin)" = 1 ]; }
key() { cat "$(find "$HOME/.indexers/data" -name key -type f | head -1)"; }

run || { cat "$work/said"; wrong "installs"; }
grep -q "is running" "$work/said" || wrong "says where it is"; ok "installs and answers"
signs_in installer-test-1 || wrong "signs in"; ok "signs in"
[ "$(curl -s -o /dev/null -w '%{http_code}' "$(base)/torznab/api?t=caps&apikey=$(key)")" = 200 ] || wrong "the feed answers"; ok "the feed answers with its key"
before="$(key)"
run || { cat "$work/said"; wrong "updates"; }
grep -q "is up to date" "$work/said" || wrong "says it is an update"
[ "$(key)" = "$before" ] && signs_in installer-test-1 || wrong "keeps its account and key"; ok "updates and keeps everything"
INDEXERS_PASSWORD=installer-test-2 run --password || wrong "changes the password"
i=0; until curl -fs "$(base)/api/hello" >/dev/null; do i=$((i + 1)); [ "$i" -lt 30 ] || wrong "answers after the password"; sleep 1; done
signs_in installer-test-2 || wrong "signs in with the new password"
if signs_in installer-test-1; then wrong "the old password still works"; fi; ok "changes the password"
run --stop; if curl -fs --max-time 2 "$(base)/api/hello" >/dev/null; then wrong "stops"; fi
run --start; i=0; until curl -fs "$(base)/api/hello" >/dev/null; do i=$((i + 1)); [ "$i" -lt 30 ] || wrong "starts"; sleep 1; done; ok "stops and starts"

# A download that is not what it should be.
mkdir "$work/bad"; for one in "$out"/indexers-*.tar.gz; do echo damaged >"$work/bad/$(basename "$one")"; done
if INDEXERS_FROM="file://$work/bad" run; then wrong "takes a damaged download"; fi
grep -q damaged "$work/said" && curl -fs "$(base)/api/hello" >/dev/null || wrong "keeps running after a damaged download"; ok "refuses a damaged download, and the one before runs on"

# A new version that does not start.
mkdir "$work/broken"; sums=""
for one in "$out"/indexers-*.tar.gz; do
    rm -rf "$work/indexers"; tar -xzf "$one" -C "$work"; printf '#!/bin/sh\nexit 1\n' >"$work/indexers/indexers"
    name="$(basename "$one")"; COPYFILE_DISABLE=1 tar -czf "$work/broken/$name" -C "$work" indexers
    if command -v sha256sum >/dev/null 2>&1; then sum="$(sha256sum "$work/broken/$name")"; else sum="$(shasum -a 256 "$work/broken/$name")"; fi
    computer="$(echo "$name" | sed 's/indexers-[0-9.]*-\(.*\)\.tar\.gz/\1/')"; sums="$sums $computer:${sum%% *}"
done
sed "s|^SUMS=.*|SUMS=\"${sums# }\"|" "$out/install.sh" >"$work/install.sh"
if INDEXERS_FROM="file://$work/broken" sh "$work/install.sh" >"$work/said" 2>&1; then wrong "says a broken version is installed"; fi
grep -q "the one before is running again" "$work/said" || { cat "$work/said"; wrong "goes back"; }
i=0; until curl -fs "$(base)/api/hello" >/dev/null; do i=$((i + 1)); [ "$i" -lt 30 ] || wrong "runs again after going back"; sleep 1; done; ok "goes back to the one before when the new one does not start"

shortcut="$HOME/Applications/Indexers.app"
if [ "$(uname -s)" = Darwin ]; then
    plutil -lint -s "$shortcut/Contents/Info.plist" && [ -s "$shortcut/Contents/Resources/Indexers.icns" ] || wrong "is in Applications"
    grep -q ":$(base | sed 's/.*://')/" "$shortcut/Contents/MacOS/open-indexers" || wrong "opens its own page from Applications"; ok "is in Applications"
fi

old="$(base)"
run --uninstall --yes || wrong "is removed"
[ ! -e "$HOME/.indexers" ] || wrong "leaves its folder"
[ ! -e "$shortcut" ] || wrong "stays in Applications"
if curl -fs --max-time 2 "$old/api/hello" >/dev/null; then wrong "runs on after removal"; fi
if pgrep -f "$HOME/.indexers" >/dev/null; then wrong "leaves something running"; fi; ok "is removed with nothing left"
echo "All passed."
