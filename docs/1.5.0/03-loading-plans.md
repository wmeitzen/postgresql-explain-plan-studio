# Loading plans

Fill a plan by running SQL, or by pasting an `EXPLAIN` result.

## Run SQL

1. Select a plan in the Plans tree.
2. Open the **SQL** tab. Put setup statements, `EXPLAIN`, and cleanup statements in this editor. Separate statements with semicolons. A line that is exactly `go` or `-- peps:batch` also starts a new batch.
3. If the connection is incomplete, right-click the plan and choose **Edit Connection**.
4. Click **Execute**. **Cancel Query** stops a running script.
5. Each batch appears below the editor. An `EXPLAIN` batch includes a **Diagram** tab. Other batches show **Results**.

Select part of the SQL before **Execute** to run only the selection.

For a plan you intend to study, include the `EXPLAIN` options you care about. A useful starting point is:

```sql
EXPLAIN (ANALYZE, BUFFERS, VERBOSE, TIMING, SETTINGS, WAL)
SELECT ...
```

Add `FORMAT JSON` if you prefer JSON. `MEMORY` adds hash and sort memory details on versions that support it. `ANALYZE` runs the statement, so use a transaction and roll back when the statement writes data.

![SQL execute](images/ss-sql-tab.png)

## Paste a plan

1. Open the **Explain plan text/JSON** tab. After PEPS recognizes the text, the tab is titled **Text Explain Plan** or **JSON Explain Plan**.
2. Paste text or JSON `EXPLAIN` output, including `psql` headers if they are present.
3. Click **Show Plan Diagram**, **Show Text Plan Diagram**, or **Show JSON Plan Diagram**.

Use this when you already have a plan from `psql`, a log, or a colleague and do not need to run SQL.

![Pasted plan](images/ss-plan-text-only.png)

## Results

- Drag the bar under the editor to change the editor height. Results keep their size, and the workspace scrollbar reaches whatever was pushed down.
- A SQL result grid can be copied from its context menu, including CSV, Markdown, and SQL `INSERT`.
- **Tools → Options... → SQL Results** sets how many rows a query returns.

## Next

- [Reading the diagram](04-reading-the-diagram.md)
- [Reading EXPLAIN ANALYZE](08-reading-explain-analyze.md)
- [Anonymize and translate](07-anonymize-and-translate.md)
