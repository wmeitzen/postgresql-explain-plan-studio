# Managing plans

Organize plans in the **Plans** tree: folders, filter, drag-and-drop, sort, and connection settings.

## Toolbar

- **Add Plan** -- opens the **Add Plan** dialog. The plan is created when you confirm.
- **Add Folder** -- group plans.
- **Delete Selected** -- remove the selection (confirm when prompted).
- **Duplicate Plan(s)** -- copy the selected plans.

**Screenshot:** Plans toolbar

![Plans toolbar](images/ss-plans-toolbar.png)

<!-- Drop file at docs/1.5.0/images/ss-plans-toolbar.png -->

## Filter

Type in **Filter** to narrow the tree by plan or folder name. **Ctrl+F** (Windows/Linux) or **Cmd+F** (macOS) focuses the filter when the Plans pane is active. **Esc** or **×** clears it.

## Context menu and drag-and-drop

Right-click in the Plans pane to add a plan or folder, duplicate or delete the selection, and open **Edit Connection**, **Compare Plans**, or **Settings**. The menu also has **Sort Now: A → Z** and **Sort Now: Z → A**. Drag plans into folders, or reorder them when Manual order is on.

Selecting a folder shows **Compare Plans** for the plans in that folder.

**Screenshot:** Plans tree with folders

![Plans tree folders](images/ss-plans-tree-folders.png)

<!-- Drop file at docs/1.5.0/images/ss-plans-tree-folders.png -->

## Edit Connection

Right-click a plan and choose **Edit Connection** to set:

- Folder and plan name
- Host, port, and database, or a JDBC URL
- Username/password or trust authentication
- **Save password**

**Test Connection ...** checks the settings before you save.

## Options

**Tools → Options...** (or **Ctrl+,** / **Cmd+,**) opens tabbed options:

- **Plans** -- order by name or manual, name order, and grouping.
- **SQL Results** -- maximum rows returned from a SQL query, or **Unlimited**.
- **Anonymize** -- how SQL result values are masked. See [Anonymize and translate](07-anonymize-and-translate.md).
- **Warning Indicators** -- thresholds for diagram warnings. See [Search and warnings](05-search-and-warnings.md).

**Screenshot:** Plans options

![Plans options](images/ss-plans-settings.png)

<!-- Drop file at docs/1.5.0/images/ss-plans-settings.png -->

## Next

- [Loading plans](03-loading-plans.md)
