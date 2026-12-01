package com.Hotel.Module_NhatKy.entity;

import java.time.Instant;

public record LogFilter(Instant from, Instant to, String actorId, String action, String entity) {}
