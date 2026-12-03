package com.helpmepatch.api.dto;

import java.time.Instant;

public record RunSummaryDto(
    String id, String goal, String actor, String role, String via, String source,
    String status, String outcome, Instant createdAt, Instant updatedAt) {
}
