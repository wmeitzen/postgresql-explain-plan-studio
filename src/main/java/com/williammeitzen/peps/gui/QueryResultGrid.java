package com.williammeitzen.peps.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Excel/SSMS-style selection and multi-format copy support for SQL result grids.
 * <p>
 * Column 0 is the synthetic row-number gutter and is always excluded from copied data.
 * Its header cell (top-left square) acts like Excel's Select All corner and opens the
 * copy menu on right-click. {@code Ctrl+C} (or {@code Cmd+C}) copies TSV <em>with
 * headers</em> by default.
 */
public final class QueryResultGrid {

	private static final String NULL_DISPLAY = "";

	private QueryResultGrid() {
	}

	/** Install Excel-like selection, corner-square actions, shortcuts, and copy menu on {@code table}. */
	public static void install(JTable table) {
		if (table == null) {
			return;
		}
		table.setCellSelectionEnabled(true);
		table.setRowSelectionAllowed(true);
		table.setColumnSelectionAllowed(true);
		table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		table.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);

		JTableHeader header = table.getTableHeader();
		if (header != null) {
			header.setReorderingAllowed(false);
			installCornerHeaderRenderer(table);
			installHeaderMouseBehavior(table, header);
		}
		installBodyMouseBehavior(table);
		installKeyBindingsAndTransferHandler(table);
	}

	/** Select all data cells (all rows, columns 1..N-1 — excluding the row-number gutter). */
	public static void selectAllData(JTable table) {
		if (table == null || table.getRowCount() == 0 || table.getColumnCount() <= 1) {
			return;
		}
		table.setRowSelectionInterval(0, table.getRowCount() - 1);
		table.setColumnSelectionInterval(1, table.getColumnCount() - 1);
	}

	/** Select an entire row's data cells (columns 1..N-1). */
	public static void selectRowData(JTable table, int row, boolean extend, boolean toggle) {
		if (table == null || row < 0 || row >= table.getRowCount() || table.getColumnCount() <= 1) {
			return;
		}
		table.setColumnSelectionInterval(1, table.getColumnCount() - 1);
		if (extend && table.getSelectionModel().getAnchorSelectionIndex() >= 0) {
			int anchor = clamp(table.getSelectionModel().getAnchorSelectionIndex(), 0, table.getRowCount() - 1);
			table.setRowSelectionInterval(anchor, row);
		} else if (toggle) {
			if (table.isRowSelected(row)) {
				table.removeRowSelectionInterval(row, row);
			} else {
				table.addRowSelectionInterval(row, row);
			}
		} else {
			table.setRowSelectionInterval(row, row);
		}
	}

	/** Select an entire data column (rows 0..R-1). */
	public static void selectColumnData(JTable table, int col, boolean extend, boolean toggle) {
		if (table == null || col <= 0 || col >= table.getColumnCount() || table.getRowCount() == 0) {
			return;
		}
		table.setRowSelectionInterval(0, table.getRowCount() - 1);
		ListSelectionModel colSel = table.getColumnModel().getSelectionModel();
		if (extend && colSel.getAnchorSelectionIndex() >= 1) {
			int anchor = clamp(colSel.getAnchorSelectionIndex(), 1, table.getColumnCount() - 1);
			table.setColumnSelectionInterval(anchor, col);
		} else if (toggle) {
			if (table.isColumnSelected(col)) {
				table.removeColumnSelectionInterval(col, col);
			} else {
				table.addColumnSelectionInterval(col, col);
			}
		} else {
			table.setColumnSelectionInterval(col, col);
		}
	}

	/** Copy formatted text to the system clipboard. */
	public static void copyToClipboard(String text) {
		if (text == null) {
			return;
		}
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
	}

	/** Format the current selection (or all data if nothing selected) as TSV. */
	public static String formatTsv(JTable table, boolean includeHeaders) {
		Selection sel = effectiveSelection(table);
		if (sel.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		if (includeHeaders) {
			for (int c = 0; c < sel.cols.length; c++) {
				if (c > 0) {
					sb.append('\t');
				}
				sb.append(sanitizeTsv(table.getColumnName(sel.cols[c])));
			}
			sb.append('\n');
		}
		for (int r = 0; r < sel.rows.length; r++) {
			if (r > 0) {
				sb.append('\n');
			}
			for (int c = 0; c < sel.cols.length; c++) {
				if (c > 0) {
					sb.append('\t');
				}
				Object val = table.getValueAt(sel.rows[r], sel.cols[c]);
				sb.append(val == null ? NULL_DISPLAY : sanitizeTsv(String.valueOf(val)));
			}
		}
		return sb.toString();
	}

	/** Format the current selection (or all data if nothing selected) as RFC-4180 CSV. */
	public static String formatCsv(JTable table, boolean includeHeaders) {
		Selection sel = effectiveSelection(table);
		if (sel.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		if (includeHeaders) {
			for (int c = 0; c < sel.cols.length; c++) {
				if (c > 0) {
					sb.append(',');
				}
				sb.append(escapeCsv(table.getColumnName(sel.cols[c])));
			}
			sb.append('\n');
		}
		for (int r = 0; r < sel.rows.length; r++) {
			if (r > 0) {
				sb.append('\n');
			}
			for (int c = 0; c < sel.cols.length; c++) {
				if (c > 0) {
					sb.append(',');
				}
				Object val = table.getValueAt(sel.rows[r], sel.cols[c]);
				sb.append(val == null ? NULL_DISPLAY : escapeCsv(String.valueOf(val)));
			}
		}
		return sb.toString();
	}

	/** Format the current selection (or all data if nothing selected) as a Markdown pipe table. */
	public static String formatMarkdown(JTable table) {
		Selection sel = effectiveSelection(table);
		if (sel.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		sb.append('|');
		for (int col : sel.cols) {
			sb.append(' ').append(escapeMarkdown(table.getColumnName(col))).append(" |");
		}
		sb.append("\n|");
		for (int i = 0; i < sel.cols.length; i++) {
			sb.append(" --- |");
		}
		for (int row : sel.rows) {
			sb.append("\n|");
			for (int col : sel.cols) {
				Object val = table.getValueAt(row, col);
				String cell = val == null ? NULL_DISPLAY : escapeMarkdown(String.valueOf(val));
				sb.append(' ').append(cell).append(" |");
			}
		}
		return sb.toString();
	}

	/** Format the current selection (or all data if nothing selected) as SQL INSERT statements. */
	public static String formatSqlInsert(JTable table) {
		Selection sel = effectiveSelection(table);
		if (sel.isEmpty()) {
			return "";
		}
		StringBuilder colList = new StringBuilder();
		for (int c = 0; c < sel.cols.length; c++) {
			if (c > 0) {
				colList.append(", ");
			}
			colList.append(quoteSqlIdentifier(table.getColumnName(sel.cols[c])));
		}
		StringBuilder sb = new StringBuilder();
		for (int r = 0; r < sel.rows.length; r++) {
			if (r > 0) {
				sb.append('\n');
			}
			sb.append("INSERT INTO results (").append(colList).append(") VALUES (");
			for (int c = 0; c < sel.cols.length; c++) {
				if (c > 0) {
					sb.append(", ");
				}
				Object val = table.getValueAt(sel.rows[r], sel.cols[c]);
				if (val == null) {
					sb.append("NULL");
				} else {
					sb.append('\'').append(String.valueOf(val).replace("'", "''")).append('\'');
				}
			}
			sb.append(");");
		}
		return sb.toString();
	}

	/** Format selected column names (or all data column names) as a comma-separated list. */
	public static String formatColumnNames(JTable table) {
		Selection sel = effectiveSelection(table);
		if (sel.cols.length == 0) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (int c = 0; c < sel.cols.length; c++) {
			if (c > 0) {
				sb.append(", ");
			}
			sb.append(table.getColumnName(sel.cols[c]));
		}
		return sb.toString();
	}

	private static void installCornerHeaderRenderer(JTable table) {
		if (table.getColumnCount() == 0) {
			return;
		}
		TableColumn gutterCol = table.getColumnModel().getColumn(0);
		TableCellRenderer base = table.getTableHeader().getDefaultRenderer();
		gutterCol.setHeaderRenderer((tbl, value, isSelected, hasFocus, row, column) -> {
			Component comp = base.getTableCellRendererComponent(tbl, "", isSelected, hasFocus, row, column);
			if (comp instanceof JComponent jc) {
				jc.setToolTipText("Select all (Ctrl+A); right-click for copy options");
			}
			return new CornerHeaderCell(comp, tbl);
		});
	}

	private static void installHeaderMouseBehavior(JTable table, JTableHeader header) {
		MouseAdapter adapter = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				int col = header.columnAtPoint(e.getPoint());
				if (col < 0) {
					return;
				}
				table.requestFocusInWindow();
				if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()) {
					handleHeaderRightClick(table, col);
					if (e.isPopupTrigger()) {
						showContextMenu(table, header, e.getX(), e.getY());
					}
					return;
				}
				if (SwingUtilities.isLeftMouseButton(e)) {
					if (col == 0) {
						selectAllData(table);
					} else {
						selectColumnData(table, col, e.isShiftDown(), isMenuShortcutDown(e));
					}
				}
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				if (e.isPopupTrigger()) {
					int col = header.columnAtPoint(e.getPoint());
					if (col >= 0) {
						handleHeaderRightClick(table, col);
					}
					showContextMenu(table, header, e.getX(), e.getY());
				}
			}
		};
		header.addMouseListener(adapter);
	}

	private static void handleHeaderRightClick(JTable table, int col) {
		if (col == 0) {
			if (!isAllDataSelected(table)) {
				selectAllData(table);
			}
		} else if (!isWholeColumnSelected(table, col)) {
			selectColumnData(table, col, false, false);
		}
	}

	private static void installBodyMouseBehavior(JTable table) {
		MouseAdapter adapter = new MouseAdapter() {
			private int rowDragAnchor = -1;

			@Override
			public void mousePressed(MouseEvent e) {
				Point pt = e.getPoint();
				int row = table.rowAtPoint(pt);
				int col = table.columnAtPoint(pt);
				if (row < 0 || col < 0) {
					return;
				}
				table.requestFocusInWindow();
				if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()) {
					if (col == 0) {
						if (!isWholeRowSelected(table, row)) {
							selectRowData(table, row, false, false);
						}
					} else if (!table.isCellSelected(row, col)) {
						table.setRowSelectionInterval(row, row);
						table.setColumnSelectionInterval(col, col);
					}
					if (e.isPopupTrigger()) {
						showContextMenu(table, table, e.getX(), e.getY());
					}
					return;
				}
				if (SwingUtilities.isLeftMouseButton(e) && col == 0) {
					rowDragAnchor = row;
					selectRowData(table, row, e.isShiftDown(), isMenuShortcutDown(e));
					e.consume();
				} else {
					rowDragAnchor = -1;
				}
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (rowDragAnchor >= 0 && SwingUtilities.isLeftMouseButton(e)) {
					int row = table.rowAtPoint(e.getPoint());
					if (row >= 0 && row < table.getRowCount() && table.getColumnCount() > 1) {
						table.setRowSelectionInterval(rowDragAnchor, row);
						table.setColumnSelectionInterval(1, table.getColumnCount() - 1);
						e.consume();
					}
				}
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				rowDragAnchor = -1;
				if (e.isPopupTrigger()) {
					showContextMenu(table, table, e.getX(), e.getY());
				}
			}
		};
		table.addMouseListener(adapter);
		table.addMouseMotionListener(adapter);
	}

	private static void installKeyBindingsAndTransferHandler(JTable table) {
		table.setTransferHandler(new TransferHandler() {
			private static final long serialVersionUID = 1L;

			@Override
			public int getSourceActions(JComponent c) {
				return COPY;
			}

			@Override
			protected Transferable createTransferable(JComponent c) {
				// Ctrl+C copies TSV WITH headers by default.
				return new StringSelection(formatTsv(table, true));
			}
		});

		int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		table.getInputMap(JComponent.WHEN_FOCUSED).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_C, menuMask), "peps.copyWithHeaders");
		table.getActionMap().put("peps.copyWithHeaders", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(ActionEvent e) {
				copyToClipboard(formatTsv(table, true));
			}
		});

		table.getInputMap(JComponent.WHEN_FOCUSED).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_C, menuMask | InputEvent.SHIFT_DOWN_MASK), "peps.copyValuesOnly");
		table.getActionMap().put("peps.copyValuesOnly", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(ActionEvent e) {
				copyToClipboard(formatTsv(table, false));
			}
		});

		table.getInputMap(JComponent.WHEN_FOCUSED).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_A, menuMask), "peps.selectAllData");
		table.getActionMap().put("peps.selectAllData", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(ActionEvent e) {
				selectAllData(table);
			}
		});
	}

	/** Build the copy/selection popup menu for {@code table}. */
	static JPopupMenu buildContextMenu(JTable table) {
		JPopupMenu menu = new JPopupMenu();

		JMenuItem selectAll = new JMenuItem("Select All");
		selectAll.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
		selectAll.addActionListener(e -> selectAllData(table));
		menu.add(selectAll);

		menu.addSeparator();

		JMenuItem copyWithHeaders = new JMenuItem("Copy with Headers (TSV)");
		copyWithHeaders.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
		copyWithHeaders.addActionListener(e -> copyToClipboard(formatTsv(table, true)));
		menu.add(copyWithHeaders);

		JMenuItem copyValuesOnly = new JMenuItem("Copy Values Only (TSV)");
		copyValuesOnly.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() | InputEvent.SHIFT_DOWN_MASK));
		copyValuesOnly.addActionListener(e -> copyToClipboard(formatTsv(table, false)));
		menu.add(copyValuesOnly);

		menu.addSeparator();

		JMenuItem copyCsvHeaders = new JMenuItem("Copy as CSV (with Headers)");
		copyCsvHeaders.addActionListener(e -> copyToClipboard(formatCsv(table, true)));
		menu.add(copyCsvHeaders);

		JMenuItem copyCsvValues = new JMenuItem("Copy as CSV (Values Only)");
		copyCsvValues.addActionListener(e -> copyToClipboard(formatCsv(table, false)));
		menu.add(copyCsvValues);

		JMenuItem copyMarkdown = new JMenuItem("Copy as Markdown Table");
		copyMarkdown.addActionListener(e -> copyToClipboard(formatMarkdown(table)));
		menu.add(copyMarkdown);

		JMenuItem copySqlInsert = new JMenuItem("Copy as SQL INSERT");
		copySqlInsert.addActionListener(e -> copyToClipboard(formatSqlInsert(table)));
		menu.add(copySqlInsert);

		menu.addSeparator();

		JMenuItem copyColumnNames = new JMenuItem("Copy Column Names");
		copyColumnNames.addActionListener(e -> copyToClipboard(formatColumnNames(table)));
		menu.add(copyColumnNames);

		return menu;
	}

	private static void showContextMenu(JTable table, Component invoker, int x, int y) {
		buildContextMenu(table).show(invoker, x, y);
	}

	private static boolean isAllDataSelected(JTable table) {
		if (table.getRowCount() == 0 || table.getColumnCount() <= 1) {
			return false;
		}
		if (table.getSelectedRowCount() != table.getRowCount()) {
			return false;
		}
		int dataCols = 0;
		for (int c : table.getSelectedColumns()) {
			if (c > 0) {
				dataCols++;
			}
		}
		return dataCols == table.getColumnCount() - 1;
	}

	private static boolean isWholeColumnSelected(JTable table, int col) {
		return col > 0 && table.isColumnSelected(col) && table.getSelectedRowCount() == table.getRowCount();
	}

	private static boolean isWholeRowSelected(JTable table, int row) {
		if (!table.isRowSelected(row) || table.getColumnCount() <= 1) {
			return false;
		}
		for (int c = 1; c < table.getColumnCount(); c++) {
			if (!table.isColumnSelected(c)) {
				return false;
			}
		}
		return true;
	}

	private static Selection effectiveSelection(JTable table) {
		if (table == null || table.getRowCount() == 0 || table.getColumnCount() <= 1) {
			return new Selection(new int[0], new int[0]);
		}
		int[] rows = table.getSelectedRows();
		int[] rawCols = table.getSelectedColumns();
		List<Integer> dataCols = new ArrayList<>();
		for (int c : rawCols) {
			if (c > 0 && c < table.getColumnCount()) {
				dataCols.add(c);
			}
		}
		// If nothing (or only the row-number gutter) is selected, default to all data.
		if (rows.length == 0 && dataCols.isEmpty()) {
			rows = allIndices(0, table.getRowCount());
			return new Selection(rows, allIndices(1, table.getColumnCount()));
		}
		if (rows.length == 0) {
			rows = allIndices(0, table.getRowCount());
		}
		if (dataCols.isEmpty()) {
			return new Selection(rows, allIndices(1, table.getColumnCount()));
		}
		int[] cols = new int[dataCols.size()];
		for (int i = 0; i < dataCols.size(); i++) {
			cols[i] = dataCols.get(i);
		}
		return new Selection(rows, cols);
	}

	private static int[] allIndices(int startInclusive, int endExclusive) {
		int len = Math.max(0, endExclusive - startInclusive);
		int[] out = new int[len];
		for (int i = 0; i < len; i++) {
			out[i] = startInclusive + i;
		}
		return out;
	}

	private static String sanitizeTsv(String s) {
		if (s == null) {
			return "";
		}
		return s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
	}

	private static String escapeCsv(String s) {
		if (s == null) {
			return "";
		}
		if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
			return "\"" + s.replace("\"", "\"\"") + "\"";
		}
		return s;
	}

	private static String escapeMarkdown(String s) {
		if (s == null) {
			return "";
		}
		return s.replace("|", "\\|").replace("\r\n", "<br>").replace("\n", "<br>").replace('\r', ' ');
	}

	private static String quoteSqlIdentifier(String name) {
		if (name == null || name.isEmpty()) {
			return "\"col\"";
		}
		if (name.matches("[a-z_][a-z0-9_]*")) {
			return name;
		}
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}

	private static boolean isMenuShortcutDown(MouseEvent e) {
		int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		return (e.getModifiersEx() & mask) != 0;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static final class Selection {
		final int[] rows;
		final int[] cols;

		Selection(int[] rows, int[] cols) {
			this.rows = rows;
			this.cols = cols;
		}

		boolean isEmpty() {
			return rows.length == 0 || cols.length == 0;
		}
	}

	/**
	 * Paints the Excel-style bottom-right triangle inside the top-left corner header cell
	 * so the user can immediately see it is clickable for Select All / copy menu.
	 */
	private static final class CornerHeaderCell extends JComponent {
		private static final long serialVersionUID = 1L;
		private final Component delegate;
		private final JTable table;

		CornerHeaderCell(Component delegate, JTable table) {
			this.delegate = delegate;
			this.table = table;
			setLayout(new java.awt.BorderLayout());
			if (delegate != null) {
				add(delegate, java.awt.BorderLayout.CENTER);
			}
		}

		@Override
		protected void paintChildren(Graphics g) {
			super.paintChildren(g);
			int w = getWidth();
			int h = getHeight();
			if (w < 10 || h < 10) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				Color fg = table != null && table.getTableHeader() != null
						? table.getTableHeader().getForeground()
						: Color.GRAY;
				Color tri = fg == null
						? new Color(140, 140, 140, 170)
						: new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 130);
				g2.setColor(tri);
				int size = Math.min(8, Math.min(w, h) - 6);
				int x2 = w - 3;
				int y2 = h - 3;
				Polygon p = new Polygon(
						new int[] { x2, x2, x2 - size },
						new int[] { y2 - size, y2, y2 },
						3);
				g2.fillPolygon(p);
			} finally {
				g2.dispose();
			}
		}
	}
}
