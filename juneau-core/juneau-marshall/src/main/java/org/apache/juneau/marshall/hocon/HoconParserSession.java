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
package org.apache.juneau.marshall.hocon;

import static org.apache.juneau.commons.utils.ObjectUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;
import java.util.function.Function;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session for parsing HOCON format into POJOs.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy.
	"java:S135", // readArrayOrConcat uses two distinct breaks — one for standard HOCON terminators, one for unquoted keys after arrays/objects; merging them would obscure intent
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for this specific logic.
	"java:S6541", // Brain method acceptable for this parser state machine.
	"resource", // Closeable resources are owned by the caller's parser session; Eclipse JDT @Owning warning is by design.
	"unchecked" // Type erasure on reflective/generic cast; element type is verified at call site.
})
public class HoconParserSession extends ReaderParserSession implements RecordReadable {

	private static final String[] EMPTY_PATH = new String[0];

	/**
	 * Builder for HOCON parser session.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final HoconParser hoconParser;

		protected Builder(HoconParser ctx) {
			super(reqnn("ctx", ctx));
			this.hoconParser = ctx;
		}

		@Override
		public HoconParserSession build() {
			return new HoconParserSession(this);
		}
	}

	/**
	 * Creates a session builder.
	 *
	 * @param ctx The parser context.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return The builder.
	 */
	public static Builder create(HoconParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final HoconParser hoconParser;

	protected HoconParserSession(Builder builder) {
		super(builder);
		hoconParser = builder.hoconParser;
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
		var tokenizer = new HoconTokenizer(new StringReader(inputStr));
		var root = readRoot(tokenizer, type);
		if (root == null)
			return null;
		if (hoconParser.resolveSubstitutions && root instanceof HoconValue.HoconObject rootObj) {
			var resolver = new HoconResolver(rootObj);
			resolver.resolve();
		}
		var map = hoconToMap(root, type, null);
		return (T) convertToBean(map, type, null);
	}

	/*
	 * Reads the document root.  The root is normally an object (braced or braceless), but a root that starts
	 * with '[' is an array, and a root scalar (as written for a root string, byte[] or Optional value) is read
	 * as a single value when the target type is neither a bean, a map nor Object.
	 */
	private HoconValue readRoot(HoconTokenizer t, ClassMeta<?> type) throws IOException, ParseException {
		t.skipWhitespaceAndComments();
		var peek = t.peek();
		if (peek.type() == HoconTokenizer.TokenType.EOF)
			return null;
		if (peek.type() == HoconTokenizer.TokenType.LBRACE) {
			t.read();
			return readObject(t, null, new String[0]);
		}
		if (peek.type() == HoconTokenizer.TokenType.LBRACKET)
			return readValueOrConcat(t);
		if (isScalarRootType(type) && isScalarToken(peek.type()))
			return readValueOrConcat(t);
		return readRootBraceless(t);
	}

	private static boolean isScalarToken(HoconTokenizer.TokenType tt) {
		return switch (tt) {
			case UNQUOTED_STRING, QUOTED_STRING, TRIPLE_QUOTED, NUMBER, TRUE, FALSE, NULL -> true;
			default -> false;
		};
	}

	private boolean isScalarRootType(ClassMeta<?> type) {
		if (type == null || type.isObject())
			return false;
		var t = type;
		if (t.isOptional() && t.getElementType() != null)
			t = t.getElementType();
		// A type swapped to a bean is written as an object, not as a scalar.
		return ! (t.isBean() || t.isMap() || t.isObject() || nn(getParseBeanMeta(t)));
	}

	private HoconValue.HoconObject readRootBraceless(HoconTokenizer t) throws IOException, ParseException {
		var root = new HoconValue.HoconObject();
		while (t.peek().type() != HoconTokenizer.TokenType.EOF) {
			var path = readPath(t);
			if (path == null || path.length == 0)
				break;
			t.skipWhitespaceAndComments();
			var next = t.peek();
			if (next.type() == HoconTokenizer.TokenType.LBRACE) {
				t.read();
				var nested = readObject(t, root, path);
				var existing = root.getPath(path);
				if (existing instanceof HoconValue.HoconObject existingObj)
					existingObj.merge(nested);
				else
					root.setPath(path, nested);
			} else if (next.type() == HoconTokenizer.TokenType.PLUS_EQUALS) {
				t.read();
				t.skipWhitespaceAndComments();
				var value = readValueOrConcat(t);
				var existing = root.getPath(path);
				if (existing instanceof HoconValue.HoconArray arr)
					arr.add(value);
				else {
					var newArr = new HoconValue.HoconArray();
					if (existing != null)
						newArr.add(existing);
					newArr.add(value);
					root.setPath(path, newArr);
				}
			} else if (next.type() == HoconTokenizer.TokenType.EQUALS || next.type() == HoconTokenizer.TokenType.COLON) {
				t.read();
				t.skipWhitespaceAndComments();
				var value = readValueOrConcat(t);
				value = resolveSelfRefConcatIfNeeded(value, path, root);
				root.setPath(path, value);
			} else {
				throw new ParseException(this, "Expected =, : or brace at line %s", t.getLine());
			}
			t.skipWhitespaceAndComments();
			if (t.peek().type() == HoconTokenizer.TokenType.NEWLINE || t.peek().type() == HoconTokenizer.TokenType.COMMA)
				t.read();
		}
		return root;
	}

	private String[] readPath(HoconTokenizer t) throws IOException, ParseException {
		var tok = t.read();
		String first = switch (tok.type()) {
			case EOF -> null;
			case UNQUOTED_STRING -> isTrimStrings() ? tok.stringValue().trim() : tok.stringValue();
			case QUOTED_STRING, TRIPLE_QUOTED -> isTrimStrings() ? tok.stringValue().trim() : tok.stringValue();
			case NULL -> null;
			case TRUE -> "true";
			case FALSE -> "false";
			case NUMBER -> tok.numberValue().toString();
			default -> throw new ParseException(this, "Expected key at line %s", t.getLine());
		};
		if (first == null)
			return EMPTY_PATH;
		var path = new ArrayList<String>();
		if (tok.type() == HoconTokenizer.TokenType.UNQUOTED_STRING && first.contains(".") && !first.startsWith("."))
			path.addAll(Arrays.asList(first.split("\\.", -1)));
		else {
			// A quoted key is taken literally (it can be empty or start with a dot); only an unquoted one is trimmed of a leading dot.
			var quoted = tok.type() != HoconTokenizer.TokenType.UNQUOTED_STRING;
			var comp = !quoted && first.startsWith(".") ? first.substring(1) : first;
			if (quoted || !comp.isEmpty())
				path.add(comp);
			t.skipWhitespaceAndComments();
			while (t.peek().type() == HoconTokenizer.TokenType.UNQUOTED_STRING
					|| t.peek().type() == HoconTokenizer.TokenType.QUOTED_STRING
					|| t.peek().type() == HoconTokenizer.TokenType.TRIPLE_QUOTED) {
				var nextTok = t.read();
				var next = nextTok.stringValue();
				var nextQuoted = nextTok.type() != HoconTokenizer.TokenType.UNQUOTED_STRING;
				var part = !nextQuoted && next.startsWith(".") ? next.substring(1) : next;
				if (nextQuoted || !part.isEmpty())
					path.add(part);
				checkPathLength(path.size());
				t.skipWhitespaceAndComments();
			}
		}
		checkPathLength(path.size());
		return path.toArray(String[]::new);
	}

	private void checkPathLength(int length) throws ParseException {
		if (length > getMaxParseDepth())
			throw new ParseException(this, "Maximum parse depth exceeded for key path (%s).", getMaxParseDepth());
	}

	/**
	 * Parses a value, supporting HOCON concatenation: adjacent values on the same line
	 * are concatenated (strings) or merged (objects/arrays).
	 */
	private HoconValue readValueOrConcat(HoconTokenizer t) throws IOException, ParseException {
		var values = new ArrayList<HoconValue>();
		values.add(readValue(t));
		while (true) {
			t.skipWhitespaceAndCommentsExceptNewlines();
			var peek = t.peekNoSkip();
			if (peek.type() == HoconTokenizer.TokenType.NEWLINE
					|| peek.type() == HoconTokenizer.TokenType.COMMA
					|| peek.type() == HoconTokenizer.TokenType.RBRACE
					|| peek.type() == HoconTokenizer.TokenType.RBRACKET
					|| peek.type() == HoconTokenizer.TokenType.EQUALS
					|| peek.type() == HoconTokenizer.TokenType.PLUS_EQUALS
					|| peek.type() == HoconTokenizer.TokenType.EOF)
				break;
			// HOCON: newline ends concatenation; unquoted string after array/object is next key, not concat
			var last = values.isEmpty() ? null : values.get(values.size() - 1);
			if (peek.type() == HoconTokenizer.TokenType.UNQUOTED_STRING
					&& (last instanceof HoconValue.HoconArray || last instanceof HoconValue.HoconObject))
				break;
			values.add(readValue(t));
		}
		if (values.size() == 1)
			return values.get(0);
		return combineConcat(values);
	}

	private static HoconValue combineConcat(List<HoconValue> values) {
		if (values.size() == 1)
			return values.get(0);
		var allArrays = values.stream().allMatch(v -> v instanceof HoconValue.HoconArray);
		var allObjects = values.stream().allMatch(v -> v instanceof HoconValue.HoconObject);
		if (allArrays) {
			var first = (HoconValue.HoconArray) values.get(0);
			for (var i = 1; i < values.size(); i++)
				first.concat((HoconValue.HoconArray) values.get(i));
			return first;
		}
		if (allObjects) {
			var first = (HoconValue.HoconObject) values.get(0);
			for (var i = 1; i < values.size(); i++)
				first.merge((HoconValue.HoconObject) values.get(i));
			return first;
		}
		var concat = new HoconValue.HoconConcat();
		for (var v : values)
			concat.add(v);
		return concat;
	}

	private String[] concatenatePaths(String[] prefix, String[] path) throws ParseException {
		checkPathLength(prefix.length + path.length);
		var result = new String[prefix.length + path.length];
		System.arraycopy(prefix, 0, result, 0, prefix.length);
		System.arraycopy(path, 0, result, prefix.length, path.length);
		return result;
	}

	private HoconValue resolveSelfRefConcatIfNeeded(HoconValue value, String[] fullPath,
			HoconValue.HoconObject root) throws ParseException {
		if (! hoconParser.resolveSubstitutions || !(value instanceof HoconValue.HoconConcat concat))
			return value;
		var pathStr = String.join(".", fullPath);
		if (!concat.referencesPath(pathStr))
			return value;
		var existing = root.getPath(fullPath);
		if (existing == null)
			return value;
		var resolver = new HoconResolver(root);
		Function<String,HoconValue> lookup = p -> eq(p, pathStr) ? existing : resolver.lookup(p);
		return resolver.resolveConcatWithLookup(concat, lookup);
	}

	private HoconValue readValue(HoconTokenizer t) throws IOException, ParseException {
		var tok = t.peek();
		return switch (tok.type()) {
			case UNQUOTED_STRING, QUOTED_STRING, TRIPLE_QUOTED -> {
				t.read();
				var s = isTrimStrings() ? tok.stringValue().trim() : tok.stringValue();
				yield new HoconValue.HoconString(s);
			}
			case NUMBER -> {
				t.read();
				yield new HoconValue.HoconNumber(tok.numberValue());
			}
			case TRUE -> {
				t.read();
				yield new HoconValue.HoconBoolean(true);
			}
			case FALSE -> {
				t.read();
				yield new HoconValue.HoconBoolean(false);
			}
			case NULL -> {
				t.read();
				yield new HoconValue.HoconNull();
			}
			case LBRACE -> {
				t.read();
				yield readObject(t, null, new String[0]);
			}
			case LBRACKET -> {
				t.read();
				yield readArray(t);
			}
			case SUBSTITUTION, OPT_SUBSTITUTION -> {
				var st = t.read();
				yield new HoconValue.HoconSubstitution(st.stringValue(), tok.type() == HoconTokenizer.TokenType.OPT_SUBSTITUTION);
			}
			case EOF -> null;
			default -> throw new ParseException(this, "Unexpected token %s at line %s", tok.type(), t.getLine());
		};
	}

	private HoconValue.HoconObject readObject(HoconTokenizer t, HoconValue.HoconObject root, String[] pathPrefix)
			throws IOException, ParseException {
		enterParseDepth();
		try {
			return readObjectImpl(t, root, pathPrefix);
		} finally {
			exitParseDepth();
		}
	}

	private HoconValue.HoconObject readObjectImpl(HoconTokenizer t, HoconValue.HoconObject root, String[] pathPrefix)
			throws IOException, ParseException {
		var obj = new HoconValue.HoconObject();
		var effectiveRoot = or(root, obj);
		t.skipWhitespaceAndComments();
		while (t.peek().type() != HoconTokenizer.TokenType.RBRACE && t.peek().type() != HoconTokenizer.TokenType.EOF) {
			var path = readPath(t);
			if (path == null || path.length == 0)
				break;
			t.skipWhitespaceAndComments();
			var next = t.peek();
			if (next.type() == HoconTokenizer.TokenType.LBRACE) {
				t.read();
				var nested = readObject(t, effectiveRoot, concatenatePaths(pathPrefix, path));
				var existing = obj.getPath(path);
				if (existing instanceof HoconValue.HoconObject existingObj)
					existingObj.merge(nested);
				else
					obj.setPath(path, nested);
			} else if (next.type() == HoconTokenizer.TokenType.PLUS_EQUALS) {
				t.read();
				t.skipWhitespaceAndComments();
				var value = readValueOrConcat(t);
				var existing = obj.getPath(path);
				if (existing instanceof HoconValue.HoconArray arr)
					arr.add(value);
				else {
					var newArr = new HoconValue.HoconArray();
					if (existing != null)
						newArr.add(existing);
					newArr.add(value);
					obj.setPath(path, newArr);
				}
			} else if (next.type() == HoconTokenizer.TokenType.EQUALS || next.type() == HoconTokenizer.TokenType.COLON) {
				t.read();
				t.skipWhitespaceAndComments();
				var value = readValueOrConcat(t);
				var fullPath = concatenatePaths(pathPrefix, path);
				value = resolveSelfRefConcatIfNeeded(value, fullPath, effectiveRoot);
				obj.setPath(path, value);
			} else {
				throw new ParseException(this, "Expected =, : or brace at line %s", t.getLine());
			}
			// skipWhitespaceAndComments is a no-op while a token is cached (see HoconTokenizer), so a
			// closing `}` already peeked by readArrayOrConcat's concat loop is preserved here and the
			// loop terminates naturally via the while-condition above rather than chewing through a
			// newline that belongs to an enclosing scope.
			t.skipWhitespaceAndComments();
			if (t.peek().type() == HoconTokenizer.TokenType.COMMA || t.peek().type() == HoconTokenizer.TokenType.NEWLINE)
				t.read();
			t.skipWhitespaceAndComments();
		}
		if (t.peek().type() == HoconTokenizer.TokenType.RBRACE)
			t.read();
		return obj;
	}

	private HoconValue.HoconArray readArray(HoconTokenizer t) throws IOException, ParseException {
		enterParseDepth();
		try {
			return readArrayImpl(t);
		} finally {
			exitParseDepth();
		}
	}

	private HoconValue.HoconArray readArrayImpl(HoconTokenizer t) throws IOException, ParseException {
		var arr = new HoconValue.HoconArray();
		t.skipWhitespaceAndComments();
		while (t.peek().type() != HoconTokenizer.TokenType.RBRACKET && t.peek().type() != HoconTokenizer.TokenType.EOF) {
			// Elements inside [ ... ] are separated by COMMA or NEWLINE (handled below), so each
			// readArrayOrConcat call returns a single element.  HOCON array-concatenation
			// (`[a,b] [c,d]` ≡ `[a,b,c,d]`) is performed inside readArrayOrConcat when adjacent
			// arrays appear without a separator; the result is already a flattened HoconArray at
			// that point.  Here we must add the element as-is so nested arrays like
			// `[[1,2,3], [4,5,6]]` (with separators) stay nested rather than flattening.
			arr.add(readValueOrConcat(t));
			// readArrayOrConcat's internal concat loop calls peekNoSkip(), which eagerly consumes the
			// closing-bracket char from the underlying reader and stashes it as peeked=RBRACKET.
			// skipWhitespaceAndComments is a no-op while a token is cached (see HoconTokenizer), so it
			// will NOT read past the cached `]` and eat a following newline — a newline that is either
			// the in-array separator for the NEXT element of an enclosing array or a meaningful boundary
			// for an outer scope.  This prevents adjacent newline-separated inner arrays like
			// `[[1,2]\n[3,4]]` from being silently re-merged via HOCON array-concatenation above us.
			// The loop terminates on the cached `]` via the while-condition above.
			t.skipWhitespaceAndComments();
			if (t.peek().type() == HoconTokenizer.TokenType.COMMA || t.peek().type() == HoconTokenizer.TokenType.NEWLINE)
				t.read();
			t.skipWhitespaceAndComments();
		}
		if (t.peek().type() == HoconTokenizer.TokenType.RBRACKET)
			t.read();
		return arr;
	}

	private Object hoconToMap(HoconValue val, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		enterParseDepth();
		try {
			return hoconToMapImpl(val, type, pMeta);
		} finally {
			exitParseDepth();
		}
	}

	private Object hoconToMapImpl(HoconValue val, ClassMeta<?> type, BeanPropertyMeta pMeta0) throws ParseException {
		if (val == null)
			return null;
		// STRING values targeting byte[] consult the configured BinaryFormat's variant BinarySwap
		// before falling back to the default String → byte[] UTF-8 coercion that the bean binder
		// would otherwise apply at the collection-element / top-level dispatch site.  The
		// bean-property path is unaffected because the per-property MPP install hides the type-level
		// default swap behind the per-property swap on the BeanPropertyMeta.
		//
		// At BinaryFormat.NOT_SET BinarySwap.match returns 0 and no swap fires, but
		// HoconSerializerSession emits byte[] at NOT_SET as a base64 string (to sidestep HOCON's
		// array-concatenation flattening for nested int-array wire forms).  Decode that here as the
		// symmetric fallback so List<byte[]> and top-level byte[] round-trip at NOT_SET.
		if (val.getType() == HoconValue.Type.STRING && type != null && type.inner() == byte[].class) {
			var s = ((HoconValue.HoconString) val).getValue();
			var swap = type.getSwap(this);
			if (swap != null)
				return unswap(swap, s, type);
			try {
				return Base64.getDecoder().decode(s);
			} catch (IllegalArgumentException e) {
				throw new ParseException(this, e, "Invalid base64 value.");
			}
		}
		// Look up bean property metas so nested typed-map properties (Map<K,V> with non-String K) can have
		// their keys coerced via the converter's Map→Map path before the bean binds them.  Collection/Array
		// property types are also surfaced here so the ARRAY branch can thread the parent's element type
		// into recursion and the byte[] swap dispatch above can fire at the right depth.  Other property
		// shapes (Optional, primitive, bean) still pass through as object() so the lazy-typed conversion
		// path stays in place.
		var beanMeta = getParseBeanMeta(type);
		var result = switch (val.getType()) {
			case STRING -> ((HoconValue.HoconString) val).getValue();
			case NUMBER -> ((HoconValue.HoconNumber) val).getValue();
			case BOOLEAN -> ((HoconValue.HoconBoolean) val).getValue();
			case NULL -> null;
			case OBJECT -> {
				var obj = (HoconValue.HoconObject) val;
				var map = newGenericMap();
				for (var e : obj.getMembers().entrySet()) {
					var key = e.getKey();
					// Map entries are read against the declared value type so that nested arrays and typed beans are rebuilt in place.
					ClassMeta<?> childType = (type != null && type.isMap() && nn(type.getValueType())) ? type.getValueType() : object();
					// Children of an untyped object inherit the enclosing property so its type dictionary still applies.
					BeanPropertyMeta childMeta = pMeta0;
					if (beanMeta != null && key != null && neq(key, getBeanTypePropertyName(type))) {
						var pMeta = beanMeta.getPropertyMeta(key);
						if (pMeta != null)
							childMeta = pMeta;
						if (pMeta != null) {
							var cm = (ClassMeta<?>) pMeta.getBeanInfo();
							if (cm != null && (cm.isMap() || cm.isCollectionOrArray() || cm.getSwap(this) != null))
								childType = cm;
						}
					}
					var child = hoconToMap(e.getValue(), childType, childMeta);
					// A swapped bean property arrives as the swap's surrogate form; unswap it here since the
					// bean binder only sees the already-generic map.
					var childSwap = childType.isObject() ? null : childType.getSwap(this);
					if (nn(childSwap) && child instanceof Map && ! childType.isMap() && ! childType.isCollectionOrArray())
						child = unswap(childSwap, convertToMemberType(null, child, childSwap.getSwapClassMeta(this)), childType);
					map.put(key, child);
				}
				// An untyped object carrying a type name becomes the bean that the name selects.
				if ((type == null || type.isObject()) && map.containsKey(getBeanTypePropertyName(type)))
					yield cast(map, pMeta0, type == null ? object() : type);
				// A bean-typed element (e.g. inside a nested list) is bound here since only the root is bound afterwards.
				if (type != null && type.isBean() && ! map.isEmpty())
					yield convertToBean(map, type, pMeta0);
				yield map;
			}
			case ARRAY -> {
				var arr = (HoconValue.HoconArray) val;
				var list = newGenericList();
				var elType = (type != null && type.isCollectionOrArray()) ? coalesce(type.getElementType(), object()) : object();
				for (var el : arr.getElements()) {
					list.add(hoconToMap(el, elType, pMeta0));
				}
				// A nested array target (e.g. A[][][] inside a List) is rebuilt as an array of the declared component type.
				yield (type != null && type.isArray()) ? convertToMemberType(null, list, type) : list;
			}
			default -> null;
		};
		// If the enclosing target is a typed Map (e.g. Map<TestEnum,String>), coerce keys / values
		// via the converter's findMapConversion so the bean property binder gets a properly-keyed map.
		if (result instanceof Map<?,?> result2 && type != null && type.isMap()
				&& type.getKeyType() != null && !type.getKeyType().isObject())
			return convertToMemberType(null, result2, type);
		return result;
	}

	private Object convertToBean(Object map, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ExecutableException, ParseException {
		if (map == null)
			return null;
		if (type == null)
			type = object();
		if (map instanceof MarshalledMap mm) {
			var casted = cast(mm, pMeta, type);
			if (casted != map && type.inner().isInstance(casted))
				return casted;
		} else if (map instanceof Map) {
			// Already converted to the typed map by hoconToMap.
			return map;
		}
		// A root byte[] is already decoded (and unswapped) by hoconToMap; swapping it a second time would corrupt it.
		if (map instanceof byte[] && type.isByteArray())
			return map;
		if (!type.isObject()) {
			var swap = type.getSwap(this);
			if (nn(swap)) {
				var sType = swap.getSwapClassMeta(this);
				var swapped = convertToMemberType(null, map, sType);
				return unswap(swap, swapped, type);
			}
			var result = convertToMemberType(null, map, type);
			if (type.isBean() && result != null && map instanceof MarshalledMap mm2)
				injectAnnotations(mm2, result);
			return result;
		}
		return map;
	}

	private void injectAnnotations(MarshalledMap map, Object bean) throws ExecutableException {
		var bm = toBeanMap(bean);
		for (var entry : map.entrySet()) {
			var key = entry.getKey();
			var pm = bm.getPropertyMeta(key);
			var val = pm == null ? null : getBeanValueSafely(bm, key);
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
	 * parentBean (the nearest enclosing bean), skipping all intermediate containers.  This keeps HOCON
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
}
