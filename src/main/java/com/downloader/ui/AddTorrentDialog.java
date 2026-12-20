package com.downloader.ui;

import com.downloader.engine.torrent.TorrentSources;
import com.downloader.manager.DownloadManager;
import com.downloader.util.SizeFormatter;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Adds a torrent file or magnet and lets users preview total/selected sizes and choose files. */
public final class AddTorrentDialog extends JDialog {
    private static final int MAGNET_FETCH_TIMEOUT_SECONDS = 35;

    private final DownloadManager manager;
    private final JTextField source = new JTextField(38);
    private final JTextField destination = new JTextField(38);
    private final JButton fetchMagnetButton = new JButton("Fetch files");
    private final TorrentFileSelectionPanel fileSelection = new TorrentFileSelectionPanel();
    private final JCheckBox selectMagnetFiles = new JCheckBox("Choose files after magnet metadata arrives", true);
    private final JLabel torrentInfoLabel = new JLabel("Choose a .torrent file or paste a magnet link to preview files and size.");
    private final Timer magnetDebounce;
    private SwingWorker<TorrentSources.Description, Void> magnetWorker;
    private AtomicBoolean magnetCancelled;
    private byte[] metadata;
    private String loadedSource;
    private String torrentName;
    private boolean userWantsMagnetPrompt = true;

    public AddTorrentDialog(JFrame owner, DownloadManager manager) {
        super(owner, "Add Torrent", true);
        this.manager = manager;
        destination.setText(manager.getSettings().getDefaultDownloadDirectory());
        this.magnetDebounce = new Timer(120, e -> fetchMagnetPreviewIfValid(false));
        this.magnetDebounce.setRepeats(false);

        JPanel panel = new JPanel(new BorderLayout(8, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JPanel fields = new JPanel(new GridLayout(0, 1, 4, 4));
        fields.add(new JLabel("Magnet link or torrent file"));
        JPanel sourceRow = new JPanel(new BorderLayout(6, 0));
        sourceRow.add(source, BorderLayout.CENTER);
        JPanel sourceButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        sourceButtons.setOpaque(false);
        fetchMagnetButton.setEnabled(false);
        fetchMagnetButton.addActionListener(e -> fetchMagnetPreviewIfValid(true));
        JButton browse = new JButton("Choose .torrent");
        browse.addActionListener(e -> chooseTorrent());
        sourceButtons.add(fetchMagnetButton);
        sourceButtons.add(browse);
        sourceRow.add(sourceButtons, BorderLayout.EAST);
        fields.add(sourceRow);
        fields.add(new JLabel("Destination folder"));
        JPanel destRow = new JPanel(new BorderLayout(6, 0));
        destRow.add(destination, BorderLayout.CENTER);
        JButton destBrowse = new JButton("Browse");
        destBrowse.addActionListener(e -> {
            JFileChooser chooser = new WorkspaceFileChooser(destination.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                destination.setText(chooser.getSelectedFile().getAbsolutePath());
        });
        destRow.add(destBrowse, BorderLayout.EAST);
        fields.add(destRow);
        panel.add(fields, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(4, 6));
        JPanel selection = new JPanel(new GridLayout(0, 1, 0, 3));
        torrentInfoLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        selection.add(torrentInfoLabel);
        selectMagnetFiles.addActionListener(e -> userWantsMagnetPrompt = selectMagnetFiles.isSelected());
        selection.add(selectMagnetFiles);
        center.add(selection, BorderLayout.NORTH);
        JScrollPane fileScroll = new JScrollPane(fileSelection);
        fileScroll.getVerticalScrollBar().setUnitIncrement(24);
        center.add(fileScroll, BorderLayout.CENTER);
        panel.add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.add(new JLabel("Torrents may upload while active. Post-download seeding follows Settings."), BorderLayout.NORTH);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton add = new JButton("Add Torrent");
        add.addActionListener(e -> addTorrent());
        actions.add(cancel); actions.add(add);
        footer.add(actions, BorderLayout.SOUTH);
        panel.add(footer, BorderLayout.SOUTH);
        setContentPane(panel);
        WorkspaceDialogTheme.apply(this);
        torrentInfoLabel.setForeground(DesktopTheme.colors().text());
        setSize(700, 460);
        setLocationRelativeTo(owner);

        source.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onSourceChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { onSourceChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
    }

    @Override
    public void dispose() {
        magnetDebounce.stop();
        cancelMagnetFetch();
        super.dispose();
    }

    private void onSourceChanged() {
        String value = source.getText().trim();
        if (value.equals(loadedSource) && metadata != null) {
            fetchMagnetButton.setEnabled(TorrentSources.isMagnet(value));
            return;
        }
        metadata = null;
        loadedSource = null;
        torrentName = null;
        cancelMagnetFetch();
        boolean isMagnet = TorrentSources.isMagnet(value);
        fetchMagnetButton.setEnabled(isMagnet);
        selectMagnetFiles.setEnabled(true);
        selectMagnetFiles.setSelected(userWantsMagnetPrompt);
        if (isMagnet) {
            String dn = TorrentSources.displayName(value);
            torrentInfoLabel.setText((dn != null ? dn + "  •  " : "") + "Reading files and sizes from magnet...");
            fileSelection.setEmptyMessage("Fetching files from magnet peers / DHT...");
            fileSelection.setFiles(List.of(), true);
            magnetDebounce.restart();
        } else {
            magnetDebounce.stop();
            torrentInfoLabel.setText("Choose a .torrent file or paste a magnet link to preview files and size.");
            fileSelection.setEmptyMessage("No files are available yet.");
            fileSelection.setFiles(List.of(), true);
        }
    }

    private void cancelMagnetFetch() {
        if (magnetCancelled != null) magnetCancelled.set(true);
        if (magnetWorker != null && !magnetWorker.isDone()) magnetWorker.cancel(true);
        magnetWorker = null;
    }

    private void fetchMagnetPreviewIfValid(boolean userTriggered) {
        String value = source.getText().trim();
        if (!TorrentSources.isMagnet(value)) {
            if (userTriggered) showError("Enter a valid magnet link first.");
            return;
        }
        if (value.equals(loadedSource) && metadata != null) return;
        cancelMagnetFetch();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        this.magnetCancelled = cancelled;
        String dn = TorrentSources.displayName(value);
        torrentInfoLabel.setText((dn != null ? dn + "  •  " : "") + "Fetching magnet metadata...");
        fileSelection.setEmptyMessage("Fetching files from magnet peers / DHT...");
        fileSelection.setFiles(List.of(), true);
        fetchMagnetButton.setEnabled(false);

        SwingWorker<TorrentSources.Description, Void> worker = new SwingWorker<>() {
            byte[] bytes;

            @Override
            protected TorrentSources.Description doInBackground() throws Exception {
                bytes = manager.fetchMagnetMetadata(value, MAGNET_FETCH_TIMEOUT_SECONDS,
                        () -> cancelled.get() || isCancelled());
                return TorrentSources.describe(bytes);
            }

            @Override
            protected void done() {
                if (magnetWorker != this) return;
                fetchMagnetButton.setEnabled(TorrentSources.isMagnet(source.getText().trim()));
                if (cancelled.get() || isCancelled() || !isDisplayable()) return;
                if (!value.equals(source.getText().trim())) return;
                try {
                    TorrentSources.Description description = get();
                    applyLoadedMetadata(value, bytes, description, false);
                } catch (Exception ex) {
                    String detail = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    torrentInfoLabel.setText((dn != null ? dn + "  •  " : "")
                            + "Metadata not received yet (you can click Fetch files or Add Torrent to fetch in background).");
                    fileSelection.setEmptyMessage("Could not load magnet files yet: " + detail);
                    fileSelection.setFiles(List.of(), true);
                }
            }
        };
        this.magnetWorker = worker;
        worker.execute();
    }

    private void chooseTorrent() {
        Path selected = WorkspaceFileDialogs.openFile(this, "Choose Torrent File", "torrent");
        if (selected != null) loadTorrent(selected);
    }

    void loadTorrent(Path selectedPath) {
        magnetDebounce.stop();
        cancelMagnetFetch();
        Path path = selectedPath.toAbsolutePath();
        new SwingWorker<TorrentSources.Description, Void>() {
            byte[] bytes;
            @Override protected TorrentSources.Description doInBackground() throws Exception {
                bytes = TorrentSources.readMetadata(path);
                return TorrentSources.describe(bytes);
            }
            @Override protected void done() {
                try {
                    applyLoadedMetadata(path.toString(), bytes, get(), true);
                } catch (Exception ex) { showError("Unable to read torrent: " + ex.getMessage()); }
            }
        }.execute();
    }

    private void applyLoadedMetadata(String sourceText, byte[] bytes, TorrentSources.Description description, boolean updateSourceField) {
        metadata = bytes;
        loadedSource = sourceText;
        torrentName = description.name();
        if (updateSourceField) {
            source.setText(loadedSource);
        }
        List<TorrentFileSelectionPanel.Option> options = description.files().stream()
                .map(file -> new TorrentFileSelectionPanel.Option(file.index(), file.path(), file.size()))
                .toList();
        fileSelection.setFiles(options, true);
        torrentInfoLabel.setText("Torrent: " + description.name()
                + "  •  Total size: " + SizeFormatter.formatBytes(description.totalSize())
                + "  (" + options.size() + (options.size() == 1 ? " file)" : " files)"));
        selectMagnetFiles.setSelected(false);
        selectMagnetFiles.setEnabled(false);
    }

    private void addTorrent() {
        String value = source.getText().trim();
        boolean hasLoaded = value.equals(loadedSource) && metadata != null;
        boolean isMagnet = TorrentSources.isMagnet(value);
        if (!hasLoaded && !isMagnet) { showError("Choose a torrent file or enter a valid magnet link."); return; }
        if (destination.getText().isBlank()) { showError("Choose a destination folder."); return; }
        List<Integer> selected = hasLoaded ? fileSelection.selectedIndices() : List.of();
        if (hasLoaded && selected.isEmpty()) { showError("Select at least one file."); return; }
        magnetDebounce.stop();
        cancelMagnetFetch();
        try {
            String display = hasLoaded ? torrentName : TorrentSources.displayName(value);
            manager.addTorrent(value, hasLoaded ? metadata : null, display != null ? display : "Magnet",
                    destination.getText(), selected, !hasLoaded && selectMagnetFiles.isSelected());
            dispose();
        } catch (RuntimeException ex) { showError(ex.getMessage()); }
    }

    private void showError(String message) {
        WorkspaceConfirmDialog.showMessage(this, message, "Torrent Error");
    }
}
