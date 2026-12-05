package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.JTabbedPane;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/** Painted operator bounds must not collide in any plan layout orientation. */
class PlanOverlapAllLayoutsTest {

	private static PlanGraphPanel graph;
	private static int nextPlanId = 600000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-all-layout-overlap");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	static Stream<Arguments> cases() throws Exception {
		List<Arguments> all = new ArrayList<>();
		for (String fixture : (Iterable<String>) TopCenterOverlapTest.planFixtures()::iterator) {
			for (PlanLayoutOrientation orientation : PlanLayoutOrientation.values()) {
				all.add(Arguments.of(fixture, orientation));
			}
		}
		return all.stream();
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cases")
	void noPaintedOverlaps(String fixture, PlanLayoutOrientation orientation) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		assertTrue(json != null && json.contains("\"Plan\""), fixture + " did not resolve");
		int planId = nextPlanId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'ov-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), fixture + " did not ingest");
		graph.layoutIngestedPlan(planId, orientation);

		List<String> collapsed = graph.topCenterOverlapMessages(planId);
		assertTrue(collapsed.isEmpty(), fixture + " " + orientation + " collapsed:\n"
				+ String.join("\n", collapsed));

		graph.expandWorkersAndLayout(planId);
		List<String> expanded = graph.topCenterOverlapMessages(planId);
		assertTrue(expanded.isEmpty(), fixture + " " + orientation + " workers:\n"
				+ String.join("\n", expanded));
	}
}
