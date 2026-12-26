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
package org.apache.juneau.a.rttests;

import static org.apache.juneau.TestUtils.*;
import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import javax.xml.datatype.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.time.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.jena.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests designed to serialize and parse objects to make sure we end up
 * with the same objects for all serializers and parsers.
 */
@SuppressWarnings({
	"java:S1612", // Lambdas preferred over method references in test predicates for clarity
	"java:S5961", // High assertion count acceptable in comprehensive tests
	"rawtypes", // Raw types necessary for test bean handling
	"serial" // Serialization not relevant
})
class RoundTripTransformBeans_Test extends TestBase {

	private static final RoundTrip_Tester[] TESTERS = {
		tester(1, "Json - default")
			.serializer(JsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.build(),
		tester(2, "Json - readable")
			.serializer(JsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.build(),
		tester(3, "Json5 - default")
			.serializer(Json5Serializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(Json5Parser.create())
			.build(),
		tester(4, "Json5 - readable")
			.serializer(Json5Serializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(Json5Parser.create())
			.build(),
		tester(5, "Xml - namespaces, validation, readable")
			.serializer(XmlSerializer.create().ns().sq().keepNullProperties().addNamespaceUrisToRoot().useWhitespace().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.validateXml()
			.build(),
		tester(6, "Xml - no namespaces, validation")
			.serializer(XmlSerializer.create().sq().keepNullProperties().addBeanTypes().addRootType())
			.parser(XmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(7, "Html - default")
			.serializer(HtmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(8, "Html - readable")
			.serializer(HtmlSerializer.create().sq().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(9, "Html - with key/value headers")
			.serializer(HtmlSerializer.create().addKeyValueTableHeaders().addBeanTypes().addRootType())
			.parser(HtmlParser.create())
			.validateXmlWhitespace()
			.build(),
		tester(10, "Uon - default")
			.serializer(UonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(11, "Uon - readable")
			.serializer(UonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create())
			.build(),
		tester(12, "Uon - encoded")
			.serializer(UonSerializer.create().encoding().keepNullProperties().addBeanTypes().addRootType())
			.parser(UonParser.create().decoding())
			.build(),
		tester(13, "UrlEncoding - default")
			.serializer(UrlEncodingSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(14, "UrlEncoding - readable")
			.serializer(UrlEncodingSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create())
			.build(),
		tester(15, "UrlEncoding - expanded params")
			.serializer(UrlEncodingSerializer.create().expandedParams().addBeanTypes().addRootType())
			.parser(UrlEncodingParser.create().expandedParams())
			.build(),
		tester(16, "MsgPack")
			.serializer(MsgPackSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MsgPackParser.create())
			.build(),
		tester(17, "RdfXml")
			.serializer(RdfXmlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(18, "RdfThrift")
			.serializer(RdfThriftSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfThriftParser.create())
			.build(),
		tester(19, "RdfProto")
			.serializer(RdfProtoSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfProtoParser.create())
			.build(),
		tester(20, "RdfXmlAbbrev")
			.serializer(RdfXmlAbbrevSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfXmlParser.create())
			.build(),
		tester(21, "RdfTurtle")
			.serializer(TurtleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TurtleParser.create())
			.build(),
		tester(22, "RdfN3")
			.serializer(N3Serializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(N3Parser.create())
			.build(),
		tester(23, "RdfNtriple")
			.serializer(NTripleSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NTripleParser.create())
			.build(),
		tester(24, "RdfNquads")
			.serializer(NQuadsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(NQuadsParser.create())
			.build(),
		tester(25, "RdfTrig")
			.serializer(TriGSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriGParser.create())
			.build(),
		tester(26, "RdfJsonLd")
			.serializer(JsonLdSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonLdParser.create())
			.build(),
		tester(27, "RdfJson")
			.serializer(RdfJsonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(RdfJsonParser.create())
			.build(),
		tester(28, "RdfTriX")
			.serializer(TriXSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(TriXParser.create())
			.build(),
		tester(29, "Json schema")
			.serializer(JsonSchemaSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.returnOriginalObject()
			.build(),
		tester(30, "Yaml - default")
			.serializer(YamlSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(YamlParser.create())
			.build(),
		tester(31, "Csv - default")
			.serializer(CsvSerializer.create().keepNullProperties())
			.skipIf(o -> o == null || (o.getClass().isArray() && o.getClass().getComponentType().isPrimitive()))
			.returnOriginalObject()
			.build(),
		tester(32, "Markdown - default")
			.serializer(MarkdownSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(MarkdownParser.create())
			.skipIf(o -> o instanceof A)  // byte[][] not yet serialized as Base64 in inline JSON5
			.build(),
		tester(33, "Hjson - default")
			.serializer(HjsonSerializer.create().ws().keepNullProperties().addBeanTypes().addRootType())
			.parser(HjsonParser.create())
			.skipIf(o -> o instanceof A)  // byte[][] not yet serialized as Base64 in inline JSON5
			.build(),
		tester(34, "Jcs - default")
			.serializer(JcsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JsonParser.create())
			.skipIf(o -> o instanceof Double d && (d.isNaN() || d.isInfinite()))
			.skipIf(o -> o instanceof A)  // byte[][] not yet serialized as Base64 in inline JSON5
			.build(),
		tester(35, "Cbor - default")
			.serializer(CborSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(CborParser.create())
			.build(),
		tester(36, "JavaProps - default")
			.serializer(JavaPropsSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(JavaPropsParser.create())
			.skipIf(RoundTripTest_Base::isJavaPropsIncompatible)
			.build(),
		tester(37, "Smile - default")
			.serializer(SmileSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(38, "Smile - shared strings, raw binary")
			.serializer(SmileSerializer.create().sharedStrings().rawBinary().keepNullProperties().addBeanTypes().addRootType())
			.parser(SmileParser.create())
			.build(),
		tester(39, "Ion - default")
			.serializer(IonSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonParser.create())
			.build(),
		tester(40, "IonBinary - default")
			.serializer(IonBinarySerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(IonBinaryParser.create())
			.build(),
		tester(41, "Avro - default")
			.serializer(AvroSerializer.create().keepNullProperties().addBeanTypes().addRootType())
			.parser(AvroParser.create())
			.build(),
	};

	static RoundTrip_Tester[]  testers() {
		return TESTERS;
	}

	protected static RoundTrip_Tester.Builder tester(int index, String label) {
		return RoundTrip_Tester.create(index, label).annotatedClasses(BcConfig.class, E1cConfig.class, F1cConfig.class, F2acConfig.class).pojoSwaps(D2.class);
	}

	//====================================================================================================
	// testSwapBeans1
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a01_swapBeans1(RoundTrip_Tester t) throws Exception {
		var x = new A().init();
		x = t.roundTrip(x, A.class);

		// ByteArrayBase64Swap
		assertEquals(3, x.fByte[3]);
		assertNull(x.fnByte);
		assertEquals(5, x.faByte[2][1]);
		assertEquals(6, x.flByte.get(1)[2]);
		assertNull(x.flByte.get(2));
		assertEquals(6, x.fmByte.get("bar")[2]);
		assertNull(x.fmByte.get("baz"));

		// CalendarSwap
		x.fCalendar.setTimeZone(TimeZone.getTimeZone("GMT"));
		assertEquals(2001, x.fCalendar.get(Calendar.YEAR));
		assertEquals(01, x.fCalendar.get(Calendar.MONTH));
		assertEquals(02, x.fCalendar.get(Calendar.DATE));
		assertEquals(03, x.fCalendar.get(Calendar.HOUR));
		assertEquals(04, x.fCalendar.get(Calendar.MINUTE));
		assertEquals(05, x.fCalendar.get(Calendar.SECOND));

		x.faCalendar[0].setTimeZone(TimeZone.getTimeZone("GMT"));
		assertEquals(2001, x.faCalendar[0].get(Calendar.YEAR));
		assertEquals(01, x.faCalendar[0].get(Calendar.MONTH));
		assertEquals(02, x.faCalendar[0].get(Calendar.DATE));
		assertEquals(03, x.faCalendar[0].get(Calendar.HOUR));
		assertEquals(04, x.faCalendar[0].get(Calendar.MINUTE));
		assertEquals(05, x.faCalendar[0].get(Calendar.SECOND));
		assertNull(x.fnCalendar);
		assertNull(x.fn2Calendar);

		// DateSwap
		assertEquals(1000, x.fDate.getTime());
		assertNull(x.fnDate);
		assertEquals(3000, x.faDate[2].getTime());
		assertEquals(4000, x.flDate.get(0).getTime());
		assertNull(x.flDate.get(1));
		assertBean(x, "fmDate{foo{time}}", "{{5000}}");
		assertNull(x.fmDate.get("bar"));
	}

	public static class A {

		// Test ByteArrayBase64Swap
		public byte[] fByte;
		public byte[] fnByte;
		public byte[][] faByte;
		public List<byte[]> flByte;
		public Map<String,byte[]> fmByte;

		public GregorianCalendar fCalendar;
		public GregorianCalendar fnCalendar;
		public Calendar fn2Calendar;
		public GregorianCalendar[] faCalendar;

		public Date fDate;
		public Date fnDate;
		public Date[] faDate;
		public List<Date> flDate;
		public Map<String,Date> fmDate;

		public A init() {
			fByte = bytes(0,1,2,3);
			fnByte = null;
			faByte = new byte[][]{{0,1},{2,3},{4,5}};
			flByte = l(bytes(1,2,3),bytes(4,5,6),null);
			fmByte = m("foo",bytes(1,2,3),"bar",bytes(4,5,6),"baz",null);

			fCalendar = new GregorianCalendar() {{
				set(2001, 01, 02, 03, 04, 05);
				setTimeZone(TimeZone.getTimeZone("GMT"));
			}};
			fnCalendar = null;
			fn2Calendar = null;
			faCalendar = a(
				new GregorianCalendar() {{
					set(2001, 01, 02, 03, 04, 05);
					setTimeZone(TimeZone.getTimeZone("GMT"));
				}}
			);

			fDate = new Date(1000);
			fnDate = null;
			faDate = a(
				new Date(1000), new Date(2000), new Date(3000)
			);
			flDate = l(new Date(4000),null);
			fmDate = m("foo",new Date(5000),"bar",null);
			return this;
		}
	}

	//====================================================================================================
	// testSwapBeans2
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a02_swapBeans2(RoundTrip_Tester t) throws Exception {
		var x = new A().init();
		x = t.roundTrip(x, A.class);

		// ByteArrayBase64Swap
		assertEquals(3, x.fByte[3]);
		assertNull(x.fnByte);
		assertEquals(5, x.faByte[2][1]);
		assertEquals(6, x.flByte.get(1)[2]);
		assertNull(x.flByte.get(2));
		assertEquals(6, x.fmByte.get("bar")[2]);
		assertNull(x.fmByte.get("baz"));

		// CalendarSwap
		x.fCalendar.setTimeZone(TimeZone.getTimeZone("GMT"));
		assertEquals(2001, x.fCalendar.get(Calendar.YEAR));
		assertEquals(01, x.fCalendar.get(Calendar.MONTH));

		x.faCalendar[0].setTimeZone(TimeZone.getTimeZone("GMT"));
		assertEquals(2001, x.faCalendar[0].get(Calendar.YEAR));
		assertEquals(01, x.faCalendar[0].get(Calendar.MONTH));
		assertNull(x.fnCalendar);
		assertNull(x.fn2Calendar);

		// DateSwap
		assertEquals(1000, x.fDate.getTime() % 3600000);
		assertNull(x.fnDate);
		assertEquals(3000, x.faDate[2].getTime() % 3600000);
		assertEquals(4000, x.flDate.get(0).getTime() % 3600000);
		assertNull(x.flDate.get(1));
		assertBean(x, "fmDate{foo{time}}", "{{5000}}");
		assertNull(x.fmDate.get("bar"));
	}

	//====================================================================================================
	// swaps - Bean.swaps annotation
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a03_swaps(RoundTrip_Tester t) throws Exception {
		var x = new B();
		x.f1 = "bar";
		x = t.roundTrip(x, B.class);

		assertBean(x, "f1", "bar");
	}

	@Swap(BSwap.class)
	public static class B {
		public String f1;
	}

	public static class BSwap extends StringSwap<B> {
		@Override /* ObjectSwap */
		public String swap(MarshallingSession session, B o) throws SerializeException {
			return o.f1;
		}
		@Override /* ObjectSwap */
		public B unswap(MarshallingSession session, String f, ClassMeta<?> hint) throws ParseException {
			var b1 = new B();
			b1.f1 = f;
			return b1;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a04_Swaps_usingConfig(RoundTrip_Tester t) throws Exception {
		var x = new Bc();
		x.f1 = "bar";
		x = t.roundTrip(x, Bc.class);

		assertBean(x, "f1", "bar");
	}

	@SwapApply(on="Dummy1",value=@Swap(BcSwap.class))
	@SwapApply(on="Bc",value=@Swap(BcSwap.class))
	@SwapApply(on="Dummy2",value=@Swap(BcSwap.class))
	private static class BcConfig {}

	public static class Bc {
		public String f1;
	}

	public static class BcSwap extends StringSwap<Bc> {
		@Override /* ObjectSwap */
		public String swap(MarshallingSession session, Bc o) throws SerializeException {
			return o.f1;
		}
		@Override /* ObjectSwap */
		public Bc unswap(MarshallingSession session, String f, ClassMeta<?> hint) throws ParseException {
			var b1 = new Bc();
			b1.f1 = f;
			return b1;
		}
	}

	//====================================================================================================
	// testXMLGregorianCalendar - Test XMLGregorianCalendarSwap class.
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a05_xmlGregorianCalendar(RoundTrip_Tester t) throws Exception {

		if (t.isValidationOnly())
			return;

		var gc = new GregorianCalendar();
		var c = DatatypeFactory.newInstance().newXMLGregorianCalendar(gc);

		var s = t.getSerializer();
		var p = t.getParser();

		var r = s.write(c);
		var c2 = p.read(r, XMLGregorianCalendar.class);
		assertEquals(c, c2);
	}

	//====================================================================================================
	// testSubTypeWithGenerics
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a06_subTypeWithGenerics(RoundTrip_Tester t) throws Exception {
		var s = JsonSerializer.DEFAULT.copy().addBeanTypes().addRootType().build();

		var x = C3.create();
		var r = s.write(x);
		assertEquals("{\"_type\":\"C3\",\"f1\":{\"f2\":\"f2\",\"f3\":3}}", r);
	}

	@Marshalled(dictionary={C3.class})
	public interface C1<T> extends Serializable {
		void setF1(T f1);
		T getF1();
	}

	public abstract static class C2<T> implements C1<T> {
		protected T f1;
		@Override /* C1 */ public T getF1() { return f1; }
		@Override /* C1 */ public void setF1(T v) { f1 = v; }
	}

	@Marshalled(typeName="C3")
	public static class C3<T> extends C2<T> {

		public static C3 create() {
			var c3 = new C3<>();
			var cdto = new CDTO();
			cdto.f2 = "f2";
			cdto.f3 = 3;
			c3.f1 = cdto;
			return c3;
		}

		@Override /* C1 */ public T getF1() { return f1; }
		@Override /* C1 */ public void setF1(T v) { f1 = v; }
	}

	public static class CDTO {
		public String f2;
		public int f3;
	}

	//====================================================================================================
	// Surrogate transforms
	//====================================================================================================

	@ParameterizedTest
	@MethodSource("testers")
	void a07_surrogates(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.create().swaps(D2.class).build();
		var p = Json5Parser.create().swaps(D2.class).build();
		var x = D1.create();

		var r = (Object)s.write(x);
		assertEquals("{f2:'f1'}", r);

		x = p.read(r, D1.class);
		assertEquals("f1", x.f1);

		r = t.getSerializer().write(x);
		assertTrue(toString(r).contains("f2"));

		t.roundTrip(x, D1.class);
	}

	public static class D1 {
		public String f1;

		public static D1 create() {
			var x = new D1();
			x.f1 = "f1";
			return x;
		}
	}

	public static class D2 implements Surrogate {
		public String f2;
		public D2(D1 x) {
			f2 = x.f1;
		}
		public D2() {}
		public D1 create() {
			var x = new D1();
			x.f1 = this.f2;
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a08_surrogatesThroughAnnotation(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT;
		var p = Json5Parser.DEFAULT;
		var x = E1.create();

		var r = (Object)s.write(x);
		assertEquals("{f2:'f1'}", r);

		x = p.read(r, E1.class);
		assertEquals("f1", x.f1);

		r = t.getSerializer().write(x);
		assertTrue(toString(r).contains("f2"));

		t.roundTrip(x, E1.class);
	}

	@Swap(E2.class)
	public static class E1 {
		public String f1;

		public static E1 create() {
			var x = new E1();
			x.f1 = "f1";
			return x;
		}
	}

	public static class E2 implements Surrogate {
		public String f2;
		public E2(E1 x) {
			f2 = x.f1;
		}
		public E2() {}
		public E1 create() {
			var x = new E1();
			x.f1 = this.f2;
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a09_surrogatesThroughAnnotation_usingConfig(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT.copy().applyAnnotations(E1cConfig.class).build();
		var p = Json5Parser.DEFAULT.copy().applyAnnotations(E1cConfig.class).build();
		var x = E1c.create();

		var r = (Object)s.write(x);
		assertEquals("{f2:'f1'}", r);

		x = p.read(r, E1c.class);
		assertEquals("f1", x.f1);

		r = t.getSerializer().write(x);
		assertTrue(toString(r).contains("f2"));

		t.roundTrip(x, E1c.class);
	}

	@SwapApply(on="Dummy1",value=@Swap(E2c.class))
	@SwapApply(on="E1c",value=@Swap(E2c.class))
	@SwapApply(on="Dummy2",value=@Swap(E2c.class))
	private static class E1cConfig {}

	public static class E1c {
		public String f1;

		public static E1c create() {
			var x = new E1c();
			x.f1 = "f1";
			return x;
		}
	}

	public static class E2c implements Surrogate {
		public String f2;
		public E2c(E1c x) {
			f2 = x.f1;
		}
		public E2c() {}
		public E1c create() {
			var x = new E1c();
			x.f1 = this.f2;
			return x;
		}
	}

	//====================================================================================================
	// Transforms on private fields.
	//====================================================================================================

	public static class F1 {

		@MarshalledProp(calendarFormat = CalendarFormat.ISO_INSTANT)
		private Calendar c;
		public Calendar getC() { return c; }
		public void setC(Calendar v) { c = v; }

		public static F1 create() {
			var x = new F1();
			x.setC(o("2018-12-12T05:12:00Z").filter(x2 -> ! isBlank(x2)).map(x1 -> GranularZonedDateTime.of("2018-12-12T05:12:00Z").getZonedDateTime()).map(GregorianCalendar::from).orElse(null));
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a10_swapOnPrivateField(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT;
		var p = Json5Parser.DEFAULT;

		var x = F1.create();

		var r = s.write(x);
		assertEquals("{c:'2018-12-12T05:12:00Z'}", r);

		x = p.read(r, F1.class);
		assertBean(x, "c", "2018-12-12T05:12:00Z");

		t.roundTrip(x, F1.class);
	}

	@MarshalledConfig(calendarFormat = CalendarFormat.ISO_INSTANT)
	private static class F1cConfig {}

	public static class F1c {

		private Calendar c;
		public Calendar getC() { return c; }
		public void setC(Calendar v) { c = v; }

		public static F1c create() {
			var x = new F1c();
			x.setC(o("2018-12-12T05:12:00Z").filter(x2 -> ! isBlank(x2)).map(x1 -> GranularZonedDateTime.of("2018-12-12T05:12:00Z").getZonedDateTime()).map(GregorianCalendar::from).orElse(null));
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a11_swapOnPrivateField_usingConfig(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT.copy().applyAnnotations(F1cConfig.class).build();
		var p = Json5Parser.DEFAULT.copy().applyAnnotations(F1cConfig.class).build();

		var x = F1c.create();

		var r = s.write(x);
		assertEquals("{c:'2018-12-12T05:12:00Z'}", r);

		x = p.read(r, F1c.class);
		assertSerialized(x, s, "{c:'2018-12-12T05:12:00Z'}");

		t.roundTrip(x, F1c.class);
	}

	public static class F2a {
		@MarshalledProp(calendarFormat = CalendarFormat.ISO_INSTANT)
		protected Calendar c;
	}

	public static class F2 extends F2a {

		public Calendar getC() { return c; }
		public void setC(Calendar v) { c = v; }

		public static F2 create() {
			var x = new F2();
			x.setC(o("2018-12-12T05:12:00Z").filter(x2 -> ! isBlank(x2)).map(x1 -> GranularZonedDateTime.of("2018-12-12T05:12:00Z").getZonedDateTime()).map(GregorianCalendar::from).orElse(null));
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a12_swapOnPrivateField_Inherited(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT;
		var p = Json5Parser.DEFAULT;

		var x = F2.create();

		var r = s.write(x);
		assertEquals("{c:'2018-12-12T05:12:00Z'}", r);

		x = p.read(r, F2.class);
		assertBean(x, "c", "2018-12-12T05:12:00Z");

		t.roundTrip(x, F2.class);
	}

	@MarshalledConfig(calendarFormat = CalendarFormat.ISO_INSTANT)
	private static class F2acConfig {}

	public static class F2ac {
		protected Calendar c;
	}

	public static class F2c extends F2ac {

		public void setC(Calendar v) { c = v; }
		public Calendar getC() { return c; }

		public static F2c create() {
			var x = new F2c();
			x.setC(o("2018-12-12T05:12:00Z").filter(x2 -> ! isBlank(x2)).map(x1 -> GranularZonedDateTime.of("2018-12-12T05:12:00Z").getZonedDateTime()).map(GregorianCalendar::from).orElse(null));
			return x;
		}
	}

	@ParameterizedTest
	@MethodSource("testers")
	void a13_swapOnPrivateField_Inherited_usingConfig(RoundTrip_Tester t) throws Exception {
		var s = Json5Serializer.DEFAULT.copy().applyAnnotations(F2ac.class).build();
		var p = Json5Parser.DEFAULT.copy().applyAnnotations(F2ac.class).build();

		var x = F2.create();

		var r = s.write(x);
		assertEquals("{c:'2018-12-12T05:12:00Z'}", r);

		x = p.read(r, F2.class);
		assertBean(x, "c", "2018-12-12T05:12:00Z");

		t.roundTrip(x, F2.class);
	}

	//==================================================================================================================
	// testBeanWithIncompleteCopyConstructor
	//==================================================================================================================

	public static class F {
		public int f1, f2;

		public F() {}

		public F(F c) {
			this.f1 = c.f1;
		}

		public static F create() {
			var f = new F();
			f.f1 = 1;
			f.f2 = 2;
			return f;
		}
	}

	/**
	 * The create() method and copy constructor should not be confused as the classes Builder class.
	 */

	@ParameterizedTest
	@MethodSource("testers")
	void a14_beanWithIncompleteCopyConstructor(RoundTrip_Tester t) throws Exception {
		var x = F.create();
		x = t.roundTrip(x);
		assertBean(x, "f1,f2", "1,2");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Utility methods.
	//------------------------------------------------------------------------------------------------------------------

	private static final String toString(Object o) {
		if (o == null)
			return null;
		if (o instanceof String)
			return (String)o;
		if (o instanceof byte[])
			return new String((byte[])o, UTF8);
		return o.toString();
	}
}