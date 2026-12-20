package com.downloader.ui;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadSettings;
import com.downloader.engine.torrent.TorrentSources;
import com.downloader.engine.ftp.FtpSource;
import com.downloader.util.FileNameUtils;
import com.downloader.util.SizeFormatter;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JTextArea;
import javax.swing.JScrollPane;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Dialog for adding a new download with clipboard URL auto-detection,
 * asynchronous server probing, destination selection, thread configuration,
 * and optional expected SHA-256 verification.
 */
public class AddDownloadDialog extends JDialog {

    private static final Color ACCENT_BLUE = new Color(37, 99, 235);

    private final DownloadManager downloadManager;
    private final JTextField urlField = new JTextField(38);
    private final JTextField fileNameField = new JTextField(28);
    private final JTextField destinationField = new JTextField(28);
    private final JTextField expectedShaField = new JTextField(28);
    private final JTextArea mirrorsField = new JTextArea(2, 28);
    private final javax.swing.JCheckBox parallelMirrors = new javax.swing.JCheckBox("Use compatible mirrors in parallel");
    private final JSpinner threadSpinner;
    private final JLabel probeStatusLabel = new JLabel("Enter an HTTP, HTTPS or anonymous FTP file URL.");
    private final JButton checkUrlButton = new JButton("Check URL");
    private final JButton pasteButton = new JButton("Paste");
    private final JButton browseButton = new JButton("Browse...");
    private final JButton startButton = new JButton("Start Download");
    private final JButton cancelButton = new JButton("Cancel");

    private boolean fileNameEditedManually = false;
    private boolean updatingFileNameProgrammatically = false;
    private HttpDownloadClient.ProbeResult lastProbeResult;
    private String lastProbedUrl;
    private Download createdDownload;

    public AddDownloadDialog(JFrame owner, DownloadManager downloadManager) {
        super(owner, "Add New Download", true);
        this.downloadManager = downloadManager;

        DownloadSettings settings = downloadManager.getSettings();
        this.destinationField.setText(settings.getDefaultDownloadDirectory());
        this.threadSpinner = new JSpinner(new SpinnerNumberModel(
                settings.getDefaultThreadCount(),
                DownloadSettings.MIN_THREADS,
                DownloadSettings.MAX_THREADS,
                1
        ));

        buildUi();
        wireEvents();
        if (settings.isClipboardDetection()) prefillClipboardUrlIfValid();
        pack();
        setMinimumSize(new Dimension(680, 390));
        setLocationRelativeTo(owner);
    }

    public Download getCreatedDownload() {
        return createdDownload;
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(DesktopTheme.colors().surface());
        root.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));

        JLabel title = new JLabel("New Download");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(DesktopTheme.colors().text());
        root.add(title, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // URL row
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        form.add(createFieldLabel("Download URL:"), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        styleTextField(urlField);
        form.add(urlField, gbc);

        JPanel urlActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        urlActions.setOpaque(false);
        styleSecondaryButton(pasteButton);
        styleSecondaryButton(checkUrlButton);
        urlActions.add(pasteButton);
        urlActions.add(checkUrlButton);
        JButton torrentFile = new JButton("Torrent file...");
        styleSecondaryButton(torrentFile);
        torrentFile.addActionListener(e -> {
            new AddTorrentDialog((JFrame) getOwner(), downloadManager).setVisible(true);
            dispose();
        });
        urlActions.add(torrentFile);
        gbc.gridx = 2;
        gbc.weightx = 0.0;
        form.add(urlActions, gbc);

        // File Name row
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        form.add(createFieldLabel("File Name:"), gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        styleTextField(fileNameField);
        form.add(fileNameField, gbc);
        gbc.gridwidth = 1;

        // Destination Folder row
        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.weightx = 0.0;
        form.add(createFieldLabel("Save To Folder:"), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        styleTextField(destinationField);
        form.add(destinationField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.0;
        styleSecondaryButton(browseButton);
        form.add(browseButton, gbc);

        // Threads row
        gbc.gridx = 0;
        gbc.gridy = 3;
        gbc.weightx = 0.0;
        form.add(createFieldLabel("Parallel Connections (1-32):"), gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.NONE;
        JPanel threadPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        threadPanel.setOpaque(false);
        ((JSpinner.DefaultEditor) threadSpinner.getEditor()).getTextField().setColumns(4);
        threadPanel.add(threadSpinner);
        JLabel hintLabel = new JLabel("  (Default: 4; auto-switches to 1 if server lacks byte-range support)");
        hintLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        hintLabel.setForeground(DesktopTheme.colors().muted());
        threadPanel.add(hintLabel);
        form.add(threadPanel, gbc);
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Expected SHA-256 row (optional)
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.weightx = 0.0;
        form.add(createFieldLabel("Expected SHA-256 (optional):"), gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        styleTextField(expectedShaField);
        expectedShaField.setToolTipText("Optional 64-character hex SHA-256 digest to verify after download completes");
        form.add(expectedShaField, gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 1; gbc.weightx = 0;
        form.add(createFieldLabel("Mirror URLs (optional):"), gbc);
        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1;
        mirrorsField.setToolTipText("Separate equivalent URLs with spaces. A trusted SHA-256 is required.");
        JPanel mirrorOptions = new JPanel(new BorderLayout(0, 4));
        mirrorOptions.setOpaque(false);
        mirrorOptions.add(new JScrollPane(mirrorsField), BorderLayout.CENTER);
        parallelMirrors.setOpaque(false);
        mirrorOptions.add(parallelMirrors, BorderLayout.SOUTH);
        form.add(mirrorOptions, gbc);
        gbc.gridwidth = 1;

        // Probe status banner
        gbc.gridx = 0;
        gbc.gridy = 6;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.insets = new Insets(10, 4, 4, 4);
        probeStatusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        probeStatusLabel.setForeground(DesktopTheme.colors().muted());
        probeStatusLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(DesktopTheme.colors().border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)
        ));
        probeStatusLabel.setOpaque(true);
        probeStatusLabel.setBackground(DesktopTheme.colors().sidebar());
        form.add(probeStatusLabel, gbc);

        root.add(form, BorderLayout.CENTER);

        // Footer buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        styleSecondaryButton(cancelButton);
        WorkspaceControls.install(startButton);
        startButton.setBackground(new Color(64, 95, 209));
        startButton.setForeground(Color.WHITE);
        startButton.setFocusPainted(false);
        startButton.setBorderPainted(false);
        startButton.setOpaque(false);
        startButton.setFont(new Font("Segoe UI", Font.BOLD, 13));
        startButton.setBorder(BorderFactory.createEmptyBorder(8, 18, 8, 18));
        startButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        buttons.add(cancelButton);
        buttons.add(startButton);
        root.add(buttons, BorderLayout.SOUTH);

        setContentPane(root);
        WorkspaceDialogTheme.apply(this);
        getRootPane().setDefaultButton(startButton);
    }

    private void wireEvents() {
        fileNameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                if (!updatingFileNameProgrammatically) {
                    fileNameEditedManually = !fileNameField.getText().isBlank();
                }
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                if (!updatingFileNameProgrammatically) {
                    fileNameEditedManually = !fileNameField.getText().isBlank();
                }
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        urlField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onUrlChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onUrlChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        pasteButton.addActionListener(e -> pasteFromClipboard());
        checkUrlButton.addActionListener(e -> runProbeAsync(false));
        browseButton.addActionListener(e -> chooseDestinationFolder());
        startButton.addActionListener(e -> onStartClicked());
        cancelButton.addActionListener(e -> dispose());
    }

    private void prefillClipboardUrlIfValid() {
        try {
            String clip = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (clip != null) {
                String trimmed = clip.trim();
                if (isFtp(trimmed)) { FtpSource.parse(trimmed); urlField.setText(trimmed); runProbeAsync(false); return; }
                if ((trimmed.startsWith("http://") || trimmed.startsWith("https://") || TorrentSources.isMagnet(trimmed)) && !trimmed.contains("\n")) {
                    if (TorrentSources.isMagnet(trimmed)) { urlField.setText(trimmed); runProbeAsync(false); return; }
                    HttpDownloadClient.validateAndParseUrl(trimmed);
                    urlField.setText(trimmed);
                    runProbeAsync(false);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void pasteFromClipboard() {
        try {
            String clip = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (clip != null && !clip.isBlank()) {
                urlField.setText(clip.trim());
                runProbeAsync(false);
            }
        } catch (Exception ex) {
            showProbeError("Could not read text from clipboard.");
        }
    }

    private void onUrlChanged() {
        lastProbeResult = null;
        lastProbedUrl = null;
        boolean ftp = isFtp(urlField.getText().trim());
        threadSpinner.setEnabled(!ftp);
        mirrorsField.setEnabled(!ftp);
        parallelMirrors.setEnabled(!ftp);
        if (!fileNameEditedManually) {
            String urlText = urlField.getText().trim();
            String guessed = FileNameUtils.extractFromUrl(urlText);
            if (guessed != null) {
                setFileNameProgrammatically(FileNameUtils.sanitizeFileName(guessed));
            }
        }
    }

    private void setFileNameProgrammatically(String name) {
        updatingFileNameProgrammatically = true;
        try {
            fileNameField.setText(name != null ? name : "");
        } finally {
            updatingFileNameProgrammatically = false;
        }
    }

    private void chooseDestinationFolder() {
        JFileChooser chooser = new WorkspaceFileChooser();
        chooser.setDialogTitle("Select Destination Folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        Path current = Paths.get(destinationField.getText().trim());
        if (Files.exists(current) && Files.isDirectory(current)) {
            chooser.setCurrentDirectory(current.toFile());
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            if (selected != null) {
                destinationField.setText(selected.getAbsolutePath());
            }
        }
    }

    private void onStartClicked() {
        String url = urlField.getText().trim();
        if (TorrentSources.isMagnet(url)) {
            if (destinationField.getText().isBlank()) { showProbeError("Choose a destination folder."); return; }
            try {
                String magnetName = TorrentSources.displayName(url);
                createdDownload = downloadManager.addTorrent(url, null,
                        magnetName != null ? magnetName : "Magnet",
                        destinationField.getText().trim(), java.util.List.of());
                dispose();
            } catch (RuntimeException ex) { showProbeError(ex.getMessage()); }
            return;
        }
        try {
            if (isFtp(url)) FtpSource.parse(url); else HttpDownloadClient.validateAndParseUrl(url);
        } catch (IllegalArgumentException ex) {
            showProbeError(ex.getMessage());
            WorkspaceConfirmDialog.showMessage(this, ex.getMessage(), "Invalid URL");
            return;
        }

        String dest = destinationField.getText().trim();
        if (dest.isBlank()) {
            WorkspaceConfirmDialog.showMessage(this, "Please select a destination folder.", "Missing Destination");
            return;
        }

        String sha = expectedShaField.getText().trim();
        if (!sha.isEmpty() && !sha.matches("(?i)^[0-9a-f]{64}$")) {
            WorkspaceConfirmDialog.showMessage(this, "Expected SHA-256 must be a 64-character hexadecimal string (or left blank).", "Invalid SHA-256");
            return;
        }
        if (isFtp(url)) {
            createAndClose(url, null);
            return;
        }
        if (!mirrorsField.getText().isBlank()) {
            if (sha.isEmpty()) {
                WorkspaceConfirmDialog.showMessage(this, "Enter a trusted SHA-256 for mirror downloads.", "Mirror downloads"); return;
            }
            createAndClose(url, url.equals(lastProbedUrl) ? lastProbeResult : null);
            return;
        }

        if (lastProbeResult != null && url.equals(lastProbedUrl) && lastProbeResult.isAccessible()) {
            createAndClose(url, lastProbeResult);
        } else {
            runProbeAsync(true);
        }
    }

    private void runProbeAsync(boolean startAfterProbe) {
        String url = urlField.getText().trim();
        if (TorrentSources.isMagnet(url)) {
            probeStatusLabel.setText("Magnet link ready. Metadata will be fetched after starting."); return;
        }
        if (isFtp(url)) {
            try {
                FtpSource.parse(url);
                probeStatusLabel.setText("Anonymous FTP URL ready. Connection starts with the download.");
            } catch (IllegalArgumentException ex) { showProbeError(ex.getMessage()); }
            return;
        }
        try {
            HttpDownloadClient.validateAndParseUrl(url);
        } catch (IllegalArgumentException ex) {
            showProbeError(ex.getMessage());
            return;
        }

        setBusy(true);
        probeStatusLabel.setForeground(DesktopTheme.colors().accent());
        probeStatusLabel.setText("Connecting to server and verifying HTTP byte-range support...");

        SwingWorker<HttpDownloadClient.ProbeResult, Void> worker = new SwingWorker<>() {
            @Override
            protected HttpDownloadClient.ProbeResult doInBackground() {
                return downloadManager.probeUrl(url);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    HttpDownloadClient.ProbeResult result = get();
                    if (!result.isAccessible()) {
                        lastProbeResult = null;
                        lastProbedUrl = null;
                        showProbeError(result.getErrorMessage());
                        if (startAfterProbe) {
                            WorkspaceConfirmDialog.showMessage(AddDownloadDialog.this,
                                    "Could not access URL:\n" + result.getErrorMessage(), "URL Check Failed");
                        }
                        return;
                    }

                    lastProbeResult = result;
                    lastProbedUrl = url;

                    if (!fileNameEditedManually && result.getFileName() != null) {
                        setFileNameProgrammatically(result.getFileName());
                    }

                    String sizeText = result.getContentLength() >= 0
                            ? SizeFormatter.formatBytes(result.getContentLength())
                            : "Unknown size";
                    String rangeText = result.isRangeSupported()
                            ? "Parallel byte-range supported"
                            : "Single-stream fallback (ranges unsupported)";

                    probeStatusLabel.setForeground(DesktopTheme.isDark() ? new Color(110, 220, 160) : new Color(21, 128, 61));
                    probeStatusLabel.setText("Ready: " + sizeText + "  •  " + rangeText);

                    if (startAfterProbe) {
                        createAndClose(url, result);
                    }
                } catch (Exception ex) {
                    showProbeError("Failed to inspect URL: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void createAndClose(String url, HttpDownloadClient.ProbeResult probe) {
        String fileName = fileNameField.getText().trim();
        if (fileName.isBlank()) {
            fileName = probe != null ? probe.getFileName() : FileNameUtils.resolveFileName(url, null);
        }
        String destDir = destinationField.getText().trim();
        int threads = ((Number) threadSpinner.getValue()).intValue();
        String expectedSha = expectedShaField.getText().trim();

        try {
            if (isFtp(url)) {
                createdDownload = downloadManager.addFtpDownload(url, fileName, destDir, expectedSha.isEmpty() ? null : expectedSha);
            } else createdDownload = downloadManager.addDownload(
                    url, fileName, destDir, threads, probe, expectedSha.isEmpty() ? null : expectedSha,
                    mirrorsField.getText().isBlank() ? java.util.List.of() : java.util.List.of(mirrorsField.getText().trim().split("\\s+")),
                    parallelMirrors.isSelected());
            dispose();
        } catch (Exception ex) {
            WorkspaceConfirmDialog.showMessage(this, "Unable to start download: " + ex.getMessage(), "Download Error");
        }
    }

    private static boolean isFtp(String url) {
        return url != null && url.regionMatches(true, 0, "ftp://", 0, 6);
    }

    private void showProbeError(String message) {
        probeStatusLabel.setForeground(DesktopTheme.isDark() ? new Color(255, 150, 150) : new Color(185, 28, 28));
        probeStatusLabel.setText(message != null ? message : "Unable to validate URL.");
    }

    private void setBusy(boolean busy) {
        checkUrlButton.setEnabled(!busy);
        startButton.setEnabled(!busy);
        urlField.setEnabled(!busy);
    }

    private static JLabel createFieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Segoe UI", Font.BOLD, 12));
        label.setForeground(DesktopTheme.colors().text());
        return label;
    }

    private static void styleTextField(JTextField field) {
        field.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(DesktopTheme.colors().border()),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));
    }

    private static void styleSecondaryButton(JButton btn) {
        WorkspaceControls.install(btn);
        btn.setBackground(DesktopTheme.colors().surface());
        btn.setForeground(DesktopTheme.colors().text());
        btn.putClientProperty("workspace.outline", Boolean.TRUE);
        btn.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        btn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }
}
