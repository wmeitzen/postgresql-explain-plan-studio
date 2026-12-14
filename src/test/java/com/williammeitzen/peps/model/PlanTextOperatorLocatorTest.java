package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlanTextOperatorLocatorTest {

	private static final String JSON = ""
			+ "[\n"
			+ " {\"Plan\": {\n"
			+ "  \"Node Type\": \"Nested Loop\",\n"
			+ "  \"Actual Total Time\": 1.2,\n"
			+ "  \"Plans\": [\n"
			+ "   {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"cellline\", \"Alias\": \"c\",\n"
			+ "    \"Actual Total Time\": 0.4},\n"
			+ "   {\"Node Type\": \"Index Scan\", \"Relation Name\": \"voc_term\", \"Alias\": \"t\",\n"
			+ "    \"Index Name\": \"voc_term_pkey\", \"Actual Total Time\": 0.7}\n"
			+ "  ]\n"
			+ " }}\n"
			+ "]";

	private static final String TEXT = ""
			+ "Nested Loop  (cost=0.00..10.00 rows=1 width=4) (actual time=0.010..1.200 rows=1 loops=1)\n"
			+ "  ->  Seq Scan on cellline c  (cost=0.00..1.00 rows=1 width=4) (actual time=0.001..0.400 rows=1 loops=1)\n"
			+ "        Filter: (c.id > 1)\n"
			+ "  ->  Index Scan using voc_term_pkey on voc_term t  (cost=0.00..2.00 rows=1 width=4) (actual time=0.001..0.700 rows=1 loops=1)\n"
			+ "        Index Cond: (t.id = c.id)\n";

	@Test
	void jsonHighlightIsTheSelectedNodeNotItsParent() {
		int[] span = PlanTextOperatorLocator.locate(JSON, new PlanTextOperatorLocator.Fingerprint(
				"Index Scan", "voc_term", "t", "voc_term_pkey", Double.valueOf(0.7)));
		assertNotNull(span);
		String slice = JSON.substring(span[0], span[1]);
		assertTrue(slice.contains("Index Scan"), slice);
		assertTrue(slice.contains("voc_term_pkey"), slice);
		assertTrue(!slice.contains("Nested Loop"), slice);
		assertTrue(!slice.contains("Seq Scan"), slice);
	}

	@Test
	void textHighlightIncludesTheOperatorDetailLinesOnly() {
		int[] span = PlanTextOperatorLocator.locate(TEXT, new PlanTextOperatorLocator.Fingerprint(
				"Seq Scan", "cellline", "c", null, Double.valueOf(0.4)));
		assertNotNull(span);
		String slice = TEXT.substring(span[0], span[1]);
		assertTrue(slice.contains("Seq Scan on cellline"), slice);
		assertTrue(slice.contains("Filter:"), slice);
		assertTrue(!slice.contains("Index Scan"), slice);
		assertTrue(!slice.startsWith("Nested Loop"), slice);
	}

	@Test
	void identicalNodeTypesAreSplitByActualTime() {
		int[] first = PlanTextOperatorLocator.locate(TEXT, new PlanTextOperatorLocator.Fingerprint(
				"Nested Loop", null, null, null, Double.valueOf(1.2)));
		assertNotNull(first);
		assertEquals(0, first[0]);
		assertTrue(TEXT.substring(first[0], first[1]).startsWith("Nested Loop"));
	}
}
