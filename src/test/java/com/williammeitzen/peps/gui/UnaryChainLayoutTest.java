package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;

/**
 * Unary spines (Subquery Scan → Unique → Sort) must share the child's
 * {@code y_cart} instead of stairstepping down beside a tall Nested Loop.
 */
class UnaryChainLayoutTest {

	private static PlanGraphPanel graph;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-unary-layout");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void unarySubqueryUniqueAlignWithSortOnLeftTop() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Append\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Subquery Scan\",\"Alias\":\"select_1\",\"Parent Relationship\":\"Member\","
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Unique\",\"Parent Relationship\":\"Subquery\","
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Sort\",\"Parent Relationship\":\"Outer\","
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Nested Loop\",\"Parent Relationship\":\"Outer\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"a\",\"Parent Relationship\":\"Outer\"},"
				+ "{\"Node Type\":\"Index Scan\",\"Relation Name\":\"b\",\"Index Name\":\"b_pkey\","
				+ "\"Parent Relationship\":\"Inner\"}"
				+ "]}]}]}]},"
				+ "{\"Node Type\":\"Subquery Scan\",\"Alias\":\"select_2\",\"Parent Relationship\":\"Member\","
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Seq Scan\",\"Relation Name\":\"c\",\"Parent Relationship\":\"Subquery\"}"
				+ "]}"
				+ "]"
				+ "}}]";
		int planId = 910001;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'unary-chain');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		JsonObject subquery = yOf(planId, "Subquery Scan", "select_1");
		JsonObject unique = yOf(planId, "Unique", null);
		JsonObject sort = yOf(planId, "Sort", null);
		assertEquals(sort.getInteger("y"), unique.getInteger("y"),
				"Unique should share Sort's y_cart, not stairstep");
		assertEquals(sort.getInteger("y"), subquery.getInteger("y"),
				"Subquery Scan should share Sort's y_cart, not stairstep");
	}

	@Test
	void leafJoinInnersSitJustBelowOuterSpine() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Nested Loop\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Nested Loop\",\"Parent Relationship\":\"Outer\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Nested Loop\",\"Parent Relationship\":\"Outer\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"a\",\"Parent Relationship\":\"Outer\"},"
				+ "{\"Node Type\":\"Index Scan\",\"Relation Name\":\"b\",\"Index Name\":\"b_pkey\","
				+ "\"Parent Relationship\":\"Inner\"}"
				+ "]},"
				+ "{\"Node Type\":\"Index Scan\",\"Relation Name\":\"c\",\"Index Name\":\"c_pkey\","
				+ "\"Parent Relationship\":\"Inner\"}"
				+ "]},"
				+ "{\"Node Type\":\"Index Scan\",\"Relation Name\":\"d\",\"Index Name\":\"d_pkey\","
				+ "\"Parent Relationship\":\"Inner\"}"
				+ "]"
				+ "}}]";
		int planId = 910002;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'inner-pull');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		org.json.simple.JsonArray inners = Database.rows(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ ", y_cart as y\n"
						+ ", (select P.y_cart from explain_plan_operator_annotations as P\n"
						+ "    where P.id_explain_plan = C.id_explain_plan\n"
						+ "    and P.id_explain_plan_property = C.parent_id_explain_plan_property) as py\n"
						+ "from explain_plan_operator_annotations as C\n"
						+ "where C.id_explain_plan = " + planId + "\n"
						+ "and lower(coalesce(C.parent_relationship, '')) = 'inner'\n"
						+ "order by n");
		assertTrue(inners != null && inners.size() == 3, "expected 3 Inner scans");
		for (int i = 0; i < inners.size(); i++) {
			JsonObject row = (JsonObject) inners.get(i);
			assertEquals(row.getInteger("py") + 1, row.getInteger("y"),
					"Inner #" + row.get("n") + " should sit just below its Nested Loop");
		}
	}

	private static JsonObject yOf(int planId, String nodeType, String alias) {
		String sql = "select coalesce(operator_display_number, id_explain_plan_property) as n\n"
				+ ", y_cart as y, node_type, alias\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + planId + "\n"
				+ "and node_type = '" + nodeType.replace("'", "''") + "'\n";
		if (alias != null) {
			sql += "and alias = '" + alias.replace("'", "''") + "'\n";
		}
		sql += "order by id_explain_plan_property limit 1";
		JsonObject row = Database.row(sql);
		assertTrue(row != null && row.get("y") != null, "missing " + nodeType);
		return row;
	}
}
