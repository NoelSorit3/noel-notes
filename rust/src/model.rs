//! Modelo persistido do Noel Notes. Tudo em JSON versionado.
//! Campos novos usam `#[serde(default)]`: um backup/arquivo antigo (formato 1) continua abrindo.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub const SCHEMA: u32 = 1;

pub const MAX_HISTORY: usize = 1500;
pub const MAX_DECKS: usize = 200;
pub const MAX_CARDS_PER_DECK: usize = 2000;
pub const MAX_BOARDS: usize = 200;
pub const MAX_NODES_PER_BOARD: usize = 400;
pub const MAX_EDGES_PER_BOARD: usize = 800;

/// Cores aceitas em blocos e ligações do quadro. "" = vidro padrão.
pub const CANVAS_COLORS: &[&str] = &["", "cyan", "violet", "pink", "amber", "red", "slate"];

pub fn normalize_color(raw: &str) -> String {
    let c = raw.trim().to_ascii_lowercase();
    if CANVAS_COLORS.contains(&c.as_str()) {
        c
    } else {
        String::new()
    }
}

fn default_schema() -> u32 {
    SCHEMA
}

fn default_next_id() -> u64 {
    1
}

fn default_ease() -> u32 {
    2500
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct DayActivity {
    #[serde(default)]
    pub notes_created: u32,
    #[serde(default)]
    pub notes_edited: u32,
    #[serde(default)]
    pub tasks_created: u32,
    #[serde(default)]
    pub tasks_completed: u32,
}

impl DayActivity {
    pub fn total(&self) -> u32 {
        self.notes_created
            .saturating_add(self.notes_edited)
            .saturating_add(self.tasks_created)
            .saturating_add(self.tasks_completed)
    }

    pub fn is_zero(&self) -> bool {
        self.total() == 0
    }

    pub fn clamped(self) -> Self {
        const MAX: u32 = 1_000_000;
        Self {
            notes_created: self.notes_created.min(MAX),
            notes_edited: self.notes_edited.min(MAX),
            tasks_created: self.tasks_created.min(MAX),
            tasks_completed: self.tasks_completed.min(MAX),
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Note {
    pub id: u64,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub body: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    #[serde(default)]
    pub created_day: i32,
    #[serde(default)]
    pub updated_day: i32,
    #[serde(default)]
    pub pinned: bool,
    #[serde(default)]
    pub blur: bool,
    #[serde(default)]
    pub tags: Vec<String>,
    /// Último dia local em que uma edição desta nota contou na atividade.
    #[serde(default)]
    pub edit_counted_day: i32,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct Task {
    pub id: u64,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub details: String,
    #[serde(default)]
    pub done: bool,
    /// 0 = baixa, 1 = normal, 2 = alta.
    #[serde(default)]
    pub priority: u8,
    #[serde(default)]
    pub due_day: Option<i32>,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    #[serde(default)]
    pub created_day: i32,
    #[serde(default)]
    pub updated_day: i32,
    #[serde(default)]
    pub completed_at: Option<i64>,
    #[serde(default)]
    pub completed_day: Option<i32>,
}

// ---------------------------------------------------------------------------
// estudos (repetição espaçada)
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct StudyCard {
    pub id: u64,
    #[serde(default)]
    pub front: String,
    #[serde(default)]
    pub back: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    /// Dia local (epoch day) em que o cartão volta a ser cobrado.
    #[serde(default)]
    pub due_day: i32,
    /// Intervalo atual em dias. 0 = aprendendo (volta hoje).
    #[serde(default)]
    pub interval: u32,
    /// Facilidade em milésimos (2500 = 2,5×). Faixa 1300..=3200.
    #[serde(default = "default_ease")]
    pub ease_milli: u32,
    /// Respostas positivas consecutivas (zera ao errar).
    #[serde(default)]
    pub reps: u32,
    #[serde(default)]
    pub lapses: u32,
    /// 0 = nunca revisado.
    #[serde(default)]
    pub last_review: i64,
    /// 0 = errei, 1 = difícil, 2 = bom, 3 = fácil.
    #[serde(default)]
    pub last_grade: u8,
    #[serde(default)]
    pub suspended: bool,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct StudyDeck {
    pub id: u64,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    #[serde(default)]
    pub cards: Vec<StudyCard>,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct StudyDay {
    #[serde(default)]
    pub reviews: u32,
    #[serde(default)]
    pub again: u32,
    #[serde(default)]
    pub hard: u32,
    #[serde(default)]
    pub good: u32,
    #[serde(default)]
    pub easy: u32,
    #[serde(default)]
    pub new_cards: u32,
}

impl StudyDay {
    pub fn total(&self) -> u32 {
        self.reviews
    }

    pub fn correct(&self) -> u32 {
        self.hard
            .saturating_add(self.good)
            .saturating_add(self.easy)
            .min(self.reviews)
    }

    pub fn is_zero(&self) -> bool {
        self.reviews == 0 && self.again == 0 && self.hard == 0 && self.good == 0 && self.easy == 0 && self.new_cards == 0
    }

    pub fn clamped(self) -> Self {
        const MAX: u32 = 1_000_000;
        Self {
            reviews: self.reviews.min(MAX),
            again: self.again.min(MAX),
            hard: self.hard.min(MAX),
            good: self.good.min(MAX),
            easy: self.easy.min(MAX),
            new_cards: self.new_cards.min(MAX),
        }
    }
}

// ---------------------------------------------------------------------------
// histórico global
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct HistoryEvent {
    pub id: u64,
    #[serde(default)]
    pub at: i64,
    #[serde(default)]
    pub day: i32,
    /// note | task | dns | scan | study | canvas | app
    #[serde(default)]
    pub kind: String,
    /// created, edited, deleted, restored, duplicated, done, reopened, cleared, lookup, scan, session...
    #[serde(default)]
    pub action: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub detail: String,
    /// Id do objeto relacionado (nota, tarefa, baralho, quadro); 0 = nenhum.
    #[serde(default)]
    pub ref_id: u64,
}

// ---------------------------------------------------------------------------
// quadros (canvas estilo Obsidian)
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct CanvasNode {
    pub id: u64,
    #[serde(default)]
    pub x: f32,
    #[serde(default)]
    pub y: f32,
    #[serde(default)]
    pub w: f32,
    #[serde(default)]
    pub h: f32,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub color: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
pub struct CanvasEdge {
    pub id: u64,
    #[serde(default)]
    pub from: u64,
    #[serde(default)]
    pub to: u64,
    #[serde(default)]
    pub label: String,
    #[serde(default)]
    pub color: String,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct CanvasBoard {
    pub id: u64,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    #[serde(default)]
    pub nodes: Vec<CanvasNode>,
    #[serde(default)]
    pub edges: Vec<CanvasEdge>,
}

// ---------------------------------------------------------------------------
// raiz do armazenamento
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct StoreData {
    #[serde(default = "default_schema")]
    pub schema: u32,
    #[serde(default = "default_next_id")]
    pub next_note_id: u64,
    #[serde(default = "default_next_id")]
    pub next_task_id: u64,
    #[serde(default)]
    pub notes: Vec<Note>,
    #[serde(default)]
    pub tasks: Vec<Task>,
    #[serde(default)]
    pub activity: BTreeMap<String, DayActivity>,
    #[serde(default = "default_next_id")]
    pub next_deck_id: u64,
    #[serde(default = "default_next_id")]
    pub next_card_id: u64,
    #[serde(default = "default_next_id")]
    pub next_board_id: u64,
    #[serde(default = "default_next_id")]
    pub next_node_id: u64,
    #[serde(default = "default_next_id")]
    pub next_edge_id: u64,
    #[serde(default = "default_next_id")]
    pub next_history_id: u64,
    #[serde(default)]
    pub study_decks: Vec<StudyDeck>,
    #[serde(default)]
    pub study_log: BTreeMap<String, StudyDay>,
    #[serde(default)]
    pub history: Vec<HistoryEvent>,
    #[serde(default)]
    pub canvases: Vec<CanvasBoard>,
}

impl Default for StoreData {
    fn default() -> Self {
        Self {
            schema: SCHEMA,
            next_note_id: 1,
            next_task_id: 1,
            notes: Vec::new(),
            tasks: Vec::new(),
            activity: BTreeMap::new(),
            next_deck_id: 1,
            next_card_id: 1,
            next_board_id: 1,
            next_node_id: 1,
            next_edge_id: 1,
            next_history_id: 1,
            study_decks: Vec::new(),
            study_log: BTreeMap::new(),
            history: Vec::new(),
            canvases: Vec::new(),
        }
    }
}

impl StoreData {
    /// Recalcula todos os `next_*_id` para ficarem acima do maior id existente.
    pub fn fix_next_ids(&mut self) {
        let bump = |next: u64, max: u64| next.max(max.saturating_add(1)).max(1);
        let max_note = self.notes.iter().map(|n| n.id).max().unwrap_or(0);
        let max_task = self.tasks.iter().map(|t| t.id).max().unwrap_or(0);
        let max_deck = self.study_decks.iter().map(|d| d.id).max().unwrap_or(0);
        let max_card = self
            .study_decks
            .iter()
            .flat_map(|d| d.cards.iter().map(|c| c.id))
            .max()
            .unwrap_or(0);
        let max_board = self.canvases.iter().map(|b| b.id).max().unwrap_or(0);
        let max_node = self
            .canvases
            .iter()
            .flat_map(|b| b.nodes.iter().map(|n| n.id))
            .max()
            .unwrap_or(0);
        let max_edge = self
            .canvases
            .iter()
            .flat_map(|b| b.edges.iter().map(|e| e.id))
            .max()
            .unwrap_or(0);
        let max_hist = self.history.iter().map(|h| h.id).max().unwrap_or(0);
        self.next_note_id = bump(self.next_note_id, max_note);
        self.next_task_id = bump(self.next_task_id, max_task);
        self.next_deck_id = bump(self.next_deck_id, max_deck);
        self.next_card_id = bump(self.next_card_id, max_card);
        self.next_board_id = bump(self.next_board_id, max_board);
        self.next_node_id = bump(self.next_node_id, max_node);
        self.next_edge_id = bump(self.next_edge_id, max_edge);
        self.next_history_id = bump(self.next_history_id, max_hist);
    }
}
