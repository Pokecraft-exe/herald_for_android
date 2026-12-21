# Herald pour Android

Herald tourne en natif sur Android, de deux façons qui partagent le même moteur Rust :

| | Quoi | Où |
|---|---|---|
| **App** | Interface Android native (Java, widgets du framework, thème Material clair/sombre) | [`android/app`](app) |
| **CLI** | Le binaire `herald`, compilé pour Android et lancé depuis [Termux](https://termux.dev) | [`android/termux`](termux) |

## Architecture

L'app et le CLI utilisent **le cœur de l'app de bureau** (`apps/desktop`, compilé sans
son interface GPUI : `default-features = false`) : mêmes règles corrigées (`rules/`),
même prise en compte du `.gitignore` et de `herald.config.json` (clé `ignore` : noms,
chemins depuis la racine et motifs `*`/`**`), même historique SQLite, même scan CVE (OSV).

```
┌────────────────────── App Android (Java) ──────────────────────┐
│ MainActivity      projets, alertes CVE, ajout d'un dossier      │
│ ProjectActivity   Vue d'ensemble · Problèmes · Plan · Patterns  │
│                   · Code · Dépendances ; export PDF / Markdown  │
│ GroupActivity / GroupPane   un problème, extraits, « corrigé »   │
│ FileActivity      code numéroté, problèmes en marge, édition    │
│ Rules… / RuleEdit…  règles officielles, « Mes règles », éditeur │
│ AlertsActivity, SettingsActivity, ReportActivity (rapport CLI)  │
│ Herald / HeraldNative  ── enveloppe Java des fonctions JNI      │
└──────────────────────────────┬─────────────────────────────────┘
                               │ JNI (JSON aller-retour)
┌──────────────────────────────▼─────────────────────────────────┐
│ crates/herald-jni   vues calculées en Rust (note projetée,     │
│                     points par correction, plan, patterns…)   │
│ apps/desktop (lib herald_desktop)  analyse, store, CVE, export │
│ crates/herald-engine               moteur (tree-sitter, DSL)   │
└────────────────────────────────────────────────────────────────┘
```

Tous les calculs viennent du modèle de l'app de bureau ; Java ne fait qu'afficher.

### Tablette et téléphone

- **Tablette** (plus petit côté ≥ 600 dp) : rail de navigation à gauche dans un projet,
  projets et alertes en grille, contenu centré. En paysage (≥ 720 dp de large), deux
  volets : liste des problèmes | détail, liste des règles | règle, éditeur de règle |
  vérification, vue d'ensemble en deux colonnes.
- **Téléphone** : une colonne, onglets en haut, vue d'ensemble allégée ; un problème,
  une règle ou un fichier s'ouvrent en plein écran.

### Dossiers

- Un dossier du stockage partagé est analysé **sur place** (accès à tous les fichiers
  demandé une fois) : les modifications faites dans l'app arrivent dans le dossier.
- Un dossier d'un autre fournisseur (Termux, cloud…) est **copié** dans l'app et
  resynchronisé avant chaque analyse ; un fichier modifié dans l'app y est réécrit.
- Pas de clonage Git ni de projet de démo, et pas d'onglet Versioning (lecture du dépôt) :
  il faudrait le binaire `git`, absent d'Android. Les vérifications Versioning tirées des
  fichiers restent dans les problèmes.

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
- APK de release signé avec une clé fixe si `HERALD_KEYSTORE_FILE` et
  `HERALD_KEYSTORE_PASSWORD` sont définis (alias `herald`, ou `HERALD_KEY_ALIAS`),
  sinon avec la clé de debug de la machine. En CI : secrets `HERALD_KEYSTORE` (keystore en
  base64) et `HERALD_KEYSTORE_PASSWORD`. Avec une clé fixe, chaque version s'installe
  par-dessus la précédente ; sans, il faut désinstaller l'ancienne.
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
herald . --json --open   # idem, en écrivant aussi le JSON dans le terminal
herald-open ~/storage/shared/projet   # l'app analyse elle-même un dossier partagé
```

`--open` écrit le rapport JSON et le passe à l'app avec `termux-open` : aucune
permission n'est nécessaire. `herald-open` (ou
`am start -a codes.herald.android.ANALYZE_PATH -e path <chemin>`) demande à l'app
d'analyser un chemin du stockage partagé ; elle demande alors l'accès à tous les fichiers.

Le CLI applique la même analyse que l'app (et que l'app de bureau) : un
`herald.config.json` à la racine du projet est respecté en entier, par exemple :

```json
{ "ignore": ["bin/", "include/json.hpp"], "rules": { "disable": ["long-line"] } }
```

Le rapport JSON (`--json`) suit le format v1 de l'app de bureau : `version`, `project`,
`path`, `score`, `grade`, `files`, `categories[]`, `issues[]` (`rule`, `title`,
`severity` critical/warning/info, `category`, `file`, `line`, `explanation`, `fix`).
Le CLI sort avec le code 1 s'il trouve un problème critique.
