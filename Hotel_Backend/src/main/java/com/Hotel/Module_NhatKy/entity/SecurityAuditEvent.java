package com.Hotel.Module_NhatKy.entity;

import java.util.UUID;

/** Only explicitly allowed context fields cross the audit boundary, never request bodies or headers. */
public record SecurityAuditEvent(UUID actorAccountId,UUID targetAccountId,Long actorUserId,
        Action action,Method method,String ip,String resource,String httpMethod) {
    public enum Action { LOGIN_SUCCESS, LOGIN_FAILED, ACCESS_DENIED }
    public enum Method { LOCAL, GOOGLE, BASIC, BEARER, ANONYMOUS }
}
