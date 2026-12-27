# Metrics and compare

Control how edge thickness and percentages reflect rows, mass, cost, or time, and compare several plans side by side.

## Line thickness and Percentage By

On the diagram toolbar:

- **Line Thickness** chooses the value shown west of each operator and scales each arrow's thickness by it.
  - **Actual Rows** / **Estimated Rows**
  - **Mass (using Actual Rows)** / **Mass (using Est Rows)** approximate data volume as rows × Plan Width. Plan Width is a planner estimate, so mass is approximate even when row counts are exact.
  - **Actual vs Estimated Rows Ratio** / **Actual vs Estimated Mass Ratio**: a thin line means actual and estimated are close; a thicker line means a larger mismatch. `1:1` is thinnest. The west label is the ratio itself, such as `9:1`, `1:5`, or `1:1`.
- **Percentage By** chooses the value shown north of each operator: **Cost**, **Operator Time**, or **Time Difference**. The highest value is red on yellow and the second highest is yellow on dark red.
- The **Time Difference Slider** and **Cost Slider** emphasize hotspots. If the plan has no values for that metric, the tab says **No cost/time values were found in the plan**.

**Operator Time** is exclusive time: the operator's own work, after subtracting children. **Time Difference** is the gap between an operator and the child that accounts for most of its inclusive time. A large time difference on a Nested Loop often means the inner side ran many times.

![Line Thickness set to Actual Rows](images/ss-metrics-sliders.png)

![Actual vs estimated rows ratio](images/ss-rows-ratio.png)

If a number appears on the west side of each operator, it is either bold or plain. For **rows**, bold means an exact value (Actual Loops = 1) and plain means approximate (Actual Loops > 1). When Actual Loops is greater than 1, PostgreSQL reports per-loop averages, so PEPS multiplies by loops and marks the result as approximate. **Mass** is always plain, because it multiplies rows by Plan Width. Workers do not change this, because parallel plan values are already folded into Actual Loops.

![Exact number of rows](images/ss-actual-rows-bold.png)

![Approximate number of rows](images/ss-actual-rows-plain.png)

## Compare Plans

1. Multi-select plans in the Plans tree, select a folder, or use **Compare Plans**.
2. The compare view shows plan-level metrics and a breakdown by operator type, including execution time, cost, and the share of time spent in each node type.

Use this after adding an index, changing `work_mem`, or rewriting a join: keep the earlier plan, capture the new one, and compare the two.

![Compare Plans](images/ss-compare-plans.png)

## Next

- [Anonymize and translate](07-anonymize-and-translate.md)
- [Reading EXPLAIN ANALYZE](08-reading-explain-analyze.md)
