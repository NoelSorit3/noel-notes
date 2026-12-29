//! Persistência: um JSON versionado, escrita atômica (tmp + fsync + rename) e backup rotativo.

use crate::date::{civil_from_days, day_key, valid_day};
use crate::model::{
    normalize_color, CanvasEdge, DayActivity, HistoryEvent, Note, StoreData, StudyDay, Task,
    MAX_BOARDS, MAX_CARDS_PER_DECK, MAX_DECKS, MAX_EDGES_PER_BOARD, MAX_HISTORY,
    MAX_NODES_PER_BOARD, SCHEMA,
};
use crate::text::{collapse_ws, sanitize_tags, truncate_chars};
use serde::Serialize;
use std::collections::BTreeMap;
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

pub const STORE_FILE: &str = "noel_store.json";
pub const BAK_FILE: &str = "noel_store.bak.json";
pub const TMP_FILE: &str = "noel_store.tmp.json";
pub const PRE_IMPORT_FILE: &str = "noel_store.pre-import.json";

const MAX_IMPORT_BYTES: usize = 64 * 1024 * 1024;
const MAX_ITEMS: usize = 200_000;

pub struct Store {
    pub dir: PathBuf,
    pub data: StoreData,
    /// true quando o arquivo principal sumiu/Corrompeu e o backup foi promovido.
    pub recovered: bool,
    /// Diagnóstico de leitura (arquivo corrompido, backup usado etc.).
    pub load_note: Option<String>,
}

#[derive(Serialize)]
struct ExportFile<'a> {
    app: &'static str,
    format: u32,
    exported_at: i64,
    data: &'a StoreData,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ImportSummary {
    pub notes: usize,
    pub tasks: usize,
    pub activity_days: usize,
    pub reassigned_ids: usize,
}

fn now_ms() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

fn read_data(path: &Path) -> Result<StoreData, String> {
    let text = fs::read_to_string(path).map_err(|e| format!("leitura: {e}"))?;
    let mut data: StoreData =
        serde_json::from_str(&text).map_err(|e| format!("JSON inválido: {e}"))?;
    if data.schema != SCHEMA {
        return Err(format!(
            "versão de dados {} não suportada (esperada {})",
            data.schema, SCHEMA
        ));
    }
    normalize_data(&mut data);
    Ok(data)
}

/// Saneia dados de qualquer origem (disco ou backup importado).
/// Devolve quantos ids precisaram ser reatribuídos.
pub fn normalize_data(data: &mut StoreData) -> usize {
    let mut reassigned = 0usize;

    // --- notas ---
    {
        let mut seen: Vec<u64> = Vec::new();
        let mut next_auto = data
            .notes
            .iter()
            .map(|n| n.id)
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        for n in data.notes.iter_mut() {
            if n.id == 0 || seen.contains(&n.id) {
                n.id = next_auto;
                next_auto = next_auto.saturating_add(1);
                reassigned += 1;
            }
            seen.push(n.id);
            n.title = truncate_chars(&n.title, 500);
            n.body = truncate_chars(&n.body, 2_000_000);
            n.tags = sanitize_tags(&n.tags);
            if !valid_day(n.created_day) {
                n.created_day = 0;
            }
            if !valid_day(n.updated_day) {
                n.updated_day = n.created_day;
            }
            if n.edit_counted_day != n.updated_day && !valid_day(n.edit_counted_day) {
                n.edit_counted_day = n.updated_day;
            }
            if n.updated_at == 0 {
                n.updated_at = n.created_at;
            }
        }
    }

    // --- tarefas ---
    {
        let mut seen: Vec<u64> = Vec::new();
        let mut next_auto = data
            .tasks
            .iter()
            .map(|t| t.id)
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        for t in data.tasks.iter_mut() {
            if t.id == 0 || seen.contains(&t.id) {
                t.id = next_auto;
                next_auto = next_auto.saturating_add(1);
                reassigned += 1;
            }
            seen.push(t.id);
            t.title = truncate_chars(t.title.trim(), 300);
            t.details = truncate_chars(&t.details, 20_000);
            t.priority = t.priority.min(2);
            t.due_day = t.due_day.filter(|d| valid_day(*d));
            if !valid_day(t.created_day) {
                t.created_day = 0;
            }
            if !valid_day(t.updated_day) {
                t.updated_day = t.created_day;
            }
            if t.done {
                if t.completed_at.is_none() {
                    t.completed_at = Some(t.updated_at);
                }
                if !t.completed_day.map(valid_day).unwrap_or(false) {
                    t.completed_day = Some(t.updated_day);
                }
            } else {
                t.completed_at = None;
                t.completed_day = None;
            }
            if t.updated_at == 0 {
                t.updated_at = t.created_at;
            }
        }
    }

    // --- atividade ---
    {
        let mut clean: BTreeMap<String, DayActivity> = BTreeMap::new();
        for (k, v) in std::mem::take(&mut data.activity) {
            if let Ok(day) = k.parse::<i32>() {
                if valid_day(day) {
                    let v = v.clamped();
                    if !v.is_zero() {
                        clean.insert(day_key(day), v);
                    }
                }
            }
        }
        data.activity = clean;
    }

    // --- baralhos de estudo ---
    {
        if data.study_decks.len() > MAX_DECKS {
            data.study_decks.truncate(MAX_DECKS);
        }
        let mut seen_decks: Vec<u64> = Vec::new();
        let mut next_deck = data
            .study_decks
            .iter()
            .map(|d| d.id)
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        let mut seen_cards: Vec<u64> = Vec::new();
        let mut next_card = data
            .study_decks
            .iter()
            .flat_map(|d| d.cards.iter().map(|c| c.id))
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        for d in data.study_decks.iter_mut() {
            if d.id == 0 || seen_decks.contains(&d.id) {
                d.id = next_deck;
                next_deck = next_deck.saturating_add(1);
                reassigned += 1;
            }
            seen_decks.push(d.id);
            d.name = truncate_chars(&collapse_ws(&d.name), 60);
            if d.name.is_empty() {
                d.name = "Baralho".into();
            }
            if d.updated_at == 0 {
                d.updated_at = d.created_at;
            }
            if d.cards.len() > MAX_CARDS_PER_DECK {
                d.cards.truncate(MAX_CARDS_PER_DECK);
            }
            for c in d.cards.iter_mut() {
                if c.id == 0 || seen_cards.contains(&c.id) {
                    c.id = next_card;
                    next_card = next_card.saturating_add(1);
                    reassigned += 1;
                }
                seen_cards.push(c.id);
                c.front = truncate_chars(c.front.trim(), 1000);
                c.back = truncate_chars(c.back.trim(), 4000);
                if c.ease_milli == 0 {
                    c.ease_milli = 2500;
                }
                c.ease_milli = c.ease_milli.clamp(1300, 3200);
                c.interval = c.interval.min(3650);
                c.reps = c.reps.min(100_000);
                c.lapses = c.lapses.min(100_000);
                if c.last_grade > 3 {
                    c.last_grade = 0;
                }
                if c.last_review < 0 {
                    c.last_review = 0;
                }
                if c.updated_at == 0 {
                    c.updated_at = c.created_at;
                }
                if !valid_day(c.due_day) {
                    c.due_day = 0;
                }
            }
            // cartão totalmente vazio (ex.: import corrompido) não fica
            d.cards.retain(|c| !(c.front.is_empty() && c.back.is_empty()));
            for c in d.cards.iter_mut() {
                if c.front.is_empty() {
                    c.front = truncate_chars(&c.back, 1000);
                }
            }
        }
    }

    // --- registro diário de estudos ---
    {
        let mut clean: BTreeMap<String, StudyDay> = BTreeMap::new();
        for (k, v) in std::mem::take(&mut data.study_log) {
            if let Ok(day) = k.parse::<i32>() {
                if valid_day(day) {
                    let v = v.clamped();
                    if !v.is_zero() {
                        clean.insert(day_key(day), v);
                    }
                }
            }
        }
        data.study_log = clean;
    }

    // --- histórico global ---
    {
        let mut seen: Vec<u64> = Vec::new();
        let mut next_hist = data
            .history
            .iter()
            .map(|h| h.id)
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        let mut out: Vec<HistoryEvent> = Vec::new();
        for mut h in std::mem::take(&mut data.history) {
            if h.id == 0 || seen.contains(&h.id) {
                h.id = next_hist;
                next_hist = next_hist.saturating_add(1);
                reassigned += 1;
            }
            seen.push(h.id);
            if h.at < 0 {
                h.at = 0;
            }
            if !valid_day(h.day) {
                h.day = 0;
            }
            h.kind = match h.kind.as_str() {
                "note" | "task" | "dns" | "scan" | "study" | "canvas" => h.kind.clone(),
                _ => "app".to_string(),
            };
            h.action = truncate_chars(h.action.trim(), 32);
            if h.action.is_empty() {
                h.action = "event".into();
            }
            h.title = truncate_chars(h.title.trim(), 160);
            h.detail = truncate_chars(h.detail.trim(), 400);
            out.push(h);
        }
        if out.len() > MAX_HISTORY {
            let cut = out.len() - MAX_HISTORY;
            out.drain(0..cut);
        }
        data.history = out;
    }

    // --- quadros (canvas) ---
    {
        if data.canvases.len() > MAX_BOARDS {
            data.canvases.truncate(MAX_BOARDS);
        }
        let mut seen_boards: Vec<u64> = Vec::new();
        let mut next_board = data
            .canvases
            .iter()
            .map(|b| b.id)
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        let mut seen_nodes: Vec<u64> = Vec::new();
        let mut next_node = data
            .canvases
            .iter()
            .flat_map(|b| b.nodes.iter().map(|n| n.id))
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        let mut seen_edges: Vec<u64> = Vec::new();
        let mut next_edge = data
            .canvases
            .iter()
            .flat_map(|b| b.edges.iter().map(|e| e.id))
            .max()
            .unwrap_or(0)
            .saturating_add(1)
            .max(1);
        for b in data.canvases.iter_mut() {
            if b.id == 0 || seen_boards.contains(&b.id) {
                b.id = next_board;
                next_board = next_board.saturating_add(1);
                reassigned += 1;
            }
            seen_boards.push(b.id);
            b.name = truncate_chars(&collapse_ws(&b.name), 60);
            if b.name.is_empty() {
                b.name = "Quadro".into();
            }
            if b.updated_at == 0 {
                b.updated_at = b.created_at;
            }
            if b.nodes.len() > MAX_NODES_PER_BOARD {
                b.nodes.truncate(MAX_NODES_PER_BOARD);
            }
            let mut board_node_ids: Vec<u64> = Vec::new();
            for n in b.nodes.iter_mut() {
                if n.id == 0 || board_node_ids.contains(&n.id) || seen_nodes.contains(&n.id) {
                    n.id = next_node;
                    next_node = next_node.saturating_add(1);
                    reassigned += 1;
                }
                seen_nodes.push(n.id);
                board_node_ids.push(n.id);
                if !n.x.is_finite() {
                    n.x = 0.0;
                }
                if !n.y.is_finite() {
                    n.y = 0.0;
                }
                n.x = n.x.clamp(-100_000.0, 100_000.0);
                n.y = n.y.clamp(-100_000.0, 100_000.0);
                if !n.w.is_finite() || n.w < 60.0 {
                    n.w = 200.0;
                }
                if !n.h.is_finite() || n.h < 40.0 {
                    n.h = 110.0;
                }
                n.w = n.w.clamp(60.0, 1600.0);
                n.h = n.h.clamp(40.0, 1600.0);
                n.text = truncate_chars(&n.text, 8000);
                n.color = normalize_color(&n.color);
            }
            let mut kept: Vec<CanvasEdge> = Vec::new();
            for mut e in std::mem::take(&mut b.edges) {
                if e.id == 0 || seen_edges.contains(&e.id) || kept.iter().any(|k| k.id == e.id) {
                    e.id = next_edge;
                    next_edge = next_edge.saturating_add(1);
                    reassigned += 1;
                }
                seen_edges.push(e.id);
                if e.from == e.to
                    || !board_node_ids.contains(&e.from)
                    || !board_node_ids.contains(&e.to)
                {
                    continue;
                }
                e.label = truncate_chars(e.label.trim(), 80);
                e.color = normalize_color(&e.color);
                kept.push(e);
            }
            if kept.len() > MAX_EDGES_PER_BOARD {
                kept.truncate(MAX_EDGES_PER_BOARD);
            }
            b.edges = kept;
        }
    }

    data.schema = SCHEMA;
    data.fix_next_ids();
    reassigned
}

impl Store {
    pub fn open(dir: &Path) -> Result<Store, String> {
        fs::create_dir_all(dir)
            .map_err(|e| format!("não foi possível preparar a pasta de dados: {e}"))?;
        let main = dir.join(STORE_FILE);
        let bak = dir.join(BAK_FILE);

        let mut recovered = false;
        let mut load_note: Option<String> = None;
        let mut data: Option<StoreData> = None;

        if main.exists() {
            match read_data(&main) {
                Ok(d) => data = Some(d),
                Err(e) => {
                    let corrupt = dir.join(format!("noel_store.corrupt-{}.json", now_ms()));
                    let _ = fs::rename(&main, &corrupt);
                    load_note = Some(format!("dados principais inválidos ({e}); cópia isolada"));
                }
            }
        }
        if data.is_none() && bak.exists() {
            match read_data(&bak) {
                Ok(d) => {
                    data = Some(d);
                    recovered = true;
                }
                Err(e) => {
                    load_note = Some(format!("backup inválido ({e})"));
                }
            }
        }

        let store = Store {
            dir: dir.to_path_buf(),
            data: data.unwrap_or_default(),
            recovered,
            load_note,
        };
        // Persiste já (primeiro uso ou promoção do backup) para garantir estado em disco.
        if !main.exists() {
            store.save()?;
        }
        Ok(store)
    }

    pub fn save(&self) -> Result<(), String> {
        let bytes = serde_json::to_vec(&self.data).map_err(|e| format!("serialização: {e}"))?;
        let main = self.dir.join(STORE_FILE);
        let tmp = self.dir.join(TMP_FILE);
        let bak = self.dir.join(BAK_FILE);
        {
            let mut f = fs::File::create(&tmp).map_err(|e| format!("criar temporário: {e}"))?;
            f.write_all(&bytes)
                .map_err(|e| format!("gravar temporário: {e}"))?;
            f.sync_all()
                .map_err(|e| format!("sincronizar temporário: {e}"))?;
        }
        if main.exists() {
            let _ = fs::copy(&main, &bak);
        }
        fs::rename(&tmp, &main).map_err(|e| format!("substituir armazenamento: {e}"))?;
        Ok(())
    }

    pub fn activity_at(&self, day: i32) -> DayActivity {
        self.data
            .activity
            .get(&day_key(day))
            .copied()
            .unwrap_or_default()
    }

    /// Muta a atividade do dia e remove a entrada se ela zerar.
    pub fn bump<F: FnOnce(&mut DayActivity)>(&mut self, day: i32, f: F) {
        let key = day_key(day);
        let mut a = self.data.activity.get(&key).copied().unwrap_or_default();
        f(&mut a);
        let a = a.clamped();
        if a.is_zero() {
            self.data.activity.remove(&key);
        } else {
            self.data.activity.insert(key, a);
        }
    }

    pub fn alloc_note_id(&mut self) -> u64 {
        let mut id = self.data.next_note_id.max(1);
        while self.data.notes.iter().any(|n| n.id == id) {
            id = id.saturating_add(1);
        }
        self.data.next_note_id = id.saturating_add(1);
        id
    }

    pub fn alloc_task_id(&mut self) -> u64 {
        let mut id = self.data.next_task_id.max(1);
        while self.data.tasks.iter().any(|t| t.id == id) {
            id = id.saturating_add(1);
        }
        self.data.next_task_id = id.saturating_add(1);
        id
    }

    pub fn alloc_deck_id(&mut self) -> u64 {
        let mut id = self.data.next_deck_id.max(1);
        while self.data.study_decks.iter().any(|d| d.id == id) {
            id = id.saturating_add(1);
        }
        self.data.next_deck_id = id.saturating_add(1);
        id
    }

    pub fn alloc_card_id(&mut self) -> u64 {
        let mut id = self.data.next_card_id.max(1);
        while self
            .data
            .study_decks
            .iter()
            .any(|d| d.cards.iter().any(|c| c.id == id))
        {
            id = id.saturating_add(1);
        }
        self.data.next_card_id = id.saturating_add(1);
        id
    }

    pub fn alloc_board_id(&mut self) -> u64 {
        let mut id = self.data.next_board_id.max(1);
        while self.data.canvases.iter().any(|b| b.id == id) {
            id = id.saturating_add(1);
        }
        self.data.next_board_id = id.saturating_add(1);
        id
    }

    pub fn alloc_node_id(&mut self) -> u64 {
        let mut id = self.data.next_node_id.max(1);
        while self
            .data
            .canvases
            .iter()
            .any(|b| b.nodes.iter().any(|n| n.id == id))
        {
            id = id.saturating_add(1);
        }
        self.data.next_node_id = id.saturating_add(1);
        id
    }

    pub fn alloc_edge_id(&mut self) -> u64 {
        let mut id = self.data.next_edge_id.max(1);
        while self
            .data
            .canvases
            .iter()
            .any(|b| b.edges.iter().any(|e| e.id == id))
        {
            id = id.saturating_add(1);
        }
        self.data.next_edge_id = id.saturating_add(1);
        id
    }

    pub fn alloc_history_id(&mut self) -> u64 {
        let mut id = self.data.next_history_id.max(1);
        while self.data.history.iter().any(|h| h.id == id) {
            id = id.saturating_add(1);
        }
        self.data.next_history_id = id.saturating_add(1);
        id
    }

    pub fn export_json(&self, now: i64, today: i32) -> (String, String) {
        let file = ExportFile {
            app: "Noel Notes",
            format: SCHEMA,
            exported_at: now,
            data: &self.data,
        };
        let json = serde_json::to_string_pretty(&file)
            .unwrap_or_else(|_| "{\"app\":\"Noel Notes\",\"format\":1}".to_string());
        let (y, m, d) = civil_from_days(today);
        let filename = format!("noel-notes-backup-{y:04}{m:02}{d:02}.json");
        (json, filename)
    }

    /// Substitui os dados atuais por um backup validado. O estado anterior vira `pre-import`.
    pub fn import_backup(&mut self, text: &str, now: i64) -> Result<ImportSummary, String> {
        let _ = now;
        if text.len() > MAX_IMPORT_BYTES {
            return Err("arquivo de backup grande demais".into());
        }
        let value: serde_json::Value =
            serde_json::from_str(text).map_err(|e| format!("JSON inválido: {e}"))?;
        let data_val = match value.get("data") {
            Some(d) if d.is_object() => d.clone(),
            _ => value.clone(),
        };
        let schema_val = data_val.get("schema").and_then(|v| v.as_u64());
        match schema_val {
            None => return Err("isto não parece um backup do Noel Notes".into()),
            Some(v) if v > SCHEMA as u64 => {
                return Err(format!(
                    "backup feito em versão mais nova (formato {v}); atualize o app"
                ))
            }
            Some(v) if v != SCHEMA as u64 => {
                return Err(format!("formato de backup {v} não suportado"))
            }
            _ => {}
        }
        let mut data: StoreData = serde_json::from_value(data_val)
            .map_err(|e| format!("backup incompatível: {e}"))?;
        let extra_items = data.study_decks.len()
            + data
                .study_decks
                .iter()
                .map(|d| d.cards.len())
                .sum::<usize>()
            + data.canvases.len()
            + data.history.len();
        if data.notes.len() + data.tasks.len() + extra_items > MAX_ITEMS {
            return Err("backup grande demais".into());
        }
        let reassigned = normalize_data(&mut data);
        let summary = ImportSummary {
            notes: data.notes.len(),
            tasks: data.tasks.len(),
            activity_days: data.activity.len(),
            reassigned_ids: reassigned,
        };
        // Snapshot do estado atual antes de trocar.
        let snapshot = self.dir.join(PRE_IMPORT_FILE);
        if let Ok(bytes) = serde_json::to_vec_pretty(&self.data) {
            let _ = fs::write(&snapshot, bytes);
        }
        self.data = data;
        self.save()?;
        Ok(summary)
    }
}

/// Serializa uma nota/tarefa para devolver à UI (usado em undo e respostas).
pub fn to_json<T: Serialize>(v: &T) -> serde_json::Value {
    serde_json::to_value(v).unwrap_or(serde_json::Value::Null)
}

#[allow(dead_code)]
fn _assert_types(_: &Note, _: &Task) {}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicU32, Ordering};

    static SEQ: AtomicU32 = AtomicU32::new(0);

    pub fn tmp_dir(tag: &str) -> PathBuf {
        let n = SEQ.fetch_add(1, Ordering::SeqCst);
        let p = std::env::temp_dir().join(format!(
            "noel_core_test_{}_{}_{}",
            tag,
            std::process::id(),
            n
        ));
        let _ = fs::remove_dir_all(&p);
        fs::create_dir_all(&p).unwrap();
        p
    }

    #[test]
    fn fresh_store_creates_file() {
        let dir = tmp_dir("fresh");
        let s = Store::open(&dir).unwrap();
        assert!(dir.join(STORE_FILE).exists());
        assert!(!s.recovered);
        assert!(s.data.notes.is_empty());
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn roundtrip_through_disk() {
        let dir = tmp_dir("roundtrip");
        {
            let mut s = Store::open(&dir).unwrap();
            let new_id = s.alloc_note_id();
            s.data.notes.push(Note {
                id: new_id,
                title: "Olá".into(),
                body: "corpo".into(),
                created_at: 100,
                updated_at: 100,
                created_day: 20000,
                updated_day: 20000,
                pinned: true,
                blur: false,
                tags: vec!["Rust".into()],
                edit_counted_day: 20000,
            });
            s.bump(20000, |a| a.notes_created += 1);
            s.save().unwrap();
        }
        let s = Store::open(&dir).unwrap();
        assert_eq!(s.data.notes.len(), 1);
        assert_eq!(s.data.notes[0].title, "Olá");
        assert_eq!(s.activity_at(20000).notes_created, 1);
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn corrupt_main_recovers_from_backup() {
        let dir = tmp_dir("corrupt");
        {
            let mut s = Store::open(&dir).unwrap();
            s.data.notes.push(Note {
                id: 1,
                title: "Boa".into(),
                body: String::new(),
                created_at: 1,
                updated_at: 1,
                created_day: 0,
                updated_day: 0,
                pinned: false,
                blur: false,
                tags: vec![],
                edit_counted_day: 0,
            });
            s.save().unwrap();
            s.data.notes[0].title = "Boa 2".into();
            s.save().unwrap(); // gera .bak com "Boa"
        }
        fs::write(dir.join(STORE_FILE), b"{ isto nao e json").unwrap();
        let s = Store::open(&dir).unwrap();
        assert!(s.recovered);
        assert_eq!(s.data.notes[0].title, "Boa");
        assert!(dir.join(STORE_FILE).exists());
        // cópia corrompida foi isolada
        let has_corrupt = fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .any(|e| e.file_name().to_string_lossy().starts_with("noel_store.corrupt-"));
        assert!(has_corrupt);
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn corrupt_main_without_backup_starts_fresh_with_note() {
        let dir = tmp_dir("corrupt2");
        fs::write(dir.join(STORE_FILE), b"lixo").unwrap();
        let s = Store::open(&dir).unwrap();
        assert!(s.data.notes.is_empty());
        assert!(s.load_note.is_some());
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn normalize_fixes_ids_and_cleans() {
        let mut d = StoreData::default();
        d.schema = 1;
        d.next_note_id = 1;
        d.next_task_id = 1;
        d.notes.push(Note {
            id: 0,
            title: "a".into(),
            body: String::new(),
            created_at: 1,
            updated_at: 0,
            created_day: 999_999,
            updated_day: 999_999,
            pinned: false,
            blur: false,
            tags: vec!["#x".into(), "X".into()],
            edit_counted_day: 999_999,
        });
        d.notes.push(Note {
            id: 0,
            title: "b".into(),
            body: String::new(),
            created_at: 1,
            updated_at: 0,
            created_day: 1,
            updated_day: 1,
            pinned: false,
            blur: false,
            tags: vec![],
            edit_counted_day: 1,
        });
        d.tasks.push(Task {
            id: 5,
            title: "  t  ".into(),
            details: String::new(),
            done: true,
            priority: 9,
            due_day: Some(999_999),
            created_at: 1,
            updated_at: 2,
            created_day: 1,
            updated_day: 2,
            completed_at: None,
            completed_day: None,
        });
        let re = normalize_data(&mut d);
        assert_eq!(re, 2);
        assert_ne!(d.notes[0].id, d.notes[1].id);
        assert_eq!(d.notes[0].tags, vec!["x"]);
        assert_eq!(d.notes[0].created_day, 0);
        assert_eq!(d.notes[0].edit_counted_day, 0);
        assert_eq!(d.tasks[0].priority, 2);
        assert_eq!(d.tasks[0].due_day, None);
        assert_eq!(d.tasks[0].completed_at, Some(2));
        assert_eq!(d.tasks[0].title, "t");
        assert!(d.next_note_id > d.notes.iter().map(|n| n.id).max().unwrap());
        assert!(d.next_task_id > 5);
    }
}
