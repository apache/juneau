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
package org.apache.juneau.marshall.cp;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.FileUtils.*;
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.commons.utils.StringUtils.isEmpty;

import java.io.*;
import java.util.*;
import java.util.ResourceBundle.*;
import java.util.concurrent.*;
import java.util.regex.*;

import org.apache.juneau.commons.collections.*;
import org.apache.juneau.commons.io.*;

/**
 * Basic implementation of a {@link FileFinder}.
 *
 * <p>
 * Specialized behavior can be implemented by overridding the {@link #find(String, Locale)} method.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>public class</jk> MyFileFinder <jk>extends</jk> BasicFileFinder {
 * 		<ja>@Override</ja>
 * 		<jk>protected</jk> Optional&lt;InputStream&gt; find(String <jv>name</jv>, Locale <jv>locale</jv>) <jk>throws</jk> IOException {
 * 			<jc>// Do special handling or just call super.find().</jc>
 * 			<jk>return super</jk>.find(<jv>name</jv>, <jv>locale</jv>);
 * 		}
 * 	}
 * </p>
 *
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"resource" // Resource management handled externally
})
public class BasicFileFinder implements FileFinder {

	/** Maximum number of entries kept in each name cache; further names resolve without being cached. */
	static final int MAX_CACHED_NAMES = 1024;

	private static final ResourceBundle.Control RB_CONTROL = ResourceBundle.Control.getControl(Control.FORMAT_DEFAULT);

	// The name caches evict with CLOCK once MAX_CACHED_NAMES is reached; an evicted name is re-resolved from the roots on next use.
	private final Cache<String,LocalFile> files = newNameCache();
	private final Map<Locale,Cache<String,LocalFile>> localizedFiles = new ConcurrentHashMap<>();
	private final Map<String,LocalFile> resolvedFiles = new ConcurrentHashMap<>();

	private static Cache<String,LocalFile> newNameCache() {
		// Pinned explicitly: per-instance caches must not follow the global cache mode/logOnExit knobs.
		return Cache.of(String.class, LocalFile.class)
			.cacheMode(CacheMode.FULL)
			.maxSize(MAX_CACHED_NAMES)
			.clock()
			.logOnExit(false, "BasicFileFinder.names")
			.build();
	}

	private final LocalDir[] roots;
	private final long cachingLimit;
	private final int maxCachedLocales;
	private final Pattern[] include;
	private final Pattern[] exclude;
	private final String[] includePatterns;
	private final String[] excludePatterns;
	private final int hashCode;

	/**
	 * Builder-based constructor.
	 *
	 * @param builder The builder object.
	 */
	public BasicFileFinder(FileFinder.Builder builder) {
		this.roots = builder.roots.toArray(new LocalDir[builder.roots.size()]);
		this.cachingLimit = builder.cachingLimit;
		this.maxCachedLocales = builder.maxCachedLocales;
		this.include = builder.include;
		this.exclude = builder.exclude;
		this.includePatterns = l(include).stream().map(Pattern::pattern).toArray(String[]::new);
		this.excludePatterns = l(exclude).stream().map(Pattern::pattern).toArray(String[]::new);
		this.hashCode = h(getClass(), roots, cachingLimit, maxCachedLocales, includePatterns, excludePatterns);
	}

	/**
	 * Default constructor.
	 *
	 * <p>
	 * Can be used when providing a subclass that overrides the {@link #find(String, Locale)} method.
	 */
	protected BasicFileFinder() {
		this.roots = new LocalDir[0];
		this.cachingLimit = -1;
		this.maxCachedLocales = 32;
		this.include = new Pattern[0];
		this.exclude = new Pattern[0];
		this.includePatterns = new String[0];
		this.excludePatterns = new String[0];
		this.hashCode = h(getClass(), roots, cachingLimit, maxCachedLocales, includePatterns, excludePatterns);
	}

	@Override /* Overridden from Object */
	public boolean equals(Object o) {
		return o instanceof BasicFileFinder o2 && eq(this, o2, (x, y) -> eq(x.hashCode, y.hashCode) && eq(x.getClass(), y.getClass()) && eq(x.roots, y.roots) && eq(x.cachingLimit, y.cachingLimit) && eq(x.maxCachedLocales, y.maxCachedLocales)
			&& eq(x.includePatterns, y.includePatterns) && eq(x.excludePatterns, y.excludePatterns));
	}

	/** Returns the number of locales that currently have a name cache.  Package-private for tests. */
	int localeCacheSize() {
		return localizedFiles.size();
	}

	/** Returns <jk>true</jk> if the non-localized name cache holds the given name.  Package-private for tests. */
	boolean isNameCachedForTest(String name) {
		return files.containsKey(normalizeName(name));
	}

	/** Returns the number of entries in the non-localized name cache.  Package-private for tests. */
	int nameCacheSize() {
		return files.size();
	}

	@Override /* Overridden from FileFinder */
	public final Optional<InputStream> getStream(String name, Locale locale) throws IOException {
		return find(name, locale);
	}

	@Override /* Overridden from FileFinder */
	public Optional<String> getString(String name, Locale locale) throws IOException {
		return o(read(find(name, locale).orElse(null)));
	}

	@Override
	public int hashCode() {
		return hashCode;
	}

	protected FluentMap<String,Object> properties() {
		// @formatter:off
		return filteredBeanPropertyMap()
			.a("cachingLimit", cachingLimit)
			.a("class", cns(getClass()))
			.a("exclude", excludePatterns)
			.a("include", includePatterns)
			.a("roots", roots)
			.a("hashCode", hashCode);
		// @formatter:on
	}

	@Override /* Overridden from Object */
	public String toString() {
		return r(properties());
	}

	/**
	 * The main implementation method for finding files.
	 *
	 * <p>
	 * Subclasses can override this method to provide their own handling.
	 *
	 * @param name The resource name.
	 * 	See {@link Class#getResource(String)} for format.
	 * @param locale
	 * 	The locale of the resource to retrieve.
	 * 	<br>If <jk>null</jk>, won't look for localized file names.
	 * @return The resolved resource contents, or an empty {@link Optional} if the resource was not found.
	 * @throws IOException Thrown by underlying stream.
	 */
	@SuppressWarnings({
		"java:S135", // Nested root/candidate search needs both a skip and an early exit per level.
		"java:S3776", // Cognitive complexity acceptable for this specific logic
		"null" // Null handling verified by context or framework
	})
	protected Optional<InputStream> find(String name, Locale locale) throws IOException {
		name = normalizeName(name);

		if (isInvalidPath(name))
			return oe();

		// Per-locale caches are only kept for a bounded number of locales; other locales resolve without a name cache.
		Cache<String,LocalFile> fileCache = null;
		if (locale == null)
			fileCache = files;
		else if (localizedFiles.size() < maxCachedLocales || localizedFiles.containsKey(locale))
			fileCache = localizedFiles.computeIfAbsent(locale, x -> newNameCache());

		LocalFile lf = fileCache == null ? null : fileCache.get(name);

		if (lf == null) {
			List<String> candidateFileNames = getCandidateFileNames(name, locale);
			String found = null;
			var foundRoot = -1;
			var rootIndex = -1;
			for (LocalDir root : roots) {
				rootIndex++;
				for (var cfn : candidateFileNames) {
					// Locale-derived candidates are screened too; a traversal locale (e.g. "..", "..") must yield not-found.
					if (isInvalidPath(cfn))
						continue;
					lf = root.resolve(cfn);
					if (nn(lf)) {
						found = cfn;
						foundRoot = rootIndex;
						break;
					}
				}
				if (nn(lf))
					break;
			}

			if (nn(lf) && (isExcludedPath(found) || isIgnoredFile(lf.getName()) || isExcludedPath(lf.getRealName()) || isExcludedPath(roots[foundRoot].getRealRelativePath(lf))))
				lf = null;

			if (nn(lf)) {
				// Share one cached copy per resolved path regardless of how many locales resolve to it.
				var resolvedKey = foundRoot + ":" + found;
				var shared = resolvedFiles.get(resolvedKey);
				if (nn(shared))
					lf = shared;
				else if (resolvedFiles.size() < MAX_CACHED_NAMES) {
					var prior = resolvedFiles.putIfAbsent(resolvedKey, lf);
					if (nn(prior))
						lf = prior;
					else
						cacheIfSmall(lf);
				}
				if (nn(fileCache))
					fileCache.put(name, lf);
			}
		}

		return o(lf == null ? null : lf.read());
	}

	private void cacheIfSmall(LocalFile lf) throws IOException {
		if (cachingLimit >= 0) {
			long size = lf.size();
			if (size > 0 && size <= cachingLimit)
				lf.cache();
		}
	}

	/**
	 * Returns the candidate file names for the specified file name in the specified locale.
	 *
	 * <p>
	 * For example, if looking for the <js>"MyResource.txt"</js> file in the Japanese locale, the iterator will return
	 * names in the following order:
	 * <ol>
	 * 	<li><js>"MyResource_ja_JP.txt"</js>
	 * 	<li><js>"MyResource_ja.txt"</js>
	 * 	<li><js>"MyResource.txt"</js>
	 * </ol>
	 *
	 * <p>
	 * If the locale is <jk>null</jk>, then it will only return <js>"MyResource.txt"</js>.
	 *
	 * @param fileName The name of the file to get candidate file names on.
	 * @param locale
	 * 	The locale.
	 * 	<br>If <jk>null</jk>, won't look for localized file names.
	 * @return An iterator of file names to look at.
	 */
	protected List<String> getCandidateFileNames(String fileName, Locale locale) {

		if (locale == null)
			return Collections.singletonList(fileName);

		var list = new ArrayList<String>();
		var baseName = getBaseName(fileName);
		var ext = getFileExtension(fileName);

		getCandidateLocales(locale).forEach(x -> {
			var ls = x.toString();
			if (ls.isEmpty())
				list.add(fileName);
			else {
				list.add(baseName + "_" + ls + (ext.isEmpty() ? "" : ('.' + ext)));
				list.add(ls.replace('_', '/') + '/' + fileName);
			}
		});

		return list;
	}

	/**
	 * Returns the candidate locales for the specified locale.
	 *
	 * <p>
	 * For example, if <c>locale</c> is <js>"ja_JP"</js>, then this method will return:
	 * <ol>
	 * 	<li><js>"ja_JP"</js>
	 * 	<li><js>"ja"</js>
	 * 	<li><js>""</js>
	 * </ol>
	 *
	 * @param locale The locale to get the list of candidate locales for.
	 * @return The list of candidate locales.
	 */
	protected List<Locale> getCandidateLocales(Locale locale) {
		return RB_CONTROL.getCandidateLocales("", locale);
	}

	/**
	 * Returns <jk>true</jk> if the file should be ignored based on file name.
	 *
	 * @param name The name to check.
	 * @return <jk>true</jk> if the file should be ignored.
	 */
	protected boolean isIgnoredFile(String name) {
		for (var p : exclude)
			if (p.matcher(name).matches())
				return true;
		for (var p : include)
			if (p.matcher(name).matches())
				return false;
		return true;
	}

	/**
	 * Normalizes a resource name so equivalent spellings share one cache key and one exclude-pattern evaluation.
	 *
	 * <p>
	 * Backslashes are treated as separators, and empty and <js>"."</js> path segments are removed.
	 */
	private static String normalizeName(String name) {
		var n = trimSlashesAndSpaces(name);
		if (n == null || (n.indexOf('\\') < 0 && ! n.contains("//") && ! n.contains("./") && ! n.endsWith("/.") && ! n.equals(".")))
			return n;
		var sb = new StringBuilder();
		for (var seg : n.replace('\\', '/').split("/")) {
			if (seg.isEmpty() || seg.equals("."))
				continue;
			if (! sb.isEmpty())
				sb.append('/');
			sb.append(seg);
		}
		return sb.toString();
	}

	/** Returns <jk>true</jk> if an exclude pattern matches the full relative path. */
	private boolean isExcludedPath(String path) {
		if (path == null)
			return false;
		for (var p : exclude)
			if (p.matcher(path).matches())
				return true;
		return false;
	}

	/**
	 * Checks for path malformations such as use of <js>".."</js> which can be used to open up security holes.
	 *
	 * <p>
	 * Default implementation returns <jk>true</jk> if the path is any of the following:
	 * <ul>
	 * 	<li>Is blank or <jk>null</jk>.
	 * 	<li>Contains <js>".."</js> (to prevent traversing out of working directory).
	 * 	<li>Contains <js>"%"</js> (to prevent URI trickery).
	 * </ul>
	 *
	 * @param path The path to check.
	 * @return <jk>true</jk> if the path is invalid.
	 */
	protected boolean isInvalidPath(String path) {
		return isEmpty(path) || path.contains("..") || path.contains("%");
	}
}