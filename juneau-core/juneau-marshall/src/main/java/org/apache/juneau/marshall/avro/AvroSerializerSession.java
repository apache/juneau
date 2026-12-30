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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.security.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.avro.AvroSchema.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Session object that lives for the duration of a single use of {@link AvroSerializer}.
 *
 * <p>
 * The object graph is first converted to an intermediate tree whose positions carry schemas; the schemas of sibling
 * values are merged to form the file schema, and the tree is then written as Avro binary.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe and is typically discarded after one use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Avro">Avro</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for this class hierarchy
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity is inherent to serialization dispatch
	"rawtypes", // Raw types necessary for generic type handling
	"unchecked", // Type erasure requires unchecked casts
	"resource" // Closeable resources are owned by the caller's serializer session; Eclipse JDT @Owning warning is by design.
})
public class AvroSerializerSession extends OutputStreamSerializerSession implements BinaryAnnotatable {

	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	/**
	 * Builder class.
	 */
	public static class Builder extends OutputStreamSerializerSession.Builder<Builder> {

		final AvroCodec codec;
		final int blockSize;
		final String nullKeyString;
		final byte[] syncMarker;

		/**
		 * Constructor
		 *
		 * @param ctx The context creating this session.
		 * 	<br>Cannot be <jk>null</jk>.
		 */
		protected Builder(AvroSerializer ctx) {
			super(reqnn("ctx", ctx));
			this.codec = ctx.codec;
			this.blockSize = ctx.blockSize;
			this.nullKeyString = ctx.nullKeyString;
			this.syncMarker = ctx.getSyncMarker();
		}

		@Override
		public AvroSerializerSession build() {
			return new AvroSerializerSession(this);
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
	public static Builder create(AvroSerializer ctx) {
		return new Builder(reqnn("ctx", ctx));
	}

	private final AvroCodec codec;
	private final int blockSize;
	private final String nullKeyString;
	private final byte[] syncMarker;
	private final AvroSchemaBuilder schemas = new AvroSchemaBuilder(this, o -> toString(o));
	private BinaryTracer tracer;

	/**
	 * Constructor.
	 *
	 * @param builder The builder for this object.
	 */
	protected AvroSerializerSession(Builder builder) {
		super(builder);
		this.codec = builder.codec;
		this.blockSize = builder.blockSize;
		this.nullKeyString = builder.nullKeyString;
		this.syncMarker = builder.syncMarker;
	}

	/**
	 * Serializes the specified object and reports what each byte range of the output means.
	 *
	 * <p>
	 * The bytes are identical to those written by {@link #write(Object, Object)}.  The contents of a compressed block
	 * are reported as one opaque segment.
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
		return new AnnotatedBinary("avro", baos.toByteArray(), segments);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Conversion: object graph to datum tree
	// ------------------------------------------------------------------------------------------------------------

	/*
	 * Workhorse method.
	 * Determines the type of object, and then calls the appropriate type-specific conversion method.
	 */
	private AvroDatum convert(Object o, ClassMeta<?> eType, String attrName, BeanPropertyMeta pMeta) throws IOException, SerializeException {

		if (o == null)
			return schemas.nullDatum(eType);

		if (eType == null)
			eType = object();

		var aType = push2(attrName, o, eType);

		if (aType == null) {
			pop();   // A push is always paired with a pop, even when it returns null.
			return schemas.nullDatum(eType);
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

		AvroDatum d;
		if (o == null || (sType.isChar() && ((Character)o).charValue() == 0))
			d = schemas.nullDatum(eType);
		else if (sType.isBean())
			d = convertBean(toBeanMap(o), sType, typeName);
		else if (sType.isMap()) {
			if (sType.isBeanMap())
				d = convertBean((BeanMap)o, beanMapClassMeta((BeanMap)o), typeName);
			else
				d = convertMap((Map)o, eType);
		} else if (sType.isCollection()) {
			d = convertCollection((Collection)o, eType);
		} else if (sType.isByteArray()) {
			var binaryFormat = getBinaryFormat();
			d = binaryFormat == BinaryFormat.NOT_SET ? new AvroDatum.DBytes((byte[])o) : new AvroDatum.DStr(binaryFormat.format((byte[])o));
		} else if (sType.isArray()) {
			d = convertCollection(toList(sType.inner(), o), eType);
		} else if (sType.isBoolean()) {
			d = new AvroDatum.DBool((Boolean)o);
		} else if (sType.isNumber()) {
			d = convertNumber((Number)o);
		} else if (sType.isUri() || (nn(pMeta) && pMeta.isUri())) {
			d = new AvroDatum.DStr(resolveUri(o.toString()));
		} else if (sType.isDate()) {
			d = new AvroDatum.DStr(writeDate((Date)o, sType));
		} else if (sType.isCalendar()) {
			d = new AvroDatum.DStr(writeCalendar(o, sType));
		} else if (sType.isTemporal()) {
			d = new AvroDatum.DStr(writeTemporal((TemporalAccessor)o, sType));
		} else if (sType.isDuration()) {
			d = convertDuration((Duration)o);
		} else if (sType.isPeriod()) {
			d = new AvroDatum.DStr(writePeriod((Period)o));
		} else if (sType.isStreamable()) {
			d = convertCollection(toListFromStreamable(o, sType), eType);
		} else if (sType.isReader()) {
			d = new AvroDatum.DStr(read((Reader)o));
		} else if (sType.isInputStream()) {
			d = new AvroDatum.DBytes(((InputStream)o).readAllBytes());
		} else if (o instanceof Enum<?> e) {
			d = schemas.enumDatum(e);
		} else
			d = new AvroDatum.DStr(toString(o));

		pop();
		return d;
	}

	private static AvroDatum convertNumber(Number n) {
		if (n instanceof Integer || n instanceof Short || n instanceof Byte || n instanceof AtomicInteger)
			return new AvroDatum.DInt(n.intValue());
		if (n instanceof Long || n instanceof AtomicLong)
			return new AvroDatum.DLong(n.longValue());
		if (n instanceof Float)
			return new AvroDatum.DFloat(n.floatValue());
		if (n instanceof BigInteger || n instanceof BigDecimal)
			return new AvroDatum.DStr(n.toString());
		return new AvroDatum.DDouble(n.doubleValue());
	}

	private AvroDatum convertDuration(Duration value) {
		var f = getDurationFormat();
		var s = writeDuration(value);
		if (f == DurationFormat.NANOS || f == DurationFormat.MILLIS)
			return new AvroDatum.DLong(Long.parseLong(s));
		if (f == DurationFormat.SECONDS)
			return new AvroDatum.DDouble(Double.parseDouble(s));
		return new AvroDatum.DStr(s);
	}

	// The bean may be unset on a BeanMap, so fall back to the class modeled by its metadata.
	private ClassMeta<?> beanMapClassMeta(BeanMap<?> m) {
		var bean = m.getBean(false);
		return nn(bean) ? getClassMetaForObject(bean) : getClassMeta(m.getMeta().getClassInfo().inner());
	}

	private AvroDatum convertBean(BeanMap<?> m, ClassMeta<?> cm, String typeName) throws IOException, SerializeException {

		var props = new ArrayList<BeanPropertyValue>();

		if (nn(typeName)) {
			var pm = m.getMeta().getTypeProperty();
			props.add(new BeanPropertyValue(pm, pm.getName(), typeName, null));
		}

		m.forEachValue(x -> true, (pMeta, key, value, thrown) -> {
			if (nn(thrown)) onBeanGetterException(pMeta, thrown); // HTT: exercised by h01, but the call always throws so jacoco cannot credit the branch
			if (! schemas.isParentProperty(pMeta))
				props.add(new BeanPropertyValue(pMeta, key, value, null));
		});

		var fields = new ArrayList<Field>();
		var names = new ArrayList<String>();
		var values = new ArrayList<AvroDatum>();
		for (var x : props) {
			var cMeta = (ClassMeta<?>) x.getBeanInfo();
			var key = x.getName();
			var child = convert(x.getValue(), cMeta, key, x.getMeta());
			fields.add(new Field(schemas.fieldName(cm, key), AvroSchemaBuilder.position(child.schema(), cMeta)));
			names.add(key);
			values.add(child);
		}
		return new AvroDatum.DRec(schemas.registerRecord(cm, fields), names, values);
	}

	private AvroDatum convertCollection(Collection c, ClassMeta<?> type) throws IOException, SerializeException {
		var elementType = type.getElementType();
		List<Object> l = listOfSize(c.size());
		c = sort(c);
		l.addAll(c);
		var items = new ArrayList<AvroDatum>(l.size());
		for (var x : l)
			items.add(convert(x, elementType, "<iterator>", null));
		return schemas.array(items, elementType);
	}

	private AvroDatum convertMap(Map m, ClassMeta<?> type) throws IOException, SerializeException {

		var keyType = type.getKeyType();
		var valueType = type.getValueType();

		m = sort(m);

		List<SimpleMapEntry> entries = listOfSize(m.size());
		m.forEach((k, v) -> entries.add(new SimpleMapEntry(k, v)));

		var keys = new ArrayList<String>(entries.size());
		var values = new ArrayList<AvroDatum>(entries.size());
		for (var x : entries) {
			Object key = generalize(x.key(), keyType);
			keys.add(key == null ? nullKeyString : toString(key));
			values.add(convert(x.value(), valueType, null, null));
		}
		return schemas.map(keys, values, valueType);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Writing
	// ------------------------------------------------------------------------------------------------------------

	private void write(Node s, AvroDatum d, AvroBinaryEncoder e) {
		if (s instanceof Union u) {
			var i = d instanceof AvroDatum.DNull ? u.branches().indexOf(AvroSchema.NULL) : AvroSchemaBuilder.branchIndex(u, d.schema());
			var branch = u.branches().get(i);
			e.writeBranch(i, e.isTracing() ? describe(branch) : null, eq(branch, AvroSchema.NULL));
			write(branch, d, e);
		} else if (s instanceof Prim p) {
			writePrim(p.kind(), d, e);
		} else if (s instanceof Arr a) {
			var items = ((AvroDatum.DArr)d).items();
			if (items.isEmpty()) {
				e.writeEmptyBlock(BinaryKind.ARRAY);
			} else {
				e.startBlock(items.size(), BinaryKind.ARRAY);
				for (var i = 0; i < items.size(); i++) {
					e.element(i);
					write(a.items(), items.get(i), e);
				}
				e.endBlocks();
			}
		} else if (s instanceof Mp m) {
			var md = (AvroDatum.DMap)d;
			if (md.keys().isEmpty()) {
				e.writeEmptyBlock(BinaryKind.MAP);
			} else {
				e.startBlock(md.keys().size(), BinaryKind.MAP);
				for (var i = 0; i < md.keys().size(); i++) {
					var key = md.keys().get(i);
					e.at(BinaryRole.MAP_KEY, key);
					e.writeString(key);
					e.at(BinaryRole.VALUE, key);
					write(m.values(), md.values().get(i), e);
				}
				e.endBlocks();
			}
		} else {
			writeNamed(schemas.names().get(((Ref)s).name()), d, e);
		}
	}

	private void writeNamed(Named def, AvroDatum d, AvroBinaryEncoder e) {
		if (def instanceof RecordDef rd) {
			var rec = (AvroDatum.DRec)d;
			var fields = rd.fields();
			var sameShape = rec.names().size() == fields.size();
			for (var i = 0; sameShape && i < fields.size(); i++)
				sameShape = eq(fields.get(i).name(), rec.names().get(i));
			if (sameShape) {
				for (var i = 0; i < fields.size(); i++) {
					e.at(BinaryRole.VALUE, fields.get(i).name());
					write(fields.get(i).schema(), rec.values().get(i), e);
				}
			} else {
				for (var f : fields) {
					var i = rec.names().indexOf(f.name());
					e.at(BinaryRole.VALUE, f.name());
					write(f.schema(), i < 0 ? new AvroDatum.DNull(AvroSchema.NULL) : rec.values().get(i), e);
				}
			}
		} else {
			var symbol = ((AvroDatum.DEnum)d).symbol();
			e.writeEnum(((EnumDef)def).symbols().indexOf(symbol), symbol);
		}
	}

	/** Returns the name of a union branch for the trace. */
	private static String describe(Node n) {
		if (n instanceof Prim p)
			return p.kind().avroName;
		if (n instanceof Arr)
			return "array";
		if (n instanceof Mp)
			return "map";
		if (n instanceof Ref r)
			return r.name();
		return "union";  // HTT: a union never directly contains another union.
	}

	private static void writePrim(AvroSchema.Kind k, AvroDatum d, AvroBinaryEncoder e) {
		switch (k) {
			case NULL:
				break;
			case BOOLEAN:
				e.writeBoolean(((AvroDatum.DBool)d).value());
				break;
			case INT:
				e.writeInt(((AvroDatum.DInt)d).value());
				break;
			case LONG:
				e.writeLong(((AvroDatum.DLong)d).value());
				break;
			case FLOAT:
				e.writeFloat(((AvroDatum.DFloat)d).value());
				break;
			case DOUBLE:
				e.writeDouble(((AvroDatum.DDouble)d).value());
				break;
			case BYTES:
				e.writeBytes(((AvroDatum.DBytes)d).value());
				break;
			default:
				e.writeString(((AvroDatum.DStr)d).value());
				break;
		}
	}

	@Override /* Overridden from SerializerSession */
	protected void doWrite(SerializerPipe out, Object o) throws IOException, SerializeException {
		var type = getExpectedRootType(o);
		var datum = convert(o, type, "root", null);

		var rootType = o == null ? type : getClassMetaForObject(o);
		var list = datum instanceof AvroDatum.DArr && (rootType.isCollection() || rootType.isStreamable() || rootType.isArray());

		List<AvroDatum> data;
		Node root;
		if (list) {
			data = ((AvroDatum.DArr)datum).items();
			Node s = AvroSchema.NULL;
			var hasNull = false;
			for (var d : data) {
				s = schemas.merge(s, d.schema());
				hasNull |= d instanceof AvroDatum.DNull;
			}
			if (eq(s, AvroSchema.NULL))
				s = schemas.staticSchema(type.getElementType());
			root = hasNull ? AvroSchemaBuilder.nullable(s) : s;
		} else {
			data = List.of(datum);
			root = datum instanceof AvroDatum.DNull ? AvroSchema.NULL : datum.schema();
		}

		var marker = syncMarker;
		if (marker == null) {
			marker = new byte[16];
			SECURE_RANDOM.nextBytes(marker);
		}

		var w = new AvroContainerWriter(out.getOutputStream(), codec, marker, blockSize, tracer);
		w.writeHeader(new AvroSchema(root, schemas.names()).toJson(), list ? "list" : "single");
		for (var i = 0; i < data.size(); i++) {
			if (list)
				w.encoder().element(i);
			else
				w.encoder().at(BinaryRole.ROOT, null);
			write(root, data.get(i), w.encoder());
			w.endDatum();
		}
		w.flush();
	}
}
