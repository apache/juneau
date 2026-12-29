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
 * A typed, declarative "rich DataTables view" toolkit that serializes to the frozen {@code VIEW_META} JSON wire
 * contract consumed by the first-party client runtime.
 *
 * <p>
 * This optional module builds on {@code juneau-console-datatables} (the server-side query protocol).
 * Table authoring now lives in FTL {@code <@card type="datatables">} catalogs; this module keeps the
 * {@code VIEW_META} JSON contract constants ({@link org.apache.juneau.console.views.ViewsMixin ViewsMixin},
 * {@link org.apache.juneau.console.views.ViewTable ViewTable}), region mounting
 * ({@link org.apache.juneau.console.views.RegionDef RegionDef}, {@link org.apache.juneau.console.views.RegionTable RegionTable}),
 * bulk-mutate / row-action types, and the first-party
 * {@code juneau-views.js}/{@code juneau-ribbon.js}/{@code juneau-renders.js} runtime.
 *
 * <p>
 * The module owns a dependency-free base {@code .tag} chip stylesheet and takes <b>no</b> hard dependency on
 * {@code juneau-console}: the base chip keeps client-rendered views legible standalone, while
 * console-ui's palette themes the shared {@code .tag.<domain>.<value>} class-name contract when present.
 *
 * <p>
 * Alongside the DataTables view it also hosts the reusable calendar widget.
 * {@link org.apache.juneau.console.views.CalendarEmitter CalendarEmitter} paints a
 * {@code data-juneau-calendar} month (grid, spanning-bar lanes, chip order, "+N more") on the server, and the
 * shipped {@code juneau-calendar.js}/{@code juneau-calendar.css} runtime hydrates it and lays out every other
 * month client-side with the same rules ({@link org.apache.juneau.console.views.CalendarLayout CalendarLayout}
 * is the server-side twin).  The
 * {@link org.apache.juneau.console.widgets.CalendarDef} bean itself lives in {@code juneau-console-widgets}
 * (bean-only, no dependency on views); views <b>composes</b> it here.
 *
 * <h2 class='section'>Complex dialogs and nested popups (v1):</h2>
 * <p>
 * A {@link org.apache.juneau.console.views.RowAction RowAction} whose presentation is {@code DIALOG} opens a declarative
 * popup dialog described by {@link org.apache.juneau.console.widgets.ModalDef}.  The dialog may carry a
 * {@link org.apache.juneau.console.widgets.FormDef} whose
 * {@link org.apache.juneau.console.widgets.FormDef.Input}
 * controls are the seven-type vocabulary &mdash; {@code text}, {@code textarea}, {@code password} (masked, write-only, never
 * pre-filled), {@code checkbox}, {@code toggle} (a {@code role=switch}), {@code select} (single-select), and {@code action} (a button holding an
 * {@link org.apache.juneau.console.widgets.ActionRef} that opens a further dialog for a named row action, the
 * composition trigger).  Typed inputs are always painted from the model with {@code createElement} + {@code .value} /
 * {@code .checked} / {@code textContent} &mdash; never as markup &mdash; so a live-data or hostile field value can
 * never become an element.  The client adds advisory inline validation (required, {@code maxLength}, {@code pattern})
 * that blocks the confirm while the <b>server submit stays fully authoritative</b>; a {@code pattern} that a browser
 * regex engine rejects fails <i>open</i> rather than blocking a legitimate submit.
 *
 * <p>
 * At runtime, dialogs, cell popovers, and row-action menus share a single popup layer stack that owns focus trapping,
 * Escape-dismiss of the top layer, focus restore on close, and z-ordering.  Cell-anchored surfaces are portalled to
 * {@code document.body} as {@code position:fixed} so an overflow ancestor cannot clip them; the page-size chooser
 * stays {@code position:absolute}.  The v1 stack caps <b>dialog-kind</b> layers at two: a third dialog is a visible
 * refusal painted into the current top dialog rather than an unbounded stack.
 *
 * <p>
 * Both beans {@code implements Widget}: each declares a {@code CONTRACT_VERSION} and a {@link
 * org.apache.juneau.console.widgets.FormDef#validate() validate()} invariant check, and each guarantees the
 * instance version is present from construction, confirm-only or form-bearing alike &mdash; independent of whether
 * the serving path calls {@link org.apache.juneau.console.widgets.FormDef#checked() checked()}.
 * When a form is present the client enforces a fail-loud handshake &mdash; BOTH the modal and the nested form
 * version must match the runtime's baked-in version or the dialog refuses to open; a confirm-only dialog (no form)
 * is never version-gated, even though it now carries the same version.
 *
 * <h2 class='section'>Relocated: the dialog beans now live in the widgets module</h2>
 * <p>
 * {@code ModalDef} and {@code FormDef} were general enough to belong to the shared widget vocabulary, so they have
 * moved from this package to {@code org.apache.juneau.console.widgets}.  This is a <b>breaking package
 * relocation with no shim</b>: a deprecated forwarding class left behind here would re-create the views&rarr;widgets
 * dependency in reverse, so applications update their imports instead.  Only the dialog beans moved &mdash; the
 * table/row-action types they are used with ({@link org.apache.juneau.console.views.RowAction RowAction},
 * {@link org.apache.juneau.console.views.IdempotencyKey IdempotencyKey},
 * {@link org.apache.juneau.console.views.ActionResult ActionResult},
 * {@link org.apache.juneau.console.views.WritePermit WritePermit}) stay here.  The dialog/form <b>runtime</b> also stays
 * here, inside {@code juneau-views.js}: after the move a widgets-module bean is driven by a views-module script,
 * which is deliberate rather than accidental (splitting that monolith is a separate concern).
 *
 * <h2 class='section'>Keyboard shortcuts, the command palette and global search</h2>
 * <p>
 * {@code juneau-views.js} keeps one shortcut registry ({@code JuneauViews.shortcuts.register/unregister/list}) and a
 * command palette ({@code JuneauViews.palette.open/close/registerCommand/unregisterCommand}).  The palette lists the
 * page's navigation, its enabled ribbon actions, registered commands and recent items, and, once the contract carries
 * {@code header.search}, matching records from the search endpoint.  A resource serves that endpoint by implementing
 * {@link org.apache.juneau.console.views.SearchMixin SearchMixin} over a {@link org.apache.juneau.console.views.SearchDef SearchDef}
 * whose {@link org.apache.juneau.console.views.SearchSource SearchSource}s each apply the visibility of their own table;
 * a template turns the palette on with the {@code <@search>} directive.
 *
  * <h2 class='section'>Follow-ons (not in this cut):</h2>
 * <ul>
 * 	<li>A second in-tree dialog-form consumer is a 10.0-destination follow-on.
 * 	<li>Richer controls (cron editor, rich text) are deferred.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link org.apache.juneau.console.views.CalendarEmitter}
 * 	<li class='jc'><c>juneau-calendar.js</c>
 * 	<li class='jc'>{@link org.apache.juneau.console.datatables.adapter.DataTablesQuery}
 * 	<li class='jc'>{@link org.apache.juneau.console.datatables.DataTablesColumns}
 * 	<li class='link'><a class="doclink" href="https://datatables.net/manual/server-side">DataTables Server-Side Processing</a>
 * </ul>
 */
package org.apache.juneau.console.views;
