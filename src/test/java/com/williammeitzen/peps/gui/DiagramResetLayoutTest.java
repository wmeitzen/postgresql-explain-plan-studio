package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
	void graphOnlyWhenAuxiliaryDocksDisabled() throws Exception {
		assumeTrue(!DiagramDockingPanel.AUXILIARY_DIAGRAM_DOCKS_ENABLED);
		assumeTrue(DiagramDockingPanel.PROPERTIES_DOCK_ENABLED);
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
		Thread.sleep(500);

		SwingUtilities.invokeAndWait(() -> {
			try {
				DiagramDockingPanel diagram = (DiagramDockingPanel) state[1];
				DefaultSingleCDockable graph = dockable(diagram, "graphDockable");
				DefaultSingleCDockable props = dockable(diagram, "propertiesDockable");
				assertTrue(graph.isVisible());
				assertTrue(diagram.isPropertiesVisible());
				assertTrue(props.isVisible());
				DefaultSingleCDockable timeSlider = dockable(diagram, "timeSliderDockable");
				DefaultSingleCDockable costSlider = dockable(diagram, "costSliderDockable");
				if (DiagramDockingPanel.SLIDERS_DOCK_ENABLED) {
					assertTrue(diagram.isSlidersVisible());
					assertTrue(timeSlider.isVisible());
					assertTrue(costSlider.isVisible());
					bibliothek.gui.DockStation propsParent = props.intern().getDockParent();
					assertTrue(propsParent instanceof bibliothek.gui.dock.StackDockStation,
							"Properties should be in the right-hand inspector stack");
					bibliothek.gui.dock.StackDockStation stack = (bibliothek.gui.dock.StackDockStation) propsParent;
					assertTrue(timeSlider.intern().getDockParent() == stack,
							"Time Difference Slider should be in the right-hand inspector stack");
					assertTrue(costSlider.intern().getDockParent() == stack,
							"Cost Slider should be in the right-hand inspector stack");
					int count = stack.getDockableCount();
					assertTrue(stack.getDockable(count - 2) == timeSlider.intern(),
							"Time Difference Slider should be second-to-last tab");
					assertTrue(stack.getDockable(count - 1) == costSlider.intern(),
							"Cost Slider should be the last tab");
				} else {
					assertFalse(timeSlider.isVisible());
					assertFalse(costSlider.isVisible());
				}
				DefaultSingleCDockable sql = dockable(diagram, "sqlDockable");
				if (DiagramDockingPanel.SQL_DOCK_ENABLED) {
					assertTrue(diagram.isSqlVisible());
					assertTrue(sql.isVisible());
				} else {
					assertFalse(sql.isVisible());
				}
				DefaultSingleCDockable zoom = dockable(diagram, "zoomDockable");
				if (zoom != null) {
					assertFalse(zoom.isVisible());
				}
				assertTrue(graph.getContentPane().getWidth() > 400);
				assertTrue(graph.getContentPane().getHeight() > 300);
				assertTrue(props.getContentPane().getWidth() > 150,
						"Properties should sit on the right of the graph");
				assertTrue(props.getContentPane().getLocationOnScreen().x
								> graph.getContentPane().getLocationOnScreen().x,
						"Properties should be to the right of the graph");

				diagram.setPropertiesVisible(false);
				((JFrame) state[0]).validate();
				assertFalse(diagram.isPropertiesVisible());
				assertFalse(props.isVisible());

				diagram.setPropertiesVisible(true);
				((JFrame) state[0]).validate();
				assertTrue(diagram.isPropertiesVisible());
				assertTrue(props.isVisible());
				assertTrue(props.getContentPane().getLocationOnScreen().x
								> graph.getContentPane().getLocationOnScreen().x,
						"Properties should return to the right after F4 toggle");
			} catch (Exception ex) {
				throw new RuntimeException(ex);
			} finally {
				((JFrame) state[0]).dispose();
			}
		});
	}

	@Test
	void resetAfterMovingZoomRestoresDefaultLayout() throws Exception {
		assumeTrue(DiagramDockingPanel.AUXILIARY_DIAGRAM_DOCKS_ENABLED);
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
				DefaultSingleCDockable timeSlider = dockable(diagram, "timeSliderDockable");
				zoom.setLocationsAside(timeSlider);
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
						"timeSliderDockable", "costSliderDockable"}) {
					DefaultSingleCDockable d = dockable(diagram, name);
					Container c = d.getContentPane();
					System.out.println("LAYOUT " + name + " visible=" + d.isVisible()
							+ " size=" + c.getWidth() + "x" + c.getHeight());
				}
				DefaultSingleCDockable graph = dockable(diagram, "graphDockable");
				DefaultSingleCDockable zoom = dockable(diagram, "zoomDockable");
				DefaultSingleCDockable timeSlider = dockable(diagram, "timeSliderDockable");
				DefaultSingleCDockable props = dockable(diagram, "propertiesDockable");
				assertTrue(graph.getContentPane().getWidth() > 500, "Graph should be wide");
				assertTrue(graph.getContentPane().getHeight() > 300, "Graph should be tall");
				assertTrue(zoom.getContentPane().getWidth() < 250, "Zoom should be a narrow strip");
				assertTrue(zoom.getContentPane().getHeight() < graph.getContentPane().getHeight(),
						"Zoom should sit in the bottom strip beside the slider tabs");
				assertTrue(timeSlider.getContentPane().getLocationOnScreen().x
								< zoom.getContentPane().getLocationOnScreen().x,
						"Zoom should be to the right of the Time Difference slider");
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
		assumeTrue(DiagramDockingPanel.AUXILIARY_DIAGRAM_DOCKS_ENABLED);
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
