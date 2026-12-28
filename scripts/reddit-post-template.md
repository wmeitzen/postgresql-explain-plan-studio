Title: I made a free, open-source desktop app for reading PostgreSQL EXPLAIN plans

Hi r/PostgreSQL. I'm the author of PostgreSQL Explain Plan Studio (PEPS), a free, MIT-licensed desktop app for displaying `EXPLAIN` and `EXPLAIN ANALYZE` plans graphically.

I built it initially because I wanted something that would show more information in graphical explain plans than pgAdmin, would let me see timings for actual plans, and would let me save queries and plans locally.

The GIF shows a parallel plan: expanding the Parallel Seq Scan shows the leader's and each worker's share, and clicking it shows a plain-English description and its properties.

**What it does**

- Paste a text or JSON plan, or connect and run SQL directly
- Draws the plan as a diagram; line thickness shows where the rows, cost, or time go
- Click any operator for its properties, with a plain-English description of what it did
- Expand parallel operators to see the leader and each worker
- Warning badges for slow, costly, or heavily filtered operators
- Find, compare plans, and anonymize table and column names before sharing
- Runs locally: plans never leave your machine

**New in {{MINOR}}**

{{NEW_BULLETS}}

**Links**

- Download (Windows, Linux, macOS, or a portable jar for Java 17+): https://github.com/wmeitzen/postgresql-explain-plan-studio/releases/latest
- Docs: https://github.com/wmeitzen/postgresql-explain-plan-studio/blob/{{TAG}}/docs/user/README.md
- Source: https://github.com/wmeitzen/postgresql-explain-plan-studio

{{MAC_NOTE}}

Feedback is welcome, especially plans it draws badly or confusingly (anonymize them first).
