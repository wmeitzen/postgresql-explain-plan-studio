package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.Database;

import bibliothek.gui.dock.common.DefaultSingleCDockable;

/**
 * F4 hide/show must keep Properties on the right — including in a short, wide
 * host like the under-SQL batch results diagram clip.
 */
class PropertiesToggleLayoutTest {

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-props-toggle");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
	}

	@Test
	void toggleKeepsPropertiesOnRightInShortHost() throws Exception {
		assumeTrue(!DiagramDockingPanel.AUXILIARY_DIAGRAM_DOCKS_ENABLED);
		assumeTrue(DiagramDockingPanel.PROPERTIES_DOCK_ENABLED);

		Object[] state = new Object[2];
		SwingUtilities.invokeAndWait(() -> {
			PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
			DiagramDockingPanel diagram = new DiagramDockingPanel(graph, new PlanDiagramToolbar(), 3);
			JFrame frame = new JFrame("props-toggle");
			frame.setContentPane(diagram);
			// Short + wide like BatchResultsHost diagram clip.
			frame.setSize(1200, 320);
			frame.setLocation(80, 80);
			frame.setVisible(true);
			diagram.resetToDefaultLayout();
			frame.validate();
			state[0] = frame;
			state[1] = diagram;
		});
		Thread.sleep(400);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
				JFrame frame = (JFrame) state[0];
				DefaultSingleCDockable graph = dockable(diagram, "graphDockable");
				DefaultSingleCDockable props = dockable(diagram, "propertiesDockable");

				assertTrue(props.isVisible(), "Properties shown initially");
				assertRightOf(graph, props, "initial");

				diagram.setPropertiesVisible(false);
				frame.validate();
				assertFalse(props.isVisible(), "hidden after setPropertiesVisible(false)");

				diagram.setPropertiesVisible(true);
				frame.validate();
				assertTrue(props.isVisible(), "shown again");
				assertRightOf(graph, props, "after setPropertiesVisible toggle");

				diagram.togglePropertiesVisible();
				frame.validate();
				assertFalse(props.isVisible(), "hidden after toggle");

				diagram.togglePropertiesVisible();
				frame.validate();
				assertTrue(props.isVisible(), "shown after second toggle");
				assertRightOf(graph, props, "after togglePropertiesVisible");
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
		});
		Thread.sleep(200);

		// Real F4 key into the focused diagram window.
		SwingUtilities.invokeAndWait(() -> {
			((JFrame) state[0]).toFront();
			((DiagramDockingPanel) state[1]).requestFocusInWindow();
		});
		Thread.sleep(150);
		Robot robot = new Robot();
		robot.setAutoDelay(40);
		robot.keyPress(KeyEvent.VK_F4);
		robot.keyRelease(KeyEvent.VK_F4);
		Thread.sleep(300);
		robot.keyPress(KeyEvent.VK_F4);
		robot.keyRelease(KeyEvent.VK_F4);
		Thread.sleep(500);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
				DefaultSingleCDockable graph = dockable(diagram, "graphDockable");
				DefaultSingleCDockable props = dockable(diagram, "propertiesDockable");
				System.out.println("AFTER_F4 propsVisible=" + props.isVisible()
						+ " graph@" + graph.getContentPane().getLocationOnScreen()
						+ " size=" + graph.getContentPane().getWidth() + "x" + graph.getContentPane().getHeight()
						+ " props@" + props.getContentPane().getLocationOnScreen()
						+ " size=" + props.getContentPane().getWidth() + "x" + props.getContentPane().getHeight());
				assertTrue(props.isVisible(), "Properties visible after F4 hide+show on panel");
				assertRightOf(graph, props, "after Robot F4 on diagram panel");
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			} finally {
				((JFrame) state[0]).dispose();
			}
		});
	}

	private static void assertRightOf(DefaultSingleCDockable graph, DefaultSingleCDockable props, String when) {
		int gx = graph.getContentPane().getLocationOnScreen().x;
		int px = props.getContentPane().getLocationOnScreen().x;
		int gy = graph.getContentPane().getLocationOnScreen().y;
		int py = props.getContentPane().getLocationOnScreen().y;
		System.out.println("CHECK " + when + " graph=(" + gx + "," + gy + ") props=(" + px + "," + py
				+ ") propsW=" + props.getContentPane().getWidth());
		assertTrue(px > gx + 40, when + ": Properties should be to the right of the graph (gx=" + gx + " px=" + px + ")");
		assertTrue(Math.abs(py - gy) < 80, when + ": Properties should not stack above the graph (gy=" + gy + " py=" + py + ")");
	}

	private static DefaultSingleCDockable dockable(DiagramDockingPanel diagram, String fieldName) throws Exception {
		Field f = DiagramDockingPanel.class.getDeclaredField(fieldName);
		f.setAccessible(true);
		return (DefaultSingleCDockable) f.get(diagram);
	}
}
