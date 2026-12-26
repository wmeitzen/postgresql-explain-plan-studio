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

**Screenshot:** Line Thickness set to Actual Rows

![Line Thickness](images/ss-metrics-sliders.png)

<!-- Drop file at docs/1.5.0/images/ss-metrics-sliders.png -->

If a number appears on the west side of each operator, it is either bold or plain. For **rows**, bold means an exact value (Actual Loops = 1) and plain means approximate (Actual Loops > 1). **Mass** is always plain, because it multiplies rows by Plan Width. Workers do not change this, because parallel plan values are already folded into Actual Loops.

**Screenshot:** Exact number of rows

![Bold Actual Rows and Properties](images/ss-actual-rows-bold.png)

<!-- Drop file at docs/1.5.0/images/ss-actual-rows-bold.png -->

**Screenshot:** Approximate number of rows

![Plain Actual Rows and Properties](images/ss-actual-rows-plain.png)

<!-- Drop file at docs/1.5.0/images/ss-actual-rows-plain.png -->

## Compare Plans

1. Multi-select plans in the Plans tree, select a folder, or use **Compare Plans**.
2. The compare view shows plan-level and operator-type metrics.

**Screenshot:** Compare Plans table

![Compare Plans](images/ss-compare-plans.png)

<!-- Drop file at docs/1.5.0/images/ss-compare-plans.png -->

## Next

- [Anonymize and translate](07-anonymize-and-translate.md)
