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

import java.util.*;

import org.apache.juneau.marshall.avro.AvroSchema.Node;

/**
 * An intermediate value tree produced by the serializer session.
 *
 * <p>
 * Each datum knows the schema of its non-null form; the schema of the enclosing position is derived by merging the
 * schemas of its children, which is what lets the writer pick a union for nullable positions.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"java:S9398" // Sealed hierarchy: the permitted datum records are nested so the closed set is declared in one place; the interface is package-private.
})
sealed interface AvroDatum {

	/**
	 * Returns the schema of the non-null form of this value.
	 *
	 * @return The schema.  {@link AvroSchema#NULL} when nothing is known about the value's type.
	 */
	Node schema();

	/** A null value; the schema is the statically known type of the position (or <c>null</c> when unknown). */
	record DNull(Node schema) implements AvroDatum {}

	/** A boolean. */
	record DBool(boolean value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.BOOLEAN; }
	}

	/** An int. */
	record DInt(int value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.INT; }
	}

	/** A long. */
	record DLong(long value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.LONG; }
	}

	/** A float. */
	record DFloat(float value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.FLOAT; }
	}

	/** A double. */
	record DDouble(double value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.DOUBLE; }
	}

	/** A string. */
	record DStr(String value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.STRING; }
	}

	/** Bytes. */
	record DBytes(byte[] value) implements AvroDatum {
		@Override public Node schema() { return AvroSchema.BYTES; }

		@Override public boolean equals(Object o) {
			return o instanceof DBytes o2 && Arrays.equals(value, o2.value);
		}

		@Override public int hashCode() {
			return Arrays.hashCode(value);
		}

		@Override public String toString() {
			return "DBytes[value=" + Arrays.toString(value) + "]";
		}
	}

	/** An enum symbol. */
	record DEnum(String fullName, String symbol) implements AvroDatum {
		@Override public Node schema() { return new AvroSchema.Ref(fullName); }
	}

	/** A record; <c>names</c> and <c>values</c> are parallel (the fields this instance carries, in order). */
	record DRec(String fullName, List<String> names, List<AvroDatum> values) implements AvroDatum {
		@Override public Node schema() { return new AvroSchema.Ref(fullName); }
	}

	/** An array; <c>itemSchema</c> is the schema of an item position (already nullable where required). */
	record DArr(List<AvroDatum> items, Node itemSchema) implements AvroDatum {
		@Override public Node schema() { return new AvroSchema.Arr(itemSchema); }
	}

	/** A map; <c>valueSchema</c> is the schema of a value position (already nullable where required). */
	record DMap(List<String> keys, List<AvroDatum> values, Node valueSchema) implements AvroDatum {
		@Override public Node schema() { return new AvroSchema.Mp(valueSchema); }
	}
}
