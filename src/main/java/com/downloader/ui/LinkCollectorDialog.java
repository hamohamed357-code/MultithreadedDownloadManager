package com.downloader.ui;

import com.downloader.manager.DownloadManager;
import com.downloader.organization.*;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/** Review links and their destinations before adding a batch to the queue. */
public final class LinkCollectorDialog extends JDialog {
    private final DownloadManager manager;
    private final JTextArea input = new JTextArea(5, 70);
    private final JTextField destination = new JTextField(24);
    private final JTextField packageName = new JTextField(13);
    private final JTextField naming = new JTextField("{original}", 16);
    private final JComboBox<String> category = new JComboBox<>();
    private final JSpinner threads = new JSpinner(new SpinnerNumberModel(4, 1, 32, 1));
    private final JComboBox<String> priority = new JComboBox<>(new String[]{"Low", "Normal", "High"});
    private final JTextField startAfter = new JTextField(20);
    private final JCheckBox duplicates = new JCheckBox("Allow duplicate links");
    private final JComboBox<DownloadPreset> presets = new JComboBox<>();
    private final JLabel summary = new JLabel("Paste links or import a TXT or CSV file.");
    private final Rows model = new Rows();
    private final JTable table = new JTable(model);
    private final JButton queue = new JButton("Queue selected");
    private String csvText;
    private long revision;

    public LinkCollectorDialog(JFrame owner, DownloadManager manager, String initialText) {
        super(owner, "Collect links", true);
        this.manager = manager;
        destination.setText(manager.getSettings().getDefaultDownloadDirectory());
        naming.setToolTipText("Tokens: {original}, {name}, {ext}, {host}, {index}. Include .{ext} to retain the extension.");
        threads.setValue(manager.getSettings().getDefaultThreadCount());
        priority.setSelectedIndex(1);
        startAfter.setToolTipText("Local date and time, such as 2027-01-01T14:30. Leave blank to start immediately.");
        refreshCategories();
        refreshPresets();
        input.setText(initialText == null ? "" : initialText);
        input.setLineWrap(true); input.setWrapStyleWord(true);
        input.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                        || support.isDataFlavorSupported(DataFlavor.stringFlavor);
            }
            @Override public boolean importData(TransferSupport support) {
                try {
                    var data = support.getTransferable();
                    if (data.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        @SuppressWarnings("unchecked") List<java.io.File> files =
                                (List<java.io.File>) data.getTransferData(DataFlavor.javaFileListFlavor);
                        if (files.size() != 1) throw new IOException("Drop one TXT or CSV file at a time.");
                        readFile(files.get(0).toPath());
                    } else {
                        csvText = null;
                        input.replaceSelection((String) data.getTransferData(DataFlavor.stringFlavor));
                    }
                    return true;
                } catch (Exception ex) { error(ex.getMessage()); return false; }
            }
        });
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { invalidatePreview(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { invalidatePreview(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        var optionsChanged = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { invalidatePreview(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { invalidatePreview(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        };
        destination.getDocument().addDocumentListener(optionsChanged);
        packageName.getDocument().addDocumentListener(optionsChanged);
        naming.getDocument().addDocumentListener(optionsChanged);
        category.addActionListener(e -> invalidatePreview());
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        root.setBackground(DesktopTheme.colors().surface());
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS)); top.setOpaque(false);
        JLabel title = new JLabel("Collect links");
        title.setFont(new Font("Segoe UI", Font.BOLD, 24));
        title.setForeground(DesktopTheme.colors().text());
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(title);
        JLabel subtitle = new JLabel("Review names, categories and destinations before starting.");
        subtitle.setForeground(DesktopTheme.colors().muted());
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(subtitle);
        top.add(Box.createVerticalStrut(8));
        JScrollPane inputScroll = new JScrollPane(input);
        inputScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(inputScroll);
        JPanel inputActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4)); inputActions.setOpaque(false);
        JButton paste = new JButton("Paste");
        paste.addActionListener(e -> paste());
        JButton importFile = new JButton("Import TXT / CSV");
        importFile.addActionListener(e -> chooseFile());
        JButton sequence = new JButton("Numbered sequence");
        sequence.addActionListener(e -> sequence());
        JButton analyze = new JButton("Review links");
        analyze.addActionListener(e -> analyze());
        inputActions.add(paste); inputActions.add(importFile); inputActions.add(sequence); inputActions.add(analyze);
        top.add(inputActions);
        JPanel options = new JPanel(new GridBagLayout()); options.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 8); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        addOption(options, c, 0, 0, "Destination", destination);
        JButton browse = new JButton("Browse");
        browse.addActionListener(e -> {
            JFileChooser chooser = new WorkspaceFileChooser(destination.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                destination.setText(chooser.getSelectedFile().getAbsolutePath());
        });
        c.gridx = 2; c.gridy = 0; options.add(browse, c);
        addOption(options, c, 3, 0, "Threads", threads);
        addOption(options, c, 0, 1, "Category", category);
        addOption(options, c, 3, 1, "Package", packageName);
        addOption(options, c, 0, 2, "Naming template", naming);
        JButton rules = new JButton("Category rules");
        rules.addActionListener(e -> { new CategoryRulesDialog(this, manager).setVisible(true); refreshCategories(); });
        c.gridx = 3; c.gridy = 2; options.add(rules, c);
        addOption(options, c, 0, 3, "Priority", priority);
        addOption(options, c, 3, 3, "Start after", startAfter);
        JPanel presetBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3)); presetBar.setOpaque(false);
        presetBar.add(new JLabel("Preset")); presetBar.add(presets);
        JButton load = new JButton("Load"), save = new JButton("Save preset"), delete = new JButton("Delete");
        load.addActionListener(e -> loadPreset());
        save.addActionListener(e -> savePreset());
        delete.addActionListener(e -> deletePreset());
        presetBar.add(load); presetBar.add(save); presetBar.add(delete);
        options.setAlignmentX(Component.LEFT_ALIGNMENT); presetBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(options); top.add(presetBar);
        for (Component child : top.getComponents())
            if (child instanceof JComponent component) component.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(top, BorderLayout.NORTH);
        table.setRowHeight(28);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        table.setFillsViewportHeight(true);
        int[] widths = {42, 150, 90, 90, 150, 200, 95};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.getColumnModel().getColumn(i).setMinWidth(i == 0 ? 35 : 55);
        }
        table.setBackground(DesktopTheme.colors().surface());
        table.setForeground(DesktopTheme.colors().text());
        table.setGridColor(DesktopTheme.colors().border());
        JScrollPane previewScroll = new JScrollPane(table);
        previewScroll.setColumnHeaderView(table.getTableHeader());
        root.add(previewScroll, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(6, 6)); bottom.setOpaque(false);
        JPanel selection = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)); selection.setOpaque(false);
        JButton all = new JButton("Select all"), none = new JButton("Select none");
        all.addActionListener(e -> model.selectAll(true, duplicates.isSelected()));
        none.addActionListener(e -> model.selectAll(false, false));
        duplicates.addActionListener(e -> model.updateDuplicates(duplicates.isSelected()));
        selection.add(all); selection.add(none); selection.add(duplicates);
        bottom.add(selection, BorderLayout.NORTH);
        JPanel footer = new JPanel(new BorderLayout()); footer.setOpaque(false);
        footer.add(summary, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0)); buttons.setOpaque(false);
        JButton cancel = new JButton("Cancel"); cancel.addActionListener(e -> dispose());
        WorkspaceControls.install(queue); queue.setBackground(new Color(64, 95, 209)); queue.setForeground(Color.WHITE);
        queue.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        queue.setEnabled(false); queue.addActionListener(e -> queueSelected());
        buttons.add(cancel); buttons.add(queue); footer.add(buttons, BorderLayout.EAST);
        bottom.add(footer, BorderLayout.SOUTH); root.add(bottom, BorderLayout.SOUTH);
        styleButtons(root);
        setContentPane(root); WorkspaceDialogTheme.apply(this); setSize(940, 690); setMinimumSize(new Dimension(760, 560)); setLocationRelativeTo(owner);
    }

    private void styleButtons(Component component) {
        if (component instanceof JButton button) {
            if (button == queue) return;
            WorkspaceControls.install(button);
            button.setBackground(DesktopTheme.colors().surface());
            button.setForeground(DesktopTheme.colors().text());
            button.putClientProperty("workspace.outline", Boolean.TRUE);
            button.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            return;
        }
        if (component instanceof JComboBox<?> || component instanceof JSpinner || component instanceof JTable
                || component instanceof JScrollPane || component instanceof JScrollBar || component instanceof JTextArea) return;
        if (component instanceof Container container)
            for (Component child : container.getComponents()) styleButtons(child);
    }

    private static void addOption(JPanel panel, GridBagConstraints c, int x, int y, String label, Component field) {
        c.gridx = x; c.gridy = y; c.weightx = 0; panel.add(new JLabel(label), c);
        c.gridx = x + 1; c.weightx = 1; panel.add(field, c);
    }
    private void refreshCategories() {
        String selected = category.getSelectedItem() == null ? "Auto" : category.getSelectedItem().toString();
        category.removeAllItems(); category.addItem("Auto");
        var names = new LinkedHashSet<>(DownloadOrganization.CATEGORIES);
        for (var rule : manager.getSettings().getCategoryRules()) names.add(rule.category());
        names.forEach(category::addItem); category.setSelectedItem(selected);
    }
    private void refreshPresets() {
        presets.removeAllItems();
        for (var preset : manager.getSettings().getDownloadPresets()) presets.addItem(preset);
    }
    private void loadPreset() {
        var p = (DownloadPreset) presets.getSelectedItem(); if (p == null) return;
        destination.setText(p.destination()); threads.setValue(Math.max(1, Math.min(32, p.threads())));
        category.setSelectedItem(p.category()); packageName.setText(p.packageName()); naming.setText(p.namingTemplate());
        invalidatePreview();
    }
    private void savePreset() {
        JTextField nameField = new JTextField(24);
        JPanel namePanel = new JPanel(new BorderLayout(0, 6));
        namePanel.add(new JLabel("Preset name"), BorderLayout.NORTH);
        namePanel.add(nameField, BorderLayout.CENTER);
        WorkspaceDialogTheme.style(namePanel);
        String name = WorkspaceConfirmDialog.show(this, namePanel, "Save preset", JOptionPane.OK_CANCEL_OPTION)
                == JOptionPane.OK_OPTION ? nameField.getText() : null;
        if (name == null || name.isBlank()) return;
        var settings = manager.getSettings();
        var list = settings.getDownloadPresets();
        list.removeIf(p -> p.name().equalsIgnoreCase(name.trim()));
        list.add(new DownloadPreset(name.trim(), destination.getText(), (int) threads.getValue(),
                String.valueOf(category.getSelectedItem()), packageName.getText(), naming.getText()));
        settings.setDownloadPresets(list); manager.updateSettings(settings); refreshPresets();
    }
    private void deletePreset() {
        var p = (DownloadPreset) presets.getSelectedItem(); if (p == null) return;
        var settings = manager.getSettings(); var list = settings.getDownloadPresets(); list.remove(p);
        settings.setDownloadPresets(list); manager.updateSettings(settings); refreshPresets();
    }
    private void paste() {
        try {
            csvText = null;
            input.setText((String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor));
        } catch (Exception ex) { error("Clipboard text is unavailable."); }
    }
    private void chooseFile() {
        Path selected = WorkspaceFileDialogs.openFile(this, "Choose Text or CSV File", "txt", "csv");
        if (selected != null) readFile(selected);
    }
    void readFile(Path path) {
        new SwingWorker<String, Void>() {
            protected String doInBackground() throws Exception {
                if (Files.size(path) > 4 * 1024 * 1024) throw new IOException("Import files must be under 4 MiB.");
                return Files.readString(path, StandardCharsets.UTF_8);
            }
            protected void done() {
                try {
                    String text = get(); input.setText(text);
                    csvText = path.toString().toLowerCase(Locale.ROOT).endsWith(".csv") ? text : null;
                    analyze();
                } catch (Exception ex) { error("Unable to import: " + ex.getMessage()); }
            }
        }.execute();
    }
    private void sequence() {
        JTextField pattern = new JTextField("https://example.com/file-{n}.zip");
        JSpinner start = new JSpinner(new SpinnerNumberModel(1, 0, Integer.MAX_VALUE, 1));
        JSpinner end = new JSpinner(new SpinnerNumberModel(10, 0, Integer.MAX_VALUE, 1));
        JSpinner width = new JSpinner(new SpinnerNumberModel(2, 0, 12, 1));
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 8));
        form.add(new JLabel("URL pattern with {n}")); form.add(pattern);
        form.add(new JLabel("Start")); form.add(start); form.add(new JLabel("End")); form.add(end);
        form.add(new JLabel("Zero padding")); form.add(width);
        WorkspaceDialogTheme.style(form);
        if (WorkspaceConfirmDialog.show(this, form, "Numbered sequence", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            csvText = null;
            input.setText(LinkCollector.sequence(pattern.getText(), (int) start.getValue(), (int) end.getValue(), (int) width.getValue()));
            analyze();
        } catch (IllegalArgumentException ex) { error(ex.getMessage()); }
    }
    private void invalidatePreview() {
        revision++;
        if (model.getRowCount() > 0) {
            model.replace(List.of()); queue.setEnabled(false); summary.setText("Options changed. Review links again.");
        }
    }
    private void analyze() {
        long reviewedRevision = ++revision;
        String text = input.getText(); boolean csv = csvText != null && csvText.equals(text);
        var settings = manager.getSettings();
        String selectedCategory = String.valueOf(category.getSelectedItem());
        String folder = destination.getText(), pkg = packageName.getText().trim(), template = naming.getText();
        boolean allow = duplicates.isSelected();
        Set<String> existing = new HashSet<>();
        for (var d : manager.getDownloadsSnapshot()) existing.add(LinkCollector.identity(d.getUrl()));
        queue.setEnabled(false); summary.setText("Reviewing links…");
        new SwingWorker<List<Row>, Void>() {
            protected List<Row> doInBackground() throws Exception {
                var entries = LinkCollector.parse(text, csv);
                var rows = new ArrayList<Row>(); var seen = new HashSet<>(existing);
                for (int i = 0; i < entries.size(); i++) {
                    var entry = entries.get(i);
                    String original = entry.name();
                    String cat = !selectedCategory.equals("Auto") ? selectedCategory
                            : !entry.category().isBlank() ? entry.category()
                            : DownloadOrganization.category(entry.url(), original, settings.getCategoryRules());
                    String dest = DownloadOrganization.destination(entry.url(), original, settings.getCategoryRules(), folder);
                    String name = DownloadOrganization.name(original, entry.url(), i + 1, template);
                    boolean duplicate = !seen.add(LinkCollector.identity(entry.url()));
                    boolean exists = false;
                    try { if (!dest.isBlank()) exists = Files.exists(Path.of(dest).resolve(name))
                            || Files.exists(Path.of(dest).resolve(name + ".part")); }
                    catch (RuntimeException ignored) { }
                    rows.add(new Row(entry.url(), name, cat, pkg, dest, duplicate, exists, !duplicate && !exists || allow && duplicate && !exists));
                }
                return rows;
            }
            protected void done() {
                if (reviewedRevision != revision) return;
                try {
                    model.replace(get()); updateSummary();
                } catch (Exception ex) {
                    model.replace(List.of());
                    error("Unable to review links: " + (ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage()));
                }
            }
        }.execute();
    }
    private void updateSummary() {
        long selected = model.rows.stream().filter(r -> r.selected).count();
        long duplicatesCount = model.rows.stream().filter(r -> r.duplicate).count();
        summary.setText(model.rows.size() + " links · " + selected + " selected · " + duplicatesCount + " duplicates");
        queue.setEnabled(selected > 0);
    }
    private void queueSelected() {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
        final long scheduled;
        try { scheduled = DownloadSchedule.parse(startAfter.getText()); }
        catch (java.time.format.DateTimeParseException ex) { error("Use a local date and time like 2027-01-01T14:30."); return; }
        var groups = new HashMap<String, String>();
        var entries = new ArrayList<CollectedDownload>();
        int count = (int) threads.getValue();
        for (Row r : model.rows) if (r.selected) {
            String pkg = r.pkg.trim();
            String id = pkg.isEmpty() ? "" : groups.computeIfAbsent(pkg.toLowerCase(Locale.ROOT), k -> UUID.randomUUID().toString());
            entries.add(new CollectedDownload(r.url, r.name, r.destination, count, r.category, id, pkg,
                    duplicates.isSelected(), priority.getSelectedIndex(), scheduled));
        }
        queue.setEnabled(false); summary.setText("Adding to queue…");
        new SwingWorker<DownloadManager.BatchResult, Void>() {
            protected DownloadManager.BatchResult doInBackground() { return manager.addCollectedDownloads(entries); }
            protected void done() {
                try {
                    var result = get();
                    if (!result.skipped().isEmpty()) WorkspaceConfirmDialog.showMessage(LinkCollectorDialog.this,
                            result.added() + " added. Skipped:\n" + String.join("\n", result.skipped().stream().limit(10).toList()), "Collect links");
                    dispose();
                } catch (Exception ex) { error("Unable to queue links: " + ex.getMessage()); updateSummary(); }
            }
        }.execute();
    }
    private void error(String message) { WorkspaceConfirmDialog.showMessage(this, message, "Link collector"); }

    private static final class Row {
        final String url; String name, category, pkg, destination;
        final boolean duplicate, exists; boolean selected;
        Row(String url, String name, String category, String pkg, String destination, boolean duplicate, boolean exists, boolean selected) {
            this.url = url; this.name = name; this.category = category; this.pkg = pkg; this.destination = destination;
            this.duplicate = duplicate; this.exists = exists; this.selected = selected;
        }
    }
    private final class Rows extends AbstractTableModel {
        private final List<Row> rows = new ArrayList<>();
        private final String[] columns = {"Add", "File name", "Category", "Package", "Destination", "URL", "Note"};
        void replace(List<Row> values) { rows.clear(); rows.addAll(values); fireTableDataChanged(); }
        void selectAll(boolean value, boolean allow) {
            for (Row r : rows) r.selected = value && (!r.duplicate || allow);
            fireTableDataChanged(); updateSummary();
        }
        void updateDuplicates(boolean allow) {
            for (Row r : rows) if (r.duplicate) r.selected = allow && !r.exists;
            fireTableDataChanged(); updateSummary();
        }
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return columns.length; }
        public String getColumnName(int c) { return columns[c]; }
        public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        public boolean isCellEditable(int r, int c) { return c >= 0 && c <= 4; }
        public Object getValueAt(int r, int c) {
            Row row = rows.get(r);
            return switch (c) {
                case 0 -> row.selected; case 1 -> row.name; case 2 -> row.category; case 3 -> row.pkg;
                case 4 -> row.destination; case 5 -> row.url;
                default -> row.duplicate ? "Duplicate link" : row.exists ? "File exists" : "Ready";
            };
        }
        public void setValueAt(Object value, int r, int c) {
            Row row = rows.get(r); String text = value == null ? "" : value.toString().trim();
            switch (c) {
                case 0 -> row.selected = Boolean.TRUE.equals(value) && (!row.duplicate || duplicates.isSelected());
                case 1 -> row.name = text; case 2 -> row.category = text; case 3 -> row.pkg = text; case 4 -> row.destination = text;
            }
            fireTableRowsUpdated(r, r); updateSummary();
        }
    }
}
