package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTabbedPane;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;
import com.williammeitzen.peps.model.PlanOperatorSpan;

/** Selected operators resolve to a span in both text and JSON plans. */
class PlanOperatorSpanTest {

	private static PlanGraphPanel graph;
	private static int nextId = 920000;

	@BeforeAll
	static void database() throws Exception {
		Path dir = Files.createTempDirectory("peps-operator-span");
		System.setProperty("peps.data.dir", dir.toString());
		Database.init();
		graph = new PlanGraphPanel(new JTabbedPane());
	}

	@Test
	void textPlanHighlightsSecondSeqScan() throws Exception {
		String text = Files.readString(Path.of("src/test/resources/explain-text/04-hash-join-analyze.txt"),
				StandardCharsets.UTF_8);
		int planId = ingest(text);
		int operatorId = operatorId(planId, "Seq Scan", "t2");
		PlanOperatorSpan span = PlanOperatorSpan.find(text, operatorId);
		assertNotNull(span, "text span missing for Seq Scan on t2");
		String highlighted = text.substring(span.start, span.end);
		assertTrue(highlighted.contains("Seq Scan on t2"), highlighted);
		assertTrue(!highlighted.contains("Seq Scan on t1"), highlighted);
	}

	@Test
	void jsonPlanHighlightsHashNodeWithoutItsChild() throws Exception {
		String json = ""
				+ "[{\"Plan\":{"
				+ "\"Node Type\":\"Hash Join\","
				+ "\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"t1\"},"
				+ "{\"Node Type\":\"Hash\",\"Plans\":["
				+ "{\"Node Type\":\"Seq Scan\",\"Relation Name\":\"t2\"}"
				+ "]}"
				+ "]"
				+ "}}]";
		int planId = ingest(json);
		int hashId = operatorId(planId, "Hash", null);
		PlanOperatorSpan span = PlanOperatorSpan.find(json, hashId);
		assertNotNull(span, "json span missing for Hash");
		String highlighted = json.substring(span.start, span.end);
		assertTrue(highlighted.contains("\"Node Type\":\"Hash\""), highlighted);
		assertTrue(!highlighted.contains("\"Relation Name\":\"t2\""), highlighted);

		int scanId = operatorId(planId, "Seq Scan", "t2");
		PlanOperatorSpan scan = PlanOperatorSpan.find(json, scanId);
		assertNotNull(scan, "json span missing for Seq Scan t2");
		String scanText = json.substring(scan.start, scan.end);
		assertTrue(scanText.contains("\"Relation Name\":\"t2\""), scanText);
		assertTrue(!scanText.contains("\"Relation Name\":\"t1\""), scanText);
	}

	private static int ingest(String planText) throws Exception {
		String json = ExplainTextPlanConverter.resolveToJsonArrayString(planText);
		int planId = nextId++;
		Database.dml("insert into explain_plans (id_explain_plan, plan_name) values ("
				+ planId + ", 'span-" + planId + "');");
		graph.clearPlanData(planId);
		assertTrue(graph.buildPlanData(planId, json), "plan did not ingest");
		return planId;
	}

	private static int operatorId(int planId, String nodeType, String relation) {
		String sql = "select id_explain_plan_property as id from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + planId + "\n"
				+ "and node_type = '" + nodeType + "'\n";
		if (relation != null) {
			sql += "and relation_name = '" + relation + "'\n";
		}
		sql += "order by id_explain_plan_property limit 1";
		JsonArray rows = Database.rows(sql);
		assertTrue(rows != null && !rows.isEmpty(), "no operator " + nodeType + " " + relation);
		return ((JsonObject) rows.get(0)).getInteger("id").intValue();
	}
}
