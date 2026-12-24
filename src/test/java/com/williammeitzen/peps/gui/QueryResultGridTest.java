package com.williammeitzen.peps.gui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.lang.reflect.Method;

import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.TransferHandler;
import javax.swing.table.AbstractTableModel;

import org.junit.jupiter.api.Test;

class QueryResultGridTest {

	private static JTable sampleGrid() {
		String[] cols = { "", "id", "name", "note" };
		Object[][] rows = {
				{ 1, "1000", "AB1", null },
				{ 2, "1001", "O'Brien, Jr.", "a|b" },
				{ 3, "1002", "AK7", "ok" }
		};
		JTable table = new JTable(new AbstractTableModel() {
			@Override public int getRowCount() { return rows.length; }
			@Override public int getColumnCount() { return cols.length; }
			@Override public String getColumnName(int c) { return cols[c]; }
			@Override public Object getValueAt(int r, int c) { return rows[r][c]; }
		});
		QueryResultGrid.install(table);
		return table;
	}

	@Test
	void selectAllExcludesRowNumberGutterAndCtrlCCopiesTsvWithHeaders() throws Exception {
		JTable table = sampleGrid();
		QueryResultGrid.selectAllData(table);

		assertArrayEquals(new int[] { 0, 1, 2 }, table.getSelectedRows());
		assertArrayEquals(new int[] { 1, 2, 3 }, table.getSelectedColumns());

		String tsvWithHeaders = QueryResultGrid.formatTsv(table, true);
		assertEquals(
				"id\tname\tnote\n"
						+ "1000\tAB1\t\n"
						+ "1001\tO'Brien, Jr.\ta|b\n"
						+ "1002\tAK7\tok",
				tsvWithHeaders);

		// Verify TransferHandler (Ctrl+C) produces the exact same TSV-with-headers payload.
		TransferHandler th = table.getTransferHandler();
		assertNotNull(th);
		java.awt.datatransfer.Clipboard testClipboard = new java.awt.datatransfer.Clipboard("test");
		th.exportToClipboard(table, testClipboard, TransferHandler.COPY);
		assertEquals(tsvWithHeaders, testClipboard.getData(DataFlavor.stringFlavor));
	}

	@Test
	void rectangularCellSelectionCopiesOnlySelectedBlockAndHeaders() {
		JTable table = sampleGrid();
		table.setRowSelectionInterval(0, 1);
		table.setColumnSelectionInterval(1, 2);

		assertEquals(
				"id\tname\n"
						+ "1000\tAB1\n"
						+ "1001\tO'Brien, Jr.",
				QueryResultGrid.formatTsv(table, true));

		assertEquals(
				"1000\tAB1\n"
						+ "1001\tO'Brien, Jr.",
				QueryResultGrid.formatTsv(table, false));
	}

	@Test
	void rowAndColumnSelectionHelpersMatchExcelBehavior() {
		JTable table = sampleGrid();

		QueryResultGrid.selectRowData(table, 1, false, false);
		assertArrayEquals(new int[] { 1 }, table.getSelectedRows());
		assertArrayEquals(new int[] { 1, 2, 3 }, table.getSelectedColumns());

		QueryResultGrid.selectRowData(table, 2, true, false);
		assertArrayEquals(new int[] { 1, 2 }, table.getSelectedRows());

		QueryResultGrid.selectColumnData(table, 2, false, false);
		assertArrayEquals(new int[] { 0, 1, 2 }, table.getSelectedRows());
		assertArrayEquals(new int[] { 2 }, table.getSelectedColumns());

		QueryResultGrid.selectColumnData(table, 3, false, true);
		assertArrayEquals(new int[] { 2, 3 }, table.getSelectedColumns());
	}

	@Test
	void csvMarkdownSqlInsertAndColumnNamesFormatsWork() {
		JTable table = sampleGrid();
		table.setRowSelectionInterval(0, 1);
		table.setColumnSelectionInterval(1, 3);

		assertEquals(
				"id,name,note\n"
						+ "1000,AB1,\n"
						+ "1001,\"O'Brien, Jr.\",a|b",
				QueryResultGrid.formatCsv(table, true));

		assertEquals(
				"1000,AB1,\n"
						+ "1001,\"O'Brien, Jr.\",a|b",
				QueryResultGrid.formatCsv(table, false));

		assertEquals(
				"| id | name | note |\n"
						+ "| --- | --- | --- |\n"
						+ "| 1000 | AB1 |  |\n"
						+ "| 1001 | O'Brien, Jr. | a\\|b |",
				QueryResultGrid.formatMarkdown(table));

		assertEquals(
				"INSERT INTO results (id, name, note) VALUES ('1000', 'AB1', NULL);\n"
						+ "INSERT INTO results (id, name, note) VALUES ('1001', 'O''Brien, Jr.', 'a|b');",
				QueryResultGrid.formatSqlInsert(table));

		assertEquals("id, name, note", QueryResultGrid.formatColumnNames(table));
	}

	@Test
	void contextMenuIncludesAllCopyActionsAndKeyBindingsExist() {
		JTable table = sampleGrid();
		JPopupMenu menu = QueryResultGrid.buildContextMenu(table);
		assertTrue(menu.getComponentCount() >= 8);

		int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		assertEquals("peps.copyWithHeaders",
				table.getInputMap().get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, mask)));
		assertEquals("peps.copyValuesOnly",
				table.getInputMap().get(javax.swing.KeyStroke.getKeyStroke(
						java.awt.event.KeyEvent.VK_C, mask | java.awt.event.InputEvent.SHIFT_DOWN_MASK)));
		assertEquals("peps.selectAllData",
				table.getInputMap().get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_A, mask)));
	}

	@Test
	void anonymizedGridMatchesUnmaskedStructureWithoutLeakingRawData() {
		String[] cols = { "", "customer_name", "amount", "created_at", "state", "active", "notes" };
		Object[][] rows = {
				{ 1, "Alice Johnson", "48219.50", "2026-01-10", "TX", "true", null },
				{ 2, "Robert Smith", "91024.75", "2026-01-15", "CA", "false", "VIP client" }
		};
		com.williammeitzen.peps.model.ResultDataAnonymizer anon =
				new com.williammeitzen.peps.model.ResultDataAnonymizer(
						com.williammeitzen.peps.model.ResultDataAnonymizer.Options.defaults(), 12345L, 20);
		java.util.Map<String, String> sqlFwd = java.util.Map.of("customer_name", "col_1");

		javax.swing.table.AbstractTableModel unmaskedModel = new javax.swing.table.AbstractTableModel() {
			@Override public int getRowCount() { return rows.length; }
			@Override public int getColumnCount() { return cols.length; }
			@Override public String getColumnName(int c) { return cols[c]; }
			@Override public Object getValueAt(int r, int c) { return rows[r][c]; }
		};
		javax.swing.table.AbstractTableModel anonModel = new javax.swing.table.AbstractTableModel() {
			@Override public int getRowCount() { return rows.length; }
			@Override public int getColumnCount() { return cols.length; }
			@Override public String getColumnName(int c) { return c == 0 ? "" : anon.anonymizeHeader(cols[c], sqlFwd); }
			@Override public Object getValueAt(int r, int c) {
				if (c == 0) return rows[r][c];
				Object raw = rows[r][c];
				return anon.anonymizeValue(raw == null ? null : raw.toString());
			}
		};

		JTable unmasked = new JTable(unmaskedModel);
		JTable masked = new JTable(anonModel);
		QueryResultGrid.install(unmasked);
		QueryResultGrid.install(masked);
		QueryResultGrid.selectAllData(unmasked);
		QueryResultGrid.selectAllData(masked);

		String rawTsv = QueryResultGrid.formatTsv(unmasked, true);
		String maskedTsv = QueryResultGrid.formatTsv(masked, true);
		String maskedCsv = QueryResultGrid.formatCsv(masked, true);
		String maskedSql = QueryResultGrid.formatSqlInsert(masked);

		// Same row/column counts, but no sensitive headers or values leak.
		assertEquals(rawTsv.split("\n").length, maskedTsv.split("\n").length);
		for (String leaked : new String[] {
				"customer_name", "Alice Johnson", "Robert Smith", "48219.50", "91024.75",
				"2026-01-10", "2026-01-15", "VIP client" }) {
			assertTrue(!maskedTsv.contains(leaked), "TSV leaked: " + leaked);
			assertTrue(!maskedCsv.contains(leaked), "CSV leaked: " + leaked);
			assertTrue(!maskedSql.contains(leaked), "SQL INSERT leaked: " + leaked);
		}
		// Preserved items remain intact: SQL-mapped header, short strings, booleans, NULL, shifted dates.
		assertTrue(maskedTsv.startsWith("col_1\t"));
		assertTrue(maskedTsv.contains("\tTX\ttrue\t"));
		assertTrue(maskedTsv.contains("\tCA\tfalse\t"));
		assertTrue(maskedTsv.contains("\t2026-01-30\t"));
		assertTrue(maskedTsv.contains("\t2026-02-04\t"));
		assertTrue(maskedSql.contains("NULL"));
	}
}
