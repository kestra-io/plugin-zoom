package io.kestra.plugin.zoom;

import io.kestra.core.models.annotations.Example;
import io.kestra.core.models.annotations.Plugin;
import io.kestra.core.models.annotations.PluginProperty;
import io.kestra.core.models.property.Property;
import io.kestra.core.models.tasks.RunnableTask;
import io.kestra.core.plugins.notifications.ExecutionInterface;
import io.kestra.core.plugins.notifications.ExecutionService;
import io.kestra.core.runners.RunContext;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.util.Map;

@SuperBuilder
@ToString
@EqualsAndHashCode
@Getter
@NoArgsConstructor
@Schema(
    title = "Send a Zoom Team Chat message with the execution information",
    description = """
        The message includes a link to the execution page in the UI, the execution ID, namespace, flow name, start date, duration, final status, and the last task ID.

        Use this task only in a flow that has a [Flow trigger](https://kestra.io/docs/administrator-guide/monitoring).
        Don't use it in `errors` tasks, because the current execution is still running there and its final state and duration are not available.
        For `errors` tasks, use the `io.kestra.plugin.zoom.SendMessage` task instead.
        """
)
@Plugin(
    examples = {
        @Example(
            title = "Send a Zoom notification on a failed flow execution.",
            full = true,
            code = """
                id: zoom_failure_alert
                namespace: company.monitoring

                tasks:
                  - id: send_zoom_alert
                    type: io.kestra.plugin.zoom.ZoomExecution
                    accountId: "{{ secret('ZOOM_ACCOUNT_ID') }}"
                    clientId: "{{ secret('ZOOM_CLIENT_ID') }}"
                    clientSecret: "{{ secret('ZOOM_CLIENT_SECRET') }}"
                    userId: "{{ secret('ZOOM_BOT_USER_ID') }}"
                    channel: "{{ secret('ZOOM_CHANNEL_ID') }}"
                    executionId: "{{ trigger.executionId }}"

                triggers:
                  - id: failed_prod_workflows
                    type: io.kestra.plugin.core.trigger.Flow
                    conditions:
                      - type: io.kestra.plugin.core.condition.ExecutionStatus
                        in:
                          - FAILED
                          - WARNING
                      - type: io.kestra.plugin.core.condition.ExecutionNamespace
                        namespace: prod
                        prefix: true
                """
        )
    }
)
public class ZoomExecution extends ZoomTemplate implements ExecutionInterface, RunnableTask<ZoomExecution.Output> {

    private static final String DEFAULT_TEMPLATE = "zoom-template.peb";

    @Schema(
        title = "The execution ID to use",
        description = "Defaults to the current execution. Set it to `{{ trigger.executionId }}` in a flow with a Flow trigger."
    )
    @Builder.Default
    @PluginProperty(group = "main")
    private final Property<String> executionId = Property.ofExpression("{{ execution.id }}");

    @Schema(
        title = "Custom fields to include in the message",
        description = "Extra key-value pairs added to the message."
    )
    @PluginProperty(group = "advanced")
    private Property<Map<String, Object>> customFields;

    @Schema(
        title = "Custom message to add to the notification",
        description = "Extra text added at the bottom of the message."
    )
    @PluginProperty(group = "advanced")
    private Property<String> customMessage;

    @Schema(
        title = "Template to use",
        description = "Classpath path of a Pebble template (`.peb` file) used to build the message. Defaults to `zoom-template.peb`."
    )
    @PluginProperty(group = "advanced")
    private Property<String> templateUri;

    @Override
    public Output run(RunContext runContext) throws Exception {
        var rTemplateUri = runContext.render(this.templateUri).as(String.class).filter(t -> !t.isBlank()).orElse(DEFAULT_TEMPLATE);
        var variables = ExecutionService.executionMap(runContext, this);

        var message = renderTemplate(runContext, rTemplateUri, variables);

        return Output.builder()
            .messageId(send(runContext, message))
            .build();
    }

    @Builder
    @Getter
    public static class Output implements io.kestra.core.models.tasks.Output {
        @Schema(
            title = "The ID of the sent message",
            description = "UUID of the Zoom Team Chat message, as returned by the Zoom API."
        )
        private String messageId;
    }
}