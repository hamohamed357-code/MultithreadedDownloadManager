package com.downloader.ui;

import com.downloader.manager.DownloadManager;
import com.downloader.model.DownloadSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JScrollPane;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Dialog allowing users to configure and persist application settings.
 */
public class SettingsDialog extends JDialog {

    private final DownloadManager downloadManager;
    private final JTextField defaultDirField = new JTextField(26);
    private final JSpinner defaultThreadsSpinner;
    private final JSpinner maxSimultaneousSpinner;
    private final JSpinner maxRetriesSpinner;
    private final JSpinner seedMinutesSpinner;
    private final JSpinner uploadLimitSpinner;
    private final JSpinner httpLimitSpinner;
    private final JSpinner globalConnectionsSpinner;
    private final JSpinner hostConnectionsSpinner;
    private final JSpinner minimumFreeSpinner;
    private final JSpinner torrentGlobalUploadSpinner;
    private final JSpinner torrentCountSpinner;
    private final JSpinner seedRatioSpinner;
    private final JComboBox<String> profile = new JComboBox<>(new String[]{
            "Custom", "Balanced", "Maximum throughput", "Gaming", "Quiet", "Low bandwidth"});
    private final JCheckBox keepCompletedCheckBox = new JCheckBox("Keep completed downloads in list");
    private final JCheckBox autoResumeCheckBox = new JCheckBox("Automatically resume interrupted downloads on startup");
    private final JCheckBox clipboardCheckBox = new JCheckBox("Detect clipboard links when opening Add Download");

    private final JButton browseButton = new JButton("Browse...");
    private final JButton saveButton = new JButton("Save Settings");
    private final JButton cancelButton = new JButton("Cancel");

    public SettingsDialog(JFrame owner, DownloadManager downloadManager) {
        super(owner, "Application Settings", true);
        this.downloadManager = downloadManager;

        DownloadSettings current = downloadManager.getSettings();
        defaultDirField.setText(current.getDefaultDownloadDirectory());
        defaultThreadsSpinner = new JSpinner(new SpinnerNumberModel(
                current.getDefaultThreadCount(),
                DownloadSettings.MIN_THREADS,
                DownloadSettings.MAX_THREADS,
                1
        ));
        maxSimultaneousSpinner = new JSpinner(new SpinnerNumberModel(
                current.getMaxSimultaneousDownloads(),
                1,
                20,
                1
        ));
        maxRetriesSpinner = new JSpinner(new SpinnerNumberModel(
                current.getMaxRetries(),
                0,
                10,
                1
        ));
        seedMinutesSpinner = new JSpinner(new SpinnerNumberModel(current.getTorrentSeedMinutes(), 0, 1440, 1));
        uploadLimitSpinner = new JSpinner(new SpinnerNumberModel(current.getTorrentUploadKiBps(), 0, 1048576, 1));
        httpLimitSpinner = new JSpinner(new SpinnerNumberModel(current.getHttpDownloadKiBps(), 0, 1048576, 1));
        globalConnectionsSpinner = new JSpinner(new SpinnerNumberModel(current.getMaxHttpConnections(), 1, 256, 1));
        hostConnectionsSpinner = new JSpinner(new SpinnerNumberModel(current.getMaxConnectionsPerHost(), 1, 32, 1));
        minimumFreeSpinner = new JSpinner(new SpinnerNumberModel(current.getMinimumFreeDiskMiB(), 0, 1048576, 1));
        torrentGlobalUploadSpinner = new JSpinner(new SpinnerNumberModel(current.getTorrentGlobalUploadKiBps(), 0, 1048576, 1));
        torrentCountSpinner = new JSpinner(new SpinnerNumberModel(current.getMaxActiveTorrents(), 1, 20, 1));
        seedRatioSpinner = new JSpinner(new SpinnerNumberModel(current.getTorrentSeedRatio(), 0.0, 100.0, 0.1));
        keepCompletedCheckBox.setSelected(current.isKeepCompletedDownloadsInList());
        autoResumeCheckBox.setSelected(current.isAutoResumeOnStartup());
        clipboardCheckBox.setSelected(current.isClipboardDetection());
        profile.setSelectedItem(detectProfile(current));

        buildUi();
        wireEvents();
        pack();
        setMinimumSize(new Dimension(540, 320));
        setLocationRelativeTo(owner);
    }

    private void buildUi() {
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBackground(DesktopTheme.colors().surface());
        content.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Default directory
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        form.add(new JLabel("Default Download Folder:"), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(defaultDirField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.0;
        form.add(browseButton, gbc);

        // Default threads
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        form.add(new JLabel("Default Connections per Download (1-32):"), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(defaultThreadsSpinner, gbc);

        // Max simultaneous
        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Max Simultaneous Downloads:"), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(maxSimultaneousSpinner, gbc);

        // Max retries
        gbc.gridx = 0;
        gbc.gridy = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Max Automatic Retries per Segment:"), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(maxRetriesSpinner, gbc);

        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Seed time (minutes, 0 = no time limit):"), gbc);
        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(seedMinutesSpinner, gbc);
        gbc.gridx = 0;
        gbc.gridy = 5;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Upload limit per torrent (KiB/s, 0 = unlimited):"), gbc);
        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(uploadLimitSpinner, gbc);

        gbc.gridx = 0;
        gbc.gridy = 6;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Total HTTP / FTP limit (KiB/s, 0 = unlimited):"), gbc);
        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.NONE;
        form.add(httpLimitSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 7; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Total HTTP connections:"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(globalConnectionsSpinner, gbc);
        gbc.gridx = 0; gbc.gridy = 8; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Connections per host:"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(hostConnectionsSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 9; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Resource profile:"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(profile, gbc);
        JButton categoryRulesButton = new JButton("Manage category rules...");
        categoryRulesButton.addActionListener(e -> new CategoryRulesDialog(this, downloadManager).setVisible(true));
        gbc.gridx = 2; gbc.fill = GridBagConstraints.NONE; form.add(categoryRulesButton, gbc);
        gbc.gridx = 0; gbc.gridy = 10; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Keep free on disk (MiB):"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(minimumFreeSpinner, gbc);
        gbc.gridx = 0; gbc.gridy = 11; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Active torrent downloads:"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(torrentCountSpinner, gbc);
        gbc.gridx = 0; gbc.gridy = 12; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Total torrent upload (KiB/s, 0 = unlimited):"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(torrentGlobalUploadSpinner, gbc);
        gbc.gridx = 0; gbc.gridy = 13; gbc.fill = GridBagConstraints.HORIZONTAL;
        form.add(new JLabel("Stop seeding at ratio (0 = no ratio limit):"), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE; form.add(seedRatioSpinner, gbc);

        // Checkboxes
        gbc.gridx = 0;
        gbc.gridy = 14;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        keepCompletedCheckBox.setOpaque(false);
        autoResumeCheckBox.setOpaque(false);
        form.add(keepCompletedCheckBox, gbc);

        gbc.gridy = 15;
        form.add(autoResumeCheckBox, gbc);
        gbc.gridy = 16;
        form.add(clipboardCheckBox, gbc);

        JScrollPane scroll = new JScrollPane(form);
        scroll.getVerticalScrollBar().setUnitIncrement(32);
        scroll.getVerticalScrollBar().setBlockIncrement(240);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setPreferredSize(new Dimension(650, 460));
        content.add(scroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        WorkspaceControls.install(saveButton);
        saveButton.setBackground(new Color(64, 95, 209));
        saveButton.setForeground(Color.WHITE);
        saveButton.setFocusPainted(false);
        saveButton.setBorderPainted(false);
        saveButton.setOpaque(false);
        saveButton.setFont(saveButton.getFont().deriveFont(Font.BOLD));
        saveButton.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        footer.add(cancelButton);
        footer.add(saveButton);
        content.add(footer, BorderLayout.SOUTH);

        setContentPane(content);
        WorkspaceDialogTheme.apply(this);
        getRootPane().setDefaultButton(saveButton);
    }

    private void wireEvents() {
        profile.addActionListener(e -> {
            int index = profile.getSelectedIndex();
            if (index == 0) return;
            int[][] values = {{}, {24, 8, 4, 4, 0}, {64, 16, 16, 16, 0},
                    {8, 2, 2, 2, 2048}, {4, 2, 2, 2, 1024}, {4, 2, 2, 2, 512}};
            int[] v = values[index];
            globalConnectionsSpinner.setValue(v[0]);
            hostConnectionsSpinner.setValue(v[1]);
            defaultThreadsSpinner.setValue(v[2]);
            maxSimultaneousSpinner.setValue(v[3]);
            httpLimitSpinner.setValue(v[4]);
        });
        browseButton.addActionListener(e -> chooseDirectory());
        saveButton.addActionListener(e -> onSave());
        cancelButton.addActionListener(e -> dispose());
    }

    private static String detectProfile(DownloadSettings settings) {
        int[][] values = {{}, {24, 8, 4, 4, 0}, {64, 16, 16, 16, 0},
                {8, 2, 2, 2, 2048}, {4, 2, 2, 2, 1024}, {4, 2, 2, 2, 512}};
        int[] current = {settings.getMaxHttpConnections(), settings.getMaxConnectionsPerHost(),
                settings.getDefaultThreadCount(), settings.getMaxSimultaneousDownloads(), settings.getHttpDownloadKiBps()};
        for (int i = 1; i < values.length; i++) if (java.util.Arrays.equals(values[i], current))
            return new String[]{"Custom", "Balanced", "Maximum throughput", "Gaming", "Quiet", "Low bandwidth"}[i];
        return "Custom";
    }

    private void chooseDirectory() {
        JFileChooser chooser = new WorkspaceFileChooser();
        chooser.setDialogTitle("Select Default Download Directory");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        Path current = Paths.get(defaultDirField.getText().trim());
        if (Files.exists(current) && Files.isDirectory(current)) {
            chooser.setCurrentDirectory(current.toFile());
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            if (selected != null) {
                defaultDirField.setText(selected.getAbsolutePath());
            }
        }
    }

    private void onSave() {
        String dir = defaultDirField.getText().trim();
        if (dir.isBlank()) {
            WorkspaceConfirmDialog.showMessage(this, "Default download directory cannot be empty.", "Validation Error");
            return;
        }
        try {
            Files.createDirectories(Paths.get(dir));
        } catch (Exception ex) {
            WorkspaceConfirmDialog.showMessage(this, "Invalid download directory: " + ex.getMessage(), "Directory Error");
            return;
        }

        DownloadSettings updated = downloadManager.getSettings();
        updated.setDefaultDownloadDirectory(dir);
        updated.setDefaultThreadCount(((Number) defaultThreadsSpinner.getValue()).intValue());
        updated.setMaxSimultaneousDownloads(((Number) maxSimultaneousSpinner.getValue()).intValue());
        updated.setMaxRetries(((Number) maxRetriesSpinner.getValue()).intValue());
        updated.setKeepCompletedDownloadsInList(keepCompletedCheckBox.isSelected());
        updated.setAutoResumeOnStartup(autoResumeCheckBox.isSelected());
        updated.setClipboardDetection(clipboardCheckBox.isSelected());
        updated.setTorrentSeedMinutes(((Number) seedMinutesSpinner.getValue()).intValue());
        updated.setTorrentUploadKiBps(((Number) uploadLimitSpinner.getValue()).intValue());
        updated.setHttpDownloadKiBps(((Number) httpLimitSpinner.getValue()).intValue());
        updated.setMaxHttpConnections(((Number) globalConnectionsSpinner.getValue()).intValue());
        updated.setMaxConnectionsPerHost(((Number) hostConnectionsSpinner.getValue()).intValue());
        updated.setMinimumFreeDiskMiB(((Number) minimumFreeSpinner.getValue()).intValue());
        updated.setTorrentGlobalUploadKiBps(((Number) torrentGlobalUploadSpinner.getValue()).intValue());
        updated.setMaxActiveTorrents(((Number) torrentCountSpinner.getValue()).intValue());
        updated.setTorrentSeedRatio(((Number) seedRatioSpinner.getValue()).doubleValue());

        downloadManager.updateSettings(updated);
        dispose();
    }
}
