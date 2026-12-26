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
/**
 * Java <c>.properties</c> marshalling support.
 *
 * <p>
 * Beans, maps and lists are written as flat <c>key=value</c> lines.  Nested values use dotted names and bracketed
 * list positions (<c>a.b[0].c=v</c>), and the text is escaped using the rules of <c>java.util.Properties</c>, so
 * the output can be read with <c>Properties.load</c> and the parser accepts what <c>Properties.store</c> writes.
 *
 * <h2 class='section'>Usage:</h2>
 * <p class='bjava'>
 * 	String <jv>text</jv> = JavaPropsSerializer.<jsf>DEFAULT</jsf>.write(<jv>myBean</jv>);
 * 	MyBean <jv>bean</jv> = JavaPropsParser.<jsf>DEFAULT</jsf>.read(<jv>text</jv>, MyBean.<jk>class</jk>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JavaProps">Java Properties</a>
 * </ul>
 */
package org.apache.juneau.marshall.javaprops;
