//! Pont JNI entre le moteur Herald et l'app Android.
//!
//! Côté Java, ces fonctions sont les méthodes `native` de
//! `codes.herald.android.HeraldNative`. Tout passe en JSON : la requête
//! (`AnalyzeRequest`, fichiers lus par l'app via le Storage Access Framework)
//! et la réponse (`AnalyzeResponse`, la même que `herald --json`). En cas
//! d'erreur, la réponse est `{"error": "..."}`.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::Path;
use std::sync::OnceLock;
use std::sync::atomic::{AtomicUsize, Ordering};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};

use herald_engine::config::Config;
use herald_engine::types::{AnalyzeRequest, AnalyzeResponse};

/// Fichiers analysés pendant l'analyse en cours (lu par l'app pour sa barre de
/// progression). L'app ne lance qu'une analyse à la fois.
static PROGRESS: AtomicUsize = AtomicUsize::new(0);

fn runtime() -> &'static tokio::runtime::Runtime {
    static RT: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("herald-rt")
            .enable_all()
            .build()
            .expect("runtime tokio")
    })
}

/// Analyse une requête déjà construite (API Rust, testable hors Android).
pub fn analyze_request(request: &AnalyzeRequest, config_json: Option<&str>) -> AnalyzeResponse {
    let mut config: Config = config_json
        .filter(|s| !s.trim().is_empty())
        .and_then(|s| serde_json::from_str(s).ok())
        .unwrap_or_default();
    // Analyse locale : on va au bout, quel que soit le temps (comme l'app de bureau).
    config.no_time_budget = true;
    PROGRESS.store(0, Ordering::Relaxed);
    runtime().block_on(herald_engine::analyze_with_progress(
        request,
        &config,
        &|_, _| {
            PROGRESS.fetch_add(1, Ordering::Relaxed);
        },
    ))
}

/// Analyse un chemin du système de fichiers (fichier ou dossier).
pub fn analyze_path(path: &str) -> Result<AnalyzeResponse, String> {
    let root = Path::new(path);
    let config_dir = if root.is_file() {
        root.parent().unwrap_or(root)
    } else {
        root
    };
    let mut config = Config::load(config_dir);
    config.no_time_budget = true;
    let files = herald_cli::collect_files(path, &config);
    if files.is_empty() {
        return Err(format!("no supported file at {path}"));
    }
    let request = AnalyzeRequest { files, git: None };
    PROGRESS.store(0, Ordering::Relaxed);
    Ok(runtime().block_on(herald_engine::analyze_with_progress(
        &request,
        &config,
        &|_, _| {
            PROGRESS.fetch_add(1, Ordering::Relaxed);
        },
    )))
}

fn error_json(message: &str) -> String {
    serde_json::json!({ "error": message }).to_string()
}

fn to_json(result: Result<AnalyzeResponse, String>) -> String {
    match result {
        Ok(response) => {
            serde_json::to_string(&response).unwrap_or_else(|e| error_json(&e.to_string()))
        }
        Err(e) => error_json(&e),
    }
}

fn read_string(env: &mut JNIEnv, s: &JString) -> Option<String> {
    if s.is_null() {
        return None;
    }
    env.get_string(s).ok().map(Into::into)
}

fn new_string(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Exécute `f` sans laisser une panique traverser la frontière JNI (ce qui
/// ferait planter l'app) : elle devient une erreur JSON.
fn guarded(f: impl FnOnce() -> String) -> String {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or_else(|panic| {
        let message = panic
            .downcast_ref::<String>()
            .cloned()
            .or_else(|| panic.downcast_ref::<&str>().map(|s| s.to_string()))
            .unwrap_or_else(|| "panic".to_string());
        error_json(&format!("engine panic: {message}"))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_version<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    new_string(&mut env, env!("CARGO_PKG_VERSION"))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_isAnalyzable<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
) -> jboolean {
    let Some(path) = read_string(&mut env, &path) else {
        return 0;
    };
    let p = Path::new(&path);
    (herald_cli::is_supported(p) || herald_cli::is_manifest(p)) as jboolean
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_progress<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jint {
    PROGRESS.load(Ordering::Relaxed).min(jint::MAX as usize) as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_analyze<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    request_json: JString<'local>,
    config_json: JString<'local>,
) -> jstring {
    let request = read_string(&mut env, &request_json).unwrap_or_default();
    let config = read_string(&mut env, &config_json);
    let out = guarded(|| {
        let request: AnalyzeRequest = match serde_json::from_str(&request) {
            Ok(r) => r,
            Err(e) => return error_json(&format!("invalid request: {e}")),
        };
        to_json(Ok(analyze_request(&request, config.as_deref())))
    });
    new_string(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_analyzePath<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
) -> jstring {
    let path = read_string(&mut env, &path).unwrap_or_default();
    let out = guarded(|| to_json(analyze_path(&path)));
    new_string(&mut env, &out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use herald_engine::types::FileInput;

    #[test]
    fn analyzes_a_request() {
        let request = AnalyzeRequest {
            files: vec![FileInput {
                path: "app.js".into(),
                code: "if (a == b) { eval(x) }\n".into(),
            }],
            git: None,
        };
        let response = analyze_request(&request, None);
        assert_eq!(response.files.len(), 1);
        assert!(response.total_issues > 0);
        assert!(PROGRESS.load(Ordering::Relaxed) >= 1);
    }

    #[test]
    fn reports_invalid_path() {
        assert!(analyze_path("/definitely/not/here").is_err());
    }
}
