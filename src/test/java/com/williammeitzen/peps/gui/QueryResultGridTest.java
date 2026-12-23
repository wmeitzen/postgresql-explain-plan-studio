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
}
