package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

import bibliothek.gui.dock.SplitDockStation;
import bibliothek.gui.dock.themes.basic.BasicDockTitle;

/**
 * Dump Plan Diagram chrome after Execute: dock titles, scrollbars, split dividers.
 */
public final class DiagramChromeProbe {
	public static void main(String[] args) throws Exception {
		Thread ui = new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps-main");
		ui.setDaemon(false);
		ui.start();

		Robot robot = new Robot();
		Window window = null;
		for (int i = 0; i < 60 && window == null; i++) {
			robot.delay(500);
			window = findPeps();
		}
		if (window == null) {
			System.out.println("NO_WINDOW");
			System.exit(2);
		}
		final Window w = window;
		SwingUtilities.invokeAndWait(() -> {
			((JFrame) w).setBounds(40, 40, 1400, 900);
			w.toFront();
		});
		robot.delay(800);

		String plan = args.length > 0 ? args[0] : "all_cellline_view (copy 2) (json) (3 explains)";
		if (!selectPlan(window, plan)) {
			System.out.println("NO_PLAN");
			System.exit(3);
		}
		System.out.println("SELECTED " + plan);
		robot.delay(1000);

		AbstractButton execute = findButton(window, "Execute");
		if (execute == null) {
			System.out.println("NO_EXECUTE");
			System.exit(4);
		}
		click(robot, execute);
		System.out.println("CLICKED_EXECUTE");

		DiagramDockingPanel diagram = null;
		for (int i = 0; i < 90; i++) {
			robot.delay(1000);
			diagram = findShowing(window, DiagramDockingPanel.class);
			if (diagram != null && diagram.isShowing() && diagram.getHeight() > 200 && diagram.getWidth() > 200) {
				System.out.println("DIAGRAM_READY at tick " + i);
				break;
			}
			System.out.println("waiting tick " + i);
		}

		dumpChrome("BEFORE_ENSURE", window);
		if (diagram != null) {
			final DiagramDockingPanel d = diagram;
			SwingUtilities.invokeAndWait(d::ensureDockTitlesVisible);
			robot.delay(500);
			dumpChrome("AFTER_ENSURE", window);
		}
		System.exit(0);
	}

	private static void dumpChrome(String label, Window window) {
		List<DiagramDockingPanel> diagrams = new ArrayList<>();
		collect(window, DiagramDockingPanel.class, diagrams);
		System.out.println("=== " + label + " diagrams=" + diagrams.size() + " ===");
		int i = 0;
		for (DiagramDockingPanel d : diagrams) {
			i++;
			List<BasicDockTitle> titles = new ArrayList<>();
			collect(d, BasicDockTitle.class, titles);
			List<JScrollPane> scrolls = new ArrayList<>();
			collect(d, JScrollPane.class, scrolls);
			List<SplitDockStation> splits = new ArrayList<>();
			collect(d, SplitDockStation.class, splits);
			System.out.println("D" + i
					+ " showing=" + d.isShowing()
					+ " size=" + d.getWidth() + "x" + d.getHeight()
					+ " titles=" + titles.size()
					+ " showingTitles=" + titles.stream().filter(t -> t.isShowing() && t.getHeight() > 0).count()
					+ " countShowingDockTitles=" + d.countShowingDockTitles()
					+ " stackedProps=" + d.isPropertiesStackedVertically());
			for (BasicDockTitle t : titles) {
				if (!t.isShowing()) {
					continue;
				}
				Rectangle b = t.getBounds();
				String titleText = t.getDockable() == null ? "?" : t.getDockable().getTitleText();
				System.out.println("  TITLE text=" + titleText
						+ " bounds=" + b.x + "," + b.y + " " + b.width + "x" + b.height
						+ " orient=" + t.getOrientation());
			}
			for (JScrollPane sp : scrolls) {
				if (!sp.isShowing()) {
					continue;
				}
				JScrollBar h = sp.getHorizontalScrollBar();
				JScrollBar v = sp.getVerticalScrollBar();
				Component view = sp.getViewport() == null ? null : sp.getViewport().getView();
				Dimension pref = view == null ? null : view.getPreferredSize();
				Dimension viewSize = sp.getViewport() == null ? null : sp.getViewport().getExtentSize();
				System.out.println("  SCROLL size=" + sp.getWidth() + "x" + sp.getHeight()
						+ " viewPref=" + pref
						+ " extent=" + viewSize
						+ " hBar showing=" + (h != null && h.isShowing())
						+ " hVis=" + (h == null ? -1 : h.isVisible())
						+ " hVal=" + (h == null ? -1 : h.getValue())
						+ "/" + (h == null ? -1 : h.getMaximum())
						+ " hExt=" + (h == null ? -1 : h.getVisibleAmount())
						+ " vBar showing=" + (v != null && v.isShowing())
						+ " vVis=" + (v == null ? -1 : v.isVisible())
						+ " vVal=" + (v == null ? -1 : v.getValue())
						+ "/" + (v == null ? -1 : v.getMaximum())
						+ " vExt=" + (v == null ? -1 : v.getVisibleAmount()));
			}
			for (SplitDockStation s : splits) {
				System.out.println("  SPLIT size=" + s.getWidth() + "x" + s.getHeight()
						+ " dividerSize=" + s.getDividerSize()
						+ " dockables=" + s.getDockableCount());
			}
		}
	}

	private static Window findPeps() {
		for (Window w : Window.getWindows()) {
			if (w instanceof JFrame && w.isShowing()
					&& String.valueOf(((JFrame) w).getTitle()).contains("PostgreSQL Explain Plan Studio")) {
				return w;
			}
		}
		return null;
	}

	private static boolean selectPlan(Window window, String exactName) throws Exception {
		JTree tree = find(window, JTree.class);
		if (tree == null) {
			return false;
		}
		boolean[] ok = { false };
		SwingUtilities.invokeAndWait(() -> {
			DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
			TreePath path = findPlanPath(root, exactName, new TreePath(root));
			if (path != null) {
				tree.setSelectionPath(path);
				tree.scrollPathToVisible(path);
				ok[0] = true;
			}
		});
		return ok[0];
	}

	private static TreePath findPlanPath(DefaultMutableTreeNode node, String name, TreePath path) {
		Object uo = node.getUserObject();
		if (uo instanceof PlansTreeNode ptn && ptn.isPlan() && name.equals(ptn.getName())) {
			return path;
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
			TreePath found = findPlanPath(child, name, path.pathByAddingChild(child));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static AbstractButton findButton(Container root, String text) {
		if (root instanceof AbstractButton b && text.equals(b.getText())) {
			return b;
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container child) {
				AbstractButton found = findButton(child, text);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static void click(Robot robot, AbstractButton button) throws Exception {
		java.awt.Point[] p = new java.awt.Point[1];
		SwingUtilities.invokeAndWait(() -> p[0] = button.getLocationOnScreen());
		robot.mouseMove(p[0].x + Math.max(4, button.getWidth() / 2),
				p[0].y + Math.max(4, button.getHeight() / 2));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static <T> T find(Container root, Class<T> type) {
		if (type.isInstance(root)) {
			return type.cast(root);
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container child) {
				T found = find(child, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static <T> T findShowing(Container root, Class<T> type) {
		List<T> all = new ArrayList<>();
		collect(root, type, all);
		for (T t : all) {
			if (t instanceof Component c && c.isShowing()) {
				return t;
			}
		}
		return null;
	}

	private static <T> void collect(Container root, Class<T> type, List<T> out) {
		if (type.isInstance(root)) {
			out.add(type.cast(root));
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container child) {
				collect(child, type, out);
			}
		}
	}
}
