package io.kestra.plugin.zoom;

import io.kestra.core.junit.annotations.KestraTest;
import io.kestra.core.models.flows.Flow;
import io.kestra.core.models.property.Property;
import io.kestra.core.runners.RunContext;
import io.kestra.core.runners.RunContextFactory;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Inject;
import lombok.experimental.SuperBuilder;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Execution(ExecutionMode.SAME_THREAD)
@KestraTest
class ZoomExecutionTest {

    @Inject
    private RunContextFactory runContextFactory;

    @Inject
    private ApplicationContext applicationContext;

    @SuperBuilder
    @NoArgsConstructor(force = true)
    public static class TestZoomExecution extends ZoomExecution {
        private String oauthTokenUrl;

        @Override
        protected String getOAuthUrl() {
            return oauthTokenUrl;
        }
    }

    @BeforeEach
    void reset() {
        FakeZoomController.lastAuthorizationHeader = null;
        FakeZoomController.lastMessageBody = null;
    }

    private RunContext createRunContext() {
        Flow flow = Flow.builder()
            .tenantId("main")
            .namespace("test")
            .id("test-flow")
            .build();

        return runContextFactory.of(flow, Map.of());
    }

    private TestZoomExecution createTask(String channel) {
        String baseUrl = applicationContext.getBean(EmbeddedServer.class).getURL().toString() + "/";

        return TestZoomExecution.builder()
            .userId(Property.ofValue("test-user"))
            .channel(Property.ofValue(channel))
            .accountId(Property.ofValue("exec-account"))
            .clientId(Property.ofValue("exec-client"))
            .clientSecret(Property.ofValue("exec-secret"))
            .baseUrl(Property.ofValue(baseUrl))
            .oauthTokenUrl(baseUrl + "oauth/token")
            .build();
    }

    private Map<String, Object> variables(String status, Object firstFailed) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("execution", Map.of(
            "namespace", "test",
            "flowId", "flow",
            "id", "exec-1",
            "state", Map.of("current", status)
        ));
        variables.put("firstFailed", firstFailed);
        variables.put("duration", "PT1S");
        variables.put("startDate", "2026-12-10T10:00:00Z");
        return variables;
    }

    @Test
    void shouldRenderMinimalSuccessTemplate() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables("SUCCESS", false));

        assertThat(message, equalTo(String.join("\n",
            "[test] flow ➛ SUCCESS",
            "Succeeded after PT1S",
            "",
            "Namespace: test",
            "Flow ID: flow",
            "Execution ID: exec-1",
            "Execution Status: SUCCESS",
            "Start date: 2026-12-10T10:00:00Z",
            "Duration: PT1S"
        )));
    }

    @Test
    void shouldRenderFailedTaskLastTaskAndLink() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        Map<String, Object> variables = variables("FAILED", Map.of("taskId", "bad-task"));
        variables.put("lastTask", Map.of("taskId", "last-task"));
        variables.put("link", "http://localhost:8080/ui/executions/test/flow/exec-1");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables);

        assertThat(message, containsString("Failed on task `bad-task` after PT1S"));
        assertThat(message, containsString("Final task ID: last-task"));
        assertThat(message, containsString("Details: http://localhost:8080/ui/executions/test/flow/exec-1"));
    }

    @Test
    void shouldRenderCustomMessageAndCustomFields() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        Map<String, Object> customFields = new LinkedHashMap<>();
        customFields.put("Env", "prod");
        customFields.put("Team", "data");

        Map<String, Object> variables = variables("WARNING", false);
        variables.put("customFields", customFields);
        variables.put("customMessage", "Please check this");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables);

        assertThat(message, containsString("Env: prod"));
        assertThat(message, containsString("Team: data"));
        assertThat(message, containsString("Duration: PT1S\nEnv: prod\nTeam: data"));
        assertThat(message, containsString("Team: data\n\nPlease check this"));
    }

    @Test
    void shouldNotRenderOptionalLinesWhenAbsent() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables("SUCCESS", false));

        assertThat(message, not(containsString("Final task ID")));
        assertThat(message, not(containsString("Details:")));
        assertThat(message, not(containsString("\n\n\n")));
    }

    @Test
    void shouldFailWhenTemplateDoesNotExist() {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        assertThrows(
            IllegalArgumentException.class,
            () -> task.renderTemplate(runContext, "missing-template.peb", Map.of())
        );
    }

    @Test
    void shouldRejectTemplateThatIsNotPeb() {
        var runContext = createRunContext();
        var task = createTask("test-channel");

        assertThrows(
            IllegalArgumentException.class,
            () -> task.renderTemplate(runContext, "application.yml", Map.of())
        );
    }

    @Test
    void shouldRejectTemplatePathWithParentSegments() {
        var runContext = createRunContext();
        var task = createTask("test-channel");

        assertThrows(
            IllegalArgumentException.class,
            () -> task.renderTemplate(runContext, "../zoom-template.peb", Map.of())
        );
    }

    @Test
    void shouldRejectNullTemplate() {
        var runContext = createRunContext();
        var task = createTask("test-channel");

        assertThrows(
            IllegalArgumentException.class,
            () -> task.renderTemplate(runContext, null, Map.of())
        );
    }

    @Test
    void shouldShowFailedStatusWhenNoTaskFailed() throws Exception {
        var runContext = createRunContext();
        var task = createTask("test-channel");

        var message = task.renderTemplate(runContext, "zoom-template.peb", variables("FAILED", false));

        assertThat(message, containsString("FAILED after PT1S"));
        assertThat(message, not(containsString("Succeeded")));
    }

    @Test
    void shouldShowWarningStatusWhenNoTaskFailed() throws Exception {
        var runContext = createRunContext();
        var task = createTask("test-channel");

        var message = task.renderTemplate(runContext, "zoom-template.peb", variables("WARNING", false));

        assertThat(message, containsString("WARNING after PT1S"));
        assertThat(message, not(containsString("Succeeded")));
    }

    @Test
    void shouldSendRenderedMessageToChannel() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables("FAILED", Map.of("taskId", "bad-task")));
        String messageId = task.send(runContext, message);

        assertThat(messageId, equalTo("test-message-id"));
        assertThat(FakeZoomController.lastAuthorizationHeader, equalTo("Bearer test-access-token"));
        assertThat(FakeZoomController.lastMessageBody.get("to_channel"), equalTo("test-channel"));
        assertThat((String) FakeZoomController.lastMessageBody.get("message"), startsWith("[test] flow ➛ FAILED"));
        assertThat((String) FakeZoomController.lastMessageBody.get("message"), containsString("Failed on task `bad-task`"));
    }

    @Test
    void shouldDefaultExecutionIdToCurrentExecution() throws Exception {
        RunContext runContext = runContextFactory.of(
            Flow.builder().tenantId("main").namespace("test").id("test-flow").build(),
            Map.of("execution", Map.of("id", "current-exec"))
        );
        TestZoomExecution task = createTask("test-channel");

        assertThat(runContext.render(task.getExecutionId()).as(String.class).orElseThrow(), equalTo("current-exec"));
    }

    @Test
    void shouldRenderWhenFirstFailedIsNotSet() throws Exception {
        RunContext runContext = createRunContext();
        TestZoomExecution task = createTask("test-channel");

        Map<String, Object> variables = variables("FAILED", false);
        variables.remove("firstFailed");

        String message = task.renderTemplate(runContext, "zoom-template.peb", variables);

        assertThat(message, containsString("FAILED after PT1S"));
        assertThat(message, not(containsString("Failed on task")));
    }
}