package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Ctrl-A / Ctrl-C text covers the description, grids, and notes in pane order. */
class PropertiesPaneClipboardTest {

	@Test
	void clipboardTextIncludesDescriptionGridAndNotes() {
		OperatorDetailsPanel panel = new OperatorDetailsPanel(null);
		panel.showPropertiesChrome();
		panel.setOperatorDescription("This <b>Memory Sort</b> sorts &lt;Nested Loop&gt; using <b>a &gt;= b</b>.");
		panel.getPropertiesPanel().setPropertyColumnHeader("(8) Sort Property");
		panel.getPropertiesPanel().setPropertiesDetails(new Object[][] {
				{ "Node Type", "Sort" },
				{ "Sort Space Type", "Memory" }
		});
		panel.setOperatorNotes(new PlanGraphPanel.OperatorNotes("a note", "red note"));

		String text = panel.buildPropertiesClipboardText();
		assertTrue(text.startsWith("This Memory Sort sorts <Nested Loop> using a >= b."), text);
		assertTrue(text.contains("(8) Sort Property\tValue"), text);
		assertTrue(text.contains("Node Type\tSort"), text);
		assertTrue(text.contains("Sort Space Type\tMemory"), text);
		assertTrue(text.contains("Red Text Notes:"), text);
		assertTrue(text.contains("red note"), text);
		assertTrue(text.contains("Notes:"), text);
		assertTrue(text.contains("a note"), text);
		assertTrue(text.indexOf("This Memory Sort") < text.indexOf("Node Type"), text);
		assertTrue(text.indexOf("Node Type") < text.indexOf("Red Text Notes:"), text);
		assertTrue(text.indexOf("Red Text Notes:") < text.indexOf("Notes:"), text);
		assertFalse(text.contains("<b>"), text);
		assertFalse(text.contains("&lt;"), text);
		assertFalse(text.contains("&gt;"), text);
	}
}
