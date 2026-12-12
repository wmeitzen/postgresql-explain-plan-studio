package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ComposeSqlPartsTest {

	@Test
	void joinsPreSqlPostWithBlankLines() {
		assertEquals(
				"set search_path = mgd, public;\n\nexplain select 1;\n\nrollback;",
				PlanSourcePanel.composeSqlParts(
						"set search_path = mgd, public;",
						"explain select 1;",
						"rollback;"));
	}

	@Test
	void skipsBlankParts() {
		assertEquals(
				"explain select 1;",
				PlanSourcePanel.composeSqlParts("  ", "explain select 1;", null));
	}
}
