package com.documind.llm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Loads prompt templates from {@code classpath:prompts/<name>.md} and substitutes {@code {{variable}}} placeholders.
 * Missing variables fail fast instead of silently sending a broken prompt.
 */
@Component
public class PromptTemplateFactory {

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-zA-Z0-9_]+)}}");

	private final Map<String, String> cache = new ConcurrentHashMap<>();

	public String render(String templateName, Map<String, ?> variables) {
		String template = cache.computeIfAbsent(templateName, PromptTemplateFactory::load);
		Matcher matcher = PLACEHOLDER.matcher(template);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			String name = matcher.group(1);
			if (!variables.containsKey(name)) {
				throw new IllegalStateException("Prompt template '" + templateName + "' requires variable '" + name
						+ "'");
			}
			Object value = variables.get(name);
			matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value.toString()));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	private static String load(String templateName) {
		ClassPathResource resource = new ClassPathResource("prompts/" + templateName + ".md");
		try {
			return resource.getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Prompt template not found: prompts/" + templateName + ".md", ex);
		}
	}

}
