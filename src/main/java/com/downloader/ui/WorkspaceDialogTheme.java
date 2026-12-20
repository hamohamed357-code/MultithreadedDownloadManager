package com.downloader.ui;

import javax.swing.*;
import javax.swing.plaf.basic.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.text.JTextComponent;
import java.awt.*;

/** Applies the workspace palette to tool dialogs and controls painted by the desktop look and feel. */
final class WorkspaceDialogTheme {
    private WorkspaceDialogTheme() { }

    static void apply(JDialog dialog) {
        style(dialog.getContentPane());
        dialog.getContentPane().setBackground(DesktopTheme.colors().surface());
    }

    static void style(Component component) {
        var p = DesktopTheme.colors();
        if (component instanceof JComboBox<?> box) {
            WorkspaceComboBoxes.style(box);
            if (box.isEditable() && box.getEditor().getEditorComponent() instanceof JTextComponent editor) style(editor);
            return;
        }
        if (component instanceof JSpinner spinner) {
            spinner.setBackground(p.surface()); spinner.setForeground(p.text());
            if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) style(editor.getTextField());
            return;
        }
        if (component instanceof JTable table) {
            table.setBackground(p.surface()); table.setForeground(p.text());
            table.setSelectionBackground(p.selected()); table.setSelectionForeground(p.text());
            table.setGridColor(p.border());
            var header = table.getTableHeader();
            header.setBackground(p.sidebar()); header.setForeground(p.text());
            header.setDefaultRenderer(new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                        boolean focus, int row, int column) {
                    super.getTableCellRendererComponent(t, value, false, false, row, column);
                    setBackground(DesktopTheme.colors().sidebar()); setForeground(DesktopTheme.colors().text());
                    setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 1, DesktopTheme.colors().border()),
                            BorderFactory.createEmptyBorder(5, 8, 5, 8)));
                    setOpaque(true); return this;
                }
            });
            return;
        }
        if (component instanceof JTabbedPane tabs) {
            tabs.setBackground(p.surface()); tabs.setForeground(p.text());
            tabs.setUI(new BasicTabbedPaneUI() {
                @Override protected void installDefaults() {
                    super.installDefaults();
                    var colors = DesktopTheme.colors();
                    highlight = lightHighlight = shadow = darkShadow = colors.border();
                    focus = colors.accent();
                }
                @Override protected void paintTabBackground(Graphics g, int placement, int index, int x, int y, int w, int h, boolean selected) {
                    g.setColor(selected ? DesktopTheme.colors().selected() : DesktopTheme.colors().sidebar());
                    g.fillRect(x, y, w, h);
                }
                @Override protected void paintTabBorder(Graphics g, int placement, int index, int x, int y, int w, int h, boolean selected) {
                    g.setColor(selected ? DesktopTheme.colors().accent() : DesktopTheme.colors().border());
                    g.drawRect(x, y, w - 1, h - 1);
                }
                @Override protected void paintText(Graphics g, int placement, Font font, FontMetrics metrics, int index,
                        String title, Rectangle bounds, boolean selected) {
                    g.setFont(font);
                    g.setColor(tabs.isEnabledAt(index) ? DesktopTheme.colors().text() : DesktopTheme.colors().muted());
                    BasicGraphicsUtils.drawStringUnderlineCharAt(g, title, tabs.getDisplayedMnemonicIndexAt(index),
                            bounds.x, bounds.y + metrics.getAscent());
                }
            });
            for (int i = 0; i < tabs.getTabCount(); i++) style(tabs.getComponentAt(i));
            return;
        }
        if (component instanceof JCheckBox box) {
            box.setUI(new BasicCheckBoxUI());
            Icon icon = new CheckIcon();
            box.setIcon(icon); box.setSelectedIcon(icon); box.setDisabledIcon(icon); box.setDisabledSelectedIcon(icon);
            box.setForeground(p.text()); box.setBackground(p.surface()); box.setOpaque(false); box.setIconTextGap(7);
            return;
        }
        if (component instanceof JRadioButton radio) {
            radio.setForeground(p.text()); radio.setBackground(p.surface()); radio.setOpaque(false);
            return;
        }
        if (component instanceof JMenuItem item) {
            WorkspaceMenus.style(item);
            return;
        }
        if (component instanceof JPopupMenu popup) {
            WorkspaceMenus.styleContents(popup);
            return;
        }
        if (component instanceof JTree tree) {
            tree.setBackground(p.surface()); tree.setForeground(p.text());
            tree.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
            return;
        }
        if (component instanceof JButton button) {
            boolean primary = Color.WHITE.equals(button.getForeground()) && !p.surface().equals(button.getBackground());
            WorkspaceControls.install(button);
            button.setBackground(primary ? new Color(64, 95, 209) : p.surface());
            button.setForeground(primary ? Color.WHITE : p.text());
            button.putClientProperty("workspace.outline", !primary);
            button.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
            return;
        }
        if (component instanceof JTextComponent text) {
            text.setBackground(p.surface()); text.setForeground(p.text()); text.setCaretColor(p.text());
            text.setSelectionColor(p.selected()); text.setSelectedTextColor(p.text()); text.setDisabledTextColor(p.muted());
            text.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(p.border()),
                    BorderFactory.createEmptyBorder(4, 6, 4, 6)));
            return;
        }
        if (component instanceof JList<?> list) {
            list.setBackground(p.surface()); list.setForeground(p.text());
            list.setSelectionBackground(p.selected()); list.setSelectionForeground(p.text());
            return;
        }
        if (component instanceof JScrollPane scroll) {
            scroll.setBackground(p.surface()); scroll.getViewport().setBackground(p.surface());
            scroll.getVerticalScrollBar().setUI(new ThemedScrollBar());
            scroll.getHorizontalScrollBar().setUI(new ThemedScrollBar());
            style(scroll.getViewport().getView());
            return;
        }
        if (component instanceof JLabel label) {
            if (label.getForeground() == null || label.getForeground() instanceof javax.swing.plaf.UIResource)
                label.setForeground(p.text());
            return;
        }
        if (component instanceof JPanel panel && panel.isOpaque()) panel.setBackground(p.surface());
        if (component instanceof Container container)
            for (Component child : container.getComponents()) style(child);
    }

    private static final class CheckIcon implements Icon {
        public int getIconWidth() { return 17; }
        public int getIconHeight() { return 17; }
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            var p = DesktopTheme.colors();
            boolean checked = c instanceof AbstractButton b && b.isSelected();
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(checked ? new Color(64, 95, 209) : p.surface()); g.fillRoundRect(x + 1, y + 1, 15, 15, 4, 4);
            g.setColor(checked ? new Color(64, 95, 209) : p.muted()); g.drawRoundRect(x + 1, y + 1, 15, 15, 4, 4);
            if (checked) {
                g.setColor(Color.WHITE); g.setStroke(new BasicStroke(2));
                g.drawLine(x + 4, y + 8, x + 7, y + 11); g.drawLine(x + 7, y + 11, x + 12, y + 5);
            }
            g.dispose();
        }
    }
    private static final class ThemedScrollBar extends BasicScrollBarUI {
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            g.setColor(DesktopTheme.colors().sidebar()); g.fillRect(r.x, r.y, r.width, r.height);
        }
        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty()) return;
            g.setColor(DesktopTheme.colors().muted()); g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
        }
        @Override protected JButton createDecreaseButton(int orientation) { return arrow(orientation); }
        @Override protected JButton createIncreaseButton(int orientation) { return arrow(orientation); }
        private JButton arrow(int direction) {
            var p = DesktopTheme.colors();
            return new BasicArrowButton(direction, p.sidebar(), p.border(), p.text(), p.sidebar());
        }
    }
}
