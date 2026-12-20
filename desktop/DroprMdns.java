import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Pure-Java zero-dependency mDNS (RFC 6762 / DNS-SD) announcer and browser for _dropr._tcp.local.
 * Enables automatic LAN discovery between Dropr Desktop and Dropr Android.
 */
public final class DroprMdns {
    public static final String MDNS_GROUP = "224.0.0.251";
    public static final int MDNS_PORT = 5353;
    public static final String SERVICE_TYPE = "_dropr._tcp.local.";

    public record DiscoveredPeer(
            String droprId,
            String name,
            String host,
            int port,
            String roomCode,
            long lastSeenMs
    ) {}

    private final String ownDroprId;
    private volatile String ownName;
    private volatile int ownPort;
    private volatile String activeRoomCode;
    private final Consumer<List<DiscoveredPeer>> onDiscoveredChanged;

    private final Map<String, DiscoveredPeer> peers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "dropr-mdns");
        t.setDaemon(true);
        return t;
    });

    private volatile MulticastSocket socket;
    private volatile Thread listenThread;
    private volatile boolean running = false;

    public DroprMdns(String ownDroprId, String ownName, int ownPort, Consumer<List<DiscoveredPeer>> onDiscoveredChanged) {
        this.ownDroprId = ownDroprId;
        this.ownName = ownName;
        this.ownPort = ownPort;
        this.onDiscoveredChanged = onDiscoveredChanged;
    }

    public void setOwnName(String name) {
        this.ownName = name;
        if (running) {
            announceNow();
        }
    }

    public void setActiveRoomCode(String roomCode) {
        String clean = roomCode == null ? null : roomCode.replace("-", "").trim().toUpperCase();
        this.activeRoomCode = (clean != null && clean.length() == 6) ? clean : null;
        if (running) {
            announceNow();
            queryNow();
        }
    }

    public String getActiveRoomCode() {
        return activeRoomCode;
    }

    public void start() {
        if (running) return;
        running = true;
        try {
            MulticastSocket ms = new MulticastSocket(null);
            ms.setReuseAddress(true);
            ms.bind(new InetSocketAddress(MDNS_PORT));
            ms.setTimeToLive(255);
            ms.setSoTimeout(1500);

            InetAddress group = InetAddress.getByName(MDNS_GROUP);
            joinOnAllIpv4Interfaces(ms, group);
            this.socket = ms;

            listenThread = new Thread(() -> listenLoop(ms), "dropr-mdns-rx");
            listenThread.setDaemon(true);
            listenThread.start();

            // Announce immediately and query for peers
            scheduler.execute(() -> {
                announceNow();
                queryNow();
            });
            // Periodic refresh every 12 seconds + prune stale entries (> 90s)
            scheduler.scheduleAtFixedRate(() -> {
                if (!running) return;
                pruneStale();
                announceNow();
                queryNow();
            }, 12, 12, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // mDNS may be blocked on some corporate networks; app continues working via QR/URI.
        }
    }

    public void stop() {
        running = false;
        MulticastSocket ms = this.socket;
        this.socket = null;
        if (ms != null) {
            try { ms.close(); } catch (Exception ignored) {}
        }
        scheduler.shutdownNow();
    }

    public void queryNow() {
        MulticastSocket ms = this.socket;
        if (ms == null || ms.isClosed()) return;
        try {
            byte[] pkt = buildPtrQuery(SERVICE_TYPE);
            DatagramPacket dp = new DatagramPacket(pkt, pkt.length, InetAddress.getByName(MDNS_GROUP), MDNS_PORT);
            ms.send(dp);
        } catch (Exception ignored) {
        }
    }

    public void announceNow() {
        MulticastSocket ms = this.socket;
        if (ms == null || ms.isClosed() || ownPort <= 0) return;
        try {
            String ip = DroprProtocol.findLocalLanIpv4();
            if ("127.0.0.1".equals(ip)) return;
            byte[] pkt = buildServiceAnnouncement(ip, ownPort, ownDroprId, ownName, activeRoomCode);
            DatagramPacket dp = new DatagramPacket(pkt, pkt.length, InetAddress.getByName(MDNS_GROUP), MDNS_PORT);
            ms.send(dp);
        } catch (Exception ignored) {
        }
    }

    public List<DiscoveredPeer> getDiscoveredPeers() {
        return new ArrayList<>(peers.values());
    }

    private void pruneStale() {
        long cutoff = System.currentTimeMillis() - 90_000L;
        boolean removed = peers.entrySet().removeIf(e -> e.getValue().lastSeenMs() < cutoff);
        if (removed) {
            notifyListeners();
        }
    }

    private void listenLoop(MulticastSocket ms) {
        byte[] buf = new byte[4096];
        while (running && !ms.isClosed()) {
            try {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                ms.receive(pkt);
                handlePacket(pkt.getData(), pkt.getLength(), pkt.getAddress());
            } catch (SocketTimeoutException ignored) {
            } catch (IOException e) {
                if (running) break;
            }
        }
    }

    private void handlePacket(byte[] data, int len, InetAddress senderAddr) {
        if (len < 12) return;
        int flags = ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        int qdCount = ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
        int anCount = ((data[6] & 0xFF) << 8) | (data[7] & 0xFF);
        int nsCount = ((data[8] & 0xFF) << 8) | (data[9] & 0xFF);
        int arCount = ((data[10] & 0xFF) << 8) | (data[11] & 0xFF);

        int[] pos = {12};
        boolean isQuery = (flags & 0x8000) == 0;
        boolean queriedForDropr = false;

        for (int i = 0; i < qdCount; i++) {
            String qname = readName(data, len, pos);
            if (pos[0] + 4 > len) return;
            int qtype = ((data[pos[0]] & 0xFF) << 8) | (data[pos[0] + 1] & 0xFF);
            pos[0] += 4;
            if (isQuery && SERVICE_TYPE.equalsIgnoreCase(qname) && (qtype == 12 || qtype == 255)) {
                queriedForDropr = true;
            }
        }

        if (queriedForDropr) {
            announceNow();
        }

        int totalRr = anCount + nsCount + arCount;
        if (totalRr == 0) return;

        Map<String, String> ptrTargets = new HashMap<>();
        Map<String, SrvData> srvMap = new HashMap<>();
        Map<String, Map<String, String>> txtMap = new HashMap<>();
        Map<String, String> aMap = new HashMap<>();

        for (int i = 0; i < totalRr; i++) {
            String name = readName(data, len, pos);
            if (name == null || pos[0] + 10 > len) break;
            int type = ((data[pos[0]] & 0xFF) << 8) | (data[pos[0] + 1] & 0xFF);
            int rdLen = ((data[pos[0] + 8] & 0xFF) << 8) | (data[pos[0] + 9] & 0xFF);
            pos[0] += 10;
            int rdataStart = pos[0];
            if (rdataStart + rdLen > len) break;

            if (type == 12) { // PTR
                int[] p = {rdataStart};
                String target = readName(data, len, p);
                if (target != null && name.equalsIgnoreCase(SERVICE_TYPE)) {
                    ptrTargets.put(target.toLowerCase(), target);
                }
            } else if (type == 33 && rdLen >= 6) { // SRV
                int port = ((data[rdataStart + 4] & 0xFF) << 8) | (data[rdataStart + 5] & 0xFF);
                int[] p = {rdataStart + 6};
                String target = readName(data, len, p);
                if (target != null) {
                    srvMap.put(name.toLowerCase(), new SrvData(port, target.toLowerCase()));
                }
            } else if (type == 16) { // TXT
                Map<String, String> attrs = parseTxt(data, rdataStart, rdLen);
                txtMap.put(name.toLowerCase(), attrs);
            } else if (type == 1 && rdLen == 4) { // A
                String ip = (data[rdataStart] & 0xFF) + "." + (data[rdataStart + 1] & 0xFF) + "."
                        + (data[rdataStart + 2] & 0xFF) + "." + (data[rdataStart + 3] & 0xFF);
                aMap.put(name.toLowerCase(), ip);
            }
            pos[0] = rdataStart + rdLen;
        }

        boolean changed = false;
        for (String svcInstanceKey : srvMap.keySet()) {
            if (!svcInstanceKey.contains("._dropr._tcp.local")) continue;
            SrvData srv = srvMap.get(svcInstanceKey);
            if (srv.port() <= 0) continue;

            Map<String, String> attrs = txtMap.getOrDefault(svcInstanceKey, Map.of());
            String id = attrs.get("id");
            if (id == null || id.isBlank()) {
                String prefix = "dropr-";
                int idx = svcInstanceKey.indexOf("._dropr._tcp");
                String raw = idx > 0 ? svcInstanceKey.substring(0, idx) : svcInstanceKey;
                id = raw.startsWith(prefix) ? raw.substring(prefix.length()).toUpperCase() : raw.toUpperCase();
            }
            if (id.equalsIgnoreCase(ownDroprId)) continue;

            String host = aMap.get(srv.target());
            if ((host == null || host.isBlank()) && senderAddr instanceof Inet4Address) {
                host = senderAddr.getHostAddress();
            }
            if (host == null || host.isBlank()) continue;

            String peerName = attrs.getOrDefault("name", id);
            if (peerName.isBlank()) peerName = id;
            String room = attrs.get("room");
            if (room != null) {
                room = room.replace("-", "").trim().toUpperCase();
                if (room.length() != 6) room = null;
            }

            DiscoveredPeer updated = new DiscoveredPeer(id, peerName, host, srv.port(), room, System.currentTimeMillis());
            DiscoveredPeer prev = peers.put(id, updated);
            if (prev == null || !prev.host().equals(updated.host()) || prev.port() != updated.port()
                    || !prev.name().equals(updated.name())
                    || !java.util.Objects.equals(prev.roomCode(), updated.roomCode())) {
                changed = true;
            }
        }

        if (changed) {
            notifyListeners();
        }
    }

    private void notifyListeners() {
        if (onDiscoveredChanged != null) {
            onDiscoveredChanged.accept(getDiscoveredPeers());
        }
    }

    private static Map<String, String> parseTxt(byte[] data, int offset, int len) {
        Map<String, String> map = new HashMap<>();
        int end = offset + len;
        int p = offset;
        while (p < end) {
            int entryLen = data[p++] & 0xFF;
            if (entryLen == 0 || p + entryLen > end) break;
            String kv = new String(data, p, entryLen, StandardCharsets.UTF_8);
            p += entryLen;
            int eq = kv.indexOf('=');
            if (eq > 0) {
                map.put(kv.substring(0, eq), kv.substring(eq + 1));
            }
        }
        return map;
    }

    private static String readName(byte[] data, int len, int[] pos) {
        StringBuilder sb = new StringBuilder();
        int cur = pos[0];
        boolean jumped = false;
        int jumps = 0;
        while (cur < len) {
            int b = data[cur] & 0xFF;
            if (b == 0) {
                if (!jumped) pos[0] = cur + 1;
                return sb.toString();
            }
            if ((b & 0xC0) == 0xC0) {
                if (cur + 1 >= len) return null;
                int ptr = ((b & 0x3F) << 8) | (data[cur + 1] & 0xFF);
                if (!jumped) pos[0] = cur + 2;
                jumped = true;
                cur = ptr;
                if (++jumps > 16) return null;
            } else {
                cur++;
                if (cur + b > len) return null;
                sb.append(new String(data, cur, b, StandardCharsets.UTF_8)).append('.');
                cur += b;
            }
        }
        return null;
    }

    private static byte[] buildPtrQuery(String serviceType) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        out.writeShort(0); // ID
        out.writeShort(0); // Flags: standard query
        out.writeShort(1); // QDCOUNT
        out.writeShort(0); // ANCOUNT
        out.writeShort(0); // NSCOUNT
        out.writeShort(0); // ARCOUNT
        writeName(out, serviceType);
        out.writeShort(12); // QTYPE = PTR
        out.writeShort(1);  // QCLASS = IN
        out.flush();
        return baos.toByteArray();
    }

    private static byte[] buildServiceAnnouncement(String ip, int port, String droprId, String name, String roomCode) throws IOException {
        String instanceName = "dropr-" + droprId + "." + SERVICE_TYPE;
        String hostTarget = "dropr-" + droprId.toLowerCase() + ".local.";

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        out.writeShort(0);      // ID
        out.writeShort(0x8400); // Authoritative response
        out.writeShort(0);      // QDCOUNT
        out.writeShort(4);      // ANCOUNT: PTR, SRV, TXT, A
        out.writeShort(0);      // NSCOUNT
        out.writeShort(0);      // ARCOUNT

        // 1. PTR
        writeName(out, SERVICE_TYPE);
        out.writeShort(12);     // PTR
        out.writeShort(1);      // IN
        out.writeInt(120);      // TTL
        byte[] ptrRdata = encodeNameBytes(instanceName);
        out.writeShort(ptrRdata.length);
        out.write(ptrRdata);

        // 2. SRV
        writeName(out, instanceName);
        out.writeShort(33);     // SRV
        out.writeShort(0x8001); // IN + cache flush
        out.writeInt(120);
        byte[] targetBytes = encodeNameBytes(hostTarget);
        out.writeShort(6 + targetBytes.length);
        out.writeShort(0);      // priority
        out.writeShort(0);      // weight
        out.writeShort(port);
        out.write(targetBytes);

        // 3. TXT
        writeName(out, instanceName);
        out.writeShort(16);     // TXT
        out.writeShort(0x8001);
        out.writeInt(120);
        byte[] txtRdata = (roomCode != null && !roomCode.isEmpty())
                ? encodeTxtBytes("v=1", "id=" + droprId, "name=" + name, "caps=v1", "room=" + roomCode)
                : encodeTxtBytes("v=1", "id=" + droprId, "name=" + name, "caps=v1");
        out.writeShort(txtRdata.length);
        out.write(txtRdata);

        // 4. A
        writeName(out, hostTarget);
        out.writeShort(1);      // A
        out.writeShort(0x8001);
        out.writeInt(120);
        out.writeShort(4);
        String[] octets = ip.split("\\.");
        for (int i = 0; i < 4; i++) {
            out.writeByte(Integer.parseInt(octets[i]) & 0xFF);
        }

        out.flush();
        return baos.toByteArray();
    }

    private static byte[] encodeNameBytes(String fqdn) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        writeName(out, fqdn);
        return baos.toByteArray();
    }

    private static void writeName(DataOutputStream out, String fqdn) throws IOException {
        for (String label : fqdn.split("\\.")) {
            if (label.isEmpty()) continue;
            byte[] b = label.getBytes(StandardCharsets.UTF_8);
            out.writeByte(b.length);
            out.write(b);
        }
        out.writeByte(0);
    }

    private static byte[] encodeTxtBytes(String... entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        for (String e : entries) {
            byte[] b = e.getBytes(StandardCharsets.UTF_8);
            int len = Math.min(255, b.length);
            baos.write(len);
            baos.write(b, 0, len);
        }
        return baos.toByteArray();
    }

    private static void joinOnAllIpv4Interfaces(MulticastSocket ms, InetAddress group) {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback() || !nif.supportsMulticast()) continue;
                try {
                    ms.joinGroup(new InetSocketAddress(group, MDNS_PORT), nif);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
            try {
                ms.joinGroup(group);
            } catch (Exception ignored2) {
            }
        }
    }

    private record SrvData(int port, String target) {}
}
