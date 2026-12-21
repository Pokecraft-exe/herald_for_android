//! Polices embarquées (Inter, Space Grotesk, JetBrains Mono), pour l'interface
//! et l'export PDF.

macro_rules! embed {
    ($($path:literal),* $(,)?) => {
        &[$(($path, include_bytes!(concat!(env!("CARGO_MANIFEST_DIR"), "/assets/", $path)))),*]
    };
}

/// Polices de la charte Herald (licence SIL OFL 1.1, voir `assets/fonts/OFL.md`).
pub static FONTS: &[(&str, &[u8])] = embed![
    "fonts/inter-400.ttf",
    "fonts/inter-500.ttf",
    "fonts/inter-600.ttf",
    "fonts/inter-700.ttf",
    "fonts/space-grotesk-600.ttf",
    "fonts/space-grotesk-700.ttf",
    "fonts/jetbrains-mono-400.ttf",
    "fonts/jetbrains-mono-500.ttf",
];

/// Fichier d'une police embarquée (`"fonts/inter-400.ttf"`), pour l'export PDF.
pub fn font(path: &str) -> Option<&'static [u8]> {
    FONTS
        .iter()
        .find(|(name, _)| *name == path)
        .map(|(_, bytes)| *bytes)
}
