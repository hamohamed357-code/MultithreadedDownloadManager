package com.downloader.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceComboBoxesTest {
    @Test void categoryValueAndPopupRowsFollowTheme() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JComboBox<String> box = new JComboBox<>(new String[]{"All categories", "Video"});
                box.setSelectedIndex(1);
                for (boolean dark : new boolean[]{false, true, false}) {
                    DesktopTheme.apply(dark);
                    WorkspaceComboBoxes.style(box);
                    box.setSize(160, 32);
                    box.doLayout();
                    var palette = DesktopTheme.colors();
                    JList<String> list = new JList<>(new String[]{"All categories", "Video"});
                    var row = box.getRenderer().getListCellRendererComponent(list, "Video", 1, true, false);
                    assertEquals(palette.text(), row.getForeground());
                    assertEquals(palette.selected(), row.getBackground());
                    var normal = box.getRenderer().getListCellRendererComponent(list, "Video", 1, false, false);
                    assertEquals(palette.text(), normal.getForeground());
                    assertEquals(palette.surface(), normal.getBackground());
                    var image = new BufferedImage(160, 32, BufferedImage.TYPE_INT_RGB);
                    var graphics = image.createGraphics(); box.paint(graphics); graphics.dispose();
                    boolean found = false;
                    for (int y = 4; y < 28 && !found; y++)
                        for (int x = 8; x < 125; x++)
                            if (image.getRGB(x, y) == palette.text().getRGB()) { found = true; break; }
                    assertTrue(found, "Selected category text must be visible");
                }
            } finally { DesktopTheme.apply(false); }
        });
    }
}
