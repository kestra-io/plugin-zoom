package io.kestra.plugin.zoom;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.kestra.core.http.HttpRequest;
import io.kestra.core.models.annotations.PluginProperty;
import io.kestra.core.models.property.Property;
import io.kestra.core.runners.RunContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@SuperBuilder
@ToString
@EqualsAndHashCode
@Getter
@NoArgsConstructor
public abstract class ZoomTemplate extends AbstractZoomConnection {

    @Schema(
        title = "Zoom User ID",
        description = "The Zoom user ID associated with the chat"
    )
    @PluginProperty(group = "main")
    @NotNull
    private Property<String> userId;

    @Schema(
        title = "Channel",
        description = "The Zoom channel ID to send the message to"
    )
    @PluginProperty(group = "main")
    private Property<String> channel;

    @Schema(
        title = "Recipient Contact",
        description = "The email address of the user to send the message to"
    )
    @PluginProperty(group = "main")
    private Property<String> toContact;

    protected String renderTemplate(RunContext runContext, String templateUri, Map<String, Object> variables) throws Exception {
        try (var in = this.getClass().getClassLoader().getResourceAsStream(templateUri)) {
            if (in == null) {
                throw new IllegalArgumentException("Template not found on classpath: " + templateUri);
            }
            String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return runContext.render(template, variables);
        }
    }

    protected String send(RunContext runContext, String message) throws Exception {
        String userId = runContext.render(this.userId)
            .as(String.class)
            .orElseThrow(() -> new IllegalArgumentException("'userId' is required"));
        String channel = runContext.render(this.channel).as(String.class).orElse(null);
        String toContact = runContext.render(this.toContact).as(String.class).orElse(null);

        if ((channel == null || channel.isBlank()) == (toContact == null || toContact.isBlank())) {
            throw new IllegalArgumentException("Exactly one of 'channel' or 'toContact' must be provided");
        }

        Map<String, Object> body = (channel != null && !channel.isBlank())
            ? Map.of("message", message, "to_channel", channel)
            : Map.of("message", message, "to_contact", toContact);

        String url = getBaseUrl(runContext) + "chat/users/" + URLEncoder.encode(userId, StandardCharsets.UTF_8) + "/messages";

        HttpRequest request = createAuthenticatedRequest(runContext, "POST", url, HttpRequest.JsonRequestBody.of(body));
        var response = execute(runContext, request, SendMessageResponse.class);

        var responseBody = response.getBody();
        var messageId = responseBody != null ? responseBody.id() : null;
        if (messageId == null) {
            runContext.logger().warn("Zoom accepted the message but its response did not contain a message id; 'messageId' output will be empty");
        }
        return messageId;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SendMessageResponse(String id) {}
}