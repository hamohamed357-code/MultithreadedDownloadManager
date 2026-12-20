package com.downloader.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceDialogThemeTest {
    @Test void toolControlsUseReadableColorsAcrossThemes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (boolean dark : new boolean[]{false, true, false}) {
                    DesktopTheme.apply(dark);
                    var p = DesktopTheme.colors();
                    JPanel root = new JPanel();
                    JComboBox<String> combo = new JComboBox<>(new String[]{"Category"});
                    JCheckBox check = new JCheckBox("Enabled", true);
                    JTextField field = new JTextField("Text");
                    JTable table = new JTable(new Object[][]{{"File"}}, new Object[]{"Name"});
                    JTabbedPane tabs = new JTabbedPane();
                    tabs.addTab("Files", new JScrollPane(table));
                    tabs.addTab("Peers", new JPanel());
                    JButton button = new JButton("Cancel");
                    root.add(combo); root.add(check); root.add(field); root.add(tabs); root.add(button);
                    WorkspaceDialogTheme.style(root);
                    assertEquals(p.text(), combo.getForeground());
                    assertEquals(p.text(), check.getForeground());
                    assertEquals(p.text(), field.getCaretColor());
                    assertEquals(p.selected(), table.getSelectionBackground());
                    assertEquals(p.border(), table.getGridColor());
                    assertEquals(p.text(), button.getForeground());
                    assertEquals(p.surface(), tabs.getBackground());
                    tabs.setSize(240, 130); tabs.doLayout();
                    var image = new BufferedImage(240, 130, BufferedImage.TYPE_INT_RGB);
                    var graphics = image.createGraphics(); tabs.paint(graphics); graphics.dispose();
                    boolean found = false;
                    for (int y = 0; y < 30 && !found; y++)
                        for (int x = 0; x < 220; x++)
                            if (image.getRGB(x, y) == p.text().getRGB()) { found = true; break; }
                    assertTrue(found, "Tab labels should use the theme foreground");
                }
            } finally { DesktopTheme.apply(false); }
        });
    }
}
