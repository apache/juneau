/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.juneau.console.views.markdown;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.Image;
import org.commonmark.node.ListBlock;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.AttributeProvider;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * The default {@link MarkdownRenderer} implementation: a thin wrapper around
 * <a class="doclink" href="https://github.com/commonmark/commonmark-java">commonmark-java</a> with the GFM tables
 * extension enabled, HTML-escaped raw markup, and URL allowlisting on {@code <a href>} / {@code <img src>}.
 *
 * <p>
 * The GFM tables extension is on by default because real-world documents (runbooks, onboarding guides, skills)
 * routinely use pipe tables, and core CommonMark renders them as paragraphs of literal pipes.
 *
 * <p>
 * Raw HTML in the markdown source is escaped ({@code escapeHtml(true)}), so a {@code <script>} or
 * {@code <img onerror>} in a {@code SKILL.md} becomes visible text, not an element.  Link and image URLs are
 * restricted to {@code http}/{@code https}/{@code mailto}, fragments, and scheme-less relative paths;
 * {@code javascript:}, {@code data:}, and {@code vbscript:} are stripped.
 *
 * <p>
 * commonmark-java's {@link Parser} and {@link HtmlRenderer} are immutable and thread-safe once built, so a single
 * instance of this class is safe to share across threads and reuse for every render.
 *
 * <p>
 * A renderer built with {@link MarkdownProfile#NOTES} accepts only a small subset (see {@link MarkdownProfile}), for
 * short user-typed text.
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link MarkdownRenderer}
 * 	<li class='jc'>{@link MarkdownProfile}
 * 	<li class='link'><a class="doclink" href="https://github.github.com/gfm/#tables-extension-">GFM tables extension</a>
 * </ul>
 */
public class CommonmarkMarkdownRenderer implements MarkdownRenderer {

	/** The longest source, in characters, that a {@link MarkdownProfile#NOTES} renderer accepts. */
	public static final int NOTES_MAX_LENGTH = 8000;

	private final MarkdownProfile profile;
	private final Parser parser;
	private final HtmlRenderer renderer;

	/**
	 * Constructor.
	 *
	 * <p>
	 * Builds a parser/renderer pair with the GFM tables extension enabled, raw HTML escaped, and unsafe URLs
	 * stripped.  Same as {@link #CommonmarkMarkdownRenderer(MarkdownProfile) new CommonmarkMarkdownRenderer(MarkdownProfile.DOCUMENT)}.
	 */
	public CommonmarkMarkdownRenderer() {
		this(MarkdownProfile.DOCUMENT);
	}

	/**
	 * Constructor.
	 *
	 * <p>
	 * {@link MarkdownProfile#DOCUMENT} builds the full renderer.  {@link MarkdownProfile#NOTES} builds the short-text
	 * subset: only paragraphs and lists are block-level, there is no tables extension, images become their alt text,
	 * every link opens in a new tab, and the source may not be longer than {@link #NOTES_MAX_LENGTH} characters.
	 *
	 * @param profile The profile.  Must not be <jk>null</jk>.
	 * @throws IllegalArgumentException If <jv>profile</jv> is <jk>null</jk>.
	 */
	public CommonmarkMarkdownRenderer(MarkdownProfile profile) {
		if (profile == null)
			throw iaex("Markdown profile must not be null.");
		this.profile = profile;
		if (profile == MarkdownProfile.NOTES) {
			parser = Parser.builder().enabledBlockTypes(Set.of(ListBlock.class)).build();
			renderer = HtmlRenderer.builder()
				.escapeHtml(true)
				.attributeProviderFactory(ctx -> new NotesAttributeProvider())
				.build();
		} else {
			List<Extension> extensions = List.of(TablesExtension.create());
			parser = Parser.builder().extensions(extensions).build();
			renderer = HtmlRenderer.builder()
				.extensions(extensions)
				.escapeHtml(true)
				.attributeProviderFactory(ctx -> new SafeUrlAttributeProvider())
				.build();
		}
	}

	@Override /* MarkdownRenderer */
	public String toHtml(String markdown) {
		if (markdown == null)
			throw iaex("Markdown source must not be null.");
		if (profile == MarkdownProfile.NOTES) {
			if (markdown.length() > NOTES_MAX_LENGTH)
				throw iaex("Markdown source is %s characters; the notes profile accepts at most %s.", markdown.length(), NOTES_MAX_LENGTH);
			var doc = parser.parse(markdown);
			doc.accept(new ImageToAltText());
			return renderer.render(doc);
		}
		return renderer.render(parser.parse(markdown));
	}

	/**
	 * Whether {@code url} is safe to emit as an {@code href} or {@code src}: {@code http}/{@code https}/
	 * {@code mailto}, a fragment, a same-origin path (not protocol-relative), or a scheme-less relative URL.
	 *
	 * @param url The candidate URL.  May be <jk>null</jk>.
	 * @return <jk>true</jk> if the URL may be copied onto an element.
	 */
	public static boolean isSafeUrl(String url) {
		if (ib(url))
			return false;
		var t = url.trim();
		var lower = t.toLowerCase(Locale.ROOT);
		if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:"))
			return false;
		if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:"))
			return true;
		if (t.startsWith("//") || t.startsWith("/\\"))
			return false;
		if (t.charAt(0) == '#' || t.charAt(0) == '/')
			return true;
		return lower.indexOf(':') < 0;
	}

	private static final class SafeUrlAttributeProvider implements AttributeProvider {
		@Override
		public void setAttributes(Node node, String tagName, Map<String,String> attributes) {
			if (eq(tagName, "a") && attributes.containsKey("href") && ! isSafeUrl(attributes.get("href")))
				attributes.remove("href");
			if (eq(tagName, "img") && attributes.containsKey("src") && ! isSafeUrl(attributes.get("src")))
				attributes.remove("src");
		}
	}

	/** The {@link MarkdownProfile#NOTES} attribute provider: the URL checks of {@link SafeUrlAttributeProvider}, plus new-tab links. */
	private static final class NotesAttributeProvider implements AttributeProvider {
		private final SafeUrlAttributeProvider urls = new SafeUrlAttributeProvider();

		@Override
		public void setAttributes(Node node, String tagName, Map<String,String> attributes) {
			urls.setAttributes(node, tagName, attributes);
			if (eq(tagName, "a")) {
				attributes.put("rel", "noopener noreferrer");
				attributes.put("target", "_blank");
			}
		}
	}

	/** Replaces each image with the plain text of its alt text, so a note never loads a picture. */
	private static final class ImageToAltText extends AbstractVisitor {
		@Override
		public void visit(Image image) {
			var alt = new StringBuilder();
			image.accept(new AltCollector(alt));
			var text = new Text(alt.toString());
			image.insertBefore(text);
			image.unlink();
		}
	}

	/** Gathers the literal text under an image. */
	private static final class AltCollector extends AbstractVisitor {
		private final StringBuilder out;

		AltCollector(StringBuilder out) {
			this.out = out;
		}

		@Override
		public void visit(Text text) {
			out.append(text.getLiteral());
		}

		@Override
		public void visit(Code code) {
			out.append(code.getLiteral());
		}
	}
}
