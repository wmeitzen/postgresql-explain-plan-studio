package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;

import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/** Translate belongs on the Plan Source editor strip, not on each diagram. */
class TranslateDockTabTest {

	@Test
	void translateTabFollowsPlanEditorAndSurvivesCancel() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		Object[] state = new Object[2];
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane host = new JTabbedPane();
			PlanSourcePanel source = new PlanSourcePanel(host);
			JFrame frame = new JFrame();
			frame.setContentPane(source);
			frame.setSize(1100, 800);
			frame.setVisible(true);
			JTabbedPane editor = editorTabs(source);
			assertEquals(-1, indexOfTitle(editor, "Translate"), "Translate stays hidden until an anonymize action");
			source.revealTranslateTab();
			int planIdx = indexOfTitle(editor, "JSON Explain Plan");
			if (planIdx < 0) {
				planIdx = indexOfTitle(editor, "Text Explain Plan");
			}
			if (planIdx < 0) {
				planIdx = indexOfTitle(editor, "Explain plan text/JSON");
			}
			assertTrue(planIdx >= 0, "plan text tab missing");
			assertEquals(planIdx + 1, indexOfTitle(editor, "Translate"),
					"Translate should sit immediately after the plan text tab");
			assertEquals("SQL", editor.getTitleAt(0));
			// Cancel Query restores anonymize off; the tab must remain.
			setAnonymize(source, false);
			assertTrue(indexOfTitle(editor, "Translate") >= 0,
					"Cancel Query should leave the Translate tab in place");
			state[0] = frame;
			state[1] = source;
		});
		SwingUtilities.invokeAndWait(() -> ((JFrame) state[0]).dispose());
	}

	private static JTabbedPane editorTabs(PlanSourcePanel source) {
		try {
			Field field = PlanSourcePanel.class.getDeclaredField("editorTabs");
			field.setAccessible(true);
			JTabbedPane tabs = (JTabbedPane) field.get(source);
			assertNotNull(tabs);
			return tabs;
		} catch (ReflectiveOperationException ex) {
			throw new AssertionError(ex);
		}
	}

	private static int indexOfTitle(JTabbedPane tabs, String title) {
		for (int i = 0; i < tabs.getTabCount(); i++) {
			if (title.equals(tabs.getTitleAt(i))) {
				return i;
			}
		}
		return -1;
	}

	private static void setAnonymize(PlanSourcePanel source, boolean anonymize) {
		try {
			Field field = PlanSourcePanel.class.getDeclaredField("anonymizeResults");
			field.setAccessible(true);
			field.setBoolean(source, anonymize);
		} catch (ReflectiveOperationException ex) {
			throw new AssertionError(ex);
		}
	}
}
