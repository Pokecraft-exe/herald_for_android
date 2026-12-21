# Herald pour Android

Herald tourne en natif sur Android, de deux façons qui partagent le même moteur Rust :

| | Quoi | Où |
|---|---|---|
| **App** | Interface Android native (Java, widgets du framework, thème Material clair/sombre) | [`android/app`](app) |
| **CLI** | Le binaire `herald`, compilé pour Android et lancé depuis [Termux](https://termux.dev) | [`android/termux`](termux) |

## Architecture

```
┌──────────────── App Android (Java) ────────────────┐
│ MainActivity, TermuxActivity   interface native    │
│ AnalysisSession                fil d'analyse, état │
│ SourceCollector                lecture SAF → JSON  │
│ HeraldNative  ── enveloppe Java des fonctions JNI  │
└───────────────────────┬────────────────────────────┘
                        │ JNI (JSON aller-retour)
┌───────────────────────▼────────────────────────────┐
│ crates/herald-jni   libherald_jni.so (cdylib Rust) │
│ crates/herald-engine  le moteur (tree-sitter, règles)│
└────────────────────────────────────────────────────┘
```

- **`HeraldNative`** est l'enveloppe Java : `analyze(requestJson, configJson)`,
  `analyzePath(path)`, `isAnalyzable(path)`, `progress()`, `version()`. La requête
  est un `AnalyzeRequest` et la réponse le même JSON que `herald --json`.
- L'app lit les fichiers via le **Storage Access Framework** (choix d'un dossier ou d'un
  fichier, sans permission de stockage), puis les confie au moteur. Mêmes règles que le
  CLI : dossiers cachés ignorés, `herald.config.json` respecté.
- Le rapport s'affiche dans une interface native : note et score, compteurs par gravité,
  filtres par catégorie et gravité, relevés groupés par fichier, détail avec l'extrait de
  code surligné. Partage du résumé, export du rapport JSON, « Réanalyser » le dernier dossier.

## Compiler l'APK

Prérequis : JDK 17+, SDK Android (plateforme 35), NDK, Rust et
[cargo-ndk](https://github.com/bbqsrc/cargo-ndk) :

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk

cd android
./gradlew assembleDebug          # compile aussi le moteur (tâche cargoBuild)
adb install app/build/outputs/apk/debug/app-debug.apk
```

- `-PheraldAbis=arm64-v8a` limite la compilation à une ABI (plus rapide en développement).
- `-PskipCargo` saute la compilation Rust (bibliothèques déjà présentes).
- La CI ([`android.yml`](../.github/workflows/android.yml)) produit l'APK et le binaire
  Termux en artefacts.

## CLI dans Termux

Depuis Termux, compilez le CLI une fois :

```bash
pkg install -y git
git clone https://github.com/pokecraft-exe/herald_for_android ~/herald
sh ~/herald/android/termux/install.sh       # HERALD_FAST=1 : sans LTO, moins de mémoire
```

Ou utilisez le binaire précompilé de la CI (`herald-termux-aarch64.tar.gz`) :

```bash
tar -xzf herald-termux-aarch64.tar.gz -C $PREFIX/bin
```

Puis :

```bash
herald .                 # analyse le dossier courant, dans le terminal
herald src/ --json       # sortie JSON
herald . --open          # ouvre le rapport dans l'app Herald (interface native)
herald-open ~/storage/shared/projet   # l'app analyse elle-même un dossier partagé
```

`--open` écrit le rapport JSON et le passe à l'app avec `termux-open` : aucune
permission n'est nécessaire. `herald-open` (ou
`am start -a codes.herald.android.ANALYZE_PATH -e path <chemin>`) demande à l'app
d'analyser un chemin du stockage partagé ; elle demande alors l'accès à tous les fichiers.
