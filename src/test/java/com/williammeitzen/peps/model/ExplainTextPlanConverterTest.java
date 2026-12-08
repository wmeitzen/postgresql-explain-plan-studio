package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;
import org.junit.jupiter.api.Test;

class ExplainTextPlanConverterTest {

	@Test
	void sniffDetectsJsonAndText() {
		assertEquals(PlanFormat.JSON, ExplainTextPlanConverter.sniff("[{\"Plan\":{\"Node Type\":\"Result\"}}]"));
		assertEquals(PlanFormat.TEXT, ExplainTextPlanConverter.sniff(
				"Seq Scan on pg_class (cost=0.00..14.56 rows=356 width=273)"));
		assertEquals(PlanFormat.EMPTY, ExplainTextPlanConverter.sniff("   "));
	}

	@Test
	void convertsSimpleSeqScan() throws Exception {
		JsonObject plan = planFromFixture("explain-text/01-seq-scan.txt");
		assertEquals("Seq Scan", plan.get("Node Type"));
		assertEquals("pg_class", plan.get("Relation Name"));
		assertEquals(0.0d, ((Number) plan.get("Startup Cost")).doubleValue(), 0.0001);
		assertEquals(14.56d, ((Number) plan.get("Total Cost")).doubleValue(), 0.0001);
		assertEquals(356L, ((Number) plan.get("Plan Rows")).longValue());
	}

	@Test
	void convertsParentChildLimit() throws Exception {
		JsonObject plan = planFromFixture("explain-text/02-limit-seq-scan.txt");
		assertEquals("Limit", plan.get("Node Type"));
		JsonArray children = (JsonArray) plan.get("Plans");
		assertNotNull(children);
		assertEquals(1, children.size());
		JsonObject child = (JsonObject) children.get(0);
		assertEquals("Seq Scan", child.get("Node Type"));
		assertEquals("Outer", child.get("Parent Relationship"));
	}

	@Test
	void convertsNestedLoopWithIndexCond() throws Exception {
		JsonObject plan = planFromFixture("explain-text/03-nested-loop-join.txt");
		assertEquals("Nested Loop", plan.get("Node Type"));
		assertEquals("Inner", plan.get("Join Type"));
		JsonArray children = (JsonArray) plan.get("Plans");
		assertEquals(2, children.size());
		JsonObject outer = (JsonObject) children.get(0);
		JsonObject inner = (JsonObject) children.get(1);
		assertEquals("Seq Scan", outer.get("Node Type"));
		assertEquals("Outer", outer.get("Parent Relationship"));
		assertEquals("Index Scan", inner.get("Node Type"));
		assertEquals("Inner", inner.get("Parent Relationship"));
		assertEquals("t2_pkey", inner.get("Index Name"));
		assertEquals("id = t1.id", inner.get("Index Cond"));
	}

	@Test
	void convertsHashJoinAnalyzeAndTiming() throws Exception {
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(loadFixture("explain-text/04-hash-join-analyze.txt"));
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		JsonObject wrapper = (JsonObject) array.get(0);
		assertEquals(0.150d, ((Number) wrapper.get("Planning Time")).doubleValue(), 0.0001);
		assertEquals(0.090d, ((Number) wrapper.get("Execution Time")).doubleValue(), 0.0001);
		JsonObject plan = (JsonObject) wrapper.get("Plan");
		assertEquals("Hash Join", plan.get("Node Type"));
		assertEquals("Inner", plan.get("Join Type"));
		assertEquals(0.050d, ((Number) plan.get("Actual Startup Time")).doubleValue(), 0.0001);
		assertEquals("t1.id = t2.id", plan.get("Hash Cond"));
		JsonArray children = (JsonArray) plan.get("Plans");
		assertEquals(2, children.size());
		JsonObject hash = (JsonObject) children.get(1);
		assertEquals("Hash", hash.get("Node Type"));
		JsonArray hashChildren = (JsonArray) hash.get("Plans");
		assertEquals(1, hashChildren.size());
		assertEquals("Seq Scan", ((JsonObject) hashChildren.get(0)).get("Node Type"));
	}

	@Test
	void convertsBuffersAndWorkers() throws Exception {
		JsonObject plan = planFromFixture("explain-text/05-buffers-workers.txt");
		assertEquals("Gather", plan.get("Node Type"));
		assertEquals(2L, ((Number) plan.get("Workers Planned")).longValue());
		assertEquals(2L, ((Number) plan.get("Workers Launched")).longValue());
		JsonObject child = (JsonObject) ((JsonArray) plan.get("Plans")).get(0);
		assertEquals("Parallel Seq Scan", child.get("Node Type"));
		assertEquals(Boolean.TRUE, child.get("Parallel Aware"));
		assertEquals("Seq Scan",
				ExplainTextPlanConverter.resolveIconNodeType(
						(String) child.get("Node Type"), null, null, null));
		assertEquals("flag = true", child.get("Filter"));
		assertEquals(12L, ((Number) child.get("Shared Hit Blocks")).longValue());
		assertEquals(3L, ((Number) child.get("Shared Read Blocks")).longValue());
	}

	@Test
	void parsesSampleScanFilterAndRowsRemoved() throws Exception {
		JsonObject plan = planFromFixture("explain-text/09-sample-scan-filter.txt");
		assertEquals("Sample Scan", plan.get("Node Type"));
		assertEquals("pg_class", plan.get("Relation Name"));
		assertEquals("c.relkind = 'r'", plan.get("Filter"));
		assertEquals(252L, ((Number) plan.get("Rows Removed by Filter")).longValue());
		assertEquals("bernoulli", plan.get("Sampling Method"));
		assertEquals(7.0d, ((Number) plan.get("Repeatable Seed")).doubleValue(), 0.0001);
		assertEquals("c.relkind = 'r'",
				ExplainTextPlanConverter.normalizePlanExpression("(c.relkind = 'r'::\"char\")"));
	}

	@Test
	void parsesSortMethodDiskIntoJsonSiblingFields() throws Exception {
		JsonObject plan = planFromFixture("explain-text/11-sort-external-merge-disk.txt");
		assertEquals("Sort", plan.get("Node Type"));
		assertEquals("external merge", plan.get("Sort Method"));
		assertEquals("Disk", plan.get("Sort Space Type"));
		assertEquals(31120.0d, ((Number) plan.get("Sort Space Used")).doubleValue(), 0.0001);
	}

	@Test
	void parsesIncrementalSortFullSortGroupsAndPresortedKey() throws Exception {
		JsonObject plan = planFromFixture("explain-text/10-incremental-sort-groups.txt");
		assertEquals("Limit", plan.get("Node Type"));
		JsonObject incremental = (JsonObject) ((JsonArray) plan.get("Plans")).get(0);
		assertEquals("Incremental Sort", incremental.get("Node Type"));
		JsonArray presorted = (JsonArray) incremental.get("Presorted Key");
		assertNotNull(presorted);
		assertEquals(1, presorted.size());
		assertEquals("x.proname", presorted.get(0));
		JsonObject fullSort = (JsonObject) incremental.get("Full-sort Groups");
		assertNotNull(fullSort);
		assertEquals(1L, ((Number) fullSort.get("Group Count")).longValue());
		JsonArray methods = (JsonArray) fullSort.get("Sort Methods Used");
		assertNotNull(methods);
		assertEquals("quicksort", methods.get(0));
		JsonObject memory = (JsonObject) fullSort.get("Sort Space Memory");
		assertNotNull(memory);
		assertEquals(27.0d, ((Number) memory.get("Average Sort Space Used")).doubleValue(), 0.0001);
		assertEquals(27.0d, ((Number) memory.get("Peak Sort Space Used")).doubleValue(), 0.0001);
	}

	@Test
	void parsesMemoizeCacheDetails() throws Exception {
		JsonObject plan = planFromFixture("explain-text/08-memoize-cache.txt");
		JsonObject memoize = (JsonObject) ((JsonArray) plan.get("Plans")).get(1);
		assertEquals("Memoize", memoize.get("Node Type"));
		assertEquals("p._strain_key", memoize.get("Cache Key"));
		assertEquals("logical", memoize.get("Cache Mode"));
		assertEquals(961954L, ((Number) memoize.get("Cache Hits")).longValue());
		assertEquals(77L, ((Number) memoize.get("Cache Misses")).longValue());
		assertEquals(0L, ((Number) memoize.get("Cache Evictions")).longValue());
		assertEquals(0L, ((Number) memoize.get("Cache Overflows")).longValue());
		assertEquals(10.0d, ((Number) memoize.get("Peak Memory Usage")).doubleValue(), 0.0001);
		assertEquals(304L, ((Number) memoize.get("Shared Hit Blocks")).longValue());
	}

	@Test
	void parsesWorkerDetailBlocksIntoJsonWorkersArray() throws Exception {
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(
				loadFixture("explain-text/12-parallel-workers-detail-and-planning.txt"));
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		JsonObject wrapper = (JsonObject) array.get(0);
		JsonObject planning = (JsonObject) wrapper.get("Planning");
		assertNotNull(planning, "Planning trailer should map like FORMAT JSON");
		assertEquals(15L, ((Number) planning.get("Shared Hit Blocks")).longValue());
		assertEquals(0.315d, ((Number) wrapper.get("Planning Time")).doubleValue(), 0.0001);
		assertEquals(140.635d, ((Number) wrapper.get("Execution Time")).doubleValue(), 0.0001);

		JsonObject plan = (JsonObject) wrapper.get("Plan");
		JsonObject gatherMerge = (JsonObject) ((JsonArray) plan.get("Plans")).get(0);
		assertEquals(5L, ((Number) gatherMerge.get("Workers Planned")).longValue());
		assertEquals(5L, ((Number) gatherMerge.get("Workers Launched")).longValue());

		JsonObject sort = (JsonObject) ((JsonArray) gatherMerge.get("Plans")).get(0);
		assertEquals("top-N heapsort", sort.get("Sort Method"));
		assertEquals(163.0d, ((Number) sort.get("Sort Space Used")).doubleValue(), 0.0001);
		JsonArray sortWorkers = (JsonArray) sort.get("Workers");
		assertNotNull(sortWorkers);
		assertEquals(2, sortWorkers.size());
		JsonObject sortWorker1 = (JsonObject) sortWorkers.get(1);
		assertEquals(1L, ((Number) sortWorker1.get("Worker Number")).longValue());
		assertEquals(112.271d, ((Number) sortWorker1.get("Actual Startup Time")).doubleValue(), 0.0001);
		assertEquals(1000L, ((Number) sortWorker1.get("Actual Rows")).longValue());
		assertEquals("top-N heapsort", sortWorker1.get("Sort Method"));
		assertEquals(164.0d, ((Number) sortWorker1.get("Sort Space Used")).doubleValue(), 0.0001);

		JsonObject parallelSeqScan = (JsonObject) ((JsonArray) sort.get("Plans")).get(0);
		assertEquals("Parallel Seq Scan", parallelSeqScan.get("Node Type"));
		assertEquals(142500L, ((Number) parallelSeqScan.get("Shared Hit Blocks")).longValue());
		assertEquals(750082L, ((Number) parallelSeqScan.get("Rows Removed by Filter")).longValue());
		JsonArray scanWorkers = (JsonArray) parallelSeqScan.get("Workers");
		assertNotNull(scanWorkers);
		assertEquals(2, scanWorkers.size());
		JsonObject scanWorker0 = (JsonObject) scanWorkers.get(0);
		assertEquals(0L, ((Number) scanWorker0.get("Worker Number")).longValue());
		assertEquals(99.169d, ((Number) scanWorker0.get("Actual Total Time")).doubleValue(), 0.0001);
		assertEquals(83026L, ((Number) scanWorker0.get("Actual Rows")).longValue());
		assertEquals(1L, ((Number) scanWorker0.get("Actual Loops")).longValue());
		assertEquals(21692L, ((Number) scanWorker0.get("Shared Hit Blocks")).longValue());
		assertEquals(null, parallelSeqScan.get("Workers Launched"));
	}

	@Test
	void parsesHeapBlocksExactAndLossy() throws Exception {
		String text = ""
				+ "Bitmap Heap Scan on stock  (cost=1.00..2.00 rows=1 width=4)"
				+ " (actual time=0.001..0.002 rows=1 loops=1)\n"
				+ "  Recheck Cond: (s_i_id = 1)\n"
				+ "  Heap Blocks: exact=20484 lossy=84350\n"
				+ "  ->  Bitmap Index Scan on stock_pkey  (cost=0.00..1.00 rows=1 width=0)"
				+ " (actual time=0.001..0.001 rows=1 loops=1)\n"
				+ "        Index Cond: (s_i_id = 1)\n";
		JsonObject plan = planFromText(text);
		assertEquals("Bitmap Heap Scan", plan.get("Node Type"));
		assertEquals(20484L, ((Number) plan.get("Exact Heap Blocks")).longValue());
		assertEquals(84350L, ((Number) plan.get("Lossy Heap Blocks")).longValue());
	}

	@Test
	void parsesHeapBlocksExactOnlyAndHeapFetches() throws Exception {
		JsonObject heap = planFromText(""
				+ "Bitmap Heap Scan on stock  (cost=0.00..1.00 rows=1 width=4)"
				+ " (actual time=0.001..0.001 rows=1 loops=1)\n"
				+ "  Heap Blocks: exact=1\n");
		assertEquals(1L, ((Number) heap.get("Exact Heap Blocks")).longValue());
		assertTrue(heap.get("Lossy Heap Blocks") == null);

		JsonObject ios = planFromText(""
				+ "Index Only Scan using stock_pkey on stock  (cost=0.00..1.00 rows=1 width=4)"
				+ " (actual time=0.001..0.002 rows=1 loops=1)\n"
				+ "  Heap Fetches: 7\n");
		assertEquals(7L, ((Number) ios.get("Heap Fetches")).longValue());
	}

	@Test
	void parsesMergeCondIndexSearchesAndTidCond() throws Exception {
		JsonObject merge = planFromText(""
				+ "Merge Join  (cost=1.00..2.00 rows=1 width=8)"
				+ " (actual time=0.01..0.02 rows=1 loops=1)\n"
				+ "  Merge Cond: (a.id = b.id)\n"
				+ "  ->  Index Scan using a_pkey on a  (cost=0.00..1.00 rows=1 width=4)"
				+ " (actual time=0.001..0.001 rows=1 loops=1)\n"
				+ "        Index Cond: (id = 1)\n"
				+ "        Index Searches: 3\n");
		assertEquals("Merge Join", merge.get("Node Type"));
		assertEquals("a.id = b.id", merge.get("Merge Cond"));
		JsonObject index = (JsonObject) ((JsonArray) merge.get("Plans")).get(0);
		assertEquals(3L, ((Number) index.get("Index Searches")).longValue());

		JsonObject tid = planFromText(""
				+ "Tid Range Scan on aa  (cost=0.00..1.00 rows=1 width=6)\n"
				+ "  TID Cond: ((aa.ctid >= '(0,1)'::tid) AND (aa.ctid < '(8,0)'::tid))\n");
		assertEquals("Tid Range Scan", tid.get("Node Type"));
		assertEquals("(aa.ctid >= '(0,1)') AND (aa.ctid < '(8,0)')", tid.get("TID Cond"));
	}

	@Test
	void parsesIoTimingsAndTuplesLine() throws Exception {
		JsonObject scan = planFromText(""
				+ "Seq Scan on t  (cost=0.00..1.00 rows=1 width=4)"
				+ " (actual time=0.01..0.02 rows=1 loops=1)\n"
				+ "  I/O Timings: shared read=412.731, temp read=91.284 write=103.551\n");
		assertEquals(412.731d, ((Number) scan.get("Shared I/O Read Time")).doubleValue(), 0.0001);
		assertEquals(91.284d, ((Number) scan.get("Temp I/O Read Time")).doubleValue(), 0.0001);
		assertEquals(103.551d, ((Number) scan.get("Temp I/O Write Time")).doubleValue(), 0.0001);

		JsonObject merge = planFromText(""
				+ "ModifyTable  (cost=0.00..1.00 rows=0 width=0)"
				+ " (actual time=0.01..0.02 rows=0 loops=1)\n"
				+ "  Tuples: inserted=1 updated=2 deleted=1\n");
		assertEquals(1L, ((Number) merge.get("Tuples Inserted")).longValue());
		assertEquals(2L, ((Number) merge.get("Tuples Updated")).longValue());
		assertEquals(1L, ((Number) merge.get("Tuples Deleted")).longValue());
	}

	@Test
	void bitmapIndexScanWithoutIndexNameDoesNotKeepDanglingOn() throws Exception {
		String text = ""
				+ "Bitmap Heap Scan on orderitemattribute a"
				+ "  (cost=1286.88..105163.27 rows=57828 width=23)"
				+ " (actual time=41.536..612.731 rows=16815 loops=1)\n"
				+ "  Recheck Cond: ((attributeid)::text = 'display-album'::text)\n"
				+ "  ->  Bitmap Index Scan on"
				+ "  (cost=0.00..1272.43 rows=57828 width=0)"
				+ " (actual time=25.033..25.033 rows=16815 loops=1)\n"
				+ "        Index Cond: ((attributeid)::text = 'display-album'::text)\n";
		JsonObject plan = planFromText(text);
		assertEquals("Bitmap Heap Scan", plan.get("Node Type"));
		assertEquals("(attributeid) = 'display-album'", plan.get("Recheck Cond"));
		JsonObject indexScan = (JsonObject) ((JsonArray) plan.get("Plans")).get(0);
		assertEquals("Bitmap Index Scan", indexScan.get("Node Type"));
		assertEquals(null, indexScan.get("Index Name"));
		assertEquals("(attributeid) = 'display-album'", indexScan.get("Index Cond"));
	}

	@Test
	void bitmapIndexScanWithIndexNameSetsIndexName() throws Exception {
		String text = ""
				+ "Bitmap Index Scan on id_orderitem_productid"
				+ "  (cost=0.00..307.27 rows=14769 width=0)"
				+ " (actual time=1.431..1.431 rows=1114 loops=1)\n"
				+ "  Index Cond: ((productid)::text = 'ModernBook'::text)\n";
		JsonObject plan = planFromText(text);
		assertEquals("Bitmap Index Scan", plan.get("Node Type"));
		assertEquals("id_orderitem_productid", plan.get("Index Name"));
	}

	@Test
	void totalRuntimeMapsToExecutionTimeWhenExecutionTimeAbsent() throws Exception {
		String text = ""
				+ "Seq Scan on t (cost=0.00..1.00 rows=1 width=4)"
				+ " (actual time=0.010..0.020 rows=1 loops=1)\n"
				+ "Total runtime: 842.134 ms\n"
				+ "(17 rows)\n";
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(text);
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		JsonObject wrapper = (JsonObject) array.get(0);
		assertEquals(842.134d, ((Number) wrapper.get("Execution Time")).doubleValue(), 0.0001);
		assertEquals(null, wrapper.get("Total Runtime"));
	}

	@Test
	void executionTimePreferredOverTotalRuntime() throws Exception {
		String text = ""
				+ "Seq Scan on t (cost=0.00..1.00 rows=1 width=4)\n"
				+ "Execution Time: 1.500 ms\n"
				+ "Total runtime: 842.134 ms\n";
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(text);
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		JsonObject wrapper = (JsonObject) array.get(0);
		assertEquals(1.500d, ((Number) wrapper.get("Execution Time")).doubleValue(), 0.0001);
	}

	@Test
	void parsesPlanningAndJitTrailersOntoWrapper() throws Exception {
		String text = ""
				+ "Seq Scan on t (cost=0.00..1.00 rows=1 width=4)\n"
				+ "Planning:\n"
				+ "  Buffers: shared hit=112 read=6\n"
				+ "Planning Time: 12.842 ms\n"
				+ "Execution Time: 1.500 ms\n"
				+ "JIT:\n"
				+ "  Functions: 84\n"
				+ "  Options: Inlining true, Optimization false, Expressions true, Deforming true\n"
				+ "  Timing: Generation 2.450 ms (Deform 1.057 ms), Inlining 0.000 ms,"
				+ " Optimization 0.953 ms, Emission 13.990 ms, Total 17.393 ms\n";
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(text);
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		JsonObject wrapper = (JsonObject) array.get(0);

		JsonObject planning = (JsonObject) wrapper.get("Planning");
		assertNotNull(planning);
		assertEquals(112L, ((Number) planning.get("Shared Hit Blocks")).longValue());
		assertEquals(6L, ((Number) planning.get("Shared Read Blocks")).longValue());
		assertEquals(12.842d, ((Number) wrapper.get("Planning Time")).doubleValue(), 0.0001);
		assertEquals(1.500d, ((Number) wrapper.get("Execution Time")).doubleValue(), 0.0001);

		JsonObject jit = (JsonObject) wrapper.get("JIT");
		assertNotNull(jit);
		assertEquals(84L, ((Number) jit.get("Functions")).longValue());
		JsonObject options = (JsonObject) jit.get("Options");
		assertEquals(Boolean.TRUE, options.get("Inlining"));
		assertEquals(Boolean.FALSE, options.get("Optimization"));
		assertEquals(Boolean.TRUE, options.get("Expressions"));
		assertEquals(Boolean.TRUE, options.get("Deforming"));
		JsonObject timing = (JsonObject) jit.get("Timing");
		JsonObject generation = (JsonObject) timing.get("Generation");
		assertEquals(1.057d, ((Number) generation.get("Deform")).doubleValue(), 0.0001);
		assertEquals(2.450d, ((Number) generation.get("Total")).doubleValue(), 0.0001);
		assertEquals(0.000d, ((Number) timing.get("Inlining")).doubleValue(), 0.0001);
		assertEquals(17.393d, ((Number) timing.get("Total")).doubleValue(), 0.0001);
	}

	@Test
	void parsesFractionalActualRowsFromAnalyzeText() throws Exception {
		JsonObject plan = planFromFixture("explain-text/07-fractional-actual-rows.txt");
		assertEquals("Nested Loop Left Join", plan.get("Node Type"));
		assertEquals("Left", plan.get("Join Type"));
		assertEquals(15.676d, ((Number) plan.get("Actual Startup Time")).doubleValue(), 0.0001);
		assertEquals(1096.732d, ((Number) plan.get("Actual Total Time")).doubleValue(), 0.0001);
		assertEquals(962031L, ((Number) plan.get("Actual Rows")).longValue());
		assertEquals(1L, ((Number) plan.get("Actual Loops")).longValue());
	}

	@Test
	void preservesSubIntegerFractionalActualRowsUntilTotals() throws Exception {
		// PG18+ can emit rows=0.83; must not round to 1 before × loops (PEV2-aligned).
		JsonObject plan = planFromFixture("explain-text/08-fractional-sub-integer-actual-rows.txt");
		assertEquals("Index Scan", plan.get("Node Type"));
		assertEquals(0.83d, ((Number) plan.get("Actual Rows")).doubleValue(), 0.0001);
		assertEquals(420547L, ((Number) plan.get("Actual Loops")).longValue());
		assertEquals(349054.01d,
				Pev2Metrics.revisedRows(
						((Number) plan.get("Actual Rows")).doubleValue(),
						((Number) plan.get("Actual Loops")).doubleValue()),
				0.0001);
	}

	@Test
	void preservesTextNativeNodeTypeAndEmitsIconSiblings() {
		JsonObject left = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(left, "Nested Loop Left Join");
		assertEquals("Nested Loop Left Join", left.get("Node Type"));
		assertEquals("Left", left.get("Join Type"));
		assertEquals("Nested Loop",
				ExplainTextPlanConverter.resolveIconNodeType(
						(String) left.get("Node Type"), (String) left.get("Join Type"), null, null));

		JsonObject hashAgg = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(hashAgg, "HashAggregate");
		assertEquals("HashAggregate", hashAgg.get("Node Type"));
		assertEquals("Hashed", hashAgg.get("Strategy"));
		assertEquals("Simple", hashAgg.get("Partial Mode"));

		JsonObject parallelAnti = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(parallelAnti, "Parallel Hash Anti Join");
		assertEquals("Parallel Hash Anti Join", parallelAnti.get("Node Type"));
		assertEquals(Boolean.TRUE, parallelAnti.get("Parallel Aware"));
		assertEquals("Anti", parallelAnti.get("Join Type"));

		JsonObject insert = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(insert, "Insert");
		assertEquals("Insert", insert.get("Node Type"));
		assertEquals("Insert", insert.get("Operation"));
		assertEquals("ModifyTable",
				ExplainTextPlanConverter.resolveIconNodeType("Insert", null, "Insert", null));

		JsonObject hashSetOp = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(hashSetOp, "HashSetOp Except All");
		assertEquals("SetOp", hashSetOp.get("Node Type"));
		assertEquals("Hashed", hashSetOp.get("Strategy"));
		assertEquals("Except All", hashSetOp.get("Command"));
		assertEquals("SetOp",
				ExplainTextPlanConverter.resolveIconNodeType("HashSetOp Except All", null, null, "Hashed"));

		JsonObject foreignInsert = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(foreignInsert, "Foreign Insert");
		assertEquals("Foreign Scan", foreignInsert.get("Node Type"));
		assertEquals("Insert", foreignInsert.get("Operation"));
		assertEquals("Foreign Scan",
				ExplainTextPlanConverter.resolveIconNodeType("Foreign Insert", null, "Insert", null));

		JsonObject asyncForeign = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(asyncForeign, "Async Foreign Scan");
		assertEquals("Foreign Scan", asyncForeign.get("Node Type"));
		assertEquals(Boolean.TRUE, asyncForeign.get("Async Capable"));
		assertEquals("Foreign Scan",
				ExplainTextPlanConverter.resolveIconNodeType("Async Foreign Scan", null, null, null));

		JsonObject customProvider = new JsonObject();
		ExplainTextPlanConverter.applyNormalizedNodeType(customProvider, "Custom Scan (example_provider)");
		assertEquals("Custom Scan", customProvider.get("Node Type"));
		assertEquals("example_provider", customProvider.get("Custom Plan Provider"));
		assertEquals("Custom Scan",
				ExplainTextPlanConverter.resolveIconNodeType("Custom Scan (example_provider)", null, null, null));
	}

	@Test
	void resolveLeavesJsonUsableAndConvertsText() throws Exception {
		String jsonIn = "[{\"Plan\":{\"Node Type\":\"Result\"}}]";
		String resolvedJson = ExplainTextPlanConverter.resolveToJsonArrayString(jsonIn);
		assertNotNull(resolvedJson);
		assertTrue(resolvedJson.contains("Result"));

		String textIn = loadFixture("explain-text/01-seq-scan.txt");
		String resolvedText = ExplainTextPlanConverter.resolveToJsonArrayString(textIn);
		assertNotNull(resolvedText);
		JsonArray array = (JsonArray) Jsoner.deserialize(resolvedText);
		JsonObject plan = (JsonObject) ((JsonObject) array.get(0)).get("Plan");
		assertEquals("Seq Scan", plan.get("Node Type"));
	}

	@Test
	void textAndSqliteShapedJsonShareNodeTreeShape() throws Exception {
		JsonObject fromText = planFromFixture("explain-text/02-limit-seq-scan.txt");
		String resolvedJson = ExplainTextPlanConverter.resolveToJsonArrayString(
				loadFixture("explain-text/06-sqlite-shaped-json.json"));
		JsonObject fromJson = (JsonObject) ((JsonObject) ((JsonArray) Jsoner.deserialize(resolvedJson)).get(0)).get("Plan");
		assertEquals(fromJson.get("Node Type"), fromText.get("Node Type"));
		JsonArray textChildren = (JsonArray) fromText.get("Plans");
		JsonArray jsonChildren = (JsonArray) fromJson.get("Plans");
		assertEquals(jsonChildren.size(), textChildren.size());
		assertEquals(
				((JsonObject) jsonChildren.get(0)).get("Node Type"),
				((JsonObject) textChildren.get(0)).get("Node Type"));
		assertEquals(
				((JsonObject) jsonChildren.get(0)).get("Relation Name"),
				((JsonObject) textChildren.get(0)).get("Relation Name"));
	}

	@Test
	void parsesOneTimeFilterOnResult() throws Exception {
		String text = ""
				+ "Result  (cost=0.02..0.03 rows=1 width=4) (actual time=0.004..0.004 rows=1.00 loops=1)\n"
				+ "  Output: 1\n"
				+ "  One-Time Filter: ((CURRENT_USER = CURRENT_USER) AND ((current_setting('server_version_num'::text))::integer >= 140000))\n"
				+ "Planning Time: 0.010 ms\n"
				+ "Execution Time: 0.009 ms\n";
		JsonObject plan = planFromText(text);
		assertEquals("Result", plan.get("Node Type"));
		assertEquals(
				"(CURRENT_USER = CURRENT_USER) AND ((current_setting('server_version_num')) >= 140000)",
				plan.get("One-Time Filter"));
	}

	@Test
	void normalizePlanExpressionStripsCastsAndOuterParensOnly() {
		assertEquals("id = t1.id",
				ExplainTextPlanConverter.normalizePlanExpression("(id = t1.id)"));
		assertEquals("(attributeid) = 'x'",
				ExplainTextPlanConverter.normalizePlanExpression("((attributeid)::text = 'x'::text)"));
		assertEquals("(a = 1) OR (b = 2)",
				ExplainTextPlanConverter.normalizePlanExpression("((a = 1) OR (b = 2))"));
	}

	private static JsonObject planFromText(String text) throws Exception {
		String json = ExplainTextPlanConverter.convertTextToJsonArrayString(text);
		JsonArray array = (JsonArray) Jsoner.deserialize(json);
		return (JsonObject) ((JsonObject) array.get(0)).get("Plan");
	}

	private static JsonObject planFromFixture(String resource) throws Exception {
		return planFromText(loadFixture(resource));
	}

	private static String loadFixture(String resource) throws IOException {
		try (InputStream in = ExplainTextPlanConverterTest.class.getClassLoader().getResourceAsStream(resource)) {
			assertNotNull(in, "Missing fixture: " + resource);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
