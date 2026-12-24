package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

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
		graph.setLineThicknessBy(Utils.LineThicknesses.ACTUAL_DATA_MASS);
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
		assertDescContains(planId, "Nested Loop", "outer loop", "inner loop");
		assertDescContains(planId, "Hash Join", "in-memory lookup structure", "outer input", "inner input");
		assertDescContains(planId, "Merge Join", "merges", "and", "that matches", "outer input");
		assertDescContains(planId, "Seq Scan", "reads and emits all data", "in");
		assertDescContains(planId, "Index Scan", "finds rows in", "using");
		assertDescContains(planId, "Sort", "Disk Sort", "sorts", "by");
		assertDescContains(planId, "Gather", "parallel workers", "undefined order", "from", "Append");
		assertDescContains(planId, "Materialize", "retains the", "rows produced by",
				"to read them multiple times", "without having to re-execute");
		assertDescContains(planId, "Append", "concatenates rows", "likely UNION ALL");
		assertDescContains(planId, "Unique", "duplicate rows");
		assertDescContains(planId, "Hash", "creates an in-memory lookup structure", "Hash Join");
	}

	@Test
	void limitAndMemoizeAndGatherMergeFromText() throws Exception {
		int limitId = ingest("explain-text/02-limit-seq-scan.txt");
		assertDescContains(limitId, "Limit", "specified number of rows", "Seq Scan");

		int memoId = ingest("explain-text/08-memoize-cache.txt");
		assertDescContains(memoId, "Memoize", "caches results from", "Index Scan",
				"looking up cache entries by", "p._strain_key");

		int gmId = ingest("explain-text/12-parallel-workers-detail-and-planning.txt");
		assertDescContains(gmId, "Gather Merge", "preserving any ordering", "from");
		assertDescContains(gmId, "Parallel Seq Scan", "reads", "from", "parallel_test",
				"emits the", "that match");
		assertDescContains(gmId, "Sort", "sorts", "data_value");
	}

	@Test
	void hashJoinMentionsHashCond() throws Exception {
		int planId = ingest("explain-text/04-hash-join-analyze.txt");
		assertDescContains(planId, "Hash Join", "t1.id = t2.id", "<b>Hash Cond</b>", "in-memory lookup structure");
		assertDescContains(planId, "Hash", "creates an in-memory lookup structure", "Hash Join", "t2");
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
		assertDescContains(planId, "Hash Join", "disk lookup structure", "<b>Hash Cond</b>", "a.id = b.id");
		assertDescContains(planId, "Hash", "creates a disk lookup structure", "b");
		JsonObject join = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Hash Join'");
		String desc = graph.getOperatorDescription(join.getInteger("id"));
		assertFalse(desc.contains(" ..."), desc);
	}

	@Test
	void hashJoinTruncatesLongHashCond() {
		String cond = "(((\"*SELECT* 1_1\".nspname_1).sql_identifier) = (\"*SELECT* 1\".constraint_schema))";
		assertEquals("(((\"*SELECT* 1_1\".nspname ...", PlanGraphPanel.truncatePlanText(cond, 25));
		assertTrue(cond.startsWith(PlanGraphPanel.truncatePlanText(cond, 25).substring(0, 25)));
	}

	@Test
	void seqScanWithFilterUsesWhereNotApplyingFilter() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Seq Scan\",\"Relation Name\":\"peps_demo_dml\","
				+ "\"Alias\":\"peps_demo_dml\",\"Filter\":\"(peps_demo_dml.id = 3)\","
				+ "\"Plan Rows\":1,\"Plan Width\":6,"
				+ "\"Actual Rows\":1,\"Actual Loops\":1,"
				+ "\"Rows Removed by Filter\":2523,"
				+ "\"Output\":[\"peps_demo_dml.id\"]"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'seq-filter-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		assertDescContains(planId, "Seq Scan",
				"reads 2.5k rows from", "peps_demo_dml",
				"emits the 1 row that match", "peps_demo_dml.id = 3");
		JsonObject scan = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Seq Scan'");
		String desc = graph.getOperatorDescription(scan.getInteger("id"));
		assertFalse(desc.contains("applying Filter"), desc);
		assertFalse(desc.contains("all data"), desc);
		assertFalse(desc.contains("The filter"), desc);
		assertFalse(desc.contains("weighing"), desc);
	}

	@Test
	void seqScanFilterSentenceTruncatesAndUsesApproxRowsRemoved() throws Exception {
		String longFilter = "c.is_active AND (c.customer_type <> 'internal')";
		String json = "[{\"Plan\":{"
				+ "\"Node Type\":\"Seq Scan\",\"Relation Name\":\"customers\","
				+ "\"Alias\":\"c\",\"Filter\":\"" + longFilter + "\","
				+ "\"Plan Rows\":24612,\"Plan Width\":40,"
				+ "\"Actual Rows\":24182,\"Actual Loops\":3,"
				+ "\"Rows Removed by Filter\":841"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'seq-filter-trunc-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		JsonObject scan = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Seq Scan'");
		String desc = graph.getOperatorDescription(scan.getInteger("id"));
		// loops=3 → totals are approximate; filter truncated to 32 chars in the emit clause
		assertTrue(desc.contains("reads ~75k rows from <b>customers</b>"), desc);
		assertTrue(desc.contains(
				"emits the ~73k rows that match <b>c.is_active AND (c.customer_type ...</b>"),
				desc);
	}

	@Test
	void leafResultUnderInsertDoesNotInventOperatorChild() throws Exception {
		String text = ""
				+ "Insert on peps_demo_dml  (cost=0.00..0.01 rows=1 width=0)\n"
				+ "  ->  Result  (cost=0.00..0.01 rows=1 width=0)";
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(text);
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'Insert_" + planId + "');");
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
				+ "\"Recheck Cond\":\"(o.id = 1)\","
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

		assertDescContains(planId, "Aggregate", "groups the rows", "in-memory lookup structure", "a.x",
				"aggregate function(s), such as count()");
		assertDescContains(planId, "CTE Scan", "cte1", "materialized");
		assertDescContains(planId, "Bitmap Heap Scan", "reads and emits rows in", "orders", "Bitmap Index Scan");
		assertDescContains(planId, "Bitmap Index Scan", "orders_pkey", "mark matching row locations",
				"row count is shown because the", "emits bitmaps, not row data (Plan Width = 0)",
				"mass cannot be calculated");
		assertDescContains(planId, "Index Only Scan", "finds rows in", "items_pkey");

		JsonObject heapSouth = Database.row(
				"select south_2_text, south_3_text, south_4_text\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and node_type = 'Bitmap Heap Scan'");
		assertEquals("orders", heapSouth.getString("south_2_text"));
		assertEquals("as o", heapSouth.getString("south_3_text"));
		assertTrue(heapSouth.getString("south_4_text").startsWith("Recheck Cond:"),
				heapSouth.getString("south_4_text"));
		assertTrue(heapSouth.getString("south_4_text").contains("o.id = 1"),
				heapSouth.getString("south_4_text"));
	}

	@Test
	void parallelBitmapHeapScanShowsRelationAliasRecheckOnDiagram() throws Exception {
		// Text EXPLAIN stores Node Type as "Parallel Bitmap Heap Scan" (stackoverflow 8.2).
		String json = "[{\"Plan\":{"
				+ "\"Node Type\":\"Parallel Bitmap Heap Scan\","
				+ "\"Parallel Aware\":true,"
				+ "\"Relation Name\":\"report\",\"Alias\":\"r\","
				+ "\"Recheck Cond\":\"(org_id = 479360)\","
				+ "\"Rows Removed by Index Recheck\":21,"
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Bitmap Index Scan\",\"Index Name\":\"idx_kr_org_date_camp\","
				+ "\"Index Cond\":\"(org_id = 479360)\""
				+ "}]"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'parallel-bitmap-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		JsonObject heapSouth = Database.row(
				"select node_type, south_2_text, south_3_text, south_4_text\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and node_type like '%Bitmap Heap Scan%'");
		assertEquals("report", heapSouth.getString("south_2_text"), String.valueOf(heapSouth));
		assertEquals("as r", heapSouth.getString("south_3_text"), String.valueOf(heapSouth));
		assertTrue(heapSouth.getString("south_4_text").startsWith("Recheck Cond:"),
				String.valueOf(heapSouth));
		assertTrue(heapSouth.getString("south_4_text").contains("org_id = 479360"),
				String.valueOf(heapSouth));
	}

	@Test
	void bitmapOperatorsPreferRowCountUnderMass() throws Exception {
		String json = "[{\"Plan\":{"
				+ "\"Node Type\":\"Bitmap Heap Scan\",\"Relation Name\":\"orders\","
				+ "\"Plan Rows\":10,\"Plan Width\":40,\"Actual Rows\":10,\"Actual Loops\":1,"
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"BitmapOr\",\"Plan Rows\":12,\"Plan Width\":0,"
				+ "\"Actual Rows\":0,\"Actual Loops\":1,\"Plans\":[{"
				+ "\"Node Type\":\"Bitmap Index Scan\",\"Index Name\":\"orders_a\","
				+ "\"Index Cond\":\"(a = 1)\",\"Plan Rows\":5,\"Plan Width\":0,"
				+ "\"Actual Rows\":5,\"Actual Loops\":1"
				+ "},{"
				+ "\"Node Type\":\"Bitmap Index Scan\",\"Index Name\":\"orders_b\","
				+ "\"Index Cond\":\"(b = 2)\",\"Plan Rows\":7,\"Plan Width\":0,"
				+ "\"Actual Rows\":7,\"Actual Loops\":1"
				+ "}]"
				+ "}]"
				+ "}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'bitmap-mass-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		// Default Line Thickness is Mass (using Actual Rows); bitmap nodes should still label by rows.
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);

		assertDescContains(planId, "BitmapOr", "Plan Width is 0", "Line Thickness is Mass",
				"Actual Rows as 0");

		JsonObject index = Database.row(
				"select arrow_text, actual_rows_label_string, actual_data_size_label_string\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and node_type = 'Bitmap Index Scan'\n"
						+ "order by operator_display_number limit 1");
		assertEquals(index.getString("actual_rows_label_string"), index.getString("arrow_text"));
		assertFalse(Objects.equals(index.getString("actual_data_size_label_string"),
				index.getString("arrow_text")));

		JsonObject combine = Database.row(
				"select arrow_text, estimated_rows_label_string, actual_data_size_label_string\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'BitmapOr'");
		assertEquals(combine.getString("estimated_rows_label_string"), combine.getString("arrow_text"));
		assertFalse(Objects.equals(combine.getString("actual_data_size_label_string"),
				combine.getString("arrow_text")));
	}

	@Test
	void indexOnlyScanStatesTableChecksFromHeapFetches() throws Exception {
		int zeroId = ingestIndexOnly(0, 1000);
		assertDescContains(zeroId, "Index Only Scan", "without reading the table");

		int someId = ingestIndexOnly(3, 1000);
		assertDescContains(someId, "Index Only Scan", "it read the table to confirm that some of the matching entries",
				"are visible to this query");
		assertFalse(graph.getOperatorDescription(indexOnlyAnnotation(someId)).contains("(out of"));
		assertFalse(graph.getOperatorDescription(indexOnlyAnnotation(someId)).contains("without reading the table"));
	}

	@Test
	void groupAggregateSortedUsesAlreadySortedAndCountDefault() throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"GroupAggregate\",\"Strategy\":\"Sorted\",\"Plans\":["
				+ "{\"Node Type\":\"Sort\",\"Parent Relationship\":\"Outer\",\"Sort Key\":[\"s_i_id\"],\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"stock\",\"Parent Relationship\":\"Outer\",\"Plans\":[]}"
				+ "]}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name, explain_sql_command) values ("
				+ planId + ", 'groupagg-" + planId + "',"
				+ " 'explain select s_i_id, count(*) from stock group by s_i_id');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and (node_type = 'GroupAggregate' or node_type = 'Aggregate')");
		String desc = graph.getOperatorDescription(op.getInteger("id"));
		assertTrue(desc.contains("groups the already sorted rows from <b>Sort</b>"), desc);
		assertTrue(desc.contains("by <b>s_i_id</b>"), desc);
		assertTrue(desc.contains("aggregate function(s), such as count()"), desc);
		assertFalse(desc.contains("Strategy"), desc);
	}

	@Test
	void aggregateExampleUsesFirstCommonFunctionFromSql() throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"Aggregate\",\"Strategy\":\"Sorted\","
				+ "\"Group Key\":[\"g\"],\"Plans\":["
				+ "{\"Node Type\":\"Sort\",\"Parent Relationship\":\"Outer\",\"Plans\":[]}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name, explain_sql_command) values ("
				+ planId + ", 'agg-sql-" + planId + "',"
				+ " 'select g, avg(x), sum(y) from t group by g');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Aggregate'");
		String desc = graph.getOperatorDescription(op.getInteger("id"));
		assertTrue(desc.contains("such as avg()"), desc);
		assertFalse(desc.contains("such as sum()"), desc);
		assertFalse(desc.contains("such as count()"), desc);
	}

	@Test
	void seqScanNeverExecutedUsesNormallyWording() throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"item\","
				+ "\"Actual Rows\":0,\"Actual Loops\":0,\"Plans\":[]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'seq-never-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Seq Scan'");
		String desc = graph.getOperatorDescription(op.getInteger("id"));
		assertTrue(desc.startsWith("Normally, this <b>Seq Scan</b> reads and emits all data in <b>item</b>"), desc);
		assertTrue(desc.contains("but since Actual Loops = 0, the operator was never executed."), desc);
		assertFalse(desc.startsWith("This "), desc);
	}

	@Test
	void hashNeverExecutedUsesNormallyWording() throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"Hash Join\",\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"empty\",\"Parent Relationship\":\"Outer\","
				+ "\"Actual Rows\":0,\"Actual Loops\":1,\"Plans\":[]},"
				+ "{\"Node Type\":\"Hash\",\"Parent Relationship\":\"Inner\",\"Actual Rows\":0,\"Actual Loops\":0,\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"item\",\"Parent Relationship\":\"Outer\","
				+ "\"Actual Rows\":0,\"Actual Loops\":0,\"Plans\":[]}"
				+ "]}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'hash-never-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Hash'");
		String desc = graph.getOperatorDescription(op.getInteger("id"));
		assertTrue(desc.startsWith("Normally, this <b>Hash</b> creates an in-memory lookup structure from"), desc);
		assertTrue(desc.contains("but since Actual Loops = 0, the operator was never executed."), desc);
		assertFalse(desc.startsWith("This "), desc);
	}

	@Test
	void materializeMentionsStorageOnlyWhenPresent() throws Exception {
		int noStorage = ingestMaterialize(null);
		String plain = graph.getOperatorDescription(materializeAnnotation(noStorage));
		assertTrue(plain.contains("retains the sorted rows produced by <b>Sort</b>"), plain);
		assertTrue(plain.contains("to read them multiple times without having to re-execute the <b>Sort</b>"), plain);
		assertFalse(plain.contains(" in memory"), plain);
		assertFalse(plain.contains(" on disk"), plain);

		int memory = ingestMaterialize("Memory");
		String mem = graph.getOperatorDescription(materializeAnnotation(memory));
		assertTrue(mem.contains(" in memory, allowing "), mem);
		assertFalse(mem.contains(" on disk"), mem);

		int disk = ingestMaterialize("Disk");
		String diskDesc = graph.getOperatorDescription(materializeAnnotation(disk));
		assertTrue(diskDesc.contains(" on disk, allowing "), diskDesc);
		assertFalse(diskDesc.contains(" in memory"), diskDesc);
	}

	private static int ingestMaterialize(String storage) throws Exception {
		String storageJson = storage == null ? "" : ",\"Storage\":\"" + storage + "\"";
		String json = "[{\"Plan\":{\"Node Type\":\"Merge Join\",\"Plans\":["
				+ "{\"Node Type\":\"Materialize\",\"Parent Relationship\":\"Inner\"" + storageJson + ",\"Plans\":["
				+ "{\"Node Type\":\"Sort\",\"Parent Relationship\":\"Outer\",\"Plans\":[]}"
				+ "]}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'mat-storage-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		return planId;
	}

	private static int materializeAnnotation(int planId) {
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Materialize'");
		return op.getInteger("id");
	}

	private static int ingestIndexOnly(int heapFetches, int actualRows) throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"Index Only Scan\",\"Index Name\":\"items_pkey\","
				+ "\"Relation Name\":\"items\",\"Actual Rows\":" + actualRows + ",\"Actual Loops\":1,"
				+ "\"Heap Fetches\":" + heapFetches + ",\"Plans\":[]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'ios-fetch-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		return planId;
	}

	private static int indexOnlyAnnotation(int planId) {
		JsonObject op = Database.row(
				"select id_explain_plan_property as id from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Index Only Scan'");
		return op.getInteger("id");
	}

	@Test
	void appendLikelyReasonHelpers() {
		assertTrue(PlanGraphPanel.isAppendMemberScan("Seq Scan"));
		assertTrue(PlanGraphPanel.isAppendMemberScan("Parallel Index Scan"));
		assertFalse(PlanGraphPanel.isAppendMemberScan("Nested Loop"));
		assertTrue(PlanGraphPanel.relationsLookPartitioned(
				java.util.List.of("orders_1", "orders_2", "orders_3")));
		assertFalse(PlanGraphPanel.relationsLookPartitioned(
				java.util.List.of("gxd_genotype", "gxd_allelepair")));
		assertEquals("orders", PlanGraphPanel.partitionRelationStem("orders_1"));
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
