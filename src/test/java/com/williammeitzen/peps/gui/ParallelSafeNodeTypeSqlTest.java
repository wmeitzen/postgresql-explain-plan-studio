package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import org.junit.jupiter.api.Test;

/**
 * Ancestor worker counts only flow from a Gather down through parallel-safe
 * operators. Text plans keep native node names, which must not act as blockers.
 */
class ParallelSafeNodeTypeSqlTest {

	private static final String CTE = "with cteParallelOperators as ("
			+ "  select 'Aggregate' as op_name"
			+ "  union select 'Append'"
			+ "  union select 'Hash'"
			+ "  union select 'Hash Join'"
			+ "  union select 'Index Scan'"
			+ "  union select 'Nested Loop'"
			+ "  union select 'Seq Scan'"
			+ "  union select 'Sort'"
			+ ")\n";

	@Test
	void textNativeParallelNamesAreParallelSafe() throws Exception {
		try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
			for (String nodeType : new String[] {
					"Seq Scan", "Parallel Seq Scan", "Parallel Index Scan", "Parallel Hash",
					"Parallel Hash Join", "Parallel Hash Anti Join", "Hash Left Join",
					"Nested Loop Left Join", "Merge Right Join", "HashAggregate",
					"Partial HashAggregate", "Finalize GroupAggregate", "Parallel Append", "Sort" }) {
				assertEquals(1, eval(c, nodeType), nodeType);
			}
			for (String nodeType : new String[] { "Limit", "Unique", "Result", "WindowAgg", "Merge Append" }) {
				assertEquals(0, eval(c, nodeType), nodeType);
			}
		}
	}

	private static int eval(Connection c, String nodeType) throws Exception {
		String sql = CTE + "select case when " + PlanGraphPanel.parallelSafeNodeTypeSql("node_type")
				+ " then 1 else 0 end from (select ? as node_type)";
		try (PreparedStatement ps = c.prepareStatement(sql)) {
			ps.setString(1, nodeType);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		}
	}
}
