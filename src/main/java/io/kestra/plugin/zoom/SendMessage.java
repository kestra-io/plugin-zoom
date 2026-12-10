package io.kestra.plugin.zoom;

import io.kestra.core.models.property.Property;
import io.kestra.core.models.tasks.RunnableTask;
import io.kestra.core.runners.RunContext;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import io.kestra.core.models.annotations.Example;
import io.kestra.core.models.annotations.Plugin;
import jakarta.validation.constraints.NotNull;
import io.kestra.core.models.annotations.PluginProperty;

@SuperBuilder
@ToString
@EqualsAndHashCode
@Getter
@NoArgsConstructor
@Schema(
    title = "Send a Zoom Team Chat message",
    description = "Posts a message to a Zoom channel or a Zoom user via the Zoom Team Chat API."
)
@Plugin(
    examples = {
        @Example(
            title = "Notify a Zoom channel when a flow fails.",
            full = true,
            code = """
                id: unreliable_flow
                namespace: company.team

                tasks:
                  - id: fail
                    type: io.kestra.plugin.scripts.shell.Commands
                    runner: PROCESS
                    commands:
                      - exit 1

                errors:
                  - id: alert_on_failure
                    type: io.kestra.plugin.zoom.SendMessage
                    accountId: "{{ secret('ZOOM_ACCOUNT_ID') }}"
                    clientId: "{{ secret('ZOOM_CLIENT_ID') }}"
                    clientSecret: "{{ secret('ZOOM_CLIENT_SECRET') }}"
                    userId: "{{ secret('ZOOM_BOT_USER_ID') }}"
                    channel: "{{ secret('ZOOM_CHANNEL_ID') }}"
                    message: "Flow {{ flow.namespace }}.{{ flow.id }} failed."
                """
        ),
        @Example(
            title = "Notify a Zoom channel when a flow completes successfully and store the message ID in the KV store.",
            full = true,
            code = """
                id: notify_zoom_on_success
                namespace: company.team

                tasks:
                  - id: run_job
                    type: io.kestra.plugin.scripts.shell.Commands
                    runner: PROCESS
                    commands:
                      - echo "job done"

                  - id: send_notification
                    type: io.kestra.plugin.zoom.SendMessage
                    accountId: "{{ secret('ZOOM_ACCOUNT_ID') }}"
                    clientId: "{{ secret('ZOOM_CLIENT_ID') }}"
                    clientSecret: "{{ secret('ZOOM_CLIENT_SECRET') }}"
                    userId: "{{ secret('ZOOM_BOT_USER_ID') }}"
                    channel: "{{ secret('ZOOM_CHANNEL_ID') }}"
                    message: "Flow {{ flow.namespace }}.{{ flow.id }} completed successfully."

                  - id: store_message_id
                    type: io.kestra.plugin.core.kv.Set
                    key: last_zoom_message_id
                    value: "{{ outputs.send_notification.messageId }}"
                """
        )
    }
)
public class SendMessage extends ZoomTemplate implements RunnableTask<SendMessage.Output> {

    @Schema(
        title = "Message",
        description = "The message to send"
    )
    @PluginProperty(group = "main")
    @NotNull
    private Property<String> message;

    @Override
    public Output run(RunContext runContext) throws Exception {
        String message = runContext.render(this.message)
            .as(String.class)
            .orElseThrow(() -> new IllegalArgumentException("'message' is required"));

        return Output.builder()
            .messageId(send(runContext, message))
            .build();
    }

    @Builder
    @Getter
    public static class Output implements io.kestra.core.models.tasks.Output {
        @Schema(
            title = "The ID of the sent message",
            description = "UUID of the Zoom Team Chat message, as returned by the Zoom API. Can be used by downstream tasks to reply to, update, or delete the message."
        )
        private String messageId;
    }
}
