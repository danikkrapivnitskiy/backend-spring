package com.example.tasks.task.repository;

import com.example.tasks.task.TaskStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// Package-private on purpose: nothing outside this package may ever hold an entity
@Entity
@Table(name = "task")
@EntityListeners(AuditingEntityListener.class)
class TaskEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private String ownerId;

    // Plain foreign-key columns, no associations: reads join explicitly, so nothing loads lazily
    @Column(name = "category_id")
    private Long categoryId;

    @Column(nullable = false)
    private String title;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TaskStatus status;

    @Column(name = "due_date")
    private Instant dueDate;

    @Version private long version;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TaskEntity() {}

    TaskEntity(
            String ownerId,
            Long categoryId,
            String title,
            String description,
            TaskStatus status,
            Instant dueDate) {
        this.ownerId = ownerId;
        this.categoryId = categoryId;
        this.title = title;
        this.description = description;
        this.status = status;
        this.dueDate = dueDate;
    }

    UUID getId() {
        return id;
    }

    long getVersion() {
        return version;
    }

    void setStatus(TaskStatus status) {
        this.status = status;
    }
}
