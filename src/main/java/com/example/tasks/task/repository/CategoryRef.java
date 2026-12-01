package com.example.tasks.task.repository;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

// Read-only mapping used only to join the category name
@Entity
@Immutable
@Table(name = "category")
class CategoryRef {

    @Id
    private Long id;

    private String name;

    protected CategoryRef() {}
}
