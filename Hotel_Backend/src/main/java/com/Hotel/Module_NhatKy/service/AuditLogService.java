package com.Hotel.Module_NhatKy.service;

import com.Hotel.Module_NhatKy.entity.*;
import com.Hotel.Module_NhatKy.repository.AuditLogRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.text.Normalizer;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogService {
    public record Summary(String id,Instant timestamp,String actorId,String actorName,String action,String entity,String entityId,String ip){}
    public record Page(List<Summary> items,int page,int limit,long total,String message){}
    private final AuditLogRepository logs;
    private final ManagementIdentityRepository identities;
    public AuditLogService(AuditLogRepository logs,ManagementIdentityRepository identities){this.logs=logs;this.identities=identities;}
    private void authorize(String email,JwtTokenProvider.Session session){identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private static String text(String s,int max){if(s==null||s.isBlank())return null;s=s.strip();if(s.length()>max)throw new AuditReadException(400,"Bộ lọc quá dài.");return s;}
    private LogFilter validate(LogFilter f){
        if(f==null||f.from()==null||f.to()==null||f.from().isAfter(f.to()))throw new AuditReadException(400,"Khoảng thời gian không hợp lệ.");
        return new LogFilter(f.from(),f.to(),text(f.actorId(),64),text(f.action(),100),text(f.entity(),80));
    }
    private Summary summary(AuditLog l){return new Summary(l.id(),l.timestamp(),l.actorId(),l.actorName(),l.action(),l.entity(),l.entityId(),l.ip());}
    @Transactional public Page list(LogFilter filter,int page,int limit,String email,JwtTokenProvider.Session session){
        authorize(email,session);var f=validate(filter);
        if(page<1||limit<1||limit>1000)throw new AuditReadException(400,"Trang phải từ 1; limit từ 1 đến 1000.");
        long total=logs.count(f);var items=logs.find(f,limit,((long)page-1)*limit).stream().map(this::summary).toList();
        return new Page(items,page,limit,total,items.isEmpty()?"Không có bản ghi phù hợp":"");
    }
    @Transactional public AuditLog detail(String id,String email,JwtTokenProvider.Session session){
        authorize(email,session);
        if(id==null||!id.matches("(business|account):[1-9][0-9]*"))throw new AuditReadException(400,"Mã bản ghi không hợp lệ.");
        var l=logs.detail(id).orElseThrow(()->new AuditReadException(404,"Không tìm thấy bản ghi nhật ký."));
        return new AuditLog(l.id(),l.timestamp(),l.actorId(),l.actorName(),l.action(),l.entity(),l.entityId(),l.ip(),mask(l.before()),mask(l.after()));
    }
    /** Apply recursively to a copy; history in the database remains unchanged. */
    public static JsonNode mask(JsonNode original){
        if(original==null)return null;JsonNode copy=original.deepCopy();redact(copy);return copy;
    }
    private static void redact(JsonNode node){
        if(node.isObject()){
            var names=new ArrayList<String>();node.fieldNames().forEachRemaining(names::add);
            for(String name:names){
                String key=Normalizer.normalize(name,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");
                if(key.contains("password")||key.contains("passwd")||key.contains("matkhau")||key.contains("card")||key.equals("pan")||key.contains("cvv")||key.contains("cvc")||key.contains("sothe")||key.contains("token")||key.contains("secret"))
                    ((ObjectNode)node).put(name,"[REDACTED]");
                else redact(node.get(name));
            }
        }else if(node.isArray())node.forEach(AuditLogService::redact);
    }
    private static String csv(String value){
        if(value==null)return "\"\"";
        String stripped=value.stripLeading();if(!stripped.isEmpty()&&"=+-@".indexOf(stripped.charAt(0))>=0)value="'"+value;
        return "\""+value.replace("\"","\"\"")+"\"";
    }
    @Transactional public byte[] export(LogFilter filter,String email,JwtTokenProvider.Session session){
        authorize(email,session);var f=validate(filter);
        var output=new StringBuilder("\uFEFFid,timestamp,actorId,actorName,action,entity,entityId,ip\r\n");
        for(var l:logs.find(f,null,0)){
            var values=Arrays.asList(l.id(),l.timestamp().toString(),l.actorId(),l.actorName(),l.action(),l.entity(),l.entityId(),l.ip());
            output.append(values.stream().map(AuditLogService::csv).collect(java.util.stream.Collectors.joining(","))).append("\r\n");
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }
}
