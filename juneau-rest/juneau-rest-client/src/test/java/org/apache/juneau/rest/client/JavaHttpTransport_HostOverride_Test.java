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
package org.apache.juneau.rest.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.logging.Level;

import org.apache.juneau.commons.logging.LogRecordCapture;
import org.junit.jupiter.api.*;

/**
 * Verifies the {@code allowHostHeaderOverride()} opt-in of {@code JavaHttpTransportBuilder}, which sets a JVM-wide property.
 */
@SuppressWarnings("resource") // Transport instances are short-lived test fixtures.
class JavaHttpTransport_HostOverride_Test {

	private static final String PROP = "jdk.httpclient.allowRestrictedHeaders";

	private String saved;

	@BeforeAll static void initJdkRestrictedHeaders() {
		// The JDK reads this property once, when its internal header utilities first load, and caches the result for the
		// whole JVM.  Load them now, before any test here clears the property, so a later class that relies on the
		// JVM-level flag does not inherit an empty allow-list.
		try {
			HttpRequest.newBuilder(URI.create("http://127.0.0.1/")).header("Host", "example.com");
		} catch (IllegalArgumentException e) {
			// Restricted when the flag is absent; either outcome has initialized the cache.
		}
	}

	@BeforeEach void save() {
		saved = System.getProperty(PROP);
		System.clearProperty(PROP);
	}

	@AfterEach void restore() {
		if (saved == null)
			System.clearProperty(PROP);
		else
			System.setProperty(PROP, saved);
	}

	@Test void a01_defaultBuild_doesNotTouchTheProperty() {
		JavaHttpTransport.builder().build();
		assertNull(System.getProperty(PROP));
	}

	@Test void a02_optIn_addsHost() {
		JavaHttpTransport.builder().allowHostHeaderOverride().build();
		assertEquals("host", System.getProperty(PROP));
	}

	@Test void a06_optIn_logsAWarning() {
		var records = LogRecordCapture.quietly(JavaHttpTransport.class, () -> JavaHttpTransport.builder().allowHostHeaderOverride().build());
		assertTrue(records.stream().anyMatch(r -> r.getLevel() == Level.WARNING && r.getMessage().contains(PROP)));
	}

	@Test void a03_optIn_appendsToExistingValue() {
		System.setProperty(PROP, "connection");
		JavaHttpTransport.builder().allowHostHeaderOverride().build();
		assertEquals("connection,host", System.getProperty(PROP));
	}

	@Test void a04_optIn_leavesAnExistingHostEntryAlone() {
		System.setProperty(PROP, "Host,connection");
		JavaHttpTransport.builder().allowHostHeaderOverride().build();
		assertEquals("Host,connection", System.getProperty(PROP));
	}

	@Test void a05_withoutOptIn_pinnedRequestWithHostOverrideFailsClosed() throws Exception {
		// The JDK caches the restricted-header list per JVM, so run the scenario in a child JVM that never had the flag.
		var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		var process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), Probe.class.getName()).redirectErrorStream(true).start();
		var output = new ByteArrayOutputStream();
		var copier = new Thread(() -> {
			try {
				process.getInputStream().transferTo(output);
			} catch (IOException e) {
				// Output is diagnostic only.
			}
		});
		copier.start();
		if (! process.waitFor(60, TimeUnit.SECONDS)) {
			process.destroyForcibly();
			process.waitFor();
		}
		copier.join(5000);
		assertEquals(0, process.exitValue(), () -> "Child JVM failed:\n" + output.toString(StandardCharsets.UTF_8));
	}

	/**
	 * Entry point for the child JVM of {@code a05}: exits 0 only when a pinned request carrying a Host override fails closed.
	 */
	public static final class Probe {
		private Probe() {}

		public static void main(String[] args) {
			try {
				HttpRequest.newBuilder(URI.create("http://127.0.0.1/")).header("Host", "example.com");
				System.out.println("Host header was not restricted");
				System.exit(2);
			} catch (IllegalArgumentException e) {
				// Restricted, as expected.
			}
			var transport = JavaHttpTransport.builder().build();
			var request = TransportRequest.builder().method("GET").uri("http://localhost:1/").remoteUrlPolicy(true, false).build();
			try {
				transport.execute(request);
				System.out.println("No exception thrown");
				System.exit(1);
			} catch (TransportException e) {
				if (e.getMessage() == null) {
					System.out.println("TransportException had no message");
					System.exit(1);
				}
				System.exit(0);
			} catch (Exception e) {
				e.printStackTrace();
				System.exit(1);
			}
		}
	}
}
