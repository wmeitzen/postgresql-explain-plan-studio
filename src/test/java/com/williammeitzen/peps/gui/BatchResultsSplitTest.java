package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Each query result keeps its own height. Dragging one bar does not resize the others.
 * Many batches scroll in the outer pane.
 */
class BatchResultsSplitTest {

	private JFrame frame;

	@AfterEach
	void tearDown() throws Exception {
		if (frame != null) {
			SwingUtilities.invokeAndWait(() -> {
				frame.dispose();
				frame = null;
			});
		}
	}

	@Test
	void mouseDragMovesOnlyThatQuery() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		Robot robot = new Robot();
		robot.setAutoDelay(12);
		for (int count = 1; count <= 10; count++) {
			dragBarsFor(robot, count);
		}
	}

	private void dragBarsFor(Robot robot, int count) throws Exception {
		BatchResultsHost[] hostBox = new BatchResultsHost[1];
		JScrollPane[] scrollBox = new JScrollPane[1];
		SwingUtilities.invokeAndWait(() -> {
			if (frame != null) {
				frame.dispose();
			}
			hostBox[0] = new BatchResultsHost();
			hostBox[0].showGroups(models(count));
			scrollBox[0] = new JScrollPane(hostBox[0]);
			frame = new JFrame("drag-" + count);
			frame.setContentPane(scrollBox[0]);
			frame.setSize(1100, 760);
			frame.setLocation(40, 40);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.validate();
		});
		BatchResultsHost host = hostBox[0];
		int[] before = heights(host);
		dragBar(robot, scrollBox[0], host, 0, 140);
		assertNear(before[0] + 140, host.getGroupHeight(0), count + " drag down query 1");
		assertOthersUnchanged(before, host, 0, count + " drag down query 1");
		int afterDown = host.getGroupHeight(0);
		dragBar(robot, scrollBox[0], host, 0, -90);
		assertNear(afterDown - 90, host.getGroupHeight(0), count + " drag up query 1");
		assertOthersUnchanged(before, host, 0, count + " drag up query 1");
		if (count >= 4) {
			int diagram = 3;
			int[] mid = heights(host);
			dragBar(robot, scrollBox[0], host, diagram, 260);
			assertNear(mid[diagram] + 260, host.getGroupHeight(diagram), count + " drag down diagram");
			assertOthersUnchanged(mid, host, diagram, count + " drag down diagram");
			int tall = host.getGroupHeight(diagram);
			dragBar(robot, scrollBox[0], host, diagram, -400);
			assertNear(Math.max(36, tall - 400), host.getGroupHeight(diagram), count + " drag up diagram");
			assertOthersUnchanged(mid, host, diagram, count + " drag up diagram");
		}
		System.out.println(count + " queries mouse-dragged; heights " + java.util.Arrays.toString(heights(host)));
	}

	private void dragBar(Robot robot, JScrollPane scroll, BatchResultsHost host, int index, int dy) throws Exception {
		robot.delay(250);
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			JComponent bar = dragBars(scroll).get(index);
			Point barScreen = bar.getLocationOnScreen();
			Point viewScreen = scroll.getViewport().getLocationOnScreen();
			int viewHeight = scroll.getViewport().getHeight();
			boolean visible = barScreen.y >= viewScreen.y + 8 && barScreen.y + bar.getHeight() <= viewScreen.y + viewHeight - 8;
			Point viewPosition = scroll.getViewport().getViewPosition();
			if (!visible) {
				int delta = barScreen.y - (viewScreen.y + 90);
				viewPosition = new Point(0, Math.max(0, viewPosition.y + delta));
				scroll.getViewport().setViewPosition(viewPosition);
				scroll.validate();
				barScreen = bar.getLocationOnScreen();
				viewScreen = scroll.getViewport().getLocationOnScreen();
				viewPosition = scroll.getViewport().getViewPosition();
			}
			if (dy < 0 && barScreen.y < -dy + 40) {
				int target = Math.min(viewScreen.y + viewHeight - 30, -dy + 40);
				int delta = barScreen.y - target;
				scroll.getViewport().setViewPosition(new Point(0, Math.max(0, viewPosition.y + delta)));
				scroll.validate();
			}
		});
		robot.waitForIdle();
		Point[] point = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			JComponent bar = dragBars(scroll).get(index);
			Point origin = bar.getLocationOnScreen();
			point[0] = new Point(origin.x + Math.min(180, Math.max(8, bar.getWidth() / 3)),
					origin.y + bar.getHeight() / 2);
		});
		int x = point[0].x;
		int y = point[0].y;
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			int steps = Math.max(8, Math.abs(dy) / 10);
			for (int i = 1; i <= steps; i++) {
				robot.mouseMove(x, y + (dy * i / steps));
				robot.waitForIdle();
			}
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
		}
		SwingUtilities.invokeAndWait(host::revalidate);
	}

	private static int[] heights(BatchResultsHost host) throws Exception {
		int[] values = new int[host.getGroupCount()];
		SwingUtilities.invokeAndWait(() -> {
			for (int i = 0; i < values.length; i++) {
				values[i] = host.getGroupHeight(i);
			}
		});
		return values;
	}

	private static void assertNear(int expected, int actual, String label) {
		assertTrue(Math.abs(expected - actual) <= 4, label + " expected " + expected + " but was " + actual);
	}

	private static void assertOthersUnchanged(int[] before, BatchResultsHost host, int changed, String label)
			throws Exception {
		int[] after = heights(host);
		for (int i = 0; i < before.length; i++) {
			if (i != changed) {
				assertEquals(before[i], after[i], label + " changed query " + (i + 1));
			}
		}
	}

	private static List<JComponent> dragBars(Component root) {
		List<JComponent> bars = new ArrayList<>();
		collectDragBars(root, bars);
		return bars;
	}

	private static void collectDragBars(Component component, List<JComponent> bars) {
		if (component instanceof JComponent) {
			String tip = ((JComponent) component).getToolTipText();
			if (tip != null && tip.startsWith("Drag to resize")) {
				bars.add((JComponent) component);
			}
		}
		if (component instanceof Container) {
			for (Component child : ((Container) component).getComponents()) {
				collectDragBars(child, bars);
			}
		}
	}

	@Test
	void oneThroughTenQueriesResizeIndependentlyAndScroll() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		for (int count = 1; count <= 10; count++) {
			show(count);
		}
	}

	private void show(int count) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			BatchResultsHost host = new BatchResultsHost();
			host.showGroups(models(count));
			JScrollPane scroll = new JScrollPane(host);
			frame = new JFrame("queries-" + count);
			frame.setContentPane(scroll);
			frame.setSize(1100, 420);
			frame.setVisible(true);
			frame.validate();

			int[] before = new int[count];
			for (int i = 0; i < count; i++) {
				before[i] = host.getGroupHeight(i);
			}
			int target = count / 2;
			int grown = before[target] + 700;
			host.setGroupHeight(target, grown);
			assertEquals(grown, host.getGroupHeight(target));
			for (int i = 0; i < count; i++) {
				if (i != target) {
					assertEquals(before[i], host.getGroupHeight(i),
							count + " queries: resizing " + target + " changed " + i);
				}
			}
			host.setGroupHeight(target, 40);
			assertEquals(40, host.getGroupHeight(target),
					count + " queries: short height was clamped above 40");
			for (int i = 0; i < count; i++) {
				if (i != target) {
					assertEquals(before[i], host.getGroupHeight(i));
				}
			}
			if (count >= 4) {
				assertTrue(scroll.getVerticalScrollBar().getMaximum() > scroll.getVerticalScrollBar().getVisibleAmount(),
						count + " queries should scroll");
			}
		});
	}

	private static List<BatchResultsHost.BatchGroupModel> models(int count) {
		List<BatchResultsHost.BatchGroupModel> models = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
			int kind = i % 4;
			if (kind == 0) {
				model.label = (i + 1) + "  set search_path = mgd, public";
				model.statusOnly = true;
				model.statusMessage = "SET 0";
			} else if (kind == 1) {
				model.label = (i + 1) + "  insert into orders";
				model.statusOnly = true;
				model.statusMessage = "INSERT 0 3";
			} else if (kind == 2) {
				model.label = (i + 1) + "  delete from orders";
				model.statusOnly = true;
				model.statusMessage = "DELETE 1";
			} else {
				model.label = (i + 1) + "  explain all_cellline_view";
				model.planText = "{ \"Plan\": { \"Node Type\": \"Hash Join\", \"Relation Name\": \"all_cellline\" } }";
				model.planTabTitle = "JSON Explain Plan";
				model.showDiagramTab = true;
				model.selectTab = "Diagram";
			}
			models.add(model);
		}
		return models;
	}
}
