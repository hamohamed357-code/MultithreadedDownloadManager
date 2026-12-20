package com.downloader.ui;

import com.downloader.discovery.DiscoveryProvider;
import com.downloader.discovery.StremioProvider;
import com.downloader.engine.torrent.TorrentSources;
import com.downloader.manager.DownloadManager;
import com.downloader.util.FileNameUtils;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/** Searches a user-supplied Stremio-compatible addon for a video ID. */
public final class DiscoveryDialog extends JDialog {
    private final DownloadManager manager;
    private final JComboBox<String> manifest = new JComboBox<>();
    private final JTextField videoId = new JTextField(24);
    private final JComboBox<String> type = new JComboBox<>(new String[]{"movie", "series"});
    private final DefaultListModel<DiscoveryProvider.Result> results = new DefaultListModel<>();
    private final JList<DiscoveryProvider.Result> list = new JList<>(results);
    private final JButton search = new JButton("Find streams");
    private final JSpinner season = new JSpinner(new SpinnerNumberModel(1, 1, 999, 1));
    private final JSpinner episode = new JSpinner(new SpinnerNumberModel(1, 1, 9999, 1));
    private final JButton cancelSearch = new JButton("Cancel search");
    private final JCheckBox restartExpired = new JCheckBox("Allow restarting partial downloads when a provider link expires");
    private String resultManifest, resultType, resultVideoId;
    private SwingWorker<?, ?> pending;

    public DiscoveryDialog(JFrame owner, DownloadManager manager) {
        super(owner, "Discover media", true);
        this.manager = manager;
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JPanel form = new JPanel(new GridLayout(0, 1, 4, 4));
        form.add(new JLabel("Authorized addon manifest URL"));
        manifest.setEditable(true);
        manager.getSettings().getDiscoveryManifests().forEach(manifest::addItem);
        JPanel providerRow = new JPanel(new BorderLayout(4, 0));
        providerRow.add(manifest, BorderLayout.CENTER);
        JPanel providerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0));
        JButton saveProvider = new JButton("Save"); saveProvider.addActionListener(e -> saveProvider(true));
        JButton removeProvider = new JButton("Remove"); removeProvider.addActionListener(e -> saveProvider(false));
        providerActions.add(saveProvider); providerActions.add(removeProvider); providerRow.add(providerActions, BorderLayout.EAST);
        form.add(providerRow);
        form.add(new JLabel("Content type and video ID, such as tt1234567"));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton titles = new JButton("Search titles"); titles.addActionListener(e -> searchTitles());
        row.add(type); row.add(videoId); row.add(titles); row.add(search); form.add(row);
        JPanel episodeRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
        episodeRow.add(new JLabel("Series season")); episodeRow.add(season);
        episodeRow.add(new JLabel("Episode")); episodeRow.add(episode); episodeRow.add(cancelSearch);
        season.setEnabled(false); episode.setEnabled(false); cancelSearch.setEnabled(false);
        type.addActionListener(e -> {
            boolean series = "series".equals(type.getSelectedItem());
            season.setEnabled(series); episode.setEnabled(series);
        });
        cancelSearch.addActionListener(e -> { if (pending != null) pending.cancel(true); });
        form.add(episodeRow);
        form.add(restartExpired);
        panel.add(form, BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(l, value, index, selected, focus);
                if (value instanceof DiscoveryProvider.Result r) {
                    String details = r.kind() + (r.quality().isBlank() ? "" : "  •  " + r.quality())
                            + (r.language().isBlank() ? "" : "  •  " + r.language())
                            + (r.sizeBytes() == null ? "" : "  •  " + com.downloader.util.SizeFormatter.formatBytes(r.sizeBytes()))
                            + (r.seeders() == null ? "" : "  •  " + r.seeders() + " seeders")
                            + (r.provider().isBlank() ? "" : "  •  " + r.provider());
                    label.setText("<html>" + escape(r.title().replace('\n', ' ')) + "<br>" + escape(details) + "</html>");
                }
                return label;
            }
        });
        panel.add(new JScrollPane(list), BorderLayout.CENTER);
        JButton add = new JButton("Download selected");
        add.addActionListener(e -> addSelected());
        JButton open = new JButton("Open stream");
        open.addActionListener(e -> openSelected());
        JButton close = new JButton("Close"); close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT)); buttons.add(close); buttons.add(open); buttons.add(add);
        panel.add(buttons, BorderLayout.SOUTH);
        search.addActionListener(e -> search());
        setContentPane(panel); WorkspaceDialogTheme.apply(this); setSize(660, 420); setLocationRelativeTo(owner);
    }

    private void search() {
        if (pending != null && !pending.isDone()) return;
        final DiscoveryProvider provider;
        try { provider = provider(); }
        catch (IllegalArgumentException ex) { error(ex.getMessage()); return; }
        String kind = (String) type.getSelectedItem(), rawId = videoId.getText().trim();
        if (rawId.isBlank()) { error("Enter a video ID or search for a title."); return; }
        String id = "series".equals(kind) && !rawId.contains(":")
                ? rawId + ":" + season.getValue() + ":" + episode.getValue() : rawId;
        resultManifest = String.valueOf(manifest.getEditor().getItem()).trim();
        resultType = kind;
        resultVideoId = id;
        search.setEnabled(false); results.clear();
        cancelSearch.setEnabled(true);
        pending = new SwingWorker<List<DiscoveryProvider.Result>, Void>() {
            @Override protected List<DiscoveryProvider.Result> doInBackground() throws Exception { return provider.streams(kind, id); }
            @Override protected void done() {
                if (pending != this) return;
                search.setEnabled(true); cancelSearch.setEnabled(false);
                if (isCancelled() || !isDisplayable()) return;
                try {
                    get().forEach(results::addElement);
                    if (results.isEmpty()) error("No supported streams were returned.");
                    else list.setSelectedIndex(0);
                } catch (Exception ex) { error("Unable to load streams: " + ex.getMessage()); }
            }
        };
        pending.execute();
    }

    private DiscoveryProvider provider() {
        Object value = manifest.getEditor().getItem();
        return new StremioProvider(value == null ? "" : value.toString().trim());
    }

    private void saveProvider(boolean add) {
        String value = String.valueOf(manifest.getEditor().getItem()).trim();
        if (add) try { new StremioProvider(value); } catch (IllegalArgumentException ex) { error(ex.getMessage()); return; }
        var settings = manager.getSettings();
        var saved = settings.getDiscoveryManifests();
        if (add && !saved.contains(value)) { saved.add(value); manifest.addItem(value); }
        if (!add) { saved.remove(value); manifest.removeItem(value); }
        settings.setDiscoveryManifests(saved); manager.updateSettings(settings);
    }

    private void searchTitles() {
        if (pending != null && !pending.isDone()) return;
        DiscoveryProvider provider;
        try { provider = provider(); } catch (IllegalArgumentException ex) { error(ex.getMessage()); return; }
        JTextField queryField = new JTextField(28);
        JPanel queryPanel = new JPanel(new BorderLayout(0, 6));
        queryPanel.add(new JLabel("Enter a title to search"), BorderLayout.NORTH);
        queryPanel.add(queryField, BorderLayout.CENTER);
        WorkspaceDialogTheme.style(queryPanel);
        int queryResult = WorkspaceConfirmDialog.show(this, queryPanel, "Search titles", JOptionPane.OK_CANCEL_OPTION);
        String query = queryResult == JOptionPane.OK_OPTION ? queryField.getText() : null;
        if (query == null || query.isBlank()) return;
        String kind = (String) type.getSelectedItem();
        search.setEnabled(false);
        cancelSearch.setEnabled(true);
        pending = new SwingWorker<List<DiscoveryProvider.CatalogItem>, Void>() {
            protected List<DiscoveryProvider.CatalogItem> doInBackground() throws Exception { return provider.searchCatalog(kind, query); }
            protected void done() {
                if (pending != this) return;
                search.setEnabled(true); cancelSearch.setEnabled(false);
                if (isCancelled() || !isDisplayable()) return;
                try {
                    var items = get();
                    if (items.isEmpty()) { error("No searchable catalog results. You can still enter a video ID."); return; }
                    JComboBox<DiscoveryProvider.CatalogItem> choices = new JComboBox<>(items.toArray(DiscoveryProvider.CatalogItem[]::new));
                    JPanel choicePanel = new JPanel(new BorderLayout(0, 6));
                    choicePanel.add(new JLabel("Choose a title"), BorderLayout.NORTH);
                    choicePanel.add(choices, BorderLayout.CENTER);
                    WorkspaceDialogTheme.style(choicePanel);
                    int choiceResult = WorkspaceConfirmDialog.show(DiscoveryDialog.this, choicePanel,
                            "Catalog results", JOptionPane.OK_CANCEL_OPTION);
                    var choice = choiceResult == JOptionPane.OK_OPTION
                            ? (DiscoveryProvider.CatalogItem) choices.getSelectedItem() : null;
                    if (choice != null) videoId.setText(choice.id());
                } catch (Exception ex) { error("Catalog search failed: " + ex.getMessage()); }
            }
        };
        pending.execute();
    }

    @Override public void dispose() {
        if (pending != null && !pending.isDone()) pending.cancel(true);
        super.dispose();
    }

    private void addSelected() {
        var result = list.getSelectedValue();
        if (result == null) return;
        try {
            var settings = manager.getSettings();
            if (result.kind() == DiscoveryProvider.SourceKind.TORRENT && TorrentSources.isMagnet(result.source())) {
                manager.addTorrent(result.source(), null, "Media", settings.getDefaultDownloadDirectory(),
                        result.fileIndex() == null ? List.of() : List.of(result.fileIndex()));
            } else {
                manager.addDiscoveryDownload(result.source(), FileNameUtils.resolveFileName(result.source(), null),
                        settings.getDefaultDownloadDirectory(), settings.getDefaultThreadCount(),
                        com.downloader.discovery.DiscoveryLink.of(resultManifest, resultType, resultVideoId, result),
                        restartExpired.isSelected());
            }
            dispose();
        } catch (RuntimeException ex) { error(ex.getMessage()); }
    }
    private void openSelected() {
        var result = list.getSelectedValue();
        if (result == null) return;
        if (result.kind() != DiscoveryProvider.SourceKind.HTTP) {
            error("Use Play Torrent after starting a torrent download."); return;
        }
        try {
            if (!Desktop.isDesktopSupported()) throw new UnsupportedOperationException("Browser opening is unavailable.");
            Desktop.getDesktop().browse(java.net.URI.create(result.source()));
        } catch (Exception ex) { error("Unable to open stream: " + ex.getMessage()); }
    }
    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
    private void error(String message) { WorkspaceConfirmDialog.showMessage(this, message, "Discovery"); }
}
