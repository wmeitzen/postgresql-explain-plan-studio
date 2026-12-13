package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;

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

	private SsmsDockingGuideState() {
	}

	static SsmsDockingCues.Direction[] allDirections() {
		return ALL;
	}

	static void clear() {
		activeCue = null;
		hoverTarget = null;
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
	 * When the pointer is over the leaf but misses the small cue glyphs, treat the
	 * middle of the leaf as CENTER so stacking does not require pixel-perfect aim.
	 */
	static SsmsDockingCues.Direction fallbackDirection(Component target, int screenX, int screenY) {
		Rectangle bounds = onScreenBounds(target);
		if (bounds == null || !bounds.contains(screenX, screenY)) {
			return null;
		}
		int insetX = Math.max(12, bounds.width / 4);
		int insetY = Math.max(12, bounds.height / 4);
		Rectangle center = new Rectangle(
				bounds.x + insetX,
				bounds.y + insetY,
				Math.max(1, bounds.width - 2 * insetX),
				Math.max(1, bounds.height - 2 * insetY));
		if (center.contains(screenX, screenY)) {
			return SsmsDockingCues.Direction.CENTER;
		}
		return null;
	}

	private static Rectangle onScreenBounds(Component comp) {
		if (comp == null || !comp.isShowing()) {
			return null;
		}
		Point origin = comp.getLocationOnScreen();
		return new Rectangle(origin.x, origin.y, comp.getWidth(), comp.getHeight());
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
