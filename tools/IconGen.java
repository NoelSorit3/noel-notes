import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Gera ícones legados PNG (mipmaps) do Noel Notes sem dependências externas. */
public class IconGen {
    static void draw(int size, File out) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        float s = size / 108f;
        g.scale(s, s);

        // fundo arredondado com gradiente
        RoundRectangle2D bg = new RoundRectangle2D.Float(0, 0, 108, 108, 30, 30);
        g.setPaint(new LinearGradientPaint(0, 0, 108, 108,
                new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(0x0D1428), new Color(0x0A0D1A), new Color(0x1E1242)}));
        g.fill(bg);

        // brilho ciano difuso
        g.setPaint(new RadialGradientPaint(new Point2D.Float(30, 24), 62,
                new float[]{0f, 1f},
                new Color[]{new Color(70, 217, 255, 70), new Color(70, 217, 255, 0)}));
        g.fill(bg);

        // aro interno
        g.setStroke(new BasicStroke(1.4f));
        g.setColor(new Color(255, 255, 255, 16));
        g.draw(new Ellipse2D.Float(12, 12, 84, 84));

        // monograma N com gradiente
        g.setStroke(new BasicStroke(7.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setPaint(new LinearGradientPaint(34, 80, 74, 28,
                new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(0x41D4FF), new Color(0x9B7BFF), new Color(0xFF6FB5)}));
        Path2D n = new Path2D.Float();
        n.moveTo(34, 76);
        n.lineTo(34, 34);
        n.lineTo(74, 72);
        n.lineTo(74, 32);
        g.draw(n);

        // sublinhado e ponto
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0x46, 0xD9, 0xFF, 150));
        g.draw(new Line2D.Float(45, 86, 63, 86));

        g.setPaint(new RadialGradientPaint(new Point2D.Float(80, 29), 9,
                new float[]{0f, 1f},
                new Color[]{new Color(255, 111, 181, 90), new Color(255, 111, 181, 0)}));
        g.fill(new Ellipse2D.Float(71, 20, 18, 18));
        g.setColor(new Color(0xFF6FB5));
        g.fill(new Ellipse2D.Float(76.6f, 25.6f, 6.8f, 6.8f));

        g.dispose();
        out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
    }

    public static void main(String[] args) throws Exception {
        File res = new File(args[0]);
        int[] sizes = {48, 72, 96, 144, 192};
        String[] dirs = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        for (int i = 0; i < sizes.length; i++) {
            draw(sizes[i], new File(res, "mipmap-" + dirs[i] + "/ic_launcher.png"));
            draw(sizes[i], new File(res, "mipmap-" + dirs[i] + "/ic_launcher_round.png"));
        }
        System.out.println("icons ok");
    }
}
