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
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.commons.inject.*;
import org.apache.juneau.commons.io.*;

/**
 * Utility class for finding regular or localized files on the classpath and file system.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Constructor a file source that looks for files in the "files" working directory, then in the
 * 	// package "foo.bar", then in the package "foo.bar.files", then in the package "files".</jc>
 * 	FileFinder <jv>finder</jv> = FileFinder
 * 		.<jsm>create</jsm>()
 * 		.dir(<js>"files"</js>)
 * 		.cp(foo.bar.MyClass.<jk>class</jk>,<jk>null</jk>,<jk>true</jk>)
 * 		.cp(foo.bar.MyClass.<jk>class</jk>,<js>"files"</js>,<jk>true</jk>)
 * 		.cp(foo.bar.MyClass.<jk>class</jk>,<js>"/files"</js>,<jk>true</jk>)
 * 		.cache(1_000_000l)  <jc>// Cache files less than 1MB in size.</jc>
 * 		.ignore(Pattern.<jsm>compile</jsm>(<js>"(?i)(.*\\.(class|properties))|(package.html)"</js>)) <jc>// Ignore certain files.</jc>
 * 		.build();
 *
 * 	<jc>// Find a normal file.</jc>
 * 	InputStream <jv>is1</jv> = <jv>finder</jv>.getStream(<js>"text.txt"</js>);
 *
 * 	<jc>// Find a localized file called "text_ja_JP.txt".</jc>
 * 	InputStream <jv>is2</jv> = <jv>finder</jv>.getStream(<js>"text.txt"</js>, Locale.<jsf>JAPAN</jsf>);
 * </p>
 *
 * <p>
 * If the <c>locale</c> is specified, then we look for resources whose name matches that locale.
 * For example, if looking for the resource <js>"MyResource.txt"</js> for the Japanese locale, we will look for
 * files in the following order:
 * <ol>
 * 	<li><js>"MyResource_ja_JP.txt"</js>
 * 	<li><js>"MyResource_ja.txt"</js>
 * 	<li><js>"MyResource.txt"</js>
 * </ol>
 *
 * <p>
 * The default implementation of this interface is {@link BasicFileFinder}.
 * To instantiate subclasses, create a subclass-specific builder and pass it to the subclass constructor.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>public class</jk> MyFileFinder <jk>extends</jk> BasicFileFinder {
 * 		<jk>public</jk> MyFileFinder(FileFinder.Builder <jv>builder</jv>) {
 * 			<jk>super</jk>(<jv>builder</jv>);
 * 		}
 * 	}
 *
 * 	<jc>// Instantiate subclass.</jc>
 * 	FileFinder.Builder <jv>b</jv> = FileFinder.<jsm>create</jsm>();
 * 	FileFinder <jv>myFinder</jv> = <jk>new</jk> MyFileFinder(<jv>b</jv>);
 * </p>
 *
 * <p>
 * Subclasses must provide a public constructor that takes in any of the following arguments:
 * <ul>
 * 	<li>{@link Builder} - The builder object.
 * 	<li>Any beans present in the bean store passed into the constructor.
 * 	<li>Any {@link Optional} beans optionally present in bean store passed into the constructor.
 * </ul>
 *
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S9398" // Nested type is public API; moving it would break callers.
})
public interface FileFinder {

	/**
	 * Builder class.
	 */
	public static class Builder {

		private final BeanStore beanStore;
		final Set<LocalDir> roots;
		long cachingLimit;
		int maxCachedLocales;
		Pattern[] include;
		Pattern[] exclude;

		private static final Pattern BASELINE_EXCLUDE = Pattern.compile("(?i).*\\.(class|properties|jks|p12|pfx|pem|key)");

		/**
		 * Constructor.
		 *
		 * @param beanStore The bean store to use for creating beans.
		 */
		protected Builder(BeanStore beanStore) {
			this.beanStore = beanStore;
			roots = set();
			cachingLimit = -1;
			maxCachedLocales = 32;
			include = a(Pattern.compile(".*"));
			exclude = a(BASELINE_EXCLUDE);
		}

		/**
		 * Returns the bean store used by this builder.
		 *
		 * @return The bean store used by this builder.
		 */
		public BeanStore beanStore() {
			return beanStore;
		}

		/**
		 * Enables in-memory caching of files for quicker retrieval.
		 *
		 * @param cachingLimit The maximum file size in bytes.
		 * @return This object.
		 */
		public Builder caching(long cachingLimit) {
			this.cachingLimit = cachingLimit;
			return this;
		}

		/**
		 * Specifies the maximum number of locales that keep their own name cache.
		 *
		 * <p>
		 * Lookups in locales beyond this limit still resolve, but without a per-locale name cache.
		 * <br>The default is <c>32</c>.
		 *
		 * @param value The maximum number of locales.  Must not be negative.
		 * @return This object.
		 */
		public Builder maxCachedLocales(int value) {
			if (value < 0)
				throw iaex("maxCachedLocales must not be negative: {0}", value);
			this.maxCachedLocales = value;
			return this;
		}

		/**
		 * Adds a class subpackage to the lookup paths.
		 *
		 * @param c The class whose package will be added to the lookup paths.  Must not be <jk>null</jk>.
		 * @param path The absolute or relative subpath.  Can be <jk>null</jk> (the class's own package root is used with no subpath appended).
		 * @param recursive If <jk>true</jk>, also recursively adds all the paths of the parent classes as well.
		 * @return This object.
		 */
		@SuppressWarnings({
			"null" // Null check handled by reqnn
		})
		public Builder cp(Class<?> c, String path, boolean recursive) {
			reqnn("c", c);
			while (nn(c)) {
				roots.add(new LocalDir(c, path));
				c = recursive ? c.getSuperclass() : null;
			}
			return this;
		}

		/**
		 * Adds a file system directory to the lookup paths.
		 *
		 * @param value The path relative to the working directory.  Must not be <jk>null</jk>.
		 * @return This object.
		 */
		public Builder dir(String value) {
			reqnn("value", value);
			return path(Paths.get(".").resolve(value));
		}

		/**
		 * Specifies the regular expression file name pattern to use to exclude files from being retrieved from the file source.
		 *
		 * @param patterns
		 * 	The regular expression exclude patterns.
		 * 	<br>If none are specified, only the baseline exclusions apply.
		 * 	<br>The baseline (<c>.class</c>, <c>.properties</c>, <c>.jks</c>, <c>.p12</c>, <c>.pfx</c>, <c>.pem</c> and <c>.key</c> files) is
		 * 	always excluded in addition to the specified patterns.
		 * @return This object.
		 */
		public Builder exclude(String...patterns) {
			this.exclude = Stream.concat(l(patterns).stream().map(Pattern::compile), Stream.of(BASELINE_EXCLUDE)).toArray(Pattern[]::new);
			return this;
		}


		/**
		 * Specifies the regular expression file name patterns to use to include files being retrieved from the file source.
		 *
		 * @param patterns
		 * 	The regular expression include patterns.
		 * 	<br>The default is <js>".*"</js>.
		 * @return This object.
		 */
		public Builder include(String...patterns) {
			this.include = l(patterns).stream().map(Pattern::compile).toArray(Pattern[]::new);
			return this;
		}

		/**
		 * Adds a file system directory to the lookup paths.
		 *
		 * @param value The directory path.
		 * @return This object.
		 */
		public Builder path(Path value) {
			roots.add(new LocalDir(value));
			return this;
		}

		/**
		 * Builds the file finder.
		 *
		 * @return A new {@link BasicFileFinder}.
		 */
		public FileFinder build() {
			return new BasicFileFinder(this);
		}
	}

	/** Represents no file finder */
	@SuppressWarnings({
		"java:S9398" // Public annotation-default marker; moving breaks API.
	})
	public abstract class Void implements FileFinder {}

	/**
	 * Static creator.
	 *
	 * @return A new builder for this object.
	 */
	static Builder create() {
		return new Builder(BasicBeanStore.INSTANCE);
	}

	/**
	 * Static creator.
	 *
	 * @param beanStore The bean store to use for creating beans.
	 * @return A new builder for this object.
	 */
	static Builder create(BeanStore beanStore) {
		return new Builder(beanStore);
	}

	/**
	 * Returns the contents of the resource with the specified name.
	 *
	 * @param name The resource name.
	 * 	See {@link Class#getResource(String)} for format.
	 * @param locale
	 * 	The locale of the resource to retrieve.
	 * 	<br>If <jk>null</jk>, won't look for localized file names.
	 * @return The resolved resource contents, or an empty {@link Optional} if the resource was not found.
	 * @throws IOException Thrown by underlying stream.
	 */
	Optional<InputStream> getStream(String name, Locale locale) throws IOException;

	/**
	 * Returns the file with the specified name as a string.
	 *
	 * @param name The file name.
	 * @param locale
	 * 	The locale of the resource to retrieve.
	 * 	<br>If <jk>null</jk>, won't look for localized file names.
	 * @return The contents of the file as a string.  Assumes UTF-8 encoding.
	 * @throws IOException If file could not be read.
	 */
	Optional<String> getString(String name, Locale locale) throws IOException;
}