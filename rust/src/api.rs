//! API de alto nível. Tudo que a UI faz passa por `handle(store, método, args_json)`.
//! Contrato: sempre devolve um objeto JSON com `"ok": true|false`.

use crate::history;
use crate::model::{Note, Task, SCHEMA};
use crate::stats;
use crate::store::{to_json, Store};
use crate::text::{
    char_count, collapse_ws, display_title, fold, preview, query_tokens, sanitize_tags,
    truncate_chars, word_count,
};
use serde_json::{json, Map, Value};
use std::collections::BTreeMap;

pub(crate) struct ApiErr {
    pub(crate) code: &'static str,
    pub(crate) msg: String,
}

impl ApiErr {
    pub(crate) fn invalid(msg: impl Into<String>) -> Self {
        Self {
            code: "invalid",
            msg: msg.into(),
        }
    }
    pub(crate) fn not_found(msg: impl Into<String>) -> Self {
        Self {
            code: "not_found",
            msg: msg.into(),
        }
    }
}

pub(crate) type ApiResult = Result<Value, ApiErr>;

pub fn handle(store: &mut Store, method: &str, args: &Value) -> Value {
    match dispatch(store, method, args) {
        Ok(v) => match v {
            Value::Object(mut m) => {
                m.insert("ok".into(), Value::Bool(true));
                Value::Object(m)
            }
            other => json!({"ok": true, "result": other}),
        },
        Err(e) => json!({"ok": false, "code": e.code, "error": e.msg}),
    }
}

fn dispatch(store: &mut Store, method: &str, args: &Value) -> ApiResult {
    if !args.is_object() && !args.is_null() {
        return Err(ApiErr::invalid("argumentos devem ser um objeto JSON"));
    }
    match method {
        "app.info" => Ok(app_info(store)),
        "notes.list" => notes_list(store, args),
        "notes.get" => notes_get(store, args),
        "notes.save" => notes_save(store, args),
        "notes.set_pin" => notes_set_flag(store, args, true),
        "notes.set_blur" => notes_set_flag(store, args, false),
        "notes.delete" => notes_delete(store, args),
        "notes.restore" => notes_restore(store, args),
        "notes.duplicate" => notes_duplicate(store, args),
        "tasks.list" => tasks_list(store, args),
        "tasks.save" => tasks_save(store, args),
        "tasks.toggle" => tasks_toggle(store, args),
        "tasks.delete" => tasks_delete(store, args),
        "tasks.restore" => tasks_restore(store, args),
        "tasks.clear_completed" => tasks_clear_completed(store, args),
        "calendar.month" => calendar_month(store, args),
        "calendar.day" => calendar_day(store, args),
        "activity.heatmap" => activity_heatmap(store, args),
        "export.json" => export_json(store, args),
        "import.json" => import_json(store, args),
        _ => crate::extras::handle(store, method, args),
    }
}

// ---------------------------------------------------------------------------
// helpers de argumentos
// ---------------------------------------------------------------------------

pub(crate) fn need_i64(a: &Value, k: &str) -> Result<i64, ApiErr> {
    a.get(k)
        .and_then(Value::as_i64)
        .ok_or_else(|| ApiErr::invalid(format!("argumento ausente ou inválido: {k}")))
}

pub(crate) fn need_day(a: &Value, k: &str) -> Result<i32, ApiErr> {
    let v = need_i64(a, k)?;
    if !(-1..=84200).contains(&v) {
        return Err(ApiErr::invalid(format!("dia fora do intervalo: {k}={v}")));
    }
    Ok(v as i32)
}

pub(crate) fn need_str<'a>(a: &'a Value, k: &str) -> Result<&'a str, ApiErr> {
    a.get(k)
        .and_then(Value::as_str)
        .ok_or_else(|| ApiErr::invalid(format!("argumento ausente ou inválido: {k}")))
}

pub(crate) fn opt_str(a: &Value, k: &str) -> Option<String> {
    a.get(k).and_then(Value::as_str).map(str::to_string)
}

pub(crate) fn opt_bool(a: &Value, k: &str) -> Option<bool> {
    a.get(k).and_then(Value::as_bool)
}

pub(crate) fn opt_u64(a: &Value, k: &str) -> Option<u64> {
    a.get(k).and_then(Value::as_u64)
}

pub(crate) fn save_or_err(store: &Store) -> Result<(), ApiErr> {
    store.save().map_err(|e| ApiErr {
        code: "save_failed",
        msg: format!("falha ao salvar: {e}"),
    })
}

pub(crate) fn now_ms() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

// ---------------------------------------------------------------------------
// notas
// ---------------------------------------------------------------------------

fn note_card(n: &Note) -> Map<String, Value> {
    let mut m = Map::new();
    m.insert("id".into(), json!(n.id));
    m.insert("title".into(), json!(n.title));
    m.insert("display_title".into(), json!(display_title(n)));
    m.insert("preview".into(), json!(preview(n)));
    m.insert("created_at".into(), json!(n.created_at));
    m.insert("updated_at".into(), json!(n.updated_at));
    m.insert("created_day".into(), json!(n.created_day));
    m.insert("updated_day".into(), json!(n.updated_day));
    m.insert("pinned".into(), json!(n.pinned));
    m.insert("blur".into(), json!(n.blur));
    m.insert("tags".into(), json!(n.tags));
    m.insert("words".into(), json!(word_count(n)));
    m.insert("chars".into(), json!(char_count(n)));
    m
}

fn note_detail(n: &Note) -> Value {
    let mut m = note_card(n);
    m.insert("body".into(), json!(n.body));
    Value::Object(m)
}

fn score_note(note: &Note, qtokens: &[String]) -> Option<i32> {
    if qtokens.is_empty() {
        return Some(0);
    }
    let title_f = fold(&note.title);
    let body_f = fold(&note.body);
    let tags_f: Vec<String> = note.tags.iter().map(|t| fold(t)).collect();
    let mut score: i32 = 0;
    for t in qtokens {
        if let Some(tagq) = t.strip_prefix('#') {
            if tagq.is_empty() {
                continue;
            }
            if tags_f.iter().any(|x| x.contains(tagq)) {
                score += 5;
            } else {
                return None;
            }
        } else {
            let mut hit = 0;
            if title_f.contains(t.as_str()) {
                hit += 6;
            }
            if tags_f.iter().any(|x| x.contains(t.as_str())) {
                hit += 3;
            }
            if body_f.contains(t.as_str()) {
                hit += 1;
            }
            if hit == 0 {
                return None;
            }
            score += hit;
        }
    }
    Some(score)
}

fn notes_list(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    let query = opt_str(args, "query").unwrap_or_default();
    let filter = opt_str(args, "filter").unwrap_or_else(|| "all".into());
    let tag = opt_str(args, "tag").unwrap_or_default();
    let sort = opt_str(args, "sort").unwrap_or_else(|| "recent".into());
    let qtokens = query_tokens(&query);
    let has_query = !qtokens.is_empty();
    let tag_f = fold(tag.trim());

    let mut total: u32 = 0;
    let mut pinned_count: u32 = 0;
    let mut tag_counts: BTreeMap<String, (String, u32)> = BTreeMap::new();
    let mut scored: Vec<(&Note, i32)> = Vec::new();

    for n in &store.data.notes {
        total += 1;
        if n.pinned {
            pinned_count += 1;
        }
        for t in &n.tags {
            let f = fold(t);
            let entry = tag_counts.entry(f).or_insert_with(|| (t.clone(), 0));
            entry.1 += 1;
        }
        if filter == "pinned" && !n.pinned {
            continue;
        }
        if filter == "tag" {
            if tag_f.is_empty() {
                continue;
            }
            if !n.tags.iter().any(|t| fold(t) == tag_f) {
                continue;
            }
        }
        if let Some(score) = score_note(n, &qtokens) {
            scored.push((n, score));
        }
    }

    scored.sort_by(|a, b| {
        b.0.pinned
            .cmp(&a.0.pinned)
            .then_with(|| {
                if has_query {
                    b.1.cmp(&a.1).then(b.0.updated_at.cmp(&a.0.updated_at))
                } else {
                    match sort.as_str() {
                        "created" => b.0.created_at.cmp(&a.0.created_at),
                        "alpha" => fold(&display_title(a.0)).cmp(&fold(&display_title(b.0))),
                        _ => b
                            .0
                            .updated_at
                            .cmp(&a.0.updated_at)
                            .then(b.0.created_at.cmp(&a.0.created_at)),
                    }
                }
            })
            .then(a.0.id.cmp(&b.0.id))
    });

    let shown = scored.len();
    let cards: Vec<Value> = scored
        .iter()
        .map(|(n, _)| Value::Object(note_card(n)))
        .collect();

    let mut tags: Vec<(String, u32)> = tag_counts.into_values().collect();
    tags.sort_by(|a, b| b.1.cmp(&a.1).then(fold(&a.0).cmp(&fold(&b.0))));
    let tags_json: Vec<Value> = tags
        .into_iter()
        .map(|(name, count)| json!({"name": name, "count": count}))
        .collect();

    let a = store.activity_at(today);
    Ok(json!({
        "notes": cards,
        "shown": shown,
        "total": total,
        "pinned": pinned_count,
        "tags": tags_json,
        "activity_today": a.total(),
    }))
}

fn notes_get(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let n = store
        .data
        .notes
        .iter()
        .find(|n| n.id == id)
        .ok_or_else(|| ApiErr::not_found("nota não encontrada"))?;
    Ok(json!({"note": note_detail(n)}))
}

fn notes_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let id = opt_u64(args, "id");
    let title_opt = opt_str(args, "title");
    let body_opt = opt_str(args, "body");
    let tags_opt: Option<Vec<String>> = match args.get("tags") {
        Some(Value::Array(items)) => Some(
            items
                .iter()
                .filter_map(|v| v.as_str().map(str::to_string))
                .collect(),
        ),
        _ => None,
    };
    let blur_opt = opt_bool(args, "blur");
    let pin_opt = opt_bool(args, "pinned");

    match id {
        Some(id) => {
            let idx = store
                .data
                .notes
                .iter()
                .position(|n| n.id == id)
                .ok_or_else(|| ApiErr::not_found("nota não encontrada"))?;
            let mut content_changed = false;
            let mut count_edit = false;
            {
                let n = &mut store.data.notes[idx];
                if let Some(t) = title_opt {
                    let t = truncate_chars(&t, 500);
                    if t != n.title {
                        n.title = t;
                        content_changed = true;
                    }
                }
                if let Some(b) = body_opt {
                    let b = truncate_chars(&b, 2_000_000);
                    if b != n.body {
                        n.body = b;
                        content_changed = true;
                    }
                }
                if let Some(tags) = &tags_opt {
                    let clean = sanitize_tags(tags);
                    if clean != n.tags {
                        n.tags = clean;
                        content_changed = true;
                    }
                }
                if let Some(p) = pin_opt {
                    n.pinned = p;
                }
                if let Some(b) = blur_opt {
                    n.blur = b;
                }
                if content_changed {
                    n.updated_at = now;
                    n.updated_day = today;
                    if n.edit_counted_day != today {
                        n.edit_counted_day = today;
                        count_edit = true;
                    }
                }
            }
            if count_edit {
                store.bump(today, |a| a.notes_edited += 1);
            }
            if content_changed {
                let (ht, hd) = {
                    let n = &store.data.notes[idx];
                    (display_title(n), preview(n))
                };
                history::push(&mut store.data, now, today, "note", "edited", &ht, &hd, id);
            }
            save_or_err(store)?;
            let n = &store.data.notes[idx];
            Ok(json!({
                "created": false,
                "id": n.id,
                "card": note_card(n),
                "activity_today": store.activity_at(today).total(),
            }))
        }
        None => {
            let id = store.alloc_note_id();
            let title = truncate_chars(&title_opt.unwrap_or_default(), 500);
            let body = truncate_chars(&body_opt.unwrap_or_default(), 2_000_000);
            let tags = sanitize_tags(&tags_opt.unwrap_or_default());
            let note = Note {
                id,
                title,
                body,
                created_at: now,
                updated_at: now,
                created_day: today,
                updated_day: today,
                pinned: pin_opt.unwrap_or(false),
                blur: blur_opt.unwrap_or(false),
                tags,
                // -1 = edição ainda não contou hoje; a primeira edição do dia conta +1.
                edit_counted_day: -1,
            };
            let card = note_card(&note);
            let (ht, hd) = (display_title(&note), preview(&note));
            store.data.notes.push(note);
            store.bump(today, |a| a.notes_created += 1);
            history::push(&mut store.data, now, today, "note", "created", &ht, &hd, id);
            save_or_err(store)?;
            Ok(json!({
                "created": true,
                "id": id,
                "card": card,
                "activity_today": store.activity_at(today).total(),
            }))
        }
    }
}

/// `pin == true` → altera `pinned`; `pin == false` → altera `blur`.
fn notes_set_flag(store: &mut Store, args: &Value, pin: bool) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let value = opt_bool(args, if pin { "pinned" } else { "blur" })
        .ok_or_else(|| ApiErr::invalid("valor booleano ausente"))?;
    let (pinned, blur) = {
        let n = store
            .data
            .notes
            .iter_mut()
            .find(|n| n.id == id)
            .ok_or_else(|| ApiErr::not_found("nota não encontrada"))?;
        if pin {
            n.pinned = value;
        } else {
            n.blur = value;
        }
        (n.pinned, n.blur)
    };
    save_or_err(store)?;
    Ok(json!({"id": id, "pinned": pinned, "blur": blur}))
}

fn notes_delete(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let idx = store
        .data
        .notes
        .iter()
        .position(|n| n.id == id)
        .ok_or_else(|| ApiErr::not_found("nota não encontrada"))?;
    let removed = store.data.notes.remove(idx);
    let now = args.get("now").and_then(Value::as_i64).unwrap_or_else(now_ms);
    let day = args
        .get("today")
        .and_then(Value::as_i64)
        .filter(|d| (-1..=84_200).contains(d))
        .map(|d| d as i32)
        .unwrap_or(removed.updated_day);
    history::push(
        &mut store.data,
        now,
        day,
        "note",
        "deleted",
        &display_title(&removed),
        &preview(&removed),
        removed.id,
    );
    save_or_err(store)?;
    Ok(json!({"note": to_json(&removed)}))
}

fn notes_restore(store: &mut Store, args: &Value) -> ApiResult {
    let raw = args
        .get("note")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("nota ausente para restaurar"))?;
    let mut note: Note =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("nota inválida: {e}")))?;
    if note.id == 0 || store.data.notes.iter().any(|n| n.id == note.id) {
        note.id = store.alloc_note_id();
    } else {
        store.data.next_note_id = store.data.next_note_id.max(note.id.saturating_add(1));
    }
    note.title = truncate_chars(&note.title, 500);
    note.body = truncate_chars(&note.body, 2_000_000);
    note.tags = sanitize_tags(&note.tags);
    let id = note.id;
    let card = note_card(&note);
    let now = args.get("now").and_then(Value::as_i64).unwrap_or_else(now_ms);
    let day = args
        .get("today")
        .and_then(Value::as_i64)
        .filter(|d| (-1..=84_200).contains(d))
        .map(|d| d as i32)
        .unwrap_or(note.updated_day);
    history::push(
        &mut store.data,
        now,
        day,
        "note",
        "restored",
        &display_title(&note),
        "Nota restaurada",
        id,
    );
    store.data.notes.push(note);
    save_or_err(store)?;
    Ok(json!({"id": id, "card": card}))
}

fn notes_duplicate(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let original = store
        .data
        .notes
        .iter()
        .find(|n| n.id == id)
        .cloned()
        .ok_or_else(|| ApiErr::not_found("nota não encontrada"))?;
    let new_id = store.alloc_note_id();
    let title = if original.title.trim().is_empty() {
        original.title.clone()
    } else {
        format!("{} (cópia)", truncate_chars(original.title.trim(), 480))
    };
    let copy = Note {
        id: new_id,
        title,
        body: original.body,
        created_at: now,
        updated_at: now,
        created_day: today,
        updated_day: today,
        pinned: false,
        blur: original.blur,
        tags: original.tags,
        edit_counted_day: -1,
    };
    let card = note_card(&copy);
    let (ht, hd) = (display_title(&copy), preview(&copy));
    store.data.notes.push(copy);
    store.bump(today, |a| a.notes_created += 1);
    history::push(&mut store.data, now, today, "note", "duplicated", &ht, &hd, new_id);
    save_or_err(store)?;
    Ok(json!({"id": new_id, "card": card}))
}

// ---------------------------------------------------------------------------
// tarefas
// ---------------------------------------------------------------------------

fn task_item(t: &Task, today: i32) -> Value {
    let (due_relation, days_until) = if t.done {
        ("done", t.due_day.map(|d| d as i64 - today as i64))
    } else {
        match t.due_day {
            None => ("none", None),
            Some(d) => {
                let rel = if d < today {
                    "overdue"
                } else if d == today {
                    "today"
                } else if d == today + 1 {
                    "tomorrow"
                } else if d <= today + 7 {
                    "soon"
                } else {
                    "later"
                };
                (rel, Some(d as i64 - today as i64))
            }
        }
    };
    json!({
        "id": t.id,
        "title": t.title,
        "details": t.details,
        "done": t.done,
        "priority": t.priority,
        "due_day": t.due_day,
        "created_at": t.created_at,
        "updated_at": t.updated_at,
        "created_day": t.created_day,
        "completed_at": t.completed_at,
        "completed_day": t.completed_day,
        "due_relation": due_relation,
        "days_until": days_until,
    })
}

fn task_counts(store: &Store, today: i32) -> Map<String, Value> {
    let mut all = 0u32;
    let mut done = 0u32;
    let mut overdue = 0u32;
    let mut due_today = 0u32;
    let mut high_open = 0u32;
    for t in &store.data.tasks {
        all += 1;
        if t.done {
            done += 1;
        } else {
            if t.due_day.map(|d| d < today).unwrap_or(false) {
                overdue += 1;
            }
            if t.due_day == Some(today) {
                due_today += 1;
            }
            if t.priority >= 2 {
                high_open += 1;
            }
        }
    }
    let mut m = Map::new();
    m.insert("all".into(), json!(all));
    m.insert("open".into(), json!(all - done));
    m.insert("done".into(), json!(done));
    m.insert("overdue".into(), json!(overdue));
    m.insert("due_today".into(), json!(due_today));
    m.insert("high_open".into(), json!(high_open));
    m
}

fn sorted_tasks(store: &Store) -> (Vec<&Task>, Vec<&Task>) {
    let mut open: Vec<&Task> = store.data.tasks.iter().filter(|t| !t.done).collect();
    let mut done: Vec<&Task> = store.data.tasks.iter().filter(|t| t.done).collect();
    open.sort_by(|a, b| {
        let ka = (
            a.due_day.is_none(),
            a.due_day.unwrap_or(i32::MAX),
            std::cmp::Reverse(a.priority),
            std::cmp::Reverse(a.created_at),
        );
        let kb = (
            b.due_day.is_none(),
            b.due_day.unwrap_or(i32::MAX),
            std::cmp::Reverse(b.priority),
            std::cmp::Reverse(b.created_at),
        );
        ka.cmp(&kb).then(a.id.cmp(&b.id))
    });
    done.sort_by(|a, b| {
        b.completed_at
            .unwrap_or(0)
            .cmp(&a.completed_at.unwrap_or(0))
            .then(a.id.cmp(&b.id))
    });
    (open, done)
}

fn tasks_list(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    let filter = opt_str(args, "filter").unwrap_or_else(|| "all".into());
    let (open, done) = sorted_tasks(store);
    let all_count = open.len() + done.len();
    let done_count = done.len();
    let mut items: Vec<Value> = Vec::new();
    match filter.as_str() {
        "open" => items.extend(open.iter().map(|t| task_item(t, today))),
        "done" => items.extend(done.iter().map(|t| task_item(t, today))),
        _ => {
            items.extend(open.iter().map(|t| task_item(t, today)));
            items.extend(done.iter().map(|t| task_item(t, today)));
        }
    }
    let progress = if all_count == 0 {
        0.0
    } else {
        done_count as f64 / all_count as f64
    };
    Ok(json!({
        "tasks": items,
        "counts": task_counts(store, today),
        "progress": progress,
        "today": today,
        "activity_today": store.activity_at(today).total(),
    }))
}

fn tasks_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let id = opt_u64(args, "id");
    let title_opt = opt_str(args, "title");
    let details_opt = opt_str(args, "details");
    let priority_opt = args.get("priority").and_then(Value::as_u64).map(|p| p.min(2) as u8);
    // `None` = argumento ausente; `Some(None)` = null (limpar prazo).
    let due_opt: Option<Option<i32>> = match args.get("due_day") {
        None => None,
        Some(Value::Null) => Some(None),
        Some(v) => match v.as_i64() {
            Some(d) if (-1..=84200).contains(&d) => Some(Some(d as i32)),
            _ => return Err(ApiErr::invalid("due_day inválido")),
        },
    };

    match id {
        Some(id) => {
            let idx = store
                .data
                .tasks
                .iter()
                .position(|t| t.id == id)
                .ok_or_else(|| ApiErr::not_found("tarefa não encontrada"))?;
            if let Some(t) = &title_opt {
                if t.trim().is_empty() {
                    return Err(ApiErr::invalid("dê um título à tarefa"));
                }
            }
            {
                let t = &mut store.data.tasks[idx];
                if let Some(title) = &title_opt {
                    t.title = truncate_chars(title.trim(), 300);
                }
                if let Some(d) = &details_opt {
                    t.details = truncate_chars(d, 20_000);
                }
                if let Some(p) = priority_opt {
                    t.priority = p;
                }
                if let Some(due) = due_opt {
                    t.due_day = due;
                }
                t.updated_at = now;
                t.updated_day = today;
            }
            let (ht, hd) = {
                let t = &store.data.tasks[idx];
                (t.title.clone(), truncate_chars(&collapse_ws(&t.details), 120))
            };
            history::push(&mut store.data, now, today, "task", "edited", &ht, &hd, id);
            save_or_err(store)?;
            let t = &store.data.tasks[idx];
            Ok(json!({
                "created": false,
                "id": t.id,
                "task": task_item(t, today),
                "counts": task_counts(store, today),
            }))
        }
        None => {
            let title = title_opt.unwrap_or_default();
            let title = title.trim();
            if title.is_empty() {
                return Err(ApiErr::invalid("dê um título à tarefa"));
            }
            let id = store.alloc_task_id();
            let task = Task {
                id,
                title: truncate_chars(title, 300),
                details: truncate_chars(&details_opt.unwrap_or_default(), 20_000),
                done: false,
                priority: priority_opt.unwrap_or(1),
                due_day: due_opt.unwrap_or(None),
                created_at: now,
                updated_at: now,
                created_day: today,
                updated_day: today,
                completed_at: None,
                completed_day: None,
            };
            let item = task_item(&task, today);
            let (ht, hd) = (task.title.clone(), truncate_chars(&collapse_ws(&task.details), 120));
            store.data.tasks.push(task);
            store.bump(today, |a| a.tasks_created += 1);
            history::push(&mut store.data, now, today, "task", "created", &ht, &hd, id);
            save_or_err(store)?;
            Ok(json!({
                "created": true,
                "id": id,
                "task": item,
                "counts": task_counts(store, today),
                "activity_today": store.activity_at(today).total(),
            }))
        }
    }
}

fn tasks_toggle(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let idx = store
        .data
        .tasks
        .iter()
        .position(|t| t.id == id)
        .ok_or_else(|| ApiErr::not_found("tarefa não encontrada"))?;

    let (became_done, decrement_day) = {
        let t = &mut store.data.tasks[idx];
        if t.done {
            let day = t.completed_day.unwrap_or(today);
            t.done = false;
            t.completed_at = None;
            t.completed_day = None;
            t.updated_at = now;
            (false, Some(day))
        } else {
            t.done = true;
            t.completed_at = Some(now);
            t.completed_day = Some(today);
            t.updated_at = now;
            (true, None)
        }
    };
    if became_done {
        store.bump(today, |a| a.tasks_completed += 1);
    } else if let Some(day) = decrement_day {
        store.bump(day, |a| {
            a.tasks_completed = a.tasks_completed.saturating_sub(1)
        });
    }
    {
        let title = store.data.tasks[idx].title.clone();
        history::push(
            &mut store.data,
            now,
            today,
            "task",
            if became_done { "done" } else { "reopened" },
            &title,
            if became_done { "Tarefa concluída" } else { "Tarefa reaberta" },
            id,
        );
    }
    save_or_err(store)?;
    let t = &store.data.tasks[idx];
    Ok(json!({
        "task": task_item(t, today),
        "counts": task_counts(store, today),
        "activity_today": store.activity_at(today).total(),
    }))
}

fn tasks_delete(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let idx = store
        .data
        .tasks
        .iter()
        .position(|t| t.id == id)
        .ok_or_else(|| ApiErr::not_found("tarefa não encontrada"))?;
    let removed = store.data.tasks.remove(idx);
    let now = args.get("now").and_then(Value::as_i64).unwrap_or_else(now_ms);
    let day = args
        .get("today")
        .and_then(Value::as_i64)
        .filter(|d| (-1..=84_200).contains(d))
        .map(|d| d as i32)
        .unwrap_or(removed.updated_day);
    history::push(
        &mut store.data,
        now,
        day,
        "task",
        "deleted",
        &removed.title,
        &truncate_chars(&collapse_ws(&removed.details), 120),
        removed.id,
    );
    save_or_err(store)?;
    Ok(json!({"task": to_json(&removed)}))
}

fn tasks_restore(store: &mut Store, args: &Value) -> ApiResult {
    let raw = args
        .get("task")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("tarefa ausente para restaurar"))?;
    let mut task: Task =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("tarefa inválida: {e}")))?;
    if task.id == 0 || store.data.tasks.iter().any(|t| t.id == task.id) {
        task.id = store.alloc_task_id();
    } else {
        store.data.next_task_id = store.data.next_task_id.max(task.id.saturating_add(1));
    }
    let id = task.id;
    let now = args.get("now").and_then(Value::as_i64).unwrap_or_else(now_ms);
    let day = args
        .get("today")
        .and_then(Value::as_i64)
        .filter(|d| (-1..=84_200).contains(d))
        .map(|d| d as i32)
        .unwrap_or(task.created_day);
    history::push(
        &mut store.data,
        now,
        day,
        "task",
        "restored",
        &task.title,
        "Tarefa restaurada",
        id,
    );
    store.data.tasks.push(task);
    save_or_err(store)?;
    Ok(json!({"id": id}))
}

fn tasks_clear_completed(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    let before = store.data.tasks.len();
    store.data.tasks.retain(|t| !t.done);
    let removed = before - store.data.tasks.len();
    if removed > 0 {
        let now = args.get("now").and_then(Value::as_i64).unwrap_or_else(now_ms);
        let detail = if removed == 1 {
            "1 tarefa concluída removida".to_string()
        } else {
            format!("{removed} tarefas concluídas removidas")
        };
        history::push(
            &mut store.data,
            now,
            today,
            "task",
            "cleared",
            "Tarefas concluídas",
            &detail,
            0,
        );
    }
    save_or_err(store)?;
    Ok(json!({
        "removed": removed,
        "counts": task_counts(store, today),
    }))
}

// ---------------------------------------------------------------------------
// calendário e atividade
// ---------------------------------------------------------------------------

fn calendar_month(store: &mut Store, args: &Value) -> ApiResult {
    let year = need_i64(args, "year")? as i32;
    let month = need_i64(args, "month")? as u32;
    let today = need_day(args, "today")?;
    stats::month(store, year, month, today).map_err(ApiErr::invalid)
}

fn calendar_day(store: &mut Store, args: &Value) -> ApiResult {
    let day = need_day(args, "day")?;
    let today = need_day(args, "today")?;
    let a = store.activity_at(day);

    let mut notes: Vec<&Note> = store
        .data
        .notes
        .iter()
        .filter(|n| n.created_day == day || n.updated_day == day)
        .collect();
    notes.sort_by(|x, y| {
        y.pinned
            .cmp(&x.pinned)
            .then(y.updated_at.cmp(&x.updated_at))
            .then(x.id.cmp(&y.id))
    });

    let mut tasks_due: Vec<&Task> = store
        .data
        .tasks
        .iter()
        .filter(|t| t.due_day == Some(day) && t.completed_day != Some(day))
        .collect();
    tasks_due.sort_by(|x, y| {
        x.done
            .cmp(&y.done)
            .then(y.priority.cmp(&x.priority))
            .then(x.id.cmp(&y.id))
    });

    let mut tasks_completed: Vec<&Task> = store
        .data
        .tasks
        .iter()
        .filter(|t| t.completed_day == Some(day))
        .collect();
    tasks_completed.sort_by(|x, y| {
        y.completed_at
            .unwrap_or(0)
            .cmp(&x.completed_at.unwrap_or(0))
            .then(x.id.cmp(&y.id))
    });

    Ok(json!({
        "day": day,
        "today": today,
        "activity": {
            "day": day,
            "total": a.total(),
            "notes_created": a.notes_created,
            "notes_edited": a.notes_edited,
            "tasks_created": a.tasks_created,
            "tasks_completed": a.tasks_completed,
        },
        "notes": notes.iter().map(|n| Value::Object(note_card(n))).collect::<Vec<_>>(),
        "tasks_due": tasks_due.iter().map(|t| task_item(t, today)).collect::<Vec<_>>(),
        "tasks_completed": tasks_completed.iter().map(|t| task_item(t, today)).collect::<Vec<_>>(),
    }))
}

fn activity_heatmap(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    Ok(stats::heatmap(store, today))
}

// ---------------------------------------------------------------------------
// backup e informações
// ---------------------------------------------------------------------------

fn app_info(store: &Store) -> Value {
    json!({
        "name": "Noel Notes",
        "version": env!("CARGO_PKG_VERSION"),
        "schema": SCHEMA,
        "notes": store.data.notes.len(),
        "tasks": store.data.tasks.len(),
        "activity_days": store.data.activity.len(),
        "recovered": store.recovered,
        "load_note": store.load_note,
    })
}

fn export_json(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let (json_text, filename) = store.export_json(now, today);
    Ok(json!({
        "json": json_text,
        "filename": filename,
        "bytes": json_text.len(),
        "notes": store.data.notes.len(),
        "tasks": store.data.tasks.len(),
    }))
}

fn import_json(store: &mut Store, args: &Value) -> ApiResult {
    let text = need_str(args, "json")?;
    let now = need_i64(args, "now").unwrap_or(0);
    let summary = store.import_backup(text, now).map_err(|e| ApiErr {
        code: "import_failed",
        msg: e,
    })?;
    Ok(json!({
        "notes": summary.notes,
        "tasks": summary.tasks,
        "activity_days": summary.activity_days,
        "reassigned_ids": summary.reassigned_ids,
    }))
}
