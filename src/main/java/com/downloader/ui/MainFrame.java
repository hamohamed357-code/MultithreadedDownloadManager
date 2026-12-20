package com.downloader.ui;

import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.util.AppLogger;
import com.downloader.util.SizeFormatter;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.PopupMenu;
import java.awt.MenuItem;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Modern, responsive desktop window for the Multithreaded Download Manager.
 * Never performs filesystem or network I/O on the Swing Event Dispatch Thread.
 */
public class MainFrame extends JFrame implements DownloadManager.DownloadManagerListener {

    private static final Logger LOG = AppLogger.getLogger(MainFrame.class);

    private static final Color HEADER_BG = new Color(15, 23, 42);
    private static final Color HEADER_FG = Color.WHITE;
    private static final Color ACCENT_BLUE = new Color(37, 99, 235);
    private static final Color TOOLBAR_BG = new Color(248, 250, 252);
    private static final Color FILTER_BG = Color.WHITE;
    private static final Color FOOTER_BG = new Color(241, 245, 249);
    private static final Color BORDER_COLOR = new Color(226, 232, 240);
    private static final Color ROW_ALT_BG = new Color(249, 250, 252);
    private static final Color ROW_SEL_BG = new Color(239, 246, 255);

    private enum WorkspacePage {
        OVERVIEW("Overview"), DOWNLOADS("Downloads"), TORRENTS("Torrents"), PACKAGES("Packages"), HISTORY("History");
        final String label;
        WorkspacePage(String label) { this.label = label; }
    }
    private WorkspacePage currentPage = WorkspacePage.OVERVIEW;
    private final JLabel metricTotal = new JLabel();
    private final JLabel metricActive = new JLabel();
    private final JLabel metricSpeed = new JLabel();
    private final SpeedHistoryPanel speedHistory = new SpeedHistoryPanel();

    private enum FilterMode {
        ALL("All"),
        ACTIVE("Active"),
        QUEUED("Queued"),
        PAUSED("Paused"),
        COMPLETED("Completed"),
        FAILED("Failed");

        final String label;

        FilterMode(String label) {
            this.label = label;
        }
    }

    private final DownloadManager downloadManager;
    private final DownloadTableModel tableModel = new DownloadTableModel();
    private final JTable downloadTable = new JTable(tableModel) {
        private final JLabel groupLabel = new JLabel();
        @Override public Component prepareRenderer(javax.swing.table.TableCellRenderer renderer, int row, int column) {
            int modelRow = convertRowIndexToModel(row);
            if (tableModel.isGroupRow(modelRow)) {
                var p = DesktopTheme.colors();
                groupLabel.setOpaque(true);
                groupLabel.setBackground(p.sidebar());
                groupLabel.setForeground(p.text());
                groupLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
                groupLabel.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 8));
                groupLabel.setText(String.valueOf(tableModel.getValueAt(modelRow, convertColumnIndexToModel(column))));
                return groupLabel;
            }
            return super.prepareRenderer(renderer, row, column);
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (getRowCount() != 0) return;
            var p = DesktopTheme.colors();
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            String title = "No downloads to show";
            String hint = "Add a download or change your filters to get started.";
            g.setFont(new Font("Segoe UI", Font.BOLD, 17));
            g.setColor(p.text());
            int y = Math.max(42, getHeight() / 2 - 8);
            g.drawString(title, Math.max(12, (getWidth() - g.getFontMetrics().stringWidth(title)) / 2), y);
            g.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            g.setColor(p.muted());
            g.drawString(hint, Math.max(12, (getWidth() - g.getFontMetrics().stringWidth(hint)) / 2), y + 24);
            g.dispose();
        }
    };

    // Header buttons
    private final JButton addDownloadButton = createAccentButton("+ Add Download", ACCENT_BLUE, Color.WHITE);
    private final JButton addTorrentButton = createAccentButton("+ Torrent", ACCENT_BLUE, Color.WHITE);
    private final JButton discoverButton = createAccentButton("Discover", ACCENT_BLUE, Color.WHITE);
    private final JButton collectButton = new JButton("Collect links");
    private final JButton metalinkButton = new JButton("Import Metalink");
    private final JButton pauseAllButton = createAccentButton("Pause All", new Color(51, 65, 85), Color.WHITE);
    private final JButton resumeAllButton = createAccentButton("Resume All", new Color(51, 65, 85), Color.WHITE);
    private final JButton settingsButton = createAccentButton("Settings", new Color(30, 41, 59), Color.WHITE);
    private final JButton quitButton = new JButton("Quit VeloFetch");

    // Control buttons
    private final JButton startButton = new JButton("Start");
    private final JButton pauseButton = new JButton("Pause");
    private final JButton resumeButton = new JButton("Resume");
    private final JButton chooseTorrentFilesButton = new JButton("Choose files");
    private final JButton scheduleButton = new JButton("Priority / Schedule");
    private final JButton speedLimitButton = new JButton("Download speed limit");
    private final JButton torrentDetailsButton = new JButton("Torrent details");
    private final JButton recheckTorrentButton = new JButton("Recheck torrent files");
    private final JButton playTorrentButton = new JButton("Play Torrent");
    private final JButton cancelButton = new JButton("Cancel");
    private final JButton removeButton = new JButton("Remove");
    private final JButton openFileButton = new JButton("Open File");
    private final JButton openFolderButton = new JButton("Open Folder");
    private final JButton clearCompletedButton = new JButton("Clear Completed");

    // Filter & search
    private FilterMode activeFilter = FilterMode.ALL;
    private final JTextField searchField = new JTextField(18);
    private final javax.swing.JComboBox<String> categoryFilter = new javax.swing.JComboBox<>();
    private final JComboBox<com.downloader.organization.DownloadHistory.Order> historyOrder =
            new JComboBox<>(com.downloader.organization.DownloadHistory.Order.values());
    private final JButton exportHistoryButton = new JButton("Export CSV");
    private boolean updatingCategories;

    // Selected item inspector
    private final JLabel selectionTitleLabel = new JLabel("No download selected");
    private final JLabel selectionDetailLabel = new JLabel("Select a download to inspect live segment progress, checksums, or file location.");
    private final SegmentVisualizerPanel segmentVisualizer = new SegmentVisualizerPanel();
    private final JButton copyUrlButton = new JButton("Copy URL");
    private final JButton copyShaButton = new JButton("Copy SHA-256");

    // Bottom info panel labels
    private final JLabel totalDownloadsLabel = new JLabel("Total: 0");
    private final JLabel activeDownloadsLabel = new JLabel("Active: 0");
    private final JLabel completedDownloadsLabel = new JLabel("Completed: 0");
    private final JLabel totalSpeedLabel = new JLabel("Total Speed: --");

    private final Timer uiRefreshTimer;
    private volatile boolean refreshScheduled = false;
    private final List<Runnable> moreMenuCleanups = new ArrayList<>();
    private JPopupMenu moreMenu;
    private TrayIcon trayIcon;
    private boolean trayNoticeShown;

    public MainFrame(DownloadManager downloadManager) {
        super("VeloFetch");
        setIconImages(com.downloader.branding.VeloFetchMark.windowIcons());
        this.downloadManager = downloadManager;
        DesktopTheme.apply(downloadManager.getSettings().isDarkTheme());
        this.downloadManager.addListener(this);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1060, 680));
        setSize(1200, 740);
        setLocationRelativeTo(null);

        buildUi();
        configureTable();
        wireEvents();
        installWorkspaceShortcuts();
        installTrayIcon();

        this.uiRefreshTimer = new Timer(200, e -> refreshView());
        this.uiRefreshTimer.start();

        refreshView();
    }

    private void buildUi() {
        moreMenuCleanups.forEach(Runnable::run);
        moreMenuCleanups.clear();
        DesktopTheme.Palette p = DesktopTheme.colors();
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(p.canvas());

        JPanel sidebar = new JPanel();
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));
        sidebar.setBackground(p.sidebar());
        sidebar.setPreferredSize(new Dimension(205, 0));
        sidebar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, p.border()),
                BorderFactory.createEmptyBorder(25, 14, 18, 14)));
        JLabel brand = workspaceLabel("VeloFetch", 19, true, p.text());
        brand.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.BRAND));
        brand.setIconTextGap(8);
        brand.setAlignmentX(Component.LEFT_ALIGNMENT);
        sidebar.add(brand);
        sidebar.add(Box.createVerticalStrut(4));
        sidebar.add(workspaceLabel("Desktop workspace", 12, false, p.muted()));
        sidebar.add(Box.createVerticalStrut(34));
        sidebar.add(workspaceLabel("WORKSPACE", 10, true, p.muted()));
        sidebar.add(Box.createVerticalStrut(10));
        ButtonGroup navigation = new ButtonGroup();
        for (WorkspacePage page : WorkspacePage.values()) {
            JToggleButton item = new JToggleButton(page.label);
            item.setIcon(new WorkspaceIcon(switch (page) {
                case OVERVIEW -> WorkspaceIcon.Kind.OVERVIEW;
                case DOWNLOADS -> WorkspaceIcon.Kind.DOWNLOADS;
                case TORRENTS -> WorkspaceIcon.Kind.TORRENTS;
                case PACKAGES -> WorkspaceIcon.Kind.PACKAGES;
                case HISTORY -> WorkspaceIcon.Kind.HISTORY;
            }));
            item.setIconTextGap(10);
            styleNavigation(item, page == currentPage);
            item.setAlignmentX(Component.LEFT_ALIGNMENT);
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            item.addActionListener(e -> navigate(page));
            navigation.add(item);
            sidebar.add(item);
            sidebar.add(Box.createVerticalStrut(4));
        }
        sidebar.add(Box.createVerticalStrut(24));
        sidebar.add(workspaceLabel("TOOLS", 10, true, p.muted()));
        sidebar.add(Box.createVerticalStrut(10));
        styleSidebarAction(discoverButton, "Discover");
        styleSidebarAction(settingsButton, "Settings");
        styleSidebarAction(quitButton, "Quit VeloFetch");
        quitButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.QUIT));
        quitButton.setIconTextGap(10);
        styleSidebarAction(collectButton, "Collect links");
        styleSidebarAction(metalinkButton, "Import Metalink");
        metalinkButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.COLLECT));
        metalinkButton.setIconTextGap(10);
        collectButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.COLLECT));
        collectButton.setIconTextGap(10);
        discoverButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.DISCOVER));
        settingsButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.SETTINGS));
        discoverButton.setIconTextGap(10);
        settingsButton.setIconTextGap(10);
        sidebar.add(collectButton);
        sidebar.add(Box.createVerticalStrut(4));
        sidebar.add(metalinkButton);
        sidebar.add(Box.createVerticalStrut(4));
        sidebar.add(discoverButton);
        sidebar.add(Box.createVerticalStrut(4));
        sidebar.add(settingsButton);
        sidebar.add(Box.createVerticalStrut(4));
        sidebar.add(quitButton);
        sidebar.add(Box.createVerticalGlue());
        JButton themeButton = new JButton(DesktopTheme.isDark() ? "Switch to light" : "Switch to dark");
        styleSidebarAction(themeButton, themeButton.getText());
        themeButton.setIcon(new WorkspaceIcon(WorkspaceIcon.Kind.THEME));
        themeButton.setIconTextGap(10);
        themeButton.addActionListener(e -> toggleTheme());
        sidebar.add(themeButton);
        root.add(sidebar, BorderLayout.WEST);

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(p.canvas());
        content.setBorder(BorderFactory.createEmptyBorder(24, 24, 16, 24));
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        JPanel heading = new JPanel(new BorderLayout(12, 0));
        heading.setOpaque(false);
        JPanel headingText = new JPanel();
        headingText.setLayout(new BoxLayout(headingText, BoxLayout.Y_AXIS));
        headingText.setOpaque(false);
        headingText.add(workspaceLabel(currentPage.label, 27, true, p.text()));
        headingText.add(Box.createVerticalStrut(4));
        headingText.add(workspaceLabel(currentPage == WorkspacePage.OVERVIEW
                ? "Your download activity at a glance."
                : currentPage == WorkspacePage.TORRENTS ? "Manage torrent transfers and playback."
                : currentPage == WorkspacePage.PACKAGES ? "Expand packages to see their downloads."
                : currentPage == WorkspacePage.HISTORY ? "Browse completed, failed and cancelled transfers."
                : "Manage and organize your transfers.", 13, false, p.muted()));
        heading.add(headingText, BorderLayout.CENTER);
        JPanel primaryActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        primaryActions.setOpaque(false);
        stylePrimary(addDownloadButton, p.accent());
        styleControlButton(addTorrentButton);
        primaryActions.add(addTorrentButton);
        primaryActions.add(addDownloadButton);
        heading.add(primaryActions, BorderLayout.EAST);
        top.add(heading);
        top.add(Box.createVerticalStrut(20));

        if (currentPage == WorkspacePage.OVERVIEW) {
            JPanel metrics = new JPanel(new GridLayout(1, 3, 12, 0));
            metrics.setOpaque(false);
            metrics.add(metricCard("Total downloads", metricTotal));
            metrics.add(metricCard("Active transfers", metricActive));
            metrics.add(metricCard("Download speed", metricSpeed));
            top.add(metrics);
            top.add(Box.createVerticalStrut(20));
        }
        JPanel listHeading = new JPanel(new BorderLayout(8, 0));
        listHeading.setOpaque(false);
        listHeading.add(workspaceLabel(currentPage == WorkspacePage.OVERVIEW ? "Download activity"
                : currentPage == WorkspacePage.TORRENTS ? "Torrent transfers"
                : currentPage == WorkspacePage.PACKAGES ? "Download packages"
                : currentPage == WorkspacePage.HISTORY ? "Transfer history" : "All transfers",
                17, true, p.text()), BorderLayout.WEST);
        JPanel searchBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        searchBox.setOpaque(false);
        searchField.setToolTipText("Filter by file name, URL, category or package");
        searchField.setForeground(p.text());
        searchField.setBackground(p.surface());
        searchField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border()), BorderFactory.createEmptyBorder(7, 10, 7, 10)));
        searchBox.add(workspaceLabel("Search", 12, false, p.muted()));
        searchBox.add(searchField);
        if (currentPage != WorkspacePage.OVERVIEW) {
            searchBox.add(workspaceLabel("Category", 12, false, p.muted()));
            WorkspaceComboBoxes.style(categoryFilter);
            searchBox.add(categoryFilter);
        }
        listHeading.add(searchBox, BorderLayout.EAST);
        top.add(listHeading);
        top.add(Box.createVerticalStrut(10));
        JPanel filterChips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filterChips.setOpaque(false);
        ButtonGroup filters = new ButtonGroup();
        for (FilterMode mode : FilterMode.values()) {
            if (currentPage == WorkspacePage.HISTORY && mode != FilterMode.ALL
                    && mode != FilterMode.COMPLETED && mode != FilterMode.FAILED) continue;
            JToggleButton chip = createFilterChip(mode);
            chip.setSelected(mode == activeFilter);
            filters.add(chip);
            filterChips.add(chip);
        }
        top.add(filterChips);
        if (currentPage == WorkspacePage.HISTORY) {
            JPanel historyTools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            historyTools.setOpaque(false);
            historyTools.add(workspaceLabel("Sort by", 12, false, p.muted()));
            WorkspaceComboBoxes.style(historyOrder);
            historyTools.add(historyOrder);
            styleControlButton(exportHistoryButton);
            historyTools.add(exportHistoryButton);
            top.add(historyTools);
        }
        content.add(top, BorderLayout.NORTH);

        JScrollPane scrollPane = new JScrollPane(downloadTable);
        scrollPane.setBorder(BorderFactory.createLineBorder(p.border()));
        scrollPane.getViewport().setBackground(p.surface());
        content.add(scrollPane, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(0, 10));
        bottom.setOpaque(false);
        JPanel inspector = new SurfaceCard(new BorderLayout(10, 8));
        inspector.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        JPanel details = new JPanel();
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        selectionTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        selectionTitleLabel.setForeground(p.text());
        selectionDetailLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        selectionDetailLabel.setForeground(p.muted());
        details.add(selectionTitleLabel);
        details.add(Box.createVerticalStrut(4));
        details.add(selectionDetailLabel);
        inspector.add(details, BorderLayout.NORTH);
        inspector.add(segmentVisualizer, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actions.setOpaque(false);
        for (JButton button : new JButton[]{startButton, pauseButton, resumeButton, chooseTorrentFilesButton, cancelButton,
                openFileButton, openFolderButton, copyUrlButton, copyShaButton, removeButton, clearCompletedButton}) {
            styleControlButton(button);
        }
        actions.add(startButton);
        actions.add(pauseButton);
        actions.add(resumeButton);
        chooseTorrentFilesButton.setVisible(false);
        actions.add(chooseTorrentFilesButton);
        actions.add(openFileButton);
        actions.add(openFolderButton);
        JButton more = new JButton("More");
        styleControlButton(more);
        JPopupMenu menu = new JPopupMenu();
        this.moreMenu = menu;
        WorkspaceMenus.style(menu);
        for (JButton button : new JButton[]{scheduleButton, speedLimitButton, chooseTorrentFilesButton,
                torrentDetailsButton, recheckTorrentButton, playTorrentButton,
                cancelButton, removeButton, clearCompletedButton, copyUrlButton, copyShaButton}) {
            String label = button == chooseTorrentFilesButton ? "Choose torrent files" : button.getText();
            JButton item = new JButton(label);
            WorkspaceControls.install(item);
            item.setBackground(DesktopTheme.colors().surface());
            item.setForeground(DesktopTheme.colors().text());
            item.putClientProperty("workspace.outline", true);
            item.setHorizontalAlignment(SwingConstants.LEFT);
            item.setFocusPainted(false);
            item.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 10));
            item.setPreferredSize(new Dimension(230, 34));
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            item.setAlignmentX(Component.LEFT_ALIGNMENT);
            item.addActionListener(e -> { menu.setVisible(false); button.doClick(); });
            PropertyChangeListener sync = e -> item.setEnabled(button.isEnabled());
            button.addPropertyChangeListener("enabled", sync);
            moreMenuCleanups.add(() -> button.removePropertyChangeListener("enabled", sync));
            item.setEnabled(button.isEnabled());
            menu.add(item);
        }
        more.addActionListener(e -> menu.show(more, 0, more.getHeight()));
        actions.add(more);
        JButton bulk = new JButton("Bulk actions");
        styleControlButton(bulk);
        bulk.addActionListener(e -> showBulkActions(bulk));
        actions.add(bulk);
        inspector.add(actions, BorderLayout.SOUTH);
        bottom.add(inspector, BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        footer.setOpaque(false);
        if (currentPage != WorkspacePage.OVERVIEW) {
            for (JLabel label : new JLabel[]{totalDownloadsLabel, activeDownloadsLabel, completedDownloadsLabel, totalSpeedLabel}) {
                label.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                label.setForeground(p.muted());
                footer.add(label);
            }
        }
        footer.add(Box.createHorizontalStrut(8));
        styleControlButton(pauseAllButton);
        styleControlButton(resumeAllButton);
        footer.add(pauseAllButton);
        footer.add(resumeAllButton);
        bottom.add(footer, BorderLayout.SOUTH);
        content.add(bottom, BorderLayout.SOUTH);
        root.add(content, BorderLayout.CENTER);
        var dropHandler = new javax.swing.TransferHandler() {
            @Override public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
                        || support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.stringFlavor);
            }
            @Override public boolean importData(TransferSupport support) {
                try {
                    var data = support.getTransferable();
                    if (data.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        @SuppressWarnings("unchecked") List<File> files =
                                (List<File>) data.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                        SwingUtilities.invokeLater(() -> openDroppedFiles(files));
                    } else {
                        String text = (String) data.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor);
                        SwingUtilities.invokeLater(() -> new LinkCollectorDialog(MainFrame.this, downloadManager, text).setVisible(true));
                    }
                    return true;
                } catch (Exception ex) { return false; }
            }
        };
        root.setTransferHandler(dropHandler);
        downloadTable.setTransferHandler(dropHandler);
        setContentPane(root);
        revalidate();
        repaint();
    }

    public void openFiles(List<java.nio.file.Path> paths) {
        if (paths == null || paths.isEmpty()) return;
        Runnable open = () -> openDroppedFiles(paths.stream().map(java.nio.file.Path::toFile).toList());
        if (SwingUtilities.isEventDispatchThread()) open.run();
        else SwingUtilities.invokeLater(open);
    }

    public void showFromTray() {
        setVisible(true);
        setState(java.awt.Frame.NORMAL);
        setAlwaysOnTop(true);
        toFront();
        requestFocusInWindow();
        getRootPane().requestFocusInWindow();
        SwingUtilities.invokeLater(() -> setAlwaysOnTop(false));
    }

    private void openDroppedFiles(List<File> files) {
        for (File file : files) {
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".torrent")) {
                AddTorrentDialog dialog = new AddTorrentDialog(this, downloadManager);
                dialog.loadTorrent(file.toPath()); dialog.setVisible(true);
            } else if (name.endsWith(".meta4") || name.endsWith(".metalink")) {
                MetalinkDialog dialog = new MetalinkDialog(this, downloadManager);
                dialog.load(file.toPath()); dialog.setVisible(true);
            } else if (name.endsWith(".txt") || name.endsWith(".csv")) {
                LinkCollectorDialog dialog = new LinkCollectorDialog(this, downloadManager, "");
                dialog.readFile(file.toPath()); dialog.setVisible(true);
            } else {
                WorkspaceConfirmDialog.showMessage(this, "Unsupported import: " + file.getName(), "Unsupported file");
            }
        }
    }

    private static JLabel workspaceLabel(String text, int size, boolean bold, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, size));
        label.setForeground(color);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JPanel metricCard(String title, JLabel value) {
        DesktopTheme.Palette p = DesktopTheme.colors();
        JPanel card = new SurfaceCard();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        card.add(workspaceLabel(title, 12, false, p.muted()));
        card.add(Box.createVerticalStrut(4));
        value.setFont(new Font("Segoe UI", Font.BOLD, 19));
        value.setForeground(p.text());
        value.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(value);
        if (value == metricSpeed) {
            speedHistory.setAlignmentX(Component.LEFT_ALIGNMENT);
            card.add(Box.createVerticalStrut(4));
            card.add(speedHistory);
        }
        return card;
    }

    private static void styleNavigation(JToggleButton button, boolean selected) {
        DesktopTheme.Palette p = DesktopTheme.colors();
        WorkspaceControls.install(button);
        button.setSelected(selected);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setFont(new Font("Segoe UI", selected ? Font.BOLD : Font.PLAIN, 14));
        button.setForeground(selected ? p.accent() : p.text());
        button.setBackground(selected ? p.selected() : p.sidebar());
        button.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        button.setFocusPainted(true);
        button.setBorderPainted(false);
        button.setOpaque(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private static void styleSidebarAction(JButton button, String text) {
        DesktopTheme.Palette p = DesktopTheme.colors();
        WorkspaceControls.install(button);
        button.setText(text);
        button.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        button.setForeground(p.text());
        button.setBackground(p.sidebar());
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        button.setBorderPainted(false);
        button.setOpaque(false);
        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private static void stylePrimary(JButton button, Color color) {
        WorkspaceControls.install(button);
        button.setBackground(DesktopTheme.isDark() ? new Color(64, 95, 209) : color);
        button.setForeground(Color.WHITE);
        button.setFont(new Font("Segoe UI", Font.BOLD, 13));
        button.setBorder(BorderFactory.createEmptyBorder(10, 16, 10, 16));
        button.setBorderPainted(false);
        button.setOpaque(false);
        button.setHorizontalAlignment(SwingConstants.CENTER);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private void navigate(WorkspacePage page) {
        if (page == currentPage) return;
        currentPage = page;
        if (page == WorkspacePage.HISTORY) activeFilter = FilterMode.ALL;
        tableModel.setGrouped(page == WorkspacePage.PACKAGES);
        buildUi();
        refreshView();
    }

    private void toggleTheme() {
        var settings = downloadManager.getSettings();
        settings.setDarkTheme(!DesktopTheme.isDark());
        downloadManager.updateSettings(settings);
        DesktopTheme.apply(settings.isDarkTheme());
        SwingUtilities.updateComponentTreeUI(this);
        for (java.awt.Window window : getOwnedWindows()) {
            if (window.isVisible() && window instanceof javax.swing.JDialog dialog) {
                SwingUtilities.updateComponentTreeUI(dialog);
                WorkspaceDialogTheme.apply(dialog);
            }
        }
        configureTableAppearance();
        buildUi();
        refreshView();
    }

    private void installWorkspaceShortcuts() {
        var input = getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        var actions = getRootPane().getActionMap();
        int modifier = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        input.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_N, modifier), "newDownload");
        input.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, modifier), "findDownload");
        actions.put("newDownload", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { addDownloadButton.doClick(); }
        });
        actions.put("findDownload", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                searchField.requestFocusInWindow();
                searchField.selectAll();
            }
        });
        addDownloadButton.setToolTipText("Add download (Ctrl+N)");
        searchField.setToolTipText("Filter downloads (Ctrl+F)");
    }
    private JToggleButton createFilterChip(FilterMode mode) {
        JToggleButton chip = new JToggleButton(currentPage == WorkspacePage.HISTORY && mode == FilterMode.FAILED
                ? "Failed / cancelled" : mode.label);
        WorkspaceControls.install(chip);
        chip.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        chip.setFocusPainted(false);
        chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        chip.setBorder(BorderFactory.createEmptyBorder(7, 13, 7, 13));
        chip.setBorderPainted(false);
        Runnable recolor = () -> {
            var p = DesktopTheme.colors();
            chip.setBackground(chip.isSelected() ? p.selected() : p.canvas());
            chip.setForeground(chip.isSelected() ? p.accent() : p.muted());
        };
        chip.addItemListener(e -> recolor.run());
        recolor.run();
        chip.addActionListener(e -> {
            activeFilter = mode;
            refreshView();
        });
        return chip;
    }

    private void configureTableAppearance() {
        var p = DesktopTheme.colors();
        downloadTable.setRowHeight(46);
        downloadTable.setGridColor(p.border());
        downloadTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        downloadTable.setBackground(p.surface());
        downloadTable.setForeground(p.text());
        downloadTable.setSelectionBackground(p.selected());
        downloadTable.setSelectionForeground(p.text());
        downloadTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        downloadTable.getTableHeader().setBackground(p.sidebar());
        downloadTable.getTableHeader().setForeground(p.muted());
        downloadTable.getTableHeader().setPreferredSize(new Dimension(0, 36));
        downloadTable.getTableHeader().setDefaultRenderer((table, value, selected, focus, row, column) -> {
            JLabel label = new JLabel(String.valueOf(value));
            label.setOpaque(true);
            label.setBackground(p.sidebar());
            label.setForeground(p.muted());
            label.setFont(new Font("Segoe UI", Font.BOLD, 12));
            label.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, p.border()),
                    BorderFactory.createEmptyBorder(0, 10, 0, 8)));
            return label;
        });
    }

    private void configureTable() {
        configureTableAppearance();
        downloadTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        downloadTable.setFillsViewportHeight(true);
        downloadTable.setShowVerticalLines(false);
        downloadTable.setShowHorizontalLines(true);
        downloadTable.setIntercellSpacing(new Dimension(0, 1));
        downloadTable.setAutoCreateRowSorter(true);
        downloadTable.getTableHeader().setReorderingAllowed(false);
        downloadTable.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isRightMouseButton(e)) showColumnMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { if (SwingUtilities.isRightMouseButton(e)) showColumnMenu(e); }
        });
        TableColumnModel cols = downloadTable.getColumnModel();
        for (int i = 0; i < cols.getColumnCount(); i++) {
            configureColumn(cols.getColumn(i));
        }
        // The progress bar already includes a percentage. Connection details remain in the inspector.
        downloadTable.removeColumn(cols.getColumn(DownloadTableModel.COL_THREADS));
        downloadTable.removeColumn(cols.getColumn(DownloadTableModel.COL_PERCENTAGE));

        // Context menu on table rows
        JPopupMenu popup = new JPopupMenu();
        WorkspaceMenus.style(popup);
        JMenuItem startItem = new JMenuItem("Start");
        JMenuItem pauseItem = new JMenuItem("Pause");
        JMenuItem resumeItem = new JMenuItem("Resume");
        JMenuItem cancelItem = new JMenuItem("Cancel");
        JMenuItem copyUrlItem = new JMenuItem("Copy URL");
        JMenuItem removeItem = new JMenuItem("Remove");
        JMenuItem openFileItem = new JMenuItem("Open File");
        JMenuItem openFolderItem = new JMenuItem("Open Folder");

        startItem.addActionListener(e -> onStartSelected());
        pauseItem.addActionListener(e -> onPauseSelected());
        resumeItem.addActionListener(e -> onResumeSelected());
        cancelItem.addActionListener(e -> onCancelSelected());
        copyUrlItem.addActionListener(e -> onCopySelectedUrl());
        removeItem.addActionListener(e -> onRemoveSelected());
        openFileItem.addActionListener(e -> onOpenFileSelected());
        openFolderItem.addActionListener(e -> onOpenFolderSelected());

        popup.add(startItem);
        popup.add(pauseItem);
        popup.add(resumeItem);
        popup.add(cancelItem);
        popup.addSeparator();
        popup.add(openFileItem);
        popup.add(openFolderItem);
        popup.add(copyUrlItem);
        popup.addSeparator();
        popup.add(removeItem);
        for (Component component : popup.getComponents())
            if (component instanceof JMenuItem item) WorkspaceMenus.style(item);

        downloadTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                selectRowAtPoint(e);
                maybeShowPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                selectRowAtPoint(e);
                maybeShowPopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = downloadTable.rowAtPoint(e.getPoint());
                    if (row >= 0 && tableModel.isGroupRow(downloadTable.convertRowIndexToModel(row))) {
                        tableModel.toggleGroup(downloadTable.convertRowIndexToModel(row));
                        return;
                    }
                    Download selected = getSelectedDownload();
                    if (selected != null && selected.getStatus() == DownloadStatus.COMPLETED) {
                        onOpenFileSelected();
                    }
                }
            }

            private void selectRowAtPoint(MouseEvent e) {
                int row = downloadTable.rowAtPoint(e.getPoint());
                if (row >= 0 && row < downloadTable.getRowCount() && !downloadTable.isRowSelected(row)) {
                    downloadTable.setRowSelectionInterval(row, row);
                }
            }

            private void maybeShowPopup(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    Download d = getSelectedDownload();
                    boolean hasSel = d != null;
                    startItem.setEnabled(hasSel && d.getStatus().canStart());
                    pauseItem.setEnabled(hasSel && d.getStatus().canPause());
                    resumeItem.setEnabled(hasSel && d.getStatus().canResume());
                    cancelItem.setEnabled(hasSel && d.getStatus().canCancel());
                    copyUrlItem.setEnabled(hasSel);
                    removeItem.setEnabled(hasSel);
                    openFileItem.setEnabled(hasSel && d.getStatus() == DownloadStatus.COMPLETED);
                    openFolderItem.setEnabled(hasSel);
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });
    }

    JTable getDownloadTable() {
        return downloadTable;
    }

    JPopupMenu getMoreMenu() {
        return moreMenu;
    }

    int maxMoreButtonEnabledListenerCount() {
        int max = 0;
        for (JButton button : new JButton[]{scheduleButton, speedLimitButton, chooseTorrentFilesButton,
                torrentDetailsButton, recheckTorrentButton, playTorrentButton,
                cancelButton, removeButton, clearCompletedButton, copyUrlButton, copyShaButton}) {
            max = Math.max(max, button.getPropertyChangeListeners("enabled").length);
        }
        return max;
    }

    static void configureColumn(TableColumn column) {
        switch (column.getModelIndex()) {
            case DownloadTableModel.COL_FILE_NAME -> {
                column.setPreferredWidth(250);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.LEFT, true));
            }
            case DownloadTableModel.COL_FILE_SIZE -> {
                column.setPreferredWidth(155);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.LEFT, false));
            }
            case DownloadTableModel.COL_PERCENTAGE -> {
                column.setPreferredWidth(70);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
            }
            case DownloadTableModel.COL_PROGRESS_BAR -> {
                column.setPreferredWidth(180);
                column.setCellRenderer(new SmoothProgressRenderer());
            }
            case DownloadTableModel.COL_SPEED -> {
                column.setPreferredWidth(95);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
            }
            case DownloadTableModel.COL_ETA -> {
                column.setPreferredWidth(85);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
            }
            case DownloadTableModel.COL_THREADS -> {
                column.setPreferredWidth(70);
                column.setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
            }
            case DownloadTableModel.COL_STATUS -> {
                column.setPreferredWidth(115);
                column.setCellRenderer(new PillStatusRenderer());
            }
            default -> { }
        }
    }

    void setColumnVisible(int modelIndex, boolean visible) {
        if (visible && !visibleColumn(modelIndex)) {
            TableColumn column = new TableColumn(modelIndex);
            column.setHeaderValue(tableModel.getColumnName(modelIndex));
            configureColumn(column);
            downloadTable.getColumnModel().addColumn(column);
        } else if (!visible && downloadTable.getColumnCount() > 1) {
            for (int view = 0; view < downloadTable.getColumnCount(); view++) {
                if (downloadTable.convertColumnIndexToModel(view) == modelIndex) {
                    downloadTable.removeColumn(downloadTable.getColumnModel().getColumn(view));
                    break;
                }
            }
        }
    }

    private void showColumnMenu(MouseEvent event) {
        JPopupMenu menu = new JPopupMenu();
        WorkspaceMenus.style(menu);
        for (int i = 0; i < tableModel.getColumnCount(); i++) {
            final int modelIndex = i;
            JCheckBoxMenuItem item = new JCheckBoxMenuItem(tableModel.getColumnName(i), visibleColumn(i));
            WorkspaceMenus.style(item);
            item.addActionListener(e -> setColumnVisible(modelIndex, item.isSelected()));
            menu.add(item);
        }
        menu.show(downloadTable.getTableHeader(), event.getX(), event.getY());
    }

    private boolean visibleColumn(int modelIndex) {
        for (int view = 0; view < downloadTable.getColumnCount(); view++)
            if (downloadTable.convertColumnIndexToModel(view) == modelIndex) return true;
        return false;
    }

    private void wireEvents() {
        collectButton.addActionListener(e -> new LinkCollectorDialog(this, downloadManager, "").setVisible(true));
        metalinkButton.addActionListener(e -> new MetalinkDialog(this, downloadManager).setVisible(true));
        categoryFilter.addActionListener(e -> { if (!updatingCategories) refreshView(); });
        historyOrder.addActionListener(e -> { if (currentPage == WorkspacePage.HISTORY) refreshView(); });
        exportHistoryButton.addActionListener(e -> exportHistory());
        discoverButton.addActionListener(e -> new DiscoveryDialog(this, downloadManager).setVisible(true));
        addTorrentButton.addActionListener(e -> new AddTorrentDialog(this, downloadManager).setVisible(true));
        addDownloadButton.addActionListener(e -> {
            AddDownloadDialog dialog = new AddDownloadDialog(this, downloadManager);
            dialog.setVisible(true);
            Download created = dialog.getCreatedDownload();
            if (created != null) {
                refreshView();
                int idx = tableModel.indexOfId(created.getId());
                if (idx >= 0) {
                    downloadTable.setRowSelectionInterval(idx, idx);
                }
            }
        });

        pauseAllButton.addActionListener(e -> downloadManager.pauseAll());
        resumeAllButton.addActionListener(e -> downloadManager.resumeAll());

        settingsButton.addActionListener(e -> {
            SettingsDialog dialog = new SettingsDialog(this, downloadManager);
            dialog.setVisible(true);
            refreshView();
        });
        chooseTorrentFilesButton.addActionListener(e -> onChooseTorrentFiles());
        scheduleButton.addActionListener(e -> onScheduleSelected());
        speedLimitButton.addActionListener(e -> onDownloadLimit());
        torrentDetailsButton.addActionListener(e -> onTorrentDetails());
        recheckTorrentButton.addActionListener(e -> onRecheckTorrent());
        playTorrentButton.addActionListener(e -> onPlayTorrent());
        quitButton.addActionListener(e -> quitApplication());

        startButton.addActionListener(e -> onStartSelected());
        pauseButton.addActionListener(e -> onPauseSelected());
        resumeButton.addActionListener(e -> onResumeSelected());
        cancelButton.addActionListener(e -> onCancelSelected());
        removeButton.addActionListener(e -> onRemoveSelected());
        clearCompletedButton.addActionListener(e -> downloadManager.clearCompleted());
        openFileButton.addActionListener(e -> onOpenFileSelected());
        openFolderButton.addActionListener(e -> onOpenFolderSelected());
        copyUrlButton.addActionListener(e -> onCopySelectedUrl());
        copyShaButton.addActionListener(e -> onCopySelectedSha());

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refreshView();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refreshView();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        downloadTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateControlsAndDetails();
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onWindowClosing();
            }
        });
    }

    private Download getSelectedDownload() {
        if (downloadTable.getSelectedRowCount() != 1) return null;
        int viewRow = downloadTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int modelRow = downloadTable.convertRowIndexToModel(viewRow);
        return tableModel.getDownloadAt(modelRow);
    }

    private List<Download> selectedDownloads() {
        List<Download> selected = new ArrayList<>();
        for (int row : downloadTable.getSelectedRows()) {
            Download d = tableModel.getDownloadAt(downloadTable.convertRowIndexToModel(row));
            if (d != null) selected.add(d);
        }
        return selected;
    }

    private void showBulkActions(JButton anchor) {
        List<Download> selected = selectedDownloads();
        if (selected.isEmpty()) {
            WorkspaceConfirmDialog.showMessage(this, "Select one or more downloads first.", "Bulk actions"); return;
        }
        List<String> ids = selected.stream().map(Download::getId).toList();
        JPopupMenu menu = new JPopupMenu();
        JMenuItem pause = new JMenuItem("Pause selected");
        pause.addActionListener(e -> downloadManager.pauseDownloads(ids));
        JMenuItem resume = new JMenuItem("Resume selected");
        resume.addActionListener(e -> downloadManager.resumeDownloads(ids));
        JMenuItem organize = new JMenuItem("Organize selected…");
        organize.addActionListener(e -> organizeSelected(ids));
        JMenuItem schedule = new JMenuItem("Priority / Schedule…");
        schedule.addActionListener(e -> scheduleDownloads(selected));
        JMenuItem remove = new JMenuItem("Remove selected…");
        remove.addActionListener(e -> {
            if (WorkspaceConfirmDialog.show(this, "Remove " + ids.size() + " entries? Completed files will be kept.",
                    "Remove downloads", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
                downloadManager.removeDownloads(ids);
        });
        menu.add(pause); menu.add(resume); menu.add(schedule); menu.add(organize); menu.addSeparator(); menu.add(remove);
        WorkspaceMenus.styleContents(menu);
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void organizeSelected(List<String> ids) {
        var categories = new java.util.LinkedHashSet<>(com.downloader.organization.DownloadOrganization.CATEGORIES);
        for (var rule : downloadManager.getSettings().getCategoryRules()) categories.add(rule.category());
        var choices = new javax.swing.JComboBox<String>();
        choices.addItem("Keep current category"); categories.forEach(choices::addItem);
        choices.setEditable(true);
        var changePackage = new JCheckBox("Change package");
        var packageField = new JTextField(20);
        JPanel form = new JPanel(new java.awt.GridLayout(0, 1, 5, 5));
        form.add(new JLabel("Category")); form.add(choices);
        form.add(changePackage); form.add(packageField);
        form.add(new JLabel("Leave package name blank to remove from a package."));
        WorkspaceDialogTheme.style(form);
        if (WorkspaceConfirmDialog.show(this, form, "Organize downloads", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        String category = String.valueOf(choices.getSelectedItem()).trim();
        downloadManager.organizeDownloads(ids, category.equals("Keep current category") ? null : category,
                changePackage.isSelected() ? packageField.getText() : null);
    }

    private void refreshCategoryFilter(List<Download> all) {
        var names = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(com.downloader.organization.DownloadOrganization.CATEGORIES);
        for (Download d : all) names.add(d.getCategory());
        for (var rule : downloadManager.getSettings().getCategoryRules()) if (rule.category() != null) names.add(rule.category());
        List<String> options = new ArrayList<>(); options.add("All categories"); options.addAll(names);
        boolean same = categoryFilter.getItemCount() == options.size();
        for (int i = 0; same && i < options.size(); i++) same = options.get(i).equals(categoryFilter.getItemAt(i));
        if (same) return;
        Object selected = categoryFilter.getSelectedItem();
        updatingCategories = true;
        try {
            categoryFilter.removeAllItems(); options.forEach(categoryFilter::addItem);
            categoryFilter.setSelectedItem(selected != null && options.contains(selected) ? selected : "All categories");
        } finally { updatingCategories = false; }
    }

    private void onStartSelected() {
        Download d = getSelectedDownload();
        if (d != null) {
            downloadManager.startDownload(d.getId());
        }
    }

    private void onPauseSelected() {
        Download d = getSelectedDownload();
        if (d != null) {
            downloadManager.pauseDownload(d.getId());
        }
    }

    private void onResumeSelected() {
        Download d = getSelectedDownload();
        if (d != null) {
            downloadManager.resumeDownload(d.getId());
        }
    }

    private void onCancelSelected() {
        Download d = getSelectedDownload();
        if (d == null) {
            return;
        }
        int choice = WorkspaceConfirmDialog.show(this,
                "Cancel download \"" + d.getFileName() + "\" and discard partial temporary data?",
                "Confirm Cancel", JOptionPane.YES_NO_OPTION);
        if (choice == JOptionPane.YES_OPTION) {
            downloadManager.cancelDownload(d.getId());
        }
    }

    private void onTorrentDetails() {
        Download d = getSelectedDownload();
        if (d == null || !d.isTorrent()) WorkspaceConfirmDialog.showMessage(this, "Select a torrent first.", "Torrent details");
        else new TorrentDetailsDialog(this, d).setVisible(true);
    }

    private void onRecheckTorrent() {
        Download d = getSelectedDownload();
        if (d == null || !d.isTorrent()) { WorkspaceConfirmDialog.showMessage(this, "Select a stopped torrent first.", "Recheck torrent"); return; }
        if (WorkspaceConfirmDialog.show(this, "Verify the selected files on disk? Missing pieces will remain paused.",
                "Recheck torrent", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try { downloadManager.recheckTorrent(d.getId()); }
        catch (IllegalStateException ex) { WorkspaceConfirmDialog.showMessage(this, ex.getMessage(), "Torrent recheck"); }
    }

    private void onPlayTorrent() {
        Download d = getSelectedDownload();
        if (d == null || !d.isTorrent()) {
            WorkspaceConfirmDialog.showMessage(this, "Select a torrent with available media metadata.", "Play Torrent"); return;
        }
        var files = downloadManager.getPlaybackFiles(d.getId());
        if (files.isEmpty()) {
            WorkspaceConfirmDialog.showMessage(this, "No playable files are currently available. Resume the torrent or open its completed folder.", "Play Torrent"); return;
        }
        JComboBox<com.downloader.playback.TorrentPlaybackService.MediaFile> fileChoice = new JComboBox<>(files.toArray(
                com.downloader.playback.TorrentPlaybackService.MediaFile[]::new));
        WorkspaceDialogTheme.style(fileChoice);
        JPanel chooser = new JPanel(new BorderLayout(8, 8));
        chooser.add(new JLabel("Choose a media file"), BorderLayout.NORTH);
        chooser.add(fileChoice, BorderLayout.CENTER);
        WorkspaceDialogTheme.style(chooser);
        if (WorkspaceConfirmDialog.show(this, chooser, "Play Torrent", JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return;
        var selected = (com.downloader.playback.TorrentPlaybackService.MediaFile) fileChoice.getSelectedItem();
        if (selected == null) return;
        try {
            Desktop.getDesktop().browse(downloadManager.openPlaybackPlayer(d.getId(), selected.index()));
        } catch (Exception ex) {
            WorkspaceConfirmDialog.showMessage(this, "Could not open playback: " + ex.getMessage(), "Playback");
        }
    }

    private void onChooseTorrentFiles() {
        Download d = getSelectedDownload();
        boolean canChoose = d != null && d.isTorrent() && !d.getTorrentFiles().isEmpty()
                && (d.getStatus() == DownloadStatus.AWAITING_SELECTION
                || (d.getStatus() == DownloadStatus.PAUSED && d.isTorrentSelectionPending()));
        if (!canChoose) {
            WorkspaceConfirmDialog.showMessage(this, "Select a torrent waiting for file selection.", "Choose torrent files");
            return;
        }
        var fileSelection = new TorrentFileSelectionPanel();
        fileSelection.setFiles(d.getTorrentFiles().stream()
                .map(file -> new TorrentFileSelectionPanel.Option(file.index(), file.path(), file.size())).toList(), true);
        long totalBytes = fileSelection.totalSizeBytes();
        JLabel header = new JLabel(d.getFileName() + "  •  Total size: " + SizeFormatter.formatBytes(totalBytes));
        header.setFont(new Font("Segoe UI", Font.BOLD, 12));
        var scroll = new javax.swing.JScrollPane(fileSelection);
        scroll.setPreferredSize(new Dimension(580, 300));
        JPanel container = new JPanel(new BorderLayout(0, 8));
        container.add(header, BorderLayout.NORTH);
        container.add(scroll, BorderLayout.CENTER);
        WorkspaceDialogTheme.style(container);
        if (WorkspaceConfirmDialog.show(this, container, "Select files to download", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        var indices = fileSelection.selectedIndices();
        if (indices.isEmpty()) { WorkspaceConfirmDialog.showMessage(this, "Select at least one file.", "Choose torrent files"); return; }
        try { downloadManager.selectTorrentFiles(d.getId(), indices); }
        catch (RuntimeException ex) { WorkspaceConfirmDialog.showMessage(this, ex.getMessage(), "Choose torrent files"); }
    }

    private void onDownloadLimit() {
        Download d = getSelectedDownload();
        if (d == null || d.isTorrent()) {
            WorkspaceConfirmDialog.showMessage(this, "Select an HTTP download first.", "Download speed limit");
            return;
        }
        javax.swing.JSpinner value = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(d.getDownloadLimitKiBps(), 0, 1048576, 1));
        JPanel form = new JPanel(new java.awt.FlowLayout());
        form.add(new JLabel("Limit in KiB/s (0 = unlimited)"));
        form.add(value);
        WorkspaceDialogTheme.style(form);
        if (WorkspaceConfirmDialog.show(this, form, "Download speed limit", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION)
            downloadManager.setDownloadLimit(d.getId(), ((Number) value.getValue()).intValue());
    }

    private void onScheduleSelected() {
        Download d = getSelectedDownload();
        if (d == null || (d.getStatus() != DownloadStatus.QUEUED && d.getStatus() != DownloadStatus.PAUSED)) {
            WorkspaceConfirmDialog.showMessage(this, "Pause a download or select a queued download first.", "Priority and Schedule");
            return;
        }
        scheduleDownloads(List.of(d));
    }

    private void scheduleDownloads(List<Download> selected) {
        List<Download> eligible = selected.stream().filter(d -> d.getStatus() == DownloadStatus.QUEUED
                || d.getStatus() == DownloadStatus.PAUSED).toList();
        if (eligible.isEmpty()) {
            WorkspaceConfirmDialog.showMessage(this, "Pause downloads or select queued downloads first.", "Priority and Schedule");
            return;
        }
        boolean single = eligible.size() == 1;
        String[] priorities = single ? new String[]{"Low", "Normal", "High"}
                : new String[]{"Keep current", "Low", "Normal", "High"};
        JComboBox<String> priority = new JComboBox<>(priorities);
        if (single) priority.setSelectedIndex(eligible.get(0).getPriority());
        String initial = single ? com.downloader.organization.DownloadSchedule.format(eligible.get(0).getNotBeforeEpochMs()) : "";
        JTextField when = new JTextField(initial, 20);
        JCheckBox changeTime = new JCheckBox("Change start time", single);
        when.setEnabled(single);
        changeTime.addActionListener(e -> when.setEnabled(changeTime.isSelected()));
        JPanel form = new JPanel(new java.awt.GridLayout(0, 1, 4, 4));
        form.add(new JLabel("Priority")); form.add(priority);
        form.add(changeTime);
        form.add(new JLabel("Start after (local ISO date and time, blank for immediate)")); form.add(when);
        WorkspaceDialogTheme.style(form);
        if (WorkspaceConfirmDialog.show(this, form, "Priority and Schedule", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            Long time = changeTime.isSelected() ? com.downloader.organization.DownloadSchedule.parse(when.getText()) : null;
            Integer level = single ? priority.getSelectedIndex() : priority.getSelectedIndex() - 1;
            if (!single && level < 0) level = null;
            downloadManager.updateScheduling(eligible.stream().map(Download::getId).toList(), level, time);
            Download d = eligible.get(0);
            if (single && d.getStatus() == DownloadStatus.PAUSED && WorkspaceConfirmDialog.show(this,
                    "Resume this download using the new schedule?", "Resume", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
                downloadManager.resumeDownload(d.getId());
        } catch (java.time.format.DateTimeParseException ex) {
            WorkspaceConfirmDialog.showMessage(this, "Use a date and time like 2027-01-01T14:30.", "Invalid start time");
        }
    }

    private void onRemoveSelected() {
        Download d = getSelectedDownload();
        if (d == null) {
            return;
        }
        JCheckBox deleteData = new JCheckBox(d.isTorrent()
                ? "Delete downloaded data and partial files"
                : "Delete downloaded file and partial file");
        JCheckBox deleteTorrentSource = new JCheckBox("Also delete the original .torrent file");
        JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        options.add(new JLabel("Remove \"" + d.getFileName() + "\" from the download list?"));
        options.add(Box.createVerticalStrut(8));
        options.add(deleteData);
        if (d.isTorrent()) {
            options.add(deleteTorrentSource);
            if (!hasLocalTorrentSource(d)) {
                deleteTorrentSource.setEnabled(false);
                deleteTorrentSource.setToolTipText("No local .torrent source file is associated with this transfer.");
            }
            options.add(new JLabel("Leave both boxes clear to keep the downloaded data and source file."));
        } else {
            options.add(new JLabel("When checked, both the completed and partial files are deleted."));
        }
        WorkspaceDialogTheme.style(options);
        if (WorkspaceConfirmDialog.show(this, options, "Remove Download", JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return;

        boolean deleteFiles = deleteData.isSelected();
        boolean deleteTorrent = d.isTorrent() && deleteTorrentSource.isSelected();
        if (deleteFiles || deleteTorrent) {
            StringBuilder details = new StringBuilder("Permanently delete selected local files?\n");
            if (deleteFiles) details.append("Downloaded data: ").append(d.getTargetFilePath()).append('\n');
            if (deleteTorrent) details.append("Torrent file: ").append(d.getUrl()).append('\n');
            if (WorkspaceConfirmDialog.show(this, details.toString(), "Confirm File Deletion", JOptionPane.OK_CANCEL_OPTION)
                    != JOptionPane.OK_OPTION) return;
        }
        downloadManager.removeDownload(d.getId(), deleteFiles, deleteTorrent);
    }

    private static boolean hasLocalTorrentSource(Download download) {
        String source = download.getUrl();
        if (source == null || source.isBlank() || com.downloader.engine.torrent.TorrentSources.isMagnet(source)
                || source.matches("(?i)^https?://.*") || source.matches("(?i)^ftp://.*")) return false;
        try {
            Path sourcePath = source.regionMatches(true, 0, "file:", 0, 5)
                    ? Path.of(java.net.URI.create(source)) : Paths.get(source);
            return sourcePath.getFileName() != null
                    && sourcePath.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".torrent");
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void onOpenFileSelected() {
        Download d = getSelectedDownload();
        if (d == null || (d.getStatus() != DownloadStatus.COMPLETED && d.getStatus() != DownloadStatus.SEEDING)) {
            return;
        }
        Path filePath = Paths.get(d.getTargetFilePath());
        if (!Files.exists(filePath)) {
            WorkspaceConfirmDialog.showMessage(this, "File no longer exists on disk:\n" + filePath, "File Not Found");
            return;
        }
        if (!Desktop.isDesktopSupported()) {
            WorkspaceConfirmDialog.showMessage(this, "Desktop file opening is not supported on this system.", "Unsupported");
            return;
        }
        try {
            Desktop.getDesktop().open(filePath.toFile());
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to open file: " + filePath, ex);
            WorkspaceConfirmDialog.showMessage(this, "Unable to open file: " + ex.getMessage(), "Open File Error");
        }
    }

    private void onOpenFolderSelected() {
        Download d = getSelectedDownload();
        if (d == null) {
            return;
        }
        Path targetPath = Paths.get(d.getTargetFilePath());
        Path dirPath = Paths.get(d.getDestinationDirectory());
        if (!Files.exists(dirPath)) {
            WorkspaceConfirmDialog.showMessage(this, "Folder does not exist:\n" + dirPath, "Folder Not Found");
            return;
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win") && Files.exists(targetPath)) {
            if (d.isTorrent()) targetPath = dirPath;
            try {
                new ProcessBuilder("explorer.exe", "/select,", targetPath.toAbsolutePath().toString()).start();
                return;
            } catch (IOException ex) {
                LOG.log(Level.FINE, "explorer /select failed, falling back to Desktop.open", ex);
            }
        }

        if (!Desktop.isDesktopSupported()) {
            WorkspaceConfirmDialog.showMessage(this, "Opening folders is not supported on this system.", "Unsupported");
            return;
        }
        try {
            Desktop.getDesktop().open(new File(dirPath.toString()));
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to open folder: " + dirPath, ex);
            WorkspaceConfirmDialog.showMessage(this, "Unable to open folder: " + ex.getMessage(), "Open Folder Error");
        }
    }

    private void onCopySelectedUrl() {
        Download d = getSelectedDownload();
        if (d != null && d.getUrl() != null) {
            copyToClipboard(d.getUrl());
        }
    }

    private void onCopySelectedSha() {
        Download d = getSelectedDownload();
        if (d != null && d.getSha256Checksum() != null) {
            copyToClipboard(d.getSha256Checksum());
        }
    }

    private static void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    private void onWindowClosing() {
        if (!SystemTray.isSupported() || trayIcon == null) { quitApplication(); return; }
        setVisible(false);
        if (!trayNoticeShown) {
            trayNoticeShown = true;
            trayIcon.displayMessage("VeloFetch is still running",
                    "Downloads continue in the background. Use the tray menu to reopen or quit.",
                    TrayIcon.MessageType.INFO);
        }
    }

    private void installTrayIcon() {
        if (!SystemTray.isSupported()) return;
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("Open VeloFetch");
            open.addActionListener(e -> SwingUtilities.invokeLater(this::showFromTray));
            MenuItem quit = new MenuItem("Quit VeloFetch");
            quit.addActionListener(e -> SwingUtilities.invokeLater(this::quitApplication));
            menu.add(open);
            menu.addSeparator();
            menu.add(quit);
            TrayIcon icon = new TrayIcon(com.downloader.branding.VeloFetchMark.windowIcons().get(0), "VeloFetch", menu);
            icon.setImageAutoSize(true);
            icon.addActionListener(e -> SwingUtilities.invokeLater(this::showFromTray));
            SystemTray.getSystemTray().add(icon);
            this.trayIcon = icon;
        } catch (java.awt.AWTException ex) {
            LOG.log(Level.WARNING, "Could not add VeloFetch to the system tray", ex);
        }
    }

    private void removeTrayIcon() {
        if (trayIcon != null && SystemTray.isSupported()) {
            SystemTray.getSystemTray().remove(trayIcon);
            trayIcon = null;
        }
    }

    @Override
    public void dispose() {
        if (uiRefreshTimer != null) {
            uiRefreshTimer.stop();
        }
        removeTrayIcon();
        super.dispose();
    }

    private void quitApplication() {
        int active = downloadManager.getActiveDownloadCount();
        if (active > 0) {
            int choice = WorkspaceConfirmDialog.show(this,
                    active + " download(s) are currently active.\n"
                            + "Exit now? Active downloads will be paused and saved for recovery on next launch.",
                    "Confirm Exit", JOptionPane.YES_NO_OPTION);
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }
        uiRefreshTimer.stop();
        removeTrayIcon();
        setVisible(false);
        dispose();
        new Thread(() -> {
            downloadManager.shutdown();
            System.exit(0);
        }, "shutdown-thread").start();
    }

    @Override
    public void onDownloadUpdated(Download download) {
        scheduleRefresh();
    }

    @Override
    public void onDownloadListChanged() {
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        if (!refreshScheduled) {
            refreshScheduled = true;
            SwingUtilities.invokeLater(() -> {
                refreshScheduled = false;
                refreshView();
            });
        }
    }

    private void refreshView() {
        Download previouslySelected = getSelectedDownload();
        String selectedId = previouslySelected != null ? previouslySelected.getId() : null;

        List<Download> allDownloads = downloadManager.getDownloadsSnapshot();
        refreshCategoryFilter(allDownloads);
        List<Download> filtered = applyFilters(allDownloads);
        tableModel.refreshVisibleRows(filtered);

        if (selectedId != null) {
            int newRow = tableModel.indexOfId(selectedId);
            if (newRow >= 0 && downloadTable.getSelectedRow() != newRow) {
                downloadTable.setRowSelectionInterval(newRow, newRow);
            }
        }

        updateControlsAndDetails();
        updateFooterStats(allDownloads);
    }

    private List<Download> applyFilters(List<Download> all) {
        String query = searchField.getText() != null ? searchField.getText().trim().toLowerCase(Locale.ROOT) : "";
        String category = currentPage == WorkspacePage.OVERVIEW || categoryFilter.getSelectedItem() == null
                ? "All categories" : categoryFilter.getSelectedItem().toString();
        if (currentPage != WorkspacePage.TORRENTS && currentPage != WorkspacePage.HISTORY
                && activeFilter == FilterMode.ALL && query.isEmpty() && category.equals("All categories")) {
            return all;
        }
        List<Download> filtered = new ArrayList<>(all.size());
        for (Download d : all) {
            if (currentPage == WorkspacePage.TORRENTS && !d.isTorrent()) continue;
            if (currentPage == WorkspacePage.HISTORY && !com.downloader.organization.DownloadHistory.contains(d)) continue;
            if (!category.equals("All categories") && !category.equalsIgnoreCase(d.getCategory())) continue;
            if (!matchesFilter(d, activeFilter) && !(currentPage == WorkspacePage.HISTORY
                    && activeFilter == FilterMode.COMPLETED && d.getStatus() == DownloadStatus.SEEDING)) {
                continue;
            }
            if (!query.isEmpty()) {
                String name = d.getFileName() != null ? d.getFileName().toLowerCase(Locale.ROOT) : "";
                String url = d.getUrl() != null ? d.getUrl().toLowerCase(Locale.ROOT) : "";
                if (!name.contains(query) && !url.contains(query)
                        && !d.getCategory().toLowerCase(Locale.ROOT).contains(query)
                        && !d.getPackageName().toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
            }
            filtered.add(d);
        }
        if (currentPage == WorkspacePage.HISTORY) filtered.sort(com.downloader.organization.DownloadHistory.comparator(
                (com.downloader.organization.DownloadHistory.Order) historyOrder.getSelectedItem()));
        return filtered;
    }

    private void exportHistory() {
        var rows = applyFilters(downloadManager.getDownloadsSnapshot()).stream()
                .map(com.downloader.organization.DownloadHistory.Row::of).toList();
        if (rows.isEmpty()) {
            WorkspaceConfirmDialog.showMessage(this, "There are no history entries to export.", "Export history");
            return;
        }
        Path selected = WorkspaceFileDialogs.saveFile(this, "Export Visible History", "download-history.csv", "csv");
        if (selected == null) return;
        Path path = selected;
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
            path = path.resolveSibling(path.getFileName() + ".csv");
        boolean replace = Files.exists(path);
        if (replace && WorkspaceConfirmDialog.show(this, "Replace the existing CSV file?", "Export history",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        final Path destination = path;
        exportHistoryButton.setEnabled(false);
        new javax.swing.SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws IOException {
                var options = replace
                        ? new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING}
                        : new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.CREATE_NEW};
                try (var writer = Files.newBufferedWriter(destination, java.nio.charset.StandardCharsets.UTF_8, options)) {
                    com.downloader.organization.DownloadHistory.writeCsv(writer, rows);
                }
                return null;
            }
            @Override protected void done() {
                exportHistoryButton.setEnabled(true);
                try { get(); WorkspaceConfirmDialog.showMessage(MainFrame.this, "History exported successfully.", "Export history"); }
                catch (Exception ex) { WorkspaceConfirmDialog.showMessage(MainFrame.this, "Unable to export history: " + ex.getMessage(), "Export failed"); }
            }
        }.execute();
    }

    private static boolean matchesFilter(Download d, FilterMode mode) {
        DownloadStatus s = d.getStatus();
        return switch (mode) {
            case ALL -> true;
            case ACTIVE -> s.isActive();
            case QUEUED -> s == DownloadStatus.QUEUED;
            case PAUSED -> s == DownloadStatus.PAUSED;
            case COMPLETED -> s == DownloadStatus.COMPLETED;
            case FAILED -> s == DownloadStatus.FAILED || s == DownloadStatus.CANCELLED;
        };
    }

    private void updateControlsAndDetails() {
        Download d = getSelectedDownload();
        if (d == null) {
            chooseTorrentFilesButton.setVisible(false);
            chooseTorrentFilesButton.setEnabled(false);
            playTorrentButton.setEnabled(false);
            torrentDetailsButton.setEnabled(false);
            recheckTorrentButton.setEnabled(false);
            startButton.setEnabled(false);
            pauseButton.setEnabled(false);
            resumeButton.setEnabled(false);
            cancelButton.setEnabled(false);
            removeButton.setEnabled(false);
            openFileButton.setEnabled(false);
            openFolderButton.setEnabled(false);
            copyUrlButton.setEnabled(false);
            copyShaButton.setEnabled(false);
            int selectedCount = selectedDownloads().size();
            selectionTitleLabel.setText(selectedCount > 1 ? selectedCount + " downloads selected" : "No download selected");
            selectionDetailLabel.setText(selectedCount > 1 ? "Use Bulk actions to manage the selection."
                    : "Select a download to inspect live segment progress, checksums, or file location.");
            selectionDetailLabel.setForeground(DesktopTheme.colors().muted());
            segmentVisualizer.setDownload(null);
            return;
        }

        DownloadStatus status = d.getStatus();
        boolean isTorrent = d.isTorrent();
        boolean awaitingFilePick = isTorrent && !d.getTorrentFiles().isEmpty()
                && (status == DownloadStatus.AWAITING_SELECTION
                || (status == DownloadStatus.PAUSED && d.isTorrentSelectionPending()));
        chooseTorrentFilesButton.setVisible(awaitingFilePick);
        chooseTorrentFilesButton.setEnabled(awaitingFilePick);
        playTorrentButton.setEnabled(isTorrent);
        torrentDetailsButton.setEnabled(isTorrent);
        recheckTorrentButton.setEnabled(isTorrent);
        startButton.setEnabled(status.canStart());
        pauseButton.setEnabled(status.canPause());
        resumeButton.setEnabled(status.canResume());
        cancelButton.setEnabled(status.canCancel());
        removeButton.setEnabled(true);
        // Never touch Files.exists() on the EDT — check disk only when user clicks Open
        openFileButton.setEnabled(status == DownloadStatus.COMPLETED || status == DownloadStatus.SEEDING);
        openFolderButton.setEnabled(d.getDestinationDirectory() != null && !d.getDestinationDirectory().isBlank());
        copyUrlButton.setEnabled(d.getUrl() != null);
        copyShaButton.setEnabled(d.getSha256Checksum() != null);

        String modeText = d.isTorrent() ? "Torrent" : d.isRangeSupported()
                ? ("Parallel (" + d.getThreadCount() + " threads)")
                : "Single-stream";
        selectionTitleLabel.setText(d.getFileName() + "  •  " + modeText + "  •  " + d.getTargetFilePath());

        if (status == DownloadStatus.FAILED && d.getErrorMessage() != null) {
            selectionDetailLabel.setForeground(new Color(185, 28, 28));
            selectionDetailLabel.setText("Error: " + d.getErrorMessage());
        } else if (awaitingFilePick) {
            selectionDetailLabel.setForeground(DesktopTheme.colors().accent());
            selectionDetailLabel.setText("Metadata ready (" + d.getTorrentFiles().size() + " files, "
                    + SizeFormatter.formatBytes(d.getTotalSize()) + ") — click 'Choose files' to start downloading.");
        } else if (d.isTorrent() && status.isActive()) {
            selectionDetailLabel.setForeground(DesktopTheme.colors().muted());
            selectionDetailLabel.setText(d.getTorrentActivity() + "  •  Peers: " + d.getPeerCount() + "  •  Upload: "
                    + SizeFormatter.formatSpeed(d.getUploadRate()) + "  •  Ratio "
                    + String.format(java.util.Locale.ROOT, "%.2f", d.getTorrentRatio()));
        } else if (status == DownloadStatus.COMPLETED && d.getVerificationMessage() != null) {
            selectionDetailLabel.setForeground(DesktopTheme.isDark() ? new Color(110, 220, 160) : new Color(21, 128, 61));
            selectionDetailLabel.setText(d.getVerificationMessage());
        } else {
            selectionDetailLabel.setForeground(DesktopTheme.colors().muted());
            selectionDetailLabel.setText("URL: " + d.getUrl());
        }

        segmentVisualizer.setDownload(d);
    }

    private void updateFooterStats(List<Download> all) {
        int total = all.size();
        int active = 0;
        int paused = 0;
        int completed = 0;
        for (Download d : all) {
            if (d.getStatus().isActive()) {
                active++;
            } else if (d.getStatus() == DownloadStatus.PAUSED) {
                paused++;
            } else if (d.getStatus() == DownloadStatus.COMPLETED) {
                completed++;
            }
        }
        double totalSpeed = downloadManager.getTotalCurrentSpeed();
        speedHistory.sample(totalSpeed, System.nanoTime());

        totalDownloadsLabel.setText("Total Downloads: " + total);
        activeDownloadsLabel.setText("Active: " + active);
        completedDownloadsLabel.setText("Completed: " + completed);
        totalSpeedLabel.setText("Total Speed: " + SizeFormatter.formatSpeed(totalSpeed));
        metricTotal.setText(String.valueOf(total));
        metricActive.setText(String.valueOf(active));
        metricSpeed.setText(SizeFormatter.formatSpeed(totalSpeed));

        pauseAllButton.setEnabled(active > 0);
        resumeAllButton.setEnabled(paused > 0);
        clearCompletedButton.setEnabled(completed > 0);
    }

    private static JButton createAccentButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text);
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setOpaque(true);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private static void styleControlButton(JButton btn) {
        var p = DesktopTheme.colors();
        WorkspaceControls.install(btn);
        btn.setFocusPainted(true);
        btn.setBackground(p.surface());
        btn.setForeground(p.text());
        btn.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(p.border()),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        btn.setBorderPainted(false);
        btn.setOpaque(false);
        btn.putClientProperty("workspace.outline", Boolean.TRUE);
        btn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private static Component createVerticalSeparator() {
        JSeparator sep = new JSeparator(SwingConstants.VERTICAL);
        sep.setPreferredSize(new Dimension(2, 22));
        return sep;
    }

    private static final class TextCellRenderer extends DefaultTableCellRenderer {
        private final boolean bold;

        TextCellRenderer(int align, boolean bold) {
            this.bold = bold;
            setHorizontalAlignment(align);
            setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, 12));
            if (!isSelected) {
                setBackground(DesktopTheme.colors().surface());
                setForeground(DesktopTheme.colors().text());
            }
            return this;
        }
    }

    private static final class SmoothProgressRenderer extends JPanel implements javax.swing.table.TableCellRenderer {
        private double percentage = 0.0;
        private DownloadStatus status = DownloadStatus.QUEUED;
        private boolean selected = false;
        private int rowIndex = 0;

        SmoothProgressRenderer() {
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {
            if (value instanceof Download d) {
                this.percentage = d.getProgressPercentage();
                this.status = d.getStatus();
            } else {
                this.percentage = 0.0;
                this.status = DownloadStatus.QUEUED;
            }
            this.selected = isSelected;
            this.rowIndex = row;
            setBackground(isSelected ? DesktopTheme.colors().selected() : DesktopTheme.colors().surface());
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int padX = 8;
            int padY = 9;
            int w = Math.max(10, getWidth() - padX * 2);
            int h = Math.max(10, getHeight() - padY * 2);
            int arc = 10;

            g2.setColor(DesktopTheme.colors().track());
            g2.fillRoundRect(padX, padY, w, h, arc, arc);

            int fillW = (int) Math.round((w * Math.max(0.0, Math.min(100.0, percentage))) / 100.0);
            if (fillW > 0) {
                Color fillColor = switch (status) {
                    case COMPLETED -> new Color(22, 163, 74);
                    case PAUSED -> new Color(217, 119, 6);
                    case FAILED, CANCELLED -> new Color(220, 38, 38);
                    case RETRYING -> new Color(234, 88, 12);
                    default -> DesktopTheme.colors().accent();
                };
                g2.setColor(fillColor);
                g2.fillRoundRect(padX, padY, Math.max(fillW, arc / 2), h, arc, arc);
            }

            String label = String.format(Locale.US, "%.1f%%", percentage);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
            var fm = g2.getFontMetrics();
            int textX = padX + (w - fm.stringWidth(label)) / 2;
            int textY = padY + ((h - fm.getHeight()) / 2) + fm.getAscent();
            g2.setColor(fillW > w / 2 ? Color.WHITE : DesktopTheme.colors().text());
            g2.drawString(label, textX, textY);
            g2.dispose();
        }
    }

    private static final class PillStatusRenderer extends JPanel implements javax.swing.table.TableCellRenderer {
        private DownloadStatus status = DownloadStatus.QUEUED;
        private Color pillBg = new Color(241, 245, 249);
        private Color pillFg = new Color(51, 65, 85);

        PillStatusRenderer() {
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {
            this.status = (value instanceof DownloadStatus ds) ? ds : DownloadStatus.QUEUED;
            setBackground(isSelected ? DesktopTheme.colors().selected() : DesktopTheme.colors().surface());

            switch (status) {
                case DOWNLOADING, SEEDING -> {
                    pillBg = new Color(219, 234, 254);
                    pillFg = new Color(29, 78, 216);
                }
                case CONNECTING, VERIFYING -> {
                    pillBg = new Color(224, 242, 254);
                    pillFg = new Color(3, 105, 161);
                }
                case AWAITING_SELECTION -> {
                    pillBg = new Color(224, 231, 255);
                    pillFg = new Color(67, 56, 202);
                }
                case COMPLETED -> {
                    pillBg = new Color(220, 252, 231);
                    pillFg = new Color(21, 128, 61);
                }
                case PAUSED -> {
                    pillBg = new Color(254, 243, 199);
                    pillFg = new Color(180, 83, 9);
                }
                case RETRYING -> {
                    pillBg = new Color(255, 237, 213);
                    pillFg = new Color(194, 65, 12);
                }
                case FAILED -> {
                    pillBg = new Color(254, 226, 226);
                    pillFg = new Color(185, 28, 28);
                }
                case CANCELLED -> {
                    pillBg = new Color(241, 245, 249);
                    pillFg = new Color(100, 116, 139);
                }
                case QUEUED -> {
                    pillBg = new Color(243, 232, 255);
                    pillFg = new Color(107, 33, 168);
                }
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            String text = status.getDisplayName();
            g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
            var fm = g2.getFontMetrics();
            int pillW = Math.min(getWidth() - 12, fm.stringWidth(text) + 20);
            int pillH = 22;
            int x = (getWidth() - pillW) / 2;
            int y = (getHeight() - pillH) / 2;

            g2.setColor(pillBg);
            g2.fillRoundRect(x, y, pillW, pillH, 12, 12);

            g2.setColor(pillFg);
            int textX = x + (pillW - fm.stringWidth(text)) / 2;
            int textY = y + ((pillH - fm.getHeight()) / 2) + fm.getAscent();
            g2.drawString(text, textX, textY);
            g2.dispose();
        }
    }

    /**
     * Visualizes per-segment progress in real time for the currently selected download.
     */
    private static final class SegmentVisualizerPanel extends JPanel {
        private Download download;

        SegmentVisualizerPanel() {
            setPreferredSize(new Dimension(0, 18));
            setOpaque(false);
        }

        void setDownload(Download download) {
            this.download = download;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Download d = this.download;
            if (d == null) {
                return;
            }
            List<DownloadSegment> segments = d.getSegmentsSnapshot();
            if (segments.isEmpty()) {
                return;
            }

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int count = segments.size();
            int gap = 4;
            int totalW = getWidth();
            int h = 10;
            int y = (getHeight() - h) / 2;
            double segW = Math.max(4.0, (totalW - (gap * (count - 1))) / (double) count);

            for (int i = 0; i < count; i++) {
                DownloadSegment seg = segments.get(i);
                int x = (int) Math.round(i * (segW + gap));
                int w = (int) Math.round(segW);

                g2.setColor(DesktopTheme.colors().track());
                g2.fillRoundRect(x, y, w, h, 4, 4);

                double ratio;
                if (seg.getStatus() == SegmentStatus.COMPLETED) {
                    ratio = 1.0;
                } else {
                    long expected = seg.getExpectedLength();
                    ratio = expected > 0 ? Math.min(1.0, seg.getDownloadedBytes() / (double) expected) : 0.0;
                }
                int fillW = (int) Math.round(w * ratio);
                if (fillW > 0) {
                    Color c = switch (seg.getStatus()) {
                        case COMPLETED -> new Color(22, 163, 74);
                        case PAUSED -> new Color(217, 119, 6);
                        case FAILED -> new Color(220, 38, 38);
                        default -> DesktopTheme.colors().accent();
                    };
                    g2.setColor(c);
                    g2.fillRoundRect(x, y, Math.max(4, fillW), h, 4, 4);
                }
            }
            g2.dispose();
        }
    }
}
