package com.example.tasks.category.repository;

import com.example.tasks.category.Category;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class CategoryRepository {

    private final JdbcClient jdbc;

    CategoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Category> findAll() {
        return jdbc.sql("SELECT id, name FROM category ORDER BY id").query(Category.class).list();
    }

    public boolean existsById(long id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM category WHERE id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }
}
