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

import java.lang.reflect.*;

import org.apache.juneau.commons.reflect.*;

/** Main class run in a forked JVM by CacheEviction_Env_Test. Prints key=value lines. */
public final class CacheForkProbe {

	private CacheForkProbe() {}

	public static void main(String[] args) throws Exception {
		if (args.length > 0 && "eviction".equals(args[0])) {
			System.out.println("cache=" + Cache.of(String.class, String.class).build().evictionForTest());
			System.out.println("cache2=" + Cache2.of(String.class, String.class, String.class).build().evictionForTest());
			System.out.println("cache3=" + Cache3.of(String.class, String.class, String.class, String.class).build().evictionForTest());
			System.out.println("cache4=" + Cache4.of(String.class, String.class, String.class, String.class, String.class).build().evictionForTest());
			System.out.println("cache5=" + Cache5.of(String.class, String.class, String.class, String.class, String.class, String.class).build().evictionForTest());
			System.out.println("weak=" + Cache.of(String.class, String.class).weak().build().evictionForTest());
			System.out.println("zero=" + Cache.of(String.class, String.class).maxSize(0).build().evictionForTest());
			return;
		}
		// Touch Cache.Builder FIRST, with ClassInfo not yet loaded, so any Builder -> Settings -> ClassInfo loop can happen.
		var c = Cache.of(String.class, String.class).build();
		System.out.println("builtOk=true");
		System.out.println("probeMaxSize=" + intField(c, "maxSize"));
		System.out.println("disableCaching=" + boolField(c, "disableCaching"));
		// Now read the ClassInfo cache, which may have been built re-entrantly.
		var f = ClassInfo.class.getDeclaredField("CACHE");
		f.setAccessible(true);
		System.out.println("classInfoCacheMaxSize=" + intField(f.get(null), "maxSize"));
	}

	static boolean boolField(Object o, String name) throws Exception {
		Field f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.getBoolean(o);
	}

	static int intField(Object o, String name) throws Exception {
		Field f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.getInt(o);
	}
}
