//! CLI Herald : analyse locale de code avec le moteur open source `herald-engine`.
//!
//!   herald [chemin]          analyse un fichier ou un dossier (défaut : ".")
//!   herald [chemin] --json   sortie JSON
//!   herald [chemin] --open   (Android / Termux) ouvre le rapport dans l'app Herald

use std::path::Path;

use herald_engine::config::Config;
use herald_engine::types::{AnalyzeRequest, Severity};

use herald_cli::collect_files;

const WIDTH: usize = 76;

#[tokio::main]
async fn main() {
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
        .find(|a| !a.starts_with("--"))
        .cloned()
        .unwrap_or_else(|| ".".to_string());

    let config = Config::load(Path::new("."));
    let files = collect_files(&target, &config);
    if files.is_empty() {
        eprintln!("Aucun fichier supporté à : {target}");
        std::process::exit(1);
    }

    let request = AnalyzeRequest { files, git: None };
    let response = herald_engine::analyze(&request, &config).await;

    if as_json {
        println!("{}", serde_json::to_string_pretty(&response).unwrap());
    } else {
        print_human(&response);
    }
    if open_in_app {
        open_report_in_app(&response);
    }

    if response.score.errors > 0 {
        std::process::exit(1);
    }
}

fn print_help() {
    println!(
        "herald {} — analyse de code déterministe, sans IA\n\n\
         Usage : herald [chemin] [options]\n\n\
         Options :\n  \
           --json       sortie JSON\n  \
           --open       ouvre le rapport dans l'app Android Herald (Termux)\n  \
           -V, --version\n  \
           -h, --help",
        env!("CARGO_PKG_VERSION")
    );
}

/// Écrit le rapport JSON dans un fichier temporaire et le confie à
/// `termux-open`, qui le partage (via le fournisseur de contenu de Termux)
/// avec l'app Android Herald : celle-ci l'affiche avec son interface native.
fn open_report_in_app(response: &herald_engine::types::AnalyzeResponse) {
    let dir = std::env::var_os("TMPDIR")
        .map(std::path::PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let path = dir.join(format!("herald-report-{stamp}.json"));
    let json = serde_json::to_string(response).unwrap();
    if let Err(e) = std::fs::write(&path, json) {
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
            "termux-open indisponible : ouvrez {} avec l'app Herald (Termux:API / termux-tools requis).",
            path.display()
        ),
    }
}

fn severity_rank(s: &Severity) -> u8 {
    match s {
        Severity::Error => 0,
        Severity::Warning => 1,
        Severity::Info => 2,
    }
}

fn print_human(response: &herald_engine::types::AnalyzeResponse) {
    use std::collections::BTreeMap;

    let mut by_category: BTreeMap<&str, Vec<(&str, &herald_engine::types::Issue)>> = BTreeMap::new();
    for file in &response.files {
        for issue in &file.issues {
            by_category
                .entry(issue.category.name())
                .or_default()
                .push((&file.path, issue));
        }
    }

    println!();
    for (cat_name, mut items) in by_category {
        let prefix = format!("== {} ({}) ", cat_name.to_uppercase(), items.len());
        let dashes = "=".repeat(WIDTH.saturating_sub(prefix.chars().count()));
        println!("{prefix}{dashes}\n");

        items.sort_by(|a, b| {
            severity_rank(&a.1.severity)
                .cmp(&severity_rank(&b.1.severity))
                .then(a.0.cmp(b.0))
                .then(a.1.line.cmp(&b.1.line))
        });
        for (file_path, issue) in items {
            let icon = match issue.severity {
                Severity::Error => "x",
                Severity::Warning => "!",
                Severity::Info => "i",
            };
            let location = format!("{}:{}:{}", file_path, issue.line, issue.column);
            println!("  {icon} {location:<40}  {:<40}  {}", issue.message, issue.rule);
        }
        println!();
    }

    let s = &response.score;
    let marker = if s.errors > 0 {
        "x"
    } else if response.total_issues > 0 {
        "!"
    } else {
        "ok"
    };
    println!(
        "  {marker} {} problème(s)  ({} erreurs, {} avertissements, {} infos)  Score {}/100 ({:?})",
        response.total_issues, s.errors, s.warnings, s.infos, s.value, s.grade
    );
    println!();
}
