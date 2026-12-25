package com.williammeitzen.peps.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

import com.williammeitzen.peps.model.SqlBatchSplitter;

/**
 * Stacked per-batch result groups under the SQL editor (SSMS-style).
 * Each group keeps its own height; a drag bar under a group changes only that
 * group and pushes later groups down into the outer workspace scrollbar.
 */
public class BatchResultsHost extends JPanel {

	public static final String TAB_ANONYMIZED_SQL = "Anonymized SQL";
	/** @deprecated use {@link #TAB_TEXT_EXPLAIN} / {@link #TAB_JSON_EXPLAIN} via {@link #planTabTitleFor(String)}. */
	public static final String TAB_TEXT_JSON = "Text / JSON";
	public static final String TAB_TEXT_EXPLAIN = "Text Explain Plan";
	public static final String TAB_JSON_EXPLAIN = "JSON Explain Plan";
	public static final String TAB_DIAGRAM = "Diagram";
	public static final String TAB_RESULTS = "Results";

	private static final int MIN_GROUP_HEIGHT = 36;

	/** Tab title for a plan payload based on sniffed format. */
	public static String planTabTitleFor(String planText) {
		com.williammeitzen.peps.model.PlanFormat format = PlanSourcePanel.sniffPlanFormat(planText);
		if (format == com.williammeitzen.peps.model.PlanFormat.TEXT) {
			return TAB_TEXT_EXPLAIN;
		}
		if (format == com.williammeitzen.peps.model.PlanFormat.JSON) {
			return TAB_JSON_EXPLAIN;
		}
		return TAB_TEXT_JSON;
	}

	private Component sharedDiagram;
	/**
	 * Stable clip that owns {@link #sharedDiagram} across Execute refreshes. Creating a new
	 * clip every {@link #showGroups} reparents the docking control and drops title bars /
	 * restacks Properties above Plan Diagram.
	 */
	private final JPanel sharedDiagramClip = createSharedDiagramClip();
	private final List<GroupWidgets> groups = new ArrayList<>();
	private int spinAngle;
	private Timer spinTimer;
	private Timer diagramRepairTimer;
	/** Diagram tab created by the current {@link #showGroups} pass; clip is moved here after the group is showing. */
	private JPanel pendingDiagramHost;
	private final List<JLabel> spinTargets = new ArrayList<>();
	private final Icon spinIcon = new Icon() {
		@Override
		public int getIconWidth() {
			return 14;
		}

		@Override
		public int getIconHeight() {
			return 14;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(c.getForeground());
				g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.translate(x + 7, y + 7);
				g2.rotate(Math.toRadians(spinAngle));
				g2.drawArc(-5, -5, 10, 10, 30, 280);
			} finally {
				g2.dispose();
			}
		}
	};

	public BatchResultsHost() {
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setAlignmentX(Component.LEFT_ALIGNMENT);
	}

	public void setSharedDiagram(Component diagram) {
		this.sharedDiagram = diagram;
		ensureDiagramInStableClip();
	}

	private static JPanel createSharedDiagramClip() {
		JPanel clip = new JPanel(new BorderLayout()) {
			@Override
			public Dimension getPreferredSize() {
				return new Dimension(120, 80);
			}

			@Override
			public Dimension getMinimumSize() {
				return new Dimension(40, 40);
			}

			@Override
			public Dimension getMaximumSize() {
				return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
			}

			@Override
			public boolean contains(int x, int y) {
				return x >= 0 && y >= 0 && x < getWidth() && y < getHeight();
			}
		};
		clip.setOpaque(false);
		return clip;
	}

	/** Keep the docking diagram parented under {@link #sharedDiagramClip} only. */
	private void ensureDiagramInStableClip() {
		ensureDiagramInClip(sharedDiagram);
	}

	public Component getSharedDiagram() {
		return sharedDiagram;
	}

	@Override
	public Dimension getMaximumSize() {
		Dimension preferred = getPreferredSize();
		return new Dimension(Integer.MAX_VALUE, preferred.height);
	}

	/** Invisible stash so multi-EXPLAIN docks keep a parent across {@link #showGroups}. */
	private final JPanel diagramPark = createDiagramPark();
	/** Stable clips for satellite (non-shared) diagrams — same role as {@link #sharedDiagramClip}. */
	private final java.util.Map<Component, JPanel> satelliteClips = new java.util.IdentityHashMap<>();

	private static JPanel createDiagramPark() {
		JPanel park = new JPanel();
		park.setLayout(new BoxLayout(park, BoxLayout.Y_AXIS));
		park.setVisible(false);
		park.setOpaque(false);
		return park;
	}

	private JPanel clipForDiagram(Component diagram) {
		if (diagram == null) {
			return null;
		}
		if (diagram == sharedDiagram) {
			return sharedDiagramClip;
		}
		return satelliteClips.computeIfAbsent(diagram, ignored -> createSharedDiagramClip());
	}

	/** Keep {@code diagram} parented under its stable clip only. */
	private void ensureDiagramInClip(Component diagram) {
		if (diagram == null) {
			return;
		}
		JPanel clip = clipForDiagram(diagram);
		if (diagram.getParent() != clip) {
			Container parent = diagram.getParent();
			if (parent != null) {
				parent.remove(diagram);
			}
			clip.removeAll();
			clip.add(diagram, BorderLayout.CENTER);
		}
	}

	/** Replace all groups from models. Heights are independent; the outer workspace scrolls. */
	public void showGroups(List<BatchGroupModel> models) {
		List<DiagramDockingPanel> docks = collectDiagramDocks(models);
		for (DiagramDockingPanel diagram : docks) {
			// Avoid visibilityChanged(false) clearing wantProperties while the clip is moved.
			diagram.setSuppressVisibilityTracking(true);
		}
		pendingDiagramHost = null;
		parkDiagramsBeforeRebuild(models);
		Component[] children = getComponents();
		for (Component child : children) {
			if (child != sharedDiagramClip && child != diagramPark) {
				remove(child);
			}
		}
		groups.clear();
		spinTargets.clear();
		if (models == null || models.isEmpty()) {
			JLabel empty = new JLabel("Execute to see batch results here.");
			empty.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
			empty.setAlignmentX(Component.LEFT_ALIGNMENT);
			add(empty);
			setSpinning(false);
			if (sharedDiagram instanceof DiagramDockingPanel diagram) {
				diagram.clearExplainPlanText();
			}
			for (DiagramDockingPanel diagram : docks) {
				diagram.setSuppressVisibilityTracking(false);
			}
			revalidate();
			repaint();
			return;
		}
		for (int i = 0; i < models.size(); i++) {
			BatchGroupModel model = models.get(i);
			GroupWidgets widgets = buildGroup(i + 1, model);
			widgets.height = initialHeight(model);
			lockHeight(widgets.root, widgets.height);
			groups.add(widgets);
			// Bar is a sibling under the group so the diagram cannot cover it.
			add(widgets.root);
			add(createGroupDragBar(widgets));
		}
		setSpinning(groups.stream().anyMatch(g -> g.running));
		attachSharedDiagramClip();
		syncEmbeddedExplainPlanText(models);
		revalidateAncestors();
		repaint();
		repairDiagramTitles(docks);
	}

	private List<DiagramDockingPanel> collectDiagramDocks(List<BatchGroupModel> models) {
		java.util.LinkedHashSet<DiagramDockingPanel> docks = new java.util.LinkedHashSet<>();
		if (sharedDiagram instanceof DiagramDockingPanel shared) {
			docks.add(shared);
		}
		if (models != null) {
			for (BatchGroupModel model : models) {
				if (model != null && model.diagramComponent instanceof DiagramDockingPanel dock) {
					docks.add(dock);
				}
			}
		}
		return new ArrayList<>(docks);
	}

	/**
	 * Push the shared-diagram batch's JSON/Text Explain Plan into the diagram's
	 * right-hand dock stack (next to Properties / SQL) instead of a peer tab.
	 */
	private void syncEmbeddedExplainPlanText(List<BatchGroupModel> models) {
		if (models == null) {
			if (sharedDiagram instanceof DiagramDockingPanel shared) {
				shared.clearExplainPlanText();
			}
			return;
		}
		for (BatchGroupModel model : models) {
			if (model == null || model.planText == null || model.planText.isBlank()) {
				continue;
			}
			String title = model.planTabTitle != null && !model.planTabTitle.isBlank()
					? model.planTabTitle
					: planTabTitleFor(model.planText);
			if (model.diagramComponent instanceof DiagramDockingPanel dock) {
				dock.setExplainPlanText(title, model.planText);
			} else if (model.hostSharedDiagram && sharedDiagram instanceof DiagramDockingPanel shared) {
				shared.setExplainPlanText(title, model.planText);
			}
		}
	}

	private static boolean hostsSharedDiagram(List<BatchGroupModel> models) {
		if (models == null) {
			return false;
		}
		for (BatchGroupModel model : models) {
			if (model != null && model.hostSharedDiagram && model.showDiagramTab) {
				return true;
			}
		}
		return false;
	}

	/** Keep Docking Frames parents non-null while result groups are torn down. */
	private void parkDiagramsBeforeRebuild(List<BatchGroupModel> models) {
		if (diagramPark.getParent() != this) {
			add(diagramPark);
		}
		java.util.LinkedHashSet<Component> toPark = new java.util.LinkedHashSet<>();
		if (sharedDiagram != null) {
			toPark.add(sharedDiagram);
		}
		if (models != null) {
			for (BatchGroupModel model : models) {
				if (model != null && model.diagramComponent != null) {
					toPark.add(model.diagramComponent);
				}
			}
		}
		boolean hostShared = hostsSharedDiagram(models);
		satelliteClips.entrySet().removeIf(entry -> {
			if (toPark.contains(entry.getKey())) {
				return false;
			}
			JPanel clip = entry.getValue();
			Container parent = clip.getParent();
			if (parent != null) {
				parent.remove(clip);
			}
			return true;
		});
		for (Component diagram : toPark) {
			ensureDiagramInClip(diagram);
			JPanel clip = clipForDiagram(diagram);
			if (diagram == sharedDiagram && hostShared) {
				parkSharedDiagramClip();
			} else if (clip.getParent() != diagramPark) {
				Container parent = clip.getParent();
				if (parent != null) {
					parent.remove(clip);
				}
				diagramPark.add(clip);
			}
		}
		if (!hostShared) {
			unparentSharedDiagramClip();
		}
	}

	/** Take the diagram clip out of the visible results area without destroying it. */
	private void unparentSharedDiagramClip() {
		Container parent = sharedDiagramClip.getParent();
		if (parent != null) {
			parent.remove(sharedDiagramClip);
		}
	}

	/** Keep the clip under this host until its diagram tab is in the showing hierarchy. */
	private void parkSharedDiagramClip() {
		if (sharedDiagram == null) {
			return;
		}
		ensureDiagramInStableClip();
		if (sharedDiagramClip.getParent() != this) {
			add(sharedDiagramClip);
		}
	}

	private void attachSharedDiagramClip() {
		if (pendingDiagramHost == null || sharedDiagram == null) {
			return;
		}
		ensureDiagramInStableClip();
		if (sharedDiagramClip.getParent() != pendingDiagramHost) {
			pendingDiagramHost.add(sharedDiagramClip, BorderLayout.CENTER);
		}
		pendingDiagramHost = null;
	}

	/** After clips/hosts are showing, restore side-by-side layout + native dock titles. */
	private void repairDiagramTitles(List<DiagramDockingPanel> docks) {
		if (docks == null || docks.isEmpty()) {
			return;
		}
		// Execute calls showGroups many times; coalesce repairs so CGrid.deploy is not re-entered.
		if (diagramRepairTimer != null && diagramRepairTimer.isRunning()) {
			diagramRepairTimer.stop();
		}
		final List<DiagramDockingPanel> toRepair = new ArrayList<>(docks);
		diagramRepairTimer = new Timer(350, e -> {
			diagramRepairTimer.stop();
			for (DiagramDockingPanel diagram : toRepair) {
				repairDiagramTitlesWhenSized(diagram, 0);
			}
		});
		diagramRepairTimer.setRepeats(false);
		diagramRepairTimer.start();
	}

	private void repairDiagramTitlesWhenSized(DiagramDockingPanel diagram, int attempt) {
		if (diagram == null) {
			return;
		}
		diagram.setSuppressVisibilityTracking(true);
		// invokeLater retries finish before the batch clip is laid out (still 0×0) and then
		// never run again. Wait on a timer until the diagram has a real size.
		if (diagram.getWidth() < 200 || diagram.getHeight() < 120) {
			if (attempt < 40) {
				Timer wait = new Timer(100, ev -> {
					((Timer) ev.getSource()).stop();
					repairDiagramTitlesWhenSized(diagram, attempt + 1);
				});
				wait.setRepeats(false);
				wait.start();
				return;
			}
			// The clip was still tiny when the timer gave up (execute was busy, or the
			// group had not been scrolled into view). Repair once it actually has a size.
			if (diagram.getClientProperty("peps.diagramRepairOnResize") == null) {
				diagram.putClientProperty("peps.diagramRepairOnResize", Boolean.TRUE);
				diagram.addComponentListener(new ComponentAdapter() {
					@Override
					public void componentResized(ComponentEvent e) {
						if (diagram.getWidth() >= 200 && diagram.getHeight() >= 120) {
							diagram.removeComponentListener(this);
							diagram.putClientProperty("peps.diagramRepairOnResize", null);
							repairDiagramTitlesWhenSized(diagram, 0);
						}
					}
				});
			}
			return;
		}
		diagram.putClientProperty("peps.diagramRepairOnResize", null);
		try {
			diagram.ensureDockTitlesVisible();
		} finally {
			diagram.setSuppressVisibilityTracking(false);
		}
	}

	/** Starting height only. Dragging a bar is not limited to this. */
	private static int initialHeight(BatchGroupModel model) {
		if (model.planText != null || model.showDiagramTab) {
			return 480;
		}
		if (model.resultsComponent != null) {
			return 180;
		}
		return 72;
	}

	private void lockHeight(JComponent root, int height) {
		int locked = Math.max(MIN_GROUP_HEIGHT, height);
		root.setAlignmentX(Component.LEFT_ALIGNMENT);
		Dimension size = new Dimension(Short.MAX_VALUE, locked);
		root.setPreferredSize(size);
		root.setMinimumSize(new Dimension(40, locked));
		root.setMaximumSize(new Dimension(Integer.MAX_VALUE, locked));
	}

	/**
	 * Resizes only the group above this bar. Later groups keep their heights and
	 * move down with the outer scrollbar.
	 */
	private JComponent createGroupDragBar(GroupWidgets group) {
		VerticalResizeBar bar = new VerticalResizeBar(
				null,
				() -> group.height,
				height -> applyGroupHeight(group, height));
		bar.setAlignmentX(Component.LEFT_ALIGNMENT);
		return bar;
	}

	public int getGroupCount() {
		return groups.size();
	}

	public int getGroupHeight(int index) {
		return groups.get(index).height;
	}

	public void setGroupHeight(int index, int height) {
		applyGroupHeight(groups.get(index), height);
	}

	void applyGroupHeight(GroupWidgets group, int height) {
		group.height = Math.max(MIN_GROUP_HEIGHT, height);
		lockHeight(group.root, group.height);
		revalidateAncestors();
		repaint();
	}

	/** Keep the outer workspace column and scrollbar in sync with locked heights. */
	private void revalidateAncestors() {
		revalidate();
		Container parent = getParent();
		while (parent != null) {
			parent.invalidate();
			if (parent instanceof JComponent) {
				((JComponent) parent).revalidate();
			}
			parent = parent.getParent();
			if (parent instanceof javax.swing.JViewport) {
				Container scroll = parent.getParent();
				if (scroll != null) {
					scroll.invalidate();
					if (scroll instanceof JComponent) {
						((JComponent) scroll).revalidate();
					}
				}
				break;
			}
		}
	}

	private GroupWidgets buildGroup(int oneBased, BatchGroupModel model) {
		JPanel root = new JPanel(new BorderLayout(0, 0));
		root.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
		root.setAlignmentX(Component.LEFT_ALIGNMENT);
		root.setOpaque(false);

		String defaultLabelSql = (model.showAnonymizedSql
				&& model.anonymizedSql != null && !model.anonymizedSql.isBlank())
				? model.anonymizedSql
				: model.batchSql;
		String label = model.label != null ? model.label : SqlBatchSplitter.labelFor(oneBased, defaultLabelSql);
		JComponent header = batchHeader(label, model.running);

		// Status-only output (DROP 0, SET 0, INSERT n, …): boxed text, no single "Results" tab.
		boolean statusOnlyOutput = (model.statusMessage != null && !model.statusMessage.isBlank())
				&& !model.showAnonymizedSql
				&& model.planText == null
				&& model.resultsComponent == null
				&& !model.showDiagramTab;
		if (statusOnlyOutput) {
			root.add(stackNorth(header, boxedStatus(model.statusMessage, model.statusIsError)),
					BorderLayout.NORTH);
			return new GroupWidgets(root, null, null, false, model.running);
		}

		JTabbedPane tabs = new JTabbedPane();
		// Single line strip; scroll arrows appear only when tabs overflow.
		UiTheme.useScrollableTabs(tabs);
		JTextArea anonymizedArea = null;
		if (model.showAnonymizedSql) {
			anonymizedArea = readOnlyArea(model.anonymizedSql == null ? "" : model.anonymizedSql);
			tabs.addTab(TAB_ANONYMIZED_SQL, new JScrollPane(anonymizedArea));
		}
		String planTabTitle = null;
		// The diagram dock already shows this plan beside Properties/SQL. Keep the
		// peer tab only when this batch has no diagram to host that copy.
		boolean planShownInDiagram = model.showDiagramTab
				&& (model.diagramComponent instanceof DiagramDockingPanel
						|| (model.hostSharedDiagram && sharedDiagram instanceof DiagramDockingPanel));
		if (model.planText != null && !planShownInDiagram) {
			planTabTitle = model.planTabTitle != null && !model.planTabTitle.isBlank()
					? model.planTabTitle
					: planTabTitleFor(model.planText);
			tabs.addTab(planTabTitle, new JScrollPane(readOnlyArea(model.planText)));
		}
		JPanel diagramHost = null;
		if (model.showDiagramTab) {
			diagramHost = new JPanel(new BorderLayout());
			diagramHost.setOpaque(false);
			if (model.diagramComponent != null) {
				Component diagram = model.diagramComponent;
				ensureDiagramInClip(diagram);
				JPanel clip = clipForDiagram(diagram);
				Container parent = clip.getParent();
				if (parent != null) {
					parent.remove(clip);
				}
				diagramHost.add(clip, BorderLayout.CENTER);
			} else if (model.hostSharedDiagram && sharedDiagram != null) {
				// Clip is attached in showGroups after this host is on screen.
				pendingDiagramHost = diagramHost;
			} else if (model.planText != null) {
				JLabel hint = new JLabel("Plan diagram is not available for this batch.");
				hint.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
				diagramHost.add(hint, BorderLayout.NORTH);
			}
			String diagramTitle = model.diagramTabTitle != null && !model.diagramTabTitle.isBlank()
					? model.diagramTabTitle
					: TAB_DIAGRAM;
			tabs.addTab(diagramTitle, diagramHost);
		}
		if (model.resultsComponent != null) {
			tabs.addTab(TAB_RESULTS, model.resultsComponent);
		} else if (model.statusMessage != null && !model.statusMessage.isBlank() && model.planText == null) {
			JPanel statusPane = new JPanel(new BorderLayout());
			statusPane.add(boxedStatus(model.statusMessage, model.statusIsError), BorderLayout.NORTH);
			tabs.addTab(TAB_RESULTS, statusPane);
		}

		if (tabs.getTabCount() == 0) {
			// Progress rows (running / not yet started) are header-only — never "Done."
			if (model.running || model.statusMessage == null || model.statusMessage.isBlank()) {
				root.add(header, BorderLayout.NORTH);
				return new GroupWidgets(root, null, null, false, model.running);
			}
			root.add(stackNorth(header, boxedStatus(model.statusMessage, model.statusIsError)),
					BorderLayout.NORTH);
			return new GroupWidgets(root, null, null, false, model.running);
		}

		// One pane only: drop the tab strip and show the content directly.
		if (tabs.getTabCount() == 1) {
			Component only = tabs.getComponentAt(0);
			String title = tabs.getTitleAt(0);
			root.add(header, BorderLayout.NORTH);
			if (TAB_RESULTS.equals(title) && model.resultsComponent == null
					&& model.statusMessage != null && !model.statusMessage.isBlank()) {
				root.add(boxedStatus(model.statusMessage, model.statusIsError), BorderLayout.CENTER);
			} else {
				root.add(only, BorderLayout.CENTER);
			}
			boolean canGrow = model.planText != null || model.showDiagramTab;
			return new GroupWidgets(root, null, anonymizedArea, canGrow, model.running);
		}

		if (model.selectTab != null) {
			String want = model.selectTab;
			if (TAB_TEXT_JSON.equals(want) && planTabTitle != null) {
				want = planTabTitle;
			}
			int idx = tabs.indexOfTab(want);
			if (idx >= 0) {
				tabs.setSelectedIndex(idx);
			}
		}
		root.add(header, BorderLayout.NORTH);
		root.add(tabs, BorderLayout.CENTER);
		boolean canGrow = model.planText != null || model.showDiagramTab;
		return new GroupWidgets(root, tabs, anonymizedArea, canGrow, model.running);
	}

	private static JComponent boxedStatus(String text, boolean error) {
		String display = error ? formatBatchErrorText(text) : text;
		if (error) {
			JTextArea area = readOnlyArea(display);
			Color border = errorBorderColor();
			Color bg = errorBackgroundColor();
			Color fg = errorForegroundColor();
			area.setBackground(bg);
			area.setForeground(fg);
			area.setOpaque(true);
			area.setBorder(BorderFactory.createCompoundBorder(
					BorderFactory.createLineBorder(border, 2),
					BorderFactory.createEmptyBorder(8, 10, 8, 10)));
			JPanel wrap = new JPanel(new BorderLayout());
			wrap.setOpaque(false);
			wrap.setBorder(BorderFactory.createEmptyBorder(0, 10, 8, 10));
			wrap.add(area, BorderLayout.CENTER);
			return wrap;
		}
		JLabel status = topAlignedLabel(display);
		status.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createEmptyBorder(0, 10, 8, 10),
				BorderFactory.createCompoundBorder(
						BorderFactory.createLineBorder(status.getBackground().darker()),
						BorderFactory.createEmptyBorder(8, 10, 8, 10))));
		return status;
	}

	/** Drop internal method prefixes so the box shows the Postgres message. */
	static String formatBatchErrorText(String text) {
		if (text == null) {
			return "";
		}
		String cleaned = text.strip();
		cleaned = cleaned.replaceFirst("(?is)^Error from Database\\.pg_executeStatement\\(\\):\\s*", "");
		cleaned = cleaned.replaceFirst("(?is)^Error from Database\\.pg_init\\(\\):\\s*", "");
		return cleaned.strip();
	}

	private static Color errorBorderColor() {
		Color c = UIManager.getColor("Component.error.borderColor");
		if (c == null) {
			c = UIManager.getColor("Objects.Red");
		}
		return c != null ? c : new Color(0xC0, 0x28, 0x28);
	}

	private static Color errorForegroundColor() {
		Color c = UIManager.getColor("Component.error.foreground");
		if (c != null) {
			return c;
		}
		Color border = errorBorderColor();
		Color bg = UIManager.getColor("TextArea.background");
		if (bg == null) {
			bg = UIManager.getColor("Panel.background");
		}
		if (bg != null && isDark(bg)) {
			return new Color(
					Math.min(255, border.getRed() + 40),
					Math.min(255, border.getGreen() + 40),
					Math.min(255, border.getBlue() + 40));
		}
		return border;
	}

	private static Color errorBackgroundColor() {
		Color bg = UIManager.getColor("TextArea.background");
		if (bg == null) {
			bg = UIManager.getColor("Panel.background");
		}
		if (bg == null) {
			return new Color(0x3A, 0x1F, 0x1F);
		}
		Color border = errorBorderColor();
		float t = isDark(bg) ? 0.22f : 0.12f;
		return new Color(
				clampRgb(bg.getRed() + (int) ((border.getRed() - bg.getRed()) * t)),
				clampRgb(bg.getGreen() + (int) ((border.getGreen() - bg.getGreen()) * t)),
				clampRgb(bg.getBlue() + (int) ((border.getBlue() - bg.getBlue()) * t)));
	}

	private static boolean isDark(Color c) {
		return (c.getRed() * 0.299 + c.getGreen() * 0.587 + c.getBlue() * 0.114) < 128;
	}

	private static int clampRgb(int v) {
		return Math.max(0, Math.min(255, v));
	}

	private JComponent batchHeader(String label, boolean running) {
		JLabel text = new JLabel(label);
		text.setFont(text.getFont().deriveFont(Font.BOLD));
		if (!running) {
			text.setBorder(BorderFactory.createEmptyBorder(8, 10, 4, 10));
			return text;
		}
		JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
		row.setOpaque(false);
		row.setBorder(BorderFactory.createEmptyBorder(6, 8, 2, 8));
		JLabel icon = new JLabel(spinIcon);
		icon.setToolTipText("Running");
		spinTargets.add(icon);
		row.add(icon);
		row.add(text);
		return row;
	}

	private void setSpinning(boolean spinning) {
		if (!spinning) {
			if (spinTimer != null) {
				spinTimer.stop();
			}
			return;
		}
		if (spinTimer == null) {
			spinTimer = new Timer(80, e -> {
				spinAngle = (spinAngle + 30) % 360;
				for (JLabel target : spinTargets) {
					target.repaint();
				}
			});
		}
		if (!spinTimer.isRunning()) {
			spinTimer.start();
		}
	}

	/** Header stays above the status line. BorderLayout.NORTH can hold only one child. */
	private static JPanel stackNorth(JComponent header, JComponent body) {
		JPanel column = new JPanel();
		column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
		column.setOpaque(false);
		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		body.setAlignmentX(Component.LEFT_ALIGNMENT);
		column.add(header);
		column.add(body);
		return column;
	}

	private static JLabel topAlignedLabel(String text) {
		JLabel label = new JLabel(text);
		label.setVerticalAlignment(SwingConstants.TOP);
		label.setHorizontalAlignment(SwingConstants.LEFT);
		return label;
	}

	private static JTextArea readOnlyArea(String text) {
		JTextArea area = new JTextArea(text);
		area.setEditable(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		Utils.installCrossPlatformEditBindings(area);
		return area;
	}

	/** Select Anonymized SQL on the first group that has it. */
	public void selectFirstAnonymizedSqlTab() {
		for (GroupWidgets g : groups) {
			if (g.tabs == null) {
				continue;
			}
			int idx = g.tabs.indexOfTab(TAB_ANONYMIZED_SQL);
			if (idx >= 0) {
				g.tabs.setSelectedIndex(idx);
				return;
			}
		}
	}

	public static final class BatchGroupModel {
		public String batchSql;
		public String label;
		public boolean showAnonymizedSql;
		public String anonymizedSql;
		public String planText;
		/** Override for plan result tab; default from {@link #planTabTitleFor(String)}. */
		public String planTabTitle;
		/** Override for the diagram tab title; default {@link #TAB_DIAGRAM}. */
		public String diagramTabTitle;
		public boolean showDiagramTab;
		public boolean hostSharedDiagram;
		/** Dedicated diagram for this batch (multi-EXPLAIN); preferred over {@link #hostSharedDiagram}. */
		public Component diagramComponent;
		public boolean statusOnly;
		public String statusMessage;
		/** When true, {@link #statusMessage} is shown with error styling. */
		public boolean statusIsError;
		public Component resultsComponent;
		public boolean running;
		public String selectTab;
	}

	private static final class GroupWidgets {
		final JPanel root;
		final JTabbedPane tabs;
		final JTextArea anonymizedArea;
		/** True when the group includes plan text or a diagram and may use the tall pane. */
		final boolean canGrow;

		final boolean running;
		int height;

		GroupWidgets(JPanel root, JTabbedPane tabs, JTextArea anonymizedArea, boolean canGrow, boolean running) {
			this.root = root;
			this.tabs = tabs;
			this.anonymizedArea = anonymizedArea;
			this.canGrow = canGrow;
			this.running = running;
		}
	}
}
