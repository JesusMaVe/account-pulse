package dev.jesusmarentes.accountpulse.event;

import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** What travels through Kafka: an Event plus the Workspace that its key identified. */
public record EventMessage(UUID workspaceId, Event event) {

	private static final JsonMapper JSON = JsonMapper.shared();

	/** Keeps the Events of one End User in order, within the same partition. */
	public String key() {
		return workspaceId + ":" + event.userId();
	}

	public byte[] toBytes() {
		ObjectNode eventNode = JSON.createObjectNode()
				.put("event_id", event.eventId().toString())
				.put("name", event.name())
				.put("occurred_at", event.occurredAt().toString())
				.put("user_id", event.userId())
				.put("account_id", event.accountId());
		eventNode.set("properties", event.properties());
		ObjectNode message = JSON.createObjectNode().put("workspace_id", workspaceId.toString());
		message.set("event", eventNode);
		return JSON.writeValueAsBytes(message);
	}

	public static EventMessage fromBytes(byte[] bytes) {
		JsonNode node;
		try {
			node = bytes == null ? null : JSON.readTree(bytes);
		}
		catch (JacksonException e) {
			throw new InvalidEventException("malformed_json", "The message is not valid JSON");
		}
		if (node == null || !node.isObject() || !node.path("workspace_id").isString() || node.get("event") == null) {
			throw new InvalidEventException("malformed_message", "The message must have workspace_id and event");
		}
		UUID workspaceId;
		try {
			workspaceId = UUID.fromString(node.get("workspace_id").stringValue());
		}
		catch (IllegalArgumentException e) {
			throw new InvalidEventException("malformed_message", "workspace_id must be a UUID");
		}
		return new EventMessage(workspaceId, EventParser.parse(node.get("event")));
	}
}
