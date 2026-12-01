package com.example.tasks.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.tasks.config.AppConfig;
import com.example.tasks.security.OwnerContextWebConfig;
import com.example.tasks.security.SecurityConfig;
import com.example.tasks.support.ErrorTestController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ErrorTestController.class)
@Import({ErrorTestController.class, AppConfig.class, SecurityConfig.class, OwnerContextWebConfig.class})
@ActiveProfiles("test")
class ErrorLoggingTest {

    @Autowired
    MockMvc mvc;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Logger logger;
    private Level previousLevel;

    @BeforeEach
    void attach() {
        logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    void clientErrorLogsAtWarnWithoutStackTraceOrExceptionMessage() throws Exception {
        mvc.perform(get("/test/throw/task-not-found").with(jwt()));

        assertThat(appender.list).singleElement().satisfies(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getThrowableProxy()).isNull();
            assertThat(e.getFormattedMessage()).contains("404", "TASK_NOT_FOUND", "TaskNotFoundException");
            assertThat(e.getFormattedMessage()).doesNotContain("00000000-0000-0000-0000-000000000001");
        });
    }

    @Test
    void optimisticLockMessageIsNotLoggedAtWarnOrInfo() throws Exception {
        mvc.perform(get("/test/throw/optimistic").with(jwt()));

        assertThat(appender.list).isNotEmpty().allSatisfy(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getFormattedMessage()).doesNotContain("secret_column");
        });
    }

    @Test
    void serverErrorLogsAtErrorWithStackTrace() throws Exception {
        mvc.perform(get("/test/throw/boom").with(jwt()));

        assertThat(appender.list).singleElement().satisfies(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.ERROR);
            assertThat(e.getThrowableProxy()).isNotNull();
            assertThat(e.getThrowableProxy().getClassName()).isEqualTo(IllegalStateException.class.getName());
        });
    }
}
