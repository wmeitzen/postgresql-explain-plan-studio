package com.williammeitzen.peps.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ItemEvent;
import java.util.List;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.json.simple.JsonObject;

import com.williammeitzen.peps.model.Database;
import com.williammeitzen.peps.model.PlanConnectionSettings;

/**
 * Per-plan Edit Connection: folder, plan name, server, authentication, Test Connection.
 */
public class EditConnectionDialog extends JDialog {

	private static final long serialVersionUID = 1L;

	private final FormPanel formPanel;
	private final int planId;
	private final PlanSourcePanel openSourcePanel;
	private final boolean forNewPlan;

	private final JComboBox<FormPanel.FolderChoice> folderCombo = new JComboBox<>();
	private final JTextField planNameField = new JTextField(28);
	private final JRadioButton connectByHostRadio = new JRadioButton("Host");
	private final JRadioButton connectByUrlRadio = new JRadioButton("URL");
	private final JTextField jdbcUrlField = new JTextField(36);
	private final JTextField hostField = new JTextField(24);
	private final JTextField portField = new JTextField(7);
	private final JTextField databaseField = new JTextField(18);
	private final JComboBox<String> authTypeCombo = new JComboBox<>(new String[] {
			PlanSourcePanel.AUTH_USERNAME_PASSWORD, PlanSourcePanel.AUTH_TRUST });
	private final JTextField usernameField = new JTextField(18);
	private final JPasswordField passwordField = new JPasswordField(18);
	private final JCheckBox rememberPasswordCheckbox = new JCheckBox("Save password");

	private final JButton testConnectionButton = new JButton("Test Connection ...");
	private final JButton okButton = new JButton("OK");
	private final JButton cancelButton = new JButton("Cancel");

	private boolean syncingConnectionFields;
	private boolean accepted;
	private Integer initialFolderId;
	private String initialPlanName = "";

	/** Edit mode: loads and persists an existing plan. */
	public EditConnectionDialog(Window owner, FormPanel formPanel, int planId, PlanSourcePanel openSourcePanel) {
		this(owner, formPanel, planId, openSourcePanel, false, null, null);
	}

	/**
	 * Add Plan mode (toolbar Add Plan): no plan row exists yet. The row is inserted
	 * only when the user confirms via {@link FormPanel#addPlanFromDialog}; Cancel
	 * leaves the database unchanged. Titled {@code Add Plan} with an {@code Add Plan}
	 * confirm button.
	 */
	public static EditConnectionDialog forNewPlan(Window owner, FormPanel formPanel, Integer initialFolderId,
			String suggestedPlanName) {
		return new EditConnectionDialog(owner, formPanel, 0, null, true, initialFolderId, suggestedPlanName);
	}

	private EditConnectionDialog(Window owner, FormPanel formPanel, int planId, PlanSourcePanel openSourcePanel,
			boolean forNewPlan, Integer initialFolderId, String suggestedPlanName) {
		super(owner, forNewPlan ? "Add Plan" : "Edit Connection", Dialog.ModalityType.APPLICATION_MODAL);
		this.formPanel = formPanel;
		this.planId = planId;
		this.openSourcePanel = openSourcePanel;
		this.forNewPlan = forNewPlan;
		if (forNewPlan) {
			this.initialFolderId = initialFolderId;
			this.initialPlanName = suggestedPlanName == null ? "" : suggestedPlanName;
			okButton.setText("Add Plan");
		}
		setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

		buildUi();
		wireListeners();
		loadFromPlan();
		pack();
		setMinimumSize(new Dimension(520, getPreferredSize().height));
		setLocationRelativeTo(owner);
	}

	public boolean isAccepted() {
		return accepted;
	}

	private void buildUi() {
		JPanel body = new JPanel(new GridBagLayout());
		body.setBorder(BorderFactory.createEmptyBorder(14, 16, 8, 16));
		int row = 0;

		body.add(new JLabel("Folder:"), labelGbc(0, row));
		body.add(folderCombo, fieldGbc(1, row++, 3));

		body.add(new JLabel("Plan name:"), labelGbc(0, row));
		body.add(planNameField, fieldGbc(1, row++, 3));

		body.add(sectionLabel("Server"), sectionGbc(row++));

		JPanel connectByPanel = new JPanel();
		connectByPanel.setLayout(new BoxLayout(connectByPanel, BoxLayout.X_AXIS));
		connectByPanel.setOpaque(false);
		ButtonGroup connectByGroup = new ButtonGroup();
		connectByGroup.add(connectByHostRadio);
		connectByGroup.add(connectByUrlRadio);
		connectByHostRadio.setSelected(true);
		connectByPanel.add(connectByHostRadio);
		connectByPanel.add(Box.createHorizontalStrut(12));
		connectByPanel.add(connectByUrlRadio);
		body.add(new JLabel("Connect by:"), labelGbc(0, row));
		body.add(connectByPanel, fieldGbc(1, row++, 3));

		body.add(new JLabel("URL:"), labelGbc(0, row));
		body.add(jdbcUrlField, fieldGbc(1, row++, 3));

		body.add(new JLabel("Host:"), labelGbc(0, row));
		body.add(hostField, fieldGbc(1, row, 1));
		body.add(new JLabel("Port:"), labelGbc(2, row));
		body.add(portField, fieldGbc(3, row++, 1));

		body.add(new JLabel("Database:"), labelGbc(0, row));
		body.add(databaseField, fieldGbc(1, row++, 3));

		body.add(sectionLabel("Authentication"), sectionGbc(row++));

		body.add(new JLabel("Authentication:"), labelGbc(0, row));
		body.add(authTypeCombo, fieldGbc(1, row++, 3));

		body.add(new JLabel("Username:"), labelGbc(0, row));
		body.add(usernameField, fieldGbc(1, row++, 3));

		body.add(new JLabel("Password:"), labelGbc(0, row));
		JPanel passwordRow = new JPanel();
		passwordRow.setLayout(new BoxLayout(passwordRow, BoxLayout.X_AXIS));
		passwordRow.setOpaque(false);
		passwordRow.add(passwordField);
		passwordRow.add(Box.createHorizontalStrut(10));
		passwordRow.add(rememberPasswordCheckbox);
		body.add(passwordRow, fieldGbc(1, row++, 3));

		JPanel buttons = new JPanel(new BorderLayout());
		buttons.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
		JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		left.add(testConnectionButton);
		JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		right.add(okButton);
		right.add(cancelButton);
		buttons.add(left, BorderLayout.WEST);
		buttons.add(right, BorderLayout.EAST);

		getContentPane().setLayout(new BorderLayout());
		getContentPane().add(body, BorderLayout.CENTER);
		getContentPane().add(buttons, BorderLayout.SOUTH);
		getRootPane().setDefaultButton(okButton);
	}

	private void wireListeners() {
		DocumentListener hostFieldsListener = new DocumentListener() {
			public void insertUpdate(DocumentEvent e) {
				syncJdbcUrlFromHostFields();
			}

			public void removeUpdate(DocumentEvent e) {
				syncJdbcUrlFromHostFields();
			}

			public void changedUpdate(DocumentEvent e) {
				syncJdbcUrlFromHostFields();
			}
		};
		hostField.getDocument().addDocumentListener(hostFieldsListener);
		portField.getDocument().addDocumentListener(hostFieldsListener);
		databaseField.getDocument().addDocumentListener(hostFieldsListener);
		jdbcUrlField.getDocument().addDocumentListener(new DocumentListener() {
			public void insertUpdate(DocumentEvent e) {
				syncHostFieldsFromJdbcUrl();
			}

			public void removeUpdate(DocumentEvent e) {
				syncHostFieldsFromJdbcUrl();
			}

			public void changedUpdate(DocumentEvent e) {
				syncHostFieldsFromJdbcUrl();
			}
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
		authTypeCombo.addItemListener(e -> {
			if (e.getStateChange() == ItemEvent.SELECTED) {
				updateAuthenticationMode();
			}
		});

		testConnectionButton.addActionListener(e -> testConnection());
		okButton.addActionListener(e -> saveAndClose());
		cancelButton.addActionListener(e -> dispose());
	}

	private void loadFromPlan() {
		if (forNewPlan) {
			loadNewPlanDefaults();
			return;
		}
		JsonObject nameRow = Database.row(
				"select plan_name, folder_id from explain_plans where id_explain_plan = " + planId);
		initialPlanName = nameRow == null || nameRow.get("plan_name") == null
				? ("Plan " + planId)
				: String.valueOf(nameRow.get("plan_name"));
		Object folderValue = nameRow == null ? null : nameRow.get("folder_id");
		if (folderValue instanceof Number) {
			initialFolderId = Integer.valueOf(((Number) folderValue).intValue());
		} else {
			initialFolderId = null;
		}
		planNameField.setText(initialPlanName);

		populateFolderCombo(initialFolderId);

		PlanConnectionSettings settings = Database.loadExplainPlanConnection(planId);
		if (openSourcePanel != null) {
			// Prefer in-memory password when Save password is off.
			PlanConnectionSettings live = openSourcePanel.getConnectionSettings();
			if (live != null) {
				settings.setHost(live.getHost());
				settings.setPort(live.getPort());
				settings.setDatabase(live.getDatabase());
				settings.setUsername(live.getUsername());
				settings.setAuthType(live.getAuthType());
				settings.setRememberPassword(live.isRememberPassword());
				settings.setPassword(live.getPassword());
			}
		}
		applySettingsToFields(settings);
		updateConnectByMode();
		updateAuthenticationMode();
	}

	/** Add Plan mode: suggested name, folder combo, and blank connection fields. */
	private void loadNewPlanDefaults() {
		planNameField.setText(initialPlanName);
		populateFolderCombo(initialFolderId);
		applySettingsToFields(new PlanConnectionSettings());
		updateConnectByMode();
		updateAuthenticationMode();
	}

	private void populateFolderCombo(Integer selectFolderId) {
		folderCombo.removeAllItems();
		FormPanel.FolderChoice selected = null;
		for (FormPanel.FolderChoice choice : formPanel.listFolderChoices()) {
			folderCombo.addItem(choice);
			if (Objects.equals(choice.getFolderId(), selectFolderId)) {
				selected = choice;
			}
		}
		if (selected != null) {
			folderCombo.setSelectedItem(selected);
		} else if (folderCombo.getItemCount() > 0) {
			folderCombo.setSelectedIndex(0);
		}
	}

	private void applySettingsToFields(PlanConnectionSettings settings) {
		syncingConnectionFields = true;
		try {
			hostField.setText(settings.getHost());
			portField.setText(settings.getPort());
			databaseField.setText(settings.getDatabase());
			jdbcUrlField.setText(settings.toJdbcUrl());
			usernameField.setText(settings.getUsername());
			passwordField.setText(settings.getPassword());
			rememberPasswordCheckbox.setSelected(settings.isRememberPassword());
			if (settings.isTrust()) {
				authTypeCombo.setSelectedItem(PlanSourcePanel.AUTH_TRUST);
			} else {
				authTypeCombo.setSelectedItem(PlanSourcePanel.AUTH_USERNAME_PASSWORD);
			}
		} finally {
			syncingConnectionFields = false;
		}
	}

	private PlanConnectionSettings readSettingsFromFields() {
		PlanConnectionSettings settings = new PlanConnectionSettings();
		if (connectByUrlRadio.isSelected()) {
			settings.applyJdbcUrl(text(jdbcUrlField));
		} else {
			settings.setHost(text(hostField));
			settings.setPort(text(portField));
			settings.setDatabase(text(databaseField));
		}
		settings.setUsername(text(usernameField));
		boolean trust = PlanSourcePanel.AUTH_TRUST.equals(authTypeCombo.getSelectedItem());
		settings.setAuthType(trust ? PlanConnectionSettings.AUTH_TYPE_TRUST
				: PlanConnectionSettings.AUTH_TYPE_PASSWORD);
		settings.setPassword(new String(passwordField.getPassword()));
		settings.setRememberPassword(rememberPasswordCheckbox.isSelected());
		return settings;
	}

	private void testConnection() {
		PlanConnectionSettings settings = readSettingsFromFields();
		if (!settings.isTrust() && settings.getPassword().isEmpty()) {
			JOptionPane.showMessageDialog(this, "Enter a password, or choose Trust / empty password.",
					"Test Connection", JOptionPane.WARNING_MESSAGE);
			return;
		}
		testConnectionButton.setEnabled(false);
		okButton.setEnabled(false);
		SwingWorker<List<Object>, Void> worker = new SwingWorker<List<Object>, Void>() {
			@Override
			protected List<Object> doInBackground() {
				return Database.testPgConnection(settings.getHost(), settings.getPort(), settings.getDatabase(),
						settings.getUsername(), settings.getPassword());
			}

			@Override
			protected void done() {
				testConnectionButton.setEnabled(true);
				okButton.setEnabled(true);
				try {
					List<Object> result = get();
					boolean failed = result != null && !result.isEmpty() && Boolean.TRUE.equals(result.get(0));
					String error = result != null && result.size() > 1 && result.get(1) != null
							? String.valueOf(result.get(1))
							: "";
					if (failed) {
						JOptionPane.showMessageDialog(EditConnectionDialog.this, error,
								"Test Connection", JOptionPane.ERROR_MESSAGE);
					} else {
						JOptionPane.showMessageDialog(EditConnectionDialog.this, "Connected successfully.",
								"Test Connection", JOptionPane.INFORMATION_MESSAGE);
					}
				} catch (Exception ex) {
					JOptionPane.showMessageDialog(EditConnectionDialog.this,
							ex.getMessage() == null ? "Connection test failed." : ex.getMessage(),
							"Test Connection", JOptionPane.ERROR_MESSAGE);
				}
			}
		};
		worker.execute();
	}

	private void saveAndClose() {
		String requestedName = planNameField.getText() == null ? "" : planNameField.getText().trim();
		if (requestedName.isEmpty()) {
			JOptionPane.showMessageDialog(this, "Plan name cannot be empty.",
					forNewPlan ? "Add Plan" : "Edit Connection", JOptionPane.WARNING_MESSAGE);
			return;
		}

		FormPanel.FolderChoice folderChoice = (FormPanel.FolderChoice) folderCombo.getSelectedItem();
		Integer newFolderId = folderChoice == null ? null : folderChoice.getFolderId();
		PlanConnectionSettings settings = readSettingsFromFields();

		if (forNewPlan) {
			// Deferred create: the plan row is inserted only now, when the user confirms.
			// Cancel never reaches this point, so the database stays unchanged.
			Integer createdPlanId = formPanel.addPlanFromDialog(newFolderId, requestedName, settings);
			if (createdPlanId == null) {
				JOptionPane.showMessageDialog(this, "Could not add the plan to the database.", "Add Plan",
						JOptionPane.ERROR_MESSAGE);
				return;
			}
			accepted = true;
			dispose();
			return;
		}

		Database.updateExplainPlanConnection(planId, settings);

		if (!Objects.equals(newFolderId, initialFolderId)) {
			formPanel.movePlanToFolder(planId, newFolderId);
		}
		String finalName = formPanel.renamePlanUnique(planId, requestedName);

		if (openSourcePanel != null) {
			openSourcePanel.applyConnectionSettings(settings);
			openSourcePanel.setPlanSourceFromQueryPlanNameField(finalName);
		}
		formPanel.refreshOpenPlanTabTitles(planId, finalName);

		accepted = true;
		dispose();
	}

	private void updateConnectByMode() {
		boolean hostMode = connectByHostRadio.isSelected();
		hostField.setEnabled(hostMode);
		portField.setEnabled(hostMode);
		databaseField.setEnabled(hostMode);
		jdbcUrlField.setEnabled(!hostMode);
		if (hostMode) {
			syncJdbcUrlFromHostFields();
		}
	}

	private void updateAuthenticationMode() {
		boolean trust = PlanSourcePanel.AUTH_TRUST.equals(authTypeCombo.getSelectedItem());
		passwordField.setEnabled(!trust);
		rememberPasswordCheckbox.setEnabled(!trust);
		if (trust) {
			passwordField.setText("");
			rememberPasswordCheckbox.setSelected(false);
		}
	}

	private void syncJdbcUrlFromHostFields() {
		if (syncingConnectionFields || connectByUrlRadio.isSelected()) {
			return;
		}
		syncingConnectionFields = true;
		try {
			String host = text(hostField);
			String port = text(portField);
			String database = text(databaseField);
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
		PlanConnectionSettings probe = new PlanConnectionSettings();
		if (!probe.applyJdbcUrl(text(jdbcUrlField))) {
			return;
		}
		syncingConnectionFields = true;
		try {
			hostField.setText(probe.getHost());
			portField.setText(probe.getPort());
			databaseField.setText(probe.getDatabase());
		} finally {
			syncingConnectionFields = false;
		}
	}

	private static String text(JTextField field) {
		return field.getText() == null ? "" : field.getText().trim();
	}

	private static JLabel sectionLabel(String text) {
		JLabel label = new JLabel(text);
		label.setFont(label.getFont().deriveFont(Font.BOLD));
		return label;
	}

	private static GridBagConstraints labelGbc(int x, int y) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = x;
		gbc.gridy = y;
		gbc.anchor = GridBagConstraints.EAST;
		gbc.insets = new Insets(4, 8, 4, 8);
		return gbc;
	}

	private static GridBagConstraints fieldGbc(int x, int y, int width) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = x;
		gbc.gridy = y;
		gbc.gridwidth = width;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.weightx = 1.0;
		gbc.insets = new Insets(4, 0, 4, 8);
		return gbc;
	}

	private static GridBagConstraints sectionGbc(int y) {
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridy = y;
		gbc.gridwidth = 4;
		gbc.anchor = GridBagConstraints.WEST;
		gbc.insets = new Insets(14, 8, 6, 8);
		return gbc;
	}
}
