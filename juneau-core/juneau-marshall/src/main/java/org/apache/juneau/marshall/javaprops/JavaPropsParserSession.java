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

import static org.apache.juneau.commons.function.Suppliers.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.function.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.parser.*;

/**
 * Session object that lives for the duration of a single use of {@link JavaPropsParser}.
 *
 * <p>
 * This class is NOT thread safe.  It is typically discarded after one-time use.
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for parser session hierarchy
	"java:S3776", // Branching is inherent to tree-to-bean parsing
	"resource" // Closeable resources are owned by the caller's parser session.
})
public class JavaPropsParserSession extends ReaderParserSession {

	/**
	 * Builder class.
	 */
	public static class Builder extends ReaderParserSession.Builder<Builder> {

		private final JavaPropsParser ctx;

		/**
		 * Constructor.
		 *
		 * @param ctx The context creating this session.  Must not be <jk>null</jk>.
		 */
		protected Builder(JavaPropsParser ctx) {
			super(reqnn("ctx", ctx));
			this.ctx = ctx;
		}

		@Override /* Overridden from Session.Builder */
		public JavaPropsParserSession build() {
			return new JavaPropsParserSession(this);
		}
	}

	/**
	 * Creates a new session builder.
	 *
	 * @param ctx The context creating this session.  Must not be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(JavaPropsParser ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final JavaPropsParser ctx;

	// Reads collapsed values.  Built on first use from this session's settings, so a document without collapsed values never builds it.
	private final Memoizer<JsonParser> collapsedParser = memoizer(() -> {
		var b = Json5Parser.create().marshallingContext((MarshallingContext)getContext());
		if (isTrimStrings())
			b = b.trimStrings();
		if (isIncludeInputInErrors())
			b = b.includeInputInErrors();
		if (nn(getNulls()) && getNulls() != Nulls.NOT_SET)
			b = b.nulls(getNulls());
		return b.build();
	});

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected JavaPropsParserSession(Builder builder) {
		super(builder);
		ctx = builder.ctx;
	}

	@Override /* Overridden from ParserSession */
	protected <T> T doRead(ParserPipe pipe, ClassMeta<T> type) throws IOException, ParseException, ExecutableException {
		try (var r = pipe.getParserReader()) { // HTT: javac adds a null check on the exceptional close path of this resource; the body only runs once r is non-null (the null reader is covered by f09_nullReaderReadsNull), so that branch cannot execute.
			if (r == null)
				return null;
			JavaPropsTree tree;
			try {
				tree = readTree(r);
			} catch (IOException e) {
				throw new ParseException(this, e, "%s", e.getMessage());
			}
			if (tree.isEmpty())
				return emptyDocument(type);
			try {
				return convertToType(prepare(tree.build(), type, null), type);
			} catch (IOException e) {
				throw new ParseException(this, e, "%s", e.getMessage());
			}
		}
	}

	/*
	 * Prepares the tree for convertToType().  String leaves that target a byte[] are replaced with their decoded
	 * bytes, and maps carrying a bean type name entry are converted to the named bean class, bottom up.  All other
	 * leaves stay strings and are converted by convertToType().  The walk follows the container structure of the
	 * input, so its depth is bounded by the key-depth limit enforced while reading.
	 */
	@SuppressWarnings({
		"java:S9411", // The element conversion throws the checked ParseException, which List.replaceAll() cannot propagate
		"unchecked" // The containers were created by JavaPropsTree as LinkedHashMap<String,Object> and ArrayList<Object>.
	})
	private Object prepare(Object node, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		if (node == null)
			return node;
		if (type.isOptional()) {
			var et = type.getElementType();
			return o(convert(prepare(node, et, pMeta), et));
		}
		if (node instanceof String str) {
			if (type.isByteArray() && type.getSwap(this) == null) {
				try {
					return BinaryFormat.BASE64.parse(str);
				} catch (IllegalArgumentException e) {
					throw new ParseException(this, e, "Invalid base64 value");
				}
			}
			// A non-static member class needs its enclosing bean, which only exists once the parent is built, so leave the string for convertToType().
			if (type.isObject() || (type.isMemberClass() && type.isNotStatic()))
				return node;
			if (isCollapsed(str, type))
				return readCollapsed(str, type);
			return convertAttrToType(getOuter(), str, type);
		}
		var swap = type.getSwap(this);
		if (nn(swap)) {
			// A map swapped to a bean is prepared as that bean, so its nested values are typed, then unswapped.
			var sType = swap.getSwapClassMeta(this);
			if (sType.isBean())
				return unswap(swap, convert(prepare(node, sType, pMeta), sType), type);
			return node;
		}
		if (node instanceof Map m) {
			Map<String,Object> map = m;
			// An empty map stands for an empty container, which writes no entries; it is restored in the shape the type declares.
			if (map.isEmpty() && (type.isCollection() || type.isArray()))
				return convertToType(new ArrayList<Object>(), type);
			prepareEntries(map, type, pMeta);
			var typeKey = getBeanTypePropertyName(type);
			if (map.get(typeKey) instanceof String tn) {
				var cm = getClassMeta(tn, pMeta, type);
				if (nn(cm)) {
					map.remove(typeKey);
					if (cm != type)
						prepareEntries(map, cm, pMeta);
					return convertToType(map, cm);
				}
			}
		} else if (node instanceof List l) {
			var et = type.isCollection() || type.isArray() ? type.getElementType() : object();
			for (var i = 0; i < l.size(); i++)
				l.set(i, convert(prepare(l.get(i), et, pMeta), et));
		}
		return node;
	}

	/*
	 * A string leaf whose target is an array, collection, map or bean and whose text opens with the matching JSON5
	 * bracket is a collapsed value.  The target type decides, so the same text read into a String or an Object stays text.
	 */
	private boolean isCollapsed(String s, ClassMeta<?> type) {
		var swap = type.getSwap(this);
		var sType = swap == null ? type : swap.getSwapClassMeta(this);
		char open;
		if (sType.isCollection() || (sType.isArray() && ! sType.isByteArray()))
			open = '[';
		else if (sType.isMap() || sType.isBean())
			open = '{';
		else
			return false;
		var i = 0;
		while (i < s.length() && Character.isWhitespace(s.charAt(i)))
			i++;
		return i < s.length() && s.charAt(i) == open;
	}

	private Object readCollapsed(String s, ClassMeta<?> type) throws ParseException {
		try {
			return collapsedParser.get().createSession().validateEnd(true).maxParseDepth(getMaxParseDepth()).build().read(s, type);
		} catch (ParseException e) {
			throw new ParseException(this, e, "Invalid collapsed value: %s", e.getMessage());
		}
	}

	/*
	 * Converts a prepared node to its declared type one level at a time, because convertToType() does not convert the
	 * elements of nested generic collections on its own.
	 */
	private Object convert(Object o, ClassMeta<?> type) throws ParseException {
		if (o == null)
			return type.isOptional() ? Optional.empty() : null;
		return type.isObject() || o instanceof Optional ? o : convertToType(o, type);
	}

	private void prepareEntries(Map<String,Object> map, ClassMeta<?> type, BeanPropertyMeta pMeta) throws ParseException {
		if (type.isBean()) {
			var bm = type.getBeanMeta();
			for (var e : map.entrySet()) {
				var pm = bm.getPropertyMeta(e.getKey());
				if (nn(pm))
					e.setValue(convert(prepare(e.getValue(), (ClassMeta<?>)pm.getBeanInfo(), pm), (ClassMeta<?>)pm.getBeanInfo()));
			}
		} else {
			var vt = type.isMap() ? type.getValueType() : object();
			for (var e : map.entrySet())
				e.setValue(convert(prepare(e.getValue(), vt, pMeta), vt));
		}
	}

	/*
	 * An empty document has no lines, which is how the serializer writes a null, an empty collection and an empty
	 * map, so it reads back as the empty container when the target type is one and as null otherwise.
	 */
	private <T> T emptyDocument(ClassMeta<T> type) throws ParseException {
		if (type.isCollection() || type.isArray())
			return convertToType(new ArrayList<Object>(), type);
		if (type.isMap() || type.isBean())
			return convertToType(newGenericMap(), type);
		return null;
	}

	private JavaPropsTree readTree(Reader r) throws IOException {
		var lines = new JavaPropsLineReader(r, ctx.getMaxLineLength());
		var tree = new JavaPropsTree(this::newGenericMap);
		var maxKey = ctx.getMaxKeyLength();
		var maxDepth = getMaxParseDepth();
		for (var e = lines.next(); e != null; e = lines.next()) {
			var key = e.key();
			if (maxKey > 0 && key.length() > maxKey)
				throw ioex("Key at line %s exceeds maximum allowed length %s", e.line(), maxKey);
			List<Object> path = JavaPropsPath.split(key, maxDepth);
			var value = e.hasValue() ? e.value() : null;
			if (isTrimStrings()) {
				path = path.stream().map(p -> p instanceof String str ? str.trim() : p).toList();
				if (path.stream().anyMatch(p -> p instanceof String str && str.isEmpty()))
					throw ioex("Empty name in key '%s'", key);
				value = tr(value);
			}
			tree.put(path, value);
		}
		return tree;
	}
}
