package dev.jesusmarentes.accountpulse.event;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** A valid Event, as defined in docs/adr/0004-event-contract.md. */
public record Event(UUID eventId, String name, Instant occurredAt, String userId, String accountId,
		JsonNode properties) {
}
