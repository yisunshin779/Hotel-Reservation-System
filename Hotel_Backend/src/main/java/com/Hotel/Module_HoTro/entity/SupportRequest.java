package com.Hotel.Module_HoTro.entity;

import java.time.Instant;
import java.util.Map;

public record SupportRequest(long id,String reservationCode,String type,String title,String content,String status,Instant createdAt,Instant resolvedAt) {
    public enum Type { SERVICE,PAYMENT,ROOM,OTHER }
    public void requireReopen(Instant now,String reason){
        if(reason==null||reason.isBlank())throw new SupportException(400,"REOPEN_REASON_REQUIRED","A reason is required to reopen the request.",Map.of("reason","Reason is required."),null);
        if(!"RESOLVED".equals(status)||resolvedAt==null)throw new SupportException(409,"SUPPORT_NOT_RESOLVED","Only a resolved request may be reopened.",Map.of(),null);
        if(now.isBefore(resolvedAt)||now.isAfter(resolvedAt.plus(7,java.time.temporal.ChronoUnit.DAYS)))
            throw new SupportException(409,"SUPPORT_REOPEN_WINDOW_CLOSED","Reopen within 7 days after resolution.",Map.of(),null);
    }
    public record Draft(Type type,String title,String content){
        public Draft normalized(){
            var errors=new java.util.LinkedHashMap<String,String>();
            if(type==null)errors.put("type","Select a support request type.");
            if(title==null||title.isBlank()||title.codePointCount(0,title.length())>180)errors.put("title","Title is required and must fit 180 characters.");
            if(content==null||content.isBlank())errors.put("content","Content is required.");
            if(!errors.isEmpty())throw new SupportException(400,"INVALID_SUPPORT_REQUEST","Invalid support request.",errors,null);
            return new Draft(type,title.strip(),content.strip());
        }
    }
    public static class SupportException extends RuntimeException {
        private final int status;private final String code;private final Map<String,String> errors;private final Long existingRequestId;
        public SupportException(int status,String code,String message,Map<String,String> errors,Long existingRequestId){super(message);this.status=status;this.code=code;this.errors=Map.copyOf(errors);this.existingRequestId=existingRequestId;}
        public int status(){return status;}public String code(){return code;}public Map<String,String> errors(){return errors;}public Long existingRequestId(){return existingRequestId;}
    }
}
