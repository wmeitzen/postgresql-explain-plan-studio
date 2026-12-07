package com.williammeitzen.peps.gui;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.BorderFactory;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.table.JTableHeader;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.View;

import com.williammeitzen.peps.model.Database;

/**
 * Property/Value table with Expand all / Calculated properties above, optional
 * calculated metrics below a separator, then Red Text Notes and Notes in the
 * same scroll view (not a separate split pane).
 */
public class OperatorDetailsPanel extends JPanel {

	private static final long serialVersionUID = 1L;

	/** ~3× typical default unit increment so the mouse wheel moves farther. */
	private static final int WHEEL_UNIT_INCREMENT = 48;

	/** Preference: Expand all survives plan switches, empty selection, and restarts. */
	private static boolean expandAllPreference = false;

	/** Preference: show calculated metrics when the operator has any. */
	private static boolean calculatedFieldsPreference = true;

	/** Skip config writes while applying loaded preferences. */
	private static boolean suppressPreferenceSave = false;

	private final OperationPropertiesPanel propertiesPanel;
	private final OperationPropertiesPanel calculatedPanel;
	private final JCheckBox expandAllCheckbox;
	private final JCheckBox calculatedFieldsCheckbox;
	private final JTextPane operatorDescriptionArea;
	private String operatorDescriptionHtml = "";
	/** Last viewport width used for wrap; avoids revalidate feedback that shakes the grid. */
	private int lastWrapViewportWidth = -1;
	private final JLabel calculatedHeading;
	private final NoteSection redTextNotesSection;
	private final NoteSection notesSection;
	private final JPanel tableWithHeader;
	private final JPanel calculatedTableWithHeader;
	private final JPanel calculatedBlock;
	private final JPanel propertiesBlock;
	private final JPanel columnView;
	private final JScrollPane scroll;
	private final JPanel optionsBar;

	private boolean hasCalculatedFields = false;

	/** True after Ctrl-A until the user clicks or types, so Ctrl-C copies the whole pane. */
	private boolean fullPaneSelection = false;

	private final KeyEventDispatcher propertiesKeyDispatcher = this::dispatchPropertiesKeys;

	private final AWTEventListener propertiesMouseListener = event -> {
		if (!(event instanceof MouseEvent) || event.getID() != MouseEvent.MOUSE_PRESSED) {
			return;
		}
		Object source = event.getSource();
		if (source instanceof Component && SwingUtilities.isDescendingFrom((Component) source, this)) {
			fullPaneSelection = false;
		}
	};

	public static boolean isExpandAllPreference() {
		return expandAllPreference;
	}

	public static void setExpandAllPreference(boolean value) {
		if (expandAllPreference == value) {
			return;
		}
		expandAllPreference = value;
		if (!suppressPreferenceSave) {
			Database.saveExpandAllProperties(value);
		}
	}

	public static boolean isCalculatedFieldsPreference() {
		return calculatedFieldsPreference;
	}

	public static void setCalculatedFieldsPreference(boolean value) {
		if (calculatedFieldsPreference == value) {
			return;
		}
		calculatedFieldsPreference = value;
		if (!suppressPreferenceSave) {
			Database.saveShowCalculatedProperties(value);
		}
	}

	/** Load Expand all / Calculated properties from config (after {@code Database.init()}). */
	public static void loadPreferencesFromConfig() {
		suppressPreferenceSave = true;
		try {
			expandAllPreference = Database.loadExpandAllProperties();
			calculatedFieldsPreference = Database.loadShowCalculatedProperties();
		} finally {
			suppressPreferenceSave = false;
		}
	}

	public OperatorDetailsPanel(PlanGraphPanel graphPanel) {
		super(new BorderLayout());
		propertiesPanel = graphPanel != null
				? new OperationPropertiesPanel(graphPanel)
				: new OperationPropertiesPanel();
		if (graphPanel == null) {
			propertiesPanel.createComponents();
		}

		calculatedPanel = new OperationPropertiesPanel();
		calculatedPanel.createComponents();

		expandAllCheckbox = new JCheckBox("Expand all");
		expandAllCheckbox.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
		expandAllCheckbox.setOpaque(false);
		expandAllCheckbox.setFocusable(false);
		expandAllCheckbox.setSelected(expandAllPreference);
		expandAllCheckbox.addActionListener(e ->
				propertiesPanel.setExpandAll(expandAllCheckbox.isSelected()));

		calculatedFieldsCheckbox = new JCheckBox("Calculated properties");
		calculatedFieldsCheckbox.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
		calculatedFieldsCheckbox.setOpaque(false);
		calculatedFieldsCheckbox.setFocusable(false);
		calculatedFieldsCheckbox.setSelected(calculatedFieldsPreference);
		calculatedFieldsCheckbox.setVisible(false);
		calculatedFieldsCheckbox.addActionListener(e -> {
			setCalculatedFieldsPreference(calculatedFieldsCheckbox.isSelected());
			updateCalculatedVisibility();
			// Parallel-balance Red Text Notes track Calculated Properties visibility.
			propertiesPanel.refreshNotesFromGraph();
		});

		optionsBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
		optionsBar.setOpaque(true);
		optionsBar.setBorder(new EmptyBorder(2, 0, 0, 0));
		optionsBar.add(expandAllCheckbox);
		optionsBar.add(calculatedFieldsCheckbox);

		operatorDescriptionArea = new JTextPane();
		operatorDescriptionArea.setEditable(false);
		operatorDescriptionArea.setFocusable(true);
		operatorDescriptionArea.setOpaque(true);
		operatorDescriptionArea.setBorder(new EmptyBorder(6, 8, 8, 8));
		operatorDescriptionArea.setAlignmentX(LEFT_ALIGNMENT);
		operatorDescriptionArea.setVisible(false);
		operatorDescriptionArea.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
		operatorDescriptionArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
		// Keep the caret out of the way; selection/copy still works.
		operatorDescriptionArea.getCaret().setVisible(false);

		calculatedHeading = new JLabel("Calculated Properties");
		calculatedHeading.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
		calculatedHeading.setBorder(new EmptyBorder(8, 8, 4, 8));
		calculatedHeading.setOpaque(true);
		calculatedHeading.setAlignmentX(LEFT_ALIGNMENT);

		redTextNotesSection = new NoteSection("Red Text Notes:", true);
		notesSection = new NoteSection("Notes:", false);

		// BoxLayout (not BorderLayout.CENTER) so the grid keeps its column preferred
		// widths — BorderLayout stretches the table and made the Property/Value
		// divider feel capped by the other column.
		tableWithHeader = buildTableWithHeader(propertiesPanel);
		calculatedTableWithHeader = buildTableWithHeader(calculatedPanel);

		JSeparator calculatedSeparator = new JSeparator();
		calculatedSeparator.setAlignmentX(LEFT_ALIGNMENT);
		calculatedSeparator.setMaximumSize(new Dimension(Integer.MAX_VALUE, calculatedSeparator.getPreferredSize().height));

		calculatedBlock = new JPanel();
		calculatedBlock.setLayout(new BoxLayout(calculatedBlock, BoxLayout.Y_AXIS));
		calculatedBlock.setOpaque(false);
		calculatedBlock.setAlignmentX(LEFT_ALIGNMENT);
		calculatedBlock.setBorder(new EmptyBorder(8, 0, 0, 0));
		calculatedBlock.add(calculatedSeparator);
		calculatedBlock.add(calculatedHeading);
		calculatedBlock.add(calculatedTableWithHeader);
		calculatedBlock.setVisible(false);

		propertiesBlock = new JPanel();
		propertiesBlock.setLayout(new BoxLayout(propertiesBlock, BoxLayout.Y_AXIS));
		propertiesBlock.setOpaque(false);
		propertiesBlock.setAlignmentX(LEFT_ALIGNMENT);
		optionsBar.setAlignmentX(LEFT_ALIGNMENT);
		propertiesBlock.add(optionsBar);
		propertiesBlock.add(operatorDescriptionArea);
		propertiesBlock.add(tableWithHeader);

		// Stack EXPLAIN grid, calculated grid, Red Text Notes, then Notes.
		columnView = new JPanel();
		columnView.setLayout(new BoxLayout(columnView, BoxLayout.Y_AXIS));
		columnView.setAlignmentX(LEFT_ALIGNMENT);
		columnView.setAlignmentY(TOP_ALIGNMENT);
		columnView.add(propertiesBlock);
		columnView.add(calculatedBlock);
		columnView.add(redTextNotesSection.block);
		columnView.add(notesSection.block);
		columnView.add(Box.createVerticalGlue());

		// JScrollPane centers a short view by default — pin content to the top.
		JPanel scrollContent = new JPanel(new BorderLayout());
		scrollContent.setOpaque(false);
		scrollContent.add(columnView, BorderLayout.NORTH);

		scroll = new JScrollPane(scrollContent,
				JScrollPane.VERTICAL_SCROLLBAR_ALWAYS, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		scroll.getVerticalScrollBar().setUnitIncrement(WHEEL_UNIT_INCREMENT);
		scroll.getHorizontalScrollBar().setUnitIncrement(WHEEL_UNIT_INCREMENT);
		scroll.getViewport().setScrollMode(JViewport.BLIT_SCROLL_MODE);
		add(scroll, BorderLayout.CENTER);
		applyThemeSurface();

		// Keep Notes wrap width tied to the visible viewport, even when the grid is wider
		ChangeListener viewportListener = (ChangeEvent e) -> updateNotesWrapToViewport();
		scroll.getViewport().addChangeListener(viewportListener);
		scroll.getViewport().addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				updateNotesWrapToViewport();
			}
		});

		propertiesPanel.setNotesListener(this::setOperatorNotes);
		propertiesPanel.setExpandAllListener(selected -> {
			if (expandAllCheckbox.isSelected() != selected) {
				expandAllCheckbox.setSelected(selected);
			}
		});
		setOperatorNotes(PlanGraphPanel.OperatorNotes.empty());
		// Empty until an operator is clicked on the diagram.
		showEmptyState();
	}

	@Override
	public void addNotify() {
		super.addNotify();
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(propertiesKeyDispatcher);
		Toolkit.getDefaultToolkit().addAWTEventListener(propertiesMouseListener, AWTEvent.MOUSE_EVENT_MASK);
	}

	@Override
	public void removeNotify() {
		KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(propertiesKeyDispatcher);
		Toolkit.getDefaultToolkit().removeAWTEventListener(propertiesMouseListener);
		super.removeNotify();
	}

	/**
	 * Ctrl-A selects the description, both grids, and the notes. The next Ctrl-C
	 * copies that whole block; a click or another key returns copy to the focused field.
	 */
	private boolean dispatchPropertiesKeys(KeyEvent event) {
		if (event.getID() != KeyEvent.KEY_PRESSED) {
			return false;
		}
		Component focus = event.getComponent();
		if (focus == null || !SwingUtilities.isDescendingFrom(focus, this)) {
			return false;
		}
		int mods = event.getModifiersEx();
		boolean command = (mods & InputEvent.CTRL_DOWN_MASK) != 0 || (mods & InputEvent.META_DOWN_MASK) != 0;
		if (!command) {
			int code = event.getKeyCode();
			if (code != KeyEvent.VK_SHIFT && code != KeyEvent.VK_CONTROL && code != KeyEvent.VK_ALT
					&& code != KeyEvent.VK_META) {
				fullPaneSelection = false;
			}
			return false;
		}
		if ((mods & InputEvent.ALT_DOWN_MASK) != 0) {
			return false;
		}
		if (event.getKeyCode() == KeyEvent.VK_A) {
			selectAllPropertiesContent();
			return true;
		}
		if (event.getKeyCode() == KeyEvent.VK_C && fullPaneSelection) {
			copyPropertiesClipboard();
			return true;
		}
		return false;
	}

	void selectAllPropertiesContent() {
		stopTableEditing(propertiesPanel);
		stopTableEditing(calculatedPanel);
		selectComponentText(operatorDescriptionArea);
		selectAllRows(propertiesPanel);
		if (calculatedBlock.isVisible()) {
			selectAllRows(calculatedPanel);
		}
		if (redTextNotesSection.heading instanceof JTextComponent) {
			selectComponentText((JTextComponent) redTextNotesSection.heading);
		}
		selectComponentText(redTextNotesSection.area);
		selectComponentText(notesSection.area);
		fullPaneSelection = true;
	}

	void copyPropertiesClipboard() {
		String text = buildPropertiesClipboardText();
		if (text.isEmpty()) {
			return;
		}
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
	}

	/** Description, property grids, calculated grid, and notes, in pane order. */
	String buildPropertiesClipboardText() {
		StringBuilder sb = new StringBuilder();
		if (operatorDescriptionArea.isVisible()) {
			appendBlock(sb, plainText(operatorDescriptionArea));
		}
		if (propertiesBlock.isVisible()) {
			appendTable(sb, propertiesPanel);
		}
		if (calculatedBlock.isVisible()) {
			appendBlock(sb, "Calculated Properties");
			appendTable(sb, calculatedPanel);
		}
		if (redTextNotesSection.block.isVisible()) {
			appendBlock(sb, labelText(redTextNotesSection.heading));
			appendBlock(sb, plainText(redTextNotesSection.area));
		}
		if (notesSection.block.isVisible()) {
			appendBlock(sb, labelText(notesSection.heading));
			appendBlock(sb, plainText(notesSection.area));
		}
		return sb.toString().trim();
	}

	private static void stopTableEditing(JTable table) {
		if (table != null && table.isEditing() && table.getCellEditor() != null) {
			table.getCellEditor().stopCellEditing();
		}
	}

	private static void selectAllRows(JTable table) {
		if (table == null || !table.isVisible() || table.getRowCount() <= 0) {
			return;
		}
		table.setRowSelectionInterval(0, table.getRowCount() - 1);
	}

	private static void selectComponentText(JTextComponent text) {
		if (text == null || !text.isVisible() || text.getDocument().getLength() == 0) {
			return;
		}
		text.selectAll();
		if (text.getCaret() != null) {
			text.getCaret().setSelectionVisible(true);
		}
	}

	private static void appendTable(StringBuilder sb, JTable table) {
		if (table == null || table.getRowCount() <= 0 || table.getColumnCount() <= 0) {
			return;
		}
		StringBuilder block = new StringBuilder();
		for (int col = 0; col < table.getColumnCount(); col++) {
			if (col > 0) {
				block.append('\t');
			}
			Object header = table.getColumnModel().getColumn(col).getHeaderValue();
			block.append(header == null ? "" : header.toString());
		}
		block.append('\n');
		for (int row = 0; row < table.getRowCount(); row++) {
			for (int col = 0; col < table.getColumnCount(); col++) {
				if (col > 0) {
					block.append('\t');
				}
				Object value = table.getValueAt(row, col);
				block.append(value == null ? "" : value.toString().replace('\t', ' ').replace('\n', ' '));
			}
			block.append('\n');
		}
		appendBlock(sb, block.toString().trim());
	}

	private static void appendBlock(StringBuilder sb, String text) {
		if (text == null) {
			return;
		}
		String trimmed = text.trim();
		if (trimmed.isEmpty()) {
			return;
		}
		if (sb.length() > 0) {
			sb.append("\n\n");
		}
		sb.append(trimmed);
	}

	private static String plainText(JTextComponent text) {
		if (text == null || text.getDocument().getLength() == 0) {
			return "";
		}
		try {
			return text.getDocument().getText(0, text.getDocument().getLength());
		} catch (BadLocationException ex) {
			return text.getText();
		}
	}

	private static String labelText(JComponent heading) {
		if (heading instanceof JTextComponent) {
			return ((JTextComponent) heading).getText();
		}
		if (heading instanceof JLabel) {
			return ((JLabel) heading).getText();
		}
		return "";
	}

	private static String unescapeHtml(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		return text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
	}

	private static JPanel buildTableWithHeader(OperationPropertiesPanel table) {
		JPanel wrap = new JPanel();
		wrap.setLayout(new BoxLayout(wrap, BoxLayout.Y_AXIS));
		wrap.setOpaque(false);
		JTableHeader header = table.getTableHeader();
		header.setAlignmentX(LEFT_ALIGNMENT);
		table.setAlignmentX(LEFT_ALIGNMENT);
		wrap.add(header);
		wrap.add(table);
		wrap.setAlignmentX(LEFT_ALIGNMENT);
		return wrap;
	}

	/** Hide Expand all / grid / notes until an operator is selected. */
	public void clearOperatorProperties() {
		propertiesPanel.clearOperatorProperties();
		calculatedPanel.clearOperatorProperties();
		expandAllCheckbox.setSelected(expandAllPreference);
		calculatedFieldsCheckbox.setSelected(calculatedFieldsPreference);
		hasCalculatedFields = false;
		calculatedFieldsCheckbox.setVisible(false);
		showEmptyState();
		scrollToTop();
	}

	private void showEmptyState() {
		propertiesBlock.setVisible(false);
		calculatedBlock.setVisible(false);
		redTextNotesSection.setVisible(false);
		notesSection.setVisible(false);
		setOperatorDescription("");
		setOperatorNotes(PlanGraphPanel.OperatorNotes.empty());
		columnView.revalidate();
		columnView.repaint();
	}

	void setOperatorDescription(String description) {
		operatorDescriptionHtml = description == null ? "" : description.trim();
		applyOperatorDescriptionHtml();
		operatorDescriptionArea.setVisible(!operatorDescriptionHtml.isEmpty() && propertiesBlock.isVisible());
		lastWrapViewportWidth = -1;
		updateNotesWrapToViewport();
	}

	/** Render a small HTML fragment ({@code <b>} only) into the styled description pane. */
	private void applyOperatorDescriptionHtml() {
		StyledDocument doc = operatorDescriptionArea.getStyledDocument();
		try {
			doc.remove(0, doc.getLength());
		} catch (BadLocationException ignored) {
			return;
		}
		if (operatorDescriptionHtml.isEmpty()) {
			return;
		}
		Color fg = operatorDescriptionArea.getForeground();
		if (fg == null) {
			fg = UIManager.getColor("Label.foreground");
		}
		SimpleAttributeSet plain = new SimpleAttributeSet();
		StyleConstants.setFontFamily(plain, Font.SANS_SERIF);
		StyleConstants.setFontSize(plain, 12);
		if (fg != null) {
			StyleConstants.setForeground(plain, fg);
		}
		SimpleAttributeSet bold = new SimpleAttributeSet(plain);
		StyleConstants.setBold(bold, true);
		String html = operatorDescriptionHtml;
		int cursor = 0;
		while (cursor < html.length()) {
			int boldStart = html.indexOf("<b>", cursor);
			if (boldStart < 0) {
				insertDescriptionRun(doc, html.substring(cursor), plain);
				break;
			}
			if (boldStart > cursor) {
				insertDescriptionRun(doc, html.substring(cursor, boldStart), plain);
			}
			int boldEnd = html.indexOf("</b>", boldStart + 3);
			if (boldEnd < 0) {
				insertDescriptionRun(doc, html.substring(boldStart + 3), bold);
				break;
			}
			insertDescriptionRun(doc, html.substring(boldStart + 3, boldEnd), bold);
			cursor = boldEnd + 4;
		}
		operatorDescriptionArea.setCaretPosition(0);
	}

	private static void insertDescriptionRun(StyledDocument doc, String text, SimpleAttributeSet attrs) {
		if (text == null || text.isEmpty()) {
			return;
		}
		text = unescapeHtml(text);
		try {
			doc.insertString(doc.getLength(), text, attrs);
		} catch (BadLocationException ignored) {
			// ignore
		}
	}

	void showPropertiesChrome() {
		propertiesBlock.setVisible(true);
		columnView.revalidate();
		columnView.repaint();
	}

	/** Match panel/notes surfaces to Light vs Dark (replaces hard-coded light slate). */
	public void applyThemeSurface() {
		Color surface = UiTheme.uiColor(UiTheme.elevatedSurfaceColor());
		Color border = UiTheme.subtleBorderColor();
		Color panel = UiTheme.uiColor(UiTheme.surfaceColor());
		Color fg = UIManager.getColor("Label.foreground");
		setOpaque(true);
		setBackground(panel);
		setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createEmptyBorder(6, 6, 6, 6),
				BorderFactory.createCompoundBorder(
						BorderFactory.createLineBorder(border),
						new EmptyBorder(4, 4, 4, 4))));
		optionsBar.setBackground(surface);
		operatorDescriptionArea.setBackground(surface);
		calculatedHeading.setBackground(surface);
		if (fg != null) {
			calculatedHeading.setForeground(fg);
			operatorDescriptionArea.setForeground(fg);
		}
		if (!operatorDescriptionHtml.isEmpty()) {
			applyOperatorDescriptionHtml();
		}
		redTextNotesSection.applyTheme(surface, fg);
		notesSection.applyTheme(surface, fg);
		propertiesBlock.setBackground(surface);
		calculatedBlock.setBackground(surface);
		tableWithHeader.setBackground(surface);
		calculatedTableWithHeader.setBackground(surface);
		columnView.setBackground(surface);
		scroll.getViewport().setBackground(surface);
		stylePropertiesTable(propertiesPanel, surface, fg);
		stylePropertiesTable(calculatedPanel, surface, fg);
	}

	private static void stylePropertiesTable(OperationPropertiesPanel table, Color surface, Color fg) {
		if (table == null) {
			return;
		}
		table.setBackground(surface);
		if (fg != null) {
			table.setForeground(fg);
		}
		table.setGridColor(UiTheme.subtleBorderColor());
	}

	@Override
	public void updateUI() {
		super.updateUI();
		if (scroll != null) {
			applyThemeSurface();
		}
	}

	/**
	 * Constrain note sections to the visible viewport width so wrapping follows
	 * the pane, not the (possibly wider) Property/Value grid. Uses the text View
	 * preferred span so Mac gets a full wrapped height instead of clipped lines.
	 */
	private void updateNotesWrapToViewport() {
		JViewport viewport = scroll.getViewport();
		if (viewport == null) {
			return;
		}
		int viewportWidth = viewport.getExtentSize().width;
		if (viewportWidth <= 0) {
			return;
		}
		// Skip no-op / 1px jitter updates: revalidate → scrollbar toggle → shake loop.
		if (Math.abs(viewportWidth - lastWrapViewportWidth) <= 1) {
			return;
		}
		lastWrapViewportWidth = viewportWidth;
		redTextNotesSection.fitToWidth(viewportWidth);
		notesSection.fitToWidth(viewportWidth);
		fitOperatorDescriptionToWidth(viewportWidth);
		columnView.revalidate();
	}

	private void fitOperatorDescriptionToWidth(int viewportWidth) {
		if (!operatorDescriptionArea.isVisible() || viewportWidth <= 0) {
			return;
		}
		operatorDescriptionArea.setMaximumSize(new Dimension(viewportWidth, Integer.MAX_VALUE));
		operatorDescriptionArea.setSize(viewportWidth, Short.MAX_VALUE);
		int textWidth = Math.max(1, viewportWidth
				- operatorDescriptionArea.getInsets().left
				- operatorDescriptionArea.getInsets().right);
		View rootView = operatorDescriptionArea.getUI().getRootView(operatorDescriptionArea);
		rootView.setSize(textWidth, Float.MAX_VALUE);
		int textHeight = (int) Math.ceil(rootView.getPreferredSpan(View.Y_AXIS));
		int totalHeight = textHeight
				+ operatorDescriptionArea.getInsets().top
				+ operatorDescriptionArea.getInsets().bottom;
		int minLine = operatorDescriptionArea.getFontMetrics(operatorDescriptionArea.getFont()).getHeight()
				+ operatorDescriptionArea.getInsets().top
				+ operatorDescriptionArea.getInsets().bottom;
		totalHeight = Math.max(totalHeight, minLine);
		operatorDescriptionArea.setPreferredSize(new Dimension(viewportWidth, totalHeight));
		operatorDescriptionArea.setMaximumSize(new Dimension(viewportWidth, totalHeight));
	}

	void setOperatorNotes(PlanGraphPanel.OperatorNotes operatorNotes) {
		PlanGraphPanel.OperatorNotes notes = (operatorNotes == null)
				? PlanGraphPanel.OperatorNotes.empty()
				: operatorNotes;
		boolean showChrome = propertiesBlock.isVisible();
		redTextNotesSection.setText(notes.redTextNotes, showChrome);
		notesSection.setText(notes.notes, showChrome);
		updateNotesWrapToViewport();
		columnView.revalidate();
		columnView.repaint();
	}

	private void updateCalculatedVisibility() {
		boolean show = propertiesBlock.isVisible()
				&& hasCalculatedFields
				&& calculatedFieldsPreference;
		calculatedFieldsCheckbox.setVisible(propertiesBlock.isVisible() && hasCalculatedFields);
		calculatedFieldsCheckbox.setSelected(calculatedFieldsPreference);
		calculatedBlock.setVisible(show);
		columnView.revalidate();
		columnView.repaint();
	}

	private void loadCalculatedFields(int operatorPropertyId) {
		PlanGraphPanel graph = propertiesPanel.getPlanGraphPanel();
		PlanGraphPanel.OperatorCalculatedProperties calculated = (graph == null)
				? new PlanGraphPanel.OperatorCalculatedProperties(new Object[0][2], new boolean[0])
				: graph.getOperatorCalculatedProperties(operatorPropertyId);
		hasCalculatedFields = calculated != null && calculated.rows != null && calculated.rows.length > 0;
		String nodeType = graph == null ? "" : graph.getOperatorDisplayTitle(operatorPropertyId);
		int displayNumber = graph == null ? -1 : graph.resolveOperatorDisplayNumber(operatorPropertyId);
		String propertyHeader = PlanGraphPanel.propertyColumnHeaderForOperator(displayNumber, nodeType);
		propertiesPanel.setPropertyColumnHeader(propertyHeader);
		if (hasCalculatedFields) {
			calculatedPanel.setPropertyColumnHeader(propertyHeader);
			calculatedPanel.setPropertiesDetails(calculated.rows, calculated.highlights);
		} else {
			calculatedPanel.clearOperatorProperties();
		}
		updateCalculatedVisibility();
	}

	private void scrollToTop() {
		SwingUtilities.invokeLater(() -> {
			scroll.getVerticalScrollBar().setValue(0);
			scroll.getHorizontalScrollBar().setValue(0);
			scroll.getViewport().setViewPosition(new Point(0, 0));
			updateNotesWrapToViewport();
		});
	}

	public OperationPropertiesPanel getPropertiesPanel() {
		return propertiesPanel;
	}

	public void setPlanGraphPanel(PlanGraphPanel graphPanel) {
		propertiesPanel.setPlanGraphPanel(graphPanel);
		clearOperatorProperties();
	}

	public void showOperatorProperties(int operatorPropertyId) {
		showPropertiesChrome();
		expandAllCheckbox.setSelected(expandAllPreference);
		propertiesPanel.syncExpandAllFromPreference();
		propertiesPanel.showOperatorProperties(operatorPropertyId);
		PlanGraphPanel graph = propertiesPanel.getPlanGraphPanel();
		setOperatorDescription(graph == null ? "" : graph.getOperatorDescription(operatorPropertyId));
		loadCalculatedFields(operatorPropertyId);
		scrollToTop();
	}

	/** Heading + wrapped text area that stays viewport-width even when the grid is wider. */
	private static final class NoteSection {
		final JPanel block;
		final JComponent heading;
		final JTextArea area;

		/**
		 * @param selectable when true, heading and body stay read-only but can be
		 *        selected/copied. Appearance stays label-like aside from the system
		 *        selection highlight while dragging.
		 */
		NoteSection(String title, boolean selectable) {
			Font headingFont = new Font(Font.SANS_SERIF, Font.BOLD, 12);
			if (selectable) {
				JTextField headingField = new JTextField(title);
				headingField.setEditable(false);
				headingField.setFocusable(true);
				headingField.setFont(headingFont);
				headingField.setBorder(new EmptyBorder(8, 8, 2, 8));
				headingField.setOpaque(true);
				headingField.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
				heading = headingField;
			} else {
				JLabel headingLabel = new JLabel(title);
				headingLabel.setFont(headingFont);
				headingLabel.setBorder(new EmptyBorder(8, 8, 2, 8));
				headingLabel.setOpaque(true);
				heading = headingLabel;
			}

			area = new JTextArea();
			area.setEditable(false);
			area.setFocusable(selectable);
			area.setLineWrap(true);
			area.setWrapStyleWord(true);
			area.setOpaque(true);
			area.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
			area.setBorder(new EmptyBorder(0, 8, 8, 8));
			area.setText("");
			if (selectable) {
				// I-beam cues selectability without changing colors or padding.
				area.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.TEXT_CURSOR));
			}

			block = new JPanel(new BorderLayout());
			block.setAlignmentX(LEFT_ALIGNMENT);
			block.add(heading, BorderLayout.NORTH);
			block.add(area, BorderLayout.CENTER);
			block.setVisible(false);
		}

		void setText(String text, boolean showWhenNonEmpty) {
			String notes = (text == null) ? "" : text.trim();
			area.setText(notes);
			setVisible(showWhenNonEmpty && !notes.isEmpty());
		}

		void setVisible(boolean visible) {
			block.setVisible(visible);
		}

		void applyTheme(Color surface, Color fg) {
			heading.setBackground(surface);
			area.setBackground(surface);
			block.setBackground(surface);
			if (fg != null) {
				heading.setForeground(fg);
				area.setForeground(fg);
				// Non-editable fields often paint with DisabledTextColor — keep label weight.
				if (heading instanceof JTextComponent) {
					((JTextComponent) heading).setDisabledTextColor(fg);
				}
				area.setDisabledTextColor(fg);
			}
		}

		void fitToWidth(int viewportWidth) {
			if (!block.isVisible() || viewportWidth <= 0) {
				return;
			}
			// Cap the section so BoxLayout does not stretch it to the wider property grid.
			block.setMaximumSize(new Dimension(viewportWidth, Integer.MAX_VALUE));
			area.setSize(viewportWidth, Short.MAX_VALUE);
			int textWidth = Math.max(1, viewportWidth
					- area.getInsets().left - area.getInsets().right);
			View rootView = area.getUI().getRootView(area);
			rootView.setSize(textWidth, Float.MAX_VALUE);
			int textHeight = (int) Math.ceil(rootView.getPreferredSpan(View.Y_AXIS));
			int totalHeight = textHeight + area.getInsets().top + area.getInsets().bottom;
			int minLine = area.getFontMetrics(area.getFont()).getHeight()
					+ area.getInsets().top + area.getInsets().bottom;
			totalHeight = Math.max(totalHeight, minLine);
			area.setPreferredSize(new Dimension(viewportWidth, totalHeight));
			area.setMaximumSize(new Dimension(viewportWidth, Integer.MAX_VALUE));
			int headingHeight = heading.getPreferredSize().height;
			block.setPreferredSize(new Dimension(viewportWidth, headingHeight + totalHeight));
			block.revalidate();
		}
	}
}
