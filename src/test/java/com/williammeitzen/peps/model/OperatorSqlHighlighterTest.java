package com.williammeitzen.peps.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.williammeitzen.peps.model.OperatorSqlHighlighter.HighlightResult;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.OpNode;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Span;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Tone;

class OperatorSqlHighlighterTest {

	private static String sampleSql;
	private static String sampleJson;
	private static List<OpNode> roots;

	@BeforeAll
	static void loadSample() throws Exception {
		sampleSql = readResource("/samples/sample-json-explain.sql");
		sampleJson = readResource("/samples/sample-json-explain.json");
		roots = OperatorSqlHighlighter.treeFromExplainJson(sampleJson);
		assertFalse(roots.isEmpty(), "sample plan tree should not be empty");
	}

	@Test
	void joinTwelveHighlightsDerivationAndVt1NotVt2() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, join12.id);
		assertTrue(hasPrimaryCovering(result, sampleSql, "mgd.all_cellline_derivation d")
				|| hasPrimaryCovering(result, sampleSql, "all_cellline_derivation d"),
				"expected derivation d primary");
		assertTrue(hasPrimaryCovering(result, sampleSql, "mgd.voc_term vt1")
				|| hasPrimaryCovering(result, sampleSql, "voc_term vt1"),
				"expected voc_term vt1 primary");
		assertFalse(hasAnyCovering(result, sampleSql, "voc_term vt2"),
				"vt2 should not highlight for join 12");
	}

	@Test
	void joinElevenHighlightsVt2PrimaryAndNestedSecondary() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		OpNode join11 = parentOf(join12);
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, join11.id);
		assertTrue(hasPrimaryCovering(result, sampleSql, "mgd.voc_term vt2")
				|| hasPrimaryCovering(result, sampleSql, "voc_term vt2"),
				"expected vt2 primary for join 11");
		assertTrue(hasSecondaryCovering(result, sampleSql, "all_cellline_derivation d")
				|| hasSecondaryCovering(result, sampleSql, "mgd.all_cellline_derivation d"),
				"expected nested derivation secondary");
		assertTrue(hasSecondaryCovering(result, sampleSql, "voc_term vt1")
				|| hasSecondaryCovering(result, sampleSql, "mgd.voc_term vt1"),
				"expected nested vt1 secondary");
	}

	@Test
	void indexCondMatchesSwappedOperands() {
		OpNode indexScan = findIndexScan("voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, indexScan.id);
		assertTrue(hasAnyCovering(result, sampleSql, "d._creator_key = vt1._term_key")
				|| hasAnyCovering(result, sampleSql, "vt1._term_key = d._creator_key"),
				"Index Cond should match SQL ON clause (operand order flexible)");
	}

	@Test
	void aliasInsideCommentDoesNotMatch() {
		String sql = "SELECT 1 -- mgd.voc_term vt1\nFROM mgd.other o";
		OpNode indexScan = findIndexScan("voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight(sql, roots, indexScan.id);
		assertFalse(hasAnyCovering(result, sql, "voc_term vt1"),
				"comment should be masked");
	}

	@Test
	void emptySqlYieldsNoSpans() {
		OpNode join12 = findJoinWithInputs("all_cellline_derivation", "voc_term", "vt1");
		HighlightResult result = OperatorSqlHighlighter.highlight("   ", roots, join12.id);
		assertTrue(result.spans.isEmpty());
	}

	@Test
	void nullSelectionYieldsNoSpans() {
		HighlightResult result = OperatorSqlHighlighter.highlight(sampleSql, roots, null);
		assertTrue(result.spans.isEmpty());
	}

	@Test
	void conditionVariantsStripParensAndSwap() {
		List<String> variants = OperatorSqlHighlighter.conditionVariants(
				"(vt1._term_key = d._creator_key)");
		assertTrue(variants.stream().anyMatch(v -> v.contains("d._creator_key = vt1._term_key")
				|| v.replace(" ", "").contains("d._creator_key=vt1._term_key")));
	}

	@Test
	void anonymizedSqlStillMatches() {
		PlanAnonymizer.Result anon = PlanAnonymizer.anonymize("", "", sampleSql, sampleJson, true);
		List<OpNode> anonRoots = OperatorSqlHighlighter.treeFromExplainJson(anon.plan);
		OpNode nl = findFirstNestedLoop(anonRoots);
		HighlightResult result = OperatorSqlHighlighter.highlight(anon.sql, anonRoots, nl.id);
		assertFalse(result.spans.isEmpty(), "anonymized join should still highlight table spans");
	}

	private static OpNode findFirstNestedLoop(List<OpNode> roots) {
		return walkFind(roots, n -> n.isJoin() && n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("nested"));
	}

	private static OpNode findJoinWithInputs(String leftRelation, String rightRelation, String rightAlias) {
		return findJoinWithInputs(roots, leftRelation, rightRelation, rightAlias);
	}

	private static OpNode findJoinWithInputs(List<OpNode> tree, String leftRelation, String rightRelation,
			String rightAlias) {
		OpNode found = walkFind(tree, n -> {
			if (!n.isJoin()) {
				return false;
			}
			OpNode left = childRel(n, "Outer");
			OpNode right = childRel(n, "Inner");
			if (left == null || right == null) {
				return false;
			}
			OpNode leftScan = tip(left);
			OpNode rightScan = tip(right);
			if (leftScan == null || rightScan == null) {
				return false;
			}
			boolean leftOk = leftRelation == null
					|| (leftScan.relationName != null
							&& leftScan.relationName.toLowerCase(Locale.ROOT).contains(leftRelation.toLowerCase(Locale.ROOT)));
			boolean rightOk = rightRelation == null
					|| (rightScan.relationName != null
							&& rightScan.relationName.toLowerCase(Locale.ROOT).contains(rightRelation.toLowerCase(Locale.ROOT)));
			boolean aliasOk = rightAlias == null
					|| (rightScan.alias != null && rightScan.alias.equalsIgnoreCase(rightAlias));
			return leftOk && rightOk && aliasOk;
		});
		assertTrue(found != null, "join with inputs not found");
		return found;
	}

	private static OpNode findIndexScan(String relation, String alias) {
		OpNode found = walkFind(roots, n -> n.nodeType != null
				&& n.nodeType.toLowerCase(Locale.ROOT).contains("index scan")
				&& n.relationName != null
				&& n.relationName.toLowerCase(Locale.ROOT).contains(relation.toLowerCase(Locale.ROOT))
				&& alias.equalsIgnoreCase(n.alias));
		assertTrue(found != null, "index scan not found");
		return found;
	}

	private static OpNode parentOf(OpNode child) {
		OpNode found = walkFind(roots, n -> n.children.contains(child));
		assertTrue(found != null, "parent not found");
		return found;
	}

	private static OpNode childRel(OpNode parent, String rel) {
		for (OpNode c : parent.children) {
			if (rel.equalsIgnoreCase(c.parentRelationship)) {
				return c;
			}
		}
		return null;
	}

	private static OpNode tip(OpNode node) {
		OpNode cur = node;
		for (int i = 0; i < 8 && cur != null; i++) {
			if (cur.hasRelationOrCte() || cur.isJoin()) {
				return cur;
			}
			cur = cur.children.isEmpty() ? null : cur.children.get(0);
		}
		return cur;
	}

	private interface Pred {
		boolean test(OpNode n);
	}

	private static OpNode walkFind(List<OpNode> roots, Pred pred) {
		for (OpNode root : roots) {
			OpNode found = walkFind(root, pred);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static OpNode walkFind(OpNode node, Pred pred) {
		if (pred.test(node)) {
			return node;
		}
		for (OpNode child : node.children) {
			OpNode found = walkFind(child, pred);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static boolean hasPrimaryCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, Tone.PRIMARY);
	}

	private static boolean hasSecondaryCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, Tone.SECONDARY);
	}

	private static boolean hasAnyCovering(HighlightResult result, String sql, String needle) {
		return hasCovering(result, sql, needle, null);
	}

	private static boolean hasCovering(HighlightResult result, String sql, String needle, Tone tone) {
		String lowerSql = sql.toLowerCase(Locale.ROOT);
		String lowerNeedle = needle.toLowerCase(Locale.ROOT);
		int idx = lowerSql.indexOf(lowerNeedle);
		if (idx < 0) {
			return false;
		}
		int end = idx + needle.length();
		for (Span span : result.spans) {
			if (tone != null && span.tone != tone) {
				continue;
			}
			if (span.start <= idx && span.end >= end) {
				return true;
			}
			// also accept if span text equals needle loosely
			String spanned = sql.substring(span.start, Math.min(span.end, sql.length()));
			if (spanned.toLowerCase(Locale.ROOT).contains(lowerNeedle)
					&& (tone == null || span.tone == tone)) {
				return true;
			}
		}
		return false;
	}

	private static String readResource(String path) throws Exception {
		try (InputStream in = OperatorSqlHighlighterTest.class.getResourceAsStream(path)) {
			assertTrue(in != null, "missing resource " + path);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
