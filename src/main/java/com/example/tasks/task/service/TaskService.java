package com.example.tasks.task.service;

import com.example.tasks.category.service.CategoryService;
import com.example.tasks.config.AppProperties;
import com.example.tasks.exception.CategoryNotFoundException;
import com.example.tasks.exception.InvalidDueDateException;
import com.example.tasks.exception.InvalidPageRequestException;
import com.example.tasks.exception.InvalidStatusTransitionException;
import com.example.tasks.exception.PreconditionFailedException;
import com.example.tasks.exception.TaskNotFoundException;
import com.example.tasks.security.OwnerContext;
import com.example.tasks.task.PageResponse;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskListView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.task.VersionPrecondition;
import com.example.tasks.task.repository.NewTask;
import com.example.tasks.task.repository.TaskListQuery;
import com.example.tasks.task.repository.TaskRepository;
import com.example.tasks.task.repository.TaskSortField;
import com.example.tasks.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All task business rules; every operation is scoped to the owner. */
@Service
public class TaskService {

    /**
     * How far ahead a due date may lie. A far-future instant (e.g. year +999999999) overflows
     * PostgreSQL timestamptz and would surface as a 500; 100 years is far beyond any real task and
     * well inside the range.
     */
    static final int MAX_DUE_DATE_YEARS_AHEAD = 100;

    private final TaskRepository tasks;
    private final UserRepository users;
    private final CategoryService categories;
    private final AppProperties props;
    private final Clock clock;

    TaskService(
            TaskRepository tasks,
            UserRepository users,
            CategoryService categories,
            AppProperties props,
            Clock clock) {
        this.tasks = tasks;
        this.users = users;
        this.categories = categories;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public TaskDetailView create(OwnerContext owner, CreateTaskCommand cmd) {
        if (cmd.dueDate() != null) {
            Instant now = Instant.now(clock);
            if (!cmd.dueDate().isAfter(now)) {
                throw new InvalidDueDateException();
            }
            Instant latest =
                    now.atZone(ZoneOffset.UTC).plusYears(MAX_DUE_DATE_YEARS_AHEAD).toInstant();
            if (cmd.dueDate().isAfter(latest)) {
                throw new InvalidDueDateException(
                        "dueDate must be at most "
                                + MAX_DUE_DATE_YEARS_AHEAD
                                + " years in the future");
            }
        }
        if (cmd.categoryId() != null && !categories.exists(cmd.categoryId())) {
            throw new CategoryNotFoundException(cmd.categoryId());
        }
        users.upsert(owner.ownerId(), owner.displayName());
        return tasks.create(
                new NewTask(
                        owner.ownerId(),
                        cmd.title(),
                        cmd.description(),
                        TaskStatus.TODO,
                        cmd.dueDate(),
                        cmd.categoryId()));
    }

    @Transactional(readOnly = true)
    public TaskDetailView get(OwnerContext owner, UUID id) {
        return tasks.findDetail(id, owner.ownerId())
                .orElseThrow(() -> new TaskNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<TaskListView> list(
            OwnerContext owner,
            TaskStatus status,
            Long categoryId,
            Integer page,
            Integer size,
            String sort) {
        int pageNumber = page == null ? 0 : page;
        if (pageNumber < 0) {
            throw new InvalidPageRequestException("page", "page must be >= 0");
        }
        int pageSize = size == null ? props.pagination().defaultSize() : size;
        int max = props.pagination().maxSize();
        if (pageSize < 1 || pageSize > max) {
            throw new InvalidPageRequestException("size", "size must be between 1 and " + max);
        }
        // Hibernate's setFirstResult takes an int; beyond it the query would fail as a 500
        if ((long) pageNumber * pageSize > Integer.MAX_VALUE) {
            throw new InvalidPageRequestException(
                    "page", "page is too large for the requested size");
        }
        return parseSort(sort, owner, status, categoryId, pageNumber, pageSize);
    }

    private PageResponse<TaskListView> parseSort(
            String sort,
            OwnerContext owner,
            TaskStatus status,
            Long categoryId,
            int page,
            int size) {
        String[] parts =
                sort == null || sort.isBlank()
                        ? new String[] {"createdAt", "desc"}
                        : sort.split(",", -1);
        if (parts.length > 2) {
            throw new InvalidPageRequestException(
                    "sort", "sort must be '<field>' or '<field>,<asc|desc>'");
        }
        TaskSortField field =
                TaskSortField.byApiName(parts[0].strip())
                        .orElseThrow(() ->
                                new InvalidPageRequestException(
                                        "sort", "sort field must be one of: createdAt, dueDate"));
        String direction = parts.length == 2 ? parts[1].strip().toLowerCase(Locale.ROOT) : "asc";
        if (!direction.equals("asc") && !direction.equals("desc")) {
            throw new InvalidPageRequestException("sort", "sort direction must be asc or desc");
        }
        return tasks.findPage(
                new TaskListQuery(
                        owner.ownerId(),
                        status,
                        categoryId,
                        page,
                        size,
                        field,
                        direction.equals("asc")));
    }

    @Transactional
    public TaskDetailView updateStatus(
            OwnerContext owner, UUID id, TaskStatus target, VersionPrecondition ifMatch) {
        TaskDetailView current =
                tasks.findDetail(id, owner.ownerId())
                        .orElseThrow(() -> new TaskNotFoundException(id));
        if (!ifMatch.isSatisfiedBy(current.version())) {
            throw new PreconditionFailedException();
        }
        if (!current.status().canTransitionTo(target)) {
            throw new InvalidStatusTransitionException(current.status().name(), target.name());
        }
        try {
            // Empty only if the task was deleted between the read above and the write
            return tasks.updateStatus(id, owner.ownerId(), target, current.version())
                    .orElseThrow(() -> new TaskNotFoundException(id));
        } catch (OptimisticLockingFailureException lostRace) {
            // A client that sent If-Match and lost the race holds a stale precondition (412);
            // without If-Match the loss stays a plain 409 CONCURRENT_MODIFICATION
            if (ifMatch instanceof VersionPrecondition.Any) {
                throw lostRace;
            }
            throw new PreconditionFailedException();
        }
    }

    @Transactional
    public void delete(OwnerContext owner, UUID id) {
        if (!tasks.delete(id, owner.ownerId())) {
            throw new TaskNotFoundException(id);
        }
    }
}
