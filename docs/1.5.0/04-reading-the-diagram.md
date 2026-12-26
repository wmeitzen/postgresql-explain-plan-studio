# Reading the diagram

Each `EXPLAIN` result shows operators as a graph. Click a node to inspect it. The diagram sits in the results area for that batch.

## Layout

The diagram is on the left. The inspector on the right stacks:

- **Properties**
- **SQL** -- the statement for this diagram
- **JSON Explain Plan** or **Text Explain Plan** -- the plan text. Selecting an operator highlights that operator in the plan text and places the cursor at the start of the highlight.
- **Time Difference Slider** and **Cost Slider**

**View** can show or hide **Properties**, **Sliders**, and **SQL**. **F4** toggles Properties. **View → Reset Panels** restores the default layout.

![Diagram and properties](images/ss-diagram-properties.png)

![Selected operator highlighted in the plan text](images/ss-plan-highlight.png)

## Properties

1. Click an operator to load **Properties**.
2. The sentence above the table summarizes what the operator does, including the relation, index, and filter when those are present.
3. If an operator has workers, its triangle expands or collapses them. Worker properties also appear in Properties.
4. Use **Expand all** for nested values such as **Output**.
5. Turn on **Calculated properties** for exclusive cost and time, percentages, row and mass ratios, filter discard, and heap fetches.
6. Warning indicators appear on operators for time, cost, rows, filter, and heap. See [Warning indicators](05-search-and-warnings.md#warning-indicators).
7. **Line Thickness** and **Percentage By** choose what the diagram emphasizes. See [Metrics and compare](06-metrics-and-compare.md).

The root **User or Application** node shows plan-level totals: actual and estimated rows, mass, **Total execution time**, **Planning Time**, and **Execution Time**. **Planning Time** is planner work. **Execution Time** is the run itself. A large planning time with a small execution time usually means the statement is short or the plan is expensive to build.

![Calculated properties](images/ss-calculated-properties.png)

## Zoom and pan

- Drag the diagram to pan.
- Toolbar: **−** / **+** / **100%** / **Fit**.
- **Ctrl+wheel** (or **Cmd+wheel** on macOS) zooms.
- **Zoom slider** is optional.

![Zoom toolbar](images/ss-zoom-toolbar.png)

## Several EXPLAIN batches

A script with more than one `EXPLAIN` gets a diagram for each plan batch. Each diagram keeps its own zoom, line thickness, percentage, and Find state.

## Next

- [Search and warnings](05-search-and-warnings.md)
- [Metrics and compare](06-metrics-and-compare.md)
- [Reading EXPLAIN ANALYZE](08-reading-explain-analyze.md)
