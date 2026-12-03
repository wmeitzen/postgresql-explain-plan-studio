package com.williammeitzen.peps;

import javax.swing.SwingUtilities;

import com.williammeitzen.peps.gui.MainFrame;
import com.williammeitzen.peps.gui.UiTheme;
import com.williammeitzen.peps.model.Database;

public class PostgreSQLExplainPlanStudio {

	public static void main(String[] args) {
		// Must be set before AWT/Swing init — otherwise the Mac menu bar uses the
		// main class name (PostgreSQLExplainPlanStudio) with no spaces.
		System.setProperty("apple.awt.application.name", "PostgreSQL Explain Plan Studio");
		System.setProperty("com.apple.mrj.application.apple.menu.about.name",
				"PostgreSQL Explain Plan Studio");
		// Native macOS title bars follow Light/Dark/Auto (Java 14+ / backports).
		System.setProperty("apple.awt.application.appearance", "system");
		// Ubuntu/VMware: the XRender pipeline caches same-size BufferedImage icons by
		// dimensions only, so Plans toolbar glyphs all paint as the settings gear and
		// Get Started cards all share one icon. Disable before Toolkit/Swing starts.
		System.setProperty("sun.java2d.xrender", "false");

		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				// Install FlatLaf before any JFrame so the root pane UI is Flat from birth.
				Database.init();
				UiTheme.apply(UiTheme.loadSavedScheme());
				new MainFrame();
			}
		});
	}
}
