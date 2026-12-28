<#--
  Licensed to the Apache Software Foundation (ASF) under one or more
  contributor license agreements.  See the NOTICE file distributed with
  this work for additional information regarding copyright ownership.
  The ASF licenses this file to You under the Apache License, Version 2.0
  (the "License"); you may not use this file except in compliance with
  the License.  You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
  See the License for the specific language governing permissions and
  limitations under the License.
--><@page tab="store" toolkit="views,datatables-buttons,datatables-export" init=["/console/dev/cards/petstore-cards.js"]>
<@card type="html" id="welcome" title="Welcome to the petstore">
<div class="jc-prose"><p>Browse pets and deals, and review what changed. Every page here is built from the same
Juneau console pieces your own app can use.</p>
<p data-slot="welcome-note">Signed in as a guest.</p></div>
</@card>
<#-- Money is a decimal number on the wire ("12.0", not "12"), as the builder twin writes it. -->
<#function money x><#local s = x?c><#return s?contains('.')?then(s, s + '.0')></#function>
<@card type="stat" id="revenue-stat" title="Revenue, last 7 days">
{ value: ${money(qsRevenueThisWeek)}, prior: ${money(qsRevenueLastWeek)}, series: [ <#list qsRevenueTrend as v>${money(v)}<#sep>, </#list> ] }
</@card>
<@card type="switcher" id="store-sw" style="slider">
{ initialView: 'recent',
  views: [
    { id: 'recent', label: 'Recent deals', card: { type: 'datatables', id: 'stats',
        rowType: 'Deal',
        dataMode: 'client',
        dataUrl: '/console/store/recent-deals',
        columnConfig: true,
        ribbon: [
          { type: 'search', id: 'search', group: 'search' },
          { type: 'export', id: 'export-buttons', group: 'export', mode: 'buttons', buttons: [ 'export-copy', 'csv' ], optional: [ 'excel', 'pdf' ] },
          { type: 'linkButton', id: 'link', group: 'export' },
          { type: 'collapseAll', id: 'collapse', group: 'viewing' },
          { type: 'columnSettings', id: 'columns', group: 'viewing' },
          { type: 'resetDefaults', id: 'reset', group: 'viewing' },
          { type: 'refresh', id: 'refresh', group: 'page' }
        ],
        columns: [
          { key: 'name', label: 'Deal', href: '/console/deals/{id}/summary' },
          { key: 'stage', label: 'Stage', render: { id: 'pill', meta: { tones: { LEAD: 'neutral', QUALIFIED: 'info', PROPOSAL: 'info', NEGOTIATION: 'warning', WON: 'success', LOST: 'error' } } } },
          { key: 'amount', label: 'Amount (USD)', render: { id: 'decimal', meta: { places: 2 } } },
          { key: 'createdAt', label: 'Created', render: { id: 'date' } }
        ],
        quickStats: { id: 'store', items: [
          { id: 'available', label: 'Available', value: ${qsAvailable?c} },
          { id: 'pending', label: 'Pending', value: ${qsPending?c} },
          { id: 'sold', label: 'Sold', value: ${qsSold?c} },
          { id: 'pipeline', type: 'segmented', label: 'Open pipeline', segments: [
            { label: 'Lead', count: ${qsLead?c} },
            { label: 'Qualified', count: ${qsQualified?c}, tone: 'info' },
            { label: 'Proposal', count: ${qsProposal?c}, tone: 'info' },
            { label: 'Negotiation', count: ${qsNegotiation?c}, tone: 'warning' } ] },
<#if qsPetTotal gt 0>
          { id: 'inventory', type: 'meter', label: 'Inventory', value: ${qsAvailable?c}, max: ${qsPetTotal?c}, text: '${qsAvailable?c} of ${qsPetTotal?c}' }
<#else>
          { id: 'inventory', label: 'Inventory', value: '0 of 0' }
</#if>
          , { id: 'created-trend', type: 'trend', label: 'Created, last ${qsTrendDays?c} days', value: ${qsCreatedRecently?c},
              series: [ <#list qsCreatedTrend as v>${v?c}<#sep>, </#list> ] }
        ] } } },
    { id: 'revenue', label: 'Revenue', initialSection: 'chart', sections: [
        { id: 'chart', label: 'Chart', card: { type: 'chart', id: 'revenue-chart', src: '/console/store/stats/revenue',
            kind: 'line', x: { field: 'day', label: 'Day' }, series: [ { field: 'revenue', label: 'Revenue' } ],
            a11y: { summary: 'Line chart of won deal amounts per day', table: true } } },
        { id: 'species', label: 'By species', card: { type: 'chart', id: 'won-map', src: '/console/store/stats/won-species', dataTab: true,
            a11y: { summary: 'Treemap of won line totals by species', table: true },
            helper: { kind: 'treemap', groupBy: ['species'], size: 'total', label: 'species' } } },
        { id: 'data', label: 'Data', card: { type: 'datatables', id: 'revenue-data', dataMode: 'client', dataUrl: '/console/store/stats/revenue',
            columns: [ { key: 'day', label: 'Day' }, { key: 'revenue', label: 'Revenue' }, { key: 'trend', label: '7-day trend', render: { id: 'spark' } } ] } } ] },
    { id: 'deals', label: 'Deals', initialSection: 'chart', sections: [
        { id: 'chart', label: 'Chart', card: { type: 'chart', id: 'deals-trend', src: '/console/store/stats/daily',
            kind: 'line', x: { field: 'day', label: 'Day' },
            series: [ { field: 'created', label: 'Created' }, { field: 'won', label: 'Won', tone: 'ok' } ],
            a11y: { summary: 'Line chart of deals created and won per day', table: true } } },
        { id: 'data', label: 'Data', card: { type: 'datatables', id: 'deals-data', dataMode: 'client', dataUrl: '/console/store/stats/daily',
            columns: [ { key: 'day', label: 'Day' }, { key: 'created', label: 'Created' }, { key: 'won', label: 'Won' } ] } } ] },
    { id: 'pipeline', label: 'Pipeline', card: { type: 'chart', id: 'by-stage', src: '/console/store/stats/pipeline', dataTab: true,
        kind: 'bar', x: { field: 'stage' }, series: [ { field: 'count', label: 'Deals' } ],
        a11y: { summary: 'Bar chart of open deals by stage', table: true } } },
    { id: 'pets', label: 'Pets', initialSection: 'species', sections: [
        { id: 'species', label: 'Species', card: { type: 'chart', id: 'by-species', src: '/console/store/stats/species', dataTab: true,
            kind: 'donut', label: 'species', value: 'count', center: 'total',
            a11y: { summary: 'Donut chart of pets by species', table: true } } },
        { id: 'status', label: 'Status', card: { type: 'chart', id: 'by-status', src: '/console/store/stats/status', dataTab: true,
            kind: 'bar', x: { field: 'status' }, series: [ { field: 'count', label: 'Pets' } ],
            a11y: { summary: 'Bar chart of pets by status', table: true } } },
        { id: 'treemap', label: 'Treemap', card: { type: 'chart', id: 'pets-map', src: '/console/store/stats/pets', dataTab: true,
            publishes: 'pets-map.click', on: { click: 'pets-map.click' },
            a11y: { summary: 'Treemap of pets grouped by species and status', table: true },
            helper: { kind: 'treemap', groupBy: ['species', 'status'], label: 'name',
              color: { field: 'status', legend: [
                { value: 'AVAILABLE', label: 'Available', tone: 'ok' },
                { value: 'PENDING', label: 'Pending', tone: 'warning' },
                { value: 'SOLD', label: 'Sold' } ] },
              tileFields: ['id', 'name', 'species', 'status'] },
            onClick: { action: { id: 'edit', label: 'Edit', form: '/console/pets/form?id={id}', present: 'dialog',
              endpoint: '/console/pets/{id}', method: 'PUT', onSuccess: 'redraw' } } } } ] },
    { id: 'hours', label: 'Store hours', card: { type: 'html', id: 'hours', title: 'Store hours', src: '/console/store/fragments/hours' } } ] }
</@card>
</@page>
