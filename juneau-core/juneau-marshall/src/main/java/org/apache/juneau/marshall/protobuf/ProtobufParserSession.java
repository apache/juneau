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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.lang.reflect.Modifier;
import java.math.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link ProtobufParser}.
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
	"java:S110", // Inheritance depth acceptable for parser session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"rawtypes", // Raw types necessary for generic type handling
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure requires unchecked casts
})
public class ProtobufParserSession extends InputStreamParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends InputStreamParserSession.Builder<Builder> {

		private final ProtobufParser ctx;

		/**
		 * Constructor.
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(ProtobufParser ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override
		public ProtobufParserSession build() {
			return new ProtobufParserSession(this);
		}
	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(ProtobufParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final ProtobufParser ctx;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected ProtobufParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		var is = new ProtobufReader(pipe.getInputStream());
		is.setMaxLength(ctx.getMaxLength());
		// A root type that is swapped to a bean is read in its swapped form, then unswapped.
		var swap = type.getSwap(this);
		if (nn(swap) && swap.getSwapClassMeta(this).isBean())
			return (T)unswap(swap, readMessage(swap.getSwapClassMeta(this), is, getOuter()), type);
		if (! type.isBean() && ! ProtobufClassMeta.isPolymorphic(type))
			throw new ParseException(this, "Protobuf binary parsing requires a bean target type, but got '%s'", cn(type.inner()));
		return (T)readMessage(type, is, getOuter());
	}

	/*
	 * Workhorse entry point.  Wraps readMessage0 with the shared ParserSession recursion-depth guard so that
	 * an adversarial deeply-nested message (via nested MESSAGE fields, TAGGED_REPEATED elements, or map
	 * entry/value sub-messages) fails with a ParseException instead of a StackOverflowError.
	 */
	private Object readMessage(ClassMeta<?> type, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readMessage0(type, is, outer);
		} finally {
			exitParseDepth();
		}
	}

	private Object readMessage0(ClassMeta<?> type, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		if (type.isMap())
			return readMapMessage(type, is);
		if (type.getBeanRegistry() != null || type.inner().isInterface() || Modifier.isAbstract(type.inner().getModifiers())) {
			// The message may name the bean class that it is an instance of, so the message is resolved before it is read.
			var bytes = is.readRemaining();
			var typeName = readTypeName(bytes, is.getMaxLength());
			if (typeName != null) {
				var resolved = getClassMeta(typeName, null, type);
				if (resolved == null)
					throw new ParseException(this, "Unknown bean type name '%s' for type '%s'.", typeName, cn(type.inner()));
				type = resolved;
			} else if (type.inner().isInterface() || Modifier.isAbstract(type.inner().getModifiers())) {
				throw new ParseException(this, "Cannot read type '%s' because the message has no bean type name.", cn(type.inner()));
			}
			is = new ProtobufReader(bytes);
			is.setMaxLength(ctx.getMaxLength());
		}
		return readMessageBody(type, is, outer);
	}

	/**
	 * Decodes an element of a repeated field whose declared element type is not known.
	 *
	 * <p>
	 * An element is either text or a message.  A message written with a bean type name starts with the type name field,
	 * and text never does (its first byte would not be valid UTF-8), so the first tag tells the two apart.
	 */
	private Object decodeUntypedElement(ProtobufFieldEntry entry, ClassMeta<?> elType, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		var bytes = is.readLenDelimited();
		if (! startsWithTypeName(bytes))
			return decodeString(elType, new String(bytes, UTF_8));
		var typeName = readTypeName(bytes, is.getMaxLength());
		var resolved = getClassMeta(typeName, entry.property(), elType);
		if (resolved == null)
			throw new ParseException(this, "Unknown bean type name '%s' for type '%s'.", typeName, cn(elType.inner()));
		var reader = new ProtobufReader(bytes);
		reader.setMaxLength(ctx.getMaxLength());
		enterParseDepth();
		try {
			return readMessageBody(resolved, reader, outer);
		} finally {
			exitParseDepth();
		}
	}

	private boolean startsWithTypeName(byte[] bytes) {
		var r = new ProtobufReader(bytes);
		try {
			var tag = r.readTag();
			return tag != ProtobufReader.EOF && ProtobufReader.fieldNumber(tag) == ctx.getTypeFieldNumber() && ProtobufReader.wireType(tag) == WireType.LEN;
		} catch (IOException e) {
			return false;  // Not a message, so the bytes are text.
		}
	}

	/** Returns the bean type name carried by the message bytes, or <jk>null</jk> if the message has none. */
	private String readTypeName(byte[] bytes, int maxLength) throws IOException {
		var r = new ProtobufReader(bytes);
		r.setMaxLength(maxLength);
		long tag;
		while ((tag = r.readTag()) != ProtobufReader.EOF) {
			var wt = ProtobufReader.wireType(tag);
			if (ProtobufReader.fieldNumber(tag) == ctx.getTypeFieldNumber() && wt == WireType.LEN)
				return r.readString();
			r.skipField(wt);
		}
		return null;
	}

	@SuppressWarnings({
		"java:S3776", // Cognitive complexity acceptable for the tag-loop dispatch
		"java:S6541" // Brain method acceptable for the parse workhorse
	})
	private Object readMessageBody(ClassMeta<?> type, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		if (type.isMap())
			return readMapMessage(type, is);
		// A target that is built through a builder is read as its builder, then built.
		var builder = (BuilderSwap<Object,Object>)type.getBuilderSwap(this);
		if (nn(builder))
			return builder.build(this, readMessageBody(builder.getBuilderClassMeta(this), is, outer), (ClassMeta<Object>)type);
		var pcm = ctx.getProtobufClassMeta(type);
		var m = newBeanMap(outer, type.inner());

		var repeated = new LinkedHashMap<Integer,List<Object>>();
		var maps = new LinkedHashMap<Integer,Map<Object,Object>>();

		long tag;
		while ((tag = is.readTag()) != ProtobufReader.EOF) {
			var fn = ProtobufReader.fieldNumber(tag);
			var wt = ProtobufReader.wireType(tag);
			var entry = pcm.entryFor(fn);
			if (entry == null) {
				is.skipField(wt);
				continue;
			}
			switch (entry.kind()) {
				case SCALAR -> setProperty(m, entry, decodeSingle(entry.scalarType(), entry.propertyType(), is, m.getBean(false)));
				case MESSAGE -> setProperty(m, entry, decodeSingle(ProtobufScalarType.AUTO, entry.propertyType(), is, m.getBean(false)));
				case PACKED_REPEATED -> {
					var list = repeated.computeIfAbsent(fn, k -> l());
					var elType = entry.propertyType().getElementType();
					if (wt == WireType.LEN) {
						var sub = is.readLenDelimitedReader();
						while (sub.available() > 0)
							list.add(decodeScalar(entry.scalarType(), elType, sub));
					} else {
						// Interop tolerance:  accept unpacked repeated scalars too.
						list.add(decodeScalar(entry.scalarType(), elType, is));
					}
				}
				case TAGGED_REPEATED -> {
					var list = repeated.computeIfAbsent(fn, k -> l());
					var elType = entry.propertyType().getElementType();
					var elSwap = elType == null ? null : elType.getSwap(this);
					if (elSwap != null)
						list.add(decodeSwapped(elSwap, elType, is, m.getBean(false)));
					else if (elType.isBean() || elType.isMap() || ProtobufClassMeta.isPolymorphic(elType))
						list.add(readMessage(elType, is.readLenDelimitedReader(), m.getBean(false)));
					else if (elType.isObject())
						list.add(decodeUntypedElement(entry, elType, is, m.getBean(false)));
					else
						list.add(decodeScalar(entry.scalarType(), elType, is));
				}
				case MAP -> {
					var map = maps.computeIfAbsent(fn, k -> m());
					readMapEntry(entry.propertyType(), is.readLenDelimitedReader(), map);
				}
			}
		}

		repeated.forEach((fn, list) -> {
			var entry = pcm.entryFor(fn);
			setProperty(m, entry, convertToType(list, entry.propertyType()));
		});
		maps.forEach((fn, map) -> {
			var entry = pcm.entryFor(fn);
			setProperty(m, entry, convertToType(map, entry.propertyType()));
		});

		// An empty Optional is omitted on the wire, so an Optional property that is still unset was empty.
		m.getMeta().getProperties().values().stream()
			.filter(pm -> pm.canRead() && pm.canWrite() && pm.getBeanInfo().isOptional() && m.get(pm.getName()) == null)
			.forEach(pm -> m.put(pm.getName(), Optional.empty()));

		return checkRequired(m).getBean();
	}

	/**
	 * Reads a length-delimited message as a raw (non-bean) {@link Map} target, decoding key(1)/value(2) tag pairs
	 * the same way a single map ENTRY sub-message is decoded elsewhere (see {@link #readMapEntry}) -- but here the
	 * whole message body is itself the map's aggregate contents (used for nested/element Map targets reached via
	 * {@code TAGGED_REPEATED} list elements, map values, or swap targets, none of which have a bean shape to hand
	 * {@code newBeanMap} that would otherwise return <jk>null</jk> and NPE downstream).
	 *
	 * @param type The Map-shaped target type.
	 * @param is The protobuf reader positioned at the start of the message body.
	 * @return The decoded map, converted to the requested target type.
	 */
	private Object readMapMessage(ClassMeta<?> type, ProtobufReader is) throws IOException, ParseException, ExecutableException {
		var keyType = type.getKeyType();
		var valueType = type.getValueType();
		var map = m();
		Object pendingKey = null;
		long tag;
		while ((tag = is.readTag()) != ProtobufReader.EOF) {
			var fn = ProtobufReader.fieldNumber(tag);
			var wt = ProtobufReader.wireType(tag);
			if (fn == 1) {
				pendingKey = decodeMapComponent(keyType, is);
			} else if (fn == 2) {
				var value = decodeMapComponent(valueType, is);
				if (pendingKey != null) {
					map.put(convertToType(pendingKey, keyType), convertToType(value, valueType));
					pendingKey = null;
				}
			} else {
				is.skipField(wt);
			}
		}
		return convertToType(map, type);
	}

	/**
	 * Decodes a single scalar or message value, honoring any session-level {@link ObjectSwap} registered on the
	 * declared type.
	 *
	 * <p>
	 * Mirrors the serializer's {@code trySerializeSwapped} step:  the protobuf field table is built from declared/raw
	 * types and is session-independent, so per-property swaps are resolved here at parse time via
	 * {@link ClassMeta#getSwap(MarshallingSession) getSwap(this)}.  When a swap is present
	 * the wire value is decoded according to the <i>swapped</i> type's shape (message vs. scalar) and then run back
	 * through {@link #unswap(ObjectSwap, Object, ClassMeta) unswap}.  When absent the original behavior is preserved:
	 * an {@link ProtobufScalarType#AUTO} hint indicates a {@code MESSAGE} field (length-delimited sub-message), any
	 * other hint a plain scalar.
	 *
	 * <p>
	 * Property-level swaps already installed on the bean property are not re-applied here (the declared type is then
	 * the swapped type, whose {@code getSwap()} is <jk>null</jk>); {@link #setProperty(BeanMap, ProtobufFieldEntry, Object)}'s
	 * setter performs that unswap.  Only class/session-registered swaps surface here.
	 *
	 * @param declaredScalar The precomputed scalar type, or {@link ProtobufScalarType#AUTO} for a message field.
	 * @param declaredType The declared property type.
	 * @param is The protobuf reader positioned at the value.
	 * @param outer The outer bean (for nested-message parent wiring).
	 * @return The decoded (and unswapped, if applicable) value.
	 */
	private Object decodeSingle(ProtobufScalarType declaredScalar, ClassMeta<?> declaredType, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		var swap = declaredType == null ? null : declaredType.getSwap(this);
		if (swap != null)
			return decodeSwapped(swap, declaredType, is, outer);
		if (declaredScalar == ProtobufScalarType.AUTO)
			return readMessage(declaredType, is.readLenDelimitedReader(), outer);
		return decodeScalar(declaredScalar, declaredType, is);
	}

	/**
	 * Decodes a value whose declared type has a registered {@link ObjectSwap}, then unswaps it back to the declared
	 * type.  The on-wire shape is determined by the swap's swap-class:  a bean/map swap-class is read as a
	 * length-delimited sub-message, anything else as a scalar of the swap-class's default scalar type.
	 *
	 * @param swap The resolved object swap.
	 * @param declaredType The declared (unswapped) type, used as the unswap hint.
	 * @param is The protobuf reader positioned at the value.
	 * @param outer The outer bean (for nested-message parent wiring).
	 * @return The unswapped value.
	 */
	private Object decodeSwapped(ObjectSwap<?,?> swap, ClassMeta<?> declaredType, ProtobufReader is, Object outer) throws IOException, ParseException, ExecutableException {
		var sType = swap.getSwapClassMeta(this);
		Object sval;
		if (sType.isBean() || sType.isMap())
			sval = readMessage(sType, is.readLenDelimitedReader(), outer);
		else
			sval = decodeScalar(ProtobufClassMeta.defaultScalarType(sType), sType, is);
		return unswap(swap, sval, declaredType);
	}

	private void setProperty(BeanMap<?> m, ProtobufFieldEntry entry, Object value) {
		var cm = entry.propertyType();
		try {
			var converted = convertToType(value, cm);
			if (entry.property().getBeanInfo().isOptional())
				converted = Optional.ofNullable(converted);
			entry.property().set(m, entry.name(), converted);
		} catch (BeanRuntimeException e) {
			onBeanSetterException(entry.property(), e);
			throw e;
		}
	}

	private Object decodeScalar(ProtobufScalarType st, ClassMeta<?> cm, ProtobufReader is) throws IOException, ParseException {
		switch (st) {
			case BOOL: return is.readVarint() != 0;
			case INT32: return is.readVarint();
			case INT64: return is.readVarint();
			case UINT32: return is.readVarint() & 0xFFFFFFFFL;
			case UINT64: return decodeUint64(cm, is);
			case SINT32: return (long)is.readZigZag32();
			case SINT64: return is.readZigZag64();
			case FIXED32: return is.readFixed32() & 0xFFFFFFFFL;
			case SFIXED32: return (long)is.readFixed32();
			case FIXED64: return is.readFixed64();
			case SFIXED64: return is.readFixed64();
			case FLOAT: return Float.intBitsToFloat(is.readFixed32());
			case DOUBLE: return Double.longBitsToDouble(is.readFixed64());
			case STRING: return decodeString(cm, is.readString());
			case BYTES: return is.readLenDelimited();
			case ENUM_INT: return decodeEnumOrdinal(cm, (int)is.readVarint());
			case ENUM_STRING: return is.readString();
			default: return is.readString();  // HTT: AUTO is resolved to a concrete type before reaching here.
		}
	}

	private static Object decodeUint64(ClassMeta<?> cm, ProtobufReader is) throws IOException {
		var raw = is.readVarint();
		if (ProtobufClassMeta.isBigInteger(cm))
			return new BigInteger(Long.toUnsignedString(raw));
		return raw;
	}

	private static Object decodeEnumOrdinal(ClassMeta<?> cm, int ordinal) {
		var constants = cm.inner().getEnumConstants();
		if (constants != null && ordinal >= 0 && ordinal < constants.length)
			return constants[ordinal];
		return ordinal;
	}

	private Object decodeString(ClassMeta<?> cm, String s) throws ParseException {
		if (cm.isDate())
			return readDate(s, cm);
		if (cm.isCalendar())
			return readCalendar(s, cm);
		if (cm.isTemporal())
			return readTemporal(s, cm);
		if (cm.isDuration())
			return readDuration(s);
		if (cm.isPeriod())
			return readPeriod(s);
		return s;
	}

	private void readMapEntry(ClassMeta<?> mapType, ProtobufReader is, Map map) throws IOException, ParseException, ExecutableException {
		var keyType = mapType.getKeyType();
		var valueType = mapType.getValueType();
		Object key = null;
		Object value = null;
		long tag;
		while ((tag = is.readTag()) != ProtobufReader.EOF) {
			var fn = ProtobufReader.fieldNumber(tag);
			var wt = ProtobufReader.wireType(tag);
			if (fn == 1)
				key = decodeMapComponent(keyType, is);
			else if (fn == 2)
				value = decodeMapComponent(valueType, is);
			else
				is.skipField(wt);
		}
		map.put(convertToType(key, keyType), convertToType(value, valueType));
	}

	private Object decodeMapComponent(ClassMeta<?> cm, ProtobufReader is) throws IOException, ParseException, ExecutableException {
		var swap = cm.getSwap(this);
		if (swap != null)
			return decodeSwapped(swap, cm, is, null);
		if (cm.isBean() || cm.isMap() || ProtobufClassMeta.isPolymorphic(cm))
			return readMessage(cm, is.readLenDelimitedReader(), null);
		return decodeScalar(ProtobufClassMeta.defaultScalarType(cm), cm, is);
	}
}
