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
package org.apache.juneau.rest.server.guard;

import org.apache.juneau.rest.server.*;

/**
 * Marker for classes whose REST operations are management operations.
 *
 * <p>
 * Every operation declared by an implementing class is checked by a {@link ManagementGuard} before any guards
 * registered by the application.  The check follows the {@link ManagementLevel} configured with
 * {@link Rest#management() @Rest(management)}, which is {@link ManagementLevel#DENY} by default.
 * When {@code @Rest(management)} is not set, each class uses its own default level: {@link ManagementLevel#DENY}, or
 * {@link ManagementLevel#DELEGATE} for classes that implement {@link ReadOnlyManagementEndpoint}.
 *
 * <p>
 * Applications may implement this interface on their own resource or mixin classes to place their operations under the
 * same setting.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link ManagementLevel}
 * 	<li class='jc'>{@link ManagementGuard}
 * </ul>
 */
public interface ManagementEndpoint {}
