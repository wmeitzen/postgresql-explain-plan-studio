package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/**
 * Same query (gxd_genotype_summary_view) captured as text and as json must yield the same
 * operator-tree shape. Uses stored plan fixtures, so no database connection is needed.
 */
class GxdTextJsonShapeParityTest {

	private static String resource(String name) throws Exception {
		try (InputStream in = GxdTextJsonShapeParityTest.class.getResourceAsStream("/" + name)) {
			if (in == null) {
				throw new IllegalStateException("Missing test resource " + name);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	void textAndJsonFingerprintsMatch() throws Exception {
		String textFp = PlanShapeFingerprint.fromPlanField(resource("gxd_genotype_summary_view_text_plan.txt"));
		String jsonFp = PlanShapeFingerprint.fromPlanField(resource("gxd_genotype_summary_view_json_plan.txt"));
		assertEquals(jsonFp, textFp);
	}
}
