package com.example.tasks.task.repository;

import com.example.tasks.task.PageResponse;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskListView;
import com.example.tasks.task.TaskStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * The only entry point to task persistence: takes and returns records, never entities or Spring
 * pages. Persistence mechanics only; business decisions belong to the service.
 */
@Component
public class TaskRepository {

    private final TaskJpaRepository jpa;

    TaskRepository(TaskJpaRepository jpa) {
        this.jpa = jpa;
    }

    public TaskDetailView create(NewTask cmd) {
        TaskEntity saved =
                jpa.saveAndFlush(
                        new TaskEntity(
                                cmd.ownerId(),
                                cmd.categoryId(),
                                cmd.title(),
                                cmd.description(),
                                cmd.status(),
                                cmd.dueDate()));
        // Just flushed in this transaction: absence would be a persistence-layer bug, not a domain
        // outcome
        return findDetail(saved.getId(), cmd.ownerId())
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Task " + saved.getId() + " vanished after insert"));
    }

    public Optional<TaskDetailView> findDetail(UUID id, String ownerId) {
        return jpa.findDetail(id, ownerId);
    }

    public PageResponse<TaskListView> findPage(TaskListQuery query) {
        Sort.Direction direction = query.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort.Order primary = new Sort.Order(direction, query.sortField().apiName());
        if (query.sortField() == TaskSortField.DUE_DATE) {
            // Nullable column: undated tasks go last in both directions. Not applied to createdAt
            // (NOT NULL):
            // "NULLS LAST" there would stop the (owner_id, created_at DESC, id DESC) index from
            // serving the order
            primary = primary.nullsLast();
        }
        // id as the final key keeps paging stable when the primary values tie
        Sort sort = Sort.by(primary, Sort.Order.desc("id"));
        Page<TaskListView> page =
                jpa.findPage(
                        query.ownerId(),
                        query.status(),
                        query.categoryId(),
                        PageRequest.of(query.page(), query.size(), sort));
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }

    /**
     * Applies the status change if the stored version still equals {@code expectedVersion};
     * otherwise (or on a flush-time race) an {@link OptimisticLockingFailureException} surfaces.
     *
     * @return the updated task, or empty if no task with this id belongs to {@code ownerId}
     */
    public Optional<TaskDetailView> updateStatus(
            UUID id, String ownerId, TaskStatus status, long expectedVersion) {
        Optional<TaskEntity> found = jpa.findByIdAndOwnerId(id, ownerId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        TaskEntity entity = found.get();
        if (entity.getVersion() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(TaskEntity.class, id);
        }
        entity.setStatus(status);
        jpa.saveAndFlush(entity);
        return findDetail(id, ownerId);
    }

    /**
     * @return true if a row owned by {@code ownerId} was deleted
     */
    public boolean delete(UUID id, String ownerId) {
        return jpa.deleteByIdAndOwner(id, ownerId) > 0;
    }
}
