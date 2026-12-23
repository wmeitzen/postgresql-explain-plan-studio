package com.williammeitzen.peps.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;

import bibliothek.gui.dock.SplitDockStation;
import bibliothek.gui.dock.station.split.DefaultSplitDividerStrategy;
import bibliothek.gui.dock.station.split.Node;
import bibliothek.gui.dock.station.split.Root;
import bibliothek.gui.dock.station.split.SplitDividerStrategy;
import bibliothek.gui.dock.station.split.SplitNode;

/**
 * Docking Frames paints a split divider only while the pointer is on it, so the
 * Plan Diagram | Properties and Plan Diagram | Sliders seams look like empty
 * borders. This strategy draws every live divider on each repaint and still
 * uses the default strategy for hit-testing and dragging.
 */
public final class VisibleSplitDividerStrategy implements SplitDividerStrategy {

	/** Fallback when the station has no foreground. Matches a light mark on dark panels. */
	private static final Color MARK = new Color(0xC8, 0xC8, 0xC8);
	private static final String ELLIPSIS = "\u2026";
	/**
	 * Dockable borders sit just outside the divider. Cover them with the panel
	 * color so the seam is one hairline, not a channel between two borders.
	 */
	private static final int BORDER_COVER = 8;

	private final DefaultSplitDividerStrategy delegate = new DefaultSplitDividerStrategy();

	@Override
	public void install(SplitDockStation station, Component container) {
		delegate.install(station, container);
	}

	@Override
	public void uninstall(SplitDockStation station) {
		delegate.uninstall(station);
	}

	@Override
	public void paint(SplitDockStation station, Graphics g) {
		if (!station.isFullScreen()) {
			Root root = station.getRoot();
			if (root != null) {
				paintDividers(g, root.getChild(), station.getBackground(), station.getFont(), station.getForeground());
			}
		}
		delegate.paint(station, g);
	}

	private static void paintDividers(Graphics g, SplitNode node, Color background, Font font, Color mark) {
		if (node == null) {
			return;
		}
		if (node instanceof Node divider) {
			Rectangle bounds = divider.getDividerBounds(divider.getActualDivider(), new Rectangle());
			if (bounds != null && bounds.width > 1 && bounds.height > 1) {
				paintBar(g, bounds, background, font, mark);
			}
		}
		for (int i = 0; i < node.getMaxChildrenCount(); i++) {
			paintDividers(g, node.getChild(i), background, font, mark);
		}
	}

	/**
	 * Same mark as {@link VerticalResizeBar}: the grab strip matches the panel,
	 * and only a hairline plus an ellipsis is visible. The overlay is not clipped
	 * to the divider, so the ellipsis is clipped to the strip or it paints a second
	 * mark on the neighboring dockable.
	 */
	static void paintBar(Graphics g, Rectangle bounds) {
		paintBar(g, bounds, null, null, null);
	}

	static void paintBar(Graphics g, Rectangle bounds, Color background) {
		paintBar(g, bounds, background, null, null);
	}

	static void paintBar(Graphics g, Rectangle bounds, Color background, Font font, Color mark) {
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			boolean vertical = bounds.height > bounds.width;
			Rectangle band = new Rectangle(bounds);
			if (vertical) {
				band.x -= BORDER_COVER;
				band.width += BORDER_COVER * 2;
			} else {
				band.y -= BORDER_COVER;
				band.height += BORDER_COVER * 2;
			}
			if (background != null) {
				g2.setColor(background);
				g2.fillRect(band.x, band.y, band.width, band.height);
			}
			g2.clipRect(band.x, band.y, band.width, band.height);
			g2.setColor(mark != null ? mark : MARK);
			if (font != null) {
				g2.setFont(font);
			}
			if (vertical) {
				int x = bounds.x + bounds.width / 2;
				g2.drawLine(x, bounds.y, x, bounds.y + bounds.height - 1);
				paintEllipsis(g2, x, bounds.y + bounds.height / 2, true);
			} else {
				int y = bounds.y + bounds.height / 2;
				g2.drawLine(bounds.x, y, bounds.x + bounds.width - 1, y);
				paintEllipsis(g2, bounds.x + bounds.width / 2, y, false);
			}
		} finally {
			g2.dispose();
		}
	}

	/**
	 * One ellipsis, baseline on the hairline. {@link VerticalResizeBar} stacks two
	 * copies inside a clipped 20px component; the station overlay is not clipped
	 * to the divider, so a second copy paints another mark on the neighbor.
	 */
	private static void paintEllipsis(Graphics2D g2, int cx, int cy, boolean vertical) {
		AffineTransform saved = g2.getTransform();
		if (vertical) {
			g2.rotate(-Math.PI / 2, cx, cy);
		}
		FontMetrics metrics = g2.getFontMetrics();
		int x = cx - metrics.stringWidth(ELLIPSIS) / 2;
		g2.drawString(ELLIPSIS, x, cy);
		g2.setTransform(saved);
	}
}
