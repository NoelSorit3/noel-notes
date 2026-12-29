use noel_core::api::handle;
use noel_core::date::days_from_civil;
use noel_core::store::{Store, STORE_FILE};
use serde_json::{json, Value};
use std::fs;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering};

static SEQ: AtomicU32 = AtomicU32::new(0);

fn tmp_dir(tag: &str) -> PathBuf {
    let n = SEQ.fetch_add(1, Ordering::SeqCst);
    let p = std::env::temp_dir().join(format!(
        "noel_api_test_{}_{}_{}",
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

fn ids(v: &Value, key: &str) -> Vec<u64> {
    v[key]
        .as_array()
        .unwrap()
        .iter()
        .map(|x| x["id"].as_u64().unwrap())
        .collect()
}

#[test]
fn notes_crud_activity_and_undo() {
    let (mut s, dir) = new_store("crud");
    let d0 = days_from_civil(2026, 12, 28);
    let t0: i64 = 1_800_000_000_000;

    // criar
    let r = ok(
        &mut s,
        "notes.save",
        json!({"title":"Primeira nota","body":"Corpo inicial","tags":["#Rust"," dev ","rust"],"today":d0,"now":t0}),
    );
    assert_eq!(r["created"], true);
    let id = r["id"].as_u64().unwrap();
    assert_eq!(r["activity_today"], 1);
    assert_eq!(r["card"]["tags"], json!(["Rust", "dev"]));
    assert_eq!(r["card"]["words"], 4);

    let l = ok(&mut s, "notes.list", json!({"today": d0}));
    assert_eq!(l["total"], 1);
    assert_eq!(l["notes"][0]["display_title"], "Primeira nota");
    assert_eq!(l["notes"][0]["preview"], "Corpo inicial");
    let tag_names: Vec<&str> = l["tags"]
        .as_array()
        .unwrap()
        .iter()
        .map(|t| t["name"].as_str().unwrap())
        .collect();
    assert!(tag_names.contains(&"Rust") && tag_names.contains(&"dev"));

    // editar no mesmo dia: conta 1 edição, não 2
    let r = ok(
        &mut s,
        "notes.save",
        json!({"id":id,"title":"Primeira nota!","today":d0,"now":t0+1000}),
    );
    assert_eq!(r["created"], false);
    assert_eq!(r["activity_today"], 2);
    let r = ok(
        &mut s,
        "notes.save",
        json!({"id":id,"body":"Outro corpo","today":d0,"now":t0+2000}),
    );
    assert_eq!(r["activity_today"], 2, "edição repetida no mesmo dia não conta de novo");
    assert_eq!(r["card"]["updated_at"], t0 + 2000);

    // salvar sem mudança não conta nem altera updated_at
    let r = ok(
        &mut s,
        "notes.save",
        json!({"id":id,"title":"Primeira nota!","body":"Outro corpo","tags":["Rust","dev"],"today":d0,"now":t0+9999}),
    );
    assert_eq!(r["activity_today"], 2);
    assert_eq!(r["card"]["updated_at"], t0 + 2000);

    // fixar não mexe em updated_at nem na atividade
    let r = ok(&mut s, "notes.set_pin", json!({"id":id,"pinned":true}));
    assert_eq!(r["pinned"], true);
    let g = ok(&mut s, "notes.get", json!({"id": id}));
    assert_eq!(g["note"]["updated_at"], t0 + 2000);
    assert_eq!(g["note"]["pinned"], true);
    assert_eq!(g["note"]["body"], "Outro corpo");

    ok(&mut s, "notes.set_blur", json!({"id": id, "blur": true}));
    assert_eq!(ok(&mut s, "notes.get", json!({"id": id}))["note"]["blur"], true);

    // editar no dia seguinte conta edição no dia seguinte
    let d1 = d0 + 1;
    let t1 = t0 + 86_400_000;
    let r = ok(
        &mut s,
        "notes.save",
        json!({"id":id,"body":"Outro corpo, revisado","today":d1,"now":t1}),
    );
    assert_eq!(r["activity_today"], 1);
    assert_eq!(r["card"]["updated_day"], d1);
    assert_eq!(s.activity_at(d0).notes_created, 1);
    assert_eq!(s.activity_at(d0).notes_edited, 1);
    assert_eq!(s.activity_at(d1).notes_edited, 1);

    // duplicar
    let dup = ok(&mut s, "notes.duplicate", json!({"id": id, "today": d1, "now": t1 + 10}));
    let dup_id = dup["id"].as_u64().unwrap();
    assert_ne!(dup_id, id);
    assert_eq!(dup["card"]["display_title"], "Primeira nota! (cópia)");
    assert_eq!(dup["card"]["pinned"], false);
    assert_eq!(s.activity_at(d1).notes_created, 1);

    // excluir + desfazer
    let del = ok(&mut s, "notes.delete", json!({"id": dup_id}));
    assert_eq!(del["note"]["id"], dup_id);
    let l = ok(&mut s, "notes.list", json!({"today": d1}));
    assert_eq!(l["total"], 1);
    let restored = ok(&mut s, "notes.restore", json!({"note": del["note"]}));
    assert_eq!(restored["id"], dup_id, "id livre deve ser preservado no desfazer");
    let l = ok(&mut s, "notes.list", json!({"today": d1}));
    assert_eq!(l["total"], 2);
    assert_eq!(l["pinned"], 1);
    assert_eq!(
        s.activity_at(d1).notes_created,
        1,
        "desfazer não pode duplicar contribuição"
    );

    // persistência real: reabrir do disco
    let s2 = Store::open(&dir).unwrap();
    assert_eq!(s2.data.notes.len(), 2);
    assert!(dir.join(STORE_FILE).exists());

    // erros
    assert_eq!(err(&mut s, "notes.get", json!({"id": 9999}))["code"], "not_found");
    assert_eq!(
        err(&mut s, "notes.save", json!({"id": 9999, "title": "x", "today": d0, "now": t0}))["code"],
        "not_found"
    );
    assert_eq!(err(&mut s, "notes.delete", json!({"id": 9999}))["code"], "not_found");
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn notes_without_title_use_first_line() {
    let (mut s, dir) = new_store("notitle");
    let d0 = days_from_civil(2026, 12, 28);
    let r = ok(
        &mut s,
        "notes.save",
        json!({"title":"","body":"\n\n  Ideia principal  \nDetalhe um\nDetalhe dois","today":d0,"now":10}),
    );
    assert_eq!(r["card"]["display_title"], "Ideia principal");
    assert_eq!(r["card"]["preview"], "Detalhe um Detalhe dois");
    let id = r["id"].as_u64().unwrap();
    // salvar sem título explícito preserva o título atual
    let r = ok(&mut s, "notes.save", json!({"id":id,"body":"novo corpo","today":d0,"now":20}));
    assert_eq!(r["card"]["title"], "");
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn search_filters_and_sort() {
    let (mut s, dir) = new_store("search");
    let d0 = days_from_civil(2026, 12, 28);
    let mut now = 1000;
    let mut add = |s: &mut Store, title: &str, body: &str, tags: Value, pinned: bool| -> u64 {
        now += 1000;
        let r = ok(
            s,
            "notes.save",
            json!({"title":title,"body":body,"tags":tags,"pinned":pinned,"today":d0,"now":now}),
        );
        r["id"].as_u64().unwrap()
    };
    let a = add(&mut s, "Configuração do servidor", "Ajustar portas e firewall", json!(["infra"]), false);
    let b = add(&mut s, "Receita de bolo", "Açúcar, farinha e ovos", json!(["Cozinha"]), false);
    let c = add(&mut s, "Rust notes", "Configuração de memória e concorrência", json!(["dev"]), true);
    let _d = add(&mut s, "Diário", "Hoje foi um bom dia", json!(["vida"]), false);

    // busca sem acento encontra com acento
    let r = ok(&mut s, "notes.list", json!({"today": d0, "query": "configuracao"}));
    assert_eq!(ids(&r, "notes"), vec![c, a], "fixada primeiro, depois score/updated");
    assert_eq!(r["shown"], 2);
    assert_eq!(r["total"], 4);

    // múltiplos termos = AND
    let r = ok(&mut s, "notes.list", json!({"today": d0, "query": "configuracao memoria"}));
    assert_eq!(ids(&r, "notes"), vec![c]);

    // título pesa mais que corpo
    let r = ok(&mut s, "notes.list", json!({"today": d0, "query": "receita"}));
    assert_eq!(ids(&r, "notes"), vec![b]);

    // tag com #
    let r = ok(&mut s, "notes.list", json!({"today": d0, "query": "#cozinha"}));
    assert_eq!(ids(&r, "notes"), vec![b]);
    let r = ok(&mut s, "notes.list", json!({"today": d0, "query": "#naoexiste"}));
    assert!(r["notes"].as_array().unwrap().is_empty());

    // filtro fixadas
    let r = ok(&mut s, "notes.list", json!({"today": d0, "filter": "pinned"}));
    assert_eq!(ids(&r, "notes"), vec![c]);
    assert_eq!(r["pinned"], 1);

    // filtro por tag (sem acento)
    let r = ok(&mut s, "notes.list", json!({"today": d0, "filter": "tag", "tag": "cozinha"}));
    assert_eq!(ids(&r, "notes"), vec![b]);

    // ordenação alfabética ignora caixa/acento
    let r = ok(&mut s, "notes.list", json!({"today": d0, "sort": "alpha"}));
    // fixada (c) vem primeiro; depois Configuração, Diário, Receita
    assert_eq!(ids(&r, "notes"), vec![c, a, _d, b]);

    // ordenação por criação (mais recente primeiro), fixada primeiro
    let r = ok(&mut s, "notes.list", json!({"today": d0, "sort": "created"}));
    assert_eq!(ids(&r, "notes"), vec![c, _d, b, a]);

    // tags agregadas
    let tags = r["tags"].as_array().unwrap();
    assert_eq!(tags.len(), 4);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn tasks_flow() {
    let (mut s, dir) = new_store("tasks");
    let d0 = days_from_civil(2026, 12, 28);
    let now: i64 = 1_800_000_000_000;

    // criar
    let r = ok(
        &mut s,
        "tasks.save",
        json!({"title":"  Pagar contas  ","details":"energia e água","priority":2,"due_day":d0,"today":d0,"now":now}),
    );
    assert_eq!(r["created"], true);
    let t1 = r["id"].as_u64().unwrap();
    assert_eq!(r["task"]["title"], "Pagar contas");
    assert_eq!(r["task"]["due_relation"], "today");
    assert_eq!(r["activity_today"], 1);

    let r = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Atrasada","priority":1,"due_day":d0-1,"today":d0,"now":now+1}),
    );
    let t2 = r["id"].as_u64().unwrap();
    assert_eq!(r["task"]["due_relation"], "overdue");
    assert_eq!(r["task"]["days_until"], -1);

    let r = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Sem prazo","priority":0,"today":d0,"now":now+2}),
    );
    let t3 = r["id"].as_u64().unwrap();
    assert_eq!(r["task"]["due_relation"], "none");
    assert_eq!(r["task"]["priority"], 0);
    assert_eq!(r["activity_today"], 3, "3 tarefas criadas hoje");

    let r = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Amanhã","due_day":d0+1,"today":d0,"now":now+3}),
    );
    let t4 = r["id"].as_u64().unwrap();
    assert_eq!(r["task"]["due_relation"], "tomorrow");

    // lista: abertas ordenadas por prazo, prioridade, criação; concluídas no fim
    let l = ok(&mut s, "tasks.list", json!({"today": d0}));
    assert_eq!(ids(&l, "tasks"), vec![t2, t1, t4, t3]);
    assert_eq!(l["counts"]["open"], 4);
    assert_eq!(l["counts"]["overdue"], 1);
    assert_eq!(l["counts"]["due_today"], 1);
    assert_eq!(l["counts"]["high_open"], 1);
    assert_eq!(l["progress"], 0.0);

    // concluir t1
    let r = ok(&mut s, "tasks.toggle", json!({"id": t1, "today": d0, "now": now + 100}));
    assert_eq!(r["task"]["done"], true);
    assert_eq!(r["task"]["completed_day"], d0);
    assert_eq!(r["task"]["due_relation"], "done");
    assert_eq!(r["activity_today"], 5, "4 criadas + 1 concluída");

    let l = ok(&mut s, "tasks.list", json!({"today": d0}));
    assert_eq!(l["tasks"].as_array().unwrap().last().unwrap()["id"], t1);
    assert_eq!(l["counts"]["done"], 1);
    assert_eq!(l["counts"]["open"], 3);
    assert_eq!(l["progress"], 0.25);

    // desmarcar no dia seguinte desconta do dia original
    let d1 = d0 + 1;
    let r = ok(&mut s, "tasks.toggle", json!({"id": t1, "today": d1, "now": now + 86_400_000}));
    assert_eq!(r["task"]["done"], false);
    assert_eq!(r["task"]["completed_at"], Value::Null);
    assert_eq!(s.activity_at(d0).tasks_completed, 0);
    assert_eq!(s.activity_at(d1).tasks_completed, 0);
    // e concluir de novo no dia seguinte conta no dia seguinte
    ok(&mut s, "tasks.toggle", json!({"id": t1, "today": d1, "now": now + 86_400_001}));
    assert_eq!(s.activity_at(d1).tasks_completed, 1);

    // edição: título vazio é rejeitado; due_day ausente preserva; null limpa
    assert_eq!(
        err(&mut s, "tasks.save", json!({"id": t3, "title": "   ", "today": d0, "now": now}))["code"],
        "invalid"
    );
    let r = ok(&mut s, "tasks.save", json!({"id": t2, "priority": 0, "today": d0, "now": now + 5}));
    assert_eq!(r["task"]["title"], "Atrasada");
    assert_eq!(r["task"]["due_day"], d0 - 1);
    assert_eq!(r["task"]["priority"], 0);
    let r = ok(&mut s, "tasks.save", json!({"id": t2, "due_day": null, "today": d0, "now": now + 6}));
    assert_eq!(r["task"]["due_day"], Value::Null);
    assert_eq!(r["task"]["due_relation"], "none");

    // filtros
    let l = ok(&mut s, "tasks.list", json!({"today": d1, "filter": "done"}));
    assert_eq!(ids(&l, "tasks"), vec![t1]);
    assert_eq!(l["counts"]["all"], 4);

    // excluir + restaurar
    let del = ok(&mut s, "tasks.delete", json!({"id": t4}));
    assert_eq!(del["task"]["id"], t4);
    let re = ok(&mut s, "tasks.restore", json!({"task": del["task"]}));
    assert_eq!(re["id"], t4);

    // limpar concluídas
    let r = ok(&mut s, "tasks.clear_completed", json!({"today": d1}));
    assert_eq!(r["removed"], 1);
    assert_eq!(r["counts"]["done"], 0);
    let l = ok(&mut s, "tasks.list", json!({"today": d1}));
    assert_eq!(l["tasks"].as_array().unwrap().len(), 3);

    // persistência
    let s2 = Store::open(&dir).unwrap();
    assert_eq!(s2.data.tasks.len(), 3);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn calendar_month_and_day() {
    let (mut s, dir) = new_store("calendar");
    let today = days_from_civil(2026, 12, 28); // segunda-feira
    let now: i64 = 1_800_000_000_000;

    let n = ok(
        &mut s,
        "notes.save",
        json!({"title":"Nota de hoje","body":"x","today":today,"now":now}),
    );
    let note_id = n["id"].as_u64().unwrap();
    let t = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Tarefa de hoje","due_day":today,"priority":1,"today":today,"now":now}),
    );
    let task_id = t["id"].as_u64().unwrap();
    let t2 = ok(
        &mut s,
        "tasks.save",
        json!({"title":"Concluída","today":today,"now":now}),
    );
    ok(
        &mut s,
        "tasks.toggle",
        json!({"id": t2["id"], "today": today, "now": now + 1}),
    );

    let m = ok(&mut s, "calendar.month", json!({"year": 2026, "month": 12, "today": today}));
    assert_eq!(m["weeks"], 6);
    assert_eq!(m["first_weekday"], 2, "1º de dez/2026 é terça");
    let cells = m["cells"].as_array().unwrap();
    assert_eq!(cells.len(), 42);
    assert_eq!(cells[0]["day"], days_from_civil(2026, 11, 29));
    assert_eq!(cells[0]["in_month"], false);
    assert_eq!(cells[0]["day_number"], 29);
    assert_eq!(cells[2]["day"], days_from_civil(2026, 12, 1));
    assert_eq!(cells[2]["in_month"], true);

    let today_cell = cells.iter().find(|c| c["is_today"] == true).unwrap();
    assert_eq!(today_cell["day"], today);
    assert_eq!(today_cell["day_number"], 28);
    assert_eq!(today_cell["in_month"], true);
    assert_eq!(today_cell["notes"], 1);
    assert_eq!(today_cell["tasks"], 3, "2 criadas + 1 concluída");
    assert_eq!(today_cell["total"], 4);
    assert_eq!(today_cell["due"], 1);
    assert_eq!(m["month_total"], 4);
    assert_eq!(m["month_notes"], 1);
    assert_eq!(m["month_tasks"], 3);

    let d = ok(&mut s, "calendar.day", json!({"day": today, "today": today}));
    assert_eq!(d["activity"]["total"], 4);
    assert_eq!(d["activity"]["notes_created"], 1);
    assert_eq!(d["activity"]["tasks_created"], 2);
    assert_eq!(d["activity"]["tasks_completed"], 1);
    assert_eq!(d["notes"][0]["id"], note_id);
    assert_eq!(d["tasks_due"][0]["id"], task_id);
    assert_eq!(d["tasks_completed"][0]["id"], t2["id"]);

    // dia sem nada
    let empty_day = days_from_civil(2026, 12, 10);
    let d = ok(&mut s, "calendar.day", json!({"day": empty_day, "today": today}));
    assert_eq!(d["activity"]["total"], 0);
    assert!(d["notes"].as_array().unwrap().is_empty());

    // fevereiro bissexto de 2028 começa na terça (lead 2) e tem 29 dias no mês
    let m = ok(&mut s, "calendar.month", json!({"year": 2028, "month": 2, "today": today}));
    let cells = m["cells"].as_array().unwrap();
    assert_eq!(m["first_weekday"], 2);
    let in_month: Vec<_> = cells.iter().filter(|c| c["in_month"] == true).collect();
    assert_eq!(in_month.len(), 29);
    assert_eq!(in_month[28]["day_number"], 29);

    // erros
    assert_eq!(err(&mut s, "calendar.month", json!({"year": 2026, "month": 13, "today": today}))["code"], "invalid");
    assert_eq!(err(&mut s, "calendar.month", json!({"year": 1960, "month": 1, "today": today}))["code"], "invalid");
    assert_eq!(err(&mut s, "calendar.day", json!({"day": 999999, "today": today}))["code"], "invalid");

    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn heatmap_levels_cells_and_streaks() {
    let (mut s, dir) = new_store("heatmap");
    let today = days_from_civil(2026, 12, 28); // segunda
    let now: i64 = 1_800_000_000_000;

    // 4 notas criadas em today-3 → total 4 (nível 2)
    for i in 0..4 {
        ok(
            &mut s,
            "notes.save",
            json!({"title": format!("n{i}"), "body": "", "today": today - 3, "now": now + i}),
        );
    }
    // today-2: 1 nota + 1 tarefa criada + 1 tarefa concluída = 3 (nível 2)
    ok(&mut s, "notes.save", json!({"title":"a","today": today - 2,"now": now}));
    let t = ok(&mut s, "tasks.save", json!({"title":"t","today": today - 2,"now": now}));
    ok(&mut s, "tasks.toggle", json!({"id": t["id"], "today": today - 2, "now": now + 1}));
    // today-1: total 5 (nível 3): 5 notas
    for i in 0..5 {
        ok(&mut s, "notes.save", json!({"title": format!("b{i}"), "today": today - 1,"now": now + i}));
    }
    // today: 8 contribuições (nível 4): 7 notas + 1 tarefa criada
    for i in 0..7 {
        ok(&mut s, "notes.save", json!({"title": format!("c{i}"), "today": today,"now": now + i}));
    }
    ok(&mut s, "tasks.save", json!({"title":"hoje","today": today,"now": now}));

    let h = ok(&mut s, "activity.heatmap", json!({"today": today}));
    assert_eq!(h["week_count"], 53);
    let weeks = h["weeks"].as_array().unwrap();
    assert_eq!(weeks.len(), 53);
    assert!(weeks.iter().all(|w| w["days"].as_array().unwrap().len() == 7));

    // última coluna termina no sábado da semana atual; today está na linha da segunda (1)
    let last = &weeks[52]["days"];
    assert_eq!(last[1]["day"], today);
    assert_eq!(last[1]["count"], 8);
    assert_eq!(last[1]["level"], 4);
    assert_eq!(last[1]["future"], false);
    assert_eq!(last[6]["day"], today + 5);
    assert_eq!(last[6]["future"], true);
    assert_eq!(last[6]["count"], 0);

    let prev = &weeks[52]["days"][0]; // domingo = today-1
    assert_eq!(prev["day"], today - 1);
    assert_eq!(prev["count"], 5);
    assert_eq!(prev["level"], 3);

    // today-2 é sábado da semana anterior (última linha da coluna 51)
    let sat = &weeks[51]["days"][6];
    assert_eq!(sat["day"], today - 2);
    assert_eq!(sat["count"], 3);
    assert_eq!(sat["level"], 2);

    // níveis por faixa
    assert_eq!(noel_core::stats::level_for(0), 0);
    assert_eq!(noel_core::stats::level_for(2), 1);
    assert_eq!(noel_core::stats::level_for(4), 2);
    assert_eq!(noel_core::stats::level_for(7), 3);
    assert_eq!(noel_core::stats::level_for(8), 4);

    let sm = &h["summary"];
    assert_eq!(sm["total"], 4 + 3 + 5 + 8);
    assert_eq!(sm["notes_created"], 4 + 1 + 5 + 7);
    assert_eq!(sm["tasks_created"], 2);
    assert_eq!(sm["tasks_completed"], 1);
    assert_eq!(sm["active_days"], 4);
    assert_eq!(sm["streak"], 4);
    assert_eq!(sm["best_streak"], 4);
    assert_eq!(sm["today"]["total"], 8);
    assert_eq!(sm["best_day"]["day"], today);
    assert_eq!(sm["best_day"]["count"], 8);
    assert_eq!(sm["week_total"], 5 + 8, "semana atual: domingo (today-1) + segunda (today)");
    assert_eq!(sm["last7"], 4 + 3 + 5 + 8);

    // now = 1º de janeiro, sem atividade hoje nem ontem → streak 0
    let h2 = ok(&mut s, "activity.heatmap", json!({"today": today + 5}));
    assert_eq!(h2["summary"]["streak"], 0);
    assert_eq!(h2["summary"]["today"]["total"], 0);
    assert_eq!(h2["summary"]["best_streak"], 4);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn streak_survives_one_idle_day() {
    let (mut s, dir) = new_store("streak2");
    let today = days_from_civil(2026, 12, 28);
    for d in [today - 4, today - 3, today - 2] {
        ok(&mut s, "notes.save", json!({"title":"x","today": d,"now": 1}));
    }
    // hoje zerado, ontem zerado → sequência atual 0; melhor 3
    let h = ok(&mut s, "activity.heatmap", json!({"today": today}));
    assert_eq!(h["summary"]["streak"], 0);
    assert_eq!(h["summary"]["best_streak"], 3);
    // hoje zerado, ontem ativo (today-2..today-4) → sequência atual 3
    let h = ok(&mut s, "activity.heatmap", json!({"today": today - 1}));
    assert_eq!(h["summary"]["streak"], 3);
    assert_eq!(h["summary"]["today"]["total"], 0);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn export_import_roundtrip_and_errors() {
    let (mut s, dir) = new_store("export");
    let d0 = days_from_civil(2026, 12, 28);
    let now: i64 = 1_800_000_000_000;

    ok(&mut s, "notes.save", json!({"title":"Backup","body":"conteúdo","tags":["x"],"blur":true,"today":d0,"now":now}));
    let t = ok(&mut s, "tasks.save", json!({"title":"Tarefa","due_day":d0+2,"today":d0,"now":now}));
    ok(&mut s, "tasks.save", json!({"title":"Feita","today":d0,"now":now}));
    ok(&mut s, "tasks.toggle", json!({"id": 2, "today": d0, "now": now + 1}));
    let _ = t;

    let ex = ok(&mut s, "export.json", json!({"now": now, "today": d0}));
    assert_eq!(ex["filename"], "noel-notes-backup-20261228.json");
    assert_eq!(ex["notes"], 1);
    assert_eq!(ex["tasks"], 2);
    let text = ex["json"].as_str().unwrap().to_string();
    let parsed: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(parsed["app"], "Noel Notes");
    assert_eq!(parsed["format"], 1);
    assert_eq!(parsed["data"]["schema"], 1);

    // importa em outro armazenamento
    let (mut s2, dir2) = new_store("import");
    let im = ok(&mut s2, "import.json", json!({"json": text, "now": now + 100}));
    assert_eq!(im["notes"], 1);
    assert_eq!(im["tasks"], 2);
    assert_eq!(im["activity_days"], 1);
    assert_eq!(im["reassigned_ids"], 0);
    assert!(dir2.join("noel_store.pre-import.json").exists());

    let l = ok(&mut s2, "notes.list", json!({"today": d0}));
    assert_eq!(l["notes"][0]["display_title"], "Backup");
    assert_eq!(l["notes"][0]["blur"], true);
    assert_eq!(s2.activity_at(d0).notes_created, 1);
    assert_eq!(s2.activity_at(d0).tasks_created, 2);
    assert_eq!(s2.activity_at(d0).tasks_completed, 1);

    // persistiu após import
    let s3 = Store::open(&dir2).unwrap();
    assert_eq!(s3.data.notes.len(), 1);
    assert_eq!(s3.data.tasks.len(), 2);

    // backup inválido não destrói os dados atuais
    let before = s2.data.notes.len();
    let bad = err(&mut s2, "import.json", json!({"json": "{ não é json", "now": now}));
    assert_eq!(bad["code"], "import_failed");
    let bad = err(&mut s2, "import.json", json!({"json": "{\"foo\": 1}", "now": now}));
    assert_eq!(bad["code"], "import_failed");
    let bad = err(
        &mut s2,
        "import.json",
        json!({"json": "{\"schema\": 99, \"notes\": []}", "now": now}),
    );
    assert_eq!(bad["code"], "import_failed");
    assert!(bad["error"].as_str().unwrap().contains("versão mais nova"));
    assert_eq!(s2.data.notes.len(), before);
    let _ = ok(&mut s2, "notes.list", json!({"today": d0}));

    // ids duplicados são reatribuídos e o estado é normalizado
    let dup = json!({
        "schema": 1,
        "notes": [
            {"id": 7, "title": "A", "body": "", "created_at": 1, "updated_at": 1, "created_day": d0, "updated_day": d0},
            {"id": 7, "title": "B", "body": "", "created_at": 1, "updated_at": 1, "created_day": d0, "updated_day": d0}
        ],
        "tasks": [{"id": 7, "title": "T", "done": true, "created_at": 1, "updated_at": 2, "created_day": d0, "updated_day": d0}],
        "activity": {"lixo": {"notes_created": 5}, "20481": {"notes_created": 2}, "-5": {"notes_created": 1}}
    });
    let im = ok(&mut s2, "import.json", json!({"json": dup.to_string(), "now": now}));
    assert_eq!(im["notes"], 2);
    assert_eq!(im["tasks"], 1);
    assert_eq!(im["reassigned_ids"], 1);
    assert_eq!(im["activity_days"], 1);
    let l = ok(&mut s2, "notes.list", json!({"today": d0}));
    let ns = ids(&l, "notes");
    assert_eq!(ns.len(), 2);
    assert_ne!(ns[0], ns[1]);
    assert_eq!(s2.data.tasks[0].completed_at, Some(2));
    let _ = fs::remove_dir_all(&dir);
    let _ = fs::remove_dir_all(&dir2);
}

#[test]
fn misc_errors_and_info() {
    let (mut s, dir) = new_store("misc");
    let info = ok(&mut s, "app.info", json!({}));
    assert_eq!(info["name"], "Noel Notes");
    assert_eq!(info["schema"], 1);
    assert_eq!(info["version"], "1.0.0");

    let r = handle(&mut s, "metodo.inexistente", &json!({}));
    assert_eq!(r["ok"], false);
    assert_eq!(r["code"], "unknown_method");

    let r = handle(&mut s, "notes.list", &json!({}));
    assert_eq!(r["ok"], false);
    assert_eq!(r["code"], "invalid");

    let r = handle(&mut s, "notes.list", &json!([1, 2]));
    assert_eq!(r["ok"], false);
    // argumentos não-objeto são rejeitados antes do match
    assert_eq!(r["code"], "invalid");
    let _ = fs::remove_dir_all(&dir);
}
