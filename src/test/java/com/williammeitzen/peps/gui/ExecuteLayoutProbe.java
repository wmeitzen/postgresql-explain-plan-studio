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
import javax.swing.JFrame;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;

import bibliothek.gui.dock.themes.basic.BasicDockTitle;
import bibliothek.gui.dock.themes.basic.BasicDockableDisplayer;

/**
 * Execute twice; assert Properties stays to the right with native title bars.
 * Keeps the window open for computer-use drag verification.
 */
public final class ExecuteLayoutProbe {
	public static void main(String[] args) throws Exception {
		new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps").start();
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
		final Window win = window;
		SwingUtilities.invokeAndWait(() -> {
			((JFrame) win).setBounds(40, 40, 1400, 900);
			win.toFront();
		});
		robot.delay(800);

		if (!selectPlan(win, "all_cellline_view (copy 2) (json)")) {
			System.out.println("NO_PLAN");
			System.exit(3);
		}
		robot.delay(800);

		boolean[] diagramShowing = { false };
		SwingUtilities.invokeAndWait(() -> {
			DiagramDockingPanel d = findShowing(win, DiagramDockingPanel.class);
			diagramShowing[0] = d != null && d.isShowing() && d.getHeight() > 20;
		});
		System.out.println("BEFORE_EXECUTE diagramShowing=" + diagramShowing[0]);

		clickExecute(robot, win);
		System.out.println("EXECUTE_1");
		waitForDiagram(robot, win, 40);
		dump("AFTER_EXECUTE_1", win);

		clickExecute(robot, win);
		System.out.println("EXECUTE_2");
		waitForDiagram(robot, win, 40);
		dump("AFTER_EXECUTE_2", win);

		tryRemoteDrop(win);
		dump("AFTER_REMOTE_DROP", win);
		robotDragTitle(robot, win);
		dump("AFTER_ROBOT_DRAG", win);

		System.out.println("KEEP_OPEN");
		robot.delay(20_000);
		System.exit(0);
	}

	private static String describeDock(DiagramDockingPanel d) throws ReflectiveOperationException {
		StringBuilder sb = new StringBuilder();
		for (String fieldName : new String[] { "graphDockable", "propertiesDockable" }) {
			java.lang.reflect.Field field = DiagramDockingPanel.class.getDeclaredField(fieldName);
			field.setAccessible(true);
			bibliothek.gui.dock.common.DefaultSingleCDockable dockable =
					(bibliothek.gui.dock.common.DefaultSingleCDockable) field.get(d);
			bibliothek.gui.Dockable intern = dockable.intern();
			bibliothek.gui.DockStation parent = intern.getDockParent();
			boolean canDrag = parent != null && parent.canDrag(intern);
			BasicDockTitle title = null;
			List<BasicDockTitle> titles = new ArrayList<>();
			collect(d, BasicDockTitle.class, titles);
			for (BasicDockTitle candidate : titles) {
				if (candidate.getDockable() == intern && candidate.isShowing()) {
					title = candidate;
					break;
				}
			}
			sb.append(" | ").append(fieldName)
					.append(" parent=").append(parent == null ? "null" : parent.getClass().getSimpleName())
					.append(" canDrag=").append(canDrag)
					.append(" ctrl=").append(intern.getController() != null)
					.append(" visible=").append(dockable.isVisible());
			if (title == null) {
				sb.append(" title=null");
			} else {
				sb.append(" title=").append(title.getWidth()).append('x').append(title.getHeight())
						.append(" mice=").append(title.getMouseListeners().length)
						.append(" motion=").append(title.getMouseMotionListeners().length)
						.append(" enabled=").append(title.isEnabled());
			}
		}
		return sb.toString();
	}

	/** Move Properties to the bottom half using Docking Frames' remote relocator. */
	private static void tryRemoteDrop(Window window) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel d = findShowing(window, DiagramDockingPanel.class);
				if (d == null) {
					System.out.println("REMOTE no diagram");
					return;
				}
				java.lang.reflect.Field props = DiagramDockingPanel.class.getDeclaredField("propertiesDockable");
				props.setAccessible(true);
				java.lang.reflect.Field controlField = DiagramDockingPanel.class.getDeclaredField("control");
				controlField.setAccessible(true);
				bibliothek.gui.dock.common.DefaultSingleCDockable pd =
						(bibliothek.gui.dock.common.DefaultSingleCDockable) props.get(d);
				bibliothek.gui.dock.common.CControl control =
						(bibliothek.gui.dock.common.CControl) controlField.get(d);
				bibliothek.gui.Dockable intern = pd.intern();
				java.awt.Component area = control.getContentArea();
				Point origin = area.getLocationOnScreen();
				int x = origin.x + area.getWidth() / 2;
				int y = origin.y + area.getHeight() - 30;
				bibliothek.gui.dock.SplitDockStation center = control.getContentArea().getCenter();
				System.out.println("TREE_BEFORE " + describeSplit(center.getRoot() == null ? null : center.getRoot().getChild()));
				System.out.println("STATION showing=" + center.isStationShowing()
						+ " inRegister=" + java.util.Arrays.asList(control.getController().getRegister().listDockStations()).contains(center)
						+ " register=" + control.getController().getRegister().listDockStations().length);
				Object strategy = control.getController().getProperties().get(
						bibliothek.gui.dock.disable.DisablingStrategy.STRATEGY);
				System.out.println("STRATEGY " + (strategy == null ? "null" : strategy.getClass().getSimpleName()));
				if (strategy instanceof bibliothek.gui.dock.disable.DisablingStrategy disabling) {
					System.out.println("dockableDisabled=" + disabling.isDisabled(intern)
							+ " titleDisabled=" + disabling.isDisabled(intern, (bibliothek.gui.dock.title.DockTitle) null));
				}
				java.awt.Dimension size = intern.getComponent().getSize();
				bibliothek.gui.dock.station.StationDropItem item = new bibliothek.gui.dock.station.StationDropItem(
						x, y, 10, 10, intern, size, new java.awt.Dimension(40, 40));
				try {
					bibliothek.gui.dock.station.StationDropOperation op = center.prepareDrop(item);
					System.out.println("PREPARE_WHILE_DOCKED " + (op == null ? "null" : op.getClass().getSimpleName()));
					if (op != null) {
						op.destroy(null);
					}
				} catch (Throwable prep) {
					System.out.println("PREPARE_WHILE_DOCKED " + prep);
				}
				System.out.println("LISTENERS");
				for (Object listener : vetoListeners(control.getController().getRelocator())) {
					System.out.println("  " + listener.getClass().getName());
				}
				control.getController().getRelocator().addVetoableDockRelocatorListener(
						new bibliothek.gui.dock.control.relocator.VetoableDockRelocatorAdapter() {
							@Override
							public void grabbing(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("GRABBING cancel=" + event.isCanceled() + " forbid=" + event.isForbidden());
							}

							@Override
							public void grabbed(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("GRABBED cancel=" + event.isCanceled() + " forbid=" + event.isForbidden());
							}

							@Override
							public void searched(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("SEARCHED cancel=" + event.isCanceled() + " forbid=" + event.isForbidden());
							}

							@Override
							public void dropping(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("DROPPING cancel=" + event.isCanceled());
							}

							@Override
							public void dropped(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("DROPPED");
							}

							@Override
							public void canceled(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
								System.out.println("CANCELED");
								new Exception("cancel-site").printStackTrace(System.out);
							}
						});
				bibliothek.gui.dock.control.DirectRemoteRelocator remote =
						control.getController().getRelocator().createDirectRemote(intern, true);
				remote.init(x, y - 120, 0, 0);
				remote.drag(x, y, true);
				remote.drop(x, y);
				System.out.println("REMOTE drop invoked parentNow="
						+ (intern.getDockParent() == null ? "null" : intern.getDockParent().getClass().getSimpleName()));
				System.out.println("TREE " + describeSplit(center.getRoot() == null ? null : center.getRoot().getChild()));
				try {
					boolean dropped = center.drop(intern,
							new bibliothek.gui.dock.station.split.SplitDockProperty(0, 0.55, 1, 0.45));
					System.out.println("STATION_DROP " + dropped);
				} catch (Throwable dropEx) {
					System.out.println("STATION_DROP " + dropEx);
					dropEx.printStackTrace(System.out);
				}
			} catch (Throwable ex) {
				System.out.println("REMOTE " + ex);
				ex.printStackTrace(System.out);
			}
		});
	}

	private static java.util.List<Object> vetoListeners(Object relocator) throws ReflectiveOperationException {
		Class<?> type = relocator.getClass();
		while (type != null) {
			try {
				java.lang.reflect.Field field = type.getDeclaredField("vetoableListeners");
				field.setAccessible(true);
				Object value = field.get(relocator);
				if (value instanceof java.util.List<?> list) {
					return new ArrayList<>(list);
				}
			} catch (NoSuchFieldException ignored) {
				type = type.getSuperclass();
				continue;
			}
			break;
		}
		return java.util.List.of();
	}

	private static String describeSplit(bibliothek.gui.dock.station.split.SplitNode node) {
		if (node == null) {
			return "null";
		}
		if (node instanceof bibliothek.gui.dock.station.split.Leaf leaf) {
			bibliothek.gui.Dockable dockable = leaf.getDockable();
			return "Leaf(" + (dockable == null ? "null" : dockable.getTitleText()) + ")";
		}
		StringBuilder sb = new StringBuilder(node.getClass().getSimpleName()).append('[');
		for (int i = 0; i < node.getMaxChildrenCount(); i++) {
			if (i > 0) {
				sb.append(", ");
			}
			sb.append(describeSplit(node.getChild(i)));
		}
		return sb.append(']').toString();
	}

	private static void robotDragTitle(Robot robot, Window window) throws Exception {
		Point[] points = new Point[2];
		SwingUtilities.invokeAndWait(() -> {
			DiagramDockingPanel d = findShowing(window, DiagramDockingPanel.class);
			if (d == null) {
				return;
			}
			List<BasicDockTitle> titles = new ArrayList<>();
			collect(d, BasicDockTitle.class, titles);
			BasicDockTitle properties = null;
			for (BasicDockTitle title : titles) {
				String text = title.getDockable() == null ? "" : title.getDockable().getTitleText();
				if (title.isShowing() && title.getHeight() >= 18 && "Properties".equals(text)) {
					properties = title;
				}
			}
			if (properties == null) {
				System.out.println("ROBOT no properties title");
				return;
			}
			points[0] = properties.getLocationOnScreen();
			points[0].x += Math.max(8, properties.getWidth() / 2);
			points[0].y += Math.max(4, properties.getHeight() / 2);
			java.awt.Component area = d;
			Point areaOrigin = area.getLocationOnScreen();
			points[1] = new Point(areaOrigin.x + 40, areaOrigin.y + area.getHeight() - 24);
		});
		if (points[0] == null || points[1] == null) {
			return;
		}
		System.out.println("ROBOT drag " + points[0].x + "," + points[0].y + " -> " + points[1].x + "," + points[1].y);
		robot.mouseMove(points[0].x, points[0].y);
		robot.delay(200);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(200);
		for (int i = 1; i <= 8; i++) {
			int x = points[0].x + (points[1].x - points[0].x) * i / 8;
			int y = points[0].y + (points[1].y - points[0].y) * i / 8;
			robot.mouseMove(x, y);
			robot.delay(40);
		}
		robot.delay(200);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(400);
	}

	private static void dump(String label, Window window) throws Exception {
		// Let BatchResultsHost's 350ms coalesced repair finish before sampling.
		Thread.sleep(2000);
		boolean[] stacked = { true };
		int[] titles = { 0 };
		int[] displayers = { 0 };
		String[] widths = { "" };
		String[] extra = { "" };
		SwingUtilities.invokeAndWait(() -> {
			DiagramDockingPanel d = findShowing(window, DiagramDockingPanel.class);
			if (d == null) {
				System.out.println(label + " NO_DIAGRAM");
				return;
			}
			stacked[0] = d.isPropertiesStackedVertically();
			titles[0] = d.countShowingDockTitles();
			List<BasicDockableDisplayer> list = new ArrayList<>();
			collect(d, BasicDockableDisplayer.class, list);
			displayers[0] = list.size();
			StringBuilder sb = new StringBuilder();
			for (BasicDockableDisplayer disp : list) {
				sb.append(disp.getWidth()).append('x').append(disp.getHeight());
				BasicDockTitle t = findTitle(disp);
				sb.append(t == null ? "(noTitle)" : "(titleH=" + t.getHeight() + ")");
				sb.append(' ');
			}
			widths[0] = sb.toString().trim();
			try {
				extra[0] = describeDock(d);
			} catch (ReflectiveOperationException ex) {
				extra[0] = " metaERR=" + ex;
			}
		});
		System.out.println(label
				+ " stacked=" + stacked[0]
				+ " showingTitles=" + titles[0]
				+ " displayers=" + displayers[0]
				+ " [" + widths[0] + "]"
				+ extra[0]);
	}

	private static BasicDockTitle findTitle(BasicDockableDisplayer displayer) {
		if (displayer.getTitle() instanceof BasicDockTitle t) {
			return t;
		}
		List<BasicDockTitle> found = new ArrayList<>();
		collect(displayer, BasicDockTitle.class, found);
		return found.isEmpty() ? null : found.get(0);
	}

	private static void clickExecute(Robot robot, Window window) {
		AbstractButton execute = findButton(window, "Execute");
		if (execute == null) {
			System.out.println("NO_EXECUTE");
			System.exit(4);
		}
		Point p = execute.getLocationOnScreen();
		robot.mouseMove(p.x + Math.max(4, execute.getWidth() / 2),
				p.y + Math.max(4, execute.getHeight() / 2));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void waitForDiagram(Robot robot, Window window, int seconds) {
		for (int i = 0; i < seconds; i++) {
			robot.delay(1000);
			DiagramDockingPanel d = findShowing(window, DiagramDockingPanel.class);
			if (d != null && d.isShowing() && d.getHeight() > 200 && d.getWidth() > 200) {
				robot.delay(1500);
				return;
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

	@SuppressWarnings("unchecked")
	private static <T> T find(Container root, Class<T> type) {
		if (type.isInstance(root)) {
			return (T) root;
		}
		for (Component c : root.getComponents()) {
			if (c instanceof Container cont) {
				T found = find(cont, type);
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
			if (c instanceof Container cont) {
				collect(cont, type, out);
			}
		}
	}
}
