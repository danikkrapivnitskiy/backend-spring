package com.example.tasks.task.repository;

import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskListView;
import com.example.tasks.task.TaskStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TaskJpaRepository extends JpaRepository<TaskEntity, UUID> {

    @Query(
            """
            select new com.example.tasks.task.TaskDetailView(
                t.id, t.title, t.description, t.status, t.dueDate, t.ownerId, o.displayName,
                t.categoryId, c.name, t.version, t.createdAt, t.updatedAt)
            from TaskEntity t
            join OwnerRef o on o.id = t.ownerId
            left join CategoryRef c on c.id = t.categoryId
            where t.id = :id and t.ownerId = :ownerId
            """)
    Optional<TaskDetailView> findDetail(@Param("id") UUID id, @Param("ownerId") String ownerId);

    @Query(
            value =
                    """
                    select new com.example.tasks.task.TaskListView(
                        t.id, t.title, t.status, t.dueDate, c.name, t.createdAt)
                    from TaskEntity t
                    left join CategoryRef c on c.id = t.categoryId
                    where t.ownerId = :ownerId
                      and (:status is null or t.status = :status)
                      and (:categoryId is null or t.categoryId = :categoryId)
                    """,
            countQuery =
                    """
                    select count(t) from TaskEntity t
                    where t.ownerId = :ownerId
                      and (:status is null or t.status = :status)
                      and (:categoryId is null or t.categoryId = :categoryId)
                    """)
    Page<TaskListView> findPage(
            @Param("ownerId") String ownerId,
            @Param("status") TaskStatus status,
            @Param("categoryId") Long categoryId,
            Pageable pageable);

    Optional<TaskEntity> findByIdAndOwnerId(UUID id, String ownerId);

    @Modifying
    @Query("delete from TaskEntity t where t.id = :id and t.ownerId = :ownerId")
    int deleteByIdAndOwner(@Param("id") UUID id, @Param("ownerId") String ownerId);
}
