package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/** Diagram batches keep the plan text in the diagram dock, not a second results tab. */
class BatchPlanTabDedupTest {

	@Test
	void diagramBatchOmitsPeerPlanTab() throws Exception {
		boolean[] found = new boolean[2];
		SwingUtilities.invokeAndWait(() -> {
			BatchResultsHost host = hostWithDiagram();
			found[0] = resultTabTitles(host).contains("JSON Explain Plan");
			found[1] = dockPlanText(host).contains("Node Type");
		});
		assertFalse(found[0], "diagram batch should not add a peer JSON Explain Plan tab");
		assertTrue(found[1], "diagram dock should still show the plan text");
	}

	@Test
	void planWithoutDiagramKeepsPlanText() throws Exception {
		boolean[] found = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			BatchResultsHost host = new BatchResultsHost();
			BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
			model.label = "1  explain t";
			model.planText = "[{\"Plan\":{\"Node Type\":\"Result\"}}]";
			model.planTabTitle = "JSON Explain Plan";
			host.showGroups(List.of(model));
			found[0] = textAreasContain(host, "Node Type");
		});
		assertTrue(found[0], "plan text should remain visible when there is no diagram");
	}

	private static BatchResultsHost hostWithDiagram() {
		BatchResultsHost host = new BatchResultsHost();
		BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
		model.label = "1  explain t";
		model.planText = "[{\"Plan\":{\"Node Type\":\"Result\"}}]";
		model.planTabTitle = "JSON Explain Plan";
		PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
		model.diagramComponent = new DiagramDockingPanel(graph, new PlanDiagramToolbar(), 3);
		model.showDiagramTab = true;
		host.showGroups(List.of(model));
		return host;
	}

	private static List<String> resultTabTitles(Container root) {
		List<String> titles = new ArrayList<>();
		collectResultTabTitles(root, titles, false);
		return titles;
	}

	private static void collectResultTabTitles(Container root, List<String> titles, boolean insideDiagram) {
		boolean diagram = insideDiagram || root instanceof DiagramDockingPanel;
		for (Component child : root.getComponents()) {
			if (!diagram && child instanceof JTabbedPane tabs) {
				for (int i = 0; i < tabs.getTabCount(); i++) {
					titles.add(tabs.getTitleAt(i));
				}
			}
			if (child instanceof Container nested) {
				collectResultTabTitles(nested, titles, diagram);
			}
		}
	}

	private static String dockPlanText(Container root) {
		if (root instanceof DiagramDockingPanel) {
			StringBuilder text = new StringBuilder();
			appendTextAreas(root, text);
			return text.toString();
		}
		for (Component child : root.getComponents()) {
			if (child instanceof Container nested) {
				String found = dockPlanText(nested);
				if (!found.isEmpty()) {
					return found;
				}
			}
		}
		return "";
	}

	private static boolean textAreasContain(Container root, String needle) {
		if (root instanceof JTextArea area && area.getText() != null && area.getText().contains(needle)) {
			return true;
		}
		for (Component child : root.getComponents()) {
			if (child instanceof Container nested && textAreasContain(nested, needle)) {
				return true;
			}
		}
		return false;
	}

	private static void appendTextAreas(Container root, StringBuilder text) {
		if (root instanceof JTextArea area && area.getText() != null) {
			text.append(area.getText());
		}
		for (Component child : root.getComponents()) {
			if (child instanceof Container nested) {
				appendTextAreas(nested, text);
			}
		}
	}
}
