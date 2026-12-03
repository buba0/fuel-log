package fuellog;

import javax.swing.ImageIcon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Application icon drawn in code (a fuel pump on an orange tile), so no image files are needed. */
public final class Icons {
    private Icons() {
    }

    public static List<Image> appIcons() {
        List<Image> list = new ArrayList<>();
        for (int size : new int[] {16, 24, 32, 48, 64, 128, 256}) list.add(render(size));
        return list;
    }

    public static ImageIcon appIcon(int size) {
        return new ImageIcon(render(size));
    }

    public static BufferedImage render(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double s = size / 64.0;
        g.scale(s, s);
        g.setPaint(new GradientPaint(0, 0, new Color(0xFF9A3C), 0, 64, new Color(0xE0600A)));
        g.fill(new RoundRectangle2D.Double(2, 2, 60, 60, 16, 16));

        g.setColor(Color.WHITE);
        // Pump body with a window
        Path2D body = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        body.append(new RoundRectangle2D.Double(15, 13, 22, 38, 5, 5), false);
        body.append(new RoundRectangle2D.Double(19, 17, 14, 11, 2, 2), false);
        g.fill(body);
        g.fill(new RoundRectangle2D.Double(12, 49, 28, 5, 2, 2));
        // Hose and nozzle
        g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D hose = new Path2D.Double();
        hose.moveTo(37, 22);
        hose.lineTo(43, 22);
        hose.lineTo(47, 27);
        hose.lineTo(47, 42);
        hose.quadTo(47, 46, 44, 46);
        hose.quadTo(41, 46, 41, 42);
        hose.lineTo(41, 34);
        g.draw(hose);
        g.fill(new RoundRectangle2D.Double(44, 16, 6, 10, 2, 2));
        g.dispose();
        return img;
    }
}
