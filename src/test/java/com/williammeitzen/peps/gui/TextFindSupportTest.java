package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.JTextArea;

import org.junit.jupiter.api.Test;

class TextFindSupportTest {

	@Test
	void installAddsClientPropertyAndFindsCaseInsensitive() {
		JTextArea area = new JTextArea("select Foo from bar where Foo = 1");
		TextFindSupport.install(area);
		assertTrue(area.getClientProperty(TextFindSupport.CLIENT_PROPERTY) instanceof TextFindSupport);

		TextFindSupport support = (TextFindSupport) area.getClientProperty(TextFindSupport.CLIENT_PROPERTY);
		support.lastQuery = "foo";
		support.findNext();
		assertEquals(7, area.getSelectionStart());
		assertEquals(10, area.getSelectionEnd());
		support.findNext();
		assertEquals(26, area.getSelectionStart());
		assertEquals(29, area.getSelectionEnd());
		support.findPrevious();
		assertEquals(7, area.getSelectionStart());
		assertEquals(10, area.getSelectionEnd());
	}
}
