# Metrics and compare

Control how edge thickness and percentages reflect cost or time, and compare several plans side by side.

## Line thickness and Percentage By

On the diagram toolbar / **Sliders** dock:

- **Line Thickness** -- chooses the value shown west of each operator and scales each arrow's thickness by it. Options are mass/rows (actual or estimated), or actual-vs-estimated ratios.
  - **Mass (using Actual Rows)** / **Mass (using Est Rows)** approximate data volume as rows × Plan Width (kB, MB, GB, and so on). Plan Width is a planner estimate, so mass is approximate even when row counts are exact.
  - The **Actual vs Estimated** ratio options are different: a thin line means actual and estimated are close or equal; a thicker line means a larger mismatch, by orders of magnitude. `1:1` is thinnest, `1:125` is thicker, and `1:2058` is thicker still. A thick line often points to a table worth tuning, for example with VACUUM / ANALYZE settings. The west label is the ratio itself, such as `9:1`, `1:5`, or `1:1`.
- **Percentage By** -- chooses the value shown north of each operator: cost, operator time, or time difference (options depend on plan data). The highest value is red on yellow and the second highest is yellow on dark red, so hotspots stand out.
- Sliders emphasize hotspots (for example time difference vs cost).

**Screenshot:** Line Thickness set to Actual Rows

![Line Thickness](images/ss-metrics-sliders.png)

If a number appears on the west side of each operator, it will either be boldface or plain. For **rows**, boldface means an exact value (Actual Loops = 1) and plain means approximate (Actual Loops > 1). **Mass** is always plain, because it multiplies rows by Plan Width (a planner estimate). Workers do not affect this, because parallel plan values are already folded into Actual Loops.

**Screenshot:** Exact Number of Rows (1 x 107445)

![Bold Actual Rows and Properties](images/ss-actual-rows-bold.png)

**Screenshot:** Approximate Number of Rows (3 x 38907.33)

![Plain Actual Rows and Properties](images/ss-actual-rows-plain.png)

## Compare Plans

1. Multi-select plans in the Plans tree, or use the context menu **Compare Plans**.
2. Open the **Compare Plans** tab for a table of plan-level and operator-type metrics.

**Screenshot:** Compare Plans table

![Compare Plans](images/ss-compare-plans.png)

## Next

- [Anonymize and translate](07-anonymize-and-translate.md)
