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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.marshall.json.*;

/**
 * An Avro schema: a root type plus the table of named types (records, enums and fixed) it uses.
 *
 * <p>
 * Named types are always referenced by full name through {@link Ref}; the definitions live in {@link #names()}.
 * This keeps recursive types finite and lets the same model be produced by the parser and by schema derivation.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 *
 * @param root The root type.
 * @param names The named type definitions, keyed by full name.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to schema parsing and emitting
})
record AvroSchema(Node root, Map<String,Named> names) {

	/** Maximum nesting of a parsed schema. */
	static final int MAX_DEPTH = 64;

	/** Maximum number of named types in a parsed schema. */
	static final int MAX_NAMED_TYPES = 100_000;

	/** Maximum size of a fixed type. */
	static final int MAX_FIXED_SIZE = 16 * 1024 * 1024;

	/** Primitive type kinds. */
	enum Kind {
		/** null */ NULL("null"),
		/** boolean */ BOOLEAN("boolean"),
		/** int */ INT("int"),
		/** long */ LONG("long"),
		/** float */ FLOAT("float"),
		/** double */ DOUBLE("double"),
		/** bytes */ BYTES("bytes"),
		/** string */ STRING("string");

		final String avroName;

		Kind(String avroName) {
			this.avroName = avroName;
		}
	}

	/** A schema node. */
	sealed interface Node permits Prim, Arr, Mp, Union, Ref {}

	/** A primitive type. */
	record Prim(Kind kind) implements Node {}

	/** An array type. */
	record Arr(Node items) implements Node {}

	/** A map type (keys are always strings). */
	record Mp(Node values) implements Node {}

	/** A union type. */
	record Union(List<Node> branches) implements Node {}

	/** A reference to a named type. */
	record Ref(String name) implements Node {}

	/** A record field. */
	record Field(String name, Node schema) {}

	/** A named type definition. */
	sealed interface Named permits RecordDef, EnumDef, FixedDef {
		/**
		 * Returns the full name (namespace and name).
		 *
		 * @return The full name.
		 */
		String fullName();
	}

	/** A record definition. */
	record RecordDef(String fullName, List<Field> fields) implements Named {}

	/** An enum definition. */
	record EnumDef(String fullName, List<String> symbols) implements Named {}

	/** A fixed definition. */
	record FixedDef(String fullName, int size) implements Named {}

	static final Prim NULL = new Prim(Kind.NULL);
	static final Prim BOOLEAN = new Prim(Kind.BOOLEAN);
	static final Prim INT = new Prim(Kind.INT);
	static final Prim LONG = new Prim(Kind.LONG);
	static final Prim FLOAT = new Prim(Kind.FLOAT);
	static final Prim DOUBLE = new Prim(Kind.DOUBLE);
	static final Prim BYTES = new Prim(Kind.BYTES);
	static final Prim STRING = new Prim(Kind.STRING);

	/**
	 * Returns the definition of a named type.
	 *
	 * @param name The full name.
	 * @return The definition.  Never <jk>null</jk> for a schema produced by {@link #parse(String)}.
	 */
	Named named(String name) {
		return names.get(name);
	}

	/**
	 * Returns true if the specified name is a valid Avro name (<c>[A-Za-z_][A-Za-z0-9_]*</c>).
	 *
	 * @param s The name.
	 * @return <jk>true</jk> if valid.
	 */
	static boolean isValidName(String s) {
		if (s.isEmpty())
			return false;
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			var alpha = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
			var digit = c >= '0' && c <= '9';
			if (! (alpha || (i > 0 && digit)))
				return false;
		}
		return true;
	}

	/**
	 * Returns true if the specified dotted namespace is valid (empty, or dot-separated valid names).
	 *
	 * @param ns The namespace.
	 * @return <jk>true</jk> if valid.
	 */
	static boolean isValidNamespace(String ns) {
		if (ns.isEmpty())
			return true;
		for (var part : ns.split("\\.", -1))
			if (! isValidName(part))
				return false;
		return true;
	}

	/**
	 * Returns the minimum number of bytes one value of the specified type occupies when encoded.
	 *
	 * @param n The type.
	 * @return The minimum encoded size; 0 when a value can encode to nothing.
	 */
	int minBytes(Node n) {
		return minBytes(n, new HashSet<>());
	}

	private int minBytes(Node n, Set<String> visiting) {
		if (n instanceof Prim p) {
			return switch (p.kind()) {
				case NULL -> 0;
				case FLOAT -> 4;
				case DOUBLE -> 8;
				default -> 1;
			};
		}
		if (n instanceof Ref r) {
			var def = names.get(r.name());
			if (def instanceof FixedDef f)
				return f.size();
			if (def instanceof RecordDef rd) {
				if (! visiting.add(rd.fullName()))
					return 1;
				var sum = 0;
				for (var f : rd.fields())
					sum += minBytes(f.schema(), visiting);
				visiting.remove(rd.fullName());
				return sum;
			}
			return 1;
		}
		return 1;
	}

	// ------------------------------------------------------------------------------------------------------------
	// Parse
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Parses a schema from its JSON text.
	 *
	 * @param json The schema JSON.
	 * @return The schema.
	 * @throws IOException If the text is not valid JSON or not a valid Avro schema.
	 */
	static AvroSchema parse(String json) throws IOException {
		Object o;
		try {
			o = JsonParser.DEFAULT.read(json, Object.class);
		} catch (Exception e) {
			throw ioex(e, "Invalid Avro schema JSON: %s", e.getMessage());
		}
		var names = new LinkedHashMap<String,Named>();
		var root = new SchemaParser(names).parse(o, "", 0);
		return new AvroSchema(root, names);
	}

	private static final class SchemaParser {

		private final Map<String,Named> names;

		SchemaParser(Map<String,Named> names) {
			this.names = names;
		}

		Node parse(Object o, String ns, int depth) throws IOException {
			if (depth > MAX_DEPTH)
				throw ioex("Avro schema nesting exceeds %s levels", MAX_DEPTH);
			if (o instanceof String s)
				return fromName(s, ns);
			if (o instanceof List<?> l)
				return parseUnion(l, ns, depth);
			if (o instanceof Map<?,?> m)
				return parseObject(m, ns, depth);
			throw ioex("Invalid Avro schema node: expected string, array or object");
		}

		private Node fromName(String s, String ns) throws IOException {
			for (var k : Kind.values())
				if (eq(k.avroName, s))
					return new Prim(k);
			var full = resolve(s, ns);
			if (full == null)
				throw ioex("Undefined Avro schema name: %s", s);
			return new Ref(full);
		}

		private String resolve(String s, String ns) {
			if (s.indexOf('.') >= 0)
				return names.containsKey(s) ? s : null;
			if (! ns.isEmpty() && names.containsKey(ns + "." + s))
				return ns + "." + s;
			return names.containsKey(s) ? s : null;
		}

		private Node parseUnion(List<?> l, String ns, int depth) throws IOException {
			if (l.isEmpty())
				throw ioex("Avro union must have at least one branch");
			var branches = new ArrayList<Node>();
			var seen = new HashSet<String>();
			for (var b : l) {
				var n = parse(b, ns, depth + 1);
				if (n instanceof Union)
					throw ioex("Avro union cannot directly contain a union");
				if (! seen.add(branchKey(n)))
					throw ioex("Avro union has duplicate branch type: %s", branchKey(n));
				branches.add(n);
			}
			return new Union(branches);
		}

		private static String branchKey(Node n) {
			if (n instanceof Prim p)
				return p.kind().avroName;
			if (n instanceof Arr)
				return "array";
			if (n instanceof Mp)
				return "map";
			return ((Ref)n).name();
		}

		private Node parseObject(Map<?,?> m, String ns, int depth) throws IOException {
			var t = m.get("type");
			if (! (t instanceof String type))
				throw ioex("Avro schema object is missing a string 'type'");
			switch (type) {
				case "array":
					if (! m.containsKey("items"))
						throw ioex("Avro array schema is missing 'items'");
					return new Arr(parse(m.get("items"), ns, depth + 1));
				case "map":
					if (! m.containsKey("values"))
						throw ioex("Avro map schema is missing 'values'");
					return new Mp(parse(m.get("values"), ns, depth + 1));
				case "record", "error":
					return parseRecord(m, ns, depth);
				case "enum":
					return parseEnum(m, ns);
				case "fixed":
					return parseFixed(m, ns);
				default:
					return fromName(type, ns);
			}
		}

		private String defineName(Map<?,?> m, String ns) throws IOException {
			var n = m.get("name");
			if (! (n instanceof String name))
				throw ioex("Avro named type is missing a string 'name'");
			String simple;
			String space;
			var dot = name.lastIndexOf('.');
			if (dot >= 0) {
				simple = name.substring(dot + 1);
				space = name.substring(0, dot);
			} else {
				simple = name;
				var nsAttr = m.get("namespace");
				if (nsAttr == null)
					space = ns;
				else if (nsAttr instanceof String s2)
					space = s2;
				else
					throw ioex("Avro 'namespace' must be a string");
			}
			if (! isValidName(simple))
				throw ioex("Invalid Avro name: %s", simple);
			if (! isValidNamespace(space))
				throw ioex("Invalid Avro namespace: %s", space);
			for (var k : Kind.values())
				if (eq(k.avroName, simple) && space.isEmpty())
					throw ioex("Cannot redefine Avro primitive name: %s", simple);
			var full = space.isEmpty() ? simple : space + "." + simple;
			if (names.containsKey(full))
				throw ioex("Duplicate Avro named type: %s", full);
			if (names.size() >= MAX_NAMED_TYPES)
				throw ioex("Avro schema has more than %s named types", MAX_NAMED_TYPES);
			return full;
		}

		private static String spaceOf(String full) {
			var dot = full.lastIndexOf('.');
			return dot < 0 ? "" : full.substring(0, dot);
		}

		private Node parseRecord(Map<?,?> m, String ns, int depth) throws IOException {
			var full = defineName(m, ns);
			var fields = new ArrayList<Field>();
			names.put(full, new RecordDef(full, fields));
			var f = m.get("fields");
			if (! (f instanceof List<?> fl))
				throw ioex("Avro record schema is missing 'fields'");
			var inner = spaceOf(full);
			var seen = new HashSet<String>();
			for (var fo : fl) {
				if (! (fo instanceof Map<?,?> fm))
					throw ioex("Avro record field must be an object");
				var fn = fm.get("name");
				if (! (fn instanceof String fname) || ! isValidName(fname))
					throw ioex("Invalid Avro field name: %s", fn);
				if (! seen.add(fname))
					throw ioex("Duplicate Avro field name: %s", fname);
				if (! fm.containsKey("type"))
					throw ioex("Avro field '%s' is missing 'type'", fname);
				fields.add(new Field(fname, parse(fm.get("type"), inner, depth + 1)));
			}
			return new Ref(full);
		}

		private Node parseEnum(Map<?,?> m, String ns) throws IOException {
			var full = defineName(m, ns);
			var s = m.get("symbols");
			if (! (s instanceof List<?> sl))
				throw ioex("Avro enum schema is missing 'symbols'");
			var symbols = new ArrayList<String>();
			var seen = new HashSet<String>();
			for (var so : sl) {
				if (! (so instanceof String sym) || ! isValidName(sym))
					throw ioex("Invalid Avro enum symbol: %s", so);
				if (! seen.add(sym))
					throw ioex("Duplicate Avro enum symbol: %s", sym);
				symbols.add(sym);
			}
			names.put(full, new EnumDef(full, symbols));
			return new Ref(full);
		}

		private Node parseFixed(Map<?,?> m, String ns) throws IOException {
			var full = defineName(m, ns);
			var s = m.get("size");
			if (! (s instanceof Number n) || n.longValue() != n.doubleValue())
				throw ioex("Avro fixed schema is missing an integer 'size'");
			var size = n.longValue();
			if (size < 0 || size > MAX_FIXED_SIZE)
				throw ioex("Invalid Avro fixed size: %s", size);
			names.put(full, new FixedDef(full, (int)size));
			return new Ref(full);
		}
	}

	// ------------------------------------------------------------------------------------------------------------
	// Emit
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the canonical JSON form of this schema.
	 *
	 * <p>
	 * Compact, with <js>"type"</js> first.  Each named type is written in full at its first use and by full name after that.
	 *
	 * @return The schema JSON.
	 */
	String toJson() {
		var sb = new StringBuilder();
		emit(root, sb, new HashSet<>(), "");
		return sb.toString();
	}

	private void emit(Node n, StringBuilder sb, Set<String> emitted, String ns) {
		if (n instanceof Prim p) {
			sb.append('"').append(p.kind().avroName).append('"');
		} else if (n instanceof Arr a) {
			sb.append("{\"type\":\"array\",\"items\":");
			emit(a.items(), sb, emitted, ns);
			sb.append('}');
		} else if (n instanceof Mp m) {
			sb.append("{\"type\":\"map\",\"values\":");
			emit(m.values(), sb, emitted, ns);
			sb.append('}');
		} else if (n instanceof Union u) {
			sb.append('[');
			var first = true;
			for (var b : u.branches()) {
				if (! first)
					sb.append(',');
				first = false;
				emit(b, sb, emitted, ns);
			}
			sb.append(']');
		} else {
			emitNamed(((Ref)n).name(), sb, emitted, ns);
		}
	}

	private void emitNamed(String full, StringBuilder sb, Set<String> emitted, String ns) {
		if (! emitted.add(full)) {
			sb.append('"').append(full).append('"');
			return;
		}
		var dot = full.lastIndexOf('.');
		var space = dot < 0 ? "" : full.substring(0, dot);
		var simple = dot < 0 ? full : full.substring(dot + 1);
		var def = names.get(full);
		String kind;
		if (def instanceof RecordDef)
			kind = "record";
		else if (def instanceof EnumDef)
			kind = "enum";
		else
			kind = "fixed";
		sb.append("{\"type\":\"").append(kind).append("\",\"name\":\"").append(simple).append('"');
		if (! space.isEmpty() || ! ns.isEmpty())
			sb.append(",\"namespace\":\"").append(space).append('"');
		if (def instanceof RecordDef rd) {
			sb.append(",\"fields\":[");
			var first = true;
			for (var f : rd.fields()) {
				if (! first)
					sb.append(',');
				first = false;
				sb.append("{\"name\":\"").append(f.name()).append("\",\"type\":");
				emit(f.schema(), sb, emitted, space);
				sb.append('}');
			}
			sb.append(']');
		} else if (def instanceof EnumDef ed) {
			sb.append(",\"symbols\":[");
			var first = true;
			for (var s : ed.symbols()) {
				if (! first)
					sb.append(',');
				first = false;
				sb.append('"').append(s).append('"');
			}
			sb.append(']');
		} else {
			sb.append(",\"size\":").append(((FixedDef)def).size());
		}
		sb.append('}');
	}
}
