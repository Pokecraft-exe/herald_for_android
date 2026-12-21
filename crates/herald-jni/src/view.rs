//! Modèles de vue de l'app Android, calculés par le code de l'app de bureau.
//!
//! Chaque fonction renvoie le JSON qu'affiche un écran Android : la note
//! projetée, les points d'une correction, le plan, les patterns… viennent du
//! modèle de `herald_desktop`, comme dans la fenêtre GPUI. Java ne calcule rien.

use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use serde_json::{Value, json};

use herald_desktop::engine::{self, cve, rule_check, settings};
use herald_desktop::export::{self, Format};
use herald_desktop::model::{
    AnalysisReport, Category, Grade, Project, Severity, format_points, patterns, rule_text,
};
use herald_desktop::{headless, paths, store};

/// Occurrences envoyées au plus par groupe de problèmes (le reste est compté).
const MAX_OCCURRENCES: usize = 200;
/// Lignes de contexte autour de la ligne d'un problème.
const SNIPPET_CONTEXT: usize = 3;
/// Corrections proposées au plus dans le plan rapide.
const MAX_QUICK: usize = 8;

// ── Initialisation et progression ───────────────────────────────────────────

/// Dossier des données de l'app (base SQLite, cache OSV). À appeler en premier.
pub fn init(data_dir: &str) {
    if !data_dir.is_empty() {
        let dir = PathBuf::from(data_dir);
        std::fs::create_dir_all(&dir).ok();
        paths::set_data_dir(dir);
    }
}

static PROGRESS: Mutex<(u32, String)> = Mutex::new((0, String::new()));

fn set_progress(percent: u32, message: &str) {
    if let Ok(mut progress) = PROGRESS.lock() {
        *progress = (percent, message.to_owned());
    }
}

/// Étape de l'analyse en cours : `{"percent": 42, "message": "…"}`.
pub fn progress() -> Value {
    let (percent, message) = PROGRESS.lock().map(|p| p.clone()).unwrap_or_default();
    json!({ "percent": percent, "message": message })
}

// ── Projets ─────────────────────────────────────────────────────────────────

fn load_projects() -> Vec<Project> {
    store::load_projects().unwrap_or_default()
}

fn find_project(path: &str) -> Option<Project> {
    let path = Path::new(path);
    load_projects().into_iter().find(|p| p.path == path)
}

/// Liste des projets (barre latérale de l'app de bureau).
pub fn projects() -> Value {
    let list: Vec<Value> = load_projects()
        .iter()
        .map(|project| {
            let mut value = json!({
                "name": project.name.as_ref(),
                "path": project.path.display().to_string(),
                "displayPath": project.display_path().as_ref(),
                "exists": project.path.is_dir(),
            });
            if let Some(report) = &project.report {
                let summary = &report.summary;
                value["score"] = json!(summary.score);
                value["grade"] = json!(summary.grade().label());
                value["projected"] = json!(report.projected_score());
                value["issueCount"] = json!(visible_issue_count(report));
                value["analyzedAt"] = json!(store::analyzed_label(summary.analyzed_at_unix));
                if let Some(delta) = summary.delta() {
                    value["delta"] = json!(delta);
                }
            }
            let history: Vec<u8> = store::history(&project.path)
                .iter()
                .rev()
                .map(|entry| entry.score)
                .collect();
            value["history"] = json!(history);
            value
        })
        .collect();
    json!({ "projects": list, "unreadAlerts": unread_alerts() })
}

/// Ajoute un dossier aux projets (sans l'analyser).
pub fn add_project(path: &str) -> Result<Value, String> {
    let path = PathBuf::from(path);
    if !path.is_dir() {
        return Err(format!("Dossier introuvable : {}", path.display()));
    }
    let path = path.canonicalize().unwrap_or(path);
    let mut list = load_projects();
    if !list.iter().any(|p| p.path == path) {
        list.push(Project::from_path(path.clone()));
        store::save_projects(&list);
    }
    Ok(json!({ "path": path.display().to_string() }))
}

/// Retire un projet de l'app (ses analyses, dépendances et alertes avec).
/// Le dossier sur le disque n'est jamais modifié.
pub fn remove_project(path: &str) {
    let path = Path::new(path);
    let list: Vec<Project> = load_projects()
        .into_iter()
        .filter(|p| p.path != path)
        .collect();
    store::save_projects(&list);
}

// ── Analyse ─────────────────────────────────────────────────────────────────

/// Analyse un dossier comme la fenêtre de l'app de bureau (règles corrigées,
/// réglages, `herald.config.json`, `.gitignore`, historique, CVE) et renvoie
/// le rapport JSON de `herald --json`.
pub fn analyze(path: &str) -> Result<Value, String> {
    set_progress(0, "Préparation");
    headless::analyze(Path::new(path), &set_progress).map_err(|f| f.message)
}

// ── Projet ouvert ───────────────────────────────────────────────────────────

pub fn category_id(category: Category) -> &'static str {
    match category {
        Category::Security => "security",
        Category::Quality => "quality",
        Category::Git => "git",
        Category::Devops => "devops",
        Category::Pattern => "pattern",
        Category::Dependencies => "dependencies",
        Category::Tests => "tests",
    }
}

pub fn severity_id(severity: Severity) -> &'static str {
    match severity {
        Severity::Critical => "critical",
        Severity::Warning => "warning",
        Severity::Info => "info",
    }
}

fn visible_issue_count(report: &AnalysisReport) -> usize {
    report.issues.iter().filter(|issue| !issue.review).count()
}

/// Lignes autour de `line` (1-indexée) dans le code relu par le rapport.
fn snippet(report: &AnalysisReport, file: &str, line: Option<u32>) -> Option<Value> {
    let line = line? as usize;
    let source = report.sources.iter().find(|s| s.path.as_ref() == file)?;
    if line == 0 || line > source.lines.len() {
        return None;
    }
    let start = line.saturating_sub(SNIPPET_CONTEXT).max(1);
    let end = (line + SNIPPET_CONTEXT).min(source.lines.len());
    let lines: Vec<&str> = source.lines[start - 1..end]
        .iter()
        .map(|l| l.as_ref())
        .collect();
    Some(json!({ "start": start, "lines": lines }))
}

fn issue_json(report: &AnalysisReport, ix: usize) -> Value {
    let issue = &report.issues[ix];
    let mut value = json!({
        "index": ix,
        "rule": issue.rule.as_ref(),
        "title": issue.title.as_ref(),
        "severity": severity_id(issue.severity),
        "category": category_id(issue.category),
        "file": issue.file.as_ref(),
        "resolved": report.is_resolved(ix),
    });
    if let Some(line) = issue.line {
        value["line"] = json!(line);
    }
    if let Some(text) = &issue.explanation {
        value["explanation"] = json!(text.as_ref());
    }
    if let Some(text) = &issue.fix {
        value["fix"] = json!(text.as_ref());
    }
    if let Some(text) = &issue.references {
        value["references"] = json!(text.as_ref());
    }
    if let Some(snippet) = snippet(report, &issue.file, issue.line) {
        value["snippet"] = snippet;
    }
    value
}

fn group_json(report: &AnalysisReport, gi: usize) -> Value {
    let group = &report.groups()[gi];
    let first = group.occurrences.first().map(|&ix| &report.issues[ix]);
    let text = rule_text(&group.rule);
    let why = text
        .map(|t| t.why.to_owned())
        .or_else(|| first.and_then(|i| i.explanation.as_ref().map(|s| s.to_string())));
    let fix = text
        .map(|t| t.fix.to_owned())
        .or_else(|| first.and_then(|i| i.fix.as_ref().map(|s| s.to_string())));
    let occurrences: Vec<Value> = group
        .occurrences
        .iter()
        .take(MAX_OCCURRENCES)
        .map(|&ix| issue_json(report, ix))
        .collect();
    let gain = report.group_gain(gi);
    json!({
        "index": gi,
        "rule": group.rule.as_ref(),
        "title": group.title.as_ref(),
        "severity": severity_id(group.severity),
        "category": category_id(group.category),
        "review": group.review,
        "resolved": report.is_group_resolved(gi),
        "gain": gain,
        "gainLabel": format_points(gain),
        "baseGain": report.base_gain(gi),
        "why": why,
        "fix": fix,
        "count": group.occurrences.len(),
        "occurrences": occurrences,
    })
}

fn pattern_name_key(icon: &str) -> String {
    icon.trim_start_matches("icons/pattern-")
        .trim_end_matches(".svg")
        .to_owned()
}

fn patterns_json(report: &AnalysisReport) -> Value {
    let list: Vec<Value> = patterns::statuses(report)
        .iter()
        .map(|status| {
            let findings: Vec<Value> = status
                .findings
                .iter()
                .take(20)
                .map(|f| {
                    let issue = &report.issues[f.issue];
                    json!({
                        "index": f.issue,
                        "file": issue.file.as_ref(),
                        "line": issue.line,
                        "title": issue.title.as_ref(),
                    })
                })
                .collect();
            let mut value = json!({
                "name": status.name(),
                "icon": pattern_name_key(status.icon()),
                "respected": status.is_respected(),
                "count": status.findings.len(),
                "findings": findings,
            });
            if let Some(pattern) = status.pattern {
                value["why"] = json!(pattern.why);
                value["avoid"] = json!(pattern.avoid);
                value["prefer"] = json!(pattern.prefer);
                value["tips"] = json!(pattern.tips);
                value["rules"] = json!(pattern.rules);
            }
            value
        })
        .collect();
    json!(list)
}

fn report_view(project: &Project, report: &AnalysisReport) -> Value {
    let summary = &report.summary;
    let projected = report.projected_score();
    let categories: Vec<Value> = report
        .categories
        .iter()
        .map(|c| {
            json!({
                "id": category_id(c.category),
                "label": c.category.label(),
                "score": c.score,
                "grade": c.grade().label(),
                "issueCount": c.issue_count,
                "applicable": c.applicable,
            })
        })
        .collect();
    // Groupes visibles d'abord, les plus graves en tête (ordre de la fenêtre).
    let order = report.group_indices(None);
    let mut groups: Vec<Value> = order.iter().map(|&gi| group_json(report, gi)).collect();
    // Puis « À revoir » (hors note).
    for gi in 0..report.groups().len() {
        if !order.contains(&gi) {
            groups.push(group_json(report, gi));
        }
    }
    let (plan, quick) = report.correction_plan(MAX_QUICK);
    let packages: Vec<Value> = report
        .packages
        .iter()
        .map(|p| {
            json!({
                "name": p.name.as_ref(),
                "path": p.path.as_ref(),
                "files": p.file_count,
                "score": p.score,
                "grade": Grade::from_score(p.score).label(),
                "issueCount": p.issue_count,
                "criticalCount": p.critical_count,
            })
        })
        .collect();
    let history: Vec<Value> = store::history(&project.path)
        .iter()
        .map(|entry| {
            json!({
                "at": entry.analyzed_at,
                "label": store::analyzed_label(entry.analyzed_at),
                "score": entry.score,
                "grade": Grade::from_score(entry.score).label(),
                "issueCount": entry.issue_count,
            })
        })
        .collect();
    let mut view = json!({
        "score": summary.score,
        "grade": summary.grade().label(),
        "projected": projected,
        "projectedGrade": Grade::from_score(projected).label(),
        "files": summary.file_count,
        "candidates": summary.candidate_count,
        "languages": summary.language_count,
        "durationMs": summary.duration_ms,
        "issueCount": visible_issue_count(report),
        "analyzedAt": store::analyzed_label(summary.analyzed_at_unix),
        "analyzedAtUnix": summary.analyzed_at_unix,
        "categories": categories,
        "groups": groups,
        "plan": { "order": plan, "quick": quick },
        "quickWins": report.quick_wins(5),
        "patterns": patterns_json(report),
        "packages": packages,
        "history": history,
    });
    if let Some(previous) = summary.previous_score {
        view["previousScore"] = json!(previous);
    }
    if let Some(next) = report.next_grade() {
        view["nextGrade"] = json!({
            "grade": next.grade.label(),
            "pointsNeeded": next.points_needed,
        });
    }
    view
}

/// Tout ce qu'affichent les onglets d'un projet (Vue d'ensemble, Problèmes,
/// Plan, Patterns) ; `report` est absent tant que le projet n'a pas été analysé.
pub fn project_view(path: &str) -> Result<Value, String> {
    let project = find_project(path).ok_or_else(|| format!("Projet inconnu : {path}"))?;
    let mut view = json!({
        "name": project.name.as_ref(),
        "path": project.path.display().to_string(),
        "displayPath": project.display_path().as_ref(),
        "exists": project.path.is_dir(),
        "hasConfigFile": project.path.join(herald_engine::config::CONFIG_FILE).is_file(),
    });
    if let Some(report) = &project.report {
        view["report"] = report_view(&project, report);
    }
    Ok(view)
}

/// « Marquer comme corrigé » (ou l'annuler) pour un groupe de problèmes ;
/// renvoie la vue à jour (note projetée, plan, prochain palier).
pub fn toggle_resolved(path: &str, group: usize) -> Result<Value, String> {
    let project = find_project(path).ok_or_else(|| format!("Projet inconnu : {path}"))?;
    let mut report = project
        .report
        .clone()
        .ok_or_else(|| "Projet pas encore analysé".to_owned())?;
    if group >= report.groups().len() {
        return Err(format!("Groupe inconnu : {group}"));
    }
    report.toggle_group_resolved(group);
    store::save_resolved(&project.path, &report);
    project_view(path)
}

// ── Dépendances et alertes CVE ──────────────────────────────────────────────

fn unread_alerts() -> usize {
    store::load_alerts()
        .iter()
        .filter(|a| !a.read && a.confirmed)
        .count()
}

fn advisory_json(advisory: &herald_desktop::model::Advisory) -> Value {
    let mut value = serde_json::to_value(advisory).unwrap_or(Value::Null);
    value["severity"] = json!(severity_id(advisory.severity));
    value["upgrade"] = json!(advisory.upgrade_label());
    value["published"] = json!(if advisory.published_unix == 0 {
        String::new()
    } else {
        cve::date_label(advisory.published_unix)
    });
    value
}

/// Onglet Dépendances : paquets du projet et leurs vulnérabilités.
pub fn dependencies(path: &str) -> Value {
    let key = PathBuf::from(path);
    let deps = store::all_dependencies().remove(&key).unwrap_or_default();
    let alerts: Vec<_> = store::load_alerts()
        .into_iter()
        .filter(|a| a.project_path == key)
        .collect();
    let packages: Vec<Value> = deps
        .iter()
        .map(|dep| {
            let advisories: Vec<Value> = alerts
                .iter()
                .filter(|a| a.package.as_ref() == dep.name && a.ecosystem.as_ref() == dep.ecosystem)
                .map(advisory_json)
                .collect();
            let fixed = cve::highest_version(
                alerts
                    .iter()
                    .filter(|a| a.package.as_ref() == dep.name)
                    .filter_map(|a| a.fixed_version.as_deref()),
            );
            json!({
                "name": dep.name,
                "version": dep.version,
                "ecosystem": dep.ecosystem,
                "direct": dep.direct,
                "resolved": dep.resolved,
                "source": dep.source,
                "fixedVersion": fixed,
                "advisories": advisories,
            })
        })
        .collect();
    json!({ "packages": packages })
}

/// Toutes les alertes CVE (écran Alertes), les plus récentes d'abord.
pub fn alerts() -> Value {
    let mut list = store::load_alerts();
    list.sort_by_key(|a| std::cmp::Reverse(a.published_unix));
    let alerts: Vec<Value> = list.iter().map(advisory_json).collect();
    json!({ "alerts": alerts, "unread": unread_alerts() })
}

pub fn mark_alert_read(osv_id: &str, project: &str) {
    if let Some(advisory) = store::load_alerts()
        .into_iter()
        .find(|a| a.osv_id.as_ref() == osv_id && a.project_path == Path::new(project))
    {
        store::set_alert_read(&advisory);
    }
}

pub fn mark_all_alerts_read() {
    store::set_all_alerts_read();
}

/// « Revérifier auprès d'OSV », sans relancer l'analyse.
pub fn recheck_cve(path: &str) -> Result<Value, String> {
    let project = find_project(path).ok_or_else(|| format!("Projet inconnu : {path}"))?;
    let deps = store::all_dependencies()
        .remove(&project.path)
        .unwrap_or_default();
    let advisories = cve::scan(&project.name, &project.path, &deps)?;
    store::replace_alerts(&project.path, &advisories);
    Ok(dependencies(path))
}

// ── Règles ──────────────────────────────────────────────────────────────────

/// Catalogue des règles (écran Règles), avec leurs textes en français.
pub fn rules() -> Value {
    let catalog = engine::rules::catalog();
    let local: HashSet<String> = store::custom_rules().into_iter().map(|c| c.id).collect();
    let official: HashSet<&str> = catalog.rules.iter().map(|r| r.id.as_ref()).collect();
    let rules: Vec<Value> = catalog
        .rules
        .iter()
        .map(|rule| {
            let text = rule_text(&rule.id);
            json!({
                "id": rule.id.as_ref(),
                "title": herald_desktop::model::rule_title(&rule.id),
                "category": category_id(rule.category),
                "severity": severity_id(rule.severity),
                "message": rule.message.as_ref(),
                "why": text.map(|t| t.why),
                "fix": text.map(|t| t.fix),
                "enabled": rule.enabled,
                "defaultEnabled": rule.default_enabled,
                "localVersion": local.contains(rule.id.as_ref()),
            })
        })
        .collect();
    let custom: Vec<Value> = store::custom_rules()
        .into_iter()
        .filter(|c| !official.contains(c.id.as_str()))
        .map(|c| {
            let meta = herald_engine::dsl::parse_meta(&c.source).ok();
            json!({
                "id": c.id,
                "enabled": c.enabled,
                "category": meta.as_ref().and_then(|m| Category::from_engine(&m.category)).map(category_id),
                "severity": meta.as_ref().map(|m| severity_id(Severity::from_engine(&m.severity))),
                "message": meta.as_ref().map(|m| m.message.clone()),
            })
        })
        .collect();
    json!({
        "rules": rules,
        "custom": custom,
        "active": catalog.active_count(),
        "overridden": catalog.overridden_count(),
        "template": rule_check::TEMPLATE,
    })
}

/// Identifiants déjà pris, sauf `own` (la règle qu'on modifie).
fn taken_ids(own: &str) -> HashSet<String> {
    let mut taken: HashSet<String> = engine::rules::catalog()
        .rules
        .iter()
        .map(|r| r.id.to_string())
        .collect();
    taken.extend(store::custom_rules().into_iter().map(|r| r.id));
    taken.remove(own);
    taken
}

/// Vérifie une règle en cours d'édition : lecture, identifiant libre, tests.
pub fn check_rule(source: &str, own: &str) -> Value {
    let taken = taken_ids(own);
    let check = rule_check::check(source, |id| taken.contains(id));
    let tests: Vec<Value> = check
        .tests
        .iter()
        .map(|t| {
            json!({
                "target": t.target,
                "code": t.code,
                "expectFlag": t.expect_flag,
                "passed": t.passed,
            })
        })
        .collect();
    let mut value = json!({
        "canSave": check.can_save(),
        "failed": check.failed_tests(),
        "tests": tests,
    });
    match &check.summary {
        Ok(summary) => {
            value["summary"] = json!({
                "id": summary.id,
                "category": summary.category.map(category_id),
                "severity": severity_id(summary.severity),
                "message": summary.message,
            });
        }
        Err(message) => value["error"] = json!(message),
    }
    value
}

/// Enregistre une règle personnelle, ou la version locale d'une règle
/// officielle (même identifiant). `own` : identifiant de la règle modifiée
/// (vide pour une nouvelle règle).
pub fn save_custom_rule(own: &str, source: &str) -> Result<Value, String> {
    let taken = taken_ids(own);
    let check = rule_check::check(source, |id| taken.contains(id));
    let summary = check.summary?;
    let previous =
        (!own.is_empty() && store::custom_rules().iter().any(|c| c.id == own)).then_some(own);
    store::save_custom_rule(previous, &summary.id, source);
    Ok(json!({ "id": summary.id }))
}

pub fn set_custom_rule_enabled(id: &str, enabled: bool) {
    store::set_custom_rule_enabled(id, enabled);
}

pub fn delete_custom_rule(id: &str) {
    store::delete_custom_rule(id);
}

/// Source `.herald` d'une règle.
pub fn rule_source(id: &str) -> Value {
    if let Some(custom) = store::custom_rules().into_iter().find(|c| c.id == id) {
        return json!({ "id": id, "source": custom.source, "local": true });
    }
    let source = engine::rules::catalog()
        .rules
        .into_iter()
        .find(|rule| rule.id.as_ref() == id)
        .map(|rule| rule.source.to_string());
    json!({ "id": id, "source": source })
}

/// Active ou désactive une règle pour toutes les analyses (comme l'écran Règles).
pub fn set_rule_enabled(id: &str, enabled: bool) {
    let default = engine::rules::catalog()
        .rules
        .iter()
        .find(|rule| rule.id.as_ref() == id)
        .map(|rule| rule.default_enabled);
    let value = match default {
        Some(default) if default == enabled => None,
        _ => Some(enabled),
    };
    store::set_rule_override(id, value);
}

pub fn reset_rules() {
    store::clear_rule_overrides();
}

// ── Réglages du projet ──────────────────────────────────────────────────────

/// Réglages du projet : `herald.config.json` s'il existe (il fait foi), sinon
/// ceux gardés dans l'app.
pub fn project_settings(path: &str) -> Value {
    match settings::source(Path::new(path)) {
        settings::Source::File(text) => json!({ "source": "file", "text": text }),
        settings::Source::Local(text) => json!({ "source": "local", "text": text }),
    }
}

/// Enregistre les réglages (JSON au format de `herald.config.json`) : dans le
/// fichier s'il existe, sinon dans l'app. Texte vide : réglages recommandés.
pub fn save_project_settings(path: &str, text: &str) -> Result<(), String> {
    let dir = Path::new(path);
    let text = text.trim();
    if !text.is_empty() {
        serde_json::from_str::<herald_engine::config::Config>(text)
            .map_err(|e| format!("JSON invalide : {e}"))?;
    }
    match settings::source(dir) {
        settings::Source::File(_) => std::fs::write(
            dir.join(herald_engine::config::CONFIG_FILE),
            format!("{text}\n"),
        )
        .map_err(|e| e.to_string()),
        settings::Source::Local(_) => {
            store::save_project_settings(dir, (!text.is_empty()).then_some(text));
            Ok(())
        }
    }
}

// ── Export ──────────────────────────────────────────────────────────────────

/// Exporte le rapport du projet (`pdf` ou `md`) dans `out` ; renvoie le nom
/// de fichier proposé.
pub fn export(path: &str, format: &str, out: &str) -> Result<Value, String> {
    let project = find_project(path).ok_or_else(|| format!("Projet inconnu : {path}"))?;
    let report = project
        .report
        .as_ref()
        .ok_or_else(|| "Projet pas encore analysé".to_owned())?;
    let format = match format {
        "md" | "markdown" => Format::Markdown,
        _ => Format::Pdf,
    };
    let alerts: Vec<_> = store::load_alerts()
        .into_iter()
        .filter(|a| a.project_path == project.path)
        .collect();
    let refs: Vec<_> = alerts.iter().collect();
    let bytes = export::render(format, &project.name, report, &refs)?;
    std::fs::write(out, bytes).map_err(|e| e.to_string())?;
    Ok(json!({ "fileName": export::file_name(&project.name, report, format) }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn analyse_et_vue_du_projet() {
        let tmp = std::env::temp_dir().join(format!("herald-jni-test-{}", std::process::id()));
        let data = tmp.join("data");
        let proj = tmp.join("proj");
        std::fs::create_dir_all(proj.join("src")).unwrap();
        std::fs::create_dir_all(proj.join("vendor-lib")).unwrap();
        std::fs::write(
            proj.join("src/app.js"),
            "const x = 1\nfunction f(a, b) {\n  if (a == b) { g() }\n  try { g() } catch (e) {}\n}\n",
        )
        .unwrap();
        std::fs::write(proj.join("vendor-lib/lib.js"), "if (a == b) {}\n").unwrap();
        std::fs::write(
            proj.join("herald.config.json"),
            r#"{ "ignore": ["vendor-lib/lib.js"] }"#,
        )
        .unwrap();
        init(data.to_str().unwrap());

        let path = proj.canonicalize().unwrap().display().to_string();
        let report = analyze(&path).unwrap();
        assert!(report["score"].as_u64().is_some());
        assert_eq!(progress()["percent"], 100);
        // Fichier exclu par herald.config.json : aucun relevé.
        assert!(
            report["issues"]
                .as_array()
                .unwrap()
                .iter()
                .all(|i| i["file"] != "vendor-lib/lib.js")
        );

        let view = project_view(&path).unwrap();
        let groups = view["report"]["groups"].as_array().unwrap();
        assert!(!groups.is_empty());
        let first = &groups[0];
        assert!(first["occurrences"][0]["snippet"]["lines"].is_array());

        // Marquer comme corrigé fait monter la note projetée.
        let gi = first["index"].as_u64().unwrap() as usize;
        let before = view["report"]["projected"].as_u64().unwrap();
        let after = toggle_resolved(&path, gi).unwrap();
        assert!(after["report"]["projected"].as_u64().unwrap() >= before);
        assert_eq!(after["report"]["groups"][0]["resolved"], true);

        assert_eq!(projects()["projects"].as_array().unwrap().len(), 1);
        assert_eq!(project_settings(&path)["source"], "file");
        let out = tmp.join("r.md");
        export(&path, "md", out.to_str().unwrap()).unwrap();
        assert!(std::fs::read_to_string(&out).unwrap().contains("Herald"));

        // Règles personnelles : le modèle se lit, s'enregistre, puis se supprime.
        let template = rule_check::TEMPLATE;
        assert_eq!(check_rule(template, "")["canSave"], true);
        assert_eq!(save_custom_rule("", template).unwrap()["id"], "ma-regle");
        assert_eq!(check_rule(template, "")["canSave"], false);
        assert_eq!(rules()["custom"][0]["id"], "ma-regle");
        assert_eq!(rule_source("ma-regle")["local"], true);
        delete_custom_rule("ma-regle");
        assert!(rules()["custom"].as_array().unwrap().is_empty());

        remove_project(&path);
        assert!(projects()["projects"].as_array().unwrap().is_empty());
        std::fs::remove_dir_all(&tmp).ok();
    }
}
