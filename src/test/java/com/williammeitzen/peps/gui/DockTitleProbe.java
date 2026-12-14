package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

import bibliothek.gui.dock.common.CControl;
import bibliothek.gui.dock.themes.basic.BasicDockTitle;

/** Select cellline, Execute, dump dock titles (the path that was losing title bars). */
public final class DockTitleProbe {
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
			((JFrame) w).setBounds(40, 40, 1280, 820);
			w.toFront();
		});
		robot.delay(500);

		String cellline = "all_cellline_view (copy 2) (json)";
		if (!selectPlan(window, cellline)) {
			System.out.println("NO_PLAN");
			System.exit(3);
		}
		System.out.println("SELECTED " + cellline);
		robot.delay(800);

		AbstractButton execute = findButton(window, "Execute");
		if (execute == null) {
			System.out.println("NO_EXECUTE");
			System.exit(4);
		}
		click(robot, execute);
		System.out.println("CLICKED_EXECUTE");

		DiagramDockingPanel diagram = null;
		for (int i = 0; i < 120; i++) {
			robot.delay(1000);
			diagram = findShowing(window, DiagramDockingPanel.class);
			dump("tick" + i, window);
			if (diagram != null && diagram.isShowing() && diagram.getHeight() > 200) {
				List<BasicDockTitle> titles = new ArrayList<>();
				collectBasicTitles(diagram, titles);
				long showing = titles.stream().filter(t -> t.isShowing() && t.getHeight() > 0).count();
				System.out.println("DIAGRAM_READY titlesShowing=" + showing);
				if (showing > 0 || i >= 15) {
					break;
				}
			}
		}

		dump("FINAL", window);
		DiagramDockingPanel d = findShowing(window, DiagramDockingPanel.class);
		if (d != null) {
			SwingUtilities.invokeAndWait(d::ensureDockTitlesVisible);
			robot.delay(500);
			dump("AFTER_ENSURE", window);
		}

		// Keep open for computer-use drag of Properties title.
		robot.delay(90_000);
		System.exit(0);
	}

	private static void dump(String label, Window window) {
		List<DiagramDockingPanel> diagrams = new ArrayList<>();
		collect(window, DiagramDockingPanel.class, diagrams);
		System.out.println("=== " + label + " panels=" + diagrams.size() + " ===");
		int i = 0;
		for (DiagramDockingPanel d : diagrams) {
			i++;
			try {
				CControl control = (CControl) field(d, "control");
				List<BasicDockTitle> titles = new ArrayList<>();
				collectBasicTitles(d, titles);
				int showing = 0;
				for (BasicDockTitle t : titles) {
					if (t.isShowing() && t.getHeight() > 0) {
						showing++;
					}
				}
				System.out.println("D" + i
						+ " showing=" + d.isShowing()
						+ " size=" + d.getWidth() + "x" + d.getHeight()
						+ " theme=" + control.getThemes().getSelectedKey()
						+ " basicTitles=" + titles.size()
						+ " showingTitles=" + showing);
			} catch (Exception ex) {
				System.out.println("D" + i + " ERR " + ex);
			}
		}
	}

	private static void collectBasicTitles(Container root, List<BasicDockTitle> out) {
		for (Component c : root.getComponents()) {
			if (c instanceof BasicDockTitle) {
				out.add((BasicDockTitle) c);
			}
			if (c instanceof Container) {
				collectBasicTitles((Container) c, out);
			}
		}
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

	private static TreePath findPlanPath(DefaultMutableTreeNode node, String exact, TreePath parent) {
		Object uo = node.getUserObject();
		if (uo instanceof PlansTreeNode ptn && ptn.isPlan() && exact.equals(ptn.getName())) {
			return parent;
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
			TreePath found = findPlanPath(child, exact, parent.pathByAddingChild(child));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static void click(Robot robot, Component c) {
		var p = c.getLocationOnScreen();
		robot.mouseMove(p.x + Math.max(4, c.getWidth() / 2), p.y + Math.max(4, c.getHeight() / 2));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static AbstractButton findButton(Container root, String text) {
		List<AbstractButton> buttons = new ArrayList<>();
		collect(root, AbstractButton.class, buttons);
		for (AbstractButton b : buttons) {
			if (text.equals(b.getText()) && b.isShowing()) {
				return b;
			}
		}
		return null;
	}

	private static Object field(Object o, String name) throws Exception {
		Field f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(o);
	}

	@SuppressWarnings("unchecked")
	private static <T> T find(Container root, Class<T> type) {
		if (type.isInstance(root)) {
			return (T) root;
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container) {
				T found = find((Container) c, type);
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

	@SuppressWarnings("unchecked")
	private static <T> void collect(Container root, Class<T> type, List<T> out) {
		if (type.isInstance(root)) {
			out.add((T) root);
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container) {
				collect((Container) c, type, out);
			}
		}
	}

	private static Window findPeps() {
		for (Window w : Window.getWindows()) {
			if (w.isShowing() && w instanceof JFrame) {
				String t = ((JFrame) w).getTitle();
				if (t != null && t.contains("PostgreSQL Explain Plan Studio")) {
					return w;
				}
			}
		}
		return null;
	}
}
