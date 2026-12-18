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
package org.apache.juneau.commons.collections;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;

/** Runs a main class in a fresh JVM so static initializers see chosen system properties. */
final class ForkedJvm {

	private ForkedJvm() {}

	/**
	 * @return The child's stdout+stderr as key=value lines parsed into a map (lines without '=' are ignored).
	 */
	static Map<String,String> run(Map<String,String> sysProps, Class<?> main, String... args) throws Exception {
		var cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
		var cmd = new ArrayList<String>();
		cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
		sysProps.forEach((k, v) -> cmd.add("-D" + k + "=" + v));
		cmd.add("-cp");
		cmd.add(cp);
		cmd.add(main.getName());
		cmd.addAll(Arrays.asList(args));
		var p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
		var out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (! p.waitFor(60, TimeUnit.SECONDS)) {
			p.destroyForcibly();
			throw new IllegalStateException("Forked JVM timed out:\n" + out);
		}
		var m = new LinkedHashMap<String,String>();
		for (var line : out.split("\\R")) {
			var i = line.indexOf('=');
			if (i > 0)
				m.put(line.substring(0, i), line.substring(i + 1));
		}
		m.put("exit", String.valueOf(p.exitValue()));
		m.put("raw", out);
		return m;
	}
}
