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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/**
 * Top/Center must not paint one operator's labels or expanded worker block
 * on top of another. One case per bundled plan.
 */
class TopCenterOverlapTest {

	private static PlanGraphPanel graph;
	// High base: a fresh database may already hold bundled sample plans.
	private static int nextPlanId = 100000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-top-center-overlap");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	static Stream<String> planFixtures() throws Exception {
		List<String> names = new ArrayList<>();
		names.add("gxd_genotype_summary_view_json_plan.txt");
		try (Stream<Path> paths = Files.list(Path.of("src/test/resources/explain-text"))) {
			paths.filter(path -> {
				String file = path.getFileName().toString();
				return file.endsWith(".txt") || file.endsWith(".json");
			}).sorted().forEach(path -> names.add("explain-text/" + path.getFileName()));
		}
		return names.stream();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("planFixtures")
	void collapsedAndExpandedWorkersDoNotOverlap(String fixture) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		assertTrue(json != null && json.contains("\"Plan\""), fixture + " did not resolve to JSON");

		int planId = nextPlanId++;
		String planName = "overlap-" + planId;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", '" + planName + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), fixture + " did not ingest");
		graph.layoutIngestedPlan(planId);

		List<String> collapsed = graph.topCenterOverlapMessages(planId);
		assertTrue(collapsed.isEmpty(), fixture + " collapsed:\n" + String.join("\n", collapsed));

		graph.expandWorkersAndLayout(planId);
		List<String> expanded = graph.topCenterOverlapMessages(planId);
		assertTrue(expanded.isEmpty(), fixture + " workers expanded:\n" + String.join("\n", expanded));
	}

	/** Leaf siblings should sit close together, collapsed or with workers expanded. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("planFixtures")
	void leafSiblingsAreNotFarApart(String fixture) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		int planId = nextPlanId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'gap-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), fixture + " did not ingest");
		graph.layoutIngestedPlan(planId);

		final int maxGap = 60;
		List<String> collapsed = graph.topCenterSiblingGapMessages(planId, maxGap);
		assertTrue(collapsed.isEmpty(), fixture + " collapsed:\n" + String.join("\n", collapsed));

		graph.expandWorkersAndLayout(planId);
		List<String> expanded = graph.topCenterSiblingGapMessages(planId, maxGap);
		assertTrue(expanded.isEmpty(), fixture + " workers expanded:\n" + String.join("\n", expanded));
	}

	@Test
	void bundledPlansAreDiscoverable() throws Exception {
		assertTrue(planFixtures().findAny().isPresent());
	}
}
