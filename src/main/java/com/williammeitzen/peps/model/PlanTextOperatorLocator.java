package com.williammeitzen.peps.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the slice of EXPLAIN text or JSON that belongs to one diagram operator.
 * Nested {@code Plans} children are left out of a JSON node's span so selecting
 * a parent does not paint the whole subtree.
 */
public final class PlanTextOperatorLocator {

	private static final Pattern TEXT_ACTUAL_TOTAL = Pattern.compile(
			"\\(actual time=[0-9.]+\\.\\.([0-9.]+)");

	private PlanTextOperatorLocator() {
	}

	/** Identity of the selected operator, taken from the diagram's annotations. */
	public static final class Fingerprint {
		public final String nodeType;
		public final String relationName;
		public final String alias;
		public final String indexName;
		public final Double actualTotalTimeMs;

		public Fingerprint(String nodeType, String relationName, String alias, String indexName,
				Double actualTotalTimeMs) {
			this.nodeType = nodeType;
			this.relationName = relationName;
			this.alias = alias;
			this.indexName = indexName;
			this.actualTotalTimeMs = actualTotalTimeMs;
		}
	}

	/** Inclusive-exclusive character range, or null when the operator is not in {@code planText}. */
	public static int[] locate(String planText, Fingerprint fingerprint) {
		if (planText == null || planText.isBlank() || fingerprint == null
				|| fingerprint.nodeType == null || fingerprint.nodeType.isBlank()) {
			return null;
		}
		String trimmed = planText.stripLeading();
		List<Span> spans = trimmed.startsWith("{") || trimmed.startsWith("[")
				? jsonSpans(planText)
				: textSpans(planText);
		Span best = null;
		int bestScore = 0;
		for (Span span : spans) {
			int score = score(span, fingerprint);
			if (score > bestScore) {
				best = span;
				bestScore = score;
			}
		}
		if (best == null || best.end <= best.start) {
			return null;
		}
		return new int[] { best.start, best.end };
	}

	private static int score(Span span, Fingerprint fingerprint) {
		if (!fingerprint.nodeType.equalsIgnoreCase(span.nodeType)) {
			return 0;
		}
		int score = 10;
		score += nameScore(span.relationName, fingerprint.relationName);
		score += nameScore(span.alias, fingerprint.alias);
		score += nameScore(span.indexName, fingerprint.indexName);
		if (fingerprint.actualTotalTimeMs != null && span.actualTotalTimeMs != null) {
			double delta = Math.abs(fingerprint.actualTotalTimeMs.doubleValue() - span.actualTotalTimeMs.doubleValue());
			double scale = Math.max(1.0, Math.abs(fingerprint.actualTotalTimeMs.doubleValue()));
			if (delta <= 0.001 || delta / scale < 0.001) {
				score += 12;
			} else {
				score -= 6;
			}
		}
		return Math.max(score, 0);
	}

	/** Both empty is neutral. A present name that matches is a strong hit; a clash is a miss. */
	private static int nameScore(String inPlan, String wanted) {
		if (wanted == null || wanted.isBlank()) {
			return 0;
		}
		if (inPlan == null || inPlan.isBlank()) {
			return -2;
		}
		return wanted.equalsIgnoreCase(inPlan) ? 6 : -8;
	}

	private static List<Span> jsonSpans(String text) {
		List<Span> spans = new ArrayList<>();
		new JsonScan(text, spans).parseValue();
		return spans;
	}

	private static List<Span> textSpans(String text) {
		List<Span> spans = new ArrayList<>();
		String[] lines = text.split("\\R", -1);
		int[] lineStart = new int[lines.length];
		int cursor = 0;
		for (int i = 0; i < lines.length; i++) {
			lineStart[i] = cursor;
			cursor += lines[i].length();
			if (i + 1 < lines.length && cursor < text.length()) {
				if (text.charAt(cursor) == '\r') {
					cursor++;
				}
				if (cursor < text.length() && text.charAt(cursor) == '\n') {
					cursor++;
				}
			}
		}
		for (int i = 0; i < lines.length; i++) {
			if (!isTextOperatorHeader(lines[i])) {
				continue;
			}
			int endLine = i + 1;
			while (endLine < lines.length && !isTextOperatorHeader(lines[endLine])) {
				endLine++;
			}
			int start = lineStart[i];
			int end = endLine < lines.length ? lineStart[endLine] : text.length();
			String header = operatorBody(lines[i]);
			spans.add(new Span(start, end, leadingNodeType(header), relationAfterOn(header),
					aliasAfterRelation(header), indexAfterUsing(header), actualTotal(header)));
		}
		return spans;
	}

	private static boolean isTextOperatorHeader(String line) {
		String body = operatorBody(line);
		return body.contains("(cost=") || body.contains("(actual time=") || body.contains("(never executed");
	}

	private static String operatorBody(String line) {
		String body = line.stripLeading();
		if (body.startsWith("->")) {
			body = body.substring(2).stripLeading();
		}
		return body;
	}

	/** Node type is the leading words, before {@code using}, {@code on}, or {@code (}. */
	private static String leadingNodeType(String body) {
		int cut = body.length();
		for (String marker : new String[] { " using ", " on ", " (" }) {
			int at = indexOfIgnoreCase(body, marker);
			if (at >= 0 && at < cut) {
				cut = at;
			}
		}
		return body.substring(0, cut).trim();
	}

	private static String relationAfterOn(String body) {
		int on = indexOfIgnoreCase(body, " on ");
		if (on < 0) {
			return null;
		}
		String rest = body.substring(on + 4).stripLeading();
		String token = firstToken(rest);
		int dot = token.lastIndexOf('.');
		return dot >= 0 ? token.substring(dot + 1) : token;
	}

	private static String aliasAfterRelation(String body) {
		int on = indexOfIgnoreCase(body, " on ");
		if (on < 0) {
			return null;
		}
		String rest = body.substring(on + 4).stripLeading();
		int space = rest.indexOf(' ');
		if (space < 0) {
			return null;
		}
		String second = firstToken(rest.substring(space + 1));
		if (second.isEmpty() || second.startsWith("(")) {
			return null;
		}
		return second;
	}

	private static String indexAfterUsing(String body) {
		int using = indexOfIgnoreCase(body, " using ");
		if (using < 0) {
			return null;
		}
		return firstToken(body.substring(using + 7));
	}

	private static String firstToken(String text) {
		int end = 0;
		while (end < text.length()) {
			char c = text.charAt(end);
			if (Character.isWhitespace(c) || c == '(') {
				break;
			}
			end++;
		}
		return text.substring(0, end);
	}

	private static Double actualTotal(String header) {
		Matcher matcher = TEXT_ACTUAL_TOTAL.matcher(header);
		if (!matcher.find()) {
			return null;
		}
		try {
			return Double.valueOf(matcher.group(1));
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private static int indexOfIgnoreCase(String text, String needle) {
		return text.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
	}

	private static final class Span {
		final int start;
		final int end;
		final String nodeType;
		final String relationName;
		final String alias;
		final String indexName;
		final Double actualTotalTimeMs;

		Span(int start, int end, String nodeType, String relationName, String alias, String indexName,
				Double actualTotalTimeMs) {
			this.start = start;
			this.end = end;
			this.nodeType = nodeType;
			this.relationName = relationName;
			this.alias = alias;
			this.indexName = indexName;
			this.actualTotalTimeMs = actualTotalTimeMs;
		}
	}

	private static final class JsonScan {
		private final String text;
		private final List<Span> spans;
		private int i;

		JsonScan(String text, List<Span> spans) {
			this.text = text;
			this.spans = spans;
		}

		void parseValue() {
			skip();
			if (i >= text.length()) {
				return;
			}
			char c = text.charAt(i);
			if (c == '{') {
				parseObject();
			} else if (c == '[') {
				parseArray();
			} else if (c == '"') {
				readString();
			} else {
				skipLiteral();
			}
		}

		private void parseArray() {
			i++;
			skip();
			if (i < text.length() && text.charAt(i) == ']') {
				i++;
				return;
			}
			while (i < text.length()) {
				parseValue();
				skip();
				if (i < text.length() && text.charAt(i) == ',') {
					i++;
					continue;
				}
				if (i < text.length() && text.charAt(i) == ']') {
					i++;
				}
				return;
			}
		}

		private void parseObject() {
			int start = i;
			i++;
			String nodeType = null;
			String relation = null;
			String alias = null;
			String index = null;
			Double actual = null;
			int plansAt = -1;
			skip();
			if (i < text.length() && text.charAt(i) == '}') {
				i++;
				return;
			}
			while (i < text.length()) {
				skip();
				if (i >= text.length() || text.charAt(i) != '"') {
					break;
				}
				int keyAt = i;
				String key = readString();
				skip();
				if (i < text.length() && text.charAt(i) == ':') {
					i++;
				}
				skip();
				if ("Plans".equals(key) && i < text.length() && text.charAt(i) == '[') {
					plansAt = keyAt;
					parseArray();
				} else if ("Node Type".equals(key)) {
					nodeType = readStringValue();
				} else if ("Relation Name".equals(key)) {
					relation = readStringValue();
				} else if ("Alias".equals(key)) {
					alias = readStringValue();
				} else if ("Index Name".equals(key)) {
					index = readStringValue();
				} else if ("Actual Total Time".equals(key)) {
					actual = readNumberValue();
				} else {
					parseValue();
				}
				skip();
				if (i < text.length() && text.charAt(i) == ',') {
					i++;
					continue;
				}
				if (i < text.length() && text.charAt(i) == '}') {
					i++;
				}
				break;
			}
			if (nodeType != null) {
				int end = plansAt >= 0 ? plansAt : i;
				if (end <= start) {
					end = i;
				}
				spans.add(new Span(start, end, nodeType, relation, alias, index, actual));
			}
		}

		private String readStringValue() {
			skip();
			if (i >= text.length() || text.charAt(i) != '"') {
				parseValue();
				return null;
			}
			return readString();
		}

		private Double readNumberValue() {
			skip();
			if (i >= text.length()) {
				return null;
			}
			char c = text.charAt(i);
			if (c != '-' && !Character.isDigit(c)) {
				parseValue();
				return null;
			}
			int start = i;
			if (c == '-') {
				i++;
			}
			while (i < text.length()) {
				char n = text.charAt(i);
				if (Character.isDigit(n) || n == '.' || n == 'e' || n == 'E' || n == '+' || n == '-') {
					i++;
					continue;
				}
				break;
			}
			try {
				return Double.valueOf(text.substring(start, i));
			} catch (NumberFormatException ex) {
				return null;
			}
		}

		private String readString() {
			i++;
			StringBuilder out = new StringBuilder();
			while (i < text.length()) {
				char c = text.charAt(i++);
				if (c == '"') {
					return out.toString();
				}
				if (c == '\\' && i < text.length()) {
					char escaped = text.charAt(i++);
					switch (escaped) {
					case '"':
					case '\\':
					case '/':
						out.append(escaped);
						break;
					case 'n':
						out.append('\n');
						break;
					case 't':
						out.append('\t');
						break;
					case 'r':
						out.append('\r');
						break;
					default:
						out.append(escaped);
						break;
					}
				} else {
					out.append(c);
				}
			}
			return out.toString();
		}

		private void skipLiteral() {
			while (i < text.length()) {
				char c = text.charAt(i);
				if (c == ',' || c == '}' || c == ']' || Character.isWhitespace(c)) {
					return;
				}
				i++;
			}
		}

		private void skip() {
			while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
				i++;
			}
		}
	}
}
