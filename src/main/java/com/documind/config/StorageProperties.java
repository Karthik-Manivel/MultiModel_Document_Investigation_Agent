package com.documind.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * @param directory where uploaded files are stored
 * @param maxFileSize upload limit (keep spring.servlet.multipart.max-file-size in sync; application.yml does)
 * @param reindexOnStartup re-ingest files found in {@code directory} at startup (metadata and index are in memory)
 * @param maxExtractedCharacters extraction stops after this many characters to bound memory use
 */
@Validated
@ConfigurationProperties(prefix = "documind.storage")
public record StorageProperties(
		@NotBlank @DefaultValue("./data/uploads") String directory,
		@NotNull @DefaultValue("20MB") DataSize maxFileSize,
		@DefaultValue("true") boolean reindexOnStartup,
		@Min(1000) @DefaultValue("5000000") int maxExtractedCharacters) {
}
