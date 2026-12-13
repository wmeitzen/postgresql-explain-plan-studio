package com.williammeitzen.peps.gui;

import java.awt.Dimension;

import javax.swing.JTabbedPane;

/**
 * Stand-in for the old Documents {@link JTabbedPane}: {@link PlanSourcePanel} still
 * calls {@link #setTitleAt} on rename / anonymize, but the visible label lives on the
 * Documents dock title bar instead of a tab strip.
 */
final class DocumentTabTitleSink extends JTabbedPane {

	private static final long serialVersionUID = 1L;

	private final FormPanel formPanel;

	DocumentTabTitleSink(FormPanel formPanel) {
		this.formPanel = formPanel;
		setVisible(false);
		setPreferredSize(new Dimension(0, 0));
		setMinimumSize(new Dimension(0, 0));
	}

	@Override
	public void setTitleAt(int index, String title) {
		if (index == 0 && formPanel != null && title != null) {
			formPanel.updateDocumentsTitleBar(title);
		}
	}
}