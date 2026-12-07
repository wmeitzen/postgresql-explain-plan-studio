package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/**
 * Connectors between two depths must not cross. In the gxd genotype plan, Index Scan on
 * {@code s} (a Nested Loop's Inner) used to run up past the Materialize subtree's connector.
 */
class GxdConnectorCrossingTest {

	private static PlanGraphPanel graph;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-gxd-connector-crossing");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void jsonPlanHasNoConnectorCrossings() throws Exception {
		assertNoCrossings("/gxd_genotype_summary_view_json_plan.txt", 940001, false);
	}

	@Test
	void textPlanHasNoConnectorCrossings() throws Exception {
		assertNoCrossings("/gxd_genotype_summary_view_text_plan.txt", 940002, true);
	}

	/** Hash and Memoize Inner chains must not be pulled into a row another branch's connector crosses. */
	@Test
	void allCelllineViewHasNoConnectorCrossings() throws Exception {
		String planField;
		try (InputStream in = GxdConnectorCrossingTest.class.getResourceAsStream("/all_cellline_view_json_plan.txt")) {
			planField = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		int planId = 940003;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'cellline-crossing');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, ExplainTextPlanConverter.resolveToJsonArrayString(planField)));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		assertEquals(0, graph.connectorCrossings(planId), "all_cellline_view connectors cross");
	}

	private static void assertNoCrossings(String resourcePath, int planId, boolean textPlan) throws Exception {
		String planField;
		try (InputStream in = GxdConnectorCrossingTest.class.getResourceAsStream(resourcePath)) {
			planField = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		String json = textPlan ? ExplainTextPlanConverter.resolveToJsonArrayString(planField) : planField;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'gxd-crossing-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		assertEquals(0, graph.connectorCrossings(planId), resourcePath + " connectors cross");

		JsonArray offRow = Database.rows("select coalesce(P.operator_display_number, P.id_explain_plan_property) as n\n"
				+ "from explain_plan_operator_annotations as P\n"
				+ "join explain_plan_operator_annotations as C on C.id_explain_plan = P.id_explain_plan\n"
				+ " and C.parent_id_explain_plan_property = P.id_explain_plan_property\n"
				+ "where P.id_explain_plan = " + planId + "\n"
				+ "and (select count(*) from explain_plan_operator_annotations as K\n"
				+ "  where K.id_explain_plan = P.id_explain_plan\n"
				+ "  and K.parent_id_explain_plan_property = P.id_explain_plan_property) = 1\n"
				+ "and P.y_cart <> C.y_cart");
		assertTrue(offRow == null || offRow.isEmpty(),
				resourcePath + " single-child parents off their child's row: " + offRow);

		assertEquals(rowOf(planId, 30), rowOf(planId, 19),
				resourcePath + " Materialize #19's subtree should rise into the row beside Index Scan #30");
	}

	private static int rowOf(int planId, int displayNumber) {
		JsonObject r = Database.row("select y_cart as y from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + planId + " and operator_display_number = " + displayNumber);
		assertTrue(r != null && r.get("y") != null, "missing operator #" + displayNumber);
		return r.getInteger("y");
	}
}
