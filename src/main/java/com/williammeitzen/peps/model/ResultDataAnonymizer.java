package com.williammeitzen.peps.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lazy, deterministic, format-preserving anonymizer for SQL SELECT result grid
 * column headers and cell values.
 */
public final class ResultDataAnonymizer {

	public static final class Options {
		public final boolean keepCaseSensitivity;
		public final boolean keepPunctuationAndWhitespace;
		public final boolean keepStringLength;
		public final boolean keepNumericLength;
		public final int preserveShortStringMaxLen;
		public final boolean preserveNulls;
		public final boolean preserveBooleans;
		public final boolean anonymizeDates;
		public final boolean anonymizeColumnHeaders;

		public Options(
				boolean keepCaseSensitivity,
				boolean keepPunctuationAndWhitespace,
				boolean keepStringLength,
				boolean keepNumericLength,
				int preserveShortStringMaxLen,
				boolean preserveNulls,
				boolean preserveBooleans,
				boolean anonymizeDates,
				boolean anonymizeColumnHeaders) {
			this.keepCaseSensitivity = keepCaseSensitivity;
			this.keepPunctuationAndWhitespace = keepPunctuationAndWhitespace;
			this.keepStringLength = keepStringLength;
			this.keepNumericLength = keepNumericLength;
			this.preserveShortStringMaxLen = Math.max(0, preserveShortStringMaxLen);
			this.preserveNulls = preserveNulls;
			this.preserveBooleans = preserveBooleans;
			this.anonymizeDates = anonymizeDates;
			this.anonymizeColumnHeaders = anonymizeColumnHeaders;
		}

		public static Options defaults() {
			return new Options(true, true, true, true, 3, true, true, true, true);
		}
	}

	private static final Pattern ISO_DATE_PREFIX =
			Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})([ T]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?)?$");
	private static final Pattern NUMERIC_PATTERN =
			Pattern.compile("^[+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+)$");

	private final Options options;
	private final long salt;
	private final int dateOffsetDays;
	private final Map<String, String> valueCache = new HashMap<>();
	private final Map<String, String> headerCache = new HashMap<>();
	private int nextFallbackCol = 1;
	private int nextValCounter = 1;
	private int nextNumCounter = 1;

	public ResultDataAnonymizer(Options options) {
		this(options, randomSalt(), randomNonZeroDayOffset());
	}

	/** Deterministic constructor for unit tests. */
	public ResultDataAnonymizer(Options options, long salt, int dateOffsetDays) {
		this.options = options != null ? options : Options.defaults();
		this.salt = salt;
		this.dateOffsetDays = dateOffsetDays == 0 ? 17 : dateOffsetDays;
	}

	public Options getOptions() {
		return options;
	}

	public int getDateOffsetDays() {
		return dateOffsetDays;
	}

	private static long randomSalt() {
		return new SecureRandom().nextLong();
	}

	private static int randomNonZeroDayOffset() {
		SecureRandom rng = new SecureRandom();
		int offset = 0;
		while (offset == 0) {
			offset = rng.nextInt(731) - 365; // -365..+365, non-zero
		}
		return offset;
	}

	/**
	 * Anonymize a result column header, preferring any identifier mapping already
	 * established by {@link PlanAnonymizer} for the SQL query.
	 */
	public String anonymizeHeader(String rawHeader, Map<String, String> sqlForwardMap) {
		if (!options.anonymizeColumnHeaders || rawHeader == null || rawHeader.isEmpty()) {
			return rawHeader;
		}
		String cached = headerCache.get(rawHeader);
		if (cached != null) {
			return cached;
		}
		String mapped = null;
		if (sqlForwardMap != null && !sqlForwardMap.isEmpty()) {
			mapped = sqlForwardMap.get(rawHeader);
			if (mapped == null) {
				String lower = rawHeader.toLowerCase(Locale.ROOT);
				for (Map.Entry<String, String> e : sqlForwardMap.entrySet()) {
					if (e.getKey() != null && e.getKey().toLowerCase(Locale.ROOT).equals(lower)) {
						mapped = e.getValue();
						break;
					}
				}
			}
		}
		if (mapped == null || mapped.isBlank()) {
			mapped = "col_" + (nextFallbackCol++);
		}
		headerCache.put(rawHeader, mapped);
		return mapped;
	}

	/** Lazily anonymize a single cell value (cached for O(1) repaints and consistent copy). */
	public String anonymizeValue(String rawValue) {
		if (rawValue == null) {
			return options.preserveNulls ? null : "null_val";
		}
		if (rawValue.isEmpty()) {
			return "";
		}
		if (options.preserveBooleans && isBooleanLiteral(rawValue)) {
			return rawValue;
		}
		String cached = valueCache.get(rawValue);
		if (cached != null) {
			return cached;
		}

		String result;
		if (options.anonymizeDates) {
			String shifted = tryShiftIsoDate(rawValue);
			if (shifted != null) {
				valueCache.put(rawValue, shifted);
				return shifted;
			}
		}

		if (NUMERIC_PATTERN.matcher(rawValue).matches()) {
			result = anonymizeNumber(rawValue);
		} else {
			result = anonymizeString(rawValue);
		}
		valueCache.put(rawValue, result);
		return result;
	}

	private static boolean isBooleanLiteral(String s) {
		return "true".equalsIgnoreCase(s)
				|| "false".equalsIgnoreCase(s)
				|| "t".equalsIgnoreCase(s)
				|| "f".equalsIgnoreCase(s);
	}

	private String tryShiftIsoDate(String raw) {
		Matcher m = ISO_DATE_PREFIX.matcher(raw);
		if (!m.matches()) {
			return null;
		}
		try {
			LocalDate date = LocalDate.parse(m.group(1));
			LocalDate shifted = date.plusDays(dateOffsetDays);
			String suffix = m.group(2);
			return suffix == null ? shifted.toString() : shifted.toString() + suffix;
		} catch (DateTimeParseException ex) {
			return null;
		}
	}

	private String anonymizeNumber(String raw) {
		if (!options.keepNumericLength) {
			return String.valueOf(nextNumCounter++);
		}
		byte[] seed = sha256(salt + ":num:" + raw);
		StringBuilder sb = new StringBuilder(raw.length());
		boolean firstDigitSeen = false;
		int seedIdx = 0;
		for (int i = 0; i < raw.length(); i++) {
			char ch = raw.charAt(i);
			if (ch >= '0' && ch <= '9') {
				int b = seed[seedIdx % seed.length] & 0xFF;
				seedIdx++;
				if (!firstDigitSeen) {
					firstDigitSeen = true;
					// Keep non-zero leading digit non-zero so numeric length is preserved.
					if (ch == '0' && (i + 1 == raw.length() || raw.charAt(i + 1) == '.')) {
						sb.append('0');
					} else {
						sb.append((char) ('1' + (b % 9)));
					}
				} else {
					sb.append((char) ('0' + (b % 10)));
				}
			} else {
				sb.append(ch);
			}
		}
		return sb.toString();
	}

	private String anonymizeString(String raw) {
		if (options.preserveShortStringMaxLen > 0 && raw.length() <= options.preserveShortStringMaxLen) {
			return raw;
		}
		if (!options.keepStringLength) {
			return "val_" + (nextValCounter++);
		}
		byte[] seed = sha256(salt + ":str:" + raw);
		StringBuilder sb = new StringBuilder(raw.length());
		int seedIdx = 0;
		for (int i = 0; i < raw.length(); i++) {
			char ch = raw.charAt(i);
			int b = seed[seedIdx % seed.length] & 0xFF;
			if (ch >= 'A' && ch <= 'Z') {
				seedIdx++;
				char base = options.keepCaseSensitivity ? 'A' : 'a';
				sb.append((char) (base + (b % 26)));
			} else if (ch >= 'a' && ch <= 'z') {
				seedIdx++;
				sb.append((char) ('a' + (b % 26)));
			} else if (ch >= '0' && ch <= '9') {
				seedIdx++;
				sb.append((char) ('0' + (b % 10)));
			} else if (Character.isLetter(ch)) {
				seedIdx++;
				char base = (options.keepCaseSensitivity && Character.isUpperCase(ch)) ? 'A' : 'a';
				sb.append((char) (base + (b % 26)));
			} else if (options.keepPunctuationAndWhitespace) {
				sb.append(ch);
			} else {
				seedIdx++;
				sb.append((char) ('a' + (b % 26)));
			}
		}
		return sb.toString();
	}

	private static byte[] sha256(String input) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			return md.digest(input.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			return input.getBytes(StandardCharsets.UTF_8);
		}
	}
}
