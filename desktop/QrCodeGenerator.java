import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pure-Java, zero-dependency ISO/IEC 18004 QR Code generator (Byte mode, EC Level M, Versions 1-12).
 * Supports up to ~287 UTF-8 bytes, ideal for dropr://pair URIs, http:// links, and custom text.
 */
public final class QrCodeGenerator {
    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11D;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    // Version specs for EC Level M (versions 1..12):
    // {totalDataCw, ecCwPerBlock, g1Blocks, g1DataCw, g2Blocks, g2DataCw}
    private static final int[][] VERSION_SPECS_M = {
            null,
            {16, 10, 1, 16, 0, 0},   // V1 (21x21)
            {28, 16, 1, 28, 0, 0},   // V2 (25x25)
            {44, 26, 1, 44, 0, 0},   // V3 (29x29)
            {64, 18, 2, 32, 0, 0},   // V4 (33x33)
            {86, 24, 2, 43, 0, 0},   // V5 (37x37)
            {108, 16, 4, 27, 0, 0},  // V6 (41x41)
            {124, 18, 4, 31, 0, 0},  // V7 (45x45)
            {154, 22, 2, 38, 2, 39}, // V8 (49x49)
            {182, 22, 3, 36, 2, 37}, // V9 (53x53)
            {216, 26, 4, 43, 1, 44}, // V10 (57x57)
            {254, 30, 1, 50, 4, 51}, // V11 (61x61)
            {290, 22, 6, 36, 2, 37}, // V12 (65x65)
    };

    private static final int[][] ALIGNMENT_POS = {
            null,
            {},
            {6, 18},
            {6, 22},
            {6, 26},
            {6, 30},
            {6, 34},
            {6, 22, 38},
            {6, 24, 42},
            {6, 26, 46},
            {6, 28, 50},
            {6, 30, 54},
            {6, 32, 58},
    };

    private QrCodeGenerator() {}

    /**
     * Encodes the given UTF-8 string into a QR code matrix (true = dark module).
     */
    public static boolean[][] encode(String text) {
        if (text == null) text = "";
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);

        int version = -1;
        for (int v = 1; v < VERSION_SPECS_M.length; v++) {
            int countBits = v <= 9 ? 8 : 16;
            int headerBits = 4 + countBits;
            int capacityBytes = VERSION_SPECS_M[v][0];
            if (headerBits + utf8.length * 8 <= capacityBytes * 8) {
                version = v;
                break;
            }
        }
        if (version < 0) {
            throw new IllegalArgumentException("Text too long for QR v1-12 (" + utf8.length + " bytes)");
        }

        int[] spec = VERSION_SPECS_M[version];
        int totalDataCw = spec[0];
        int ecCwPerBlock = spec[1];
        int g1Blocks = spec[2];
        int g1DataCw = spec[3];
        int g2Blocks = spec[4];
        int g2DataCw = spec[5];

        // 1. Build bit stream: Byte mode (0100) + char count + payload + terminator + padding
        BitBuffer bits = new BitBuffer();
        bits.append(0b0100, 4);
        bits.append(utf8.length, version <= 9 ? 8 : 16);
        for (byte b : utf8) {
            bits.append(b & 0xFF, 8);
        }
        int totalDataBits = totalDataCw * 8;
        int terminator = Math.min(4, totalDataBits - bits.length());
        bits.append(0, terminator);
        while (bits.length() % 8 != 0) {
            bits.append(0, 1);
        }
        byte[] dataCw = new byte[totalDataCw];
        byte[] rawBytes = bits.toByteArray();
        System.arraycopy(rawBytes, 0, dataCw, 0, rawBytes.length);
        boolean padToggle = true;
        for (int i = rawBytes.length; i < totalDataCw; i++) {
            dataCw[i] = (byte) (padToggle ? 0xEC : 0x11);
            padToggle = !padToggle;
        }

        // 2. Split into blocks and compute Reed-Solomon EC codewords
        int totalBlocks = g1Blocks + g2Blocks;
        byte[][] dataBlocks = new byte[totalBlocks][];
        byte[][] ecBlocks = new byte[totalBlocks][];
        int offset = 0;
        for (int b = 0; b < totalBlocks; b++) {
            int len = b < g1Blocks ? g1DataCw : g2DataCw;
            dataBlocks[b] = Arrays.copyOfRange(dataCw, offset, offset + len);
            ecBlocks[b] = rsComputeRemainder(dataBlocks[b], ecCwPerBlock);
            offset += len;
        }

        // 3. Interleave data and EC codewords
        List<Byte> interleaved = new ArrayList<>(totalDataCw + totalBlocks * ecCwPerBlock);
        int maxDataLen = Math.max(g1DataCw, g2DataCw);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    interleaved.add(dataBlocks[b][i]);
                }
            }
        }
        for (int i = 0; i < ecCwPerBlock; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                interleaved.add(ecBlocks[b][i]);
            }
        }

        // 4. Build function modules matrix
        int size = version * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFinderPatterns(modules, isFunction, size);
        drawAlignmentPatterns(modules, isFunction, version);
        drawTimingPatterns(modules, isFunction, size);
        // Dark module
        modules[size - 8][8] = true;
        isFunction[size - 8][8] = true;
        // Reserve format info areas
        reserveFormatAndVersion(isFunction, size, version);

        // 5. Place data bits in zig-zag
        placeDataBits(modules, isFunction, size, interleaved);

        // 6. Try all 8 masks and pick lowest penalty
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestModules = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyMatrix(modules);
            applyMask(candidate, isFunction, size, mask);
            drawFormatBits(candidate, size, mask);
            if (version >= 7) {
                drawVersionBits(candidate, size, version);
            }
            int penalty = computePenalty(candidate, size);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestModules = candidate;
            }
        }

        return bestModules;
    }

    /**
     * Renders a QR code to a crisp BufferedImage with quiet zone.
     */
    public static BufferedImage renderToImage(String text, int targetSizePx, Color fg, Color bg) {
        boolean[][] matrix = encode(text);
        int n = matrix.length;
        int quiet = 4;
        int totalModules = n + quiet * 2;
        int scale = Math.max(1, targetSizePx / totalModules);
        int imgSize = totalModules * scale;

        BufferedImage img = new BufferedImage(imgSize, imgSize, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(bg);
        g.fillRect(0, 0, imgSize, imgSize);
        g.setColor(fg);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (matrix[y][x]) {
                    g.fillRect((x + quiet) * scale, (y + quiet) * scale, scale, scale);
                }
            }
        }
        g.dispose();
        return img;
    }

    private static void drawFinderPatterns(boolean[][] m, boolean[][] fn, int size) {
        int[][] origins = {{0, 0}, {0, size - 7}, {size - 7, 0}};
        for (int[] o : origins) {
            int r0 = o[0];
            int c0 = o[1];
            for (int dr = -1; dr <= 7; dr++) {
                for (int dc = -1; dc <= 7; dc++) {
                    int r = r0 + dr;
                    int c = c0 + dc;
                    if (r < 0 || r >= size || c < 0 || c >= size) continue;
                    boolean dark = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6
                            && (dr == 0 || dr == 6 || dc == 0 || dc == 6
                            || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                    m[r][c] = dark;
                    fn[r][c] = true;
                }
            }
        }
    }

    private static void drawAlignmentPatterns(boolean[][] m, boolean[][] fn, int version) {
        int[] pos = ALIGNMENT_POS[version];
        if (pos.length == 0) return;
        for (int r : pos) {
            for (int c : pos) {
                if (fn[r][c]) continue; // Skip corners overlapping finder patterns
                for (int dr = -2; dr <= 2; dr++) {
                    for (int dc = -2; dc <= 2; dc++) {
                        boolean dark = Math.max(Math.abs(dr), Math.abs(dc)) != 1;
                        m[r + dr][c + dc] = dark;
                        fn[r + dr][c + dc] = true;
                    }
                }
            }
        }
    }

    private static void drawTimingPatterns(boolean[][] m, boolean[][] fn, int size) {
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i % 2 == 0);
            if (!fn[6][i]) {
                m[6][i] = dark;
                fn[6][i] = true;
            }
            if (!fn[i][6]) {
                m[i][6] = dark;
                fn[i][6] = true;
            }
        }
    }

    private static void reserveFormatAndVersion(boolean[][] fn, int size, int version) {
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                fn[8][i] = true;
                fn[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
        if (version >= 7) {
            for (int i = 0; i < 6; i++) {
                for (int j = 0; j < 3; j++) {
                    fn[i][size - 11 + j] = true;
                    fn[size - 11 + j][i] = true;
                }
            }
        }
    }

    private static void placeDataBits(boolean[][] m, boolean[][] fn, int size, List<Byte> bytes) {
        int bitIdx = 0;
        int totalBits = bytes.size() * 8;
        boolean upward = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                int r = upward ? (size - 1 - vert) : vert;
                for (int dx = 0; dx < 2; dx++) {
                    int c = right - dx;
                    if (!fn[r][c]) {
                        boolean bit = false;
                        if (bitIdx < totalBits) {
                            int b = bytes.get(bitIdx >>> 3) & 0xFF;
                            bit = ((b >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        m[r][c] = bit;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static void applyMask(boolean[][] m, boolean[][] fn, int size, int mask) {
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (fn[r][c]) continue;
                boolean invert = switch (mask) {
                    case 0 -> (r + c) % 2 == 0;
                    case 1 -> r % 2 == 0;
                    case 2 -> c % 3 == 0;
                    case 3 -> (r + c) % 3 == 0;
                    case 4 -> (r / 2 + c / 3) % 2 == 0;
                    case 5 -> ((r * c) % 2 + (r * c) % 3) == 0;
                    case 6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0;
                    case 7 -> (((r + c) % 2 + (r * c) % 3) % 2) == 0;
                    default -> false;
                };
                if (invert) m[r][c] = !m[r][c];
            }
        }
    }

    private static void drawFormatBits(boolean[][] m, int size, int mask) {
        // EC Level M = 00
        int data = mask; // (0b00 << 3) | mask
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) m[8][i] = ((bits >>> i) & 1) != 0;
        m[8][7] = ((bits >>> 6) & 1) != 0;
        m[8][8] = ((bits >>> 7) & 1) != 0;
        m[7][8] = ((bits >>> 8) & 1) != 0;
        for (int i = 9; i < 15; i++) m[14 - i][8] = ((bits >>> i) & 1) != 0;

        for (int i = 0; i < 7; i++) m[size - 1 - i][8] = ((bits >>> i) & 1) != 0;
        for (int i = 7; i < 15; i++) m[8][size - 15 + i] = ((bits >>> i) & 1) != 0;
    }

    private static void drawVersionBits(boolean[][] m, int size, int version) {
        int rem = version;
        for (int i = 0; i < 12; i++) {
            rem = (rem << 1) ^ (((rem >>> 11) & 1) * 0x1F25);
        }
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean bit = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int b = i / 3;
            m[b][a] = bit;
            m[a][b] = bit;
        }
    }

    private static int computePenalty(boolean[][] m, int size) {
        int penalty = 0;
        // Rule 1: 5+ consecutive same-color modules in row/col
        for (int r = 0; r < size; r++) {
            int run = 1;
            for (int c = 1; c < size; c++) {
                if (m[r][c] == m[r][c - 1]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else {
                    run = 1;
                }
            }
        }
        for (int c = 0; c < size; c++) {
            int run = 1;
            for (int r = 1; r < size; r++) {
                if (m[r][c] == m[r - 1][c]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else {
                    run = 1;
                }
            }
        }
        // Rule 2: 2x2 blocks of same color
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean v = m[r][c];
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }
        // Rule 3: finder-like patterns 1:1:3:1:1 with 4 light modules
        for (int r = 0; r < size; r++) {
            for (int c = 0; c <= size - 11; c++) {
                if (matchesFinderLikeRow(m, r, c)) penalty += 40;
                if (matchesFinderLikeCol(m, c, r)) penalty += 40;
            }
        }
        // Rule 4: dark module ratio
        int dark = 0;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (m[r][c]) dark++;
            }
        }
        int total = size * size;
        int pctDiff = Math.abs(dark * 20 - total * 10) / total;
        penalty += pctDiff * 10;
        return penalty;
    }

    private static boolean matchesFinderLikeRow(boolean[][] m, int r, int c) {
        boolean p1 = m[r][c] && !m[r][c + 1] && m[r][c + 2] && m[r][c + 3] && m[r][c + 4] && !m[r][c + 5] && m[r][c + 6]
                && !m[r][c + 7] && !m[r][c + 8] && !m[r][c + 9] && !m[r][c + 10];
        boolean p2 = !m[r][c] && !m[r][c + 1] && !m[r][c + 2] && !m[r][c + 3]
                && m[r][c + 4] && !m[r][c + 5] && m[r][c + 6] && m[r][c + 7] && m[r][c + 8] && !m[r][c + 9] && m[r][c + 10];
        return p1 || p2;
    }

    private static boolean matchesFinderLikeCol(boolean[][] m, int r, int c) {
        boolean p1 = m[r][c] && !m[r + 1][c] && m[r + 2][c] && m[r + 3][c] && m[r + 4][c] && !m[r + 5][c] && m[r + 6][c]
                && !m[r + 7][c] && !m[r + 8][c] && !m[r + 9][c] && !m[r + 10][c];
        boolean p2 = !m[r][c] && !m[r + 1][c] && !m[r + 2][c] && !m[r + 3][c]
                && m[r + 4][c] && !m[r + 5][c] && m[r + 6][c] && m[r + 7][c] && m[r + 8][c] && !m[r + 9][c] && m[r + 10][c];
        return p1 || p2;
    }

    private static byte[] rsComputeRemainder(byte[] data, int degree) {
        byte[] gen = rsGenerator(degree);
        byte[] res = new byte[degree];
        for (byte b : data) {
            int factor = (b ^ res[0]) & 0xFF;
            System.arraycopy(res, 1, res, 0, degree - 1);
            res[degree - 1] = 0;
            if (factor != 0) {
                for (int i = 0; i < degree; i++) {
                    res[i] ^= (byte) gfMul(gen[i] & 0xFF, factor);
                }
            }
        }
        return res;
    }

    private static byte[] rsGenerator(int degree) {
        byte[] res = new byte[degree];
        res[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                res[j] = (byte) gfMul(res[j] & 0xFF, root);
                if (j + 1 < degree) {
                    res[j] ^= res[j + 1];
                }
            }
            root = gfMul(root, 2);
        }
        return res;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static boolean[][] copyMatrix(boolean[][] src) {
        boolean[][] out = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            out[i] = src[i].clone();
        }
        return out;
    }

    private static final class BitBuffer {
        private int bitLen = 0;
        private byte[] buf = new byte[64];

        void append(int val, int len) {
            for (int i = len - 1; i >= 0; i--) {
                if ((bitLen >>> 3) >= buf.length) {
                    buf = Arrays.copyOf(buf, buf.length * 2);
                }
                if (((val >>> i) & 1) != 0) {
                    buf[bitLen >>> 3] |= (byte) (1 << (7 - (bitLen & 7)));
                }
                bitLen++;
            }
        }

        int length() {
            return bitLen;
        }

        byte[] toByteArray() {
            return Arrays.copyOf(buf, (bitLen + 7) >>> 3);
        }
    }
}
