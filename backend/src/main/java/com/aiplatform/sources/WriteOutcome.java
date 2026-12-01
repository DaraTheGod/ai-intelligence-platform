package com.aiplatform.sources;

/** What a single write did. Used for the inserted/updated/unchanged counts of a sync run. */
public enum WriteOutcome {
	/** New row created. */
	INSERTED,
	/** Existing row changed. */
	UPDATED,
	/** Same content as before: nothing rewritten (this is what makes repeated syncs idempotent). */
	UNCHANGED,
	/** A previously stated value disappeared from the source; the old claim was closed. */
	REMOVED,
	/** Nothing to do (e.g. no value now and none before). */
	NONE
}
