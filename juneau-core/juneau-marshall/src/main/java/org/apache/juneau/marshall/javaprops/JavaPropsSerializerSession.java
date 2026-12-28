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
package org.apache.juneau.marshall.javaprops;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.lang.reflect.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Session object that lives for the duration of a single use of {@link JavaPropsSerializer}.
 *
 * <p>
 * This class is NOT thread safe.  It is typically discarded after one-time use.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for serialization dispatch logic
	"rawtypes", // Raw BeanMap/Map/Collection casts, where element types are only known at runtime.
	"resource", // Writers managed by the serializer pipe
	"unchecked" // Type erasure requires unchecked operations
})
public class JavaPropsSerializerSession extends WriterSerializerSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private final JavaPropsSerializer ctx;

		/**
		 * Constructor.
		 *
		 * @param ctx The context creating this session.  Must not be <jk>null</jk>.
		 */
		protected Builder(JavaPropsSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override /* Overridden from Session.Builder */
		public JavaPropsSerializerSession build() {
			return new JavaPropsSerializerSession(this);
		}
	}

	/**
	 * Creates a new session builder.
	 *
	 * @param ctx The context creating this session.  Must not be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(JavaPropsSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final JavaPropsSerializer ctx;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected JavaPropsSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		var w = new JavaPropsWriter(out.getWriter(), ctx.asciiEscape, ctx.spacedSeparator);
		if (nn(o))
			writeAnything(w, o, getExpectedRootType(o), "root", null, new ArrayList<>(), ctx.collapseValues);
		w.flush();
	}

	private void entry(JavaPropsWriter w, List<Object> path, String value) throws SerializeException {
		String key;
		try {
			key = JavaPropsPath.join(path);
			w.entry(key, isTrimStrings() ? tr(value) : value);
		} catch (IllegalArgumentException e) {
			throw new SerializeException(this, e.getMessage());
		} catch (IOException e) {
			throw new SerializeException(this, e);
		}
	}

	/**
	 * Resolves whether the value being written is collapsed.
	 *
	 * <p>
	 * Precedence: the bean property annotation, then the class annotation, then the enclosing value's setting
	 * (which starts as the builder setting at the root).
	 */
	private boolean effectiveCollapse(BeanPropertyMeta pMeta, ClassMeta<?> aType, boolean inherited) {
		var p = ctx.getJavaPropsBeanPropertyMeta(pMeta).getCollapseValues();
		if (p != JavaPropsCollapse.NOT_SET)
			return p == JavaPropsCollapse.ALWAYS;
		var c = ctx.getJavaPropsClassMeta(aType).getCollapseValues();
		if (c != JavaPropsCollapse.NOT_SET)
			return c == JavaPropsCollapse.ALWAYS;
		return inherited;
	}

	/**
	 * Writes a container value as one collapsed JSON5 entry, if collapsing applies.
	 *
	 * <p>
	 * The root (empty path) is never collapsed.
	 * A fresh nested session is used for each value and takes this session's per-call settings.
	 *
	 * @return <jk>true</jk> if the value was written.
	 */
	private boolean tryCollapse(JavaPropsWriter w, Object o, String typeName, List<Object> path, boolean on) throws SerializeException {
		if (! on || path.isEmpty())
			return false;
		if (isTrimmedEmpty(o))
			return true;  // trimEmptyCollections/trimEmptyMaps drop the entry before it is collapsed.
		var b = ctx.getCollapseSerializer().createSession()
			.keepNullProperties(isKeepNullProperties())
			.trimStrings(isTrimStrings())
			.sortCollections(isSortCollections())
			.sortMaps(isSortMaps())
			.addBeanTypes(isAddBeanTypes())
			.nonDefault(isNonDefault())
			.addRootType(nn(typeName))
			.uriContext(getUriContext());
		try {
			entry(w, path, b.build().write(o));
		} catch (SerializeException e) {
			throw new SerializeException(this, e);
		}
		return true;
	}

	private boolean isTrimmedEmpty(Object o) {
		if (o instanceof Collection c)
			return c.isEmpty() && isTrimEmptyCollections();
		if (o instanceof Map m)
			return m.isEmpty() && isTrimEmptyMaps();
		return o.getClass().isArray() && Array.getLength(o) == 0 && isTrimEmptyCollections();
	}

	private void writeAnything(JavaPropsWriter w, Object o, ClassMeta<?> eType, String attrName, BeanPropertyMeta pMeta, List<Object> path, boolean collapse) throws SerializeException {

		if (o == null) {
			entry(w, path, null);
			return;
		}

		if (eType == null)
			eType = object();

		var aType = push2(attrName, o, eType);

		if (aType == null) {
			pop();   // A push is always paired with a pop, even when it returns null.
			entry(w, path, null);
			return;
		}

		if (isOptional(aType)) {
			o = getOptionalValue(o);
			eType = getOptionalType(eType);
			aType = getClassMetaForObject(o, object());
		}

		var pre = o;  // The unwrapped, pre-swap value; a collapsed value is handed to the nested serializer, which applies swaps itself.
		var on = effectiveCollapse(pMeta, aType, collapse);
		var sType = aType;
		var typeName = getBeanTypeName(this, eType, aType, pMeta);

		var swap = aType.getSwap(this);
		if (nn(swap)) {
			o = swap(swap, o);
			sType = swap.getSwapClassMeta(this);

			if (sType.isObject())
				sType = getClassMetaForObject(o);
		}

		if (o == null || (sType.isChar() && ((Character)o).charValue() == 0))
			entry(w, path, null);
		else if (sType.isBean()) {
			if (! tryCollapse(w, pre, typeName, path, on))
				writeBeanMap(w, toBeanMap(o), typeName, path, on);
		} else if (sType.isMap()) {
			if (tryCollapse(w, pre, typeName, path, on)) {
				// Written as one collapsed entry.
			} else if (sType.isBeanMap())
				writeBeanMap(w, (BeanMap)o, typeName, path, on);
			else
				writeMap(w, (Map)o, eType, path, on);
		} else if (sType.isCollection()) {
			if (! tryCollapse(w, pre, typeName, path, on))
				writeCollection(w, (Collection)o, eType, path, on);
		} else if (sType.isByteArray()) {
			entry(w, path, BinaryFormat.BASE64.format((byte[])o));
		} else if (sType.isArray()) {
			if (! tryCollapse(w, pre, typeName, path, on))
				writeCollection(w, toList(sType.inner(), o), eType, path, on);
		} else if (sType.isBoolean() || sType.isNumber()) {
			entry(w, path, o.toString());
		} else if (sType.isUri() || (nn(pMeta) && pMeta.isUri())) {
			entry(w, path, resolveUri(o.toString()));
		} else if (sType.isDate()) {
			entry(w, path, writeDate((Date)o, sType));
		} else if (sType.isCalendar()) {
			entry(w, path, writeCalendar(o, sType));
		} else if (sType.isTemporal()) {
			entry(w, path, writeTemporal((TemporalAccessor)o, sType));
		} else if (sType.isDuration()) {
			entry(w, path, writeDuration((Duration)o));
		} else if (sType.isPeriod()) {
			entry(w, path, writePeriod((Period)o));
		} else if (sType.isStreamable()) {
			if (! tryCollapse(w, pre, typeName, path, on))
				writeCollection(w, toListFromStreamable(o, sType), eType, path, on);
		} else {
			entry(w, path, toString(o));
		}

		pop();
	}

	private void writeBeanMap(JavaPropsWriter w, BeanMap<?> m, String typeName, List<Object> path, boolean collapse) throws SerializeException {

		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);

		var values = new ArrayList<BeanPropertyValue>();

		if (nn(typeName)) {
			var pm = m.getMeta().getTypeProperty();
			values.add(new BeanPropertyValue(pm, pm.getName(), typeName, null));
		}

		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown); // HTT: Executed by d03_getterExceptionIgnoredWhenConfigured, which asserts the SerializeException; the call always throws (a getter exception is only reported when ignoreInvocationExceptionsOnGetters is off), and JaCoCo never marks the instructions of a call that does not return as covered.
			var p = new BeanPropertyValue(pMeta, key, value, null);

			if ((! isKeepNullProperties()) && willRecurse(p))
				return;

			values.add(p);
		});

		for (var x : values) {
			var cMeta = (ClassMeta<?>)x.getBeanInfo();
			var key = x.getName();
			path.add(key);
			writeAnything(w, x.getValue(), cMeta, key, x.getMeta(), path, collapse);
			path.remove(path.size() - 1);
		}
	}

	@SuppressWarnings({
		"java:S5413" // remove(int) pops the path element pushed above by index; the loop index is unaffected.
	})
	private void writeCollection(JavaPropsWriter w, Collection c, ClassMeta<?> type, List<Object> path, boolean collapse) throws SerializeException {
		var elementType = type.getElementType();
		List<Object> l = listOfSize(c.size());
		c = sort(c);
		l.addAll(c);
		for (var i = 0; i < l.size(); i++) {
			path.add(i);
			writeAnything(w, l.get(i), elementType, "<iterator>", null, path, collapse);
			path.remove(path.size() - 1);
		}
	}

	private void writeMap(JavaPropsWriter w, Map m, ClassMeta<?> type, List<Object> path, boolean collapse) throws SerializeException {

		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		m = sort(m);

		for (var e : ((Map<?,?>)m).entrySet()) {
			var value = e.getValue();
			if (value == null && ! isKeepNullProperties())
				continue;
			if (e.getKey() == null)
				throw new SerializeException(this, "Null map key is not supported in the Java properties format");
			var key = toString(generalize(e.getKey(), keyType));
			if (isTrimStrings())
				key = key.trim();
			path.add(key);
			writeAnything(w, value, valueType, key, null, path, collapse);
			path.remove(path.size() - 1);
		}
	}

	private boolean willRecurse(BeanPropertyValue v) throws SerializeException {
		var aType = push2(v.getName(), v.getValue(), (ClassMeta<?>)v.getBeanInfo());
		pop();
		return aType == null;
	}
}
