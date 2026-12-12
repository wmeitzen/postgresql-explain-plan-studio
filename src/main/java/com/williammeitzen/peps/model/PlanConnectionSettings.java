package com.williammeitzen.peps.model;

/**
 * Per-plan connection fields stored on {@code explain_plans}. Kept as a value object so
 * Edit Connection (and a future shared-connections table) can read/write without depending
 * on Plan Source form widgets.
 */
public final class PlanConnectionSettings {

	public static final String AUTH_TYPE_PASSWORD = "password";
	public static final String AUTH_TYPE_TRUST = "trust";

	private String host = "";
	private String port = "5432";
	private String database = "";
	private String username = "";
	private String password = "";
	private boolean rememberPassword;
	private String authType = AUTH_TYPE_PASSWORD;

	public PlanConnectionSettings() {
	}

	public PlanConnectionSettings copy() {
		PlanConnectionSettings copy = new PlanConnectionSettings();
		copy.host = host;
		copy.port = port;
		copy.database = database;
		copy.username = username;
		copy.password = password;
		copy.rememberPassword = rememberPassword;
		copy.authType = authType;
		return copy;
	}

	public String getHost() {
		return host == null ? "" : host;
	}

	public void setHost(String host) {
		this.host = host == null ? "" : host;
	}

	public String getPort() {
		return port == null || port.isBlank() ? "5432" : port;
	}

	public void setPort(String port) {
		this.port = port == null || port.isBlank() ? "5432" : port.trim();
	}

	public String getDatabase() {
		return database == null ? "" : database;
	}

	public void setDatabase(String database) {
		this.database = database == null ? "" : database;
	}

	public String getUsername() {
		return username == null ? "" : username;
	}

	public void setUsername(String username) {
		this.username = username == null ? "" : username;
	}

	/** Empty when trust authentication is selected. */
	public String getPassword() {
		if (isTrust()) {
			return "";
		}
		return password == null ? "" : password;
	}

	public void setPassword(String password) {
		this.password = password == null ? "" : password;
	}

	public boolean isRememberPassword() {
		return !isTrust() && rememberPassword;
	}

	public void setRememberPassword(boolean rememberPassword) {
		this.rememberPassword = rememberPassword;
	}

	public String getAuthType() {
		return isTrust() ? AUTH_TYPE_TRUST : AUTH_TYPE_PASSWORD;
	}

	public void setAuthType(String authType) {
		if (authType != null && authType.equalsIgnoreCase(AUTH_TYPE_TRUST)) {
			this.authType = AUTH_TYPE_TRUST;
			this.password = "";
			this.rememberPassword = false;
		} else {
			this.authType = AUTH_TYPE_PASSWORD;
		}
	}

	public boolean isTrust() {
		return AUTH_TYPE_TRUST.equalsIgnoreCase(authType);
	}

	public String toJdbcUrl() {
		return "jdbc:postgresql://" + getHost() + ":" + getPort() + "/" + getDatabase();
	}

	/**
	 * Parse {@code jdbc:postgresql://host[:port]/database} into host/port/database.
	 * Returns false when the URL does not match.
	 */
	public boolean applyJdbcUrl(String jdbcUrl) {
		if (jdbcUrl == null) {
			return false;
		}
		java.util.regex.Matcher matcher = java.util.regex.Pattern
				.compile("(?i)^jdbc:postgresql://([^:/]+)(?::(\\d+))?/([^?]*)")
				.matcher(jdbcUrl.trim());
		if (!matcher.matches()) {
			return false;
		}
		setHost(matcher.group(1));
		String parsedPort = matcher.group(2);
		setPort(parsedPort == null || parsedPort.isBlank() ? "5432" : parsedPort);
		setDatabase(matcher.group(3) == null ? "" : matcher.group(3));
		return true;
	}
}
