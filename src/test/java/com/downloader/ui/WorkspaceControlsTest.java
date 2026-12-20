package com.downloader.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceControlsTest {
    @Test void bulkButtonAndPopupRemainReadableAfterThemeSwitches() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                DesktopTheme.apply(false);
                JButton button = new JButton("Bulk actions");
                WorkspaceControls.install(button);
                button.putClientProperty("workspace.outline", true);
                button.setBackground(DesktopTheme.colors().surface());
                button.setForeground(DesktopTheme.colors().text());
                button.setSize(130, 36);
                JPopupMenu popup = new JPopupMenu();
                JMenuItem item = new JMenuItem("Pause selected");
                popup.add(item); popup.addSeparator();
                WorkspaceMenus.styleContents(popup);
                item.setSize(180, 36);
                for (boolean dark : new boolean[]{false, true, false, true}) {
                    DesktopTheme.apply(dark);
                    for (boolean rollover : new boolean[]{false, true}) {
                        button.getModel().setRollover(rollover);
                        assertPaints(button, DesktopTheme.colors().text());
                        item.getModel().setArmed(rollover);
                        assertPaints(item, DesktopTheme.colors().text());
                    }
                    button.setEnabled(false); item.setEnabled(false);
                    assertPaints(button, DesktopTheme.colors().muted());
                    assertPaints(item, DesktopTheme.colors().muted());
                    button.setEnabled(true); item.setEnabled(true);
                }
            } finally { DesktopTheme.apply(false); }
        });
    }

    private static void assertPaints(JComponent component, Color color) {
        var image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        component.paint(g); g.dispose();
        boolean found = false;
        for (int y = 5; y < image.getHeight() - 5 && !found; y++)
            for (int x = 10; x < image.getWidth() - 10; x++)
                if (image.getRGB(x, y) == color.getRGB()) { found = true; break; }
        assertTrue(found, "Text must use the current theme color");
    }
}
