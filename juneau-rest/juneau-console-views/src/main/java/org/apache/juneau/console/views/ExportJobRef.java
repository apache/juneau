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

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.commons.bean.*;

/**
 * The 202 body for an export that runs as a background job: the {@link AsyncJobRef} pointers plus the number of rows
 * the export is expected to write.
 *
 * <p>
 * The stream and cancel URLs are the same capability URLs {@link AsyncJobRef} carries, so the browser follows an export
 * with the same job helper it uses for any other background job.
 */
@BeanType(properties="jobId,streamUrl,cancelUrl,rowsExpected")
@SuppressWarnings({
	"java:S1845" // Public-field bean idiom shared with AsyncJobRef.
})
public class ExportJobRef extends AsyncJobRef {

	/** The number of rows the export is expected to write. */
	public long rowsExpected;

	/**
	 * Builds a reference to the given job using {@code servlet:}-relative URLs.
	 *
	 * @param job The started job.  Must not be <jk>null</jk>.
	 * @param rowsExpected The number of rows the export will write.
	 * @return A new reference.
	 */
	public static ExportJobRef of(AsyncJob job, long rowsExpected) {
		reqnn("job", job);
		var base = AsyncJobRef.of(job);
		return of(base.jobId, base.streamUrl, base.cancelUrl, rowsExpected);
	}

	/**
	 * Builds a reference carrying explicit URLs.
	 *
	 * @param jobId The job's capability id.
	 * @param streamUrl The SSE stream URL.
	 * @param cancelUrl The cancel URL.
	 * @param rowsExpected The number of rows the export will write.
	 * @return A new reference.
	 */
	public static ExportJobRef of(String jobId, String streamUrl, String cancelUrl, long rowsExpected) {
		var r = new ExportJobRef();
		r.jobId = jobId;
		r.streamUrl = streamUrl;
		r.cancelUrl = cancelUrl;
		r.rowsExpected = rowsExpected;
		return r;
	}
}
