//! Pont JNI entre l'analyse de Herald Desktop et l'app Android.
//!
//! Côté Java, ces fonctions sont les méthodes `native` de
//! `codes.herald.android.HeraldNative`. Tout passe en JSON (voir `view`) ; en
//! cas d'erreur, la réponse est `{"error": "..."}`. Une panique du code Rust
//! devient elle aussi une erreur JSON au lieu de faire planter l'app.

pub mod view;

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use serde_json::{Value, json};

fn error_json(message: &str) -> String {
    json!({ "error": message }).to_string()
}

/// Exécute `f` sans laisser une panique traverser la frontière JNI.
fn guarded(f: impl FnOnce() -> Result<Value, String>) -> String {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(Ok(value)) => value.to_string(),
        Ok(Err(message)) => error_json(&message),
        Err(panic) => {
            let message = panic
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| panic.downcast_ref::<&str>().map(|s| s.to_string()))
                .unwrap_or_else(|| "panic".to_string());
            error_json(&format!("engine panic: {message}"))
        }
    }
}

fn arg(env: &mut JNIEnv, s: &JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(s).map(Into::into).unwrap_or_default()
}

fn out(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn ok() -> Result<Value, String> {
    Ok(json!({ "ok": true }))
}

/// Déclare une fonction native `HeraldNative.<nom>(String…) : String`.
macro_rules! native {
    ($name:ident ( $($a:ident),* ) => $body:expr) => {
        #[unsafe(no_mangle)]
        pub extern "system" fn $name<'local>(
            mut env: JNIEnv<'local>,
            _class: JClass<'local>,
            $($a: JString<'local>),*
        ) -> jstring {
            $(let $a = arg(&mut env, &$a);)*
            let result = guarded(|| $body);
            out(&mut env, &result)
        }
    };
}

native!(Java_codes_herald_android_HeraldNative_init(data_dir) => {
    view::init(&data_dir);
    ok()
});

native!(Java_codes_herald_android_HeraldNative_version() => {
    Ok(Value::String(herald_desktop::VERSION.to_owned()))
});

native!(Java_codes_herald_android_HeraldNative_projects() => Ok(view::projects()));

native!(Java_codes_herald_android_HeraldNative_addProject(path) => view::add_project(&path));

native!(Java_codes_herald_android_HeraldNative_removeProject(path) => {
    view::remove_project(&path);
    ok()
});

native!(Java_codes_herald_android_HeraldNative_analyze(path) => view::analyze(&path));

native!(Java_codes_herald_android_HeraldNative_progress() => Ok(view::progress()));

native!(Java_codes_herald_android_HeraldNative_projectView(path) => view::project_view(&path));

native!(Java_codes_herald_android_HeraldNative_dependencies(path) => Ok(view::dependencies(&path)));

native!(Java_codes_herald_android_HeraldNative_recheckCve(path) => view::recheck_cve(&path));

native!(Java_codes_herald_android_HeraldNative_alerts() => Ok(view::alerts()));

native!(Java_codes_herald_android_HeraldNative_markAlertRead(osv_id, project) => {
    view::mark_alert_read(&osv_id, &project);
    ok()
});

native!(Java_codes_herald_android_HeraldNative_markAllAlertsRead() => {
    view::mark_all_alerts_read();
    ok()
});

native!(Java_codes_herald_android_HeraldNative_rules() => Ok(view::rules()));

native!(Java_codes_herald_android_HeraldNative_ruleSource(id) => Ok(view::rule_source(&id)));

native!(Java_codes_herald_android_HeraldNative_checkRule(source, own) => {
    Ok(view::check_rule(&source, &own))
});

native!(Java_codes_herald_android_HeraldNative_saveCustomRule(own, source) => {
    view::save_custom_rule(&own, &source)
});

native!(Java_codes_herald_android_HeraldNative_deleteCustomRule(id) => {
    view::delete_custom_rule(&id);
    ok()
});

native!(Java_codes_herald_android_HeraldNative_resetRules() => {
    view::reset_rules();
    ok()
});

native!(Java_codes_herald_android_HeraldNative_projectSettings(path) => {
    Ok(view::project_settings(&path))
});

native!(Java_codes_herald_android_HeraldNative_saveProjectSettings(path, text) => {
    view::save_project_settings(&path, &text).map(|()| json!({ "ok": true }))
});

native!(Java_codes_herald_android_HeraldNative_export(path, format, out_path) => {
    view::export(&path, &format, &out_path)
});

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_toggleResolved<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    group: jint,
) -> jstring {
    let path = arg(&mut env, &path);
    let result = guarded(|| view::toggle_resolved(&path, group.max(0) as usize));
    out(&mut env, &result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_setRuleEnabled<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    id: JString<'local>,
    enabled: jboolean,
) -> jstring {
    let id = arg(&mut env, &id);
    let result = guarded(|| {
        view::set_rule_enabled(&id, enabled != 0);
        ok()
    });
    out(&mut env, &result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_codes_herald_android_HeraldNative_setCustomRuleEnabled<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    id: JString<'local>,
    enabled: jboolean,
) -> jstring {
    let id = arg(&mut env, &id);
    let result = guarded(|| {
        view::set_custom_rule_enabled(&id, enabled != 0);
        ok()
    });
    out(&mut env, &result)
}
