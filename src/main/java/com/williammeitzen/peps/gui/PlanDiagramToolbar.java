package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.EnumMap;
import java.util.Hashtable;
import java.util.Map;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.plaf.basic.BasicSliderUI;

import com.formdev.flatlaf.FlatLaf;
import com.williammeitzen.peps.gui.Utils.LineThicknesses;
import com.williammeitzen.peps.gui.Utils.PercentageBy;

/**
 * Compact single-row controls for the Plan Diagram tab: Zoom, Line Thickness, Percentage By.
 */
public class PlanDiagramToolbar extends JPanel {

	private static final long serialVersionUID = 1L;
	private static final String NONE_AVAILABLE = "(none available)";
	public static final int ZOOM_MIN_PERCENT = 10;
	public static final int ZOOM_MAX_PERCENT = 400;

	private final JButton zoomMinusButton;
	private final JButton zoomPlusButton;
	private final JButton zoom100Button;
	private final JButton zoomFitButton;
	private final JLabel anonymizeBadge;
	private final JCheckBox zoomSliderCheckBox;
	private final JCheckBox findCheckBox;
	private final JSlider zoomSlider;
	private final JPanel zoomSliderSidePanel;
	private final JComboBox<LineThicknesses> lineThicknessCombo;
	private final JComboBox<Object> percentageByCombo;

	private final Map<LineThicknesses, Boolean> lineThicknessEnabled = new EnumMap<>(LineThicknesses.class);
	private final Map<PercentageBy, Boolean> percentageByEnabled = new EnumMap<>(PercentageBy.class);

	private ZoomToolbarListener zoomListener;
	private LineThicknessByRadioButtonsToolbarListener lineThicknessListener;
	private PercentageByRadioButtonsToolbarListener percentageByListener;
	private Runnable zoomSliderSyncHook;
	private Consumer<Boolean> zoomSliderVisibilityListener;
	private Consumer<Boolean> findVisibilityListener;
	private boolean suppressComboEvents;
	private boolean suppressZoomSliderEvents;
	private boolean suppressZoomSliderCheckBoxEvents;
	private boolean suppressFindCheckBoxEvents;
	private boolean percentageByNoneAvailable;

	/**
	 * Slider track floor for tick alignment (majors every 100 from 0).
	 * Zoom itself still clamps to {@link #ZOOM_MIN_PERCENT}.
	 */
	private static final int ZOOM_SLIDER_TRACK_MIN = 0;

	/**
	 * Track values for labels/ticks (top = zoomed in). Bottom value 0 is labeled
	 * {@link #ZOOM_MIN_PERCENT}% so hash marks line up with the numbers.
	 */
	private static final int[] ZOOM_SLIDER_LABEL_TRACK_VALUES = { 400, 300, 200, 100, 0 };

	public PlanDiagramToolbar() {
		super(new FlowLayout(FlowLayout.LEFT, 8, 2));
		setBorder(new EmptyBorder(2, 4, 2, 4));
		setOpaque(true);

		for (LineThicknesses value : LineThicknesses.values()) {
			lineThicknessEnabled.put(value, Boolean.TRUE);
		}
		for (PercentageBy value : PercentageBy.values()) {
			percentageByEnabled.put(value, Boolean.TRUE);
		}

		anonymizeBadge = PlanSourcePanel.createAnonymizeBadge();
		anonymizeBadge.setName("anonymizeBadge");

		zoomSliderCheckBox = new JCheckBox("Zoom slider");
		zoomSliderCheckBox.setToolTipText("Show the Zoom slider (vertical when tall, horizontal when wide)");
		zoomSliderCheckBox.setOpaque(false);
		zoomSliderCheckBox.setSelected(true);

		findCheckBox = new JCheckBox("Find");
		findCheckBox.setToolTipText("Show Find (Ctrl+F)");
		findCheckBox.setOpaque(false);
		findCheckBox.setSelected(false);
		zoomMinusButton = new JButton("-");
		zoomPlusButton = new JButton("+");
		zoom100Button = new JButton("100%");
		zoomFitButton = new JButton("Fit");
		zoomMinusButton.setMargin(new java.awt.Insets(2, 8, 2, 8));
		zoomPlusButton.setMargin(new java.awt.Insets(2, 8, 2, 8));
		zoom100Button.setMargin(new java.awt.Insets(2, 8, 2, 8));
		zoomFitButton.setMargin(new java.awt.Insets(2, 8, 2, 8));
		zoom100Button.setToolTipText("Reset zoom to the default 100% size");
		zoomFitButton.setToolTipText("Fit the entire plan diagram in the visible pane");
		zoomMinusButton.addActionListener(e -> {
			if (zoomListener != null) {
				zoomListener.zoomMinusEventOccurred();
			}
		});
		zoomPlusButton.addActionListener(e -> {
			if (zoomListener != null) {
				zoomListener.zoomPlusEventOccurred();
			}
		});
		zoom100Button.addActionListener(e -> {
			if (zoomListener != null) {
				zoomListener.zoom100EventOccurred();
			}
		});
		zoomFitButton.addActionListener(e -> {
			if (zoomListener != null) {
				zoomListener.zoomFitEventOccurred();
			}
		});

		// Vertical: higher % at top. Track is 0–400 so major ticks hit every 100%.
		zoomSlider = new JSlider(SwingConstants.VERTICAL, ZOOM_SLIDER_TRACK_MIN, ZOOM_MAX_PERCENT, 100);
		zoomSlider.setPaintTicks(true);
		zoomSlider.setSnapToTicks(false);
		zoomSlider.setPaintLabels(true);
		zoomSlider.setToolTipText(ZOOM_MAX_PERCENT + "% = most zoomed in; " + ZOOM_MIN_PERCENT
				+ "% = most zoomed out. Use Fit to jump to fit-to-window.");
		zoomSlider.setOpaque(false);
		applyZoomSliderPercentLabels();
		zoomSlider.addChangeListener(new ChangeListener() {
			@Override
			public void stateChanged(ChangeEvent e) {
				if (suppressZoomSliderEvents || zoomListener == null) {
					return;
				}
				// Apply only the zoom value — never recompute Fit/max here (that caused jerking).
				zoomListener.zoomPercentEventOccurred(sliderValueToZoomPercent(zoomSlider.getValue()));
			}
		});

		zoomSliderSidePanel = new JPanel(new BorderLayout(0, 2));
		zoomSliderSidePanel.setBorder(BorderFactory.createEmptyBorder(6, 2, 6, 2));
		zoomSliderSidePanel.setOpaque(true);
		zoomSliderSidePanel.add(zoomSlider, BorderLayout.CENTER);
		// Narrow strip: wide enough for the "Zoom" dock title and vertical % labels.
		zoomSliderSidePanel.setPreferredSize(new Dimension(72, 200));
		zoomSliderSidePanel.setMinimumSize(new Dimension(56, 48));
		zoomSliderSidePanel.setVisible(true);
		zoomSliderSidePanel.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				updateZoomSliderOrientation();
			}

			@Override
			public void componentShown(ComponentEvent e) {
				updateZoomSliderOrientation();
			}
		});

		zoomSliderCheckBox.addActionListener(e -> {
			if (suppressZoomSliderCheckBoxEvents) {
				return;
			}
			boolean show = zoomSliderCheckBox.isSelected();
			if (zoomSliderVisibilityListener != null) {
				zoomSliderVisibilityListener.accept(Boolean.valueOf(show));
			} else {
				zoomSliderSidePanel.setVisible(show);
				zoomSliderSidePanel.revalidate();
				java.awt.Container parent = zoomSliderSidePanel.getParent();
				if (parent != null) {
					parent.revalidate();
					parent.repaint();
				}
			}
			if (show && zoomSliderSyncHook != null) {
				zoomSliderSyncHook.run();
			}
		});

		lineThicknessCombo = new JComboBox<>(LineThicknesses.values());
		lineThicknessCombo.setName("lineThicknessCombo");
		lineThicknessCombo.setRenderer(new EnumComboRenderer<>());
		lineThicknessCombo.setSelectedItem(LineThicknesses.ACTUAL_DATA_MASS);
		lineThicknessCombo.putClientProperty("lastEnabledSelection", LineThicknesses.ACTUAL_DATA_MASS);
		sizeLineThicknessCombo();
		lineThicknessCombo.addActionListener(e -> {
			if (suppressComboEvents) {
				return;
			}
			LineThicknesses selected = (LineThicknesses) lineThicknessCombo.getSelectedItem();
			if (selected == null) {
				return;
			}
			if (!Boolean.TRUE.equals(lineThicknessEnabled.get(selected))) {
				revertLineThicknessSelection();
				return;
			}
			fireLineThickness(selected);
		});

		percentageByCombo = new JComboBox<>();
		for (PercentageBy value : PercentageBy.values()) {
			percentageByCombo.addItem(value);
		}
		percentageByCombo.setRenderer(new EnumComboRenderer<>());
		percentageByCombo.setSelectedItem(PercentageBy.EXCLUSIVE_TIME);
		percentageByCombo.putClientProperty("lastEnabledSelection", PercentageBy.EXCLUSIVE_TIME);
		percentageByCombo.setPrototypeDisplayValue(PercentageBy.TIME_DIFFERENCE);
		percentageByCombo.addActionListener(e -> {
			if (suppressComboEvents) {
				return;
			}
			Object selectedObj = percentageByCombo.getSelectedItem();
			if (!(selectedObj instanceof PercentageBy)) {
				return;
			}
			PercentageBy selected = (PercentageBy) selectedObj;
			if (!Boolean.TRUE.equals(percentageByEnabled.get(selected))) {
				revertPercentageBySelection();
				return;
			}
			firePercentageBy(selected);
		});

		findCheckBox.addActionListener(e -> {
			if (suppressFindCheckBoxEvents) {
				return;
			}
			if (findVisibilityListener != null) {
				findVisibilityListener.accept(Boolean.valueOf(findCheckBox.isSelected()));
			}
		});

		add(anonymizeBadge);
		add(zoomSliderCheckBox);
		if (!DiagramDockingPanel.AUXILIARY_DIAGRAM_DOCKS_ENABLED) {
			zoomSliderCheckBox.setSelected(false);
			zoomSliderCheckBox.setVisible(false);
			zoomSliderCheckBox.setEnabled(false);
		}
		add(zoomMinusButton);
		add(zoomPlusButton);
		add(zoom100Button);
		add(zoomFitButton);
		add(new JLabel("  Line Thickness:"));
		add(lineThicknessCombo);
		add(new JLabel("  Percentage By:"));
		add(percentageByCombo);
		add(findCheckBox);
		// Default/GTK starts with a fat trough; normalize before first paint.
		reinstallZoomSliderUI();
	}

	/** Show or hide the anonymize silhouette to the left of Zoom slider. */
	public void setAnonymizeBadgeVisible(boolean visible) {
		if (anonymizeBadge.isVisible() == visible) {
			return;
		}
		anonymizeBadge.setVisible(visible);
		revalidate();
		repaint();
	}

	/** Vertical zoom slider strip for the right edge of the Graph pane. */
	public JPanel getZoomSliderSidePanel() {
		return zoomSliderSidePanel;
	}

	public boolean isZoomSliderVisible() {
		return zoomSliderCheckBox.isSelected();
	}

	/**
	 * Align the knob with the diagram zoom. Range stays fixed at
	 * {@link #ZOOM_MIN_PERCENT}–{@link #ZOOM_MAX_PERCENT} (Fit is a jump target, not Max).
	 */
	public void refreshZoomSliderFromGraph(PlanGraphPanel graphPanel) {
		if (graphPanel == null) {
			syncZoomPercentage(100);
			return;
		}
		syncZoomPercentage(graphPanel.getZoomPercentage());
	}

	/** Keep the slider knob aligned after +/- / 100% / Fit / slider drag. */
	public void syncZoomPercentage(int zoomPercentage) {
		int knob = zoomPercentToSliderValue(zoomPercentage);
		if (zoomSlider.getValue() == knob
				&& zoomSlider.getMinimum() == ZOOM_SLIDER_TRACK_MIN
				&& zoomSlider.getMaximum() == ZOOM_MAX_PERCENT) {
			return;
		}
		suppressZoomSliderEvents = true;
		try {
			if (zoomSlider.getMinimum() != ZOOM_SLIDER_TRACK_MIN || zoomSlider.getMaximum() != ZOOM_MAX_PERCENT) {
				zoomSlider.setMinimum(ZOOM_SLIDER_TRACK_MIN);
				zoomSlider.setMaximum(ZOOM_MAX_PERCENT);
				applyZoomSliderPercentLabels();
			}
			zoomSlider.setValue(knob);
		} finally {
			suppressZoomSliderEvents = false;
		}
	}

	/** Map diagram zoom % onto the 0–400 track (10% sits on the bottom tick). */
	private static int zoomPercentToSliderValue(int zoomPercentage) {
		int zoom = Math.max(ZOOM_MIN_PERCENT, Math.min(ZOOM_MAX_PERCENT, zoomPercentage));
		return zoom <= ZOOM_MIN_PERCENT ? ZOOM_SLIDER_TRACK_MIN : zoom;
	}

	/** Map track value back to a valid zoom % (floor at {@link #ZOOM_MIN_PERCENT}). */
	private static int sliderValueToZoomPercent(int sliderValue) {
		return Math.max(ZOOM_MIN_PERCENT, Math.min(ZOOM_MAX_PERCENT, sliderValue));
	}

	private void applyZoomSliderPercentLabels() {
		Hashtable<Integer, JLabel> labels = new Hashtable<>();
		Font labelFont = zoomSlider.getFont().deriveFont(Font.PLAIN, 10f);
		for (int trackValue : ZOOM_SLIDER_LABEL_TRACK_VALUES) {
			int labelPercent = trackValue == ZOOM_SLIDER_TRACK_MIN ? ZOOM_MIN_PERCENT : trackValue;
			JLabel label = new JLabel(labelPercent + "%");
			label.setFont(labelFont);
			labels.put(Integer.valueOf(trackValue), label);
		}
		zoomSlider.setLabelTable(labels);
		// Majors at 0/100/200/300/400 (labeled); minors every 25% for denser hash marks.
		zoomSlider.setMajorTickSpacing(100);
		zoomSlider.setMinorTickSpacing(25);
		zoomSlider.setPaintTicks(true);
		zoomSlider.setPaintLabels(true);
	}

	/**
	 * Portrait (taller than wide) → vertical slider; landscape → horizontal.
	 * Vertical: 400% at top. Horizontal: 400% at right.
	 */
	private void updateZoomSliderOrientation() {
		int width = zoomSliderSidePanel.getWidth();
		int height = zoomSliderSidePanel.getHeight();
		if (width <= 0 || height <= 0) {
			return;
		}
		int orientation = width > height ? SwingConstants.HORIZONTAL : SwingConstants.VERTICAL;
		if (zoomSlider.getOrientation() == orientation) {
			return;
		}
		suppressZoomSliderEvents = true;
		try {
			int value = zoomSlider.getValue();
			zoomSlider.setOrientation(orientation);
			zoomSlider.setValue(value);
			applyZoomSliderPercentLabels();
		} finally {
			suppressZoomSliderEvents = false;
		}
		zoomSlider.revalidate();
		zoomSliderSidePanel.revalidate();
		zoomSliderSidePanel.repaint();
	}

	/**
	 * Per-diagram toolbar factory: every Plan Diagram tab owns an independent strip
	 * so zoom, line thickness, percentage-by, slider and Find state never bleed
	 * across diagrams. All controls act on {@code graphPanel} only.
	 */
	public static PlanDiagramToolbar createFor(final PlanGraphPanel graphPanel) {
		final PlanDiagramToolbar toolbar = new PlanDiagramToolbar();
		if (graphPanel == null) {
			return toolbar;
		}
		toolbar.setZoomToolbarListener(new ZoomToolbarListener() {
			@Override
			public void zoomPlusEventOccurred() {
				toolbar.applyZoomToGraph(graphPanel, graphPanel.getZoomPercentage() + 10, true);
			}

			@Override
			public void zoomMinusEventOccurred() {
				toolbar.applyZoomToGraph(graphPanel, graphPanel.getZoomPercentage() - 10, false);
			}

			@Override
			public void zoom100EventOccurred() {
				toolbar.applyZoomToGraph(graphPanel, 100, true);
			}

			@Override
			public void zoomFitEventOccurred() {
				toolbar.applyZoomToGraph(graphPanel, -1, false);
			}

			@Override
			public void zoomPercentEventOccurred(int zoomPercentage) {
				// Slider-driven: apply zoom only; do not rebuild slider max/Fit (that caused jerking).
				if (graphPanel.getZoomPercentage() == zoomPercentage) {
					return;
				}
				graphPanel.setZoomPercentage(zoomPercentage);
				graphPanel.refreshScrollableSizeAfterZoom(true);
			}
		});
		toolbar.setZoomSliderSyncHook(() -> toolbar.refreshZoomSliderFromGraph(graphPanel));
		toolbar.setLineThicknessListener(new LineThicknessByRadioButtonsToolbarListener() {
			@Override
			public void lineThicknessByActualMassEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ACTUAL_DATA_MASS);
			}

			@Override
			public void lineThicknessByEstimatedMassEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ESTIMATED_DATA_MASS);
			}

			@Override
			public void lineThicknessByActualRowsEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ACTUAL_ROWS);
			}

			@Override
			public void lineThicknessByEstimatedRowsEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ESTIMATED_ROWS);
			}

			@Override
			public void lineThicknessByActualVsEstimatedRowsRatioEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO);
			}

			@Override
			public void lineThicknessByActualVsEstimatedMassRatioEventOccurred() {
				toolbar.applyLineThicknessToGraph(graphPanel, LineThicknesses.ACTUAL_VS_ESTIMATED_MASS_RATIO);
			}
		});
		toolbar.setPercentageByListener(new PercentageByRadioButtonsToolbarListener() {
			@Override
			public void percentageByCostEventOccurred() {
				toolbar.applyPercentageByToGraph(graphPanel, PercentageBy.COST);
			}

			@Override
			public void percentageByExclusiveTimeEventOccurred() {
				toolbar.applyPercentageByToGraph(graphPanel, PercentageBy.EXCLUSIVE_TIME);
			}

			@Override
			public void percentageByTimeDifferenceEventOccurred() {
				toolbar.applyPercentageByToGraph(graphPanel, PercentageBy.TIME_DIFFERENCE);
			}
		});
		return toolbar;
	}

	/** +/-/100/Fit button path: set zoom on the graph, refresh scroll, sync this toolbar's slider. */
	private void applyZoomToGraph(PlanGraphPanel graphPanel, int zoomPct, boolean keepSelectedVisible) {
		graphPanel.setZoomPercentage(zoomPct);
		graphPanel.refreshScrollableSizeAfterZoom(keepSelectedVisible);
		syncZoomPercentage(graphPanel.getZoomPercentage());
	}

	/** Line-thickness path: mirror selection on this toolbar, then restyle the graph. */
	private void applyLineThicknessToGraph(PlanGraphPanel graphPanel, LineThicknesses lineThickness) {
		setSelectedLineThickness(lineThickness);
		graphPanel.setLineThicknessBy(lineThickness);
		graphPanel.repaint();
	}

	/** Percentage-by path: mirror selection on this toolbar, then restyle the graph. */
	private void applyPercentageByToGraph(PlanGraphPanel graphPanel, PercentageBy percentageBy) {
		setSelectedPercentageBy(percentageBy);
		graphPanel.setPercentageBy(percentageBy);
		graphPanel.repaint();
	}

	public void setZoomToolbarListener(ZoomToolbarListener listener) {
		this.zoomListener = listener;
	}

	/** Called when the Slider checkbox is turned on so the knob can match the current diagram. */
	public void setZoomSliderSyncHook(Runnable hook) {
		this.zoomSliderSyncHook = hook;
	}

	/** Show/hide the Zoom dockable (or fallback side panel) when the Slider checkbox changes. */
	public void setZoomSliderVisibilityListener(Consumer<Boolean> listener) {
		this.zoomSliderVisibilityListener = listener;
	}

	/** Keep the Slider checkbox aligned when the Zoom dockable is closed or reopened. */
	public void setZoomSliderCheckboxSelected(boolean selected) {
		if (zoomSliderCheckBox.isSelected() == selected) {
			return;
		}
		suppressZoomSliderCheckBoxEvents = true;
		try {
			zoomSliderCheckBox.setSelected(selected);
		} finally {
			suppressZoomSliderCheckBoxEvents = false;
		}
	}

	public boolean isZoomSliderCheckboxEventSuppressed() {
		return suppressZoomSliderCheckBoxEvents;
	}

	/** Show/hide the Find strip when the Find checkbox changes. */
	public void setFindVisibilityListener(Consumer<Boolean> listener) {
		this.findVisibilityListener = listener;
	}

	/** Keep the Find checkbox aligned when Find is opened (Ctrl+F) or closed (Esc / ×). */
	public void setFindCheckboxSelected(boolean selected) {
		if (findCheckBox.isSelected() == selected) {
			return;
		}
		suppressFindCheckBoxEvents = true;
		try {
			findCheckBox.setSelected(selected);
		} finally {
			suppressFindCheckBoxEvents = false;
		}
	}

	public boolean isFindCheckboxSelected() {
		return findCheckBox.isSelected();
	}

	public void setLineThicknessListener(LineThicknessByRadioButtonsToolbarListener listener) {
		this.lineThicknessListener = listener;
	}

	public void setPercentageByListener(PercentageByRadioButtonsToolbarListener listener) {
		this.percentageByListener = listener;
	}

	public void setLineThicknessOptionEnabled(LineThicknesses option, boolean enabled) {
		lineThicknessEnabled.put(option, enabled);
		if (enabled) {
			lineThicknessCombo.setEnabled(true);
		}
		lineThicknessCombo.repaint();
	}

	public void setPercentageByOptionEnabled(PercentageBy option, boolean enabled) {
		percentageByEnabled.put(option, enabled);
		percentageByCombo.repaint();
	}

	public void setAllDiagramOptionsEnabled(boolean enabled) {
		for (LineThicknesses value : LineThicknesses.values()) {
			lineThicknessEnabled.put(value, enabled);
		}
		for (PercentageBy value : PercentageBy.values()) {
			percentageByEnabled.put(value, enabled);
		}
		lineThicknessCombo.setEnabled(enabled);
		refreshPercentageByAvailability();
		lineThicknessCombo.repaint();
	}

	/** Re-enable the combo widgets after a plan diagram has data (options may still be greyed individually). */
	public void setCombosEnabled(boolean enabled) {
		lineThicknessCombo.setEnabled(enabled);
		if (!enabled) {
			percentageByCombo.setEnabled(false);
		} else {
			refreshPercentageByAvailability();
		}
	}

	/**
	 * Rebuild Percentage By so it lists real options when any metric exists, or
	 * shows "(none available)" when costs and timing are both off.
	 */
	public void refreshPercentageByAvailability() {
		suppressComboEvents = true;
		try {
			boolean anyEnabled = false;
			for (PercentageBy value : PercentageBy.values()) {
				if (Boolean.TRUE.equals(percentageByEnabled.get(value))) {
					anyEnabled = true;
					break;
				}
			}
			percentageByNoneAvailable = !anyEnabled;
			Object previous = percentageByCombo.getSelectedItem();
			percentageByCombo.removeAllItems();
			if (!anyEnabled) {
				percentageByCombo.addItem(NONE_AVAILABLE);
				percentageByCombo.setSelectedItem(NONE_AVAILABLE);
				percentageByCombo.setEnabled(false);
				return;
			}
			for (PercentageBy value : PercentageBy.values()) {
				percentageByCombo.addItem(value);
			}
			percentageByCombo.setEnabled(true);
			PercentageBy restore = null;
			if (previous instanceof PercentageBy
					&& Boolean.TRUE.equals(percentageByEnabled.get(previous))) {
				restore = (PercentageBy) previous;
			} else {
				Object prior = percentageByCombo.getClientProperty("lastEnabledSelection");
				if (prior instanceof PercentageBy
						&& Boolean.TRUE.equals(percentageByEnabled.get(prior))) {
					restore = (PercentageBy) prior;
				}
			}
			if (restore == null) {
				PercentageBy[] fallbackOrder = {
						PercentageBy.EXCLUSIVE_TIME,
						PercentageBy.COST,
						PercentageBy.TIME_DIFFERENCE
				};
				for (PercentageBy value : fallbackOrder) {
					if (Boolean.TRUE.equals(percentageByEnabled.get(value))) {
						restore = value;
						break;
					}
				}
			}
			if (restore != null) {
				percentageByCombo.setSelectedItem(restore);
				percentageByCombo.putClientProperty("lastEnabledSelection", restore);
			}
		} finally {
			suppressComboEvents = false;
		}
		percentageByCombo.repaint();
	}

	public boolean isPercentageByNoneAvailable() {
		return percentageByNoneAvailable;
	}

	public void setSelectedLineThickness(LineThicknesses value) {
		suppressComboEvents = true;
		try {
			lineThicknessCombo.setSelectedItem(value);
			if (value != null && Boolean.TRUE.equals(lineThicknessEnabled.get(value))) {
				lineThicknessCombo.putClientProperty("lastEnabledSelection", value);
			}
		} finally {
			suppressComboEvents = false;
		}
	}

	public void setSelectedPercentageBy(PercentageBy value) {
		if (percentageByNoneAvailable) {
			return;
		}
		suppressComboEvents = true;
		try {
			percentageByCombo.setSelectedItem(value);
			if (value != null && Boolean.TRUE.equals(percentageByEnabled.get(value))) {
				percentageByCombo.putClientProperty("lastEnabledSelection", value);
			}
		} finally {
			suppressComboEvents = false;
		}
	}

	/** Select an option and notify listeners (used when falling back from a disabled mode). */
	public void selectAndFireLineThickness(LineThicknesses value) {
		setSelectedLineThickness(value);
		fireLineThickness(value);
	}

	public void selectAndFirePercentageBy(PercentageBy value) {
		setSelectedPercentageBy(value);
		firePercentageBy(value);
	}

	private void revertLineThicknessSelection() {
		LineThicknesses current = null;
		for (LineThicknesses value : LineThicknesses.values()) {
			if (Boolean.TRUE.equals(lineThicknessEnabled.get(value))) {
				// Prefer keeping prior enabled selection if still selected elsewhere isn't available;
				// fall back to first enabled option.
				if (current == null) {
					current = value;
				}
			}
		}
		Object prior = lineThicknessCombo.getClientProperty("lastEnabledSelection");
		if (prior instanceof LineThicknesses
				&& Boolean.TRUE.equals(lineThicknessEnabled.get(prior))) {
			current = (LineThicknesses) prior;
		}
		if (current != null) {
			setSelectedLineThickness(current);
		}
	}

	private void revertPercentageBySelection() {
		if (percentageByNoneAvailable) {
			suppressComboEvents = true;
			try {
				percentageByCombo.setSelectedItem(NONE_AVAILABLE);
			} finally {
				suppressComboEvents = false;
			}
			return;
		}
		PercentageBy current = null;
		for (PercentageBy value : PercentageBy.values()) {
			if (Boolean.TRUE.equals(percentageByEnabled.get(value))) {
				if (current == null) {
					current = value;
				}
			}
		}
		Object prior = percentageByCombo.getClientProperty("lastEnabledSelection");
		if (prior instanceof PercentageBy
				&& Boolean.TRUE.equals(percentageByEnabled.get(prior))) {
			current = (PercentageBy) prior;
		}
		if (current != null) {
			setSelectedPercentageBy(current);
		}
	}

	private void fireLineThickness(LineThicknesses selected) {
		if (lineThicknessListener == null || selected == null) {
			return;
		}
		lineThicknessCombo.putClientProperty("lastEnabledSelection", selected);
		switch (selected) {
		case ACTUAL_DATA_MASS:
			lineThicknessListener.lineThicknessByActualMassEventOccurred();
			break;
		case ESTIMATED_DATA_MASS:
			lineThicknessListener.lineThicknessByEstimatedMassEventOccurred();
			break;
		case ACTUAL_ROWS:
			lineThicknessListener.lineThicknessByActualRowsEventOccurred();
			break;
		case ESTIMATED_ROWS:
			lineThicknessListener.lineThicknessByEstimatedRowsEventOccurred();
			break;
		case ACTUAL_VS_ESTIMATED_ROWS_RATIO:
			lineThicknessListener.lineThicknessByActualVsEstimatedRowsRatioEventOccurred();
			break;
		case ACTUAL_VS_ESTIMATED_MASS_RATIO:
			lineThicknessListener.lineThicknessByActualVsEstimatedMassRatioEventOccurred();
			break;
		default:
			break;
		}
	}

	private void firePercentageBy(PercentageBy selected) {
		if (percentageByListener == null || selected == null) {
			return;
		}
		percentageByCombo.putClientProperty("lastEnabledSelection", selected);
		switch (selected) {
		case COST:
			percentageByListener.percentageByCostEventOccurred();
			break;
		case EXCLUSIVE_TIME:
			percentageByListener.percentageByExclusiveTimeEventOccurred();
			break;
		case TIME_DIFFERENCE:
			percentageByListener.percentageByTimeDifferenceEventOccurred();
			break;
		default:
			break;
		}
	}

	/**
	 * Size the closed combo for the widest label. "Rows Ratio" can be wider than
	 * "Mass Ratio" in a proportional font, and the drop-down button needs extra room.
	 */
	private void sizeLineThicknessCombo() {
		LineThicknesses widest = LineThicknesses.ACTUAL_VS_ESTIMATED_ROWS_RATIO;
		FontMetrics metrics = lineThicknessCombo.getFontMetrics(lineThicknessCombo.getFont());
		int widestText = 0;
		for (LineThicknesses value : LineThicknesses.values()) {
			int textWidth = metrics.stringWidth(displayName(value));
			if (textWidth > widestText) {
				widestText = textWidth;
				widest = value;
			}
		}
		lineThicknessCombo.setPrototypeDisplayValue(widest);
		Dimension preferred = lineThicknessCombo.getPreferredSize();
		int width = Math.max(preferred.width, widestText + 40);
		Dimension sized = new Dimension(width, preferred.height);
		lineThicknessCombo.setPreferredSize(sized);
		lineThicknessCombo.setMinimumSize(sized);
	}

	static String displayName(LineThicknesses value) {
		if (value == null) {
			return "";
		}
		switch (value) {
		case ACTUAL_DATA_MASS:
			return "Mass (using Actual Rows)";
		case ESTIMATED_DATA_MASS:
			return "Mass (using Est Rows)";
		case ACTUAL_ROWS:
			return "Actual Rows";
		case ESTIMATED_ROWS:
			return "Estimated Rows";
		case ACTUAL_VS_ESTIMATED_ROWS_RATIO:
			return "Actual vs Estimated Rows Ratio";
		case ACTUAL_VS_ESTIMATED_MASS_RATIO:
			return "Actual vs Estimated Mass Ratio";
		default:
			return value.name();
		}
	}

	static String displayName(PercentageBy value) {
		if (value == null) {
			return "";
		}
		switch (value) {
		case COST:
			return "Cost";
		case EXCLUSIVE_TIME:
			return "Operator Time";
		case TIME_DIFFERENCE:
			return "Time Difference";
		default:
			return value.name();
		}
	}

	/** Keep diagram toolbar fill readable after View → color-scheme changes. */
	public void syncThemeSurfaces() {
		setOpaque(true);
		setBackground(UiTheme.uiColor(UiTheme.surfaceColor()));
		for (Component child : getComponents()) {
			if (child instanceof JLabel || child instanceof JCheckBox) {
				child.setForeground(UIManager.getColor("Label.foreground"));
			}
		}
		if (zoomSliderSidePanel != null) {
			zoomSliderSidePanel.setOpaque(true);
			zoomSliderSidePanel.setBackground(UiTheme.uiColor(UiTheme.surfaceColor()));
		}
		reinstallZoomSliderUI();
		revalidate();
		repaint();
	}

	/**
	 * Reinstall Zoom slider LAF UI after scheme swaps. Dark→Default→Dark otherwise
	 * can leave ticks/labels without the FlatLaf track line.
	 * <p>
	 * FlatLaf (Light/Dark): use the LAF slider UI, and do not setBackground —
	 * FlatSliderUI paints the track with the component background whenever it is
	 * not the same object as {@code Slider.background} (invisible on the Zoom pane).
	 * <p>
	 * System LAF (Default on Linux GTK): GTK draws a fat trough + circle thumb.
	 * Install a thin-track BasicSliderUI so Zoom matches Light/Dark.
	 */
	public void reinstallZoomSliderUI() {
		if (zoomSlider == null) {
			return;
		}
		int orientation = zoomSlider.getOrientation();
		int value = zoomSlider.getValue();
		if (UIManager.getLookAndFeel() instanceof FlatLaf) {
			zoomSlider.updateUI();
		} else {
			zoomSlider.setUI(new ThinTrackZoomSliderUI(zoomSlider));
		}
		zoomSlider.setOrientation(orientation);
		zoomSlider.setValue(value);
		zoomSlider.setOpaque(false);
		applyZoomSliderPercentLabels();
		Color labelFg = UIManager.getColor("Label.foreground");
		java.util.Dictionary<?, ?> labels = zoomSlider.getLabelTable();
		if (labels != null && labelFg != null) {
			java.util.Enumeration<?> labelValues = labels.elements();
			while (labelValues.hasMoreElements()) {
				Object label = labelValues.nextElement();
				if (label instanceof JLabel) {
					((JLabel) label).setForeground(labelFg);
				}
			}
		}
		zoomSlider.revalidate();
		zoomSlider.repaint();
		if (zoomSliderSidePanel != null) {
			zoomSliderSidePanel.revalidate();
			zoomSliderSidePanel.repaint();
		}
	}

	/**
	 * Thin track + arrow thumb for system LAFs (notably Linux GTK Default), matching
	 * the FlatLaf Zoom chrome used in Light/Dark.
	 */
	private static final class ThinTrackZoomSliderUI extends BasicSliderUI {
		private static final int TRACK_THICKNESS = 3;
		private static final int THUMB_LENGTH = 12;
		private static final int THUMB_DEPTH = 8;

		ThinTrackZoomSliderUI(JSlider slider) {
			super(slider);
		}

		@Override
		public void paintTrack(Graphics g) {
			if (trackRect == null) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				Color track = UIManager.getColor("Slider.trackColor");
				if (track == null) {
					track = UIManager.getColor("Slider.foreground");
				}
				if (track == null) {
					track = UIManager.getColor("Label.foreground");
				}
				if (track == null) {
					track = Color.GRAY;
				}
				g2.setColor(track);
				if (slider.getOrientation() == SwingConstants.VERTICAL) {
					int x = trackRect.x + (trackRect.width - TRACK_THICKNESS) / 2;
					g2.fillRect(x, trackRect.y, TRACK_THICKNESS, trackRect.height);
				} else {
					int y = trackRect.y + (trackRect.height - TRACK_THICKNESS) / 2;
					g2.fillRect(trackRect.x, y, trackRect.width, TRACK_THICKNESS);
				}
			} finally {
				g2.dispose();
			}
		}

		@Override
		public void paintThumb(Graphics g) {
			if (thumbRect == null) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				Color thumb = UIManager.getColor("Slider.thumbColor");
				if (thumb == null) {
					thumb = UIManager.getColor("Slider.foreground");
				}
				if (thumb == null) {
					thumb = new Color(0x3B, 0x82, 0xF6);
				}
				g2.setColor(thumb);
				int cx = thumbRect.x + thumbRect.width / 2;
				int cy = thumbRect.y + thumbRect.height / 2;
				Polygon arrow = new Polygon();
				if (slider.getOrientation() == SwingConstants.VERTICAL) {
					arrow.addPoint(cx - THUMB_DEPTH, cy - THUMB_LENGTH / 2);
					arrow.addPoint(cx - THUMB_DEPTH, cy + THUMB_LENGTH / 2);
					arrow.addPoint(cx + THUMB_DEPTH / 2, cy);
				} else {
					arrow.addPoint(cx - THUMB_LENGTH / 2, cy - THUMB_DEPTH);
					arrow.addPoint(cx + THUMB_LENGTH / 2, cy - THUMB_DEPTH);
					arrow.addPoint(cx, cy + THUMB_DEPTH / 2);
				}
				g2.fillPolygon(arrow);
			} finally {
				g2.dispose();
			}
		}
	}

	private final class EnumComboRenderer<E> extends DefaultListCellRenderer {
		private static final long serialVersionUID = 1L;

		@Override
		public Component getListCellRendererComponent(JList<?> list, Object value, int index,
				boolean isSelected, boolean cellHasFocus) {
			Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
			boolean enabled = true;
			if (value instanceof LineThicknesses) {
				setText(displayName((LineThicknesses) value));
				enabled = Boolean.TRUE.equals(lineThicknessEnabled.get(value));
			} else if (value instanceof PercentageBy) {
				setText(displayName((PercentageBy) value));
				enabled = Boolean.TRUE.equals(percentageByEnabled.get(value));
			} else if (NONE_AVAILABLE.equals(value)) {
				setText(NONE_AVAILABLE);
				enabled = false;
			}
			if (!enabled) {
				setForeground(Color.GRAY);
				setFont(getFont().deriveFont(Font.ITALIC));
			}
			return c;
		}
	}
}
