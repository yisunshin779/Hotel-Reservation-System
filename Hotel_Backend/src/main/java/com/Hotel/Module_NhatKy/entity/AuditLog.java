package com.Hotel.Module_NhatKy.entity;

import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;

public record AuditLog(String id, Instant timestamp, String actorId, String actorName,
        String action, String entity, String entityId, String ip, JsonNode before, JsonNode after) {}
