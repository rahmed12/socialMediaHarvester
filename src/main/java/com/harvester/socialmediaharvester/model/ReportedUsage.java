package com.harvester.socialmediaharvester.model;

/**
 * The share of a Platform's Rate Limit the Platform itself reports as used, in percent, after a call: Meta's
 * {@code X-App-Usage} header over the app's rolling hour. A share may pass 100.
 *
 * @param callCount the share of calls
 * @param totalTime the share of response time, the one that runs out first for Business Discovery (#17)
 * @param totalCpuTime the share of CPU time
 */
public record ReportedUsage(int callCount, int totalTime, int totalCpuTime) {

	/** The share closest to the limit, which decides whether calls pause. */
	public int highest() {
		return Math.max(callCount, Math.max(totalTime, totalCpuTime));
	}
}
