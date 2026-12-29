package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;

/**
 * Worker and parallel-leader lines show a percentage with the value.
 * A zero share is 0%. A positive share under 0.1% is &lt;0.1%.
 * The percentage is outside parentheses and the value is inside them.
 */
class WorkerSharePercentageLabelTest {

	private static PlanGraphPanel graph;
	private static int nextPlanId = 930000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-worker-share");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void workerAndLeaderLabelsFollowTheShareRule() throws Exception {
		String json = "["
				+ "{\"Plan\":{"
				+ "\"Node Type\":\"Gather\",\"Parallel Aware\":false,"
				+ "\"Startup Cost\":0.00,\"Total Cost\":10.00,\"Plan Rows\":10000,\"Plan Width\":8,"
				+ "\"Actual Startup Time\":0.100,\"Actual Total Time\":20.000,\"Actual Rows\":10000.00,\"Actual Loops\":1,"
				+ "\"Workers Planned\":4,\"Workers Launched\":4,"
				+ "\"Plans\":[{"
				+ "\"Node Type\":\"Seq Scan\",\"Parent Relationship\":\"Outer\",\"Parallel Aware\":true,"
				+ "\"Relation Name\":\"items\","
				+ "\"Startup Cost\":0.00,\"Total Cost\":10.00,\"Plan Rows\":2000,\"Plan Width\":8,"
				+ "\"Actual Startup Time\":0.100,\"Actual Total Time\":8.000,\"Actual Rows\":2000.00,\"Actual Loops\":5,"
				+ "\"Workers\":["
				+ "{\"Worker Number\":0,\"Actual Startup Time\":0.100,\"Actual Total Time\":0.004,\"Actual Rows\":0.00,\"Actual Loops\":1},"
				+ "{\"Worker Number\":1,\"Actual Startup Time\":0.100,\"Actual Total Time\":0.008,\"Actual Rows\":4.00,\"Actual Loops\":1},"
				+ "{\"Worker Number\":2,\"Actual Startup Time\":0.100,\"Actual Total Time\":2.000,\"Actual Rows\":20.00,\"Actual Loops\":1},"
				+ "{\"Worker Number\":3,\"Actual Startup Time\":0.100,\"Actual Total Time\":6.000,\"Actual Rows\":4000.00,\"Actual Loops\":1}"
				+ "]}]}"
				+ ",\"Execution Time\":20.000}]";

		int planId = nextPlanId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'worker-share-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), "plan did not ingest");
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.TOP_CENTER);

		JsonArray workers = Database.rows(
				"select W.worker_number, W.actual_rows, W.actual_loops, W.actual_data_size_bytes, W.difference_time_ms,\n"
						+ "W.actual_rows_units_string, W.actual_data_size_units_string, W.difference_time_units_string,\n"
						+ "W.actual_rows_label_string, W.actual_data_size_label_string, W.difference_time_label_string,\n"
						+ "A.total_actual_rows, A.actual_data_size_bytes as operator_bytes, A.difference_time_ms as operator_difference_time_ms\n"
						+ "from explain_plan_operator_workers as W\n"
						+ "join explain_plan_operator_annotations as A\n"
						+ "  on A.id_explain_plan = W.id_explain_plan\n"
						+ " and A.id_explain_plan_property = W.id_explain_plan_property\n"
						+ "where W.id_explain_plan = " + planId + "\n"
						+ "order by W.worker_number");
		assertTrue(workers != null && workers.size() == 4, "expected 4 workers, got " + workers);

		boolean sawZero = false;
		boolean sawBelowTenth = false;
		boolean sawOrdinary = false;
		for (int i = 0; i < workers.size(); i++) {
			JsonObject row = (JsonObject) workers.get(i);
			double rows = number(row, "actual_rows") * Math.max(1.0, number(row, "actual_loops"));
			sawZero |= assertLabel(row, "Actual Rows", rows, number(row, "total_actual_rows"),
					"actual_rows_units_string", "actual_rows_label_string");
			sawBelowTenth |= labelUsesBelowTenth(row.getString("actual_rows_label_string"));
			sawOrdinary |= labelUsesOrdinaryPercent(row.getString("actual_rows_label_string"));

			assertLabel(row, "Mass", number(row, "actual_data_size_bytes"), number(row, "operator_bytes"),
					"actual_data_size_units_string", "actual_data_size_label_string");
			assertLabel(row, "Time Diff", number(row, "difference_time_ms"), number(row, "operator_difference_time_ms"),
					"difference_time_units_string", "difference_time_label_string");
		}
		assertTrue(sawZero, "fixture did not produce a zero row share");
		assertTrue(sawBelowTenth, "fixture did not produce a row share under 0.1%");
		assertTrue(sawOrdinary, "fixture did not produce an ordinary row percentage");

		JsonObject leader = Database.row(
				"select parallel_leader_actual_rows, total_actual_rows,\n"
						+ "parallel_leader_actual_rows_units_string, parallel_leader_actual_rows_label_string\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + " and node_type = 'Seq Scan'");
		assertTrue(leader != null, "seq scan annotation missing");
		assertLabel(leader, "Actual Rows", number(leader, "parallel_leader_actual_rows"),
				number(leader, "total_actual_rows"),
				"parallel_leader_actual_rows_units_string", "parallel_leader_actual_rows_label_string");
	}

	/** @return true when the share is exactly zero */
	private static boolean assertLabel(JsonObject row, String label, double numerator, double denominator,
			String unitsColumn, String labelColumn) {
		String units = row.getString(unitsColumn);
		String actual = row.getString(labelColumn);
		String expected;
		boolean zero = false;
		if (denominator == 0.0) {
			expected = label + ": " + units;
		} else if (numerator == 0.0) {
			expected = label + ": 0% (" + units + ")";
			zero = true;
		} else if (numerator / denominator < 0.001) {
			expected = label + ": <0.1% (" + units + ")";
		} else {
			expected = label + ": " + roundedPercent(numerator / denominator) + "% (" + units + ")";
		}
		assertEquals(expected, actual);
		return zero;
	}

	private static boolean labelUsesBelowTenth(String label) {
		return label != null && label.contains("<0.1% (");
	}

	private static boolean labelUsesOrdinaryPercent(String label) {
		return label != null && label.contains("% (") && !label.contains("<0.1% (") && !label.contains(": 0% (");
	}

	private static String roundedPercent(double ratio) {
		if (ratio < 0.1) {
			double tenths = Math.round(ratio * 1000.0) / 10.0;
			if (tenths == Math.rint(tenths)) {
				return Integer.toString((int) tenths);
			}
			return Double.toString(tenths);
		}
		return Integer.toString((int) Math.floor(ratio * 100.0 + 0.5));
	}

	private static double number(JsonObject row, String column) {
		Object value = row.get(column);
		if (value == null) {
			return 0.0;
		}
		if (value instanceof Number) {
			return ((Number) value).doubleValue();
		}
		return Double.parseDouble(value.toString());
	}
}
