//! Parcours des fichiers à analyser, partagé entre le CLI `herald` et la
//! bibliothèque Android (`herald-jni`).

use std::fs;
use std::path::Path;

use walkdir::{DirEntry, WalkDir};

use herald_engine::config::Config;
use herald_engine::dependencies::manifest;
use herald_engine::language::Language;
use herald_engine::types::FileInput;

pub fn collect_files(path: &str, config: &Config) -> Vec<FileInput> {
    let p = Path::new(path);
    if p.is_file() {
        return read_file(p).into_iter().collect();
    }
    WalkDir::new(p)
        .into_iter()
        .filter_entry(|e| !is_hidden(e) && !is_ignored(e.path(), &config.ignore))
        .filter_map(|e| e.ok())
        .filter(|e| e.file_type().is_file())
        .map(|e| {
            let path = e.path();
            let code = if is_supported(path) || is_manifest(path) {
                fs::read_to_string(path).unwrap_or_default()
            } else {
                String::new()
            };
            FileInput {
                path: path.display().to_string(),
                code,
            }
        })
        .collect()
}

pub fn is_supported(p: &Path) -> bool {
    Language::from_path(&p.display().to_string()).is_some()
}

pub fn is_manifest(p: &Path) -> bool {
    p.to_str().is_some_and(manifest::is_manifest)
}

fn is_ignored(path: &Path, patterns: &[String]) -> bool {
    patterns.iter().any(|pat| {
        let pat = pat.trim_matches('/');
        !pat.is_empty() && path.components().any(|c| c.as_os_str() == pat)
    })
}

fn is_hidden(entry: &DirEntry) -> bool {
    entry.file_type().is_dir()
        && entry
            .file_name()
            .to_str()
            .map(|s| s != "." && s.starts_with('.'))
            .unwrap_or(false)
}

fn read_file(p: &Path) -> Option<FileInput> {
    let code = fs::read_to_string(p).ok()?;
    Some(FileInput {
        path: p.display().to_string(),
        code,
    })
}
