package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;

/**
 * A Hash Join's Inner is a Hash whose only child is a leaf scan. The Hash and that scan
 * should sit one row below the join, the same as a leaf Inner, not drop to the leaf's row.
 */
class GxdHashInnerLayoutTest {

	private static PlanGraphPanel graph;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-gxd-hash-layout");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void hashInnerChainSitsJustBelowJoin() throws Exception {
		assertHashInnerBesideJoin("/gxd_genotype_summary_view_json_plan.txt", 920001, false);
	}

	@Test
	void hashInnerChainSitsJustBelowJoinFromTextPlan() throws Exception {
		assertHashInnerBesideJoin("/gxd_genotype_summary_view_text_plan.txt", 920002, true);
	}

	private static void assertHashInnerBesideJoin(String resourcePath, int planId, boolean textPlan)
			throws Exception {
		String planField;
		try (InputStream in = GxdHashInnerLayoutTest.class.getResourceAsStream(resourcePath)) {
			planField = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		String json = textPlan
				? com.williammeitzen.peps.model.ExplainTextPlanConverter.resolveToJsonArrayString(planField)
				: planField;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'gxd-hash-inner-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		JsonObject join = row(planId, "%Hash%Join", null, "Anti");
		JsonObject hash = row(planId, "%Hash", null, null);
		JsonObject scan = row(planId, "%Seq Scan", "ap", null);
		int joinY = join.getInteger("y");
		assertEquals(joinY + 1, hash.getInteger("y"),
				"Parallel Hash (Inner of the join) should sit just below the join");
		assertEquals(hash.getInteger("y"), scan.getInteger("y"),
				"the scan under Parallel Hash should share its row");
	}

	private static JsonObject row(int planId, String nodeType, String alias, String joinType) {
		String sql = "select coalesce(operator_display_number, id_explain_plan_property) as n\n"
				+ ", y_cart as y, node_type, alias\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + planId + "\n"
				+ "and node_type like '" + nodeType.replace("'", "''") + "'\n";
		if (alias != null) {
			sql += "and alias = '" + alias.replace("'", "''") + "'\n";
		}
		if (joinType != null) {
			sql += "and join_type = '" + joinType.replace("'", "''") + "'\n";
		}
		sql += "order by id_explain_plan_property limit 1";
		JsonObject found = Database.row(sql);
		assertTrue(found != null && found.get("y") != null, "missing " + nodeType + " " + alias);
		return found;
	}
}
