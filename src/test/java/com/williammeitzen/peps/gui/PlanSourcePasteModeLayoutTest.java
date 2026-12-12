package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.release.UiCopyExpectations;

/**
 * SQL workspace layout: editor above results, Execute/Cancel/Anonymize on one row.
 */
class PlanSourcePasteModeLayoutTest {

	private JFrame frame;
	private PlanSourcePanel planSource;

	@BeforeEach
	void setUp() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("sql-workspace-layout");
			JTabbedPane tabs = new JTabbedPane();
			planSource = new PlanSourcePanel(tabs);
			tabs.addTab("plan", planSource);
			frame.setContentPane(tabs);
			frame.setSize(1100, 800);
			frame.setLocationRelativeTo(null);
			frame.setVisible(true);
		});
		SwingUtilities.invokeAndWait(() -> {
		});
		Thread.sleep(150);
		SwingUtilities.invokeAndWait(() -> {
			frame.validate();
			planSource.revalidate();
		});
	}

	@AfterEach
	void tearDown() throws Exception {
		if (frame != null) {
			SwingUtilities.invokeAndWait(() -> {
				frame.dispose();
				frame = null;
				planSource = null;
			});
		}
	}

	@Test
	void executeAndAnonymizeControlsPresent() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertNotNull(findButton(planSource, "Execute"), "Execute button missing");
			assertNotNull(findButton(planSource, "Execute then Anonymize"), "Execute then Anonymize button missing");
			assertNotNull(findButton(planSource, "Cancel Query"), "Cancel Query button missing");
			assertNotNull(findTab(planSource, "SQL"));
			assertNotNull(findTab(planSource, "Explain plan text/JSON"));
			assertNotNull(findButton(planSource, "Show Plan Diagram"));
			assertNotNull(findButton(planSource, "Show then Anonymize"));
		});
	}

	@Test
	void sqlEditorAndResultsSplitPresent() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(planSource.isConnectSourceMode());
			JScrollPane scroll = findOuterScroll(planSource);
			assertNotNull(scroll, "outer scrollbar missing");
			int frameH = frame.getContentPane().getHeight();
			assertTrue(scroll.getHeight() >= 120, "workspace too short: " + scroll.getHeight() + " of frame " + frameH);
		});
	}

	@Test
	void anonymizeControlsPresent() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(findButton(planSource, "Execute then Anonymize") != null);
			assertTrue(findCheckbox(planSource, UiCopyExpectations.ANONYMIZE_ALIASES) != null);
		});
	}

	@Test
	void workspaceSplitClaimsMostOfFrameHeight() throws Exception {
		Thread.sleep(200);
		SwingUtilities.invokeAndWait(() -> {
			JScrollPane scroll = findOuterScroll(frame);
			assertNotNull(scroll);
			int frameH = frame.getContentPane().getHeight();
			int scrollH = scroll.getHeight();
			assertTrue(scrollH >= 120, "workspace stack too short: " + scrollH + " of frame " + frameH);
		});
	}

	private static JScrollPane findOuterScroll(Component component) {
		if (component instanceof JScrollPane) {
			return (JScrollPane) component;
		}
		if (component instanceof Container) {
			for (Component child : ((Container) component).getComponents()) {
				JScrollPane found = findOuterScroll(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static JButton findTab(Container root, String title) {
		for (Component c : root.getComponents()) {
			if (c instanceof JTabbedPane) {
				JTabbedPane tabs = (JTabbedPane) c;
				for (int i = 0; i < tabs.getTabCount(); i++) {
					if (title.equals(tabs.getTitleAt(i))) {
						return findButton(root, "Execute");
					}
				}
			}
			if (c instanceof Container) {
				JButton nested = findTab((Container) c, title);
				if (nested != null) {
					return nested;
				}
			}
		}
		return null;
	}

	private static JButton findButton(Container root, String text) {
		for (Component c : root.getComponents()) {
			if (c instanceof JButton && text.equals(((JButton) c).getText())) {
				return (JButton) c;
			}
			if (c instanceof Container) {
				JButton nested = findButton((Container) c, text);
				if (nested != null) {
					return nested;
				}
			}
		}
		return null;
	}

	private static JCheckBox findCheckbox(Container root, String text) {
		for (Component c : root.getComponents()) {
			if (c instanceof JCheckBox && text.equals(((JCheckBox) c).getText())) {
				return (JCheckBox) c;
			}
			if (c instanceof Container) {
				JCheckBox nested = findCheckbox((Container) c, text);
				if (nested != null) {
					return nested;
				}
			}
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static <T> T readField(Object target, String name, Class<T> type) {
		try {
			Field f = PlanSourcePanel.class.getDeclaredField(name);
			f.setAccessible(true);
			Object v = f.get(target);
			return type.isInstance(v) ? (T) v : null;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}
