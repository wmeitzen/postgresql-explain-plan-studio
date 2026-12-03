package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.OperatorSqlHighlighter.HighlightResult;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.OpNode;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Span;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Tone;

class OperatorSqlHighlighterTest {

	private static String sampleSql;
	private static String sampleJson;
	private static List<OpNode> roots;

	@BeforeAll
	static void loadSample() throws Exception {
		sampleSql = readResource("/samples/sample-json-explain.sql");
		sampleJson = readResource("/samples/sample-json-explain.json");
		roots = OperatorSqlHighlighter.treeFromExplainJson(sampleJson);
		assertFalse(roots.isEmpty(), "sample plan tree should not be empty");
	}

	@Test
	void joinTwelveHighlightsPredicateAndAliasesOnly() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, join12.id);
		assertTrue(hasPrimaryCovering(result, sampleSql, "d._creator_key = vt1._term_key"),
				"join predicate should highlight primary");
		assertTrue(hasSecondaryCovering(result, sampleSql, "d"),
				"alias d from join condition paints secondary");
		assertTrue(hasSecondaryCovering(result, sampleSql, "vt1"),
				"alias vt1 from join condition paints secondary");
		assertFalse(coversRange(result, sampleSql, "all_cellline_derivation", Tone.PRIMARY),
				"relation name is not a primary join highlight");
		assertFalse(hasAnyCovering(result, sampleSql, "voc_term vt2"),
				"vt2 should not highlight for join 12");
	}

	@Test
	void joinElevenHighlightsOwnPredicateAndAliasesNotNestedCond() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		OpNode join11 = parentOf(join12);
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, join11.id);
		assertTrue(hasPrimaryCovering(result, sampleSql, "d._vector_key = vt2._term_key"),
				"expected vt2 predicate primary for join 11");
		assertFalse(hasAnyCovering(result, sampleSql, "d._creator_key = vt1._term_key"),
				"nested join predicate is not highlighted for the parent join");
		assertTrue(hasSecondaryCovering(result, sampleSql, "d")
				|| hasSecondaryCovering(result, sampleSql, "vt2"),
				"aliases from this join's condition paint secondary");
	}

	@Test
	void indexCondMatchesSwappedOperands() {
		OpNode indexScan = findIndexScan("voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, indexScan.id);
		assertTrue(hasAnyCovering(result, sampleSql, "d._creator_key = vt1._term_key")
				|| hasAnyCovering(result, sampleSql, "vt1._term_key = d._creator_key"),
				"Index Cond should match SQL ON clause (operand order flexible)");
	}

	@Test
	void aliasInsideCommentDoesNotMatch() {
		String sql = "SELECT 1 -- mgd.voc_term vt1\nFROM mgd.other o";
		OpNode indexScan = findIndexScan("voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, roots, indexScan.id);
		assertFalse(hasAnyCovering(result, sql, "voc_term vt1"),
				"comment should be masked");
	}

	@Test
	void emptySqlYieldsNoSpans() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight("   ", roots, join12.id);
		assertTrue(result.spans.isEmpty());
	}

	@Test
	void nullSelectionYieldsNoSpans() {
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, null);
		assertTrue(result.spans.isEmpty());
	}

	@Test
	void conditionVariantsStripParensAndSwap() {
		List<String> variants = OperatorSqlHighlighter.conditionVariants(
				"(vt1._term_key = d._creator_key)");
		assertTrue(variants.stream().anyMatch(v -> v.contains("d._creator_key = vt1._term_key")
				|| v.replace(" ", "").contains("d._creator_key=vt1._term_key")));
	}

	@Test
	void anonymizedSqlStillMatches() {
		PlanAnonymizer.Result anon = PlanAnonymizer.anonymize("", "", sampleSql, sampleJson, true);
		List<OpNode> anonRoots = OperatorSqlHighlighter.treeFromExplainJson(anon.plan);
		OpNode nl = findFirstNestedLoop(anonRoots);
		HighlightResult result = OperatorSqlHighlighter.highlight(anon.sql, anonRoots, nl.id);
		assertFalse(result.spans.isEmpty(), "anonymized join should still highlight condition/aliases");
	}

	@Test
	void sortKeyHighlightsOrderByExpression() {
		String sql = "SELECT * FROM wallet_transaction_line ORDER BY wallet_transaction_line.create_date DESC, wallet_transaction_line.id DESC";
		String json = """
				[{"Plan": {
				  "Node Type": "Sort",
				  "Sort Key": ["wallet_transaction_line.create_date DESC", "wallet_transaction_line.id DESC"],
				  "Plans": [{
				    "Node Type": "Seq Scan",
				    "Parent Relationship": "Outer",
				    "Relation Name": "wallet_transaction_line",
				    "Alias": "wallet_transaction_line"
				  }]
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode sort = walkFind(tree, n -> "Sort".equalsIgnoreCase(n.nodeType));
		assertTrue(sort != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, sort.id);
		assertTrue(hasAnyCovering(result, sql, "wallet_transaction_line.create_date")
				|| hasAnyCovering(result, sql, "wallet_transaction_line.create_date DESC"),
				"Sort Key should highlight ORDER BY expression");
		assertTrue(hasAnyCovering(result, sql, "wallet_transaction_line.id")
				|| hasAnyCovering(result, sql, "wallet_transaction_line.id DESC"),
				"Sort Key should highlight second ORDER BY expression");
	}

	@Test
	void sampleScanHighlightsTablesampleAndRepeatable() {
		String sql = "SELECT * FROM acc_accession aa TABLESAMPLE SYSTEM (10) REPEATABLE (42)";
		String json = """
				[{"Plan": {
				  "Node Type": "Sample Scan",
				  "Relation Name": "acc_accession",
				  "Alias": "aa",
				  "Sampling Method": "system",
				  "Sampling Parameters": ["'10'::real"],
				  "Repeatable Seed": "'42'::double precision"
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode sample = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("sample"));
		assertTrue(sample != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, sample.id);
		assertTrue(hasAnyCovering(result, sql, "SYSTEM (10)") || hasAnyCovering(result, sql, "system (10)"),
				"Sampling Method+Parameters should highlight TABLESAMPLE clause");
		assertTrue(hasAnyCovering(result, sql, "REPEATABLE (42)"),
				"Repeatable Seed should highlight REPEATABLE clause");
		assertTrue(hasAnyCovering(result, sql, "acc_accession"),
				"relation should still paint with sampling clauses");
	}

	@Test
	void sortKeyVariantsStripDesc() {
		List<String> variants = OperatorSqlHighlighter.sortKeyVariants(
				"wallet_transaction_line.create_date DESC");
		assertTrue(variants.stream().anyMatch(v -> v.equalsIgnoreCase(
				"wallet_transaction_line.create_date")));
	}

	@Test
	void schemaQualifiedFromMatchesEvenWithoutSchemaOnOperator() {
		String sql = "SELECT x.oid FROM pg_catalog.pg_proc x WHERE x.proname NOT LIKE '\\\\_%'";
		String json = """
				[{"Plan": {
				  "Node Type": "Index Scan",
				  "Relation Name": "pg_proc",
				  "Alias": "x",
				  "Index Name": "pg_proc_proname_args_nsp_index",
				  "Filter": "(x.proname !~~ '\\\\_%'::text)"
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode scan = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("index scan"));
		assertTrue(scan != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, scan.id);
		assertTrue(hasAnyCovering(result, sql, "pg_catalog.pg_proc x")
				|| hasAnyCovering(result, sql, "pg_proc x"),
				"FROM pg_catalog.pg_proc x should highlight when Schema is absent on the operator");
	}

	@Test
	void tableStatementHighlightsRelationWhenAliasEqualsTable() {
		String sql = "table peps_demo_dml";
		String json = """
				[{"Plan": {
				  "Node Type": "Seq Scan",
				  "Relation Name": "peps_demo_dml",
				  "Schema": "public",
				  "Alias": "peps_demo_dml"
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode scan = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.equalsIgnoreCase("Seq Scan"));
		assertTrue(scan != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, scan.id);
		assertTrue(hasAnyCovering(result, sql, "peps_demo_dml"),
				"TABLE rel shorthand should highlight the relation");
	}

	@Test
	void modifyTableInsertHighlightsIntoRelationWhenAliasEqualsTable() {
		String sql = "insert into peps_demo_dml (id, symbol, hits) values (4, 'Pax6', 0)";
		String json = """
				[{"Plan": {
				  "Node Type": "ModifyTable",
				  "Operation": "Insert",
				  "Relation Name": "peps_demo_dml",
				  "Schema": "public",
				  "Alias": "peps_demo_dml"
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode insert = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.equalsIgnoreCase("ModifyTable"));
		assertTrue(insert != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, insert.id);
		assertTrue(hasAnyCovering(result, sql, "peps_demo_dml"),
				"Insert should highlight INTO relation when Alias equals Relation Name");
	}

	@Test
	void modifyTableUpdateHighlightsTargetRelationWhenAliasEqualsTable() {
		String sql = "update peps_demo_dml set hits = hits + 1 where id = 1";
		String json = """
				[{"Plan": {
				  "Node Type": "ModifyTable",
				  "Operation": "Update",
				  "Relation Name": "peps_demo_dml",
				  "Schema": "public",
				  "Alias": "peps_demo_dml"
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode update = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.equalsIgnoreCase("ModifyTable"));
		assertTrue(update != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, update.id);
		assertTrue(hasAnyCovering(result, sql, "peps_demo_dml"),
				"Update should highlight target relation when Alias equals Relation Name");
	}

	@Test
	void limitHighlightsOnlyLimitClause() {
		String sql = ""
				+ "select a.accid, a._object_key\n"
				+ "from acc_accession as a\n"
				+ "order by a._object_key, a.accid\n"
				+ "limit 75";
		String json = """
				[{"Plan": {
				  "Node Type": "Limit",
				  "Plan Rows": 75,
				  "Plans": [{
				    "Node Type": "Sort",
				    "Parent Relationship": "Outer",
				    "Sort Key": ["a._object_key", "a.accid"],
				    "Plans": [{
				      "Node Type": "Seq Scan",
				      "Parent Relationship": "Outer",
				      "Relation Name": "acc_accession",
				      "Alias": "a"
				    }]
				  }]
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode limit = walkFind(tree, n -> "Limit".equalsIgnoreCase(n.nodeType));
		assertTrue(limit != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, limit.id);
		assertTrue(hasAnyCovering(result, sql, "limit 75"), "Limit should highlight LIMIT clause");
		assertFalse(hasAnyCovering(result, sql, "acc_accession as a")
				|| hasAnyCovering(result, sql, "acc_accession"),
				"Limit should not highlight the child scan relation");
		assertFalse(hasAnyCovering(result, sql, "a._object_key"),
				"Limit should not highlight Sort Key / Output columns");
	}

	@Test
	void scanFilterAndRelationBothHighlight() {
		String sql = "SELECT * FROM schema_a.table_b b WHERE b.column_f > 1";
		String json = """
				[{"Plan": {
				  "Node Type": "Seq Scan",
				  "Relation Name": "table_b",
				  "Schema": "schema_a",
				  "Alias": "b",
				  "Filter": "(b.column_f > 1)"
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Seq Scan");
		assertTrue(hasPrimaryCovering(result, sql, "b.column_f > 1"));
		assertTrue(hasAnyCovering(result, sql, "schema_a.table_b")
				|| hasAnyCovering(result, sql, "table_b b"),
				"relation paints with the filter (PEV-style)");
	}

	@Test
	void hashJoinHighlightsHashCondAndAliasesOnly() {
		String sql = "SELECT * FROM schema_a.table_a a LEFT JOIN schema_a.table_b b ON a.column_f = b.column_f";
		String json = """
				[{"Plan": {
				  "Node Type": "Hash Join",
				  "Join Type": "Left",
				  "Hash Cond": "(a.column_f = b.column_f)",
				  "Plans": [
				    {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				     "Relation Name": "table_a", "Schema": "schema_a", "Alias": "a"},
				    {"Node Type": "Hash", "Parent Relationship": "Inner", "Plans": [
				      {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				       "Relation Name": "table_b", "Schema": "schema_a", "Alias": "b"}
				    ]}
				  ]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Hash Join");
		assertTrue(hasPrimaryCovering(result, sql, "a.column_f = b.column_f"));
		assertTrue(hasSecondaryCovering(result, sql, "a"));
		assertTrue(hasSecondaryCovering(result, sql, "b"));
		assertFalse(coversRange(result, sql, "schema_a.table_a", Tone.PRIMARY));
		assertFalse(coversRange(result, sql, "schema_a.table_b", Tone.PRIMARY));
	}

	@Test
	void extractJoinAliasesFromMultiAndCondition() {
		List<String> aliases = OperatorSqlHighlighter.extractJoinAliases(
				"((c.oid = dsc.objoid) AND (a.attnum = dsc.objsubid))");
		assertTrue(aliases.contains("c"));
		assertTrue(aliases.contains("dsc"));
		assertTrue(aliases.contains("a"));
	}

	@Test
	void hashCondTableQualifiedMatchesBareSqlColumns() {
		String sql = ""
				+ "SELECT *\n"
				+ "  FROM oorder\n"
				+ "  JOIN order_line ON (ol_w_id = o_w_id\n"
				+ "                      AND ol_d_id = o_w_id\n"
				+ "                      AND ol_o_id = o_id)\n"
				+ "WHERE o_w_id = 1";
		String json = """
				[{"Plan": {
				  "Node Type": "Hash Join",
				  "Join Type": "Inner",
				  "Hash Cond": "(order_line.ol_o_id = oorder.o_id)",
				  "Plans": [
				    {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				     "Relation Name": "order_line"},
				    {"Node Type": "Hash", "Parent Relationship": "Inner", "Plans": [
				      {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				       "Relation Name": "oorder"}
				    ]}
				  ]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Hash Join");
		assertTrue(hasPrimaryCovering(result, sql, "ol_o_id = o_id")
				|| (hasAnyCovering(result, sql, "ol_o_id") && hasAnyCovering(result, sql, "o_id")),
				"dequalified Hash Cond or its columns should highlight in bare SQL");
		assertTrue(hasSecondaryCovering(result, sql, "ol_o_id")
				|| hasPrimaryCovering(result, sql, "ol_o_id = o_id"));
		assertTrue(hasSecondaryCovering(result, sql, "o_id")
				|| hasPrimaryCovering(result, sql, "ol_o_id = o_id"));
		List<String> cols = OperatorSqlHighlighter.extractConditionColumnNames(
				"(order_line.ol_o_id = oorder.o_id)");
		assertTrue(cols.contains("ol_o_id"));
		assertTrue(cols.contains("o_id"));
		assertTrue(OperatorSqlHighlighter.conditionVariants("(order_line.ol_o_id = oorder.o_id)")
				.stream().anyMatch(v -> v.replace(" ", "").equalsIgnoreCase("ol_o_id=o_id")
						|| v.equalsIgnoreCase("ol_o_id = o_id")));
	}

	@Test
	void indexCondParenthesizedColMatchesAliasedSqlColumn() {
		String sql = ""
				+ "select a.attributeid, a.attributevalue, b.productid\n"
				+ "from orderitemattribute a, orderitem b\n"
				+ "where a.orderid = b.orderid\n"
				+ "and a.attributeid = 'display-album'\n"
				+ "and b.productid = 'ModernBook'";
		String json = """
				[{"Plan": {
				  "Node Type": "Bitmap Heap Scan",
				  "Relation Name": "orderitemattribute",
				  "Alias": "a",
				  "Plans": [{
				    "Node Type": "Bitmap Index Scan",
				    "Parent Relationship": "Outer",
				    "Index Cond": "((attributeid) = 'display-album')"
				  }]
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode bis = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.equalsIgnoreCase("Bitmap Index Scan"));
		assertTrue(bis != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, bis.id);
		assertTrue(hasAnyCovering(result, sql, "attributeid"),
				"Index Cond (attributeid) should highlight a.attributeid in SQL");
		assertTrue(OperatorSqlHighlighter.extractBareConditionIdentifiers(
				"((attributeid) = 'display-album')").contains("attributeid"));
		assertFalse(OperatorSqlHighlighter.extractBareConditionIdentifiers(
				"((attributeid) = 'display-album')").contains("display"),
				"string literal fragments must not become column tokens");
	}

	@Test
	void indexCondBareColumnsHighlightWhenPlannerRewritesConstants() {
		// Index Cond uses constants, but SQL still has the join columns.
		String sql = ""
				+ "SELECT *\n"
				+ "  FROM oorder\n"
				+ "  JOIN order_line ON (ol_w_id = o_w_id\n"
				+ "                      AND ol_d_id = o_w_id\n"
				+ "                      AND ol_o_id = o_id)\n"
				+ "WHERE o_w_id = 1";
		String json = """
				[{"Plan": {
				  "Node Type": "Bitmap Heap Scan",
				  "Relation Name": "order_line",
				  "Plans": [{
				    "Node Type": "Bitmap Index Scan",
				    "Parent Relationship": "Outer",
				    "Index Name": "pk_order_line",
				    "Index Cond": "((ol_w_id = 1) AND (ol_d_id = 1))"
				  }]
				}}]
				""";
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode bis = walkFind(tree, n -> n.nodeType != null
				&& n.nodeType.equalsIgnoreCase("Bitmap Index Scan"));
		assertTrue(bis != null);
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, tree, bis.id);
		assertFalse(hasAnyCovering(result, sql, "ol_w_id = 1"),
				"full Index Cond equality should not match rewritten SQL");
		assertTrue(hasAnyCovering(result, sql, "ol_w_id"),
				"bare column ol_w_id from Index Cond should highlight");
		assertTrue(hasAnyCovering(result, sql, "ol_d_id"),
				"bare column ol_d_id from Index Cond should highlight");
		List<String> idents = OperatorSqlHighlighter.extractBareConditionIdentifiers(
				"((ol_w_id = 1) AND (ol_d_id = 1))");
		assertTrue(idents.contains("ol_w_id"));
		assertTrue(idents.contains("ol_d_id"));
	}

	@Test
	void hashWrapperHighlightsTipFilterAndRelation() {
		String sql = "SELECT * FROM schema_a.table_b b WHERE b.column_f > 1";
		String json = """
				[{"Plan": {
				  "Node Type": "Hash",
				  "Plans": [{
				    "Node Type": "Seq Scan",
				    "Parent Relationship": "Outer",
				    "Relation Name": "table_b",
				    "Schema": "schema_a",
				    "Alias": "b",
				    "Filter": "(b.column_f > 1)"
				  }]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Hash");
		assertTrue(hasPrimaryCovering(result, sql, "b.column_f > 1"),
				"wrapper tip filter is a direct object");
		assertTrue(hasAnyCovering(result, sql, "schema_a.table_b")
				|| hasAnyCovering(result, sql, "table_b b"));
	}

	@Test
	void expressionPatternMatchesUnspacedAndParenthesizedEquality() {
		String sql = "SELECT * FROM a JOIN b ON (a.id)=(b.id)";
		String json = """
				[{"Plan": {
				  "Node Type": "Hash Join",
				  "Join Type": "Inner",
				  "Hash Cond": "(a.id = b.id)",
				  "Plans": [
				    {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				     "Relation Name": "a", "Alias": "a"},
				    {"Node Type": "Hash", "Parent Relationship": "Inner", "Plans": [
				      {"Node Type": "Seq Scan", "Parent Relationship": "Outer",
				       "Relation Name": "b", "Alias": "b"}
				    ]}
				  ]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Hash Join");
		assertTrue(hasAnyCovering(result, sql, "a.id") && hasAnyCovering(result, sql, "b.id")
				|| hasAnyCovering(result, sql, "(a.id)=(b.id)")
				|| hasAnyCovering(result, sql, "a.id)=(b.id"),
				"expressionPattern should bridge paren/spacing differences");
	}

	@Test
	void aggregateGroupKeyHighlightsGroupBy() {
		String sql = "SELECT b.column_f, count(*) FROM schema_a.table_b b GROUP BY b.column_f";
		String json = """
				[{"Plan": {
				  "Node Type": "Aggregate",
				  "Group Key": ["b.column_f"],
				  "Plans": [{
				    "Node Type": "Seq Scan",
				    "Parent Relationship": "Outer",
				    "Relation Name": "table_b",
				    "Schema": "schema_a",
				    "Alias": "b"
				  }]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Aggregate");
		assertTrue(hasAnyCovering(result, sql, "GROUP BY") || hasAnyCovering(result, sql, "group by"),
				"Group Key should paint GROUP BY");
		assertTrue(hasAnyCovering(result, sql, "b.column_f"),
				"Group Key expression should highlight");
	}

	@Test
	void sortHighlightsOrderByKeyword() {
		String sql = "SELECT * FROM wallet_transaction_line ORDER BY wallet_transaction_line.create_date DESC";
		String json = """
				[{"Plan": {
				  "Node Type": "Sort",
				  "Sort Key": ["wallet_transaction_line.create_date DESC"],
				  "Plans": [{
				    "Node Type": "Seq Scan",
				    "Parent Relationship": "Outer",
				    "Relation Name": "wallet_transaction_line",
				    "Alias": "wallet_transaction_line"
				  }]
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Sort");
		assertTrue(hasAnyCovering(result, sql, "ORDER BY") || hasAnyCovering(result, sql, "order by"),
				"Sort should paint ORDER BY keyword");
	}

	@Test
	void fallsBackToSchemaWhenAliasFormIsAbsent() {
		String sql = "SELECT * FROM schema_a.table_b WHERE true";
		String json = """
				[{"Plan": {
				  "Node Type": "Seq Scan",
				  "Relation Name": "table_b",
				  "Schema": "schema_a",
				  "Alias": "b"
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Seq Scan");
		assertTrue(coversRange(result, sql, "schema_a.table_b", Tone.PRIMARY));
	}

	@Test
	void aliasEqualsRelationDoesNotPaintColumnQualifier() {
		String sql = "SELECT table_b.column_f FROM schema_a.table_b";
		String json = """
				[{"Plan": {
				  "Node Type": "Seq Scan",
				  "Relation Name": "table_b",
				  "Schema": "schema_a",
				  "Alias": "table_b"
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Seq Scan");
		assertTrue(coversRange(result, sql, "schema_a.table_b", Tone.PRIMARY));
		assertFalse(rangeOverlapsSpan(result, sql, "table_b.column_f"),
				"SELECT-list qualifier is not the table reference");
	}

	@Test
	void bareRelationFallbackSkipsColumnQualifier() {
		String sql = "SELECT table_b.column_f FROM table_b";
		String json = """
				[{"Plan": {
				  "Node Type": "Seq Scan",
				  "Relation Name": "table_b",
				  "Schema": "schema_a",
				  "Alias": "table_b"
				}}]
				""";
		HighlightResult result = highlightOnly(sql, json, "Seq Scan");
		int fromAt = sql.lastIndexOf("table_b");
		assertTrue(spanCovers(result, fromAt, fromAt + "table_b".length(), Tone.PRIMARY));
		assertFalse(rangeOverlapsSpan(result, sql, "table_b.column_f"));
	}

	private static HighlightResult highlightOnly(String sql, String json, String nodeType) {
		List<OpNode> tree = OperatorSqlHighlighter.treeFromExplainJson(json);
		OpNode node = walkFind(tree, n -> n.nodeType != null && n.nodeType.equalsIgnoreCase(nodeType));
		assertTrue(node != null, nodeType);
		return OperatorSqlHighlighter.highlight(sql, tree, node.id);
	}

	private static boolean coversRange(HighlightResult result, String sql, String needle, Tone tone) {
		int idx = sql.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
		assertTrue(idx >= 0, needle);
		return spanCovers(result, idx, idx + needle.length(), tone);
	}

	private static boolean rangeOverlapsSpan(HighlightResult result, String sql, String needle) {
		int idx = sql.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
		if (idx < 0) {
			return false;
		}
		int end = idx + needle.length();
		for (Span span : result.spans) {
			if (span.start < end && idx < span.end) {
				return true;
			}
		}
		return false;
	}

	private static boolean spanCovers(HighlightResult result, int start, int end, Tone tone) {
		for (Span span : result.spans) {
			if (tone != null && span.tone != tone) {
				continue;
			}
			if (span.start <= start && span.end >= end) {
				return true;
			}
		}
		return false;
	}

	private static OpNode findFirstNestedLoop(List<OpNode> roots) {
		return walkFind(roots, n -> n.isJoin() && n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("nested"));
	}

	private static OpNode findJoinWithInputs(String leftRelation, String rightRelation, String rightAlias) {
		return findJoinWithInputs(roots, leftRelation, rightRelation, rightAlias);
	}

	private static OpNode findJoinWithInputs(List<OpNode> tree, String leftRelation, String rightRelation,
			String rightAlias) {
		OpNode found = walkFind(tree, n -> {
			if (!n.isJoin()) {
				return false;
			}
			OpNode left = childRel(n, "Outer");
			OpNode right = childRel(n, "Inner");
			if (left == null || right == null) {
				return false;
			}
			OpNode leftScan = tip(left);
			OpNode rightScan = tip(right);
			if (leftScan == null || rightScan == null) {
				return false;
			}
			boolean leftOk = leftRelation == null
					|| (leftScan.relationName != null
							&& leftScan.relationName.toLowerCase(Locale.ROOT).contains(leftRelation.toLowerCase(Locale.ROOT)));
			boolean rightOk = rightRelation == null
					|| (rightScan.relationName != null
							&& rightScan.relationName.toLowerCase(Locale.ROOT).contains(rightRelation.toLowerCase(Locale.ROOT)));
			boolean aliasOk = rightAlias == null
					|| (rightScan.alias != null && rightScan.alias.equalsIgnoreCase(rightAlias));
			return leftOk && rightOk && aliasOk;
		});
		assertTrue(found != null, "join with inputs not found");
		return found;
	}

	private static OpNode findIndexScan(String relation, String alias) {
		OpNode found = walkFind(roots, n -> n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("index scan")
				&& n.relationName != null
				&& n.relationName.toLowerCase(Locale.ROOT).contains(relation.toLowerCase(Locale.ROOT))
				&& alias.equalsIgnoreCase(n.alias));
		assertTrue(found != null, "index scan not found");
		return found;
	}

	private static OpNode parentOf(OpNode child) {
		OpNode found = walkFind(roots, n -> n.children.contains(child));
		assertTrue(found != null, "parent not found");
		return found;
	}

	private static OpNode childRel(OpNode parent, String rel) {
		for (OpNode c : parent.children) {
			if (rel.equalsIgnoreCase(c.parentRelationship)) {
				return c;
			}
		}
		return null;
	}

	private static OpNode tip(OpNode node) {
		OpNode cur = node;
		for (int i = 0; i < 8 && cur != null; i++) {
			if (cur.hasRelationOrCte() || cur.isJoin()) {
				return cur;
			}
			cur = cur.children.isEmpty() ? null : cur.children.get(0);
		}
		return cur;
	}

	private interface Pred {
		boolean test(OpNode n);
	}

	private static OpNode walkFind(List<OpNode> roots, Pred pred) {
		for (OpNode root : roots) {
			OpNode found = walkFind(root, pred);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static OpNode walkFind(OpNode node, Pred pred) {
		if (pred.test(node)) {
			return node;
		}
		for (OpNode child : node.children) {
			OpNode found = walkFind(child, pred);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static boolean hasPrimaryCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, Tone.PRIMARY);
	}

	private static boolean hasSecondaryCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, Tone.SECONDARY);
	}

	private static boolean hasAnyCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, null);
	}

	private static boolean hasCovering(HighlightResult result, String sql, String needle, Tone tone) {
		String lowerSql = sql.toLowerCase(Locale.ROOT);
		String lowerNeedle = needle.toLowerCase(Locale.ROOT);
		int idx = lowerSql.indexOf(lowerNeedle);
		if (idx < 0) {
			return false;
		}
		int end = idx + needle.length();
		for (Span span : result.spans) {
			if (tone != null && span.tone != tone) {
				continue;
			}
			if (span.start <= idx && span.end >= end) {
				return true;
			}
			// also accept if span text equals needle loosely
			String spanned = sql.substring(span.start, Math.min(span.end, sql.length()));
			if (spanned.toLowerCase(Locale.ROOT).contains(lowerNeedle)
					&& (tone == null || span.tone == tone)) {
				return true;
			}
		}
		return false;
	}

	private static String readResource(String path) throws Exception {
		try (InputStream in = OperatorSqlHighlighterTest.class.getResourceAsStream(path)) {
			assertTrue(in != null, "missing resource " + path);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
