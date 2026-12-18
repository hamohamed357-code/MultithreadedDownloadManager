package com.downloader.ui;

import com.downloader.manager.DownloadManager;
import com.downloader.model.DownloadSettings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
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
    private final JCheckBox keepCompletedCheckBox = new JCheckBox("Keep completed downloads in list");
    private final JCheckBox autoResumeCheckBox = new JCheckBox("Automatically resume interrupted downloads on startup");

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
        keepCompletedCheckBox.setSelected(current.isKeepCompletedDownloadsInList());
        autoResumeCheckBox.setSelected(current.isAutoResumeOnStartup());

        buildUi();
        wireEvents();
        pack();
        setMinimumSize(new Dimension(540, 320));
        setLocationRelativeTo(owner);
    }

    private void buildUi() {
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBackground(Color.WHITE);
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
        form.add(new JLabel("Default Threads per Download (1-16):"), gbc);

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

        // Checkboxes
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        keepCompletedCheckBox.setOpaque(false);
        autoResumeCheckBox.setOpaque(false);
        form.add(keepCompletedCheckBox, gbc);

        gbc.gridy = 5;
        form.add(autoResumeCheckBox, gbc);

        content.add(form, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        saveButton.setBackground(new Color(37, 99, 235));
        saveButton.setForeground(Color.WHITE);
        saveButton.setFocusPainted(false);
        saveButton.setBorderPainted(false);
        saveButton.setOpaque(true);
        saveButton.setFont(saveButton.getFont().deriveFont(Font.BOLD));
        saveButton.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        footer.add(cancelButton);
        footer.add(saveButton);
        content.add(footer, BorderLayout.SOUTH);

        setContentPane(content);
        getRootPane().setDefaultButton(saveButton);
    }

    private void wireEvents() {
        browseButton.addActionListener(e -> chooseDirectory());
        saveButton.addActionListener(e -> onSave());
        cancelButton.addActionListener(e -> dispose());
    }

    private void chooseDirectory() {
        JFileChooser chooser = new JFileChooser();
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
            JOptionPane.showMessageDialog(this, "Default download directory cannot be empty.",
                    "Validation Error", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            Files.createDirectories(Paths.get(dir));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Invalid download directory: " + ex.getMessage(),
                    "Directory Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        DownloadSettings updated = new DownloadSettings();
        updated.setDefaultDownloadDirectory(dir);
        updated.setDefaultThreadCount(((Number) defaultThreadsSpinner.getValue()).intValue());
        updated.setMaxSimultaneousDownloads(((Number) maxSimultaneousSpinner.getValue()).intValue());
        updated.setMaxRetries(((Number) maxRetriesSpinner.getValue()).intValue());
        updated.setKeepCompletedDownloadsInList(keepCompletedCheckBox.isSelected());
        updated.setAutoResumeOnStartup(autoResumeCheckBox.isSelected());

        downloadManager.updateSettings(updated);
        dispose();
    }
}
