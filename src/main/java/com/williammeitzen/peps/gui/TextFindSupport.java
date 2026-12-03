package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

/**
 * Ctrl/Cmd+F find for a {@link JTextComponent}: modeless Find dialog with
 * Previous / Next, F3 / Shift+F3. Installed by
 * {@link Utils#installCrossPlatformEditBindings(JTextComponent)}.
 */
public final class TextFindSupport {

	static final String CLIENT_PROPERTY = "peps.textFindSupport";

	private final JTextComponent text;
	/** Last Find query (package-visible for unit tests). */
	String lastQuery = "";

	private JDialog dialog;
	private JTextField queryField;
	private JLabel occurrenceLabel;
	private JButton prevBtn;
	private JButton nextBtn;
	private final List<Integer> matchStarts = new ArrayList<>();
	private int currentIndex = -1;

	private TextFindSupport(JTextComponent text) {
		this.text = text;
	}

	public static void install(JTextComponent text) {
		// Non-null marker (including Boolean.FALSE) skips install — used by the Find dialog field.
		if (text == null || text.getClientProperty(CLIENT_PROPERTY) != null) {
			return;
		}
		TextFindSupport support = new TextFindSupport(text);
		text.putClientProperty(CLIENT_PROPERTY, support);

		AbstractAction findAction = new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				support.showFindPrompt();
			}
		};
		AbstractAction findNextAction = new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				support.findNext();
			}
		};
		AbstractAction findPrevAction = new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				support.findPrevious();
			}
		};
		text.getActionMap().put("peps-text-find", findAction);
		text.getActionMap().put("peps-text-find-next", findNextAction);
		text.getActionMap().put("peps-text-find-prev", findPrevAction);

		int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		javax.swing.InputMap focused = text.getInputMap(JComponent.WHEN_FOCUSED);
		focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_F, menuMask), "peps-text-find");
		if (menuMask != InputEvent.CTRL_DOWN_MASK) {
			focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK), "peps-text-find");
		}
		focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), "peps-text-find-next");
		focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK), "peps-text-find-prev");
		focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_G, menuMask), "peps-text-find-next");
		focused.put(KeyStroke.getKeyStroke(KeyEvent.VK_G, menuMask | InputEvent.SHIFT_DOWN_MASK),
				"peps-text-find-prev");

		JPopupMenu popup = text.getComponentPopupMenu();
		if (popup != null) {
			JMenuItem find = new JMenuItem(findAction);
			find.setText("Find…");
			popup.addSeparator();
			popup.add(find);
		}
	}

	/** If {@code focus} is a text field with find installed, open Find and return true. */
	public static boolean tryShowFind(Component focus) {
		TextFindSupport support = supportOf(focus);
		if (support == null) {
			return false;
		}
		support.showFindPrompt();
		return true;
	}

	public static boolean tryFindNext(Component focus) {
		TextFindSupport support = supportOf(focus);
		if (support == null) {
			return false;
		}
		support.findNext();
		return true;
	}

	public static boolean tryFindPrevious(Component focus) {
		TextFindSupport support = supportOf(focus);
		if (support == null) {
			return false;
		}
		support.findPrevious();
		return true;
	}

	private static TextFindSupport supportOf(Component focus) {
		if (!(focus instanceof JTextComponent)) {
			return null;
		}
		Object prop = ((JTextComponent) focus).getClientProperty(CLIENT_PROPERTY);
		return prop instanceof TextFindSupport ? (TextFindSupport) prop : null;
	}

	void showFindPrompt() {
		ensureDialog();
		String initial = text.getSelectedText();
		if (initial == null || initial.isEmpty()) {
			initial = lastQuery;
		}
		if (initial == null) {
			initial = "";
		}
		queryField.setText(initial);
		queryField.selectAll();
		dialog.setVisible(true);
		dialog.toFront();
		queryField.requestFocusInWindow();
		rebuildMatchesAndSelect(true);
	}

	void findNext() {
		if (dialog == null || !dialog.isVisible()) {
			if (lastQuery == null || lastQuery.isEmpty()) {
				showFindPrompt();
				return;
			}
			rebuildMatchesFromQuery(lastQuery);
		} else {
			syncQueryFromField();
			rebuildMatchesFromQuery(lastQuery);
		}
		if (matchStarts.isEmpty()) {
			Toolkit.getDefaultToolkit().beep();
			updateOccurrenceLabel();
			return;
		}
		if (currentIndex < 0) {
			currentIndex = 0;
		} else {
			currentIndex = (currentIndex + 1) % matchStarts.size();
		}
		selectCurrentMatch();
	}

	void findPrevious() {
		if (dialog == null || !dialog.isVisible()) {
			if (lastQuery == null || lastQuery.isEmpty()) {
				showFindPrompt();
				return;
			}
			rebuildMatchesFromQuery(lastQuery);
		} else {
			syncQueryFromField();
			rebuildMatchesFromQuery(lastQuery);
		}
		if (matchStarts.isEmpty()) {
			Toolkit.getDefaultToolkit().beep();
			updateOccurrenceLabel();
			return;
		}
		if (currentIndex < 0) {
			currentIndex = matchStarts.size() - 1;
		} else {
			currentIndex = (currentIndex - 1 + matchStarts.size()) % matchStarts.size();
		}
		selectCurrentMatch();
	}

	private void ensureDialog() {
		if (dialog != null) {
			return;
		}
		Window owner = SwingUtilities.getWindowAncestor(text);
		dialog = new JDialog(owner instanceof Frame ? (Frame) owner : null, "Find", false);
		dialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);

		queryField = new JTextField(24);
		// Skip TextFindSupport.install so Find-in-Find cannot recurse.
		queryField.putClientProperty(CLIENT_PROPERTY, Boolean.FALSE);
		Utils.installCrossPlatformEditBindings(queryField);
		queryField.setToolTipText("Find text (Enter = Next, Shift+Enter = Previous)");

		occurrenceLabel = new JLabel("0 / 0");
		occurrenceLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 4));

		prevBtn = new JButton("◀ Previous");
		prevBtn.setToolTipText("Find Previous (Shift+Enter / Shift+F3)");
		prevBtn.addActionListener(e -> findPrevious());

		nextBtn = new JButton("Next ▶");
		nextBtn.setToolTipText("Find Next (Enter / F3)");
		nextBtn.addActionListener(e -> findNext());

		JButton closeBtn = new JButton("Close");
		closeBtn.setToolTipText("Close (Esc)");
		closeBtn.addActionListener(e -> dialog.setVisible(false));

		JPanel fieldRow = new JPanel(new BorderLayout(6, 0));
		fieldRow.add(new JLabel("Find:"), BorderLayout.WEST);
		fieldRow.add(queryField, BorderLayout.CENTER);
		fieldRow.add(occurrenceLabel, BorderLayout.EAST);

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
		buttons.add(prevBtn);
		buttons.add(nextBtn);
		buttons.add(closeBtn);

		JPanel content = new JPanel(new BorderLayout(8, 8));
		content.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
		content.add(fieldRow, BorderLayout.CENTER);
		content.add(buttons, BorderLayout.SOUTH);
		dialog.setContentPane(content);
		dialog.pack();
		dialog.setMinimumSize(dialog.getSize());
		dialog.setLocationRelativeTo(owner);

		queryField.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				rebuildMatchesAndSelect(false);
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				rebuildMatchesAndSelect(false);
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				rebuildMatchesAndSelect(false);
			}
		});

		javax.swing.InputMap im = queryField.getInputMap(JComponent.WHEN_FOCUSED);
		javax.swing.ActionMap am = queryField.getActionMap();
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "findNext");
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "findPrev");
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), "findNext");
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK), "findPrev");
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "findClose");
		am.put("findNext", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				findNext();
			}
		});
		am.put("findPrev", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				findPrevious();
			}
		});
		am.put("findClose", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				dialog.setVisible(false);
			}
		});

		dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
				KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "findClose");
		dialog.getRootPane().getActionMap().put("findClose", new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				dialog.setVisible(false);
			}
		});

		dialog.addWindowListener(new WindowAdapter() {
			@Override
			public void windowActivated(WindowEvent e) {
				queryField.requestFocusInWindow();
			}
		});
	}

	private void syncQueryFromField() {
		if (queryField != null) {
			lastQuery = queryField.getText();
			if (lastQuery == null) {
				lastQuery = "";
			}
		}
	}

	private void rebuildMatchesAndSelect(boolean preferFirstAfterCaret) {
		syncQueryFromField();
		rebuildMatchesFromQuery(lastQuery);
		if (matchStarts.isEmpty()) {
			currentIndex = -1;
			updateOccurrenceLabel();
			return;
		}
		int caret = text.getSelectionEnd();
		int best = 0;
		if (preferFirstAfterCaret) {
			for (int i = 0; i < matchStarts.size(); i++) {
				if (matchStarts.get(i).intValue() >= caret) {
					best = i;
					break;
				}
			}
		} else if (currentIndex >= 0 && currentIndex < matchStarts.size()) {
			best = currentIndex;
		} else {
			for (int i = 0; i < matchStarts.size(); i++) {
				if (matchStarts.get(i).intValue() >= caret) {
					best = i;
					break;
				}
			}
		}
		currentIndex = best;
		selectCurrentMatch();
	}

	private void rebuildMatchesFromQuery(String query) {
		matchStarts.clear();
		String content = text.getText();
		if (content == null || query == null || query.isEmpty()) {
			currentIndex = -1;
			return;
		}
		String hay = content.toLowerCase(Locale.ROOT);
		String needle = query.toLowerCase(Locale.ROOT);
		int from = 0;
		while (from <= hay.length() - needle.length()) {
			int at = hay.indexOf(needle, from);
			if (at < 0) {
				break;
			}
			matchStarts.add(Integer.valueOf(at));
			from = at + Math.max(1, needle.length());
		}
		if (currentIndex >= matchStarts.size()) {
			currentIndex = matchStarts.isEmpty() ? -1 : 0;
		}
	}

	private void selectCurrentMatch() {
		if (currentIndex < 0 || currentIndex >= matchStarts.size()) {
			updateOccurrenceLabel();
			return;
		}
		int start = matchStarts.get(currentIndex).intValue();
		int end = start + lastQuery.length();
		text.requestFocusInWindow();
		text.select(start, end);
		// Keep Find dialog usable — return focus to query after a tick if dialog is open.
		if (dialog != null && dialog.isVisible() && queryField != null) {
			SwingUtilities.invokeLater(() -> {
				if (dialog.isVisible()) {
					queryField.requestFocusInWindow();
				}
			});
		}
		updateOccurrenceLabel();
	}

	private void updateOccurrenceLabel() {
		if (occurrenceLabel == null) {
			return;
		}
		int total = matchStarts.size();
		int shown = total == 0 || currentIndex < 0 ? 0 : currentIndex + 1;
		occurrenceLabel.setText(shown + " / " + total);
		boolean has = total > 0;
		if (prevBtn != null) {
			prevBtn.setEnabled(has);
		}
		if (nextBtn != null) {
			nextBtn.setEnabled(has);
		}
	}
}
