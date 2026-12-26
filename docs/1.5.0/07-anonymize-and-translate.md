# Anonymize and translate

Share plans without exposing real names, then map anonymized text back to the originals.

## Anonymize a run

1. Open a plan and enter SQL, or paste a plan.
2. Leave **Anonymize aliases** on to mask aliases as well, or turn it off when aliases are useful to the other person.
3. Click **Execute then Anonymize**, or **Show then Anonymize** on the plan text tab.

The SQL editor and the plan text editor keep the original text. Results show the anonymized form:

- **Anonymized SQL**
- **Anonymized Diagram**
- The anonymized plan text in the diagram's plan tab

Schemas, tables, columns, indexes, other database objects, and strings are masked. Costs, timings, and row counts stay. A silhouette badge marks anonymized diagram and SQL views.

**Cancel Query** stops the run. The **Translate** tab still appears, so you can map anonymized text even if the query did not finish.

**Screenshot:** Anonymized results

![Anonymized plan diagram](images/ss-anonymize-diagram.png)

<!-- Drop file at docs/1.5.0/images/ss-anonymize-diagram.png -->

## SQL result values

**Tools → Options... → Anonymize** controls how result-grid values are masked, including case, punctuation, length, NULLs, booleans, dates, and column headers.

**Screenshot:** Anonymize options

![Anonymize options](images/ss-anonymize.png)

<!-- Drop file at docs/1.5.0/images/ss-anonymize.png -->

## Translate

After **Execute then Anonymize** or **Show then Anonymize**, a **Translate** tab appears after **SQL** and the plan text tab.

1. Open **Translate**.
2. Paste the other person's anonymized analysis into **Anonymized text to translate**.
3. Read the result under **Translated**. Unmatched anonymized names are listed.

The draft is kept with the plan.

**Screenshot:** Translate tab

![Translate tab](images/ss-translate-tab.png)

<!-- Drop file at docs/1.5.0/images/ss-translate-tab.png -->

## Next

- [Getting started](01-getting-started.md)
