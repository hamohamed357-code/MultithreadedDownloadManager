package com.downloader.ui;

import com.downloader.model.Download;
import com.downloader.model.TorrentFileProgress;
import com.downloader.model.TorrentPeer;
import com.downloader.util.SizeFormatter;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.List;

/** Displays the latest verified file progress and a bounded peer sample. */
final class TorrentDetailsDialog extends JDialog {
    private final Download download;
    private final JLabel summary = new JLabel();
    private final FilesModel files = new FilesModel();
    private final PeersModel peers = new PeersModel();
    private final Timer timer;

    TorrentDetailsDialog(JFrame owner, Download download) {
        super(owner, "Torrent details", false);
        this.download = download;
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        root.add(summary, BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Files", new JScrollPane(new JTable(files)));
        tabs.addTab("Peers", new JScrollPane(new JTable(peers)));
        root.add(tabs, BorderLayout.CENTER);
        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        footer.add(close); root.add(footer, BorderLayout.SOUTH);
        setContentPane(root); WorkspaceDialogTheme.apply(this); setSize(720, 420); setLocationRelativeTo(owner);
        timer = new Timer(1000, e -> refresh());
        refresh(); timer.start();
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { timer.stop(); }
        });
    }
    private void refresh() {
        summary.setText(download.getFileName() + "  •  " + download.getTorrentActivity()
                + "  •  Ratio " + String.format(java.util.Locale.ROOT, "%.2f", download.getTorrentRatio()));
        files.rows = download.getTorrentFiles(); files.fireTableDataChanged();
        peers.rows = download.getTorrentPeers(); peers.fireTableDataChanged();
    }
    private static final class FilesModel extends AbstractTableModel {
        List<TorrentFileProgress> rows = List.of();
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return 4; }
        public String getColumnName(int c) { return new String[]{"File", "Size", "Verified", "Selected"}[c]; }
        public Object getValueAt(int r, int c) {
            var f = rows.get(r);
            return switch (c) { case 0 -> f.path(); case 1 -> SizeFormatter.formatBytes(f.size());
                case 2 -> SizeFormatter.formatBytes(f.verifiedBytes()); default -> f.selected() ? "Yes" : "No"; };
        }
    }
    private static final class PeersModel extends AbstractTableModel {
        List<TorrentPeer> rows = List.of();
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return 4; }
        public String getColumnName(int c) { return new String[]{"Client", "Progress", "Download", "Upload"}[c]; }
        public Object getValueAt(int r, int c) {
            var p = rows.get(r);
            return switch (c) { case 0 -> p.client(); case 1 -> String.format(java.util.Locale.ROOT, "%.1f%%", p.progress() * 100);
                case 2 -> SizeFormatter.formatSpeed(p.downloadBytesPerSecond()); default -> SizeFormatter.formatSpeed(p.uploadBytesPerSecond()); };
        }
    }
}
