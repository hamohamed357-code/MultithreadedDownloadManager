package com.downloader.ui;

import com.downloader.engine.MetalinkReader;
import com.downloader.manager.DownloadManager;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Review a Metalink document before queueing its files. */
public final class MetalinkDialog extends JDialog {
    private final DownloadManager manager;
    private final JTextField destination = new JTextField(30);
    private final JCheckBox parallel = new JCheckBox("Use compatible mirrors in parallel", true);
    private final Entries model = new Entries();
    private final JButton queue = new JButton("Queue selected");

    public MetalinkDialog(JFrame owner, DownloadManager manager) {
        super(owner, "Import Metalink", true);
        this.manager = manager;
        destination.setText(manager.getSettings().getDefaultDownloadDirectory());
        JPanel root = new JPanel(new BorderLayout(8, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JPanel top = new JPanel(new BorderLayout(8, 8));
        JLabel title = new JLabel("Import Metalink");
        title.setFont(new Font("Segoe UI", Font.BOLD, 22));
        top.add(title, BorderLayout.NORTH);
        JButton open = new JButton("Choose .meta4 / .metalink");
        open.addActionListener(e -> chooseFile());
        top.add(open, BorderLayout.WEST);
        root.add(top, BorderLayout.NORTH);
        root.add(new JScrollPane(new JTable(model)), BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(6, 8));
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT));
        options.add(new JLabel("Destination")); options.add(destination);
        JButton browse = new JButton("Browse");
        browse.addActionListener(e -> {
            JFileChooser chooser = new WorkspaceFileChooser(destination.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                destination.setText(chooser.getSelectedFile().getAbsolutePath());
        });
        options.add(browse); options.add(parallel); bottom.add(options, BorderLayout.NORTH);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton cancel = new JButton("Cancel"); cancel.addActionListener(e -> dispose());
        queue.setEnabled(false); queue.addActionListener(e -> queueFiles());
        actions.add(cancel); actions.add(queue); bottom.add(actions, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root); WorkspaceDialogTheme.apply(this); setSize(780, 460); setLocationRelativeTo(owner);
    }
    private void chooseFile() {
        Path selected = WorkspaceFileDialogs.openFile(this, "Choose Metalink File", "meta4", "metalink");
        if (selected != null) load(selected);
    }
    void load(Path path) {
        queue.setEnabled(false);
        new SwingWorker<List<MetalinkReader.FileEntry>, Void>() {
            protected List<MetalinkReader.FileEntry> doInBackground() throws Exception { return MetalinkReader.read(path); }
            protected void done() {
                try { model.set(get()); queue.setEnabled(true); }
                catch (Exception ex) { WorkspaceConfirmDialog.showMessage(MetalinkDialog.this,
                        "Unable to read Metalink: " + (ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage()), "Metalink"); }
            }
        }.execute();
    }
    private void queueFiles() {
        if (destination.getText().isBlank()) { WorkspaceConfirmDialog.showMessage(this, "Choose a destination.", "Metalink"); return; }
        var selected = model.selected();
        if (selected.isEmpty()) return;
        String folder = destination.getText().trim();
        boolean useParallel = parallel.isSelected();
        queue.setEnabled(false);
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() {
                var errors = new ArrayList<String>();
                for (var file : selected) {
                    try {
                        List<String> mirrors = file.sha256() == null ? List.of() : file.urls().subList(1, file.urls().size());
                        manager.addDownload(file.urls().get(0), file.name(), folder, manager.getSettings().getDefaultThreadCount(),
                                null, file.sha256(), mirrors, useParallel && mirrors.size() <= 8);
                    } catch (RuntimeException ex) { errors.add(file.name() + ": " + ex.getMessage()); }
                }
                return errors;
            }
            protected void done() {
                try {
                    var errors = get();
                    if (!errors.isEmpty()) WorkspaceConfirmDialog.showMessage(MetalinkDialog.this, String.join("\n", errors), "Metalink errors");
                    dispose();
                } catch (Exception ex) { queue.setEnabled(true); WorkspaceConfirmDialog.showMessage(MetalinkDialog.this, ex.getMessage(), "Metalink"); }
            }
        }.execute();
    }
    private static final class Entries extends AbstractTableModel {
        private List<MetalinkReader.FileEntry> files = List.of();
        private boolean[] selected = new boolean[0];
        void set(List<MetalinkReader.FileEntry> value) {
            files = value; selected = new boolean[value.size()]; java.util.Arrays.fill(selected, true); fireTableDataChanged();
        }
        List<MetalinkReader.FileEntry> selected() {
            var result = new ArrayList<MetalinkReader.FileEntry>();
            for (int i = 0; i < files.size(); i++) if (selected[i]) result.add(files.get(i));
            return result;
        }
        public int getRowCount() { return files.size(); }
        public int getColumnCount() { return 4; }
        public String getColumnName(int c) { return new String[]{"Add", "File", "Sources", "Checksum"}[c]; }
        public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        public boolean isCellEditable(int r, int c) { return c == 0; }
        public void setValueAt(Object value, int r, int c) { if (c == 0) { selected[r] = Boolean.TRUE.equals(value); fireTableRowsUpdated(r, r); } }
        public Object getValueAt(int r, int c) {
            var f = files.get(r);
            return switch (c) { case 0 -> selected[r]; case 1 -> f.name(); case 2 -> String.valueOf(f.urls().size());
                default -> f.sha256() == null ? "None" : "SHA-256"; };
        }
    }
}
