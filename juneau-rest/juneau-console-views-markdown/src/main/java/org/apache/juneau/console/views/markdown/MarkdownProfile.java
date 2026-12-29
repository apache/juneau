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

/**
 * The markdown subset a {@link CommonmarkMarkdownRenderer} accepts.
 *
 * <p>
 * {@link #DOCUMENT} is the full renderer used for documents such as runbooks and guides.  {@link #NOTES} is a small
 * subset for short user-typed text such as a note on a timeline: paragraphs, bullet and numbered lists, bold,
 * italics and links.  Everything else the source contains is shown as text.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	MarkdownRenderer <jv>notes</jv> = <jk>new</jk> CommonmarkMarkdownRenderer(MarkdownProfile.<jsf>NOTES</jsf>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link CommonmarkMarkdownRenderer#CommonmarkMarkdownRenderer(MarkdownProfile)}
 * </ul>
 */
public enum MarkdownProfile {

	/**
	 * Full markdown: headings, quotes, code, tables and images, with raw HTML escaped and unsafe URLs stripped.
	 *
	 * <p>
	 * This is the profile of the no-argument {@link CommonmarkMarkdownRenderer} constructor.
	 */
	DOCUMENT,

	/**
	 * A short-text subset: paragraphs, bullet and numbered lists, bold, italics and links.
	 *
	 * <p>
	 * Headings, block quotes, code blocks, tables, thematic breaks and raw HTML come out as escaped text, and an image
	 * is replaced by its alt text.  Every link opens in a new tab with {@code rel="noopener noreferrer"}.  A source
	 * longer than {@link CommonmarkMarkdownRenderer#NOTES_MAX_LENGTH} characters is refused.
	 */
	NOTES
}
