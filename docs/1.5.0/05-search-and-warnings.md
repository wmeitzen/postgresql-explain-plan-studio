# Search and warnings

Find operators on the diagram and tune when warning indicators appear.

## Find on the diagram

1. Press **Ctrl+F** (Windows/Linux) or **Cmd+F** (macOS), or turn on **Find** on the diagram toolbar.
2. Optionally limit matches to warning kinds: **Time**, **Cost**, **Rows**, **Filter**, **Heap**.
3. Use **Next** / **Previous** (or **Enter** / **F3**) to step through matches.
4. **Esc** closes the find bar.

**Ctrl+F** in a text field finds text in that field instead. Searching for a relation or index name, such as `orders` or `customers_pkey`, jumps to that operator.

![Find bar](images/ss-find-bar.png)

## Warning indicators

Indicators appear north of some operators. Hover over an indicator to see its value.

<p>
<img src="images/ss-warning-icon-actual-vs-estimate.png" alt="Actual vs Estimate ratio icon" width="28" height="28">
<strong>Actual vs Estimate ratio</strong><br>
Operators where estimated and actual values differ by orders of magnitude. That usually means the planner statistics are stale, the predicate is correlated, or the estimate used a default selectivity.
</p>

<p>
<img src="images/ss-warning-icon-cost.png" alt="Cost % icon" width="28" height="28">
<strong>Cost %</strong><br>
The operators with the highest individual cost. Usually only the top two are marked; more appear only when their percentages are equal.
</p>

<p>
<img src="images/ss-warning-icon-filter.png" alt="Filter removes rows icon" width="28" height="28">
<strong>Filter removes rows</strong><br>
Operators that discard a significant amount of data before emitting the rest. A scan that reads many rows and returns few is a common place to look for a missing index or a late filter.
</p>

<p>
<img src="images/ss-warning-icon-heap.png" alt="Heap fetch icon" width="28" height="28">
<strong>Heap fetch</strong><br>
Index-only scans that still had to visit the table heap for a high share of rows, which usually means the visibility map is out of date. Consider running <code>VACUUM</code> on that table.
</p>

<p>
<img src="images/ss-warning-icon-time.png" alt="Opr time % icon" width="28" height="28">
<strong>Opr time %</strong><br>
The operators that took the longest exclusive time. Usually only the top two are marked; more appear only when their percentages are equal.
</p>

![Warning indicators above operators](images/ss-warning-indicators.png)

![Actual vs estimated rows](images/ss-warning-actual-vs-estimate.png)

## Warning thresholds

**Tools → Options... → Warning Indicators** sets:

- A minimum, using actual or estimated rows or mass
- Actual vs estimated ratio, once that minimum is met
- Filter percentage
- Heap fetch percentage

Ratio, filter, and heap warnings apply only when the minimum is met. The defaults are 500 rows, a 10× actual-vs-estimated ratio, 50% of rows removed by a filter, and any heap fetch.

![Warning settings](images/ss-warning-settings.png)

## Next

- [Metrics and compare](06-metrics-and-compare.md)
- [Reading EXPLAIN ANALYZE](08-reading-explain-analyze.md)
