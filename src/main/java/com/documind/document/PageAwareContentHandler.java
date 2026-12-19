package com.documind.document;

import com.documind.model.document.PageContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Collects XHTML text emitted by Tika and splits it on {@code <div class="page">} markers, which Tika emits for
 * paginated formats such as PDF. Formats without page markers yield a single page with an unknown page number.
 */
final class PageAwareContentHandler extends DefaultHandler {

	private static final Set<String> BLOCK_ELEMENTS = Set.of("p", "div", "li", "tr", "br", "table", "ul", "ol",
			"blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6");

	private final int maxCharacters;

	private final List<StringBuilder> completedPages = new ArrayList<>();

	private StringBuilder preamble = new StringBuilder();

	private StringBuilder current = preamble;

	private boolean paginated;

	private int totalCharacters;

	private boolean truncated;

	PageAwareContentHandler(int maxCharacters) {
		this.maxCharacters = maxCharacters;
	}

	@Override
	public void startElement(String uri, String localName, String qName, Attributes attributes) {
		String name = elementName(localName, qName);
		if ("div".equals(name) && "page".equals(attributes.getValue("class"))) {
			if (paginated) {
				completedPages.add(current);
			}
			paginated = true;
			current = new StringBuilder();
			return;
		}
		if (BLOCK_ELEMENTS.contains(name)) {
			append("\n");
		}
	}

	@Override
	public void endElement(String uri, String localName, String qName) {
		if (BLOCK_ELEMENTS.contains(elementName(localName, qName))) {
			append("\n");
		}
	}

	@Override
	public void characters(char[] ch, int start, int length) {
		append(new String(ch, start, length));
	}

	@Override
	public void ignorableWhitespace(char[] ch, int start, int length) {
		append(new String(ch, start, length));
	}

	private void append(String text) {
		if (truncated) {
			return;
		}
		int remaining = maxCharacters - totalCharacters;
		if (text.length() > remaining) {
			current.append(text, 0, Math.max(0, remaining));
			totalCharacters = maxCharacters;
			truncated = true;
			return;
		}
		current.append(text);
		totalCharacters += text.length();
	}

	boolean truncated() {
		return truncated;
	}

	boolean paginated() {
		return paginated;
	}

	List<PageContent> pages() {
		if (!paginated) {
			return List.of(new PageContent(null, clean(current.toString())));
		}
		List<StringBuilder> all = new ArrayList<>(completedPages);
		all.add(current);
		List<PageContent> pages = new ArrayList<>(all.size());
		for (int i = 0; i < all.size(); i++) {
			String text = all.get(i).toString();
			if (i == 0 && !preamble.isEmpty()) {
				text = preamble + "\n" + text;
			}
			pages.add(new PageContent(i + 1, clean(text)));
		}
		return pages;
	}

	private static String elementName(String localName, String qName) {
		return localName == null || localName.isEmpty() ? qName : localName;
	}

	static String clean(String text) {
		return text.replace("\u0000", "")
			.replace("\r\n", "\n")
			.replace('\r', '\n')
			.replaceAll("[\\t\\x0B\\f\\u00A0 ]+", " ")
			.replaceAll(" *\n *", "\n")
			.replaceAll("\n{3,}", "\n\n")
			.strip();
	}

}
