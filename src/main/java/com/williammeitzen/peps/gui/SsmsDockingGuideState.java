package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;

import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import bibliothek.gui.DockStation;
import bibliothek.gui.Dockable;
import bibliothek.gui.dock.SplitDockStation;
import bibliothek.gui.dock.StackDockStation;

/**
 * Shared layout/hit-test helpers for SSMS docking guides.
 * <p>
 * Guides are anchored to the <em>leaf under the mouse</em> (a single dockable or
 * tab stack), not the whole {@link SplitDockStation}. Otherwise the center cue
 * sits over the Plan Diagram and stacking onto Properties/SQL is nearly
 * impossible.
 */
final class SsmsDockingGuideState {

	private static final SsmsDockingCues.Direction[] ALL = {
			SsmsDockingCues.Direction.LEFT,
			SsmsDockingCues.Direction.RIGHT,
			SsmsDockingCues.Direction.TOP,
			SsmsDockingCues.Direction.BOTTOM,
			SsmsDockingCues.Direction.CENTER
	};

	private static volatile SsmsDockingCues.Direction activeCue;
	/** Leaf / stack component the cue cross is painted on (screen-aligned). */
	private static volatile Component hoverTarget;
	/** Latest drag pointer (screen) — used to place the tab-anchor insertion line. */
	private static volatile int mouseScreenX;
	private static volatile int mouseScreenY;

	private SsmsDockingGuideState() {
	}

	static SsmsDockingCues.Direction[] allDirections() {
		return ALL;
	}

	static void clear() {
		activeCue = null;
		hoverTarget = null;
		mouseScreenX = 0;
		mouseScreenY = 0;
	}

	static void setMouseScreen(int x, int y) {
		mouseScreenX = x;
		mouseScreenY = y;
	}

	static int getMouseScreenX() {
		return mouseScreenX;
	}

	static int getMouseScreenY() {
		return mouseScreenY;
	}

	static void setActiveCue(SsmsDockingCues.Direction direction) {
		activeCue = direction;
	}

	static SsmsDockingCues.Direction getActiveCue() {
		return activeCue;
	}

	static void setHoverTarget(Component target) {
		hoverTarget = target;
	}

	static Component getHoverTarget() {
		return hoverTarget;
	}

	static Component stationComponent(DockStation station) {
		if (station == null) {
			return null;
		}
		if (station instanceof Component) {
			return (Component) station;
		}
		Dockable asDockable = station.asDockable();
		return asDockable != null ? asDockable.getComponent() : null;
	}

	static Component componentOf(Dockable dockable) {
		if (dockable == null) {
			return null;
		}
		DockStation asStation = dockable.asDockStation();
		if (asStation instanceof Component) {
			return (Component) asStation;
		}
		return dockable.getComponent();
	}

	/**
	 * Smallest on-screen dockable/stack under the pointer. Prefer a nested
	 * {@link StackDockStation} so CENTER adds a tab instead of splitting.
	 */
	static Component findHoverTarget(DockStation station, int screenX, int screenY) {
		if (station instanceof StackDockStation) {
			return stationComponent(station);
		}
		if (station instanceof SplitDockStation split) {
			Component best = null;
			int bestArea = Integer.MAX_VALUE;
			for (int i = 0; i < split.getDockableCount(); i++) {
				Dockable child = split.getDockable(i);
				Component comp = componentOf(child);
				if (comp == null || !comp.isShowing()) {
					continue;
				}
				Rectangle bounds = onScreenBounds(comp);
				if (bounds == null || !bounds.contains(screenX, screenY)) {
					continue;
				}
				int area = Math.max(1, bounds.width * bounds.height);
				if (area < bestArea) {
					bestArea = area;
					best = comp;
				}
			}
			if (best != null) {
				return best;
			}
		}
		return stationComponent(station);
	}

	/**
	 * Station that should receive the redirected drop. CENTER over a stack adds a
	 * tab; CENTER over a leaf combines on the enclosing split; sides always use
	 * the split.
	 */
	static DockStation resolveDropStation(DockStation station, SsmsDockingCues.Direction cue,
			Component hover) {
		if (station == null) {
			return null;
		}
		if (cue == SsmsDockingCues.Direction.CENTER) {
			DockStation fromHover = stationOwning(hover);
			if (fromHover instanceof StackDockStation) {
				return fromHover;
			}
			return station;
		}
		DockStation current = station;
		for (int i = 0; i < 8 && current != null; i++) {
			if (current instanceof SplitDockStation) {
				return current;
			}
			Dockable asDockable = current.asDockable();
			if (asDockable == null) {
				break;
			}
			current = asDockable.getDockParent();
		}
		return station;
	}

	/** @deprecated use {@link #resolveDropStation(DockStation, SsmsDockingCues.Direction, Component)} */
	static DockStation resolveDropStation(DockStation station, SsmsDockingCues.Direction cue) {
		return resolveDropStation(station, cue, hoverTarget);
	}

	private static DockStation stationOwning(Component component) {
		if (component instanceof DockStation station) {
			return station;
		}
		return null;
	}

	static GuideLayout layoutOnScreen(Component station) {
		if (station == null || !station.isShowing()) {
			return null;
		}
		Point origin = station.getLocationOnScreen();
		return layoutIn(new Rectangle(origin.x, origin.y, station.getWidth(), station.getHeight()));
	}

	static GuideLayout layoutInComponent(Component station) {
		if (station == null) {
			return null;
		}
		return layoutIn(new Rectangle(0, 0, station.getWidth(), station.getHeight()));
	}

	static GuideLayout layoutIn(Rectangle stationBounds) {
		if (stationBounds == null || stationBounds.width < 60 || stationBounds.height < 60) {
			return null;
		}
		int cell = Math.max(28, Math.min(48, Math.min(stationBounds.width, stationBounds.height) / 7));
		int guide = SsmsDockingCues.guidePixelSize(cell);
		if (guide + 8 >= stationBounds.width || guide + 8 >= stationBounds.height) {
			cell = Math.max(22, Math.min(stationBounds.width, stationBounds.height) / 5);
			guide = SsmsDockingCues.guidePixelSize(cell);
			if (guide + 4 >= stationBounds.width || guide + 4 >= stationBounds.height) {
				return null;
			}
		}
		int x = stationBounds.x + (stationBounds.width - guide) / 2;
		int y = stationBounds.y + (stationBounds.height - guide) / 2;
		return new GuideLayout(x, y, guide, cell);
	}

	/**
	 * Screen point firmly inside the chosen edge/center drop zone of {@code target}.
	 */
	static Point edgeMouseOnScreen(Component target, SsmsDockingCues.Direction direction) {
		Point origin = target.getLocationOnScreen();
		int w = Math.max(1, target.getWidth());
		int h = Math.max(1, target.getHeight());
		// Stay close to the border so SplitDockStation's side zones win over center/combine.
		int m = Math.max(4, Math.min(12, Math.min(w, h) / 40));
		return switch (direction) {
			case LEFT -> new Point(origin.x + m, origin.y + h / 2);
			case RIGHT -> new Point(origin.x + w - 1 - m, origin.y + h / 2);
			case TOP -> new Point(origin.x + w / 2, origin.y + m);
			case BOTTOM -> new Point(origin.x + w / 2, origin.y + h - 1 - m);
			case CENTER -> new Point(origin.x + w / 2, origin.y + h / 2);
		};
	}

	/**
	 * Drop direction from pointer position over a leaf (no cue-box glyphs):
	 * tab strip or interior → {@code CENTER}; outer edge bands → side splits.
	 */
	static SsmsDockingCues.Direction directionFromPointer(Component target, int screenX, int screenY) {
		Rectangle bounds = onScreenBounds(target);
		if (bounds == null || !bounds.contains(screenX, screenY)) {
			return null;
		}
		if (isOverTabStrip(target, screenX, screenY)) {
			return SsmsDockingCues.Direction.CENTER;
		}
		// Narrow edge bands so the interior (stack / center cue) is easy to hit when
		// putting two separated tabs back together.
		int edgeX = Math.max(12, Math.min(36, bounds.width / 8));
		int edgeY = Math.max(12, Math.min(36, bounds.height / 8));
		int dl = screenX - bounds.x;
		int dr = bounds.x + bounds.width - screenX;
		int dt = screenY - bounds.y;
		int db = bounds.y + bounds.height - screenY;
		boolean left = dl < edgeX;
		boolean right = dr < edgeX;
		boolean top = dt < edgeY;
		boolean bottom = db < edgeY;
		if (left || right || top || bottom) {
			int min = Math.min(Math.min(dl, dr), Math.min(dt, db));
			if (min == dl && left) {
				return SsmsDockingCues.Direction.LEFT;
			}
			if (min == dr && right) {
				return SsmsDockingCues.Direction.RIGHT;
			}
			if (min == dt && top) {
				return SsmsDockingCues.Direction.TOP;
			}
			if (min == db && bottom) {
				return SsmsDockingCues.Direction.BOTTOM;
			}
		}
		return SsmsDockingCues.Direction.CENTER;
	}

	/** @deprecated use {@link #directionFromPointer(Component, int, int)} */
	static SsmsDockingCues.Direction fallbackDirection(Component target, int screenX, int screenY) {
		return directionFromPointer(target, screenX, screenY);
	}

	/** True when the pointer is in the top tab strip / title band of {@code target}. */
	static boolean isOverTabStrip(Component target, int screenX, int screenY) {
		if (target == null || !target.isShowing()) {
			return false;
		}
		JTabbedPane tabs = findTabbedPane(target);
		if (tabs != null && tabs.isShowing() && tabs.getTabCount() > 0
				&& tabs.getTabPlacement() == JTabbedPane.TOP) {
			Rectangle strip = tabStripBounds(tabs);
			if (strip == null) {
				return false;
			}
			Point origin = tabs.getLocationOnScreen();
			Rectangle screenStrip = new Rectangle(origin.x + strip.x, origin.y + strip.y, strip.width,
					Math.max(strip.height, 22));
			// A little slack below the tabs so “near” still counts.
			screenStrip.height += 8;
			return screenStrip.contains(screenX, screenY);
		}
		Rectangle bounds = onScreenBounds(target);
		if (bounds == null) {
			return false;
		}
		int stripH = Math.max(22, Math.min(40, bounds.height / 7));
		return screenY >= bounds.y && screenY <= bounds.y + stripH
				&& screenX >= bounds.x && screenX <= bounds.x + bounds.width;
	}

	private static Rectangle onScreenBounds(Component comp) {
		if (comp == null || !comp.isShowing()) {
			return null;
		}
		Point origin = comp.getLocationOnScreen();
		return new Rectangle(origin.x, origin.y, comp.getWidth(), comp.getHeight());
	}

	/**
	 * Vertical tab-anchor geometry in {@code host} local coordinates when a CENTER
	 * (stack) drop can land against nearby tabs. {@code null} if the host is too small.
	 */
	static TabAnchorLine tabAnchorLineIn(Component host, int screenX, int screenY) {
		if (host == null || !host.isShowing() || host.getWidth() < 24 || host.getHeight() < 24) {
			return null;
		}
		JTabbedPane tabs = findTabbedPane(host);
		if (tabs != null && tabs.isShowing() && tabs.getTabCount() > 0
				&& tabs.getTabPlacement() == JTabbedPane.TOP) {
			Point inTabs = new Point(screenX, screenY);
			SwingUtilities.convertPointFromScreen(inTabs, tabs);
			int insertX = tabInsertX(tabs, inTabs.x);
			Rectangle strip = tabStripBounds(tabs);
			if (strip == null) {
				return null;
			}
			Point stripOrigin = SwingUtilities.convertPoint(tabs, strip.x, strip.y, host);
			Point linePt = SwingUtilities.convertPoint(tabs, insertX, strip.y, host);
			int top = Math.max(0, stripOrigin.y);
			int bottom = Math.min(host.getHeight(), stripOrigin.y + Math.max(strip.height, 22));
			int x = Math.max(1, Math.min(host.getWidth() - 2, linePt.x));
			return new TabAnchorLine(x, top, bottom, stripOrigin.x, top,
					Math.max(1, host.getWidth() - stripOrigin.x), Math.max(1, bottom - top));
		}
		// Single leaf / combine: mark the top title/tab band under the pointer.
		int stripH = Math.max(22, Math.min(36, host.getHeight() / 8));
		Point inHost = new Point(screenX, screenY);
		SwingUtilities.convertPointFromScreen(inHost, host);
		int x = inHost.x;
		if (x < 8 || x > host.getWidth() - 8) {
			x = Math.max(12, Math.min(host.getWidth() - 12, host.getWidth() / 5));
		}
		x = Math.max(1, Math.min(host.getWidth() - 2, x));
		return new TabAnchorLine(x, 1, stripH, 0, 1, host.getWidth(), stripH);
	}

	private static int tabInsertX(JTabbedPane tabs, int localX) {
		int count = tabs.getTabCount();
		for (int i = 0; i < count; i++) {
			Rectangle r = tabs.getBoundsAt(i);
			if (r == null) {
				continue;
			}
			// Before this tab's midline → insert against its leading edge.
			if (localX < r.x + r.width / 2) {
				return r.x;
			}
		}
		Rectangle last = tabs.getBoundsAt(count - 1);
		if (last != null) {
			return last.x + last.width;
		}
		return Math.max(4, tabs.getWidth() / 5);
	}

	private static Rectangle tabStripBounds(JTabbedPane tabs) {
		Rectangle union = null;
		for (int i = 0; i < tabs.getTabCount(); i++) {
			Rectangle r = tabs.getBoundsAt(i);
			if (r == null) {
				continue;
			}
			union = union == null ? new Rectangle(r) : union.union(r);
		}
		if (union == null) {
			return null;
		}
		// Full strip width so the hint wash covers empty tab-bar chrome.
		union.x = 0;
		union.width = Math.max(union.width, tabs.getWidth());
		union.height = Math.max(union.height, 22);
		return union;
	}

	private static JTabbedPane findTabbedPane(Component root) {
		if (root instanceof JTabbedPane tabs) {
			return tabs;
		}
		if (!(root instanceof Container container)) {
			return null;
		}
		for (Component child : container.getComponents()) {
			JTabbedPane found = findTabbedPane(child);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	/** Insertion marker + optional strip wash, in host-local coordinates. */
	static final class TabAnchorLine {
		final int lineX;
		final int lineTop;
		final int lineBottom;
		final int stripX;
		final int stripY;
		final int stripW;
		final int stripH;

		TabAnchorLine(int lineX, int lineTop, int lineBottom, int stripX, int stripY, int stripW, int stripH) {
			this.lineX = lineX;
			this.lineTop = lineTop;
			this.lineBottom = lineBottom;
			this.stripX = stripX;
			this.stripY = stripY;
			this.stripW = stripW;
			this.stripH = stripH;
		}
	}

	static final class GuideLayout {
		final int x;
		final int y;
		final int size;
		final int cell;

		GuideLayout(int x, int y, int size, int cell) {
			this.x = x;
			this.y = y;
			this.size = size;
			this.cell = cell;
		}

		SsmsDockingCues.Direction hit(int px, int py) {
			if (px < x || py < y || px >= x + size || py >= y + size) {
				return null;
			}
			return SsmsDockingCues.hitTestGuide(px - x, py - y, cell, ALL);
		}
	}
}
