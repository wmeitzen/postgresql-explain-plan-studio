package com.williammeitzen.peps.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;

/**
 * Detects plan-field format and converts classic Postgres {@code EXPLAIN} text output
 * into a JSON array shaped like {@code FORMAT JSON} so PEPS diagram generation can reuse
 * the existing JSON pipeline.
 */
public final class ExplainTextPlanConverter {

	private static final Pattern COST_ONLY = Pattern.compile(
			"\\(cost=([\\d.]+)\\.\\.([\\d.]+)(?:\\s+rows=([\\d.]+))?(?:\\s+width=(\\d+))?\\)");
	/** ANALYZE may emit fractional rows (e.g. {@code rows=962031.00}). */
	private static final Pattern ACTUAL = Pattern.compile(
			"\\(actual time=([\\d.]+)\\.\\.([\\d.]+)\\s+rows=([\\d.]+)\\s+loops=(\\d+)\\)");
	private static final Pattern ACTUAL_NEVER = Pattern.compile(
			"\\(actual rows=([\\d.]+)\\s+loops=(\\d+)\\)");
	/** Postgres text when a node did not run at all. */
	private static final Pattern NEVER_EXECUTED = Pattern.compile(
			"\\(never executed\\)", Pattern.CASE_INSENSITIVE);
	private static final Pattern BUFFERS = Pattern.compile(
			"^\\s*Buffers:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern WORKERS_PLANNED = Pattern.compile(
			"^\\s*Workers Planned:\\s*(\\d+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern WORKERS_LAUNCHED = Pattern.compile(
			"^\\s*Workers Launched:\\s*(\\d+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern WORKER_DETAIL_HEADER = Pattern.compile(
			"^\\s*Worker\\s+(\\d+):\\s*(.*)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern WORKER_ACTUAL = Pattern.compile(
			"(?i)^actual time=([\\d.]+)\\.\\.([\\d.]+)\\s+rows=([\\d.]+)\\s+loops=(\\d+)$");
	private static final Pattern WORKER_ACTUAL_NO_TIMING = Pattern.compile(
			"(?i)^actual rows=([\\d.]+)\\s+loops=(\\d+)$");
	private static final Pattern OUTPUT = Pattern.compile(
			"^\\s*Output:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern HASH_COND = Pattern.compile(
			"^\\s*Hash Cond:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern MERGE_COND = Pattern.compile(
			"^\\s*Merge Cond:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JOIN_FILTER = Pattern.compile(
			"^\\s*Join Filter:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ONE_TIME_FILTER = Pattern.compile(
			"^\\s*One-Time Filter:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern FILTER = Pattern.compile(
			"^\\s*Filter:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern INDEX_COND = Pattern.compile(
			"^\\s*Index Cond:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern RECHECK_COND = Pattern.compile(
			"^\\s*Recheck Cond:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern TID_COND = Pattern.compile(
			"^\\s*TID Cond:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	/** PG 18+ index descent count, e.g. {@code Index Searches: 3}. */
	private static final Pattern INDEX_SEARCHES = Pattern.compile(
			"^\\s*Index Searches:\\s*([\\d.]+)\\s*$", Pattern.CASE_INSENSITIVE);
	/**
	 * {@code I/O Timings: shared read=412.731, temp read=91.284 write=103.551}
	 * → Shared/Local/Temp I/O Read|Write Time (FORMAT JSON names).
	 */
	private static final Pattern IO_TIMINGS = Pattern.compile(
			"^\\s*I/O Timings:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern IO_TIMING_SCOPE = Pattern.compile(
			"(?i)(shared(?:/local)?|local|temp)\\s+((?:read|write)=[\\d.]+(?:\\s+(?:read|write)=[\\d.]+)*)");
	/**
	 * ModifyTable / Merge ANALYZE line, e.g.
	 * {@code Tuples: inserted=1 updated=2 deleted=1}.
	 */
	private static final Pattern TUPLES_LINE = Pattern.compile(
			"^\\s*Tuples:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern SORT_KEY = Pattern.compile(
			"^\\s*Sort Key:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern PRESORTED_KEY = Pattern.compile(
			"^\\s*Presorted Key:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	/**
	 * Text packs space into the Sort Method line, e.g.
	 * {@code Sort Method: external merge  Disk: 31120kB} or
	 * {@code Sort Method: quicksort  Memory: 25kB}. JSON keeps Method / Space Type / Used separate.
	 */
	private static final Pattern SORT_METHOD_LINE = Pattern.compile(
			"(?i)^\\s*Sort Method:\\s*(.+?)(?:\\s+(Memory|Disk):\\s*([\\d.]+)\\s*kB)?\\s*$");
	private static final Pattern GROUP_KEY = Pattern.compile(
			"^\\s*Group Key:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	/**
	 * Incremental Sort text line, e.g.
	 * {@code Full-sort Groups: 1  Sort Method: quicksort  Average Memory: 27kB  Peak Memory: 27kB}
	 */
	private static final Pattern SORT_GROUPS = Pattern.compile(
			"(?i)^\\s*(Full-sort Groups|Pre-sorted Groups):\\s*(\\d+)"
					+ "(?:\\s+Sort Method(?:s)?:\\s*(.+?)(?=\\s+Average Memory:|\\s+Peak Memory:|$))?"
					+ "(?:\\s+Average Memory:\\s*([\\d.]+)\\s*kB)?"
					+ "(?:\\s+Peak Memory:\\s*([\\d.]+)\\s*kB)?\\s*$");
	private static final Pattern INIT_PLAN = Pattern.compile(
			"^\\s*InitPlan\\s+(\\d+)\\s*\\((.+)\\)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern SUB_PLAN = Pattern.compile(
			"^\\s*SubPlan\\s+(\\d+)\\s*(?:\\((.+)\\))?\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern CTE_SCAN_NAME = Pattern.compile(
			"^\\s*CTE Name:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern INNER_UNIQUE = Pattern.compile(
			"^\\s*Inner Unique:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern OUTER_UNIQUE = Pattern.compile(
			"^\\s*Outer Unique:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern CACHE_KEY = Pattern.compile(
			"^\\s*Cache Key:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern CACHE_MODE = Pattern.compile(
			"^\\s*Cache Mode:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	/** Memoize: Hits: 1  Misses: 2  Evictions: 0  Overflows: 0  Memory Usage: 10kB */
	private static final Pattern MEMOIZE_STATS = Pattern.compile(
			"(?i)^\\s*Hits:\\s*(\\d+)\\s+Misses:\\s*(\\d+)\\s+Evictions:\\s*(\\d+)\\s+Overflows:\\s*(\\d+)"
					+ "(?:\\s+Memory Usage:\\s*([\\d.]+)\\s*kB)?\\s*$");
	private static final Pattern MEMORY_USAGE_KB = Pattern.compile(
			"^\\s*Memory Usage:\\s*([\\d.]+)\\s*kB\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern PEAK_MEMORY_USAGE = Pattern.compile(
			"^\\s*Peak Memory Usage:\\s*([\\d.]+)\\s*kB\\s*$", Pattern.CASE_INSENSITIVE);
	/**
	 * Materialize / tuplestore ANALYZE line (PostgreSQL 18+), e.g.
	 * {@code Storage: Memory  Maximum Storage: 17kB}.
	 */
	private static final Pattern STORAGE = Pattern.compile(
			"^\\s*Storage:\\s*(Memory|Disk)(?:\\s+Maximum Storage:\\s*([\\d.]+)\\s*kB)?\\s*$",
			Pattern.CASE_INSENSITIVE);
	/**
	 * Bitmap Heap Scan ANALYZE line, e.g.
	 * {@code Heap Blocks: exact=20484 lossy=84350} or {@code Heap Blocks: exact=1}.
	 * FORMAT JSON uses {@code Exact Heap Blocks} / {@code Lossy Heap Blocks}.
	 */
	private static final Pattern HEAP_BLOCKS = Pattern.compile(
			"(?i)^\\s*Heap Blocks:(?:\\s*exact\\s*=\\s*(\\d+))?(?:\\s*lossy\\s*=\\s*(\\d+))?\\s*$");
	private static final Pattern HEAP_FETCHES = Pattern.compile(
			"^\\s*Heap Fetches:\\s*([\\d.]+)\\s*$", Pattern.CASE_INSENSITIVE);
	/**
	 * Hash node ANALYZE line, e.g.
	 * {@code Buckets: 1024  Batches: 1  Memory Usage: 9kB}.
	 */
	private static final Pattern HASH_BUCKETS_BATCHES = Pattern.compile(
			"^\\s*Buckets:\\s*(\\d+)\\s+Batches:\\s*(\\d+)(?:\\s+Memory Usage:\\s*([\\d.]+)\\s*kB)?\\s*$",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern ROWS_REMOVED_BY_FILTER = Pattern.compile(
			"^\\s*Rows Removed by Filter:\\s*([\\d.]+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ROWS_REMOVED_BY_JOIN_FILTER = Pattern.compile(
			"^\\s*Rows Removed by Join Filter:\\s*([\\d.]+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ROWS_REMOVED_BY_INDEX_RECHECK = Pattern.compile(
			"^\\s*Rows Removed by Index Recheck:\\s*([\\d.]+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern SAMPLING = Pattern.compile(
			"^\\s*Sampling:\\s*(\\S+)\\s*(.*)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern REPEATABLE = Pattern.compile(
			"(?i)REPEATABLE\\s*\\(\\s*'?([\\d.]+)'?(?:::[^)]*)?\\s*\\)");
	/** Strip Postgres casts including quoted types: {@code ::"char"}, {@code ::double precision}. */
	private static final Pattern PG_TYPE_CAST = Pattern.compile(
			"::(?:\"[^\"]+\"|[A-Za-z_][\\w]*(?:\\s+[A-Za-z_][\\w]*)*)(?:\\[\\])?");
	private static final Pattern RELATION = Pattern.compile(
			"^(?<type>.+?)\\s+on\\s+(?:(?:ONLY)\\s+)?(?<rel>(?:\"[^\"]+\"|[\\w.]+))(?:\\s+(?<alias>\"[^\"]+\"|[\\w]+))?\\s*$",
			Pattern.CASE_INSENSITIVE);
	/**
	 * Text EXPLAIN may omit the index name: {@code Bitmap Index Scan on (cost=…)}.
	 * Optional {@code on [index]} — dangling {@code on} must not become part of Node Type.
	 */
	private static final Pattern BITMAP_INDEX_SCAN = Pattern.compile(
			"(?i)^Bitmap Index Scan(?:\\s+on(?:\\s+(?:ONLY\\s+)?(?<index>\"[^\"]+\"|[\\w.]+))?)?\\s*$");
	/** Trailing {@code on} with no relation/index after costs were stripped. */
	private static final Pattern DANGLING_ON = Pattern.compile(
			"(?i)^(.+?)\\s+on\\s*$");
	private static final Pattern USING_INDEX = Pattern.compile(
			"^(?<type>.+?)\\s+using\\s+(?<index>\"[^\"]+\"|[\\w.]+)\\s+on\\s+(?<rel>(?:\"[^\"]+\"|[\\w.]+))(?:\\s+(?<alias>\"[^\"]+\"|[\\w]+))?\\s*$",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern NODE_ARROW = Pattern.compile("^(\\s*)(?:->\\s*)?(.*\\S)\\s*$");
	private static final Pattern QUERY_PLAN_HEADER = Pattern.compile("(?i)^\\s*QUERY PLAN\\s*$");
	private static final Pattern DASH_RULE = Pattern.compile("^\\s*-{5,}\\s*$");
	private static final Pattern ROW_COUNT_FOOTER = Pattern.compile("^\\s*\\(\\d+\\s+rows?\\)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern PLANNING_TIME = Pattern.compile(
			"^\\s*Planning(?:\\s+Time)?:\\s*([\\d.]+)\\s*ms\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern EXECUTION_TIME = Pattern.compile(
			"^\\s*Execution(?:\\s+Time)?:\\s*([\\d.]+)\\s*ms\\s*$", Pattern.CASE_INSENSITIVE);
	/** Pre-9.4 ANALYZE trailer; same duration as Execution Time. */
	private static final Pattern TOTAL_RUNTIME = Pattern.compile(
			"^\\s*Total\\s+runtime:\\s*([\\d.]+)\\s*ms\\s*$", Pattern.CASE_INSENSITIVE);
	/** Trailer section headers after the operator tree (FORMAT TEXT). */
	private static final Pattern PLANNING_SECTION = Pattern.compile(
			"^\\s*Planning:\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JIT_SECTION = Pattern.compile(
			"^\\s*JIT:\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JIT_FUNCTIONS = Pattern.compile(
			"^\\s*Functions:\\s*(\\d+)\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JIT_OPTIONS = Pattern.compile(
			"^\\s*Options:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JIT_TIMING = Pattern.compile(
			"^\\s*Timing:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
	private static final Pattern JIT_OPTION_PAIR = Pattern.compile(
			"(?i)^(\\w+)\\s+(true|false|on|off)$");
	/** {@code Generation 8.412 ms} or {@code Generation 2.450 ms (Deform 1.057 ms)}. */
	private static final Pattern JIT_TIMING_PAIR = Pattern.compile(
			"(?i)^(\\w+)\\s+([\\d.]+)\\s*ms(?:\\s*\\(\\s*(\\w+)\\s+([\\d.]+)\\s*ms\\s*\\))?$");
	private static final Pattern TEXT_HINT = Pattern.compile(
			"(?i)(->\\s+|\\(cost=|Seq Scan|Index Scan|Index Only Scan|Bitmap|Nested Loop|Hash Join|Merge Join|Sort|Limit|Append|Gather|Materialize|CTE Scan|Subquery Scan|Result|Function Scan|Values Scan|ModifyTable|Insert|Update|Delete|ProjectSet|WindowAgg|Aggregate|HashAggregate|GroupAggregate|Unique|SetOp|LockRows|WorkTable Scan|Recursive Union)");

	private enum TrailerSection {
		NONE,
		PLANNING,
		JIT
	}

	private ExplainTextPlanConverter() {
	}

	public static PlanFormat sniff(String planText) {
		if (planText == null) {
			return PlanFormat.EMPTY;
		}
		String trimmed = planText.trim();
		if (trimmed.isEmpty()) {
			return PlanFormat.EMPTY;
		}
		if (looksLikeJson(trimmed)) {
			return PlanFormat.JSON;
		}
		if (looksLikeTextPlan(trimmed)) {
			return PlanFormat.TEXT;
		}
		return PlanFormat.UNKNOWN;
	}

	/**
	 * Fast structural check only — do not full-parse JSON here.
	 * Plan-field DocumentListeners call {@link #sniff} on every edit; deserializing a
	 * multi‑MB EXPLAIN on the EDT makes paste appear to hang or fail (seen on macOS).
	 * Full parse happens when building the diagram via {@link #resolveToJsonArrayString}.
	 */
	public static boolean looksLikeJson(String trimmed) {
		if (trimmed == null || trimmed.isEmpty()) {
			return false;
		}
		char c = trimmed.charAt(0);
		if (c == '{' || c == '[') {
			return true;
		}
		// psql wrappers / leading noise before the JSON payload
		String normalized = normalizePsqlWrappers(trimmed);
		if (normalized == null || normalized.isBlank()) {
			return false;
		}
		char n = normalized.trim().charAt(0);
		return n == '{' || n == '[';
	}

	public static boolean looksLikeTextPlan(String text) {
		if (text == null || text.isBlank()) {
			return false;
		}
		if (looksLikeJson(text.trim())) {
			return false;
		}
		return TEXT_HINT.matcher(text).find();
	}

	/**
	 * Resolve plan-field content to a JSON array string suitable for PEPS diagram generation.
	 * JSON content is normalized; text content is converted. Returns null if unusable.
	 */
	public static String resolveToJsonArrayString(String planText) throws ExplainTextPlanConvertException {
		PlanFormat format = sniff(planText);
		if (format == PlanFormat.EMPTY || format == PlanFormat.UNKNOWN) {
			return null;
		}
		if (format == PlanFormat.JSON) {
			String normalized = normalizePsqlWrappers(planText).trim();
			Object parsed;
			try {
				parsed = Jsoner.deserialize(normalized);
			} catch (Exception e) {
				throw new ExplainTextPlanConvertException("Could not parse JSON plan.", e);
			}
			if (parsed instanceof JsonArray) {
				return Jsoner.serialize(parsed);
			}
			if (parsed instanceof JsonObject) {
				JsonArray wrap = new JsonArray();
				wrap.add(parsed);
				return Jsoner.serialize(wrap);
			}
			throw new ExplainTextPlanConvertException("JSON plan did not deserialize to an object or array.");
		}
		return convertTextToJsonArrayString(planText);
	}

	public static String convertTextToJsonArrayString(String planText) throws ExplainTextPlanConvertException {
		JsonObject rootPlan = convertTextToPlanObject(planText);
		JsonObject wrapper = new JsonObject();
		Object planningTime = rootPlan.remove("_PlanningTime");
		Object executionTime = rootPlan.remove("_ExecutionTime");
		Object planning = rootPlan.remove("_Planning");
		Object jit = rootPlan.remove("_JIT");
		if (planning != null) {
			wrapper.put("Planning", planning);
		}
		if (planningTime != null) {
			wrapper.put("Planning Time", planningTime);
		}
		if (executionTime != null) {
			wrapper.put("Execution Time", executionTime);
		}
		if (jit != null) {
			wrapper.put("JIT", jit);
		}
		wrapper.put("Plan", rootPlan);
		JsonArray array = new JsonArray();
		array.add(wrapper);
		return Jsoner.serialize(array);
	}

	public static JsonObject convertTextToPlanObject(String planText) throws ExplainTextPlanConvertException {
		List<String> lines = prepareLines(planText);
		if (lines.isEmpty()) {
			throw new ExplainTextPlanConvertException("Text plan is empty after removing headers.");
		}

		Double planningTime = null;
		Double executionTime = null;
		JsonObject planning = null;
		JsonObject jit = null;
		TrailerSection trailer = TrailerSection.NONE;
		List<NodeLine> nodes = new ArrayList<>();
		JsonObject currentWorker = null;
		int workerDetailIndent = -1;

		for (String raw : lines) {
			Matcher planTime = PLANNING_TIME.matcher(raw);
			if (planTime.matches()) {
				planningTime = Double.valueOf(planTime.group(1));
				trailer = TrailerSection.NONE;
				continue;
			}
			Matcher execTime = EXECUTION_TIME.matcher(raw);
			if (execTime.matches()) {
				executionTime = Double.valueOf(execTime.group(1));
				trailer = TrailerSection.NONE;
				continue;
			}
			Matcher totalRuntime = TOTAL_RUNTIME.matcher(raw);
			if (totalRuntime.matches()) {
				// Prefer modern "Execution Time" when both appear; otherwise map to it.
				if (executionTime == null) {
					executionTime = Double.valueOf(totalRuntime.group(1));
				}
				trailer = TrailerSection.NONE;
				continue;
			}
			if (PLANNING_SECTION.matcher(raw).matches()) {
				planning = new JsonObject();
				trailer = TrailerSection.PLANNING;
				continue;
			}
			// Plan-level JIT trailer is unindented; a "JIT:" under a Worker is per-worker detail.
			if (JIT_SECTION.matcher(raw).matches() && !Character.isWhitespace(raw.charAt(0))) {
				jit = new JsonObject();
				trailer = TrailerSection.JIT;
				continue;
			}
			if (trailer == TrailerSection.PLANNING) {
				applyPlanningTrailerLine(planning, raw.stripLeading());
				continue;
			}
			if (trailer == TrailerSection.JIT) {
				applyJitTrailerLine(jit, raw.stripLeading());
				continue;
			}

			Matcher arrow = NODE_ARROW.matcher(raw);
			if (!arrow.matches()) {
				continue;
			}
			String indentWs = arrow.group(1);
			String body = arrow.group(2);
			boolean isChildMarker = raw.stripLeading().startsWith("->");
			int indent = indentWs.length();
			// Child marker lines: "  -> Seq Scan" — depth from spaces before ->
			if (isChildMarker) {
				indent = raw.indexOf("->");
			}
			if (currentWorker != null && indent > workerDetailIndent && !isNodeHeader(body)) {
				applyDetailLine(currentWorker, body);
				continue;
			}
			currentWorker = null;
			workerDetailIndent = -1;
			Matcher workerDetail = WORKER_DETAIL_HEADER.matcher(body);
			if (workerDetail.matches() && !nodes.isEmpty()) {
				currentWorker = parseWorkerHeader(workerDetail.group(1), workerDetail.group(2));
				JsonObject owner = nodes.get(nodes.size() - 1).json;
				JsonArray workers = (JsonArray) owner.get("Workers");
				if (workers == null) {
					workers = new JsonArray();
					owner.put("Workers", workers);
				}
				workers.add(currentWorker);
				workerDetailIndent = indent;
				continue;
			}

			if (isNodeHeader(body)) {
				JsonObject node = parseNodeHeader(body);
				nodes.add(new NodeLine(indent, node, true));
			} else if (!nodes.isEmpty()) {
				applyDetailLine(nodes.get(nodes.size() - 1).json, body);
			}
		}

		if (nodes.isEmpty()) {
			throw new ExplainTextPlanConvertException("Could not find any operators in text plan.");
		}

		JsonObject root = buildTree(nodes);
		if (planning != null && !planning.isEmpty()) {
			root.put("_Planning", planning);
		}
		if (jit != null && !jit.isEmpty()) {
			root.put("_JIT", jit);
		}
		if (planningTime != null || executionTime != null) {
			// Times belong on the wrapper in JSON format; callers may attach later.
			root.put("_PlanningTime", planningTime);
			root.put("_ExecutionTime", executionTime);
		}
		return root;
	}

	/** Planning trailer: {@code Buffers:} (and any future planning-only metrics). */
	private static void applyPlanningTrailerLine(JsonObject planning, String body) {
		if (planning == null || body == null || body.isBlank()) {
			return;
		}
		Matcher buffers = BUFFERS.matcher(body);
		if (buffers.matches()) {
			parseBuffers(planning, buffers.group(1));
		}
	}

	/** JIT trailer lines shaped like FORMAT JSON {@code JIT} object. */
	private static void applyJitTrailerLine(JsonObject jit, String body) {
		if (jit == null || body == null || body.isBlank()) {
			return;
		}
		Matcher functions = JIT_FUNCTIONS.matcher(body);
		if (functions.matches()) {
			jit.put("Functions", Long.valueOf(functions.group(1)));
			return;
		}
		Matcher options = JIT_OPTIONS.matcher(body);
		if (options.matches()) {
			JsonObject optionsObj = new JsonObject();
			for (String part : splitCommaArgs(options.group(1))) {
				Matcher pair = JIT_OPTION_PAIR.matcher(part.trim());
				if (pair.matches()) {
					String key = pair.group(1);
					String raw = pair.group(2);
					boolean value = "true".equalsIgnoreCase(raw) || "on".equalsIgnoreCase(raw);
					optionsObj.put(key, Boolean.valueOf(value));
				}
			}
			if (!optionsObj.isEmpty()) {
				jit.put("Options", optionsObj);
			}
			return;
		}
		Matcher timing = JIT_TIMING.matcher(body);
		if (timing.matches()) {
			JsonObject timingObj = new JsonObject();
			for (String part : splitCommaArgs(timing.group(1))) {
				Matcher pair = JIT_TIMING_PAIR.matcher(part.trim());
				if (!pair.matches()) {
					continue;
				}
				String key = pair.group(1);
				double total = Double.parseDouble(pair.group(2));
				if (pair.group(3) != null && pair.group(4) != null) {
					JsonObject nested = new JsonObject();
					nested.put(pair.group(3), Double.valueOf(pair.group(4)));
					nested.put("Total", Double.valueOf(total));
					timingObj.put(key, nested);
				} else {
					timingObj.put(key, Double.valueOf(total));
				}
			}
			if (!timingObj.isEmpty()) {
				jit.put("Timing", timingObj);
			}
		}
	}

	private static List<String> prepareLines(String planText) {
		String normalized = normalizePsqlWrappers(planText);
		String[] split = normalized.replace("\r\n", "\n").replace('\r', '\n').split("\n");
		List<String> lines = new ArrayList<>();
		for (String line : split) {
			if (line == null) {
				continue;
			}
			if (QUERY_PLAN_HEADER.matcher(line).matches()) {
				continue;
			}
			if (DASH_RULE.matcher(line).matches()) {
				continue;
			}
			if (ROW_COUNT_FOOTER.matcher(line).matches()) {
				continue;
			}
			if (line.isBlank()) {
				continue;
			}
			lines.add(line);
		}
		return lines;
	}

	public static String normalizePsqlWrappers(String planText) {
		if (planText == null) {
			return "";
		}
		String normalized = planText;
		// Only collapse long runs inside JSON payloads. Text EXPLAIN nesting is
		// space-indent based — collapsing spaces would flatten the tree.
		String trimmed = normalized.trim();
		if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
			normalized = normalized.replaceAll(" {5,}", " ");
		}
		normalized = normalized.replaceAll("(?m)^ *" + Pattern.quote("QUERY PLAN") + "\\s*$", "");
		normalized = normalized.replaceAll("(?m)^\\s*-{10,}\\s*$", "");
		normalized = normalized.replaceAll(Pattern.quote("+") + " *[\r\n]", "\n");
		normalized = normalized.replaceAll("(?m)^\\s*\\(\\d+\\s+rows?\\)\\s*$", "");
		return normalized;
	}

	/** Ignore non-operator detail lines that can look vaguely like node names. */
	private static boolean isIgnorableDetail(String body) {
		if (body == null) {
			return true;
		}
		String t = body.trim();
		if (t.isEmpty()) {
			return true;
		}
		// VERBOSE / ANALYZE decoration lines — never operators.
		if (t.startsWith("Buckets:") || t.startsWith("Batches:") || t.startsWith("Memory Usage:")
				|| t.startsWith("Heap Blocks:") || t.startsWith("Heap Fetches:")
				|| t.startsWith("Worker") && t.contains(":")
				|| t.startsWith("Inner Unique:") || t.startsWith("Outer Unique:")
				|| t.startsWith("Cache Key:") || t.startsWith("Cache Mode:")
				|| t.startsWith("Hits:")
				|| t.startsWith("Functions:") || t.startsWith("Function Call:")
				|| t.startsWith("Presorted Key:") || t.startsWith("Full-sort Groups:")
				|| t.startsWith("Pre-sorted Groups:") || t.startsWith("Tuples:")
				|| t.startsWith("Rows Removed by") || t.startsWith("Peak Memory Usage:")
				|| t.startsWith("Storage:") || t.startsWith("Disk:") || t.startsWith("Conflict")
				|| t.startsWith("WAL:") || t.startsWith("JIT:")
				|| t.startsWith("Subplans Removed:") || t.startsWith("Target Tables:")
				|| t.startsWith("Index Searches:") || t.startsWith("I/O Timings:")
				|| t.startsWith("Merge Cond:") || t.startsWith("TID Cond:")
				|| t.matches("(?i)^Buckets:\\s*.*") || t.matches("(?i)^Memory:\\s*.*")) {
			return true;
		}
		// Detail keys are "Something: value" without cost=/actual — exclude unless Init/SubPlan.
		if (t.contains(":") && !t.contains("cost=") && !t.contains("actual ")
				&& !INIT_PLAN.matcher(t).matches() && !SUB_PLAN.matcher(t).matches()) {
			// Keep lines that are clearly node headers with a trailing colon-free type — already handled.
			// Colon detail lines (Output:, Sort Key:, …) are not nodes.
			return true;
		}
		return false;
	}

	/** True when a text-plan line body is an operator header rather than a detail line. */
	public static boolean isNodeHeader(String body) {
		if (body == null || body.isBlank()) {
			return false;
		}
		if (isIgnorableDetail(body)) {
			return false;
		}
		if (body.startsWith("Buffers:") || body.startsWith("Output:") || body.startsWith("Workers ")
				|| body.startsWith("Hash Cond:") || body.startsWith("Merge Cond:")
				|| body.startsWith("Join Filter:")
				|| body.startsWith("One-Time Filter:") || body.startsWith("Filter:")
				|| body.startsWith("Index Cond:") || body.startsWith("TID Cond:")
				|| body.startsWith("Recheck Cond:") || body.startsWith("Sort Key:")
				|| body.startsWith("Sort Method:") || body.startsWith("Group Key:")
				|| body.startsWith("Index Searches:") || body.startsWith("I/O Timings:")
				|| body.startsWith("Tuples:")
				|| body.startsWith("CTE Name:") || body.startsWith("Inner Unique:")
				|| body.startsWith("Outer Unique:") || body.startsWith("Planning")
				|| body.startsWith("Execution")) {
			return false;
		}
		if (INIT_PLAN.matcher(body).matches() || SUB_PLAN.matcher(body).matches()) {
			return true;
		}
		return COST_ONLY.matcher(body).find() || body.matches("(?i).*(Scan|Join|Loop|Sort|Limit|Append|Gather|Materialize|Aggregate|Result|Hash|Unique|SetOp|LockRows|ModifyTable|Insert|Update|Delete|WindowAgg|ProjectSet|Values|Function|WorkTable|Recursive Union|Bitmap|Nested Loop|Merge Attach|Incremental Sort|Memoize).*");
	}

	private static JsonObject parseNodeHeader(String body) throws ExplainTextPlanConvertException {
		JsonObject node = new JsonObject();

		Matcher init = INIT_PLAN.matcher(body);
		if (init.matches()) {
			node.put("Node Type", "Result");
			node.put("Parent Relationship", "InitPlan");
			node.put("Subplan Name", "InitPlan " + init.group(1) + " (" + init.group(2) + ")");
			return node;
		}
		Matcher sub = SUB_PLAN.matcher(body);
		if (sub.matches()) {
			node.put("Node Type", "Result");
			node.put("Parent Relationship", "SubPlan");
			String name = sub.group(2) == null ? ("SubPlan " + sub.group(1)) : ("SubPlan " + sub.group(1) + " (" + sub.group(2) + ")");
			node.put("Subplan Name", name);
			return node;
		}

		String withoutCosts = body;
		Matcher cost = COST_ONLY.matcher(body);
		if (cost.find()) {
			node.put("Startup Cost", Double.valueOf(cost.group(1)));
			node.put("Total Cost", Double.valueOf(cost.group(2)));
			if (cost.group(3) != null) {
				node.put("Plan Rows", parseRowCount(cost.group(3)));
			}
			if (cost.group(4) != null) {
				node.put("Plan Width", Long.valueOf(cost.group(4)));
			}
			withoutCosts = body.substring(0, cost.start()).trim();
		}

		Matcher actual = ACTUAL.matcher(body);
		if (actual.find()) {
			node.put("Actual Startup Time", Double.valueOf(actual.group(1)));
			node.put("Actual Total Time", Double.valueOf(actual.group(2)));
			node.put("Actual Rows", parseRowCount(actual.group(3)));
			node.put("Actual Loops", Long.valueOf(actual.group(4)));
		} else if (NEVER_EXECUTED.matcher(body).find()) {
			node.put("Actual Rows", Long.valueOf(0));
			node.put("Actual Loops", Long.valueOf(0));
		} else {
			Matcher never = ACTUAL_NEVER.matcher(body);
			if (never.find()) {
				node.put("Actual Rows", parseRowCount(never.group(1)));
				node.put("Actual Loops", Long.valueOf(never.group(2)));
			}
		}

		Matcher using = USING_INDEX.matcher(withoutCosts);
		if (using.matches()) {
			applyNormalizedNodeType(node, using.group("type"));
			node.put("Index Name", stripQuotes(using.group("index")));
			putRelationNameAndSchema(node, using.group("rel"));
			if (using.group("alias") != null) {
				node.put("Alias", stripQuotes(using.group("alias")));
			}
			return node;
		}

		// Bitmap Index Scan on [index] — index goes to Index Name (FORMAT JSON), not Relation Name.
		Matcher bitmapIndex = BITMAP_INDEX_SCAN.matcher(withoutCosts);
		if (bitmapIndex.matches()) {
			applyNormalizedNodeType(node, "Bitmap Index Scan");
			if (bitmapIndex.group("index") != null) {
				node.put("Index Name", stripQuotes(bitmapIndex.group("index")));
			}
			return node;
		}

		Matcher rel = RELATION.matcher(withoutCosts);
		if (rel.matches()) {
			applyNormalizedNodeType(node, rel.group("type"));
			putRelationNameAndSchema(node, rel.group("rel"));
			if (rel.group("alias") != null) {
				node.put("Alias", stripQuotes(rel.group("alias")));
			}
			return node;
		}

		// Plain node type (Hash Join, Limit, Sort, Nested Loop Left Join, …)
		String type = withoutCosts.replaceAll("\\s+", " ").trim();
		Matcher danglingOn = DANGLING_ON.matcher(type);
		if (danglingOn.matches()) {
			type = danglingOn.group(1).trim();
		}
		if (type.isEmpty()) {
			throw new ExplainTextPlanConvertException("Empty node header: " + body);
		}
		applyNormalizedNodeType(node, type);
		return node;
	}

	/**
	 * Resolve a possibly text-native Node Type to the JSON base name used for icons
	 * (e.g. {@code Nested Loop Left Join} → {@code Nested Loop}, {@code HashAggregate} → {@code Aggregate}).
	 */
	public static String resolveIconNodeType(String nodeType, String joinType, String operation, String strategy) {
		if (nodeType == null || nodeType.isBlank()) {
			return nodeType == null ? "" : nodeType;
		}
		String t = nodeType.trim().replaceAll("\\s+", " ");
		Matcher async = Pattern.compile("(?i)^Async\\s+(.+)$").matcher(t);
		if (async.matches()) {
			t = async.group(1).trim();
		}
		Matcher parallel = Pattern.compile("(?i)^Parallel\\s+(.+)$").matcher(t);
		if (parallel.matches()) {
			t = parallel.group(1).trim();
		}
		Matcher hashSetOp = Pattern.compile("(?i)^HashSetOp(?:\\s+(.+))?$").matcher(t);
		if (hashSetOp.matches()) {
			return "SetOp";
		}
		Matcher foreignDml = Pattern.compile("(?i)^Foreign\\s+(Insert|Update|Delete)$").matcher(t);
		if (foreignDml.matches()) {
			return "Foreign Scan";
		}
		Matcher customProvider = Pattern.compile("(?i)^Custom\\s+Scan\\s*\\((.+)\\)$").matcher(t);
		if (customProvider.matches()) {
			return "Custom Scan";
		}
		Matcher dml = Pattern.compile("(?i)^(Insert|Update|Delete|Merge)$").matcher(t);
		if (dml.matches() || (operation != null && !operation.isBlank()
				&& t.equalsIgnoreCase("ModifyTable"))) {
			if (dml.matches()) {
				return "ModifyTable";
			}
			return "ModifyTable";
		}
		Matcher agg = Pattern.compile("(?i)^(Hash|Group|Mixed)Aggregate$").matcher(t);
		if (agg.matches()) {
			return "Aggregate";
		}
		Matcher partialAgg = Pattern.compile("(?i)^(Partial|Finalize)\\s+(Hash|Group|Mixed)?\\s*Aggregate$").matcher(t);
		if (partialAgg.matches()) {
			return "Aggregate";
		}
		Matcher join = Pattern.compile(
				"(?i)^(Nested Loop|Hash Join|Merge Join)(?:\\s+(Inner|Left|Right|Full|Semi|Anti))?\\s*(?:Join)?$")
				.matcher(t);
		if (join.matches()) {
			return normalizeJoinBase(join.group(1));
		}
		Matcher joinAlt = Pattern.compile(
				"(?i)^(Hash|Merge)\\s+(Inner|Left|Right|Full|Semi|Anti)\\s+Join$")
				.matcher(t);
		if (joinAlt.matches()) {
			return capitalizeWords(joinAlt.group(1) + " Join");
		}
		if (joinType != null && !joinType.isBlank()) {
			if (t.toLowerCase(Locale.ROOT).startsWith("nested loop")) {
				return "Nested Loop";
			}
			if (t.toLowerCase(Locale.ROOT).startsWith("hash")) {
				return "Hash Join";
			}
			if (t.toLowerCase(Locale.ROOT).startsWith("merge") && !t.equalsIgnoreCase("Merge Append")) {
				return "Merge Join";
			}
		}
		if (strategy != null && !strategy.isBlank() && t.toLowerCase(Locale.ROOT).contains("aggregate")) {
			return "Aggregate";
		}
		return t;
	}

	/**
	 * Keep the text-native Node Type for properties, and also emit JSON sibling fields
	 * (Join Type / Parallel Aware / Strategy / Operation) so icons still resolve.
	 */
	static void applyNormalizedNodeType(JsonObject node, String rawType) {
		String original = rawType == null ? "" : rawType.trim().replaceAll("\\s+", " ");
		if (original.isEmpty()) {
			node.put("Node Type", original);
			return;
		}

		String t = original;
		Matcher async = Pattern.compile("(?i)^Async\\s+(.+)$").matcher(t);
		if (async.matches()) {
			node.put("Async Capable", Boolean.TRUE);
			t = async.group(1).trim();
		}

		// Parallel Seq Scan / Parallel Index Scan / …
		Matcher parallel = Pattern.compile("(?i)^Parallel\\s+(.+)$").matcher(t);
		if (parallel.matches()) {
			node.put("Parallel Aware", Boolean.TRUE);
			// Parallel Hash Anti Join still needs Join Type like FORMAT JSON.
			JsonObject inner = new JsonObject();
			applyNormalizedNodeType(inner, parallel.group(1));
			if (inner.containsKey("Join Type")) {
				node.put("Join Type", inner.get("Join Type"));
			}
			// Keep full text name (Parallel Seq Scan) as Node Type.
			node.put("Node Type", capitalizeWords(original));
			return;
		}
		Matcher hashSetOp = Pattern.compile("(?i)^HashSetOp(?:\\s+(.+))?$").matcher(t);
		if (hashSetOp.matches()) {
			node.put("Node Type", "SetOp");
			node.put("Strategy", "Hashed");
			String cmd = hashSetOp.group(1);
			if (cmd != null && !cmd.isBlank()) {
				node.put("Command", capitalizeWords(cmd));
			}
			return;
		}
		Matcher customProvider = Pattern.compile("(?i)^Custom\\s+Scan\\s*\\((.+)\\)$").matcher(t);
		if (customProvider.matches()) {
			node.put("Node Type", "Custom Scan");
			node.put("Custom Plan Provider", customProvider.group(1).trim());
			return;
		}
		Matcher foreignDml = Pattern.compile("(?i)^Foreign\\s+(Insert|Update|Delete)$").matcher(t);
		if (foreignDml.matches()) {
			node.put("Node Type", "Foreign Scan");
			node.put("Operation", capitalizeWord(foreignDml.group(1)));
			return;
		}

		// Insert/Update/Delete/Merge — text Node Type stays Insert/…; Operation for icons.
		Matcher dml = Pattern.compile("(?i)^(Insert|Update|Delete|Merge)$").matcher(t);
		if (dml.matches()) {
			String op = capitalizeWord(dml.group(1));
			node.put("Node Type", op);
			node.put("Operation", op);
			return;
		}

		// HashAggregate / GroupAggregate / MixedAggregate — keep text name; Strategy for icons.
		Matcher agg = Pattern.compile("(?i)^(Hash|Group|Mixed)Aggregate$").matcher(t);
		if (agg.matches()) {
			// Preserve Postgres text casing (HashAggregate), not Title-Case mangling.
			node.put("Node Type", aggregateTextLabel(agg.group(1)));
			node.put("Strategy", aggregateStrategyFromText(agg.group(1)));
			node.put("Partial Mode", "Simple");
			return;
		}
		Matcher partialAgg = Pattern.compile("(?i)^(Partial|Finalize)\\s+(Hash|Group|Mixed)?\\s*Aggregate$").matcher(t);
		if (partialAgg.matches()) {
			String mode = capitalizeWord(partialAgg.group(1));
			String label = mode;
			if (partialAgg.group(2) != null) {
				label += " " + aggregateTextLabel(partialAgg.group(2));
			} else {
				label += " Aggregate";
			}
			node.put("Node Type", label);
			node.put("Partial Mode", mode);
			if (partialAgg.group(2) != null) {
				node.put("Strategy", aggregateStrategyFromText(partialAgg.group(2)));
			} else {
				node.put("Strategy", "Plain");
			}
			return;
		}
		if (t.equalsIgnoreCase("Aggregate")) {
			node.put("Node Type", "Aggregate");
			if (!node.containsKey("Strategy")) {
				node.put("Strategy", "Plain");
			}
			if (!node.containsKey("Partial Mode")) {
				node.put("Partial Mode", "Simple");
			}
			return;
		}

		// Nested Loop Left Join / Hash Left Join / … — keep text name; Join Type for icons.
		Matcher join = Pattern.compile(
				"(?i)^(Nested Loop|Hash Join|Merge Join)(?:\\s+(Inner|Left|Right|Full|Semi|Anti))?\\s*(?:Join)?$")
				.matcher(t);
		if (join.matches()) {
			String joinType = join.group(2);
			node.put("Node Type", capitalizeWords(original));
			node.put("Join Type", joinType == null ? "Inner" : capitalizeWord(joinType));
			return;
		}
		Matcher joinAlt = Pattern.compile(
				"(?i)^(Hash|Merge)\\s+(Inner|Left|Right|Full|Semi|Anti)\\s+Join$")
				.matcher(t);
		if (joinAlt.matches()) {
			node.put("Node Type", capitalizeWords(original));
			node.put("Join Type", capitalizeWord(joinAlt.group(2)));
			return;
		}
		if (t.equalsIgnoreCase("Nested Loop") || t.equalsIgnoreCase("Hash Join") || t.equalsIgnoreCase("Merge Join")) {
			node.put("Node Type", capitalizeWords(t));
			node.put("Join Type", "Inner");
			return;
		}

		node.put("Node Type", capitalizeWords(t));
	}

	/**
	 * Postgres may print {@code rows=10}, {@code rows=10.00}, or (PG18+) a true
	 * fraction such as {@code rows=0.83}. Keep full precision here — totals are
	 * {@code rows × loops}; rounding belongs only at display time.
	 */
	private static Number parseRowCount(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		double value = Double.parseDouble(raw.trim());
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			return null;
		}
		// Whole numbers as Long to match typical EXPLAIN JSON; keep fractions as Double.
		if (value == Math.rint(value) && value >= Long.MIN_VALUE && value <= Long.MAX_VALUE) {
			return Long.valueOf((long) value);
		}
		return Double.valueOf(value);
	}

	/**
	 * Text {@code Worker 0:  actual time=1.0..2.0 rows=10 loops=1} → a FORMAT JSON
	 * {@code Workers[]} entry. Older servers put a detail on the same line instead
	 * (e.g. {@code Worker 0:  Sort Method: quicksort  Memory: 25kB}).
	 */
	private static JsonObject parseWorkerHeader(String workerNumber, String rest) {
		JsonObject worker = new JsonObject();
		worker.put("Worker Number", Long.valueOf(workerNumber));
		String detail = rest == null ? "" : rest.trim();
		if (detail.isEmpty()) {
			return worker;
		}
		Matcher actual = WORKER_ACTUAL.matcher(detail);
		if (actual.matches()) {
			worker.put("Actual Startup Time", Double.valueOf(actual.group(1)));
			worker.put("Actual Total Time", Double.valueOf(actual.group(2)));
			worker.put("Actual Rows", parseRowCount(actual.group(3)));
			worker.put("Actual Loops", Long.valueOf(actual.group(4)));
			return worker;
		}
		Matcher actualNoTiming = WORKER_ACTUAL_NO_TIMING.matcher(detail);
		if (actualNoTiming.matches()) {
			worker.put("Actual Rows", parseRowCount(actualNoTiming.group(1)));
			worker.put("Actual Loops", Long.valueOf(actualNoTiming.group(2)));
			return worker;
		}
		applyDetailLine(worker, detail);
		return worker;
	}

	private static String aggregateTextLabel(String token) {
		if (token == null) {
			return "Aggregate";
		}
		if (token.equalsIgnoreCase("Hash")) {
			return "HashAggregate";
		}
		if (token.equalsIgnoreCase("Group")) {
			return "GroupAggregate";
		}
		if (token.equalsIgnoreCase("Mixed")) {
			return "MixedAggregate";
		}
		return "Aggregate";
	}

	/** Text HashAggregate → JSON Strategy Hashed; Group → Sorted; Mixed → Mixed. */
	private static String aggregateStrategyFromText(String token) {
		if (token == null) {
			return "Plain";
		}
		if (token.equalsIgnoreCase("Hash")) {
			return "Hashed";
		}
		if (token.equalsIgnoreCase("Group")) {
			return "Sorted";
		}
		if (token.equalsIgnoreCase("Mixed")) {
			return "Mixed";
		}
		return capitalizeWord(token);
	}

	private static String normalizeJoinBase(String base) {
		String b = base.trim().replaceAll("\\s+", " ");
		if (b.equalsIgnoreCase("Nested Loop")) {
			return "Nested Loop";
		}
		if (b.equalsIgnoreCase("Hash Join")) {
			return "Hash Join";
		}
		if (b.equalsIgnoreCase("Merge Join")) {
			return "Merge Join";
		}
		return capitalizeWords(b);
	}

	private static String capitalizeWord(String word) {
		if (word == null || word.isEmpty()) {
			return word;
		}
		String w = word.trim();
		return Character.toUpperCase(w.charAt(0)) + w.substring(1).toLowerCase(Locale.ROOT);
	}

	private static String capitalizeWords(String text) {
		String[] parts = text.trim().split("\\s+");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (sb.length() > 0) {
				sb.append(' ');
			}
			// Keep well-known acronyms / camel tokens
			if (part.equalsIgnoreCase("CTE")) {
				sb.append("CTE");
			} else if (part.equalsIgnoreCase("Tid")) {
				sb.append("Tid");
			} else if (part.equalsIgnoreCase("SetOp")) {
				sb.append("SetOp");
			} else if (part.equalsIgnoreCase("LockRows")) {
				sb.append("LockRows");
			} else if (part.equalsIgnoreCase("ModifyTable")) {
				sb.append("ModifyTable");
			} else if (part.equalsIgnoreCase("WindowAgg")) {
				sb.append("WindowAgg");
			} else if (part.equalsIgnoreCase("ProjectSet")) {
				sb.append("ProjectSet");
			} else if (part.equalsIgnoreCase("BitmapAnd")) {
				sb.append("BitmapAnd");
			} else if (part.equalsIgnoreCase("BitmapOr")) {
				sb.append("BitmapOr");
			} else {
				sb.append(capitalizeWord(part));
			}
		}
		return sb.toString();
	}

	private static String stripQuotes(String name) {
		if (name == null) {
			return null;
		}
		String n = name.trim();
		if (n.contains(".")) {
			// schema.table — take table part for Relation Name; keep full in Alias if needed
			String[] parts = n.split("\\.");
			n = parts[parts.length - 1];
		}
		if (n.startsWith("\"") && n.endsWith("\"") && n.length() >= 2) {
			return n.substring(1, n.length() - 1);
		}
		return n;
	}

	/**
	 * Set Relation Name and, when the text plan has {@code schema.table}, Schema too.
	 * (stripQuotes alone used to drop the schema, which broke SQL highlighting of
	 * {@code FROM pg_catalog.pg_proc x}.)
	 */
	private static void putRelationNameAndSchema(JsonObject node, String rawRel) {
		if (rawRel == null) {
			return;
		}
		String n = rawRel.trim();
		if (n.isEmpty()) {
			return;
		}
		if (n.contains(".")) {
			String[] parts = n.split("\\.", 2);
			String schema = unquoteIdent(parts[0]);
			String relation = unquoteIdent(parts[1]);
			if (schema != null && !schema.isEmpty()) {
				node.put("Schema", schema);
			}
			if (relation != null && !relation.isEmpty()) {
				node.put("Relation Name", relation);
			}
			return;
		}
		String relation = unquoteIdent(n);
		if (relation != null && !relation.isEmpty()) {
			node.put("Relation Name", relation);
		}
	}

	private static String unquoteIdent(String name) {
		if (name == null) {
			return null;
		}
		String n = name.trim();
		if (n.startsWith("\"") && n.endsWith("\"") && n.length() >= 2) {
			return n.substring(1, n.length() - 1);
		}
		return n;
	}

	private static void applyDetailLine(JsonObject node, String body) {
		Matcher buffers = BUFFERS.matcher(body);
		if (buffers.matches()) {
			parseBuffers(node, buffers.group(1));
			return;
		}
		Matcher workersPlanned = WORKERS_PLANNED.matcher(body);
		if (workersPlanned.matches()) {
			node.put("Workers Planned", Long.valueOf(workersPlanned.group(1)));
			return;
		}
		Matcher workersLaunched = WORKERS_LAUNCHED.matcher(body);
		if (workersLaunched.matches()) {
			node.put("Workers Launched", Long.valueOf(workersLaunched.group(1)));
			return;
		}
		Matcher output = OUTPUT.matcher(body);
		if (output.matches()) {
			JsonArray outs = new JsonArray();
			for (String part : splitCommaArgs(output.group(1))) {
				outs.add(part);
			}
			node.put("Output", outs);
			return;
		}
		putExpressionIfMatch(node, body, HASH_COND, "Hash Cond");
		putExpressionIfMatch(node, body, MERGE_COND, "Merge Cond");
		putExpressionIfMatch(node, body, JOIN_FILTER, "Join Filter");
		putExpressionIfMatch(node, body, ONE_TIME_FILTER, "One-Time Filter");
		putExpressionIfMatch(node, body, FILTER, "Filter");
		putExpressionIfMatch(node, body, INDEX_COND, "Index Cond");
		putExpressionIfMatch(node, body, RECHECK_COND, "Recheck Cond");
		putExpressionIfMatch(node, body, TID_COND, "TID Cond");
		Matcher indexSearches = INDEX_SEARCHES.matcher(body);
		if (indexSearches.matches()) {
			node.put("Index Searches", parseRowCount(indexSearches.group(1)));
			return;
		}
		Matcher ioTimings = IO_TIMINGS.matcher(body);
		if (ioTimings.matches()) {
			parseIoTimings(node, ioTimings.group(1));
			return;
		}
		Matcher tuplesLine = TUPLES_LINE.matcher(body);
		if (tuplesLine.matches()) {
			parseTuplesLine(node, tuplesLine.group(1));
			return;
		}
		if (putSortMethodLine(node, body)) {
			return;
		}
		putIfMatch(node, body, CTE_SCAN_NAME, "CTE Name");
		putBooleanIfMatch(node, body, INNER_UNIQUE, "Inner Unique");
		putBooleanIfMatch(node, body, OUTER_UNIQUE, "Outer Unique");
		putIfMatch(node, body, CACHE_KEY, "Cache Key");
		putIfMatch(node, body, CACHE_MODE, "Cache Mode");

		Matcher rowsRemoved = ROWS_REMOVED_BY_FILTER.matcher(body);
		if (rowsRemoved.matches()) {
			node.put("Rows Removed by Filter", parseRowCount(rowsRemoved.group(1)));
			return;
		}
		Matcher rowsRemovedJoin = ROWS_REMOVED_BY_JOIN_FILTER.matcher(body);
		if (rowsRemovedJoin.matches()) {
			node.put("Rows Removed by Join Filter", parseRowCount(rowsRemovedJoin.group(1)));
			return;
		}
		Matcher rowsRemovedRecheck = ROWS_REMOVED_BY_INDEX_RECHECK.matcher(body);
		if (rowsRemovedRecheck.matches()) {
			node.put("Rows Removed by Index Recheck", parseRowCount(rowsRemovedRecheck.group(1)));
			return;
		}
		Matcher sampling = SAMPLING.matcher(body);
		if (sampling.matches()) {
			node.put("Sampling Method", sampling.group(1).toLowerCase(Locale.ROOT));
			String rest = sampling.group(2) == null ? "" : sampling.group(2).trim();
			Matcher rep = REPEATABLE.matcher(rest);
			if (rep.find()) {
				node.put("Repeatable Seed", Double.valueOf(rep.group(1)));
			}
			return;
		}

		Matcher hashBucketsBatches = HASH_BUCKETS_BATCHES.matcher(body);
		if (hashBucketsBatches.matches()) {
			node.put("Hash Buckets", Long.valueOf(hashBucketsBatches.group(1)));
			node.put("Hash Batches", Long.valueOf(hashBucketsBatches.group(2)));
			if (hashBucketsBatches.group(3) != null) {
				node.put("Peak Memory Usage", Double.valueOf(hashBucketsBatches.group(3)));
			}
			return;
		}

		Matcher memoStats = MEMOIZE_STATS.matcher(body);
		if (memoStats.matches()) {
			node.put("Cache Hits", Long.valueOf(memoStats.group(1)));
			node.put("Cache Misses", Long.valueOf(memoStats.group(2)));
			node.put("Cache Evictions", Long.valueOf(memoStats.group(3)));
			node.put("Cache Overflows", Long.valueOf(memoStats.group(4)));
			if (memoStats.group(5) != null) {
				node.put("Peak Memory Usage", Double.valueOf(memoStats.group(5)));
			}
			return;
		}
		Matcher memKb = MEMORY_USAGE_KB.matcher(body);
		if (memKb.matches()) {
			node.put("Peak Memory Usage", Double.valueOf(memKb.group(1)));
			return;
		}
		Matcher peakMem = PEAK_MEMORY_USAGE.matcher(body);
		if (peakMem.matches()) {
			node.put("Peak Memory Usage", Double.valueOf(peakMem.group(1)));
			return;
		}
		Matcher storage = STORAGE.matcher(body);
		if (storage.matches()) {
			node.put("Storage", storage.group(1));
			if (storage.group(2) != null) {
				node.put("Maximum Storage", Double.valueOf(storage.group(2)));
			}
			return;
		}
		Matcher heapBlocks = HEAP_BLOCKS.matcher(body);
		if (heapBlocks.matches()) {
			if (heapBlocks.group(1) != null) {
				node.put("Exact Heap Blocks", Long.valueOf(heapBlocks.group(1)));
			}
			if (heapBlocks.group(2) != null) {
				node.put("Lossy Heap Blocks", Long.valueOf(heapBlocks.group(2)));
			}
			return;
		}
		Matcher heapFetches = HEAP_FETCHES.matcher(body);
		if (heapFetches.matches()) {
			node.put("Heap Fetches", parseRowCount(heapFetches.group(1)));
			return;
		}

		Matcher sortKey = SORT_KEY.matcher(body);
		if (sortKey.matches()) {
			JsonArray keys = new JsonArray();
			for (String part : splitCommaArgs(sortKey.group(1))) {
				keys.add(part);
			}
			node.put("Sort Key", keys);
			return;
		}
		Matcher presortedKey = PRESORTED_KEY.matcher(body);
		if (presortedKey.matches()) {
			JsonArray keys = new JsonArray();
			for (String part : splitCommaArgs(presortedKey.group(1))) {
				keys.add(part);
			}
			node.put("Presorted Key", keys);
			return;
		}
		Matcher sortGroups = SORT_GROUPS.matcher(body);
		if (sortGroups.matches()) {
			putSortGroupsObject(node, sortGroups.group(1), sortGroups.group(2),
					sortGroups.group(3), sortGroups.group(4), sortGroups.group(5));
			return;
		}
		Matcher groupKey = GROUP_KEY.matcher(body);
		if (groupKey.matches()) {
			JsonArray keys = new JsonArray();
			for (String part : splitCommaArgs(groupKey.group(1))) {
				keys.add(part);
			}
			node.put("Group Key", keys);
		}
	}

	/**
	 * Build JSON-shaped {@code Full-sort Groups} / {@code Pre-sorted Groups} objects
	 * so properties expand like FORMAT JSON.
	 */
	private static void putSortGroupsObject(JsonObject node, String groupKey, String groupCount,
			String sortMethods, String averageMemoryKb, String peakMemoryKb) {
		JsonObject groups = new JsonObject();
		groups.put("Group Count", Long.valueOf(groupCount));
		if (sortMethods != null && !sortMethods.isBlank()) {
			JsonArray methods = new JsonArray();
			for (String part : splitCommaArgs(sortMethods.trim())) {
				if (!part.isBlank()) {
					methods.add(part.trim());
				}
			}
			if (!methods.isEmpty()) {
				groups.put("Sort Methods Used", methods);
			}
		}
		if ((averageMemoryKb != null && !averageMemoryKb.isBlank())
				|| (peakMemoryKb != null && !peakMemoryKb.isBlank())) {
			JsonObject memory = new JsonObject();
			if (averageMemoryKb != null && !averageMemoryKb.isBlank()) {
				memory.put("Average Sort Space Used", Double.valueOf(averageMemoryKb));
			}
			if (peakMemoryKb != null && !peakMemoryKb.isBlank()) {
				memory.put("Peak Sort Space Used", Double.valueOf(peakMemoryKb));
			}
			groups.put("Sort Space Memory", memory);
		}
		// Normalize key casing to match FORMAT JSON
		String key = groupKey.regionMatches(true, 0, "Full-sort", 0, 9)
				? "Full-sort Groups"
				: "Pre-sorted Groups";
		node.put(key, groups);
	}

	private static void putIfMatch(JsonObject node, String body, Pattern pattern, String jsonKey) {
		Matcher m = pattern.matcher(body);
		if (m.matches()) {
			node.put(jsonKey, m.group(1).trim());
		}
	}

	/** Split text {@code Sort Method: … Memory/Disk: NNkB} into JSON sibling fields. */
	private static boolean putSortMethodLine(JsonObject node, String body) {
		Matcher m = SORT_METHOD_LINE.matcher(body);
		if (!m.matches()) {
			return false;
		}
		String method = m.group(1) == null ? "" : m.group(1).trim();
		if (!method.isEmpty()) {
			node.put("Sort Method", method);
		}
		if (m.group(2) != null && m.group(3) != null) {
			String spaceType = m.group(2);
			if (spaceType.equalsIgnoreCase("Memory")) {
				node.put("Sort Space Type", "Memory");
			} else {
				node.put("Sort Space Type", "Disk");
			}
			node.put("Sort Space Used", Double.valueOf(m.group(3)));
		}
		return true;
	}

	/** Expression keys that Postgres wraps in outer parentheses in EXPLAIN output. */
	private static final String[] PLAN_EXPRESSION_PROPERTY_KEYS = {
			"Filter", "Index Cond", "Hash Cond", "Merge Cond", "Join Filter",
			"One-Time Filter", "Recheck Cond", "TID Cond"
	};

	/** Store expression properties with casts stripped and outer parentheses unwrapped. */
	private static void putExpressionIfMatch(JsonObject node, String body, Pattern pattern, String jsonKey) {
		Matcher m = pattern.matcher(body);
		if (m.matches()) {
			node.put(jsonKey, normalizePlanExpression(m.group(1).trim()));
		}
	}

	/** True for Filter / Index Cond / Hash Cond and related EXPLAIN expression properties. */
	public static boolean isPlanExpressionProperty(String operatorName) {
		if (operatorName == null) {
			return false;
		}
		for (String key : PLAN_EXPRESSION_PROPERTY_KEYS) {
			if (key.equals(operatorName)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Normalize a plan expression for storage/display: strip {@code ::casts} and
	 * balanced outer parentheses Postgres wraps around Filter / Index Cond / etc.
	 */
	public static String normalizePlanExpression(String text) {
		return stripOuterParens(stripPgTypeCasts(text));
	}

	static String stripPgTypeCasts(String text) {
		if (text == null) {
			return null;
		}
		String previous;
		String current = text;
		do {
			previous = current;
			current = PG_TYPE_CAST.matcher(current).replaceAll("");
		} while (!current.equals(previous));
		return current;
	}

	/**
	 * Remove balanced wrapping parentheses only (e.g. {@code (a = b)} → {@code a = b}).
	 * Leaves inner groups like {@code (attributeid) = 'x'} intact.
	 */
	public static String stripOuterParens(String text) {
		if (text == null) {
			return null;
		}
		String cur = text.trim();
		while (cur.length() >= 2 && cur.charAt(0) == '(' && cur.charAt(cur.length() - 1) == ')') {
			String inner = cur.substring(1, cur.length() - 1);
			if (!balancedParens(inner)) {
				break;
			}
			cur = inner.trim();
		}
		return cur;
	}

	private static boolean balancedParens(String s) {
		int depth = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '(') {
				depth++;
			} else if (c == ')') {
				depth--;
				if (depth < 0) {
					return false;
				}
			}
		}
		return depth == 0;
	}

	private static void putBooleanIfMatch(JsonObject node, String body, Pattern pattern, String jsonKey) {
		Matcher m = pattern.matcher(body);
		if (m.matches()) {
			String v = m.group(1).trim();
			node.put(jsonKey, "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v));
		}
	}

	private static void parseBuffers(JsonObject node, String buffersText) {
		// e.g. shared hit=3 read=1, temp read=2 written=1
		Matcher m = Pattern.compile("(?i)(shared|local|temp)\\s+((?:hit|read|dirtied|written)=\\d+(?:\\s+(?:hit|read|dirtied|written)=\\d+)*)")
				.matcher(buffersText);
		while (m.find()) {
			String scope = m.group(1).toLowerCase(Locale.ROOT);
			String rest = m.group(2);
			Matcher kv = Pattern.compile("(?i)(hit|read|dirtied|written)=(\\d+)").matcher(rest);
			while (kv.find()) {
				String kind = kv.group(1).toLowerCase(Locale.ROOT);
				long value = Long.parseLong(kv.group(2));
				String key = bufferJsonKey(scope, kind);
				if (key != null) {
					node.put(key, value);
				}
			}
		}
	}

	/**
	 * Text {@code I/O Timings: shared read=…, temp read=… write=…} → FORMAT JSON
	 * {@code Shared I/O Read Time} / {@code Temp I/O Write Time} / …
	 */
	private static void parseIoTimings(JsonObject node, String timingsText) {
		if (timingsText == null || timingsText.isBlank()) {
			return;
		}
		Matcher scope = IO_TIMING_SCOPE.matcher(timingsText);
		while (scope.find()) {
			String rawScope = scope.group(1).toLowerCase(Locale.ROOT);
			String jsonScope;
			if (rawScope.startsWith("shared")) {
				jsonScope = "Shared";
			} else if (rawScope.startsWith("local")) {
				jsonScope = "Local";
			} else if (rawScope.startsWith("temp")) {
				jsonScope = "Temp";
			} else {
				continue;
			}
			Matcher kv = Pattern.compile("(?i)(read|write)=([\\d.]+)").matcher(scope.group(2));
			while (kv.find()) {
				String kind = kv.group(1).equalsIgnoreCase("read") ? "Read" : "Write";
				node.put(jsonScope + " I/O " + kind + " Time", Double.valueOf(kv.group(2)));
			}
		}
	}

	/**
	 * Text {@code Tuples: inserted=1 updated=2 deleted=1} → FORMAT JSON sibling fields.
	 */
	private static void parseTuplesLine(JsonObject node, String tuplesText) {
		if (tuplesText == null || tuplesText.isBlank()) {
			return;
		}
		Matcher kv = Pattern.compile("(?i)(inserted|updated|deleted)=(\\d+)").matcher(tuplesText);
		while (kv.find()) {
			String kind = kv.group(1).toLowerCase(Locale.ROOT);
			long value = Long.parseLong(kv.group(2));
			if ("inserted".equals(kind)) {
				node.put("Tuples Inserted", value);
			} else if ("updated".equals(kind)) {
				node.put("Tuples Updated", value);
			} else if ("deleted".equals(kind)) {
				node.put("Tuples Deleted", value);
			}
		}
	}

	private static String bufferJsonKey(String scope, String kind) {
		String scopeLabel;
		if ("shared".equals(scope)) {
			scopeLabel = "Shared";
		} else if ("local".equals(scope)) {
			scopeLabel = "Local";
		} else if ("temp".equals(scope)) {
			scopeLabel = "Temp";
		} else {
			return null;
		}
		String kindLabel;
		if ("hit".equals(kind)) {
			kindLabel = "Hit Blocks";
		} else if ("read".equals(kind)) {
			kindLabel = "Read Blocks";
		} else if ("dirtied".equals(kind)) {
			kindLabel = "Dirtied Blocks";
		} else if ("written".equals(kind)) {
			kindLabel = "Written Blocks";
		} else {
			return null;
		}
		return scopeLabel + " " + kindLabel;
	}

	private static List<String> splitCommaArgs(String text) {
		List<String> parts = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		int depth = 0;
		boolean inQuotes = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '"' && (i == 0 || text.charAt(i - 1) != '\\')) {
				inQuotes = !inQuotes;
			}
			if (!inQuotes) {
				if (c == '(') {
					depth++;
				} else if (c == ')') {
					depth = Math.max(0, depth - 1);
				} else if (c == ',' && depth == 0) {
					parts.add(cur.toString().trim());
					cur.setLength(0);
					continue;
				}
			}
			cur.append(c);
		}
		if (cur.length() > 0) {
			parts.add(cur.toString().trim());
		}
		return parts;
	}

	private static JsonObject buildTree(List<NodeLine> nodes) throws ExplainTextPlanConvertException {
		Deque<NodeLine> stack = new ArrayDeque<>();
		NodeLine root = nodes.get(0);
		stack.push(root);

		for (int i = 1; i < nodes.size(); i++) {
			NodeLine current = nodes.get(i);
			while (stack.size() > 1 && stack.peek().indent >= current.indent) {
				stack.pop();
			}
			if (stack.isEmpty()) {
				throw new ExplainTextPlanConvertException("Invalid text plan nesting near: "
						+ String.valueOf(current.json.get("Node Type")));
			}
			NodeLine parent = stack.peek();
			JsonArray plans = (JsonArray) parent.json.get("Plans");
			if (plans == null) {
				plans = new JsonArray();
				parent.json.put("Plans", plans);
			}
			if (!current.json.containsKey("Parent Relationship")) {
				current.json.put("Parent Relationship", plans.isEmpty() ? "Outer" : "Inner");
			}
			plans.add(current.json);
			stack.push(current);
		}
		return root.json;
	}

	private static final class NodeLine {
		final int indent;
		final JsonObject json;

		NodeLine(int indent, JsonObject json, boolean unused) {
			this.indent = indent;
			this.json = json;
		}
	}

	public static final class ExplainTextPlanConvertException extends Exception {
		private static final long serialVersionUID = 1L;

		public ExplainTextPlanConvertException(String message) {
			super(message);
		}

		public ExplainTextPlanConvertException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
