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
package org.apache.juneau.rest.server.config;

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.avro.*;
import org.apache.juneau.marshall.bson.*;
import org.apache.juneau.marshall.cbor.*;
import org.apache.juneau.marshall.csv.*;
import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.html.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.markdown.*;
import org.apache.juneau.marshall.msgpack.*;
import org.apache.juneau.marshall.oapi.*;
import org.apache.juneau.marshall.parquet.*;
import org.apache.juneau.marshall.plaintext.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.smile.*;
import org.apache.juneau.marshall.soap.*;
import org.apache.juneau.marshall.toml.*;
import org.apache.juneau.marshall.uon.*;
import org.apache.juneau.marshall.urlencoding.*;
import org.apache.juneau.marshall.xml.*;
import org.apache.juneau.marshall.yaml.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;

/**
 * Predefined configuration for a REST resource that supports all languages
 * and provides common default configuration values.
 *
 * <p>
 * 	Default settings defined:
 * </p>
 * <ul class='spaced-list'>
 * 	<li class='ja'>{@link Rest}:
 * 		<ul>
 * 			<li class='jma'>{@link Rest#serializers() serializers}:
 * 				<ul class='javatree'>
 * 					<li class='jc'>{@link HtmlDocSerializer}
 * 					<li class='jc'>{@link HtmlStrippedDocSerializer}
 * 					<li class='jc'>{@link HtmlSchemaDocSerializer}
 * 					<li class='jc'>{@link JsonSerializer}
 * 					<li class='jc'>{@link Json5Serializer}
 * 					<li class='jc'>{@link Json5lSerializer}
 * 					<li class='jc'>{@link JsonSchemaSerializer}
 * 					<li class='jc'>{@link XmlDocSerializer}
 * 					<li class='jc'>{@link UonSerializer}
 * 					<li class='jc'>{@link UrlEncodingSerializer}
 * 					<li class='jc'>{@link OpenApiSerializer}
 * 					<li class='jc'>{@link MsgPackSerializer}
 * 					<li class='jc'>{@link SoapXmlSerializer}
 * 					<li class='jc'>{@link PlainTextSerializer}
 * 				</ul>
 * 			</li>
 * 			<li class='jma'>{@link Rest#parsers() parsers}:
 * 				<ul class='javatree'>
 * 					<li class='jc'>{@link JsonParser}
 * 					<li class='jc'>{@link Json5Parser}
 * 					<li class='jc'>{@link Json5lParser}
 * 					<li class='jc'>{@link XmlParser}
 * 					<li class='jc'>{@link HtmlParser}
 * 					<li class='jc'>{@link UonParser}
 * 					<li class='jc'>{@link UrlEncodingParser}
 * 					<li class='jc'>{@link OpenApiParser}
 * 					<li class='jc'>{@link MsgPackParser}
 * 					<li class='jc'>{@link PlainTextParser}
 * 				</ul>
 * 			</li>
 * 			<li class='jma'>{@link Rest#config() config}:  <js>"${S:juneau.configFile:SYSTEM_DEFAULT}"</js>
 *		</ul>
 *	</li>
 * 	<li class='ja'>{@link MarshalledConfig}:
 * 		<ul>
 * 			<li class='jma'>{@link BeanConfig#ignoreUnknownBeanProperties() ignoreUnknownBeanProperties}:  <js>"true"</js>
 * 		</ul>
 * 	</li>
 * 	<li class='ja'>{@link SerializerConfig}:
 * 		<ul>
 * 			<li class='jma'>{@link SerializerConfig#uriResolution() uriResolution}:  <js>"ROOT_RELATIVE"</js>
 * 		</ul>
 * 	</li>
 * 	<li class='ja'>{@link HtmlDocConfig}:
 * 		<ul>
 * 			<li class='jma'>{@link HtmlDocConfig#header() header}:  <js>"&lt;h1&gt;${RS:title}&lt;/h1&gt;&lt;h2&gt;${RS:operationSummary:description}&lt;/h2&gt;${C:REST/header}"</js>
 * 			<li class='jma'>{@link HtmlDocConfig#navlinks() navlinks}:  <js>"up: request:/.."</js>
 * 			<li class='jma'>{@link HtmlDocConfig#stylesheet() stylesheet}:  <js>"${C:REST/theme:servlet:/htdocs/themes/devops.css}"</js>
 * 			<li class='jma'>{@link HtmlDocConfig#head() head}:  <js>"${C:REST/head}"</js>
 * 			<li class='jma'>{@link HtmlDocConfig#footer() footer}:  <js>"${C:REST/footer}"</js>
 * 			<li class='jma'>{@link HtmlDocConfig#nowrap() nowrap}:  <js>"true"</js>
 * 		</ul>
 * 	</li>
 * </ul>
 *
 * <p>
 * 	This annotation can be applied to REST resource classes to define common default configurations:
 * </p>
 * <p class='bjava'>
 * 	<jc>// Used on a top-level resource.</jc>
 * 	<ja>@Rest</ja>
 * 	<jk>public class</jk> MyResource <jk>extends</jk> RestServlet <jk>implements</jk> BasicUniversalConfig { ... }
 * </p>
 * <p class='bjava'>
 * 	<jc>// Used on a child resource.</jc>
 * 	<ja>@Rest</ja>
 * 	<jk>public class</jk> MyResource <jk>extends</jk> RestResource <jk>implements</jk> BasicUniversalConfig { ... }
 * </p>
 *
 * <p>
 * 	Note that the framework will aggregate annotations defined on all classes in the class hierarchy with
 * 	values defined on child classes overriding values defined on parent classes.  That allows any values defined
 * 	on this interface to be overridden by annotations defined on the implemented class.
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li>Related base classes:
 * 	<ul class='javatreec'>
 * 		<li class='jc'>{@link BasicRestServlet}
 * 		<li class='jc'>{@link BasicRestServletGroup}
 * 		<li class='jc'>{@link BasicRestResource}
 * 		<li class='jc'>{@link BasicRestResourceGroup}
 * 	</ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/RestAnnotatedClasses">@Rest-Annotated Class</a>
 * </ul>
 */
// @formatter:off
@Rest(

	// Default serializers for all Java methods in the class.
	serializers={
		HtmlDocSerializer.class, // HTML must be listed first because Internet Explore does not include text/html in their Accept header.
		HtmlStrippedDocSerializer.class,
		HtmlSchemaDocSerializer.class,
		HjsonSerializer.class,
		HoconSerializer.class,
		JsonSerializer.class,
		JcsSerializer.class,
		Json5Serializer.class,
		Json5lSerializer.class,
		JsonlSerializer.class,
		JsonSchemaSerializer.class,
		XmlDocSerializer.class,
		UonSerializer.class,
		UrlEncodingSerializer.class,
		OpenApiSerializer.class,
		BsonSerializer.class,
		CborSerializer.class,
		SmileSerializer.class,
		IonSerializer.class,
		IonBinarySerializer.class,
		MsgPackSerializer.class,
		SoapXmlSerializer.class,
		PlainTextSerializer.class,
		CsvSerializer.class,
		YamlSerializer.class,
		TomlSerializer.class,
		IniSerializer.class,
		JavaPropsSerializer.class,
		ParquetSerializer.class,
		AvroSerializer.class,
		PrototextSerializer.class,
		MarkdownSerializer.class
	},

	// Default parsers for all Java methods in the class.
	parsers={
		JsonParser.class,
		Json5Parser.class,
		Json5lParser.class,
		JsonlParser.class,
		XmlParser.class,
		HtmlParser.class,
		HjsonParser.class,
		HoconParser.class,
		UonParser.class,
		UrlEncodingParser.class,
		OpenApiParser.class,
		BsonParser.class,
		CborParser.class,
		SmileParser.class,
		IonParser.class,
		IonBinaryParser.class,
		MsgPackParser.class,
		PlainTextParser.class,
		CsvParser.class,
		YamlParser.class,
		TomlParser.class,
		IniParser.class,
		JavaPropsParser.class,
		ParquetParser.class,
		AvroParser.class,
		PrototextParser.class,
		MarkdownParser.class
	},

	// Serializer session properties that clients are allowed to override via HTTP headers/query parameters.
	allowedSerializerOptions={
		"useWhitespace",          // WriterSerializer - enable/disable whitespace
		"maxIndent",              // WriterSerializer - max indentation level
		"quoteChar",              // WriterSerializer - quote character
		"keepNullProperties",     // SerializerSession - include null properties
		"trimStrings",            // SerializerSession - trim string values
		"addBeanTypes",           // SerializerSession - add bean type annotations
		"addRootType",            // SerializerSession - add root type annotation
		"sortCollections",        // SerializerSession - sort collections
		"sortMaps",               // SerializerSession - sort maps
		"trimEmptyCollections",   // SerializerSession - trim empty collections
		"trimEmptyMaps",          // SerializerSession - trim empty maps
		"binaryFormat",           // OutputStreamSerializer - binary encoding format
		"escapeSolidus",          // JsonSerializerSession - escape forward slashes
		"encoding",               // UonSerializerSession - URL-encode characters
		"paramFormat",            // UonSerializerSession - parameter format style
		"addNamespaceUrisToRoot", // XmlSerializerSession - add namespace URIs to root
		"autoDetectNamespaces",   // XmlSerializerSession - auto-detect namespaces
		"enableNamespaces",       // XmlSerializerSession - enable namespace support
		"textNodeDelimiter",      // XmlSerializerSession - text node delimiter
		"addKeyValueTableHeaders",// HtmlSerializerSession - add key/value table headers
		"detectLabelParameters",  // HtmlSerializerSession - detect label parameters
		"detectLinksInStrings",   // HtmlSerializerSession - detect links in strings
		"labelParameter",         // HtmlSerializerSession - label parameter name
		"uriAnchorText",          // HtmlSerializerSession - URI anchor text strategy
		"byteArrayFormat",        // CsvSerializerSession - byte array encoding format
		"allowNestedStructures"   // CsvSerializerSession - allow nested structures
	},

	// Parser session properties that clients are allowed to override via HTTP headers/query parameters.
	allowedParserOptions={
		"trimStrings",            // ParserSession - trim string values
		"binaryFormat",           // InputStreamParser - binary decoding format
		"validateEnd",            // JsonParserSession/UonParserSession - validate end of input
		"decoding",               // UonParserSession - URL-decode characters
		"expandedParams",         // UrlEncodingParserSession - expanded parameters
		"preserveRootElement",    // XmlParserSession - preserve root element
		"validating"              // XmlParserSession - validate XML
	}
)
public interface BasicUniversalConfig extends DefaultConfig, DefaultHtmlConfig {}