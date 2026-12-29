//! Noel Notes — núcleo em Rust.
//!
//! A UI Android é uma camada fina de renderização; modelo, persistência atômica,
//! busca, calendário, estatísticas e backup vivem aqui. A superfície pública para
//! a UI é `api::handle(store, método, args_json)`; no Android ela é exposta por
//! `jni_api` (classe `com.noel.notes.core.NativeCore`).

pub mod api;
pub mod date;
pub mod dns;
pub mod extras;
pub mod history;
pub mod model;
pub mod scan;
pub mod stats;
pub mod store;
pub mod study;
pub mod text;

#[cfg(target_os = "android")]
mod jni_api;
