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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Session object that lives for the duration of a single use of {@link SmileSerializer}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for serializer session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw BeanMap/Map/Collection casts in writeAnything() and the writeMap()/writeCollection() helpers, where element types are only known at runtime.
	"resource", // Output streams managed by calling code
	"unchecked" // Type erasure requires unchecked operations
})
public class SmileSerializerSession extends OutputStreamSerializerSession implements BinaryAnnotatable {

	/**
	 * Builder class.
	 */
	public static class Builder extends OutputStreamSerializerSession.Builder<Builder> {

		final boolean sharedNames;
		final boolean sharedStrings;
		final boolean rawBinary;
		final boolean endMarker;
		final String nullKeyString;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(SmileSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.sharedNames = ctx.sharedNames;
			this.sharedStrings = ctx.sharedStrings;
			this.rawBinary = ctx.rawBinary;
			this.endMarker = ctx.endMarker;
			this.nullKeyString = ctx.nullKeyString;
		}

		@Override
		public SmileSerializerSession build() {
			return new SmileSerializerSession(this);
		}

	}

	private record SimpleMapEntry(Object key, Object value) {}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(SmileSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final boolean sharedNames;
	private final boolean sharedStrings;
	private final boolean rawBinary;
	private final boolean endMarker;
	private final String nullKeyString;
	private BinaryTracer tracer;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected SmileSerializerSession(Builder builder) {
		super(builder);
		this.sharedNames = builder.sharedNames;
		this.sharedStrings = builder.sharedStrings;
		this.rawBinary = builder.rawBinary;
		this.endMarker = builder.endMarker;
		this.nullKeyString = builder.nullKeyString;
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
		return new AnnotatedBinary("smile", baos.toByteArray(), segments);
	}

	/*
	 * Workhorse method.
	 * Determines the type of object, and then calls the appropriate type-specific serialization method.
	 */
	@SuppressWarnings({
		"java:S3776" // Cognitive complexity acceptable for serialization dispatch logic
	})
	private void writeAnything(SmileOutputStream out, Object o, ClassMeta<?> eType, String attrName, BeanPropertyMeta pMeta) throws IOException, SerializeException {

		if (o == null) {
			out.writeNull();
			return;
		}

		if (eType == null)
			eType = object();

		var aType = push2(attrName, o, eType);

		if (aType == null) {
			pop();   // A push is always paired with a pop, even when it returns null.
			out.writeNull();
			return;
		}

		if (isOptional(aType)) {
			o = getOptionalValue(o);
			eType = getOptionalType(eType);
			aType = getClassMetaForObject(o, object());
		}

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
			out.writeNull();
		else if (sType.isBean())
			writeBeanMap(out, toBeanMap(o), typeName);
		else if (sType.isMap()) {
			if (sType.isBeanMap())
				writeBeanMap(out, (BeanMap)o, typeName);
			else
				writeMap(out, (Map)o, eType);
		} else if (sType.isCollection()) {
			writeCollection(out, (Collection)o, eType);
		} else if (sType.isByteArray()) {
			var binaryFormat = getBinaryFormat();
			if (binaryFormat == BinaryFormat.NOT_SET)
				out.writeBinary((byte[])o);
			else
				out.writeString(binaryFormat.format((byte[])o));
		} else if (sType.isArray()) {
			writeCollection(out, toList(sType.inner(), o), eType);
		} else if (sType.isBoolean()) {
			out.writeBoolean((Boolean)o);
		} else if (sType.isNumber()) {
			writeNumber(out, (Number)o);
		} else if (sType.isUri() || (nn(pMeta) && pMeta.isUri())) {
			out.writeString(resolveUri(o.toString()));
		} else if (sType.isDate()) {
			out.writeString(writeDate((Date)o, sType));
		} else if (sType.isCalendar()) {
			out.writeString(writeCalendar(o, sType));
		} else if (sType.isTemporal()) {
			out.writeString(writeTemporal((TemporalAccessor)o, sType));
		} else if (sType.isDuration()) {
			writeDuration(out, (Duration)o);
		} else if (sType.isPeriod()) {
			out.writeString(writePeriod((Period)o));
		} else if (sType.isStreamable()) {
			writeCollection(out, toListFromStreamable(o, sType), eType);
		} else if (sType.isReader()) {
			out.writeString(read((Reader)o));
		} else if (sType.isInputStream()) {
			out.writeBinary(((InputStream)o).readAllBytes());
		} else
			out.writeString(toString(o));

		pop();
	}

	private static void writeNumber(SmileOutputStream out, Number n) throws IOException {
		if (n instanceof Integer || n instanceof Short || n instanceof Byte || n instanceof AtomicInteger)
			out.writeInt(n.intValue());
		else if (n instanceof Long || n instanceof AtomicLong)
			out.writeLong(n.longValue());
		else if (n instanceof Float)
			out.writeFloat(n.floatValue());
		else if (n instanceof BigInteger bi)
			out.writeBigInteger(bi);
		else if (n instanceof BigDecimal bd)
			out.writeBigDecimal(bd);
		else
			out.writeDouble(n.doubleValue());
	}

	private void writeDuration(SmileOutputStream out, Duration value) throws IOException {
		var f = getDurationFormat();
		var s = writeDuration(value);
		if (f == DurationFormat.NANOS || f == DurationFormat.MILLIS)
			out.writeLong(Long.parseLong(s));
		else if (f == DurationFormat.SECONDS)
			out.writeDouble(Double.parseDouble(s));
		else
			out.writeString(s);
	}

	private void writeBeanMap(SmileOutputStream out, BeanMap<?> m, String typeName) throws IOException, SerializeException {

		var values = new ArrayList<BeanPropertyValue>();

		if (nn(typeName)) {
			var pm = m.getMeta().getTypeProperty();
			values.add(new BeanPropertyValue(pm, pm.getName(), typeName, null));
		}

		m.forEachValue(x -> isKeepNullProperties() || nn(x), (pMeta, key, value, thrown) -> {
			if (nn(thrown)) onBeanGetterException(pMeta, thrown); // HTT: exercised by h01, but the call always throws so jacoco cannot credit the branch
			var p = new BeanPropertyValue(pMeta, key, value, null);

			if ((! isKeepNullProperties()) && willRecurse(p)) {
				return;
			}

			values.add(p);
		});

		out.writeStartObject();
		for (var x : values) {
			var pMeta = x.getMeta();
			var cMeta = (ClassMeta<?>) x.getBeanInfo();
			var key = x.getName();
			out.label(BinaryRole.FIELD_NAME, key);
			out.writeName(key);
			out.label(BinaryRole.VALUE, key);
			writeAnything(out, x.getValue(), cMeta, key, pMeta);
		}
		out.writeEndObject();
	}

	private void writeCollection(SmileOutputStream out, Collection c, ClassMeta<?> type) throws IOException, SerializeException {
		var elementType = type.getElementType();
		List<Object> l = listOfSize(c.size());
		c = sort(c);
		l.addAll(c);
		out.writeStartArray();
		for (var i = 0; i < l.size(); i++) {
			out.label(BinaryRole.ELEMENT, "[" + i + "]");
			writeAnything(out, l.get(i), elementType, "<iterator>", null);
		}
		out.writeEndArray();
	}

	private void writeMap(SmileOutputStream out, Map m, ClassMeta<?> type) throws IOException, SerializeException {

		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		m = sort(m);

		List<SimpleMapEntry> entries = listOfSize(m.size());
		m.forEach((k, v) -> entries.add(new SimpleMapEntry(k, v)));

		out.writeStartObject();
		for (var x : entries) {
			Object key = generalize(x.key(), keyType);
			out.label(BinaryRole.MAP_KEY, String.valueOf(key));
			out.writeName(key == null ? nullKeyString : toString(key));
			out.label(BinaryRole.VALUE, String.valueOf(key));
			writeAnything(out, x.value(), valueType, null, null);
		}
		out.writeEndObject();
	}

	private boolean willRecurse(BeanPropertyValue v) throws SerializeException {
		var aType = push2(v.getName(), v.getValue(), (ClassMeta<?>) v.getBeanInfo());
		pop();   // A push is always paired with a pop, even when it returns null.
		return aType == null;
	}

	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		var os = new SmileOutputStream(out.getOutputStream(), sharedNames, sharedStrings, rawBinary, tracer);
		os.writeHeader();
		os.label(BinaryRole.ROOT, null);
		writeAnything(os, o, getExpectedRootType(o), "root", null);
		if (endMarker)
			os.writeEndMarker();
	}
}
