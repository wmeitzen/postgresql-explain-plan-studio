package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link UiTheme#useScrollableTabs(JTabbedPane)} keeps every tab title on one
 * line and, when the row overflows, FlatLaf draws leading/trailing scroll arrow
 * buttons. This test verifies: arrows only appear on overflow, the backward
 * arrow is disabled at the left edge, selecting a hidden tab scrolls it into
 * view, and arrows disappear again when everything fits.
 */
class ScrollableTabStripTest {

	private JFrame frame;

	@BeforeEach
	void setUp() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "Swing layout checks need a display");
		onEdt(() -> UiTheme.apply(UiTheme.Scheme.LIGHT));
	}

	@AfterEach
	void tearDown() throws Exception {
		if (frame != null) {
			JFrame toDispose = frame;
			frame = null;
			onEdt(() -> toDispose.dispose());
		}
	}

	private static void onEdt(Runnable r) throws Exception {
		SwingUtilities.invokeAndWait(r);
	}

	/** Builds a strip with {@code tabCount} tabs constrained to {@code width} px. */
	private JTabbedPane strip(int tabCount, int width) throws Exception {
		JTabbedPane tabs = new JTabbedPane();
		UiTheme.useScrollableTabs(tabs);
		for (int i = 0; i < tabCount; i++) {
			tabs.addTab("Tab " + i, new JPanel());
		}
		frame = new JFrame("ScrollableTabStripTest");
		frame.setContentPane(tabs);
		frame.setSize(width, 140);
		frame.setVisible(true);
		frame.validate();
		return tabs;
	}

	/** The FlatLaf scroll arrow buttons are direct children of the pane. */
	private static List<JButton> scrollButtons(JTabbedPane tabs) {
		List<JButton> found = new ArrayList<>();
		for (Component c : tabs.getComponents()) {
			if (c instanceof JButton b && b.getClass().getName().contains("ScrollableTabButton")) {
				found.add(b);
			}
		}
		found.sort(Comparator.comparingInt(JButton::getX));
		return found;
	}

	@Test
	void overflowShowsBothArrowsAndStaysOnOneLine() throws Exception {
		JTabbedPane tabs = strip(40, 260);
		assertEquals(JTabbedPane.SCROLL_TAB_LAYOUT, tabs.getTabLayoutPolicy(),
				"tabs must stay on a single line");
		List<JButton> arrows = scrollButtons(tabs);
		assertEquals(2, arrows.size(), "expected leading + trailing arrow buttons");
		assertTrue(arrows.get(0).isVisible() && arrows.get(1).isVisible(),
				"scroll arrows must be visible when tabs overflow");
	}

	@Test
	void backwardArrowDisabledAtLeftEdgeAndScrollsAfterSelectingHiddenTab() throws Exception {
		JTabbedPane tabs = strip(40, 260);
		JButton back = scrollButtons(tabs).get(0);
		assertFalse(back.isEnabled(), "backward arrow disabled while at the left edge");

		// Selecting a hidden trailing tab must scroll the strip; then the
		// backward arrow becomes enabled.
		tabs.setSelectedIndex(39);
		assertTrue(back.isEnabled(), "backward arrow enabled once the view scrolled right");
	}

	@Test
	void arrowsHiddenWhenEverythingFits() throws Exception {
		JTabbedPane tabs = strip(3, 1400);
		List<JButton> arrows = scrollButtons(tabs);
		assertEquals(2, arrows.size(), "arrow buttons still exist but stay hidden");
		assertFalse(arrows.get(0).isVisible() && arrows.get(1).isVisible(),
				"scroll arrows hidden when no tab overflows");
	}
}