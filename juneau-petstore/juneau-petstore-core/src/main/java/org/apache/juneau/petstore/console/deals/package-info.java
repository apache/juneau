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
 * The Deals console page and its JSON endpoints.
 *
 * <h2 class='topic'>Overview</h2>
 * <p>
 * {@link org.apache.juneau.petstore.console.deals.DealsRest} serves the server-mode deals table with its filter
 * presets, footer totals and export, the live-row frames a write publishes, the new-deal dialog, the stage, owner and
 * bulk writes, and the lines and activity feeds behind the deal row detail and the deal page.
 * {@link org.apache.juneau.petstore.console.deals.DealView} is the row, with the account and contact names and the
 * per-row edit and stage flags.
 */
package org.apache.juneau.petstore.console.deals;
