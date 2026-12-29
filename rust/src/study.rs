//! Estudos: repetição espaçada (SM-2 simplificado) e resumos dos baralhos.
//!
//! Notas: 0 = Errei, 1 = Difícil, 2 = Bom, 3 = Fácil.
//! - Errei: volta hoje (intervalo 0), facilidade −0,20 (mín. 1,30), zera a sequência.
//! - Difícil: facilidade −0,15; intervalo × 1,2 (novo/em aprendizado → 1 dia).
//! - Bom: facilidade mantida; novo → 1 dia; senão intervalo × facilidade (mín. anterior + 1).
//! - Fácil: facilidade +0,15 (máx. 3,20); novo → 3 dias; senão intervalo × facilidade × 1,3.
//! Intervalo limitado a 3650 dias. Tudo em inteiros (facilidade em milésimos) para o JSON ficar exato.

use crate::model::{StoreData, StudyCard, StudyDay, StudyDeck};
use serde_json::{json, Value};

pub const GRADE_NAMES: [&str; 4] = ["again", "hard", "good", "easy"];
pub const GRADE_LABELS: [&str; 4] = ["Errei", "Difícil", "Bom", "Fácil"];

pub const EASE_MIN: u32 = 1300;
pub const EASE_DEFAULT: u32 = 2500;
pub const EASE_MAX: u32 = 3200;
pub const INTERVAL_MAX: u32 = 3650;
pub const MATURE_DAYS: u32 = 21;

pub fn card_status(c: &StudyCard) -> &'static str {
    if c.suspended {
        "suspended"
    } else if c.last_review == 0 {
        "new"
    } else if c.interval == 0 {
        "learning"
    } else if c.interval < MATURE_DAYS {
        "young"
    } else {
        "mature"
    }
}

pub fn is_due(c: &StudyCard, today: i32) -> bool {
    !c.suspended && c.due_day <= today
}

/// Aplica uma nota ao cartão. `now` = 0 serve só para pré-visualizar (use uma cópia).
pub fn apply_grade(c: &mut StudyCard, grade: u8, today: i32, now: i64) {
    let grade = grade.min(3);
    let prev = c.interval;
    let ease = if c.ease_milli == 0 {
        EASE_DEFAULT
    } else {
        c.ease_milli.clamp(EASE_MIN, EASE_MAX)
    };
    let next_interval: u32 = match grade {
        0 => {
            c.lapses = c.lapses.saturating_add(1);
            c.reps = 0;
            c.ease_milli = ease.saturating_sub(200).max(EASE_MIN);
            0
        }
        1 => {
            c.reps = c.reps.saturating_add(1);
            c.ease_milli = ease.saturating_sub(150).max(EASE_MIN);
            if prev == 0 {
                1
            } else {
                ((prev as f64) * 1.2).round().max((prev + 1) as f64).min(INTERVAL_MAX as f64) as u32
            }
        }
        2 => {
            c.reps = c.reps.saturating_add(1);
            c.ease_milli = ease;
            if prev == 0 {
                1
            } else {
                ((prev as f64) * (ease as f64 / 1000.0))
                    .round()
                    .max((prev + 1) as f64)
                    .min(INTERVAL_MAX as f64) as u32
            }
        }
        _ => {
            c.reps = c.reps.saturating_add(1);
            c.ease_milli = ease.saturating_add(150).min(EASE_MAX);
            if prev == 0 {
                3
            } else {
                ((prev as f64) * (ease as f64 / 1000.0) * 1.3)
                    .round()
                    .max((prev + 2) as f64)
                    .min(INTERVAL_MAX as f64) as u32
            }
        }
    };
    c.interval = next_interval.min(INTERVAL_MAX);
    c.due_day = ((today as i64) + c.interval as i64).clamp(-1, 84_200) as i32;
    c.last_grade = grade;
    c.last_review = now.max(0);
}

/// Próximo intervalo (dias) se o cartão receber esta nota agora.
pub fn preview(c: &StudyCard, grade: u8, today: i32) -> u32 {
    let mut copy = c.clone();
    let now = if c.last_review > 0 { c.last_review } else { 1 };
    apply_grade(&mut copy, grade, today, now);
    copy.interval
}

pub fn grade_label(grade: u8) -> &'static str {
    GRADE_LABELS[grade.min(3) as usize]
}

pub fn card_json(c: &StudyCard, today: i32) -> Value {
    let suffix = |g: u8| -> String {
        let d = preview(c, g, today);
        if d == 1 {
            "1 dia".to_string()
        } else {
            format!("{d} dias")
        }
    };
    json!({
        "id": c.id,
        "front": c.front,
        "back": c.back,
        "due_day": c.due_day,
        "interval": c.interval,
        "ease": c.ease_milli,
        "reps": c.reps,
        "lapses": c.lapses,
        "last_review": c.last_review,
        "last_grade": c.last_grade,
        "suspended": c.suspended,
        "status": card_status(c),
        "is_new": c.last_review == 0,
        "due": is_due(c, today),
        "due_in": c.due_day as i64 - today as i64,
        "next": {
            "again": preview(c, 0, today),
            "hard": preview(c, 1, today),
            "good": preview(c, 2, today),
            "easy": preview(c, 3, today),
        },
        "next_label": {
            "again": "hoje",
            "hard": suffix(1),
            "good": suffix(2),
            "easy": suffix(3),
        }
    })
}

#[derive(Default, Clone, Copy)]
pub struct Counts {
    pub total: u32,
    pub new: u32,
    pub learning: u32,
    pub young: u32,
    pub mature: u32,
    pub suspended: u32,
    pub due: u32,
    pub due_new: u32,
    pub due_learn: u32,
    pub due_review: u32,
}

impl Counts {
    pub fn to_json(&self) -> Value {
        json!({
            "total": self.total,
            "new": self.new,
            "learning": self.learning,
            "young": self.young,
            "mature": self.mature,
            "suspended": self.suspended,
            "due": self.due,
            "due_new": self.due_new,
            "due_learn": self.due_learn,
            "due_review": self.due_review,
        })
    }
}

pub fn counts(deck: &StudyDeck, today: i32) -> Counts {
    let mut c = Counts::default();
    for card in &deck.cards {
        c.total += 1;
        if card.suspended {
            c.suspended += 1;
            continue;
        }
        let due_now = card.due_day <= today;
        match card_status(card) {
            "new" => {
                c.new += 1;
                if due_now {
                    c.due_new += 1;
                    c.due += 1;
                }
            }
            "learning" => {
                c.learning += 1;
                if due_now {
                    c.due_learn += 1;
                    c.due += 1;
                }
            }
            "mature" => {
                c.mature += 1;
                if due_now {
                    c.due_review += 1;
                    c.due += 1;
                }
            }
            _ => {
                c.young += 1;
                if due_now {
                    c.due_review += 1;
                    c.due += 1;
                }
            }
        }
    }
    c
}

pub fn deck_json(deck: &StudyDeck, today: i32) -> Value {
    let c = counts(deck, today);
    json!({
        "id": deck.id,
        "name": deck.name,
        "created_at": deck.created_at,
        "updated_at": deck.updated_at,
        "cards": deck.cards.len(),
        "due": c.due,
        "counts": c.to_json(),
    })
}

pub fn day_json(day: i32, log: Option<&StudyDay>) -> Value {
    let s = log.copied().unwrap_or_default();
    json!({
        "day": day,
        "reviews": s.reviews,
        "correct": s.correct(),
        "again": s.again,
        "hard": s.hard,
        "good": s.good,
        "easy": s.easy,
        "new_cards": s.new_cards,
    })
}

fn log_for(store: &StoreData, day: i32) -> Option<&StudyDay> {
    store.study_log.get(&day.to_string())
}

pub fn streak_info(store: &StoreData, today: i32) -> (u32, u32, u32) {
    // dias estudados, sequência atual (termina hoje ou ontem) e melhor sequência
    let mut days: Vec<i32> = Vec::new();
    for (k, v) in &store.study_log {
        if v.reviews > 0 {
            if let Ok(d) = k.parse::<i32>() {
                days.push(d);
            }
        }
    }
    days.sort_unstable();
    let days_studied = days.len() as u32;

    let has = |d: i32| -> bool { log_for(store, d).map(|x| x.reviews > 0).unwrap_or(false) };
    let mut cur = if has(today) { today } else { today - 1 };
    let mut streak = 0u32;
    while has(cur) {
        streak += 1;
        cur -= 1;
    }
    let mut best = 0u32;
    let mut run = 0u32;
    let mut prev: Option<i32> = None;
    for &d in &days {
        run = if prev == Some(d - 1) { run + 1 } else { 1 };
        if run > best {
            best = run;
        }
        prev = Some(d);
    }
    (days_studied, streak, best)
}

pub fn summary(store: &StoreData, today: i32) -> Value {
    let mut agg = Counts::default();
    for d in &store.study_decks {
        let c = counts(d, today);
        agg.total += c.total;
        agg.new += c.new;
        agg.learning += c.learning;
        agg.young += c.young;
        agg.mature += c.mature;
        agg.suspended += c.suspended;
        agg.due += c.due;
        agg.due_new += c.due_new;
        agg.due_learn += c.due_learn;
        agg.due_review += c.due_review;
    }
    let today_log = log_for(store, today).copied().unwrap_or_default();
    let (days_studied, streak, best_streak) = streak_info(store, today);
    let mut week: Vec<Value> = Vec::with_capacity(7);
    for i in (0..7).rev() {
        let d = today - i;
        let lg = log_for(store, d).copied().unwrap_or_default();
        week.push(json!({"day": d, "reviews": lg.reviews, "correct": lg.correct()}));
    }
    json!({
        "decks": store.study_decks.len(),
        "cards": agg.total,
        "due": agg.due,
        "new": agg.new,
        "learning": agg.learning,
        "young": agg.young,
        "mature": agg.mature,
        "suspended": agg.suspended,
        "due_new": agg.due_new,
        "due_learn": agg.due_learn,
        "due_review": agg.due_review,
        "reviews_today": today_log.reviews,
        "correct_today": today_log.correct(),
        "again_today": today_log.again,
        "new_today": today_log.new_cards,
        "days_studied": days_studied,
        "streak": streak,
        "best_streak": best_streak,
        "week": week,
        "today": today,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn card() -> StudyCard {
        StudyCard {
            id: 1,
            front: "f".into(),
            back: "b".into(),
            created_at: 1,
            updated_at: 1,
            due_day: 100,
            interval: 0,
            ease_milli: 2500,
            reps: 0,
            lapses: 0,
            last_review: 0,
            last_grade: 0,
            suspended: false,
        }
    }

    #[test]
    fn new_card_grades() {
        let c = card();
        assert_eq!(card_status(&c), "new");
        let mut again = c.clone();
        apply_grade(&mut again, 0, 100, 1000);
        assert_eq!(again.interval, 0);
        assert_eq!(again.due_day, 100);
        assert_eq!(again.lapses, 1);
        assert_eq!(again.ease_milli, 2300);
        assert_eq!(card_status(&again), "learning");
        assert!(is_due(&again, 100));

        let mut hard = c.clone();
        apply_grade(&mut hard, 1, 100, 1000);
        assert_eq!(hard.interval, 1);
        assert_eq!(hard.due_day, 101);
        assert_eq!(hard.ease_milli, 2350);
        assert_eq!(card_status(&hard), "young");
        assert!(!is_due(&hard, 100));
        assert!(is_due(&hard, 101));

        let mut good = c.clone();
        apply_grade(&mut good, 2, 100, 1000);
        assert_eq!(good.interval, 1);
        assert_eq!(good.ease_milli, 2500);
        assert_eq!(good.last_review, 1000);
        assert_eq!(good.reps, 1);

        let mut easy = c.clone();
        apply_grade(&mut easy, 3, 100, 1000);
        assert_eq!(easy.interval, 3);
        assert_eq!(easy.ease_milli, 2650);
        assert_eq!(easy.due_day, 103);
    }

    #[test]
    fn review_progression_and_lapse() {
        let mut c = card();
        apply_grade(&mut c, 2, 100, 1000); // 1 dia
        assert_eq!(c.interval, 1);
        apply_grade(&mut c, 2, 101, 2000); // 1 × 2,5 = 2,5 → 3
        assert_eq!(c.interval, 3);
        apply_grade(&mut c, 2, 104, 3000); // 3 × 2,5 = 7,5 → 8
        assert_eq!(c.interval, 8);
        assert_eq!(c.due_day, 112);
        // difícil: 8 × 1,2 = 9,6 → 10, facilidade 2350
        apply_grade(&mut c, 1, 112, 4000);
        assert_eq!(c.interval, 10);
        assert_eq!(c.ease_milli, 2350);
        // fácil: 10 × 2,35 × 1,3 = 30,55 → 31, facilidade 2500
        apply_grade(&mut c, 3, 122, 5000);
        assert_eq!(c.interval, 31);
        assert_eq!(c.ease_milli, 2500);
        assert_eq!(card_status(&c), "mature");
        // errou: volta hoje, zera sequência, facilidade −200
        apply_grade(&mut c, 0, 153, 6000);
        assert_eq!(c.interval, 0);
        assert_eq!(c.due_day, 153);
        assert_eq!(c.reps, 0);
        assert_eq!(c.lapses, 1);
        assert_eq!(c.ease_milli, 2300);
        assert_eq!(card_status(&c), "learning");
        // reaprende com bom → 1 dia
        apply_grade(&mut c, 2, 153, 7000);
        assert_eq!(c.interval, 1);
        assert_eq!(c.due_day, 154);
    }

    #[test]
    fn ease_bounds_and_interval_cap() {
        let mut c = card();
        c.interval = 3000;
        c.ease_milli = 3100;
        c.last_review = 1;
        c.reps = 9;
        apply_grade(&mut c, 3, 100, 2000);
        assert_eq!(c.ease_milli, 3200);
        assert_eq!(c.interval, INTERVAL_MAX);
        for _ in 0..20 {
            c.interval = 1;
            apply_grade(&mut c, 0, 100, 3000);
        }
        assert_eq!(c.ease_milli, EASE_MIN);
        let mut tiny = card();
        tiny.last_review = 1;
        tiny.interval = 1;
        tiny.ease_milli = 1300;
        apply_grade(&mut tiny, 1, 100, 1000);
        assert_eq!(tiny.interval, 2); // nunca menor que anterior + 1
    }

    #[test]
    fn previews_match_apply() {
        let mut c = card();
        c.last_review = 5;
        c.interval = 4;
        c.ease_milli = 2400;
        for g in 0..=3u8 {
            let mut copy = c.clone();
            apply_grade(&mut copy, g, 100, 5);
            assert_eq!(preview(&c, g, 100), copy.interval, "nota {g}");
        }
        let j = card_json(&c, 100);
        assert_eq!(j["next"]["good"], copy_interval(&c, 2));
        assert_eq!(j["next_label"]["again"], "hoje");
        assert_eq!(j["status"], "young");
        assert_eq!(j["due"], true);
    }

    fn copy_interval(c: &StudyCard, g: u8) -> u32 {
        let mut copy = c.clone();
        apply_grade(&mut copy, g, 100, 5);
        copy.interval
    }

    #[test]
    fn counts_and_summary() {
        let mut s = StoreData::default();
        let mut d = StudyDeck {
            id: 1,
            name: "Bio".into(),
            created_at: 1,
            updated_at: 1,
            cards: vec![],
        };
        let mut a = card();
        a.id = 1;
        a.due_day = 100;
        let mut b = card();
        b.id = 2;
        b.due_day = 99;
        b.last_review = 1;
        b.interval = 30;
        let mut c = card();
        c.id = 3;
        c.due_day = 105;
        c.last_review = 1;
        c.interval = 5;
        let mut e = card();
        e.id = 4;
        e.suspended = true;
        d.cards = vec![a, b, c, e];
        s.study_decks.push(d);
        let cnt = counts(&s.study_decks[0], 100);
        assert_eq!(cnt.total, 4);
        assert_eq!(cnt.new, 1);
        assert_eq!(cnt.mature, 1);
        assert_eq!(cnt.young, 1);
        assert_eq!(cnt.suspended, 1);
        assert_eq!(cnt.due, 2);
        assert_eq!(cnt.due_new, 1);
        assert_eq!(cnt.due_review, 1);

        s.study_log.insert("99".into(), StudyDay { reviews: 5, good: 4, again: 1, ..Default::default() });
        s.study_log.insert("100".into(), StudyDay { reviews: 2, hard: 1, easy: 1, new_cards: 2, ..Default::default() });
        let sum = summary(&s, 100);
        assert_eq!(sum["reviews_today"], 2);
        assert_eq!(sum["correct_today"], 2);
        assert_eq!(sum["days_studied"], 2);
        assert_eq!(sum["streak"], 2);
        assert_eq!(sum["best_streak"], 2);
        assert_eq!(sum["week"].as_array().unwrap().len(), 7);
    }
}
