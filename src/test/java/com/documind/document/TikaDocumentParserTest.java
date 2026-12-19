package com.documind.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.documind.config.StorageProperties;
import com.documind.model.document.ExtractedDocument;
import com.documind.model.document.PageContent;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import org.springframework.util.unit.DataSize;

class TikaDocumentParserTest {

	private final TikaDocumentParser parser = parser(5_000_000);

	@Test
	void plainTextHasSinglePageWithoutPageNumber() {
		byte[] content = "Quarterly report\n\nRevenue grew by 12 percent.".getBytes(StandardCharsets.UTF_8);

		ExtractedDocument doc = parser.parse(content, "report.txt");

		assertThat(doc.pageNumbersAvailable()).isFalse();
		assertThat(doc.truncated()).isFalse();
		assertThat(doc.pages()).singleElement().satisfies(page -> {
			assertThat(page.pageNumber()).isNull();
			assertThat(page.text()).contains("Quarterly report").contains("Revenue grew by 12 percent.");
		});
		assertThat(parser.detectContentType(content, "report.txt")).startsWith("text/plain");
	}

	@Test
	void docxTextIsExtractedWithoutPageNumbers() throws IOException {
		byte[] content = docx("Migration assessment", "Data consistency is the most significant risk.");

		ExtractedDocument doc = parser.parse(content, "assessment.docx");

		assertThat(doc.pageNumbersAvailable()).isFalse();
		assertThat(doc.text()).contains("Migration assessment").contains("Data consistency is the most significant risk.");
		assertThat(doc.pages()).extracting(PageContent::pageNumber).containsOnlyNulls();
		assertThat(SupportedDocumentFormat.DOCX.acceptsDetectedType(parser.detectContentType(content, "assessment.docx")))
			.isTrue();
	}

	@Test
	void pdfKeepsPageNumbersPerPage() throws IOException {
		byte[] content = pdf("Alpha statement on the first page", "Beta statement on the second page");

		ExtractedDocument doc = parser.parse(content, "two-pages.pdf");

		assertThat(doc.pageNumbersAvailable()).isTrue();
		assertThat(doc.pages()).extracting(PageContent::pageNumber).containsExactly(1, 2);
		assertThat(doc.pages().get(0).text()).contains("Alpha statement").doesNotContain("Beta statement");
		assertThat(doc.pages().get(1).text()).contains("Beta statement").doesNotContain("Alpha statement");
		assertThat(doc.detectedContentType()).isEqualTo("application/pdf");
	}

	@Test
	void extractionStopsAtConfiguredCharacterLimit() {
		TikaDocumentParser limited = parser(1000);
		byte[] content = "word ".repeat(1000).getBytes(StandardCharsets.UTF_8);

		ExtractedDocument doc = limited.parse(content, "long.txt");

		assertThat(doc.truncated()).isTrue();
		assertThat(doc.text().length()).isLessThanOrEqualTo(1000);
	}

	private static TikaDocumentParser parser(int maxCharacters) {
		return new TikaDocumentParser(new StorageProperties("unused", DataSize.ofMegabytes(20), false, maxCharacters));
	}

	/** Minimal WordprocessingML package (POI's full OOXML schemas are not on the classpath; Tika parses via SAX). */
	static byte[] docx(String... paragraphs) throws IOException {
		StringBuilder body = new StringBuilder();
		for (String text : paragraphs) {
			body.append("<w:p><w:r><w:t>").append(text).append("</w:t></w:r></w:p>");
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			entry(zip, "[Content_Types].xml", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
					<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
					<Default Extension="xml" ContentType="application/xml"/>
					<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
					</Types>""");
			entry(zip, "_rels/.rels", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
					<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
					</Relationships>""");
			entry(zip, "word/document.xml", """
					<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
					<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>%s</w:body></w:document>"""
				.formatted(body));
		}
		return out.toByteArray();
	}

	private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}

	static byte[] pdf(String... pageTexts) throws IOException {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
			for (String text : pageTexts) {
				PDPage page = new PDPage();
				document.addPage(page);
				try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
					stream.beginText();
					stream.setFont(font, 12);
					stream.newLineAtOffset(72, 700);
					stream.showText(text);
					stream.endText();
				}
			}
			document.save(out);
			return out.toByteArray();
		}
	}

}
