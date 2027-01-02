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
package org.apache.juneau.marshall.prototext;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for serializing objects to Protobuf Text Format.
 */
@SuppressWarnings({
	"java:S110", // Session classes inherit many parameters from base
	"java:S115", // CONST_ prefix follows framework convention
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for serialize dispatch
	"java:S6541", // Brain method acceptable for writeAnything
	"rawtypes", // Raw types necessary for generic Map/Collection handling
	"resource" // Writer managed by SerializerPipe; caller closes
})
public class PrototextSerializerSession extends WriterSerializerSession implements RecordWritable {

	/** Enable with -Djuneau.proto.serialize.debug=true or PrototextSerializerSession.setDebugTrace(true) */
	private static boolean debugTrace = Boolean.getBoolean("juneau.proto.serialize.debug");

	/**
	 * Enable debug trace for investigation (captures to traceLog).
	 *
	 * @param value Enable or disable debug trace.
	 */
	public static void setDebugTrace(boolean value) { debugTrace = value; }

	/** Last trace output when debugTrace was enabled. */
	protected static final List<String> traceLog = l();

	/**
	 * Builder for Prototext serializer session.
	 */
	public static class Builder extends WriterSerializerSession.Builder<Builder> {

		private final PrototextSerializer ctx;

		protected Builder(PrototextSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public PrototextSerializerSession build() {
			return new PrototextSerializerSession(this);
		}
	}

	/**
	 * Creates a new builder.
	 *
	 * @param ctx The serializer context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(PrototextSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final PrototextSerializer ctx;

	protected PrototextSerializerSession(Builder builder) {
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
		if (debugTrace) traceLog.add("[Prototext] doWrite: o=" + cn(o) + ", getExpectedRootType=" + getExpectedRootType(o).inner().getName());
		var w = getPrototextWriter(out);
		var eType = getExpectedRootType(o);
		var cm = getClassMetaForObject(o);
		// For root object: if it's a bean (or toBeanMap works), serialize as bean directly to avoid
		// writeAnything swap/optional complexity that can produce empty output for some POJOs
		if (!cm.isMap() && !cm.isCollection() && !cm.isArray() && !cm.isStreamable()) {
			try {
				var bm = toBeanMap(o);
			if (!isEmpty(bm)) {
				writeBeanMap(w, bm, getBeanTypeName(this, eType, cm, null));
					return;
				}
			} catch (@SuppressWarnings("unused") Exception e) {
				// Not a bean, fall through to writeAnything
			}
		}
		writeAnything(w, o, eType, null, null);
	}

	protected final PrototextWriter getPrototextWriter(SerializerPipe out) {
		var output = out.getRawOutput();
		if (output instanceof PrototextWriter output2)
			return output2;
		var w = new PrototextWriter(out.getWriter(), isUseWhitespace(), getMaxIndent(), isTrimStrings(), getUriResolver());
		out.setWriter(w);
		return w;
	}

	private void writeAnything(PrototextWriter out, Object o, ClassMeta<?> eType, String fieldName, BeanPropertyMeta pMeta) throws SerializeException {
		if (o == null)
			return;
		if (eType == null)
			eType = object();

		var aType = push2(fieldName, o, eType);
		var isRecursion = aType == null;
		if (debugTrace && fieldName == null) {
			var aTypeName = aType == null ? "null" : aType.inner().getName();
			var isBean = aType != null ? aType.isBean() : "n/a";
			var isMap = aType != null ? aType.isMap() : "n/a";
			traceLog.add("[Prototext] writeAnything(root): push2 aType=" + aTypeName
				+ ", isBean=" + isBean + ", isMap=" + isMap + ", isRecursion=" + isRecursion);
		}
		if (aType == null) {
			pop();
			return;
		}

		if (isOptional(aType)) {
			o = getOptionalValue(o);
			eType = getOptionalType(eType);
			aType = getClassMetaForObject(o, object());
		}

		var swap = aType.getSwap(this);
		if (nn(swap)) {
			o = swap(swap, o);
			aType = swap.getSwapClassMeta(this);
			if (aType.isObject())
				aType = getClassMetaForObject(o);
		}

		if (o == null) {
			pop();
			return;
		}

		var sType = aType;
		var typeName = getBeanTypeName(this, eType, aType, pMeta);

		if (debugTrace && fieldName == null) {
			String path;
			if (sType.isBean())
				path = "bean";
			else if (sType.isMap())
				path = "map";
			else if (sType.isCollection() || sType.isArray())
				path = "collection";
			else
				path = "scalar";
			traceLog.add("[Prototext] writeAnything(root): sType=" + sType.inner().getName() + ", isBean=" + sType.isBean() + ", isMap=" + sType.isMap()
				+ ", path=" + path);
		}
		// Workaround: when isBean() is false but toBeanMap works (e.g. POJO with public fields),
		// treat as bean so we serialize fields instead of Object.toString()
		var treatAsBean = sType.isBean();
		if (!treatAsBean && fieldName == null && !sType.isMap() && !sType.isCollection() && !sType.isArray() && !sType.isStreamable()) {
			try {
				var bm = toBeanMap(o);
				treatAsBean = !isEmpty(bm);
			} catch (@SuppressWarnings("unused") Exception e) {
				// Not a bean, will use scalar path
			}
		}
		if (treatAsBean) {
			var bm = toBeanMap(o);
			if (nn(fieldName)) {
				out.messageStart(fieldName, ctx.useColonForMessages);
				indent++;
				writeBeanMap(out, bm, typeName);
				indent--;
				out.messageEnd(indent);
			} else {
				writeBeanMap(out, bm, typeName);
			}
		} else if (sType.isMap()) {
			if (nn(fieldName)) {
				out.messageStart(fieldName, ctx.useColonForMessages);
				indent++;
				if (sType.isBeanMap())
					writeBeanMap(out, (BeanMap) o, typeName);
				else
					writeMap(out, (Map) o, sType);
				indent--;
				out.messageEnd(indent);
			} else {
				if (sType.isBeanMap())
					writeBeanMap(out, (BeanMap) o, typeName);
				else
					writeMap(out, (Map) o, sType);
			}
		} else if (sType.isCollection()) {
			writeCollection(out, (Collection) o, sType, nn(fieldName) ? fieldName : "_value");
		} else if (sType.isArray()) {
			writeCollection(out, toList(sType.inner(), o), sType, nn(fieldName) ? fieldName : "_value");
		} else if (sType.isStreamable()) {
			writeStreamable(out, o, sType, nn(fieldName) ? fieldName : "_value");
		} else {
			var name = nn(fieldName) ? fieldName : "_value";
			out.scalarField(name);
			writeScalarValue(out, o, sType);
			out.w('\n');
		}

		if (!isRecursion)
			pop();
	}

	private void writeBeanMap(PrototextWriter out, BeanMap<?> m, String typeName) throws SerializeException {
		if (isAddBeanTypes() && nn(typeName)) {
			out.cr(indent);
			out.scalarField(getBeanTypePropertyName(getClassMetaForObject(m.getBean())));
			out.stringValue(typeName);
			out.w('\n');
		}
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);
		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown);
			if (value == null)
				return;
			var cMeta = (ClassMeta<?>) pMeta.getBeanInfo();
			if (canIgnoreValue(pMeta, key, value))
				return;
			// An Optional property is written as its contents; an empty Optional is omitted like a null.
			if (isOptional(cMeta) || value instanceof Optional) {
				value = getOptionalValue(value);
				if (value == null)
					return;
				cMeta = getOptionalType(cMeta);
			}
			var aType = getClassMetaForObject(value, cMeta);
			// A value whose swap produces a bean or map is written as that message.
			var swap = aType.getSwap(this);
			if (nn(swap)) {
				var swapType = swap.getSwapClassMeta(this);
				if (swapType.isBean() || swapType.isMap()) {
					value = swap(swap, value);
					if (value == null)
						return;
					aType = swapType;
					cMeta = swapType;
				}
			}
			var isMessage = aType.isBean() || aType.isMap();
			if (isMessage && !enterNested(key, value, cMeta)) {
				pop();
				return;
			}
			var protoPMeta = ctx.getPrototextBeanPropertyMeta(pMeta);
			if (nn(protoPMeta) && !protoPMeta.getComment().isEmpty())
				out.comment(protoPMeta.getComment());
			out.cr(indent);
			if (isMessage) {
				out.messageStart(key, ctx.useColonForMessages);
				indent++;
				if (aType.isBean())
					writeBeanMap(out, toBeanMap(value), getBeanTypeName(this, cMeta, aType, pMeta));
				else
					writeMap(out, (Map) value, aType);
				indent--;
				out.messageEnd(indent);
				pop();
			} else if (aType.isCollection() || aType.isArray()) {
				var c = aType.isArray() ? toList(aType.inner(), value) : (Collection<?>) value;
				// getClassMetaForObject(value, cMeta) above always returns the *runtime* class's ClassMeta
				// once value is non-null (the cMeta hint is only consulted for a null value) -- for a
				// List<T> property that's the erased ArrayList meta, whose own getElementType() is Object,
				// unlike an array whose component type is part of the runtime type itself and survives
				// erasure. Prefer the property's declared cMeta for the element-type check so a
				// List<ChildBean>/List<Map> bean property still resolves to nested messages instead of
				// degrading to scalar toString().
				var elType = cMeta.isCollectionOrArray() ? cMeta.getElementType() : aType.getElementType();
				var nested = isNestedCollection(elType);
				if (!nested && elType.isObject() && !c.isEmpty())
					nested = nn(c.iterator().next()) && isNestedCollection(getClassMetaForObject(c.iterator().next()));
				if (nested) {
					writeCollection(out, c, cMeta.isCollectionOrArray() ? cMeta : aType, key);
				} else if ((elType.isBean() || elType.isMap()) && !c.isEmpty()) {
					if (ctx.useListSyntaxForBeans) {
						out.scalarField(key);
						out.listStart();
						var first = true;
						for (Object item : c) {
							if (!first)
								out.w(", ");
							first = false;
							out.w("{\n");
							indent++;
							writeBeanOrMapItem(out, item, elType);
							indent--;
							out.i(indent).w('}');
						}
						out.listEnd().w('\n');
					} else {
						for (var item : c) {
							out.messageStart(key, ctx.useColonForMessages);
							indent++;
							writeBeanOrMapItem(out, item, elType);
							indent--;
							out.messageEnd(indent);
						}
					}
				} else {
					out.scalarField(key);
					out.listStart();
					var first = true;
					for (var el : c) {
						checkElementNotNull(el);
						if (!first)
							out.w(", ");
						first = false;
						writeScalarValue(out, el, elType);
					}
					out.listEnd().w('\n');
				}
			} else {
				out.scalarField(key);
				writeScalarValue(out, value, aType);
				out.w('\n');
			}
		});
	}

	private void writeMap(PrototextWriter out, Map<?,?> map, ClassMeta<?> type) throws SerializeException {
		forEachEntry(map, e -> {
			var k = toString(e.getKey());
			var v = e.getValue();
			if (v == null)
				return;
			var valueType = type.getValueType();
			var aType = getClassMetaForObject(v, valueType);
			var nested = aType.isBean() || aType.isMap();
			if (nested && !enterNested(k, v, valueType)) {
				pop();
				return;
			}
			out.cr(indent);
			if (nested) {
				out.messageStart(k, ctx.useColonForMessages);
				indent++;
				if (aType.isBean())
					writeBeanMap(out, toBeanMap(v), getBeanTypeName(this, valueType, aType, null));
				else
					writeMap(out, (Map) v, aType);
				indent--;
				out.messageEnd(indent);
				pop();
			} else if (aType.isCollection() || aType.isArray()) {
				var c = aType.isArray() ? toList(aType.inner(), v) : (Collection<?>) v;
				writeCollection(out, c, aType, k);
			} else {
				out.scalarField(k);
				writeScalarValue(out, v, aType);
				out.w('\n');
			}
		});
	}

	private void writeCollectionItem(PrototextWriter out, Object item, ClassMeta<?> elType) throws SerializeException {
		checkElementNotNull(item);
		var aType = getClassMetaForObject(item);
		if (aType.isBean() || aType.isMap()) {
			if (enterNested("<iterator>", item, aType)) {
				if (aType.isBean())
					writeBeanMap(out, toBeanMap(item), getBeanTypeName(this, elType, aType, null));
				else
					writeMap(out, (Map) item, aType);
			}
			pop();
		} else if (isNestedCollection(aType)) {
			out.cr(indent);
			writeCollection(out, aType.isArray() ? toList(aType.inner(), item) : (Collection<?>) item, aType, "_value");
		} else
			writeScalarValue(out, item, aType);
	}

	/**
	 * Returns <jk>true</jk> if the type is a collection or array that must be written as a nested message.
	 *
	 * <p>
	 * Protobuf text format has no list-of-lists syntax, so each inner list is written as a message containing
	 * a single <c>_value</c> field (e.g. <c>grid { _value: [1, 2] }</c>).  <c>byte[]</c> is a scalar.
	 */
	private static boolean isNestedCollection(ClassMeta<?> type) {
		return type.isCollection() || (type.isArray() && type.inner() != byte[].class);
	}

	private void writeBeanOrMapItem(PrototextWriter out, Object item, ClassMeta<?> elType) throws SerializeException {
		checkElementNotNull(item);
		var aType = getClassMetaForObject(item);
		if (enterNested("<iterator>", item, aType)) {
			if (aType.isMap())
				writeMap(out, (Map) item, aType);
			else
				writeBeanMap(out, toBeanMap(item), getBeanTypeName(this, elType, aType, null));
		}
		pop();
	}

	/**
	 * Pushes a nested map/bean value onto the traverse stack so recursion detection and depth limits apply.
	 *
	 * <p>
	 * The caller must always call {@link #pop()} afterwards, including when this returns <jk>false</jk>
	 * (recursion ignored or depth exceeded).
	 */
	private boolean enterNested(String name, Object value, ClassMeta<?> type) throws SerializeException {
		return nn(push2(name, value, type));
	}

	private void writeCollection(PrototextWriter out, Collection<?> c, ClassMeta<?> type, String fieldName) throws SerializeException {
		var elType = type.getElementType();
		// When element type is Object, resolve actual type from first element for beans/maps
		// Nested collections/arrays are written as one message per element wrapping a "_value" field.
		var elementIsBeanOrMap = elType.isBean() || elType.isMap() || isNestedCollection(elType);
		if (!elementIsBeanOrMap && elType.isObject() && !c.isEmpty()) {
			var firstType = getClassMetaForObject(c.iterator().next());
			elementIsBeanOrMap = firstType.isBean() || firstType.isMap() || isNestedCollection(firstType);
		}
		// An empty collection is always written as an empty list, so it reads back as an empty collection.
		if (elementIsBeanOrMap && !c.isEmpty()) {
			if (ctx.useListSyntaxForBeans && nn(fieldName)) {
				out.scalarField(fieldName);
				out.listStart();
				var first = true;
				for (var item : c) {
					if (!first)
						out.w(", ");
					first = false;
					out.w("{\n");
					indent++;
					writeCollectionItem(out, item, elType);
					indent--;
					out.i(indent).w('}');
				}
				out.listEnd().w('\n');
			} else if (nn(fieldName)) {
				for (var item : c) {
					out.messageStart(fieldName, ctx.useColonForMessages);
					indent++;
					writeCollectionItem(out, item, elType);
					indent--;
					out.messageEnd(indent);
				}
			}
		} else if (nn(fieldName)) {
			out.scalarField(fieldName);
			out.listStart();
			var first = true;
			for (var el : c) {
				checkElementNotNull(el);
				if (!first)
					out.w(", ");
				first = false;
				var actualElType = elType.isObject() ? getClassMetaForObject(el, elType) : elType;
				writeScalarValue(out, el, actualElType);
			}
			out.listEnd().w('\n');
		}
	}

	private void writeStreamable(PrototextWriter out, Object o, ClassMeta<?> sType, String fieldName) throws SerializeException {
		var elType = sType.getElementType();
		if (elType.isBean() || elType.isMap()) {
			var written = Flag.create();
			forEachStreamableEntry(o, sType, item -> {
				written.set();
				out.messageStart(fieldName, ctx.useColonForMessages);
				indent++;
				writeCollectionItem(out, item, elType);
				indent--;
				out.messageEnd(indent);
			});
			// An empty stream is written as an empty list, like any other empty collection.
			if (written.isUnset()) {
				out.scalarField(fieldName);
				out.listStart();
				out.listEnd().w('\n');
			}
		} else if (nn(fieldName)) {
			out.scalarField(fieldName);
			out.listStart();
			var first = Flag.create();
			forEachStreamableEntry(o, sType, el -> {
				first.ifSet(() -> out.w(", ")).set();
				writeScalarValue(out, el, elType);
			});
			out.listEnd().w('\n');
		}
	}

	/** Integers outside the 64-bit range have no numeric literal in the text format, so they are written as strings. */
	private static void writeBigInteger(PrototextWriter out, BigInteger value) {
		if (value.bitLength() < 64)
			out.integerValue(value.longValue());
		else
			out.stringValue(value.toString());
	}

	/** A decimal is written as a number only when a double holds it exactly; otherwise it is written as a string. */
	private static void writeBigDecimal(PrototextWriter out, BigDecimal value) {
		var d = value.doubleValue();
		if (!Double.isInfinite(d) && new BigDecimal(Double.toString(d)).compareTo(value) == 0)
			out.floatValue(d);
		else
			out.stringValue(value.toString());
	}

	private static void checkElementNotNull(Object el) throws SerializeException {
		if (el == null)
			throw new SerializeException("Prototext cannot represent a null element in a repeated field.");
	}

	private void writeScalarValue(PrototextWriter out, Object value, ClassMeta<?> type) throws SerializeException {
		if (value == null)
			return;
		// Resolve to the runtime type and apply any registered swap.  Required for collection/array
		// elements that arrive here without having gone through writeAnything's swap step (e.g.
		// List<Locale> elements where the bean-property swap is on the List, not on Locale).
		// Without this, Locale list-elements wire as Locale.toString() ("en_US") regardless
		// of the configured LocaleFormat, breaking BCP_47 round-trips on the parser side.
		var rType = getClassMetaForObject(value, type);
		var swap = rType.getSwap(this);
		if (nn(swap)) {
			value = swap(swap, value);
			rType = swap.getSwapClassMeta(this);
			if (rType.isObject())
				rType = getClassMetaForObject(value);
			type = rType;
		}
		if (value == null)
			return;
		if (type.isNumber()) {
			if (value instanceof BigDecimal value2)
				out.w(value2.toString());
			else if (value instanceof BigInteger value2)
				out.w(value2.toString());
			else if (value instanceof Float || value instanceof Double)
				out.floatValue(((Number) value).doubleValue());
			else if (value instanceof BigInteger bi)
				writeBigInteger(out, bi);
			else if (value instanceof BigDecimal bd)
				writeBigDecimal(out, bd);
			else
				out.integerValue(((Number) value).longValue());
		} else if (type.isBoolean()) {
			out.booleanValue((Boolean) value);
		} else if (type.isEnum()) {
			out.enumValue(((Enum<?>) value).name());
		} else if (type.isDate()) {
			out.stringValue(writeDate((Date)value, type));
		} else if (type.isCalendar()) {
			out.stringValue(writeCalendar(value, type));
		} else if (type.isTemporal()) {
			out.stringValue(writeTemporal((TemporalAccessor)value, type));
		} else if (type.isDuration()) {
			out.stringValue(writeDuration((Duration)value));
		} else if (type.isPeriod()) {
			out.stringValue(writePeriod((Period)value));
		} else if (value instanceof byte[] value2) {
			out.bytesValue(value2);
		} else {
			out.stringValue(toString(value));
		}
	}

}
