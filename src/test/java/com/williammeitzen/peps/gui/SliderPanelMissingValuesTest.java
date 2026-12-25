package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JLabel;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;

/** Time and Cost tabs explain when the plan has no values for that metric. */
class SliderPanelMissingValuesTest {

	private static PlanGraphPanel graph;
	private static int nextId = 910000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-slider-missing-values");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void planWithoutTimesShowsMessageOnTimeTabOnly() throws Exception {
		ingestText("explain-text/01-seq-scan.txt");
		assertMessage(SliderPanel.SLIDER_TYPE_TIME, true);
		assertMessage(SliderPanel.SLIDER_TYPE_COST, false);
	}

	@Test
	void analyzePlanKeepsBothSliders() throws Exception {
		ingestText("explain-text/04-hash-join-analyze.txt");
		assertMessage(SliderPanel.SLIDER_TYPE_TIME, false);
		assertMessage(SliderPanel.SLIDER_TYPE_COST, false);
	}

	@Test
	void planWithoutCostsShowsMessageOnCostTab() throws Exception {
		String json = "[{\"Plan\":{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"t\",\"Plan Rows\":10,\"Plan Width\":4}}]";
		ingestJson(json);
		assertMessage(SliderPanel.SLIDER_TYPE_COST, true);
		assertMessage(SliderPanel.SLIDER_TYPE_TIME, true);
	}

	private static void ingestText(String fixture) throws Exception {
		String raw = Files.readString(Path.of("src/test/resources").resolve(fixture), StandardCharsets.UTF_8);
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(raw);
		assertTrue(json != null && json.contains("\"Plan\""), fixture + " did not resolve");
		ingestJson(json);
	}

	private static void ingestJson(String json) {
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'slider-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), "plan did not ingest");
		graph.layoutIngestedPlan(planId, PlanLayoutOrientation.LEFT_TOP);
	}

	private static void assertMessage(int sliderType, boolean expectMessage) throws Exception {
		boolean[] found = new boolean[2];
		SwingUtilities.invokeAndWait(() -> {
			SliderPanel panel = new SliderPanel(graph, Integer.valueOf(sliderType));
			panel.refreshComponents();
			found[0] = containsLabel(panel, SliderPanel.NO_METRIC_VALUES_MESSAGE);
			found[1] = containsSlider(panel);
		});
		if (expectMessage) {
			assertTrue(found[0], "expected missing-values message on slider type " + sliderType);
			assertFalse(found[1], "slider should be hidden when values are missing, type " + sliderType);
		} else {
			assertFalse(found[0], "missing-values message should not appear, type " + sliderType);
			assertTrue(found[1], "slider should be shown when values exist, type " + sliderType);
		}
	}

	private static boolean containsLabel(Container root, String text) {
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel label && text.equals(label.getText())) {
				return true;
			}
			if (child instanceof Container nested && containsLabel(nested, text)) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsSlider(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JSlider) {
				return true;
			}
			if (child instanceof Container nested && containsSlider(nested)) {
				return true;
			}
		}
		return false;
	}
}
