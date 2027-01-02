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
package org.apache.juneau.marshall.ini;

import static org.apache.juneau.commons.function.Suppliers.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;
import java.util.Map.*;
import java.util.regex.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.function.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session for parsing INI format into POJOs.
 */
@SuppressWarnings({
	"java:S135", // The INI line-reading, populateBean() and buildMapFromSections() loops use several 'continue's to skip blank lines, comments, nested sections and already-handled keys.
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Branching is inherent to populateBean(), buildMapFromSections() and readValue(), which dispatch over section nesting and target value types.
	"java:S6541", // populateBean() is a single dispatch over bean properties, sub-sections and value types; splitting it would scatter the INI section mapping.
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // The (T) cast of convertMapToTarget() in doRead() is safe because the target type is the Map type the result was built for.
})
public class IniParserSession extends ReaderParserSession implements RecordReadable {

	/** Delimiter for nested section names (e.g. {@code address/street}). */
	private static final String SECTION_PATH_DELIMITER = "/";

	/** Maximum accepted length of a section name (the text between {@code [} and {@code ]}, after trimming). */
	public static final int MAX_SECTION_NAME_LENGTH = 4096;

	private static final Pattern NUMBER_LITERAL = Pattern.compile("[+-]?(\\d+(\\.\\d+)?([eE][+-]?\\d+)?)");

	private final Memoizer<JsonParser> json5Parser = memoizer(
		() -> Json5Parser.create().marshallingContext((MarshallingContext) getContext()).build()
	);

	/**
	 * Builder for INI parser session.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final IniParser ctx;

		protected Builder(IniParser ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public IniParserSession build() {
			return new IniParserSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(IniParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final IniParser ctx;

	protected IniParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return RecordAdapter.reader(this, input);
	}

	@Override /* RecordReadable */
	public boolean isRecordStreaming() {
		return false;
	}

	@Override
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (Reader r = pipe.getParserReader()) {
			if (r == null)
				return null;
			var sections = readIniContent(r);
			// A root type that is swapped to a bean or map is read in its swapped form, then unswapped.
			var swap = type.isObject() ? null : type.getSwap(this);
			if (nn(swap)) {
				var sType = swap.getSwapClassMeta(this);
				if (sType.isBean() || sType.isMap())
					return (T) unswap(swap, readRoot(sections, sType), type);
			}
			return readRoot(sections, type);
		}
	}

	@SuppressWarnings({
		"unchecked" // Type erasure requires cast to T
	})
	private <T> T readRoot(Map<String,Map<String,String>> sections, ClassMeta<T> type) throws ParseException, ExecutableException {
		// A type property in the root section selects the concrete bean class (e.g. an interface or base class target).
		if (! type.isMap())
			type = (ClassMeta<T>) resolveSectionType(type, sections.get(""), null, true);
		if (!type.isBean() && !type.isMap())
			throw new ParseException(this, "INI format requires bean or Map<String,?> target. Got: %s", type.inner().getName());
		if (type.isMap()) {
			var result = buildMapFromSections(sections, findParentPaths(sections), indexDescendants(sections), "");
			// Section values are untyped maps; bind them to the declared value type (e.g. Map<String,Bean>).
			var valueType = type.getValueType();
			if (valueType != null && ! valueType.isObject() && ! JsonMap.class.isAssignableFrom(type.inner())) {
				for (var e : result.entrySet())
					e.setValue(convertToMemberType(null, e.getValue(), valueType));
			}
			return (T) convertMapToTarget(result, type);
		}
		// A bean that is created through a builder is populated on the builder, which then creates the bean.
		var builder = (BuilderSwap<T,Object>) type.getBuilderSwap(this);
		var sType = nn(builder) ? builder.getBuilderClassMeta(this) : type;
		var bm = toBeanMap(sType.newInstance(getOuter()));
		populateBean(bm, sections, indexDescendants(sections), "");
		var bean = checkRequired(bm).getBean();
		return nn(builder) ? builder.build(this, bean, type) : type.cast(bean);
	}

	/**
	 * Parses INI content into section -> (key -> raw value) structure.
	 *
	 * @param r The reader.
	 * 	<br>Must not be <jk>null</jk>.
	 * @return Map of section name to key-value map. Default section uses "".
	 */
	protected Map<String,Map<String,String>> readIniContent(Reader r) throws IOException {
		var sections = new LinkedHashMap<String,Map<String,String>>();
		var current = sections.computeIfAbsent("", k -> m());
		var br = r instanceof BufferedReader r2 ? r2 : new BufferedReader(r);
		String line;
		while ((line = br.readLine()) != null) {
			line = line.trim();
			if (line.isEmpty() || line.startsWith("#") || (line.startsWith(";") && ctx.kvSeparator != ';'))
				continue;
			if (line.startsWith("[")) {
				var end = line.indexOf(']');
				if (end < 0)
					continue;
				var sectionName = line.substring(1, end).trim();
				if (sectionName.length() > MAX_SECTION_NAME_LENGTH)
					throw new ParseException(this, "Maximum section name length exceeded (%s).", MAX_SECTION_NAME_LENGTH);
				// Section paths nested deeper than the parse-depth budget cannot be parsed, so reject them before indexing.
				if (countOccurrences(sectionName, SECTION_PATH_DELIMITER.charAt(0)) >= getMaxParseDepth())
					throw new ParseException(this, "Maximum parse depth exceeded (%s).", getMaxParseDepth());
				current = sections.computeIfAbsent(sectionName, k -> m());
				continue;
			}
			var kv = splitKeyValue(line);
			if (kv != null) {
				var key = kv[0].trim();
				var value = kv[1].trim();
				// Strip inline comment (# ...) from value (when not inside quotes)
				value = stripInlineComment(value);
				current.put(key, value);
			}
		}
		return sections;
	}

	/**
	 * Resolves the concrete bean type named by the type property of a section, if any.
	 *
	 * @param type The declared type.
	 * @param section The section's key/value pairs.  Can be <jk>null</jk>.
	 * @param pMeta The property the section belongs to, used for its type dictionary.  Can be <jk>null</jk>.
	 * @return The named type when it is assignable to the declared type, otherwise the declared type.
	 * 	When the named type is used, its type entry is removed from the section.
	 */
	private ClassMeta<?> resolveSectionType(ClassMeta<?> type, Map<String,String> section, BeanPropertyMeta pMeta, boolean root) {
		if (section == null)
			return type;
		var typePropName = getBeanTypePropertyName(type);
		var typeName = unquote(section.get(typePropName));
		if (typeName != null) {
			var resolved = getClassMeta(typeName, pMeta, type);
			if (nn(resolved) && type.inner().isAssignableFrom(resolved.inner())) {
				// The entry is metadata named by the declared type; the resolved bean may use a different type property name.
				section.remove(typePropName);
				return resolved;
			}
		}
		if (! root)
			return type;
		var fallback = resolveRootByOwnTypeName(type, section);
		// A declared-name entry that did not resolve is superseded by the runtime-name entry, so it is not a bean property.
		if (fallback != type && typeName != null)
			section.remove(typePropName);
		return fallback;
	}

	/**
	 * Resolves the root type when the type entry is keyed by the concrete bean's own type property name.
	 *
	 * <p>
	 * The serializer does not know the type the caller will parse into, so the root entry is written under the
	 * runtime class's type property name, which can differ from the declared target type's name.
	 */
	private ClassMeta<?> resolveRootByOwnTypeName(ClassMeta<?> type, Map<String,String> section) {
		for (var e : section.entrySet()) {
			var name = unquote(e.getValue());
			if (name == null)
				continue;
			var resolved = getClassMeta(name, null, type);
			if (nn(resolved) && type.inner().isAssignableFrom(resolved.inner()) && eq(e.getKey(), getBeanTypePropertyName(resolved))) {
				section.remove(e.getKey());
				return resolved;
			}
		}
		return type;
	}

	private static String unquote(String s) {
		if (s == null)
			return null;
		var t = s.trim();
		if (t.length() > 1 && (t.charAt(0) == '\'' || t.charAt(0) == '"') && t.charAt(t.length() - 1) == t.charAt(0))
			t = t.substring(1, t.length() - 1);
		return t.isEmpty() ? null : t;
	}

	private static int countOccurrences(String s, char c) {
		var n = 0;
		for (var i = 0; i < s.length(); i++)
			if (s.charAt(i) == c)
				n++;
		return n;
	}

	/**
	 * Splits an INI {@code key=value} / {@code key:value} (or configured-separator) line into its key and
	 * raw-value parts.
	 *
	 * <p>
	 * Behavior mirrors the former {@code ^([^=#\s][^=]*)\s*[=:]\s*(.*)$} regex but without its super-linear
	 * backtracking: when this session's {@link IniParser.Builder#kvSeparator(char) kvSeparator} is left at its
	 * default (<c>=</c>), an {@code '='} delimiter (if present) binds to the first {@code '='}; otherwise the
	 * last {@code ':'} is used (unchanged legacy behavior). When a non-default {@code kvSeparator} has been
	 * configured (e.g. to round-trip an {@link IniSerializer} that was configured with a matching
	 * {@code kvSeparator}), only that character is recognized as the delimiter. Surrounding whitespace is left
	 * in place (callers trim).
	 *
	 * @param line The (already-trimmed) candidate line.
	 * @return A two-element array of {raw-key, raw-value}, or <jk>null</jk> if the line is not a key/value pair.
	 */
	@SuppressWarnings({
		"java:S1168" // null is a distinct "not a key/value pair" sentinel; the caller guards on != null before indexing, so an empty array would change parse semantics.
	})
	private String[] splitKeyValue(String line) {
		if (line.isEmpty())
			return null;
		var first = line.charAt(0);
		if (first == '=' || first == '#' || first == ';' || Character.isWhitespace(first))
			return null;
		var sep = ctx.kvSeparator;
		var idx = line.indexOf(sep);
		if (idx < 0 && sep == '=')
			idx = line.lastIndexOf(':');
		if (idx < 1)
			return null;
		return new String[] { line.substring(0, idx), line.substring(idx + 1) };
	}

	private void populateBean(BeanMap<?> bm, Map<String,Map<String,String>> sections, Map<String,List<Entry<String,Map<String,String>>>> descendants, String sectionPath) throws ParseException, ExecutableException {
		enterParseDepth();
		try {
			populateBeanImpl(bm, sections, descendants, sectionPath);
		} finally {
			exitParseDepth();
		}
	}

	private void populateBeanImpl(BeanMap<?> bm, Map<String,Map<String,String>> sections, Map<String,List<Entry<String,Map<String,String>>>> descendants, String sectionPath) throws ParseException, ExecutableException {
		var defaultSection = sections.get(sectionPath);
		if (defaultSection != null) {
			for (Entry<String,String> e : defaultSection.entrySet()) {
				var key = e.getKey();
				var rawValue = e.getValue();
				var pMeta = bm.getPropertyMeta(key);
				// The bean type property is metadata, not a bean property.
				if ((pMeta == null || pMeta.isDyna()) && eq(key, getBeanTypePropertyName((ClassMeta<?>) bm.getBeanInfo())))
					continue;
				if (pMeta == null && isIgnoreUnknownBeanProperties())
					continue;
				if (pMeta == null)
					throw new ParseException(this, "Unknown property '%s'", key);
				var value = readValue(rawValue, (ClassMeta<?>) pMeta.getBeanInfo(), pMeta);
				bm.put(key, value);
			}
		}
		// Process nested sections
		var populatedChildren = new HashSet<String>();
		for (var entry : descendants.getOrDefault(sectionPath, List.of())) {
			var sectionName = entry.getKey();
			var sub = entry.getValue();
			if (sectionName.equals(sectionPath))
				continue;
			var isChild = sectionPath.isEmpty() ? !sectionName.contains(SECTION_PATH_DELIMITER)
				: sectionName.startsWith(sectionPath + SECTION_PATH_DELIMITER);
			if (!isChild)
				continue;
			var childName = sectionPath.isEmpty() ? sectionName
				: sectionName.substring(sectionPath.length() + SECTION_PATH_DELIMITER.length()).split(Pattern.quote(SECTION_PATH_DELIMITER))[0];
			var pMeta = bm.getMeta().getProperties().get(childName);
			if (pMeta == null && isIgnoreUnknownBeanProperties())
				continue;
			if (pMeta == null)
				continue;
			var cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			var childPath = sectionPath.isEmpty() ? childName : sectionPath + SECTION_PATH_DELIMITER + childName;
			if (cMeta.isBean()) {
				// Each nested bean is populated once per level, regardless of how many sections share its prefix.
				if (! populatedChildren.add(childName))
					continue;
				cMeta = resolveSectionType(cMeta, sections.get(childPath), pMeta, false);
				var child = toBeanMap(cMeta.newInstance(getOuter()));
				populateBean(child, sections, descendants, childPath);
				bm.put(childName, checkRequired(child).getBean());
			} else if (cMeta.isMap() && sub != null) {
				var valueType = cMeta.getValueType();
				if (valueType == null)
					valueType = object();
				var map = new LinkedHashMap<String,Object>();
				for (Entry<String,String> e : sub.entrySet())
					map.put(e.getKey(), readValue(e.getValue(), valueType));
				bm.put(childName, convertMapToTarget(map, cMeta));
			} else if (cMeta.isMap()) {
				// sub == null: no literal header line for this section, only reachable via nested paths.
			} else {
				// The section header matched a real (known) bean property, but its declared type is neither
				// a bean nor a map shape that a section's key/value content can be poured into (e.g. a plain
				// scalar). Unlike an unmatched section name (see above), this is a genuine type mismatch on a
				// property we DO know about, so surface it instead of silently dropping the section's data.
				throw new ParseException(this, "Cannot populate property '%s' of type '%s' from INI section '%s'; expected a bean or map type.", childName, cMeta, sectionName);
			}
		}
	}

	/**
	 * Indexes every non-root section under each of its ancestor paths (including the root path <js>""</js>), in section order,
	 * so that each recursion level only visits its own descendants instead of rescanning every section.
	 */
	private static Map<String,List<Entry<String,Map<String,String>>>> indexDescendants(Map<String,Map<String,String>> sections) {
		var index = new HashMap<String,List<Entry<String,Map<String,String>>>>();
		for (var entry : sections.entrySet()) {
			var name = entry.getKey();
			if (name.isEmpty())
				continue;
			index.computeIfAbsent("", k -> new ArrayList<>()).add(entry);
			var idx = name.indexOf(SECTION_PATH_DELIMITER);
			while (idx >= 0) {
				index.computeIfAbsent(name.substring(0, idx), k -> new ArrayList<>()).add(entry);
				idx = name.indexOf(SECTION_PATH_DELIMITER, idx + 1);
			}
		}
		return index;
	}

	/**
	 * Collects every section path that has at least one nested section beneath it, in a single pass.
	 */
	private static Set<String> findParentPaths(Map<String,Map<String,String>> sections) {
		var parents = new HashSet<String>();
		for (var name : sections.keySet()) {
			var idx = name.indexOf(SECTION_PATH_DELIMITER);
			while (idx >= 0) {
				parents.add(name.substring(0, idx));
				idx = name.indexOf(SECTION_PATH_DELIMITER, idx + 1);
			}
		}
		return parents;
	}

	private Map<String,Object> buildMapFromSections(Map<String,Map<String,String>> sections, Set<String> parentPaths, Map<String,List<Entry<String,Map<String,String>>>> descendants, String sectionPath) throws ParseException, ExecutableException {
		enterParseDepth();
		try {
			return buildMapFromSectionsImpl(sections, parentPaths, descendants, sectionPath);
		} finally {
			exitParseDepth();
		}
	}

	private Map<String,Object> buildMapFromSectionsImpl(Map<String,Map<String,String>> sections, Set<String> parentPaths, Map<String,List<Entry<String,Map<String,String>>>> descendants, String sectionPath) throws ParseException, ExecutableException {
		var result = new LinkedHashMap<String,Object>();
		var defaultSection = sections.get(sectionPath);
		if (defaultSection != null) {
			for (Entry<String,String> e : defaultSection.entrySet())
				result.put(e.getKey(), readValue(e.getValue(), object()));
		}
		for (var entry : descendants.getOrDefault(sectionPath, List.of())) {
			var sectionName = entry.getKey();
			var childSection = entry.getValue();
			if (sectionName.equals(sectionPath))
				continue;
			// Every non-root section is nested under "" by definition, so at the root level a
			// grandchild-only section (e.g. "employment/company" with no literal "[employment]" header)
			// must still be recognized as belonging to the "employment" subtree -- restricting root-level
			// children to sections with no delimiter at all silently dropped that whole subtree.
			var isChild = sectionPath.isEmpty() || sectionName.startsWith(sectionPath + SECTION_PATH_DELIMITER);
			if (!isChild)
				continue;
			var childName = sectionPath.isEmpty() ? sectionName.split(Pattern.quote(SECTION_PATH_DELIMITER))[0]
				: sectionName.substring(sectionPath.length() + SECTION_PATH_DELIMITER.length()).split(Pattern.quote(SECTION_PATH_DELIMITER))[0];
			if (result.containsKey(childName))
				continue;
			var childPath = sectionPath.isEmpty() ? childName : sectionPath + SECTION_PATH_DELIMITER + childName;
			var hasNested = parentPaths.contains(childPath);
			if (hasNested) {
				result.put(childName, buildMapFromSections(sections, parentPaths, descendants, childPath));
			} else if (childSection != null) {
				var map = new LinkedHashMap<String,Object>();
				for (Entry<String,String> e : childSection.entrySet())
					map.put(e.getKey(), readValue(e.getValue(), object()));
				result.put(childName, map);
			}
		}
		return result;
	}

	private static boolean isNumberLiteral(String s) {
		return NUMBER_LITERAL.matcher(s).matches();
	}

	private Object readValue(String raw, ClassMeta<?> targetType) throws ParseException, ExecutableException {
		return readValue(raw, targetType, null);
	}

	private Object readValue(String raw, ClassMeta<?> targetType, BeanPropertyMeta pMeta) throws ParseException, ExecutableException {
		if (raw == null)
			return null;
		var trimmed = raw.trim();
		if (eq(trimmed, "null"))
			return null;
		if (eqic(trimmed, "true"))
			return true;
		if (eqic(trimmed, "false"))
			return false;
		if (trimmed.startsWith("'") && trimmed.endsWith("'") && trimmed.length() >= 2) {
			var inner = trimmed.substring(1, trimmed.length() - 1).replace("''", "'");
			return convertToMemberType(null, inner, targetType);
		}
		if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
			// Double-quoted values carry escapes (used for text containing line breaks).
			var text = getJson5Parser().read(trimmed, String.class);
			return convertToMemberType(null, text, targetType);
		}
		if (trimmed.startsWith("[") || trimmed.startsWith("{"))
			return resolveNestedTypes(getJson5Parser().read(trimmed, targetType), pMeta, targetType);
		if (targetType.isNumber() || (targetType.isObject() && isNumberLiteral(trimmed))) {
			try {
				if (trimmed.contains(".") || trimmed.toLowerCase(Locale.ROOT).contains("e"))
					return Double.parseDouble(trimmed);
				return Long.parseLong(trimmed);
			} catch (@SuppressWarnings("unused") NumberFormatException e) {
				return convertToMemberType(null, trimmed, targetType);
			}
		}
		if (targetType.isDate())
			return readDate(trimmed, targetType);
		if (targetType.isCalendar())
			return readCalendar(trimmed, targetType);
		if (targetType.isTemporal())
			return readTemporal(trimmed, targetType);
		if (targetType.isDuration())
			return readDuration(trimmed);
		if (targetType.isPeriod())
			return readPeriod(trimmed);
		return convertToMemberType(null, trimmed, targetType);
	}

	/**
	 * Returns a Json5 parser configured with this session's {@link MarshallingContext}.
	 *
	 * <p>
	 * Required so that format hints carried on the parent {@code IniParser} context (e.g.
	 * {@link LocaleFormat}, {@link TimeZoneFormat}) are honored
	 * when nested JSON5-encoded collection/map values are deserialized.  Using {@code Json5Parser.DEFAULT}
	 * here would silently drop those hints and fall back to the format-default behavior.
	 *
	 * <p>
	 * Memoized via {@link Memoizer} — first call constructs the parser; subsequent calls return
	 * the cached instance.  {@link #readValue} calls this once per JSON5-encoded value, so a single
	 * builder-construction + parser-instantiation is amortized across the whole INI document rather
	 * than repeated for every {@code […]} / {@code {…}} value.
	 *
	 * <p>
	 * List-of-{@link Locale} values written under {@link LocaleFormat#UNDERSCORE}
	 * (wire form {@code "en_US"}) were being parsed via {@code Locale.forLanguageTag("en_US")} (BCP_47 default)
	 * which returns {@link Locale#ROOT}, dropping the locale content.
	 */
	private JsonParser getJson5Parser() {
		return json5Parser.get();
	}

	private static Object convertMapToTarget(Map<String,Object> map, ClassMeta<?> type) throws ParseException, ExecutableException {
		if (JsonMap.class.isAssignableFrom(type.inner()))
			return new JsonMap(map);
		return map;
	}

	private static String stripInlineComment(String value) {
		if (value == null || !value.contains("#"))
			return value;
		if (value.startsWith("\"")) {
			// Double-quoted value: the closing quote ends it; a backslash escapes the next character.
			var i = 1;
			while (i < value.length()) {
				var c = value.charAt(i);
				if (c == '"')
					return value.substring(0, i + 1);
				// A backslash escapes the next character, so skip it.
				i += (c == '\\' ? 2 : 1);
			}
			return value;
		}
		var inQuote = false;
		for (var i = 0; i < value.length(); i++) {
			var c = value.charAt(i);
			if (c == '\'')
				inQuote = !inQuote;
			else if (c == '#' && !inQuote)
				return value.substring(0, i).trim();
		}
		return value;
	}
}
