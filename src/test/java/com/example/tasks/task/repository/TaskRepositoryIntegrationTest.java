package com.example.tasks.task.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class TaskRepositoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired TaskRepository tasks;

    @Autowired UserRepository users;

    @Autowired JdbcTemplate jdbc;

    @Autowired PlatformTransactionManager txManager;

    @PersistenceContext EntityManager em;

    private TaskDetailView newTask(String owner) {
        users.upsert(owner, "Repo User");
        return tasks.create(new NewTask(owner, "t", null, TaskStatus.TODO, null, null));
    }

    @Test
    void updateStatusWithStaleExpectedVersionSurfacesOptimisticLockingFailure() {
        String owner = "repo-" + UUID.randomUUID();
        TaskDetailView created = newTask(owner);

        assertThatThrownBy(() ->
                        tasks.updateStatus(
                                created.id(), owner, TaskStatus.IN_PROGRESS, created.version() + 5))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(tasks.findDetail(created.id(), owner).orElseThrow().status())
                .isEqualTo(TaskStatus.TODO);
    }

    @Test
    void updateStatusForUnknownOrForeignTaskIsEmptyNotAnException() {
        String owner = "repo-" + UUID.randomUUID();
        TaskDetailView created = newTask(owner);

        assertThat(tasks.updateStatus(UUID.randomUUID(), owner, TaskStatus.DONE, 0)).isEmpty();
        assertThat(tasks.updateStatus(created.id(), "someone-else", TaskStatus.DONE, 0)).isEmpty();
    }

    /**
     * Deterministic flush race: the entity is loaded in the first transaction, a second transaction
     * commits a version bump, then the first one flushes. The version check inside the facade
     * passes (it sees the stale loaded copy), so only the {@code UPDATE ... WHERE version = ?} at
     * flush time can detect the loss.
     */
    @Test
    void flushRaceAgainstACommittedVersionBumpSurfacesOptimisticLockingFailure() {
        String owner = "repo-" + UUID.randomUUID();
        TaskDetailView created = newTask(owner);
        TransactionTemplate first = new TransactionTemplate(txManager);
        TransactionTemplate second = new TransactionTemplate(txManager);
        second.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() ->
                        first.executeWithoutResult(tx -> {
                            // Pin version 0 in the first transaction's persistence context
                            assertThat(em.find(TaskEntity.class, created.id()).getVersion())
                                    .isEqualTo(created.version());
                            second.executeWithoutResult(inner ->
                                    jdbc.update(
                                            "UPDATE task SET version = version + 1 WHERE id = ?",
                                            created.id()));
                            tasks.updateStatus(
                                    created.id(), owner, TaskStatus.IN_PROGRESS, created.version());
                        }))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // The loser changed nothing; the winner's bump is the only effect
        TaskDetailView after = tasks.findDetail(created.id(), owner).orElseThrow();
        assertThat(after.status()).isEqualTo(TaskStatus.TODO);
        assertThat(after.version()).isEqualTo(created.version() + 1);
    }
}
