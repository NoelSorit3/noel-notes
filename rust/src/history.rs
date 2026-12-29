//! Histórico global: linha do tempo de notas, tarefas, ferramentas, estudos e quadros.
//! Edições seguidas do mesmo item viram um único evento (janela de 15 min).

use crate::model::{HistoryEvent, StoreData, MAX_HISTORY};
use crate::text::truncate_chars;
use serde_json::{json, Value};

pub const COALESCE_MS: i64 = 15 * 60 * 1000;

pub const KINDS: &[&str] = &["note", "task", "dns", "scan", "study", "canvas", "app"];

/// Registra um evento. `action == "edited"` é fundido com o último evento se for o mesmo item
/// dentro da janela de 15 minutos.
pub fn push(
    data: &mut StoreData,
    now: i64,
    day: i32,
    kind: &str,
    action: &str,
    title: &str,
    detail: &str,
    ref_id: u64,
) {
    let now = now.max(0);
    let title = truncate_chars(title.trim(), 160);
    let detail = truncate_chars(detail.trim(), 400);
    if action == "edited" {
        if let Some(last) = data.history.last_mut() {
            if last.kind == kind
                && last.action == "edited"
                && last.ref_id == ref_id
                && ref_id != 0
                && last.day == day
                && now >= last.at
                && now - last.at <= COALESCE_MS
            {
                last.at = now;
                last.title = title;
                last.detail = detail;
                return;
            }
        }
    }
    let id = data.next_history_id.max(1);
    data.next_history_id = id.saturating_add(1);
    data.history.push(HistoryEvent {
        id,
        at: now,
        day,
        kind: kind.to_string(),
        action: action.to_string(),
        title,
        detail,
        ref_id,
    });
    if data.history.len() > MAX_HISTORY {
        let cut = data.history.len() - MAX_HISTORY;
        data.history.drain(0..cut);
    }
}

pub fn event_json(h: &HistoryEvent, today: i32) -> Value {
    let (rel, days_ago) = if h.day == today {
        ("today", 0i64)
    } else if h.day == today - 1 {
        ("yesterday", 1i64)
    } else {
        ("earlier", today as i64 - h.day as i64)
    };
    json!({
        "id": h.id,
        "at": h.at,
        "day": h.day,
        "kind": h.kind,
        "action": h.action,
        "title": h.title,
        "detail": h.detail,
        "ref_id": h.ref_id,
        "rel": rel,
        "days_ago": days_ago,
    })
}

/// Filtros da aba Histórico: all | notes | tasks | study | tools
pub fn matches_filter(kind: &str, filter: &str) -> bool {
    match filter {
        "" | "all" => true,
        "notes" => kind == "note",
        "tasks" => kind == "task",
        "study" => kind == "study",
        "tools" => matches!(kind, "dns" | "scan" | "canvas" | "app"),
        _ => false,
    }
}

pub fn filter_bucket(kind: &str) -> &'static str {
    match kind {
        "note" => "notes",
        "task" => "tasks",
        "study" => "study",
        _ => "tools",
    }
}
