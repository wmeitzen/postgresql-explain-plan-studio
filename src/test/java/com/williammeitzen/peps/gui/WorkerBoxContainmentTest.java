package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.JTabbedPane;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/**
 * With workers expanded, every worker line is painted inside its operator box
 * (no overflow right or below) and the box does not leave a loose gap under
 * the last line. Runs at every 10% zoom from 10% to 400%.
 */
class WorkerBoxContainmentTest {

	private static PlanGraphPanel graph;
	private static int nextPlanId = 200000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-worker-box");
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

	private static final class Box {
		final int id;
		final int left;
		final int right;
		final int top;
		final int bottom;

		Box(JsonObject row) {
			id = row.getInteger("id_explain_plan_property");
			left = row.getInteger("box_left");
			right = row.getInteger("box_right");
			top = row.getInteger("box_top");
			bottom = row.getInteger("box_bottom");
		}
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cases")
	void workerTextStaysInsideBoxAtEveryZoom(String fixture, PlanLayoutOrientation orientation) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		int planId = nextPlanId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'worker-box-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), fixture + " did not ingest");

		JsonObject config = Database.row("select inside_box_left_margin, inside_box_right_margin"
				+ ", inside_box_top_margin, inside_box_bottom_margin from config");
		int marginLeft = config.getInteger("inside_box_left_margin");
		int marginBottom = config.getInteger("inside_box_bottom_margin");

		List<String> problems = new ArrayList<>();
		int workerBoxes = 0;
		for (int zoom = 10; zoom <= 400; zoom += 10) {
			graph.setZoomPercentageForTest(zoom);
			graph.layoutIngestedPlan(planId, orientation);
			graph.expandWorkersAndLayout(planId);

			JsonArray rows = Database.rows("select A.id_explain_plan_property, A.box_left, A.box_right"
					+ ", A.box_top, A.box_bottom\n"
					+ "from explain_plan_operator_annotations as A\n"
					+ "inner join explain_plan_operator_show_workers as S\n"
					+ "  on S.id_explain_plan = A.id_explain_plan\n"
					+ "  and S.id_explain_plan_property = A.id_explain_plan_property\n"
					+ "where A.id_explain_plan = " + planId + ";");
			List<Box> boxes = new ArrayList<>();
			if (rows != null) {
				for (int i = 0; i < rows.size(); i++) {
					boxes.add(new Box((JsonObject) rows.get(i)));
				}
			}
			if (boxes.isEmpty()) {
				break; // workers do not depend on zoom
			}
			workerBoxes = boxes.size();
			if (orientation.isTopRoot()) {
				for (String overlap : graph.topCenterOverlapMessages(planId)) {
					problems.add(fixture + " " + orientation + " zoom " + zoom + "%: " + overlap);
				}
			}

			List<RecordingGraphics2D.Text> texts = new ArrayList<>();
			BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
			graph.paintOperatorsForTest(RecordingGraphics2D.over(image, texts), planId);

			int graphLeft = graph.graphLeftMarginForTest();
			int graphTop = graph.graphTopMarginForTest();
			int maxBottomSlack = Math.max(4, zoom / 50 + 3);
			int[] lastBottom = new int[boxes.size()];
			int[] widest = new int[boxes.size()];
			boolean[] seen = new boolean[boxes.size()];
			for (RecordingGraphics2D.Text t : texts) {
				if (!t.fromWorkerText) {
					continue;
				}
				int owner = -1;
				for (int i = 0; i < boxes.size(); i++) {
					Box b = boxes.get(i);
					if (graphLeft + b.left + marginLeft != t.x || graphTop + b.top > t.y) {
						continue;
					}
					if (owner < 0 || b.top > boxes.get(owner).top) {
						owner = i;
					}
				}
				if (owner < 0) {
					problems.add(fixture + " " + orientation + " zoom " + zoom + "%: worker text \"" + t.text
							+ "\" at " + t.x + "," + t.y + " is not inside any box column");
					continue;
				}
				Box b = boxes.get(owner);
				seen[owner] = true;
				int textRight = t.x + t.width;
				int textBottom = t.y + t.descent;
				lastBottom[owner] = Math.max(lastBottom[owner], textBottom);
				widest[owner] = Math.max(widest[owner], textRight);
				if (textRight > graphLeft + b.right) {
					problems.add(fixture + " " + orientation + " zoom " + zoom + "%: operator " + b.id + " text \"" + t.text
							+ "\" runs " + (textRight - (graphLeft + b.right)) + "px past the box's right edge");
				}
				if (textBottom > graphTop + b.bottom) {
					problems.add(fixture + " " + orientation + " zoom " + zoom + "%: operator " + b.id + " text \"" + t.text
							+ "\" runs " + (textBottom - (graphTop + b.bottom)) + "px below the box");
				}
			}
			for (int i = 0; i < boxes.size(); i++) {
				if (!seen[i]) {
					continue;
				}
				Box b = boxes.get(i);
				int slack = graphTop + b.bottom - lastBottom[i];
				if (slack > maxBottomSlack + marginBottom) {
					problems.add(fixture + " " + orientation + " zoom " + zoom + "%: operator " + b.id + " leaves " + slack
							+ "px under the last worker line (max " + (maxBottomSlack + marginBottom) + ")");
				}
			}
		}
		if (fixture.startsWith("gxd_genotype")) {
			assertTrue(workerBoxes > 0, "the gxd plan must have worker boxes to check");
		}
		assertTrue(problems.isEmpty(), "(" + workerBoxes + " worker boxes) "
				+ problems.size() + " problems:\n"
				+ String.join("\n", problems.subList(0, Math.min(25, problems.size()))));
	}
}
