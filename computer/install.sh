#!/bin/sh
# Installs Indexers on a Mac or Linux, for you alone and without an administrator's password, and starts it now and
# whenever the computer does. Run again, it is the update: it asks nothing and keeps everything.
#
#   curl -fsSL https://github.com/c4Entertainment/Indexers/releases/latest/download/install.sh | sh
#   … | sh -s -- --port N                      the port to answer on (7985, or the next one free)
#   … | sh -s -- --password                    a new password for the owner
#   … | sh -s -- --status | --stop | --start | --uninstall [--yes]
#
# Everything is in ~/.indexers: program/, data/ and indexers.log. A Mac also gets Indexers in the person's Applications
# folder, which opens its page. INDEXERS_OWNER and INDEXERS_PASSWORD set the account
# unasked. Everything here is a function until the last line, so a download cut short runs nothing.
set -eu

VERSION=
SUMS=""
FROM="${INDEXERS_FROM:-https://github.com/c4Entertainment/Indexers/releases/download/v$VERSION}"
HOME_FOLDER="$HOME/.indexers"
PROGRAM="$HOME_FOLDER/program" DATA="$HOME_FOLDER/data" LOG="$HOME_FOLDER/indexers.log" SETTINGS="$HOME_FOLDER/settings"
LABEL=com.c4entertainment.indexers
AGENT="$HOME/Library/LaunchAgents/$LABEL.plist"
SHORTCUT="$HOME/Applications/Indexers.app"
UNIT="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/indexers.service"

say() { printf '%s\n' "$*"; }
fail() { printf '%s\n' "$*" >&2; exit 1; }
terminal() { (: </dev/tty) 2>/dev/null; }

computer() {
    case "$(uname -s)" in
        Darwin) OS=macos ;;
        Linux) OS=linux ;;
        *) fail "Indexers runs on a Mac and on Linux." ;;
    esac
    case "$(uname -m)" in
        arm64 | aarch64) ARCH=arm64 ;;
        x86_64 | amd64) ARCH=x64 ;;
        *) fail "Indexers needs a 64-bit computer. This one is $(uname -m)." ;;
    esac
    # A terminal under Rosetta says x86_64 on Apple's own processors.
    if [ "$OS" = macos ] && [ "$(sysctl -n hw.optional.arm64 2>/dev/null || echo 0)" = 1 ]; then ARCH=arm64; fi
    [ "$(id -u)" != 0 ] || fail "Run this as yourself, without sudo."
    if [ "$OS" = linux ]; then
        # A Raspberry Pi can have a 64-bit kernel under a 32-bit system.
        [ "$(getconf LONG_BIT)" = 64 ] || fail "Indexers needs a 64-bit system. This one is 32-bit."
        if ldd --version 2>&1 | grep -qi musl; then fail "Indexers needs a system with glibc, such as Debian, Ubuntu or Fedora."; fi
        command -v systemctl >/dev/null 2>&1 || fail "Indexers needs systemd to run in the background."
        # Over ssh or su these can be missing.
        export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
    fi
}

installed() { [ -f "$SETTINGS" ]; }
need_installed() { installed || fail "Indexers is not installed here."; }
kept_port() { sed -n 's/^port=//p' "$SETTINGS"; }

# ---------------------------------------------------------------- the service
service_write() { # port
    if [ "$OS" = macos ]; then
        mkdir -p "$(dirname "$AGENT")"
        cat >"$AGENT" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>Label</key><string>$LABEL</string>
<key>ProgramArguments</key><array><string>$(xml "$PROGRAM/indexers")</string></array>
<key>EnvironmentVariables</key><dict>
<key>KIT_DATA</key><string>$(xml "$DATA")</string>
<key>KIT_PORT</key><string>$1</string>
</dict>
<key>RunAtLoad</key><true/>
<key>KeepAlive</key><true/>
<key>StandardOutPath</key><string>$(xml "$LOG")</string>
<key>StandardErrorPath</key><string>$(xml "$LOG")</string>
</dict></plist>
EOF
    else
        mkdir -p "$(dirname "$UNIT")"
        cat >"$UNIT" <<EOF
[Unit]
Description=Indexers

[Service]
ExecStart="$PROGRAM/indexers"
Environment="KIT_DATA=$DATA" "KIT_PORT=$1"
Restart=always
RestartSec=3
# Java ends so when it is asked to stop.
SuccessExitStatus=143
StandardOutput=append:$LOG
StandardError=append:$LOG

[Install]
WantedBy=default.target
EOF
    fi
}
xml() { printf '%s' "$1" | sed 's/&/\&amp;/g; s/</\&lt;/g; s/>/\&gt;/g'; }
service_start() {
    if [ "$OS" = macos ]; then
        launchctl enable "gui/$(id -u)/$LABEL" 2>/dev/null || true
        launchctl bootstrap "gui/$(id -u)" "$AGENT" 2>/dev/null || launchctl kickstart "gui/$(id -u)/$LABEL" 2>/dev/null ||
            fail "Indexers could not be started. On a Mac, run this in a window of the person signed in, not over ssh."
    else
        systemctl --user daemon-reload || fail "Your systemd does not answer. Sign in as yourself, not with su, and run this again."
        systemctl --user enable --quiet --now indexers || fail "Indexers could not be started: journalctl --user -u indexers"
    fi
}
service_stop() {
    if [ "$OS" = macos ]; then
        launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
        i=0
        while launchctl print "gui/$(id -u)/$LABEL" >/dev/null 2>&1; do i=$((i + 1)); [ "$i" -lt 30 ] || break; sleep 1; done
    else
        systemctl --user disable --quiet --now indexers 2>/dev/null || true
    fi
}
# On Linux a person's own services end when they sign out, unless this is on.
stays_on() {
    [ "$OS" = linux ] || return 0
    [ "$(loginctl show-user "$(id -un)" --property=Linger --value 2>/dev/null || true)" != yes ] || return 0
    loginctl enable-linger 2>/dev/null </dev/null && return 0
    if terminal && command -v sudo >/dev/null 2>&1; then
        say "Your password is needed once, so that Indexers runs while you are signed out."
        sudo loginctl enable-linger "$(id -un)" </dev/tty && return 0
    fi
    say "Indexers will stop when you sign out. To keep it running: sudo loginctl enable-linger $(id -un)"
}

# ---------------------------------------------------------------- Indexers in Finder and Spotlight, on a Mac
# Another program of that name is never written over or removed.
shortcut_ours() { grep -q "<string>$LABEL.shortcut</string>" "$SHORTCUT/Contents/Info.plist" 2>/dev/null; }
shortcut_write() { # port
    [ "$OS" = macos ] || return 0
    if [ -e "$SHORTCUT" ] && ! shortcut_ours; then return 0; fi
    mkdir -p "$SHORTCUT/Contents/MacOS" "$SHORTCUT/Contents/Resources" || return 0
    cp "$PROGRAM/Indexers.icns" "$SHORTCUT/Contents/Resources/Indexers.icns" || return 0
    printf '#!/bin/sh\nexec /usr/bin/open "http://localhost:%s/"\n' "$1" >"$SHORTCUT/Contents/MacOS/open-indexers" || return 0
    chmod +x "$SHORTCUT/Contents/MacOS/open-indexers"
    cat >"$SHORTCUT/Contents/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>open-indexers</string>
<key>CFBundleIconFile</key><string>Indexers</string>
<key>CFBundleIdentifier</key><string>$LABEL.shortcut</string>
<key>CFBundleName</key><string>Indexers</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleShortVersionString</key><string>$VERSION</string>
<key>LSUIElement</key><true/>
</dict></plist>
EOF
    touch "$SHORTCUT"
}
shortcut_remove() { if [ "$OS" = macos ] && shortcut_ours; then rm -rf "$SHORTCUT"; fi; }

# ---------------------------------------------------------------- the steps
answers() { curl -fs --max-time 3 "http://127.0.0.1:$1/api/hello" 2>/dev/null | grep -q '"indexers"'; } # port
taken() { # port
    if [ "$OS" = macos ]; then lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; else ss -Hltn "sport = :$1" 2>/dev/null | grep -q .; fi
}
choose_port() {
    if [ -n "$port_given" ]; then
        case "$port_given" in *[!0-9]* | "") fail "--port takes a number from 1024 to 65535." ;; esac
        if [ "$port_given" -lt 1024 ] || [ "$port_given" -gt 65535 ]; then fail "--port takes a number from 1024 to 65535."; fi
        port="$port_given"
        if installed && [ "$port" = "$(kept_port)" ]; then return 0; fi
        if taken "$port"; then fail "Port $port is in use on this computer."; fi
    elif installed; then
        port="$(kept_port)"
    else
        port=7985
        while taken "$port"; do port=$((port + 1)); done
    fi
}
address() {
    if [ "$OS" = macos ]; then
        own="$(ipconfig getifaddr "$(route -n get default 2>/dev/null | sed -n 's/.*interface: //p')" 2>/dev/null || true)"
    else
        own="$(ip -4 route get 1.1.1.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p')"
    fi
    printf 'http://%s:%s' "${own:-127.0.0.1}" "$1"
}
fetch() {
    [ -n "$VERSION" ] || fail "This is the installer's source. Use the one at github.com/c4Entertainment/Indexers/releases."
    sum=""
    for one in $SUMS; do case "$one" in "$OS-$ARCH:"*) sum="${one#*:}" ;; esac; done
    [ -n "$sum" ] || fail "There is no Indexers for this computer ($OS-$ARCH)."
    new="$HOME_FOLDER/new"
    rm -rf "$new"; mkdir -p "$new"
    say "Downloading Indexers ${VERSION}…"
    curl -fL --progress-bar -o "$new/indexers.tar.gz" "$FROM/indexers-$VERSION-$OS-$ARCH.tar.gz" || fail "Indexers could not be downloaded. Check that this computer is online, then run this again."
    if command -v sha256sum >/dev/null 2>&1; then got="$(sha256sum "$new/indexers.tar.gz")"; else got="$(shasum -a 256 "$new/indexers.tar.gz")"; fi
    [ "${got%% *}" = "$sum" ] || fail "The download is damaged. Run this again."
    tar -xzf "$new/indexers.tar.gz" -C "$new" || fail "The download could not be unpacked. Is the disk full?"
    KIT_DATA="$DATA" "$new/indexers/java/bin/java" -version >/dev/null 2>&1 || fail "Indexers does not run on this system."
}
owner() { # sets the account, or a new password
    if [ -n "${INDEXERS_PASSWORD:-}" ]; then
        if [ -f "$DATA/owner.json" ]; then printf '%s\n' "$INDEXERS_PASSWORD"; else printf '%s\n%s\n' "${INDEXERS_OWNER:-$(id -un)}" "$INDEXERS_PASSWORD"; fi |
            KIT_DATA="$DATA" "$PROGRAM/indexers" owner >/dev/null
        return
    fi
    terminal || fail "Run this in a terminal, or set INDEXERS_OWNER and INDEXERS_PASSWORD."
    until KIT_DATA="$DATA" "$PROGRAM/indexers" owner </dev/tty >/dev/tty 2>&1; do
        tries=$((${tries:-0} + 1)); [ "$tries" -lt 5 ] || fail "The account was not set. Run this again."
    done
}
install() {
    updating=false
    if installed; then updating=true; fi
    if [ "$updating" = false ] && [ -z "${INDEXERS_PASSWORD:-}" ]; then terminal || fail "Run this in a terminal, or set INDEXERS_OWNER and INDEXERS_PASSWORD."; fi
    choose_port
    mkdir -p "$DATA"; chmod 700 "$HOME_FOLDER"
    fetch
    # The one before is put back where the new one does not answer.
    service_stop
    rm -rf "$HOME_FOLDER/before"
    if [ -d "$PROGRAM" ]; then mv "$PROGRAM" "$HOME_FOLDER/before"; fi
    mv "$new/indexers" "$PROGRAM"; rm -rf "$new"
    if [ ! -f "$DATA/owner.json" ]; then
        if [ -z "${INDEXERS_PASSWORD:-}" ]; then say "Choose the username and password you will sign in with. The password needs at least 8 characters."; fi
        owner || fail "The account was not set. Run this again."
    fi
    : >"$LOG"
    service_write "$port"
    service_start
    i=0
    until answers "$port"; do
        i=$((i + 1))
        if [ "$i" -gt 60 ]; then
            service_stop
            if [ -d "$HOME_FOLDER/before" ]; then
                rm -rf "$PROGRAM"; mv "$HOME_FOLDER/before" "$PROGRAM"
                service_write "$(kept_port)"; service_start
                fail "The new version did not start, so the one before is running again. Its log: $LOG"
            fi
            fail "Indexers did not start. Its log: $LOG"
        fi
        sleep 1
    done
    printf 'port=%s\nversion=%s\n' "$port" "$VERSION" >"$SETTINGS"
    rm -rf "$HOME_FOLDER/before"
    shortcut_write "$port" || true
    stays_on
    url="$(address "$port")"
    if [ "$updating" = true ]; then printf '\nIndexers is up to date:\n\n    %s\n\n' "$url"; return 0; fi
    printf '\nIndexers is running:\n\n    %s\n\nSign in there and press Add indexer. The address and key for your other programs are on the same page.\n' "$url"
    if [ "$OS" = macos ] && terminal; then open "$url" 2>/dev/null || true; fi
}
password() {
    need_installed
    owner || fail "The password was not changed."
    service_stop; service_start
    say "The password is changed."
}
status() {
    need_installed
    if answers "$(kept_port)"; then say "Indexers $(sed -n 's/^version=//p' "$SETTINGS") is running: $(address "$(kept_port)")"; else say "Indexers is not running."; fi
}
uninstall() {
    # What a first install that failed left is removed too.
    [ -d "$HOME_FOLDER" ] || fail "Indexers is not installed here."
    say "This removes Indexers, its account and the indexers you added."
    if [ "$yes" = false ]; then
        terminal || fail "Add --yes to remove it without being asked."
        printf 'Remove it? [y/N] ' >/dev/tty; read -r answer </dev/tty || answer=""
        case "$answer" in [Yy]*) ;; *) say "Nothing was removed."; return 0 ;; esac
    fi
    service_stop
    if [ "$OS" = macos ]; then rm -f "$AGENT"; else rm -f "$UNIT"; systemctl --user daemon-reload 2>/dev/null || true; fi
    shortcut_remove
    rm -rf "$HOME_FOLDER"
    say "Removed Indexers."
}

main() {
    doing=install port_given="" yes=false
    while [ $# -gt 0 ]; do
        case "$1" in
            --port) [ $# -gt 1 ] || fail "--port takes a number."; port_given="$2"; shift ;;
            --password | --status | --stop | --start | --uninstall) doing="${1#--}" ;;
            --yes) yes=true ;;
            *) fail "Not known: $1. It takes --port N, --password, --status, --stop, --start, --uninstall and --yes." ;;
        esac
        shift
    done
    computer
    case "$doing" in
        stop) need_installed; service_stop; say "Indexers is stopped." ;;
        start) need_installed; service_start; say "Indexers is started." ;;
        *) "$doing" ;;
    esac
}
main "$@"
