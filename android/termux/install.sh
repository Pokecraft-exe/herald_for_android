#!/data/data/com.termux/files/usr/bin/sh
# Compile et installe le CLI `herald` dans Termux, depuis ce dépôt.
#
#   sh android/termux/install.sh            # compile depuis les sources
#   HERALD_FAST=1 sh android/termux/install.sh   # sans LTO : plus rapide, moins de mémoire
#
# Le binaire est natif (aarch64/arm/x86_64-linux-android) : il tourne
# directement dans Termux, sans proot. `herald . --open` ouvre ensuite le
# rapport dans l'app Android Herald (termux-open, paquet termux-tools).
set -eu

if [ -z "${PREFIX:-}" ] || [ ! -d "$PREFIX" ]; then
    echo "Ce script est prévu pour Termux (variable PREFIX absente)." >&2
    exit 1
fi

REPO_ROOT=$(cd "$(dirname "$0")/../.." && pwd)

echo "==> Paquets Termux : rust, clang, make"
pkg install -y rust clang make binutils

if [ "${HERALD_FAST:-0}" = "1" ]; then
    export CARGO_PROFILE_RELEASE_LTO=off
    export CARGO_PROFILE_RELEASE_CODEGEN_UNITS=16
fi

echo "==> Compilation de herald (quelques minutes la première fois)"
cd "$REPO_ROOT"
cargo build --release --locked -p herald-cli

install -m 755 "$REPO_ROOT/target/release/herald" "$PREFIX/bin/herald"
install -m 755 "$REPO_ROOT/android/termux/herald-open" "$PREFIX/bin/herald-open"

echo
echo "herald installé : $PREFIX/bin/herald"
herald --version
echo
echo "Essayez :  herald .          (analyse le dossier courant)"
echo "           herald . --open   (ouvre le rapport dans l'app Herald)"
