package com.Hotel.Module_HoTro.entity;

import java.time.Instant;
import java.util.Map;

public record SupportReply(long id, long requestId, String message, Instant createdAt) {
    public record Draft(String message) {
        public String normalized() {
            if (message == null || message.isBlank()) {
                throw new SupportRequest.SupportException(400, "INVALID_SUPPORT_REPLY",
                        "A reply message is required.", Map.of("message", "Message is required."), null);
            }
            return message.strip();
        }
    }
}
