package no.rutebanken.nabu.repository;

import java.time.Instant;

public record JobEventSummary(String correlationId, Long providerId, String referential, String action, String type, Instant lastEventTime) {
}
