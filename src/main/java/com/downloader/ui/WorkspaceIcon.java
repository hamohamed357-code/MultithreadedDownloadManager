package com.downloader.ui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** Small resolution-independent symbols used in workspace navigation. */
final class WorkspaceIcon implements Icon {
    enum Kind { BRAND, OVERVIEW, DOWNLOADS, TORRENTS, PACKAGES, HISTORY, COLLECT, DISCOVER, SETTINGS, THEME, QUIT }
    private final Kind kind;
    WorkspaceIcon(Kind kind) { this.kind = kind; }
    @Override public int getIconWidth() { return 20; }
    @Override public int getIconHeight() { return 20; }
    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.translate(x, y);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(kind == Kind.BRAND ? DesktopTheme.colors().accent() : component.getForeground());
        switch (kind) {
            case BRAND -> com.downloader.branding.VeloFetchMark.paint(g, 0, 0, 20);
            case OVERVIEW -> { g.drawRoundRect(2, 2, 7, 7, 2, 2); g.drawRoundRect(11, 2, 7, 7, 2, 2);
                g.drawRoundRect(2, 11, 7, 7, 2, 2); g.drawRoundRect(11, 11, 7, 7, 2, 2); }
            case DOWNLOADS -> { g.drawLine(10, 2, 10, 13); g.drawLine(5, 8, 10, 13);
                g.drawLine(10, 13, 15, 8); g.drawLine(3, 17, 17, 17); }
            case TORRENTS -> { g.drawLine(10, 5, 5, 14); g.drawLine(10, 5, 15, 14);
                g.drawLine(5, 14, 15, 14); g.fillOval(7, 2, 6, 6); g.fillOval(2, 12, 6, 6); g.fillOval(12, 12, 6, 6); }
            case PACKAGES -> { g.drawRoundRect(2, 6, 16, 12, 3, 3); g.drawLine(3, 6, 8, 6);
                g.drawLine(8, 6, 10, 3); g.drawLine(10, 3, 16, 3); g.drawLine(16, 3, 18, 6); }
            case HISTORY -> { g.drawOval(2, 2, 16, 16); g.drawLine(10, 5, 10, 10); g.drawLine(10, 10, 14, 12); }
            case COLLECT -> { g.drawRoundRect(4, 4, 12, 14, 3, 3); g.drawRoundRect(7, 2, 6, 4, 2, 2);
                g.drawLine(7, 10, 13, 10); g.drawLine(7, 13, 12, 13); }
            case DISCOVER -> { g.drawOval(2, 2, 16, 16); g.drawLine(7, 13, 12, 7);
                g.drawLine(12, 7, 11, 12); g.drawLine(11, 12, 7, 13); }
            case SETTINGS -> { g.drawOval(3, 3, 14, 14); g.drawOval(7, 7, 6, 6);
                g.drawLine(10, 1, 10, 4); g.drawLine(10, 16, 10, 19);
                g.drawLine(1, 10, 4, 10); g.drawLine(16, 10, 19, 10); }
            case THEME -> { g.drawOval(2, 2, 16, 16); g.fillArc(2, 2, 16, 16, 90, 180); }
            case QUIT -> { g.drawOval(2, 2, 16, 16); g.drawLine(10, 1, 10, 10); }
        }
        g.dispose();
    }
}
