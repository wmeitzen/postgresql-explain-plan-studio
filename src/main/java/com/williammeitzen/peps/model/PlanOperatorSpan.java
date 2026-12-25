package com.williammeitzen.peps.model;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;

import com.williammeitzen.peps.gui.PlanSourcePanel;

/**
 * Locates the selected diagram operator inside the JSON or text plan shown for that diagram.
 * Operator ids follow the same JSON walk and InitPlan id shifts used when the diagram is built.
 */
public final class PlanOperatorSpan {

	public final int start;
	public final int end;

	private PlanOperatorSpan(int start, int end) {
		this.start = start;
		this.end = end;
	}

	private static final Pattern NODE_ARROW = Pattern.compile("^(\\s*)(?:->\\s*)?(.*\\S)\\s*$");
	private static final Pattern QUERY_PLAN_HEADER = Pattern.compile("(?i)^\\s*QUERY PLAN\\s*$");
	private static final Pattern DASH_RULE = Pattern.compile("^\\s*-{5,}\\s*$");
	private static final Pattern ROW_COUNT_FOOTER = Pattern.compile("^\\s*\\(\\d+\\s+rows?\\)\\s*$",
			Pattern.CASE_INSENSITIVE);

	/** Span of {@code operatorId} in {@code displayPlan}, or null when it cannot be located. */
	public static PlanOperatorSpan find(String displayPlan, int operatorId) {
		if (displayPlan == null || displayPlan.isBlank() || operatorId < 0) {
			return null;
		}
		try {
			String json = PlanSourcePanel.resolvePlanFieldToJson(displayPlan);
			JsonArray root = (JsonArray) Jsoner.deserialize(json);
			IdentityHashMap<JsonObject, Integer> ids = new IdentityHashMap<>();
			replayIds(root, ids);
			Map<Integer, JsonObject> byAnnotationId = annotationIds(ids);
			JsonObject target = byAnnotationId.get(Integer.valueOf(operatorId));
			if (target == null) {
				return null;
			}
			List<Integer> path = pathTo(root, target);
			if (path == null) {
				return null;
			}
			PlanFormat format = ExplainTextPlanConverter.sniff(displayPlan);
			if (format == PlanFormat.JSON) {
				return jsonSpan(displayPlan, path, target);
			}
			if (format == PlanFormat.TEXT) {
				return textSpan(displayPlan, path);
			}
			return null;
		} catch (Exception ex) {
			return null;
		}
	}

	private static void replayIds(Object object, IdentityHashMap<JsonObject, Integer> ids) {
		Counter counter = new Counter();
		walk(object, ids, counter);
	}

	private static void walk(Object object, IdentityHashMap<JsonObject, Integer> ids, Counter counter) {
		if (object instanceof JsonObject jsonObject) {
			for (Object key : jsonObject.keySet()) {
				counter.value++;
				int id = counter.value;
				Object value = jsonObject.get((String) key);
				if (value instanceof JsonObject child) {
					if (child.get("Node Type") != null) {
						ids.put(child, Integer.valueOf(id));
					}
					walk(child, ids, counter);
				} else if (value instanceof JsonArray array) {
					walk(array, ids, counter);
				}
			}
		} else if (object instanceof JsonArray array) {
			for (int i = 0; i < array.size(); i++) {
				counter.value++;
				int id = counter.value;
				Object element = array.get(i);
				if (element instanceof JsonArray nested) {
					walk(nested, ids, counter);
					return;
				}
				if (element instanceof JsonObject child) {
					if (child.get("Node Type") != null) {
						ids.put(child, Integer.valueOf(id));
					}
					walk(child, ids, counter);
				} else {
					walk(element, ids, counter);
				}
			}
		}
	}

	/** Apply the InitPlan id shift that inserts synthetic With CTE operators. */
	private static Map<Integer, JsonObject> annotationIds(IdentityHashMap<JsonObject, Integer> ids) {
		java.util.HashMap<Integer, JsonObject> byId = new java.util.HashMap<>();
		List<JsonObject> initPlans = new ArrayList<>();
		for (Map.Entry<JsonObject, Integer> entry : ids.entrySet()) {
			byId.put(entry.getValue(), entry.getKey());
			Object relationship = entry.getKey().get("Parent Relationship");
			if (relationship != null && "InitPlan".equalsIgnoreCase(relationship.toString())) {
				initPlans.add(entry.getKey());
			}
		}
		initPlans.sort(Comparator.comparingInt((JsonObject node) -> ids.get(node).intValue()).reversed());
		for (JsonObject initPlan : initPlans) {
			int oldId = ids.get(initPlan).intValue();
			JsonObject occupant = byId.remove(Integer.valueOf(oldId));
			if (occupant != null) {
				byId.put(Integer.valueOf(oldId + 1), occupant);
				ids.put(occupant, Integer.valueOf(oldId + 1));
			}
			// With CTE is synthetic; highlight the InitPlan body it wraps.
			byId.put(Integer.valueOf(oldId), initPlan);
		}
		return byId;
	}

	private static List<Integer> pathTo(JsonArray root, JsonObject target) {
		for (int i = 0; i < root.size(); i++) {
			Object element = root.get(i);
			if (!(element instanceof JsonObject wrapper)) {
				continue;
			}
			Object plan = wrapper.get("Plan");
			if (plan instanceof JsonObject planObject) {
				List<Integer> path = new ArrayList<>();
				path.add(Integer.valueOf(i));
				if (planObject == target) {
					return path;
				}
				if (findChildPath(planObject, target, path)) {
					return path;
				}
			}
		}
		return null;
	}

	private static boolean findChildPath(JsonObject node, JsonObject target, List<Integer> path) {
		Object plans = node.get("Plans");
		if (!(plans instanceof JsonArray array)) {
			return false;
		}
		for (int i = 0; i < array.size(); i++) {
			Object child = array.get(i);
			if (!(child instanceof JsonObject childObject)) {
				continue;
			}
			path.add(Integer.valueOf(i));
			if (childObject == target || findChildPath(childObject, target, path)) {
				return true;
			}
			path.remove(path.size() - 1);
		}
		return false;
	}

	private static PlanOperatorSpan jsonSpan(String text, List<Integer> path, JsonObject target) {
		JsonScanner scanner = new JsonScanner(text);
		int[] span = scanner.spanForPath(path);
		if (span == null) {
			return null;
		}
		int end = span[1];
		if (target.get("Plans") != null) {
			int plansAt = scanner.indexOfKeyInObject(span[0], span[1], "Plans");
			if (plansAt > span[0]) {
				end = plansAt;
			}
		}
		return new PlanOperatorSpan(span[0], Math.max(span[0] + 1, end));
	}

	private static PlanOperatorSpan textSpan(String text, List<Integer> path) {
		List<TextNode> nodes = textNodes(text);
		if (nodes.isEmpty() || path.isEmpty()) {
			return null;
		}
		TextNode current = nodes.get(0);
		for (int p = 1; p < path.size(); p++) {
			int childIndex = path.get(p).intValue();
			if (childIndex < 0 || childIndex >= current.children.size()) {
				return null;
			}
			current = current.children.get(childIndex);
		}
		if (path.size() == 1 && path.get(0).intValue() != 0 && nodes.size() > 1) {
			// Multiple result sets are rare in the diagram dock; path[0] selects the wrapper.
		}
		return new PlanOperatorSpan(current.start, current.end);
	}

	private static List<TextNode> textNodes(String text) {
		List<TextNode> flat = new ArrayList<>();
		int offset = 0;
		while (offset <= text.length()) {
			int lineEnd = text.indexOf('\n', offset);
			if (lineEnd < 0) {
				lineEnd = text.length();
			}
			int contentEnd = lineEnd;
			if (contentEnd > offset && text.charAt(contentEnd - 1) == '\r') {
				contentEnd--;
			}
			String raw = text.substring(offset, contentEnd);
			boolean skip = raw.isBlank()
					|| QUERY_PLAN_HEADER.matcher(raw).matches()
					|| DASH_RULE.matcher(raw).matches()
					|| ROW_COUNT_FOOTER.matcher(raw).matches();
			if (!skip) {
				Matcher arrow = NODE_ARROW.matcher(raw);
				if (arrow.matches()) {
					String body = arrow.group(2);
					if (ExplainTextPlanConverter.isNodeHeader(body)) {
						boolean childMarker = raw.stripLeading().startsWith("->");
						int indent = childMarker ? raw.indexOf("->") : arrow.group(1).length();
						TextNode node = new TextNode();
						node.indent = indent;
						node.start = offset;
						node.end = lineEnd;
						if (!flat.isEmpty()) {
							flat.get(flat.size() - 1).end = offset;
						}
						flat.add(node);
					} else if (!flat.isEmpty()) {
						flat.get(flat.size() - 1).end = lineEnd;
					}
				}
			}
			if (lineEnd >= text.length()) {
				break;
			}
			offset = lineEnd + 1;
		}
		if (!flat.isEmpty()) {
			TextNode last = flat.get(flat.size() - 1);
			// Trailing planning/execution lines are not part of the last operator.
			last.end = trimTrailer(text, last.start, last.end);
		}
		return buildTextTree(flat);
	}

	private static int trimTrailer(String text, int start, int end) {
		int cursor = start;
		int kept = end;
		boolean first = true;
		while (cursor < end) {
			int lineEnd = text.indexOf('\n', cursor);
			if (lineEnd < 0 || lineEnd > end) {
				lineEnd = end;
			}
			String line = text.substring(cursor, lineEnd).stripLeading();
			if (!first && (line.startsWith("Planning Time:") || line.startsWith("Execution Time:")
					|| line.startsWith("Planning:") || line.equals("JIT:"))) {
				return cursor;
			}
			first = false;
			kept = lineEnd;
			cursor = lineEnd < text.length() && text.charAt(lineEnd) == '\n' ? lineEnd + 1 : end;
		}
		return kept;
	}

	private static List<TextNode> buildTextTree(List<TextNode> nodes) {
		if (nodes.isEmpty()) {
			return nodes;
		}
		List<TextNode> stack = new ArrayList<>();
		TextNode root = nodes.get(0);
		stack.add(root);
		for (int i = 1; i < nodes.size(); i++) {
			TextNode current = nodes.get(i);
			while (stack.size() > 1 && stack.get(stack.size() - 1).indent >= current.indent) {
				stack.remove(stack.size() - 1);
			}
			stack.get(stack.size() - 1).children.add(current);
			stack.add(current);
		}
		List<TextNode> roots = new ArrayList<>();
		roots.add(root);
		return roots;
	}

	private static final class Counter {
		int value = -1;
	}

	private static final class TextNode {
		int indent;
		int start;
		int end;
		final List<TextNode> children = new ArrayList<>();
	}

	/** Minimal JSON scanner that records object spans in source order. */
	private static final class JsonScanner {
		private final String text;
		private int index;

		JsonScanner(String text) {
			this.text = text;
		}

		int[] spanForPath(List<Integer> path) {
			index = 0;
			skipWs();
			if (index < text.length() && text.charAt(index) == '[') {
				return arrayPath(path, 0);
			}
			if (path.size() == 1 && path.get(0).intValue() == 0) {
				return objectPlanSpan();
			}
			return null;
		}

		private int[] arrayPath(List<Integer> path, int depth) {
			expect('[');
			int element = 0;
			skipWs();
			while (index < text.length() && text.charAt(index) != ']') {
				if (element == path.get(depth).intValue()) {
					if (depth == 0) {
						return objectPlanSpanFromWrapper(path);
					}
				}
				skipValue();
				element++;
				skipWs();
				if (index < text.length() && text.charAt(index) == ',') {
					index++;
					skipWs();
				}
			}
			return null;
		}

		private int[] objectPlanSpanFromWrapper(List<Integer> path) {
			expect('{');
			skipWs();
			while (index < text.length() && text.charAt(index) != '}') {
				String key = readString();
				skipWs();
				expect(':');
				skipWs();
				if ("Plan".equals(key)) {
					int[] node = objectSpan();
					if (path.size() == 1) {
						return node;
					}
					return descendPlans(node, path, 1);
				}
				skipValue();
				skipWs();
				if (index < text.length() && text.charAt(index) == ',') {
					index++;
					skipWs();
				}
			}
			return null;
		}

		private int[] objectPlanSpan() {
			int[] wrapper = objectSpan();
			// Bare object: locate Plan inside it.
			JsonScanner inner = new JsonScanner(text);
			inner.index = wrapper[0];
			return inner.objectPlanSpanFromWrapper(List.of(Integer.valueOf(0)));
		}

		private int[] descendPlans(int[] nodeSpan, List<Integer> path, int depth) {
			int plansKey = indexOfKeyInObject(nodeSpan[0], nodeSpan[1], "Plans");
			if (plansKey < 0) {
				return null;
			}
			index = plansKey;
			readString();
			skipWs();
			expect(':');
			skipWs();
			expect('[');
			int child = 0;
			skipWs();
			while (index < text.length() && text.charAt(index) != ']') {
				if (child == path.get(depth).intValue()) {
					int[] childSpan = objectSpan();
					if (depth == path.size() - 1) {
						return childSpan;
					}
					return descendPlans(childSpan, path, depth + 1);
				}
				skipValue();
				child++;
				skipWs();
				if (index < text.length() && text.charAt(index) == ',') {
					index++;
					skipWs();
				}
			}
			return null;
		}

		int indexOfKeyInObject(int objectStart, int objectEnd, String wanted) {
			int saved = index;
			index = objectStart;
			expect('{');
			skipWs();
			while (index < objectEnd && text.charAt(index) != '}') {
				int keyStart = index;
				String key = readString();
				skipWs();
				expect(':');
				skipWs();
				if (wanted.equals(key)) {
					index = saved;
					return keyStart;
				}
				skipValue();
				skipWs();
				if (index < text.length() && text.charAt(index) == ',') {
					index++;
					skipWs();
				}
			}
			index = saved;
			return -1;
		}

		private int[] objectSpan() {
			skipWs();
			int start = index;
			expect('{');
			int depth = 1;
			boolean inString = false;
			boolean escape = false;
			while (index < text.length() && depth > 0) {
				char c = text.charAt(index++);
				if (inString) {
					if (escape) {
						escape = false;
					} else if (c == '\\') {
						escape = true;
					} else if (c == '"') {
						inString = false;
					}
					continue;
				}
				if (c == '"') {
					inString = true;
				} else if (c == '{') {
					depth++;
				} else if (c == '}') {
					depth--;
				}
			}
			return new int[] { start, index };
		}

		private void skipValue() {
			skipWs();
			if (index >= text.length()) {
				return;
			}
			char c = text.charAt(index);
			if (c == '{') {
				objectSpan();
			} else if (c == '[') {
				index++;
				skipWs();
				while (index < text.length() && text.charAt(index) != ']') {
					skipValue();
					skipWs();
					if (index < text.length() && text.charAt(index) == ',') {
						index++;
						skipWs();
					}
				}
				if (index < text.length()) {
					index++;
				}
			} else if (c == '"') {
				readString();
			} else {
				while (index < text.length()) {
					char n = text.charAt(index);
					if (n == ',' || n == '}' || n == ']' || Character.isWhitespace(n)) {
						break;
					}
					index++;
				}
			}
		}

		private String readString() {
			expect('"');
			StringBuilder sb = new StringBuilder();
			boolean escape = false;
			while (index < text.length()) {
				char c = text.charAt(index++);
				if (escape) {
					sb.append(c);
					escape = false;
				} else if (c == '\\') {
					escape = true;
				} else if (c == '"') {
					break;
				} else {
					sb.append(c);
				}
			}
			return sb.toString();
		}

		private void expect(char c) {
			skipWs();
			if (index < text.length() && text.charAt(index) == c) {
				index++;
			}
		}

		private void skipWs() {
			while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
				index++;
			}
		}
	}
}
