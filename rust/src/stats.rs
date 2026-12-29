//! Agregações: mapa de contribuições estilo GitHub e grade mensal do calendário.

use crate::date::{civil_from_days, days_from_civil, weekday_sun0};
use crate::model::DayActivity;
use crate::store::Store;
use serde_json::{json, Value};
use std::collections::BTreeSet;

pub const HEATMAP_WEEKS: i32 = 53;

/// Faixas fixas de contribuição por dia → 5 tons (0..4).
pub fn level_for(count: u32) -> u8 {
    match count {
        0 => 0,
        1..=2 => 1,
        3..=4 => 2,
        5..=7 => 3,
        _ => 4,
    }
}

fn active_days(store: &Store) -> BTreeSet<i32> {
    let mut set = BTreeSet::new();
    for (k, a) in &store.data.activity {
        if a.total() > 0 {
            if let Ok(day) = k.parse::<i32>() {
                set.insert(day);
            }
        }
    }
    set
}

pub fn heatmap(store: &Store, today: i32) -> Value {
    let end_weekday = weekday_sun0(today);
    let grid_end = today + (6 - end_weekday);
    let grid_start = grid_end - (HEATMAP_WEEKS * 7 - 1);

    let mut weeks: Vec<Value> = Vec::with_capacity(HEATMAP_WEEKS as usize);
    for w in 0..HEATMAP_WEEKS {
        let week_start = grid_start + w * 7;
        let (wy, wm, _) = civil_from_days(week_start);
        let mut days: Vec<Value> = Vec::with_capacity(7);
        for r in 0..7 {
            let day = week_start + r;
            let future = day > today;
            let a = if future {
                DayActivity::default()
            } else {
                store.activity_at(day)
            };
            let count = if future { 0 } else { a.total() };
            days.push(json!({
                "day": day,
                "count": count,
                "nc": a.notes_created,
                "ne": a.notes_edited,
                "tc": a.tasks_created,
                "tk": a.tasks_completed,
                "level": level_for(count),
                "future": future,
            }));
        }
        weeks.push(json!({"month": wm, "year": wy, "days": days}));
    }

    // --- resumo geral (tudo que está no log de atividade) ---
    let mut total: u64 = 0;
    let mut notes_created: u64 = 0;
    let mut notes_edited: u64 = 0;
    let mut tasks_created: u64 = 0;
    let mut tasks_completed: u64 = 0;
    for a in store.data.activity.values() {
        total += a.total() as u64;
        notes_created += a.notes_created as u64;
        notes_edited += a.notes_edited as u64;
        tasks_created += a.tasks_created as u64;
        tasks_completed += a.tasks_completed as u64;
    }

    let active = active_days(store);
    let active_days = active.len() as u64;

    // melhor dia (empate → o mais recente)
    let mut best_day: Option<(i32, u32)> = None;
    for &d in &active {
        let t = store.activity_at(d).total();
        let take = match best_day {
            None => true,
            Some((bd, bc)) => t > bc || (t == bc && d > bd),
        };
        if take {
            best_day = Some((d, t));
        }
    }

    // sequência atual: conta até hoje; se hoje ainda está zerado, vale a que termina ontem
    let mut streak: u32 = 0;
    let mut cur = if active.contains(&today) {
        today
    } else {
        today - 1
    };
    while active.contains(&cur) {
        streak += 1;
        cur -= 1;
    }

    // melhor sequência histórica
    let mut best_streak: u32 = 0;
    let mut run: u32 = 0;
    let mut prev: Option<i32> = None;
    for &day in &active {
        run = if prev == Some(day - 1) { run + 1 } else { 1 };
        if run > best_streak {
            best_streak = run;
        }
        prev = Some(day);
    }

    let ta = store.activity_at(today);
    let last7: u64 = (today - 6..=today)
        .map(|d| store.activity_at(d).total() as u64)
        .sum();
    let week_start = today - weekday_sun0(today);
    let week_total: u64 = (week_start..=today)
        .map(|d| store.activity_at(d).total() as u64)
        .sum();

    let best_day_json = match best_day {
        Some((d, c)) => json!({"day": d, "count": c}),
        None => Value::Null,
    };

    json!({
        "week_count": HEATMAP_WEEKS,
        "weeks": weeks,
        "summary": {
            "total": total,
            "notes_created": notes_created,
            "notes_edited": notes_edited,
            "tasks_created": tasks_created,
            "tasks_completed": tasks_completed,
            "active_days": active_days,
            "streak": streak,
            "best_streak": best_streak,
            "best_day": best_day_json,
            "today": {
                "day": today,
                "total": ta.total(),
                "notes_created": ta.notes_created,
                "notes_edited": ta.notes_edited,
                "tasks_created": ta.tasks_created,
                "tasks_completed": ta.tasks_completed,
            },
            "last7": last7,
            "week_total": week_total,
        }
    })
}

/// Grade de 6 semanas (42 células) do mês, começando no domingo.
pub fn month(store: &Store, year: i32, month: u32, today: i32) -> Result<Value, String> {
    if !(1970..=2200).contains(&year) {
        return Err("ano fora do intervalo aceito".into());
    }
    if !(1..=12).contains(&month) {
        return Err("mês inválido".into());
    }
    let first = days_from_civil(year, month, 1);
    let lead = weekday_sun0(first);
    let start = first - lead;

    let mut cells: Vec<Value> = Vec::with_capacity(42);
    let mut month_total: u32 = 0;
    let mut month_notes: u32 = 0;
    let mut month_tasks: u32 = 0;

    for i in 0..42 {
        let day = start + i;
        let (y, m, dn) = civil_from_days(day);
        let in_month = y == year && m == month;
        let a = store.activity_at(day);
        let notes = a.notes_created + a.notes_edited;
        let tasks = a.tasks_created + a.tasks_completed;
        let due = store
            .data
            .tasks
            .iter()
            .filter(|t| !t.done && t.due_day == Some(day))
            .count() as u32;
        if in_month {
            month_total += a.total();
            month_notes += notes;
            month_tasks += tasks;
        }
        cells.push(json!({
            "day": day,
            "day_number": dn,
            "in_month": in_month,
            "is_today": day == today,
            "total": a.total(),
            "notes": notes,
            "tasks": tasks,
            "due": due,
            "nc": a.notes_created,
            "ne": a.notes_edited,
            "tc": a.tasks_created,
            "tk": a.tasks_completed,
        }));
    }

    Ok(json!({
        "year": year,
        "month": month,
        "weeks": 6,
        "first_weekday": lead,
        "cells": cells,
        "month_total": month_total,
        "month_notes": month_notes,
        "month_tasks": month_tasks,
        "today": today,
    }))
}
