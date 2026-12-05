package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.JTabbedPane;

import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/**
 * Root keeps a warning-chip band so Left layouts stay level with neighbors.
 * Top-rooted layouts still trim remapped side padding so the root is not far
 * below the panel top.
 */
class RootTopGapProbeTest {

	private static PlanGraphPanel graph;
	private static int nextPlanId = 300000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-root-gap");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	static Stream<PlanLayoutOrientation> topRooted() {
		return Stream.of(PlanLayoutOrientation.TOP_LEFT, PlanLayoutOrientation.TOP_CENTER);
	}

	private int ingestAndLayout(PlanLayoutOrientation orientation) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources/gxd_genotype_summary_view_json_plan.txt"),
				StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		int planId = nextPlanId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'root-gap-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));
		graph.setZoomPercentageForTest(100);
		graph.layoutIngestedPlan(planId, orientation);
		return planId;
	}

	@Test
	void leftTopRootReservesChipBandAndAlignsWithChild() throws Exception {
		int planId = ingestAndLayout(PlanLayoutOrientation.LEFT_TOP);
		JsonObject root = Database.row("select box_top, coalesce(warning_tags_fontmetrics_height, 0) as wh,"
				+ " coalesce(north_1_fontmetrics_height, 0) as nh,"
				+ " coalesce((select outside_box_top_margin from config), 0) as outside"
				+ " from explain_plan_operator_annotations"
				+ " where id_explain_plan = " + planId + " and id_explain_plan_property = -1");
		JsonObject child = Database.row("select box_top, coalesce(warning_tags_fontmetrics_height, 0) as wh"
				+ " from explain_plan_operator_annotations"
				+ " where id_explain_plan = " + planId
				+ " and parent_id_explain_plan_property = -1"
				+ " order by y_cart, id_explain_plan_property limit 1");
		assertTrue(root.getInteger("wh") > 0, "root must reserve the warning-chip band");
		assertEquals(root.getInteger("box_top"), child.getInteger("box_top"),
				"root and first child boxes must share a top so the connector stays level");
		int northTop = graph.graphTopMarginForTest() + root.getInteger("box_top")
				- root.getInteger("outside") - root.getInteger("nh");
		assertTrue(northTop >= graph.graphTopMarginForTest() + root.getInteger("wh"),
				"root north label should sit below the reserved chip band (northTop=" + northTop + ")");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("topRooted")
	void topRootedRootSitsNearPanelTop(PlanLayoutOrientation orientation) throws Exception {
		int planId = ingestAndLayout(orientation);
		JsonObject root = Database.row("select box_top, coalesce(north_1_fontmetrics_height, 0) as nh,"
				+ " coalesce(warning_tags_fontmetrics_height, 0) as wh,"
				+ " coalesce((select outside_box_top_margin from config), 0) as outside"
				+ " from explain_plan_operator_annotations"
				+ " where id_explain_plan = " + planId + " and id_explain_plan_property = -1");
		int northTop = graph.graphTopMarginForTest() + root.getInteger("box_top")
				- root.getInteger("outside") - root.getInteger("nh");
		int maxAllowed = graph.graphTopMarginForTest() + root.getInteger("wh") + 12;
		List<String> problems = new ArrayList<>();
		if (root.getInteger("wh") <= 0) {
			problems.add("root should still reserve a warning-chip band");
		}
		if (northTop > maxAllowed) {
			problems.add("north label top is " + northTop + "px (max " + maxAllowed + ")");
		}
		assertTrue(problems.isEmpty(), orientation + ": " + String.join("; ", problems));
	}
}
