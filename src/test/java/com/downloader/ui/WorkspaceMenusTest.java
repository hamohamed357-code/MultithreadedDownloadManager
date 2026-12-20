package com.downloader.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceMenusTest {
    @Test void menuTextRemainsVisibleInBothThemes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (boolean dark : new boolean[]{false, true}) {
                    DesktopTheme.apply(dark);
                    JPopupMenu menu = new JPopupMenu();
                    WorkspaceMenus.style(menu);
                    JMenuItem item = new JMenuItem("Priority / Schedule");
                    WorkspaceMenus.style(item);
                    item.setSize(220, 36);
                    menu.add(item);
                    for (boolean armed : new boolean[]{false, true}) {
                        item.getModel().setArmed(armed);
                        assertPaintedColor(item, DesktopTheme.colors().text());
                    }
                    item.getModel().setArmed(false);
                    item.setEnabled(false);
                    assertPaintedColor(item, DesktopTheme.colors().muted());
                }
            } finally { DesktopTheme.apply(false); }
        });
    }

    private static void assertPaintedColor(JMenuItem item, Color expected) {
        var image = new BufferedImage(220, 36, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        item.paint(graphics);
        graphics.dispose();
        int rgb = expected.getRGB();
        boolean found = false;
        for (int y = 0; y < 36 && !found; y++)
            for (int x = 10; x < 210; x++)
                if (image.getRGB(x, y) == rgb) { found = true; break; }
        assertTrue(found, "Menu text should use the theme foreground");
    }
}
