# Reading EXPLAIN ANALYZE

PEPS is most useful when the plan includes runtime numbers. This guide maps the PostgreSQL fields you already know onto the diagram.

## Capture a useful plan

`EXPLAIN` without `ANALYZE` shows estimates only. Add `ANALYZE` to run the statement and record actual rows, loops, and timings. Add `BUFFERS` for shared, local, and temp block counts. Add `VERBOSE` for output lists, schema names, and more join detail. `TIMING` is on by default with `ANALYZE`; turn it off only when the clock itself distorts a very short statement. `SETTINGS` records non-default planner settings. `WAL` records WAL records, full-page images, and bytes.

The built-in sample uses:

```sql
explain (format json, analyze, buffers on, memory on, settings on, timing on, verbose on, wal on)
```

Text and JSON plans both work. Paste either form, or run the statement from the **SQL** tab.

## Planning time and execution time

The root node shows **Planning Time** and **Execution Time**. Planning time is the planner. Execution time is the statement. **Total execution time** on the same node is the diagram's inclusive runtime for the plan body.

If planning time dominates, look at partition counts, prepared-statement planning, or a very large search space. If execution time dominates, follow the thick arrows and the highest **Operator Time** percentages.

## Actual rows, estimated rows, and loops

Each operator reports **Plan Rows** and, with `ANALYZE`, **Actual Rows** and **Actual Loops**. PostgreSQL prints actual rows per loop. PEPS shows the total and marks it bold when **Actual Loops** is 1, or plain when the total is an average multiplied by loops.

A large gap between estimated and actual rows is the usual sign of a bad estimate. Set **Line Thickness** to **Actual vs Estimated Rows Ratio** to see where the mismatch starts. The first operator whose actual rows diverge from the estimate is often more informative than the root, because later nodes inherit that error.

![Actual vs estimated rows ratio](images/ss-rows-ratio.png)

## Exclusive time and time difference

**Actual Total Time** is inclusive: the operator plus its children. **Operator time** in Calculated properties is exclusive: the operator's own work. **Time difference** is the inclusive time that is not explained by the slowest child path.

Use **Percentage By → Operator Time** to find the node that spent the most exclusive time. Use **Time Difference** when a Nested Loop or other parent looks expensive even though no child looks expensive by itself. On a Nested Loop, a large time difference often means the inner side ran once per outer row.

## Buffers

With `BUFFERS`, Properties shows block counts such as **Shared Hit Blocks**, **Shared Read Blocks**, **Temp Read Blocks**, and **Temp Written Blocks**. Hits came from shared buffers. Reads came from outside shared buffers, usually the operating system cache or disk. Temp blocks usually mean a sort, hash, or materialize spilled, or a tuplestore was written.

The sample Seq Scan shows both hits and reads, which is the usual pattern for a large table scan.

![Buffers and filter details](images/ss-buffers-properties.png)

## Filters, join filters, and index rechecks

**Filter**, **Join Filter**, and **Rows Removed by Filter** show work that happened after rows were read. A Seq Scan that removes most of its rows is a candidate for an index or a more selective predicate. **Rows Removed by Index Recheck** appears on bitmap and lossy index paths. Calculated properties include **Rows removed by filter %** when the plan reports discarded rows.

## Index-only scans and heap fetches

An Index Only Scan can still visit the heap when the visibility map says a page might contain dead tuples. **Heap Fetches** counts those visits. A high heap-fetch share usually means the table needs `VACUUM`, not a different index. The heap warning marks that case once the row minimum is met.

![Heap fetch and other warnings](images/ss-warning-indicators.png)

## Parallel workers

`Gather` and `Gather Merge` show **Workers Planned** and **Workers Launched**. Expand the operator triangle to see the parallel leader and each worker. Calculated properties break out operator time, time difference, rows, and mass for the leader and for each worker.

A Parallel Seq Scan reports per-loop averages because the leader and workers each count as a loop. The diagram folds those loops into one total. A worker that returns far more or fewer rows than the others is worth inspecting; PEPS highlights those imbalances in Properties.

![Parallel plan with workers expanded](images/ss-workers-diagram.png)

![Parallel Seq Scan and worker rows](images/ss-parallel-filter.png)

## WAL, memory, and settings

`WAL` adds **WAL Records**, **WAL FPI**, and **WAL Bytes**. Those matter for writes and for hints that dirtied pages. Hash and sort nodes can show memory, batches, and buckets. When a hash uses more than one batch, or a sort says `external merge` and `Disk`, the operation spilled. `SETTINGS` appears on the root node when the plan recorded non-default planner settings.

## A short reading order

1. Confirm the plan was produced with `ANALYZE` and, if I/O matters, `BUFFERS`.
2. Read planning time and execution time on the root.
3. Set **Percentage By** to **Operator Time** and find the exclusive hotspots.
4. Compare actual and estimated rows, starting at the first operator that diverges.
5. Check filters that discard most of their input, and index-only scans with heap fetches.
6. Check shared reads and temp blocks on the expensive nodes.
7. If the plan is parallel, expand workers and compare their row counts.
8. Keep the plan, change the query or the schema, and use **Compare Plans**.

## Next

- [Reading the diagram](04-reading-the-diagram.md)
- [Metrics and compare](06-metrics-and-compare.md)
- [Search and warnings](05-search-and-warnings.md)
