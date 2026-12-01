package com.aiplatform.sources;

/** Lifecycle of a sync run. Values match the CHECK list of {@code sync_runs.status}. */
public enum SyncStatus {
	QUEUED, RUNNING, SUCCEEDED, PARTIALLY_SUCCEEDED, FAILED, CANCELLED;

	public String db() {
		return name().toLowerCase();
	}

	public static SyncStatus fromDb(String value) {
		return valueOf(value.toUpperCase());
	}

	public boolean isFinished() {
		return this != QUEUED && this != RUNNING;
	}
}
