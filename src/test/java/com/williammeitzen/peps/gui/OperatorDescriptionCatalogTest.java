package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** pev/pev2 catalog descriptions bind concrete plan objects. */
class OperatorDescriptionCatalogTest {

	private static PlanGraphPanel graph;
	private static int nextId = 800000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-op-desc-catalog");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void catalogKeysNormalizeVariants() {
		assertEquals("NESTED LOOP", PlanGraphPanel.descriptionCatalogKey("Nested Loop", null));
		assertEquals("NESTED LOOP", PlanGraphPanel.descriptionCatalogKey("Nested Loop Left Join", null));
		assertEquals("NESTED LOOP", PlanGraphPanel.descriptionCatalogKey("Parallel Nested Loop", null));
		assertEquals("HASH JOIN", PlanGraphPanel.descriptionCatalogKey("Hash Anti Join", null));
		assertEquals("HASHAGGREGATE", PlanGraphPanel.descriptionCatalogKey("HashAggregate", null));
		assertEquals("HASHAGGREGATE", PlanGraphPanel.descriptionCatalogKey("Aggregate", "Hashed"));
		assertEquals("AGGREGATE", PlanGraphPanel.descriptionCatalogKey("Aggregate", "Sorted"));
		assertEquals("SEQ SCAN", PlanGraphPanel.descriptionCatalogKey("Parallel Seq Scan", null));
		assertEquals("", PlanGraphPanel.descriptionCatalogKey("Materialize", null));
	}

	@Test
	void gxdBindsJoinsScansHashSortGather() throws Exception {
		int planId = ingest("gxd_genotype_summary_view_json_plan.txt");
		assertDescContains(planId, "Nested Loop", "outer loop", "inner loop", "All matching");
		assertDescContains(planId, "Hash Join", "Hash", "outer input", "inner input");
		assertDescContains(planId, "Merge Join", "join key", "outer input");
		assertDescContains(planId, "Hash", "hash table", "Hash Join");
		assertDescContains(planId, "Seq Scan", "sequentially scanning", "<b>");
		assertDescContains(planId, "Index Scan", "Index Scans perform 2 read", "<b>");
		assertDescContains(planId, "Sort", "sorts a row set");
		assertDescContains(planId, "Gather", "parallel workers", "undefined order");
	}

	@Test
	void limitAndMemoizeAndGatherMergeFromText() throws Exception {
		int limitId = ingest("explain-text/02-limit-seq-scan.txt");
		assertDescContains(limitId, "Limit", "specified number of rows", "Seq Scan");

		int memoId = ingest("explain-text/08-memoize-cache.txt");
		assertDescContains(memoId, "Memoize", "caches the results", "Index Scan");

		int gmId = ingest("explain-text/12-parallel-workers-detail-and-planning.txt");
		assertDescContains(gmId, "Gather Merge", "preserving any ordering", "Workers Launched");
		assertDescContains(gmId, "Parallel Seq Scan", "sequentially scanning", "parallel_test");
		assertDescContains(gmId, "Sort", "sorts a row set", "data_value");
	}

	@Test
	void hashJoinMentionsHashCond() throws Exception {
		int planId = ingest("explain-text/04-hash-join-analyze.txt");
		assertDescContains(planId, "Hash Join", "t1.id = t2.id", "Hash");
		assertDescContains(planId, "Hash", "Hash Join");
	}

	@Test
	void bitmapCteAggregateIndexOnlyFromInlineJson() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Aggregate\",\"Strategy\":\"Hashed\",\"Group Key\":[\"a.x\"],"
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"CTE Scan\",\"CTE Name\":\"cte1\",\"Alias\":\"c\","
				+ "\"Plans\":[]"
				+ "},{"
				+ "\"Node Type\":\"Bitmap Heap Scan\",\"Relation Name\":\"orders\",\"Alias\":\"o\","
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Bitmap Index Scan\",\"Index Name\":\"orders_pkey\","
				+ "\"Parent Relationship\":\"Outer\""
				+ "}]"
				+ "},{"
				+ "\"Node Type\":\"Index Only Scan\",\"Relation Name\":\"items\",\"Index Name\":\"items_pkey\""
				+ "}]"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'inline-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		assertDescContains(planId, "Aggregate", "Hash Aggregate", "groups rows");
		assertDescContains(planId, "CTE Scan", "CTE", "cte1", "materialized");
		assertDescContains(planId, "Bitmap Heap Scan", "Bitmap Index Scan", "orders");
		assertDescContains(planId, "Bitmap Index Scan", "orders_pkey", "Bitmap Heap Scan");
		assertDescContains(planId, "Index Only Scan", "Index Only Scans perform a single", "items_pkey");
	}

	private static int ingest(String fixture) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		assertTrue(json != null && json.contains("\"Plan\""), fixture + " did not resolve");
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'desc-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), fixture + " did not ingest");
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		return planId;
	}

	private static void assertDescContains(int planId, String nodeTypeLike, String... needles) {
		JsonArray ops = Database.rows(
				"select id_explain_plan_property as id, node_type from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + "\n"
						+ "and (node_type = '" + nodeTypeLike.replace("'", "''") + "'\n"
						+ " or node_type like '" + nodeTypeLike.replace("'", "''") + "')\n"
						+ "order by operator_display_number limit 1");
		assertTrue(ops != null && !ops.isEmpty(), "no operator matching " + nodeTypeLike);
		JsonObject op = (JsonObject) ops.get(0);
		String text = graph.getOperatorDescription(op.getInteger("id"));
		assertFalse(text.isEmpty(), nodeTypeLike + " description empty for " + op.get("node_type"));
		for (String needle : needles) {
			assertTrue(text.contains(needle),
					nodeTypeLike + " missing '" + needle + "' in: " + text);
		}
	}
}
