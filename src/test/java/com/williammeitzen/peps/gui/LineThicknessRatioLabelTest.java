package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.LineThicknesses;
import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;

/** Ratio Line Thickness modes label each operator with actual:estimated. */
class LineThicknessRatioLabelTest {

	private static PlanGraphPanel graph;
	private static int nextId = 810000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-ratio-labels");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void ratioThicknessGrowsWithMismatch() {
		int equal = PlanGraphPanel.ratioLineThickness(2, 2, 13);
		int mild = PlanGraphPanel.ratioLineThickness(1, 125, 13);
		int severe = PlanGraphPanel.ratioLineThickness(1, 2058, 13);
		assertEquals(1, equal);
		assertTrue(mild > equal, "1:125 should be thicker than 1:1");
		assertTrue(severe > mild, "1:2058 should be thicker than 1:125");
	}

	@Test
	void diagramRatioTextMatchesExamples() {
		assertEquals("9:1", PlanGraphPanel.formatDiagramRatio(9, 1));
		assertEquals("1:5", PlanGraphPanel.formatDiagramRatio(1, 5));
		assertEquals("1:1", PlanGraphPanel.formatDiagramRatio(20, 20));
		assertEquals("∞", PlanGraphPanel.formatDiagramRatio(0, 0));
		assertEquals("∞", PlanGraphPanel.formatDiagramRatio(4, 0));
	}

	@Test
	void ratioLineThicknessShowsRatioBesideEachOperator() throws Exception {
		String json = "[{\"Plan\":{"
				+ "\"Node Type\":\"Append\",\"Plan Rows\":71,\"Plan Width\":8,"
				+ "\"Actual Rows\":39,\"Actual Loops\":1,\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"over\",\"Plan Rows\":1,"
				+ "\"Plan Width\":8,\"Actual Rows\":9,\"Actual Loops\":1},"
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"under\",\"Plan Rows\":50,"
				+ "\"Plan Width\":8,\"Actual Rows\":10,\"Actual Loops\":1},"
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"same\",\"Plan Rows\":20,"
				+ "\"Plan Width\":8,\"Actual Rows\":20,\"Actual Loops\":1},"
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"skipped\",\"Plan Rows\":5,"
				+ "\"Plan Width\":8,\"Actual Rows\":0,\"Actual Loops\":0}"
				+ "]}}]";
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'ratio-labels-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json));

		graph.setLineThicknessBy(LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO);
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
		assertEquals("9:1", arrowText(planId, "over"));
		assertEquals("1:5", arrowText(planId, "under"));
		assertEquals("1:1", arrowText(planId, "same"));
		assertEquals("Never executed", arrowText(planId, "skipped"));
		assertTrue(arrowWidth(planId, "over") > 0);
		assertEquals(1, arrowThickness(planId, "same"));
		assertTrue(arrowThickness(planId, "under") > arrowThickness(planId, "same"));
		assertTrue(arrowThickness(planId, "over") > arrowThickness(planId, "same"));

		graph.setLineThicknessBy(LineThicknesses.ACTUAL_VS_ESTIMATED_MASS_RATIO);
		graph.copyLineThicknessByForArrow(planId);
		// Mass is rows × Plan Width, so the same 9:1, 1:5, and 1:1 ratios remain.
		assertEquals("9:1", arrowText(planId, "over"));
		assertEquals("1:5", arrowText(planId, "under"));
		assertEquals("1:1", arrowText(planId, "same"));
	}

	private static String arrowText(int planId, String relation) {
		JsonObject row = Database.row(
				"select arrow_text from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and relation_name = '" + relation + "'");
		return row == null ? null : row.getString("arrow_text");
	}

	private static int arrowThickness(int planId, String relation) {
		JsonObject row = Database.row(
				"select arrow_line_thickness from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and relation_name = '" + relation + "'");
		Integer thickness = row == null ? null : row.getInteger("arrow_line_thickness");
		return thickness == null ? 0 : thickness.intValue();
	}

	private static int arrowWidth(int planId, String relation) {
		JsonObject row = Database.row(
				"select arrow_text_fontmetrics_width from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId
						+ " and relation_name = '" + relation + "'");
		Integer width = row == null ? null : row.getInteger("arrow_text_fontmetrics_width");
		return width == null ? 0 : width.intValue();
	}
}
