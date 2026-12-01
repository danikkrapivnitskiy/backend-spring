package com.example.tasks.task.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.user.repository.UserRepository;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * Runs {@code EXPLAIN (ANALYZE, BUFFERS)} on the SQL Hibernate really generates for the list query
 * and checks that the default order (createdAt desc) is served by an index with early termination,
 * i.e. no Sort node. Both a custom plan (parameter values known) and a generic plan (what a
 * long-lived prepared statement may switch to) are checked, because the query uses the {@code (:p
 * is null or col = :p)} filter pattern.
 */
@TestPropertySource(
        properties =
                "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                        + "com.example.tasks.task.repository.ListQueryPlanIntegrationTest$RecordingInspector")
class ListQueryPlanIntegrationTest extends AbstractIntegrationTest {

    public static class RecordingInspector implements StatementInspector {
        private static final long serialVersionUID = 1L;

        static final List<String> SQL = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            SQL.add(sql);
            return sql;
        }
    }

    private static final int OWNER_ROWS = 5000;
    private static final int PAGE_SIZE = 20;
    private static final Pattern SORT_NODE = Pattern.compile("^\\s*(->\\s+)?Sort\\b");
    // Index node that returned only one page worth of rows: the scan stopped early instead of
    // reading all rows
    private static final Pattern EARLY_STOP =
            Pattern.compile(
                    "Index Scan using idx_task_owner\\S*.*actual time=\\S+ rows="
                            + PAGE_SIZE
                            + " loops=1");

    @Autowired TaskRepository tasks;

    @Autowired UserRepository users;

    @Autowired JdbcTemplate jdbc;

    private String owner;

    @BeforeEach
    void seed() {
        // Shared container: leftovers of other classes would skew planner statistics; FK order task
        // -> app_user
        jdbc.update("DELETE FROM task");
        jdbc.update("DELETE FROM idempotency_key");
        jdbc.update("DELETE FROM app_user");
        owner = "plan-" + java.util.UUID.randomUUID();
        for (String user : List.of(owner, owner + "-other")) {
            users.upsert(user, "Plan");
            jdbc.update(
                    """
                    INSERT INTO task (id, owner_id, title, status, version, created_at, updated_at)
                    SELECT gen_random_uuid(), ?, 't' || g,
                           (ARRAY['TODO','IN_PROGRESS','DONE','CANCELLED'])[1 + g % 4],
                           0, now() - g * interval '1 second', now()
                    FROM generate_series(1, ?) g\
                    """,
                    user, OWNER_ROWS);
        }
        jdbc.execute("ANALYZE task");
    }

    /**
     * The list SQL as Hibernate generates it (parameters: owner, status x2, category x2, limit).
     */
    private String listSql(TaskStatus status) {
        RecordingInspector.SQL.clear();
        tasks.findPage(
                new TaskListQuery(
                        owner, status, null, 0, PAGE_SIZE, TaskSortField.CREATED_AT, false));
        String sql =
                RecordingInspector.SQL.stream()
                        .filter(query ->
                                query.startsWith("select te1_0.id,te1_0.title")
                                        && query.contains("from task"))
                        .findFirst()
                        .orElseThrow();
        assertThat(sql.chars().filter(connection -> connection == '?').count()).isEqualTo(6);
        assertThat(sql)
                .contains("order by te1_0.created_at desc,te1_0.id desc")
                .doesNotContain("nulls last");
        return sql;
    }

    private List<String> customPlan(String sql, TaskStatus status) {
        return jdbc.execute((java.sql.Connection connection) -> {
            try (var ps = connection.prepareStatement("EXPLAIN (ANALYZE, BUFFERS) " + sql)) {
                ps.setString(1, owner);
                for (int index = 2; index <= 3; index++) {
                    if (status == null) {
                        ps.setNull(index, Types.VARCHAR);
                    } else {
                        ps.setString(index, status.name());
                    }
                }
                ps.setNull(4, Types.BIGINT);
                ps.setNull(5, Types.BIGINT);
                ps.setInt(6, PAGE_SIZE);
                return lines(ps.executeQuery());
            }
        });
    }

    private List<String> genericPlan(String sql, TaskStatus status) {
        String numbered = sql;
        for (int index = 1; index <= 6; index++) {
            numbered = numbered.replaceFirst("\\?", "\\$" + index);
        }
        String prepared = numbered;
        String st = status == null ? "null" : "'" + status.name() + "'";
        return jdbc.execute((java.sql.Connection connection) -> {
            try (var stmt = connection.createStatement()) {
                stmt.execute("SET plan_cache_mode = force_generic_plan");
                stmt.execute(
                        "PREPARE list_q(text, text, text, bigint, bigint, int) AS " + prepared);
                return lines(
                        stmt.executeQuery(
                                "EXPLAIN (ANALYZE, BUFFERS) EXECUTE list_q('"
                                        + owner
                                        + "', "
                                        + st
                                        + ", "
                                        + st
                                        + ", null, null, "
                                        + PAGE_SIZE
                                        + ")"));
            } finally {
                try (var cleanup = connection.createStatement()) {
                    cleanup.execute("DEALLOCATE ALL");
                    cleanup.execute("RESET plan_cache_mode");
                }
            }
        });
    }

    private static List<String> lines(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<String> out = new ArrayList<>();
        while (rs.next()) {
            out.add(rs.getString(1));
        }
        return out;
    }

    private static void assertIndexedWithEarlyStop(List<String> plan) {
        String text = String.join("\n", plan);
        assertThat(plan).as(text).noneMatch(line -> SORT_NODE.matcher(line).find());
        assertThat(text).containsPattern(EARLY_STOP);
    }

    @Test
    void defaultListWithoutStatusUsesIndexOrderWithEarlyTermination() {
        String sql = listSql(null);

        assertIndexedWithEarlyStop(customPlan(sql, null));
        assertIndexedWithEarlyStop(genericPlan(sql, null));
    }

    @Test
    void defaultListWithStatusUsesIndexOrderWithEarlyTermination() {
        String sql = listSql(TaskStatus.TODO);

        assertIndexedWithEarlyStop(customPlan(sql, TaskStatus.TODO));
        assertIndexedWithEarlyStop(genericPlan(sql, TaskStatus.TODO));
    }

    @Test
    void getByIdIsOneStatementServedByPrimaryKey() {
        java.util.UUID id =
                jdbc.queryForObject(
                        "SELECT id FROM task WHERE owner_id = ? LIMIT 1",
                        java.util.UUID.class,
                        owner);
        RecordingInspector.SQL.clear();
        assertThat(tasks.findDetail(id, owner)).isPresent();
        assertThat(RecordingInspector.SQL).hasSize(1);
        String sql = RecordingInspector.SQL.getFirst();
        assertThat(sql).contains("join app_user").contains("left join category");

        List<String> plan =
                jdbc.execute((java.sql.Connection connection) -> {
                    try (var ps =
                            connection.prepareStatement("EXPLAIN (ANALYZE, BUFFERS) " + sql)) {
                        ps.setObject(1, id);
                        ps.setString(2, owner);
                        return lines(ps.executeQuery());
                    }
                });
        String text = String.join("\n", plan);
        assertThat(text).contains("Index Scan using task_pkey").doesNotContain("Seq Scan on task");
    }
}
