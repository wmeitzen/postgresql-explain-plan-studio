package com.williammeitzen.peps.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a SQL script into batches for PEPS Execute.
 * <p>
 * Default: semicolon batches, ignoring {@code ;} inside quotes, dollar-quotes,
 * {@code --} line comments, and block comments.
 * <p>
 * Override: if the script contains a line that is exactly {@code -- peps:batch}
 * or a line that is {@code go}/{@code GO} with no leading whitespace, the whole
 * script is split on those markers instead (semicolons are not batch boundaries).
 */
public final class SqlBatchSplitter {

	private static final Pattern PEPS_BATCH_LINE = Pattern.compile("(?m)^--\\s*peps:batch\\s*$");
	private static final Pattern GO_LINE = Pattern.compile("(?m)^[gG][oO]\\s*(?:--.*)?$");

	private SqlBatchSplitter() {
	}

	/**
	 * Split {@code script} into trimmed non-empty batches.
	 */
	public static List<String> split(String script) {
		if (script == null || script.isBlank()) {
			return List.of();
		}
		if (usesMarkerMode(script)) {
			return splitOnMarkers(script);
		}
		return splitOnSemicolons(script);
	}

	static boolean usesMarkerMode(String script) {
		return PEPS_BATCH_LINE.matcher(script).find() || GO_LINE.matcher(script).find();
	}

	private static List<String> splitOnMarkers(String script) {
		List<String> batches = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		String[] lines = script.split("\n", -1);
		for (String line : lines) {
			String withoutCr = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
			if (isPepsBatchLine(withoutCr) || isGoLine(withoutCr)) {
				addIfPresent(batches, current.toString());
				current.setLength(0);
				continue;
			}
			if (current.length() > 0) {
				current.append('\n');
			}
			current.append(line);
		}
		addIfPresent(batches, current.toString());
		return List.copyOf(batches);
	}

	private static boolean isPepsBatchLine(String line) {
		return PEPS_BATCH_LINE.matcher(line).matches();
	}

	private static boolean isGoLine(String line) {
		return GO_LINE.matcher(line).matches();
	}

	private static List<String> splitOnSemicolons(String script) {
		List<String> batches = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		int i = 0;
		final int n = script.length();
		while (i < n) {
			char c = script.charAt(i);
			if (c == '-' && i + 1 < n && script.charAt(i + 1) == '-') {
				int end = script.indexOf('\n', i);
				if (end < 0) {
					current.append(script, i, n);
					i = n;
				} else {
					current.append(script, i, end + 1);
					i = end + 1;
				}
				continue;
			}
			if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
				int end = script.indexOf("*/", i + 2);
				if (end < 0) {
					current.append(script, i, n);
					i = n;
				} else {
					current.append(script, i, end + 2);
					i = end + 2;
				}
				continue;
			}
			if (c == '\'') {
				int end = scanSqlString(script, i);
				current.append(script, i, end);
				i = end;
				continue;
			}
			if (c == '$') {
				int tagEnd = scanDollarTag(script, i);
				if (tagEnd > i) {
					String tag = script.substring(i, tagEnd);
					int close = script.indexOf(tag, tagEnd);
					if (close < 0) {
						current.append(script, i, n);
						i = n;
					} else {
						int after = close + tag.length();
						current.append(script, i, after);
						i = after;
					}
					continue;
				}
			}
			if (c == ';') {
				addIfPresent(batches, current.toString());
				current.setLength(0);
				i++;
				continue;
			}
			current.append(c);
			i++;
		}
		addIfPresent(batches, current.toString());
		return List.copyOf(batches);
	}

	/** Index after the closing quote of a {@code '...'} or {@code E'...'} string starting at {@code start}. */
	private static int scanSqlString(String script, int start) {
		int i = start + 1;
		final int n = script.length();
		// Optional E/U& prefix already consumed by caller only when start points at '.
		while (i < n) {
			char c = script.charAt(i);
			if (c == '\'') {
				if (i + 1 < n && script.charAt(i + 1) == '\'') {
					i += 2;
					continue;
				}
				return i + 1;
			}
			i++;
		}
		return n;
	}

	/**
	 * If {@code script} at {@code start} is {@code $tag$}, return index after the opening tag;
	 * otherwise return {@code start}.
	 */
	private static int scanDollarTag(String script, int start) {
		if (script.charAt(start) != '$') {
			return start;
		}
		int i = start + 1;
		final int n = script.length();
		while (i < n) {
			char c = script.charAt(i);
			if (c == '$') {
				return i + 1;
			}
			if (!(Character.isLetterOrDigit(c) || c == '_')) {
				return start;
			}
			i++;
		}
		return start;
	}

	private static void addIfPresent(List<String> batches, String piece) {
		if (piece == null) {
			return;
		}
		String trimmed = trimBatch(piece);
		if (!trimmed.isEmpty()) {
			batches.add(trimmed);
		}
	}

	/** Trim outer whitespace; keep internal newlines. */
	static String trimBatch(String piece) {
		int start = 0;
		int end = piece.length();
		while (start < end && Character.isWhitespace(piece.charAt(start))) {
			start++;
		}
		while (end > start && Character.isWhitespace(piece.charAt(end - 1))) {
			end--;
		}
		return piece.substring(start, end);
	}

	/**
	 * Batch text with leading line/block SQL comments and whitespace removed.
	 * Does not change what is sent to the server — labels and UI heuristics only.
	 */
	static String skipLeadingSqlComments(String batch) {
		if (batch == null || batch.isEmpty()) {
			return batch == null ? "" : batch;
		}
		int i = 0;
		final int n = batch.length();
		while (i < n) {
			char c = batch.charAt(i);
			if (Character.isWhitespace(c)) {
				i++;
				continue;
			}
			if (c == '-' && i + 1 < n && batch.charAt(i + 1) == '-') {
				int end = batch.indexOf('\n', i + 2);
				i = end < 0 ? n : end + 1;
				continue;
			}
			if (c == '/' && i + 1 < n && batch.charAt(i + 1) == '*') {
				int end = batch.indexOf("*/", i + 2);
				i = end < 0 ? n : end + 2;
				continue;
			}
			break;
		}
		return i == 0 ? batch : batch.substring(i);
	}

	/** Short label for a batch group header (starts at the first non-comment SQL). */
	public static String labelFor(int oneBasedIndex, String batch) {
		String significant = skipLeadingSqlComments(batch);
		String oneLine = significant.replace('\n', ' ').replace('\r', ' ').trim();
		if (oneLine.length() > 64) {
			oneLine = oneLine.substring(0, 61) + "…";
		}
		return oneBasedIndex + "  " + oneLine;
	}

	/** True when a batch looks like a plan-producing EXPLAIN (heuristic for UI only). */
	public static boolean looksLikeExplain(String batch) {
		if (batch == null || batch.isBlank()) {
			return false;
		}
		String significant = skipLeadingSqlComments(batch);
		Matcher m = Pattern.compile("(?is)^\\s*explain\\b").matcher(significant);
		return m.find();
	}

	/**
	 * Last EXPLAIN batch in {@code script}, or empty when none. Used by the Plan Diagram
	 * SQL dock so it mirrors the explained statement, not session/setup batches.
	 */
	public static String lastExplainBatch(String script) {
		if (script == null || script.isBlank()) {
			return "";
		}
		String found = "";
		for (String batch : split(script)) {
			if (looksLikeExplain(batch)) {
				found = batch;
			}
		}
		return found;
	}

	/** True for typical session/setup commands that should show status, not a grid. */
	public static boolean looksLikeStatusOnly(String batch) {
		if (batch == null || batch.isBlank()) {
			return false;
		}
		String head = skipLeadingSqlComments(batch).stripLeading().toLowerCase(Locale.ROOT);
		return head.startsWith("set ")
				|| head.startsWith("set\t")
				|| head.startsWith("begin")
				|| head.startsWith("commit")
				|| head.startsWith("rollback")
				|| head.startsWith("reset ")
				|| head.startsWith("show ");
	}
}
