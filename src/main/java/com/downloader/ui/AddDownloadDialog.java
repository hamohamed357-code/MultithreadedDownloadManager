package com.downloader.ui;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadSettings;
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
    private final JSpinner threadSpinner;
    private final JLabel probeStatusLabel = new JLabel("Paste or enter an HTTP/HTTPS URL and click Check URL or Start Download.");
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
        prefillClipboardUrlIfValid();
        pack();
        setMinimumSize(new Dimension(680, 390));
        setLocationRelativeTo(owner);
    }

    public Download getCreatedDownload() {
        return createdDownload;
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Color.WHITE);
        root.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));

        JLabel title = new JLabel("New Download");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(new Color(15, 23, 42));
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
        form.add(createFieldLabel("Parallel Threads (1-16):"), gbc);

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
        hintLabel.setForeground(new Color(100, 116, 139));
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

        // Probe status banner
        gbc.gridx = 0;
        gbc.gridy = 5;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.insets = new Insets(10, 4, 4, 4);
        probeStatusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        probeStatusLabel.setForeground(new Color(71, 85, 105));
        probeStatusLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(226, 232, 240)),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)
        ));
        probeStatusLabel.setOpaque(true);
        probeStatusLabel.setBackground(new Color(248, 250, 252));
        form.add(probeStatusLabel, gbc);

        root.add(form, BorderLayout.CENTER);

        // Footer buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        styleSecondaryButton(cancelButton);
        startButton.setBackground(ACCENT_BLUE);
        startButton.setForeground(Color.WHITE);
        startButton.setFocusPainted(false);
        startButton.setBorderPainted(false);
        startButton.setOpaque(true);
        startButton.setFont(new Font("Segoe UI", Font.BOLD, 13));
        startButton.setBorder(BorderFactory.createEmptyBorder(8, 18, 8, 18));
        startButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        buttons.add(cancelButton);
        buttons.add(startButton);
        root.add(buttons, BorderLayout.SOUTH);

        setContentPane(root);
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
                if ((trimmed.startsWith("http://") || trimmed.startsWith("https://")) && !trimmed.contains("\n")) {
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
        JFileChooser chooser = new JFileChooser();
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
        try {
            HttpDownloadClient.validateAndParseUrl(url);
        } catch (IllegalArgumentException ex) {
            showProbeError(ex.getMessage());
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid URL", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String dest = destinationField.getText().trim();
        if (dest.isBlank()) {
            JOptionPane.showMessageDialog(this, "Please select a destination folder.",
                    "Missing Destination", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String sha = expectedShaField.getText().trim();
        if (!sha.isEmpty() && !sha.matches("(?i)^[0-9a-f]{64}$")) {
            JOptionPane.showMessageDialog(this, "Expected SHA-256 must be a 64-character hexadecimal string (or left blank).",
                    "Invalid SHA-256", JOptionPane.WARNING_MESSAGE);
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
        try {
            HttpDownloadClient.validateAndParseUrl(url);
        } catch (IllegalArgumentException ex) {
            showProbeError(ex.getMessage());
            return;
        }

        setBusy(true);
        probeStatusLabel.setForeground(new Color(37, 99, 235));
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
                            JOptionPane.showMessageDialog(
                                    AddDownloadDialog.this,
                                    "Could not access URL:\n" + result.getErrorMessage(),
                                    "URL Check Failed",
                                    JOptionPane.ERROR_MESSAGE
                            );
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

                    probeStatusLabel.setForeground(new Color(21, 128, 61));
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
            fileName = probe.getFileName();
        }
        String destDir = destinationField.getText().trim();
        int threads = ((Number) threadSpinner.getValue()).intValue();
        String expectedSha = expectedShaField.getText().trim();

        try {
            createdDownload = downloadManager.addDownload(
                    url, fileName, destDir, threads, probe, expectedSha.isEmpty() ? null : expectedSha);
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Unable to start download: " + ex.getMessage(),
                    "Download Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void showProbeError(String message) {
        probeStatusLabel.setForeground(new Color(185, 28, 28));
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
        label.setForeground(new Color(51, 65, 85));
        return label;
    }

    private static void styleTextField(JTextField field) {
        field.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(203, 213, 225)),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));
    }

    private static void styleSecondaryButton(JButton btn) {
        btn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }
}
