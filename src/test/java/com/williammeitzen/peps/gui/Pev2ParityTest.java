package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.AppPaths;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.Pev2Metrics;

/**
 * Diffs PEPS per-operator metrics against dalibo/pev2's PlanService for every
 * plan in a copy of the app's SQLite database.
 *
 * <p>Run with {@code mvnw -P pev2-parity test}; skipped otherwise. Both sides get
 * the same FORMAT JSON (PEPS's own conversion of the stored plan), so differences
 * come from the calculations rather than from either tool's text parser. The full
 * report is written to {@code target/pev2-parity/report.txt}.
 */
class Pev2ParityTest {

	private static final int MAX_LINES_IN_FAILURE = 60;

	@Test
	void pepsMetricsMatchPev2ForStoredPlans() throws Exception {
		String dirProp = System.getProperty("pev2.dir");
		assumeTrue(dirProp != null && !dirProp.isBlank(), "Run with: mvnw -P pev2-parity test");
		Path dir = Paths.get(dirProp);
		Path node = Files.exists(dir.resolve("node/node.exe")) ? dir.resolve("node/node.exe") : dir.resolve("node/node");
		Path script = dir.resolve("js/dist/pev2-metrics.cjs");
		assertTrue(Files.isRegularFile(node), "Node.js not found at " + node);
		assertTrue(Files.isRegularFile(script), "pev2 bundle not found at " + script);

		Path sourceDb = resolveSourceDb();
		Path dataDir = dir.resolve("data");
		Files.createDirectories(dataDir);
		Files.copy(sourceDb, dataDir.resolve(AppPaths.SQLITE_FILE_NAME), StandardCopyOption.REPLACE_EXISTING);
		System.setProperty("peps.data.dir", dataDir.toString());
		Database.init();

		List<StoredPlan> plans = loadPlans();
		assumeTrue(!plans.isEmpty(), "No stored plans in " + sourceDb);
		Map<String, JsonObject> pev2ByKey = runPev2(node, script, dir, plans);

		Report report = new Report();
		report.line("pev2 v" + System.getProperty("pev2.version", "?") + " vs PEPS, source " + sourceDb);
		PlanGraphPanel panel = new PlanGraphPanel(null);
		for (StoredPlan plan : plans) {
			comparePlan(panel, plan, pev2ByKey.get(plan.key()), report);
		}

		Path reportFile = dir.resolve("report.txt");
		Files.write(reportFile, report.render().getBytes(StandardCharsets.UTF_8));
		System.out.println(report.summary());
		System.out.println("Full report: " + reportFile);
		assertTrue(report.mismatches == 0, report.summary() + "\nFull report: " + reportFile + "\n\n"
				+ report.firstLines(MAX_LINES_IN_FAILURE));
	}

	private static Path resolveSourceDb() {
		String override = System.getProperty("pev2.sourceDb");
		Path db = override != null && !override.isBlank()
				? Paths.get(override)
				: AppPaths.sqliteDatabaseFile();
		assumeTrue(Files.isRegularFile(db), "No SQLite database at " + db);
		return db;
	}

	private static List<StoredPlan> loadPlans() {
		List<StoredPlan> plans = new ArrayList<>();
		JsonArray rows = Database.rows("select id_explain_plan, plan_name, plan_text from explain_plans\n"
				+ "where plan_text is not null and trim(plan_text) <> ''\n"
				+ "order by id_explain_plan");
		if (rows == null) {
			return plans;
		}
		for (Object o : rows) {
			JsonObject row = (JsonObject) o;
			StoredPlan plan = new StoredPlan(Integer.parseInt(String.valueOf(row.get("id_explain_plan"))),
					String.valueOf(row.get("plan_name")));
			try {
				plan.json = PlanSourcePanel.resolvePlanFieldToJson(String.valueOf(row.get("plan_text")));
			} catch (Exception ex) {
				plan.jsonError = ex.getMessage();
			}
			plans.add(plan);
		}
		return plans;
	}

	private static Map<String, JsonObject> runPev2(Path node, Path script, Path dir, List<StoredPlan> plans)
			throws Exception {
		JsonArray input = new JsonArray();
		for (StoredPlan plan : plans) {
			if (plan.json == null) {
				continue;
			}
			JsonObject entry = new JsonObject();
			entry.put("name", plan.key());
			entry.put("source", plan.json);
			input.add(entry);
		}
		Path in = dir.resolve("pev2-input.json");
		Path out = dir.resolve("pev2-output.json");
		Files.write(in, Jsoner.serialize(input).getBytes(StandardCharsets.UTF_8));
		Files.deleteIfExists(out);
		Process p = new ProcessBuilder(node.toString(), script.toString(), in.toString(), out.toString())
				.redirectErrorStream(true)
				.start();
		String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertTrue(p.waitFor(10, TimeUnit.MINUTES), "pev2 timed out");
		assertTrue(p.exitValue() == 0 && Files.exists(out), "pev2 failed (exit " + p.exitValue() + "):\n" + log);

		Map<String, JsonObject> byKey = new HashMap<>();
		JsonArray results = (JsonArray) Jsoner.deserialize(new String(Files.readAllBytes(out), StandardCharsets.UTF_8));
		for (Object o : results) {
			JsonObject r = (JsonObject) o;
			byKey.put(String.valueOf(r.get("name")), r);
		}
		return byKey;
	}

	private static void comparePlan(PlanGraphPanel panel, StoredPlan plan, JsonObject pev2, Report report) {
		String title = "Plan \"" + plan.name + "\" (id " + plan.id + ")";
		if (plan.json == null) {
			report.skip(title, "PEPS could not parse it: " + plan.jsonError);
			return;
		}
		if (pev2 == null || pev2.get("error") != null) {
			report.skip(title, "pev2 could not parse it: " + (pev2 == null ? "no result" : pev2.get("error")));
			return;
		}
		panel.setIDExplainPlan(plan.id);
		panel.clearPlanData(plan.id);
		if (!panel.buildPlanData(plan.id, plan.json)) {
			report.skip(title, "PEPS could not build plan data");
			return;
		}

		List<JsonObject> pepsNodes = pepsOperatorsPreOrder(plan.id);
		Map<String, Deque<JsonObject>> pepsByKey = new LinkedHashMap<>();
		for (JsonObject n : pepsNodes) {
			pepsByKey.computeIfAbsent(matchKey(dbl(n.get("startup_cost")), dbl(n.get("total_cost")),
					dbl(n.get("plan_rows")), dbl(n.get("actual_loops"))), k -> new ArrayDeque<>()).add(n);
		}

		List<String> lines = new ArrayList<>();
		int unmatched = 0;
		for (Object o : (JsonArray) pev2.get("nodes")) {
			JsonObject pn = (JsonObject) o;
			Deque<JsonObject> candidates = pepsByKey.get(matchKey(dbl(pn.get("startupCost")),
					dbl(pn.get("totalCost")), dbl(pn.get("planRows")), dbl(pn.get("actualLoops"))));
			if (candidates == null || candidates.isEmpty()) {
				unmatched++;
				lines.add("  pev2 node " + pn.get("nodeId") + " " + pn.get("nodeType") + ": no matching PEPS operator");
				continue;
			}
			JsonObject peps = candidates.poll();
			for (Metric m : METRICS) {
				String diff = m.compare(pn, peps);
				if (diff != null) {
					report.countMetric(m.label);
					lines.add("  #" + peps.get("operator_display_number") + " " + peps.get("node_type") + ", "
							+ m.label + ": " + diff);
				}
			}
		}
		for (Deque<JsonObject> left : pepsByKey.values()) {
			for (JsonObject n : left) {
				unmatched++;
				lines.add("  #" + n.get("operator_display_number") + " " + n.get("node_type")
						+ ": no matching pev2 node");
			}
		}
		report.plan(title, lines, unmatched);
	}

	/** PEPS operators (no synthetic root) in parent-then-children order. */
	private static List<JsonObject> pepsOperatorsPreOrder(int planId) {
		JsonArray rows = Database.rows("select * from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + planId + " and id_explain_plan_property <> -1");
		Map<Integer, List<JsonObject>> children = new HashMap<>();
		Map<Integer, JsonObject> byId = new HashMap<>();
		for (Object o : rows) {
			JsonObject r = (JsonObject) o;
			byId.put(intVal(r.get("id_explain_plan_property")), r);
		}
		List<JsonObject> roots = new ArrayList<>();
		for (JsonObject r : byId.values()) {
			Integer parent = intVal(r.get("parent_id_explain_plan_property"));
			if (parent == null || !byId.containsKey(parent)) {
				roots.add(r);
			} else {
				children.computeIfAbsent(parent, k -> new ArrayList<>()).add(r);
			}
		}
		Comparator<JsonObject> byPropertyId = Comparator.comparing(r -> intVal(r.get("id_explain_plan_property")));
		roots.sort(byPropertyId);
		children.values().forEach(list -> list.sort(byPropertyId));
		List<JsonObject> ordered = new ArrayList<>();
		Deque<JsonObject> stack = new ArrayDeque<>();
		for (int i = roots.size() - 1; i >= 0; i--) {
			stack.push(roots.get(i));
		}
		while (!stack.isEmpty()) {
			JsonObject n = stack.pop();
			ordered.add(n);
			List<JsonObject> kids = children.getOrDefault(intVal(n.get("id_explain_plan_property")), List.of());
			for (int i = kids.size() - 1; i >= 0; i--) {
				stack.push(kids.get(i));
			}
		}
		return ordered;
	}

	private static String matchKey(Double startup, Double total, Double rows, Double loops) {
		return String.format(Locale.US, "%.2f|%.2f|%.0f|%.0f",
				startup == null ? -1 : startup, total == null ? -1 : total,
				rows == null ? -1 : rows, loops == null ? -1 : loops);
	}

	/** One pev2-vs-PEPS comparison; returns a description when they differ. */
	private static final class Metric {
		final String label;
		final String pev2Field;
		final Function<JsonObject, Double> peps;
		final double absTolerance;
		final double relTolerance;
		final boolean nullIsZero;

		Metric(String label, String pev2Field, Function<JsonObject, Double> peps,
				double absTolerance, double relTolerance, boolean nullIsZero) {
			this.label = label;
			this.pev2Field = pev2Field;
			this.peps = peps;
			this.absTolerance = absTolerance;
			this.relTolerance = relTolerance;
			this.nullIsZero = nullIsZero;
		}

		String compare(JsonObject pev2Node, JsonObject pepsRow) {
			Double expected = dbl(pev2Node.get(pev2Field));
			Double actual = peps.apply(pepsRow);
			if (nullIsZero) {
				expected = expected == null ? Double.valueOf(0) : expected;
				actual = actual == null ? Double.valueOf(0) : actual;
			}
			if (expected == null) {
				return null;
			}
			if (actual == null) {
				return "PEPS=(none) pev2=" + fmt(expected);
			}
			// Both render as ">999T"; PEPS's integer columns cap far below pev2's doubles
			if (Utils.exceedsDisplayCap(actual) && Utils.exceedsDisplayCap(expected)) {
				return null;
			}
			double diff = Math.abs(actual - expected);
			if (diff <= absTolerance || diff <= Math.abs(expected) * relTolerance) {
				return null;
			}
			return "PEPS=" + fmt(actual) + " pev2=" + fmt(expected);
		}
	}

	private static final List<Metric> METRICS = List.of(
			new Metric("exclusive time ms", "exclusiveDurationMs", r -> dbl(r.get("exclusive_time_ms")), 0.01, 0.001, false),
			new Metric("time %", "timePercent", r -> dbl(r.get("exclusive_time_percentage_string")), 1, 0, false),
			new Metric("exclusive cost", "exclusiveCost", r -> dbl(r.get("exclusive_cost")), 0.01, 0.001, false),
			new Metric("cost %", "costPercent", r -> dbl(r.get("cost_percentage_string")), 1, 0, false),
			new Metric("actual rows total", "actualRowsRevised", r -> dbl(r.get("total_actual_rows")), 1, 0.001, false),
			new Metric("estimated rows total", "planRowsRevised", r -> dbl(r.get("total_estimated_rows")), 1, 0.001, false),
			new Metric("rows removed by filter total", "rowsRemovedByFilterRevised",
					r -> dbl(r.get("total_rows_removed_by_filter")), 1, 0.001, false),
			new Metric("rows removed by join filter total", "rowsRemovedByJoinFilterRevised",
					r -> dbl(r.get("total_rows_removed_by_join_filter")), 1, 0.001, false),
			new Metric("estimate factor", "plannerEstimateFactor",
					r -> Pev2Metrics.plannerEstimateFactor(dbl(r.get("actual_rows")), dbl(r.get("plan_rows"))),
					0.01, 0.01, false),
			new Metric("workers launched by gather", "workersLaunchedByGather",
					r -> dbl(r.get("ancestor_workers_launched")), 0, 0, true),
			new Metric("exclusive shared hit blocks", "exclusiveSharedHitBlocks",
					r -> dbl(r.get("exclusive_shared_hit_blocks")), 0, 0, true),
			new Metric("exclusive shared read blocks", "exclusiveSharedReadBlocks",
					r -> dbl(r.get("exclusive_shared_read_blocks")), 0, 0, true),
			new Metric("exclusive temp read blocks", "exclusiveTempReadBlocks",
					r -> dbl(r.get("exclusive_temp_read_blocks")), 0, 0, true),
			new Metric("exclusive temp written blocks", "exclusiveTempWrittenBlocks",
					r -> dbl(r.get("exclusive_temp_written_blocks")), 0, 0, true));

	private static final class Report {
		final StringBuilder body = new StringBuilder();
		final Map<String, Integer> byMetric = new LinkedHashMap<>();
		final List<String> skipped = new ArrayList<>();
		int plansCompared;
		int plansWithDifferences;
		int mismatches;
		int unmatchedNodes;

		void line(String s) {
			body.append(s).append('\n');
		}

		void skip(String title, String reason) {
			skipped.add(title + ": " + reason);
		}

		void countMetric(String label) {
			byMetric.merge(label, 1, Integer::sum);
		}

		void plan(String title, List<String> lines, int unmatched) {
			plansCompared++;
			unmatchedNodes += unmatched;
			if (lines.isEmpty()) {
				return;
			}
			plansWithDifferences++;
			mismatches += lines.size();
			line("");
			line(title);
			lines.forEach(this::line);
		}

		String summary() {
			StringBuilder s = new StringBuilder();
			s.append("pev2 parity: ").append(plansCompared).append(" plans compared, ")
					.append(plansWithDifferences).append(" with differences, ")
					.append(skipped.size()).append(" skipped.");
			if (unmatchedNodes > 0) {
				s.append("\n  operators that could not be paired: ").append(unmatchedNodes);
			}
			byMetric.forEach((k, v) -> s.append("\n  ").append(k).append(": ").append(v));
			return s.toString();
		}

		String render() {
			StringBuilder s = new StringBuilder(summary()).append("\n\n").append(body);
			if (!skipped.isEmpty()) {
				s.append("\nSkipped:\n");
				skipped.forEach(x -> s.append("  ").append(x).append('\n'));
			}
			return s.toString();
		}

		String firstLines(int max) {
			String[] all = body.toString().split("\n");
			StringBuilder s = new StringBuilder();
			for (int i = 0; i < Math.min(max, all.length); i++) {
				s.append(all[i]).append('\n');
			}
			if (all.length > max) {
				s.append("… (").append(all.length - max).append(" more lines in the report)\n");
			}
			return s.toString();
		}
	}

	private static final class StoredPlan {
		final int id;
		final String name;
		String json;
		String jsonError;

		StoredPlan(int id, String name) {
			this.id = id;
			this.name = name;
		}

		String key() {
			return Integer.toString(id);
		}
	}

	private static Double dbl(Object v) {
		if (v == null) {
			return null;
		}
		if (v instanceof Number) {
			return ((Number) v).doubleValue();
		}
		String s = v.toString().trim();
		if (s.isEmpty() || s.equalsIgnoreCase("null")) {
			return null;
		}
		try {
			return Double.valueOf(s);
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private static Integer intVal(Object v) {
		Double d = dbl(v);
		return d == null ? null : Integer.valueOf(d.intValue());
	}

	private static String fmt(double v) {
		return v == Math.rint(v) && Math.abs(v) < 1e15
				? String.format(Locale.US, "%.0f", v)
				: String.format(Locale.US, "%.3f", v);
	}
}
