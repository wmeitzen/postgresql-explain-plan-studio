package com.williammeitzen.peps.gui;

import javax.swing.Box;
import javax.swing.BoxLayout;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.gui.FormPanel;
import com.williammeitzen.peps.gui.PlanGraphPanel;

import java.awt.Dimension;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.GridBagConstraints;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import java.net.URL;
//import java.awt.FlowLayout;
//import java.awt.Font;
import java.awt.GridLayout;
//import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
//import java.text.SimpleDateFormat;
//import java.util.Date;
//import java.util.prefs.Preferences;

import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
//import javax.swing.JCheckBoxMenuItem;
import javax.swing.JDialog;
//import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
//import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
//import javax.swing.JTextArea;
//import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.json.simple.JsonObject;

//import com.github.cliftonlabs.json_simple.JsonException;
//import com.github.cliftonlabs.json_simple.JsonArray;
//import com.github.cliftonlabs.json_simple.JsonObject;
//import com.github.cliftonlabs.json_simple.JsonKey;

public class MainFrame extends JFrame {
	
	private static final long serialVersionUID = 1L;
	
	private static final String APPLICATION_VERSION = "1.5.0";
	private FormPanel formPanel;
	//private JFileChooser fileChooser;
	//private PrefsDialog prefsDialog;
	//private Preferences prefs;
	private DockingLayout dockingLayout;
	private JMenu fileMenuForAlt;
	private JMenu viewMenuForAlt;
	private JMenu plansMenuForAlt;
	private JMenu toolsMenuForAlt;
	private JMenu helpMenuForAlt;
	
	public MainFrame() {
		super("PostgreSQL Explain Plan Studio");

		boolean bolShowProperties = false;

		if (bolShowProperties == true) { System.out.println("MainFrame(): Database.init()"); }
		Database.init();
		PlanGraphPanel.loadPreferredZoomFromConfig();
		PlanGraphPanel.loadPreferredDiagramOptionsFromConfig();
		OperatorDetailsPanel.loadPreferencesFromConfig();
		UiTheme.apply(UiTheme.loadSavedScheme());
		installApplicationIcons();

		setLayout(new BorderLayout());

		javax.swing.JPanel documentsHost = new javax.swing.JPanel(new java.awt.CardLayout());
		javax.swing.JPanel documentsWorkspace = new javax.swing.JPanel(new java.awt.BorderLayout());
		// Per-diagram toolbars: FormPanel.createPlanDiagramTab creates one
		// PlanDiagramToolbar per Plan Diagram tab (independent zoom / line
		// thickness / percentage-by / Find state per diagram).
		formPanel = new FormPanel(null, null, documentsHost, documentsWorkspace);
		DocumentsEmptyPanel emptyDocuments = new DocumentsEmptyPanel(formPanel);
		documentsHost.add(documentsWorkspace, FormPanel.DOCUMENTS_CARD_TABS);
		documentsHost.add(emptyDocuments, FormPanel.DOCUMENTS_CARD_EMPTY);
		formPanel.setDocumentsEmptyPanel(emptyDocuments);
		formPanel.refreshDocumentsEmptyState();
		dockingLayout = new DockingLayout(this, formPanel, documentsHost);
		formPanel.setDocumentsTitleListener(subtitle -> {
			dockingLayout.setDocumentsTitle(subtitle);
			String base = "PostgreSQL Explain Plan Studio";
			if (subtitle != null && !subtitle.isBlank()) {
				setTitle(base + " \u2014 " + subtitle);
			} else {
				setTitle(base);
			}
		});
		formPanel.refreshDocumentsTitleFromSelection();

		setJMenuBar(createMenuBar()); // can't call set JMenuBar for historical / compatibility reasons
		UiTheme.styleMenuBar(getJMenuBar());
		installMenuAltShortcuts();
		
		addWindowListener(new WindowAdapter() {
 			public void windowClosing(WindowEvent e) {
 				// Write application dimensions to config, then exit the JVM.
 				// dispose() alone often leaves AWT / Docking Frames threads alive on macOS
 				// (Dock icon sticks; shell never returns to the prompt after java -jar).
 				Dimension dimApplicationSize = getSize();
 				Integer intWidth = dimApplicationSize.width;
 				Integer intHeight = dimApplicationSize.height;
 				Database.dml("update config set application_width = " + intWidth + ", application_height = " + intHeight);
 				if (formPanel != null) {
 					formPanel.saveSelectedPlanForExit();
 					formPanel.saveDiagramDockingLayoutForExit();
 				}
 				if (dockingLayout != null) {
 					dockingLayout.saveLayout();
 				}
 				HollowGuideArrowOverlay.dismiss();
 				dispose();
 				System.exit(0);
			}
		});

		// Per-diagram toolbars: each Plan Diagram tab owns an independent strip.
		// Wiring lives in PlanDiagramToolbar.createFor(graphPanel) and
		// FormPanel.createPlanDiagramTab; MainFrame no longer installs listeners.

		// Toolbar lives inside the Plan Diagram tab content (see FormPanel.createPlanDiagramTab)
		add(dockingLayout.getContentArea(), BorderLayout.CENTER);
		
		// Leave room for Plans + Documents shell mins + docking divider travel.
		setMinimumSize(new Dimension(640, 400));

		// get application dimensions from config table
		JsonObject jsnRow;
		String strSQL;
		strSQL = "select application_width, application_height from config;";
		jsnRow = Database.row(strSQL);
		setSize(jsnRow.getInteger("application_width"), jsnRow.getInteger("application_height")); // UNCOMMENT THIS

		setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
		setVisible(true);
		// FlatLaf installs the title pane only on displayable frames; apply() ran earlier.
		UiTheme.syncNativeWindowDecorations();
	}

	/** Open a top-level menu with Alt+mnemonic even when LAF only underlines the letter. */
	private void installMenuAltShortcuts() {
		bindAltMenuOpen(fileMenuForAlt, KeyEvent.VK_F);
		bindAltMenuOpen(viewMenuForAlt, KeyEvent.VK_V);
		bindAltMenuOpen(plansMenuForAlt, KeyEvent.VK_P);
		bindAltMenuOpen(toolsMenuForAlt, KeyEvent.VK_T);
		bindAltMenuOpen(helpMenuForAlt, KeyEvent.VK_H);
	}

	private void bindAltMenuOpen(JMenu menu, int keyCode) {
		JRootPane root = getRootPane();
		if (root == null || menu == null) {
			return;
		}
		String actionKey = "peps.openMenu." + keyCode;
		KeyStroke stroke = KeyStroke.getKeyStroke(keyCode, KeyEvent.ALT_DOWN_MASK);
		root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, actionKey);
		root.getActionMap().put(actionKey, new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent e) {
				menu.doClick();
			}
		});
	}

	private JMenuBar createMenuBar() {
		JMenuBar menuBar = new JMenuBar();
		
		JMenu fileMenu = new JMenu("File");
		//JMenuItem exportDataItem = new JMenuItem("Export Data ...");
		//JMenuItem importDataItem = new JMenuItem("Import Data ...");
		JMenuItem exitItem = new JMenuItem("Exit");
		
		//fileMenu.add(exportDataItem);
		//fileMenu.add(importDataItem);
		fileMenu.addSeparator();
		fileMenu.add(exitItem);
		
		JMenu viewMenu = new JMenu("View");
		ButtonGroup colorSchemeGroup = new ButtonGroup();
		JRadioButtonMenuItem defaultSchemeItem = new JRadioButtonMenuItem(UiTheme.Scheme.DEFAULT.label());
		JRadioButtonMenuItem lightSchemeItem = new JRadioButtonMenuItem(UiTheme.Scheme.LIGHT.label());
		JRadioButtonMenuItem darkSchemeItem = new JRadioButtonMenuItem(UiTheme.Scheme.DARK.label());
		colorSchemeGroup.add(defaultSchemeItem);
		colorSchemeGroup.add(lightSchemeItem);
		colorSchemeGroup.add(darkSchemeItem);
		viewMenu.add(defaultSchemeItem);
		viewMenu.add(lightSchemeItem);
		viewMenu.add(darkSchemeItem);
		if (dockingLayout != null) {
			dockingLayout.installViewMenuItems(viewMenu);
			if (formPanel != null) {
				dockingLayout.setLayoutChangedHook(formPanel::repairDiagramDockingAfterThemeChange);
			}
		}
		if (formPanel != null) {
			formPanel.installDiagramPanelViewMenuItems(viewMenu);
		}
		viewMenu.addSeparator();
		JMenuItem resetPanelsItem = new JMenuItem("Reset Panels");
		resetPanelsItem.setToolTipText("Show all panels and restore the default layout");
		resetPanelsItem.addActionListener(e -> {
			if (dockingLayout != null) {
				dockingLayout.resetToDefaultLayout();
			}
			if (formPanel != null) {
				formPanel.resetPanelsToDefault();
			}
		});
		viewMenu.add(resetPanelsItem);

		UiTheme.Scheme savedScheme = UiTheme.loadSavedScheme();
		switch (savedScheme) {
		case LIGHT:
			lightSchemeItem.setSelected(true);
			break;
		case DARK:
			darkSchemeItem.setSelected(true);
			break;
		case DEFAULT:
		default:
			defaultSchemeItem.setSelected(true);
			break;
		}

		defaultSchemeItem.addActionListener(e -> applyColorScheme(UiTheme.Scheme.DEFAULT));
		lightSchemeItem.addActionListener(e -> applyColorScheme(UiTheme.Scheme.LIGHT));
		darkSchemeItem.addActionListener(e -> applyColorScheme(UiTheme.Scheme.DARK));

		JMenu plansMenu = new JMenu("Plans");
		JMenuItem addPlanItem = new JMenuItem("Add Plan");
		JMenuItem addFolderItem = new JMenuItem("Add Folder");
		JMenuItem duplicatePlansItem = new JMenuItem("Duplicate Plan(s)");
		JMenuItem deletePlansItem = new JMenuItem("Delete Selected");
		JMenuItem comparePlansItem = new JMenuItem("Compare Plans");
		addPlanItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.addNewPlan();
			}
		});
		addFolderItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.addNewFolder();
			}
		});
		duplicatePlansItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.duplicateSelectedPlansAction();
			}
		});
		deletePlansItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.deleteSelectedItemsAction();
			}
		});
		comparePlansItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.compareSelectedPlansAction();
			}
		});
		plansMenu.add(addPlanItem);
		plansMenu.add(addFolderItem);
		plansMenu.addSeparator();
		plansMenu.add(duplicatePlansItem);
		plansMenu.add(deletePlansItem);
		plansMenu.addSeparator();
		plansMenu.add(comparePlansItem);

		JMenu toolsMenu = new JMenu("Tools");
		JMenuItem optionsItem = new JMenuItem("Options...");
		optionsItem.setMnemonic(KeyEvent.VK_O);
		optionsItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_COMMA,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
		optionsItem.addActionListener(e -> {
			if (formPanel != null) {
				formPanel.openOptionsDialog();
			}
		});
		toolsMenu.add(optionsItem);

		JMenu helpMenu = new JMenu("Help");
		JMenuItem helpMenuAboutItem = new JMenuItem("About ...");
		helpMenu.add(helpMenuAboutItem);

		menuBar.add(fileMenu);
		menuBar.add(viewMenu);
		menuBar.add(plansMenu);
		menuBar.add(toolsMenu);
		menuBar.add(helpMenu);

		fileMenu.setMnemonic(KeyEvent.VK_F);
		viewMenu.setMnemonic(KeyEvent.VK_V);
		plansMenu.setMnemonic(KeyEvent.VK_P);
		toolsMenu.setMnemonic(KeyEvent.VK_T);
		helpMenu.setMnemonic(KeyEvent.VK_H);
		exitItem.setMnemonic(KeyEvent.VK_X);

		// Bound after setJMenuBar() so the root pane InputMap is ready (see installMenuAltShortcuts).
		this.fileMenuForAlt = fileMenu;
		this.viewMenuForAlt = viewMenu;
		this.plansMenuForAlt = plansMenu;
		this.toolsMenuForAlt = toolsMenu;
		this.helpMenuForAlt = helpMenu;
		
		exitItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));

		exitItem.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				
					WindowListener[] listeners = getWindowListeners();
					
					for (WindowListener listener: listeners) {
						listener.windowClosing(new WindowEvent(MainFrame.this, 0));
					}
				}
//			}
		});

		class AboutDialog extends JDialog {
			AboutDialog(JFrame owner) {
				super(owner, "PostgreSQL Explain Plan Studio " + applicationVersion(), true);
				setLayout(new BoxLayout(getContentPane(), BoxLayout.Y_AXIS));
				String strDownloadURL = "https://github.com/wmeitzen/postgresql-explain-plan-studio/";
				String strSupportURL = "https://github.com/wmeitzen/postgresql-explain-plan-studio/issues/";

				Box b = Box.createVerticalBox();
				b.add(Box.createGlue());
				b.add(new JLabel("Java source code and product"));
				b.add(new JLabel("By William Meitzen"));
				// Soft sky on Dark; stronger blue on Light/Default for contrast.
				Color linkColor = UiTheme.isDark()
						? new Color(0x93, 0xC5, 0xFD)
						: new Color(0x25, 0x63, 0xEB);
				JLabel downloadLink = new JLabel("At " + strDownloadURL);
				downloadLink.setForeground(linkColor);
				downloadLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				b.add(downloadLink);
				JLabel supportLink = new JLabel("Support: " + strSupportURL);
				supportLink.setForeground(linkColor);
				supportLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				b.add(supportLink);
				b.add(new JLabel("Application version: " + applicationVersion()));
				b.add(new JLabel("SQLite database schema version: " + Database.dbSchemaVersionNumber()));
				b.add(Box.createGlue());
				getContentPane().add(b, "Center");

				downloadLink.addMouseListener(new MouseAdapter() {
					@Override
					public void mouseClicked(MouseEvent e) {
						try {
							Desktop.getDesktop().browse(new URI(strDownloadURL));
						} catch (IOException | URISyntaxException e1) {
							e1.printStackTrace();
						}
					}
				});

				supportLink.addMouseListener(new MouseAdapter() {
					@Override
					public void mouseClicked(MouseEvent e) {
						try {
							Desktop.getDesktop().browse(new URI(strSupportURL));
						} catch (IOException | URISyntaxException e1) {
							e1.printStackTrace();
						}
					}
				});

				JPanel p2 = new JPanel();
				JButton ok = new JButton("Ok");
				p2.add(ok);
				getContentPane().add(p2, "South");

				ok.addActionListener(new ActionListener() {
					public void actionPerformed(ActionEvent evt) {
						setVisible(false);
						dispose();
					}
				});
				setSize(500, 200);
				setLocationRelativeTo(owner);
				Utils.centerDialogOnAppIfOutside(this, owner);
			}
		}

		helpMenuAboutItem.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent event) {
				AboutDialog aboutDialog = new AboutDialog(MainFrame.this);
				aboutDialog.setVisible(true);
			}
		});

		return menuBar;
	}
	
	private void applyColorScheme(UiTheme.Scheme scheme) {
		// Defer past View-menu popup teardown — LAF swaps mid-popup can leave Plan Source /
		// documents half-themed until the next switch (Default→Dark is the usual miss).
		SwingUtilities.invokeLater(() -> {
			UiTheme.applyAndRefresh(scheme, MainFrame.this);
			// Linux/VMware: updateComponentTreeUI can desync Docking Frames visibility vs View menu.
			if (formPanel != null) {
				formPanel.repairDiagramDockingAfterThemeChange();
				formPanel.refreshDocumentsEmptyState();
			}
			UiTheme.styleMenuBar(getJMenuBar());
		});
	}

	/** Window / taskbar icon — plan-diagram mark from {@code /images/app-icon.png}. */
	private void installApplicationIcons() {
		URL url = getClass().getResource("/images/app-icon.png");
		if (url == null) {
			return;
		}
		try {
			Image base = ImageIO.read(url);
			if (base == null) {
				return;
			}
			List<Image> icons = new ArrayList<>();
			for (int size : new int[] { 16, 32, 48, 64, 128, 256 }) {
				icons.add(base.getScaledInstance(size, size, Image.SCALE_SMOOTH));
			}
			setIconImages(icons);
		} catch (IOException ignored) {
			// keep default window icon
		}
	}

	public String applicationVersion() {
		return APPLICATION_VERSION;
	}
	
}
