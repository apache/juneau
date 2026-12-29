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
--><#-- P4: one pet.  The page appends its own nodes under "pets" (spec 3.2): the pet (p<id>), and its tabs.
     Node ids must start with a letter, so the numeric ids are prefixed. -->
<@page tab=activeNav toolkit="views">
<@node under="pets" id="p${pet.id?c}" label=pet.name href="/console/pets/${pet.id?c}/summary">
<@node id="summary" label="Summary" href="/console/pets/${pet.id?c}/summary"/>
<@node id="photo" label="Photo" href="/console/pets/${pet.id?c}/photo"/>
<@node id="deals" label="Deals" href="/console/pets/${pet.id?c}/deals"><#if deal??>
<@node id="d${deal.id?c}" label=deal.name href="/console/pets/${pet.id?c}/deals/${deal.id?c}"/>
</#if></@node>
<@node id="history" label="History" href="/console/pets/${pet.id?c}/history"/>
</@node>
<#if tab == "summary">
<@card type="datatables" id="pet" title=pet.name>
{
  rowType: 'Pet',
  dataMode: 'client',
  dataUrl: '/console/pets/${pet.id?c}/row',
  columns: [
    { key: 'id', label: 'Id' },
    { key: 'name', label: 'Name', render: { id: 'edit', meta: { action: 'rename', column: 'name', input: 'text' } } },
    { key: 'species', label: 'Species', render: { id: 'pill', meta: { categorical: true, categories: { DOG: 1, CAT: 2, BIRD: 4, FISH: 6, SNAKE: 7, RABBIT: 9, MOUSE: 10 } } } },
    { key: 'status', label: 'Status', render: { id: 'pill', meta: { tones: { AVAILABLE: 'success', PENDING: 'warning', SOLD: 'neutral' } } } },
    { key: 'price', label: 'Price (USD)', render: { id: 'edit', meta: { action: 'reprice', column: 'price', input: 'number' } } },
    { key: 'stock', label: 'In stock' }
  ],
  rowActions: [
    <#-- The pencil edit cell commits these; present: 'inline' keeps them out of the row menu. -->
    { id: 'rename', label: 'Rename', endpoint: '/console/pets/{id}/stage', method: 'POST', confirm: false,
      present: 'inline',
      visibleWhen: [ { field: 'status', op: 'ne', value: 'SOLD' } ] },
    { id: 'reprice', label: 'Reprice', endpoint: '/console/pets/{id}/stage', method: 'POST', confirm: false,
      present: 'inline',
      visibleWhen: [ { field: 'status', op: 'ne', value: 'SOLD' } ] },
    { id: 'sell', label: 'Mark sold', endpoint: '/console/pets/{id}/sell', method: 'POST', onSuccess: 'redraw',
      confirm: "Mark '{name}' sold?", visibleWhen: [ { field: 'status', op: 'ne', value: 'SOLD' } ] }
  ],
  ribbon: [ { type: 'refresh', id: 'refresh' } ]
}
</@card>
<#elseif tab == "photo">
<@card type="html" id="photo" title="Photo">
<#include "fragments/pet-photo.ftlh">
</@card>
<#-- Server-side omission for non-admins; the client-side card visibleWhen rule is builder-only (CardSpec.visibleWhen). -->
<#if roles?seq_contains("admin")>
<@card type="html" id="photo-upload" title="Upload photo">
<form class="jc-form" data-petstore-upload="/petstore/pets/${pet.id?c}/photo"<#if apiCsrf??> data-petstore-csrf="${apiCsrf}"</#if>>
<input type="file" name="photo" accept="image/png,image/jpeg" aria-label="Photo file">
<button type="submit" class="jc-button">Upload</button>
</form>
</@card>
</#if>
<#elseif tab == "deals">
<@card type="datatables" id="pet-deals" title="Deals">
{
  rowType: 'Deal',
  dataMode: 'client',
  dataUrl: '/console/pets/${pet.id?c}/deals/rows',
  columns: [
    { key: 'name', label: 'Deal', href: '/console/pets/${pet.id?c}/deals/{id}' },
    { key: 'stage', label: 'Stage', render: { id: 'pill', meta: { tones: { LEAD: 'neutral', QUALIFIED: 'info', PROPOSAL: 'info', NEGOTIATION: 'warning', WON: 'success', LOST: 'error' } } } },
    { key: 'amount', label: 'Amount (USD)', render: { id: 'decimal', meta: { places: 2 } } },
    { key: 'owner', label: 'Owner' }
  ]
}
</@card>
<#if deal??>
<@card type="html" id="deal" title=deal.name>
<dl class="jc-details"><dt>Stage</dt><dd>${deal.stage}</dd><dt>Amount (USD)</dt><dd>${deal.amount?string("0.00")}</dd><dt>Owner</dt><dd>${deal.owner!""}</dd><dt>Pet</dt><dd>${pet.name}</dd></dl>
</@card>
</#if>
<#else>
<@card type="html" id="history" title="History">
<div class="juneau-view-timeline" data-juneau-timeline="{&quot;endpoint&quot;:&quot;/console/pets/${pet.id?c}/history/timeline&quot;,&quot;pageSize&quot;:25,&quot;filterChips&quot;:false,&quot;kinds&quot;:[{&quot;id&quot;:&quot;CREATE&quot;,&quot;icon&quot;:&quot;plus&quot;,&quot;tone&quot;:&quot;success&quot;,&quot;label&quot;:&quot;Created&quot;,&quot;compact&quot;:true},{&quot;id&quot;:&quot;UPDATE&quot;,&quot;icon&quot;:&quot;edit&quot;,&quot;tone&quot;:&quot;info&quot;,&quot;label&quot;:&quot;Updated&quot;,&quot;compact&quot;:true},{&quot;id&quot;:&quot;DELETE&quot;,&quot;icon&quot;:&quot;trash&quot;,&quot;tone&quot;:&quot;error&quot;,&quot;label&quot;:&quot;Deleted&quot;,&quot;compact&quot;:true}],&quot;emptyText&quot;:&quot;No history yet.&quot;}"></div>
</@card>
</#if>
</@page>
