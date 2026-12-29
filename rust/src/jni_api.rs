//! Ponte JNI: duas funções, `nativeInit(dir)` e `nativeCall(método, argsJson)`.
//! Toda a lógica vive em `api::handle`; aqui só há conversão e captura de pânico.

#![cfg(target_os = "android")]

use crate::api;
use crate::store::Store;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde_json::{json, Value};
use std::path::Path;
use std::sync::{Mutex, MutexGuard, OnceLock};

static STATE: OnceLock<Mutex<Option<Store>>> = OnceLock::new();

fn state() -> &'static Mutex<Option<Store>> {
    STATE.get_or_init(|| Mutex::new(None))
}

fn lock_store() -> MutexGuard<'static, Option<Store>> {
    state().lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn err_json(code: &str, msg: &str) -> String {
    json!({"ok": false, "code": code, "error": msg}).to_string()
}

fn init_store(dir: &str) -> String {
    match Store::open(Path::new(dir)) {
        Ok(mut store) => {
            let info = api::handle(&mut store, "app.info", &json!({}));
            *lock_store() = Some(store);
            info.to_string()
        }
        Err(e) => err_json("init_failed", &e),
    }
}

fn call_store(method: &str, args_text: &str) -> String {
    let trimmed = args_text.trim();
    let args: Value = if trimmed.is_empty() {
        json!({})
    } else {
        match serde_json::from_str(trimmed) {
            Ok(v) => v,
            Err(e) => return err_json("invalid_args", &format!("JSON de argumentos inválido: {e}")),
        }
    };
    let mut guard = lock_store();
    match guard.as_mut() {
        Some(store) => api::handle(store, method, &args).to_string(),
        None => err_json("not_initialized", "núcleo não inicializado"),
    }
}

fn read_jstring(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| format!("jni get_string: {e}"))
}

fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_noel_notes_core_NativeCore_nativeInit<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    dir: JString<'local>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        match read_jstring(&mut env, &dir) {
            Ok(dir) => init_store(&dir),
            Err(e) => err_json("jni_error", &e),
        }
    }));
    let out = match result {
        Ok(s) => s,
        Err(_) => err_json("panic", "falha interna inesperada no núcleo"),
    };
    to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_noel_notes_core_NativeCore_nativeCall<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    method: JString<'local>,
    args: JString<'local>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let method = match read_jstring(&mut env, &method) {
            Ok(s) => s,
            Err(e) => return err_json("jni_error", &e),
        };
        let args_text = match read_jstring(&mut env, &args) {
            Ok(s) => s,
            Err(e) => return err_json("jni_error", &e),
        };
        call_store(&method, &args_text)
    }));
    let out = match result {
        Ok(s) => s,
        Err(_) => err_json("panic", "falha interna inesperada no núcleo"),
    };
    to_jstring(&mut env, out)
}
