package com.example.tasks.category.api;

import com.example.tasks.category.Category;
import io.swagger.v3.oas.annotations.media.Schema;

public record CategoryResponse(
        @Schema(example = "1") long id, @Schema(example = "Work") String name) {

    static CategoryResponse from(Category category) {
        return new CategoryResponse(category.id(), category.name());
    }
}
