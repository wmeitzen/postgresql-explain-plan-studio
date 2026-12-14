package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Robot;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import com.williammeitzen.peps.model.Database;

import bibliothek.gui.dock.common.DefaultSingleCDockable;

/**
 * Holds a short diagram host open so computer-use can F4-toggle and drag
 * Properties around. Also runs an automated F4 x8 check first.
 */
public class LivePropertiesF4Probe {
	private static final int TOGGLE_COUNT = 8;
	private static final int HOLD_MS = 90_000;

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("peps-live-f4");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();

		Object[] state = new Object[3];
		SwingUtilities.invokeAndWait(() -> {
			PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
			DiagramDockingPanel diagram = new DiagramDockingPanel(graph, new PlanDiagramToolbar(), 3);
			JPanel host = new JPanel(new BorderLayout());
			JLabel status = new JLabel("Auto F4 x8, then drag Properties title to top/bottom/left — F4 after each");
			status.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 8, 6, 8));
			host.add(status, BorderLayout.NORTH);
			host.add(diagram, BorderLayout.CENTER);

			JFrame frame = new JFrame("PEPS LivePropertiesF4Probe");
			frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
			frame.setContentPane(host);
			frame.setSize(1280, 560);
			frame.setLocation(40, 40);
			frame.setVisible(true);
			diagram.resetToDefaultLayout();
			frame.validate();

			KeyStroke f4 = KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0);
			AbstractAction toggle = new AbstractAction() {
				@Override
				public void actionPerformed(ActionEvent e) {
					diagram.togglePropertiesVisible();
					try {
						status.setText(describe(diagram));
					} catch (Exception ignored) {
						// best-effort
					}
				}
			};
			JRootPane root = frame.getRootPane();
			root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(f4, "probeToggleProperties");
			root.getActionMap().put("probeToggleProperties", toggle);

			state[0] = frame;
			state[1] = diagram;
			state[2] = status;
		});
		Thread.sleep(600);
		SwingUtilities.invokeAndWait(() -> ((JFrame) state[0]).toFront());
		Thread.sleep(200);

		Robot robot = new Robot();
		robot.setAutoDelay(30);
		DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
		JLabel status = (JLabel) state[2];

		if (!assertRight("initial", diagram, status)) {
			holdAndExit(state, 1);
		}
		for (int i = 1; i <= TOGGLE_COUNT; i++) {
			robot.keyPress(KeyEvent.VK_F4);
			robot.keyRelease(KeyEvent.VK_F4);
			Thread.sleep(350);
			boolean expectVisible = (i % 2) == 0;
			if (expectVisible) {
				if (!assertRight("F4#" + i, diagram, status)) {
					holdAndExit(state, 1);
				}
			} else if (dock(diagram, "propertiesDockable").isVisible()) {
				System.out.println("FAIL F4#" + i + ": still visible");
				holdAndExit(state, 1);
			} else {
				System.out.println("F4#" + i + ": hidden (ok)");
			}
		}

		SwingUtilities.invokeAndWait(() -> {
			status.setText("AUTO PASS — now drag Properties title (north/south/west), then press F4 twice each");
			((JFrame) state[0]).toFront();
		});
		System.out.println("AUTO_PASS — holding " + (HOLD_MS / 1000) + "s for manual drag / F4");
		Thread.sleep(HOLD_MS);
		SwingUtilities.invokeAndWait(() -> ((JFrame) state[0]).dispose());
		System.exit(0);
	}

	private static void holdAndExit(Object[] state, int code) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			((JLabel) state[2]).setText(code == 0 ? "PASS" : "FAIL — see console");
			((JFrame) state[0]).toFront();
		});
		Thread.sleep(15000);
		SwingUtilities.invokeAndWait(() -> ((JFrame) state[0]).dispose());
		System.exit(code);
	}

	private static boolean assertRight(String when, DiagramDockingPanel diagram, JLabel status)
			throws Exception {
		DefaultSingleCDockable graph = dock(diagram, "graphDockable");
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		if (!props.isVisible()) {
			System.out.println("FAIL " + when + ": not visible");
			return false;
		}
		String line = describe(diagram);
		System.out.println(when + ": " + line);
		SwingUtilities.invokeAndWait(() -> status.setText(when + ": " + line));
		int gx = graph.getContentPane().getLocationOnScreen().x;
		int px = props.getContentPane().getLocationOnScreen().x;
		int gy = graph.getContentPane().getLocationOnScreen().y;
		int py = props.getContentPane().getLocationOnScreen().y;
		return px > gx + 40 && Math.abs(py - gy) < 80;
	}

	private static String describe(DiagramDockingPanel diagram) throws Exception {
		DefaultSingleCDockable graph = dock(diagram, "graphDockable");
		DefaultSingleCDockable props = dock(diagram, "propertiesDockable");
		if (!props.isVisible()) {
			return "Properties hidden";
		}
		int gx = graph.getContentPane().getLocationOnScreen().x;
		int px = props.getContentPane().getLocationOnScreen().x;
		int gy = graph.getContentPane().getLocationOnScreen().y;
		int py = props.getContentPane().getLocationOnScreen().y;
		String where;
		if (px > gx + 40 && Math.abs(py - gy) < 80) {
			where = "RIGHT";
		} else if (py + 40 < gy) {
			where = "ABOVE";
		} else if (py > gy + 40) {
			where = "BELOW";
		} else if (px + 40 < gx) {
			where = "LEFT";
		} else {
			where = "OVERLAP?";
		}
		return "Properties " + where + " graph=(" + gx + "," + gy + ") props=(" + px + "," + py + ")";
	}

	private static DefaultSingleCDockable dock(DiagramDockingPanel d, String name) throws Exception {
		Field f = DiagramDockingPanel.class.getDeclaredField(name);
		f.setAccessible(true);
		return (DefaultSingleCDockable) f.get(d);
	}
}
