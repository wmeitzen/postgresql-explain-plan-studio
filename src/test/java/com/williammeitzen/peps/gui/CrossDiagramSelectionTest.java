package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.FlatDarkLaf;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/**
 * A multi-EXPLAIN script shows several diagrams under one plan tab. Clicking an
 * operator on a later diagram must update that diagram's Properties and SQL panes,
 * not the first diagram's.
 */
class CrossDiagramSelectionTest {

	private static final String PLAN_ONE = """
			Seq Scan on public.alpha  (cost=0.00..10.00 rows=1 width=4) (actual time=0.010..0.020 rows=1.00 loops=1)
			  Filter: (id = 1)
			""";
	private static final String PLAN_TWO = """
			Sort  (cost=20.00..20.00 rows=2 width=4) (actual time=0.030..0.040 rows=2.00 loops=1)
			  Sort Key: beta.id
			  Sort Method: quicksort  Memory: 25kB
			  ->  Seq Scan on public.beta  (cost=0.00..10.00 rows=2 width=4) (actual time=0.010..0.020 rows=2.00 loops=1)
			""";
	private static final String PLAN_THREE = """
			Hash Join  (cost=30.00..40.00 rows=3 width=8) (actual time=0.050..0.060 rows=3.00 loops=1)
			  Hash Cond: (gamma.id = delta.id)
			  ->  Seq Scan on public.gamma  (cost=0.00..10.00 rows=3 width=4) (actual time=0.010..0.020 rows=3.00 loops=1)
			  ->  Hash  (cost=10.00..10.00 rows=3 width=4) (actual time=0.020..0.020 rows=3.00 loops=1)
			        ->  Seq Scan on public.delta  (cost=0.00..10.00 rows=3 width=4) (actual time=0.010..0.015 rows=3.00 loops=1)
			""";

	private JFrame frame;
	private static int nextPlanId = 910000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-cross-diagram");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		FlatDarkLaf.setup();
	}

	@AfterEach
	void tearDown() throws Exception {
		if (frame != null) {
			JFrame f = frame;
			frame = null;
			SwingUtilities.invokeAndWait(f::dispose);
		}
	}

	@Test
	void clickOnSecondDiagramUpdatesOnlyThatDiagram() throws Exception {
		Harness h = show(false, 2);
		assertSelectionStaysOnOwnDiagram(h, 1, "Sort");
		assertSelectionStaysOnOwnDiagram(h, 0, "Seq Scan");
		assertSelectionStaysOnOwnDiagram(h, 1, "Seq Scan");
	}

	@Test
	void clickStillScopedWhenAGroupKeepsItsTabStrip() throws Exception {
		Harness h = show(true, 2);
		assertSelectionStaysOnOwnDiagram(h, 1, "Sort");
		assertSelectionStaysOnOwnDiagram(h, 0, "Seq Scan");
	}

	@Test
	void threeDiagramsAndSwappedQueriesStayIndependent() throws Exception {
		Harness h = show(false, 3);
		assertSelectionStaysOnOwnDiagram(h, 2, "Hash Join");
		assertSelectionStaysOnOwnDiagram(h, 1, "Sort");
		assertSelectionStaysOnOwnDiagram(h, 0, "Seq Scan");

		// Same operator id on every diagram: each Properties pane must describe its own plan.
		int sharedId = firstOperatorId(h.graphs[0], "Seq Scan");
		for (int i = 0; i < h.graphs.length; i++) {
			final int index = i;
			SwingUtilities.invokeAndWait(() -> h.graphs[index].selectOperator(Integer.valueOf(sharedId)));
		}
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(sharedId, selectedPropertyId(h.docks[0]));
			assertEquals(sharedId, selectedPropertyId(h.docks[1]));
			assertEquals(sharedId, selectedPropertyId(h.docks[2]));
			assertTrue(description(h.docks[0]).contains("alpha"), description(h.docks[0]));
			assertTrue(description(h.docks[1]).contains("beta"), description(h.docks[1]));
			assertTrue(description(h.docks[2]).contains("delta") || description(h.docks[2]).contains("gamma"),
					description(h.docks[2]));
		});

		// Copy a different query onto diagram 2. Its SQL pane must show the new text;
		// the other diagrams must keep theirs.
		SwingUtilities.invokeAndWait(() -> {
			h.graphs[1].setDiagramDisplaySql("select swapped_query from beta;");
			h.graphs[1].selectOperator(Integer.valueOf(sharedId));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("select swapped_query from beta;", sqlText(h.docks[1]));
			assertEquals("select * from plan_1;", sqlText(h.docks[0]));
			assertEquals("select * from plan_3;", sqlText(h.docks[2]));
		});
	}

	private void assertSelectionStaysOnOwnDiagram(Harness h, int index, String nodeType) throws Exception {
		int operatorId = firstOperatorId(h.graphs[index], nodeType);
		int[] before = new int[h.docks.length];
		String[] sqlBefore = new String[h.docks.length];
		SwingUtilities.invokeAndWait(() -> {
			for (int i = 0; i < h.docks.length; i++) {
				before[i] = selectedPropertyId(h.docks[i]);
				sqlBefore[i] = sqlText(h.docks[i]);
			}
			h.graphs[index].selectOperator(Integer.valueOf(operatorId));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(operatorId, selectedPropertyId(h.docks[index]),
					"diagram " + (index + 1) + " Properties should show its own operator");
			String desc = description(h.docks[index]);
			assertTrue(desc.toLowerCase().contains(nodeType.toLowerCase().split(" ")[0]),
					"diagram " + (index + 1) + " description: " + desc);
			for (int i = 0; i < h.docks.length; i++) {
				if (i == index) {
					assertEquals("select * from plan_" + (i + 1) + ";", sqlText(h.docks[i]));
					continue;
				}
				assertEquals(before[i], selectedPropertyId(h.docks[i]),
						"diagram " + (i + 1) + " Properties changed after a click on diagram " + (index + 1));
				assertEquals(sqlBefore[i], sqlText(h.docks[i]),
						"diagram " + (i + 1) + " SQL changed after a click on diagram " + (index + 1));
			}
			assertNotEquals(Integer.MIN_VALUE, selectedPropertyId(h.docks[index]));
		});
	}

	private Harness show(boolean keepTabStrip, int count) throws Exception {
		String[] plans = { PLAN_ONE, PLAN_TWO, PLAN_THREE };
		Harness h = new Harness();
		h.graphs = new PlanGraphPanel[count];
		h.docks = new DiagramDockingPanel[count];
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane planTabs = new JTabbedPane();
			BatchResultsHost host = new BatchResultsHost();
			List<BatchResultsHost.BatchGroupModel> models = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				final int n = i + 1;
				int planId = nextPlanId++;
				h.graphs[i] = new PlanGraphPanel(planTabs);
				h.graphs[i].setIDExplainPlan(Integer.valueOf(planId));
				Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
						+ planId + ", 'cross " + planId + "');");
				h.graphs[i].clearPlanData(planId);
				try {
					String json = ExplainTextPlanConverter.resolveToJsonArrayString(plans[i]);
					assertTrue(h.graphs[i].buildPlanData(planId, json), "plan " + n);
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
				h.graphs[i].setDiagramDisplaySql("select * from plan_" + n + ";");
				h.docks[i] = new DiagramDockingPanel(h.graphs[i], PlanDiagramToolbar.createFor(h.graphs[i]), 48,
						() -> h.graphs[n - 1].getDiagramDisplaySql());
				BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
				model.label = "EXPLAIN " + n;
				model.planText = plans[i];
				model.showDiagramTab = true;
				model.hostSharedDiagram = i == 0;
				model.diagramComponent = i == 0 ? null : h.docks[i];
				model.selectTab = BatchResultsHost.TAB_DIAGRAM;
				if (keepTabStrip) {
					model.resultsComponent = new JPanel();
				}
				models.add(model);
			}
			host.setSharedDiagram(h.docks[0]);
			JPanel source = new JPanel(new BorderLayout());
			source.add(new JScrollPane(host), BorderLayout.CENTER);
			planTabs.addTab("plan", source);
			host.showGroups(models);
			host.showGroups(models);
			frame = new JFrame("cross-diagram");
			frame.add(planTabs);
			frame.setSize(1400, 900);
			frame.setVisible(true);
		});
		Thread.sleep(800);
		return h;
	}

	private static int firstOperatorId(PlanGraphPanel graph, String nodeType) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + graph.getIdExplainPlan()
						+ " and node_type = '" + nodeType + "'\n"
						+ "order by id_explain_plan_property");
		assertTrue(rows != null && !rows.isEmpty(), nodeType + " missing from plan " + graph.getIdExplainPlan());
		return ((JsonObject) rows.get(0)).getInteger("id");
	}

	private static int selectedPropertyId(DiagramDockingPanel dock) {
		try {
			Field field = OperationPropertiesPanel.class.getDeclaredField("selectedOperatorPropertyId");
			field.setAccessible(true);
			return field.getInt(dock.getOperatorDetailsPanel().getPropertiesPanel());
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	private static String description(DiagramDockingPanel dock) {
		JTextPane pane = find(dock.getOperatorDetailsPanel(), JTextPane.class);
		return pane == null || pane.getText() == null ? "" : pane.getText();
	}

	private static String sqlText(DiagramDockingPanel dock) {
		JTextArea area = find(dock.getSqlPanel(), JTextArea.class);
		return area == null || area.getText() == null ? "" : area.getText();
	}

	private static <T> T find(Container root, Class<T> type) {
		if (root == null) {
			return null;
		}
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) {
				return type.cast(child);
			}
			if (child instanceof Container) {
				T found = find((Container) child, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static final class Harness {
		PlanGraphPanel[] graphs;
		DiagramDockingPanel[] docks;
	}
}
