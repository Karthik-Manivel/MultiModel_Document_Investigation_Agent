package com.documind.model.investigation;

import java.time.Instant;

public record InvestigationEvent(Instant timestamp, String message) {
}
