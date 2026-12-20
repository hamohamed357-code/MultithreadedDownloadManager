package com.downloader.branding;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;

/** Scalable desktop mark. Geometry matches assets/velofetch-icon.svg. */
public final class VeloFetchMark {
    private VeloFetchMark() {}
    private static Color color(int rgb) { return new Color(rgb); }
    private static Shape polygon(double... points) {
        Path2D p = new Path2D.Double();
        p.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
        p.closePath();
        return p;
    }
    public static void paint(Graphics2D graphics, int x, int y, int size) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.translate(x, y); g.scale(size / 128.0, size / 128.0);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(12, 8, color(0x14213f), 116, 124, color(0x25466d)));
        g.fill(new RoundRectangle2D.Double(5, 5, 118, 118, 30, 30));
        g.setPaint(new GradientPaint(25, 34, color(0x6494ff), 70, 100, color(0x3865e8)));
        g.fill(polygon(26, 35, 43, 35, 65, 79, 56, 98));
        g.setPaint(new GradientPaint(85, 35, color(0x55e2d1), 58, 99, color(0x16afbd)));
        g.fill(polygon(85, 35, 102, 35, 69, 98, 56, 98, 65, 79));
        g.setColor(color(0xd8f7ff));
        g.fill(polygon(58, 23, 70, 23, 70, 39, 77, 39, 64, 53, 51, 39, 58, 39));
        g.dispose();
    }
    public static BufferedImage image(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics(); paint(g, 0, 0, size); g.dispose();
        return image;
    }
    public static List<Image> windowIcons() {
        return List.of(image(16), image(32), image(48), image(64), image(128), image(256));
    }
}
