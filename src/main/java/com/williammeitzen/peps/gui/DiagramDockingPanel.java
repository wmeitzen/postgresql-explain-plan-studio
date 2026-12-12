package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelListener;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.function.Supplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import com.williammeitzen.peps.model.Database;

import bibliothek.gui.dock.StackDockStation;
import bibliothek.gui.dock.common.CControl;
import bibliothek.gui.dock.common.CGrid;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.common.event.CDockableAdapter;
import bibliothek.gui.dock.common.event.CDockableLocationEvent;
import bibliothek.gui.dock.common.event.CDockableLocationListener;
import bibliothek.gui.dock.common.intern.CDockable;
import bibliothek.gui.dock.station.stack.tab.layouting.TabPlacement;
import bibliothek.gui.dock.util.Priority;
import bibliothek.gui.dock.util.TextManager;
import bibliothek.util.xml.XElement;
import bibliothek.util.xml.XIO;

/**
 * Nested docking host for a single Plan Diagram tab: Graph, Properties, SQL,
 * Sliders, and Zoom (default: Zoom to the right of Sliders) can be rearranged
 * only inside this panel (no float out to the desktop).
 * Layout XML is shared via {@code config.diagram_docking_layout}.
 * <p>
 * While {@link #AUXILIARY_DIAGRAM_DOCKS_ENABLED} is false, only the graph is
 * shown (Properties / Sliders / Zoom / SQL stay built but hidden) so the SQL
 * workspace can reclaim height.
 */
public class DiagramDockingPanel extends JPanel {

	private static final long serialVersionUID = 1L;

	/**
	 * Temporary gate: false = graph-only diagram (no Properties, Sliders, Zoom,
	 * or SQL highlighting dock). Flip back to true when those panels are redesigned
	 * for the under-SQL results host.
	 */
	public static final boolean AUXILIARY_DIAGRAM_DOCKS_ENABLED = false;

	/** Stable IDs so layout XML restores across sessions and new plan tabs. */
	private static final String ID_GRAPH = "diagram-graph";
	private static final String ID_ZOOM = "diagram-zoom";
	private static final String ID_PROPERTIES = "diagram-properties";
	private static final String ID_SLIDERS = "diagram-sliders";
	private static final String ID_SQL = "diagram-sql";

	private final CControl control;
	private final PlanDiagramToolbar toolbar;
	private final PlanGraphPanel graphPanel;
	private final DiagramFindBar findBar;
	private final DiagramSqlPanel sqlPanel;
	private final DefaultSingleCDockable graphDockable;
	private final DefaultSingleCDockable propertiesDockable;
	private final DefaultSingleCDockable slidersDockable;
	private final DefaultSingleCDockable sqlDockable;
	private final DefaultSingleCDockable zoomDockable;
	private Runnable viewMenuSyncHook;

	/** Intended visibility — Docking Frames isVisible/isDockableVisible can desync after shell/theme changes. */
	private boolean wantZoom = true;
	private boolean wantProperties = true;
	private boolean wantSliders = true;
	private boolean wantSql = true;
	private boolean suppressVisibilityTracking;
	private boolean suppressLayoutSave;
	private boolean layoutSaveScheduled;

	public DiagramDockingPanel(PlanGraphPanel graphPanel, PlanDiagramToolbar toolbar, int wheelUnitIncrement) {
		this(graphPanel, toolbar, wheelUnitIncrement, null);
	}

	public DiagramDockingPanel(PlanGraphPanel graphPanel, PlanDiagramToolbar toolbar, int wheelUnitIncrement,
			Supplier<String> sqlSupplier) {
		super(new BorderLayout(0, 4));
		setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		this.toolbar = toolbar;
		this.graphPanel = graphPanel;

		JPanel northStack = new JPanel();
		northStack.setLayout(new BoxLayout(northStack, BoxLayout.Y_AXIS));
		northStack.setOpaque(false);
		if (toolbar != null) {
			if (toolbar.getParent() != null) {
				toolbar.getParent().remove(toolbar);
			}
			toolbar.setAlignmentX(LEFT_ALIGNMENT);
			northStack.add(toolbar);
		}
		findBar = new DiagramFindBar();
		findBar.setGraphPanel(graphPanel);
		findBar.setOnCloseRequest(v -> hideFind());
		findBar.setAlignmentX(LEFT_ALIGNMENT);
		// Cap height so BoxLayout does not stretch the strip; width can grow.
		findBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
		northStack.add(findBar);
		add(northStack, BorderLayout.NORTH);
		// Find checkbox lives on the shared toolbar; FormPanel routes toggles to the
		// active diagram. Do not overwrite that listener here (last-created panel won).
		installFindShortcuts();

		// Detached control: dockables stay inside this tab and cannot join the main shell.
		control = new CControl();
		// Match other panes: stack tabs above content (Properties | SQL).
		control.putProperty(StackDockStation.TAB_PLACEMENT, TabPlacement.TOP_OF_DOCKABLE);
		SsmsDockingGuides.install(control);
		installShortActionTexts(control);

		JScrollPane graphScroll = new JScrollPane(graphPanel,
				JScrollPane.VERTICAL_SCROLLBAR_ALWAYS, JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS);
		graphScroll.setPreferredSize(new Dimension(320, 480));
		graphScroll.getVerticalScrollBar().setUnitIncrement(wheelUnitIncrement);
		graphScroll.getHorizontalScrollBar().setUnitIncrement(wheelUnitIncrement);
		// Ctrl+wheel (Cmd+wheel on macOS) zooms the diagram; plain wheel still scrolls.
		MouseWheelListener ctrlZoom = e -> {
			if (!e.isControlDown() && !e.isMetaDown()) {
				return;
			}
			int notches = e.getWheelRotation();
			if (notches == 0) {
				return;
			}
			e.consume();
			// Wheel down / toward user → zoom out (same ±10 steps as toolbar +/-).
			int next = graphPanel.getZoomPercentage() + (-notches * 10);
			graphPanel.setZoomPercentage(next);
			graphPanel.refreshScrollableSizeAfterZoom(true);
			if (toolbar != null) {
				toolbar.syncZoomPercentage(graphPanel.getZoomPercentage());
			}
		};
		graphScroll.addMouseWheelListener(ctrlZoom);
		graphPanel.addMouseWheelListener(ctrlZoom);

		OperatorDetailsPanel properties = new OperatorDetailsPanel(graphPanel);
		properties.setPreferredSize(new Dimension(420, 480));

		SliderPanel sliders = new SliderPanel(graphPanel);
		JScrollPane slidersScroll = new JScrollPane(sliders,
				JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		// Bottom dock: room for title + radios/slider without starting cramped.
		// Side dock: keep wide enough for vertical thumb + tick labels.
		slidersScroll.setMinimumSize(new Dimension(SliderPanel.PANEL_MINIMUM_WIDTH, 180));
		slidersScroll.setPreferredSize(new Dimension(320, 200));
		slidersScroll.getVerticalScrollBar().setUnitIncrement(wheelUnitIncrement);

		sqlPanel = new DiagramSqlPanel(graphPanel, sqlSupplier);
		// SQL stacks with Properties (full-height inspector), not the short Sliders strip.
		JScrollPane sqlScroll = sqlPanel.getScrollPane();
		sqlScroll.setMinimumSize(new Dimension(320, 180));
		sqlScroll.setPreferredSize(new Dimension(420, 480));

		graphDockable = createInnerDockable(ID_GRAPH, "Plan Diagram", graphScroll);
		graphDockable.setCloseable(false);

		DefaultSingleCDockable createdZoom = null;
		if (toolbar != null) {
			JPanel zoomSide = toolbar.getZoomSliderSidePanel();
			if (zoomSide.getParent() != null) {
				zoomSide.getParent().remove(zoomSide);
			}
			zoomSide.setVisible(true);
			createdZoom = createInnerDockable(ID_ZOOM, "Zoom", zoomSide);
			createdZoom.setCloseable(true);
			createdZoom.setMaximizable(false);
			toolbar.refreshZoomSliderFromGraph(graphPanel);

			toolbar.setZoomSliderVisibilityListener(show -> {
				setZoomVisible(Boolean.TRUE.equals(show));
				if (Boolean.TRUE.equals(show)) {
					toolbar.refreshZoomSliderFromGraph(graphPanel);
				}
			});
			createdZoom.addCDockableStateListener(new CDockableAdapter() {
				@Override
				public void visibilityChanged(CDockable dockable) {
					if (toolbar.isZoomSliderCheckboxEventSuppressed() || suppressVisibilityTracking) {
						return;
					}
					wantZoom = dockable.isVisible();
					toolbar.setZoomSliderCheckboxSelected(wantZoom);
					if (wantZoom) {
						toolbar.refreshZoomSliderFromGraph(graphPanel);
					}
					fireViewMenuSync();
					scheduleSaveLayout();
				}
			});
		}
		this.zoomDockable = createdZoom;

		propertiesDockable = createInnerDockable(ID_PROPERTIES, "Properties", properties);
		slidersDockable = createInnerDockable(ID_SLIDERS, "Sliders", slidersScroll);
		sqlDockable = createInnerDockable(ID_SQL, "SQL", sqlPanel);
		propertiesDockable.addCDockableStateListener(visibilitySyncListener(() -> wantProperties = propertiesDockable.isVisible()));
		slidersDockable.addCDockableStateListener(visibilitySyncListener(() -> wantSliders = slidersDockable.isVisible()));
		sqlDockable.addCDockableStateListener(visibilitySyncListener(() -> wantSql = sqlDockable.isVisible()));

		control.addDockable(graphDockable);
		if (zoomDockable != null) {
			control.addDockable(zoomDockable);
		}
		control.addDockable(propertiesDockable);
		control.addDockable(slidersDockable);
		control.addDockable(sqlDockable);

		installLayoutPersistenceListeners(graphDockable);
		installLayoutPersistenceListeners(propertiesDockable);
		installLayoutPersistenceListeners(slidersDockable);
		installLayoutPersistenceListeners(sqlDockable);
		if (zoomDockable != null) {
			installLayoutPersistenceListeners(zoomDockable);
		}

		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			wantZoom = true;
			wantProperties = true;
			wantSliders = true;
			wantSql = true;
			boolean restored = restoreLayout();
			if (!restored) {
				redeployDefaultLayout();
			} else {
				syncWantsFromDockables();
				migrateSqlDockableIfNeeded();
			}
		} else {
			wantZoom = false;
			wantProperties = false;
			wantSliders = false;
			wantSql = false;
			redeployDefaultLayout();
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(false);
			}
		}

		add(control.getContentArea(), BorderLayout.CENTER);
		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			SwingUtilities.invokeLater(() -> sqlPanel.showOperator(
					graphPanel == null ? null : graphPanel.getSelectedOperatorId()));
		}
	}

	public DiagramSqlPanel getSqlPanel() {
		return sqlPanel;
	}

	/**
	 * Fresh-install diagram layout: Graph, Properties/SQL, Sliders with Zoom to its right — all visible.
	 * Clears any persisted diagram docking XML so the next launch stays reset too.
	 */
	public void resetToDefaultLayout() {
		clearSavedLayout();
		wantZoom = AUXILIARY_DIAGRAM_DOCKS_ENABLED;
		wantProperties = AUXILIARY_DIAGRAM_DOCKS_ENABLED;
		wantSliders = AUXILIARY_DIAGRAM_DOCKS_ENABLED;
		wantSql = AUXILIARY_DIAGRAM_DOCKS_ENABLED;
		redeployDefaultLayout();
		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			saveLayout();
		}
		fireViewMenuSync();
	}

	/**
	 * Attribute on the layout root after SQL is paired with Properties.
	 * (Do not prepend an XML comment before {@code <?xml?>} — that breaks XIO.)
	 */
	private static final String SQL_BESIDE_PROPERTIES_MARKER = "sql-beside-properties";

	/** Persist current Graph / Zoom / Properties / Sliders / SQL arrangement. */
	public void saveLayout() {
		if (suppressLayoutSave) {
			return;
		}
		try {
			XElement root = new XElement("root");
			control.writeXML(root);
			if (!root.attributeExists(SQL_BESIDE_PROPERTIES_MARKER)) {
				root.addString(SQL_BESIDE_PROPERTIES_MARKER, "1");
			}
			StringWriter writer = new StringWriter();
			XIO.write(root, writer);
			Database.saveDiagramDockingLayout(writer.toString());
		} catch (Exception ex) {
			System.out.println("DiagramDockingPanel.saveLayout()");
			ex.printStackTrace();
		}
	}

	private boolean lastRestoreMissingSql;
	/** True when a saved layout still has SQL but not yet beside Properties (old Sliders stack). */
	private boolean lastRestoreNeedsSqlBesideProperties;

	private boolean restoreLayout() {
		lastRestoreMissingSql = false;
		lastRestoreNeedsSqlBesideProperties = false;
		String xml = Database.loadDiagramDockingLayout();
		if (xml == null || xml.isBlank()) {
			return false;
		}
		suppressLayoutSave = true;
		suppressVisibilityTracking = true;
		try {
			// Recover layouts saved with a leading comment before <?xml?> (invalid XML).
			xml = stripInvalidLeadingXmlComment(xml);
			boolean hasSql = xml.contains(ID_SQL);
			lastRestoreMissingSql = !hasSql;
			XElement root = XIO.read(new StringReader(xml));
			// Layouts from the brief Sliders-default period include SQL but lack this attribute.
			lastRestoreNeedsSqlBesideProperties = hasSql
					&& !root.attributeExists(SQL_BESIDE_PROPERTIES_MARKER);
			control.readXML(root);
			if (!graphDockable.isVisible()) {
				clearSavedLayout();
				lastRestoreMissingSql = false;
				lastRestoreNeedsSqlBesideProperties = false;
				return false;
			}
			return true;
		} catch (Exception ex) {
			System.out.println("DiagramDockingPanel.restoreLayout(): using default layout");
			ex.printStackTrace();
			clearSavedLayout();
			lastRestoreMissingSql = false;
			lastRestoreNeedsSqlBesideProperties = false;
			return false;
		} finally {
			suppressVisibilityTracking = false;
			suppressLayoutSave = false;
		}
	}

	/** Remove a leading {@code <!-- ... -->} that was incorrectly written before the XML declaration. */
	private static String stripInvalidLeadingXmlComment(String xml) {
		if (xml == null) {
			return null;
		}
		String trimmed = xml.stripLeading();
		if (!trimmed.startsWith("<!--")) {
			return xml;
		}
		int end = trimmed.indexOf("-->");
		if (end < 0) {
			return xml;
		}
		return trimmed.substring(end + 3).stripLeading();
	}

	/**
	 * Older layouts lack diagram-sql, or briefly stacked it with Sliders — put SQL
	 * beside Properties (same selection-driven inspector column) without a full reset.
	 */
	private void migrateSqlDockableIfNeeded() {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			return;
		}
		if (!lastRestoreMissingSql && !lastRestoreNeedsSqlBesideProperties) {
			return;
		}
		wantSql = true;
		try {
			sqlDockable.setLocationsAside(propertiesDockable);
			sqlDockable.setVisible(true);
		} catch (RuntimeException ex) {
			redeployDefaultLayout();
		}
		scheduleSaveLayout();
	}

	private void clearSavedLayout() {
		try {
			Database.saveDiagramDockingLayout(null);
		} catch (Exception ignored) {
			// best-effort
		}
	}

	private void syncWantsFromDockables() {
		wantProperties = propertiesDockable.isVisible();
		wantSliders = slidersDockable.isVisible();
		wantSql = sqlDockable.isVisible();
		if (zoomDockable != null) {
			wantZoom = zoomDockable.isVisible();
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(wantZoom);
			}
		}
	}

	private void installLayoutPersistenceListeners(DefaultSingleCDockable dockable) {
		if (dockable == null) {
			return;
		}
		dockable.addCDockableLocationListener(new CDockableLocationListener() {
			@Override
			public void changed(CDockableLocationEvent event) {
				if (suppressLayoutSave || suppressVisibilityTracking) {
					return;
				}
				if (event == null) {
					return;
				}
				scheduleSaveLayout();
			}
		});
	}

	private void scheduleSaveLayout() {
		if (suppressLayoutSave || layoutSaveScheduled) {
			return;
		}
		layoutSaveScheduled = true;
		SwingUtilities.invokeLater(() -> {
			layoutSaveScheduled = false;
			if (!suppressLayoutSave) {
				saveLayout();
			}
		});
	}

	/**
	 * Redeploy Graph | Properties / SQL | Sliders + Zoom from intended wants.
	 * Closing a dockable clears Docking Frames location history; plain
	 * {@code setVisible(true)} often restores it in the wrong split. Redeploying
	 * puts each panel back in the intended strip. Properties and SQL share the
	 * right-hand inspector stack; Sliders sit in the bottom strip with Zoom
	 * immediately to their right (under the graph).
	 */
	private void redeployDefaultLayout() {
		suppressVisibilityTracking = true;
		try {
			CGrid grid = new CGrid(control);
			if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
				grid.add(0, 0, 1, 1, graphDockable);
				control.getContentArea().deploy(grid);
				graphDockable.setVisible(true);
				propertiesDockable.setVisible(false);
				slidersDockable.setVisible(false);
				sqlDockable.setVisible(false);
				if (zoomDockable != null) {
					zoomDockable.setVisible(false);
					if (toolbar != null) {
						toolbar.setZoomSliderCheckboxSelected(false);
					}
				}
				return;
			}
			if (zoomDockable != null) {
				grid.add(0, 0, 4.7, 4.6, graphDockable);
				grid.add(4.7, 0, 2.0, 6.0, propertiesDockable, sqlDockable);
				grid.select(4.7, 0, 2.0, 6.0, propertiesDockable);
				grid.add(0, 4.6, 4.0, 1.4, slidersDockable);
				grid.add(4.0, 4.6, 0.7, 1.4, zoomDockable);
			} else {
				grid.add(0, 0, 4.7, 4.6, graphDockable);
				grid.add(4.7, 0, 2.0, 6.0, propertiesDockable, sqlDockable);
				grid.select(4.7, 0, 2.0, 6.0, propertiesDockable);
				grid.add(0, 4.6, 4.7, 1.4, slidersDockable);
			}
			control.getContentArea().deploy(grid);

			graphDockable.setVisible(true);
			propertiesDockable.setVisible(wantProperties);
			slidersDockable.setVisible(wantSliders);
			sqlDockable.setVisible(wantSql);
			if (zoomDockable != null) {
				zoomDockable.setVisible(wantZoom);
				if (toolbar != null) {
					toolbar.setZoomSliderCheckboxSelected(wantZoom);
				}
			}
		} finally {
			suppressVisibilityTracking = false;
		}
	}

	public void setViewMenuSyncHook(Runnable hook) {
		this.viewMenuSyncHook = hook;
	}

	public boolean isPropertiesVisible() {
		return AUXILIARY_DIAGRAM_DOCKS_ENABLED && wantProperties;
	}

	public void setPropertiesVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			wantProperties = false;
			fireViewMenuSync();
			return;
		}
		wantProperties = visible;
		redeployDefaultLayout();
		scheduleSaveLayout();
		fireViewMenuSync();
	}

	public boolean isSlidersVisible() {
		return AUXILIARY_DIAGRAM_DOCKS_ENABLED && wantSliders;
	}

	public void setSlidersVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			wantSliders = false;
			fireViewMenuSync();
			return;
		}
		wantSliders = visible;
		redeployDefaultLayout();
		scheduleSaveLayout();
		fireViewMenuSync();
	}

	public boolean isSqlVisible() {
		return AUXILIARY_DIAGRAM_DOCKS_ENABLED && wantSql;
	}

	public void setSqlVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			wantSql = false;
			fireViewMenuSync();
			return;
		}
		wantSql = visible;
		redeployDefaultLayout();
		scheduleSaveLayout();
		fireViewMenuSync();
	}

	public boolean hasZoomDockable() {
		return AUXILIARY_DIAGRAM_DOCKS_ENABLED && zoomDockable != null;
	}

	public boolean isZoomVisible() {
		return AUXILIARY_DIAGRAM_DOCKS_ENABLED && zoomDockable != null && wantZoom;
	}

	public void setZoomVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED || zoomDockable == null) {
			wantZoom = false;
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(false);
			}
			fireViewMenuSync();
			return;
		}
		wantZoom = visible;
		redeployDefaultLayout();
		scheduleSaveLayout();
		if (toolbar != null) {
			toolbar.setZoomSliderCheckboxSelected(visible);
		}
		fireViewMenuSync();
	}

	/**
	 * After Look-and-Feel / theme swaps or shell (Plans) layout changes, Docking Frames
	 * can leave panels painted while flags are wrong. Redeploy from intended wants.
	 */
	public void repairAfterThemeChange() {
		suppressLayoutSave = true;
		try {
			if (!restoreLayout()) {
				redeployDefaultLayout();
			} else {
				syncWantsFromDockables();
				migrateSqlDockableIfNeeded();
			}
		} finally {
			suppressLayoutSave = false;
		}
		syncThemeColors();
		fireViewMenuSync();
	}

	/** Keep Plan Diagram / Zoom / Properties / Sliders / SQL docking titles on the active scheme. */
	public void syncThemeColors() {
		UiTheme.applyDockableColors(graphDockable.getColors());
		UiTheme.applyDockableColors(propertiesDockable.getColors());
		UiTheme.applyDockableColors(slidersDockable.getColors());
		UiTheme.applyDockableColors(sqlDockable.getColors());
		if (zoomDockable != null) {
			UiTheme.applyDockableColors(zoomDockable.getColors());
		}
		if (findBar != null) {
			findBar.syncThemeSurfaces();
		}
		if (toolbar != null) {
			toolbar.syncThemeSurfaces();
		}
		if (sqlPanel != null) {
			sqlPanel.applyThemeSurfaces();
		}
		revalidate();
		repaint();
	}

	private CDockableAdapter visibilitySyncListener(Runnable syncWant) {
		return new CDockableAdapter() {
			@Override
			public void visibilityChanged(CDockable dockable) {
				if (suppressVisibilityTracking) {
					return;
				}
				syncWant.run();
				fireViewMenuSync();
				scheduleSaveLayout();
			}
		};
	}

	private void fireViewMenuSync() {
		if (viewMenuSyncHook != null) {
			viewMenuSyncHook.run();
		}
	}

	private static DefaultSingleCDockable createInnerDockable(String id, String title, java.awt.Component content) {
		DefaultSingleCDockable dockable = new DefaultSingleCDockable(id, title, content);
		dockable.setCloseable(true);
		dockable.setExternalizable(false); // keep repositioning inside this tab
		dockable.setMinimizable(false);
		dockable.setMaximizable(true);
		javax.swing.Icon icon = iconForDockId(id);
		if (icon != null) {
			dockable.setTitleIcon(icon);
		}
		return dockable;
	}

	private static javax.swing.Icon iconForDockId(String id) {
		if (ID_GRAPH.equals(id)) {
			return DockPanelIcons.graph();
		}
		if (ID_PROPERTIES.equals(id)) {
			return DockPanelIcons.properties();
		}
		if (ID_SQL.equals(id)) {
			return DockPanelIcons.sql();
		}
		if (ID_SLIDERS.equals(id)) {
			return DockPanelIcons.sliders();
		}
		if (ID_ZOOM.equals(id)) {
			return DockPanelIcons.zoom();
		}
		return null;
	}

	private static void installShortActionTexts(CControl control) {
		TextManager texts = control.getController().getTexts();
		putText(texts, "externalize.in", "Unpin");
		putText(texts, "externalize.in.tooltip", "Unpin");
		putText(texts, "externalize.out", "Pin");
		putText(texts, "externalize.out.tooltip", "Pin");
		putText(texts, "maximize.in", "Maximize");
		putText(texts, "maximize.in.tooltip", "Maximize");
		putText(texts, "maximize.out", "Restore");
		putText(texts, "maximize.out.tooltip", "Restore");
		putText(texts, "normalize.out", "Restore");
		putText(texts, "normalize.out.tooltip", "Restore");
		putText(texts, "split.maximize", "Maximize");
		putText(texts, "split.maximize.tooltip", "Maximize");
		putText(texts, "split.normalize", "Restore");
		putText(texts, "split.normalize.tooltip", "Restore");
		putText(texts, "close", "Close");
		putText(texts, "close.tooltip", "Close");
	}

	private static void putText(TextManager texts, String key, String value) {
		texts.put(Priority.CLIENT, key, value);
	}

	/** Show Find bar and focus the query field (Ctrl/Cmd+F or Find checkbox). */
	public void showFind() {
		if (toolbar != null) {
			toolbar.setFindCheckboxSelected(true);
		}
		findBar.openAndFocus();
		revalidate();
		repaint();
	}

	public void hideFind() {
		if (toolbar != null) {
			toolbar.setFindCheckboxSelected(false);
		}
		findBar.closeBar();
		revalidate();
		repaint();
		if (graphPanel != null) {
			graphPanel.requestFocusInWindow();
		}
	}

	/**
	 * Match this tab's Find strip to the shared toolbar checkbox. Needed when
	 * switching plans while Find is already checked — each diagram has its own bar.
	 */
	public void syncFindBarFromToolbar() {
		if (toolbar == null || findBar == null) {
			return;
		}
		boolean wantOpen = toolbar.isFindCheckboxSelected();
		if (wantOpen) {
			if (!findBar.isOpen()) {
				findBar.openAndFocus();
				revalidate();
				repaint();
			}
		} else if (findBar.isOpen()) {
			findBar.closeBar();
			revalidate();
			repaint();
		}
	}

	public DiagramFindBar getFindBar() {
		return findBar;
	}

	@Override
	public void addNotify() {
		super.addNotify();
		SwingUtilities.invokeLater(this::syncFindBarFromToolbar);
	}

	/**
	 * Ctrl/Cmd+F opens Find when this diagram tab is showing.
	 * Esc / F3 / Shift+F3 also work while Find is open even if focus is on the graph.
	 */
	private void installFindShortcuts() {
		int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_F, menuMask), "diagramFind");
		if (menuMask != KeyEvent.CTRL_DOWN_MASK) {
			getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
					KeyStroke.getKeyStroke(KeyEvent.VK_F, KeyEvent.CTRL_DOWN_MASK), "diagramFind");
		}
		getActionMap().put("diagramFind", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				if (!isShowing()) {
					return;
				}
				// Prefer in-field Find when focus is on the SQL tab (or other text find).
				java.awt.Component focus = java.awt.KeyboardFocusManager
						.getCurrentKeyboardFocusManager().getFocusOwner();
				if (TextFindSupport.tryShowFind(focus)) {
					return;
				}
				showFind();
			}
		});

		getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "diagramFindClose");
		getActionMap().put("diagramFindClose", new AbstractAction() {
			@Override
			public boolean isEnabled() {
				return isShowing() && findBar.isOpen();
			}

			@Override
			public void actionPerformed(ActionEvent e) {
				hideFind();
			}
		});

		getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), "diagramFindNext");
		getActionMap().put("diagramFindNext", new AbstractAction() {
			@Override
			public boolean isEnabled() {
				if (!isShowing()) {
					return false;
				}
				java.awt.Component focus = java.awt.KeyboardFocusManager
						.getCurrentKeyboardFocusManager().getFocusOwner();
				if (focus instanceof javax.swing.text.JTextComponent
						&& ((javax.swing.text.JTextComponent) focus)
								.getClientProperty(TextFindSupport.CLIENT_PROPERTY) != null) {
					return true;
				}
				return findBar.isOpen();
			}

			@Override
			public void actionPerformed(ActionEvent e) {
				java.awt.Component focus = java.awt.KeyboardFocusManager
						.getCurrentKeyboardFocusManager().getFocusOwner();
				if (TextFindSupport.tryFindNext(focus)) {
					return;
				}
				findBar.findNext();
			}
		});

		getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_F3, KeyEvent.SHIFT_DOWN_MASK), "diagramFindPrev");
		getActionMap().put("diagramFindPrev", new AbstractAction() {
			@Override
			public boolean isEnabled() {
				if (!isShowing()) {
					return false;
				}
				java.awt.Component focus = java.awt.KeyboardFocusManager
						.getCurrentKeyboardFocusManager().getFocusOwner();
				if (focus instanceof javax.swing.text.JTextComponent
						&& ((javax.swing.text.JTextComponent) focus)
								.getClientProperty(TextFindSupport.CLIENT_PROPERTY) != null) {
					return true;
				}
				return findBar.isOpen();
			}

			@Override
			public void actionPerformed(ActionEvent e) {
				java.awt.Component focus = java.awt.KeyboardFocusManager
						.getCurrentKeyboardFocusManager().getFocusOwner();
				if (TextFindSupport.tryFindPrevious(focus)) {
					return;
				}
				findBar.findPrevious();
			}
		});
	}

	@Override
	public void removeNotify() {
		super.removeNotify();
		try {
			control.destroy();
		} catch (RuntimeException ignored) {
			// tab tear-down best-effort
		}
	}
}
