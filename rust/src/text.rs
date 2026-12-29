//! Texto: dobra de acentos, tokens, tags, contagens e pré-visualização.

use crate::model::Note;

/// Minúscula + remoção de diacríticos comuns do português/espanhol.
pub fn fold_char(c: char) -> char {
    match c {
        'á' | 'à' | 'â' | 'ã' | 'ä' | 'Á' | 'À' | 'Â' | 'Ã' | 'Ä' => 'a',
        'é' | 'è' | 'ê' | 'ë' | 'É' | 'È' | 'Ê' | 'Ë' => 'e',
        'í' | 'ì' | 'î' | 'ï' | 'Í' | 'Ì' | 'Î' | 'Ï' => 'i',
        'ó' | 'ò' | 'ô' | 'õ' | 'ö' | 'Ó' | 'Ò' | 'Ô' | 'Õ' | 'Ö' => 'o',
        'ú' | 'ù' | 'û' | 'ü' | 'Ú' | 'Ù' | 'Û' | 'Ü' => 'u',
        'ç' | 'Ç' => 'c',
        'ñ' | 'Ñ' => 'n',
        'ý' | 'ÿ' | 'Ý' => 'y',
        _ => c.to_ascii_lowercase(),
    }
}

pub fn fold(s: &str) -> String {
    s.chars().map(fold_char).collect()
}

pub fn tokens(s: &str) -> Vec<String> {
    fold(s)
        .split(|c: char| !c.is_alphanumeric())
        .filter(|t| !t.is_empty())
        .map(|t| t.to_string())
        .collect()
}

/// Tokens de busca. Peças iniciadas por `#` viram filtro de tag (prefixo `#`).
pub fn query_tokens(query: &str) -> Vec<String> {
    let mut out = Vec::new();
    for raw in query.split_whitespace() {
        if let Some(rest) = raw.strip_prefix('#') {
            let t = fold(rest)
                .split(|c: char| !c.is_alphanumeric())
                .filter(|t| !t.is_empty())
                .collect::<Vec<_>>()
                .join("");
            if !t.is_empty() {
                out.push(format!("#{t}"));
            }
        } else {
            out.extend(tokens(raw));
        }
    }
    out
}

/// Corta em `max` caracteres (não bytes) e acrescenta `…` se cortou.
pub fn truncate_chars(s: &str, max: usize) -> String {
    if max == 0 {
        return String::new();
    }
    let count = s.chars().count();
    if count <= max {
        return s.to_string();
    }
    let mut out: String = s.chars().take(max.saturating_sub(1)).collect();
    out.push('…');
    out
}

pub fn collapse_ws(s: &str) -> String {
    s.split_whitespace().collect::<Vec<_>>().join(" ")
}

pub fn word_count(note: &Note) -> usize {
    note.title
        .split_whitespace()
        .chain(note.body.split_whitespace())
        .count()
}

pub fn char_count(note: &Note) -> usize {
    note.title.chars().count() + note.body.chars().count()
}

/// Título exibido: título bruto; se vazio, a primeira linha não vazia do corpo.
pub fn display_title(note: &Note) -> String {
    let t = collapse_ws(&note.title);
    if !t.is_empty() {
        return truncate_chars(&t, 90);
    }
    for line in note.body.lines() {
        let l = collapse_ws(line);
        if !l.is_empty() {
            return truncate_chars(&l, 90);
        }
    }
    "Sem título".to_string()
}

/// Prévia: corpo colapsado. Se o título está vazio, a linha usada como título sai da prévia.
pub fn preview(note: &Note) -> String {
    let title_empty = note.title.trim().is_empty();
    let text = if title_empty {
        let mut lines = note.body.lines();
        let mut rest = String::new();
        let mut skipped = false;
        for line in lines.by_ref() {
            if !skipped && line.trim().is_empty() {
                continue;
            }
            if !skipped && !line.trim().is_empty() {
                skipped = true;
                continue;
            }
            rest.push_str(line);
            rest.push('\n');
        }
        rest
    } else {
        note.body.clone()
    };
    truncate_chars(&collapse_ws(&text), 280)
}

/// Normaliza uma tag: tira `#`, controles, colapsa espaços, limita a 28 caracteres.
pub fn clean_tag(raw: &str) -> Option<String> {
    let stripped: String = raw
        .trim()
        .trim_start_matches('#')
        .chars()
        .filter(|c| !c.is_control())
        .collect();
    let collapsed = collapse_ws(&stripped);
    if collapsed.is_empty() {
        None
    } else {
        Some(truncate_chars(&collapsed, 28))
    }
}

/// Limpa lista de tags: máximo 8, sem duplicatas (ignorando caixa/acento), preserva a 1ª grafia.
pub fn sanitize_tags(raw: &[String]) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut seen: Vec<String> = Vec::new();
    for r in raw {
        if out.len() >= 8 {
            break;
        }
        if let Some(t) = clean_tag(r) {
            let f = fold(&t);
            if !seen.contains(&f) {
                seen.push(f);
                out.push(t);
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample(title: &str, body: &str) -> Note {
        Note {
            id: 1,
            title: title.into(),
            body: body.into(),
            created_at: 0,
            updated_at: 0,
            created_day: 0,
            updated_day: 0,
            pinned: false,
            blur: false,
            tags: vec![],
            edit_counted_day: 0,
        }
    }

    #[test]
    fn folding_and_tokens() {
        assert_eq!(fold("Configuração ÁGIL ção"), "configuracao agil cao");
        assert_eq!(tokens("Olá, mundo! 42"), vec!["ola", "mundo", "42"]);
        assert_eq!(query_tokens("#Estudo rust"), vec!["#estudo", "rust"]);
        assert_eq!(query_tokens("  #  "), Vec::<String>::new());
    }

    #[test]
    fn titles_and_previews() {
        let n = sample("", "\n\nPrimeira linha\nSegunda linha do corpo\nTerceira");
        assert_eq!(display_title(&n), "Primeira linha");
        assert_eq!(preview(&n), "Segunda linha do corpo Terceira");
        let n2 = sample("Título", "Um corpo   com\nespaços");
        assert_eq!(display_title(&n2), "Título");
        assert_eq!(preview(&n2), "Um corpo com espaços");
        let n3 = sample("  ", "   \n  ");
        assert_eq!(display_title(&n3), "Sem título");
        assert_eq!(preview(&n3), "");
    }

    #[test]
    fn truncation_is_char_safe() {
        let s = "açãoçãoção";
        let t = truncate_chars(s, 5);
        assert_eq!(t.chars().count(), 5);
        assert!(t.ends_with('…'));
        assert_eq!(truncate_chars("abc", 5), "abc");
    }

    #[test]
    fn tags_clean_and_dedupe() {
        let tags = sanitize_tags(&[
            " #Rust ".into(),
            "rust".into(),
            "Ideia   solta".into(),
            "".into(),
            "#".into(),
            "Ação".into(),
            "acao".into(),
        ]);
        assert_eq!(tags, vec!["Rust", "Ideia solta", "Ação"]);
    }

    #[test]
    fn counts_words_and_chars() {
        let n = sample("Duas palavras", "três palavras aqui");
        assert_eq!(word_count(&n), 5);
        assert_eq!(char_count(&n), n.title.chars().count() + n.body.chars().count());
    }
}
