package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelListener;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicScrollPaneUI;

import com.formdev.flatlaf.FlatClientProperties;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.PlanOperatorSpan;

import bibliothek.gui.Dockable;
import bibliothek.gui.dock.StackDockStation;
import bibliothek.gui.dock.common.CContentArea;
import bibliothek.gui.dock.common.CControl;
import bibliothek.gui.dock.common.CGrid;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.common.event.CDockableAdapter;
import bibliothek.gui.dock.common.event.CDockableLocationEvent;
import bibliothek.gui.dock.common.event.CDockableLocationListener;
import bibliothek.gui.dock.common.event.CFocusListener;
import bibliothek.gui.dock.common.intern.CDockable;
import bibliothek.gui.dock.event.DockableSelectionListener;
import bibliothek.gui.dock.station.stack.tab.layouting.TabPlacement;
import bibliothek.gui.dock.util.Priority;
import bibliothek.gui.dock.util.TextManager;
import bibliothek.util.xml.XElement;
import bibliothek.util.xml.XIO;

/**
 * Nested docking host for a single Plan Diagram tab: Graph, Properties, SQL,
 * Explain Plan text, Sliders, and Zoom (default: Zoom to the right of Sliders)
 * can be rearranged only inside this panel (no float out to the desktop).
 * Layout XML is shared via {@code config.diagram_docking_layout}.
 * <p>
 * While {@link #AUXILIARY_DIAGRAM_DOCKS_ENABLED} is false, Zoom stays hidden.
 * {@link #PROPERTIES_DOCK_ENABLED} shows Properties on the right of the graph
 * (F4 toggles). {@link #SQL_DOCK_ENABLED} stacks SQL with Properties.
 * {@link #PLAN_TEXT_DOCK_ENABLED} stacks JSON/Text Explain Plan with Properties
 * and SQL. {@link #SLIDERS_DOCK_ENABLED} shows Sliders under the graph.
 */
public class DiagramDockingPanel extends JPanel {

	private static final long serialVersionUID = 1L;

	/**
	 * Temporary gate: false = no Zoom dock (and no full auxiliary layout restore).
	 * Flip back to true when Zoom is redesigned for the under-SQL results host.
	 */
	public static final boolean AUXILIARY_DIAGRAM_DOCKS_ENABLED = false;

	/**
	 * Properties on the right of the graph (independent of Sliders / Zoom / SQL).
	 * Toggle with F4 or View → Properties.
	 */
	public static final boolean PROPERTIES_DOCK_ENABLED = true;

	/**
	 * SQL stacked with Properties on the right. Independent of Zoom, which stays
	 * off while {@link #AUXILIARY_DIAGRAM_DOCKS_ENABLED} is false.
	 */
	public static final boolean SQL_DOCK_ENABLED = true;

	/**
	 * Sliders under the graph. Independent of Zoom, which stays off while
	 * {@link #AUXILIARY_DIAGRAM_DOCKS_ENABLED} is false.
	 */
	public static final boolean SLIDERS_DOCK_ENABLED = true;

	/**
	 * JSON / Text Explain Plan stacked with Properties and SQL on the right.
	 * Content is pushed from {@link BatchResultsHost} for the shared diagram batch.
	 */
	public static final boolean PLAN_TEXT_DOCK_ENABLED = true;

	/** Stable IDs so layout XML restores across sessions and new plan tabs. */
	private static final String ID_GRAPH = "diagram-graph";
	private static final String ID_ZOOM = "diagram-zoom";
	private static final String ID_PROPERTIES = "diagram-properties";
	private static final String ID_SLIDERS = "diagram-sliders";
	private static final String ID_TIME_SLIDER = "diagram-time-slider";
	private static final String ID_COST_SLIDER = "diagram-cost-slider";
	private static final String ID_SQL = "diagram-sql";
	private static final String ID_PLAN_TEXT = "diagram-plan-text";

	private final CControl control;
	private final PlanDiagramToolbar toolbar;
	private final PlanGraphPanel graphPanel;
	private final int wheelUnitIncrement;
	/** Graph viewport — restyle after theme/repair so FlatLaf cannot restore hover bars. */
	private JScrollPane graphScroll;
	private final DiagramFindBar findBar;
	private final DiagramSqlPanel sqlPanel;
	private final OperatorDetailsPanel propertiesPanel;
	private final JTextArea planTextArea;
	private final DefaultSingleCDockable graphDockable;
	private final DefaultSingleCDockable propertiesDockable;
	private final DefaultSingleCDockable timeSliderDockable;
	private final DefaultSingleCDockable costSliderDockable;
	private final SliderPanel timeSliderPanel;
	private final SliderPanel costSliderPanel;
	private final DefaultSingleCDockable sqlDockable;
	private final DefaultSingleCDockable planTextDockable;
	private final DefaultSingleCDockable zoomDockable;
	private Runnable viewMenuSyncHook;

	/** Intended visibility — Docking Frames isVisible/isDockableVisible can desync after shell/theme changes. */
	private boolean wantZoom = true;
	private boolean wantProperties = true;
	private boolean wantSliders = true;
	private boolean wantSql = true;
	private boolean wantPlanText = false;
	private boolean suppressVisibilityTracking;
	private boolean suppressLayoutSave;
	private boolean layoutSaveScheduled;

	public List<SliderPanel> getSliderPanels() {
		List<SliderPanel> panels = new ArrayList<>();
		if (timeSliderPanel != null) {
			panels.add(timeSliderPanel);
		}
		if (costSliderPanel != null) {
			panels.add(costSliderPanel);
		}
		return panels;
	}

	public DiagramDockingPanel(PlanGraphPanel graphPanel, PlanDiagramToolbar toolbar, int wheelUnitIncrement) {
		this(graphPanel, toolbar, wheelUnitIncrement, null);
	}

	public DiagramDockingPanel(PlanGraphPanel graphPanel, PlanDiagramToolbar toolbar, int wheelUnitIncrement,
			Supplier<String> sqlSupplier) {
		super(new BorderLayout(0, 4));
		setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		this.toolbar = toolbar;
		this.graphPanel = graphPanel;
		this.wheelUnitIncrement = wheelUnitIncrement;

		JPanel northStack = new JPanel();
		northStack.setLayout(new BoxLayout(northStack, BoxLayout.Y_AXIS));
		northStack.setOpaque(false);
		if (toolbar != null) {
			toolbar.setAlignmentX(LEFT_ALIGNMENT);
			northStack.add(toolbar);
			// Per-diagram strip: every control on this toolbar acts on this graph only.
			if (graphPanel != null) {
				graphPanel.setDiagramToolbar(toolbar);
			}
			toolbar.setFindVisibilityListener(show -> {
				if (Boolean.TRUE.equals(show)) {
					showFind();
				} else {
					hideFind();
				}
			});
		}
		findBar = new DiagramFindBar();
		findBar.setGraphPanel(graphPanel);
		findBar.setOnCloseRequest(v -> hideFind());
		findBar.setAlignmentX(LEFT_ALIGNMENT);
		// Cap height so BoxLayout does not stretch the strip; width can grow.
		findBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
		northStack.add(findBar);
		add(northStack, BorderLayout.NORTH);
		// Find checkbox wiring is per-toolbar (see above): each diagram's strip
		// toggles only its own Find bar.
		installFindShortcuts();

		// Detached control: dockables stay inside this tab and cannot join the main shell.
		control = new CControl();
		// Basic theme keeps a real title bar on every leaf (drag handle). Eclipse/Flat can
		// omit those strips so Properties/Plan Diagram look undraggable.
		control.getThemes().select(bibliothek.gui.dock.common.theme.ThemeMap.KEY_BASIC_THEME);
		installTallSplitTitles(control);
		// Match other panes: stack tabs above content (Properties | SQL).
		control.getController().getProperties().set(
				StackDockStation.TAB_PLACEMENT, TabPlacement.TOP_OF_DOCKABLE, Priority.CLIENT);
		SsmsDockingGuides.install(control);
		control.getController().getRelocator().addVetoableDockRelocatorListener(
				new bibliothek.gui.dock.control.relocator.VetoableDockRelocatorAdapter() {
					@Override
					public void dropped(bibliothek.gui.dock.control.relocator.DockRelocatorEvent event) {
						SwingUtilities.invokeLater(() -> syncStackedTitleBars());
					}
				});
		installShortActionTexts(control);

		graphScroll = new JScrollPane(graphPanel,
				JScrollPane.VERTICAL_SCROLLBAR_ALWAYS, JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS);
		graphScroll.setPreferredSize(new Dimension(320, 480));
		installDiagramScrollChrome(graphScroll, wheelUnitIncrement);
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

		propertiesPanel = new OperatorDetailsPanel(graphPanel);
		OperatorDetailsPanel properties = propertiesPanel;
		properties.setPreferredSize(new Dimension(420, 480));

		timeSliderPanel = new SliderPanel(graphPanel, SliderPanel.SLIDER_TYPE_TIME);
		costSliderPanel = new SliderPanel(graphPanel, SliderPanel.SLIDER_TYPE_COST);
		JScrollPane timeSliderScroll = createSliderScroll(timeSliderPanel, wheelUnitIncrement);
		JScrollPane costSliderScroll = createSliderScroll(costSliderPanel, wheelUnitIncrement);

		sqlPanel = new DiagramSqlPanel(graphPanel, sqlSupplier);
		// SQL stacks with Properties (full-height inspector), not the short Sliders strip.
		JScrollPane sqlScroll = sqlPanel.getScrollPane();
		sqlScroll.setMinimumSize(new Dimension(320, 180));
		sqlScroll.setPreferredSize(new Dimension(420, 480));

		planTextArea = new JTextArea();
		planTextArea.setEditable(false);
		planTextArea.setLineWrap(true);
		planTextArea.setWrapStyleWord(true);
		planTextArea.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
		planTextArea.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		Utils.installCrossPlatformEditBindings(planTextArea);
		JScrollPane planTextScroll = new JScrollPane(planTextArea,
				JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		planTextScroll.setMinimumSize(new Dimension(320, 180));
		planTextScroll.setPreferredSize(new Dimension(420, 480));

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
		timeSliderDockable = createInnerDockable(ID_TIME_SLIDER, "Time Difference Slider", timeSliderScroll);
		costSliderDockable = createInnerDockable(ID_COST_SLIDER, "Cost Slider", costSliderScroll);
		sqlDockable = createInnerDockable(ID_SQL, "SQL", sqlPanel);
		planTextDockable = createInnerDockable(ID_PLAN_TEXT, BatchResultsHost.TAB_JSON_EXPLAIN, planTextScroll);
		propertiesDockable.addCDockableStateListener(visibilitySyncListener(() -> wantProperties = propertiesDockable.isVisible()));
		timeSliderDockable.addCDockableStateListener(visibilitySyncListener(
				() -> wantSliders = isEitherSliderDockParented()));
		costSliderDockable.addCDockableStateListener(visibilitySyncListener(
				() -> wantSliders = isEitherSliderDockParented()));
		sqlDockable.addCDockableStateListener(visibilitySyncListener(() -> wantSql = sqlDockable.isVisible()));
		planTextDockable.addCDockableStateListener(visibilitySyncListener(
				() -> wantPlanText = planTextDockable.isVisible()));

		control.addDockable(graphDockable);
		if (zoomDockable != null) {
			control.addDockable(zoomDockable);
		}
		control.addDockable(propertiesDockable);
		control.addDockable(timeSliderDockable);
		control.addDockable(costSliderDockable);
		control.addDockable(sqlDockable);
		control.addDockable(planTextDockable);

		// Stack tab click selects/focuses the dockable; SHOWING_CHANGED is unreliable for DF stacks.
		control.getController().addDockableSelectionListener(event -> {
			Dockable selected = event.getNewSelected();
			if (selected == timeSliderDockable.intern()) {
				timeSliderPanel.activateFixedModeOnGraph();
			} else if (selected == costSliderDockable.intern()) {
				costSliderPanel.activateFixedModeOnGraph();
			} else if (selected == planTextDockable.intern()) {
				highlightSelectedOperator(graphPanel == null ? null : graphPanel.getSelectedOperatorId());
			}
		});
		control.addFocusListener(new CFocusListener() {
			@Override
			public void focusGained(CDockable dockable) {
				if (dockable == timeSliderDockable) {
					timeSliderPanel.activateFixedModeOnGraph();
				} else if (dockable == costSliderDockable) {
					costSliderPanel.activateFixedModeOnGraph();
				} else if (dockable == planTextDockable) {
					highlightSelectedOperator(graphPanel == null ? null : graphPanel.getSelectedOperatorId());
				}
			}

			@Override
			public void focusLost(CDockable dockable) {
				// no-op
			}
		});

		installLayoutPersistenceListeners(graphDockable);
		installLayoutPersistenceListeners(propertiesDockable);
		installLayoutPersistenceListeners(timeSliderDockable);
		installLayoutPersistenceListeners(costSliderDockable);
		installLayoutPersistenceListeners(sqlDockable);
		installLayoutPersistenceListeners(planTextDockable);
		if (zoomDockable != null) {
			installLayoutPersistenceListeners(zoomDockable);
		}

		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			wantZoom = true;
			wantProperties = true;
			wantSliders = true;
			wantSql = true;
			wantPlanText = PLAN_TEXT_DOCK_ENABLED;
			boolean restored = restoreLayout();
			if (!restored) {
				redeployDefaultLayout();
			} else {
				syncWantsFromDockables();
				migrateSqlDockableIfNeeded();
				SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
			}
		} else {
			wantZoom = false;
			wantProperties = PROPERTIES_DOCK_ENABLED;
			wantSliders = SLIDERS_DOCK_ENABLED;
			wantSql = SQL_DOCK_ENABLED;
			wantPlanText = false;
			redeployDefaultLayout();
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(false);
			}
		}

		add(control.getContentArea(), BorderLayout.CENTER);
		syncThemeColors();
		// F4 is bound on FormPanel (and View → Properties) so it works when focus is
		// in the SQL editor; binding here as well would double-toggle.
		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED || SQL_DOCK_ENABLED) {
			SwingUtilities.invokeLater(() -> sqlPanel.showOperator(
					graphPanel == null ? null : graphPanel.getSelectedOperatorId()));
		}
	}

	public DiagramSqlPanel getSqlPanel() {
		return sqlPanel;
	}

	public OperatorDetailsPanel getOperatorDetailsPanel() {
		return propertiesPanel;
	}

	/**
	 * Fresh-install diagram layout: Graph, Properties/SQL, Sliders with Zoom to its right — all visible.
	 * Clears any persisted diagram docking XML so the next launch stays reset too.
	 */
	public void resetToDefaultLayout() {
		clearSavedLayout();
		wantZoom = AUXILIARY_DIAGRAM_DOCKS_ENABLED;
		wantProperties = AUXILIARY_DIAGRAM_DOCKS_ENABLED || PROPERTIES_DOCK_ENABLED;
		wantSliders = AUXILIARY_DIAGRAM_DOCKS_ENABLED || SLIDERS_DOCK_ENABLED;
		wantSql = AUXILIARY_DIAGRAM_DOCKS_ENABLED || SQL_DOCK_ENABLED;
		// Plan text stays off until BatchResultsHost pushes EXPLAIN output.
		wantPlanText = false;
		planTextArea.setText("");
		planTextDockable.setTitleText(BatchResultsHost.TAB_JSON_EXPLAIN);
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
		wantSliders = isEitherSliderDockParented();
		wantSql = sqlDockable.isVisible();
		wantPlanText = planTextDockable.isVisible();
		if (zoomDockable != null) {
			wantZoom = zoomDockable.isVisible();
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(wantZoom);
			}
		}
	}

	/**
	 * Show the explain-plan payload (JSON or text) in the right-hand dock stack next
	 * to Properties / SQL. Called from {@link BatchResultsHost} for the shared diagram.
	 */
	public void setExplainPlanText(String title, String text) {
		if (!PLAN_TEXT_DOCK_ENABLED || text == null || text.isBlank()) {
			clearExplainPlanText();
			return;
		}
		String dockTitle = (title == null || title.isBlank())
				? BatchResultsHost.planTabTitleFor(text)
				: title;
		planTextArea.setText(text);
		planTextArea.setCaretPosition(0);
		planTextDockable.setTitleText(dockTitle);
		highlightSelectedOperator(graphPanel == null ? null : graphPanel.getSelectedOperatorId());
		wantPlanText = true;
		suppressVisibilityTracking = true;
		try {
			ensureDockedInStation();
			refreshOfficialDockTitles();
			SsmsDockingGuides.enforceTopTabs(control);
		} finally {
			suppressVisibilityTracking = false;
		}
		syncThemeColors();
		fireViewMenuSync();
	}

	/**
	 * Highlight the selected operator in the Text/JSON Explain Plan dock and put the
	 * caret at the start of that highlight. Safe to call while the dock is not selected;
	 * selecting the dock reapplies the same highlight.
	 */
	public void highlightSelectedOperator(Integer operatorId) {
		if (planTextArea == null) {
			return;
		}
		planTextArea.getHighlighter().removeAllHighlights();
		String text = planTextArea.getText();
		if (operatorId == null || text == null || text.isBlank()) {
			planTextArea.setCaretPosition(0);
			return;
		}
		PlanOperatorSpan span = PlanOperatorSpan.find(text, operatorId.intValue());
		if (span == null || span.start < 0 || span.end <= span.start || span.end > text.length()) {
			return;
		}
		try {
			planTextArea.getHighlighter().addHighlight(span.start, span.end,
					new DefaultHighlighter.DefaultHighlightPainter(UiTheme.sqlHighlightPrimary()));
			planTextArea.setCaretPosition(span.start);
			planTextArea.getCaret().setVisible(true);
			Rectangle start = planTextArea.modelToView2D(span.start).getBounds();
			Rectangle visible = planTextArea.getVisibleRect();
			start.height = Math.max(start.height, visible.height);
			planTextArea.scrollRectToVisible(start);
		} catch (BadLocationException ignored) {
			// Plan text changed under the selection; leave the dock unhighlighted.
		}
	}

	/** Hide the explain-plan dock when no plan payload is available. */
	public void clearExplainPlanText() {
		planTextArea.getHighlighter().removeAllHighlights();
		planTextArea.setText("");
		planTextDockable.setTitleText(BatchResultsHost.TAB_JSON_EXPLAIN);
		if (!wantPlanText && planTextDockable.intern().getDockParent() == null) {
			return;
		}
		wantPlanText = false;
		suppressVisibilityTracking = true;
		try {
			if (planTextDockable.isVisible()) {
				planTextDockable.setVisible(false);
			} else {
				bibliothek.gui.Dockable dockable = planTextDockable.intern();
				bibliothek.gui.DockStation parent = dockable.getDockParent();
				if (parent != null) {
					parent.drag(dockable);
				}
			}
			ensureDockedInStation();
			refreshOfficialDockTitles();
		} finally {
			suppressVisibilityTracking = false;
		}
		fireViewMenuSync();
	}

	public boolean isPlanTextVisible() {
		return PLAN_TEXT_DOCK_ENABLED && planTextDockable.intern().getDockParent() != null;
	}

	private void installLayoutPersistenceListeners(DefaultSingleCDockable dockable) {
		if (dockable == null) {
			return;
		}
		dockable.addCDockableLocationListener(new CDockableLocationListener() {
			@Override
			public void changed(CDockableLocationEvent event) {
				if (event == null) {
					return;
				}
				// Tabs already name the panel — drop the inner title when stacked.
				SwingUtilities.invokeLater(() -> syncStackedTitleBars());
				if (suppressLayoutSave || suppressVisibilityTracking) {
					return;
				}
				scheduleSaveLayout();
			}
		});
	}

	/**
	 * Hide the Basic-theme title bar when a dockable sits in a {@link StackDockStation}
	 * (the tab strip is enough). Keep the title when alone in a split leaf so drag /
	 * maximize / close still have a handle.
	 */
	private void syncStackedTitleBars() {
		syncTitleBarForParent(graphDockable);
		syncTitleBarForParent(propertiesDockable);
		syncTitleBarForParent(timeSliderDockable);
		syncTitleBarForParent(costSliderDockable);
		syncTitleBarForParent(sqlDockable);
		syncTitleBarForParent(planTextDockable);
		if (zoomDockable != null) {
			syncTitleBarForParent(zoomDockable);
		}
	}

	private static void syncTitleBarForParent(DefaultSingleCDockable dockable) {
		if (dockable == null) {
			return;
		}
		bibliothek.gui.DockStation parent = dockable.intern().getDockParent();
		boolean stacked = parent instanceof StackDockStation;
		if (dockable.isTitleShown() == !stacked) {
			return;
		}
		dockable.setTitleShown(!stacked);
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
		boolean nestedSuppress = suppressVisibilityTracking;
		suppressVisibilityTracking = true;
		try {
			CGrid grid = new CGrid(control);
			if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
				deployGraphPropertiesSliders(grid);
				return;
			}
			// Tiny zoom share when Zoom dock is enabled; sliders sit at the end of the right inspector stack.
			final double zoomH = 0.9;
			final double graphH = 5.1;
			if (zoomDockable != null) {
				grid.add(0, 0, 4.7, graphH, graphDockable);
				addRightInspectorStack(grid, 4.7, 0, 2.0, graphH + zoomH, true, true, wantPlanText, true);
				grid.add(0, graphH, 4.7, zoomH, zoomDockable);
			} else {
				grid.add(0, 0, 4.7, 1.0, graphDockable);
				addRightInspectorStack(grid, 4.7, 0, 2.0, 1.0, true, true, wantPlanText, true);
			}
			control.getContentArea().deploy(grid);

			graphDockable.setVisible(true);
			propertiesDockable.setVisible(wantProperties);
			setSliderDockablesVisible(wantSliders);
			sqlDockable.setVisible(wantSql);
			planTextDockable.setVisible(wantPlanText);
			if (zoomDockable != null) {
				zoomDockable.setVisible(wantZoom);
				if (toolbar != null) {
					toolbar.setZoomSliderCheckboxSelected(wantZoom);
				}
			}
			applySliderLeafMinimums();
			SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
		} finally {
			if (!nestedSuppress) {
				suppressVisibilityTracking = false;
			}
		}
	}

	public void setViewMenuSyncHook(Runnable hook) {
		this.viewMenuSyncHook = hook;
	}

	public boolean isPropertiesVisible() {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED && !PROPERTIES_DOCK_ENABLED) {
			return false;
		}
		// isVisible() stays false after Execute even while the pane is on screen.
		// The split parent is what the user actually sees.
		return propertiesDockable.intern().getDockParent() != null;
	}

	public void setPropertiesVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED && !PROPERTIES_DOCK_ENABLED) {
			wantProperties = false;
			fireViewMenuSync();
			return;
		}
		wantProperties = visible;
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED && PROPERTIES_DOCK_ENABLED) {
			suppressVisibilityTracking = true;
			try {
				if (visible) {
					showPropertiesOnRight();
				} else {
					hidePropertiesDockable();
				}
			} finally {
				suppressVisibilityTracking = false;
			}
			fireViewMenuSync();
			return;
		}
		redeployDefaultLayout();
		scheduleSaveLayout();
		fireViewMenuSync();
	}

	/** Remove Properties from the split even when Docking Frames already reports it hidden. */
	private void hidePropertiesDockable() {
		if (propertiesDockable.isVisible()) {
			propertiesDockable.setVisible(false);
			return;
		}
		bibliothek.gui.Dockable dockable = propertiesDockable.intern();
		bibliothek.gui.DockStation parent = dockable.getDockParent();
		if (parent != null) {
			parent.drag(dockable);
		}
	}

	/** Plan Diagram on the left, Properties (and SQL when enabled) on the right. */
	private void showPropertiesOnRight() {
		wantProperties = true;
		// setVisible/setLocation reuse history and stack Properties above the diagram.
		// Redeploy the split so the pane is a real dock child that can be dragged.
		ensureDockedInStation();
		ensureDockControllerAttached();
		refreshOfficialDockTitles();
		if (!SLIDERS_DOCK_ENABLED || !wantSliders) {
			setSliderDockablesVisible(false);
		}
		if (!SQL_DOCK_ENABLED || !wantSql) {
			sqlDockable.setVisible(false);
		}
		if (!PLAN_TEXT_DOCK_ENABLED || !wantPlanText) {
			planTextDockable.setVisible(false);
		}
		if (zoomDockable != null) {
			zoomDockable.setVisible(false);
		}
	}

	public void togglePropertiesVisible() {
		if (!PROPERTIES_DOCK_ENABLED && !AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			return;
		}
		setPropertiesVisible(!isPropertiesVisible());
	}

	public boolean isSlidersVisible() {
		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			return wantSliders;
		}
		if (!SLIDERS_DOCK_ENABLED) {
			return false;
		}
		return isEitherSliderDockParented();
	}

	public void setSlidersVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED && !SLIDERS_DOCK_ENABLED) {
			wantSliders = false;
			fireViewMenuSync();
			return;
		}
		wantSliders = visible;
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			suppressVisibilityTracking = true;
			try {
				ensureDockedInStation();
				refreshOfficialDockTitles();
			} finally {
				suppressVisibilityTracking = false;
			}
			fireViewMenuSync();
			return;
		}
		redeployDefaultLayout();
		scheduleSaveLayout();
		fireViewMenuSync();
	}

	public boolean isSqlVisible() {
		if (AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			return wantSql;
		}
		if (!SQL_DOCK_ENABLED) {
			return false;
		}
		return sqlDockable.intern().getDockParent() != null;
	}

	public void setSqlVisible(boolean visible) {
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED && !SQL_DOCK_ENABLED) {
			wantSql = false;
			fireViewMenuSync();
			return;
		}
		wantSql = visible;
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			suppressVisibilityTracking = true;
			try {
				ensureDockedInStation();
				refreshOfficialDockTitles();
			} finally {
				suppressVisibilityTracking = false;
			}
			fireViewMenuSync();
			return;
		}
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
				SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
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
		UiTheme.applyDockableColors(timeSliderDockable.getColors());
		UiTheme.applyDockableColors(costSliderDockable.getColors());
		UiTheme.applyDockableColors(sqlDockable.getColors());
		UiTheme.applyDockableColors(planTextDockable.getColors());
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
		SsmsDockingGuides.enforceTopTabs(control);
		if (graphScroll != null) {
			installDiagramScrollChrome(graphScroll, wheelUnitIncrement);
		}
		revalidate();
		repaint();
	}

	/** Guards re-entrant / overlapping Execute repair while CGrid.deploy is in flight. */
	private boolean layoutRepairInProgress;

	/**
	 * Batch results detach/re-embed this panel on every Execute/progress refresh.
	 * While unparented, Docking Frames fires visibilityChanged(false) — callers must
	 * suppress want* sync ({@link #setSuppressVisibilityTracking(boolean)}) or the
	 * Properties preference is cleared and titles/layout never come back.
	 * <p>
	 * Always redeploy graph|properties side-by-side (Execute can restack Properties above
	 * the diagram). Titles are recreated through Docking Frames itself so drag still works.
	 */
	public void ensureDockTitlesVisible() {
		if (layoutRepairInProgress) {
			return;
		}
		layoutRepairInProgress = true;
		suppressVisibilityTracking = true;
		try {
			ensureDockControllerAttached();
			// Do not select() the theme here. That reinstalls the theme and drops
			// DockTheme.STATION_PAINT, which is the drop-preview boxes.
			SsmsDockingGuides.reapplyStationPaint(control);
			SsmsDockingGuides.enforceTopTabs(control);
			// Execute can leave the panes painted while Dockable.getDockParent() is null.
			// Drags then never start, so the preview boxes never appear.
			ensureDockedInStation();
			applySliderLeafMinimums();
			syncStackedTitleBars();
			refreshOfficialDockTitles();
			if (graphScroll != null) {
				installDiagramScrollChrome(graphScroll, wheelUnitIncrement);
			}
		} catch (RuntimeException ex) {
			System.err.println("ensureDockTitlesVisible: " + ex);
			ex.printStackTrace(System.err);
		} finally {
			suppressVisibilityTracking = false;
			layoutRepairInProgress = false;
		}
		syncThemeColors();
		SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
		revalidate();
		repaint();
	}

	/**
	 * Basic theme titles lay out about 10px tall inside the batch-results clip, so they
	 * look missing and are hard to grab. A client-priority factory keeps them real
	 * Docking Frames drag handles with a usable height.
	 */
	private static void installTallSplitTitles(CControl control) {
		control.getController().getDockTitleManager().registerClient("split", new bibliothek.gui.dock.title.DockTitleFactory() {
			@Override
			public void install(bibliothek.gui.dock.title.DockTitleRequest request) {
			}

			@Override
			public void uninstall(bibliothek.gui.dock.title.DockTitleRequest request) {
			}

			@Override
			public void request(bibliothek.gui.dock.title.DockTitleRequest request) {
				if (request.getTarget().asDockStation() != null) {
					return;
				}
				request.answer(new SplitDockTitle(request.getTarget(), request.getVersion()));
			}
		});
	}

	/** Docking Frames title with a minimum bar height so Execute can still drag it. */
	private static final class SplitDockTitle extends bibliothek.gui.dock.themes.basic.BasicDockTitle {
		SplitDockTitle(bibliothek.gui.Dockable dockable, bibliothek.gui.dock.title.DockTitleVersion version) {
			super(dockable, version);
			String text = dockable.getTitleText();
			if (text != null && !text.isBlank()) {
				setText(text);
			}
			setFont(new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.BOLD, 12));
		}

		@Override
		public Dimension getPreferredSize() {
			Dimension pref = super.getPreferredSize();
			int width = Math.max(48, pref == null ? 48 : pref.width);
			int height = Math.max(22, pref == null ? 22 : pref.height);
			return new Dimension(width, height);
		}
	}

	/**
	 * Graph on the left, Properties/SQL/Explain Plan/Sliders full height on the right.
	 * Zoom stays hidden.
	 */
	private void deployGraphPropertiesSliders(CGrid grid) {
		boolean props = PROPERTIES_DOCK_ENABLED && wantProperties;
		boolean sql = SQL_DOCK_ENABLED && wantSql;
		boolean planText = PLAN_TEXT_DOCK_ENABLED && wantPlanText;
		boolean sliders = SLIDERS_DOCK_ENABLED && wantSliders;
		boolean right = props || sql || planText || sliders;
		if (right) {
			grid.add(0, 0, 4.7, 1.0, graphDockable);
			addRightInspectorStack(grid, 4.7, 0, 2.0, 1.0, props, sql, planText, sliders);
		} else {
			grid.add(0, 0, 1, 1, graphDockable);
		}
		control.getContentArea().deploy(grid);
		graphDockable.setVisible(true);
		propertiesDockable.setVisible(props);
		sqlDockable.setVisible(sql);
		planTextDockable.setVisible(planText);
		setSliderDockablesVisible(sliders);
		if (zoomDockable != null) {
			zoomDockable.setVisible(false);
			if (toolbar != null) {
				toolbar.setZoomSliderCheckboxSelected(false);
			}
		}
		ensureDockControllerAttached();
		applySliderLeafMinimums();
		SsmsDockingGuides.enforceTopTabs(control);
		syncStackedTitleBars();
		SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
	}

	/** Stack Properties / SQL / Explain Plan / Sliders in the right-hand inspector column. */
	private void addRightInspectorStack(CGrid grid, double x, double y, double w, double h,
			boolean props, boolean sql, boolean planText, boolean sliders) {
		java.util.ArrayList<DefaultSingleCDockable> stack = new java.util.ArrayList<>(5);
		if (props) {
			stack.add(propertiesDockable);
		}
		if (sql) {
			stack.add(sqlDockable);
		}
		if (planText) {
			stack.add(planTextDockable);
		}
		if (sliders) {
			stack.add(timeSliderDockable);
			stack.add(costSliderDockable);
		}
		if (stack.isEmpty()) {
			return;
		}
		DefaultSingleCDockable[] arr = stack.toArray(DefaultSingleCDockable[]::new);
		grid.add(x, y, w, h, arr);
		grid.select(x, y, w, h, props ? propertiesDockable : arr[0]);
	}

	/**
	 * Reparenting the diagram clears {@code Dockable.getController()}. Dragging a title then
	 * NPEs in {@code DefaultDockRelocator.isCancelLocation} when it calls
	 * {@code controller.getRepresentatives}. Put the controller back on the station and leaves.
	 */
	private void ensureDockedInStation() {
		bibliothek.gui.Dockable graph = graphDockable.intern();
		bibliothek.gui.Dockable properties = propertiesDockable.intern();
		bibliothek.gui.Dockable sql = sqlDockable.intern();
		bibliothek.gui.Dockable planText = planTextDockable.intern();
		bibliothek.gui.Dockable timeSlider = timeSliderDockable.intern();
		bibliothek.gui.Dockable costSlider = costSliderDockable.intern();
		boolean graphIn = graph.getDockParent() != null;
		boolean propertiesIn = properties.getDockParent() != null;
		boolean sqlNeeded = !AUXILIARY_DIAGRAM_DOCKS_ENABLED && SQL_DOCK_ENABLED && wantSql;
		boolean sqlIn = sql.getDockParent() != null;
		boolean planTextNeeded = !AUXILIARY_DIAGRAM_DOCKS_ENABLED && PLAN_TEXT_DOCK_ENABLED && wantPlanText;
		boolean planTextIn = planText.getDockParent() != null;
		boolean slidersNeeded = !AUXILIARY_DIAGRAM_DOCKS_ENABLED && SLIDERS_DOCK_ENABLED && wantSliders;
		boolean slidersIn = isEitherSliderDockParented();
		boolean stacked = isPropertiesStackedVertically();
		if (graphIn && (!wantProperties || propertiesIn) && (!sqlNeeded || sqlIn)
				&& (!planTextNeeded || planTextIn)
				&& (!slidersNeeded || slidersIn) && !stacked) {
			return;
		}
		if (graphIn && graph.getDockParent() != null) {
			graph.getDockParent().drag(graph);
		}
		if (propertiesIn && properties.getDockParent() != null) {
			properties.getDockParent().drag(properties);
		}
		if (sqlIn && sql.getDockParent() != null) {
			sql.getDockParent().drag(sql);
		}
		if (planTextIn && planText.getDockParent() != null) {
			planText.getDockParent().drag(planText);
		}
		if (timeSlider.getDockParent() != null) {
			timeSlider.getDockParent().drag(timeSlider);
		}
		if (costSlider.getDockParent() != null) {
			costSlider.getDockParent().drag(costSlider);
		}
		if (!AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			deployGraphPropertiesSliders(new CGrid(control));
			ensureDockControllerAttached();
			return;
		}
		CGrid grid = new CGrid(control);
		if (wantProperties) {
			grid.add(0, 0, 4.7, 1.0, graphDockable);
			grid.add(4.7, 0, 2.0, 1.0, propertiesDockable);
		} else {
			grid.add(0, 0, 1, 1, graphDockable);
		}
		control.getContentArea().deploy(grid);
		graphDockable.setVisible(true);
		if (wantProperties) {
			propertiesDockable.setVisible(true);
		}
		// deploy() detaches the station from the controller register. Drags search
		// that register, so an empty list cancels every drop and skips the preview.
		ensureDockControllerAttached();
	}

	private void ensureDockControllerAttached() {
		bibliothek.gui.DockController controller = control.getController();
		if (controller == null) {
			return;
		}
		bibliothek.gui.dock.SplitDockStation center = control.getContentArea().getCenter();
		if (center.getController() != controller) {
			center.setController(controller);
		}
		attachController(center.getRoot() == null ? null : center.getRoot().getChild(), controller);
		// Execute removes this panel from the window and Docking Frames drops the
		// station from DockRegister. The relocator only searches registered stations,
		// so with an empty register the drag starts and then cancels — no move, no
		// drop-preview boxes.
		bibliothek.gui.dock.control.DockRegister register = controller.getRegister();
		if (!java.util.Arrays.asList(register.listDockStations()).contains(center)) {
			register.add(center);
		}
		ensureUsableSplitDividers(center);
	}

	/** Default Basic dividers are ~4px and vanish on Dark; keep a grabable grip. */
	private static void ensureUsableSplitDividers(bibliothek.gui.dock.SplitDockStation center) {
		if (center == null) {
			return;
		}
		// Same strip as the batch-group drag bar: panel-colored, one hairline, three dots.
		center.setDividerSize(VerticalResizeBar.BAR_HEIGHT);
		// Resting dividers are otherwise invisible until the pointer is on them.
		if (!(center.getDividerStrategy() instanceof VisibleSplitDividerStrategy)) {
			center.setDividerStrategy(new VisibleSplitDividerStrategy());
		}
	}

	/**
	 * Plan Diagram scrollbars stay in the layout, painted with the same FlatLaf
	 * thumbs as the result grid. A previous Basic scrollbar painted the thick
	 * light grip with dots.
	 */
	private static void installDiagramScrollChrome(JScrollPane scroll, int wheelUnitIncrement) {
		if (scroll == null) {
			return;
		}
		scroll.putClientProperty(FlatClientProperties.SCROLL_BAR_SHOW_BUTTONS, Boolean.FALSE);
		if (scroll.getUI() instanceof BasicScrollPaneUI) {
			scroll.updateUI();
		}
		restoreFlatScrollBar(scroll.getVerticalScrollBar());
		restoreFlatScrollBar(scroll.getHorizontalScrollBar());
		scroll.getVerticalScrollBar().setUnitIncrement(wheelUnitIncrement);
		scroll.getHorizontalScrollBar().setUnitIncrement(wheelUnitIncrement);
		scroll.revalidate();
		scroll.repaint();
	}

	private static void restoreFlatScrollBar(JScrollBar bar) {
		if (bar == null) {
			return;
		}
		if (bar.getUI() instanceof BasicScrollBarUI) {
			bar.setOpaque(false);
			bar.setPreferredSize(null);
			bar.updateUI();
		}
	}

	private static void attachController(bibliothek.gui.dock.station.split.SplitNode node,
			bibliothek.gui.DockController controller) {
		if (node == null) {
			return;
		}
		if (node instanceof bibliothek.gui.dock.station.split.Leaf leaf) {
			bibliothek.gui.Dockable dockable = leaf.getDockable();
			if (dockable != null) {
				if (dockable.getController() != controller) {
					dockable.setController(controller);
				}
				if (dockable instanceof StackDockStation stack) {
					bibliothek.gui.dock.control.DockRegister register = controller.getRegister();
					if (!java.util.Arrays.asList(register.listDockStations()).contains(stack)) {
						register.add(stack);
					}
					for (int i = 0; i < stack.getDockableCount(); i++) {
						bibliothek.gui.Dockable child = stack.getDockable(i);
						if (child != null && child.getController() != controller) {
							child.setController(controller);
						}
					}
				}
			}
			return;
		}
		for (int i = 0; i < node.getMaxChildrenCount(); i++) {
			attachController(node.getChild(i), controller);
		}
	}

	private void refreshOfficialDockTitles() {
		bibliothek.gui.DockController controller = control.getController();
		if (controller == null) {
			return;
		}
		bibliothek.gui.dock.title.DockTitleVersion version = controller.getDockTitleManager().getVersion(
				"split", bibliothek.gui.dock.themes.basic.BasicDockTitleFactory.FACTORY);
		bibliothek.gui.dock.station.split.SplitNode child = control.getContentArea().getCenter().getRoot().getChild();
		refreshOfficialDockTitles(child, version);
	}

	private static void refreshOfficialDockTitles(bibliothek.gui.dock.station.split.SplitNode node,
			bibliothek.gui.dock.title.DockTitleVersion version) {
		if (node == null) {
			return;
		}
		if (node instanceof bibliothek.gui.dock.station.split.Leaf leaf) {
			bibliothek.gui.dock.station.StationChildHandle handle = leaf.getDockableHandle();
			if (handle != null) {
				bibliothek.gui.dock.station.DockableDisplayer displayer = handle.getDisplayer();
				// After Execute the displayer can lose its controller, so the drag relocator
				// never hears about the title. Put the controller back before requesting it.
				if (displayer != null && displayer.getController() == null && version != null) {
					bibliothek.gui.DockController controller = version.getController();
					if (controller != null) {
						displayer.setController(controller);
					}
				}
				handle.setTitleRequest(version, true);
				displayer = handle.getDisplayer();
				if (displayer != null && displayer.getTitle() == null && handle.getTitle() != null) {
					displayer.setTitle(handle.getTitle());
				}
				if (displayer != null && displayer.getTitle() != null && displayer.getController() != null) {
					try {
						displayer.getController().addRepresentative(displayer.getTitle());
					} catch (RuntimeException ignored) {
						// Already registered with the drag relocator.
					}
				}
				if (displayer instanceof JComponent component) {
					component.revalidate();
					component.doLayout();
				}
			}
			return;
		}
		for (int i = 0; i < node.getMaxChildrenCount(); i++) {
			refreshOfficialDockTitles(node.getChild(i), version);
		}
	}

	/** Pause want* sync while BatchResultsHost detaches/re-embeds this panel. */
	public void setSuppressVisibilityTracking(boolean suppress) {
		this.suppressVisibilityTracking = suppress;
	}

	/** Test/probe helper: count showing BasicDockTitle strips under this panel. */
	public int countShowingDockTitles() {
		return countShowingDockTitles(this);
	}

	private static int countShowingDockTitles(Container root) {
		int n = 0;
		for (java.awt.Component c : root.getComponents()) {
			if (c instanceof bibliothek.gui.dock.themes.basic.BasicDockTitle
					&& c.isShowing() && c.getHeight() >= 18) {
				n++;
			}
			if (c instanceof Container) {
				n += countShowingDockTitles((Container) c);
			}
		}
		return n;
	}

	/** Test/probe helper: true when Properties is stacked full-width above/below the graph. */
	public boolean isPropertiesStackedVertically() {
		java.util.List<bibliothek.gui.dock.themes.basic.BasicDockableDisplayer> displayers =
				new java.util.ArrayList<>();
		collectDisplayers(this, displayers);
		if (displayers.size() < 2) {
			return false;
		}
		int contentW = control.getContentArea().getWidth();
		if (contentW <= 0) {
			return false;
		}
		int fullWidth = 0;
		for (bibliothek.gui.dock.themes.basic.BasicDockableDisplayer d : displayers) {
			if (d.getWidth() >= contentW - 8) {
				fullWidth++;
			}
		}
		return fullWidth >= 2;
	}

	private static void collectDisplayers(Container root,
			java.util.List<bibliothek.gui.dock.themes.basic.BasicDockableDisplayer> out) {
		for (java.awt.Component c : root.getComponents()) {
			if (c instanceof bibliothek.gui.dock.themes.basic.BasicDockableDisplayer displayer) {
				out.add(displayer);
			}
			if (c instanceof Container child) {
				collectDisplayers(child, out);
			}
		}
	}

	private CDockableAdapter visibilitySyncListener(Runnable syncWant) {
		return new CDockableAdapter() {
			@Override
			public void visibilityChanged(CDockable dockable) {
				if (suppressVisibilityTracking) {
					return;
				}
				// Detach/reparent briefly reports every dockable as hidden — ignore that
				// so F4 / View → Properties wants are not poisoned mid-Execute.
				if (!isDisplayable() || !isShowing()) {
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

	/**
	 * Slider content for a dock tab. Minimum/preferred height is the <em>inner</em>
	 * value→ruler band only — the stack tab strip sits outside this component.
	 */
	private static JScrollPane createSliderScroll(SliderPanel panel, int wheelUnitIncrement) {
		JScrollPane scroll = new JScrollPane(panel,
				JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
			@Override
			public Dimension getMinimumSize() {
				// JScrollPane often ignores setMinimumSize(); SplitDockStation reads this.
				return new Dimension(SliderPanel.PANEL_MINIMUM_WIDTH, SliderPanel.panelSliderBandHeight());
			}

			@Override
			public Dimension getPreferredSize() {
				return new Dimension(320,
						SliderPanel.panelSliderBandHeight() + SliderPanel.defaultHeightExtra());
			}
		};
		scroll.getVerticalScrollBar().setUnitIncrement(wheelUnitIncrement);
		return scroll;
	}

	private boolean sliderSplitMinGuardInstalled;

	/** Tab strip + value→ruler band — hard floor for the slider dock leaf. */
	private static int sliderLeafMinimumHeight() {
		return SliderPanel.panelSliderBandHeight() + SliderPanel.PANEL_SLIDER_TAB_STRIP;
	}

	/** Opening height: the floor, plus one line of tick numbers and a little air. */
	private static int sliderLeafDefaultHeight() {
		return sliderLeafMinimumHeight() + SliderPanel.defaultHeightExtra();
	}

	/**
	 * Prevent the slider strip from being dragged shorter than the value→ruler band.
	 * {@code setMinimumLeafSize} alone is ignored once a leaf has a displayer — the
	 * displayer uses the dockable component's {@code getMinimumSize()}, and divider
	 * drags are clamped via {@link bibliothek.gui.dock.station.split.SplitLayoutManager}.
	 * Minimum stays the value→ruler floor. Preferred height is one tick-number line taller
	 * so the numbers are visible when the strip first opens.
	 */
	private void applySliderLeafMinimums() {
		bibliothek.gui.dock.SplitDockStation center = control.getContentArea().getCenter();
		int minH = sliderLeafMinimumHeight();
		int prefH = sliderLeafDefaultHeight();
		Dimension leafMin = new Dimension(SliderPanel.PANEL_MINIMUM_WIDTH, minH);
		center.setMinimumLeafSize(leafMin);

		// Stack / dockable component min is what Leaf.getMinimumSize() actually reads.
		int band = SliderPanel.panelSliderBandHeight();
		int bandPref = band + SliderPanel.defaultHeightExtra();
		forceComponentHeight(timeSliderDockable.getContentPane(), band, bandPref);
		forceComponentHeight(costSliderDockable.getContentPane(), band, bandPref);
		bibliothek.gui.DockStation parent = timeSliderDockable.intern().getDockParent();
		if (parent instanceof StackDockStation stack) {
			boolean slidersOnly = true;
			for (int i = 0; i < stack.getDockableCount(); i++) {
				bibliothek.gui.Dockable d = stack.getDockable(i);
				if (d != timeSliderDockable.intern() && d != costSliderDockable.intern()) {
					slidersOnly = false;
					break;
				}
			}
			if (slidersOnly) {
				forceComponentHeight(stack.getComponent(), minH, prefH);
				bibliothek.gui.dock.station.stack.StackDockComponent tabs = stack.getStackComponent();
				if (tabs != null) {
					forceComponentHeight(tabs.getComponent(), minH, prefH);
				}
			}
		} else {
			forceComponentHeight(timeSliderDockable.intern().getComponent(), minH, prefH);
			forceComponentHeight(costSliderDockable.intern().getComponent(), minH, prefH);
		}
		installSliderSplitMinimumGuard(center);
	}

	private static void forceComponentHeight(java.awt.Component component, int minHeight, int preferredHeight) {
		if (!(component instanceof JComponent jc)) {
			return;
		}
		Dimension cur = jc.getMinimumSize();
		int w = Math.max(SliderPanel.PANEL_MINIMUM_WIDTH, cur == null ? 0 : cur.width);
		jc.setMinimumSize(new Dimension(w, minHeight));
		jc.setPreferredSize(new Dimension(w, preferredHeight));
	}

	/** Clamp divider moves so the slider leaf never drops below {@link #sliderLeafMinimumHeight()}. */
	private void installSliderSplitMinimumGuard(bibliothek.gui.dock.SplitDockStation center) {
		if (sliderSplitMinGuardInstalled || center == null) {
			return;
		}
		sliderSplitMinGuardInstalled = true;
		center.setSplitLayoutManager(new bibliothek.gui.dock.station.split.DefaultSplitLayoutManager() {
			@Override
			public double validateDivider(bibliothek.gui.dock.SplitDockStation station, double divider,
					bibliothek.gui.dock.station.split.Node node) {
				double d = super.validateDivider(station, divider, node);
				return clampDividerForSliderLeaf(station, d, node);
			}
		});
	}

	private double clampDividerForSliderLeaf(bibliothek.gui.dock.SplitDockStation station, double divider,
			bibliothek.gui.dock.station.split.Node node) {
		if (node == null || node.getOrientation() != bibliothek.gui.dock.SplitDockStation.Orientation.VERTICAL) {
			return divider;
		}
		bibliothek.gui.dock.station.split.Leaf sliderLeaf = findSliderSplitLeaf(station);
		if (sliderLeaf == null) {
			return divider;
		}
		boolean sliderIsBottom = node.getRight() == sliderLeaf;
		boolean sliderIsTop = node.getLeft() == sliderLeaf;
		if (!sliderIsBottom && !sliderIsTop) {
			return divider;
		}
		// Same relative units DefaultSplitLayoutManager uses: pixels / heightFactor.
		double factor = station.getRoot().getHeightFactor();
		if (factor <= 0 || Double.isNaN(factor)) {
			return divider;
		}
		double nodeSize = node.getHeight();
		if (nodeSize <= 0) {
			return divider;
		}
		double needFrac = Math.min(0.5, (sliderLeafMinimumHeight() / factor) / nodeSize);
		if (sliderIsBottom) {
			return Math.min(divider, 1.0 - needFrac);
		}
		return Math.max(divider, needFrac);
	}

	private bibliothek.gui.dock.station.split.Leaf findSliderSplitLeaf(
			bibliothek.gui.dock.SplitDockStation station) {
		bibliothek.gui.Dockable sliderLeafDockable = timeSliderDockable.intern();
		bibliothek.gui.DockStation parent = sliderLeafDockable.getDockParent();
		if (parent instanceof StackDockStation stack) {
			sliderLeafDockable = stack.asDockable();
		}
		return station.getRoot().getLeaf(sliderLeafDockable);
	}

	private int sliderLeafSnapRetries;

	/**
	 * Open the slider leaf at the default height (floor plus one line of tick numbers).
	 * The user can still drag it down to {@link #sliderLeafMinimumHeight()} or taller.
	 */
	private void ensureSliderLeafAtMinimumHeight() {
		if (!SLIDERS_DOCK_ENABLED || !wantSliders || timeSliderPanel == null) {
			sliderLeafSnapRetries = 0;
			return;
		}
		applySliderLeafMinimums();
		bibliothek.gui.dock.SplitDockStation split = control.getContentArea().getCenter();
		bibliothek.gui.dock.station.split.Leaf leaf = findSliderSplitLeaf(split);
		if (leaf == null || !(leaf.getParent() instanceof bibliothek.gui.dock.station.split.Node node)) {
			sliderLeafSnapRetries = 0;
			return;
		}
		if (node.getOrientation() != bibliothek.gui.dock.SplitDockStation.Orientation.VERTICAL) {
			sliderLeafSnapRetries = 0;
			return;
		}
		boolean sliderIsBottom = node.getRight() == leaf;
		boolean sliderIsTop = node.getLeft() == leaf;
		if (!sliderIsBottom && !sliderIsTop) {
			sliderLeafSnapRetries = 0;
			return;
		}
		double factor = split.getRoot().getHeightFactor();
		double nodeSize = node.getHeight();
		if (factor <= 0 || Double.isNaN(factor) || nodeSize <= 0) {
			if (sliderLeafSnapRetries++ < 8) {
				SwingUtilities.invokeLater(this::ensureSliderLeafAtMinimumHeight);
			} else {
				sliderLeafSnapRetries = 0;
			}
			return;
		}
		sliderLeafSnapRetries = 0;
		double needFrac = Math.min(0.5, (sliderLeafDefaultHeight() / factor) / nodeSize);
		double target = sliderIsBottom ? (1.0 - needFrac) : needFrac;
		if (Math.abs(node.getDivider() - target) > 1e-4) {
			node.setDivider(target);
			split.updateBounds();
		}
	}

	private boolean isEitherSliderDockParented() {
		return timeSliderDockable.intern().getDockParent() != null
				|| costSliderDockable.intern().getDockParent() != null;
	}

	private void setSliderDockablesVisible(boolean visible) {
		timeSliderDockable.setVisible(visible);
		costSliderDockable.setVisible(visible);
	}

	private static DefaultSingleCDockable createInnerDockable(String id, String title, java.awt.Component content) {
		DefaultSingleCDockable dockable = new DefaultSingleCDockable(id, title, content);
		// Title is the drag handle when alone in a split; syncStackedTitleBars() hides it
		// once the dockable is stacked under tabs (where the title is redundant).
		dockable.setTitleShown(true);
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
		if (ID_PLAN_TEXT.equals(id)) {
			return DockPanelIcons.plans();
		}
		if (ID_SLIDERS.equals(id) || ID_TIME_SLIDER.equals(id) || ID_COST_SLIDER.equals(id)) {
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
		putText(texts, "normalize.in", "Restore");
		putText(texts, "normalize.in.tooltip", "Restore");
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

	/** The per-diagram toolbar owned by this tab (may be null). */
	public PlanDiagramToolbar getDiagramToolbar() {
		return toolbar;
	}

	/** Match this tab's Find strip to its own toolbar checkbox (per-diagram state). */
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
		// Do NOT call control.destroy() here: BatchResultsHost reparents DiagramDockingPanel
		// across diagramPark / tabs on every showGroups() refresh, which fires removeNotify().
		// Destroying CControl kills DockRelocator (tab dragging), theme colors, and Maximize.
		super.removeNotify();
	}

	/** Permanently tear down Docking Frames when a diagram tab is discarded for good. */
	public void disposeDocking() {
		try {
			control.destroy();
		} catch (RuntimeException ignored) {
			// tab tear-down best-effort
		}
	}
}
