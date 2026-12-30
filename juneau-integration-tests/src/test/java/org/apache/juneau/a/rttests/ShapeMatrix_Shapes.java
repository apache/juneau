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

import static org.apache.juneau.commons.utils.CollectionUtils.*;

import java.math.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.swap.spi.*;

/**
 * Object shapes used by {@link ShapeMatrix_Test}.
 *
 * <h2 class='topic'>Description</h2>
 * <p>
 * Each {@link Shape} is a named value together with the type information a parser needs to read it back.
 * The shapes deliberately cover the structures that a flat or schema-based format tends to get wrong:
 * nested beans, beans in collections and maps, arrays, swapped types, optionals, nulls and empties,
 * and numbers or doubles outside the common range.
 */
public final class ShapeMatrix_Shapes {

	private ShapeMatrix_Shapes() {}

	/**
	 * A named value to serialize and, where the format allows, parse back.
	 *
	 * @param name The shape name used in the expectations table.
	 * @param value The value to serialize.
	 * @param type The parse target type.
	 * @param args The parse target type arguments (element, or key and value types).
	 * @param addBeanTypes Whether the serializer adds bean type names.
	 * @param serializeOnly Whether the shape cannot be parsed back, so only the serialized output is checked.
	 */
	public record Shape(String name, Object value, Class<?> type, Class<?>[] args, boolean addBeanTypes, boolean serializeOnly) {
		@Override public String toString() { return name; }
	}

	private static Shape shape(String name, Object value, Class<?> type, Class<?>...args) {
		return new Shape(name, value, type, args, true, false);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Beans
	//------------------------------------------------------------------------------------------------------------------

	/** Simple leaf bean. */
	public static class Addr {
		public String street;
		public int zip;

		public Addr() {}

		Addr(String street, int zip) {
			this.street = street;
			this.zip = zip;
		}
	}

	/** Bean with a nested bean. */
	public static class Person {
		public String name;
		public Addr addr;
	}

	/** Bean with a list of beans. */
	public static class Team {
		public String name;
		public List<Addr> addrs;
	}

	/** Bean with a string-keyed map of beans. */
	public static class NamedMap {
		public Map<String,Addr> byName;
	}

	/** Bean with an integer-keyed map of beans. */
	public static class IdMap {
		public Map<Integer,Addr> byId;
	}

	/** Polymorphic base type. */
	@Marshalled(dictionary={Dog.class,Cat.class})
	public abstract static class Pet {
		public String name;
	}

	/** Polymorphic subtype. */
	@Marshalled(typeName="dog")
	public static class Dog extends Pet {
		public boolean indoor;
	}

	/** Polymorphic subtype. */
	@Marshalled(typeName="cat")
	public static class Cat extends Pet {
		public int lives;
	}

	/** Bean with a byte array. */
	public static class ByteHolder {
		public byte[] data;
	}

	/** Bean with an int array. */
	public static class IntArrayHolder {
		public int[] nums;
	}

	/** Bean with a string array. */
	public static class StringArrayHolder {
		public String[] tags;
	}

	/** Bean with empty arrays. */
	public static class EmptyArrayHolder {
		public int[] nums = new int[0];
		public String[] tags = new String[0];
	}

	/** Non-bean value type that is only reachable through a string swap. */
	public static final class Money {
		final long cents;

		Money(long cents) {
			this.cents = cents;
		}
	}

	/** String swap for {@link Money}. */
	public static class MoneySwap extends StringSwap<Money> {
		@Override
		public String swap(MarshallingSession session, Money o) {
			return o.cents / 100 + "." + (o.cents % 100 < 10 ? "0" : "") + o.cents % 100;
		}

		@Override
		public Money unswap(MarshallingSession session, String f, ClassMeta<?> hint) {
			var i = f.indexOf('.');
			return new Money(Long.parseLong(f.substring(0, i)) * 100 + Long.parseLong(f.substring(i + 1)));
		}
	}

	/** Bean with a swapped property. */
	public static class MoneyHolder {
		public Money price;
	}

	/** Bean type that is written as a string through a swap. */
	public static class Tag {
		public String key;
		public String value;
	}

	/** String swap for {@link Tag}. */
	public static class TagSwap extends StringSwap<Tag> {
		@Override
		public String swap(MarshallingSession session, Tag o) {
			return o.key + "=" + o.value;
		}

		@Override
		public Tag unswap(MarshallingSession session, String f, ClassMeta<?> hint) {
			var t = new Tag();
			var i = f.indexOf('=');
			t.key = f.substring(0, i);
			t.value = f.substring(i + 1);
			return t;
		}
	}

	/** Bean holding a bean type that is swapped to a string. */
	public static class TagHolder {
		public Tag tag;
	}

	/** Value type written as a bean through a surrogate swap. */
	public static final class Temperature {
		final double degrees;

		Temperature(double degrees) {
			this.degrees = degrees;
		}
	}

	/** Bean form of {@link Temperature}. */
	public static class TemperatureBean {
		public double degrees;
		public String unit;
	}

	/** Swap of {@link Temperature} to a bean (not a string). */
	public static class TemperatureSwap extends ObjectSwap<Temperature,TemperatureBean> {
		@Override
		public TemperatureBean swap(MarshallingSession session, Temperature o) {
			var b = new TemperatureBean();
			b.degrees = o.degrees;
			b.unit = "C";
			return b;
		}

		@Override
		public Temperature unswap(MarshallingSession session, TemperatureBean f, ClassMeta<?> hint) {
			return new Temperature(f.degrees);
		}
	}

	/** Bean with a surrogate-swapped property. */
	public static class TemperatureHolder {
		public Temperature temp;
	}

	/** Bean with optional properties. */
	public static class OptionalHolder {
		public Optional<Addr> addr;
		public Optional<String> name;
		public Optional<String> none;
	}

	/** Bean with null properties. */
	public static class NullHolder {
		public String a;
		public Addr addr;
		public List<String> list;
		public int n;
	}

	/** Bean with empty values. */
	public static class EmptyHolder {
		public String s = "";
		public List<String> list = new ArrayList<>();
		public Map<String,String> map = new LinkedHashMap<>();
	}

	/** Bean with a big decimal. */
	public static class BigDecimalHolder {
		public BigDecimal value;
	}

	/** Bean with a big integer beyond the long range. */
	public static class BigIntegerHolder {
		public BigInteger value;
	}

	/** Bean with the maximum long. */
	public static class LongHolder {
		public long value;
	}

	/** Bean with doubles outside the finite range. */
	public static class SpecialDoubleHolder {
		public double nan;
		public double posInf;
		public double negInf;
		public double negZero;
	}

	/** Enum. */
	public enum Color { RED, GREEN }

	/** Bean with a char and an enum. */
	public static class CharEnumHolder {
		public char c;
		public Color color;
	}

	/** Bean with date and time values. */
	public static class TimeHolder {
		public Date date;
		public Duration duration;
		public Instant instant;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Shape builders
	//------------------------------------------------------------------------------------------------------------------

	private static Addr addr(String street, int zip) {
		return new Addr(street, zip);
	}

	private static Person person(String name, Addr a) {
		var p = new Person();
		p.name = name;
		p.addr = a;
		return p;
	}

	private static Dog dog() {
		var d = new Dog();
		d.name = "rex";
		d.indoor = true;
		return d;
	}

	private static Cat cat() {
		var c = new Cat();
		c.name = "tom";
		c.lives = 9;
		return c;
	}

	/**
	 * Returns every shape.
	 *
	 * @return A new list of shapes, in a stable order.
	 */
	public static List<Shape> all() {
		var l = new ArrayList<Shape>();

		// Beans, collections and maps.
		l.add(shape("beanNestedBean", person("ann", addr("1 Main", 12345)), Person.class));

		var team = new Team();
		team.name = "t";
		team.addrs = list(addr("1 Main", 12345), addr("2 Oak", 54321));
		l.add(shape("beanListOfBeans", team, Team.class));

		l.add(shape("rootMapStringBean", new LinkedHashMap<>(map("a", addr("1 Main", 1), "b", addr("2 Oak", 2))), Map.class, String.class, Addr.class));
		l.add(shape("rootMapIntBean", new LinkedHashMap<>(map(1, addr("1 Main", 1), 2, addr("2 Oak", 2))), Map.class, Integer.class, Addr.class));

		var nm = new NamedMap();
		nm.byName = new LinkedHashMap<>(map("a", addr("1 Main", 1)));
		l.add(shape("propMapStringBean", nm, NamedMap.class));

		var im = new IdMap();
		im.byId = new LinkedHashMap<>(map(7, addr("1 Main", 1)));
		l.add(shape("propMapIntBean", im, IdMap.class));

		l.add(shape("rootListOfBeans", new ArrayList<>(list(addr("1 Main", 1), addr("2 Oak", 2))), List.class, Addr.class));
		l.add(shape("rootListMixedSubclasses", new ArrayList<Pet>(list(dog(), cat())), List.class, Pet.class));
		l.add(new Shape("rootListMixedSubclassesNoTypes", new ArrayList<Pet>(list(dog(), cat())), List.class, new Class<?>[]{Pet.class}, false, true));
		l.add(shape("rootListOfMaps", new ArrayList<>(list(new LinkedHashMap<>(map("a", "1")), new LinkedHashMap<>(map("b", "2")))), List.class, Map.class));
		l.add(shape("rootListOfLists", new ArrayList<>(list(new ArrayList<>(list("a", "b")), new ArrayList<>(list("c")))), List.class, List.class));

		// Arrays.
		l.add(shape("rootByteArray", new byte[]{1, 2, 3}, byte[].class));
		l.add(shape("rootIntArray", new int[]{1, 2, 3}, int[].class));
		l.add(shape("rootStringArray", new String[]{"a", "b"}, String[].class));
		l.add(shape("rootObjectArray", new Object[]{"a", "b"}, Object[].class));
		l.add(shape("rootIntArray2d", new int[][]{{1, 2}, {3}}, int[][].class));
		l.add(shape("rootEmptyIntArray", new int[0], int[].class));

		var bh = new ByteHolder();
		bh.data = new byte[]{1, 2, 3};
		l.add(shape("propByteArray", bh, ByteHolder.class));

		var ih = new IntArrayHolder();
		ih.nums = new int[]{1, 2, 3};
		l.add(shape("propIntArray", ih, IntArrayHolder.class));

		var sh = new StringArrayHolder();
		sh.tags = new String[]{"a", "b"};
		l.add(shape("propStringArray", sh, StringArrayHolder.class));

		l.add(shape("propEmptyArrays", new EmptyArrayHolder(), EmptyArrayHolder.class));

		// Swaps.
		var mh = new MoneyHolder();
		mh.price = new Money(1234);
		l.add(shape("swapStringProp", mh, MoneyHolder.class));
		l.add(shape("swapStringListElement", new ArrayList<>(list(new Money(1234), new Money(5))), List.class, Money.class));
		l.add(shape("swapStringMapValue", new LinkedHashMap<>(map("a", new Money(1234))), Map.class, String.class, Money.class));

		var tag = new Tag();
		tag.key = "k";
		tag.value = "v";
		var th = new TagHolder();
		th.tag = tag;
		l.add(shape("swapBeanToStringProp", th, TagHolder.class));

		var temp = new TemperatureHolder();
		temp.temp = new Temperature(21.5);
		l.add(shape("swapSurrogateProp", temp, TemperatureHolder.class));

		// Optionals.
		l.add(shape("rootOptionalBean", Optional.of(addr("1 Main", 1)), Optional.class, Addr.class));
		l.add(shape("rootOptionalString", Optional.of("x"), Optional.class, String.class));
		l.add(shape("rootOptionalEmpty", Optional.empty(), Optional.class, String.class));

		var oh = new OptionalHolder();
		oh.addr = Optional.of(addr("1 Main", 1));
		oh.name = Optional.of("n");
		oh.none = Optional.empty();
		l.add(shape("propOptionals", oh, OptionalHolder.class));

		// Nulls and empties.
		var nh = new NullHolder();
		nh.n = 5;
		l.add(shape("nullProps", nh, NullHolder.class));
		l.add(shape("emptyValues", new EmptyHolder(), EmptyHolder.class));

		var withNull = new ArrayList<String>();
		withNull.add("a");
		withNull.add(null);
		withNull.add("c");
		l.add(shape("rootListWithNullElement", withNull, List.class, String.class));

		// Numbers and specials.
		var bd = new BigDecimalHolder();
		bd.value = new BigDecimal("12345678901234567890.123456789");
		l.add(shape("propBigDecimal", bd, BigDecimalHolder.class));

		var bi = new BigIntegerHolder();
		bi.value = new BigInteger("123456789012345678901234567890");
		l.add(shape("propBigIntegerBeyondLong", bi, BigIntegerHolder.class));

		var lh = new LongHolder();
		lh.value = Long.MAX_VALUE;
		l.add(shape("propLongMax", lh, LongHolder.class));

		var sd = new SpecialDoubleHolder();
		sd.nan = Double.NaN;
		sd.posInf = Double.POSITIVE_INFINITY;
		sd.negInf = Double.NEGATIVE_INFINITY;
		sd.negZero = -0.0;
		l.add(shape("propSpecialDoubles", sd, SpecialDoubleHolder.class));

		var ce = new CharEnumHolder();
		ce.c = 'x';
		ce.color = Color.GREEN;
		l.add(shape("propCharEnum", ce, CharEnumHolder.class));

		var tm = new TimeHolder();
		tm.date = new Date(1_700_000_000_000L);
		tm.duration = Duration.ofSeconds(90);
		tm.instant = Instant.ofEpochSecond(1_700_000_000L);
		l.add(shape("propDateTime", tm, TimeHolder.class));

		return l;
	}
}
