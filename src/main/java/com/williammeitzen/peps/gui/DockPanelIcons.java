package com.williammeitzen.peps.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.Icon;
import javax.swing.UIManager;

/**
 * Distinct 16×16 title icons for docking panels. Colors follow the active LAF
 * so Light/Dark schemes stay readable. Documents keeps Docking Frames' default.
 */
final class DockPanelIcons {

	private static final int SIZE = 16;

	private DockPanelIcons() {
	}

	static Icon plans() {
		return new ThemeIcon(g -> {
			// Stacked plan cards (avoids the indent-tree "E" silhouette)
			g.setStroke(new BasicStroke(1.15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new RoundRectangle2D.Float(4.5f, 1.5f, 9f, 10.5f, 1.5f, 1.5f));
			g.draw(new RoundRectangle2D.Float(2.75f, 3f, 9f, 10.5f, 1.5f, 1.5f));
			g.draw(new RoundRectangle2D.Float(1f, 4.5f, 9f, 10.5f, 1.5f, 1.5f));
			g.draw(new Line2D.Float(3f, 8f, 8f, 8f));
			g.draw(new Line2D.Float(3f, 10.5f, 7f, 10.5f));
		});
	}

	static Icon graph() {
		return new ThemeIcon(g -> {
			// Three-box plan tree
			g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new RoundRectangle2D.Float(5f, 1.5f, 6f, 4f, 1.5f, 1.5f));
			g.draw(new RoundRectangle2D.Float(1f, 10f, 5.5f, 4f, 1.5f, 1.5f));
			g.draw(new RoundRectangle2D.Float(9.5f, 10f, 5.5f, 4f, 1.5f, 1.5f));
			g.draw(new Line2D.Float(8f, 5.5f, 8f, 7.5f));
			g.draw(new Line2D.Float(3.75f, 7.5f, 12.25f, 7.5f));
			g.draw(new Line2D.Float(3.75f, 7.5f, 3.75f, 10f));
			g.draw(new Line2D.Float(12.25f, 7.5f, 12.25f, 10f));
		});
	}

	static Icon properties() {
		return new ThemeIcon(g -> {
			// Attribute list: bullets + value ticks
			g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			float[] ys = { 3.5f, 8f, 12.5f };
			for (float y : ys) {
				g.fill(new Ellipse2D.Float(2f, y - 1f, 2f, 2f));
				g.draw(new Line2D.Float(6f, y, 13.5f, y));
			}
		});
	}

	static Icon sql() {
		return new ThemeIcon(g -> {
			// Curly braces — SQL / code cue
			g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new Line2D.Float(5.5f, 2f, 3.5f, 2f));
			g.draw(new Line2D.Float(3.5f, 2f, 3.5f, 7f));
			g.draw(new Line2D.Float(3.5f, 7f, 2f, 8f));
			g.draw(new Line2D.Float(2f, 8f, 3.5f, 9f));
			g.draw(new Line2D.Float(3.5f, 9f, 3.5f, 14f));
			g.draw(new Line2D.Float(3.5f, 14f, 5.5f, 14f));

			g.draw(new Line2D.Float(10.5f, 2f, 12.5f, 2f));
			g.draw(new Line2D.Float(12.5f, 2f, 12.5f, 7f));
			g.draw(new Line2D.Float(12.5f, 7f, 14f, 8f));
			g.draw(new Line2D.Float(14f, 8f, 12.5f, 9f));
			g.draw(new Line2D.Float(12.5f, 9f, 12.5f, 14f));
			g.draw(new Line2D.Float(12.5f, 14f, 10.5f, 14f));
		});
	}

	static Icon sliders() {
		return new ThemeIcon(g -> {
			// Two horizontal tracks with thumbs
			g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new Line2D.Float(2f, 5f, 14f, 5f));
			g.draw(new Line2D.Float(2f, 11f, 14f, 11f));
			g.fill(new Ellipse2D.Float(8.5f, 3f, 4f, 4f));
			g.fill(new Ellipse2D.Float(3.5f, 9f, 4f, 4f));
		});
	}

	static Icon zoom() {
		return new ThemeIcon(g -> {
			// Magnifier
			g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(new Ellipse2D.Float(2.5f, 2f, 8.5f, 8.5f));
			g.draw(new Line2D.Float(9.5f, 9.5f, 13.5f, 13.5f));
		});
	}

	@FunctionalInterface
	private interface Painter {
		void paint(Graphics2D g);
	}

	private static final class ThemeIcon implements Icon {
		private final Painter painter;

		ThemeIcon(Painter painter) {
			this.painter = painter;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.translate(x, y);
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
				g2.setColor(iconColor(c));
				painter.paint(g2);
			} finally {
				g2.dispose();
			}
		}

		@Override
		public int getIconWidth() {
			return SIZE;
		}

		@Override
		public int getIconHeight() {
			return SIZE;
		}

		private static Color iconColor(Component c) {
			Color fg = c != null ? c.getForeground() : null;
			if (fg != null && fg.getAlpha() > 0) {
				return fg;
			}
			Color ui = UIManager.getColor("Label.foreground");
			if (ui != null) {
				return ui;
			}
			return UiTheme.isDark() ? new Color(0xE0, 0xE0, 0xE0) : new Color(0x33, 0x33, 0x33);
		}
	}
}
