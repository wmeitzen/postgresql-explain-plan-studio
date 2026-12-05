package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

class NestedLoopOuterInnerTest {

	private static PlanGraphPanel graph;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-nl-order");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
		String raw = Files.readString(Path.of("src/test/resources/gxd_genotype_summary_view_json_plan.txt"),
				StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values (400000, 'nl');");
		graph.clearPlanData(400000);
		assertTrue(graph.buildPlanData(400000, json));
	}

	@Test
	void leftTopPutsOuterAboveInner() {
		graph.layoutIngestedPlan(400000, PlanLayoutOrientation.LEFT_TOP);
		assertJoinChildrenOrderedByYCart();
	}

	@Test
	void topCenterPutsOuterLeftOfInner() {
		graph.layoutIngestedPlan(400000, PlanLayoutOrientation.TOP_CENTER);
		JsonArray joins = Database.rows(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = 400000 and node_type = 'Nested Loop'");
		for (Object o : joins) {
			int id = ((JsonObject) o).getInteger("id");
			JsonArray kids = Database.rows(
					"select parent_relationship as rel, box_left from explain_plan_operator_annotations\n"
							+ "where id_explain_plan = 400000 and parent_id_explain_plan_property = " + id + "\n"
							+ "and parent_relationship in ('Outer','Inner') order by box_left");
			if (kids == null || kids.size() < 2) {
				continue;
			}
			assertEquals("Outer", ((JsonObject) kids.get(0)).get("rel"),
					"Outer must be left of Inner for Nested Loop id " + id);
		}
	}

	@Test
	void nestedLoopDescriptionNamesOuterAndInner() {
		graph.layoutIngestedPlan(400000, PlanLayoutOrientation.LEFT_TOP);
		JsonObject nl = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = 400000 and operator_display_number = 7");
		String text = graph.getOperatorDescription(nl.getInteger("id"));
		assertTrue(text.startsWith("This <b>Nested Loop</b>"), text);
		assertTrue(text.contains("<b>Hash Join</b> (#8, the outer loop)"), text);
		assertTrue(text.contains("(#12, the inner loop)"), text);
		assertTrue(text.contains("<b>") && text.contains("Index Scan"), text);
		// #7 emits exact 2.2k rows / 146kB (loops ≤ 1 — no tilde).
		assertTrue(text.contains("All matching 2.2k rows (weighing 146kB) are returned."), text);
		assertTrue(!text.contains("~2.2k") && !text.contains("~146kB"), text);
		assertTrue(!text.contains("record") && !text.contains("outer set") && !text.contains("inner set"), text);

		// #20 multiplies average×loops → approximate; tilde on both values.
		JsonObject other = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = 400000 and operator_display_number = 20");
		String otherText = graph.getOperatorDescription(other.getInteger("id"));
		assertTrue(otherText.contains("All matching ~349k rows (weighing ~39MB) are returned."), otherText);
	}

	private static void assertJoinChildrenOrderedByYCart() {
		JsonArray joins = Database.rows(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = 400000\n"
						+ "and (node_type = 'Nested Loop' or node_type like '%Join%')");
		for (Object o : joins) {
			int id = ((JsonObject) o).getInteger("id");
			JsonArray kids = Database.rows(
					"select parent_relationship as rel from explain_plan_operator_annotations\n"
							+ "where id_explain_plan = 400000 and parent_id_explain_plan_property = " + id + "\n"
							+ "and parent_relationship in ('Outer','Inner') order by y_cart");
			if (kids == null || kids.size() < 2) {
				continue;
			}
			assertEquals("Outer", ((JsonObject) kids.get(0)).get("rel"),
					"Outer must sort before Inner for join id " + id);
		}
	}
}
