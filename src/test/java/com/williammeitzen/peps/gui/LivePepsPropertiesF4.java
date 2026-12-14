package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

import bibliothek.gui.dock.common.CLocation;
import bibliothek.gui.dock.common.DefaultSingleCDockable;

/**
 * Real PEPS app: sample JSON diagram, F4 x8, drag Properties to N/S/W/E, F4 after each.
 */
public final class LivePepsPropertiesF4 {
	public static void main(String[] args) throws Exception {
		Thread ui = new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps-main");
		ui.setDaemon(false);
		ui.start();

		Robot robot = new Robot();
		robot.setAutoDelay(20);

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
		robot.delay(600);

		FormPanel form = findForm(window);
		if (form == null) {
			System.out.println("NO_FORM");
			System.exit(3);
		}

		SwingUtilities.invokeAndWait(form::addSampleJsonPlan);
		System.out.println("CREATED_SAMPLE");
		robot.delay(800);

		PlanSourcePanel source = findSource(window);
		if (source == null) {
			System.out.println("NO_SOURCE");
			System.exit(4);
		}
		SwingUtilities.invokeAndWait(() -> {
			try {
				java.lang.reflect.Method m = PlanSourcePanel.class
						.getDeclaredMethod("showPastedPlanDiagram", boolean.class);
				m.setAccessible(true);
				m.invoke(source, Boolean.FALSE);
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
		});
		System.out.println("INVOKED_SHOW_PASTED_DIAGRAM");
		robot.delay(800);

		// Prefer the Diagram results tab if present.
		clickTabContaining(window, "Diagram");
		robot.delay(400);

		DiagramDockingPanel diagram = null;
		for (int i = 0; i < 40 && diagram == null; i++) {
			robot.delay(250);
			diagram = findDiagram(window);
		}
		if (diagram == null) {
			System.out.println("NO_DIAGRAM");
			listButtons(window);
			System.exit(5);
		}
		System.out.println("FOUND_DIAGRAM visibleProps=" + diagram.isPropertiesVisible());

		if (window instanceof JFrame) {
			final Window w = window;
			SwingUtilities.invokeAndWait(() -> {
				// Keep on primary monitor so computer-use screenshots can see it.
				((JFrame) w).setBounds(40, 40, 1280, 800);
				w.validate();
			});
		}
		robot.delay(500);
		window.toFront();

		boolean ok = assertRight("initial", diagram);
		if (!ok) {
			System.exit(6);
		}

		for (int i = 1; i <= 8; i++) {
			pressF4(robot);
			robot.delay(450);
			boolean expectVisible = (i % 2) == 0;
			DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
			if (props.isVisible() != expectVisible) {
				System.out.println("FAIL F4#" + i + " visible=" + props.isVisible()
						+ " expected=" + expectVisible);
				System.exit(7);
			}
			if (expectVisible && !assertRight("F4#" + i, diagram)) {
				System.exit(8);
			}
			if (!expectVisible) {
				System.out.println("F4#" + i + ": hidden (ok)");
			}
		}

		String[] places = { "north", "south", "west", "east" };
		for (String place : places) {
			final DiagramDockingPanel d = diagram;
			final String p = place;
			SwingUtilities.invokeAndWait(() -> {
				try {
					moveProperties(d, p);
				} catch (Exception ex) {
					throw new RuntimeException(ex);
				}
			});
			robot.delay(500);
			System.out.println("MOVED_" + place + " " + describe(diagram));

			pressF4(robot);
			robot.delay(400);
			if (dock(diagram, "propertiesDockable").isVisible()) {
				System.out.println("FAIL hide from " + place);
				System.exit(9);
			}
			System.out.println("F4_hide_from_" + place + ": ok");

			pressF4(robot);
			robot.delay(500);
			if (!dock(diagram, "propertiesDockable").isVisible()) {
				System.out.println("FAIL show after " + place);
				System.exit(10);
			}
			System.out.println("F4_show_after_" + place + " " + describe(diagram));

			dragTitleTowardGraph(robot, diagram);
			robot.delay(400);
			System.out.println("DRAG_after_" + place + " " + describe(diagram));
		}

		System.out.println("PASS");
		// Keep real app open for computer-use / manual confirm (do not System.exit).
		robot.delay(120_000);
	}

	private static void moveProperties(DiagramDockingPanel diagram, String place) throws Exception {
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		bibliothek.gui.dock.common.CControl control =
				(bibliothek.gui.dock.common.CControl) field(diagram, "control");
		var area = control.getContentArea();
		CLocation loc;
		switch (place) {
			case "north":
				loc = CLocation.base(area).normalNorth(0.35);
				break;
			case "south":
				loc = CLocation.base(area).normalSouth(0.35);
				break;
			case "west":
				loc = CLocation.base(area).normalWest(0.30);
				break;
			default:
				loc = CLocation.base(area).normalEast(0.30);
				break;
		}
		props.setLocation(loc);
		props.setVisible(true);
	}

	private static void dragTitleTowardGraph(Robot robot, DiagramDockingPanel diagram) throws Exception {
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		DefaultSingleCDockable graph = dock(diagram, "graphDockable");
		Component title = findTitleBar(props.getContentPane());
		if (title == null || !title.isShowing()) {
			System.out.println("drag: no title");
			return;
		}
		Point o = title.getLocationOnScreen();
		int fromX = o.x + Math.max(24, title.getWidth() / 3);
		int fromY = o.y + Math.max(4, title.getHeight() / 2);
		Point g = graph.getContentPane().getLocationOnScreen();
		int toX = g.x + Math.max(40, graph.getContentPane().getWidth() / 2);
		int toY = g.y + 20;
		robot.mouseMove(fromX, fromY);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(60);
		for (int i = 1; i <= 8; i++) {
			int x = fromX + (toX - fromX) * i / 8;
			int y = fromY + (toY - fromY) * i / 8;
			robot.mouseMove(x, y);
			robot.delay(30);
		}
		robot.delay(80);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static Component findTitleBar(Component content) {
		Container parent = content == null ? null : content.getParent();
		for (int depth = 0; parent != null && depth < 14; depth++, parent = parent.getParent()) {
			for (Component child : parent.getComponents()) {
				String name = child.getClass().getName();
				if (name.contains("DockTitle") || name.contains("BasicDockTitle")
						|| name.contains("CDockTitle")) {
					return child;
				}
				Rectangle r = child.getBounds();
				if (child.isShowing() && r.height > 0 && r.height <= 30 && r.width > 60) {
					return child;
				}
			}
		}
		return null;
	}

	private static boolean assertRight(String when, DiagramDockingPanel diagram) throws Exception {
		String line = describe(diagram);
		System.out.println(when + ": " + line);
		DefaultSingleCDockable graph = dock(diagram, "graphDockable");
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		if (!props.isVisible()) {
			return false;
		}
		int gx = graph.getContentPane().getLocationOnScreen().x;
		int px = props.getContentPane().getLocationOnScreen().x;
		int gy = graph.getContentPane().getLocationOnScreen().y;
		int py = props.getContentPane().getLocationOnScreen().y;
		boolean ok = px > gx + 40 && Math.abs(py - gy) < 100;
		if (!ok) {
			System.out.println("FAIL " + when + " not on right");
		}
		return ok;
	}

	private static String describe(DiagramDockingPanel diagram) throws Exception {
		DefaultSingleCDockable graph = dock(diagram, "graphDockable");
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		if (!props.isVisible()) {
			return "hidden";
		}
		int gx = graph.getContentPane().getLocationOnScreen().x;
		int px = props.getContentPane().getLocationOnScreen().x;
		int gy = graph.getContentPane().getLocationOnScreen().y;
		int py = props.getContentPane().getLocationOnScreen().y;
		String where;
		if (px > gx + 40 && Math.abs(py - gy) < 100) {
			where = "RIGHT";
		} else if (py + 40 < gy) {
			where = "ABOVE";
		} else if (py > gy + 40) {
			where = "BELOW";
		} else if (px + 40 < gx) {
			where = "LEFT";
		} else {
			where = "OTHER";
		}
		return where + " graph=(" + gx + "," + gy + ") props=(" + px + "," + py + ")";
	}

	private static void pressF4(Robot robot) {
		robot.keyPress(KeyEvent.VK_F4);
		robot.keyRelease(KeyEvent.VK_F4);
	}

	private static void click(Robot robot, Component c) {
		Point p = c.getLocationOnScreen();
		robot.mouseMove(p.x + Math.max(4, c.getWidth() / 2), p.y + Math.max(4, c.getHeight() / 2));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void clickTabContaining(Window window, String text) {
		List<JTabbedPane> panes = new ArrayList<>();
		collect(window, JTabbedPane.class, panes);
		for (JTabbedPane tabs : panes) {
			for (int i = 0; i < tabs.getTabCount(); i++) {
				String title = tabs.getTitleAt(i);
				if (title != null && title.contains(text)) {
					final int idx = i;
					SwingUtilities.invokeLater(() -> tabs.setSelectedIndex(idx));
					return;
				}
			}
		}
	}

	private static AbstractButton findButton(Container root, String text) {
		List<AbstractButton> buttons = new ArrayList<>();
		collect(root, AbstractButton.class, buttons);
		for (AbstractButton b : buttons) {
			if (text.equals(b.getText()) && b.isShowing()) {
				return b;
			}
		}
		for (AbstractButton b : buttons) {
			if (b.getText() != null && b.getText().contains(text) && b.isShowing()) {
				return b;
			}
		}
		return null;
	}

	private static void listButtons(Container root) {
		List<AbstractButton> buttons = new ArrayList<>();
		collect(root, AbstractButton.class, buttons);
		for (AbstractButton b : buttons) {
			if (b.isShowing() && b.getText() != null && !b.getText().isBlank()) {
				System.out.println("BUTTON '" + b.getText() + "'");
			}
		}
	}

	private static DiagramDockingPanel findDiagram(Container root) {
		List<DiagramDockingPanel> found = new ArrayList<>();
		collect(root, DiagramDockingPanel.class, found);
		for (DiagramDockingPanel d : found) {
			if (d.isShowing()) {
				return d;
			}
		}
		return found.isEmpty() ? null : found.get(0);
	}

	private static FormPanel findForm(Container root) {
		List<FormPanel> found = new ArrayList<>();
		collect(root, FormPanel.class, found);
		return found.isEmpty() ? null : found.get(0);
	}

	private static PlanSourcePanel findSource(Container root) {
		List<PlanSourcePanel> found = new ArrayList<>();
		collect(root, PlanSourcePanel.class, found);
		for (PlanSourcePanel p : found) {
			if (p.isShowing()) {
				return p;
			}
		}
		return found.isEmpty() ? null : found.get(0);
	}

	private static Window findPeps() {
		for (Window w : Window.getWindows()) {
			if (w.isShowing() && w instanceof JFrame) {
				String title = ((JFrame) w).getTitle();
				if (title != null && title.contains("PostgreSQL Explain Plan Studio")) {
					return w;
				}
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

	private static DefaultSingleCDockable dock(DiagramDockingPanel d, String name) throws Exception {
		Field f = DiagramDockingPanel.class.getDeclaredField(name);
		f.setAccessible(true);
		return (DefaultSingleCDockable) f.get(d);
	}

	private static Object field(Object target, String name) throws Exception {
		Field f = target.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(target);
	}
}
