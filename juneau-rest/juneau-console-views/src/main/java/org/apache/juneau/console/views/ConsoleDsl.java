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
package org.apache.juneau.console.views;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.bean.html5.Div;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.terminal.report.*;

/**
 * Terse alias facade for the console view builders.
 *
 * <p>
 * A single wildcard static import
 * ({@code import static org.apache.juneau.console.views.ConsoleDsl.*;}) exposes one lower-camel-case alias for
 * every {@code create(...)} or {@code of(...)} factory of the view classes, so a page builder reads
 * {@code column("name")} instead of {@code Column.create("name")}.  Every alias is a one-line delegation to its
 * canonical factory and documents the target with an {@code @see} tag.  Aliases are named after the class that owns
 * the factory; a nested class is named Outer then Inner ({@code regionField} for {@code RegionDef.Field}), and a
 * class that has both an {@code of} and a {@code create} factory gives the builder form a {@code Builder} suffix
 * ({@code fileLineIndexBuilder}).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>import static</jk> org.apache.juneau.console.views.ConsoleDsl.*;
 *
 * 	TableSpec <jv>table</jv> = <jsm>tableSpec</jsm>(<js>"contacts"</js>)
 * 		.columns(<jsm>column</jsm>(<js>"firstName"</js>), <jsm>column</jsm>(<js>"lastName"</js>))
 * 		.rowActions(<jsm>rowAction</jsm>(<js>"delete"</js>).endpoint(<js>"/contacts/{id}"</js>));
 * </p>
 *
 * <p>
 * <b>Bus aliases:</b> {@code serverBus}, {@code busPolicy} and {@code rowFrames} delegate to the
 * {@code juneau-console-bus} module, which this module declares as an optional dependency.  A page that calls them
 * adds that module itself; every other alias works without it.
 *
 * <p>
 * <b>Disjointness invariant:</b> no alias name equals a public static method name of {@code Shorts} or
 * {@code HtmlDsl}, so this facade can be wildcard-imported next to either with no collision.  A test enforces
 * it.
 *
 * <p>
 * <b>A local helper hides the import.</b>  A method declared in the importing class hides every statically imported
 * method of the same name, whatever its parameters.  A page builder that declares its own {@code column(...)} or
 * {@code render(...)} helper therefore loses the alias for all overloads; rename the helper.
 */
@SuppressWarnings({
	"java:S107", // Some factories take many positional arguments; the alias must mirror them.
	"java:S1118", // Utility facade with static methods only.
	"java:S6539" // Wide facade: one tiny independent alias per factory by design.
})
public class ConsoleDsl {

	/** Constructor; this class is meant to be subclassed. */
	protected ConsoleDsl() {}

	// ---- Table ----
	/**
	 * Alias for {@link TableSpec#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see TableSpec#create(String)
	 */
	public static TableSpec tableSpec(String id) { return TableSpec.create(id); }
	/**
	 * Alias for {@link Column#create(String)}.
	 *
	 * @param name The name.
	 * @return The result of the canonical factory.
	 * @see Column#create(String)
	 */
	public static Column column(String name) { return Column.create(name); }
	/**
	 * Alias for {@link FilterPreset#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see FilterPreset#create(String)
	 */
	public static FilterPreset filterPreset(String id) { return FilterPreset.create(id); }
	/**
	 * Alias for {@link SelectionDef#create(String)}.
	 *
	 * @param rowIdField The row-id field name.
	 * @return The result of the canonical factory.
	 * @see SelectionDef#create(String)
	 */
	public static SelectionDef selectionDef(String rowIdField) { return SelectionDef.create(rowIdField); }
	/**
	 * Alias for {@link BulkMutateDef#create(WritePermit,SelectionDef)}.
	 *
	 * @param permit The write permit.
	 * @param selection The selection definition.
	 * @return The result of the canonical factory.
	 * @see BulkMutateDef#create(WritePermit,SelectionDef)
	 */
	public static BulkMutateDef bulkMutateDef(WritePermit permit, SelectionDef selection) { return BulkMutateDef.create(permit, selection); }
	/**
	 * Alias for {@link CacheDef#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see CacheDef#create()
	 */
	public static CacheDef cacheDef() { return CacheDef.create(); }
	/**
	 * Alias for {@link BadgeDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see BadgeDef#create(String)
	 */
	public static BadgeDef badgeDef(String id) { return BadgeDef.create(id); }
	/**
	 * Alias for {@link QuickStat#of(String,String,Object)}.
	 *
	 * @param id The stable id.
	 * @param label The label.
	 * @param value The value.
	 * @return The result of the canonical factory.
	 * @see QuickStat#of(String,String,Object)
	 */
	public static QuickStat quickStat(String id, String label, Object value) { return QuickStat.of(id, label, value); }
	/**
	 * Alias for {@link RowDetail#create(String)}.
	 *
	 * @param endpoint The endpoint URL.
	 * @return The result of the canonical factory.
	 * @see RowDetail#create(String)
	 */
	public static RowDetail rowDetail(String endpoint) { return RowDetail.create(endpoint); }
	/**
	 * Alias for {@link CellPopover#of(PopoverField...)}.
	 *
	 * @param fields The fields.
	 * @return The result of the canonical factory.
	 * @see CellPopover#of(PopoverField...)
	 */
	public static CellPopover cellPopover(PopoverField... fields) { return CellPopover.of(fields); }
	/**
	 * Alias for {@link PopoverField#of(String)}.
	 *
	 * @param data The data key.
	 * @return The result of the canonical factory.
	 * @see PopoverField#of(String)
	 */
	public static PopoverField popoverField(String data) { return PopoverField.of(data); }
	/**
	 * Alias for {@link ViewDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see ViewDef#create(String)
	 */
	public static ViewDef viewDef(String id) { return ViewDef.create(id); }
	/**
	 * Alias for {@link TopicDecl#of(String)}.
	 *
	 * @param topic The topic id.
	 * @return The result of the canonical factory.
	 * @see TopicDecl#of(String)
	 */
	public static TopicDecl topicDecl(String topic) { return TopicDecl.of(topic); }

	// ---- Row action ----
	/**
	 * Alias for {@link RowAction#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see RowAction#create(String)
	 */
	public static RowAction rowAction(String id) { return RowAction.create(id); }
	/**
	 * Alias for {@link RowActionEnabledRule#of(String,Op,Object,String)}.
	 *
	 * @param field The row field name.
	 * @param op The comparison operator.
	 * @param value The value.
	 * @param reason The reason shown when the rule disables the action.
	 * @return The result of the canonical factory.
	 * @see RowActionEnabledRule#of(String,Op,Object,String)
	 */
	public static RowActionEnabledRule rowActionEnabledRule(String field, Op op, Object value, String reason) { return RowActionEnabledRule.of(field, op, value, reason); }
	/**
	 * Alias for {@link RowActionEnabledRule#of(String,Op,String)}.
	 *
	 * @param field The row field name.
	 * @param op The comparison operator.
	 * @param reason The reason shown when the rule disables the action.
	 * @return The result of the canonical factory.
	 * @see RowActionEnabledRule#of(String,Op,String)
	 */
	public static RowActionEnabledRule rowActionEnabledRule(String field, Op op, String reason) { return RowActionEnabledRule.of(field, op, reason); }

	// ---- Render ----
	/**
	 * Alias for {@link Render#of(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see Render#of(String)
	 */
	public static Render render(String id) { return Render.of(id); }

	// ---- Region ----
	/**
	 * Alias for {@link RegionDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see RegionDef#create(String)
	 */
	public static RegionDef regionDef(String id) { return RegionDef.create(id); }
	/**
	 * Alias for {@link RegionDef.Field#of(String)}.
	 *
	 * @param data The data key.
	 * @return The result of the canonical factory.
	 * @see RegionDef.Field#of(String)
	 */
	public static RegionDef.Field regionField(String data) { return RegionDef.Field.of(data); }
	/**
	 * Alias for {@link RegionTable#of(RegionDef)}.
	 *
	 * @param region The region definition.
	 * @return The result of the canonical factory.
	 * @see RegionTable#of(RegionDef)
	 */
	public static Div regionTable(RegionDef region) { return RegionTable.of(region); }
	/**
	 * Alias for {@link RegionTable#of(RegionDef,String)}.
	 *
	 * @param region The region definition.
	 * @param csrfToken The CSRF token.
	 * @return The result of the canonical factory.
	 * @see RegionTable#of(RegionDef,String)
	 */
	public static Div regionTable(RegionDef region, String csrfToken) { return RegionTable.of(region, csrfToken); }
	/**
	 * Alias for {@link JobLogRegion#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see JobLogRegion#create(String)
	 */
	public static JobLogRegion jobLogRegion(String id) { return JobLogRegion.create(id); }
	/**
	 * Alias for {@link JobLogRegion.Submit#create(String,String,String)}.
	 *
	 * @param endpoint The endpoint URL.
	 * @param action The action.
	 * @param keyUrl The key URL.
	 * @return The result of the canonical factory.
	 * @see JobLogRegion.Submit#create(String,String,String)
	 */
	public static JobLogRegion.Submit jobLogSubmit(String endpoint, String action, String keyUrl) { return JobLogRegion.Submit.create(endpoint, action, keyUrl); }
	/**
	 * Alias for {@link JobLogRegion.Field#of(String)}.
	 *
	 * @param name The name.
	 * @return The result of the canonical factory.
	 * @see JobLogRegion.Field#of(String)
	 */
	public static JobLogRegion.Field jobLogField(String name) { return JobLogRegion.Field.of(name); }
	/**
	 * Alias for {@link JobLogRegion.Detail#of(String,RegionDef.Field...)}.
	 *
	 * @param renderer The renderer id.
	 * @param fields The fields.
	 * @return The result of the canonical factory.
	 * @see JobLogRegion.Detail#of(String,RegionDef.Field...)
	 */
	public static JobLogRegion.Detail jobLogDetail(String renderer, RegionDef.Field... fields) { return JobLogRegion.Detail.of(renderer, fields); }

	// ---- Calendar ----
	/**
	 * Alias for {@link CalendarEmitter#of(CalendarDef)}.
	 *
	 * @param def The calendar definition.
	 * @return The result of the canonical factory.
	 * @see CalendarEmitter#of(CalendarDef)
	 */
	public static Div calendarEmitter(CalendarDef def) { return CalendarEmitter.of(def); }
	/**
	 * Alias for {@link CalendarEmitter#of(CalendarDef,Clock)}.
	 *
	 * @param def The calendar definition.
	 * @param clock The clock supplying the current time.
	 * @return The result of the canonical factory.
	 * @see CalendarEmitter#of(CalendarDef,Clock)
	 */
	public static Div calendarEmitter(CalendarDef def, Clock clock) { return CalendarEmitter.of(def, clock); }
	/**
	 * Alias for {@link CalendarEmitter#of(RestRequest,CalendarDef)}.
	 *
	 * @param req The current request.
	 * @param def The calendar definition.
	 * @return The result of the canonical factory.
	 * @see CalendarEmitter#of(RestRequest,CalendarDef)
	 */
	public static Div calendarEmitter(RestRequest req, CalendarDef def) { return CalendarEmitter.of(req, def); }
	/**
	 * Alias for {@link CalendarEmitter#of(RestRequest,CalendarDef,Clock)}.
	 *
	 * @param req The current request.
	 * @param def The calendar definition.
	 * @param clock The clock supplying the current time.
	 * @return The result of the canonical factory.
	 * @see CalendarEmitter#of(RestRequest,CalendarDef,Clock)
	 */
	public static Div calendarEmitter(RestRequest req, CalendarDef def, Clock clock) { return CalendarEmitter.of(req, def, clock); }
	/**
	 * Alias for {@link CalendarEmitter#of(CalendarDef,Clock,Locale)}.
	 *
	 * @param def The calendar definition.
	 * @param clock The clock supplying the current time.
	 * @param locale The locale.
	 * @return The result of the canonical factory.
	 * @see CalendarEmitter#of(CalendarDef,Clock,Locale)
	 */
	public static Div calendarEmitter(CalendarDef def, Clock clock, Locale locale) { return CalendarEmitter.of(def, clock, locale); }
	/**
	 * Alias for {@link CalendarLayout#of(CalendarDef,int,int)}.
	 *
	 * @param def The calendar definition.
	 * @param year The year.
	 * @param month The 1-based month.
	 * @return The result of the canonical factory.
	 * @see CalendarLayout#of(CalendarDef,int,int)
	 */
	public static CalendarLayout.MonthLayout monthLayout(CalendarDef def, int year, int month) { return CalendarLayout.of(def, year, month); }
	/**
	 * Alias for {@link CalendarDef#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see CalendarDef#create()
	 */
	public static CalendarDef calendarDef() { return CalendarDef.create(); }
	/**
	 * Alias for {@link CalendarEvent#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see CalendarEvent#create()
	 */
	public static CalendarEvent calendarEvent() { return CalendarEvent.create(); }

	// ---- Form ----
	/**
	 * Alias for {@link FormDef.Input#of(String,String,String)}.
	 *
	 * @param name The input name.
	 * @param label The visible label.
	 * @param type The input type.
	 * @return The result of the canonical factory.
	 * @see FormDef.Input#of(String,String,String)
	 */
	public static FormDef.Input formInput(String name, String label, String type) { return FormDef.Input.of(name, label, type); }
	/**
	 * Alias for {@link FormDef#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see FormDef#create()
	 */
	public static FormDef formDef() { return FormDef.create(); }
	/**
	 * Alias for {@link FormDef.Section#of(String,String)}.
	 *
	 * @param id The stable id.
	 * @param label The visible label.
	 * @return The result of the canonical factory.
	 * @see FormDef.Section#of(String,String)
	 */
	public static FormDef.Section formSection(String id, String label) { return FormDef.Section.of(id, label); }
	/**
	 * Alias for {@link FormDef.Input.Option#of(String,String)}.
	 *
	 * @param value The submit value.
	 * @param label The visible option text.
	 * @return The result of the canonical factory.
	 * @see FormDef.Input.Option#of(String,String)
	 */
	public static FormDef.Input.Option formOption(String value, String label) { return FormDef.Input.Option.of(value, label); }
	/**
	 * Alias for {@link FormDef#ofTemplate(String)}.
	 *
	 * @param template The template reference.
	 * @return The result of the canonical factory.
	 * @see FormDef#ofTemplate(String)
	 */
	public static FormDef formDefTemplate(String template) { return FormDef.ofTemplate(template); }

	// ---- Modal ----
	/**
	 * Alias for {@link ModalDef#create(String)}.
	 *
	 * @param title The modal title.
	 * @return The result of the canonical factory.
	 * @see ModalDef#create(String)
	 */
	public static ModalDef modalDef(String title) { return ModalDef.create(title); }
	/**
	 * Alias for {@link ModalDef.Step#of(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see ModalDef.Step#of(String)
	 */
	public static ModalDef.Step modalStep(String id) { return ModalDef.Step.of(id); }
	/**
	 * Alias for {@link ModalDef.Field#of(String,String)}.
	 *
	 * @param label The visible label.
	 * @param value The value.
	 * @return The result of the canonical factory.
	 * @see ModalDef.Field#of(String,String)
	 */
	public static ModalDef.Field modalField(String label, String value) { return ModalDef.Field.of(label, value); }
	/**
	 * Alias for {@link ModalDef.ChildAction#of(String,String)}.
	 *
	 * @param id The stable id.
	 * @param label The visible label.
	 * @return The result of the canonical factory.
	 * @see ModalDef.ChildAction#of(String,String)
	 */
	public static ModalDef.ChildAction modalChildAction(String id, String label) { return ModalDef.ChildAction.of(id, label); }

	// ---- Timeline ----
	/**
	 * Alias for {@link TimelineDef#of(String)}.
	 *
	 * @param endpoint The endpoint URL.
	 * @return The result of the canonical factory.
	 * @see TimelineDef#of(String)
	 */
	public static TimelineDef timelineDef(String endpoint) { return TimelineDef.of(endpoint); }
	/**
	 * Alias for {@link TimelineEntry#of(String,String,String,String)}.
	 *
	 * @param id The stable id.
	 * @param at The timestamp text.
	 * @param kind The entry kind.
	 * @param title The entry title.
	 * @return The result of the canonical factory.
	 * @see TimelineEntry#of(String,String,String,String)
	 */
	public static TimelineEntry timelineEntry(String id, String at, String kind, String title) { return TimelineEntry.of(id, at, kind, title); }
	/**
	 * Alias for {@link TimelineEntries#of(List)}.
	 *
	 * @param source The source rows.
	 * @return The result of the canonical factory.
	 * @see TimelineEntries#of(List)
	 */
	public static <T> TimelineEntries<T> timelineEntries(List<T> source) { return TimelineEntries.of(source); }
	/**
	 * Alias for {@link TimelinePage#of(List,boolean,Integer)}.
	 *
	 * @param entries The entries.
	 * @param hasMore Whether more entries are available.
	 * @param total The total entry count, or <jk>null</jk>.
	 * @return The result of the canonical factory.
	 * @see TimelinePage#of(List,boolean,Integer)
	 */
	public static TimelinePage timelinePage(List<TimelineEntry> entries, boolean hasMore, Integer total) { return TimelinePage.of(entries, hasMore, total); }
	/**
	 * Alias for {@link TimelineEntry.EntryAction#of(String,String,String,String)}.
	 *
	 * @param id The stable id.
	 * @param label The visible label.
	 * @param endpoint The endpoint URL.
	 * @param method The HTTP method.
	 * @return The result of the canonical factory.
	 * @see TimelineEntry.EntryAction#of(String,String,String,String)
	 */
	public static TimelineEntry.EntryAction timelineEntryAction(String id, String label, String endpoint, String method) { return TimelineEntry.EntryAction.of(id, label, endpoint, method); }
	/**
	 * Alias for {@link TimelineEntry.Source#of(String,String)}.
	 *
	 * @param label The visible label.
	 * @param href The link target.
	 * @return The result of the canonical factory.
	 * @see TimelineEntry.Source#of(String,String)
	 */
	public static TimelineEntry.Source timelineSource(String label, String href) { return TimelineEntry.Source.of(label, href); }

	// ---- Terminal view ----
	/**
	 * Alias for {@link TerminalViewDef#create(String)}.
	 *
	 * @param id The stable id.
	 * @return The result of the canonical factory.
	 * @see TerminalViewDef#create(String)
	 */
	public static TerminalViewDef terminalViewDef(String id) { return TerminalViewDef.create(id); }
	/**
	 * Alias for {@link TerminalViewPage#of(List,String,boolean,boolean)}.
	 *
	 * @param events The events.
	 * @param next The continuation cursor, or <jk>null</jk>.
	 * @param more Whether more events are available.
	 * @param terminal Whether the view has ended.
	 * @return The result of the canonical factory.
	 * @see TerminalViewPage#of(List,String,boolean,boolean)
	 */
	public static TerminalViewPage terminalViewPage(List<TerminalEvent> events, String next, boolean more, boolean terminal) { return TerminalViewPage.of(events, next, more, terminal); }
	/**
	 * Alias for {@link TerminalViewLog#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see TerminalViewLog#create()
	 */
	public static TerminalViewLog terminalViewLog() { return TerminalViewLog.create(); }
	/**
	 * Alias for {@link TerminalViewLog#create(int)}.
	 *
	 * @param maxEvents The event cap.
	 * @return The result of the canonical factory.
	 * @see TerminalViewLog#create(int)
	 */
	public static TerminalViewLog terminalViewLog(int maxEvents) { return TerminalViewLog.create(maxEvents); }
	/**
	 * Alias for {@link FileTerminalViewSource#create(Path)}.
	 *
	 * @param file The file path.
	 * @return The result of the canonical factory.
	 * @see FileTerminalViewSource#create(Path)
	 */
	public static FileTerminalViewSource.Builder fileTerminalViewSource(Path file) { return FileTerminalViewSource.create(file); }
	/**
	 * Alias for {@link FileLineIndex#of(Path)}.
	 *
	 * @param file The file path.
	 * @return The result of the canonical factory.
	 * @see FileLineIndex#of(Path)
	 */
	public static FileLineIndex fileLineIndex(Path file) { return FileLineIndex.of(file); }
	/**
	 * Alias for {@link FileLineIndex#create(Path)}.
	 *
	 * @param file The file path.
	 * @return The result of the canonical factory.
	 * @see FileLineIndex#create(Path)
	 */
	public static FileLineIndex.Builder fileLineIndexBuilder(Path file) { return FileLineIndex.create(file); }

	// ---- Runtime ----
	/**
	 * Alias for {@link ChangeLog#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see ChangeLog#create()
	 */
	public static ChangeLog.Builder changeLog() { return ChangeLog.create(); }
	/**
	 * Alias for {@link BulkResult#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see BulkResult#create()
	 */
	public static BulkResult.Builder bulkResult() { return BulkResult.create(); }
	/**
	 * Alias for {@link CachedRows#of(BeanQuerySession,TableSpec)}.
	 *
	 * @param session The query session.
	 * @param spec The table spec.
	 * @return The result of the canonical factory.
	 * @see CachedRows#of(BeanQuerySession,TableSpec)
	 */
	public static CachedRows cachedRows(BeanQuerySession<?> session, TableSpec spec) { return CachedRows.of(session, spec); }
	/**
	 * Alias for {@link IdempotencyKey#of(String,String,String)}.
	 *
	 * @param value The value.
	 * @param action The action.
	 * @param targetId The target id.
	 * @return The result of the canonical factory.
	 * @see IdempotencyKey#of(String,String,String)
	 */
	public static IdempotencyKey idempotencyKey(String value, String action, String targetId) { return IdempotencyKey.of(value, action, targetId); }
	/**
	 * Alias for {@link JobKeyLedger#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see JobKeyLedger#create()
	 */
	public static JobKeyLedger jobKeyLedger() { return JobKeyLedger.create(); }
	/**
	 * Alias for {@link AsyncJobRef#of(AsyncJob)}.
	 *
	 * @param job The async job.
	 * @return The result of the canonical factory.
	 * @see AsyncJobRef#of(AsyncJob)
	 */
	public static AsyncJobRef asyncJobRef(AsyncJob job) { return AsyncJobRef.of(job); }
	/**
	 * Alias for {@link AsyncJobRef#of(String,String,String)}.
	 *
	 * @param jobId The job id.
	 * @param streamUrl The stream URL.
	 * @param cancelUrl The cancel URL.
	 * @return The result of the canonical factory.
	 * @see AsyncJobRef#of(String,String,String)
	 */
	public static AsyncJobRef asyncJobRef(String jobId, String streamUrl, String cancelUrl) { return AsyncJobRef.of(jobId, streamUrl, cancelUrl); }
	/**
	 * Alias for {@link TableExport#of(BeanQuerySession,TableSpec)}.
	 *
	 * @param session The query session.
	 * @param spec The table spec.
	 * @return The result of the canonical factory.
	 * @see TableExport#of(BeanQuerySession,TableSpec)
	 */
	public static TableExport tableExport(BeanQuerySession<?> session, TableSpec spec) { return TableExport.of(session, spec); }
	/**
	 * Alias for {@link ExportWriters#of(ExportFileFormat,OutputStream,List)}.
	 *
	 * @param format The export file format.
	 * @param out The output stream.
	 * @param guard The guard flags.
	 * @return The result of the canonical factory.
	 * @see ExportWriters#of(ExportFileFormat,OutputStream,List)
	 */
	public static ExportRowWriter exportRowWriter(ExportFileFormat format, OutputStream out, List<Boolean> guard) { return ExportWriters.of(format, out, guard); }
	/**
	 * Alias for {@link ExportArtifact#of(String,String,String,long,Instant,ExportArtifact.IOSupplier)}.
	 *
	 * @param jobId The job id.
	 * @param filename The file name.
	 * @param contentType The content type.
	 * @param bytes The size in bytes.
	 * @param expiresAt The expiry instant.
	 * @param opener Supplies a fresh stream of the artifact bytes.
	 * @return The result of the canonical factory.
	 * @see ExportArtifact#of(String,String,String,long,Instant,ExportArtifact.IOSupplier)
	 */
	public static ExportArtifact exportArtifact(String jobId, String filename, String contentType, long bytes, Instant expiresAt, ExportArtifact.IOSupplier<InputStream> opener) { return ExportArtifact.of(jobId, filename, contentType, bytes, expiresAt, opener); }
	/**
	 * Alias for {@link ExportJobRef#of(AsyncJob,long)}.
	 *
	 * @param job The async job.
	 * @param rowsExpected The expected row count.
	 * @return The result of the canonical factory.
	 * @see ExportJobRef#of(AsyncJob,long)
	 */
	public static ExportJobRef exportJobRef(AsyncJob job, long rowsExpected) { return ExportJobRef.of(job, rowsExpected); }
	/**
	 * Alias for {@link ExportJobRef#of(String,String,String,long)}.
	 *
	 * @param jobId The job id.
	 * @param streamUrl The stream URL.
	 * @param cancelUrl The cancel URL.
	 * @param rowsExpected The expected row count.
	 * @return The result of the canonical factory.
	 * @see ExportJobRef#of(String,String,String,long)
	 */
	public static ExportJobRef exportJobRef(String jobId, String streamUrl, String cancelUrl, long rowsExpected) { return ExportJobRef.of(jobId, streamUrl, cancelUrl, rowsExpected); }
	/**
	 * Alias for {@link TempFileExportArtifactStore#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see TempFileExportArtifactStore#create()
	 */
	public static TempFileExportArtifactStore.Builder tempFileExportArtifactStore() { return TempFileExportArtifactStore.create(); }

	// ---- Bus ----
	/**
	 * Alias for {@link ServerBus#create(BusPolicy)}.
	 *
	 * @param policy The bus policy.
	 * @return The result of the canonical factory.
	 * @see ServerBus#create(BusPolicy)
	 */
	public static ServerBus serverBus(BusPolicy policy) { return ServerBus.create(policy); }
	/**
	 * Alias for {@link BusPolicy#create()}.
	 *
	 * @return The result of the canonical factory.
	 * @see BusPolicy#create()
	 */
	public static BusPolicy.Builder busPolicy() { return BusPolicy.create(); }
	/**
	 * Alias for {@link RowFrames#create(ServerBus,String)}.
	 *
	 * @param bus The bus.
	 * @param topic The downstream topic.
	 * @return The result of the canonical factory.
	 * @see RowFrames#create(ServerBus,String)
	 */
	public static RowFrames rowFrames(ServerBus bus, String topic) { return RowFrames.create(bus, topic); }
}
