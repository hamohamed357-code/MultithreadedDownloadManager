package com.downloader.ui;

import com.downloader.manager.DownloadManager;
import com.downloader.organization.CategoryRule;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayList;

/** Rules are evaluated from top to bottom before the built-in file categories. */
final class CategoryRulesDialog extends JDialog {
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Category", "Extensions", "Host suffix", "Destination folder"}, 0);
    private final JTable table = new JTable(model);

    CategoryRulesDialog(Window owner, DownloadManager manager) {
        super(owner, "Category rules", ModalityType.APPLICATION_MODAL);
        for (CategoryRule r : manager.getSettings().getCategoryRules())
            model.addRow(new Object[]{r.category(), r.extensions(), r.hostSuffix(), r.destination()});
        JPanel root = new JPanel(new BorderLayout(8, 10));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        root.add(new JLabel("First matching rule wins. Separate extensions with spaces. Leave unused fields blank."), BorderLayout.NORTH);
        root.add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton add = new JButton("Add rule");
        add.addActionListener(e -> model.addRow(new Object[]{"", "", "", ""}));
        JButton remove = new JButton("Remove");
        remove.addActionListener(e -> { int row = table.getSelectedRow(); if (row >= 0) model.removeRow(row); });
        JButton up = new JButton("Move up");
        up.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row > 0) { model.moveRow(row, row, row - 1); table.setRowSelectionInterval(row - 1, row - 1); }
        });
        JButton save = new JButton("Save");
        save.addActionListener(e -> {
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
            var rules = new ArrayList<CategoryRule>();
            for (int i = 0; i < model.getRowCount(); i++) {
                String category = cell(i, 0), extensions = cell(i, 1), host = cell(i, 2), destination = cell(i, 3);
                if (category.isEmpty() || (extensions.isEmpty() && host.isEmpty())) {
                    WorkspaceConfirmDialog.showMessage(this, "Each rule needs a category and an extension or host.", "Category rule");
                    return;
                }
                rules.add(new CategoryRule(category, extensions, host, destination));
            }
            var settings = manager.getSettings();
            settings.setCategoryRules(rules);
            manager.updateSettings(settings);
            dispose();
        });
        actions.add(add); actions.add(remove); actions.add(up); actions.add(save);
        root.add(actions, BorderLayout.SOUTH);
        setContentPane(root); WorkspaceDialogTheme.apply(this); setSize(760, 340); setLocationRelativeTo(owner);
    }
    private String cell(int row, int column) {
        Object value = model.getValueAt(row, column);
        return value == null ? "" : value.toString().trim();
    }
}
