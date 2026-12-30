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
package org.apache.juneau.marshall.jcs;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.commons.lang.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Session object for {@link JcsSerializer} that produces RFC 8785 canonical JSON.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://www.rfc-editor.org/rfc/rfc8785">RFC 8785 — JSON Canonicalization Scheme</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity acceptable for ECMAScript number formatting and map serialization
	"resource" // Resource management handled externally
})
public class JcsSerializerSession extends JsonSerializerSession {
	/**
	 * Builder class.
	 */
	public static class Builder extends JsonSerializerSession.Builder<Builder> {

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(JcsSerializer ctx) {
			super(reqnn("ctx", ctx));
		}

		@Override
		public JcsSerializerSession build() {
			return new JcsSerializerSession(this);
		}
	}

	/**
	 * Creates a new builder for this object.
	 *
	 * @param ctx The context creating this session.
	 * 	<br>Cannot be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static Builder create(JcsSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected JcsSerializerSession(Builder builder) {
		super(builder);
	}

	@Override /* Overridden from JsonSerializerSession */
	protected boolean isNonFiniteRejected() {
		return false; // The number writer rejects non-finite values.
	}

	/**
	 * Converts a number to ECMAScript-compatible JSON string per RFC 8785.
	 *
	 * @param n The number.
	 * 	<br>Must not be <jk>null</jk>.
	 * @return The serialized string.
	 * @throws SerializeException If the number is NaN or Infinity.
	 */
	public static String toEcmaNumber(Number n) {
		if (n instanceof Double n2) {
			if (Double.isNaN(n2))
				throw new SerializeException("NaN is not permitted in JCS (RFC 8785)");
			if (Double.isInfinite(n2))
				throw new SerializeException("Infinity is not permitted in JCS (RFC 8785)");
			if (n2 == -0.0)
				return "0";
			return formatDouble(n2);
		}
		if (n instanceof Float n2) {
			if (Float.isNaN(n2))
				throw new SerializeException("NaN is not permitted in JCS (RFC 8785)");
			if (Float.isInfinite(n2))
				throw new SerializeException("Infinity is not permitted in JCS (RFC 8785)");
			if (n2 == -0.0f)
				return "0";
			return formatDouble(n2.doubleValue());
		}
		if (n instanceof BigDecimal n2)
			return formatBigDecimal(n2);
		if (n instanceof BigInteger n2)
			return formatBigInteger(n2);
		if (n instanceof Long || n instanceof Integer || n instanceof Short || n instanceof Byte) {
			var l = n.longValue();
			if (l == 0)
				return "0";
			return Long.toString(l);
		}
		return formatDouble(n.doubleValue());
	}

	private static final double ECMA_FIXED_LOW = 1e-6;
	private static final double ECMA_FIXED_HIGH = 1e21;

	private static String formatDouble(double d) {
		if (d == 0.0)
			return "0";
		var abs = Math.abs(d);
		// ECMAScript uses fixed notation for |n| in [1e-6, 1e21), scientific otherwise
		if (abs >= ECMA_FIXED_LOW && abs < ECMA_FIXED_HIGH) {
			var s = BigDecimal.valueOf(d).toPlainString();
			s = stripTrailingZeros(s);
			return s;
		}
		return formatDoubleScientific(d);
	}

	private static String stripTrailingZeros(String s) {
		// Non-regex char scan avoids regex backtracking (java:S8786) while preserving exact semantics.
		if (s.indexOf('.') < 0)
			return s;
		var end = s.length();
		while (end > 0 && s.charAt(end - 1) == '0')
			end--;
		if (end > 0 && s.charAt(end - 1) == '.')
			end--;
		return s.substring(0, end);
	}

	private static String formatDoubleScientific(double d) {
		var s = Double.toString(d);
		var idxE = s.indexOf('E');
		if (idxE < 0)
			idxE = s.indexOf('e');
		if (idxE >= 0) {
			var mantissa = s.substring(0, idxE);
			var exp = s.substring(idxE + 1);
			var expNum = Integer.parseInt(exp);
			// ECMAScript: shorten mantissa (1.0 -> 1, 2.5 -> 2.5)
			mantissa = stripTrailingZeros(mantissa);
			if (eqa(mantissa, "1.0", "1"))
				mantissa = "1";
			else if (mantissa.endsWith(".0"))
				mantissa = mantissa.substring(0, mantissa.length() - 2);
			s = mantissa + 'e' + (expNum >= 0 ? "+" + expNum : String.valueOf(expNum));
		}
		return s;
	}

	@SuppressWarnings({
		"java:S2111" // new BigDecimal(double) is intended: it is the exact binary expansion of the double, which a BigDecimal holding that exact value must be accepted as
	})
	private static String formatBigDecimal(BigDecimal bd) {
		try {
			var d = bd.doubleValue();
			if (Double.isNaN(d) || Double.isInfinite(d))
				throw new SerializeException("BigDecimal value exceeds IEEE 754 double range");
			if (new BigDecimal(d).compareTo(bd) != 0 && BigDecimal.valueOf(d).compareTo(bd) != 0)
				throw new SerializeException("BigDecimal value exceeds IEEE 754 double precision");
			return formatDouble(d);
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw new SerializeException("BigDecimal value exceeds IEEE 754 double range");
		}
	}

	private static String formatBigInteger(BigInteger bi) {
		try {
			var l = bi.longValueExact();
			return Long.toString(l);
		} catch (@SuppressWarnings("unused") ArithmeticException e) {
			throw new SerializeException("BigInteger value exceeds IEEE 754 safe integer range");
		}
	}

	/**
	 * JCS key comparison: UTF-16 code unit ordering per RFC 8785.
	 *
	 * <p>
	 * Null keys (e.g., from {@code HashMap} with null key) sort before non-null.
	 *
	 * @param a First string.
	 * @param b Second string.
	 * @return Comparison result (negative, zero, or positive).
	 */
	public static int jcsCompare(String a, String b) {
		if (a == null)
			return b == null ? 0 : -1;
		if (b == null)
			return 1;
		var len = Math.min(a.length(), b.length());
		for (var i = 0; i < len; i++) {
			var diff = Character.compare(a.charAt(i), b.charAt(i));
			if (diff != 0)
				return diff;
		}
		return Integer.compare(a.length(), b.length());
	}

	/**
	 * Opens a low-level push generator that emits raw JSON (NOT canonical JCS) one structural
	 * event at a time, with the {@link TokenWriter#object(Object)} POJO bridge disabled (the
	 * walker would emit ordinary JSON, not canonical JCS).  Use {@link #writeRecords(Object)}
	 * or {@link #write(Object, Object)} for canonical output.
	 *
	 * @param output The output.
	 * @return A new {@link JsonTokenWriter} with {@code object(...)} disabled.
	 * @throws IOException If the output type is not supported or could not be opened.
	 */
	@Override /* TokenWritable */
	public TokenWriter writeTokens(Object output) throws IOException {
		var walk = new PojoWalker.Options(
			isKeepNullProperties(),
			isTrimEmptyMaps(),
			isTrimEmptyCollections(),
			isSortMaps(),
			isSortCollections(),
			isTrimStrings(),
			getMarshallingContext());
		var settings = new JsonTokenWriter.Settings(
			isUseWhitespace(),
			getMaxIndent(),
			getQuoteChar(),
			isEscapeSolidus(),
			isTrimStrings(),
			false /* simpleAttrs */,
			walk,
			true /* disableObject — JCS canonicalization can't be expressed via the POJO walker */);
		return JsonTokenWriter.forOutput(output, settings);
	}

	/**
	 * Returns a record writer that emits canonical JCS for each value passed to
	 * {@link RecordWriter#write(Object) write(...)} (delegates to this session's
	 * {@link #write(Object, Object)}).
	 *
	 * @param output The output.
	 * @return A new {@link RecordWriter}.
	 * @throws IOException If the output type is not supported or could not be opened.
	 */
	@Override /* RecordWritable */
	public RecordWriter writeRecords(Object output) throws IOException {
		return RecordAdapter.writer(this, output);
	}

	@Override /* RecordWritable */
	public boolean isRecordStreaming() { return false; }

	@Override /* Overridden from JsonSerializerSession */
	protected JsonWriter<?> getJsonWriter(SerializerPipe out) {
		var output = out.getRawOutput();
		if (output instanceof JcsWriter output2)
			return output2;
		var w = new JcsWriter(out.getWriter(), isUseWhitespace(), getMaxIndent(), isEscapeSolidus(), getQuoteChar(), false, isTrimStrings(), getUriResolver());
		out.setWriter(w);
		return w;
	}

	@SuppressWarnings({
		"rawtypes", // Raw types necessary for generic collection/map serialization
		"unchecked" // Type erasure requires unchecked casts in collection/map serialization
	})
	@Override /* Overridden from JsonSerializerSession - package visibility, override by making accessible */
	protected SerializerWriter<?> writeMap(JsonWriter<?> out, Map m, ClassMeta<?> type) throws SerializeException {
		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		var entries = new ArrayList<Map.Entry<?,?>>(m.entrySet());
		entries.sort((a, b) -> jcsCompare(toString(a.getKey()), toString(b.getKey())));

		var i = indent;
		out.w('{');

		var addComma = Flag.create();
		for (Map.Entry<?,?> x : entries) {
			Object value = x.getValue();
			Object key = generalize(x.getKey(), keyType);
			addComma.ifSet(() -> out.w(',').smi(i)).set();
			out.cr(i).attr(toString(key)).w(':').s(i);
			writeAnything(out, value, valueType, (key == null ? null : toString(key)), null);
		}

		out.cre(i - 1).w('}');
		return out;
	}

	private static class BeanProp implements Map.Entry<String,Object> {
		final BeanPropertyMeta pMeta;
		final String key;
		final Object value;

		BeanProp(BeanPropertyMeta pMeta, String key, Object value) {
			this.pMeta = pMeta;
			this.key = key;
			this.value = value;
		}

		@Override
		public String getKey() { return key; }

		@Override
		public Object getValue() { return value; }

		@Override
		public Object setValue(Object val) { throw new UnsupportedOperationException(); }
	}

	@Override /* Overridden from JsonSerializerSession */
	protected SerializerWriter<?> writeBeanMap(JsonWriter<?> out, BeanMap<?> m, String typeName) throws SerializeException {
		var entries = new ArrayList<BeanProp>();
		Predicate<Object> checkNull = x -> isKeepNullProperties() || nn(x);

		m.forEachValue(checkNull, (pMeta, key, value, thrown) -> {
			if (nn(thrown))
				onBeanGetterException(pMeta, thrown);
			if (canIgnoreValue(pMeta, key, value))
				return;
			entries.add(new BeanProp(pMeta, key, value));
		});

		// Add _type property if present, then sort all by key using JCS UTF-16 comparison
		if (nn(typeName)) {
			var pm = m.getMeta().getTypeProperty();
			entries.add(new BeanProp(pm, pm.getName(), typeName));
		}
		entries.sort((a, b) -> jcsCompare(a.getKey(), b.getKey()));

		var i = indent;
		out.w('{');

		var addComma = Flag.create();
		for (var entry : entries) {
			addComma.ifSet(() -> out.append(',').smi(i)).set();
			out.cr(i).attr(entry.getKey()).w(':').s(i);
			writeAnything(out, entry.getValue(), (ClassMeta<?>) entry.pMeta.getBeanInfo(), entry.getKey(), entry.pMeta);
		}

		out.cre(i - 1).w('}');
		return out;
	}
}
