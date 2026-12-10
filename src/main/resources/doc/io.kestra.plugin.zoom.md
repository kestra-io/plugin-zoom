# How to use the Zoom plugin

Send messages and execution summaries to Zoom Team Chat channels or users via the Zoom Chat API.

## Authentication

Create a Server-to-Server OAuth app in the Zoom App Marketplace to get an
`accountId`, `clientId`, and `clientSecret`. Store `clientSecret` in a
[secret](https://kestra.io/docs/concepts/secret).

## Tasks

`SendMessage` sends a message as a step within a flow. The required `userId`
identifies the Zoom user associated with the chat. Set either `channel`
(to post to a channel) or `toContact` (to message a specific user by email),
but not both. The optional `baseUrl` property can be used to override the
default Zoom API base URL.

`ZoomExecution` sends a summary of a finished execution: namespace, flow,
execution ID, status, start date, duration, the failed task, and a link to the
execution in the Kestra UI. Use it in a flow with a
[Flow trigger](https://kestra.io/docs/administrator-guide/monitoring) and set
`executionId: "{{ trigger.executionId }}"`. Don't use it in an `errors` block,
because the current execution is still running there. Use `SendMessage` for
`errors` instead. It takes the same `userId`, `channel` or `toContact`, and
`baseUrl` properties as `SendMessage`. The optional `customMessage` and
`customFields` properties add extra text and key-value pairs to the message.