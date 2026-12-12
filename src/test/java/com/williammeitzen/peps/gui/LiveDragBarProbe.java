package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

/**
 * Starts PEPS in-process, selects the cellline plan, Executes, then mouse-drags
 * every batch result bar and reports whether other groups kept their heights.
 */
public final class LiveDragBarProbe {
	public static void main(String[] args) throws Exception {
		Thread ui = new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps-main");
		ui.setDaemon(false);
		ui.start();

		Robot robot = new Robot();
		robot.setAutoDelay(12);

		Window window = null;
		for (int i = 0; i < 60 && window == null; i++) {
			robot.delay(500);
			window = findPeps();
		}
		if (window == null) {
			System.out.println("NO_WINDOW");
			System.exit(2);
		}
		window.toFront();
		robot.delay(500);

		// Exact title only — not "all_cellline_view (copy 2) (json) 2".
		final String exactPlan = "all_cellline_view (copy 2) (json)";
		if (!selectPlan(window, exactPlan)) {
			System.out.println("NO_PLAN exact=" + exactPlan);
			System.exit(3);
		}
		System.out.println("SELECTED_PLAN=" + exactPlan);
		robot.delay(800);

		AbstractButton execute = findButton(window, "Execute");
		if (execute == null) {
			System.out.println("NO_EXECUTE");
			System.exit(4);
		}
		click(robot, execute);
		System.out.println("CLICKED_EXECUTE");

		BatchResultsHost host = null;
		int[] stable = null;
		for (int i = 0; i < 120; i++) {
			robot.delay(1000);
			host = findHost(window);
			int count = host == null ? 0 : host.getGroupCount();
			int[] now = host == null || count == 0 ? null : heights(host);
			boolean hasDiagram = now != null && java.util.Arrays.stream(now).anyMatch(h -> h >= 400);
			System.out.println("waiting groups=" + count + " heights=" + (now == null ? "[]" : toString(now)));
			if (count >= 3 && hasDiagram) {
				if (stable != null && java.util.Arrays.equals(stable, now)) {
					break;
				}
				stable = now;
			} else {
				stable = null;
			}
		}
		if (host == null || host.getGroupCount() < 1) {
			System.out.println("NO_GROUPS");
			System.exit(5);
		}
		System.out.println("STABLE groups=" + host.getGroupCount() + " heights=" + toString(heights(host)));

		if (!assertResizeCursors(host)) {
			System.out.println("FAIL_NO_RESIZE_CURSOR");
			System.exit(7);
		}

		final Window pepsWindow = window;
		SwingUtilities.invokeAndWait(() -> {
			if (pepsWindow instanceof JFrame) {
				((JFrame) pepsWindow).setSize(1100, 700);
				pepsWindow.validate();
			}
		});
		robot.delay(300);

		JScrollPane outer = findOuterScroll(pepsWindow);
		if (outer == null) {
			System.out.println("NO_OUTER_SCROLL");
			System.exit(6);
		}

		boolean ok = true;
		// Drag every bar far down in chunks so the pointer stays on-screen.
		for (int index = 0; index < host.getGroupCount(); index++) {
			int[] before = heights(host);
			int grow = index == 1 ? 1000 : 800;
			dragBarFar(robot, host, outer, index, grow);
			int[] afterDown = heights(host);
			boolean downOk = afterDown[index] >= before[index] + grow - 60
					&& othersSame(before, afterDown, index);
			System.out.println("dragFarDown group=" + (index + 1) + " before=" + before[index]
					+ " after=" + afterDown[index] + " ok=" + downOk);
			ok &= downOk;
		}

		robot.delay(200);
		boolean scrolled = scrollable(outer);
		System.out.println("outerScrollbarAfterGrow visible=" + scrolled
				+ " max=" + barMax(outer) + " extent=" + barExtent(outer)
				+ " heights=" + toString(heights(host)));
		ok &= scrolled;
		if (!scrolled) {
			System.out.println("FAIL_NO_OUTER_SCROLLBAR");
		}

		// Drag every bar far up again; later groups must keep their heights.
		for (int index = 0; index < host.getGroupCount(); index++) {
			int[] before = heights(host);
			dragBarFar(robot, host, outer, index, -700);
			int[] afterUp = heights(host);
			boolean upOk = afterUp[index] <= Math.max(36, before[index] - 450)
					&& othersSame(before, afterUp, index);
			System.out.println("dragFarUp group=" + (index + 1) + " before=" + before[index]
					+ " after=" + afterUp[index] + " ok=" + upOk);
			ok &= upOk;
		}

		System.out.println(ok ? "PASS" : "FAIL");
		System.out.println("DONE heights=" + toString(heights(host))
				+ " outerStillScrollable=" + scrollable(outer));
		System.exit(ok ? 0 : 1);
	}

	private static boolean scrollable(JScrollPane scroll) throws Exception {
		boolean[] value = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			JScrollBar bar = scroll.getVerticalScrollBar();
			value[0] = bar.getMaximum() > bar.getVisibleAmount() + 8;
		});
		return value[0];
	}

	private static int barMax(JScrollPane scroll) throws Exception {
		int[] value = new int[1];
		SwingUtilities.invokeAndWait(() -> value[0] = scroll.getVerticalScrollBar().getMaximum());
		return value[0];
	}

	private static int barExtent(JScrollPane scroll) throws Exception {
		int[] value = new int[1];
		SwingUtilities.invokeAndWait(() -> value[0] = scroll.getVerticalScrollBar().getVisibleAmount());
		return value[0];
	}

	/** Workspace scroll that wraps the SQL editor + batch results column. */
	private static JScrollPane findOuterScroll(Component root) {
		List<JScrollPane> panes = new ArrayList<>();
		collectScrolls(root, panes);
		for (JScrollPane pane : panes) {
			if (containsEditorColumn(pane.getViewport().getView())) {
				return pane;
			}
		}
		return null;
	}

	private static boolean containsEditorColumn(Component component) {
		if (component == null) {
			return false;
		}
		if (component.getClass().getName().endsWith("EditorColumn")) {
			return true;
		}
		if (component instanceof Container) {
			for (Component child : ((Container) component).getComponents()) {
				if (containsEditorColumn(child)) {
					return true;
				}
			}
		}
		return false;
	}

	private static void collectScrolls(Component component, List<JScrollPane> panes) {
		if (component instanceof JScrollPane) {
			panes.add((JScrollPane) component);
		}
		if (component instanceof Container) {
			for (Component child : ((Container) component).getComponents()) {
				collectScrolls(child, panes);
			}
		}
	}

	private static boolean selectPlan(Window window, String name) throws Exception {
		boolean[] found = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			JTree tree = findTree(window);
			if (tree == null) {
				return;
			}
			TreePath path = findPath(tree, name);
			if (path == null) {
				return;
			}
			tree.setSelectionPath(path);
			tree.scrollPathToVisible(path);
			found[0] = true;
		});
		return found[0];
	}

	private static TreePath findPath(JTree tree, String name) {
		Object root = tree.getModel().getRoot();
		if (!(root instanceof TreeNode)) {
			return null;
		}
		return findPath(tree, new TreePath(root), (TreeNode) root, name);
	}

	private static TreePath findPath(JTree tree, TreePath parent, TreeNode node, String name) {
		String text = node.toString();
		if (node instanceof DefaultMutableTreeNode) {
			Object user = ((DefaultMutableTreeNode) node).getUserObject();
			if (user != null) {
				text = user.toString();
			}
		}
		if (text != null && text.equals(name)) {
			return parent;
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			TreeNode child = node.getChildAt(i);
			TreePath found = findPath(tree, parent.pathByAddingChild(child), child, name);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static Window findPeps() {
		for (Window window : Window.getWindows()) {
			if (!window.isShowing()) {
				continue;
			}
			String title = window instanceof JFrame ? ((JFrame) window).getTitle() : "";
			if (title != null && title.toLowerCase().contains("explain")) {
				return window;
			}
		}
		return null;
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point[] point = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point origin = component.getLocationOnScreen();
			point[0] = new Point(origin.x + Math.max(8, component.getWidth() / 2),
					origin.y + Math.max(4, component.getHeight() / 2));
		});
		robot.mouseMove(point[0].x, point[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static boolean assertResizeCursors(BatchResultsHost host) throws Exception {
		boolean[] ok = new boolean[] { true };
		SwingUtilities.invokeAndWait(() -> {
			List<JComponent> bars = dragBars(host);
			System.out.println("dragBarsFound=" + bars.size());
			for (int i = 0; i < bars.size(); i++) {
				JComponent bar = bars.get(i);
				int type = bar.getCursor().getType();
				boolean resize = type == java.awt.Cursor.N_RESIZE_CURSOR
						|| type == java.awt.Cursor.S_RESIZE_CURSOR;
				Point origin = bar.getLocationOnScreen();
				int midX = origin.x + Math.max(8, bar.getWidth() / 2);
				int midY = origin.y + Math.max(1, bar.getHeight() / 2);
				Window window = SwingUtilities.getWindowAncestor(bar);
				Component deepest = window == null ? null
						: SwingUtilities.getDeepestComponentAt(window,
								midX - window.getLocationOnScreen().x,
								midY - window.getLocationOnScreen().y);
				System.out.println("barCursor index=" + i + " type=" + type + " class="
						+ bar.getClass().getSimpleName() + " size=" + bar.getWidth() + "x" + bar.getHeight()
						+ " deepest=" + (deepest == null ? "null" : deepest.getClass().getSimpleName()));
				if (!resize || bar.getHeight() < 10 || bar.getWidth() < 40) {
					ok[0] = false;
				}
				if (deepest != bar && !(deepest instanceof VerticalResizeBar)) {
					System.out.println("barCovered index=" + i + " by="
							+ (deepest == null ? "null" : deepest.getClass().getName()));
					ok[0] = false;
				}
			}
			if (bars.size() < host.getGroupCount()) {
				ok[0] = false;
			}
		});
		return ok[0];
	}

	/** Mouse-drag in short strokes until the group reaches the target height. */
	private static void dragBarFar(Robot robot, BatchResultsHost host, JScrollPane outer, int index, int dy)
			throws Exception {
		int start = heights(host)[index];
		int target = Math.max(36, start + dy);
		for (int guard = 0; guard < 50; guard++) {
			int now = heights(host)[index];
			int need = target - now;
			if (Math.abs(need) <= 30) {
				return;
			}
			int step = Math.min(200, Math.abs(need));
			if (need < 0) {
				step = -step;
			}
			dragBar(robot, host, outer, index, step);
			if (heights(host)[index] == now) {
				System.out.println("dragStuck group=" + (index + 1) + " height=" + now + " need=" + need);
				return;
			}
		}
	}

	private static void dragBar(Robot robot, BatchResultsHost host, JScrollPane outer, int index, int dy)
			throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			List<JComponent> bars = dragBars(host);
			if (index >= bars.size()) {
				return;
			}
			JComponent bar = bars.get(index);
			Component view = outer.getViewport().getView();
			Point barInView = SwingUtilities.convertPoint(bar, 0, 0, view);
			int viewH = Math.max(120, outer.getViewport().getExtentSize().height);
			int targetY;
			if (dy < 0) {
				// Pin the bar near the bottom of the viewport so there is room to drag up.
				targetY = Math.max(0, barInView.y - (viewH - 60));
			} else {
				// Pin the bar near the top of the viewport so there is room to drag down.
				targetY = Math.max(0, barInView.y - 50);
			}
			int maxY = Math.max(0, view.getHeight() - viewH);
			outer.getViewport().setViewPosition(new Point(0, Math.min(targetY, maxY)));
			outer.validate();
			host.revalidate();
		});
		robot.delay(200);
		Point[] point = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			JComponent bar = dragBars(host).get(index);
			Point origin = bar.getLocationOnScreen();
			point[0] = new Point(origin.x + Math.min(220, Math.max(12, bar.getWidth() / 3)),
					origin.y + Math.max(1, bar.getHeight() / 2));
		});
		int x = point[0].x;
		int y = point[0].y;
		int screenH = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
				.getDefaultScreenDevice().getDisplayMode().getHeight();
		int clampedDy = dy;
		if (y + clampedDy > screenH - 8) {
			clampedDy = screenH - 8 - y;
		}
		if (y + clampedDy < 8) {
			clampedDy = 8 - y;
		}
		System.out.println("dragBar index=" + index + " screen=" + x + "," + y + " dy=" + clampedDy
				+ " requested=" + dy);
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			int steps = Math.max(10, Math.abs(clampedDy) / 8);
			for (int i = 1; i <= steps; i++) {
				robot.mouseMove(x, y + (clampedDy * i / steps));
				robot.delay(14);
			}
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
		}
		robot.delay(150);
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

	private static boolean othersSame(int[] before, int[] after, int changed) {
		for (int i = 0; i < before.length; i++) {
			if (i != changed && before[i] != after[i]) {
				return false;
			}
		}
		return true;
	}

	private static String toString(int[] values) {
		StringBuilder builder = new StringBuilder("[");
		for (int i = 0; i < values.length; i++) {
			if (i > 0) {
				builder.append(", ");
			}
			builder.append(values[i]);
		}
		return builder.append(']').toString();
	}

	private static AbstractButton findButton(Component root, String text) {
		if (root instanceof AbstractButton) {
			AbstractButton button = (AbstractButton) root;
			if (text.equals(button.getText())) {
				return button;
			}
		}
		if (root instanceof Container) {
			for (Component child : ((Container) root).getComponents()) {
				AbstractButton found = findButton(child, text);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static JTree findTree(Component root) {
		if (root instanceof JTree) {
			return (JTree) root;
		}
		if (root instanceof Container) {
			for (Component child : ((Container) root).getComponents()) {
				JTree found = findTree(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static BatchResultsHost findHost(Component root) {
		if (root instanceof BatchResultsHost) {
			return (BatchResultsHost) root;
		}
		if (root instanceof Container) {
			for (Component child : ((Container) root).getComponents()) {
				BatchResultsHost found = findHost(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static List<JComponent> dragBars(Component root) {
		List<JComponent> bars = new ArrayList<>();
		collect(root, bars);
		return bars;
	}

	private static void collect(Component component, List<JComponent> bars) {
		if (component instanceof VerticalResizeBar) {
			String tip = ((JComponent) component).getToolTipText();
			if (tip != null && tip.contains("this result")) {
				bars.add((JComponent) component);
			}
		} else if (component instanceof JComponent) {
			String tip = ((JComponent) component).getToolTipText();
			if (tip != null && tip.startsWith("Drag to resize this result")) {
				bars.add((JComponent) component);
			}
		}
		if (component instanceof Container) {
			for (Component child : ((Container) component).getComponents()) {
				collect(child, bars);
			}
		}
	}
}
