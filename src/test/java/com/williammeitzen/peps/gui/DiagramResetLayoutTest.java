package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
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

/** Reset Panels must restore the default Graph / Zoom / Properties / Sliders layout. */
class DiagramResetLayoutTest {

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-diagram-reset");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
	}

	@Test
	void resetAfterMovingZoomRestoresDefaultLayout() throws Exception {
		Object[] state = new Object[2];
		SwingUtilities.invokeAndWait(() -> {
			PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
			DiagramDockingPanel diagram = new DiagramDockingPanel(graph, new PlanDiagramToolbar(), 3);
			JFrame frame = new JFrame();
			frame.setContentPane(diagram);
			frame.setSize(1400, 900);
			frame.setVisible(true);
			diagram.resetToDefaultLayout();
			frame.validate();
			state[0] = frame;
			state[1] = diagram;
		});
		Thread.sleep(1500);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
				DefaultSingleCDockable zoom = dockable(diagram, "zoomDockable");
				DefaultSingleCDockable sliders = dockable(diagram, "slidersDockable");
				zoom.setLocationsAside(sliders);
				((JFrame) state[0]).validate();
				diagram.resetToDefaultLayout();
				((JFrame) state[0]).validate();
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			}
		});
		Thread.sleep(1500);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
				for (String name : new String[] {"graphDockable", "zoomDockable", "propertiesDockable",
						"slidersDockable"}) {
					DefaultSingleCDockable d = dockable(diagram, name);
					Container c = d.getContentPane();
					System.out.println("LAYOUT " + name + " visible=" + d.isVisible()
							+ " size=" + c.getWidth() + "x" + c.getHeight());
				}
				DefaultSingleCDockable graph = dockable(diagram, "graphDockable");
				DefaultSingleCDockable zoom = dockable(diagram, "zoomDockable");
				DefaultSingleCDockable sliders = dockable(diagram, "slidersDockable");
				DefaultSingleCDockable props = dockable(diagram, "propertiesDockable");
				assertTrue(graph.getContentPane().getWidth() > 500, "Graph should be wide");
				assertTrue(graph.getContentPane().getHeight() > 300, "Graph should be tall");
				assertTrue(zoom.getContentPane().getWidth() < 250, "Zoom should be a narrow strip");
				assertTrue(zoom.getContentPane().getHeight() < graph.getContentPane().getHeight(),
						"Zoom should sit in the bottom strip beside Sliders");
				assertTrue(sliders.getContentPane().getLocationOnScreen().x
								< zoom.getContentPane().getLocationOnScreen().x,
						"Zoom should be to the right of Sliders");
				assertTrue(props.getContentPane().getWidth() > 250, "Properties should be a side panel");
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			} finally {
				((JFrame) state[0]).dispose();
			}
		});
	}

	@Test
	void resetActiveDiagramAfterAnotherDiagramSharesToolbar() throws Exception {
		Object[] state = new Object[3];
		SwingUtilities.invokeAndWait(() -> {
			PlanDiagramToolbar toolbar = new PlanDiagramToolbar();
			DiagramDockingPanel first = new DiagramDockingPanel(
					new PlanGraphPanel(new JTabbedPane()), toolbar, 3);
			first.resetToDefaultLayout();
			DiagramDockingPanel second = new DiagramDockingPanel(
					new PlanGraphPanel(new JTabbedPane()), toolbar, 3);
			JFrame frame = new JFrame();
			frame.setContentPane(second);
			frame.setSize(1400, 900);
			frame.setVisible(true);
			second.resetToDefaultLayout();
			frame.validate();
			state[0] = frame;
			state[1] = second;
			state[2] = first;
		});
		Thread.sleep(1500);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel second = (DiagramDockingPanel) state[1];
				second.resetToDefaultLayout();
				((JFrame) state[0]).validate();
				DefaultSingleCDockable zoom = dockable(second, "zoomDockable");
				DefaultSingleCDockable graph = dockable(second, "graphDockable");
				System.out.println("SHARED zoom=" + zoom.getContentPane().getWidth() + "x"
						+ zoom.getContentPane().getHeight() + " graph=" + graph.getContentPane().getWidth()
						+ "x" + graph.getContentPane().getHeight());
				assertTrue(zoom.getContentPane().getWidth() < 250, "Zoom should be a narrow strip");
				assertTrue(zoom.getContentPane().getHeight() < graph.getContentPane().getHeight(),
						"Zoom should sit in the bottom strip beside Sliders");
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			} finally {
				((JFrame) state[0]).dispose();
			}
		});
	}
	private static DefaultSingleCDockable dockable(DiagramDockingPanel diagram, String fieldName) throws Exception {
		Field f = DiagramDockingPanel.class.getDeclaredField(fieldName);
		f.setAccessible(true);
		return (DefaultSingleCDockable) f.get(diagram);
	}
}
