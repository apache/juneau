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
--><@console brand="Juneau Petstore" icon="symbol:paw_print" title=(pageTitle!"") theme=(petstoreTheme!"open") schemeToggle=true themeSelector=true favicon="symbol:paw_print">
<@search endpoint="/console/search"/>
<#-- P4 pages pass the viewer's roles for the row-action visibleWhen rules; other pages have no roles. -->
<#if roles??><@facts>{ viewer: { roles: [ <#list roles as r>'${r}'<#sep>, </#list> ] } }</@facts></#if>
<@scripts phase="after-toolkit"><script src="${assetUrl('/console/petstore.js')}"></script></@scripts>
<#if petstoreCustomTheme!false>
<#-- Nameless: inherits the page theme (light-brown for the custom choice) and layers the tokens on top. -->
<@theme>
<@token name="--jc-pill-red-bg" value="#fdeceb"/>
<@token name="--jc-tab-bar-bg" alias="var(--jc-card-bg)"/>
<@token name="--jc-link" value="#d9a65c" scheme="dark"/>
</@theme>
</#if>
<@navigation>
<@node id="store" label="Store" href="/console/store"/>
<@node id="pets" label="Pets" href="/console/pets">
<@node id="sold" label="Sold" href="/console/pets/sold"/>
<@node id="changes" label="Pending changes" href="/console/pets/changes"/>
</@node>
<@node id="deals" label=(petstoreLabel??)?then(petstoreLabel("petstore.deals.nav"), "Deals") href="/console/deals"/>
<@node id="accounts" label=(petstoreLabel??)?then(petstoreLabel("petstore.accounts.nav"), "Accounts") href="/console/accounts"/>
<@node id="contacts" label=(petstoreLabel??)?then(petstoreLabel("petstore.contacts.nav"), "Contacts") href="/console/contacts"/>
<@node id="activities" label=(petstoreLabel??)?then(petstoreLabel("petstore.activities.nav"), "Activities") href="/console/activities"/>
<@node id="ops" label="Operations" href="/console/ops/jobs">
<@node id="jobs" label="Jobs" href="/console/ops/jobs"/>
<@node id="audit" label="Audit" href="/console/ops/audit"/>
</@node>
<@node id="dev" label="Developer" href="/console/dev/cards">
<@node id="cards" label="Custom cards" href="/console/dev/cards"/>
<@node id="themes" label="Themes" href="/console/dev/themes"/>
<@node id="flavors" label="Rendering flavors" href="/console/dev/flavors/html">
<@node id="html" label="Html" href="/console/dev/flavors/html"/>
<@node id="freemarker" label="Freemarker" href="/console/dev/flavors/freemarker"/>
<@node id="mustache" label="Mustache" href="/console/dev/flavors/mustache"/>
<@node id="react" label="React" href="/console/dev/flavors/react"/>
</@node>
<@node id="secure" label="Secure" href="/console/dev/secure"/>
</@node>
<@node id="about" label="About" href="/console/about"/>
</@navigation>
<#-- Unscoped on purpose: a nav scope would hide the badge on every page but /console/pets. -->
<#-- The pets table lives on another page; the client skips a card that is not mounted. -->
<@badge id="pending" src="/console/pets/changes/pending" href="/console/pets/changes" refreshMs=60000 placement="header" refreshesAllowMissing="pets"/>
<@main/>
<@footer text="Apache Juneau petstore sample"/>
</@console>
