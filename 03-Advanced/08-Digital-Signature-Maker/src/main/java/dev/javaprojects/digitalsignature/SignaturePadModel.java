package dev.javaprojects.digitalsignature;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.imageio.ImageIO;

/** Pure Java2D signature model supporting quadratic smoothing, velocity strokes, trim, PNG/SVG, stamp. */
public final class SignaturePadModel {

  /** Timestamped pointer coordinate on the signature canvas. */
  public record StrokePoint(double x, double y, long timestampMs) {}

  /** Single continuous freehand stroke with ink color and nominal width. */
  public record Stroke(List<StrokePoint> points, Color color, double baseWidth) {
    public Stroke {
      points = List.copyOf(points);
      Objects.requireNonNull(color, "color");
    }
  }

  private final List<Stroke> strokes = new ArrayList<>();

  /** Appends a completed freehand stroke cleanly. */
  public void addStroke(Stroke stroke) {
    Objects.requireNonNull(stroke, "stroke");
    if (!stroke.points().isEmpty()) {
      strokes.add(stroke);
    }
  }

  /** Clears all recorded freehand strokes. */
  public void clear() {
    strokes.clear();
  }

  /** Immutable snapshot of current strokes. */
  public List<Stroke> strokes() {
    return List.copyOf(strokes);
  }

  /** Renders all strokes onto an ARGB transparent image with speed-weighted quadratic curves. */
  public BufferedImage renderTransparent(int width, int height) {
    if (width <= 0 || height <= 0) {
      throw new SigToolException(2, "Canvas dimensions must be positive.");
    }
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2 = image.createGraphics();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      for (Stroke stroke : strokes) {
        renderStroke(g2, stroke);
      }
    } finally {
      g2.dispose();
    }
    return image;
  }

  /** Renders a typed signature in italic serif lettering onto a transparent ARGB canvas. */
  public static BufferedImage renderTypedSignature(
      String name, int width, int height, Color inkColor, float fontSize) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(inkColor, "inkColor");
    if (name.isBlank()) {
      throw new SigToolException(2, "Typed signature text cannot be blank.");
    }
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2 = image.createGraphics();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setColor(inkColor);
      Font font = new Font(Font.SERIF, Font.ITALIC | Font.BOLD, Math.round(fontSize));
      g2.setFont(font);
      FontMetrics fm = g2.getFontMetrics();
      int textWidth = fm.stringWidth(name);
      int x = Math.max(8, (width - textWidth) / 2);
      int y = Math.max(fm.getAscent() + 4, (height + fm.getAscent() - fm.getDescent()) / 2);
      g2.drawString(name, x, y);
    } finally {
      g2.dispose();
    }
    return image;
  }

  /** Computes the minimal non-transparent pixel bounding box with optional margin. */
  public static Rectangle computeTightBounds(BufferedImage image, int padding) {
    Objects.requireNonNull(image, "image");
    int w = image.getWidth();
    int h = image.getHeight();
    int minX = w;
    int minY = h;
    int maxX = -1;
    int maxY = -1;

    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int alpha = (image.getRGB(x, y) >>> 24) & 0xFF;
        if (alpha > 0) {
          if (x < minX) {
            minX = x;
          }
          if (y < minY) {
            minY = y;
          }
          if (x > maxX) {
            maxX = x;
          }
          if (y > maxY) {
            maxY = y;
          }
        }
      }
    }
    if (maxX < minX || maxY < minY) {
      return null;
    }
    int left = Math.max(0, minX - padding);
    int top = Math.max(0, minY - padding);
    int right = Math.min(w - 1, maxX + padding);
    int bottom = Math.min(h - 1, maxY + padding);
    return new Rectangle(left, top, right - left + 1, bottom - top + 1);
  }

  /** Crops excess transparent margin from an ARGB signature image cleanly. */
  public static BufferedImage trimTransparent(BufferedImage image, int padding) {
    Rectangle bounds = computeTightBounds(image, Math.max(0, padding));
    if (bounds == null) {
      throw new SigToolException(1, "Signature image contains no drawn ink to trim.");
    }
    BufferedImage trimmed =
        new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2 = trimmed.createGraphics();
    try {
      g2.drawImage(
          image,
          0,
          0,
          bounds.width,
          bounds.height,
          bounds.x,
          bounds.y,
          bounds.x + bounds.width,
          bounds.y + bounds.height,
          null);
    } finally {
      g2.dispose();
    }
    return trimmed;
  }

  /** Exports an ARGB signature image to PNG while preserving transparency. */
  public static void exportPng(BufferedImage image, Path outputFile) {
    Objects.requireNonNull(image, "image");
    Objects.requireNonNull(outputFile, "outputFile");
    try {
      if (outputFile.getParent() != null) {
        Files.createDirectories(outputFile.getParent());
      }
      ImageIO.write(image, "PNG", outputFile.toFile());
    } catch (IOException ex) {
      throw new SigToolException(1, "Failed writing PNG signature: " + outputFile, ex);
    }
  }

  /** Exports smoothed quadratic vector strokes to standalone SVG UTF-8 XML. */
  public void exportSvg(int width, int height, Path outputFile) {
    Objects.requireNonNull(outputFile, "outputFile");
    StringBuilder svg = new StringBuilder();
    svg.append(
        String.format(
            Locale.ROOT,
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" "
                + "viewBox=\"0 0 %d %d\">\n",
            width,
            height,
            width,
            height));
    for (Stroke stroke : strokes) {
      List<StrokePoint> pts = stroke.points();
      if (pts.isEmpty()) {
        continue;
      }
      String hexColor =
          String.format(
              Locale.ROOT,
              "#%02x%02x%02x",
              stroke.color().getRed(),
              stroke.color().getGreen(),
              stroke.color().getBlue());
      StringBuilder pathData = new StringBuilder();
      StrokePoint first = pts.get(0);
      pathData.append(String.format(Locale.ROOT, "M %.2f %.2f", first.x(), first.y()));
      if (pts.size() == 1) {
        pathData.append(String.format(Locale.ROOT, " L %.2f %.2f", first.x() + 0.1, first.y()));
      } else if (pts.size() == 2) {
        StrokePoint second = pts.get(1);
        pathData.append(String.format(Locale.ROOT, " L %.2f %.2f", second.x(), second.y()));
      } else {
        for (int i = 1; i < pts.size() - 1; i++) {
          StrokePoint ctrl = pts.get(i);
          StrokePoint next = pts.get(i + 1);
          double midX = (ctrl.x() + next.x()) / 2.0;
          double midY = (ctrl.y() + next.y()) / 2.0;
          pathData.append(
              String.format(Locale.ROOT, " Q %.2f %.2f %.2f %.2f", ctrl.x(), ctrl.y(), midX, midY));
        }
        StrokePoint last = pts.get(pts.size() - 1);
        pathData.append(String.format(Locale.ROOT, " L %.2f %.2f", last.x(), last.y()));
      }
      svg.append(
          String.format(
              Locale.ROOT,
              "  <path d=\"%s\" fill=\"none\" stroke=\"%s\" stroke-width=\"%.2f\" "
                  + "stroke-linecap=\"round\" stroke-linejoin=\"round\"/>\n",
              pathData,
              hexColor,
              stroke.baseWidth()));
    }
    svg.append("</svg>\n");
    try {
      if (outputFile.getParent() != null) {
        Files.createDirectories(outputFile.getParent());
      }
      Files.writeString(outputFile, svg.toString(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new SigToolException(1, "Failed exporting SVG signature: " + outputFile, ex);
    }
  }

  /** Composites a transparent trimmed signature cleanly onto a copy of {@code baseImage}. */
  public static BufferedImage stampSignature(
      BufferedImage baseImage,
      BufferedImage signature,
      double normalizedX,
      double normalizedY,
      double widthFraction) {
    Objects.requireNonNull(baseImage, "baseImage");
    Objects.requireNonNull(signature, "signature");
    int bw = baseImage.getWidth();
    int bh = baseImage.getHeight();
    BufferedImage result = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2 = result.createGraphics();
    try {
      g2.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.drawImage(baseImage, 0, 0, null);
      int targetW = Math.max(16, (int) Math.round(bw * Math.max(0.05, Math.min(0.9, widthFraction))));
      double ratio = (double) signature.getHeight() / Math.max(1, signature.getWidth());
      int targetH = Math.max(8, (int) Math.round(targetW * ratio));
      int x = Math.max(0, Math.min(bw - targetW, (int) Math.round(bw * normalizedX)));
      int y = Math.max(0, Math.min(bh - targetH, (int) Math.round(bh * normalizedY)));
      g2.drawImage(signature, x, y, targetW, targetH, null);
    } finally {
      g2.dispose();
    }
    return result;
  }

  private static void renderStroke(Graphics2D g2, Stroke stroke) {
    List<StrokePoint> pts = stroke.points();
    g2.setColor(stroke.color());
    if (pts.size() == 1) {
      StrokePoint p = pts.get(0);
      double r = stroke.baseWidth();
      g2.setStroke(
          new BasicStroke((float) r, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.drawLine((int) Math.round(p.x()), (int) Math.round(p.y()),
          (int) Math.round(p.x()), (int) Math.round(p.y()));
      return;
    }
    for (int i = 1; i < pts.size(); i++) {
      StrokePoint prev = pts.get(i - 1);
      StrokePoint curr = pts.get(i);
      double dist = Math.hypot(curr.x() - prev.x(), curr.y() - prev.y());
      long dt = Math.max(1L, curr.timestampMs() - prev.timestampMs());
      double speed = dist / dt;
      double factor = Math.max(0.55, Math.min(1.35, 1.35 - speed * 0.25));
      float strokeWidth = (float) Math.max(1.0, stroke.baseWidth() * factor);
      g2.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

      if (i == 1 || i + 1 >= pts.size()) {
        Path2D.Double seg = new Path2D.Double();
        seg.moveTo(prev.x(), prev.y());
        seg.lineTo(curr.x(), curr.y());
        g2.draw(seg);
      } else {
        StrokePoint next = pts.get(i + 1);
        double mid1X = (prev.x() + curr.x()) / 2.0;
        double mid1Y = (prev.y() + curr.y()) / 2.0;
        double mid2X = (curr.x() + next.x()) / 2.0;
        double mid2Y = (curr.y() + next.y()) / 2.0;
        Path2D.Double quad = new Path2D.Double();
        quad.moveTo(mid1X, mid1Y);
        quad.quadTo(curr.x(), curr.y(), mid2X, mid2Y);
        g2.draw(quad);
      }
    }
  }
}
