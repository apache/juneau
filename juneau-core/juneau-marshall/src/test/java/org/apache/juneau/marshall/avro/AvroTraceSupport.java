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

/**
 * Test helper that builds Avro serializers with a fixed sync marker, which the public builder keeps package-private.
 */
public final class AvroTraceSupport {

	/** A fixed sync marker so golden output is stable. */
	public static final byte[] SYNC = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};

	private AvroTraceSupport() {}

	/**
	 * Builds a serializer with the fixed sync marker.
	 *
	 * @param codec The block codec.
	 * @param blockSize The block size threshold in bytes.
	 * @return A new serializer.
	 */
	public static AvroSerializer serializer(AvroCodec codec, int blockSize) {
		return AvroSerializer.create().syncMarker(SYNC).codec(codec).blockSize(blockSize).build();
	}
}
