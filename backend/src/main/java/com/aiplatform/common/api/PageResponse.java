package com.aiplatform.common.api;

import java.util.List;

/** A page of results: {@code items}, the 0-based {@code page}, its {@code size}, and the totals. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, long totalPages) {

	public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
		return new PageResponse<>(items, page, size, total, size == 0 ? 0 : (total + size - 1) / size);
	}

	/** Validates paging parameters (page ≥ 0, 1 ≤ size ≤ 100). */
	public static void check(int page, int size) {
		if (page < 0) {
			throw new ApiErrors.BadRequestException("page must be 0 or more");
		}
		if (size < 1 || size > 100) {
			throw new ApiErrors.BadRequestException("size must be between 1 and 100");
		}
	}
}
