package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class UtilsFormattedCostTest {

	@Test
	void tinyCostsKeepVisibleFraction() {
		assertEquals("0.03", Utils.formattedCost(0.03));
		assertEquals("0.0075", Utils.formattedCost(0.0075));
		assertEquals("0.015", Utils.formattedCost(0.015));
		assertEquals("0.0225", Utils.formattedCost(0.0225));
		assertFalse(Utils.formattedCost(0.03).equals("0"));
	}

	@Test
	void sliderScaleDigitsDistinguishQuarterMarksForTinyTotal() {
		double total = 0.03;
		int digits = Utils.fractionDigitsForScale(total);
		String q1 = Utils.formatCostWithFractionDigits(total * 0.25, digits);
		String q2 = Utils.formatCostWithFractionDigits(total * 0.50, digits);
		String q3 = Utils.formatCostWithFractionDigits(total * 0.75, digits);
		String q4 = Utils.formatCostWithFractionDigits(total, digits);
		assertNotEquals(q1, q2);
		assertNotEquals(q2, q3);
		assertNotEquals(q3, q4);
		assertEquals("0.0075", q1);
		assertEquals("0.015", q2);
		assertEquals("0.0225", q3);
		assertEquals("0.03", q4);
	}

	@Test
	void wholeCostsStayCompact() {
		assertEquals("12", Utils.formattedCost(12));
		assertEquals("1.5k", Utils.formattedCost(1500));
	}
}
