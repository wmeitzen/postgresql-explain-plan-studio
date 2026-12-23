package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.function.IntConsumer;

import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JTabbedPane;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

import com.formdev.flatlaf.FlatClientProperties;

import bibliothek.gui.DockController;
import bibliothek.gui.DockStation;
import bibliothek.gui.DockTheme;
import bibliothek.gui.Dockable;
import bibliothek.gui.dock.StackDockStation;
import bibliothek.gui.dock.common.CControl;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.common.intern.CDockable;
import bibliothek.gui.dock.common.intern.CommonDockable;
import bibliothek.gui.dock.control.DockRelocator;
import bibliothek.gui.dock.control.relocator.Inserter;
import bibliothek.gui.dock.control.relocator.InserterSource;
import bibliothek.gui.dock.control.relocator.MultiInserter;
import bibliothek.gui.dock.control.relocator.VetoableDockRelocatorAdapter;
import bibliothek.gui.dock.station.NoStationDropOperation;
import bibliothek.gui.dock.station.StationDropItem;
import bibliothek.gui.dock.station.StationDropOperation;
import bibliothek.gui.dock.station.stack.StackDockComponent;
import bibliothek.gui.dock.station.stack.tab.layouting.TabPlacement;
import bibliothek.gui.dock.station.support.CombinerTarget;
import bibliothek.gui.dock.displayer.DisplayerCombinerTarget;
import bibliothek.gui.dock.util.Priority;

/**
 * Installs SSMS-style vector docking cues and makes each cue an interactive drop
 * target via a Docking Frames {@link Inserter}.
 */
public final class SsmsDockingGuides {

	private SsmsDockingGuides() {
	}

	public static void install(CControl control) {
		if (control == null) {
			return;
		}
		reapplyStationPaint(control);
		enforceTopTabs(control);

		DockRelocator relocator = control.getController().getRelocator();
		installInserter(relocator, new CueInserter());
		relocator.addVetoableDockRelocatorListener(new VetoableDockRelocatorAdapter() {
			@Override
			public void dropped(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
				CueOverlay.dismiss();
				SsmsDockingGuideState.clear();
				// New stacks created by combine can inherit a bottom tab strip until
				// TAB_PLACEMENT is pushed onto the station explicitly.
				enforceTopTabs(control);
			}

			@Override
			public void canceled(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
				CueOverlay.dismiss();
				SsmsDockingGuideState.clear();
			}
		});
	}

	/** Put the drop-preview painter back without registering another drag inserter. */
	public static void reapplyStationPaint(CControl control) {
		if (control == null) {
			return;
		}
		control.putProperty(DockTheme.STATION_PAINT, new SsmsStationPaint());
	}

	/**
	 * Keep stack tabs above content.
	 * <p>
	 * {@code DefaultStackDockComponent} constructs with {@code JTabbedPane.BOTTOM},
	 * then relies on {@code setDockTabPlacement}. If the controller property is already
	 * {@code TOP_OF_DOCKABLE}, calling {@code stack.setTabPlacement(TOP)} is a no-op and
	 * the strip stays on the bottom — so we set the component directly.
	 */
	public static void enforceTopTabs(CControl control) {
		if (control == null || control.getController() == null) {
			return;
		}
		DockController controller = control.getController();
		controller.getProperties().set(StackDockStation.TAB_PLACEMENT, TabPlacement.TOP_OF_DOCKABLE,
				Priority.CLIENT);
		for (DockStation station : controller.getRegister().listDockStations()) {
			if (!(station instanceof StackDockStation stack)) {
				continue;
			}
			// Force a property change in case listeners skipped the initial BOTTOM→TOP.
			if (stack.getTabPlacement() == TabPlacement.TOP_OF_DOCKABLE) {
				stack.setTabPlacement(TabPlacement.BOTTOM_OF_DOCKABLE);
			}
			stack.setTabPlacement(TabPlacement.TOP_OF_DOCKABLE);
			StackDockComponent component = stack.getStackComponent();
			if (component != null) {
				component.setDockTabPlacement(TabPlacement.TOP_OF_DOCKABLE);
			}
			Component awt = component == null ? null : component.getComponent();
			if (awt instanceof JTabbedPane tabs) {
				if (tabs.getTabPlacement() != JTabbedPane.TOP) {
					tabs.setTabPlacement(JTabbedPane.TOP);
				}
				// Keep plan tabs on one line; arrows appear only when the row overflows.
				UiTheme.useScrollableTabs(tabs);
				if (isLonelyDocumentsStack(stack)) {
					// Plan name belongs on the dock title bar, not a duplicate stack tab.
					tabs.putClientProperty(FlatClientProperties.TABBED_PANE_HIDE_TAB_AREA_WITH_ONE_TAB,
							Boolean.TRUE);
					tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, Boolean.FALSE);
				} else {
					tabs.putClientProperty(FlatClientProperties.TABBED_PANE_HIDE_TAB_AREA_WITH_ONE_TAB,
							Boolean.FALSE);
					// Titles are hidden in stacks — put FlatLaf close X on the tabs instead.
					installFlatClosableStackTabs(component, tabs);
				}
			}
		}
	}

	/** Single-tab stack that only holds the center Documents dockable (plan workspace). */
	private static boolean isLonelyDocumentsStack(StackDockStation stack) {
		if (stack == null || stack.getDockableCount() != 1) {
			return false;
		}
		return isDocumentsDockable(stack.getDockable(0));
	}

	private static boolean isDocumentsDockable(Dockable dockable) {
		if (!(dockable instanceof CommonDockable common)) {
			return false;
		}
		CDockable cDockable = common.getDockable();
		if (!(cDockable instanceof DefaultSingleCDockable single)) {
			return false;
		}
		return DockingLayout.ID_DOCUMENTS.equals(single.getUniqueId());
	}

	/**
	 * Basic-theme stacks are plain {@link JTabbedPane}s, so Docking Frames' close
	 * action only lived on the (now hidden) title bar. FlatLaf tab-close restores X.
	 */
	private static void installFlatClosableStackTabs(StackDockComponent component, JTabbedPane tabs) {
		if (component == null || tabs == null) {
			return;
		}
		if (Boolean.TRUE.equals(tabs.getClientProperty("peps.stackTabClose"))) {
			return;
		}
		tabs.putClientProperty("peps.stackTabClose", Boolean.TRUE);
		tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, Boolean.TRUE);
		tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_CALLBACK, (IntConsumer) index -> {
			if (index < 0 || index >= component.getTabCount()) {
				return;
			}
			Dockable dockable = component.getDockableAt(index);
			if (!(dockable instanceof CommonDockable common)) {
				return;
			}
			CDockable cDockable = common.getDockable();
			if (cDockable != null && cDockable.isCloseable()) {
				cDockable.setVisible(false);
			}
		});
	}

	private static void installInserter(DockRelocator relocator, Inserter cueInserter) {
		Inserter existing = relocator.getInserter();
		MultiInserter multi = new MultiInserter();
		multi.add(cueInserter);
		if (existing instanceof MultiInserter existingMulti) {
			for (int i = 0; i < existingMulti.size(); i++) {
				multi.add(existingMulti.get(i));
			}
		} else if (existing != null) {
			multi.add(existing);
		}
		relocator.setInserter(multi);
	}

	/**
	 * If the pointer is over a cue, prepare the drop as that side/center.
	 * Same-side / no-op drops normally paint nothing in Docking Frames; those are
	 * wrapped so the cue cross stays visible.
	 */
	private static final class CueInserter implements Inserter {
		@Override
		public StationDropOperation before(InserterSource source) {
			return redirectIfOverCue(source);
		}

		@Override
		public StationDropOperation after(InserterSource source) {
			return redirectIfOverCue(source);
		}

		private static StationDropOperation redirectIfOverCue(InserterSource source) {
			DockStation station = source.getParent();
			StationDropItem item = source.getItem();
			if (station == null || item == null) {
				SsmsDockingGuideState.setActiveCue(null);
				SsmsDockingGuideState.setHoverTarget(null);
				return null;
			}

			// Anchor cues to the leaf/stack under the pointer — not the whole split.
			SsmsDockingGuideState.setMouseScreen(item.getMouseX(), item.getMouseY());
			Component hoverComp = SsmsDockingGuideState.findHoverTarget(
					station, item.getMouseX(), item.getMouseY());
			SsmsDockingGuideState.setHoverTarget(hoverComp);
			// Edge bands → split; tab strip / interior → stack (no cue-box glyphs).
			SsmsDockingCues.Direction cue = SsmsDockingGuideState.directionFromPointer(
					hoverComp, item.getMouseX(), item.getMouseY());
			SsmsDockingGuideState.setActiveCue(cue);
			if (cue == null || hoverComp == null || !hoverComp.isShowing()) {
				CueOverlay.dismiss();
				return null;
			}

			DockStation dropStation = SsmsDockingGuideState.resolveDropStation(station, cue, hoverComp);
			// Side drops need the split; CENTER over a stack uses the stack; CENTER
			// combine uses the leaf bounds for the redirected mouse point.
			Component edgeComp = cue == SsmsDockingCues.Direction.CENTER
					? hoverComp
					: SsmsDockingGuideState.stationComponent(dropStation);
			if (dropStation == null || edgeComp == null || !edgeComp.isShowing()) {
				return null;
			}

			Point edge = SsmsDockingGuideState.edgeMouseOnScreen(edgeComp, cue);
			if (cue == SsmsDockingCues.Direction.CENTER) {
				if (dropStation instanceof StackDockStation) {
					// Existing tab strip: insert beside a tab (vertical anchor line).
					SsmsDockingGuideState.TabAnchorLine anchor = SsmsDockingGuideState.tabAnchorLineIn(
							edgeComp, item.getMouseX(), item.getMouseY());
					if (anchor != null) {
						Point onScreen = edgeComp.getLocationOnScreen();
						edge = new Point(onScreen.x + anchor.lineX,
								onScreen.y + (anchor.lineTop + anchor.lineBottom) / 2);
					}
				} else {
					// Combining two separated leaves into a stack: SplitDockStation only
					// combines when the pointer is in the leaf *center*. Redirecting to the
					// top tab/title band made DF treat the drop as a TOP split — so the
					// center cue appeared but tabs never stacked.
					edge = SsmsDockingGuideState.edgeMouseOnScreen(edgeComp,
							SsmsDockingCues.Direction.CENTER);
				}
			}
			StationDropItem redirected = new StationDropItem(
					edge.x,
					edge.y,
					item.getTitleX(),
					item.getTitleY(),
					item.getDockable(),
					item.getOriginalSize(),
					item.getMinimumSize());

			StationDropOperation prepared;
			try {
				prepared = dropStation.prepareDrop(redirected);
			} catch (RuntimeException ex) {
				prepared = null;
			}

			// Always wrap cue redirects. Same-side / no-effect drops paint nothing in DF;
			// the wrapper keeps the cue overlay visible in those cases too.
			return new CueFeedbackOperation(dropStation, item.getDockable(), hoverComp, cue, prepared);
		}
	}

	/**
	 * Delegates real drop behavior when available, and always keeps the cue overlay
	 * painted — including when Docking Frames would paint nothing (already there).
	 */
	private static final class CueFeedbackOperation implements StationDropOperation {
		private final DockStation target;
		private final Dockable item;
		private final Component stationComp;
		private final SsmsDockingCues.Direction cue;
		private final StationDropOperation delegate;

		CueFeedbackOperation(DockStation target, Dockable item, Component stationComp,
				SsmsDockingCues.Direction cue, StationDropOperation delegate) {
			this.target = target;
			this.item = item;
			this.stationComp = stationComp;
			this.cue = cue;
			this.delegate = delegate instanceof NoStationDropOperation ? null : delegate;
		}

		@Override
		public void draw() {
			if (delegate != null) {
				delegate.draw();
			}
			CueOverlay.show(stationComp, cue);
		}

		@Override
		public void destroy(StationDropOperation next) {
			if (delegate != null) {
				StationDropOperation pass = next;
				if (next instanceof CueFeedbackOperation feedback) {
					pass = feedback.delegate;
				}
				delegate.destroy(pass);
			}
			if (!(next instanceof CueFeedbackOperation)) {
				CueOverlay.dismiss();
			}
		}

		@Override
		public boolean isMove() {
			return delegate == null || delegate.isMove();
		}

		@Override
		public void execute() {
			if (delegate != null) {
				delegate.execute();
			}
			// Same-side cue: already docked there — no-op.
		}

		@Override
		public DockStation getTarget() {
			return target;
		}

		@Override
		public Dockable getItem() {
			return item;
		}

		@Override
		public CombinerTarget getCombination() {
			return delegate != null ? delegate.getCombination() : null;
		}

		@Override
		public DisplayerCombinerTarget getDisplayerCombination() {
			return delegate != null ? delegate.getDisplayerCombination() : null;
		}
	}

	/**
	 * Click-through layered overlay so cues remain visible when DF skips insertion paint.
	 * {@link #contains(int, int)} returns false so mouse events reach the docking relocator.
	 */
	private static final class CueOverlay extends JComponent {
		private static final long serialVersionUID = 1L;
		private static CueOverlay instance;

		private SsmsDockingCues.Direction active = SsmsDockingCues.Direction.CENTER;
		private SsmsDockingGuideState.TabAnchorLine tabAnchor;

		private CueOverlay() {
			setOpaque(false);
		}

		static void show(Component stationComp, SsmsDockingCues.Direction cue) {
			if (stationComp == null || !stationComp.isShowing()) {
				dismiss();
				return;
			}
			RootPaneContainer root = rootOf(stationComp);
			if (root == null) {
				return;
			}
			JLayeredPane layered = root.getLayeredPane();
			if (instance == null) {
				instance = new CueOverlay();
			}
			instance.active = cue;
			instance.tabAnchor = cue == SsmsDockingCues.Direction.CENTER
					? SsmsDockingGuideState.tabAnchorLineIn(stationComp,
							SsmsDockingGuideState.getMouseScreenX(),
							SsmsDockingGuideState.getMouseScreenY())
					: null;

			Point origin = SwingUtilities.convertPoint(stationComp, 0, 0, layered);
			Rectangle bounds = new Rectangle(origin.x, origin.y, stationComp.getWidth(), stationComp.getHeight());
			if (instance.getParent() != layered) {
				Container old = instance.getParent();
				if (old != null) {
					old.remove(instance);
				}
				layered.add(instance, Integer.valueOf(JLayeredPane.DRAG_LAYER));
			}
			instance.setBounds(bounds);
			instance.setVisible(true);
			instance.repaint();
		}

		static void dismiss() {
			if (instance == null) {
				return;
			}
			Container parent = instance.getParent();
			if (parent != null) {
				parent.remove(instance);
				parent.revalidate();
				parent.repaint();
			}
			instance.setVisible(false);
		}

		private static RootPaneContainer rootOf(Component c) {
			Component w = SwingUtilities.getWindowAncestor(c);
			if (w instanceof RootPaneContainer rpc) {
				return rpc;
			}
			return null;
		}

		@Override
		public boolean contains(int x, int y) {
			// Pass mouse through to Docking Frames under the overlay.
			return false;
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				if (active == SsmsDockingCues.Direction.CENTER) {
					// Center box = “stack / put tabs back together”; line marks insert index.
					SsmsDockingCues.paintCenterStackCue(g2, getWidth(), getHeight(), true);
					if (tabAnchor != null) {
						SsmsDockingCues.paintTabStripHint(g2, tabAnchor.stripX, tabAnchor.stripY,
								tabAnchor.stripW, tabAnchor.stripH);
						SsmsDockingCues.paintTabAnchorLine(g2, tabAnchor.lineX, tabAnchor.lineTop,
								tabAnchor.lineBottom);
					}
				} else if (active != null) {
					SsmsDockingCues.paintWindowPreview(g2, previewBounds(getWidth(), getHeight(), active));
				}
			} finally {
				g2.dispose();
			}
		}

		private static Rectangle previewBounds(int w, int h, SsmsDockingCues.Direction cue) {
			int halfW = Math.max(1, w / 2);
			int halfH = Math.max(1, h / 2);
			return switch (cue) {
				case LEFT -> new Rectangle(0, 0, halfW, h);
				case RIGHT -> new Rectangle(w - halfW, 0, halfW, h);
				case TOP -> new Rectangle(0, 0, w, halfH);
				case BOTTOM -> new Rectangle(0, h - halfH, w, halfH);
				case CENTER -> new Rectangle(w / 6, h / 6, Math.max(1, w * 2 / 3), Math.max(1, h * 2 / 3));
			};
		}
	}
}
