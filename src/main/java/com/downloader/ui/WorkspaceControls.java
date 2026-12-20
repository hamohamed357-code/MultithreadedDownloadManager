package com.downloader.ui;

import javax.swing.AbstractButton;
import javax.swing.JToggleButton;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicToggleButtonUI;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** Consistent button surfaces across desktop look-and-feels. */
final class WorkspaceControls {
    private WorkspaceControls() { }

    static void install(AbstractButton button) {
        if (button instanceof JToggleButton) {
            button.setUI(new BasicToggleButtonUI() {
                @Override public void update(Graphics g, javax.swing.JComponent c) {
                    surface(g, (AbstractButton) c);
                    paint(g, c);
                }
                @Override protected void paintText(Graphics g, AbstractButton b, java.awt.Rectangle r, String text) {
                    if (isOutlined(b) || isPrimary(b)) themedText(g, b, r, text);
                    else if (b.isEnabled()) super.paintText(g, b, r, text);
                    else disabledText(g, b, r, text);
                }
            });
        } else {
            button.setUI(new BasicButtonUI() {
                @Override public void update(Graphics g, javax.swing.JComponent c) {
                    surface(g, (AbstractButton) c);
                    paint(g, c);
                }
                @Override protected void paintText(Graphics g, AbstractButton b, java.awt.Rectangle r, String text) {
                    if (isOutlined(b) || isPrimary(b)) themedText(g, b, r, text);
                    else if (b.isEnabled()) super.paintText(g, b, r, text);
                    else disabledText(g, b, r, text);
                }
            });
        }
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBorderPainted(false);
        button.setRolloverEnabled(true);
    }

    private static boolean isOutlined(AbstractButton button) {
        return Boolean.TRUE.equals(button.getClientProperty("workspace.outline"));
    }

    private static boolean isPrimary(AbstractButton button) {
        return Boolean.TRUE.equals(button.getClientProperty("workspace.primary"));
    }

    private static void themedText(Graphics g, AbstractButton button, java.awt.Rectangle r, String text) {
        var palette = DesktopTheme.colors();
        g.setFont(button.getFont());
        g.setColor(isPrimary(button) ? Color.WHITE : button.isEnabled() ? palette.text() : palette.muted());
        javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(g, text,
                button.getDisplayedMnemonicIndex(), r.x, r.y + g.getFontMetrics().getAscent());
    }

    private static void disabledText(Graphics g, AbstractButton button, java.awt.Rectangle r, String text) {
        g.setFont(button.getFont());
        g.setColor(DesktopTheme.colors().muted());
        g.drawString(text, r.x, r.y + g.getFontMetrics().getAscent());
    }

    private static void surface(Graphics graphics, AbstractButton button) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color base = isOutlined(button) ? DesktopTheme.colors().surface() : button.getBackground();
        if (!button.isEnabled()) base = blend(base, DesktopTheme.colors().canvas(), 0.45);
        else if (button.getModel().isPressed() || button.getModel().isRollover())
            base = blend(base, DesktopTheme.colors().accent(), 0.16);
        g.setColor(base);
        g.fillRoundRect(0, 0, button.getWidth(), button.getHeight(), 10, 10);
        if (Boolean.TRUE.equals(button.getClientProperty("workspace.outline"))) {
            g.setColor(DesktopTheme.colors().border());
            g.drawRoundRect(0, 0, button.getWidth() - 1, button.getHeight() - 1, 10, 10);
        }
        if (button.hasFocus() && button.isFocusPainted()) {
            g.setColor(DesktopTheme.colors().accent());
            g.drawRoundRect(1, 1, button.getWidth() - 3, button.getHeight() - 3, 9, 9);
        }
        g.dispose();
    }

    private static Color blend(Color a, Color b, double amount) {
        return new Color((int) (a.getRed() * (1 - amount) + b.getRed() * amount),
                (int) (a.getGreen() * (1 - amount) + b.getGreen() * amount),
                (int) (a.getBlue() * (1 - amount) + b.getBlue() * amount));
    }
}
