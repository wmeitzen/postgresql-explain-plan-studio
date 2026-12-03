package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.OperatorSqlHighlighter.HighlightResult;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.OpNode;

/**
 * Smoke-runs {@link OperatorSqlHighlighter} against every plan in the local SQLite DB
 * that has SQL plus either annotations or JSON plan text.
 */
class SqliteSqlHighlightHarnessTest {

	private static Path dbPath;
	private static Connection sqlite;

	@BeforeAll
	static void openSqlite() throws Exception {
		Path cwd = Path.of("postgresql-explain-plan-studio.sqlite").toAbsolutePath().normalize();
		Path data = AppPaths.sqliteDatabaseFile();
		if (Files.isRegularFile(cwd)) {
			dbPath = cwd;
		} else if (Files.isRegularFile(data)) {
			dbPath = data;
		} else {
			dbPath = null;
		}
		assumeTrue(dbPath != null && Files.isRegularFile(dbPath),
				"No postgresql-explain-plan-studio.sqlite found");
		Class.forName("org.sqlite.JDBC");
		String url = "jdbc:sqlite:" + dbPath.toString().replace('\\', '/');
		sqlite = DriverManager.getConnection(url);
	}

	@Test
	void highlightEveryPlanOperatorWithoutThrowing() throws Exception {
		List<PlanRow> plans = loadPlans();
		assumeTrue(!plans.isEmpty(), "SQLite has no plans with SQL");

		int plansChecked = 0;
		int operatorsChecked = 0;
		int operatorsWithSpans = 0;
		int plansWithAnySpans = 0;
		int skippedNoTree = 0;
		List<String> failures = new ArrayList<>();
		List<String> emptyInteresting = new ArrayList<>();

		for (PlanRow plan : plans) {
			List<OpNode> roots;
			String treeSource;
			try {
				if (plan.hasAnnotations) {
					// loadTree needs Database.init() — use JSON when available to stay standalone.
					roots = tryJsonTree(plan.planText);
					treeSource = roots.isEmpty() ? "none" : "json";
					if (roots.isEmpty() && plan.hasAnnotations) {
						ensureDatabase();
						roots = OperatorSqlHighlighter.loadTree(plan.id);
						treeSource = roots.isEmpty() ? "none" : "annotations";
					}
				} else {
					roots = tryJsonTree(plan.planText);
					treeSource = roots.isEmpty() ? "none" : "json";
				}
			} catch (RuntimeException ex) {
				failures.add(plan.id + " " + plan.name + " tree: " + ex.getMessage());
				continue;
			}

			if (roots == null || roots.isEmpty()) {
				skippedNoTree++;
				continue;
			}

			plansChecked++;
			boolean planHadSpan = false;
			boolean planHasInteresting = false;
			Map<Integer, OpNode> byId = index(roots);
			for (OpNode node : byId.values()) {
				operatorsChecked++;
				if (isInteresting(node)) {
					planHasInteresting = true;
				}
				try {
					HighlightResult result = OperatorSqlHighlighter.highlight(plan.sql, roots, node.id);
					if (result != null && !result.spans.isEmpty()) {
						operatorsWithSpans++;
						planHadSpan = true;
					}
				} catch (RuntimeException ex) {
					failures.add(plan.id + " " + plan.name + " op=" + node.id + "/" + node.nodeType
							+ " via " + treeSource + ": " + ex.getMessage());
				}
			}
			if (planHadSpan) {
				plansWithAnySpans++;
			} else if (planHasInteresting && plan.sql != null && plan.sql.length() > 20) {
				emptyInteresting.add(plan.id + " " + plan.name + " (" + treeSource + ")");
			}
		}

		System.out.println("SqliteSqlHighlightHarness:");
		System.out.println("  db=" + dbPath);
		System.out.println("  plansWithSql=" + plans.size());
		System.out.println("  plansChecked=" + plansChecked);
		System.out.println("  skippedNoTree=" + skippedNoTree);
		System.out.println("  operatorsChecked=" + operatorsChecked);
		System.out.println("  operatorsWithSpans=" + operatorsWithSpans);
		System.out.println("  plansWithAnySpans=" + plansWithAnySpans);
		System.out.println("  failures=" + failures.size());
		if (!failures.isEmpty()) {
			failures.stream().limit(25).forEach(f -> System.out.println("  FAIL " + f));
		}
		if (!emptyInteresting.isEmpty()) {
			System.out.println("  interestingPlansWithZeroSpans=" + emptyInteresting.size());
			emptyInteresting.stream().limit(25).forEach(f -> System.out.println("  EMPTY " + f));
		}

		assertTrue(failures.isEmpty(), "Highlighter threw on " + failures.size() + " plan/operator(s)");
		assertTrue(plansChecked > 0, "Expected to check at least one plan tree");
	}

	private static boolean databaseReady = false;

	private static void ensureDatabase() {
		if (databaseReady) {
			return;
		}
		System.setProperty("peps.data.dir", dbPath.getParent().toString());
		Database.init();
		databaseReady = true;
	}

	private static List<OpNode> tryJsonTree(String planText) {
		if (planText == null || planText.isBlank()) {
			return List.of();
		}
		String trimmed = planText.trim();
		if (!(trimmed.startsWith("[") || trimmed.startsWith("{"))) {
			return List.of();
		}
		try {
			return OperatorSqlHighlighter.treeFromExplainJson(planText);
		} catch (RuntimeException ex) {
			return List.of();
		}
	}

	private static boolean isInteresting(OpNode node) {
		if (node == null) {
			return false;
		}
		if (node.hasRelationOrCte() || node.indexName != null || node.functionName != null) {
			return true;
		}
		if (node.isJoin() || (node.nodeType != null && "Limit".equalsIgnoreCase(node.nodeType))) {
			return true;
		}
		return node.conds != null && !node.conds.isEmpty();
	}

	private static Map<Integer, OpNode> index(List<OpNode> roots) {
		Map<Integer, OpNode> map = new LinkedHashMap<>();
		for (OpNode root : roots) {
			indexWalk(root, map);
		}
		return map;
	}

	private static void indexWalk(OpNode node, Map<Integer, OpNode> map) {
		map.put(node.id, node);
		for (OpNode child : node.children) {
			indexWalk(child, map);
		}
	}

	private static List<PlanRow> loadPlans() throws Exception {
		List<PlanRow> out = new ArrayList<>();
		String sql = ""
				+ "select p.id_explain_plan, p.plan_name, p.explain_sql_command, p.plan_text,\n"
				+ "exists(select 1 from explain_plan_operator_annotations a\n"
				+ "  where a.id_explain_plan = p.id_explain_plan) as has_ann\n"
				+ "from explain_plans p\n"
				+ "where coalesce(trim(p.explain_sql_command), '') <> ''\n"
				+ "order by p.id_explain_plan";
		try (Statement st = sqlite.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			while (rs.next()) {
				PlanRow row = new PlanRow();
				row.id = rs.getInt(1);
				row.name = rs.getString(2);
				row.sql = rs.getString(3);
				row.planText = rs.getString(4);
				row.hasAnnotations = rs.getInt(5) != 0;
				out.add(row);
			}
		}
		return out;
	}

	private static final class PlanRow {
		int id;
		String name;
		String sql;
		String planText;
		boolean hasAnnotations;
	}
}
