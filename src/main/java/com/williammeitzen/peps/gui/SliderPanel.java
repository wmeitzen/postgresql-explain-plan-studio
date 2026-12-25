package com.williammeitzen.peps.gui;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.IllegalComponentStateException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;
import java.util.Dictionary;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.function.IntUnaryOperator;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.border.EmptyBorder;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSlider;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.plaf.basic.BasicSliderUI;

import org.json.simple.JsonObject;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.ui.FlatSliderUI;
import com.williammeitzen.peps.model.Database;

public class SliderPanel extends JPanel implements Scrollable {

	private static final long serialVersionUID = 1L;

	private static final int SLIDER_PREFERRED_WIDTH = 600;
	/**
	 * Track + ticks + ruler labels only. Needs enough height for FlatLaf track/thumb,
	 * major ticks, and the full descenders of tick numbers without clipping.
	 */
	private static final int SLIDER_PREFERRED_HEIGHT = 56;
	/** Tight row for the live value (e.g. 0.00 sec) above the thumb. */
	private static final int THUMB_VALUE_TRACK_HEIGHT = 14;
	private static final int THUMB_VALUE_TRACK_WIDTH = 52;
	/**
	 * Content band: live value row + slider (track through tick labels). No extra packing —
	 * that became empty strips above the track and under the ruler.
	 */
	private static final int PANEL_SLIDER_BAND_HEIGHT_BASE =
			THUMB_VALUE_TRACK_HEIGHT + SLIDER_PREFERRED_HEIGHT;
	/** Room for tick labels + track/thumb + current-value column in portrait. */
	private static final int SLIDER_VERTICAL_PREFERRED_WIDTH = 168;
	/** Do not let the side dock shrink past the vertical thumb/labels. */
	public static final int PANEL_MINIMUM_WIDTH = 168;
	/** Landscape GridBag top inset around the slider host (bottom packs to 0). */
	private static final int LANDSCAPE_BAND_TOP_INSET = 0;
	/**
	 * Extra space for the stack tab strip above the content band. SplitDockStation leaf
	 * minimums should use {@code panelSliderBandHeight() + PANEL_SLIDER_TAB_STRIP}.
	 */
	public static final int PANEL_SLIDER_TAB_STRIP = 36;

	/**
	 * Height of the <em>content inside</em> a slider tab (not including the tab strip):
	 * current-value label through the tick/ruler labels. OS/DPI-aware.
	 */
	public static int panelSliderBandHeight() {
		return PANEL_SLIDER_BAND_HEIGHT_BASE;
	}

	/**
	 * Extra height for the opening size only: one line of tick numbers, plus a little
	 * air so the baseline is not clipped. The minimum band stays {@link #panelSliderBandHeight()}.
	 */
	public static int defaultHeightExtra() {
		return tickLabel("0").getPreferredSize().height + 4;
	}

	/** Landscape track + ruler tick labels (no leftover empty band). */
	private static int landscapeSliderPreferredHeight() {
		return SLIDER_PREFERRED_HEIGHT;
	}

	/** Preferred compact panel height when showing the landscape slider band. */
	private static int panelCompactHeight() {
		return panelSliderBandHeight();
	}

	private static final String TIME_MODE_LABEL_FULL = "Time Difference Slider";
	private static final String COST_MODE_LABEL_FULL = "Cost Slider";
	/** Shown in a Time or Cost tab when the plan has no usable values for that metric. */
	public static final String NO_METRIC_VALUES_MESSAGE = "No cost/time values were found in the plan";
	/** Longest → shortest radio labels; pick the longest pair that fits the row. */
	private static final String[][] MODE_LABEL_TIERS = {
			{ "Time Difference Slider", "Cost Slider" },
			{ "Time Difference", "Cost Slider" },
			{ "Time Diff", "Cost" },
			{ "Time", "Cost" },
	};
	
	private JLabel timeSliderLabel;
	private JLabel costSliderLabel;
	private JLabel formattedCurrentTime;
	private JLabel formattedCurrentCost;
	/** Value shown directly above the slider thumb (3-digit style). */
	private JLabel thumbValueLabel;
	private JPanel thumbValueTrack;
	private JPanel sliderHost;
	private JPanel radioRow;
	private JLabel propertiesDetails;
	private JRadioButton timeSliderRB;
	private JRadioButton costSliderRB;
	/** Selected operator caption beside the radio buttons, e.g. "(35) Hash Join w/Filter". */
	private JLabel selectedOperatorLabel;
	private boolean modeLabelListenerInstalled;
	private boolean updatingSliderChrome;
	/** True while a press that started inside this slider has not been released. */
	private boolean thumbDragArmed;
	private int lastSliderOrientation = -1;
	/** Totals captured when the ruler is built, so a thumb drag does not query on every pixel. */
	private Double cachedPlanTotalTimeMs;
	private Double cachedPlanTotalCost;
	private JViewport watchedViewport;
	private final ComponentAdapter viewportResizeListener = new ComponentAdapter() {
		@Override
		public void componentResized(ComponentEvent e) {
			updateSliderChrome();
		}
	};
	private Integer selectedOperatorId;
	/** Absolute start/end on the active slider scale (ms or cost units). */
	private Double selectedSpanStart;
	private Double selectedSpanEnd;
	/** Active slider that shows the selected-operator span bar. */
	private JSlider spanSlider;
	/**
	 * When non-null, this panel is locked to Time or Cost (no mode radios) so each
	 * metric can live in its own dock tab.
	 */
	private final Integer fixedSliderType;

//	private Double fltPlanTotalTimeMs;
	private JSlider timeSlider;
	private JSlider costSlider;
	private PlanGraphPanel planGraphPanel = null;
	private Hashtable<Integer, JLabel> position;
	private int sliderType; // 1 = time slider, 2 = cost slider
	public static int SLIDER_TYPE_TIME = 1;
	public static int SLIDER_TYPE_COST = 2;
	/** Fraction digits for cost tick/thumb labels when the plan total is sub-unit. */
	private int costDisplayFractionDigits = 2;
	private static final Color SPAN_BAR_TIME = new Color(0, 190, 0, 150);
	private static final Color SPAN_BAR_COST = new Color(100, 116, 139, 170);
	private static final Color SPAN_BAR_TIME_DARK = new Color(74, 222, 128, 180);
	private static final Color SPAN_BAR_COST_DARK = new Color(148, 163, 184, 180);
	
	//private GridBagConstraints gc;
	
	public SliderPanel(PlanGraphPanel graphPanel) {
		this(graphPanel, null);
	}

	/**
	 * @param fixedSliderType {@link #SLIDER_TYPE_TIME}, {@link #SLIDER_TYPE_COST}, or
	 *        null for the combined panel with mode radios
	 */
	public SliderPanel(PlanGraphPanel graphPanel, Integer fixedSliderType) {
		planGraphPanel = graphPanel;
		this.fixedSliderType = fixedSliderType;
		setMinimumSize(new Dimension(PANEL_MINIMUM_WIDTH, panelCompactHeight()));
		setPreferredSize(new Dimension(SLIDER_PREFERRED_WIDTH, panelCompactHeight()));

		//createComponents_OLD();
		createComponents();
		
		//layoutComponents_OLD();
		layoutComponents();
		installModeLabelResizeListener();
		installScreenDragCapture();
		SwingUtilities.invokeLater(this::updateSliderChrome);
	}

	/** Locked mode for a single-metric dock tab, or null when radios choose the mode. */
	public Integer getFixedSliderType() {
		return fixedSliderType;
	}

	/** Make the diagram use this panel's metric when its dock tab is selected. */
	void activateFixedModeOnGraph() {
		if (fixedSliderType == null || planGraphPanel == null || !isShowing()) {
			return;
		}
		boolean modeChanged = planGraphPanel.getSliderType() != fixedSliderType.intValue();
		if (modeChanged) {
			planGraphPanel.setSliderType(fixedSliderType.intValue());
		}
		// The span is computed for the metric that was active at selection time, so the
		// other tab still has the previous line until the operator is clicked again.
		Integer selected = planGraphPanel.getSelectedOperatorId();
		if (selected != null && (modeChanged || selectedOperatorId == null || !selected.equals(selectedOperatorId))) {
			showSelectedOperator(selected);
		}
		// Operator fill is painted from the active slider type — refresh immediately on
		// tab selection, not only after the thumb moves.
		planGraphPanel.repaint();
	}

	public void setPlanGraphPanel(PlanGraphPanel graphPanel) {
		planGraphPanel = graphPanel;
		selectedOperatorId = null;
		selectedSpanStart = null;
		selectedSpanEnd = null;
		spanSlider = null;
		if (selectedOperatorLabel != null) {
			selectedOperatorLabel.setText("");
		}
	}
	
	private static int dblRoundedToInt(Double dblValue) {
		if (dblValue == null)
			return 0;
		return (int) Math.round(dblValue);
	}

	public void paint() {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("SliderPanel().paint()"); }
		//createComponents();
		//layoutComponents();
	}
	
/*
	private String dblRoundedToString(Double dblValue) {
		return Integer.toString(dblRoundedToInt(dblValue));
	}
*/
	
/*
	public void paintComponent(Graphics g) {
		layoutComponents();
	}
*/
	
	public void paintComponent(Graphics g) {
		super.paintComponent(g);
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("SliderPanel().paintComponent()"); }
		//this.removeAll();
		//createComponents(); // causes recursion if paint() also has createComponents()
		//layoutComponents();
		//repaint(); // causes recursion by calling paint() which I think calls paintComponent()
	}
	
	public void refreshComponents() {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("SliderPanel().refreshComponents()"); }
		this.removeAll();
		createComponents();
		layoutComponents();
		lastSliderOrientation = -1;
		updateSliderChrome();
		repaint();
	}


	
	public void createComponents() {
		
		Double planTotalTimeMs;
		Double planTotalCost;
		boolean bolShowProperties = false;
		boolean bolShowSQL = false;
		String strSQL;
		JsonObject jsnRow;

		int idExplainPlan = (planGraphPanel != null && planGraphPanel.getIdExplainPlan() != null)
				? planGraphPanel.getIdExplainPlan().intValue() : -1;

		ButtonGroup sliderLabelButtonGroup = new ButtonGroup();
		timeSliderRB = new JRadioButton(TIME_MODE_LABEL_FULL);
		costSliderRB = new JRadioButton(COST_MODE_LABEL_FULL);
		timeSliderRB.setToolTipText(TIME_MODE_LABEL_FULL);
		costSliderRB.setToolTipText(COST_MODE_LABEL_FULL);

		boolean bolEnableCost = false;
		boolean bolEnableExclusiveTime = false;
		boolean bolEnableTimeDifference = false;
		if (idExplainPlan >= 0) {
			strSQL = "select cost_enabled, exclusive_time_enabled, time_difference_enabled\n"
					+ "from explain_plan_generated_values where id_explain_plan = " + idExplainPlan;
			if (bolShowSQL == true) { System.out.println(strSQL); }
			jsnRow = Database.row(strSQL);
			if (jsnRow != null) {
				bolEnableCost = Utils.objectToBoolean(jsnRow.get("cost_enabled"));
				bolEnableExclusiveTime = Utils.objectToBoolean(jsnRow.get("exclusive_time_enabled"));
				bolEnableTimeDifference = Utils.objectToBoolean(jsnRow.get("time_difference_enabled"));
			}
		}
/*
		if (bolEnableCost == false)
			costSliderRB.setEnabled(false);
		if (bolEnableExclusiveTime == false && bolEnableTimeDifference == false)
			timeSliderRB.setEnabled(false);
*/
		if (bolShowProperties == true) { System.out.println("bolEnableCost: " + bolEnableCost); }
		costSliderRB.setEnabled(bolEnableCost);
		if (bolShowProperties == true) { System.out.println("bolEnableExclusiveTime: " + bolEnableExclusiveTime); }
		if (bolShowProperties == true) { System.out.println("bolEnableTimeDifference: " + bolEnableTimeDifference); }
		timeSliderRB.setEnabled(bolEnableExclusiveTime || bolEnableTimeDifference);

		boolean timeEnabled = timeSliderRB.isEnabled();
		boolean costEnabled = costSliderRB.isEnabled();
		int preferredType = planGraphPanel != null
				? PlanGraphPanel.getPreferredSliderType()
				: SliderPanel.SLIDER_TYPE_COST;
		int sliderType;
		if (fixedSliderType != null) {
			sliderType = fixedSliderType.intValue();
		} else if (preferredType == SliderPanel.SLIDER_TYPE_TIME && timeEnabled) {
			sliderType = SliderPanel.SLIDER_TYPE_TIME;
		} else if (preferredType == SliderPanel.SLIDER_TYPE_COST && costEnabled) {
			sliderType = SliderPanel.SLIDER_TYPE_COST;
		} else if (timeEnabled) {
			sliderType = SliderPanel.SLIDER_TYPE_TIME;
		} else if (costEnabled) {
			sliderType = SliderPanel.SLIDER_TYPE_COST;
		} else {
			sliderType = preferredType;
		}
		if (planGraphPanel != null && planGraphPanel.getSliderType() != sliderType
				&& fixedSliderType == null) {
			planGraphPanel.applySliderTypeForPlan(sliderType);
		}
		if (sliderType == SliderPanel.SLIDER_TYPE_TIME && timeEnabled) {
			timeSliderRB.setSelected(true);
		} else if (sliderType == SliderPanel.SLIDER_TYPE_COST && costEnabled) {
			costSliderRB.setSelected(true);
		} else if (sliderType != SliderPanel.SLIDER_TYPE_TIME && sliderType != SliderPanel.SLIDER_TYPE_COST) {
			System.out.println("Error in SliderPanel.createComponents(): Unknown slider type");
		}
		sliderLabelButtonGroup.add(timeSliderRB);
		sliderLabelButtonGroup.add(costSliderRB);
		
		timeSliderLabel = new JLabel(TIME_MODE_LABEL_FULL);
		costSliderLabel = new JLabel(COST_MODE_LABEL_FULL);

		if (costSliderRB.isEnabled() == false) {
			costSliderLabel.setEnabled(false);
		}
		
		if (timeSliderRB.isEnabled() == false) {
			timeSliderLabel.setEnabled(false);
		}
		
		// make sure we have valid current times and costs
		if (dblRoundedToInt(getCurrentPlanCost()) >= dblRoundedToInt(getPlanTotalCost()))
			setCurrentPlanCost(0.0);

		if (dblRoundedToInt(getCurrentPlanTimeMs()) >= dblRoundedToInt(getPlanTotalTimeMs()))
			setCurrentPlanTimeMs(0.0);

		costSlider = new JSlider(JSlider.HORIZONTAL, 0, dblRoundedToInt(getPlanTotalCost()), dblRoundedToInt(getCurrentPlanCost()));
		timeSlider = new JSlider(JSlider.HORIZONTAL, 0, dblRoundedToInt(getPlanTotalTimeMs()), dblRoundedToInt(getCurrentPlanTimeMs()));

		ChangeListener timeSliderChangeListener = new ChangeListener() {
			public void stateChanged(ChangeEvent e) {
				// Do not activate the metric or query here. Both run on every thumb pixel
				// and the first drag's focus change was rebuilding this slider mid-gesture.
				int value = ((JSlider) e.getSource()).getValue();
				Double getPlanTotalTimeMs = cachedPlanTotalTimeMs != null
						? cachedPlanTotalTimeMs : getPlanTotalTimeMs();
				if (bolShowProperties == true) { System.out.println("value: " + value); }
				if (getPlanTotalTimeMs != null && timeSlider.getMaximum() > 0) {
					double msValue = getPlanTotalTimeMs * value / timeSlider.getMaximum();
					if (bolShowProperties == true) { System.out.println("msValue: " + msValue); }
					//setCurrentPlanTimeMs(value);
					//setCurrentPlanTimeLabel(value);
					setCurrentPlanTimeMs(msValue);
					setCurrentPlanTimeLabel(msValue);
					if (planGraphPanel != null) {
						planGraphPanel.repaint();
					}
				}
			}
		};

		ChangeListener costSliderChangeListener = new ChangeListener() {
			public void stateChanged(ChangeEvent e) {
				int value = ((JSlider) e.getSource()).getValue();
				Double getPlanTotalCost = cachedPlanTotalCost != null
						? cachedPlanTotalCost : getPlanTotalCost();
				if (bolShowProperties == true) { System.out.println("value: " + value); }
				if (getPlanTotalCost != null && costSlider.getMaximum() > 0) {
					double msValue = getPlanTotalCost * value / costSlider.getMaximum();
					if (bolShowProperties == true) { System.out.println("msValue: " + msValue); }
					//setCurrentPlanTimeMs(value);
					//setCurrentPlanTimeLabel(value);
					setCurrentPlanCost(msValue);
					setCurrentPlanCostLabel(msValue);
					//setCurrentPlanCostLabel(Utils.formattedCost(msValue));
					if (planGraphPanel != null) {
						planGraphPanel.repaint();
					}
				}
			}
		};

		timeSliderRB.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				//repaintOnPercentageByChange(PercentageBy.COST);
				//planGraphPanel.getSliderType() == SliderPanel.SLIDER_TYPE_TIME
				if (planGraphPanel != null) {
					planGraphPanel.setSliderType(SliderPanel.SLIDER_TYPE_TIME);
				}
				//repaint();
				refreshComponents();
			}
		});
		
		costSliderRB.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				//repaintOnPercentageByChange(PercentageBy.COST);
				if (planGraphPanel != null) {
					planGraphPanel.setSliderType(SliderPanel.SLIDER_TYPE_COST);
				}
				//repaint();
				refreshComponents();
			}
		});
		
		timeSlider.addChangeListener(timeSliderChangeListener);
		costSlider.addChangeListener(costSliderChangeListener);
		
		position = new Hashtable();
		planTotalTimeMs = getPlanTotalTimeMs(); 
		planTotalCost = getPlanTotalCost(); 
		if (planTotalTimeMs == null) planTotalTimeMs = 0d;
		if (planTotalCost == null) planTotalCost = 0d;

		if (sliderType == SliderPanel.SLIDER_TYPE_TIME) {
			position.put(0, tickLabel("0 sec"));
		} else if (sliderType == SliderPanel.SLIDER_TYPE_COST) {
			position.put(0, tickLabel("0"));
		} else {
			System.out.println("Error in SliderPanel.createComponents(): Unknown slider type");
		}

		thumbValueLabel = new JLabel("0.00", SwingConstants.CENTER);
		thumbValueLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
		thumbValueTrack = new JPanel(null);
		thumbValueTrack.setOpaque(false);
		thumbValueTrack.setPreferredSize(new Dimension(SLIDER_PREFERRED_WIDTH, THUMB_VALUE_TRACK_HEIGHT));
		thumbValueTrack.add(thumbValueLabel);

		selectedOperatorLabel = new JLabel(" ");
		Font labelFont = javax.swing.UIManager.getFont("Label.font");
		if (labelFont != null) {
			selectedOperatorLabel.setFont(labelFont);
		}
		selectedOperatorLabel.setToolTipText("Selected operator span on this slider");

		if (sliderType == SliderPanel.SLIDER_TYPE_TIME) {
			applyRuler(timeSlider, position);
			formattedCurrentTime = new JLabel("0.00 sec");
			thumbValueLabel.setText(formatThreeDigitTimeMs(0));
		} else if (sliderType == SliderPanel.SLIDER_TYPE_COST) {
			applyRuler(costSlider, position);
			formattedCurrentCost = new JLabel("0.00");
			thumbValueLabel.setText(formatThreeDigitCost(0));
		} else {
			System.out.println("Error in SliderPanel.createComponents(): Unknown slider type");
		}
		
		//GridBagLayout g = new GridBagLayout();
		//GridBagConstraints gc = new GridBagConstraints();
		

	}

/*
	private void costSliderChangeListenerStateChanged(double msValue) {
		
	}
*/
	
	public void layoutComponents() {

		setLayout(new GridBagLayout());
		
		GridBagConstraints gc = new GridBagConstraints();
		
		gc.gridy = 0;
		gc.gridx = 0;
		gc.weightx = 1;
		gc.weighty = 0;
		gc.fill = GridBagConstraints.HORIZONTAL;
		gc.insets = new Insets(4, 8, 0, 8);
		gc.anchor = GridBagConstraints.FIRST_LINE_START;

		radioRow = new JPanel();
		radioRow.setOpaque(false);
		if (fixedSliderType == null) {
			rebuildRadioRowLayout(isPortraitLayout());
			add(radioRow, gc);
		}
		
		clearSliderComponent(costSlider);
		clearSliderComponent(costSliderLabel);
		clearSliderComponent(timeSlider);
		clearSliderComponent(timeSliderLabel);
		clearSliderComponent(formattedCurrentCost);
		clearSliderComponent(formattedCurrentTime);
		clearSliderComponent(sliderHost);

		int sliderType = fixedSliderType != null
				? fixedSliderType.intValue()
				: (planGraphPanel != null ? planGraphPanel.getSliderType() : SliderPanel.SLIDER_TYPE_COST);
		if (!metricHasValues(sliderType)) {
			spanSlider = null;
			JLabel missingValues = new JLabel(NO_METRIC_VALUES_MESSAGE);
			missingValues.setBorder(new EmptyBorder(8, 10, 8, 10));
			gc.gridy++;
			gc.fill = GridBagConstraints.BOTH;
			gc.weightx = 1;
			gc.weighty = 1;
			gc.insets = new Insets(0, 0, 0, 0);
			gc.anchor = GridBagConstraints.WEST;
			add(missingValues, gc);
			updateSliderModeLabels();
			return;
		}
		JSlider activeSlider = null;
		if (sliderType == SliderPanel.SLIDER_TYPE_TIME) {
			activeSlider = timeSlider;
		} else if (sliderType == SliderPanel.SLIDER_TYPE_COST) {
			activeSlider = costSlider;
		} else {
			System.out.println("Error in SliderPanel.layoutComponents(): Unknown slider type");
		}

		if (activeSlider != null) {
			spanSlider = activeSlider;
			installSpanAwareSliderUI(spanSlider);
			installFirstDragListener(spanSlider);
			rebuildSliderHost(isPortraitLayout());

			gc.gridy++;
			// Landscape: pack flush under ruler labels (no bottom dead space). Portrait keeps a little air.
			gc.insets = isPortraitLayout()
					? new Insets(2, 8, 6, 8)
					: new Insets(LANDSCAPE_BAND_TOP_INSET, 8, 0, 8);
			if (isPortraitLayout()) {
				gc.fill = GridBagConstraints.BOTH;
				gc.weightx = 1;
				gc.weighty = 1;
			} else {
				gc.fill = GridBagConstraints.HORIZONTAL;
				gc.weightx = 1;
				gc.weighty = 0; // keep content packed; dock height stays short
			}
			add(sliderHost, gc);

			spanSlider.addComponentListener(new ComponentAdapter() {
				@Override
				public void componentResized(ComponentEvent e) {
					repositionThumbValueLabel(spanSlider);
					spanSlider.repaint();
				}
			});
		} else {
			spanSlider = null;
		}
		
		if (planGraphPanel != null && planGraphPanel.getIdExplainPlan() != null) {
			if (sliderType == SliderPanel.SLIDER_TYPE_TIME) {
				setPlanTotalTimeMs(planGraphPanel.getIdExplainPlan());
				setCurrentPlanTimeLabel(getCurrentPlanTimeMs() != null ? getCurrentPlanTimeMs() : 0);
			} else if (sliderType == SliderPanel.SLIDER_TYPE_COST) {
				setPlanTotalCost(planGraphPanel.getIdExplainPlan());
				setCurrentPlanCostLabel(getCurrentPlanCost() != null ? getCurrentPlanCost() : 0);
			} else {
				System.out.println("Error in SliderPanel.layoutComponents(): Unknown slider type");
			}
		}

		Integer operatorToShow = selectedOperatorId;
		if (operatorToShow == null && planGraphPanel != null) {
			operatorToShow = planGraphPanel.getSelectedOperatorId();
		}
		showSelectedOperator(operatorToShow);
		updateSliderModeLabels();
		if (spanSlider != null) {
			repositionThumbValueLabel(spanSlider);
		}
	}

	private void installModeLabelResizeListener() {
		if (modeLabelListenerInstalled) {
			return;
		}
		modeLabelListenerInstalled = true;
		addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				updateSliderChrome();
			}

			@Override
			public void componentShown(ComponentEvent e) {
				attachViewportListener();
				updateSliderChrome();
			}
		});
		addHierarchyListener(new HierarchyListener() {
			@Override
			public void hierarchyChanged(HierarchyEvent e) {
				if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
					attachViewportListener();
					updateSliderChrome();
				}
			}
		});
		attachViewportListener();
	}

	private void attachViewportListener() {
		Container parent = getParent();
		JViewport viewport = parent instanceof JViewport ? (JViewport) parent : null;
		if (viewport == watchedViewport) {
			return;
		}
		if (watchedViewport != null) {
			watchedViewport.removeComponentListener(viewportResizeListener);
		}
		watchedViewport = viewport;
		if (watchedViewport != null) {
			watchedViewport.addComponentListener(viewportResizeListener);
		}
	}

	/**
	 * Use the enclosing viewport/dock size — not this panel's preferred height.
	 * Otherwise a short landscape preferred size never flips to portrait when
	 * side-docked (panel stays ~140px tall inside a tall viewport).
	 */
	private Dimension layoutHostSize() {
		attachViewportListener();
		if (watchedViewport != null) {
			Dimension d = watchedViewport.getExtentSize();
			if (d.width > 0 && d.height > 0) {
				return d;
			}
			d = watchedViewport.getSize();
			if (d.width > 0 && d.height > 0) {
				return d;
			}
		}
		Container parent = getParent();
		if (parent != null) {
			Dimension d = parent.getSize();
			if (d.width > 0 && d.height > 0) {
				return d;
			}
		}
		int width = getWidth();
		int height = getHeight();
		if (width > 0 && height > 0) {
			return new Dimension(width, height);
		}
		return getPreferredSize();
	}

	/** Portrait (taller than wide) → vertical slider like Zoom; landscape → horizontal. */
	private boolean isPortraitLayout() {
		Dimension host = layoutHostSize();
		return host.height > host.width;
	}

	private void updateSliderChrome() {
		if (updatingSliderChrome || timeSliderRB == null || costSliderRB == null) {
			return;
		}
		// Rebuilding the slider (removeAll + new UI) drops an in-progress thumb drag.
		if ((timeSlider != null && timeSlider.getValueIsAdjusting())
				|| (costSlider != null && costSlider.getValueIsAdjusting())) {
			return;
		}
		boolean portrait = isPortraitLayout();
		int orientation = portrait ? SwingConstants.VERTICAL : SwingConstants.HORIZONTAL;
		if (orientation != lastSliderOrientation) {
			updatingSliderChrome = true;
			try {
				lastSliderOrientation = orientation;
				applySliderOrientation(timeSlider, orientation);
				applySliderOrientation(costSlider, orientation);
				removeAll();
				layoutComponents();
			} finally {
				updatingSliderChrome = false;
			}
			revalidate();
			repaint();
			return;
		}
		updateSliderModeLabels();
		if (spanSlider != null) {
			repositionThumbValueLabel(spanSlider);
		}
	}

	private void applySliderOrientation(JSlider slider, int orientation) {
		if (slider == null) {
			return;
		}
		if (slider.getOrientation() != orientation) {
			int value = slider.getValue();
			slider.setOrientation(orientation);
			slider.setValue(value);
		}
		if (slider == spanSlider) {
			installSpanAwareSliderUI(slider);
		}
	}

	private void rebuildRadioRowLayout(boolean portrait) {
		if (radioRow == null) {
			return;
		}
		radioRow.removeAll();
		if (portrait) {
			radioRow.setLayout(new BoxLayout(radioRow, BoxLayout.Y_AXIS));
			radioRow.add(timeSliderRB);
			radioRow.add(Box.createVerticalStrut(2));
			radioRow.add(costSliderRB);
			if (selectedOperatorLabel != null) {
				radioRow.add(Box.createVerticalStrut(4));
				selectedOperatorLabel.setAlignmentX(LEFT_ALIGNMENT);
				radioRow.add(selectedOperatorLabel);
			}
			timeSliderRB.setAlignmentX(LEFT_ALIGNMENT);
			costSliderRB.setAlignmentX(LEFT_ALIGNMENT);
		} else {
			radioRow.setLayout(new FlowLayout(FlowLayout.LEFT, 16, 0));
			radioRow.add(timeSliderRB);
			radioRow.add(costSliderRB);
			if (selectedOperatorLabel != null) {
				radioRow.add(selectedOperatorLabel);
			}
		}
	}

	private void rebuildSliderHost(boolean portrait) {
		if (spanSlider == null || thumbValueTrack == null) {
			return;
		}
		if (sliderHost == null) {
			sliderHost = new JPanel(new BorderLayout());
			sliderHost.setOpaque(false);
		}
		sliderHost.removeAll();
		if (portrait) {
			spanSlider.setPreferredSize(new Dimension(SLIDER_VERTICAL_PREFERRED_WIDTH, SLIDER_PREFERRED_WIDTH));
			spanSlider.setMinimumSize(new Dimension(PANEL_MINIMUM_WIDTH - THUMB_VALUE_TRACK_WIDTH, 120));
			thumbValueTrack.setPreferredSize(new Dimension(THUMB_VALUE_TRACK_WIDTH, 10));
			sliderHost.add(thumbValueTrack, BorderLayout.EAST);
			sliderHost.add(spanSlider, BorderLayout.CENTER);
			forwardPointerToSlider(thumbValueTrack, spanSlider);
			setMinimumSize(new Dimension(PANEL_MINIMUM_WIDTH, panelCompactHeight()));
			setPreferredSize(new Dimension(SLIDER_VERTICAL_PREFERRED_WIDTH, SLIDER_PREFERRED_WIDTH));
		} else {
			int sliderH = landscapeSliderPreferredHeight();
			spanSlider.setMinimumSize(new Dimension(PANEL_MINIMUM_WIDTH, sliderH));
			spanSlider.setPreferredSize(new Dimension(SLIDER_PREFERRED_WIDTH, sliderH + defaultHeightExtra()));
			thumbValueTrack.setPreferredSize(new Dimension(SLIDER_PREFERRED_WIDTH, THUMB_VALUE_TRACK_HEIGHT));
			sliderHost.add(thumbValueTrack, BorderLayout.NORTH);
			sliderHost.add(spanSlider, BorderLayout.CENTER);
			forwardPointerToSlider(thumbValueTrack, spanSlider);
			setMinimumSize(new Dimension(PANEL_MINIMUM_WIDTH, panelCompactHeight()));
			setPreferredSize(new Dimension(SLIDER_PREFERRED_WIDTH, panelCompactHeight() + defaultHeightExtra()));
		}
		sliderHost.revalidate();
	}

	private void updateSliderModeLabels() {
		if (timeSliderRB == null || costSliderRB == null) {
			return;
		}
		timeSliderRB.setToolTipText(TIME_MODE_LABEL_FULL);
		costSliderRB.setToolTipText(COST_MODE_LABEL_FULL);

		int available = getWidth();
		if (available <= 0) {
			available = getPreferredSize().width;
		}
		Insets insets = getInsets();
		int inner = available - (insets != null ? insets.left + insets.right : 0) - 16;
		if (selectedOperatorLabel != null) {
			String op = selectedOperatorLabel.getText();
			if (op != null && !op.isBlank() && !" ".equals(op) && !isPortraitLayout()) {
				inner -= selectedOperatorLabel.getPreferredSize().width + 16;
			}
		}

		String timeText = MODE_LABEL_TIERS[MODE_LABEL_TIERS.length - 1][0];
		String costText = MODE_LABEL_TIERS[MODE_LABEL_TIERS.length - 1][1];
		Font font = timeSliderRB.getFont();
		for (String[] tier : MODE_LABEL_TIERS) {
			int need = measureRadioWidth(tier[0], font) + measureRadioWidth(tier[1], font) + 16;
			if (isPortraitLayout()) {
				// Stacked radios: each label only needs to fit the strip width.
				need = Math.max(measureRadioWidth(tier[0], font), measureRadioWidth(tier[1], font));
			}
			if (inner <= 0 || need <= inner) {
				timeText = tier[0];
				costText = tier[1];
				break;
			}
		}
		if (!timeText.equals(timeSliderRB.getText())) {
			timeSliderRB.setText(timeText);
		}
		if (!costText.equals(costSliderRB.getText())) {
			costSliderRB.setText(costText);
		}
		if (timeSliderLabel != null) {
			timeSliderLabel.setText(timeText);
		}
		if (costSliderLabel != null) {
			costSliderLabel.setText(costText);
		}
	}

	private static int measureRadioWidth(String text, Font font) {
		JRadioButton probe = new JRadioButton(text);
		if (font != null) {
			probe.setFont(font);
		}
		return probe.getPreferredSize().width;
	}

	private void repositionThumbValueLabel(JSlider slider) {
		if (thumbValueLabel == null || thumbValueTrack == null || slider == null) {
			return;
		}
		thumbValueLabel.setSize(thumbValueLabel.getPreferredSize());
		boolean vertical = slider.getOrientation() == SwingConstants.VERTICAL;
		if (vertical) {
			int thumbCenterY = yPositionForSliderValue(slider, slider.getValue());
			Point trackPoint = SwingUtilities.convertPoint(slider, new Point(0, thumbCenterY), thumbValueTrack);
			int y = trackPoint.y - thumbValueLabel.getHeight() / 2;
			int maxY = Math.max(0, thumbValueTrack.getHeight() - thumbValueLabel.getHeight());
			y = Math.max(0, Math.min(y, maxY));
			int x = Math.max(0, (thumbValueTrack.getWidth() - thumbValueLabel.getWidth()) / 2);
			thumbValueLabel.setLocation(x, y);
		} else {
			int thumbCenterX = xPositionForSliderValue(slider, slider.getValue());
			Point trackPoint = SwingUtilities.convertPoint(slider, new Point(thumbCenterX, 0), thumbValueTrack);
			int x = trackPoint.x - thumbValueLabel.getWidth() / 2;
			int maxX = Math.max(0, thumbValueTrack.getWidth() - thumbValueLabel.getWidth());
			x = Math.max(0, Math.min(x, maxX));
			thumbValueLabel.setLocation(x, Math.max(0, (THUMB_VALUE_TRACK_HEIGHT - thumbValueLabel.getHeight()) / 2));
		}
		thumbValueTrack.repaint();
	}

	private static int xPositionForSliderValue(JSlider slider, int value) {
		if (slider.getUI() instanceof BasicSliderUI) {
			BasicSliderUI ui = (BasicSliderUI) slider.getUI();
			int low = 0;
			int high = Math.max(slider.getWidth() - 1, 0);
			while (low < high) {
				int mid = (low + high) / 2;
				if (ui.valueForXPosition(mid) < value) {
					low = mid + 1;
				} else {
					high = mid;
				}
			}
			return low;
		}
		int range = slider.getMaximum() - slider.getMinimum();
		if (range <= 0) {
			return slider.getWidth() / 2;
		}
		double fraction = (value - slider.getMinimum()) / (double) range;
		Insets insets = slider.getInsets();
		int left = insets.left + 8;
		int right = slider.getWidth() - insets.right - 8;
		return left + (int) Math.round(fraction * Math.max(right - left, 0));
	}

	private static int yPositionForSliderValue(JSlider slider, int value) {
		if (slider.getUI() instanceof BasicSliderUI) {
			BasicSliderUI ui = (BasicSliderUI) slider.getUI();
			// Vertical track: larger Y → smaller value (max at top).
			int low = 0;
			int high = Math.max(slider.getHeight() - 1, 0);
			while (low < high) {
				int mid = (low + high) / 2;
				if (ui.valueForYPosition(mid) > value) {
					low = mid + 1;
				} else {
					high = mid;
				}
			}
			return low;
		}
		int range = slider.getMaximum() - slider.getMinimum();
		if (range <= 0) {
			return slider.getHeight() / 2;
		}
		double fraction = (slider.getMaximum() - value) / (double) range;
		Insets insets = slider.getInsets();
		int top = insets.top + 8;
		int bottom = slider.getHeight() - insets.bottom - 8;
		return top + (int) Math.round(fraction * Math.max(bottom - top, 0));
	}

	/** Numeric part uses 3 significant digits (e.g. 1.50 sec, 399 ms). */
	private static String formatThreeDigitTimeMs(double milliseconds) {
		double seconds = milliseconds / 1000.0;
		double abs = Math.abs(seconds);
		String sign = seconds < 0 ? "-" : "";
		if (abs == 0) {
			return "0.00 sec";
		}
		if (abs < 1e-6) {
			return sign + threeDigitNumber(abs * 1e9) + " ns";
		}
		if (abs < 1e-3) {
			return sign + threeDigitNumber(abs * 1e6) + " \u03bcs";
		}
		if (abs < 1) {
			return sign + threeDigitNumber(abs * 1e3) + " ms";
		}
		if (abs < 60) {
			return sign + threeDigitNumber(abs) + " sec";
		}
		if (abs < 3600) {
			return sign + threeDigitNumber(abs / 60.0) + " min";
		}
		return sign + threeDigitNumber(abs / 3600.0) + " hr";
	}

	private String formatThreeDigitCost(double cost) {
		double abs = Math.abs(cost);
		if (abs > 0 && abs < 1) {
			return Utils.formatCostWithFractionDigits(cost, costDisplayFractionDigits);
		}
		String sign = cost < 0 ? "-" : "";
		String[] units = { "", "k", "M", "B", "Tr" };
		int index = 0;
		while (abs >= 1000 && index < units.length - 1) {
			abs /= 1000;
			index++;
		}
		return sign + threeDigitNumber(abs) + units[index];
	}

	private static String threeDigitNumber(double magnitude) {
		double abs = Math.abs(magnitude);
		if (abs == 0) {
			return "0.00";
		}
		int digits;
		if (abs >= 100) {
			digits = 0;
		} else if (abs >= 10) {
			digits = 1;
		} else {
			digits = 2;
		}
		return String.format(java.util.Locale.ROOT, "%." + digits + "f", magnitude);
	}

	@Override
	public Dimension getMinimumSize() {
		// Enforce the value→ruler band for landscape fixed tabs; portrait keeps a taller min.
		if (fixedSliderType != null && !isPortraitLayout()) {
			return new Dimension(PANEL_MINIMUM_WIDTH, panelSliderBandHeight());
		}
		Dimension set = super.getMinimumSize();
		if (set == null) {
			return new Dimension(PANEL_MINIMUM_WIDTH, panelCompactHeight());
		}
		return new Dimension(Math.max(PANEL_MINIMUM_WIDTH, set.width),
				Math.max(panelCompactHeight(), set.height));
	}

	@Override
	public Dimension getPreferredScrollableViewportSize() {
		return new Dimension(SLIDER_PREFERRED_WIDTH, panelCompactHeight());
	}

	@Override
	public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
		// Match Property/Value pane wheel speed
		return 48;
	}

	@Override
	public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
		return orientation == SwingConstants.VERTICAL ? Math.max(visibleRect.height - 16, 16) : Math.max(visibleRect.width - 16, 16);
	}

	@Override
	public boolean getScrollableTracksViewportWidth() {
		// Stay as wide as the viewport so a short height (vertical scrollbar) does not
		// collapse the slider to the old fixed ~200px preferred width.
		return true;
	}

	@Override
	public boolean getScrollableTracksViewportHeight() {
		// Portrait side dock: fill the tall viewport so the vertical slider can stretch.
		// Must key off viewport size (not this panel) or we never leave the short preferred height.
		return isPortraitLayout();
	}
	
	private void clearSliderComponent(Component component)
	{
		if (component != null)
			remove(component);
	}

	/**
	 * Show the selected operator's label and under-track span on the active slider.
	 * Pass null to clear.
	 */
	public void showSelectedOperator(Integer operatorPropertyId) {
		selectedOperatorId = operatorPropertyId;
		selectedSpanStart = null;
		selectedSpanEnd = null;
		if (selectedOperatorLabel != null) {
			selectedOperatorLabel.setText(" ");
			selectedOperatorLabel.setToolTipText("Selected operator span on this slider");
		}

		if (operatorPropertyId == null || planGraphPanel == null || planGraphPanel.getIdExplainPlan() == null) {
			if (spanSlider != null) {
				spanSlider.repaint();
			}
			return;
		}

		int idExplainPlan = planGraphPanel.getIdExplainPlan().intValue();
		// Span bar uses aligned annotation extents; label start/end use Property/Value grid strings.
		String strSQL = "select EPOA.id_explain_plan_property, EPOA.south_1_text, EPOA.node_type\n"
				+ ", coalesce(EPOA.operator_display_number, EPOA.id_explain_plan_property) as operator_display_number\n"
				+ ", EPOA.min_actual_startup_time_ms as start_ms\n"
				+ ", EPOA.max_actual_total_time_ms as end_ms\n"
				+ ", EPOA.difference_time_ms\n"
				+ ", EPOA.actual_startup_time_ms\n"
				+ ", EPOA.actual_total_time_ms\n"
				+ ", EPOA.parallel_leader_actual_startup_time_ms\n"
				+ ", EPOA.parallel_leader_actual_total_time_ms\n"
				+ ", EPOA.startup_cost * 1.0 as startup_cost\n"
				+ ", EPOA.total_cost * 1.0 as total_cost\n"
				+ ", (select EPP.operator_value from explain_plan_properties as EPP\n"
				+ "    where EPP.id_explain_plan = EPOA.id_explain_plan\n"
				+ "      and EPP.parent_id_explain_plan_property = EPOA.id_explain_plan_property\n"
				+ "      and EPP.operator_name = 'Actual Startup Time') as grid_actual_startup_time\n"
				+ ", (select EPP.operator_value from explain_plan_properties as EPP\n"
				+ "    where EPP.id_explain_plan = EPOA.id_explain_plan\n"
				+ "      and EPP.parent_id_explain_plan_property = EPOA.id_explain_plan_property\n"
				+ "      and EPP.operator_name = 'Actual Total Time') as grid_actual_total_time\n"
				+ ", (select EPP.operator_value from explain_plan_properties as EPP\n"
				+ "    where EPP.id_explain_plan = EPOA.id_explain_plan\n"
				+ "      and EPP.parent_id_explain_plan_property = EPOA.id_explain_plan_property\n"
				+ "      and EPP.operator_name = 'Startup Cost') as grid_startup_cost\n"
				+ ", (select EPP.operator_value from explain_plan_properties as EPP\n"
				+ "    where EPP.id_explain_plan = EPOA.id_explain_plan\n"
				+ "      and EPP.parent_id_explain_plan_property = EPOA.id_explain_plan_property\n"
				+ "      and EPP.operator_name = 'Total Cost') as grid_total_cost\n"
				+ "from explain_plan_operator_annotations as EPOA\n"
				+ "where EPOA.id_explain_plan = " + idExplainPlan + "\n"
				+ "and EPOA.id_explain_plan_property = " + operatorPropertyId.intValue();
		JsonObject row = Database.row(strSQL);
		if (row == null || row.get("id_explain_plan_property") == null) {
			if (spanSlider != null) {
				spanSlider.repaint();
			}
			return;
		}

		String south1 = row.getString("south_1_text");
		if (south1 == null || south1.isBlank()) {
			south1 = row.getString("node_type");
		}
		if (south1 == null) {
			south1 = "";
		}

		boolean timeMode = planGraphPanel.getSliderType() == SLIDER_TYPE_TIME;
		boolean calculated = false;
		String gridStartText;
		String gridEndText;
		if (timeMode) {
			selectedSpanStart = toDouble(row.get("start_ms"));
			selectedSpanEnd = toDouble(row.get("end_ms"));
			Double rawStart = firstNonNull(
					toDouble(row.get("actual_startup_time_ms")),
					toDouble(row.get("parallel_leader_actual_startup_time_ms")));
			Double rawEnd = firstNonNull(
					toDouble(row.get("actual_total_time_ms")),
					toDouble(row.get("parallel_leader_actual_total_time_ms")));
			calculated = isAlignedAwayFromRaw(selectedSpanStart, rawStart)
					|| isAlignedAwayFromRaw(selectedSpanEnd, rawEnd);
			gridStartText = firstNonBlank(row.getString("grid_actual_startup_time"),
					rawStart != null ? stripTrailingZeros(rawStart) : null);
			gridEndText = firstNonBlank(row.getString("grid_actual_total_time"),
					rawEnd != null ? stripTrailingZeros(rawEnd) : null);
		} else {
			selectedSpanStart = toDouble(row.get("startup_cost"));
			selectedSpanEnd = toDouble(row.get("total_cost"));
			gridStartText = firstNonBlank(row.getString("grid_startup_cost"),
					selectedSpanStart != null ? stripTrailingZeros(selectedSpanStart) : null);
			gridEndText = firstNonBlank(row.getString("grid_total_cost"),
					selectedSpanEnd != null ? stripTrailingZeros(selectedSpanEnd) : null);
			calculated = false;
		}

		if (selectedSpanStart != null && selectedSpanEnd != null && selectedSpanEnd < selectedSpanStart) {
			double tmp = selectedSpanStart;
			selectedSpanStart = selectedSpanEnd;
			selectedSpanEnd = tmp;
			calculated = true;
		}

		Double gridStart = toDouble(gridStartText);
		Double gridEnd = toDouble(gridEndText);
		Double spanDiff = null;
		if (gridStart != null && gridEnd != null) {
			spanDiff = gridEnd - gridStart;
		} else if (timeMode) {
			spanDiff = toDouble(row.get("difference_time_ms"));
			if (spanDiff == null && selectedSpanStart != null && selectedSpanEnd != null) {
				spanDiff = selectedSpanEnd - selectedSpanStart;
			}
		} else if (selectedSpanStart != null && selectedSpanEnd != null) {
			spanDiff = selectedSpanEnd - selectedSpanStart;
		}

		String startLabel = gridStartText;
		String endLabel = gridEndText;
		String diffLabel = null;
		if (timeMode) {
			// Property/Value stores raw ms numbers; restore sec/ms/… units for the slider caption.
			if (gridStart != null) {
				startLabel = formatThreeDigitTimeMs(gridStart);
			}
			if (gridEnd != null) {
				endLabel = formatThreeDigitTimeMs(gridEnd);
			}
			if (spanDiff != null) {
				diffLabel = formatThreeDigitTimeMs(spanDiff);
			}
		} else if (spanDiff != null) {
			int scale = Math.max(decimalPlaces(gridStartText), decimalPlaces(gridEndText));
			diffLabel = formatRoundedNumber(spanDiff, scale);
		}

		int displayNumber = operatorPropertyId.intValue();
		if (row.get("operator_display_number") instanceof Number) {
			displayNumber = ((Number) row.get("operator_display_number")).intValue();
		} else if (row.get("operator_display_number") != null) {
			try {
				displayNumber = Integer.parseInt(String.valueOf(row.get("operator_display_number")).trim());
			} catch (NumberFormatException ignored) {
				// keep sparse id
			}
		}
		String label = buildSelectedOperatorLabel(displayNumber, south1,
				startLabel, endLabel, diffLabel, calculated);
		if (selectedOperatorLabel != null) {
			selectedOperatorLabel.setText(label);
			selectedOperatorLabel.setToolTipText(label);
		}
		updateSliderModeLabels();

		if (spanSlider != null) {
			spanSlider.repaint();
		}
	}

	private static String buildSelectedOperatorLabel(int operatorId, String south1,
			String startText, String endText, String diffText, boolean calculated) {
		StringBuilder label = new StringBuilder();
		label.append('(').append(operatorId).append(") ").append(south1);
		if (startText == null || endText == null || startText.isBlank() || endText.isBlank()) {
			return label.toString();
		}
		label.append("  ").append(startText.trim())
				.append(" \u2192 ").append(endText.trim());
		if (diffText != null && !diffText.isBlank()) {
			label.append("  (diff ").append(diffText.trim()).append(')');
		}
		if (calculated) {
			label.append("  Calculated value");
		}
		return label.toString();
	}

	private static String firstNonBlank(String a, String b) {
		if (a != null && !a.isBlank()) {
			return a;
		}
		return b;
	}

	private static int decimalPlaces(String numberText) {
		if (numberText == null) {
			return 0;
		}
		String text = numberText.trim();
		int e = Math.max(text.indexOf('e'), text.indexOf('E'));
		if (e >= 0) {
			text = text.substring(0, e);
		}
		int dot = text.indexOf('.');
		if (dot < 0) {
			return 0;
		}
		return text.length() - dot - 1;
	}

	/** Round to the same decimal scale as Property/Value start/end text (avoids 2781.8849999999998). */
	private static String formatRoundedNumber(double value, int scale) {
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			return Double.toString(value);
		}
		int safeScale = Math.max(0, Math.min(scale, 12));
		java.math.BigDecimal rounded = java.math.BigDecimal.valueOf(value)
				.setScale(safeScale, java.math.RoundingMode.HALF_UP)
				.stripTrailingZeros();
		return rounded.toPlainString();
	}

	/** Match Property/Value grid style: plain number text without forced unit reformatting. */
	private static String stripTrailingZeros(double value) {
		return formatRoundedNumber(value, 12);
	}

	private static Double firstNonNull(Double a, Double b) {
		return a != null ? a : b;
	}

	/** True when the slider span value differs from the raw EXPLAIN number (aligned for workers/PL). */
	private static boolean isAlignedAwayFromRaw(Double aligned, Double raw) {
		if (aligned == null || raw == null) {
			return false;
		}
		return Math.abs(aligned.doubleValue() - raw.doubleValue()) > 1e-9;
	}

	/** Re-install span-aware slider UI after Look-and-Feel changes. */
	public void reinstallSpanAwareSliderUI() {
		if (spanSlider != null) {
			installSpanAwareSliderUI(spanSlider);
			spanSlider.revalidate();
			spanSlider.repaint();
		}
	}

	/**
	 * The slider UI calls {@code requestFocus} before it arms the thumb drag. The first
	 * press on an unfocused dockable transfers focus and that gesture never moves the thumb;
	 * the next one does. Apply the pointer position ourselves so the first gesture counts,
	 * and switch the diagram metric once on press rather than on every pixel.
	 */
	/**
	 * Docking focus and child labels can swallow the slider's own mouse drag, so the
	 * thumb stays put until a later gesture. Follow the pointer from its screen position
	 * for any press that starts inside this slider.
	 */
	private void installScreenDragCapture() {
		if (Boolean.TRUE.equals(getClientProperty("peps.screenDrag"))) {
			return;
		}
		putClientProperty("peps.screenDrag", Boolean.TRUE);
		Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
			if (!(event instanceof MouseEvent e)) {
				return;
			}
			int id = e.getID();
			if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_DRAGGED
					&& id != MouseEvent.MOUSE_RELEASED) {
				return;
			}
			if (id == MouseEvent.MOUSE_PRESSED) {
				boolean inside = isScreenPointInSlider(e);
				if (!SwingUtilities.isLeftMouseButton(e) || !inside) {
					thumbDragArmed = false;
					return;
				}
				JSlider slider = spanSlider;
				if (slider == null || !slider.isEnabled()) {
					thumbDragArmed = false;
					return;
				}
				thumbDragArmed = true;
				slider.setValueIsAdjusting(true);
				applyScreenPoint(slider, e);
				return;
			}
			if (!thumbDragArmed) {
				return;
			}
			JSlider slider = spanSlider;
			if (slider == null || !slider.isEnabled()) {
				thumbDragArmed = false;
				return;
			}
			applyScreenPoint(slider, e);
			if (id == MouseEvent.MOUSE_RELEASED) {
				thumbDragArmed = false;
				slider.setValueIsAdjusting(false);
				SwingUtilities.invokeLater(this::activateFixedModeOnGraph);
			}
		}, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
	}

	private boolean isScreenPointInSlider(MouseEvent e) {
		if (!isShowing()) {
			return false;
		}
		Point screen = screenPoint(e);
		if (screen == null) {
			return false;
		}
		boolean sliderHit = containsScreen(spanSlider, screen);
		boolean hostHit = containsScreen(sliderHost, screen);
		if (!sliderHit && !hostHit) {
			return false;
		}
		Component deepest = deepestAt(screen);
		boolean owns = deepest == this || (deepest != null && SwingUtilities.isDescendingFrom(deepest, this));
		// Prefer the slider that owns the component under the pointer. A hidden tab can
		// still report host bounds over the visible one, so a host-only hit is not enough
		// unless this panel's own slider contains the point.
		return owns || sliderHit;
	}

	private static boolean containsScreen(JComponent component, Point screen) {
		if (component == null || !component.isShowing() || component.getWidth() <= 0 || component.getHeight() <= 0) {
			return false;
		}
		try {
			return new Rectangle(component.getLocationOnScreen(), component.getSize()).contains(screen);
		} catch (IllegalComponentStateException ex) {
			return false;
		}
	}

	private Component deepestAt(Point screen) {
		Window window = SwingUtilities.getWindowAncestor(this);
		if (window == null) {
			return null;
		}
		Point inWindow = new Point(screen);
		SwingUtilities.convertPointFromScreen(inWindow, window);
		return SwingUtilities.getDeepestComponentAt(window, inWindow.x, inWindow.y);
	}

	private static void applyScreenPoint(JSlider slider, MouseEvent e) {
		if (slider == null || !slider.isShowing() || !(slider.getUI() instanceof BasicSliderUI ui)
				|| slider.getMaximum() <= slider.getMinimum()) {
			return;
		}
		Point screen = screenPoint(e);
		if (screen == null) {
			return;
		}
		Point local = new Point(screen);
		SwingUtilities.convertPointFromScreen(local, slider);
		int value = slider.getOrientation() == SwingConstants.VERTICAL
				? ui.valueForYPosition(local.y)
				: ui.valueForXPosition(local.x);
		if (value != slider.getValue()) {
			slider.setValue(value);
		}
	}

	private static Point screenPoint(MouseEvent e) {
		try {
			return e.getLocationOnScreen();
		} catch (IllegalComponentStateException ex) {
			return null;
		}
	}

	private void installFirstDragListener(JSlider slider) {
		if (slider == null || Boolean.TRUE.equals(slider.getClientProperty("peps.firstDrag"))) {
			return;
		}
		slider.putClientProperty("peps.firstDrag", Boolean.TRUE);
		// BasicSliderUI.requestFocus() during mousePressed drops the rest of that gesture
		// when the dockable was not already focused. Focus on entry instead.
		slider.setRequestFocusEnabled(false);
		MouseAdapter drag = new MouseAdapter() {
			private boolean armed;

			@Override
			public void mouseEntered(MouseEvent e) {
				focusSliderForDrag();
			}

			@Override
			public void mousePressed(MouseEvent e) {
				if (!slider.isEnabled() || !SwingUtilities.isLeftMouseButton(e)) {
					armed = false;
					return;
				}
				armed = true;
				// Set the value before any dockable focus change can drop the gesture.
				slider.setValueIsAdjusting(true);
				applyPointer(e);
			}

			private void focusSliderForDrag() {
				if (!slider.isFocusOwner()) {
					slider.requestFocusInWindow();
				}
				activateFixedModeOnGraph();
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (!armed || !slider.isEnabled()) {
					return;
				}
				applyPointer(e);
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				if (!armed) {
					return;
				}
				armed = false;
				applyPointer(e);
				slider.setValueIsAdjusting(false);
			}

			private void applyPointer(MouseEvent e) {
				if (!(slider.getUI() instanceof BasicSliderUI ui) || slider.getMaximum() <= slider.getMinimum()) {
					return;
				}
				int value = slider.getOrientation() == SwingConstants.VERTICAL
						? ui.valueForYPosition(e.getY())
						: ui.valueForXPosition(e.getX());
				if (value != slider.getValue()) {
					slider.setValue(value);
				}
			}
		};
		slider.addMouseListener(drag);
		slider.addMouseMotionListener(drag);
	}

	private void installSpanAwareSliderUI(JSlider slider) {
		if (slider == null) {
			return;
		}
		java.util.Dictionary<?, ?> labels = slider.getLabelTable();
		boolean paintLabels = slider.getPaintLabels();
		boolean paintTicks = slider.getPaintTicks();
		if (UIManager.getLookAndFeel() instanceof FlatLaf) {
			slider.setUI(new OperatorSpanFlatSliderUI(this));
		} else {
			slider.setUI(new OperatorSpanBasicSliderUI(slider, this));
		}
		if (labels != null) {
			slider.setLabelTable(labels);
		}
		slider.setPaintLabels(paintLabels);
		slider.setPaintTicks(paintTicks);
	}

	private static JLabel tickLabel(String text) {
		JLabel label = new JLabel(text);
		Color fg = UIManager.getColor("Slider.foreground");
		if (fg == null) {
			fg = UIManager.getColor("Label.foreground");
		}
		if (fg != null) {
			label.setForeground(fg);
		}
		Font font = UIManager.getFont("Slider.font");
		if (font == null) {
			font = UIManager.getFont("Label.font");
		}
		if (font != null) {
			label.setFont(font.deriveFont(11f));
		}
		return label;
	}

	private static void applyRuler(JSlider slider, Hashtable labels) {
		if (slider == null || labels == null) {
			return;
		}
		slider.setMajorTickSpacing(100);
		slider.setPaintTicks(true);
		slider.setPaintLabels(true);
		slider.setLabelTable(labels);
		// Tick labels are child components and otherwise eat the press, so a drag
		// that starts on a number never reaches the slider.
		Dictionary<?, ?> table = slider.getLabelTable();
		if (table == null) {
			return;
		}
		Enumeration<?> keys = table.keys();
		while (keys.hasMoreElements()) {
			Object value = table.get(keys.nextElement());
			if (value instanceof JComponent label) {
				forwardPointerToSlider(label, slider);
			}
		}
	}

	/** Send presses on a sibling or child (value row, tick label) to the slider. */
	private static void forwardPointerToSlider(JComponent source, JSlider slider) {
		if (source == null || slider == null
				|| Boolean.TRUE.equals(source.getClientProperty("peps.forwardToSlider"))) {
			return;
		}
		source.putClientProperty("peps.forwardToSlider", Boolean.TRUE);
		MouseAdapter forward = new MouseAdapter() {
			@Override
			public void mouseEntered(MouseEvent e) {
				if (!slider.isFocusOwner()) {
					slider.requestFocusInWindow();
				}
			}

			private void retarget(MouseEvent e) {
				if (!slider.isEnabled() || !SwingUtilities.isLeftMouseButton(e)) {
					return;
				}
				Point p = SwingUtilities.convertPoint(source, e.getPoint(), slider);
				slider.dispatchEvent(new MouseEvent(slider, e.getID(), e.getWhen(), e.getModifiersEx(),
						p.x, p.y, e.getClickCount(), e.isPopupTrigger(), e.getButton()));
			}

			@Override
			public void mousePressed(MouseEvent e) {
				retarget(e);
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				retarget(e);
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				retarget(e);
			}
		};
		source.addMouseListener(forward);
		source.addMouseMotionListener(forward);
	}

	private static Double toDouble(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof Number) {
			return ((Number) value).doubleValue();
		}
		try {
			return Double.parseDouble(value.toString());
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private Double[] selectedSpanAbsoluteRange() {
		if (selectedSpanStart == null || selectedSpanEnd == null) {
			return null;
		}
		return new Double[] { selectedSpanStart, selectedSpanEnd };
	}

	private Color selectedSpanBarColor() {
		boolean dark = UiTheme.isDark();
		if (planGraphPanel != null && planGraphPanel.getSliderType() == SLIDER_TYPE_COST) {
			return dark ? SPAN_BAR_COST_DARK : SPAN_BAR_COST;
		}
		return dark ? SPAN_BAR_TIME_DARK : SPAN_BAR_TIME;
	}

	private Double selectedSpanTotal() {
		if (planGraphPanel == null) {
			return null;
		}
		return planGraphPanel.getSliderType() == SLIDER_TYPE_TIME
				? getPlanTotalTimeMs()
				: getPlanTotalCost();
	}

	private static int absoluteToSliderValue(double absolute, double total, JSlider slider) {
		int value = (int) Math.round(absolute / total * slider.getMaximum());
		return Math.max(slider.getMinimum(), Math.min(slider.getMaximum(), value));
	}

	/**
	 * Paint span using the UI's own position-for-value + trackRect so the bar lands on the track.
	 */
	private static void paintSpanOnTrack(Graphics g, JSlider slider, Rectangle trackRect,
			IntUnaryOperator positionForValue, Double startAbs, Double endAbs, Double total, Color fill) {
		if (g == null || slider == null || trackRect == null || positionForValue == null
				|| startAbs == null || endAbs == null || total == null || total <= 0
				|| slider.getMaximum() <= 0 || fill == null) {
			return;
		}
		try {
			int v1 = absoluteToSliderValue(startAbs, total, slider);
			int v2 = absoluteToSliderValue(endAbs, total, slider);
			int p1 = positionForValue.applyAsInt(v1);
			int p2 = positionForValue.applyAsInt(v2);
			boolean vertical = slider.getOrientation() == SwingConstants.VERTICAL;

			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(fill);
				if (vertical) {
					int top = Math.max(trackRect.y, Math.min(p1, p2));
					int bottom = Math.min(trackRect.y + trackRect.height, Math.max(p1, p2));
					int height = Math.max(bottom - top, Math.min(8, trackRect.height));
					if (top + height > trackRect.y + trackRect.height) {
						top = Math.max(trackRect.y, trackRect.y + trackRect.height - height);
					}
					int barWidth = 5;
					int x = trackRect.x + (trackRect.width - barWidth) / 2;
					g2.fillRoundRect(x, top, barWidth, height, 2, 2);
				} else {
					int left = Math.max(trackRect.x, Math.min(p1, p2));
					int right = Math.min(trackRect.x + trackRect.width, Math.max(p1, p2));
					int width = Math.max(right - left, Math.min(8, trackRect.width));
					if (left + width > trackRect.x + trackRect.width) {
						left = Math.max(trackRect.x, trackRect.x + trackRect.width - width);
					}
					int barHeight = 5;
					int y = trackRect.y + (trackRect.height - barHeight) / 2;
					g2.fillRoundRect(left, y, width, barHeight, 2, 2);
				}
			} finally {
				g2.dispose();
			}
		} catch (RuntimeException ignored) {
			// Never let span painting break the EDT / theme redraw
		}
	}

	/** FlatLaf slider UI that paints the operator span on the real track. */
	private static final class OperatorSpanFlatSliderUI extends FlatSliderUI {
		private final SliderPanel panel;

		OperatorSpanFlatSliderUI(SliderPanel panel) {
			this.panel = panel;
		}

		@Override
		public void paintTrack(Graphics g) {
			super.paintTrack(g);
			Double[] range = panel.selectedSpanAbsoluteRange();
			if (slider == null || trackRect == null || range == null) {
				return;
			}
			IntUnaryOperator position = slider.getOrientation() == SwingConstants.VERTICAL
					? this::yPositionForValue
					: this::xPositionForValue;
			paintSpanOnTrack(g, slider, trackRect, position, range[0], range[1],
					panel.selectedSpanTotal(), panel.selectedSpanBarColor());
		}
	}

	/** System LAF slider UI that paints the operator span on the real track. */
	private static final class OperatorSpanBasicSliderUI extends BasicSliderUI {
		private final SliderPanel panel;

		OperatorSpanBasicSliderUI(JSlider slider, SliderPanel panel) {
			super(slider);
			this.panel = panel;
		}

		@Override
		public void paintTrack(Graphics g) {
			super.paintTrack(g);
			Double[] range = panel.selectedSpanAbsoluteRange();
			if (slider == null || trackRect == null || range == null) {
				return;
			}
			IntUnaryOperator position = slider.getOrientation() == SwingConstants.VERTICAL
					? this::yPositionForValue
					: this::xPositionForValue;
			paintSpanOnTrack(g, slider, trackRect, position, range[0], range[1],
					panel.selectedSpanTotal(), panel.selectedSpanBarColor());
		}
	}

	public JLabel getPropertiesDetails() {
		return propertiesDetails;
	}

	public void setPropertiesDetails(String propertiesDetails) {
		this.propertiesDetails.setText(propertiesDetails);
	}
	
	// set / get TOTAL time query takes to run
	/** True when this plan has a positive total for the given Time or Cost slider. */
	private boolean metricHasValues(int sliderType) {
		if (planGraphPanel == null || planGraphPanel.getIdExplainPlan() == null) {
			return false;
		}
		int idExplainPlan = planGraphPanel.getIdExplainPlan().intValue();
		Double total = sliderType == SLIDER_TYPE_TIME
				? resolvedPlanTotalTimeMs(idExplainPlan)
				: resolvedPlanTotalCost(idExplainPlan);
		return total != null && total.doubleValue() > 0d;
	}

	private static Double resolvedPlanTotalTimeMs(int idExplainPlan) {
		JsonObject timeRow = Database.row(
				"select execution_time_ms from explain_plan_generated_values where id_explain_plan = " + idExplainPlan);
		Double total = timeRow != null ? toDouble(timeRow.get("execution_time_ms")) : null;
		if (total == null || total.doubleValue() <= 0d) {
			JsonObject fallback = Database.row(
					"select max(max_actual_total_time_ms) as execution_time_ms\n"
							+ "from explain_plan_operator_annotations where id_explain_plan = " + idExplainPlan);
			Double fromOperators = fallback != null ? toDouble(fallback.get("execution_time_ms")) : null;
			if (fromOperators != null && fromOperators.doubleValue() > 0d) {
				total = fromOperators;
			}
		}
		return total;
	}

	private static Double resolvedPlanTotalCost(int idExplainPlan) {
		JsonObject costRow = Database.row(
				"select max_total_cost from explain_plan_generated_values where id_explain_plan = " + idExplainPlan);
		Double total = costRow != null ? toDouble(costRow.get("max_total_cost")) : null;
		if (total == null || total.doubleValue() <= 0d) {
			JsonObject fallback = Database.row(
					"select max(total_cost) as max_total_cost\n"
							+ "from explain_plan_operator_annotations where id_explain_plan = " + idExplainPlan);
			Double fromOperators = fallback != null ? toDouble(fallback.get("max_total_cost")) : null;
			if (fromOperators != null && fromOperators.doubleValue() > 0d) {
				total = fromOperators;
			}
		}
		return total;
	}

	public void setPlanTotalTimeMs(int idExplainPlan) {
		boolean bolShowFunctionName = false;
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		Double fltPlanTotalTimeMs;
		double dblPercent;
		String strElapsedTime;
		//int idExplainPlan = 4;
		if (bolShowFunctionName == true) { System.out.println("SliderPanel.setPlanTotalTimeMs()"); }
		if (bolShowSQL == true) {
			System.out.println("select execution_time_ms from explain_plan_generated_values where id_explain_plan = "
					+ idExplainPlan);
		}
		// Text plans sometimes omit "Execution Time". The latest operator end still
		// defines a range, otherwise the thumb is stuck at a 0 maximum.
		fltPlanTotalTimeMs = resolvedPlanTotalTimeMs(idExplainPlan);
		cachedPlanTotalTimeMs = fltPlanTotalTimeMs;

		if (fltPlanTotalTimeMs != null && fltPlanTotalTimeMs > 0) {
			timeSlider.setMaximum(5000);
			dblPercent = 0.25;
			position.put(dblRoundedToInt(timeSlider.getMaximum() * dblPercent),
					tickLabel(Utils.elapsed_time_ms(fltPlanTotalTimeMs * dblPercent)));
			dblPercent = 0.50;
			position.put(dblRoundedToInt(timeSlider.getMaximum() * dblPercent),
					tickLabel(Utils.elapsed_time_ms(fltPlanTotalTimeMs * dblPercent)));
			dblPercent = 0.75;
			position.put(dblRoundedToInt(timeSlider.getMaximum() * dblPercent),
					tickLabel(Utils.elapsed_time_ms(fltPlanTotalTimeMs * dblPercent)));
			strElapsedTime = Utils.elapsed_time_ms_one_decimal(fltPlanTotalTimeMs);
			if (bolShowProperties == true) { System.out.println("strElapsedTime: " + strElapsedTime); }
			position.put(timeSlider.getMaximum(), tickLabel(strElapsedTime));
			if (bolShowProperties == true) { System.out.println("dblRoundedToInt(" + fltPlanTotalTimeMs + "): " + dblRoundedToInt(fltPlanTotalTimeMs)); }
			applyRuler(timeSlider, position);
		}
		//setPlanTotalTimeMs(fltPlanTotalTimeMs);
	}
	
	
	public void setPlanTotalCost(int idExplainPlan) {
		boolean bolShowFunctionName = false;
		boolean bolShowSQL = false;
		boolean bolShowProperties = false;
		Double fltPlanTotalCost;
		double dblPercent;
		String strElapsedCost;
		//int idExplainPlan = 4;
		if (bolShowFunctionName == true) { System.out.println("SliderPanel.setPlanTotalCost()"); }
		if (bolShowSQL == true) {
			System.out.println("select max_total_cost from explain_plan_generated_values where id_explain_plan = "
					+ idExplainPlan);
		}
		fltPlanTotalCost = resolvedPlanTotalCost(idExplainPlan);
		cachedPlanTotalCost = fltPlanTotalCost;

		if (fltPlanTotalCost != null && fltPlanTotalCost > 0) {
			costDisplayFractionDigits = Utils.fractionDigitsForScale(fltPlanTotalCost);
			costSlider.setMaximum(5000);

			// Compact k/M ticks for large plans; enough fraction digits for tiny totals.
			String[] tickLabels = Utils.formatCostSliderTickLabels(fltPlanTotalCost);
			dblPercent = 0.25;
			position.put(dblRoundedToInt(costSlider.getMaximum() * dblPercent),
					tickLabel(tickLabels[0]));
			dblPercent = 0.50;
			position.put(dblRoundedToInt(costSlider.getMaximum() * dblPercent),
					tickLabel(tickLabels[1]));
			dblPercent = 0.75;
			position.put(dblRoundedToInt(costSlider.getMaximum() * dblPercent),
					tickLabel(tickLabels[2]));
			strElapsedCost = tickLabels[3];
			if (bolShowProperties == true) { System.out.println("strElapsedCost: " + strElapsedCost); }
			position.put(costSlider.getMaximum(), tickLabel(tickLabels[3]));
			if (bolShowProperties == true) {
				System.out.println("dblRoundedToInt(" + fltPlanTotalCost + "): " + dblRoundedToInt(fltPlanTotalCost));
			}
			applyRuler(costSlider, position);
		}
	}

/*
	public void setPlanTotalTimeMs(Double fltPlanTotalTimeMs) {
		boolean bolShowFunctionName = false;
		if (bolShowFunctionName == true) { System.out.println("SliderPanel.setPlanTotalTimeMs(Double " + fltPlanTotalTimeMs + ")"); }
		//timeSlider.setMaximum(dblRoundedToInt(fltPlanTotalTimeMs));
		//position.put(dblRoundedToInt(fltPlanTotalTimeMs), new JLabel(Utils.elapsed_time_ms(fltPlanTotalTimeMs)));
		this.fltPlanTotalTimeMs = fltPlanTotalTimeMs;
	}
*/
	
	//public void setPlanTotalTimeMs(int intPlanTotalTimeMs) {
	//	setPlanTotalTimeMs(Double.valueOf(intPlanTotalTimeMs));
	//}
	
	public Double getPlanTotalTimeMs() {
		boolean bolShowFunctionName = false;
		boolean bolShowSQL = false;
		Double fltPlanTotalTimeMs;
		String strSQL;
		if (bolShowFunctionName == true) { System.out.println("SliderPanel.setPlanTotalTimeMs()"); }
		if (planGraphPanel == null || planGraphPanel.getIdExplainPlan() == null) {
			return 0d;
		}
		//int idExplainPlan = 4; // how do I get the current id_explain_plan number?
		int idExplainPlan = planGraphPanel.getIdExplainPlan().intValue();
		strSQL = "select execution_time_ms from explain_plan_generated_values where id_explain_plan = " + idExplainPlan;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		JsonObject row = Database.row(strSQL);
		if (row == null) {
			return 0d;
		}
		fltPlanTotalTimeMs = (Double) row.get("execution_time_ms");
		//fltPlanTotalTimeMs = 54318.152; // actual total execution time for idExplainPlan = 4, a.k.a. "Plan 5", is 54 sec
		//if (fltPlanTotalTimeMs == null)
		//	fltPlanTotalTimeMs = (5 * 60 + 10) * 1000d; // 5 min 10 sec
		return fltPlanTotalTimeMs != null ? fltPlanTotalTimeMs : 0d;
	}

	public Double getPlanTotalCost() {
		boolean bolShowFunctionName = false;
		boolean bolShowSQL = false;
		Double fltPlanTotalCost;
		String strSQL;
		if (bolShowFunctionName == true) { System.out.println("SliderPanel.getPlanTotalCost()"); }
		if (planGraphPanel == null || planGraphPanel.getIdExplainPlan() == null) {
			return 0d;
		}
		//int idExplainPlan = 4; // how do I get the current id_explain_plan number?
		int idExplainPlan = planGraphPanel.getIdExplainPlan().intValue();
		strSQL = "select max_total_cost from explain_plan_generated_values where id_explain_plan = " + idExplainPlan;
		if (bolShowSQL == true) { System.out.println(strSQL); }
		JsonObject row = Database.row(strSQL);
		if (row == null) {
			return 0d;
		}
		fltPlanTotalCost = (Double) row.get("max_total_cost");
		return fltPlanTotalCost != null ? fltPlanTotalCost : 0d;
	}

	// set / get where the slider bar is while the plan is running
	public void setCurrentPlanTimeMs(Double fltCurrentPlanTimeMs) {
		if (planGraphPanel != null) {
			planGraphPanel.setPlanTimeSliderMs(fltCurrentPlanTimeMs);
		}
	}
	
	public void setCurrentPlanTimeMs(int intCurrentPlanTimeMs) {
		setCurrentPlanTimeMs(Double.valueOf(intCurrentPlanTimeMs));
	}
	
	public void setCurrentPlanTimeLabel(int intCurrentPlanTimeMs) {
		setCurrentPlanTimeLabel((double) intCurrentPlanTimeMs);
	}
	
	public void setCurrentPlanTimeLabel(double dblCurrentPlanTimeMs) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("dblCurrentPlanTimeMs: " + dblCurrentPlanTimeMs); }
		String text = formatThreeDigitTimeMs(dblCurrentPlanTimeMs);
		if (formattedCurrentTime != null) {
			formattedCurrentTime.setText(text);
		}
		updateThumbValueLabel(text, timeSlider);
	}
	
	public void setCurrentPlanCostLabel(double dblCurrentPlanCost) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("dblCurrentPlanCost: " + dblCurrentPlanCost); }
		String text = formatThreeDigitCost(dblCurrentPlanCost);
		if (formattedCurrentCost != null) {
			formattedCurrentCost.setText(text);
		}
		updateThumbValueLabel(text, costSlider);
	}

	private void updateThumbValueLabel(String text, JSlider slider) {
		if (thumbValueLabel == null) {
			return;
		}
		thumbValueLabel.setText(text);
		if (slider != null) {
			repositionThumbValueLabel(slider);
		}
	}
	
	public Double getCurrentPlanTimeMs() {
		return planGraphPanel != null ? planGraphPanel.getPlanTimeSliderValueMs() : 0d;
	}
	
	public void setCurrentPlanCost(Double fltCurrentPlanCost) {
		if (planGraphPanel != null) {
			planGraphPanel.setPlanCostSlider(fltCurrentPlanCost);
		}
	}

	public Double getCurrentPlanCost() {
		return planGraphPanel != null ? planGraphPanel.getPlanCostSlider() : 0d;
	}
	
/*
	public int getSliderType() {
		return this.sliderType; 
	}
	
	public void setSliderType(int sliderType) {
		this.sliderType = sliderType; 
	}
*/

}

