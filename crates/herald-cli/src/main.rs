//! CLI Herald : analyse locale d'un dossier, avec la même analyse que l'app de
//! bureau et l'app Android (bibliothèque `herald_desktop`) : mêmes règles,
//! mêmes exclusions (`.gitignore`, `herald.config.json`), même note.
//!
//!   herald [dossier]          analyse un dossier (défaut : ".")
//!   herald [dossier] --json   rapport JSON
//!   herald [dossier] --open   (Android / Termux) ouvre le rapport dans l'app Herald

use std::io::{IsTerminal, Write};
use std::path::{Path, PathBuf};

use serde_json::Value;

use herald_desktop::headless;

const WIDTH: usize = 76;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.iter().any(|a| a == "--help" || a == "-h") {
        print_help();
        return;
    }
    if args.iter().any(|a| a == "--version" || a == "-V") {
        println!("herald {}", env!("CARGO_PKG_VERSION"));
        return;
    }
    let as_json = args.iter().any(|a| a == "--json");
    let open_in_app = args.iter().any(|a| a == "--open");
    let target = args
        .iter()
        .find(|a| !a.starts_with('-'))
        .cloned()
        .unwrap_or_else(|| ".".to_string());

    let interactive = std::io::stderr().is_terminal();
    let on_progress = move |percent: u32, message: &str| {
        if interactive {
            let mut err = std::io::stderr().lock();
            write!(err, "\r\x1b[K{percent:>3} %  {message}").ok();
            err.flush().ok();
        }
    };
    let result = headless::analyze(Path::new(&target), &on_progress);
    if interactive {
        eprint!("\r\x1b[K");
    }

    let report = match result {
        Ok(report) => report,
        Err(failure) => {
            if as_json {
                println!(
                    "{}",
                    serde_json::json!({ "error": failure.message, "code": failure.code })
                );
            } else {
                eprintln!("herald : {}", failure.message);
            }
            std::process::exit(1);
        }
    };

    if as_json {
        println!("{}", serde_json::to_string_pretty(&report).unwrap());
    } else {
        print_human(&report);
    }
    if open_in_app {
        open_report_in_app(&report);
    }

    let critical = issues(&report).iter().any(|i| i["severity"] == "critical");
    if critical {
        std::process::exit(1);
    }
}

fn print_help() {
    println!(
        "herald {} — analyse de code déterministe, sans IA\n\n\
         Usage : herald [dossier] [options]\n\n\
         Options :\n  \
           --json       rapport JSON\n  \
           --open       ouvre le rapport dans l'app Android Herald (Termux)\n  \
           -V, --version\n  \
           -h, --help\n\n\
         Exclusions : .gitignore, dossiers générés (node_modules, target, build…) et\n\
         la clé « ignore » de herald.config.json à la racine du dossier analysé\n\
         (noms, chemins comme src/legacy, motifs comme *.min.js ou **/*.gen.ts).",
        env!("CARGO_PKG_VERSION")
    );
}

fn issues(report: &Value) -> Vec<Value> {
    report["issues"].as_array().cloned().unwrap_or_default()
}

fn severity_rank(severity: &str) -> u8 {
    match severity {
        "critical" => 0,
        "warning" => 1,
        _ => 2,
    }
}

fn print_human(report: &Value) {
    let issues = issues(report);
    let empty = Vec::new();
    let categories = report["categories"].as_array().unwrap_or(&empty);

    println!();
    for category in categories {
        let id = category["id"].as_str().unwrap_or_default();
        let mut items: Vec<&Value> = issues.iter().filter(|i| i["category"] == id).collect();
        if items.is_empty() {
            continue;
        }
        let label = category["label"].as_str().unwrap_or(id).to_uppercase();
        let prefix = format!(
            "== {label} ({}) · {}/100 {} ",
            items.len(),
            category["score"],
            category["grade"].as_str().unwrap_or_default()
        );
        let dashes = "=".repeat(WIDTH.saturating_sub(prefix.chars().count()));
        println!("{prefix}{dashes}\n");

        items.sort_by(|a, b| {
            severity_rank(a["severity"].as_str().unwrap_or_default())
                .cmp(&severity_rank(b["severity"].as_str().unwrap_or_default()))
                .then(a["file"].as_str().cmp(&b["file"].as_str()))
                .then(a["line"].as_u64().cmp(&b["line"].as_u64()))
        });
        for issue in items {
            let icon = match issue["severity"].as_str() {
                Some("critical") => "x",
                Some("warning") => "!",
                _ => "i",
            };
            let file = issue["file"].as_str().unwrap_or_default();
            let location = match issue["line"].as_u64() {
                Some(line) => format!("{file}:{line}"),
                None => file.to_owned(),
            };
            println!(
                "  {icon} {location:<40}  {:<40}  {}",
                issue["title"].as_str().unwrap_or_default(),
                issue["rule"].as_str().unwrap_or_default()
            );
        }
        println!();
    }

    let count = |severity: &str| issues.iter().filter(|i| i["severity"] == severity).count();
    let (critical, warnings, infos) = (count("critical"), count("warning"), count("info"));
    let marker = if critical > 0 {
        "x"
    } else if !issues.is_empty() {
        "!"
    } else {
        "ok"
    };
    let delta = match (report["score"].as_i64(), report["previousScore"].as_i64()) {
        (Some(now), Some(before)) if now != before => {
            format!("  ({:+} depuis la dernière analyse)", now - before)
        }
        _ => String::new(),
    };
    println!(
        "  {marker} {} problème(s) dans {} fichiers  ({critical} critiques, {warnings} avertissements, {infos} infos)",
        issues.len(),
        report["files"]
    );
    println!(
        "  Note {}/100 ({}){delta}",
        report["score"],
        report["grade"].as_str().unwrap_or_default()
    );
    println!();
}

/// Écrit le rapport JSON dans un fichier temporaire et le confie à
/// `termux-open`, qui le partage (via le fournisseur de contenu de Termux)
/// avec l'app Android Herald : celle-ci l'affiche avec son interface native.
fn open_report_in_app(report: &Value) {
    let dir = std::env::var_os("TMPDIR")
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let path = dir.join(format!("herald-report-{stamp}.json"));
    if let Err(e) = std::fs::write(&path, report.to_string()) {
        eprintln!("Impossible d'écrire le rapport {} : {e}", path.display());
        return;
    }
    let status = std::process::Command::new("termux-open")
        .args(["--view", "--content-type", "application/json"])
        .arg(&path)
        .status();
    match status {
        Ok(s) if s.success() => {}
        _ => eprintln!(
            "termux-open indisponible : ouvrez {} avec l'app Herald (paquet termux-tools requis).",
            path.display()
        ),
    }
}
