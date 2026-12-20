package com.downloader.ui;

import org.junit.jupiter.api.Test;

import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TorrentFileSelectionPanelTest {

    @Test
    void tracksTotalAndSelectedFileSizesAsCheckboxesChange() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TorrentFileSelectionPanel panel = new TorrentFileSelectionPanel();
            panel.setFiles(List.of(
                    new TorrentFileSelectionPanel.Option(0, "movie.mkv", 2048L),
                    new TorrentFileSelectionPanel.Option(1, "subtitles.srt", 1024L),
                    new TorrentFileSelectionPanel.Option(2, "sample.mkv", 512L)
            ), true);

            assertEquals(3, panel.totalCount());
            assertEquals(3, panel.selectedCount());
            assertEquals(3584L, panel.totalSizeBytes());
            assertEquals(3584L, panel.selectedSizeBytes());
            assertTrue(panel.getSummaryText().contains("3 of 3"));

            List<JCheckBox> fileCheckboxes = collectFileCheckboxes(panel);
            assertEquals(3, fileCheckboxes.size());

            fileCheckboxes.get(2).setSelected(false);
            assertEquals(2, panel.selectedCount());
            assertEquals(3072L, panel.selectedSizeBytes());
            assertEquals(List.of(0, 1), panel.selectedIndices());
            assertTrue(panel.getSummaryText().contains("2 of 3"));
            assertTrue(panel.getSummaryText().contains("3.00 KB of 3.50 KB"));

            JCheckBox selectAll = findSelectAll(panel);
            assertNotNull(selectAll);
            assertFalse(selectAll.isSelected());

            selectAll.doClick();
            assertTrue(selectAll.isSelected());
            assertEquals(3, panel.selectedCount());
            assertEquals(3584L, panel.selectedSizeBytes());

            selectAll.doClick();
            assertFalse(selectAll.isSelected());
            assertEquals(0, panel.selectedCount());
            assertEquals(0L, panel.selectedSizeBytes());
        });
    }

    private static JCheckBox findSelectAll(Container container) {
        for (Component c : container.getComponents()) {
            if (c instanceof JCheckBox cb && "Select all files".equals(cb.getText())) return cb;
            if (c instanceof Container child) {
                JCheckBox found = findSelectAll(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<JCheckBox> collectFileCheckboxes(Container container) {
        List<JCheckBox> list = new ArrayList<>();
        for (Component c : container.getComponents()) {
            if (c instanceof JCheckBox cb && !"Select all files".equals(cb.getText())) {
                list.add(cb);
            } else if (c instanceof Container child) {
                list.addAll(collectFileCheckboxes(child));
            }
        }
        return list;
    }
}
