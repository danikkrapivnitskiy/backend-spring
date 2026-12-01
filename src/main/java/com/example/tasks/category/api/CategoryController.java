package com.example.tasks.category.api;

import com.example.tasks.category.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/categories")
@Tag(name = "Categories")
public class CategoryController {

    private final CategoryService categories;

    CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    @Operation(
            summary = "List categories",
            description = "Read-only; ids are used as `categoryId` of a task.")
    List<CategoryResponse> list() {
        return categories.list().stream().map(CategoryResponse::from).toList();
    }
}
