# Getting started

Open PEPS and create your first plan diagram from a sample or a blank plan.

## Steps

1. Launch **PostgreSQL Explain Plan Studio**.
2. If no plans exist yet, **Get Started** offers:
   - **New blank plan** -- opens **Add Plan**. Confirm the name and connection, then paste a plan or run SQL.
   - **Sample JSON plan** -- loads a built-in JSON `EXPLAIN` sample. Click **Show JSON Plan Diagram**.
   - **Sample text plan** -- loads a built-in text `EXPLAIN` sample. Click **Show Text Plan Diagram**.
3. Or use **Add Plan** on the Plans toolbar.

The sample SQL uses `EXPLAIN (FORMAT JSON, ANALYZE, BUFFERS, MEMORY, SETTINGS, TIMING, VERBOSE, WAL)`, so the diagram includes actual rows, timings, buffer counts, planner settings, and WAL counters.

![Get Started landing](images/ss-get-started.png)

![Sample JSON diagram](images/ss-sample-json-diagram.png)

## Workspace

- **Plans** is the tree on the left. **View → Plans** shows or hides it.
- The center shows the selected plan: **SQL** and the plan text above, results and the diagram below.
- The diagram inspector stacks **Properties**, **SQL**, **JSON Explain Plan** or **Text Explain Plan**, and the time and cost sliders.
- **View → System**, **Light**, or **Dark** changes the color scheme.
- **View → Plan layout** chooses where the root sits: **Left / Top**, **Left / Center**, **Top / Left**, or **Top / Center**.

## Next

- [Managing plans](02-managing-plans.md)
- [Loading plans](03-loading-plans.md)
- [Reading EXPLAIN ANALYZE](08-reading-explain-analyze.md)
