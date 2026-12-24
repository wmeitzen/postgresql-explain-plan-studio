package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ResultDataAnonymizerTest {

	@Test
	void preservesCasePunctuationWhitespaceAndLengthByDefault() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 10);
		String raw = "John Doe, Jr. (555-1234)";
		String out = anon.anonymizeValue(raw);

		assertEquals(raw.length(), out.length());
		assertNotEquals(raw, out);
		// Determinism
		assertEquals(out, anon.anonymizeValue(raw));
		// Check case, punctuation, whitespace, and digit positions
		for (int i = 0; i < raw.length(); i++) {
			char r = raw.charAt(i);
			char o = out.charAt(i);
			if (Character.isUpperCase(r)) {
				assertTrue(Character.isUpperCase(o), "Expected uppercase at " + i);
			} else if (Character.isLowerCase(r)) {
				assertTrue(Character.isLowerCase(o), "Expected lowercase at " + i);
			} else if (Character.isDigit(r)) {
				assertTrue(Character.isDigit(o), "Expected digit at " + i);
			} else {
				assertEquals(r, o, "Expected punctuation/whitespace preserved at " + i);
			}
		}
	}

	@Test
	void preservesShortStringsUpToConfiguredLength() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 10);
		assertEquals("TX", anon.anonymizeValue("TX"));
		assertEquals("USD", anon.anonymizeValue("USD"));
		assertNotEquals("ABCD", anon.anonymizeValue("ABCD"));
	}

	@Test
	void preservesNumericLengthAndLeadingNonZeroDigit() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 10);
		String num = anon.anonymizeValue("48219");
		assertEquals(5, num.length());
		assertTrue(num.matches("[1-9]\\d{4}"), "Unexpected anonymized number: " + num);

		String dec = anon.anonymizeValue("-123.45");
		assertEquals(7, dec.length());
		assertTrue(dec.matches("-[1-9]\\d{2}\\.\\d{2}"), "Unexpected anonymized decimal: " + dec);
	}

	@Test
	void preservesNullsAndBooleansByDefaultAndMasksWhenDisabled() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 10);
		assertNull(anon.anonymizeValue(null));
		assertEquals("true", anon.anonymizeValue("true"));
		assertEquals("false", anon.anonymizeValue("false"));
		assertEquals("t", anon.anonymizeValue("t"));
		assertEquals("f", anon.anonymizeValue("f"));

		ResultDataAnonymizer.Options maskAll = new ResultDataAnonymizer.Options(
				true, true, true, true, 0, false, false, true, true);
		ResultDataAnonymizer strict = new ResultDataAnonymizer(maskAll, 42L, 10);
		assertEquals("null_val", strict.anonymizeValue(null));
		assertNotEquals("true", strict.anonymizeValue("true"));
	}

	@Test
	void shiftsDatesAndTimestampsByConsistentDayOffset() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 15);
		assertEquals("2026-01-16", anon.anonymizeValue("2026-01-01"));
		assertEquals("2026-01-20 14:35:12.123-06", anon.anonymizeValue("2026-01-05 14:35:12.123-06"));
		// Relative interval preserved (4 days apart)
		LocalDate d1 = LocalDate.parse(anon.anonymizeValue("2026-01-01"));
		LocalDate d2 = LocalDate.parse(anon.anonymizeValue("2026-01-05"));
		assertEquals(4, d2.toEpochDay() - d1.toEpochDay());
	}

	@Test
	void anonymizesHeadersUsingSqlForwardMapAndFallback() {
		ResultDataAnonymizer anon = new ResultDataAnonymizer(ResultDataAnonymizer.Options.defaults(), 42L, 10);
		Map<String, String> fwd = Map.of("customer_name", "col_a");
		assertEquals("col_a", anon.anonymizeHeader("customer_name", fwd));
		assertEquals("col_1", anon.anonymizeHeader("unmapped_col", fwd));
		assertEquals("col_1", anon.anonymizeHeader("unmapped_col", fwd));

		ResultDataAnonymizer.Options keepHeaders = new ResultDataAnonymizer.Options(
				true, true, true, true, 3, true, true, true, false);
		ResultDataAnonymizer unmaskedHeaders = new ResultDataAnonymizer(keepHeaders, 42L, 10);
		assertEquals("customer_name", unmaskedHeaders.anonymizeHeader("customer_name", fwd));
		assertEquals("unmapped_col", unmaskedHeaders.anonymizeHeader("unmapped_col", fwd));
	}
}
