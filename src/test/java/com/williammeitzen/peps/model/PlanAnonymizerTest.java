package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.List;
import java.util.Map;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;
import org.junit.jupiter.api.Test;

class PlanAnonymizerTest {

	private static final String SAMPLE_SQL = ""
			+ "explain (analyze, buffers, format json, verbose)\n"
			+ "select g.genotype_id\n"
			+ "from mgd.gxd_genotype g\n"
			+ "where g.strain = 'C57BL/6J';\n";

	private static final String SAMPLE_PLAN = "["
			+ "{\"Plan\":{"
			+ "\"Node Type\":\"Seq Scan\","
			+ "\"Parallel Aware\":false,"
			+ "\"Relation Name\":\"gxd_genotype\","
			+ "\"Schema\":\"mgd\","
			+ "\"Alias\":\"g\","
			+ "\"Startup Cost\":0.00,"
			+ "\"Total Cost\":12.34,"
			+ "\"Plan Rows\":100,"
			+ "\"Plan Width\":8,"
			+ "\"Actual Startup Time\":0.012,"
			+ "\"Actual Total Time\":1.234,"
			+ "\"Actual Rows\":50,"
			+ "\"Actual Loops\":1,"
			+ "\"Filter\":\"((g.strain)::text = 'C57BL/6J'::text)\","
			+ "\"Output\":[\"g.genotype_id\"]"
			+ "}}]";

	@Test
	void anonymizedJsonPlanRemainsParseable() throws Exception {
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize(
				"set search_path to mgd",
				"",
				SAMPLE_SQL,
				SAMPLE_PLAN,
				true);

		assertDoesNotThrow(() -> Jsoner.deserialize(result.plan));
		Object parsed = Jsoner.deserialize(result.plan);
		assertTrue(parsed instanceof JsonArray);
		JsonObject plan = (JsonObject) ((JsonObject) ((JsonArray) parsed).get(0)).get("Plan");
		assertEquals("Seq Scan", plan.get("Node Type"));
		assertEquals(12.34, ((Number) plan.get("Total Cost")).doubleValue(), 0.0001);
		assertEquals(1.234, ((Number) plan.get("Actual Total Time")).doubleValue(), 0.0001);
	}

	@Test
	void anonymizedPlanStillResolvesForDiagramPipeline() throws Exception {
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, true);
		String resolved = ExplainTextPlanConverter.resolveToJsonArrayString(result.plan);
		assertTrue(resolved != null && !resolved.isBlank());
		Object parsed = Jsoner.deserialize(resolved);
		assertTrue(parsed instanceof JsonArray);
	}

	@Test
	void scrubsSchemaRelationAndLiteralButKeepsPublicAndPgCatalog() {
		String plan = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Seq Scan\","
				+ "\"Relation Name\":\"customers\","
				+ "\"Schema\":\"mgd\","
				+ "\"Alias\":\"c\","
				+ "\"Filter\":\"(c.email = 'secret@example.com')\","
				+ "\"Total Cost\":9.9"
				+ "}}]";
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize(
				"", "", "select * from mgd.customers c where c.email = 'secret@example.com'", plan, true);

		assertFalse(result.plan.contains("mgd"));
		assertFalse(result.plan.contains("customers"));
		assertFalse(result.plan.contains("secret@example.com"));
		assertFalse(result.sql.contains("mgd"));
		assertTrue(result.plan.contains("schema_"));
		assertTrue(result.plan.contains("table_"));

		String keepPlan = "[{\"Plan\":{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"pg_class\",\"Schema\":\"pg_catalog\"}}]";
		PlanAnonymizer.Result keep = PlanAnonymizer.anonymize("", "", "select * from pg_catalog.pg_class", keepPlan, true);
		assertTrue(keep.plan.contains("pg_class"));
		assertTrue(keep.plan.contains("pg_catalog"));
	}

	@Test
	void aliasCheckboxControlsAliasScrubbing() {
		PlanAnonymizer.Result withAliases = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, true);
		PlanAnonymizer.Result withoutAliases = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, false);

		assertFalse(withAliases.plan.contains("\"Alias\":\"g\""));
		assertTrue(withAliases.plan.contains("alias_"));
		assertTrue(withoutAliases.plan.contains("\"Alias\":\"g\""));
		assertFalse(withoutAliases.plan.contains("alias_"));
	}

	@Test
	void aliasesOffDoesNotMisclassifyJoinAliasesAsColumns() {
		String sql = "select * from gxd_genotype g_1 join acc_accession a_1 on true";
		String plan = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Merge Join\","
				+ "\"Merge Cond\":\"(g_1._genotype_key = a_1._object_key)\","
				+ "\"Output\":[\"g_1._genotype_key\",\"a_1._object_key\"],"
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"gxd_genotype\",\"Alias\":\"g_1\"},"
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"acc_accession\",\"Alias\":\"a_1\"}"
				+ "]"
				+ "}}]";

		PlanAnonymizer.Result aliasesOff = PlanAnonymizer.anonymize("", "", sql, plan, false);
		assertTrue(aliasesOff.plan.contains("g_1"), () -> aliasesOff.plan);
		assertTrue(aliasesOff.plan.contains("a_1"), () -> aliasesOff.plan);
		assertTrue(aliasesOff.plan.contains("\"Alias\":\"g_1\""));
		assertFalse(aliasesOff.plan.contains("_genotype_key"), () -> aliasesOff.plan);
		assertFalse(aliasesOff.plan.contains("_object_key"), () -> aliasesOff.plan);
		assertTrue(aliasesOff.plan.contains("column_"));
		assertFalse(aliasesOff.plan.contains("alias_"));
		// Must not look like column.column for the join aliases.
		assertFalse(aliasesOff.plan.matches("(?s).*column_\\w+\\.column_\\w+.*"),
				() -> "Merge Cond misclassified aliases as columns: " + aliasesOff.plan);

		PlanAnonymizer.Result aliasesOn = PlanAnonymizer.anonymize("", "", sql, plan, true);
		assertFalse(aliasesOn.plan.contains("g_1"), () -> aliasesOn.plan);
		assertFalse(aliasesOn.plan.contains("a_1"), () -> aliasesOn.plan);
		assertTrue(aliasesOn.plan.contains("alias_"));
		assertTrue(aliasesOn.plan.contains("column_"));
	}

	@Test
	void reverseMapRestoresAdviceSql() {
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, true);
		String anonTable = null;
		String anonSchema = null;
		String anonColumn = null;
		for (Map.Entry<String, String> e : result.forwardMap.entrySet()) {
			if ("gxd_genotype".equals(e.getKey())) {
				anonTable = e.getValue();
			}
			if ("mgd".equals(e.getKey())) {
				anonSchema = e.getValue();
			}
			if ("genotype_id".equals(e.getKey()) || "strain".equals(e.getKey())) {
				anonColumn = e.getValue();
			}
		}
		assertTrue(anonTable != null && anonSchema != null);

		String advice = "CREATE INDEX ON " + anonSchema + "." + anonTable
				+ (anonColumn == null ? "" : " (" + anonColumn + ")") + ";";
		String restored = PlanAnonymizer.applyReverse(advice, result.reverseMap);
		assertTrue(restored.contains("mgd"));
		assertTrue(restored.contains("gxd_genotype"));
		assertFalse(restored.contains("table_"));
		assertFalse(restored.contains("schema_"));
	}

	@Test
	void unmatchedAnonymizedTokensAreReported() {
		Map<String, String> reverse = Map.of("table_a", "customers", "schema_a", "mgd");
		List<String> unmatched = PlanAnonymizer.unmatchedAnonymizedTokens(
				"CREATE INDEX ON schema_a.table_a (column_z);", reverse);
		assertTrue(unmatched.stream().anyMatch(t -> t.equalsIgnoreCase("column_z")));
		assertTrue(PlanAnonymizer.unmatchedAnonymizedTokens(
				"CREATE INDEX ON schema_a.table_a;", reverse).isEmpty());
	}

	@Test
	void sqlAndPlanShareSameTokens() {
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, true);
		String tableToken = result.forwardMap.get("gxd_genotype");
		String schemaToken = result.forwardMap.get("mgd");
		assertTrue(tableToken != null && schemaToken != null);
		assertTrue(result.sql.contains(tableToken));
		assertTrue(result.sql.contains(schemaToken));
		assertTrue(result.plan.contains(tableToken));
		assertTrue(result.plan.contains("\"" + schemaToken + "\"")
				|| result.plan.contains(schemaToken));
	}

	@Test
	void quotedJsonValuesStayQuotedAfterScrub() throws Exception {
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", SAMPLE_SQL, SAMPLE_PLAN, true);
		JsonObject plan = (JsonObject) ((JsonObject) ((JsonArray) Jsoner.deserialize(result.plan)).get(0)).get("Plan");
		Object relation = plan.get("Relation Name");
		Object schema = plan.get("Schema");
		assertTrue(relation instanceof String);
		assertTrue(schema instanceof String);
		assertFalse(((String) relation).isBlank());
		assertFalse(((String) schema).isBlank());
		assertFalse("gxd_genotype".equals(relation));
		assertFalse("mgd".equals(schema));
	}

	@Test
	void scrubsViewNameInSqlAndOutputAliasColumns() throws Exception {
		String sql = ""
				+ "explain (format json, analyze, timing on, buffers on, verbose on)\n"
				+ "select * from gxd_genotype_summary_view\n";
		String plan = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Seq Scan\","
				+ "\"Relation Name\":\"gxd_genotype_summary_view\","
				+ "\"Alias\":\"s_2\","
				+ "\"Output\":[\"s_2._strain_key\",\"s_2._species_key\",\"s_2.strain\",\"s_2.standard\",\"s_2.private\"],"
				+ "\"Total Cost\":42.0,"
				+ "\"Actual Total Time\":1.5"
				+ "}}]";

		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", sql, plan, true);

		assertFalse(result.sql.contains("gxd_genotype_summary_view"),
				() -> "SQL still had view name: " + result.sql);
		assertFalse(result.plan.contains("gxd_genotype_summary_view"),
				() -> "Plan still had view name: " + result.plan);
		assertFalse(result.plan.contains("s_2"),
				() -> "Plan still had alias s_2: " + result.plan);
		assertFalse(result.plan.contains("_strain_key"),
				() -> "Plan still had column _strain_key: " + result.plan);
		assertTrue(result.plan.contains("table_") || result.sql.contains("table_"));
		assertTrue(result.plan.contains("alias_"));
		assertTrue(result.plan.contains("column_"));
		assertEquals(42.0,
				((Number) ((JsonObject) ((JsonObject) ((JsonArray) Jsoner.deserialize(result.plan)).get(0))
						.get("Plan")).get("Total Cost")).doubleValue(),
				0.0001);
	}

	@Test
	void searchPathSchemaIsAnonymizedWithTheRestOfTheScript() {
		String sql = "set search_path = mgd, public;\n\n"
				+ "explain (format json)\n"
				+ "select c.cellline_key from mgd.cellline c;";
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", sql, "", true);
		assertFalse(result.sql.contains("mgd"), () -> result.sql);
		assertTrue(result.sql.contains("search_path"));
		assertTrue(result.sql.contains("public"));
		String setLine = PlanAnonymizer.applyForwardMap(
				"set search_path = mgd, public;", result.forwardMap);
		assertFalse(setLine.contains("mgd"), () -> setLine);
		assertTrue(setLine.contains("public"));
	}

	@Test
	void batchOfJsonPlansSharesOneMapIncludingIndexNames() {
		String sql = "explain (format json)\nselect c.cellline_key from mgd.cellline c;\n\n"
				+ "explain (format json)\nselect t.term from mgd.voc_term t where t.term_key = c.cellline_key;";
		String plan1 = "[{\"Plan\":{\"Node Type\":\"Index Scan\",\"Relation Name\":\"cellline\","
				+ "\"Schema\":\"mgd\",\"Alias\":\"c\",\"Index Name\":\"all_cellline_pkey\","
				+ "\"Output\":[\"c.cellline_key\"],\"Total Cost\":1.5}}]";
		String plan2 = "[{\"Plan\":{\"Node Type\":\"Index Scan\",\"Relation Name\":\"voc_term\","
				+ "\"Schema\":\"mgd\",\"Alias\":\"t\",\"Index Name\":\"voc_term_pkey\","
				+ "\"Index Cond\":\"(t.term_key = c.cellline_key)\",\"Total Cost\":2.5}}]";
		PlanAnonymizer.Result result = PlanAnonymizer.anonymize("", "", sql, List.of(plan1, plan2), true);
		String scrubbed1 = PlanAnonymizer.applyForwardMap(plan1, result.forwardMap);
		String scrubbed2 = PlanAnonymizer.applyForwardMap(plan2, result.forwardMap);
		assertFalse(scrubbed1.contains("cellline"), () -> scrubbed1);
		assertFalse(scrubbed1.contains("all_cellline_pkey"), () -> scrubbed1);
		assertFalse(scrubbed2.contains("voc_term"), () -> scrubbed2);
		assertFalse(scrubbed2.contains("voc_term_pkey"), () -> scrubbed2);
		assertTrue(scrubbed1.contains("index_"), () -> scrubbed1);
		assertTrue(scrubbed2.contains("index_"), () -> scrubbed2);
		assertTrue(result.sql.contains("table_"));
		assertFalse(result.sql.contains("cellline_key"), () -> result.sql);
	}
}
