package com.example.tasks.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.example.tasks.support.LogCapture;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

class RequestLogFilterTest {

    private final RequestLogFilter filter = new RequestLogFilter();
    private LogCapture logs;

    @BeforeEach
    void capture() {
        logs = LogCapture.of(RequestLogFilter.class.getName());
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-12345678");
    }

    @AfterEach
    void release() {
        logs.close();
        MDC.clear();
    }

    private List<ILoggingEvent> run(MockHttpServletRequest request, int status) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(
                request,
                response,
                new MockFilterChain() {
                    @Override
                    public void doFilter(
                            jakarta.servlet.ServletRequest req,
                            jakarta.servlet.ServletResponse res) {
                        ((jakarta.servlet.http.HttpServletResponse) res).setStatus(status);
                    }
                });
        return logs.events();
    }

    @Test
    void controlCharactersInPathAndSubAreReplaced() throws Exception {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/a\r\nINFO forged line\t/b");
        RequestAttributeSecurityContextRepository repo =
                new RequestAttributeSecurityContextRepository();
        repo.saveContext(
                new SecurityContextImpl(
                        UsernamePasswordAuthenticationToken.authenticated(
                                "bo\nb", "n/a", List.of())),
                request,
                new MockHttpServletResponse());

        String line = run(request, 200).getFirst().getFormattedMessage();

        assertThat(line)
                .doesNotContain("\r", "\n", "\t")
                .contains("/a__INFO forged line_/b")
                .endsWith("sub=bo_b");
    }

    @Test
    void stillLogsWhenTheChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/boom");
        try {
            filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (req, res) -> {
                        throw new java.io.IOException("x");
                    });
        } catch (Exception expected) {
            // the line is written in finally
        }

        assertThat(logs.events()).hasSize(1);
        assertThat(logs.events().getFirst().getFormattedMessage()).contains("-> 500");
    }
}
