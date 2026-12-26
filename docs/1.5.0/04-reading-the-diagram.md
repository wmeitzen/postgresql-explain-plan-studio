# Reading the diagram

Each `EXPLAIN` result shows operators as a graph. Click a node to inspect it. The diagram sits in the results area for that batch.

## Layout

The diagram is on the left. The inspector on the right stacks:

- **Properties**
- **SQL** -- the statement for this diagram
- **JSON Explain Plan** or **Text Explain Plan** -- the plan text. Selecting an operator highlights that operator in the plan text and places the cursor at the start of the highlight.
- **Time Difference Slider** and **Cost Slider**

**View** can show or hide **Properties**, **Sliders**, and **SQL**. **F4** toggles Properties. **View → Reset Panels** restores the default layout. **View → Plan layout** chooses where the root sits: **Left / Top**, **Left / Center**, **Top / Left**, or **Top / Center**.

**Screenshot:** Diagram with the inspector stack

![Diagram and properties](images/ss-diagram-properties.png)

<!-- Drop file at docs/1.5.0/images/ss-diagram-properties.png -->

## Properties

1. Click an operator to load **Properties**.
2. If an operator has workers, its triangle expands or collapses them. Worker properties also appear in Properties.
3. Use **Expand all** and **Calculated properties** when you need more detail.
4. Warning indicators appear on operators for time, cost, rows, filter, and heap. See [Warning indicators](05-search-and-warnings.md#warning-indicators).
5. **Line Thickness** and **Percentage By** choose what the diagram emphasizes. See [Metrics and compare](06-metrics-and-compare.md).

## Zoom and pan

- Drag the diagram to pan.
- Toolbar: **−** / **+** / **100%** / **Fit**.
- **Ctrl+wheel** (or **Cmd+wheel** on macOS) zooms.
- **Zoom slider** is optional. **View → Zoom** is available when that dock is enabled.

**Screenshot:** Zoom toolbar and Fit

![Zoom toolbar](images/ss-zoom-toolbar.png)

<!-- Drop file at docs/1.5.0/images/ss-zoom-toolbar.png -->

## Several EXPLAIN batches

A script with more than one `EXPLAIN` gets a diagram for each plan batch. Each diagram keeps its own zoom, line thickness, percentage, and Find state.

## Next

- [Search and warnings](05-search-and-warnings.md)
- [Metrics and compare](06-metrics-and-compare.md)
