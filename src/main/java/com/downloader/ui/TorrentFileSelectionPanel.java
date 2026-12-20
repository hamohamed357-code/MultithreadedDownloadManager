package com.downloader.ui;

import com.downloader.util.SizeFormatter;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

/** Checkbox list for choosing individual files from a multi-file torrent, with live selected size summary. */
final class TorrentFileSelectionPanel extends JPanel {
    record Option(int index, String path, long size) { }

    private final JCheckBox selectAll = new JCheckBox("Select all files");
    private final JLabel summaryLabel = new JLabel("No files loaded yet.");
    private final JLabel emptyLabel = new JLabel("No files are available yet.");
    private final JPanel rows = new JPanel();
    private final List<JCheckBox> fileChecks = new ArrayList<>();
    private final List<Option> fileOptions = new ArrayList<>();
    private Runnable selectionListener;
    private boolean adjusting;

    TorrentFileSelectionPanel() {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(DesktopTheme.colors().surface());
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        selectAll.setSelected(true);
        selectAll.setOpaque(false);
        selectAll.addActionListener(e -> {
            if (adjusting) return;
            boolean selected = selectAll.isSelected();
            adjusting = true;
            for (JCheckBox check : fileChecks) check.setSelected(selected);
            adjusting = false;
            selectAll.setSelected(selected);
            updateSummary();
        });
        summaryLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        summaryLabel.setForeground(DesktopTheme.colors().text());
        header.add(selectAll, BorderLayout.WEST);
        header.add(summaryLabel, BorderLayout.EAST);
        add(header);
        add(Box.createVerticalStrut(3));
        JSeparator separator = new JSeparator();
        separator.setAlignmentX(Component.LEFT_ALIGNMENT);
        add(separator);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setBackground(DesktopTheme.colors().surface());
        rows.setAlignmentX(Component.LEFT_ALIGNMENT);
        rows.add(emptyLabel);
        selectAll.setEnabled(false);
        add(rows);
    }

    void setSelectionListener(Runnable listener) {
        this.selectionListener = listener;
    }

    void setEmptyMessage(String message) {
        emptyLabel.setText(message == null || message.isBlank() ? "No files are available yet." : message);
        if (fileOptions.isEmpty()) {
            summaryLabel.setText("No files loaded yet.");
            revalidate();
            repaint();
        }
    }

    void setFiles(List<Option> options, boolean selectByDefault) {
        rows.removeAll();
        fileChecks.clear();
        fileOptions.clear();
        for (Option option : options) {
            JCheckBox check = new JCheckBox(option.path() + "  (" + SizeFormatter.formatBytes(option.size()) + ")");
            check.setToolTipText(option.path());
            check.setSelected(selectByDefault);
            check.setAlignmentX(Component.LEFT_ALIGNMENT);
            check.addItemListener(e -> updateSelectAll());
            WorkspaceDialogTheme.style(check);
            fileChecks.add(check);
            fileOptions.add(option);
            rows.add(check);
        }
        if (options.isEmpty()) {
            rows.add(emptyLabel);
            selectAll.setEnabled(false);
            selectAll.setSelected(false);
        } else {
            selectAll.setEnabled(true);
            selectAll.setSelected(selectByDefault);
        }
        updateSummary();
        revalidate();
        repaint();
    }

    List<Integer> selectedIndices() {
        List<Integer> selected = new ArrayList<>();
        for (int i = 0; i < fileChecks.size(); i++)
            if (fileChecks.get(i).isSelected()) selected.add(fileOptions.get(i).index());
        return selected;
    }

    int selectedCount() {
        int count = 0;
        for (JCheckBox check : fileChecks) {
            if (check.isSelected()) count++;
        }
        return count;
    }

    int totalCount() {
        return fileOptions.size();
    }

    long selectedSizeBytes() {
        long sum = 0L;
        for (int i = 0; i < fileChecks.size(); i++) {
            if (fileChecks.get(i).isSelected()) {
                sum += Math.max(0L, fileOptions.get(i).size());
            }
        }
        return sum;
    }

    long totalSizeBytes() {
        long sum = 0L;
        for (Option option : fileOptions) {
            sum += Math.max(0L, option.size());
        }
        return sum;
    }

    String getSummaryText() {
        return summaryLabel.getText();
    }

    private void updateSelectAll() {
        if (adjusting) return;
        adjusting = true;
        selectAll.setSelected(!fileChecks.isEmpty() && fileChecks.stream().allMatch(JCheckBox::isSelected));
        adjusting = false;
        updateSummary();
    }

    private void updateSummary() {
        if (fileOptions.isEmpty()) {
            summaryLabel.setText("No files loaded yet.");
        } else {
            summaryLabel.setText("Selected: " + selectedCount() + " of " + totalCount()
                    + "  •  " + SizeFormatter.formatBytes(selectedSizeBytes())
                    + " of " + SizeFormatter.formatBytes(totalSizeBytes()));
        }
        if (selectionListener != null) selectionListener.run();
    }
}
