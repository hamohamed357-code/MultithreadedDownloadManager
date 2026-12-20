package com.downloader.ui;

import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.ArrayDeque;

/** A bounded, one-second history of aggregate download speed. */
final class SpeedHistoryPanel extends JPanel {
    private final ArrayDeque<Double> samples = new ArrayDeque<>();
    private long lastSample;

    SpeedHistoryPanel() {
        setOpaque(false);
        setPreferredSize(new Dimension(120, 28));
        setMinimumSize(new Dimension(40, 28));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        getAccessibleContext().setAccessibleName("Recent download speed");
    }

    void sample(double speed, long now) {
        if (lastSample != 0 && now - lastSample < 1_000_000_000L) return;
        lastSample = now;
        if (samples.size() == 60) samples.removeFirst();
        samples.addLast(Math.max(0, speed));
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        double max = samples.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        int bottom = Math.max(1, getHeight() - 3);
        g.setColor(DesktopTheme.colors().border());
        g.drawLine(0, bottom, getWidth(), bottom);
        if (max > 0 && samples.size() > 1) {
            Path2D line = new Path2D.Double();
            int i = 0;
            for (double value : samples) {
                double x = getWidth() * (60 - samples.size() + i++) / 59.0;
                double y = bottom - value / max * Math.max(1, bottom - 3);
                if (i == 1) line.moveTo(x, y); else line.lineTo(x, y);
            }
            g.setColor(DesktopTheme.colors().accent());
            g.draw(line);
        }
        g.dispose();
    }
}
