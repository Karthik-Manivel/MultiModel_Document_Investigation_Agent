package com.documind.retrieval;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic query/document normalization: Unicode folding, lower-casing, stop-word removal and light suffix
 * stemming, so that e.g. "migrated", "migrating" and "migration" share a term.
 */
public final class TextAnalyzer {

	private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+");

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

	private static final Set<String> STOP_WORDS = Set.of("a", "about", "above", "after", "again", "all", "also", "am",
			"an", "and", "any", "are", "as", "at", "be", "because", "been", "before", "being", "between", "both", "but",
			"by", "can", "could", "did", "do", "does", "doing", "during", "each", "few", "for", "from", "further", "had",
			"has", "have", "having", "he", "her", "here", "hers", "him", "his", "how", "i", "if", "in", "into", "is",
			"it", "its", "itself", "just", "me", "more", "most", "my", "no", "nor", "not", "of", "off", "on", "once",
			"only", "or", "other", "our", "ours", "out", "over", "own", "same", "she", "should", "so", "some", "such",
			"than", "that", "the", "their", "theirs", "them", "then", "there", "these", "they", "this", "those",
			"through", "to", "too", "under", "until", "up", "very", "was", "we", "were", "what", "when", "where",
			"which", "while", "who", "whom", "why", "will", "with", "would", "you", "your", "yours", "s", "t", "may",
			"might", "must", "shall", "upon", "via", "within", "without", "investigate", "investigation");

	private TextAnalyzer() {
	}

	public static List<String> tokenize(String text) {
		if (text == null || text.isBlank()) {
			return List.of();
		}
		String folded = DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD))
			.replaceAll("")
			.toLowerCase(Locale.ROOT);
		Matcher matcher = TOKEN.matcher(folded);
		List<String> tokens = new ArrayList<>();
		while (matcher.find()) {
			String token = matcher.group();
			if (STOP_WORDS.contains(token) || (token.length() < 2 && !Character.isDigit(token.charAt(0)))) {
				continue;
			}
			tokens.add(stem(token));
		}
		return tokens;
	}

	static String stem(String token) {
		if (token.chars().allMatch(Character::isDigit) || token.length() <= 3) {
			return token;
		}
		String t = token;
		if (t.endsWith("ies") && t.length() > 4) {
			t = t.substring(0, t.length() - 3) + "y";
		}
		else if (t.endsWith("sses")) {
			t = t.substring(0, t.length() - 2);
		}
		else if (t.endsWith("s") && !t.endsWith("ss") && !t.endsWith("us") && !t.endsWith("is")) {
			t = t.substring(0, t.length() - 1);
		}
		if (t.length() > 5 && t.endsWith("ing")) {
			t = t.substring(0, t.length() - 3);
		}
		else if (t.length() > 4 && t.endsWith("ed")) {
			t = t.substring(0, t.length() - 2);
		}
		if (t.length() > 6 && t.endsWith("al")) {
			t = t.substring(0, t.length() - 2);
		}
		if (t.length() > 6 && t.endsWith("ation")) {
			t = t.substring(0, t.length() - 5) + "at";
		}
		else if (t.length() > 6 && t.endsWith("ion")) {
			t = t.substring(0, t.length() - 3);
		}
		if (t.length() > 4 && t.endsWith("e")) {
			t = t.substring(0, t.length() - 1);
		}
		return t;
	}

}
