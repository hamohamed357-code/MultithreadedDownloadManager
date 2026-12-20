package com.downloader.ui;

import javax.swing.JPanel;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;

/** A softly outlined surface for workspace content. */
final class SurfaceCard extends JPanel {
    SurfaceCard() { setOpaque(false); }
    SurfaceCard(LayoutManager layout) { super(layout); setOpaque(false); }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(DesktopTheme.colors().surface());
        g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
        g.setColor(DesktopTheme.colors().border());
        g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
        g.dispose();
        super.paintComponent(graphics);
    }
}
