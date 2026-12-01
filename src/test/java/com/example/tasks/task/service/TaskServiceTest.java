package com.example.tasks.task.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.example.tasks.category.service.CategoryService;
import com.example.tasks.config.AppProperties;
import com.example.tasks.exception.CategoryNotFoundException;
import com.example.tasks.exception.InvalidDueDateException;
import com.example.tasks.exception.InvalidPageRequestException;
import com.example.tasks.exception.InvalidStatusTransitionException;
import com.example.tasks.exception.PreconditionFailedException;
import com.example.tasks.exception.TaskNotFoundException;
import com.example.tasks.security.OwnerContext;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.task.PageResponse;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.task.VersionPrecondition;
import com.example.tasks.task.repository.NewTask;
import com.example.tasks.task.repository.TaskListQuery;
import com.example.tasks.task.repository.TaskRepository;
import com.example.tasks.task.repository.TaskSortField;
import com.example.tasks.user.repository.UserRepository;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

@Epic("Task service")
@Feature("Task API")
@Story("Domain rules")
class TaskServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final OwnerContext ALICE = new OwnerContext("alice", "Alice");
    private static final VersionPrecondition ANY = new VersionPrecondition.Any();

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final CategoryService categories = mock(CategoryService.class);
    private final AppProperties props =
            new AppProperties(
                    new AppProperties.Pagination(20, 100),
                    new AppProperties.Idempotency(Duration.ofHours(24), true, "0 0 * * * *"),
                    new AppProperties.Observability(200, "X-Correlation-Id"),
                    new AppProperties.OpenApi(false),
                    new AppProperties.Security("classpath:x", null));

    private TaskService service;

    @BeforeEach
    void setUp() {
        service =
                new TaskService(tasks, users, categories, props, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TaskDetailView view(TaskStatus status, long version) {
        return TaskFixtures.detail(UUID.randomUUID(), status, version, NOW);
    }

    // ---- create ----

    @Test
    void pastDueDateIsRejectedAndNothingIsWritten() {
        var cmd = new CreateTaskCommand("t", null, NOW.minusSeconds(1), null);

        assertThatThrownBy(() -> service.create(ALICE, cmd))
                .isInstanceOf(InvalidDueDateException.class);
        verify(users, never()).upsert(any(), any());
        verify(tasks, never()).create(any());
    }

    @Test
    void dueDateEqualToNowIsRejectedBecauseItMustBeStrictlyInTheFuture() {
        var cmd = new CreateTaskCommand("t", null, NOW, null);

        assertThatThrownBy(() -> service.create(ALICE, cmd))
                .isInstanceOf(InvalidDueDateException.class);
    }

    @Test
    void dueDateOneSecondInTheFutureIsAccepted() {
        service.create(ALICE, new CreateTaskCommand("t", null, NOW.plusSeconds(1), null));

        verify(tasks).create(any());
    }

    @Test
    void dueDateAtTheHundredYearBoundIsAcceptedAndOneSecondBeyondIsRejected() {
        Instant latest =
                NOW.atZone(ZoneOffset.UTC)
                        .plusYears(TaskService.MAX_DUE_DATE_YEARS_AHEAD)
                        .toInstant();

        service.create(ALICE, new CreateTaskCommand("t", null, latest, null));
        verify(tasks).create(any());

        assertThatThrownBy(() ->
                        service.create(
                                ALICE,
                                new CreateTaskCommand("t", null, latest.plusSeconds(1), null)))
                .isInstanceOf(InvalidDueDateException.class);
    }

    @Test
    void absurdFutureDueDateIsRejectedWithoutTouchingStorage() {
        var cmd =
                new CreateTaskCommand("t", null, Instant.parse("+999999999-12-31T23:59:59Z"), null);

        assertThatThrownBy(() -> service.create(ALICE, cmd))
                .isInstanceOf(InvalidDueDateException.class);
        verify(users, never()).upsert(any(), any());
        verify(tasks, never()).create(any());
    }

    @Test
    void nullDueDateIsAcceptedAndTaskStartsAsTodoForTheOwner() {
        service.create(ALICE, new CreateTaskCommand("t", "d", null, null));

        ArgumentCaptor<NewTask> captor = ArgumentCaptor.forClass(NewTask.class);
        verify(users).upsert("alice", "Alice");
        verify(tasks).create(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(TaskStatus.TODO);
        assertThat(captor.getValue().ownerId()).isEqualTo("alice");
    }

    @Test
    void unknownCategoryIsRejected() {
        when(categories.exists(99L)).thenReturn(false);

        assertThatThrownBy(() -> service.create(ALICE, new CreateTaskCommand("t", null, null, 99L)))
                .isInstanceOf(CategoryNotFoundException.class);
        verify(tasks, never()).create(any());
    }

    // ---- read / delete: not found and owner scoping ----

    @Test
    void getAndUpdateAreNotFoundWhenRepositoryReturnsEmpty() {
        UUID id = UUID.randomUUID();
        when(tasks.findDetail(id, "alice")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(ALICE, id)).isInstanceOf(TaskNotFoundException.class);
        assertThatThrownBy(() -> service.updateStatus(ALICE, id, TaskStatus.DONE, ANY))
                .isInstanceOf(TaskNotFoundException.class);
        verify(tasks, never()).updateStatus(any(), any(), any(), anyLong());
    }

    // The mocks below accept any owner on purpose, so the verify() calls are what pin the owner
    // scoping
    @Test
    void everyOperationHitsTheRepositoryWithTheCallersOwnerIdOnly() {
        TaskDetailView current = view(TaskStatus.TODO, 1);
        UUID id = current.id();
        when(tasks.findDetail(eq(id), anyString())).thenReturn(Optional.of(current));
        when(tasks.updateStatus(eq(id), anyString(), any(), anyLong()))
                .thenReturn(Optional.of(view(TaskStatus.DONE, 2)));
        when(tasks.delete(eq(id), anyString())).thenReturn(true);
        when(tasks.findPage(any())).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
        when(tasks.create(any())).thenReturn(current);

        service.get(ALICE, id);
        service.updateStatus(ALICE, id, TaskStatus.IN_PROGRESS, ANY);
        service.delete(ALICE, id);
        service.list(ALICE, null, null, null, null, null);
        service.create(ALICE, new CreateTaskCommand("t", null, null, null));

        // findDetail runs for get and for updateStatus; both with alice
        verify(tasks, times(2)).findDetail(id, "alice");
        verify(tasks).updateStatus(id, "alice", TaskStatus.IN_PROGRESS, 1);
        verify(tasks).delete(id, "alice");
        ArgumentCaptor<TaskListQuery> query = ArgumentCaptor.forClass(TaskListQuery.class);
        verify(tasks).findPage(query.capture());
        assertThat(query.getValue().ownerId()).isEqualTo("alice");
        ArgumentCaptor<NewTask> created = ArgumentCaptor.forClass(NewTask.class);
        verify(tasks).create(created.capture());
        assertThat(created.getValue().ownerId()).isEqualTo("alice");
        verifyNoMoreInteractions(tasks);
    }

    @Test
    void deleteOfMissingOrForeignTaskIsNotFound() {
        UUID id = UUID.randomUUID();
        when(tasks.delete(id, "alice")).thenReturn(false);

        assertThatThrownBy(() -> service.delete(ALICE, id))
                .isInstanceOf(TaskNotFoundException.class);
    }

    // ---- status transitions ----

    static List<Arguments> transitionMatrix() {
        List<Arguments> all = new java.util.ArrayList<>();
        for (TaskStatus from : TaskStatus.values()) {
            for (TaskStatus to : TaskStatus.values()) {
                boolean allowed =
                        (from == TaskStatus.TODO
                                        && (to == TaskStatus.IN_PROGRESS
                                                || to == TaskStatus.CANCELLED))
                                || (from == TaskStatus.IN_PROGRESS
                                        && (to == TaskStatus.DONE || to == TaskStatus.CANCELLED));
                all.add(Arguments.of(from, to, allowed));
            }
        }
        return all;
    }

    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @MethodSource("transitionMatrix")
    void fullTransitionMatrixIncludingSameStatus(TaskStatus from, TaskStatus to, boolean allowed) {
        TaskDetailView current = view(from, 4);
        when(tasks.findDetail(current.id(), "alice")).thenReturn(Optional.of(current));
        when(tasks.updateStatus(current.id(), "alice", to, 4)).thenReturn(Optional.of(view(to, 5)));

        if (allowed) {
            assertThat(service.updateStatus(ALICE, current.id(), to, ANY).status()).isEqualTo(to);
            verify(tasks).updateStatus(current.id(), "alice", to, 4);
        } else {
            assertThatThrownBy(() -> service.updateStatus(ALICE, current.id(), to, ANY))
                    .isInstanceOf(InvalidStatusTransitionException.class);
            verify(tasks, never()).updateStatus(any(), any(), any(), anyLong());
        }
    }

    // ---- If-Match ----

    @Test
    void ifMatchMismatchIsPreconditionFailedBeforeTransitionIsChecked() {
        // DONE -> TODO would also be an invalid transition; the 412 must win
        TaskDetailView current = view(TaskStatus.DONE, 3);
        when(tasks.findDetail(current.id(), "alice")).thenReturn(Optional.of(current));

        assertThatThrownBy(() ->
                        service.updateStatus(
                                ALICE,
                                current.id(),
                                TaskStatus.TODO,
                                new VersionPrecondition.Exactly(2)))
                .isInstanceOf(PreconditionFailedException.class);
    }

    @Test
    void unmatchablePreconditionIsPreconditionFailed() {
        TaskDetailView current = view(TaskStatus.TODO, 3);
        when(tasks.findDetail(current.id(), "alice")).thenReturn(Optional.of(current));

        assertThatThrownBy(() ->
                        service.updateStatus(
                                ALICE,
                                current.id(),
                                TaskStatus.IN_PROGRESS,
                                new VersionPrecondition.Unmatchable()))
                .isInstanceOf(PreconditionFailedException.class);
        verify(tasks, never()).updateStatus(any(), any(), any(), anyLong());
    }

    @ParameterizedTest
    @MethodSource("satisfiedPreconditions")
    void satisfiedPreconditionProceedsWithTheReadVersion(VersionPrecondition precondition) {
        TaskDetailView current = view(TaskStatus.TODO, 3);
        when(tasks.findDetail(current.id(), "alice")).thenReturn(Optional.of(current));
        when(tasks.updateStatus(eq(current.id()), eq("alice"), eq(TaskStatus.IN_PROGRESS), eq(3L)))
                .thenReturn(Optional.of(view(TaskStatus.IN_PROGRESS, 4)));

        assertThat(
                        service.updateStatus(
                                        ALICE, current.id(), TaskStatus.IN_PROGRESS, precondition)
                                .version())
                .isEqualTo(4);
    }

    static List<VersionPrecondition> satisfiedPreconditions() {
        return List.of(new VersionPrecondition.Any(), new VersionPrecondition.Exactly(3));
    }

    @Test
    void taskDeletedBetweenReadAndWriteIsNotFound() {
        TaskDetailView current = view(TaskStatus.TODO, 3);
        when(tasks.findDetail(current.id(), "alice")).thenReturn(Optional.of(current));
        when(tasks.updateStatus(current.id(), "alice", TaskStatus.IN_PROGRESS, 3))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                        service.updateStatus(ALICE, current.id(), TaskStatus.IN_PROGRESS, ANY))
                .isInstanceOf(TaskNotFoundException.class);
    }

    // ---- list paging / sorting rules ----

    @Test
    void listUsesDefaultsFromProperties() {
        when(tasks.findPage(any())).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

        service.list(ALICE, null, null, null, null, null);

        ArgumentCaptor<TaskListQuery> captor = ArgumentCaptor.forClass(TaskListQuery.class);
        verify(tasks).findPage(captor.capture());
        TaskListQuery query = captor.getValue();
        assertThat(query.page()).isZero();
        assertThat(query.size()).isEqualTo(20);
        assertThat(query.sortField()).isEqualTo(TaskSortField.CREATED_AT);
        assertThat(query.ascending()).isFalse();
        assertThat(query.ownerId()).isEqualTo("alice");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 101})
    void sizeOutsideBoundsIsRejected(int size) {
        assertThatThrownBy(() -> service.list(ALICE, null, null, 0, size, null))
                .isInstanceOf(InvalidPageRequestException.class)
                .extracting(exception -> ((InvalidPageRequestException) exception).field())
                .isEqualTo("size");
    }

    @Test
    void negativePageIsRejected() {
        assertThatThrownBy(() -> service.list(ALICE, null, null, -1, null, null))
                .isInstanceOf(InvalidPageRequestException.class);
    }

    @Test
    void pageWhoseOffsetOverflowsAnIntIsRejected() {
        assertThatThrownBy(() -> service.list(ALICE, null, null, Integer.MAX_VALUE, 100, null))
                .isInstanceOf(InvalidPageRequestException.class)
                .extracting(exception -> ((InvalidPageRequestException) exception).field())
                .isEqualTo("page");
        verify(tasks, never()).findPage(any());
    }

    @Test
    void lastPageWhoseOffsetStillFitsAnIntIsAccepted() {
        when(tasks.findPage(any())).thenReturn(new PageResponse<>(List.of(), 0, 100, 0, 0));
        int page = Integer.MAX_VALUE / 100;

        service.list(ALICE, null, null, page, 100, null);

        verify(tasks).findPage(any());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"title,asc", "createdAt,sideways", "createdAt,asc,extra", ",desc", "id"})
    void unknownSortFieldOrDirectionIsRejected(String sort) {
        assertThatThrownBy(() -> service.list(ALICE, null, null, 0, 10, sort))
                .isInstanceOf(InvalidPageRequestException.class);
    }

    @Test
    void sortWithoutDirectionIsAscending() {
        when(tasks.findPage(any())).thenReturn(new PageResponse<>(List.of(), 0, 10, 0, 0));

        service.list(ALICE, null, null, 0, 10, "dueDate");

        ArgumentCaptor<TaskListQuery> captor = ArgumentCaptor.forClass(TaskListQuery.class);
        verify(tasks).findPage(captor.capture());
        assertThat(captor.getValue().sortField()).isEqualTo(TaskSortField.DUE_DATE);
        assertThat(captor.getValue().ascending()).isTrue();
    }
}
