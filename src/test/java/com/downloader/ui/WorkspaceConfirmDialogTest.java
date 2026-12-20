package com.downloader.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceConfirmDialogTest {
    @Test void messageOkHasContrastingBackgroundAndText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (boolean dark : new boolean[]{true, false, true}) {
                    DesktopTheme.apply(dark);
                    var message = WorkspaceConfirmDialog.message("Select one or more downloads first.");
                    JButton ok = message.primary();
                    assertEquals("OK", ok.getText());
                    assertEquals(1, message.pane().getOptions().length);
                    ok.setSize(100, 36);
                    for (boolean hover : new boolean[]{false, true}) {
                        ok.getModel().setRollover(hover);
                        assertTextColor(ok, Color.WHITE);
                        var image = new BufferedImage(100, 36, BufferedImage.TYPE_INT_RGB);
                        var g = image.createGraphics(); ok.paint(g); g.dispose();
                        assertNotEquals(Color.WHITE.getRGB(), image.getRGB(50, 5));
                    }
                    ok.doClick();
                    assertEquals(JOptionPane.OK_OPTION, message.pane().getValue());
                }
            } finally { DesktopTheme.apply(false); }
        });
    }

    @Test void messageDialogShowsWorkingDefaultButton() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DesktopTheme.apply(true);
            var clicked = new java.util.concurrent.atomic.AtomicBoolean();
            var timer = new Timer(100, null);
            timer.addActionListener(e -> {
                for (var window : java.awt.Window.getWindows()) {
                    if (window instanceof JDialog dialog && dialog.isShowing() && "Bulk actions".equals(dialog.getTitle())) {
                        JButton button = dialog.getRootPane().getDefaultButton();
                        if (button != null) { clicked.set(true); button.doClick(); }
                        else dialog.dispose();
                        timer.stop();
                    }
                }
            });
            timer.start();
            try {
                WorkspaceConfirmDialog.showMessage(null, "Select one or more downloads first.", "Bulk actions");
                assertTrue(clicked.get());
            } finally { timer.stop(); DesktopTheme.apply(false); }
        });
    }

    @Test void confirmationButtonsAreReadableAndWorkInBothThemes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (boolean dark : new boolean[]{false, true, false}) {
                    DesktopTheme.apply(dark);
                    for (int type : new int[]{JOptionPane.OK_CANCEL_OPTION, JOptionPane.YES_NO_OPTION}) {
                        var confirmation = WorkspaceConfirmDialog.create(new JPanel(), type);
                        JButton primary = confirmation.primary();
                        JButton secondary = (JButton) confirmation.pane().getOptions()[1];
                        primary.setSize(100, 36); secondary.setSize(100, 36);
                        for (boolean hover : new boolean[]{false, true}) {
                            primary.getModel().setRollover(hover); secondary.getModel().setRollover(hover);
                            assertTextColor(primary, Color.WHITE);
                            assertTextColor(secondary, DesktopTheme.colors().text());
                        }
                        primary.doClick();
                        assertEquals(JOptionPane.OK_OPTION, confirmation.pane().getValue());
                        secondary.doClick();
                        assertEquals(type == JOptionPane.YES_NO_OPTION ? JOptionPane.NO_OPTION : JOptionPane.CANCEL_OPTION,
                                confirmation.pane().getValue());
                    }
                }
            } finally { DesktopTheme.apply(false); }
        });
    }
    private static void assertTextColor(JButton button, Color expected) {
        var image = new BufferedImage(100, 36, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); button.paint(g); g.dispose();
        boolean found = false;
        for (int y = 8; y < 28 && !found; y++)
            for (int x = 20; x < 80; x++)
                if (image.getRGB(x, y) == expected.getRGB()) { found = true; break; }
        assertTrue(found, "Button label must have the expected foreground");
    }
}
