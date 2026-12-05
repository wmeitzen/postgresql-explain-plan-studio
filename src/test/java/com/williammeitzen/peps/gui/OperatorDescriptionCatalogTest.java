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
		assertEquals("MATERIALIZE", PlanGraphPanel.descriptionCatalogKey("Materialize", null));
		assertEquals("APPEND", PlanGraphPanel.descriptionCatalogKey("Append", null));
		assertEquals("MERGE APPEND", PlanGraphPanel.descriptionCatalogKey("Merge Append", null));
		assertEquals("UNIQUE", PlanGraphPanel.descriptionCatalogKey("Unique", null));
		assertEquals("MODIFYTABLE", PlanGraphPanel.descriptionCatalogKey("Insert", null));
		assertEquals("INCREMENTAL SORT", PlanGraphPanel.descriptionCatalogKey("Incremental Sort", null));
	}

	@Test
	void gxdBindsJoinsScansHashSortGather() throws Exception {
		int planId = ingest("gxd_genotype_summary_view_json_plan.txt");
		assertDescContains(planId, "Nested Loop", "outer loop", "inner loop", "All matching");
		assertDescContains(planId, "Hash Join", "in-memory lookup structure", "outer input", "inner input");
		assertDescContains(planId, "Merge Join", "join key", "outer input");
		assertDescContains(planId, "Seq Scan", "reading the table sequentially", "<b>");
		assertDescContains(planId, "Index Scan", "finds rows in", "using");
		assertDescContains(planId, "Sort", "sorts", "by");
		assertDescContains(planId, "Gather", "parallel workers", "undefined order");
		assertDescContains(planId, "Materialize", "stores the result", "in memory");
		assertDescContains(planId, "Append", "concatenates rows");
		assertDescContains(planId, "Unique", "duplicate rows");
		assertDescContains(planId, "Hash", "builds a hash table", "Hash Join");
	}

	@Test
	void limitAndMemoizeAndGatherMergeFromText() throws Exception {
		int limitId = ingest("explain-text/02-limit-seq-scan.txt");
		assertDescContains(limitId, "Limit", "specified number of rows", "Seq Scan");

		int memoId = ingest("explain-text/08-memoize-cache.txt");
		assertDescContains(memoId, "Memoize", "caches results from", "Index Scan",
				"looking up cache entries by", "p._strain_key");

		int gmId = ingest("explain-text/12-parallel-workers-detail-and-planning.txt");
		assertDescContains(gmId, "Gather Merge", "preserving any ordering", "Workers Launched");
		assertDescContains(gmId, "Parallel Seq Scan", "reading the table sequentially", "parallel_test");
		assertDescContains(gmId, "Sort", "sorts", "data_value");
	}

	@Test
	void hashJoinMentionsHashCond() throws Exception {
		int planId = ingest("explain-text/04-hash-join-analyze.txt");
		assertDescContains(planId, "Hash Join", "t1.id = t2.id", "in-memory lookup structure");
		assertDescContains(planId, "Hash", "builds a hash table", "Hash Join", "t2");
	}

	@Test
	void hashJoinUsesDiskWhenBatchesSpill() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Hash Join\",\"Hash Cond\":\"(a.id = b.id)\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"a\",\"Parent Relationship\":\"Outer\"},"
				+ "{\"Node Type\":\"Hash\",\"Hash Batches\":4,\"Parent Relationship\":\"Inner\","
				+ "\"Plans\":[{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"b\"}]}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'hash-disk-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		assertDescContains(planId, "Hash Join", "disk lookup structure", "a.id = b.id");
	}

	@Test
	void leafResultUnderInsertDoesNotInventOperatorChild() throws Exception {
		String text = ""
				+ "Insert on peps_demo_dml  (cost=0.00..0.01 rows=1 width=0)\n"
				+ "  ->  Result  (cost=0.00..0.01 rows=1 width=0)";
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(text);
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'Insert');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		assertDescContains(planId, "Insert", "peps_demo_dml", "Result");
		JsonObject result = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Result'");
		String desc = graph.getOperatorDescription(result.getInteger("id"));
		assertTrue(desc.contains("without scanning a table"), desc);
		assertTrue(!desc.contains("<b>operator</b>") && !desc.contains(" from <b>operator"), desc);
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

		assertDescContains(planId, "Aggregate", "groups rows", "hash table", "a.x");
		assertDescContains(planId, "CTE Scan", "cte1", "materialized");
		assertDescContains(planId, "Bitmap Heap Scan", "orders", "Bitmap Index Scan");
		assertDescContains(planId, "Bitmap Index Scan", "orders_pkey");
		assertDescContains(planId, "Index Only Scan", "without reading the table", "items_pkey");
	}

	@Test
	void outputColumnsTruncatedAfterTwo() {
		assertEquals("<b>a</b>, <b>b</b>",
				PlanGraphPanel.formatNamedItems(java.util.List.of("a", "b"), "columns"));
		assertEquals("<b>a</b>, <b>b</b> and 1 more column",
				PlanGraphPanel.formatNamedItems(java.util.List.of("a", "b", "c"), "columns"));
		assertEquals("<b>a</b>, <b>b</b> and 3 more columns",
				PlanGraphPanel.formatNamedItems(java.util.List.of("a", "b", "c", "d", "e"), "columns"));
		assertEquals("", PlanGraphPanel.formatNamedItems(java.util.List.of(), "columns"));
	}

	@Test
	void remainingOperatorsFromInlineJson() throws Exception {
		String json = ""
				+ "[{\"Plan\":{"
				+ "\"Node Type\":\"ModifyTable\",\"Operation\":\"Insert\",\"Relation Name\":\"t\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Result\",\"One-Time Filter\":\"true\"},"
				+ "{\"Node Type\":\"WindowAgg\",\"Plans\":["
				+ "{\"Node Type\":\"Values Scan\",\"Alias\":\"v\"}"
				+ "]},"
				+ "{\"Node Type\":\"Merge Append\",\"Plans\":["
				+ "{\"Node Type\":\"Sample Scan\",\"Relation Name\":\"s\",\"Sampling Method\":\"bernoulli\"},"
				+ "{\"Node Type\":\"Function Scan\",\"Function Call\":\"generate_series(1,10)\",\"Alias\":\"g\"}"
				+ "]},"
				+ "{\"Node Type\":\"SetOp\",\"Command\":\"Intersect\",\"Strategy\":\"Hashed\",\"Plans\":["
				+ "{\"Node Type\":\"Append\",\"Plans\":["
				+ "{\"Node Type\":\"WorkTable Scan\",\"CTE Name\":\"rec\"}"
				+ "]}"
				+ "]},"
				+ "{\"Node Type\":\"Incremental Sort\",\"Sort Key\":[\"a\",\"b\"],\"Presorted Key\":[\"a\"],\"Plans\":["
				+ "{\"Node Type\":\"ProjectSet\",\"Plans\":["
				+ "{\"Node Type\":\"LockRows\",\"Plans\":["
				+ "{\"Node Type\":\"Tid Scan\",\"Relation Name\":\"tid_t\"}"
				+ "]}"
				+ "]}"
				+ "]}"
				+ "]"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'inline2-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), "inline JSON did not ingest");
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		assertDescContains(planId, "ModifyTable", "Insert", "t");
		assertDescContains(planId, "Result", "One-Time Filter");
		assertDescContains(planId, "WindowAgg", "window functions");
		assertDescContains(planId, "Values Scan", "VALUES");
		assertDescContains(planId, "Merge Append", "preserving their sort order");
		assertDescContains(planId, "Sample Scan", "bernoulli", "s");
		assertDescContains(planId, "Function Scan", "generate_series");
		assertDescContains(planId, "SetOp", "Intersect", "Hashed");
		assertDescContains(planId, "WorkTable Scan", "WITH RECURSIVE", "rec");
		assertDescContains(planId, "Incremental Sort", "presorted", "partially ordered");
		assertDescContains(planId, "ProjectSet", "set-returning");
		assertDescContains(planId, "LockRows", "locks rows");
		assertDescContains(planId, "Tid Scan", "tuple ID", "tid_t");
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
