import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Self-contained protocol and real mTLS 1.3 loopback integration test for Dropr Desktop.
 */
public final class DroprDesktopTest {
    public static void main(String[] args) throws Exception {
        testIdAndCodeParity();
        testTicketParsing();
        testResumeOffsetAndFilenames();
        testQrCodeGeneration();
        testRoomCodeNormalization();
        testRealMutualTlsPairAndTransfer();
        System.out.println("ALL DROPR DESKTOP TESTS PASSED (6/6)");
    }

    private static void testIdAndCodeParity() {
        byte[] a = "key-alpha".getBytes(StandardCharsets.UTF_8);
        byte[] b = "key-beta".getBytes(StandardCharsets.UTF_8);
        String id = DroprProtocol.formatIdFromPublicKey(a);
        if (!id.matches("^[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}$")) {
            throw new AssertionError("Bad Dropr ID format: " + id);
        }
        String c1 = DroprProtocol.deriveSixDigitCode(a, b, "tok123");
        String c2 = DroprProtocol.deriveSixDigitCode(b, a, "tok123");
        if (!c1.equals(c2) || !c1.matches("^[0-9]{6}$")) {
            throw new AssertionError("Pairing code mismatch or invalid: " + c1 + " vs " + c2);
        }
    }

    private static void testTicketParsing() {
        DroprProtocol.PairingTicket orig = new DroprProtocol.PairingTicket(
                "DRP7-K2Q9-M4XA-BC3D", "Vojta PC", "abcdef123456", "192.168.1.50", 42424);
        DroprProtocol.PairingTicket parsed = DroprProtocol.PairingTicket.parse(orig.toUriString());
        if (parsed == null || !parsed.equals(orig)) {
            throw new AssertionError("Pairing ticket roundtrip failed: " + parsed);
        }
        DroprProtocol.HotspotTicket hs = DroprProtocol.HotspotTicket.parse(
                "dropr://hs?s=DroprNet&p=Secret1234&port=50505&fp=deadbeef&tok=tok99");
        if (hs == null || !"DroprNet".equals(hs.ssid()) || hs.port() != 50505) {
            throw new AssertionError("Hotspot ticket parse failed");
        }
    }

    private static void testResumeOffsetAndFilenames() {
        long chunk = DroprProtocol.CHUNK_SIZE_BYTES;
        if (DroprProtocol.safeResumeOffset(chunk + 1234, chunk * 4) != chunk) {
            throw new AssertionError("Expected resume offset aligned to chunk boundary");
        }
        if (DroprProtocol.safeResumeOffset(chunk * 4, chunk * 4) != 0L) {
            throw new AssertionError("Expected 0 resume offset when part >= total");
        }
        String cz = DroprProtocol.parseFilenameFromContentDisposition(
                "attachment; filename=\"zprava.pdf\"; filename*=UTF-8''zpr%C3%A1va_%C4%8De%C5%A1tina.pdf");
        if (!"zpráva_čeština.pdf".equals(cz)) {
            throw new AssertionError("Czech filename decode failed: " + cz);
        }
    }

    private static void testQrCodeGeneration() {
        String uri = "dropr://pair?id=DRP7-K2Q9-M4XA-BC3D&name=Vojta+PC&tok=abcdef123456&host=192.168.1.50&port=42424";
        boolean[][] m = QrCodeGenerator.encode(uri);
        int n = m.length;
        if (n < 21 || (n - 17) % 4 != 0 || m[0].length != n) {
            throw new AssertionError("Invalid QR dimensions: " + n);
        }
        // Check top-left finder pattern center (3x3 dark block at 2..4, 2..4) and dark module
        if (!m[0][0] || !m[3][3] || !m[0][6] || m[1][1] || !m[n - 8][8]) {
            throw new AssertionError("QR finder or dark module check failed");
        }
        BufferedImage img = QrCodeGenerator.renderToImage(uri, 232, Color.BLACK, Color.WHITE);
        if (img.getWidth() < 100 || img.getWidth() != img.getHeight()) {
            throw new AssertionError("Invalid rendered QR image size: " + img.getWidth() + "x" + img.getHeight());
        }
        // Also test UTF-8 Czech text (version 7+ with version info bits)
        String longText = "Příliš žluťoučký kůň úpěl ďábelské ódy — https://dropr.local/test?token=1234567890abcdef1234567890abcdef";
        boolean[][] mLong = QrCodeGenerator.encode(longText);
        if (mLong.length < 45) {
            throw new AssertionError("Expected version 7+ for long UTF-8 payload, got size " + mLong.length);
        }
    }

    private static void testRoomCodeNormalization() {
        if (!"A7K9M2".equals(DroprDesktopApp.normalizeRoomCode("a7k-9m2"))) {
            throw new AssertionError("Room code normalize failed");
        }
        if (DroprDesktopApp.normalizeRoomCode("0O1I-AB") != null) {
            throw new AssertionError("Ambiguous chars should be rejected");
        }
    }

    private static void testRealMutualTlsPairAndTransfer() throws Exception {
        Path tmp = Files.createTempDirectory("dropr-desktop-test-");
        CountDownLatch pairedLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(1);
        AtomicReference<String> codeA = new AtomicReference<>("");
        AtomicReference<String> codeB = new AtomicReference<>("");
        AtomicReference<Path> savedRef = new AtomicReference<>();
        AtomicBoolean transferOk = new AtomicBoolean(false);

        DroprProtocol receiver = new DroprProtocol(
                tmp.resolve("rx-cfg"),
                tmp.resolve("rx-dl"),
                "Receiver-PC",
                new DroprProtocol.Listener() {
                    @Override public boolean confirmPairing(String id, String name, String fp, String code, boolean inc) {
                        codeB.set(code);
                        return true;
                    }
                    @Override public boolean confirmIncomingFile(String sender, String file, long size) { return true; }
                    @Override public void onProgress(DroprProtocol.TransferProgress p) {}
                    @Override public void onTransferFinished(boolean ok, String peer, String file, String msg, Path saved) {
                        transferOk.set(ok);
                        savedRef.set(saved);
                        doneLatch.countDown();
                    }
                    @Override public void onPeersChanged(List<DroprProtocol.PairedPeer> peers) {}
                    @Override public void onStatus(String message) {}
                }
        );

        DroprProtocol sender = new DroprProtocol(
                tmp.resolve("tx-cfg"),
                tmp.resolve("tx-dl"),
                "Sender-PC",
                new DroprProtocol.Listener() {
                    @Override public boolean confirmPairing(String id, String name, String fp, String code, boolean inc) {
                        codeA.set(code);
                        return true;
                    }
                    @Override public boolean confirmIncomingFile(String sender, String file, long size) { return false; }
                    @Override public void onProgress(DroprProtocol.TransferProgress p) {}
                    @Override public void onTransferFinished(boolean ok, String peer, String file, String msg, Path saved) {}
                    @Override public void onPeersChanged(List<DroprProtocol.PairedPeer> peers) {}
                    @Override public void onStatus(String message) {}
                }
        );

        try {
            int port = receiver.startServer("127.0.0.1");
            AtomicReference<DroprProtocol.PairedPeer> peerRef = new AtomicReference<>();
            sender.initiatePairing("127.0.0.1", port, "test-token-42", peer -> {
                peerRef.set(peer);
                pairedLatch.countDown();
            });
            if (!pairedLatch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Pairing timed out");
            }
            if (codeA.get().isEmpty() || !codeA.get().equals(codeB.get())) {
                throw new AssertionError("6-digit codes differed: " + codeA.get() + " vs " + codeB.get());
            }

            // Send > 256 KB file with Czech characters in filename
            byte[] payload = new byte[DroprProtocol.CHUNK_SIZE_BYTES + 19_500];
            for (int i = 0; i < payload.length; i++) payload[i] = (byte) ((i * 31) & 0xFF);
            Path srcFile = tmp.resolve("příloha_test.bin");
            Files.write(srcFile, payload);

            sender.sendFile(peerRef.get(), srcFile, "127.0.0.1", port);
            if (!doneLatch.await(15, TimeUnit.SECONDS)) {
                throw new AssertionError("Transfer timed out");
            }
            if (!transferOk.get() || savedRef.get() == null) {
                throw new AssertionError("Transfer failed");
            }
            byte[] received = Files.readAllBytes(savedRef.get());
            if (!Arrays.equals(payload, received)) {
                throw new AssertionError("Received bytes mismatch");
            }
        } finally {
            receiver.stopServer();
            sender.stopServer();
        }
    }
}
