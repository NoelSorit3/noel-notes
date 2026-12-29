//! Handlers das funcionalidades extras: DNS, varredura de portas, estudos, histórico e quadros.
//! Entram no mesmo contrato de `api::handle`: sempre `{"ok": true|false, ...}`.

use crate::api::{need_day, need_i64, need_str, opt_bool, opt_str, opt_u64, save_or_err, ApiErr};
use crate::dns;
use crate::history;
use crate::model::{
    normalize_color, CanvasBoard, CanvasEdge, CanvasNode, StudyCard, StudyDeck, MAX_BOARDS,
    MAX_CARDS_PER_DECK, MAX_DECKS, MAX_EDGES_PER_BOARD, MAX_NODES_PER_BOARD,
};
use crate::scan;
use crate::store::{normalize_data, to_json, Store};
use crate::study;
use crate::text::{collapse_ws, truncate_chars};
use serde_json::{json, Value};
use std::sync::atomic::{AtomicU16, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

type ApiResult = Result<Value, ApiErr>;

pub(crate) fn handle(store: &mut Store, method: &str, args: &Value) -> ApiResult {
    match method {
        "dns.types" => dns_types(),
        "dns.build" => dns_build(args),
        "dns.parse" => dns_parse(store, args),
        "scan.ports" => scan_ports(args),
        "scan.record" => scan_record(store, args),
        "study.list" => study_list(store, args),
        "study.deck" => study_deck(store, args),
        "study.deck.save" => study_deck_save(store, args),
        "study.deck.delete" => study_deck_delete(store, args),
        "study.deck.restore" => study_deck_restore(store, args),
        "study.card.save" => study_card_save(store, args),
        "study.card.delete" => study_card_delete(store, args),
        "study.card.restore" => study_card_restore(store, args),
        "study.session.start" => study_session_start(store, args),
        "study.grade" => study_grade(store, args),
        "study.session.end" => study_session_end(store, args),
        "history.list" => history_list(store, args),
        "history.clear" => history_clear(store, args),
        "canvas.list" => canvas_list(store),
        "canvas.get" => canvas_get(store, args),
        "canvas.save" => canvas_save(store, args),
        "canvas.delete" => canvas_delete(store, args),
        "canvas.restore" => canvas_restore(store, args),
        "canvas.node.save" => canvas_node_save(store, args),
        "canvas.node.delete" => canvas_node_delete(store, args),
        "canvas.node.restore" => canvas_node_restore(store, args),
        "canvas.edge.add" => canvas_edge_add(store, args),
        "canvas.edge.delete" => canvas_edge_delete(store, args),
        "canvas.edge.restore" => canvas_edge_restore(store, args),
        _ => Err(ApiErr {
            code: "unknown_method",
            msg: format!("método desconhecido: {method}"),
        }),
    }
}

fn opt_day(args: &Value, key: &str) -> Option<i32> {
    args.get(key)
        .and_then(Value::as_i64)
        .filter(|d| (-1..=84_200).contains(d))
        .map(|d| d as i32)
}

fn u32_arg(args: &Value, key: &str) -> u32 {
    args.get(key)
        .and_then(Value::as_u64)
        .unwrap_or(0)
        .min(100_000) as u32
}

fn opt_f32(args: &Value, key: &str) -> Option<f32> {
    args.get(key)
        .and_then(Value::as_f64)
        .map(|v| v as f32)
        .filter(|v| v.is_finite())
}

fn opt_bool_opt(args: &Value, key: &str) -> Option<bool> {
    opt_bool(args, key)
}

// ---------------------------------------------------------------------------
// DNS
// ---------------------------------------------------------------------------

static QUERY_SEQ: AtomicU16 = AtomicU16::new(0);

fn next_query_id() -> u16 {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.subsec_nanos())
        .unwrap_or(0);
    let seq = QUERY_SEQ.fetch_add(1, Ordering::Relaxed) as u32;
    let mixed = nanos
        ^ (nanos >> 16)
        ^ (seq << 3)
        ^ std::process::id().wrapping_mul(2_654_435_761);
    let v = (mixed ^ (mixed >> 11)) & 0xFFFF;
    if v == 0 {
        1
    } else {
        v as u16
    }
}

fn dns_types() -> ApiResult {
    let types: Vec<&str> = dns::DNS_TYPES.iter().map(|(n, _)| *n).collect();
    Ok(json!({"types": types}))
}

fn dns_build(args: &Value) -> ApiResult {
    let host = need_str(args, "host")?;
    let typ = opt_str(args, "type").unwrap_or_else(|| "A".into());
    let id = next_query_id();
    let built = dns::build_query(host, &typ, id).map_err(ApiErr::invalid)?;
    Ok(json!({
        "id": built.id,
        "host": built.host,
        "qname": built.qname,
        "type": built.rtype,
        "qtype": built.qtype,
        "auto_ptr": built.auto_ptr,
        "edns": built.edns,
        "query_hex": built.hex,
    }))
}

fn dns_parse(store: &mut Store, args: &Value) -> ApiResult {
    let id = need_i64(args, "id")?;
    if !(0..=65535).contains(&id) {
        return Err(ApiErr::invalid("identificador de consulta inválido"));
    }
    let host = need_str(args, "host")?;
    let typ = opt_str(args, "type").unwrap_or_else(|| "A".into());
    let server = need_str(args, "server")?;
    let hex = need_str(args, "response_hex")?;
    let elapsed = need_i64(args, "elapsed_ms")
        .unwrap_or(0)
        .clamp(0, 600_000);
    let auto_ptr = opt_bool(args, "auto_ptr").unwrap_or(false);
    let qname = opt_str(args, "qname").unwrap_or_default();
    let bytes = dns::hex_decode(hex, 70_000).map_err(|e| ApiErr {
        code: "dns_bad_packet",
        msg: e,
    })?;
    let res = dns::parse_response(&bytes, id as u16).map_err(|e| ApiErr {
        code: "dns_bad_packet",
        msg: e,
    })?;
    let when = opt_str(args, "when").unwrap_or_default();
    let title = dns::note_title(host, &typ);
    let body = dns::note_body(host, &typ, server, &res, elapsed, &when);

    if let (Some(now), Some(day)) = (
        args.get("now").and_then(Value::as_i64),
        opt_day(args, "today"),
    ) {
        let detail = if res.answers.is_empty() {
            format!("{} · {} ms · {}", res.status, elapsed, server)
        } else {
            let n = res.answers.len();
            format!(
                "{} {} · {} ms · {}",
                n,
                if n == 1 { "resposta" } else { "respostas" },
                elapsed,
                server
            )
        };
        history::push(&mut store.data, now, day, "dns", "lookup", &title, &detail, 0);
        save_or_err(store)?;
    }

    let answers: Vec<Value> = res
        .answers
        .iter()
        .map(|a| {
            json!({
                "name": a.name,
                "type": a.rtype,
                "ttl": a.ttl,
                "value": a.value,
            })
        })
        .collect();
    Ok(json!({
        "host": host,
        "type": typ,
        "server": server,
        "qname": qname,
        "auto_ptr": auto_ptr,
        "rcode": res.rcode,
        "status": res.status,
        "status_text": res.status_text,
        "answered": !res.answers.is_empty(),
        "truncated": res.truncated,
        "answers": answers,
        "elapsed_ms": elapsed,
        "note_title": title,
        "note_body": body,
        "note_tags": ["dns"],
    }))
}

// ---------------------------------------------------------------------------
// varredura de portas
// ---------------------------------------------------------------------------

fn scan_ports(args: &Value) -> ApiResult {
    let spec = opt_str(args, "spec").unwrap_or_default();
    let preset = opt_str(args, "preset").unwrap_or_default();
    let (ports, out_spec, out_preset) = if !spec.trim().is_empty() {
        let ports = scan::parse_ports(&spec).map_err(ApiErr::invalid)?;
        let s = scan::normalize_spec(&ports);
        (ports, s, String::new())
    } else {
        let pid = if preset.trim().is_empty() {
            "common"
        } else {
            preset.trim()
        };
        let ports = scan::preset_ports(pid).map_err(ApiErr::invalid)?;
        let s = scan::normalize_spec(&ports);
        (ports, s, pid.to_string())
    };
    let list: Vec<Value> = ports
        .iter()
        .map(|p| json!({"port": p, "service": scan::service_name(*p)}))
        .collect();
    let presets: Vec<Value> = scan::PRESETS
        .iter()
        .map(|(id, label, s)| {
            json!({
                "id": id,
                "label": label,
                "spec": s,
                "count": scan::parse_ports(s).map(|v| v.len()).unwrap_or(0),
            })
        })
        .collect();
    Ok(json!({
        "ports": list,
        "count": list.len(),
        "spec": out_spec,
        "preset": out_preset,
        "presets": presets,
    }))
}

fn parse_open_list(raw: Option<&Value>) -> Vec<(u16, i64)> {
    let mut out: Vec<(u16, i64)> = Vec::new();
    if let Some(Value::Array(items)) = raw {
        for it in items.iter().take(scan::MAX_SCAN_PORTS) {
            let p = it.get("port").and_then(Value::as_u64).unwrap_or(0);
            if p == 0 || p > 65535 {
                continue;
            }
            let ms = it
                .get("ms")
                .and_then(Value::as_i64)
                .unwrap_or(0)
                .clamp(0, 600_000);
            out.push((p as u16, ms));
        }
    }
    out.sort_by_key(|(p, _)| *p);
    out
}

fn scan_record(store: &mut Store, args: &Value) -> ApiResult {
    let mode = opt_str(args, "mode").unwrap_or_else(|| "host".into());
    let target = opt_str(args, "target").unwrap_or_default();
    let target = truncate_chars(target.trim(), 80);
    let when = opt_str(args, "when").unwrap_or_default();
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let elapsed = need_i64(args, "elapsed_ms")
        .unwrap_or(0)
        .clamp(0, 3_600_000);
    let total = args
        .get("total")
        .and_then(Value::as_u64)
        .unwrap_or(0)
        .min(1_000_000) as usize;

    let (summary, title, body, history_title) = if mode == "lan" {
        if target.is_empty() {
            return Err(ApiErr::invalid("informe a faixa da rede local"));
        }
        let mut hosts: Vec<(String, Vec<(u16, i64)>)> = Vec::new();
        if let Some(Value::Array(items)) = args.get("hosts") {
            for h in items.iter().take(256) {
                let ip = h.get("ip").and_then(Value::as_str).unwrap_or("").trim();
                if ip.is_empty() {
                    continue;
                }
                let open = parse_open_list(h.get("open"));
                if open.is_empty() {
                    continue;
                }
                hosts.push((truncate_chars(ip, 64), open));
            }
        }
        let summary = scan::lan_summary(hosts.len(), total, elapsed);
        let (title, body) = scan::lan_note(&target, &when, &hosts, total, elapsed);
        let hist = format!("Rede local · {target}");
        (summary, title, body, hist)
    } else {
        if target.is_empty() {
            return Err(ApiErr::invalid("informe o host de destino"));
        }
        let open = parse_open_list(args.get("open"));
        let summary = scan::host_summary(open.len(), total, elapsed);
        let (title, body) = scan::host_note(&target, &when, &open, total, elapsed);
        let hist = format!("Varredura · {target}");
        (summary, title, body, hist)
    };

    history::push(
        &mut store.data,
        now,
        today,
        "scan",
        "scan",
        &history_title,
        &summary,
        0,
    );
    save_or_err(store)?;
    Ok(json!({
        "summary": summary,
        "title": title,
        "note_title": title,
        "note_body": body,
        "note_tags": ["rede"],
    }))
}

// ---------------------------------------------------------------------------
// estudos
// ---------------------------------------------------------------------------

fn find_deck(store: &Store, id: u64) -> Result<usize, ApiErr> {
    store
        .data
        .study_decks
        .iter()
        .position(|d| d.id == id)
        .ok_or_else(|| ApiErr::not_found("baralho não encontrado"))
}

fn find_card(store: &Store, card_id: u64) -> Result<(usize, usize), ApiErr> {
    for (di, d) in store.data.study_decks.iter().enumerate() {
        if let Some(ci) = d.cards.iter().position(|c| c.id == card_id) {
            return Ok((di, ci));
        }
    }
    Err(ApiErr::not_found("cartão não encontrado"))
}

fn study_list(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    let mut decks: Vec<&StudyDeck> = store.data.study_decks.iter().collect();
    decks.sort_by(|a, b| b.updated_at.cmp(&a.updated_at).then(a.id.cmp(&b.id)));
    let arr: Vec<Value> = decks.iter().map(|d| study::deck_json(d, today)).collect();
    Ok(json!({
        "decks": arr,
        "summary": study::summary(&store.data, today),
        "today": today,
    }))
}

fn study_deck(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let today = need_day(args, "today")?;
    let di = find_deck(store, id)?;
    let d = &store.data.study_decks[di];
    let mut cards: Vec<&StudyCard> = d.cards.iter().collect();
    cards.sort_by_key(|c| {
        (
            c.suspended,
            if c.due_day <= today { 0 } else { 1 },
            c.due_day,
            c.id,
        )
    });
    let list: Vec<Value> = cards.iter().map(|c| study::card_json(c, today)).collect();
    Ok(json!({
        "deck": study::deck_json(d, today),
        "cards": list,
        "today": today,
    }))
}

fn study_deck_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let raw_name = opt_str(args, "name").unwrap_or_default();
    let name = truncate_chars(&collapse_ws(&raw_name), 60);
    match opt_u64(args, "id") {
        Some(id) => {
            let di = find_deck(store, id)?;
            if name.is_empty() {
                return Err(ApiErr::invalid("dê um nome ao baralho"));
            }
            {
                let d = &mut store.data.study_decks[di];
                d.name = name;
                d.updated_at = now;
            }
            save_or_err(store)?;
            let d = &store.data.study_decks[di];
            Ok(json!({"created": false, "id": id, "deck": study::deck_json(d, today)}))
        }
        None => {
            if store.data.study_decks.len() >= MAX_DECKS {
                return Err(ApiErr::invalid(format!(
                    "limite de {MAX_DECKS} baralhos atingido"
                )));
            }
            if name.is_empty() {
                return Err(ApiErr::invalid("dê um nome ao baralho"));
            }
            let id = store.alloc_deck_id();
            let deck = StudyDeck {
                id,
                name,
                created_at: now,
                updated_at: now,
                cards: Vec::new(),
            };
            let j = study::deck_json(&deck, today);
            store.data.study_decks.push(deck);
            save_or_err(store)?;
            Ok(json!({"created": true, "id": id, "deck": j}))
        }
    }
}

fn study_deck_delete(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let di = find_deck(store, id)?;
    let removed = store.data.study_decks.remove(di);
    save_or_err(store)?;
    Ok(json!({"deck": to_json(&removed)}))
}

fn study_deck_restore(store: &mut Store, args: &Value) -> ApiResult {
    let raw = args
        .get("deck")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("baralho ausente para restaurar"))?;
    let mut deck: StudyDeck =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("baralho inválido: {e}")))?;
    if store.data.study_decks.len() >= MAX_DECKS {
        return Err(ApiErr::invalid(format!(
            "limite de {MAX_DECKS} baralhos atingido"
        )));
    }
    deck.id = 0; // normalize_data atribui um id novo e livre
    store.data.study_decks.push(deck);
    normalize_data(&mut store.data);
    let today = opt_day(args, "today").unwrap_or(0);
    let d = store.data.study_decks.last().unwrap();
    save_or_err(store)?;
    Ok(json!({"id": d.id, "deck": study::deck_json(d, today)}))
}

fn study_card_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let deck_id = opt_u64(args, "deck_id").ok_or_else(|| ApiErr::invalid("deck_id ausente"))?;
    let di = find_deck(store, deck_id)?;
    let front = opt_str(args, "front").unwrap_or_default();
    let back = opt_str(args, "back").unwrap_or_default();
    let front = truncate_chars(front.trim(), 1000);
    let back = truncate_chars(back.trim(), 4000);
    if front.is_empty() {
        return Err(ApiErr::invalid("escreva a frente do cartão"));
    }
    if back.is_empty() {
        return Err(ApiErr::invalid("escreva a resposta do cartão"));
    }
    match opt_u64(args, "id") {
        Some(id) => {
            let ci = store.data.study_decks[di]
                .cards
                .iter()
                .position(|c| c.id == id)
                .ok_or_else(|| ApiErr::not_found("cartão não encontrado"))?;
            {
                let c = &mut store.data.study_decks[di].cards[ci];
                c.front = front;
                c.back = back;
                c.updated_at = now;
            }
            store.data.study_decks[di].updated_at = now;
            save_or_err(store)?;
            let deck = &store.data.study_decks[di];
            Ok(json!({"created": false, "id": id, "card": study::card_json(&deck.cards[ci], today), "deck": study::deck_json(deck, today)}))
        }
        None => {
            if store.data.study_decks[di].cards.len() >= MAX_CARDS_PER_DECK {
                return Err(ApiErr::invalid(format!(
                    "limite de {MAX_CARDS_PER_DECK} cartões por baralho"
                )));
            }
            let id = store.alloc_card_id();
            let card = StudyCard {
                id,
                front,
                back,
                created_at: now,
                updated_at: now,
                due_day: today,
                interval: 0,
                ease_milli: study::EASE_DEFAULT,
                reps: 0,
                lapses: 0,
                last_review: 0,
                last_grade: 0,
                suspended: false,
            };
            let j = study::card_json(&card, today);
            let deck = &mut store.data.study_decks[di];
            deck.cards.push(card);
            deck.updated_at = now;
            save_or_err(store)?;
            let deck = &store.data.study_decks[di];
            Ok(json!({"created": true, "id": id, "card": j, "deck": study::deck_json(deck, today)}))
        }
    }
}

fn study_card_delete(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let (di, ci) = find_card(store, id)?;
    let card = store.data.study_decks[di].cards.remove(ci);
    let now = args.get("now").and_then(Value::as_i64).unwrap_or(0);
    if now > 0 {
        store.data.study_decks[di].updated_at = now;
    }
    let today = opt_day(args, "today").unwrap_or(0);
    let deck_id = store.data.study_decks[di].id;
    let snap = to_json(&card);
    save_or_err(store)?;
    let deck = &store.data.study_decks[di];
    Ok(json!({
        "card": snap,
        "deck_id": deck_id,
        "deck": study::deck_json(deck, today),
    }))
}

fn study_card_restore(store: &mut Store, args: &Value) -> ApiResult {
    let deck_id = opt_u64(args, "deck_id").ok_or_else(|| ApiErr::invalid("deck_id ausente"))?;
    let raw = args
        .get("card")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("cartão ausente para restaurar"))?;
    let mut card: StudyCard =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("cartão inválido: {e}")))?;
    let di = find_deck(store, deck_id)?;
    if store.data.study_decks[di].cards.len() >= MAX_CARDS_PER_DECK {
        return Err(ApiErr::invalid(format!(
            "limite de {MAX_CARDS_PER_DECK} cartões por baralho"
        )));
    }
    card.id = 0; // normalize_data atribui um id novo e livre
    store.data.study_decks[di].cards.push(card);
    normalize_data(&mut store.data);
    let today = opt_day(args, "today").unwrap_or(0);
    let d = &store.data.study_decks[di];
    let c = d.cards.last().cloned().unwrap_or_else(|| StudyCard {
        id: 0,
        front: String::new(),
        back: String::new(),
        created_at: 0,
        updated_at: 0,
        due_day: 0,
        interval: 0,
        ease_milli: study::EASE_DEFAULT,
        reps: 0,
        lapses: 0,
        last_review: 0,
        last_grade: 0,
        suspended: false,
    });
    save_or_err(store)?;
    Ok(json!({"card": study::card_json(&c, today), "deck": study::deck_json(&store.data.study_decks[di], today)}))
}

fn study_session_start(store: &mut Store, args: &Value) -> ApiResult {
    let deck_id = opt_u64(args, "deck_id").ok_or_else(|| ApiErr::invalid("deck_id ausente"))?;
    let today = need_day(args, "today")?;
    let limit = args
        .get("limit")
        .and_then(Value::as_u64)
        .unwrap_or(30)
        .clamp(1, 100) as usize;
    let di = find_deck(store, deck_id)?;
    let d = &store.data.study_decks[di];
    let mut due: Vec<&StudyCard> = d.cards.iter().filter(|c| study::is_due(c, today)).collect();
    let backlog = due.len();
    // revisões primeiro (mais atrasadas antes), cartões novos por último
    due.sort_by_key(|c| (c.last_review == 0, c.due_day, c.id));
    let queue: Vec<&StudyCard> = due.into_iter().take(limit).collect();
    let cards: Vec<Value> = queue.iter().map(|c| study::card_json(c, today)).collect();
    Ok(json!({
        "deck_id": d.id,
        "deck_name": d.name,
        "cards": cards,
        "total": cards.len(),
        "backlog": backlog,
        "limit": limit,
        "today": today,
    }))
}

fn study_grade(store: &mut Store, args: &Value) -> ApiResult {
    let deck_id = opt_u64(args, "deck_id").ok_or_else(|| ApiErr::invalid("deck_id ausente"))?;
    let card_id = opt_u64(args, "card_id").ok_or_else(|| ApiErr::invalid("card_id ausente"))?;
    let grade = args
        .get("grade")
        .and_then(Value::as_u64)
        .ok_or_else(|| ApiErr::invalid("nota ausente (0 a 3)"))?;
    if grade > 3 {
        return Err(ApiErr::invalid("nota inválida (use 0 a 3)"));
    }
    let grade = grade as u8;
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let di = find_deck(store, deck_id)?;
    let ci = store.data.study_decks[di]
        .cards
        .iter()
        .position(|c| c.id == card_id)
        .ok_or_else(|| ApiErr::not_found("cartão não encontrado"))?;
    let was_new = store.data.study_decks[di].cards[ci].last_review == 0;
    {
        let c = &mut store.data.study_decks[di].cards[ci];
        study::apply_grade(c, grade, today, now);
        c.updated_at = now;
    }
    store.data.study_decks[di].updated_at = now;

    let key = today.to_string();
    let mut sd = store.data.study_log.get(&key).copied().unwrap_or_default();
    sd.reviews = sd.reviews.saturating_add(1);
    match grade {
        0 => sd.again = sd.again.saturating_add(1),
        1 => sd.hard = sd.hard.saturating_add(1),
        2 => sd.good = sd.good.saturating_add(1),
        _ => sd.easy = sd.easy.saturating_add(1),
    }
    if was_new {
        sd.new_cards = sd.new_cards.saturating_add(1);
    }
    let sd = sd.clamped();
    store.data.study_log.insert(key, sd);
    save_or_err(store)?;

    let d = &store.data.study_decks[di];
    let c = &d.cards[ci];
    Ok(json!({
        "card": study::card_json(c, today),
        "was_new": was_new,
        "grade": grade,
        "label": study::grade_label(grade),
        "log": study::day_json(today, Some(&sd)),
        "deck": study::deck_json(d, today),
        "summary": study::summary(&store.data, today),
    }))
}

fn study_session_end(store: &mut Store, args: &Value) -> ApiResult {
    let deck_id = opt_u64(args, "deck_id").unwrap_or(0);
    let now = need_i64(args, "now")?;
    let today = need_day(args, "today")?;
    let reviewed = u32_arg(args, "reviewed");
    if reviewed == 0 {
        return Ok(json!({"logged": false}));
    }
    let again = u32_arg(args, "again");
    let hard = u32_arg(args, "hard");
    let good = u32_arg(args, "good");
    let easy = u32_arg(args, "easy");
    let correct = hard
        .saturating_add(good)
        .saturating_add(easy)
        .min(reviewed);
    let pct = (correct as u64 * 100 / reviewed as u64) as u32;
    let deck_name = store
        .data
        .study_decks
        .iter()
        .find(|d| d.id == deck_id)
        .map(|d| d.name.clone())
        .unwrap_or_else(|| "Estudo".into());
    let cards_word = if reviewed == 1 {
        "1 cartão".to_string()
    } else {
        format!("{reviewed} cartões")
    };
    let hits_word = if correct == 1 {
        "1 acerto".to_string()
    } else {
        format!("{correct} acertos")
    };
    let detail = format!("{cards_word} · {hits_word} · {pct}%");
    let title = format!("Estudo · {deck_name}");
    let _ = again;
    history::push(
        &mut store.data,
        now,
        today,
        "study",
        "session",
        &title,
        &detail,
        deck_id,
    );
    save_or_err(store)?;
    Ok(json!({"logged": true, "title": title, "detail": detail}))
}

// ---------------------------------------------------------------------------
// histórico
// ---------------------------------------------------------------------------

fn history_list(store: &mut Store, args: &Value) -> ApiResult {
    let today = need_day(args, "today")?;
    let filter = opt_str(args, "filter").unwrap_or_else(|| "all".into());
    let limit = args
        .get("limit")
        .and_then(Value::as_u64)
        .unwrap_or(200)
        .clamp(1, 500) as usize;
    let mut all = 0u32;
    let mut notes = 0u32;
    let mut tasks = 0u32;
    let mut study_c = 0u32;
    let mut tools = 0u32;
    for h in &store.data.history {
        all += 1;
        match history::filter_bucket(&h.kind) {
            "notes" => notes += 1,
            "tasks" => tasks += 1,
            "study" => study_c += 1,
            _ => tools += 1,
        }
    }
    let mut events: Vec<Value> = Vec::new();
    let mut filtered = 0u32;
    for h in store.data.history.iter().rev() {
        if !history::matches_filter(&h.kind, &filter) {
            continue;
        }
        filtered += 1;
        if events.len() < limit {
            events.push(history::event_json(h, today));
        }
    }
    Ok(json!({
        "events": events,
        "filtered": filtered,
        "filter": filter,
        "today": today,
        "counts": {
            "all": all,
            "notes": notes,
            "tasks": tasks,
            "study": study_c,
            "tools": tools,
        },
    }))
}

fn history_clear(store: &mut Store, _args: &Value) -> ApiResult {
    let cleared = store.data.history.len();
    store.data.history.clear();
    save_or_err(store)?;
    Ok(json!({"cleared": cleared}))
}

// ---------------------------------------------------------------------------
// quadros (canvas)
// ---------------------------------------------------------------------------

fn find_board(store: &Store, id: u64) -> Result<usize, ApiErr> {
    store
        .data
        .canvases
        .iter()
        .position(|b| b.id == id)
        .ok_or_else(|| ApiErr::not_found("quadro não encontrado"))
}

fn board_preview(b: &CanvasBoard) -> String {
    for n in &b.nodes {
        for line in n.text.lines() {
            let l = collapse_ws(line);
            if !l.is_empty() {
                return truncate_chars(&l, 90);
            }
        }
    }
    String::new()
}

fn board_card(b: &CanvasBoard) -> Value {
    json!({
        "id": b.id,
        "name": b.name,
        "created_at": b.created_at,
        "updated_at": b.updated_at,
        "nodes": b.nodes.len(),
        "edges": b.edges.len(),
        "preview": board_preview(b),
        "colors": b.nodes.iter().filter(|n| !n.color.is_empty()).count(),
    })
}

fn canvas_list(store: &mut Store) -> ApiResult {
    let mut boards: Vec<&CanvasBoard> = store.data.canvases.iter().collect();
    boards.sort_by(|a, b| b.updated_at.cmp(&a.updated_at).then(a.id.cmp(&b.id)));
    let arr: Vec<Value> = boards.iter().map(|b| board_card(b)).collect();
    Ok(json!({"boards": arr, "limit": MAX_BOARDS}))
}

fn canvas_get(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let bi = find_board(store, id)?;
    let b = &store.data.canvases[bi];
    Ok(json!({"board": to_json(b), "card": board_card(b)}))
}

fn canvas_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let raw_name = opt_str(args, "name").unwrap_or_default();
    let name = truncate_chars(&collapse_ws(&raw_name), 60);
    match opt_u64(args, "id") {
        Some(id) => {
            let bi = find_board(store, id)?;
            if name.is_empty() {
                return Err(ApiErr::invalid("dê um nome ao quadro"));
            }
            {
                let b = &mut store.data.canvases[bi];
                b.name = name;
                b.updated_at = now;
            }
            save_or_err(store)?;
            let b = &store.data.canvases[bi];
            Ok(json!({"created": false, "id": id, "card": board_card(b)}))
        }
        None => {
            if store.data.canvases.len() >= MAX_BOARDS {
                return Err(ApiErr::invalid(format!("limite de {MAX_BOARDS} quadros atingido")));
            }
            let id = store.alloc_board_id();
            let name = if name.is_empty() {
                format!("Quadro {}", id)
            } else {
                name
            };
            let board = CanvasBoard {
                id,
                name,
                created_at: now,
                updated_at: now,
                nodes: Vec::new(),
                edges: Vec::new(),
            };
            let card = board_card(&board);
            store.data.canvases.push(board);
            if let Some(day) = opt_day(args, "today") {
                history::push(
                    &mut store.data,
                    now,
                    day,
                    "canvas",
                    "created",
                    &format!("Quadro · {}", card["name"].as_str().unwrap_or("")),
                    "Quadro criado",
                    id,
                );
            }
            save_or_err(store)?;
            Ok(json!({"created": true, "id": id, "card": card}))
        }
    }
}

fn canvas_delete(store: &mut Store, args: &Value) -> ApiResult {
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let bi = find_board(store, id)?;
    let removed = store.data.canvases.remove(bi);
    if let Some(now) = args.get("now").and_then(Value::as_i64) {
        if let Some(day) = opt_day(args, "today") {
            history::push(
                &mut store.data,
                now,
                day,
                "canvas",
                "deleted",
                &format!("Quadro · {}", removed.name),
                "Quadro excluído",
                removed.id,
            );
        }
    }
    save_or_err(store)?;
    Ok(json!({"board": to_json(&removed)}))
}

fn canvas_restore(store: &mut Store, args: &Value) -> ApiResult {
    let raw = args
        .get("board")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("quadro ausente para restaurar"))?;
    let mut board: CanvasBoard =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("quadro inválido: {e}")))?;
    if store.data.canvases.len() >= MAX_BOARDS {
        return Err(ApiErr::invalid(format!("limite de {MAX_BOARDS} quadros atingido")));
    }
    board.id = 0;
    store.data.canvases.push(board);
    normalize_data(&mut store.data);
    let b = store.data.canvases.last().unwrap();
    let out = json!({"id": b.id, "card": board_card(b), "board": to_json(b)});
    save_or_err(store)?;
    Ok(out)
}

fn canvas_node_save(store: &mut Store, args: &Value) -> ApiResult {
    let now = need_i64(args, "now")?;
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let bi = find_board(store, board_id)?;
    let text_opt = opt_str(args, "text");
    let color_opt = opt_str(args, "color");
    let ox = opt_f32(args, "x");
    let oy = opt_f32(args, "y");
    let ow = opt_f32(args, "w");
    let oh = opt_f32(args, "h");
    let fit = |v: f32, min: f32, max: f32| -> f32 {
        if v.is_finite() {
            v.clamp(min, max)
        } else {
            min
        }
    };
    match opt_u64(args, "id") {
        Some(id) => {
            let board = &mut store.data.canvases[bi];
            let node = board
                .nodes
                .iter_mut()
                .find(|n| n.id == id)
                .ok_or_else(|| ApiErr::not_found("bloco não encontrado"))?;
            if let Some(x) = ox {
                node.x = fit(x, -100_000.0, 100_000.0);
            }
            if let Some(y) = oy {
                node.y = fit(y, -100_000.0, 100_000.0);
            }
            if let Some(w) = ow {
                node.w = fit(w, 80.0, 1600.0);
            }
            if let Some(h) = oh {
                node.h = fit(h, 60.0, 1600.0);
            }
            if let Some(t) = &text_opt {
                node.text = truncate_chars(t, 8000);
            }
            if let Some(c) = &color_opt {
                node.color = normalize_color(c);
            }
            let out = to_json(&*node);
            board.updated_at = now;
            save_or_err(store)?;
            Ok(json!({"created": false, "id": id, "node": out, "updated_at": now}))
        }
        None => {
            let board = &mut store.data.canvases[bi];
            if board.nodes.len() >= MAX_NODES_PER_BOARD {
                return Err(ApiErr::invalid(format!(
                    "limite de {MAX_NODES_PER_BOARD} blocos por quadro"
                )));
            }
            let id = store.alloc_node_id();
            let node = CanvasNode {
                id,
                x: fit(ox.unwrap_or(0.0), -100_000.0, 100_000.0),
                y: fit(oy.unwrap_or(0.0), -100_000.0, 100_000.0),
                w: fit(ow.unwrap_or(200.0), 80.0, 1600.0),
                h: fit(oh.unwrap_or(110.0), 60.0, 1600.0),
                text: truncate_chars(&text_opt.unwrap_or_default(), 8000),
                color: normalize_color(&color_opt.unwrap_or_default()),
            };
            let out = to_json(&node);
            let board = &mut store.data.canvases[bi];
            board.nodes.push(node);
            board.updated_at = now;
            save_or_err(store)?;
            Ok(json!({"created": true, "id": id, "node": out, "updated_at": now}))
        }
    }
}

fn canvas_node_delete(store: &mut Store, args: &Value) -> ApiResult {
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let bi = find_board(store, board_id)?;
    let board = &mut store.data.canvases[bi];
    let ni = board
        .nodes
        .iter()
        .position(|n| n.id == id)
        .ok_or_else(|| ApiErr::not_found("bloco não encontrado"))?;
    let node = board.nodes.remove(ni);
    let mut removed_edges: Vec<CanvasEdge> = Vec::new();
    board.edges.retain(|e| {
        if e.from == id || e.to == id {
            removed_edges.push(e.clone());
            false
        } else {
            true
        }
    });
    let now = args.get("now").and_then(Value::as_i64).unwrap_or(0);
    if now > 0 {
        board.updated_at = now;
    }
    let out = json!({"node": to_json(&node), "edges": to_json(&removed_edges), "updated_at": board.updated_at});
    save_or_err(store)?;
    Ok(out)
}

fn canvas_node_restore(store: &mut Store, args: &Value) -> ApiResult {
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let bi = find_board(store, board_id)?;
    let raw_node = args
        .get("node")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("bloco ausente para restaurar"))?;
    let mut node: CanvasNode =
        serde_json::from_value(raw_node).map_err(|e| ApiErr::invalid(format!("bloco inválido: {e}")))?;
    if store.data.canvases[bi].nodes.len() >= MAX_NODES_PER_BOARD {
        return Err(ApiErr::invalid(format!(
            "limite de {MAX_NODES_PER_BOARD} blocos por quadro"
        )));
    }
    let orig_id = node.id;
    let needs_new_id = node.id == 0
        || store.data.canvases[bi]
            .nodes
            .iter()
            .any(|n| n.id == node.id);
    if needs_new_id {
        node.id = store.alloc_node_id();
    } else {
        store.data.next_node_id = store.data.next_node_id.max(node.id.saturating_add(1));
    }
    if !node.x.is_finite() {
        node.x = 0.0;
    }
    if !node.y.is_finite() {
        node.y = 0.0;
    }
    node.x = node.x.clamp(-100_000.0, 100_000.0);
    node.y = node.y.clamp(-100_000.0, 100_000.0);
    if !node.w.is_finite() {
        node.w = 200.0;
    }
    if !node.h.is_finite() {
        node.h = 110.0;
    }
    node.w = node.w.clamp(80.0, 1600.0);
    node.h = node.h.clamp(60.0, 1600.0);
    node.text = truncate_chars(&node.text, 8000);
    node.color = normalize_color(&node.color);
    let new_id = node.id;
    store.data.canvases[bi].nodes.push(node.clone());

    // religa as ligações que foram removidas junto com o bloco
    let mut restored_edges = 0usize;
    if let Some(Value::Array(items)) = args.get("edges") {
        for item in items.iter().take(64) {
            let mut e: CanvasEdge = match serde_json::from_value(item.clone()) {
                Ok(e) => e,
                Err(_) => continue,
            };
            if e.from == orig_id {
                e.from = new_id;
            }
            if e.to == orig_id {
                e.to = new_id;
            }
            let valid = {
                let b = &store.data.canvases[bi];
                e.from != e.to
                    && b.nodes.iter().any(|n| n.id == e.from)
                    && b.nodes.iter().any(|n| n.id == e.to)
                    && b.edges.len() < MAX_EDGES_PER_BOARD
            };
            if !valid {
                continue;
            }
            let id_taken = e.id != 0
                && store
                    .data
                    .canvases
                    .iter()
                    .any(|b| b.edges.iter().any(|x| x.id == e.id));
            if e.id == 0 || id_taken {
                e.id = store.alloc_edge_id();
            } else {
                store.data.next_edge_id = store.data.next_edge_id.max(e.id.saturating_add(1));
            }
            e.label = truncate_chars(e.label.trim(), 80);
            e.color = normalize_color(&e.color);
            store.data.canvases[bi].edges.push(e);
            restored_edges += 1;
        }
        if let Some(now) = args.get("now").and_then(Value::as_i64) {
            if now > 0 {
                store.data.canvases[bi].updated_at = now;
            }
        }
    }
    let out = json!({
        "node": to_json(&store.data.canvases[bi].nodes.iter().find(|n| n.id == new_id).unwrap()),
        "edges": restored_edges,
        "board": to_json(&store.data.canvases[bi]),
    });
    save_or_err(store)?;
    Ok(out)
}

fn canvas_edge_add(store: &mut Store, args: &Value) -> ApiResult {
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let from = opt_u64(args, "from").ok_or_else(|| ApiErr::invalid("bloco de origem ausente"))?;
    let to = opt_u64(args, "to").ok_or_else(|| ApiErr::invalid("bloco de destino ausente"))?;
    if from == to {
        return Err(ApiErr::invalid("um bloco não pode ser ligado a si mesmo"));
    }
    let bi = find_board(store, board_id)?;
    let label = truncate_chars(opt_str(args, "label").unwrap_or_default().trim(), 80);
    let color = normalize_color(&opt_str(args, "color").unwrap_or_default());
    let now = args.get("now").and_then(Value::as_i64).unwrap_or(0);
    {
        let board = &store.data.canvases[bi];
        if !board.nodes.iter().any(|n| n.id == from) || !board.nodes.iter().any(|n| n.id == to) {
            return Err(ApiErr::not_found("bloco de origem ou destino não encontrado"));
        }
        if let Some(existing) = board.edges.iter().find(|e| e.from == from && e.to == to) {
            return Ok(json!({"created": false, "edge": to_json(existing)}));
        }
        if board.edges.len() >= MAX_EDGES_PER_BOARD {
            return Err(ApiErr::invalid(format!(
                "limite de {MAX_EDGES_PER_BOARD} ligações por quadro"
            )));
        }
    }
    let id = store.alloc_edge_id();
    let edge = CanvasEdge {
        id,
        from,
        to,
        label,
        color,
    };
    let out = to_json(&edge);
    let board = &mut store.data.canvases[bi];
    board.edges.push(edge);
    if now > 0 {
        board.updated_at = now;
    }
    save_or_err(store)?;
    Ok(json!({"created": true, "edge": out}))
}

fn canvas_edge_delete(store: &mut Store, args: &Value) -> ApiResult {
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let id = opt_u64(args, "id").ok_or_else(|| ApiErr::invalid("id ausente"))?;
    let bi = find_board(store, board_id)?;
    let board = &mut store.data.canvases[bi];
    let ei = board
        .edges
        .iter()
        .position(|e| e.id == id)
        .ok_or_else(|| ApiErr::not_found("ligação não encontrada"))?;
    let edge = board.edges.remove(ei);
    if let Some(now) = args.get("now").and_then(Value::as_i64) {
        if now > 0 {
            board.updated_at = now;
        }
    }
    save_or_err(store)?;
    Ok(json!({"edge": to_json(&edge)}))
}

fn canvas_edge_restore(store: &mut Store, args: &Value) -> ApiResult {
    let board_id = opt_u64(args, "board_id").ok_or_else(|| ApiErr::invalid("board_id ausente"))?;
    let raw = args
        .get("edge")
        .cloned()
        .ok_or_else(|| ApiErr::invalid("ligação ausente para restaurar"))?;
    let mut edge: CanvasEdge =
        serde_json::from_value(raw).map_err(|e| ApiErr::invalid(format!("ligação inválida: {e}")))?;
    let bi = find_board(store, board_id)?;
    if edge.from == edge.to {
        return Err(ApiErr::invalid("um bloco não pode ser ligado a si mesmo"));
    }
    if !store.data.canvases[bi]
        .nodes
        .iter()
        .any(|n| n.id == edge.from)
        || !store.data.canvases[bi].nodes.iter().any(|n| n.id == edge.to)
    {
        return Err(ApiErr::not_found("bloco de origem ou destino não encontrado"));
    }
    if let Some(existing) = store.data.canvases[bi]
        .edges
        .iter()
        .find(|e| e.from == edge.from && e.to == edge.to)
    {
        return Ok(json!({"restored": false, "edge": to_json(existing)}));
    }
    if store.data.canvases[bi].edges.len() >= MAX_EDGES_PER_BOARD {
        return Err(ApiErr::invalid(format!(
            "limite de {MAX_EDGES_PER_BOARD} ligações por quadro"
        )));
    }
    if edge.id == 0
        || store
            .data
            .canvases
            .iter()
            .any(|b| b.edges.iter().any(|e| e.id == edge.id))
    {
        edge.id = store.alloc_edge_id();
    }
    edge.label = truncate_chars(edge.label.trim(), 80);
    edge.color = normalize_color(&edge.color);
    let out = to_json(&edge);
    let board = &mut store.data.canvases[bi];
    board.edges.push(edge);
    if let Some(now) = args.get("now").and_then(Value::as_i64) {
        if now > 0 {
            board.updated_at = now;
        }
    }
    save_or_err(store)?;
    Ok(json!({"restored": true, "edge": out}))
}

#[allow(dead_code)]
fn _unused(_: &Store) {
    let _ = opt_bool_opt;
}
