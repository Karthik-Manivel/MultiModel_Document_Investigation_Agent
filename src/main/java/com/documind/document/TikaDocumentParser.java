package com.documind.document;

import com.documind.config.StorageProperties;
import com.documind.exception.DocumentProcessingException;
import com.documind.model.document.ExtractedDocument;
import com.documind.model.document.PageContent;
import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.tika.Tika;
import org.apache.tika.exception.EncryptedDocumentException;
import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.HttpHeaders;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.stereotype.Component;
import org.xml.sax.SAXException;

@Component
public class TikaDocumentParser implements DocumentParser {

	private final Tika detector = new Tika();

	private final AutoDetectParser parser = new AutoDetectParser();

	private final int maxCharacters;

	public TikaDocumentParser(StorageProperties storageProperties) {
		this.maxCharacters = storageProperties.maxExtractedCharacters();
	}

	@Override
	public String detectContentType(byte[] content, String filename) {
		return detector.detect(content, filename);
	}

	@Override
	public ExtractedDocument parse(byte[] content, String filename) {
		Metadata metadata = new Metadata();
		metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, filename);
		PageAwareContentHandler pageHandler = new PageAwareContentHandler(maxCharacters);
		try (TikaInputStream stream = TikaInputStream.get(content)) {
			parser.parse(stream, new BodyContentHandler(pageHandler), metadata, new ParseContext());
		}
		catch (EncryptedDocumentException ex) {
			throw new DocumentProcessingException("Document '" + filename + "' is encrypted or password protected", ex);
		}
		catch (IOException | SAXException | TikaException ex) {
			throw new DocumentProcessingException("Text extraction failed for '" + filename + "': " + ex.getMessage(),
					ex);
		}
		List<PageContent> pages = pageHandler.pages();
		String text = pages.stream().map(PageContent::text).filter(t -> !t.isBlank()).collect(Collectors.joining("\n\n"));
		String contentType = metadata.get(HttpHeaders.CONTENT_TYPE);
		return new ExtractedDocument(contentType != null ? contentType : detectContentType(content, filename), text,
				pages, pageHandler.paginated(), pageHandler.truncated());
	}

}
