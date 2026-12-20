package com.downloader.ui;

import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.util.SizeFormatter;
import com.downloader.util.TimeFormatter;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.*;

/**
 * Table model backing the main download list JTable with filtering support.
 */
public class DownloadTableModel extends AbstractTableModel {

    public static final int COL_FILE_NAME = 0;
    public static final int COL_FILE_SIZE = 1;
    public static final int COL_PERCENTAGE = 2;
    public static final int COL_PROGRESS_BAR = 3;
    public static final int COL_SPEED = 4;
    public static final int COL_ETA = 5;
    public static final int COL_THREADS = 6;
    public static final int COL_STATUS = 7;

    private static final String[] COLUMNS = {
            "File Name",
            "Size",
            "Progress",
            "Transfer",
            "Speed",
            "Remaining",
            "Threads",
            "Status"
    };

    private List<Download> downloads = new ArrayList<>();
    private List<Object> displayRows = new ArrayList<>();
    private boolean grouped;
    private final Set<String> collapsed = new HashSet<>();
    private record Group(String key, String name, int count) { }

    public void setGrouped(boolean value) {
        if (grouped == value) return;
        grouped = value;
        rebuildGroups();
        fireTableDataChanged();
    }
    public boolean isGroupRow(int row) {
        return grouped && row >= 0 && row < displayRows.size() && displayRows.get(row) instanceof Group;
    }
    public void toggleGroup(int row) {
        if (!isGroupRow(row)) return;
        Group group = (Group) displayRows.get(row);
        if (!collapsed.remove(group.key())) collapsed.add(group.key());
        rebuildGroups(); fireTableDataChanged();
    }
    private void rebuildGroups() {
        if (!grouped) { displayRows = new ArrayList<>(); return; }
        Map<String, List<Download>> groups = new LinkedHashMap<>();
        for (Download d : downloads) {
            String key = d.getPackageId() == null || d.getPackageId().isBlank() ? "" : d.getPackageId();
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(d);
        }
        List<Object> rows = new ArrayList<>();
        groups.forEach((key, items) -> {
            String name = key.isEmpty() ? "Unpackaged" : items.get(0).getPackageName();
            rows.add(new Group(key, name, items.size()));
            if (!collapsed.contains(key)) rows.addAll(items);
        });
        displayRows = rows;
    }

    public void setDownloads(List<Download> updated) {
        this.downloads = updated != null ? new ArrayList<>(updated) : new ArrayList<>();
        rebuildGroups();
        fireTableDataChanged();
    }

    public void refreshVisibleRows(List<Download> current) {
        if (current == null) {
            return;
        }
        if (current.size() != downloads.size()) {
            setDownloads(current);
            return;
        }
        for (int i = 0; i < current.size(); i++) {
            if (!current.get(i).getId().equals(downloads.get(i).getId())) {
                setDownloads(current);
                return;
            }
        }
        int oldRows = getRowCount();
        this.downloads = new ArrayList<>(current);
        rebuildGroups();
        if (getRowCount() != oldRows) { fireTableDataChanged(); return; }
        if (getRowCount() > 0) {
            fireTableRowsUpdated(0, getRowCount() - 1);
        }
    }

    public Download getDownloadAt(int rowIndex) {
        if (grouped) {
            if (rowIndex < 0 || rowIndex >= displayRows.size()) return null;
            return displayRows.get(rowIndex) instanceof Download d ? d : null;
        }
        if (rowIndex < 0 || rowIndex >= downloads.size()) {
            return null;
        }
        return downloads.get(rowIndex);
    }

    public int indexOfId(String id) {
        if (id == null) {
            return -1;
        }
        for (int i = 0; i < getRowCount(); i++) {
            Download d = getDownloadAt(i);
            if (d != null && id.equals(d.getId())) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int getRowCount() {
        return grouped ? displayRows.size() : downloads.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        if (columnIndex == COL_PROGRESS_BAR) {
            return Download.class;
        }
        if (columnIndex == COL_STATUS) {
            return DownloadStatus.class;
        }
        return String.class;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        if (isGroupRow(rowIndex)) {
            Group group = (Group) displayRows.get(rowIndex);
            return columnIndex == COL_FILE_NAME
                    ? (collapsed.contains(group.key()) ? "▸ " : "▾ ") + group.name() + " (" + group.count() + ")" : "";
        }
        Download d = getDownloadAt(rowIndex);
        if (d == null) return "";
        return switch (columnIndex) {
            case COL_FILE_NAME -> d.getFileName();
            case COL_FILE_SIZE -> formatSizeColumn(d);
            case COL_PERCENTAGE -> formatPercentageColumn(d);
            case COL_PROGRESS_BAR -> d;
            case COL_SPEED -> SizeFormatter.formatSpeed(d.getCurrentSpeedBytesPerSec());
            case COL_ETA -> TimeFormatter.formatRemainingTime(d.getEstimatedRemainingSeconds());
            case COL_THREADS -> formatThreadsColumn(d);
            case COL_STATUS -> d.getStatus();
            default -> "";
        };
    }

    private static String formatSizeColumn(Download d) {
        long downloaded = d.getDownloadedSize();
        long total = d.getTotalSize();
        if (d.getStatus() == DownloadStatus.COMPLETED && total >= 0) {
            return SizeFormatter.formatBytes(total);
        }
        if (total < 0) {
            return downloaded > 0 ? SizeFormatter.formatBytes(downloaded) + " / Unknown" : "Unknown";
        }
        return SizeFormatter.formatBytes(downloaded) + " / " + SizeFormatter.formatBytes(total);
    }

    private static String formatPercentageColumn(Download d) {
        if (d.getStatus() == DownloadStatus.COMPLETED) {
            return "100.0%";
        }
        if (d.getTotalSize() <= 0) {
            return "--";
        }
        return String.format(Locale.US, "%.1f%%", d.getProgressPercentage());
    }

    private static String formatThreadsColumn(Download d) {
        if (d.isTorrent()) return d.getPeerCount() + " peers";
        int configured = d.isRangeSupported() || d.getSegmentsSnapshot().isEmpty() ? d.getThreadCount() : 1;
        int active = d.getActiveThreadCount();
        if (d.getStatus().isActive()) {
            return active + " / " + configured;
        }
        return String.valueOf(configured);
    }
}
