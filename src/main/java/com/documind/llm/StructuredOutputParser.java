package com.documind.llm;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

import com.documind.exception.LlmResponseFormatException;
import com.documind.util.TextUtils;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * Converts raw LLM text into a typed object: strips Markdown code fences and surrounding prose, parses JSON leniently
 * (unknown fields ignored, case-insensitive enums) and then validates the result with Bean Validation. Any failure is
 * a retryable {@link LlmResponseFormatException}.
 */
@Component
public class StructuredOutputParser {

	private static final int SNIPPET_CHARS = 300;

	private final JsonMapper mapper = JsonMapper.builder()
		.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
		.enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
		.enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
		.enable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
		.build();

	private final Validator validator;

	public StructuredOutputParser(Validator validator) {
		this.validator = validator;
	}

	public <T> T parse(String operation, String rawText, Class<T> type) {
		if (TextUtils.isBlank(rawText)) {
			throw new LlmResponseFormatException("LLM returned an empty response for '" + operation + "'", List.of(),
					null);
		}
		String json = extractJson(rawText);
		if (json == null) {
			throw new LlmResponseFormatException("LLM response for '" + operation + "' contains no JSON object",
					List.of("response starts with: " + TextUtils.truncate(TextUtils.singleLine(rawText),
							SNIPPET_CHARS)),
					null);
		}
		T value;
		try {
			value = mapper.readValue(json, type);
		}
		catch (JacksonException ex) {
			throw new LlmResponseFormatException("LLM response for '" + operation + "' is not valid JSON for "
					+ type.getSimpleName(), List.of(TextUtils.truncate(ex.getOriginalMessage(), SNIPPET_CHARS)), ex);
		}
		if (value == null) {
			throw new LlmResponseFormatException("LLM response for '" + operation + "' was JSON null", List.of(), null);
		}
		Set<ConstraintViolation<T>> violations = validator.validate(value);
		if (!violations.isEmpty()) {
			List<String> details = violations.stream()
				.sorted(Comparator.comparing(v -> v.getPropertyPath().toString()))
				.map(v -> v.getPropertyPath() + ": " + v.getMessage())
				.toList();
			throw new LlmResponseFormatException("LLM response for '" + operation + "' violates the "
					+ type.getSimpleName() + " schema", details, null);
		}
		return value;
	}

	static String extractJson(String rawText) {
		String text = rawText.strip();
		if (text.startsWith("```")) {
			int firstNewline = text.indexOf('\n');
			text = firstNewline < 0 ? "" : text.substring(firstNewline + 1);
			int fence = text.lastIndexOf("```");
			if (fence >= 0) {
				text = text.substring(0, fence);
			}
		}
		int start = text.indexOf('{');
		int end = text.lastIndexOf('}');
		return start >= 0 && end > start ? text.substring(start, end + 1) : null;
	}

}
