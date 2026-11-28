package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;

import com.williammeitzen.peps.model.OperatorSqlHighlighter;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.HighlightResult;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.OpNode;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Span;
import com.williammeitzen.peps.model.OperatorSqlHighlighter.Tone;

/**
 * Read-only mirror of Plan Source SQL with selection-driven interesting-object highlights.
 */
public class DiagramSqlPanel extends JPanel {

	private static final long serialVersionUID = 1L;

	private final JTextArea sqlArea;
	private final JScrollPane scrollPane;
	private final JComponent sqlFieldHost;
	private final JLabel anonymizeBadge;
	private final JLabel footer;
	private final JLabel legendPrimary;
	private final JLabel legendSecondary;
	private final JButton prevDirectBtn;
	private final JButton nextDirectBtn;
	private final Supplier<String> sqlSupplier;
	private final PlanGraphPanel graphPanel;

	private Integer lastPlanId;
	private List<OpNode> cachedTree = List.of();
	private List<Span> primarySpans = List.of();
	private int primaryIndex = -1;
	private int secondaryCount;
	private Highlighter.HighlightPainter primaryPainter;
	private Highlighter.HighlightPainter secondaryPainter;

	public DiagramSqlPanel(PlanGraphPanel graphPanel, Supplier<String> sqlSupplier) {
		super(new BorderLayout(0, 2));
		setOpaque(false);
		this.graphPanel = graphPanel;
		this.sqlSupplier = sqlSupplier == null ? () -> "" : sqlSupplier;

		sqlArea = new JTextArea();
		sqlArea.setEditable(false);
		sqlArea.setLineWrap(false);
		sqlArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		sqlArea.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

		scrollPane = new JScrollPane(sqlArea,
				JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		scrollPane.setMinimumSize(new Dimension(320, 180));
		scrollPane.setPreferredSize(new Dimension(320, 200));

		anonymizeBadge = PlanSourcePanel.createAnonymizeBadge();
		sqlFieldHost = PlanSourcePanel.wrapWithAnonymizeBadge(scrollPane, anonymizeBadge);
		// Docked mirror has no split to drag; hide the SE grip from the shared badge wrap.
		Object gripObj = sqlFieldHost.getClientProperty("seResizeGrip");
		if (gripObj instanceof JComponent) {
			((JComponent) gripObj).setVisible(false);
		}

		footer = new JLabel(" ");
		footer.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));

		// Swatches: "Direct input: cur/total" (singular, like Find's Occurrence) /
		// "Child joins: N" (nested join *children* of the selection; not ancestors).
		legendPrimary = new JLabel(" Direct input: 0/0 ");
		legendPrimary.setOpaque(true);
		legendPrimary.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
		legendSecondary = new JLabel(" Child joins: 0 ");
		legendSecondary.setOpaque(true);
		legendSecondary.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));

		prevDirectBtn = createNavButton("◀ Previous", "Previous direct input");
		nextDirectBtn = createNavButton("Next ▶", "Next direct input");
		prevDirectBtn.addActionListener(e -> navigateDirect(-1));
		nextDirectBtn.addActionListener(e -> navigateDirect(1));

		JPanel legend = new JPanel(new BorderLayout(8, 0));
		legend.setOpaque(false);
		JPanel swatches = new JPanel();
		swatches.setOpaque(false);
		swatches.add(legendPrimary);
		swatches.add(legendSecondary);
		swatches.add(prevDirectBtn);
		swatches.add(nextDirectBtn);
		legend.add(swatches, BorderLayout.WEST);
		legend.add(footer, BorderLayout.CENTER);

		add(sqlFieldHost, BorderLayout.CENTER);
		add(legend, BorderLayout.SOUTH);

		applyThemeSurfaces();
		updateNavButtons();
		addHierarchyListener(e -> {
			if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
				SwingUtilities.invokeLater(() -> showOperator(
						graphPanel == null ? null : graphPanel.getSelectedOperatorId()));
			}
		});
	}

	private static JButton createNavButton(String label, String tooltip) {
		JButton button = new JButton(label);
		button.setToolTipText(tooltip);
		button.setMargin(new Insets(1, 6, 1, 6));
		button.setFocusable(false);
		button.putClientProperty("JButton.buttonType", "toolBarButton");
		return button;
	}

	public JScrollPane getScrollPane() {
		return scrollPane;
	}

	/** Match Plan Source / diagram toolbar: silhouette when Anonymize is on. */
	public void setAnonymizeBadgeVisible(boolean visible) {
		if (anonymizeBadge.isVisible() == visible) {
			PlanSourcePanel.relayoutAnonymizeBadgeHost(sqlFieldHost);
			return;
		}
		anonymizeBadge.setVisible(visible);
		PlanSourcePanel.relayoutAnonymizeBadgeHost(sqlFieldHost);
	}

	public void applyThemeSurfaces() {
		Color primary = UiTheme.sqlHighlightPrimary();
		Color secondary = UiTheme.sqlHighlightSecondary();
		primaryPainter = new DefaultHighlighter.DefaultHighlightPainter(primary);
		secondaryPainter = new DefaultHighlighter.DefaultHighlightPainter(secondary);
		legendPrimary.setBackground(primary);
		legendSecondary.setBackground(secondary);
		Color fg = UiTheme.isDark() ? new Color(0xE8, 0xEA, 0xED) : Color.DARK_GRAY;
		sqlArea.setForeground(fg);
		sqlArea.setBackground(UiTheme.isDark() ? new Color(0x2B, 0x2B, 0x2B) : Color.WHITE);
		footer.setForeground(fg);
		legendPrimary.setForeground(contrastFg(primary));
		legendSecondary.setForeground(contrastFg(secondary));
		revalidate();
		repaint();
	}

	public void showOperator(Integer operatorId) {
		String sql = sqlSupplier.get();
		if (sql == null) {
			sql = "";
		}
		sqlArea.setText(sql);
		sqlArea.setCaretPosition(0);
		sqlArea.getHighlighter().removeAllHighlights();
		primarySpans = List.of();
		primaryIndex = -1;
		secondaryCount = 0;

		if (sql.isBlank()) {
			updateLegendLabels();
			footer.setText("No SQL in Plan Source");
			return;
		}
		if (graphPanel == null || graphPanel.getIdExplainPlan() == null) {
			updateLegendLabels();
			footer.setText("No conservative match for this operator");
			return;
		}

		Integer planId = graphPanel.getIdExplainPlan();
		if (lastPlanId == null || !lastPlanId.equals(planId) || cachedTree.isEmpty()) {
			cachedTree = OperatorSqlHighlighter.loadTree(planId.intValue());
			lastPlanId = planId;
		}

		HighlightResult result = OperatorSqlHighlighter.highlight(sql, cachedTree, operatorId);
		List<Span> directs = new ArrayList<>();
		try {
			Highlighter highlighter = sqlArea.getHighlighter();
			for (Span span : result.spans) {
				Highlighter.HighlightPainter painter = span.tone == Tone.SECONDARY
						? secondaryPainter
						: primaryPainter;
				highlighter.addHighlight(span.start, span.end, painter);
				if (span.tone == Tone.PRIMARY) {
					directs.add(span);
				}
			}
		} catch (BadLocationException ignored) {
			// ignore
		}
		primarySpans = List.copyOf(directs);
		secondaryCount = result.secondaryCount;

		if (result.spans.isEmpty()) {
			updateLegendLabels();
			footer.setText(operatorId == null
					? " "
					: "No conservative match for this operator");
		} else {
			footer.setText(" ");
			if (!primarySpans.isEmpty()) {
				primaryIndex = 0;
				updateLegendLabels();
				scrollToSpan(primarySpans.get(0), false);
			} else {
				updateLegendLabels();
				scrollToSpan(result.spans.get(0), false);
			}
		}
	}

	private void updateLegendLabels() {
		int total = primarySpans.size();
		int current = (total == 0 || primaryIndex < 0) ? 0 : primaryIndex + 1;
		legendPrimary.setText(" Direct input: " + current + "/" + total + " ");
		legendSecondary.setText(" Child joins: " + secondaryCount + " ");
		updateNavButtons();
	}

	private void updateNavButtons() {
		boolean enabled = primarySpans.size() > 1;
		prevDirectBtn.setEnabled(enabled);
		nextDirectBtn.setEnabled(enabled);
	}

	private void navigateDirect(int delta) {
		if (primarySpans.isEmpty()) {
			return;
		}
		int size = primarySpans.size();
		if (primaryIndex < 0) {
			primaryIndex = 0;
		} else {
			primaryIndex = Math.floorMod(primaryIndex + delta, size);
		}
		updateLegendLabels();
		scrollToSpan(primarySpans.get(primaryIndex), true);
	}

	/** Invalidate cached operator tree after a plan rebuild. */
	public void invalidatePlanCache() {
		lastPlanId = null;
		cachedTree = List.of();
	}

	private void scrollToSpan(Span target, boolean select) {
		if (target == null) {
			return;
		}
		SwingUtilities.invokeLater(() -> {
			try {
				if (select) {
					sqlArea.requestFocusInWindow();
					sqlArea.select(target.start, target.end);
				}
				Rectangle r = sqlArea.modelToView2D(target.start).getBounds();
				Rectangle end = sqlArea.modelToView2D(Math.max(target.start, target.end - 1)).getBounds();
				r.add(end);
				Rectangle view = scrollPane.getViewport().getViewRect();
				r.y = Math.max(0, r.y - Math.max(0, (view.height - r.height) / 2));
				r.height = view.height;
				sqlArea.scrollRectToVisible(r);
			} catch (BadLocationException | RuntimeException ignored) {
				// ignore
			}
		});
	}

	private static Color contrastFg(Color bg) {
		double lum = relativeLuminance(bg);
		return lum > 0.4 ? Color.DARK_GRAY : Color.WHITE;
	}

	private static double relativeLuminance(Color c) {
		double r = channel(c.getRed() / 255.0);
		double g = channel(c.getGreen() / 255.0);
		double b = channel(c.getBlue() / 255.0);
		return 0.2126 * r + 0.7152 * g + 0.0722 * b;
	}

	private static double channel(double c) {
		return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
	}
}
