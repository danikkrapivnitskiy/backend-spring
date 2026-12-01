package com.example.tasks.task;

import java.util.List;
import java.util.function.Function;

/**
 * Page envelope shared by the facade (which builds it) and the API; lives outside both layers on
 * purpose.
 */
public record PageResponse<T>(
        List<T> items, int page, int size, long totalElements, int totalPages) {

    public <R> PageResponse<R> map(Function<? super T, ? extends R> mapper) {
        return new PageResponse<>(
                items.stream().<R>map(mapper).toList(), page, size, totalElements, totalPages);
    }
}
