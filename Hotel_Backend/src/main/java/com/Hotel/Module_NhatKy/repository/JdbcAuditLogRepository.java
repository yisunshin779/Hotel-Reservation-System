package com.Hotel.Module_NhatKy.repository;

import com.Hotel.Module_NhatKy.entity.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.sql.Timestamp;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAuditLogRepository implements AuditLogRepository {
    private static final String HISTORY="""
        WITH history AS (
          SELECT 'business:'||a.id AS id,a.recorded_at,a.actor_id::text AS actor_id,u.full_name AS actor_name,
            a.action,a.entity_name,a.entity_id::text AS entity_id,host(a.ip) AS ip,a.before_data,a.after_data
          FROM hotel.audit_logs a LEFT JOIN hotel.users u ON u.id=a.actor_id
          UNION ALL
          SELECT 'account:'||a.id,a.recorded_at,a.actor_account_id::text,u.ho_ten,
            a.action,'account',a.target_account_id::text,host(a.ip),a.before_data,a.after_data
          FROM hotel.account_audit_logs a LEFT JOIN hotel.account u ON u.id=a.actor_account_id
        )
        """;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcAuditLogRepository(NamedParameterJdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private RowMapper<AuditLog> mapper(){return (rs,row)->{
        try{return new AuditLog(rs.getString("id"),rs.getTimestamp("recorded_at").toInstant(),rs.getString("actor_id"),
            rs.getString("actor_name"),rs.getString("action"),rs.getString("entity_name"),rs.getString("entity_id"),rs.getString("ip"),
            rs.getString("before_data")==null?null:json.readTree(rs.getString("before_data")),
            rs.getString("after_data")==null?null:json.readTree(rs.getString("after_data")));}
        catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new java.sql.SQLException("Invalid audit JSON",ex);}
    };}
    private Map<String,Object> parameters(LogFilter f){
        var p=new HashMap<String,Object>();p.put("from",Timestamp.from(f.from()));p.put("to",Timestamp.from(f.to()));
        if(f.actorId()!=null)p.put("actor",f.actorId());if(f.action()!=null)p.put("action",f.action());if(f.entity()!=null)p.put("entity",f.entity());return p;
    }
    private String where(LogFilter f){return " WHERE recorded_at>=:from AND recorded_at<=:to"
        +(f.actorId()==null?"":" AND actor_id=:actor")+(f.action()==null?"":" AND action=:action")+(f.entity()==null?"":" AND entity_name=:entity");}
    public long count(LogFilter f){return jdbc.queryForObject(HISTORY+"SELECT count(*) FROM history"+where(f),parameters(f),Long.class);}
    public List<AuditLog> find(LogFilter f,Integer limit,long offset){
        var p=parameters(f);p.put("offset",offset);if(limit!=null)p.put("limit",limit);
        return jdbc.query(HISTORY+"SELECT * FROM history"+where(f)+" ORDER BY recorded_at DESC,id DESC"+(limit==null?"":" LIMIT :limit OFFSET :offset"),p,mapper());
    }
    public Optional<AuditLog> detail(String id){return jdbc.query(HISTORY+"SELECT * FROM history WHERE id=:id",Map.of("id",id),mapper()).stream().findFirst();}
}
