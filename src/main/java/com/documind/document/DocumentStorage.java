package com.documind.document;

import com.documind.config.StorageProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stores uploaded files on the local filesystem as {@code <documentId>__<sanitized filename>}.
 */
@Component
public class DocumentStorage {

	private static final Logger log = LoggerFactory.getLogger(DocumentStorage.class);

	private static final String SEPARATOR = "__";

	private static final Pattern STORED_NAME = Pattern.compile("(doc-[a-z0-9]+)" + SEPARATOR + "(.+)");

	private final Path root;

	public record StoredFile(String documentId, String filename, Path path) {
	}

	public DocumentStorage(StorageProperties properties) {
		this.root = Path.of(properties.directory()).toAbsolutePath().normalize();
		try {
			Files.createDirectories(root);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot create document storage directory " + root, ex);
		}
		log.info("Document storage directory: {}", root);
	}

	public Path store(String documentId, String filename, byte[] content) {
		Path target = root.resolve(documentId + SEPARATOR + sanitizeFilename(filename)).normalize();
		if (!target.startsWith(root)) {
			throw new IllegalArgumentException("Resolved storage path escapes the storage directory");
		}
		try {
			return Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Failed to store document " + documentId, ex);
		}
	}

	public void delete(Path path) {
		if (path == null) {
			return;
		}
		try {
			Files.deleteIfExists(path);
		}
		catch (IOException ex) {
			log.warn("Failed to delete stored file {}: {}", path.getFileName(), ex.getMessage());
		}
	}

	public List<StoredFile> listStoredFiles() {
		try (Stream<Path> files = Files.list(root)) {
			return files.filter(Files::isRegularFile).map(this::toStoredFile).flatMap(Stream::ofNullable).sorted(
					(a, b) -> a.path().getFileName().compareTo(b.path().getFileName())).toList();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Failed to list document storage directory", ex);
		}
	}

	private StoredFile toStoredFile(Path path) {
		Matcher matcher = STORED_NAME.matcher(path.getFileName().toString());
		return matcher.matches() ? new StoredFile(matcher.group(1), matcher.group(2), path) : null;
	}

	/** Keeps only the base name and a safe character set, preventing path traversal through the upload name. */
	public static String sanitizeFilename(String originalFilename) {
		String name = originalFilename == null ? "" : originalFilename;
		name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
		name = name.replaceAll("[^A-Za-z0-9._ -]", "_").replaceAll("^[. ]+", "").strip();
		if (name.length() > 200) {
			name = name.substring(name.length() - 200);
		}
		return name.isEmpty() ? "document" : name;
	}

}
