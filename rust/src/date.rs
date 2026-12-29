//! Datas civis em "epoch day" (dias desde 1970-01-01), sem dependência de timezone.
//! A UI (Java) decide o dia local e o passa para o núcleo; aqui só há aritmética.

/// 1970-01-01 é quinta-feira; com semana começando no domingo, quinta = 4.
pub fn weekday_sun0(day: i32) -> i32 {
    (day + 4).rem_euclid(7)
}

pub fn is_leap(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

pub fn month_days(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

/// Algoritmo civil-from-days de Howard Hinnant (proléptico gregoriano).
pub fn days_from_civil(year: i32, month: u32, day: u32) -> i32 {
    let y = year - if month <= 2 { 1 } else { 0 };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = (y - era * 400) as u32;
    let mp = (month + 9) % 12;
    let doy = (153 * mp + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146097 + doe as i32 - 719468
}

pub fn civil_from_days(z: i32) -> (i32, u32, u32) {
    let z = z + 719468;
    let era = if z >= 0 { z } else { z - 146096 } / 146097;
    let doe = (z - era * 146097) as u32;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let y = yoe as i32 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (y + if m <= 2 { 1 } else { 0 }, m, d)
}

/// Limites aceitos para dias vindos de fora (1970-01-01 .. 2200-12-31).
pub fn valid_day(day: i32) -> bool {
    (-1..=84200).contains(&day)
}

pub fn day_key(day: i32) -> String {
    day.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn epoch_known_dates() {
        assert_eq!(days_from_civil(1970, 1, 1), 0);
        assert_eq!(weekday_sun0(0), 4); // quinta
        assert_eq!(days_from_civil(2000, 1, 1), 10957);
        assert_eq!(weekday_sun0(10957), 6); // sábado
        assert_eq!(days_from_civil(2024, 2, 29), 19782);
        assert_eq!(civil_from_days(19782), (2024, 2, 29));
        assert_eq!(weekday_sun0(19782), 4); // quinta
        assert_eq!(civil_from_days(0), (1970, 1, 1));
    }

    #[test]
    fn roundtrip_every_day_1900_2100() {
        let start = days_from_civil(1900, 1, 1);
        let end = days_from_civil(2100, 12, 31);
        for d in start..=end {
            let (y, m, dd) = civil_from_days(d);
            assert_eq!(days_from_civil(y, m, dd), d, "dia {d}");
            assert!((1..=12).contains(&m));
            assert!(dd >= 1 && dd <= month_days(y, m));
        }
    }

    #[test]
    fn month_lengths() {
        assert_eq!(month_days(2026, 2), 28);
        assert_eq!(month_days(2028, 2), 29);
        assert_eq!(month_days(2100, 2), 28);
        assert_eq!(month_days(2000, 2), 29);
        assert_eq!(month_days(2026, 12), 31);
    }
}
