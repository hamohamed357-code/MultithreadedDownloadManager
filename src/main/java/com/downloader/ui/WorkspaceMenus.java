package com.downloader.ui;

import javax.swing.BorderFactory;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicSeparatorUI;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicMenuItemUI;
import java.awt.Graphics;
import java.awt.Rectangle;

/** Theme-aware popup menus with readable text in every interaction state. */
final class WorkspaceMenus {
    private WorkspaceMenus() { }

    static void style(JPopupMenu menu) {
        var palette = DesktopTheme.colors();
        menu.setBackground(palette.surface());
        menu.setForeground(palette.text());
        menu.setOpaque(true);
        menu.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border()),
                BorderFactory.createEmptyBorder(4, 4, 4, 4)));
    }

    static void style(JMenuItem item) {
        var palette = DesktopTheme.colors();
        item.setUI(new BasicMenuItemUI() {
            @Override protected void paintBackground(Graphics g, JMenuItem menuItem, java.awt.Color ignored) {
                var p = DesktopTheme.colors();
                g.setColor(menuItem.isEnabled() && (menuItem.getModel().isArmed() || menuItem.getModel().isSelected())
                        ? p.selected() : p.surface());
                g.fillRect(0, 0, menuItem.getWidth(), menuItem.getHeight());
            }

            @Override protected void paintText(Graphics g, JMenuItem menuItem, Rectangle textRect, String text) {
                var p = DesktopTheme.colors();
                g.setColor(menuItem.isEnabled() ? p.text() : p.muted());
                g.setFont(menuItem.getFont());
                var metrics = SwingUtilities.computeStringWidth(g.getFontMetrics(), text);
                if (metrics > 0) BasicGraphicsUtils.drawStringUnderlineCharAt(g, text,
                        menuItem.getDisplayedMnemonicIndex(), textRect.x,
                        textRect.y + g.getFontMetrics().getAscent());
            }
        });
        item.setBackground(palette.surface());
        item.setForeground(palette.text());
        item.setOpaque(true);
        item.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 10));
    }

    static void styleContents(JPopupMenu menu) {
        style(menu);
        for (var component : menu.getComponents()) {
            if (component instanceof JMenuItem item) style(item);
            else if (component instanceof JSeparator separator) {
                separator.setUI(new BasicSeparatorUI() {
                    @Override public void paint(Graphics g, JComponent c) {
                        g.setColor(DesktopTheme.colors().surface());
                        g.fillRect(0, 0, c.getWidth(), c.getHeight());
                        g.setColor(DesktopTheme.colors().border());
                        g.drawLine(8, c.getHeight() / 2, c.getWidth() - 8, c.getHeight() / 2);
                    }
                });
                separator.setPreferredSize(new java.awt.Dimension(1, 9));
            }
        }
    }
}
