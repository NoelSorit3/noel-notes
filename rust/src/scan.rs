//! Portas: presets, parser da especificação, nomes de serviço e textos de resultado.
//! A casca Java abre os sockets TCP; a decisão de o que testar e como resumir vive aqui.

use std::collections::BTreeSet;

pub const MAX_SCAN_PORTS: usize = 1024;

/// Presets de portas. "lan" é o usado na descoberta de aparelhos da rede local.
pub const PRESETS: &[(&str, &str, &str)] = &[
    (
        "common",
        "Comuns",
        "21,22,23,25,53,80,110,143,443,445,587,993,3306,3389,5432,6379,8080,8443,9200,27017",
    ),
    ("web", "Web", "80,443,8000,8008,8080,8081,8088,8443,8888,9000,9090,9443"),
    (
        "lan",
        "Rede local",
        "22,53,80,139,443,445,554,631,1883,3389,5000,5357,5555,8008,8080,8443,9100",
    ),
    ("db", "Bancos", "1433,1521,3306,5432,6379,9042,9200,11211,27017,27018"),
    (
        "remote",
        "Remotos",
        "21,22,23,25,80,110,135,139,143,443,445,587,993,1433,3389,5432,5900,5985,6379,8080,8443,27017",
    ),
];

pub fn preset_spec(id: &str) -> Option<&'static str> {
    for (pid, _, spec) in PRESETS {
        if *pid == id {
            return Some(spec);
        }
    }
    None
}

pub fn preset_label(id: &str) -> Option<&'static str> {
    for (pid, label, _) in PRESETS {
        if *pid == id {
            return Some(label);
        }
    }
    None
}

/// Aceita "22,80,443", "20-25", "80 443", misturas e espaços. Deduplica e ordena.
pub fn parse_ports(spec: &str) -> Result<Vec<u16>, String> {
    let mut set: BTreeSet<u16> = BTreeSet::new();
    let mut saw_token = false;
    for tok in spec.split(|c: char| c == ',' || c.is_whitespace()) {
        let tok = tok.trim();
        if tok.is_empty() {
            continue;
        }
        saw_token = true;
        if let Some((a, b)) = tok.split_once('-') {
            let start: u32 = a
                .trim()
                .parse()
                .map_err(|_| format!("faixa inválida: {tok}"))?;
            let end: u32 = b
                .trim()
                .parse()
                .map_err(|_| format!("faixa inválida: {tok}"))?;
            if start == 0 || end == 0 || start > 65535 || end > 65535 || start > end {
                return Err(format!("faixa inválida: {tok} (use 1-65535, início ≤ fim)"));
            }
            if end - start + 1 > MAX_SCAN_PORTS as u32 {
                return Err(format!(
                    "faixa grande demais: {tok} (máx. {MAX_SCAN_PORTS} portas por varredura)"
                ));
            }
            for p in start..=end {
                if set.len() >= MAX_SCAN_PORTS {
                    return Err(format!(
                        "muitas portas: o limite é {MAX_SCAN_PORTS} por varredura"
                    ));
                }
                set.insert(p as u16);
            }
        } else {
            let p: u32 = tok
                .parse()
                .map_err(|_| format!("porta inválida: {tok} (use número, ex.: 443)"))?;
            if p == 0 || p > 65535 {
                return Err(format!("porta fora do intervalo 1-65535: {tok}"));
            }
            if set.len() >= MAX_SCAN_PORTS && !set.contains(&(p as u16)) {
                return Err(format!(
                    "muitas portas: o limite é {MAX_SCAN_PORTS} por varredura"
                ));
            }
            set.insert(p as u16);
        }
    }
    if !saw_token || set.is_empty() {
        return Err("informe ao menos uma porta (ex.: 22,80,443 ou 1-1024)".into());
    }
    Ok(set.into_iter().collect())
}

pub fn preset_ports(id: &str) -> Result<Vec<u16>, String> {
    let spec = preset_spec(id).ok_or_else(|| format!("preset desconhecido: {id}"))?;
    parse_ports(spec)
}

pub fn normalize_spec(ports: &[u16]) -> String {
    ports
        .iter()
        .map(|p| p.to_string())
        .collect::<Vec<_>>()
        .join(",")
}

pub fn service_name(port: u16) -> &'static str {
    match port {
        20 => "ftp-data",
        21 => "ftp",
        22 => "ssh",
        23 => "telnet",
        25 => "smtp",
        53 => "dns",
        67 | 68 => "dhcp",
        69 => "tftp",
        80 => "http",
        88 => "kerberos",
        110 => "pop3",
        111 => "rpcbind",
        119 => "nntp",
        123 => "ntp",
        135 => "msrpc",
        137 => "netbios-ns",
        138 => "netbios-dgm",
        139 => "netbios-ssn",
        143 => "imap",
        161 => "snmp",
        179 => "bgp",
        389 => "ldap",
        427 => "svrloc",
        443 => "https",
        445 => "smb",
        465 => "smtps",
        500 => "isakmp",
        514 => "syslog",
        515 => "lpd",
        548 => "afp",
        554 => "rtsp",
        587 => "submission",
        631 => "ipp",
        636 => "ldaps",
        873 => "rsync",
        902 => "vmware",
        989 | 990 => "ftps",
        993 => "imaps",
        995 => "pop3s",
        1080 => "socks",
        1194 => "openvpn",
        1433 => "mssql",
        1521 => "oracle",
        1723 => "pptp",
        1883 => "mqtt",
        1900 => "ssdp",
        2049 => "nfs",
        2181 => "zookeeper",
        2375 | 2376 => "docker",
        3000 => "dev-http",
        3128 => "squid",
        3306 => "mysql",
        3389 => "rdp",
        4505 | 4506 => "salt",
        5000 => "upnp",
        5060 | 5061 => "sip",
        5222 => "xmpp",
        5353 => "mdns",
        5357 => "wsd",
        5432 => "postgresql",
        5555 => "adb",
        5601 => "kibana",
        5672 => "amqp",
        5900 => "vnc",
        5984 => "couchdb",
        5985 | 5986 => "winrm",
        6379 => "redis",
        6443 => "k8s-api",
        8000 | 8008 | 8081 | 8088 | 8888 | 9000 => "http-alt",
        8080 => "http-proxy",
        8086 => "influxdb",
        8443 | 9443 => "https-alt",
        9042 => "cassandra",
        9090 => "prometheus",
        9100 => "jetdirect",
        9200 => "elasticsearch",
        9300 => "es-transport",
        9418 => "git",
        11211 => "memcached",
        15672 => "rabbitmq-mgmt",
        27017 | 27018 => "mongodb",
        32400 => "plex",
        51820 => "wireguard",
        _ => "",
    }
}

/// "0,6 s" / "12,3 s" / "1 min 05 s"
pub fn format_duration(ms: i64) -> String {
    let ms = ms.max(0);
    if ms < 60_000 {
        let s = format!("{:.1}", ms as f64 / 1000.0).replace('.', ",");
        format!("{s} s")
    } else {
        let total_s = ms / 1000;
        format!("{} min {:02} s", total_s / 60, total_s % 60)
    }
}

pub fn host_summary(open: usize, total: usize, elapsed_ms: i64) -> String {
    let p = if open == 1 {
        "porta aberta"
    } else {
        "portas abertas"
    };
    format!(
        "{open} {p} de {total} testadas · {}",
        format_duration(elapsed_ms)
    )
}

pub fn lan_summary(found: usize, total: usize, elapsed_ms: i64) -> String {
    let dur = format_duration(elapsed_ms);
    if found == 0 {
        format!("nenhum aparelho com portas abertas em {total} endereços · {dur}")
    } else if found == 1 {
        format!("1 aparelho encontrado em {total} endereços · {dur}")
    } else {
        format!("{found} aparelhos encontrados em {total} endereços · {dur}")
    }
}

fn port_line(port: u16, ms: i64) -> String {
    let svc = service_name(port);
    if svc.is_empty() {
        format!("{port:<5} {:<14} {} ms", "tcp", ms)
    } else {
        format!("{port:<5} {:<14} {} ms", svc, ms)
    }
}

/// (título da nota, corpo da nota) de uma varredura a um host. `open` = (porta, latência ms).
pub fn host_note(
    target: &str,
    when: &str,
    open: &[(u16, i64)],
    total: usize,
    elapsed_ms: i64,
) -> (String, String) {
    let title = format!("Varredura · {target}");
    let mut out = String::new();
    out.push_str(&format!("Varredura de portas em {target}\n"));
    if when.is_empty() {
        out.push_str(&format!(
            "{total} portas testadas · {}\n",
            format_duration(elapsed_ms)
        ));
    } else {
        out.push_str(&format!(
            "{when} · {total} portas testadas · {}\n",
            format_duration(elapsed_ms)
        ));
    }
    out.push('\n');
    if open.is_empty() {
        out.push_str(&format!(
            "Nenhuma porta aberta entre as {total} testadas.\n"
        ));
    } else {
        out.push_str(&format!("ABERTAS ({})\n", open.len()));
        for (port, ms) in open {
            out.push_str(&port_line(*port, *ms));
            out.push('\n');
        }
    }
    while out.ends_with('\n') {
        out.pop();
    }
    (title, out)
}

/// (título, corpo) da descoberta na rede local. `hosts` = (ip, [(porta, ms)]).
pub fn lan_note(
    target: &str,
    when: &str,
    hosts: &[(String, Vec<(u16, i64)>)],
    total: usize,
    elapsed_ms: i64,
) -> (String, String) {
    let title = format!("Rede local · {target}");
    let mut out = String::new();
    out.push_str(&format!("Dispositivos na rede local ({target})\n"));
    if when.is_empty() {
        out.push_str(&format!(
            "{total} endereços · {}\n",
            format_duration(elapsed_ms)
        ));
    } else {
        out.push_str(&format!(
            "{when} · {total} endereços · {}\n",
            format_duration(elapsed_ms)
        ));
    }
    out.push('\n');
    if hosts.is_empty() {
        out.push_str(&format!(
            "Nenhum aparelho respondeu nas portas testadas entre {total} endereços.\n"
        ));
    } else {
        out.push_str(&format!("APARELHOS ({})\n", hosts.len()));
        for (ip, open) in hosts {
            let list: Vec<String> = open
                .iter()
                .map(|(p, _)| {
                    let svc = service_name(*p);
                    if svc.is_empty() {
                        format!("{p} tcp")
                    } else {
                        format!("{p} {svc}")
                    }
                })
                .collect();
            out.push_str(&format!("{:<15} {}\n", ip, list.join(" · ")));
        }
    }
    while out.ends_with('\n') {
        out.pop();
    }
    (title, out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_specs_and_ranges() {
        assert_eq!(parse_ports("443, 22 80,22").unwrap(), vec![22, 80, 443]);
        assert_eq!(parse_ports("78-82").unwrap(), vec![78, 79, 80, 81, 82]);
        assert_eq!(parse_ports("1-3, 2-4").unwrap(), vec![1, 2, 3, 4]);
        assert!(parse_ports("").is_err());
        assert!(parse_ports("abc").is_err());
        assert!(parse_ports("0").is_err());
        assert!(parse_ports("70000").is_err());
        assert!(parse_ports("80-70").is_err());
        assert!(parse_ports("1-1025").is_err());
        let err = parse_ports("22,xx").unwrap_err();
        assert!(err.contains("xx"));
    }

    #[test]
    fn limit_of_ports_is_enforced() {
        let many: Vec<String> = (1..=1025).map(|p| p.to_string()).collect();
        assert!(parse_ports(&many.join(",")).is_err());
        let ok: Vec<String> = (1..=1024).map(|p| p.to_string()).collect();
        assert_eq!(parse_ports(&ok.join(",")).unwrap().len(), 1024);
    }

    #[test]
    fn presets_are_valid_and_include_lan() {
        for (id, label, spec) in PRESETS {
            let ports = parse_ports(spec).unwrap();
            assert!(!ports.is_empty(), "preset {id}/{label}");
            assert_eq!(preset_ports(id).unwrap(), ports);
        }
        assert!(PRESETS.iter().any(|(id, _, _)| *id == "lan"));
        assert!(preset_ports("nao-existe").is_err());
        assert_eq!(normalize_spec(&[22, 80, 443]), "22,80,443");
    }

    #[test]
    fn service_names_and_duration() {
        assert_eq!(service_name(22), "ssh");
        assert_eq!(service_name(443), "https");
        assert_eq!(service_name(3389), "rdp");
        assert_eq!(service_name(65000), "");
        assert_eq!(format_duration(640), "0,6 s");
        assert_eq!(format_duration(12345), "12,3 s");
        assert_eq!(format_duration(65000), "1 min 05 s");
        assert_eq!(format_duration(-5), "0,0 s");
    }

    #[test]
    fn host_note_formats_open_and_empty() {
        let (title, body) = host_note("192.168.0.1", "28 dez 2026, 14:32", &[(22, 12), (443, 31)], 20, 640);
        assert_eq!(title, "Varredura · 192.168.0.1");
        assert!(body.contains("20 portas testadas · 0,6 s"));
        assert!(body.contains("ABERTAS (2)"));
        assert!(body.contains("22    ssh"));
        assert!(body.contains("443   https"));
        let (_, empty) = host_note("10.0.0.9", "", &[], 3, 900);
        assert!(empty.contains("Nenhuma porta aberta entre as 3 testadas."));
        assert_eq!(host_summary(1, 20, 640), "1 porta aberta de 20 testadas · 0,6 s");
        assert_eq!(host_summary(0, 20, 640), "0 portas abertas de 20 testadas · 0,6 s");
    }

    #[test]
    fn lan_note_lists_hosts() {
        let hosts = vec![
            ("192.168.0.1".to_string(), vec![(53, 5), (80, 8), (443, 7)]),
            ("192.168.0.25".to_string(), vec![(22, 4), (445, 6)]),
        ];
        let (title, body) = lan_note("192.168.0.0/24", "28 dez 2026, 14:32", &hosts, 254, 2400);
        assert_eq!(title, "Rede local · 192.168.0.0/24");
        assert!(body.contains("APARELHOS (2)"));
        assert!(body.contains("80 http · 443 https"));
        assert!(body.contains("192.168.0.25"));
        assert_eq!(lan_summary(2, 254, 2400), "2 aparelhos encontrados em 254 endereços · 2,4 s");
        assert_eq!(lan_summary(1, 254, 2400), "1 aparelho encontrado em 254 endereços · 2,4 s");
        assert!(lan_summary(0, 254, 900).starts_with("nenhum aparelho"));
    }
}
