
package com.williammeitzen.peps.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Stroke;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Window;
import java.awt.font.TextAttribute;
import java.text.AttributedString;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RectangularShape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.ImageTranscoder;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.json.simple.DeserializationException;
import org.json.simple.JsonArray;
import org.json.simple.JsonObject;
import org.json.simple.Jsoner;
import com.williammeitzen.peps.gui.Utils.LineThicknesses;
import com.williammeitzen.peps.gui.Utils.PercentageBy;
import com.williammeitzen.peps.gui.Utils.PlanLayoutOrientation;
import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;
import com.williammeitzen.peps.model.OperatorWarnings;
import com.williammeitzen.peps.model.Pev2Metrics;
import com.williammeitzen.peps.model.PlanFormat;

//import com.github.cliftonlabs.json_simple.JsonException;
//import com.github.cliftonlabs.json_simple.JsonArray;
//import com.github.cliftonlabs.json_simple.JsonObject;
//import com.github.cliftonlabs.json_simple.Jsoner;

public class PlanGraphPanel extends JPanel implements MouseListener, MouseMotionListener {

	// will be good to study source code behind cost calculations:
	// https://github.com/postgres/postgres/blob/master/src/backend/optimizer/path/costsize.c
	
	private static final long serialVersionUID = 1L;
	//private JTabbedPane tabPane;
	private JTabbedPane objCurrentPlanTabs;
	private int operatorCount;
	/** Session + config preference shared across all plan diagrams. */
	private static int preferredZoomPercentage = 100;
	private static boolean suppressZoomPreferenceSave = false;
	/** Shared Percentage By preference (default Operator Time / EXCLUSIVE_TIME). */
	private static PercentageBy preferredPercentageBy = PercentageBy.EXCLUSIVE_TIME;
	/** Shared Line Thickness By preference. */
	private static LineThicknesses preferredLineThicknessBy = LineThicknesses.ACTUAL_DATA_MASS;
	/** Shared Cost vs Time Difference slider preference (1=TIME, 2=COST). */
	private static int preferredSliderType = SliderPanel.SLIDER_TYPE_COST;
	/** Shared Plan Diagram layout orientation (root edge / cross packing). */
	private static PlanLayoutOrientation preferredPlanLayout = PlanLayoutOrientation.LEFT_TOP;
	/** Skip config writes while applying auto-fallback for a given plan. */
	private static boolean suppressDiagramOptionSave = false;
	private int intZoomPercentage = preferredZoomPercentage;
	private PercentageBy percentageBy = preferredPercentageBy;
	private LineThicknesses enmLineThicknessBy = preferredLineThicknessBy;
	private PlanLayoutOrientation planLayoutOrientation = preferredPlanLayout;
	/**
	 * Orientation the current geometry was built for. Batch diagrams share one
	 * PlanSourcePanel, so its layout-dirty flag is cleared by whichever paints first.
	 */
	private PlanLayoutOrientation geometryPlanLayout;
	private Double dblPlanTimeSliderMs = 0d;
	private Double dblPlanCostSlider = 0d;
	private int sliderType = preferredSliderType; // SLIDER_TYPE_TIME -or- SLIDER_TYPE_COST
	
	private int maxUnitIncrement = 50;
	private Map<Integer, List<Shape>> propertyVsShapesMap = new HashMap<>();
	private Map<Integer, List<Shape>> showWorkerToggleVsShapesMap = new HashMap<>();
	/** Chip rectangles painted this frame → hover tooltip text. */
	private final List<WarningChipHit> warningChipHits = new ArrayList<>();
	private Integer hoveredOperatorId = null;
	private Integer selectedOperatorId = null;

	private static final class WarningChipHit {
		final Rectangle bounds;
		final String tooltip;

		WarningChipHit(Rectangle bounds, String tooltip) {
			this.bounds = bounds;
			this.tooltip = tooltip;
		}
	}
	
	private Integer idExplainPlan;
	private Integer intXDimension = 5000;
	private Integer intYDimension = 5000;
	/** When set, paint/rebuild uses this Plan Source instead of tab 0 (Compare Plans batch generate). */
	private PlanSourcePanel planSourceOverride = null;
	/** Permanent owner for satellite batch diagrams (synthetic plan ids). */
	private PlanSourcePanel owningPlanSource;
	/** Skip writing the explain_plans row (batch satellite builds). */
	private boolean suppressExplainPlanRowUpdate;
	/** Fingerprint of plan text last built into sqlite for this graph. */
	private String lastBuiltPlanFingerprint;
	/**
	 * SQL shown in this diagram's dock. Null falls back to the plan source
	 * (first EXPLAIN in the script). Batch diagrams set the statement they explain.
	 */
	private String diagramDisplaySql;
	private boolean suppressDiagramBusyCursor = false;

	private Integer GRAPH_TOP_MARGIN = 25; // zoom has no effect on margins
	/** Frames the leftmost operator box stroke (column layout starts at x=0). */
	private Integer GRAPH_LEFT_MARGIN = 25; // zoom has no effect on margins
	private Integer GRAPH_BOTTOM_MARGIN = 50; // zoom has no effect on margins
	private Integer GRAPH_RIGHT_MARGIN = 50; // zoom has no effect on margins
	private Color OPERATOR_BOX_COLOR = new Color(0x47, 0x55, 0x69); // slate
	private Integer OPERATOR_BOX_THICKNESS = 1; // zoom has no effect on operator box thickness
	private Integer OPERATOR_BOX_CORNER_RADIUS = 8;
	/** Opacity for operators with Actual Loops = 0 (never executed). */
	private static final float NEVER_EXECUTED_ALPHA = 0.42f;
	/** Property ids with Actual Loops = 0 for the diagram currently being painted. */
	private Set<Integer> neverExecutedOperatorIds = Collections.emptySet();
	private Integer OPERATOR_BOX_WIDTH = 40; // zoom affects box dimensions
	private Integer OPERATOR_BOX_HEIGHT = 40; // zoom affects box dimensions
	private Integer HORIZONTAL_SPACE = 40; // gutters between operators (see withZoomSpacing)
	private Integer VERTICAL_SPACE = 60; // gutters between operators (see withZoomSpacing)
	private String OPERATOR_FONT_NAME = Font.DIALOG; // matched to Plan Source labels via Label.font
	private int OPERATOR_FONT_STYLE = Font.PLAIN;
	private int OPERATOR_FONT_SIZE = 12;
	private Color OPERATOR_FONT_FOREGROUND_COLOR = new Color(0x1D, 0x4E, 0x89);
	private static final Color OPERATOR_FONT_FOREGROUND_COLOR_DARK = new Color(0xF1, 0xF5, 0xF9); // soft white
	
	// arrow fonts and colors
	private Color ARROW_LINE_COLOR = new Color(0x25, 0x63, 0xEB);
	private Color ARROW_LINE_COLOR_END = new Color(0x93, 0xC5, 0xFD);
	private int ARROW_MINIMUM_HORIZONTAL_DISTANCE = 15;
	
	private String ACTUAL_MASS_ARROW_FONT_NAME = "Arial";
	/** Plain: mass is actual/estimated rows × Plan Width, not measured bytes. */
	private int ACTUAL_MASS_ARROW_FONT_STYLE = Font.PLAIN;
	private int ACTUAL_MASS_ARROW_FONT_SIZE = 13;
	private Color ACTUAL_MASS_ARROW_FONT_COLOR = new Color(0xDC, 0x26, 0x26);
	
	private String ESTIMATED_MASS_ARROW_FONT_NAME = "Arial";
	private int ESTIMATED_MASS_ARROW_FONT_STYLE = Font.PLAIN;
	/** Same size as actual-mass arrows; both are Plan Width estimates. */
	private int ESTIMATED_MASS_ARROW_FONT_SIZE = 13;
	private Color ESTIMATED_MASS_ARROW_FONT_COLOR = new Color(0xDC, 0x26, 0x26);
	
	private String ACTUAL_ROWS_ARROW_FONT_NAME = "Arial";
	private int ACTUAL_ROWS_ARROW_FONT_STYLE = Font.BOLD;
	private int ACTUAL_ROWS_ARROW_FONT_SIZE = 13;
	private Color ACTUAL_ROWS_ARROW_FONT_COLOR = new Color(0xDC, 0x26, 0x26);
	
	private String ESTIMATED_ROWS_ARROW_FONT_NAME = "Arial";
	private int ESTIMATED_ROWS_ARROW_FONT_STYLE = Font.PLAIN;
	private int ESTIMATED_ROWS_ARROW_FONT_SIZE = 12;
	private Color ESTIMATED_ROWS_ARROW_FONT_COLOR = new Color(0xDC, 0x26, 0x26);
	
	/** Same red as row-count labels; width-0 bitmap nodes still show rows, not mass. */
	private Color PLAN_WIDTH_0_ARROW_FONT_COLOR = new Color(0xDC, 0x26, 0x26);
	
	/**
	 * Shared hotspot fill for diagram 1st-place / Calculated Properties hotspots
	 * (loud yellow so 1st place outranks 2nd on dark UI).
	 */
	public static final Color HOTSPOT_HIGHLIGHT_BACKGROUND = Color.yellow;
	/** Shared hotspot text on {@link #HOTSPOT_HIGHLIGHT_BACKGROUND}. */
	public static final Color HOTSPOT_HIGHLIGHT_FOREGROUND = Color.red;
	/** Quiet 2nd-place fill (yellow text on dark red). */
	public static final Color HOTSPOT_SECOND_BACKGROUND = new Color(0x3B, 0x0A, 0x0A);
	/** Quiet 2nd-place text on {@link #HOTSPOT_SECOND_BACKGROUND}. */
	public static final Color HOTSPOT_SECOND_FOREGROUND = Color.yellow;

	/**
	 * When {@code true}, Execute embeds a PEPS-built {@code "PostgreSQL Environment"}
	 * object (from {@code version()}, {@code pg_settings}, and the Query text) into
	 * plan JSON. Keep {@code false} so the plan field is EXPLAIN-only and pasteable
	 * into external tools (e.g. explain.dalibo.com). Flip to {@code true} to restore
	 * the legacy inject behavior; Properties still show Environment on older plans.
	 */
	private static final boolean EMBED_POSTGRESQL_ENVIRONMENT_IN_PLAN_JSON = false;

	private Color HIGHLIGHT_1_FONT_FOREGROUND_COLOR = HOTSPOT_HIGHLIGHT_FOREGROUND;
	private Color HIGHLIGHT_1_FONT_BACKGROUND_COLOR = HOTSPOT_HIGHLIGHT_BACKGROUND;
	private Color HIGHLIGHT_2_FONT_FOREGROUND_COLOR = HOTSPOT_SECOND_FOREGROUND;
	private Color HIGHLIGHT_2_FONT_BACKGROUND_COLOR = HOTSPOT_SECOND_BACKGROUND;

	/** Yellow find-match underline fill (substring highlights from Ctrl+F / Find). */
	private static final Color FIND_MATCH_BACKGROUND = new Color(0xFF, 0xEB, 0x3B);
	private static final Color FIND_MATCH_FOREGROUND = new Color(0x11, 0x18, 0x27);
	/** Active Find query; empty/null → no substring highlights. */
	private String findHighlightQuery = null;
	
	// for grey, keep all 3 numbers the same.
	// higher is lighter: (204, 204, 204) is lighter than (51, 51, 51)
	//private Color TIME_SLIDER_BACKGROUND_COLOR = Color.green;
	private Color TIME_SLIDER_BACKGROUND_COLOR = new Color(0, 190,  0); // light green
	private Color TIME_SLIDER_BACKGROUND_COLOR_FILLED = new Color(0, 125,  0); // dark green
	//private Color COST_SLIDER_BACKGROUND_COLOR = Color.darkGray;
	private Color COST_SLIDER_BACKGROUND_COLOR = new Color(190, 190, 190); // light gray
	private Color COST_SLIDER_BACKGROUND_COLOR_FILLED = new Color(125, 125, 125); // dark gray
	
	// worker fonts
	private String WORKER_TITLE_FONT_NAME = "Verdana";
	private int WORKER_TITLE_FONT_STYLE = Font.BOLD;
	private int WORKER_TITLE_FONT_SIZE = 10;
	private Color WORKER_TITLE_FONT_COLOR = Color.black;
	private String WORKER_TEXT_FONT_NAME = "Verdana";
	private int WORKER_TEXT_FONT_STYLE = Font.PLAIN;
	private int WORKER_TEXT_FONT_SIZE = 10;
	private Color WORKER_TEXT_FONT_COLOR = Color.black;
	
	private Integer intOldIDExplainPlan;
	/** When true, next paint re-runs toolbar enable even if plan id is unchanged (e.g. after folder selection). */
	private boolean needsDiagramToolbarRefresh = false;

	/** This diagram's own zoom / line-thickness toolbar, attached by DiagramDockingPanel. */
	private PlanDiagramToolbar diagramToolbar;

	/** Call after toolbar was blanked (folder-only) so the next diagram paint restores options. */
	public void requestDiagramToolbarRefresh() {
		needsDiagramToolbarRefresh = true;
	}

	public void setDiagramToolbar(PlanDiagramToolbar toolbar) {
		this.diagramToolbar = toolbar;
	}

	public PlanDiagramToolbar getDiagramToolbar() {
		return diagramToolbar;
	}
	
	public PlanGraphPanel(JTabbedPane objCurrentPlanTabs) {
		boolean bolShowProperties = false;
		this.objCurrentPlanTabs = objCurrentPlanTabs;
		this.intZoomPercentage = preferredZoomPercentage;
		this.percentageBy = preferredPercentageBy;
		this.enmLineThicknessBy = preferredLineThicknessBy;
		this.planLayoutOrientation = preferredPlanLayout;
		this.sliderType = preferredSliderType;
		this.addMouseListener(this);
		this.addMouseMotionListener(this);
		// Empty string enables ToolTipManager without a panel-wide default tip.
		setToolTipText("");
		syncThemeSurface();
		if (bolShowProperties == true) { System.out.println("PlanGraphPanel constructor"); }
	}

	/** Load shared zoom from config (call once after {@link Database#init()}). */
	public static void loadPreferredZoomFromConfig() {
		preferredZoomPercentage = Database.loadDiagramZoomPercent();
	}

	/**
	 * Load Percentage By, Line Thickness By, slider mode, and plan layout from config
	 * (call once after {@link Database#init()}).
	 */
	public static void loadPreferredDiagramOptionsFromConfig() {
		preferredPercentageBy = parsePercentageBy(Database.loadDiagramPercentageBy());
		preferredLineThicknessBy = parseLineThicknessBy(Database.loadDiagramLineThicknessBy());
		preferredSliderType = Database.loadDiagramSliderType();
		preferredPlanLayout = parsePlanLayoutOrientation(Database.loadDiagramPlanLayout());
	}

	private static PercentageBy parsePercentageBy(String raw) {
		if (raw == null || raw.isBlank()) {
			return PercentageBy.EXCLUSIVE_TIME;
		}
		try {
			return PercentageBy.valueOf(raw.trim());
		} catch (IllegalArgumentException ex) {
			return PercentageBy.EXCLUSIVE_TIME;
		}
	}

	private static LineThicknesses parseLineThicknessBy(String raw) {
		if (raw == null || raw.isBlank()) {
			return LineThicknesses.ACTUAL_DATA_MASS;
		}
		try {
			return LineThicknesses.valueOf(raw.trim());
		} catch (IllegalArgumentException ex) {
			return LineThicknesses.ACTUAL_DATA_MASS;
		}
	}

	private static PlanLayoutOrientation parsePlanLayoutOrientation(String raw) {
		if (raw == null || raw.isBlank()) {
			return PlanLayoutOrientation.LEFT_TOP;
		}
		try {
			return PlanLayoutOrientation.valueOf(raw.trim());
		} catch (IllegalArgumentException ex) {
			return PlanLayoutOrientation.LEFT_TOP;
		}
	}

	public static int getPreferredZoomPercentage() {
		return preferredZoomPercentage;
	}

	public static PercentageBy getPreferredPercentageBy() {
		return preferredPercentageBy;
	}

	public static LineThicknesses getPreferredLineThicknessBy() {
		return preferredLineThicknessBy;
	}

	public static int getPreferredSliderType() {
		return preferredSliderType;
	}

	public static PlanLayoutOrientation getPreferredPlanLayout() {
		return preferredPlanLayout;
	}

	public PlanLayoutOrientation getPlanLayoutOrientation() {
		return planLayoutOrientation;
	}

	/**
	 * Apply a shared plan-layout preference: persist, mark open diagrams dirty, and
	 * rebuild geometry on next paint.
	 */
	public static void setPreferredPlanLayout(PlanLayoutOrientation orientation) {
		if (orientation == null) {
			orientation = PlanLayoutOrientation.LEFT_TOP;
		}
		if (preferredPlanLayout == orientation) {
			return;
		}
		preferredPlanLayout = orientation;
		Database.saveDiagramPlanLayout(orientation.name());
	}

	/**
	 * Apply the shared zoom preference without rewriting config (used when switching plans).
	 */
	public void applyPreferredZoom() {
		if (intZoomPercentage == preferredZoomPercentage) {
			return;
		}
		suppressZoomPreferenceSave = true;
		try {
			setZoomPercentage(preferredZoomPercentage);
		} finally {
			suppressZoomPreferenceSave = false;
		}
	}

	@Override
	public String getToolTipText(MouseEvent event) {
		if (event != null) {
			synchronized (warningChipHits) {
				for (int i = warningChipHits.size() - 1; i >= 0; i--) {
					WarningChipHit hit = warningChipHits.get(i);
					if (hit.bounds.contains(event.getPoint())) {
						return hit.tooltip;
					}
				}
			}
		}
		return null;
	}

	/** Keep the diagram canvas on the active scheme surface (avoids a light panel under Dark). */
	public void syncThemeSurface() {
		setOpaque(true);
		// ColorUIResource so a later LAF/scheme swap can replace this fill.
		setBackground(new javax.swing.plaf.ColorUIResource(UiTheme.surfaceColor()));
	}

	public void paint(Graphics g) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("paint(Graphics g)"); }
		super.paint(g);
		if (idExplainPlan != null
				&& (intOldIDExplainPlan == null || !intOldIDExplainPlan.equals(idExplainPlan)
						|| needsDiagramToolbarRefresh)) {
			if (bolShowProperties == true) { System.out.println("enableLineThicknessByAndPercentageByButtons()"); }
			// Refresh enablement; keep persisted Percentage By / Line Thickness when still valid.
			enableLineThicknessByAndPercentageByButtons(idExplainPlan);
			intOldIDExplainPlan = idExplainPlan;
			needsDiagramToolbarRefresh = false;
		}
	}

	/**
	 * Wait cursor for diagram construction. Avoids the glass pane — showing it
	 * mid-paint re-enters painting and can leave the diagram blank.
	 */
	static void setDiagramBusyCursor(Component source, boolean busy) {
		if (source == null) {
			return;
		}
		Window window = SwingUtilities.getWindowAncestor(source);
		if (window == null) {
			window = source instanceof Window ? (Window) source : null;
		}
		if (window == null) {
			return;
		}
		window.setCursor(busy
				? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR)
				: Cursor.getDefaultCursor());
	}

	/** True when explain_plan_generated_values has a row for this plan. */
	public boolean hasGeneratedPlanValues() {
		if (idExplainPlan == null) {
			return false;
		}
		JsonObject row = Database.row(
				"select id_explain_plan from explain_plan_generated_values where id_explain_plan = "
						+ idExplainPlan);
		return row != null && row.get("id_explain_plan") != null;
	}

	/** Plan Source used when this graph is not the plan's primary diagram. */
	public void setOwningPlanSource(PlanSourcePanel source) {
		this.owningPlanSource = source;
	}

	/** Statement for this diagram's SQL dock, or null to use the plan-source default. */
	public String getDiagramDisplaySql() {
		return diagramDisplaySql;
	}

	public void setDiagramDisplaySql(String sql) {
		this.diagramDisplaySql = sql == null || sql.isBlank() ? null : sql;
	}

	/**
	 * Build sqlite annotations / generated values from the given Plan Source JSON
	 * without requiring the Plan Diagram tab to be visible. Used by Compare Plans.
	 */
	public boolean ensurePlanDataGenerated(PlanSourcePanel source) {
		if (source == null) {
			return false;
		}
		return ensurePlanDataGenerated(source, source.getJsonPlanTextForDiagram(), false);
	}

	/**
	 * Build diagram data from an explicit plan text (multi-EXPLAIN batches).
	 * {@code skipPlanRowUpdate} avoids writing the saved explain_plans row for satellite ids.
	 */
	public boolean ensurePlanDataGenerated(PlanSourcePanel source, String planText, boolean skipPlanRowUpdate) {
		if (source == null || idExplainPlan == null) {
			return false;
		}
		if (planText == null || planText.isBlank()) {
			return false;
		}
		String fingerprint = PlanSourcePanel.normalizeJsonPlanText(planText);
		if (hasGeneratedPlanValues() && fingerprint.equals(lastBuiltPlanFingerprint)) {
			return true;
		}
		planSourceOverride = source;
		suppressDiagramBusyCursor = true;
		suppressExplainPlanRowUpdate = skipPlanRowUpdate;
		try {
			source.setDiagramPlanTextOverride(planText);
			source.setPlanSourceButtonClicked(PlanSourcePanel.SHOW_JSON_PLAN_DIAGRAM);
			source.setPlanTextIsDirty(true);
			int w = Math.max(1, getWidth());
			int h = Math.max(1, getHeight());
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics2D g2 = img.createGraphics();
			try {
				paintComponent(g2);
			} finally {
				g2.dispose();
			}
			if (hasGeneratedPlanValues()) {
				lastBuiltPlanFingerprint = fingerprint;
				return true;
			}
			return false;
		} finally {
			source.clearDiagramPlanTextOverride();
			planSourceOverride = null;
			suppressDiagramBusyCursor = false;
			suppressExplainPlanRowUpdate = false;
		}
	}

	/**
	 * Result of connecting and running EXPLAIN (and optional before/after commands)
	 * on a worker thread. Does not touch Swing components.
	 */
	public static final class ServerExplainResult {
		public final boolean cancelled;
		public final boolean exceptionOccurred;
		public final String error;
		public final String planText;

		private ServerExplainResult(boolean cancelled, boolean exceptionOccurred, String error, String planText) {
			this.cancelled = cancelled;
			this.exceptionOccurred = exceptionOccurred;
			this.error = error;
			this.planText = planText;
		}

		static ServerExplainResult ok(String planText) {
			return new ServerExplainResult(false, false, null, planText);
		}

		static ServerExplainResult failed(String error) {
			return new ServerExplainResult(false, true, error, null);
		}

		static ServerExplainResult cancelled() {
			return new ServerExplainResult(true, true, Database.QUERY_CANCELLED_MESSAGE, null);
		}
	}

	/**
	 * Connect, run optional before-command, EXPLAIN, and optional after-command.
	 * Intended for a background thread; uses {@link Database#requestQueryCancel()}.
	 */
	public ServerExplainResult fetchExplainFromServer(PlanSourcePanel source) {
		if (source == null) {
			return ServerExplainResult.failed("No plan source panel.");
		}
		Database.beginCancellableWork();
		try {
			List<Object> objPGInit = Database.pg_init(source.getPlanSourceFromQueryServerField(),
					source.getPlanSourceFromQueryPortField(),
					source.getPlanSourceFromQueryDatabaseField(),
					source.getPlanSourceFromQueryUserField(),
					source.getPlanSourceFromQueryPasswordField(),
					source.getPlanSourceFromQueryPreCommandField());
			boolean bolExceptionOccurred = (boolean) objPGInit.get(0);
			String strError = (String) objPGInit.get(1);
			if (Database.isCancelRequested() || Database.isQueryCancelledMessage(strError)) {
				return ServerExplainResult.cancelled();
			}
			if (bolExceptionOccurred) {
				return ServerExplainResult.failed(strError);
			}

			List<Object> objPGGetPlan = Database.pg_getPlan(source.getSQLQueryText());
			bolExceptionOccurred = (boolean) objPGGetPlan.get(0);
			strError = (String) objPGGetPlan.get(1);
			String rawPlanFromServer = (String) objPGGetPlan.get(2);
			if (Database.isCancelRequested() || Database.isQueryCancelledMessage(strError)) {
				return ServerExplainResult.cancelled();
			}
			if (bolExceptionOccurred) {
				return ServerExplainResult.failed(strError);
			}

			List<Object> objPGRunDML = Database.pg_dml(source.getPlanSourceFromQueryPostCommandField(), ";");
			bolExceptionOccurred = (boolean) objPGRunDML.get(0);
			strError = (String) objPGRunDML.get(1);
			if (Database.isCancelRequested() || Database.isQueryCancelledMessage(strError)) {
				return ServerExplainResult.cancelled();
			}
			if (bolExceptionOccurred) {
				return ServerExplainResult.failed(strError);
			}

			return ServerExplainResult.ok(rawPlanFromServer);
		} finally {
			Database.endCancellableWork();
		}
	}

	/**
	 * Run EXPLAIN against the database and build the diagram without switching tabs.
	 * On failure, {@link PlanSourcePanel#showJsonPlanExecutionError(String)} is used.
	 * Prefer the async path in Plan Source (fetch on a worker, then
	 * {@link #ensurePlanDataGenerated(PlanSourcePanel)}) so Cancel Query can run on the EDT.
	 */
	public boolean executeAndBuildDiagram(PlanSourcePanel source) {
		if (source == null || idExplainPlan == null) {
			return false;
		}
		ServerExplainResult fetch = fetchExplainFromServer(source);
		if (fetch.cancelled || fetch.exceptionOccurred) {
			source.showJsonPlanExecutionError(fetch.error != null ? fetch.error : Database.QUERY_CANCELLED_MESSAGE);
			return false;
		}
		source.clearJsonPlanErrorStyle();
		source.setJsonPlanText(fetch.planText);
		Database.updateExplainPlanText(idExplainPlan, source.getJsonPlanText());
		source.setShowPlanGraphButton(true);
		return ensurePlanDataGenerated(source);
	}

	private PlanSourcePanel resolvePlanSourcePanel() {
		if (planSourceOverride != null) {
			return planSourceOverride;
		}
		if (owningPlanSource != null) {
			return owningPlanSource;
		}
		if (objCurrentPlanTabs != null && objCurrentPlanTabs.getTabCount() > 0) {
			Component tab = objCurrentPlanTabs.getComponentAt(0);
			if (tab instanceof PlanSourcePanel planSource) {
				return planSource;
			}
		}
		Integer planId = getIdExplainPlan();
		if (planId == null) {
			return null;
		}
		java.awt.Window window = SwingUtilities.getWindowAncestor(this);
		if (window == null) {
			return null;
		}
		FormPanel formPanel = findComponentOfType(window, FormPanel.class);
		if (formPanel == null) {
			return null;
		}
		PlanEvent event = formPanel.plansMapper.get(planId);
		return event == null ? null : event.getPlanSourcePanel();
	}

	private static boolean isPlanDiagramConstructionAction(String buttonClicked) {
		return PlanSourcePanel.SHOW_JSON_PLAN_DIAGRAM.equals(buttonClicked)
				|| PlanSourcePanel.EXECUTE_AND_SHOW_PLAN_DIAGRAM.equals(buttonClicked);
	}

	public void paintComponent(Graphics g) { // what's the difference between paint and paintComponent?
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		boolean bolShowRetrievedJsonPlan = false;
		boolean bolShowFunctionName = false;
		boolean bolShowTiming = false;
		JsonObject jsonPGDatabaseMetadata;
		JsonArray jsnPGConfigurationSettings;
		JsonObject jsnPGConfigurationSetting;
		String strPostgreSQLEnvironment = "";
		String strSQL;
		String planText = "";
		String strPlanSourceButtonClicked;
		String strPlanName;
		boolean bolExceptionOccurred;
		String strError;
		boolean busyCursorShown = false;

		if (bolShowTiming == true) { System.out.println("before PlanGraphPanel.paintComponent(): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		super.paintComponent(g);

		if (bolShowFunctionName == true) { System.out.println("called paintComponent(Graphics g)"); }

		PlanSourcePanel objComponent = resolvePlanSourcePanel();
		if (objComponent == null) {
			return;
		}
		strPlanSourceButtonClicked = objComponent.getPlanSourceButtonClicked();

		boolean forceExecuteRebuild = PlanSourcePanel.EXECUTE_AND_SHOW_PLAN_DIAGRAM.equals(strPlanSourceButtonClicked);
		boolean showJsonAction = PlanSourcePanel.SHOW_JSON_PLAN_DIAGRAM.equals(strPlanSourceButtonClicked);
		boolean jsonNeedsRebuild = showJsonAction && objComponent.shouldRebuildDiagramFromCurrentJson();
		if (!suppressDiagramBusyCursor
				&& (forceExecuteRebuild || jsonNeedsRebuild || objComponent.getPlanTextIsDirty())) {
			setDiagramBusyCursor(this, true);
			busyCursorShown = true;
		}

		try {
		
		if (strPlanSourceButtonClicked != null && !suppressExplainPlanRowUpdate) {
			
			if (bolShowTiming == true) { System.out.println("before generate a new plan name(): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			strPlanName = objComponent.getPlanSourceFromQueryPlanNameField();

			// Conflict name if plan_name already exists on another row: "Name (N)"
			strSQL = "select plan_name from explain_plans where id_explain_plan <> " + idExplainPlan;
			java.util.List<String> existingNames = new java.util.ArrayList<>();
			JsonArray nameRows = Database.rows(strSQL);
			if (nameRows != null) {
				for (int i = 0; i < nameRows.size(); i++) {
					Object value = ((JsonObject) nameRows.get(i)).get("plan_name");
					if (value != null) {
						existingNames.add(String.valueOf(value));
					}
				}
			}
			String newPlanName = FormPanel.nextCopyName(strPlanName, existingNames);
			if (newPlanName == null)
				newPlanName = "";
			
			if (bolShowTiming == true) { System.out.println("after generate a new plan name(): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			// write fields to database
			// then get the plan name again, just in case it changed
		
			Database.updateExplainPlan(idExplainPlan, strPlanName, newPlanName,
					objComponent.getPlanSourceFromQueryServerField(),
					objComponent.getPlanSourceFromQueryPortField(),
					objComponent.getPlanSourceFromQueryDatabaseField(),
					objComponent.getPlanSourceFromQueryUserField(),
					objComponent.getPlanSourceFromQueryPasswordField(),
					objComponent.getPlanSourceFromQueryRememberPasswordCheckbox(),
					objComponent.getAuthenticationTypeCode(),
					objComponent.getPlanSourceFromQueryPreCommandField(),
					objComponent.getSQLQueryText(),
					objComponent.getPlanSourceFromQueryPostCommandField(),
					objComponent.getJsonPlanText());

			strSQL = "select plan_name from explain_plans where id_explain_plan = " + idExplainPlan + ";\n";
			if (bolShowSQL == true) { System.out.println(strSQL); }
			strPlanName = Database.row(strSQL).getString("plan_name");

			if (bolShowSQL == true) { System.out.println(strSQL); }
			
		}
		
		// get json text from sql command
		if (strPlanSourceButtonClicked != null && strPlanSourceButtonClicked.equals(PlanSourcePanel.EXECUTE_AND_SHOW_PLAN_DIAGRAM)) {
			// pg_init(String strServer, String strPort, String strDatabase, String strUser, String strPassword, String strPreCommand) 
			//Database.pg_init();
			List<Object> objPGInit = Database.pg_init(objComponent.getPlanSourceFromQueryServerField()
				, objComponent.getPlanSourceFromQueryPortField()
				, objComponent.getPlanSourceFromQueryDatabaseField()
				, objComponent.getPlanSourceFromQueryUserField()
				, objComponent.getPlanSourceFromQueryPasswordField()
				, objComponent.getPlanSourceFromQueryPreCommandField()
			);

			//List<Boolean, String, String> objPGGetPlan = Database.pg_getPlan(strSQL);
			bolExceptionOccurred = (boolean) objPGInit.get(0);
			strError = (String) objPGInit.get(1);
			if (bolExceptionOccurred == true) {
				objComponent.showJsonPlanExecutionError(strError);
				return;
			}

			// Optional PEPS metadata inject (off by default — see EMBED_POSTGRESQL_ENVIRONMENT_IN_PLAN_JSON).
			if (EMBED_POSTGRESQL_ENVIRONMENT_IN_PLAN_JSON) {
				// get just version string, like 9.6.5 or 12.0, then format it like 9.0605 or 12.0000
				strSQL = "select version() as pg_version;\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				jsonPGDatabaseMetadata = Database.pg_row(strSQL);
				String strPGVersionEnvironment = jsonPGDatabaseMetadata.getString("pg_version");
				String strPGVersionNumber = jsonPGDatabaseMetadata.getString("pg_version");
				strPGVersionNumber = strPGVersionNumber.replace("PostgreSQL", "");
				strPGVersionNumber = strPGVersionNumber.replaceAll("on.+", "");
				strPGVersionNumber = strPGVersionNumber.replaceAll(" ", "");
				strPGVersionNumber = strPGVersionNumber.replaceAll("\\(.+", "");
				strPGVersionNumber = Utils.formatPGVersionNumber(strPGVersionNumber);

				// get pg query and resource settings
				strPostgreSQLEnvironment = "\"PostgreSQL Environment\": {\n";
				strPostgreSQLEnvironment += "\"Version Number\": " + strPGVersionNumber + "\n";
				strPostgreSQLEnvironment += ", \"Version Environment\": \"" + strPGVersionEnvironment.replace("\"", "\\") + "\"\n";
				strPostgreSQLEnvironment += ", \"Query\": \"" + objComponent.getSQLQueryText().replace("\"", "\\") + "\"\n";
				strSQL = "select name as setting\n" +
						",case\n" +
						"  when unit = '8kB' then pg_size_pretty(cast(setting as bigint) * 8192)\n" +
						"  else setting || coalesce(' ' || unit, '')\n" +
						"end as setting_value\n" +
						"from pg_settings\n" +
						"where category like 'Query%' or category like 'Resource%'\n" +
						"order by name\n" +
						"";
				jsnPGConfigurationSettings = Database.pg_rows(strSQL);
				if (jsnPGConfigurationSettings != null) {
					for (int intRow = 0; intRow < jsnPGConfigurationSettings.size(); intRow++) {
						jsnPGConfigurationSetting = (JsonObject) jsnPGConfigurationSettings.get(intRow);
						strPostgreSQLEnvironment += "\n, \"" + jsnPGConfigurationSetting.getString("setting") + "\": ";
						strPostgreSQLEnvironment += "\"" + jsnPGConfigurationSetting.getString("setting_value") + "\"";
					}
				}
				strPostgreSQLEnvironment += "\n}\n";
			}

			strSQL = objComponent.getSQLQueryText();
			//planText = Database.pg_getPlan(strSQL);
			List<Object> objPGGetPlan = Database.pg_getPlan(strSQL);
			//List<Boolean, String, String> objPGGetPlan = Database.pg_getPlan(strSQL);
			bolExceptionOccurred = (boolean) objPGGetPlan.get(0);
			strError = (String) objPGGetPlan.get(1);
			String rawPlanFromServer = (String) objPGGetPlan.get(2);
			if (bolExceptionOccurred == true) {
				objComponent.showJsonPlanExecutionError(strError);
				return;
			}
			objComponent.clearJsonPlanErrorStyle();
			// Keep raw server result (JSON or text) in the plan field / SQLite.
			objComponent.setJsonPlanText(rawPlanFromServer);
			
			List<Object> objPGRunDML = Database.pg_dml(objComponent.getPlanSourceFromQueryPostCommandField(), ";");
			bolExceptionOccurred = (boolean) objPGRunDML.get(0);
			strError = (String) objPGRunDML.get(1);
			if (bolExceptionOccurred == true) {
				objComponent.showJsonPlanExecutionError(strError);
				return;
			}

			PlanFormat executedFormat = PlanSourcePanel.sniffPlanFormat(rawPlanFromServer);
			if (executedFormat == PlanFormat.JSON
					&& EMBED_POSTGRESQL_ENVIRONMENT_IN_PLAN_JSON
					&& !strPostgreSQLEnvironment.isEmpty()) {
				// Legacy: embed PEPS environment metadata in stored JSON.
				planText = rawPlanFromServer.replace("\"Plan\": {", strPostgreSQLEnvironment + ", \"Plan\": {");
				objComponent.setJsonPlanText(planText);
			} else {
				// EXPLAIN-only JSON/text — pasteable into external explain tools.
				planText = rawPlanFromServer;
			}

			Database.updateExplainPlanText(idExplainPlan, objComponent.getJsonPlanText());

			if (bolShowRetrievedJsonPlan == true) { System.out.println(planText); }
			
			// fill json field with plan text
			//objComponent.setJsonPlanText(planText); // already set earlier
			objComponent.setShowPlanGraphButton(true);

			// parse the whole plan
			objComponent.setPlanTextIsDirty(true);
			
			objComponent.setPlanSourceButtonClicked(null);
		}

		// get json text from textbox — rebuild only when plan content changed since last diagram
		if (strPlanSourceButtonClicked != null && strPlanSourceButtonClicked.equals(PlanSourcePanel.SHOW_JSON_PLAN_DIAGRAM)) {
			String fingerprint = PlanSourcePanel.normalizeJsonPlanText(objComponent.getJsonPlanTextForDiagram());
			
			if (bolShowRetrievedJsonPlan == true) { System.out.println(fingerprint); }
			
			if (objComponent.shouldRebuildDiagramFromJson(fingerprint)) {
				objComponent.setPlanTextIsDirty(true);
			}
			planText = "";
			
			objComponent.setPlanSourceButtonClicked(null);
		}

		if (objComponent.getPlanTextIsDirty() == true) {
			String fingerprint = PlanSourcePanel.normalizeJsonPlanText(objComponent.getJsonPlanTextForDiagram());
			// Stale dirty from editors: skip full rebuild when field content is unchanged (Execute always rebuilds)
			if (!forceExecuteRebuild && !objComponent.shouldRebuildDiagramFromJson(fingerprint)) {
				objComponent.setPlanTextIsDirty(false);
			}
		}

		boolean rebuiltPlanData = false;
		if (objComponent.getPlanTextIsDirty() == true) {
			operatorCount = -1;
			rebuiltPlanData = true;

			if (bolShowTiming == true) { System.out.println("before delete stuff: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			clearPlanData(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after delete stuff: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

			try {
				String rawField = objComponent.getJsonPlanTextForDiagram();
				planText = PlanSourcePanel.resolvePlanFieldToJson(rawField);
				// Legacy: for text plans executed this turn, stamp environment onto the
				// diagram-only JSON (field remains raw text).
				if (EMBED_POSTGRESQL_ENVIRONMENT_IN_PLAN_JSON
						&& !strPostgreSQLEnvironment.isEmpty()
						&& forceExecuteRebuild
						&& PlanSourcePanel.sniffPlanFormat(rawField) == PlanFormat.TEXT
						&& planText != null && planText.contains("\"Plan\"")) {
					planText = planText.replace("\"Plan\":{", strPostgreSQLEnvironment + ", \"Plan\":{");
					planText = planText.replace("\"Plan\": {", strPostgreSQLEnvironment + ", \"Plan\": {");
				}
			} catch (com.williammeitzen.peps.model.ExplainTextPlanConverter.ExplainTextPlanConvertException convertEx) {
				objComponent.showJsonPlanExecutionError(
						"Could not convert text plan to JSON for the diagram:\n" + convertEx.getMessage());
				rebuiltPlanData = false;
				return;
			}

			if (bolShowProperties == true) { System.out.println(planText); }
				
			if (!buildPlanData(idExplainPlan, planText)) {
				rebuiltPlanData = false;
				return;
			}
			
			if (bolShowTiming == true) { System.out.println("before updateButtonsToEnable: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateButtonsToEnable(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateButtonsToEnable: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			// (NEW PLACE) set total execution time or cost slider
			if (getSliderType() == SliderPanel.SLIDER_TYPE_TIME) {
				setTotalExecutionTimeSlider(idExplainPlan);
			} else if (getSliderType() == SliderPanel.SLIDER_TYPE_COST) {
				setTotalExecutionCostSlider(idExplainPlan);
			} else {
				System.out.println("Error in PlanGraphPanel.java: Unknown slider type");
			}

			// if workers are involved, the operator is considered a parallel leader. see how much work the leader's doing, if any. 
			if (bolShowTiming == true) { System.out.println("before setOperatorParallelLeadersAnnotationsTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			generateParallelLeadersAnnotationsData(idExplainPlan); // 3
			if (bolShowTiming == true) { System.out.println("after setOperatorParallelLeadersAnnotationsTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
		}
		
		if (objComponent.getPlanTextIsDirty() == true || objComponent.getLineThicknessByIsDirty() == true || objComponent.getZoomPercentageIsDirty() == true) {
			// write all possible line thickness (arrow) text, and thickness size numbers
			if (bolShowTiming == true) { System.out.println("before updateLineThicknessTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateLineThicknessTextData(idExplainPlan); // 4
			if (bolShowTiming == true) { System.out.println("after updateLineThicknessTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		}
	
		if (objComponent.getPlanTextIsDirty() == true) {
			if (bolShowTiming == true) { System.out.println("before copyPropertiesForSouth: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			copyPropertiesForSouth(idExplainPlan); // 5
			if (bolShowTiming == true) { System.out.println("after copyPropertiesForSouth: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before copyPropertiesForWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			copyPropertiesForWorkers(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after copyPropertiesForWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before copyPropertiesForParallelLeaders: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			copyPropertiesForParallelLeaders(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after copyPropertiesForParallelLeaders: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before calculatePercentagesBetweenWorkersAndParallelLeaders: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			calculatePercentagesBetweenWorkersAndParallelLeaders(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after calculatePercentagesBetweenWorkersAndParallelLeaders: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

			if (bolShowTiming == true) { System.out.println("before setHighlightFlagsFromWorkerAndParallelLeaderPercentageStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			setHighlightFlagsFromWorkerAndParallelLeaderPercentageStrings(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after setHighlightFlagsFromWorkerAndParallelLeaderPercentageStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before updateWorkerLabelStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateWorkerLabelStrings(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateWorkerLabelStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before updateParallelLeaderLabelStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateParallelLeaderLabelStrings(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateParallelLeaderLabelStrings: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		}
		
		if (objComponent.getPercentageByIsDirty() == true || objComponent.getPlanTextIsDirty() == true || objComponent.getZoomPercentageIsDirty() == true) {
	
			if (bolShowTiming == true) { System.out.println("before updateFontMetricsNorthOptionsWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateFontMetricsNorthOptionsWidthAndHeight(idExplainPlan); // 9
			if (bolShowTiming == true) { System.out.println("after updateFontMetricsNorthOptionsWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		}
					
		if (objComponent.getPlanTextIsDirty() == true || objComponent.getZoomPercentageIsDirty() == true) {
	
			if (bolShowTiming == true) { System.out.println("before updateFontMetricsSouthWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateFontMetricsSouthWidthAndHeight(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateFontMetricsSouthWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before updateFontMetricsArrowOptionsWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateFontMetricsArrowOptionsWidthAndHeight(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateFontMetricsArrowOptionsWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before updateFontMetricWorkersWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateFontMetricWorkersWidthAndHeight(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateFontMetricWorkersWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			if (bolShowTiming == true) { System.out.println("before updateFontMetricParallelLeadersWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updateFontMetricParallelLeadersWidthAndHeight(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updateFontMetricParallelLeadersWidthAndHeight: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
		}

		if (objComponent.getPercentageByIsDirty() == true || objComponent.getPlanTextIsDirty() == true || objComponent.getZoomPercentageIsDirty() == true) {
			
			// copy text, fontmetrics, and highlight from menu settings to north
			if (bolShowTiming == true) { System.out.println("before copyPercentageByForNorth1: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			copyPercentageByForNorth1(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after copyPercentageByForNorth1: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		}

		if (objComponent.getLineThicknessByIsDirty() == true || objComponent.getPlanTextIsDirty() == true || objComponent.getZoomPercentageIsDirty() == true) {
		
			if (bolShowTiming == true) { System.out.println("before copyLineThicknessByForArrow: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			copyLineThicknessByForArrow(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after copyLineThicknessByForArrow: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		}
		
		boolean layoutChanged = objComponent.getPlanLayoutIsDirty() == true
				|| (geometryPlanLayout != null && geometryPlanLayout != preferredPlanLayout);
		boolean layoutOnlyDirty = layoutChanged
				&& objComponent.getPlanTextIsDirty() == false;
		if (layoutOnlyDirty) {
			relayoutPlanGeometry(idExplainPlan);
		}

		if (objComponent.getLineThicknessByIsDirty() == true || objComponent.getPercentageByIsDirty() == true
				|| objComponent.getPlanTextIsDirty() == true || objComponent.getWorkerIsDirty() == true
				|| objComponent.getZoomPercentageIsDirty() == true
				|| layoutChanged) {

			// Zoom-only rebuilds skip plan-text paths that normally refresh warning chips.
			// Stale chip width/height (e.g. left over from 400%) leave a huge top gap when
			// zooming out and shift chip centering horizontally — refresh before row layout.
			if (objComponent.getZoomPercentageIsDirty() == true
					&& objComponent.getPlanTextIsDirty() == false) {
				if (bolShowTiming == true) {
					System.out.println("before updateOperatorWarningTags (zoom): "
							+ new SimpleDateFormat("kk:mm:ss.S").format(new Date()));
				}
				updateOperatorWarningTags(idExplainPlan);
				if (bolShowTiming == true) {
					System.out.println("after updateOperatorWarningTags (zoom): "
							+ new SimpleDateFormat("kk:mm:ss.S").format(new Date()));
				}
			}
			
			// write box widths, operator widths, column widths, and include toggled worker fontmetrics width info 
			if (bolShowTiming == true) { System.out.println("before updatePerColumnOperatorAndWorkerWidths: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updatePerColumnOperatorAndWorkerWidths(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updatePerColumnOperatorAndWorkerWidths: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			
			// write box heights, operator heights, column heights, and include toggled worker fontmetrics height info 
			if (bolShowTiming == true) { System.out.println("before updatePerRowOperatorAndWorkerHeights: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
			updatePerRowOperatorAndWorkerHeights(idExplainPlan);
			if (bolShowTiming == true) { System.out.println("after updatePerRowOperatorAndWorkerHeights: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

			applyPixelPlanLayoutOrientation(idExplainPlan);
			
			// reset clickable areas (to show properties or expand workers)
			// otherwise zooming in or out may show properties of the wrong operator
			clearClickableShapes();
		}
		
		// Same plan id after Execute/rebuild: refresh Line Thickness / Percentage By
		// enablement (paint() otherwise skips when intOldIDExplainPlan matches).
		if (rebuiltPlanData) {
			requestDiagramToolbarRefresh();
		}

		// the plan's clean now, so minimize work to draw plan on screen
		boolean percentageByWasDirty = objComponent.getPercentageByIsDirty();
		if (rebuiltPlanData) {
			// Fingerprint the raw plan field (JSON or text), not the diagram-only converted JSON.
			objComponent.markDiagramRenderedFromJson(
					PlanSourcePanel.normalizeJsonPlanText(objComponent.getJsonPlanTextForDiagram()));
		}
		objComponent.setPlanTextIsDirty(false);
		objComponent.setLineThicknessByIsDirty(false);
		objComponent.setZoomPercentageIsDirty(false);
		objComponent.setWorkerIsDirty(false);
		objComponent.setPercentageByIsDirty(false);
		objComponent.setPlanLayoutIsDirty(false);
		geometryPlanLayout = preferredPlanLayout;

		repairMissingNorthLabelsIfNeeded(idExplainPlan);

		if (bolShowTiming == true) { System.out.println("before drawOperations: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		int priorX = intXDimension;
		int priorY = intYDimension;
		drawOperations(g, idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after drawOperations: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// Preferred size is computed during draw; keep scrollbars in sync when it changes.
		if (priorX != intXDimension || priorY != intYDimension) {
			SwingUtilities.invokeLater(this::revalidateEnclosingScrollPane);
		}
		if (scrollSelectedIntoViewAfterPaint) {
			scrollSelectedIntoViewAfterPaint = false;
			SwingUtilities.invokeLater(this::ensureSelectedOperatorVisible);
		} else if (layoutChanged || rebuiltPlanData) {
			// Second hop runs after the revalidate queued above has resized the view.
			SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(this::revealRootIfHidden));
		}
		// Properties / Sliders / SQL can go stale after rebuild or Percentage By change.
		if (rebuiltPlanData || percentageByWasDirty) {
			final boolean rebuild = rebuiltPlanData;
			SwingUtilities.invokeLater(() -> notifySelectionDependents(rebuild));
		}

		if (bolShowTiming == true) { System.out.println("after PlanGraphPanel.paintComponent(): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		} finally {
			if (busyCursorShown) {
				setDiagramBusyCursor(this, false);
			}
		}
	}

	/** Removes every derived row for a plan so {@link #buildPlanData} can rebuild it. */
	void clearPlanData(int intIDExplainPlan) {
		Database.dml("delete from explain_plan_generated_values where id_explain_plan = " + intIDExplainPlan);
		Database.dml("insert into explain_plan_generated_values (id_explain_plan, is_active) values (" + intIDExplainPlan + ", 0)");
		Database.dml("delete from explain_plan_properties where id_explain_plan = " + intIDExplainPlan);
		Database.ensureExplainPlanOperatorAnnotationsPev2Columns();
		Database.dml("delete from explain_plan_operator_annotations where id_explain_plan = " + intIDExplainPlan);
		Database.dml("delete from explain_plan_operator_workers where id_explain_plan = " + intIDExplainPlan);
		Database.dml("delete from explain_plan_operator_show_workers where id_explain_plan = " + intIDExplainPlan);
		Database.dml("delete from explain_plan_operator_outputs where id_explain_plan = " + intIDExplainPlan);
	}

	/**
	 * Ingests FORMAT JSON plan text and runs the per-operator calculations
	 * (exclusive time/cost, revised rows, percentages). Returns false when the
	 * JSON cannot be parsed. Diagram-only steps (buttons, sliders, south text)
	 * stay in {@link #paintComponent}.
	 */
	boolean buildPlanData(int idExplainPlan, String planText) {
		boolean bolShowSQL = false;
		boolean bolShowTiming = false;
		String strSQL;
		JsonArray jsonArray = null;
		operatorCount = -1;

		if (bolShowTiming == true) { System.out.println("before generateExplainPlanPropertiesData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		try {
			jsonArray = (JsonArray) Jsoner.deserialize(planText);
		} catch (DeserializationException e) {
		}
		
		if (jsonArray != null) {
			strSQL = generateExplainPlanPropertiesData(jsonArray, idExplainPlan, -1);
			// commands in a transaction block execute faster
			if (bolShowSQL == true) { System.out.println(strSQL); }
			strSQL = "begin transaction;\n" + strSQL + "commit;\n";
			Database.dml(strSQL);
		} else {
			return false;
		}
		
		if (bolShowTiming == true) { System.out.println("after generateExplainPlanPropertiesData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// copy data from explain_plan_properties to explain_plan_operator_annotations, explain_plan_operator_workers, explain_plan_operator_outputs, explain_plans
		if (bolShowTiming == true) { System.out.println("before generateAnnotationsData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		generateAnnotationsData(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after generateAnnotationsData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		// update explain_plan_operator_annotations so InitPlans appear as new operators
		if (bolShowTiming == true) { System.out.println("before nestInitPlansWithinAnnotationsTable: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		nestInitPlansWithinAnnotationsTable(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after nestInitPlansWithinAnnotationsTable: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// Dense 1..N labels for diagram operators (internal ids stay sparse)
		assignOperatorDisplayNumbers(idExplainPlan);
		
		// generate initial cartesian coordinates
		if (bolShowTiming == true) { System.out.println("before generateInitialCartesianData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		generateInitialCartesianData(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after generateInitialCartesianData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		// correct x_cart and y_cart (not x_rect and y_rect),
		if (bolShowTiming == true) { System.out.println("before updateLayout: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		updateLayout(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after updateLayout: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		applyAbstractPlanLayoutPacking(idExplainPlan);
		
		// update explain_plan data, like total cost, total time, ram used, disk used
		if (bolShowTiming == true) { System.out.println("before updateExplainPlanNumericData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		setVerboseSetting(idExplainPlan); // 1
		if (bolShowTiming == true) { System.out.println("after updateExplainPlanNumericData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		if (bolShowTiming == true) { System.out.println("before setPerOperatorTotalsForPLAndWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		setPerOperatorTotalsForPLAndWorkers(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after setPerOperatorTotalsForPLAndWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

/*
		// set total execution time or cost slider
		if (getSliderType() == SliderPanel.SLIDER_TYPE_TIME) {
			setTotalExecutionTimeSlider(idExplainPlan);
		} else if (getSliderType() == SliderPanel.SLIDER_TYPE_COST) {
			setTotalExecutionCostSlider(idExplainPlan);
		} else {
			System.out.println("Error in PlanGraphPanel.java: Unknown slider type");
		}
*/
		// update explain_plan_operator_annotations with calculated data, like
  			// cost percentage, time percentage, ram percentage, disk percentage
  			// also parallel leaders
		if (bolShowTiming == true) { System.out.println("before updateRowAndMassCalcuations: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		updateRowAndMassCalculations(idExplainPlan); // 2
		if (bolShowTiming == true) { System.out.println("after updateRowAndMassCalcuations: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// PEV2 Tier 2: overwrite exclusive_time_ms using revised inclusive times
		// (must run after ancestor_workers_launched is set above)
		if (bolShowTiming == true) { System.out.println("before applyPev2ExclusiveTiming: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		applyPev2ExclusiveTiming(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after applyPev2ExclusiveTiming: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// PEV2 Tier 3: exclusive cost + exclusive buffers, then CTE/InitPlan time fixes
		if (bolShowTiming == true) { System.out.println("before applyPev2ExclusiveCostAndBuffers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		applyPev2ExclusiveCostAndBuffers(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after applyPev2ExclusiveCostAndBuffers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		if (bolShowTiming == true) { System.out.println("before applyPev2CteAndInitPlanDurationFixes: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		applyPev2CteAndInitPlanDurationFixes(idExplainPlan);
		if (bolShowTiming == true) { System.out.println("after applyPev2CteAndInitPlanDurationFixes: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		updateStringUnitsPercentageAnnotationsTextData(idExplainPlan); // 2
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		return true;
	}

	public String generateExplainPlanPropertiesData(Object object, int intIDExplainPlan, int parentOperatorCount) {
		JsonObject jsonObject = null;
		JsonArray jsonArray = null;
		String strSQL = "";
		boolean bolShowProperties = false;
		boolean bolShowSQL = false;
		boolean bolShowFinalSQL = false;

		Object objKeyName;
		String strKeyName;
		Object objInitPlanKeyName;
		String strInitPlanKeyName;
		//Object keyValue;
		Object objKeyValue;
		String strKeyValue;
		Object objInitPlanKeyValue;
		String strInitPlanKeyValue;
		
		if (object instanceof JsonObject) {
			jsonObject = (JsonObject) object;
		}

		if (object instanceof JsonArray) {
			jsonArray = (JsonArray) object;
		}

		if (object instanceof JsonObject) {

			for (Object key: jsonObject.keySet()) {
				operatorCount++;
				strKeyName = (String) key;
				objKeyValue = jsonObject.get(strKeyName);
			    //if (object.get(key) instanceof JsonObject) {
					// do something with jsonObject here
				if (objKeyValue instanceof JsonObject) {
					if (bolShowProperties == true) { System.out.print("---(" + parentOperatorCount + ", " + operatorCount + "): " + strKeyName + "\n"); }
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", '" + strKeyName + "'); -- 6\n" + generateExplainPlanPropertiesData(objKeyValue, intIDExplainPlan, operatorCount);
					if (bolShowSQL == true) { System.out.println(strSQL); }
					//return strSQL;
					//db.dml(strSQL);
					//writeExplainPlan(objKeyValue, operatorCount);
				} else if (objKeyValue instanceof JsonArray) {
					if (bolShowProperties == true) { System.out.print("--(" + parentOperatorCount + ", " + operatorCount + "): " + strKeyName + "\n"); }
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", '" + strKeyName + "'); -- 7\n" + generateExplainPlanPropertiesData(objKeyValue, intIDExplainPlan, operatorCount);
					if (bolShowSQL == true) { System.out.println(strSQL); }

				} else if (objKeyValue == null) {
					// JSON null (e.g. Values Scan "Relation Name": null) — store SQL NULL, not the word "null".
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name, operator_value) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", '" + strKeyName + "', null); -- 8n\n";
					if (bolShowSQL == true) { System.out.println(strSQL); }
				} else {
					String rawValue = objKeyValue.toString();
					if (ExplainTextPlanConverter.isPlanExpressionProperty(strKeyName)) {
						rawValue = ExplainTextPlanConverter.normalizePlanExpression(rawValue);
					}
					strKeyValue = rawValue.replace("'", "''"); // escape single quotes
					if (bolShowProperties == true) { System.out.print("-(" + parentOperatorCount + ", " + operatorCount + "): " + strKeyName + " "); }
					if (bolShowProperties == true) { System.out.println(": " + strKeyValue); }
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name, operator_value) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", '" + strKeyName + "', '" + strKeyValue + "'); -- 8\n";
					if (bolShowSQL == true) { System.out.println(strSQL); /* System.exit(0);*/ }
					//db.dml(strSQL);
					//return strSQL;
 				}
			
			}
		} else if (object instanceof JsonArray) {

			for (int intElement = 0; intElement < jsonArray.size(); intElement++) {
				operatorCount++;
				objKeyName = jsonArray.get(intElement);
				if (objKeyName instanceof JsonArray) {
					if (bolShowProperties == true) { System.out.println("~(" + parentOperatorCount + ", " + operatorCount + "): \n JsonArray (13): " + object.getClass().getSimpleName()); }
					//writeExplainPlan(jsonArray.get(intElement), operatorCount);
					return generateExplainPlanPropertiesData(jsonArray.get(intElement), intIDExplainPlan, operatorCount);
				} else if (objKeyName instanceof JsonObject) {
					if (bolShowProperties == true) { System.out.println("~~(" + parentOperatorCount + ", " + operatorCount + "): P_CONTAINER\n JsonObject (14): " + object.getClass().getSimpleName()); }
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", 'P_CONTAINER'); -- 4\n" + generateExplainPlanPropertiesData(jsonArray.get(intElement), intIDExplainPlan, operatorCount);
					if (bolShowSQL == true) { System.out.println(strSQL); }
					//db.dml(strSQL);
					//writeExplainPlan(jsonArray.get(intElement), operatorCount);
					//return strSQL;
				} else {
					//strKeyName = objKeyName.toString();
					//strKeyName = strKeyName.replace("'", "''"); // escape single quotes
					strKeyName = objKeyName.toString().replace("'", "''"); // escape single quotes
					//System.out.println("in JsonArray loop, but unknown object");
					if (bolShowProperties == true) { System.out.println("~~~(" + parentOperatorCount + ", " + operatorCount + "): " + strKeyName + " "); }
					strSQL += "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name) values (" + intIDExplainPlan + ", " + parentOperatorCount + ", " + operatorCount + ", '" + strKeyName + "'); -- 5\n" + generateExplainPlanPropertiesData(jsonArray.get(intElement), intIDExplainPlan, operatorCount);
					//System.out.println(": " + keyValue);
					if (bolShowSQL == true) { System.out.println(strSQL); }
					//db.dml(strSQL);
					//return strSQL;
				}
			}
		} else {
			if (bolShowProperties == true) { System.out.println("object.getClass().getSimpleName() (12): " + object.getClass().getSimpleName()); }
		}

		if (bolShowFinalSQL == true) { System.out.println(strSQL); }
		return strSQL;
		
	}
	
	// REFACTOR - copy data from explain_plan_properties to explain_plan_operator_annotations
	public void generateAnnotationsData(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowProperties = false;
		boolean bolShowSQL = false;
		boolean bolShowWorkerSQL = false;
		boolean bolShowInitPlanSQL = false;
		int intParentIDExplainPlanProperty;
		Integer /*intPARParentIDExplainPlanProperty,*/ intPARPARParentIDExplainPlanProperty;
		String strPAROperatorName, strPARPAROperatorName;
		JsonArray jsnOperatorRows;
		JsonArray jsnPropertyRows;
		//String str
		String strColumnNames;
		String strValue;
		String strValues;
		String strAnnotationsSQL;
		
		strSQL = "select parent_id_explain_plan_property\n"
				+ "from explain_plan_properties\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				//+ "and parent_id_explain_plan_property = 45\n" // output operator, remove later
				+ "group by parent_id_explain_plan_property\n"
				+ "order by parent_id_explain_plan_property\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnOperatorRows = Database.rows(strSQL);
		strAnnotationsSQL = "";
		if (jsnOperatorRows != null) {
			for (int intOperatorRow = 0; intOperatorRow < jsnOperatorRows.size(); intOperatorRow++) {
				intParentIDExplainPlanProperty = (int) ((JsonObject) jsnOperatorRows.get(intOperatorRow)).get("parent_id_explain_plan_property");
				strSQL = "select\n" + 
						"EPP.id_explain_plan\n" + 
						",PAR.parent_id_explain_plan_property as par_parent_id_explain_plan_property\n" + 
						",PAR_PAR.parent_id_explain_plan_property as par_par_parent_id_explain_plan_property\n" + 
						",PAR_PAR_PAR.parent_id_explain_plan_property as par_par_par_parent_id_explain_plan_property\n" + 
						",PAR.id_explain_plan_property as par_id_explain_plan_property\n" + 
						",PAR.operator_name as par_operator_name\n" + 
						",PAR_PAR.operator_name as par_par_operator_name\n" + 
						",EPP.parent_id_explain_plan_property\n" + 
						",EPP.id_explain_plan_property\n" + 
						",EPP.operator_name\n" + 
						",EPP.operator_value\n" + 
						"from explain_plan_properties as EPP\n" + 
						"left outer join explain_plan_properties as PAR on EPP.parent_id_explain_plan_property = PAR.id_explain_plan_property\n" + 
						"  and EPP.id_explain_plan = PAR.id_explain_plan\n" + 
						"left outer join explain_plan_properties as PAR_PAR on PAR.parent_id_explain_plan_property = PAR_PAR.id_explain_plan_property\n" + 
						"  and PAR.id_explain_plan = PAR_PAR.id_explain_plan\n" + 
						"left outer join explain_plan_properties as PAR_PAR_PAR on PAR_PAR.parent_id_explain_plan_property = PAR_PAR_PAR.id_explain_plan_property\n" + 
						"  and PAR_PAR.id_explain_plan = PAR_PAR_PAR.id_explain_plan\n" + 
						"where EPP.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
						"and EPP.parent_id_explain_plan_property = " + intParentIDExplainPlanProperty + " -- parent_id_explain_plan_property\n" + 
						"";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				if (intParentIDExplainPlanProperty >= 518 && bolShowInitPlanSQL == true) { System.out.println(strSQL); }
				jsnPropertyRows = Database.rows(strSQL);

				Map<String, String> mapAnnotations = new HashMap<String, String>();
				Map<String, String> mapWorkers = new HashMap<String, String>();
				
				strPAROperatorName = null;
				//if ((String) ((JsonObject) jsnOperatorRows.get(0)).get("par_operator_name")).equals("Output")) {
				if (((JsonObject) jsnPropertyRows.get(0)).get("par_operator_name") != null) {
					strPAROperatorName = (String) ((JsonObject) jsnPropertyRows.get(0)).get("par_operator_name");
					//if (intParentIDExplainPlanProperty >= 518 && bolShowInitPlanSQL == true) { System.out.println("intParentIDExplainPlanProperty: " + intParentIDExplainPlanProperty + ", strPAROperatorName: " + strPAROperatorName); }
				}

				strPARPAROperatorName = null;
				//if ((String) ((JsonObject) jsnOperatorRows.get(0)).get("par_operator_name")).equals("Output")) {
				if (((JsonObject) jsnPropertyRows.get(0)).get("par_par_operator_name") != null) {
					strPARPAROperatorName = (String) ((JsonObject) jsnPropertyRows.get(0)).get("par_par_operator_name");
					//if (intParentIDExplainPlanProperty >= 518 && bolShowInitPlanSQL == true) { System.out.println("intParentIDExplainPlanProperty: " + intParentIDExplainPlanProperty + ", strPARPAROperatorName: " + strPARPAROperatorName); }
				}

				//if (operator_value_where_operator_name_is_r(jsnPropertyRows, "Node Type") != null) {
				if (operator_value_where_operator_name_is(jsnPropertyRows, "Node Type") != null || intParentIDExplainPlanProperty == -1) {

					// row for explain_plan_operator_annotations table

					mapAnnotations.put("actual_loops", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Loops"));
					mapAnnotations.put("actual_rows", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Rows"));
					mapAnnotations.put("actual_startup_time_ms", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Startup Time"));
					mapAnnotations.put("actual_total_time_ms", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Total Time"));
					mapAnnotations.put("alias", operator_value_where_operator_name_is(jsnPropertyRows, "Alias"));
					mapAnnotations.put("append", operator_value_where_operator_name_is(jsnPropertyRows, "Append"));
					mapAnnotations.put("cache_evictions", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Evictions"));
					mapAnnotations.put("cache_hits", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Hits"));
					mapAnnotations.put("cache_key", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Key"));
					mapAnnotations.put("cache_misses", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Misses"));
					mapAnnotations.put("cache_mode", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Mode"));
					mapAnnotations.put("cache_overflows", operator_value_where_operator_name_is(jsnPropertyRows, "Cache Overflows"));
					mapAnnotations.put("command", operator_value_where_operator_name_is(jsnPropertyRows, "Command"));
					mapAnnotations.put("cte_name", operator_value_where_operator_name_is(jsnPropertyRows, "CTE Name"));
					mapAnnotations.put("estimated_capacity", operator_value_where_operator_name_is(jsnPropertyRows, "Estimated Capacity"));
					mapAnnotations.put("estimated_distinct_lookup_keys", operator_value_where_operator_name_is(jsnPropertyRows, "Estimated Distinct Lookup Keys"));
					mapAnnotations.put("estimated_hit_percent", operator_value_where_operator_name_is(jsnPropertyRows, "Estimated Hit Percent"));
					mapAnnotations.put("estimated_lookups", operator_value_where_operator_name_is(jsnPropertyRows, "Estimated Lookups"));
					mapAnnotations.put("execution_time", operator_value_where_operator_name_is(jsnPropertyRows, "Execution Time"));
					mapAnnotations.put("filter", operator_value_where_operator_name_is(jsnPropertyRows, "Filter"));
					mapAnnotations.put("recheck_cond", operator_value_where_operator_name_is(jsnPropertyRows, "Recheck Cond"));
					mapAnnotations.put("function_call", operator_value_where_operator_name_is(jsnPropertyRows, "Function Call"));
					mapAnnotations.put("hash_batches", operator_value_where_operator_name_is(jsnPropertyRows, "Hash Batches"));
					mapAnnotations.put("hash_buckets", operator_value_where_operator_name_is(jsnPropertyRows, "Hash Buckets"));
					mapAnnotations.put("hash_cond", operator_value_where_operator_name_is(jsnPropertyRows, "Hash Cond"));
					mapAnnotations.put("index_cond", operator_value_where_operator_name_is(jsnPropertyRows, "Index Cond"));
					mapAnnotations.put("index_name", operator_value_where_operator_name_is(jsnPropertyRows, "Index Name"));
					mapAnnotations.put("initplan", operator_value_where_operator_name_is(jsnPropertyRows, "InitPlan"));
					mapAnnotations.put("io_read_time", operator_value_where_operator_name_is(jsnPropertyRows, "I/O Read Time"));
					mapAnnotations.put("io_write_time", operator_value_where_operator_name_is(jsnPropertyRows, "I/O Write Time"));
					mapAnnotations.put("join_filter", operator_value_where_operator_name_is(jsnPropertyRows, "Join Filter"));
					mapAnnotations.put("join_type", operator_value_where_operator_name_is(jsnPropertyRows, "Join Type"));
					mapAnnotations.put("local_dirtied_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Dirtied Blocks"));
					mapAnnotations.put("local_hit_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Hit Blocks"));
					mapAnnotations.put("local_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Read Blocks"));
					mapAnnotations.put("local_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Written Blocks"));
					mapAnnotations.put("local_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Read Blocks"));
					mapAnnotations.put("merge_cond", operator_value_where_operator_name_is(jsnPropertyRows, "Merge Cond"));
					mapAnnotations.put("node_type", operator_value_where_operator_name_is(jsnPropertyRows, "Node Type"));
					mapAnnotations.put("operation", operator_value_where_operator_name_is(jsnPropertyRows, "Operation"));
					mapAnnotations.put("one_time_filter", operator_value_where_operator_name_is(jsnPropertyRows, "One-Time Filter"));
					mapAnnotations.put("parallel_aware", operator_value_where_operator_name_is(jsnPropertyRows, "Parallel Aware"));
					mapAnnotations.put("parent_relationship", operator_value_where_operator_name_is(jsnPropertyRows, "Parent Relationship"));
					mapAnnotations.put("partial_mode", operator_value_where_operator_name_is(jsnPropertyRows, "Partial Mode"));
					mapAnnotations.put("peak_memory_usage", operator_value_where_operator_name_is(jsnPropertyRows, "Peak Memory Usage"));
					mapAnnotations.put("planning_time", operator_value_where_operator_name_is(jsnPropertyRows, "Planning Time"));
					mapAnnotations.put("plan_rows", operator_value_where_operator_name_is(jsnPropertyRows, "Plan Rows"));
					mapAnnotations.put("plan_width", operator_value_where_operator_name_is(jsnPropertyRows, "Plan Width"));
					mapAnnotations.put("relation_name", operator_value_where_operator_name_is(jsnPropertyRows, "Relation Name"));
					mapAnnotations.put("rows_removed_by_join_filter", operator_value_where_operator_name_is(jsnPropertyRows, "Rows Removed by Join Filter"));
					mapAnnotations.put("rows_removed_by_filter", operator_value_where_operator_name_is(jsnPropertyRows, "Rows Removed by Filter"));
					mapAnnotations.put("rows_removed_by_index_recheck", operator_value_where_operator_name_is(jsnPropertyRows, "Rows Removed by Index Recheck"));
					mapAnnotations.put("heap_fetches", operator_value_where_operator_name_is(jsnPropertyRows, "Heap Fetches"));
					mapAnnotations.put("repeatable_seed", operator_value_where_operator_name_is(jsnPropertyRows, "Repeatable Seed"));
					mapAnnotations.put("sampling_method", operator_value_where_operator_name_is(jsnPropertyRows, "Sampling Method"));
					mapAnnotations.put("scan_direction", operator_value_where_operator_name_is(jsnPropertyRows, "Scan Direction"));
					mapAnnotations.put("shared_dirtied_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Dirtied Blocks"));
					mapAnnotations.put("shared_hit_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Hit Blocks"));
					mapAnnotations.put("shared_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Read Blocks"));
					mapAnnotations.put("shared_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Written Blocks"));
					mapAnnotations.put("sort_method", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Method"));
					mapAnnotations.put("sort_space_type", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Space Type"));
					mapAnnotations.put("sort_space_used", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Space Used"));
					mapAnnotations.put("startup_cost", operator_value_where_operator_name_is(jsnPropertyRows, "Startup Cost"));
					mapAnnotations.put("storage", operator_value_where_operator_name_is(jsnPropertyRows, "Storage"));
					mapAnnotations.put("strategy", operator_value_where_operator_name_is(jsnPropertyRows, "Strategy"));
					mapAnnotations.put("subplan_name", operator_value_where_operator_name_is(jsnPropertyRows, "Subplan Name"));
					mapAnnotations.put("temp_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Temp Read Blocks"));
					mapAnnotations.put("temp_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Temp Written Blocks"));
					mapAnnotations.put("total_cost", operator_value_where_operator_name_is(jsnPropertyRows, "Total Cost"));
					mapAnnotations.put("total_runtime", operator_value_where_operator_name_is(jsnPropertyRows, "Total Runtime"));
					mapAnnotations.put("workers_launched", operator_value_where_operator_name_is(jsnPropertyRows, "Workers Launched"));
					mapAnnotations.put("workers_planned", operator_value_where_operator_name_is(jsnPropertyRows, "Workers Planned"));
					//intPARParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("par_parent_id_explain_plan_property");
					intPARPARParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("par_par_parent_id_explain_plan_property");
					strColumnNames = "id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property";
					//strValues = intIDExplainPlan + ", " + intPARParentIDExplainPlanProperty + ", " + intParentIDExplainPlanProperty;
					if (intParentIDExplainPlanProperty == -1) {
						strValues = intIDExplainPlan + ", null, " + intParentIDExplainPlanProperty;
						//mapAnnotations.put("node_type", "User");
					} else {
						strValues = intIDExplainPlan + ", " + intPARPARParentIDExplainPlanProperty + ", " + intParentIDExplainPlanProperty;
					}

					for (Map.Entry<String, String> entry : mapAnnotations.entrySet()) {
					    String key = entry.getKey();
					    if (strColumnNames != "") {
			    			strColumnNames += ", ";
					    }
					    strColumnNames += key;
					    Object value = entry.getValue();
					    if (strValues != "") {
				    		strValues += ", ";
					    }
					    if (value == null) {
				    		strValues += "null";
					    } else {
				    		strValue = (String) value;
				    		strValues += "'" + strValue.replace("'", "''") + "'";
					    }
					    
					}
					
					//if (intParentIDExplainPlanProperty >= 518 && bolShowInitPlanSQL == true) { System.out.println(strValues); System.out.println(strValues); }
					
					if (mapAnnotations.containsKey("node_type")) {
						strAnnotationsSQL += "-- Node Type: " + mapAnnotations.get("node_type") + "\n";
					}
					strAnnotationsSQL += "insert into explain_plan_operator_annotations (" + strColumnNames + ") values (" + strValues + ");\n";

				} else if (strPARPAROperatorName != null && strPARPAROperatorName.equals("Workers")) {

					// row for explain_plan_operator_workers table
					mapWorkers.put("actual_loops", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Loops"));
					mapWorkers.put("actual_rows", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Rows"));
					mapWorkers.put("actual_startup_time_ms", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Startup Time"));
					mapWorkers.put("actual_total_time_ms", operator_value_where_operator_name_is(jsnPropertyRows, "Actual Total Time"));
					mapWorkers.put("local_dirtied_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Dirtied Blocks"));
					mapWorkers.put("local_hit_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Hit Blocks"));
					mapWorkers.put("local_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Read Blocks"));
					mapWorkers.put("local_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Local Written Blocks"));
					mapWorkers.put("shared_dirtied_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Dirtied Blocks"));
					mapWorkers.put("shared_hit_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Hit Blocks"));
					mapWorkers.put("shared_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Read Blocks"));
					mapWorkers.put("shared_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Shared Written Blocks"));
					
					// I found a plan with sort workers, but the json-simple library can't retrieve it
					// where there are duplicate sort keys. I'm not sure how to change to the json-simple
					// library; led to many error messages and different variable types that I don't know
					// how to deal with.
					mapWorkers.put("sort_method", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Method"));
					mapWorkers.put("sort_space_type", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Space Type"));
					mapWorkers.put("sort_space_used_kb", operator_value_where_operator_name_is(jsnPropertyRows, "Sort Space Used"));
					
					mapWorkers.put("temp_read_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Temp Read Blocks"));
					mapWorkers.put("temp_written_blocks", operator_value_where_operator_name_is(jsnPropertyRows, "Temp Written Blocks"));
					mapWorkers.put("worker_number", operator_value_where_operator_name_is(jsnPropertyRows, "Worker Number"));
					intParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("parent_id_explain_plan_property");
					//intPARParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("par_parent_id_explain_plan_property");
					intPARPARParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("par_par_parent_id_explain_plan_property");
					//intPARPARPARParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("par_par_par_parent_id_explain_plan_property");
					strColumnNames = "id_explain_plan, id_explain_plan_property";
					//strValues = intIDExplainPlan + ", " + intPARParentIDExplainPlanProperty + ", " + intParentIDExplainPlanProperty;
					strValues = intIDExplainPlan + ", " + intPARPARParentIDExplainPlanProperty;
					for (Map.Entry<String, String> entry : mapWorkers.entrySet()) {
					    String key = entry.getKey();
					    if (strColumnNames != "") {
				    		strColumnNames += ", ";
					    }
					    strColumnNames += key;
					    Object value = entry.getValue();
					    if (strValues != "") {
				    		strValues += ", ";
					    }
					    if (value == null) {
					    	strValues += "null";
					    } else {
				    		strValue = (String) value;
				    		strValues += "'" + strValue.replace("'", "''") + "'";
					    }
					}
					
					strAnnotationsSQL += "-- Worker:\n";
					strAnnotationsSQL += "insert into explain_plan_operator_workers (" + strColumnNames + ") values (" + strValues + ");\n";
					if (bolShowWorkerSQL == true) { System.out.println("Columns: " + strColumnNames); }
					if (bolShowWorkerSQL == true) { System.out.println("Values: " + strValues); }
					
				} else if (strPAROperatorName != null && strPAROperatorName.equals("Output")) {
				
					intParentIDExplainPlanProperty = (Integer) ((JsonObject) jsnPropertyRows.get(0)).get("parent_id_explain_plan_property");
					
					// rows for explain_plan_operator_outputs table
					// insert directly, pretty much
					strAnnotationsSQL += "-- Output:\n"
						+ "insert into explain_plan_operator_outputs (id_explain_plan, id_explain_plan_property, column_order, column_name)\n"
						+ "select id_explain_plan, " + intParentIDExplainPlanProperty + ", id_explain_plan_property, operator_name\n"
						+ "from explain_plan_properties\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + intParentIDExplainPlanProperty + ";\n";

				}
				
					
				// top-level hierarchy of JSON data
				if (intParentIDExplainPlanProperty <= 2) {
					if (operator_value_where_operator_name_is(jsnPropertyRows, "Execution Time") != null) {
	
						// row for explain_plan table
						strAnnotationsSQL += "-- explain_plan table data\n";
						strAnnotationsSQL += "update explain_plan_generated_values set\n";
						strAnnotationsSQL += "execution_time_ms = " + operator_value_where_operator_name_is(jsnPropertyRows, "Execution Time") + "\n";
						strAnnotationsSQL += "where id_explain_plan = " + intIDExplainPlan + ";\n";
						
					}
					
					if (operator_value_where_operator_name_is(jsnPropertyRows, "Planning Time") != null) {
	
						// row for explain_plan table
						strAnnotationsSQL += "-- explain_plan table data\n";
						strAnnotationsSQL += "update explain_plan_generated_values set\n";
						strAnnotationsSQL += "planning_time_ms = " + operator_value_where_operator_name_is(jsnPropertyRows, "Planning Time") + "\n";
						strAnnotationsSQL += "where id_explain_plan = " + intIDExplainPlan + ";\n";
					
					}
					
					if (operator_value_where_operator_name_is(jsnPropertyRows, "Total Runtime") != null) {
	
						// row for explain_plan table
						strAnnotationsSQL += "-- explain_plan table data\n";
						strAnnotationsSQL += "update explain_plan_generated_values set\n";
						strAnnotationsSQL += "total_runtime_ms = " + operator_value_where_operator_name_is(jsnPropertyRows, "Total Runtime") + "\n";
						strAnnotationsSQL += "where id_explain_plan = " + intIDExplainPlan + ";\n";
	
					}
				}
				
				if (strPAROperatorName != null && strPAROperatorName.equals("PostgreSQL Environment") == true) {
					if (operator_value_where_operator_name_is(jsnPropertyRows, "Version Environment") != null) {
						
						// row for explain_plan table
						strAnnotationsSQL += "-- explain_plan table data\n";
						strAnnotationsSQL += "update explain_plan_generated_values set\n";
						strAnnotationsSQL += "pg_version_environment = '" + operator_value_where_operator_name_is(jsnPropertyRows, "Version Environment").replace("'",  "''") + "'\n";
						strAnnotationsSQL += "where id_explain_plan = " + intIDExplainPlan + ";\n";
						
					}
					
					if (operator_value_where_operator_name_is(jsnPropertyRows, "Version Number") != null) {
	
						// row for explain_plan table
						strAnnotationsSQL += "-- explain_plan table data\n";
						strAnnotationsSQL += "update explain_plan_generated_values set\n";
						strAnnotationsSQL += "pg_version_number = " + operator_value_where_operator_name_is(jsnPropertyRows, "Version Number") + "\n";
						strAnnotationsSQL += "where id_explain_plan = " + intIDExplainPlan + ";\n";
						
					}
				}
			}
		}
		
		// "Total Runtime" was renamed to "Execution Time"
		strAnnotationsSQL += "-- find explain_plan max total cost and execution time\n";
		strAnnotationsSQL += "update explain_plan_generated_values as EPGV set\n";
		strAnnotationsSQL += "execution_time_ms = coalesce(execution_time_ms, total_runtime_ms)\n";
		strAnnotationsSQL += ",sum_total_costs = (select sum(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPGV.id_explain_plan)\n";
		strAnnotationsSQL += ",max_total_cost = (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPGV.id_explain_plan)\n";
		strAnnotationsSQL += "where EPGV.id_explain_plan = " + intIDExplainPlan + ";\n";

		// add non-pk indexes after annotations are inserted
		strAnnotationsSQL += Database.explainPlanOperatorAnnotationsIndexes();

		// add non-pk indexes after workers are inserted
		strAnnotationsSQL += Database.explainPlanOperatorWorkersIndexes();

		// insert everything at once
		// is faster than running one command at a time
		strSQL = "begin transaction;\n" + strAnnotationsSQL + "commit;\n";
		//strSQL = strAnnotationsSQL;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		//PlanStatisticsPanel.setStatisticsData();
	}
/*
	public void insertRootOperatorProperties(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		//mapAnnotations.put("execution_time", operator_value_where_operator_name_is_r(jsnPropertyRows, "Execution Time"));
		strSQL = "insert into explain_plan_properties (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, operator_name)\n" +
				"select " + intIDExplainPlan + ", 104, max(id_explain_plan_property) + 1, 'Plans' from explain_plan_properties\n" +
				"\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}
*/

	// keep nestInitPlansWithinAnnotationsTable unoptimized until we've confirmed via a lot of
	// CTEs that it works
	public void nestInitPlansWithinAnnotationsTable(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		JsonObject jsnRow;
		JsonArray jsnRows;
		int intParentIDExplainPlanProperty;
		int intIDExplainPlanProperty;
		
		
		//if (intIDExplainPlan != 4)
		//	return;
		
		// RBAR over cte plans to show separate ctes
		strSQL = "select id_explain_plan_property, parent_id_explain_plan_property from explain_plan_operator_annotations\n" +
			"where id_explain_plan = " + intIDExplainPlan + " and parent_relationship = 'InitPlan'\n" +
			"order by id_explain_plan_property desc";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				intIDExplainPlanProperty = (int) jsnRow.get("id_explain_plan_property");
				intParentIDExplainPlanProperty = (int) jsnRow.get("parent_id_explain_plan_property");
		
				strSQL = "update explain_plan_operator_annotations set\n" +
						"id_explain_plan_property = id_explain_plan_property + 1\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and id_explain_plan_property = " + intIDExplainPlanProperty + ";\n";
						//"and parent_id_explain_plan_property > " + intParentIDExplainPlanProperty + ";\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);
		
				strSQL = "update explain_plan_operator_annotations set\n" +
						"parent_id_explain_plan_property = parent_id_explain_plan_property + 1\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and parent_id_explain_plan_property = " + intIDExplainPlanProperty + ";\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);

				// set CTE start and total cost to child operator's total cost,
				// and CTE start and actual total time to child operator's actual startup time and actual total time 
				strSQL = "insert into explain_plan_operator_annotations (id_explain_plan, parent_id_explain_plan_property, id_explain_plan_property, node_type, cte_name, actual_rows, plan_rows, plan_width, startup_cost, total_cost, actual_startup_time_ms, actual_total_time_ms)\n" +
						"select id_explain_plan, " + intParentIDExplainPlanProperty + ", " + intIDExplainPlanProperty + ", 'With CTE', replace(subplan_name, 'CTE', 'as'), actual_rows, plan_rows, plan_width, total_cost, total_cost, actual_total_time_ms, actual_total_time_ms from explain_plan_operator_annotations\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and id_explain_plan_property = " + intIDExplainPlanProperty + " + 1;\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);

				strSQL = "update explain_plan_operator_annotations set\n" +
						"parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and id_explain_plan_property = " + intIDExplainPlanProperty + " + 1;\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);
		
				// update so properties can be shown
				strSQL = "update explain_plan_properties set\n" +
						"parent_id_explain_plan_property = " + intIDExplainPlanProperty + " + 1\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and parent_id_explain_plan_property = " + intIDExplainPlanProperty + ";\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);
		
				// update so workers can be shown
				strSQL = "update explain_plan_operator_workers set\n" +
						"id_explain_plan_property = " + intIDExplainPlanProperty + " + 1\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and id_explain_plan_property = " + intIDExplainPlanProperty + ";\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);
		
				// update so output can be shown
				strSQL = "update explain_plan_operator_outputs set\n" +
						"id_explain_plan_property = " + intIDExplainPlanProperty + " + 1\n" +
						"where id_explain_plan = " + intIDExplainPlan + "\n" +
						"and id_explain_plan_property = " + intIDExplainPlanProperty + ";\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);

			}
		}

	}

	/**
	 * Assign dense operator_display_number 1..N for real diagram operators
	 * (excludes synthetic root -1). Keeps sparse id_explain_plan_property for joins.
	 */
	public void assignOperatorDisplayNumbers(int intIDExplainPlan) {
		Database.ensureExplainPlanOperatorAnnotationsPev2Columns();
		Database.dml("update explain_plan_operator_annotations set operator_display_number = null\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property = -1");
		Database.dml("with numbered as (\n"
				+ "  select id_explain_plan, id_explain_plan_property,\n"
				+ "    row_number() over (\n"
				+ "      partition by id_explain_plan\n"
				+ "      order by id_explain_plan_property\n"
				+ "    ) as display_number\n"
				+ "  from explain_plan_operator_annotations\n"
				+ "  where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "  and id_explain_plan_property <> -1\n"
				+ ")\n"
				+ "update explain_plan_operator_annotations as EPOA set\n"
				+ "operator_display_number = (\n"
				+ "  select numbered.display_number from numbered\n"
				+ "  where numbered.id_explain_plan = EPOA.id_explain_plan\n"
				+ "  and numbered.id_explain_plan_property = EPOA.id_explain_plan_property\n"
				+ ")\n"
				+ "where EPOA.id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and EPOA.id_explain_plan_property <> -1");
	}

	/** Visible operator number for UI chrome; falls back to sparse id if unset. */
	public int resolveOperatorDisplayNumber(int operatorPropertyId) {
		if (idExplainPlan == null || operatorPropertyId < 0) {
			return operatorPropertyId;
		}
		JsonObject row = Database.row(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property = " + operatorPropertyId);
		if (row == null || row.get("n") == null) {
			return operatorPropertyId;
		}
		Object raw = row.get("n");
		if (raw instanceof Number) {
			return ((Number) raw).intValue();
		}
		try {
			return Integer.parseInt(String.valueOf(raw).trim());
		} catch (NumberFormatException ex) {
			return operatorPropertyId;
		}
	}

	// REFACTOR - set initial x- and y-coordinates from explain_plan_operator_annotations
	public void generateInitialCartesianData(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		//JsonArray jsnRows;
		
		strSQL = "with recursive_query as (\n" +
				"  select 1 as level, id_explain_plan, \n" + 
				"  min(id_explain_plan_property) as id_explain_plan_property, parent_id_explain_plan_property\n" + 
				"  from explain_plan_operator_annotations\n" +
				"  where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"  UNION ALL\n" +
				"  select parent.level + 1, child.id_explain_plan, child.id_explain_plan_property, child.parent_id_explain_plan_property\n" + 
				"  from recursive_query as parent,\n" +
				"  explain_plan_operator_annotations as child\n" + 
				"  where parent.id_explain_plan_property = child.parent_id_explain_plan_property and parent.id_explain_plan = child.id_explain_plan\n" + 
				")\n" +
				", cartesian_coordinates as (\n" + 
				// Outer before Inner on the cross axis: above in Left layouts, left in Top layouts.
				"  select row_number() over (\n" +
				"    partition by RQ.id_explain_plan, RQ.level\n" +
				"    order by case coalesce(EPOA.parent_relationship, '')\n" +
				"      when 'Outer' then 0\n" +
				"      when 'Inner' then 1\n" +
				"      else 2 end,\n" +
				"      RQ.id_explain_plan_property\n" +
				"  ) as y_cart, RQ.level as x_cart\n" +
				"  , RQ.id_explain_plan, RQ.parent_id_explain_plan_property, RQ.id_explain_plan_property\n" + 
				"  from recursive_query as RQ\n" +
				"  left outer join explain_plan_operator_annotations as EPOA\n" +
				"    on EPOA.id_explain_plan = RQ.id_explain_plan\n" +
				"    and EPOA.id_explain_plan_property = RQ.id_explain_plan_property\n" +
				")\n" + 
				", parent_cartesian_coordinates as (\n" + 
				"  select *, EPP.x_cart as parent_x_cart, EPP.y_cart as parent_y_cart\n" + 
				"  from cartesian_coordinates as CC\n" + 
				"  left outer join cartesian_coordinates as EPP on CC.parent_id_explain_plan_property = EPP.id_explain_plan_property\n" +
				"    and CC.id_explain_plan = EPP.id_explain_plan\n" + 
				")\n" + 
				"update explain_plan_operator_annotations as EPOA set\n" +
				"(x_cart, y_cart, parent_x_cart, parent_y_cart) = (\n" + 
				"  select CC.x_cart, CC.y_cart, CC.parent_x_cart, CC.parent_y_cart\n" + 
				"  from parent_cartesian_coordinates as CC\n" +
				"  where EPOA.id_explain_plan = CC.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = CC.id_explain_plan_property\n" +
				") where exists (\n" + 
				"  select *\n" + 
				"  from parent_cartesian_coordinates as CC\n" + 
				"  where EPOA.id_explain_plan = CC.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = CC.id_explain_plan_property\n" + 
				");\n" + 
				"";

		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, parent_id_explain_plan_property, x_cart, y_cart, node_type from explain_plan_operator_annotations;
*/
	}
	
	// update x- and y-coordinates from explain_plan_operator_annotations to make layout
	// more aesthetically pleasing
	public void updateLayout(int intIDExplainPlan) {
		String strSQL;
		String strUpdateLayoutSQLCommands;
		boolean bolShowSQL = false;
		JsonArray jsnLeafRows;
		JsonArray jsnClimbRows;
		int intRunningIDExplainPlanProperty;
		int intClimbIDExplainPlanProperty;
		int intClimbNewXCart;
		int intClimbNewMaxYCart;
		
		// select all leaf operators
		strSQL = "select id_explain_plan_property\n"
			+ "from explain_plan_operator_annotations as EPOA\n"
			+ "where EPOA.id_explain_plan_property not in (\n"
			+ "  select parent_id_explain_plan_property from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan\n"
			+ "  and parent_id_explain_plan_property is not null\n"
			+ ")\n"
			+ "and EPOA.id_explain_plan = " + intIDExplainPlan + "\n"
			+ "order by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnLeafRows = Database.rows(strSQL);
		if (jsnLeafRows != null) {
			for (int intLeafRow = 0; intLeafRow < jsnLeafRows.size(); intLeafRow++) {
				intRunningIDExplainPlanProperty = (int) ((JsonObject) jsnLeafRows.get(intLeafRow)).get("id_explain_plan_property");
				// get all id_explain_plan_property and new x- and y-coordinates upward
				// until we hit a branched-off operator
				strSQL = "with recursive_query as (\n" + 
						"  select id_explain_plan, id_explain_plan_property, parent_id_explain_plan_property, x_cart, y_cart\n" + 
						"  from explain_plan_operator_annotations\n" + 
						"  where id_explain_plan_property = " + intRunningIDExplainPlanProperty + " -- running_id_explain_plan_property\n" + 
						"  and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
						"  UNION ALL\n" + 
						"  select parent.id_explain_plan, parent.id_explain_plan_property, parent.parent_id_explain_plan_property, parent.x_cart, parent.y_cart\n" + 
						"  from recursive_query child,\n" + 
						"  explain_plan_operator_annotations parent\n" + 
						"  where child.parent_id_explain_plan_property = parent.id_explain_plan_property\n" + 
						"  and child.id_explain_plan = parent.id_explain_plan\n" + 
						")\n" + 
						", upper_intersecting_parents as (\n" + 
						"  select R.id_explain_plan_property, max(E.id_explain_plan_property) as upper_id_explain_plan_property\n" + 
						"  from recursive_query as R\n" + 
						"  left outer join explain_plan_operator_annotations as E on R.parent_id_explain_plan_property = E.parent_id_explain_plan_property\n" + 
						"    and R.id_explain_plan_property > E.id_explain_plan_property\n" + 
						"    and R.id_explain_plan = E.id_explain_plan\n" + 
						")\n" + 
						"select\n" + 
						"id_explain_plan, id_explain_plan_property, parent_id_explain_plan_property, x_cart, (select max(y_cart) from recursive_query) as y_cart\n" + 
						", (select upper_id_explain_plan_property from upper_intersecting_parents)\n" + 
						"from recursive_query as R\n" + 
						"where R.id_explain_plan_property > (select upper_id_explain_plan_property from upper_intersecting_parents)\n";
				if (bolShowSQL == true) { System.out.println(strSQL); }
				jsnClimbRows = Database.rows(strSQL);
				if (jsnClimbRows != null) {
					strUpdateLayoutSQLCommands = "";
					for (int intClimbRow = 0; intClimbRow < jsnClimbRows.size(); intClimbRow++) {
						JsonObject jsnClimbRow = (JsonObject) jsnClimbRows.get(intClimbRow);
						intClimbIDExplainPlanProperty = jsnClimbRow.getInteger("id_explain_plan_property");
						intClimbNewXCart = jsnClimbRow.getInteger("x_cart");
						intClimbNewMaxYCart = jsnClimbRow.getInteger("y_cart");

						// shift operators below intClimbIDExplainPlanProperty down
						strUpdateLayoutSQLCommands += "update explain_plan_operator_annotations set\n"
							+ "y_cart = y_cart + (\n"
							+ "  select " + intClimbNewMaxYCart + " + 1 - min(y_cart) from explain_plan_operator_annotations where x_cart = " + intClimbNewXCart + " and id_explain_plan_property > " + intClimbIDExplainPlanProperty + " and id_explain_plan = " + intIDExplainPlan + "\n"
							+ ")\n"
							+ "where x_cart = " + intClimbNewXCart + "\n"
							+ "and id_explain_plan = " + intIDExplainPlan + "\n"
							+ "and id_explain_plan_property > " + intClimbIDExplainPlanProperty + "\n"
							+ ";\n";

						// move this operator down to the lowest vertical operator found during the climb
						strUpdateLayoutSQLCommands += "update explain_plan_operator_annotations set\n"
							+ "x_cart = " + intClimbNewXCart + "\n"
							+ ",y_cart = " + intClimbNewMaxYCart + "\n"
							+ "where id_explain_plan_property = " + intClimbIDExplainPlanProperty + "\n"
							+ "and id_explain_plan = " + intIDExplainPlan + ";\n";
					}

					if (strUpdateLayoutSQLCommands != "") {
						strUpdateLayoutSQLCommands = "begin transaction;\n" + strUpdateLayoutSQLCommands + "commit;\n";
						if (bolShowSQL == true) { System.out.println(strUpdateLayoutSQLCommands); }
						Database.dml(strUpdateLayoutSQLCommands);
					}
				}
			}
		}
	}

	/**
	 * After asymmetric {@link #updateLayout}, optionally tidy-pack the cross axis so
	 * centered branches nest compactly. Depth remains {@code x_cart}. Then align
	 * unary parent chains onto their child's cross-axis slot so Subquery Scan →
	 * Unique → Sort style spines do not stairstep, pull leaf Join Inners up beside
	 * their parent, and densify leftover {@code y_cart} gaps.
	 */
	private void applyAbstractPlanLayoutPacking(int intIDExplainPlan) {
		this.planLayoutOrientation = preferredPlanLayout;
		if (planLayoutOrientation.isCenterPacking()) {
			centerCrossAxisPacking(intIDExplainPlan);
		}
		alignUnaryChainsToChildCrossAxis(intIDExplainPlan);
		pullJoinLeafInnersBesideParent(intIDExplainPlan);
		reduceConnectorCrossings(intIDExplainPlan);
		densifyYCartRanks(intIDExplainPlan);
	}

	/** Max passes of {@link #reduceConnectorCrossings}; each pass accepts one improving move. */
	private static final int MAX_CROSSING_REDUCTION_PASSES = 50;
	/** Largest row offset tried when swapping two operators at the same depth. */
	private static final int MAX_CROSSING_SWAP_ROWS = 3;
	/** Max sweeps of {@code ConnectorGrid.raiseSubtrees} over all subtrees. */
	private static final int MAX_RAISE_PASSES = 20;

	/**
	 * Number of connector crossings in the layout, from the stored {@code x_cart}/{@code y_cart}
	 * cells. Used to verify that a plan's connectors do not cross.
	 */
	int connectorCrossings(int intIDExplainPlan) {
		ConnectorGrid grid = loadConnectorGrid(intIDExplainPlan);
		return grid == null ? -1 : grid.crossings();
	}

	/**
	 * Swap or shift operator subtrees on the cross axis so connectors that share a depth
	 * channel do not cross, then raise subtrees into rows left empty above them. Depth
	 * ({@code x_cart}) never changes. A crossing move is kept only when it lowers the crossing
	 * count; a raise only when it does not add a crossing. No two operators share a cell.
	 */
	private void reduceConnectorCrossings(int intIDExplainPlan) {
		ConnectorGrid grid = loadConnectorGrid(intIDExplainPlan);
		if (grid == null) {
			return;
		}
		int crossings = grid.crossings();
		Map<Integer, Integer> originalRow = new HashMap<>(grid.row);
		for (int pass = 0; pass < MAX_CROSSING_REDUCTION_PASSES && crossings > 0; pass++) {
			boolean improved = false;
			search:
			for (int a : grid.conflictedChildren()) {
				// Move whole single-child chains so unary parents stay on their child's row.
				int topA = grid.unaryChainTop(a);
				List<Map<Integer, Integer>> candidates = new ArrayList<>();
				candidates.add(Collections.singletonMap(topA, -1));
				candidates.add(Collections.singletonMap(topA, 1));
				int rowA = grid.row.get(a);
				for (int b : grid.nodesAtDepth(grid.depth.get(a))) {
					int delta = grid.row.get(b) - rowA;
					int topB = grid.unaryChainTop(b);
					if (b != a && topB != topA && delta != 0 && Math.abs(delta) <= MAX_CROSSING_SWAP_ROWS) {
						Map<Integer, Integer> swap = new HashMap<>();
						swap.put(topA, delta);
						swap.put(topB, -delta);
						candidates.add(swap);
					}
				}
				for (Map<Integer, Integer> candidate : candidates) {
					Map<Integer, Integer> previous = grid.shiftSubtrees(candidate);
					if (previous == null) {
						continue;
					}
					int after = grid.crossings();
					if (after < crossings) {
						crossings = after;
						improved = true;
						break search;
					}
					grid.restore(previous);
				}
			}
			if (!improved) {
				break;
			}
		}
		grid.raiseSubtrees(crossings);

		List<Integer> moved = new ArrayList<>();
		for (Map.Entry<Integer, Integer> e : grid.row.entrySet()) {
			if (!e.getValue().equals(originalRow.get(e.getKey()))) {
				moved.add(e.getKey());
			}
		}
		if (moved.isEmpty()) {
			return;
		}
		// Park moved rows on temporary unique values first so swapped cells never collide.
		StringBuilder sql = new StringBuilder("begin transaction;\n");
		for (int id : moved) {
			sql.append("update explain_plan_operator_annotations set y_cart = ").append(-1000000 - id)
					.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(id).append(";\n");
		}
		for (int id : moved) {
			sql.append("update explain_plan_operator_annotations set y_cart = ").append(grid.row.get(id))
					.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(id).append(";\n");
		}
		sql.append("update explain_plan_operator_annotations as C set\n")
				.append("parent_y_cart = (\n")
				.append("  select P.y_cart from explain_plan_operator_annotations as P\n")
				.append("  where P.id_explain_plan = C.id_explain_plan\n")
				.append("  and P.id_explain_plan_property = C.parent_id_explain_plan_property\n")
				.append(")\n")
				.append("where C.id_explain_plan = ").append(intIDExplainPlan).append(";\n");
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/** Reads one plan's operator cells; returns null if the cells are missing or share a cell. */
	private static ConnectorGrid loadConnectorGrid(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property as id, parent_id_explain_plan_property as parent_id\n"
						+ ", x_cart as x, y_cart as y\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan);
		if (rows == null || rows.isEmpty()) {
			return null;
		}
		ConnectorGrid grid = new ConnectorGrid();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject r = (JsonObject) rows.get(i);
			Integer id = r.getInteger("id");
			Integer x = r.getInteger("x");
			Integer y = r.getInteger("y");
			if (id == null || x == null || y == null) {
				return null;
			}
			if (grid.cellOwner.putIfAbsent(x + ":" + y, id) != null) {
				return null;
			}
			grid.depth.put(id, x);
			grid.row.put(id, y);
			Object parentId = r.get("parent_id");
			if (parentId != null) {
				int parent = ((Number) parentId).intValue();
				grid.parent.put(id, parent);
				grid.kids.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
			}
		}
		return grid;
	}

	/** Operator cells (depth = x_cart, row = y_cart) and parent links for crossing cleanup. */
	private static final class ConnectorGrid {
		final Map<Integer, Integer> depth = new HashMap<>();
		final Map<Integer, Integer> row = new HashMap<>();
		final Map<Integer, Integer> parent = new HashMap<>();
		final Map<Integer, List<Integer>> kids = new HashMap<>();
		final Map<String, Integer> cellOwner = new HashMap<>();

		/**
		 * Connectors of one depth channel cross when they come from different parents and the
		 * parent rows and child rows are in opposite order.
		 */
		int crossings() {
			return crossingPairs().size();
		}

		/** Children whose connector crosses another connector in the same depth channel. */
		List<Integer> conflictedChildren() {
			Set<Integer> conflicted = new LinkedHashSet<>();
			for (int[][] pair : crossingPairs()) {
				conflicted.add(pair[0][0]);
				conflicted.add(pair[1][0]);
			}
			return new ArrayList<>(conflicted);
		}

		/** Crossing connector pairs; each entry is {child, parent, parentRow, childRow} twice. */
		private List<int[][]> crossingPairs() {
			Map<Integer, List<int[]>> byDepth = new HashMap<>();
			for (Map.Entry<Integer, Integer> e : parent.entrySet()) {
				int child = e.getKey();
				int p = e.getValue();
				if (!row.containsKey(p) || !depth.containsKey(child)) {
					continue;
				}
				byDepth.computeIfAbsent(depth.get(child), k -> new ArrayList<>())
						.add(new int[] {child, p, row.get(p), row.get(child)});
			}
			List<int[][]> pairs = new ArrayList<>();
			for (List<int[]> edges : byDepth.values()) {
				for (int i = 0; i < edges.size(); i++) {
					for (int j = i + 1; j < edges.size(); j++) {
						int[] e1 = edges.get(i);
						int[] e2 = edges.get(j);
						if (e1[1] == e2[1]) {
							continue;
						}
						long parentOrder = (long) e1[2] - e2[2];
						long childOrder = (long) e1[3] - e2[3];
						if (parentOrder * childOrder < 0) {
							pairs.add(new int[][] {e1, e2});
						}
					}
				}
			}
			return pairs;
		}

		List<Integer> nodesAtDepth(int x) {
			List<Integer> ids = new ArrayList<>();
			for (Map.Entry<Integer, Integer> e : depth.entrySet()) {
				if (e.getValue() == x) {
					ids.add(e.getKey());
				}
			}
			return ids;
		}

		/**
		 * Raise each subtree (whole single-child chains together) one row at a time while its
		 * cells are free, it stays at or below its parent's row and below earlier siblings, and
		 * the crossing count stays at or under {@code maxCrossings}. Upper rows go first so
		 * lower subtrees can follow into the space they leave.
		 */
		void raiseSubtrees(int maxCrossings) {
			for (int pass = 0; pass < MAX_RAISE_PASSES; pass++) {
				List<Integer> tops = new ArrayList<>();
				for (int id : row.keySet()) {
					if (parent.containsKey(id) && row.containsKey(parent.get(id)) && unaryChainTop(id) == id) {
						tops.add(id);
					}
				}
				tops.sort(Comparator.comparingInt((Integer id) -> row.get(id)).thenComparingInt(id -> depth.get(id)));
				boolean raised = false;
				for (int top : tops) {
					while (canRise(top)) {
						Map<Integer, Integer> previous = shiftSubtrees(Collections.singletonMap(top, -1));
						if (previous == null) {
							break;
						}
						if (crossings() > maxCrossings) {
							restore(previous);
							break;
						}
						raised = true;
					}
				}
				if (!raised) {
					return;
				}
			}
		}

		private boolean canRise(int top) {
			int newRow = row.get(top) - 1;
			int p = parent.get(top);
			if (newRow < row.get(p)) {
				return false;
			}
			for (int sibling : kids.getOrDefault(p, Collections.emptyList())) {
				int siblingRow = row.get(sibling);
				if (sibling != top && siblingRow < row.get(top) && newRow <= siblingRow) {
					return false;
				}
			}
			return true;
		}

		/** Highest ancestor reachable through parents that have only this one child. */
		int unaryChainTop(int id) {
			Integer p = parent.get(id);
			while (p != null && row.containsKey(p) && kids.getOrDefault(p, Collections.emptyList()).size() == 1) {
				id = p;
				p = parent.get(id);
			}
			return id;
		}

		/** The node and all its descendants. */
		List<Integer> subtree(int root) {
			List<Integer> out = new ArrayList<>();
			Deque<Integer> stack = new ArrayDeque<>();
			stack.push(root);
			while (!stack.isEmpty()) {
				int id = stack.pop();
				out.add(id);
				for (int kid : kids.getOrDefault(id, Collections.emptyList())) {
					stack.push(kid);
				}
			}
			return out;
		}

		/**
		 * Shifts each listed subtree by its row delta. Returns the previous rows, or null
		 * (and changes nothing) if a row would be below 1 or a cell would be shared.
		 */
		Map<Integer, Integer> shiftSubtrees(Map<Integer, Integer> deltaByRoot) {
			Map<Integer, Integer> newRow = new HashMap<>();
			for (Map.Entry<Integer, Integer> e : deltaByRoot.entrySet()) {
				for (int id : subtree(e.getKey())) {
					newRow.put(id, row.get(id) + e.getValue());
				}
			}
			Set<String> targets = new HashSet<>();
			for (Map.Entry<Integer, Integer> e : newRow.entrySet()) {
				if (e.getValue() < 1) {
					return null;
				}
				String key = depth.get(e.getKey()) + ":" + e.getValue();
				if (!targets.add(key)) {
					return null;
				}
				Integer owner = cellOwner.get(key);
				if (owner != null && !newRow.containsKey(owner)) {
					return null;
				}
			}
			Map<Integer, Integer> previous = new HashMap<>();
			for (int id : newRow.keySet()) {
				previous.put(id, row.get(id));
				cellOwner.remove(depth.get(id) + ":" + row.get(id));
			}
			for (Map.Entry<Integer, Integer> e : newRow.entrySet()) {
				row.put(e.getKey(), e.getValue());
				cellOwner.put(depth.get(e.getKey()) + ":" + e.getValue(), e.getKey());
			}
			return previous;
		}

		/** Undoes a successful {@link #shiftSubtrees} call. */
		void restore(Map<Integer, Integer> previous) {
			for (int id : previous.keySet()) {
				cellOwner.remove(depth.get(id) + ":" + row.get(id));
			}
			for (Map.Entry<Integer, Integer> e : previous.entrySet()) {
				row.put(e.getKey(), e.getValue());
				cellOwner.put(depth.get(e.getKey()) + ":" + e.getValue(), e.getKey());
			}
		}
	}

	/**
	 * Give each single-child parent the same {@code y_cart} as its child (deepest
	 * first). Fixes climb/tidy packing that parks unary nodes mid-subtree while the
	 * child sits on the main spine.
	 */
	private void alignUnaryChainsToChildCrossAxis(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select P.id_explain_plan_property as id\n"
						+ ", C.id_explain_plan_property as child_id\n"
						+ ", C.y_cart as child_y\n"
						+ ", P.y_cart as parent_y\n"
						+ "from explain_plan_operator_annotations as P\n"
						+ "join explain_plan_operator_annotations as C\n"
						+ "  on C.id_explain_plan = P.id_explain_plan\n"
						+ " and C.parent_id_explain_plan_property = P.id_explain_plan_property\n"
						+ "where P.id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and (\n"
						+ "  select count(*) from explain_plan_operator_annotations as K\n"
						+ "  where K.id_explain_plan = P.id_explain_plan\n"
						+ "  and K.parent_id_explain_plan_property = P.id_explain_plan_property\n"
						+ ") = 1\n"
						+ "order by P.x_cart desc, P.id_explain_plan_property desc");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		Map<Integer, Integer> alignedY = new HashMap<>();
		StringBuilder sql = new StringBuilder("begin transaction;\n");
		boolean any = false;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			int id = row.getInteger("id");
			int childId = row.getInteger("child_id");
			int childY = alignedY.containsKey(childId) ? alignedY.get(childId) : row.getInteger("child_y");
			int parentY = row.getInteger("parent_y");
			alignedY.put(id, childY);
			if (parentY == childY) {
				continue;
			}
			sql.append("update explain_plan_operator_annotations set y_cart = ").append(childY)
					.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(id).append(";\n");
			sql.append("update explain_plan_operator_annotations set parent_y_cart = ").append(childY)
					.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and parent_id_explain_plan_property = ").append(id).append(";\n");
			any = true;
		}
		if (!any) {
			return;
		}
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/**
	 * Place Inner subtrees that are a single-child chain ending in a leaf (for example a
	 * Hash over one scan) at {@code parent.y_cart + 1}, or the next row where every column of
	 * the chain is free and the move adds no connector crossing; otherwise the chain stays.
	 * The whole chain moves together so it stays on one row. Climb packing
	 * often parks these many rows below the Outer spine even though different depths may
	 * share a cross-axis row.
	 */
	private void pullJoinLeafInnersBesideParent(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property as id, parent_id_explain_plan_property as parent_id\n"
						+ ", lower(coalesce(parent_relationship, '')) as rel, x_cart as x, y_cart as y\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan);
		if (rows == null || rows.isEmpty()) {
			return;
		}
		Map<Integer, PlanCellPosition> cells = new HashMap<>();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject r = (JsonObject) rows.get(i);
			PlanCellPosition c = new PlanCellPosition();
			c.id = r.getInteger("id");
			Object parentId = r.get("parent_id");
			c.parentId = parentId == null ? -1 : ((Number) parentId).intValue();
			c.inner = "inner".equals(r.getString("rel"));
			c.x = r.getInteger("x");
			c.y = r.getInteger("y");
			cells.put(c.id, c);
		}
		for (PlanCellPosition c : cells.values()) {
			if (c.parentId != -1 && cells.containsKey(c.parentId)) {
				cells.get(c.parentId).kids.add(c.id);
			}
		}
		ConnectorGrid grid = loadConnectorGrid(intIDExplainPlan);
		if (grid == null) {
			return;
		}
		List<PlanCellPosition> inners = new ArrayList<>();
		for (PlanCellPosition c : cells.values()) {
			if (c.inner && c.parentId != -1 && cells.containsKey(c.parentId)) {
				inners.add(c);
			}
		}
		inners.sort(Comparator.comparingInt((PlanCellPosition c) -> c.x).thenComparingInt(c -> c.id));

		StringBuilder sql = new StringBuilder("begin transaction;\n");
		boolean any = false;
		for (PlanCellPosition inner : inners) {
			PlanCellPosition parent = cells.get(inner.parentId);
			List<PlanCellPosition> chain = new ArrayList<>();
			PlanCellPosition cur = inner;
			boolean singleChainToLeaf = true;
			while (true) {
				chain.add(cur);
				if (cur.kids.isEmpty()) {
					break;
				}
				if (cur.kids.size() > 1) {
					singleChainToLeaf = false;
					break;
				}
				cur = cells.get(cur.kids.get(0));
			}
			if (!singleChainToLeaf || inner.y <= parent.y + 1) {
				continue;
			}
			// A chain is its whole subtree, so the grid can move it; skip rows that add a crossing.
			int crossingsBefore = grid.crossings();
			int y = -1;
			for (int target = parent.y + 1; target < inner.y; target++) {
				Map<Integer, Integer> previous = grid.shiftSubtrees(Collections.singletonMap(inner.id, target - inner.y));
				if (previous == null) {
					continue;
				}
				if (grid.crossings() > crossingsBefore) {
					grid.restore(previous);
					continue;
				}
				y = target;
				break;
			}
			if (y < 0) {
				continue;
			}
			for (PlanCellPosition c : chain) {
				sql.append("update explain_plan_operator_annotations set y_cart = ").append(y)
						.append(" where id_explain_plan = ").append(intIDExplainPlan)
						.append(" and id_explain_plan_property = ").append(c.id).append(";\n");
				c.y = y;
			}
			any = true;
		}
		if (!any) {
			return;
		}
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/** One operator's grid cell while pulling Inner chains beside their parents. */
	private static final class PlanCellPosition {
		int id;
		int parentId;
		boolean inner;
		int x;
		int y;
		final List<Integer> kids = new ArrayList<>();
	}
	/** Remap {@code y_cart} to dense 1..N ranks so climb packing does not leave empty rows. */
	private void densifyYCartRanks(int intIDExplainPlan) {
		JsonArray ranks = Database.rows(
				"select distinct y_cart as y from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and y_cart is not null\n"
						+ "order by y_cart");
		if (ranks == null || ranks.size() <= 1) {
			return;
		}
		boolean alreadyDense = true;
		for (int i = 0; i < ranks.size(); i++) {
			if (((JsonObject) ranks.get(i)).getInteger("y") != i + 1) {
				alreadyDense = false;
				break;
			}
		}
		if (alreadyDense) {
			return;
		}
		StringBuilder sql = new StringBuilder("begin transaction;\n");
		for (int i = 0; i < ranks.size(); i++) {
			int oldY = ((JsonObject) ranks.get(i)).getInteger("y");
			int newY = i + 1;
			if (oldY == newY) {
				continue;
			}
			// Temporary negative to avoid unique collisions while remapping.
			sql.append("update explain_plan_operator_annotations set y_cart = ").append(-(i + 1))
					.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and y_cart = ").append(oldY).append(";\n");
		}
		sql.append("update explain_plan_operator_annotations set y_cart = -y_cart\n")
				.append("where id_explain_plan = ").append(intIDExplainPlan)
				.append(" and y_cart < 0;\n");
		sql.append("update explain_plan_operator_annotations as C set\n")
				.append("parent_y_cart = (\n")
				.append("  select P.y_cart from explain_plan_operator_annotations as P\n")
				.append("  where P.id_explain_plan = C.id_explain_plan\n")
				.append("  and P.id_explain_plan_property = C.parent_id_explain_plan_property\n")
				.append(")\n")
				.append("where C.id_explain_plan = ").append(intIDExplainPlan).append(";\n");
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/**
	 * Reassign {@code y_cart} with a tidy (Reingold–Tilford style) pack on the cross
	 * axis. Sibling subtrees nest into each other's alcoves — e.g. a leaf sibling of a
	 * Nested Loop can sit in the same cross slot as that loop's deeper child — instead
	 * of reserving a solid block as wide as every descendant.
	 */
	private void centerCrossAxisPacking(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, parent_id_explain_plan_property, y_cart\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "order by y_cart, id_explain_plan_property;");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		Map<Integer, Integer> orderY = new HashMap<>();
		Map<Integer, Integer> parentById = new HashMap<>();
		Map<Integer, List<Integer>> childrenByParent = new HashMap<>();
		Integer rootId = null;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			int id = row.getInteger("id_explain_plan_property");
			Integer parent = row.get("parent_id_explain_plan_property") == null
					? null : row.getInteger("parent_id_explain_plan_property");
			orderY.put(id, row.getInteger("y_cart"));
			if (parent == null) {
				rootId = id;
			} else {
				parentById.put(id, parent);
				childrenByParent.computeIfAbsent(parent, k -> new ArrayList<>()).add(id);
			}
		}
		if (rootId == null) {
			return;
		}
		for (List<Integer> kids : childrenByParent.values()) {
			kids.sort((a, b) -> {
				int cmp = Integer.compare(orderY.get(a), orderY.get(b));
				return cmp != 0 ? cmp : Integer.compare(a, b);
			});
		}
		Map<Integer, TidyNode> tidy = new HashMap<>();
		buildTidyTree(rootId, null, childrenByParent, tidy);
		TidyNode root = tidy.get(rootId);
		firstTidyWalk(root);
		secondTidyWalk(root, -root.prelim);
		Map<Integer, Integer> newY = densifyTidyPositions(tidy);

		StringBuilder sql = new StringBuilder("begin transaction;\n");
		for (Map.Entry<Integer, Integer> e : newY.entrySet()) {
			int id = e.getKey();
			int y = e.getValue();
			Integer parent = parentById.get(id);
			sql.append("update explain_plan_operator_annotations set y_cart = ").append(y);
			if (parent != null && newY.containsKey(parent)) {
				sql.append(", parent_y_cart = ").append(newY.get(parent));
			}
			sql.append(" where id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(id).append(";\n");
		}
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/** Working state for Buchheim–Jung–Mehlhorn tidy packing on the cross axis. */
	private static final class TidyNode {
		final int id;
		final TidyNode parent;
		final List<TidyNode> children = new ArrayList<>();
		int siblingIndex;
		double prelim;
		double modifier;
		double shift;
		double change;
		double x;
		TidyNode thread;
		TidyNode ancestor;

		TidyNode(int id, TidyNode parent) {
			this.id = id;
			this.parent = parent;
			this.ancestor = this;
		}

		TidyNode leftSibling() {
			return siblingIndex > 0 ? parent.children.get(siblingIndex - 1) : null;
		}

		TidyNode leftmostChild() {
			return children.isEmpty() ? null : children.get(0);
		}

		TidyNode rightmostChild() {
			return children.isEmpty() ? null : children.get(children.size() - 1);
		}
	}

	private void buildTidyTree(int id, TidyNode parent, Map<Integer, List<Integer>> childrenByParent,
			Map<Integer, TidyNode> tidy) {
		TidyNode node = new TidyNode(id, parent);
		tidy.put(id, node);
		if (parent != null) {
			node.siblingIndex = parent.children.size();
			parent.children.add(node);
		}
		List<Integer> kids = childrenByParent.get(id);
		if (kids == null) {
			return;
		}
		for (Integer kid : kids) {
			buildTidyTree(kid, node, childrenByParent, tidy);
		}
	}

	private void firstTidyWalk(TidyNode v) {
		if (v.children.isEmpty()) {
			TidyNode left = v.leftSibling();
			v.prelim = left == null ? 0 : left.prelim + 1;
			return;
		}
		TidyNode defaultAncestor = v.children.get(0);
		for (TidyNode child : v.children) {
			firstTidyWalk(child);
			defaultAncestor = apportionTidy(child, defaultAncestor);
		}
		executeTidyShifts(v);
		double midpoint = (v.leftmostChild().prelim + v.rightmostChild().prelim) / 2.0;
		TidyNode left = v.leftSibling();
		if (left != null) {
			v.prelim = left.prelim + 1;
			v.modifier = v.prelim - midpoint;
		} else {
			v.prelim = midpoint;
		}
	}

	private TidyNode apportionTidy(TidyNode v, TidyNode defaultAncestor) {
		TidyNode leftSibling = v.leftSibling();
		if (leftSibling == null) {
			return defaultAncestor;
		}
		TidyNode vip = v;
		TidyNode vop = v;
		TidyNode vim = leftSibling;
		TidyNode vom = vip.parent.leftmostChild();
		double sip = vip.modifier;
		double sop = vop.modifier;
		double sim = vim.modifier;
		double som = vom.modifier;
		while (nextRightTidy(vim) != null && nextLeftTidy(vip) != null) {
			vim = nextRightTidy(vim);
			vip = nextLeftTidy(vip);
			vom = nextLeftTidy(vom);
			vop = nextRightTidy(vop);
			vop.ancestor = v;
			double shift = (vim.prelim + sim) - (vip.prelim + sip) + 1;
			if (shift > 0) {
				moveTidySubtree(ancestorTidy(vim, v, defaultAncestor), v, shift);
				sip += shift;
				sop += shift;
			}
			sim += vim.modifier;
			sip += vip.modifier;
			som += vom.modifier;
			sop += vop.modifier;
		}
		if (nextRightTidy(vim) != null && nextRightTidy(vop) == null) {
			vop.thread = nextRightTidy(vim);
			vop.modifier += sim - sop;
		}
		if (nextLeftTidy(vip) != null && nextLeftTidy(vom) == null) {
			vom.thread = nextLeftTidy(vip);
			vom.modifier += sip - som;
			defaultAncestor = v;
		}
		return defaultAncestor;
	}

	private static TidyNode nextLeftTidy(TidyNode v) {
		return !v.children.isEmpty() ? v.leftmostChild() : v.thread;
	}

	private static TidyNode nextRightTidy(TidyNode v) {
		return !v.children.isEmpty() ? v.rightmostChild() : v.thread;
	}

	private static TidyNode ancestorTidy(TidyNode vim, TidyNode v, TidyNode defaultAncestor) {
		return vim.ancestor.parent == v.parent ? vim.ancestor : defaultAncestor;
	}

	private void moveTidySubtree(TidyNode wm, TidyNode wp, double shift) {
		int subtrees = wp.siblingIndex - wm.siblingIndex;
		wp.change -= shift / subtrees;
		wp.shift += shift;
		wm.change += shift / subtrees;
		wp.prelim += shift;
		wp.modifier += shift;
	}

	private void executeTidyShifts(TidyNode v) {
		double shift = 0;
		double change = 0;
		for (int i = v.children.size() - 1; i >= 0; i--) {
			TidyNode w = v.children.get(i);
			w.prelim += shift;
			w.modifier += shift;
			change += w.change;
			shift += w.shift + change;
		}
	}

	private void secondTidyWalk(TidyNode v, double m) {
		v.x = v.prelim + m;
		for (TidyNode child : v.children) {
			secondTidyWalk(child, m + v.modifier);
		}
	}

	/** Map tidy floating positions to dense integer {@code y_cart} ranks (ties share a rank). */
	private Map<Integer, Integer> densifyTidyPositions(Map<Integer, TidyNode> tidy) {
		List<TidyNode> nodes = new ArrayList<>(tidy.values());
		nodes.sort((a, b) -> {
			int cmp = Double.compare(a.x, b.x);
			return cmp != 0 ? cmp : Integer.compare(a.id, b.id);
		});
		Map<Integer, Integer> newY = new HashMap<>();
		final double eps = 1e-6;
		int rank = 0;
		double prev = Double.NaN;
		for (TidyNode node : nodes) {
			if (Double.isNaN(prev) || node.x - prev > eps) {
				rank++;
				prev = node.x;
			}
			newY.put(node.id, rank);
		}
		return newY;
	}

	/**
	 * After left-rooted pixel layout, map boxes to top-rooted geometry (depth grows
	 * down; cross axis left→right).
	 * <p>
	 * Uses a 90° <em>counter</em>-clockwise remap so the former left edge (root)
	 * becomes the top — clockwise had parked the root at the bottom. Then mirrors
	 * horizontally so pack-from-top becomes pack-from-left (Top / Left).
	 */
	private void applyPixelPlanLayoutOrientation(int intIDExplainPlan) {
		this.planLayoutOrientation = preferredPlanLayout;
		if (!planLayoutOrientation.isTopRoot()) {
			return;
		}
		remapBoxesLeftRootToTopRoot(intIDExplainPlan);
	}

	private void remapBoxesLeftRootToTopRoot(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, box_left, box_right, box_top, box_bottom\n"
						+ ", column_boundary_left, column_boundary_right\n"
						+ ", row_boundary_top, row_boundary_bottom\n"
						+ ", box_width, box_height\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + ";");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		int contentMaxBottom = 0;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			contentMaxBottom = Math.max(contentMaxBottom, row.getInteger("box_bottom"));
			if (row.get("row_boundary_bottom") != null) {
				contentMaxBottom = Math.max(contentMaxBottom, row.getInteger("row_boundary_bottom"));
			}
		}
		// First pass: CCW 90° — (x,y) → (maxBottom - y, x) so left-root → top-root.
		int[] ids = new int[rows.size()];
		int[] lefts = new int[rows.size()];
		int[] rights = new int[rows.size()];
		int[] tops = new int[rows.size()];
		int[] bottoms = new int[rows.size()];
		int[] colLs = new int[rows.size()];
		int[] colRs = new int[rows.size()];
		int[] rowTs = new int[rows.size()];
		int[] rowBs = new int[rows.size()];
		int contentMaxRight = 0;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			ids[i] = row.getInteger("id_explain_plan_property");
			int oldLeft = row.getInteger("box_left");
			int oldRight = row.getInteger("box_right");
			int oldTop = row.getInteger("box_top");
			int oldBottom = row.getInteger("box_bottom");
			int colL = row.get("column_boundary_left") == null ? oldLeft : row.getInteger("column_boundary_left");
			int colR = row.get("column_boundary_right") == null ? oldRight : row.getInteger("column_boundary_right");
			int rowT = row.get("row_boundary_top") == null ? oldTop : row.getInteger("row_boundary_top");
			int rowB = row.get("row_boundary_bottom") == null ? oldBottom : row.getInteger("row_boundary_bottom");
			// CCW: x' = maxBottom - y, y' = x
			lefts[i] = contentMaxBottom - oldBottom;
			rights[i] = contentMaxBottom - oldTop;
			tops[i] = oldLeft;
			bottoms[i] = oldRight;
			colLs[i] = contentMaxBottom - rowB;
			colRs[i] = contentMaxBottom - rowT;
			rowTs[i] = colL;
			rowBs[i] = colR;
			contentMaxRight = Math.max(contentMaxRight, rights[i]);
			contentMaxRight = Math.max(contentMaxRight, colRs[i]);
		}
		// Mirror horizontally so former pack-from-top becomes pack-from-left.
		StringBuilder sql = new StringBuilder("begin transaction;\n");
		for (int i = 0; i < rows.size(); i++) {
			int newLeft = contentMaxRight - rights[i];
			int newRight = contentMaxRight - lefts[i];
			int newTop = tops[i];
			int newBottom = bottoms[i];
			int newColL = contentMaxRight - colRs[i];
			int newColR = contentMaxRight - colLs[i];
			int newRowT = rowTs[i];
			int newRowB = rowBs[i];
			sql.append("update explain_plan_operator_annotations set\n")
					.append("box_left = ").append(newLeft)
					.append(", box_right = ").append(newRight)
					.append(", box_top = ").append(newTop)
					.append(", box_bottom = ").append(newBottom)
					.append(", box_width = ").append(newRight - newLeft)
					.append(", box_height = ").append(newBottom - newTop)
					.append(", column_boundary_left = ").append(newColL)
					.append(", column_boundary_right = ").append(newColR)
					.append(", row_boundary_top = ").append(newRowT)
					.append(", row_boundary_bottom = ").append(newRowB)
					.append("\nwhere id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(ids[i]).append(";\n");
		}
		sql.append("commit;\n");
		Database.dml(sql.toString());
		// Remap turns left-layout row heights into horizontal pitch. Top/Left keeps
		// one column per cross-axis rank. Top/Center places by depth band instead,
		// so a sibling is not pushed out by the other child's whole subtree.
		if (planLayoutOrientation != null && planLayoutOrientation.isCenterPacking()) {
			layoutTopCenterHorizontally(intIDExplainPlan);
		} else {
			packTopRootColumnsByLabelWidth(intIDExplainPlan);
		}
		separateTopRootRowsVertically(intIDExplainPlan);
		trimTopRootTopPadding(intIDExplainPlan);
	}

	/**
	 * Left→top remap turns the west label/arrow channel into empty space above the
	 * root. Shift every operator up so the highest north label sits at y=0 (the
	 * fixed {@code GRAPH_TOP_MARGIN} still frames the panel).
	 */
	private void trimTopRootTopPadding(int planId) {
		int chipGap = warningChipGap();
		int outside = withZoom(loadOutsideBoxTopMargin());
		JsonArray rows = Database.rows("select id_explain_plan_property, box_top, row_boundary_top\n"
				+ ", coalesce(north_1_fontmetrics_height, 0) as north_h\n"
				+ ", coalesce(warning_tags_fontmetrics_height, 0) as warn_h\n"
				+ "from explain_plan_operator_annotations where id_explain_plan = " + planId + ";");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		int minContentTop = Integer.MAX_VALUE;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			int contentTop = row.getInteger("box_top")
					- row.getInteger("warn_h")
					- (row.getInteger("warn_h") > 0 ? chipGap : 0)
					- row.getInteger("north_h")
					- outside;
			minContentTop = Math.min(minContentTop, contentTop);
		}
		if (minContentTop <= 0 || minContentTop == Integer.MAX_VALUE) {
			return;
		}
		Database.dml("update explain_plan_operator_annotations set\n"
				+ "box_top = box_top - " + minContentTop
				+ ", box_bottom = box_bottom - " + minContentTop + "\n"
				+ ", row_boundary_top = row_boundary_top - " + minContentTop
				+ ", row_boundary_bottom = row_boundary_bottom - " + minContentTop + "\n"
				+ "where id_explain_plan = " + planId + ";");
	}

	/**
	 * Depth spacing comes from the left-rooted layout, which sized columns for
	 * horizontal text. Where painted text of one depth still touches the next depth
	 * (low zoom, tall worker boxes), push that depth and everything below it down.
	 */
	private void separateTopRootRowsVertically(int planId) {
		int gap = Math.max(2, withZoom(2));
		for (int pass = 0; pass < 64; pass++) {
			List<PaintedOp> ops = loadPaintedOperators(planId);
			Map<Integer, Integer> depthById = new HashMap<>();
			JsonArray depthRows = Database.rows("select id_explain_plan_property, x_cart\n"
					+ "from explain_plan_operator_annotations where id_explain_plan = " + planId + ";");
			if (depthRows == null) {
				return;
			}
			for (int i = 0; i < depthRows.size(); i++) {
				JsonObject row = (JsonObject) depthRows.get(i);
				depthById.put(row.getInteger("id_explain_plan_property"), row.getInteger("x_cart"));
			}
			int pushDepth = Integer.MIN_VALUE;
			int delta = 0;
			for (PaintedOp a : ops) {
				for (PaintedOp b : ops) {
					int depthA = depthById.getOrDefault(a.id, 0);
					int depthB = depthById.getOrDefault(b.id, 0);
					if (depthB <= depthA) {
						continue;
					}
					Rectangle hit = a.bounds.intersection(b.bounds);
					if (hit.width <= 1 || hit.height <= 0) {
						continue;
					}
					int need = a.bounds.y + a.bounds.height + gap - b.bounds.y;
					if (need > delta) {
						delta = need;
						pushDepth = depthB;
					}
				}
			}
			if (pushDepth == Integer.MIN_VALUE || delta <= 0) {
				return;
			}
			Database.dml("update explain_plan_operator_annotations set\n"
					+ "box_top = box_top + " + delta + ", box_bottom = box_bottom + " + delta + "\n"
					+ ", row_boundary_top = row_boundary_top + " + delta
					+ ", row_boundary_bottom = row_boundary_bottom + " + delta + "\n"
					+ "where id_explain_plan = " + planId + " and x_cart >= " + pushDepth + ";");
		}
	}

	/**
	 * Top/Center horizontal positions. Children fan around the parent by their own
	 * label widths. Nodes at different depths may share an x (a leaf can sit above
	 * a cousin). Nodes at the same depth are pushed apart only when their own
	 * labels would overlap — not by subtree width.
	 */
	private void layoutTopCenterHorizontally(int intIDExplainPlan) {
		// First pass uses estimated extents; the second uses the exact painted bounds
		// measured from the first pass so spacing matches what is drawn.
		layoutTopCenterHorizontally(intIDExplainPlan, null);
		Map<Integer, int[]> exact = new HashMap<>();
		JsonArray boxRows = Database.rows("select id_explain_plan_property, box_left, box_right, box_top\n"
				+ "from explain_plan_operator_annotations where id_explain_plan = " + intIDExplainPlan + ";");
		if (boxRows == null) {
			return;
		}
		Map<Integer, JsonObject> boxById = new HashMap<>();
		for (int i = 0; i < boxRows.size(); i++) {
			JsonObject row = (JsonObject) boxRows.get(i);
			boxById.put(row.getInteger("id_explain_plan_property"), row);
		}
		for (PaintedOp op : loadPaintedOperators(intIDExplainPlan)) {
			JsonObject box = boxById.get(op.id);
			if (box == null) {
				continue;
			}
			double center = GRAPH_LEFT_MARGIN + (box.getInteger("box_left") + box.getInteger("box_right")) / 2.0;
			int boxTop = GRAPH_TOP_MARGIN + box.getInteger("box_top");
			exact.put(op.id, new int[] {
					(int) Math.ceil(center - op.bounds.x),
					(int) Math.ceil(op.bounds.x + op.bounds.width - center),
					Math.max(0, boxTop - op.bounds.y),
					Math.max(1, op.bounds.y + op.bounds.height - boxTop) });
		}
		layoutTopCenterHorizontally(intIDExplainPlan, exact);
		separatePaintedOverlaps(intIDExplainPlan);
	}

	private void layoutTopCenterHorizontally(int intIDExplainPlan, Map<Integer, int[]> exact) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, parent_id_explain_plan_property, x_cart, y_cart\n"
						+ ", box_left, box_right, box_top, box_width, box_height\n"
						+ ", north_1_fontmetrics_width, north_1_fontmetrics_height\n"
						+ ", south_1_fontmetrics_width, south_1_fontmetrics_height\n"
						+ ", south_2_fontmetrics_width, south_2_fontmetrics_height\n"
						+ ", south_3_fontmetrics_width, south_3_fontmetrics_height\n"
						+ ", south_4_fontmetrics_width, south_4_fontmetrics_height\n"
						+ ", south_5_fontmetrics_width, south_5_fontmetrics_height\n"
						+ ", arrow_text_fontmetrics_width\n"
						+ ", warning_tags_fontmetrics_width, warning_tags_fontmetrics_height\n"
						+ ", workers_fontmetrics_width\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + ";");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		final int arrowGap = Math.max(2, withZoom(2));
		final int gap = Math.max(Math.max(8, withZoom(8)), withZoomSpacing(HORIZONTAL_SPACE) / 2);
		final int pad = Math.max(8, withZoom(8));

		class BandNode {
			final int id;
			final int depth;
			final int order;
			final int boxTop;
			/** Pre-rotation width (includes worker text). Remap stored that in box_height. */
			final int displayWidth;
			/** Pre-rotation height (worker lines stacked). Remap stored that in box_width. */
			final int displayHeight;
			int halfLeft;
			int halfRight;
			int extentAbove;
			int extentBelow;
			BandNode parent;
			final List<BandNode> children = new ArrayList<>();
			double x;

			BandNode(JsonObject row) {
				id = row.getInteger("id_explain_plan_property");
				depth = row.getInteger("x_cart");
				order = row.getInteger("y_cart");
				boxTop = row.getInteger("box_top");
				int swappedWidth = metric(row, "box_width");
				if (swappedWidth <= 0) {
					swappedWidth = Math.max(1, row.getInteger("box_right") - row.getInteger("box_left"));
				}
				int swappedHeight = metric(row, "box_height");
				if (swappedHeight <= 0) {
					swappedHeight = swappedWidth;
				}
				// Remap stored the pre-rotation height in box_width and the width in box_height.
				if (exact == null) {
					displayWidth = swappedHeight;
					displayHeight = swappedWidth;
				} else {
					// The first pass already stored display sizes.
					displayWidth = swappedWidth;
					displayHeight = swappedHeight;
				}
				int labelW = Math.max(metric(row, "north_1_fontmetrics_width"),
						Math.max(metric(row, "south_1_fontmetrics_width"),
								Math.max(metric(row, "south_2_fontmetrics_width"),
										Math.max(metric(row, "south_3_fontmetrics_width"),
												Math.max(metric(row, "south_4_fontmetrics_width"),
														metric(row, "south_5_fontmetrics_width"))))));
				labelW = Math.max(labelW, metric(row, "warning_tags_fontmetrics_width"));
				int workerW = metric(row, "workers_fontmetrics_width");
				int arrowW = metric(row, "arrow_text_fontmetrics_width");
				int halfBox = displayWidth / 2;
				int halfLabel = (labelW + 1) / 2;
				halfLeft = Math.max(halfBox, halfLabel);
				// Worker lines are left-aligned in the box and can run past a centered label.
				int workerRight = workerW > 0 ? Math.max(halfBox, workerW - halfBox) : halfBox;
				halfRight = Math.max(halfLabel, Math.max(workerRight, halfBox + arrowGap + arrowW));
				extentAbove = metric(row, "north_1_fontmetrics_height")
						+ metric(row, "warning_tags_fontmetrics_height")
						+ pad;
				extentBelow = displayHeight
						+ metric(row, "south_1_fontmetrics_height")
						+ metric(row, "south_2_fontmetrics_height")
						+ metric(row, "south_3_fontmetrics_height")
						+ metric(row, "south_4_fontmetrics_height")
						+ metric(row, "south_5_fontmetrics_height");
				int[] measured = exact == null ? null : exact.get(id);
				if (measured != null) {
					halfLeft = Math.max(1, measured[0]);
					halfRight = Math.max(1, measured[1]);
					extentAbove = measured[2];
					extentBelow = measured[3];
				}
			}

			double leftEdge() {
				return x - halfLeft;
			}

			double rightEdge() {
				return x + halfRight;
			}

			int topEdge() {
				return boxTop - extentAbove;
			}

			int bottomEdge() {
				return boxTop + extentBelow;
			}

			int contentWidth() {
				return Math.max(1, halfLeft + halfRight);
			}
		}

		Map<Integer, BandNode> byId = new HashMap<>();
		List<BandNode> all = new ArrayList<>(rows.size());
		for (int i = 0; i < rows.size(); i++) {
			BandNode node = new BandNode((JsonObject) rows.get(i));
			byId.put(node.id, node);
			all.add(node);
		}
		List<BandNode> roots = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			BandNode node = byId.get(row.getInteger("id_explain_plan_property"));
			Integer parentId = row.get("parent_id_explain_plan_property") == null
					? null : row.getInteger("parent_id_explain_plan_property");
			BandNode parent = parentId == null ? null : byId.get(parentId);
			if (parent == null) {
				roots.add(node);
			} else {
				node.parent = parent;
				parent.children.add(node);
			}
		}
		Comparator<BandNode> byOrder = (a, b) -> {
			int cmp = Integer.compare(a.order, b.order);
			return cmp != 0 ? cmp : Integer.compare(a.id, b.id);
		};
		for (BandNode node : all) {
			node.children.sort(byOrder);
		}
		roots.sort(byOrder);

		// Fan each parent's children around it using only those children's own widths.
		class Placer {
			void placeChildren(BandNode parent) {
				if (parent.children.isEmpty()) {
					return;
				}
				// x is the box center; painted content spans x-halfLeft .. x+halfRight.
				double cursor = 0;
				for (BandNode child : parent.children) {
					child.x = cursor + child.halfLeft;
					cursor += child.contentWidth() + gap;
				}
				BandNode first = parent.children.get(0);
				BandNode last = parent.children.get(parent.children.size() - 1);
				double shift = parent.x - (first.x + last.x) / 2.0;
				for (BandNode child : parent.children) {
					child.x += shift;
				}
				for (BandNode child : parent.children) {
					placeChildren(child);
				}
			}
		}
		Placer placer = new Placer();
		if (roots.size() == 1) {
			roots.get(0).x = 0;
			placer.placeChildren(roots.get(0));
		} else if (!roots.isEmpty()) {
			double cursor = 0;
			for (BandNode root : roots) {
				root.x = cursor + root.halfLeft;
				cursor += root.contentWidth() + gap;
			}
			for (BandNode root : roots) {
				placer.placeChildren(root);
			}
		}

		Map<Integer, List<BandNode>> byDepth = new HashMap<>();
		List<Integer> depths = new ArrayList<>();
		for (BandNode node : all) {
			List<BandNode> band = byDepth.get(node.depth);
			if (band == null) {
				band = new ArrayList<>();
				byDepth.put(node.depth, band);
				depths.add(node.depth);
			}
			band.add(node);
		}
		depths.sort(Integer::compareTo);

		class Adjust {
			void shiftSubtree(BandNode node, double delta) {
				node.x += delta;
				for (BandNode child : node.children) {
					shiftSubtree(child, delta);
				}
			}

			/**
			 * Keep each parent's children in one contiguous block, ordered with the
			 * parent. A later block slides right with its parent so arrows cannot cross.
			 */
			void keepSiblingGroupsApart() {
				for (int depth : depths) {
					List<BandNode> band = byDepth.get(depth);
					band.sort(byOrder);
					Map<BandNode, List<BandNode>> groups = new HashMap<>();
					List<BandNode> parentOrder = new ArrayList<>();
					for (BandNode node : band) {
						List<BandNode> kids = groups.get(node.parent);
						if (kids == null) {
							kids = new ArrayList<>();
							groups.put(node.parent, kids);
							parentOrder.add(node.parent);
						}
						kids.add(node);
					}
					parentOrder.sort((a, b) -> {
						if (a == b) {
							return 0;
						}
						if (a == null) {
							return -1;
						}
						if (b == null) {
							return 1;
						}
						int cmp = Double.compare(a.x, b.x);
						return cmp != 0 ? cmp : Integer.compare(a.id, b.id);
					});
					double cursor = Double.NEGATIVE_INFINITY;
					for (BandNode parent : parentOrder) {
						List<BandNode> kids = groups.get(parent);
						double groupLeft = Double.POSITIVE_INFINITY;
						for (BandNode kid : kids) {
							groupLeft = Math.min(groupLeft, kid.x - kid.halfLeft);
						}
						if (groupLeft < cursor) {
							double delta = cursor - groupLeft;
							if (parent != null) {
								shiftSubtree(parent, delta);
							} else {
								for (BandNode kid : kids) {
									shiftSubtree(kid, delta);
								}
							}
						}
						double groupRight = Double.NEGATIVE_INFINITY;
						for (BandNode kid : kids) {
							groupRight = Math.max(groupRight, kid.x + kid.halfRight);
						}
						cursor = groupRight + gap;
					}
				}
			}

			/**
			 * Push the right-hand operator until painted text no longer intersects.
			 * Same-depth neighbors and a tall expanded worker above a cousin both qualify.
			 */
			void separateWhereTextOverlaps() {
				for (int pass = 0; pass < 8; pass++) {
					all.sort((a, b) -> {
						int cmp = Double.compare(a.x, b.x);
						return cmp != 0 ? cmp : Integer.compare(a.id, b.id);
					});
					boolean moved = false;
					for (int i = 0; i < all.size() && !moved; i++) {
						BandNode left = all.get(i);
						for (int j = i + 1; j < all.size(); j++) {
							BandNode right = all.get(j);
							if (right.topEdge() >= left.bottomEdge() || left.topEdge() >= right.bottomEdge()) {
								continue;
							}
							double minLeft = left.rightEdge() + gap;
							if (right.leftEdge() < minLeft - 0.5) {
								shiftSubtree(right, minLeft - right.leftEdge());
								moved = true;
								break;
							}
						}
					}
					if (!moved) {
						break;
					}
				}
			}
		}
		Adjust adjust = new Adjust();
		adjust.keepSiblingGroupsApart();
		adjust.separateWhereTextOverlaps();

		double minLeft = Double.POSITIVE_INFINITY;
		double maxRight = 0;
		for (BandNode node : all) {
			minLeft = Math.min(minLeft, node.x - node.halfLeft);
			maxRight = Math.max(maxRight, node.x + node.halfRight);
		}
		double edgeShift = minLeft < pad ? pad - minLeft : 0;
		maxRight += edgeShift;

		StringBuilder update = new StringBuilder("begin transaction;\n");
		for (BandNode node : all) {
			double center = node.x + edgeShift;
			int boxLeft = (int) Math.round(center - node.displayWidth / 2.0);
			int boxRight = boxLeft + node.displayWidth;
			int boxBottom = node.boxTop + node.displayHeight;
			int colLeft = (int) Math.round(center - node.halfLeft);
			int colRight = (int) Math.round(center + node.halfRight);
			update.append("update explain_plan_operator_annotations set\n")
					.append("box_left = ").append(boxLeft)
					.append(", box_right = ").append(boxRight)
					.append(", box_top = ").append(node.boxTop)
					.append(", box_bottom = ").append(boxBottom)
					.append(", box_width = ").append(node.displayWidth)
					.append(", box_height = ").append(node.displayHeight)
					.append(", column_boundary_left = ").append(colLeft)
					.append(", column_boundary_right = ").append(colRight)
					.append("\nwhere id_explain_plan = ").append(intIDExplainPlan)
					.append(" and id_explain_plan_property = ").append(node.id).append(";\n");
		}
		update.append("update explain_plan_operator_annotations set\n")
				.append("column_boundary_right = max(column_boundary_right, ")
				.append((int) Math.ceil(maxRight) + pad).append(")\n")
				.append("where id_explain_plan = ").append(intIDExplainPlan).append(";\n");
		update.append("commit;\n");
		Database.dml(update.toString());
	}

	/**
	 * After coordinates are stored, separate operators whose drawn labels, arrow
	 * text, or expanded worker blocks still intersect.
	 */
	private void separatePaintedOverlaps(int planId) {
		int gap = Math.max(8, withZoom(8));
		for (int pass = 0; pass < 24; pass++) {
			List<PaintedOp> ops = loadPaintedOperators(planId);
			PaintedOp left = null;
			PaintedOp right = null;
			int delta = 0;
			for (int i = 0; i < ops.size() && left == null; i++) {
				for (int j = i + 1; j < ops.size(); j++) {
					Rectangle a = ops.get(i).bounds;
					Rectangle b = ops.get(j).bounds;
					if (!a.intersects(b)) {
						continue;
					}
					Rectangle hit = a.intersection(b);
					if (hit.width <= 1 || hit.height <= 1) {
						continue;
					}
					PaintedOp first = ops.get(i).bounds.x <= ops.get(j).bounds.x ? ops.get(i) : ops.get(j);
					PaintedOp second = first == ops.get(i) ? ops.get(j) : ops.get(i);
					if (first.bounds.x == second.bounds.x && first.id > second.id) {
						PaintedOp swap = first;
						first = second;
						second = swap;
					}
					int need = first.bounds.x + first.bounds.width + gap - second.bounds.x;
					if (need <= 1) {
						continue;
					}
					left = first;
					right = second;
					delta = need;
					break;
				}
			}
			if (right == null) {
				return;
			}
			StringBuilder sql = new StringBuilder("begin transaction;\n");
			for (PaintedOp op : ops) {
				boolean move = op.id != left.id && op.center + 0.5 >= right.center;
				if (!move) {
					continue;
				}
				sql.append("update explain_plan_operator_annotations set\n")
						.append("box_left = box_left + ").append(delta)
						.append(", box_right = box_right + ").append(delta)
						.append(", column_boundary_left = column_boundary_left + ").append(delta)
						.append(", column_boundary_right = column_boundary_right + ").append(delta)
						.append("\nwhere id_explain_plan = ").append(planId)
						.append(" and id_explain_plan_property = ").append(op.id).append(";\n");
			}
			sql.append("commit;\n");
			Database.dml(sql.toString());
		}
	}

	private static final class PaintedOp {
		final int id;
		final int displayNumber;
		final double center;
		final Rectangle bounds;

		PaintedOp(int id, int displayNumber, double center, Rectangle bounds) {
			this.id = id;
			this.displayNumber = displayNumber;
			this.center = center;
			this.bounds = bounds;
		}
	}

	private List<PaintedOp> loadPaintedOperators(int planId) {
		Integer previous = idExplainPlan;
		idExplainPlan = planId;
		try {
			FontMetrics labelFm = getFontMetrics(operatorLabelFont());
			FontMetrics arrowFm = arrowTextFontMetrics();
			String sql = operatorContentBoundsSql(null).replace(
					"select id_explain_plan_property,",
					"select id_explain_plan_property, coalesce(operator_display_number, id_explain_plan_property) as operator_display_number,");
			sql = sql.replace("from explain_plan_operator_annotations\n",
					", coalesce(workers_fontmetrics_width, 0) as workers_fontmetrics_width\n"
							+ ", coalesce(workers_fontmetrics_height, 0) as workers_fontmetrics_height\n"
							+ ", case when exists (select 1 from explain_plan_operator_show_workers as EPOSW\n"
							+ "    where EPOSW.id_explain_plan = explain_plan_operator_annotations.id_explain_plan\n"
							+ "    and EPOSW.id_explain_plan_property = explain_plan_operator_annotations.id_explain_plan_property)\n"
							+ "  then 1 else 0 end as workers_expanded\n"
							+ "from explain_plan_operator_annotations\n");
			JsonArray rows = Database.rows(sql);
			List<PaintedOp> ops = new ArrayList<>();
			if (rows == null) {
				return ops;
			}
			for (int i = 0; i < rows.size(); i++) {
				JsonObject row = (JsonObject) rows.get(i);
				Rectangle bounds = computeOperatorContentBounds(row, labelFm, arrowFm);
				if (bounds == null) {
					continue;
				}
				if (metric(row, "workers_expanded") == 1) {
					int workerW = metric(row, "workers_fontmetrics_width");
					int workerH = metric(row, "workers_fontmetrics_height");
					if (workerW > 0 && workerH > 0) {
						int wx = GRAPH_LEFT_MARGIN + row.getInteger("box_left");
						int wy = GRAPH_TOP_MARGIN + row.getInteger("box_top");
						bounds = bounds.union(new Rectangle(wx, wy, workerW, workerH));
					}
				}
				int id = row.getInteger("id_explain_plan_property");
				int display = metric(row, "operator_display_number");
				if (display <= 0) {
					display = id;
				}
				double center = row.getInteger("box_left") + (row.getInteger("box_right") - row.getInteger("box_left")) / 2.0;
				ops.add(new PaintedOp(id, display, center, bounds));
			}
			return ops;
		} finally {
			idExplainPlan = previous;
		}
	}

	/** One line per operator: number, parent number, depth, painted bounds, box bounds. */
	List<String> topCenterLayoutDump(int planId) {
		List<PaintedOp> ops = loadPaintedOperators(planId);
		Map<Integer, Integer> display = new HashMap<>();
		for (PaintedOp op : ops) {
			display.put(op.id, op.displayNumber);
		}
		JsonArray rows = Database.rows("select id_explain_plan_property, parent_id_explain_plan_property, x_cart\n"
				+ ", box_left, box_right, box_top, box_bottom, column_boundary_left, column_boundary_right\n"
				+ "from explain_plan_operator_annotations where id_explain_plan = " + planId + ";");
		Map<Integer, JsonObject> byId = new HashMap<>();
		if (rows != null) {
			for (int i = 0; i < rows.size(); i++) {
				JsonObject row = (JsonObject) rows.get(i);
				byId.put(row.getInteger("id_explain_plan_property"), row);
			}
		}
		List<String> lines = new ArrayList<>();
		for (PaintedOp op : ops) {
			JsonObject row = byId.get(op.id);
			Integer parent = row == null || row.get("parent_id_explain_plan_property") == null
					? null : row.getInteger("parent_id_explain_plan_property");
			lines.add("op " + op.displayNumber + " parent " + (parent == null ? "-" : display.get(parent))
					+ " depth " + (row == null ? -1 : row.getInteger("x_cart"))
					+ " painted x " + op.bounds.x + ".." + (op.bounds.x + op.bounds.width)
					+ " y " + op.bounds.y + ".." + (op.bounds.y + op.bounds.height)
					+ " box x " + (row == null ? -1 : row.getInteger("box_left")) + ".."
					+ (row == null ? -1 : row.getInteger("box_right"))
					+ " col x " + (row == null ? -1 : row.getInteger("column_boundary_left")) + ".."
					+ (row == null ? -1 : row.getInteger("column_boundary_right")));
		}
		return lines;
	}

	/**
	 * Adjacent leaf siblings (same parent, consecutive) whose painted bounds are
	 * further apart than {@code maxGap} pixels.
	 */
	List<String> topCenterSiblingGapMessages(int planId, int maxGap) {
		List<PaintedOp> ops = loadPaintedOperators(planId);
		Map<Integer, PaintedOp> byId = new HashMap<>();
		for (PaintedOp op : ops) {
			byId.put(op.id, op);
		}
		JsonArray rows = Database.rows("select id_explain_plan_property, parent_id_explain_plan_property, y_cart\n"
				+ ", (select count(*) from explain_plan_operator_annotations as C\n"
				+ "   where C.id_explain_plan = P.id_explain_plan\n"
				+ "   and C.parent_id_explain_plan_property = P.id_explain_plan_property) as child_count\n"
				+ "from explain_plan_operator_annotations as P where id_explain_plan = " + planId
				+ " order by parent_id_explain_plan_property, y_cart;");
		List<String> messages = new ArrayList<>();
		if (rows == null) {
			return messages;
		}
		JsonObject previous = null;
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			if (row.get("parent_id_explain_plan_property") == null) {
				previous = null;
				continue;
			}
			if (previous != null
					&& previous.get("parent_id_explain_plan_property") != null
					&& previous.getInteger("parent_id_explain_plan_property")
							== row.getInteger("parent_id_explain_plan_property")
					&& metric(previous, "child_count") == 0 && metric(row, "child_count") == 0) {
				PaintedOp a = byId.get(previous.getInteger("id_explain_plan_property"));
				PaintedOp b = byId.get(row.getInteger("id_explain_plan_property"));
				if (a != null && b != null) {
					int space = b.bounds.x - (a.bounds.x + a.bounds.width);
					if (space > maxGap) {
						messages.add("operators " + a.displayNumber + " and " + b.displayNumber
								+ " are " + space + "px apart (max " + maxGap + ")");
					}
				}
			}
			previous = row;
		}
		return messages;
	}

	/** Overlap descriptions for the current top/center geometry, empty when none. */
	List<String> topCenterOverlapMessages(int planId) {
		List<PaintedOp> ops = loadPaintedOperators(planId);
		List<String> messages = new ArrayList<>();
		for (int i = 0; i < ops.size(); i++) {
			for (int j = i + 1; j < ops.size(); j++) {
				Rectangle hit = ops.get(i).bounds.intersection(ops.get(j).bounds);
				if (hit.width <= 1 || hit.height <= 1) {
					continue;
				}
				messages.add("operators " + ops.get(i).displayNumber + " and " + ops.get(j).displayNumber
						+ " overlap by " + hit.width + "x" + hit.height);
			}
		}
		return messages;
	}

	/**
	 * Font metrics, box sizes, and orientation remap for a plan already ingested
	 * by {@link #buildPlanData(int, String)}.
	 */
	void layoutIngestedPlan(int planId) {
		layoutIngestedPlan(planId, PlanLayoutOrientation.TOP_CENTER);
	}

	void layoutIngestedPlan(int planId, PlanLayoutOrientation orientation) {
		setIDExplainPlan(planId);
		preferredPlanLayout = orientation;
		this.planLayoutOrientation = preferredPlanLayout;
		relayoutPlanGeometry(planId);
		geometryPlanLayout = orientation;
		updateButtonsToEnable(planId);
		generateParallelLeadersAnnotationsData(planId);
		updateLineThicknessTextData(planId);
		copyPropertiesForSouth(planId);
		copyPropertiesForWorkers(planId);
		copyPropertiesForParallelLeaders(planId);
		calculatePercentagesBetweenWorkersAndParallelLeaders(planId);
		setHighlightFlagsFromWorkerAndParallelLeaderPercentageStrings(planId);
		updateWorkerLabelStrings(planId);
		updateParallelLeaderLabelStrings(planId);
		updateFontMetricsNorthOptionsWidthAndHeight(planId);
		updateFontMetricsSouthWidthAndHeight(planId);
		updateFontMetricsArrowOptionsWidthAndHeight(planId);
		updateFontMetricWorkersWidthAndHeight(planId);
		updateFontMetricParallelLeadersWidthAndHeight(planId);
		copyPercentageByForNorth1(planId);
		copyLineThicknessByForArrow(planId);
		updateOperatorWarningTags(planId);
		updatePerColumnOperatorAndWorkerWidths(planId);
		updatePerRowOperatorAndWorkerHeights(planId);
		applyPixelPlanLayoutOrientation(planId);
	}

	/** Test hook: set the zoom used by withZoom() without touching tabs or preferences. */
	void setZoomPercentageForTest(int percent) {
		this.intZoomPercentage = percent;
	}

	int graphLeftMarginForTest() {
		return GRAPH_LEFT_MARGIN;
	}

	int graphTopMarginForTest() {
		return GRAPH_TOP_MARGIN;
	}

	/** Test hook: paint the operators of a laid-out plan onto the given graphics. */
	void paintOperatorsForTest(Graphics2D g, int planId) {
		drawOperations(g, planId);
	}

	/** Show every operator that has worker rows, then lay the diagram out again. */
	void expandWorkersAndLayout(int planId) {
		Database.dml("insert into explain_plan_operator_show_workers (id_explain_plan, id_explain_plan_property)\n"
				+ "select distinct W.id_explain_plan, W.id_explain_plan_property\n"
				+ "from explain_plan_operator_workers as W\n"
				+ "where W.id_explain_plan = " + planId + "\n"
				+ "and not exists (\n"
				+ "  select 1 from explain_plan_operator_show_workers as S\n"
				+ "  where S.id_explain_plan = W.id_explain_plan\n"
				+ "  and S.id_explain_plan_property = W.id_explain_plan_property\n"
				+ ");");
		updateFontMetricWorkersWidthAndHeight(planId);
		updateFontMetricParallelLeadersWidthAndHeight(planId);
		updatePerColumnOperatorAndWorkerWidths(planId);
		updatePerRowOperatorAndWorkerHeights(planId);
		applyPixelPlanLayoutOrientation(planId);
	}

	/** Font-metric column, or 0 when the cell is null. */
	private static int metric(JsonObject row, String key) {
		Object value = row.get(key);
		if (value instanceof Number) {
			return Math.max(0, ((Number) value).intValue());
		}
		return 0;
	}

	/**
	 * After top-root remap, lay out each {@code y_cart} column at the max north/south
	 * /arrow width of operators in that column only — not remapped row heights (stacked
	 * line counts) and not a plan-wide max.
	 */
	private void packTopRootColumnsByLabelWidth(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, y_cart, box_left, box_right, box_top\n"
						+ ", coalesce(box_width, 0) as stored_box_width, coalesce(box_height, 0) as stored_box_height\n"
						+ ", coalesce(north_1_fontmetrics_width, 0) as north_w\n"
						+ ", coalesce(south_1_fontmetrics_width, 0) as s1\n"
						+ ", coalesce(south_2_fontmetrics_width, 0) as s2\n"
						+ ", coalesce(south_3_fontmetrics_width, 0) as s3\n"
						+ ", coalesce(south_4_fontmetrics_width, 0) as s4\n"
						+ ", coalesce(south_5_fontmetrics_width, 0) as s5\n"
						+ ", coalesce(arrow_text_fontmetrics_width, 0) as arrow_w\n"
						+ ", coalesce(warning_tags_fontmetrics_width, 0) as warn_w\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "order by y_cart, id_explain_plan_property;");
		if (rows == null || rows.isEmpty()) {
			return;
		}
		int pad = Math.max(8, withZoom(8));
		int arrowGap = Math.max(2, withZoom(2));
		int columnGap = Math.max(pad, withZoomSpacing(HORIZONTAL_SPACE) / 2);

		class ColOp {
			final int id;
			final int yCart;
			final int boxLeft;
			final int boxRight;
			final int boxTop;
			final int boxWidth;
			final int boxHeight;
			final int labelW;
			final int arrowW;

			ColOp(JsonObject row) {
				id = row.getInteger("id_explain_plan_property");
				yCart = row.getInteger("y_cart");
				boxLeft = row.getInteger("box_left");
				boxRight = row.getInteger("box_right");
				boxTop = row.getInteger("box_top");
				// The 90-degree remap stored the pre-rotation height in box_width and the
				// pre-rotation width (worker text included) in box_height. Swap them back.
				int storedW = row.getInteger("stored_box_width");
				int storedH = row.getInteger("stored_box_height");
				boxWidth = Math.max(1, storedH > 0 ? storedH : boxRight - boxLeft);
				boxHeight = Math.max(1, storedW > 0 ? storedW : boxWidth);
				int w = Math.max(row.getInteger("north_w"),
						Math.max(row.getInteger("s1"),
								Math.max(row.getInteger("s2"),
										Math.max(row.getInteger("s3"),
												Math.max(row.getInteger("s4"), row.getInteger("s5"))))));
				labelW = Math.max(w, row.getInteger("warn_w"));
				arrowW = row.getInteger("arrow_w");
			}

			int leftReach() {
				int halfBox = boxWidth / 2;
				int halfLabel = (labelW + 1) / 2;
				return Math.max(halfBox, halfLabel);
			}

			int rightReach() {
				int halfBoxRight = boxWidth - boxWidth / 2;
				int halfLabel = (labelW + 1) / 2;
				// Arrow mass/rows text sits to the right of the box in top-root layouts.
				return Math.max(halfLabel, halfBoxRight + arrowGap + arrowW);
			}
		}

		Map<Integer, List<ColOp>> byColumn = new HashMap<>();
		List<Integer> columnOrder = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			ColOp op = new ColOp((JsonObject) rows.get(i));
			List<ColOp> band = byColumn.get(op.yCart);
			if (band == null) {
				band = new ArrayList<>();
				byColumn.put(op.yCart, band);
				columnOrder.add(op.yCart);
			}
			band.add(op);
		}
		columnOrder.sort(Integer::compareTo);

		StringBuilder sql = new StringBuilder("begin transaction;\n");
		int cursor = pad;
		int maxRight = pad;
		for (int yCart : columnOrder) {
			List<ColOp> band = byColumn.get(yCart);
			int colLeftReach = 0;
			int colRightReach = 0;
			for (ColOp op : band) {
				colLeftReach = Math.max(colLeftReach, op.leftReach());
				colRightReach = Math.max(colRightReach, op.rightReach());
			}
			int colWidth = Math.max(1, colLeftReach + colRightReach);
			int colLeft = cursor;
			int colRight = cursor + colWidth;
			int center = colLeft + colLeftReach;
			for (ColOp op : band) {
				int newLeft = center - op.boxWidth / 2;
				int newRight = newLeft + op.boxWidth;
				sql.append("update explain_plan_operator_annotations set\n")
						.append("box_left = ").append(newLeft)
						.append(", box_right = ").append(newRight)
						.append(", box_bottom = ").append(op.boxTop + op.boxHeight)
						.append(", box_width = ").append(op.boxWidth)
						.append(", box_height = ").append(op.boxHeight)
						.append(", column_boundary_left = ").append(colLeft)
						.append(", column_boundary_right = ").append(colRight)
						.append("\nwhere id_explain_plan = ").append(intIDExplainPlan)
						.append(" and id_explain_plan_property = ").append(op.id).append(";\n");
			}
			maxRight = colRight;
			cursor = colRight + columnGap;
		}
		sql.append("update explain_plan_operator_annotations set\n")
				.append("column_boundary_right = max(column_boundary_right, ").append(maxRight + pad).append(")\n")
				.append("where id_explain_plan = ").append(intIDExplainPlan).append(";\n");
		sql.append("commit;\n");
		Database.dml(sql.toString());
	}

	/** Recompute abstract carts for the current preferred orientation (no JSON rebuild). */
	private void relayoutPlanGeometry(int intIDExplainPlan) {
		generateInitialCartesianData(intIDExplainPlan);
		updateLayout(intIDExplainPlan);
		applyAbstractPlanLayoutPacking(intIDExplainPlan);
	}

	// Update explain_plan data, like
	// total time, ram used, disk used, verbose_setting
	// from explain_plan_operator_annotations
	// total cost is not calculated, b/c the plan data should have it
	// verbose setting is enabled if there are any actual row values (i.e., non sort values)
	public void setVerboseSetting(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		strSQL = "update explain_plan_generated_values as EPGV set\n"
			+ "verbose_setting = case when exists(select * from explain_plan_operator_workers where id_explain_plan = EPGV.id_explain_plan and actual_rows is not null) then 1 else 0 end\n"
			+ "where id_explain_plan = " + intIDExplainPlan + "\n"
			+ ";\n";
		//+ ", verbose_setting = (select case when exists(select * from explain_plan_operator_workers where id_explain_plan = EP.id_explain_plan) then 1 else 0 end)\n"
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}
	
	public void setTotalExecutionTimeSlider(int idExplainPlan) {
		// Off-screen Compare Plans generation must not touch the shared Sliders dockable.
		if (suppressDiagramBusyCursor) {
			return;
		}
		refreshAllSliderPanels(idExplainPlan);
		applySliderTypeForPlan(SliderPanel.SLIDER_TYPE_TIME);
	}
	
	public void setTotalExecutionCostSlider(int idExplainPlan) {
		// Off-screen Compare Plans generation must not touch the shared Sliders dockable.
		if (suppressDiagramBusyCursor) {
			return;
		}
		refreshAllSliderPanels(idExplainPlan);
		applySliderTypeForPlan(SliderPanel.SLIDER_TYPE_COST);
	}

	private void refreshAllSliderPanels(int idExplainPlan) {
		for (SliderPanel sliderPanel : findSliderPanelsInSelectedTab()) {
			Integer fixed = sliderPanel.getFixedSliderType();
			if (fixed == null || fixed.intValue() == SliderPanel.SLIDER_TYPE_TIME) {
				sliderPanel.setPlanTotalTimeMs(idExplainPlan);
			}
			if (fixed == null || fixed.intValue() == SliderPanel.SLIDER_TYPE_COST) {
				sliderPanel.setPlanTotalCost(idExplainPlan);
			}
			sliderPanel.refreshComponents();
		}
	}

	private SliderPanel findSliderPanelInSelectedTab() {
		List<SliderPanel> panels = findSliderPanelsInSelectedTab();
		if (panels.isEmpty()) {
			return null;
		}
		int type = getSliderType();
		for (SliderPanel panel : panels) {
			Integer fixed = panel.getFixedSliderType();
			if (fixed != null && fixed.intValue() == type) {
				return panel;
			}
		}
		for (SliderPanel panel : panels) {
			if (panel.getFixedSliderType() == null) {
				return panel;
			}
		}
		return panels.get(0);
	}

	private List<SliderPanel> findSliderPanelsInSelectedTab() {
		List<SliderPanel> panels = new ArrayList<>();
		DiagramDockingPanel diagram = findEnclosingDiagramDockingPanel();
		if (diagram != null) {
			return diagram.getSliderPanels();
		}
		Container ancestor = getParent();
		while (ancestor != null) {
			collectComponentsOfType(ancestor, SliderPanel.class, panels);
			if (!panels.isEmpty()) {
				return panels;
			}
			ancestor = ancestor.getParent();
		}
		if (objCurrentPlanTabs != null) {
			Component selected = objCurrentPlanTabs.getSelectedComponent();
			if (selected instanceof Container) {
				collectComponentsOfType((Container) selected, SliderPanel.class, panels);
			}
		}
		return panels;
	}

	private DiagramDockingPanel findEnclosingDiagramDockingPanel() {
		Container ancestor = getParent();
		while (ancestor != null) {
			if (ancestor instanceof DiagramDockingPanel docking) {
				return docking;
			}
			ancestor = ancestor.getParent();
		}
		return null;
	}

	private static <T> void collectComponentsOfType(Container root, Class<T> type, List<T> out) {
		if (type.isInstance(root)) {
			out.add(type.cast(root));
		}
		for (Component child : root.getComponents()) {
			if (child instanceof Container container) {
				collectComponentsOfType(container, type, out);
			}
		}
	}
	
/*
*/
	
	public void updateRowAndMassCalculations(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strRetrieveSQL;
		String strSQL = "";
		JsonArray jsnRows;
		JsonObject jsnRow;
		boolean bolShowTiming = false;
		// both bolConcatenateSQL and bolUseTransaction need to be false, otherwise we seem to lose some worker values
		boolean bolConcatenateSQL = true; // trying out "true"
		boolean bolUseTransaction = true;
		
		// calculate worker info based on explain_plans.verbose_setting, parallel operators between 'Gather' / 'Gather Merge'
		// and non-parallel operators, 	
		strSQL += "with cteParallelOperators as (" +
				"  select 'Aggregate' as op_name\n" +
				"  union select 'Append'\n" +
				"  union select 'Bitmap Heap Scan'\n" +
				"  union select 'Bitmap Index Scan'\n" +
				"  union select 'Gather'\n" +
				"  union select 'Gather Merge'\n" + 
				"  union select 'Hash'\n" +
				"  union select 'Hash Join'\n" +
				"  union select 'Index Only Scan'\n" +
				"  union select 'Index Scan'\n" +
				"  union select 'Materialize'\n" +
				"  union select 'Memoize'\n" +
				"  union select 'Merge Append'\n" +
				"  union select 'Merge Join'\n" +
				"  union select 'Nested Loop'\n" +
				"  union select 'Seq Scan'\n" +
				"  union select 'Sort'\n" +
				")\n" + 
				", cteGatherAncestorWorkers as (\n" +
				"  select id_explain_plan, id_explain_plan_property\n" + 
				"  , case when node_type in ('Gather', 'Gather Merge') then id_explain_plan_property else 0 end as id_gather_ancestor_workers_planned\n" + 
				"  , case when node_type in ('Gather', 'Gather Merge') then workers_planned else null end as gather_ancestor_workers_planned\n" + 
				"  , case when node_type in ('Gather', 'Gather Merge') then id_explain_plan_property else 0 end as id_gather_ancestor_workers_launched\n" + 
				"  , case when node_type in ('Gather', 'Gather Merge') then workers_launched else null end as gather_ancestor_workers_launched\n" + 
				"  , case when not " + parallelSafeNodeTypeSql("node_type") + " then id_explain_plan_property else 0 end as id_block_summing\n" +
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  where parent_id_explain_plan_property = -1\n" + 
				"  and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"  UNION ALL\n" + 
				"  select T.id_explain_plan, T.id_explain_plan_property\n" + 
				"  , case when T.node_type in ('Gather', 'Gather Merge') then T.id_explain_plan_property else A.id_gather_ancestor_workers_planned end\n" + 
				"  , case when T.node_type in ('Gather', 'Gather Merge') then T.workers_planned else A.gather_ancestor_workers_planned end\n" + 
				"  , case when T.node_type in ('Gather', 'Gather Merge') then T.id_explain_plan_property else A.id_gather_ancestor_workers_launched end\n" + 
				"  , case when T.node_type in ('Gather', 'Gather Merge') then T.workers_launched else A.gather_ancestor_workers_launched end\n" + 
				"  , case when not " + parallelSafeNodeTypeSql("T.node_type") + " then T.id_explain_plan_property else A.id_block_summing end\n" +
				"  from explain_plan_operator_annotations as T\n" + 
				"  inner join cteGatherAncestorWorkers as A on T.parent_id_explain_plan_property = A.id_explain_plan_property\n" + 
				"    and T.id_explain_plan = A.id_explain_plan\n" + 
				")\n" + 
				", cteWorkersAndBlockers as (\n" + 
				"  select\n" + 
				"  id_explain_plan\n" + 
				"  ,id_explain_plan_property\n" + 
				"  ,id_gather_ancestor_workers_planned\n" + 
				"  ,id_gather_ancestor_workers_launched\n" + 
				"  ,id_block_summing\n" + 
				"  ,gather_ancestor_workers_planned\n" + 
				"  ,gather_ancestor_workers_launched\n" + 
				"  from cteGatherAncestorWorkers\n" + 
				")\n" + 
				"update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"(ancestor_workers_planned, ancestor_workers_launched) = (select\n" + 
				"  case when CTE.id_block_summing < CTE.id_gather_ancestor_workers_planned then CTE.gather_ancestor_workers_planned else null end\n" + 
				"  ,case when CTE.id_block_summing < CTE.id_gather_ancestor_workers_launched then CTE.gather_ancestor_workers_launched else null end\n" +
				"  from cteWorkersAndBlockers as CTE\n" + 
				"  where SET_EPOA.id_explain_plan = CTE.id_explain_plan\n" + 
				"    and SET_EPOA.id_explain_plan_property = CTE.id_explain_plan_property\n" + 
				");\n" + 
				"update explain_plan_operator_annotations set\n" +
				"ancestor_workers_planned = null\n" +
				",ancestor_workers_launched = null\n" +
				"where node_type in ('Gather', 'Gather Merge')\n" +
				"and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// set explain_plan_operator_annotations.exact_actual_worker_count to # of workers if verbose_setting = 1
		// used by "~#### rows removed by filter"; might be used by other operators
		strSQL += "update explain_plan_operator_annotations as SET_EPOA set\n" +
				"exact_actual_worker_count = (select count(*) from explain_plan_operator_workers where id_explain_plan = SET_EPOA.id_explain_plan and id_explain_plan_property = SET_EPOA.id_explain_plan_property and actual_rows is not null)\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and exists (select * from explain_plan_generated_values where id_explain_plan = " + intIDExplainPlan + " and verbose_setting = 1)\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// actual_rows is not correct if there are parallel workers
		// so, sum the worker rows for the current operator
		// Setting analyze true and verbose false cause explains plan to omit worker actual rows.
		// explain_plans.verbose_setting is 1 if _any_ workers exist.
		// So, when verbose_setting = 0, sum_workers_actual_rows will be null, resulting in estimates
		// When verbose_setting = 1, if sum_workers_actual_rows is null, set it to 0, b/c there are simply no workers for this operator.
		strSQL += "with cteEPOW as (\n" +
				"  select EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" +
				"  , EPOW.actual_rows\n" +
				"  from explain_plan_operator_workers as EPOW\n" + 
				"  inner join explain_plan_operator_annotations as EPOA on EPOW.id_explain_plan = EPOA.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				")\n" + 
				"update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"(sum_workers_actual_rows) = (select\n" +
				"  sum(cteEPOW.actual_rows)\n" +
				"  from cteEPOW\n" + 
				"  where SET_EPOA.id_explain_plan = cteEPOW.id_explain_plan\n" +
				"    and SET_EPOA.id_explain_plan_property = cteEPOW.id_explain_plan_property\n" + 
				"    and SET_EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"    and SET_EPOA.ancestor_workers_launched is not null\n" +
				");\n" +
				"update explain_plan_operator_annotations as SET_EPOA set\n" +
				"sum_workers_actual_rows = 0\n" +
				"where exists(select * from explain_plan_generated_values where verbose_setting = 1 and id_explain_plan = SET_EPOA.id_explain_plan)\n" +
				"and sum_workers_actual_rows is null\n" +
				"and ancestor_workers_launched is not null\n" +
				"and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// set row calculations
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"actual_rows_plus_sum_workers_actual_rows = actual_rows + sum_workers_actual_rows\n" +
				",actual_rows_times_ancestor_workers_planned = actual_rows * (1 + ancestor_workers_planned)\n" +
				",actual_rows_times_ancestor_workers_launched = actual_rows * (1 + ancestor_workers_launched)\n" +
				",plan_rows_times_ancestor_workers_planned = plan_rows * (1 + ancestor_workers_planned)\n" +
				",plan_rows_times_ancestor_workers_launched = plan_rows * (1 + ancestor_workers_launched)\n" +
				",rows_removed_by_filter_times_ancestor_workers_planned = rows_removed_by_filter * (1 + ancestor_workers_planned)\n" +
				",rows_removed_by_filter_times_ancestor_workers_launched = rows_removed_by_filter * (1 + ancestor_workers_launched)\n" +
				",rows_removed_by_filter_times_exact_actual_worker_count = rows_removed_by_filter * (1 + exact_actual_worker_count)\n" +
				",rows_removed_by_join_filter_times_ancestor_workers_planned = rows_removed_by_join_filter * (1 + ancestor_workers_planned)\n" +
				",rows_removed_by_join_filter_times_ancestor_workers_launched = rows_removed_by_join_filter * (1 + ancestor_workers_launched)\n" +
				",rows_removed_by_join_filter_times_exact_actual_worker_count = rows_removed_by_join_filter * (1 + exact_actual_worker_count)\n" +
				",rows_removed_by_index_recheck_times_ancestor_workers_planned = rows_removed_by_index_recheck * (1 + ancestor_workers_planned)\n" +
				",rows_removed_by_index_recheck_times_ancestor_workers_launched = rows_removed_by_index_recheck * (1 + ancestor_workers_launched)\n" +
				",rows_removed_by_index_recheck_times_exact_actual_worker_count = rows_removed_by_index_recheck * (1 + exact_actual_worker_count)\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		
		// set data mass calculations
		strSQL += "update explain_plan_operator_annotations set\n" +
				"actual_mass_times_sum_workers_actual_rows = plan_width * actual_rows_plus_sum_workers_actual_rows\n" +
				",actual_mass_times_ancestor_workers_planned = plan_width * actual_rows_times_ancestor_workers_planned\n" +
				",actual_mass_times_ancestor_workers_launched = plan_width * actual_rows_times_ancestor_workers_launched\n" +
				",estimated_mass_times_ancestor_workers_planned = plan_width * plan_rows_times_ancestor_workers_planned\n" +
				",estimated_mass_times_ancestor_workers_launched = plan_width * plan_rows_times_ancestor_workers_launched\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// PEV2 Tier 1: totals = per-loop metric × Actual Loops (see Pev2Metrics.revisedRows).
		// Do not also × (1+workers): parallel plans already fold workers into Actual Loops.
		// Intermediate worker-scaled columns above are retained for PEPS parallel UI only.
		// loops helper: null/blank → 1; explicit 0 (never executed) stays 0.
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"total_actual_rows = case\n" +
				"  when actual_rows is null or trim(actual_rows) = '' then null\n" +
				"  else cast(round(\n" +
				"    cast(actual_rows as real) * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n" +
				"  ) as integer)\n" +
				"end\n" +
				// Never-executed operators (loops 0) keep the planner's estimate, like pev2
				",total_estimated_rows = case\n" +
				"  when plan_rows is null or trim(plan_rows) = '' then null\n" +
				"  else cast(round(\n" +
				"    cast(plan_rows as real) * coalesce(nullif(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 0), 1)\n" +
				"  ) as integer)\n" +
				"end\n" +
				",total_rows_removed_by_filter = case\n" +
				"  when rows_removed_by_filter is null or trim(rows_removed_by_filter) = '' then null\n" +
				"  else cast(round(\n" +
				"    cast(rows_removed_by_filter as real) * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n" +
				"  ) as integer)\n" +
				"end\n" +
				",total_rows_removed_by_join_filter = case\n" +
				"  when rows_removed_by_join_filter is null or trim(rows_removed_by_join_filter) = '' then null\n" +
				"  else cast(round(\n" +
				"    cast(rows_removed_by_join_filter as real) * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n" +
				"  ) as integer)\n" +
				"end\n" +
				",total_rows_removed_by_index_recheck = case\n" +
				"  when rows_removed_by_index_recheck is null or trim(rows_removed_by_index_recheck) = '' then null\n" +
				"  else cast(round(\n" +
				"    cast(rows_removed_by_index_recheck as real) * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n" +
				"  ) as integer)\n" +
				"end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// PEV2: multi-loop row totals are averages×loops → approximate (tilde in pev2 UI)
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"total_actual_rows_is_exact = case\n" +
				"  when actual_loops is null or trim(actual_loops) = '' then 1\n" +
				"  when cast(actual_loops as real) <= 1 then 1\n" +
				"  else 0\n" +
				"end\n" +
				",total_rows_removed_by_filter_is_exact = case\n" +
				"  when total_rows_removed_by_filter is null then 1\n" +
				"  when actual_loops is null or trim(actual_loops) = '' or cast(actual_loops as real) <= 1 then 1\n" +
				"  else 0\n" +
				"end\n" +
				",total_rows_removed_by_join_filter_is_exact = case\n" +
				"  when total_rows_removed_by_join_filter is null then 1\n" +
				"  when actual_loops is null or trim(actual_loops) = '' or cast(actual_loops as real) <= 1 then 1\n" +
				"  else 0\n" +
				"end\n" +
				",total_rows_removed_by_index_recheck_is_exact = case\n" +
				"  when total_rows_removed_by_index_recheck is null then 1\n" +
				"  when actual_loops is null or trim(actual_loops) = '' or cast(actual_loops as real) <= 1 then 1\n" +
				"  else 0\n" +
				"end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and total_actual_rows is not null\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// Mass from PEV2-aligned row totals × plan_width
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"actual_data_size_bytes = case when total_actual_rows is null or plan_width is null or trim(plan_width) = '' then null else total_actual_rows * cast(plan_width as real) end\n" +
				",estimated_data_size_bytes = case when total_estimated_rows is null or plan_width is null or trim(plan_width) = '' then null else total_estimated_rows * cast(plan_width as real) end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// Mass exactness tracks row exactness (same loops rule)
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"total_actual_mass_is_exact = total_actual_rows_is_exact\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and actual_data_size_bytes is not null\n" +
				";\n";

		if (bolUseTransaction == true) { strSQL = "begin transaction;\n" + strSQL + "commit;\n"; }

		if (bolShowSQL == true) { System.out.println(strSQL); }

		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		if (bolShowTiming == true) { System.out.println("after setExclusiveTimeForPLAndWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
	}

	/**
	 * PEV2 Tier 2: set {@code revised_actual_*_time_ms} and overwrite
	 * {@code exclusive_time_ms} to match dalibo/pev2 {@code calculateExclusives}:
	 * {@code revised = actual_time * loops / (ancestor_workers_launched + 1)},
	 * {@code exclusive = max(0, revised - sum(child revised))} excluding InitPlan
	 * children (unless the parent is Result).
	 *
	 * <p>Runs after {@link #updateRowAndMassCalculations} so ancestor worker counts
	 * exist. Leaves PEPS {@code parallel_leader_exclusive_time_ms} untouched for
	 * the worker UI.
	 */
	public void applyPev2ExclusiveTiming(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL = "";

		Database.ensureExplainPlanOperatorAnnotationsPev2Columns();

		// Revised inclusive times (Pev2Metrics.revisedTotalTimeMs)
		strSQL += "update explain_plan_operator_annotations set\n"
				+ "revised_actual_total_time_ms = case\n"
				+ "  when actual_total_time_ms is null then null\n"
				+ "  else actual_total_time_ms\n"
				+ "    * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n"
				+ "    / (coalesce(ancestor_workers_launched, 0) + 1)\n"
				+ "end\n"
				+ ",revised_actual_startup_time_ms = case\n"
				+ "  when actual_startup_time_ms is null then null\n"
				+ "  else actual_startup_time_ms\n"
				+ "    * coalesce(cast(case when actual_loops is null or trim(actual_loops) = '' then null else actual_loops end as real), 1)\n"
				+ "    / (coalesce(ancestor_workers_launched, 0) + 1)\n"
				+ "end\n"
				+ "where id_explain_plan = " + intIDExplainPlan + ";\n";

		// Exclusive = revised − Σ child revised (skip InitPlan children unless parent is Result)
		strSQL += "update explain_plan_operator_annotations as PARENT set\n"
				+ "exclusive_time_ms = case\n"
				+ "  when PARENT.revised_actual_total_time_ms is null then PARENT.exclusive_time_ms\n"
				+ "  else max(0,\n"
				+ "    PARENT.revised_actual_total_time_ms - coalesce((\n"
				+ "      select sum(CHILD.revised_actual_total_time_ms)\n"
				+ "      from explain_plan_operator_annotations as CHILD\n"
				+ "      where CHILD.id_explain_plan = PARENT.id_explain_plan\n"
				+ "        and CHILD.parent_id_explain_plan_property = PARENT.id_explain_plan_property\n"
				+ "        and (\n"
				+ "          coalesce(CHILD.parent_relationship, '') <> 'InitPlan'\n"
				+ "          or PARENT.node_type = 'Result'\n"
				+ "        )\n"
				+ "    ), 0)\n"
				+ "  )\n"
				+ "end\n"
				+ "where PARENT.id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and PARENT.id_explain_plan_property <> -1;\n";

		// Synthetic root keeps full execution time when present
		strSQL += "update explain_plan_operator_annotations as EPOA set\n"
				+ "exclusive_time_ms = (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan)\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property = -1\n"
				+ "and exists(select 1 from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan and execution_time_ms is not null);\n";

		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}

	/**
	 * PEV2 Tier 3a: exclusive cost and exclusive buffer/IO block counts
	 * ({@code calculateExclusives} cost part + {@code calculateBuffersIOExclusives}).
	 * Subplan children ({@code subplan_name} set) are excluded from the child sum
	 * for buffers, matching pev2. Stores results in {@code exclusive_*_blocks}
	 * columns (annotations have no {@code disk_pages}/{@code ram_pages}).
	 */
	public void applyPev2ExclusiveCostAndBuffers(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL = "";

		// Older DBs / hot reloads may not have run schema ensure yet
		Database.ensureExplainPlanOperatorAnnotationsPev2Columns();

		// Exclusive cost = total_cost − Σ child total_cost (clamp at 0).
		// Commit this alone so Cost % still works if a later buffer UPDATE fails.
		strSQL = "update explain_plan_operator_annotations as PARENT set\n"
				+ "exclusive_cost = case\n"
				+ "  when PARENT.total_cost is null or trim(PARENT.total_cost) = '' then null\n"
				+ "  else max(0,\n"
				+ "    cast(PARENT.total_cost as real) - coalesce((\n"
				+ "      select sum(cast(CHILD.total_cost as real))\n"
				+ "      from explain_plan_operator_annotations as CHILD\n"
				+ "      where CHILD.id_explain_plan = PARENT.id_explain_plan\n"
				+ "        and CHILD.parent_id_explain_plan_property = PARENT.id_explain_plan_property\n"
				+ "        and CHILD.total_cost is not null and trim(CHILD.total_cost) <> ''\n"
				+ "    ), 0)\n"
				+ "  )\n"
				+ "end\n"
				+ "where PARENT.id_explain_plan = " + intIDExplainPlan + ";\n";
		// Keep max_total_cost fresh for Cost % (pev2 uses max of Total Cost)
		strSQL += "update explain_plan_generated_values as EPGV set\n"
				+ "max_total_cost = (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPGV.id_explain_plan)\n"
				+ ",sum_total_costs = (select sum(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPGV.id_explain_plan)\n"
				+ "where EPGV.id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		strSQL = "";
		String[] blockCols = {
				"shared_hit_blocks", "shared_read_blocks", "shared_dirtied_blocks", "shared_written_blocks",
				"temp_read_blocks", "temp_written_blocks",
				"local_hit_blocks", "local_read_blocks", "local_dirtied_blocks", "local_written_blocks"
		};
		for (String col : blockCols) {
			String exclusiveCol = "exclusive_" + col;
			strSQL += "update explain_plan_operator_annotations as PARENT set\n"
					+ exclusiveCol + " = case\n"
					+ "  when PARENT." + col + " is null or trim(PARENT." + col + ") = '' then null\n"
					+ "  else cast(PARENT." + col + " as real) - coalesce((\n"
					+ "    select sum(coalesce(cast(case when CHILD." + col + " is null or trim(CHILD." + col + ") = '' then null else CHILD." + col + " end as real), 0))\n"
					+ "    from explain_plan_operator_annotations as CHILD\n"
					+ "    where CHILD.id_explain_plan = PARENT.id_explain_plan\n"
					+ "      and CHILD.parent_id_explain_plan_property = PARENT.id_explain_plan_property\n"
					+ "      and (CHILD.subplan_name is null or trim(CHILD.subplan_name) = '')\n"
					+ "  ), 0)\n"
					+ "end\n"
					+ "where PARENT.id_explain_plan = " + intIDExplainPlan + ";\n";
		}

		// Note: annotations do not have disk_pages/ram_pages columns (those exist on
		// workers only; the create-table defs are commented out). Exclusive block
		// columns above are the PEV2-aligned storage for buffer exclusives.
		if (strSQL.length() > 0) {
			strSQL = "begin transaction;\n" + strSQL + "commit;\n";
			if (bolShowSQL == true) { System.out.println(strSQL); }
			Database.dml(strSQL);
		}
	}

	/**
	 * PEV2 Tier 3b: {@code fixCteScansDuration} + {@code fixInitPlanUsageDuration}.
	 * Adjusts exclusive_time_ms after the base exclusive calculation.
	 */
	public void applyPev2CteAndInitPlanDurationFixes(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL = "";

		// CTE scan proportional exclusive subtraction (pev2 fixCteScansDuration).
		// CTE definitions: With CTE wrappers or nodes whose subplan_name starts with 'CTE '.
		// Scans: node_type = 'CTE Scan' matched by cte_name.
		strSQL += "update explain_plan_operator_annotations as SCAN set\n"
				+ "exclusive_time_ms = max(0,\n"
				+ "  SCAN.exclusive_time_ms - (\n"
				+ "    select CTE.revised_actual_total_time_ms * SCAN.revised_actual_total_time_ms\n"
				+ "      / nullif((\n"
				+ "        select sum(S2.exclusive_time_ms)\n"
				+ "        from explain_plan_operator_annotations as S2\n"
				+ "        where S2.id_explain_plan = SCAN.id_explain_plan\n"
				+ "          and S2.node_type = 'CTE Scan'\n"
				+ "          and S2.cte_name = SCAN.cte_name\n"
				+ "      ), 0)\n"
				+ "    from explain_plan_operator_annotations as CTE\n"
				+ "    where CTE.id_explain_plan = SCAN.id_explain_plan\n"
				+ "      and CTE.revised_actual_total_time_ms is not null\n"
				+ "      and (\n"
				+ "        (CTE.node_type = 'With CTE' and replace(trim(coalesce(CTE.cte_name,'')), 'as ', '') = SCAN.cte_name)\n"
				+ "        or (CTE.subplan_name is not null and trim(CTE.subplan_name) = 'CTE ' || SCAN.cte_name)\n"
				+ "      )\n"
				+ "    order by CTE.id_explain_plan_property\n"
				+ "    limit 1\n"
				+ "  )\n"
				+ ")\n"
				+ "where SCAN.id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and SCAN.node_type = 'CTE Scan'\n"
				+ "and SCAN.cte_name is not null and trim(SCAN.cte_name) <> ''\n"
				+ "and SCAN.exclusive_time_ms is not null\n"
				+ "and SCAN.revised_actual_total_time_ms is not null\n"
				+ "and exists (\n"
				+ "  select 1 from explain_plan_operator_annotations as CTE\n"
				+ "  where CTE.id_explain_plan = SCAN.id_explain_plan\n"
				+ "    and CTE.revised_actual_total_time_ms is not null\n"
				+ "    and (\n"
				+ "      (CTE.node_type = 'With CTE' and replace(trim(coalesce(CTE.cte_name,'')), 'as ', '') = SCAN.cte_name)\n"
				+ "      or (CTE.subplan_name is not null and trim(CTE.subplan_name) = 'CTE ' || SCAN.cte_name)\n"
				+ "    )\n"
				+ ");\n";

		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// InitPlan usage (pev2 fixInitPlanUsageDuration): Java-side token match for safety.
		applyPev2InitPlanUsageDurationFix(intIDExplainPlan);
	}

	/**
	 * Subtract InitPlan revised duration from non-InitPlan nodes whose filter/conds
	 * reference the InitPlan's {@code $N} return param or subplan name.
	 */
	private void applyPev2InitPlanUsageDurationFix(int intIDExplainPlan) {
		JsonArray initPlans = Database.rows(
				"select id_explain_plan_property, revised_actual_total_time_ms, subplan_name\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and parent_relationship = 'InitPlan'\n"
						+ "and revised_actual_total_time_ms is not null\n"
						+ "and subplan_name is not null and trim(subplan_name) <> ''\n");
		if (initPlans == null || initPlans.size() == 0) {
			return;
		}
		JsonArray nodes = Database.rows(
				"select id_explain_plan_property, exclusive_time_ms, filter, index_cond, hash_cond, parent_relationship\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and exclusive_time_ms is not null\n"
						+ "and exclusive_time_ms > 0\n"
						+ "and coalesce(parent_relationship, '') <> 'InitPlan'\n");
		if (nodes == null || nodes.size() == 0) {
			return;
		}
		StringBuilder updates = new StringBuilder();
		for (int i = 0; i < initPlans.size(); i++) {
			JsonObject ip = (JsonObject) initPlans.get(i);
			String subplan = ip.getString("subplan_name");
			if (subplan == null) {
				continue;
			}
			Double cteDuration = ip.getDouble("revised_actual_total_time_ms");
			if (cteDuration == null) {
				continue;
			}
			String token = Pev2Metrics.initPlanRefToken(subplan);
			if (token == null || token.isEmpty()) {
				continue;
			}
			for (int n = 0; n < nodes.size(); n++) {
				JsonObject node = (JsonObject) nodes.get(n);
				String haystack = ""
						+ nullToEmpty(node.getString("filter")) + " "
						+ nullToEmpty(node.getString("index_cond")) + " "
						+ nullToEmpty(node.getString("hash_cond"));
				if (!haystack.contains(token)) {
					continue;
				}
				Double exclusive = node.getDouble("exclusive_time_ms");
				if (exclusive == null) {
					continue;
				}
				double next = Math.max(0.0, exclusive.doubleValue() - cteDuration.doubleValue());
				updates.append("update explain_plan_operator_annotations set exclusive_time_ms = ")
						.append(next)
						.append(" where id_explain_plan = ").append(intIDExplainPlan)
						.append(" and id_explain_plan_property = ")
						.append(node.get("id_explain_plan_property"))
						.append(";\n");
			}
		}
		if (updates.length() > 0) {
			Database.dml("begin transaction;\n" + updates + "commit;\n");
		}
	}

	public void setPerOperatorTotalsForPLAndWorkers(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL = "";
		boolean bolConcatenateSQL = true; // trying out "true"
		boolean bolUseTransaction = true;
		boolean bolShowTiming = false;

		if (bolShowTiming == true) { System.out.println("before setPerOperatorTotalsForPLAndWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		// the next "copy startup" block is not needed b/c the PL is not the same as
		// the operator's actual_startup_time_ms or min_actual_startup_time_ms
		// copy explain_plan_operator_annotations.actual_total_time_ms to
		// explain_plan_operator_annotations.parallel_leader_actual_total_time_ms
		// and explain_plan_operator_annotations.actual_startup_time_ms to
		// explain_plan_operator_annotations.parallel_leader_actual_startup_time_ms
		strSQL += "update explain_plan_operator_annotations set\n" +
				"parallel_leader_actual_startup_time_ms = actual_startup_time_ms\n" +
				",parallel_leader_actual_total_time_ms = actual_total_time_ms\n" +
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n";

		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// calc PL time difference
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"parallel_leader_difference_time_ms = parallel_leader_actual_total_time_ms - parallel_leader_actual_startup_time_ms\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";

		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// calc PL exclusive time, which (so far) looks like it'll always be equal (PL = W1 = W2 ...)
		strSQL += "update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"parallel_leader_exclusive_time_ms = (\n" + 
				"  select EPOA.parallel_leader_actual_total_time_ms - sum(SUB_EPOA.parallel_leader_actual_total_time_ms)\n" +
				"  from explain_plan_operator_annotations as EPOA\n" +
				//"  left outer join explain_plan_operator_annotations as SUB_EPOA\n" +
				"  inner join explain_plan_operator_annotations as SUB_EPOA\n" +
				"    on EPOA.id_explain_plan = SUB_EPOA.id_explain_plan\n" +
				"    and EPOA.id_explain_plan_property = SUB_EPOA.parent_id_explain_plan_property\n" +
				"  where EPOA.id_explain_plan = SUB_EPOA.id_explain_plan\n" +
				"    and EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" +
				"    and SET_EPOA.id_explain_plan_property = EPOA.id_explain_plan_property\n" +
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" +
				")\n" +
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n" +
				"update explain_plan_operator_annotations set\n" + 
				"parallel_leader_exclusive_time_ms = parallel_leader_actual_total_time_ms\n" + 
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"and parallel_leader_exclusive_time_ms is null;\n" +
				"update explain_plan_operator_annotations set\n" + 
				"parallel_leader_exclusive_time_ms = 0\n" + 
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"and parallel_leader_exclusive_time_ms < 0;\n" +
				";\n";

		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// calc per-worker exclusive time, which (so far) looks like it'll always be equal (PL = W1 = W2 ...) 
		strSQL += "update explain_plan_operator_workers as SET_EPOW set\n" + 
				"exclusive_time_ms = (\n" + 
				"  select EPOA.actual_total_time_ms - sum(SUB_EPOA.actual_total_time_ms)\n" + 
				"  from explain_plan_operator_annotations as EPOA\n" + 
				//"  left outer join explain_plan_operator_annotations as SUB_EPOA\n" + 
				"  inner join explain_plan_operator_annotations as SUB_EPOA\n" +
				"    on EPOA.id_explain_plan = SUB_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SUB_EPOA.parent_id_explain_plan_property\n" + 
				"  where EPOA.id_explain_plan = SET_EPOW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan = SUB_EPOA.id_explain_plan\n" + 
				"    and SET_EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				")\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n" + 
				"update explain_plan_operator_workers set\n" + 
				"exclusive_time_ms = actual_total_time_ms\n" + 
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"and exclusive_time_ms is null;\n" +
				"update explain_plan_operator_workers set\n" + 
				"exclusive_time_ms = 0\n" + 
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"and exclusive_time_ms < 0;\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		strSQL += "update explain_plan_operator_workers set\n" + 
				"difference_time_ms = actual_total_time_ms - actual_startup_time_ms\n" +
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }


		strSQL += "update explain_plan_operator_annotations as SET_EPOA set\n" +
				"exclusive_time_ms = (\n" +
				"  select coalesce(max(EPOA.parallel_leader_exclusive_time_ms, max(EPOW.exclusive_time_ms)), EPOA.parallel_leader_exclusive_time_ms, max(EPOA.actual_total_time_ms, EPOW.actual_total_time_ms))\n" +
				"  from explain_plan_operator_annotations as EPOA\n" +
				"  left outer join explain_plan_operator_workers as EPOW\n" +
				"    on EPOA.id_explain_plan = EPOW.id_explain_plan\n" +
				"    and EPOA.id_explain_plan_property = EPOW.id_explain_plan_property\n" +
				"  where EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" +
				"    and SET_EPOA.id_explain_plan_property = EPOA.id_explain_plan_property\n" +
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" +
				")\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n" + 
				"update explain_plan_operator_annotations as EPOA set\n" +
				"exclusive_time_ms = (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan)\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and id_explain_plan_property = -1;\n" +
				"update explain_plan_operator_annotations as EPOA set\n" +
				"exclusive_time_ms = 0\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and exclusive_time_ms*1.0 < 0;\n" +
				"\n";
		//strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// set min and max times
		// min for parallel / worker, max for parallel / worker
		strSQL += "update explain_plan_operator_annotations as SET_EPOA set\n" +
				"(min_actual_startup_time_ms, max_actual_total_time_ms) = (\n" + 
				"  select\n" +
				"    coalesce(min(EPOA.parallel_leader_actual_startup_time_ms, min(EPOW.actual_startup_time_ms)), EPOA.parallel_leader_actual_startup_time_ms)\n" +
				"    ,coalesce(max(EPOA.parallel_leader_actual_total_time_ms, max(EPOW.actual_total_time_ms)), EPOA.parallel_leader_actual_total_time_ms)\n" +
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  left outer join explain_plan_operator_workers as EPOW on EPOA.id_explain_plan = EPOW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = EPOW.id_explain_plan_property\n" + 
				"  where EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" +
				"  order by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" +
				")\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";";

		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// ADD: PARALLEL EXCLUSIVE TIME
		// idea, start it from exclusive_time_ms, then subtract (?) parallel total time ms and parallel startup time ms
/*
		strSQL += "update explain_plan_operator_annotations set\n" +
				"parallel_leader_exclusive_time_ms = max_actual_total_time_ms - parallel_leader_actual_total_time_ms\n" +
				"where id_explain_plan = " + intIDExplainPlan + "; -- id_explain_plan\n";
*/
		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (2): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		// update amount of time spent per operator
		// (1) exclusive time and (2) time difference
		// (1) exclusive time

		// (2) time difference
		strSQL += "update explain_plan_operator_annotations set\n" + 
				"difference_time_ms = max_actual_total_time_ms - min_actual_startup_time_ms\n" + 
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";";
		
		if (bolUseTransaction == true) { strSQL = "begin transaction;\n" + strSQL + "commit;\n"; }

		if (bolShowSQL == true) { System.out.println(strSQL); }

		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		if (bolShowTiming == true) { System.out.println("after setPerOperatorTotalsForPLAndWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
	}
	
	public void updateStringUnitsPercentageAnnotationsTextData(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strRetrieveSQL;
		String strSQL = "";
		JsonArray jsnRows;
		JsonObject jsnRow;
		boolean bolShowTiming = false;
		// both bolConcatenateSQL and bolUseTransaction need to be false, otherwise we seem to lose some worker values or exclusive/diff times
		boolean bolConcatenateSQL = false;
		boolean bolUseTransaction = false;

		// Ensure dense display numbers exist before building "(n) Cost: …" labels.
		assignOperatorDisplayNumbers(intIDExplainPlan);

		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (1): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (1): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		
		strSQL += "with cteGatherAncestorActualLoops as (\n" + 
				"  select id_explain_plan, id_explain_plan_property\n" + 
				"  , case when node_type in ('Gather', 'Gather Merge') then actual_loops else null end as gather_ancestor_actual_loops\n" +
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  where parent_id_explain_plan_property = -1\n" + 
				"  and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				"  UNION ALL\n" + 
				"  select T.id_explain_plan, T.id_explain_plan_property\n" + 
				"  , case when T.node_type in ('Gather', 'Gather Merge') then T.actual_loops else A.gather_ancestor_actual_loops end\n" +  
				"  from explain_plan_operator_annotations as T\n" + 
				"  inner join cteGatherAncestorActualLoops as A on T.parent_id_explain_plan_property = A.id_explain_plan_property\n" + 
				"    and T.id_explain_plan = A.id_explain_plan\n" +
				")\n" +
				"update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"gather_ancestor_actual_loops = (\n" + 
				"  select gather_ancestor_actual_loops\n" + 
				"  from cteGatherAncestorActualLoops as CTE\n" + 
				"  where SET_EPOA.id_explain_plan = CTE.id_explain_plan\n" + 
				"  and SET_EPOA.id_explain_plan_property = CTE.id_explain_plan_property\n" +
				");\n";

/*
select id_explain_plan_property, node_type, actual_loops, gather_ancestor_actual_loops
from explain_plan_operator_annotations
order by id_explain_plan_property
*/

		//strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (8): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }


/*
select id_explain_plan, id_explain_plan_property, node_type, actual_startup_time_ms, actual_total_time_ms, exclusive_time_ms
from explain_plan_operator_annotations
order by id_explain_plan_property
*/

		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (3): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		// set elapsed time and units string numerics for each operator
		// doing it RBAR style b/c I'm too lazy to write
		// sql code to convert time/pages/bytes to units
		// formatted prettily
		strRetrieveSQL = "select\n"
				+ "id_explain_plan_property, actual_data_size_bytes\n"
				+ ", difference_time_ms\n"
				+ ", parallel_leader_difference_time_ms\n"
				+ ", estimated_data_size_bytes\n"
				+ ", exclusive_time_ms\n"
				+ ", parallel_leader_exclusive_time_ms\n"
				+ ", total_actual_rows\n"
				+ ", total_estimated_rows\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				;

		if (bolShowSQL == true) { System.out.println(strRetrieveSQL); }
	
		jsnRows = Database.rows(strRetrieveSQL);
		if (jsnRows != null) {
			//strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";
				strSQL += "actual_data_size_units_string = ";
				if (jsnRow.get("actual_data_size_bytes") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.bytes(jsnRow.getDouble("actual_data_size_bytes"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("actual_data_size_bytes") + " bytes";
				}
				strSQL += "\n";
				
				// time difference
				// ADD: NON-PARALLEL TIME DIFFERENCE -- done
				strSQL += ", difference_time_units_string = ";
				if (jsnRow.get("difference_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("difference_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("difference_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += ", parallel_leader_difference_time_units_string = ";
				if (jsnRow.get("parallel_leader_difference_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("parallel_leader_difference_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("parallel_leader_difference_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += ", estimated_data_size_units_string = ";
				if (jsnRow.get("estimated_data_size_bytes") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.bytes(jsnRow.getDouble("estimated_data_size_bytes"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("estimated_data_size_bytes") + " bytes";
				}
				strSQL += "\n";
				
				// exclusive time
				strSQL += ", exclusive_time_units_string = ";
				if (jsnRow.get("exclusive_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("exclusive_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("exclusive_time_ms") + " ms";
				}
				strSQL += "\n";
				// ADD: PARALLEL EXCLUSIVE TIME -- done
				strSQL += ", parallel_leader_exclusive_time_units_string = ";
				if (jsnRow.get("parallel_leader_exclusive_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("parallel_leader_exclusive_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("parallel_leader_exclusive_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += ", actual_rows_units_string = ";
				if (jsnRow.get("total_actual_rows") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.units(jsnRow.getDouble("total_actual_rows"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("total_actual_rows") + " rows";
				}
				strSQL += "\n";
				strSQL += ", estimated_rows_units_string = ";
				if (jsnRow.get("total_estimated_rows") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.units(jsnRow.getDouble("total_estimated_rows"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("total_estimated_rows") + " rows";
				}
				strSQL += "\n";
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property");
				strSQL += ";\n";
			}
			if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
			if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		}
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (3): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		
		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (4): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		// set percentage string numerics
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
		
				// cost — PEV2: exclusive_cost / max(total_cost); fall back to total_cost so north
				// Cost labels never collapse to node-type when exclusive_cost is missing
				"cost_percentage_string = case\n" + 
				"  when coalesce(exclusive_cost, case when total_cost is null or trim(total_cost) = '' then null else cast(total_cost as real) end) is null then null\n" + 
				"  when coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ) is null then null\n" + 
				"  when coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ) = 0 then 0\n" + 
				"  when coalesce(exclusive_cost, cast(total_cost as real))*1.0 / coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ) < 0.001 then 0\n" + 
				"  when coalesce(exclusive_cost, cast(total_cost as real))*1.0 / coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ) < 0.1 then round(coalesce(exclusive_cost, cast(total_cost as real))*1.0 / coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ), 3) * 100\n" + 
				"  else cast(coalesce(exclusive_cost, cast(total_cost as real))*1.0 / coalesce(\n" +
				"    (select max_total_cost from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan),\n" +
				"    (select max(total_cost*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan)\n" +
				"  ) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				
				// time difference
				// ADD: NON-PARALLEL TIME DIFFERENCE -- done
				", difference_time_percentage_string = case\n" +
				"  when (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) is null then null\n" +
				"  when (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) = 0 then 0\n" +
				"  when difference_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) < 0.001 then 0\n" +
				"  when difference_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) < 0.1 then round(difference_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan), 3) * 100\n" +
				"  else cast(difference_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) * 100 + 0.5 as integer)\n" +
				"end\n" +

				// exclusive time
				", exclusive_time_percentage_string = case\n" + 
				"  when (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) is null then null\n" + 
				"  when (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) = 0 then 0\n" + 
				"  when exclusive_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) < 0.001 then 0\n" + 
				"  when exclusive_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) < 0.1 then round(exclusive_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan), 3) * 100\n" + 
				"  else cast(exclusive_time_ms*1.0 / (select execution_time_ms from explain_plan_generated_values where id_explain_plan = EPOA.id_explain_plan) * 100 + 0.5 as integer)\n" + 
				"end\n" + 
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (4): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

/*
select max_total_cost from explain_plan_generated_values;

select execution_time_ms from explain_plan_generated_values where id_explain_plan = 3;

select EP.id_explain_plan, EP.plan_name, EPOA.id_explain_plan_property, EPOA.node_type, EPOA.cost_percentage_string, EPOA.exclusive_time_ms, EPOA.exclusive_time_percentage_string
from explain_plan_operator_annotations as EPOA
inner join explain_plans as EP on EPOA.id_explain_plan = EP.id_explain_plan
where EP.plan_name = 'all_cellline_view'
order by EP.id_explain_plan desc, EPOA.id_explain_plan_property;
*/
		// set units string numerics
/*
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" + 
				"disk_units_string = \n" + 
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
*/		
		
		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (5): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		// set actual and estimated strings
		// just doing a straight copy; we might add stuff to the label later
		// this is separated from other label strings only because
		// actual and estimated strings don't need highlight_1 and highlight_2
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" + 
				"actual_data_size_label_string = actual_data_size_units_string\n" + 
				", estimated_data_size_label_string = estimated_data_size_units_string\n" + 
				", actual_rows_label_string = actual_rows_units_string\n" + 
				", estimated_rows_label_string = estimated_rows_units_string\n" + 
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (5): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

/*
select id_explain_plan_property, actual_data_size_label_string, actual_rows_label_string, estimated_data_size_label_string
, estimated_rows_label_string
from explain_plan_operator_annotations
*/

		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (6): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// set labels and highlights
		// SQLite: null || 'x' => null, so missing cost/time metrics must not erase the operator number.
		// When a metric is unavailable, fall back to "(display#) Node Type" above the icon.
		// Prefer dense operator_display_number; fall back to sparse id if unset.
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
		
				// cost
				"cost_label_string = case\n" +
				"    when cost_percentage_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ')' || case when node_type is null or node_type = '' then '' else ' ' || node_type end\n" +
				"    else '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Cost: ' || cost_percentage_string || '%'\n" +
				"  end\n" + 
				", cost_highlight_1 = case\n" + 
				"  	 when cost_percentage_string*1.0 = (select max(cost_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1) then 1\n" + 
				"    else 0\n" + 
				"  end\n" + 
				", cost_highlight_2 = case\n" + 
				"    when cost_percentage_string*1.0 = (select max(cost_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1 and cost_percentage_string*1.0 < (select max(cost_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1)) then 1\n" + 
				"    else 0\n" + 
				"  end\n" +
				
				// time difference
				", difference_time_label_string = case\n" +
				"    when difference_time_percentage_string is null and difference_time_units_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ')' || case when node_type is null or node_type = '' then '' else ' ' || node_type end\n" +
				"    when difference_time_percentage_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Time Diff: (' || difference_time_units_string || ')'\n" +
				"    when difference_time_units_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Time Diff: ' || difference_time_percentage_string || '%'\n" +
				"    else '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Time Diff: ' || difference_time_percentage_string || '% (' || difference_time_units_string || ')'\n" +
				"  end\n" + 
				", difference_time_highlight_1 = case\n" + 
				"    when difference_time_percentage_string*1.0 = (select max(difference_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1) then 1\n" + 
				"    else 0\n" + 
				"  end\n" + 
				", difference_time_highlight_2 = case\n" + 
				"    when difference_time_percentage_string*1.0 = (select max(difference_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1 and difference_time_percentage_string*1.0 < (select max(difference_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1)) then 1\n" + 
				"    else 0\n" + 
				"  end\n" +
				
				// exclusive / operator time
				", exclusive_time_label_string = case\n" +
				"    when exclusive_time_percentage_string is null and exclusive_time_units_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ')' || case when node_type is null or node_type = '' then '' else ' ' || node_type end\n" +
				"    when exclusive_time_percentage_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Opr Time: (' || exclusive_time_units_string || ')'\n" +
				"    when exclusive_time_units_string is null then '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Opr Time: ' || exclusive_time_percentage_string || '%'\n" +
				"    else '(' || coalesce(operator_display_number, id_explain_plan_property) || ') Opr Time: ' || exclusive_time_percentage_string || '% (' || exclusive_time_units_string || ')'\n" +
				"  end\n" + 
				", exclusive_time_highlight_1 = case\n" + 
				"    when exclusive_time_percentage_string*1.0 = (select max(exclusive_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1) then 1\n" + 
				"    else 0\n" + 
				"  end\n" + 
				", exclusive_time_highlight_2 = case\n" + 
				"    when exclusive_time_percentage_string*1.0 = (select max(exclusive_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1 and exclusive_time_percentage_string*1.0 < (select max(exclusive_time_percentage_string*1.0) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property <> -1)) then 1\n" + 
				"    else 0\n" + 
				"  end\n" +
				
				
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and EPOA.id_explain_plan_property <> -1\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (6): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }


		if (bolShowTiming == true) { System.out.println("before updateStringUnitsPercentageAnnotationsTextData (7): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
		// unhighlight where values are zero
		// for one large plan, the full update command took ~3.5 sec; after removing this part of the update code took ~2 sec
		strSQL += "update explain_plan_operator_annotations set\n" +
				"cost_highlight_1 = 0, cost_highlight_2 = 0\n" +
				"where coalesce(cost_percentage_string*1.0, 0) = 0\n" +
				"and id_explain_plan = " + intIDExplainPlan + ";\n" +
				
				// shoudn't be updating PL highlight here
				//"update explain_plan_operator_annotations set\n" +
				//"parallel_leader_difference_time_highlight_1 = 0, parallel_leader_difference_time_highlight_2 = 0\n" +
				//"parallel_leader_difference_time_highlight = 0\n" +
				//"where coalesce(parallel_leader_difference_time_percentage_string*1.0, 0) = 0\n" +
				//"and id_explain_plan = " + intIDExplainPlan + ";\n" +
				
				"update explain_plan_operator_annotations set\n" +
				"exclusive_time_highlight_1 = 0, exclusive_time_highlight_2 = 0\n" +
				"where coalesce(exclusive_time_percentage_string*1.0, 0) = 0\n" +
				"and id_explain_plan = " + intIDExplainPlan + ";\n" +
				
				"update explain_plan_operator_annotations set\n" +
				//"parallel_leader_exclusive_time_highlight_1 = 0, parallel_leader_exclusive_time_highlight_2 = 0\n" +
				"parallel_leader_exclusive_time_highlight = 0\n" +
				"where coalesce(parallel_leader_exclusive_time_percentage_string*1.0, 0) = 0\n" +
				"and id_explain_plan = " + intIDExplainPlan + ";\n" +

				// Never-executed (Actual Loops = 0): no hotspot highlighting
				"update explain_plan_operator_annotations set\n" +
				"cost_highlight_1 = 0, cost_highlight_2 = 0\n" +
				", exclusive_time_highlight_1 = 0, exclusive_time_highlight_2 = 0\n" +
				", difference_time_highlight_1 = 0, difference_time_highlight_2 = 0\n" +
				", north_1_highlight_1 = 0, north_1_highlight_2 = 0\n" +
				"where id_explain_plan = " + intIDExplainPlan + "\n" +
				"and actual_loops is not null and trim(actual_loops) <> ''\n" +
				"and cast(actual_loops as real) = 0;\n" +
				"\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
		if (bolUseTransaction == true) { strSQL = "begin transaction;\n" + strSQL + "commit;\n"; strSQL = ""; }
		//Database.dml(strSQL);
		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		if (bolShowTiming == true) { System.out.println("after updateStringUnitsPercentageAnnotationsTextData (7): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		updateOperatorWarningTags(intIDExplainPlan);
	}

	/**
	 * Persist dashboard warning tags ({@code [time][cost]…}) after PEPS top-2
	 * Cost/Time highlights and revised row/filter metrics are available.
	 */
	private void updateOperatorWarningTags(int intIDExplainPlan) {
		Database.ensureExplainPlanOperatorAnnotationsPev2Columns();
		FontMetrics faFm = getFontMetrics(warningTagsFontAwesomeFont());
		int chipSide = warningChipSide(faFm);
		JsonArray rows = Database.rows(
				"select\n"
						+ "  id_explain_plan_property\n"
						+ ", cost_percentage_string\n"
						+ ", exclusive_time_percentage_string\n"
						+ ", actual_rows\n"
						+ ", plan_rows\n"
						+ ", total_actual_rows\n"
						+ ", total_estimated_rows\n"
						+ ", actual_data_size_bytes\n"
						+ ", estimated_data_size_bytes\n"
						+ ", total_rows_removed_by_filter\n"
						+ ", total_rows_removed_by_join_filter\n"
						+ ", total_rows_removed_by_index_recheck\n"
						+ ", rows_removed_by_filter\n"
						+ ", rows_removed_by_join_filter\n"
						+ ", heap_fetches\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n");
		if (rows == null) {
			return;
		}
		String minBasis = Database.loadWarningMinBasis();
		boolean actualDependentEnabled = !OperatorWarnings.isEstimateBasis(minBasis);
		String minMetric = Database.loadWarningMinMetric();
		double minAmount = Database.loadWarningMinActualRows();
		String minMassUnit = Database.loadWarningMinMassUnit();
		String ratioMetric = Database.loadWarningRatioMetric();
		double rowsFactor = Database.loadWarningRowsFactor();
		double filterPctThreshold = Database.loadWarningFilterPercent();
		String filterMetric = Database.loadWarningFilterMetric();
		double heapPctThreshold = Database.loadWarningHeapPercent();
		int costTopN = Database.loadWarningCostTopN();
		int timeTopN = Database.loadWarningTimeTopN();
		List<Double> allCostPercents = new ArrayList<>();
		List<Double> allTimePercents = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			if (id == null || id.intValue() == -1) {
				continue;
			}
			Double costPct = toDouble(row.get("cost_percentage_string"));
			if (costPct != null) {
				allCostPercents.add(costPct);
			}
			Double timePct = toDouble(row.get("exclusive_time_percentage_string"));
			if (timePct != null) {
				allTimePercents.add(timePct);
			}
		}
		StringBuilder sql = new StringBuilder();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			if (id == null) {
				continue;
			}
			// Root (-1) never shows warning chips, but still reserves the band so its
			// box and connectors stay level with operators that do (Left / Top).
			String tags = "";
			if (id.intValue() != -1) {
				Double totalActualRows = toDouble(row.get("total_actual_rows"));
				Double totalEstimatedRows = toDouble(row.get("total_estimated_rows"));
				Double actualMassBytes = toDouble(row.get("actual_data_size_bytes"));
				Double estimatedMassBytes = toDouble(row.get("estimated_data_size_bytes"));
				boolean enoughRows = OperatorWarnings.meetsMinCalculated(minBasis, minMetric,
						totalActualRows, actualMassBytes, totalEstimatedRows, estimatedMassBytes,
						minAmount, minMassUnit);
				boolean time = enoughRows && OperatorWarnings.warnTimeAmongTop(
						toDouble(row.get("exclusive_time_percentage_string")), allTimePercents, timeTopN);
				boolean cost = enoughRows && OperatorWarnings.warnCostAmongTop(
						toDouble(row.get("cost_percentage_string")), allCostPercents, costTopN);
				boolean rowsWarn = actualDependentEnabled && enoughRows
						&& (OperatorWarnings.METRIC_MASS.equals(ratioMetric)
						? OperatorWarnings.warnEstimateRatio(actualMassBytes,
								estimatedMassBytes, rowsFactor)
						: OperatorWarnings.warnRows(
								toDouble(row.get("actual_rows")), toDouble(row.get("plan_rows")),
								rowsFactor));
				Double removed = OperatorWarnings.primaryRemovedRevised(
						toDouble(row.get("total_rows_removed_by_filter")),
						toDouble(row.get("total_rows_removed_by_join_filter")),
						toDouble(row.get("total_rows_removed_by_index_recheck")));
				boolean filter = actualDependentEnabled && enoughRows
						&& OperatorWarnings.warnFilterPercent(
						filterMetric, removed, totalActualRows, actualMassBytes, filterPctThreshold);
				boolean heap = actualDependentEnabled && enoughRows && OperatorWarnings.warnHeap(
						toDouble(row.get("heap_fetches")),
						toDouble(row.get("actual_rows")),
						toDouble(row.get("rows_removed_by_filter")),
						toDouble(row.get("rows_removed_by_join_filter")),
						heapPctThreshold);
				tags = OperatorWarnings.formatTags(time, cost, rowsWarn, filter, heap);
			}
			// Always reserve chip-band height so operators without warnings stay
			// vertically aligned (avoids angled connectors in a shared row).
			int reservedHeight = Math.max(chipSide, tags.isEmpty() ? 0 : measureWarningTagsHeight(tags));
			if (tags.isEmpty()) {
				sql.append("update explain_plan_operator_annotations set warning_tags = null")
						.append(", warning_tags_fontmetrics_width = 0")
						.append(", warning_tags_fontmetrics_height = ").append(reservedHeight)
						.append(" where id_explain_plan = ").append(intIDExplainPlan)
						.append(" and id_explain_plan_property = ").append(id).append(";\n");
			} else {
				sql.append("update explain_plan_operator_annotations set warning_tags = '")
						.append(tags.replace("'", "''")).append("'")
						.append(", warning_tags_fontmetrics_width = ").append(measureWarningTagsWidth(tags))
						.append(", warning_tags_fontmetrics_height = ").append(reservedHeight)
						.append(" where id_explain_plan = ").append(intIDExplainPlan)
						.append(" and id_explain_plan_property = ").append(id).append(";\n");
			}
		}
		if (sql.length() > 0) {
			Database.dml(sql.toString());
		}
	}

	public void updateButtonsToEnable(int intIDExplainPlan) {
		
		boolean bolShowSQL = false;
		String strRetrieveSQL;
		String strSQL = "";
		boolean bolConcatenateSQL = true; // trying out "true"
		boolean bolUseTransaction = true;

		// set which "Line Thickness By" and "Percentage By" buttons to enable
		strSQL += "update explain_plan_generated_values as EPGV set\n" +
				"actual_rows_enabled = case when exists(select * from explain_plan_operator_annotations where total_actual_rows is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", estimated_rows_enabled = case when exists(select * from explain_plan_operator_annotations where total_estimated_rows is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", actual_mass_enabled = case when exists(select * from explain_plan_operator_annotations where actual_data_size_bytes is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", estimated_mass_enabled = case when exists(select * from explain_plan_operator_annotations where estimated_data_size_bytes is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", actual_vs_estimated_rows_ratio_enabled = case when exists(select * from explain_plan_operator_annotations where total_actual_rows is not null and total_estimated_rows is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", actual_vs_estimated_mass_ratio_enabled = case when exists(select * from explain_plan_operator_annotations where actual_data_size_bytes is not null and estimated_data_size_bytes is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", cost_enabled = case when exists(select * from explain_plan_operator_annotations where total_cost is not null and id_explain_plan = EPGV.id_explain_plan) then 1 else 0 end\n" +
				", exclusive_time_enabled = case when exists(select * from explain_plan_operator_annotations where exclusive_time_ms is not null and id_explain_plan = EPGV.id_explain_plan and id_explain_plan_property <> -1) then 1 else 0 end\n" +
				", time_difference_enabled = case when exists(select * from explain_plan_operator_annotations where parallel_leader_difference_time_ms is not null and id_explain_plan = EPGV.id_explain_plan and id_explain_plan_property <> -1) then 1 else 0 end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolConcatenateSQL == false && bolShowSQL == true) { System.out.println(strSQL); }
		if (bolConcatenateSQL == false && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		
		if (bolUseTransaction == true) { strSQL = "begin transaction;\n" + strSQL + "commit;\n"; }
		if (bolConcatenateSQL == true && strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		
	}
	
/*
select id_explain_plan_property, cost_percentage_string, cost_label_string, disk_label_string
, disk_plus_ram_label_string, ram_label_string, exclusive_time_label_string
from explain_plan_operator_annotations
*/
	public void generateParallelLeadersAnnotationsData(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL = "";
		boolean bolShowTiming = false;
		
		if (bolShowTiming == true) { System.out.println("before generateParallelLeadersAnnotationsData (1): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// Clear PEPS-derived leader row/mass shares; only operators with Workers get them.
		strSQL += "update explain_plan_operator_annotations set\n" +
				"parallel_leader_actual_rows = null\n" +
				", parallel_leader_actual_data_size_bytes = null\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		// Safer leader rule (Postgres does not publish leader rows): 
		// leader revised rows = max(0, node total_actual_rows − Σ worker (Actual Rows × Actual Loops)).
		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"parallel_leader_actual_rows = cast(round(max(0,\n" +
				"  coalesce(EPOA.total_actual_rows, 0) - coalesce((\n" +
				"    select sum(EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1))\n" +
				"    from explain_plan_operator_workers as EPOW\n" +
				"    where EPOW.id_explain_plan = EPOA.id_explain_plan\n" +
				"      and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" +
				"      and EPOW.actual_rows is not null\n" +
				"  ), 0)\n" +
				")) as integer)\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and exists (\n" +
				"  select 1 from explain_plan_operator_workers as EPOW\n" +
				"  where EPOW.id_explain_plan = EPOA.id_explain_plan\n" +
				"    and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" +
				"    and EPOW.actual_rows is not null\n" +
				")\n" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }

		strSQL += "update explain_plan_operator_annotations as EPOA set\n" +
				"parallel_leader_actual_data_size_bytes = case\n" +
				"  when parallel_leader_actual_rows is null then null\n" +
				"  when plan_width is null or trim(plan_width) = '' then null\n" +
				"  else parallel_leader_actual_rows * 1.0 * cast(plan_width as real)\n" +
				"end\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				"and parallel_leader_actual_rows is not null\n" +
				";\n";
		
		if (bolShowSQL == true) { System.out.println(strSQL); }
		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		if (bolShowTiming == true) { System.out.println("after generateParallelLeadersAnnotationsData (1): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }
	}
		
	// write all possible line thickness (arrow) text, and thickness size numbers
	public void updateLineThicknessTextData(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		String strSQL;
		JsonObject jsnRow;
		int intMaxLineThickness = 13;
		Double dblMaxPlanRows;
		Double dblMaxPlanDataMassBytes;
		
		//setLineThicknessByActualRowsButton(true);

		strSQL = "select max(max(coalesce(total_estimated_rows, 0)), max(coalesce(total_actual_rows, 0))) as max_plan_rows\n" + 
				", max(max(coalesce(estimated_data_size_bytes, 0)), max(coalesce(actual_data_size_bytes, 0))) as max_plan_data_mass_bytes\n" + 
				"from explain_plan_operator_annotations where id_explain_plan = " + intIDExplainPlan; 
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRow = Database.row(strSQL);
		dblMaxPlanRows = Utils.nullObjectToNullDouble(jsnRow.get("max_plan_rows"));
		//dblMaxPlanRows = (Double) jsnRow.get("max_plan_rows");
		dblMaxPlanDataMassBytes = Utils.nullObjectToNullDouble(jsnRow.get("max_plan_data_mass_bytes"));
		//dblMaxPlanDataMassBytes = (Double) jsnRow.get("max_plan_data_mass_bytes");
		//Double dblMaxPlanRows = jsnRow.get("max_plan_rows");
		//Double dblMaxPlanRows = (Double) jsnRow.get("max_plan_rows");
		//Double dblMaxPlanDataMassBytes = jsnRow.getDouble("max_plan_data_mass_bytes");
		//Double dblMaxPlanDataMassBytes = (Double) jsnRow.get("max_plan_data_mass_bytes");
		if (bolShowProperties == true) { System.out.println("dblMaxPlanRows: " + dblMaxPlanRows); }
		if (bolShowProperties == true) { System.out.println("dblMaxPlanDataMassBytes: " + dblMaxPlanDataMassBytes); }
		if (bolShowProperties == true) { System.out.println("Math.pow(dblMaxPlanDataMassBytes, 2): " + Math.pow(Utils.nullDoubleToZero(dblMaxPlanDataMassBytes), 2)); }
		if (bolShowProperties == true) { System.out.println("Math.log(Math.pow(dblMaxPlanDataMassBytes, 2)): " + Math.log(Math.pow(Utils.nullDoubleToZero(dblMaxPlanDataMassBytes), 2))); }
		double maxPlanRowsLogPow1 = Math.log(Math.pow(Utils.nullDoubleToZero(dblMaxPlanRows), 1));
		if (maxPlanRowsLogPow1 == Double.NEGATIVE_INFINITY) {
			maxPlanRowsLogPow1 = 0;
		}
		double maxPlanDataMassBytesLogPow2 = Math.log(Math.pow(Utils.nullDoubleToZero(dblMaxPlanDataMassBytes), 2));
		if (maxPlanDataMassBytesLogPow2 == Double.NEGATIVE_INFINITY) {
			maxPlanDataMassBytesLogPow2 = 0;
		}
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" + 
				"actual_data_size_line_thickness = max(case\n" +
				"    when actual_data_size_bytes is null then " + withZoomMinimumOne(1) + "\n" + 
				"    when '" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + "' = '' or '" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + "' = '0.0' then " + withZoomMinimumOne(1) + "\n" +
				"    else max(actual_data_size_bytes / 0" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + " * min(" + intMaxLineThickness + ", " + maxPlanDataMassBytesLogPow2 + "), 1)\n" + 
				"  end * " + getZoomPercentage() + " / 100.0, 1)\n" +
				", actual_rows_line_thickness = max(case\n" +
				"    when total_actual_rows is null then " + withZoomMinimumOne(1) + "\n" + 
				"    when '" + Utils.nullDoubleToEmptyString(dblMaxPlanRows) + "' = '' then " + withZoomMinimumOne(1) + "\n" + 
				"    else max(total_actual_rows / 0" + Utils.nullDoubleToEmptyString(dblMaxPlanRows) + " * min(" + intMaxLineThickness + ", " + maxPlanRowsLogPow1 + "), 1)\n" + 
				"  end * " + getZoomPercentage() + " / 100.0, 1)\n" +

				", actual_vs_estimated_rows_ratio_line_thickness = case\n" +
				"    when total_actual_rows is null or total_estimated_rows is null then " + withZoomMinimumOne(1) + "\n" +
				"    when total_actual_rows*1.0 + total_estimated_rows*1.0 < 10000 then " + withZoomMinimumOne(1) + "\n" + // if < 10k rows total, ignore
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.1) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.1) then " + withZoomMinimumOne((int) ((1.0-0.1) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.2) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.2) then " + withZoomMinimumOne((int) ((1.0-0.2) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.3) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.3) then " + withZoomMinimumOne((int) ((1.0-0.3) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.4) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.4) then " + withZoomMinimumOne((int) ((1.0-0.4) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.5) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.5) then " + withZoomMinimumOne((int) ((1.0-0.5) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.6) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.6) then " + withZoomMinimumOne((int) ((1.0-0.6) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.7) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.7) then " + withZoomMinimumOne((int) ((1.0-0.7) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.8) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.8) then " + withZoomMinimumOne((int) ((1.0-0.8) * intMaxLineThickness)) + "\n" + 
				"    when (total_estimated_rows*1.0 < total_actual_rows*1.0 and total_estimated_rows*1.0 / total_actual_rows*1.0 < 0.9) or (total_actual_rows*1.0 < total_estimated_rows*1.0 and total_actual_rows*1.0 / total_estimated_rows*1.0 < 0.9) then " + withZoomMinimumOne((int) ((1.0-0.9) * intMaxLineThickness)) + "\n" + 
				"    else " + withZoomMinimumOne(1) + "\n" +
				"  end\n" +

				", actual_vs_estimated_mass_ratio_line_thickness = case\n" +
				"    when actual_data_size_bytes is null or estimated_data_size_bytes is null then " + withZoomMinimumOne(1) + "\n" +
				"    when actual_data_size_bytes*1.0 + estimated_data_size_bytes*1.0 < 50000 then " + withZoomMinimumOne(1) + "\n" + // if < 50k mass total, ignore
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.1) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.1) then " + withZoomMinimumOne((int) ((1.0-0.1) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.2) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.2) then " + withZoomMinimumOne((int) ((1.0-0.2) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.3) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.3) then " + withZoomMinimumOne((int) ((1.0-0.3) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.4) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.4) then " + withZoomMinimumOne((int) ((1.0-0.4) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.5) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.5) then " + withZoomMinimumOne((int) ((1.0-0.5) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.6) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.6) then " + withZoomMinimumOne((int) ((1.0-0.6) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.7) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.7) then " + withZoomMinimumOne((int) ((1.0-0.7) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.8) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.8) then " + withZoomMinimumOne((int) ((1.0-0.8) * intMaxLineThickness)) + "\n" + 
				"    when (estimated_data_size_bytes*1.0 < actual_data_size_bytes*1.0 and estimated_data_size_bytes*1.0 / actual_data_size_bytes*1.0 < 0.9) or (actual_data_size_bytes*1.0 < estimated_data_size_bytes*1.0 and actual_data_size_bytes*1.0 / estimated_data_size_bytes*1.0 < 0.9) then " + withZoomMinimumOne((int) ((1.0-0.9) * intMaxLineThickness)) + "\n" + 
				"    else " + withZoomMinimumOne(1) + "\n" +
				"  end\n" +

				", estimated_data_size_line_thickness = max(case\n" +
				"    when estimated_data_size_bytes is null then " + withZoomMinimumOne(1) + "\n" + 
				"    when '" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + "' = '' or '" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + "' = '0.0' then " + withZoomMinimumOne(1) + "\n" +
				"    else max(estimated_data_size_bytes / 0" + Utils.nullDoubleToEmptyString(dblMaxPlanDataMassBytes) + " * min(" + intMaxLineThickness + ", " + maxPlanDataMassBytesLogPow2 + "), 1)\n" + 
				"  end * " + getZoomPercentage() + " / 100.0, 1)\n" +
				", estimated_rows_line_thickness = max(case\n" +
				"    when total_estimated_rows is null then " + withZoomMinimumOne(1) + "\n" + 
				"    when '" + Utils.nullDoubleToEmptyString(dblMaxPlanRows) + "' = '' then " + withZoomMinimumOne(1) + "\n" + 
				"    else max(total_estimated_rows / 0" + Utils.nullDoubleToEmptyString(dblMaxPlanRows) + " * min(" + intMaxLineThickness + ", " + maxPlanRowsLogPow1 + "), 1)\n" + 
				"  end * " + getZoomPercentage() + " / 100.0, 1)\n" +

				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		applyRatioLineThicknesses(intIDExplainPlan);
	}

/*
select id_explain_plan_property, actual_data_size_bytes, actual_data_size_line_thickness
from explain_plan_operator_annotations
*/

	// lots of operators show how many rows were filtered out
	private String rowsRemovedByFilterOrIndexRecheck(Double dblRowsRemovedByFilter, boolean bolRowsRemovedByFilterIsExact, Double dblRowsRemovedByIndexRecheck, boolean bolRowsRemovedByIndexRecheckIsExact) {
		if (dblRowsRemovedByFilter != null && dblRowsRemovedByIndexRecheck == null) {
			return rowsRemovedPhrase(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, "removed by filter");
		}
		if (dblRowsRemovedByFilter == null && dblRowsRemovedByIndexRecheck != null) {
			return rowsRemovedPhrase(dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact, "removed by index recheck");
		}
		if (dblRowsRemovedByFilter != null && dblRowsRemovedByIndexRecheck != null) {
			if (dblRowsRemovedByFilter > dblRowsRemovedByIndexRecheck) {
				return rowsRemovedPhrase(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, "removed by filter");
			}
			return rowsRemovedPhrase(dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact, "removed by index recheck");
		}
		return "";
	}

	/** e.g. {@code 100 removed by join filter}, {@code ~1.2k removed by filter}; omit when 0. */
	private String rowsRemovedPhrase(Double count, boolean exact, String phrase) {
		if (count == null || count <= 0) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		if (!exact) {
			sb.append('~');
		}
		sb.append(Utils.units(count)).append(' ').append(phrase);
		return sb.toString();
	}

	/**
	 * Incremental Sort south line from Presorted Key children.
	 * One key → {@code Presorted by x.proname}; several → {@code Presorted by 3 values}.
	 */
	private String presortedBySouthLine(int idExplainPlan, int idExplainPlanProperty) {
		String strSQL = "select ITEM.operator_name as key_expr\n"
				+ "from explain_plan_properties as LIST_PROP\n"
				+ "inner join explain_plan_properties as ITEM on LIST_PROP.id_explain_plan = ITEM.id_explain_plan\n"
				+ "  and LIST_PROP.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n"
				+ "where LIST_PROP.id_explain_plan = " + idExplainPlan + "\n"
				+ "and LIST_PROP.parent_id_explain_plan_property = " + idExplainPlanProperty + "\n"
				+ "and LIST_PROP.operator_name = 'Presorted Key'\n"
				+ "order by ITEM.id_explain_plan_property\n";
		JsonArray rows = Database.rows(strSQL);
		if (rows == null || rows.isEmpty()) {
			return "";
		}
		if (rows.size() == 1) {
			String key = ((JsonObject) rows.get(0)).getString("key_expr");
			if (key == null || key.isBlank()) {
				return "";
			}
			key = removeDatatypes(key);
			key = removeParenthesis(key);
			return prefaceAndTruncate("Presorted by ", key, 40);
		}
		return "Presorted by " + rows.size() + " values";
	}

	/** Prefer join-filter removals when present; else filter / index-recheck phrasing. */
	private String rowsRemovedSouthLine(Double filter, boolean filterExact,
			Double joinFilter, boolean joinExact,
			Double recheck, boolean recheckExact) {
		String joinLine = rowsRemovedPhrase(joinFilter, joinExact, "removed by join filter");
		if (joinLine != null && !joinLine.isEmpty()) {
			return joinLine;
		}
		return rowsRemovedByFilterOrIndexRecheck(filter, filterExact, recheck, recheckExact);
	}

	/** Parse annotation numeric fields without Integer overflow (huge EXPLAIN values). */
	private Double annotationDouble(JsonObject jsnObject, String key) {
		if (jsnObject == null || key == null) {
			return null;
		}
		Object value = jsnObject.get(key);
		if (value == null) {
			return null;
		}
		if (value instanceof Number) {
			double d = ((Number) value).doubleValue();
			return Double.isFinite(d) ? d : Double.POSITIVE_INFINITY;
		}
		String text = String.valueOf(value).trim();
		if (text.isEmpty() || text.equalsIgnoreCase("null")) {
			return null;
		}
		try {
			double d = Double.parseDouble(text);
			return Double.isFinite(d) ? d : Double.POSITIVE_INFINITY;
		} catch (NumberFormatException ex) {
			// Digit soup beyond Double / non-numeric → treat as over display cap
			return Double.POSITIVE_INFINITY;
		}
	}

	/**
	 * Prefer the larger of a computed total and the raw EXPLAIN property string.
	 * Protects against SQLite/Java int clamping of absurd values.
	 */
	private Double preferLargerAnnotationDouble(JsonObject jsnObject, String totalKey, String rawKey) {
		Double total = annotationDouble(jsnObject, totalKey);
		Double raw = annotationDouble(jsnObject, rawKey);
		if (total == null) {
			return raw;
		}
		if (raw == null) {
			return total;
		}
		return raw > total ? raw : total;
	}

	// REFACTOR - also updates field w/ space of entire operator,
	// operator_graphics_width
	//public void distributeUserSettingsToSouthFields(int intIDExplainPlan) {
	public void copyPropertiesForSouth(int intIDExplainPlan) {
		String strNodeType;
		String strSouth1Text, strSouth2Text, strSouth3Text, strSouth4Text, strSouth5Text;
		String strRelationName, strIndexName, strAlias, strSubplanName, strPeakMemoryUsage;
		String strStrategy, strCommand, strCTEName, strPartialMode;
		Double dblRowsRemovedByFilter, dblRowsRemovedByJoinFilter, dblRowsRemovedByIndexRecheck;
		boolean bolRowsRemovedByFilterIsExact, bolRowsRemovedByJoinFilterIsExact, bolRowsRemovedByIndexRecheckIsExact;
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnObject;
		Double dblTotalExecutionTime;
		//FontMetrics defaultFontMetrics;
		
		//defaultFontMetrics = getFontMetrics(new Font(OPERATOR_FONT_NAME, OPERATOR_FONT_STYLE, withZoom(OPERATOR_FONT_SIZE)));

		strSQL = "select\n"
				+ "*\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnObject = (JsonObject) jsnRows.get(intRow);

				strSouth1Text = "";
				strSouth2Text = "";
				strSouth3Text = "";
				strSouth4Text = "";
				strSouth5Text = "";

				strNodeType = jsnObject.getString("node_type");
				if (strNodeType == null) strNodeType = "";
				boolean textNativeNodeType = isTextNativeNodeTypeLabel(strNodeType);

				// add "Parallel" and/or "Reverse" and/or hash strategy where necessary
				// (skip when Node Type already includes them — typical of text EXPLAIN names)
				if (!textNativeNodeType
						&& jsnObject.getString("parallel_aware") != null
						&& jsnObject.getString("parallel_aware").matches("true") == true) {
					strSouth1Text += "Parallel ";
				}
				if (!textNativeNodeType && jsnObject.getString("partial_mode") != null) {
					strSouth1Text += jsnObject.getString("partial_mode") + " ";
				}
				if (!textNativeNodeType && jsnObject.getString("strategy") != null
						&& jsnObject.getString("strategy").matches("Plain") != true) {
					strSouth1Text += jsnObject.getString("strategy") + " ";
				}
				if (jsnObject.getString("scan_direction") != null && jsnObject.getString("scan_direction").matches("Forward") != true) {
					strSouth1Text += jsnObject.getString("scan_direction") + " ";
				}
				if (jsnObject.getString("sampling_method") != null && jsnObject.getString("sampling_method") != "") {
					String strSamplingMethod = jsnObject.getString("sampling_method");
					strSouth1Text += strSamplingMethod.substring(0, 1).toUpperCase() + strSamplingMethod.substring(1) + " ";
				}

				strSouth1Text += displayNodeTypeName(strNodeType);

				if (jsnObject.getString("filter") != null || jsnObject.getString("join_filter") != null) {
					strSouth1Text += " w/Filter";
				}
				
				if (jsnObject.getString("rows_removed_by_index_recheck") != null) {
					strSouth1Text += " w/Recheck";
				}
				
				strAlias = blankIfNullish(jsnObject.getString("alias"));
				strCommand = blankIfNullish(jsnObject.getString("command"));
				strCTEName = blankIfNullish(jsnObject.getString("cte_name"));
				strIndexName = blankIfNullish(jsnObject.getString("index_name"));
				strPeakMemoryUsage = blankIfNullish(jsnObject.getString("peak_memory_usage"));
				// Values Scan often has no Relation Name; never let Java null become the label "null".
				strRelationName = blankIfNullish(jsnObject.getString("relation_name"));
				strPartialMode = blankIfNullish(jsnObject.getString("partial_mode"));
				dblRowsRemovedByFilter = null;
				dblRowsRemovedByJoinFilter = null;
				dblRowsRemovedByIndexRecheck = null;
				bolRowsRemovedByFilterIsExact = true;
				bolRowsRemovedByJoinFilterIsExact = true;
				bolRowsRemovedByIndexRecheckIsExact = true;

				if (jsnObject.getString("total_rows_removed_by_filter") != null
						|| jsnObject.getString("rows_removed_by_filter") != null) {
					dblRowsRemovedByFilter = preferLargerAnnotationDouble(jsnObject,
							"total_rows_removed_by_filter", "rows_removed_by_filter");
					Integer exactFilter = jsnObject.getInteger("total_rows_removed_by_filter_is_exact");
					bolRowsRemovedByFilterIsExact = (exactFilter != null && exactFilter == 1);
				}
				if (jsnObject.getString("total_rows_removed_by_join_filter") != null
						|| jsnObject.getString("rows_removed_by_join_filter") != null) {
					dblRowsRemovedByJoinFilter = preferLargerAnnotationDouble(jsnObject,
							"total_rows_removed_by_join_filter", "rows_removed_by_join_filter");
					Integer exactJoin = jsnObject.getInteger("total_rows_removed_by_join_filter_is_exact");
					bolRowsRemovedByJoinFilterIsExact = (exactJoin != null && exactJoin == 1);
				}

				if (jsnObject.getString("total_rows_removed_by_index_recheck") != null
						|| jsnObject.getString("rows_removed_by_index_recheck") != null) {
					dblRowsRemovedByIndexRecheck = preferLargerAnnotationDouble(jsnObject,
							"total_rows_removed_by_index_recheck", "rows_removed_by_index_recheck");
					Integer exactRecheck = jsnObject.getInteger("total_rows_removed_by_index_recheck_is_exact");
					bolRowsRemovedByIndexRecheckIsExact = (exactRecheck != null && exactRecheck == 1);
				}
				strStrategy = jsnObject.getString("strategy");
				strSubplanName = jsnObject.getString("subplan_name");
				if (strAlias == null)
					strAlias = "";
				// Literal compare — relation names like *VALUES* are not regexes (matches() would throw).
				if (strAlias != null && strRelationName != null && strAlias.equalsIgnoreCase(strRelationName)) {
					strAlias = "";
				}
				if (strAlias != "") { strAlias = "as " + strAlias; }
				
				if (strNodeType.equals("Aggregate") == true
						|| strNodeType.matches("(?i)(Hash|Group|Mixed)Aggregate")
						|| strNodeType.matches("(?i)(Partial|Finalize)\\s+(Hash|Group|Mixed)?\\s*Aggregate")) {
					strSouth2Text = jsnObject.getString("filter");
					strSouth2Text = removeDatatypes(strSouth2Text);
					strSouth2Text = removeParenthesis(strSouth2Text);
					strSouth2Text = prefaceAndTruncate("Filter: ", strSouth2Text, 40);
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Append") == true) {
					if (strIndexName != null)
						strSouth2Text = strIndexName;
				} else if (strNodeType.equals("BitmapAnd") == true) {
				} else if (strNodeType.equals("BitmapOr") == true) {
				} else if (strNodeType.equals("Bitmap Heap Scan")
						|| strNodeType.equalsIgnoreCase("Parallel Bitmap Heap Scan")) {
					// Text EXPLAIN keeps "Parallel Bitmap Heap Scan" as Node Type.
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = jsnObject.getString("recheck_cond");
					strSouth4Text = removeDatatypes(strSouth4Text);
					strSouth4Text = removeParenthesis(strSouth4Text);
					strSouth4Text = prefaceAndTruncate("Recheck Cond: ", strSouth4Text, 40);
					strSouth5Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Bitmap Index Scan")
						|| strNodeType.equalsIgnoreCase("Parallel Bitmap Index Scan")) {
					strSouth2Text = strIndexName;
					strSouth3Text = jsnObject.getString("index_cond");
					strSouth3Text = removeDatatypes(strSouth3Text);
					strSouth3Text = removeParenthesis(strSouth3Text);
					strSouth3Text = prefaceAndTruncate("Index cond: ", strSouth3Text, 40);
					strSouth4Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("With CTE") == true) {
					if (strCTEName != null)
						strSouth2Text = strCTEName;
				} else if (strNodeType.equals("CTE Scan") == true) {
					strSouth2Text = jsnObject.getString("cte_name");
					strSouth3Text = strAlias;
					strSouth4Text = jsnObject.getString("filter");
					strSouth4Text = removeDatatypes(strSouth4Text);
					strSouth4Text = removeParenthesis(strSouth4Text);
					strSouth4Text = prefaceAndTruncate("Filter: ", strSouth4Text, 40);
					strSouth5Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Custom Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Foreign Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Function Scan") == true) {
					if (strAlias.equalsIgnoreCase(jsnObject.getString("function_name")))
						strSouth2Text = jsnObject.getString("function_call");
					else
						strSouth2Text = strAlias;
				} else if (strNodeType.equals("Gather") == true || strNodeType.equals("Gather Merge") == true) {
					strSouth2Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					if (jsnObject.getString("workers_planned") != null) {
						strSouth3Text = "Workers planned: " + jsnObject.getString("workers_planned");
					}
					if (jsnObject.getString("workers_launched") != null) {
						strSouth4Text = "Workers launched: " + jsnObject.getString("workers_launched");
					}
					if (jsnObject.getString("workers_planned") != null && jsnObject.getString("workers_launched") != null) {
						if (jsnObject.getString("workers_planned").equals(jsnObject.getString("workers_launched"))) {
							strSouth4Text = "";
							strSouth3Text = "Workers planned & launched: " + jsnObject.getString("workers_launched");
						}
					}
				} else if (strNodeType.equals("Group") == true) {
					strSouth2Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Hash") == true) {
					if (strPeakMemoryUsage != null && !strPeakMemoryUsage.isBlank()) {
						strSouth2Text = Utils.kilobytes(Double.parseDouble(strPeakMemoryUsage)) + " RAM";
						if (jsnObject.getString("parallel_aware") != null && jsnObject.getString("parallel_aware").matches("true") == true)
							strSouth2Text += " shared";
						else
							strSouth2Text += " used";
					}
				} else if (strNodeType.equals("Hash Join") == true
						|| strNodeType.matches("(?i)(Parallel\\s+)?Hash(\\s+\\w+)?\\s+Join")) {
					if (!isTextNativeNodeTypeLabel(strNodeType)) {
						strSouth2Text = jsnObject.getString("join_type");
						strSouth2Text = "(" + strSouth2Text + " Join)";
						strSouth3Text = jsnObject.getString("hash_cond");
						strSouth3Text = removeDatatypes(strSouth3Text);
						strSouth3Text = removeParenthesis(strSouth3Text);
						strSouth3Text = prefaceAndTruncate("Hash cond: ", strSouth3Text, 40);
						strSouth4Text = jsnObject.getString("join_filter");
						strSouth4Text = removeDatatypes(strSouth4Text);
						strSouth4Text = removeParenthesis(strSouth4Text);
						strSouth4Text = prefaceAndTruncate("Filter: ", strSouth4Text, 40);
						strSouth5Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					} else {
						// e.g. "Parallel Hash Anti Join" — Hash Cond if present
						strSouth2Text = jsnObject.getString("hash_cond");
						strSouth2Text = removeDatatypes(strSouth2Text);
						strSouth2Text = removeParenthesis(strSouth2Text);
						strSouth2Text = prefaceAndTruncate("Hash cond: ", strSouth2Text, 40);
						strSouth3Text = jsnObject.getString("join_filter");
						strSouth3Text = removeDatatypes(strSouth3Text);
						strSouth3Text = removeParenthesis(strSouth3Text);
						strSouth3Text = prefaceAndTruncate("Filter: ", strSouth3Text, 40);
						strSouth4Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					}
				} else if (strNodeType.equals("Index Only Scan") == true) {
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					strSouth5Text = strIndexName;
				} else if (strNodeType.equals("Index Scan") == true
						|| strNodeType.matches("(?i)Parallel\\s+Index Scan")) {
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					String indexCond = jsnObject.getString("index_cond");
					indexCond = removeDatatypes(indexCond);
					indexCond = removeParenthesis(indexCond);
					indexCond = prefaceAndTruncate("Index cond: ", indexCond, 40);
					String removed = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					if (indexCond != null && !indexCond.isBlank()) {
						// Index Cond at the bottom; Index Name just above it when both exist
						strSouth4Text = (strIndexName != null && !strIndexName.isBlank()) ? strIndexName : removed;
						strSouth5Text = indexCond;
					} else {
						strSouth4Text = removed;
						strSouth5Text = strIndexName;
					}
				} else if (strNodeType.equals("Incremental Sort") == true
						|| strNodeType.matches("(?i)Parallel\\s+Incremental Sort")) {
					Integer idProp = jsnObject.getInteger("id_explain_plan_property");
					if (idProp != null) {
						strSouth2Text = presortedBySouthLine(intIDExplainPlan, idProp.intValue());
					}
				} else if (strNodeType.equals("Limit") == true) {
					if (strSubplanName != null) strSouth2Text = strSubplanName;
				} else if (strNodeType.equals("LockRows") == true) {
				} else if (strNodeType.equals("Materialize") == true) {
				} else if (strNodeType.equals("Memoize") == true) {
					String cacheKey = jsnObject.getString("cache_key");
					if (cacheKey != null && !cacheKey.isBlank()) {
						strSouth2Text = removeDatatypes(cacheKey);
						strSouth2Text = removeParenthesis(strSouth2Text);
						strSouth2Text = prefaceAndTruncate("", strSouth2Text, 40);
					}
					if (strPeakMemoryUsage != null && !strPeakMemoryUsage.isBlank()) {
						strSouth3Text = Utils.kilobytes(Double.parseDouble(strPeakMemoryUsage)) + " RAM used";
					}
				} else if (strNodeType.equals("Merge Append") == true) {
				} else if (strNodeType.equals("Merge Join") == true
						|| strNodeType.matches("(?i)(Parallel\\s+)?Merge(\\s+\\w+)?\\s+Join")) {
					if (!isTextNativeNodeTypeLabel(strNodeType)) {
						strSouth2Text = jsnObject.getString("join_type");
						strSouth2Text = "(" + strSouth2Text + " Join)";
						strSouth3Text = jsnObject.getString("merge_cond");
						strSouth3Text = removeDatatypes(strSouth3Text);
						strSouth3Text = removeParenthesis(strSouth3Text);
						strSouth3Text = prefaceAndTruncate("", strSouth3Text, 40);
						strSouth4Text = jsnObject.getString("join_filter");
						strSouth4Text = removeDatatypes(strSouth4Text);
						strSouth4Text = removeParenthesis(strSouth4Text);
						strSouth4Text = prefaceAndTruncate("Filter: ", strSouth4Text, 40);
						strSouth5Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					} else {
						// Merge Cond if present (e.g. plain or Parallel Merge … Join)
						strSouth2Text = jsnObject.getString("merge_cond");
						strSouth2Text = removeDatatypes(strSouth2Text);
						strSouth2Text = removeParenthesis(strSouth2Text);
						strSouth2Text = prefaceAndTruncate("", strSouth2Text, 40);
						strSouth3Text = jsnObject.getString("join_filter");
						strSouth3Text = removeDatatypes(strSouth3Text);
						strSouth3Text = removeParenthesis(strSouth3Text);
						strSouth3Text = prefaceAndTruncate("Filter: ", strSouth3Text, 40);
						strSouth4Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					}
				} else if (strNodeType.equals("ModifyTable") == true
						|| strNodeType.equalsIgnoreCase("Insert")
						|| strNodeType.equalsIgnoreCase("Update")
						|| strNodeType.equalsIgnoreCase("Delete")
						|| strNodeType.equalsIgnoreCase("Merge")) {
					String operation = jsnObject.getString("operation");
					if (operation == null || operation.isBlank()) {
						operation = strNodeType;
					}
					strSouth2Text = operation;
					if (strSouth2Text.equalsIgnoreCase("insert") == true) {
						strSouth2Text += " into";
					} else if (strSouth2Text.equalsIgnoreCase("delete") == true) {
						strSouth2Text += " from";
					}
					if (strRelationName != null && !strRelationName.isBlank()) {
						strSouth2Text += " " + strRelationName;
					}
					// Merge: keep alias on its own south line ("as t")
					if (operation.equalsIgnoreCase("merge") == true) {
						strSouth3Text = strAlias;
					} else if (strAlias != null && !strAlias.isBlank()) {
						strSouth2Text += " " + strAlias;
					}
				} else if (strNodeType.equals("Named Tuplestore Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Nested Loop") == true
						|| strNodeType.matches("(?i)Nested Loop(\\s+\\w+\\s+Join)?")) {
					if (!isTextNativeNodeTypeLabel(strNodeType)) {
						strSouth2Text = jsnObject.getString("join_type");
						strSouth2Text = "(" + strSouth2Text + " Join)";
						strSouth3Text = jsnObject.getString("join_filter");
						strSouth3Text = removeDatatypes(strSouth3Text);
						strSouth3Text = removeParenthesis(strSouth3Text);
						strSouth3Text = prefaceAndTruncate("Filter: ", strSouth3Text, 40);
						strSouth4Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					} else {
						strSouth2Text = jsnObject.getString("join_filter");
						strSouth2Text = removeDatatypes(strSouth2Text);
						strSouth2Text = removeParenthesis(strSouth2Text);
						strSouth2Text = prefaceAndTruncate("Filter: ", strSouth2Text, 40);
						strSouth3Text = rowsRemovedSouthLine(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact,
								dblRowsRemovedByJoinFilter, bolRowsRemovedByJoinFilterIsExact,
								dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
					}
				} else if (strNodeType.equals("ProjectSet") == true) {
				} else if (strNodeType.equals("Recursive Union") == true) {
				} else if (strNodeType.equals("Result") == true) {
					strSouth2Text = jsnObject.getString("one_time_filter");
					strSouth2Text = removeDatatypes(strSouth2Text);
					strSouth2Text = removeParenthesis(strSouth2Text);
					strSouth2Text = prefaceAndTruncate("", strSouth2Text, 40);
					if (strSubplanName != null)
						strSouth3Text = strSubplanName;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Sample Scan") == true) {
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = jsnObject.getString("filter");
					strSouth4Text = removeDatatypes(strSouth4Text);
					strSouth4Text = removeParenthesis(strSouth4Text);
					strSouth4Text = prefaceAndTruncate("", strSouth4Text, 40);
					strSouth5Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Seq Scan") == true
						|| strNodeType.matches("(?i)Parallel\\s+Seq Scan")) {
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = jsnObject.getString("filter");
					strSouth4Text = removeDatatypes(strSouth4Text);
					strSouth4Text = removeParenthesis(strSouth4Text);
					strSouth4Text = prefaceAndTruncate("Filter: ", strSouth4Text, 40);
					strSouth5Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("SetOp") == true) {
					if (strCommand != null)
						strSouth2Text = strCommand;
				} else if (strNodeType.equals("Sort") == true) {
					if (jsnObject.getString("sort_space_type") != null)
						strSouth1Text = jsnObject.getString("sort_space_type") + " " + strSouth1Text;
					strSouth2Text = jsnObject.getString("sort_space_used");
					if (strSouth2Text == null || strSouth2Text.isEmpty()) {
						strSouth2Text = "";
					} else {
						strSouth2Text = Utils.kilobytes(Double.parseDouble(strSouth2Text)); // it's in kb, not pages
						strSouth2Text += " ";
						if (jsnObject.getString("sort_space_type") != null
								&& jsnObject.getString("sort_space_type").equalsIgnoreCase("Memory")) {
							strSouth2Text += "RAM";
						} else {
							strSouth2Text += "space";
						}
						strSouth2Text += " used";
					}
					if (jsnObject.getString("sort_method") != null) {
						strSouth3Text = jsnObject.getString("sort_method");
					}
				} else if (strNodeType.equals("Subquery Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = jsnObject.getString("filter");
					strSouth3Text = removeDatatypes(strSouth3Text);
					strSouth3Text = removeParenthesis(strSouth3Text);
					strSouth3Text = prefaceAndTruncate("Filter: ", strSouth3Text, 40);
					strSouth4Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Table Function Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Tid Range Scan") == true) {
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Tid Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("Unique") == true) {
				} else if (strNodeType.equals("Values Scan") == true) {
					// south_1 = "Values Scan"; south_2 = Relation Name; south_3 = as Alias
					strSouth2Text = strRelationName;
					strSouth3Text = strAlias;
					strSouth4Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				} else if (strNodeType.equals("WindowAgg") == true) {
				} else if (strNodeType.equals("WorkTable Scan") == true) {
					strSouth2Text = strAlias;
					strSouth3Text = rowsRemovedByFilterOrIndexRecheck(dblRowsRemovedByFilter, bolRowsRemovedByFilterIsExact, dblRowsRemovedByIndexRecheck, bolRowsRemovedByIndexRecheckIsExact);
				}
								
				// Strip any remaining PG casts (NULL::name, ::anyarray, ::real[], …)
				strSouth1Text = removeDatatypes(strSouth1Text);
				strSouth2Text = removeDatatypes(strSouth2Text);
				strSouth3Text = removeDatatypes(strSouth3Text);
				strSouth4Text = removeDatatypes(strSouth4Text);
				strSouth5Text = removeDatatypes(strSouth5Text);

				// "" not null — Java string concat turns null into the literal "null" in SQL.
				strSouth1Text = blankIfNullish(strSouth1Text).replace("'", "''");
				strSouth2Text = blankIfNullish(strSouth2Text).replace("'", "''");
				strSouth3Text = blankIfNullish(strSouth3Text).replace("'", "''");
				strSouth4Text = blankIfNullish(strSouth4Text).replace("'", "''");
				strSouth5Text = blankIfNullish(strSouth5Text).replace("'", "''");
		
				// shift south text up where necessary
				if (strSouth4Text == "" && strSouth5Text != "") {
					strSouth4Text = strSouth5Text;
					strSouth5Text = "";
				}
				if (strSouth3Text == "" && strSouth4Text != "") {
					strSouth3Text = strSouth4Text;
					strSouth4Text = "";
				}
				if (strSouth2Text == "" && strSouth3Text != "") {
					strSouth2Text = strSouth3Text;
					strSouth3Text = "";
				}
				// repeated, b/c middle slots may be blank again after a shift
				if (strSouth4Text == "" && strSouth5Text != "") {
					strSouth4Text = strSouth5Text;
					strSouth5Text = "";
				}
				if (strSouth3Text == "" && strSouth4Text != "") {
					strSouth3Text = strSouth4Text;
					strSouth4Text = "";
				}

				strSQL += "update explain_plan_operator_annotations set\n";
				strSQL += "south_1_text = '" + strSouth1Text + "'\n";
				strSQL += ", south_2_text = '" + strSouth2Text + "'\n";
				strSQL += ", south_3_text = '" + strSouth3Text + "'\n";
				strSQL += ", south_4_text = '" + strSouth4Text + "'\n";
				strSQL += ", south_5_text = '" + strSouth5Text + "'\n";
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += jsnObject.get("id_explain_plan_property");
				strSQL += ";\n";
			}

			strSQL += "update explain_plan_operator_annotations set\n";
			strSQL += "south_1_text = null where south_1_text = '' or lower(south_1_text) = 'null'\n";
			strSQL += "and id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += ";\n";
			strSQL += "update explain_plan_operator_annotations set\n";
			strSQL += "south_2_text = null where south_2_text = '' or lower(south_2_text) = 'null'\n";
			strSQL += "and id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += ";\n";
			strSQL += "update explain_plan_operator_annotations set\n";
			strSQL += "south_3_text = null where south_3_text = '' or lower(south_3_text) = 'null'\n";
			strSQL += "and id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += ";\n";
			strSQL += "update explain_plan_operator_annotations set\n";
			strSQL += "south_4_text = null where south_4_text = '' or lower(south_4_text) = 'null'\n";
			strSQL += "and id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += ";\n";
			strSQL += "update explain_plan_operator_annotations set\n";
			strSQL += "south_5_text = null where south_5_text = '' or lower(south_5_text) = 'null'\n";
			strSQL += "and id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += ";\n";
			
			// update south text of root operator
			strSQL += "update explain_plan_operator_annotations as EPOA set\n";
			strSQL += "south_1_text = 'Actual rows: ' || case\n";
			strSQL += "  when (select total_actual_rows from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) is null then 'n/a' else (select printf('%,d', total_actual_rows) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) end\n";
			strSQL += ", south_2_text = 'Estimated rows: ' || case\n";
			strSQL += "  when (select plan_rows from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) is null then 'n/a' else (select printf('%,d', plan_rows) from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) end\n";
			strSQL += ", south_3_text = 'Mass (using Actual Rows): ' || case\n";
			strSQL += "  when (select actual_data_size_units_string from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) is null then 'n/a' else (select actual_data_size_units_string from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) end\n";
			strSQL += ", south_4_text = 'Mass (using Est Rows): ' || case\n";
			strSQL += "  when (select estimated_data_size_units_string from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) is null then 'n/a' else (select estimated_data_size_units_string from explain_plan_operator_annotations where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property > -1 order by id_explain_plan_property limit 1) end\n";
			strSQL += "where EPOA.id_explain_plan = " + intIDExplainPlan + "\n";
			strSQL += "and EPOA.id_explain_plan_property = -1;\n";
		
			dblTotalExecutionTime = (Double) Database.row("select execution_time_ms from explain_plan_generated_values where id_explain_plan = " + intIDExplainPlan).get("execution_time_ms");
			
			if (dblTotalExecutionTime != null) {
				strSQL += "update explain_plan_operator_annotations as EPOA set\n";
				strSQL += "south_5_text = 'Total execution time: " + Utils.elapsed_time_ms_one_decimal((double) dblTotalExecutionTime) + "'\n";
				strSQL += "where EPOA.id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and EPOA.id_explain_plan_property = -1;\n";
			} else {
				strSQL += "update explain_plan_operator_annotations as EPOA set\n";
				strSQL += "south_5_text = null\n";
				strSQL += "where EPOA.id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and EPOA.id_explain_plan_property = -1;\n";
			}
			
			strSQL = "begin transaction;\n" + strSQL + "commit;\n";
			if (bolShowSQL == true) { System.out.println(strSQL); }
			Database.dml(strSQL);
		}
/*		
		strSQL = "select * from explain_plan_generated_values where id_explain_plan = " + idExplainPlan;
		strDrawString = "Total execution time: ";
		if (jsnRow.get("execution_time_ms") != null) {
			strDrawString += Utils.elapsed_time_ms((double) jsnRow.get("execution_time_ms"));
		} else {
			strDrawString += "(not found in query plan)";
		}
*/		
		
	}

/*
select cost_label_string, disk_plus_ram_label_string, disk_label_string, ram_label_string, exclusive_time_label_string
, arrow_text
from explain_plan_operator_annotations
*/

	/*
	method name:
		copyPropertiesForWorkers
	description:
	update in explain_plan_operator_workers:
		actual_data_size_bytes, disk_pages, disk_plus_ram_pages, ram_pages, exclusive_time_ms
		, actual_data_size_units_string, actual_rows_units_string, disk_units_string, disk_plus_ram_units_string, exclusive_time_units_string, ram_units_string 
	*/
	public void copyPropertiesForWorkers(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		boolean bolShowTiming = false;
		String strSQL;
		JsonArray jsnRows;
		JsonObject jsnRow;
		
		// consider concatenating sql commands later
		
		if (bolShowTiming == true) { System.out.println("before copyPropertiesForWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		// set per-operator totals
		strSQL =
/*
				"update explain_plan_operator_workers set\n" +
				//"actual_data_size_bytes = cast(actual_rows as numeric) * cast(actual_loops as numeric) * 8192\n" + 
				//"actual_data_size_bytes = actual_rows*1.0 * actual_loops * 8192\n" +
				"disk_pages = coalesce(shared_read_blocks, 0) + coalesce(shared_dirtied_blocks, 0) + coalesce(shared_written_blocks, 0) + coalesce(temp_read_blocks, 0) + coalesce(temp_written_blocks, 0)\n" + 
				", disk_plus_ram_pages = coalesce(shared_read_blocks, 0) + coalesce(shared_dirtied_blocks, 0) + coalesce(shared_written_blocks, 0) + coalesce(temp_read_blocks, 0) + coalesce(temp_written_blocks, 0) + coalesce(local_hit_blocks, 0) + coalesce(local_read_blocks, 0) + coalesce(local_dirtied_blocks, 0) + coalesce(local_written_blocks, 0) + coalesce(shared_hit_blocks, 0)\n" +
				", ram_pages = coalesce(local_hit_blocks, 0) + coalesce(local_read_blocks, 0) + coalesce(local_dirtied_blocks, 0) + coalesce(local_written_blocks, 0) + coalesce(shared_hit_blocks, 0)\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n" +
*/				
				// Worker mass = (Actual Rows × Actual Loops) × plan_width from the parent operator.
				// Actual Rows is per-loop; without × loops, NL inners look like 1 row / width bytes.
				"update explain_plan_operator_workers as SET_EPOW set\n" +
				"actual_data_size_bytes = (select\n" +
				"  case\n" +
				"    when EPOW.actual_rows is null then null\n" +
				"    when EPOA.plan_width is null or trim(EPOA.plan_width) = '' then null\n" +
				"    else EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1) * cast(EPOA.plan_width as real)\n" +
				"  end\n" +
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  inner join explain_plan_operator_workers as EPOW on EPOA.id_explain_plan = EPOW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = EPOW.id_explain_plan_property\n" + 
				"  where EPOA.id_explain_plan = SET_EPOW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOW.id_explain_plan_property\n" + 
				"    and EPOW.worker_number = SET_EPOW.worker_number\n" + 
				")\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";

				// old way
				// update amount of time spent per worker
				//"update explain_plan_operator_workers set\n" + 
				//"exclusive_time_ms = actual_total_time_ms\n" + 
				//"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				//";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }
				
/*
select id_explain_plan_property, worker_number, actual_data_size_bytes
, disk_pages, disk_plus_ram_pages, exclusive_time_ms, ram_pages
from explain_plan_operator_workers order by id_explain_plan_property, worker_number
*/
		
		// set elapsed time and units string numerics for each operator
		// doing it RBAR style b/c I'm too lazy to write
		// sql code to convert time/pages/bytes to units
		// formatted prettily
		strSQL = "select\n"
				+ "id_explain_plan_property, worker_number, actual_data_size_bytes, actual_rows, difference_time_ms\n"
				+ ", actual_loops\n"
				+ ", exclusive_time_ms\n"
				+ "from explain_plan_operator_workers\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_workers set\n";
				strSQL += "actual_data_size_units_string = ";
				if (jsnRow.get("actual_data_size_bytes") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.bytes(jsnRow.getDouble("actual_data_size_bytes"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("actual_data_size_bytes") + " bytes";
				}
				strSQL += "\n";
				strSQL += ", actual_rows_units_string = ";
				Double workerRevisedRows = Pev2Metrics.revisedRows(
						toDouble(jsnRow.get("actual_rows")), toDouble(jsnRow.get("actual_loops")));
				if (workerRevisedRows == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.units(workerRevisedRows.doubleValue());
					strSQL += "'";
				}
				strSQL += "\n";
				strSQL += ", difference_time_units_string = ";
				if (jsnRow.get("difference_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("difference_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("difference_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += ", exclusive_time_units_string = ";
				if (jsnRow.get("exclusive_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("exclusive_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("exclusive_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property") + "\n";
				strSQL += "and worker_number = ";
				strSQL += (Integer) jsnRow.get("worker_number");
				strSQL += ";\n";
			}
			strSQL = "begin transaction;\n" + strSQL + "commit;\n";
			if (bolShowSQL == true) { System.out.println(strSQL); }
			Database.dml(strSQL);
			
/*
select id_explain_plan_property, worker_number
--, actual_data_size_bytes, actual_data_size_units_string
--, actual_rows, actual_rows_units_string
, disk_pages, disk_units_string
--, disk_plus_ram_pages, disk_plus_ram_units_string
--, exclusive_time_ms, exclusive_time_units_string
--, ram_pages, ram_units_string
from explain_plan_operator_workers order by id_explain_plan_property, worker_number
*/
			if (bolShowTiming == true) { System.out.println("after copyPropertiesForWorkers: " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		}
	}
	
	/*
	method name:
		copyPropertiesForParallelLeaders
	description:
	update in explain_plan_operator_annotations:
	 	parallel_leader_local_dirtied_blocks, parallel_leader_local_hit_blocks, parallel_leader_local_read_blocks, parallel_leader_local_written_blocks
	 	, parallel_leader_shared_dirtied_blocks, parallel_leader_shared_hit_blocks, parallel_leader_shared_read_blocks, parallel_leader_shared_written_blocks
	 	, parallel_leader_temp_read_blocks, parallel_leader_temp_written_blocks
	 	(parallel_leader_*_blocks above depend on explain_plan_operator_workers.*_blocks)
	 	, parallel_leader_actual_rows, // no need to update; it's already in the json plan  
		, parallel_leader_actual_data_size_bytes, parallel_leader_disk_pages, parallel_leader_disk_plus_ram_pages, parallel_leader_ram_pages
		// below is rbar
		, parallel_leader_actual_rows_units_string, parallel_leader_actual_data_size_units_string, parallel_leader_disk_plus_ram_units_string
		, parallel_leader_disk_units_string, parallel_leader_exclusive_time_units_string, parallel_leader_ram_units_string
	*/
	public void copyPropertiesForParallelLeaders(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strRetrieveSQL;
		String strSQL = "";
		JsonArray jsnRows;
		JsonObject jsnRow;
		boolean bolShowTiming = false;
		
		if (bolShowTiming == true) { System.out.println("before setOperatorParallelLeaders (1): " + new SimpleDateFormat("kk:mm:ss.S").format(new Date())); }

		strRetrieveSQL = "select\n" +
				"id_explain_plan_property, parallel_leader_actual_data_size_bytes, parallel_leader_actual_rows\n" +
				", parallel_leader_exclusive_time_ms\n" +
				"from explain_plan_operator_annotations as EPOA\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n";

		if (bolShowSQL == true) { System.out.println(strRetrieveSQL); }
	
		jsnRows = Database.rows(strRetrieveSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";
				strSQL += "parallel_leader_actual_rows_units_string = ";
				if (jsnRow.get("parallel_leader_actual_rows") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.units(jsnRow.getDouble("parallel_leader_actual_rows"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("parallel_leader_actual_rows") + " rows";
				}
				strSQL += "\n";
				strSQL += ", parallel_leader_actual_data_size_units_string = ";
				if (jsnRow.get("parallel_leader_actual_data_size_bytes") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.bytes(jsnRow.getDouble("parallel_leader_actual_data_size_bytes"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("parallel_leader_actual_data_size_bytes") + " bytes";
				}
				strSQL += "\n";
				strSQL += ", parallel_leader_exclusive_time_units_string = ";
				if (jsnRow.get("parallel_leader_exclusive_time_ms") == null) {
					strSQL += "null";
				} else {
					strSQL += "'";
					strSQL += Utils.elapsed_time_ms(jsnRow.getDouble("parallel_leader_exclusive_time_ms"));
					strSQL += "'";
					//strSQL += " -- " + jsnRow.get("parallel_leader_exclusive_time_ms") + " ms";
				}
				strSQL += "\n";
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property");
				strSQL += ";\n";
			}
			if (bolShowSQL == true) { System.out.println(strSQL); }
			if (strSQL != "") { Database.dml(strSQL); strSQL = ""; }
		}
	}
	
/*
method name:
	calculatePercentagesBetweenWorkersAndParallelLeaders
summary:
	calculate PL and worker percentage strings: mass, rows, time diff., excl. time
description:
update in explain_plan_operator_annotations:
parallel_leader_exclusive_time_percentage_string, parallel_leader_actual_rows_percentage_string
, parallel_leader_actual_data_size_percentage_string
update in explain_plan_operator_workers:
	actual_data_size_percentage_string, actual_rows_percentage_string, exclusive_time_percentage_string
*/
	public void calculatePercentagesBetweenWorkersAndParallelLeaders(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		//JsonArray jsnRows;
		//JsonObject jsnRow;

		// set percentage string numerics for explain_plan_operator_annotations / exclusive_time_ms
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"(parallel_leader_actual_data_size_percentage_string, parallel_leader_actual_rows_percentage_string\n" +
				", parallel_leader_difference_time_percentage_string\n" +
				", parallel_leader_exclusive_time_percentage_string\n" +
				") = (select \n" +
				"case\n" + 
				"  when parallel_leader_actual_data_size_bytes is null or actual_data_size_bytes = 0 then null\n" + 
				//"  when parallel_leader_actual_data_size_bytes is null or actual_data_size_bytes = 0 then 0\n" +
				"  when parallel_leader_actual_data_size_bytes*1.0 / actual_data_size_bytes < 0.01 then 0\n" + 
				"  when parallel_leader_actual_data_size_bytes*1.0 / actual_data_size_bytes < 0.1 then round(parallel_leader_actual_data_size_bytes*1.0 / actual_data_size_bytes, 3) * 100\n" + 
				"  else cast((parallel_leader_actual_data_size_bytes*1.0 / actual_data_size_bytes) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				", case\n" + 
				"  when parallel_leader_actual_rows is null or total_actual_rows = 0 then null\n" + 
				//"  when parallel_leader_actual_rows is null or total_actual_rows = 0 then 0\n" +
				"  when parallel_leader_actual_rows*1.0 / total_actual_rows < 0.01 then 0\n" + 
				"  when parallel_leader_actual_rows*1.0 / total_actual_rows < 0.1 then round(parallel_leader_actual_rows*1.0 / total_actual_rows, 3) * 100\n" + 
				"  else cast((parallel_leader_actual_rows*1.0 / total_actual_rows) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				", case\n" + 
				"  when parallel_leader_difference_time_ms is null or difference_time_ms = 0 then null\n" + 
				//"  when parallel_leader_difference_time_ms is null or difference_time_ms = 0 then 0\n" +
				"  when parallel_leader_difference_time_ms*1.0 / difference_time_ms < 0.01 then 0\n" + 
				"  when parallel_leader_difference_time_ms*1.0 / difference_time_ms < 0.1 then round(parallel_leader_difference_time_ms*1.0 / difference_time_ms, 3) * 100\n" + 
				"  else cast((parallel_leader_difference_time_ms*1.0 / difference_time_ms) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				", case\n" + 
				"  when parallel_leader_exclusive_time_ms is null or exclusive_time_ms = 0 then null\n" +
				//"  when parallel_leader_exclusive_time_ms is null or exclusive_time_ms = 0 then 0\n" +
				"  when parallel_leader_exclusive_time_ms*1.0 / exclusive_time_ms < 0.01 then 0\n" + 
				"  when parallel_leader_exclusive_time_ms*1.0 / exclusive_time_ms < 0.1 then round(parallel_leader_exclusive_time_ms*1.0 / exclusive_time_ms, 3) * 100\n" + 
				"  else cast((parallel_leader_exclusive_time_ms*1.0 / exclusive_time_ms) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				");\n";
				
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// set percentage string numerics for explain_plan_operator_workers:
		// actual_data_size_percentage_string, exclusive_time_percentage_string
		strSQL = "update explain_plan_operator_workers as EPOW set\n" + 
				"(actual_data_size_percentage_string, actual_rows_percentage_string, difference_time_percentage_string, exclusive_time_percentage_string\n" +
				//", ram_percentage_string\n" +
				") = (select\n" +
				"case\n" + 
				"  when EPOW.actual_data_size_bytes is null or EPOA.actual_data_size_bytes = 0 then null\n" + 
				"  when EPOW.actual_data_size_bytes*1.0 / EPOA.actual_data_size_bytes < 0.01 then 0\n" + 
				"  when EPOW.actual_data_size_bytes*1.0 / EPOA.actual_data_size_bytes < 0.1 then round(EPOW.actual_data_size_bytes*1.0 / EPOA.actual_data_size_bytes, 3) * 100\n" + 
				"  else cast((EPOW.actual_data_size_bytes*1.0 / EPOA.actual_data_size_bytes) * 100 + 0.5 as integer)\n" + 
				"end\n" + 
				", case\n" + 
				"  when EPOW.actual_rows is null or EPOA.total_actual_rows = 0 or EPOA.total_actual_rows is null then null\n" + 
				"  when (EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1)) / EPOA.total_actual_rows < 0.01 then 0\n" + 
				"  when (EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1)) / EPOA.total_actual_rows < 0.1 then round((EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1)) / EPOA.total_actual_rows, 3) * 100\n" + 
				"  else cast(((EPOW.actual_rows * 1.0 * coalesce(EPOW.actual_loops, 1)) / EPOA.total_actual_rows) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				// worker time difference % = worker time difference / operator time difference
				", case\n" + 
				"  when EPOW.difference_time_ms is null or EPOA.difference_time_ms = 0 then null\n" + 
				"  when EPOW.difference_time_ms*1.0 / EPOA.difference_time_ms < 0.01 then 0\n" + 
				"  when EPOW.difference_time_ms*1.0 / EPOA.difference_time_ms < 0.1 then round(EPOW.difference_time_ms*1.0 / EPOA.difference_time_ms, 3) * 100\n" + 
				"  else cast((EPOW.difference_time_ms*1.0 / EPOA.difference_time_ms) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				
				", case\n" + 
				"  when EPOW.exclusive_time_ms is null or EPOA.exclusive_time_ms = 0 then null\n" + 
				"  when EPOW.exclusive_time_ms*1.0 / EPOA.exclusive_time_ms < 0.01 then 0\n" + 
				"  when EPOW.exclusive_time_ms*1.0 / EPOA.exclusive_time_ms < 0.1 then round(EPOW.exclusive_time_ms*1.0 / EPOA.exclusive_time_ms, 3) * 100\n" + 
				"  else cast((EPOW.exclusive_time_ms*1.0 / EPOA.exclusive_time_ms) * 100 + 0.5 as integer)\n" + 
				"end\n" +
				"from explain_plan_operator_annotations as EPOA\n" +
				"where EPOW.id_explain_plan = EPOA.id_explain_plan and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"and EPOW.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				")\n" +
				"where exists (\n" +
				"  select EPOA.exclusive_time_ms\n" +
				"  from explain_plan_operator_annotations as EPOA\n" +
				"  where EPOW.id_explain_plan = EPOA.id_explain_plan and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"  and EPOW.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				");\n";
				
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

	}

	// set highlights. There are different rules for mass, rows, time diff, and excl time.
	public void setHighlightFlagsFromWorkerAndParallelLeaderPercentageStrings(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;
		int maxDeviationPercentage = 25;
		
		// PL time difference and exclusive time: should be close to 100%
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" + 
				"parallel_leader_difference_time_highlight = case\n" +
				"    when difference_time_ms > 0 and (parallel_leader_difference_time_percentage_string*1.0 < 80 or parallel_leader_difference_time_percentage_string*1.0 >= 110) then 1\n" + 
				"    else 0\n" +
				"  end\n" +
				", parallel_leader_exclusive_time_highlight = case\n" +
				"    when exclusive_time_ms > 0 and (parallel_leader_exclusive_time_percentage_string*1.0 < 80 or parallel_leader_exclusive_time_percentage_string*1.0 >= 110) then 1\n" + 
				"    else 0\n" +
				"  end\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// PL mass and rows: should be evenly divided between PL and workers
		// calculate what min and max values to start highlighting based
		// on # of workers + parallel leader, for explain_plan_operator_annotations
		strSQL = "with cteDeviationsForDelegatedWork as (\n" + 
				"  select id_explain_plan, id_explain_plan_property, count(*) as num_workers\n" + 
				"  , (100.0/(count(*)+1)) - (100.0/(count(*)+1)) * (" + maxDeviationPercentage + "*1.0)/100 as min_dev\n" +
				"  , (100.0/(count(*)+1)) + (100.0/(count(*)+1)) * (" + maxDeviationPercentage + "*1.0)/100 as max_dev\n" +
				"  from explain_plan_operator_workers\n" +
				"  group by id_explain_plan, id_explain_plan_property\n" + 
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" + 
				"(parallel_leader_actual_data_size_highlight, parallel_leader_actual_rows_highlight\n" +
				") = (select\n" +
				"case\n" +
				"  when parallel_leader_actual_data_size_percentage_string*1.0 < CTE.min_dev or parallel_leader_actual_data_size_percentage_string*1.0 > CTE.max_dev then 1\n" + 
				"  else 0\n" +
				"end\n" +
				",case\n" +
				"  when parallel_leader_actual_rows_percentage_string*1.0 < CTE.min_dev or parallel_leader_actual_rows_percentage_string*1.0 > CTE.max_dev then 1\n" + 
				"  else 0\n" +
				"end\n" +
				"from cteDeviationsForDelegatedWork as CTE where EPOA.id_explain_plan = CTE.id_explain_plan\n" + 
				"  and EPOA.id_explain_plan_property = CTE.id_explain_plan_property\n" +
				")\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// worker time difference and exclusive time: should be close to 100%
		// from explain_plan_operator_workers / parallel_leader_exclusive_time_highlight:
		strSQL = "update explain_plan_operator_workers set\n" +
				"difference_time_highlight_1 = case\n" +
				"    when difference_time_percentage_string*1.0 < 80 or difference_time_percentage_string*1.0 >= 110 then 1\n" + 
				"    else 0\n" +
				"  end\n" +
				", exclusive_time_highlight_1 = case\n" +
				"    when exclusive_time_percentage_string*1.0 < 80 or exclusive_time_percentage_string*1.0 >= 110 then 1\n" + 
				"    else 0\n" +
				"  end\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// worker mass and rows: should be evenly divided between PL and workers
		// calculate what min and max values to start highlighting based
		// on # of workers + parallel leader, for explain_plan_operator_workers
		// NEXT: update actual_mass_highlight_1
		strSQL = "with cteDeviationsForDelegatedWork as (\n" + 
				"  select id_explain_plan, id_explain_plan_property, count(*) as num_workers\n" + 
				"  , (100.0/(count(*)+1)) - (100.0/(count(*)+1)) * (" + maxDeviationPercentage + "*1.0)/100 as min_dev\n" + 
				"  , (100.0/(count(*)+1)) + (100.0/(count(*)+1)) * (" + maxDeviationPercentage + "*1.0)/100 as max_dev\n" + 
				"  from explain_plan_operator_workers\n" + 
				"  group by id_explain_plan, id_explain_plan_property\n" + 
				")\n" + 
				"update explain_plan_operator_workers as EPOW set\n" + 
				"(actual_data_size_highlight_1, actual_rows_highlight_1\n" +
				") = (select\n" + 
				"case\n" + 
				"  when actual_data_size_percentage_string*1.0 < CTE.min_dev or actual_data_size_percentage_string*1.0 > CTE.max_dev then 1\n" + 
				"  else 0\n" + 
				"end\n" + 
				",case\n" + 
				"  when actual_rows_percentage_string*1.0 < CTE.min_dev or actual_rows_percentage_string*1.0 > CTE.max_dev then 1\n" + 
				"  else 0\n" + 
				"end\n" +
				"from cteDeviationsForDelegatedWork as CTE where EPOW.id_explain_plan = CTE.id_explain_plan\n" + 
				"  and EPOW.id_explain_plan_property = CTE.id_explain_plan_property\n" + 
				")\n" + 
				"where EPOW.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		

/*
select id_explain_plan_property, worker_number
--, actual_data_size_label_string, actual_data_size_highlight_1
--, actual_rows_label_string, actual_rows_highlight_1
--, disk_label_string, disk_highlight_1
--, disk_plus_ram_label_string, disk_plus_ram_highlight_1
--, exclusive_time_label_string, exclusive_time_highlight_1
, ram_label_string, ram_highlight_1
from explain_plan_operator_workers order by id_explain_plan_property, worker_number
*/		
	}
	

	/*
	method name:
		returnLabelStringColumnAssignment
	description:
	accepts different strings if % >0 or % <=0, and column names
	returns a formatted sql string for updating a label_string (like actual_rows_label_string, parallel_leader_exclusive_time_label_string, et al).
	returned strings can get pretty long, reduces potential for errors (esp. column names) and simplifies formatting changes
	*/
	private String returnLabelStringColumnAssignment(String aboveZeroPercentString, String nonAboveZeroPercentString, String percentageColumn, String unitsColumn) {
		String strCase;
		strCase = "replace("
			+ "case when coalesce(" + percentageColumn + ", 0)*1.0 > 0 then replace('" + aboveZeroPercentString + "', '{units}', coalesce(" + unitsColumn + ", 0)) "
			+ "else replace('" + nonAboveZeroPercentString + "', '{units}', coalesce(" + unitsColumn + ", 0)) end"
			+ ", '{percentage}', case when coalesce(" + percentageColumn + ", 0)*1.0 > 1000 then '> 1000' else coalesce(" + percentageColumn + ", 0) end)";
		return strCase;
	}
	
	/*
	method name:
		updateWorkerLabelStrings
	description:
	update in explain_plan_operator_workers:
	worker_title_label_string, actual_data_size_label_string, actual_rows_label_string, disk_label_string, disk_plus_ram_label_string
	, exclusive_time_label_string, ram_label_string
	*/
	public void updateWorkerLabelStrings(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;

		// set worker title to south_1 text + " worker # " + worker_number
		strSQL = "update explain_plan_operator_workers as EPOW set\n" +
				"worker_title_label_string = (\n" +
				"  select node_type from explain_plan_operator_annotations\n" +
				"  where id_explain_plan = EPOW.id_explain_plan\n" +
				"    and id_explain_plan_property = EPOW.id_explain_plan_property\n" +
				") || ' worker # ' || worker_number\n" +
				"where EPOW.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, worker_number, worker_title_label_string
from explain_plan_operator_workers
*/

		// assign values
		strSQL = "update explain_plan_operator_workers as EPOW set\n"
			+ "actual_data_size_label_string = " + returnLabelStringColumnAssignment("Mass: {percentage}% ({units})", "Mass: {units}", "actual_data_size_percentage_string", "actual_data_size_units_string") + "\n"
			+ ", actual_rows_label_string = " + returnLabelStringColumnAssignment("Actual Rows: {percentage}% ({units})", "Actual Rows: {units}", "actual_rows_percentage_string", "actual_rows_units_string") + "\n"
			+ ", difference_time_label_string = " + returnLabelStringColumnAssignment("Time Diff: {percentage}% ({units})", "Time Diff: {units}", "difference_time_percentage_string", "difference_time_units_string") + "\n" 
			+ ", exclusive_time_label_string = " + returnLabelStringColumnAssignment("Opr Time: {percentage}% ({units})", "Opr Time: {units}", "exclusive_time_percentage_string", "exclusive_time_units_string") + "\n" 
			+ "where EPOW.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n"
			+ ";\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

/*
select id_explain_plan_property, worker_number
, actual_data_size_percentage_string, actual_data_size_units_string, actual_data_size_label_string
, exclusive_time_percentage_string, exclusive_time_units_string, exclusive_time_label_string
from explain_plan_operator_workers
*/

	}
	
	/*
	method name:
		updateParallelLeaderLabelStrings
	description:
	update in explain_plan_operator_annotations:
	, parallel_leader_actual_data_size_label_string, parallel_leader_actual_rows_label_string, parallel_leader_disk_label_string
	, parallel_leader_disk_plus_ram_label_string, parallel_leader_exclusive_time_label_string, parallel_leader_ram_label_string
	, parallel_leader_title_label_string
	*/
	public void updateParallelLeaderLabelStrings(int intIDExplainPlan) {
		boolean bolShowSQL = false;
		String strSQL;

		// set worker title to south_1 text + " worker # " + worker_number
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" +
				"parallel_leader_title_label_string = node_type || ' parallel leader'\n" +
				"where id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" +
				";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, parallel_leader_title_label_string
, parallel_leader_actual_data_size_label_string, parallel_leader_exclusive_time_label_string 
from explain_plan_operator_annotations
*/
		// assign values
		strSQL = "update explain_plan_operator_annotations as EPOA set\n"
			+ "parallel_leader_actual_data_size_label_string = " + returnLabelStringColumnAssignment("Mass: {percentage}% ({units})", "Mass: {units}", "parallel_leader_actual_data_size_percentage_string", "parallel_leader_actual_data_size_units_string") + "\n"
			+ ", parallel_leader_actual_rows_label_string = " + returnLabelStringColumnAssignment("Actual Rows: {percentage}% ({units})", "Actual Rows: {units}", "parallel_leader_actual_rows_percentage_string", "parallel_leader_actual_rows_units_string") + "\n"
			+ ", parallel_leader_difference_time_label_string = " + returnLabelStringColumnAssignment("Time Diff: {percentage}% ({units})", "Time Diff: {units}", "parallel_leader_difference_time_percentage_string", "parallel_leader_difference_time_units_string") + "\n" // already set, I think
			+ ", parallel_leader_exclusive_time_label_string = " + returnLabelStringColumnAssignment("Opr Time: {percentage}% ({units})", "Opr Time: {units}", "parallel_leader_exclusive_time_percentage_string", "parallel_leader_exclusive_time_units_string") + "\n" 
			+ "where EPOA.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n"
			+ ";\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

/*
select id_explain_plan_property, worker_number
--, actual_data_size_bytes, actual_data_size_label_string
--, actual_rows, actual_rows_label_string
--, disk_pages, disk_label_string
--, disk_plus_ram_pages, disk_plus_ram_label_string
--, exclusive_time_ms, exclusive_time_label_string
, ram_pages, ram_label_string
from explain_plan_operator_annotations order by id_explain_plan_property, worker_number
*/
		}
	
/*
	update in explain_plan_operator_annotations:
	, parallel_leader_cost_highlight, parallel_leader_disk_highlight, parallel_leader_disk_plus_ram_highlight
	, parallel_leader_exclusive_time_highlight, parallel_leader_ram_highlight
	update in explain_plan_operator_workers:
	, actual_data_size_highlight_1, actual_rows_highlight_1, disk_highlight_1, disk_plus_ram_highlight_1
	, ram_highlight_1, exclusive_time_highlight_1
*/

	public void updateFontMetricsNorthOptionsWidthAndHeight(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnRow;
		FontMetrics defaultFontMetrics;
		//FontMetrics arrowFontMetrics;
		//FontMetrics actualMassArrowFontMetrics;
		
		defaultFontMetrics = getFontMetrics(operatorLabelFont());
		//arrowFontMetrics = getFontMetrics(new Font(ARROW_TEXT_FONT_NAME, ARROW_TEXT_FONT_STYLE, withZoom(ARROW_TEXT_FONT_SIZE)));
		//actualMassArrowFontMetrics = getFontMetrics(new Font(ARROW_TEXT_FONT_NAME, ARROW_TEXT_FONT_STYLE, withZoom(ARROW_TEXT_FONT_SIZE)));
		
		int defaultMaxAscent = defaultFontMetrics.getMaxAscent();
		int defaultMaxDescent = defaultFontMetrics.getMaxDescent();
		//int arrowMaxAscent = arrowFontMetrics.getMaxAscent();
		//int actualMassArrowMaxAscent = actualMassArrowFontMetrics.getMaxAscent();

		strSQL = "select\n"
				+ "id_explain_plan_property\n"
				+ ", cost_label_string\n"
				+ ", difference_time_label_string\n"
				+ ", exclusive_time_label_string\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";
				strSQL += "cost_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "cost_label_string", true, defaultFontMetrics, null, 0);
				strSQL += ", cost_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "cost_label_string", false, null, defaultMaxAscent, 0);
				strSQL += ", difference_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "difference_time_label_string", true, defaultFontMetrics, null, 0);
				strSQL += ", difference_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "difference_time_label_string", false, null, defaultMaxAscent, 0);
				strSQL += ", exclusive_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "exclusive_time_label_string", true, defaultFontMetrics, null, 0);
				strSQL += ", exclusive_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "exclusive_time_label_string", false, null, defaultMaxAscent, 0);
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property");
				strSQL += ";\n";
			}
		}

		
		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		
	}

	// REFACTOR - write all possible operator label font metrics (like disk_label_string, disk_plus_ram_percentage_string, etc.)
	// i.e., write width (say, of disk_label_string) to font metrics (say, to disk_label_fontmetrics_width)
	public void updateFontMetricsSouthWidthAndHeight(int intIDExplainPlan) {
		String strSQL, strRetrieveSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnRow;
		FontMetrics defaultFontMetrics;
		//FontMetrics arrowFontMetrics;
		
		defaultFontMetrics = getFontMetrics(operatorLabelFont());
		//arrowFontMetrics = getFontMetrics(new Font(ARROW_TEXT_FONT_NAME, ARROW_TEXT_FONT_STYLE, withZoom(ARROW_TEXT_FONT_SIZE)));
		
		int defaultMaxAscent = defaultFontMetrics.getMaxAscent();
		int defaultMaxDescent = defaultFontMetrics.getMaxDescent();
		//int arrowMaxAscent = arrowFontMetrics.getMaxAscent();
		
		strSQL = "";
		

		strRetrieveSQL = "select\n"
				+ "id_explain_plan_property\n"
				+ ", south_1_text, south_2_text, south_3_text, south_4_text, south_5_text\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strRetrieveSQL); }
	
		jsnRows = Database.rows(strRetrieveSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";
				for (int intNum = 1; intNum <= 5; intNum++) { // there are 5 south text positions
					if (intNum > 1) {
						strSQL += ", ";
					}
					strSQL += "south_" + intNum + "_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "south_" + intNum + "_text", true, defaultFontMetrics, null, 0);
					strSQL += ", south_" + intNum + "_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "south_" + intNum + "_text", false, null, defaultMaxAscent, 0);
				}
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property");
				strSQL += ";\n";
			}
		}

		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		
	}

	// return one string if object == null, or a different string if not null
	// if use_fontmetrics == true: use objFM to determine string dimensions (width)
	// if use_fontmetrics == false: use stringHeight to determine string dimensions (height)
	private String returnFontMetricsNullOrNotNull(JsonObject jsnRow, String label_string, boolean use_fontmetrics, FontMetrics objFM, Integer stringHeight, int null_return) {
		String strLabelString = (String) jsnRow.get(label_string);
		if (strLabelString != null)
			strLabelString = strLabelString.replace("'",  "''").replace("\n", "").replace("\r", "");
		if (strLabelString == null) {
			return String.valueOf(null_return) + "\n";
		} else if (use_fontmetrics == true && strLabelString != null) {
			//return objFM.stringWidth(strLabelString) + " -- '" + strLabelString + "'\n";
			return objFM.stringWidth(strLabelString) + "\n";
		} else {
			//return String.valueOf(stringHeight) + " -- '" + strLabelString + "'\n";
			return String.valueOf(stringHeight) + "\n";
		}
	}
	

	// font metrics for:
	// arrow text: actual/estimated mass/rows
	// ALREADY DONE ABOVE (north 1 text eventually:) cost label text, time difference label text, exclusive time label text
	// NOT HERE: PL info in worker box: title label text, actual mass label text, actual rows label text, time difference label text, exclusive time label text
	public void updateFontMetricsArrowOptionsWidthAndHeight(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnRow;
		FontMetrics defaultFontMetrics;
		//FontMetrics arrowFontMetrics;
		FontMetrics actualMassArrowFontMetrics;
		FontMetrics estimatedMassArrowFontMetrics;
		FontMetrics actualRowsArrowFontMetrics;
		FontMetrics estimatedRowsArrowFontMetrics;
		
		defaultFontMetrics = getFontMetrics(operatorLabelFont());
		actualMassArrowFontMetrics = getFontMetrics(new Font(ACTUAL_MASS_ARROW_FONT_NAME, ACTUAL_MASS_ARROW_FONT_STYLE, withZoom(ACTUAL_MASS_ARROW_FONT_SIZE)));
		estimatedMassArrowFontMetrics = getFontMetrics(new Font(ESTIMATED_MASS_ARROW_FONT_NAME, ESTIMATED_MASS_ARROW_FONT_STYLE, withZoom(ESTIMATED_MASS_ARROW_FONT_SIZE)));
		actualRowsArrowFontMetrics = getFontMetrics(new Font(ACTUAL_ROWS_ARROW_FONT_NAME, ACTUAL_ROWS_ARROW_FONT_STYLE, withZoom(ACTUAL_ROWS_ARROW_FONT_SIZE)));
		estimatedRowsArrowFontMetrics = getFontMetrics(new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE)));
		
		int actualRowsArrowMaxAscent = actualRowsArrowFontMetrics.getMaxAscent();
		int estimatedRowsArrowMaxAscent = estimatedRowsArrowFontMetrics.getMaxAscent();
		
		// TODO: might be more efficient to retrieve and set font widths for both
		// operator and parallel leaders (e.g., difference_time_label_string
		// and parallel_leader_difference_time_label_string), since we're
		// doing RBAR updates on explain_plan_operator_annotations
		strSQL = "select\n"
				+ "id_explain_plan_property\n"
				+ ", actual_data_size_label_string\n"
				+ ", actual_rows_label_string\n"
				+ ", estimated_data_size_label_string\n"
				+ ", estimated_rows_label_string\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";

				strSQL += "actual_data_size_label_fontmetrics_width = ";
				if (jsnRow.get("actual_data_size_label_string") == null) {
					strSQL += "0";
				} else {
					strSQL += "case when total_actual_mass_is_exact = 0 then ";
					strSQL += estimatedRowsArrowFontMetrics.stringWidth(jsnRow.getString("actual_data_size_label_string"));
					strSQL += " else ";
					strSQL += actualRowsArrowFontMetrics.stringWidth(jsnRow.getString("actual_data_size_label_string"));
					strSQL += " end";
					//strSQL += " -- '" + jsnRow.get("actual_data_size_label_string") + "'";
				}
				strSQL += "\n";
				
				strSQL += ", actual_data_size_label_fontmetrics_height = ";
				if (jsnRow.get("actual_data_size_label_string") == null) {
					strSQL += "0";
				} else {
					strSQL += "case when total_actual_mass_is_exact = 0 then ";
					strSQL += estimatedRowsArrowMaxAscent;
					strSQL += " else ";
					strSQL += actualRowsArrowMaxAscent;
					strSQL += " end";
					//strSQL += " -- '" + jsnRow.get("actual_data_size_label_string") + "'";
				}
				strSQL += "\n";

				strSQL += ", actual_rows_label_fontmetrics_width = ";
				if (jsnRow.get("actual_rows_label_string") == null) {
					strSQL += "0";
				} else {
					strSQL += "case when total_actual_rows_is_exact = 0 then ";
					strSQL += estimatedRowsArrowFontMetrics.stringWidth(jsnRow.getString("actual_rows_label_string"));
					strSQL += " else ";
					strSQL += actualRowsArrowFontMetrics.stringWidth(jsnRow.getString("actual_rows_label_string"));
					strSQL += " end";
					//strSQL += " -- '" + jsnRow.get("actual_rows_label_string") + "'";
				}
				strSQL += "\n";
				
				strSQL += ", actual_rows_label_fontmetrics_height = ";
				if (jsnRow.get("actual_rows_label_string") == null) {
					strSQL += "0";
				} else {
					strSQL += "case when total_actual_rows_is_exact = 0 then ";
					strSQL += estimatedRowsArrowMaxAscent;
					strSQL += " else ";
					strSQL += actualRowsArrowMaxAscent;
					strSQL += " end";
					strSQL += " -- '" + jsnRow.get("actual_rows_label_string") + "'";
				}

				strSQL += "\n";
				strSQL += ", estimated_data_size_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "estimated_data_size_label_string", true, estimatedRowsArrowFontMetrics, null, 0);
				strSQL += ", estimated_data_size_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "estimated_data_size_label_string", false, null, estimatedRowsArrowMaxAscent, 0);
				strSQL += ", estimated_rows_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "estimated_rows_label_string", true, estimatedRowsArrowFontMetrics, null, 0);
				strSQL += ", estimated_rows_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "estimated_rows_label_string", false, null, estimatedRowsArrowMaxAscent, 0);
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property");
				strSQL += ";\n";
			}
		}
		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}
	
	// write all possible worker label font metrics (like disk_label_string, disk_plus_ram_percentage_string, etc.)
	// i.e., write width (say, of disk_label_string) to font metrics (say, to disk_label_fontmetrics_width)
	public void updateFontMetricWorkersWidthAndHeight(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnRow;
		FontMetrics workerTitleFontMetrics;
		FontMetrics workerFontMetrics;
		
		workerTitleFontMetrics = getFontMetrics(new Font(WORKER_TITLE_FONT_NAME, WORKER_TITLE_FONT_STYLE, withZoom(WORKER_TITLE_FONT_SIZE)));
		workerFontMetrics = getFontMetrics(new Font(WORKER_TEXT_FONT_NAME, WORKER_TEXT_FONT_STYLE, withZoom(WORKER_TEXT_FONT_SIZE)));
		
		int workerMaxAscent = workerFontMetrics.getMaxAscent();
		int workerTitleMaxAscent = workerTitleFontMetrics.getMaxAscent();
		
		strSQL = "select\n"
				+ "id_explain_plan_property, worker_number\n"
				+ ", worker_title_label_string, actual_data_size_label_string, actual_rows_label_string\n"
				+ ", difference_time_label_string\n"
				+ ", exclusive_time_label_string\n"
				+ "from explain_plan_operator_workers\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_workers set\n";
				strSQL += "worker_title_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "worker_title_label_string", true, workerTitleFontMetrics, null, 0);
				strSQL += ", worker_title_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "worker_title_label_string", false, null, workerTitleMaxAscent, 0);
				strSQL += ", actual_data_size_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "actual_data_size_label_string", true, workerFontMetrics, null, 0);
				strSQL += ", actual_data_size_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "actual_data_size_label_string", false, null, workerMaxAscent, 0);
				strSQL += ", actual_rows_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "actual_rows_label_string", true, workerFontMetrics, null, 0);
				strSQL += ", actual_rows_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "actual_rows_label_string", false, null, workerMaxAscent, 0);
				strSQL += ", difference_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "difference_time_label_string", true, workerFontMetrics, null, 0);
				strSQL += ", difference_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "difference_time_label_string", false, null, workerMaxAscent, 0);
				strSQL += ", exclusive_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "exclusive_time_label_string", true, workerFontMetrics, null, 0);
				strSQL += ", exclusive_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "exclusive_time_label_string", false, null, workerMaxAscent, 0);
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property") + "\n";
				strSQL += "and worker_number = ";
				strSQL += (Integer) jsnRow.get("worker_number") + "\n";
				strSQL += ";\n";
			}
		}

		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}
	
	public void updateFontMetricParallelLeadersWidthAndHeight(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnRow;
		FontMetrics parallelLeaderTitleFontMetrics;
		FontMetrics parallelLeaderFontMetrics;
		
		parallelLeaderTitleFontMetrics = getFontMetrics(new Font(WORKER_TITLE_FONT_NAME, WORKER_TITLE_FONT_STYLE, withZoom(WORKER_TITLE_FONT_SIZE)));
		parallelLeaderFontMetrics = getFontMetrics(new Font(WORKER_TEXT_FONT_NAME, WORKER_TEXT_FONT_STYLE, withZoom(WORKER_TEXT_FONT_SIZE)));
		
		int parallelLeaderMaxAscent = parallelLeaderFontMetrics.getMaxAscent();
		int parallelLeaderTitleMaxAscent = parallelLeaderTitleFontMetrics.getMaxAscent();
		
		strSQL = "select\n"
				+ "id_explain_plan_property\n"
				+ ", parallel_leader_actual_data_size_label_string, parallel_leader_actual_rows_label_string\n"
				+ ", parallel_leader_difference_time_label_string\n"
				+ ", parallel_leader_exclusive_time_label_string\n"
				+ ", parallel_leader_title_label_string\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
	
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			strSQL = "";
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				strSQL += "update explain_plan_operator_annotations set\n";
				strSQL += "parallel_leader_title_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_title_label_string", true, parallelLeaderTitleFontMetrics, null, 0);
				strSQL += ", parallel_leader_title_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_title_label_string", false, null, parallelLeaderTitleMaxAscent, 0);
				strSQL += ", parallel_leader_actual_data_size_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_actual_data_size_label_string", true, parallelLeaderFontMetrics, null, 0);
				strSQL += ", parallel_leader_actual_data_size_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_actual_data_size_label_string", false, null, parallelLeaderMaxAscent, 0);
				strSQL += ", parallel_leader_difference_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_difference_time_label_string", true, parallelLeaderFontMetrics, null, 0);
				strSQL += ", parallel_leader_difference_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_difference_time_label_string", false, null, parallelLeaderMaxAscent, 0);
				strSQL += ", parallel_leader_actual_rows_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_actual_rows_label_string", true, parallelLeaderFontMetrics, null, 0);
				strSQL += ", parallel_leader_actual_rows_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_actual_rows_label_string", false, null, parallelLeaderMaxAscent, 0);
				strSQL += ", parallel_leader_exclusive_time_label_fontmetrics_width = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_exclusive_time_label_string", true, parallelLeaderFontMetrics, null, 0);
				strSQL += ", parallel_leader_exclusive_time_label_fontmetrics_height = " + returnFontMetricsNullOrNotNull(jsnRow, "parallel_leader_exclusive_time_label_string", false, null, parallelLeaderMaxAscent, 0);
				strSQL += "where id_explain_plan = " + intIDExplainPlan + "\n";
				strSQL += "and id_explain_plan_property = ";
				strSQL += (Integer) jsnRow.get("id_explain_plan_property") + "\n";
				strSQL += ";\n";
			}
		}

		strSQL = "begin transaction;\n" + strSQL + "commit;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
	}
	
	/**
	 * Plans whose JSON omits costs/timings (or older builds that null-concatenated
	 * labels) can end up with null / id-only north_1_text. Repair in place so
	 * "(id) Node Type" appears above operators without a full JSON rebuild.
	 */
	private void repairMissingNorthLabelsIfNeeded(int intIDExplainPlan) {
		if (intIDExplainPlan < 0) {
			return;
		}
		String strSQL = "select count(*) as c from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property > -1\n"
				+ "and (\n"
				+ "  north_1_text is null\n"
				+ "  or (node_type is not null and node_type <> ''\n"
				+ "      and (north_1_text = '(' || id_explain_plan_property || ')'\n"
				+ "           or north_1_text = '(' || coalesce(operator_display_number, id_explain_plan_property) || ')'))\n"
				+ ")";
		JsonObject row = Database.row(strSQL);
		if (row == null || row.get("c") == null || row.getInteger("c").intValue() == 0) {
			return;
		}
		assignOperatorDisplayNumbers(intIDExplainPlan);
		updateStringUnitsPercentageAnnotationsTextData(intIDExplainPlan);
		updateFontMetricsNorthOptionsWidthAndHeight(intIDExplainPlan);
		copyPercentageByForNorth1(intIDExplainPlan);
	}

	public void copyPercentageByForNorth1(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		String strGetPercentageBy, strRootOperator, strWithCTEOperator;
		FontMetrics defaultFontMetrics;

		defaultFontMetrics = getFontMetrics(operatorLabelFont());
		int defaultMaxAscent = defaultFontMetrics.getMaxAscent();

		// copy PercentageBy labels to north fields
		strGetPercentageBy = getPercentageBy().toString();
		strSQL = "update explain_plan_operator_annotations set\n"
				+ "north_1_text = case\n"
				+ " when '" + strGetPercentageBy + "' = 'COST' then cost_label_string\n"  
				+ " when '" + strGetPercentageBy + "' = 'EXCLUSIVE_TIME' then exclusive_time_label_string\n"  
				+ " when '" + strGetPercentageBy + "' = 'TIME_DIFFERENCE' then difference_time_label_string\n"  
				+ "end\n"
				+ ", north_1_fontmetrics_width = case\n"
				+ " when '" + strGetPercentageBy + "' = 'COST' then cost_label_fontmetrics_width\n"  
				+ " when '" + strGetPercentageBy + "' = 'EXCLUSIVE_TIME' then exclusive_time_label_fontmetrics_width\n"
				+ " when '" + strGetPercentageBy + "' = 'TIME_DIFFERENCE' then difference_time_label_fontmetrics_width\n"
				+ "end\n"
				+ ", north_1_fontmetrics_height = case\n"
				+ " when '" + strGetPercentageBy + "' = 'COST' then cost_label_fontmetrics_height\n"  
				+ " when '" + strGetPercentageBy + "' = 'EXCLUSIVE_TIME' then exclusive_time_label_fontmetrics_height\n"  
				+ " when '" + strGetPercentageBy + "' = 'TIME_DIFFERENCE' then difference_time_label_fontmetrics_height\n"  
				+ "end\n"
				+ ", north_1_highlight_1 = case\n"
				+ " when '" + strGetPercentageBy + "' = 'COST' then cost_highlight_1\n"  
				+ " when '" + strGetPercentageBy + "' = 'EXCLUSIVE_TIME' then exclusive_time_highlight_1\n"  
				+ " when '" + strGetPercentageBy + "' = 'TIME_DIFFERENCE' then difference_time_highlight_1\n"  
				+ "end\n"
				+ ", north_1_highlight_2 = case\n"
				+ " when '" + strGetPercentageBy + "' = 'COST' then cost_highlight_2\n"  
				+ " when '" + strGetPercentageBy + "' = 'EXCLUSIVE_TIME' then exclusive_time_highlight_2\n"
				+ " when '" + strGetPercentageBy + "' = 'TIME_DIFFERENCE' then difference_time_highlight_2\n"
				+ "end\n"
				+ "where id_explain_plan = " + intIDExplainPlan + ";\n";

		// Keep "(display#) Node Type" visible when the selected metric has no value
		strSQL += "update explain_plan_operator_annotations set\n"
				+ "north_1_text = '(' || coalesce(operator_display_number, id_explain_plan_property) || ')'"
				+ " || case when node_type is null or node_type = '' then '' else ' ' || node_type end\n"
				+ ", north_1_fontmetrics_height = " + defaultMaxAscent + "\n"
				+ ", north_1_highlight_1 = 0\n"
				+ ", north_1_highlight_2 = 0\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property > -1\n"
				+ "and north_1_text is null;\n";

		// set blank string for "with cte" operators
		strWithCTEOperator = "CTE";
		strSQL += "update explain_plan_operator_annotations set\n"
				+ "north_1_text = '" + strWithCTEOperator + "'\n"  
				+ ", north_1_fontmetrics_width = " + defaultFontMetrics.stringWidth(strWithCTEOperator) + "\n"
				+ ", north_1_fontmetrics_height = " + defaultMaxAscent + "\n"
				+ ", north_1_highlight_1 = 0\n"
				+ ", north_1_highlight_2 = 0\n"
				+ "where node_type = 'With CTE'\n"
				+ "and id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property > -1;\n";

		// set root operator north_1 text
		strRootOperator = "User or Application";
		strSQL += "update explain_plan_operator_annotations set\n"
				+ "north_1_text = '" + strRootOperator + "'\n"  
				+ ", north_1_fontmetrics_width = " + defaultFontMetrics.stringWidth(strRootOperator) + "\n"
				+ ", north_1_fontmetrics_height = " + defaultMaxAscent + "\n"
				+ ", north_1_highlight_1 = 0\n"
				+ ", north_1_highlight_2 = 0\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and id_explain_plan_property = -1;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// Font widths for id / id+node-type fallback labels (e.g. "(81) Gather")
		JsonArray idOnlyRows = Database.rows(
				"select id_explain_plan_property, north_1_text from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan + "\n"
						+ "and id_explain_plan_property > -1\n"
						+ "and north_1_text is not null\n"
						+ "and (north_1_text like '(' || id_explain_plan_property || '%'\n"
						+ "     or north_1_text like '(' || coalesce(operator_display_number, id_explain_plan_property) || '%')\n"
						+ "and north_1_text not like '%Cost:%'\n"
						+ "and north_1_text not like '%Opr Time:%'\n"
						+ "and north_1_text not like '%Time Diff:%'\n"
						+ "and coalesce(north_1_fontmetrics_width, 0) = 0");
		if (idOnlyRows != null && !idOnlyRows.isEmpty()) {
			StringBuilder widthSQL = new StringBuilder();
			for (int i = 0; i < idOnlyRows.size(); i++) {
				JsonObject idRow = (JsonObject) idOnlyRows.get(i);
				Integer id = idRow.getInteger("id_explain_plan_property");
				String label = idRow.getString("north_1_text");
				if (id == null || label == null) {
					continue;
				}
				widthSQL.append("update explain_plan_operator_annotations set\n")
						.append("north_1_fontmetrics_width = ").append(defaultFontMetrics.stringWidth(label)).append("\n")
						.append("where id_explain_plan = ").append(intIDExplainPlan).append("\n")
						.append("and id_explain_plan_property = ").append(id).append(";\n");
			}
			if (widthSQL.length() > 0) {
				Database.dml(widthSQL.toString());
			}
		}
	}
		

	public void copyLineThicknessByForArrow(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		String strLineThicknessBy;
			
		// copy LineThicknessBy labels to arrow fields
		strLineThicknessBy = getLineThicknessBy().toString();
		strSQL = "";
		strSQL += "update explain_plan_operator_annotations set\n"
				+ "arrow_text = case\n"
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS' then actual_data_size_label_string\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_ROWS' then actual_rows_label_string\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_ROWS_RATIO' then null\n" // filled below
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_MASS_RATIO' then null\n" // filled below
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_DATA_MASS' then estimated_data_size_label_string\n"  
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_ROWS' then estimated_rows_label_string\n"
				+ "end\n"
				+ ", arrow_text_fontmetrics_width = case\n"
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS' then actual_data_size_label_fontmetrics_width\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_ROWS' then actual_rows_label_fontmetrics_width\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_ROWS_RATIO' then 0\n" // zero by design
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_MASS_RATIO' then 0\n" // zero by design
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_DATA_MASS' then estimated_data_size_label_fontmetrics_width\n"  
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_ROWS' then estimated_rows_label_fontmetrics_width\n"
				+ "end\n"
				+ ", arrow_text_fontmetrics_height = case\n"
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS' then actual_data_size_label_fontmetrics_height\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_ROWS' then actual_rows_label_fontmetrics_height\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_ROWS_RATIO' then 0\n" // zero by design
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_MASS_RATIO' then 0\n" // zero by design
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_DATA_MASS' then estimated_data_size_label_fontmetrics_height\n"  
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_ROWS' then estimated_rows_label_fontmetrics_height\n"
				+ "end\n"
				+ ", arrow_line_thickness = case\n"
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS' then actual_data_size_line_thickness\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_ROWS' then actual_rows_line_thickness\n"  
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_ROWS_RATIO' then actual_vs_estimated_rows_ratio_line_thickness\n"
				+ " when '" + strLineThicknessBy + "' = 'ACTUAL_VS_ESTIMATED_MASS_RATIO' then actual_vs_estimated_mass_ratio_line_thickness\n"
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_DATA_MASS' then estimated_data_size_line_thickness\n"  
				+ " when '" + strLineThicknessBy + "' = 'ESTIMATED_ROWS' then estimated_rows_line_thickness\n"
				+ "end\n"
				+ "where id_explain_plan = " + intIDExplainPlan + ";\n";
		// Bitmap Index Scan / BitmapAnd / BitmapOr emit TID bitmaps only: Plan Width is
		// always 0 (no columns), so mass is meaningless. Prefer row counts under Mass.
		// BitmapAnd/Or also always report Actual Rows as 0 (Postgres limitation), so use
		// estimated rows when Mass (using Actual Rows) is selected.
		if ("ACTUAL_DATA_MASS".equals(strLineThicknessBy) || "ESTIMATED_DATA_MASS".equals(strLineThicknessBy)) {
			strSQL += "update explain_plan_operator_annotations set\n"
					+ "arrow_text = case\n"
					+ " when lower(coalesce(node_type,'')) in ('bitmapand','bitmapor')"
					+ " then estimated_rows_label_string\n"
					+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS'"
					+ " then actual_rows_label_string\n"
					+ " else estimated_rows_label_string\n"
					+ "end\n"
					+ ", arrow_text_fontmetrics_width = case\n"
					+ " when lower(coalesce(node_type,'')) in ('bitmapand','bitmapor')"
					+ " then estimated_rows_label_fontmetrics_width\n"
					+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS'"
					+ " then actual_rows_label_fontmetrics_width\n"
					+ " else estimated_rows_label_fontmetrics_width\n"
					+ "end\n"
					+ ", arrow_text_fontmetrics_height = case\n"
					+ " when lower(coalesce(node_type,'')) in ('bitmapand','bitmapor')"
					+ " then estimated_rows_label_fontmetrics_height\n"
					+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS'"
					+ " then actual_rows_label_fontmetrics_height\n"
					+ " else estimated_rows_label_fontmetrics_height\n"
					+ "end\n"
					+ ", arrow_line_thickness = case\n"
					+ " when lower(coalesce(node_type,'')) in ('bitmapand','bitmapor')"
					+ " then estimated_rows_line_thickness\n"
					+ " when '" + strLineThicknessBy + "' = 'ACTUAL_DATA_MASS'"
					+ " then actual_rows_line_thickness\n"
					+ " else estimated_rows_line_thickness\n"
					+ "end\n"
					+ "where id_explain_plan = " + intIDExplainPlan + "\n"
					+ "and (\n"
					+ "  lower(coalesce(node_type,'')) = 'bitmap index scan'\n"
					+ "  or lower(coalesce(node_type,'')) in ('bitmapand','bitmapor')\n"
					+ ");\n";
		}
		strSQL += ""
				// Never-executed nodes: don't show misleading "0 bytes" / "0 rows"
				+ "update explain_plan_operator_annotations set\n"
				+ "arrow_text = 'Never executed'\n"
				+ ", arrow_line_thickness = min(coalesce(arrow_line_thickness, 2), max(1, "
				+ withZoom(2) + "))\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and actual_loops is not null and trim(actual_loops) <> ''\n"
				+ "and cast(actual_loops as real) = 0;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		applyRatioArrowLabels(intIDExplainPlan);

		// Font metrics for the replacement arrow label (same font family drawArrowAndText uses).
		FontMetrics neverFm = arrowTextFontMetrics();
		int neverWidth = neverFm.stringWidth("Never executed");
		int neverHeight = neverFm.getAscent();
		Database.dml("update explain_plan_operator_annotations set\n"
				+ "arrow_text_fontmetrics_width = " + neverWidth + "\n"
				+ ", arrow_text_fontmetrics_height = " + neverHeight + "\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and actual_loops is not null and trim(actual_loops) <> ''\n"
				+ "and cast(actual_loops as real) = 0;\n");
		
	}

/*
select cost_label_string, disk_plus_ram_label_string, disk_label_string, ram_label_string, exclusive_time_label_string
, arrow_text, north_1_text
from explain_plan_operator_annotations
*/

	
	// zoom is already in effect by this point
	public void updatePerColumnOperatorAndWorkerWidths(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnObject;

		// zero worker fontmetrics width, in case they aren't in explain_plan_operator_show_workers
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"workers_fontmetrics_width = 0\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "\n;";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		
		// find max fontmetrics width of worker text for each operator
		strSQL = "with cteWorkers as (\n" + 
				"  select EPOW.id_explain_plan, EPOW.id_explain_plan_property, max(\n" + 
				"      EPOW.actual_data_size_label_fontmetrics_width\n" + 
				"      , EPOW.actual_rows_label_fontmetrics_width\n" + 
				"      , EPOW.difference_time_label_fontmetrics_width\n" + 
				"      , EPOW.exclusive_time_label_fontmetrics_width\n" + 
				"      , EPOW.worker_title_label_fontmetrics_width\n" + 
				"      ) as max_worker_fontmetrics_width\n" + 
				"    from explain_plan_operator_workers as EPOW\n" + 
				"    inner join explain_plan_operator_show_workers as EPOSW on EPOW.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"      and EPOW.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"    group by EPOW.id_explain_plan, EPOW.id_explain_plan_property\n" + 
				")\n" + 
				", cteParallelLeaders as (\n" + 
				"   select EPOA.id_explain_plan, EPOA.id_explain_plan_property, max(\n" + 
				"     EPOA.parallel_leader_actual_data_size_label_fontmetrics_width\n" + 
				"      , EPOA.parallel_leader_actual_rows_label_fontmetrics_width\n" + 
				"      , EPOA.parallel_leader_difference_time_label_fontmetrics_width\n" + 
				"      , EPOA.parallel_leader_exclusive_time_label_fontmetrics_width\n" + 
				"      , EPOA.parallel_leader_title_label_fontmetrics_width\n" + 
				"    ) as max_parallel_leader_fontmetrics_width\n" + 
				"    from explain_plan_operator_annotations as EPOA\n" + 
				"    inner join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"      and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"    group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				")\n" + 
				", cteMaxWorkersFontmetricsWidth as (\n" + 
				"   select SUB_EPOW.id_explain_plan, SUB_EPOW.id_explain_plan_property\n" + 
				"     , max(P.max_parallel_leader_fontmetrics_width, W.max_worker_fontmetrics_width) as max_workers_fontmetrics_width\n" + 
				"   from explain_plan_operator_workers as SUB_EPOW\n" + 
				"   inner join cteParallelLeaders as P on SUB_EPOW.id_explain_plan = P.id_explain_plan\n" + 
				"     and SUB_EPOW.id_explain_plan_property = P.id_explain_plan_property\n" + 
				"   inner join cteWorkers as W on SUB_EPOW.id_explain_plan = W.id_explain_plan\n" + 
				"     and SUB_EPOW.id_explain_plan_property = W.id_explain_plan_property\n" + 
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" + 
				"workers_fontmetrics_width = (select max_workers_fontmetrics_width from cteMaxWorkersFontmetricsWidth where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property = EPOA.id_explain_plan_property)\n" + 
				"where exists (\n" + 
				"  select max_workers_fontmetrics_width from cteMaxWorkersFontmetricsWidth where id_explain_plan = EPOA.id_explain_plan and id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				")\n" + 
				"and id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				";\n" +
				"update explain_plan_operator_annotations set\n" + 
				"workers_fontmetrics_width = 0 where workers_fontmetrics_width is null\n" + 
				"and id_explain_plan = " + intIDExplainPlan + "\n;";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select explain_plan_operator_annotations.id_explain_plan_property, max(
EPOW.actual_data_size_label_fontmetrics_width
, EPOW.actual_rows_label_fontmetrics_width
, EPOW.disk_label_fontmetrics_width
, EPOW.exclusive_time_label_fontmetrics_width
, EPOW.ram_label_fontmetrics_width
, EPOW.worker_title_label_fontmetrics_width
) from explain_plan_operator_workers as EPOW
inner join explain_plan_operator_annotations on EPOW.id_explain_plan = explain_plan_operator_annotations.id_explain_plan
  and EPOW.id_explain_plan_property = explain_plan_operator_annotations.id_explain_plan_property
group by explain_plan_operator_annotations.id_explain_plan, explain_plan_operator_annotations.id_explain_plan_property
order by explain_plan_operator_annotations.id_explain_plan_property;

select id_explain_plan_property, x_cart, y_cart, workers_fontmetrics_width from explain_plan_operator_annotations;
*/

		// set width of each box, from left side
		// to the right side
		// max of worker (if any), or OPERATOR_BOX_WIDTH
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"box_width = max(\n" + 
				withZoom(OPERATOR_BOX_WIDTH) + "\n" +
				"    , workers_fontmetrics_width + (select inside_box_left_margin from config) + (select inside_box_right_margin from config)\n" + 
				")\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, x_cart, y_cart, workers_fontmetrics_width, box_width from explain_plan_operator_annotations;
*/

		// set width of each operator, from left edge (max of north, south, and arrow text against box)
		// to the right edge (probably the right side of north or south text)
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"operator_width = max(\n" + 
				"    north_1_fontmetrics_width\n" + 
				"    , south_1_fontmetrics_width\n" +
				"    , south_2_fontmetrics_width\n" + 
				"    , south_3_fontmetrics_width\n" + 
				"    , south_4_fontmetrics_width\n" + 
				"    , south_5_fontmetrics_width\n" + 
				"    , box_width + max(coalesce(arrow_text_fontmetrics_width, 0), "
				+ withZoom(ARROW_MINIMUM_HORIZONTAL_DISTANCE) + ") * 2\n" +
				")\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, north_1_fontmetrics_width, south_3_fontmetrics_width
, south_4_fontmetrics_width, box_width, arrow_text_fontmetrics_width
, operator_width from explain_plan_operator_annotations where id_explain_plan_property in (10, 139, 342);
select id_explain_plan_property, x_cart, y_cart, north_1_fontmetrics_width, south_4_fontmetrics_width, workers_fontmetrics_width, arrow_text_fontmetrics_width, box_width + arrow_text_fontmetrics_width, operator_width from explain_plan_operator_annotations where id_explain_plan_property = 342;
*/
		// Column width is scoped to this x_cart only: max content width, and a west
		// channel of max(west text in column) + max(arrow thickness in column).
		strSQL = "with cteMaxWidth as (\n" + 
				"  select SUB_EPOA.id_explain_plan, SUB_EPOA.x_cart\n" + 
				"  , max(SUB_EPOA.operator_width) as max_operator_width\n" +
				"  , max(SUB_EPOA.box_width) as max_box_width\n" +
				"  , max(coalesce(SUB_EPOA.arrow_text_fontmetrics_width, 0)) as max_arrow_text_width\n" +
				"  , max(coalesce(SUB_EPOA.arrow_line_thickness, 0)) as max_arrow_thickness\n" +
				"  from explain_plan_operator_annotations as SUB_EPOA\n" + 
				"  where SUB_EPOA.id_explain_plan = " + intIDExplainPlan + "\n" +
				"  group by SUB_EPOA.id_explain_plan, SUB_EPOA.x_cart\n" + 
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" + 
				"column_width = (\n" +
				"  select max(\n" +
				"    CTE.max_operator_width\n" +
				"    , CTE.max_box_width + max(\n" +
				"        CTE.max_arrow_text_width + CTE.max_arrow_thickness\n" +
				"        , " + withZoom(ARROW_MINIMUM_HORIZONTAL_DISTANCE) + "\n" +
				"      ) * 2\n" +
				"  )\n" +
				"  from cteMaxWidth as CTE\n" +
				"  where CTE.id_explain_plan = EPOA.id_explain_plan\n" +
				"  and CTE.x_cart = EPOA.x_cart\n" +
				")\n" +
				"where EPOA.id_explain_plan = " + intIDExplainPlan + ";\n" +
				"";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select SUB_EPOA.id_explain_plan, SUB_EPOA.id_explain_plan_property, SUB_EPOA.x_cart, SUB_EPOA.y_cart
, SUB_EPOA.operator_width
from explain_plan_operator_annotations as SUB_EPOA;

select id_explain_plan_property, x_cart, y_cart, operator_width, column_width from explain_plan_operator_annotations;
*/

		// add horizontal margin
		
		// set left side of each column, starting at leftmost edge.
		// Sum widths of prior columns by x_cart order — not x_cart-1 — so gaps in
		// depth ranks (after packing) do not collapse columns on top of each other.
		int horizontalGap = withZoomSpacing(HORIZONTAL_SPACE);
		strSQL = "with cteCols as (\n" +
				"  select id_explain_plan, x_cart, max(column_width) as column_width\n" +
				"  from explain_plan_operator_annotations\n" +
				"  where id_explain_plan = " + intIDExplainPlan + "\n" +
				"  group by id_explain_plan, x_cart\n" +
				")\n" +
				", cteOrdered as (\n" +
				"  select id_explain_plan, x_cart, column_width\n" +
				"  , coalesce(sum(column_width) over (\n" +
				"      partition by id_explain_plan order by x_cart\n" +
				"      rows between unbounded preceding and 1 preceding\n" +
				"    ), 0) as width_before\n" +
				"  , (row_number() over (partition by id_explain_plan order by x_cart) - 1) as col_index\n" +
				"  from cteCols\n" +
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" +
				"column_boundary_left = (\n" +
				"  select width_before + " + horizontalGap + " * col_index from cteOrdered as CTE\n" +
				"  where CTE.id_explain_plan = EPOA.id_explain_plan and CTE.x_cart = EPOA.x_cart\n" +
				")\n" +
				"where id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		
/*
select id_explain_plan_property, x_cart, y_cart, column_width, previous_x_rect, x_rect from explain_plan_operator_annotations;
*/
		
/*
Before moving over column_boundary_left:
select id_explain_plan_property, x_cart, y_cart, column_boundary_left from explain_plan_operator_annotations;
*/
		// bump over column_boundary_right by the column_width 
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" +
				"column_boundary_right = column_boundary_left + column_width\n" +
				"where id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
		
		// centered in each column
		// operator_boundary_left, operator_boundary_right, centered between
		// operator_width and column_width

		// set left and right side of each operator box, top to bottom
		// other methods will position north, south, and arrow text dynamically
		strSQL = "update explain_plan_operator_annotations set\n" +
		"box_left = column_boundary_left + (column_boundary_right - column_boundary_left) / 2 - box_width / 2\n" +
		", box_right = column_boundary_left + (column_boundary_right - column_boundary_left) / 2 + box_width / 2\n" +
		"where id_explain_plan = " + intIDExplainPlan + ";\n"; 
		
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

/*
select id_explain_plan_property, previous_x_rect, x_rect, operator_box_left_x_rect, operator_box_right_x_rect
from explain_plan_operator_annotations
order by id_explain_plan_property;
*/


	}
	
	// determine heights of workers and operators
	public void updatePerRowOperatorAndWorkerHeights(int intIDExplainPlan) {
		String strSQL;
		boolean bolShowSQL = false;
		JsonArray jsnRows;
		JsonObject jsnObject;
		
		// zero worker fontmetrics heights
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"workers_fontmetrics_height = 0\n" + 
				"where id_explain_plan = " + intIDExplainPlan + "\n;";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// concatenate later

		// add parallel_leader font height to all worker font heights.
		// retrieving the parallel leader font height, with one row, is different than
		// retrieving the worker font heights, with 0 or more rows, so i'm separating them to make
		// it less messy and easier to update later.
		// put the sum into explain_plan_operator_annotations.workers_fontmetrics_height.
		
		// calculate parallel leader font heights
		strSQL = "with cteEPWorkerInfo as (\n" + 
				"  select \n" + 
				"  SUB_EPGV.id_explain_plan\n" + 
				"  , SUB_EPGV.show_worker_info\n" + 
				"  , SUB_EPGV.show_worker_actual_data_size\n" + 
				"  , SUB_EPGV.show_worker_actual_rows\n" + 
				"  , SUB_EPGV.show_worker_difference_time\n" + 
				"  , SUB_EPGV.show_worker_exclusive_time\n" + 
				"  from explain_plan_generated_values as SUB_EPGV\n" + 
				"  where SUB_EPGV.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				")\n" + 
				"update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"workers_fontmetrics_height = workers_fontmetrics_height + (\n" + 
				"select\n" + 
				"  sum(\n" + 
				"    EPOA.parallel_leader_actual_data_size_label_fontmetrics_height * CTEW.show_worker_actual_data_size\n" + 
				"    + EPOA.parallel_leader_actual_rows_label_fontmetrics_height * CTEW.show_worker_actual_rows\n" + 
				"    + EPOA.parallel_leader_difference_time_label_fontmetrics_height * CTEW.show_worker_difference_time\n" + 
				"    + EPOA.parallel_leader_title_label_fontmetrics_height * CTEW.show_worker_info\n" + 
				"    + " + withZoom(WORKER_TEXT_FONT_SIZE) + "\n" + // we need a little space for parallel leader
				"  ) as workers_fontmetrics_height_part_1\n" + 
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"  inner join cteEPWorkerInfo as CTEW on EPOA.id_explain_plan = CTEW.id_explain_plan\n" + 
				"  where CTEW.show_worker_info = 1\n" + 
				"    and EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				")\n" + 
				"where exists (\n" + 
				"  select EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"  inner join cteEPWorkerInfo as CTEW on EPOA.id_explain_plan = CTEW.id_explain_plan\n" + 
				"  where CTEW.show_worker_info = 1\n" + 
				"    and EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				")";
 		if (bolShowSQL == true) { System.out.println(strSQL); }
 		Database.dml(strSQL);
		 
		// calculate worker font heights
		strSQL = "with cteEPWorkerInfo as (\n" + 
				"  select \n" + 
				"  SUB_EPGV.id_explain_plan\n" + 
				"  , SUB_EPGV.show_worker_info\n" + 
				"  , SUB_EPGV.show_worker_actual_data_size\n" + 
				"  , SUB_EPGV.show_worker_actual_rows\n" + 
				"  , SUB_EPGV.show_worker_difference_time\n" + 
				"  , SUB_EPGV.show_worker_exclusive_time\n" + 
				"  from explain_plan_generated_values as SUB_EPGV\n" + 
				"  where SUB_EPGV.id_explain_plan = " + intIDExplainPlan + " -- id_explain_plan\n" + 
				")\n" + 
				"update explain_plan_operator_annotations as SET_EPOA set\n" + 
				"workers_fontmetrics_height = workers_fontmetrics_height + (\n" + 
				"select\n" + 
				"  sum(\n" + 
				"    EPOW.actual_data_size_label_fontmetrics_height * CTEW.show_worker_actual_data_size\n" + 
				"    + EPOW.actual_rows_label_fontmetrics_height * CTEW.show_worker_actual_rows\n" + 
				"    + EPOW.difference_time_label_fontmetrics_height * CTEW.show_worker_difference_time\n" + 
				"    + EPOW.worker_title_label_fontmetrics_height * CTEW.show_worker_info\n" + 
				"    + " + withZoom(WORKER_TEXT_FONT_SIZE) + "\n" + // we need a little space between worker information "blocks"
				"  )\n" + 
				"  from explain_plan_operator_workers as EPOW\n" + 
				"  inner join explain_plan_operator_annotations as EPOA on EPOW.id_explain_plan = EPOA.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOW.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"  left outer join cteEPWorkerInfo as CTEW on EPOW.id_explain_plan = CTEW.id_explain_plan\n" + 
				"  where CTEW.show_worker_info = 1\n" + 
				"    and EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				"  )\n" + 
				"where exists (\n" + 
				"select\n" + 
				"  EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				"  from explain_plan_operator_workers as EPOW\n" + 
				"  inner join explain_plan_operator_annotations as EPOA on EPOW.id_explain_plan = EPOA.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOW.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"  left outer join cteEPWorkerInfo as CTEW on EPOW.id_explain_plan = CTEW.id_explain_plan\n" + 
				"  where CTEW.show_worker_info = 1\n" + 
				"    and EPOA.id_explain_plan = SET_EPOA.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = SET_EPOA.id_explain_plan_property\n" + 
				"  group by EPOA.id_explain_plan, EPOA.id_explain_plan_property\n" + 
				")";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);		

		// Each worker block above reserved a trailing spacer (WORKER_TEXT_FONT_SIZE) for the
		// gap before the next block. The last block has no next block, so the box would leave
		// that spacer (growing with zoom) under the final line. End the box just below the
		// last line's descent instead.
		FontMetrics workerBottomFm = getFontMetrics(
				new Font(WORKER_TEXT_FONT_NAME, WORKER_TEXT_FONT_STYLE, withZoom(WORKER_TEXT_FONT_SIZE)));
		int workerBottomPad = workerBottomFm.getDescent() + Math.max(2, withZoom(2));
		strSQL = "update explain_plan_operator_annotations set\n"
				+ "workers_fontmetrics_height = max(1, workers_fontmetrics_height - "
				+ withZoom(WORKER_TEXT_FONT_SIZE) + " + " + workerBottomPad + ")\n"
				+ "where id_explain_plan = " + intIDExplainPlan + "\n"
				+ "and workers_fontmetrics_height > 0;\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		/*
select id_explain_plan_property, workers_fontmetrics_height
from explain_plan_operator_annotations
order by id_explain_plan_property;
*/

		// set height of each box, from top edge
		// to the bottom side
		// max of worker (if any), or OPERATOR_BOX_HEIGHT
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" + 
				"box_height = max(\n" + 
				withZoom(OPERATOR_BOX_HEIGHT) + "\n" +
				"    , workers_fontmetrics_height + (select inside_box_top_margin from config) + (select inside_box_bottom_margin from config)\n" + 
				")\n" + 
				"where EPOA.id_explain_plan = " + intIDExplainPlan + "\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

/*
select id_explain_plan_property, x_cart, y_cart, box_height from explain_plan_operator_annotations;
*/

		// set height of each operator, from top edge (probably the top side of the north_1 text)
		// to the bottom edge (probably the bottom side of south_4 text).
		// Chip gap + outside top margin must match drawWarningTags / drawNorthText (withZoom),
		// or top-row chips paint above y=0 and clip when zoomed in.
		int warningChipGapPx = warningChipGap();
		int outsideBoxTopMarginZoomed = withZoom(loadOutsideBoxTopMargin());
		strSQL = "update explain_plan_operator_annotations set\n" + 
				"operator_height = \n" + 
				"    coalesce(warning_tags_fontmetrics_height, 0)\n" +
				"    + " + warningChipGapPx + "\n" + // gap under reserved warning-chip band (also when tags empty)
				"    + north_1_fontmetrics_height\n" + 
				"    + " + outsideBoxTopMarginZoomed + "\n" +
				"    + box_height\n" +
				"    + south_2_fontmetrics_height\n" + 
				"    + south_3_fontmetrics_height\n" + 
				"    + south_4_fontmetrics_height\n" + 
				"    + south_5_fontmetrics_height\n" + 
				"where id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, x_cart, y_cart, operator_height from explain_plan_operator_annotations;
*/
		// set row_height, based on the max height of all operators in that row
		strSQL = "with cteMaxHeight as (\n" + 
				"  select SUB_EPOA.id_explain_plan, SUB_EPOA.id_explain_plan_property, SUB_EPOA.y_cart\n" + 
				"  , max(SUB_EPOA.operator_height) as row_height\n" +
				"  from explain_plan_operator_annotations as SUB_EPOA\n" + 
				"  group by SUB_EPOA.id_explain_plan, SUB_EPOA.y_cart\n" + 
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" + 
				"row_height = (\n" +
				"  select row_height\n" +
				"  from cteMaxHeight\n" +
				"  where id_explain_plan = EPOA.id_explain_plan\n" +
				"  and y_cart = EPOA.y_cart\n" +
				")\n" +
				"where exists (\n" + 
				"  select row_height\n" +
				"  from cteMaxHeight\n" +
				"  where id_explain_plan = EPOA.id_explain_plan\n" +
				"  and y_cart = EPOA.y_cart\n" +
				")\n" + 
				"and id_explain_plan = " + intIDExplainPlan + ";\n" + 
				""
				;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, x_cart, y_cart, operator_height, row_height from explain_plan_operator_annotations;
*/
		
		// add vertical margin

		// set top of each row from the sum of prior row heights (by y_cart order).
		// Do not use y_cart-1: updateLayout / Outer-before-Inner packing leave gaps in
		// y_cart, and looking up a missing predecessor collapsed rows on top of each other.
		int verticalGap = withZoomSpacing(VERTICAL_SPACE);
		strSQL = "with cteRows as (\n" +
				"  select id_explain_plan, y_cart, max(row_height) as row_height\n" +
				"  from explain_plan_operator_annotations\n" +
				"  where id_explain_plan = " + intIDExplainPlan + "\n" +
				"  group by id_explain_plan, y_cart\n" +
				")\n" +
				", cteOrdered as (\n" +
				"  select id_explain_plan, y_cart, row_height\n" +
				"  , coalesce(sum(row_height) over (\n" +
				"      partition by id_explain_plan order by y_cart\n" +
				"      rows between unbounded preceding and 1 preceding\n" +
				"    ), 0) as height_before\n" +
				"  , (row_number() over (partition by id_explain_plan order by y_cart) - 1) as row_index\n" +
				"  from cteRows\n" +
				")\n" +
				"update explain_plan_operator_annotations as EPOA set\n" +
				"row_boundary_top = (\n" +
				"  select height_before + " + verticalGap + " * row_index from cteOrdered as CTE\n" +
				"  where CTE.id_explain_plan = EPOA.id_explain_plan and CTE.y_cart = EPOA.y_cart\n" +
				")\n" +
				"where id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);

		// set row_boundary_bottom
		strSQL = "update explain_plan_operator_annotations as EPOA set\n" +
				"row_boundary_bottom = row_boundary_top + row_height\n" +
				"where id_explain_plan = " + intIDExplainPlan + ";\n";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, x_cart, y_cart, row_height, previous_y_rect, y_rect from explain_plan_operator_annotations order by id_explain_plan_property;
*/

		// set top and bottom side of each operator box
		// Include zoomed outside top margin so north text + chips sit inside the row
		// (paint subtracts withZoom(outside_box_top_margin) from box_top).
		strSQL = "update explain_plan_operator_annotations set\n" +
			"box_top = row_boundary_top\n" +
			"  + coalesce(warning_tags_fontmetrics_height, 0)\n" +
			"  + " + warningChipGapPx + "\n" + // same reserved gap as operator_height when tags are empty
			"  + north_1_fontmetrics_height\n" +
			"  + " + outsideBoxTopMarginZoomed + "\n" +
			"where id_explain_plan = " + intIDExplainPlan + ";\n" + 
			"update explain_plan_operator_annotations set\n" +
			"box_bottom = box_top + box_height\n" +
			"where id_explain_plan = " + intIDExplainPlan + ";\n"; 
		if (bolShowSQL == true) { System.out.println(strSQL); }
		Database.dml(strSQL);
/*
select id_explain_plan_property, previous_y_rect, y_rect, operator_box_top_y_rect, operator_box_bottom_y_rect
from explain_plan_operator_annotations
order by id_explain_plan_property;
*/
	}

	public void clearClickableShapes() {
		propertyVsShapesMap = new HashMap<>();
		showWorkerToggleVsShapesMap = new HashMap<>();
		synchronized (warningChipHits) {
			warningChipHits.clear();
		}
	}
	
	// include time slider
	public void drawOperatorBox(Graphics2D g, int id_explain_plan_property, int box_left, int box_right, int box_top, int box_bottom
		, boolean has_workers, boolean workers_expanded, int intSliderType, Double sliderMs, Double startMs, Double durationMs, Double costSlider, Double startupCost, Double costDifferential) {

		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		float arc = withZoom(OPERATOR_BOX_CORNER_RADIUS);
		float x = GRAPH_LEFT_MARGIN + box_left;
		float y = GRAPH_TOP_MARGIN + box_top;
		float w = box_right - box_left;
		float h = box_bottom - box_top;
		RoundRectangle2D rctOperatorBox = new RoundRectangle2D.Float(x, y, w, h, arc, arc);

		// Soft drop shadow (not used for hit-testing)
		int shadowOffset = Math.max(1, withZoom(2));
		g.setColor(new Color(0, 0, 0, UiTheme.isDark() ? 90 : 45));
		g.fill(new RoundRectangle2D.Float(x + shadowOffset, y + shadowOffset, w, h, arc, arc));

		boolean hovered = hoveredOperatorId != null && hoveredOperatorId.intValue() == id_explain_plan_property;
		boolean selected = selectedOperatorId != null && selectedOperatorId.intValue() == id_explain_plan_property;
		// Hover may tint the box; selection uses the outer rounded outline only (no fill).
		if (hovered && !selected) {
			g.setColor(new Color(0xF1, 0xF5, 0xF9, UiTheme.isDark() ? 80 : 160));
			g.fill(rctOperatorBox);
		}

		g.setStroke(new BasicStroke(selected ? OPERATOR_BOX_THICKNESS + 1 : OPERATOR_BOX_THICKNESS));

		// partially fill box if timer / cost slider is being used
		if (getSliderType() == SliderPanel.SLIDER_TYPE_TIME && sliderMs > 0 && startMs != null) {
			double sliderMsMinusStartMs = sliderMs - startMs;
			double percentageOfBoxFilled = sliderMsMinusStartMs / durationMs; 
			if (percentageOfBoxFilled > 1.0)
				percentageOfBoxFilled = 1.0;
			int totalBoxWidth = box_right - box_left;
			int pixelsFilled = (int) ((double) totalBoxWidth * percentageOfBoxFilled);
			int pixelsBoxLeft = box_right - pixelsFilled;
			
			if (percentageOfBoxFilled == 1.0)
				g.setColor(TIME_SLIDER_BACKGROUND_COLOR_FILLED);
			else
				g.setColor(TIME_SLIDER_BACKGROUND_COLOR);

			Shape priorClip = g.getClip();
			g.clip(rctOperatorBox);
			g.fillRect(GRAPH_LEFT_MARGIN + pixelsBoxLeft, GRAPH_TOP_MARGIN + box_top, box_right - pixelsBoxLeft, box_bottom - box_top);
			g.setClip(priorClip);
		} else if (getSliderType() == SliderPanel.SLIDER_TYPE_COST && costSlider > 0 && startupCost != null) {
			double sliderCostMinusStartupCost = costSlider - startupCost;
			double percentageOfBoxFilled = sliderCostMinusStartupCost / costDifferential; 
			if (percentageOfBoxFilled > 1.0)
				percentageOfBoxFilled = 1.0;
			int totalBoxWidth = box_right - box_left;
			int pixelsFilled = (int) ((double) totalBoxWidth * percentageOfBoxFilled);
			int pixelsBoxLeft = box_right - pixelsFilled;
			
			if (percentageOfBoxFilled == 1.0)
				g.setColor(COST_SLIDER_BACKGROUND_COLOR_FILLED);
			else
				g.setColor(COST_SLIDER_BACKGROUND_COLOR);

			Shape priorClip = g.getClip();
			g.clip(rctOperatorBox);
			g.fillRect(GRAPH_LEFT_MARGIN + pixelsBoxLeft, GRAPH_TOP_MARGIN + box_top, box_right - pixelsBoxLeft, box_bottom - box_top);
			g.setClip(priorClip);
		}

		Color boxStroke = UiTheme.isDark() ? new Color(0xCB, 0xD5, 0xE1) : OPERATOR_BOX_COLOR;
		if (selected) {
			boxStroke = new Color(0x25, 0x63, 0xEB);
		}
		g.setColor(boxStroke);
		updateShapesMap(id_explain_plan_property, rctOperatorBox);
		g.draw(rctOperatorBox);
		
		// Worker toggle is drawn after operator icons so it stays on top.
	}

	/** Draws the worker expand/collapse control above icons (box + up/down caret). */
	private void drawWorkerToggleControl(Graphics2D g, int id_explain_plan_property, int box_right, int box_top, boolean workers_expanded) {
		g.setStroke(new BasicStroke(OPERATOR_BOX_THICKNESS));
		float arc = withZoom(4);
		RoundRectangle2D rctWorkerToggleBox = new RoundRectangle2D.Float(
				GRAPH_LEFT_MARGIN + box_right - withZoom(15), GRAPH_TOP_MARGIN + box_top, withZoom(15), withZoom(15), arc, arc);
		updateWorkerToggleShapesMap(id_explain_plan_property, rctWorkerToggleBox);
		Color previous = g.getColor();
		g.setColor(UiTheme.isDark() ? new Color(0x1E, 0x29, 0x3B) : Color.WHITE);
		g.fill(rctWorkerToggleBox);
		g.setColor(UiTheme.isDark() ? new Color(0xCB, 0xD5, 0xE1) : OPERATOR_BOX_COLOR);
		g.draw(rctWorkerToggleBox);
		drawWorkerToggleCaret(g, rctWorkerToggleBox, workers_expanded);
		g.setColor(previous);
	}

	private void drawWorkerToggleCaret(Graphics2D g, RectangularShape box, boolean expanded) {
		double cx = box.getCenterX();
		double cy = box.getCenterY();
		double halfWidth = box.getWidth() * 0.28;
		double halfHeight = box.getHeight() * 0.22;
		Path2D caret = new Path2D.Double();
		if (expanded) {
			// point up — click to collapse
			caret.moveTo(cx, cy - halfHeight);
			caret.lineTo(cx + halfWidth, cy + halfHeight);
			caret.lineTo(cx - halfWidth, cy + halfHeight);
		} else {
			// point down — click to expand
			caret.moveTo(cx, cy + halfHeight);
			caret.lineTo(cx - halfWidth, cy - halfHeight);
			caret.lineTo(cx + halfWidth, cy - halfHeight);
		}
		caret.closePath();
		g.fill(caret);
	}
	
	// map node type to icon file
	private String planIconFile(String nodeType, String joinType, String operation, String strategy, String command) {
		String iconFileName = null;
		// Text plans keep text-native Node Type in properties; icons use JSON base names.
		nodeType = ExplainTextPlanConverter.resolveIconNodeType(nodeType, joinType, operation, strategy);
		if (nodeType == null) { nodeType = ""; }
		if (joinType == null) { joinType = ""; }
		if (operation == null) { operation = ""; }
		if (strategy == null) { strategy = ""; }
		if (command == null) { command = ""; }
		if (nodeType == "" && joinType == "" && operation == "" && strategy == "" && command == "") {
			iconFileName = "Server.png";
		} else if (nodeType.equalsIgnoreCase("aggregate") == true) {
			iconFileName = "ex_aggregate.svg";
		} else if (nodeType.equalsIgnoreCase("append") == true) {
			iconFileName = "ex_append.svg";
		} else if (nodeType.equalsIgnoreCase("BitmapAnd") == true) {
			iconFileName = "ex_bmp_and.svg";
		} else if (nodeType.equalsIgnoreCase("BitmapOr") == true) {
			iconFileName = "ex_bmp_or.svg";
		} else if (nodeType.equalsIgnoreCase("bitmap heap scan") == true) {
			iconFileName = "ex_bmp_heap.svg";
		} else if (nodeType.equalsIgnoreCase("bitmap index scan") == true) {
			iconFileName = "ex_bmp_index.svg";
		} else if (nodeType.equalsIgnoreCase("cte scan") == true || nodeType.equalsIgnoreCase("with cte") == true) {
			iconFileName = "ex_cte_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Custom Scan") == true) {
			iconFileName = "ex_custom_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Foreign scan") == true) {
			iconFileName = "ex_foreign_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Function Scan") == true) {
			iconFileName = "ex_table_func_scan.svg";
		} else if (nodeType.equalsIgnoreCase("gather") == true) {
			iconFileName = "ex_gather_motion.svg";
		} else if (nodeType.equalsIgnoreCase("gather merge") == true) {
			iconFileName = "ex_gather_merge.svg";
		} else if (nodeType.equalsIgnoreCase("group") == true) {
			iconFileName = "ex_group.svg";
		} else if (nodeType.equalsIgnoreCase("hash") == true) {
			iconFileName = "ex_hash.svg";
		} else if (nodeType.equalsIgnoreCase("hash join") == true && (joinType.isBlank()
				|| joinType.equalsIgnoreCase("full") || joinType.equalsIgnoreCase("inner")
				|| joinType.equalsIgnoreCase("anti"))) {
			// Parallel Hash Join often has no Join Type (defaults to Inner); Anti shares this icon
			iconFileName = "ex_join.svg";
		} else if (nodeType.equalsIgnoreCase("hash join") == true && (joinType.equalsIgnoreCase("left") == true || joinType.equalsIgnoreCase("right") == true || joinType.equalsIgnoreCase("semi") == true)) {
			iconFileName = "ex_hash_semi_join.svg";
		} else if (nodeType.equalsIgnoreCase("Incremental Sort") == true) {
			iconFileName = "ex_incremental_sort.svg";
		} else if (nodeType.equalsIgnoreCase("index only scan") == true) {
			iconFileName = "ex_index_only_scan.svg";
		} else if (nodeType.equalsIgnoreCase("index scan") == true) {
			iconFileName = "ex_index_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Limit") == true) {
			iconFileName = "ex_limit.svg";
		} else if (nodeType.equalsIgnoreCase("LockRows") == true) {
			iconFileName = "ex_lock_rows.svg";
		} else if (nodeType.equalsIgnoreCase("materialize") == true) {
			iconFileName = "ex_materialize.svg";
		} else if (nodeType.equalsIgnoreCase("Memoize") == true) {
			iconFileName = "ex_memoize.svg";
		} else if (nodeType.equalsIgnoreCase("Merge Append") == true) {
			iconFileName = "ex_merge_append.svg";
		} else if (nodeType.equalsIgnoreCase("merge join") == true && (joinType.equalsIgnoreCase("anti") == true)) {
			iconFileName = "ex_merge_anti_join.svg";
		} else if (nodeType.equalsIgnoreCase("merge join") == true && (joinType.isBlank()
				|| joinType.equalsIgnoreCase("full") || joinType.equalsIgnoreCase("inner"))) {
			iconFileName = "ex_merge.svg";
		} else if (nodeType.equalsIgnoreCase("merge join") == true && (joinType.equalsIgnoreCase("left") == true || joinType.equalsIgnoreCase("right") == true || joinType.equalsIgnoreCase("semi") == true)) {
			iconFileName = "ex_merge_semi_join.svg";
		} else if (nodeType.equalsIgnoreCase("modifytable") == true && operation.equalsIgnoreCase("delete") == true) {
			iconFileName = "ex_delete.svg";
		} else if (nodeType.equalsIgnoreCase("modifytable") == true && operation.equalsIgnoreCase("insert") == true) {
			iconFileName = "ex_insert.svg";
		} else if (nodeType.equalsIgnoreCase("modifytable") == true && operation.equalsIgnoreCase("merge") == true) {
			iconFileName = "ex_merge_modify.svg";
		} else if (nodeType.equalsIgnoreCase("modifytable") == true && operation.equalsIgnoreCase("update") == true) {
			iconFileName = "ex_update.svg";
		} else if (nodeType.equalsIgnoreCase("Named Tuplestore Scan") == true) {
			iconFileName = "ex_named_tuplestore_scan.svg";
		} else if (nodeType.equalsIgnoreCase("nested loop") == true && joinType.equalsIgnoreCase("anti") == true) {
			iconFileName = "ex_nested_loop_anti_join.svg";
		} else if (nodeType.equalsIgnoreCase("nested loop") == true && (joinType.isBlank()
				|| joinType.equalsIgnoreCase("full") || joinType.equalsIgnoreCase("inner"))) {
			iconFileName = "ex_nested.svg";
		} else if (nodeType.equalsIgnoreCase("nested loop") == true && (joinType.equalsIgnoreCase("left") == true || joinType.equalsIgnoreCase("right") == true || joinType.equalsIgnoreCase("semi") == true)) {
			iconFileName = "ex_nested_loop_semi_join.svg";
		} else if (nodeType.equalsIgnoreCase("ProjectSet") == true) {
			iconFileName = "ex_projectset.svg";
		} else if (nodeType.equalsIgnoreCase("Recursive Union") == true) {
			iconFileName = "ex_recursive_union.svg";
		} else if (nodeType.equalsIgnoreCase("Result") == true) {
			iconFileName = "ex_result.svg";
		} else if (nodeType.equalsIgnoreCase("Sample Scan") == true) {
			iconFileName = "ex_sample_scan.svg";
		} else if (nodeType.equalsIgnoreCase("seq scan") == true) {
			iconFileName = "ex_scan.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true && strategy.equalsIgnoreCase("Hashed") == true && command.equalsIgnoreCase("except") == true) {
			iconFileName = "ex_hash_setop_except.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true && strategy.equalsIgnoreCase("Hashed") == true && command.equalsIgnoreCase("except all") == true) {
			iconFileName = "ex_hash_setop_except_all.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true && strategy.equalsIgnoreCase("Hashed") == true && command.equalsIgnoreCase("intersect") == true) {
			iconFileName = "ex_hash_setop_intersect.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true && strategy.equalsIgnoreCase("Hashed") == true && command.equalsIgnoreCase("intersect all") == true) {
			iconFileName = "ex_hash_setop_intersect_all.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true && strategy.equalsIgnoreCase("Hashed") == true && command.equalsIgnoreCase("unknown") == true) {
			iconFileName = "ex_hash_setop_unknown.svg";
		} else if (nodeType.equalsIgnoreCase("SetOp") == true) {
			iconFileName = "ex_setop.svg";
		} else if (nodeType.equalsIgnoreCase("sort") == true) {
			iconFileName = "ex_sort.svg";
		} else if (nodeType.equalsIgnoreCase("subquery scan") == true) {
			iconFileName = "ex_subplan.svg"; // I don't think this is right
		} else if (nodeType.equalsIgnoreCase("Table Function Scan") == true) {
			iconFileName = "ex_table_func_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Tid Range Scan") == true) {
			iconFileName = "ex_tid_range_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Tid Scan") == true) {
			iconFileName = "ex_tid_scan.svg";
		} else if (nodeType.equalsIgnoreCase("Unique") == true) {
			iconFileName = "ex_unique.svg";
		} else if (nodeType.equalsIgnoreCase("Values Scan") == true) {
			iconFileName = "ex_values_scan.svg";
		} else if (nodeType.equalsIgnoreCase("windowagg") == true) {
			iconFileName = "ex_window_aggregate.svg";
		} else if (nodeType.equalsIgnoreCase("WorkTable Scan") == true) {
			iconFileName = "ex_worktable_scan.svg";
		} else {
			iconFileName = "ex_unknown.svg";
		}
		return iconFileName;
	}
	
	// show PNG icon
	public void drawOperatorPNGIcon(Graphics2D g, int box_left, int box_right, int box_top, int box_bottom, String node_type
			, String join_type, String operation, String strategy, String command) {
		URL objURL = null;
		BufferedImage objImage = null;
		String iconFile = planIconFile(node_type, join_type, operation, strategy, command);
		objURL = this.getClass().getResource("/images/" + iconFile);
		try {
			objImage = ImageIO.read(objURL);
		} catch (IOException e) {
			e.printStackTrace();
		}
		if (objImage == null) {
			return;
		}
		// Match SVG icons: fill the operator box (Server.png is 16x16; without scaling it looks tiny)
		int iconSize = withZoom(OPERATOR_BOX_WIDTH);
		g.drawImage(objImage, GRAPH_LEFT_MARGIN + box_left, GRAPH_TOP_MARGIN + box_top, iconSize, iconSize, null);
	}

	class BufferedImageTranscoder extends ImageTranscoder {
	  @Override
	  public BufferedImage createImage(int w, int h) {
	    BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
	    return bi;
	  }

	  @Override
	  public void writeImage(BufferedImage img, TranscoderOutput output) {
	    this.img = img;
	  }

	  public BufferedImage getBufferedImage() {
	    return img;
	  }
	  
	  private BufferedImage img = null;
	}

	// show SVG icon
//	public void drawOperatorSVGIcon(Graphics2D g, int box_left, int box_right, int box_top, int box_bottom, String node_type, String join_type, boolean previousIconTypeIdentical) {
	public BufferedImage drawOperatorSVGIcon(Graphics2D g, int box_left, int box_right, int box_top, int box_bottom
			, String node_type, String join_type, String operation, String strategy, String command
			, boolean previousIconTypeIdentical, BufferedImage objImage) {
		boolean bolShowProperties = false;
		//URL objURL = null;
		//BufferedImage objImage = null;
		if (bolShowProperties == true) { System.out.println("node_type: " + node_type + ", join_type: " + join_type); }
		if (bolShowProperties == true) { System.out.println("previousIconTypeIdentical: " + previousIconTypeIdentical); }
		if (previousIconTypeIdentical == false) {
			String iconFile = planIconFile(node_type, join_type, operation, strategy, command);
			URL objURL = getClass().getResource("/images/" + iconFile);
			
		    BufferedImageTranscoder imageTranscoder = new BufferedImageTranscoder();
			
		    imageTranscoder.addTranscodingHint(PNGTranscoder.KEY_WIDTH, (float) withZoom(OPERATOR_BOX_WIDTH));
		    imageTranscoder.addTranscodingHint(PNGTranscoder.KEY_HEIGHT, (float) withZoom(OPERATOR_BOX_WIDTH));
		    
		    TranscoderInput input = new TranscoderInput(objURL.toString());
		    try {
				imageTranscoder.transcode(input, null);
			} catch (TranscoderException e) {
				e.printStackTrace();
			}
		
		    //BufferedImage objImage = imageTranscoder.getBufferedImage();
		    objImage = imageTranscoder.getBufferedImage();
		}
		g.drawImage(objImage, GRAPH_LEFT_MARGIN + box_left, GRAPH_TOP_MARGIN + box_top, null);
		return objImage;
	}
	
//	private void drawOperatorIcon(Graphics2D g, int box_left, int box_right, int box_top, int box_bottom, String node_type, String join_type, boolean previousIconTypeIdentical) {
	private BufferedImage drawOperatorIcon(Graphics2D g, int box_left, int box_right, int box_top, int box_bottom
			, String node_type, String join_type, String operation, String strategy, String command
			, boolean previousIconTypeIdentical, BufferedImage objImage) {
		String iconFile = planIconFile(node_type, join_type, operation, strategy, command);
		if (iconFile.endsWith(".png") ==  true) {
			drawOperatorPNGIcon(g, box_left, box_right, box_top, box_bottom, node_type, join_type, operation, strategy, command);
		} else if (iconFile.endsWith(".svg") ==  true) {
			objImage = drawOperatorSVGIcon(g, box_left, box_right, box_top, box_bottom, node_type, join_type, operation, strategy, command, previousIconTypeIdentical, objImage);
		}
		return objImage;
	}
	
	/** Same typeface as Plan Source field labels (UIManager Label.font). */
	private Font operatorLabelFont() {
		Font labelFont = javax.swing.UIManager.getFont("Label.font");
		if (labelFont == null) {
			labelFont = new Font(OPERATOR_FONT_NAME, OPERATOR_FONT_STYLE, OPERATOR_FONT_SIZE);
		}
		return labelFont.deriveFont(OPERATOR_FONT_STYLE, (float) withZoom(Math.max(labelFont.getSize(), OPERATOR_FONT_SIZE)));
	}

	/** Loaded once from {@code /fonts/fa-solid-900.ttf} (Font Awesome Free). */
	private static Font fontAwesomeSolidBase;

	private int warningTagsFontSize() {
		return Math.max(withZoom(Math.max(OPERATOR_FONT_SIZE, 12)), operatorLabelFont().getSize() + 1);
	}

	/** Font Awesome Free Solid for warning glyphs ({@code fa-clock}, {@code fa-filter}, …). */
	private Font warningTagsFontAwesomeFont() {
		int size = warningTagsFontSize();
		if (fontAwesomeSolidBase == null) {
			synchronized (PlanGraphPanel.class) {
				if (fontAwesomeSolidBase == null) {
					try (java.io.InputStream in = PlanGraphPanel.class
							.getResourceAsStream("/fonts/fa-solid-900.ttf")) {
						if (in != null) {
							Font created = Font.createFont(Font.TRUETYPE_FONT, in);
							GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(created);
							fontAwesomeSolidBase = created;
						}
					} catch (Exception e) {
						System.err.println("Unable to load Font Awesome solid font: " + e.getMessage());
					}
					if (fontAwesomeSolidBase == null) {
						fontAwesomeSolidBase = operatorLabelFont();
					}
				}
			}
		}
		return fontAwesomeSolidBase.deriveFont(Font.PLAIN, (float) size);
	}

	private Font fontForWarningTag(String tag) {
		if (OperatorWarnings.TAG_COST.equals(tag)) {
			return operatorLabelFont().deriveFont(Font.BOLD, (float) warningTagsFontSize());
		}
		return warningTagsFontAwesomeFont();
	}

	/** Uniform square chip side so Time is not wider than Rows/Filter. */
	private int warningChipSide(FontMetrics fm) {
		int padY = warningChipPadY();
		return Math.max(fm.getAscent(), fm.stringWidth("W")) + padY * 2;
	}

	private int warningChipPadX() {
		return Math.max(3, withZoom(3));
	}

	private int warningChipPadY() {
		return Math.max(2, withZoom(2));
	}

	private int warningChipGap() {
		return Math.max(3, withZoom(3));
	}

	/** Solid chip behind each warning glyph so outline/emoji symbols read clearly. */
	private static Color warningChipBackground(String tag) {
		if (OperatorWarnings.TAG_TIME.equals(tag)) {
			return new Color(0x0E, 0xA5, 0xE9); // sky
		}
		if (OperatorWarnings.TAG_COST.equals(tag)) {
			return new Color(0xF5, 0x9E, 0x0B); // amber
		}
		if (OperatorWarnings.TAG_ROWS.equals(tag)) {
			return new Color(0xF4, 0x3F, 0x5E); // rose
		}
		if (OperatorWarnings.TAG_FILTER.equals(tag)) {
			return new Color(0x22, 0xC5, 0x5E); // green
		}
		if (OperatorWarnings.TAG_HEAP.equals(tag)) {
			return new Color(0xA8, 0x55, 0xF7); // purple
		}
		return new Color(0x64, 0x74, 0x8B);
	}

	private static Color warningChipForeground(String tag) {
		// Near-black on bright chips — keeps $ / fa-filter looking solid, not hollow.
		return new Color(0x0B, 0x12, 0x20);
	}

	private int measureWarningTagsWidth(String warningTags) {
		if (warningTags == null || warningTags.isEmpty()) {
			return 0;
		}
		int gap = warningChipGap();
		int count = 0;
		int side = 0;
		for (String part : warningTags.trim().split("\\s+")) {
			if (part.isEmpty()) {
				continue;
			}
			side = Math.max(side, warningChipSide(getFontMetrics(fontForWarningTag(part))));
			count++;
		}
		if (count == 0) {
			return 0;
		}
		return count * side + (count - 1) * gap;
	}

	private int measureWarningTagsHeight(String warningTags) {
		if (warningTags == null || warningTags.isEmpty()) {
			return 0;
		}
		int max = 0;
		for (String part : warningTags.trim().split("\\s+")) {
			if (part.isEmpty()) {
				continue;
			}
			max = Math.max(max, warningChipSide(getFontMetrics(fontForWarningTag(part))));
		}
		return max;
	}

	/** North/south operator labels: blue in light themes, soft white in dark. */
	private Color operatorLabelColor() {
		return UiTheme.isDark() ? OPERATOR_FONT_FOREGROUND_COLOR_DARK : OPERATOR_FONT_FOREGROUND_COLOR;
	}

	private Color workerTitleColor() {
		return UiTheme.isDark() ? OPERATOR_FONT_FOREGROUND_COLOR_DARK : WORKER_TITLE_FONT_COLOR;
	}

	private Color workerTextColor() {
		return UiTheme.isDark() ? OPERATOR_FONT_FOREGROUND_COLOR_DARK : WORKER_TEXT_FONT_COLOR;
	}

	/**
	 * Dashboard warning glyphs on equal square chips, parked just above north Cost/Time text.
	 * {@code metricsRow} supplies live values for chip hover tooltips (may be null).
	 */
	public void drawWarningTags(Graphics2D g, int x_center, int north_y_baseline,
			int north_1_fontmetrics_height, int outside_box_top_margin, String warning_tags,
			int warning_tags_fontmetrics_width, int warning_tags_fontmetrics_height,
			JsonObject metricsRow) {
		if (warning_tags == null || warning_tags.trim().isEmpty()) {
			return;
		}
		int gap = warningChipGap();
		// Center with live width only — max(live, stored) shifted chips when zoom left
		// stale warning_tags_fontmetrics_width from a higher zoom.
		int textWidth = Math.max(1, measureWarningTagsWidth(warning_tags));
		int northBaseline = GRAPH_TOP_MARGIN + north_y_baseline - withZoom(outside_box_top_margin);
		// Sit just above the north label using live label ascent (same as selection bounds).
		// Do not stack another north_1_fontmetrics_height subtract — that blew chips upward when zoomed.
		FontMetrics northFm = getFontMetrics(operatorLabelFont());
		int northTop = northBaseline - Math.max(1, northFm.getAscent());
		int chipBottom = northTop - gap;
		int textX = GRAPH_LEFT_MARGIN + x_center - (textWidth / 2);
		String[] parts = warning_tags.trim().split("\\s+");
		int x = textX;
		float arc = Math.max(4f, withZoom(4));
		String timePct = blankIfNullish(metricsRow == null ? null
				: metricsRow.getString("exclusive_time_percentage_string"));
		String costPct = blankIfNullish(metricsRow == null ? null
				: metricsRow.getString("cost_percentage_string"));
		String estimateRatio = warningEstimateRatioTooltip(metricsRow);
		String filterMetric = Database.loadWarningFilterMetric();
		String filterPct = warningFilterPercentTooltip(metricsRow, filterMetric);
		String heapPct = warningHeapPercentTooltip(metricsRow);
		for (int i = 0; i < parts.length; i++) {
			String part = parts[i];
			if (part.isEmpty()) {
				continue;
			}
			if (i > 0) {
				x += gap;
			}
			Font font = fontForWarningTag(part);
			g.setFont(font);
			FontMetrics fm = g.getFontMetrics(font);
			int side = warningChipSide(fm);
			int glyphW = fm.stringWidth(part);
			int ascent = fm.getAscent();
			int chipY = chipBottom - side;
			int glyphX = x + Math.max(0, (side - glyphW) / 2);
			int glyphBaseline = chipY + (side + ascent) / 2;
			Paint priorPaint = g.getPaint();
			g.setPaint(warningChipBackground(part));
			g.fill(new RoundRectangle2D.Float(x, chipY, side, side, arc, arc));
			g.setPaint(priorPaint);
			drawStringWithFindHighlights(g, part, glyphX, glyphBaseline, warningChipForeground(part));
			String tip = OperatorWarnings.tooltipFor(part, timePct, costPct, estimateRatio, filterPct,
					filterMetric, heapPct);
			if (tip != null && !tip.isEmpty()) {
				synchronized (warningChipHits) {
					warningChipHits.add(new WarningChipHit(new Rectangle(x, chipY, side, side), tip));
				}
			}
			x += side;
		}
	}

	/** Display ratio for Rows chip tooltip ({@code 156:1}), rows or mass per Settings. */
	private String warningEstimateRatioTooltip(JsonObject row) {
		if (row == null) {
			return "";
		}
		Double actual;
		Double estimated;
		if (OperatorWarnings.METRIC_MASS.equals(Database.loadWarningRatioMetric())) {
			actual = toDouble(row.get("actual_data_size_bytes"));
			estimated = toDouble(row.get("estimated_data_size_bytes"));
		} else {
			actual = toDouble(row.get("actual_rows"));
			estimated = toDouble(row.get("plan_rows"));
		}
		if (actual == null || estimated == null) {
			return "";
		}
		String ratio = formatCalculatedRatio(actual.doubleValue(), estimated.doubleValue());
		return ratio == null ? "" : ratio;
	}

	private String warningFilterPercentTooltip(JsonObject row, String filterMetric) {
		if (row == null) {
			return "";
		}
		Double removed = OperatorWarnings.primaryRemovedRevised(
				toDouble(row.get("total_rows_removed_by_filter")),
				toDouble(row.get("total_rows_removed_by_join_filter")),
				toDouble(row.get("total_rows_removed_by_index_recheck")));
		Double pct = OperatorWarnings.filterRemovedPercent(filterMetric, removed,
				toDouble(row.get("total_actual_rows")), toDouble(row.get("actual_data_size_bytes")));
		if (pct == null) {
			return "";
		}
		return String.format(java.util.Locale.US, "%.0f", pct.doubleValue());
	}

	private String warningHeapPercentTooltip(JsonObject row) {
		if (row == null) {
			return "";
		}
		Double pct = OperatorWarnings.heapFetchPercent(
				toDouble(row.get("heap_fetches")),
				toDouble(row.get("actual_rows")),
				toDouble(row.get("rows_removed_by_filter")),
				toDouble(row.get("rows_removed_by_join_filter")));
		if (pct == null) {
			return "";
		}
		if (pct.isInfinite()) {
			return "∞";
		}
		return String.format(java.util.Locale.US, "%.0f", pct.doubleValue());
	}

	public void drawNorthText(Graphics2D g, int x_center, int y_baseline, String north_1_text
			, int north_1_fontmetrics_width, int north_1_fontmetrics_height, int outside_box_top_margin
			, boolean north_1_highlight_1, boolean north_1_highlight_2
			) {

		if (north_1_text == null) return;
		
		int highlightMargin = withZoom(5);
		
		// draw text — measure with the live Label.font so centering matches the pixels drawn
		g.setFont(operatorLabelFont());
		FontMetrics fm = g.getFontMetrics();
		int textWidth = Math.max(fm.stringWidth(north_1_text), north_1_fontmetrics_width);
		int textHeight = Math.max(fm.getAscent(), north_1_fontmetrics_height);
		int textX = GRAPH_LEFT_MARGIN + x_center - (textWidth / 2);
		Color textColor;
		if (north_1_highlight_1 == true) {
			g.setColor(HIGHLIGHT_1_FONT_BACKGROUND_COLOR);
			g.fillRect(textX - highlightMargin
					, GRAPH_TOP_MARGIN + y_baseline - textHeight
					, textWidth + highlightMargin * 2, textHeight);
			textColor = HIGHLIGHT_1_FONT_FOREGROUND_COLOR;
		} else if (north_1_highlight_2 == true) {
			g.setColor(HIGHLIGHT_2_FONT_BACKGROUND_COLOR);
			g.fillRect(textX - highlightMargin
					, GRAPH_TOP_MARGIN + y_baseline - textHeight
					, textWidth + highlightMargin * 2, textHeight);
			textColor = HIGHLIGHT_2_FONT_FOREGROUND_COLOR;
		} else {
			textColor = operatorLabelColor();
		}
		drawStringWithFindHighlights(g, north_1_text, textX,
				GRAPH_TOP_MARGIN + y_baseline - withZoom(outside_box_top_margin), textColor);
	}
	
	public void drawWorkerText(Graphics2D g, int id_explain_plan_property, int box_left, int box_top, int worker_row_number
			, int inside_box_left_margin, int inside_box_top_margin
			, String worker_title_label_string, int worker_title_label_fontmetrics_height, int worker_title_label_fontmetrics_width
			, String actual_data_size_label_string, int actual_data_size_label_fontmetrics_height, int actual_data_size_label_fontmetrics_width, boolean actual_data_size_highlight_1
			, String actual_rows_label_string, int actual_rows_label_fontmetrics_height, int actual_rows_label_fontmetrics_width, boolean actual_rows_highlight_1
			, String difference_time_label_string, int difference_time_label_fontmetrics_height, int difference_time_label_fontmetrics_width, boolean difference_time_highlight_1
			, String exclusive_time_label_string, int exclusive_time_label_fontmetrics_height, int exclusive_time_label_fontmetrics_width, boolean exclusive_time_highlight_1
		) {
		int y_delta = 0;
		int y_baseline = box_top + worker_title_label_fontmetrics_height;
		//int y_baseline = operator_box_top_y_rect;
		//int y_baseline = operator_box_top_y_rect + withZoom(WORKER_TITLE_FONT_SIZE);
		int with_margin_box_left = box_left + inside_box_left_margin;

		if (actual_data_size_label_string != null) y_delta += actual_data_size_label_fontmetrics_height;
		if (actual_rows_label_string != null) y_delta += actual_rows_label_fontmetrics_height;
		if (difference_time_label_string != null) y_delta += difference_time_label_fontmetrics_height;
		
		// I don't think exclusive time worker has any real meaning
		if (exclusive_time_label_string != null) y_delta += exclusive_time_label_fontmetrics_height;

		// bump it down more
		// using WORKER_TEXT_FONT_SIZE b/c we don't know which label above will be used
		if (worker_title_label_string != null) y_delta += worker_title_label_fontmetrics_height + withZoom(WORKER_TEXT_FONT_SIZE);
		
		y_delta *= worker_row_number;
		y_baseline += y_delta;
		
		// allow for the margin
		y_baseline += inside_box_top_margin;

		// draw worker text

		// title
		g.setFont(new Font(WORKER_TITLE_FONT_NAME, WORKER_TITLE_FONT_STYLE, withZoom(WORKER_TITLE_FONT_SIZE)));
		g.setColor(workerTitleColor());
		g.drawString(worker_title_label_string, GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline);
		y_baseline += actual_data_size_label_fontmetrics_height; // using the worker title height may throw off vertical spacing

		// text
		// actual_data_size_label_string
		g.setFont(new Font(WORKER_TEXT_FONT_NAME, WORKER_TEXT_FONT_STYLE, withZoom(WORKER_TEXT_FONT_SIZE)));
		if (actual_data_size_label_string != null) {
			if (actual_data_size_highlight_1 == true) {
				g.setColor(HIGHLIGHT_1_FONT_BACKGROUND_COLOR);
				g.fillRect(GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline - actual_data_size_label_fontmetrics_height, actual_data_size_label_fontmetrics_width, actual_data_size_label_fontmetrics_height);
				g.setColor(HIGHLIGHT_1_FONT_FOREGROUND_COLOR);
			}
			g.drawString(actual_data_size_label_string, GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline);
			g.setColor(workerTextColor());
			y_baseline += actual_data_size_label_fontmetrics_height;
		}
		
		// actual_rows_label_string
		g.setFont(new Font(WORKER_TEXT_FONT_NAME, WORKER_TEXT_FONT_STYLE, withZoom(WORKER_TEXT_FONT_SIZE)));
		if (actual_rows_label_string != null) {
			if (actual_rows_highlight_1 == true) {
				g.setColor(HIGHLIGHT_1_FONT_BACKGROUND_COLOR);
				g.fillRect(GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline - actual_rows_label_fontmetrics_height, actual_rows_label_fontmetrics_width, actual_rows_label_fontmetrics_height);
				g.setColor(HIGHLIGHT_1_FONT_FOREGROUND_COLOR);
			}
			g.drawString(actual_rows_label_string, GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline);
			g.setColor(workerTextColor());
			y_baseline += actual_rows_label_fontmetrics_height;
		}
		
		// difference_time_label_string
		if (difference_time_label_string != null) {
			if (difference_time_highlight_1 == true) {
				g.setColor(HIGHLIGHT_1_FONT_BACKGROUND_COLOR);
				g.fillRect(GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline - difference_time_label_fontmetrics_height, difference_time_label_fontmetrics_width, difference_time_label_fontmetrics_height);
				g.setColor(HIGHLIGHT_1_FONT_FOREGROUND_COLOR);
			}
			g.drawString(difference_time_label_string, GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline);
			g.setColor(workerTextColor());
			y_baseline += difference_time_label_fontmetrics_height;
		}

		// exclusive_time_label_string
		if (exclusive_time_label_string != null) {
			if (exclusive_time_highlight_1 == true) {
				g.setColor(HIGHLIGHT_1_FONT_BACKGROUND_COLOR);
				g.fillRect(GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline - exclusive_time_label_fontmetrics_height, exclusive_time_label_fontmetrics_width, exclusive_time_label_fontmetrics_height);
				g.setColor(HIGHLIGHT_1_FONT_FOREGROUND_COLOR);
			}
			g.drawString(exclusive_time_label_string, GRAPH_LEFT_MARGIN + with_margin_box_left, GRAPH_TOP_MARGIN + y_baseline);
			g.setColor(workerTextColor());
			y_baseline += exclusive_time_label_fontmetrics_height;
		}
		
	}
	
	// REFACTORED
	public void drawSouthText(Graphics2D g, int id_explain_plan_property, int x_center, int y_baseline
			, String south_1_text, int south_1_fontmetrics_width, int south_1_fontmetrics_height
			, String south_2_text, int south_2_fontmetrics_width, int south_2_fontmetrics_height
			, String south_3_text, int south_3_fontmetrics_width, int south_3_fontmetrics_height
			, String south_4_text, int south_4_fontmetrics_width, int south_4_fontmetrics_height
			, String south_5_text, int south_5_fontmetrics_width, int south_5_fontmetrics_height
		) {
	
		// draw text — center with live FontMetrics so outline/hit bounds stay aligned
		g.setFont(operatorLabelFont());
		Color labelColor = operatorLabelColor();
		FontMetrics fm = g.getFontMetrics();
		y_baseline += south_1_fontmetrics_height; // bump it down
		if (south_1_text != null) {
			int w = Math.max(fm.stringWidth(south_1_text), south_1_fontmetrics_width);
			drawStringWithFindHighlights(g, south_1_text,
					GRAPH_LEFT_MARGIN + x_center - (w / 2), GRAPH_TOP_MARGIN + y_baseline, labelColor);
		}
		y_baseline += south_1_fontmetrics_height;
		if (south_2_text != null) {
			int w = Math.max(fm.stringWidth(south_2_text), south_2_fontmetrics_width);
			drawStringWithFindHighlights(g, south_2_text,
					GRAPH_LEFT_MARGIN + x_center - (w / 2), GRAPH_TOP_MARGIN + y_baseline, labelColor);
		}
		y_baseline += south_2_fontmetrics_height;
		if (south_3_text != null) {
			int w = Math.max(fm.stringWidth(south_3_text), south_3_fontmetrics_width);
			drawStringWithFindHighlights(g, south_3_text,
					GRAPH_LEFT_MARGIN + x_center - (w / 2), GRAPH_TOP_MARGIN + y_baseline, labelColor);
		}
		y_baseline += south_3_fontmetrics_height;
		if (south_4_text != null) {
			int w = Math.max(fm.stringWidth(south_4_text), south_4_fontmetrics_width);
			drawStringWithFindHighlights(g, south_4_text,
					GRAPH_LEFT_MARGIN + x_center - (w / 2), GRAPH_TOP_MARGIN + y_baseline, labelColor);
		}
		y_baseline += south_4_fontmetrics_height;
		if (south_5_text != null) {
			int w = Math.max(fm.stringWidth(south_5_text), south_5_fontmetrics_width);
			drawStringWithFindHighlights(g, south_5_text,
					GRAPH_LEFT_MARGIN + x_center - (w / 2), GRAPH_TOP_MARGIN + y_baseline, labelColor);
		}
	}
	
	/**
	 * Polyline with quadratic fillets at interior vertices so thick connector strokes
	 * look curved instead of sharp-cornered.
	 */
	private static Path2D roundedPolyline(int[] x, int[] y, float radius) {
		Path2D path = new Path2D.Float();
		if (x == null || y == null || x.length < 2 || x.length != y.length) {
			return path;
		}
		path.moveTo(x[0], y[0]);
		if (x.length == 2) {
			path.lineTo(x[1], y[1]);
			return path;
		}
		for (int i = 1; i < x.length - 1; i++) {
			float x0 = x[i - 1];
			float y0 = y[i - 1];
			float x1 = x[i];
			float y1 = y[i];
			float x2 = x[i + 1];
			float y2 = y[i + 1];
			float d0 = (float) Math.hypot(x1 - x0, y1 - y0);
			float d1 = (float) Math.hypot(x2 - x1, y2 - y1);
			float r = Math.min(radius, Math.min(d0, d1) * 0.5f);
			if (r < 1.5f || d0 < 1f || d1 < 1f) {
				path.lineTo(x1, y1);
				continue;
			}
			float ux0 = (x1 - x0) / d0;
			float uy0 = (y1 - y0) / d0;
			float ux1 = (x2 - x1) / d1;
			float uy1 = (y2 - y1) / d1;
			path.lineTo(x1 - ux0 * r, y1 - uy0 * r);
			path.quadTo(x1, y1, x1 + ux1 * r, y1 + uy1 * r);
		}
		path.lineTo(x[x.length - 1], y[y.length - 1]);
		return path;
	}

	/**
	 * Stroke a shape as short CAP_BUTT segments (reliable on Ubuntu OpenJDK).
	 * Interior joints overlap slightly so flattened curves do not show hairline gaps;
	 * true path endpoints stay unextended so the shaft sits flat on the operator.
	 */
	private static void strokePathAsSegments(Graphics2D g, Shape shape, float flatness, float strokeWidth) {
		if (shape == null) {
			return;
		}
		java.util.ArrayList<float[]> points = new java.util.ArrayList<>();
		PathIterator it = shape.getPathIterator(null, Math.max(0.5f, flatness));
		float[] coords = new float[6];
		float startX = 0f;
		float startY = 0f;
		float curX = 0f;
		float curY = 0f;
		boolean hasPoint = false;
		while (!it.isDone()) {
			int type = it.currentSegment(coords);
			switch (type) {
			case PathIterator.SEG_MOVETO:
				startX = curX = coords[0];
				startY = curY = coords[1];
				hasPoint = true;
				points.add(new float[] { curX, curY });
				break;
			case PathIterator.SEG_LINETO:
				if (hasPoint) {
					curX = coords[0];
					curY = coords[1];
					points.add(new float[] { curX, curY });
				}
				break;
			case PathIterator.SEG_CLOSE:
				if (hasPoint) {
					points.add(new float[] { startX, startY });
				}
				curX = startX;
				curY = startY;
				break;
			default:
				break;
			}
			it.next();
		}
		if (points.size() < 2) {
			return;
		}
		float overlap = Math.max(1.25f, strokeWidth * 0.35f);
		for (int i = 0; i < points.size() - 1; i++) {
			float x0 = points.get(i)[0];
			float y0 = points.get(i)[1];
			float x1 = points.get(i + 1)[0];
			float y1 = points.get(i + 1)[1];
			float dx = x1 - x0;
			float dy = y1 - y0;
			float len = (float) Math.hypot(dx, dy);
			if (len < 0.01f) {
				continue;
			}
			float ux = dx / len;
			float uy = dy / len;
			float ox0 = x0;
			float oy0 = y0;
			float ox1 = x1;
			float oy1 = y1;
			if (i > 0) {
				ox0 -= ux * overlap;
				oy0 -= uy * overlap;
			}
			if (i < points.size() - 2) {
				ox1 += ux * overlap;
				oy1 += uy * overlap;
			}
			g.draw(new java.awt.geom.Line2D.Float(ox0, oy0, ox1, oy1));
		}
	}

	public void drawArrowAndText(Graphics2D g, int id_explain_plan_property, int arrow_line_thickness, int column_boundary_left
			, int column_boundary_right, int box_top, int box_bottom, int box_left, int box_right
			, String arrow_text, int arrow_text_fontmetrics_width, int arrow_text_fontmetrics_height, int arrow_text_bottom_margin
			, boolean total_actual_rows_is_exact, boolean total_actual_mass_is_exact, boolean plan_width_is_zero
			, int previous_column_boundary_right, int previous_box_top, int previous_box_right
			, int previous_box_left, int previous_box_bottom, int row_boundary_top, int previous_row_boundary_bottom
		) {
		drawArrowAndText(g, id_explain_plan_property, arrow_line_thickness, column_boundary_left, column_boundary_right,
				box_top, box_bottom, box_left, box_right, arrow_text, arrow_text_fontmetrics_width,
				arrow_text_fontmetrics_height, arrow_text_bottom_margin, total_actual_rows_is_exact,
				total_actual_mass_is_exact, plan_width_is_zero, previous_column_boundary_right, previous_box_top,
				previous_box_right, previous_box_left, previous_box_bottom, row_boundary_top,
				previous_row_boundary_bottom, true, true);
	}

	private void drawArrowAndText(Graphics2D g, int id_explain_plan_property, int arrow_line_thickness, int column_boundary_left
			, int column_boundary_right, int box_top, int box_bottom, int box_left, int box_right
			, String arrow_text, int arrow_text_fontmetrics_width, int arrow_text_fontmetrics_height, int arrow_text_bottom_margin
			, boolean total_actual_rows_is_exact, boolean total_actual_mass_is_exact, boolean plan_width_is_zero
			, int previous_column_boundary_right, int previous_box_top, int previous_box_right
			, int previous_box_left, int previous_box_bottom, int row_boundary_top, int previous_row_boundary_bottom
			, boolean drawShaft, boolean drawLabel
		) {

		LineThicknesses enmLineThickness = getLineThicknessBy();
		Font arrowTextFont = null;
		Color arrowTextColor = null;

		double xDelta = 0.866025 * Math.max(withZoom(OPERATOR_BOX_HEIGHT) / 1.8, arrow_line_thickness * 1.9);
		double yDelta = 0.5 * Math.max(withZoom(OPERATOR_BOX_HEIGHT) / 2.0, arrow_line_thickness * 1.9);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		int headLength = Math.max(1, (int) Math.round(xDelta));
		int headHalfHeight = Math.max(1, (int) Math.round(yDelta));
		int shaftIntoHead = Math.max(5, Math.min(headLength / 3, Math.max(5, arrow_line_thickness / 3)));

		boolean topRoot = planLayoutOrientation != null && planLayoutOrientation.isTopRoot();
		int[] xLines;
		int[] yLines;
		int[] xTriangle;
		int[] yTriangle;
		int textX;
		int textBaseline;

		if (topRoot) {
			// Vertical, then a shared gutter between this child and its parent, then
			// vertical into the parent. Per-node rotated row boundaries made sibling
			// shafts diagonal and they crossed.
			int childMidX = GRAPH_LEFT_MARGIN + (box_left + box_right) / 2;
			int parentMidX = GRAPH_LEFT_MARGIN + (previous_box_left + previous_box_right) / 2;
			int childTopY = GRAPH_TOP_MARGIN + box_top;
			int parentBottomY = GRAPH_TOP_MARGIN + previous_box_bottom;
			int gutterGap = Math.max(withZoom(8), 6);
			int gutterY = childTopY > parentBottomY + gutterGap
					? parentBottomY + (childTopY - parentBottomY) / 2
					: parentBottomY + gutterGap;
			xLines = new int[] {
				childMidX,
				childMidX,
				parentMidX,
				parentMidX
			};
			yLines = new int[] {
				childTopY,
				gutterY,
				gutterY,
				parentBottomY + headLength - shaftIntoHead
			};
			xTriangle = new int[] {
				parentMidX,
				parentMidX - headHalfHeight,
				parentMidX + headHalfHeight
			};
			yTriangle = new int[] {
				GRAPH_TOP_MARGIN + previous_box_bottom,
				GRAPH_TOP_MARGIN + previous_box_bottom + headLength,
				GRAPH_TOP_MARGIN + previous_box_bottom + headLength
			};
		} else {
			// Left root (default): shaft from child left toward parent right.
			xLines = new int[] {
				GRAPH_LEFT_MARGIN + box_left,
				GRAPH_LEFT_MARGIN + column_boundary_left,
				GRAPH_LEFT_MARGIN + previous_column_boundary_right,
				GRAPH_LEFT_MARGIN + previous_box_right + headLength - shaftIntoHead
			};
			yLines = new int[] {
				GRAPH_TOP_MARGIN + box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2,
				GRAPH_TOP_MARGIN + box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2,
				GRAPH_TOP_MARGIN + previous_box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2,
				GRAPH_TOP_MARGIN + previous_box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2
			};
			xTriangle = new int[] {
				GRAPH_LEFT_MARGIN + previous_box_right,
				GRAPH_LEFT_MARGIN + previous_box_right + headLength,
				GRAPH_LEFT_MARGIN + previous_box_right + headLength
			};
			yTriangle = new int[] {
				GRAPH_TOP_MARGIN + previous_box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2,
				GRAPH_TOP_MARGIN + previous_box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2 - headHalfHeight,
				GRAPH_TOP_MARGIN + previous_box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2 + headHalfHeight
			};
		}

		Color arrowFlatEnd = UiTheme.isDark() ? new Color(0x93, 0xC5, 0xFD) : ARROW_LINE_COLOR_END;
		Color arrowTip = UiTheme.isDark() ? new Color(0x1D, 0x4E, 0xD8) : ARROW_LINE_COLOR;
		if (drawShaft) {
			float cornerRadius = Math.max(10f, Math.max(arrow_line_thickness * 1.25f, withZoom(12)));
			Path2D shaft = roundedPolyline(xLines, yLines, cornerRadius);
			boolean linux = com.formdev.flatlaf.util.SystemInfo.isLinux
					|| System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
			boolean hasLength = xLines[0] != xLines[xLines.length - 1] || yLines[0] != yLines[yLines.length - 1];
			if (linux || !hasLength) {
				g.setColor(arrowTip);
				g.setPaint(arrowTip);
				g.setStroke(new BasicStroke(arrow_line_thickness, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
				strokePathAsSegments(g, shaft, 0.75f, arrow_line_thickness);
			} else {
				g.setStroke(new BasicStroke(arrow_line_thickness, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
				g.setPaint(new LinearGradientPaint(
						(float) xLines[0], (float) yLines[0],
						(float) xLines[xLines.length - 1], (float) yLines[yLines.length - 1],
						new float[] { 0f, 1f },
						new Color[] { arrowFlatEnd, arrowTip }));
				g.draw(shaft);
				g.setPaint(arrowTip);
			}

			g.setColor(arrowTip);
			g.setStroke(new BasicStroke(1));
			g.fillPolygon(xTriangle, yTriangle, xTriangle.length);
		}

		if (drawLabel && arrow_text != null) {
			// Width-0 bitmap location nodes show row counts even under Mass; style as rows.
			boolean massAsRows = plan_width_is_zero
					&& (enmLineThickness == LineThicknesses.ACTUAL_DATA_MASS
							|| enmLineThickness == LineThicknesses.ESTIMATED_DATA_MASS);
			if (massAsRows && enmLineThickness == LineThicknesses.ACTUAL_DATA_MASS
					&& total_actual_rows_is_exact == true) {
				arrowTextFont = new Font(ACTUAL_ROWS_ARROW_FONT_NAME, ACTUAL_ROWS_ARROW_FONT_STYLE, withZoom(ACTUAL_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ACTUAL_ROWS_ARROW_FONT_COLOR;
			} else if (massAsRows && enmLineThickness == LineThicknesses.ACTUAL_DATA_MASS) {
				arrowTextFont = new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_ROWS_ARROW_FONT_COLOR;
			} else if (massAsRows) {
				arrowTextFont = new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_ROWS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ACTUAL_DATA_MASS && total_actual_mass_is_exact == true) {
				arrowTextFont = new Font(ACTUAL_MASS_ARROW_FONT_NAME, ACTUAL_MASS_ARROW_FONT_STYLE, withZoom(ACTUAL_MASS_ARROW_FONT_SIZE));
				arrowTextColor = ACTUAL_MASS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ACTUAL_DATA_MASS && total_actual_mass_is_exact == false) {
				arrowTextFont = new Font(ESTIMATED_MASS_ARROW_FONT_NAME, ESTIMATED_MASS_ARROW_FONT_STYLE, withZoom(ESTIMATED_MASS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_MASS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ACTUAL_ROWS && total_actual_rows_is_exact == true) {
				arrowTextFont = new Font(ACTUAL_ROWS_ARROW_FONT_NAME, ACTUAL_ROWS_ARROW_FONT_STYLE, withZoom(ACTUAL_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ACTUAL_ROWS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ACTUAL_ROWS && total_actual_rows_is_exact == false) {
				arrowTextFont = new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_ROWS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ESTIMATED_DATA_MASS) {
				arrowTextFont = new Font(ESTIMATED_MASS_ARROW_FONT_NAME, ESTIMATED_MASS_ARROW_FONT_STYLE, withZoom(ESTIMATED_MASS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_MASS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ESTIMATED_ROWS) {
				arrowTextFont = new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_ROWS_ARROW_FONT_COLOR;
			} else if (enmLineThickness == LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO
					|| enmLineThickness == LineThicknesses.ACTUAL_VS_ESTIMATED_MASS_RATIO) {
				// Ratios are derived, so keep the plain estimated-rows arrow font.
				arrowTextFont = new Font(ESTIMATED_ROWS_ARROW_FONT_NAME, ESTIMATED_ROWS_ARROW_FONT_STYLE, withZoom(ESTIMATED_ROWS_ARROW_FONT_SIZE));
				arrowTextColor = ESTIMATED_ROWS_ARROW_FONT_COLOR;
			}
			if (plan_width_is_zero == true)
				arrowTextColor = PLAN_WIDTH_0_ARROW_FONT_COLOR;

			if (arrowTextFont == null) {
				arrowTextFont = new Font(ACTUAL_MASS_ARROW_FONT_NAME, ACTUAL_MASS_ARROW_FONT_STYLE,
						withZoom(ACTUAL_MASS_ARROW_FONT_SIZE));
				if (arrowTextColor == null) {
					arrowTextColor = ACTUAL_MASS_ARROW_FONT_COLOR;
				}
			}
			g.setFont(arrowTextFont);
			FontMetrics arrowFm = g.getFontMetrics();
			int gap = Math.max(1, arrow_text_bottom_margin);
			if (topRoot) {
				// Right of the child operator, left-justified against the box.
				int shaftCenterY = GRAPH_TOP_MARGIN + box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2;
				textBaseline = shaftCenterY + arrowFm.getAscent() / 2 - Math.max(1, arrow_line_thickness) / 4;
				textX = GRAPH_LEFT_MARGIN + box_right + gap;
			} else {
				int shaftCenterY = GRAPH_TOP_MARGIN + box_top + withZoom(OPERATOR_BOX_HEIGHT) / 2;
				int shaftTopY = shaftCenterY - Math.max(1, arrow_line_thickness) / 2;
				textBaseline = shaftTopY - gap;
				textX = GRAPH_LEFT_MARGIN + box_left - arrowFm.stringWidth(arrow_text);
			}
			drawStringWithFindHighlights(g, arrow_text, textX, textBaseline, arrowTextColor);
		}
	}

	/**
	 * Active Find query for substring highlights on north/south/arrow labels.
	 * Pass null or blank to clear. Triggers a repaint.
	 */
	public void setFindHighlightQuery(String query) {
		String next = query == null ? null : query.trim();
		if (next != null && next.isEmpty()) {
			next = null;
		}
		boolean unchanged = (findHighlightQuery == null && next == null)
				|| (findHighlightQuery != null && findHighlightQuery.equals(next));
		findHighlightQuery = next;
		// Always repaint when a query is active so Linux/X11 does not keep a stale frame
		// after Find updates selection without changing the search string.
		if (!unchanged || next != null) {
			repaint();
		}
	}

	/** Clear Paint/Composite left by SVG or gradients so label fills work on Linux. */
	private void resetDiagramTextGraphicsState(Graphics2D g) {
		g.setComposite(AlphaComposite.SrcOver);
		g.setPaint(operatorLabelColor());
		g.setStroke(new BasicStroke(1f));
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
	}

	/**
	 * Draw {@code text} at ({@code textX}, {@code baseline}), painting a yellow
	 * background behind each case-insensitive occurrence of the Find query.
	 * Uses {@link TextAttribute#BACKGROUND} (more reliable than fillRect on Linux/X11
	 * after Batik SVG painting) and also fills the match bounds explicitly.
	 */
	private void drawStringWithFindHighlights(Graphics2D g, String text, int textX, int baseline, Color defaultFg) {
		if (text == null || text.isEmpty()) {
			return;
		}
		String query = findHighlightQuery;
		if (query == null || query.isEmpty()) {
			g.setPaint(defaultFg);
			g.drawString(text, textX, baseline);
			return;
		}
		Paint priorPaint = g.getPaint();
		Composite priorComposite = g.getComposite();
		try {
			g.setComposite(AlphaComposite.SrcOver);
			FontMetrics fm = g.getFontMetrics();
			String lowerText = text.toLowerCase(java.util.Locale.ROOT);
			String lowerQuery = query.toLowerCase(java.util.Locale.ROOT);
			int queryLen = lowerQuery.length();
			if (queryLen == 0) {
				g.setPaint(defaultFg);
				g.drawString(text, textX, baseline);
				return;
			}

			AttributedString attributed = new AttributedString(text);
			attributed.addAttribute(TextAttribute.FONT, g.getFont());
			attributed.addAttribute(TextAttribute.FOREGROUND, defaultFg);
			boolean anyMatch = false;
			int searchFrom = 0;
			while (searchFrom < text.length()) {
				int match = lowerText.indexOf(lowerQuery, searchFrom);
				if (match < 0) {
					break;
				}
				int end = Math.min(text.length(), match + queryLen);
				if (end > match) {
					attributed.addAttribute(TextAttribute.BACKGROUND, FIND_MATCH_BACKGROUND, match, end);
					attributed.addAttribute(TextAttribute.FOREGROUND, FIND_MATCH_FOREGROUND, match, end);
					anyMatch = true;
				}
				searchFrom = Math.max(end, match + 1);
			}

			// Explicit fill behind matches — some Linux pipelines skip TextAttribute.BACKGROUND.
			if (anyMatch) {
				int ascent = fm.getAscent();
				int descent = Math.max(1, fm.getDescent());
				searchFrom = 0;
				while (searchFrom < text.length()) {
					int match = lowerText.indexOf(lowerQuery, searchFrom);
					if (match < 0) {
						break;
					}
					int end = Math.min(text.length(), match + queryLen);
					int prefixW = match == 0 ? 0 : fm.stringWidth(text.substring(0, match));
					int hitW = fm.stringWidth(text.substring(match, end));
					g.setPaint(FIND_MATCH_BACKGROUND);
					g.fillRect(textX + prefixW, baseline - ascent, Math.max(1, hitW), ascent + descent);
					searchFrom = Math.max(end, match + 1);
				}
			}

			g.setPaint(defaultFg);
			g.drawString(attributed.getIterator(), textX, baseline);
		} finally {
			g.setComposite(priorComposite);
			g.setPaint(priorPaint);
		}
	}

	public boolean equalsIgnoreCaseOrNull(String strValue1, String strValue2) {
		boolean bolReturn = false;
		if (strValue1 == null && strValue2 == null) bolReturn = true;
		else if (strValue1 == null && strValue2 != null) bolReturn = false;
		else if (strValue1 != null && strValue2 == null) bolReturn = false;
		else if (strValue1.equalsIgnoreCase(strValue2)) bolReturn = true;
		return bolReturn;
	}
	
	// REFACTORED
	public void drawOperations(Graphics gSimple, int intIDExplainPlan) {
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		String strSQL;
		JsonArray jsnRows;
		JsonObject jsnRow;
		Graphics2D g = (Graphics2D) gSimple;
		this.planLayoutOrientation = preferredPlanLayout;

		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		synchronized (warningChipHits) {
			warningChipHits.clear();
		}
		neverExecutedOperatorIds = loadNeverExecutedOperatorIds(intIDExplainPlan);
		
		// set dimensions
		strSQL = "select\n";
		strSQL += "max(row_boundary_bottom) as row_boundary_bottom\n";
		strSQL += ", max(column_boundary_right) as column_boundary_right\n";
		strSQL += "from explain_plan_operator_annotations\n";
		strSQL += "where id_explain_plan = " + idExplainPlan;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		boolean hasLayoutBounds = false;
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				// max() returns a row of nulls when this plan has no generated layout yet.
				Integer rowBottom = jsnRow.getInteger("row_boundary_bottom");
				Integer columnRight = jsnRow.getInteger("column_boundary_right");
				if (rowBottom == null || columnRight == null) {
					continue;
				}
				hasLayoutBounds = true;
				setXDimension(GRAPH_LEFT_MARGIN + columnRight.intValue() + GRAPH_RIGHT_MARGIN);
				setYDimension(GRAPH_TOP_MARGIN + rowBottom.intValue() + GRAPH_BOTTOM_MARGIN);
			}
		}
		if (!hasLayoutBounds) {
			return;
		}

		// draw and fill boxes w/worker info
		strSQL = "select\n" + 
				"EPOA.id_explain_plan_property\n" + 
				", EPOA.box_left\n" + 
				", EPOA.box_right\n" + 
				", EPOA.box_top\n" + 
				", EPOA.box_bottom\n" + 
				//", EPOA.parallel_leader_actual_startup_time_ms as start_ms\n" +
				", EPOA.min_actual_startup_time_ms as start_ms\n" + // use earliest start between PL and workers
				//", EPOA.parallel_leader_actual_total_time_ms - EPOA.parallel_leader_actual_startup_time_ms as duration_ms\n" +
				", EPOA.max_actual_total_time_ms - EPOA.min_actual_startup_time_ms as duration_ms\n" + // use latest end between PL and workers
				", EPOA.startup_cost * 1.0 as startup_cost\n" +
				", EPOA.total_cost * 1.0 - EPOA.startup_cost * 1.0 as cost_differential\n" +
				", case when count(EPOW.id_explain_plan_property) = 0 then 0 else 1 end as has_workers\n" + 
				", case when count(EPOSW.id_explain_plan_property) = 0 then 0 else 1 end as workers_expanded\n" + 
				"from explain_plan_operator_annotations as EPOA\n" + 
				"left outer join explain_plan_operator_workers as EPOW on EPOA.id_explain_plan = EPOW.id_explain_plan\n" + 
				"  and EPOA.id_explain_plan_property = EPOW.id_explain_plan_property\n" + 
				"left outer join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"  and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"where EPOA.id_explain_plan = " + idExplainPlan + "\n" + 
				"group by EPOA.id_explain_plan_property\n" + 
				";";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				int id_explain_plan_property = jsnRow.getInteger("id_explain_plan_property");
				int box_left = jsnRow.getInteger("box_left");
				int box_right = jsnRow.getInteger("box_right");
				int box_top = jsnRow.getInteger("box_top");
				int box_bottom = jsnRow.getInteger("box_bottom");
				//Double startMs = jsnRow.getDouble("actual_startup_time_ms");
				Double startMs = (Double) jsnRow.get("start_ms");
				//Double durationMs = jsnRow.getDouble("exclusive_time_ms");
				Double durationMs = (Double) jsnRow.get("duration_ms");
				//boolean has_workers = (jsnRow.get("has_workers") != null);
				Double startupCost = (Double) jsnRow.get("startup_cost");
				Double costDifferential = (Double) jsnRow.get("cost_differential");
				boolean has_workers = (jsnRow.getInteger("has_workers") == 1);
				boolean workers_expanded = (jsnRow.getInteger("workers_expanded") == 1);
				Composite priorMute = beginNeverExecutedMute(g, isNeverExecutedOperator(id_explain_plan_property));
				try {
					drawOperatorBox(g, id_explain_plan_property, box_left, box_right, box_top, box_bottom, has_workers, workers_expanded, getSliderType()
						, getPlanTimeSliderValueMs(), startMs, durationMs, getPlanCostSlider(), startupCost, costDifferential);
				} finally {
					endNeverExecutedMute(g, priorMute);
				}
			}
		}
		
		// draw icons
		// the equalsIgnoreCaseOrNull and order by clause weirdness is to help speed up drawing svg operator icons
		// generating the svg images takes a while, so use each one as many times as possible before generating the next one
		strSQL = "select\n";
		strSQL += "EPOA.id_explain_plan_property\n";
		strSQL += ", EPOA.box_left\n";
		strSQL += ", EPOA.box_right\n";
		strSQL += ", EPOA.box_top\n";
		strSQL += ", EPOA.box_bottom\n";
		strSQL += ", EPOA.node_type\n";
		strSQL += ", EPOA.join_type\n";
		strSQL += ", EPOA.operation\n";
		strSQL += ", EPOA.strategy\n";
		strSQL += ", EPOA.command\n";
		strSQL += "from explain_plan_operator_annotations as EPOA\n";
		strSQL += "where EPOA.id_explain_plan = " + idExplainPlan + "\n";
		strSQL += "order by EPOA.node_type, EPOA.join_type, EPOA.operation, EPOA.strategy, EPOA.command\n";

		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			boolean previousIconTypeIdentical;
			String previous_node_type = null;
			String previous_join_type = null;
			String previous_operation = null;
			String previous_strategy = null;
			String previous_command = null;
			BufferedImage objImage = null;
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				int id_explain_plan_property = jsnRow.getInteger("id_explain_plan_property");
				int box_left = jsnRow.getInteger("box_left");
				int box_right = jsnRow.getInteger("box_right");
				int box_top = jsnRow.getInteger("box_top");
				int box_bottom = jsnRow.getInteger("box_bottom");
				String node_type = jsnRow.getString("node_type");
				String join_type = jsnRow.getString("join_type");
				String operation = jsnRow.getString("operation");
				String strategy = jsnRow.getString("strategy");
				String command = jsnRow.getString("command");
				if (equalsIgnoreCaseOrNull(node_type, previous_node_type) == true
						&& equalsIgnoreCaseOrNull(join_type, previous_join_type) == true
						&& equalsIgnoreCaseOrNull(operation, previous_operation) == true
						&& equalsIgnoreCaseOrNull(strategy, previous_strategy) == true
						&& equalsIgnoreCaseOrNull(command, previous_command) == true
						) {
					previousIconTypeIdentical = true;
				} else {
					previousIconTypeIdentical = false;
				}
				Composite priorMute = beginNeverExecutedMute(g, isNeverExecutedOperator(id_explain_plan_property));
				try {
					objImage = drawOperatorIcon(g, box_left, box_right, box_top, box_bottom, node_type, join_type
							, operation, strategy, command, previousIconTypeIdentical, objImage);
				} finally {
					endNeverExecutedMute(g, priorMute);
				}
				previous_node_type = node_type; 
				previous_join_type = join_type;
				previous_operation = operation;
				previous_strategy = strategy;
				previous_command = command;
			}
		}

		// worker toggles after icons so the caret control is not obscured
		strSQL = "select\n" +
				"EPOA.id_explain_plan_property\n" +
				", EPOA.box_right\n" +
				", EPOA.box_top\n" +
				", case when count(EPOSW.id_explain_plan_property) = 0 then 0 else 1 end as workers_expanded\n" +
				"from explain_plan_operator_annotations as EPOA\n" +
				"inner join explain_plan_operator_workers as EPOW on EPOA.id_explain_plan = EPOW.id_explain_plan\n" +
				"  and EPOA.id_explain_plan_property = EPOW.id_explain_plan_property\n" +
				"left outer join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" +
				"  and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" +
				"where EPOA.id_explain_plan = " + idExplainPlan + "\n" +
				"group by EPOA.id_explain_plan_property\n" +
				";";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				drawWorkerToggleControl(g, jsnRow.getInteger("id_explain_plan_property"), jsnRow.getInteger("box_right"), jsnRow.getInteger("box_top"), jsnRow.getInteger("workers_expanded") == 1);
			}
		}

		// Arrows under operator labels so shafts do not obscure north/south text.
		drawAllArrows(g, idExplainPlan, bolShowSQL);

		// draw north and south text
		// Batik SVG / prior drawing can leave a non-Color Paint or odd Composite on
		// Linux; reset so Find substring backgrounds actually show.
		resetDiagramTextGraphicsState(g);
		strSQL = "select\n";
		strSQL += "id_explain_plan_property\n";
		strSQL += ", box_left + (box_right - box_left) / 2 as x_center\n";
		strSQL += ", box_top as north_y_baseline\n";
		strSQL += ", north_1_text\n";
		strSQL += ", north_1_fontmetrics_width\n";
		strSQL += ", north_1_fontmetrics_height\n";
		strSQL += ", north_1_highlight_1\n";
		strSQL += ", north_1_highlight_2\n";
		strSQL += ", warning_tags\n";
		strSQL += ", coalesce(warning_tags_fontmetrics_width, 0) as warning_tags_fontmetrics_width\n";
		strSQL += ", coalesce(warning_tags_fontmetrics_height, 0) as warning_tags_fontmetrics_height\n";
		strSQL += ", cost_percentage_string\n";
		strSQL += ", exclusive_time_percentage_string\n";
		strSQL += ", actual_rows\n";
		strSQL += ", plan_rows\n";
		strSQL += ", total_actual_rows\n";
		strSQL += ", actual_data_size_bytes\n";
		strSQL += ", estimated_data_size_bytes\n";
		strSQL += ", total_rows_removed_by_filter\n";
		strSQL += ", total_rows_removed_by_join_filter\n";
		strSQL += ", total_rows_removed_by_index_recheck\n";
		strSQL += ", rows_removed_by_filter\n";
		strSQL += ", rows_removed_by_join_filter\n";
		strSQL += ", heap_fetches\n";
		strSQL += ", (select outside_box_top_margin from config) as outside_box_top_margin\n";
		strSQL += ", box_bottom as south_y_baseline\n";
		strSQL += ", south_1_text\n";
		strSQL += ", south_1_fontmetrics_width\n";
		strSQL += ", south_1_fontmetrics_height\n";
		strSQL += ", south_2_text\n";
		strSQL += ", south_2_fontmetrics_width\n";
		strSQL += ", south_2_fontmetrics_height\n";
		strSQL += ", south_3_text\n";
		strSQL += ", south_3_fontmetrics_width\n";
		strSQL += ", south_3_fontmetrics_height\n";
		strSQL += ", south_4_text\n";
		strSQL += ", south_4_fontmetrics_width\n";
		strSQL += ", south_4_fontmetrics_height\n";
		strSQL += ", south_5_text\n";
		strSQL += ", south_5_fontmetrics_width\n";
		strSQL += ", south_5_fontmetrics_height\n";
		strSQL += "from explain_plan_operator_annotations\n";
		strSQL += "where id_explain_plan = " + idExplainPlan;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				int id_explain_plan_property = jsnRow.getInteger("id_explain_plan_property");
				int x_center = jsnRow.getInteger("x_center");
				int north_y_baseline = jsnRow.getInteger("north_y_baseline");
				String north_1_text = jsnRow.getString("north_1_text");
				int north_1_fontmetrics_width = jsnRow.getInteger("north_1_fontmetrics_width");
				int north_1_fontmetrics_height = jsnRow.getInteger("north_1_fontmetrics_height");
				boolean north_1_highlight_1 = (jsnRow.getInteger("north_1_highlight_1") == 1);
				boolean north_1_highlight_2 = (jsnRow.getInteger("north_1_highlight_2") == 1);
				String warning_tags = jsnRow.getString("warning_tags");
				int warning_tags_fontmetrics_width = jsnRow.getInteger("warning_tags_fontmetrics_width") == null
						? 0 : jsnRow.getInteger("warning_tags_fontmetrics_width");
				int warning_tags_fontmetrics_height = jsnRow.getInteger("warning_tags_fontmetrics_height") == null
						? 0 : jsnRow.getInteger("warning_tags_fontmetrics_height");
				int outside_box_top_margin = jsnRow.getInteger("outside_box_top_margin");
				int south_y_baseline = jsnRow.getInteger("south_y_baseline");
				String south_1_text = jsnRow.getString("south_1_text");
				int south_1_fontmetrics_width = jsnRow.getInteger("south_1_fontmetrics_width");
				int south_1_fontmetrics_height = jsnRow.getInteger("south_1_fontmetrics_height");
				String south_2_text = jsnRow.getString("south_2_text");
				int south_2_fontmetrics_width = jsnRow.getInteger("south_2_fontmetrics_width");
				int south_2_fontmetrics_height = jsnRow.getInteger("south_2_fontmetrics_height");
				String south_3_text = jsnRow.getString("south_3_text");
				int south_3_fontmetrics_width = jsnRow.getInteger("south_3_fontmetrics_width");
				int south_3_fontmetrics_height = jsnRow.getInteger("south_3_fontmetrics_height");
				String south_4_text = jsnRow.getString("south_4_text");
				int south_4_fontmetrics_width = jsnRow.getInteger("south_4_fontmetrics_width");
				int south_4_fontmetrics_height = jsnRow.getInteger("south_4_fontmetrics_height");
				String south_5_text = jsnRow.getString("south_5_text");
				int south_5_fontmetrics_width = jsnRow.getInteger("south_5_fontmetrics_width");
				int south_5_fontmetrics_height = jsnRow.getInteger("south_5_fontmetrics_height");
				boolean neverExecuted = isNeverExecutedOperator(id_explain_plan_property);
				Composite priorMute = beginNeverExecutedMute(g, neverExecuted);
				try {
					if (!neverExecuted) {
						drawWarningTags(g, x_center, north_y_baseline, north_1_fontmetrics_height,
								outside_box_top_margin, warning_tags, warning_tags_fontmetrics_width,
								warning_tags_fontmetrics_height, jsnRow);
					}
					drawNorthText(g, x_center, north_y_baseline, north_1_text, north_1_fontmetrics_width
							, north_1_fontmetrics_height, outside_box_top_margin
							, neverExecuted ? false : north_1_highlight_1
							, neverExecuted ? false : north_1_highlight_2
							);
					drawSouthText(g, id_explain_plan_property, x_center, south_y_baseline
							, south_1_text, south_1_fontmetrics_width, south_1_fontmetrics_height
							, south_2_text, south_2_fontmetrics_width, south_2_fontmetrics_height
							, south_3_text, south_3_fontmetrics_width, south_3_fontmetrics_height
							, south_4_text, south_4_fontmetrics_width, south_4_fontmetrics_height
							, south_5_text, south_5_fontmetrics_width, south_5_fontmetrics_height
					);
				} finally {
					endNeverExecutedMute(g, priorMute);
				}
			}
		}

		// retrieve worker text
		// retrieve parallel leader text
		// and worker text
		strSQL = "\n" + 
				"with cteEPWorkerInfo as (\n" + 
				"  select \n" + 
				"  id_explain_plan\n" + 
				"  , show_worker_info\n" + 
				"  , show_worker_actual_data_size\n" + 
				"  , show_worker_actual_rows\n" + 
				"  , show_worker_difference_time\n" +
				"  , show_worker_disk\n" + 
				"  , show_worker_disk_plus_ram\n" +
				"  , show_worker_exclusive_time\n" +
				"  , show_worker_ram\n" + 
				"  from explain_plan_generated_values\n" + 
				")\n" + 
				", cteParallelLeaders as (\n" + 
				"  select\n" + 
				"    EPOA.id_explain_plan\n" + 
				"    , EPOA.id_explain_plan_property\n" + 
				"    , CTEW.show_worker_info\n" +
				"    , EPOA.box_top\n" + 
				"    , EPOA.box_left\n" + 
				"    , case when CTEW.show_worker_info = 1 then EPOA.parallel_leader_title_label_string end as parallel_leader_title_label_string\n" + 
				"    , case when CTEW.show_worker_actual_data_size = 1 then EPOA.parallel_leader_actual_data_size_label_string end as parallel_leader_actual_data_size_label_string\n" + 
				"    , case when CTEW.show_worker_actual_rows = 1 then EPOA.parallel_leader_actual_rows_label_string end as parallel_leader_actual_rows_label_string\n" + 
				"    , case when CTEW.show_worker_difference_time = 1 then EPOA.parallel_leader_difference_time_label_string end as parallel_leader_difference_time_label_string\n" + 
				//"    , case when CTEW.show_worker_disk = 1 then EPOA.parallel_leader_disk_label_string end as parallel_leader_disk_label_string\n" + 
				//"    , case when CTEW.show_worker_disk_plus_ram = 1 then EPOA.parallel_leader_disk_plus_ram_label_string end as parallel_leader_disk_plus_ram_label_string\n" + 
				"    , case when CTEW.show_worker_exclusive_time = 1 then EPOA.parallel_leader_exclusive_time_label_string end as parallel_leader_exclusive_time_label_string\n" + 
				//"    , case when CTEW.show_worker_ram = 1 then EPOA.parallel_leader_ram_label_string end as parallel_leader_ram_label_string\n" + 
				"    , EPOA.parallel_leader_actual_data_size_label_fontmetrics_height\n" + 
				"    , EPOA.parallel_leader_actual_data_size_label_fontmetrics_width\n" + 
				"    , EPOA.parallel_leader_actual_rows_label_fontmetrics_height\n" + 
				"    , EPOA.parallel_leader_actual_rows_label_fontmetrics_width\n" + 
				"    , EPOA.parallel_leader_difference_time_label_fontmetrics_height\n" + 
				"    , EPOA.parallel_leader_difference_time_label_fontmetrics_width\n" + 
				//"    , EPOA.parallel_leader_disk_label_fontmetrics_height\n" + 
				//"    , EPOA.parallel_leader_disk_label_fontmetrics_width\n" + 
				//"    , EPOA.parallel_leader_disk_plus_ram_label_fontmetrics_height\n" + 
				//"    , EPOA.parallel_leader_disk_plus_ram_label_fontmetrics_width\n" + 
				"    , EPOA.parallel_leader_exclusive_time_label_fontmetrics_height\n" + 
				"    , EPOA.parallel_leader_exclusive_time_label_fontmetrics_width\n" + 
				//"    , EPOA.parallel_leader_ram_label_fontmetrics_height\n" + 
				//"    , EPOA.parallel_leader_ram_label_fontmetrics_width\n" + 
				"    , EPOA.parallel_leader_title_label_fontmetrics_height\n" + 
				"    , EPOA.parallel_leader_title_label_fontmetrics_width\n" + 
				"    , EPOA.parallel_leader_difference_time_highlight\n" + 
				"    , EPOA.parallel_leader_actual_data_size_highlight\n" + 
				"    , EPOA.parallel_leader_actual_rows_highlight\n" + 
				//"    , EPOA.parallel_leader_disk_highlight\n" + 
				//"    , EPOA.parallel_leader_disk_plus_ram_highlight\n" + 
				"    , EPOA.parallel_leader_exclusive_time_highlight\n" + 
				//"    , EPOA.parallel_leader_ram_highlight\n" + 
				// retrieve margins
				"    , (select inside_box_left_margin from config) as inside_box_left_margin\n" +
				"    , (select inside_box_top_margin from config) as inside_box_top_margin\n" +
				"  from explain_plan_operator_annotations as EPOA\n" + 
				"  inner join cteEPWorkerInfo as CTEW on EPOA.id_explain_plan = CTEW.id_explain_plan\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOA.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOA.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				")\n" + 
				", cteWorkers as (\n" + 
				"  select\n" + 
				"    EPOA.id_explain_plan\n" + 
				"    , EPOA.id_explain_plan_property\n" + 
				"    --, EPOW.worker_number\n" + 
				"    , 0 as row_number\n" + 
				"    , CTEW.show_worker_info\n" +
				"    , EPOA.box_top\n" + 
				"    , EPOA.box_left\n" + 
				"    , case when CTEW.show_worker_info = 1 then EPOW.worker_title_label_string end as worker_title_label_string\n" + 
				"    , case when CTEW.show_worker_actual_data_size = 1 then EPOW.actual_data_size_label_string end as actual_data_size_label_string\n" + 
				"    , case when CTEW.show_worker_actual_rows = 1 then EPOW.actual_rows_label_string end as actual_rows_label_string\n" + 
				"    , case when CTEW.show_worker_difference_time = 1 then EPOW.difference_time_label_string end as difference_time_label_string\n" + 
				//"    , case when CTEW.show_worker_disk = 1 then EPOW.disk_label_string end as disk_label_string\n" + 
				//"    , case when CTEW.show_worker_disk_plus_ram = 1 then EPOW.disk_plus_ram_label_string end as disk_plus_ram_label_string\n" + 
				"    , case when CTEW.show_worker_exclusive_time = 1 then EPOW.exclusive_time_label_string end as exclusive_time_label_string\n" + 
				//"    , case when CTEW.show_worker_ram = 1 then EPOW.ram_label_string end as ram_label_string\n" + 
				"    , EPOW.actual_data_size_label_fontmetrics_height\n" + 
				"    , EPOW.actual_data_size_label_fontmetrics_width\n" + 
				"    , EPOW.actual_rows_label_fontmetrics_height\n" + 
				"    , EPOW.actual_rows_label_fontmetrics_width\n" + 
				"    , EPOW.difference_time_label_fontmetrics_height\n" + 
				"    , EPOW.difference_time_label_fontmetrics_width\n" + 
				//"    , EPOW.disk_label_fontmetrics_height\n" + 
				//"    , EPOW.disk_label_fontmetrics_width\n" + 
				//"    , EPOW.disk_plus_ram_label_fontmetrics_height\n" + 
				//"    , EPOW.disk_plus_ram_label_fontmetrics_width\n" + 
				"    , EPOW.exclusive_time_label_fontmetrics_height\n" + 
				"    , EPOW.exclusive_time_label_fontmetrics_width\n" + 
				//"    , EPOW.ram_label_fontmetrics_height\n" + 
				//"    , EPOW.ram_label_fontmetrics_width\n" + 
				"    , EPOW.worker_title_label_fontmetrics_height\n" + 
				"    , EPOW.worker_title_label_fontmetrics_width\n" + 
				"    , EPOW.actual_data_size_highlight_1\n" + 
				"    , EPOW.actual_rows_highlight_1\n" + 
				"    , EPOW.difference_time_highlight_1\n" + 
				//"    , EPOW.disk_highlight_1\n" + 
				//"    , EPOW.disk_plus_ram_highlight_1\n" + 
				"    , EPOW.exclusive_time_highlight_1\n" + 
				//"    , EPOW.ram_highlight_1\n" + 
				// retrieve margins
				"    , (select inside_box_left_margin from config) as inside_box_left_margin\n" +
				"    , (select inside_box_top_margin from config) as inside_box_top_margin\n" +
				"  from explain_plan_operator_workers as EPOW\n" + 
				"  inner join explain_plan_operator_annotations as EPOA on EPOW.id_explain_plan = EPOA.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOA.id_explain_plan_property\n" + 
				"  inner join explain_plan_operator_show_workers as EPOSW on EPOW.id_explain_plan = EPOSW.id_explain_plan\n" + 
				"    and EPOW.id_explain_plan_property = EPOSW.id_explain_plan_property\n" + 
				"  inner join cteEPWorkerInfo as CTEW on EPOW.id_explain_plan = CTEW.id_explain_plan\n" + 
				"    and CTEW.show_worker_info = 1\n" + 
				")\n" + 
				"select\n" + 
				"id_explain_plan\n" + 
				", id_explain_plan_property\n" + 
				"--, worker_number + 1 as worker_number\n" + 
				", row_number() over (partition by id_explain_plan_property) as worker_row_number\n" + 
				", show_worker_info\n" +
				", box_top\n" + 
				", box_left\n" + 
				", worker_title_label_string\n" + 
				", actual_data_size_label_string\n" + 
				", actual_rows_label_string\n" + 
				", difference_time_label_string\n" + 
				//", disk_label_string\n" + 
				//", disk_plus_ram_label_string\n" + 
				", exclusive_time_label_string\n" + 
				//", ram_label_string\n" + 
				", actual_data_size_label_fontmetrics_height\n" + 
				", actual_data_size_label_fontmetrics_width\n" + 
				", actual_rows_label_fontmetrics_height\n" + 
				", actual_rows_label_fontmetrics_width\n" + 
				", difference_time_label_fontmetrics_height\n" + 
				", difference_time_label_fontmetrics_width\n" + 
				//", disk_label_fontmetrics_height\n" + 
				//", disk_label_fontmetrics_width\n" + 
				//", disk_plus_ram_label_fontmetrics_height\n" + 
				//", disk_plus_ram_label_fontmetrics_width\n" + 
				", exclusive_time_label_fontmetrics_height\n" + 
				", exclusive_time_label_fontmetrics_width\n" + 
				//", ram_label_fontmetrics_height\n" + 
				//", ram_label_fontmetrics_width\n" + 
				", worker_title_label_fontmetrics_height\n" + 
				", worker_title_label_fontmetrics_width\n" + 
				", actual_data_size_highlight_1\n" + 
				", actual_rows_highlight_1\n" + 
				", difference_time_highlight_1\n" + 
				//", disk_highlight_1\n" + 
				//", disk_plus_ram_highlight_1\n" + 
				", exclusive_time_highlight_1\n" + 
				//", ram_highlight_1\n" + 
				", inside_box_left_margin\n" + 
				", inside_box_top_margin\n" + 
				"from cteWorkers\n" + 
				"where id_explain_plan = " + idExplainPlan + " -- id_explain_plan\n" + 
				"and show_worker_info > 0\n" +
				"UNION\n" + 
				"select\n" + 
				"id_explain_plan\n" + 
				", id_explain_plan_property\n" + 
				"--, 0 as worker_number\n" + 
				", 0\n" + 
				", show_worker_info\n" +
				", box_top\n" + 
				", box_left\n" + 
				", parallel_leader_title_label_string\n" + 
				", parallel_leader_actual_data_size_label_string\n" + 
				", parallel_leader_actual_rows_label_string\n" + 
				", parallel_leader_difference_time_label_string\n" +
				//", parallel_leader_disk_label_string\n" + 
				//", parallel_leader_disk_plus_ram_label_string\n" + 
				", parallel_leader_exclusive_time_label_string\n" + 
				//", parallel_leader_ram_label_string\n" + 
				", parallel_leader_actual_data_size_label_fontmetrics_height\n" + 
				", parallel_leader_actual_data_size_label_fontmetrics_width\n" + 
				", parallel_leader_actual_rows_label_fontmetrics_height\n" + 
				", parallel_leader_actual_rows_label_fontmetrics_width\n" + 
				", parallel_leader_difference_time_label_fontmetrics_height\n" + 
				", parallel_leader_difference_time_label_fontmetrics_width\n" + 
				//", parallel_leader_disk_label_fontmetrics_height\n" + 
				//", parallel_leader_disk_label_fontmetrics_width\n" + 
				//", parallel_leader_disk_plus_ram_label_fontmetrics_height\n" + 
				//", parallel_leader_disk_plus_ram_label_fontmetrics_width\n" + 
				", parallel_leader_exclusive_time_label_fontmetrics_height\n" + 
				", parallel_leader_exclusive_time_label_fontmetrics_width\n" + 
				//", parallel_leader_ram_label_fontmetrics_height\n" + 
				//", parallel_leader_ram_label_fontmetrics_width\n" + 
				", parallel_leader_title_label_fontmetrics_height\n" + 
				", parallel_leader_title_label_fontmetrics_width\n" + 
				", parallel_leader_actual_data_size_highlight\n" + 
				", parallel_leader_actual_rows_highlight\n" + 
				", parallel_leader_difference_time_highlight\n" + 
				//", parallel_leader_disk_highlight\n" + 
				//", parallel_leader_disk_plus_ram_highlight\n" + 
				", parallel_leader_exclusive_time_highlight\n" + 
				//", parallel_leader_ram_highlight\n" + 
				", inside_box_left_margin\n" + 
				", inside_box_top_margin\n" + 
				"from cteParallelLeaders\n" + 
				"where id_explain_plan = " + idExplainPlan + " -- id_explain_plan\n" +
				"and show_worker_info > 0\n" +
				"order by 1, 2, 3\n" + 
				";\n" + 
				"";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		//System.out.println(strSQL); // show no matter what
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				int id_explain_plan_property = jsnRow.getInteger("id_explain_plan_property");
				if (bolShowProperties == true) { System.out.println("id_explain_plan_property: " + id_explain_plan_property); }
				int box_left = jsnRow.getInteger("box_left");
				int box_top = jsnRow.getInteger("box_top");
				//int worker_number = jsnRow.getInteger("worker_number");
				int worker_row_number = jsnRow.getInteger("worker_row_number");
				//int worker_number = intRow;
				String actual_data_size_label_string = jsnRow.getString("actual_data_size_label_string");
				String actual_rows_label_string = jsnRow.getString("actual_rows_label_string");
				String difference_time_label_string = jsnRow.getString("difference_time_label_string");
				//String exclusive_time_label_string = jsnRow.getString("exclusive_time_label_string");
				String exclusive_time_label_string = null;

				String worker_title_label_string = jsnRow.getString("worker_title_label_string");
				int actual_data_size_label_fontmetrics_height = jsnRow.getInteger("actual_data_size_label_fontmetrics_height");
				int actual_data_size_label_fontmetrics_width = jsnRow.getInteger("actual_data_size_label_fontmetrics_width");
				int actual_rows_label_fontmetrics_height = jsnRow.getInteger("actual_rows_label_fontmetrics_height");
				int actual_rows_label_fontmetrics_width = jsnRow.getInteger("actual_rows_label_fontmetrics_width");
				int difference_time_label_fontmetrics_height = jsnRow.getInteger("difference_time_label_fontmetrics_height");
				int difference_time_label_fontmetrics_width = jsnRow.getInteger("difference_time_label_fontmetrics_width");
				int exclusive_time_label_fontmetrics_height = jsnRow.getInteger("exclusive_time_label_fontmetrics_height");
				int exclusive_time_label_fontmetrics_width = jsnRow.getInteger("exclusive_time_label_fontmetrics_width");

				int worker_title_label_fontmetrics_height = jsnRow.getInteger("worker_title_label_fontmetrics_height");
				int worker_title_label_fontmetrics_width = jsnRow.getInteger("worker_title_label_fontmetrics_width");
				boolean actual_data_size_highlight_1 = (jsnRow.getInteger("actual_data_size_highlight_1") == 1);
				boolean actual_rows_highlight_1 = (jsnRow.getInteger("actual_rows_highlight_1") == 1);
				boolean difference_time_highlight_1 = (jsnRow.getInteger("difference_time_highlight_1") == 1);
				boolean exclusive_time_highlight_1 = (jsnRow.getInteger("exclusive_time_highlight_1") == 1);

				int inside_box_left_margin = jsnRow.getInteger("inside_box_left_margin");
				int inside_box_top_margin = jsnRow.getInteger("inside_box_top_margin");
				drawWorkerText(g, id_explain_plan_property, box_left, box_top, worker_row_number
						, inside_box_left_margin, inside_box_top_margin
						, worker_title_label_string, worker_title_label_fontmetrics_height, worker_title_label_fontmetrics_width
						, actual_data_size_label_string, actual_data_size_label_fontmetrics_height, actual_data_size_label_fontmetrics_width, actual_data_size_highlight_1
						, actual_rows_label_string, actual_rows_label_fontmetrics_height, actual_rows_label_fontmetrics_width, actual_rows_highlight_1
						, difference_time_label_string, difference_time_label_fontmetrics_height, difference_time_label_fontmetrics_width, difference_time_highlight_1
						, exclusive_time_label_string, exclusive_time_label_fontmetrics_height, exclusive_time_label_fontmetrics_width, exclusive_time_highlight_1
				);
			}
		}

		// Arrow mass/rows labels after operator text (shafts were drawn earlier).
		resetDiagramTextGraphicsState(g);
		drawAllArrowLabels(g, idExplainPlan, bolShowSQL);

		registerOperatorHitRegions();
		drawSelectedOperatorOutline(g);
	}

	/** Draw connector shafts (no labels) for every child→parent edge. */
	private void drawAllArrows(Graphics2D g, int idExplainPlan, boolean bolShowSQL) {
		drawAllArrows(g, idExplainPlan, bolShowSQL, true, false);
	}

	/** Draw arrow mass/rows labels after operator text so shafts stay underneath. */
	private void drawAllArrowLabels(Graphics2D g, int idExplainPlan, boolean bolShowSQL) {
		drawAllArrows(g, idExplainPlan, bolShowSQL, false, true);
	}

	private void drawAllArrows(Graphics2D g, int idExplainPlan, boolean bolShowSQL,
			boolean drawShaft, boolean drawLabel) {
		String strSQL = "select\n"
				+ "EPOA.id_explain_plan_property\n"
				+ ", EPOA.box_left\n"
				+ ", EPOA.box_right\n"
				+ ", EPOA.box_top\n"
				+ ", EPOA.box_bottom\n"
				+ ", EPOA.arrow_line_thickness\n"
				+ ", EPOA.arrow_text\n"
				+ ", EPOA.arrow_text_fontmetrics_width\n"
				+ ", EPOA.arrow_text_fontmetrics_height\n"
				+ ", EPOA.total_actual_rows_is_exact\n"
				+ ", EPOA.total_actual_mass_is_exact\n"
				+ ", EPOA.column_boundary_left\n"
				+ ", EPOA.column_boundary_right\n"
				+ ", EPOA.row_boundary_top\n"
				+ ", EPOA.plan_width\n"
				+ ", PREVIOUS_EPOA.box_left as previous_box_left\n"
				+ ", PREVIOUS_EPOA.box_right as previous_box_right\n"
				+ ", PREVIOUS_EPOA.box_top as previous_box_top\n"
				+ ", PREVIOUS_EPOA.box_bottom as previous_box_bottom\n"
				+ ", PREVIOUS_EPOA.column_boundary_right as previous_column_boundary_right\n"
				+ ", PREVIOUS_EPOA.row_boundary_bottom as previous_row_boundary_bottom\n"
				+ ", (select arrow_text_bottom_margin from config) as arrow_text_bottom_margin\n"
				+ "from explain_plan_operator_annotations as EPOA\n"
				+ "inner join explain_plan_operator_annotations as PREVIOUS_EPOA on EPOA.id_explain_plan = PREVIOUS_EPOA.id_explain_plan\n"
				+ "and EPOA.parent_id_explain_plan_property = PREVIOUS_EPOA.id_explain_plan_property\n"
				+ "where EPOA.id_explain_plan = " + idExplainPlan;
		if (bolShowSQL) {
			System.out.println(strSQL);
		}
		JsonArray jsnRows = Database.rows(strSQL);
		if (jsnRows == null) {
			return;
		}
		for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
			JsonObject jsnRow = (JsonObject) jsnRows.get(intRow);
			int id_explain_plan_property = jsnRow.getInteger("id_explain_plan_property");
			int box_left = jsnRow.getInteger("box_left");
			int box_right = jsnRow.getInteger("box_right");
			int box_top = jsnRow.getInteger("box_top");
			int box_bottom = jsnRow.getInteger("box_bottom");
			int arrow_line_thickness = jsnRow.getInteger("arrow_line_thickness");
			String arrow_text = jsnRow.getString("arrow_text");
			int arrow_text_fontmetrics_width = jsnRow.getInteger("arrow_text_fontmetrics_width");
			boolean total_actual_rows_is_exact = jsnRow.get("total_actual_rows_is_exact") != null
					&& jsnRow.getInteger("total_actual_rows_is_exact") != 0;
			boolean total_actual_mass_is_exact = jsnRow.get("total_actual_mass_is_exact") != null
					&& jsnRow.getInteger("total_actual_mass_is_exact") != 0;
			boolean plan_width_is_zero = jsnRow.get("plan_width") != null
					&& jsnRow.getInteger("plan_width") == 0;
			int arrow_text_fontmetrics_height = jsnRow.getInteger("arrow_text_fontmetrics_height");
			int arrow_text_bottom_margin = jsnRow.getInteger("arrow_text_bottom_margin");
			int column_boundary_left = jsnRow.getInteger("column_boundary_left");
			int column_boundary_right = jsnRow.getInteger("column_boundary_right");
			int row_boundary_top = jsnRow.getInteger("row_boundary_top");
			int previous_column_boundary_right = jsnRow.getInteger("previous_column_boundary_right");
			int previous_box_left = jsnRow.getInteger("previous_box_left");
			int previous_box_right = jsnRow.getInteger("previous_box_right");
			int previous_box_top = jsnRow.getInteger("previous_box_top");
			int previous_box_bottom = jsnRow.getInteger("previous_box_bottom");
			int previous_row_boundary_bottom = jsnRow.getInteger("previous_row_boundary_bottom");

			boolean neverExecuted = isNeverExecutedOperator(id_explain_plan_property);
			if (neverExecuted) {
				arrow_line_thickness = Math.min(arrow_line_thickness, Math.max(1, withZoom(2)));
				arrow_text = "Never executed";
			}
			resetDiagramTextGraphicsState(g);
			Composite priorMute = beginNeverExecutedMute(g, neverExecuted);
			try {
				drawArrowAndText(g, id_explain_plan_property, arrow_line_thickness, column_boundary_left
						, column_boundary_right, box_top, box_bottom, box_left, box_right
						, arrow_text, arrow_text_fontmetrics_width, arrow_text_fontmetrics_height, arrow_text_bottom_margin,
						total_actual_rows_is_exact, total_actual_mass_is_exact, plan_width_is_zero
						, previous_column_boundary_right, previous_box_top, previous_box_right
						, previous_box_left, previous_box_bottom, row_boundary_top, previous_row_boundary_bottom
						, drawShaft, drawLabel
				);
			} finally {
				endNeverExecutedMute(g, priorMute);
			}
		}
	}

	/** Replace icon-only hit targets with full north/south/arrow content regions. */
	private void registerOperatorHitRegions() {
		if (idExplainPlan == null) {
			return;
		}
		propertyVsShapesMap = new HashMap<>();
		String strSQL = operatorContentBoundsSql(null);
		JsonArray rows = Database.rows(strSQL);
		if (rows == null) {
			return;
		}
		FontMetrics labelFm = getFontMetrics(operatorLabelFont());
		FontMetrics arrowFm = arrowTextFontMetrics();
		float arc = withZoom(8);
		int pad = selectionOutlinePad();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			Rectangle content = computeOperatorContentBounds(row, labelFm, arrowFm);
			if (id == null || content == null) {
				continue;
			}
			Rectangle hit = new Rectangle(content.x - pad, content.y - pad,
					content.width + 2 * pad, content.height + 2 * pad);
			updateShapesMap(id, new RoundRectangle2D.Float(hit.x, hit.y, hit.width, hit.height, arc, arc));
		}
	}

	/** Outline north / operator / south / arrow (rows·mass) text for the selected operator. */
	private void drawSelectedOperatorOutline(Graphics2D g) {
		Rectangle bounds = computeSelectedOperatorContentBounds();
		if (bounds == null) {
			return;
		}
		int pad = selectionOutlinePad();
		float stroke = Math.max(2f, withZoom(2));
		// Keep stroke outside the content so labels are not covered by the border.
		float inset = stroke / 2f;
		float x = bounds.x - pad + inset;
		float y = bounds.y - pad + inset;
		float w = bounds.width + 2 * pad - stroke;
		float h = bounds.height + 2 * pad - stroke;
		float arc = withZoom(8);
		Stroke priorStroke = g.getStroke();
		Color priorColor = g.getColor();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setColor(new Color(0x25, 0x63, 0xEB));
		g.draw(new RoundRectangle2D.Float(x, y, Math.max(1f, w), Math.max(1f, h), arc, arc));
		g.setStroke(priorStroke);
		g.setColor(priorColor);
	}

	private int selectionOutlinePad() {
		return Math.max(6, withZoom(6));
	}

	private FontMetrics arrowTextFontMetrics() {
		LineThicknesses thickness = getLineThicknessBy();
		if (thickness == LineThicknesses.ACTUAL_DATA_MASS || thickness == LineThicknesses.ESTIMATED_DATA_MASS) {
			boolean actual = thickness == LineThicknesses.ACTUAL_DATA_MASS;
			return getFontMetrics(new Font(
					actual ? ACTUAL_MASS_ARROW_FONT_NAME : ESTIMATED_MASS_ARROW_FONT_NAME,
					actual ? ACTUAL_MASS_ARROW_FONT_STYLE : ESTIMATED_MASS_ARROW_FONT_STYLE,
					withZoom(actual ? ACTUAL_MASS_ARROW_FONT_SIZE : ESTIMATED_MASS_ARROW_FONT_SIZE)));
		}
		boolean actual = thickness == LineThicknesses.ACTUAL_ROWS;
		return getFontMetrics(new Font(
				actual ? ACTUAL_ROWS_ARROW_FONT_NAME : ESTIMATED_ROWS_ARROW_FONT_NAME,
				actual ? ACTUAL_ROWS_ARROW_FONT_STYLE : ESTIMATED_ROWS_ARROW_FONT_STYLE,
				withZoom(actual ? ACTUAL_ROWS_ARROW_FONT_SIZE : ESTIMATED_ROWS_ARROW_FONT_SIZE)));
	}

	/**
	 * West-of-operator labels for the ratio Line Thickness modes.
	 * Shows {@code 9:1}, {@code 1:5}, {@code 1:1}, and the same forms for mass.
	 */
	private void applyRatioArrowLabels(int intIDExplainPlan) {
		LineThicknesses thickness = getLineThicknessBy();
		boolean rowsRatio = thickness == LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO;
		boolean massRatio = thickness == LineThicknesses.ACTUAL_VS_ESTIMATED_MASS_RATIO;
		if (!rowsRatio && !massRatio) {
			return;
		}
		String actualCol = rowsRatio ? "total_actual_rows" : "actual_data_size_bytes";
		String estimatedCol = rowsRatio ? "total_estimated_rows" : "estimated_data_size_bytes";
		JsonArray rows = Database.rows("select id_explain_plan_property, " + actualCol + " as actual_value, "
				+ estimatedCol + " as estimated_value, actual_loops\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + intIDExplainPlan);
		if (rows == null || rows.isEmpty()) {
			return;
		}
		FontMetrics fm = arrowTextFontMetrics();
		int height = fm.getAscent();
		StringBuilder sql = new StringBuilder();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			if (id == null || isNeverExecuted(row.get("actual_loops"))) {
				continue;
			}
			Double actual = toDouble(row.get("actual_value"));
			Double estimated = toDouble(row.get("estimated_value"));
			if (actual == null || estimated == null) {
				continue;
			}
			String label = formatDiagramRatio(actual.doubleValue(), estimated.doubleValue());
			if (label == null) {
				continue;
			}
			sql.append("update explain_plan_operator_annotations set\n")
					.append("arrow_text = '").append(label.replace("'", "''")).append("'\n")
					.append(", arrow_text_fontmetrics_width = ").append(fm.stringWidth(label)).append("\n")
					.append(", arrow_text_fontmetrics_height = ").append(height).append("\n")
					.append("where id_explain_plan = ").append(intIDExplainPlan).append("\n")
					.append("and id_explain_plan_property = ").append(id).append(";\n");
		}
		if (sql.length() > 0) {
			Database.dml(sql.toString());
		}
	}

	private static boolean isNeverExecuted(Object actualLoops) {
		if (actualLoops == null) {
			return false;
		}
		String text = String.valueOf(actualLoops).trim();
		if (text.isEmpty()) {
			return false;
		}
		try {
			return Double.parseDouble(text) == 0.0d;
		} catch (NumberFormatException ex) {
			return false;
		}
	}

	/**
	 * Ratio line thickness grows with orders of magnitude.
	 * {@code 1:1} is thinnest; {@code 1:125} is thicker than {@code 1:10};
	 * {@code 1:2058} is thicker still. A zero on one side uses the maximum.
	 */
	static int ratioLineThickness(double actual, double estimated, int maxThickness) {
		int max = Math.max(1, maxThickness);
		if (Double.isNaN(actual) || Double.isNaN(estimated)) {
			return 1;
		}
		double hi = Math.max(Math.abs(actual), Math.abs(estimated));
		double lo = Math.min(Math.abs(actual), Math.abs(estimated));
		if (hi == 0.0d) {
			return 1;
		}
		if (lo == 0.0d) {
			return max;
		}
		double orders = Math.log10(hi / lo);
		int thickness = (int) Math.round(1.0d + orders * ((max - 1) / 4.0d));
		if (thickness < 1) {
			return 1;
		}
		if (thickness > max) {
			return max;
		}
		return thickness;
	}

	private void applyRatioLineThicknesses(int intIDExplainPlan) {
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, total_actual_rows, total_estimated_rows, "
						+ "actual_data_size_bytes, estimated_data_size_bytes\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + intIDExplainPlan);
		if (rows == null || rows.isEmpty()) {
			return;
		}
		int maxThickness = 13;
		StringBuilder sql = new StringBuilder();
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			if (id == null) {
				continue;
			}
			Double actualRows = toDouble(row.get("total_actual_rows"));
			Double estimatedRows = toDouble(row.get("total_estimated_rows"));
			Double actualMass = toDouble(row.get("actual_data_size_bytes"));
			Double estimatedMass = toDouble(row.get("estimated_data_size_bytes"));
			int rowsThickness = (actualRows == null || estimatedRows == null)
					? withZoomMinimumOne(1)
					: withZoomMinimumOne(ratioLineThickness(actualRows.doubleValue(), estimatedRows.doubleValue(), maxThickness));
			int massThickness = (actualMass == null || estimatedMass == null)
					? withZoomMinimumOne(1)
					: withZoomMinimumOne(ratioLineThickness(actualMass.doubleValue(), estimatedMass.doubleValue(), maxThickness));
			sql.append("update explain_plan_operator_annotations set\n")
					.append("actual_vs_estimated_rows_ratio_line_thickness = ").append(rowsThickness).append("\n")
					.append(", actual_vs_estimated_mass_ratio_line_thickness = ").append(massThickness).append("\n")
					.append("where id_explain_plan = ").append(intIDExplainPlan).append("\n")
					.append("and id_explain_plan_property = ").append(id).append(";\n");
		}
		if (sql.length() > 0) {
			Database.dml(sql.toString());
		}
	}

	/**
	 * Diagram ratio text: {@code N:1}, {@code 1:N}, or {@code 1:1}.
	 * Estimated zero with a positive actual side is {@code ∞}.
	 */
	static String formatDiagramRatio(double numerator, double denominator) {
		String formatted = formatCalculatedRatio(numerator, denominator);
		if ("1:1 (equal)".equals(formatted)) {
			return "1:1";
		}
		return formatted;
	}

	private String operatorContentBoundsSql(Integer operatorId) {
		String strSQL = "select id_explain_plan_property, box_left, box_right, box_top, box_bottom\n"
				+ ", north_1_text\n"
				+ ", warning_tags\n"
				+ ", coalesce(warning_tags_fontmetrics_width, 0) as warning_tags_fontmetrics_width\n"
				+ ", coalesce(warning_tags_fontmetrics_height, 0) as warning_tags_fontmetrics_height\n"
				+ ", south_1_text, south_2_text, south_3_text, south_4_text, south_5_text\n"
				+ ", arrow_text\n"
				+ ", coalesce(arrow_text_fontmetrics_width, 0) as arrow_text_fontmetrics_width\n"
				+ ", coalesce(arrow_text_fontmetrics_height, 0) as arrow_text_fontmetrics_height\n"
				+ ", coalesce(arrow_line_thickness, 1) as arrow_line_thickness\n"
				+ ", coalesce((select arrow_text_bottom_margin from config), 0) as arrow_text_bottom_margin\n"
				+ ", coalesce((select outside_box_top_margin from config), 0) as outside_box_top_margin\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + idExplainPlan + "\n";
		if (operatorId != null) {
			strSQL += "and id_explain_plan_property = " + operatorId.intValue() + "\n";
		}
		return strSQL;
	}
	
	//LineThicknesses enmLineThicknessBy = LineThicknesses.ACTUAL_ROWS;
	public LineThicknesses getLineThicknessBy() {
		return enmLineThicknessBy;
	}
	
	public void setLineThicknessBy(LineThicknesses enmLineThicknessBy) {
		this.enmLineThicknessBy = enmLineThicknessBy;
		if (!suppressDiagramOptionSave && enmLineThicknessBy != null
				&& preferredLineThicknessBy != enmLineThicknessBy) {
			preferredLineThicknessBy = enmLineThicknessBy;
			Database.saveDiagramLineThicknessBy(enmLineThicknessBy.name());
		}

		// plan graph needs to be repainted
		PlanSourcePanel objComponent = resolvePlanSourcePanel();
		if (objComponent != null) {
			objComponent.setLineThicknessByIsDirty(true);
		}
	}
	
	public Dimension getPreferredSize() {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) {
			System.out.println("Dimension(" + intXDimension + ", " + intYDimension + ")");
		}

		return new Dimension(getXDimension(), getYDimension());
	}
	
	public int getXDimension() {
		return intXDimension;
	}
	
	public void setXDimension(int intXDimension) {
		this.intXDimension = intXDimension;
	}
	
	public int getYDimension() {
		return intYDimension;
	}
	
	public void setYDimension(int intYDimension) {
		this.intYDimension = intYDimension;
	}
	
	/** Config outside_box_top_margin (default 3); used zoomed to match north/chip paint. */
	private int loadOutsideBoxTopMargin() {
		JsonObject row = Database.row("select outside_box_top_margin from config");
		if (row == null || row.get("outside_box_top_margin") == null) {
			return 3;
		}
		Integer value = row.getInteger("outside_box_top_margin");
		return value == null ? 3 : Math.max(0, value.intValue());
	}

	public int withZoom(int intValue) {
		//double fltValueZoomed = (double) intValue * (double) (intZoomPercentage / 100.0);
		//return (int) fltValueZoomed;
		return (int) ((double) intValue * (double) (getZoomPercentage() / 100.0));
	}

	/**
	 * Scale inter-operator gutters. When zoomed out (&lt;100%), compress gaps faster than
	 * boxes ({@code zoom²}) so the diagram packs denser; at/above 100% match {@link #withZoom}.
	 */
	public int withZoomSpacing(int intValue) {
		double z = getZoomPercentage() / 100.0;
		double factor = (z < 1.0) ? (z * z) : z;
		int result = (int) (intValue * factor);
		return Math.max(0, result);
	}
	
	public int withZoomMinimumOne(int intValue) {
		double fltReturnValue = ((double) intValue * (double) (getZoomPercentage() / 100.0)); 
		return (fltReturnValue < 1) ? 1 : (int) fltReturnValue;
	}
	
	public int withZoomMinimumValue(Integer intValue, int intMinimumValue) {
		if (intValue == null) {
			intValue = 0;
		}
		if (intValue < intMinimumValue) {
			intValue = intMinimumValue;
		}
		double fltReturnValue = ((double) intValue * (double) (getZoomPercentage() / 100.0)); 
		return (fltReturnValue < 1) ? 1 : (int) fltReturnValue;
	}
	
	public Integer withZoom(Integer intObjectValue) {
		//double fltValueZoomed = (double) intValue * (double) (intZoomPercentage / 100.0);
		//return (int) fltValueZoomed;
		int intValue;
		if (intObjectValue == null) {
			return null;
		} else {
			intValue = intObjectValue;
			return (int) ((double) intValue * (double) (getZoomPercentage() / 100.0));
		}
	}

/*
	public int [] withZoom(int [] aryValues) {
		int [] aryReturnValues = new int[aryValues.length];
		for (int intIndex = 0; intIndex < aryValues.length; intIndex++) {
			aryReturnValues[intIndex] = (int) ((double) aryValues[intIndex] * (double) (getZoomPercentage() / 100.0));
		}
		return aryReturnValues;
	}

	public int [] withOffsetNoZoom(int addOffset, int [] aryValues) {
		int [] aryReturnValues = new int[aryValues.length];
		for (int intIndex = 0; intIndex < aryValues.length; intIndex++) {
			aryReturnValues[intIndex] = addOffset + aryValues[intIndex];
		}
		return aryReturnValues;
	}
*/
	// I like debugging, but this method is called often, so commenting out unused code
	// will hopefully speed it up
	private String operator_value_where_operator_name_is(JsonArray jsnPropertyRows, String strOperatorName) {
		//boolean bolShowProperties = false;
		//boolean bolShowInitPlanProperties = false;
		String strCurrentOperatorName, strCurrentOperatorValue;
		//String strFoundOperatorValue = null;
		//if (bolShowInitPlanProperties == true && strOperatorName.equalsIgnoreCase("Sort Space Type") == true) {
		//	System.out.println("Looking for: " + strOperatorName);
		//}
		for (int intProperty = 0; intProperty < jsnPropertyRows.size(); intProperty++) {
			strCurrentOperatorName = (String) (((JsonObject) jsnPropertyRows.get(intProperty)).get("operator_name"));
			strCurrentOperatorValue = (String) (((JsonObject) jsnPropertyRows.get(intProperty)).get("operator_value"));
			//strCurrentOperatorValue = strCurrentOperatorValue.replace("'", "''");
			//if (bolShowProperties == true) { System.out.println("strCurrentOperatorName: " + strCurrentOperatorName); }
			//if (bolShowInitPlanProperties == true && strCurrentOperatorName.equalsIgnoreCase("Sort Space Type") == true) { System.out.println("Found: " + strCurrentOperatorName); }
			if (strCurrentOperatorName != null) {
				if (strCurrentOperatorName.equalsIgnoreCase(strOperatorName) == true) {
					//if (bolShowInitPlanProperties == true && strCurrentOperatorName.equalsIgnoreCase("Sort Space Type") == true) {
					//	System.out.println("strCurrentOperatorName: " + strCurrentOperatorName);
					//}
					//if (bolShowInitPlanProperties == true && strCurrentOperatorName.equalsIgnoreCase("Sort Space Type") == true) {
					//	System.out.println(" / strCurrentOperatorValue: " + strCurrentOperatorValue);
					//}
					if (ExplainTextPlanConverter.isPlanExpressionProperty(strOperatorName)) {
						return ExplainTextPlanConverter.normalizePlanExpression(strCurrentOperatorValue);
					}
					return strCurrentOperatorValue;
					//strFoundOperatorValue = strCurrentOperatorValue;
				}
			}
		}
		return null;
		//return strFoundOperatorValue;
	}
	
	public int getZoomPercentage() {
		return intZoomPercentage;
	}

	/** Visible size of the JScrollPane that contains this diagram, if any. */
	private Dimension findEnclosingViewportSize() {
		Container parent = getParent();
		while (parent != null) {
			if (parent instanceof JViewport) {
				return ((JViewport) parent).getExtentSize();
			}
			if (parent instanceof JScrollPane) {
				return ((JScrollPane) parent).getViewport().getExtentSize();
			}
			parent = parent.getParent();
		}
		return null;
	}
	
	/**
	 * Zoom percentage that fits the whole plan in the enclosing viewport
	 * (same result as the Fit button / {@code setZoomPercentage(-1)}).
	 */
	public int computeFitZoomPercentage() {
		if (idExplainPlan == null) {
			return 100;
		}
		String strSQL = "select\n"
				+ "max(row_boundary_bottom) as row_boundary_bottom\n"
				+ ", max(column_boundary_right) as column_boundary_right\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + idExplainPlan;
		JsonArray jsnRows = Database.rows(strSQL);
		int row_boundary_bottom = 0;
		int column_boundary_right = 0;
		if (jsnRows != null) {
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				JsonObject jsnRow = (JsonObject) jsnRows.get(intRow);
				if (jsnRow.get("row_boundary_bottom") != null) {
					row_boundary_bottom = jsnRow.getInteger("row_boundary_bottom");
				}
				if (jsnRow.get("column_boundary_right") != null) {
					column_boundary_right = jsnRow.getInteger("column_boundary_right");
				}
			}
		}

		int previousZoomPercentage = Math.max(this.intZoomPercentage, 1);
		double currentZoomFactor = previousZoomPercentage / 100.0;
		double planWidth100 = (column_boundary_right / currentZoomFactor)
				+ GRAPH_LEFT_MARGIN + GRAPH_RIGHT_MARGIN;
		double planHeight100 = (row_boundary_bottom / currentZoomFactor)
				+ GRAPH_TOP_MARGIN + GRAPH_BOTTOM_MARGIN;

		Dimension viewportSize = findEnclosingViewportSize();
		if (viewportSize == null || viewportSize.width <= 0 || viewportSize.height <= 0
				|| planWidth100 <= 0 || planHeight100 <= 0) {
			return 100;
		}
		double horizontalScreenToPlanRatio = viewportSize.width / planWidth100;
		double verticalScreenToPlanRatio = viewportSize.height / planHeight100;
		double screenToPlanRatio = Math.min(horizontalScreenToPlanRatio, verticalScreenToPlanRatio);
		int fit = (int) Math.floor(screenToPlanRatio * 100.0);
		if (fit < 10) {
			fit = 10;
		}
		if (fit > 400) {
			fit = 400;
		}
		return fit;
	}

	public void setZoomPercentage(int intZoomPercentage) {
		boolean bolShowProperties = false;
		int previousZoomPercentage = Math.max(this.intZoomPercentage, 1);
		
		// -1 fits the entire plan into the enclosing scroll pane viewport
		if (intZoomPercentage < 0) {
			intZoomPercentage = computeFitZoomPercentage();
		} else {
			if (intZoomPercentage < 10) {
				intZoomPercentage = 10;
			}
			if (intZoomPercentage > 400) {
				intZoomPercentage = 400;
			}
		}

		// Preferred size drives scrollbar thumbs; scale immediately so revalidate sees the new size
		// before paint recalculates exact extents from SQL.
		if (previousZoomPercentage > 0 && (intXDimension > 0 || intYDimension > 0)) {
			double scale = intZoomPercentage / (double) previousZoomPercentage;
			if (intXDimension > 0) {
				intXDimension = Math.max(1, (int) Math.round(intXDimension * scale));
			}
			if (intYDimension > 0) {
				intYDimension = Math.max(1, (int) Math.round(intYDimension * scale));
			}
		}

		this.intZoomPercentage = intZoomPercentage;
		if (!suppressZoomPreferenceSave && preferredZoomPercentage != intZoomPercentage) {
			preferredZoomPercentage = intZoomPercentage;
			Database.saveDiagramZoomPercent(intZoomPercentage);
		}

		// plan graph needs to be repainted
		PlanSourcePanel objComponent = resolvePlanSourcePanel();
		if (objComponent == null) {
			return;
		}
		if (bolShowProperties == true) { System.out.println("setZoomPercentage / objComponent.setPlanTextIsDirty(true)"); }
		//objComponent.setOperatorFontMetricsWidthAndHeightProcessed(false);
		//objComponent.setWorkerFontMetricsWidthAndHeightProcessed(false);
		//objComponent.setWorkerColumnRowWidthsHeightsProcessed(false);
		objComponent.setZoomPercentageIsDirty(true);
		//objComponent.setPlanTextIsDirty(true);
	}

	/** When true, scroll the selected operator into view after the next paint (post-zoom). */
	private boolean scrollSelectedIntoViewAfterPaint = false;

	/**
	 * After zoom changes, refresh preferred size / scrollbars. Exact extents are refined on paint;
	 * this ensures H/V thumbs move even before that.
	 */
	public void refreshScrollableSizeAfterZoom() {
		refreshScrollableSizeAfterZoom(false);
	}

	/**
	 * @param keepSelectedVisible if true (zoom + / 100%), keep the selected operator and its labels in view
	 */
	public void refreshScrollableSizeAfterZoom(boolean keepSelectedVisible) {
		scrollSelectedIntoViewAfterPaint = keepSelectedVisible && selectedOperatorId != null;
		revalidateEnclosingScrollPane();
		repaint();
	}

	private void revalidateEnclosingScrollPane() {
		revalidate();
		Container parent = getParent();
		while (parent != null) {
			parent.revalidate();
			parent.repaint();
			if (parent instanceof JScrollPane) {
				break;
			}
			parent = parent.getParent();
		}
	}

	/** Scroll so the selected operator box and north/south/arrow text stay in the viewport. */
	public void ensureSelectedOperatorVisible() {
		Rectangle bounds = computeSelectedOperatorVisibleBounds();
		if (bounds != null) {
			scrollRectToVisible(bounds);
		}
	}

	/** Center layouts can put the root far from the origin; scroll to it when none of it is in view. */
	private void revealRootIfHidden() {
		JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
		if (viewport == null || idExplainPlan == null) {
			return;
		}
		Rectangle root = computeOperatorContentBounds(Database.row(operatorContentBoundsSql(-1)),
				getFontMetrics(operatorLabelFont()), arrowTextFontMetrics());
		if (root == null) {
			return;
		}
		Rectangle view = viewport.getViewRect();
		if (view.intersects(root)) {
			return;
		}
		boolean topRoot = planLayoutOrientation != null && planLayoutOrientation.isTopRoot();
		int x = topRoot ? root.x + root.width / 2 - view.width / 2 : 0;
		int y = topRoot ? 0 : root.y + root.height / 2 - view.height / 2;
		Dimension size = getPreferredSize();
		x = Math.max(0, Math.min(x, Math.max(getWidth(), size.width) - view.width));
		y = Math.max(0, Math.min(y, Math.max(getHeight(), size.height) - view.height));
		viewport.setViewPosition(new Point(x, y));
	}

	private Rectangle computeSelectedOperatorVisibleBounds() {
		Rectangle bounds = computeSelectedOperatorContentBounds();
		if (bounds == null) {
			return null;
		}
		int pad = Math.max(selectionOutlinePad(), withZoom(8));
		return new Rectangle(bounds.x - pad, bounds.y - pad, bounds.width + 2 * pad, bounds.height + 2 * pad);
	}

	/** Tight bounds covering operator box, north, south, and arrow (rows/mass) text. */
	private Rectangle computeSelectedOperatorContentBounds() {
		if (selectedOperatorId == null || idExplainPlan == null) {
			return null;
		}
		JsonObject row = Database.row(operatorContentBoundsSql(selectedOperatorId));
		if (row == null || row.get("box_left") == null) {
			return null;
		}
		return computeOperatorContentBounds(row, getFontMetrics(operatorLabelFont()), arrowTextFontMetrics());
	}

	/**
	 * Content bounds for one operator using live FontMetrics so the outline matches drawn text
	 * (stored DB metrics can lag Label.font / zoom).
	 */
	private Rectangle computeOperatorContentBounds(JsonObject row, FontMetrics labelFm, FontMetrics arrowFm) {
		if (row == null || row.get("box_left") == null) {
			return null;
		}
		int boxLeft = row.getInteger("box_left");
		int boxRight = row.getInteger("box_right");
		int boxTop = row.getInteger("box_top");
		int boxBottom = row.getInteger("box_bottom");
		int outsideTop = row.getInteger("outside_box_top_margin");
		int highlightPad = withZoom(5);

		int left = GRAPH_LEFT_MARGIN + boxLeft;
		int right = GRAPH_LEFT_MARGIN + boxRight;
		int top = GRAPH_TOP_MARGIN + boxTop;
		int bottom = GRAPH_TOP_MARGIN + boxBottom;
		int xCenter = GRAPH_LEFT_MARGIN + boxLeft + (boxRight - boxLeft) / 2;

		String northText = row.getString("north_1_text");
		int northBaseline = GRAPH_TOP_MARGIN + boxTop - withZoom(outsideTop);
		int northAscent = Math.max(1, labelFm.getAscent());
		int northTop = northBaseline - northAscent;
		if (northText != null && !northText.isEmpty()) {
			int northW = Math.max(labelFm.stringWidth(northText), 1);
			int northBottom = northBaseline + labelFm.getDescent();
			left = Math.min(left, xCenter - northW / 2 - highlightPad);
			right = Math.max(right, xCenter + (northW + 1) / 2 + highlightPad);
			top = Math.min(top, northTop);
			bottom = Math.max(bottom, northBottom);
		}

		// Include warning chips in selection / hit real estate (same geometry as drawWarningTags).
		String warningTags = row.getString("warning_tags");
		if (warningTags != null && !warningTags.trim().isEmpty()) {
			int warnW = Math.max(1, measureWarningTagsWidth(warningTags));
			int warnH = Math.max(1, measureWarningTagsHeight(warningTags));
			int gap = warningChipGap();
			int warnBottom = northTop - gap;
			int warnTop = warnBottom - warnH;
			left = Math.min(left, xCenter - warnW / 2);
			right = Math.max(right, xCenter + (warnW + 1) / 2);
			top = Math.min(top, warnTop);
		}

		// Mirror drawSouthText: south_1 is pre-bumped; each present line advances by its ascent.
		String[] southTexts = {
				row.getString("south_1_text"),
				row.getString("south_2_text"),
				row.getString("south_3_text"),
				row.getString("south_4_text"),
				row.getString("south_5_text")
		};
		int yBaseline = boxBottom;
		for (int i = 0; i < southTexts.length; i++) {
			String text = southTexts[i];
			boolean present = text != null && !text.isEmpty();
			int lineH = present ? labelFm.getAscent() : 0;
			if (i == 0) {
				yBaseline += lineH; // drawSouthText bumps south_1 before drawing
			}
			if (present) {
				int southW = Math.max(labelFm.stringWidth(text), 1);
				int baselineY = GRAPH_TOP_MARGIN + yBaseline;
				left = Math.min(left, xCenter - southW / 2);
				right = Math.max(right, xCenter + (southW + 1) / 2);
				bottom = Math.max(bottom, baselineY + labelFm.getDescent());
			}
			yBaseline += lineH;
		}

		String arrowText = row.getString("arrow_text");
		Integer operatorId = row.getInteger("id_explain_plan_property");
		if (operatorId != null && isNeverExecutedOperator(operatorId.intValue())) {
			arrowText = "Never executed";
		}
		if (arrowText != null && !arrowText.isEmpty()) {
			int arrowW = arrowFm.stringWidth(arrowText);
			int arrowBottomMargin = row.getInteger("arrow_text_bottom_margin");
			int arrowThickness = 1;
			if (row.get("arrow_line_thickness") != null) {
				arrowThickness = Math.max(1, row.getInteger("arrow_line_thickness"));
			}
			int gap = Math.max(1, arrowBottomMargin);
			boolean topRoot = planLayoutOrientation != null && planLayoutOrientation.isTopRoot();
			int shaftCenterY = GRAPH_TOP_MARGIN + boxTop + withZoom(OPERATOR_BOX_HEIGHT) / 2;
			if (topRoot) {
				int arrowBaseline = shaftCenterY + arrowFm.getAscent() / 2;
				int textX = GRAPH_LEFT_MARGIN + row.getInteger("box_right") + gap;
				left = Math.min(left, textX);
				right = Math.max(right, textX + arrowW);
				top = Math.min(top, arrowBaseline - arrowFm.getAscent());
				bottom = Math.max(bottom, arrowBaseline + arrowFm.getDescent());
			} else {
				int shaftTopY = shaftCenterY - arrowThickness / 2;
				int arrowBaseline = shaftTopY - gap;
				left = Math.min(left, GRAPH_LEFT_MARGIN + boxLeft - arrowW);
				top = Math.min(top, arrowBaseline - arrowFm.getAscent());
				bottom = Math.max(bottom, arrowBaseline + arrowFm.getDescent());
			}
		}

		return new Rectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
	}
	
	public PercentageBy getPercentageBy() {
		return percentageBy;
	}
	
	public void setPercentageBy(PercentageBy percentageBy) {
		boolean bolShowProperties = false;
		this.percentageBy = percentageBy;
		if (!suppressDiagramOptionSave && percentageBy != null
				&& preferredPercentageBy != percentageBy) {
			preferredPercentageBy = percentageBy;
			Database.saveDiagramPercentageBy(percentageBy.name());
		}

		// plan graph needs to be repainted
		PlanSourcePanel objComponent = resolvePlanSourcePanel();
		if (objComponent == null) {
			return;
		}
		if (bolShowProperties == true) { System.out.println("setPercentageBy / objComponent.setPlanTextIsDirty(true)"); }
		//objComponent.setDistributeToNorthSouthFieldsProcessed(false);
		//objComponent.setOperatorFontMetricsWidthAndHeightProcessed(false);
		objComponent.setPercentageByIsDirty(true);
		//objComponent.setPlanTextIsDirty(true);
	}

	/** Diagram label for a Node Type; keeps matching keys as Postgres emits them. */
	private String displayNodeTypeName(String nodeType) {
		if (nodeType == null || nodeType.isEmpty()) {
			return "";
		}
		if (nodeType.equals("Tid Range Scan")) {
			return "TID Range Scan";
		}
		if (nodeType.equals("Tid Scan")) {
			return "TID Scan";
		}
		return nodeType;
	}

	/** True when Node Type already looks like classic text EXPLAIN wording. */
	private static boolean isTextNativeNodeTypeLabel(String nodeType) {
		if (nodeType == null || nodeType.isBlank()) {
			return false;
		}
		String t = nodeType.trim();
		return t.matches("(?i)(Parallel\\s+)?Nested Loop\\s+(Inner|Left|Right|Full|Semi|Anti)\\s+Join")
				|| t.matches("(?i)(Parallel\\s+)?(Hash|Merge)\\s+(Inner|Left|Right|Full|Semi|Anti)\\s+Join")
				|| t.matches("(?i)Parallel\\s+.+")
				|| t.matches("(?i)(Hash|Group|Mixed)Aggregate")
				|| t.matches("(?i)(Partial|Finalize)\\s+(Hash|Group|Mixed)?\\s*Aggregate")
				|| t.equalsIgnoreCase("Insert")
				|| t.equalsIgnoreCase("Update")
				|| t.equalsIgnoreCase("Delete")
				|| t.equalsIgnoreCase("Merge");
	}

	/**
	 * Strip PostgreSQL cast suffixes from EXPLAIN expressions, e.g.
	 * {@code '11'::oid} → {@code '11'}, {@code 'MGI:'::text} → {@code 'MGI:'},
	 * including multi-word types like {@code ::character varying}.
	 */
	private static final Pattern PG_TYPE_CAST_PATTERN = Pattern.compile(
			"::(?:\"[^\"]+\"|[A-Za-z_][\\w]*(?:\\s+[A-Za-z_][\\w]*)*)(?:\\[\\])?");

	private String removeDatatypes(String strText) {
		if (strText == null) {
			return strText;
		}
		String previous;
		String current = strText;
		// Repeat for stacked casts: NULL::anyarray::text, ('x'::name)::text, …
		do {
			previous = current;
			current = PG_TYPE_CAST_PATTERN.matcher(current).replaceAll("");
		} while (!current.equals(previous));
		return current;
	}

	// if "and" and "or" both appear, and "=" does not appear, return string as-is
	// otherwise, remove all of them
	private String removeParenthesis(String strText) {
		if (strText == null)
			return strText;
		if (strText.toLowerCase().contains(" and ") == true && strText.toLowerCase().contains(" or ") == true)
			return strText;
		if (strText.contains("=") == false)
			return strText;
		strText = strText.replace("(", "");
		strText = strText.replace(")", "");
		
		return strText;
	}

	private String prefaceAndTruncate(String strPreface, String strAppend, int intMaxCharacters) {
		String strText;
		if (strAppend != null && strAppend.length() > intMaxCharacters) {
			strAppend = strAppend.substring(0, intMaxCharacters) + " ..."; // show up to max characters
		}
		if (strAppend == null)
			strText = "";
		else
			strText = strPreface + strAppend; 
		
		return strText;
	}

	public double getPlanTimeSliderValueMs() {
		return dblPlanTimeSliderMs;
	}

	public double getPlanCostSlider() {
		return dblPlanCostSlider;
	}

	public void setPlanTimeSliderMs(double dblPlanTimeSliderMs) {
		
		this.dblPlanTimeSliderMs = dblPlanTimeSliderMs;
	}

	public void setPlanCostSlider(double dblPlanCostSliderValue) {
		this.dblPlanCostSlider = dblPlanCostSliderValue;
	}
/*
	public boolean getShowPlanSliderActualTime() {
		return bolShowPlanSliderActualTime;
	}
	
	public void setShowPlanSliderActualTime(boolean bolShowPlanSliderActualTime) {
		this.bolShowPlanSliderActualTime = bolShowPlanSliderActualTime;
	}
*/
/*
	public boolean getShowPlanCostSlider() {
		return bolShowPlanCostSlider;
	}
	
	public void setShowCostPlanSlider(boolean bolShowPlanCostSlider) {
		this.bolShowPlanCostSlider = bolShowPlanCostSlider;
	}
*/

	// returns 1: time slider -or- 2: cost slider

	public int getSliderType() {
		return this.sliderType;
	}

	public void setSliderType(int sliderType) {
		this.sliderType = sliderType;
		if (!suppressDiagramOptionSave
				&& (sliderType == SliderPanel.SLIDER_TYPE_TIME
						|| sliderType == SliderPanel.SLIDER_TYPE_COST)
				&& preferredSliderType != sliderType) {
			preferredSliderType = sliderType;
			Database.saveDiagramSliderType(sliderType);
		}
	}

	/**
	 * Apply a plan-specific slider mode without overwriting the persisted preference
	 * (e.g. temporary fallback when only Cost or only Time is available).
	 */
	public void applySliderTypeForPlan(int sliderType) {
		suppressDiagramOptionSave = true;
		try {
			setSliderType(sliderType);
		} finally {
			suppressDiagramOptionSave = false;
		}
	}

	/** EXPLAIN JSON fields that are string arrays of expressions (shown as expandable lists). */
	public static final String[] EXPRESSION_LIST_PROPERTIES = {
			"Output", "Group Key", "Sort Key", "Presorted Key"
	};

	/**
	 * Incremental Sort nested group objects (Workers-style expandable in the properties grid).
	 * Children are flattened on expand (Sort Space Memory avg/peak hoisted one level).
	 */
	public static final String[] SORT_GROUP_PROPERTIES = {
			"Full-sort Groups", "Pre-sorted Groups"
	};

	public static boolean isExpressionListProperty(String propertyName) {
		if (propertyName == null) {
			return false;
		}
		for (String name : EXPRESSION_LIST_PROPERTIES) {
			if (name.equals(propertyName)) {
				return true;
			}
		}
		return false;
	}

	public static boolean isSortGroupProperty(String propertyName) {
		if (propertyName == null) {
			return false;
		}
		for (String name : SORT_GROUP_PROPERTIES) {
			if (name.equals(propertyName)) {
				return true;
			}
		}
		return false;
	}

	private static String expressionListUnit(String propertyName, boolean plural) {
		if ("Output".equals(propertyName)) {
			return plural ? "columns" : "column";
		}
		return plural ? "keys" : "key";
	}

	private static String sqlLiteral(String value) {
		return "'" + value.replace("'", "''") + "'";
	}

	/**
	 * SQL fragment: Workers-style count summary for a Full-sort / Pre-sorted Groups parent
	 * ({@code 1 group} / {@code 4 groups}), using alias {@code EPP} for the group shell.
	 */
	private static String sortGroupSummarySql() {
		return "coalesce((select GC.operator_value from explain_plan_properties as GC\n"
				+ "  where GC.id_explain_plan = EPP.id_explain_plan\n"
				+ "    and GC.parent_id_explain_plan_property = EPP.id_explain_plan_property\n"
				+ "    and GC.operator_name = 'Group Count'), '0')\n"
				+ "|| case when coalesce((select GC.operator_value from explain_plan_properties as GC\n"
				+ "  where GC.id_explain_plan = EPP.id_explain_plan\n"
				+ "    and GC.parent_id_explain_plan_property = EPP.id_explain_plan_property\n"
				+ "    and GC.operator_name = 'Group Count'), '0') = '1' then ' group' else ' groups' end";
	}

	/**
	 * Notes for the properties panel: explain scaled diagram totals such as
	 * "~591 rows removed by filter" versus the raw EXPLAIN property value,
	 * plus shared parallel-leader/worker expectation lines when workers exist.
	 */
	/** General operator Notes plus separate Red Text Notes (out-of-balance expectations). */
	public static final class OperatorNotes {
		public final String notes;
		public final String redTextNotes;

		public OperatorNotes(String notes, String redTextNotes) {
			this.notes = notes == null ? "" : notes;
			this.redTextNotes = redTextNotes == null ? "" : redTextNotes;
		}

		public static OperatorNotes empty() {
			return new OperatorNotes("", "");
		}

		public boolean isEmpty() {
			return notes.isEmpty() && redTextNotes.isEmpty();
		}
	}

	/**
	 * @param includeParallelBalanceNotes when true (Calculated Properties visible),
	 *        include out-of-balance leader/worker expectation lines in Red Text Notes.
	 *        Not gated on diagram worker expansion.
	 */
	public OperatorNotes getOperatorNotes(int intIDExplainPlanProperty, boolean includeParallelBalanceNotes) {
		if (idExplainPlan == null || intIDExplainPlanProperty < 0) {
			return OperatorNotes.empty();
		}
		String strSQL = "select\n"
				+ "  id_explain_plan_property\n"
				+ ", parent_id_explain_plan_property\n"
				+ ", node_type\n"
				+ ", actual_loops\n"
				+ ", workers_planned\n"
				+ ", workers_launched\n"
				+ ", ancestor_workers_planned\n"
				+ ", ancestor_workers_launched\n"
				+ ", exact_actual_worker_count\n"
				+ ", difference_time_ms\n"
				+ ", actual_rows\n"
				+ ", plan_rows\n"
				+ ", total_actual_rows\n"
				+ ", total_estimated_rows\n"
				+ ", actual_data_size_bytes\n"
				+ ", estimated_data_size_bytes\n"
				+ ", cost_highlight_1\n"
				+ ", cost_highlight_2\n"
				+ ", cost_percentage_string\n"
				+ ", exclusive_time_highlight_1\n"
				+ ", exclusive_time_highlight_2\n"
				+ ", exclusive_time_percentage_string\n"
				+ ", exclusive_time_ms\n"
				+ ", exclusive_cost\n"
				+ ", heap_fetches\n"
				+ ", warning_tags\n"
				+ ", parallel_leader_difference_time_highlight\n"
				+ ", parallel_leader_actual_rows_highlight\n"
				+ ", parallel_leader_actual_data_size_highlight\n"
				+ ", rows_removed_by_filter\n"
				+ ", total_rows_removed_by_filter\n"
				+ ", total_rows_removed_by_filter_is_exact\n"
				+ ", rows_removed_by_join_filter\n"
				+ ", total_rows_removed_by_join_filter\n"
				+ ", total_rows_removed_by_join_filter_is_exact\n"
				+ ", rows_removed_by_index_recheck\n"
				+ ", total_rows_removed_by_index_recheck\n"
				+ ", total_rows_removed_by_index_recheck_is_exact\n"
				+ "from explain_plan_operator_annotations\n"
				+ "where id_explain_plan = " + idExplainPlan + "\n"
				+ "and id_explain_plan_property = " + intIDExplainPlanProperty + "\n";
		JsonObject row = Database.row(strSQL);
		if (row == null) {
			return OperatorNotes.empty();
		}

		StringBuilder notes = new StringBuilder();
		appendRowsRemovedNote(notes, row, intIDExplainPlanProperty,
				"removed by filter", "Rows Removed by Filter",
				"rows_removed_by_filter", "total_rows_removed_by_filter",
				"total_rows_removed_by_filter_is_exact");
		appendRowsRemovedNote(notes, row, intIDExplainPlanProperty,
				"removed by join filter", "Rows Removed by Join Filter",
				"rows_removed_by_join_filter", "total_rows_removed_by_join_filter",
				"total_rows_removed_by_join_filter_is_exact");
		appendRowsRemovedNote(notes, row, intIDExplainPlanProperty,
				"removed by index recheck", "Rows Removed by Index Recheck",
				"rows_removed_by_index_recheck", "total_rows_removed_by_index_recheck",
				"total_rows_removed_by_index_recheck_is_exact");

		StringBuilder redTextNotes = new StringBuilder();
		appendDashboardWarningNotes(redTextNotes, row);
		if (includeParallelBalanceNotes) {
			appendParallelParticipantExpectationNotes(redTextNotes, row, intIDExplainPlanProperty);
		}
		return new OperatorNotes(notes.toString().trim(), redTextNotes.toString().trim());
	}

	/** Convenience: include parallel-balance Red Text Notes. */
	public OperatorNotes getOperatorNotes(int intIDExplainPlanProperty) {
		return getOperatorNotes(intIDExplainPlanProperty, true);
	}

	/** All non-root Cost % values for the open plan (for top-N Cost warnings). */
	private List<Double> loadPlanCostPercents() {
		return loadPlanPercentColumn("cost_percentage_string");
	}

	/** All non-root Opr time % values for the open plan (for top-N Time warnings). */
	private List<Double> loadPlanTimePercents() {
		return loadPlanPercentColumn("exclusive_time_percentage_string");
	}

	private List<Double> loadPlanPercentColumn(String column) {
		List<Double> all = new ArrayList<>();
		if (idExplainPlan == null || column == null || column.isEmpty()) {
			return all;
		}
		JsonArray rows = Database.rows(
				"select " + column + " from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property <> -1\n");
		if (rows == null) {
			return all;
		}
		for (int i = 0; i < rows.size(); i++) {
			Double pct = toDouble(((JsonObject) rows.get(i)).get(column));
			if (pct != null) {
				all.add(pct);
			}
		}
		return all;
	}

	/**
	 * Red Text Notes for dashboard warnings (diagram tags above north text).
	 */
	private void appendDashboardWarningNotes(StringBuilder notes, JsonObject row) {
		StringBuilder block = new StringBuilder();
		Double actualRows = toDouble(row.get("total_actual_rows"));
		Double actualMass = toDouble(row.get("actual_data_size_bytes"));
		Double estimatedRows = toDouble(row.get("total_estimated_rows"));
		Double estimatedMass = toDouble(row.get("estimated_data_size_bytes"));
		String minBasis = Database.loadWarningMinBasis();
		boolean actualDependentEnabled = !OperatorWarnings.isEstimateBasis(minBasis);
		boolean enoughRows = OperatorWarnings.meetsMinCalculated(
				minBasis, Database.loadWarningMinMetric(),
				actualRows, actualMass, estimatedRows, estimatedMass,
				Database.loadWarningMinActualRows(), Database.loadWarningMinMassUnit());

		boolean time = enoughRows && OperatorWarnings.warnTimeAmongTop(
				toDouble(row.get("exclusive_time_percentage_string")), loadPlanTimePercents(),
				Database.loadWarningTimeTopN());
		boolean cost = enoughRows && OperatorWarnings.warnCostAmongTop(
				toDouble(row.get("cost_percentage_string")), loadPlanCostPercents(),
				Database.loadWarningCostTopN());
		if (time) {
			Double ms = toDouble(row.get("exclusive_time_ms"));
			block.append("Operator time is among the highest shares in this plan");
			appendPercentAndValue(block, row.getString("exclusive_time_percentage_string"),
					ms == null ? null : Utils.elapsed_time_ms_extraPrecision(ms.doubleValue()));
			block.append(".\n");
		}
		if (cost) {
			Double exclusiveCost = toDouble(row.get("exclusive_cost"));
			block.append("Cost is among the highest shares in this plan");
			appendPercentAndValue(block, row.getString("cost_percentage_string"),
					exclusiveCost == null ? null : Utils.formattedCost(exclusiveCost.doubleValue()));
			block.append(".\n");
		}

		double rowsFactorThreshold = Database.loadWarningRowsFactor();
		boolean ratioMass = OperatorWarnings.METRIC_MASS.equals(Database.loadWarningRatioMetric());
		boolean rowsWarn = actualDependentEnabled && enoughRows && (ratioMass
				? OperatorWarnings.warnEstimateRatio(actualMass, estimatedMass, rowsFactorThreshold)
				: OperatorWarnings.warnRows(
						toDouble(row.get("actual_rows")), toDouble(row.get("plan_rows")),
						rowsFactorThreshold));
		if (rowsWarn) {
			Double factor = ratioMass
					? Pev2Metrics.plannerEstimateFactor(actualMass, estimatedMass)
					: Pev2Metrics.plannerEstimateFactor(
							toDouble(row.get("actual_rows")), toDouble(row.get("plan_rows")));
			block.append(ratioMass
					? "Actual vs estimated mass factor is high"
					: "Actual vs estimated rows factor is high");
			Double actualValue = ratioMass ? actualMass : toDouble(row.get("actual_rows"));
			Double estimatedValue = ratioMass ? estimatedMass : toDouble(row.get("plan_rows"));
			String comparison = null;
			if (actualValue != null && estimatedValue != null) {
				comparison = (ratioMass
						? Utils.bytes(actualValue.doubleValue())
						: Utils.units(actualValue.doubleValue()))
						+ " actual vs "
						+ (ratioMass
								? Utils.bytes(estimatedValue.doubleValue())
								: Utils.units(estimatedValue.doubleValue()))
						+ " estimated";
			}
			if (factor != null && !factor.isInfinite()) {
				block.append(" (")
						.append(String.format(java.util.Locale.US, "%.0f", factor))
						.append("×");
				if (comparison != null) {
					block.append(", ").append(comparison);
				}
				block.append(")");
			} else if (comparison != null) {
				block.append(" (").append(comparison).append(")");
			}
			block.append(".\n");
		}

		Double removed = OperatorWarnings.primaryRemovedRevised(
				toDouble(row.get("total_rows_removed_by_filter")),
				toDouble(row.get("total_rows_removed_by_join_filter")),
				toDouble(row.get("total_rows_removed_by_index_recheck")));
		double filterPctThreshold = Database.loadWarningFilterPercent();
		String filterMetric = Database.loadWarningFilterMetric();
		Double filterPctForMetric = OperatorWarnings.filterRemovedPercent(filterMetric, removed, actualRows,
				actualMass);
		if (actualDependentEnabled && enoughRows
				&& OperatorWarnings.warnFilterPercent(filterMetric, removed, actualRows, actualMass,
				filterPctThreshold)) {
			block.append("Filter removes a high share of ")
					.append(OperatorWarnings.METRIC_MASS.equals(filterMetric) ? "mass" : "rows");
			if (filterPctForMetric != null) {
				block.append(" (")
						.append(String.format(java.util.Locale.US, "%.0f", filterPctForMetric))
						.append("%");
				String removedText = removedValueText(filterMetric, removed, actualRows, actualMass);
				if (removedText != null) {
					block.append(", ").append(removedText);
				}
				block.append(")");
			}
			block.append(".\n");
		}

		Double heapFetches = toDouble(row.get("heap_fetches"));
		Double heapPct = OperatorWarnings.heapFetchPercent(
				heapFetches,
				toDouble(row.get("actual_rows")),
				toDouble(row.get("rows_removed_by_filter")),
				toDouble(row.get("rows_removed_by_join_filter")));
		if (actualDependentEnabled && enoughRows
				&& OperatorWarnings.warnHeap(heapFetches, toDouble(row.get("actual_rows")),
				toDouble(row.get("rows_removed_by_filter")),
				toDouble(row.get("rows_removed_by_join_filter")),
				Database.loadWarningHeapPercent())) {
			if (heapFetches != null) {
				block.append(String.format(java.util.Locale.US, "%.0f", heapFetches.doubleValue()))
						.append(" heap fetches");
			} else {
				block.append("Heap fetches");
			}
			if (heapPct != null && !heapPct.isInfinite()) {
				block.append(" (")
						.append(String.format(java.util.Locale.US, "%.0f", heapPct.doubleValue()))
						.append("% of rows examined)");
			}
			block.append("; visibility map may be stale -- VACUUM often helps.\n");
		}

		if (block.length() == 0) {
			return;
		}
		if (notes.length() > 0) {
			notes.append("\n");
		}
		notes.append(block);
	}

	/** Appends {@code " (pct%, value)"}, or whichever part is present. */
	private static void appendPercentAndValue(StringBuilder block, String pctRaw, String value) {
		String pct = blankIfNullish(pctRaw);
		boolean hasValue = value != null && !value.isBlank();
		if (pct.isEmpty() && !hasValue) {
			return;
		}
		block.append(" (");
		if (!pct.isEmpty()) {
			block.append(pct).append("%");
			if (hasValue) {
				block.append(", ");
			}
		}
		if (hasValue) {
			block.append(value);
		}
		block.append(")");
	}

	/** Removed rows (or estimated removed bytes for the mass metric) for the Filter note. */
	private static String removedValueText(String filterMetric, Double removed, Double actualRows,
			Double actualMass) {
		if (removed == null) {
			return null;
		}
		double removedRows = Math.max(0.0, removed.doubleValue());
		if (OperatorWarnings.METRIC_MASS.equals(filterMetric)) {
			if (actualRows == null || actualMass == null || actualRows.doubleValue() <= 0.0) {
				return null;
			}
			return Utils.bytes(removedRows * (actualMass.doubleValue() / actualRows.doubleValue()));
		}
		return Utils.units(removedRows);
	}

	/**
	 * Shared expectation lines only for metrics that are currently out of
	 * balance (red in Calculated Properties / diagram worker labels) for the PL
	 * or any worker. Gated by Calculated Properties visibility at the call site,
	 * not by whether workers are expanded on the diagram. Exclusive operator
	 * time is omitted.
	 */
	private void appendParallelParticipantExpectationNotes(StringBuilder notes, JsonObject row,
			int intIDExplainPlanProperty) {
		JsonObject countRow = Database.row(
				"select count(*) as worker_count\n"
						+ ", max(coalesce(actual_data_size_highlight_1, 0)) as mass_highlight\n"
						+ ", max(coalesce(actual_rows_highlight_1, 0)) as rows_highlight\n"
						+ ", max(coalesce(difference_time_highlight_1, 0)) as time_diff_highlight\n"
						+ "from explain_plan_operator_workers\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property = " + intIDExplainPlanProperty + "\n");
		Integer workerCount = countRow == null ? null : parseAnnotationInt(countRow.get("worker_count"));
		if (workerCount == null || workerCount.intValue() <= 0) {
			return;
		}

		boolean massOutOfBalance = isHighlightFlag(row.get("parallel_leader_actual_data_size_highlight"))
				|| isHighlightFlag(countRow.get("mass_highlight"));
		boolean rowsOutOfBalance = isHighlightFlag(row.get("parallel_leader_actual_rows_highlight"))
				|| isHighlightFlag(countRow.get("rows_highlight"));
		boolean timeDiffOutOfBalance = isHighlightFlag(row.get("parallel_leader_difference_time_highlight"))
				|| isHighlightFlag(countRow.get("time_diff_highlight"));
		if (!massOutOfBalance && !rowsOutOfBalance && !timeDiffOutOfBalance) {
			return;
		}

		double evenSplitPct = 100.0 / (workerCount.intValue() + 1);
		Double actualMassBytes = toDouble(row.get("actual_data_size_bytes"));
		Double totalActualRows = toDouble(row.get("total_actual_rows"));
		Double differenceTimeMs = toDouble(row.get("difference_time_ms"));

		StringBuilder block = new StringBuilder();
		if (massOutOfBalance && actualMassBytes != null) {
			double expectedMass = actualMassBytes.doubleValue() * evenSplitPct / 100.0;
			block.append("Mass is expected to be near ")
					.append(formatExpectationPercent(evenSplitPct))
					.append(" (")
					.append(Utils.bytesExtraPrecision(expectedMass))
					.append(")\n");
		}
		if (rowsOutOfBalance && totalActualRows != null) {
			double expectedRows = totalActualRows.doubleValue() * evenSplitPct / 100.0;
			block.append("Actual Rows are expected to be near ")
					.append(formatExpectationPercent(evenSplitPct))
					.append(" (")
					.append(Utils.unitsExtraPrecision(expectedRows))
					.append(")\n");
		}
		if (timeDiffOutOfBalance && differenceTimeMs != null) {
			block.append("Time Diff is expected to be near 100%")
					.append(" (")
					.append(Utils.elapsed_time_ms_extraPrecision(differenceTimeMs.doubleValue()))
					.append(")\n");
		}
		if (block.length() == 0) {
			return;
		}
		if (notes.length() > 0) {
			notes.append("\n");
		}
		notes.append(block);
	}

	private static String formatExpectationPercent(double percent) {
		if (!Double.isFinite(percent)) {
			return "0%";
		}
		if (Math.abs(percent - Math.rint(percent)) < 0.05) {
			return String.valueOf(Math.round(percent)) + "%";
		}
		return String.format(java.util.Locale.US, "%.1f%%", percent);
	}

	private void appendRowsRemovedNote(StringBuilder notes, JsonObject row, int operatorId,
			String diagramPhrase, String explainPropertyName,
			String rawKey, String totalKey, String exactKey) {
		Integer raw = parseAnnotationInt(row.get(rawKey));
		Integer total = parseAnnotationInt(row.get(totalKey));
		if (raw == null || total == null || total <= 0) {
			return;
		}
		boolean exact = parseAnnotationInt(row.get(exactKey)) != null
				&& parseAnnotationInt(row.get(exactKey)).intValue() == 1;
		if (exact && raw.intValue() == total.intValue()) {
			return;
		}

		Integer actualLoops = parseAnnotationInt(row.get("actual_loops"));
		Integer ancestorLaunched = parseAnnotationInt(row.get("ancestor_workers_launched"));
		Integer ancestorPlanned = parseAnnotationInt(row.get("ancestor_workers_planned"));
		Integer exactWorkers = parseAnnotationInt(row.get("exact_actual_worker_count"));

		int multiplier;
		String multiplierExplain;
		JsonObject gather = findGatherAncestor(operatorId);
		Integer gatherId = gather == null ? null : parseAnnotationInt(gather.get("id_explain_plan_property"));
		Integer gatherDisplayId = gather == null ? null
				: parseAnnotationInt(gather.get("operator_display_number"));
		if (gatherDisplayId == null) {
			gatherDisplayId = gatherId;
		}
		Integer gatherLaunched = gather == null ? null : parseAnnotationInt(gather.get("workers_launched"));
		Integer gatherPlanned = gather == null ? null : parseAnnotationInt(gather.get("workers_planned"));
		String gatherType = gather == null ? "Gather" : nullToEmpty(gather.getString("node_type"));

		if (actualLoops != null && actualLoops.intValue() > 1
				&& raw.intValue() * actualLoops.intValue() == total.intValue()) {
			multiplier = actualLoops.intValue();
			int workers = Math.max(0, multiplier - 1);
			if (gatherId != null) {
				multiplierExplain = multiplier + " (Actual Loops = leader + " + workers
						+ " worker" + (workers == 1 ? "" : "s")
						+ " from " + gatherType + " operator " + gatherId + ")";
			} else {
				multiplierExplain = multiplier + " (Actual Loops)";
			}
		} else if (exactWorkers != null && exactWorkers.intValue() > 0
				&& raw.intValue() * (1 + exactWorkers.intValue()) == total.intValue()) {
			multiplier = 1 + exactWorkers.intValue();
			multiplierExplain = multiplier + " (1 leader + " + exactWorkers
					+ " worker" + (exactWorkers.intValue() == 1 ? "" : "s") + ")";
		} else if (ancestorLaunched != null
				&& raw.intValue() * (1 + ancestorLaunched.intValue()) == total.intValue()) {
			multiplier = 1 + ancestorLaunched.intValue();
			if (gatherDisplayId != null) {
				multiplierExplain = multiplier + " (1 leader + " + ancestorLaunched
						+ " Workers Launched on " + gatherType + " operator " + gatherDisplayId + ")";
			} else {
				multiplierExplain = multiplier + " (1 leader + " + ancestorLaunched
						+ " ancestor Workers Launched)";
			}
		} else if (ancestorPlanned != null
				&& raw.intValue() * (1 + ancestorPlanned.intValue()) == total.intValue()) {
			multiplier = 1 + ancestorPlanned.intValue();
			if (gatherDisplayId != null) {
				multiplierExplain = multiplier + " (1 leader + " + ancestorPlanned
						+ " Workers Planned on " + gatherType + " operator " + gatherDisplayId + ")";
			} else {
				multiplierExplain = multiplier + " (1 leader + " + ancestorPlanned
						+ " ancestor Workers Planned)";
			}
		} else {
			// Fallback: describe whatever total we show even if factors don't divide cleanly
			multiplier = (raw.intValue() == 0) ? 0 : Math.max(1, (int) Math.round(total.doubleValue() / raw.doubleValue()));
			StringBuilder fb = new StringBuilder();
			fb.append(multiplier).append(" (scaled for parallel workers");
			if (actualLoops != null) {
				fb.append("; Actual Loops=").append(actualLoops);
			}
			if (gatherDisplayId != null && gatherLaunched != null) {
				fb.append("; Workers Launched on ").append(gatherType).append(" operator ")
						.append(gatherDisplayId).append("=").append(gatherLaunched);
			} else if (gatherDisplayId != null && gatherPlanned != null) {
				fb.append("; Workers Planned on ").append(gatherType).append(" operator ")
						.append(gatherDisplayId).append("=").append(gatherPlanned);
			} else if (ancestorLaunched != null) {
				fb.append("; ancestor Workers Launched=").append(ancestorLaunched);
			}
			fb.append(")");
			multiplierExplain = fb.toString();
		}

		if (notes.length() > 0) {
			notes.append("\n\n");
		}
		if (!exact) {
			notes.append("~");
		}
		// Utils.units already includes a " rows" / "k rows" suffix
		notes.append(Utils.units(total.doubleValue()));
		notes.append(" ").append(diagramPhrase);
		notes.append(" ≈ ").append(raw);
		notes.append(" ").append(explainPropertyName);
		notes.append(" × ").append(multiplierExplain);
	}

	private JsonObject findGatherAncestor(int operatorId) {
		Integer currentId = operatorId;
		for (int depth = 0; depth < 64 && currentId != null && currentId.intValue() >= 0; depth++) {
			String strSQL = "select id_explain_plan_property, parent_id_explain_plan_property, node_type,\n"
					+ "workers_planned, workers_launched, operator_display_number\n"
					+ "from explain_plan_operator_annotations\n"
					+ "where id_explain_plan = " + idExplainPlan + "\n"
					+ "and id_explain_plan_property = " + currentId + "\n";
			JsonObject node = Database.row(strSQL);
			if (node == null) {
				return null;
			}
			String nodeType = node.getString("node_type");
			if (nodeType != null
					&& (nodeType.equalsIgnoreCase("Gather") || nodeType.equalsIgnoreCase("Gather Merge"))) {
				return node;
			}
			currentId = parseAnnotationInt(node.get("parent_id_explain_plan_property"));
			if (currentId != null && currentId.intValue() == operatorId) {
				return null; // safety
			}
		}
		return null;
	}

	private static Integer parseAnnotationInt(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Number) {
			return ((Number) value).intValue();
		}
		String text = value.toString().trim();
		if (text.isEmpty() || text.equalsIgnoreCase("null")) {
			return null;
		}
		try {
			if (text.contains(".")) {
				return (int) Math.round(Double.parseDouble(text));
			}
			return Integer.parseInt(text);
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	/** True when ANALYZE reported Actual Loops = 0 (operator never ran). */
	private static boolean isNeverExecutedLoops(Object actualLoopsValue) {
		Integer loops = parseAnnotationInt(actualLoopsValue);
		return loops != null && loops.intValue() == 0;
	}

	private Set<Integer> loadNeverExecutedOperatorIds(int planId) {
		Set<Integer> ids = new HashSet<>();
		JsonArray rows = Database.rows(
				"select id_explain_plan_property, actual_loops\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + planId + ";");
		if (rows == null) {
			return ids;
		}
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			if (!isNeverExecutedLoops(row.get("actual_loops"))) {
				continue;
			}
			Integer id = row.getInteger("id_explain_plan_property");
			if (id != null) {
				ids.add(id);
			}
		}
		return ids;
	}

	private boolean isNeverExecutedOperator(int idExplainPlanProperty) {
		return neverExecutedOperatorIds != null && neverExecutedOperatorIds.contains(Integer.valueOf(idExplainPlanProperty));
	}

	private Composite beginNeverExecutedMute(Graphics2D g, boolean neverExecuted) {
		if (!neverExecuted) {
			return null;
		}
		Composite prior = g.getComposite();
		g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, NEVER_EXECUTED_ALPHA));
		return prior;
	}

	private void endNeverExecutedMute(Graphics2D g, Composite prior) {
		if (prior != null) {
			g.setComposite(prior);
		}
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

	/**
	 * SQL predicate: operator may sit between a Gather and its workers' scans.
	 * Text plans keep native names (Parallel Seq Scan, Hash Left Join,
	 * Partial HashAggregate), so match those as well as FORMAT JSON names.
	 */
	static String parallelSafeNodeTypeSql(String column) {
		String base = "(case when " + column + " like 'Parallel %' then substr(" + column + ", 10) else "
				+ column + " end)";
		return "(" + base + " in (select op_name from cteParallelOperators)"
				+ " or " + base + " like 'Nested Loop%'"
				+ " or " + base + " like 'Hash%Join'"
				+ " or " + base + " like 'Merge%Join'"
				+ " or " + base + " like '%Aggregate')";
	}

	/** Treat Java null and the accidental label "null" as blank diagram text. */
	private static String blankIfNullish(String value) {
		if (value == null) {
			return "";
		}
		String trimmed = value.trim();
		if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("null")) {
			return "";
		}
		return value;
	}

	public Object[][] getOperatorProperties(int intIDExplainPlanProperty, java.util.Set<String> expandedLists, boolean expandWorkers) {
		
		String strSQL;
		JsonArray jsnRows;
		JsonObject jsnRow;
		Object[][] aryReturn = null;
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		int intNewRow;
		boolean isRoot = (intIDExplainPlanProperty == -1);
		String workersCaret = expandWorkers ? "▲ " : "▼ ";
		if (expandedLists == null) {
			expandedLists = java.util.Collections.emptySet();
		}
		// Root: Operator + summaries (1-6), then EXPLAIN keys (10).
		// Operators: number lives in the Property column header — not a list row.
		int propertySortKey = isRoot ? 10 : 2;
		strSQL = "";
		if (isRoot) {
			strSQL = "select 0, 1, 'Operator' as operator_name, 'User or Application' as operator_value\n";
			// Mirror the five south_* lines already drawn on the root canvas box
			strSQL += "UNION ALL\n" +
					"select 0, 2, 'Actual rows',\n" +
					"  case when instr(south_1_text, ': ') > 0 then substr(south_1_text, instr(south_1_text, ': ') + 2) else south_1_text end\n" +
					"from explain_plan_operator_annotations\n" +
					"where id_explain_plan = " + idExplainPlan + " and id_explain_plan_property = -1 and south_1_text is not null\n" +
					"UNION ALL\n" +
					"select 0, 3, 'Estimated rows',\n" +
					"  case when instr(south_2_text, ': ') > 0 then substr(south_2_text, instr(south_2_text, ': ') + 2) else south_2_text end\n" +
					"from explain_plan_operator_annotations\n" +
					"where id_explain_plan = " + idExplainPlan + " and id_explain_plan_property = -1 and south_2_text is not null\n" +
					"UNION ALL\n" +
					"select 0, 4, 'Mass (using Actual Rows)',\n" +
					"  case when instr(south_3_text, ': ') > 0 then substr(south_3_text, instr(south_3_text, ': ') + 2) else south_3_text end\n" +
					"from explain_plan_operator_annotations\n" +
					"where id_explain_plan = " + idExplainPlan + " and id_explain_plan_property = -1 and south_3_text is not null\n" +
					"UNION ALL\n" +
					"select 0, 5, 'Mass (using Est Rows)',\n" +
					"  case when instr(south_4_text, ': ') > 0 then substr(south_4_text, instr(south_4_text, ': ') + 2) else south_4_text end\n" +
					"from explain_plan_operator_annotations\n" +
					"where id_explain_plan = " + idExplainPlan + " and id_explain_plan_property = -1 and south_4_text is not null\n" +
					"UNION ALL\n" +
					"select 0, 6, 'Total execution time',\n" +
					"  case when instr(south_5_text, ': ') > 0 then substr(south_5_text, instr(south_5_text, ': ') + 2) else south_5_text end\n" +
					"from explain_plan_operator_annotations\n" +
					"where id_explain_plan = " + idExplainPlan + " and id_explain_plan_property = -1 and south_5_text is not null\n" +
					"UNION ALL\n";
		}
		strSQL += "select 0, " + propertySortKey + ", EPP.operator_name\n" + 
				", case\n" + 
				"	when EPP.operator_name = 'Workers' and WNUM.num_workers = 1 then '" + workersCaret + "(' || cast(WNUM.num_workers as varchar(10)) || ' worker)'\n" + 
				"	when EPP.operator_name = 'Workers' then '" + workersCaret + "(' || cast(WNUM.num_workers as varchar(10)) || ' workers)'\n";
		for (String listName : EXPRESSION_LIST_PROPERTIES) {
			String caret = expandedLists.contains(listName) ? "▲ " : "▼ ";
			String singular = expressionListUnit(listName, false);
			String plural = expressionListUnit(listName, true);
			strSQL += "	when EPP.operator_name = " + sqlLiteral(listName) + " and LISTNUM.num_items = 1 then '" + caret + "(1 " + singular + ")'\n" +
					"	when EPP.operator_name = " + sqlLiteral(listName) + " and LISTNUM.num_items is not null then '" + caret + "(' || cast(LISTNUM.num_items as varchar(10)) || ' " + plural + ")'\n";
		}
		for (String groupName : SORT_GROUP_PROPERTIES) {
			String caret = expandedLists.contains(groupName) ? "▲ " : "▼ ";
			strSQL += "	when EPP.operator_name = " + sqlLiteral(groupName) + " then '" + caret + "(' || ("
					+ sortGroupSummarySql() + ") || ')'\n";
		}
		strSQL += "	else EPP.operator_value\n" + 
				"end as operator_value\n" + 
				"from explain_plan_properties as EPP\n" + 
				"left outer join (\n" + 
				"	select EPOW.id_explain_plan, EPOW.id_explain_plan_property, count(*) as num_workers\n" + 
				"	from explain_plan_properties as SUB_EPP\n" + 
				"	inner join explain_plan_operator_workers as EPOW on SUB_EPP.id_explain_plan = EPOW.id_explain_plan\n" + 
				"		and SUB_EPP.parent_id_explain_plan_property = EPOW.id_explain_plan_property\n" + 
				"	where SUB_EPP.operator_name = 'Workers'\n" + 
				"	group by EPOW.id_explain_plan, EPOW.id_explain_plan_property\n" + 
				") as WNUM\n" + 
				"on EPP.id_explain_plan = WNUM.id_explain_plan\n" + 
				"	and EPP.parent_id_explain_plan_property = WNUM.id_explain_plan_property\n" + 
				"left outer join (\n" + 
				"	select LIST_PROP.id_explain_plan, LIST_PROP.id_explain_plan_property, count(*) as num_items\n" + 
				"	from explain_plan_properties as LIST_PROP\n" + 
				"	inner join explain_plan_properties as ITEM on LIST_PROP.id_explain_plan = ITEM.id_explain_plan\n" + 
				"		and LIST_PROP.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" + 
				"	where LIST_PROP.operator_name in ('Output', 'Group Key', 'Sort Key', 'Presorted Key')\n" + 
				"	group by LIST_PROP.id_explain_plan, LIST_PROP.id_explain_plan_property\n" + 
				") as LISTNUM\n" + 
				"on EPP.id_explain_plan = LISTNUM.id_explain_plan\n" + 
				"	and EPP.id_explain_plan_property = LISTNUM.id_explain_plan_property\n" + 
				"where EPP.id_explain_plan = " + idExplainPlan + " -- id_explain_plan\n" + 
				"and (\n" + 
				"  EPP.parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" + 
				"  or (EPP.parent_id_explain_plan_property = 0 and -1 = " + intIDExplainPlanProperty + ")\n" + 
				")\n" + 
				"and EPP.operator_name not in ('Plans', 'P_CONTAINER')\n";
		if (isRoot) {
			// Hide empty structural shells; children are unioned below
			strSQL += "and EPP.operator_name not in ('Plan', 'Triggers', 'PostgreSQL Environment', 'Settings', 'Planning', 'JIT')\n" +
					"and EPP.operator_value is not null\n";
			// Flatten pg_settings / EXPLAIN Settings into the root property grid
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ", ITEM.operator_name, ITEM.operator_value\n" +
					"from explain_plan_properties as ENV\n" +
					"inner join explain_plan_properties as ITEM on ENV.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and ENV.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where ENV.id_explain_plan = " + idExplainPlan + "\n" +
					"and ENV.parent_id_explain_plan_property = 0\n" +
					"and ENV.operator_name in ('PostgreSQL Environment', 'Settings')\n" +
					"and ITEM.operator_value is not null\n";
			// Planning is a flat object of planning-phase buffers / memory (bare names; no clash on root)
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ", ITEM.operator_name, ITEM.operator_value\n" +
					"from explain_plan_properties as PLN\n" +
					"inner join explain_plan_properties as ITEM on PLN.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and PLN.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where PLN.id_explain_plan = " + idExplainPlan + "\n" +
					"and PLN.parent_id_explain_plan_property = 0\n" +
					"and PLN.operator_name = 'Planning'\n" +
					"and ITEM.operator_value is not null\n";
			// JIT: scalars under JIT, plus nested Options / Timing / Generation leaves
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  'JIT -> ' || ITEM.operator_name,\n" +
					"  ITEM.operator_value\n" +
					"from explain_plan_properties as JIT\n" +
					"inner join explain_plan_properties as ITEM on JIT.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and JIT.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where JIT.id_explain_plan = " + idExplainPlan + "\n" +
					"and JIT.parent_id_explain_plan_property = 0\n" +
					"and JIT.operator_name = 'JIT'\n" +
					"and ITEM.operator_value is not null\n";
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  'JIT -> ' || MID.operator_name || ' -> ' || ITEM.operator_name,\n" +
					"  ITEM.operator_value\n" +
					"from explain_plan_properties as JIT\n" +
					"inner join explain_plan_properties as MID on JIT.id_explain_plan = MID.id_explain_plan\n" +
					"  and JIT.id_explain_plan_property = MID.parent_id_explain_plan_property\n" +
					"inner join explain_plan_properties as ITEM on MID.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and MID.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where JIT.id_explain_plan = " + idExplainPlan + "\n" +
					"and JIT.parent_id_explain_plan_property = 0\n" +
					"and JIT.operator_name = 'JIT'\n" +
					"and ITEM.operator_value is not null\n";
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  'JIT -> ' || MID.operator_name || ' -> ' || SUB.operator_name || ' -> ' || ITEM.operator_name,\n" +
					"  ITEM.operator_value\n" +
					"from explain_plan_properties as JIT\n" +
					"inner join explain_plan_properties as MID on JIT.id_explain_plan = MID.id_explain_plan\n" +
					"  and JIT.id_explain_plan_property = MID.parent_id_explain_plan_property\n" +
					"inner join explain_plan_properties as SUB on MID.id_explain_plan = SUB.id_explain_plan\n" +
					"  and MID.id_explain_plan_property = SUB.parent_id_explain_plan_property\n" +
					"inner join explain_plan_properties as ITEM on SUB.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and SUB.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where JIT.id_explain_plan = " + idExplainPlan + "\n" +
					"and JIT.parent_id_explain_plan_property = 0\n" +
					"and JIT.operator_name = 'JIT'\n" +
					"and ITEM.operator_value is not null\n";
		}
		for (String listName : EXPRESSION_LIST_PROPERTIES) {
			if (!expandedLists.contains(listName)) {
				continue;
			}
			// Children live under the list property in explain_plan_properties (same for Output / Group Key / …)
			strSQL += "UNION ALL\n" +
					"select\n" +
					"0\n" +
					", " + propertySortKey + "\n" +
					", " + sqlLiteral(listName) + " || x'01' || printf('%010d', ITEM.id_explain_plan_property)\n" +
					", ITEM.operator_name\n" +
					"from explain_plan_properties as LIST_PROP\n" +
					"inner join explain_plan_properties as ITEM on LIST_PROP.id_explain_plan = ITEM.id_explain_plan\n" +
					"  and LIST_PROP.id_explain_plan_property = ITEM.parent_id_explain_plan_property\n" +
					"where LIST_PROP.id_explain_plan = " + idExplainPlan + "\n" +
					"and LIST_PROP.parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" +
					"and LIST_PROP.operator_name = " + sqlLiteral(listName) + "\n";
		}
		for (String groupName : SORT_GROUP_PROPERTIES) {
			if (!expandedLists.contains(groupName)) {
				continue;
			}
			// Group Count (scalar child)
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  GRP.operator_name || x'01' || printf('%010d', GRP.id_explain_plan_property)"
					+ " || x'01' || '0001' || 'Group Count',\n" +
					"  CHILD.operator_value\n" +
					"from explain_plan_properties as GRP\n" +
					"inner join explain_plan_properties as CHILD on GRP.id_explain_plan = CHILD.id_explain_plan\n" +
					"  and GRP.id_explain_plan_property = CHILD.parent_id_explain_plan_property\n" +
					"where GRP.id_explain_plan = " + idExplainPlan + "\n" +
					"and GRP.parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" +
					"and GRP.operator_name = " + sqlLiteral(groupName) + "\n" +
					"and CHILD.operator_name = 'Group Count'\n";
			// Sort Methods Used → one row, methods comma-joined (Workers-style name/value)
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  GRP.operator_name || x'01' || printf('%010d', GRP.id_explain_plan_property)"
					+ " || x'01' || '0002' || 'Sort Methods Used',\n" +
					"  group_concat(METHOD.operator_name, ', ')\n" +
					"from explain_plan_properties as GRP\n" +
					"inner join explain_plan_properties as METHODS on GRP.id_explain_plan = METHODS.id_explain_plan\n" +
					"  and GRP.id_explain_plan_property = METHODS.parent_id_explain_plan_property\n" +
					"inner join explain_plan_properties as METHOD on METHODS.id_explain_plan = METHOD.id_explain_plan\n" +
					"  and METHODS.id_explain_plan_property = METHOD.parent_id_explain_plan_property\n" +
					"where GRP.id_explain_plan = " + idExplainPlan + "\n" +
					"and GRP.parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" +
					"and GRP.operator_name = " + sqlLiteral(groupName) + "\n" +
					"and METHODS.operator_name = 'Sort Methods Used'\n" +
					"group by GRP.operator_name, GRP.id_explain_plan_property\n";
			// Flatten Sort Space Memory: Average / Peak
			strSQL += "UNION ALL\n" +
					"select 0, " + propertySortKey + ",\n" +
					"  GRP.operator_name || x'01' || printf('%010d', GRP.id_explain_plan_property)"
					+ " || x'01' || case when MEMCHILD.operator_name = 'Average Sort Space Used' then '0003' else '0004' end"
					+ " || MEMCHILD.operator_name,\n" +
					"  MEMCHILD.operator_value\n" +
					"from explain_plan_properties as GRP\n" +
					"inner join explain_plan_properties as MEM on GRP.id_explain_plan = MEM.id_explain_plan\n" +
					"  and GRP.id_explain_plan_property = MEM.parent_id_explain_plan_property\n" +
					"inner join explain_plan_properties as MEMCHILD on MEM.id_explain_plan = MEMCHILD.id_explain_plan\n" +
					"  and MEM.id_explain_plan_property = MEMCHILD.parent_id_explain_plan_property\n" +
					"where GRP.id_explain_plan = " + idExplainPlan + "\n" +
					"and GRP.parent_id_explain_plan_property = " + intIDExplainPlanProperty + "\n" +
					"and GRP.operator_name = " + sqlLiteral(groupName) + "\n" +
					"and MEM.operator_name = 'Sort Space Memory'\n" +
					"and MEMCHILD.operator_name in ('Average Sort Space Used', 'Peak Sort Space Used')\n";
		}
		if (expandWorkers) {
			// Sort under Workers, then by each worker parent (PAR.id), Worker Number first within worker
			strSQL += "UNION ALL\n" + 
				"select\n" + 
				"0\n" + 
				", 2\n" + 
				", 'Workers' || x'01' || printf('%010d', PAR.id_explain_plan_property)" +
				" || x'01' || printf('%04d', case when EPP.operator_name = 'Worker Number' then 0 else 1 end)" +
				" || EPP.operator_name\n" + 
				", EPP.operator_value\n" + 
				"from explain_plan_properties as EPP\n" + 
				"left outer join explain_plan_properties as PAR on EPP.parent_id_explain_plan_property = PAR.id_explain_plan_property\n" + 
				"  and EPP.id_explain_plan = PAR.id_explain_plan\n" + 
				"left outer join explain_plan_properties as PAR_PAR on PAR.parent_id_explain_plan_property = PAR_PAR.id_explain_plan_property\n" + 
				"  and PAR.id_explain_plan = PAR_PAR.id_explain_plan\n" + 
				"left outer join explain_plan_properties as PAR_PAR_PAR on PAR_PAR.parent_id_explain_plan_property = PAR_PAR_PAR.id_explain_plan_property \n" + 
				"  and PAR_PAR.id_explain_plan = PAR_PAR_PAR.id_explain_plan \n" + 
				"where EPP.id_explain_plan = " + idExplainPlan + " -- id_explain_plan\n" + 
				"  and PAR_PAR.parent_id_explain_plan_property = " + intIDExplainPlanProperty + " -- parent_id_explain_plan_property\n" + 
				"  and PAR_PAR.operator_name = 'Workers'\n";
		}
		strSQL += "order by 1, 2, 3\n" + 
				";";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRows = Database.rows(strSQL);
		if (jsnRows != null) {
			intNewRow = -1;
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				String operatorName = jsnRow.getString("operator_name");
				// ugly way to create a gap before each worker block
				intNewRow++;
				if (operatorName != null && operatorName.startsWith("Workers\u0001")
						&& operatorName.endsWith("Worker Number")) {
					intNewRow++;
				}
			}
			aryReturn = new String[intNewRow + 1][2];
			if (bolShowProperties == true) { System.out.println(jsnRows.size() + " rows"); } 
			intNewRow = -1;
			for (int intRow = 0; intRow < jsnRows.size(); intRow++) {
				jsnRow = (JsonObject) jsnRows.get(intRow);
				String operatorName = jsnRow.getString("operator_name");
				String operatorValue = jsnRow.getString("operator_value");
				intNewRow++;
				if (operatorName != null && operatorName.startsWith("Workers\u0001")
						&& operatorName.endsWith("Worker Number")) {
					intNewRow++;
				}
				if (operatorName != null && operatorName.indexOf('\u0001') > 0
						&& isExpressionListProperty(operatorName.substring(0, operatorName.indexOf('\u0001')))) {
					// Expanded Output / Group Key / Sort Key / Presorted Key child → Value column
					aryReturn[intNewRow][0] = null;
					aryReturn[intNewRow][1] = operatorValue;
				} else if (operatorName != null && operatorName.indexOf('\u0001') > 0
						&& isSortGroupProperty(operatorName.substring(0, operatorName.indexOf('\u0001')))) {
					// Strip: GroupName + SOH + 10-digit id + SOH + 4-digit order + field name
					int secondSoh = operatorName.indexOf('\u0001', operatorName.indexOf('\u0001') + 1);
					aryReturn[intNewRow][0] = "  " + operatorName.substring(secondSoh + 5);
					aryReturn[intNewRow][1] = operatorValue;
				} else if (operatorName != null && operatorName.startsWith("Workers\u0001")) {
					// Strip sort prefix: Workers + SOH + 10-digit parent id + SOH + 4-digit order
					int secondSoh = operatorName.indexOf('\u0001', operatorName.indexOf('\u0001') + 1);
					aryReturn[intNewRow][0] = "  " + operatorName.substring(secondSoh + 5);
					aryReturn[intNewRow][1] = operatorValue;
				} else {
					aryReturn[intNewRow][0] = operatorName;
					// Existing plans may still have Postgres outer parens from before ingest normalize.
					if (ExplainTextPlanConverter.isPlanExpressionProperty(operatorName)) {
						operatorValue = ExplainTextPlanConverter.normalizePlanExpression(operatorValue);
					}
					aryReturn[intNewRow][1] = operatorValue;
				}
			}
			//return aryReturn;
		}
		
		//if (bolShowProperties == true) { System.out.println(strReturnString); }
		return aryReturn;
		//return null;
	}

	/** Calculated Properties grid rows plus matching diagram red-highlight flags. */
	public static final class OperatorCalculatedProperties {
		public final Object[][] rows;
		public final boolean[] highlights;

		public OperatorCalculatedProperties(Object[][] rows, boolean[] highlights) {
			this.rows = rows != null ? rows : new Object[0][2];
			this.highlights = highlights != null ? highlights : new boolean[this.rows.length];
		}
	}

	private static final class CalculatedRowsBuilder {
		private final ArrayList<Object[]> rows = new ArrayList<>();
		private final ArrayList<Boolean> highlights = new ArrayList<>();

		void add(String name, String value, boolean highlight) {
			rows.add(new Object[] { name, value });
			highlights.add(Boolean.valueOf(highlight));
		}

		void blank() {
			if (rows.isEmpty()) {
				return;
			}
			Object[] last = rows.get(rows.size() - 1);
			if (last[0] == null && last[1] == null) {
				return;
			}
			rows.add(new Object[] { null, null });
			highlights.add(Boolean.FALSE);
		}

		OperatorCalculatedProperties build() {
			if (rows.isEmpty()) {
				return new OperatorCalculatedProperties(new Object[0][2], new boolean[0]);
			}
			Object[][] out = new Object[rows.size()][2];
			boolean[] flags = new boolean[rows.size()];
			for (int i = 0; i < rows.size(); i++) {
				out[i] = rows.get(i);
				flags[i] = highlights.get(i).booleanValue();
			}
			return new OperatorCalculatedProperties(out, flags);
		}
	}

	/**
	 * PEPS-derived metrics for the Properties panel (below EXPLAIN keys),
	 * including parallel-leader and per-worker breakdowns when present.
	 * Participant mass / rows / time-diff rows carry diagram red-highlight
	 * flags. Ratios use {@code N:1} / {@code 1:N}, {@code 1:1 (equal)}, or
	 * {@code ∞} when the estimated side is zero.
	 */
	public OperatorCalculatedProperties getOperatorCalculatedProperties(int intIDExplainPlanProperty) {
		if (idExplainPlan == null) {
			return new OperatorCalculatedProperties(new Object[0][2], new boolean[0]);
		}
		String strSQL = "select\n"
				+ "  EPOA.node_type\n"
				+ ", EPOA.total_cost\n"
				+ ", EPOA.exclusive_cost\n"
				+ ", EPOA.exclusive_time_ms\n"
				+ ", EPOA.difference_time_ms\n"
				+ ", EPOA.actual_rows\n"
				+ ", EPOA.plan_rows\n"
				+ ", EPOA.total_actual_rows\n"
				+ ", EPOA.total_estimated_rows\n"
				+ ", EPOA.actual_data_size_bytes\n"
				+ ", EPOA.estimated_data_size_bytes\n"
				+ ", EPOA.cost_highlight_1\n"
				+ ", EPOA.cost_highlight_2\n"
				+ ", EPOA.exclusive_time_highlight_1\n"
				+ ", EPOA.exclusive_time_highlight_2\n"
				+ ", EPOA.heap_fetches\n"
				+ ", EPOA.rows_removed_by_filter\n"
				+ ", EPOA.rows_removed_by_join_filter\n"
				+ ", EPOA.total_rows_removed_by_filter\n"
				+ ", EPOA.total_rows_removed_by_join_filter\n"
				+ ", EPOA.total_rows_removed_by_index_recheck\n"
				+ ", EPOA.warning_tags\n"
				+ ", EPOA.parallel_leader_exclusive_time_ms\n"
				+ ", EPOA.parallel_leader_difference_time_ms\n"
				+ ", EPOA.parallel_leader_actual_rows\n"
				+ ", EPOA.parallel_leader_actual_data_size_bytes\n"
				+ ", EPOA.parallel_leader_difference_time_highlight\n"
				+ ", EPOA.parallel_leader_actual_rows_highlight\n"
				+ ", EPOA.parallel_leader_actual_data_size_highlight\n"
				+ ", EPOA.exact_actual_worker_count\n"
				+ ", EPGV.max_total_cost\n"
				+ ", EPGV.execution_time_ms\n"
				+ "from explain_plan_operator_annotations as EPOA\n"
				+ "left join explain_plan_generated_values as EPGV\n"
				+ "  on EPGV.id_explain_plan = EPOA.id_explain_plan\n"
				+ "where EPOA.id_explain_plan = " + idExplainPlan + "\n"
				+ "and EPOA.id_explain_plan_property = " + intIDExplainPlanProperty + "\n";
		JsonObject row = Database.row(strSQL);
		if (row == null) {
			return new OperatorCalculatedProperties(new Object[0][2], new boolean[0]);
		}
		String nodeType = blankIfNullish(row.getString("node_type"));
		Double exclusiveTimeMs = toDouble(row.get("exclusive_time_ms"));
		Double differenceTimeMs = toDouble(row.get("difference_time_ms"));
		Double totalActualRows = toDouble(row.get("total_actual_rows"));
		Double totalEstimatedRows = toDouble(row.get("total_estimated_rows"));
		Double actualDataSizeBytes = toDouble(row.get("actual_data_size_bytes"));
		Double estimatedDataSizeBytes = toDouble(row.get("estimated_data_size_bytes"));
		Double executionTimeMs = toDouble(row.get("execution_time_ms"));
		String minBasis = Database.loadWarningMinBasis();
		boolean actualDependentEnabled = !OperatorWarnings.isEstimateBasis(minBasis);
		boolean enoughRows = OperatorWarnings.meetsMinCalculated(
				minBasis, Database.loadWarningMinMetric(),
				totalActualRows, actualDataSizeBytes, totalEstimatedRows, estimatedDataSizeBytes,
				Database.loadWarningMinActualRows(), Database.loadWarningMinMassUnit());
		boolean costWarn = enoughRows && OperatorWarnings.warnCostAmongTop(
				toDouble(row.get("cost_percentage_string")), loadPlanCostPercents(),
				Database.loadWarningCostTopN());
		boolean timeWarn = enoughRows && OperatorWarnings.warnTimeAmongTop(
				toDouble(row.get("exclusive_time_percentage_string")), loadPlanTimePercents(),
				Database.loadWarningTimeTopN());
		boolean rowsWarn = actualDependentEnabled && enoughRows
				&& (OperatorWarnings.METRIC_MASS.equals(Database.loadWarningRatioMetric())
				? OperatorWarnings.warnEstimateRatio(actualDataSizeBytes, estimatedDataSizeBytes,
						Database.loadWarningRowsFactor())
				: OperatorWarnings.warnRows(
						toDouble(row.get("actual_rows")), toDouble(row.get("plan_rows")),
						Database.loadWarningRowsFactor()));
		Double removedRevised = OperatorWarnings.primaryRemovedRevised(
				toDouble(row.get("total_rows_removed_by_filter")),
				toDouble(row.get("total_rows_removed_by_join_filter")),
				toDouble(row.get("total_rows_removed_by_index_recheck")));
		boolean filterWarn = actualDependentEnabled && enoughRows
				&& OperatorWarnings.warnFilterPercent(
				Database.loadWarningFilterMetric(), removedRevised, totalActualRows, actualDataSizeBytes,
				Database.loadWarningFilterPercent());
		Double heapFetches = toDouble(row.get("heap_fetches"));
		Double heapPct = OperatorWarnings.heapFetchPercent(
				heapFetches,
				toDouble(row.get("actual_rows")),
				toDouble(row.get("rows_removed_by_filter")),
				toDouble(row.get("rows_removed_by_join_filter")));
		boolean heapWarn = actualDependentEnabled && enoughRows && OperatorWarnings.warnHeap(
				heapFetches,
				toDouble(row.get("actual_rows")),
				toDouble(row.get("rows_removed_by_filter")),
				toDouble(row.get("rows_removed_by_join_filter")),
				Database.loadWarningHeapPercent());
		// Prefer stored diagram chips so Warnings matches icons exactly (same order).
		String warningWords = OperatorWarnings.formatWarningWordsFromTags(row.getString("warning_tags"));
		if (warningWords.isEmpty()) {
			warningWords = OperatorWarnings.formatWarningWords(
					timeWarn, costWarn, rowsWarn, filterWarn, heapWarn);
		}
		// Match diagram north Cost % (PEV2): exclusive_cost / max(total_cost), not
		// inclusive total_cost / sum(all totals).
		Double exclusiveCost = toDouble(row.get("exclusive_cost"));
		Double totalCost = toDouble(row.get("total_cost"));
		Double costPercent = Pev2Metrics.costPercentOfPlan(
				exclusiveCost, totalCost, toDouble(row.get("max_total_cost")));
		// Same numerator as Cost % (exclusive, else inclusive Total Cost).
		Double operatorCost = exclusiveCost != null ? exclusiveCost : totalCost;

		CalculatedRowsBuilder rows = new CalculatedRowsBuilder();
		if (!warningWords.isEmpty()) {
			rows.add("Warnings", warningWords, true);
		}
		appendCalculatedCost(rows, "Operator cost", operatorCost, costWarn);
		appendCalculatedPercentOfHundred(rows, "Cost %", costPercent, costWarn);
		appendCalculatedElapsed(rows, "Operator time", exclusiveTimeMs, timeWarn);
		appendCalculatedPercent(rows, "Operator time %", exclusiveTimeMs, executionTimeMs, timeWarn);
		appendCalculatedElapsed(rows, "Time difference", differenceTimeMs, false);
		appendCalculatedPercent(rows, "Time difference %", differenceTimeMs, executionTimeMs, false);
		// Absolute values shown on the diagram (Line Thickness modes); ratios alone
		// left mass/rows looking "missing" from Calculated Properties.
		boolean rowsEstimateExcessive = Pev2Metrics.isExcessiveEstimateMismatch(
				totalActualRows, totalEstimatedRows) || rowsWarn;
		boolean massEstimateExcessive = Pev2Metrics.isExcessiveEstimateMismatch(
				actualDataSizeBytes, estimatedDataSizeBytes);
		appendCalculatedRows(rows, "Actual rows", totalActualRows, rowsEstimateExcessive);
		appendCalculatedRows(rows, "Estimated rows", totalEstimatedRows, rowsEstimateExcessive);
		appendCalculatedRatio(rows, "Actual vs estimated rows ratio",
				totalActualRows, totalEstimatedRows, rowsEstimateExcessive);
		Double filterPct = OperatorWarnings.filterRemovedPercent(removedRevised, totalActualRows);
		if (filterPct != null) {
			appendCalculatedPercentOfHundred(rows, "Rows removed by filter %", filterPct, filterWarn);
		}
		appendCalculatedBytes(rows, "Actual mass", actualDataSizeBytes, massEstimateExcessive);
		appendCalculatedBytes(rows, "Estimated mass", estimatedDataSizeBytes, massEstimateExcessive);
		appendCalculatedRatio(rows, "Actual vs estimated mass ratio",
				actualDataSizeBytes, estimatedDataSizeBytes, massEstimateExcessive);
		if (heapFetches != null) {
			appendCalculatedRows(rows, "Heap fetches", heapFetches, heapWarn);
			if (heapPct != null && !heapPct.isInfinite()) {
				appendCalculatedPercentOfHundred(rows, "Heap fetch %", heapPct, heapWarn);
			}
		}

		Integer exactWorkerCount = parseAnnotationInt(row.get("exact_actual_worker_count"));
		boolean hasWorkers = exactWorkerCount != null && exactWorkerCount.intValue() > 0;
		if (hasWorkers) {
			appendCalculatedParticipant(rows, calculatedParticipantLabel(nodeType, "parallel leader"),
					toDouble(row.get("parallel_leader_exclusive_time_ms")), exclusiveTimeMs, false,
					toDouble(row.get("parallel_leader_difference_time_ms")), differenceTimeMs,
					isHighlightFlag(row.get("parallel_leader_difference_time_highlight")),
					toDouble(row.get("parallel_leader_actual_rows")), totalActualRows,
					isHighlightFlag(row.get("parallel_leader_actual_rows_highlight")),
					toDouble(row.get("parallel_leader_actual_data_size_bytes")), actualDataSizeBytes,
					isHighlightFlag(row.get("parallel_leader_actual_data_size_highlight")));
		}

		strSQL = "select\n"
				+ "  worker_number\n"
				+ ", exclusive_time_ms\n"
				+ ", difference_time_ms\n"
				+ ", actual_rows\n"
				+ ", actual_loops\n"
				+ ", actual_data_size_bytes\n"
				+ ", difference_time_highlight_1\n"
				+ ", actual_rows_highlight_1\n"
				+ ", actual_data_size_highlight_1\n"
				+ "from explain_plan_operator_workers\n"
				+ "where id_explain_plan = " + idExplainPlan + "\n"
				+ "and id_explain_plan_property = " + intIDExplainPlanProperty + "\n"
				+ "order by worker_number\n";
		JsonArray workerRows = Database.rows(strSQL);
		if (workerRows != null) {
			for (int i = 0; i < workerRows.size(); i++) {
				JsonObject worker = (JsonObject) workerRows.get(i);
				Object workerNumber = worker.get("worker_number");
				String workerSuffix = "Worker #" + (workerNumber == null ? "?" : String.valueOf(workerNumber));
				Double workerRevisedRows = Pev2Metrics.revisedRows(
						toDouble(worker.get("actual_rows")), toDouble(worker.get("actual_loops")));
				appendCalculatedParticipant(rows, calculatedParticipantLabel(nodeType, workerSuffix),
						toDouble(worker.get("exclusive_time_ms")), exclusiveTimeMs, false,
						toDouble(worker.get("difference_time_ms")), differenceTimeMs,
						isHighlightFlag(worker.get("difference_time_highlight_1")),
						workerRevisedRows, totalActualRows,
						isHighlightFlag(worker.get("actual_rows_highlight_1")),
						toDouble(worker.get("actual_data_size_bytes")), actualDataSizeBytes,
						isHighlightFlag(worker.get("actual_data_size_highlight_1")));
			}
		}

		return rows.build();
	}

	private static boolean isHighlightFlag(Object raw) {
		Integer flag = parseAnnotationInt(raw);
		return flag != null && flag.intValue() == 1;
	}

	private static String calculatedParticipantLabel(String nodeType, String role) {
		if (nodeType == null || nodeType.isEmpty()) {
			return role.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + role.substring(1);
		}
		return nodeType + " " + role;
	}

	/**
	 * Node Type only for Properties column headers (no Join Type suffix), e.g.
	 * {@code Nested Loop} → header {@code Nested Loop Property}.
	 */
	public String getOperatorDisplayTitle(int intIDExplainPlanProperty) {
		if (idExplainPlan == null) {
			return "";
		}
		JsonObject row = Database.row(
				"select node_type from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property = " + intIDExplainPlanProperty + "\n");
		if (row == null) {
			return "";
		}
		return formatOperatorDisplayTitle(blankIfNullish(row.getString("node_type")));
	}

	/** @return EXPLAIN {@code Node Type} text, or empty if missing. */
	static String formatOperatorDisplayTitle(String nodeType) {
		return nodeType == null ? "" : nodeType.trim();
	}

	/** Column header for the Property side, e.g. {@code Nested Loop Property}. */
	public static String propertyColumnHeaderForOperator(String nodeType) {
		return propertyColumnHeaderForOperator(-1, nodeType);
	}

	/**
	 * Column header with dense diagram number, e.g. {@code (9) Seq Scan Property}.
	 * {@code displayNumber} ≤ 0 omits the {@code (n)} prefix (root / unknown).
	 */
	public static String propertyColumnHeaderForOperator(int displayNumber, String nodeType) {
		String title = formatOperatorDisplayTitle(nodeType);
		String prefix = displayNumber > 0 ? "(" + displayNumber + ") " : "";
		if (title.isEmpty()) {
			return displayNumber > 0 ? "(" + displayNumber + ") Property" : "Property";
		}
		return prefix + title + " Property";
	}

	/**
	 * HTML description for the Properties panel (between the option checkboxes
	 * and the property grid). Empty when no description is available. Operator
	 * names are wrapped in {@code <b>} for the panel to render bold.
	 * <p>
	 * Blurbs follow pev/pev2 {@code NODE_DESCRIPTIONS}, rewritten to name the
	 * concrete objects this plan node references (children, relations, indexes,
	 * keys, conditions).
	 *
	 * <p><b>Description convention</b>
	 * <ol>
	 * <li>Lead with mechanism + named objects (strip outer parens on Filter/Cond).</li>
	 * <li><b>Sources</b> (heap/index/values/CTE/function/foreign scans): name the
	 *     object and any Filter / Cond. Seq Scan with no Filter uses
	 *     {@code reads and emits all data in …}; with a Filter it names read/emit
	 *     row totals (actual+removed → emit) and the Filter. Index Scan / Index Only
	 *     keep a named Output emit list. Bitmap Index Scan notes that row count is
	 *     shown when Mass is selected because it emits bitmaps (Plan Width = 0), so
	 *     mass cannot be calculated.</li>
	 * <li><b>Combiners</b> (joins, Gather, Append, Sort, Hash, Memoize, …): mechanism
	 *     only.</li>
	 * <li><b>Projectors / writers</b> (Aggregate, WindowAgg, Result, ModifyTable):
	 *     mechanism; named Output only when projection is the point.</li>
	 * </ol>
	 */
	public String getOperatorDescription(int intIDExplainPlanProperty) {
		if (idExplainPlan == null || intIDExplainPlanProperty < 0) {
			return "";
		}
		JsonObject row = Database.row(
				"select node_type, join_type, strategy, parallel_aware\n"
						+ ", relation_name, alias, index_name, cte_name\n"
						+ ", hash_cond, merge_cond, index_cond, filter, recheck_cond\n"
						+ ", one_time_filter, function_call, sampling_method\n"
						+ ", operation, command, subplan_name\n"
						+ ", workers_planned, workers_launched\n"
						+ ", cache_key, hash_batches, sort_space_type, storage\n"
						+ ", parent_id_explain_plan_property\n"
						+ ", total_actual_rows, total_estimated_rows\n"
						+ ", actual_data_size_bytes, estimated_data_size_bytes\n"
						+ ", total_actual_rows_is_exact, total_actual_mass_is_exact\n"
						+ ", total_rows_removed_by_filter, total_rows_removed_by_filter_is_exact\n"
						+ ", heap_fetches, actual_loops\n"
						+ ", coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property = " + intIDExplainPlanProperty + "\n");
		if (row == null) {
			return "";
		}
		String nodeType = blankIfNullish(row.getString("node_type"));
		String strategy = blankIfNullish(row.getString("strategy"));
		String catalogKey = descriptionCatalogKey(nodeType, strategy);
		if (catalogKey.isEmpty()) {
			return "";
		}
		String title = descriptionDisplayTitle(row);
		String titleBold = boldHtml(title);
		switch (catalogKey) {
		case "NESTED LOOP":
			return describeNestedLoop(intIDExplainPlanProperty, titleBold, row);
		case "HASH JOIN":
			return describeHashJoin(intIDExplainPlanProperty, titleBold, row);
		case "MERGE JOIN":
			return describeMergeJoin(intIDExplainPlanProperty, titleBold, row);
		case "HASH":
			return describeHash(intIDExplainPlanProperty, titleBold, row);
		case "SEQ SCAN":
			return describeSeqScan(intIDExplainPlanProperty, titleBold, row);
		case "INDEX SCAN":
			return describeIndexScan(intIDExplainPlanProperty, titleBold, row, false);
		case "INDEX ONLY SCAN":
			return describeIndexScan(intIDExplainPlanProperty, titleBold, row, true);
		case "BITMAP HEAP SCAN":
			return describeBitmapHeapScan(intIDExplainPlanProperty, titleBold, row);
		case "BITMAP INDEX SCAN":
			return describeBitmapIndexScan(titleBold, row);
		case "CTE SCAN":
			return describeCteScan(intIDExplainPlanProperty, titleBold, row);
		case "SORT":
			return describeSort(intIDExplainPlanProperty, titleBold, row);
		case "INCREMENTAL SORT":
			return describeIncrementalSort(intIDExplainPlanProperty, titleBold);
		case "AGGREGATE":
			return describeAggregate(intIDExplainPlanProperty, titleBold, row, false);
		case "HASHAGGREGATE":
			return describeAggregate(intIDExplainPlanProperty, titleBold, row, true);
		case "GROUP":
			return describeGroup(intIDExplainPlanProperty, titleBold);
		case "LIMIT":
			return describeLimit(intIDExplainPlanProperty, titleBold);
		case "MEMOIZE":
			return describeMemoize(intIDExplainPlanProperty, titleBold, row);
		case "GATHER":
			return describeGather(intIDExplainPlanProperty, titleBold, row, false);
		case "GATHER MERGE":
			return describeGather(intIDExplainPlanProperty, titleBold, row, true);
		case "MATERIALIZE":
			return describeMaterialize(intIDExplainPlanProperty, titleBold, row);
		case "APPEND":
			return describeAppend(intIDExplainPlanProperty, titleBold, false);
		case "MERGE APPEND":
			return describeAppend(intIDExplainPlanProperty, titleBold, true);
		case "UNIQUE":
			return describeUnique(intIDExplainPlanProperty, titleBold);
		case "RESULT":
			return describeResult(intIDExplainPlanProperty, titleBold, row);
		case "WINDOWAGG":
			return describeWindowAgg(intIDExplainPlanProperty, titleBold);
		case "SAMPLE SCAN":
			return describeSampleScan(intIDExplainPlanProperty, titleBold, row);
		case "SUBQUERY SCAN":
			return describeSubqueryScan(intIDExplainPlanProperty, titleBold, row);
		case "MODIFYTABLE":
			return describeModifyTable(intIDExplainPlanProperty, titleBold, row);
		case "SETOP":
			return describeSetOp(intIDExplainPlanProperty, titleBold, row);
		case "BITMAPAND":
			return describeBitmapCombine(intIDExplainPlanProperty, titleBold, "AND");
		case "BITMAPOR":
			return describeBitmapCombine(intIDExplainPlanProperty, titleBold, "OR");
		case "PROJECTSET":
			return describeProjectSet(intIDExplainPlanProperty, titleBold);
		case "RECURSIVE UNION":
			return describeRecursiveUnion(intIDExplainPlanProperty, titleBold);
		case "LOCKROWS":
			return describeLockRows(intIDExplainPlanProperty, titleBold);
		case "VALUES SCAN":
			return describeValuesScan(intIDExplainPlanProperty, titleBold, row);
		case "WORKTABLE SCAN":
			return describeWorkTableScan(intIDExplainPlanProperty, titleBold, row);
		case "NAMED TUPLESTORE SCAN":
			return describeNamedTuplestoreScan(intIDExplainPlanProperty, titleBold, row);
		case "TID SCAN":
			return describeTidScan(intIDExplainPlanProperty, titleBold, row, false);
		case "TID RANGE SCAN":
			return describeTidScan(intIDExplainPlanProperty, titleBold, row, true);
		case "FUNCTION SCAN":
			return describeFunctionScan(intIDExplainPlanProperty, titleBold, row);
		case "TABLE FUNCTION SCAN":
			return describeTableFunctionScan(intIDExplainPlanProperty, titleBold, row);
		case "FOREIGN SCAN":
			return describeForeignOrCustomScan(intIDExplainPlanProperty, titleBold, row, false);
		case "CUSTOM SCAN":
			return describeForeignOrCustomScan(intIDExplainPlanProperty, titleBold, row, true);
		default:
			return "";
		}
	}

	/**
	 * Catalog key for Properties descriptions (pev/pev2 plus PEPS operators),
	 * or empty when this node type has no description.
	 */
	static String descriptionCatalogKey(String nodeType, String strategy) {
		if (nodeType == null || nodeType.isBlank()) {
			return "";
		}
		String t = nodeType.trim().replaceAll("\\s+", " ");
		java.util.regex.Matcher parallel = java.util.regex.Pattern.compile("(?i)^Parallel\\s+(.+)$").matcher(t);
		if (parallel.matches()) {
			t = parallel.group(1).trim();
		}
		if (t.matches("(?i)^HashAggregate$")
				|| (t.equalsIgnoreCase("Aggregate") && strategy != null
						&& strategy.equalsIgnoreCase("Hashed"))) {
			return "HASHAGGREGATE";
		}
		if (t.matches("(?i)^(Group|Mixed)Aggregate$")
				|| t.matches("(?i)^(Partial|Finalize)\\s+(Hash|Group|Mixed)?\\s*Aggregate$")
				|| t.equalsIgnoreCase("Aggregate")) {
			return "AGGREGATE";
		}
		java.util.regex.Matcher nested = java.util.regex.Pattern
				.compile("(?i)^Nested Loop(?:\\s+(Inner|Left|Right|Full|Semi|Anti))?\\s*(?:Join)?$")
				.matcher(t);
		if (nested.matches() || t.equalsIgnoreCase("Nested Loop")) {
			return "NESTED LOOP";
		}
		java.util.regex.Matcher hashJoin = java.util.regex.Pattern
				.compile("(?i)^Hash(?:\\s+(Inner|Left|Right|Full|Semi|Anti))?\\s+Join$")
				.matcher(t);
		if (hashJoin.matches() || t.equalsIgnoreCase("Hash Join")) {
			return "HASH JOIN";
		}
		java.util.regex.Matcher mergeJoin = java.util.regex.Pattern
				.compile("(?i)^Merge(?:\\s+(Inner|Left|Right|Full|Semi|Anti))?\\s+Join$")
				.matcher(t);
		if (mergeJoin.matches() || t.equalsIgnoreCase("Merge Join")) {
			return "MERGE JOIN";
		}
		if (t.equalsIgnoreCase("Hash")) {
			return "HASH";
		}
		if (t.equalsIgnoreCase("Seq Scan")) {
			return "SEQ SCAN";
		}
		if (t.equalsIgnoreCase("Index Scan")) {
			return "INDEX SCAN";
		}
		if (t.equalsIgnoreCase("Index Only Scan")) {
			return "INDEX ONLY SCAN";
		}
		if (t.equalsIgnoreCase("Bitmap Heap Scan")) {
			return "BITMAP HEAP SCAN";
		}
		if (t.equalsIgnoreCase("Bitmap Index Scan")) {
			return "BITMAP INDEX SCAN";
		}
		if (t.equalsIgnoreCase("CTE Scan") || t.equalsIgnoreCase("With CTE")) {
			return "CTE SCAN";
		}
		if (t.equalsIgnoreCase("Incremental Sort")) {
			return "INCREMENTAL SORT";
		}
		if (t.equalsIgnoreCase("Sort")) {
			return "SORT";
		}
		if (t.equalsIgnoreCase("Group")) {
			return "GROUP";
		}
		if (t.equalsIgnoreCase("Limit")) {
			return "LIMIT";
		}
		if (t.equalsIgnoreCase("Memoize")) {
			return "MEMOIZE";
		}
		if (t.equalsIgnoreCase("Gather")) {
			return "GATHER";
		}
		if (t.equalsIgnoreCase("Gather Merge")) {
			return "GATHER MERGE";
		}
		if (t.equalsIgnoreCase("Materialize")) {
			return "MATERIALIZE";
		}
		if (t.equalsIgnoreCase("Append")) {
			return "APPEND";
		}
		if (t.equalsIgnoreCase("Merge Append")) {
			return "MERGE APPEND";
		}
		if (t.equalsIgnoreCase("Unique")) {
			return "UNIQUE";
		}
		if (t.equalsIgnoreCase("Result")) {
			return "RESULT";
		}
		if (t.equalsIgnoreCase("WindowAgg")) {
			return "WINDOWAGG";
		}
		if (t.equalsIgnoreCase("Sample Scan")) {
			return "SAMPLE SCAN";
		}
		if (t.equalsIgnoreCase("Subquery Scan")) {
			return "SUBQUERY SCAN";
		}
		if (t.equalsIgnoreCase("ModifyTable")
				|| t.equalsIgnoreCase("Insert")
				|| t.equalsIgnoreCase("Update")
				|| t.equalsIgnoreCase("Delete")
				|| t.equalsIgnoreCase("Merge")) {
			return "MODIFYTABLE";
		}
		if (t.equalsIgnoreCase("SetOp")) {
			return "SETOP";
		}
		if (t.equalsIgnoreCase("BitmapAnd")) {
			return "BITMAPAND";
		}
		if (t.equalsIgnoreCase("BitmapOr")) {
			return "BITMAPOR";
		}
		if (t.equalsIgnoreCase("ProjectSet")) {
			return "PROJECTSET";
		}
		if (t.equalsIgnoreCase("Recursive Union")) {
			return "RECURSIVE UNION";
		}
		if (t.equalsIgnoreCase("LockRows")) {
			return "LOCKROWS";
		}
		if (t.equalsIgnoreCase("Values Scan")) {
			return "VALUES SCAN";
		}
		if (t.equalsIgnoreCase("WorkTable Scan")) {
			return "WORKTABLE SCAN";
		}
		if (t.equalsIgnoreCase("Named Tuplestore Scan")) {
			return "NAMED TUPLESTORE SCAN";
		}
		if (t.equalsIgnoreCase("Tid Scan") || t.equalsIgnoreCase("TID Scan")) {
			return "TID SCAN";
		}
		if (t.equalsIgnoreCase("Tid Range Scan") || t.equalsIgnoreCase("TID Range Scan")) {
			return "TID RANGE SCAN";
		}
		if (t.equalsIgnoreCase("Function Scan")) {
			return "FUNCTION SCAN";
		}
		if (t.equalsIgnoreCase("Table Function Scan")) {
			return "TABLE FUNCTION SCAN";
		}
		if (t.equalsIgnoreCase("Foreign Scan")) {
			return "FOREIGN SCAN";
		}
		if (t.equalsIgnoreCase("Custom Scan")) {
			return "CUSTOM SCAN";
		}
		return "";
	}

	private String descriptionDisplayTitle(JsonObject row) {
		String nodeType = blankIfNullish(row.getString("node_type"));
		String title = displayNodeTypeName(nodeType);
		if (title.isEmpty()) {
			return "node";
		}
		if (!isTextNativeNodeTypeLabel(nodeType) && isTruthyFlag(row.get("parallel_aware"))
				&& !title.regionMatches(true, 0, "Parallel ", 0, 9)) {
			return "Parallel " + title;
		}
		return title;
	}

	private String describeNestedLoop(int id, String titleBold, JsonObject row) {
		String outer = joinChildLabel(id, "Outer", "the outer loop");
		String inner = joinChildLabel(id, "Inner", "the inner loop");
		if (outer.isEmpty()) {
			outer = "the outer loop";
		}
		if (inner.isEmpty()) {
			inner = "the inner loop";
		}
		return "This " + titleBold + " joins two inputs by looping through every row from "
				+ outer + " and looking for a match in " + inner + ".";
	}

	private String describeHashJoin(int id, String titleBold, JsonObject row) {
		String outer = joinChildLabel(id, "Outer", "the outer input");
		String inner = joinChildLabel(id, "Inner", "the inner input");
		if (outer.isEmpty()) {
			outer = "the outer input";
		}
		if (inner.isEmpty()) {
			inner = "the inner input";
		}
		String cond = blankIfNullish(row.getString("hash_cond")).trim();
		String place = hashJoinLookupPlace(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" joins two inputs by creating ")
				.append("in-memory".equals(place) ? "an in-memory" : "a disk")
				.append(" lookup structure to find matching rows");
		sb.append(": ").append(outer).append(" with ").append(inner);
		if (!cond.isEmpty()) {
			sb.append(" that matches the ").append(boldHtml("Hash Cond")).append(" ")
					.append(boldHtml(truncatePlanText(cond, 25)));
		}
		sb.append(".");
		return sb.toString();
	}

	/** Keep at most {@code max} characters; longer text ends with {@code  ...}. */
	static String truncatePlanText(String text, int max) {
		if (text == null || text.length() <= max) {
			return text == null ? "" : text;
		}
		return text.substring(0, max) + " ...";
	}

	/**
	 * Hash Join spills when its Hash child uses more than one batch
	 * ({@code Hash Batches} / {@code Batches} &gt; 1). Otherwise treat as in-memory.
	 */
	private String hashJoinLookupPlace(int hashJoinPropertyId) {
		JsonObject hash = Database.row(
				"select hash_batches\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + hashJoinPropertyId + "\n"
						+ "and lower(coalesce(node_type, '')) = 'hash'\n"
						+ "order by y_cart, id_explain_plan_property limit 1");
		Double batches = hash == null ? null : toDouble(hash.get("hash_batches"));
		if (batches == null) {
			JsonObject self = Database.row(
					"select hash_batches\n"
							+ "from explain_plan_operator_annotations\n"
							+ "where id_explain_plan = " + idExplainPlan + "\n"
							+ "and id_explain_plan_property = " + hashJoinPropertyId);
			batches = self == null ? null : toDouble(self.get("hash_batches"));
		}
		if (batches != null && Double.isFinite(batches.doubleValue()) && batches.doubleValue() > 1.0d) {
			return "disk";
		}
		return "in-memory";
	}

	private String describeMergeJoin(int id, String titleBold, JsonObject row) {
		String outer = joinChildLabel(id, "Outer", "the outer input");
		String inner = joinChildLabel(id, "Inner", "the inner input");
		if (outer.isEmpty()) {
			outer = "the outer input";
		}
		if (inner.isEmpty()) {
			inner = "the inner input";
		}
		String cond = planExpr(row.getString("merge_cond"));
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" merges ").append(outer)
				.append(" and ").append(inner);
		if (!cond.isEmpty()) {
			sb.append(" that matches ").append(boldHtml(cond));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeHash(int id, String titleBold, JsonObject row) {
		String child = firstChildLabel(id);
		String parentJoin = parentOperatorLabel(row, "%Hash Join%");
		String place = hashNodeLookupPlace(row);
		StringBuilder normal = new StringBuilder();
		normal.append("creates ")
				.append("in-memory".equals(place) ? "an in-memory" : "a disk")
				.append(" lookup structure from");
		if (!child.isEmpty()) {
			normal.append(" ").append(child);
		} else {
			normal.append(" its input");
		}
		if (!parentJoin.isEmpty()) {
			normal.append(" for ").append(parentJoin);
		} else {
			normal.append(" for ").append(boldHtml("Hash Join"));
		}
		if (isNeverExecutedLoops(row.get("actual_loops"))) {
			return "Normally, this " + titleBold + " " + normal
					+ ", but since Actual Loops = 0, the operator was never executed.";
		}
		return "This " + titleBold + " " + normal + ".";
	}

	/** Hash spills when {@code Hash Batches} / {@code Batches} &gt; 1; otherwise in-memory. */
	private String hashNodeLookupPlace(JsonObject row) {
		Double batches = toDouble(row.get("hash_batches"));
		if (batches != null && Double.isFinite(batches.doubleValue()) && batches.doubleValue() > 1.0d) {
			return "disk";
		}
		return "in-memory";
	}

	/**
	 * Unfiltered: {@code reads and emits all data in <rel>}. Filtered: names
	 * read count (actual + rows removed when known) and emit count with the
	 * Filter; uses {@code ~} when counts are estimated or multi-loop averages.
	 */
	private String describeSeqScan(int id, String titleBold, JsonObject row) {
		String rel = relationOrAlias(row);
		String filter = planExpr(row.getString("filter"));
		boolean never = isNeverExecutedLoops(row.get("actual_loops"));
		String body = seqScanBody(rel, filter, row, never);
		if (never) {
			return "Normally, this " + titleBold + " " + body
					+ ", but since Actual Loops = 0, the operator was never executed.";
		}
		return "This " + titleBold + " " + body + ".";
	}

	private String seqScanBody(String rel, String filter, JsonObject row, boolean never) {
		if (filter == null || filter.isEmpty()) {
			StringBuilder body = new StringBuilder("reads and emits all data");
			if (!rel.isEmpty()) {
				body.append(" in ").append(boldHtml(rel));
			}
			return body.toString();
		}

		Double actual = toDouble(row.get("total_actual_rows"));
		Double estimated = toDouble(row.get("total_estimated_rows"));
		Double removed = toDouble(row.get("total_rows_removed_by_filter"));
		boolean hasActual = !never && actual != null && Double.isFinite(actual.doubleValue());
		boolean hasEstimated = estimated != null && Double.isFinite(estimated.doubleValue());

		Double emit = null;
		boolean emitApprox = false;
		Double read = null;
		boolean readApprox = false;
		if (hasActual) {
			boolean actualExact = isTruthyFlag(row.get("total_actual_rows_is_exact"));
			emit = actual;
			emitApprox = !actualExact;
			if (removed != null && Double.isFinite(removed.doubleValue()) && removed.doubleValue() > 0d) {
				read = Double.valueOf(actual.doubleValue() + removed.doubleValue());
				readApprox = !actualExact || !isTruthyFlag(row.get("total_rows_removed_by_filter_is_exact"));
			} else {
				read = actual;
				readApprox = !actualExact;
			}
		} else if (hasEstimated) {
			emit = estimated;
			read = estimated;
			emitApprox = true;
			readApprox = true;
		}

		if (emit == null || read == null) {
			StringBuilder body = new StringBuilder("reads and emits data where ")
					.append(boldHtml(filter));
			if (!rel.isEmpty()) {
				body.append(" in ").append(boldHtml(rel));
			}
			return body.toString();
		}

		StringBuilder body = new StringBuilder("reads ")
				.append(approxUnits(read.doubleValue(), readApprox));
		if (!rel.isEmpty()) {
			body.append(" from ").append(boldHtml(rel));
		}
		body.append(", and emits the ")
				.append(approxUnits(emit.doubleValue(), emitApprox))
				.append(" that match ")
				.append(boldHtml(truncatePlanText(filter, 32)));
		return body.toString();
	}

	/** {@code Utils.units} value, optionally prefixed with {@code ~}. */
	private static String approxUnits(double count, boolean approx) {
		return (approx ? "~" : "") + Utils.units(count);
	}

	/** Filter / Cond / Merge Cond / Hash Cond with outer parentheses removed. */
	private static String planExpr(String raw) {
		return blankIfNullish(ExplainTextPlanConverter.stripOuterParens(raw));
	}

	private String describeIndexScan(int id, String titleBold, JsonObject row, boolean indexOnly) {
		String rel = relationOrAlias(row);
		String index = blankIfNullish(row.getString("index_name"));
		String cond = planExpr(row.getString("index_cond"));
		String output = formatOutputColumns(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" finds rows");
		if (!rel.isEmpty()) {
			sb.append(" in ").append(boldHtml(rel));
		}
		sb.append(". It reads");
		if (!index.isEmpty()) {
			sb.append(" ").append(boldHtml(index));
		} else {
			sb.append(" an ").append(boldHtml("Index"));
		}
		if (!cond.isEmpty()) {
			sb.append(" using ").append(boldHtml(cond));
		}
		if (indexOnly) {
			appendIndexOnlyTableCheck(sb, row, output);
		} else {
			sb.append(", then it emits");
			if (!output.isEmpty()) {
				sb.append(" ").append(output);
			} else {
				sb.append(" values");
			}
			if (!rel.isEmpty()) {
				sb.append(" from ").append(boldHtml(rel));
			} else {
				sb.append(" from the table");
			}
		}
		sb.append(".");
		return sb.toString();
	}

	/**
	 * Index Only Scan returns index values. {@code Heap Fetches} (EXPLAIN ANALYZE) counts table
	 * rows read to confirm visibility, which happens where the visibility map does not mark the
	 * page all-visible. Without ANALYZE the count is unknown, so the mechanism is stated instead.
	 */
	private void appendIndexOnlyTableCheck(StringBuilder sb, JsonObject row, String output) {
		Double fetches = toDouble(row.get("heap_fetches"));
		boolean known = fetches != null && Double.isFinite(fetches.doubleValue());
		sb.append(", and returns values from the index");
		if (known && fetches.doubleValue() == 0d) {
			sb.append(" without reading the table");
		}
		if (!output.isEmpty()) {
			sb.append(" (").append(output).append(")");
		}
		if (known && fetches.doubleValue() > 0d) {
			sb.append("; it read the table to confirm that some of the matching entries are visible to this query");
		}
	}

	private String describeBitmapHeapScan(int id, String titleBold, JsonObject row) {
		String rel = relationOrAlias(row);
		String bitmapIndex = firstChildLabel(id);
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads and emits rows");
		if (!rel.isEmpty()) {
			sb.append(" in ").append(boldHtml(rel));
		}
		sb.append(" using pages from");
		if (!bitmapIndex.isEmpty()) {
			sb.append(" ").append(bitmapIndex);
		} else {
			sb.append(" ").append(boldHtml("Bitmap Index Scan"));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeBitmapIndexScan(String titleBold, JsonObject row) {
		String index = blankIfNullish(row.getString("index_name"));
		String cond = planExpr(row.getString("index_cond"));
		String parentHeap = parentOperatorLabel(row, "%Bitmap Heap Scan%");
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads");
		if (!index.isEmpty()) {
			sb.append(" ").append(boldHtml(index));
		} else {
			sb.append(" a ").append(boldHtml("Bitmap Index"));
		}
		if (!cond.isEmpty()) {
			sb.append(" using ").append(boldHtml(cond));
		}
		sb.append(" to mark matching row locations");
		if (!parentHeap.isEmpty()) {
			sb.append(" for ").append(parentHeap);
		}
		sb.append(".");
		LineThicknesses thickness = getLineThicknessBy();
		if (thickness == LineThicknesses.ACTUAL_DATA_MASS
				|| thickness == LineThicknesses.ESTIMATED_DATA_MASS) {
			sb.append(" The row count is shown because the ").append(titleBold)
					.append(" emits bitmaps, not row data (Plan Width = 0), so mass cannot be calculated.");
		}
		return sb.toString();
	}

	private String describeCteScan(int id, String titleBold, JsonObject row) {
		String cte = blankIfNullish(row.getString("cte_name"));
		String alias = blankIfNullish(row.getString("alias"));
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" scans materialized CTE ");
		if (!cte.isEmpty()) {
			sb.append(boldHtml(cte));
		} else {
			sb.append(boldHtml("results"));
		}
		if (!alias.isEmpty() && !alias.equalsIgnoreCase(cte)) {
			sb.append(" as ").append(boldHtml(alias));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeSort(int id, String titleBold, JsonObject row) {
		String keys = formatKeyList(id, "Sort Key");
		String child = firstChildLabel(id);
		String space = blankIfNullish(row.getString("sort_space_type"));
		String heading = space.isEmpty() ? titleBold : boldHtml(space + " " + descriptionDisplayTitle(row));
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(heading).append(" sorts");
		if (!child.isEmpty()) {
			sb.append(" ").append(child);
		} else {
			sb.append(" its input");
		}
		if (!keys.isEmpty()) {
			sb.append(" by ").append(keys);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeAggregate(int id, String titleBold, JsonObject row, boolean hashed) {
		String strategy = blankIfNullish(row.getString("strategy"));
		boolean sorted = "Sorted".equalsIgnoreCase(strategy);
		String keys = formatKeyList(id, "Group Key");
		if (keys.isEmpty() && sorted) {
			int childId = firstChildPropertyId(id);
			if (childId >= 0) {
				keys = formatKeyList(childId, "Sort Key");
			}
		}
		String child = firstChildLabel(id);
		String example = aggregateFunctionExampleFromSql();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" groups the");
		if (sorted) {
			sb.append(" already sorted");
		}
		sb.append(" rows");
		if (!child.isEmpty()) {
			sb.append(" from ").append(child);
		}
		if (!keys.isEmpty()) {
			sb.append(" by ").append(keys);
		}
		if (hashed) {
			sb.append(" using an in-memory lookup structure");
		}
		sb.append(" and returns the requested aggregate function(s), such as ").append(example);
		sb.append(".");
		return sb.toString();
	}

	/**
	 * First of the five common aggregates ({@code count}/{@code sum}/{@code avg}/{@code min}/{@code max})
	 * found in this plan's SQL command. Defaults to {@code count()} when none are present.
	 */
	private String aggregateFunctionExampleFromSql() {
		String sql = planSqlCommandText();
		if (sql == null || sql.isBlank()) {
			return "count()";
		}
		java.util.regex.Matcher m = COMMON_AGGREGATE_FUNCTION_CALL.matcher(sql);
		if (m.find()) {
			return m.group(1).toLowerCase(java.util.Locale.ROOT) + "()";
		}
		return "count()";
	}

	/** SQL text for the current plan, or empty. */
	private String planSqlCommandText() {
		if (idExplainPlan == null) {
			return "";
		}
		JsonObject row = Database.row(
				"select explain_sql_command as sql from explain_plans\n"
						+ "where id_explain_plan = " + idExplainPlan);
		if (row == null || row.get("sql") == null) {
			return "";
		}
		return String.valueOf(row.get("sql"));
	}

	private static final Pattern COMMON_AGGREGATE_FUNCTION_CALL = Pattern.compile(
			"(?i)\\b(count|sum|avg|min|max)\\s*\\(");

	private String describeLimit(int id, String titleBold) {
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" returns a specified number of rows from");
		if (!child.isEmpty()) {
			sb.append(" ").append(child);
		} else {
			sb.append(" a row set");
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeMemoize(int id, String titleBold, JsonObject row) {
		String child = firstChildLabel(id);
		String cacheKey = blankIfNullish(row.getString("cache_key"));
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" caches results from");
		if (!child.isEmpty()) {
			sb.append(" ").append(child);
		} else {
			sb.append(" its child (the inner side of a nested loop)");
		}
		if (!cacheKey.isEmpty()) {
			sb.append(", looking up cache entries by each value of ")
					.append(boldHtml(cacheKey))
					.append(". On a hit, it returns the cached rows for that value instead of"
							+ " re-running ")
					.append(child.isEmpty() ? "the child" : child)
					.append(" for it");
		} else {
			sb.append(". On a hit for the outer-loop parameters, it returns the cached rows"
					+ " instead of re-running the child for those parameters");
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeGather(int id, String titleBold, JsonObject row, boolean preserveOrder) {
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads the results of the parallel workers");
		if (preserveOrder) {
			sb.append(", preserving any ordering");
		} else {
			sb.append(", in an undefined order");
		}
		if (!child.isEmpty()) {
			sb.append(" from ").append(child);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeMaterialize(int id, String titleBold, JsonObject row) {
		String child = firstChildLabel(id);
		String parent = parentLabel(id);
		String storage = blankIfNullish(row.getString("storage"));
		boolean childIsSort = firstChildNodeType(id).toLowerCase(java.util.Locale.ROOT).contains("sort");
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" retains the");
		if (childIsSort) {
			sb.append(" sorted");
		}
		sb.append(" rows produced by");
		if (!child.isEmpty()) {
			sb.append(" ").append(child);
		} else {
			sb.append(" its child");
		}
		if (storage.equalsIgnoreCase("Memory")) {
			sb.append(" in memory");
		} else if (storage.equalsIgnoreCase("Disk")) {
			sb.append(" on disk");
		}
		sb.append(", allowing ");
		if (!parent.isEmpty()) {
			sb.append(parent);
		} else {
			sb.append("a parent");
		}
		sb.append(" to read them multiple times without having to re-execute ");
		if (!child.isEmpty()) {
			sb.append("the ").append(child).append(" operation");
		} else {
			sb.append("its child");
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeAppend(int id, String titleBold, boolean mergeOrdered) {
		String children = childLabelsJoined(id, 4);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold);
		if (mergeOrdered) {
			sb.append(" combines the sorted results of its children, preserving their sort order");
		} else {
			sb.append(" concatenates rows from its children");
			String likely = classifyAppendLikelyReason(id);
			if (!likely.isEmpty()) {
				sb.append(" (likely ").append(likely).append(")");
			}
		}
		if (!children.isEmpty()) {
			sb.append(": ").append(children);
		}
		sb.append(".");
		return sb.toString();
	}

	/**
	 * Infer Append reason from nearby plan shape (EXPLAIN has no explicit flag):
	 * {@code Subplans Removed &gt; 0} or partition-like scan names → partitioned tables;
	 * non-scan Member arms → UNION ALL; otherwise scan-only distinct relations → inheritance.
	 */
	private String classifyAppendLikelyReason(int appendPropertyId) {
		JsonObject removedRow = Database.row(
				"select operator_value as v from explain_plan_properties\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + appendPropertyId + "\n"
						+ "and operator_name = 'Subplans Removed'\n"
						+ "limit 1");
		Double removed = removedRow == null ? null : toDouble(removedRow.get("v"));
		if (removed != null && Double.isFinite(removed.doubleValue()) && removed.doubleValue() > 0) {
			return "partitioned tables";
		}

		JsonArray kids = Database.rows(
				"select node_type, relation_name\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + appendPropertyId + "\n"
						+ "and node_type is not null and trim(node_type) <> ''\n"
						+ "order by y_cart, id_explain_plan_property");
		if (kids == null || kids.isEmpty()) {
			return "";
		}

		boolean anyNonScan = false;
		java.util.List<String> scanRels = new java.util.ArrayList<>();
		for (Object o : kids) {
			JsonObject kid = (JsonObject) o;
			String nt = blankIfNullish(kid.getString("node_type"));
			if (!isAppendMemberScan(nt)) {
				anyNonScan = true;
				break;
			}
			String rel = blankIfNullish(kid.getString("relation_name"));
			if (!rel.isEmpty()) {
				scanRels.add(rel);
			}
		}
		if (anyNonScan) {
			return "UNION ALL";
		}
		if (scanRels.size() >= 2 && relationsLookPartitioned(scanRels)) {
			return "partitioned tables";
		}
		if (scanRels.size() >= 2) {
			return "inheritance";
		}
		return "UNION ALL";
	}

	/** True for heap/index scan nodes that can be Append partition/inheritance members. */
	static boolean isAppendMemberScan(String nodeType) {
		if (nodeType == null || nodeType.isEmpty()) {
			return false;
		}
		String t = nodeType.trim();
		if (t.regionMatches(true, 0, "Parallel ", 0, 9)) {
			t = t.substring(9).trim();
		}
		return t.equalsIgnoreCase("Seq Scan")
				|| t.equalsIgnoreCase("Index Scan")
				|| t.equalsIgnoreCase("Index Only Scan")
				|| t.equalsIgnoreCase("Bitmap Heap Scan")
				|| t.equalsIgnoreCase("Sample Scan")
				|| t.equalsIgnoreCase("Tid Scan")
				|| t.equalsIgnoreCase("Tid Range Scan")
				|| t.equalsIgnoreCase("Foreign Scan")
				|| t.equalsIgnoreCase("Custom Scan");
	}

	/**
	 * Partition-like when names share a stem and differ by a trailing {@code _…} suffix
	 * (e.g. {@code orders_1}/{@code orders_2}, {@code t_p2020}/{@code t_p2021}).
	 */
	static boolean relationsLookPartitioned(java.util.List<String> relationNames) {
		if (relationNames == null || relationNames.size() < 2) {
			return false;
		}
		java.util.List<String> stems = new java.util.ArrayList<>(relationNames.size());
		for (String rel : relationNames) {
			String stem = partitionRelationStem(rel);
			if (stem.isEmpty() || stem.equalsIgnoreCase(rel)) {
				return false;
			}
			stems.add(stem.toLowerCase(java.util.Locale.ROOT));
		}
		String first = stems.get(0);
		for (int i = 1; i < stems.size(); i++) {
			if (!first.equals(stems.get(i))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Strip a trailing partition-like {@code _segment} ({@code _1}, {@code _p2020},
	 * {@code _2020_01}); otherwise return the name unchanged.
	 */
	static String partitionRelationStem(String relationName) {
		if (relationName == null) {
			return "";
		}
		String rel = relationName.trim();
		int us = rel.lastIndexOf('_');
		if (us <= 0 || us >= rel.length() - 1) {
			return rel;
		}
		String suffix = rel.substring(us + 1);
		if (suffix.matches("(?i)\\d+")
				|| suffix.matches("(?i)p\\d+")
				|| suffix.matches("(?i)\\d{4}([_-]?\\d{2}){0,2}")) {
			return rel.substring(0, us);
		}
		return rel;
	}

	private String describeUnique(int id, String titleBold) {
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" removes adjacent duplicate rows from already-sorted input");
		if (!child.isEmpty()) {
			sb.append(" (").append(child).append(")");
		}
		sb.append(", typically for DISTINCT or UNION.");
		return sb.toString();
	}

	private String describeResult(int id, String titleBold, JsonObject row) {
		String child = firstChildLabel(id);
		String oneTime = planExpr(row.getString("one_time_filter"));
		String output = formatOutputColumns(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold);
		if (!child.isEmpty()) {
			sb.append(" projects rows from ").append(child);
			if (!output.isEmpty()) {
				sb.append(" into ").append(output);
			}
		} else if (!output.isEmpty()) {
			sb.append(" returns ").append(output).append(" without scanning a table");
		} else {
			sb.append(" returns values without scanning a table (for example constants)");
		}
		if (!oneTime.isEmpty()) {
			sb.append(". One-Time Filter: ").append(boldHtml(oneTime));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeWindowAgg(int id, String titleBold) {
		String child = firstChildLabel(id);
		String output = formatOutputColumns(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" computes window functions (OVER …)");
		if (!child.isEmpty()) {
			sb.append(" over ").append(child);
		}
		if (!output.isEmpty()) {
			sb.append(", returning ").append(output);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeGroup(int id, String titleBold) {
		String keys = formatKeyList(id, "Group Key");
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" groups already-sorted rows");
		if (!child.isEmpty()) {
			sb.append(" from ").append(child);
		}
		if (!keys.isEmpty()) {
			sb.append(" by ").append(keys);
		}
		sb.append(" for GROUP BY (without aggregate functions).");
		return sb.toString();
	}

	private String describeIncrementalSort(int id, String titleBold) {
		String keys = formatKeyList(id, "Sort Key");
		String pre = formatKeyList(id, "Presorted Key");
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" finishes sorting");
		if (!child.isEmpty()) {
			sb.append(" ").append(child);
		} else {
			sb.append(" input");
		}
		sb.append(" that is already partially ordered");
		if (!pre.isEmpty()) {
			sb.append(" (presorted by ").append(pre).append(")");
		}
		if (!keys.isEmpty()) {
			sb.append(" to match ").append(keys);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeSampleScan(int id, String titleBold, JsonObject row) {
		String rel = relationOrAlias(row);
		String method = blankIfNullish(row.getString("sampling_method"));
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads a statistical sample of");
		if (!rel.isEmpty()) {
			sb.append(" ").append(boldHtml(rel));
		} else {
			sb.append(" a table");
		}
		if (!method.isEmpty()) {
			sb.append(" using ").append(boldHtml(method));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeSubqueryScan(int id, String titleBold, JsonObject row) {
		String child = firstChildLabel(id);
		String alias = blankIfNullish(row.getString("alias"));
		String subplan = blankIfNullish(row.getString("subplan_name"));
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" scans the result of a subquery");
		if (!alias.isEmpty()) {
			sb.append(" as ").append(boldHtml(alias));
		} else if (!subplan.isEmpty()) {
			sb.append(" ").append(boldHtml(subplan));
		}
		if (!child.isEmpty()) {
			sb.append(" (").append(child).append(")");
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeModifyTable(int id, String titleBold, JsonObject row) {
		String operation = blankIfNullish(row.getString("operation"));
		String rel = relationOrAlias(row);
		String child = firstChildLabel(id);
		if (operation.isEmpty()) {
			String nodeType = blankIfNullish(row.getString("node_type"));
			if (nodeType.matches("(?i)Insert|Update|Delete|Merge")) {
				operation = nodeType;
			}
		}
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" applies a data-modifying");
		if (!operation.isEmpty()) {
			sb.append(" ").append(boldHtml(operation));
		}
		sb.append(" operation");
		if (!rel.isEmpty()) {
			sb.append(" on ").append(boldHtml(rel));
		}
		if (!child.isEmpty()) {
			sb.append(" using rows from ").append(child);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeSetOp(int id, String titleBold, JsonObject row) {
		String command = blankIfNullish(row.getString("command"));
		String strategy = blankIfNullish(row.getString("strategy"));
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" combines inputs for a set operation");
		if (!command.isEmpty()) {
			sb.append(" (").append(boldHtml(command)).append(")");
		}
		if (!strategy.isEmpty()) {
			sb.append(" using ").append(boldHtml(strategy)).append(" strategy");
		}
		if (!child.isEmpty()) {
			sb.append(" over ").append(child);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeBitmapCombine(int id, String titleBold, String combineWord) {
		String children = childLabelsJoined(id, 4);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" combines bitmap inputs with ")
				.append(boldHtml(combineWord));
		if (!children.isEmpty()) {
			sb.append(": ").append(children);
		}
		sb.append(". It passes locations only (Plan Width is 0), so even when Line Thickness is Mass the diagram shows row counts; PostgreSQL always reports Actual Rows as 0 for this operator, so the estimate is used.");
		return sb.toString();
	}

	private String describeProjectSet(int id, String titleBold) {
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" evaluates set-returning functions in the target list");
		if (!child.isEmpty()) {
			sb.append(" over ").append(child);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeRecursiveUnion(int id, String titleBold) {
		String children = childLabelsJoined(id, 4);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" evaluates the non-recursive and recursive arms of a WITH RECURSIVE query");
		if (!children.isEmpty()) {
			sb.append(": ").append(children);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeLockRows(int id, String titleBold) {
		String child = firstChildLabel(id);
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" locks rows selected for UPDATE / DELETE / SELECT FOR UPDATE");
		if (!child.isEmpty()) {
			sb.append(" from ").append(child);
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeValuesScan(int id, String titleBold, JsonObject row) {
		String alias = blankIfNullish(row.getString("alias"));
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads constant rows from a VALUES list");
		if (!alias.isEmpty()) {
			sb.append(" as ").append(boldHtml(alias));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeWorkTableScan(int id, String titleBold, JsonObject row) {
		String cte = blankIfNullish(row.getString("cte_name"));
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold)
				.append(" reads the working table for the recursive arm of a WITH RECURSIVE query");
		if (!cte.isEmpty()) {
			sb.append(" (").append(boldHtml(cte)).append(")");
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeNamedTuplestoreScan(int id, String titleBold, JsonObject row) {
		String name = blankIfNullish(row.getString("cte_name"));
		if (name.isEmpty()) {
			name = blankIfNullish(row.getString("subplan_name"));
		}
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" reads a named tuplestore");
		if (!name.isEmpty()) {
			sb.append(" ").append(boldHtml(name));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeTidScan(int id, String titleBold, JsonObject row, boolean range) {
		String rel = relationOrAlias(row);
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold);
		if (range) {
			sb.append(" fetches rows by a range of tuple IDs (TIDs)");
		} else {
			sb.append(" fetches rows by tuple ID (TID)");
		}
		if (!rel.isEmpty()) {
			sb.append(" from ").append(boldHtml(rel));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeFunctionScan(int id, String titleBold, JsonObject row) {
		String fn = blankIfNullish(row.getString("function_call"));
		String alias = blankIfNullish(row.getString("alias"));
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" scans rows returned by");
		if (!fn.isEmpty()) {
			sb.append(" ").append(boldHtml(fn));
		} else {
			sb.append(" a set-returning function");
		}
		if (!alias.isEmpty()) {
			sb.append(" as ").append(boldHtml(alias));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeTableFunctionScan(int id, String titleBold, JsonObject row) {
		String fn = blankIfNullish(row.getString("function_call"));
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold).append(" scans a table function");
		if (!fn.isEmpty()) {
			sb.append(" ").append(boldHtml(fn));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	private String describeForeignOrCustomScan(int id, String titleBold, JsonObject row, boolean custom) {
		String rel = relationOrAlias(row);
		String filter = planExpr(row.getString("filter"));
		boolean filtered = !filter.isEmpty();
		StringBuilder sb = new StringBuilder();
		sb.append("This ").append(titleBold);
		if (custom) {
			sb.append(" runs a custom scan provider");
		} else {
			sb.append(" scans a foreign table");
		}
		if (!rel.isEmpty()) {
			sb.append(" ").append(boldHtml(rel));
		}
		if (filtered) {
			sb.append(" where ").append(boldHtml(filter));
		}
		sb.append(".");
		return sb.toString();
	}

	/**
	 * e.g. {@code <b>Hash Join</b> (#8, the outer loop)} or
	 * {@code <b>Index Scan on ac_accession</b> (#12, the inner loop)}.
	 */
	private String joinChildLabel(int parentPropertyId, String relationship) {
		return joinChildLabel(parentPropertyId, relationship,
				relationship.equalsIgnoreCase("Outer") ? "the outer loop" : "the inner loop");
	}

	private String joinChildLabel(int parentPropertyId, String relationship, String rolePhrase) {
		JsonObject child = Database.row(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ ", node_type, relation_name, index_name, alias, parallel_aware\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + parentPropertyId + "\n"
						+ "and lower(coalesce(parent_relationship, '')) = lower('"
						+ relationship.replace("'", "''") + "')\n"
						+ "and node_type is not null and trim(node_type) <> ''\n"
						+ "order by y_cart, id_explain_plan_property limit 1");
		if (!hasAnnotationRow(child)) {
			return "";
		}
		return formatOperatorRef(child, rolePhrase);
	}

	/** Immediate child's {@code node_type}, or empty. */
	private String firstChildNodeType(int parentPropertyId) {
		JsonObject child = firstChildAnnotation(parentPropertyId);
		if (!hasAnnotationRow(child)) {
			return "";
		}
		return blankIfNullish(child.getString("node_type"));
	}

	/** Immediate child's property id, or {@code -1}. */
	private int firstChildPropertyId(int parentPropertyId) {
		JsonObject child = firstChildAnnotation(parentPropertyId);
		if (!hasAnnotationRow(child) || child.get("id") == null) {
			return -1;
		}
		return child.getInteger("id");
	}

	private JsonObject firstChildAnnotation(int parentPropertyId) {
		return Database.row(
				"select id_explain_plan_property as id, node_type\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + parentPropertyId + "\n"
						+ "and node_type is not null and trim(node_type) <> ''\n"
						+ "order by y_cart, id_explain_plan_property limit 1");
	}

	/** Immediate parent operator label, or empty. */
	private String parentLabel(int childPropertyId) {
		JsonObject parent = Database.row(
				"select coalesce(P.operator_display_number, P.id_explain_plan_property) as n\n"
						+ ", P.node_type, P.relation_name, P.index_name, P.alias, P.parallel_aware\n"
						+ "from explain_plan_operator_annotations as C\n"
						+ "join explain_plan_operator_annotations as P\n"
						+ "  on P.id_explain_plan = C.id_explain_plan\n"
						+ " and P.id_explain_plan_property = C.parent_id_explain_plan_property\n"
						+ "where C.id_explain_plan = " + idExplainPlan + "\n"
						+ "and C.id_explain_plan_property = " + childPropertyId + "\n"
						+ "and P.node_type is not null and trim(P.node_type) <> ''");
		if (!hasAnnotationRow(parent)) {
			return "";
		}
		return formatOperatorRef(parent, null);
	}

	/** First child operator label (no relationship filter), or empty. */
	private String firstChildLabel(int parentPropertyId) {
		JsonObject child = Database.row(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ ", node_type, relation_name, index_name, alias, parallel_aware\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + parentPropertyId + "\n"
						+ "and node_type is not null and trim(node_type) <> ''\n"
						+ "order by y_cart, id_explain_plan_property limit 1");
		if (!hasAnnotationRow(child)) {
			return "";
		}
		return formatOperatorRef(child, null);
	}

	/**
	 * Up to {@code max} child labels joined for prose
	 * ({@code A}, {@code A and B}, {@code A, B, and C}).
	 */
	private String childLabelsJoined(int parentPropertyId, int max) {
		JsonArray kids = Database.rows(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ ", node_type, relation_name, index_name, alias, parallel_aware\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and parent_id_explain_plan_property = " + parentPropertyId + "\n"
						+ "and node_type is not null and trim(node_type) <> ''\n"
						+ "order by y_cart, id_explain_plan_property");
		if (kids == null || kids.isEmpty()) {
			return "";
		}
		int limit = Math.min(max, kids.size());
		java.util.List<String> labels = new java.util.ArrayList<>(limit);
		for (int i = 0; i < limit; i++) {
			String label = formatOperatorRef((JsonObject) kids.get(i), null);
			if (!label.isEmpty()) {
				labels.add(label);
			}
		}
		if (labels.isEmpty()) {
			return "";
		}
		if (kids.size() > max) {
			labels.add((kids.size() - max) + " more");
		}
		if (labels.size() == 1) {
			return labels.get(0);
		}
		if (labels.size() == 2) {
			return labels.get(0) + " and " + labels.get(1);
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < labels.size(); i++) {
			if (i > 0) {
				sb.append(i == labels.size() - 1 ? ", and " : ", ");
			}
			sb.append(labels.get(i));
		}
		return sb.toString();
	}

	/** Parent operator matching {@code nodeTypeLike} (SQL LIKE), or empty. */
	private String parentOperatorLabel(JsonObject childRow, String nodeTypeLike) {
		Object parentIdObj = childRow.get("parent_id_explain_plan_property");
		if (parentIdObj == null) {
			return "";
		}
		int parentId;
		try {
			parentId = Integer.parseInt(String.valueOf(parentIdObj));
		} catch (NumberFormatException ex) {
			return "";
		}
		if (parentId < 0) {
			return "";
		}
		JsonObject parent = Database.row(
				"select coalesce(operator_display_number, id_explain_plan_property) as n\n"
						+ ", node_type, relation_name, index_name, alias, parallel_aware\n"
						+ "from explain_plan_operator_annotations\n"
						+ "where id_explain_plan = " + idExplainPlan + "\n"
						+ "and id_explain_plan_property = " + parentId + "\n"
						+ "and node_type like '" + nodeTypeLike.replace("'", "''") + "'");
		if (!hasAnnotationRow(parent)) {
			return "";
		}
		return formatOperatorRef(parent, null);
	}

	/** {@link Database#row} returns an empty object when no rows match — treat that as missing. */
	private static boolean hasAnnotationRow(JsonObject row) {
		if (row == null || row.isEmpty()) {
			return false;
		}
		return row.get("node_type") != null || row.get("n") != null;
	}

	private String formatOperatorRef(JsonObject op, String rolePhrase) {
		if (!hasAnnotationRow(op)) {
			return "";
		}
		int n = metric(op, "n");
		String nodeType = blankIfNullish(op.getString("node_type"));
		String type = displayNodeTypeName(nodeType);
		if (type.isEmpty()) {
			return "";
		}
		if (!isTextNativeNodeTypeLabel(nodeType) && isTruthyFlag(op.get("parallel_aware"))
				&& !type.regionMatches(true, 0, "Parallel ", 0, 9)) {
			type = "Parallel " + type;
		}
		StringBuilder name = new StringBuilder(type);
		String relation = relationOrAlias(op);
		if (!relation.isEmpty()) {
			name.append(" on ").append(relation);
		} else {
			String index = blankIfNullish(op.getString("index_name"));
			if (!index.isEmpty()) {
				name.append(" using ").append(index);
			}
		}
		StringBuilder label = new StringBuilder(boldHtml(name.toString()));
		if (n > 0 && rolePhrase != null && !rolePhrase.isEmpty()) {
			label.append(" (#").append(n).append(", ").append(rolePhrase).append(')');
		} else if (n > 0) {
			label.append(" (#").append(n).append(')');
		} else if (rolePhrase != null && !rolePhrase.isEmpty()) {
			label.append(" (").append(rolePhrase).append(')');
		}
		return label.toString();
	}

	private static final int NAMED_ITEMS_SHOWN = 2;

	/** Output list for descriptions: first two columns, then {@code and NN more columns}. */
	private String formatOutputColumns(int operatorPropertyId) {
		return formatNamedItems(arrayPropertyItems(operatorPropertyId, "Output"), "columns");
	}

	/** Sort/Group/Presorted key list with the same truncation style. */
	private String formatKeyList(int operatorPropertyId, String propertyName) {
		return formatNamedItems(arrayPropertyItems(operatorPropertyId, propertyName), "keys");
	}

	/**
	 * Bold the first {@link #NAMED_ITEMS_SHOWN} names; if more remain, append
	 * {@code and NN more <noun>} (singular when NN is 1).
	 */
	static String formatNamedItems(java.util.List<String> items, String pluralNoun) {
		if (items == null || items.isEmpty()) {
			return "";
		}
		int shown = Math.min(NAMED_ITEMS_SHOWN, items.size());
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < shown; i++) {
			if (i > 0) {
				sb.append(", ");
			}
			sb.append(boldHtml(items.get(i)));
		}
		int more = items.size() - shown;
		if (more > 0) {
			String noun = more == 1 ? singularNoun(pluralNoun) : pluralNoun;
			sb.append(" and ").append(more).append(" more ").append(noun);
		}
		return sb.toString();
	}

	/** Best-effort singular for truncation nouns like {@code columns} / {@code keys}. */
	static String singularNoun(String pluralNoun) {
		if (pluralNoun != null && pluralNoun.endsWith("s") && pluralNoun.length() > 1) {
			return pluralNoun.substring(0, pluralNoun.length() - 1);
		}
		return pluralNoun == null ? "" : pluralNoun;
	}

	private String arrayPropertyJoined(int operatorPropertyId, String propertyName) {
		java.util.List<String> items = arrayPropertyItems(operatorPropertyId, propertyName);
		if (items.isEmpty()) {
			return "";
		}
		return String.join(", ", items);
	}

	private java.util.List<String> arrayPropertyItems(int operatorPropertyId, String propertyName) {
		String escaped = propertyName.replace("'", "''");
		JsonArray rows = Database.rows(""
				+ "select coalesce(nullif(trim(c.operator_value), ''), c.operator_name) as expr\n"
				+ "from explain_plan_properties p\n"
				+ "join explain_plan_properties c\n"
				+ "  on c.id_explain_plan = p.id_explain_plan\n"
				+ " and c.parent_id_explain_plan_property = p.id_explain_plan_property\n"
				+ "where p.id_explain_plan = " + idExplainPlan + "\n"
				+ "and p.parent_id_explain_plan_property = " + operatorPropertyId + "\n"
				+ "and p.operator_name = '" + escaped + "'\n"
				+ "order by c.id_explain_plan_property");
		if (rows == null || rows.isEmpty()) {
			rows = Database.rows(""
					+ "select coalesce(nullif(trim(c.operator_value), ''), c.operator_name) as expr\n"
					+ "from explain_plan_properties p\n"
					+ "join explain_plan_properties c\n"
					+ "  on c.id_explain_plan = p.id_explain_plan\n"
					+ " and c.parent_id_explain_plan_property = p.id_explain_plan_property\n"
					+ "where p.id_explain_plan = " + idExplainPlan + "\n"
					+ "and p.id_explain_plan_property = " + operatorPropertyId + "\n"
					+ "and p.operator_name = '" + escaped + "'\n"
					+ "order by c.id_explain_plan_property");
		}
		java.util.List<String> items = new java.util.ArrayList<>();
		if (rows == null) {
			return items;
		}
		for (int i = 0; i < rows.size(); i++) {
			JsonObject r = (JsonObject) rows.get(i);
			String expr = blankIfNullish(r.getString("expr"));
			if (expr.isEmpty() && r.get("expr") != null) {
				expr = String.valueOf(r.get("expr")).trim();
			}
			if (!expr.isEmpty()) {
				items.add(expr);
			}
		}
		return items;
	}

	private static String relationOrAlias(JsonObject row) {
		String relation = blankIfNullish(row.getString("relation_name"));
		if (!relation.isEmpty()) {
			return relation;
		}
		return blankIfNullish(row.getString("alias"));
	}

	private static String boldHtml(String text) {
		return "<b>" + escapeHtml(text) + "</b>";
	}

	private static boolean isTruthyFlag(Object value) {
		if (value == null) {
			return false;
		}
		if (value instanceof Boolean) {
			return ((Boolean) value).booleanValue();
		}
		String s = String.valueOf(value).trim();
		return "1".equals(s) || "true".equalsIgnoreCase(s);
	}

	private static String escapeHtml(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static void appendCalculatedParticipant(CalculatedRowsBuilder rows, String sectionName,
			Double operatorTimeMs, Double operatorTimeDenomMs, boolean operatorTimeHighlight,
			Double timeDiffMs, Double timeDiffDenomMs, boolean timeDiffHighlight,
			Double actualRows, Double actualRowsDenom, boolean actualRowsHighlight,
			Double actualMassBytes, Double actualMassDenomBytes, boolean actualMassHighlight) {
		if (operatorTimeMs == null && timeDiffMs == null && actualRows == null && actualMassBytes == null) {
			return;
		}
		rows.blank();
		rows.add(sectionName, "", false);
		appendCalculatedElapsed(rows, "  Operator time", operatorTimeMs, operatorTimeHighlight);
		appendCalculatedPercent(rows, "  Operator time %", operatorTimeMs, operatorTimeDenomMs, operatorTimeHighlight);
		appendCalculatedElapsed(rows, "  Time difference", timeDiffMs, timeDiffHighlight);
		appendCalculatedPercent(rows, "  Time difference %", timeDiffMs, timeDiffDenomMs, timeDiffHighlight);
		appendCalculatedRows(rows, "  Actual rows", actualRows, actualRowsHighlight);
		appendCalculatedPercent(rows, "  Of total rows %", actualRows, actualRowsDenom, actualRowsHighlight);
		appendCalculatedBytes(rows, "  Actual mass", actualMassBytes, actualMassHighlight);
		appendCalculatedPercent(rows, "  Of total mass %", actualMassBytes, actualMassDenomBytes, actualMassHighlight);
	}

	private static void appendCalculatedCost(CalculatedRowsBuilder rows, String name, Double cost,
			boolean highlight) {
		if (cost == null || !Double.isFinite(cost.doubleValue())) {
			return;
		}
		rows.add(name, Utils.roundValueRequirePrecision(cost.doubleValue(), 2), highlight);
	}

	private static void appendCalculatedElapsed(CalculatedRowsBuilder rows, String name, Double milliseconds,
			boolean highlight) {
		if (milliseconds == null) {
			return;
		}
		rows.add(name, Utils.elapsed_time_ms_extraPrecision(milliseconds.doubleValue()), highlight);
	}

	private static void appendCalculatedRows(CalculatedRowsBuilder rows, String name, Double rowCount,
			boolean highlight) {
		if (rowCount == null) {
			return;
		}
		rows.add(name, Utils.unitsExtraPrecision(rowCount.doubleValue()), highlight);
	}

	private static void appendCalculatedBytes(CalculatedRowsBuilder rows, String name, Double byteCount,
			boolean highlight) {
		if (byteCount == null) {
			return;
		}
		rows.add(name, Utils.bytesExtraPrecision(byteCount.doubleValue()), highlight);
	}

	/**
	 * Percent of {@code numerator/denominator}, with one extra digit vs diagram
	 * labels. Exact 100% / 0% stay whole; otherwise {@code <10%} gets two
	 * decimals and larger values get one.
	 */
	private static void appendCalculatedPercent(CalculatedRowsBuilder rows, String name,
			Double numerator, Double denominator, boolean highlight) {
		String text = formatCalculatedPercent(numerator, denominator);
		if (text == null) {
			return;
		}
		rows.add(name, text, highlight);
	}

	/** Same formatting as {@link #appendCalculatedPercent} when the share is already 0–100. */
	private static void appendCalculatedPercentOfHundred(CalculatedRowsBuilder rows, String name,
			Double percentOfHundred, boolean highlight) {
		String text = formatCalculatedPercentValue(percentOfHundred);
		if (text == null) {
			return;
		}
		rows.add(name, text, highlight);
	}

	private static String formatCalculatedPercent(Double numerator, Double denominator) {
		if (numerator == null || denominator == null) {
			return null;
		}
		if (denominator.doubleValue() == 0.0) {
			return "0%";
		}
		double pct = numerator.doubleValue() / denominator.doubleValue() * 100.0;
		return formatCalculatedPercentValue(pct);
	}

	private static String formatCalculatedPercentValue(Double pctBoxed) {
		if (pctBoxed == null) {
			return null;
		}
		double pct = pctBoxed.doubleValue();
		if (!Double.isFinite(pct)) {
			return null;
		}
		if (Math.abs(pct - 100.0) < 1e-9) {
			return "100%";
		}
		if (Math.abs(pct) < 1e-9) {
			return "0%";
		}
		if (Math.abs(pct) < 10.0) {
			return String.format(java.util.Locale.US, "%.2f%%", pct);
		}
		return String.format(java.util.Locale.US, "%.1f%%", pct);
	}

	private static void appendCalculatedRatio(CalculatedRowsBuilder rows, String name, Double numerator,
			Double denominator) {
		appendCalculatedRatio(rows, name, numerator, denominator, false);
	}

	private static void appendCalculatedRatio(CalculatedRowsBuilder rows, String name, Double numerator,
			Double denominator, boolean highlight) {
		if (numerator == null || denominator == null) {
			return;
		}
		String formatted = formatCalculatedRatio(numerator.doubleValue(), denominator.doubleValue());
		if (formatted == null) {
			return;
		}
		rows.add(name, formatted, highlight);
	}

	/**
	 * Format actual:estimated as {@code N:1}, {@code 1:N}, {@code 1:1 (equal)},
	 * or {@code ∞} when estimated is zero.
	 */
	private static String formatCalculatedRatio(double numerator, double denominator) {
		if (Double.isNaN(numerator) || Double.isNaN(denominator)) {
			return null;
		}
		if (denominator == 0.0) {
			return "∞";
		}
		long actual = Math.round(Math.abs(numerator));
		long estimated = Math.round(Math.abs(denominator));
		if (actual == 0L && estimated == 0L) {
			return "1:1 (equal)";
		}
		if (actual == 0L) {
			return "0:1";
		}
		if (actual == estimated) {
			return "1:1 (equal)";
		}
		if (actual > estimated) {
			long n = Math.max(1L, Math.round((double) actual / (double) estimated));
			if (n == 1L) {
				return "1:1 (equal)";
			}
			return n + ":1";
		}
		long n = Math.max(1L, Math.round((double) estimated / (double) actual));
		if (n == 1L) {
			return "1:1 (equal)";
		}
		return "1:" + n;
	}

	private static Double toDouble(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Number) {
			return ((Number) value).doubleValue();
		}
		try {
			String text = String.valueOf(value).trim();
			if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
				return null;
			}
			return Double.valueOf(text);
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	public void setIDExplainPlan(String planName) {
		String strSQL;
		boolean bolShowSQL = false;
		strSQL = "select id_explain_plan from explain_plans where plan_name = '" + planName.replace("'", "''") + "'";
		if (bolShowSQL == true) { System.out.println(strSQL); }
		JsonObject row = Database.row(strSQL);
		idExplainPlan = row == null ? null : (Integer) row.get("id_explain_plan");
	}

	public void setIDExplainPlan(Integer planId) {
		idExplainPlan = planId;
	}

	public Dimension getPreferredScrollableViewportSize() {
		return getPreferredSize();
	}
	
	public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
		// get the current position
		int currentPosition = 0;
		if (orientation == SwingConstants.HORIZONTAL) {
			currentPosition = visibleRect.x;
		} else {
			currentPosition = visibleRect.y;
		}
		
		// return the number of pixels between currentPosition
		// and the nearest tick mark in the indicated direction
		if (direction < 0) {
			int newPosition = currentPosition - (currentPosition / maxUnitIncrement) * maxUnitIncrement;
			return (newPosition == 0) ? maxUnitIncrement : newPosition;
		} else {
			return ((currentPosition / maxUnitIncrement) + 1) * maxUnitIncrement - currentPosition;
		}
	}
	
	public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
		if (orientation == SwingConstants.HORIZONTAL) {
			return visibleRect.width - maxUnitIncrement;
		} else {
			return visibleRect.height - maxUnitIncrement;
		}
	}
	
	public boolean getScrollableTracksViewportWidth() {
		return false;
	}
	
	public boolean getScrollableTracksViewportHeight() {
		return false;
	}

	/**
	 * Enable Line Thickness / Percentage By options for the plan and select the
	 * persisted preference when still available (else first enabled fallback).
	 */
	private void enableLineThicknessByAndPercentageByButtons(int idExplainPlan) {
		String strSQL;
		JsonObject jsnRow;
		boolean bolShowProperties = false;
		boolean bolShowSQL = false;

		strSQL = "select actual_rows_enabled, estimated_rows_enabled, actual_mass_enabled, estimated_mass_enabled\n"
				+ ", actual_vs_estimated_rows_ratio_enabled, actual_vs_estimated_mass_ratio_enabled\n"
				+ ", cost_enabled, exclusive_time_enabled, time_difference_enabled\n"
				+ "from explain_plan_generated_values where id_explain_plan = " + idExplainPlan; 
		if (bolShowSQL == true) { System.out.println(strSQL); }
		jsnRow = Database.row(strSQL);
		if (jsnRow == null) {
			return;
		}

		boolean bolEnableActualRowsButton = Utils.objectToBoolean(jsnRow.get("actual_rows_enabled"));
		boolean bolEnableEstimatedRowsButton = Utils.objectToBoolean(jsnRow.get("estimated_rows_enabled"));
		boolean bolEnableActualMassButton = Utils.objectToBoolean(jsnRow.get("actual_mass_enabled"));
		boolean bolEnableEstimatedMassButton = Utils.objectToBoolean(jsnRow.get("estimated_mass_enabled"));
		boolean bolEnableAVsERowsButton = Utils.objectToBoolean(jsnRow.get("actual_vs_estimated_rows_ratio_enabled"));
		boolean bolEnableAVsEMassButton = Utils.objectToBoolean(jsnRow.get("actual_vs_estimated_mass_ratio_enabled"));

		boolean bolEnableCostButton = Utils.objectToBoolean(jsnRow.get("cost_enabled"));
		//boolean bolEnableDiskButton = Utils.objectToBoolean(jsnRow.get("disk_enabled"));
		//boolean bolEnableDiskPlusRamButton = Utils.objectToBoolean(jsnRow.get("disk_plus_ram_enabled"));
		//boolean bolEnableRAMButton = Utils.objectToBoolean(jsnRow.get("ram_enabled"));
		boolean bolEnableExclusiveTimeButton = Utils.objectToBoolean(jsnRow.get("exclusive_time_enabled"));
		boolean bolEnableTimeDifferenceButton = Utils.objectToBoolean(jsnRow.get("time_difference_enabled"));

		// Prefer this diagram's own toolbar; fall back to a container search
		// for panels constructed without an attached toolbar (e.g. tests).
		PlanDiagramToolbar planDiagramToolbar = this.diagramToolbar;
		if (planDiagramToolbar == null) {
			Window window = SwingUtilities.getWindowAncestor(this);
			Container searchRoot = window != null ? window : this;
			planDiagramToolbar = findComponentOfType(searchRoot, PlanDiagramToolbar.class);
		}
		if (planDiagramToolbar != null) {
			planDiagramToolbar.setCombosEnabled(true);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ACTUAL_DATA_MASS, bolEnableActualMassButton);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ACTUAL_ROWS, bolEnableActualRowsButton);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO, bolEnableAVsERowsButton);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ACTUAL_VS_ESTIMATED_MASS_RATIO, bolEnableAVsEMassButton);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ESTIMATED_DATA_MASS, bolEnableEstimatedMassButton);
			planDiagramToolbar.setLineThicknessOptionEnabled(LineThicknesses.ESTIMATED_ROWS, bolEnableEstimatedRowsButton);

			planDiagramToolbar.setPercentageByOptionEnabled(PercentageBy.COST, bolEnableCostButton);
			planDiagramToolbar.setPercentageByOptionEnabled(PercentageBy.EXCLUSIVE_TIME, bolEnableExclusiveTimeButton);
			planDiagramToolbar.setPercentageByOptionEnabled(PercentageBy.TIME_DIFFERENCE, bolEnableTimeDifferenceButton);
			planDiagramToolbar.refreshPercentageByAvailability();

			PlanSourcePanel objComponent = resolvePlanSourcePanel();

			LineThicknesses firstEnabledThickness = null;
			for (LineThicknesses value : LineThicknesses.values()) {
				boolean enabled;
				switch (value) {
				case ACTUAL_DATA_MASS:
					enabled = bolEnableActualMassButton;
					break;
				case ACTUAL_ROWS:
					enabled = bolEnableActualRowsButton;
					break;
				case ACTUAL_VS_ESTIMATED_ROWS_RATIO:
					enabled = bolEnableAVsERowsButton;
					break;
				case ACTUAL_VS_ESTIMATED_MASS_RATIO:
					enabled = bolEnableAVsEMassButton;
					break;
				case ESTIMATED_DATA_MASS:
					enabled = bolEnableEstimatedMassButton;
					break;
				case ESTIMATED_ROWS:
					enabled = bolEnableEstimatedRowsButton;
					break;
				default:
					enabled = false;
					break;
				}
				if (enabled) {
					firstEnabledThickness = value;
					break;
				}
			}

			boolean bolLineThicknessByIsDirty = false;
			if (firstEnabledThickness != null) {
				LineThicknesses preferredThickness = preferredLineThicknessBy;
				boolean preferredStillEnabled = false;
				if (preferredThickness != null) {
					switch (preferredThickness) {
					case ACTUAL_DATA_MASS:
						preferredStillEnabled = bolEnableActualMassButton;
						break;
					case ACTUAL_ROWS:
						preferredStillEnabled = bolEnableActualRowsButton;
						break;
					case ACTUAL_VS_ESTIMATED_ROWS_RATIO:
						preferredStillEnabled = bolEnableAVsERowsButton;
						break;
					case ACTUAL_VS_ESTIMATED_MASS_RATIO:
						preferredStillEnabled = bolEnableAVsEMassButton;
						break;
					case ESTIMATED_DATA_MASS:
						preferredStillEnabled = bolEnableEstimatedMassButton;
						break;
					case ESTIMATED_ROWS:
						preferredStillEnabled = bolEnableEstimatedRowsButton;
						break;
					default:
						preferredStillEnabled = false;
						break;
					}
				}
				// Keep the persisted preference when available; else first enabled.
				LineThicknesses chosen = preferredStillEnabled
						? preferredThickness : firstEnabledThickness;
				LineThicknesses current = getLineThicknessBy();
				if (chosen != current) {
					suppressDiagramOptionSave = true;
					try {
						setLineThicknessBy(chosen);
					} finally {
						suppressDiagramOptionSave = false;
					}
					planDiagramToolbar.selectAndFireLineThickness(chosen);
					bolLineThicknessByIsDirty = true;
				} else {
					planDiagramToolbar.setSelectedLineThickness(chosen);
				}
			}

			if (objComponent != null) {
				objComponent.setLineThicknessByIsDirty(bolLineThicknessByIsDirty);
			}

			boolean bolPercentageByIsDirty = false;
			boolean anyPercentageByEnabled = bolEnableCostButton || bolEnableExclusiveTimeButton
					|| bolEnableTimeDifferenceButton;
			if (!anyPercentageByEnabled) {
				// costs off + timing off: Percentage By is "(none available)"; north stays id-only
				bolPercentageByIsDirty = true;
			} else {
				PercentageBy preferred = preferredPercentageBy;
				PercentageBy chosen = null;
				if (preferred == PercentageBy.EXCLUSIVE_TIME && bolEnableExclusiveTimeButton) {
					chosen = PercentageBy.EXCLUSIVE_TIME;
				} else if (preferred == PercentageBy.COST && bolEnableCostButton) {
					chosen = PercentageBy.COST;
				} else if (preferred == PercentageBy.TIME_DIFFERENCE && bolEnableTimeDifferenceButton) {
					chosen = PercentageBy.TIME_DIFFERENCE;
				} else if (bolEnableExclusiveTimeButton) {
					chosen = PercentageBy.EXCLUSIVE_TIME;
				} else if (bolEnableCostButton) {
					chosen = PercentageBy.COST;
				} else if (bolEnableTimeDifferenceButton) {
					chosen = PercentageBy.TIME_DIFFERENCE;
				}

				if (chosen != null && chosen != getPercentageBy()) {
					suppressDiagramOptionSave = true;
					try {
						setPercentageBy(chosen);
					} finally {
						suppressDiagramOptionSave = false;
					}
					planDiagramToolbar.selectAndFirePercentageBy(chosen);
					bolPercentageByIsDirty = true;
				} else {
					planDiagramToolbar.setSelectedPercentageBy(
							chosen != null ? chosen : getPercentageBy());
				}
			}

			if (objComponent != null) {
				objComponent.setPercentageByIsDirty(bolPercentageByIsDirty);
			}
		}

		// since buttons changed, update cost and time sliders
		for (SliderPanel sliderPanel : findSliderPanelsInSelectedTab()) {
			sliderPanel.refreshComponents();
		}
	}
	
	private void updateShapesMap(Integer intIDExplainPlanProperty, Shape shape) {
		boolean bolShowFunctionName = false;
		if (bolShowFunctionName == true) { System.out.println("called updateShapesMap()"); }
		if (intIDExplainPlanProperty != null) {
			List<Shape> shapesList = propertyVsShapesMap.get(intIDExplainPlanProperty.intValue());
			if (shapesList == null)
				shapesList = new ArrayList<Shape>();
			// see if shape already exists
			for (Integer intCheckForIDExplainPlanProperty : propertyVsShapesMap.keySet()) {
				List<Shape> checkForShapeList = propertyVsShapesMap.get(intCheckForIDExplainPlanProperty);
				if (checkForShapeList == null)
					continue;
				for (Shape checkForShape : checkForShapeList) {
					if (checkForShape.equals(shape)) {
						// it already exists; exit or else we'll create a duplicate shape
						return;
					}
				}
			}
			shapesList.add(shape);
			propertyVsShapesMap.put(intIDExplainPlanProperty.intValue(), shapesList);
		}
	}
	
	private void updateWorkerToggleShapesMap(Integer intIDExplainPlanProperty, Shape shape) {
		boolean bolShowFunctionName = false;
		boolean bolShowProperties = false;
		if (bolShowFunctionName == true) { System.out.println("called updateWorkerToggleShapesMap()"); }
		if (intIDExplainPlanProperty != null) {
			List<Shape> shapesList = showWorkerToggleVsShapesMap.get(intIDExplainPlanProperty.intValue());
			if (shapesList == null)
				shapesList = new ArrayList<Shape>();
			// see if shape already exists
			for (Integer intCheckForIDExplainPlanProperty : showWorkerToggleVsShapesMap.keySet()) {
				List<Shape> checkForShapeList = showWorkerToggleVsShapesMap.get(intCheckForIDExplainPlanProperty);
				if (checkForShapeList == null)
					continue;
				for (Shape checkForShape : checkForShapeList) {
					if (checkForShape.equals(shape)) {
						// it already exists; exit or else we'll create a duplicate shape
						return;
					}
				}
			}
			shapesList.add(shape);
			if (bolShowProperties == true) { System.out.println("shape added"); }
			showWorkerToggleVsShapesMap.put(intIDExplainPlanProperty.intValue(), shapesList);
		}
	}
	
	@Override
	//public void mouseClicked(MouseEvent e) {
	public void mouseReleased(MouseEvent e) {
		boolean bolShowProperties = false;
		boolean bolShowFunctionName = false;
		boolean bolShowSQL = false;
		String strSQL;
		if (bolShowFunctionName == true) { System.out.println("called mouseReleased(MouseEvent e)"); }
		
		if (bolShowProperties == true) { System.out.println("mouse released: " + e.getSource()); }
		
        JViewport ancestorViewPort = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        if (ancestorViewPort != null) {
        	ancestorViewPort.setCursor(new Cursor(Cursor.DEFAULT_CURSOR));
        }

        //viewPort.setCursor(new Cursor(Cursor.DEFAULT_CURSOR));

		if (showWorkerToggleVsShapesMap != null) {
			for (Integer intIDExplainPlanProperty : showWorkerToggleVsShapesMap.keySet()) {
				List<Shape> shapeList = showWorkerToggleVsShapesMap.get(intIDExplainPlanProperty);
				if (shapeList == null)
					continue;
				for (Shape shape : shapeList) {
					if (shape.contains(e.getX(), e.getY())) {
						if (bolShowProperties == true) { System.out.println("mouse clicked in showWorkerToggleVsShapesMap: " + intIDExplainPlanProperty.intValue()); }
						
						if (bolShowProperties == true) { System.out.println("toggle this worker"); }

						strSQL = "select count(*) as found from explain_plan_operator_show_workers where id_explain_plan = " + idExplainPlan + "\n" +
								"and id_explain_plan_property = " + intIDExplainPlanProperty + "\n";
								
						if (bolShowSQL == true) { System.out.println(strSQL); }
						boolean bolFound = (Database.row(strSQL).getInteger("found") == 1);
						if (bolFound == true) {
							strSQL = "delete from explain_plan_operator_show_workers where id_explain_plan = " + idExplainPlan + "\n" +
								"and id_explain_plan_property = " + intIDExplainPlanProperty + "\n";
						} else {
							strSQL = "insert into explain_plan_operator_show_workers (id_explain_plan, id_explain_plan_property)\n"
									+ "select " + idExplainPlan + ", " + intIDExplainPlanProperty + " where (" + idExplainPlan + ", " + intIDExplainPlanProperty + ")\n"
									+ "not in (select id_explain_plan, id_explain_plan_property from explain_plan_operator_show_workers)";
						}

						if (bolShowSQL == true) { System.out.println(strSQL); }
						Database.dml(strSQL);
						
						// repaint
						PlanSourcePanel objComponent = resolvePlanSourcePanel();
						if (objComponent == null) {
							return;
						}
						//objComponent.setPlanGraphIsSynced(false); // leads to error, probably b/c there is no planText. commenting out prevents error msg.
						//objComponent.setWorkerColumnRowWidthsHeightsProcessed(false);
						//objComponent.setPlanTextIsDirty(true); // works; hopefully setWorkerColumnRowWidthsHeightsProcessed(false) works, so commented out
						objComponent.setWorkerIsDirty(true);
						objComponent.repaint();
						
						if (bolShowProperties == true) { System.out.println("repainted"); }

						// Expanding/collapsing also selects that operator.
						selectedOperatorId = intIDExplainPlanProperty;
						notifySelectionDependents();

						repaint();
						return;
					}
				}
			}
		}

		Integer clickedOperatorId = findOperatorIdAt(e.getX(), e.getY());
		if (clickedOperatorId != null) {
			if (bolShowProperties == true) { System.out.println("mouse clicked in propertyVsShapesMap: " + clickedOperatorId.intValue()); }
			selectedOperatorId = clickedOperatorId;
			notifySelectionDependents();
			repaint();
		}

	}

	/** Properties, Sliders, and SQL pane for the current selection. */
	private void notifySelectionDependents() {
		notifySelectionDependents(false);
	}

	private void notifySelectionDependents(boolean invalidateSqlTree) {
		refreshSelectedOperatorProperties();
		for (SliderPanel sliderPanel : findSliderPanelsInSelectedTab()) {
			sliderPanel.showSelectedOperator(selectedOperatorId);
		}
		DiagramSqlPanel sqlPanel = findDiagramSqlPanel();
		if (sqlPanel != null) {
			if (invalidateSqlTree) {
				sqlPanel.invalidatePlanCache();
			}
			sqlPanel.showOperator(selectedOperatorId);
		}
		DiagramDockingPanel diagram = findEnclosingDiagramDockingPanel();
		if (diagram != null) {
			diagram.highlightSelectedOperator(selectedOperatorId);
		}
	}

	private DiagramSqlPanel findDiagramSqlPanel() {
		// A multi-EXPLAIN script puts several diagrams under one plan tab. Searching
		// that tab returns the first SQL pane, so a click on diagram 2 would highlight
		// diagram 1. The enclosing dock owns this graph's SQL pane.
		DiagramDockingPanel diagram = findEnclosingDiagramDockingPanel();
		if (diagram != null) {
			return diagram.getSqlPanel();
		}
		Container root = selectionSearchRoot();
		return root == null ? null : findComponentOfType(root, DiagramSqlPanel.class);
	}

	/** Reload Properties for the currently selected operator from SQLite (JSON/text plan data). */
	private void refreshSelectedOperatorProperties() {
		OperatorDetailsPanel detailsPanel = findOperatorDetailsPanel(this);
		if (selectedOperatorId == null) {
			if (detailsPanel != null) {
				detailsPanel.clearOperatorProperties();
			} else {
				OperationPropertiesPanel propertiesPanel = findOperationPropertiesPanel(this);
				if (propertiesPanel != null) {
					propertiesPanel.clearOperatorProperties();
				}
			}
			return;
		}
		if (detailsPanel != null) {
			detailsPanel.showOperatorProperties(selectedOperatorId.intValue());
			return;
		}
		OperationPropertiesPanel propertiesPanel = findOperationPropertiesPanel(this);
		if (propertiesPanel != null) {
			propertiesPanel.showOperatorProperties(selectedOperatorId.intValue());
		}
	}

	private OperatorDetailsPanel findOperatorDetailsPanel(Component start) {
		DiagramDockingPanel diagram = findEnclosingDiagramDockingPanel();
		if (diagram != null) {
			return diagram.getOperatorDetailsPanel();
		}
		Container root = selectionSearchRoot();
		return root == null ? null : findComponentOfType(root, OperatorDetailsPanel.class);
	}

	private OperationPropertiesPanel findOperationPropertiesPanel(Component start) {
		Container root = selectionSearchRoot();
		if (root == null) {
			return null;
		}
		return findComponentOfType(root, OperationPropertiesPanel.class);
	}

	/**
	 * Scope for Properties/SQL lookup when this graph is not inside a
	 * {@link DiagramDockingPanel}. A batch group with only a diagram drops its
	 * {@link JTabbedPane}, so walking up to the first tab pane reaches the plan
	 * tab, which contains every diagram. Stop at this graph's results host first.
	 */
	private Container selectionSearchRoot() {
		Container parent = getParent();
		Container tabPane = null;
		while (parent != null) {
			if (parent instanceof DiagramDockingPanel || parent instanceof BatchResultsHost) {
				return parent;
			}
			if (tabPane == null && parent instanceof JTabbedPane) {
				tabPane = parent;
			}
			if (parent.getParent() == null) {
				break;
			}
			parent = parent.getParent();
		}
		return tabPane != null ? tabPane : parent;
	}

	private static <T> T findComponentOfType(Container root, Class<T> type) {
		if (type.isInstance(root)) {
			return type.cast(root);
		}
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) {
				return type.cast(child);
			}
			if (child instanceof Container) {
				T found = findComponentOfType((Container) child, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private Point origin;
	@Override
	public void mousePressed(MouseEvent e) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("mouse pressed"); }
		origin = new Point(e.getPoint());
	}
/*
	@Override
	public void mouseReleased(MouseEvent e) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("mouse released"); }
	}
*/

	@Override
	public void mouseDragged(MouseEvent e) {
		// TODO Auto-generated method stub
		if (origin != null) {
            JViewport ancestorViewPort = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
            if (ancestorViewPort != null) {
                int deltaX = origin.x - e.getX();
                int deltaY = origin.y - e.getY();

                Rectangle view = ancestorViewPort.getViewRect();
                view.x += deltaX;
                view.y += deltaY;
                
                ancestorViewPort.setCursor(new Cursor(Cursor.HAND_CURSOR));
                //ancestorViewPort.setCursor(new Cursor(Cursor.WAIT_CURSOR));

                this.scrollRectToVisible(view);
            }
        }
	}

	@Override
	public void mouseMoved(MouseEvent e) {
		Integer under = findOperatorIdAt(e.getX(), e.getY());
		if ((hoveredOperatorId == null && under == null)
				|| (hoveredOperatorId != null && hoveredOperatorId.equals(under))) {
			return;
		}
		hoveredOperatorId = under;
		repaint();
	}

	/** Prefer the smallest containing hit region when expanded label areas overlap. */
	private Integer findOperatorIdAt(int x, int y) {
		if (propertyVsShapesMap == null) {
			return null;
		}
		Integer bestId = null;
		long bestArea = Long.MAX_VALUE;
		for (Integer id : propertyVsShapesMap.keySet()) {
			List<Shape> shapeList = propertyVsShapesMap.get(id);
			if (shapeList == null) {
				continue;
			}
			for (Shape shape : shapeList) {
				if (!shape.contains(x, y)) {
					continue;
				}
				Rectangle r = shape.getBounds();
				long area = Math.max(1L, (long) r.width * (long) r.height);
				if (area < bestArea) {
					bestArea = area;
					bestId = id;
				}
			}
		}
		return bestId;
	}

	@Override
	public void mouseClicked(MouseEvent e) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("mouse released"); }
	}

	@Override
	public void mouseEntered(MouseEvent e) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("mouse entered"); }
	}

	@Override
	public void mouseExited(MouseEvent e) {
		if (hoveredOperatorId != null) {
			hoveredOperatorId = null;
			repaint();
		}
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("mouse exited"); }
	}
	
	public Integer getIdExplainPlan() {
        return idExplainPlan;
    }

	public Integer getSelectedOperatorId() {
		return selectedOperatorId;
	}

	/**
	 * Select an operator as if clicked: Properties/Sliders, blue outline, scroll into view.
	 */
	public void selectOperator(Integer id) {
		selectedOperatorId = id;
		notifySelectionDependents();
		repaint();
		if (id != null) {
			SwingUtilities.invokeLater(this::ensureSelectedOperatorVisible);
		}
	}

	/**
	 * Operators whose painted/label text contains {@code query} (case-insensitive substring).
	 * Empty query → empty list. Order is operator number, then id.
	 */
	public List<Integer> findOperatorIdsMatching(String query) {
		return findOperatorIdsMatching(query, false, false, false, false, false);
	}

	/**
	 * Text Find plus optional dashboard-warning filters. Selected warning
	 * checkboxes are combined with AND (operator must have every selected tag).
	 * A non-empty query further restricts by label text.
	 */
	public List<Integer> findOperatorIdsMatching(String query, boolean warnTime, boolean warnCost,
			boolean warnRows, boolean warnFilter, boolean warnHeap) {
		List<Integer> ids = new ArrayList<>();
		if (idExplainPlan == null) {
			return ids;
		}
		String trimmed = query == null ? "" : query.trim();
		boolean anyWarn = warnTime || warnCost || warnRows || warnFilter || warnHeap;
		if (trimmed.isEmpty() && !anyWarn) {
			return ids;
		}
		StringBuilder sql = new StringBuilder();
		sql.append("select id_explain_plan_property\n")
				.append("from explain_plan_operator_annotations\n")
				.append("where id_explain_plan = ").append(idExplainPlan).append("\n");
		if (anyWarn) {
			if (warnTime) {
				sql.append("and instr(coalesce(warning_tags, ''), '")
						.append(OperatorWarnings.TAG_TIME).append("') > 0\n");
			}
			if (warnCost) {
				sql.append("and instr(coalesce(warning_tags, ''), '")
						.append(OperatorWarnings.TAG_COST).append("') > 0\n");
			}
			if (warnRows) {
				sql.append("and instr(coalesce(warning_tags, ''), '")
						.append(OperatorWarnings.TAG_ROWS).append("') > 0\n");
			}
			if (warnFilter) {
				sql.append("and instr(coalesce(warning_tags, ''), '")
						.append(OperatorWarnings.TAG_FILTER).append("') > 0\n");
			}
			if (warnHeap) {
				sql.append("and instr(coalesce(warning_tags, ''), '")
						.append(OperatorWarnings.TAG_HEAP).append("') > 0\n");
			}
		}
		if (!trimmed.isEmpty()) {
			String likeLiteral = ("%" + escapeLikePattern(trimmed) + "%").replace("'", "''");
			sql.append("and (\n")
					.append("  lower(coalesce(north_1_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(south_1_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(south_2_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(south_3_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(south_4_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(south_5_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(arrow_text, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(node_type, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(relation_name, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append("  or lower(coalesce(warning_tags, '')) like lower('").append(likeLiteral)
					.append("') escape '\\'\n")
					.append(")\n");
		}
		sql.append("order by coalesce(operator_display_number, id_explain_plan_property), id_explain_plan_property;\n");
		JsonArray rows = Database.rows(sql.toString());
		if (rows == null) {
			return ids;
		}
		for (int i = 0; i < rows.size(); i++) {
			JsonObject row = (JsonObject) rows.get(i);
			Integer id = row.getInteger("id_explain_plan_property");
			if (id != null) {
				ids.add(id);
			}
		}
		return ids;
	}

	/** Escape {@code %}, {@code _}, and {@code \} for SQLite LIKE … ESCAPE '\'. */
	private static String escapeLikePattern(String raw) {
		StringBuilder sb = new StringBuilder(raw.length() + 8);
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			if (c == '\\' || c == '%' || c == '_') {
				sb.append('\\');
			}
			sb.append(c);
		}
		return sb.toString();
	}
}