package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import bibliothek.gui.DockStation;
import bibliothek.gui.Dockable;
import bibliothek.gui.dock.StackDockStation;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.common.mode.ExtendedMode;

/**
 * Regression test for multi-EXPLAIN workspaces (e.g. {@code all_cellline_view (copy 2) (json)},
 * which produces 5 explain plan diagrams):
 * <ul>
 *   <li>No "Drag to resize this result..." tooltip on result drag bars.</li>
 *   <li>Every diagram (not just the last) owns its own toolbar, drag bar, and Maximize button.</li>
 *   <li>Maximize / Unmaximize works on every diagram.</li>
 *   <li>Time Difference Slider and Cost Slider tabs can be moved into the Properties / SQL /
 *       JSON Explain Plan stack on every diagram.</li>
 * </ul>
 */
class MultiDiagramDockingRegressionTest {

	private static final int DIAGRAM_COUNT = 5;

	private JFrame frame;

	@AfterEach
	void disposeFrame() throws Exception {
		if (frame != null) {
			JFrame toClose = frame;
			frame = null;
			SwingUtilities.invokeAndWait(toClose::dispose);
		}
	}

	@Test
	void allFiveDiagramsHaveToolbarMaximizeDragBarsNoPopupAndStackableSliders() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());

		List<DiagramDockingPanel> docks = new ArrayList<>();
		BatchResultsHost[] hostRef = new BatchResultsHost[1];

		SwingUtilities.invokeAndWait(() -> {
			BatchResultsHost host = new BatchResultsHost();
			hostRef[0] = host;

			List<BatchResultsHost.BatchGroupModel> groups = new ArrayList<>();
			for (int i = 0; i < DIAGRAM_COUNT; i++) {
				PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
				PlanDiagramToolbar toolbar = PlanDiagramToolbar.createFor(graph);
				final int idx = i + 1;
				DiagramDockingPanel dock = new DiagramDockingPanel(
						graph, toolbar, 48, () -> "EXPLAIN (ANALYZE, FORMAT JSON) SELECT " + idx + ";");
				dock.setExplainPlanText(BatchResultsHost.TAB_JSON_EXPLAIN,
						"[{\"Plan\":{\"Node Type\":\"Result\",\"Actual Total Time\":0.0" + idx + "}}]");
				docks.add(dock);

				BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
				model.label = "EXPLAIN " + idx;
				model.diagramComponent = dock;
				model.planText = "[{\"Plan\":{\"Node Type\":\"Result\"}}]";
				groups.add(model);
			}

			host.showGroups(groups);
			frame = new JFrame("Multi-Diagram Regression");
			frame.setLayout(new BorderLayout());
			frame.add(new JScrollPane(host), BorderLayout.CENTER);
			frame.setSize(1400, 900);
			frame.setVisible(true);
			frame.validate();
		});

		// Let invokeLater layout / syncStackedTitleBars settle.
		flushEdt();

		SwingUtilities.invokeAndWait(() -> {
			BatchResultsHost host = hostRef[0];

			// 1. No "Drag to resize this result..." tooltip on any drag bar, and all 5 drag bars exist.
			List<JComponent> bars = collectBySimpleName(host, "VerticalResizeBar");
			assertEquals(DIAGRAM_COUNT, bars.size(), "Expected one drag bar per diagram group");
			for (int i = 0; i < bars.size(); i++) {
				assertNull(bars.get(i).getToolTipText(),
						"Diagram " + (i + 1) + " drag bar should not have popup tooltip text");
			}

			// 2. Every diagram owns its own distinct, attached toolbar.
			Set<PlanDiagramToolbar> distinctToolbars = new HashSet<>();
			for (int i = 0; i < DIAGRAM_COUNT; i++) {
				DiagramDockingPanel dock = docks.get(i);
				PlanDiagramToolbar tb = dock.getDiagramToolbar();
				assertNotNull(tb, "Diagram " + (i + 1) + " must have a toolbar");
				assertTrue(SwingUtilities.isDescendingFrom(tb, dock),
						"Diagram " + (i + 1) + " toolbar must remain attached inside its own DiagramDockingPanel");
				assertTrue(distinctToolbars.add(tb),
						"Diagram " + (i + 1) + " toolbar must not be shared with another diagram");
			}

			// 3. Every diagram's Plan Diagram dockable has a Maximize button and can maximize/unmaximize.
			for (int i = 0; i < DIAGRAM_COUNT; i++) {
				DiagramDockingPanel dock = docks.get(i);
				DefaultSingleCDockable graphDock = getDockable(dock, "graphDockable");
				assertTrue(graphDock.isMaximizable(), "Diagram " + (i + 1) + " graphDockable must be maximizable");
				assertTrue(graphDock.isTitleShown(), "Diagram " + (i + 1) + " graphDockable title bar must be shown");

				// Check that the Docking Frames title bar actually has at least one MiniButton
				// (the Maximize action button on the Plan Diagram title bar).
				List<JComponent> titleButtons = collectBySimpleNameContains(dock, "MiniButton");
				assertFalse(titleButtons.isEmpty(),
						"Diagram " + (i + 1) + " must display Docking Frames title bar action buttons (Maximize)");

				graphDock.setExtendedMode(ExtendedMode.MAXIMIZED);
				assertEquals(ExtendedMode.MAXIMIZED, graphDock.getExtendedMode(),
						"Diagram " + (i + 1) + " should enter MAXIMIZED mode");
				graphDock.setExtendedMode(ExtendedMode.NORMALIZED);
				assertEquals(ExtendedMode.NORMALIZED, graphDock.getExtendedMode(),
						"Diagram " + (i + 1) + " should return to NORMALIZED mode");
			}

			// 4. On every diagram, Time Difference Slider and Cost Slider can be moved into the
			//    Properties / SQL / JSON Explain Plan StackDockStation.
			for (int i = 0; i < DIAGRAM_COUNT; i++) {
				DiagramDockingPanel dock = docks.get(i);
				DefaultSingleCDockable propsDock = getDockable(dock, "propertiesDockable");
				DefaultSingleCDockable sqlDock = getDockable(dock, "sqlDockable");
				DefaultSingleCDockable planTextDock = getDockable(dock, "planTextDockable");
				DefaultSingleCDockable timeSliderDock = getDockable(dock, "timeSliderDockable");
				DefaultSingleCDockable costSliderDock = getDockable(dock, "costSliderDockable");

				DockStation propsParent = propsDock.intern().getDockParent();
				assertTrue(propsParent instanceof StackDockStation,
						"Diagram " + (i + 1) + " Properties should be in a StackDockStation, was " + propsParent);
				StackDockStation inspectorStack = (StackDockStation) propsParent;

				assertSame(inspectorStack, sqlDock.intern().getDockParent(),
						"Diagram " + (i + 1) + " SQL should share the Properties stack");
				assertSame(inspectorStack, planTextDock.intern().getDockParent(),
						"Diagram " + (i + 1) + " JSON Explain Plan should share the Properties stack");

				// Verify Docking Frames allows dropping both slider dockables into the inspector stack.
				assertTrue(inspectorStack.accept(timeSliderDock.intern()),
						"Diagram " + (i + 1) + " inspector stack must accept Time Difference Slider");
				assertTrue(inspectorStack.accept(costSliderDock.intern()),
						"Diagram " + (i + 1) + " inspector stack must accept Cost Slider");

				// Actually move both slider dockables into the inspector stack.
				moveToStack(timeSliderDock.intern(), inspectorStack);
				moveToStack(costSliderDock.intern(), inspectorStack);

				assertSame(inspectorStack, timeSliderDock.intern().getDockParent(),
						"Diagram " + (i + 1) + " Time Difference Slider should now be in the Properties stack");
				assertSame(inspectorStack, costSliderDock.intern().getDockParent(),
						"Diagram " + (i + 1) + " Cost Slider should now be in the Properties stack");
				assertEquals(5, inspectorStack.getDockableCount(),
						"Diagram " + (i + 1) + " inspector stack should hold all 5 tabs");
			}
		});
	}

	private static void moveToStack(Dockable dockable, StackDockStation target) {
		DockStation oldParent = dockable.getDockParent();
		if (oldParent != null) {
			oldParent.drag(dockable);
		}
		target.drop(dockable);
	}

	private static DefaultSingleCDockable getDockable(DiagramDockingPanel dock, String fieldName) {
		try {
			Field f = DiagramDockingPanel.class.getDeclaredField(fieldName);
			f.setAccessible(true);
			return (DefaultSingleCDockable) f.get(dock);
		} catch (Exception e) {
			throw new AssertionError("Failed to read " + fieldName, e);
		}
	}

	private static List<JComponent> collectBySimpleName(Component root, String simpleName) {
		List<JComponent> out = new ArrayList<>();
		if (root instanceof JComponent jc && simpleName.equals(jc.getClass().getSimpleName())) {
			out.add(jc);
		}
		if (root instanceof Container c) {
			for (Component child : c.getComponents()) {
				out.addAll(collectBySimpleName(child, simpleName));
			}
		}
		return out;
	}

	private static List<JComponent> collectBySimpleNameContains(Component root, String fragment) {
		List<JComponent> out = new ArrayList<>();
		if (root instanceof JComponent jc && jc.getClass().getSimpleName().contains(fragment)) {
			out.add(jc);
		}
		if (root instanceof Container c) {
			for (Component child : c.getComponents()) {
				out.addAll(collectBySimpleNameContains(child, fragment));
			}
		}
		return out;
	}

	private static void flushEdt() throws Exception {
		for (int i = 0; i < 4; i++) {
			SwingUtilities.invokeAndWait(() -> {
			});
			Thread.sleep(50);
		}
	}
}
