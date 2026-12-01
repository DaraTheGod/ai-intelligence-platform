package com.aiplatform.sources;

/** Exceptions raised when starting or running sync jobs. The admin API (slice 10) maps them to HTTP codes. */
public final class SyncExceptions {

	private SyncExceptions() {
	}

	/** 404: no such source. */
	public static class UnknownSourceException extends RuntimeException {
		public UnknownSourceException(String sourceKey) {
			super("Unknown source: " + sourceKey);
		}
	}

	/** 404: the source has no job with this name. */
	public static class UnknownSyncJobException extends RuntimeException {
		public UnknownSyncJobException(String sourceKey, String jobType) {
			super("Source '" + sourceKey + "' has no sync job '" + jobType + "'");
		}
	}

	/** 409/403: syncing this source is not allowed (e.g. Artificial Analysis is link-only, P-3). */
	public static class SyncNotAllowedException extends RuntimeException {
		public SyncNotAllowedException(String sourceKey) {
			super("Syncing is not enabled for source '" + sourceKey + "'");
		}
	}

	/** 409: the same (source, job) is already queued or running. */
	public static class SyncAlreadyRunningException extends RuntimeException {
		public SyncAlreadyRunningException(String sourceKey, String jobType) {
			super("A '" + jobType + "' sync for '" + sourceKey + "' is already queued or running");
		}
	}

	/** Thrown inside a job when a deliberate precondition is not met; the run ends 'failed' with this message. */
	public static class SyncPreconditionException extends RuntimeException {
		public SyncPreconditionException(String message) {
			super(message);
		}
	}

	/** Thrown inside a job when the owner asked to cancel; the run ends as 'cancelled'. */
	public static class SyncCancelledException extends RuntimeException {
		public SyncCancelledException() {
			super("Cancelled by request");
		}
	}
}
