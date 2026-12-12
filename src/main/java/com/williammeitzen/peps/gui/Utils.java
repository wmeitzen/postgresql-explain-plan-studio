package com.williammeitzen.peps.gui;

import java.awt.Component;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.Reader;
import java.net.URL;
//import java.sql.Connection;
//import java.sql.DriverManager;
//import java.sql.ResultSet;
//import java.sql.ResultSetMetaData;
//import java.sql.SQLException;
//import java.sql.Statement;
import java.text.NumberFormat;
import java.util.Locale;
//import org.sqlite.SQLiteConfig;
//import org.sqlite.SQLiteOpenMode;

import javax.swing.AbstractAction;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;

//import org.json.simple.DeserializationException;
//import org.json.simple.JsonArray;
//import org.json.simple.JsonObject;
//import org.json.simple.Jsoner;

public class Utils {

	/**
	 * If {@code dialog} would appear outside the application window, center it on
	 * that window. Call after the dialog has its final size (pack / setSize).
	 *
	 * @param dialog dialog to place
	 * @param application main frame or any component inside it (may be null)
	 */
	public static void centerDialogOnAppIfOutside(Window dialog, Component application) {
		if (dialog == null) {
			return;
		}
		Window app = null;
		if (application instanceof Window) {
			app = (Window) application;
		} else if (application != null) {
			app = SwingUtilities.getWindowAncestor(application);
		}
		if (app == null) {
			app = dialog.getOwner();
		}
		if (app == null) {
			return;
		}
		if (dialog.getWidth() <= 0 || dialog.getHeight() <= 0) {
			dialog.pack();
		}
		Rectangle appBounds = app.getBounds();
		Rectangle dialogBounds = dialog.getBounds();
		// Outside (or unset size): center on the application window.
		if (dialogBounds.width <= 0 || dialogBounds.height <= 0
				|| !appBounds.intersects(dialogBounds)
				|| !appBounds.contains(dialogBounds)) {
			dialog.setLocationRelativeTo(app);
		}
	}

	/**
	 * On macOS the LAF binds paste/cut/copy to Cmd (Meta); Ctrl+V does nothing.
	 * Bind both Ctrl and Meta, use a TransferHandler that reads plain text from
	 * more clipboard flavors (pgAdmin / browsers often put HTML first), and add
	 * a right-click Cut/Copy/Paste/Find menu. Also installs {@link TextFindSupport}.
	 */
	public static void installCrossPlatformEditBindings(JTextComponent text) {
		if (text == null) {
			return;
		}
		text.setTransferHandler(new PlainTextTransferHandler());

		AbstractAction cutAction = new AbstractAction() {
			@Override
			public boolean isEnabled() {
				return text.isEditable() && text.isEnabled()
						&& text.getSelectedText() != null;
			}

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				cutPlainTextFrom(text);
			}
		};
		AbstractAction pasteAction = new AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				pastePlainTextInto(text);
			}
		};
		AbstractAction selectAllAction = new AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				text.selectAll();
			}
		};
		text.getActionMap().put("peps-cut-plain", cutAction);
		text.getActionMap().put("peps-paste-plain", pasteAction);
		text.getActionMap().put("peps-select-all", selectAllAction);

		KeyStroke[][] strokes = {
				{ KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK),
						KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.META_DOWN_MASK) },
				{ KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK),
						KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.META_DOWN_MASK) },
				{ KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK),
						KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.META_DOWN_MASK) },
				{ KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK),
						KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.META_DOWN_MASK) },
		};
		String[] actions = {
				"peps-cut-plain",
				DefaultEditorKit.copyAction,
				"peps-paste-plain",
				"peps-select-all",
		};
		javax.swing.InputMap focused = text.getInputMap(JComponent.WHEN_FOCUSED);
		for (int i = 0; i < actions.length; i++) {
			focused.put(strokes[i][0], actions[i]);
			focused.put(strokes[i][1], actions[i]);
		}

		JPopupMenu popup = new JPopupMenu();
		JMenuItem cut = new JMenuItem(cutAction);
		cut.setText("Cut");
		JMenuItem copy = new JMenuItem(new DefaultEditorKit.CopyAction());
		copy.setText("Copy");
		JMenuItem paste = new JMenuItem(pasteAction);
		paste.setText("Paste");
		JMenuItem selectAll = new JMenuItem(selectAllAction);
		selectAll.setText("Select All");
		popup.add(cut);
		popup.add(copy);
		popup.add(paste);
		popup.addSeparator();
		popup.add(selectAll);
		text.setComponentPopupMenu(popup);

		TextFindSupport.install(text);
	}

	/** Copy selection to the clipboard and delete it (editable fields only). */
	public static void cutPlainTextFrom(JTextComponent text) {
		if (text == null || !text.isEditable() || !text.isEnabled()) {
			return;
		}
		String selected = text.getSelectedText();
		if (selected == null || selected.isEmpty()) {
			return;
		}
		try {
			Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
			if (clipboard != null) {
				clipboard.setContents(new StringSelection(selected), null);
			}
		} catch (Exception ignored) {
			return;
		}
		text.replaceSelection("");
	}

	/** Insert clipboard text at the caret (or replace selection), preferring plain text flavors. */
	public static void pastePlainTextInto(JTextComponent text) {
		if (text == null || !text.isEditable() || !text.isEnabled()) {
			return;
		}
		String clip = readClipboardPlainText();
		if (clip == null) {
			return;
		}
		text.replaceSelection(clip);
	}

	public static String readClipboardPlainText() {
		try {
			Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
			if (clipboard == null) {
				return null;
			}
			return transferableToPlainText(clipboard.getContents(null));
		} catch (Exception ignored) {
			return null;
		}
	}

	static String transferableToPlainText(Transferable transferable) {
		if (transferable == null) {
			return null;
		}
		try {
			if (transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) {
				Object data = transferable.getTransferData(DataFlavor.stringFlavor);
				if (data != null) {
					return data.toString();
				}
			}
		} catch (Exception ignored) {
			// try other flavors
		}
		try {
			DataFlavor best = DataFlavor.selectBestTextFlavor(transferable.getTransferDataFlavors());
			if (best != null) {
				Reader reader = best.getReaderForText(transferable);
				StringBuilder sb = new StringBuilder();
				char[] buf = new char[8192];
				int n;
				while ((n = reader.read(buf)) >= 0) {
					sb.append(buf, 0, n);
				}
				reader.close();
				return sb.toString();
			}
		} catch (Exception ignored) {
			// fall through
		}
		return null;
	}

	/**
	 * Import plain text even when the clipboard leads with HTML (common on macOS
	 * from browsers / some DB tools). Export is selected text as a string.
	 */
	private static final class PlainTextTransferHandler extends TransferHandler {
		@Override
		public int getSourceActions(JComponent c) {
			return COPY_OR_MOVE;
		}

		@Override
		protected Transferable createTransferable(JComponent c) {
			if (!(c instanceof JTextComponent)) {
				return null;
			}
			String selected = ((JTextComponent) c).getSelectedText();
			return selected == null ? null : new StringSelection(selected);
		}

		@Override
		public boolean canImport(TransferSupport support) {
			if (support.isDataFlavorSupported(DataFlavor.stringFlavor)) {
				return true;
			}
			return DataFlavor.selectBestTextFlavor(support.getDataFlavors()) != null;
		}

		@Override
		public boolean importData(TransferSupport support) {
			if (!(support.getComponent() instanceof JTextComponent)) {
				return false;
			}
			String text = transferableToPlainText(support.getTransferable());
			if (text == null) {
				return false;
			}
			((JTextComponent) support.getComponent()).replaceSelection(text);
			return true;
		}

		/** Required for Cut / drag-MOVE: default TransferHandler would delete the selection. */
		@Override
		protected void exportDone(JComponent source, Transferable data, int action) {
			if (action == MOVE && source instanceof JTextComponent) {
				JTextComponent text = (JTextComponent) source;
				if (text.isEditable() && text.isEnabled()) {
					text.replaceSelection("");
				}
			}
		}
	}
	
	public enum LineThicknesses {
		ACTUAL_ROWS
		,ESTIMATED_ROWS
		,ACTUAL_DATA_MASS
		,ESTIMATED_DATA_MASS
		,ACTUAL_VS_ESTIMATED_ROWS_RATIO
		,ACTUAL_VS_ESTIMATED_MASS_RATIO
	}

	public enum PercentageBy {
		COST
		//,DISK_PLUS_RAM
		//,DISK
		//,RAM
		,EXCLUSIVE_TIME
		,TIME_DIFFERENCE
	}

	/**
	 * Plan Diagram operator arrangement: root edge / cross-axis packing.
	 * Operators stay upright; only grid placement and rootward arrows change.
	 */
	public enum PlanLayoutOrientation {
		LEFT_TOP("Left / Top"),
		LEFT_CENTER("Left / Center"),
		TOP_LEFT("Top / Left"),
		TOP_CENTER("Top / Center");

		private final String label;

		PlanLayoutOrientation(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}

		/** Root sits on the left; depth grows rightward. */
		public boolean isLeftRoot() {
			return this == LEFT_TOP || this == LEFT_CENTER;
		}

		/** Root sits on the top; depth grows downward. */
		public boolean isTopRoot() {
			return this == TOP_LEFT || this == TOP_CENTER;
		}

		/** Cross-axis packing is centered under each parent. */
		public boolean isCenterPacking() {
			return this == LEFT_CENTER || this == TOP_CENTER;
		}
	}
	
	public static String nullDoubleToEmptyString(Double dblValue) { 
		if (dblValue == null) {
			return "";
		} else {
			return Double.toString(dblValue);
		}
	}

	public static double nullDoubleToZero(Double dblValue) {
		if (dblValue == null) {
			return 0.0d;
		} else {
			return dblValue;
		}
	}

	public static double nullDoubleToZero(Object objValue) {
		Double parsed = nullObjectToNullDouble(objValue);
		return parsed == null ? 0.0d : parsed.doubleValue();
	}

	public static Double nullObjectToNullDouble(Object objValue) {
		if (objValue == null) {
			return null;
		}
		if (objValue instanceof Number) {
			double d = ((Number) objValue).doubleValue();
			return Double.isFinite(d) ? d : null;
		}
		String text = String.valueOf(objValue).trim();
		if (text.isEmpty() || text.equalsIgnoreCase("null")) {
			return null;
		}
		try {
			double d = Double.parseDouble(text);
			return Double.isFinite(d) ? d : null;
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	public static boolean objectToBoolean(Object objValue) {
		if (objValue == null) {
			return false;
		} else {
			return (boolean) (objValue.toString().equals("1"));
		}
	}

	public static String getFileExtension(String name) {
		int pointIndex = name.lastIndexOf(".");
		
		if (pointIndex == -1) {
			return null;
		}
		
		if (pointIndex == name.length() - 1) {
			return null;
		}
		
		return name.substring(pointIndex + 1, name.length());
	}
	
	public static String blocks_to_bytes(Double blocks) {
		if (blocks == null) {
			return null;
		}
		return bytes(blocks * 8192);
	}
	
	public static String blocks_to_bytes(Double blocks, int precision) {
		if (blocks == null) {
			return null;
		}
		return bytesWithSpace(blocks * 8192, precision);
	}
	

	/** Display ceiling for abbreviated magnitudes (rows, cost, bytes, …). */
	public static final double DISPLAY_COUNT_CAP = 999_000_000_000_000d; // 999 trillion

	static boolean exceedsDisplayCap(double value) {
		return !Double.isFinite(value) || Math.abs(value) > DISPLAY_COUNT_CAP;
	}

	public static String bytes(double bytes) {
		return formatBytes(bytes, false);
	}

	/**
	 * Like {@link #bytes(double)} with one extra fractional digit when abbreviated
	 * (kB/MB/…), matching {@link #unitsExtraPrecision(double)}.
	 */
	public static String bytesExtraPrecision(double bytes) {
		return formatBytes(bytes, true);
	}

	private static String formatBytes(double bytes, boolean extraPrecision) {
		if (exceedsDisplayCap(bytes)) {
			return ">999 TB";
		}
		int digits = 0;
		String[] dictionary = { " bytes", "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB" };
		int index = 0;
		for (index = 0; index < dictionary.length; index++) {
			if (bytes < 1000) {
				break;
			}
			bytes = bytes / 1024;
			//bytes = bytes / 1000; // this seems weird
		}
		if (index >= dictionary.length) {
			return ">999 TB";
		}
		if (index > 0) {
			if (extraPrecision) {
				digits = bytes <= 9.95 ? 2 : 1;
			} else if (bytes <= 9) {
				digits = 1;
			}
		}
		return String.format("%." + digits + "f", bytes) + "" + dictionary[index];
	}

	public static String kilobytes(double kilobytes) {
		if (exceedsDisplayCap(kilobytes)) {
			return ">999 TB";
		}
		int digits = 0;
		String[] dictionary = { "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB" };
        int index = 0;
        for (index = 0; index < dictionary.length; index++) {
            if (kilobytes < 1000) {
                break;
            }
            kilobytes = kilobytes / 1000; // this seems weird
        }
        if (index >= dictionary.length) {
        	return ">999 TB";
        }
        if (index > 0 && kilobytes <= 9) {
        	digits = 1;
        }
        return String.format("%." + digits + "f", kilobytes) + "" + dictionary[index];
	}

	public static String bytesWithSpace(double bytes, int precision) {
		if (exceedsDisplayCap(bytes)) {
			return ">999 TB";
		}
		String[] dictionary = { " bytes", "kB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB" };
        int index = 0;
        for (index = 0; index < dictionary.length; index++) {
            if (bytes < 1000) {
                break;
            }
            bytes = bytes / 1024;
            //bytes = bytes / 1000; // this seems weird
        }
        if (index >= dictionary.length) {
        	return ">999 TB";
        }
        return String.format("%." + precision + "f", bytes) + " " + dictionary[index];
	}

	public static String formatPGVersionNumber(String versionNumber) {
		String strPGVersionNumber;
		int intPGVersionInteger = 0;
		int intPGVersionMajorMantissa = 0;
		int intPGVersionMinorMantissa = 0;
		// if it's a two-dot version, e.g., 9.6.5, make it 9.0605 / 9.15.13 -> 9.1513
		// if it's a one-dot version, e.g., 10.1, make it 10.01 / 10.16 stays the same
		if (versionNumber.matches("\\d+\\.\\d+\\.\\d+") == true) {
			intPGVersionInteger = Integer.parseInt(versionNumber.replaceAll("(\\d+)\\..*", "$1"));
			intPGVersionMajorMantissa = Integer.parseInt(versionNumber.replaceAll("\\d+\\.(\\d+).*", "$1"));
			intPGVersionMinorMantissa = Integer.parseInt(versionNumber.replaceAll("\\d+\\.\\d+\\.(.*)", "$1"));
		} else if (versionNumber.matches("\\d+\\.\\d+") == true) {
			intPGVersionInteger = Integer.parseInt(versionNumber.replaceAll("(\\d+)\\..+", "$1"));
			intPGVersionMajorMantissa = Integer.parseInt(versionNumber.replaceAll("\\d+\\.(\\d+).*", "$1"));
		} else {
			intPGVersionInteger = Integer.parseInt(versionNumber);
		}
		strPGVersionNumber = Integer.toString(intPGVersionInteger) + ".";
		//+ Integer.toString(intPGVersionMajorMantissa);
		strPGVersionNumber += ("00" + Integer.toString(intPGVersionMajorMantissa)).substring(("00" + Integer.toString(intPGVersionMajorMantissa)).length()-2);
		strPGVersionNumber += ("00" + Integer.toString(intPGVersionMinorMantissa)).substring(("00" + Integer.toString(intPGVersionMinorMantissa)).length()-2);
		return strPGVersionNumber;
	}
	
	// need to fix this. 30998 rows returns 30k rows
	public static String units(double rows) {
		return formatUnits(rows, false);
	}

	/**
	 * Like {@link #units(double)} but with one extra fractional digit when the
	 * value is abbreviated (k/M/…), e.g. {@code 54.8k rows} instead of
	 * {@code 55k rows}. Plain row counts stay whole numbers.
	 */
	public static String unitsExtraPrecision(double rows) {
		return formatUnits(rows, true);
	}

	private static String formatUnits(double rows, boolean extraPrecision) {
		if (exceedsDisplayCap(rows)) {
			return ">999T rows";
		}
		int digits = 0;
		String[] dictionary = { " rows", "k rows", "M rows", "B rows", "Tr rows", "Quadr rows", "Quint rows", "Sext rows", "Oct rows", "Noni rows" };
		String strDictionary;
		int index = 0;
		for (index = 0; index < dictionary.length; index++) {
			if (rows < 1000) {
				break;
			}
			rows = rows / 1000;
		}
		if (index >= dictionary.length) {
			return ">999T rows";
		}
		strDictionary = dictionary[index];
		if (index == 0 && rows == 1) {
			strDictionary = " row";
		}
		if (index > 0) {
			if (extraPrecision) {
				digits = rows < 9.95 ? 2 : 1;
			} else if (rows < 9.9) {
				digits = 1;
			}
		}
		return String.format("%." + digits + "f", rows) + "" + strDictionary;
	}

	public static String formattedCost(double cost) {
		if (exceedsDisplayCap(cost)) {
			return ">999T";
		}
		int digits = 0;
		String[] dictionary = { "", "k", "M", "B", "Tr", "Quadr", "Quint", "Sext", "Oct", "Noni" };
		String strDictionary;
        int index = 0;
        for (index = 0; index < dictionary.length; index++) {
            if (cost < 1000) {
                break;
            }
            cost = cost / 1000;
        }
        if (index >= dictionary.length) {
        	return ">999T";
        }
        strDictionary = dictionary[index];
        if (index > 0 && cost < 9.9) {
        	digits = 1;
        } else if (index == 0 && cost != 0 && Math.abs(cost) < 1) {
			// Sub-1 EXPLAIN costs need significant figures so slider ticks (e.g. 0.015 vs 0.0225)
			// do not collapse to the same rounded label.
			digits = fractionDigitsForSignificantFigures(cost, 3);
        }
		String body = String.format(Locale.ROOT, "%." + digits + "f", cost);
		if (index == 0 && digits > 0) {
			body = stripTrailingFractionalZeros(body);
		}
        return body + strDictionary;
	}

	/** Enough fraction digits so rounding does not collapse a non-zero value to 0. */
	static int fractionDigitsForNonZero(double value, int minDigits, int maxDigits) {
		int digits = Math.max(0, minDigits);
		int max = Math.max(digits, maxDigits);
		while (digits < max) {
			String trial = String.format(Locale.ROOT, "%." + digits + "f", value);
			if (Double.parseDouble(trial) != 0.0) {
				return digits;
			}
			digits++;
		}
		return max;
	}

	/**
	 * Fraction digits needed so {@code sigFigs} significant figures survive for a sub-unit
	 * magnitude (e.g. 0.0225 with 3 sig figs → 4 fraction digits).
	 */
	static int fractionDigitsForSignificantFigures(double value, int sigFigs) {
		double abs = Math.abs(value);
		if (!(abs > 0) || !Double.isFinite(abs)) {
			return Math.max(0, sigFigs);
		}
		int order = (int) Math.floor(Math.log10(abs));
		return Math.min(6, Math.max(0, sigFigs - order - 1));
	}

	/**
	 * Fraction digits so ~0.5% steps of {@code fullScale} stay visible on labels/thumb.
	 * Used by the Cost Slider for tiny plan totals such as 0.03.
	 */
	static int fractionDigitsForScale(double fullScale) {
		double abs = Math.abs(fullScale);
		if (!(abs > 0) || !Double.isFinite(abs)) {
			return 2;
		}
		double quantum = abs / 200.0;
		int digits = 0;
		while (digits < 6 && quantum < 0.5 * Math.pow(10, -digits)) {
			digits++;
		}
		return Math.max(digits, fractionDigitsForSignificantFigures(abs, 3));
	}

	static String formatCostWithFractionDigits(double cost, int fractionDigits) {
		int digits = Math.max(0, Math.min(6, fractionDigits));
		String body = String.format(Locale.ROOT, "%." + digits + "f", cost);
		if (digits > 0) {
			body = stripTrailingFractionalZeros(body);
		}
		return body;
	}

	/**
	 * Cost Slider tick / end labels: tiny plan totals keep enough fraction digits to
	 * stay distinct; larger totals use compact k/M/… form with the fewest digits
	 * (e.g. {@code 676k}, {@code 1.4M}, {@code 2.7M}).
	 */
	static String formatCostSliderLabel(double cost, double fullScale) {
		if (fullScale > 0 && fullScale < 1) {
			return formatCostWithFractionDigits(cost, fractionDigitsForScale(fullScale));
		}
		return formattedCost(cost);
	}

	/**
	 * Quarter-mark labels for {@code fullScale}, each a distinct string when possible.
	 * Returns 25%, 50%, 75%, and 100% labels.
	 */
	static String[] formatCostSliderTickLabels(double fullScale) {
		double[] marks = {
				fullScale * 0.25,
				fullScale * 0.50,
				fullScale * 0.75,
				fullScale
		};
		String[] labels = new String[marks.length];
		for (int i = 0; i < marks.length; i++) {
			labels[i] = formatCostSliderLabel(marks[i], fullScale);
		}
		if (fullScale > 0 && fullScale < 1) {
			return labels;
		}
		// If abbreviation collapsed two marks, bump abbreviated fraction digits until distinct.
		for (int extraDigits = 1; extraDigits <= 3 && !allDistinct(labels); extraDigits++) {
			for (int i = 0; i < marks.length; i++) {
				labels[i] = formattedCostWithAbbrevFractionDigits(marks[i], extraDigits);
			}
		}
		return labels;
	}

	private static boolean allDistinct(String[] labels) {
		java.util.HashSet<String> seen = new java.util.HashSet<>();
		for (String label : labels) {
			if (!seen.add(label)) {
				return false;
			}
		}
		return true;
	}

	/** Like {@link #formattedCost(double)} but forces at least {@code abbrevFractionDigits} after k/M/…. */
	static String formattedCostWithAbbrevFractionDigits(double cost, int abbrevFractionDigits) {
		if (exceedsDisplayCap(cost)) {
			return ">999T";
		}
		int digits = Math.max(0, abbrevFractionDigits);
		String[] dictionary = { "", "k", "M", "B", "Tr", "Quadr", "Quint", "Sext", "Oct", "Noni" };
		int index = 0;
		double scaled = cost;
		for (index = 0; index < dictionary.length; index++) {
			if (scaled < 1000) {
				break;
			}
			scaled = scaled / 1000;
		}
		if (index >= dictionary.length) {
			return ">999T";
		}
		if (index == 0) {
			return formattedCost(cost);
		}
		String body = String.format(Locale.ROOT, "%." + digits + "f", scaled);
		body = stripTrailingFractionalZeros(body);
		return body + dictionary[index];
	}

	private static String stripTrailingFractionalZeros(String formatted) {
		if (formatted == null || formatted.indexOf('.') < 0) {
			return formatted;
		}
		return formatted.replaceAll("0+$", "").replaceAll("\\.$", "");
	}

	public static String roundValue(double value, int precision) {
	    NumberFormat nf = NumberFormat.getNumberInstance();
	    nf.setMaximumFractionDigits(precision);
	    String roundedValue = nf.format(value);
	    return (String) roundedValue;
	}
	
	public static double roundValueToDouble(double value) {
		double roundedValue = (double) Math.rint(value);
	    return roundedValue;
	}
	
	public static String roundValueRequirePrecision(double value, int precision) {
	    return String.format("%." + precision + "f", value);
	}
	
	public static String elapsed_time_ms(double milliseconds) {
		return elapsed_time_sec(milliseconds / 1000);
	}

	/**
	 * Like {@link #elapsed_time_ms(double)} with one extra fractional digit where
	 * the source timing supports it (ms / sec). Microseconds stay whole — Postgres
	 * EXPLAIN does not resolve below 1&nbsp;µs.
	 */
	public static String elapsed_time_ms_extraPrecision(double milliseconds) {
		return elapsed_time_sec_extraPrecision(milliseconds / 1000);
	}
	
	public static String elapsed_time_sec(double seconds) {
		return formatElapsedTimeSec(seconds, false);
	}

	public static String elapsed_time_sec_extraPrecision(double seconds) {
		return formatElapsedTimeSec(seconds, true);
	}

	private static String formatElapsedTimeSec(double seconds, boolean extraPrecision) {
		if (!Double.isFinite(seconds) || Math.abs(seconds) > 999d * 24d * 60d * 60d) {
			return seconds < 0 ? ">-999 days" : ">999 days";
		}
		String strElapsedTime;
		double fltOriginalSeconds = seconds;
		double fltAbsSeconds = Math.abs(seconds);
		double fltAbsOriginalSeconds = Math.abs(seconds);
		double minutesInSeconds = 60;
		double hoursInSeconds = minutesInSeconds * 60;
		double daysInSeconds = hoursInSeconds * 24;

		double elapsedDays = fltAbsOriginalSeconds / daysInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % daysInSeconds;
		
		double elapsedHours = fltAbsOriginalSeconds / hoursInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % hoursInSeconds;
		
		double elapsedMinutes = fltAbsOriginalSeconds / minutesInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % minutesInSeconds;
		
		double elapsedSeconds = fltAbsOriginalSeconds;
		
		if (fltAbsSeconds == 0) {
	    	strElapsedTime = "0 sec";
		} else if (fltAbsSeconds < 1 * Math.pow(10, -9)) {
		   	strElapsedTime = "<1 ns";
		} else if (fltAbsSeconds < 10 * Math.pow(10, -9)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +9), 1) + " ns";
		} else if (fltAbsSeconds <= 999.9 * Math.pow(10, -9)) { // can't compare to 1000 b/c of a weird rounding issue
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +9), 0) + " ns";
	    } else if (fltAbsSeconds < 10 * Math.pow(10, -6)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +6), 1) + " \u03bcs";
	    } else if (fltAbsSeconds < 1000 * Math.pow(10, -6)) {
			// Postgres EXPLAIN timing resolves to 1 µs — no extra fractional digit.
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +6), 0) + " \u03bcs";
	    } else if (fltAbsSeconds < 10 * Math.pow(10, -3)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +3), extraPrecision ? 2 : 1) + " ms";
	    } else if (fltAbsSeconds < 1000 * Math.pow(10, -3)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +3), extraPrecision ? 1 : 0) + " ms";
	    } else if (fltAbsSeconds < 10) {
	    	strElapsedTime = roundValue(fltAbsSeconds, extraPrecision ? 2 : 1) + " sec";
	    } else if (fltAbsSeconds < 60) {
	    	strElapsedTime = roundValue(fltAbsSeconds, extraPrecision ? 1 : 0) + " sec";
	    } else if (fltAbsSeconds < 30 *60) {
	    	strElapsedTime = (int) elapsedMinutes + " min " + roundValue(elapsedSeconds, extraPrecision ? 1 : 0) + " sec";
	    } else if (fltAbsSeconds < 60 *60) {
	    	strElapsedTime = roundValue(elapsedMinutes, extraPrecision ? 1 : 0) + " min";
	    } else if (fltAbsSeconds < 24 *60*60) {
	    	strElapsedTime = (int) elapsedHours + " hr " + roundValue(elapsedMinutes, extraPrecision ? 1 : 0) + " min";
	    } else if (fltAbsSeconds < 30 *24*60*60) {
	    	strElapsedTime = (int) elapsedDays + " days " + (int) elapsedHours + " hr " + roundValue(elapsedMinutes, 0) + " min";
	    } else {
	    	strElapsedTime = (int) elapsedDays + " days " + roundValue(elapsedHours, 0) + " hr";
	    }

		if (fltOriginalSeconds < 0)
			strElapsedTime = "-" + strElapsedTime;
		
		return strElapsedTime;
	}
	
	public static String elapsed_time_ms_one_decimal(double milliseconds) {
		return elapsed_time_sec_one_decimal(milliseconds / 1000);
	}
	
	public static String elapsed_time_sec_one_decimal(double seconds) {
		if (!Double.isFinite(seconds) || Math.abs(seconds) > 999d * 24d * 60d * 60d) {
			return seconds < 0 ? ">-999 days" : ">999 days";
		}
		String strElapsedTime;
		double fltOriginalSeconds = seconds;
		double fltAbsSeconds = Math.abs(seconds);
		double fltAbsOriginalSeconds = Math.abs(seconds);
		double minutesInSeconds = 60;
		double hoursInSeconds = minutesInSeconds * 60;
		double daysInSeconds = hoursInSeconds * 24;

		double elapsedDays = fltAbsOriginalSeconds / daysInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % daysInSeconds;
		
		double elapsedHours = fltAbsOriginalSeconds / hoursInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % hoursInSeconds;
		
		double elapsedMinutes = fltAbsOriginalSeconds / minutesInSeconds;
		fltAbsOriginalSeconds = fltAbsOriginalSeconds % minutesInSeconds;
		
		double elapsedSeconds = fltAbsOriginalSeconds;
		
		if (fltAbsSeconds == 0) {
	    	strElapsedTime = "0 sec";
		} else if (fltAbsSeconds < 1 * Math.pow(10, -9)) {
		   	strElapsedTime = "<1 ns";
		} else if (fltAbsSeconds < 10 * Math.pow(10, -9)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +9), 1) + " ns";
		} else if (fltAbsSeconds <= 999.9 * Math.pow(10, -9)) { // can't compare to 1000 b/c of a weird rounding issue
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +9), 0) + " ns";
	    } else if (fltAbsSeconds < 10 * Math.pow(10, -6)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +6), 1) + " \u03bcs";
	    } else if (fltAbsSeconds < 1000 * Math.pow(10, -6)) {
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +6), 1) + " \u03bcs";
	    //} else if (fltAbsSeconds < 10 * Math.pow(10, -3)) {
	    //	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +3), 1) + " ms";
	    } else if (fltAbsSeconds < 1000 * Math.pow(10, -3)) {
	    	//strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +3), 0) + " ms";
	    	strElapsedTime = roundValue(fltAbsSeconds * Math.pow(10, +3), 1) + " ms";
	    //} else if (fltAbsSeconds < 10) {
	    //	strElapsedTime = roundValue(fltAbsSeconds, 1) + " sec";
	    } else if (fltAbsSeconds < 60) {
	    	strElapsedTime = roundValue(fltAbsSeconds, 1) + " sec";
	    } else if (fltAbsSeconds < 30 *60) {
	    	strElapsedTime = (int) elapsedMinutes + " min " + roundValue(elapsedSeconds, 0) + " sec";
	    } else if (fltAbsSeconds < 60 *60) {
	    	strElapsedTime = roundValue(elapsedMinutes, 0) + " min";
	    } else if (fltAbsSeconds < 24 *60*60) {
	    	strElapsedTime = (int) elapsedHours + " hr " + roundValue(elapsedMinutes, 0) + " min";
	    } else if (fltAbsSeconds < 30 *24*60*60) {
	    	strElapsedTime = (int) elapsedDays + " days " + (int) elapsedHours + " hr " + roundValue(elapsedMinutes, 0) + " min";
	    } else {
	    	strElapsedTime = (int) elapsedDays + " days " + roundValue(elapsedHours, 0) + " hr";
	    }

		if (fltOriginalSeconds < 0)
				strElapsedTime = "-" + strElapsedTime;
		
		return strElapsedTime;
	}
	
	public static ImageIcon createIcon(String path) {

		URL url = System.class.getResource(path);
		
		if (url == null) {
			System.err.println("Unable to load image: " + path);
		}
		
		ImageIcon icon = new ImageIcon(url);
		
		return icon;
	}

	public static Font createFont(String path) {

		System.out.println("font path: " + path);
		//URL url = System.class.getResource(path);
		//URL url = System.class.getClassLoader().getResource(path);
		//URL url = Class.getClassLoader().getResource(path);
		//URL url = Class.class.getResource(path);
		
		//if (url == null) {
		//	System.err.println("Unable to load font: " + path);
		//}
		
		Font font = null;
		FileInputStream fisPath = null;
		try {
			fisPath = new FileInputStream(path);
		} catch (FileNotFoundException e1) {
			e1.printStackTrace();
		}

		if (fisPath == null) {
			System.err.println("font path not found: " + path);
		}
		try {
			//font = Font.createFont(Font.TRUETYPE_FONT, url.openStream());
			//font = Font.createFont(Font.TRUETYPE_FONT, Font.class.getResourceAsStream(path));
			//font = Font.createFont(Font.TRUETYPE_FONT, Font.class.getClassLoader().getResourceAsStream(path));
			font = Font.createFont(Font.TRUETYPE_FONT, new FileInputStream(path));
		} catch (FontFormatException e) {
			System.err.println("Bad format in font file: " + path);
			e.printStackTrace();
		} catch (IOException e) {
			System.err.println("Unable to read font file: " + path);
			e.printStackTrace();
		}
		
		return font;
	}

}
