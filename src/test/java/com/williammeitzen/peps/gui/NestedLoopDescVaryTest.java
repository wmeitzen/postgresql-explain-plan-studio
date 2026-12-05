package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.swing.JTabbedPane;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

class NestedLoopDescVaryTest {
	@Test
	void descriptionsUseEachOperatorsEmittedRows() throws Exception {
		Path dir = Files.createTempDirectory("peps-nl-desc-vary");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		PlanGraphPanel graph = new PlanGraphPanel(new JTabbedPane());
		String raw = Files.readString(Path.of("src/test/resources/gxd_genotype_summary_view_json_plan.txt"),
				StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values (700001, 'nl');");
		graph.clearPlanData(700001);
		assertTrue(graph.buildPlanData(700001, json));
		graph.layoutIngestedPlan(700001, PlanLayoutOrientation.LEFT_TOP);
		JsonArray nls = Database.rows(
				"select operator_display_number as n, id_explain_plan_property as id,\n"
						+ " actual_rows_units_string as rows, actual_data_size_units_string as mass\n"
						+ ", coalesce(total_actual_rows_is_exact, 1) as rows_exact\n"
						+ ", coalesce(total_actual_mass_is_exact, 1) as mass_exact\n"
						+ " from explain_plan_operator_annotations\n"
						+ " where id_explain_plan = 700001 and node_type = 'Nested Loop'\n"
						+ " and actual_rows_units_string is not null\n"
						+ " order by operator_display_number");
		Set<String> seen = new LinkedHashSet<>();
		for (Object o : nls) {
			JsonObject r = (JsonObject) o;
			String desc = graph.getOperatorDescription(r.getInteger("id"));
			boolean rowsExact = r.getInteger("rows_exact") != 0;
			boolean massExact = r.getInteger("mass_exact") != 0;
			String rows = (rowsExact ? "" : "~") + r.get("rows");
			String mass = (massExact ? "" : "~") + r.get("mass");
			assertTrue(desc.contains("All matching " + rows),
					"#" + r.get("n") + " expected rows '" + rows + "' in: " + desc);
			if (r.get("mass") != null && !String.valueOf(r.get("mass")).isBlank()) {
				assertTrue(desc.contains("weighing " + mass),
						"#" + r.get("n") + " expected mass '" + mass + "' in: " + desc);
			}
			seen.add(rows);
		}
		assertTrue(seen.size() >= 2, "need varied row counts among Nested Loops, got " + seen);
	}
}
