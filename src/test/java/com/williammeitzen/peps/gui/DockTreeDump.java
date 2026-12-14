package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

import bibliothek.gui.dock.common.CControl;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.title.DockTitle;

/** Dump docking component tree after Execute (title-loss path). */
public final class DockTreeDump {
	public static void main(String[] args) throws Exception {
		Thread t = new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps");
		t.setDaemon(false);
		t.start();
		Robot r = new Robot();
		Window w = null;
		for (int i = 0; i < 60 && w == null; i++) {
			r.delay(500);
			for (Window x : Window.getWindows()) {
				if (x.isShowing() && x instanceof JFrame f && f.getTitle() != null
						&& f.getTitle().contains("PostgreSQL Explain Plan Studio")) {
					w = x;
				}
			}
		}
		if (w == null) {
			System.out.println("NO_WINDOW");
			System.exit(2);
		}
		final Window win = w;
		SwingUtilities.invokeAndWait(() -> {
			((JFrame) win).setBounds(40, 40, 1280, 820);
			win.toFront();
		});
		r.delay(800);

		JTree tree = find(win, JTree.class);
		SwingUtilities.invokeAndWait(() -> {
			DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
			TreePath path = findPlan(root, "all_cellline_view (copy 2) (json)", new TreePath(root));
			tree.setSelectionPath(path);
		});
		r.delay(800);
		AbstractButton execute = null;
		for (AbstractButton b : collect(win, AbstractButton.class)) {
			if ("Execute".equals(b.getText()) && b.isShowing()) {
				execute = b;
				break;
			}
		}
		Point p = execute.getLocationOnScreen();
		r.mouseMove(p.x + 8, p.y + 8);
		r.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		System.out.println("EXECUTE");

		DiagramDockingPanel diagram = null;
		for (int i = 0; i < 40; i++) {
			r.delay(500);
			diagram = findShowing(win, DiagramDockingPanel.class);
			if (diagram != null && diagram.getHeight() > 200) {
				break;
			}
		}
		final DiagramDockingPanel d = diagram;
		SwingUtilities.invokeAndWait(() -> {
			try {
				dump("BEFORE_ENSURE", d);
				d.ensureDockTitlesVisible();
			} catch (Exception ex) {
				ex.printStackTrace();
			}
		});
		r.delay(400);
		SwingUtilities.invokeAndWait(() -> {
			try {
				dump("AFTER_ENSURE", d);
			} catch (Exception ex) {
				ex.printStackTrace();
			}
		});
		System.exit(0);
	}

	static void dump(String label, DiagramDockingPanel d) throws Exception {
		System.out.println("=== " + label + " size=" + d.getWidth() + "x" + d.getHeight() + " ===");
		CControl control = (CControl) field(d, "control");
		DefaultSingleCDockable graph = (DefaultSingleCDockable) field(d, "graphDockable");
		DefaultSingleCDockable props = (DefaultSingleCDockable) field(d, "propertiesDockable");
		System.out.println("theme=" + control.getThemes().getSelectedKey()
				+ " graph.visible=" + graph.isVisible() + " titleShown=" + graph.isTitleShown()
				+ " props.visible=" + props.isVisible() + " titleShown=" + props.isTitleShown()
				+ " wantProperties=" + field(d, "wantProperties"));
		Map<String, Integer> counts = new TreeMap<>();
		ArrayList<String> titley = new ArrayList<>();
		walk(d, counts, titley);
		System.out.println("classes=" + counts.size());
		for (Map.Entry<String, Integer> e : counts.entrySet()) {
			String k = e.getKey().toLowerCase();
			if (k.contains("title") || k.contains("dock") || e.getKey().contains("CContent")
					|| e.getKey().contains("Split") || e.getKey().contains("Station")
					|| e.getKey().contains("Displayer")) {
				System.out.println("  " + e.getKey() + "=" + e.getValue());
			}
		}
		System.out.println("titley components:");
		for (String s : titley) {
			System.out.println("  " + s);
		}
		Component content = control.getContentArea();
		System.out.println("contentArea showing=" + content.isShowing()
				+ " size=" + content.getWidth() + "x" + content.getHeight()
				+ " parent=" + (content.getParent() == null ? "null" : content.getParent().getClass().getName()));
	}

	static void walk(Container root, Map<String, Integer> counts, ArrayList<String> titley) {
		for (Component c : root.getComponents()) {
			String n = c.getClass().getName();
			counts.merge(n, 1, Integer::sum);
			if (n.toLowerCase().contains("title") || c instanceof DockTitle) {
				String text = "";
				if (c instanceof AbstractButton ab) {
					text = ab.getText();
				} else if (c instanceof JLabel l) {
					text = l.getText();
				}
				titley.add(n + " showing=" + c.isShowing() + " " + c.getWidth() + "x" + c.getHeight()
						+ " text=" + text);
			}
			if (c instanceof Container cont) {
				walk(cont, counts, titley);
			}
		}
	}

	static Object field(Object o, String name) throws Exception {
		Field f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(o);
	}

	@SuppressWarnings("unchecked")
	static <T> T find(Container root, Class<T> type) {
		if (type.isInstance(root)) {
			return (T) root;
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container cont) {
				T f = find(cont, type);
				if (f != null) {
					return f;
				}
			}
		}
		return null;
	}

	static <T> T findShowing(Container root, Class<T> type) {
		for (T t : collect(root, type)) {
			if (t instanceof Component c && c.isShowing()) {
				return t;
			}
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	static <T> List<T> collect(Container root, Class<T> type) {
		ArrayList<T> out = new ArrayList<>();
		if (type.isInstance(root)) {
			out.add((T) root);
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container cont) {
				out.addAll(collect(cont, type));
			}
		}
		return out;
	}

	static TreePath findPlan(DefaultMutableTreeNode node, String exact, TreePath parent) {
		Object uo = node.getUserObject();
		if (uo instanceof PlansTreeNode ptn && ptn.isPlan() && exact.equals(ptn.getName())) {
			return parent;
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
			TreePath found = findPlan(child, exact, parent.pathByAddingChild(child));
			if (found != null) {
				return found;
			}
		}
		return null;
	}
}
