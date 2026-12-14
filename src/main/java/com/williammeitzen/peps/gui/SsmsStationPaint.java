package com.williammeitzen.peps.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;

import bibliothek.gui.DockStation;
import bibliothek.gui.dock.station.StationPaint;

/**
 * Docking drop previews: translucent split rectangles and tab-anchor lines.
 * Side arms of the old cue cross are not painted; the center “stack” box is
 * drawn by {@link SsmsDockingGuides}' overlay.
 */
public class SsmsStationPaint implements StationPaint {

	private static final Color LINE = new Color(0x3A, 0x8A, 0xD0, 230);

	@Override
	public void drawInsertion(Graphics g, DockStation station, Rectangle stationBounds, Rectangle dockableBounds) {
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			// CueOverlay owns CENTER (tab-anchor line). Side splits get the window preview.
			SsmsDockingCues.Direction active = SsmsDockingGuideState.getActiveCue();
			if (active == SsmsDockingCues.Direction.CENTER) {
				return;
			}
			SsmsDockingCues.paintWindowPreview(g2, dockableBounds);
		} finally {
			g2.dispose();
		}
	}

	@Override
	public void drawInsertionLine(Graphics g, DockStation station, int x1, int y1, int x2, int y2) {
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			// Stack tab insert — same visual language as CueOverlay's tab-anchor line.
			boolean vertical = Math.abs(x2 - x1) <= Math.abs(y2 - y1);
			if (vertical) {
				int x = (x1 + x2) / 2;
				int top = Math.min(y1, y2);
				int bottom = Math.max(y1, y2);
				SsmsDockingCues.paintTabAnchorLine(g2, x, top, bottom);
			} else {
				SsmsDockingCues.enableQuality(g2);
				g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.setColor(LINE);
				g2.drawLine(x1, y1, x2, y2);
			}
		} finally {
			g2.dispose();
		}
	}

	@Override
	public void drawDivider(Graphics g, DockStation station, Rectangle bounds) {
		if (bounds == null || bounds.width < 2 || bounds.height < 2) {
			return;
		}
		java.awt.Color background = null;
		java.awt.Font font = null;
		java.awt.Color mark = null;
		if (station instanceof java.awt.Component component) {
			background = component.getBackground();
			font = component.getFont();
			mark = component.getForeground();
		}
		VisibleSplitDividerStrategy.paintBar(g, bounds, background, font, mark);
	}

	@Override
	public void drawRemoval(Graphics g, DockStation station, Rectangle stationBounds, Rectangle dockableBounds) {
		if (dockableBounds == null) {
			return;
		}
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setColor(new Color(0xC0, 0x40, 0x40, 60));
			g2.fillRect(dockableBounds.x, dockableBounds.y, dockableBounds.width, dockableBounds.height);
		} finally {
			g2.dispose();
		}
	}
}
