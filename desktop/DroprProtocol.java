import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Pure Java zero-dependency core protocol implementation for Dropr Desktop.
 * Wire-compatible with Dropr Android (TLS 1.3 mutual TLS, SHA-256 fingerprint pinning,
 * 6-digit SHA-256 pairing confirmation, 256 KB chunks, .droprpart resume, and one-time
 * Browser QR HTTP downloader).
 */
public final class DroprProtocol {
    public static final int CHUNK_SIZE_BYTES = 256 * 1024;
    private static final String KEY_ALIAS = "dropr_desktop_v1";
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String MSG_PAIR = "PAIR";
    private static final String MSG_OFFER = "OFFER";
    private static final String MSG_ACCEPT = "ACCEPT";
    private static final String MSG_ACCEPT_RESUME = "ACCEPT_RESUME";
    private static final String MSG_DECLINE = "DECLINE";
    private static final String MSG_DONE = "DONE";
    private static final String MSG_FAIL = "FAIL";
    private static final SecureRandom RNG = new SecureRandom();
    private static final char[] KEYSTORE_PASS = "dropr-local".toCharArray();

    public record PairedPeer(
            String droprId,
            String name,
            String fingerprintSha256,
            String lastHost,
            int lastPort,
            boolean autoAccept,
            long lastSeenMs
    ) {
        public PairedPeer withAutoAccept(boolean value) {
            return new PairedPeer(droprId, name, fingerprintSha256, lastHost, lastPort, value, lastSeenMs);
        }

        public PairedPeer withEndpoint(String host, int port) {
            return new PairedPeer(droprId, name, fingerprintSha256, host, port, autoAccept, System.currentTimeMillis());
        }
    }

    public record PairingTicket(String droprId, String name, String token, String host, Integer port) {
        public String toUriString() {
            StringBuilder sb = new StringBuilder("dropr://pair?id=")
                    .append(urlEnc(droprId))
                    .append("&name=").append(urlEnc(name))
                    .append("&tok=").append(urlEnc(token));
            if (host != null && !host.isBlank()) {
                sb.append("&host=").append(urlEnc(host));
            }
            if (port != null && port > 0) {
                sb.append("&port=").append(port);
            }
            return sb.toString();
        }

        public static PairingTicket parse(String raw) {
            if (raw == null) return null;
            String trimmed = raw.trim();
            if (!trimmed.startsWith("dropr://pair?")) return null;
            Map<String, String> params = parseQuery(trimmed.substring("dropr://pair?".length()));
            String id = params.get("id");
            String token = params.get("tok");
            if (id == null || id.isBlank() || token == null || token.isBlank()) return null;
            String name = params.getOrDefault("name", id);
            if (name.isBlank()) name = id;
            String host = params.get("host");
            if (host != null && host.isBlank()) host = null;
            Integer port = null;
            String portStr = params.get("port");
            if (portStr != null) {
                try {
                    int p = Integer.parseInt(portStr);
                    if (p > 0 && p <= 65535) port = p;
                } catch (NumberFormatException ignored) {
                }
            }
            return new PairingTicket(id, name, token, host, port);
        }
    }

    public record HotspotTicket(String ssid, String password, int port, String certFingerprintHex, String token) {
        public static HotspotTicket parse(String raw) {
            if (raw == null) return null;
            String trimmed = raw.trim();
            if (!trimmed.startsWith("dropr://hs?")) return null;
            Map<String, String> params = parseQuery(trimmed.substring("dropr://hs?".length()));
            String ssid = params.get("s");
            String pass = params.get("p");
            String fp = params.get("fp");
            String tok = params.get("tok");
            if (isBlank(ssid) || isBlank(pass) || isBlank(fp) || isBlank(tok)) return null;
            int port;
            try {
                port = Integer.parseInt(params.getOrDefault("port", "0"));
            } catch (NumberFormatException e) {
                return null;
            }
            if (port < 1 || port > 65535) return null;
            return new HotspotTicket(ssid, pass, port, fp, tok);
        }
    }

    public record TransferProgress(
            String peerName,
            String fileName,
            long transferredBytes,
            long totalBytes,
            long bytesPerSecond,
            boolean incoming,
            boolean resumed
    ) {}

    public interface Listener {
        boolean confirmPairing(String peerId, String peerName, String fingerprintHex, String sixDigitCode, boolean incoming);
        boolean confirmIncomingFile(String senderName, String fileName, long sizeBytes);
        void onProgress(TransferProgress progress);
        void onTransferFinished(boolean ok, String peerName, String fileName, String message, Path savedPath);
        void onPeersChanged(List<PairedPeer> peers);
        void onStatus(String message);
    }

    private final Path configDir;
    private volatile Path downloadDir;
    private final Path keystorePath;
    private final Path peersPath;
    private final KeyStore keyStore;
    private final X509Certificate certificate;
    private final byte[] publicKeyBytes;
    private final String droprId;
    private final String fingerprintHex;
    private volatile String deviceName;
    private volatile String activePairingToken;

    private final List<PairedPeer> pairedPeers = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "dropr-desktop-io");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private final AtomicReference<Socket> activeSocket = new AtomicReference<>();

    private volatile SSLServerSocket serverSocket;
    private volatile int listeningPort = -1;
    private final Listener listener;

    public DroprProtocol(Path configDir, Path downloadDir, String deviceName, Listener listener) throws Exception {
        this.configDir = configDir;
        this.downloadDir = downloadDir;
        this.keystorePath = configDir.resolve("identity.p12");
        this.peersPath = configDir.resolve("paired.properties");
        this.deviceName = sanitizeName(deviceName);
        this.listener = listener;

        Files.createDirectories(configDir);
        Files.createDirectories(downloadDir);

        this.keyStore = loadOrCreateKeyStore(keystorePath, this.deviceName);
        Certificate cert = keyStore.getCertificate(KEY_ALIAS);
        this.certificate = (X509Certificate) cert;
        this.publicKeyBytes = this.certificate.getPublicKey().getEncoded();
        this.droprId = formatIdFromPublicKey(this.publicKeyBytes);
        this.fingerprintHex = sha256Hex(this.certificate.getEncoded());
        loadPeers();
    }

    public static Path defaultConfigDir() {
        return Path.of(System.getProperty("user.home"), ".dropr-desktop");
    }

    public static Path defaultDownloadDir() {
        return Path.of(System.getProperty("user.home"), "Downloads", "Dropr");
    }

    public String getDroprId() { return droprId; }
    public String getFingerprintHex() { return fingerprintHex; }
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String name) { this.deviceName = sanitizeName(name); }
    public Path getDownloadDir() { return downloadDir; }
    public void setDownloadDir(Path dir) {
        if (dir != null) {
            try {
                Files.createDirectories(dir);
                this.downloadDir = dir;
            } catch (IOException ignored) {
            }
        }
    }
    public int getListeningPort() { return listeningPort; }
    public List<PairedPeer> getPairedPeers() { return new ArrayList<>(pairedPeers); }

    public PairingTicket createPairingTicket() {
        String token = generateOneTimeToken();
        this.activePairingToken = token;
        String ip = findLocalLanIpv4();
        return new PairingTicket(droprId, deviceName, token, ip, listeningPort > 0 ? listeningPort : null);
    }

    public int startServer(String bindHost) throws Exception {
        stopServer();
        SSLContext sslCtx = buildPairingSslContext(ignored -> {});
        SSLServerSocket ss;
        if (bindHost != null && !bindHost.isBlank()) {
            ss = (SSLServerSocket) sslCtx.getServerSocketFactory().createServerSocket(0, 8, InetAddress.getByName(bindHost));
        } else {
            ss = (SSLServerSocket) sslCtx.getServerSocketFactory().createServerSocket(0, 8);
        }
        ss.setNeedClientAuth(true);
        ss.setReuseAddress(true);
        this.serverSocket = ss;
        this.listeningPort = ss.getLocalPort();

        executor.submit(() -> {
            while (!ss.isClosed()) {
                try {
                    SSLSocket client = (SSLSocket) ss.accept();
                    executor.submit(() -> handleIncoming(client));
                } catch (IOException e) {
                    if (!ss.isClosed()) {
                        listener.onStatus("Server error: " + e.getMessage());
                    }
                    break;
                }
            }
        });
        return this.listeningPort;
    }

    public void stopServer() {
        SSLServerSocket ss = this.serverSocket;
        this.serverSocket = null;
        this.listeningPort = -1;
        if (ss != null) {
            try { ss.close(); } catch (IOException ignored) {}
        }
    }

    public void cancelActiveTransfer() {
        cancelRequested.set(true);
        Socket sock = activeSocket.getAndSet(null);
        if (sock != null) {
            try { sock.close(); } catch (IOException ignored) {}
        }
    }

    public void setAutoAccept(String peerId, boolean enabled) {
        for (int i = 0; i < pairedPeers.size(); i++) {
            PairedPeer p = pairedPeers.get(i);
            if (p.droprId().equals(peerId)) {
                pairedPeers.set(i, p.withAutoAccept(enabled));
                savePeers();
                listener.onPeersChanged(getPairedPeers());
                return;
            }
        }
    }

    public void forgetPeer(String peerId) {
        pairedPeers.removeIf(p -> p.droprId().equals(peerId));
        savePeers();
        listener.onPeersChanged(getPairedPeers());
    }

    public void updatePeerEndpoint(String peerId, String host, int port) {
        if (isBlank(peerId) || isBlank(host) || port <= 0) return;
        for (int i = 0; i < pairedPeers.size(); i++) {
            PairedPeer p = pairedPeers.get(i);
            if (p.droprId().equals(peerId)) {
                if (!host.equals(p.lastHost()) || port != p.lastPort()) {
                    pairedPeers.set(i, p.withEndpoint(host, port));
                    savePeers();
                    listener.onPeersChanged(getPairedPeers());
                }
                return;
            }
        }
    }

    public void initiatePairing(String host, int port, String token, Consumer<PairedPeer> onPaired) {
        executor.submit(() -> {
            AtomicReference<String> peerFpRef = new AtomicReference<>("");
            try {
                SSLContext sslCtx = buildPairingSslContext(peerFpRef::set);
                Socket raw = new Socket();
                raw.connect(new InetSocketAddress(host, port), 10_000);
                try (SSLSocket ssl = (SSLSocket) sslCtx.getSocketFactory().createSocket(raw, host, port, true)) {
                    ssl.setSoTimeout(75_000);
                    ssl.startHandshake();
                    byte[] peerPubKey = ssl.getSession().getPeerCertificates()[0].getPublicKey().getEncoded();
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(ssl.getOutputStream()));
                    DataInputStream in = new DataInputStream(new BufferedInputStream(ssl.getInputStream()));

                    out.writeUTF(MSG_PAIR);
                    out.writeUTF(droprId);
                    out.writeUTF(deviceName);
                    out.writeUTF(token);
                    out.flush();

                    String peerId = in.readUTF();
                    String peerName = sanitizeName(in.readUTF());
                    String sixCode = deriveSixDigitCode(publicKeyBytes, peerPubKey, token);

                    boolean approved = listener.confirmPairing(peerId, peerName, peerFpRef.get(), sixCode, false);
                    String peerReply = in.readUTF();
                    out.writeUTF(approved ? MSG_ACCEPT : MSG_DECLINE);
                    out.flush();

                    if (approved && MSG_ACCEPT.equals(peerReply)) {
                        PairedPeer peer = new PairedPeer(peerId, peerName, peerFpRef.get(), host, port, false, System.currentTimeMillis());
                        upsertPeer(peer);
                        listener.onStatus(tr("Spárováno s " + peerName, "Paired with " + peerName));
                        if (onPaired != null) onPaired.accept(peer);
                    } else {
                        listener.onStatus(tr("Párování bylo zamítnuto.", "Pairing was declined."));
                    }
                }
            } catch (Exception e) {
                listener.onStatus(tr("Chyba párování: ", "Pairing failed: ") + e.getMessage());
            }
        });
    }

    public void sendFile(PairedPeer peer, Path filePath, String overrideHost, Integer overridePort) {
        String host = (overrideHost != null && !overrideHost.isBlank()) ? overrideHost : peer.lastHost();
        int port = (overridePort != null && overridePort > 0) ? overridePort : peer.lastPort();
        if (isBlank(host) || port <= 0) {
            listener.onTransferFinished(false, peer.name(), filePath.getFileName().toString(),
                    tr("Chybí IP adresa nebo port příjemce.", "Missing recipient IP address or port."), null);
            return;
        }
        executor.submit(() -> {
            cancelRequested.set(false);
            String fileName = filePath.getFileName().toString();
            try {
                long totalSize = Files.size(filePath);
                String sha256 = sha256FileHex(filePath);
                String mimeType = guessMimeType(filePath);

                SSLContext sslCtx = buildPinnedSslContext(peer.fingerprintSha256());
                Socket raw = new Socket();
                raw.connect(new InetSocketAddress(host, port), 10_000);
                try (SSLSocket ssl = (SSLSocket) sslCtx.getSocketFactory().createSocket(raw, host, port, true)) {
                    ssl.setSoTimeout(75_000);
                    activeSocket.set(ssl);
                    ssl.startHandshake();

                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(ssl.getOutputStream()));
                    DataInputStream in = new DataInputStream(new BufferedInputStream(ssl.getInputStream()));

                    out.writeUTF(MSG_OFFER);
                    out.writeUTF(fileName);
                    out.writeUTF(mimeType);
                    out.writeLong(totalSize);
                    out.writeUTF(sha256);
                    out.flush();

                    String response = in.readUTF();
                    long resumeOffset;
                    if (MSG_ACCEPT.equals(response)) {
                        resumeOffset = 0L;
                    } else if (MSG_ACCEPT_RESUME.equals(response)) {
                        resumeOffset = Math.max(0L, Math.min(totalSize, in.readLong()));
                    } else {
                        listener.onTransferFinished(false, peer.name(), fileName,
                                tr("Příjemce přenos odmítl.", "Recipient declined the transfer."), null);
                        return;
                    }

                    long remaining = Math.max(0L, totalSize - resumeOffset);
                    long startNs = System.nanoTime();
                    boolean resumed = resumeOffset > 0L;
                    try (InputStream fis = new BufferedInputStream(Files.newInputStream(filePath))) {
                        skipFully(fis, resumeOffset);
                        byte[] buf = new byte[CHUNK_SIZE_BYTES];
                        long copied = 0L;
                        while (copied < remaining && !cancelRequested.get()) {
                            int maxRead = (int) Math.min(buf.length, remaining - copied);
                            int n = fis.read(buf, 0, maxRead);
                            if (n <= 0) break;
                            out.write(buf, 0, n);
                            copied += n;
                            long totalSent = resumeOffset + copied;
                            long bps = computeSpeed(copied, startNs);
                            listener.onProgress(new TransferProgress(peer.name(), fileName, totalSent, totalSize, bps, false, resumed));
                        }
                    }
                    out.flush();

                    if (cancelRequested.get()) {
                        listener.onTransferFinished(false, peer.name(), fileName,
                                tr("Přenos zrušen.", "Transfer cancelled."), null);
                        return;
                    }

                    String ack = in.readUTF();
                    if (MSG_DONE.equals(ack)) {
                        upsertPeer(peer.withEndpoint(host, port));
                        listener.onTransferFinished(true, peer.name(), fileName,
                                tr("Odesláno a ověřeno (SHA-256).", "Sent and verified (SHA-256)."), filePath);
                    } else {
                        listener.onTransferFinished(false, peer.name(), fileName,
                                tr("Kontrolní součet nesedí.", "Checksum mismatch."), null);
                    }
                } finally {
                    activeSocket.set(null);
                }
            } catch (Exception e) {
                boolean cancelled = cancelRequested.get();
                listener.onTransferFinished(false, peer.name(), fileName,
                        cancelled ? tr("Přenos zrušen.", "Transfer cancelled.")
                                : tr("Chyba odesílání: ", "Send failed: ") + e.getMessage(),
                        null);
            }
        });
    }

    /** Downloads a one-time HTTP Browser QR link from the phone directly into Downloads/Dropr. */
    public void downloadBrowserQrLink(String rawUrl) {
        executor.submit(() -> {
            cancelRequested.set(false);
            String target = rawUrl == null ? "" : rawUrl.trim();
            if (!target.startsWith("http://") && !target.startsWith("https://")) {
                listener.onTransferFinished(false, "Browser QR", "link",
                        tr("Neplatný HTTP odkaz.", "Invalid HTTP link."), null);
                return;
            }
            String dlUrl = target.endsWith("/download") ? target : target.replaceAll("/+$", "") + "/download";
            HttpURLConnection conn = null;
            Path temp = null;
            try {
                conn = (HttpURLConnection) URI.create(dlUrl).toURL().openConnection();
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(30_000);
                conn.setRequestMethod("GET");
                int code = conn.getResponseCode();
                if (code != 200) {
                    listener.onTransferFinished(false, "Browser QR", "download",
                            tr("Odkaz vypršel nebo není dostupný (HTTP " + code + ").", "Link expired or unavailable (HTTP " + code + ")."), null);
                    return;
                }
                String fileName = parseFilenameFromContentDisposition(conn.getHeaderField("Content-Disposition"));
                long total = conn.getContentLengthLong();
                Files.createDirectories(downloadDir);
                temp = downloadDir.resolve(".dropr-dl-" + System.nanoTime() + ".part");
                long startNs = System.nanoTime();
                long copied = 0L;
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp))) {
                    byte[] buf = new byte[CHUNK_SIZE_BYTES];
                    while (!cancelRequested.get()) {
                        int n = in.read(buf);
                        if (n <= 0) break;
                        out.write(buf, 0, n);
                        copied += n;
                        long bps = computeSpeed(copied, startNs);
                        listener.onProgress(new TransferProgress("Browser QR", fileName, copied, Math.max(total, copied), bps, true, false));
                    }
                }
                if (cancelRequested.get()) {
                    Files.deleteIfExists(temp);
                    listener.onTransferFinished(false, "Browser QR", fileName,
                            tr("Stahování zrušeno.", "Download cancelled."), null);
                    return;
                }
                Path dest = uniqueDestination(downloadDir, fileName);
                Files.move(temp, dest, StandardCopyOption.REPLACE_EXISTING);
                listener.onTransferFinished(true, "Browser QR", dest.getFileName().toString(),
                        tr("Uloženo do ", "Saved to ") + dest, dest);
            } catch (Exception e) {
                if (temp != null) {
                    try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
                }
                listener.onTransferFinished(false, "Browser QR", "download",
                        tr("Chyba stahování: ", "Download failed: ") + e.getMessage(), null);
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void handleIncoming(SSLSocket socket) {
        activeSocket.set(socket);
        try (SSLSocket s = socket) {
            s.setSoTimeout(75_000);
            Certificate[] certs = s.getSession().getPeerCertificates();
            if (certs == null || certs.length == 0) return;
            Certificate peerCert = certs[0];
            String peerFp = sha256Hex(peerCert.getEncoded());
            String remoteIp = s.getInetAddress() != null ? s.getInetAddress().getHostAddress() : "";

            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));

            String msgType = in.readUTF();
            if (MSG_PAIR.equals(msgType)) {
                handleIncomingPair(in, out, peerFp, peerCert.getPublicKey().getEncoded(), remoteIp);
            } else if (MSG_OFFER.equals(msgType)) {
                handleIncomingOffer(in, out, peerFp, remoteIp);
            }
        } catch (Exception ignored) {
        } finally {
            activeSocket.compareAndSet(socket, null);
        }
    }

    private void handleIncomingPair(
            DataInputStream in,
            DataOutputStream out,
            String peerFp,
            byte[] peerPubKey,
            String remoteIp
    ) throws IOException {
        String peerId = in.readUTF();
        String peerName = sanitizeName(in.readUTF());
        String token = in.readUTF();

        String code = deriveSixDigitCode(publicKeyBytes, peerPubKey, token);
        out.writeUTF(droprId);
        out.writeUTF(deviceName);
        out.flush();

        boolean approved = listener.confirmPairing(peerId, peerName, peerFp, code, true);
        out.writeUTF(approved ? MSG_ACCEPT : MSG_DECLINE);
        out.flush();

        if (approved) {
            String peerAck = in.readUTF();
            if (MSG_ACCEPT.equals(peerAck)) {
                this.activePairingToken = null;
                PairedPeer peer = new PairedPeer(peerId, peerName, peerFp, remoteIp, 0, false, System.currentTimeMillis());
                upsertPeer(peer);
                listener.onStatus(tr("Spárováno s " + peerName, "Paired with " + peerName));
            }
        }
    }

    private void handleIncomingOffer(
            DataInputStream in,
            DataOutputStream out,
            String peerFp,
            String remoteIp
    ) throws IOException {
        PairedPeer peer = findPeerByFingerprint(peerFp);
        if (peer == null) {
            out.writeUTF(MSG_DECLINE);
            out.flush();
            return;
        }
        String fileName = sanitizeFileName(in.readUTF());
        /* mimeType */ in.readUTF();
        long sizeBytes = in.readLong();
        String expectedSha = in.readUTF();

        boolean accepted = peer.autoAccept() || listener.confirmIncomingFile(peer.name(), fileName, sizeBytes);
        if (!accepted) {
            out.writeUTF(MSG_DECLINE);
            out.flush();
            listener.onTransferFinished(false, peer.name(), fileName,
                    tr("Příchozí přenos odmítnut.", "Incoming transfer declined."), null);
            return;
        }

        cancelRequested.set(false);
        Files.createDirectories(downloadDir);
        Path partFile = downloadDir.resolve(".dropr-" + safeShaPrefix(expectedSha) + ".droprpart");
        long resumeOffset = safeResumeOffset(Files.exists(partFile) ? Files.size(partFile) : 0L, sizeBytes);
        if (resumeOffset > 0L) {
            try (RandomAccessFile raf = new RandomAccessFile(partFile.toFile(), "rw")) {
                raf.setLength(resumeOffset);
            } catch (IOException e) {
                Files.deleteIfExists(partFile);
                resumeOffset = 0L;
            }
        }
        if (resumeOffset > 0L) {
            out.writeUTF(MSG_ACCEPT_RESUME);
            out.writeLong(resumeOffset);
        } else {
            out.writeUTF(MSG_ACCEPT);
        }
        out.flush();

        long remaining = Math.max(0L, sizeBytes - resumeOffset);
        long startNs = System.nanoTime();
        boolean resumed = resumeOffset > 0L;
        try (FileOutputStream fos = new FileOutputStream(partFile.toFile(), resumed)) {
            BufferedOutputStream bos = new BufferedOutputStream(fos);
            byte[] buf = new byte[CHUNK_SIZE_BYTES];
            long copied = 0L;
            while (copied < remaining && !cancelRequested.get()) {
                int maxRead = (int) Math.min(buf.length, remaining - copied);
                int n = in.read(buf, 0, maxRead);
                if (n <= 0) break;
                bos.write(buf, 0, n);
                copied += n;
                long totalRecv = resumeOffset + copied;
                long bps = computeSpeed(copied, startNs);
                listener.onProgress(new TransferProgress(peer.name(), fileName, totalRecv, sizeBytes, bps, true, resumed));
            }
            bos.flush();
        }

        if (cancelRequested.get()) {
            Files.deleteIfExists(partFile);
            listener.onTransferFinished(false, peer.name(), fileName,
                    tr("Přenos zrušen.", "Transfer cancelled."), null);
            return;
        }

        String actualSha = sha256FileHex(partFile);
        if (!constantTimeEqualsHex(actualSha, expectedSha)) {
            Files.deleteIfExists(partFile);
            out.writeUTF(MSG_FAIL);
            out.flush();
            listener.onTransferFinished(false, peer.name(), fileName,
                    tr("Kontrolní součet nesedí. Dočasný soubor smazán.", "Checksum mismatch. Temporary file deleted."), null);
            return;
        }

        Path dest = uniqueDestination(downloadDir, fileName);
        Files.move(partFile, dest, StandardCopyOption.REPLACE_EXISTING);
        if (!isBlank(remoteIp) && isBlank(peer.lastHost())) {
            upsertPeer(peer.withEndpoint(remoteIp, peer.lastPort()));
        }
        out.writeUTF(MSG_DONE);
        out.flush();
        listener.onTransferFinished(true, peer.name(), dest.getFileName().toString(),
                tr("Uloženo do ", "Saved to ") + dest, dest);
    }

    private PairedPeer findPeerByFingerprint(String fp) {
        for (PairedPeer p : pairedPeers) {
            if (constantTimeEqualsHex(p.fingerprintSha256(), fp)) return p;
        }
        return null;
    }

    private void upsertPeer(PairedPeer peer) {
        for (int i = 0; i < pairedPeers.size(); i++) {
            if (pairedPeers.get(i).droprId().equals(peer.droprId())) {
                pairedPeers.set(i, peer);
                savePeers();
                listener.onPeersChanged(getPairedPeers());
                return;
            }
        }
        pairedPeers.add(peer);
        savePeers();
        listener.onPeersChanged(getPairedPeers());
    }

    private void loadPeers() {
        pairedPeers.clear();
        if (!Files.exists(peersPath)) return;
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(peersPath)) {
            props.load(in);
            int count = Integer.parseInt(props.getProperty("count", "0"));
            for (int i = 0; i < count; i++) {
                String id = props.getProperty("p." + i + ".id", "");
                String name = props.getProperty("p." + i + ".name", id);
                String fp = props.getProperty("p." + i + ".fp", "");
                String host = props.getProperty("p." + i + ".host", "");
                int port = Integer.parseInt(props.getProperty("p." + i + ".port", "0"));
                boolean auto = Boolean.parseBoolean(props.getProperty("p." + i + ".auto", "false"));
                long seen = Long.parseLong(props.getProperty("p." + i + ".seen", "0"));
                if (!id.isBlank() && !fp.isBlank()) {
                    pairedPeers.add(new PairedPeer(id, name, fp, host, port, auto, seen));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void savePeers() {
        Properties props = new Properties();
        props.setProperty("count", String.valueOf(pairedPeers.size()));
        for (int i = 0; i < pairedPeers.size(); i++) {
            PairedPeer p = pairedPeers.get(i);
            props.setProperty("p." + i + ".id", p.droprId());
            props.setProperty("p." + i + ".name", p.name());
            props.setProperty("p." + i + ".fp", p.fingerprintSha256());
            props.setProperty("p." + i + ".host", p.lastHost() == null ? "" : p.lastHost());
            props.setProperty("p." + i + ".port", String.valueOf(p.lastPort()));
            props.setProperty("p." + i + ".auto", String.valueOf(p.autoAccept()));
            props.setProperty("p." + i + ".seen", String.valueOf(p.lastSeenMs()));
        }
        try (OutputStream out = Files.newOutputStream(peersPath)) {
            props.store(out, "Dropr Desktop paired peers");
        } catch (IOException ignored) {
        }
    }

    private SSLContext buildPairingSslContext(Consumer<String> onPeerFp) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, KEYSTORE_PASS);
        TrustManager tm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                capture(chain);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                capture(chain);
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }

            private void capture(X509Certificate[] chain) throws CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new CertificateException("Missing peer certificate");
                }
                onPeerFp.accept(sha256Hex(chain[0].getEncoded()));
            }
        };
        SSLContext ctx = SSLContext.getInstance("TLSv1.3");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{tm}, RNG);
        return ctx;
    }

    private SSLContext buildPinnedSslContext(String expectedFpHex) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, KEYSTORE_PASS);
        TrustManager tm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                verify(chain);
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                verify(chain);
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }

            private void verify(X509Certificate[] chain) throws CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new CertificateException("Missing peer certificate");
                }
                String actual = sha256Hex(chain[0].getEncoded());
                if (!constantTimeEqualsHex(actual, expectedFpHex)) {
                    throw new CertificateException("Peer fingerprint mismatch");
                }
            }
        };
        SSLContext ctx = SSLContext.getInstance("TLSv1.3");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{tm}, RNG);
        return ctx;
    }

    private static KeyStore loadOrCreateKeyStore(Path path, String commonName) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        if (Files.exists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                ks.load(in, KEYSTORE_PASS);
                if (ks.containsAlias(KEY_ALIAS)) {
                    return ks;
                }
            }
        }
        ks.load(null, KEYSTORE_PASS);
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"), RNG);
        KeyPair kp = kpg.generateKeyPair();
        X509Certificate cert = buildSelfSignedX509("Dropr-" + commonName, kp);
        ks.setKeyEntry(KEY_ALIAS, kp.getPrivate(), KEYSTORE_PASS, new Certificate[]{cert});
        try (OutputStream out = Files.newOutputStream(path)) {
            ks.store(out, KEYSTORE_PASS);
        }
        return ks;
    }

    public static String deriveSixDigitCode(byte[] pubA, byte[] pubB, String token) {
        byte[] first;
        byte[] second;
        if (compareBytes(pubA, pubB) <= 0) {
            first = pubA;
            second = pubB;
        } else {
            first = pubB;
            second = pubA;
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(first);
            md.update((byte) 0x00);
            md.update(second);
            md.update((byte) 0x00);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] hash = md.digest();
            int value = (((hash[0] & 0x7F) << 24)
                    | ((hash[1] & 0xFF) << 16)
                    | ((hash[2] & 0xFF) << 8)
                    | (hash[3] & 0xFF)) % 1_000_000;
            return String.format(Locale.US, "%06d", value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String formatIdFromPublicKey(byte[] publicKeyBytes) {
        byte[] digest = sha256(publicKeyBytes);
        String b32 = encodeBase32(digest).substring(0, 16);
        return b32.substring(0, 4) + "-" + b32.substring(4, 8) + "-" + b32.substring(8, 12) + "-" + b32.substring(12, 16);
    }

    public static String generateOneTimeToken() {
        byte[] bytes = new byte[16];
        RNG.nextBytes(bytes);
        return toHex(bytes);
    }

    public static String findLocalLanIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                String name = nif.getName().toLowerCase(Locale.US);
                boolean preferred = name.startsWith("wlan") || name.startsWith("wifi") || name.startsWith("en") || name.startsWith("eth");
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress() && !addr.isLoopbackAddress()) {
                        if (preferred) return addr.getHostAddress();
                        if (fallback == null) fallback = addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback != null ? fallback : "127.0.0.1";
    }

    public static long safeResumeOffset(long existingPartBytes, long totalBytes) {
        if (existingPartBytes <= 0L || totalBytes <= 0L || existingPartBytes >= totalBytes) return 0L;
        return (existingPartBytes / CHUNK_SIZE_BYTES) * CHUNK_SIZE_BYTES;
    }

    public static String parseFilenameFromContentDisposition(String header) {
        if (header == null || header.isBlank()) return "dropr-download";
        int utfIdx = header.toLowerCase(Locale.US).indexOf("filename*=utf-8''");
        if (utfIdx >= 0) {
            String raw = header.substring(utfIdx + "filename*=utf-8''".length()).split(";")[0].trim();
            try {
                return sanitizeFileName(URLDecoder.decode(raw, StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        }
        int idx = header.toLowerCase(Locale.US).indexOf("filename=");
        if (idx >= 0) {
            String raw = header.substring(idx + "filename=".length()).split(";")[0].trim().replace("\"", "");
            return sanitizeFileName(raw);
        }
        return "dropr-download";
    }

    public static Path uniqueDestination(Path dir, String rawName) {
        String clean = sanitizeFileName(rawName);
        Path candidate = dir.resolve(clean);
        if (!Files.exists(candidate)) return candidate;
        int dot = clean.lastIndexOf('.');
        String stem = dot > 0 ? clean.substring(0, dot) : clean;
        String ext = dot > 0 ? clean.substring(dot) : "";
        int i = 1;
        while (true) {
            Path next = dir.resolve(stem + " (" + i + ")" + ext);
            if (!Files.exists(next)) return next;
            i++;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static boolean isCzech() {
        return "cs".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    public static String tr(String cs, String en) {
        return isCzech() ? cs : en;
    }

    public static String sha256Hex(byte[] data) {
        return toHex(sha256(data));
    }

    public static String sha256FileHex(Path path) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        byte[] buf = new byte[CHUNK_SIZE_BYTES];
        try (InputStream in = Files.newInputStream(path)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return toHex(md.digest());
    }

    public static boolean constantTimeEqualsHex(String a, String b) {
        if (a == null || b == null) return false;
        String na = a.toLowerCase(Locale.US).replace(":", "").trim();
        String nb = b.toLowerCase(Locale.US).replace(":", "").trim();
        if (na.isEmpty() || nb.isEmpty()) return false;
        return MessageDigest.isEqual(na.getBytes(StandardCharsets.US_ASCII), nb.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                out.append(BASE32.charAt((buffer >>> bits) & 0x1F));
            }
        }
        if (bits > 0) {
            out.append(BASE32.charAt((buffer << (5 - bits)) & 0x1F));
        }
        return out.toString();
    }

    private static int compareBytes(byte[] a, byte[] b) {
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int cmp = (a[i] & 0xFF) - (b[i] & 0xFF);
            if (cmp != 0) return cmp;
        }
        return a.length - b.length;
    }

    private static String sanitizeName(String raw) {
        if (raw == null || raw.isBlank()) return "PC";
        String s = raw.trim().replaceAll("[\\r\\n]", "");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }

    private static String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) return "file";
        String base = raw.replace('/', '_').replace('\\', '_').replaceAll("[\\r\\n\\x00]", "").trim();
        if (base.equals(".") || base.equals("..") || base.isBlank()) return "file";
        return base;
    }

    private static String safeShaPrefix(String sha) {
        String clean = sha == null ? "" : sha.replaceAll("[^a-fA-F0-9]", "");
        return clean.isEmpty() ? "part" : clean.substring(0, Math.min(16, clean.length()));
    }

    private static String guessMimeType(Path path) {
        try {
            String probed = Files.probeContentType(path);
            if (probed != null && !probed.isBlank()) return probed;
        } catch (IOException ignored) {
        }
        return "application/octet-stream";
    }

    private static long computeSpeed(long bytes, long startNs) {
        long elapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
        return (bytes * 1000L) / elapsedMs;
    }

    private static void skipFully(InputStream in, long count) throws IOException {
        long rem = count;
        byte[] buf = new byte[16 * 1024];
        while (rem > 0L) {
            long skipped = in.skip(rem);
            if (skipped > 0L) {
                rem -= skipped;
            } else {
                int r = in.read(buf, 0, (int) Math.min(buf.length, rem));
                if (r <= 0) break;
                rem -= r;
            }
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) continue;
            String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
            String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            map.put(k, v);
        }
        return map;
    }

    private static String urlEnc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static X509Certificate buildSelfSignedX509(String commonName, KeyPair kp) throws Exception {
        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 60_000L);
        Date notAfter = new Date(now + 365L * 24 * 60 * 60 * 1000L);
        BigInteger serial = new BigInteger(63, RNG).add(BigInteger.ONE);

        byte[] ecdsaSha256 = derSequence(derOid(new int[]{1, 2, 840, 10045, 4, 3, 2}));
        byte[] version = derTagged(0, derInteger(BigInteger.valueOf(2)));
        byte[] cnAttr = derSet(derSequence(derOid(new int[]{2, 5, 4, 3}), derUtf8(commonName)));
        byte[] name = derSequence(cnAttr);
        byte[] validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter));
        byte[] tbs = derSequence(version, derInteger(serial), ecdsaSha256, name, validity, name, kp.getPublic().getEncoded());

        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] certBytes = derSequence(tbs, ecdsaSha256, derBitString(sig.sign()));
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certBytes));
    }

    private static byte[] derLength(int len) {
        if (len < 128) return new byte[]{(byte) len};
        byte[] raw = BigInteger.valueOf(len).toByteArray();
        int start = 0;
        while (start < raw.length - 1 && raw[start] == 0) start++;
        int count = raw.length - start;
        byte[] out = new byte[1 + count];
        out[0] = (byte) (0x80 | count);
        System.arraycopy(raw, start, out, 1, count);
        return out;
    }

    private static byte[] wrapDer(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        byte[] len = derLength(content.length);
        out.write(len, 0, len.length);
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static byte[] derSequence(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return wrapDer(0x30, out.toByteArray());
    }

    private static byte[] derSet(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return wrapDer(0x31, out.toByteArray());
    }

    private static byte[] derTagged(int tagNum, byte[] content) {
        return wrapDer(0xA0 | tagNum, content);
    }

    private static byte[] derInteger(BigInteger v) {
        return wrapDer(0x02, v.toByteArray());
    }

    private static byte[] derBitString(byte[] content) {
        byte[] padded = new byte[content.length + 1];
        System.arraycopy(content, 0, padded, 1, content.length);
        return wrapDer(0x03, padded);
    }

    private static byte[] derUtf8(String value) {
        return wrapDer(0x0C, value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derUtcTime(Date date) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return wrapDer(0x17, fmt.format(date).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] derOid(int[] arcs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int v = arcs[i];
            List<Integer> stack = new ArrayList<>();
            stack.add(v & 0x7F);
            v >>>= 7;
            while (v > 0) {
                stack.add((v & 0x7F) | 0x80);
                v >>>= 7;
            }
            for (int j = stack.size() - 1; j >= 0; j--) {
                out.write(stack.get(j));
            }
        }
        return wrapDer(0x06, out.toByteArray());
    }
}
