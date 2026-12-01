package com.example.tasks.task.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

// Read-only mapping used only to join the owner name; writes go through the user package
@Entity
@Immutable
@Table(name = "app_user")
class OwnerRef {

    @Id
    private String id;

    @Column(name = "display_name")
    private String displayName;

    protected OwnerRef() {}
}
