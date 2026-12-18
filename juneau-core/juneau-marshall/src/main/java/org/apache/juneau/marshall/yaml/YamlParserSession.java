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
package org.apache.juneau.marshall.yaml;

import static org.apache.juneau.commons.lang.StateEnum.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Session object that lives for the duration of a single use of {@link YamlParser}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 */
@SuppressWarnings({
	"java:S107", // 8 parameters required for YAML scalar handling dispatch
	"java:S125", // State-machine and parse-path comments are documentation, not commented-out code
	"java:S135", // Multiple break/continue acceptable for YAML parsing state machines
	"java:S1168", // handlePlainScalar(), readFlowMapping(), readFlowSequence() and readBlockMappingKey() return null for an empty scalar, null key or the unreachable fall-through, which callers treat as "no value"
	"java:S1172", // eType, pMeta kept for API consistency with callers
	"java:S2583", // Conditions look constant to static analysis but depend on parser state mutated by called helpers.
	"java:S2589", // State checks in error path - analyzer FP on state machine flow
	"java:S2677", // r.read() return value intentionally ignored when consuming/skipping chars
	"java:S3626", // Redundant jump acceptable for state machine clarity
	"java:S3776", // readAnything(), readBlockScalar(), readFlowMapping() and readIntoBeanMapFlow() are branch-heavy dispatches over YAML syntax forms; splitting them would obscure the grammar
	"java:S6541", // readAnything() and readBlockScalar() are long single-pass dispatches over the YAML scalar/flow/block forms
	"rawtypes", // Raw Map/Collection/ArrayList are used in readAnything(), handleQuotedScalar() and handlePlainScalar() when instantiating the reflectively resolved target type
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked", // Casts to T/E and Class<? extends Number> in readAnything(), readFlowSequence(), readBlockSequence() and convertToType() are guarded by the ClassMeta checks on the requested type
	"unused" // eType/pMeta/keyIndent on the private handleQuotedScalar(), handlePlainScalar() and convertToType() helpers are kept so they share readAnything()'s dispatch signature
})
public class YamlParserSession extends ReaderParserSession implements RecordReadable, ArrayRecordReadable {

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final YamlParser ctx;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 */
		protected Builder(YamlParser ctx) {
			super(ctx);
			this.ctx = ctx;
		}

		@Override
		public YamlParserSession build() {
			return new YamlParserSession(this);
		}

	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(YamlParser ctx) {
		return new Builder(ctx);
	}

	private final YamlParser ctx;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected YamlParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (var r = pipe.getParserReader()) {
			if (r == null)
				return null;
			return readAnything(type, r, getOuter(), null);
		}
	}

	/**
	 * Opens a whole-value pull-parser cursor over a YAML document, bound to this live session.
	 * {@link RecordReader#read(Class) read(...)} delegates to the polymorphic
	 * {@link ParserSession#read(Object, Class)} entry point.
	 *
	 * @param input The input.
	 * @return A new {@link RecordReader} cursor.
	 * @throws IOException If a problem occurred opening the underlying input.
	 */
	@Override /* RecordReadable */
	public RecordReader readRecords(Object input) throws IOException {
		return RecordAdapter.reader(this, input);
	}

	/**
	 * Buffered array-element {@link RecordReader} for YAML, bound to this live session.  Calls
	 * {@code parse(input, List.class, Object.class)} once and iterates the result.
	 *
	 * <h4 class='section'>Streaming status:</h4>
	 * <p>
	 * A top-level YAML block sequence ({@code - elem} per line) <i>is</i> forward-readable in
	 * principle, so true element-at-a-time streaming is <b>feasible</b> here (unlike Parquet/BSON).
	 * It is left buffered for now: Juneau's YAML reader is a single hand-written indentation state
	 * machine ({@code readBlockSequence}/{@code readFlowSequence}) whose per-element advance and
	 * dedent bookkeeping are not currently exposed as a pull cursor, and extracting that safely is a
	 * non-trivial parser refactor with real regression surface.  This
	 * is demand-driven &mdash; convert when a large-YAML-array use case justifies the refactor.
	 *
	 * @param input The input.
	 * @return A buffered {@link RecordReader}.
	 * @throws IOException If a problem occurred reading the input.
	 */
	@Override /* ArrayRecordReadable */
	public RecordReader readArrayRecords(Object input) throws IOException {
		return RecordAdapter.arrayReader(this, input);
	}

	/**
	 * The YAML record cursor is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* RecordReadable */
	public boolean isRecordStreaming() { return false; }

	/**
	 * The YAML array-record cursor is buffered/{@link RecordAdapter}-backed, not O(1) streaming.
	 *
	 * <p>
	 * Genuine streaming is feasible for YAML block sequences but deferred (demand-driven) pending a
	 * pull-cursor refactor of the indentation state machine; see {@link #readArrayRecords(Object)}.
	 *
	 * @return Always <jk>false</jk>.
	 */
	@Override /* ArrayRecordReadable */
	public boolean isArrayRecordStreaming() { return false; }

	@Override /* Overridden from ReaderParserSession */
	protected <E> Collection<E> doReadIntoCollection(ParserPipe pipe, Collection<E> c, Type elementType) throws IOException, ParseException, ExecutableException {
		try (var r = pipe.getParserReader()) {
			skipWhitespaceAndComments(r);
			int ch = r.peek();
			if (ch == '[') {
				readFlowSequence(r, c, getClassMeta(elementType), null);
			} else {
				readBlockSequence(r, c, getClassMeta(elementType), null, 0);
			}
			return c;
		}
	}

	@Override /* Overridden from ReaderParserSession */
	protected <K,V> Map<K,V> doReadIntoMap(ParserPipe pipe, Map<K,V> m, Type keyType, Type valueType) throws IOException, ParseException, ExecutableException {
		try (var r = pipe.getParserReader()) {
			skipWhitespaceAndComments(r);
			int ch = r.peek();
			if (ch == '{') {
				readFlowMapping(r, m, (ClassMeta<K>)getClassMeta(keyType), (ClassMeta<V>)getClassMeta(valueType), null);
			} else {
				readBlockMapping(r, m, (ClassMeta<K>)getClassMeta(keyType), (ClassMeta<V>)getClassMeta(valueType), null, 0);
			}
			return m;
		}
	}

	private <T> T readAnything(ClassMeta<?> eType, ParserReader r, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {
		enterParseDepth();
		try {
			return readAnything0(eType, r, outer, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	// Workhorse method, wrapped by readAnything() with the recursion-depth guard.
	private <T> T readAnything0(ClassMeta<?> eType, ParserReader r, Object outer, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

		if (eType == null)
			eType = object();
		var swap = (ObjectSwap<T,Object>)eType.getSwap(this);
		var builder = (BuilderSwap<T,Object>)eType.getBuilderSwap(this);
		ClassMeta<?> sType = null;
		if (nn(builder))
			sType = builder.getBuilderClassMeta(this);
		else if (nn(swap))
			sType = swap.getSwapClassMeta(this);
		else
			sType = eType;

		if (sType.isOptional())
			return (T)o(readAnything(eType.getElementType(), r, outer, pMeta));

		setCurrentClass(sType);

		Object o = null;

		skipWhitespaceAndComments(r);
		skipDocumentMarker(r);
		skipWhitespaceAndComments(r);

		int contentColumn = r.getPosition().getColumn();
		int c = r.peek();
		if (c == -1) {
			// Let o be null.
		} else if (c == '{') {
			if (sType.isObject()) {
				var m2 = newGenericMap();
				readFlowMapping(r, m2, string(), object(), pMeta);
				o = cast(m2, pMeta, eType);
			} else if (nn(builder)) {
				var m = toBeanMap(builder.create(this, eType));
				o = builder.build(this, checkRequired(readIntoBeanMap(r, m)).getBean(), eType);
			} else if (sType.canCreateNewBean(outer)) {
				var m = newBeanMap(outer, sType.inner());
				o = checkRequired(readIntoBeanMap(r, m)).getBean();
			} else if (sType.isMap()) {
				Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
				o = readFlowMapping(r, m, sType.getKeyType(), sType.getValueType(), pMeta);
			} else if (sType.isCollection()) {
				var m = newGenericMap();
				readFlowMapping(r, m, string(), object(), pMeta);
				o = cast(m, pMeta, eType);
			} else if (sType.isArray() || sType.isArgs()) {
				// Unlike the isCollection() arm above, cast(m, pMeta, eType) has no way to turn a plain Map
				// into an array -- it only resolves a "_type" bean discriminator key, which a flow mapping
				// read this way will essentially never carry -- so it used to just hand the caller back the
				// raw Map unchanged, silently returning the wrong runtime type for the requested array target.
				// A flow mapping has no sequence shape to convert from, so reject it outright instead.
				throw new ParseException(this, "Cannot read a YAML flow mapping into array type '%s'.", sType);
			} else {
				Map m = newGenericMap();
				readFlowMapping(r, m, sType.getKeyType(), sType.getValueType(), pMeta);
				if (m.containsKey(getBeanTypePropertyName(eType)))
					o = cast((MarshalledMap)m, pMeta, eType);
				else if (nn(sType.getProxyInvocationHandler()))
					o = checkRequired(newBeanMap(outer, sType.inner()).load(m)).getBean();
				else
					throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			}
		} else if (c == '[') {
			if (sType.isObject()) {
				o = readFlowSequence(r, newGenericList(), object(), pMeta);
			} else if (sType.isCollection()) {
				Collection l = (sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
				o = readFlowSequence(r, l, sType, pMeta);
			} else if (sType.isArray() || sType.isArgs()) {
				var l = (ArrayList)readFlowSequence(r, list(), sType, pMeta);
				o = toArray(sType, l);
			} else {
				throw new ParseException(this, "Unrecognized syntax for class type '%s', starting character '%s'", sType, (char)c);
			}
		} else if (c == '\'') {
			String s = readSingleQuotedString(r);
			o = handleQuotedScalar(s, r, sType, eType, builder, outer, pMeta, contentColumn > 0 ? contentColumn - 1 : 0);
		} else if (c == '"') {
			String s = readDoubleQuotedString(r);
			o = handleQuotedScalar(s, r, sType, eType, builder, outer, pMeta, contentColumn > 0 ? contentColumn - 1 : 0);
		} else if (c == '-') {
			int c2 = peekSecondChar(r);
			if (c2 == ' ' || c2 == '\n' || c2 == '\r') {
				if (sType.isObject()) {
					o = readBlockSequence(r, newGenericList(), object(), pMeta, 0);
				} else if (sType.isCollection()) {
					Collection l = (sType.canCreateNewInstance(outer) ? (Collection)sType.newInstance() : newGenericList());
					o = readBlockSequence(r, l, sType, pMeta, 0);
				} else if (sType.isArray() || sType.isArgs()) {
					var l = (ArrayList)readBlockSequence(r, list(), sType, pMeta, 0);
					o = toArray(sType, l);
				} else {
					throw new ParseException(this, "Unrecognized syntax for class type '%s', starting character '%s'", sType, (char)c);
				}
			} else {
				String s = readPlainScalar(r, 0);
				o = convertToType(s, sType, eType, outer, pMeta);
			}
		} else if (c == '|' || c == '>') {
			String s = readBlockScalar(r, (char)c);
			o = convertToType(s, sType, eType, outer, pMeta);
		} else if (c == '~') {
			r.read(); // consume '~'
			// o remains null (initialized at line 255)
		} else {
			String s = readPlainScalar(r, 0);
			o = handlePlainScalar(s, r, sType, eType, builder, outer, pMeta, contentColumn > 0 ? contentColumn - 1 : 0);
		}

		if (nn(swap) && nn(o))
			o = unswap(swap, o, eType);

		if (nn(parentBean()))
			setParent(eType, o, parentBean());

		return (T)o;
	}

	private <T> Object handleQuotedScalar(String s, ParserReader r, ClassMeta<?> sType, ClassMeta<?> eType, BuilderSwap<T,Object> builder, Object outer, BeanPropertyMeta pMeta, int keyIndent) throws IOException, ParseException, ExecutableException {
		if (looksLikeMappingKey(r)) {
			r.read(); // consume ':'
			int cp = r.peek();
			if (cp == ' ')
				r.read();

			if (sType.isObject()) {
				var m2 = newGenericMap();
				Object value = readAnything(object(), r, m2, pMeta);
				String ts = trim(s);
				setName(object(), value, ts);
				m2.put(ts, value);
				readBlockMappingRemainder(r, m2, string(), object(), pMeta, keyIndent);
				return cast(m2, pMeta, eType);
			} else if (nn(builder)) {
				var m = toBeanMap(builder.create(this, eType));
				readBeanProperty(r, m, s);
				readIntoBeanMapBlockRemainder(r, m, keyIndent);
				return builder.build(this, checkRequired(m).getBean(), eType);
			} else if (sType.canCreateNewBean(outer)) {
				var m = newBeanMap(outer, sType.inner());
				readBeanProperty(r, m, s);
				readIntoBeanMapBlockRemainder(r, m, keyIndent);
				return checkRequired(m).getBean();
			} else if (sType.isMap()) {
				Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
				Object value = readAnything(sType.getValueType(), r, m, pMeta);
				Object key = convertAttrToType(m, trim(s), sType.getKeyType());
				setName(sType.getValueType(), value, key);
				m.put(key, value);
				readBlockMappingRemainder(r, m, sType.getKeyType(), sType.getValueType(), pMeta, keyIndent);
				return m;
			} else {
				var m2 = newGenericMap();
				Object value = readAnything(object(), r, m2, pMeta);
				m2.put(s, value);
				readBlockMappingRemainder(r, m2, string(), object(), pMeta, keyIndent);
				if (m2.containsKey(getBeanTypePropertyName(eType)))
					return cast(m2, pMeta, eType);
				if (nn(sType.getProxyInvocationHandler()))
					return checkRequired(newBeanMap(outer, sType.inner()).load(m2)).getBean();
				throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			}
		}
		if (sType.isObject())
			return trim(s);
		return convertToType(s, sType, eType, outer, pMeta);
	}

	private <T> Object handlePlainScalar(String s, ParserReader r, ClassMeta<?> sType, ClassMeta<?> eType, BuilderSwap<T,Object> builder, Object outer, BeanPropertyMeta pMeta, int keyIndent) throws IOException, ParseException, ExecutableException {
		if (s.isEmpty())
			return null;

		if (looksLikeMappingKey(r)) {
			r.read(); // consume ':'
			int cp = r.peek();
			if (cp == ' ')
				r.read(); // consume space after ':'

			String keyStr = isYamlNull(s) ? null : trim(s);
			if (sType.isObject()) {
				var m2 = newGenericMap();
				Object value = readAnything(object(), r, m2, pMeta);
				setName(object(), value, keyStr);
				m2.put(keyStr, value);
				readBlockMappingRemainder(r, m2, string(), object(), pMeta, keyIndent);
				return cast(m2, pMeta, eType);
			} else if (nn(builder)) {
				var m = toBeanMap(builder.create(this, eType));
				readBeanProperty(r, m, s);
				readIntoBeanMapBlockRemainder(r, m, keyIndent);
				return builder.build(this, checkRequired(m).getBean(), eType);
			} else if (sType.canCreateNewBean(outer)) {
				var m = newBeanMap(outer, sType.inner());
				readBeanProperty(r, m, s);
				readIntoBeanMapBlockRemainder(r, m, keyIndent);
				return checkRequired(m).getBean();
			} else if (sType.isMap()) {
				Map m = (sType.canCreateNewInstance(outer) ? (Map)sType.newInstance(outer) : newGenericMap(sType));
				Object value = readAnything(sType.getValueType(), r, m, pMeta);
				Object key = convertAttrToType(m, keyStr, sType.getKeyType());
				setName(sType.getValueType(), value, key);
				m.put(key, value);
				readBlockMappingRemainder(r, m, sType.getKeyType(), sType.getValueType(), pMeta, keyIndent);
				return m;
			} else {
				var m2 = newGenericMap();
				Object value = readAnything(object(), r, m2, pMeta);
				m2.put(s, value);
				readBlockMappingRemainder(r, m2, string(), object(), pMeta, keyIndent);
				if (m2.containsKey(getBeanTypePropertyName(eType)))
					return cast(m2, pMeta, eType);
				if (nn(sType.getProxyInvocationHandler()))
					return checkRequired(newBeanMap(outer, sType.inner()).load(m2)).getBean();
				throw new ParseException(this, "Class '%s' could not be instantiated.  Reason: '%s'", cn(sType), sType.getNotABeanReason());
			}
		}

		if (isYamlNull(s))
			return null;

		if ("true".equals(s) || "false".equals(s)) {
			if (sType.isObject() || sType.isBoolean())
				return Boolean.valueOf(s);
			return convertToType(s, sType, eType, outer, pMeta);
		}

		return convertToType(s, sType, eType, outer, pMeta);
	}

	private Object convertToType(String s, ClassMeta<?> sType, ClassMeta<?> eType, Object outer, BeanPropertyMeta pMeta) throws ParseException {
		if (sType.isObject()) {
			return resolveScalarType(trim(s));
		} else if (sType.isCharSequence()) {
			return trim(s);
		} else if (sType.isChar()) {
			return parseCharacter(s);
		} else if (sType.isNumber()) {
			return StringUtils.parseNumber(s, (Class<? extends Number>)sType.inner());
		} else if (sType.isBoolean()) {
			return b(s);
		} else if (sType.isDate()) {
			return readDate(s, sType);
		} else if (sType.isCalendar()) {
			return readCalendar(s, sType);
		} else if (sType.isTemporal()) {
			return readTemporal(s, sType);
		} else if (sType.isDuration()) {
			return readDuration(s);
		} else if (sType.isPeriod()) {
			return readPeriod(s);
		} else if (sType.canCreateNewInstanceFromString(outer)) {
			return sType.newInstanceFromString(outer, s);
		} else {
			throw new ParseException(this, "Unrecognized syntax for class type '%s', value '%s'", sType, s);
		}
	}

	private static boolean looksLikeMappingKey(ParserReader r) throws IOException {
		return r.peek() == ':';
	}

	private static boolean isYamlNull(String s) {
		return "null".equals(s) || "Null".equals(s) || "NULL".equals(s) || "~".equals(s);
	}

	private <K,V> void readBlockMappingRemainder(ParserReader r, Map<K,V> m, ClassMeta<K> keyType, ClassMeta<V> valueType, BeanPropertyMeta pMeta, int parentIndent) throws IOException, ParseException, ExecutableException {
		readBlockMapping(r, m, keyType, valueType, pMeta, parentIndent);
	}

	private <T> void readIntoBeanMapBlockRemainder(ParserReader r, BeanMap<T> m, int parentIndent) throws IOException, ParseException, ExecutableException {
		readIntoBeanMapBlock(r, m, parentIndent);
	}

	private <T> void readBeanProperty(ParserReader r, BeanMap<T> m, String currAttr) throws IOException, ParseException, ExecutableException {
		var pb = swapParentBean(m.getBean(false));
		try {
		var pm = m.getPropertyMeta(currAttr);
		setCurrentProperty(pm);
		if (pm == null) {
			onUnknownProperty(currAttr, m, readAnything(object(), r, m.getBean(false), null));
		} else {
			var cm = (ClassMeta<?>) pm.getBeanInfo();
			Object value = readAnything(cm, r, m.getBean(false), pm);
			setName(cm, value, currAttr);
			try {
				pm.set(m, currAttr, value);
			} catch (BeanRuntimeException e) {
				onBeanSetterException(pm, e);
				throw e;
			}
		}
		} finally {
			swapParentBean(pb);
		}
		setCurrentProperty(null);
	}

	// Largest whitespace run that can be looked past (and pushed back) when deciding whether a block mapping value is empty.
	private static final int MAX_BLOCK_VALUE_LOOKAHEAD = 200;

	private boolean isNullBlockValue(ParserReader r, int blockIndent) throws IOException, ParseException {
		int c = r.peek();
		if (c == -1)
			return true;
		if (c != '\n' && c != '\r')
			return false;
		int charsRead = 0;
		while (true) {
			c = r.read();
			if (c == -1) {
				for (int j = 0; j < charsRead; j++) r.unread();
				return true;
			}
			charsRead++;
			if (c != '\n' && c != '\r' && c != ' ' && c != '\t')
				break;
			if (charsRead > MAX_BLOCK_VALUE_LOOKAHEAD) {
				for (int j = 0; j < charsRead; j++) r.unread();
				throw new ParseException(this, "Too much whitespace between a YAML mapping key and its value.");
			}
		}
		int nextColumn = r.getPosition().getColumn() - 1;
		for (int j = 0; j < charsRead; j++) r.unread();
		return nextColumn <= blockIndent;
	}

	private static int peekSecondChar(ParserReader r) throws IOException {
		r.read();
		int c2 = r.peek();
		r.unread();
		return c2;
	}

	// ==========================================
	// Flow mapping: { key: value, ... }
	// ==========================================
	private <K,V> Map<K,V> readFlowMapping(ParserReader r, Map<K,V> m, ClassMeta<K> keyType, ClassMeta<V> valueType, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

		if (keyType == null)
			keyType = (ClassMeta<K>)string();

		// S1: Looking for outer {
		// S2: Looking for key start or }
		// S3: Found key, looking for :
		// S4: Found :, looking for value
		// S5: Looking for , or }
		// S6: Found , looking for key start

		var state = S1;
		String currKey = null;
		int c = 0;
		while (c != -1) {
			c = r.read();
			if (state == S1) {
				if (c == '{')
					state = S2;
				else if (isWhitespace(c))
					continue;
				else
					break;
			} else if (state == S2) {
				if (c == '}') {
					return m;
				} else if (isWhitespace(c)) {
					continue;
				} else {
					r.unread();
					currKey = readFlowMappingKey(r);
					state = S3;
				}
			} else if (state == S3) {
				if (c == ':')
					state = S4;
				else if (isWhitespace(c))
					continue;
			} else if (state == S4) {
				if (isWhitespace(c))
					continue;
				r.unread();
				K key = convertAttrToType(m, currKey, keyType);
				V value = readAnything(valueType, r, m, pMeta);
				setName(valueType, value, key);
				m.put(key, value);
				state = S5;
			} else if (state == S5) {
				if (c == ',') {
					state = S6;
				} else if (isWhitespace(c)) {
					continue;
				} else if (c == '}') {
					return m;
				} else {
					break;
				}
			} else if (state == S6) {
				if (c == '}') {
					break;
				} else if (isWhitespace(c)) {
					continue;
				} else {
					r.unread();
					currKey = readFlowMappingKey(r);
					state = S3;
				}
			}
		}
		if (state == S1)
			throw new ParseException(this, "Expected '{' at beginning of YAML flow mapping.");
		if (state == S2)
			throw new ParseException(this, "Could not find key in YAML flow mapping.");
		if (state == S3)
			throw new ParseException(this, "Could not find ':' following key in YAML flow mapping.");
		if (state == S4)
			throw new ParseException(this, "Expected value in YAML flow mapping.");
		if (state == S5)
			throw new ParseException(this, "Could not find '}' marking end of YAML flow mapping.");
		if (state == S6)
			throw new ParseException(this, "Unexpected '}' found in YAML flow mapping.");

		return null; // Unreachable.
	}

	private String readFlowMappingKey(ParserReader r) throws IOException, ParseException {
		int c = r.peek();
		if (c == '\'' )
			return readSingleQuotedString(r);
		if (c == '"')
			return readDoubleQuotedString(r);
		var key = readPlainFlowKey(r);
		if (isYamlNull(key))
			return null;
		return key;
	}

	private static String readPlainFlowKey(ParserReader r) throws IOException {
		var sb = new StringBuilder();
		int c;
		while ((c = r.read()) != -1) {
			if (c == ':' || c == ',' || c == '}' || c == '{' || c == '[' || c == ']') {
				r.unread();
				break;
			}
			sb.append((char)c);
		}
		return sb.toString().trim();
	}

	// ==========================================
	// Flow sequence: [ value, ... ]
	// ==========================================
	private <E> Collection<E> readFlowSequence(ParserReader r, Collection<E> l, ClassMeta<?> type, BeanPropertyMeta pMeta) throws IOException, ParseException, ExecutableException {

		// S1: Looking for outermost [
		// S2: Looking for value or ]
		// S3: Looking for , or ]
		// S4: Looking for value

		int argIndex = 0;

		var state = S1;
		int c = 0;
		while (c != -1) {
			c = r.read();
			if (state == S1) {
				if (c == '[')
					state = S2;
				else if (isWhitespace(c))
					continue;
				else
					break;
			} else if (state == S2) {
				if (c == ']') {
					return l;
				} else if (isWhitespace(c)) {
					continue;
				} else if (c != -1) {
					r.unread();
					l.add((E)readAnything(type.isArgs() ? type.getArg(argIndex++) : type.getElementType(), r, l, pMeta));
					state = S3;
				}
			} else if (state == S3) {
				if (c == ',') {
					state = S4;
				} else if (isWhitespace(c)) {
					continue;
				} else if (c == ']') {
					return l;
				} else {
					break;
				}
			} else if (state == S4) {
				if (isWhitespace(c)) {
					continue;
				} else if (c == ']') {
					break;
				} else if (c != -1) {
					r.unread();
					l.add((E)readAnything(type.isArgs() ? type.getArg(argIndex++) : type.getElementType(), r, l, pMeta));
					state = S3;
				}
			}
		}
		if (state == S1)
			throw new ParseException(this, "Expected '[' at beginning of YAML flow sequence.");
		if (state == S2)
			throw new ParseException(this, "Expected value or ']' in YAML flow sequence.");
		if (state == S3)
			throw new ParseException(this, "Expected ',' or ']' in YAML flow sequence.");
		if (state == S4)
			throw new ParseException(this, "Unexpected trailing comma in YAML flow sequence.");

		return null; // Unreachable.
	}

	// ==========================================
	// Block mapping
	// ==========================================
	private <K,V> Map<K,V> readBlockMapping(ParserReader r, Map<K,V> m, ClassMeta<K> keyType, ClassMeta<V> valueType, BeanPropertyMeta pMeta, int parentIndent) throws IOException, ParseException, ExecutableException {

		if (keyType == null)
			keyType = (ClassMeta<K>)string();

		int blockIndent = -1;

		while (true) {
			int consumed = skipBlanksAndCountIndent(r);
			int lineIndent = r.getPosition().getColumn();
			int c = r.peek();
			if (c == -1)
				break;

			if (blockIndent == -1) {
				if (lineIndent <= parentIndent && parentIndent > 0) {
					unreadSpaces(r, consumed);
					break;
				}
				blockIndent = lineIndent;
			}

			if (lineIndent < blockIndent) {
				unreadSpaces(r, consumed);
				break;
			}

			c = r.peek();
			if (c == '#') {
				skipToEndOfLine(r);
				continue;
			}

			String keyStr = trim(readBlockMappingKey(r));

			c = r.read(); // Should be ':'
			if (c != ':')
				throw new ParseException(this, "Expected ':' after key in YAML block mapping, found '%s'", (char)c);

			c = r.peek();
			if (c == ' ')
				r.read();
			K key = convertAttrToType(m, keyStr, keyType);
			V value = (V)readAnything(valueType, r, m, pMeta);
			setName(valueType, value, key);
			m.put(key, value);
		}

		return m;
	}

	private static int skipBlanksAndCountIndent(ParserReader r) throws IOException {
		int indent = 0;
		int c;
		while ((c = r.read()) != -1) {
			if (c == ' ') {
				indent++;
			} else if (c == '\n' || c == '\r') {
				indent = 0;
			} else if (c == '\t') {
				indent++;
			} else {
				r.unread();
				break;
			}
		}
		return indent;
	}

	private static void unreadSpaces(ParserReader r, int count) throws IOException {
		for (int i = 0; i < count; i++)
			r.unread();
	}

	private String readBlockMappingKey(ParserReader r) throws IOException, ParseException {
		int c = r.peek();
		if (c == '\'')
			return readSingleQuotedString(r);
		if (c == '"')
			return readDoubleQuotedString(r);
		var sb = new StringBuilder();
		while ((c = r.read()) != -1) {
			if (c == ':') {
				int next = r.peek();
				if (next == ' ' || next == '\n' || next == '\r' || next == -1) {
					r.unread();
					break;
				}
				sb.append((char)c);
			} else if (c == '\n' || c == '\r') {
				r.unread();
				break;
			} else {
				sb.append((char)c);
			}
		}
		String key = sb.toString().trim();
		if (isYamlNull(key))
			return null;
		return key;
	}

	// ==========================================
	// Block mapping for beans
	// ==========================================
	private <T> BeanMap<T> readIntoBeanMap(ParserReader r, BeanMap<T> m) throws IOException, ParseException, ExecutableException {
		int c = r.peek();
		if (c == '{') {
			return readIntoBeanMapFlow(r, m);
		}
		return readIntoBeanMapBlock(r, m, 0);
	}

	private <T> BeanMap<T> readIntoBeanMapFlow(ParserReader r, BeanMap<T> m) throws IOException, ParseException, ExecutableException {

		// S1: Looking for outer {
		// S2: Looking for attrName start.
		// S3: Found attrName end, looking for :.
		// S4: Found :, looking for valStart.
		// S5: Looking for , or }

		var state = S1;
		var currAttr = "";
		int c = 0;
		var pb = swapParentBean(m.getBean(false));
		mark();
		try {
			while (c != -1) {
				c = r.read();
				if (state == S1) {
					if (c == '{')
						state = S2;
					else if (isWhitespace(c))
						continue;
					else
						break;
				} else if (state == S2) {
					if (c == '}') {
						return m;
					} else if (isWhitespace(c)) {
						continue;
					} else {
						r.unread();
						mark();
						currAttr = readFlowMappingKey(r);
						if (currAttr == null)
							throw new ParseException(this, "Null property name encountered for parse type %s", m.getBeanInfo());
						state = S3;
					}
				} else if (state == S3) {
					if (c == ':')
						state = S4;
					else if (isWhitespace(c))
						continue;
				} else if (state == S4) {
					if (isWhitespace(c))
						continue;
					if (! currAttr.equals(getBeanTypePropertyName((ClassMeta<?>) m.getBeanInfo()))) {
						var pm = m.getPropertyMeta(currAttr);
						setCurrentProperty(pm);
						if (pm == null) {
							onUnknownProperty(currAttr, m, readAnything(object(), r.unread(), m.getBean(false), null));
							unmark();
						} else {
							unmark();
							var cm = (ClassMeta<?>) pm.getBeanInfo();
							Object value = readAnything(cm, r.unread(), m.getBean(false), pm);
							setName(cm, value, currAttr);
							try {
								pm.set(m, currAttr, value);
							} catch (BeanRuntimeException e) {
								onBeanSetterException(pm, e);
								throw e;
							}
						}
						setCurrentProperty(null);
					}
					state = S5;
				} else if (state == S5) {
					if (c == ',')
						state = S2;
					else if (isWhitespace(c))
						continue;
					else if (c == '}') {
						return m;
					}
				}
			}
			if (state == S1)
				throw new ParseException(this, "Expected '{' at beginning of YAML flow mapping.");
			if (state == S2)
				throw new ParseException(this, "Could not find attribute name in YAML flow mapping.");
			if (state == S3)
				throw new ParseException(this, "Could not find ':' following attribute name in YAML flow mapping.");
			if (state == S4)
				throw new ParseException(this, "Expected value in YAML flow mapping.");
			if (state == S5)
				throw new ParseException(this, "Could not find '}' marking end of YAML flow mapping.");
		} finally {
			unmark();
			swapParentBean(pb);
		}

		return null; // Unreachable.
	}

	private <T> BeanMap<T> readIntoBeanMapBlock(ParserReader r, BeanMap<T> m, int parentIndent) throws IOException, ParseException, ExecutableException {

		int blockIndent = -1;

		var pb = swapParentBean(m.getBean(false));
		mark();
		try {
			while (true) {
				int consumed = skipBlanksAndCountIndent(r);
				int lineIndent = r.getPosition().getColumn();
				int c = r.peek();
				if (c == -1)
					break;

				if (blockIndent == -1) {
					if (lineIndent <= parentIndent && parentIndent > 0) {
						unreadSpaces(r, consumed);
						break;
					}
					blockIndent = lineIndent;
				}

				if (lineIndent < blockIndent) {
					unreadSpaces(r, consumed);
					break;
				}

				c = r.peek();
				if (c == '#') {
					skipToEndOfLine(r);
					continue;
				}

				String currAttr = trim(readBlockMappingKey(r));
				if (currAttr == null)
					throw new ParseException(this, "Null property name encountered for parse type %s", m.getBeanInfo());

				c = r.read(); // Should be ':'
				if (c != ':')
					throw new ParseException(this, "Expected ':' after attribute name in YAML block mapping, found '%s'", (char)c);

				if (! currAttr.equals(getBeanTypePropertyName((ClassMeta<?>) m.getBeanInfo()))) {
					var pm = m.getPropertyMeta(currAttr);
					setCurrentProperty(pm);
					if (pm == null) {
						c = r.peek();
						if (c == ' ')
							r.read();
						Object v = isNullBlockValue(r, blockIndent) ? null : readAnything(object(), r, m.getBean(false), null);
						onUnknownProperty(currAttr, m, v);
						unmark();
					} else {
						unmark();
						var cm = (ClassMeta<?>) pm.getBeanInfo();
						c = r.peek();
						if (c == ' ')
							r.read();
						Object value = isNullBlockValue(r, blockIndent) ? null : readAnything(cm, r, m.getBean(false), pm);
						setName(cm, value, currAttr);
						try {
							pm.set(m, currAttr, value);
						} catch (BeanRuntimeException e) {
							onBeanSetterException(pm, e);
							throw e;
						}
					}
					setCurrentProperty(null);
				} else {
					// Consume the type-property value so its content cannot be mistaken for the next key.
					c = r.peek();
					if (c == ' ')
						r.read();
					if (! isNullBlockValue(r, blockIndent))
						readAnything(object(), r, m.getBean(false), null);
					unmark();
				}
				mark();
			}
		} finally {
			unmark();
			swapParentBean(pb);
		}

		return m;
	}

	// ==========================================
	// Block sequence: - value\n- value\n...
	// ==========================================
	private <E> Collection<E> readBlockSequence(ParserReader r, Collection<E> l, ClassMeta<?> type, BeanPropertyMeta pMeta, int parentIndent) throws IOException, ParseException, ExecutableException {

		int blockIndent = -1;
		int argIndex = 0;

		while (true) {
			int consumed = skipBlanksAndCountIndent(r);
			int lineIndent = r.getPosition().getColumn();
			int c = r.peek();
			if (c == -1)
				break;

			if (blockIndent == -1) {
				if (lineIndent <= parentIndent && parentIndent > 0) {
					unreadSpaces(r, consumed);
					break;
				}
				blockIndent = lineIndent;
			}

			if (lineIndent < blockIndent) {
				unreadSpaces(r, consumed);
				break;
			}

			c = r.peek();
			if (c == '#') {
				skipToEndOfLine(r);
				continue;
			}
			if (c != '-') {
				unreadSpaces(r, lineIndent);
				break;
			}

			r.read(); // consume '-'
			c = r.peek();
			if (c != ' ' && c != '\n' && c != '\r' && c != -1)
				throw new ParseException(this, "Expected space or line terminator after '-' in YAML block sequence, but found '%s'.", (char)c);

			if (c == ' ')
				r.read(); // consume space after '-'

			ClassMeta<?> elementType = type.isArgs() ? type.getArg(argIndex++) : type.getElementType();
			l.add((E)readAnything(elementType, r, l, pMeta));
		}

		return l;
	}

	// ==========================================
	// Single-quoted string: 'hello ''world'''
	// ==========================================
	private String readSingleQuotedString(ParserReader r) throws IOException, ParseException {
		int c = r.read(); // consume opening '
		if (c != '\'')
			throw new ParseException(this, "Expected single quote to start string.");

		var sb = new StringBuilder();
		while ((c = r.read()) != -1) {
			if (c == '\'') {
				int next = r.peek();
				if (next == '\'') {
					r.read(); // consume escaped '
					sb.append('\'');
				} else {
					return sb.toString();
				}
			} else {
				sb.append((char)c);
			}
		}
		throw new ParseException(this, "Could not find end of single-quoted YAML string.");
	}

	// ==========================================
	// Double-quoted string: "hello \"world\"\n"
	// ==========================================
	private String readDoubleQuotedString(ParserReader r) throws IOException, ParseException {
		int c = r.read(); // consume opening "
		if (c != '"')
			throw new ParseException(this, "Expected double quote to start string.");

		var sb = new StringBuilder();
		while ((c = r.read()) != -1) {
			if (c == '\\') {
				c = r.read();
				// @formatter:off
				switch (c) {
					case '\\': sb.append('\\'); break;
					case '"': sb.append('"'); break;
					case 'n': sb.append('\n'); break;
					case 't': sb.append('\t'); break;
					case 'r': sb.append('\r'); break;
					case '0': sb.append('\0'); break;
					case 'a': sb.append('\u0007'); break;
					case 'b': sb.append('\b'); break;
					case 'f': sb.append('\f'); break;
					case 'e': sb.append('\u001b'); break;
					case '/': sb.append('/'); break;
					case 'x': {
						String hex = r.read(2);
						try {
							sb.append((char)Integer.parseInt(hex, 16));
						} catch (@SuppressWarnings("unused") NumberFormatException e) {
							throw new ParseException(this, "Invalid \\x escape sequence in YAML string.");
						}
						break;
					}
					case 'u': {
						String hex = r.read(4);
						try {
							sb.append((char)Integer.parseInt(hex, 16));
						} catch (@SuppressWarnings("unused") NumberFormatException e) {
							throw new ParseException(this, "Invalid \\u escape sequence in YAML string.");
						}
						break;
					}
					default:
						throw new ParseException(this, "Invalid escape sequence '\\%s' in YAML string.", (char)c);
				}
				// @formatter:on
			} else if (c == '"') {
				return sb.toString();
			} else {
				sb.append((char)c);
			}
		}
		throw new ParseException(this, "Could not find end of double-quoted YAML string.");
	}

	// ==========================================
	// Plain scalar (unquoted)
	// ==========================================
	private static String readPlainScalar(ParserReader r, int indent) throws IOException {
		var sb = new StringBuilder();
		int c;
		while ((c = r.read()) != -1) {
			if (c == '\n' || c == '\r') {
				r.unread();
				break;
			}
			if (c == ':') {
				int next = r.peek();
				if (next == ' ' || next == '\n' || next == '\r' || next == -1) {
					r.unread(); // unread ':'
					break;
				}
				sb.append((char)c);
			} else if (c == ' ') {
				int next = r.peek();
				if (next == '#') {
					// rest of line is comment
					r.unread();
					break;
				}
				sb.append((char)c);
			} else if ((c == ',' || c == '}' || c == ']') || (c == '#' && sb.isEmpty())) {
				r.unread();
				break;
			} else {
				sb.append((char)c);
			}
		}
		String result = sb.toString();
		// Trim trailing whitespace
		int end = result.length();
		while (end > 0 && result.charAt(end - 1) == ' ')
			end--;
		return result.substring(0, end);
	}

	// ==========================================
	// Block scalar: | or >
	// ==========================================
	private String readBlockScalar(ParserReader r, char indicator) throws IOException, ParseException {
		r.read(); // consume '|' or '>'

		// Parse indicator line for chomping
		char chomping = ' '; // default = clip
		int c;
		while ((c = r.read()) != -1) {
			if (c == '-') {
				chomping = '-'; // strip
			} else if (c == '+') {
				chomping = '+'; // keep
			} else if (c == '\n' || c == '\r') {
				if (c == '\r') {
					int next = r.peek();
					if (next == '\n')
						r.read();
				}
				break;
			} else if (c >= '1' && c <= '9') {
				// explicit indent indicator, ignore for now (auto-detect below)
			} else if (c == ' ' || c == '\t') {
				continue;
			} else {
				throw new ParseException(this, "Unexpected character '%s' in YAML block scalar indicator.", (char)c);
			}
		}

		// Read the block content
		int blockIndent = -1;
		var lines = new ArrayList<String>();
		int trailingNewlines = 0;

		while (true) {
			// Count leading spaces
			int spaces = 0;
			while ((c = r.read()) != -1) {
				if (c == ' ')
					spaces++;
				else
					break;
			}

			if (c == -1) {
				break;
			}

			if (c == '\n' || c == '\r') {
				// Empty line.  Only tracked via trailingNewlines here -- the "" placeholder is added to
				// `lines` once, either by the flush below (once the next content line is reached, for an
				// interior blank run) or never at all (for a run of blank lines trailing the last content
				// line, which chomping='+' replays directly from trailingNewlines instead -- see below).
				trailingNewlines++;
				if (c == '\r' && r.peek() == '\n')
					r.read();
				continue;
			}

			if (blockIndent == -1) {
				blockIndent = spaces;
			}

			if (spaces < blockIndent) {
				// End of block, push back everything
				r.unread(); // push back non-space char
				for (int i = 0; i < spaces; i++)
					r.unread();
				break;
			}

			// Read rest of line
			var lineSb = new StringBuilder();
			// Include extra spaces beyond blockIndent
			for (int i = blockIndent; i < spaces; i++)
				lineSb.append(' ');
			lineSb.append((char)c);
			while ((c = r.read()) != -1) {
				if (c == '\n' || c == '\r') {
					if (c == '\r' && r.peek() == '\n')
						r.read();
					break;
				}
				lineSb.append((char)c);
			}

			// Account for any blank lines that preceded this content line
			for (int i = 0; i < trailingNewlines; i++)
				lines.add("");
			trailingNewlines = 0;
			lines.add(lineSb.toString());

			if (c == -1)
				break;
		}

		// Build the result based on indicator and chomping
		var sb = new StringBuilder();
		for (int i = 0; i < lines.size(); i++) {
			String line = lines.get(i);
			if (indicator == '|') {
				// Literal: preserve newlines
				if (i > 0)
					sb.append('\n');
				sb.append(line);
			} else {
				// Folded: single newlines -> space, blank-line runs preserved as that many newlines.
				// Each blank line contributes its own '\n' via the "line.isEmpty()" arm below; a content
				// line immediately following a blank run needs no additional separator of its own (that
				// would double-count the boundary), so it's the "line.isEmpty()" check alone -- not an OR
				// against the *previous* line's emptiness -- that decides whether a newline is due here.
				if (i > 0) {
					if (line.isEmpty()) {
						sb.append('\n');
					} else if (! lines.get(i - 1).isEmpty()) {
						sb.append(' ');
					}
				}
				sb.append(line);
			}
		}

		// Apply chomping
		if (chomping == '-') {
			// strip: no trailing newline
		} else if (chomping == '+') {
			// keep: preserve all trailing newlines
			sb.append('\n');
			for (int i = 0; i < trailingNewlines; i++)
				sb.append('\n');
		} else {
			// clip (default): single trailing newline
			sb.append('\n');
		}

		return sb.toString();
	}

	// ==========================================
	// Helper methods
	// ==========================================

	private static void skipWhitespaceAndComments(ParserReader r) throws IOException {
		int c;
		while ((c = r.read()) != -1) {
			if (c == '#') {
				// Skip to end of line
				while ((c = r.read()) != -1) {
					if (c == '\n' || c == '\r')
						break;
				}
			} else if (!isWhitespace(c)) {
				r.unread();
				return;
			}
		}
	}

	private static void skipDocumentMarker(ParserReader r) throws IOException {
		int c = r.peek();
		if (c == '-') {
			r.read();
			int c2 = r.peek();
			if (c2 == '-') {
				r.read();
				int c3 = r.peek();
				if (c3 == '-') {
					r.read();
					// '---' found, skip rest of line
					skipToEndOfLine(r);
					return;
				}
				r.unread(); // unread second '-'
			}
			r.unread(); // unread first '-'
		} else if (c == '.') {
			r.read();
			int c2 = r.peek();
			if (c2 == '.') {
				r.read();
				int c3 = r.peek();
				if (c3 == '.') {
					r.read();
					// '...' found, skip rest of line
					skipToEndOfLine(r);
					return;
				}
				r.unread();
			}
			r.unread();
		}
	}

	private static void skipToEndOfLine(ParserReader r) throws IOException {
		int c;
		while ((c = r.read()) != -1) {
			if (c == '\n' || c == '\r')
				return;
		}
	}

	private static boolean isWhitespace(int c) {
		return c == ' ' || c == '\t' || c == '\n' || c == '\r';
	}

	private static Object resolveScalarType(String s) {
		if (s == null || "null".equals(s) || "~".equals(s) || s.isEmpty())
			return null;
		if ("true".equals(s) || "True".equals(s) || "TRUE".equals(s))
			return Boolean.TRUE;
		if ("false".equals(s) || "False".equals(s) || "FALSE".equals(s))
			return Boolean.FALSE;

		Object num = tryParseNumber(s);
		if (num != null)
			return num;
		return s;
	}

	private static Object tryParseNumber(String s) {
		if (s.isEmpty())
			return null;
		char first = s.charAt(0);
		if (first != '-' && first != '+' && (first < '0' || first > '9') && first != '.')
			return null;
		try {
			if (s.contains(".") || s.contains("e") || s.contains("E")) {
				Double d = Double.parseDouble(s);
				return (!d.isInfinite() && !d.isNaN()) ? d : null;
			}
			return tryParseIntegerOrLong(s);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return null;
		}
	}

	private static Object tryParseIntegerOrLong(String s) {
		try {
			return Integer.valueOf(s);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			try {
				return Long.valueOf(s);
			} catch (@SuppressWarnings("unused") NumberFormatException e2) {
				return null;
			}
		}
	}
}
