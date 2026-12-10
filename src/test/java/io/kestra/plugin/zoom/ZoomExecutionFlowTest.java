package io.kestra.plugin.zoom;

import io.kestra.core.junit.annotations.KestraTest;
import io.kestra.core.models.executions.Execution;
import io.kestra.core.models.flows.Flow;
import io.kestra.core.repositories.FlowRepositoryInterface;
import io.kestra.core.repositories.LocalFlowRepositoryLoader;
import io.kestra.core.runners.RunContext;
import io.kestra.core.runners.RunContextFactory;
import io.kestra.core.runners.TestRunner;
import io.kestra.core.runners.TestRunnerUtils;
import io.kestra.core.storages.kv.KVMetadata;
import io.kestra.core.storages.kv.KVValueAndMetadata;
import io.kestra.core.utils.Await;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static io.kestra.core.tenant.TenantService.MAIN_TENANT;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@KestraTest
class ZoomExecutionFlowTest {
    private static final String NAMESPACE = "io.kestra.tests";

    @Inject
    private TestRunner runner;

    @Inject
    private LocalFlowRepositoryLoader repositoryLoader;

    @Inject
    private FlowRepositoryInterface flowRepository;

    @Inject
    private TestRunnerUtils runnerUtils;

    @Inject
    private RunContextFactory runContextFactory;

    @Inject
    private ApplicationContext applicationContext;

    private EmbeddedServer embeddedServer;

    @BeforeAll
    void init() throws Exception {
        repositoryLoader.load(Objects.requireNonNull(ZoomExecutionFlowTest.class.getClassLoader().getResource("flows")));
        runner.run();

        embeddedServer = applicationContext.getBean(EmbeddedServer.class);
        embeddedServer.start();

        // Pre-fill the OAuth token cache so the task never calls the real zoom.us
        Flow flow = Flow.builder().tenantId(MAIN_TENANT).namespace(NAMESPACE).id("seed").build();
        RunContext runContext = runContextFactory.of(flow, Map.of());
        String cacheKey = "zoom-token" + Integer.toHexString("test-account:test-client".hashCode());
        runContext.namespaceKv(NAMESPACE).put(
            cacheKey,
            new KVValueAndMetadata(new KVMetadata(null, Duration.ofHours(1)), "test-access-token"),
            true
        );
    }

    @BeforeEach
    void reset() {
        FakeZoomController.lastAuthorizationHeader = null;
        FakeZoomController.lastMessageBody = null;
    }

    private Execution runAndCaptureExecution(String triggeringFlowId, String notificationFlowId) throws Exception {
        Flow flow = flowRepository.findById(MAIN_TENANT, NAMESPACE, triggeringFlowId).orElseThrow();

        Execution execution = runnerUtils.runOne(
            flow,
            (f, e) -> Map.of("url", embeddedServer.getURL().toString())
        );

        Execution triggered = runnerUtils.awaitFlowExecution(
            e -> e.getTrigger() != null && execution.getId().equals(e.getTrigger().getVariables().get("executionId")),
            MAIN_TENANT,
            NAMESPACE,
            notificationFlowId,
            Duration.ofSeconds(30)
        );
        assertThat(triggered, notNullValue());
        assertThat(triggered.getTrigger().getVariables().get("executionId"), is(execution.getId()));

        return execution;
    }

    private String waitForMessage(String executionId) throws Exception {
        Supplier<String> supplier = () -> {
            var body = FakeZoomController.lastMessageBody;
            if (body == null) {
                return null;
            }
            String message = (String) body.get("message");
            return message != null && message.contains(executionId) ? message : null;
        };
        try {
            return Await.until(supplier::get, Duration.ofMillis(100), Duration.ofSeconds(10));
        } catch (TimeoutException e) {
            throw new AssertionError("No message containing " + executionId + ". Last body received: " + FakeZoomController.lastMessageBody);
        }
    }

    @Test
    void failedFlow() throws Exception {
        Execution execution = runAndCaptureExecution("main-flow-that-fails", "zoom");

        String message = waitForMessage(execution.getId());

        assertThat(message, containsString("Failed on task `failed`"));
        assertThat(message, containsString("Env: DEV"));
        assertThat(message, containsString("Cloud: GCP"));
        assertThat(message, containsString("Final task ID: failed"));
        assertThat(message, containsString("Details: https://mysuperhost.com/kestra/ui"));
        assertThat(message, containsString("myCustomMessage"));
        assertThat(FakeZoomController.lastAuthorizationHeader, equalTo("Bearer test-access-token"));
        assertThat(FakeZoomController.lastMessageBody.get("to_channel"), equalTo("test-channel"));
    }

    @Test
    void successfulFlowShowsLastTaskId() throws Exception {
        Execution execution = runAndCaptureExecution("main-flow-that-succeeds", "zoom-successful");

        String message = waitForMessage(execution.getId());

        assertThat(message, containsString("Succeeded after"));
        assertThat(message, not(containsString("Failed on task")));
        assertThat(message, containsString("Final task ID: success"));
        assertThat(message, containsString("Details: https://mysuperhost.com/kestra/ui"));
    }
}