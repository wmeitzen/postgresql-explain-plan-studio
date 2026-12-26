package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class SqlBatchSplitterTest {

	@Test
	void splitsOnSemicolonsOutsideQuotes() {
		List<String> batches = SqlBatchSplitter.split(
				"select 1;\nselect '; not a split';\nselect 2;");
		assertEquals(List.of(
				"select 1",
				"select '; not a split'",
				"select 2"), batches);
	}

	@Test
	void ignoresSemicolonInDollarQuote() {
		List<String> batches = SqlBatchSplitter.split(
				"do $$ begin perform 1; end $$;\nselect 2;");
		assertEquals(2, batches.size());
		assertTrue(batches.get(0).contains("perform 1;"));
		assertEquals("select 2", batches.get(1));
	}

	@Test
	void ignoresSemicolonInLineComment() {
		List<String> batches = SqlBatchSplitter.split(
				"select 1 -- trailing; still comment\n;select 2;");
		assertEquals(List.of("select 1 -- trailing; still comment", "select 2"), batches);
	}

	@Test
	void markerModeUsesPepsBatch() {
		assertTrue(SqlBatchSplitter.usesMarkerMode("select 1;\n-- peps:batch\nselect 2;"));
		List<String> batches = SqlBatchSplitter.split(
				"select 1; select 2;\n-- peps:batch\nselect 3;");
		assertEquals(2, batches.size());
		assertEquals("select 1; select 2;", batches.get(0));
		assertEquals("select 3;", batches.get(1));
	}

	@Test
	void markerModeUsesGoWithoutLeadingWhitespace() {
		assertTrue(SqlBatchSplitter.usesMarkerMode("select 1\nGO\nselect 2"));
		assertFalse(SqlBatchSplitter.usesMarkerMode("select 1\n GO\nselect 2"));
		List<String> batches = SqlBatchSplitter.split("select 1;\nGO\nselect 2;");
		assertEquals(List.of("select 1;", "select 2;"), batches);
	}

	@Test
	void emptyAndBlankYieldEmpty() {
		assertEquals(List.of(), SqlBatchSplitter.split(null));
		assertEquals(List.of(), SqlBatchSplitter.split("   \n  "));
	}

	@Test
	void firstExplainBatchSkipsSetupStatements() {
		String script = "set work_mem = '64MB';\n"
				+ "explain (analyze, buffers) select 1;\n"
				+ "select 'not explain';";
		assertEquals("explain (analyze, buffers) select 1",
				SqlBatchSplitter.firstExplainBatch(script));
	}

	@Test
	void firstExplainBatchPicksFirstExplain() {
		String script = "explain select 1;\nexplain analyze select 2;";
		assertEquals("explain select 1",
				SqlBatchSplitter.firstExplainBatch(script));
	}

	@Test
	void firstExplainBatchEmptyWhenNone() {
		assertEquals("", SqlBatchSplitter.firstExplainBatch("select 1;"));
		assertEquals("", SqlBatchSplitter.firstExplainBatch(null));
	}

	@Test
	void labelForSkipsLeadingBlockComment() {
		String batch = "/* SELECT c._cellline_key FROM all_cellline_view */\n"
				+ "explain (format json, analyze) select 1";
		String label = SqlBatchSplitter.labelFor(2, batch);
		assertTrue(label.startsWith("2  explain"), label);
		assertFalse(label.contains("/*"), label);
	}

	@Test
	void labelForSkipsLeadingLineComments() {
		String label = SqlBatchSplitter.labelFor(1, "-- old select\n-- still comment\nset search_path = public");
		assertEquals("1  set search_path = public", label);
	}

	@Test
	void looksLikeExplainAfterLeadingBlockComment() {
		assertTrue(SqlBatchSplitter.looksLikeExplain(
				"/* archived select */\nexplain (analyze) select 1"));
		assertFalse(SqlBatchSplitter.looksLikeExplain(
				"/* explain is only in the comment */\nselect 1"));
	}

	@Test
	void looksLikeStatusOnlyAfterLeadingComment() {
		assertTrue(SqlBatchSplitter.looksLikeStatusOnly("/* setup */\nset work_mem = '64MB'"));
	}

	@Test
	void firstExplainBatchFindsExplainAfterBlockComment() {
		String script = "set search_path = public;\n"
				+ "/* SELECT * FROM t */\n"
				+ "explain (format json) select 1;\n"
				+ "select 2;";
		assertEquals("/* SELECT * FROM t */\nexplain (format json) select 1",
				SqlBatchSplitter.firstExplainBatch(script));
	}

	@Test
	void splitKeepsLeadingCommentWithBatch() {
		List<String> batches = SqlBatchSplitter.split(
				"set x = 1;\n/* note */\nexplain select 1;");
		assertEquals(2, batches.size());
		assertTrue(batches.get(1).startsWith("/* note */"));
		assertTrue(batches.get(1).contains("explain select 1"));
	}
}
