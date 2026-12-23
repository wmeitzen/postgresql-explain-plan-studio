package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;

import bibliothek.gui.DockStation;
import bibliothek.gui.dock.StackDockStation;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.common.mode.ExtendedMode;

/**
 * End-to-end GUI regression test for multi-EXPLAIN diagrams (4 satellites + 1 shared,
 * matching {@code all_cellline_view (copy 2) (json)}):
 * <ul>
 *   <li>Verifies every diagram (satellites AND shared) keeps themed white title text,
 *       Maximize button, closable stack tabs, and live DockController after double
 *       {@code showGroups} reparenting.</li>
 *   <li>Verifies real mouse dragging (via {@link Robot}) moves both
 *       {@code Time Difference Slider} and {@code Cost Slider} tabs into the
 *       {@code Properties / SQL / JSON Explain Plan} tab area on EVERY diagram.</li>
 *   <li>Verifies Maximize / Unmaximize works on EVERY diagram.</li>
 * </ul>
 */
class MultiDiagramTabDragTest {

	private static final int DIAGRAM_COUNT = 5;

	private JFrame frame;

	@AfterEach
	void tearDown() throws Exception {
		if (frame != null) {
			JFrame f = frame;
			frame = null;
			SwingUtilities.invokeAndWait(f::dispose);
		}
	}

	@Test
	void robotCanDragSliderTabsIntoInspectorAndMaximizeOnAllFiveDiagrams() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());

		List<DiagramDockingPanel> allDocks = new ArrayList<>();
		JScrollPane[] scrollRef = new JScrollPane[1];

		SwingUtilities.invokeAndWait(() -> {
			FlatDarkLaf.setup();

			BatchResultsHost host = new BatchResultsHost();
			PlanGraphPanel sharedGraph = new PlanGraphPanel(new JTabbedPane());
			DiagramDockingPanel shared = new DiagramDockingPanel(
					sharedGraph, PlanDiagramToolbar.createFor(sharedGraph), 48,
					() -> "EXPLAIN SELECT 5;");
			host.setSharedDiagram(shared);

			javax.swing.JPanel viewportWrapper = new ViewportWidthPanel(host);
			JScrollPane scroll = new JScrollPane(viewportWrapper);
			scrollRef[0] = scroll;

			frame = new JFrame("Multi-Diagram Tab Drag Test");
			frame.setLayout(new BorderLayout());
			frame.add(scroll, BorderLayout.CENTER);
			frame.setSize(1300, 820);
			frame.setLocation(40, 40);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.validate();

			// Simulate PlanSourcePanel.rebuildBatchDiagramsAfterExecute:
			// 4 newly created satellite diagrams + 1 shared diagram at the end.
			List<BatchResultsHost.BatchGroupModel> models = new ArrayList<>();
			for (int i = 0; i < DIAGRAM_COUNT; i++) {
				boolean satellite = i < DIAGRAM_COUNT - 1;
				final int idx = i + 1;
				DiagramDockingPanel dock;
				if (satellite) {
					PlanGraphPanel g = new PlanGraphPanel(new JTabbedPane());
					dock = new DiagramDockingPanel(
							g, PlanDiagramToolbar.createFor(g), 48,
							() -> "EXPLAIN SELECT " + idx + ";");
				} else {
					dock = shared;
				}
				dock.setExplainPlanText(BatchResultsHost.TAB_JSON_EXPLAIN,
						"[{\"Plan\":{\"Node Type\":\"Result\",\"Actual Total Time\":0.0" + idx + "}}]");
				allDocks.add(dock);

				BatchResultsHost.BatchGroupModel m = new BatchResultsHost.BatchGroupModel();
				m.label = "EXPLAIN " + idx;
				m.planText = "[{\"Plan\":{\"Node Type\":\"Result\"}}]";
				m.showDiagramTab = true;
				m.hostSharedDiagram = !satellite;
				m.diagramComponent = satellite ? dock : null;
				m.selectTab = BatchResultsHost.TAB_DIAGRAM;
				models.add(m);
			}

			// First showGroups (from rebuildBatchDiagramsAfterExecute), then second
			// showGroups (from selectPlanDiagramTab) — triggers removeNotify() on reparent!
			host.showGroups(models);
			host.showGroups(models);
		});

		// Wait for 350ms repairDiagramTitles timer + layout to settle.
		Thread.sleep(900);

		Robot robot = new Robot();
		robot.setAutoDelay(15);

		for (int i = 0; i < DIAGRAM_COUNT; i++) {
			final int diagramIdx = i;
			DiagramDockingPanel dock = allDocks.get(i);

			// Scroll this diagram into view so Robot can click and drag its tabs.
			SwingUtilities.invokeAndWait(() -> {
				frame.toFront();
				dock.scrollRectToVisible(new Rectangle(0, 0, Math.max(100, dock.getWidth()), Math.max(100, dock.getHeight())));
				Rectangle r = SwingUtilities.convertRectangle(dock, new Rectangle(0, 0, dock.getWidth(), dock.getHeight()),
						scrollRef[0].getViewport().getView());
				scrollRef[0].getViewport().setViewPosition(new Point(0, Math.max(0, r.y - 20)));
				scrollRef[0].validate();
			});
			robot.delay(250);

			// 1. Check dark-themed white Plan Diagram title, Maximize button, closable stack tabs.
			SwingUtilities.invokeAndWait(() -> {
				DefaultSingleCDockable graphDock = getField(dock, "graphDockable");
				assertNotNull(graphDock.intern().getController(),
						"Diagram " + (diagramIdx + 1) + " graphDockable must have a live DockController");

				List<JComponent> titles = collectByClassNameContains(dock, "SplitDockTitle");
				assertFalse(titles.isEmpty(), "Diagram " + (diagramIdx + 1) + " must have a SplitDockTitle");
				Color fg = titles.get(0).getForeground();
				assertTrue(fg.getRed() > 150 && fg.getGreen() > 150 && fg.getBlue() > 150,
						"Diagram " + (diagramIdx + 1) + " Plan Diagram title must have light/white text in dark theme, was " + fg);

				List<JComponent> miniBtns = collectByClassNameContains(dock, "MiniButton");
				assertFalse(miniBtns.isEmpty(),
						"Diagram " + (diagramIdx + 1) + " must display Maximize MiniButton");

				for (JTabbedPane tp : collectTabbedPanes(dock)) {
					assertEquals(Boolean.TRUE, tp.getClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE),
							"Diagram " + (diagramIdx + 1) + " stack tabs must have close X buttons");
				}
			});

			// 2. Test Maximize / Unmaximize on this diagram.
			SwingUtilities.invokeAndWait(() -> {
				DefaultSingleCDockable graphDock = getField(dock, "graphDockable");
				graphDock.setExtendedMode(ExtendedMode.MAXIMIZED);
				assertEquals(ExtendedMode.MAXIMIZED, graphDock.getExtendedMode(),
						"Diagram " + (diagramIdx + 1) + " should maximize");
				graphDock.setExtendedMode(ExtendedMode.NORMALIZED);
				assertEquals(ExtendedMode.NORMALIZED, graphDock.getExtendedMode(),
						"Diagram " + (diagramIdx + 1) + " should unmaximize");
			});
			robot.delay(150);

			// 3. Real mouse drag: drag "Time Difference Slider" tab into "Properties" tab strip.
			dragTabToTab(robot, dock, "Time Difference Slider", "Properties");
			robot.delay(300);

			SwingUtilities.invokeAndWait(() -> {
				DefaultSingleCDockable propsDock = getField(dock, "propertiesDockable");
				DefaultSingleCDockable timeDock = getField(dock, "timeSliderDockable");
				DockStation inspector = propsDock.intern().getDockParent();
				assertTrue(inspector instanceof StackDockStation,
						"Diagram " + (diagramIdx + 1) + " Properties should be in a StackDockStation");
				assertSame(inspector, timeDock.intern().getDockParent(),
						"Diagram " + (diagramIdx + 1) + ": mouse-dragging Time Difference Slider onto Properties failed");
			});

			// 4. Real mouse drag: drag "Cost Slider" (now alone with a title bar, or still a tab)
			//    into the Properties tab strip.
			dragDockableToTab(robot, dock, "costSliderDockable", "Properties");
			robot.delay(300);

			SwingUtilities.invokeAndWait(() -> {
				DefaultSingleCDockable propsDock = getField(dock, "propertiesDockable");
				DefaultSingleCDockable costDock = getField(dock, "costSliderDockable");
				DockStation inspector = propsDock.intern().getDockParent();
				assertSame(inspector, costDock.intern().getDockParent(),
						"Diagram " + (diagramIdx + 1) + ": mouse-dragging Cost Slider onto Properties failed");
			});
		}
	}

	private static void dragTabToTab(Robot robot, DiagramDockingPanel dock, String srcTitle, String dstTitle)
			throws Exception {
		Point[] pts = new Point[2];
		SwingUtilities.invokeAndWait(() -> {
			pts[0] = tabCenterOnScreen(dock, srcTitle);
			pts[1] = tabCenterOnScreen(dock, dstTitle);
		});
		assertNotNull(pts[0], "Could not find source tab '" + srcTitle + "'");
		assertNotNull(pts[1], "Could not find destination tab '" + dstTitle + "'");
		robotDrag(robot, pts[0], pts[1]);
	}

	private static void dragDockableToTab(Robot robot, DiagramDockingPanel dock, String fieldName, String dstTitle)
			throws Exception {
		Point[] pts = new Point[2];
		SwingUtilities.invokeAndWait(() -> {
			DefaultSingleCDockable src = getField(dock, fieldName);
			if (src.intern().getDockParent() instanceof StackDockStation) {
				pts[0] = tabCenterOnScreen(dock, src.getTitleText());
			} else {
				// Alone in a split leaf: drag from its SplitDockTitle bar.
				Component titleComp = findTitleForDockable(dock, src.getTitleText());
				assertNotNull(titleComp, "Could not find title bar for '" + src.getTitleText() + "'");
				Point loc = titleComp.getLocationOnScreen();
				pts[0] = new Point(loc.x + Math.min(40, titleComp.getWidth() / 2), loc.y + titleComp.getHeight() / 2);
			}
			pts[1] = tabCenterOnScreen(dock, dstTitle);
		});
		assertNotNull(pts[0], "Could not find drag source for " + fieldName);
		assertNotNull(pts[1], "Could not find destination tab '" + dstTitle + "'");
		robotDrag(robot, pts[0], pts[1]);
	}

	private static void robotDrag(Robot robot, Point from, Point to) {
		robot.mouseMove(from.x, from.y);
		robot.delay(80);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(80);
		int steps = 16;
		for (int s = 1; s <= steps; s++) {
			int x = from.x + (to.x - from.x) * s / steps;
			int y = from.y + (to.y - from.y) * s / steps;
			robot.mouseMove(x, y);
			robot.delay(15);
		}
		robot.delay(100);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(120);
	}

	private static Point tabCenterOnScreen(Component root, String title) {
		for (JTabbedPane tp : collectTabbedPanes(root)) {
			for (int i = 0; i < tp.getTabCount(); i++) {
				if (title.equals(tp.getTitleAt(i))) {
					Rectangle bounds = tp.getBoundsAt(i);
					if (bounds != null && tp.isShowing()) {
						Point loc = tp.getLocationOnScreen();
						return new Point(loc.x + bounds.x + bounds.width / 2, loc.y + bounds.y + bounds.height / 2);
					}
				}
			}
		}
		return null;
	}

	private static Component findTitleForDockable(Component root, String title) {
		for (JComponent c : collectByClassNameContains(root, "SplitDockTitle")) {
			if (c instanceof bibliothek.gui.dock.themes.basic.BasicDockTitle bt
					&& bt.getDockable() != null && title.equals(bt.getDockable().getTitleText()) && c.isShowing()) {
				return c;
			}
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static <T> T getField(Object obj, String name) {
		try {
			Field f = obj.getClass().getDeclaredField(name);
			f.setAccessible(true);
			return (T) f.get(obj);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static List<JComponent> collectByClassNameContains(Component root, String frag) {
		List<JComponent> out = new ArrayList<>();
		if (root instanceof JComponent jc && jc.getClass().getSimpleName().contains(frag)) {
			out.add(jc);
		}
		if (root instanceof Container c) {
			for (Component ch : c.getComponents()) {
				out.addAll(collectByClassNameContains(ch, frag));
			}
		}
		return out;
	}

	private static List<JTabbedPane> collectTabbedPanes(Component root) {
		List<JTabbedPane> out = new ArrayList<>();
		if (root instanceof JTabbedPane tp) {
			out.add(tp);
		}
		if (root instanceof Container c) {
			for (Component ch : c.getComponents()) {
				out.addAll(collectTabbedPanes(ch));
			}
		}
		return out;
	}

	private static final class ViewportWidthPanel extends javax.swing.JPanel implements javax.swing.Scrollable {
		ViewportWidthPanel(Component child) {
			super(new BorderLayout());
			add(child, BorderLayout.CENTER);
		}
		@Override public java.awt.Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 32; }
		@Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 128; }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }
		@Override public boolean getScrollableTracksViewportHeight() { return false; }
	}
}
