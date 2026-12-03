package com.williammeitzen.peps.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;

/**
 * Conservative SQL highlighting for a selected plan operator's interesting objects
 * (relation/alias, index, key/cond text, etc.), including two-tone join input walks.
 *
 * <p>Selected-operator (primary) tokens paint every matching specificity tier so
 * predicates and relations can highlight together, following PEV's
 * {@code keyPatterns} behavior. Secondary (child-join) tokens still use
 * first-tier-wins to avoid flooding. Condition/key text is matched with a PEV-style
 * {@code expressionPattern} that tolerates casts, parentheses, quotes, and
 * whitespace differences. A bare name never paints a {@code name.column} qualifier.
 */
public final class OperatorSqlHighlighter {

	public enum Tone {
		PRIMARY,
		SECONDARY
	}

	public static final class Span {
		public final int start;
		public final int end;
		public final Tone tone;

		public Span(int start, int end, Tone tone) {
			this.start = start;
			this.end = end;
			this.tone = tone == null ? Tone.PRIMARY : tone;
		}
	}

	public static final class HighlightResult {
		public final List<Span> spans;
		public final int primaryCount;
		public final int secondaryCount;

		HighlightResult(List<Span> spans) {
			this.spans = Collections.unmodifiableList(spans);
			int p = 0;
			int s = 0;
			for (Span sp : spans) {
				if (sp.tone == Tone.SECONDARY) {
					s++;
				} else {
					p++;
				}
			}
			this.primaryCount = p;
			this.secondaryCount = s;
		}
	}

	/** Immutable plan-operator node used by the matcher (no SQLite). */
	public static final class OpNode {
		public final int id;
		public final Integer parentId;
		public final String nodeType;
		public final String joinType;
		public final String parentRelationship;
		public final String relationName;
		public final String schema;
		public final String alias;
		public final String cteName;
		public final String indexName;
		public final String functionName;
		public final Map<String, String> conds;
		public final List<OpNode> children = new ArrayList<>();

		public OpNode(int id, Integer parentId, String nodeType, String joinType, String parentRelationship,
				String relationName, String schema, String alias, String cteName, String indexName,
				String functionName, Map<String, String> conds) {
			this.id = id;
			this.parentId = parentId;
			this.nodeType = nodeType;
			this.joinType = joinType;
			this.parentRelationship = parentRelationship;
			this.relationName = blankToNull(relationName);
			this.schema = blankToNull(schema);
			this.alias = blankToNull(alias);
			this.cteName = blankToNull(cteName);
			this.indexName = blankToNull(indexName);
			this.functionName = blankToNull(functionName);
			this.conds = conds == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(conds));
		}

		public boolean isJoin() {
			if (joinType != null && !joinType.isBlank()) {
				return true;
			}
			if (nodeType == null) {
				return false;
			}
			String n = nodeType.toLowerCase(Locale.ROOT);
			return n.contains("join") || n.contains("nested loop");
		}

		public boolean hasRelationOrCte() {
			return relationName != null || cteName != null;
		}
	}

	private static final Set<String> WRAPPERS = Set.of(
			"Hash", "Memoize", "Materialize", "Sort", "Incremental Sort", "Unique",
			"Gather", "Gather Merge", "Result");

	/** Matches LIMIT / OFFSET / FETCH clauses (Limit nodes have no limit count in EXPLAIN JSON). */
	private static final Pattern LIMIT_CLAUSE = Pattern.compile(
			"(?i)\\bLIMIT\\s+(?:ALL|\\d+)|\\bOFFSET\\s+\\d+|\\bFETCH\\s+(?:FIRST|NEXT)\\s+\\d+\\s+ROWS?\\s+ONLY");

	/** Most specific: the predicate or key the operator is using. */
	private static final int TIER_COND = 1;
	/** {@code rel alias} / {@code rel AS alias}, including schema-qualified forms. */
	private static final int TIER_ALIAS = 2;
	/** Schema-qualified relation, index, or function with no separate alias form. */
	private static final int TIER_QUALIFIED = 3;
	/** Bare relation, index, CTE, or function name (must not match {@code name.column}). */
	private static final int TIER_BARE = 4;
	/**
	 * Column name from a condition — may match bare {@code col} or {@code alias.col}
	 * (unlike {@link #TIER_BARE}, a preceding {@code .} is allowed).
	 */
	private static final int TIER_COLUMN = 5;

	/** Tone plus specificity tier for one emitted SQL token. */
	private static final class TokenMark {
		final Tone tone;
		final int tier;

		TokenMark(Tone tone, int tier) {
			this.tone = tone == null ? Tone.PRIMARY : tone;
			this.tier = tier;
		}
	}

	private static final String[] COND_KEYS = {
			"Cache Key", "Hash Key", "Index Cond", "Hash Cond", "Merge Cond",
			"Filter", "Join Filter", "One-Time Filter", "Recheck Cond", "TID Cond",
			"Group Key", "Sort Key", "Presorted Key",
			"Sampling Method", "Sampling Parameters", "Repeatable Seed"
	};

	/** Join-node predicates painted as primary (PEV CONDITION_PROPS join subset). */
	private static final String[] JOIN_COND_KEYS = {
			"Hash Cond", "Merge Cond", "Join Filter"
	};

	/** Qualifier before {@code .column} in a join condition → join alias / relation. */
	private static final Pattern JOIN_ALIAS_QUALIFIER = Pattern.compile(
			"(?i)(?<![\\w$.])((?:\"[^\"]+\")|[A-Za-z_][\\w$]*)\\s*\\.\\s*(?:\"[^\"]+\"|[A-Za-z_][\\w$]*)");

	/** Column after {@code alias.} / {@code table.} in a condition. */
	private static final Pattern JOIN_COLUMN_AFTER_DOT = Pattern.compile(
			"(?i)(?:\"[^\"]+\"|[A-Za-z_][\\w$]*)\\s*\\.\\s*((?:\"[^\"]+\")|[A-Za-z_][\\w$]*)");

	/** Strip {@code table.} / {@code alias.} so plan text can match bare SQL columns. */
	private static final Pattern IDENT_QUALIFIER_PREFIX = Pattern.compile(
			"(?i)(?<![\\w$.])(?:\"[^\"]+\"|[A-Za-z_][\\w$]*)\\s*\\.\\s*");

	/**
	 * Bare column/ident in a condition (not {@code alias.col}). Planner often rewrites
	 * {@code ol_w_id = o_w_id} into Index Cond {@code ol_w_id = 1}; the bare name still
	 * appears in SQL even when the full equality does not.
	 */
	private static final Pattern BARE_COND_IDENT = Pattern.compile(
			"(?i)(?<![\\w$.])((?:\"[^\"]+\")|[A-Za-z_][\\w$]*)(?!\\s*\\.)");

	private static final Set<String> COND_IDENT_STOPWORDS = Set.of(
			"and", "or", "not", "is", "null", "true", "false", "between", "like", "ilike",
			"similar", "to", "in", "any", "all", "some", "exists", "case", "when", "then",
			"else", "end", "as", "asc", "desc", "nulls", "first", "last", "using", "distinct",
			"coalesce", "greatest", "least", "nullif");

	private static final Pattern BINARY_CMP = Pattern.compile(
			"^(.+?)\\s*(=|<>|!=|<=|>=|<|>)\\s*(.+)$", Pattern.DOTALL);
	/** Postgres casts may be multi-word (`double precision`, `character varying`, …). */
	private static final Pattern CAST_SUFFIX = Pattern.compile(
			"::[A-Za-z_][\\w$]*(?:\\s+[A-Za-z_][\\w$]*)*(?:\\s*\\[\\s*\\])?");
	/** PEV cast strip: {@code ::type} / {@code ::type[]} before space, comma, paren, or EOS. */
	private static final Pattern CAST_INLINE = Pattern.compile(
			"::[\\w ]+?(?:\\[\\])?(?=[\\s),]|$)");
	private static final Pattern EXPR_TOKEN = Pattern.compile(
			"\"[^\"]+\"|'[^']*'|[\\w.$]+|[^\\s\\w()\"']+");
	private static final Pattern NEVER_MATCH = Pattern.compile("(?!)");
	private static final Pattern ORDER_SUFFIX = Pattern.compile(
			"(?i)\\s+(ASC|DESC)(?:\\s+NULLS\\s+(?:FIRST|LAST))?\\s*$");
	private static final Pattern NULLS_SUFFIX = Pattern.compile(
			"(?i)\\s+NULLS\\s+(?:FIRST|LAST)\\s*$");
	private static final Pattern QUOTED_NUMERIC = Pattern.compile(
			"^'?([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?)'?(?:::.*)?$");

	private OperatorSqlHighlighter() {
	}

	/** Load operator tree for a plan from SQLite annotations (+ Schema / key/cond extras / Function Name). */
	public static List<OpNode> loadTree(int idExplainPlan) {
		JsonArray rows = Database.rows(""
				+ "select id_explain_plan_property, parent_id_explain_plan_property, node_type, join_type,\n"
				+ "parent_relationship, relation_name, alias, cte_name, index_name, function_call,\n"
				+ "filter, join_filter, one_time_filter, index_cond, hash_cond, merge_cond, cache_key\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + idExplainPlan + "\n"
				+ "order by id_explain_plan_property;");
		if (rows == null || rows.isEmpty()) {
			return List.of();
		}
		Map<Integer, String> schemas = loadPropertyMap(idExplainPlan, "Schema");
		Map<Integer, String> rechecks = loadPropertyMap(idExplainPlan, "Recheck Cond");
		Map<Integer, String> tidConds = loadPropertyMap(idExplainPlan, "TID Cond");
		Map<Integer, String> hashKeys = loadPropertyMap(idExplainPlan, "Hash Key");
		Map<Integer, String> samplingMethods = loadPropertyMap(idExplainPlan, "Sampling Method");
		Map<Integer, String> repeatableSeeds = loadPropertyMap(idExplainPlan, "Repeatable Seed");
		Map<Integer, String> sortKeys = loadArrayPropertyJoined(idExplainPlan, "Sort Key");
		Map<Integer, String> presortedKeys = loadArrayPropertyJoined(idExplainPlan, "Presorted Key");
		Map<Integer, String> groupKeys = loadArrayPropertyJoined(idExplainPlan, "Group Key");
		Map<Integer, String> samplingParams = loadArrayPropertyJoined(idExplainPlan, "Sampling Parameters");
		Map<Integer, String> functionNames = loadPropertyMap(idExplainPlan, "Function Name");
		if (functionNames.isEmpty()) {
			functionNames = loadPropertyMap(idExplainPlan, "Table Function Name");
		}

		Map<Integer, OpNode> byId = new LinkedHashMap<>();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = toInt(row.get("id_explain_plan_property"));
			if (id == null) {
				continue;
			}
			Integer parentId = toInt(row.get("parent_id_explain_plan_property"));
			Map<String, String> conds = new LinkedHashMap<>();
			putCond(conds, "Filter", str(row.get("filter")));
			putCond(conds, "Join Filter", str(row.get("join_filter")));
			putCond(conds, "One-Time Filter", str(row.get("one_time_filter")));
			putCond(conds, "Index Cond", str(row.get("index_cond")));
			putCond(conds, "Hash Cond", str(row.get("hash_cond")));
			putCond(conds, "Merge Cond", str(row.get("merge_cond")));
			putCond(conds, "Cache Key", str(row.get("cache_key")));
			if (rechecks.containsKey(id)) {
				putCond(conds, "Recheck Cond", rechecks.get(id));
			}
			if (tidConds.containsKey(id)) {
				putCond(conds, "TID Cond", tidConds.get(id));
			}
			if (hashKeys.containsKey(id)) {
				putCond(conds, "Hash Key", hashKeys.get(id));
			}
			if (sortKeys.containsKey(id)) {
				putCond(conds, "Sort Key", sortKeys.get(id));
			}
			if (presortedKeys.containsKey(id)) {
				putCond(conds, "Presorted Key", presortedKeys.get(id));
			}
			if (groupKeys.containsKey(id)) {
				putCond(conds, "Group Key", groupKeys.get(id));
			}
			if (samplingMethods.containsKey(id)) {
				putCond(conds, "Sampling Method", samplingMethods.get(id));
			}
			if (samplingParams.containsKey(id)) {
				putCond(conds, "Sampling Parameters", samplingParams.get(id));
			}
			if (repeatableSeeds.containsKey(id)) {
				putCond(conds, "Repeatable Seed", repeatableSeeds.get(id));
			}
			String functionName = functionNames.get(id);
			if (functionName == null) {
				functionName = str(row.get("function_call"));
			}
			OpNode node = new OpNode(id, parentId, str(row.get("node_type")), str(row.get("join_type")),
					str(row.get("parent_relationship")), str(row.get("relation_name")), schemas.get(id),
					str(row.get("alias")), str(row.get("cte_name")), str(row.get("index_name")),
					functionName, conds);
			byId.put(id, node);
		}
		List<OpNode> roots = new ArrayList<>();
		for (OpNode node : byId.values()) {
			if (node.parentId != null && byId.containsKey(node.parentId)) {
				byId.get(node.parentId).children.add(node);
			} else {
				roots.add(node);
			}
		}
		return roots;
	}

	/** Build a tree from an EXPLAIN JSON array/object (for unit tests). */
	public static List<OpNode> treeFromExplainJson(String jsonText) {
		Object parsed;
		try {
			parsed = Jsoner.deserialize(jsonText);
		} catch (Exception e) {
			throw new IllegalArgumentException("Invalid plan JSON", e);
		}
		JsonObject planRoot = unwrapPlanRoot(parsed);
		if (planRoot == null) {
			return List.of();
		}
		List<OpNode> roots = new ArrayList<>();
		int[] nextId = { 1 };
		buildFromJsonNode(planRoot, null, null, nextId, roots, new HashMap<>());
		return roots;
	}

	public static HighlightResult highlight(String sql, List<OpNode> roots, Integer selectedId) {
		if (sql == null || sql.isBlank() || roots == null || roots.isEmpty()) {
			return new HighlightResult(List.of());
		}
		Map<Integer, OpNode> byId = indexById(roots);
		OpNode selected = selectedId == null ? null : byId.get(selectedId);

		String masked = maskCommentsAndLiterals(sql);
		List<Span> spans = new ArrayList<>();

		// Limit is a SQL clause node, not a wrapper: highlight LIMIT/OFFSET/FETCH only.
		if (selected != null && isLimitNode(selected.nodeType)) {
			addLimitClauseSpans(spans, masked);
			return new HighlightResult(mergeSpans(spans, masked));
		}

		Map<String, TokenMark> tokens = new LinkedHashMap<>();
		if (selected != null) {
			if (selected.isJoin()) {
				// PEV-like: primary = join condition only; secondary = aliases used in it.
				collectJoinHighlightTokens(selected, tokens);
			} else {
				collectInteresting(selected, Tone.PRIMARY, tokens, true);
				if (isWrapper(selected.nodeType)) {
					walkWrapperChain(selected, Tone.PRIMARY, tokens);
				}
			}
		}

		// Primary: paint every matching tier. Secondary (join aliases): all matches.
		spans.addAll(matchAllTiers(sql, masked, tokens, Tone.PRIMARY));
		spans.addAll(matchAllTiers(sql, masked, tokens, Tone.SECONDARY));
		spans = mergeSpans(spans, masked);
		return new HighlightResult(spans);
	}

	/**
	 * Paint every specificity tier that yields matches for this tone (PEV-style).
	 */
	private static List<Span> matchAllTiers(String sql, String masked, Map<String, TokenMark> tokens, Tone tone) {
		List<Span> all = new ArrayList<>();
		for (int tier = TIER_COND; tier <= TIER_COLUMN; tier++) {
			for (Map.Entry<String, TokenMark> e : tokens.entrySet()) {
				TokenMark mark = e.getValue();
				if (mark.tone == tone && mark.tier == tier) {
					addMatches(all, sql, masked, e.getKey(), tone, tier);
				}
			}
		}
		return all;
	}

	private static boolean isLimitNode(String nodeType) {
		return nodeType != null && "Limit".equalsIgnoreCase(nodeType.trim());
	}

	private static void addLimitClauseSpans(List<Span> spans, String masked) {
		if (masked == null || masked.isEmpty()) {
			return;
		}
		Matcher m = LIMIT_CLAUSE.matcher(masked);
		while (m.find()) {
			spans.add(new Span(m.start(), m.end(), Tone.PRIMARY));
		}
	}

	/**
	 * Primary = join predicate text; secondary = aliases appearing in that predicate.
	 * Prefer Hash/Merge/Join Filter on the join node; if none (typical Nested Loop),
	 * use Index Cond / Recheck Cond / Filter from the inner tip scan.
	 */
	private static void collectJoinHighlightTokens(OpNode join, Map<String, TokenMark> tokens) {
		List<String> condTexts = new ArrayList<>();
		for (String key : JOIN_COND_KEYS) {
			String raw = join.conds.get(key);
			if (raw != null && !raw.isBlank()) {
				condTexts.add(raw);
			}
		}
		if (condTexts.isEmpty()) {
			OpNode inner = joinInputTip(join, "Inner");
			if (inner == null) {
				inner = joinInputTip(join, "Outer");
			}
			if (inner != null) {
				for (String key : new String[] { "Index Cond", "Recheck Cond", "Filter" }) {
					String raw = inner.conds.get(key);
					if (raw != null && !raw.isBlank()) {
						condTexts.add(raw);
					}
				}
			}
		}
		LinkedHashSet<String> aliases = new LinkedHashSet<>();
		LinkedHashSet<String> columns = new LinkedHashSet<>();
		for (String raw : condTexts) {
			for (String part : splitCommaTopLevel(raw)) {
				for (String variant : conditionVariants(part)) {
					putToken(tokens, variant, Tone.PRIMARY, TIER_COND);
				}
			}
			aliases.addAll(extractJoinAliases(raw));
			columns.addAll(extractConditionColumnNames(raw));
			columns.addAll(extractBareConditionIdentifiers(raw));
		}
		for (String alias : aliases) {
			putToken(tokens, alias, Tone.SECONDARY, TIER_BARE);
		}
		// Columns from the predicate (bare or after table./alias.), e.g. ol_o_id / o_id
		// when Hash Cond is order_line.ol_o_id = oorder.o_id but SQL has ol_o_id = o_id.
		for (String col : columns) {
			if (!aliases.contains(col)) {
				putToken(tokens, col, Tone.SECONDARY, TIER_COLUMN);
			}
		}
	}

	private static OpNode joinInputTip(OpNode join, String relationship) {
		OpNode input = childByRelationship(join, relationship);
		if (input == null) {
			List<OpNode> kids = planInputChildren(join);
			if ("Outer".equalsIgnoreCase(relationship) && !kids.isEmpty()) {
				input = kids.get(0);
			} else if ("Inner".equalsIgnoreCase(relationship) && kids.size() >= 2) {
				input = kids.get(1);
			}
		}
		return descendToScanOrJoin(input);
	}

	/**
	 * Column names after {@code table.} / {@code alias.} — e.g.
	 * {@code order_line.ol_o_id = oorder.o_id} → {@code ol_o_id}, {@code o_id}.
	 */
	static List<String> extractConditionColumnNames(String rawCondition) {
		LinkedHashSet<String> out = new LinkedHashSet<>();
		if (rawCondition == null || rawCondition.isBlank()) {
			return List.of();
		}
		for (String part : splitAndTopLevel(stripOuterParens(rawCondition.trim()))) {
			String noCast = CAST_INLINE.matcher(stripOuterParens(part.trim())).replaceAll("");
			Matcher m = JOIN_COLUMN_AFTER_DOT.matcher(noCast);
			while (m.find()) {
				String col = unwrapQuotedIdent(m.group(1));
				if (col == null || col.isBlank()) {
					continue;
				}
				if (COND_IDENT_STOPWORDS.contains(col.toLowerCase(Locale.ROOT))) {
					continue;
				}
				out.add(col);
			}
		}
		return new ArrayList<>(out);
	}

	/** Drop {@code rel.} / {@code alias.} prefixes so plan quals can match bare SQL columns. */
	static String stripIdentQualifiers(String expr) {
		if (expr == null || expr.isBlank()) {
			return expr;
		}
		return IDENT_QUALIFIER_PREFIX.matcher(expr).replaceAll("");
	}

	/**
	 * Bare identifiers in a condition (not qualifiers of {@code ident.col}), excluding
	 * SQL keywords — e.g. {@code ((ol_w_id = 1) AND (ol_d_id = 1))} → {@code ol_w_id},
	 * {@code ol_d_id}.
	 */
	static List<String> extractBareConditionIdentifiers(String rawCondition) {
		LinkedHashSet<String> out = new LinkedHashSet<>();
		if (rawCondition == null || rawCondition.isBlank()) {
			return List.of();
		}
		for (String part : splitAndTopLevel(stripOuterParens(rawCondition.trim()))) {
			String noCast = CAST_INLINE.matcher(stripOuterParens(part.trim())).replaceAll("");
			// Do not treat pieces of 'string literals' as column names.
			String scrubbed = noCast.replaceAll("'(?:[^']|'')*'", " ");
			Matcher m = BARE_COND_IDENT.matcher(scrubbed);
			while (m.find()) {
				String ident = unwrapQuotedIdent(m.group(1));
				if (ident == null || ident.isBlank()) {
					continue;
				}
				if (COND_IDENT_STOPWORDS.contains(ident.toLowerCase(Locale.ROOT))) {
					continue;
				}
				if (ident.chars().allMatch(Character::isDigit)) {
					continue;
				}
				out.add(ident);
			}
		}
		return new ArrayList<>(out);
	}

	private static String unwrapQuotedIdent(String ident) {
		if (ident == null) {
			return null;
		}
		String a = ident.trim();
		if (a.length() >= 2 && a.startsWith("\"") && a.endsWith("\"")) {
			a = a.substring(1, a.length() - 1);
		}
		return a.isBlank() ? null : a;
	}

	/**
	 * Collect {@code alias} from {@code alias.column} (and quoted forms) in a join
	 * condition — e.g. {@code c.oid = dsc.objoid AND a.attnum = dsc.objsubid}
	 * → {@code c}, {@code dsc}, {@code a}.
	 */
	static List<String> extractJoinAliases(String rawCondition) {
		LinkedHashSet<String> out = new LinkedHashSet<>();
		if (rawCondition == null || rawCondition.isBlank()) {
			return List.of();
		}
		for (String part : splitAndTopLevel(stripOuterParens(rawCondition.trim()))) {
			String noCast = CAST_INLINE.matcher(stripOuterParens(part.trim())).replaceAll("");
			Matcher m = JOIN_ALIAS_QUALIFIER.matcher(noCast);
			while (m.find()) {
				String alias = unwrapQuotedIdent(m.group(1));
				if (alias != null && !isGeneratedAlias(alias)) {
					out.add(alias);
				}
			}
		}
		return new ArrayList<>(out);
	}

	private static void walkWrapperChain(OpNode wrapper, Tone tone, Map<String, TokenMark> tokens) {
		OpNode tip = descendToScanOrJoin(wrapper);
		if (tip == null) {
			return;
		}
		if (tip != null && tip.isJoin()) {
			// Wrapper over a join: same as selecting the join (condition + aliases).
			collectJoinHighlightTokens(tip, tokens);
		} else {
			collectInteresting(tip, tone, tokens, true);
		}
		collectWrapperCondsAlong(wrapper, tip, tone, tokens);
	}

	private static void collectWrapperCondsAlong(OpNode start, OpNode tip, Tone tone, Map<String, TokenMark> tokens) {
		OpNode cur = start;
		Set<Integer> seen = new HashSet<>();
		while (cur != null && seen.add(cur.id)) {
			if (cur != tip) {
				addCondTokens(cur, tone, tokens);
			}
			if (cur == tip) {
				break;
			}
			OpNode next = firstPlanChild(cur);
			if (next == null) {
				break;
			}
			cur = next;
		}
	}

	private static OpNode descendToScanOrJoin(OpNode node) {
		OpNode cur = node;
		Set<Integer> seen = new HashSet<>();
		while (cur != null && seen.add(cur.id)) {
			if (cur.isJoin() || cur.hasRelationOrCte()) {
				return cur;
			}
			if ("Bitmap Heap Scan".equalsIgnoreCase(cur.nodeType)) {
				return cur;
			}
			if ("Append".equalsIgnoreCase(cur.nodeType) || "Merge Append".equalsIgnoreCase(cur.nodeType)) {
				return cur;
			}
			if (!isWrapper(cur.nodeType) && cur.children.isEmpty()) {
				return cur;
			}
			OpNode next = firstPlanChild(cur);
			if (next == null) {
				return cur;
			}
			cur = next;
		}
		return cur;
	}

	private static void collectRelationsUnder(OpNode node, Tone tone, Map<String, TokenMark> tokens) {
		if (node == null) {
			return;
		}
		if (node.hasRelationOrCte()) {
			addRelationTokens(node, tone, tokens);
			addNameToken(node.indexName, tone, tokens);
			addFunctionToken(node.functionName, tone, tokens);
		}
		for (OpNode child : node.children) {
			if (isInitOrSubplan(child)) {
				continue;
			}
			if ("Bitmap Index Scan".equalsIgnoreCase(child.nodeType)
					&& "Bitmap Heap Scan".equalsIgnoreCase(node.nodeType)) {
				continue;
			}
			collectRelationsUnder(child, tone, tokens);
		}
	}

	private static void collectCondsUnder(OpNode node, Tone tone, Map<String, TokenMark> tokens) {
		if (node == null) {
			return;
		}
		addCondTokens(node, tone, tokens);
		for (OpNode child : node.children) {
			if (isInitOrSubplan(child)) {
				continue;
			}
			collectCondsUnder(child, tone, tokens);
		}
	}

	private static void collectInteresting(OpNode node, Tone tone, Map<String, TokenMark> tokens, boolean includeConds) {
		addRelationTokens(node, tone, tokens);
		addNameToken(node.indexName, tone, tokens);
		addFunctionToken(node.functionName, tone, tokens);
		if (includeConds) {
			addCondTokens(node, tone, tokens);
			// Bitmap Heap Scan keeps Index Cond on the child Bitmap Index Scan.
			if (node.nodeType != null && "Bitmap Heap Scan".equalsIgnoreCase(node.nodeType.trim())) {
				for (OpNode child : node.children) {
					if (child != null && child.nodeType != null
							&& "Bitmap Index Scan".equalsIgnoreCase(child.nodeType.trim())) {
						addCondTokens(child, tone, tokens);
						addNameToken(child.indexName, tone, tokens);
					}
				}
			}
		}
	}

	private static void addRelationTokens(OpNode node, Tone tone, Map<String, TokenMark> tokens) {
		String relation = node.relationName;
		String schema = node.schema;
		if (relation != null && relation.contains(".") && schema == null) {
			int dot = relation.lastIndexOf('.');
			schema = relation.substring(0, dot);
			relation = relation.substring(dot + 1);
		}
		String alias = node.alias;
		if (alias != null && isGeneratedAlias(alias)) {
			alias = null;
		}
		// ModifyTable Insert/Update/Delete often sets Alias = Relation Name. Emit a
		// duplicated "rel rel" sentinel so matching anchors to FROM/INTO/UPDATE/… and
		// highlights a single table name (see buildTokenPattern aliasEqualsTable).
		if (relation != null && alias != null && alias.equalsIgnoreCase(relation)) {
			// Unaliased scan / DML target: anchor to FROM/JOIN/INTO, schema form first.
			if (schema != null) {
				putToken(tokens, schema + "." + relation + " " + schema + "." + relation, tone, TIER_QUALIFIED);
			}
			putToken(tokens, relation + " " + relation, tone, TIER_BARE);
		} else if (relation != null && alias != null) {
			if (schema != null) {
				putToken(tokens, schema + "." + relation + " " + alias, tone, TIER_ALIAS);
				putToken(tokens, schema + "." + relation + " AS " + alias, tone, TIER_ALIAS);
			}
			putToken(tokens, relation + " " + alias, tone, TIER_ALIAS);
			putToken(tokens, relation + " AS " + alias, tone, TIER_ALIAS);
			// Used only when no alias form matches.
			if (schema != null) {
				putToken(tokens, schema + "." + relation, tone, TIER_QUALIFIED);
			}
			putToken(tokens, relation, tone, TIER_BARE);
		} else if (relation != null) {
			if (schema != null) {
				putToken(tokens, schema + "." + relation, tone, TIER_QUALIFIED);
			}
			putToken(tokens, relation, tone, TIER_BARE);
		}
		if (node.cteName != null) {
			putToken(tokens, node.cteName, tone, tierForName(node.cteName));
		}
	}

	private static void addCondTokens(OpNode node, Tone tone, Map<String, TokenMark> tokens) {
		boolean addedGroupKey = false;
		boolean addedSortKey = false;
		for (String key : COND_KEYS) {
			String raw = node.conds.get(key);
			if (raw == null || raw.isBlank()) {
				continue;
			}
			if ("Sampling Method".equals(key)) {
				addNameToken(raw, tone, tokens);
				continue;
			}
			if ("Sampling Parameters".equals(key)) {
				addSamplingParamTokens(node, raw, tone, tokens);
				continue;
			}
			if ("Repeatable Seed".equals(key)) {
				addRepeatableSeedTokens(raw, tone, tokens);
				continue;
			}
			if ("Group Key".equals(key)) {
				addedGroupKey = true;
				for (String part : splitCommaTopLevel(raw)) {
					for (String variant : conditionVariants(part)) {
						putToken(tokens, variant, tone, TIER_COND);
					}
				}
				continue;
			}
			if ("Sort Key".equals(key) || "Presorted Key".equals(key)) {
				if ("Sort Key".equals(key)) {
					addedSortKey = true;
				}
				for (String part : splitCommaTopLevel(raw)) {
					for (String variant : sortKeyVariants(part)) {
						putToken(tokens, variant, tone, TIER_COND);
					}
				}
				continue;
			}
			for (String part : splitCommaTopLevel(raw)) {
				for (String variant : conditionVariants(part)) {
					putToken(tokens, variant, tone, TIER_COND);
				}
				// Planner may rewrite/qualify cols; still paint column names used in SQL.
				// TIER_COLUMN matches bare col and alias.col (Index Cond often omits alias).
				for (String ident : extractBareConditionIdentifiers(part)) {
					putToken(tokens, ident, tone, TIER_COLUMN);
				}
				for (String col : extractConditionColumnNames(part)) {
					putToken(tokens, col, tone, TIER_COLUMN);
				}
			}
		}
		if (addedGroupKey) {
			putToken(tokens, "GROUP BY", tone, TIER_COND);
		}
		// PEV paints ORDER BY for Sort, but not Incremental Sort.
		if (addedSortKey && node.nodeType != null
				&& "Sort".equalsIgnoreCase(node.nodeType.trim())) {
			putToken(tokens, "ORDER BY", tone, TIER_COND);
		}
	}

	private static void addSamplingParamTokens(OpNode node, String raw, Tone tone, Map<String, TokenMark> tokens) {
		String method = node.conds.get("Sampling Method");
		if (method == null || method.isBlank()) {
			return;
		}
		for (String part : splitCommaTopLevel(raw)) {
			String num = extractNumericLiteral(part);
			if (num == null) {
				continue;
			}
			// Prefer "SYSTEM (10)" / "BERNOULLI (15)" over bare numbers (too noisy in SQL).
			putToken(tokens, method + " (" + num + ")", tone, TIER_COND);
		}
	}

	private static void addRepeatableSeedTokens(String raw, Tone tone, Map<String, TokenMark> tokens) {
		String num = extractNumericLiteral(raw);
		if (num == null) {
			for (String variant : conditionVariants(raw)) {
				putToken(tokens, variant, tone, TIER_COND);
			}
			return;
		}
		putToken(tokens, "REPEATABLE (" + num + ")", tone, TIER_COND);
		putToken(tokens, "REPEATABLE(" + num + ")", tone, TIER_COND);
	}

	static List<String> sortKeyVariants(String raw) {
		LinkedHashSet<String> out = new LinkedHashSet<>();
		if (raw == null) {
			return List.of();
		}
		String base = stripOuterParens(raw.trim());
		if (base.isEmpty()) {
			return List.of();
		}
		out.add(base);
		String noCast = CAST_SUFFIX.matcher(base).replaceAll("").trim();
		out.add(noCast);
		String noOrder = stripOrderSuffix(noCast);
		out.add(noOrder);
		out.add(stripOrderSuffix(base));
		out.removeIf(s -> s == null || s.isBlank());
		return new ArrayList<>(out);
	}

	static String stripOrderSuffix(String s) {
		if (s == null) {
			return null;
		}
		String cur = s.trim();
		boolean changed;
		do {
			changed = false;
			Matcher order = ORDER_SUFFIX.matcher(cur);
			if (order.find()) {
				cur = cur.substring(0, order.start()).trim();
				changed = true;
				continue;
			}
			Matcher nulls = NULLS_SUFFIX.matcher(cur);
			if (nulls.find()) {
				cur = cur.substring(0, nulls.start()).trim();
				changed = true;
			}
		} while (changed);
		return cur;
	}

	static String extractNumericLiteral(String raw) {
		if (raw == null) {
			return null;
		}
		String t = stripOuterParens(raw.trim());
		if (t.isEmpty()) {
			return null;
		}
		t = CAST_SUFFIX.matcher(t).replaceAll("").trim();
		if ((t.startsWith("'") && t.endsWith("'")) || (t.startsWith("\"") && t.endsWith("\""))) {
			t = t.substring(1, t.length() - 1).trim();
		}
		Matcher m = QUOTED_NUMERIC.matcher(t);
		if (m.matches()) {
			return m.group(1);
		}
		if (t.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?")) {
			return t;
		}
		return null;
	}

	private static void addNameToken(String name, Tone tone, Map<String, TokenMark> tokens) {
		if (name == null || name.isBlank() || isGeneratedAlias(name)) {
			return;
		}
		putToken(tokens, name, tone, tierForName(name));
	}

	/** PEV matches {@code Function Name} as {@code name\s*(}. */
	private static void addFunctionToken(String name, Tone tone, Map<String, TokenMark> tokens) {
		if (name == null || name.isBlank() || isGeneratedAlias(name)) {
			return;
		}
		putToken(tokens, name.trim() + "(", tone, tierForName(name));
	}

	private static int tierForName(String name) {
		return name != null && name.indexOf('.') >= 0 ? TIER_QUALIFIED : TIER_BARE;
	}

	private static void putToken(Map<String, TokenMark> tokens, String token, Tone tone, int tier) {
		if (token == null) {
			return;
		}
		String t = token.trim();
		if (t.isEmpty()) {
			return;
		}
		TokenMark existing = tokens.get(t);
		if (existing == null) {
			tokens.put(t, new TokenMark(tone, tier));
			return;
		}
		if (existing.tone == Tone.PRIMARY && tone != Tone.PRIMARY) {
			return;
		}
		if (tone == Tone.PRIMARY && existing.tone != Tone.PRIMARY) {
			tokens.put(t, new TokenMark(Tone.PRIMARY, Math.min(existing.tier, tier)));
			return;
		}
		if (tier < existing.tier) {
			tokens.put(t, new TokenMark(existing.tone, tier));
		}
	}

	static List<String> conditionVariants(String raw) {
		LinkedHashSet<String> out = new LinkedHashSet<>();
		String base = stripOuterParens(raw.trim());
		if (base.isEmpty()) {
			return List.of();
		}
		for (String conjunct : splitAndTopLevel(base)) {
			String c = stripOuterParens(conjunct.trim());
			if (c.isEmpty()) {
				continue;
			}
			String noCast = CAST_SUFFIX.matcher(c).replaceAll("");
			out.add(c);
			out.add(noCast);
			// Plan often qualifies cols (order_line.ol_o_id); SQL may use bare ol_o_id.
			String dequalified = stripIdentQualifiers(noCast).trim();
			if (!dequalified.isEmpty() && !dequalified.equals(noCast)) {
				out.add(dequalified);
			}
			for (String form : new String[] { noCast, dequalified }) {
				if (form == null || form.isBlank()) {
					continue;
				}
				Matcher m = BINARY_CMP.matcher(form);
				if (m.matches()) {
					// Postgres Index Cond often wraps cols: (attributeid) = 'x'
					String left = stripOuterParens(m.group(1).trim());
					String op = m.group(2).trim();
					String right = stripOuterParens(m.group(3).trim());
					String mirrored = mirrorOp(op);
					out.add(left + " " + op + " " + right);
					out.add(right + " " + mirrored + " " + left);
				}
			}
		}
		out.removeIf(s -> s == null || s.isBlank());
		return new ArrayList<>(out);
	}

	private static String mirrorOp(String op) {
		switch (op) {
		case "<":
			return ">";
		case ">":
			return "<";
		case "<=":
			return ">=";
		case ">=":
			return "<=";
		default:
			return op;
		}
	}

	static String stripOuterParens(String s) {
		String cur = s.trim();
		while (cur.length() >= 2 && cur.charAt(0) == '(' && cur.charAt(cur.length() - 1) == ')') {
			if (!balancedParens(cur.substring(1, cur.length() - 1))) {
				break;
			}
			cur = cur.substring(1, cur.length() - 1).trim();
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

	private static List<String> splitAndTopLevel(String s) {
		return splitTopLevel(s, "AND");
	}

	private static List<String> splitCommaTopLevel(String s) {
		List<String> parts = new ArrayList<>();
		int depth = 0;
		boolean inSingle = false;
		StringBuilder cur = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\'' && !inSingle) {
				inSingle = true;
				cur.append(c);
				continue;
			}
			if (c == '\'' && inSingle) {
				inSingle = false;
				cur.append(c);
				continue;
			}
			if (!inSingle) {
				if (c == '(') {
					depth++;
				} else if (c == ')') {
					depth--;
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

	private static List<String> splitTopLevel(String s, String keyword) {
		List<String> parts = new ArrayList<>();
		Pattern kw = Pattern.compile("(?i)\\s+" + Pattern.quote(keyword) + "\\s+");
		Matcher m = kw.matcher(s);
		int depth = 0;
		boolean inSingle = false;
		int start = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\'' && !inSingle) {
				inSingle = true;
			} else if (c == '\'' && inSingle) {
				inSingle = false;
			} else if (!inSingle) {
				if (c == '(') {
					depth++;
				} else if (c == ')') {
					depth--;
				}
			}
			if (!inSingle && depth == 0 && m.find(i) && m.start() == i) {
				parts.add(s.substring(start, m.start()).trim());
				start = m.end();
				i = m.end() - 1;
			}
		}
		parts.add(s.substring(start).trim());
		return parts;
	}

	static String maskCommentsAndLiterals(String sql) {
		char[] chars = sql.toCharArray();
		int i = 0;
		while (i < chars.length) {
			if (i + 1 < chars.length && chars[i] == '-' && chars[i + 1] == '-') {
				while (i < chars.length && chars[i] != '\n') {
					chars[i++] = ' ';
				}
				continue;
			}
			if (i + 1 < chars.length && chars[i] == '/' && chars[i + 1] == '*') {
				chars[i++] = ' ';
				chars[i++] = ' ';
				while (i + 1 < chars.length && !(chars[i] == '*' && chars[i + 1] == '/')) {
					chars[i++] = ' ';
				}
				if (i + 1 < chars.length) {
					chars[i++] = ' ';
					chars[i++] = ' ';
				}
				continue;
			}
			if (chars[i] == '\'') {
				chars[i++] = ' ';
				while (i < chars.length) {
					if (chars[i] == '\'' && i + 1 < chars.length && chars[i + 1] == '\'') {
						chars[i++] = ' ';
						chars[i++] = ' ';
						continue;
					}
					if (chars[i] == '\'') {
						chars[i++] = ' ';
						break;
					}
					chars[i++] = ' ';
				}
				continue;
			}
			if (chars[i] == '$') {
				int tagEnd = i + 1;
				while (tagEnd < chars.length && chars[tagEnd] != '$'
						&& (Character.isLetterOrDigit(chars[tagEnd]) || chars[tagEnd] == '_')) {
					tagEnd++;
				}
				if (tagEnd < chars.length && chars[tagEnd] == '$') {
					String tag = sql.substring(i, tagEnd + 1);
					int close = sql.indexOf(tag, tagEnd + 1);
					if (close >= 0) {
						for (int j = i; j < close + tag.length(); j++) {
							chars[j] = ' ';
						}
						i = close + tag.length();
						continue;
					}
				}
			}
			i++;
		}
		return new String(chars);
	}

	private static void addMatches(List<Span> spans, String sql, String masked, String token, Tone tone,
			int tier) {
		if (token == null || token.isBlank()) {
			return;
		}
		String needle = token.trim();
		Pattern pattern;
		if (tier == TIER_COND && needle.endsWith("(") && needle.length() > 1) {
			// Function Name: require the opening paren like PEV (`name\s*\(`).
			String fn = needle.substring(0, needle.length() - 1).trim();
			pattern = Pattern.compile("(?i)\\b" + identRx(fn) + "\\s*\\(");
		} else if (tier == TIER_COND && needle.indexOf('(') >= 0) {
			// Structured clauses we emit with parens (SYSTEM (10), REPEATABLE (42)).
			pattern = buildTokenPattern(needle, false);
		} else if (tier == TIER_COND) {
			// PEV expressionPattern: tolerate casts/parens/quotes/whitespace differences.
			pattern = expressionPattern(needle);
		} else if (tier == TIER_COLUMN && isSimpleIdentifier(needle)) {
			// Condition columns: match bare col and the col in alias.col / table.col.
			pattern = Pattern.compile("(?i)(?<![\\w$])" + identRx(needle) + "(?![\\w$])");
		} else if (tone == Tone.SECONDARY && tier == TIER_BARE && isSimpleIdentifier(needle)) {
			// Join aliases: paint standalone alias and alias.column qualifier uses.
			pattern = Pattern.compile("(?i)(?<![\\w$.\"])" + identRx(needle) + "(?![\\w$])");
		} else {
			boolean aliasEqualsTable = false;
			String[] parts = needle.split("\\s+");
			if (parts.length == 2 && parts[0].equalsIgnoreCase(parts[1])) {
				aliasEqualsTable = true;
			}
			pattern = buildTokenPattern(needle, aliasEqualsTable);
		}
		Matcher m = pattern.matcher(masked);
		while (m.find()) {
			if (m.start() == m.end()) {
				continue;
			}
			spans.add(new Span(m.start(), m.end(), tone));
		}
	}

	/**
	 * PEV-faithful expression matcher: strip casts, tokenize, join with flexible
	 * {@code [\s()"]*} so plan text can match user SQL despite formatting differences.
	 */
	static Pattern expressionPattern(String expr) {
		if (expr == null || expr.isBlank()) {
			return NEVER_MATCH;
		}
		String stripped = CAST_INLINE.matcher(expr).replaceAll("");
		List<String> tokens = tokenizeExpression(stripped);
		if (tokens.isEmpty() || tokens.size() > 40) {
			return NEVER_MATCH;
		}
		StringBuilder body = new StringBuilder();
		for (int i = 0; i < tokens.size(); i++) {
			if (i > 0) {
				body.append("[\\s()\"]*");
			}
			String t = tokens.get(i);
			if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
				t = t.substring(1, t.length() - 1);
			}
			body.append(Pattern.quote(t));
		}
		String first = tokens.get(0);
		String last = tokens.get(tokens.size() - 1);
		String start = startsWithWordChar(first) ? "\\b" : "";
		String end = endsWithWordChar(last) ? "\\b" : "";
		return Pattern.compile("(?i)" + start + body + end);
	}

	static List<String> tokenizeExpression(String expr) {
		List<String> tokens = new ArrayList<>();
		if (expr == null || expr.isBlank()) {
			return tokens;
		}
		Matcher m = EXPR_TOKEN.matcher(expr);
		while (m.find()) {
			tokens.add(m.group());
		}
		return tokens;
	}

	private static boolean isSimpleIdentifier(String token) {
		if (token == null || token.isBlank()) {
			return false;
		}
		String t = token.trim();
		if (t.indexOf('.') >= 0 || t.indexOf(' ') >= 0 || t.indexOf('(') >= 0) {
			return false;
		}
		return t.matches("(?:\"[^\"]+\"|[A-Za-z_][\\w$]*)");
	}

	private static boolean startsWithWordChar(String token) {
		if (token == null || token.isEmpty()) {
			return false;
		}
		char c = token.charAt(0);
		return Character.isLetterOrDigit(c) || c == '_' || c == '"';
	}

	private static boolean endsWithWordChar(String token) {
		if (token == null || token.isEmpty()) {
			return false;
		}
		String bare = token;
		if (bare.length() >= 2 && bare.startsWith("\"") && bare.endsWith("\"")) {
			bare = bare.substring(1, bare.length() - 1);
		}
		if (bare.isEmpty()) {
			return false;
		}
		char c = bare.charAt(bare.length() - 1);
		return Character.isLetterOrDigit(c) || c == '_' || c == '"';
	}

	private static Pattern buildTokenPattern(String token, boolean aliasEqualsTable) {
		String trimmed = token.trim();
		StringBuilder rx = new StringBuilder();
		String[] bits = trimmed.split("\\s+");
		if (aliasEqualsTable) {
			// Sentinel token is "rel rel" / "schema.rel schema.rel", but SQL has one name
			// after INTO/FROM/UPDATE/… (e.g. INSERT INTO peps_demo_dml …).
			// Include TABLE for PostgreSQL "TABLE rel" (SELECT * FROM rel shorthand).
			rx.append("(?i)(?<=(?:\\bFROM|\\bJOIN|,|\\bONLY|\\bUPDATE|\\bINTO|\\bUSING|\\bTABLE)\\s+)");
			appendIdentOrDotted(rx, bits[0]);
			rx.append("(?![\\w$])(?!\\s*\\.)");
			return Pattern.compile(rx.toString());
		}
		// "rel alias" / "rel AS alias" without schema must still match schema-qualified SQL
		// (FROM pg_catalog.pg_proc x) when Schema was missing on the operator.
		boolean relationAlias = isRelationAliasToken(bits);
		rx.append(relationAlias ? "(?i)(?<![\\w$\"])" : "(?i)(?<![\\w$.\"])");
		boolean firstAtom = true;
		for (int i = 0; i < bits.length; i++) {
			if (i > 0) {
				rx.append("\\s+");
			}
			String bit = bits[i];
			if ("AS".equalsIgnoreCase(bit)) {
				rx.append("AS");
				firstAtom = false;
				continue;
			}
			if (bit.matches("[=<>!]+")) {
				rx.append(Pattern.quote(bit));
				firstAtom = false;
				continue;
			}
			if (firstAtom && relationAlias && !bit.contains(".")) {
				rx.append("(?:[A-Za-z_][\\w$]*\\s*\\.\\s*)?");
			}
			appendIdentOrDotted(rx, bit);
			firstAtom = false;
		}
		rx.append("(?![\\w$])(?!\\s*\\.)");
		return Pattern.compile(rx.toString());
	}

	/** True for tokens like {@code pg_proc x} or {@code pg_proc AS x}. */
	private static boolean isRelationAliasToken(String[] bits) {
		if (bits == null) {
			return false;
		}
		if (bits.length == 2) {
			return !bits[0].isEmpty() && !bits[1].isEmpty() && !"AS".equalsIgnoreCase(bits[0]);
		}
		return bits.length == 3 && "AS".equalsIgnoreCase(bits[1]);
	}

	private static void appendIdentOrDotted(StringBuilder rx, String bit) {
		if (bit.contains(".")) {
			String[] dotted = bit.split("\\.", -1);
			for (int d = 0; d < dotted.length; d++) {
				if (d > 0) {
					rx.append("\\s*\\.\\s*");
				}
				rx.append(identRx(dotted[d]));
			}
		} else {
			rx.append(identRx(bit));
		}
	}

	private static String identRx(String ident) {
		String bare = ident;
		if (bare.length() >= 2 && bare.startsWith("\"") && bare.endsWith("\"")) {
			bare = bare.substring(1, bare.length() - 1);
		}
		return "(?:\"?" + Pattern.quote(bare) + "\"?)";
	}

	private static List<Span> mergeSpans(List<Span> spans) {
		return mergeSpans(spans, null);
	}

	/**
	 * Merge overlapping spans; when {@code sqlOrMasked} is provided, also merge
	 * adjacent spans separated only by whitespace (PEV: GROUP BY + key reads as one).
	 */
	private static List<Span> mergeSpans(List<Span> spans, String sqlOrMasked) {
		if (spans.isEmpty()) {
			return spans;
		}
		List<Span> sorted = new ArrayList<>(spans);
		sorted.sort(Comparator
				.comparingInt((Span s) -> s.start)
				.thenComparingInt(s -> s.end)
				.thenComparing(s -> s.tone == Tone.PRIMARY ? 0 : 1));
		List<Span> out = new ArrayList<>();
		for (Span s : sorted) {
			boolean absorbed = false;
			for (int i = 0; i < out.size(); i++) {
				Span e = out.get(i);
				if (overlapsOrWhitespaceAdjacent(e, s, sqlOrMasked)) {
					Tone tone = e.tone == Tone.PRIMARY || s.tone == Tone.PRIMARY ? Tone.PRIMARY : Tone.SECONDARY;
					out.set(i, new Span(Math.min(e.start, s.start), Math.max(e.end, s.end), tone));
					absorbed = true;
					break;
				}
			}
			if (!absorbed) {
				out.add(s);
			}
		}
		out.sort(Comparator.comparingInt((Span s) -> s.start).thenComparingInt(s -> s.end));
		return out;
	}

	private static boolean overlaps(Span a, Span b) {
		return a.start < b.end && b.start < a.end;
	}

	private static boolean overlapsOrWhitespaceAdjacent(Span a, Span b, String text) {
		if (overlaps(a, b) || a.end == b.start || b.end == a.start) {
			return true;
		}
		if (text == null || text.isEmpty()) {
			return false;
		}
		Span earlier = a.start <= b.start ? a : b;
		Span later = a.start <= b.start ? b : a;
		if (earlier.end > later.start || later.start > text.length()) {
			return false;
		}
		for (int i = earlier.end; i < later.start; i++) {
			if (!Character.isWhitespace(text.charAt(i))) {
				return false;
			}
		}
		return earlier.end < later.start;
	}

	private static OpNode childByRelationship(OpNode parent, String rel) {
		for (OpNode child : parent.children) {
			if (rel.equalsIgnoreCase(child.parentRelationship) && !isInitOrSubplan(child)) {
				return child;
			}
		}
		return null;
	}

	private static List<OpNode> planInputChildren(OpNode parent) {
		List<OpNode> out = new ArrayList<>();
		for (OpNode child : parent.children) {
			if (!isInitOrSubplan(child)) {
				out.add(child);
			}
		}
		return out;
	}

	private static OpNode firstPlanChild(OpNode parent) {
		List<OpNode> kids = planInputChildren(parent);
		return kids.isEmpty() ? null : kids.get(0);
	}

	private static boolean isInitOrSubplan(OpNode node) {
		if (node == null) {
			return false;
		}
		String rel = node.parentRelationship;
		if (rel != null) {
			String r = rel.toLowerCase(Locale.ROOT);
			if (r.contains("initplan") || r.contains("subplan")) {
				return true;
			}
		}
		String type = node.nodeType;
		return type != null && ("With CTE".equalsIgnoreCase(type) || type.toLowerCase(Locale.ROOT).contains("initplan"));
	}

	private static boolean isWrapper(String nodeType) {
		if (nodeType == null) {
			return false;
		}
		for (String w : WRAPPERS) {
			if (w.equalsIgnoreCase(nodeType)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isGeneratedAlias(String alias) {
		if (alias == null) {
			return true;
		}
		String a = alias.trim();
		return a.startsWith("*") || "unnamed_subquery".equalsIgnoreCase(a);
	}

	private static Map<Integer, OpNode> indexById(List<OpNode> roots) {
		Map<Integer, OpNode> map = new HashMap<>();
		for (OpNode root : roots) {
			indexWalk(root, map);
		}
		return map;
	}

	private static void indexWalk(OpNode node, Map<Integer, OpNode> map) {
		map.put(node.id, node);
		for (OpNode child : node.children) {
			indexWalk(child, map);
		}
	}

	private static Map<Integer, String> loadPropertyMap(int idExplainPlan, String operatorName) {
		Map<Integer, String> map = new HashMap<>();
		JsonArray rows = Database.rows(""
				+ "select parent_id_explain_plan_property as op_id, operator_value\n"
				+ "from explain_plan_properties\n"
				+ "where id_explain_plan = " + idExplainPlan + "\n"
				+ "and operator_name = '" + operatorName.replace("'", "''") + "'\n"
				+ "and operator_value is not null;");
		if (rows == null) {
			return map;
		}
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer opId = toInt(row.get("op_id"));
			String value = str(row.get("operator_value"));
			if (opId != null && value != null && !value.isBlank()) {
				map.put(opId, value);
			}
		}
		return map;
	}

	/**
	 * Array EXPLAIN fields (Sort Key, etc.) are stored as a parent property row whose
	 * children use {@code operator_name} for each element value.
	 */
	private static Map<Integer, String> loadArrayPropertyJoined(int idExplainPlan, String operatorName) {
		Map<Integer, List<String>> lists = new LinkedHashMap<>();
		String escaped = operatorName.replace("'", "''");
		JsonArray rows = Database.rows(""
				+ "select p.parent_id_explain_plan_property as op_id,\n"
				+ "coalesce(nullif(trim(c.operator_value), ''), c.operator_name) as expr\n"
				+ "from explain_plan_properties p\n"
				+ "join explain_plan_properties c\n"
				+ "  on c.id_explain_plan = p.id_explain_plan\n"
				+ " and c.parent_id_explain_plan_property = p.id_explain_plan_property\n"
				+ "where p.id_explain_plan = " + idExplainPlan + "\n"
				+ "and p.operator_name = '" + escaped + "'\n"
				+ "order by c.id_explain_plan_property;");
		if (rows == null) {
			return Map.of();
		}
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer opId = toInt(row.get("op_id"));
			String expr = str(row.get("expr"));
			if (opId == null || expr == null || expr.isBlank()) {
				continue;
			}
			lists.computeIfAbsent(opId, k -> new ArrayList<>()).add(expr);
		}
		Map<Integer, String> map = new HashMap<>();
		for (Map.Entry<Integer, List<String>> e : lists.entrySet()) {
			map.put(e.getKey(), String.join(", ", e.getValue()));
		}
		return map;
	}

	private static JsonObject unwrapPlanRoot(Object parsed) {
		if (parsed instanceof JsonArray) {
			JsonArray arr = (JsonArray) parsed;
			if (arr.isEmpty()) {
				return null;
			}
			Object first = arr.get(0);
			if (first instanceof JsonObject) {
				JsonObject obj = (JsonObject) first;
				Object plan = obj.get("Plan");
				if (plan instanceof JsonObject) {
					return (JsonObject) plan;
				}
				return obj;
			}
		} else if (parsed instanceof JsonObject) {
			JsonObject obj = (JsonObject) parsed;
			Object plan = obj.get("Plan");
			if (plan instanceof JsonObject) {
				return (JsonObject) plan;
			}
			return obj;
		}
		return null;
	}

	private static void buildFromJsonNode(JsonObject node, Integer parentId, String parentRel, int[] nextId,
			List<OpNode> roots, Map<Integer, OpNode> byId) {
		int id = nextId[0]++;
		Map<String, String> conds = new LinkedHashMap<>();
		for (String key : COND_KEYS) {
			Object v = node.get(key);
			if (v != null) {
				putCond(conds, key, jsonValueToCondString(v));
			}
		}
		String relation = str(node.get("Relation Name"));
		String schema = str(node.get("Schema"));
		String alias = str(node.get("Alias"));
		String cte = str(node.get("CTE Name"));
		String index = str(node.get("Index Name"));
		String function = str(node.get("Function Name"));
		if (function == null) {
			function = str(node.get("Table Function Name"));
		}
		OpNode op = new OpNode(id, parentId, str(node.get("Node Type")), str(node.get("Join Type")),
				parentRel, relation, schema, alias, cte, index, function, conds);
		byId.put(id, op);
		if (parentId == null) {
			roots.add(op);
		} else if (byId.containsKey(parentId)) {
			byId.get(parentId).children.add(op);
		}

		Object plans = node.get("Plans");
		if (plans instanceof JsonArray) {
			JsonArray kids = (JsonArray) plans;
			for (int i = 0; i < kids.size(); i++) {
				Object kid = kids.get(i);
				if (kid instanceof JsonObject) {
					JsonObject child = (JsonObject) kid;
					String rel = str(child.get("Parent Relationship"));
					buildFromJsonNode(child, id, rel, nextId, roots, byId);
				}
			}
		}
	}

	private static void putCond(Map<String, String> conds, String key, String value) {
		if (value != null && !value.isBlank() && !"null".equalsIgnoreCase(value)) {
			conds.put(key, value);
		}
	}

	private static String jsonValueToCondString(Object v) {
		if (v instanceof JsonArray) {
			JsonArray arr = (JsonArray) v;
			List<String> parts = new ArrayList<>();
			for (int i = 0; i < arr.size(); i++) {
				Object el = arr.get(i);
				if (el == null) {
					continue;
				}
				String s = String.valueOf(el).trim();
				if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) {
					parts.add(s);
				}
			}
			return String.join(", ", parts);
		}
		return String.valueOf(v);
	}

	private static String blankToNull(String s) {
		if (s == null) {
			return null;
		}
		String t = s.trim();
		return t.isEmpty() || "null".equalsIgnoreCase(t) ? null : t;
	}

	private static String str(Object o) {
		if (o == null) {
			return null;
		}
		String s = String.valueOf(o);
		return blankToNull(s);
	}

	private static Integer toInt(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof Number) {
			return ((Number) o).intValue();
		}
		try {
			return Integer.valueOf(String.valueOf(o));
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
