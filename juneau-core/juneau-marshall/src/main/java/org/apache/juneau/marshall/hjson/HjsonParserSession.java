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
package org.apache.juneau.marshall.hjson;

import static org.apache.juneau.commons.utils.ObjectUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for parsing Hjson format into POJOs.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for parser session hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for Hjson parse logic
	"java:S6541", // Acceptable for session implementation
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // (T) casts in doRead for generic return type
})
public class HjsonParserSession extends ReaderParserSession implements RecordReadable {

	/**
	 * Builder for Hjson parser session.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		protected Builder(HjsonParser ctx) {
			super(reqnn("ctx", ctx));
		}

		@Override
		public HjsonParserSession build() {
			return new HjsonParserSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(HjsonParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	protected HjsonParserSession(Builder builder) {
		super(builder);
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
		String inputStr;
		try {
			inputStr = pipe.asString();
		} catch (IOException e) {
			throw new ParseException(e);
		}
		if (inputStr == null)
			return null;
		var trimmed = inputStr.trim();
		if (trimmed.isEmpty())
			return null;
		var tokenizer = new HjsonTokenizer(new StringReader(inputStr));
		tokenizer.skipWhitespaceAndComments();
		var peek = tokenizer.peek();
		if (peek.type() == HjsonTokenizer.TokenType.EOF)
			return null;
		var peekType = peek.type();
		// LBRACE/LBRACKET -> readValue (object/array)
		if (peekType == HjsonTokenizer.TokenType.LBRACE || peekType == HjsonTokenizer.TokenType.LBRACKET) {
			return (T) readValue(tokenizer, type, null);
		}
		// QUOTELESS/STRING: distinguish braceless root "key: value" from lone value "string"
		if (peekType == HjsonTokenizer.TokenType.QUOTELESS || peekType == HjsonTokenizer.TokenType.STRING) {
			var firstToken = tokenizer.read();
			var firstVal = firstToken.stringValue();
			tokenizer.skipWhitespaceAndComments();
			var nextType = tokenizer.peek().type();
			// Target is String/number/boolean/etc - always lone value (not key:value map)
			if (!type.isMap() && !type.isBean())
				return (T) coerceMemberValue(trimIfConfigured(firstVal), type);
			// Target is Map/Bean: COLON means key:value (braceless root)
			if (nextType == HjsonTokenizer.TokenType.COLON)
				return (T) readRootBraceless(tokenizer, type, firstVal);
			// No COLON - lone value (e.g. "1.0" or "true" tokenized as QUOTELESS)
			return (T) coerceMemberValue(trimIfConfigured(firstVal), type);
		}
		// NUMBER, TRUE, FALSE, NULL, etc - lone value; use (T) not type.cast (cast fails for boxed->primitive)
		return (T) coerceMemberValue(readValue(tokenizer, type, null), type);
	}

	private String trimIfConfigured(String s) {
		return s != null && isTrimStrings() ? s.trim() : s;
	}

	private Object readRootBraceless(HjsonTokenizer t, ClassMeta<?> type, String firstKey) throws IOException, ParseException, ExecutableException {
		var result = newGenericMap();
		// Same per-property type threading as readObject so braceless-root beans get typed-map keys.
		var beanMeta = (type != null && type.isBean()) ? type.getBeanMeta() : null;
		if (t.read().type() != HjsonTokenizer.TokenType.COLON)
			throw new ParseException(this, "Expected : after key at line %s", t.getLine());
		t.skipWhitespaceAndComments();
		var value = readValue(t, propertyType(beanMeta, firstKey, type), propertyMeta(beanMeta, firstKey, type));
		result.put(firstKey, value);
		t.skipWhitespaceAndComments();
		if (t.peek().type() == HjsonTokenizer.TokenType.NEWLINE)
			t.read();
		while (t.peek().type() != HjsonTokenizer.TokenType.EOF) {
			var key = readKey(t);
			t.skipWhitespaceAndComments();
			if (t.read().type() != HjsonTokenizer.TokenType.COLON)
				throw new ParseException(this, "Expected : after key at line %s", t.getLine());
			t.skipWhitespaceAndComments();
			value = readValue(t, propertyType(beanMeta, key, type), propertyMeta(beanMeta, key, type));
			result.put(key, value);
			t.skipWhitespaceAndComments();
			if (t.peek().type() == HjsonTokenizer.TokenType.NEWLINE)
				t.read();
		}
		return convertToBean(result, type, null);
	}

	private Object readValue(HjsonTokenizer t, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		var tok = t.read();
		Object raw = switch (tok.type()) {
			case STRING, QUOTELESS, MULTILINE -> isTrimStrings() ? tok.stringValue().trim() : tok.stringValue();
			case NUMBER -> tok.numberValue();
			case TRUE -> true;
			case FALSE -> false;
			case NULL -> null;
			case LBRACE -> readObject(t, type, pMeta);
			case LBRACKET -> readArray(t, type, pMeta);
			case EOF -> null;
			default -> throw new ParseException(this, "Unexpected token %s at line %s", tok.type(), t.getLine());
		};
		if (raw == null)
			return null;
		if (tok.type() == HjsonTokenizer.TokenType.LBRACE || tok.type() == HjsonTokenizer.TokenType.LBRACKET)
			return raw;
		return coerceMemberValue(raw, type);
	}

	private Object readObject(HjsonTokenizer t, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readObjectImpl(t, type, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private Object readObjectImpl(HjsonTokenizer t, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		var result = newGenericMap();
		// When parsing a typed Bean, look up per-property ClassMetas so that nested Map<K,V> properties
		// see their declared key/value types and the key coercion in the inner readObject can fire
		// (matches JsonParserSession.readIntoBeanMap2 / readIntoMap2 pattern).
		var beanMeta = (type != null && type.isBean()) ? type.getBeanMeta() : null;
		t.skipWhitespaceAndComments();
		var next = t.peek();
		if (next.type() == HjsonTokenizer.TokenType.RBRACE) {
			t.read();
			return convertToBean(result, type, pMeta);
		}
		while (true) {
			var key = readKey(t);
			t.skipWhitespaceAndComments();
			if (t.read().type() != HjsonTokenizer.TokenType.COLON)
				throw new ParseException(this, "Expected : after key at line %s", t.getLine());
			t.skipWhitespaceAndComments();
			// Map entries are read against the declared value type so that nested arrays and typed beans are rebuilt in place.
			var valueType = type != null && type.isMap() && nn(type.getValueType()) ? type.getValueType() : propertyType(beanMeta, key, type);
			var value = readValue(t, valueType, coalesce(propertyMeta(beanMeta, key, type), pMeta));
			result.put(key, value);
			t.skipWhitespaceAndComments();
			next = t.peek();
			if (next.type() == HjsonTokenizer.TokenType.RBRACE) {
				t.read();
				break;
			}
			if (next.type() == HjsonTokenizer.TokenType.COMMA || next.type() == HjsonTokenizer.TokenType.NEWLINE) {
				t.read();
				t.skipWhitespaceAndComments();
			}
		}
		return convertToBean(result, type, pMeta);
	}

	/**
	 * Coerces a parsed scalar value to the expected type, honoring session-aware default swaps for
	 * {@code byte[]} targets at the collection-element / top-level dispatch sites.
	 *
	 * <p>For all other targets this is a transparent wrapper over {@link #convertToMemberType} so the
	 * existing dispatch behavior is preserved.  The narrow {@code byte[]} hook lets the configured
	 * {@link BinaryFormat}'s variant {@link org.apache.juneau.marshall.swaps.BinarySwap} unswap the wire-form
	 * string back into raw bytes — these dispatch sites don't go through
	 * {@code MarshalledPropertyPostProcessor}'s per-property swap install, so without this they fall
	 * through to {@code BasicConverter}'s default {@code String → byte[]} UTF-8 coercion.
	 */
	private Object coerceMemberValue(Object raw, ClassMeta<?> type) throws ParseException {
		if (raw instanceof String raw2 && type != null && type.inner() == byte[].class) {
			var swap = type.getSwap(this);
			if (swap != null)
				return unswap(swap, raw2, type);
		}
		return convertToMemberType(null, raw, type);
	}

	/**
	 * Resolves the {@link ClassMeta} to parse a bean-property value against, falling back to {@code object()}
	 * when the enclosing type isn't a bean or the key isn't a known property.  Threading the property type
	 * lets typed-map properties (e.g. {@code Map<TestEnum,String>}) coerce their keys via the converter's
	 * {@code Map → Map} path.
	 *
	 * <p>
	 * Also surfaces {@link ClassMeta#isCollectionOrArray()} property types so the
	 * collection-element dispatch in {@link #readArray} threads the parent's element type into recursion —
	 * that's where {@link #coerceMemberValue} reads the {@code byte[]} target and invokes the configured
	 * {@link org.apache.juneau.marshall.swaps.BinarySwap}'s unswap on the wire-form string.  Other property shapes
	 * (Optional, primitive, bean) still pass through as {@code object()} so this parser's lazy-typed
	 * conversion path keeps working unchanged.
	 */
	private ClassMeta<?> propertyType(BeanMeta<?> beanMeta, String key, ClassMeta<?> enclosingType) {
		if (beanMeta != null && key != null && neq(key, getBeanTypePropertyName(enclosingType))) {
			var pMeta = beanMeta.getPropertyMeta(key);
			if (pMeta != null) {
				var cm = (ClassMeta<?>) pMeta.getBeanInfo();
				if (cm != null && (cm.isMap() || cm.isCollectionOrArray() || cm.getSwap(this) != null))
					return cm;
			}
		}
		return object();
	}

	private BeanPropertyMeta propertyMeta(BeanMeta<?> beanMeta, String key, ClassMeta<?> enclosingType) {
		if (beanMeta != null && key != null && neq(key, getBeanTypePropertyName(enclosingType)))
			return beanMeta.getPropertyMeta(key);
		return null;
	}

	private String readKey(HjsonTokenizer t) throws IOException {
		var tok = t.read();
		return switch (tok.type()) {
			case STRING, QUOTELESS, MULTILINE -> isTrimStrings() ? tok.stringValue().trim() : tok.stringValue();
			case NULL -> null;  // null keyword used as key -> preserve as null (matches JSON parser behavior)
			case TRUE -> "true";
			case FALSE -> "false";
			case NUMBER -> tok.numberValue().toString();
			default -> throw new ParseException(this, "Expected key at line %s", t.getLine());
		};
	}

	private Object readArray(HjsonTokenizer t, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readArrayImpl(t, type, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private Object readArrayImpl(HjsonTokenizer t, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		if (type == null)
			type = object();
		var result = new JsonList();
		t.skipWhitespaceAndComments();
		var next = t.peek();
		if (next.type() == HjsonTokenizer.TokenType.RBRACKET) {
			t.read();
			return convertToCollection(result, type);
		}
		while (true) {
			if (next.type() == HjsonTokenizer.TokenType.EOF)
				throw new ParseException(this, "Unexpected end of input in array at line %s", t.getLine());
			var eType = coalesce(type.getElementType(), object());
			result.add(readValue(t, eType, pMeta));
			t.skipWhitespaceAndComments();
			next = t.peek();
			if (next.type() == HjsonTokenizer.TokenType.EOF)
				throw new ParseException(this, "Unexpected end of input in array at line %s", t.getLine());
			if (next.type() == HjsonTokenizer.TokenType.RBRACKET) {
				t.read();
				break;
			}
			if (next.type() == HjsonTokenizer.TokenType.COMMA || next.type() == HjsonTokenizer.TokenType.NEWLINE) {
				t.read();
				t.skipWhitespaceAndComments();
			}
		}
		return convertToCollection(result, type);
	}

	private Object convertToBean(MarshalledMap map, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ExecutableException, ParseException {
		if (type == null)
			type = object();
		var casted = cast(map, pMeta, type);
		if (casted != map && type.inner().isInstance(casted))
			return casted;
		if (!type.isObject()) {
			// If target type has a swap (e.g. surrogate D1→D2), parse JsonMap as swap class first, then unswap.
			var swap = type.getSwap(this);
			if (nn(swap)) {
				var sType = swap.getSwapClassMeta(this);
				var swapped = convertToMemberType(null, map, sType);
				return unswap(swap, swapped, type);
			}
			var result = convertToMemberType(null, map, type);
			if (type.isBean() && result != null)
				injectAnnotations(map, result);
			return result;
		}
		return map;
	}

	private void injectAnnotations(MarshalledMap map, Object bean) throws ExecutableException {
		var bm = toBeanMap(bean);
		for (var entry : map.entrySet()) {
			var key = entry.getKey();
			var pm = bm.getPropertyMeta(key);
			var val = (pm == null) ? null : getBeanValueSafely(bm, key);
			if (pm == null || val == null)
				continue;
			var cm = (ClassMeta<?>) pm.getBeanInfo();
			if (cm.getNameProperty() != null)
				setName(cm, val, key);
			injectParentAnnotations(cm, val, entry.getValue(), bean);
		}
	}

	/*
	 * Recursively injects @ParentProperty (and @NameProperty on map values / nested beans) into val.
	 * Intermediate collections and maps are transparent: a collection/map element's parent is
	 * parentBean (the nearest enclosing bean), skipping all intermediate containers.  This keeps HJSON
	 * consistent with the streaming parsers.
	 */
	private void injectParentAnnotations(ClassMeta<?> cm, Object val, Object node, Object parentBean) throws ExecutableException {
		if (val == null || cm == null)
			return;
		if (cm.getParentProperty() != null)
			setParent(cm, val, parentBean);
		if (cm.isCollectionOrArray()) {
			var et = cm.getElementType();
			if (et == null || et.isObject())
				return;
			var nodeList = node instanceof List<?> nl ? nl : null;
			var i = 0;
			for (var element : toIterable(val)) {
				injectParentAnnotations(et, element, nodeList != null && i < nodeList.size() ? nodeList.get(i) : null, parentBean);
				i++;
			}
		} else if (cm.isMap() && val instanceof Map<?,?> valMap) {
			var vt = cm.getValueType();
			if (vt == null || vt.isObject())
				return;
			var nodeMap = node instanceof Map<?,?> nm ? nm : null;
			for (Map.Entry<?,?> e : valMap.entrySet()) {
				if (vt.getNameProperty() != null)
					setName(vt, e.getValue(), e.getKey());
				injectParentAnnotations(vt, e.getValue(), nodeMap != null ? nodeMap.get(e.getKey()) : null, parentBean);
			}
		} else if (cm.isBean() && !(val instanceof Map) && node instanceof MarshalledMap nodeMap) {
			injectAnnotations(nodeMap, val);
		}
	}

	private static Iterable<?> toIterable(Object val) {
		if (val instanceof Collection<?> c)
			return c;
		if (val instanceof Object[] a)
			return Arrays.asList(a);
		return List.of();
	}

	private static Object getBeanValueSafely(BeanMap<?> bm, String key) {
		try {
			return bm.get(key);
		} catch (@SuppressWarnings("unused") Exception e) {
			return null;
		}
	}

	private Object convertToCollection(MarshalledList list, ClassMeta<?> type) throws ExecutableException {
		if (type == null)
			type = object();
		var eType = coalesce(type.getElementType(), object());
		var converted = newGenericList();
		for (var item : list)
			converted.add(convertToMemberType(null, item, eType));
		// For array types, convert to the appropriate array
		if (type.inner() != null && type.inner().isArray())
			return toArray(type, converted);
		// For specific collection subtypes (e.g. Vector, LinkedList), convert via MarshallingSession
		if (!type.isObject())
			return convertToMemberType(null, converted, type);
		return converted;
	}
}
