package com.downloader.ui;

import javax.swing.*;
import javax.swing.plaf.basic.BasicComboBoxUI;
import java.awt.*;

/** Keeps combo box values and popup rows readable across theme changes. */
final class WorkspaceComboBoxes {
    private WorkspaceComboBoxes() { }

    static <T> void style(JComboBox<T> box) {
        var p = DesktopTheme.colors();
        box.setUI(new BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton arrow = new JButton() {
                    @Override protected void paintComponent(Graphics graphics) {
                        Graphics2D g = (Graphics2D) graphics.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(DesktopTheme.colors().text());
                        int x = getWidth() / 2, y = getHeight() / 2;
                        g.fillPolygon(new int[]{x - 4, x + 4, x}, new int[]{y - 2, y - 2, y + 3}, 3);
                        g.dispose();
                    }
                };
                arrow.setBorder(BorderFactory.createEmptyBorder());
                arrow.setContentAreaFilled(false);
                arrow.setFocusable(false);
                arrow.setPreferredSize(new Dimension(26, 26));
                return arrow;
            }
            @Override public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
                @SuppressWarnings("unchecked")
                ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) comboBox.getRenderer();
                Component value = renderer.getListCellRendererComponent(listBox, comboBox.getSelectedItem(), -1, false, false);
                value.setForeground(DesktopTheme.colors().text());
                value.setBackground(DesktopTheme.colors().surface());
                currentValuePane.paintComponent(g, value, comboBox, bounds.x, bounds.y, bounds.width, bounds.height, true);
            }
        });
        box.setBackground(p.surface());
        box.setForeground(p.text());
        box.setBorder(BorderFactory.createLineBorder(p.border()));
        box.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                var colors = DesktopTheme.colors();
                setForeground(colors.text());
                setBackground(selected && index >= 0 ? colors.selected() : colors.surface());
                setBorder(BorderFactory.createEmptyBorder(6, 9, 6, 9));
                setOpaque(true);
                return this;
            }
        });
        box.setOpaque(true);
    }
}
