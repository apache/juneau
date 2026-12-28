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
package org.apache.juneau.console.freemarker;

import org.apache.juneau.console.views.*;

/**
 * Terse alias facade for the console view builders plus the page builders of this module.
 *
 * <p>
 * Extends {@link ConsoleDsl}, so a single wildcard static import
 * ({@code import static org.apache.juneau.console.freemarker.FreemarkerDsl.*;}) exposes every
 * {@link ConsoleDsl} alias as well as the aliases declared here for the factories of this module.  Each alias
 * is a one-line delegation to its canonical factory and documents the target with an {@code @see} tag.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>import static</jk> org.apache.juneau.console.freemarker.FreemarkerDsl.*;
 *
 * 	PageSpec <jv>page</jv> = <jsm>pageSpec</jsm>()
 * 		.title(<js>"Contacts"</js>)
 * 		.table(<jsm>tableSpec</jsm>(<js>"contacts"</js>).columns(<jsm>column</jsm>(<js>"name"</js>)));
 * </p>
 *
 * <p>
 * <b>Disjointness invariant:</b> no alias name equals a public static method name of {@code Shorts},
 * {@code HtmlBuilder} or {@link ConsoleDsl}.  As with {@link ConsoleDsl}, a method declared in the importing
 * class hides every statically imported method of the same name.
 */
@SuppressWarnings("java:S1118") // Utility facade with static methods only.
public class FreemarkerDsl extends ConsoleDsl {

	/** Constructor; this class is meant to be subclassed. */
	protected FreemarkerDsl() {}

	/**
	 * Alias for {@link PageSpec#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see PageSpec#create()
	 */
	public static PageSpec pageSpec() { return PageSpec.create(); }

	/**
	 * Alias for {@link CardSpec#of(String,String)}.
	 *
	 * @param type The card type.
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see CardSpec#of(String,String)
	 */
	public static CardSpec cardSpec(String type, String id) { return CardSpec.of(type, id); }

	/**
	 * Alias for {@link SwitcherDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see SwitcherDef#create(String)
	 */
	public static SwitcherDef switcherDef(String id) { return SwitcherDef.create(id); }

	/**
	 * Alias for {@link StatDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see StatDef#create(String)
	 */
	public static StatDef statDef(String id) { return StatDef.create(id); }

	/**
	 * Alias for {@link DashboardSpec#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see DashboardSpec#create(String)
	 */
	public static DashboardSpec dashboardSpec(String id) { return DashboardSpec.create(id); }

	/**
	 * Alias for {@link DataSourceDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see DataSourceDef#create(String)
	 */
	public static DataSourceDef dataSourceDef(String id) { return DataSourceDef.create(id); }

	/**
	 * Alias for {@link SearchSection#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see SearchSection#create()
	 */
	public static SearchSection searchSection() { return SearchSection.create(); }

	/**
	 * Alias for {@link CardSection#of(ChartDef)}.
	 *
	 * @param chart The chart definition.
	 * @return The result of the canonical factory.
	 * @see CardSection#of(ChartDef)
	 */
	public static CardSection cardSection(ChartDef chart) { return CardSection.of(chart); }

	/**
	 * Alias for {@link CardSection#of(CardSpec)}.
	 *
	 * @param card The card definition.
	 * @return The result of the canonical factory.
	 * @see CardSection#of(CardSpec)
	 */
	public static CardSection cardSection(CardSpec card) { return CardSection.of(card); }
}
