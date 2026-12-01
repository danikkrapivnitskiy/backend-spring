package com.example.tasks.category.service;

import com.example.tasks.category.Category;
import com.example.tasks.category.repository.CategoryRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** Thin on purpose: categories are read-only reference data. */
@Service
public class CategoryService {

    private final CategoryRepository repository;

    CategoryService(CategoryRepository repository) {
        this.repository = repository;
    }

    public List<Category> list() {
        return repository.findAll();
    }

    public boolean exists(long id) {
        return repository.existsById(id);
    }
}
