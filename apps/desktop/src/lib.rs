//! Cœur de Herald Desktop, sans interface : analyse locale (`engine`), modèle
//! du rapport (`model`), historique SQLite (`store`), export PDF / Markdown
//! (`export`) et ligne de commande sans fenêtre (`headless`).
//!
//! L'interface GPUI (binaire `herald-desktop`, fonctionnalité `ui`) et l'app
//! Android (`crates/herald-jni`) s'appuient tous deux sur cette bibliothèque :
//! mêmes règles, mêmes notes, même historique.

pub mod engine;
pub mod export;
pub mod fonts;
pub mod headless;
pub mod model;
pub mod paths;
pub mod service;
pub mod store;
pub mod text;
pub mod time;

/// Version de l'app (`version` de `Cargo.toml`).
pub const VERSION: &str = env!("CARGO_PKG_VERSION");
