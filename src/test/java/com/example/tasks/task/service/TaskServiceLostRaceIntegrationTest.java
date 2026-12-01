package com.example.tasks.task.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

import com.example.tasks.exception.PreconditionFailedException;
import com.example.tasks.security.OwnerContext;
import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.task.VersionPrecondition;
import com.example.tasks.task.repository.NewTask;
import com.example.tasks.task.repository.TaskRepository;
import com.example.tasks.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deterministic lost race through the real service and Postgres: the service's own If-Match check
 * has already passed when a concurrent transaction commits a version bump, right before the write.
 */
class TaskServiceLostRaceIntegrationTest extends AbstractIntegrationTest {

    @Autowired TaskService service;

    @MockitoSpyBean TaskRepository tasks;

    @Autowired UserRepository users;

    @Autowired JdbcTemplate jdbc;

    @Autowired PlatformTransactionManager txManager;

    private TaskDetailView newTask(OwnerContext owner) {
        users.upsert(owner.ownerId(), owner.displayName());
        return tasks.create(new NewTask(owner.ownerId(), "t", null, TaskStatus.TODO, null, null));
    }

    /**
     * Makes the next write lose: another transaction commits a version bump just before it runs.
     */
    private void bumpVersionBeforeNextWrite(UUID id) {
        TransactionTemplate other = new TransactionTemplate(txManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        doAnswer(
                        invocation -> {
                            other.executeWithoutResult(tx ->
                                    jdbc.update(
                                            "UPDATE task SET version = version + 1 WHERE id = ?",
                                            id));
                            return invocation.callRealMethod();
                        })
                .when(tasks)
                .updateStatus(any(), any(), any(), anyLong());
    }

    @Test
    void lostRaceWithIfMatchIs412() {
        OwnerContext owner = new OwnerContext("race-" + UUID.randomUUID(), "Racer");
        TaskDetailView created = newTask(owner);
        bumpVersionBeforeNextWrite(created.id());

        assertThatThrownBy(() ->
                        service.updateStatus(
                                owner,
                                created.id(),
                                TaskStatus.IN_PROGRESS,
                                new VersionPrecondition.Exactly(created.version())))
                .isInstanceOf(PreconditionFailedException.class);

        assertUnchangedExceptForTheWinnersBump(owner, created);
    }

    @Test
    void lostRaceWithoutIfMatchStaysTheOptimisticLockingFailureThatBecomes409() {
        OwnerContext owner = new OwnerContext("race-" + UUID.randomUUID(), "Racer");
        TaskDetailView created = newTask(owner);
        bumpVersionBeforeNextWrite(created.id());

        assertThatThrownBy(() ->
                        service.updateStatus(
                                owner,
                                created.id(),
                                TaskStatus.IN_PROGRESS,
                                new VersionPrecondition.Any()))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertUnchangedExceptForTheWinnersBump(owner, created);
    }

    private void assertUnchangedExceptForTheWinnersBump(
            OwnerContext owner, TaskDetailView created) {
        TaskDetailView after = tasks.findDetail(created.id(), owner.ownerId()).orElseThrow();
        assertThat(after.status()).isEqualTo(TaskStatus.TODO);
        assertThat(after.version()).isEqualTo(created.version() + 1);
    }
}
