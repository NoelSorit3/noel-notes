//! DNS: montagem da consulta e leitura da resposta (RFC 1035), com compressão de nomes.
//! A casca Java só transporta os bytes (UDP/TCP); o protocolo inteiro vive aqui.

use std::net::IpAddr;

pub const DNS_TYPES: &[(&str, u16)] = &[
    ("A", 1),
    ("AAAA", 28),
    ("CNAME", 5),
    ("MX", 15),
    ("TXT", 16),
    ("NS", 2),
    ("PTR", 12),
    ("SOA", 6),
    ("SRV", 33),
];

pub fn type_from_name(raw: &str) -> Result<(&'static str, u16), String> {
    let up = raw.trim().to_ascii_uppercase();
    for (name, code) in DNS_TYPES {
        if *name == up {
            return Ok((name, *code));
        }
    }
    if up.is_empty() {
        return Err("informe o tipo de registro (A, AAAA, MX, TXT…)".into());
    }
    Err(format!("tipo de registro não suportado: {raw}"))
}

pub fn type_name(code: u16) -> String {
    for (name, c) in DNS_TYPES {
        if *c == code {
            return (*name).to_string();
        }
    }
    format!("TYPE{code}")
}

fn rcode_info(code: u8) -> (&'static str, &'static str) {
    match code {
        0 => ("NOERROR", "consulta respondida"),
        1 => ("FORMERR", "o servidor não entendeu a consulta"),
        2 => ("SERVFAIL", "o servidor falhou ao resolver"),
        3 => ("NXDOMAIN", "domínio não existe"),
        4 => ("NOTIMP", "tipo de consulta não suportado pelo servidor"),
        5 => ("REFUSED", "o servidor recusou a consulta"),
        _ => ("RCODE", "resposta com erro"),
    }
}

/// Limpa o que o usuário digitou: aceita URL colada, caixa alta, ponto final, IPv6 entre colchetes.
pub fn normalize_host(raw: &str) -> Result<String, String> {
    let mut s = raw.trim().to_lowercase();
    if s.is_empty() {
        return Err("informe um domínio ou endereço IP".into());
    }
    if let Some(pos) = s.find("://") {
        s = s[pos + 3..].to_string();
    }
    if let Some(pos) = s.find(|c: char| c == '/' || c == '?' || c == '#') {
        s.truncate(pos);
    }
    let s = s.trim().trim_end_matches('.').to_string();
    if s.is_empty() {
        return Err("informe um domínio ou endereço IP".into());
    }
    let unwrapped = if s.starts_with('[') && s.ends_with(']') && s.len() > 2 {
        &s[1..s.len() - 1]
    } else {
        s.as_str()
    };
    if let Ok(ip) = unwrapped.parse::<IpAddr>() {
        return Ok(ip.to_string());
    }
    if s.starts_with('[') || s.ends_with(']') {
        return Err("endereço IPv6 inválido".into());
    }
    if !s.is_ascii() {
        return Err("domínio com acento: use a forma ASCII/punycode (xn--…)".into());
    }
    if s.len() > 253 {
        return Err("domínio longo demais (máx. 253 caracteres)".into());
    }
    for label in s.split('.') {
        if label.is_empty() {
            return Err("domínio inválido: ponto repetido".into());
        }
        if label.len() > 63 {
            return Err("domínio inválido: rótulo com mais de 63 caracteres".into());
        }
        let b = label.as_bytes();
        if b[0] == b'-' || b[b.len() - 1] == b'-' {
            return Err(format!(
                "domínio inválido: rótulo começa ou termina com hífen ({label})"
            ));
        }
        if !b
            .iter()
            .all(|c| c.is_ascii_alphanumeric() || *c == b'-' || *c == b'_')
        {
            return Err(format!(
                "domínio inválido: use letras, números, hífen e _ ({label})"
            ));
        }
    }
    if s.chars().all(|c| c.is_ascii_digit() || c == '.') {
        return Err("endereço IP inválido".into());
    }
    Ok(s)
}

/// Nome reverso para PTR: 1.1.1.1 → 1.1.1.1.in-addr.arpa; IPv6 → nibbles invertidos + ip6.arpa.
pub fn reverse_name(ip: IpAddr) -> String {
    match ip {
        IpAddr::V4(v4) => {
            let o = v4.octets();
            format!("{}.{}.{}.{}.in-addr.arpa", o[3], o[2], o[1], o[0])
        }
        IpAddr::V6(v6) => {
            let mut parts: Vec<String> = Vec::with_capacity(32);
            for byte in v6.octets().iter().rev() {
                parts.push(format!("{:x}", byte & 0x0F));
                parts.push(format!("{:x}", byte >> 4));
            }
            format!("{}.ip6.arpa", parts.join("."))
        }
    }
}

pub fn hex_encode(bytes: &[u8]) -> String {
    const DIGITS: &[u8; 16] = b"0123456789abcdef";
    let mut s = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        s.push(DIGITS[(b >> 4) as usize] as char);
        s.push(DIGITS[(b & 0x0F) as usize] as char);
    }
    s
}

pub fn hex_decode(text: &str, max_bytes: usize) -> Result<Vec<u8>, String> {
    let t = text.trim();
    let bytes = t.as_bytes();
    if bytes.len() % 2 != 0 {
        return Err("pacote hex com quantidade ímpar de dígitos".into());
    }
    if bytes.len() / 2 > max_bytes {
        return Err("pacote grande demais".into());
    }
    let val = |c: u8| -> Result<u8, String> {
        match c {
            b'0'..=b'9' => Ok(c - b'0'),
            b'a'..=b'f' => Ok(c - b'a' + 10),
            b'A'..=b'F' => Ok(c - b'A' + 10),
            _ => Err("pacote hex inválido".into()),
        }
    };
    let mut out = Vec::with_capacity(bytes.len() / 2);
    let mut i = 0;
    while i + 1 < bytes.len() {
        out.push((val(bytes[i])? << 4) | val(bytes[i + 1])?);
        i += 2;
    }
    Ok(out)
}

/// Monta uma consulta recursiva (RD=1). `edns=true` anexa um OPT de 1232 bytes para reduzir
/// respostas truncadas; se o servidor não suportar, ele ainda responde sem o registro.
pub fn encode_query(id: u16, qname: &str, qtype: u16, edns: bool) -> Result<Vec<u8>, String> {
    let name = qname.trim().trim_end_matches('.');
    if name.is_empty() {
        return Err("nome de consulta vazio".into());
    }
    let mut out: Vec<u8> = Vec::with_capacity(64 + name.len());
    out.extend_from_slice(&id.to_be_bytes());
    out.extend_from_slice(&[0x01, 0x00]); // RD
    out.extend_from_slice(&1u16.to_be_bytes()); // QDCOUNT
    out.extend_from_slice(&0u16.to_be_bytes()); // ANCOUNT
    out.extend_from_slice(&0u16.to_be_bytes()); // NSCOUNT
    out.extend_from_slice(&(if edns { 1u16 } else { 0u16 }).to_be_bytes()); // ARCOUNT
    for label in name.split('.') {
        let b = label.as_bytes();
        if b.is_empty() || b.len() > 63 {
            return Err("rótulo inválido na consulta".into());
        }
        out.push(b.len() as u8);
        out.extend_from_slice(b);
    }
    out.push(0);
    out.extend_from_slice(&qtype.to_be_bytes());
    out.extend_from_slice(&1u16.to_be_bytes()); // IN
    if edns {
        out.push(0); // raiz
        out.extend_from_slice(&41u16.to_be_bytes()); // OPT
        out.extend_from_slice(&1232u16.to_be_bytes()); // payload
        out.extend_from_slice(&[0, 0, 0, 0]); // TTL estendido
        out.extend_from_slice(&0u16.to_be_bytes()); // RDLEN
    }
    Ok(out)
}

/// Lê um nome do pacote, seguindo ponteiros de compressão com limite de saltos.
/// Devolve o nome e o offset logo após o campo no fluxo original.
pub fn decode_name(pkt: &[u8], start: usize) -> Result<(String, usize), String> {
    let mut labels: Vec<String> = Vec::new();
    let mut pos = start;
    let mut end: Option<usize> = None;
    let mut jumps = 0usize;
    let mut total = 0usize;
    loop {
        if pos >= pkt.len() {
            return Err("nome truncado no pacote DNS".into());
        }
        let b = pkt[pos];
        if b == 0 {
            if end.is_none() {
                end = Some(pos + 1);
            }
            break;
        }
        if b & 0xC0 == 0x00 {
            let len = b as usize;
            let from = pos + 1;
            let to = from + len;
            if to > pkt.len() {
                return Err("rótulo truncado no pacote DNS".into());
            }
            total += len + 1;
            if total > 255 {
                return Err("nome longo demais no pacote DNS".into());
            }
            let mut lab = String::with_capacity(len);
            for &c in &pkt[from..to] {
                if (0x21..=0x7E).contains(&c) {
                    lab.push(c as char);
                } else if c == b' ' {
                    lab.push(' ');
                } else {
                    lab.push('?');
                }
            }
            labels.push(lab);
            pos = to;
        } else if b & 0xC0 == 0xC0 {
            if pos + 1 >= pkt.len() {
                return Err("ponteiro de compressão truncado no pacote DNS".into());
            }
            let ptr = (((b & 0x3F) as usize) << 8) | pkt[pos + 1] as usize;
            if ptr >= pkt.len() {
                return Err("ponteiro de compressão fora do pacote DNS".into());
            }
            jumps += 1;
            if jumps > 32 {
                return Err("ponteiro de compressão em laço no pacote DNS".into());
            }
            if end.is_none() {
                end = Some(pos + 2);
            }
            pos = ptr;
        } else {
            return Err("rótulo com bits reservados inválidos no pacote DNS".into());
        }
    }
    Ok((labels.join("."), end.unwrap_or(start + 1)))
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DnsAnswer {
    pub name: String,
    pub rtype: String,
    pub ttl: u32,
    pub value: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DnsResponse {
    pub id: u16,
    pub rcode: u8,
    pub status: &'static str,
    pub status_text: &'static str,
    pub truncated: bool,
    pub answers: Vec<DnsAnswer>,
}

fn format_rdata(pkt: &[u8], rtype: u16, start: usize, rdlen: usize) -> Result<String, String> {
    let end = start + rdlen;
    match rtype {
        1 => {
            if rdlen != 4 {
                return Err("registro A com tamanho inválido".into());
            }
            Ok(format!(
                "{}.{}.{}.{}",
                pkt[start],
                pkt[start + 1],
                pkt[start + 2],
                pkt[start + 3]
            ))
        }
        28 => {
            if rdlen != 16 {
                return Err("registro AAAA com tamanho inválido".into());
            }
            let mut b = [0u8; 16];
            b.copy_from_slice(&pkt[start..end]);
            Ok(std::net::Ipv6Addr::from(b).to_string())
        }
        2 | 5 | 12 => {
            let (name, _) = decode_name(pkt, start)?;
            Ok(if name.is_empty() { ".".into() } else { name })
        }
        15 => {
            if rdlen < 3 {
                return Err("registro MX inválido".into());
            }
            let pref = u16::from_be_bytes([pkt[start], pkt[start + 1]]);
            let (name, _) = decode_name(pkt, start + 2)?;
            Ok(format!(
                "{pref} {}",
                if name.is_empty() { ".".into() } else { name }
            ))
        }
        16 => {
            let mut out = String::new();
            let mut p = start;
            while p < end {
                let l = pkt[p] as usize;
                p += 1;
                let stop = (p + l).min(end);
                for &c in &pkt[p..stop] {
                    if (0x20..=0x7E).contains(&c) {
                        out.push(c as char);
                    } else if c == b'\t' || c == b'\n' || c == b'\r' {
                        out.push(' ');
                    } else {
                        out.push('?');
                    }
                }
                p = stop;
            }
            Ok(out.trim().to_string())
        }
        6 => {
            let (mname, p1) = decode_name(pkt, start)?;
            let (rname, p2) = decode_name(pkt, p1)?;
            if p2 + 20 > end || p2 + 20 > pkt.len() {
                return Err("registro SOA truncado".into());
            }
            let u = |o: usize| u32::from_be_bytes([pkt[o], pkt[o + 1], pkt[o + 2], pkt[o + 3]]);
            Ok(format!(
                "{} {} {} {} {} {} {}",
                if mname.is_empty() { ".".into() } else { mname },
                if rname.is_empty() { ".".into() } else { rname },
                u(p2),
                u(p2 + 4),
                u(p2 + 8),
                u(p2 + 12),
                u(p2 + 16)
            ))
        }
        33 => {
            if rdlen < 7 {
                return Err("registro SRV inválido".into());
            }
            let prio = u16::from_be_bytes([pkt[start], pkt[start + 1]]);
            let weight = u16::from_be_bytes([pkt[start + 2], pkt[start + 3]]);
            let port = u16::from_be_bytes([pkt[start + 4], pkt[start + 5]]);
            let (target, _) = decode_name(pkt, start + 6)?;
            Ok(format!("{prio} {weight} {port} {target}"))
        }
        _ => {
            let n = rdlen.min(64);
            let mut s = hex_encode(&pkt[start..start + n]);
            if rdlen > n {
                s.push('…');
            }
            Ok(s)
        }
    }
}

/// Lê um pacote de resposta. Rejeita pacote que não seja resposta ou com id diferente.
pub fn parse_response(pkt: &[u8], expect_id: u16) -> Result<DnsResponse, String> {
    if pkt.len() < 12 {
        return Err("pacote DNS curto demais".into());
    }
    let id = u16::from_be_bytes([pkt[0], pkt[1]]);
    let flags = u16::from_be_bytes([pkt[2], pkt[3]]);
    if flags & 0x8000 == 0 {
        return Err("pacote recebido não é uma resposta DNS".into());
    }
    if id != expect_id {
        return Err("resposta DNS com identificador diferente da consulta".into());
    }
    let truncated = flags & 0x0200 != 0;
    let rcode = (flags & 0x000F) as u8;
    let qd = u16::from_be_bytes([pkt[4], pkt[5]]) as usize;
    let an = u16::from_be_bytes([pkt[6], pkt[7]]) as usize;
    let mut pos = 12usize;
    for _ in 0..qd {
        let (_, p) = decode_name(pkt, pos)?;
        pos = p + 4;
        if pos > pkt.len() {
            return Err("pergunta truncada no pacote DNS".into());
        }
    }
    let mut answers: Vec<DnsAnswer> = Vec::with_capacity(an.min(64));
    for _ in 0..an {
        let (name, p) = decode_name(pkt, pos)?;
        pos = p;
        if pos + 10 > pkt.len() {
            return Err("registro truncado no pacote DNS".into());
        }
        let rtype = u16::from_be_bytes([pkt[pos], pkt[pos + 1]]);
        let ttl = u32::from_be_bytes([pkt[pos + 4], pkt[pos + 5], pkt[pos + 6], pkt[pos + 7]]);
        let rdlen = u16::from_be_bytes([pkt[pos + 8], pkt[pos + 9]]) as usize;
        let start = pos + 10;
        let end = start + rdlen;
        if end > pkt.len() {
            return Err("registro truncado no pacote DNS".into());
        }
        let value = format_rdata(pkt, rtype, start, rdlen)?;
        answers.push(DnsAnswer {
            name: if name.is_empty() { ".".into() } else { name },
            rtype: type_name(rtype),
            ttl,
            value,
        });
        pos = end;
    }
    let (status, status_text) = rcode_info(rcode);
    Ok(DnsResponse {
        id,
        rcode,
        status,
        status_text,
        truncated,
        answers,
    })
}

/// Consulta pronta para envio pela casca Java.
pub struct BuiltQuery {
    pub id: u16,
    pub host: String,
    pub qname: String,
    pub rtype: &'static str,
    pub qtype: u16,
    pub auto_ptr: bool,
    pub edns: bool,
    pub hex: String,
}

/// Normaliza host e tipo. IP literal força PTR automático (o tipo escolhido é ignorado).
pub fn build_query(host_raw: &str, type_raw: &str, id: u16) -> Result<BuiltQuery, String> {
    let host = normalize_host(host_raw)?;
    let (qname, rtype, qtype, auto_ptr) = if let Ok(ip) = host.parse::<IpAddr>() {
        (reverse_name(ip), "PTR", 12u16, true)
    } else {
        let (name, code) = type_from_name(type_raw)?;
        if code == 12 {
            return Err("PTR precisa de um endereço IP (ex.: 8.8.8.8)".into());
        }
        (host.clone(), name, code, false)
    };
    let edns = true;
    let bytes = encode_query(id, &qname, qtype, edns)?;
    Ok(BuiltQuery {
        id,
        host,
        qname,
        rtype,
        qtype,
        auto_ptr,
        edns,
        hex: hex_encode(&bytes),
    })
}

/// Título e corpo prontos para salvar o resultado como nota.
pub fn note_title(host: &str, rtype: &str) -> String {
    format!("DNS · {host} · {rtype}")
}

pub fn note_body(
    host: &str,
    rtype: &str,
    server: &str,
    res: &DnsResponse,
    elapsed_ms: i64,
    when: &str,
) -> String {
    let mut out = String::new();
    out.push_str(&format!("Consulta DNS de {host} ({rtype})\n"));
    if when.is_empty() {
        out.push_str(&format!(
            "servidor {server} · {elapsed_ms} ms · {}\n",
            res.status
        ));
    } else {
        out.push_str(&format!(
            "{when} · servidor {server} · {elapsed_ms} ms · {}\n",
            res.status
        ));
    }
    out.push('\n');
    if !res.answers.is_empty() {
        for a in &res.answers {
            out.push_str(&format!(
                "{:<30} {:<6} {:>6} s  {}\n",
                a.name, a.rtype, a.ttl, a.value
            ));
        }
    } else if res.rcode == 0 {
        out.push_str(&format!(
            "Nenhum registro {rtype} encontrado para este nome.\n"
        ));
    } else {
        out.push_str(&format!("{} — {}\n", res.status, res.status_text));
    }
    while out.ends_with('\n') {
        out.pop();
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_hosts_and_urls() {
        assert_eq!(normalize_host("  https://Example.COM/abc?x=1 ").unwrap(), "example.com");
        assert_eq!(normalize_host("example.com.").unwrap(), "example.com");
        assert_eq!(normalize_host("8.8.8.8").unwrap(), "8.8.8.8");
        assert_eq!(normalize_host("[2606:4700:4700::1111]").unwrap(), "2606:4700:4700::1111");
        assert!(normalize_host("").is_err());
        assert!(normalize_host("a..b.com").is_err());
        assert!(normalize_host("exemplo.com").is_err() == false);
        assert!(normalize_host("açaí.com").is_err());
        assert!(normalize_host("999.1.1.1").is_err());
        assert!(normalize_host("-bad.com").is_err());
        assert_eq!(normalize_host("_dmarc.example.com").unwrap(), "_dmarc.example.com");
    }

    #[test]
    fn reverse_names() {
        assert_eq!(reverse_name("1.1.1.1".parse().unwrap()), "1.1.1.1.in-addr.arpa");
        let v6: IpAddr = "2001:db8::1".parse().unwrap();
        let rev = reverse_name(v6);
        assert!(rev.ends_with(".ip6.arpa"));
        assert!(rev.starts_with("1.0.0.0."));
        assert_eq!(rev.matches('.').count(), 33);
    }

    #[test]
    fn query_bytes_without_edns() {
        let q = encode_query(0x1234, "example.com", 1, false).unwrap();
        assert_eq!(
            hex_encode(&q),
            "123401000001000000000000076578616d706c6503636f6d0000010001"
        );
    }

    #[test]
    fn query_with_edns_sets_arcount_and_opt() {
        let q = encode_query(1, "a.b", 28, true).unwrap();
        assert_eq!(&q[q.len() - 11..], &[0, 0, 41, 0x04, 0xD0, 0, 0, 0, 0, 0, 0]);
        // QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=1 (OPT)
        assert_eq!(&q[4..12], &[0, 1, 0, 0, 0, 0, 0, 1]);
        assert_eq!(q[2] & 0x01, 1); // RD
    }

    fn push_name(out: &mut Vec<u8>, name: &str) {
        for l in name.split('.') {
            out.push(l.len() as u8);
            out.extend_from_slice(l.as_bytes());
        }
        out.push(0);
    }

    fn response(id: u16, rcode: u8, tc: bool, answers: &[(&str, u16, u32, Vec<u8>)]) -> Vec<u8> {
        let mut p = Vec::new();
        let flags: u16 = 0x8180 | (if tc { 0x0200 } else { 0 }) | (rcode as u16 & 0x000F);
        p.extend_from_slice(&id.to_be_bytes());
        p.extend_from_slice(&flags.to_be_bytes());
        p.extend_from_slice(&1u16.to_be_bytes()); // qd
        p.extend_from_slice(&(answers.len() as u16).to_be_bytes());
        p.extend_from_slice(&0u16.to_be_bytes());
        p.extend_from_slice(&0u16.to_be_bytes());
        push_name(&mut p, "example.com");
        p.extend_from_slice(&1u16.to_be_bytes());
        p.extend_from_slice(&1u16.to_be_bytes());
        for (name, rtype, ttl, rdata) in answers {
            push_name(&mut p, name);
            p.extend_from_slice(&rtype.to_be_bytes());
            p.extend_from_slice(&1u16.to_be_bytes());
            p.extend_from_slice(&ttl.to_be_bytes());
            p.extend_from_slice(&(rdata.len() as u16).to_be_bytes());
            p.extend_from_slice(rdata);
        }
        p
    }

    #[test]
    fn parses_a_and_cname_with_pointer() {
        // CNAME "www" → ponteiro para o nome da pergunta (offset 12)
        let mut cname_rdata = vec![3, b'w', b'w', b'w', 0xC0, 12];
        let a_rdata = vec![93, 184, 216, 34];
        let pkt = response(
            0xABCD,
            0,
            false,
            &[
                ("www.example.com", 5, 3600, std::mem::take(&mut cname_rdata)),
                ("www.example.com", 1, 300, a_rdata),
            ],
        );
        let r = parse_response(&pkt, 0xABCD).unwrap();
        assert_eq!(r.rcode, 0);
        assert_eq!(r.status, "NOERROR");
        assert!(!r.truncated);
        assert_eq!(r.answers.len(), 2);
        assert_eq!(r.answers[0].rtype, "CNAME");
        assert_eq!(r.answers[0].value, "www.example.com");
        assert_eq!(r.answers[0].ttl, 3600);
        assert_eq!(r.answers[1].rtype, "A");
        assert_eq!(r.answers[1].value, "93.184.216.34");
        assert_eq!(r.answers[1].ttl, 300);
        // id errado
        assert!(parse_response(&pkt, 0x1111).is_err());
    }

    #[test]
    fn parses_mx_txt_aaaa_soa_srv_and_nxdomain() {
        let mx_rdata = {
            let mut v = vec![0x00, 0x0A];
            push_name(&mut v, "mail.example.org");
            v
        };
        let txt_rdata = {
            let mut v = Vec::new();
            for part in ["v=spf1 ", "include:_spf.exemplo ", "~all"] {
                v.push(part.len() as u8);
                v.extend_from_slice(part.as_bytes());
            }
            v
        };
        let aaaa_rdata = "2606:4700:4700::1111".parse::<std::net::Ipv6Addr>().unwrap().octets().to_vec();
        let soa_rdata = {
            let mut v = Vec::new();
            push_name(&mut v, "ns1.example.com");
            push_name(&mut v, "hostmaster.example.com");
            for n in [2026u32, 7200, 3600, 1209600, 300] {
                v.extend_from_slice(&n.to_be_bytes());
            }
            v
        };
        let srv_rdata = {
            let mut v = vec![0, 10, 0, 5, 0x01, 0xBB];
            push_name(&mut v, "sip.example.com");
            v
        };
        let pkt = response(
            7,
            0,
            false,
            &[
                ("example.com", 15, 600, mx_rdata),
                ("example.com", 16, 120, txt_rdata),
                ("example.com", 28, 60, aaaa_rdata),
                ("example.com", 6, 900, soa_rdata),
                ("_sip._tcp.example.com", 33, 30, srv_rdata),
            ],
        );
        let r = parse_response(&pkt, 7).unwrap();
        assert_eq!(r.answers[0].value, "10 mail.example.org");
        assert_eq!(r.answers[1].value, "v=spf1 include:_spf.exemplo ~all");
        assert_eq!(r.answers[2].value, "2606:4700:4700::1111");
        assert_eq!(
            r.answers[3].value,
            "ns1.example.com hostmaster.example.com 2026 7200 3600 1209600 300"
        );
        assert_eq!(r.answers[4].value, "10 5 443 sip.example.com");

        let nx = response(8, 3, false, &[]);
        let r2 = parse_response(&nx, 8).unwrap();
        assert_eq!(r2.status, "NXDOMAIN");
        assert!(r2.answers.is_empty());
        assert_eq!(r2.status_text, "domínio não existe");

        let tc = response(9, 0, true, &[]);
        assert!(parse_response(&tc, 9).unwrap().truncated);
    }

    #[test]
    fn rejects_looping_pointers() {
        // nome em offset 12 aponta para si mesmo
        let pkt = vec![0xC0, 0x0C];
        assert!(decode_name(&pkt, 0).is_err());
    }

    #[test]
    fn build_query_auto_ptr_for_ip_literals() {
        let b = build_query("https://8.8.8.8/x", "A", 5).unwrap();
        assert!(b.auto_ptr);
        assert_eq!(b.rtype, "PTR");
        assert_eq!(b.qname, "8.8.8.8.in-addr.arpa");
        assert_eq!(b.hex.len(), (encode_query(5, &b.qname, 12, true).unwrap().len()) * 2);

        let b2 = build_query("Example.com.", "aaaa", 6).unwrap();
        assert!(!b2.auto_ptr);
        assert_eq!(b2.rtype, "AAAA");
        assert_eq!(b2.qname, "example.com");

        assert!(build_query("example.com", "PTR", 1).is_err());
        assert!(build_query("example.com", "ZZZ", 1).is_err());
        assert!(build_query("", "A", 1).is_err());
    }

    #[test]
    fn note_body_lists_answers_and_empty_states() {
        let mut rd = Vec::new();
        rd.extend_from_slice(&[1, 2, 3, 4]);
        let pkt = response(1, 0, false, &[("example.com", 1, 60, rd)]);
        let res = parse_response(&pkt, 1).unwrap();
        let title = note_title("example.com", "A");
        assert_eq!(title, "DNS · example.com · A");
        let body = note_body("example.com", "A", "1.1.1.1", &res, 23, "28 dez 2026, 14:32");
        assert!(body.contains("Consulta DNS de example.com (A)"));
        assert!(body.contains("servidor 1.1.1.1 · 23 ms · NOERROR"));
        assert!(body.contains("1.2.3.4"));
        assert!(!body.ends_with('\n'));

        let empty = parse_response(&response(2, 0, false, &[]), 2).unwrap();
        let b2 = note_body("example.com", "TXT", "1.1.1.1", &empty, 10, "");
        assert!(b2.contains("Nenhum registro TXT encontrado"));

        let nx = parse_response(&response(3, 3, false, &[]), 3).unwrap();
        let b3 = note_body("nao.existe", "A", "1.1.1.1", &nx, 10, "");
        assert!(b3.contains("NXDOMAIN — domínio não existe"));
    }
}
