//! Integração das funcionalidades extras: DNS, portas, estudos, histórico e quadros.

use noel_core::api::handle;
use noel_core::date::days_from_civil;
use noel_core::dns::hex_encode;
use noel_core::history;
use noel_core::store::Store;
use serde_json::{json, Value};
use std::fs;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering};

static SEQ: AtomicU32 = AtomicU32::new(0);

fn tmp_dir(tag: &str) -> PathBuf {
    let n = SEQ.fetch_add(1, Ordering::SeqCst);
    let p = std::env::temp_dir().join(format!(
        "noel_extras_test_{}_{}_{}",
        tag,
        std::process::id(),
        n
    ));
    let _ = fs::remove_dir_all(&p);
    fs::create_dir_all(&p).unwrap();
    p
}

fn new_store(tag: &str) -> (Store, PathBuf) {
    let dir = tmp_dir(tag);
    let store = Store::open(&dir).unwrap();
    (store, dir)
}

fn ok(store: &mut Store, method: &str, args: Value) -> Value {
    let r = handle(store, method, &args);
    assert_eq!(
        r.get("ok").and_then(Value::as_bool),
        Some(true),
        "{method} falhou: {r}"
    );
    r
}

fn err(store: &mut Store, method: &str, args: Value) -> Value {
    let r = handle(store, method, &args);
    assert_eq!(
        r.get("ok").and_then(Value::as_bool),
        Some(false),
        "{method} deveria falhar: {r}"
    );
    r
}

fn push_name(p: &mut Vec<u8>, name: &str) {
    for label in name.split('.') {
        p.push(label.len() as u8);
        p.extend_from_slice(label.as_bytes());
    }
    p.push(0);
}

/// Resposta DNS mínima para "example.com" tipo A (ou o tipo informado).
fn dns_answer_hex(id: u16, qtype: u16, ip: [u8; 4]) -> String {
    let mut p = Vec::new();
    p.extend_from_slice(&id.to_be_bytes());
    p.extend_from_slice(&0x8180u16.to_be_bytes());
    p.extend_from_slice(&1u16.to_be_bytes());
    p.extend_from_slice(&1u16.to_be_bytes());
    p.extend_from_slice(&0u16.to_be_bytes());
    p.extend_from_slice(&0u16.to_be_bytes());
    push_name(&mut p, "example.com");
    p.extend_from_slice(&qtype.to_be_bytes());
    p.extend_from_slice(&1u16.to_be_bytes());
    // resposta: nome por ponteiro para offset 12
    p.extend_from_slice(&[0xC0, 0x0C]);
    p.extend_from_slice(&1u16.to_be_bytes());
    p.extend_from_slice(&1u16.to_be_bytes());
    p.extend_from_slice(&300u32.to_be_bytes());
    p.extend_from_slice(&4u16.to_be_bytes());
    p.extend_from_slice(&ip);
    hex_encode(&p)
}

#[test]
fn dns_build_parse_save_note_and_history() {
    let (mut s, _dir) = new_store("dns");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    let b = ok(
        &mut s,
        "dns.build",
        json!({"host":"  https://Example.COM/path?x=1 ", "type":"a"}),
    );
    assert_eq!(b["host"], "example.com");
    assert_eq!(b["type"], "A");
    assert_eq!(b["qtype"], 1);
    assert_eq!(b["auto_ptr"], false);
    assert_eq!(b["qname"], "example.com");
    let id = b["id"].as_u64().unwrap();
    assert!(id >= 1 && id <= 65535);
    assert!(!b["query_hex"].as_str().unwrap().is_empty());

    // IP literal vira PTR reverso automaticamente
    let b2 = ok(&mut s, "dns.build", json!({"host":"8.8.8.8", "type":"A"}));
    assert_eq!(b2["auto_ptr"], true);
    assert_eq!(b2["type"], "PTR");
    assert_eq!(b2["qname"], "8.8.8.8.in-addr.arpa");

    err(&mut s, "dns.build", json!({"host":"", "type":"A"}));
    err(&mut s, "dns.build", json!({"host":"a..b.com", "type":"A"}));
    err(&mut s, "dns.build", json!({"host":"example.com", "type":"ZZZ"}));

    let hex = dns_answer_hex(id as u16, 1, [93, 184, 216, 34]);
    let p = ok(
        &mut s,
        "dns.parse",
        json!({
            "id": id, "host": "example.com", "type": "A", "server": "1.1.1.1",
            "response_hex": hex, "elapsed_ms": 23, "auto_ptr": false,
            "qname": "example.com", "when": "28 dez 2026, 14:32",
            "now": t0, "today": d0
        }),
    );
    assert_eq!(p["status"], "NOERROR");
    assert_eq!(p["rcode"], 0);
    assert_eq!(p["answered"], true);
    assert_eq!(p["truncated"], false);
    assert_eq!(p["answers"][0]["type"], "A");
    assert_eq!(p["answers"][0]["value"], "93.184.216.34");
    assert_eq!(p["answers"][0]["ttl"], 300);
    assert_eq!(p["note_title"], "DNS · example.com · A");
    let body = p["note_body"].as_str().unwrap();
    assert!(body.contains("servidor 1.1.1.1 · 23 ms · NOERROR"));
    assert!(body.contains("93.184.216.34"));
    assert_eq!(p["note_tags"], json!(["dns"]));

    // salvar como nota (o que o botão da UI faz)
    let saved = ok(
        &mut s,
        "notes.save",
        json!({
            "title": p["note_title"], "body": body, "tags": ["dns"],
            "now": t0, "today": d0
        }),
    );
    let note_id = saved["id"].as_u64().unwrap();
    let got = ok(&mut s, "notes.get", json!({"id": note_id}));
    assert_eq!(got["note"]["title"], "DNS · example.com · A");
    assert!(got["note"]["body"].as_str().unwrap().contains("93.184.216.34"));

    // pacote inválido / id trocado
    let bad = err(
        &mut s,
        "dns.parse",
        json!({
            "id": id, "host": "example.com", "type": "A", "server": "1.1.1.1",
            "response_hex": "zz"
        }),
    );
    assert_eq!(bad["code"], "dns_bad_packet");
    let wrong = dns_answer_hex((id as u16).wrapping_add(1).max(1), 1, [1, 2, 3, 4]);
    let bad2 = err(
        &mut s,
        "dns.parse",
        json!({
            "id": id, "host": "example.com", "type": "A", "server": "1.1.1.1",
            "response_hex": wrong
        }),
    );
    assert_eq!(bad2["code"], "dns_bad_packet");
    err(
        &mut s,
        "dns.parse",
        json!({"id": 70000, "host": "x.com", "type": "A", "server": "1.1.1.1", "response_hex": ""}),
    );

    // histórico: evento dns.lookup registrado + nota criada
    let h = ok(&mut s, "history.list", json!({"today": d0}));
    assert_eq!(h["counts"]["tools"], 1);
    assert_eq!(h["counts"]["notes"], 1);
    let dns_ev = h["events"]
        .as_array()
        .unwrap()
        .iter()
        .find(|e| e["kind"] == "dns")
        .unwrap();
    assert_eq!(dns_ev["action"], "lookup");
    assert_eq!(dns_ev["title"], "DNS · example.com · A");
    assert!(dns_ev["detail"].as_str().unwrap().contains("1 resposta"));
}

#[test]
fn scan_ports_presets_records_and_notes() {
    let (mut s, _dir) = new_store("scan");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    let web = ok(&mut s, "scan.ports", json!({"preset":"web"}));
    assert_eq!(web["preset"], "web");
    assert_eq!(web["count"], 12);
    let ports: Vec<u64> = web["ports"]
        .as_array()
        .unwrap()
        .iter()
        .map(|p| p["port"].as_u64().unwrap())
        .collect();
    assert!(ports.contains(&443) && ports.contains(&80));
    let p443 = web["ports"]
        .as_array()
        .unwrap()
        .iter()
        .find(|p| p["port"] == 443)
        .unwrap();
    assert_eq!(p443["service"], "https");
    assert_eq!(web["presets"].as_array().unwrap().len(), 5);

    let custom = ok(&mut s, "scan.ports", json!({"spec":"22, 80-82, 443, 81"}));
    assert_eq!(custom["spec"], "22,80,81,82,443");
    assert_eq!(custom["count"], 5);
    assert_eq!(custom["preset"], "");

    err(&mut s, "scan.ports", json!({"spec":"abc"}));
    err(&mut s, "scan.ports", json!({"spec":"1-2000"}));
    err(&mut s, "scan.ports", json!({"preset":"inexistente"}));

    // varredura de um host
    let r = ok(
        &mut s,
        "scan.record",
        json!({
            "mode": "host", "target": "192.168.0.1", "when": "28 dez 2026, 14:32",
            "now": t0, "today": d0, "elapsed_ms": 640, "total": 20,
            "open": [{"port": 443, "ms": 31}, {"port": 22, "ms": 12}]
        }),
    );
    assert_eq!(r["summary"], "2 portas abertas de 20 testadas · 0,6 s");
    assert_eq!(r["note_title"], "Varredura · 192.168.0.1");
    let body = r["note_body"].as_str().unwrap();
    assert!(body.contains("ABERTAS (2)"));
    assert!(body.contains("22    ssh"));
    assert!(body.contains("443   https"));
    assert_eq!(r["note_tags"], json!(["rede"]));

    // rede local
    let r2 = ok(
        &mut s,
        "scan.record",
        json!({
            "mode": "lan", "target": "192.168.0.0/24", "when": "",
            "now": t0 + 1000, "today": d0, "elapsed_ms": 2400, "total": 254,
            "hosts": [
                {"ip": "192.168.0.1", "open": [{"port": 80, "ms": 8}, {"port": 53, "ms": 5}]},
                {"ip": "192.168.0.20", "open": []}
            ]
        }),
    );
    assert_eq!(r2["summary"], "1 aparelho encontrado em 254 endereços · 2,4 s");
    assert_eq!(r2["note_title"], "Rede local · 192.168.0.0/24");
    let b2 = r2["note_body"].as_str().unwrap();
    assert!(b2.contains("APARELHOS (1)"));
    assert!(b2.contains("53 dns · 80 http"));
    assert!(!b2.contains("192.168.0.20"));

    err(
        &mut s,
        "scan.record",
        json!({"mode":"host", "target":"", "now": t0, "today": d0}),
    );
    err(
        &mut s,
        "scan.record",
        json!({"mode":"lan", "target":"", "now": t0, "today": d0}),
    );

    let h = ok(&mut s, "history.list", json!({"today": d0, "filter": "tools"}));
    assert_eq!(h["counts"]["tools"], 2);
    let scans: Vec<&Value> = h["events"]
        .as_array()
        .unwrap()
        .iter()
        .filter(|e| e["kind"] == "scan")
        .collect();
    assert_eq!(scans.len(), 2);
    assert_eq!(scans[0]["title"], "Rede local · 192.168.0.0/24");
    assert_eq!(scans[1]["title"], "Varredura · 192.168.0.1");
}

#[test]
fn study_decks_cards_session_and_grades() {
    let (mut s, dir) = new_store("study");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    let empty = ok(&mut s, "study.list", json!({"today": d0}));
    assert_eq!(empty["decks"].as_array().unwrap().len(), 0);
    assert_eq!(empty["summary"]["streak"], 0);

    err(&mut s, "study.deck.save", json!({"now": t0, "today": d0, "name": "  "}));
    let dk = ok(&mut s, "study.deck.save", json!({"now": t0, "today": d0, "name": " Biologia "}));
    assert_eq!(dk["created"], true);
    assert_eq!(dk["deck"]["name"], "Biologia");
    let deck_id = dk["id"].as_u64().unwrap();

    err(
        &mut s,
        "study.card.save",
        json!({"now": t0, "today": d0, "deck_id": deck_id, "front": "Pergunta", "back": ""}),
    );
    let c1 = ok(
        &mut s,
        "study.card.save",
        json!({"now": t0, "today": d0, "deck_id": deck_id, "front": "Mitose?", "back": "Divisão celular"}),
    );
    let c2 = ok(
        &mut s,
        "study.card.save",
        json!({"now": t0, "today": d0, "deck_id": deck_id, "front": "Fotossíntese?", "back": "Cloroplasto"}),
    );
    let id1 = c1["id"].as_u64().unwrap();
    let id2 = c2["id"].as_u64().unwrap();
    assert_eq!(c1["card"]["status"], "new");
    assert_eq!(c1["card"]["next"]["good"], 1);
    assert_eq!(c1["card"]["next"]["easy"], 3);
    assert_eq!(c1["card"]["next_label"]["again"], "hoje");
    assert_eq!(c1["deck"]["due"], 1);
    assert_eq!(c2["deck"]["due"], 2);

    let detail = ok(&mut s, "study.deck", json!({"id": deck_id, "today": d0}));
    assert_eq!(detail["cards"].as_array().unwrap().len(), 2);
    assert_eq!(detail["deck"]["counts"]["new"], 2);

    // editar cartão
    let ed = ok(
        &mut s,
        "study.card.save",
        json!({"now": t0 + 1, "today": d0, "deck_id": deck_id, "id": id1,
               "front": "Mitose?", "back": "Divisão celular equitativa"}),
    );
    assert_eq!(ed["created"], false);
    assert_eq!(ed["card"]["back"], "Divisão celular equitativa");

    let sess = ok(&mut s, "study.session.start", json!({"deck_id": deck_id, "today": d0}));
    assert_eq!(sess["total"], 2);
    assert_eq!(sess["deck_name"], "Biologia");
    assert_eq!(sess["cards"][0]["is_new"], true);

    // Bom no cartão 1 → 1 dia
    let g1 = ok(
        &mut s,
        "study.grade",
        json!({"deck_id": deck_id, "card_id": id1, "grade": 2, "now": t0, "today": d0}),
    );
    assert_eq!(g1["card"]["interval"], 1);
    assert_eq!(g1["card"]["due_day"], d0 + 1);
    assert_eq!(g1["was_new"], true);
    assert_eq!(g1["label"], "Bom");
    assert_eq!(g1["log"]["reviews"], 1);
    assert_eq!(g1["log"]["correct"], 1);
    assert_eq!(g1["log"]["new_cards"], 1);
    assert_eq!(g1["deck"]["due"], 1);

    // Errei no cartão 2 → volta hoje
    let g2 = ok(
        &mut s,
        "study.grade",
        json!({"deck_id": deck_id, "card_id": id2, "grade": 0, "now": t0 + 10, "today": d0}),
    );
    assert_eq!(g2["card"]["interval"], 0);
    assert_eq!(g2["card"]["lapses"], 1);
    assert_eq!(g2["card"]["status"], "learning");
    assert_eq!(g2["card"]["ease"], 2300);
    assert_eq!(g2["log"]["reviews"], 2);
    assert_eq!(g2["log"]["again"], 1);

    // repete o que errou com Bom → 1 dia (novo_cartão não conta de novo)
    let g3 = ok(
        &mut s,
        "study.grade",
        json!({"deck_id": deck_id, "card_id": id2, "grade": 2, "now": t0 + 20, "today": d0}),
    );
    assert_eq!(g3["was_new"], false);
    assert_eq!(g3["card"]["interval"], 1);
    assert_eq!(g3["log"]["reviews"], 3);
    assert_eq!(g3["log"]["good"], 2);
    // os dois cartões eram novos (g1 e g2 contaram); g3 não conta de novo
    assert_eq!(g3["log"]["new_cards"], 2);
    assert_eq!(g3["summary"]["reviews_today"], 3);
    assert_eq!(g3["summary"]["streak"], 1);
    assert_eq!(g3["summary"]["days_studied"], 1);

    // nada vencido no mesmo dia
    let sess2 = ok(&mut s, "study.session.start", json!({"deck_id": deck_id, "today": d0}));
    assert_eq!(sess2["total"], 0);
    // no dia seguinte os dois voltam
    let sess3 = ok(&mut s, "study.session.start", json!({"deck_id": deck_id, "today": d0 + 1}));
    assert_eq!(sess3["total"], 2);

    // fim de sessão registra histórico
    let end = ok(
        &mut s,
        "study.session.end",
        json!({"deck_id": deck_id, "now": t0 + 30, "today": d0,
               "reviewed": 3, "again": 1, "hard": 0, "good": 2, "easy": 0}),
    );
    assert_eq!(end["logged"], true);
    assert_eq!(end["detail"], "3 cartões · 2 acertos · 66%");
    let end0 = ok(
        &mut s,
        "study.session.end",
        json!({"deck_id": deck_id, "now": t0 + 40, "today": d0, "reviewed": 0}),
    );
    assert_eq!(end0["logged"], false);

    // limites e erros
    let bad_grade = err(
        &mut s,
        "study.grade",
        json!({"deck_id": deck_id, "card_id": id1, "grade": 4, "now": t0, "today": d0}),
    );
    assert_eq!(bad_grade["code"], "invalid");
    err(
        &mut s,
        "study.grade",
        json!({"deck_id": 9999, "card_id": id1, "grade": 2, "now": t0, "today": d0}),
    );
    err(
        &mut s,
        "study.card.save",
        json!({"now": t0, "today": d0, "deck_id": deck_id, "id": 9999, "front": "a", "back": "b"}),
    );

    // excluir e restaurar cartão
    let del_c = ok(&mut s, "study.card.delete", json!({"id": id1, "today": d0, "now": t0 + 50}));
    let snap_c = del_c["card"].clone();
    assert_eq!(del_c["deck"]["cards"], 1);
    let res_c = ok(
        &mut s,
        "study.card.restore",
        json!({"deck_id": deck_id, "card": snap_c, "today": d0}),
    );
    assert_eq!(res_c["deck"]["cards"], 2);
    assert!(res_c["card"]["id"].as_u64().unwrap() > 0);

    // renomear, excluir e restaurar baralho mantendo cartões
    let ren = ok(
        &mut s,
        "study.deck.save",
        json!({"now": t0 + 60, "today": d0, "id": deck_id, "name": "Bio 2"}),
    );
    assert_eq!(ren["created"], false);
    assert_eq!(ren["deck"]["name"], "Bio 2");
    let del_d = ok(&mut s, "study.deck.delete", json!({"id": deck_id}));
    let snap_d = del_d["deck"].clone();
    assert_eq!(snap_d["cards"].as_array().unwrap().len(), 2);
    let res_d = ok(
        &mut s,
        "study.deck.restore",
        json!({"deck": snap_d, "today": d0}),
    );
    assert_eq!(res_d["deck"]["cards"], 2);
    let new_deck_id = res_d["id"].as_u64().unwrap();
    assert!(new_deck_id > 0);
    assert_eq!(res_d["deck"]["name"], "Bio 2");

    // histórico de estudo
    let h = ok(&mut s, "history.list", json!({"today": d0, "filter": "study"}));
    let arr = h["events"].as_array().unwrap();
    assert_eq!(arr.len(), 1);
    assert_eq!(arr[0]["kind"], "study");
    assert_eq!(arr[0]["action"], "session");
    assert_eq!(arr[0]["title"], "Estudo · Biologia");
    assert_eq!(arr[0]["detail"], "3 cartões · 2 acertos · 66%");

    // persistência em disco
    drop(s);
    let s2 = Store::open(&dir).unwrap();
    assert_eq!(s2.data.study_decks.len(), 1);
    assert_eq!(s2.data.study_decks[0].cards.len(), 2);
}

#[test]
fn history_events_coalesce_filters_and_clear() {
    let (mut s, _dir) = new_store("history");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    let n = ok(
        &mut s,
        "notes.save",
        json!({"title":"Diário","body":"linha 1","now":t0,"today":d0}),
    );
    let nid = n["id"].as_u64().unwrap();

    // edição 1 → novo evento "edited"
    ok(
        &mut s,
        "notes.save",
        json!({"id": nid, "title":"Diário","body":"linha 2","now":t0 + 1000,"today":d0}),
    );
    // edição 2 em 2 min → funde no mesmo evento
    ok(
        &mut s,
        "notes.save",
        json!({"id": nid, "title":"Diário","body":"linha 3","now":t0 + 120_000,"today":d0}),
    );
    // mesma coisa sem mudar conteúdo → nada
    ok(
        &mut s,
        "notes.save",
        json!({"id": nid, "title":"Diário","body":"linha 3","now":t0 + 130_000,"today":d0}),
    );
    // edição depois de 20 min → evento novo
    ok(
        &mut s,
        "notes.save",
        json!({"id": nid, "title":"Diário","body":"linha 4","now":t0 + 1_300_000,"today":d0}),
    );

    let h = ok(&mut s, "history.list", json!({"today": d0}));
    let notes: Vec<&Value> = h["events"]
        .as_array()
        .unwrap()
        .iter()
        .filter(|e| e["kind"] == "note")
        .collect();
    assert_eq!(notes.len(), 3, "{h}");
    // mais recentes primeiro: edited(t0+1300000), edited(t0+120000), created(t0)
    assert_eq!(notes[0]["action"], "edited");
    assert_eq!(notes[0]["at"], t0 + 1_300_000);
    assert_eq!(notes[0]["detail"], "linha 4");
    assert_eq!(notes[1]["action"], "edited");
    assert_eq!(notes[1]["at"], t0 + 120_000);
    assert_eq!(notes[1]["detail"], "linha 3");
    assert_eq!(notes[2]["action"], "created");
    assert_eq!(notes[2]["ref_id"], nid);
    assert_eq!(notes[0]["rel"], "today");

    // excluir + duplicar
    ok(&mut s, "notes.delete", json!({"id": nid, "now": t0 + 1_400_000, "today": d0}));
    let n2 = ok(
        &mut s,
        "notes.save",
        json!({"title":"Tarefa mental","body":"x","now":t0 + 1_500_000,"today":d0}),
    );
    let n2id = n2["id"].as_u64().unwrap();
    ok(
        &mut s,
        "notes.duplicate",
        json!({"id": n2id, "now": t0 + 1_600_000, "today": d0}),
    );

    // tarefas: created, edited (funde), done, reopened, deleted, clear
    let tk = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Pagar boleto","details":"vence sexta","priority":2,"now":t0,"today":d0}),
    );
    let tid = tk["id"].as_u64().unwrap();
    ok(
        &mut s,
        "tasks.save",
        json!({"id": tid, "title":"Pagar boleto","details":"vence sexta 18h","priority":2,"now":t0 + 1000,"today":d0}),
    );
    ok(
        &mut s,
        "tasks.save",
        json!({"id": tid, "title":"Pagar boleto","details":"vence sexta 19h","priority":2,"now":t0 + 2000,"today":d0}),
    );
    ok(&mut s, "tasks.toggle", json!({"id": tid, "now": t0 + 3000, "today": d0}));
    ok(&mut s, "tasks.toggle", json!({"id": tid, "now": t0 + 4000, "today": d0}));
    ok(&mut s, "tasks.toggle", json!({"id": tid, "now": t0 + 5000, "today": d0}));
    let tk2 = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Limpar","details":"","priority":1,"now":t0 + 6000,"today":d0}),
    );
    ok(&mut s, "tasks.toggle", json!({"id": tk2["id"], "now": t0 + 7000, "today": d0}));
    let cl = ok(
        &mut s,
        "tasks.clear_completed",
        json!({"today": d0, "now": t0 + 8000}),
    );
    assert_eq!(cl["removed"], 2);

    let h2 = ok(&mut s, "history.list", json!({"today": d0}));
    let c = &h2["counts"];
    assert_eq!(c["notes"], 6); // created, edited, edited, deleted, created, duplicated
    assert_eq!(c["tasks"], 8); // created, edited, done, reopened, done, created, done, cleared
    // confere os tipos presentes
    let tasks: Vec<&Value> = h2["events"]
        .as_array()
        .unwrap()
        .iter()
        .filter(|e| e["kind"] == "task")
        .collect();
    let actions: Vec<&str> = tasks.iter().map(|e| e["action"].as_str().unwrap()).collect();
    assert_eq!(actions[0], "cleared");
    assert!(actions.contains(&"done"));
    assert!(actions.contains(&"reopened"));
    let edited = tasks.iter().filter(|e| e["action"] == "edited").count();
    assert_eq!(edited, 1, "edições seguidas devem fundir: {actions:?}");

    // filtros
    let only_notes = ok(&mut s, "history.list", json!({"today": d0, "filter": "notes"}));
    assert_eq!(only_notes["events"].as_array().unwrap().len(), 6);
    let only_tasks = ok(&mut s, "history.list", json!({"today": d0, "filter": "tasks"}));
    assert_eq!(only_tasks["filtered"], only_tasks["events"].as_array().unwrap().len());
    let none_study = ok(&mut s, "history.list", json!({"today": d0, "filter": "study"}));
    assert_eq!(none_study["events"].as_array().unwrap().len(), 0);
    let none_tools = ok(&mut s, "history.list", json!({"today": d0, "filter": "tools"}));
    assert_eq!(none_tools["events"].as_array().unwrap().len(), 0);
    let limited = ok(&mut s, "history.list", json!({"today": d0, "limit": 2}));
    assert_eq!(limited["events"].as_array().unwrap().len(), 2);
    assert_eq!(limited["filtered"], h2["filtered"]);

    // relativo: dia anterior
    let h_prev = ok(&mut s, "history.list", json!({"today": d0 + 1}));
    assert_eq!(h_prev["events"][0]["rel"], "yesterday");
    assert_eq!(h_prev["events"][0]["days_ago"], 1);

    // limpar
    let cleared = ok(&mut s, "history.clear", json!({}));
    assert_eq!(cleared["cleared"], h2["filtered"].as_u64().unwrap());
    let after = ok(&mut s, "history.list", json!({"today": d0}));
    assert_eq!(after["events"].as_array().unwrap().len(), 0);
    assert_eq!(after["counts"]["all"], 0);
}

#[test]
fn history_caps_at_max_and_restore_events() {
    let (mut s, _dir) = new_store("histcap");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    // cria e exclui/restaura nota e tarefa passando now/today
    let n = ok(&mut s, "notes.save", json!({"title":"A","body":"B","now":t0,"today":d0}));
    let snap = ok(&mut s, "notes.delete", json!({"id": n["id"], "now": t0 + 1, "today": d0}));
    let restored = ok(
        &mut s,
        "notes.restore",
        json!({"note": snap["note"], "now": t0 + 2, "today": d0}),
    );
    assert_eq!(restored["id"], n["id"]);

    let t = ok(&mut s, "tasks.save", json!({"title":"T","now":t0,"today":d0}));
    let tsnap = ok(&mut s, "tasks.delete", json!({"id": t["id"], "now": t0 + 3, "today": d0}));
    let trestored = ok(
        &mut s,
        "tasks.restore",
        json!({"task": tsnap["task"], "now": t0 + 4, "today": d0}),
    );
    assert_eq!(trestored["id"], t["id"]);

    let h = ok(&mut s, "history.list", json!({"today": d0}));
    let actions: Vec<&str> = h["events"]
        .as_array()
        .unwrap()
        .iter()
        .map(|e| e["action"].as_str().unwrap())
        .collect();
    assert!(actions.contains(&"restored"));
    assert_eq!(h["counts"]["notes"], 3);
    assert_eq!(h["counts"]["tasks"], 3);

    // estouro do limite: 1500 no total
    for i in 0..1600 {
        history::push(
            &mut s.data,
            t0 + i,
            d0,
            "app",
            "event",
            &format!("evento {i}"),
            "",
            0,
        );
    }
    assert_eq!(s.data.history.len(), 1500);
    assert!(s.data.history.last().unwrap().title.starts_with("evento 159"));
    let h2 = ok(&mut s, "history.list", json!({"today": d0, "limit": 500}));
    assert_eq!(h2["filtered"], 1500);
    assert_eq!(h2["events"].as_array().unwrap().len(), 500);
}

#[test]
fn canvas_boards_nodes_edges_undo_and_persistence() {
    let (mut s, dir) = new_store("canvas");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    let empty = ok(&mut s, "canvas.list", json!({}));
    assert_eq!(empty["boards"].as_array().unwrap().len(), 0);

    // nome vazio ganha "Quadro N"
    let auto = ok(&mut s, "canvas.save", json!({"now": t0}));
    assert_eq!(auto["created"], true);
    let auto_id = auto["id"].as_u64().unwrap();
    assert_eq!(auto["card"]["name"], format!("Quadro {auto_id}"));
    ok(&mut s, "canvas.delete", json!({"id": auto_id}));

    let b = ok(
        &mut s,
        "canvas.save",
        json!({"now": t0, "today": d0, "name": "Estudo de alemão"}),
    );
    let bid = b["id"].as_u64().unwrap();
    assert_eq!(b["created"], true);
    assert_eq!(b["card"]["nodes"], 0);

    // nós
    let n1 = ok(
        &mut s,
        "canvas.node.save",
        json!({"now": t0 + 1, "board_id": bid, "x": 100, "y": 80, "text": "Artigo definido\nder/die/das"}),
    );
    let n1id = n1["id"].as_u64().unwrap();
    assert_eq!(n1["created"], true);
    assert_eq!(n1["node"]["w"], 200.0);
    assert_eq!(n1["node"]["h"], 110.0);
    assert_eq!(n1["node"]["color"], "");

    let n2 = ok(
        &mut s,
        "canvas.node.save",
        json!({"now": t0 + 2, "board_id": bid, "x": 420, "y": 80, "w": 160, "h": 90,
               "text": "Exemplos", "color": "cyan"}),
    );
    let n2id = n2["id"].as_u64().unwrap();
    assert_eq!(n2["node"]["color"], "cyan");
    assert_eq!(n2["node"]["w"], 160.0);

    // cor inválida vira vidro padrão; clamps de posição/tamanho
    let n1e = ok(
        &mut s,
        "canvas.node.save",
        json!({"now": t0 + 3, "board_id": bid, "id": n1id, "text": "Artigo definido",
               "color": "neon", "x": 999999}),
    );
    assert_eq!(n1e["created"], false);
    assert_eq!(n1e["node"]["color"], "");
    assert_eq!(n1e["node"]["x"], 100000.0);

    // limitar texto? só confere que tamanho minúsculo é ajustado
    let minw = ok(
        &mut s,
        "canvas.node.save",
        json!({"now": t0 + 4, "board_id": bid, "id": n1id, "x": 100, "w": 10, "h": 10}),
    );
    assert_eq!(minw["node"]["w"], 80.0);
    assert_eq!(minw["node"]["h"], 60.0);

    // ligações
    err(
        &mut s,
        "canvas.edge.add",
        json!({"board_id": bid, "from": n1id, "to": n1id}),
    );
    err(
        &mut s,
        "canvas.edge.add",
        json!({"board_id": bid, "from": n1id, "to": 99999}),
    );
    let e = ok(
        &mut s,
        "canvas.edge.add",
        json!({"board_id": bid, "from": n1id, "to": n2id, "now": t0 + 5}),
    );
    let eid = e["edge"]["id"].as_u64().unwrap();
    assert_eq!(e["created"], true);
    let e_dup = ok(
        &mut s,
        "canvas.edge.add",
        json!({"board_id": bid, "from": n1id, "to": n2id}),
    );
    assert_eq!(e_dup["created"], false);
    assert_eq!(e_dup["edge"]["id"], eid);

    let g = ok(&mut s, "canvas.get", json!({"id": bid}));
    assert_eq!(g["board"]["nodes"].as_array().unwrap().len(), 2);
    assert_eq!(g["board"]["edges"].as_array().unwrap().len(), 1);
    assert_eq!(g["card"]["preview"], "Artigo definido");

    // excluir e restaurar ligação
    let ed = ok(&mut s, "canvas.edge.delete", json!({"id": eid, "board_id": bid, "now": t0 + 6}));
    let esnap = ed["edge"].clone();
    ok(&mut s, "canvas.edge.restore", json!({"board_id": bid, "edge": esnap}));

    // excluir nó remove as ligações e devolve para desfazer
    let nd = ok(
        &mut s,
        "canvas.node.delete",
        json!({"board_id": bid, "id": n1id, "now": t0 + 7}),
    );
    assert_eq!(nd["edges"].as_array().unwrap().len(), 1);
    let g2 = ok(&mut s, "canvas.get", json!({"id": bid}));
    assert_eq!(g2["board"]["nodes"].as_array().unwrap().len(), 1);
    assert_eq!(g2["board"]["edges"].as_array().unwrap().len(), 0);

    // restaurar nó + ligação (id antigo ainda livre → mantém)
    let nr = ok(
        &mut s,
        "canvas.node.restore",
        json!({"board_id": bid, "node": nd["node"], "edges": nd["edges"], "now": t0 + 8}),
    );
    assert_eq!(nr["node"]["id"], n1id);
    assert_eq!(nr["edges"], 1);
    assert_eq!(nr["board"]["nodes"].as_array().unwrap().len(), 2);
    assert_eq!(nr["board"]["edges"].as_array().unwrap().len(), 1);

    // restaurar nó quando o id já está ocupado → recebe id novo e religa arestas
    let nr2 = ok(
        &mut s,
        "canvas.node.restore",
        json!({"board_id": bid, "node": nd["node"], "edges": nd["edges"], "now": t0 + 9}),
    );
    let fresh_id = nr2["node"]["id"].as_u64().unwrap();
    assert_ne!(fresh_id, n1id);
    assert_eq!(nr2["board"]["nodes"].as_array().unwrap().len(), 3);
    let edges = nr2["board"]["edges"].as_array().unwrap();
    assert_eq!(edges.len(), 2);
    assert!(edges.iter().any(|x| x["from"] == fresh_id && x["to"] == n2id));

    // renomear
    let ren = ok(
        &mut s,
        "canvas.save",
        json!({"id": bid, "now": t0 + 10, "name": "Alemão A1"}),
    );
    assert_eq!(ren["created"], false);
    assert_eq!(ren["card"]["name"], "Alemão A1");

    // limites de tamanho
    let too_small = err(&mut s, "canvas.save", json!({"now": t0 + 11, "id": 9999, "name": "x"}));
    assert_eq!(too_small["code"], "not_found");
    let long_name = ok(
        &mut s,
        "canvas.save",
        json!({"now": t0 + 12, "name": "  Muito     espaço   aqui  "}),
    );
    assert_eq!(long_name["card"]["name"], "Muito espaço aqui");
    let long_id = long_name["id"].as_u64().unwrap();
    ok(&mut s, "canvas.delete", json!({"id": long_id}));

    // excluir quadro e restaurar (novo id, conteúdo preservado)
    let bd = ok(&mut s, "canvas.delete", json!({"id": bid, "now": t0 + 13, "today": d0}));
    let bsnap = bd["board"].clone();
    assert_eq!(bsnap["nodes"].as_array().unwrap().len(), 3);
    let list_after = ok(&mut s, "canvas.list", json!({}));
    assert_eq!(list_after["boards"].as_array().unwrap().len(), 0);
    let br = ok(&mut s, "canvas.restore", json!({"board": bsnap}));
    let new_bid = br["id"].as_u64().unwrap();
    assert_eq!(br["card"]["nodes"], 3);
    // as arestas preservadas continuam válidas sobre os nós existentes
    let lb = ok(&mut s, "canvas.list", json!({}));
    assert_eq!(lb["boards"].as_array().unwrap().len(), 1);
    assert_eq!(lb["boards"][0]["id"], new_bid);
    assert_eq!(lb["boards"][0]["edges"], 2);

    // histórico: quadro criado e excluído (o restaurado não gera evento)
    let h = ok(&mut s, "history.list", json!({"today": d0, "filter": "tools"}));
    let kinds: Vec<(&str, &str)> = h["events"]
        .as_array()
        .unwrap()
        .iter()
        .map(|e| (e["kind"].as_str().unwrap(), e["action"].as_str().unwrap()))
        .collect();
    assert!(kinds.contains(&("canvas", "created")));
    assert!(kinds.contains(&("canvas", "deleted")));

    // backup/export mantém estudos, quadros e histórico
    let exp = ok(&mut s, "export.json", json!({"now": t0 + 20, "today": d0}));
    let text = exp["json"].as_str().unwrap().to_string();
    let imp = ok(&mut s, "import.json", json!({"json": text, "now": t0 + 30}));
    assert_eq!(imp["notes"], 0);
    let boards = ok(&mut s, "canvas.list", json!({}));
    assert_eq!(boards["boards"].as_array().unwrap().len(), 1);
    let h3 = ok(&mut s, "history.list", json!({"today": d0}));
    assert!(h3["counts"]["all"].as_u64().unwrap() >= 2);

    // persistência
    drop(s);
    let s2 = Store::open(&dir).unwrap();
    assert_eq!(s2.data.canvases.len(), 1);
    assert_eq!(s2.data.canvases[0].nodes.len(), 3);
    assert_eq!(s2.data.canvases[0].edges.len(), 2);
}
