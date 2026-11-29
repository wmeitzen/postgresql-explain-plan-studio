// Usage: node pev2-metrics.cjs <input.json> <output.json>
// input:  [{ "name": "...", "source": "<EXPLAIN text or JSON>" }, ...]
// output: one entry per plan with pev2's per-node metrics in pre-order (CTEs last,
//         as pev2 lists them).
import { readFileSync, writeFileSync } from "node:fs"

import { Property } from "@/enums"
import { PlanService } from "@/services/plan-service"

type AnyNode = Record<string, any>

function num(v: unknown): number | null {
  return typeof v === "number" && Number.isFinite(v) ? v : null
}

function walk(node: AnyNode, parentId: number | null, depth: number, isCte: boolean,
    out: AnyNode[], executionTime: number | null, maxTotalCost: number | null) {
  const exclusiveDuration = num(node[Property.EXCLUSIVE_DURATION])
  const exclusiveCost = num(node[Property.EXCLUSIVE_COST])
  out.push({
    nodeId: node.nodeId,
    parentNodeId: parentId,
    depth,
    isCte,
    nodeType: node[Property.NODE_TYPE] ?? null,
    parentRelationship: node[Property.PARENT_RELATIONSHIP] ?? null,
    subplanName: node[Property.SUBPLAN_NAME] ?? null,
    startupCost: num(node[Property.STARTUP_COST]),
    totalCost: num(node[Property.TOTAL_COST]),
    planRows: num(node[Property.PLAN_ROWS]),
    actualRows: num(node[Property.ACTUAL_ROWS]),
    actualLoops: num(node[Property.ACTUAL_LOOPS]),
    workersLaunchedByGather: num(node[Property.WORKERS_LAUNCHED_BY_GATHER]),
    actualTotalTimeRevised: num(node[Property.ACTUAL_TOTAL_TIME_REVISED]),
    exclusiveDurationMs: exclusiveDuration,
    exclusiveCost,
    actualRowsRevised: num(node[Property.ACTUAL_ROWS_REVISED]),
    planRowsRevised: num(node[Property.PLAN_ROWS_REVISED]),
    rowsRemovedByFilterRevised: num(node[Property.ROWS_REMOVED_BY_FILTER_REVISED]),
    rowsRemovedByJoinFilterRevised: num(node[Property.ROWS_REMOVED_BY_JOIN_FILTER_REVISED]),
    plannerEstimateFactor: num(node[Property.PLANNER_ESTIMATE_FACTOR]),
    exclusiveSharedHitBlocks: num(node[Property.EXCLUSIVE_SHARED_HIT_BLOCKS]),
    exclusiveSharedReadBlocks: num(node[Property.EXCLUSIVE_SHARED_READ_BLOCKS]),
    exclusiveTempReadBlocks: num(node[Property.EXCLUSIVE_TEMP_READ_BLOCKS]),
    exclusiveTempWrittenBlocks: num(node[Property.EXCLUSIVE_TEMP_WRITTEN_BLOCKS]),
    // Same rounding as pev2's node.ts (calculateDuration / calculateCost)
    timePercent: exclusiveDuration !== null && executionTime
      ? Math.round((exclusiveDuration / executionTime) * 100) : null,
    costPercent: exclusiveCost !== null && maxTotalCost
      ? Math.round((exclusiveCost / maxTotalCost) * 100) : null,
  })
  for (const child of node[Property.PLANS] ?? []) {
    walk(child, node.nodeId, depth + 1, isCte, out, executionTime, maxTotalCost)
  }
}

const [, , inputPath, outputPath] = process.argv
const plans: { name: string; source: string }[] = JSON.parse(readFileSync(inputPath, "utf8"))
const results: AnyNode[] = []

for (const { name, source } of plans) {
  try {
    const service = new PlanService()
    const plan = service.createPlan(name, service.fromSource(source), "") as AnyNode
    const content = plan.content
    const executionTime = num(content["Execution Time"])
        ?? num(content.Plan?.[Property.ACTUAL_TOTAL_TIME])
    const maxTotalCost = num(content.maxTotalCost)
    const nodes: AnyNode[] = []
    walk(content.Plan, null, 0, false, nodes, executionTime, maxTotalCost)
    for (const cte of plan.ctes ?? []) {
      walk(cte, null, 0, true, nodes, executionTime, maxTotalCost)
    }
    results.push({ name, executionTime, maxTotalCost, nodes })
  } catch (e: any) {
    results.push({ name, error: String(e?.message ?? e) })
  }
}

writeFileSync(outputPath, JSON.stringify(results))
