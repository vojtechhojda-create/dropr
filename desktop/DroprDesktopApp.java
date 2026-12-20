import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.MenuItem;
import java.awt.Point;
import java.awt.PopupMenu;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.plaf.basic.BasicScrollBarUI;

/**
 * Dropr Desktop — modern mobile-inspired rounded UI with:
 * - Left panel: Nearby / paired devices list + Settings button at bottom
 * - Right area: Dashboard with live statistics, built-in QR code generator, Room code, and quick send
 * - Rounded window chrome, orbital brand icon, System Tray + floating interactive notifications.
 */
public final class DroprDesktopApp {
    private static final Color SIDEBAR_BG = new Color(0x0B, 0x11, 0x1A);
    private static final Color BG = new Color(0x11, 0x18, 0x27);
    private static final Color CARD = new Color(0x1F, 0x29, 0x37);
    private static final Color CARD_ALT = new Color(0x27, 0x32, 0x44);
    private static final Color OUTLINE = new Color(0x37, 0x41, 0x51);
    private static final Color ACCENT = new Color(0x22, 0xC5, 0x5E);
    private static final Color ACCENT_SOFT = new Color(0x14, 0x35, 0x24);
    private static final Color ACCENT_DARK = new Color(0x05, 0x2E, 0x16);
    private static final Color TEXT = new Color(0xF9, 0xFA, 0xFB);
    private static final Color MUTED = new Color(0x9C, 0xA3, 0xAF);
    private static final Color DANGER = new Color(0xF8, 0x71, 0x71);

    private static final String VIEW_DASHBOARD = "dashboard";
    private static final String VIEW_SETTINGS = "settings";

    private static final String ROOM_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom ROOM_RNG = new SecureRandom();

    private final DroprProtocol protocol;
    private DroprMdns mdns;

    private final DefaultListModel<SidebarDeviceItem> sidebarDeviceModel = new DefaultListModel<>();
    private final DefaultListModel<ReceivedEntry> receivedModel = new DefaultListModel<>();
    private final Map<String, DroprMdns.DiscoveredPeer> onlinePeersById = new HashMap<>();

    private JFrame frame;
    private CardLayout rightCards;
    private JPanel rightPanel;
    private JButton settingsNavBtn;
    private JButton dashboardNavBtn;

    private JLabel sidebarNetLabel;
    private JLabel sidebarNameLabel;
    private JLabel statusLabel;
    private JLabel progressLabel;
    private JProgressBar progressBar;
    private JButton cancelBtn;

    private JPanel requestDrawer;
    private JLabel requestTitle;
    private JLabel requestBody;
    private JLabel requestCodeLabel;

    private JList<SidebarDeviceItem> sidebarDeviceList;
    private JCheckBox autoAcceptBox;

    // Dashboard Statistics
    private JLabel statPairedVal;
    private JLabel statPairedSub;
    private JLabel statReceivedVal;
    private JLabel statReceivedSub;
    private JLabel statSentVal;
    private JLabel statSentSub;
    private JLabel statNetVal;
    private JLabel statNetSub;

    private int receivedCount = 0;
    private long receivedBytes = 0;
    private int sentCount = 0;
    private long sentBytes = 0;

    // QR & Pairing
    private JLabel qrImageLabel;
    private JLabel qrCaptionLabel;
    private JTextField customQrField;
    private JButton qrModePairBtn;
    private JButton qrModeCustomBtn;
    private JPanel customQrInputRow;
    private JPanel pairQrActionsRow;
    private boolean customQrMode = false;
    private String currentPairingUri = "";
    private BufferedImage currentQrImage;

    private JLabel roomCodeDisplayLabel;
    private JTextField roomJoinField;
    private volatile String pendingJoinRoomCode;

    private JTextField settingsNameField;
    private JLabel settingsDownloadLabel;

    private TrayIcon trayIcon;
    private JDialog activePopupDialog;
    private CompletableFuture<Boolean> pendingDecision;

    private record ReceivedEntry(String peerName, String fileName, Path path) {
        @Override
        public String toString() {
            return peerName + "  →  " + fileName;
        }
    }

    private record SidebarDeviceItem(
            String droprId,
            String name,
            String host,
            int port,
            boolean paired,
            boolean online,
            boolean autoAccept,
            String roomCode,
            DroprProtocol.PairedPeer pairedRef,
            DroprMdns.DiscoveredPeer discoveredRef
    ) {}

    public static void main(String[] args) throws Exception {
        String defaultName = resolveHostname();
        boolean cli = false;
        for (String arg : args) {
            if ("--cli".equalsIgnoreCase(arg)) cli = true;
        }
        if (cli) {
            runCli(defaultName);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                new DroprDesktopApp(defaultName).startGui();
            } catch (Exception e) {
                System.err.println("GUI startup failed, switching to --cli: " + e.getMessage());
            }
        });
    }

    private DroprDesktopApp(String name) throws Exception {
        this.protocol = new DroprProtocol(
                DroprProtocol.defaultConfigDir(),
                DroprProtocol.defaultDownloadDir(),
                name,
                new UiListener()
        );
    }

    private void startGui() throws Exception {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }

        int port = protocol.startServer(null);
        String ip = DroprProtocol.findLocalLanIpv4();

        mdns = new DroprMdns(protocol.getDroprId(), protocol.getDeviceName(), port, peers ->
                SwingUtilities.invokeLater(() -> onMdnsDiscovered(peers))
        );
        mdns.start();

        frame = new JFrame("Dropr Desktop");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setUndecorated(true);
        frame.setBackground(new Color(0, 0, 0, 0));
        frame.setIconImages(createAppIcons());
        frame.setMinimumSize(new Dimension(940, 640));
        frame.setSize(1080, 730);
        frame.setLocationRelativeTo(null);

        // Rounded outer shell (mobile-like rounded window)
        RoundedPanel outerShell = new RoundedPanel(24, BG, OUTLINE);
        outerShell.setLayout(new BorderLayout(0, 0));

        outerShell.add(buildTitleBar(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 0));
        body.setOpaque(false);

        // Left Panel: Nearby Devices + Bottom Settings
        body.add(buildLeftPanel(ip, port), BorderLayout.WEST);

        // Right Area: Dashboard (QR + Stats) / Settings
        JPanel rightWorkspace = new JPanel(new BorderLayout(0, 12));
        rightWorkspace.setOpaque(false);
        rightWorkspace.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));

        rightCards = new CardLayout();
        rightPanel = new JPanel(rightCards);
        rightPanel.setOpaque(false);
        rightPanel.add(buildDashboardView(ip, port), VIEW_DASHBOARD);
        rightPanel.add(buildSettingsView(), VIEW_SETTINGS);

        rightWorkspace.add(rightPanel, BorderLayout.CENTER);
        rightWorkspace.add(buildBottomBar(port), BorderLayout.SOUTH);

        body.add(rightWorkspace, BorderLayout.CENTER);
        outerShell.add(body, BorderLayout.CENTER);
        installFileDropTarget(outerShell);

        frame.setContentPane(outerShell);
        rebuildSidebarDevices();
        refreshPairingQr();
        showRightView(VIEW_DASHBOARD);
        setupSystemTray();
        frame.setVisible(true);
    }

    // ==================== LEFT PANEL (NEARBY DEVICES + BOTTOM SETTINGS) ====================

    private JPanel buildLeftPanel(String ip, int port) {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBackground(SIDEBAR_BG);
        panel.setPreferredSize(new Dimension(286, 0));
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, OUTLINE),
                BorderFactory.createEmptyBorder(16, 14, 16, 14)
        ));

        // Top: Brand + Dashboard pill
        JPanel topBox = new JPanel();
        topBox.setOpaque(false);
        topBox.setLayout(new BoxLayout(topBox, BoxLayout.Y_AXIS));

        JPanel brandRow = new JPanel(new BorderLayout(10, 0));
        brandRow.setOpaque(false);
        brandRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        BrandLogoIcon logo = new BrandLogoIcon(38);
        JPanel brandTxt = new JPanel();
        brandTxt.setOpaque(false);
        brandTxt.setLayout(new BoxLayout(brandTxt, BoxLayout.Y_AXIS));

        sidebarNameLabel = new JLabel(protocol.getDeviceName());
        sidebarNameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        sidebarNameLabel.setForeground(TEXT);

        sidebarNetLabel = new JLabel("● " + ip + ":" + port);
        sidebarNetLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        sidebarNetLabel.setForeground(ACCENT);

        brandTxt.add(sidebarNameLabel);
        brandTxt.add(Box.createVerticalStrut(2));
        brandTxt.add(sidebarNetLabel);
        brandRow.add(logo, BorderLayout.WEST);
        brandRow.add(brandTxt, BorderLayout.CENTER);

        dashboardNavBtn = pillNavButton(DroprProtocol.tr("Dashboard & QR", "Dashboard & QR"), true);
        dashboardNavBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        dashboardNavBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        dashboardNavBtn.addActionListener(e -> showRightView(VIEW_DASHBOARD));

        topBox.add(brandRow);
        topBox.add(Box.createVerticalStrut(12));
        topBox.add(dashboardNavBtn);

        // Center: Zařízení poblíž (Nearby & Paired Devices right in the left panel)
        RoundedPanel devicesCard = new RoundedPanel(18, new Color(0x13, 0x1B, 0x28), OUTLINE);
        devicesCard.setLayout(new BorderLayout(0, 8));
        devicesCard.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel devHeader = new JPanel(new BorderLayout());
        devHeader.setOpaque(false);
        JLabel devTitle = new JLabel(DroprProtocol.tr("Zařízení poblíž", "Nearby devices"));
        devTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        devTitle.setForeground(TEXT);

        JButton scanBtn = modernButton(DroprProtocol.tr("Hledat", "Scan"), false);
        scanBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        scanBtn.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        scanBtn.addActionListener(e -> {
            if (mdns != null) {
                mdns.announceNow();
                mdns.queryNow();
            }
            setStatus(DroprProtocol.tr("Vyhledávám zařízení poblíž…", "Scanning for nearby devices…"));
        });
        devHeader.add(devTitle, BorderLayout.WEST);
        devHeader.add(scanBtn, BorderLayout.EAST);

        sidebarDeviceList = new JList<>(sidebarDeviceModel);
        sidebarDeviceList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sidebarDeviceList.setBackground(new Color(0x13, 0x1B, 0x28));
        sidebarDeviceList.setCellRenderer(new SidebarDeviceRenderer());
        sidebarDeviceList.addListSelectionListener(e -> {
            SidebarDeviceItem sel = sidebarDeviceList.getSelectedValue();
            if (autoAcceptBox != null) {
                autoAcceptBox.setEnabled(sel != null && sel.paired());
                autoAcceptBox.setSelected(sel != null && sel.autoAccept());
            }
        });
        sidebarDeviceList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    handleSelectedSidebarDeviceAction();
                }
            }
        });

        JScrollPane devScroll = styleScrollPane(new JScrollPane(sidebarDeviceList), new Color(0x13, 0x1B, 0x28));

        JPanel devActions = new JPanel(new GridLayout(1, 2, 6, 0));
        devActions.setOpaque(false);
        JButton connectOrSendBtn = modernButton(DroprProtocol.tr("Propojit / Poslat", "Connect / Send"), true);
        connectOrSendBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        connectOrSendBtn.setBorder(BorderFactory.createEmptyBorder(7, 8, 7, 8));
        connectOrSendBtn.addActionListener(e -> handleSelectedSidebarDeviceAction());

        JButton forgetBtn = modernButton(DroprProtocol.tr("Odebrat", "Forget"), false);
        forgetBtn.setForeground(DANGER);
        forgetBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        forgetBtn.setBorder(BorderFactory.createEmptyBorder(7, 8, 7, 8));
        forgetBtn.addActionListener(e -> {
            SidebarDeviceItem sel = sidebarDeviceList.getSelectedValue();
            if (sel != null && sel.paired()) {
                protocol.forgetPeer(sel.droprId());
                setStatus(DroprProtocol.tr("Zařízení odebráno.", "Device removed."));
            }
        });
        devActions.add(connectOrSendBtn);
        devActions.add(forgetBtn);

        devicesCard.add(devHeader, BorderLayout.NORTH);
        devicesCard.add(devScroll, BorderLayout.CENTER);
        devicesCard.add(devActions, BorderLayout.SOUTH);

        // Bottom of Left Panel: Nastavení (Settings) + Auto-accept toggle
        JPanel bottomBox = new JPanel();
        bottomBox.setOpaque(false);
        bottomBox.setLayout(new BoxLayout(bottomBox, BoxLayout.Y_AXIS));

        autoAcceptBox = new ModernToggleCheckBox(DroprProtocol.tr("Auto-přijímat od vybraného", "Auto-accept selected"));
        autoAcceptBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        autoAcceptBox.setEnabled(false);
        autoAcceptBox.addActionListener(e -> {
            SidebarDeviceItem sel = sidebarDeviceList.getSelectedValue();
            if (sel != null && sel.paired()) {
                protocol.setAutoAccept(sel.droprId(), autoAcceptBox.isSelected());
            }
        });

        settingsNavBtn = pillNavButton(DroprProtocol.tr("⚙  Nastavení", "⚙  Settings"), false);
        settingsNavBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        settingsNavBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        settingsNavBtn.addActionListener(e -> showRightView(VIEW_SETTINGS));

        bottomBox.add(autoAcceptBox);
        bottomBox.add(Box.createVerticalStrut(10));
        bottomBox.add(settingsNavBtn);

        panel.add(topBox, BorderLayout.NORTH);
        panel.add(devicesCard, BorderLayout.CENTER);
        panel.add(bottomBox, BorderLayout.SOUTH);
        return panel;
    }

    private void showRightView(String view) {
        boolean isDash = VIEW_DASHBOARD.equals(view);
        stylePillNav(dashboardNavBtn, isDash);
        stylePillNav(settingsNavBtn, !isDash);
        rightCards.show(rightPanel, view);
    }

    // ==================== RIGHT DASHBOARD (STATISTICS + QR CODE) ====================

    private JPanel buildDashboardView(String ip, int port) {
        JPanel dash = new JPanel(new BorderLayout(0, 14));
        dash.setOpaque(false);

        // Top Header + Quick Action Pills
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);

        JPanel titleCol = new JPanel();
        titleCol.setOpaque(false);
        titleCol.setLayout(new BoxLayout(titleCol, BoxLayout.Y_AXIS));
        JLabel h1 = new JLabel(DroprProtocol.tr("Dashboard", "Dashboard"));
        h1.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
        h1.setForeground(TEXT);
        JLabel sub = new JLabel(DroprProtocol.tr(
                "Naskenuj QR kód mobilem nebo přetáhni soubor kamkoli do okna.",
                "Scan the QR code with your phone or drag & drop a file anywhere."
        ));
        sub.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        sub.setForeground(MUTED);
        titleCol.add(h1);
        titleCol.add(Box.createVerticalStrut(2));
        titleCol.add(sub);

        JPanel quickActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        quickActions.setOpaque(false);
        JButton pasteBtn = modernButton(DroprProtocol.tr("Vložit odkaz", "Paste link"), false);
        pasteBtn.addActionListener(e -> smartPasteAndConnect());
        JButton sendFileBtn = modernButton(DroprProtocol.tr("Poslat soubor…", "Send file…"), true);
        sendFileBtn.addActionListener(e -> sendFileToSelected());
        quickActions.add(pasteBtn);
        quickActions.add(sendFileBtn);

        header.add(titleCol, BorderLayout.CENTER);
        header.add(quickActions, BorderLayout.EAST);

        // Statistics Row (4 mobile-style rounded stat cards)
        JPanel statsRow = new JPanel(new GridLayout(1, 4, 12, 0));
        statsRow.setOpaque(false);

        statPairedVal = new JLabel("0");
        statPairedSub = new JLabel(DroprProtocol.tr("0 online v síti", "0 online on LAN"));
        statsRow.add(buildStatCard(DroprProtocol.tr("Spárováno", "Paired"), statPairedVal, statPairedSub, ACCENT));

        statReceivedVal = new JLabel("0");
        statReceivedSub = new JLabel("0 B");
        statsRow.add(buildStatCard(DroprProtocol.tr("Přijato", "Received"), statReceivedVal, statReceivedSub, new Color(0x38, 0xBD, 0xF8)));

        statSentVal = new JLabel("0");
        statSentSub = new JLabel("0 B");
        statsRow.add(buildStatCard(DroprProtocol.tr("Odesláno", "Sent"), statSentVal, statSentSub, new Color(0xA7, 0x8B, 0xFA)));

        statNetVal = new JLabel("TLS 1.3");
        statNetSub = new JLabel(ip + ":" + port);
        statsRow.add(buildStatCard(DroprProtocol.tr("Zabezpečení", "Security"), statNetVal, statNetSub, new Color(0xFB, 0xBF, 0x24)));

        // Main 2-column Dashboard Content: Left = QR Code Card, Right = Room Code + Recent Files
        JPanel mainGrid = new JPanel(new GridLayout(1, 2, 14, 0));
        mainGrid.setOpaque(false);

        // QR Code Card
        RoundedPanel qrCard = new RoundedPanel(20, CARD, OUTLINE);
        qrCard.setLayout(new BorderLayout(0, 10));
        qrCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JPanel qrTop = new JPanel();
        qrTop.setOpaque(false);
        qrTop.setLayout(new BoxLayout(qrTop, BoxLayout.Y_AXIS));

        JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        modeRow.setOpaque(false);
        modeRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        qrModePairBtn = modernButton(DroprProtocol.tr("Párovací QR", "Pairing QR"), true);
        qrModeCustomBtn = modernButton(DroprProtocol.tr("Vlastní QR", "Custom QR"), false);
        qrModePairBtn.addActionListener(e -> switchQrMode(false));
        qrModeCustomBtn.addActionListener(e -> switchQrMode(true));
        modeRow.add(qrModePairBtn);
        modeRow.add(qrModeCustomBtn);

        customQrInputRow = new JPanel(new BorderLayout(8, 0));
        customQrInputRow.setOpaque(false);
        customQrInputRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        customQrField = modernField("https://... nebo text");
        customQrField.setText("https://");
        customQrField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { if (customQrMode) renderCustomQr(); }
            @Override public void removeUpdate(DocumentEvent e) { if (customQrMode) renderCustomQr(); }
            @Override public void changedUpdate(DocumentEvent e) { if (customQrMode) renderCustomQr(); }
        });
        JButton saveCustomPng = modernButton("PNG", false);
        saveCustomPng.addActionListener(e -> saveCurrentQrPng());
        customQrInputRow.add(customQrField, BorderLayout.CENTER);
        customQrInputRow.add(saveCustomPng, BorderLayout.EAST);
        customQrInputRow.setVisible(false);

        qrTop.add(modeRow);
        qrTop.add(Box.createVerticalStrut(8));
        qrTop.add(customQrInputRow);

        JPanel qrWrap = new JPanel(new GridBagLayout());
        qrWrap.setOpaque(false);
        RoundedPanel qrWhite = new RoundedPanel(20, Color.WHITE, Color.WHITE);
        qrWhite.setLayout(new BorderLayout());
        qrWhite.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        qrImageLabel = new JLabel("", SwingConstants.CENTER);
        qrWhite.add(qrImageLabel, BorderLayout.CENTER);
        qrWrap.add(qrWhite);

        JPanel qrBottom = new JPanel();
        qrBottom.setOpaque(false);
        qrBottom.setLayout(new BoxLayout(qrBottom, BoxLayout.Y_AXIS));
        qrCaptionLabel = new JLabel("", SwingConstants.CENTER);
        qrCaptionLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        qrCaptionLabel.setForeground(MUTED);
        qrCaptionLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        pairQrActionsRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        pairQrActionsRow.setOpaque(false);
        JButton regenBtn = modernButton(DroprProtocol.tr("Nový QR", "New QR"), false);
        regenBtn.addActionListener(e -> refreshPairingQr());
        JButton copyUriBtn = modernButton(DroprProtocol.tr("Kopírovat odkaz", "Copy link"), true);
        copyUriBtn.addActionListener(e -> {
            copyToClipboard(currentPairingUri);
            setStatus(DroprProtocol.tr("Párovací odkaz zkopírován.", "Pairing link copied."));
        });
        JButton savePairPng = modernButton("PNG", false);
        savePairPng.addActionListener(e -> saveCurrentQrPng());
        pairQrActionsRow.add(regenBtn);
        pairQrActionsRow.add(copyUriBtn);
        pairQrActionsRow.add(savePairPng);

        qrBottom.add(qrCaptionLabel);
        qrBottom.add(Box.createVerticalStrut(8));
        qrBottom.add(pairQrActionsRow);

        qrCard.add(qrTop, BorderLayout.NORTH);
        qrCard.add(qrWrap, BorderLayout.CENTER);
        qrCard.add(qrBottom, BorderLayout.SOUTH);

        // Right Column of Dashboard: Room Code Card + Recent Received Files Card
        JPanel rightDashCol = new JPanel(new BorderLayout(0, 14));
        rightDashCol.setOpaque(false);

        // Room Code Card
        RoundedPanel roomCard = new RoundedPanel(20, CARD, OUTLINE);
        roomCard.setLayout(new BoxLayout(roomCard, BoxLayout.Y_AXIS));
        roomCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JLabel roomTitle = new JLabel(DroprProtocol.tr("Rychlé propojení (6místný Room kód)", "Quick Connect (6-char Room code)"));
        roomTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        roomTitle.setForeground(TEXT);
        roomTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel roomGenRow = new JPanel(new BorderLayout(8, 0));
        roomGenRow.setOpaque(false);
        roomGenRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        roomCodeDisplayLabel = new JLabel("--- ---");
        roomCodeDisplayLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, 22));
        roomCodeDisplayLabel.setForeground(ACCENT);

        JPanel roomBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        roomBtns.setOpaque(false);
        JButton genRoomBtn = modernButton(DroprProtocol.tr("Vytvořit", "Create"), true);
        genRoomBtn.addActionListener(e -> activateNewRoomCode());
        JButton clrRoomBtn = modernButton(DroprProtocol.tr("Zrušit", "Clear"), false);
        clrRoomBtn.addActionListener(e -> clearRoomCode());
        roomBtns.add(genRoomBtn);
        roomBtns.add(clrRoomBtn);
        roomGenRow.add(roomCodeDisplayLabel, BorderLayout.WEST);
        roomGenRow.add(roomBtns, BorderLayout.EAST);

        JPanel roomJoinRow = new JPanel(new BorderLayout(8, 0));
        roomJoinRow.setOpaque(false);
        roomJoinRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        roomJoinField = modernField("Zadej kód z mobilu (např. A7K-9M2)");
        JButton joinRoomBtn = modernButton(DroprProtocol.tr("Připojit", "Join"), false);
        joinRoomBtn.addActionListener(e -> joinByRoomCode(roomJoinField.getText()));
        roomJoinRow.add(roomJoinField, BorderLayout.CENTER);
        roomJoinRow.add(joinRoomBtn, BorderLayout.EAST);

        roomCard.add(roomTitle);
        roomCard.add(Box.createVerticalStrut(8));
        roomCard.add(roomGenRow);
        roomCard.add(Box.createVerticalStrut(8));
        roomCard.add(roomJoinRow);

        // Recent Received Card
        RoundedPanel recentCard = new RoundedPanel(20, CARD, OUTLINE);
        recentCard.setLayout(new BorderLayout(0, 10));
        recentCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));

        JPanel recHdr = new JPanel(new BorderLayout());
        recHdr.setOpaque(false);
        JLabel recTitle = new JLabel(DroprProtocol.tr("Poslední přijaté soubory", "Recent received files"));
        recTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        recTitle.setForeground(TEXT);
        JButton openFolderBtn = modernButton(DroprProtocol.tr("Složka", "Folder"), false);
        openFolderBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        openFolderBtn.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        openFolderBtn.addActionListener(e -> openDownloadsFolder());
        recHdr.add(recTitle, BorderLayout.WEST);
        recHdr.add(openFolderBtn, BorderLayout.EAST);

        JList<ReceivedEntry> recList = new JList<>(receivedModel);
        recList.setBackground(CARD);
        recList.setForeground(TEXT);
        recList.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        recList.setFixedCellHeight(34);
        recList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    ReceivedEntry sel = recList.getSelectedValue();
                    if (sel != null) openPath(sel.path());
                }
            }
        });
        JScrollPane recScroll = styleScrollPane(new JScrollPane(recList), CARD);

        recentCard.add(recHdr, BorderLayout.NORTH);
        recentCard.add(recScroll, BorderLayout.CENTER);

        rightDashCol.add(roomCard, BorderLayout.NORTH);
        rightDashCol.add(recentCard, BorderLayout.CENTER);

        mainGrid.add(qrCard);
        mainGrid.add(rightDashCol);

        JPanel topStack = new JPanel(new BorderLayout(0, 14));
        topStack.setOpaque(false);
        topStack.add(header, BorderLayout.NORTH);
        topStack.add(statsRow, BorderLayout.CENTER);

        dash.add(topStack, BorderLayout.NORTH);
        dash.add(mainGrid, BorderLayout.CENTER);
        return dash;
    }

    private RoundedPanel buildStatCard(String label, JLabel valueLabel, JLabel subLabel, Color accent) {
        RoundedPanel card = new RoundedPanel(18, CARD, OUTLINE);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JLabel title = new JLabel(label);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        title.setForeground(MUTED);

        valueLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        valueLabel.setForeground(accent);

        subLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        subLabel.setForeground(MUTED);

        card.add(title);
        card.add(Box.createVerticalStrut(4));
        card.add(valueLabel);
        card.add(Box.createVerticalStrut(2));
        card.add(subLabel);
        return card;
    }

    // ==================== SETTINGS VIEW ====================

    private JPanel buildSettingsView() {
        JPanel view = new JPanel(new BorderLayout(0, 14));
        view.setOpaque(false);

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setOpaque(false);
        JLabel h1 = new JLabel(DroprProtocol.tr("Nastavení", "Settings"));
        h1.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
        h1.setForeground(TEXT);

        JButton backBtn = modernButton(DroprProtocol.tr("← Zpět na Dashboard", "← Back to Dashboard"), false);
        backBtn.addActionListener(e -> showRightView(VIEW_DASHBOARD));
        hdr.add(h1, BorderLayout.WEST);
        hdr.add(backBtn, BorderLayout.EAST);

        JPanel stack = new JPanel(new GridBagLayout());
        stack.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1.0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 12, 0);

        // Device Name
        RoundedPanel nameCard = new RoundedPanel(20, CARD, OUTLINE);
        nameCard.setLayout(new BoxLayout(nameCard, BoxLayout.Y_AXIS));
        nameCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel nameLbl = new JLabel(DroprProtocol.tr("Název tohoto počítače", "Device name"));
        nameLbl.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        nameLbl.setForeground(TEXT);
        nameLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel nameRow = new JPanel(new BorderLayout(8, 0));
        nameRow.setOpaque(false);
        nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        settingsNameField = modernField(protocol.getDeviceName());
        settingsNameField.setText(protocol.getDeviceName());
        JButton saveNameBtn = modernButton(DroprProtocol.tr("Uložit", "Save"), true);
        saveNameBtn.addActionListener(e -> {
            String n = settingsNameField.getText().trim();
            if (!n.isEmpty()) {
                protocol.setDeviceName(n);
                sidebarNameLabel.setText(protocol.getDeviceName());
                if (mdns != null) mdns.setOwnName(protocol.getDeviceName());
                refreshPairingQr();
                setStatus(DroprProtocol.tr("Název uložen: ", "Name saved: ") + protocol.getDeviceName());
            }
        });
        nameRow.add(settingsNameField, BorderLayout.CENTER);
        nameRow.add(saveNameBtn, BorderLayout.EAST);
        nameCard.add(nameLbl);
        nameCard.add(Box.createVerticalStrut(10));
        nameCard.add(nameRow);

        // Download Folder
        RoundedPanel dirCard = new RoundedPanel(20, CARD, OUTLINE);
        dirCard.setLayout(new BoxLayout(dirCard, BoxLayout.Y_AXIS));
        dirCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel dirTitle = new JLabel(DroprProtocol.tr("Složka pro přijaté soubory", "Download folder"));
        dirTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        dirTitle.setForeground(TEXT);
        dirTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        settingsDownloadLabel = new JLabel(protocol.getDownloadDir().toString());
        settingsDownloadLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        settingsDownloadLabel.setForeground(MUTED);
        settingsDownloadLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel dirBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        dirBtns.setOpaque(false);
        dirBtns.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton chooseDirBtn = modernButton(DroprProtocol.tr("Změnit složku…", "Change folder…"), false);
        chooseDirBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(protocol.getDownloadDir().toFile());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                Path chosen = fc.getSelectedFile().toPath();
                protocol.setDownloadDir(chosen);
                settingsDownloadLabel.setText(protocol.getDownloadDir().toString());
                setStatus(DroprProtocol.tr("Složka změněna na ", "Download folder changed to ") + chosen);
            }
        });
        JButton openDirBtn = modernButton(DroprProtocol.tr("Otevřít složku", "Open folder"), true);
        openDirBtn.addActionListener(e -> openDownloadsFolder());
        dirBtns.add(chooseDirBtn);
        dirBtns.add(openDirBtn);
        dirCard.add(dirTitle);
        dirCard.add(Box.createVerticalStrut(6));
        dirCard.add(settingsDownloadLabel);
        dirCard.add(Box.createVerticalStrut(10));
        dirCard.add(dirBtns);

        // Identity & Fingerprint
        RoundedPanel idCard = new RoundedPanel(20, CARD, OUTLINE);
        idCard.setLayout(new BoxLayout(idCard, BoxLayout.Y_AXIS));
        idCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel idTitle = new JLabel(DroprProtocol.tr("Identita & TLS 1.3 mTLS", "Identity & TLS 1.3 mTLS"));
        idTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        idTitle.setForeground(TEXT);
        idTitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel idLbl = new JLabel("Dropr ID: " + protocol.getDroprId());
        idLbl.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        idLbl.setForeground(ACCENT);
        idLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel fpLbl = new JLabel("SHA-256: " + protocol.getFingerprintHex());
        fpLbl.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        fpLbl.setForeground(MUTED);
        fpLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel idBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        idBtns.setOpaque(false);
        idBtns.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton copyIdBtn = modernButton(DroprProtocol.tr("Kopírovat ID", "Copy ID"), false);
        copyIdBtn.addActionListener(e -> {
            copyToClipboard(protocol.getDroprId());
            setStatus(DroprProtocol.tr("Dropr ID zkopírováno.", "Dropr ID copied."));
        });
        JButton copyFpBtn = modernButton(DroprProtocol.tr("Kopírovat otisk", "Copy fingerprint"), false);
        copyFpBtn.addActionListener(e -> {
            copyToClipboard(protocol.getFingerprintHex());
            setStatus(DroprProtocol.tr("Otisk certifikátu zkopírován.", "Fingerprint copied."));
        });
        idBtns.add(copyIdBtn);
        idBtns.add(copyFpBtn);

        idCard.add(idTitle);
        idCard.add(Box.createVerticalStrut(6));
        idCard.add(idLbl);
        idCard.add(Box.createVerticalStrut(3));
        idCard.add(fpLbl);
        idCard.add(Box.createVerticalStrut(10));
        idCard.add(idBtns);

        gc.gridy = 0; stack.add(nameCard, gc);
        gc.gridy = 1; stack.add(dirCard, gc);
        gc.gridy = 2; stack.add(idCard, gc);
        gc.gridy = 3; gc.weighty = 1.0; stack.add(Box.createVerticalGlue(), gc);

        view.add(hdr, BorderLayout.NORTH);
        view.add(stack, BorderLayout.CENTER);
        return view;
    }

    // ==================== BOTTOM BAR & DRAWER ====================

    private JPanel buildBottomBar(int port) {
        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));

        requestDrawer = buildRequestDrawer();
        requestDrawer.setVisible(false);
        bottom.add(requestDrawer);
        bottom.add(Box.createVerticalStrut(8));

        RoundedPanel progressCard = new RoundedPanel(16, CARD, OUTLINE);
        progressCard.setLayout(new BorderLayout(10, 6));
        progressCard.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));

        progressLabel = new JLabel(DroprProtocol.tr("Připraveno k šifrovanému přenosu.", "Ready for encrypted transfers."));
        progressLabel.setForeground(TEXT);
        progressLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));

        progressBar = new ModernProgressBar();

        cancelBtn = modernButton(DroprProtocol.tr("Zrušit", "Cancel"), false);
        cancelBtn.setVisible(false);
        cancelBtn.addActionListener(e -> protocol.cancelActiveTransfer());

        statusLabel = new JLabel(DroprProtocol.tr(
                "Naslouchám na portu " + port + " (Downloads/Dropr).",
                "Listening on port " + port + " (Downloads/Dropr)."
        ));
        statusLabel.setForeground(MUTED);
        statusLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));

        JPanel progressTop = new JPanel(new BorderLayout(8, 0));
        progressTop.setOpaque(false);
        progressTop.add(progressLabel, BorderLayout.CENTER);
        progressTop.add(cancelBtn, BorderLayout.EAST);

        progressCard.add(progressTop, BorderLayout.NORTH);
        progressCard.add(progressBar, BorderLayout.CENTER);
        progressCard.add(statusLabel, BorderLayout.SOUTH);

        bottom.add(progressCard);
        return bottom;
    }

    private JPanel buildRequestDrawer() {
        RoundedPanel drawer = new RoundedPanel(18, ACCENT_SOFT, ACCENT);
        drawer.setLayout(new BorderLayout(12, 8));
        drawer.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

        requestTitle = new JLabel();
        requestTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        requestTitle.setForeground(TEXT);

        requestBody = new JLabel();
        requestBody.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        requestBody.setForeground(MUTED);

        requestCodeLabel = new JLabel();
        requestCodeLabel.setFont(new Font(Font.MONOSPACED, Font.BOLD, 24));
        requestCodeLabel.setForeground(ACCENT);

        info.add(requestTitle);
        info.add(Box.createVerticalStrut(2));
        info.add(requestBody);
        info.add(Box.createVerticalStrut(4));
        info.add(requestCodeLabel);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        JButton declineBtn = modernButton(DroprProtocol.tr("Odmítnout", "Decline"), false);
        JButton acceptBtn = modernButton(DroprProtocol.tr("Přijmout", "Accept"), true);
        declineBtn.addActionListener(e -> resolveDecision(false));
        acceptBtn.addActionListener(e -> resolveDecision(true));
        btns.add(declineBtn);
        btns.add(acceptBtn);

        drawer.add(info, BorderLayout.CENTER);
        drawer.add(btns, BorderLayout.EAST);
        return drawer;
    }

    // ==================== ACTIONS & LOGIC ====================

    private void switchQrMode(boolean custom) {
        this.customQrMode = custom;
        customQrInputRow.setVisible(custom);
        pairQrActionsRow.setVisible(!custom);
        styleToggleButton(qrModePairBtn, !custom);
        styleToggleButton(qrModeCustomBtn, custom);
        if (custom) {
            renderCustomQr();
        } else {
            renderQrMatrix(currentPairingUri, DroprProtocol.tr(
                    "Otevři Dropr v telefonu → Skenovat QR → namiř na obrazovku",
                    "Open Dropr on phone → Scan QR → point at screen"
            ));
        }
    }

    private void refreshPairingQr() {
        DroprProtocol.PairingTicket ticket = protocol.createPairingTicket();
        currentPairingUri = ticket.toUriString();
        if (!customQrMode) {
            renderQrMatrix(currentPairingUri, DroprProtocol.tr(
                    "Otevři Dropr v telefonu → Skenovat QR → namiř na obrazovku",
                    "Open Dropr on phone → Scan QR → point at screen"
            ));
        }
    }

    private void renderCustomQr() {
        String text = customQrField.getText().trim();
        if (text.isEmpty()) {
            qrImageLabel.setIcon(null);
            qrImageLabel.setText(DroprProtocol.tr("Zadej text nebo URL…", "Enter text or URL…"));
            currentQrImage = null;
            return;
        }
        renderQrMatrix(text, DroprProtocol.tr(
                "Vlastní QR kód (" + text.length() + " znaků)",
                "Custom QR code (" + text.length() + " chars)"
        ));
    }

    private void renderQrMatrix(String payload, String caption) {
        try {
            currentQrImage = QrCodeGenerator.renderToImage(payload, 210, Color.BLACK, Color.WHITE);
            qrImageLabel.setText("");
            qrImageLabel.setIcon(new ImageIcon(currentQrImage));
            qrCaptionLabel.setText(caption);
        } catch (Exception e) {
            qrImageLabel.setIcon(null);
            qrImageLabel.setText(DroprProtocol.tr("Text je příliš dlouhý pro QR.", "Text too long for QR."));
            qrCaptionLabel.setText(e.getMessage());
            currentQrImage = null;
        }
    }

    private void saveCurrentQrPng() {
        if (currentQrImage == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("dropr-qr.png"));
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        if (fc.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) {
            try {
                File f = fc.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".png")) {
                    f = new File(f.getParentFile(), f.getName() + ".png");
                }
                ImageIO.write(currentQrImage, "png", f);
                setStatus(DroprProtocol.tr("QR kód uložen: ", "QR code saved: ") + f.getName());
            } catch (Exception ex) {
                setStatus(DroprProtocol.tr("Chyba ukládání QR: ", "Failed to save QR: ") + ex.getMessage());
            }
        }
    }

    private void activateNewRoomCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(ROOM_ALPHABET.charAt(ROOM_RNG.nextInt(ROOM_ALPHABET.length())));
        }
        String raw = sb.toString();
        String formatted = raw.substring(0, 3) + "-" + raw.substring(3, 6);
        roomCodeDisplayLabel.setText(formatted);
        if (mdns != null) mdns.setActiveRoomCode(raw);
        setStatus(DroprProtocol.tr(
                "Room kód aktivní: " + formatted + " — zadej ho v telefonu.",
                "Room code active: " + formatted + " — enter it on your phone."
        ));
    }

    private void clearRoomCode() {
        pendingJoinRoomCode = null;
        if (roomCodeDisplayLabel != null) roomCodeDisplayLabel.setText("--- ---");
        if (mdns != null) mdns.setActiveRoomCode(null);
        setStatus(DroprProtocol.tr("Room kód zrušen.", "Room code cleared."));
    }

    private void joinByRoomCode(String rawInput) {
        String norm = normalizeRoomCode(rawInput);
        if (norm == null) {
            setStatus(DroprProtocol.tr("Zadej platný 6místný Room kód (např. A7K-9M2).", "Enter a valid 6-char Room code."));
            return;
        }
        String formatted = norm.substring(0, 3) + "-" + norm.substring(3, 6);
        roomCodeDisplayLabel.setText(formatted);
        pendingJoinRoomCode = norm;
        if (mdns != null) mdns.setActiveRoomCode(norm);

        for (DroprMdns.DiscoveredPeer dp : onlinePeersById.values()) {
            if (norm.equals(dp.roomCode())) {
                pendingJoinRoomCode = null;
                setStatus(DroprProtocol.tr("Páruji s " + dp.name() + "…", "Pairing with " + dp.name() + "…"));
                protocol.initiatePairing(dp.host(), dp.port(), DroprProtocol.generateOneTimeToken(), null);
                return;
            }
        }
        setStatus(DroprProtocol.tr("Hledám zařízení s Room kódem " + formatted + "…", "Searching for Room " + formatted + "…"));
    }

    static String normalizeRoomCode(String input) {
        if (input == null) return null;
        StringBuilder clean = new StringBuilder(6);
        String upper = input.toUpperCase();
        for (int i = 0; i < upper.length(); i++) {
            char c = upper.charAt(i);
            if (ROOM_ALPHABET.indexOf(c) >= 0) {
                clean.append(c);
            }
        }
        return clean.length() == 6 ? clean.toString() : null;
    }

    private void onMdnsDiscovered(List<DroprMdns.DiscoveredPeer> peers) {
        onlinePeersById.clear();
        DroprMdns.DiscoveredPeer roomMatch = null;
        String targetRoom = pendingJoinRoomCode;
        for (DroprMdns.DiscoveredPeer dp : peers) {
            onlinePeersById.put(dp.droprId(), dp);
            protocol.updatePeerEndpoint(dp.droprId(), dp.host(), dp.port());
            if (targetRoom != null && targetRoom.equals(dp.roomCode())) {
                roomMatch = dp;
            }
        }
        rebuildSidebarDevices();
        if (roomMatch != null) {
            pendingJoinRoomCode = null;
            setStatus(DroprProtocol.tr("Nalezeno v Room → páruji s " + roomMatch.name() + "…", "Found in Room → pairing…"));
            protocol.initiatePairing(roomMatch.host(), roomMatch.port(), DroprProtocol.generateOneTimeToken(), null);
        }
    }

    private void rebuildSidebarDevices() {
        List<DroprProtocol.PairedPeer> paired = protocol.getPairedPeers();
        Map<String, DroprProtocol.PairedPeer> pairedById = new HashMap<>();
        SidebarDeviceItem prev = sidebarDeviceList != null ? sidebarDeviceList.getSelectedValue() : null;
        sidebarDeviceModel.clear();

        int onlinePairedCount = 0;
        for (DroprProtocol.PairedPeer p : paired) {
            pairedById.put(p.droprId(), p);
            DroprMdns.DiscoveredPeer live = onlinePeersById.get(p.droprId());
            boolean online = live != null;
            if (online) onlinePairedCount++;
            String host = online ? live.host() : p.lastHost();
            int port = online ? live.port() : p.lastPort();
            sidebarDeviceModel.addElement(new SidebarDeviceItem(
                    p.droprId(), p.name(), host, port, true, online, p.autoAccept(),
                    live != null ? live.roomCode() : null, p, live
            ));
        }

        for (DroprMdns.DiscoveredPeer dp : onlinePeersById.values()) {
            if (!pairedById.containsKey(dp.droprId())) {
                sidebarDeviceModel.addElement(new SidebarDeviceItem(
                        dp.droprId(), dp.name(), dp.host(), dp.port(), false, true, false,
                        dp.roomCode(), null, dp
                ));
            }
        }

        if (statPairedVal != null) {
            statPairedVal.setText(String.valueOf(paired.size()));
            statPairedSub.setText(DroprProtocol.tr(
                    onlinePairedCount + " online · " + onlinePeersById.size() + " poblíž",
                    onlinePairedCount + " online · " + onlinePeersById.size() + " nearby"
            ));
        }

        if (!sidebarDeviceModel.isEmpty() && sidebarDeviceList != null) {
            int idx = 0;
            if (prev != null) {
                for (int i = 0; i < sidebarDeviceModel.size(); i++) {
                    if (sidebarDeviceModel.get(i).droprId().equals(prev.droprId())) {
                        idx = i;
                        break;
                    }
                }
            }
            sidebarDeviceList.setSelectedIndex(idx);
        }
    }

    private void handleSelectedSidebarDeviceAction() {
        SidebarDeviceItem sel = sidebarDeviceList.getSelectedValue();
        if (sel == null) {
            setStatus(DroprProtocol.tr("Vyber zařízení v levém panelu.", "Select a device in the left panel."));
            return;
        }
        if (sel.paired() && sel.pairedRef() != null) {
            sendFileToPeerDialog(sel.pairedRef());
        } else if (sel.discoveredRef() != null) {
            DroprMdns.DiscoveredPeer dp = sel.discoveredRef();
            setStatus(DroprProtocol.tr("Odesílám žádost o spárování na " + dp.name() + "…", "Sending pairing request to " + dp.name() + "…"));
            protocol.initiatePairing(dp.host(), dp.port(), DroprProtocol.generateOneTimeToken(), null);
        }
    }

    private void sendFileToSelected() {
        SidebarDeviceItem sel = sidebarDeviceList != null ? sidebarDeviceList.getSelectedValue() : null;
        if (sel != null && sel.paired() && sel.pairedRef() != null) {
            sendFileToPeerDialog(sel.pairedRef());
            return;
        }
        List<DroprProtocol.PairedPeer> peers = protocol.getPairedPeers();
        if (!peers.isEmpty()) {
            sendFileToPeerDialog(peers.get(0));
            return;
        }
        setStatus(DroprProtocol.tr("Nejprve spáruj zařízení přes QR nebo v levém panelu.", "Pair a device first via QR or left panel."));
    }

    private void sendFileToPeerDialog(DroprProtocol.PairedPeer peer) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(DroprProtocol.tr("Vybrat soubor k odeslání", "Choose file to send"));
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            sendFileToPeer(peer, chooser.getSelectedFile().toPath());
        }
    }

    private void sendFileToPeer(DroprProtocol.PairedPeer peer, Path path) {
        try {
            long size = Files.size(path);
            sentBytes += size;
        } catch (Exception ignored) {
        }
        DroprMdns.DiscoveredPeer live = onlinePeersById.get(peer.droprId());
        String host = live != null ? live.host() : peer.lastHost();
        int port = live != null ? live.port() : peer.lastPort();
        cancelBtn.setVisible(true);
        protocol.sendFile(peer, path, host, port > 0 ? port : null);
    }

    private void resolveDecision(boolean approved) {
        requestDrawer.setVisible(false);
        if (activePopupDialog != null) {
            activePopupDialog.dispose();
            activePopupDialog = null;
        }
        CompletableFuture<Boolean> f = pendingDecision;
        pendingDecision = null;
        if (f != null) f.complete(approved);
    }

    private void smartPasteAndConnect() {
        try {
            String clip = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (clip == null || clip.isBlank()) {
                setStatus(DroprProtocol.tr("Schránka je prázdná.", "Clipboard is empty."));
                return;
            }
            String trimmed = clip.trim();
            if (trimmed.startsWith("dropr://pair?")) {
                DroprProtocol.PairingTicket ticket = DroprProtocol.PairingTicket.parse(trimmed);
                if (ticket == null || ticket.host() == null || ticket.port() == null) {
                    setStatus(DroprProtocol.tr("Neplatný dropr://pair odkaz.", "Invalid dropr://pair URI."));
                    return;
                }
                setStatus(DroprProtocol.tr("Připojuji se k " + ticket.name() + "…", "Connecting to " + ticket.name() + "…"));
                protocol.initiatePairing(ticket.host(), ticket.port(), ticket.token(), null);
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                cancelBtn.setVisible(true);
                protocol.downloadBrowserQrLink(trimmed);
            } else {
                String norm = normalizeRoomCode(trimmed);
                if (norm != null) {
                    if (roomJoinField != null) roomJoinField.setText(norm);
                    joinByRoomCode(norm);
                } else {
                    setStatus(DroprProtocol.tr("Ve schránce není dropr://pair, http:// ani Room kód.", "No Dropr link or Room code in clipboard."));
                }
            }
        } catch (Exception e) {
            setStatus(DroprProtocol.tr("Nepodařilo se přečíst schránku.", "Could not read clipboard."));
        }
    }

    private void installFileDropTarget(Component comp) {
        new DropTarget(comp, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            @SuppressWarnings("unchecked")
            public void drop(DropTargetDropEvent dtde) {
                try {
                    dtde.acceptDrop(DnDConstants.ACTION_COPY);
                    if (dtde.getTransferable().isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        List<File> files = (List<File>) dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        if (!files.isEmpty()) {
                            SidebarDeviceItem sel = sidebarDeviceList != null ? sidebarDeviceList.getSelectedValue() : null;
                            DroprProtocol.PairedPeer target = (sel != null && sel.paired()) ? sel.pairedRef() : null;
                            if (target == null && !protocol.getPairedPeers().isEmpty()) {
                                target = protocol.getPairedPeers().get(0);
                            }
                            if (target == null) {
                                setStatus(DroprProtocol.tr("Nejprve spáruj zařízení.", "Pair a device first."));
                            } else if (files.get(0).isFile()) {
                                sendFileToPeer(target, files.get(0).toPath());
                            }
                        }
                        dtde.dropComplete(true);
                        return;
                    }
                } catch (Exception ignored) {
                }
                dtde.dropComplete(false);
            }
        }, true);
    }

    private void setStatus(String message) {
        if (statusLabel != null) statusLabel.setText(message);
    }

    private void openDownloadsFolder() {
        openPath(protocol.getDownloadDir());
    }

    private void openPath(Path p) {
        try {
            File f = p.toFile();
            if (!f.exists()) f.mkdirs();
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(f);
            }
        } catch (Exception e) {
            setStatus(DroprProtocol.tr("Nepodařilo se otevřít: ", "Could not open: ") + e.getMessage());
        }
    }

    private static void copyToClipboard(String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        } catch (Exception ignored) {
        }
    }

    private static void styleToggleButton(JButton btn, boolean active) {
        btn.setBackground(active ? ACCENT : CARD_ALT);
        btn.setForeground(active ? ACCENT_DARK : TEXT);
    }

    private static JButton pillNavButton(String text, boolean active) {
        JButton b = modernButton(text, active);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        b.setBorder(BorderFactory.createEmptyBorder(9, 14, 9, 14));
        stylePillNav(b, active);
        return b;
    }

    private static void stylePillNav(JButton b, boolean active) {
        if (b == null) return;
        b.setBackground(active ? ACCENT_SOFT : CARD);
        b.setForeground(active ? ACCENT : TEXT);
    }

    private static JButton modernButton(String label, boolean primary) {
        JButton btn = new JButton(label) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color bg = getBackground();
                if (getModel().isPressed()) {
                    bg = bg.darker();
                } else if (getModel().isRollover()) {
                    bg = bg.brighter();
                }
                g2.setColor(bg);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
                g2.dispose();
                super.paintComponent(g);
            }
        };
        btn.setContentAreaFilled(false);
        btn.setOpaque(false);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        btn.setBackground(primary ? ACCENT : CARD_ALT);
        btn.setForeground(primary ? ACCENT_DARK : TEXT);
        return btn;
    }

    private static JTextField modernField(String placeholder) {
        JTextField field = new JTextField() {
            private boolean focused = false;
            {
                addFocusListener(new FocusAdapter() {
                    @Override public void focusGained(FocusEvent e) { focused = true; repaint(); }
                    @Override public void focusLost(FocusEvent e) { focused = false; repaint(); }
                });
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(CARD_ALT);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth() - 1f, getHeight() - 1f, 12, 12));
                super.paintComponent(g);
                if (getText().isEmpty() && placeholder != null && !placeholder.isEmpty()) {
                    g2.setColor(MUTED);
                    g2.setFont(getFont());
                    Insets ins = getInsets();
                    int y = (getHeight() + g2.getFontMetrics().getAscent() - g2.getFontMetrics().getDescent()) / 2;
                    g2.drawString(placeholder, ins.left, y);
                }
                g2.setColor(focused ? ACCENT : OUTLINE);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 12, 12));
                g2.dispose();
            }
        };
        field.setOpaque(false);
        field.setBackground(CARD_ALT);
        field.setForeground(TEXT);
        field.setCaretColor(ACCENT);
        field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        field.setToolTipText(placeholder);
        field.setBorder(BorderFactory.createEmptyBorder(9, 12, 9, 12));
        return field;
    }

    private JPanel buildTitleBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setPreferredSize(new Dimension(0, 40));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, OUTLINE),
                BorderFactory.createEmptyBorder(0, 14, 0, 8)
        ));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        left.setOpaque(false);
        BrandLogoIcon miniIcon = new BrandLogoIcon(22);
        JLabel title = new JLabel("Dropr");
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        title.setForeground(TEXT);
        left.add(miniIcon);
        left.add(title);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 4));
        right.setOpaque(false);
        JButton minBtn = titleBarButton("—", false);
        minBtn.addActionListener(e -> frame.setState(Frame.ICONIFIED));
        JButton maxBtn = titleBarButton("□", false);
        maxBtn.addActionListener(e -> {
            int state = frame.getExtendedState();
            frame.setExtendedState((state & Frame.MAXIMIZED_BOTH) != 0 ? Frame.NORMAL : Frame.MAXIMIZED_BOTH);
        });
        JButton closeBtn = titleBarButton("✕", true);
        closeBtn.addActionListener(e -> {
            if (mdns != null) mdns.stop();
            protocol.stopServer();
            frame.dispose();
            System.exit(0);
        });
        right.add(minBtn);
        right.add(maxBtn);
        right.add(closeBtn);

        final Point[] dragOffset = {null};
        MouseAdapter drag = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOffset[0] = e.getPoint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffset[0] != null && (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0) {
                    Point p = e.getLocationOnScreen();
                    frame.setLocation(p.x - dragOffset[0].x, p.y - dragOffset[0].y);
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int state = frame.getExtendedState();
                    frame.setExtendedState((state & Frame.MAXIMIZED_BOTH) != 0 ? Frame.NORMAL : Frame.MAXIMIZED_BOTH);
                }
            }
        };
        bar.addMouseListener(drag);
        bar.addMouseMotionListener(drag);

        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private static JButton titleBarButton(String symbol, boolean danger) {
        JButton b = new JButton(symbol) {
            private boolean hovered = false;
            {
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
                });
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (hovered) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(danger ? new Color(0xDC, 0x26, 0x26) : CARD);
                    g2.fill(new RoundRectangle2D.Float(2, 2, getWidth() - 4, getHeight() - 4, 10, 10));
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        b.setPreferredSize(new Dimension(38, 30));
        b.setContentAreaFilled(false);
        b.setOpaque(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        b.setForeground(TEXT);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static JScrollPane styleScrollPane(JScrollPane scroll, Color viewportBg) {
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(viewportBg);
        scroll.getVerticalScrollBar().setUI(new ModernScrollBarUI());
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(7, 0));
        scroll.getVerticalScrollBar().setOpaque(false);
        scroll.getHorizontalScrollBar().setUI(new ModernScrollBarUI());
        scroll.getHorizontalScrollBar().setPreferredSize(new Dimension(0, 7));
        scroll.getHorizontalScrollBar().setOpaque(false);
        return scroll;
    }

    private static List<Image> createAppIcons() {
        int[] sizes = {16, 32, 48, 64, 128, 256};
        List<Image> icons = new ArrayList<>(sizes.length);
        for (int s : sizes) {
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            paintOrbitalLogo(g2, s);
            g2.dispose();
            icons.add(img);
        }
        return icons;
    }

    private static void paintOrbitalLogo(Graphics2D g2, int size) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float scale = size / 108f;
        g2.setColor(new Color(0x06, 0x0A, 0x08));
        g2.fill(new RoundRectangle2D.Float(0, 0, size, size, 24f * scale, 24f * scale));

        Color emerald = new Color(0x22, 0xE0, 0x7A);
        Color mint = new Color(0xE4, 0xFF, 0xF0);
        float cx = 54f * scale;
        float cy = 54f * scale;

        float rOuter = 24.5f * scale;
        g2.setStroke(new BasicStroke(Math.max(1.2f, 7.0f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(emerald);
        g2.draw(new Arc2D.Float(cx - rOuter, cy - rOuter, rOuter * 2f, rOuter * 2f, 215f, -150f, Arc2D.OPEN));
        g2.setColor(mint);
        g2.draw(new Arc2D.Float(cx - rOuter, cy - rOuter, rOuter * 2f, rOuter * 2f, 35f, -150f, Arc2D.OPEN));

        float rInner = 13.0f * scale;
        g2.setStroke(new BasicStroke(Math.max(1.0f, 6.0f * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(mint);
        g2.draw(new Arc2D.Float(cx - rInner, cy - rInner, rInner * 2f, rInner * 2f, 215f, -150f, Arc2D.OPEN));
        g2.setColor(emerald);
        g2.draw(new Arc2D.Float(cx - rInner, cy - rInner, rInner * 2f, rInner * 2f, 35f, -150f, Arc2D.OPEN));
    }

    private void setupSystemTray() {
        if (!SystemTray.isSupported()) return;
        try {
            SystemTray tray = SystemTray.getSystemTray();
            Image img = createAppIcons().get(1);
            PopupMenu menu = new PopupMenu();

            MenuItem openItem = new MenuItem(DroprProtocol.tr("Otevřít Dropr", "Open Dropr"));
            openItem.addActionListener(e -> SwingUtilities.invokeLater(() -> {
                frame.setVisible(true);
                frame.setState(Frame.NORMAL);
                frame.toFront();
            }));

            MenuItem exitItem = new MenuItem(DroprProtocol.tr("Ukončit", "Exit"));
            exitItem.addActionListener(e -> {
                if (mdns != null) mdns.stop();
                protocol.stopServer();
                tray.remove(trayIcon);
                System.exit(0);
            });

            menu.add(openItem);
            menu.addSeparator();
            menu.add(exitItem);

            trayIcon = new TrayIcon(img, "Dropr Desktop", menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.addActionListener(e -> SwingUtilities.invokeLater(() -> {
                frame.setVisible(true);
                frame.setState(Frame.NORMAL);
                frame.toFront();
            }));
            tray.add(trayIcon);
        } catch (AWTException ignored) {
        }
    }

    private void showIncomingNotificationPopup(String title, String body, String code) {
        if (activePopupDialog != null) {
            activePopupDialog.dispose();
            activePopupDialog = null;
        }
        Toolkit.getDefaultToolkit().beep();
        if (trayIcon != null) {
            trayIcon.displayMessage(title, body + (code != null ? "  [" + code + "]" : ""), TrayIcon.MessageType.INFO);
        }
        if (frame != null && (frame.getState() & Frame.ICONIFIED) != 0) {
            frame.setState(Frame.NORMAL);
        }

        JDialog dlg = new JDialog(frame, false);
        dlg.setUndecorated(true);
        dlg.setAlwaysOnTop(true);
        dlg.setBackground(new Color(0, 0, 0, 0));

        RoundedPanel card = new RoundedPanel(20, SIDEBAR_BG, ACCENT);
        card.setLayout(new BorderLayout(10, 10));
        card.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));

        JPanel hdr = new JPanel(new BorderLayout(10, 0));
        hdr.setOpaque(false);
        BrandLogoIcon icon = new BrandLogoIcon(30);
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel tLbl = new JLabel(title);
        tLbl.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        tLbl.setForeground(TEXT);
        JLabel bLbl = new JLabel("<html><body style='width:240px'>" + body + "</body></html>");
        bLbl.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        bLbl.setForeground(MUTED);
        txt.add(tLbl);
        txt.add(Box.createVerticalStrut(2));
        txt.add(bLbl);
        hdr.add(icon, BorderLayout.WEST);
        hdr.add(txt, BorderLayout.CENTER);
        card.add(hdr, BorderLayout.NORTH);

        if (code != null && !code.isEmpty()) {
            JLabel cLbl = new JLabel(code, SwingConstants.CENTER);
            cLbl.setFont(new Font(Font.MONOSPACED, Font.BOLD, 24));
            cLbl.setForeground(ACCENT);
            card.add(cLbl, BorderLayout.CENTER);
        }

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        JButton decBtn = modernButton(DroprProtocol.tr("Odmítnout", "Decline"), false);
        JButton accBtn = modernButton(DroprProtocol.tr("Přijmout", "Accept"), true);
        decBtn.addActionListener(e -> resolveDecision(false));
        accBtn.addActionListener(e -> resolveDecision(true));
        btns.add(decBtn);
        btns.add(accBtn);
        card.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(card);
        dlg.pack();

        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dlg.setLocation(bounds.x + bounds.width - dlg.getWidth() - 18, bounds.y + bounds.height - dlg.getHeight() - 18);
        dlg.setVisible(true);
        activePopupDialog = dlg;
    }

    private static String resolveHostname() {
        try {
            String host = InetAddress.getLocalHost().getHostName();
            if (host != null && !host.isBlank()) return host;
        } catch (Exception ignored) {
        }
        return "Dropr-PC";
    }

    // ==================== CUSTOM RENDERERS & COMPONENTS ====================

    private static final class SidebarDeviceRenderer implements ListCellRenderer<SidebarDeviceItem> {
        @Override
        public Component getListCellRendererComponent(JList<? extends SidebarDeviceItem> list,
                                                      SidebarDeviceItem d,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            RoundedPanel card = new RoundedPanel(14, isSelected ? CARD_ALT : CARD, isSelected ? ACCENT : OUTLINE);
            card.setLayout(new BorderLayout(8, 2));
            card.setBorder(BorderFactory.createEmptyBorder(9, 10, 9, 10));

            JPanel left = new JPanel();
            left.setOpaque(false);
            left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

            String dot = d.online() ? "● " : "○ ";
            JLabel nameLbl = new JLabel(dot + d.name());
            nameLbl.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
            nameLbl.setForeground(d.online() ? ACCENT : TEXT);

            String tag = d.paired()
                    ? DroprProtocol.tr("Spárováno", "Paired")
                    : DroprProtocol.tr("Poblíž (klikni)", "Nearby (tap)");
            String ep = (d.host() != null && !d.host().isBlank() && d.port() > 0)
                    ? d.host() + ":" + d.port()
                    : d.droprId();
            JLabel metaLbl = new JLabel(tag + " · " + ep);
            metaLbl.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
            metaLbl.setForeground(MUTED);

            left.add(nameLbl);
            left.add(Box.createVerticalStrut(2));
            left.add(metaLbl);
            card.add(left, BorderLayout.CENTER);

            JPanel wrapper = new JPanel(new BorderLayout());
            wrapper.setOpaque(false);
            wrapper.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
            wrapper.add(card, BorderLayout.CENTER);
            return wrapper;
        }
    }

    private static final class RoundedPanel extends JPanel {
        private final int radius;
        private final Color fill;
        private final Color border;

        RoundedPanel(int radius, Color fill, Color border) {
            this.radius = radius;
            this.fill = fill;
            this.border = border;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(fill);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth() - 1f, getHeight() - 1f, radius, radius));
            if (border != null) {
                g2.setColor(border);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, radius, radius));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static final class BrandLogoIcon extends JPanel {
        private final int size;

        BrandLogoIcon(int size) {
            this.size = size;
            setOpaque(false);
            setPreferredSize(new Dimension(size, size));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            paintOrbitalLogo(g2, size);
            g2.dispose();
        }
    }

    private static final class ModernProgressBar extends JProgressBar {
        ModernProgressBar() {
            super(0, 100);
            setOpaque(false);
            setBorderPainted(false);
            setPreferredSize(new Dimension(200, 8));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(CARD_ALT);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, h, h));
            int pct = getValue();
            if (pct > 0) {
                float fillW = Math.max(h, (w * pct) / 100f);
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(0, 0, fillW, h, h, h));
            }
            g2.dispose();
        }
    }

    private static final class ModernScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            this.thumbColor = OUTLINE;
            this.trackColor = CARD;
        }

        @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
        @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }

        private static JButton zeroButton() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            return b;
        }

        @Override protected void paintTrack(Graphics g, javax.swing.JComponent c, Rectangle trackBounds) {}

        @Override
        protected void paintThumb(Graphics g, javax.swing.JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isDragging || isThumbRollover() ? MUTED : OUTLINE);
            g2.fill(new RoundRectangle2D.Float(thumbBounds.x + 1, thumbBounds.y + 1, thumbBounds.width - 2, thumbBounds.height - 2, 6, 6));
            g2.dispose();
        }
    }

    private static final class ModernToggleCheckBox extends JCheckBox {
        ModernToggleCheckBox(String text) {
            super(text);
            setOpaque(false);
            setFocusPainted(false);
            setForeground(MUTED);
            setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setIconTextGap(8);
            setIcon(new javax.swing.Icon() {
                @Override public int getIconWidth() { return 32; }
                @Override public int getIconHeight() { return 18; }

                @Override
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    boolean on = isSelected();
                    g2.setColor(on ? ACCENT : CARD_ALT);
                    g2.fill(new RoundRectangle2D.Float(x, y, 32, 18, 18, 18));
                    g2.setColor(on ? ACCENT : OUTLINE);
                    g2.draw(new RoundRectangle2D.Float(x, y, 31, 17, 18, 18));
                    g2.setColor(on ? ACCENT_DARK : TEXT);
                    g2.fillOval(on ? x + 16 : x + 3, y + 3, 12, 12);
                    g2.dispose();
                }
            });
        }
    }

    // ==================== PROTOCOL LISTENER ====================

    private final class UiListener implements DroprProtocol.Listener {
        @Override
        public boolean confirmPairing(String peerId, String peerName, String fingerprintHex, String sixDigitCode, boolean incoming) {
            CompletableFuture<Boolean> decision = new CompletableFuture<>();
            pendingDecision = decision;
            String title = incoming
                    ? DroprProtocol.tr("Žádost o párování", "Pairing request")
                    : DroprProtocol.tr("Potvrď párovací kód", "Confirm pairing code");
            String formattedCode = sixDigitCode.substring(0, 3) + " " + sixDigitCode.substring(3);
            SwingUtilities.invokeLater(() -> {
                requestTitle.setText(title);
                requestBody.setText(peerName + " (" + peerId + ")");
                requestCodeLabel.setText(formattedCode);
                requestCodeLabel.setVisible(true);
                requestDrawer.setVisible(true);
                frame.revalidate();
                showIncomingNotificationPopup(title, peerName + " (" + peerId + ")", formattedCode);
            });
            try {
                return decision.get();
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public boolean confirmIncomingFile(String senderName, String fileName, long sizeBytes) {
            CompletableFuture<Boolean> decision = new CompletableFuture<>();
            pendingDecision = decision;
            String title = DroprProtocol.tr("Přijmout soubor?", "Accept file?");
            String body = senderName + " → " + fileName + " (" + DroprProtocol.formatBytes(sizeBytes) + ")";
            SwingUtilities.invokeLater(() -> {
                requestTitle.setText(title);
                requestBody.setText(body);
                requestCodeLabel.setVisible(false);
                requestDrawer.setVisible(true);
                frame.revalidate();
                showIncomingNotificationPopup(title, body, null);
            });
            try {
                return decision.get();
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void onProgress(DroprProtocol.TransferProgress p) {
            SwingUtilities.invokeLater(() -> {
                int pct = p.totalBytes() > 0 ? (int) Math.min(100, (p.transferredBytes() * 100) / p.totalBytes()) : 0;
                progressBar.setValue(pct);
                String dir = p.incoming() ? DroprProtocol.tr("Přijímám", "Receiving") : DroprProtocol.tr("Odesílám", "Sending");
                progressLabel.setText(dir + " " + p.fileName() + " · " + pct + "% · "
                        + DroprProtocol.formatBytes(p.bytesPerSecond()) + "/s");
                cancelBtn.setVisible(true);
            });
        }

        @Override
        public void onTransferFinished(boolean ok, String peerName, String fileName, String message, Path savedPath) {
            SwingUtilities.invokeLater(() -> {
                cancelBtn.setVisible(false);
                progressBar.setValue(ok ? 100 : 0);
                progressLabel.setText(fileName + " · " + message);
                setStatus(message);
                if (ok) {
                    if (savedPath != null) {
                        receivedModel.add(0, new ReceivedEntry(peerName, savedPath.getFileName().toString(), savedPath));
                        receivedCount++;
                        try {
                            receivedBytes += Files.size(savedPath);
                        } catch (Exception ignored) {
                        }
                        if (statReceivedVal != null) {
                            statReceivedVal.setText(String.valueOf(receivedCount));
                            statReceivedSub.setText(DroprProtocol.formatBytes(receivedBytes));
                        }
                    } else {
                        sentCount++;
                        if (statSentVal != null) {
                            statSentVal.setText(String.valueOf(sentCount));
                            statSentSub.setText(DroprProtocol.formatBytes(sentBytes));
                        }
                    }
                }
            });
        }

        @Override
        public void onPeersChanged(List<DroprProtocol.PairedPeer> peers) {
            SwingUtilities.invokeLater(() -> rebuildSidebarDevices());
        }

        @Override
        public void onStatus(String message) {
            SwingUtilities.invokeLater(() -> setStatus(message));
        }
    }

    // ==================== CLI MODE ====================

    private static void runCli(String name) throws Exception {
        BufferedReader stdin = new BufferedReader(new InputStreamReader(System.in));
        DroprProtocol proto = new DroprProtocol(
                DroprProtocol.defaultConfigDir(),
                DroprProtocol.defaultDownloadDir(),
                name,
                new DroprProtocol.Listener() {
                    @Override
                    public boolean confirmPairing(String peerId, String peerName, String fp, String code, boolean incoming) {
                        System.out.println("Pair with " + peerName + " [" + peerId + "] code=" + code + " ? (y/n)");
                        try { return "y".equalsIgnoreCase(String.valueOf(stdin.readLine()).trim()); } catch (Exception e) { return false; }
                    }
                    @Override
                    public boolean confirmIncomingFile(String sender, String file, long size) {
                        System.out.println("Accept " + file + " (" + DroprProtocol.formatBytes(size) + ") from " + sender + " ? (y/n)");
                        try { return "y".equalsIgnoreCase(String.valueOf(stdin.readLine()).trim()); } catch (Exception e) { return false; }
                    }
                    @Override
                    public void onProgress(DroprProtocol.TransferProgress p) {
                        int pct = p.totalBytes() > 0 ? (int) ((p.transferredBytes() * 100) / p.totalBytes()) : 0;
                        System.out.print("\r" + p.fileName() + " " + pct + "% (" + DroprProtocol.formatBytes(p.bytesPerSecond()) + "/s)   ");
                    }
                    @Override
                    public void onTransferFinished(boolean ok, String peer, String file, String msg, Path saved) {
                        System.out.println("\n[" + (ok ? "OK" : "ERR") + "] " + file + ": " + msg);
                    }
                    @Override
                    public void onPeersChanged(List<DroprProtocol.PairedPeer> peers) {
                        System.out.println("Paired peers: " + peers.size());
                    }
                    @Override
                    public void onStatus(String message) {
                        System.out.println("[Dropr] " + message);
                    }
                }
        );
        int port = proto.startServer(null);
        System.out.println("Dropr Desktop CLI | ID=" + proto.getDroprId() + " | " + DroprProtocol.findLocalLanIpv4() + ":" + port);
        System.out.println("Pairing URI: " + proto.createPairingTicket().toUriString());
        System.out.println("Commands: pair <uri> | dl <http-url> | peers | send <id> <path> | quit");
        while (true) {
            String line = stdin.readLine();
            if (line == null || "quit".equalsIgnoreCase(line.trim())) break;
            String trimmed = line.trim();
            if (trimmed.startsWith("pair ")) {
                DroprProtocol.PairingTicket t = DroprProtocol.PairingTicket.parse(trimmed.substring(5).trim());
                if (t != null && t.host() != null && t.port() != null) {
                    proto.initiatePairing(t.host(), t.port(), t.token(), null);
                } else {
                    System.out.println("Invalid pairing URI.");
                }
            } else if (trimmed.startsWith("dl ")) {
                proto.downloadBrowserQrLink(trimmed.substring(3).trim());
            } else if ("peers".equalsIgnoreCase(trimmed)) {
                for (DroprProtocol.PairedPeer p : proto.getPairedPeers()) {
                    System.out.println(" - " + p.name() + " [" + p.droprId() + "] " + p.lastHost() + ":" + p.lastPort());
                }
            } else if (trimmed.startsWith("send ")) {
                String[] parts = trimmed.split("\\s+", 3);
                if (parts.length == 3) {
                    DroprProtocol.PairedPeer peer = proto.getPairedPeers().stream()
                            .filter(p -> p.droprId().equals(parts[1])).findFirst().orElse(null);
                    if (peer != null) proto.sendFile(peer, Path.of(parts[2]), null, null);
                    else System.out.println("Peer not found.");
                }
            }
        }
        proto.stopServer();
    }
}
