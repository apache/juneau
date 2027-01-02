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
package org.apache.juneau.marshall.protobuf;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link ProtobufSerializer}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Protobuf">Protobuf Binary Format Basics</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw types necessary for generic Map/Collection handling
	"resource", // Output streams managed by calling code
	"unchecked" // Raw Map passed to forEachEntry requires an unchecked conversion to Map<K,V>
})
public class ProtobufSerializerSession extends OutputStreamSerializerSession implements BinaryAnnotatable {

	/**
	 * Builder class.
	 */
	public static class Builder extends OutputStreamSerializerSession.Builder<Builder> {

		private final ProtobufSerializer ctx;

		/**
		 * Constructor.
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(ProtobufSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public ProtobufSerializerSession build() {
			return new ProtobufSerializerSession(this);
		}
	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(ProtobufSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	/** Roles and labels of the tag and the value of the next field written. */
	private record Slot(BinaryRole headerRole, String headerLabel, BinaryRole valueRole, String valueLabel) {}

	private static final Slot NO_SLOT = new Slot(BinaryRole.STRUCTURE, null, BinaryRole.STRUCTURE, null);

	private final ProtobufSerializer ctx;
	private BinaryTracer tracer;
	private Slot slot = NO_SLOT;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected ProtobufSerializerSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	/**
	 * Serializes the specified object and reports what each byte range of the output means.
	 *
	 * <p>
	 * The bytes are identical to those written by {@link #write(Object, Object)}.
	 *
	 * @param o The object to serialize.
	 * @return The bytes together with their segments.  Never <jk>null</jk>.
	 * @throws SerializeException If a problem occurred trying to convert the output.
	 */
	@Override /* BinaryAnnotatable */
	public AnnotatedBinary annotate(Object o) throws SerializeException {
		var segments = new ArrayList<BinarySegment>();
		var baos = new ByteArrayOutputStream();
		tracer = new BinaryTracer(segments::add);
		try {
			write(o, baos);
		} catch (IOException e) {
			throw new SerializeException(this, e);
		} finally {
			tracer.finish();
			tracer = null;
		}
		return new AnnotatedBinary("protobuf", baos.toByteArray(), segments);
	}

	private ProtobufWriter getProtobufWriter(SerializerPipe out) throws IOException {
		if (nn(tracer)) {
			var w = new ProtobufWriter(out.getOutputStream(), tracer);
			out.setOutputStream(w);
			return w;
		}
		var output = out.getRawOutput();
		if (output instanceof ProtobufWriter output2)
			return output2;
		var w = new ProtobufWriter(out.getOutputStream());
		out.setOutputStream(w);
		return w;
	}

	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		var w = getProtobufWriter(out);
		if (o == null)
			return;
		var cm = getClassMetaForObject(o);
		// A root that is swapped to a bean is written in its swapped form.
		var swap = cm.getSwap(this);
		if (nn(swap) && swap.getSwapClassMeta(this).isBean()) {
			o = swap(swap, o);
			cm = getClassMetaForObject(o);
		}
		if (cm != null && ! cm.isBean() && ! cm.isBeanMap()) {
			String kind;
			if (cm.isMap())
				kind = "a raw Map";
			else if (cm.isCollection())
				kind = "a Collection";
			else if (cm.isArray())
				kind = "an array";
			else
				kind = "a non-bean value";
			throw new SerializeException(
				"Protobuf binary serialization requires a bean root type, not %s (class '%s'). "
				+ "A protobuf message is a set of named, numbered fields, so a root list, array, map or scalar value has no wire form. "
				+ "Wrap the value in a bean property to serialize it.",
				kind, o.getClass().getSimpleName());
		}
		writeBean(w, toBeanMap(o), cm, getExpectedRootType(o));
		w.flush();
	}

	private void writeBean(ProtobufWriter out, BeanMap<?> m, ClassMeta<?> cm, ClassMeta<?> eType) throws SerializeException {
		var pcm = ctx.getProtobufClassMeta(cm);

		// The bean type name, when one is needed, is the first field of the message.
		var typeName = getBeanTypeName(this, eType, cm, null);
		if (nn(typeName)) {
			var ts = slotOf(BinaryRole.FIELD_NAME, "_type", BinaryRole.VALUE, "_type");
			writeTag(out, ctx.getTypeFieldNumber(), WireType.LEN, ts);
			out.writeString(typeName);
		}

		// Collect non-null property values keyed by name (presence model:  null => omit).
		var values = new HashMap<String,Object>();
		m.forEachValue(Shorts::nn, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown);
			else if (value instanceof Optional<?> opt)
				opt.ifPresent(x -> values.put(key, x));
			else
				values.put(key, value);
		});

		// Emit in field-number order for deterministic output.
		for (var entry : pcm.entries()) {
			var value = values.get(entry.name());
			if (value == null)
				continue;
			slot = slotOf(BinaryRole.FIELD_NAME, entry.name(), BinaryRole.VALUE, entry.name());
			writeField(out, entry, value);
		}
	}

	private void writeField(ProtobufWriter out, ProtobufFieldEntry entry, Object value) throws SerializeException {
		var fn = entry.fieldNumber();
		switch (entry.kind()) {
			case SCALAR, MESSAGE -> writeSingle(out, fn, entry.scalarType(), value, entry.propertyType());
			case PACKED_REPEATED -> writePackedField(out, fn, entry, value);
			case TAGGED_REPEATED -> writeTaggedRepeatedField(out, fn, entry, value);
			case MAP -> writeMapField(out, fn, entry.name(), (Map)value, entry.propertyType());
		}
	}

	/**
	 * Serializes a single scalar or message value at the given field number, honoring any session-level
	 * {@link ObjectSwap} and deriving the on-wire shape (message vs. scalar) from the value's <b>runtime</b> type.
	 *
	 * <p>
	 * The protobuf field table ({@link ProtobufClassMeta}) is built once per bean from declared/raw property types and
	 * is session-independent, so the precomputed {@link ProtobufFieldEntry#kind() kind}/{@link
	 * ProtobufFieldEntry#scalarType() scalarType} cannot account for session-registered swaps.  This method therefore
	 * re-derives the shape at dispatch time, mirroring {@code CborSerializerSession.writeAnything}'s
	 * {@link ClassMeta#getSwap(MarshallingSession) getSwap(this)} step.
	 *
	 * <p>
	 * Resolving the swap from the <b>runtime</b> type (not the declared type) is what keeps this correct in both
	 * directions:
	 * <ul>
	 * 	<li>Bean <i>property</i> values whose declared type has a registered swap are already pre-swapped by the bean
	 * 		layer ({@code MarshalledPropertyPostProcessor.installSwapAwareTransforms} installs a read transform when the
	 * 		property's raw type {@code hasChildSwaps()}), so the value arriving here is the swap-class instance whose
	 * 		runtime {@code getSwap()} is <jk>null</jk> &mdash; no double swap, and the shape follows the swapped value.
	 * 	<li>Raw {@code List}/{@code Map} elements are <b>not</b> pre-swapped (the transform installs on the element type,
	 * 		not on the container property), so their runtime {@code getSwap()} fires here exactly once.
	 * </ul>
	 *
	 * <p>
	 * The no-swap path stays byte-identical to the golden vectors:  a non-bean/non-map runtime type is emitted as a
	 * scalar using the precomputed {@code declaredScalar} (preserving {@code @Protobuf(type=…)} overrides), and a
	 * bean/map runtime type is emitted as a length-delimited sub-message.
	 *
	 * @param out The protobuf writer.
	 * @param fn The protobuf field number.
	 * @param declaredScalar The precomputed scalar type for the no-swap scalar path, or {@link ProtobufScalarType#AUTO}.
	 * @param value The non-null value to serialize.
	 * @param declaredType The declared property (or element/key/value) type, used only as a runtime-type hint.
	 */
	private void writeSingle(ProtobufWriter out, int fn, ProtobufScalarType declaredScalar, Object value, ClassMeta<?> declaredType) throws SerializeException {
		var rType = getClassMetaForObject(value, declaredType);
		var swap = rType.getSwap(this);
		var v = value;
		var st = declaredScalar;
		if (swap != null) {
			v = swap(swap, value);
			if (v == null)
				return;  // Swapped to null => omit the field entirely (presence model).
			rType = swap.getSwapClassMeta(this);
			if (rType.isObject())
				rType = getClassMetaForObject(v);
			st = ProtobufClassMeta.defaultScalarType(rType);
		}
		if (v instanceof byte[])
			st = ProtobufScalarType.BYTES;  // Raw bytes always use the bytes wire type, even when the declared type was swapped to Object.
		if (rType.isBean() || rType.isMap())
			writeMessageField(out, fn, v, rType, declaredType);
		else
			writeScalarField(out, fn, st == ProtobufScalarType.AUTO ? ProtobufClassMeta.defaultScalarType(rType) : st, v, rType);
	}

	/**
	 * Writes a bean or Map value as a length-delimited sub-message.  Bean values continue through
	 * {@link #writeBean} as before; Map values (which {@link #toBeanMap} cannot handle -- it returns
	 * <jk>null</jk> for a non-bean Map, leading to an NPE) are instead written as a key(1)/value(2) sequence via
	 * {@link #writeMapMessage}, mirroring how {@code ProtobufParserSession.readMapMessage} reads them back.
	 *
	 * @param out The protobuf writer.
	 * @param fn The protobuf field number.
	 * @param value The non-null bean or Map value to serialize.
	 * @param rType The value's resolved runtime type (post-swap).
	 * @param declaredType The declared property (or element/key/value) type, preferred over {@code rType} for
	 * 	key/value type resolution when it is itself Map-shaped, since {@code rType} (derived purely from the
	 * 	runtime class) carries no generic key/value type information.
	 */
	private void writeMessageField(ProtobufWriter out, int fn, Object value, ClassMeta<?> rType, ClassMeta<?> declaredType) throws SerializeException {
		var aType = push2("field", value, rType);
		if (aType == null) {  // Recursion detected.
			pop();
			return;
		}
		try {
			if (rType.isMap()) {
				var mapType = declaredType != null && declaredType.isMap() ? declaredType : rType;
				writeMapMessage(out, fn, (Map)value, mapType);
			} else {
				var s = slot;
				var block = new ByteArrayOutputStream();
				var bw = out.scratch(block);
				writeBean(bw, toBeanMap(value), aType, declaredType);
				writeTag(out, fn, WireType.LEN, s);
				out.writeBlock(block.toByteArray(), "message", bw);
			}
		} finally {
			pop();
		}
	}

	/**
	 * Writes a raw (non-bean) Map value as a length-delimited sub-message containing key(1)/value(2) tag pairs,
	 * one pair per entry.  Used for Map targets reached as list elements, map values, or swap targets -- none of
	 * which have a bean shape for {@link #writeBean}/{@link #toBeanMap} to serialize.
	 *
	 * @param out The protobuf writer.
	 * @param fn The protobuf field number.
	 * @param map The non-null map to serialize.
	 * @param mapType The map's resolved type, used to determine the key/value scalar types.
	 */
	private void writeMapMessage(ProtobufWriter out, int fn, Map map, ClassMeta<?> mapType) throws SerializeException {
		var keyType = mapType.getKeyType();
		var valueType = mapType.getValueType();
		var keySt = ProtobufClassMeta.defaultScalarType(keyType);
		var valSt = ProtobufClassMeta.defaultScalarType(valueType);
		var s = slot;
		var block = new ByteArrayOutputStream();
		var bw = out.scratch(block);
		forEachEntry(map, e -> {
			var k = e.getKey();
			var v = e.getValue();
			if (k == null || v == null)
				return;
			writeEntry(bw, keySt, k, keyType, valSt, v, valueType);
		});
		writeTag(out, fn, WireType.LEN, s);
		out.writeBlock(block.toByteArray(), "message", bw);
	}

	/** Writes a map entry's key (field 1) and value (field 2). */
	private void writeEntry(ProtobufWriter bw, ProtobufScalarType keySt, Object k, ClassMeta<?> keyType, ProtobufScalarType valSt, Object v, ClassMeta<?> valueType) throws SerializeException {
		var label = bw.isTracing() ? String.valueOf(k) : null;
		slot = slotOf(BinaryRole.MAP_KEY, label, BinaryRole.MAP_KEY, label);
		writeSingle(bw, 1, keySt, k, keyType);
		slot = slotOf(BinaryRole.VALUE, label, BinaryRole.VALUE, label);
		writeSingle(bw, 2, valSt, v, valueType);
	}

	/** Returns the slot to label with, or the empty slot when tracing is off so that nothing is allocated. */
	private Slot slotOf(BinaryRole headerRole, String headerLabel, BinaryRole valueRole, String valueLabel) {
		return nn(tracer) ? new Slot(headerRole, headerLabel, valueRole, valueLabel) : NO_SLOT;
	}

	/** Writes a field tag, labeling the tag and the value that follows it. */
	private static void writeTag(ProtobufWriter out, int fn, WireType wt, Slot s) {
		out.label(s.headerRole(), s.headerLabel());
		out.writeTag(fn, wt);
		out.label(s.valueRole(), s.valueLabel());
	}

	private void writePackedField(ProtobufWriter out, int fn, ProtobufFieldEntry entry, Object value) throws SerializeException {
		var elements = toElementList(value);
		if (elements.isEmpty())
			return;
		var st = entry.scalarType();
		var elType = entry.propertyType().getElementType();
		var s = slot;
		var block = new ByteArrayOutputStream();
		var bw = out.scratch(block);
		var i = 0;
		for (var el : elements) {
			if (el == null)
				continue;
			bw.label(BinaryRole.ELEMENT, bw.isTracing() ? "[" + i + "]" : null);
			encodeScalarValue(bw, st, el, elType);
			i++;
		}
		writeTag(out, fn, WireType.LEN, s);
		out.writeBlock(block.toByteArray(), "packed", bw);
	}

	private void writeTaggedRepeatedField(ProtobufWriter out, int fn, ProtobufFieldEntry entry, Object value) throws SerializeException {
		var elements = toElementList(value);
		var elType = entry.propertyType().getElementType();
		var i = 0;
		for (var el : elements) {
			if (el == null)
				continue;
			slot = slotOf(BinaryRole.FIELD_NAME, entry.name(), BinaryRole.ELEMENT, out.isTracing() ? "[" + i + "]" : null);
			writeSingle(out, fn, entry.scalarType(), el, elType);
			i++;
		}
	}

	private void writeMapField(ProtobufWriter out, int fn, String name, Map map, ClassMeta<?> mapType) throws SerializeException {
		var keyType = mapType.getKeyType();
		var valueType = mapType.getValueType();
		var keySt = ProtobufClassMeta.defaultScalarType(keyType);
		var valSt = ProtobufClassMeta.defaultScalarType(valueType);
		forEachEntry(map, e -> {
			var k = e.getKey();
			var v = e.getValue();
			if (k == null || v == null)
				return;
			var block = new ByteArrayOutputStream();
			var bw = out.scratch(block);
			// Entry message:  key=field 1, value=field 2.  Keys and values honor any registered swap.
			writeEntry(bw, keySt, k, keyType, valSt, v, valueType);
			writeTag(out, fn, WireType.LEN, slotOf(BinaryRole.FIELD_NAME, name, BinaryRole.VALUE, name));
			out.writeBlock(block.toByteArray(), "message", bw);
		});
	}

	private void writeScalarField(ProtobufWriter out, int fn, ProtobufScalarType scalarType, Object value, ClassMeta<?> cm) throws SerializeException {
		var st = scalarType;
		writeTag(out, fn, st.wireType(), slot);
		encodeScalarValue(out, st, value, cm);
	}

	private void encodeScalarValue(ProtobufWriter out, ProtobufScalarType st, Object value, ClassMeta<?> cm) throws SerializeException {
		var t = out.begin();
		switch (st) {
			case BOOL -> out.writeVarint(toBoolean(value) ? 1 : 0);
			case INT32 -> out.writeVarint(((Number)value).intValue());
			case INT64 -> out.writeVarint(((Number)value).longValue());
			case UINT32 -> out.writeVarint(((Number)value).intValue() & 0xFFFFFFFFL);
			case UINT64 -> out.writeVarint(toUint64Bits(value));
			case SINT32 -> out.writeZigZag32(((Number)value).intValue());
			case SINT64 -> out.writeZigZag64(((Number)value).longValue());
			case FIXED32, SFIXED32 -> out.writeFixed32(((Number)value).intValue());
			case FIXED64, SFIXED64 -> out.writeFixed64(((Number)value).longValue());
			case FLOAT -> out.writeFixed32(Float.floatToRawIntBits(((Number)value).floatValue()));
			case DOUBLE -> out.writeFixed64(Double.doubleToRawLongBits(((Number)value).doubleValue()));
			case STRING -> out.writeString(scalarToString(value, cm));
			case BYTES -> out.writeLenDelimited((byte[])value);
			case ENUM_INT -> out.writeVarint(((Enum<?>)value).ordinal());
			case ENUM_STRING -> out.writeString(((Enum<?>)value).name());
			default -> out.writeString(toString(value));  // HTT: AUTO is resolved to a concrete type before reaching here.
		}
		if (out.isTracing())
			endScalar(out, t, st, value);
	}

	/** Reports a fixed-size or varint scalar.  Length-delimited scalars report themselves. */
	private static void endScalar(ProtobufWriter out, long start, ProtobufScalarType st, Object value) {
		switch (st) {
			case BOOL -> out.end(start, BinaryKind.BOOLEAN, "bool", String.valueOf(toBoolean(value)));
			case INT32, INT64, UINT32, UINT64, SINT32, SINT64, FIXED32, SFIXED32, FIXED64, SFIXED64 ->
				out.end(start, BinaryKind.INTEGER, st.name().toLowerCase(Locale.ROOT), String.valueOf(value));
			case FLOAT -> out.end(start, BinaryKind.FLOAT, "float", String.valueOf(((Number)value).floatValue()));
			case DOUBLE -> out.end(start, BinaryKind.FLOAT, "double", String.valueOf(((Number)value).doubleValue()));
			case ENUM_INT -> out.end(start, BinaryKind.INTEGER, "enum", ((Enum<?>)value).name() + " = " + ((Enum<?>)value).ordinal());
			default -> { /* STRING, BYTES, ENUM_STRING and AUTO are length-delimited and reported by the writer. */ }
		}
	}

	private static List<Object> toElementList(Object value) {
		if (value instanceof Collection<?> value2)
			return new ArrayList<>(value2);
		if (value != null && value.getClass().isArray())
			return toList(value.getClass(), value);
		return l();
	}

	private static boolean toBoolean(Object value) {
		if (value instanceof Boolean value2)
			return value2;
		return Boolean.parseBoolean(value.toString());
	}

	private static long toUint64Bits(Object value) {
		if (value instanceof BigInteger value2)
			return value2.longValue();
		return ((Number)value).longValue();
	}

	private String scalarToString(Object value, ClassMeta<?> cm) throws SerializeException {
		if (cm.isDate())
			return writeDate((Date)value, cm);
		if (cm.isCalendar())
			return writeCalendar(value, cm);
		if (cm.isTemporal())
			return writeTemporal((TemporalAccessor)value, cm);
		if (cm.isDuration())
			return writeDuration((Duration)value);
		if (cm.isPeriod())
			return writePeriod((Period)value);
		return toString(value);
	}
}
