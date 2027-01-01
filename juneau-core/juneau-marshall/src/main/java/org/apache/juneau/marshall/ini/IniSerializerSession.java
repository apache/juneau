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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for serializing objects to INI format.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for serialization logic
	"java:S6541", // Acceptable for session implementation
	"resource" // IniWriter lifecycle managed by SerializerPipe
})
public class IniSerializerSession extends WriterSerializerSession implements RecordWritable {

	private static final String SECTION_PATH_DELIMITER = "/";

	/**
	 * Builder for INI serializer session.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private final IniSerializer ctx;

		protected Builder(IniSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public IniSerializerSession build() {
			return new IniSerializerSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The serializer context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(IniSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final IniSerializer ctx;

	protected IniSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* RecordWritable */
	public RecordWriter writeRecords(Object output) throws IOException {
		return RecordAdapter.writer(this, output);
	}

	@Override /* RecordWritable */
	public boolean isRecordStreaming() {
		return false;
	}

	@Override
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		if (o == null)
			return;
		var aType = getClassMetaForObject(o);
		// A root that is swapped to a bean or map is written in its swapped form.
		var swap = aType.getSwap(this);
		if (nn(swap) && (swap.getSwapClassMeta(this).isBean() || swap.getSwapClassMeta(this).isMap())) {
			o = swap(swap, o);
			aType = getClassMetaForObject(o);
		}
		if (!aType.isBean() && !aType.isMap())
			throw new SerializeException(this, "INI format requires a bean or Map<String,?> at root. Got: %s", aType.inner().getName());
		var w = getIniWriter(out);
		var eType = getExpectedRootType(o);
		if (isAddBeanTypes() || isAddRootType()) {
			var typeName = getBeanTypeName(this, eType, aType, null);
			if (nn(typeName))
				w.keyValue(getBeanTypePropertyName(aType), typeName);
		}
		if (aType.isBean())
			writeBean(w, toBeanMap(o), "");
		else
			writeMapAtRoot(w, (Map<?,?>)o, eType);
	}

	protected final IniWriter getIniWriter(SerializerPipe out) {
		var output = out.getRawOutput();
		if (output instanceof IniWriter output2)
			return output2;
		var w = new IniWriter(out.getWriter(), isUseWhitespace(), getMaxIndent(), isTrimStrings(),
			ctx.kvSeparator, ctx.spacedSeparator, getUriResolver());
		out.setWriter(w);
		return w;
	}

	/** Writes the bean type name of a nested section when bean types are enabled and the runtime type differs from the declared type. */
	private void writeTypeName(IniWriter w, ClassMeta<?> declaredType, ClassMeta<?> runtimeType, BeanPropertyMeta pMeta) throws IOException {
		if (! isAddBeanTypes())
			return;
		var typeName = getBeanTypeName(this, declaredType, runtimeType, pMeta);
		if (nn(typeName))
			w.keyValue(getBeanTypePropertyName(declaredType), typeName);
	}

	private void writeBean(IniWriter w, BeanMap<?> m, String sectionPath) throws IOException, SerializeException {
		// Track the bean so that a cycle is detected (or ignored, per the recursion settings) instead of overflowing the stack.
		var entered = push2(sectionPath, m.getBean(), getClassMetaForObject(m.getBean()));
		try {
			if (nn(entered))
				writeBean0(w, m, sectionPath);
		} finally {
			pop();
		}
	}

	// A bean property value paired with the name it is written under (a dynamic property is written under each of its keys).
	private record BeanProp(BeanPropertyMeta meta, String name, Object value) {}

	private void writeBean0(IniWriter w, BeanMap<?> m, String sectionPath) throws IOException, SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		var simple = new ArrayList<BeanProp>();
		var sections = new ArrayList<BeanProp>();

		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown);
			var cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			if (canIgnoreValue(pMeta, key, value))
				return;
			var aType = value == null ? cMeta : getClassMetaForObject(value, cMeta);
			var iniMeta = ctx.getIniBeanPropertyMeta(pMeta);
			// Collections/arrays are written as inline key-value (not sections), so they must appear in
			// the default section before any [section] headers for correct parsing
			if (iniMeta.isJson5Encoding() || isSimpleOrJson5Inline(aType)
				|| aType.isCollectionOrArrayOrOptional()) {
				simple.add(new BeanProp(pMeta, key, value));
			} else {
				sections.add(new BeanProp(pMeta, key, value));
			}
		});

		// Pass 1: simple properties and JSON5-inline values
		for (var e : simple) {
			var pMeta = e.meta();
			if (ctx.useComments) {
				var iniMeta = ctx.getIniBeanPropertyMeta(pMeta);
				if (ine(iniMeta.getComment()))
					w.comment(iniMeta.getComment());
			}
			writeKeyValue(w, e.name(), e.value(), pMeta);
		}

		// Pass 2: bean and Map sections
		for (var e : sections) {
			var pMeta = e.meta();
			var value = e.value();
			var iniMeta = ctx.getIniBeanPropertyMeta(pMeta);
			var key = ine(iniMeta.getSection()) ? iniMeta.getSection() : e.name();
			var cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			var newPath = sectionPath.isEmpty() ? key : sectionPath + SECTION_PATH_DELIMITER + key;

			if (nn(value)) {
				if (isUseWhitespace() && !sectionPath.isEmpty())
					w.blankLine();
				var aType = getClassMetaForObject(value, cMeta);
				if (aType.isBean()) {
					w.section(newPath);
					writeTypeName(w, cMeta, aType, pMeta);
					writeBean(w, toBeanMap(value), newPath);
				} else if (aType.isMap()) {
					var map = (Map<?,?>)value;
					if (isSimpleMap(map, aType)) {
						w.section(newPath);
						writeMapSection(w, map);
					} else {
						if (ctx.useComments && ine(iniMeta.getComment()))
							w.comment(iniMeta.getComment());
						writeKeyValue(w, e.name(), value, pMeta);
					}
				} else {
					// Collections and arrays, plus anything that is neither bean, map, collection, nor array
					// (e.g. a streamable-but-not-collection value such as a Stream). The latter isn't classified
					// as "simple" at classification time, so it falls through to the "sections" pass here --
					// write it as an inline key-value rather than silently dropping it.
					if (ctx.useComments && ine(iniMeta.getComment()))
						w.comment(iniMeta.getComment());
					writeKeyValue(w, e.name(), value, pMeta);
				}
			} else if (isKeepNullProperties()) {
				if (ctx.useComments && ine(iniMeta.getComment()))
					w.comment(iniMeta.getComment());
				writeKeyValue(w, e.name(), null, pMeta);
			}
		}
	}

	private void writeMapAtRoot(IniWriter w, Map<?,?> map, ClassMeta<?> type) throws SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		forEachEntry(map, e -> {
			var k = toString(e.getKey());
			var v = e.getValue();
			if (!checkNull.test(v))
				return;
			try {
				var aType = getClassMetaForObject(v, type);
				if (aType.isBean()) {
					if (isUseWhitespace())
						w.blankLine();
					w.section(k);
					writeTypeName(w, type, aType, null);
					writeBean(w, toBeanMap(v), k);
				} else if (aType.isMap() && v != null) {
					var nested = (Map<?,?>)v;
					if (isSimpleMap(nested, aType)) {
						if (isUseWhitespace())
							w.blankLine();
						w.section(k);
						writeMapSection(w, nested);
					} else {
						writeKeyValue(w, k, v, null);
					}
				} else {
					writeKeyValue(w, k, v, null);
				}
			} catch (SerializeException | IOException ex) {
				throw rex(ex);
			}
		});
	}

	private void writeMapSection(IniWriter w, Map<?,?> map) throws SerializeException {
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		forEachEntry(map, e -> {
			var k = toString(e.getKey());
			var v = e.getValue();
			if (!checkNull.test(v))
				return;
			writeKeyValue(w, k, v, null);
		});
	}

	private void writeKeyValue(IniWriter w, String key, Object value, BeanPropertyMeta pMeta) throws SerializeException {
		// An Optional is written as its content; an empty one is written as null.
		if (value instanceof Optional<?> opt) {
			writeKeyValue(w, key, opt.orElse(null), null);
			return;
		}
		ClassMeta<?> cMeta;
		if (pMeta != null)
			cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
		else if (value != null)
			cMeta = getClassMetaForObject(value);
		else
			cMeta = object();
		var aType = value == null ? cMeta : getClassMetaForObject(value, cMeta);

		var swap = aType.getSwap(this);
		if (nn(swap)) {
			value = swap(swap, value);
			aType = swap.getSwapClassMeta(this);
			if (aType.isObject())
				aType = getClassMetaForObject(value);
		}

		if (value == null && !isKeepNullProperties())
			return;

		String valueStr;
		if (value == null)
			valueStr = "null";
		else if (isSimpleOrJson5Inline(aType))
			valueStr = formatSimpleValue(value, aType);
		else
			valueStr = encodeComplexValue(value);
		w.keyValue(key, valueStr);
	}

	private String formatSimpleValue(Object value, ClassMeta<?> aType) throws SerializeException {
		var r = formatSimpleValue0(value, aType);
		// A value is one line, so text with line breaks is written as an escaped double-quoted string.
		return hasLineBreak(r) ? doubleQuote(r) : r;
	}

	private static boolean hasLineBreak(String s) {
		return s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0;
	}

	private static String doubleQuote(String s) {
		var sb = new StringBuilder("\"");
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '\\' -> sb.append("\\\\");
				case '"' -> sb.append("\\\"");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				default -> sb.append(c);
			}
		}
		return sb.append('"').toString();
	}

	private String formatSimpleValue0(Object value, ClassMeta<?> aType) throws SerializeException {
		if (aType.isCharSequence() || aType.isUri()) {
			var s = toString(value);
			if (hasLineBreak(s))
				return s;
			return needsQuoting(s) ? "'" + s.replace("'", "''") + "'" : s;
		}
		if (aType.isNumber())
			return value.toString();
		if (aType.isBoolean())
			return ((Boolean)value).toString();
		if (aType.isEnum())
			return ((Enum<?>)value).name();
		if (aType.isDate())
			return writeDate((Date)value, aType);
		if (aType.isCalendar())
			return writeCalendar(value, aType);
		if (aType.isTemporal())
			return writeTemporal((TemporalAccessor)value, aType);
		if (aType.isDuration())
			return writeDuration((Duration)value);
		if (aType.isPeriod())
			return writePeriod((Period)value);
		return toString(value);
	}

	private static boolean needsQuoting(String s) {
		if (ie(s))
			return true;
		if (eq(s, "null") || eqic(s, "true") || eqic(s, "false"))
			return true;
		// Whole-string numeric check; mirrors -?\d+(\.\d+)?([eE][+-]?\d+)? (integer part allows leading zeros).
		if (StringUtils.matchNumberPrefix(s, true) == s.length())
			return true;
		if (s.contains("=") || s.contains("[") || s.contains("]") || s.contains("#") || s.startsWith("\""))
			return true;
		var trimmed = s.trim();
		return !trimmed.equals(s);
	}

	private String encodeComplexValue(Object value) throws SerializeException {
		return getJson5Serializer().write(value);
	}

	private JsonSerializer getJson5Serializer() {
		var b = Json5Serializer.create().marshallingContext((MarshallingContext)getContext());
		if (isAddBeanTypes())
			b.addBeanTypes();
		if (isAddRootType())
			b.addRootType();
		return b.build();
	}

	private static boolean isSimpleOrJson5Inline(ClassMeta<?> aType) {
		if (aType.isBean() || aType.isMap())
			return false;
		if (aType.isCollection() || aType.isArray())
			return false;
		return !aType.isStreamable();
	}

	private boolean isSimpleMap(Map<?,?> map, ClassMeta<?> mapType) {
		if (map == null)
			return false;
		var keyType = mapType.getKeyType();
		// When keyType is null or Object, check keys at runtime; otherwise require CharSequence
		if (keyType != null && !keyType.isCharSequence() && !keyType.isObject())
			return false;
		for (Object k : map.keySet()) {
			if (k != null && !(k instanceof CharSequence))
				return false;
		}
		for (Object v : map.values()) {
			if (v != null) {
				ClassMeta<?> vType = getClassMetaForObject(v);
				if (vType.isBean() || vType.isMap() || vType.isCollectionOrArray())
					return false;
			}
		}
		return true;
	}
}
