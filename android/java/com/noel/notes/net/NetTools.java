package com.noel.notes.net;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Transporte de rede da casca Java: sockets DNS (UDP 53, com queda para TCP quando truncado)
 * e sondagem TCP connect. O protocolo DNS, o parsing das respostas e os textos ficam no núcleo Rust.
 * Nenhuma chamada daqui bloqueia a thread de UI — os painéis chamam de um executor.
 */
public final class NetTools {

    public static final int DNS_PORT = 53;
    public static final int DNS_UDP_PAYLOAD = 4096;

    private NetTools() {
    }

    // ------------------------------------------------------------------ DNS

    public static final class DnsReply {
        public final byte[] data;
        public final String server;
        public final long elapsedMs;
        public final boolean tcp;

        DnsReply(byte[] data, String server, long elapsedMs, boolean tcp) {
            this.data = data;
            this.server = server;
            this.elapsedMs = elapsedMs;
            this.tcp = tcp;
        }
    }

    /** Servidores DNS do sistema (até 2) seguidos dos públicos de reserva. */
    public static List<String> dnsServers(Context ctx) {
        Set<String> out = new LinkedHashSet<String>();
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network active = cm.getActiveNetwork();
                addLinkDns(out, active == null ? null : cm.getLinkProperties(active), 2);
                if (out.size() < 2) {
                    NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
                    if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        for (Network n : cm.getAllNetworks()) {
                            addLinkDns(out, cm.getLinkProperties(n), 2);
                            if (out.size() >= 2) {
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // sem serviço de conectividade acessível: cai nos públicos
        }
        if (out.size() < 2) {
            out.add("1.1.1.1");
        }
        if (out.size() < 4) {
            out.add("8.8.8.8");
        }
        List<String> list = new ArrayList<String>(out);
        return list.size() > 4 ? list.subList(0, 4) : list;
    }

    private static void addLinkDns(Set<String> out, LinkProperties lp, int max) {
        if (lp == null || out.size() >= max) {
            return;
        }
        for (InetAddress a : lp.getDnsServers()) {
            if (out.size() >= max) {
                break;
            }
            String s = numericHost(a.getHostAddress());
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
    }

    /** Tira o escopo de IPv6 ("fe80::1%wlan0" → "fe80::1"). */
    private static String numericHost(String raw) {
        if (raw == null) {
            return "";
        }
        int p = raw.indexOf('%');
        return (p >= 0 ? raw.substring(0, p) : raw).trim();
    }

    /**
     * Envia a consulta montada pelo núcleo e devolve a resposta crua do primeiro servidor que responder.
     * Sem override, tenta os servidores do sistema e depois os públicos. Se a resposta vier com TC,
     * repete a mesma consulta por TCP no mesmo servidor.
     */
    public static DnsReply dnsQuery(Context ctx, byte[] query, int id, String serverOverride, int timeoutMs)
            throws IOException {
        List<String> servers = new ArrayList<String>();
        String override = serverOverride == null ? "" : serverOverride.trim();
        if (!override.isEmpty()) {
            servers.add(override);
        } else {
            servers.addAll(dnsServers(ctx));
        }
        long started = System.nanoTime();
        IOException last = null;
        for (String server : servers) {
            InetAddress addr;
            try {
                addr = InetAddress.getByName(server);
            } catch (UnknownHostException e) {
                last = new IOException("servidor DNS inválido: " + server, e);
                continue;
            }
            try {
                return queryServer(addr, override.isEmpty() ? numericHost(addr.getHostAddress()) : server,
                        query, id, timeoutMs, started);
            } catch (IOException e) {
                last = e;
            }
        }
        String detail = last == null ? "tempo esgotado" : String.valueOf(last.getMessage());
        throw new IOException("Nenhum servidor DNS respondeu (" + detail + ").", last);
    }

    private static DnsReply queryServer(InetAddress addr, String label, byte[] query, int id,
                                        int timeoutMs, long started) throws IOException {
        byte[] buf = new byte[DNS_UDP_PAYLOAD];
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.connect(new InetSocketAddress(addr, DNS_PORT));
            sock.send(new DatagramPacket(query, query.length));
            long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
            while (true) {
                long remainMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (remainMs <= 0) {
                    throw new SocketTimeoutException("sem resposta UDP");
                }
                sock.setSoTimeout((int) Math.max(1, Math.min(Integer.MAX_VALUE, remainMs)));
                DatagramPacket in = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(in);
                } catch (SocketTimeoutException e) {
                    throw new SocketTimeoutException("sem resposta UDP");
                }
                int len = in.getLength();
                if (len < 12 || in.getData() != buf) {
                    continue;
                }
                if (!isReplyFor(buf, len, id)) {
                    continue;
                }
                boolean truncated = (buf[2] & 0x02) != 0;
                if (truncated) {
                    return queryTcp(addr, label, query, id, timeoutMs, started);
                }
                byte[] data = new byte[len];
                System.arraycopy(buf, 0, data, 0, len);
                return new DnsReply(data, label, elapsedMs(started), false);
            }
        }
    }

    private static DnsReply queryTcp(InetAddress addr, String label, byte[] query, int id,
                                     int timeoutMs, long started) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(addr, DNS_PORT), timeoutMs);
            s.setSoTimeout(timeoutMs);
            OutputStream out = s.getOutputStream();
            out.write((query.length >> 8) & 0xFF);
            out.write(query.length & 0xFF);
            out.write(query);
            out.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            // até 4 respostas fora de ordem antes de desistir
            for (int i = 0; i < 4; i++) {
                int len = in.readUnsignedShort();
                if (len < 12) {
                    throw new IOException("resposta TCP inválida");
                }
                byte[] data = new byte[len];
                in.readFully(data);
                if (isReplyFor(data, len, id)) {
                    return new DnsReply(data, label, elapsedMs(started), true);
                }
            }
            throw new IOException("resposta TCP sem o ID da consulta");
        }
    }

    private static boolean isReplyFor(byte[] data, int len, int id) {
        if (len < 12) {
            return false;
        }
        int rid = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
        return rid == id && (data[2] & 0x80) != 0;
    }

    private static long elapsedMs(long started) {
        return Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
    }

    // ------------------------------------------------------------------ TCP

    /** ms até conectar, ou -1 se a porta não aceitou conexão (recusa, timeout, sem rota). */
    public static long probeTcp(InetAddress addr, int port, int timeoutMs) {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(addr, port), timeoutMs);
            return Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
        } catch (IOException e) {
            return -1L;
        }
    }

    // ------------------------------------------------------------------ rede local

    public static final class LanInfo {
        public final String cidr;
        public final String localIp;
        public final String iface;
        public final List<String> hosts;

        LanInfo(String cidr, String localIp, String iface, List<String> hosts) {
            this.cidr = cidr;
            this.localIp = localIp;
            this.iface = iface;
            this.hosts = hosts;
        }
    }

    /**
     * Rede IPv4 local (até 254 endereços). Prefere Wi-Fi/AP, depois Ethernet; ignora loopback.
     * Redes menores que /24 são respeitadas; maiores são recortadas no /24 do endereço local.
     * Devolve null quando não há rede IPv4 utilizável.
     */
    public static LanInfo lanInfo() {
        List<NetworkInterface> ifs;
        try {
            ifs = Collections.list(NetworkInterface.getNetworkInterfaces());
        } catch (Throwable t) {
            return null;
        }
        LanInfo best = null;
        int bestScore = -1;
        for (NetworkInterface ni : ifs) {
            try {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                int score = name.startsWith("wlan") || name.startsWith("wifi") || name.startsWith("ap")
                        ? 3 : (name.startsWith("eth") ? 2 : 1);
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (!(a instanceof Inet4Address)) {
                        continue;
                    }
                    int prefix = ia.getNetworkPrefixLength();
                    if (prefix <= 0) {
                        continue;
                    }
                    byte[] raw = a.getAddress();
                    if (raw == null || raw.length != 4) {
                        continue;
                    }
                    int ip = ((raw[0] & 0xFF) << 24) | ((raw[1] & 0xFF) << 16)
                            | ((raw[2] & 0xFF) << 8) | (raw[3] & 0xFF);
                    if (prefix < 24) {
                        prefix = 24;
                    }
                    if (prefix > 30) {
                        continue;
                    }
                    int mask = prefix == 0 ? 0 : (int) (0xFFFFFFFFL << (32 - prefix));
                    int network = ip & mask;
                    int size = 1 << (32 - prefix);
                    int first = network + 1;
                    int last = network + size - 2;
                    List<String> hosts = new ArrayList<String>();
                    String localIp = a.getHostAddress();
                    for (int h = first; h <= last && hosts.size() < 254; h++) {
                        if (h == ip) {
                            continue;
                        }
                        hosts.add(intToIp(h));
                    }
                    if (hosts.isEmpty()) {
                        continue;
                    }
                    String cidr = intToIp(network) + "/" + prefix;
                    if (score > bestScore) {
                        best = new LanInfo(cidr, localIp, ni.getName(), hosts);
                        bestScore = score;
                    }
                    break;
                }
            } catch (Throwable ignored) {
                // interface instável: tenta a próxima
            }
        }
        return best;
    }

    private static String intToIp(int v) {
        return ((v >>> 24) & 0xFF) + "." + ((v >>> 16) & 0xFF) + "."
                + ((v >>> 8) & 0xFF) + "." + (v & 0xFF);
    }

    // ------------------------------------------------------------------ hex

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static String hex(byte[] data) {
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int b = data[i] & 0xFF;
            out[i * 2] = HEX[b >>> 4];
            out[i * 2 + 1] = HEX[b & 0x0F];
        }
        return new String(out);
    }

    public static byte[] unhex(String s) {
        if (s == null) {
            return new byte[0];
        }
        String clean = s.trim();
        int n = clean.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("hex inválido");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
