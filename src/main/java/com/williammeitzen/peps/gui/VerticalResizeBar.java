package com.williammeitzen.peps.gui;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Full-width horizontal drag handle. Applies a new absolute height from the
 * height at press plus the mouse delta; the caller owns min/max clamping.
 */
public final class VerticalResizeBar extends JPanel {

	private static final long serialVersionUID = 1L;
	public static final int BAR_HEIGHT = 20;

	private final IntSupplier heightAtPress;
	private final IntConsumer applyHeight;
	private int pressScreenY;
	private int pressHeight;
	private boolean dragging;

	public VerticalResizeBar(String toolTip, IntSupplier heightAtPress, IntConsumer applyHeight) {
		this.heightAtPress = heightAtPress;
		this.applyHeight = applyHeight;
		setOpaque(true);
		setPreferredSize(new Dimension(20, BAR_HEIGHT));
		setMinimumSize(new Dimension(40, BAR_HEIGHT));
		setMaximumSize(new Dimension(Integer.MAX_VALUE, BAR_HEIGHT));
		setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
		setToolTipText(toolTip);
		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mouseEntered(MouseEvent e) {
				setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
			}

			@Override
			public void mousePressed(MouseEvent e) {
				if (!SwingUtilities.isLeftMouseButton(e)) {
					return;
				}
				dragging = true;
				pressScreenY = e.getYOnScreen();
				pressHeight = heightAtPress.getAsInt();
				setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
				e.consume();
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (!dragging || (e.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) == 0) {
					return;
				}
				applyHeight.accept(pressHeight + (e.getYOnScreen() - pressScreenY));
				e.consume();
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				dragging = false;
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
	}

	@Override
	public Cursor getCursor() {
		return Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR);
	}

	@Override
	protected void paintComponent(Graphics g) {
		super.paintComponent(g);
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int y = getHeight() / 2;
			g2.setColor(getForeground());
			g2.drawLine(0, y, getWidth(), y);
			String ellipsis = "\u2026";
			int x = Math.max(0, (getWidth() - g2.getFontMetrics().stringWidth(ellipsis)) / 2);
			g2.drawString(ellipsis, x, y - 2);
			g2.drawString(ellipsis, x, y + g2.getFontMetrics().getAscent() - 1);
		} finally {
			g2.dispose();
		}
	}
}
