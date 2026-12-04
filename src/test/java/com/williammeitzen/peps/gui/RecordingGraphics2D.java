package com.williammeitzen.peps.gui;

import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.RenderingHints.Key;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Delegating Graphics2D that remembers every drawString so a test can check
 * where text lands. The clip is hidden so the code under test never culls.
 */
final class RecordingGraphics2D extends Graphics2D {

	static final class Text {
		final String text;
		final Font font;
		final int x;
		final int y;
		final int width;
		final int ascent;
		final int descent;
		final boolean fromWorkerText;

		Text(String text, Font font, int x, int y, FontMetrics fm, boolean fromWorkerText) {
			this.text = text;
			this.font = font;
			this.x = x;
			this.y = y;
			this.width = fm.stringWidth(text);
			this.ascent = fm.getAscent();
			this.descent = fm.getDescent();
			this.fromWorkerText = fromWorkerText;
		}
	}

	private final Graphics2D delegate;
	private final List<Text> texts;

	RecordingGraphics2D(Graphics2D delegate, List<Text> texts) {
		this.delegate = delegate;
		this.texts = texts;
	}

	static RecordingGraphics2D over(BufferedImage image, List<Text> sink) {
		return new RecordingGraphics2D(image.createGraphics(), sink);
	}

	private void record(String text, int x, int y) {
		if (text == null || text.isEmpty()) {
			return;
		}
		boolean worker = false;
		for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
			if (frame.getMethodName().equals("drawWorkerText")) {
				worker = true;
				break;
			}
		}
		Font font = delegate.getFont();
		texts.add(new Text(text, font, x, y, delegate.getFontMetrics(font), worker));
	}

	private static String plain(AttributedCharacterIterator iterator) {
		StringBuilder sb = new StringBuilder();
		for (char c = iterator.first(); c != java.text.CharacterIterator.DONE; c = iterator.next()) {
			sb.append(c);
		}
		iterator.first();
		return sb.toString();
	}

	@Override public void drawString(String str, int x, int y) { record(str, x, y); delegate.drawString(str, x, y); }
	@Override public void drawString(String str, float x, float y) { record(str, Math.round(x), Math.round(y)); delegate.drawString(str, x, y); }
	@Override public void drawString(AttributedCharacterIterator it, int x, int y) { record(plain(it), x, y); delegate.drawString(it, x, y); }
	@Override public void drawString(AttributedCharacterIterator it, float x, float y) { record(plain(it), Math.round(x), Math.round(y)); delegate.drawString(it, x, y); }

	@Override public Rectangle getClipBounds() { return null; }
	@Override public Shape getClip() { return null; }
	@Override public Graphics create() { return new RecordingGraphics2D((Graphics2D) delegate.create(), texts); }
	@Override public void dispose() { delegate.dispose(); }

	@Override public void draw(Shape s) { delegate.draw(s); }
	@Override public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) { return delegate.drawImage(img, xform, obs); }
	@Override public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) { delegate.drawImage(img, op, x, y); }
	@Override public void drawRenderedImage(RenderedImage img, AffineTransform xform) { delegate.drawRenderedImage(img, xform); }
	@Override public void drawRenderableImage(RenderableImage img, AffineTransform xform) { delegate.drawRenderableImage(img, xform); }
	@Override public void drawGlyphVector(GlyphVector g, float x, float y) { delegate.drawGlyphVector(g, x, y); }
	@Override public void fill(Shape s) { delegate.fill(s); }
	@Override public boolean hit(Rectangle rect, Shape s, boolean onStroke) { return delegate.hit(rect, s, onStroke); }
	@Override public GraphicsConfiguration getDeviceConfiguration() { return delegate.getDeviceConfiguration(); }
	@Override public void setComposite(Composite comp) { delegate.setComposite(comp); }
	@Override public void setPaint(Paint paint) { delegate.setPaint(paint); }
	@Override public void setStroke(Stroke s) { delegate.setStroke(s); }
	@Override public void setRenderingHint(Key hintKey, Object hintValue) { delegate.setRenderingHint(hintKey, hintValue); }
	@Override public Object getRenderingHint(Key hintKey) { return delegate.getRenderingHint(hintKey); }
	@Override public void setRenderingHints(Map<?, ?> hints) { delegate.setRenderingHints(hints); }
	@Override public void addRenderingHints(Map<?, ?> hints) { delegate.addRenderingHints(hints); }
	@Override public RenderingHints getRenderingHints() { return delegate.getRenderingHints(); }
	@Override public void translate(int x, int y) { delegate.translate(x, y); }
	@Override public void translate(double tx, double ty) { delegate.translate(tx, ty); }
	@Override public void rotate(double theta) { delegate.rotate(theta); }
	@Override public void rotate(double theta, double x, double y) { delegate.rotate(theta, x, y); }
	@Override public void scale(double sx, double sy) { delegate.scale(sx, sy); }
	@Override public void shear(double shx, double shy) { delegate.shear(shx, shy); }
	@Override public void transform(AffineTransform Tx) { delegate.transform(Tx); }
	@Override public void setTransform(AffineTransform Tx) { delegate.setTransform(Tx); }
	@Override public AffineTransform getTransform() { return delegate.getTransform(); }
	@Override public Paint getPaint() { return delegate.getPaint(); }
	@Override public Composite getComposite() { return delegate.getComposite(); }
	@Override public void setBackground(Color color) { delegate.setBackground(color); }
	@Override public Color getBackground() { return delegate.getBackground(); }
	@Override public Stroke getStroke() { return delegate.getStroke(); }
	@Override public void clip(Shape s) { delegate.clip(s); }
	@Override public FontRenderContext getFontRenderContext() { return delegate.getFontRenderContext(); }
	@Override public Color getColor() { return delegate.getColor(); }
	@Override public void setColor(Color c) { delegate.setColor(c); }
	@Override public void setPaintMode() { delegate.setPaintMode(); }
	@Override public void setXORMode(Color c1) { delegate.setXORMode(c1); }
	@Override public Font getFont() { return delegate.getFont(); }
	@Override public void setFont(Font font) { delegate.setFont(font); }
	@Override public FontMetrics getFontMetrics(Font f) { return delegate.getFontMetrics(f); }
	@Override public void clipRect(int x, int y, int width, int height) { delegate.clipRect(x, y, width, height); }
	@Override public void setClip(int x, int y, int width, int height) { delegate.setClip(x, y, width, height); }
	@Override public void setClip(Shape clip) { delegate.setClip(clip); }
	@Override public void copyArea(int x, int y, int width, int height, int dx, int dy) { delegate.copyArea(x, y, width, height, dx, dy); }
	@Override public void drawLine(int x1, int y1, int x2, int y2) { delegate.drawLine(x1, y1, x2, y2); }
	@Override public void fillRect(int x, int y, int width, int height) { delegate.fillRect(x, y, width, height); }
	@Override public void clearRect(int x, int y, int width, int height) { delegate.clearRect(x, y, width, height); }
	@Override public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) { delegate.drawRoundRect(x, y, width, height, arcWidth, arcHeight); }
	@Override public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) { delegate.fillRoundRect(x, y, width, height, arcWidth, arcHeight); }
	@Override public void drawOval(int x, int y, int width, int height) { delegate.drawOval(x, y, width, height); }
	@Override public void fillOval(int x, int y, int width, int height) { delegate.fillOval(x, y, width, height); }
	@Override public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) { delegate.drawArc(x, y, width, height, startAngle, arcAngle); }
	@Override public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) { delegate.fillArc(x, y, width, height, startAngle, arcAngle); }
	@Override public void drawPolyline(int[] xPoints, int[] yPoints, int nPoints) { delegate.drawPolyline(xPoints, yPoints, nPoints); }
	@Override public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) { delegate.drawPolygon(xPoints, yPoints, nPoints); }
	@Override public void fillPolygon(int[] xPoints, int[] yPoints, int nPoints) { delegate.fillPolygon(xPoints, yPoints, nPoints); }
	@Override public boolean drawImage(Image img, int x, int y, ImageObserver observer) { return delegate.drawImage(img, x, y, observer); }
	@Override public boolean drawImage(Image img, int x, int y, int width, int height, ImageObserver observer) { return delegate.drawImage(img, x, y, width, height, observer); }
	@Override public boolean drawImage(Image img, int x, int y, Color bgcolor, ImageObserver observer) { return delegate.drawImage(img, x, y, bgcolor, observer); }
	@Override public boolean drawImage(Image img, int x, int y, int width, int height, Color bgcolor, ImageObserver observer) { return delegate.drawImage(img, x, y, width, height, bgcolor, observer); }
	@Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, ImageObserver observer) { return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer); }
	@Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, Color bgcolor, ImageObserver observer) { return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor, observer); }
}
