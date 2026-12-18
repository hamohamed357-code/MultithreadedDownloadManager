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
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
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
    private final JTable downloadTable = new JTable(tableModel);

    // Header buttons
    private final JButton addDownloadButton = createAccentButton("+ Add Download", ACCENT_BLUE, Color.WHITE);
    private final JButton pauseAllButton = createAccentButton("Pause All", new Color(51, 65, 85), Color.WHITE);
    private final JButton resumeAllButton = createAccentButton("Resume All", new Color(51, 65, 85), Color.WHITE);
    private final JButton settingsButton = createAccentButton("Settings", new Color(30, 41, 59), Color.WHITE);

    // Control buttons
    private final JButton startButton = new JButton("Start");
    private final JButton pauseButton = new JButton("Pause");
    private final JButton resumeButton = new JButton("Resume");
    private final JButton cancelButton = new JButton("Cancel");
    private final JButton removeButton = new JButton("Remove");
    private final JButton openFileButton = new JButton("Open File");
    private final JButton openFolderButton = new JButton("Open Folder");
    private final JButton clearCompletedButton = new JButton("Clear Completed");

    // Filter & search
    private FilterMode activeFilter = FilterMode.ALL;
    private final JTextField searchField = new JTextField(18);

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

    public MainFrame(DownloadManager downloadManager) {
        super("Multithreaded Download Manager");
        this.downloadManager = downloadManager;
        this.downloadManager.addListener(this);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1060, 680));
        setSize(1200, 740);
        setLocationRelativeTo(null);

        buildUi();
        configureTable();
        wireEvents();

        this.uiRefreshTimer = new Timer(200, e -> refreshView());
        this.uiRefreshTimer.start();

        refreshView();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(HEADER_BG);
        header.setBorder(BorderFactory.createEmptyBorder(14, 22, 14, 22));

        JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setOpaque(false);

        JLabel titleLabel = new JLabel("Multithreaded Download Manager");
        titleLabel.setForeground(HEADER_FG);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));

        JLabel subtitleLabel = new JLabel("Sparse multi-GB byte-range engine  •  Instant pause/resume  •  SHA-256 verification");
        subtitleLabel.setForeground(new Color(148, 163, 184));
        subtitleLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        titleBox.add(titleLabel);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(subtitleLabel);

        JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        headerActions.setOpaque(false);
        headerActions.add(addDownloadButton);
        headerActions.add(pauseAllButton);
        headerActions.add(resumeAllButton);
        headerActions.add(settingsButton);

        header.add(titleBox, BorderLayout.WEST);
        header.add(headerActions, BorderLayout.EAST);

        // Controls toolbar
        JPanel controlsBar = new JPanel(new BorderLayout());
        controlsBar.setBackground(TOOLBAR_BG);
        controlsBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_COLOR),
                BorderFactory.createEmptyBorder(8, 18, 8, 18)
        ));

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttonRow.setOpaque(false);
        styleControlButton(startButton);
        styleControlButton(pauseButton);
        styleControlButton(resumeButton);
        styleControlButton(cancelButton);
        styleControlButton(removeButton);
        styleControlButton(openFileButton);
        styleControlButton(openFolderButton);
        styleControlButton(clearCompletedButton);

        buttonRow.add(startButton);
        buttonRow.add(pauseButton);
        buttonRow.add(resumeButton);
        buttonRow.add(cancelButton);
        buttonRow.add(createVerticalSeparator());
        buttonRow.add(removeButton);
        buttonRow.add(clearCompletedButton);
        buttonRow.add(createVerticalSeparator());
        buttonRow.add(openFileButton);
        buttonRow.add(openFolderButton);

        controlsBar.add(buttonRow, BorderLayout.WEST);

        // Filter & Search bar
        JPanel filterBar = new JPanel(new BorderLayout(12, 0));
        filterBar.setBackground(FILTER_BG);
        filterBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_COLOR),
                BorderFactory.createEmptyBorder(7, 18, 7, 18)
        ));

        JPanel filterChips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filterChips.setOpaque(false);
        ButtonGroup filterGroup = new ButtonGroup();
        for (FilterMode mode : FilterMode.values()) {
            JToggleButton chip = createFilterChip(mode);
            filterGroup.add(chip);
            filterChips.add(chip);
            if (mode == FilterMode.ALL) {
                chip.setSelected(true);
            }
        }

        JPanel searchBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        searchBox.setOpaque(false);
        JLabel searchLabel = new JLabel("Search:");
        searchLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        searchLabel.setForeground(new Color(100, 116, 139));
        searchField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        searchField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(203, 213, 225)),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));
        searchField.setToolTipText("Filter downloads by file name or URL");
        searchBox.add(searchLabel);
        searchBox.add(searchField);

        filterBar.add(filterChips, BorderLayout.WEST);
        filterBar.add(searchBox, BorderLayout.EAST);

        JPanel topStack = new JPanel(new BorderLayout());
        topStack.add(header, BorderLayout.NORTH);
        JPanel subBars = new JPanel(new BorderLayout());
        subBars.add(controlsBar, BorderLayout.NORTH);
        subBars.add(filterBar, BorderLayout.SOUTH);
        topStack.add(subBars, BorderLayout.SOUTH);
        root.add(topStack, BorderLayout.NORTH);

        // Center Table
        JScrollPane scrollPane = new JScrollPane(downloadTable);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(Color.WHITE);
        root.add(scrollPane, BorderLayout.CENTER);

        // Bottom container (Inspector Card + Stats Footer)
        JPanel bottomContainer = new JPanel(new BorderLayout());

        JPanel inspectorPanel = new JPanel(new BorderLayout(12, 6));
        inspectorPanel.setBackground(new Color(250, 251, 253));
        inspectorPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, BORDER_COLOR),
                BorderFactory.createEmptyBorder(10, 20, 10, 20)
        ));

        JPanel inspectorText = new JPanel();
        inspectorText.setLayout(new BoxLayout(inspectorText, BoxLayout.Y_AXIS));
        inspectorText.setOpaque(false);

        selectionTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        selectionTitleLabel.setForeground(new Color(30, 41, 59));
        selectionDetailLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        selectionDetailLabel.setForeground(new Color(71, 85, 105));

        inspectorText.add(selectionTitleLabel);
        inspectorText.add(Box.createVerticalStrut(2));
        inspectorText.add(selectionDetailLabel);

        JPanel inspectorRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        inspectorRight.setOpaque(false);
        styleControlButton(copyUrlButton);
        styleControlButton(copyShaButton);
        copyUrlButton.setEnabled(false);
        copyShaButton.setEnabled(false);
        inspectorRight.add(copyUrlButton);
        inspectorRight.add(copyShaButton);

        JPanel inspectorTop = new JPanel(new BorderLayout(12, 0));
        inspectorTop.setOpaque(false);
        inspectorTop.add(inspectorText, BorderLayout.CENTER);
        inspectorTop.add(inspectorRight, BorderLayout.EAST);

        inspectorPanel.add(inspectorTop, BorderLayout.NORTH);
        inspectorPanel.add(segmentVisualizer, BorderLayout.SOUTH);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 24, 8));
        footer.setBackground(FOOTER_BG);
        footer.setBorder(BorderFactory.createEmptyBorder(2, 12, 2, 12));

        Font statFont = new Font("Segoe UI", Font.BOLD, 12);
        totalDownloadsLabel.setFont(statFont);
        totalDownloadsLabel.setForeground(new Color(30, 41, 59));
        activeDownloadsLabel.setFont(statFont);
        activeDownloadsLabel.setForeground(new Color(29, 78, 216));
        completedDownloadsLabel.setFont(statFont);
        completedDownloadsLabel.setForeground(new Color(21, 128, 61));
        totalSpeedLabel.setFont(statFont);
        totalSpeedLabel.setForeground(new Color(15, 118, 110));

        footer.add(totalDownloadsLabel);
        footer.add(activeDownloadsLabel);
        footer.add(completedDownloadsLabel);
        footer.add(totalSpeedLabel);

        bottomContainer.add(inspectorPanel, BorderLayout.NORTH);
        bottomContainer.add(footer, BorderLayout.SOUTH);
        root.add(bottomContainer, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JToggleButton createFilterChip(FilterMode mode) {
        JToggleButton chip = new JToggleButton(mode.label);
        chip.setFont(new Font("Segoe UI", Font.BOLD, 11));
        chip.setFocusPainted(false);
        chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        chip.setBorder(BorderFactory.createEmptyBorder(5, 11, 5, 11));
        chip.addActionListener(e -> {
            activeFilter = mode;
            refreshView();
        });
        return chip;
    }

    private void configureTable() {
        downloadTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        downloadTable.setRowHeight(38);
        downloadTable.setFillsViewportHeight(true);
        downloadTable.setShowVerticalLines(false);
        downloadTable.setShowHorizontalLines(true);
        downloadTable.setGridColor(new Color(241, 245, 249));
        downloadTable.setIntercellSpacing(new Dimension(0, 1));
        downloadTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        downloadTable.setSelectionBackground(ROW_SEL_BG);
        downloadTable.setSelectionForeground(new Color(15, 23, 42));
        downloadTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        downloadTable.getTableHeader().setBackground(new Color(248, 250, 252));
        downloadTable.getTableHeader().setForeground(new Color(71, 85, 105));
        downloadTable.getTableHeader().setPreferredSize(new Dimension(0, 32));
        downloadTable.getTableHeader().setReorderingAllowed(false);

        TableColumnModel cols = downloadTable.getColumnModel();
        cols.getColumn(DownloadTableModel.COL_FILE_NAME).setPreferredWidth(250);
        cols.getColumn(DownloadTableModel.COL_FILE_SIZE).setPreferredWidth(155);
        cols.getColumn(DownloadTableModel.COL_PERCENTAGE).setPreferredWidth(70);
        cols.getColumn(DownloadTableModel.COL_PROGRESS_BAR).setPreferredWidth(180);
        cols.getColumn(DownloadTableModel.COL_SPEED).setPreferredWidth(95);
        cols.getColumn(DownloadTableModel.COL_ETA).setPreferredWidth(85);
        cols.getColumn(DownloadTableModel.COL_THREADS).setPreferredWidth(70);
        cols.getColumn(DownloadTableModel.COL_STATUS).setPreferredWidth(115);

        cols.getColumn(DownloadTableModel.COL_FILE_NAME).setCellRenderer(new TextCellRenderer(SwingConstants.LEFT, true));
        cols.getColumn(DownloadTableModel.COL_FILE_SIZE).setCellRenderer(new TextCellRenderer(SwingConstants.LEFT, false));
        cols.getColumn(DownloadTableModel.COL_PERCENTAGE).setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
        cols.getColumn(DownloadTableModel.COL_SPEED).setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
        cols.getColumn(DownloadTableModel.COL_ETA).setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));
        cols.getColumn(DownloadTableModel.COL_THREADS).setCellRenderer(new TextCellRenderer(SwingConstants.CENTER, false));

        cols.getColumn(DownloadTableModel.COL_PROGRESS_BAR).setCellRenderer(new SmoothProgressRenderer());
        cols.getColumn(DownloadTableModel.COL_STATUS).setCellRenderer(new PillStatusRenderer());

        // Context menu on table rows
        JPopupMenu popup = new JPopupMenu();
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
                    Download selected = getSelectedDownload();
                    if (selected != null && selected.getStatus() == DownloadStatus.COMPLETED) {
                        onOpenFileSelected();
                    }
                }
            }

            private void selectRowAtPoint(MouseEvent e) {
                int row = downloadTable.rowAtPoint(e.getPoint());
                if (row >= 0 && row < downloadTable.getRowCount()) {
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

    private void wireEvents() {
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
        int viewRow = downloadTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int modelRow = downloadTable.convertRowIndexToModel(viewRow);
        return tableModel.getDownloadAt(modelRow);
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
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Cancel download \"" + d.getFileName() + "\" and discard partial temporary data?",
                "Confirm Cancel",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (choice == JOptionPane.YES_OPTION) {
            downloadManager.cancelDownload(d.getId());
        }
    }

    private void onRemoveSelected() {
        Download d = getSelectedDownload();
        if (d == null) {
            return;
        }

        JCheckBox deleteFileCheckBox = new JCheckBox("Also delete downloaded/partial file from disk");
        deleteFileCheckBox.setSelected(false);

        Object[] message = {
                "Remove \"" + d.getFileName() + "\" from the download list?",
                deleteFileCheckBox
        };

        int choice = JOptionPane.showConfirmDialog(
                this,
                message,
                "Remove Download",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        boolean deleteFiles = deleteFileCheckBox.isSelected();
        if (deleteFiles) {
            int confirmDelete = JOptionPane.showConfirmDialog(
                    this,
                    "Are you sure you want to permanently delete the file on disk?\n" + d.getTargetFilePath(),
                    "Confirm File Deletion",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (confirmDelete != JOptionPane.YES_OPTION) {
                deleteFiles = false;
            }
        }

        downloadManager.removeDownload(d.getId(), deleteFiles);
    }

    private void onOpenFileSelected() {
        Download d = getSelectedDownload();
        if (d == null || d.getStatus() != DownloadStatus.COMPLETED) {
            return;
        }
        Path filePath = Paths.get(d.getTargetFilePath());
        if (!Files.exists(filePath)) {
            JOptionPane.showMessageDialog(this, "File no longer exists on disk:\n" + filePath,
                    "File Not Found", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!Desktop.isDesktopSupported()) {
            JOptionPane.showMessageDialog(this, "Desktop file opening is not supported on this system.",
                    "Unsupported", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            Desktop.getDesktop().open(filePath.toFile());
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to open file: " + filePath, ex);
            JOptionPane.showMessageDialog(this, "Unable to open file: " + ex.getMessage(),
                    "Open File Error", JOptionPane.ERROR_MESSAGE);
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
            JOptionPane.showMessageDialog(this, "Folder does not exist:\n" + dirPath,
                    "Folder Not Found", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win") && Files.exists(targetPath)) {
            try {
                new ProcessBuilder("explorer.exe", "/select,", targetPath.toAbsolutePath().toString()).start();
                return;
            } catch (IOException ex) {
                LOG.log(Level.FINE, "explorer /select failed, falling back to Desktop.open", ex);
            }
        }

        if (!Desktop.isDesktopSupported()) {
            JOptionPane.showMessageDialog(this, "Opening folders is not supported on this system.",
                    "Unsupported", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            Desktop.getDesktop().open(new File(dirPath.toString()));
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to open folder: " + dirPath, ex);
            JOptionPane.showMessageDialog(this, "Unable to open folder: " + ex.getMessage(),
                    "Open Folder Error", JOptionPane.ERROR_MESSAGE);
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
        int active = downloadManager.getActiveDownloadCount();
        if (active > 0) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    active + " download(s) are currently active.\n"
                            + "Exit now? Active downloads will be paused and saved for recovery on next launch.",
                    "Confirm Exit",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE
            );
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }
        uiRefreshTimer.stop();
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
        if (activeFilter == FilterMode.ALL && query.isEmpty()) {
            return all;
        }
        List<Download> filtered = new ArrayList<>(all.size());
        for (Download d : all) {
            if (!matchesFilter(d, activeFilter)) {
                continue;
            }
            if (!query.isEmpty()) {
                String name = d.getFileName() != null ? d.getFileName().toLowerCase(Locale.ROOT) : "";
                String url = d.getUrl() != null ? d.getUrl().toLowerCase(Locale.ROOT) : "";
                if (!name.contains(query) && !url.contains(query)) {
                    continue;
                }
            }
            filtered.add(d);
        }
        return filtered;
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
            startButton.setEnabled(false);
            pauseButton.setEnabled(false);
            resumeButton.setEnabled(false);
            cancelButton.setEnabled(false);
            removeButton.setEnabled(false);
            openFileButton.setEnabled(false);
            openFolderButton.setEnabled(false);
            copyUrlButton.setEnabled(false);
            copyShaButton.setEnabled(false);
            selectionTitleLabel.setText("No download selected");
            selectionDetailLabel.setText("Select a download to inspect live segment progress, checksums, or file location.");
            selectionDetailLabel.setForeground(new Color(71, 85, 105));
            segmentVisualizer.setDownload(null);
            return;
        }

        DownloadStatus status = d.getStatus();
        startButton.setEnabled(status.canStart());
        pauseButton.setEnabled(status.canPause());
        resumeButton.setEnabled(status.canResume());
        cancelButton.setEnabled(status.canCancel());
        removeButton.setEnabled(true);
        // Never touch Files.exists() on the EDT — check disk only when user clicks Open
        openFileButton.setEnabled(status == DownloadStatus.COMPLETED);
        openFolderButton.setEnabled(d.getDestinationDirectory() != null && !d.getDestinationDirectory().isBlank());
        copyUrlButton.setEnabled(d.getUrl() != null);
        copyShaButton.setEnabled(d.getSha256Checksum() != null);

        String modeText = d.isRangeSupported()
                ? ("Parallel (" + d.getThreadCount() + " threads)")
                : "Single-stream";
        selectionTitleLabel.setText(d.getFileName() + "  •  " + modeText + "  •  " + d.getTargetFilePath());

        if (status == DownloadStatus.FAILED && d.getErrorMessage() != null) {
            selectionDetailLabel.setForeground(new Color(185, 28, 28));
            selectionDetailLabel.setText("Error: " + d.getErrorMessage());
        } else if (status == DownloadStatus.COMPLETED && d.getVerificationMessage() != null) {
            selectionDetailLabel.setForeground(new Color(21, 128, 61));
            selectionDetailLabel.setText(d.getVerificationMessage());
        } else {
            selectionDetailLabel.setForeground(new Color(71, 85, 105));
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

        totalDownloadsLabel.setText("Total Downloads: " + total);
        activeDownloadsLabel.setText("Active: " + active);
        completedDownloadsLabel.setText("Completed: " + completed);
        totalSpeedLabel.setText("Total Speed: " + SizeFormatter.formatSpeed(totalSpeed));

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
        btn.setFocusPainted(false);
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
                setBackground(row % 2 == 0 ? Color.WHITE : ROW_ALT_BG);
                setForeground(new Color(30, 41, 59));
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
            setBackground(isSelected ? ROW_SEL_BG : (row % 2 == 0 ? Color.WHITE : ROW_ALT_BG));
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

            g2.setColor(selected ? new Color(219, 234, 254) : new Color(226, 232, 240));
            g2.fillRoundRect(padX, padY, w, h, arc, arc);

            int fillW = (int) Math.round((w * Math.max(0.0, Math.min(100.0, percentage))) / 100.0);
            if (fillW > 0) {
                Color fillColor = switch (status) {
                    case COMPLETED -> new Color(22, 163, 74);
                    case PAUSED -> new Color(217, 119, 6);
                    case FAILED, CANCELLED -> new Color(220, 38, 38);
                    case RETRYING -> new Color(234, 88, 12);
                    default -> ACCENT_BLUE;
                };
                g2.setColor(fillColor);
                g2.fillRoundRect(padX, padY, Math.max(fillW, arc / 2), h, arc, arc);
            }

            String label = String.format(Locale.US, "%.1f%%", percentage);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
            var fm = g2.getFontMetrics();
            int textX = padX + (w - fm.stringWidth(label)) / 2;
            int textY = padY + ((h - fm.getHeight()) / 2) + fm.getAscent();
            g2.setColor(fillW > w / 2 ? Color.WHITE : new Color(30, 41, 59));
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
            setBackground(isSelected ? ROW_SEL_BG : (row % 2 == 0 ? Color.WHITE : ROW_ALT_BG));

            switch (status) {
                case DOWNLOADING -> {
                    pillBg = new Color(219, 234, 254);
                    pillFg = new Color(29, 78, 216);
                }
                case CONNECTING, VERIFYING -> {
                    pillBg = new Color(224, 242, 254);
                    pillFg = new Color(3, 105, 161);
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

                g2.setColor(new Color(226, 232, 240));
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
                        default -> ACCENT_BLUE;
                    };
                    g2.setColor(c);
                    g2.fillRoundRect(x, y, Math.max(4, fillW), h, 4, 4);
                }
            }
            g2.dispose();
        }
    }
}
