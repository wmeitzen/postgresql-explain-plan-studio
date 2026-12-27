package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.ItemEvent;
import java.util.function.BiConsumer;

import com.formdev.flatlaf.FlatClientProperties;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JLayeredPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.ExplainTextPlanConverter;
import com.williammeitzen.peps.model.ExplainTextPlanConverter.ExplainTextPlanConvertException;
import com.williammeitzen.peps.model.PlanAnonymizer;
import com.williammeitzen.peps.model.PlanConnectionSettings;
import com.williammeitzen.peps.model.PlanFormat;

public class PlanSourcePanel extends JPanel {

	/** Stable action id (not the visible button caption). */
	public static final String SHOW_JSON_PLAN_DIAGRAM = "SHOW_PLAN_DIAGRAM";
	/** Stable action id (not the visible button caption). */
	public static final String EXECUTE_AND_SHOW_PLAN_DIAGRAM = "EXECUTE_AND_SHOW_PLAN_DIAGRAM";
	public static final String AUTH_USERNAME_PASSWORD = "Username/password";
	public static final String AUTH_TRUST = "Trust / empty password";
	/** Values stored in explain_plans.auth_type */
	public static final String AUTH_TYPE_PASSWORD = "password";
	public static final String AUTH_TYPE_TRUST = "trust";

	/** Plan Source UI: plan name + pasted plan only (no connection / EXPLAIN). */
	public static final String SOURCE_MODE_PASTE = "paste";
	/** Plan Source UI: full connection + EXPLAIN fields. */
	public static final String SOURCE_MODE_CONNECT = "connect";
	
	//private JButton okBtn;
	private FormListener formListener;
	//private ButtonGroup planSourceRadioGroup;
	//private JRadioButton planSourceFromQueryRadio;
	//private JRadioButton planSourceFromJSONRadio;
	private JTextArea jsonPlanTextArea;
	private JScrollPane jsonPlanTextAreaScrollPane;
	private Timer planFormatChromeTimer;
	//private JRadioButton planSourceFromPEGRadio;
	private int idExplainPlan;
	private JButton showPlanGraphButton;
	private JPanel showPlanGraphButtonRow;
	private PulsingArrowCue showDiagramCue;
	/** Set by Get Started samples; applied when this panel is (re)shown in Documents. */
	private boolean diagramCuePending;
	private JLabel planFolderLabel;
	private JComboBox<FormPanel.FolderChoice> planFolderCombo;
	private JButton planFolderSaveBtn;
	private Integer savedPlanFolderId;
	private boolean syncingPlanFolderCombo;
	private JLabel planSourceFromQueryPlanNameLabel;
	private JTextField planSourceFromQueryPlanNameField;
	private JLabel planSourceFromQueryServerLabel;
	private JTextField planSourceFromQueryServerField;
	private JLabel planSourceFromQueryPortLabel;
	private JTextField planSourceFromQueryPortField;
	private JLabel planSourceFromQueryDatabaseLabel;
	private JTextField planSourceFromQueryDatabaseField;
	private JLabel planSourceFromQueryUserLabel;
	private JTextField planSourceFromQueryUserField;

	private JLabel planSourceFromQueryPasswordLabel;
	private JTextField planSourceFromQueryPasswordField;
	private JCheckBox planSourceFromQueryRememberPasswordCheckbox;

	/** True after Execute then Anonymize until the next plain Execute. */
	private boolean anonymizeResults;
	private JCheckBox anonymizeAliasesCheckbox;
	private JLabel anonymizeStatusLabel;
	private JPanel anonymizeRow;
	private JLabel preCommandAnonymizeBadge;
	private JLabel postCommandAnonymizeBadge;
	private JLabel sqlAnonymizeBadge;
	private JLabel planAnonymizeBadge;
	private JComponent preCommandFieldHost;
	private JComponent postCommandFieldHost;
	private JComponent sqlFieldHost;
	private JComponent planFieldHost;
	/** True while swapping field text for anonymize view (skip dirty/original capture). */
	private boolean syncingAnonymizeView;
	/** Originals always persisted; UI may show scrubbed JIT text when anonymize is on. */
	private String originalPreCommand = "";
	private String originalPostCommand = "";
	private String originalSqlCommand = "";
	private String originalPlanText = "";
	private PlanAnonymizer.Result cachedAnonymizeResult;
	private Runnable anonymizeModeListener;

	private JLabel connectByLabel;
	private JRadioButton connectByHostRadio;
	private JRadioButton connectByUrlRadio;
	private JLabel jdbcUrlLabel;
	private JTextField jdbcUrlField;
	private JLabel authTypeLabel;
	private JComboBox<String> authTypeCombo;
	private boolean syncingConnectionFields = false;

	private JLabel planSourceFromQueryPreCommandLabel;
	private JLabel planSourceFromQueryPostCommandLabel;
	private JTextField planSourceFromQueryPreCommandField;
	private JTextArea planSourceFromQuerySQLTextArea;
	private JTextField planSourceFromQueryPostCommandField;
	private JLabel planSourceFromQuerySQLLabel;
	private JLabel jsonPlanLabel;
	private JScrollPane planSourceFromQuerySQLTextAreaScrollPane;
	private JButton planSourceFromQueryButton;
	private JButton executeAnonymousButton;
	private JButton showThenAnonymizeButton;
	private JTabbedPane editorTabs;
	private TranslateAnonymizedPanel translatePanel;
	/** Shown after Execute then Anonymize or Show then Anonymize, including after Cancel Query. */
	private boolean translateTabVisible;
	/** True when the results area is showing a pasted plan rather than Execute batches. */
	private boolean showingPastedPlan;
	private JButton cancelQueryButton;
	private BatchResultsHost batchResultsHost;
	private JSplitPane workspaceSplit;
	/** Last execute outputs keyed by batch index. Updated only when Execute finishes. */
	private final java.util.Map<Integer, BatchExecuteOutcome> lastBatchOutcomes = new java.util.HashMap<>();
	/** Per-batch diagram hosts (EXPLAIN outcomes); not the top-level JSON editor tab. */
	private final java.util.Map<Integer, Component> batchDiagramComponents = new java.util.HashMap<>();
	private final java.util.Map<Integer, PlanGraphPanel> batchGraphPanels = new java.util.HashMap<>();
	/** Temporary plan JSON while a satellite diagram is built. */
	private String diagramPlanTextOverride;
	private static final String EDITOR_TAB_SQL = "SQL";
	private static final String EDITOR_TAB_PLAN = "Explain plan text/JSON";
	private static final String EDITOR_TAB_TRANSLATE = "Translate";
	/** Script that produced {@link #lastBatchOutcomes} (selection or full editor). */
	private String lastExecutedScript;
	private SwingWorker<?, ?> activeExecuteWorker;
	private JLabel sourceModeLabel;
	private JRadioButton sourceModePasteRadio;
	private JRadioButton sourceModeConnectRadio;
	private JLabel sectionHeaderServer;
	private JLabel sectionHeaderAuthentication;
	private JLabel sectionHeaderCommands;
	private JPanel connectByPanel;
	private JPanel passwordRow;
	/** Components shown only in Connect & run EXPLAIN mode. */
	private Component[] connectModeOnlyComponents;
	/** SQL half of the SQL/plan stack; collapsed entirely in Plan text only mode. */
	private JPanel sqlBlock;
	private JSplitPane sqlJsonSplit;
	/** Outer width split (content | spacer) driven by SE corner grips. */
	private JSplitPane widthSplit;
	private String planName;
	private String planSourceButtonClicked;
	private JTabbedPane objCurrentPlanTabs;
	private FormPanel owningFormPanel;
	private boolean planTextIsDirty = false;
	private boolean lineThicknessByIsDirty = true;
	private boolean zoomPercentageIsDirty = true;
	private boolean percentageByIsDirty = true;
	private boolean workerIsDirty = true;
	/** Re-run cartesian layout / pixel bands without rebuilding plan JSON. */
	private boolean planLayoutIsDirty = true;
	/** Normalized JSON last used to build the Plan Diagram; null if never built. */
	private String jsonRenderedInDiagram = null;
	public int intZoomPercentage = 100;

	private static final Color JSON_ERROR_BORDER = new Color(0xC0, 0x28, 0x28);
	private static final Color JSON_ERROR_BORDER_PEAK = new Color(0xFF, 0x45, 0x45);
	private Border jsonPlanDefaultBorder;
	private Timer jsonErrorPulseTimer;
	private boolean jsonPlanShowingError = false;
	private Border userFieldDefaultBorder;
	private Border passwordFieldDefaultBorder;
	private Timer authCredentialPulseTimer;
	private boolean authCredentialShowingError = false;

	private static final Pattern JDBC_URL_PATTERN = Pattern.compile(
			"(?i)^jdbc:postgresql://([^:/]+)(?::(\\d+))?/([^?]*)");

	private final Insets LABEL_INSETS = new Insets(4, 8, 4, 8);
	private final Insets FIELD_INSETS = new Insets(4, 0, 4, 8);
	private final Insets SECTION_INSETS = new Insets(14, 8, 6, 8);

	/** Same wheel step as Plan Diagram / OperatorDetailsPanel scrolling. */
	private static final int WHEEL_UNIT_INCREMENT = 48;

	/** Hybrid widths: connection fields stay compact; SQL/JSON can be wider. */
	private static final int FIELD_WIDTH = 360;
	private static final int HOST_WIDTH = 280;
	private static final int PORT_WIDTH = 72;
	private static final int PASSWORD_WIDTH = 280;
	private static final int COMBO_WIDTH = 220;
	private static final int AREA_WIDTH = 680;
	private static final int AREA_HEIGHT = 150;
	
	public PlanSourcePanel(JTabbedPane objCurrentPlanTabs) {
		this(objCurrentPlanTabs, null);
	}

	public PlanSourcePanel(JTabbedPane objCurrentPlanTabs, FormPanel owningFormPanel) {
		boolean bolShowTiming = false;
		Dimension dim = getPreferredSize();
		dim.width = 300;
		setMinimumSize(dim);
		this.objCurrentPlanTabs = objCurrentPlanTabs;
		this.owningFormPanel = owningFormPanel;
		
		planFolderLabel = new JLabel("Folder:");
		planFolderCombo = new JComboBox<>();
		planFolderSaveBtn = new JButton("Save");
		planFolderSaveBtn.setEnabled(false);
		planFolderSaveBtn.setToolTipText("Move this plan into the selected folder");
		planFolderCombo.addActionListener(e -> updatePlanFolderSaveEnabled());
		planFolderSaveBtn.addActionListener(e -> savePlanFolderSelection());

		planSourceFromQueryPlanNameLabel = new JLabel("Plan name:");
		planSourceFromQueryPlanNameField = new JTextField(24);

		sourceModeLabel = new JLabel("Show:");
		sourceModePasteRadio = new JRadioButton("Plan text only");
		sourceModeConnectRadio = new JRadioButton("Connection info and plan");
		ButtonGroup sourceModeGroup = new ButtonGroup();
		sourceModeGroup.add(sourceModePasteRadio);
		sourceModeGroup.add(sourceModeConnectRadio);
		sourceModePasteRadio.setSelected(true);
		sourceModePasteRadio.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				applySourceModeVisibility(true);
			}
		});
		sourceModeConnectRadio.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				applySourceModeVisibility(true);
			}
		});

		connectByLabel = new JLabel("Connect by:");
		connectByHostRadio = new JRadioButton("Host");
		connectByUrlRadio = new JRadioButton("URL");
		ButtonGroup connectByGroup = new ButtonGroup();
		connectByGroup.add(connectByHostRadio);
		connectByGroup.add(connectByUrlRadio);
		connectByHostRadio.setSelected(true);

		jdbcUrlLabel = new JLabel("URL:");
		jdbcUrlField = new JTextField(36);
		jdbcUrlField.setEnabled(false);

		planSourceFromQueryServerLabel = new JLabel("Host:");
		planSourceFromQueryServerField = new JTextField(24);
		planSourceFromQueryPortLabel = new JLabel("Port:");
		planSourceFromQueryPortField = new JTextField(7);
		planSourceFromQueryPortField.setText("5432");
		planSourceFromQueryDatabaseLabel = new JLabel("Database:");
		planSourceFromQueryDatabaseField = new JTextField(18);

		authTypeLabel = new JLabel("Authentication:");
		authTypeCombo = new JComboBox<>(new String[] { AUTH_USERNAME_PASSWORD, AUTH_TRUST });
		authTypeCombo.setSelectedItem(AUTH_USERNAME_PASSWORD);
		authTypeCombo.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				updateAuthenticationMode();
			}
		});

		planSourceFromQueryUserLabel = new JLabel("Username:");
		planSourceFromQueryUserField = new JTextField(18);
		userFieldDefaultBorder = planSourceFromQueryUserField.getBorder();

		planSourceFromQueryPasswordLabel = new JLabel("Password:");
		planSourceFromQueryPasswordField = new JPasswordField(18);
		passwordFieldDefaultBorder = planSourceFromQueryPasswordField.getBorder();
		planSourceFromQueryRememberPasswordCheckbox = new JCheckBox("Save password");

		DocumentListener clearAuthCredentialErrorListener = new DocumentListener() {
			public void insertUpdate(DocumentEvent e) {
				clearAuthCredentialErrorStyle();
			}

			public void removeUpdate(DocumentEvent e) {
				clearAuthCredentialErrorStyle();
			}

			public void changedUpdate(DocumentEvent e) {
				clearAuthCredentialErrorStyle();
			}
		};
		planSourceFromQueryUserField.getDocument().addDocumentListener(clearAuthCredentialErrorListener);
		planSourceFromQueryPasswordField.getDocument().addDocumentListener(clearAuthCredentialErrorListener);

		anonymizeAliasesCheckbox = new JCheckBox("Anonymize aliases");
		anonymizeAliasesCheckbox.setSelected(true);
		anonymizeStatusLabel = new JLabel("");
		anonymizeStatusLabel.setFont(anonymizeStatusLabel.getFont().deriveFont(Font.ITALIC));
		preCommandAnonymizeBadge = createAnonymizeBadge();
		postCommandAnonymizeBadge = createAnonymizeBadge();
		sqlAnonymizeBadge = createAnonymizeBadge();
		planAnonymizeBadge = createAnonymizeBadge();
		anonymizeAliasesCheckbox.addItemListener(e -> {
			if (syncingAnonymizeView || !anonymizeResults) {
				return;
			}
			cachedAnonymizeResult = null;
			applyAnonymizeView(true);
			persistAnonymizeFlags();
			if (showingPastedPlan) {
				showPastedPlanDiagram(true);
			} else {
				rebuildDiagramForDisplayMode();
				refreshBatchResultsFromEditor(true);
			}
			notifyAnonymizeModeListener();
		});

		planSourceFromQueryPreCommandLabel = new JLabel("Before EXPLAIN:");
		planSourceFromQueryPreCommandField = new JTextField(36);
		planSourceFromQueryPostCommandLabel = new JLabel("After EXPLAIN:");
		planSourceFromQueryPostCommandField = new JTextField(36);
		
		planSourceFromQuerySQLLabel = new JLabel("SQL");
		planSourceFromQuerySQLTextArea = new JTextArea(8, 40);
		planSourceFromQuerySQLTextArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		planSourceFromQuerySQLTextArea.setLineWrap(true);
		planSourceFromQuerySQLTextArea.setWrapStyleWord(true);
		planSourceFromQuerySQLTextArea.setText("\nexplain (analyze, buffers, format json, verbose)\n\nselect \n");
		originalSqlCommand = planSourceFromQuerySQLTextArea.getText();
		Utils.installCrossPlatformEditBindings(planSourceFromQuerySQLTextArea);
		planSourceFromQuerySQLTextAreaScrollPane = new JScrollPane(planSourceFromQuerySQLTextArea);
		planSourceFromQuerySQLTextAreaScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

		jsonPlanLabel = new JLabel("Text plan or JSON plan:");
		jsonPlanTextArea = new JTextArea(8, 40);
		jsonPlanTextArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		jsonPlanTextArea.setLineWrap(true);
		jsonPlanTextArea.setWrapStyleWord(true);
		Utils.installCrossPlatformEditBindings(jsonPlanTextArea);
		jsonPlanTextAreaScrollPane = new JScrollPane(jsonPlanTextArea);
		jsonPlanTextAreaScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		jsonPlanDefaultBorder = jsonPlanTextAreaScrollPane.getBorder();

		DocumentListener hostFieldsListener = new DocumentListener() {
			public void insertUpdate(DocumentEvent e) { syncJdbcUrlFromHostFields(); }
			public void removeUpdate(DocumentEvent e) { syncJdbcUrlFromHostFields(); }
			public void changedUpdate(DocumentEvent e) { syncJdbcUrlFromHostFields(); }
		};
		planSourceFromQueryServerField.getDocument().addDocumentListener(hostFieldsListener);
		planSourceFromQueryPortField.getDocument().addDocumentListener(hostFieldsListener);
		planSourceFromQueryDatabaseField.getDocument().addDocumentListener(hostFieldsListener);
		jdbcUrlField.getDocument().addDocumentListener(new DocumentListener() {
			public void insertUpdate(DocumentEvent e) { syncHostFieldsFromJdbcUrl(); }
			public void removeUpdate(DocumentEvent e) { syncHostFieldsFromJdbcUrl(); }
			public void changedUpdate(DocumentEvent e) { syncHostFieldsFromJdbcUrl(); }
		});
		connectByHostRadio.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				updateConnectByMode();
			}
		});
		connectByUrlRadio.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				updateConnectByMode();
			}
		});
		syncJdbcUrlFromHostFields();
		updateConnectByMode();
		
		DocumentListener jsonPlanTextAreaDocumentListener = new DocumentListener() {

			public void insertUpdate(DocumentEvent e) {
				onOriginalPlanFieldEdited();
			}

			public void removeUpdate(DocumentEvent e) {
				onOriginalPlanFieldEdited();
			}

			public void changedUpdate(DocumentEvent e) {
				onOriginalPlanFieldEdited();
			}

		};
		
		// changing the plan name triggers a db update
		// and plan list update
		planSourceFromQueryPlanNameField.addFocusListener(new FocusAdapter() {
			String strOldPlanName;
			int oldPlanNameIndex;
			Integer oldPlanId;
			
			public void focusGained(FocusEvent e) {
				strOldPlanName = getPlanSourceFromQueryPlanNameField();
				FormPanel formPanel = findFormPanel();
				oldPlanNameIndex = formPanel != null ? formPanel.getSelectedIndex() : -1;
				// this panel's plan (same id as its PlanGraphPanel.getIdExplainPlan()); fall back to the selected plan
				oldPlanId = formPanel != null ? formPanel.findPlanIdForSource(PlanSourcePanel.this) : null;
				if (oldPlanId == null && formPanel != null) {
					oldPlanId = formPanel.getSelectedPlanId();
				}
			}
			
			public void focusLost(FocusEvent e) {
				String strFieldTextEntered;
				String strNewPlanName;
				String strSQL;
				boolean bolShowProperties = false;
				boolean bolShowSQL = false;
				
				if (bolShowProperties == true) { System.out.println("PlanSourcePanel.java / planSourceFromQueryPlanNameField.addFocusListener"); }
				if (bolShowProperties == true) { System.out.println("PlanSourcePanel.java / planSourceFromQueryPlanNameField.getText(): " + planSourceFromQueryPlanNameField.getText()); }
				//strOldPlanName = e.
				if (bolShowProperties == true) { System.out.println("PlanSourcePanel.java / strOldPlanName: " + strOldPlanName); }
				strFieldTextEntered = planSourceFromQueryPlanNameField.getText();

				// exit if plan name wasn't changed
				if (strOldPlanName == null || strOldPlanName.equals(strFieldTextEntered)) {
					return;
				}
				
				// make sure the new plan name isn't empty
				if (strFieldTextEntered == null || strFieldTextEntered.equals("")) {
					strFieldTextEntered = strOldPlanName;
				}
				
				// set the new name unless there's a name collision
				strNewPlanName = strFieldTextEntered;
				
				// plan names are unique within a folder only: find this plan's folder
				Integer renamePlanId = oldPlanId;
				Object planFolderIdValue = null;
				if (renamePlanId != null) {
					org.json.simple.JsonObject folderRow = Database.row("select folder_id from explain_plans where id_explain_plan = " + renamePlanId.intValue());
					planFolderIdValue = folderRow == null ? null : folderRow.get("folder_id");
				}
				String strFolderScopeSQL = "ifnull(folder_id, -1) = "
						+ (planFolderIdValue instanceof Number ? String.valueOf(((Number) planFolderIdValue).intValue()) : "-1");

				// see if the preferred name collides with an existing name in the same folder
				strSQL = "select count(*) as plan_name_exists from explain_plans where plan_name = '" + strFieldTextEntered.replace("'",  "''") + "'\n"
						+ "and " + strFolderScopeSQL;
				if (renamePlanId != null) {
					strSQL += "\nand id_explain_plan <> " + renamePlanId.intValue();
				}
				if (bolShowSQL == true) { System.out.println(strSQL); }
				//String strNewPlanName = Database.row(strSQL).getString("plan_name_exists");
				boolean bolPlanNameExists = (Database.row(strSQL).getInteger("plan_name_exists") > 0);
				
				if (bolPlanNameExists == true) {
					// "Name (N)" — same numbering used by Duplicate
					strSQL = "select plan_name from explain_plans where " + strFolderScopeSQL;
					if (renamePlanId != null) {
						strSQL += " and id_explain_plan <> " + renamePlanId.intValue();
					}
					if (bolShowSQL == true) { System.out.println(strSQL); }
					java.util.List<String> existingNames = new java.util.ArrayList<>();
					org.json.simple.JsonArray nameRows = Database.rows(strSQL);
					if (nameRows != null) {
						for (int i = 0; i < nameRows.size(); i++) {
							Object value = ((org.json.simple.JsonObject) nameRows.get(i)).get("plan_name");
							if (value != null) {
								existingNames.add(String.valueOf(value));
							}
						}
					}
					strNewPlanName = FormPanel.nextCopyName(strFieldTextEntered, existingNames);
				}
				
				//strPlanName = strPlanName.replace("'",  "''");
				//strNewPlanName = strNewPlanName.replace("'",  "''");
				
				strSQL = "update explain_plans set\n"
					+ "plan_name = '" + strNewPlanName.replace("'",  "''") + "'\n";
				if (renamePlanId != null) {
					strSQL += "where id_explain_plan = " + renamePlanId.intValue();
				} else {
					strSQL += "where plan_name = '" + strOldPlanName.replace("'",  "''") + "' and " + strFolderScopeSQL;
				}
				if (bolShowSQL == true) { System.out.println(strSQL); }
				Database.dml(strSQL);
				
				setPlanSourceFromQueryPlanNameField(strNewPlanName);
				planSourceFromQueryPlanNameField.setText(strNewPlanName);
				// call FormPanel.setSelectedPlanName(strNewPlanName);
				FormPanel formPanel = findFormPanel();
				if (formPanel != null) {
					if (renamePlanId != null) {
						// update tree node + plansMapper entry for this plan id
						formPanel.applyPlanRename(renamePlanId.intValue(), strNewPlanName);
					} else {
						formPanel.updatePlanMapper(strOldPlanName, strNewPlanName);
						formPanel.setSelectedPlanName(oldPlanNameIndex, strNewPlanName);
					}
				}
				FormPanel renameForm = findFormPanel();
				if (renameForm != null) {
					objCurrentPlanTabs.setTitleAt(0,
							renameForm.getPlanSourceTabName(strNewPlanName, PlanSourcePanel.this));
					int diagramIdx = renameForm.getPlanDiagramTabIndex();
					if (diagramIdx >= 0) {
						objCurrentPlanTabs.setTitleAt(diagramIdx,
								renameForm.getPlanDiagramTabName(strNewPlanName, PlanSourcePanel.this));
					}
				}
			}
		});

		//jsonPlanTextArea.addComponentListener(jsonPlanTextAreaListener);
		jsonPlanTextArea.getDocument().addDocumentListener(jsonPlanTextAreaDocumentListener);

		showPlanGraphButton = new JButton("Show Plan Diagram");
		showPlanGraphButton.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				clearShowDiagramCue();
				showPastedPlanDiagram(false);
			}
		});
		showThenAnonymizeButton = new JButton("Show then Anonymize");
		showThenAnonymizeButton.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				showPastedPlanDiagram(true);
			}
		});
		showDiagramCue = new PulsingArrowCue();
		showPlanGraphButtonRow = new JPanel(new BorderLayout(12, 0));
		showPlanGraphButtonRow.setOpaque(false);
		JPanel showBtnWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		showBtnWrap.setOpaque(false);
		showBtnWrap.add(showPlanGraphButton);
		showPlanGraphButtonRow.add(showBtnWrap, BorderLayout.WEST);
		showPlanGraphButtonRow.add(showDiagramCue, BorderLayout.CENTER);

		DocumentListener planSourceFromQueryDocumentListener = new DocumentListener() {

			public void insertUpdate(DocumentEvent e) {
				onOriginalCommandFieldsEdited();
			}

			public void removeUpdate(DocumentEvent e) {
				onOriginalCommandFieldsEdited();
			}

			public void changedUpdate(DocumentEvent e) {
				onOriginalCommandFieldsEdited();
			}

		};
		planSourceFromQueryPreCommandField.getDocument().addDocumentListener(planSourceFromQueryDocumentListener);
		planSourceFromQueryPostCommandField.getDocument().addDocumentListener(planSourceFromQueryDocumentListener);
		planSourceFromQuerySQLTextArea.getDocument().addDocumentListener(planSourceFromQueryDocumentListener);

		planSourceFromQueryButton = new JButton("Execute");
		planSourceFromQueryButton.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				startExecute(false);
			}
		});
		executeAnonymousButton = new JButton("Execute then Anonymize");
		executeAnonymousButton.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				startExecute(true);
			}
		});
		batchResultsHost = new BatchResultsHost();

		cancelQueryButton = new JButton("Cancel Query");
		cancelQueryButton.setEnabled(false);
		// The exec row can squeeze this button narrow enough that the LAF paints
		// an ellipsis ("Cancel Que..."). Lock a slightly wider size so the full
		// label always fits.
		Dimension cancelQueryButtonSize = cancelQueryButton.getPreferredSize();
		cancelQueryButtonSize.width += 24;
		cancelQueryButton.setMinimumSize(cancelQueryButtonSize);
		cancelQueryButton.setPreferredSize(cancelQueryButtonSize);
		cancelQueryButton.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				cancelQueryButton.setEnabled(false);
				Database.requestQueryCancel();
			}
		});

		// set up mnemonics
		//okBtn.setMnemonic(KeyEvent.VK_O); // underlines "OK" but does not press "OK". Why?
		
		layoutComponents();
		refreshPlanFormatChrome();
	}
	
	public void setShowPlanGraphButton(boolean enable) {
		showPlanGraphButton.setEnabled(enable);
	}

	/** Clear a stuck busy state when this plan becomes the visible Documents view. */
	public void resetQueryExecutingState() {
		setQueryExecuting(false);
	}

	private void setQueryExecuting(boolean executing) {
		if (planSourceFromQueryButton != null) {
			planSourceFromQueryButton.setEnabled(!executing);
		}
		if (executeAnonymousButton != null) {
			executeAnonymousButton.setEnabled(!executing);
		}
		if (showPlanGraphButton != null) {
			showPlanGraphButton.setEnabled(!executing);
		}
		if (showThenAnonymizeButton != null) {
			showThenAnonymizeButton.setEnabled(!executing);
		}
		if (cancelQueryButton != null) {
			cancelQueryButton.setEnabled(executing);
		}
	}

	private void startExecute(boolean anonymize) {
		boolean bolShowProperties = false;

		if (bolShowProperties == true) {
			System.out.println("planSourceFromQueryPlanNameField.addFocusListener");
		}

		if (activeExecuteWorker != null && !activeExecuteWorker.isDone()) {
			return;
		}

		// Password mode with a blank password: open Edit Connection.
		if (!isTrustAuthentication() && getPlanSourceFromQueryPasswordField().equals("")) {
			FormPanel formPanel = findFormPanel();
			Integer planId = formPanel == null ? null : formPanel.findPlanIdForSource(this);
			if (formPanel != null && planId != null) {
				javax.swing.JOptionPane.showMessageDialog(this,
						"Set a password in Edit Connection (right-click the plan), or choose Trust / empty password.",
						"Connection", javax.swing.JOptionPane.WARNING_MESSAGE);
				formPanel.showEditConnectionDialog(planId.intValue());
			}
			return;
		}

		// Execute fetches JSON; do not require an existing plan diagram payload.
		if (!canExecuteAgainstServer()) {
			showJsonPlanExecutionError(
					"Select exactly one plan in the Plans tree, then click Execute.");
			return;
		}

		PlanGraphPanel graphPanel = findPlanGraphPanel();
		if (graphPanel == null) {
			showJsonPlanExecutionError("Could not find the plan diagram for this plan.");
			return;
		}

		clearJsonPlanErrorStyle();
		setQueryExecuting(true);
		showingPastedPlan = false;
		PlanGraphPanel.setDiagramBusyCursor(PlanSourcePanel.this, true);
		captureOriginalsFromFieldsIfEditable();
		String selected = planSourceFromQuerySQLTextArea.getSelectedText();
		final String scriptToRun = selected != null && !selected.isBlank() ? selected : getSQLQueryText();
		final List<String> batches = com.williammeitzen.peps.model.SqlBatchSplitter.split(scriptToRun);
		if (batches.isEmpty()) {
			setQueryExecuting(false);
			PlanGraphPanel.setDiagramBusyCursor(PlanSourcePanel.this, false);
			showJsonPlanExecutionError("Select a statement or enter SQL, then click Execute.");
			return;
		}
		final boolean previousAnonymize = anonymizeResults;
		anonymizeResults = anonymize;
		if (anonymize) {
			// Reveal immediately so Cancel Query still leaves Translate available.
			revealTranslateTab();
		}
		final java.util.Map<Integer, String> progressStatus = new java.util.LinkedHashMap<>();
		final java.util.Set<Integer> progressErrors = new java.util.HashSet<>();
		final int[] progressRunning = new int[] { 0 };
		showBatchProgress(batches, 0, progressStatus, progressErrors);

		SwingWorker<BatchRunResult, BatchTick> worker = new SwingWorker<BatchRunResult, BatchTick>() {
			@Override
			protected BatchRunResult doInBackground() {
				return runBatchesAgainstServer(batches, this::publishTick);
			}

			private void publishTick(BatchTick tick) {
				publish(tick);
			}

			@Override
			protected void process(java.util.List<BatchTick> chunks) {
				for (BatchTick tick : chunks) {
					if (tick.started) {
						progressRunning[0] = tick.index;
					} else {
						progressStatus.put(Integer.valueOf(tick.index), tick.status);
						if (tick.error) {
							progressErrors.add(Integer.valueOf(tick.index));
						}
						if (progressRunning[0] == tick.index) {
							progressRunning[0] = -1;
						}
					}
				}
				showBatchProgress(batches, progressRunning[0], progressStatus, progressErrors);
			}

			@Override
			protected void done() {
				try {
					BatchRunResult result;
					try {
						result = get();
					} catch (Exception ex) {
						anonymizeResults = previousAnonymize;
						showJsonPlanExecutionError(ex.getMessage() != null
								? ex.getMessage()
								: "Could not execute SQL.");
						return;
					}
					if (result == null) {
						anonymizeResults = previousAnonymize;
						showJsonPlanExecutionError("Could not execute SQL. Check connection settings.");
						return;
					}
					if (result.cancelled || Database.isQueryCancelledMessage(result.error)) {
						anonymizeResults = previousAnonymize;
						showJsonPlanExecutionError(Database.QUERY_CANCELLED_MESSAGE);
						return;
					}
					if (result.exceptionOccurred) {
						anonymizeResults = previousAnonymize;
						showJsonPlanExecutionError(result.error != null ? result.error : "Could not execute SQL.");
						return;
					}

					clearJsonPlanErrorStyle();
					lastExecutedScript = scriptToRun;
					lastBatchOutcomes.clear();
					lastBatchOutcomes.putAll(result.outcomes);
					boolean diagramsOk = rebuildBatchDiagramsAfterExecute();
					if (!diagramsOk && result.firstPlanText != null && !isJsonPlanShowingError()) {
						showJsonPlanExecutionError(
								"Could not build the plan diagram. Check connection settings and SQL.");
					}
					syncExplainPlanEditorTabVisibility();
					FormPanel formPanel = findFormPanel();
					if (formPanel != null) {
						formPanel.updatePlanDiagramTabEnabled();
					}
					selectPlanDiagramTab();
					persistAnonymizeFlags();
					notifyAnonymizeModeListener();
				} finally {
					activeExecuteWorker = null;
					setQueryExecuting(false);
					PlanGraphPanel.setDiagramBusyCursor(PlanSourcePanel.this, false);
				}
			}
		};
		activeExecuteWorker = worker;
		worker.execute();
	}

	private BatchRunResult runBatchesAgainstServer(List<String> batches,
			java.util.function.Consumer<BatchTick> tick) {
		BatchRunResult out = new BatchRunResult();
		Database.beginCancellableWork();
		try {
			if (!batches.isEmpty()) {
				tick.accept(BatchTick.started(0));
			}
			List<Object> init = Database.pg_init(
					getPlanSourceFromQueryServerField(),
					getPlanSourceFromQueryPortField(),
					getPlanSourceFromQueryDatabaseField(),
					getPlanSourceFromQueryUserField(),
					getPlanSourceFromQueryPasswordField(),
					"");
			if (Boolean.TRUE.equals(init.get(0))) {
				out.exceptionOccurred = true;
				out.error = (String) init.get(1);
				if (!batches.isEmpty()) {
					tick.accept(BatchTick.finishedError(0,
							out.error != null ? out.error : "Could not connect"));
				}
				return out;
			}
			String firstPlan = null;
			for (int i = 0; i < batches.size(); i++) {
				if (i > 0) {
					tick.accept(BatchTick.started(i));
				}
				if (Database.isCancelRequested()) {
					out.cancelled = true;
					out.error = Database.QUERY_CANCELLED_MESSAGE;
					tick.accept(BatchTick.finishedError(i, Database.QUERY_CANCELLED_MESSAGE));
					return out;
				}
				List<Object> exec = Database.pg_executeStatement(batches.get(i));
				boolean failed = Boolean.TRUE.equals(exec.get(0));
				String err = (String) exec.get(1);
				if (failed) {
					out.exceptionOccurred = true;
					out.error = err;
					out.cancelled = Database.isQueryCancelledMessage(err);
					tick.accept(BatchTick.finishedError(i, err == null ? "Failed" : err));
					return out;
				}
				String kind = (String) exec.get(2);
				Object payload = exec.get(3);
				BatchExecuteOutcome outcome = new BatchExecuteOutcome();
				String status;
				if ("plan".equals(kind)) {
					outcome.planText = payload == null ? null : String.valueOf(payload);
					if (firstPlan == null) {
						firstPlan = outcome.planText;
					}
					status = "Plan received";
				} else if ("result".equals(kind) && payload instanceof List) {
					@SuppressWarnings("unchecked")
					List<String[]> rows = (List<String[]>) payload;
					outcome.resultsComponent = buildResultsTable(rows);
					boolean truncated = exec.size() > 4 && Boolean.TRUE.equals(exec.get(4));
					status = (rows.size() - 1) + " row(s)"
							+ (truncated ? " (maximum reached)" : "");
					outcome.statusMessage = status;
				} else {
					outcome.statusOnly = com.williammeitzen.peps.model.SqlBatchSplitter.looksLikeStatusOnly(batches.get(i));
					status = payload == null ? "OK" : String.valueOf(payload);
					outcome.statusMessage = status;
				}
				out.outcomes.put(i, outcome);
				tick.accept(BatchTick.finished(i, status));
			}
			out.firstPlanText = firstPlan;
			return out;
		} finally {
			Database.endCancellableWork();
		}
	}

	private void showBatchProgress(List<String> batches, int runningIndex,
			java.util.Map<Integer, String> done, java.util.Set<Integer> errorIndexes) {
		if (batchResultsHost == null) {
			return;
		}
		boolean anonymize = isAnonymizeEnabled();
		PlanAnonymizer.Result scrub = null;
		if (anonymize && !batches.isEmpty()) {
			scrub = PlanAnonymizer.anonymize("", "", String.join(";\n", batches), "",
					isAnonymizeAliasesEnabled());
		}
		java.util.ArrayList<BatchResultsHost.BatchGroupModel> models = new java.util.ArrayList<>();
		for (int i = 0; i < batches.size(); i++) {
			BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
			String batch = batches.get(i);
			model.batchSql = batch;
			String labelSql = (scrub != null)
					? PlanAnonymizer.applyForwardMap(batch, scrub.forwardMap)
					: batch;
			model.label = com.williammeitzen.peps.model.SqlBatchSplitter.labelFor(i + 1, labelSql);
			model.running = i == runningIndex;
			String status = done.get(Integer.valueOf(i));
			if (!model.running && status != null) {
				model.statusOnly = true;
				model.statusMessage = status;
				model.statusIsError = errorIndexes != null && errorIndexes.contains(Integer.valueOf(i));
			}
			models.add(model);
		}
		batchResultsHost.showGroups(models);
	}

	private static final class BatchTick {
		final int index;
		final boolean started;
		final String status;
		final boolean error;

		private BatchTick(int index, boolean started, String status, boolean error) {
			this.index = index;
			this.started = started;
			this.status = status;
			this.error = error;
		}

		static BatchTick started(int index) {
			return new BatchTick(index, true, null, false);
		}

		static BatchTick finished(int index, String status) {
			return new BatchTick(index, false, status, false);
		}

		static BatchTick finishedError(int index, String status) {
			return new BatchTick(index, false, status, true);
		}
	}

	private static Component buildResultsTable(List<String[]> rows) {
		if (rows == null || rows.isEmpty()) {
			return new JLabel("No rows.");
		}
		QueryResultTableModel model = new QueryResultTableModel(rows);
		JTable table = new JTable(model);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.setFillsViewportHeight(true);
		QueryResultCellRenderer renderer = new QueryResultCellRenderer();
		table.setDefaultRenderer(Object.class, renderer);
		table.setDefaultRenderer(String.class, renderer);
		table.setDefaultRenderer(Integer.class, renderer);
		sizeRowNumberColumn(table, model.getRowCount());
		QueryResultGrid.install(table);
		return new JScrollPane(table);
	}

	private static void sizeRowNumberColumn(JTable table, int rowCount) {
		TableColumn col = table.getColumnModel().getColumn(0);
		int digits = Math.max(1, String.valueOf(Math.max(rowCount, 1)).length());
		int width = table.getFontMetrics(table.getFont()).charWidth('0') * digits + 16;
		col.setMinWidth(width);
		col.setPreferredWidth(width);
		col.setMaxWidth(width + 8);
	}

	/** Header row of {@code rows} is column names; remaining rows are cell values (Java null = SQL NULL). */
	private static final class QueryResultTableModel extends AbstractTableModel {
		private final String[] columnNames;
		private final String[][] data;
		private com.williammeitzen.peps.model.ResultDataAnonymizer anonymizer;
		private java.util.Map<String, String> sqlForwardMap;

		QueryResultTableModel(List<String[]> rows) {
			String[] header = rows.get(0);
			columnNames = new String[header.length + 1];
			columnNames[0] = "";
			System.arraycopy(header, 0, columnNames, 1, header.length);
			data = new String[Math.max(0, rows.size() - 1)][];
			for (int r = 1; r < rows.size(); r++) {
				data[r - 1] = rows.get(r);
			}
		}

		void setAnonymizer(com.williammeitzen.peps.model.ResultDataAnonymizer anonymizer,
				java.util.Map<String, String> sqlForwardMap) {
			this.anonymizer = anonymizer;
			this.sqlForwardMap = sqlForwardMap;
			fireTableDataChanged();
		}

		@Override
		public int getRowCount() {
			return data.length;
		}

		@Override
		public int getColumnCount() {
			return columnNames.length;
		}

		@Override
		public String getColumnName(int column) {
			String raw = columnNames[column];
			if (column == 0 || anonymizer == null) {
				return raw;
			}
			return anonymizer.anonymizeHeader(raw, sqlForwardMap);
		}

		@Override
		public Class<?> getColumnClass(int columnIndex) {
			return columnIndex == 0 ? Integer.class : Object.class;
		}

		@Override
		public boolean isCellEditable(int rowIndex, int columnIndex) {
			return false;
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex) {
			if (columnIndex == 0) {
				return Integer.valueOf(rowIndex + 1);
			}
			String[] row = data[rowIndex];
			int dataCol = columnIndex - 1;
			if (row == null || dataCol < 0 || dataCol >= row.length) {
				return anonymizer == null ? null : anonymizer.anonymizeValue(null);
			}
			String raw = row[dataCol];
			return anonymizer == null ? raw : anonymizer.anonymizeValue(raw);
		}
	}

	private static void applyResultGridAnonymizer(Component resultsComponent,
			com.williammeitzen.peps.model.ResultDataAnonymizer anonymizer,
			java.util.Map<String, String> sqlForwardMap) {
		if (!(resultsComponent instanceof JScrollPane sp)) {
			return;
		}
		Component view = sp.getViewport() == null ? null : sp.getViewport().getView();
		if (!(view instanceof JTable table)) {
			return;
		}
		if (!(table.getModel() instanceof QueryResultTableModel model)) {
			return;
		}
		model.setAnonymizer(anonymizer, sqlForwardMap);
		javax.swing.table.TableColumnModel cols = table.getColumnModel();
		for (int c = 1; c < cols.getColumnCount(); c++) {
			cols.getColumn(c).setHeaderValue(model.getColumnName(c));
		}
		if (table.getTableHeader() != null) {
			table.getTableHeader().repaint();
		}
		table.repaint();
	}

	/**
	 * Result grid cells: row numbers, zebra striping, and SQL NULL as muted {@code null}.
	 */
	private static final class QueryResultCellRenderer extends JLabel implements TableCellRenderer {
		QueryResultCellRenderer() {
			setOpaque(true);
			setBorder(new EmptyBorder(1, 4, 1, 4));
		}

		@Override
		public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
				boolean hasFocus, int row, int column) {
			boolean rowNumber = column == 0;
			boolean sqlNull = !rowNumber && value == null;
			if (rowNumber) {
				setHorizontalAlignment(SwingConstants.RIGHT);
				setText(value == null ? "" : String.valueOf(value));
			} else {
				setHorizontalAlignment(SwingConstants.LEFT);
				setText(sqlNull ? "null" : (value == null ? "" : String.valueOf(value)));
			}
			if (table != null) {
				setFont(table.getFont());
				boolean muted = rowNumber || sqlNull;
				if (isSelected) {
					setBackground(table.getSelectionBackground());
					setForeground(muted
							? mutedTableForeground(table, true)
							: table.getSelectionForeground());
				} else {
					Color base = table.getBackground();
					setBackground((row % 2 == 1) ? slightlyLighter(base) : base);
					setForeground(muted
							? mutedTableForeground(table, false)
							: table.getForeground());
				}
			}
			return this;
		}

		/** A few RGB steps toward white so stripes read as lighter, not a second theme color. */
		private static Color slightlyLighter(Color base) {
			if (base == null) {
				return new Color(0x2A, 0x2A, 0x2A);
			}
			return new Color(
					Math.min(255, base.getRed() + 8),
					Math.min(255, base.getGreen() + 8),
					Math.min(255, base.getBlue() + 8));
		}

		private static Color mutedTableForeground(JTable table, boolean isSelected) {
			Color fg = isSelected
					? UIManager.getColor("Table.selectionForeground")
					: UIManager.getColor("Table.foreground");
			Color bg = isSelected
					? UIManager.getColor("Table.selectionBackground")
					: UIManager.getColor("Table.background");
			if (fg == null && table != null) {
				fg = table.getForeground();
			}
			if (bg == null && table != null) {
				bg = isSelected ? table.getSelectionBackground() : table.getBackground();
			}
			if (fg != null && bg != null) {
				return new Color(
						fg.getRed() + (int) ((bg.getRed() - fg.getRed()) * 0.45f),
						fg.getGreen() + (int) ((bg.getGreen() - fg.getGreen()) * 0.45f),
						fg.getBlue() + (int) ((bg.getBlue() - fg.getBlue()) * 0.45f));
			}
			Color disabled = UIManager.getColor("Label.disabledForeground");
			return disabled != null ? disabled : Color.GRAY;
		}
	}

	private static final class BatchRunResult {
		boolean exceptionOccurred;
		boolean cancelled;
		String error;
		String firstPlanText;
		final java.util.Map<Integer, BatchExecuteOutcome> outcomes = new java.util.HashMap<>();
	}

	private JLabel createSectionHeader(String title) {
		JLabel header = new JLabel(title);
		header.setFont(header.getFont().deriveFont(Font.BOLD, header.getFont().getSize2D() + 1f));
		return header;
	}

	private GridBagConstraints labelGbc(int x, int y) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = x;
		gbc.gridy = y;
		gbc.anchor = GridBagConstraints.EAST;
		gbc.insets = LABEL_INSETS;
		return gbc;
	}

	private GridBagConstraints fieldGbc(int x, int y, int width) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = x;
		gbc.gridy = y;
		gbc.gridwidth = width;
		gbc.weightx = 0;
		gbc.fill = GridBagConstraints.NONE;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.insets = FIELD_INSETS;
		return gbc;
	}

	private GridBagConstraints sectionGbc(int y) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridy = y;
		gbc.gridwidth = 5;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.insets = SECTION_INSETS;
		return gbc;
	}

	/** Left-aligned row spanning the form (EXPLAIN / JSON blocks). */
	private GridBagConstraints fullWidthGbc(int y, Insets insets) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridy = y;
		gbc.gridwidth = 5;
		gbc.weightx = 1.0;
		gbc.fill = GridBagConstraints.NONE;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.insets = insets;
		return gbc;
	}

	/** Prevent AbstractButton text ellipsis when a parent tries to shrink the control. */
	private static void lockButtonLabelWidth(AbstractButton button) {
		if (button == null) {
			return;
		}
		Dimension pref = button.getPreferredSize();
		button.setMinimumSize(pref);
		button.setPreferredSize(pref);
	}

	private void sizeField(Component field, int width) {
		int height = Math.max(field.getPreferredSize().height, 24);
		Dimension size = new Dimension(width, height);
		field.setPreferredSize(size);
		field.setMinimumSize(new Dimension(Math.min(120, width), height));
		field.setMaximumSize(size);
	}

	private void sizeTextArea(JScrollPane scrollPane, int width, int height) {
		Dimension size = new Dimension(width, height);
		scrollPane.setPreferredSize(size);
		scrollPane.setMinimumSize(new Dimension(Math.min(280, width), 80));
		// Grow with the split / window in both directions (divider + parent resize).
		scrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
		applyWheelUnitIncrement(scrollPane);
	}

	private static void applyWheelUnitIncrement(JScrollPane scrollPane) {
		scrollPane.getVerticalScrollBar().setUnitIncrement(WHEEL_UNIT_INCREMENT);
		scrollPane.getHorizontalScrollBar().setUnitIncrement(WHEEL_UNIT_INCREMENT);
	}

	/**
	 * Re-apply editor / results surfaces after a Look-and-Feel swap. Opaque-false
	 * wrappers otherwise keep showing a light parent fill after Default→Dark until
	 * a second theme change forces another tree update.
	 */
	public void syncThemeSurfaces() {
		Color panel = UiTheme.uiColor(UiTheme.surfaceColor());
		Color elevated = UiTheme.uiColor(UiTheme.elevatedSurfaceColor());
		Color textFg = UIManager.getColor("TextArea.foreground");
		if (textFg == null) {
			textFg = UiTheme.sqlTextForeground();
		}
		textFg = UiTheme.uiColor(textFg);
		setOpaque(true);
		setBackground(panel);
		paintThemeHost(sqlBlock, panel);
		paintThemeHost(anonymizeRow, panel);
		paintThemeHost(batchResultsHost, panel);
		if (editorTabs != null) {
			editorTabs.setOpaque(true);
			editorTabs.setBackground(panel);
		}
		themeTextArea(planSourceFromQuerySQLTextArea, planSourceFromQuerySQLTextAreaScrollPane, elevated, textFg);
		themeTextArea(jsonPlanTextArea, jsonPlanTextAreaScrollPane, elevated, textFg);
		revalidate();
		repaint();
	}

	private static void paintThemeHost(JComponent host, Color panel) {
		if (host == null) {
			return;
		}
		host.setOpaque(true);
		host.setBackground(panel);
	}

	private static void themeTextArea(JTextArea area, JScrollPane scroll, Color bg, Color fg) {
		if (area != null) {
			area.setOpaque(true);
			area.setBackground(bg);
			area.setForeground(fg);
			area.setCaretColor(fg);
		}
		if (scroll != null) {
			scroll.setOpaque(true);
			scroll.setBackground(bg);
			JViewport viewport = scroll.getViewport();
			if (viewport != null) {
				viewport.setOpaque(true);
				viewport.setBackground(bg);
			}
		}
	}

	private JPanel buildConnectionForm() {
		// Connection / plan identity live in Edit Connection. Before/After and the plan
		// paste field stay constructed for persistence/getters but are not on this form.
		sizeTextArea(planSourceFromQuerySQLTextAreaScrollPane, AREA_WIDTH, AREA_HEIGHT);
		sizeTextArea(jsonPlanTextAreaScrollPane, AREA_WIDTH, AREA_HEIGHT);

		sqlFieldHost = planSourceFromQuerySQLTextAreaScrollPane;
		planFieldHost = jsonPlanTextAreaScrollPane;
		preCommandFieldHost = planSourceFromQueryPreCommandField;
		postCommandFieldHost = planSourceFromQueryPostCommandField;

		editorTabs = new JTabbedPane();
		// Single line strip; scroll arrows appear only when tabs overflow.
		UiTheme.useScrollableTabs(editorTabs);
		editorTabs.addTab("SQL", planSourceFromQuerySQLTextAreaScrollPane);
		editorTabs.addTab("Explain plan text/JSON", jsonPlanTextAreaScrollPane);
		translatePanel = new TranslateAnonymizedPanel();
		translatePanel.setPlanSourcePanel(this);
		editorTabs.addChangeListener(new ChangeListener() {
			public void stateChanged(ChangeEvent e) {
				syncEditorActions();
			}
		});

		sqlBlock = new JPanel(new BorderLayout(0, 4));
		sqlBlock.setOpaque(false);
		sqlBlock.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
		sqlBlock.add(editorTabs, BorderLayout.CENTER);

		JPanel execRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
		execRow.setOpaque(false);
		execRow.add(planSourceFromQueryButton);
		execRow.add(executeAnonymousButton);
		execRow.add(cancelQueryButton);
		execRow.add(showPlanGraphButton);
		execRow.add(showThenAnonymizeButton);
		execRow.add(Box.createHorizontalStrut(8));
		execRow.add(anonymizeAliasesCheckbox);
		execRow.add(anonymizeStatusLabel);
		anonymizeRow = execRow;
		sqlBlock.add(execRow, BorderLayout.SOUTH);
		sqlBlock.setMinimumSize(new Dimension(120, 100));
		sqlBlock.setPreferredSize(new Dimension(400, 220));
		sqlBlock.setMaximumSize(new Dimension(Integer.MAX_VALUE, 220));
		syncEditorActions();

		if (batchResultsHost == null) {
			batchResultsHost = new BatchResultsHost();
		}
		batchResultsHost.setMinimumSize(new Dimension(120, 80));
		batchResultsHost.setAlignmentX(Component.LEFT_ALIGNMENT);
		sqlBlock.setAlignmentX(Component.LEFT_ALIGNMENT);

		JPanel dragBar = createEditorDragBar();
		dragBar.setAlignmentX(Component.LEFT_ALIGNMENT);

		JPanel column = new JPanel();
		column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
		column.setOpaque(false);
		column.add(sqlBlock);
		column.add(dragBar);
		column.add(batchResultsHost);

		JScrollPane outer = new JScrollPane(new EditorColumn(column));
		outer.setBorder(null);
		outer.getVerticalScrollBar().setUnitIncrement(16);
		outer.getHorizontalScrollBar().setUnitIncrement(16);

		connectModeOnlyComponents = new Component[0];

		JPanel panel = new JPanel(new BorderLayout());
		panel.setOpaque(false);
		panel.add(outer, BorderLayout.CENTER);
		return panel;
	}

	/**
	 * The editor/results bar changes only the editor height. Batch sizes stay put
	 * and the outer scrollbar reaches whatever was pushed down.
	 */
	private JPanel createEditorDragBar() {
		VerticalResizeBar bar = new VerticalResizeBar(
				"Drag to resize the editor. Results keep their size.",
				() -> sqlBlock == null ? 220 : sqlBlock.getHeight(),
				this::setSqlEditorHeight);
		return bar;
	}

	private void setSqlEditorHeight(int height) {
		if (sqlBlock == null) {
			return;
		}
		int next = Math.max(100, height);
		Dimension size = new Dimension(Math.max(120, sqlBlock.getWidth()), next);
		sqlBlock.setPreferredSize(size);
		sqlBlock.setMinimumSize(new Dimension(80, 100));
		sqlBlock.setMaximumSize(new Dimension(Integer.MAX_VALUE, next));
		sqlBlock.revalidate();
		revalidate();
		repaint();
	}

	/**
	 * Scrolls the editor and the batch results together. The results are not
	 * stretched when the editor grows.
	 */
	private static final class EditorColumn extends JPanel implements javax.swing.Scrollable {
		EditorColumn(JComponent column) {
			super(new BorderLayout());
			add(column, BorderLayout.NORTH);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
			return Math.max(16, visibleRect.height - 16);
		}

		@Override
		public boolean getScrollableTracksViewportWidth() {
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return false;
		}
	}

	public boolean isShowingPastedPlan() {
		return showingPastedPlan;
	}

	private void syncEditorActions() {
		boolean planEditor = editorTabs != null
				&& jsonPlanTextAreaScrollPane != null
				&& editorTabs.getSelectedComponent() == jsonPlanTextAreaScrollPane;
		if (planSourceFromQueryButton != null) {
			planSourceFromQueryButton.setVisible(!planEditor);
		}
		if (executeAnonymousButton != null) {
			executeAnonymousButton.setVisible(!planEditor);
		}
		if (cancelQueryButton != null) {
			cancelQueryButton.setVisible(!planEditor);
		}
		if (showPlanGraphButton != null) {
			showPlanGraphButton.setVisible(planEditor);
		}
		if (showThenAnonymizeButton != null) {
			showThenAnonymizeButton.setVisible(planEditor);
		}
	}

	/** Build a diagram from the pasted text or JSON plan. Does not run SQL. */
	private void showPastedPlanDiagram(boolean anonymize) {
		String pasted = jsonPlanTextArea.getText();
		if (pasted == null || pasted.isBlank()) {
			showJsonPlanExecutionError("Paste a text or JSON plan, then click Show Plan Diagram.");
			return;
		}
		if (sniffPlanFormat(pasted) != PlanFormat.JSON && sniffPlanFormat(pasted) != PlanFormat.TEXT) {
			showJsonPlanExecutionError("Paste a text EXPLAIN plan or JSON plan, then click Show Plan Diagram.");
			return;
		}
		if (anonymize) {
			revealTranslateTab();
		}
		PlanGraphPanel graph = findPlanGraphPanel();
		if (graph == null) {
			showJsonPlanExecutionError("Could not find the plan diagram for this plan.");
			return;
		}
		anonymizeResults = anonymize;
		showingPastedPlan = true;
		lastExecutedScript = null;
		lastBatchOutcomes.clear();
		clearBatchDiagrams();
		syncExplainPlanEditorTabVisibility();
		setJsonPlanText(pasted);
		jsonRenderedInDiagram = null;
		setPlanTextIsDirty(true);
		boolean ok = graph.ensurePlanDataGenerated(this);
		if (!ok && !isJsonPlanShowingError()) {
			showJsonPlanExecutionError("Could not build the plan diagram from the pasted plan.");
			return;
		}
		BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
		model.label = "Pasted plan";
		model.batchSql = pasted;
		model.showDiagramTab = batchResultsHost != null && batchResultsHost.getSharedDiagram() != null;
		model.hostSharedDiagram = model.showDiagramTab;
		if (anonymize) {
			// Editor already has the original; results show the scrubbed plan + diagram.
			String displayPlan = getJsonPlanTextForDiagram();
			model.planText = displayPlan;
			model.planTabTitle = "Anonymized " + BatchResultsHost.planTabTitleFor(displayPlan);
			model.diagramTabTitle = "Anonymized Diagram";
			model.selectTab = model.diagramTabTitle;
		} else {
			// Plan text lives in the diagram dock, not a second results tab.
			model.planText = pasted;
			model.planTabTitle = BatchResultsHost.planTabTitleFor(pasted);
			model.selectTab = BatchResultsHost.TAB_DIAGRAM;
		}
		if (batchResultsHost != null) {
			batchResultsHost.showGroups(java.util.List.of(model));
		}
		persistAnonymizeFlags();
		notifyAnonymizeModeListener();
	}

	/**
	 * Always true: Plan Source no longer toggles connection vs paste-only. Connection
	 * is edited via Edit Connection; Commands and SQL stay visible.
	 */
	public boolean isConnectSourceMode() {
		return true;
	}

	private void applySourceModeVisibility(boolean persist) {
		boolean connect = isConnectSourceMode();
		if (connectModeOnlyComponents != null) {
			for (Component c : connectModeOnlyComponents) {
				if (c != null) {
					c.setVisible(connect);
				}
			}
		}
		collapseSqlHalfOfPlanStack(!connect);
		revalidate();
		repaint();
		if (persist) {
			saveSourceModePreference(connect ? SOURCE_MODE_CONNECT : SOURCE_MODE_PASTE);
		}
	}

	/**
	 * In Plan text only mode, give the entire vertical stack to the plan field.
	 * Hiding SQL children alone left an empty top split pane (what looked like a
	 * missing explain/plan editor on sample plans).
	 */
	private void collapseSqlHalfOfPlanStack(boolean collapse) {
		if (sqlJsonSplit == null || sqlBlock == null) {
			return;
		}
		if (collapse) {
			sqlBlock.setMinimumSize(new Dimension(0, 0));
			sqlBlock.setPreferredSize(new Dimension(0, 0));
			sqlJsonSplit.setDividerSize(0);
			sqlJsonSplit.setResizeWeight(0.0);
			sqlJsonSplit.setDividerLocation(0);
			SwingUtilities.invokeLater(() -> {
				if (sqlJsonSplit != null && !isConnectSourceMode()) {
					sqlJsonSplit.setDividerLocation(0);
					sqlJsonSplit.revalidate();
				}
			});
		} else {
			sqlBlock.setMinimumSize(new Dimension(120, 100));
			sqlBlock.setPreferredSize(null);
			sqlJsonSplit.setDividerSize(8);
			sqlJsonSplit.setResizeWeight(0.5);
			SwingUtilities.invokeLater(() -> {
				if (sqlJsonSplit != null && isConnectSourceMode()) {
					int h = Math.max(sqlJsonSplit.getHeight(), 200);
					sqlJsonSplit.setDividerLocation(h / 2);
					sqlJsonSplit.revalidate();
				}
			});
		}
	}

	private void loadSourceModePreference() {
		String mode = SOURCE_MODE_PASTE;
		try {
			org.json.simple.JsonObject row = Database.row("select plan_source_mode from config;");
			if (row != null && row.get("plan_source_mode") != null) {
				String saved = String.valueOf(row.get("plan_source_mode")).trim();
				if (SOURCE_MODE_CONNECT.equalsIgnoreCase(saved)) {
					mode = SOURCE_MODE_CONNECT;
				}
			}
		} catch (Exception ignored) {
			// Column may not exist yet during early init
		}
		if (SOURCE_MODE_CONNECT.equals(mode)) {
			sourceModeConnectRadio.setSelected(true);
		} else {
			sourceModePasteRadio.setSelected(true);
		}
		applySourceModeVisibility(false);
	}

	private void saveSourceModePreference(String mode) {
		if (mode == null || mode.isBlank()) {
			mode = SOURCE_MODE_PASTE;
		}
		try {
			Database.dml("update config set plan_source_mode = '" + mode.replace("'", "''") + "';");
		} catch (Exception ignored) {
			// Ignore if column missing; next startup ensureConfigColumn will add it.
		}
	}

	private void updateConnectByMode() {
		boolean hostMode = connectByHostRadio.isSelected();
		planSourceFromQueryServerField.setEnabled(hostMode);
		planSourceFromQueryPortField.setEnabled(hostMode);
		planSourceFromQueryDatabaseField.setEnabled(hostMode);
		jdbcUrlField.setEnabled(!hostMode);
		if (hostMode) {
			syncJdbcUrlFromHostFields();
		}
	}

	private void updateAuthenticationMode() {
		boolean trust = isTrustAuthentication();
		planSourceFromQueryPasswordField.setEnabled(!trust);
		planSourceFromQueryRememberPasswordCheckbox.setEnabled(!trust);
		if (trust) {
			planSourceFromQueryPasswordField.setText("");
			planSourceFromQueryRememberPasswordCheckbox.setSelected(false);
			clearAuthCredentialErrorStyle();
		}
	}

	public boolean isTrustAuthentication() {
		return AUTH_TRUST.equals(authTypeCombo.getSelectedItem());
	}

	public String getAuthenticationTypeCode() {
		return isTrustAuthentication() ? AUTH_TYPE_TRUST : AUTH_TYPE_PASSWORD;
	}

	public void setAuthenticationTypeCode(String authTypeCode) {
		if (AUTH_TYPE_TRUST.equalsIgnoreCase(authTypeCode)) {
			authTypeCombo.setSelectedItem(AUTH_TRUST);
		} else {
			authTypeCombo.setSelectedItem(AUTH_USERNAME_PASSWORD);
		}
		updateAuthenticationMode();
	}

	private void syncJdbcUrlFromHostFields() {
		if (syncingConnectionFields || connectByUrlRadio.isSelected()) {
			return;
		}
		syncingConnectionFields = true;
		try {
			String host = safeText(planSourceFromQueryServerField);
			String port = safeText(planSourceFromQueryPortField);
			String database = safeText(planSourceFromQueryDatabaseField);
			if (port.isBlank()) {
				port = "5432";
			}
			jdbcUrlField.setText("jdbc:postgresql://" + host + ":" + port + "/" + database);
		} finally {
			syncingConnectionFields = false;
		}
	}

	private void syncHostFieldsFromJdbcUrl() {
		if (syncingConnectionFields || connectByHostRadio.isSelected()) {
			return;
		}
		Matcher matcher = JDBC_URL_PATTERN.matcher(safeText(jdbcUrlField).trim());
		if (!matcher.matches()) {
			return;
		}
		syncingConnectionFields = true;
		try {
			planSourceFromQueryServerField.setText(matcher.group(1));
			String port = matcher.group(2);
			planSourceFromQueryPortField.setText(port == null || port.isBlank() ? "5432" : port);
			planSourceFromQueryDatabaseField.setText(matcher.group(3) == null ? "" : matcher.group(3));
		} finally {
			syncingConnectionFields = false;
		}
	}

	private static String safeText(JTextField field) {
		return field.getText() == null ? "" : field.getText().trim();
	}
		
	public void layoutComponents() {
		removeAll();
		setLayout(new BorderLayout());
		setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

		JPanel form = buildConnectionForm();
		add(form, BorderLayout.CENTER);
		if (sourceModeConnectRadio != null) {
			sourceModeConnectRadio.setSelected(true);
		}
		applySourceModeVisibility(false);
		refreshBatchResultsFromEditor(false);
	}

	/** Embed the plan diagram under SQL results (no separate Documents diagram tab). */
	public void attachWorkspaceDiagram(Component diagram) {
		if (batchResultsHost == null) {
			batchResultsHost = new BatchResultsHost();
		}
		Component previousShared = batchResultsHost.getSharedDiagram();
		if (previousShared == diagram && diagram != null) {
			return;
		}
		if (previousShared != null && diagram != null) {
			for (java.util.Map.Entry<Integer, Component> entry : batchDiagramComponents.entrySet()) {
				if (entry.getValue() == previousShared) {
					entry.setValue(diagram);
				}
			}
		}
		batchResultsHost.setSharedDiagram(diagram);
		refreshBatchResultsFromEditor(false);
	}

	public BatchResultsHost getBatchResultsHost() {
		return batchResultsHost;
	}

	/** Rebuild stacked batch groups from the last Execute only. */
	public void refreshBatchResultsFromEditor(boolean selectAnonymized) {
		if (batchResultsHost == null) {
			return;
		}
		captureOriginalsFromFieldsIfEditable();
		String executed = scriptForResults();
		if (executed == null) {
			batchResultsHost.showGroups(java.util.List.of());
			return;
		}
		List<String> batches = com.williammeitzen.peps.model.SqlBatchSplitter.split(executed);
		java.util.ArrayList<BatchResultsHost.BatchGroupModel> models = new java.util.ArrayList<>();
		boolean anonymize = isAnonymizeEnabled();
		PlanAnonymizer.Result sharedAnonymizer = anonymizerForLastExecute(executed);
		com.williammeitzen.peps.model.ResultDataAnonymizer resultAnonymizer = anonymize
				? new com.williammeitzen.peps.model.ResultDataAnonymizer(Database.loadResultAnonymizeOptions())
				: null;
		for (int i = 0; i < batches.size(); i++) {
			String batch = batches.get(i);
			BatchResultsHost.BatchGroupModel model = new BatchResultsHost.BatchGroupModel();
			model.batchSql = batch;
			model.label = com.williammeitzen.peps.model.SqlBatchSplitter.labelFor(i + 1, batch);
			BatchExecuteOutcome outcome = lastBatchOutcomes.get(i);
			if (anonymize) {
				model.showAnonymizedSql = true;
				PlanAnonymizer.Result scrub = sharedAnonymizer;
				if (scrub == null) {
					scrub = PlanAnonymizer.anonymize("", "", batch,
							outcome != null && outcome.planText != null ? outcome.planText : "",
							isAnonymizeAliasesEnabled());
				}
				String scrubbedBatch = PlanAnonymizer.applyForwardMap(batch, scrub.forwardMap);
				model.anonymizedSql = withStatementSemicolon(scrubbedBatch);
				model.label = com.williammeitzen.peps.model.SqlBatchSplitter.labelFor(i + 1, scrubbedBatch);
				if (outcome != null && outcome.planText != null) {
					String scrubbedPlan = PlanAnonymizer.applyForwardMap(outcome.planText, scrub.forwardMap);
					if (scrubbedPlan != null && !scrubbedPlan.isBlank()) {
						model.planText = scrubbedPlan;
					}
				}
			}
			if (outcome != null) {
				if (model.planText == null) {
					model.planText = outcome.planText;
				}
				model.statusMessage = outcome.statusMessage;
				model.resultsComponent = outcome.resultsComponent;
				model.statusOnly = outcome.statusOnly;
				if (outcome.resultsComponent != null) {
					java.util.Map<String, String> fwd = (anonymize && sharedAnonymizer != null)
							? sharedAnonymizer.forwardMap
							: null;
					applyResultGridAnonymizer(outcome.resultsComponent, resultAnonymizer, fwd);
				}
			}
			if (model.planText != null) {
				model.planTabTitle = BatchResultsHost.planTabTitleFor(model.planText);
			}
			Component batchDiagram = batchDiagramComponents.get(Integer.valueOf(i));
			Component sharedDiagram = batchResultsHost.getSharedDiagram();
			boolean isPlanBatch = model.planText != null
					|| com.williammeitzen.peps.model.SqlBatchSplitter.looksLikeExplain(batch);
			// Keep the primary diagram under the stable clip (hostSharedDiagram). Satellites
			// pass diagramComponent; putting the shared dock on that path drops title bars.
			boolean isShared = batchDiagram != null && batchDiagram == sharedDiagram;
			model.hostSharedDiagram = isShared;
			model.diagramComponent = isShared ? null : batchDiagram;
			model.showDiagramTab = isPlanBatch && (batchDiagram != null || sharedDiagram != null);
			if (anonymize && model.showDiagramTab) {
				model.diagramTabTitle = "Anonymized Diagram";
			}
			if (model.showDiagramTab && (batchDiagram != null || isShared)) {
				model.selectTab = model.diagramTabTitle != null
						? model.diagramTabTitle
						: BatchResultsHost.TAB_DIAGRAM;
			} else if (model.planText != null) {
				model.selectTab = model.planTabTitle;
			} else if (model.resultsComponent != null || (model.statusMessage != null && !model.statusMessage.isBlank())) {
				model.selectTab = BatchResultsHost.TAB_RESULTS;
			}
			models.add(model);
		}
		batchResultsHost.showGroups(models);
		if (selectAnonymized) {
			batchResultsHost.selectFirstAnonymizedSqlTab();
		}
	}

	/**
	 * Build a diagram for every EXPLAIN outcome. The first plan uses the saved plan id
	 * (and fills the top Explain plan text/JSON tab); later plans use satellite graphs
	 * with synthetic ids.
	 */
	private boolean rebuildBatchDiagramsAfterExecute() {
		clearBatchDiagrams();
		PlanGraphPanel mainGraph = findPlanGraphPanel();
		if (mainGraph == null || mainGraph.getIdExplainPlan() == null) {
			return false;
		}
		FormPanel formPanel = findFormPanel();
		if (formPanel == null) {
			return false;
		}
		java.util.ArrayList<Integer> planIndexes = new java.util.ArrayList<>();
		for (java.util.Map.Entry<Integer, BatchExecuteOutcome> entry : lastBatchOutcomes.entrySet()) {
			BatchExecuteOutcome outcome = entry.getValue();
			if (outcome != null && outcome.planText != null && !outcome.planText.isBlank()) {
				planIndexes.add(entry.getKey());
			}
		}
		planIndexes.sort(Integer::compareTo);
		if (planIndexes.isEmpty()) {
			syncExplainPlanEditorTabVisibility();
			refreshBatchResultsFromEditor(false);
			return true;
		}
		int primaryIndex = planIndexes.get(0).intValue();
		String primaryPlan = lastBatchOutcomes.get(Integer.valueOf(primaryIndex)).planText;
		setJsonPlanText(primaryPlan);
		Database.updateExplainPlanText(mainGraph.getIdExplainPlan(), getJsonPlanText());
		setShowPlanGraphButton(true);
		mainGraph.setDiagramDisplaySql(null);

		String executed = scriptForResults();
		List<String> batches = executed == null
				? java.util.List.of()
				: com.williammeitzen.peps.model.SqlBatchSplitter.split(executed);
		PlanAnonymizer.Result scrub = anonymizerForLastExecute(executed);

		boolean allOk = true;
		Component shared = batchResultsHost != null ? batchResultsHost.getSharedDiagram() : null;
		for (Integer indexObj : planIndexes) {
			int i = indexObj.intValue();
			String planText = lastBatchOutcomes.get(indexObj).planText;
			String displayPlan = scrubWith(planText, scrub);
			String batchSql = i >= 0 && i < batches.size() ? batches.get(i) : "";
			PlanGraphPanel graph;
			Component diagram;
			boolean satellite = i != primaryIndex;
			if (satellite) {
				graph = new PlanGraphPanel(objCurrentPlanTabs);
				graph.setOwningPlanSource(this);
				graph.setIDExplainPlan(Integer.valueOf(batchDiagramPlanId(
						mainGraph.getIdExplainPlan().intValue(), i)));
				diagram = formPanel.createPlanDiagramTab(graph, this, null);
			} else {
				graph = mainGraph;
				diagram = shared != null ? shared : formPanel.createPlanDiagramTab(graph, this, null);
			}
			graph.setDiagramDisplaySql(withStatementSemicolon(scrubWith(batchSql, scrub)));
			boolean ok = graph.ensurePlanDataGenerated(this, displayPlan, satellite);
			if (!ok) {
				allOk = false;
			} else if (diagram instanceof DiagramDockingPanel dock) {
				dock.setExplainPlanText(BatchResultsHost.planTabTitleFor(displayPlan), displayPlan);
			}
			if (diagram instanceof DiagramDockingPanel dock && dock.getSqlPanel() != null) {
				dock.getSqlPanel().invalidatePlanCache();
				dock.getSqlPanel().showOperator(graph.getSelectedOperatorId());
			}
			batchGraphPanels.put(indexObj, graph);
			batchDiagramComponents.put(indexObj, diagram);
		}
		refreshBatchResultsFromEditor(false);
		return allOk;
	}

	private void clearBatchDiagrams() {
		PlanGraphPanel mainGraph = findPlanGraphPanel();
		for (java.util.Map.Entry<Integer, PlanGraphPanel> entry : batchGraphPanels.entrySet()) {
			PlanGraphPanel graph = entry.getValue();
			if (graph == null || graph == mainGraph) {
				continue;
			}
			Integer id = graph.getIdExplainPlan();
			if (id != null) {
				graph.clearPlanData(id.intValue());
			}
		}
		batchGraphPanels.clear();
		batchDiagramComponents.clear();
	}

	/** Synthetic sqlite plan id for a non-primary EXPLAIN batch (avoids clobbering the saved plan). */
	static int batchDiagramPlanId(int basePlanId, int batchIndex) {
		return 1_000_000 + basePlanId * 1_000 + batchIndex;
	}

	/**
	 * Keep the top Explain plan text/JSON tab available for paste/edit. Execute results
	 * live in per-batch tabs below; this tab must stay so someone else's plan can be pasted.
	 */
	private void syncExplainPlanEditorTabVisibility() {
		if (editorTabs == null || jsonPlanTextAreaScrollPane == null) {
			return;
		}
		if (editorTabs.indexOfComponent(jsonPlanTextAreaScrollPane) < 0) {
			int translateIdx = translatePanel == null ? -1 : editorTabs.indexOfComponent(translatePanel);
			if (translateIdx >= 0) {
				editorTabs.insertTab(EDITOR_TAB_PLAN, null, jsonPlanTextAreaScrollPane, null, translateIdx);
			} else {
				editorTabs.addTab(EDITOR_TAB_PLAN, jsonPlanTextAreaScrollPane);
			}
		}
		syncTranslateEditorTab();
		syncEditorActions();
	}

	/** Show Translate on the Plan Source editor strip, after SQL and the plan text tab. */
	void revealTranslateTab() {
		translateTabVisible = true;
		syncTranslateEditorTab();
	}

	private void syncTranslateEditorTab() {
		if (editorTabs == null || translatePanel == null) {
			return;
		}
		int idx = editorTabs.indexOfComponent(translatePanel);
		if (translateTabVisible) {
			translatePanel.setPlanSourcePanel(this);
			if (idx < 0) {
				editorTabs.addTab(EDITOR_TAB_TRANSLATE, translatePanel);
			}
			return;
		}
		if (idx >= 0) {
			translatePanel.persistInputToDatabase();
			if (editorTabs.getSelectedIndex() == idx) {
				editorTabs.setSelectedIndex(0);
			}
			editorTabs.removeTabAt(idx);
		}
	}

	/** Anonymized SQL is shown as a statement, including the semicolon the splitter removed. */
	private static String withStatementSemicolon(String sql) {
		if (sql == null || sql.isBlank()) {
			return sql == null ? "" : sql;
		}
		String trimmed = sql.stripTrailing();
		if (trimmed.endsWith(";")) {
			return trimmed;
		}
		return trimmed + ";";
	}

	/** Rebuild every batch diagram from original or anonymized plan text. */
	private void rebuildDiagramForDisplayMode() {
		if (lastExecutedScript == null || !hasUsableJsonPlan()) {
			return;
		}
		if (!lastBatchOutcomes.isEmpty()) {
			rebuildBatchDiagramsAfterExecute();
			return;
		}
		PlanGraphPanel graph = findPlanGraphPanel();
		if (graph == null) {
			return;
		}
		graph.setDiagramDisplaySql(null);
		jsonRenderedInDiagram = null;
		setPlanTextIsDirty(true);
		graph.ensurePlanDataGenerated(this);
	}

	/**
	 * One map for the whole script and every plan, so each query and diagram
	 * anonymize the same names. Null when Anonymize is off.
	 */
	private PlanAnonymizer.Result anonymizerForLastExecute(String executed) {
		if (!isAnonymizeEnabled()) {
			return null;
		}
		java.util.ArrayList<String> plans = new java.util.ArrayList<>();
		for (BatchExecuteOutcome outcome : lastBatchOutcomes.values()) {
			if (outcome == null || outcome.planText == null || outcome.planText.isBlank()) {
				continue;
			}
			plans.add(outcome.planText);
		}
		return PlanAnonymizer.anonymize("", "", executed == null ? "" : executed, plans,
				isAnonymizeAliasesEnabled());
	}

	/** Plan or SQL text after the shared anonymize map. Unchanged when {@code scrub} is null. */
	private static String scrubWith(String text, PlanAnonymizer.Result scrub) {
		if (text == null || scrub == null) {
			return text;
		}
		String scrubbed = PlanAnonymizer.applyForwardMap(text, scrub.forwardMap);
		return scrubbed == null || scrubbed.isBlank() ? text : scrubbed;
	}

	/** Script from the last successful Execute, or null before Execute. */
	private String scriptForResults() {
		if (lastExecutedScript == null || lastExecutedScript.isBlank()) {
			return null;
		}
		return lastExecutedScript;
	}

	static final class BatchExecuteOutcome {
		String planText;
		String statusMessage;
		boolean statusOnly;
		Component resultsComponent;
	}
/*
	public void setPlanName(String planName) {
		this.planName = planName;
	}
	
	public String getPlanName() {
		return planName;
	}
*/
	/** Draft for Translate tab input; survives Anonymize off/on without a per-keystroke DB write. */
	private String translateAnonymizedText = "";

	public String getTranslateAnonymizedText() {
		return translateAnonymizedText == null ? "" : translateAnonymizedText;
	}

	public void setTranslateAnonymizedText(String text) {
		this.translateAnonymizedText = text == null ? "" : text;
	}

	/** Same id resolution as anonymize flag persistence ({@code getIdExplainPlan} is unused/commented out). */
	public Integer resolveOwnPlanId() {
		FormPanel formPanel = findFormPanel();
		if (formPanel == null) {
			return null;
		}
		Integer planId = formPanel.findPlanIdForSource(this);
		if (planId == null) {
			planId = formPanel.getSelectedPlanId();
		}
		return planId;
	}
	public String getJsonPlanText() {
		if (isAnonymizeEnabled()) {
			return originalPlanText == null ? "" : originalPlanText;
		}
		return jsonPlanTextArea.getText();
	}

	/** Plan text used to build the diagram (scrubbed when Anonymize is on). */
	public String getJsonPlanTextForDiagram() {
		if (diagramPlanTextOverride != null) {
			return diagramPlanTextOverride;
		}
		if (!isAnonymizeEnabled()) {
			return getJsonPlanText();
		}
		ensureAnonymizeResult();
		return cachedAnonymizeResult == null ? getJsonPlanText() : cachedAnonymizeResult.plan;
	}

	/** Temporary plan JSON for multi-EXPLAIN satellite diagram builds. */
	void setDiagramPlanTextOverride(String planText) {
		diagramPlanTextOverride = planText;
	}

	void clearDiagramPlanTextOverride() {
		diagramPlanTextOverride = null;
	}
	
	public void setPlanSourceFromQueryPlanNameField(String strPlanName) {
		planSourceFromQueryPlanNameField.setText(strPlanName);
	}

	public String getPlanSourceFromQueryPlanNameField() {
		return planSourceFromQueryPlanNameField.getText();
	}

	/** Snapshot of connection fields used by Edit Connection / Execute. */
	public PlanConnectionSettings getConnectionSettings() {
		PlanConnectionSettings settings = new PlanConnectionSettings();
		settings.setHost(getPlanSourceFromQueryServerField());
		settings.setPort(getPlanSourceFromQueryPortField());
		settings.setDatabase(getPlanSourceFromQueryDatabaseField());
		settings.setUsername(getPlanSourceFromQueryUserField());
		settings.setAuthType(getAuthenticationTypeCode());
		settings.setRememberPassword(getPlanSourceFromQueryRememberPasswordCheckbox());
		settings.setPassword(getPlanSourceFromQueryPasswordField());
		return settings;
	}

	/** Apply settings from Edit Connection without touching Commands / plan text. */
	public void applyConnectionSettings(PlanConnectionSettings settings) {
		if (settings == null) {
			return;
		}
		setPlanSourceFromQueryServerField(settings.getHost());
		setPlanSourceFromQueryPortField(settings.getPort());
		setPlanSourceFromQueryDatabaseField(settings.getDatabase());
		setPlanSourceFromQueryUserField(settings.getUsername());
		setAuthenticationTypeCode(settings.getAuthType());
		setPlanSourceFromQueryRememberPasswordCheckbox(settings.isRememberPassword());
		setPlanSourceFromQueryPasswordField(settings.getPassword());
	}

	/**
	 * Rebuild the Folder dropdown from the Plans tree and select this plan's current folder.
	 * Save stays disabled until the user picks a different folder.
	 */
	public void refreshFolderChooser() {
		if (planFolderCombo == null) {
			return;
		}
		FormPanel formPanel = findFormPanel();
		Integer planId = formPanel == null ? null : formPanel.findPlanIdForSource(this);
		if (formPanel == null || planId == null) {
			syncingPlanFolderCombo = true;
			try {
				planFolderCombo.removeAllItems();
				planFolderCombo.addItem(new FormPanel.FolderChoice(null, "(root)"));
				planFolderCombo.setSelectedIndex(0);
				savedPlanFolderId = null;
			} finally {
				syncingPlanFolderCombo = false;
			}
			planFolderSaveBtn.setEnabled(false);
			return;
		}

		savedPlanFolderId = formPanel.getPlanFolderId(planId.intValue());
		java.util.List<FormPanel.FolderChoice> choices = formPanel.listFolderChoices();
		syncingPlanFolderCombo = true;
		try {
			planFolderCombo.removeAllItems();
			FormPanel.FolderChoice selected = null;
			for (FormPanel.FolderChoice choice : choices) {
				planFolderCombo.addItem(choice);
				if (Objects.equals(choice.getFolderId(), savedPlanFolderId)) {
					selected = choice;
				}
			}
			if (selected != null) {
				planFolderCombo.setSelectedItem(selected);
			} else if (planFolderCombo.getItemCount() > 0) {
				planFolderCombo.setSelectedIndex(0);
				savedPlanFolderId = null;
			}
		} finally {
			syncingPlanFolderCombo = false;
		}
		updatePlanFolderSaveEnabled();
	}

	private void updatePlanFolderSaveEnabled() {
		if (planFolderSaveBtn == null || syncingPlanFolderCombo) {
			return;
		}
		FormPanel.FolderChoice choice = (FormPanel.FolderChoice) planFolderCombo.getSelectedItem();
		Integer selectedId = choice == null ? null : choice.getFolderId();
		planFolderSaveBtn.setEnabled(!Objects.equals(selectedId, savedPlanFolderId));
	}

	private void savePlanFolderSelection() {
		FormPanel formPanel = findFormPanel();
		if (formPanel == null) {
			return;
		}
		Integer planId = formPanel.findPlanIdForSource(this);
		if (planId == null) {
			planId = formPanel.getSelectedPlanId();
		}
		if (planId == null) {
			return;
		}
		FormPanel.FolderChoice choice = (FormPanel.FolderChoice) planFolderCombo.getSelectedItem();
		Integer newFolderId = choice == null ? null : choice.getFolderId();
		if (Objects.equals(newFolderId, savedPlanFolderId)) {
			planFolderSaveBtn.setEnabled(false);
			return;
		}

		String finalName = formPanel.movePlanToFolder(planId.intValue(), newFolderId);
		if (finalName == null) {
			return;
		}
		savedPlanFolderId = newFolderId;
		planFolderSaveBtn.setEnabled(false);

		if (!finalName.equals(getPlanSourceFromQueryPlanNameField())) {
			setPlanSourceFromQueryPlanNameField(finalName);
			planSourceFromQueryPlanNameField.setText(finalName);
			if (objCurrentPlanTabs != null && formPanel != null) {
				objCurrentPlanTabs.setTitleAt(0, formPanel.getPlanSourceTabName(finalName, this));
				int diagramIdx = formPanel.getPlanDiagramTabIndex();
				if (diagramIdx >= 0) {
					objCurrentPlanTabs.setTitleAt(diagramIdx,
							formPanel.getPlanDiagramTabName(finalName, this));
				}
			}
		}
		// Keep dropdown labels/selection in sync if folders were renamed elsewhere.
		refreshFolderChooser();
	}

	public void setPlanSourceFromQueryServerField(String strServer) {
		planSourceFromQueryServerField.setText(strServer);
		syncJdbcUrlFromHostFields();
	}

	public String getPlanSourceFromQueryServerField() {
		return planSourceFromQueryServerField.getText();
	}

	public void setPlanSourceFromQueryPortField(String strPort) {
		planSourceFromQueryPortField.setText(strPort);
		syncJdbcUrlFromHostFields();
	}

	public String getPlanSourceFromQueryPortField() {
		return planSourceFromQueryPortField.getText();
	}

	public void setPlanSourceFromQueryDatabaseField(String strDatabase) {
		planSourceFromQueryDatabaseField.setText(strDatabase);
		syncJdbcUrlFromHostFields();
	}

	public String getPlanSourceFromQueryDatabaseField() {
		return planSourceFromQueryDatabaseField.getText();
	}

	public void setPlanSourceFromQueryUserField(String strUser) {
		planSourceFromQueryUserField.setText(strUser);
	}

	public String getPlanSourceFromQueryUserField() {
		return planSourceFromQueryUserField.getText();
	}

	public void setPlanSourceFromQueryPasswordField(String strPassword) {
		planSourceFromQueryPasswordField.setText(strPassword);
	}

	public String getPlanSourceFromQueryPasswordField() {
		if (isTrustAuthentication()) {
			return "";
		}
		return planSourceFromQueryPasswordField.getText();
	}

	public void setPlanSourceFromQueryRememberPasswordCheckbox(boolean selected) {
		planSourceFromQueryRememberPasswordCheckbox.setSelected(selected);
	}

	public boolean getPlanSourceFromQueryRememberPasswordCheckbox() {
		if (isTrustAuthentication()) {
			return false;
		}
		return planSourceFromQueryRememberPasswordCheckbox.isSelected();
	}

	public void setPlanSourceFromQueryPreCommandField(String strPreCommand) {
		originalPreCommand = strPreCommand == null ? "" : strPreCommand;
		cachedAnonymizeResult = null;
		if (isAnonymizeEnabled()) {
			applyAnonymizeView(false);
		} else {
			syncingAnonymizeView = true;
			try {
				planSourceFromQueryPreCommandField.setText(originalPreCommand);
			} finally {
				syncingAnonymizeView = false;
			}
		}
	}

	public String getPlanSourceFromQueryPreCommandField() {
		if (isAnonymizeEnabled()) {
			return originalPreCommand == null ? "" : originalPreCommand;
		}
		return planSourceFromQueryPreCommandField.getText();
	}

	public String getPlanSourceFromQueryPostCommandField() {
		if (isAnonymizeEnabled()) {
			return originalPostCommand == null ? "" : originalPostCommand;
		}
		return planSourceFromQueryPostCommandField.getText();
	}
	
	public void setJsonPlanText(String planText) {
		originalPlanText = planText == null ? "" : planText;
		cachedAnonymizeResult = null;
		if (isAnonymizeEnabled()) {
			applyAnonymizeView(false);
		} else {
			syncingAnonymizeView = true;
			try {
				jsonPlanTextArea.setText(originalPlanText);
			} finally {
				syncingAnonymizeView = false;
			}
		}
		refreshPlanFormatChrome();
		FormPanel formPanel = findFormPanel();
		if (formPanel != null) {
			formPanel.updatePlanDiagramTabEnabled();
		} else {
			setShowPlanGraphButton(hasUsableJsonPlan());
		}
	}

	/** True when the plan field has JSON or text content that can build a diagram. */
	public boolean hasUsableJsonPlan() {
		if (jsonPlanShowingError) {
			return false;
		}
		PlanFormat format = sniffPlanFormat(getJsonPlanText());
		return format == PlanFormat.JSON || format == PlanFormat.TEXT;
	}

	/** Debounce label updates so large plan pastes are not blocked on the EDT. */
	private void schedulePlanFormatChromeRefresh() {
		if (planFormatChromeTimer == null) {
			planFormatChromeTimer = new Timer(200, e -> refreshPlanFormatChrome());
			planFormatChromeTimer.setRepeats(false);
		}
		planFormatChromeTimer.restart();
	}

	/** Update the plan editor tab and Show button from the pasted plan content. */
	public void refreshPlanFormatChrome() {
		PlanFormat format = sniffPlanFormat(jsonPlanTextArea == null ? getJsonPlanText() : jsonPlanTextArea.getText());
		if (jsonPlanLabel != null) {
			if (format == PlanFormat.TEXT) {
				jsonPlanLabel.setText("Text plan:");
			} else if (format == PlanFormat.JSON) {
				jsonPlanLabel.setText("JSON plan:");
			} else {
				jsonPlanLabel.setText("Text plan or JSON plan:");
			}
		}
		if (editorTabs != null && jsonPlanTextAreaScrollPane != null) {
			int planIdx = editorTabs.indexOfComponent(jsonPlanTextAreaScrollPane);
			if (planIdx >= 0) {
				String title = "Explain plan text/JSON";
				if (format == PlanFormat.TEXT) {
					title = "Text Explain Plan";
				} else if (format == PlanFormat.JSON) {
					title = "JSON Explain Plan";
				}
				editorTabs.setTitleAt(planIdx, title);
			}
		}
		if (showPlanGraphButton != null) {
			if (format == PlanFormat.TEXT) {
				showPlanGraphButton.setText("Show Text Plan Diagram");
			} else if (format == PlanFormat.JSON) {
				showPlanGraphButton.setText("Show JSON Plan Diagram");
			} else {
				showPlanGraphButton.setText("Show Plan Diagram");
			}
		}
	}

	public static PlanFormat sniffPlanFormat(String planText) {
		return ExplainTextPlanConverter.sniff(planText);
	}

	/**
	 * Resolve the plan field to a JSON array string for diagram construction.
	 * JSON content is normalized; text EXPLAIN is converted on the fly.
	 * Raw field contents are never replaced — callers use the return value only.
	 */
	public static String resolvePlanFieldToJson(String planText) throws ExplainTextPlanConvertException {
		String resolved = ExplainTextPlanConverter.resolveToJsonArrayString(planText);
		if (resolved == null || resolved.isBlank()) {
			throw new ExplainTextPlanConvertException(
					"Plan field is empty or not recognized as JSON or text EXPLAIN.");
		}
		return resolved;
	}

	/**
	 * Remember to show the diagram cue once this Plan Source panel is on screen
	 * (tabs are rebuilt after tree selection, which can drop an early cue).
	 */
	public void requestShowDiagramCue() {
		diagramCuePending = true;
		if (isDisplayable()) {
			showShowDiagramCue();
		}
	}

	@Override
	public void addNotify() {
		super.addNotify();
		if (diagramCuePending) {
			SwingUtilities.invokeLater(this::showShowDiagramCue);
		}
	}

	/**
	 * Pulse a “Next” arrow beside Show Plan Diagram (used after Get Started sample plans).
	 */
	public void showShowDiagramCue() {
		if (showDiagramCue == null || showPlanGraphButton == null) {
			return;
		}
		diagramCuePending = true;
		setShowPlanGraphButton(hasUsableJsonPlan());
		Runnable apply = () -> {
			if (!diagramCuePending || showDiagramCue == null) {
				return;
			}
			selectEditorTabContaining(jsonPlanTextArea);
			showDiagramCue.startPulse();
			if (showPlanGraphButtonRow != null) {
				showPlanGraphButtonRow.revalidate();
				showPlanGraphButtonRow.repaint();
				showPlanGraphButtonRow.scrollRectToVisible(showPlanGraphButtonRow.getBounds());
			}
			revalidate();
			repaint();
			showPlanGraphButton.requestFocusInWindow();
		};
		SwingUtilities.invokeLater(apply);
		// Second pass after Documents tab layout settles.
		Timer showCueTimer = new Timer(300, e -> {
			((Timer) e.getSource()).stop();
			apply.run();
		});
		showCueTimer.setRepeats(false);
		showCueTimer.start();
	}

	private void selectEditorTabContaining(Component target) {
		if (editorTabs == null || target == null) {
			return;
		}
		for (int i = 0; i < editorTabs.getTabCount(); i++) {
			Component tab = editorTabs.getComponentAt(i);
			if (tab != null && SwingUtilities.isDescendingFrom(target, tab)) {
				if (editorTabs.getSelectedIndex() != i) {
					editorTabs.setSelectedIndex(i);
				}
				return;
			}
		}
	}

	public void clearShowDiagramCue() {
		diagramCuePending = false;
		if (showDiagramCue != null) {
			showDiagramCue.stopPulse();
		}
	}

	/** Show an execute/connection error in the JSON plan field and pulse the border once. */
	public void showJsonPlanExecutionError(String errorText) {
		// setText may fire the document listener (clears prior error style) — apply style after.
		jsonPlanTextArea.setText(errorText == null ? "" : errorText);
		jsonPlanShowingError = true;
		setShowPlanGraphButton(false);
		setPlanSourceButtonClicked(null);
		FormPanel formPanel = findFormPanel();
		if (formPanel != null) {
			formPanel.updatePlanDiagramTabEnabled();
		}
		pulseJsonPlanErrorBorderOnce();
		SwingUtilities.invokeLater(() -> {
			jsonPlanTextArea.requestFocusInWindow();
			jsonPlanTextArea.setCaretPosition(0);
		});
	}

	public boolean isJsonPlanShowingError() {
		return jsonPlanShowingError;
	}

	public void clearJsonPlanErrorStyle() {
		if (!jsonPlanShowingError && (jsonErrorPulseTimer == null || !jsonErrorPulseTimer.isRunning())) {
			return;
		}
		jsonPlanShowingError = false;
		if (jsonErrorPulseTimer != null) {
			jsonErrorPulseTimer.stop();
			jsonErrorPulseTimer = null;
		}
		if (jsonPlanTextAreaScrollPane != null) {
			jsonPlanTextAreaScrollPane.setBorder(jsonPlanDefaultBorder);
		}
	}

	/** One-shot border pulse (peak then settle to a steady red error border). */
	private void pulseJsonPlanErrorBorderOnce() {
		if (jsonPlanTextAreaScrollPane == null) {
			return;
		}
		if (jsonErrorPulseTimer != null) {
			jsonErrorPulseTimer.stop();
		}
		jsonErrorPulseTimer = startErrorBorderPulse(new JComponent[] { jsonPlanTextAreaScrollPane }, () -> {
			jsonErrorPulseTimer = null;
			jsonPlanTextAreaScrollPane.setBorder(BorderFactory.createLineBorder(JSON_ERROR_BORDER, 2));
		});
	}

	/**
	 * Same pulse style as the plan field, applied to Username and Password when Execute
	 * is pressed without a password (Password authentication).
	 */
	private void pulseAuthCredentialErrorBordersOnce() {
		if (planSourceFromQueryUserField == null || planSourceFromQueryPasswordField == null) {
			return;
		}
		if (userFieldDefaultBorder == null) {
			userFieldDefaultBorder = planSourceFromQueryUserField.getBorder();
		}
		if (passwordFieldDefaultBorder == null) {
			passwordFieldDefaultBorder = planSourceFromQueryPasswordField.getBorder();
		}
		authCredentialShowingError = true;
		if (authCredentialPulseTimer != null) {
			authCredentialPulseTimer.stop();
		}
		authCredentialPulseTimer = startErrorBorderPulse(
				new JComponent[] { planSourceFromQueryUserField, planSourceFromQueryPasswordField },
				() -> {
					authCredentialPulseTimer = null;
					Border settled = BorderFactory.createLineBorder(JSON_ERROR_BORDER, 2);
					planSourceFromQueryUserField.setBorder(settled);
					planSourceFromQueryPasswordField.setBorder(settled);
				});
		SwingUtilities.invokeLater(() -> planSourceFromQueryUserField.requestFocusInWindow());
	}

	private void clearAuthCredentialErrorStyle() {
		if (!authCredentialShowingError
				&& (authCredentialPulseTimer == null || !authCredentialPulseTimer.isRunning())) {
			return;
		}
		authCredentialShowingError = false;
		if (authCredentialPulseTimer != null) {
			authCredentialPulseTimer.stop();
			authCredentialPulseTimer = null;
		}
		if (planSourceFromQueryUserField != null && userFieldDefaultBorder != null) {
			planSourceFromQueryUserField.setBorder(userFieldDefaultBorder);
		}
		if (planSourceFromQueryPasswordField != null && passwordFieldDefaultBorder != null) {
			planSourceFromQueryPasswordField.setBorder(passwordFieldDefaultBorder);
		}
	}

	/** Peak-then-settle red border pulse shared by plan field and auth fields. */
	private Timer startErrorBorderPulse(JComponent[] targets, Runnable onFinished) {
		final int steps = 10;
		final int[] step = { 0 };
		Timer timer = new Timer(35, e -> {
			step[0]++;
			float t = step[0] / (float) steps;
			float intensity = t <= 0.35f ? (t / 0.35f) : Math.max(0f, 1f - ((t - 0.35f) / 0.65f));
			int thickness = 2 + Math.round(3f * intensity);
			Color color = blendColors(JSON_ERROR_BORDER, JSON_ERROR_BORDER_PEAK, intensity);
			Border border = BorderFactory.createLineBorder(color, thickness);
			for (JComponent target : targets) {
				if (target != null) {
					target.setBorder(border);
				}
			}
			if (step[0] >= steps) {
				((Timer) e.getSource()).stop();
				if (onFinished != null) {
					onFinished.run();
				}
			}
		});
		timer.setInitialDelay(0);
		timer.start();
		return timer;
	}

	private static Color blendColors(Color a, Color b, float bWeight) {
		float w = Math.max(0f, Math.min(1f, bWeight));
		int r = Math.round(a.getRed() + (b.getRed() - a.getRed()) * w);
		int g = Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * w);
		int bl = Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * w);
		return new Color(r, g, bl);
	}

	private PlanGraphPanel findPlanGraphPanel() {
		FormPanel formPanel = findFormPanel();
		if (formPanel != null) {
			Integer planId = formPanel.findPlanIdForSource(this);
			if (planId == null && formPanel.isSinglePlanSelected()) {
				planId = formPanel.getSelectedPlanId();
			}
			if (planId != null) {
				PlanEvent event = formPanel.plansMapper.get(planId);
				if (event != null && event.getPlanGraphPanel() != null) {
					return event.getPlanGraphPanel();
				}
			}
		}
		int diagramIdx = formPanel == null ? -1 : formPanel.getPlanDiagramTabIndex();
		if (objCurrentPlanTabs == null || diagramIdx < 0) {
			return null;
		}
		return findPlanGraphPanelInHierarchy(objCurrentPlanTabs.getComponentAt(diagramIdx));
	}

	private static PlanGraphPanel findPlanGraphPanelInHierarchy(Component root) {
		if (root instanceof PlanGraphPanel) {
			return (PlanGraphPanel) root;
		}
		if (root instanceof Container) {
			for (Component child : ((Container) root).getComponents()) {
				PlanGraphPanel found = findPlanGraphPanelInHierarchy(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	public void setSQLQueryText(String strQueryText) {
		originalSqlCommand = strQueryText == null ? "" : strQueryText;
		cachedAnonymizeResult = null;
		if (isAnonymizeEnabled()) {
			applyAnonymizeView(false);
		} else {
			syncingAnonymizeView = true;
			try {
				planSourceFromQuerySQLTextArea.setText(originalSqlCommand);
			} finally {
				syncingAnonymizeView = false;
			}
		}
		scrollSqlEditorToTop();
	}

	/**
	 * Fold sqlite Before EXPLAIN + SQL + After EXPLAIN into the single SQL editor
	 * so Execute batches (e.g. {@code set search_path}) run in order. Clears the
	 * hidden pre/post fields so they are not applied twice.
	 */
	public void loadCombinedSqlFromDatabase(String preCommand, String sqlCommand, String postCommand) {
		String combined = composeSqlParts(preCommand, sqlCommand, postCommand);
		setPlanSourceFromQueryPreCommandField("");
		setPlanSourceFromQueryPostCommandField("");
		if (editorTabs != null && editorTabs.getTabCount() > 0) {
			editorTabs.setSelectedIndex(0);
		}
		setSQLQueryText(combined);
		lastExecutedScript = null;
		lastBatchOutcomes.clear();
		refreshBatchResultsFromEditor(false);
		scrollSqlEditorToTop();
	}

	/** After loading a plan, show the start of the SQL and put the caret at the top. */
	private void scrollSqlEditorToTop() {
		if (planSourceFromQuerySQLTextArea == null) {
			return;
		}
		Runnable goTop = () -> {
			planSourceFromQuerySQLTextArea.setCaretPosition(0);
			if (planSourceFromQuerySQLTextAreaScrollPane != null
					&& planSourceFromQuerySQLTextAreaScrollPane.getViewport() != null) {
				planSourceFromQuerySQLTextAreaScrollPane.getViewport()
						.setViewPosition(new java.awt.Point(0, 0));
			}
			planSourceFromQuerySQLTextArea.requestFocusInWindow();
		};
		goTop.run();
		SwingUtilities.invokeLater(goTop);
	}

	/** Join non-blank pre / sql / post with blank lines between parts. */
	public static String composeSqlParts(String preCommand, String sqlCommand, String postCommand) {
		StringBuilder sb = new StringBuilder();
		appendSqlPart(sb, preCommand);
		appendSqlPart(sb, sqlCommand);
		appendSqlPart(sb, postCommand);
		return sb.toString();
	}

	private static void appendSqlPart(StringBuilder sb, String part) {
		if (part == null) {
			return;
		}
		String trimmed = part.strip();
		if (trimmed.isEmpty()) {
			return;
		}
		if (sb.length() > 0) {
			sb.append("\n\n");
		}
		sb.append(trimmed);
	}

	public String getSQLQueryText() {
		if (isAnonymizeEnabled()) {
			return originalSqlCommand == null ? "" : originalSqlCommand;
		}
		return planSourceFromQuerySQLTextArea.getText();
	}

	/** SQL shown in the UI (scrubbed when Anonymize is on). Prefer this for display/highlight panes. */
	public String getSQLQueryTextForDisplay() {
		if (!isAnonymizeEnabled()) {
			return getSQLQueryText();
		}
		ensureAnonymizeResult();
		return cachedAnonymizeResult == null || cachedAnonymizeResult.sql == null
				? ""
				: cachedAnonymizeResult.sql;
	}

	/**
	 * Fallback SQL for a diagram dock that has no per-batch statement: the first
	 * EXPLAIN in the script (not {@code SET} / other setup statements), matching the
	 * saved plan.
	 */
	public String getExplainSqlForDiagramDisplay() {
		return com.williammeitzen.peps.model.SqlBatchSplitter.firstExplainBatch(
				getSQLQueryTextForDisplay());
	}

	public void setPlanSourceFromQueryPostCommandField(String postCommand) {
		originalPostCommand = postCommand == null ? "" : postCommand;
		cachedAnonymizeResult = null;
		if (isAnonymizeEnabled()) {
			applyAnonymizeView(false);
		} else {
			syncingAnonymizeView = true;
			try {
				planSourceFromQueryPostCommandField.setText(originalPostCommand);
			} finally {
				syncingAnonymizeView = false;
			}
		}
	}
	
	public String getPlanSourceButtonClicked() {
		return planSourceButtonClicked;
	}

	public void setPlanSourceButtonClicked(String planSourceButtonClicked) {
		this.planSourceButtonClicked = planSourceButtonClicked;
	}

	public void setPlanTextIsDirty(boolean planTextIsDirty) {
		boolean bolShowProperties = false;
		if (bolShowProperties == true) { System.out.println("setPlanTextIsDirty(" + planTextIsDirty + ")"); }
		FormPanel formPanel = findFormPanel();
		if (formPanel != null) {
			formPanel.updatePlanDiagramTabEnabled();
		}
		this.planTextIsDirty = planTextIsDirty;
	}

	/** Single selected plan — enough to run SQL against the server. */
	private boolean canExecuteAgainstServer() {
		FormPanel formPanel = findFormPanel();
		if (formPanel == null) {
			return false;
		}
		if (formPanel.findPlanIdForSource(this) != null) {
			return true;
		}
		return formPanel.isSinglePlanSelected();
	}

	/** Show JSON Plan Diagram needs usable JSON already in the field. */
	private boolean canOpenPlanDiagramTab() {
		return canExecuteAgainstServer() && hasUsableJsonPlan();
	}

	/** FormPanel is in the docking shell; walk from this panel (not the hidden title sink). */
	private FormPanel findFormPanel() {
		if (owningFormPanel != null) {
			return owningFormPanel;
		}
		Window window = SwingUtilities.getWindowAncestor(this);
		if (window != null) {
			FormPanel found = findFormPanelInHierarchy(window);
			if (found != null) {
				return found;
			}
		}
		return findFormPanelInHierarchy(this);
	}

	private static FormPanel findFormPanelInHierarchy(Component root) {
		if (root instanceof FormPanel) {
			return (FormPanel) root;
		}
		if (root instanceof Container) {
			for (Component child : ((Container) root).getComponents()) {
				FormPanel found = findFormPanelInHierarchy(child);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	public boolean getPlanTextIsDirty() {
		return planTextIsDirty;
	}

	/** Strip psql wrappers the same way Plan Diagram construction does. */
	public static String normalizeJsonPlanText(String planText) {
		if (planText == null) {
			return "";
		}
		String normalized = planText;
		normalized = normalized.replaceAll(" {5,}", " ");
		normalized = normalized.replaceAll("^ *" + Pattern.quote("QUERY PLAN"), "");
		normalized = normalized.replaceAll("\\-{10,}", "");
		normalized = normalized.replaceAll(Pattern.quote("+") + " *[\r\n]", System.getProperty("line.separator"));
		normalized = normalized.replaceAll(Pattern.quote("(") + "\\d+ row.*$", "");
		return normalized;
	}

	/** True when the diagram has never been built, or the JSON text differs from the last build. */
	public boolean shouldRebuildDiagramFromCurrentJson() {
		return shouldRebuildDiagramFromJson(normalizeJsonPlanText(getJsonPlanText()));
	}

	public boolean shouldRebuildDiagramFromJson(String normalizedJson) {
		return jsonRenderedInDiagram == null || !Objects.equals(jsonRenderedInDiagram, normalizedJson);
	}

	public void markDiagramRenderedFromJson(String normalizedJson) {
		jsonRenderedInDiagram = normalizedJson == null ? "" : normalizedJson;
	}

	public void setLineThicknessByIsDirty(boolean lineThicknessByIsDirty) {
		this.lineThicknessByIsDirty = lineThicknessByIsDirty;
	}

	public boolean getLineThicknessByIsDirty() {
		return this.lineThicknessByIsDirty;
	}

	public void setZoomPercentageIsDirty(boolean zoomPercentageIsDirty) {
		this.zoomPercentageIsDirty = zoomPercentageIsDirty;
	}

	public boolean getZoomPercentageIsDirty() {
		return this.zoomPercentageIsDirty;
	}

	public void setPercentageByIsDirty(boolean percentageByIsDirty) {
		this.percentageByIsDirty = percentageByIsDirty;
	}

	public boolean getPercentageByIsDirty() {
		return this.percentageByIsDirty;
	}

	public void setWorkerIsDirty(boolean workerIsDirty) {
		this.workerIsDirty = workerIsDirty;
	}

	public boolean getWorkerIsDirty() {
		return this.workerIsDirty;
	}

	public void setPlanLayoutIsDirty(boolean planLayoutIsDirty) {
		this.planLayoutIsDirty = planLayoutIsDirty;
	}

	public boolean getPlanLayoutIsDirty() {
		return this.planLayoutIsDirty;
	}

	public boolean isAnonymizeEnabled() {
		return anonymizeResults;
	}

	public boolean isAnonymizeAliasesEnabled() {
		return anonymizeAliasesCheckbox == null || anonymizeAliasesCheckbox.isSelected();
	}

	public void setAnonymizeFlags(boolean anonymize, boolean anonymizeAliases) {
		syncingAnonymizeView = true;
		try {
			anonymizeAliasesCheckbox.setSelected(anonymizeAliases);
			anonymizeAliasesCheckbox.setEnabled(true);
		} finally {
			syncingAnonymizeView = false;
		}
		anonymizeResults = false;
		applyAnonymizeView(false);
	}

	public void setAnonymizeModeListener(Runnable listener) {
		this.anonymizeModeListener = listener;
	}

	public Map<String, String> getAnonymizeReverseMap() {
		ensureAnonymizeResult();
		if (cachedAnonymizeResult == null) {
			return Collections.emptyMap();
		}
		return cachedAnonymizeResult.reverseMap;
	}

	private void notifyAnonymizeModeListener() {
		if (anonymizeModeListener != null) {
			anonymizeModeListener.run();
		}
	}

	private void onOriginalPlanFieldEdited() {
		if (syncingAnonymizeView) {
			return;
		}
		originalPlanText = jsonPlanTextArea.getText();
		cachedAnonymizeResult = null;
		if (!isAnonymizeEnabled()) {
			clearJsonPlanErrorStyle();
			setPlanTextIsDirty(true);
		}
		schedulePlanFormatChromeRefresh();
	}

	private void onOriginalCommandFieldsEdited() {
		if (syncingAnonymizeView) {
			return;
		}
		// SQL editor always holds originals; Anonymized SQL lives in result tabs.
		originalPreCommand = planSourceFromQueryPreCommandField.getText();
		originalPostCommand = planSourceFromQueryPostCommandField.getText();
		originalSqlCommand = planSourceFromQuerySQLTextArea.getText();
		cachedAnonymizeResult = null;
	}

	private void captureOriginalsFromFieldsIfEditable() {
		// When already showing scrubbed text, fields are non-editable — keep stored originals.
		if (!planSourceFromQuerySQLTextArea.isEditable() || !jsonPlanTextArea.isEditable()) {
			return;
		}
		originalPreCommand = planSourceFromQueryPreCommandField.getText();
		originalPostCommand = planSourceFromQueryPostCommandField.getText();
		originalSqlCommand = planSourceFromQuerySQLTextArea.getText();
		originalPlanText = jsonPlanTextArea.getText();
	}

	private void ensureAnonymizeResult() {
		captureOriginalsFromFieldsIfEditable();
		if (cachedAnonymizeResult != null) {
			return;
		}
		cachedAnonymizeResult = PlanAnonymizer.anonymize(
				originalPreCommand,
				originalPostCommand,
				originalSqlCommand,
				originalPlanText,
				isAnonymizeAliasesEnabled());
	}

	private void applyAnonymizeView(boolean rebuildDiagramHint) {
		boolean anonymize = isAnonymizeEnabled();
		anonymizeAliasesCheckbox.setEnabled(true);
		// Badges stay off in the SQL workspace; scrubbed SQL is a results sibling tab.
		setAnonymizeBadgesVisible(false);
		anonymizeStatusLabel.setText(anonymize ? "Anonymized SQL in results" : "");
		captureOriginalsFromFieldsIfEditable();
		cachedAnonymizeResult = null;
		if (anonymize) {
			ensureAnonymizeResult();
		}
		syncingAnonymizeView = true;
		try {
			// Keep the editor on originals so batches stay editable while Anonymize is on.
			planSourceFromQueryPreCommandField.setText(originalPreCommand);
			planSourceFromQueryPostCommandField.setText(originalPostCommand);
			planSourceFromQuerySQLTextArea.setText(originalSqlCommand);
			jsonPlanTextArea.setText(originalPlanText);
			setCommandFieldsEditable(true);
		} finally {
			syncingAnonymizeView = false;
		}
		refreshPlanFormatChrome();
		updatePlanSourceTabTitleAnonymizedSuffix();
	}

	private void setAnonymizeBadgesVisible(boolean visible) {
		setAnonymizeBadgeVisible(preCommandAnonymizeBadge, preCommandFieldHost, visible);
		setAnonymizeBadgeVisible(postCommandAnonymizeBadge, postCommandFieldHost, visible);
		setAnonymizeBadgeVisible(sqlAnonymizeBadge, sqlFieldHost, visible);
		setAnonymizeBadgeVisible(planAnonymizeBadge, planFieldHost, visible);
	}

	/**
	 * Toggle a field silhouette and re-layout its JLayeredPane overlay. Invisible
	 * badges report 0 preferred size, so without a re-layout they stay 0×0 after
	 * Anonymize is turned on.
	 */
	private static void setAnonymizeBadgeVisible(JLabel badge, JComponent host, boolean visible) {
		if (badge != null) {
			badge.setVisible(visible);
		}
		relayoutAnonymizeBadgeHost(host);
	}

	static void relayoutAnonymizeBadgeHost(JComponent host) {
		if (!(host instanceof JLayeredPane)) {
			if (host != null) {
				host.revalidate();
				host.repaint();
			}
			return;
		}
		JLayeredPane layered = (JLayeredPane) host;
		Object contentObj = layered.getClientProperty("anonymizeContent");
		Object cornerObj = layered.getClientProperty("anonymizeBadgeCorner");
		if (contentObj instanceof JComponent) {
			JComponent badge = cornerObj instanceof JComponent ? (JComponent) cornerObj : null;
			layoutFieldOverlays(layered, (JComponent) contentObj, badge);
		}
		layered.revalidate();
		layered.repaint();
	}

	private void setCommandFieldsEditable(boolean editable) {
		planSourceFromQueryPreCommandField.setEditable(editable);
		planSourceFromQueryPostCommandField.setEditable(editable);
		planSourceFromQuerySQLTextArea.setEditable(editable);
		jsonPlanTextArea.setEditable(editable);
	}

	private void persistAnonymizeFlags() {
		FormPanel formPanel = findFormPanel();
		Integer planId = formPanel == null ? null : formPanel.findPlanIdForSource(this);
		if (planId == null && formPanel != null) {
			planId = formPanel.getSelectedPlanId();
		}
		if (planId == null) {
			return;
		}
		Database.updateExplainPlanAnonymizeFlags(planId.intValue(), isAnonymizeEnabled(),
				isAnonymizeAliasesEnabled());
	}

	private void updatePlanSourceTabTitleAnonymizedSuffix() {
		FormPanel formPanel = findFormPanel();
		if (formPanel == null || objCurrentPlanTabs == null) {
			return;
		}
		String name = getPlanSourceFromQueryPlanNameField();
		if (name == null || name.isBlank()) {
			name = "Plan";
		}
		objCurrentPlanTabs.setTitleAt(0, formPanel.getPlanSourceTabName(name, this));
		int diagramIdx = formPanel.getPlanDiagramTabIndex();
		if (diagramIdx >= 0) {
			objCurrentPlanTabs.setTitleAt(diagramIdx, formPanel.getPlanDiagramTabName(name, this));
		}
	}

	private void selectPlanDiagramTab() {
		refreshBatchResultsFromEditor(false);
		if (batchResultsHost != null) {
			batchResultsHost.revalidate();
			batchResultsHost.repaint();
		}
	}

	/**
	 * Puts {@code content} on the left of a horizontal split with an empty right
	 * pane, so the user can drag left/right to change width (mirrors vertical
	 * split resizing for SQL/plan height).
	 */
	static JSplitPane wrapWithHorizontalWidthSplit(JComponent content, int initialWidth) {
		JPanel widthSpacer = new JPanel();
		widthSpacer.setOpaque(false);
		widthSpacer.setMinimumSize(new Dimension(24, 40));
		widthSpacer.setPreferredSize(new Dimension(48, 40));

		content.setMinimumSize(new Dimension(160, 80));

		JSplitPane horizontal = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, content, widthSpacer);
		horizontal.setResizeWeight(1.0);
		horizontal.setContinuousLayout(true);
		horizontal.setBorder(null);
		horizontal.setDividerSize(6);
		horizontal.setDividerLocation(Math.max(160, initialWidth));
		usePlainSplitDivider(horizontal);
		return horizontal;
	}

	/** Hide FlatLaf's three-dot divider grip; SE corner grips replace it visually. */
	static void usePlainSplitDivider(JSplitPane split) {
		if (split == null) {
			return;
		}
		split.putClientProperty(FlatClientProperties.STYLE, "style: plain");
	}

	/**
	 * DBeaver-style vertical split: thicker divider with ▲/▼ that expand the SQL
	 * (top) or results (bottom) pane; the bar itself remains draggable.
	 */
	static void installDbeaverStyleVerticalDivider(JSplitPane split) {
		if (split == null) {
			return;
		}
		split.putClientProperty(FlatClientProperties.STYLE, "style: plain");
		split.setDividerSize(14);
		split.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI() {
			@Override
			public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
				return new DbeaverVerticalSplitDivider(this);
			}
		});
	}

	/** Ellipses mark the drag bar; click above the line expands SQL, below expands results. */
	static final class DbeaverVerticalSplitDivider extends javax.swing.plaf.basic.BasicSplitPaneDivider {
		private static final int HIT = 18;
		private Rectangle upHit = new Rectangle();
		private Rectangle downHit = new Rectangle();

		DbeaverVerticalSplitDivider(javax.swing.plaf.basic.BasicSplitPaneUI ui) {
			super(ui);
			setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.N_RESIZE_CURSOR));
			addMouseListener(new java.awt.event.MouseAdapter() {
				@Override
				public void mouseClicked(java.awt.event.MouseEvent e) {
					if (!javax.swing.SwingUtilities.isLeftMouseButton(e)) {
						return;
					}
				JSplitPane pane = splitPane;
				if (pane == null) {
					return;
				}
					int h = Math.max(pane.getHeight(), 1);
					int min = 48;
					if (upHit.contains(e.getPoint())) {
						// Expand SQL (top): push divider down.
						pane.setDividerLocation(Math.max(min, h - min - pane.getDividerSize()));
					} else if (downHit.contains(e.getPoint())) {
						// Expand results (bottom): pull divider up.
						pane.setDividerLocation(min);
					}
				}
			});
		}

		@Override
		public void paint(java.awt.Graphics g) {
			super.paint(g);
			int w = getWidth();
			int h = getHeight();
			int cx = w / 2;
			int cy = h / 2;
			upHit.setBounds(cx - HIT / 2, 0, HIT, Math.max(h / 2, 6));
			downHit.setBounds(cx - HIT / 2, h / 2, HIT, Math.max(h - h / 2, 6));

			java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
			try {
				g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
						java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
				Color line = UIManager.getColor("Component.borderColor");
				if (line == null) {
					line = new Color(0x88, 0x88, 0x88);
				}
				g2.setColor(line);
				g2.drawLine(0, cy, w, cy);
				Color tri = UIManager.getColor("Label.foreground");
				if (tri == null) {
					tri = Color.GRAY;
				}
				g2.setColor(tri);
				FontMetrics fm = g2.getFontMetrics();
				String ellipsis = "\u2026";
				int tw = fm.stringWidth(ellipsis);
				int ascent = fm.getAscent();
				g2.drawString(ellipsis, cx - tw / 2, cy - 2);
				g2.drawString(ellipsis, cx - tw / 2, cy + ascent - 1);
			} finally {
				g2.dispose();
			}
		}
	}

	private void wireSeResizeGrips() {
		wireSeResizeGrip(sqlFieldHost, (dx, dy) -> {
			nudgeWidthSplit(dx.intValue());
			nudgeSqlPlanDivider(dy.intValue());
		});
		wireSeResizeGrip(planFieldHost, (dx, dy) -> {
			nudgeWidthSplit(dx.intValue());
			if (isConnectSourceMode()) {
				// Dragging the plan field's SE corner down gives the plan more height.
				nudgeSqlPlanDivider(-dy.intValue());
			} else {
				nudgePlanPreferredHeight(dy.intValue());
			}
		});
	}

	static void wireSeResizeGrip(JComponent host, BiConsumer<Integer, Integer> onDrag) {
		if (!(host instanceof JLayeredPane)) {
			return;
		}
		Object gripObj = ((JLayeredPane) host).getClientProperty("seResizeGrip");
		if (gripObj instanceof SeResizeGrip) {
			((SeResizeGrip) gripObj).setOnDrag(onDrag);
		}
	}

	/** Nudge a split divider by {@code delta} px, keeping both sides at least {@code minSide}. */
	static void nudgeSplitDivider(JSplitPane split, int delta, int minSide) {
		if (split == null || delta == 0) {
			return;
		}
		int next = Math.max(minSide, split.getDividerLocation() + delta);
		int span = split.getOrientation() == JSplitPane.VERTICAL_SPLIT
				? split.getHeight()
				: split.getWidth();
		int max = Math.max(minSide, span - split.getDividerSize() - minSide);
		split.setDividerLocation(Math.min(next, max));
	}

	/**
	 * Overlay only the SE resize grip (no anonymize badge) — for large text areas
	 * that still sit in a height/width split stack.
	 */
	static JComponent wrapWithSeResizeGrip(JComponent content) {
		JLayeredPane layered = newTrackingLayeredPane(content);
		SeResizeGrip seGrip = new SeResizeGrip();
		layered.putClientProperty("seResizeGrip", seGrip);
		layered.add(content, JLayeredPane.DEFAULT_LAYER);
		layered.add(seGrip, JLayeredPane.DRAG_LAYER);
		layered.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				layoutFieldOverlays(layered, content, null);
			}

			@Override
			public void componentShown(ComponentEvent e) {
				layoutFieldOverlays(layered, content, null);
			}
		});
		layoutFieldOverlays(layered, content, null);
		return layered;
	}

	private static JLayeredPane newTrackingLayeredPane(JComponent content) {
		JLayeredPane layered = new JLayeredPane() {
			private static final long serialVersionUID = 1L;

			@Override
			public Dimension getPreferredSize() {
				return content.getPreferredSize();
			}

			@Override
			public Dimension getMinimumSize() {
				return content.getMinimumSize();
			}

			@Override
			public Dimension getMaximumSize() {
				return content.getMaximumSize();
			}

			@Override
			public boolean isOptimizedDrawingEnabled() {
				return false;
			}
		};
		layered.setOpaque(false);
		layered.putClientProperty("anonymizeContent", content);
		return layered;
	}

	private void nudgeWidthSplit(int dx) {
		nudgeSplitDivider(widthSplit, dx, 160);
	}

	private void nudgeSqlPlanDivider(int dy) {
		if (!isConnectSourceMode() || sqlBlock == null) {
			return;
		}
		setSqlEditorHeight(sqlBlock.getHeight() + dy);
	}

	private void nudgePlanPreferredHeight(int dy) {
		if (jsonPlanTextAreaScrollPane == null || dy == 0) {
			return;
		}
		Dimension pref = jsonPlanTextAreaScrollPane.getPreferredSize();
		int width = Math.max(160, pref.width > 0 ? pref.width : AREA_WIDTH);
		int height = Math.max(80, (pref.height > 0 ? pref.height : AREA_HEIGHT) + dy);
		sizeTextArea(jsonPlanTextAreaScrollPane, width, height);
		if (planFieldHost != null) {
			planFieldHost.revalidate();
		}
		revalidate();
		repaint();
	}

	static JLabel createAnonymizeBadge() {
		JLabel badge = new JLabel(loadAnonymizeSilhouetteIcon());
		badge.setToolTipText("Showing anonymized text");
		badge.setVisible(false);
		badge.setOpaque(false);
		return badge;
	}

	/**
	 * Overlay a silhouette inside the top-right of a text field / scroll pane.
	 * Host tracks the content component's preferred/min/max sizes so split panes
	 * and form layout can still resize the field.
	 */
	static JComponent wrapWithAnonymizeBadge(JComponent content, JLabel badge) {
		JPanel badgeCorner = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0)) {
			private static final long serialVersionUID = 1L;

			@Override
			public Dimension getPreferredSize() {
				// Keep a real size even while the badge is invisible so the first
				// layout after Anonymize-on does not leave a 0×0 overlay.
				Dimension d = super.getPreferredSize();
				int iw = 20;
				int ih = 20;
				if (badge != null && badge.getIcon() != null) {
					iw = Math.max(iw, badge.getIcon().getIconWidth());
					ih = Math.max(ih, badge.getIcon().getIconHeight());
				}
				EmptyBorder b = null;
				if (getBorder() instanceof EmptyBorder) {
					b = (EmptyBorder) getBorder();
				}
				int padX = b == null ? 6 : b.getBorderInsets().left + b.getBorderInsets().right;
				int padY = b == null ? 4 : b.getBorderInsets().top + b.getBorderInsets().bottom;
				return new Dimension(Math.max(d.width, iw + padX), Math.max(d.height, ih + padY));
			}
		};
		badgeCorner.setOpaque(false);
		badgeCorner.setBorder(new EmptyBorder(4, 0, 0, 6));
		badgeCorner.add(badge);

		JLayeredPane layered = newTrackingLayeredPane(content);
		SeResizeGrip seGrip = new SeResizeGrip();
		layered.putClientProperty("anonymizeBadgeCorner", badgeCorner);
		layered.putClientProperty("seResizeGrip", seGrip);
		layered.add(content, JLayeredPane.DEFAULT_LAYER);
		layered.add(badgeCorner, JLayeredPane.PALETTE_LAYER);
		layered.add(seGrip, JLayeredPane.DRAG_LAYER);
		layered.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				layoutFieldOverlays(layered, content, badgeCorner);
			}

			@Override
			public void componentShown(ComponentEvent e) {
				layoutFieldOverlays(layered, content, badgeCorner);
			}
		});
		layoutFieldOverlays(layered, content, badgeCorner);
		return layered;
	}

	/** @deprecated use {@link #layoutFieldOverlays}; kept name for call sites / tests. */
	static void layoutAnonymizeBadgeOverlay(JLayeredPane layered, JComponent content,
			JComponent badgeCorner) {
		layoutFieldOverlays(layered, content, badgeCorner);
	}

	static void layoutFieldOverlays(JLayeredPane layered, JComponent content,
			JComponent badgeCorner) {
		int w = Math.max(layered.getWidth(), 0);
		int h = Math.max(layered.getHeight(), 0);
		content.setBounds(0, 0, w, h);
		if (badgeCorner != null) {
			Dimension badgeSize = badgeCorner.getPreferredSize();
			int bw = Math.max(badgeSize.width, 26);
			int bh = Math.max(badgeSize.height, 24);
			badgeCorner.setBounds(Math.max(0, w - bw), 0, bw, bh);
			badgeCorner.revalidate();
		}
		Object gripObj = layered.getClientProperty("seResizeGrip");
		if (gripObj instanceof SeResizeGrip) {
			SeResizeGrip grip = (SeResizeGrip) gripObj;
			Dimension gs = grip.getPreferredSize();
			grip.setBounds(Math.max(0, w - gs.width - 2), Math.max(0, h - gs.height - 2),
					gs.width, gs.height);
		}
	}

	static ImageIcon loadAnonymizeSilhouetteIcon() {
		java.net.URL url = PlanSourcePanel.class.getResource("/images/anonymize-silhouette.png");
		if (url == null) {
			return null;
		}
		ImageIcon raw = new ImageIcon(url);
		Image scaled = raw.getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH);
		return new ImageIcon(scaled);
	}

	/**
	 * Form panel that stretches to the viewport width when there is extra room, so
	 * SQL/JSON areas can grow horizontally; still scrolls horizontally when narrow.
	 */
	private static final class WidthTrackingForm extends JPanel implements Scrollable {
		private static final long serialVersionUID = 1L;

		WidthTrackingForm() {
			super(new GridBagLayout());
		}

		@Override
		public Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
			return orientation == SwingConstants.VERTICAL ? Math.max(visible.height * 9 / 10, 1)
					: Math.max(visible.width * 9 / 10, 1);
		}

		@Override
		public boolean getScrollableTracksViewportWidth() {
			Container parent = getParent();
			if (parent instanceof JViewport) {
				return ((JViewport) parent).getWidth() > getPreferredSize().width;
			}
			return false;
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return false;
		}
	}
}

