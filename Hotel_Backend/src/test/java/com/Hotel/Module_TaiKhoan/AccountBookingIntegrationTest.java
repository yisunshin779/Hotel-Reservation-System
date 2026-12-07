package com.Hotel.Module_TaiKhoan;

import java.time.Instant;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.Hotel.Module_DatPhong.dto.BookingRequestDTO;
import com.Hotel.Module_DatPhong.entity.RoomType;
import com.Hotel.Module_DatPhong.entity.BookingPlacement;
import com.Hotel.Module_DatPhong.entity.WalkInBooking;
import com.Hotel.Module_DatPhong.repository.ReservationRepository;
import com.Hotel.Module_DatPhong.repository.RoomTypeRepository;
import com.Hotel.Module_DatPhong.service.BookingService;
import com.Hotel.Module_TaiKhoan.entity.Account;
import com.Hotel.Module_TaiKhoan.entity.VerificationToken;
import com.Hotel.Module_TaiKhoan.repository.AccountRepository;
import com.Hotel.Module_TaiKhoan.repository.VerificationTokenRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_TaiKhoan.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true", "hotel.booking.canonical-enabled=true",
    "hotel.payment.expiry-enabled=false", "management.health.mail.enabled=false", "logging.level.root=WARN",
    "hotel.notifications.dispatch-enabled=false", "hotel.pricing.expiry-enabled=false", "hotel.maintenance.lifecycle-enabled=false"
})
@AutoConfigureMockMvc
class AccountBookingIntegrationTest {
    private static final EmbeddedPostgres PG = startPostgres();

    @MockBean JavaMailSender mail;
    @MockBean RedissonClient redis;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthService auth;
    @Autowired AccountRepository accounts;
    @Autowired VerificationTokenRepository tokens;
    @Autowired JwtTokenProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService booking;
    @Autowired RoomTypeRepository roomTypes;
    @Autowired ReservationRepository reservations;
    @Autowired com.Hotel.notification.NotificationDispatcher dispatcher;
    @Autowired com.Hotel.Module_TaiKhoan.service.AccountService accountService;
    @Autowired com.Hotel.Module_TaiKhoan.service.HotelCustomerProvisioning provisioning;
    @Autowired com.Hotel.Module_DatPhong.service.CanonicalBookingService canonical;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired org.springframework.context.ApplicationContext applicationContext;

    @Test
    void auditQueriesCombineSourcesMaskDetailsAndExportOnlyMatchingRows() throws Exception {
        long actor=fixtureUser("audit-reader@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("audit-reader-login@example.test",actor);
        registerAndVerify("audit-no-access@example.test");String guest=loginBearer("audit-no-access@example.test");
        UUID account=accounts.findByEmail("audit-no-access@example.test").orElseThrow().getId();
        long id=jdbc.queryForObject("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,ip,before_data,after_data,recorded_at)
            VALUES(?,'AUDIT_QUERY_FIXTURE','reservations',42,'127.0.0.1',
                '{"nested":[{"password":"hidden-old","cardNumber":"4111111111111111"}],"status":"old"}'::jsonb,
                '{"token":"hidden-token","status":"new"}'::jsonb,'2026-01-15T10:00:00Z') RETURNING id
            """,Long.class,actor);
        long accountLog=jdbc.queryForObject("""
            INSERT INTO hotel.account_audit_logs(target_account_id,action,after_data,recorded_at)
            VALUES(?,'AUDIT_QUERY_FIXTURE','{"cvv":"123","ok":true}'::jsonb,'2026-01-15T11:00:00Z') RETURNING id
            """,Long.class,account);
        long before=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        String url="/api/v1/management/audit-logs";
        mvc.perform(get(url).header("Authorization",guest).param("from","2026-01-15T00:00:00Z").param("to","2026-01-16T00:00:00Z"))
            .andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization",admin).param("from","2026-01-15T00:00:00Z").param("to","2026-01-16T00:00:00Z")
            .param("action","AUDIT_QUERY_FIXTURE").param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].id").value("account:"+accountLog))
            .andExpect(jsonPath("$.items[0].after").doesNotExist());
        mvc.perform(get(url).header("Authorization",admin).param("from","2026-01-15T00:00:00Z").param("to","2026-01-16T00:00:00Z")
            .param("actorId",Long.toString(actor)).param("entity","reservations").param("action","AUDIT_QUERY_FIXTURE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].ip").value("127.0.0.1"));
        mvc.perform(get(url+"/business:"+id).header("Authorization",admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.before.nested[0].password").value("[REDACTED]"))
            .andExpect(jsonPath("$.before.nested[0].cardNumber").value("[REDACTED]"))
            .andExpect(jsonPath("$.after.token").value("[REDACTED]")).andExpect(jsonPath("$.after.status").value("new"));
        mvc.perform(get(url+"/account:"+accountLog).header("Authorization",admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.after.cvv").value("[REDACTED]"));
        String csv=mvc.perform(get(url+"/export").header("Authorization",admin).param("from","2026-01-15T00:00:00Z").param("to","2026-01-16T00:00:00Z")
            .param("actorId",Long.toString(actor)).param("action","AUDIT_QUERY_FIXTURE"))
            .andExpect(status().isOk()).andExpect(header().string("Content-Type","text/csv; charset=UTF-8"))
            .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("business:"+id));assertFalse(csv.contains("account:"+accountLog));assertFalse(csv.contains("hidden-old"));assertFalse(csv.contains("4111111111111111"));
        mvc.perform(get(url).header("Authorization",admin).param("from","2026-01-16T00:00:00Z").param("to","2026-01-15T00:00:00Z"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(url+"/business:999999999").header("Authorization",admin)).andExpect(status().isNotFound());
        mvc.perform(get(url).header("Authorization",admin).param("from","2026-01-15T00:00:00Z").param("to","2026-01-16T00:00:00Z")
            .param("action","NOT_PRESENT")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals("hidden-old",jdbc.queryForObject("SELECT before_data#>>'{nested,0,password}' FROM hotel.audit_logs WHERE id=?",String.class,id));
    }

    @Test
    void bothAuditHistoriesRejectMutationAndTruncation(){
        for(String table:List.of("audit_logs","account_audit_logs")){
            for(String statement:List.of("UPDATE hotel."+table+" SET action=action", "DELETE FROM hotel."+table, "TRUNCATE hotel."+table)){
                var ex=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.execute(statement));
                assertTrue(ex.getMostSpecificCause() instanceof java.sql.SQLException);
                assertEquals("55000",((java.sql.SQLException)ex.getMostSpecificCause()).getSQLState());
            }
        }
    }

    @Test
    void localLoginAuditSurvivesRejectionWithoutStoringPasswordsOrInventingActors() throws Exception {
        registerAndVerify("security-local@example.test");
        UUID target=accounts.findByEmail("security-local@example.test").orElseThrow().getId();
        Account locked=account("security-locked@example.test","ROLE_USER","BI_KHOA");
        String ip="203.0.113.41",url="/api/v1/auth/login";
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr(ip);return r;};
        mvc.perform(post(url).with(remote).header("X-Forwarded-For","198.51.100.99").contentType("application/json")
            .content("{\"email\":\"security-local@example.test\",\"matKhau\":\"SampleOnly123\"}")).andExpect(status().isOk());
        mvc.perform(post(url).with(remote).contentType("application/json")
            .content("{\"email\":\"security-local@example.test\",\"matKhau\":\"WrongSample456\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(url).with(remote).contentType("application/json")
            .content("{\"email\":\"security-unknown@example.test\",\"matKhau\":\"UnknownSample789\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(url).with(remote).contentType("application/json").content("{}" )).andExpect(status().isBadRequest());
        mvc.perform(post(url).with(remote).contentType("application/json")
            .content("{\"email\":\"security-locked@example.test\",\"matKhau\":\"LockedSample789\"}")).andExpect(status().isBadRequest());
        var rows=jdbc.queryForList("SELECT actor_account_id,target_account_id,action,host(ip) AS ip,after_data::text AS payload FROM hotel.account_audit_logs WHERE ip=CAST(? AS inet) ORDER BY id",ip);
        assertEquals(5,rows.size());assertEquals("LOGIN_SUCCESS",rows.get(0).get("action"));
        assertEquals(target,rows.get(0).get("actor_account_id"));assertEquals(target,rows.get(0).get("target_account_id"));
        assertEquals(target,rows.get(1).get("target_account_id"));
        assertNull(rows.get(2).get("target_account_id"));assertNull(rows.get(3).get("target_account_id"));
        assertEquals(locked.getId(),rows.get(4).get("target_account_id"));
        for(int n=1;n<rows.size();n++){assertNull(rows.get(n).get("actor_account_id"));assertEquals("LOGIN_FAILED",rows.get(n).get("action"));}
        for(var row:rows){assertEquals(ip,row.get("ip"));String payload=row.get("payload").toString();
            assertFalse(payload.contains("Sample"));assertFalse(payload.contains("matKhau"));assertFalse(payload.contains("security-local@"));}
        assertEquals(1,accounts.findById(target).orElseThrow().getSoLanDangNhapSai());
        assertEquals("BI_KHOA",accounts.findById(locked.getId()).orElseThrow().getTrangThai());
    }

    @Test
    void googleLoginAuditRecordsOnlyVerifiedIdentityAndNeverIdTokens() throws Exception {
        GoogleIdTokenVerifier verifier=mock(GoogleIdTokenVerifier.class);ReflectionTestUtils.setField(auth,"googleVerifier",verifier);
        String ip="203.0.113.42";
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr(ip);return r;};
        try{
            googleToken(verifier,"SyntheticGoogleCredential","security-google-subject","security-google@example.test");
            mvc.perform(post("/api/v1/auth/google").with(remote).contentType("application/json")
                .content("{\"idToken\":\"SyntheticGoogleCredential\"}")).andExpect(status().isOk());
            mvc.perform(post("/api/v1/auth/google").with(remote).contentType("application/json")
                .content("{\"idToken\":\"InvalidGoogleCredential\"}")).andExpect(status().isBadRequest());
            UUID id=accounts.findByEmail("security-google@example.test").orElseThrow().getId();
            var rows=jdbc.queryForList("SELECT actor_account_id,target_account_id,action,after_data::text AS payload FROM hotel.account_audit_logs WHERE ip=CAST(? AS inet) ORDER BY id",ip);
            assertEquals(2,rows.size());assertEquals(id,rows.get(0).get("actor_account_id"));assertEquals(id,rows.get(0).get("target_account_id"));
            assertEquals("LOGIN_SUCCESS",rows.get(0).get("action"));assertEquals("LOGIN_FAILED",rows.get(1).get("action"));
            assertNull(rows.get(1).get("actor_account_id"));assertNull(rows.get(1).get("target_account_id"));
            for(var row:rows){assertFalse(row.get("payload").toString().contains("Credential"));assertTrue(row.get("payload").toString().contains("GOOGLE"));}
        }finally{ReflectionTestUtils.setField(auth,"googleVerifier",null);}
    }

    @Test
    void securityChainsAuditDeniedAccessAndBasicAuthenticationWithoutLoggingHeaders() throws Exception {
        Account user=account("security-denied@example.test","ROLE_USER","DA_KICH_HOAT");
        String ip="203.0.113.43";
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr(ip);return r;};
        mvc.perform(get("/api/v1/admin/accounts").with(remote).header("Authorization",bearer(user)))
            .andExpect(status().isForbidden());
        String hash=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("BasicSample123");
        long staff=fixtureUser("security-reception@example.test",hash,role("RECEPTIONIST"),null);
        String reception=linkedBearer("security-reception-login@example.test",staff);
        UUID account=jwt.readAccountId(reception.substring(7));
        mvc.perform(get("/api/v1/management/branches").with(remote).header("Authorization",reception)).andExpect(status().isForbidden());
        long admin=fixtureUser("security-basic-admin@example.test",hash,role("ADMIN"),null);
        String valid="Basic "+java.util.Base64.getEncoder().encodeToString("security-basic-admin@example.test:BasicSample123".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String invalid="Basic "+java.util.Base64.getEncoder().encodeToString("security-basic-admin@example.test:BadBasicSecret".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(get("/api/v1/management/branches").with(remote).header("Authorization",valid)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/management/branches").with(remote).header("Authorization",invalid)).andExpect(status().isUnauthorized());
        var events=jdbc.queryForList("SELECT actor_account_id,target_account_id,after_data::text AS payload FROM hotel.account_audit_logs WHERE ip=CAST(? AS inet) AND action='ACCESS_DENIED' ORDER BY id",ip);
        assertEquals(2,events.size());assertEquals(user.getId(),events.get(0).get("actor_account_id"));assertEquals(account,events.get(1).get("actor_account_id"));
        assertTrue(events.get(0).get("payload").toString().contains("/api/v1/admin/**"));
        assertTrue(events.get(1).get("payload").toString().contains("/api/v1/management/**"));
        var basicEvents=jdbc.queryForList("SELECT actor_id,action,after_data::text AS payload FROM hotel.audit_logs WHERE ip=CAST(? AS inet) AND entity_name='authentication' ORDER BY id",ip);
        assertEquals(2,basicEvents.size());assertEquals(admin,((Number)basicEvents.get(0).get("actor_id")).longValue());
        assertNull(basicEvents.get(1).get("actor_id"));assertEquals("LOGIN_SUCCESS",basicEvents.get(0).get("action"));assertEquals("LOGIN_FAILED",basicEvents.get(1).get("action"));
        for(var row:basicEvents){assertFalse(row.get("payload").toString().contains("BasicSample123"));assertFalse(row.get("payload").toString().contains(valid));}
    }

    @Test
    void resetRollsBackPasswordTokenRevocationAndNoticeIfItsAuditCannotBeStored() throws Exception {
        registerAndVerify("audit-password-rollback@example.test");
        Account account=accounts.findByEmail("audit-password-rollback@example.test").orElseThrow();
        auth.forgotPassword(account.getEmail());String link=resetLinks(account.getId()).get(0);
        long queued=jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?",Long.class,account.getId());
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_reset_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects password reset audit'; END; $$;
            CREATE TRIGGER reject_reset_audit_fixture BEFORE INSERT ON hotel.account_audit_logs
                FOR EACH ROW WHEN (NEW.action='PASSWORD_RESET') EXECUTE FUNCTION hotel.reject_reset_audit_fixture();
            """);
        try{assertThrows(org.springframework.dao.DataAccessException.class,()->auth.resetPassword(resetRequest(link,"ResetSample789")));}
        finally{jdbc.execute("DROP TRIGGER reject_reset_audit_fixture ON hotel.account_audit_logs; DROP FUNCTION hotel.reject_reset_audit_fixture()");}
        Account unchanged=accounts.findById(account.getId()).orElseThrow();
        assertEquals(account.getMatKhau(),unchanged.getMatKhau());assertEquals(account.getTokenVersion(),unchanged.getTokenVersion());
        assertEquals(List.of(link),resetLinks(account.getId()));
        assertEquals(queued,jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?",Long.class,account.getId()));
    }

    private com.fasterxml.jackson.databind.node.ObjectNode promotionData(String code,long room){
        var d=json.createObjectNode().put("code",code).put("name","Managed promotion").put("kind","PERCENT").put("amount",25)
            .put("startsAt",Instant.now().minusSeconds(86400).toString()).put("endsAt",Instant.now().plusSeconds(86400).toString())
            .put("maxUses",10).put("perCustomerLimit",2);
        d.putObject("condition").put("minOrder",0).put("minNights",1).putArray("roomTypeIds").add(room);return d;
    }

    @Test
    void promotionManagementEnforcesUsedRestrictionsAndPreservesBookedDiscounts() throws Exception {
        long[] fixture=stayFixture("Promotion management",3);
        long actor=fixtureUser("promotion-admin@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("promotion-admin-login@example.test",actor);
        registerAndVerify("promotion-managed-guest@example.test");String guest=loginBearer("promotion-managed-guest@example.test");
        String url="/api/v1/management/promotions";var data=promotionData("MANAGE-"+UUID.randomUUID().toString().substring(0,12),fixture[1]);
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(data.toString())).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.code").exists()).andExpect(jsonPath("$.errors.amount").exists());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(data.deepCopy().put("amount",101).toString()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.amount").exists());
        var unsupported=data.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)unsupported.get("condition")).put("customerScope","UNSUPPORTED_AUDIENCE");
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(unsupported.toString()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors['condition.customerScope']").exists());
        long id=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(data.toString()))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE")).andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(data.toString()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.code").exists());
        UUID guestId=accounts.findByEmail("promotion-managed-guest@example.test").orElseThrow().getId();
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.account_user_links l JOIN hotel.customers c ON c.user_id=l.user_id WHERE l.account_id=?",Long.class,guestId);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        long reservation=jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?,false,'ONLINE',?)",
            Long.class,customer,fixture[0],from,from.plusDays(2),fixture[1],"PROMO-BOOK-"+UUID.randomUUID().toString().substring(0,16),data.path("code").asText());
        assertEquals(50,jdbc.queryForObject("SELECT discount_amount::integer FROM hotel.reservations WHERE id=?",Integer.class,reservation));
        mvc.perform(get(url+"/"+id).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.uses").value(1)).andExpect(jsonPath("$.historicalUses").value(1));
        var altered=data.deepCopy().put("amount",30);
        mvc.perform(put(url+"/"+id).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(Map.of("expectedVersion",0,"data",altered))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USED_PROMOTION_RESTRICTED")).andExpect(jsonPath("$.errors.amount").exists());
        var extended=data.deepCopy().put("endsAt",Instant.now().plusSeconds(172800).toString()).put("maxUses",20);
        mvc.perform(put(url+"/"+id).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(Map.of("expectedVersion",0,"data",extended))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.data.maxUses").value(20));
        mvc.perform(put(url+"/"+id+"/status").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1,\"status\":\"SUSPENDED\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        var draft=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(2),2,List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1)));
        mvc.perform(post("/api/v1/bookings/promotion-preview").header("Authorization",guest).contentType("application/json")
            .content(json.writeValueAsString(Map.of("draft",draft,"promotionCode",data.path("code").asText()))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.promotion.code").value("PROMOTION_INACTIVE"));
        assertEquals(50,jdbc.queryForObject("SELECT discount_amount::integer FROM hotel.reservations WHERE id=?",Integer.class,reservation));
        jdbc.update("UPDATE hotel.promotion_usages SET reversed_at=clock_timestamp() WHERE promotion_id=?",id);
        mvc.perform(get(url+"/"+id).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.uses").value(0)).andExpect(jsonPath("$.historicalUses").value(1));
        mvc.perform(delete(url+"/"+id).header("Authorization",admin).param("expectedVersion","2"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMOTION_ALREADY_USED"));
        mvc.perform(put(url+"/"+id+"/status").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0,\"status\":\"ACTIVE\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_PROMOTION_VERSION"));
        mvc.perform(put(url+"/"+id+"/status").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":2,\"status\":\"ACTIVE\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        var unused=data.deepCopy().put("code","UNUSED-"+UUID.randomUUID().toString().substring(0,12));
        long never=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(unused.toString()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(put(url+"/"+never).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(Map.of("expectedVersion",0,"data",unused.deepCopy().put("amount",35)))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.amount").value(35));
        mvc.perform(delete(url+"/"+never).header("Authorization",admin).param("expectedVersion","1")).andExpect(status().isNoContent());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.promotions WHERE id=?",Integer.class,never));
        assertEquals(4,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='promotions' AND entity_id=? AND actor_id=? AND ip IS NOT NULL",Integer.class,id,actor));
    }

    @Test
    void promotionEditWaitsForBookingAndThenAppliesTheUsedRestriction() throws Exception {
        long[] fixture=stayFixture("Promotion usage race",2);
        String admin=linkedBearer("promotion-race-admin-login@example.test",fixtureUser("promotion-race-admin@example.test","!",role("ADMIN"),null));
        registerAndVerify("promotion-race-guest@example.test");
        UUID account=accounts.findByEmail("promotion-race-guest@example.test").orElseThrow().getId();
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.account_user_links l JOIN hotel.customers c ON c.user_id=l.user_id WHERE l.account_id=?",Long.class,account);
        var data=promotionData("RACE-"+UUID.randomUUID().toString().substring(0,12),fixture[1]);String url="/api/v1/management/promotions";
        long id=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(data.toString()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        var locked=new CountDownLatch(1);var finishBooking=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
        try{
            var booking=workers.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(s->{
                jdbc.queryForObject("SELECT id FROM hotel.promotions WHERE id=? FOR UPDATE",Long.class,id);locked.countDown();
                try{assertTrue(finishBooking.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}
                return jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?,false,'ONLINE',?)",
                    Long.class,customer,fixture[0],from,from.plusDays(2),fixture[1],"PROMO-RACE-"+UUID.randomUUID().toString().substring(0,16),data.path("code").asText());
            }));
            assertTrue(locked.await(10,TimeUnit.SECONDS));
            var edit=workers.submit(()->mvc.perform(put(url+"/"+id).header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(Map.of("expectedVersion",0,"data",data.deepCopy().put("amount",70))))).andReturn().getResponse());
            waitUntil("promotion edit did not wait for the booking lock","SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT id FROM hotel.promotions%'");
            finishBooking.countDown();long reservation=booking.get(15,TimeUnit.SECONDS);var response=edit.get(15,TimeUnit.SECONDS);
            assertEquals(409,response.getStatus());assertEquals("USED_PROMOTION_RESTRICTED",json.readTree(response.getContentAsString()).path("code").asText());
            assertEquals(25,jdbc.queryForObject("SELECT amount::integer FROM hotel.promotions WHERE id=?",Integer.class,id));
            assertEquals(50,jdbc.queryForObject("SELECT discount_amount::integer FROM hotel.reservations WHERE id=?",Integer.class,reservation));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='promotions' AND entity_id=? AND action='PROMOTION_UPDATED'",Integer.class,id));
        }finally{finishBooking.countDown();workers.shutdownNow();}
    }

    private String seasonalData(String name,LocalDate from,LocalDate to,int price,int priority)throws Exception {
        return json.writeValueAsString(Map.of("name",name,"startsOn",from,"endsOn",to,"nightlyPrice",price,"priority",priority));
    }

    @Test
    void seasonalPricesSupportSingleDaysPriorityCalendarAndImmutableBookedRates() throws Exception {
        long[] fixture=stayFixture("Seasonal price management",4);
        long actor=fixtureUser("seasonal-admin@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("seasonal-admin-login@example.test",actor);
        registerAndVerify("seasonal-guest@example.test");String guest=loginBearer("seasonal-guest@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusMonths(1).withDayOfMonth(5);
        String url="/api/v1/management/room-types/"+fixture[1]+"/seasonal-prices";
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(seasonalData("Low",from,from.plusDays(4),150,10)))
            .andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("Invalid",from,from.minusDays(1),0,10)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.endsOn").exists()).andExpect(jsonPath("$.errors.nightlyPrice").exists());
        long low=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("Low",from,from.plusDays(4),150,10)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        LocalDate holiday=from.plusDays(2);
        long high=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("One day holiday",holiday,holiday,250,20)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("Overlapping end",from.plusDays(4),from.plusDays(7),180,10)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_RULE_OVERLAP")).andExpect(jsonPath("$.conflicts[0].id").value(low));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("Adjacent",from.plusDays(5),from.plusDays(7),180,10)))
            .andExpect(status().isCreated());
        var calendar=json.readTree(mvc.perform(get(url+"/calendar").header("Authorization",admin).param("year",Integer.toString(from.getYear())).param("month",Integer.toString(from.getMonthValue())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.roomType.basePrice").value(100)).andReturn().getResponse().getContentAsString());
        assertEquals(java.time.YearMonth.from(from).lengthOfMonth(),calendar.path("nights").size());
        for(var night:calendar.path("nights")){
            var actual=jdbc.queryForObject("SELECT hotel.nightly_rate(?,?::date)",java.math.BigDecimal.class,fixture[1],night.path("date").asText());
            assertEquals(0,actual.compareTo(night.path("price").decimalValue()));
        }
        assertEquals(250,calendar.path("nights").get(holiday.getDayOfMonth()-1).path("price").asInt());
        assertEquals(100,calendar.path("nights").get(from.plusDays(8).getDayOfMonth()-1).path("price").asInt());
        String oldCode=guestHold(guest,fixture[1],from,from.plusDays(3));
        long old=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,oldCode);
        assertEquals(550,jdbc.queryForObject("SELECT room_subtotal::integer FROM hotel.reservations WHERE id=?",Integer.class,old));
        var replacement=json.readTree(mvc.perform(put(url+"/"+low).header("Authorization",admin).contentType("application/json")
            .content("{\"expectedVersion\":0,\"data\":"+seasonalData("Updated low",from,from.plusDays(4),175,10)+"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.replacesRuleId").value(low)).andReturn().getResponse().getContentAsString());
        assertNotEquals(low,replacement.path("id").asLong());
        assertEquals(150,jdbc.queryForObject("SELECT nightly_price::integer FROM hotel.pricing_rules WHERE id=? AND NOT active AND version=1",Integer.class,low));
        mvc.perform(put(url+"/"+low).header("Authorization",admin).contentType("application/json")
            .content("{\"expectedVersion\":1,\"data\":"+seasonalData("Retired history",from,from.plusDays(4),190,10)+"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_RULE_NOT_ACTIVE"));
        String newCode=guestHold(guest,fixture[1],from,from.plusDays(3));
        assertEquals(600,jdbc.queryForObject("SELECT room_subtotal::integer FROM hotel.reservations WHERE code=?",Integer.class,newCode));
        mvc.perform(post(url+"/"+high+"/stop").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        assertEquals(175,jdbc.queryForObject("SELECT hotel.nightly_rate(?,?::date)::integer",Integer.class,fixture[1],holiday));
        assertEquals(List.of(150,150,250),jdbc.queryForList("SELECT n.nightly_price::integer FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE d.reservation_id=? ORDER BY stay_date",Integer.class,old));
        assertEquals(550,jdbc.queryForObject("SELECT room_subtotal::integer FROM hotel.reservations WHERE id=?",Integer.class,old));
        mvc.perform(put(url+"/"+low).header("Authorization",admin).contentType("application/json")
            .content("{\"expectedVersion\":0,\"data\":"+seasonalData("Stale",from,from.plusDays(4),190,10)+"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_PRICE_RULE_VERSION"));
        mvc.perform(get(url+"/calendar").header("Authorization",admin).param("year",Integer.toString(from.getYear())).param("month","13"))
            .andExpect(status().isBadRequest());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='pricing_rules' AND entity_id=? AND action='SEASONAL_PRICE_REPLACED' AND actor_id=? AND ip IS NOT NULL",Integer.class,low,actor));
    }

    @Test
    void seasonalExpiryKeepsEndDateInclusiveAndPreservesHistoricalBookings() throws Exception {
        long[] fixture=stayFixture("Seasonal expiry",2);
        int offset=12-java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).getHour();
        String zone="Etc/GMT"+(offset>=0?"-":"+")+Math.abs(offset);
        jdbc.update("UPDATE hotel.branches SET timezone=? WHERE id=?",zone,fixture[0]);
        LocalDate today=LocalDate.now(java.time.ZoneId.of(zone));
        String admin=linkedBearer("seasonal-expiry-admin-login@example.test",fixtureUser("seasonal-expiry-admin@example.test","!",role("ADMIN"),null));
        registerAndVerify("seasonal-expiry-guest@example.test");
        UUID account=accounts.findByEmail("seasonal-expiry-guest@example.test").orElseThrow().getId();
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.account_user_links l JOIN hotel.customers c ON c.user_id=l.user_id WHERE l.account_id=?",Long.class,account);
        String url="/api/v1/management/room-types/"+fixture[1]+"/seasonal-prices";
        long past=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
            .content(seasonalData("Historical",today.minusDays(5),today.minusDays(2),200,10))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        long endingToday=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
            .content(seasonalData("Today inclusive",today,today,300,10))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        // Existing history was booked before its stay; the live booking API correctly rejects backdated bookings.
        long reservation=jdbc.queryForObject("""
            INSERT INTO hotel.reservations(customer_id,branch_id,check_in,check_out,code,status,room_subtotal,quoted_total,created_at)
            VALUES(?,?,?,?,?,'CONFIRMED',800,800,?) RETURNING id
            """,Long.class,customer,fixture[0],today.minusDays(5),today.minusDays(1),"PRICE-HISTORY-"+UUID.randomUUID().toString().substring(0,12),
            java.sql.Timestamp.from(today.minusDays(10).atStartOfDay(java.time.ZoneId.of(zone)).toInstant()));
        long detail=jdbc.queryForObject("INSERT INTO hotel.reservation_details(reservation_id,room_type_id,quantity,nightly_average,subtotal) VALUES(?,?,1,200,800) RETURNING id",Long.class,reservation,fixture[1]);
        jdbc.update("""
            INSERT INTO hotel.reservation_nights(reservation_detail_id,room_type_id,stay_date,quantity,nightly_price)
            SELECT ?,?,day::date,1,200 FROM generate_series(?::date,(?::date)-1,interval '1 day') day
            """,detail,fixture[1],today.minusDays(5),today.minusDays(1));
        var service=applicationContext.getBean(com.Hotel.Module_GiaPhong.service.PriceManagementService.class);
        assertTrue(service.expireDue()>=1);service.expireDue();
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.pricing_rules WHERE id=? AND NOT active AND expired_at IS NOT NULL AND version=1",Integer.class,past));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.pricing_rules WHERE id=? AND active AND expired_at IS NULL AND version=0",Integer.class,endingToday));
        assertEquals(800,jdbc.queryForObject("SELECT room_subtotal::integer FROM hotel.reservations WHERE id=?",Integer.class,reservation));
        assertEquals(List.of(200,200,200,200),jdbc.queryForList("SELECT n.nightly_price::integer FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE d.reservation_id=? ORDER BY stay_date",Integer.class,reservation));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='pricing_rules' AND entity_id=? AND action='SEASONAL_PRICE_EXPIRED' AND actor_id IS NULL",Integer.class,past));
    }

    @Test
    void seasonalOverlapsSerializeAndFailedReplacementRestoresTheOriginalRule() throws Exception {
        long[] fixture=stayFixture("Seasonal race",2);
        String email="seasonal-race-admin@example.test";
        String admin=linkedBearer("seasonal-race-admin-login@example.test",fixtureUser(email,"!",role("ADMIN"),null));
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
        String url="/api/v1/management/room-types/"+fixture[1]+"/seasonal-prices";
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        long id;java.math.BigDecimal original;
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>>();
            for(int n=0;n<2;n++){final int price=200+n*20;futures.add(workers.submit(()->{
                assertTrue(start.await(10,TimeUnit.SECONDS));
                return mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(seasonalData("Concurrent "+price,from,from.plusDays(2),price,7))).andReturn().getResponse();
            }));}
            start.countDown();var first=futures.get(0).get(15,TimeUnit.SECONDS);var second=futures.get(1).get(15,TimeUnit.SECONDS);
            assertEquals(Set.of(201,409),Set.of(first.getStatus(),second.getStatus()));
            var winner=first.getStatus()==201?first:second;var loser=first.getStatus()==409?first:second;
            var rule=json.readTree(winner.getContentAsString());id=rule.path("id").asLong();original=rule.path("data").path("nightlyPrice").decimalValue();
            assertEquals(id,json.readTree(loser.getContentAsString()).path("conflicts").get(0).path("id").asLong());
        }finally{start.countDown();workers.shutdownNow();}
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_price_replacement_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects replacement'; END; $$;
            CREATE TRIGGER reject_price_replacement_fixture BEFORE INSERT ON hotel.pricing_rules
              FOR EACH ROW WHEN (NEW.name='Reject replacement') EXECUTE FUNCTION hotel.reject_price_replacement_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_GiaPhong.service.PriceManagementService.class);
            var data=new com.Hotel.Module_GiaPhong.entity.PriceRuleData("Reject replacement",from,from.plusDays(2),new java.math.BigDecimal("250"),7);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.edit(fixture[1],id,0L,data,email,jwt.readSession(admin.substring(7)),null));
        }finally{jdbc.execute("DROP TRIGGER reject_price_replacement_fixture ON hotel.pricing_rules; DROP FUNCTION hotel.reject_price_replacement_fixture()");}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.pricing_rules WHERE id=? AND active AND version=0",Integer.class,id));
        assertEquals(0,original.compareTo(jdbc.queryForObject("SELECT nightly_price FROM hotel.pricing_rules WHERE id=?",java.math.BigDecimal.class,id)));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.pricing_rules WHERE replaces_rule_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='pricing_rules' AND entity_id=? AND action='SEASONAL_PRICE_REPLACED'",Integer.class,id));
    }

    private String maintenanceData(long room,LocalDate from,LocalDate through,String reason)throws Exception{
        return json.writeValueAsString(Map.of("roomId",room,"startsOn",from,"endsOn",through,"reason",reason));
    }
    private String maintenanceAdmin(String suffix){return linkedBearer(suffix+"-login@example.test",fixtureUser(suffix+"@example.test","!",role("ADMIN"),null));}

    @Test
    void maintenanceHonorsBranchScopeInclusiveDatesAndAllReservedInventory() throws Exception {
        long[] f=stayFixture("Maintenance validation",3),elsewhere=stayFixture("Other maintenance branch",1);
        String admin=maintenanceAdmin("maintenance-validation-admin");
        String staff=linkedBearer("maintenance-staff-login@example.test",fixtureUser("maintenance-staff@example.test","!",role("RECEPTIONIST"),f[0]));
        String other=linkedBearer("maintenance-other-login@example.test",fixtureUser("maintenance-other@example.test","!",role("RECEPTIONIST"),elsewhere[0]));
        registerAndVerify("maintenance-validation-guest@example.test");String guest=loginBearer("maintenance-validation-guest@example.test");
        LocalDate today=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")),day=today.plusDays(7);String url="/api/v1/maintenance/locks";
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(maintenanceData(f[2],day,day,"Repair"))).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",other).contentType("application/json").content(maintenanceData(f[2],day,day,"Repair")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("BRANCH_SCOPE_MISMATCH"));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(maintenanceData(f[2],day,day.minusDays(1)," ")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.endsOn").exists()).andExpect(jsonPath("$.errors.reason").exists());
        long period=json.readTree(mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(maintenanceData(f[2],day,day,"Single day repair")))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.endsOn").value(day.toString())).andReturn().getResponse().getContentAsString()).path("id").asLong();
        assertEquals(day.plusDays(1),jdbc.queryForObject("SELECT ends_on FROM hotel.room_maintenance WHERE id=?",java.sql.Date.class,period).toLocalDate());
        assertEquals(2,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
        assertEquals(3,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day.plusDays(1)));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(maintenanceData(f[2],day.minusDays(1),day,"Overlap")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MAINTENANCE_OVERLAP")).andExpect(jsonPath("$.conflicts[0].id").value(period));
        mvc.perform(get("/api/v1/maintenance/rooms/"+f[2]).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.periods[0].id").value(period));
        String code=guestHold(guest,f[1],today,today.plusDays(2));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        long detail=jdbc.queryForObject("SELECT id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,reservation);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",reservation);
        jdbc.update("INSERT INTO hotel.room_assignments(reservation_detail_id,room_type_id,room_id,assigned_at,arrival_at) VALUES(?,?,?,clock_timestamp(),clock_timestamp())",detail,f[1],f[3]);
        jdbc.update("UPDATE hotel.rooms SET occupancy='OCCUPIED',version=version+1 WHERE id=?",f[3]);
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(maintenanceData(f[3],today,today,"Occupied")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROOM_OCCUPIED")).andExpect(jsonPath("$.affectedBookings[0].code").value(code));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(maintenanceData(f[3],today.plusDays(3),today.plusDays(3),"After planned checkout")))
            .andExpect(status().isCreated());
        for(String state:List.of("CONFIRMED","PENDING_PAYMENT")){
            long[] one=stayFixture("Maintenance capacity "+state,1);
            String held=guestHold(guest,one[1],day,day.plusDays(1));
            if(state.equals("CONFIRMED"))jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE code=?",held);
            mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(maintenanceData(one[2],day,day,"No remaining capacity")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MAINTENANCE_CAPACITY_CONFLICT"))
                .andExpect(jsonPath("$.affectedBookings[0].code").value(held)).andExpect(jsonPath("$.affectedBookings[0].status").value(state));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE room_id=?",Integer.class,one[2]));
        }
    }

    @Test
    void maintenanceCloseRequiresCleaningAndRetryCannotResetAReadyRoom() throws Exception {
        long[] f=stayFixture("Maintenance sanitation",2);String email="maintenance-sanitation-admin@example.test";
        String admin=linkedBearer("maintenance-sanitation-admin-login@example.test",fixtureUser(email,"!",role("ADMIN"),null));
        String cleaner=linkedBearer("maintenance-cleaner-login@example.test",fixtureUser("maintenance-cleaner@example.test","!",role("HOUSEKEEPING"),f[0]));
        LocalDate today=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));String url="/api/v1/maintenance/locks";
        long id=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(maintenanceData(f[2],today,today.plusDays(2),"Repair and clean")))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.startedAt").isNotEmpty()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        String hk="/api/v1/housekeeping/rooms/"+f[2];int before=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]);
        mvc.perform(get(hk).header("Authorization",cleaner)).andExpect(status().isOk()).andExpect(jsonPath("$.maintained").value(true));
        mvc.perform(put(hk+"/cleaning-status").header("Authorization",cleaner).contentType("application/json").content("{\"expectedStatus\":\"DIRTY\",\"expectedVersion\":"+before+",\"cleaningStatus\":\"CLEANING\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROOM_MAINTENANCE"));
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_maintenance_close_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects maintenance close audit'; END; $$;
            CREATE TRIGGER reject_maintenance_close_fixture BEFORE INSERT ON hotel.audit_logs
              FOR EACH ROW WHEN (NEW.action='MAINTENANCE_CLOSED_EARLY') EXECUTE FUNCTION hotel.reject_maintenance_close_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_BaoTri.service.MaintenanceService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.closeEarly(id,0L,email,jwt.readSession(admin.substring(7)),null));
        }finally{jdbc.execute("DROP TRIGGER reject_maintenance_close_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_maintenance_close_fixture()");}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE id=? AND active AND closed_at IS NULL AND version=0",Integer.class,id));
        assertEquals(before,jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]));
        mvc.perform(post(url+"/"+id+"/close").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.closeKind").value("EARLY"));
        var state=json.readTree(mvc.perform(get(hk).header("Authorization",cleaner)).andExpect(status().isOk()).andExpect(jsonPath("$.maintained").value(false))
            .andExpect(jsonPath("$.cleaningStatus").value("DIRTY")).andReturn().getResponse().getContentAsString());
        int version=state.path("version").asInt();
        for(String[] step:new String[][]{{"DIRTY","CLEANING"},{"CLEANING","READY"}}){
            mvc.perform(put(hk+"/cleaning-status").header("Authorization",cleaner).contentType("application/json")
                .content("{\"expectedStatus\":\""+step[0]+"\",\"expectedVersion\":"+version+",\"cleaningStatus\":\""+step[1]+"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cleaningStatus").value(step[1]));version++;
        }
        mvc.perform(post(url+"/"+id+"/close").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MAINTENANCE_NOT_EFFECTIVE"));
        assertEquals("READY",jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?",String.class,f[2]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_maintenance' AND entity_id=? AND action='MAINTENANCE_CLOSED_EARLY' AND ip IS NOT NULL",Integer.class,id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM hotel.room_maintenance WHERE id=?",id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE hotel.room_maintenance SET reason='Changed history',version=version+1 WHERE id=?",id));
    }

    @Test
    void maintenanceLifecycleStartsAndClosesPeriodsWithoutMarkingRoomsReady() throws Exception {
        long[] f=stayFixture("Maintenance lifecycle",3);
        LocalDate today=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        long starting=jdbc.queryForObject("INSERT INTO hotel.room_maintenance(room_id,starts_on,ends_on,reason) VALUES(?,?,?,'Scheduled') RETURNING id",Long.class,f[2],today,today.plusDays(2));
        long ended=jdbc.queryForObject("INSERT INTO hotel.room_maintenance(room_id,starts_on,ends_on,reason) VALUES(?,?,?,'Ended before scan') RETURNING id",Long.class,f[3],today.minusDays(2),today);
        long occupied=jdbc.queryForObject("INSERT INTO hotel.room_maintenance(room_id,starts_on,ends_on,reason) VALUES(?,?,?,'Waiting for vacant room') RETURNING id",Long.class,f[4],today,today.plusDays(2));
        jdbc.update("UPDATE hotel.rooms SET occupancy='OCCUPIED' WHERE id=?",f[4]);
        registerAndVerify("maintenance-lifecycle-guest@example.test");String guest=loginBearer("maintenance-lifecycle-guest@example.test");
        String code=guestHold(guest,f[1],today,today.plusDays(1));
        var stay=applicationContext.getBean(com.Hotel.Module_CheckInCheckOut.repository.StayRepository.class);
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        assertTrue(stay.branchRooms(stay.reservation(reservation,false),today).isEmpty(),"An expired but unclosed maintenance record must still fence room readiness");
        var service=applicationContext.getBean(com.Hotel.Module_BaoTri.service.MaintenanceService.class);
        assertTrue(service.process(starting));assertFalse(service.process(starting));
        assertTrue(service.process(ended));assertFalse(service.process(ended));assertFalse(service.process(occupied));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE id=? AND active AND started_at IS NOT NULL AND version=1",Integer.class,starting));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE id=? AND NOT active AND close_kind='EXPIRED' AND closed_by IS NULL AND version=1",Integer.class,ended));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE id=? AND active AND started_at IS NULL AND version=0",Integer.class,occupied));
        assertEquals(List.of("DIRTY","DIRTY"),jdbc.queryForList("SELECT cleaning::text FROM hotel.rooms WHERE id IN (?,?) ORDER BY id",String.class,f[2],f[3]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_maintenance' AND entity_id=? AND action='MAINTENANCE_EXPIRED'",Integer.class,ended));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE hotel.room_maintenance SET starts_on=starts_on-1,version=version+1 WHERE id=?",starting));
    }

    @Test
    void concurrentMaintenanceDoesNotTakeTheLastConfirmedRoom() throws Exception {
        long[] f=stayFixture("Concurrent maintenance",2);String admin=maintenanceAdmin("maintenance-concurrent-admin");
        registerAndVerify("maintenance-concurrent-guest@example.test");String guest=loginBearer("maintenance-concurrent-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String code=guestHold(guest,f[1],day,day.plusDays(1));jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE code=?",code);
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>>();
            for(long room:new long[]{f[2],f[3]})futures.add(workers.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post("/api/v1/maintenance/locks")
                .header("Authorization",admin).contentType("application/json").content(maintenanceData(room,day,day,"Concurrent repair"))).andReturn().getResponse();}));
            start.countDown();var a=futures.get(0).get(15,TimeUnit.SECONDS);var b=futures.get(1).get(15,TimeUnit.SECONDS);
            assertEquals(List.of(201,409),java.util.stream.IntStream.of(a.getStatus(),b.getStatus()).sorted().boxed().toList());
            var rejected=a.getStatus()==409?a:b;assertEquals(code,json.readTree(rejected.getContentAsString()).path("affectedBookings").get(0).path("code").asText());
            assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE room_id IN (?,?)",Integer.class,f[2],f[3]));
        }finally{start.countDown();workers.shutdownNow();}
    }

    @Test
    void maintenanceWaitsForAnInFlightConfirmationEvenWhenTheHoldLooksExpired() throws Exception {
        long[] f=stayFixture("Maintenance confirmation fence",1);String admin=maintenanceAdmin("maintenance-confirm-admin");
        registerAndVerify("maintenance-confirm-guest@example.test");String guest=loginBearer("maintenance-confirm-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(11);
        String code=guestHold(guest,f[1],day,day.plusDays(1));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=clock_timestamp()-interval '1 second' WHERE id=?",reservation);
        var locked=new CountDownLatch(1);var commit=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            // Models a confirmation that has validated its payment and owns the parent reservation lock.
            var confirmation=workers.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(s->{
                jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE id=? FOR UPDATE",Long.class,reservation);
                jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",reservation);locked.countDown();
                try{assertTrue(commit.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}return true;
            }));
            assertTrue(locked.await(10,TimeUnit.SECONDS));
            var maintenance=workers.submit(()->mvc.perform(post("/api/v1/maintenance/locks").header("Authorization",admin).contentType("application/json")
                .content(maintenanceData(f[2],day,day,"Race with confirmation"))).andReturn().getResponse());
            waitUntil("maintenance did not wait for the in-flight confirmation","SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT r.id FROM hotel.reservations%'");
            commit.countDown();assertTrue(confirmation.get(15,TimeUnit.SECONDS));var response=maintenance.get(15,TimeUnit.SECONDS);
            assertEquals(409,response.getStatus());assertEquals("MAINTENANCE_CAPACITY_CONFLICT",json.readTree(response.getContentAsString()).path("code").asText());
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE room_id=?",Integer.class,f[2]));
            assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
        }finally{commit.countDown();workers.shutdownNow();}
    }

    @Test
    void housekeepingIssueIsDurableBranchScopedAndDoesNotLockOrChangeTheRoom() throws Exception {
        long[] f=stayFixture("Housekeeping issue",2),other=stayFixture("Other issue branch",1);
        long reporter=fixtureUser("issue-cleaner@example.test","!",role("HOUSEKEEPING"),f[0]);
        String cleaner=linkedBearer("issue-cleaner-login@example.test",reporter);
        String reception=linkedBearer("issue-reception-login@example.test",fixtureUser("issue-reception@example.test","!",role("RECEPTIONIST"),f[0]));
        String elsewhere=linkedBearer("issue-other-login@example.test",fixtureUser("issue-other@example.test","!",role("RECEPTIONIST"),other[0]));
        jdbc.update("UPDATE hotel.rooms SET cleaning='CLEANING' WHERE id=?",f[2]);
        int version=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]);
        String url="/api/v1/housekeeping/rooms/"+f[2]+"/issues";
        long id=json.readTree(mvc.perform(post(url).header("Authorization",cleaner).contentType("application/json")
            .content("{\"note\":\"  Broken shower  \"}")).andExpect(status().isCreated())
            .andExpect(jsonPath("$.note").value("Broken shower")).andExpect(jsonPath("$.reportedBy").value(reporter))
            .andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",reception).param("limit","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.nextAfterId").value(id));
        mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",reception).param("afterId",Long.toString(id)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",elsewhere))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",cleaner)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",reception).contentType("application/json").content("{\"note\":\"Broken\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",cleaner).contentType("application/json").content("{\"note\":\"  \"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/housekeeping/rooms/"+f[3]+"/issues").header("Authorization",cleaner).contentType("application/json").content("{\"note\":\"Broken\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROOM_NOT_BEING_CLEANED"));
        assertEquals(version,jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]));
        assertEquals("CLEANING",jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?",String.class,f[2]));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE room_id IN (?,?)",Integer.class,f[2],f[3]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_issues WHERE room_id=?",Integer.class,f[2]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='ROOM_ISSUE_REPORTED' AND entity_id=? AND actor_id=?",Integer.class,id,reporter));
        for(String statement:List.of("UPDATE hotel.room_issues SET note=note","DELETE FROM hotel.room_issues","TRUNCATE hotel.room_issues"))
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.execute(statement));
    }

    @Test
    void housekeepingBoardFiltersFloorAndStatusAndRejectsAnotherCleanersStaleStep() throws Exception {
        long[] f=stayFixture("Housekeeping board",3);
        String first=linkedBearer("board-first-login@example.test",fixtureUser("board-first@example.test","!",role("HOUSEKEEPING"),f[0]));
        String second=linkedBearer("board-second-login@example.test",fixtureUser("board-second@example.test","!",role("HOUSEKEEPING"),f[0]));
        String reception=linkedBearer("board-reception-login@example.test",fixtureUser("board-reception@example.test","!",role("RECEPTIONIST"),f[0]));
        jdbc.update("UPDATE hotel.rooms SET floor=2,cleaning='DIRTY' WHERE id=?",f[3]);
        String url="/api/v1/housekeeping/rooms";
        mvc.perform(get(url).header("Authorization",reception)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].roomId").value(f[3])).andExpect(jsonPath("$[0].status").value("PENDING_CLEANING"));
        mvc.perform(get(url).header("Authorization",first).param("floor","2").param("status","PENDING_CLEANING"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        int version=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[3]);
        String step="{\"expectedStatus\":\"DIRTY\",\"expectedVersion\":"+version+",\"cleaningStatus\":\"CLEANING\"}";
        mvc.perform(put(url+"/"+f[3]+"/cleaning-status").header("Authorization",reception).contentType("application/json").content(step)).andExpect(status().isForbidden());
        mvc.perform(put(url+"/"+f[3]+"/cleaning-status").header("Authorization",first).contentType("application/json").content(step))
            .andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(true));
        mvc.perform(put(url+"/"+f[3]+"/cleaning-status").header("Authorization",second).contentType("application/json").content(step))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_CLEANING_STATUS"));
        mvc.perform(put(url+"/"+f[3]+"/cleaning-status").header("Authorization",first).contentType("application/json").content(step))
            .andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(false));
    }

    @Test
    void receptionistAssignsRoomAndOnlyAssignedCleanerCanFinish() throws Exception {
        long[] fixture=stayFixture("Assigned housekeeping",2);
        String firstEmail="assigned-cleaner-one@example.test",secondEmail="assigned-cleaner-two@example.test";
        long firstId=fixtureUser(firstEmail,"!",role("HOUSEKEEPING"),fixture[0]);
        long secondId=fixtureUser(secondEmail,"!",role("HOUSEKEEPING"),fixture[0]);
        String first=linkedBearer("assigned-cleaner-one-login@example.test",firstId);
        String second=linkedBearer("assigned-cleaner-two-login@example.test",secondId);
        String reception=linkedBearer("assigned-reception-login@example.test",fixtureUser("assigned-reception@example.test","!",role("RECEPTIONIST"),fixture[0]));
        jdbc.update("UPDATE hotel.rooms SET cleaning='DIRTY' WHERE id=?",fixture[2]);
        int version=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,fixture[2]);
        String base="/api/v1/housekeeping/rooms";
        mvc.perform(get(base+"/assignments").header("Authorization",first)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",first).contentType("application/json")
            .content("{\"workerId\":"+firstId+",\"expectedVersion\":"+version+"}")).andExpect(status().isForbidden());
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",reception).contentType("application/json")
            .content("{\"workerId\":"+firstId+",\"expectedVersion\":"+version+"}")).andExpect(status().isOk());
        mvc.perform(get(base+"/assignments").header("Authorization",first)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].roomId").value(fixture[2])).andExpect(jsonPath("$[0].assigneeId").value(firstId));
        mvc.perform(get(base+"/assignments").header("Authorization",second)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",reception).contentType("application/json")
            .content("{\"workerId\":"+secondId+",\"expectedVersion\":"+version+"}")).andExpect(status().isOk());
        mvc.perform(get(base+"/assignments").header("Authorization",first)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",reception).contentType("application/json")
            .content("{\"workerId\":"+firstId+",\"expectedVersion\":"+version+"}")).andExpect(status().isOk());
        String start="{\"expectedStatus\":\"DIRTY\",\"expectedVersion\":"+version+",\"cleaningStatus\":\"CLEANING\"}";
        mvc.perform(put(base+"/"+fixture[2]+"/cleaning-status").header("Authorization",second).contentType("application/json").content(start))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("HOUSEKEEPING_NOT_ASSIGNED"));
        mvc.perform(put(base+"/"+fixture[2]+"/cleaning-status").header("Authorization",first).contentType("application/json").content(start))
            .andExpect(status().isOk());
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",reception).contentType("application/json")
            .content("{\"workerId\":"+secondId+",\"expectedVersion\":"+(version+1)+"}")).andExpect(status().isConflict());
        String finish="{\"expectedStatus\":\"CLEANING\",\"expectedVersion\":"+(version+1)+",\"cleaningStatus\":\"READY\"}";
        mvc.perform(put(base+"/"+fixture[2]+"/cleaning-status").header("Authorization",first).contentType("application/json").content(finish))
            .andExpect(status().isOk());
        mvc.perform(get(base+"/assignments").header("Authorization",first)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.housekeeping_assignments WHERE room_id=? AND completed_at IS NOT NULL",Integer.class,fixture[2]));
        int freshVersion=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,fixture[2]);
        mvc.perform(post(base+"/"+fixture[2]+"/assign").header("Authorization",reception).contentType("application/json")
            .content("{\"workerId\":"+secondId+",\"expectedVersion\":"+freshVersion+"}")).andExpect(status().isOk());
        mvc.perform(get(base+"/assignments").header("Authorization",second)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].cleaningStatus").value("DIRTY"));
    }

    @Test
    void roomIssueAndAuditRollBackTogether() throws Exception {
        long[] f=stayFixture("Issue rollback",1);
        String email="issue-rollback@example.test";
        String token=linkedBearer("issue-rollback-login@example.test",fixtureUser(email,"!",role("HOUSEKEEPING"),f[0]));
        jdbc.update("UPDATE hotel.rooms SET cleaning='CLEANING' WHERE id=?",f[2]);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_issue_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects issue audit'; END; $$;
            CREATE TRIGGER reject_issue_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='ROOM_ISSUE_REPORTED') EXECUTE FUNCTION hotel.reject_issue_audit_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_CheckInCheckOut.service.HousekeepingService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.reportIssue(f[2],"Leak",email,jwt.readSession(token.substring(7)),null));
        }finally{jdbc.execute("DROP TRIGGER reject_issue_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_issue_audit_fixture()");}
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.room_issues WHERE room_id=?",Integer.class,f[2]));
        assertEquals("CLEANING",jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?",String.class,f[2]));
    }

    @Test
    void roomIssueCursorCannotSkipAnEarlierUncommittedReport() throws Exception {
        long[] f=stayFixture("Issue commit order",2);
        String email="issue-order@example.test";
        String token=linkedBearer("issue-order-login@example.test",fixtureUser(email,"!",role("HOUSEKEEPING"),f[0]));
        var session=jwt.readSession(token.substring(7));
        String reception=linkedBearer("issue-order-reception-login@example.test",fixtureUser("issue-order-reception@example.test","!",role("RECEPTIONIST"),f[0]));
        jdbc.update("UPDATE hotel.rooms SET cleaning='CLEANING' WHERE id IN (?,?)",f[2],f[3]);
        var service=applicationContext.getBean(com.Hotel.Module_CheckInCheckOut.service.HousekeepingService.class);
        var written=new CountDownLatch(1);var commit=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var first=workers.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(s->{
                var issue=service.reportIssue(f[2],"First report",email,session,null);written.countDown();
                try{assertTrue(commit.await(15,TimeUnit.SECONDS));}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new RuntimeException(ex);}
                return issue;
            }));
            assertTrue(written.await(10,TimeUnit.SECONDS));
            var second=workers.submit(()->service.reportIssue(f[3],"Second report",email,session,null));
            waitUntil("second report did not wait for the earlier branch commit","SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT pg_advisory_xact_lock(hashtextextended%'");
            mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",reception))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
            commit.countDown();var a=first.get(15,TimeUnit.SECONDS);var b=second.get(15,TimeUnit.SECONDS);assertTrue(a.id()<b.id());
            mvc.perform(get("/api/v1/reception/room-issues").header("Authorization",reception).param("afterId",Long.toString(a.id())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(b.id()));
        }finally{commit.countDown();workers.shutdownNow();}
    }

    @Test
    void staffReservationSearchUsesBranchScopeAllFiltersAndTwentyRowPages() throws Exception {
        long[] f=stayFixture("Staff search",1),other=stayFixture("Other staff search",1);
        String reception=linkedBearer("staff-query-login@example.test",fixtureUser("staff-query@example.test","!",role("RECEPTIONIST"),f[0]));
        String admin=maintenanceAdmin("staff-query-admin");
        String cleaner=linkedBearer("staff-query-cleaner-login@example.test",fixtureUser("staff-query-cleaner@example.test","!",role("HOUSEKEEPING"),f[0]));
        long customer=jdbc.queryForObject("INSERT INTO hotel.customers(full_name,email,phone) VALUES('Staff Query Booker','staff-query-booker@example.test','0900123456') RETURNING id",Long.class);
        LocalDate in=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10),out=in.plusDays(2);
        String prefix="STAFF-QUERY-"+UUID.randomUUID().toString().substring(0,8);long last=0;
        for(int n=0;n<22;n++){
            long branch=n==21?other[0]:f[0],type=n==21?other[1]:f[1];
            long reservation=jdbc.queryForObject("""
                INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,quoted_total)
                VALUES(?,?,?,?,?,'CONFIRMED',200) RETURNING id
                """,Long.class,prefix+"-"+n,branch,customer,in,out);
            jdbc.update("INSERT INTO hotel.reservation_details(reservation_id,room_type_id,quantity,nightly_average,subtotal) VALUES(?,?,1,100,200)",reservation,type);
            jdbc.update("INSERT INTO hotel.reservation_guest_contacts(reservation_id,full_name,email,phone) VALUES(?,'Primary Query Guest','primary-query@example.test','0911111111')",reservation);
            if(n==20)last=reservation;
        }
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key,paid_at) VALUES(?,30,'MOCK_QR','PAID',?,now())",last,UUID.randomUUID().toString());
        String url="/api/v1/reception/reservations";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).header("Authorization",cleaner)).andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization",reception).param("branchId",Long.toString(other[0]))).andExpect(status().isForbidden());
        String snapshot=jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(r) ORDER BY id)::text FROM hotel.reservations r WHERE branch_id IN (?,?)",String.class,f[0],other[0]);
        mvc.perform(get(url).header("Authorization",reception).param("code",prefix))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(21)).andExpect(jsonPath("$.pageSize").value(20))
            .andExpect(jsonPath("$.items.length()").value(20)).andExpect(jsonPath("$.items[0].reservation.reservationId").value(last))
            .andExpect(jsonPath("$.items[0].reservation.paidAmount").value(30)).andExpect(jsonPath("$.items[0].roomTypes[0].roomTypeId").value(f[1]));
        mvc.perform(get(url).header("Authorization",reception).param("code",prefix).param("page","2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(url).header("Authorization",admin).param("code",prefix)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(22));
        mvc.perform(get(url).header("Authorization",admin).param("code",prefix).param("branchId",Long.toString(other[0])))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(url).header("Authorization",reception).param("code",prefix+"-20").param("name","primary query")
            .param("phone","091111").param("email","PRIMARY-QUERY@").param("status","CONFIRMED")
            .param("checkInFrom",in.toString()).param("checkInTo",in.toString()).param("checkOutFrom",out.toString()).param("checkOutTo",out.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].customer.fullName").value("Staff Query Booker"));
        mvc.perform(get(url).header("Authorization",reception).param("code",prefix).param("name","query booker").param("phone","090012").param("email","query-booker"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(21));
        for(String field:List.of("code","name","phone","email"))
            mvc.perform(get(url).header("Authorization",reception).param(field,"%_does-not-exist"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(url).header("Authorization",reception).param("checkInFrom",in.plusDays(1).toString()).param("checkInTo",in.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",reception).param("checkOutFrom",out.plusDays(1).toString()).param("checkOutTo",out.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",reception).param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",reception).param("status","UNKNOWN")).andExpect(status().isBadRequest());
        assertEquals(snapshot,jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(r) ORDER BY id)::text FROM hotel.reservations r WHERE branch_id IN (?,?)",String.class,f[0],other[0]));
    }

    @Test
    void staffReservationDetailIncludesAllChildrenAndRejectsOtherBranchBeforeReadingThem() throws Exception {
        long[] f=stayFixture("Staff detail",1),other=stayFixture("Other staff detail",1);
        long actor=fixtureUser("staff-detail@example.test","!",role("RECEPTIONIST"),f[0]);
        String staff=linkedBearer("staff-detail-login@example.test",actor);
        String elsewhere=linkedBearer("staff-detail-other-login@example.test",fixtureUser("staff-detail-other@example.test","!",role("RECEPTIONIST"),other[0]));
        String admin=maintenanceAdmin("staff-detail-admin");
        registerAndVerify("staff-detail-booker@example.test");String guest=loginBearer("staff-detail-booker@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(9);
        String code=guestHold(guest,f[1],day,day.plusDays(1));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        long detail=jdbc.queryForObject("SELECT id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,reservation);
        jdbc.update("INSERT INTO hotel.reservation_guest_contacts(reservation_id,full_name,email,phone) VALUES(?,'Primary Visitor','visitor@example.test','0900999999')",reservation);
        jdbc.update("INSERT INTO hotel.stay_guests(reservation_id,full_name,identity_document,verified_by,verified_at) VALUES(?,'Verified Visitor','IDENTITY-DETAIL',?,now())",reservation,actor);
        long payment=jdbc.queryForObject("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key,paid_at) VALUES(?,100,'CASH','PAID',?,now()) RETURNING id",Long.class,reservation,UUID.randomUUID().toString());
        long service=jdbc.queryForObject("INSERT INTO hotel.services(branch_id,category,name,service_group,current_price) VALUES(?,'Other','Detail Service','OTHER',5) RETURNING id",Long.class,f[0]);
        jdbc.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,2,5)",reservation,service);
        jdbc.update("INSERT INTO hotel.room_assignments(reservation_detail_id,room_type_id,room_id) VALUES(?,?,?)",detail,f[1],f[2]);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',special_requests='Quiet room' WHERE id=?",reservation);
        String url="/api/v1/reception/reservations/"+code;
        mvc.perform(get(url).header("Authorization",elsewhere)).andExpect(status().isNotFound());
        mvc.perform(get(url).header("Authorization",guest)).andExpect(status().isForbidden());
        for(String token:List.of(staff,admin))mvc.perform(get(url).header("Authorization",token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.detail.reservation.code").value(code))
            .andExpect(jsonPath("$.detail.guest.fullName").value("Verified Visitor")).andExpect(jsonPath("$.detail.guest.identificationInfo").value("IDENTITY-DETAIL"))
            .andExpect(jsonPath("$.detail.specialRequests").value("Quiet room")).andExpect(jsonPath("$.detail.payments[0].id").value(payment))
            .andExpect(jsonPath("$.detail.rooms[0].roomTypeId").value(f[1])).andExpect(jsonPath("$.detail.nights.length()").value(1))
            .andExpect(jsonPath("$.detail.services[0].unitPrice").value(5)).andExpect(jsonPath("$.detail.assignments[0].roomId").value(f[2]))
            .andExpect(jsonPath("$.readOnly").value(false));
        for(String state:List.of("CHECKED_OUT","CANCELLED","NO_SHOW")){
            jdbc.update("UPDATE hotel.reservations SET status=?::hotel.reservation_status WHERE id=?",state,reservation);
            mvc.perform(get(url).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.readOnly").value(true))
                .andExpect(jsonPath("$.detail.actions").isEmpty());
        }
        mvc.perform(get("/api/v1/reception/reservations/MISSING-CODE").header("Authorization",staff)).andExpect(status().isNotFound());
    }

    @Test
    void staffGuestContactAndChangeAreScopedVersionedAndAudited() throws Exception {
        long[] f=stayFixture("Staff contact and change",2),other=stayFixture("Staff contact other branch",1);
        long actor=fixtureUser("staff-contact@example.test","!",role("RECEPTIONIST"),f[0]);
        String staff=linkedBearer("staff-contact-login@example.test",actor);
        String outsider=linkedBearer("staff-contact-outsider-login@example.test",fixtureUser("staff-contact-outsider@example.test","!",role("RECEPTIONIST"),other[0]));
        registerAndVerify("staff-contact-booker@example.test");String guest=loginBearer("staff-contact-booker@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(9);
        String code=guestHold(guest,f[1],day,day.plusDays(2));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.reservation_guest_contacts(reservation_id,full_name,email,phone) VALUES(?,'Original Guest','original@example.test','0900000000')",id);
        jdbc.update("INSERT INTO hotel.stay_guests(reservation_id,full_name,identity_document,verified_by,verified_at) VALUES(?,'Original Guest','GUEST-12345',?,now())",id,actor);
        String contactUrl="/api/v1/reception/reservations/"+code+"/guest-contact";
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr("203.0.113.91");return r;};
        mvc.perform(patch(contactUrl).header("Authorization",outsider).contentType("application/json")
                .content("{\"expectedVersion\":0,\"fullName\":\"Changed Guest\",\"email\":\"changed@example.test\",\"phone\":\"0901234567\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(contactUrl).header("Authorization",guest).contentType("application/json")
                .content("{\"expectedVersion\":0,\"fullName\":\"Changed Guest\",\"email\":\"changed@example.test\",\"phone\":\"0901234567\"}"))
                .andExpect(status().isForbidden());
        String contactBody="{\"expectedVersion\":0,\"fullName\":\"Changed Guest\",\"email\":\"changed@example.test\",\"phone\":\"0901234567\"}";
        mvc.perform(patch(contactUrl).header("Authorization",staff).with(remote).contentType("application/json").content(contactBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Changed Guest"))
                .andExpect(jsonPath("$.email").value("changed@example.test")).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.verificationValid").value(false));
        mvc.perform(patch(contactUrl).header("Authorization",staff).contentType("application/json")
                .content(contactBody))
                .andExpect(status().isConflict());
        assertEquals("Changed Guest",jdbc.queryForObject("SELECT full_name FROM hotel.reservation_guest_contacts WHERE reservation_id=?",String.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='RESERVATION_GUEST_CONTACT_UPDATED' AND entity_id=? AND actor_id=? AND host(ip)='203.0.113.91'",Integer.class,id,actor));

        var target=changeTarget(f[1],day.plusDays(2),1);
        String previewUrl="/api/v1/reception/reservations/"+code+"/change-preview",changeUrl="/api/v1/reception/reservations/"+code+"/change";
        String targetJson=json.writeValueAsString(target);
        mvc.perform(post(previewUrl).header("Authorization",outsider).contentType("application/json").content(targetJson)).andExpect(status().isNotFound());
        mvc.perform(post(previewUrl).header("Authorization",guest).contentType("application/json").content(targetJson)).andExpect(status().isForbidden());
        var quote=json.readTree(mvc.perform(post(previewUrl).header("Authorization",staff).contentType("application/json").content(targetJson))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        UUID requestId=UUID.randomUUID();
        String body=json.writeValueAsString(Map.of("target",quote.path("target"),"expectedVersion",quote.path("version").asLong(),"quoteToken",quote.path("quoteToken").asText()));
        var staleBody=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body);staleBody.put("expectedVersion",0);
        mvc.perform(post(changeUrl).header("Authorization",staff).header("Idempotency-Key",requestId.toString()).contentType("application/json")
                .content(json.writeValueAsString(staleBody)))
                .andExpect(status().isConflict());
        String first=mvc.perform(post(changeUrl).header("Authorization",staff).header("Idempotency-Key",requestId.toString()).with(remote)
                .contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quote.discount").value(0)).andReturn().getResponse().getContentAsString();
        assertEquals(first,mvc.perform(post(changeUrl).header("Authorization",staff).header("Idempotency-Key",requestId.toString()).with(remote)
                .contentType("application/json").content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='STAFF_RESERVATION_CHANGED' AND entity_id=? AND actor_id=? AND host(ip)='203.0.113.91'",Integer.class,id,actor));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes WHERE reservation_id=?",Integer.class,id));
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN' WHERE id=?",id);
        mvc.perform(patch(contactUrl).header("Authorization",staff).contentType("application/json")
                .content("{\"expectedVersion\":2,\"fullName\":\"Different Guest\",\"email\":\"after@example.test\",\"phone\":\"0907654321\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRIMARY_GUEST_LOCKED"));
        mvc.perform(patch(contactUrl).header("Authorization",staff).contentType("application/json")
                .content("{\"expectedVersion\":2,\"fullName\":\"Changed Guest\",\"email\":\"after@example.test\",\"phone\":\"0907654321\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.fullName").value("Changed Guest")).andExpect(jsonPath("$.email").value("after@example.test"));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='RESERVATION_GUEST_CONTACT_UPDATED' AND entity_id=? AND actor_id=?",Integer.class,id,actor));
    }

    @Test
    void staffCancellationUsesBookedPolicyOrExplicitWaiverAndOriginalRefundMethods() throws Exception {
        long[] f=stayFixture("Staff cancellation",4),other=stayFixture("Other staff cancellation",1);
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=10000,late_fee_percent=50 WHERE room_type_id=?",f[1]);
        long actor=fixtureUser("staff-cancel@example.test","!",role("RECEPTIONIST"),f[0]);String staff=linkedBearer("staff-cancel-login@example.test",actor);
        String admin=maintenanceAdmin("staff-cancel-admin");
        String outsider=linkedBearer("staff-cancel-other-login@example.test",fixtureUser("staff-cancel-other@example.test","!",role("RECEPTIONIST"),other[0]));
        registerAndVerify("staff-cancel-guest@example.test");String guest=loginBearer("staff-cancel-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        for(boolean waive:new boolean[]{false,true})for(String method:List.of("CASH","MOCK_QR")){
            String code=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
            jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
            jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,?::hotel.payment_method,'PAID',?)",id,method,UUID.randomUUID().toString());
            String url="/api/v1/reception/reservations/"+code;String token=waive?admin:staff;
            String decision=waive?"{\"waiveFee\":true,\"waiverReason\":\"Hotel service issue\"}":"{\"waiveFee\":false}";
            mvc.perform(post(url+"/cancellation-preview").header("Authorization",outsider).contentType("application/json").content(decision)).andExpect(status().isNotFound());
            mvc.perform(post(url+"/cancellation-preview").header("Authorization",guest).contentType("application/json").content(decision)).andExpect(status().isForbidden());
            mvc.perform(post(url+"/cancellation-preview").header("Authorization",token).contentType("application/json").content(decision))
                .andExpect(status().isOk()).andExpect(jsonPath("$.policyFee").value(50))
                .andExpect(jsonPath("$.cancellation.amounts.fee").value(waive?0:50)).andExpect(jsonPath("$.cancellation.amounts.refundTotal").value(waive?100:50));
            UUID key=UUID.randomUUID();String body=json.writeValueAsString(Map.of("reason","At guest request","waiveFee",waive,
                "waiverReason",waive?"Hotel service issue":"","expectedFee",waive?0:50,"expectedRefundTotal",waive?100:50));
            for(int repeat=0;repeat<2;repeat++)mvc.perform(post(url+"/cancel").header("Authorization",token).header("Idempotency-Key",key.toString()).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fee").value(waive?0:50)).andExpect(jsonPath("$.refunds[0].method").value(method))
                .andExpect(jsonPath("$.refunds[0].status").value(method.equals("CASH")?"PENDING":"DONE"));
            mvc.perform(post(url+"/cancel").header("Authorization",token).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCELLATION_REQUEST_CONFLICT"));
            assertEquals("CANCELLED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='STAFF_CANCELLATION' AND entity_id=?",Integer.class,id));
            assertEquals(waive,jdbc.queryForObject("SELECT (after_data->>'waiveFee')::boolean FROM hotel.audit_logs WHERE action='STAFF_CANCELLATION' AND entity_id=?",Boolean.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE event_key=?",Integer.class,"CANCEL:"+id));
        }
        assertEquals(4,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
    }

    @Test
    void staffCancellationValidatesWaiverPolicyAndRollsBackOnAuditFailure() throws Exception {
        long[] f=stayFixture("Staff cancellation rollback",2);
        jdbc.update("DELETE FROM hotel.room_cancellation_policies WHERE room_type_id=?",f[1]);
        String email="staff-cancel-rollback@example.test";String staff=linkedBearer("staff-cancel-rollback-login@example.test",fixtureUser(email,"!",role("RECEPTIONIST"),f[0]));
        registerAndVerify("staff-cancel-rollback-guest@example.test");String guest=loginBearer("staff-cancel-rollback-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
        String code=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        String url="/api/v1/reception/reservations/"+code;
        mvc.perform(post(url+"/cancellation-preview").header("Authorization",staff).contentType("application/json").content("{\"waiveFee\":true,\"waiverReason\":\"  \"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(url+"/cancellation-preview").header("Authorization",staff).contentType("application/json").content("{\"waiveFee\":true,\"waiverReason\":\"Service issue\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCELLATION_POLICY_REQUIRED"));
        jdbc.update("INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent) VALUES(?,10000,50)",f[1]);
        String configured=guestHold(guest,f[1],day,day.plusDays(1));long next=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,configured);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",next);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",next,UUID.randomUUID().toString());
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_staff_cancel_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects staff cancellation audit'; END; $$;
            CREATE TRIGGER reject_staff_cancel_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='STAFF_CANCELLATION') EXECUTE FUNCTION hotel.reject_staff_cancel_audit_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.ReservationCancellationService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.confirmByStaff(email,jwt.readSession(staff.substring(7)),configured,
                UUID.randomUUID(),"Guest request",true,"Service issue",java.math.BigDecimal.ZERO,new java.math.BigDecimal("100"),null));
        }finally{jdbc.execute("DROP TRIGGER reject_staff_cancel_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_staff_cancel_audit_fixture()");}
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,next));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_cancellations WHERE reservation_id=?",Integer.class,next));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,next));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=?",Integer.class,next));
        String orphan="ORPHAN-"+UUID.randomUUID().toString().substring(0,8);
        long parent=jdbc.queryForObject("""
            INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,quoted_total)
            SELECT ?,branch_id,customer_id,check_in,check_out,'CONFIRMED',100 FROM hotel.reservations WHERE id=? RETURNING id
            """,Long.class,orphan,id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",parent,UUID.randomUUID().toString());
        mvc.perform(get("/api/v1/reception/reservations/"+orphan).header("Authorization",staff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.detail.actions",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CANCEL"))));
        mvc.perform(get("/api/v1/bookings/mine/"+orphan).header("Authorization",guest))
            .andExpect(status().isOk()).andExpect(jsonPath("$.actions",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CANCEL"))));
        mvc.perform(post("/api/v1/reception/reservations/"+orphan+"/cancellation-preview").header("Authorization",staff).contentType("application/json").content("{}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCELLATION_POLICY_REQUIRED"));
    }

    @Test
    void concurrentStaffCancellationDoesNotReleaseOrRefundTwice() throws Exception {
        long[] f=stayFixture("Staff cancellation race",1);
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=0,late_fee_percent=50 WHERE room_type_id=?",f[1]);
        String staff=linkedBearer("staff-cancel-race-login@example.test",fixtureUser("staff-cancel-race@example.test","!",role("RECEPTIONIST"),f[0]));
        registerAndVerify("staff-cancel-race-guest@example.test");String guest=loginBearer("staff-cancel-race-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(8);
        String code=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        String key=UUID.randomUUID().toString(),body="{\"expectedFee\":0,\"expectedRefundTotal\":100}";
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>>();
            for(int i=0;i<2;i++)futures.add(workers.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post("/api/v1/reception/reservations/"+code+"/cancel")
                .header("Authorization",staff).header("Idempotency-Key",key).contentType("application/json").content(body)).andReturn().getResponse();}));
            start.countDown();for(var future:futures)assertEquals(200,future.get(20,TimeUnit.SECONDS).getStatus());
        }finally{start.countDown();workers.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='STAFF_CANCELLATION' AND entity_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
    }

    private String counterReceipt(java.math.BigDecimal amount,String method,String key,boolean independent)throws Exception{
        return json.writeValueAsString(Map.of("amount",amount,"method",method,"businessKey",key,"received",true,"independentObligation",independent));
    }
    @Test
    void counterCollectionReusesTheSelectedPaymentAcrossUc08Uc15AndUc19() throws Exception {
        long[] f=stayFixture("Counter obligation reuse",2),other=stayFixture("Other counter branch",1);
        String staff=linkedBearer("counter-reuse-login@example.test",fixtureUser("counter-reuse@example.test","!",role("RECEPTIONIST"),f[0]));
        String outsider=linkedBearer("counter-other-login@example.test",fixtureUser("counter-other@example.test","!",role("RECEPTIONIST"),other[0]));
        registerAndVerify("counter-reuse-guest@example.test");String guest=loginBearer("counter-reuse-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,f[1],day,day.plusDays(1));
        var selected=json.readTree(mvc.perform(post("/api/reservations/"+code+"/payments").header("Authorization",guest).contentType("application/json")
            .content("{\"method\":\"CASH\",\"plan\":\"FULL\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id=selected.path("reservationId").asLong(),payment=selected.path("intent").path("paymentId").asLong();
        String key=selected.path("intent").path("obligationKey").asText(),intent=selected.path("intent").path("id").asText();
        String url="/api/v1/reception/reservations/"+code+"/payments",body=counterReceipt(new java.math.BigDecimal("100"),"CASH",key,false);
        mvc.perform(post(url).header("Authorization",outsider).contentType("application/json").content(body)).andExpect(status().isNotFound());
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(((com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body)).put("received",false).toString()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_RECEIVED"));
        mvc.perform(get("/api/v1/reception/reservations/"+code).header("Authorization",staff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.detail.payments[0].obligationKey").value(key));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.paymentId").value(payment)).andExpect(jsonPath("$.changed").value(true))
            .andExpect(jsonPath("$.remainingAmount").value(0));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(false));
        mvc.perform(post("/api/reservations/"+id+"/payments/"+intent+"/collect-cash").header("Authorization",staff).contentType("application/json")
            .content("{\"cashReceived\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.intent.paymentStatus").value("PAID"));
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",id);
        mvc.perform(post("/api/reservations/"+id+"/checkout/payment").header("Authorization",staff).contentType("application/json")
            .content(json.writeValueAsString(Map.of("amount",100,"method","CASH","obligationKey",key))))
            .andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='COUNTER_PAYMENT_COLLECTED' AND entity_id=?",Integer.class,id));
        assertNotNull(jdbc.queryForObject("SELECT paid_at FROM hotel.payments WHERE id=?",java.sql.Timestamp.class,payment));
        String second=guestHold(guest,f[1],day,day.plusDays(1));
        mvc.perform(post("/api/v1/reception/reservations/"+second+"/payments").header("Authorization",staff).contentType("application/json").content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_KEY_CONFLICT"));
    }

    @Test
    void pendingCounterCollectionRequiresDepositAndConfirmsOnlyAfterSuccessfulReceipt() throws Exception {
        long[] f=stayFixture("Counter deposit threshold",4);
        String staff=linkedBearer("counter-deposit-login@example.test",fixtureUser("counter-deposit@example.test","!",role("RECEPTIONIST"),f[0]));
        String admin=maintenanceAdmin("counter-deposit-admin");
        registerAndVerify("counter-deposit-guest@example.test");String guest=loginBearer("counter-deposit-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        for(String method:List.of("CASH","MOCK_QR","MOCK_CARD")){
            String code=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
            String key=UUID.randomUUID().toString(),url="/api/v1/reception/reservations/"+code+"/payments",token=method.equals("MOCK_CARD")?admin:staff;
            mvc.perform(get("/api/v1/reception/reservations/"+code).header("Authorization",token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.collection.minimumAmount").value(30)).andExpect(jsonPath("$.collection.maximumAmount").value(100))
                .andExpect(jsonPath("$.detail.actions",org.hamcrest.Matchers.hasItem("RECORD_PAYMENT")));
            mvc.perform(post(url).header("Authorization",token).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("29.99"),method,key,true)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEPOSIT_REQUIRED"));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
            assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
            mvc.perform(post(url).header("Authorization",token).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("30"),method,key,true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reservationStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.paidAmount").value(30)).andExpect(jsonPath("$.remainingAmount").value(70));
            mvc.perform(post(url).header("Authorization",token).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("30"),method,key,true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(false));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        }
        String expired=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,expired);
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=clock_timestamp()-interval '1 second' WHERE id=?",id);
        mvc.perform(post("/api/v1/reception/reservations/"+expired+"/payments").header("Authorization",staff).contentType("application/json")
            .content(counterReceipt(new java.math.BigDecimal("30"),"CASH",UUID.randomUUID().toString(),true)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
    }

    @Test
    void counterCollectionUsesTheStayBillAndRollsBackRejectedReceiptsAndAuditFailures() throws Exception {
        long[] f=stayFixture("Counter bill and rollback",2);
        String email="counter-bill@example.test";String staff=linkedBearer("counter-bill-login@example.test",fixtureUser(email,"!",role("RECEPTIONIST"),f[0]));
        registerAndVerify("counter-bill-guest@example.test");String guest=loginBearer("counter-bill-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
        String code=guestHold(guest,f[1],day,day.plusDays(1));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",id);
        long service=jdbc.queryForObject("INSERT INTO hotel.services(branch_id,category,name,service_group,current_price) VALUES(?,'Other','Counter bill service','OTHER',20) RETURNING id",Long.class,f[0]);
        jdbc.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,1,20)",id,service);
        String url="/api/v1/reception/reservations/"+code+"/payments",key=UUID.randomUUID().toString();
        mvc.perform(get("/api/v1/reception/reservations/"+code).header("Authorization",staff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.collection.maximumAmount").value(120));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("120"),"CASH",key,false)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_OBLIGATION_REQUIRED"));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("121"),"CASH",key,true)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OVERPAYMENT"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(counterReceipt(new java.math.BigDecimal("120"),"CASH",key,true)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.remainingAmount").value(0));
        String pending=guestHold(guest,f[1],day,day.plusDays(1));
        var selection=json.readTree(mvc.perform(post("/api/reservations/"+pending+"/payments").header("Authorization",guest).contentType("application/json")
            .content("{\"method\":\"QR\",\"plan\":\"FULL\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long next=selection.path("reservationId").asLong(),payment=selection.path("intent").path("paymentId").asLong();
        String obligation=selection.path("intent").path("obligationKey").asText();
        var mock=applicationContext.getBean(com.Hotel.config.MockPaymentPolicy.class);
        try{ReflectionTestUtils.setField(mock,"enabled",false);
            mvc.perform(post("/api/v1/reception/reservations/"+pending+"/payments").header("Authorization",staff).contentType("application/json")
                .content(counterReceipt(new java.math.BigDecimal("100"),"MOCK_QR",obligation,false)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_PAYMENT_DISABLED"));
        }finally{ReflectionTestUtils.setField(mock,"enabled",true);}
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_counter_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects collection audit'; END; $$;
            CREATE TRIGGER reject_counter_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='COUNTER_PAYMENT_COLLECTED') EXECUTE FUNCTION hotel.reject_counter_audit_fixture();
            """);
        try{
            var payments=applicationContext.getBean(com.Hotel.Module_Payment.service.PaymentService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->payments.recordCollectedPayment(pending,new java.math.BigDecimal("100"),"MOCK_QR",obligation,true,false,
                email,jwt.readSession(staff.substring(7)),null));
        }finally{jdbc.execute("DROP TRIGGER reject_counter_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_counter_audit_fixture()");}
        assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,next));
        assertEquals("PENDING",jdbc.queryForObject("SELECT status::text FROM hotel.payments WHERE id=?",String.class,payment));
        assertEquals("ACTIVE",jdbc.queryForObject("SELECT state FROM hotel.payment_intents WHERE payment_id=?",String.class,payment));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,next));
    }

    @Test
    void concurrentCounterReceiptsSettleOneObligationAndAuditOnce() throws Exception {
        long[] f=stayFixture("Counter receipt race",1);
        String staff=linkedBearer("counter-race-login@example.test",fixtureUser("counter-race@example.test","!",role("RECEPTIONIST"),f[0]));
        registerAndVerify("counter-race-guest@example.test");String guest=loginBearer("counter-race-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(8);String code=guestHold(guest,f[1],day,day.plusDays(1));
        var selection=json.readTree(mvc.perform(post("/api/reservations/"+code+"/payments").header("Authorization",guest).contentType("application/json")
            .content("{\"method\":\"CASH\",\"plan\":\"FULL\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id=selection.path("reservationId").asLong();String key=selection.path("intent").path("obligationKey").asText();
        String body=counterReceipt(new java.math.BigDecimal("100"),"CASH",key,false);
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>>();
            for(int n=0;n<2;n++)futures.add(workers.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post("/api/v1/reception/reservations/"+code+"/payments")
                .header("Authorization",staff).contentType("application/json").content(body)).andReturn().getResponse();}));
            start.countDown();int changed=0;for(var future:futures){var response=future.get(20,TimeUnit.SECONDS);assertEquals(200,response.getStatus());if(json.readTree(response.getContentAsString()).path("changed").asBoolean())changed++;}assertEquals(1,changed);
        }finally{start.countDown();workers.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='COUNTER_PAYMENT_COLLECTED' AND entity_id=?",Integer.class,id));
    }

    @Test
    void supportCreationValidatesOwnerAndContentAndNotifiesOnlyTheBranchInbox() throws Exception {
        long[] f=stayFixture("Support create",1),other=stayFixture("Other support branch",1);
        registerAndVerify("support-owner@example.test");String owner=loginBearer("support-owner@example.test");
        registerAndVerify("support-stranger@example.test");String stranger=loginBearer("support-stranger@example.test");
        String reception=linkedBearer("support-reception-login@example.test",fixtureUser("support-reception@example.test","!",role("RECEPTIONIST"),f[0]));
        String elsewhere=linkedBearer("support-other-login@example.test",fixtureUser("support-other@example.test","!",role("RECEPTIONIST"),other[0]));
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(owner,f[1],day,day.plusDays(1));
        String url="/api/v1/bookings/mine/"+code+"/support",data="{\"type\":\"ROOM\",\"title\":\"  Room request  \",\"content\":\"  Please check the room  \"}";
        String before=jdbc.queryForObject("SELECT to_jsonb(r)::text FROM hotel.reservations r WHERE code=?",String.class,code);
        mvc.perform(post(url).header("Authorization",stranger).contentType("application/json").content(data)).andExpect(status().isNotFound());
        mvc.perform(post(url).header("Authorization",owner).contentType("application/json").content("{\"type\":\"ROOM\",\"title\":\"  \",\"content\":\"  \"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.title").exists()).andExpect(jsonPath("$.errors.content").exists());
        long request=json.readTree(mvc.perform(post(url).header("Authorization",owner).contentType("application/json").content(data))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("NEW")).andExpect(jsonPath("$.title").value("Room request"))
            .andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(post(url).header("Authorization",owner).contentType("application/json").content(data))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_SUPPORT_REQUEST_EXISTS")).andExpect(jsonPath("$.existingRequestId").value(request));
        mvc.perform(get(url).header("Authorization",owner)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(request));
        mvc.perform(get(url).header("Authorization",stranger)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reception/support-requests").header("Authorization",reception)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value(request)).andExpect(jsonPath("$.nextAfterId").value(request));
        mvc.perform(get("/api/v1/reception/support-requests").header("Authorization",elsewhere)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/v1/reception/support-requests").header("Authorization",owner)).andExpect(status().isForbidden());
        assertEquals(before,jdbc.queryForObject("SELECT to_jsonb(r)::text FROM hotel.reservations r WHERE code=?",String.class,code));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='SUPPORT_REQUEST_CREATED' AND entity_id=?",Integer.class,request));
    }

    @Test
    void supportRepliesAreSeparateAndMoveNewRequestsToProcessing() throws Exception {
        long[] f=stayFixture("Support replies",1);
        registerAndVerify("support-reply-owner@example.test");String owner=loginBearer("support-reply-owner@example.test");
        String staff=linkedBearer("support-reply-staff-login@example.test",fixtureUser("support-reply-staff@example.test","!",role("RECEPTIONIST"),f[0]));
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(owner,f[1],day,day.plusDays(1));
        long request=json.readTree(mvc.perform(post("/api/v1/bookings/mine/"+code+"/support").header("Authorization",owner)
                .contentType("application/json").content("{\"type\":\"OTHER\",\"title\":\"Need help\",\"content\":\"Please reply\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("NEW"))
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
        String replies="/api/v1/reception/support-requests/"+request+"/replies";
        mvc.perform(get(replies).header("Authorization",staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/bookings/mine/support/"+request+"/replies").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        registerAndVerify("empty-replies-stranger@example.test");
        String stranger=loginBearer("empty-replies-stranger@example.test");
        mvc.perform(get("/api/v1/bookings/mine/support/"+request+"/replies").header("Authorization",stranger))
                .andExpect(status().isNotFound());
        long[] other=stayFixture("Empty replies other branch",1);
        String outside=linkedBearer("empty-replies-outside-login@example.test",
                fixtureUser("empty-replies-outside@example.test","!",role("RECEPTIONIST"),other[0]));
        mvc.perform(get(replies).header("Authorization",outside)).andExpect(status().isNotFound());

        mvc.perform(post(replies).header("Authorization",owner).contentType("application/json").content("{\"message\":\"Hello\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(replies).header("Authorization",staff).contentType("application/json").content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(replies).header("Authorization",staff).contentType("application/json").content("{\"message\":\"First reply\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.requestId").value(request)).andExpect(jsonPath("$.message").value("First reply"));
        assertEquals("PROCESSING",jdbc.queryForObject("SELECT status FROM hotel.support_requests WHERE id=?",String.class,request));
        mvc.perform(post(replies).header("Authorization",staff).contentType("application/json").content("{\"message\":\"Second reply\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.message").value("Second reply"));
        mvc.perform(get(replies).header("Authorization",staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].message").value("First reply"))
                .andExpect(jsonPath("$[1].message").value("Second reply"));
        mvc.perform(get("/api/v1/bookings/mine/support/"+request+"/replies").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.support_replies WHERE request_id=?",Integer.class,request));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='SUPPORT_REPLY_CREATED' AND entity_name='support_replies' AND after_data->>'requestId'=?",Integer.class,Long.toString(request)));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests n JOIN hotel.reservations r ON r.id=n.reservation_id WHERE r.code=? AND n.event_key LIKE 'support-reply:%'",Integer.class,code));
    }

    @Test
    void concurrentSupportCreationWarnsOnceAndAuditFailureLeavesNoRequest() throws Exception {
        long[] f=stayFixture("Support race",1);
        registerAndVerify("support-race@example.test");String owner=loginBearer("support-race@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(owner,f[1],day,day.plusDays(1));
        String url="/api/v1/bookings/mine/"+code+"/support",data="{\"type\":\"PAYMENT\",\"title\":\"Payment question\",\"content\":\"Please explain payment\"}";
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<2;i++)futures.add(workers.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post(url).header("Authorization",owner).contentType("application/json").content(data)).andReturn().getResponse().getStatus();}));
            start.countDown();var statuses=new java.util.ArrayList<Integer>();for(var future:futures)statuses.add(future.get(20,TimeUnit.SECONDS));statuses.sort(Integer::compareTo);assertEquals(List.of(201,409),statuses);
        }finally{start.countDown();workers.shutdownNow();}
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_support_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects support audit'; END; $$;
            CREATE TRIGGER reject_support_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='SUPPORT_REQUEST_CREATED') EXECUTE FUNCTION hotel.reject_support_audit_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_HoTro.service.SupportService.class);
            var draft=new com.Hotel.Module_HoTro.entity.SupportRequest.Draft(com.Hotel.Module_HoTro.entity.SupportRequest.Type.OTHER,"Other question","Details");
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.create(jwt.readSession(owner.substring(7)),code,draft,null));
        }finally{jdbc.execute("DROP TRIGGER reject_support_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_support_audit_fixture()");}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.support_requests s JOIN hotel.reservations r ON r.id=s.reservation_id WHERE r.code=?",Integer.class,code));
    }

    @Test
    void supportCloseAndReopenPreserveScopeWindowHistoryAndReceptionUpdates() throws Exception {
        long[] f=stayFixture("Support lifecycle",1),other=stayFixture("Other support lifecycle",1);
        registerAndVerify("support-lifecycle-owner@example.test");String owner=loginBearer("support-lifecycle-owner@example.test");
        registerAndVerify("support-lifecycle-other@example.test");String stranger=loginBearer("support-lifecycle-other@example.test");
        String staff=linkedBearer("support-lifecycle-staff-login@example.test",fixtureUser("support-lifecycle-staff@example.test","!",role("RECEPTIONIST"),f[0]));
        String outsider=linkedBearer("support-lifecycle-outsider-login@example.test",fixtureUser("support-lifecycle-outsider@example.test","!",role("RECEPTIONIST"),other[0]));
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(owner,f[1],day,day.plusDays(1));
        long id=json.readTree(mvc.perform(post("/api/v1/bookings/mine/"+code+"/support").header("Authorization",owner).contentType("application/json")
            .content("{\"type\":\"ROOM\",\"title\":\"Room issue\",\"content\":\"Details\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        String close="/api/v1/reception/support-requests/"+id+"/close",reopen="/api/v1/bookings/mine/support/"+id+"/reopen";
        mvc.perform(post(close).header("Authorization",outsider)).andExpect(status().isNotFound());
        mvc.perform(post(close).header("Authorization",owner)).andExpect(status().isForbidden());
        String first=mvc.perform(post(close).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"))
            .andReturn().getResponse().getContentAsString();
        mvc.perform(post(close).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.resolvedAt").value(json.readTree(first).path("resolvedAt").asText()));
        long event=jdbc.queryForObject("SELECT max(id) FROM hotel.audit_logs WHERE entity_name='support_requests' AND entity_id=?",Long.class,id);
        mvc.perform(post(reopen).header("Authorization",stranger).contentType("application/json").content("{\"reason\":\"Still broken\"}")).andExpect(status().isNotFound());
        mvc.perform(post(reopen).header("Authorization",owner).contentType("application/json").content("{\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(reopen).header("Authorization",owner).contentType("application/json").content("{\"reason\":\"Still broken\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROCESSING"));
        mvc.perform(get("/api/v1/reception/support-requests/updates").header("Authorization",staff).param("afterEventId",Long.toString(event)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].requestId").value(id))
            .andExpect(jsonPath("$.items[0].action").value("SUPPORT_REQUEST_REOPENED")).andExpect(jsonPath("$.items[0].reason").value("Still broken"));
        mvc.perform(get("/api/v1/reception/support-requests/updates").header("Authorization",outsider).param("afterEventId",Long.toString(event)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(post(reopen).header("Authorization",owner).contentType("application/json").content("{\"reason\":\"Again\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUPPORT_NOT_RESOLVED"));
        mvc.perform(post(close).header("Authorization",staff)).andExpect(status().isOk());
        jdbc.update("UPDATE hotel.support_requests SET resolved_at=clock_timestamp()-interval '7 days 1 second' WHERE id=?",id);
        mvc.perform(post(reopen).header("Authorization",owner).contentType("application/json").content("{\"reason\":\"Too late\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUPPORT_REOPEN_WINDOW_CLOSED"));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='SUPPORT_REQUEST_RESOLVED' AND entity_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='SUPPORT_REQUEST_REOPENED' AND entity_id=?",Integer.class,id));
        assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE code=?",String.class,code));
    }

    @Test
    void supportStateChangesRollBackWhenAuditCannotBeWritten() throws Exception {
        long[] f=stayFixture("Support transition rollback",1);
        registerAndVerify("support-transition-owner@example.test");String owner=loginBearer("support-transition-owner@example.test");
        String email="support-transition-staff@example.test";
        String staff=linkedBearer("support-transition-staff-login@example.test",fixtureUser(email,"!",role("RECEPTIONIST"),f[0]));
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(owner,f[1],day,day.plusDays(1));
        var service=applicationContext.getBean(com.Hotel.Module_HoTro.service.SupportService.class);
        var request=service.create(jwt.readSession(owner.substring(7)),code,new com.Hotel.Module_HoTro.entity.SupportRequest.Draft(com.Hotel.Module_HoTro.entity.SupportRequest.Type.OTHER,"Question","Details"),null);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_support_transition_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects support transition audit'; END; $$;
            CREATE TRIGGER reject_support_transition_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action IN ('SUPPORT_REQUEST_RESOLVED','SUPPORT_REQUEST_REOPENED')) EXECUTE FUNCTION hotel.reject_support_transition_fixture();
            """);
        try{
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.close(email,jwt.readSession(staff.substring(7)),request.id(),null));
            assertEquals("NEW",jdbc.queryForObject("SELECT status FROM hotel.support_requests WHERE id=?",String.class,request.id()));
            jdbc.update("UPDATE hotel.support_requests SET status='RESOLVED',resolved_at=clock_timestamp() WHERE id=?",request.id());
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.reopen(jwt.readSession(owner.substring(7)),request.id(),"Not solved",null));
            assertEquals("RESOLVED",jdbc.queryForObject("SELECT status FROM hotel.support_requests WHERE id=?",String.class,request.id()));
        }finally{jdbc.execute("DROP TRIGGER reject_support_transition_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_support_transition_fixture()");}
    }

    @Test
    void staffNotesEditsAreScopedVersionedAuditedAndRejectAllOtherFields() throws Exception {
        long[] f=stayFixture("Staff notes",1),other=stayFixture("Other staff notes",1);
        long actor=fixtureUser("notes-staff@example.test","!",role("RECEPTIONIST"),f[0]);String staff=linkedBearer("notes-staff-login@example.test",actor);
        String outsider=linkedBearer("notes-other-login@example.test",fixtureUser("notes-other@example.test","!",role("RECEPTIONIST"),other[0]));
        String admin=maintenanceAdmin("notes-admin");
        registerAndVerify("notes-guest@example.test");String guest=loginBearer("notes-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(guest,f[1],day,day.plusDays(1));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        int version=jdbc.queryForObject("SELECT version FROM hotel.reservations WHERE id=?",Integer.class,id);
        String url="/api/v1/reception/reservations/"+code+"/notes",body=json.writeValueAsString(Map.of("expectedVersion",version,"specialRequests","Quiet room"));
        mvc.perform(patch(url).header("Authorization",outsider).contentType("application/json").content(body)).andExpect(status().isNotFound());
        mvc.perform(patch(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(patch(url).header("Authorization",staff).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(version+1)).andExpect(jsonPath("$.specialRequests").value("Quiet room"));
        mvc.perform(patch(url).header("Authorization",staff).contentType("application/json").content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_RESERVATION_VERSION"));
        for(String invalid:List.of("{}","{\"expectedVersion\":1.2,\"specialRequests\":\"Text\"}","{\"expectedVersion\":0,\"specialRequests\":42}",
            "{\"expectedVersion\":0,\"specialRequests\":\"Text\",\"quotedTotal\":0}","{\"expectedVersion\":0,\"specialRequests\":\"Text\",\"guest\":{}}"))
            mvc.perform(patch(url).header("Authorization",staff).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/reception/reservations/"+code).header("Authorization",staff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.detail.actions",org.hamcrest.Matchers.hasItem("EDIT_NOTES")));
        mvc.perform(patch(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":"+(version+1)+",\"specialRequests\":null}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(version+2));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='RESERVATION_NOTES_UPDATED' AND entity_id=?",Integer.class,id));
        assertEquals(actor,jdbc.queryForObject("SELECT actor_id FROM hotel.audit_logs WHERE action='RESERVATION_NOTES_UPDATED' AND entity_id=? ORDER BY id LIMIT 1",Long.class,id));
        assertEquals("Quiet room",jdbc.queryForObject("SELECT after_data->>'specialRequests' FROM hotel.audit_logs WHERE action='RESERVATION_NOTES_UPDATED' AND entity_id=? ORDER BY id LIMIT 1",String.class,id));
        for(String state:List.of("CHECKED_OUT","CANCELLED","NO_SHOW")){
            jdbc.update("UPDATE hotel.reservations SET status=?::hotel.reservation_status WHERE id=?",state,id);
            mvc.perform(patch(url).header("Authorization",staff).contentType("application/json").content("{\"expectedVersion\":"+(version+2)+",\"specialRequests\":\"Change\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESERVATION_READ_ONLY"));
        }
        assertEquals(100,jdbc.queryForObject("SELECT quoted_total::integer FROM hotel.reservations WHERE id=?",Integer.class,id));
    }

    @Test
    void concurrentNotesEditsHaveOneWinnerAndAuditFailureRollsBackTheNote() throws Exception {
        long[] f=stayFixture("Notes race",1);
        String email="notes-race-staff@example.test";String staff=linkedBearer("notes-race-staff-login@example.test",fixtureUser(email,"!",role("RECEPTIONIST"),f[0]));
        registerAndVerify("notes-race-guest@example.test");String guest=loginBearer("notes-race-guest@example.test");
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(guest,f[1],day,day.plusDays(1));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        int version=jdbc.queryForObject("SELECT version FROM hotel.reservations WHERE id=?",Integer.class,id);
        var start=new CountDownLatch(1);var workers=Executors.newFixedThreadPool(2);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(String note:List.of("First","Second"))futures.add(workers.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(patch("/api/v1/reception/reservations/"+code+"/notes")
                .header("Authorization",staff).contentType("application/json").content(json.writeValueAsString(Map.of("expectedVersion",version,"specialRequests",note)))).andReturn().getResponse().getStatus();}));
            start.countDown();var statuses=new java.util.ArrayList<Integer>();for(var future:futures)statuses.add(future.get(20,TimeUnit.SECONDS));statuses.sort(Integer::compareTo);assertEquals(List.of(200,409),statuses);
        }finally{start.countDown();workers.shutdownNow();}
        String before=jdbc.queryForObject("SELECT special_requests FROM hotel.reservations WHERE id=?",String.class,id);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_notes_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects notes audit'; END; $$;
            CREATE TRIGGER reject_notes_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='RESERVATION_NOTES_UPDATED') EXECUTE FUNCTION hotel.reject_notes_audit_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.ReservationCommandService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.updateNotes(email,jwt.readSession(staff.substring(7)),code,version+1,"Rollback",null));
        }finally{jdbc.execute("DROP TRIGGER reject_notes_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_notes_audit_fixture()");}
        assertEquals(before,jdbc.queryForObject("SELECT special_requests FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(version+1,jdbc.queryForObject("SELECT version FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='RESERVATION_NOTES_UPDATED' AND entity_id=?",Integer.class,id));
    }

    @Test
    void legacyAuditWritersRecordDirectPeerWithoutTrustingForwardingHeaders() throws Exception {
        long[] f=stayFixture("Legacy audit peer",1);
        long actor=fixtureUser("legacy-audit-staff@example.test","!",role("RECEPTIONIST"),f[0]);String staff=linkedBearer("legacy-audit-staff-login@example.test",actor);
        String admin=maintenanceAdmin("legacy-audit-admin");
        registerAndVerify("legacy-audit-guest@example.test");String guest=loginBearer("legacy-audit-guest@example.test");
        UUID account=accounts.findByEmail("legacy-audit-guest@example.test").orElseThrow().getId();
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);String code=guestHold(guest,f[1],day,day.plusDays(1));
        var selected=json.readTree(mvc.perform(post("/api/reservations/"+code+"/payments").header("Authorization",guest).contentType("application/json")
            .content("{\"method\":\"CASH\",\"plan\":\"FULL\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id=selected.path("reservationId").asLong();String intent=selected.path("intent").path("id").asText();
        String ip="203.0.113.81";
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr(ip);return r;};
        mvc.perform(post("/api/reservations/"+id+"/payments/"+intent+"/collect-cash").header("Authorization",staff).header("X-Forwarded-For","198.51.100.99")
            .with(remote).contentType("application/json").content("{\"cashReceived\":true}")).andExpect(status().isOk());
        assertEquals(ip,jdbc.queryForObject("SELECT host(ip) FROM hotel.audit_logs WHERE action='CASH_COLLECTED' AND entity_id=?",String.class,id));
        assertEquals(actor,jdbc.queryForObject("SELECT actor_id FROM hotel.audit_logs WHERE action='CASH_COLLECTED' AND entity_id=?",Long.class,id));
        mvc.perform(post("/api/v1/accounts/me/password").header("Authorization",guest).header("X-Forwarded-For","198.51.100.99").with(remote).contentType("application/json")
            .content("{\"matKhauCu\":\"SampleOnly123\",\"matKhauMoi\":\"ChangedSample123\",\"nhapLaiMatKhauMoi\":\"ChangedSample123\"}"))
            .andExpect(status().isOk());
        assertEquals(ip,jdbc.queryForObject("SELECT host(ip) FROM hotel.account_audit_logs WHERE action='PASSWORD_CHANGED' AND target_account_id=?",String.class,account));
        long branch=json.readTree(mvc.perform(post("/api/v1/management/branches").header("Authorization",admin).with(remote).contentType("application/json")
            .content(json.writeValueAsString(Map.of("name","Audit peer "+UUID.randomUUID(),"address","Address","city","City","phone","0901234567","checkinTime","14:00","checkoutTime","12:00"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        assertEquals(ip,jdbc.queryForObject("SELECT host(ip) FROM hotel.audit_logs WHERE action='BRANCH_CREATED' AND entity_id=?",String.class,branch));
        assertFalse(jdbc.queryForObject("SELECT after_data::text FROM hotel.account_audit_logs WHERE action='PASSWORD_CHANGED' AND target_account_id=?",String.class,account).contains("ChangedSample"));
    }

    @Test
    void bookingHoldRecordsItsVerifiedActorAndSnapshotOnlyOnceAndRollsBackIfAuditFails() throws Exception {
        long[] f=stayFixture("Hold business audit",1);
        registerAndVerify("hold-business-audit@example.test");String guest=loginBearer("hold-business-audit@example.test");
        long actor=jdbc.queryForObject("SELECT l.user_id FROM hotel.account_user_links l JOIN hotel.account a ON a.id=l.account_id WHERE a.email='hold-business-audit@example.test'",Long.class);
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        String key=UUID.randomUUID().toString(),body=json.writeValueAsString(Map.of("maLoaiPhong","hotel:"+f[1],"soLuongPhong",1,"soKhach",2,"ngayNhan",day,"ngayTra",day.plusDays(1)));
        var remote=(org.springframework.test.web.servlet.request.RequestPostProcessor)r->{r.setRemoteAddr("203.0.113.82");return r;};
        String code=mvc.perform(post("/api/v1/bookings/hold").header("Authorization",guest).header("Idempotency-Key",key).with(remote).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization",guest).header("Idempotency-Key",key).with(remote).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andExpect(content().string(code));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        var row=jdbc.queryForMap("SELECT actor_id,host(ip) AS ip,after_data::text AS payload FROM hotel.audit_logs WHERE action='CUSTOMER_HOLD_CREATED' AND entity_id=?",id);
        assertEquals(actor,((Number)row.get("actor_id")).longValue());assertEquals("203.0.113.82",row.get("ip"));
        var payload=json.readTree(row.get("payload").toString());assertEquals(2,payload.path("guestCount").asInt());assertEquals(f[1],payload.path("rooms").get(0).path("roomTypeId").asLong());
        assertEquals(key,payload.path("requestId").asText());assertFalse(payload.has("email"));
        jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE id=?",id);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_hold_audit_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects hold business audit'; END; $$;
            CREATE TRIGGER reject_hold_audit_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='CUSTOMER_HOLD_CREATED') EXECUTE FUNCTION hotel.reject_hold_audit_fixture();
            """);
        UUID failed=UUID.randomUUID();
        try{
            var request=new BookingRequestDTO("hotel:"+f[1],1,day,day.plusDays(1),null,2);
            assertThrows(org.springframework.dao.DataAccessException.class,()->canonical.hold(request,"hold-business-audit@example.test",failed));
        }finally{jdbc.execute("DROP TRIGGER reject_hold_audit_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_hold_audit_fixture()");}
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE request_id=?",Integer.class,failed));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
    }

    @Test
    void managedAccountsFilterEffectiveBusinessRoleAndAccountStatusWithoutExposingCredentials() throws Exception {
        long[] f=stayFixture("Managed account list",1);
        String admin=maintenanceAdmin("managed-list-admin");
        long cleaner=fixtureUser("managed-list-cleaner@example.test","!",role("HOUSEKEEPING"),f[0]);
        String cleanerToken=linkedBearer("managed-list-cleaner-login@example.test",cleaner);
        UUID cleanerAccount=jwt.readSession(cleanerToken.substring(7)).accountId();
        var locked=account("managed-list-locked@example.test","ROLE_RECEPTIONIST","BI_KHOA");
        String url="/api/v1/management/accounts";
        mvc.perform(get(url).header("Authorization",cleanerToken)).andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization",admin).param("role","HOUSEKEEPING").param("branchId",Long.toString(f[0])).param("status","DA_KICH_HOAT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].accountId").value(cleanerAccount.toString()))
            .andExpect(jsonPath("$[0].role").value("HOUSEKEEPING")).andExpect(jsonPath("$[0].accountRole").value("ROLE_USER"))
            .andExpect(jsonPath("$[0].branchId").value(f[0])).andExpect(jsonPath("$[0].matKhau").doesNotExist())
            .andExpect(jsonPath("$[0].tokenVersion").doesNotExist());
        mvc.perform(get(url).header("Authorization",admin).param("role","GUEST").param("branchId",Long.toString(f[0])))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(url).header("Authorization",admin).param("role","RECEPTIONIST").param("status","BI_KHOA"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.accountId=='"+locked.getId()+"')].status").value("BI_KHOA"));
        mvc.perform(get(url).header("Authorization",admin).param("role","INVALID")).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",admin).param("status","INVALID")).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",admin).param("branchId","-1")).andExpect(status().isBadRequest());
        assertEquals("ROLE_USER",accounts.findById(cleanerAccount).orElseThrow().getVaiTro());
        assertEquals("HOUSEKEEPING",jdbc.queryForObject("SELECT r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?",String.class,cleaner));
    }

    @Test
    void adminCreatesLinkedStaffAndFirstPasswordLinkWithoutExposingCredentials() throws Exception {
        long[] f=stayFixture("Create staff",1);
        String admin=maintenanceAdmin("staff-create-admin");
        for(String role:List.of("RECEPTIONIST","HOUSEKEEPING","ADMIN")){
            role(role);
            String email="created-"+role.toLowerCase(java.util.Locale.ROOT)+"@example.test";
            var body=new java.util.HashMap<String,Object>();
            body.put("fullName","New staff");body.put("email","  "+email.toUpperCase(java.util.Locale.ROOT)+"  ");
            body.put("phone","0901234567");body.put("role",role);
            if(!role.equals("ADMIN"))body.put("branchId",f[0]);
            var response=mvc.perform(post("/api/v1/management/accounts").header("Authorization",admin)
                .contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value(role))
                .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.token").doesNotExist())
                .andReturn().getResponse().getContentAsString();
            var created=json.readTree(response);UUID id=UUID.fromString(created.path("accountId").asText());
            var linked=jdbc.queryForMap("SELECT u.id,u.branch_id,r.code FROM hotel.account_user_links l JOIN hotel.users u ON u.id=l.user_id JOIN hotel.roles r ON r.id=u.role_id WHERE l.account_id=?",id);
            assertEquals(role,linked.get("code"));assertEquals(role.equals("ADMIN")?null:f[0],linked.get("branch_id"));
            assertEquals(created.path("userId").asLong(),((Number)linked.get("id")).longValue());
            assertEquals("ROLE_"+role,accounts.findById(id).orElseThrow().getVaiTro());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='RESET_PASSWORD' AND status='PENDING'",Integer.class,id));
            String token=jdbc.queryForObject("SELECT token FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",String.class,id);
            mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json")
                .content(json.writeValueAsString(Map.of("token",token,"matKhauMoi","SampleOnly123","nhapLaiMatKhauMoi","SampleOnly123"))))
                .andExpect(status().isOk());
            assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("SampleOnly123",accounts.findById(id).orElseThrow().getMatKhau()));
            var login=mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("email",email,"matKhau","SampleOnly123")))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            String signedIn="Bearer "+json.readTree(login).path("data").path("token").asText();
            mvc.perform(get("/api/v1/management/accounts").header("Authorization",signedIn))
                .andExpect(role.equals("ADMIN")?status().isOk():status().isForbidden());
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='STAFF_ACCOUNT_CREATED' AND entity_id=?",Integer.class,created.path("userId").asLong()));
        }
    }

    @Test
    void staffCreationRejectsInvalidRolesBranchesDuplicatesAndUnauthorizedCallers() throws Exception {
        long[] f=stayFixture("Invalid staff",1);String admin=maintenanceAdmin("invalid-staff-admin");
        String url="/api/v1/management/accounts";
        var body=new java.util.HashMap<String,Object>(Map.of("fullName","Staff","email","invalid-staff@example.test","phone","0901234567","role","RECEPTIONIST"));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.put("branchId",f[0]);body.put("role","ADMIN");
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.put("role","MANAGER");
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.put("role","RECEPTIONIST");jdbc.update("UPDATE hotel.branches SET active=false WHERE id=?",f[0]);
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        assertFalse(accounts.existsByEmail(body.get("email").toString()));
        jdbc.update("UPDATE hotel.branches SET active=true WHERE id=?",f[0]);
        String guest=linkedBearer("create-staff-guest-login@example.test",
            fixtureUser("create-staff-guest@example.test","!",role("GUEST"),null));
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isForbidden());
        fixtureUser(body.get("email").toString(),"!",role("RECEPTIONIST"),f[0]);
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isConflict());
        assertFalse(accounts.existsByEmail(body.get("email").toString()));
        account("duplicate-account-staff@example.test","ROLE_USER","DA_KICH_HOAT");body.put("email","duplicate-account-staff@example.test");
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isConflict());
    }

    @Test
    void staffCreationRollsBackAccountIdentityTokenAndMailWhenAuditFails() {
        long[] f=stayFixture("Staff rollback",1);String admin=maintenanceAdmin("staff-rollback-admin");
        role("HOUSEKEEPING");
        var session=jwt.readSession(admin.substring(7));String email="staff-rollback-admin@example.test";
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_staff_creation_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects staff creation audit'; END; $$;
            CREATE TRIGGER reject_staff_creation_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action='STAFF_ACCOUNT_CREATED') EXECUTE FUNCTION hotel.reject_staff_creation_fixture();
            """);
        try{
            var service=applicationContext.getBean(com.Hotel.Module_TaiKhoan.service.StaffAccountService.class);
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.create(email,session,
                new com.Hotel.Module_TaiKhoan.entity.StaffAccountDraft("Rollback staff","rollback-staff@example.test","0901234567","HOUSEKEEPING",f[0])));
        }finally{jdbc.execute("DROP TRIGGER reject_staff_creation_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_staff_creation_fixture()");}
        assertFalse(accounts.existsByEmail("rollback-staff@example.test"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.users WHERE email='rollback-staff@example.test'",Integer.class));
    }

    @Test
    void adminResendsStaffPasswordLinkThroughUc03WithoutChangingPasswordOrSessionUntilUsed() throws Exception {
        String admin=maintenanceAdmin("resend-staff-admin");long[] f=stayFixture("Resend staff",1);
        long staff=fixtureUser("resend-staff@example.test","!",role("RECEPTIONIST"),f[0]);
        String bearer=linkedBearer("resend-staff-login@example.test",staff);UUID target=jwt.readSession(bearer.substring(7)).accountId();
        setPasswordLinkFixturePassword(target);
        var before=accounts.findById(target).orElseThrow();String hash=before.getMatKhau();int version=before.getTokenVersion();
        auth.forgotPassword(before.getEmail());
        mvc.perform(post("/api/v1/management/accounts/"+target+"/password-link").header("Authorization",admin)
            .header("X-Forwarded-For","198.51.100.99").with(r->{r.setRemoteAddr("203.0.113.83");return r;}))
            .andExpect(status().isAccepted()).andExpect(content().string(""));
        assertEquals(hash,accounts.findById(target).orElseThrow().getMatKhau());
        assertEquals(version,accounts.findById(target).orElseThrow().getTokenVersion());
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",Integer.class,target));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='RESET_PASSWORD'",Integer.class,target));
        var audit=jdbc.queryForMap("SELECT actor_account_id,host(ip) AS ip,after_data::text AS payload FROM hotel.account_audit_logs WHERE action='ACCOUNT_PASSWORD_LINK_REQUESTED' AND target_account_id=?",target);
        assertEquals(jwt.readSession(admin.substring(7)).accountId(),audit.get("actor_account_id"));
        assertEquals("203.0.113.83",audit.get("ip"));
        var payload=json.readTree(audit.get("payload").toString());assertEquals("RESET_PASSWORD",payload.path("purpose").asText());
        assertFalse(payload.has("token"));assertFalse(payload.has("password"));assertFalse(payload.has("email"));
        String token=jdbc.queryForObject("SELECT token FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD' ORDER BY ngay_het_han DESC LIMIT 1",String.class,target);
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json")
            .content(json.writeValueAsString(Map.of("token",token,"matKhauMoi","SampleOnly456","nhapLaiMatKhauMoi","SampleOnly456"))))
            .andExpect(status().isOk());
        assertEquals(version+1,accounts.findById(target).orElseThrow().getTokenVersion());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",Integer.class,target));
    }

    @Test
    void passwordLinkResendChecksUc03StateAndSupportsGuestAndUnlinkedAccounts() throws Exception {
        String admin=maintenanceAdmin("resend-invalid-admin");long[] f=stayFixture("Invalid resend",1);
        String reception=linkedBearer("resend-operator-login@example.test",fixtureUser("resend-operator@example.test","!",role("RECEPTIONIST"),f[0]));
        UUID target=jwt.readSession(reception.substring(7)).accountId();String url="/api/v1/management/accounts/"+target+"/password-link";
        setPasswordLinkFixturePassword(target);
        mvc.perform(post(url).header("Authorization",reception)).andExpect(status().isForbidden());
        for(String state:List.of("BI_KHOA","CHO_XAC_THUC")){
            jdbc.update("UPDATE hotel.account SET trang_thai=? WHERE id=?",state,target);
            mvc.perform(post(url).header("Authorization",admin)).andExpect(status().isConflict());
        }
        jdbc.update("UPDATE hotel.account SET trang_thai='DA_KICH_HOAT',mat_khau=NULL,auth_provider='GOOGLE' WHERE id=?",target);
        mvc.perform(post(url).header("Authorization",admin)).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?",Integer.class,target));
        String guest=linkedBearer("resend-guest-login@example.test",fixtureUser("resend-guest@example.test","!",role("GUEST"),null));
        UUID guestId=jwt.readSession(guest.substring(7)).accountId();
        setPasswordLinkFixturePassword(guestId);
        mvc.perform(post("/api/v1/management/accounts/"+guestId+"/password-link").header("Authorization",admin)).andExpect(status().isAccepted());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?",Integer.class,guestId));
        var unlinked=account("resend-unlinked@example.test","ROLE_USER","DA_KICH_HOAT");
        setPasswordLinkFixturePassword(unlinked.getId());
        mvc.perform(post("/api/v1/management/accounts/"+unlinked.getId()+"/password-link").header("Authorization",admin)).andExpect(status().isAccepted());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?",Integer.class,unlinked.getId()));
    }

    @Test
    void staffPasswordLinkAuditFailureRollsBackUc03TokenAndOutboxAndStaleAdminIsRejected() {
        String admin=maintenanceAdmin("resend-rollback-admin");var session=jwt.readSession(admin.substring(7));
        long[] f=stayFixture("Resend rollback",1);
        String targetToken=linkedBearer("resend-rollback-login@example.test",fixtureUser("resend-rollback@example.test","!",role("RECEPTIONIST"),f[0]));
        UUID target=jwt.readSession(targetToken.substring(7)).accountId();
        setPasswordLinkFixturePassword(target);
        var service=applicationContext.getBean(com.Hotel.Module_TaiKhoan.service.StaffAccountService.class);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_staff_password_link_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'fixture rejects password link audit'; END; $$;
            CREATE TRIGGER reject_staff_password_link_fixture BEFORE INSERT ON hotel.account_audit_logs FOR EACH ROW
              WHEN(NEW.action='ACCOUNT_PASSWORD_LINK_REQUESTED') EXECUTE FUNCTION hotel.reject_staff_password_link_fixture();
            """);
        try{
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.resendPasswordLink("resend-rollback-admin@example.test",session,target));
        }finally{jdbc.execute("DROP TRIGGER reject_staff_password_link_fixture ON hotel.account_audit_logs; DROP FUNCTION hotel.reject_staff_password_link_fixture()");}
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?",Integer.class,target));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?",Integer.class,target));
        jdbc.update("UPDATE hotel.account SET token_version=token_version+1 WHERE id=?",session.accountId());
        assertThrows(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class,
            ()->service.resendPasswordLink("resend-rollback-admin@example.test",session,target));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?",Integer.class,target));
    }

    @Test
    void passwordLinkResendKeepsVerifiedLegacyBasicActorWhenItHasNoAccountLink() throws Exception {
        String email="resend-basic-admin@example.test";
        String hash=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("BasicSample123");
        long actor=fixtureUser(email,hash,role("ADMIN"),null);
        var target=account("resend-basic-target@example.test","ROLE_USER","DA_KICH_HOAT");
        setPasswordLinkFixturePassword(target.getId());
        String authorization="Basic "+java.util.Base64.getEncoder().encodeToString((email+":BasicSample123").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(post("/api/v1/management/accounts/"+target.getId()+"/password-link").header("Authorization",authorization))
            .andExpect(status().isAccepted());
        var audit=jdbc.queryForMap("SELECT actor_id,after_data::text AS payload FROM hotel.audit_logs WHERE action='ACCOUNT_PASSWORD_LINK_REQUESTED' AND actor_id=?",actor);
        assertEquals(actor,((Number)audit.get("actor_id")).longValue());
        assertEquals(target.getId().toString(),json.readTree(audit.get("payload").toString()).path("accountId").asText());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",Integer.class,target.getId()));
    }

    private void setPasswordLinkFixturePassword(UUID account){
        jdbc.update("UPDATE hotel.account SET mat_khau=? WHERE id=?",
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("SampleOnly123"),account);
    }

    private WalkInBooking.Request walkInRequest(long[] f,Long customer,String email,BookingPlacement.PaymentMode mode,java.math.BigDecimal amount){
        LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(40);
        return new WalkInBooking.Request(new BookingPlacement.Draft(f[0],day,day.plusDays(2),1,List.of(new BookingPlacement.Item(f[1],1))),
            customer,customer==null?new WalkInBooking.NewGuest("Walk-in Guest",email,"0901234567","PASSPORT-EXAMPLE"):null,
            null,"Counter request",null,mode,amount,amount.signum()>0?"CASH":null,amount.signum()>0,true);
    }
    private String walkInStaff(String key,long branch){return linkedBearer(key+"-login@example.test",fixtureUser(key+"@example.test","!",role("RECEPTIONIST"),branch));}
    private String walkInQuote(String staff,WalkInBooking.Request request)throws Exception{
        var result=mvc.perform(post("/api/v1/reception/walk-in/preview").header("Authorization",staff).contentType("application/json").content(json.writeValueAsString(request)))
            .andExpect(status().isOk()).andReturn();return json.readTree(result.getResponse().getContentAsString()).path("quoteToken").asText();
    }
    private org.springframework.test.web.servlet.ResultActions walkInConfirm(String staff,WalkInBooking.Request request,UUID key,String quote)throws Exception{
        return mvc.perform(post("/api/v1/reception/walk-in/confirm").header("Authorization",staff).header("Idempotency-Key",key.toString())
            .contentType("application/json").content(json.writeValueAsString(Map.of("request",request,"quoteToken",quote))));
    }
    @Test
    void walkInWithoutEmailCreatesCustomerOnlyAtConfirmationAndUnpaidBookingNeverExpires()throws Exception{
        long[] f=stayFixture("Walk-in without account",1);String staff=walkInStaff("walk-in-new",f[0]);
        var request=walkInRequest(f,null,null,BookingPlacement.PaymentMode.PAY_AT_HOTEL,java.math.BigDecimal.ZERO);
        int accountsBefore=jdbc.queryForObject("SELECT count(*) FROM hotel.account",Integer.class),usersBefore=jdbc.queryForObject("SELECT count(*) FROM hotel.users",Integer.class);
        int customersBefore=jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class);
        String quote=walkInQuote(staff,request);assertEquals(customersBefore,jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class));
        String result=walkInConfirm(staff,request,UUID.randomUUID(),quote).andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.paymentId").isEmpty()).andExpect(jsonPath("$.amountCollected").value(0))
            .andReturn().getResponse().getContentAsString();var receipt=json.readTree(result);long id=receipt.path("reservationId").asLong();long customer=receipt.path("customerId").asLong();
        assertEquals(accountsBefore,jdbc.queryForObject("SELECT count(*) FROM hotel.account",Integer.class));assertEquals(usersBefore,jdbc.queryForObject("SELECT count(*) FROM hotel.users",Integer.class));
        assertEquals(customersBefore+1,jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class));
        var profile=jdbc.queryForMap("SELECT user_id,email,identity_document FROM hotel.customers WHERE id=?",customer);assertNull(profile.get("user_id"));assertNull(profile.get("email"));assertEquals("PASSPORT-EXAMPLE",profile.get("identity_document"));
        assertNull(jdbc.queryForObject("SELECT email FROM hotel.reservation_guest_contacts WHERE reservation_id=?",String.class,id));
        assertNull(jdbc.queryForObject("SELECT hold_expires_at FROM hotel.reservations WHERE id=?",java.sql.Timestamp.class,id));
        assertEquals("WALK_IN",jdbc.queryForObject("SELECT book_channel FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.stay_guests WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,id));
        mvc.perform(get("/api/reservations/"+id+"/checkin/available-rooms").header("Authorization",staff)).andExpect(status().isConflict());
    }
    @Test
    void walkInUsesExistingCustomerLookupAndRecordsCollectionOnceWithFrozenReplay()throws Exception{
        long[] f=stayFixture("Walk-in existing",1);String staff=walkInStaff("walk-in-existing",f[0]);
        long customer=jdbc.queryForObject("INSERT INTO hotel.customers(full_name,email,phone) VALUES('Existing walk-in','existing-walkin@example.test','0907777777') RETURNING id",Long.class);
        mvc.perform(get("/api/v1/reception/walk-in/customers").header("Authorization",staff).param("email","EXISTING-WALKIN@example.test"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(customer)).andExpect(jsonPath("$[0].identityDocument").doesNotExist());
        var request=walkInRequest(f,customer,null,BookingPlacement.PaymentMode.DEPOSIT,new java.math.BigDecimal("60.00"));
        int before=jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class);String quote=walkInQuote(staff,request);UUID key=UUID.randomUUID();
        var first=walkInConfirm(staff,request,key,quote).andExpect(status().isCreated()).andExpect(jsonPath("$.amountCollected").value(60))
            .andReturn().getResponse().getContentAsString();var receipt=json.readTree(first);long id=receipt.path("reservationId").asLong();
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class));
        assertEquals(customer,jdbc.queryForObject("SELECT customer_id FROM hotel.reservations WHERE id=?",Long.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=? AND status='PAID' AND recorded_by IS NOT NULL",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,id));
        assertEquals(first,walkInConfirm(staff,request,key,quote).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String otherStaff=walkInStaff("walk-in-existing-other",f[0]);
        walkInConfirm(otherStaff,request,key,quote).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WALK_IN_REQUEST_CONFLICT"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        String audit=jdbc.queryForObject("SELECT after_data::text FROM hotel.audit_logs WHERE action='WALK_IN_CONFIRMED' AND entity_id=?",String.class,id);
        assertFalse(audit.contains("PASSPORT"));assertFalse(audit.contains("existing-walkin@example.test"));
        var changed=new WalkInBooking.Request(request.draft(),customer,null,null,"Changed",null,request.paymentMode(),request.amountCollected(),request.method(),true,true);
        walkInConfirm(staff,changed,key,quote).andExpect(status().isConflict());
    }
    @Test
    void walkInRefusesWrongScopeMissingIdentityAndChangedPricesBeforeCreatingCustomer()throws Exception{
        long[] f=stayFixture("Walk-in invalid",1),other=stayFixture("Walk-in other",1);String staff=walkInStaff("walk-in-invalid",f[0]);
        var request=walkInRequest(f,null,null,BookingPlacement.PaymentMode.PAY_AT_HOTEL,java.math.BigDecimal.ZERO);
        var invalid=new WalkInBooking.Request(request.draft(),null,new WalkInBooking.NewGuest("Walk-in",null,"0901234567",null),null,"",null,request.paymentMode(),java.math.BigDecimal.ZERO,null,false,false);
        mvc.perform(post("/api/v1/reception/walk-in/preview").header("Authorization",staff).contentType("application/json").content(json.writeValueAsString(invalid)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors['newGuest.identityDocument']").exists());
        var longPhone=new WalkInBooking.Request(request.draft(),null,new WalkInBooking.NewGuest("Walk-in",null,"+"+"1".repeat(25),"PASSPORT-EXAMPLE"),null,"",null,request.paymentMode(),java.math.BigDecimal.ZERO,null,false,false);
        mvc.perform(post("/api/v1/reception/walk-in/preview").header("Authorization",staff).contentType("application/json").content(json.writeValueAsString(longPhone)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors['newGuest.phone']").exists());
        mvc.perform(post("/api/v1/reception/walk-in/preview").header("Authorization",staff).contentType("application/json")
            .content(json.writeValueAsString(walkInRequest(other,null,null,request.paymentMode(),java.math.BigDecimal.ZERO)))).andExpect(status().isForbidden());
        String admin=maintenanceAdmin("walk-in-not-admin");mvc.perform(get("/api/v1/reception/walk-in/customers").header("Authorization",admin).param("phone","0901234567")).andExpect(status().isForbidden());
        String quote=walkInQuote(staff,request);int count=jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class);
        jdbc.update("UPDATE hotel.room_types SET base_price=base_price+10 WHERE id=?",f[1]);
        walkInConfirm(staff,request,UUID.randomUUID(),quote).andExpect(status().isConflict());
        assertEquals(count,jdbc.queryForObject("SELECT count(*) FROM hotel.customers",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
    }
    @Test
    void walkInAuditFailureRollsBackNewCustomerReservationPaymentInventoryAndConfirmationMail()throws Exception{
        long[] f=stayFixture("Walk-in rollback",1);String staff=walkInStaff("walk-in-rollback",f[0]);
        var request=walkInRequest(f,null,"walkin-rollback@example.test",BookingPlacement.PaymentMode.FULL,new java.math.BigDecimal("200.00"));String quote=walkInQuote(staff,request);
        var session=jwt.readSession(staff.substring(7));var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.WalkInBookingService.class);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_walkin_fixture() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'fixture rejects walk-in audit'; END; $$;
            CREATE TRIGGER reject_walkin_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW WHEN(NEW.action='WALK_IN_CONFIRMED') EXECUTE FUNCTION hotel.reject_walkin_fixture();
            """);
        try{assertThrows(org.springframework.dao.DataAccessException.class,()->service.confirm("walk-in-rollback@example.test",session,request,UUID.randomUUID(),quote,null));}
        finally{jdbc.execute("DROP TRIGGER reject_walkin_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_walkin_fixture()");}
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.customers WHERE email='walkin-rollback@example.test'",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],request.draft().checkIn()));
    }
    @Test
    void concurrentWalkInsUseSharedInventoryAndOnlyWinningNewCustomerPersists()throws Exception{
        long[] f=stayFixture("Walk-in inventory race",1);String a=walkInStaff("walk-in-race-a",f[0]),b=walkInStaff("walk-in-race-b",f[0]);
        var request=walkInRequest(f,null,"walkin-race@example.test",BookingPlacement.PaymentMode.PAY_AT_HOTEL,java.math.BigDecimal.ZERO);
        String qa=walkInQuote(a,request),qb=walkInQuote(b,request);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var x=pool.submit(()->{start.await();return walkInConfirm(a,request,UUID.randomUUID(),qa).andReturn().getResponse().getStatus();});
            var y=pool.submit(()->{start.await();return walkInConfirm(b,request,UUID.randomUUID(),qb).andReturn().getResponse().getStatus();});start.countDown();
            assertEquals(Set.of(201,409),Set.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.customers WHERE email='walkin-race@example.test'",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
    }

    @Test
    void walkInNeverPersistsCollectionOrCustomerWithoutConfirmationOfActualReceipt()throws Exception{
        long[] f=stayFixture("Walk-in not received",1);String staff=walkInStaff("walk-in-not-received",f[0]);
        var template=walkInRequest(f,null,"walkin-not-received@example.test",BookingPlacement.PaymentMode.FULL,new java.math.BigDecimal("200.00"));
        var request=new WalkInBooking.Request(template.draft(),null,template.newGuest(),null,"",null,template.paymentMode(),template.amountCollected(),"CASH",false,false);
        walkInConfirm(staff,request,UUID.randomUUID(),walkInQuote(staff,request)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_RECEIVED"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.customers WHERE email='walkin-not-received@example.test'",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
    }

    @Test
    void concurrentWalkInConfirmationsWithSameKeyCreateAndCollectOnlyOnce()throws Exception{
        long[] f=stayFixture("Walk-in same key",1);String staff=walkInStaff("walk-in-same-key",f[0]);
        var request=walkInRequest(f,null,"walkin-same-key@example.test",BookingPlacement.PaymentMode.FULL,new java.math.BigDecimal("200.00"));
        String quote=walkInQuote(staff,request);UUID key=UUID.randomUUID();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var a=pool.submit(()->{start.await();return walkInConfirm(staff,request,key,quote).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();});
            var b=pool.submit(()->{start.await();return walkInConfirm(staff,request,key,quote).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();});
            start.countDown();assertEquals(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.customers WHERE email='walkin-same-key@example.test'",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,f[0]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.payments p JOIN hotel.reservations r ON r.id=p.reservation_id WHERE r.branch_id=? AND p.status='PAID'",Integer.class,f[0]));
    }

    @Test
    void walkInReplayCannotCrossAChangedStaffBranchEvenWithImplicitBranch()throws Exception{
        long[] f=stayFixture("Walk-in replay scope",1),other=stayFixture("Walk-in replay other",1);String staff=walkInStaff("walk-in-replay-scope",f[0]);
        var base=walkInRequest(f,null,null,BookingPlacement.PaymentMode.PAY_AT_HOTEL,java.math.BigDecimal.ZERO);
        var d=base.draft();var request=new WalkInBooking.Request(new BookingPlacement.Draft(0,d.checkIn(),d.checkOut(),d.guestCount(),d.items()),null,base.newGuest(),null,"",null,base.paymentMode(),java.math.BigDecimal.ZERO,null,false,false);
        UUID key=UUID.randomUUID();String quote=walkInQuote(staff,request);
        walkInConfirm(staff,request,key,quote).andExpect(status().isCreated());
        jdbc.update("UPDATE hotel.users SET branch_id=? WHERE email='walk-in-replay-scope@example.test'",other[0]);
        walkInConfirm(staff,request,key,quote).andExpect(status().isForbidden());
    }

    private String roomManager(String key,long branch){return linkedBearer(key+"-login@example.test",fixtureUser(key+"@example.test","!",role("MANAGER"),branch));}
    private long catalogueBooking(long[] f,String key,LocalDate day)throws Exception{
        registerAndVerify(key+"@example.test");
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.customers c JOIN hotel.account_user_links l ON l.user_id=c.user_id JOIN hotel.account a ON a.id=l.account_id WHERE a.email=?",Long.class,key+"@example.test");
        return jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?,true,'ONLINE',NULL)",Long.class,customer,f[0],day,day.plusDays(1),f[1],UUID.randomUUID().toString());
    }
    @Test
    void roomDeactivationPreservesBookingsAndOnlyBlocksWhenTheRemainingPoolIsInsufficient()throws Exception{
        long[] f=stayFixture("Room catalogue capacity",2);String manager=roomManager("room-catalogue-capacity",f[0]);
        LocalDate day=LocalDate.now().plusDays(25);long reservation=catalogueBooking(f,"room-catalogue-capacity-guest",day);
        String code=jdbc.queryForObject("SELECT code FROM hotel.reservations WHERE id=?",String.class,reservation);
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(true));
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(false));
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[3]+"/deactivate").header("Authorization",manager)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROOM_CAPACITY_CONFLICT")).andExpect(jsonPath("$.affectedBookings[0].code").value(code));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.rooms WHERE id=?",Boolean.class,f[3]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='ROOM_DEACTIVATED' AND entity_id=?",Integer.class,f[2]));
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,reservation));
        mvc.perform(post("/api/v1/room-catalogue/room-types/"+f[1]+"/deactivate").header("Authorization",manager)).andExpect(status().isConflict()).andExpect(jsonPath("$.affectedBookings[0].id").value(reservation));
        jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE id=?",reservation);
        mvc.perform(post("/api/v1/room-catalogue/room-types/"+f[1]+"/deactivate").header("Authorization",manager)).andExpect(status().isOk());
        assertFalse(jdbc.queryForObject("SELECT active FROM hotel.room_types WHERE id=?",Boolean.class,f[1]));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.rooms WHERE room_type_id=?",Integer.class,f[1]));
    }
    @Test
    void roomCatalogueManagerIsRestrictedToOwnBranchAndReceptionCannotDeactivate()throws Exception{
        long[] f=stayFixture("Catalogue scope A",1),other=stayFixture("Catalogue scope B",1);String manager=roomManager("room-catalogue-manager",f[0]);
        mvc.perform(get("/api/v1/room-catalogue/branches/"+f[0]+"/rooms").header("Authorization",manager)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(f[2]));
        mvc.perform(get("/api/v1/room-catalogue/branches/"+other[0]+"/rooms").header("Authorization",manager)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+other[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isForbidden());
        String reception=walkInStaff("room-catalogue-reception",f[0]);
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",reception)).andExpect(status().isForbidden());
        String admin=maintenanceAdmin("room-catalogue-admin");
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+other[2]+"/deactivate").header("Authorization",admin)).andExpect(status().isOk());
        jdbc.update("UPDATE hotel.branches SET active=false WHERE id=?",f[0]);
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isForbidden());
    }
    @Test
    void assignedRoomCannotBeDeactivatedEvenWhenOtherRoomsHaveCapacity()throws Exception{
        long[] f=stayFixture("Catalogue assigned",2);String manager=roomManager("room-catalogue-assigned",f[0]);
        long reservation=catalogueBooking(f,"room-catalogue-assigned-guest",LocalDate.now());
        long detail=jdbc.queryForObject("SELECT id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,reservation);
        jdbc.update("INSERT INTO hotel.room_assignments(reservation_detail_id,room_type_id,room_id,assigned_at,arrival_at) VALUES(?,?,?,clock_timestamp(),clock_timestamp())",detail,f[1],f[2]);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",reservation);
        jdbc.update("UPDATE hotel.rooms SET occupancy='OCCUPIED' WHERE id=?",f[2]);
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("RELATED_RESERVATIONS")).andExpect(jsonPath("$.affectedBookings[0].id").value(reservation));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.rooms WHERE id=?",Boolean.class,f[2]));
    }
    @Test
    void retiringAMaintainedRoomDoesNotSubtractItTwiceFromFutureCapacity()throws Exception{
        long[] f=stayFixture("Catalogue maintenance",2);String manager=roomManager("room-catalogue-maintenance",f[0]);LocalDate day=LocalDate.now().plusDays(35);
        catalogueBooking(f,"room-catalogue-maintenance-guest",day);
        jdbc.update("INSERT INTO hotel.room_maintenance(room_id,starts_on,ends_on,reason) VALUES(?,?,?,'Future repair')",f[2],day,day.plusDays(1));
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
        mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andExpect(status().isOk());
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,f[1],day));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.room_maintenance WHERE room_id=? AND active",Integer.class,f[2]));
    }
    @Test
    void roomAndTypeDeactivationRollBackWhenAuditFailsAndRejectRevokedSessions()throws Exception{
        long[] f=stayFixture("Catalogue rollback",1);String manager=roomManager("room-catalogue-rollback",f[0]);var session=jwt.readSession(manager.substring(7));
        var service=applicationContext.getBean(com.Hotel.Module_Phong.service.RoomCatalogueService.class);
        jdbc.execute("""
            CREATE FUNCTION hotel.reject_catalogue_fixture() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'fixture rejects catalogue audit'; END; $$;
            CREATE TRIGGER reject_catalogue_fixture BEFORE INSERT ON hotel.audit_logs FOR EACH ROW
              WHEN(NEW.action IN ('ROOM_DEACTIVATED','ROOM_TYPE_DEACTIVATED')) EXECUTE FUNCTION hotel.reject_catalogue_fixture();
            """);
        int version=jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]);
        try{
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.deactivate("room-catalogue-rollback@example.test",session,com.Hotel.Module_Phong.entity.RoomCatalogue.Kind.ROOM,f[2]));
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.deactivate("room-catalogue-rollback@example.test",session,com.Hotel.Module_Phong.entity.RoomCatalogue.Kind.ROOM_TYPE,f[1]));
        }finally{jdbc.execute("DROP TRIGGER reject_catalogue_fixture ON hotel.audit_logs; DROP FUNCTION hotel.reject_catalogue_fixture()");}
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.rooms WHERE id=?",Boolean.class,f[2]));assertEquals(version,jdbc.queryForObject("SELECT version FROM hotel.rooms WHERE id=?",Integer.class,f[2]));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.room_types WHERE id=?",Boolean.class,f[1]));
        jdbc.update("UPDATE hotel.account SET token_version=token_version+1 WHERE id=?",session.accountId());
        assertThrows(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class,()->service.deactivate("room-catalogue-rollback@example.test",session,com.Hotel.Module_Phong.entity.RoomCatalogue.Kind.ROOM,f[2]));
    }
    @Test
    void simultaneousRetirementOfTwoRoomsCannotRemoveCapacityForAnExistingBooking()throws Exception{
        long[] f=stayFixture("Catalogue retire race",2);String manager=roomManager("room-catalogue-race",f[0]);catalogueBooking(f,"room-catalogue-race-guest",LocalDate.now().plusDays(40));
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var a=pool.submit(()->{start.await();return mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{start.await();return mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[3]+"/deactivate").header("Authorization",manager)).andReturn().getResponse().getStatus();});
            start.countDown();assertEquals(Set.of(200,409),Set.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)));
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.rooms WHERE room_type_id=? AND active",Integer.class,f[1]));
    }
    @Test
    void newWalkInAndRoomDeactivationShareTheSameInventoryLock()throws Exception{
        long[] f=stayFixture("Catalogue booking race",1);String manager=roomManager("room-catalogue-booking-race",f[0]),staff=walkInStaff("room-catalogue-booking-staff",f[0]);
        var request=walkInRequest(f,null,null,BookingPlacement.PaymentMode.PAY_AT_HOTEL,java.math.BigDecimal.ZERO);String quote=walkInQuote(staff,request);
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var a=pool.submit(()->{start.await();return mvc.perform(post("/api/v1/room-catalogue/rooms/"+f[2]+"/deactivate").header("Authorization",manager)).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{start.await();return walkInConfirm(staff,request,UUID.randomUUID(),quote).andReturn().getResponse().getStatus();});start.countDown();
            int stop=a.get(30,TimeUnit.SECONDS),book=b.get(30,TimeUnit.SECONDS);assertTrue(stop==200&&book==409||stop==409&&book==201,"stop="+stop+", book="+book);
        }finally{pool.shutdownNow();}
        assertTrue(jdbc.queryForObject("SELECT hotel.available_count(?,?)>=0",Boolean.class,f[1],request.draft().checkIn()));
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().setPort(0).start();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> PG.getJdbcUrl("postgres", "postgres"));
        properties.add("spring.datasource.username", () -> "postgres");
        properties.add("spring.datasource.password", () -> "");
    }

    @AfterAll
    static void closeDatabase() throws Exception {
        PG.close();
    }

    @Test
    void baselinesLegacyDatabaseAndPreservesAccountAndBookingRows() throws Exception {
        jdbc.execute("CREATE DATABASE legacy_upgrade");
        var dataSource = new DriverManagerDataSource(PG.getJdbcUrl("postgres", "legacy_upgrade"), "postgres", "");
        var legacy = new JdbcTemplate(dataSource);
        for (String script : List.of("01_schema.sql", "02_operations.sql", "05_checkin_checkout.sql",
                "06_stay_contracts.sql", "07_payment.sql", "08_invoice_adjustments.sql")) {
            legacy.execute(Files.readString(Path.of("../Hotel_Database/sql", script)));
        }
        try (var sql = getClass().getResourceAsStream("/db/migration/V9__legacy_jpa_tables.sql")) {
            legacy.execute(new String(sql.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        var id = UUID.randomUUID();
        var fixtureHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("fixture-only");
        legacy.update("""
                INSERT INTO hotel.account(id, ho_ten, email, mat_khau, auth_provider, vai_tro, trang_thai, thoi_gian_tao)
                VALUES (?, 'Existing', 'legacy@example.test', ?, 'LOCAL', 'ROLE_USER', 'DA_KICH_HOAT', now())
                """, id, fixtureHash);
        legacy.update("""
                INSERT INTO hotel.reservation(id, ma_loai_phong, so_luong_phong, ngay_nhan, ngay_tra,
                                              trang_thai, thoi_gian_tao)
                VALUES (?, 'STD', 1, current_date, current_date+1, 'CONFIRMED', now())
                """, id);

        Flyway flyway = Flyway.configure().dataSource(dataSource).schemas("hotel").baselineVersion("8").load();
        assertThrows(FlywayException.class, flyway::migrate);
        flyway.baseline();
        Flyway toV11 = Flyway.configure().dataSource(dataSource).schemas("hotel").baselineVersion("8").target("11").load();
        assertEquals(3, toV11.migrate().migrationsExecuted);

        // V11 sample data, including an expired hold left with an ACTIVE QR selection by the pre-V12 routine.
        long branch = legacy.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES('Upgrade','A','C') RETURNING id", Long.class);
        long guestRole = legacy.queryForObject("SELECT id FROM hotel.roles WHERE code='GUEST'", Long.class);
        long user = legacy.queryForObject("""
                INSERT INTO hotel.users(email,full_name,password_hash,role_id) VALUES('legacy@example.test','Existing','!',?) RETURNING id
                """, Long.class, guestRole);
        long customer = legacy.queryForObject("INSERT INTO hotel.customers(user_id,full_name) VALUES(?,'Existing') RETURNING id", Long.class, user);
        legacy.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)", id, user);
        long type = legacy.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'T',2,100) RETURNING id", Long.class, branch);
        legacy.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'1')", branch, type);
        long held = legacy.queryForObject("""
                SELECT hotel.make_reservation(?,?,(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date+1,(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date+2,
                    jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),'UPGRADE-1')
                """, Long.class, customer, branch, type);
        legacy.update("INSERT INTO hotel.booking_hold_requests(customer_id,request_id,reservation_id) VALUES(?,?,?)", customer, UUID.randomUUID(), held);
        long pending = legacy.queryForObject("""
                INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PENDING','UPGRADE-QR') RETURNING id
                """, Long.class, held);
        UUID intent = UUID.randomUUID();
        legacy.update("INSERT INTO hotel.payment_intents(id,reservation_id,payment_id,payment_plan,state) VALUES(?,?,?,'FULL','ACTIVE')", intent, held, pending);
        legacy.update("UPDATE hotel.reservations SET hold_expires_at=now()-interval '1 minute' WHERE id=?", held);
        assertEquals(1, legacy.queryForObject("SELECT hotel.expire_holds()", Integer.class));
        assertEquals("ACTIVE", legacy.queryForObject("SELECT state FROM hotel.payment_intents WHERE id=?", String.class, intent));

        long reviewed=legacy.queryForObject("""
                INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status)
                VALUES('UPGRADE-REVIEW',?,?,current_date-3,current_date-2,'CHECKED_OUT') RETURNING id
                """,Long.class,branch,customer);
        long oldReview=legacy.queryForObject("""
                INSERT INTO hotel.reviews(reservation_id,room_type_id,score,cleanliness,service_score,content)
                VALUES(?,?,4,3,5,'Legacy review') RETURNING id
                """,Long.class,reviewed,type);
        var reviewCreated=legacy.queryForObject("SELECT created_at FROM hotel.reviews WHERE id=?",java.sql.Timestamp.class,oldReview);

        assertEquals(32, flyway.migrate().migrationsExecuted);
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals("43", flyway.info().current().getVersion().getVersion());
        // V35 notifies holds cancelled from now on; a hold expired before the upgrade is not notified retroactively.
        assertEquals(0, legacy.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=?", Integer.class, held));
        var preserved=legacy.queryForMap("SELECT * FROM hotel.reviews WHERE id=?",oldReview);
        assertEquals(4,preserved.get("score"));assertEquals(3,preserved.get("cleanliness"));assertEquals(5,preserved.get("service_score"));
        assertEquals("Legacy review",preserved.get("content"));assertEquals(reviewCreated,preserved.get("created_at"));
        assertNull(preserved.get("location_score"));assertNull(preserved.get("amenities_score"));
        assertEquals("CANCELLED", legacy.queryForObject("SELECT state FROM hotel.payment_intents WHERE id=?", String.class, intent));
        assertEquals("FAILED", legacy.queryForObject("SELECT status::text FROM hotel.payments WHERE id=?", String.class, pending));
        assertEquals("RELEASED", legacy.queryForObject("SELECT outcome FROM hotel.payment_reconciliation_items WHERE intent_id=?", String.class, intent));
        assertEquals("CANCELLED", legacy.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?", String.class, held));
        assertEquals(user, legacy.queryForObject("SELECT user_id FROM hotel.account_user_links WHERE account_id=?", Long.class, id));
        assertEquals(1, legacy.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE reservation_id=?", Integer.class, held));
        assertEquals(0, legacy.queryForObject("SELECT token_version FROM hotel.account WHERE id=?", Integer.class, id));
        assertEquals(0, legacy.queryForObject("SELECT count(*) FROM hotel.account_email_outbox", Integer.class));
        assertEquals(fixtureHash, legacy.queryForObject("SELECT mat_khau FROM hotel.account WHERE id=?", String.class, id));
        assertNull(legacy.queryForObject("SELECT google_sub FROM hotel.account WHERE id=?", String.class, id));
        assertEquals("CONFIRMED",
                legacy.queryForObject("SELECT trang_thai FROM hotel.reservation WHERE id=?", String.class, id));
    }

    @Test
    void registersAndLogsInWithoutEmailVerification() throws Exception {
        registerAndVerify("registered@example.test");
        Account registered = accounts.findByEmail("registered@example.test").orElseThrow();
        assertEquals("DA_KICH_HOAT", registered.getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?", Integer.class, registered.getId()));
        assertNull(jdbc.queryForObject("""
                SELECT u.email_verified_at FROM hotel.account_user_links l
                JOIN hotel.users u ON u.id=l.user_id WHERE l.account_id=?
                """, java.sql.Timestamp.class, registered.getId()));

        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("""
                {"email":"registered@example.test","matKhau":"WrongOnly123"}
                """)).andExpect(status().isBadRequest());
        assertEquals(1, accounts.findByEmail("registered@example.test").orElseThrow().getSoLanDangNhapSai());
        assertNotNull(loginBearer("registered@example.test"));
    }

    @Test
    void legacyPendingGuestCanLogInWithPasswordWithoutOpeningVerificationLink() throws Exception {
        Account pending = registered("legacy-pending-login@example.test");
        assertEquals("CHO_XAC_THUC", pending.getTrangThai());
        mvc.perform(roleLogin("legacy-pending-login@example.test", "GUEST")).andExpect(status().isOk());
        assertEquals("DA_KICH_HOAT", accounts.findById(pending.getId()).orElseThrow().getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?", Integer.class, pending.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?", Integer.class, pending.getId()));
    }

    private String registerAndVerify(String email) throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("""
                {"hoTen":"New Guest","email":"%s","soDienThoai":"0901234567",
                 "matKhau":"SampleOnly123","nhapLaiMatKhau":"SampleOnly123"}
                """.formatted(email))).andExpect(status().isCreated());
        Account registered = accounts.findByEmail(email).orElseThrow();
        assertEquals("DA_KICH_HOAT", registered.getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?", Integer.class, registered.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?", Integer.class, registered.getId()));
        return jdbc.queryForObject("SELECT count(*) FROM hotel.account_user_links WHERE account_id=?", Integer.class, registered.getId()) > 0
                ? "READY" : "PENDING_REVIEW";
    }

    /** Text of the last e-mail sent to {@code email} that contains {@code marker}. */
    private String mailTo(String email, String marker) {
        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, atLeastOnce()).send(message.capture());
        return message.getAllValues().stream()
                .filter(m -> List.of(m.getTo()).contains(email) && m.getText().contains(marker))
                .reduce((first, second) -> second).orElseThrow().getText();
    }

    private long role(String code) {
        return jdbc.queryForObject("""
                INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT (code) DO UPDATE SET name=EXCLUDED.name RETURNING id
                """, Long.class, code, code);
    }

    private String bearer(Account account) {
        Account current = accounts.findById(account.getId()).orElseThrow();
        return "Bearer " + jwt.generateToken(current.getId(), current.getEmail(), current.getVaiTro(), current.getTokenVersion());
    }

    private String loginBearer(String email) throws Exception {
        var result = mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("""
                {"email":"%s","matKhau":"SampleOnly123"}
                """.formatted(email))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("data").get("token").asText();
    }

    @Test
    void canonicalReservationReachesClosedInvoiceThroughPaymentAndStayApis() throws Exception {
        long branch = jdbc.queryForObject("""
                INSERT INTO hotel.branches(name,address,city) VALUES('Lifecycle','Office','City') RETURNING id
                """, Long.class);
        long otherBranch = jdbc.queryForObject("""
                INSERT INTO hotel.branches(name,address,city) VALUES('Other','Office','City') RETURNING id
                """, Long.class);
        long staffRole = role("RECEPTIONIST");
        long cleaningRole = role("HOUSEKEEPING");
        String hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("fixture-only");
        long staff = fixtureUser("lifecycle-staff@example.test", hash, staffRole, branch);
        long otherStaff = fixtureUser("other-staff@example.test", hash, staffRole, otherBranch);
        long cleaner = fixtureUser("cleaner@example.test", hash, cleaningRole, branch);
        long otherCleaner = fixtureUser("other-cleaner@example.test", hash, cleaningRole, otherBranch);
        assertEquals("READY", registerAndVerify("lifecycle-guest@example.test"));
        String guestToken = loginBearer("lifecycle-guest@example.test");
        registerAndVerify("other-invoice-guest@example.test");
        String otherGuestToken = loginBearer("other-invoice-guest@example.test");
        String staffToken = linkedBearer("lifecycle-login@example.test", staff);
        String otherStaffToken = linkedBearer("other-login@example.test", otherStaff);
        String cleanerToken = linkedBearer("cleaner-login@example.test", cleaner);
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", cleanerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hotelRole").value("HOUSEKEEPING"));
        String otherCleanerToken = linkedBearer("other-cleaner-login@example.test", otherCleaner);
        long type = jdbc.queryForObject("""
                INSERT INTO hotel.room_types(branch_id,name,capacity,base_price)
                VALUES(?,'Standard',2,100) RETURNING id
                """, Long.class, branch);
        long room = jdbc.queryForObject("""
                INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'101') RETURNING id
                """, Long.class, branch, type);
        assertEquals(1, jdbc.queryForObject("""
                SELECT hotel.available_count(?, (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date)
                """, Integer.class, type));
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        LocalDate end = start.plusDays(2);
        mvc.perform(get("/api/v1/bookings/search").header("Authorization", guestToken)
                .param("ngayNhan", start.toString()).param("ngayTra", end.toString()).param("soNguoiLon", "2")
                .param("soTreEm", "0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem("hotel:" + type)));
        String request = """
                {"maLoaiPhong":"hotel:%d","soLuongPhong":1,"ngayNhan":"%s","ngayTra":"%s","soKhach":2}
                """.formatted(type, start, end);
        String key = UUID.randomUUID().toString();
        var unlinked = account("lifecycle-staff@example.test", "ROLE_RECEPTIONIST", "DA_KICH_HOAT");
        String unlinkedToken = "Bearer " + jwt.generateToken(unlinked.getId(), unlinked.getEmail(), unlinked.getVaiTro());
        // The key is checked before anything else, then the missing booking profile.
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", guestToken)
                .contentType("application/json").content(request)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", guestToken).header("Idempotency-Key", "not-a-uuid")
                .contentType("application/json").content(request)).andExpect(status().isBadRequest());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?", Integer.class, branch));
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", unlinkedToken)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content(request)).andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("BOOKING_PROFILE_REQUIRED")));
        String code = mvc.perform(post("/api/v1/bookings/hold").header("Authorization", guestToken)
                .header("Idempotency-Key", key).contentType("application/json").content(request))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", guestToken)
                .header("Idempotency-Key", key).contentType("application/json").content(request))
                .andExpect(status().isCreated()).andExpect(content().string(code));
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", guestToken)
                .header("Idempotency-Key", key).contentType("application/json")
                .content(request.replace("\"soKhach\":2", "\"soKhach\":1")))
                .andExpect(status().isConflict());
        long reservation = jdbc.queryForObject("""
                SELECT id FROM hotel.reservations WHERE code=? AND guest_count=2
                """, Long.class, code);
        String url = "/api/reservations/" + reservation;
        var selected = mvc.perform(post("/api/reservations/" + code + "/payments").header("Authorization", guestToken)
                .contentType("application/json").content("{\"method\":\"CASH\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reservationId").value(reservation))
                .andReturn();
        mvc.perform(get(url + "/payments").header("Authorization", unlinkedToken))
                .andExpect(status().isUnauthorized());
        String intent = json.readTree(selected.getResponse().getContentAsString()).path("intent").path("id").asText();
        mvc.perform(post(url + "/payments/" + intent + "/collect-cash").header("Authorization", staffToken)
                .contentType("application/json").content("{\"cashReceived\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.intent.paymentStatus").value("PAID"));

        mvc.perform(get("/api/v1/reception/reservations/"+code).header("Authorization",staffToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.detail.actions",org.hamcrest.Matchers.hasItem("CHECK_IN")));
        String checkIn = """
                {"roomIds":[%d],"guest":{"fullName":"Guest","identificationInfo":"AB123456"}}
                """.formatted(room);
        mvc.perform(post(url + "/checkin").header("Authorization", otherStaffToken)
                .contentType("application/json").content(checkIn)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/checkin").header("Authorization", staffToken).contentType("application/json").content(checkIn))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/bookings/mine/" + code + "/invoice").header("Authorization", guestToken))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_NOT_CLOSED"));
        String cleaningUrl = "/api/v1/housekeeping/rooms/" + room + "/cleaning-status";
        int occupiedVersion = roomVersion(cleanerToken, room);
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(cleaning("CLEANING", occupiedVersion, "READY")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROOM_OCCUPIED"));
        mvc.perform(post(url + "/checkout").header("Authorization", staffToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationStatus").value("CHECKED_OUT"))
                .andExpect(jsonPath("$.invoiceStatus").value("CLOSED"));
        mvc.perform(get("/api/v1/bookings/mine/" + code + "/invoice").header("Authorization", guestToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.reservationId").value(reservation)).andExpect(jsonPath("$.number").isNotEmpty())
                .andExpect(jsonPath("$.total").value(200)).andExpect(jsonPath("$.lines").isArray())
                .andExpect(jsonPath("$.lines.length()").value(org.hamcrest.Matchers.greaterThan(0)));
        mvc.perform(get("/api/v1/bookings/mine/" + code + "/invoice/export").header("Authorization", guestToken))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("invoice-")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("200.00")));
        mvc.perform(get("/api/v1/bookings/mine/" + code + "/invoice").header("Authorization", otherGuestToken))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
        assertEquals("DIRTY", jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?", String.class, room));
        // The read path returns the version the caller sends back; checkout increased it.
        mvc.perform(get("/api/v1/housekeeping/rooms").param("cleaningStatus", "DIRTY").header("Authorization", cleanerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.roomId==" + room + ")].cleaningStatus").value("DIRTY"));
        int v = roomVersion(cleanerToken, room);
        assertTrue(v > occupiedVersion);
        mvc.perform(get("/api/v1/housekeeping/rooms/" + room).header("Authorization", otherCleanerToken))
                .andExpect(status().isNotFound());
        // UC21 lets reception read its branch board for assignment; cleaning writes remain housekeeping-only.
        mvc.perform(get("/api/v1/housekeeping/rooms").header("Authorization", staffToken)).andExpect(status().isOk());
        String startCleaning = cleaning("DIRTY", v, "CLEANING");
        String cleaned = cleaning("CLEANING", v + 1, "READY");
        mvc.perform(put(cleaningUrl).header("Authorization", otherCleanerToken)
                .contentType("application/json").content(startCleaning)).andExpect(status().isNotFound());
        mvc.perform(put(cleaningUrl).header("Authorization", staffToken)
                .contentType("application/json").content(startCleaning)).andExpect(status().isForbidden());
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken).contentType("application/json")
                .content("{\"expectedVersion\":" + v + ",\"cleaningStatus\":\"CLEANING\"}")).andExpect(status().isBadRequest());
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken).contentType("application/json")
                .content("{\"expectedStatus\":\"DIRTY\",\"cleaningStatus\":\"CLEANING\"}")).andExpect(status().isBadRequest());
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken).contentType("application/json")
                .content(cleaning("DIRTY", v, "READY")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_CLEANING_TRANSITION"));
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(cleaning("CLEANING", v, "READY")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_CLEANING_STATUS"));
        // A request prepared before checkout (older version) is stale although the status matches now.
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(cleaning("DIRTY", occupiedVersion, "CLEANING")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_CLEANING_STATUS"));
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(startCleaning))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cleaningStatus").value("CLEANING"))
                .andExpect(jsonPath("$.version").value(v + 1)).andExpect(jsonPath("$.changed").value(true));
        // A retried step is acknowledged without a second write.
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(startCleaning))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(v + 1))
                .andExpect(jsonPath("$.changed").value(false));
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(cleaned))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cleaningStatus").value("READY"))
                .andExpect(jsonPath("$.version").value(v + 2));
        assertEquals("READY", jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?", String.class, room));
        // A delayed DIRTY -> CLEANING request cannot move a READY room back.
        mvc.perform(put(cleaningUrl).header("Authorization", cleanerToken)
                .contentType("application/json").content(startCleaning))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_CLEANING_STATUS"));
        assertEquals(List.of("DIRTY>CLEANING", "CLEANING>READY"), jdbc.queryForList("""
                SELECT (before_data->>'cleaning')||'>'||(after_data->>'cleaning') FROM hotel.audit_logs
                WHERE action='ROOM_CLEANING_STATUS_CHANGED' AND entity_id=? AND actor_id=? ORDER BY id
                """, String.class, room, cleaner));
        assertEquals("READY", jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?", String.class, room));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM hotel.payments p JOIN hotel.invoices i ON i.id=p.invoice_id
                WHERE p.reservation_id=? AND i.reservation_id=? AND p.status='PAID'
                """, Integer.class, reservation, reservation));

        // UC08 confirmation and UC19 invoice delivery reach the guest through the outbox worker.
        dispatcher.dispatchOnce();
        assertEquals("SENT", jdbc.queryForObject(
                "SELECT status FROM hotel.booking_confirmation_requests WHERE reservation_id=?", String.class, reservation));
        assertEquals("SENT", jdbc.queryForObject("""
                SELECT d.status FROM hotel.invoice_delivery_requests d JOIN hotel.invoices i ON i.id=d.invoice_id
                WHERE i.reservation_id=?
                """, String.class, reservation));
        assertTrue(mailTo("lifecycle-guest@example.test", code).contains(code));
        assertTrue(mailTo("lifecycle-guest@example.test", "Hóa đơn").contains("Tổng thanh toán"));
    }

    private static String cleaning(String expected, int version, String target) {
        return "{\"expectedStatus\":\"%s\",\"expectedVersion\":%d,\"cleaningStatus\":\"%s\"}"
                .formatted(expected, version, target);
    }

    private int roomVersion(String token, long room) throws Exception {
        String body = mvc.perform(get("/api/v1/housekeeping/rooms/" + room).header("Authorization", token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("version").asInt();
    }

    /** Session of the account as the JWT filter would verify it now. */
    private JwtTokenProvider.Session session(Account account) {
        int version = jdbc.queryForObject("SELECT token_version FROM hotel.account WHERE id=?", Integer.class, account.getId());
        return new JwtTokenProvider.Session(account.getId(), version);
    }

    @Test
    void jwtUsesCurrentRoleAndRejectsLockedAccount() throws Exception {
        Account account = account("jwt@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        String bearer = "Bearer " + jwt.generateToken(account.getId(), account.getEmail(), account.getVaiTro());
        mvc.perform(get("/api/v1/admin/accounts").header("Authorization", bearer))
                .andExpect(status().isOk());

        jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_USER' WHERE id=?", account.getId());
        mvc.perform(get("/api/v1/admin/accounts").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", bearer))
                .andExpect(status().isOk());

        jdbc.update("UPDATE hotel.account SET trang_thai='BI_KHOA' WHERE id=?", account.getId());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    void emailVerificationChecksPurposeAndPreservesAdminLock() {
        Account account = account("locked@example.test", "ROLE_USER", "BI_KHOA");
        VerificationToken reset = token(account, "RESET_PASSWORD");
        assertThrows(IllegalArgumentException.class, () -> auth.verifyEmailToken(reset.getToken()));

        VerificationToken verification = token(account, "VERIFY_EMAIL");
        assertThrows(IllegalStateException.class, () -> auth.verifyEmailToken(verification.getToken()));
        assertEquals("BI_KHOA", accounts.findById(account.getId()).orElseThrow().getTrangThai());
    }

    @Test
    void googleRequiresExplicitLinkForExistingAccountAndSignsInBySubject() throws Exception {
        GoogleIdTokenVerifier verifier = mock(GoogleIdTokenVerifier.class);
        ReflectionTestUtils.setField(auth, "googleVerifier", verifier);
        try {
            Account existing = account("existing@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
            googleToken(verifier, "valid", "google-123", existing.getEmail());
            googleToken(verifier, "changed-email", "google-123", "other@example.test");
            googleToken(verifier, "different-subject", "google-456", existing.getEmail());
            googleToken(verifier, "new-account", "google-789", "new-google@example.test");
            assertThrows(IllegalArgumentException.class, () -> auth.loginWithGoogle("invalid"));
            assertThrows(IllegalStateException.class, () -> auth.loginWithGoogle("valid"));

            mvc.perform(post("/api/v1/accounts/me/google").contentType("application/json")
                    .content("{\"idToken\":\"valid\"}")).andExpect(status().isForbidden());

            String bearer = "Bearer " + jwt.generateToken(existing.getId(), existing.getEmail(), existing.getVaiTro());
            mvc.perform(post("/api/v1/accounts/me/google").header("Authorization", bearer)
                    .contentType("application/json").content("{\"idToken\":\"valid\"}"))
                    .andExpect(status().isNoContent());

            assertEquals(existing.getId(), jwt.readAccountId(auth.loginWithGoogle("changed-email").getToken()));
            assertThrows(IllegalStateException.class, () -> auth.linkGoogle(existing.getEmail(), "different-subject"));
            Account other = account("other@example.test", "ROLE_USER", "DA_KICH_HOAT");
            assertThrows(IllegalStateException.class, () -> auth.linkGoogle(other.getEmail(), "valid"));
            assertEquals("ROLE_USER", auth.loginWithGoogle("new-account").getVaiTro());

            jdbc.update("UPDATE hotel.account SET thoi_gian_khoa=now()+interval '10 minutes' WHERE id=?",
                    existing.getId());
            assertEquals(existing.getId(), jwt.readAccountId(auth.loginWithGoogle("valid").getToken()));
            jdbc.update("UPDATE hotel.account SET trang_thai='BI_KHOA' WHERE id=?", existing.getId());
            assertThrows(IllegalStateException.class, () -> auth.loginWithGoogle("valid"));
        } finally {
            ReflectionTestUtils.setField(auth, "googleVerifier", null);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void concurrentHoldsPersistOnlyOneReservation() throws Exception {
        LocalDate start = LocalDate.now().plusDays(1);
        RoomType room = new RoomType();
        room.setId("TEST-SINGLE");
        room.setTenLoaiPhong("Single");
        room.setTongSoPhong(1);
        room.setGiaTienCoBan(java.math.BigDecimal.TEN);
        roomTypes.save(room);
        var request = new BookingRequestDTO(room.getId(), 1, start, start.plusDays(1), null);
        var insideFirstTransaction = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        RBucket<String> bucket = mock(RBucket.class);
        when(redis.<String>getBucket(anyString())).thenReturn(bucket);
        doAnswer(call -> {
            insideFirstTransaction.countDown();
            assertTrue(releaseFirst.await(10, TimeUnit.SECONDS));
            return null;
        }).when(bucket).set(eq("AWAITING_PAYMENT"), eq(15L), eq(TimeUnit.MINUTES));

        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> booking.holdRoomForPayment(request));
            assertTrue(insideFirstTransaction.await(10, TimeUnit.SECONDS));
            var second = workers.submit(() ->
                    assertThrows(IllegalStateException.class, () -> booking.holdRoomForPayment(request)));
            releaseFirst.countDown();
            UUID id = UUID.fromString(first.get(10, TimeUnit.SECONDS));
            second.get(10, TimeUnit.SECONDS);
            assertNotNull(reservations.findById(id).orElseThrow().getThoiGianTao());
            assertEquals(1, reservations.countOccupiedRooms(room.getId(), start, start.plusDays(1)));
        } finally {
            releaseFirst.countDown();
            workers.shutdownNow();
        }
    }

    private void googleToken(GoogleIdTokenVerifier verifier, String input, String subject, String email) throws Exception {
        GoogleIdToken.Payload claims = new GoogleIdToken.Payload();
        claims.setIssuer("https://accounts.google.com");
        claims.setSubject(subject);
        claims.setExpirationTimeSeconds(Instant.now().plusSeconds(120).getEpochSecond());
        claims.setEmail(email);
        claims.setEmailVerified(true);
        GoogleIdToken idToken = mock(GoogleIdToken.class);
        when(idToken.getPayload()).thenReturn(claims);
        when(verifier.verify(input)).thenReturn(idToken);
    }

    private Account account(String email, String role, String status) {
        Account account = new Account();
        account.setEmail(email);
        account.setHoTen("Fixture Account");
        account.setVaiTro(role);
        account.setTrangThai(status);
        return accounts.save(account);
    }

    private long fixtureUser(String email, String hash, long role, Long branch) {
        return jdbc.queryForObject("""
                INSERT INTO hotel.users(email,full_name,password_hash,role_id,branch_id)
                VALUES(?,'Fixture User',?,?,?) RETURNING id
                """, Long.class, email, hash, role, branch);
    }

    private String linkedBearer(String email, long user) {
        Account account = account(email, "ROLE_USER", "DA_KICH_HOAT");
        jdbc.update("INSERT INTO hotel.account_user_links(account_id, user_id) VALUES(?, ?)", account.getId(), user);
        return "Bearer " + jwt.generateToken(account.getId(), email, account.getVaiTro());
    }

    private VerificationToken token(Account account, String purpose) {
        VerificationToken token = new VerificationToken();
        token.setAccount(account);
        token.setLoaiToken(purpose);
        token.setToken(UUID.randomUUID().toString());
        token.setNgayHetHan(LocalDateTime.now().plusMinutes(15));
        return tokens.save(token);
    }

    // ---- #3 forgot password / #8 revocation after reset ----
    @Test
    void forgotPasswordIsUniformAndResetRevokesEarlierSessions() throws Exception {
        registerAndVerify("reset@example.test");
        String before = loginBearer("reset@example.test");
        account("reset-locked@example.test", "ROLE_USER", "BI_KHOA");
        account("reset-google@example.test", "ROLE_USER", "DA_KICH_HOAT");
        String businessUrl = "/api/reservations/999999/payments";
        mvc.perform(get(businessUrl).header("Authorization", before)).andExpect(status().isNotFound());

        var original = ReflectionTestUtils.getField(auth, "clock");
        var fixed = java.time.Clock.fixed(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS), java.time.ZoneOffset.UTC);
        ReflectionTestUtils.setField(auth, "clock", fixed);
        String reference = null;
        try {
            for (String email : List.of("reset@example.test", "nobody@example.test", "reset-locked@example.test", "reset-google@example.test")) {
                String body = mvc.perform(post("/api/v1/auth/forgot-password").contentType("application/json")
                        .content("{\"email\":\"" + email + "\"}")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                if (reference == null) reference = body; else assertEquals(reference, body);
            }
        } finally {
            ReflectionTestUtils.setField(auth, "clock", original);
        }
        assertTrue(reference.contains(com.Hotel.Module_TaiKhoan.controller.AuthController.FORGOT_PASSWORD_MESSAGE));
        mvc.perform(post("/api/v1/auth/forgot-password").contentType("application/json").content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(List.of("reset@example.test"), jdbc.queryForList("""
                SELECT a.email FROM hotel.verification_token t JOIN hotel.account a ON a.id=t.account_id
                WHERE t.loai_token='RESET_PASSWORD' AND a.email LIKE 'reset%' ORDER BY 1
                """, String.class));
        var expiry = jdbc.queryForObject("""
                SELECT t.ngay_het_han FROM hotel.verification_token t JOIN hotel.account a ON a.id=t.account_id
                WHERE a.email='reset@example.test' AND t.loai_token='RESET_PASSWORD'
                """, java.sql.Timestamp.class).toLocalDateTime();
        assertEquals(LocalDateTime.now(fixed.withZone(java.time.ZoneId.systemDefault())).plusMinutes(30), expiry);

        dispatcher.dispatchOnce();
        String text = mailTo("reset@example.test", "reset-password");
        assertTrue(text.contains("30 phút"));
        String token = text.split("token=")[1].split("\\s")[0];
        String reset = "{\"token\":\"%s\",\"matKhauMoi\":\"NewSample123\",\"nhapLaiMatKhauMoi\":\"NewSample123\"}".formatted(token);
        // #19: the new password follows the registration rule (8+ characters with letters and digits).
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json")
                .content("{\"token\":\"%s\",\"matKhauMoi\":\"abc123\",\"nhapLaiMatKhauMoi\":\"abc123\"}".formatted(token)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json").content(reset)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json").content(reset)).andExpect(status().isBadRequest());

        // Tokens issued before the reset are rejected by the Account chain and the linked business chain.
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", before)).andExpect(status().isForbidden());
        mvc.perform(get(businessUrl).header("Authorization", before)).andExpect(status().isUnauthorized());
        var login = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"email\":\"reset@example.test\",\"matKhau\":\"NewSample123\"}")).andExpect(status().isOk()).andReturn();
        String after = "Bearer " + json.readTree(login.getResponse().getContentAsString()).path("data").path("token").asText();
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", after)).andExpect(status().isOk());
        mvc.perform(get(businessUrl).header("Authorization", after)).andExpect(status().isNotFound());
        dispatcher.dispatchOnce();
        assertTrue(mailTo("reset@example.test", "Mật khẩu").contains("phiên đăng nhập"));
    }

    @Test
    void tokenWithoutVersionClaimIsRevokedByTheFirstRevocationEvent() throws Exception {
        Account account = account("legacy-token@example.test", "ROLE_USER", "DA_KICH_HOAT");
        String legacy = "Bearer " + jwt.generateToken(account.getId(), account.getEmail(), account.getVaiTro());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", legacy)).andExpect(status().isOk());
        jdbc.update("UPDATE hotel.account SET token_version=token_version+1 WHERE id=?", account.getId());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", legacy)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", bearer(account))).andExpect(status().isOk());
    }

    // ---- #9 / #10 audit, revocation and last active Admin ----
    @Test
    void adminChangesAreAuditedRevokeSessionsAndKeepOneActiveAdmin() throws Exception {
        jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_USER' WHERE vai_tro='ROLE_ADMIN'");
        Account first = account("admin-a@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        Account second = account("admin-b@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        Account target = account("managed@example.test", "ROLE_USER", "DA_KICH_HOAT");
        long[] roleFixture=stayFixture("Admin role changes",1);
        long targetUser=fixtureUser("managed-business@example.test","!",role("RECEPTIONIST"),roleFixture[0]);
        jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)",target.getId(),targetUser);
        String admin = bearer(first);
        String targetBefore = bearer(target);
        String statusUrl = "/api/v1/admin/accounts/" + target.getId() + "/status";

        mvc.perform(patch(statusUrl).header("Authorization", admin).contentType("application/json")
                .content("{\"trangThai\":\"BI_KHOA\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", targetBefore)).andExpect(status().isForbidden());
        mvc.perform(patch(statusUrl).header("Authorization", admin).contentType("application/json")
                .content("{\"trangThai\":\"DA_KICH_HOAT\"}")).andExpect(status().isOk());
        // A token from before the lock stays rejected after unlocking.
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", targetBefore)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", bearer(target))).andExpect(status().isOk());
        mvc.perform(patch(statusUrl).header("Authorization", admin).contentType("application/json")
                .content("{\"trangThai\":\"DA_KICH_HOAT\"}")).andExpect(status().isOk());

        String afterUnlock = bearer(target);
        mvc.perform(patch("/api/v1/admin/accounts/" + target.getId() + "/role").header("Authorization", admin)
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_RECEPTIONIST\",\"branchId\":"+roleFixture[0]+"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", afterUnlock)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/accounts/" + target.getId() + "/role").header("Authorization", admin)
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_MANAGER\"}")).andExpect(status().isBadRequest());
        assertEquals(List.of("ACCOUNT_LOCKED", "ACCOUNT_UNLOCKED", "ACCOUNT_ROLE_CHANGED"), jdbc.queryForList("""
                SELECT action FROM hotel.account_audit_logs WHERE target_account_id=? AND actor_account_id=? ORDER BY id
                """, String.class, target.getId(), first.getId()));
        assertEquals("ROLE_RECEPTIONIST", jdbc.queryForObject("""
                SELECT after_data->>'vai_tro' FROM hotel.account_audit_logs WHERE target_account_id=? AND action='ACCOUNT_ROLE_CHANGED'
                """, String.class, target.getId()));

        // Locking and unlocking an unverified account never activates it.
        Account pending = account("pending-lock@example.test", "ROLE_USER", "CHO_XAC_THUC");
        accountService.updateAccountStatus(pending.getId(), "BI_KHOA", session(first));
        accountService.updateAccountStatus(pending.getId(), "DA_KICH_HOAT", session(first));
        assertEquals("CHO_XAC_THUC", accounts.findById(pending.getId()).orElseThrow().getTrangThai());
        mvc.perform(patch("/api/v1/admin/accounts/" + pending.getId() + "/status").header("Authorization", admin)
                .contentType("application/json").content("{\"trangThai\":\"DA_KICH_HOAT\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_STATUS_CHANGE"));

        // Two Admins demoting each other at the same time cannot remove the last active Admin: the loser is
        // re-checked under the lock and is no longer an Admin.
        var firstSession = session(first);
        var secondSession = session(second);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { start.await(); return demote(second, firstSession); });
            var b = pool.submit(() -> { start.await(); return demote(first, secondSession); });
            start.countDown();
            List<String> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter("OK"::equals).count(), results.toString());
            assertTrue(results.contains("ADMIN_ACCESS_REVOKED"), results.toString());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM hotel.account WHERE vai_tro='ROLE_ADMIN' AND trang_thai='DA_KICH_HOAT'", Integer.class));
        UUID remaining = jdbc.queryForObject(
                "SELECT id FROM hotel.account WHERE vai_tro='ROLE_ADMIN' AND trang_thai='DA_KICH_HOAT'", UUID.class);
        Account demoted = accounts.findById(remaining.equals(first.getId()) ? second.getId() : first.getId()).orElseThrow();
        var denied = assertThrows(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class,
                () -> accountService.updateAccountStatus(remaining, "BI_KHOA", session(demoted)));
        assertEquals("ADMIN_ACCESS_REVOKED", denied.code());
        assertEquals("DA_KICH_HOAT", accounts.findById(remaining).orElseThrow().getTrangThai());
    }

    private String demote(Account target, JwtTokenProvider.Session actor) {
        try {
            accountService.updateAccountRole(target.getId(), "ROLE_USER", actor);
            return "OK";
        } catch (com.Hotel.Module_TaiKhoan.exception.AccountConflictException ex) {
            return ex.code();
        } catch (com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException ex) {
            return ex.code();
        }
    }

    @Test
    void linkedAccountRoleChangesAreMirroredToHotelUsers() throws Exception {
        Account admin = account("role-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        long[] fixture=stayFixture("Linked role change",1);
        long[] otherFixture=stayFixture("Linked role change branch move",1);
        role("HOUSEKEEPING");
        long user = fixtureUser("linked-role@example.test", "!", role("RECEPTIONIST"), fixture[0]);
        Account linked = account("linked-role-login@example.test", "ROLE_USER", "DA_KICH_HOAT");
        jdbc.update("INSERT INTO hotel.account_user_links(account_id, user_id) VALUES(?, ?)", linked.getId(), user);
        String staleSession=bearer(linked);
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_HOUSEKEEPING\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_BRANCH_REQUIRED"));
        assertEquals("RECEPTIONIST",jdbc.queryForObject("SELECT r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?",String.class,user));
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_HOUSEKEEPING\",\"branchId\":"+fixture[0]+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.vaiTro").value("ROLE_HOUSEKEEPING"));
        assertEquals("HOUSEKEEPING",jdbc.queryForObject("SELECT r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?",String.class,user));
        assertEquals(fixture[0],jdbc.queryForObject("SELECT branch_id FROM hotel.users WHERE id=?",Long.class,user));
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",staleSession)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_HOUSEKEEPING\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.vaiTro").value("ROLE_HOUSEKEEPING"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=? AND action='ACCOUNT_ROLE_CHANGED'",Integer.class,linked.getId()));
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_RECEPTIONIST\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_BRANCH_REQUIRED"));
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_RECEPTIONIST\",\"branchId\":"+otherFixture[0]+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.vaiTro").value("ROLE_RECEPTIONIST"));
        assertEquals(otherFixture[0],jdbc.queryForObject("SELECT branch_id FROM hotel.users WHERE id=?",Long.class,user));
        role("ADMIN");
        mvc.perform(patch("/api/v1/admin/accounts/" + linked.getId() + "/role").header("Authorization", bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.vaiTro").value("ROLE_ADMIN"));
        assertEquals("ROLE_ADMIN", accounts.findById(linked.getId()).orElseThrow().getVaiTro());
        assertEquals("ADMIN", jdbc.queryForObject(
                "SELECT r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?", String.class, user));
        assertNull(jdbc.queryForObject("SELECT branch_id FROM hotel.users WHERE id=?",Long.class,user));
        assertEquals(3,jdbc.queryForObject("SELECT token_version FROM hotel.account WHERE id=?",Integer.class,linked.getId()));
        assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=? AND action='ACCOUNT_ROLE_CHANGED'",Integer.class,linked.getId()));
        assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='users' AND entity_id=? AND action='STAFF_ROLE_SCOPE_CHANGED'",Integer.class,user));
        var latest=jdbc.queryForMap("SELECT before_data::text AS before_payload,after_data::text AS after_payload FROM hotel.audit_logs WHERE entity_name='users' AND entity_id=? AND action='STAFF_ROLE_SCOPE_CHANGED' ORDER BY id DESC LIMIT 1",user);
        assertEquals("RECEPTIONIST",json.readTree(latest.get("before_payload").toString()).path("role").asText());
        assertEquals("ADMIN",json.readTree(latest.get("after_payload").toString()).path("role").asText());
        assertTrue(json.readTree(latest.get("after_payload").toString()).path("branchId").isNull());

        Account unlinkedStaff=account("unlinked-role-target@example.test","ROLE_USER","DA_KICH_HOAT");
        mvc.perform(patch("/api/v1/admin/accounts/"+unlinkedStaff.getId()+"/role").header("Authorization",bearer(admin))
                .contentType("application/json").content("{\"vaiTro\":\"ROLE_RECEPTIONIST\",\"branchId\":"+fixture[0]+"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STAFF_LINK_REQUIRED"));

        // Locking the Account also blocks the linked user's HTTP Basic login.
        String hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("fixture-only");
        jdbc.update("UPDATE hotel.users SET password_hash=? WHERE id=?", hash, user);
        var basic = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .httpBasic("linked-role@example.test", "fixture-only");
        mvc.perform(get("/api/reservations/999999/payments").with(basic)).andExpect(status().isNotFound());
        accountService.updateAccountStatus(linked.getId(), "BI_KHOA", session(admin));
        mvc.perform(get("/api/reservations/999999/payments").with(basic)).andExpect(status().isUnauthorized());
    }

    // ---- #11 profile synchronisation ----
    @Test
    void profileUpdateSyncsLinkedRowsAndRollsBackTogether() throws Exception {
        registerAndVerify("profile@example.test");
        String token = loginBearer("profile@example.test");
        mvc.perform(put("/api/v1/accounts/me").header("Authorization", token).contentType("application/json")
                .content("{\"hoTen\":\"  Updated Guest  \",\"soDienThoai\":\"0911222333\"}")).andExpect(status().isOk());
        var linked = jdbc.queryForMap("""
                SELECT u.full_name AS user_name, u.phone AS user_phone, c.full_name AS customer_name, c.phone AS customer_phone
                FROM hotel.account a JOIN hotel.account_user_links l ON l.account_id=a.id JOIN hotel.users u ON u.id=l.user_id
                JOIN hotel.customers c ON c.user_id=u.id WHERE a.email='profile@example.test'
                """);
        assertEquals(java.util.Map.of("user_name", "Updated Guest", "user_phone", "0911222333",
                "customer_name", "Updated Guest", "customer_phone", "0911222333"), linked);

        Account unlinked = account("profile-unlinked@example.test", "ROLE_USER", "DA_KICH_HOAT");
        mvc.perform(put("/api/v1/accounts/me").header("Authorization", bearer(unlinked)).contentType("application/json")
                .content("{\"hoTen\":\"Solo\",\"soDienThoai\":\"\"}")).andExpect(status().isOk());
        assertEquals("Solo", accounts.findById(unlinked.getId()).orElseThrow().getHoTen());
        assertNull(accounts.findById(unlinked.getId()).orElseThrow().getSoDienThoai());

        jdbc.execute("ALTER TABLE hotel.customers ADD CONSTRAINT reject_profile_test CHECK (phone IS DISTINCT FROM '0999999999')");
        try {
            mvc.perform(put("/api/v1/accounts/me").header("Authorization", token).contentType("application/json")
                    .content("{\"hoTen\":\"Should Roll Back\",\"soDienThoai\":\"0999999999\"}"))
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("ALTER TABLE hotel.customers DROP CONSTRAINT reject_profile_test");
        }
        assertEquals("Updated Guest", accounts.findByEmail("profile@example.test").orElseThrow().getHoTen());
        assertEquals("0911222333", jdbc.queryForObject("SELECT phone FROM hotel.users WHERE email='profile@example.test'", String.class));
    }

    // ---- #5 verified account whose e-mail already belongs to hotel.users ----
    @Test
    void verificationWithExistingHotelUserWaitsForReviewAndBookingSaysSo() throws Exception {
        fixtureUser("shared@example.test", "!", role("RECEPTIONIST"), null);
        assertEquals("PENDING_REVIEW", registerAndVerify("shared@example.test"));
        Account account = accounts.findByEmail("shared@example.test").orElseThrow();
        assertEquals("DA_KICH_HOAT", account.getTrangThai());
        assertEquals("EMAIL_EXISTS_IN_HOTEL_USERS", jdbc.queryForObject(
                "SELECT reason FROM hotel.account_link_reviews WHERE account_id=?", String.class, account.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_user_links WHERE account_id=?", Integer.class, account.getId()));
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", loginBearer("shared@example.test"))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"maLoaiPhong\":\"hotel:1\",\"soLuongPhong\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\"}"
                        .formatted(LocalDate.now().plusDays(5), LocalDate.now().plusDays(6))))
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("BOOKING_PROFILE_PENDING_REVIEW")));

        assertEquals("READY", registerAndVerify("fresh-guest@example.test"));
        assertEquals(com.Hotel.Module_TaiKhoan.service.HotelCustomerProvisioning.Result.ALREADY_LINKED,
                provisioning.provision(accounts.findByEmail("fresh-guest@example.test").orElseThrow()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM hotel.users WHERE email='fresh-guest@example.test'", Integer.class));
    }

    // ---- #4 idempotent hold / #6 search by room count and nightly price ----
    private String guestHold(String bearer,long type,LocalDate from,LocalDate to) throws Exception {
        return mvc.perform(post("/api/v1/bookings/hold").header("Authorization",bearer)
                .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"maLoaiPhong\":\"hotel:%d\",\"soLuongPhong\":1,\"soKhach\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\"}".formatted(type,from,to)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private String cancellationBody(String reason,int fee,int refund) {
        return "{\"reason\":\"%s\",\"expectedFee\":%d,\"expectedRefundTotal\":%d}".formatted(reason,fee,refund);
    }

    @Test
    void catalogueDeleteWaitsForUsageAndThenRefusesToEraseTheUsedOffering() throws Exception {
        long[] fixture=stayFixture("Catalogue delete race",1);
        String admin=linkedBearer("catalogue-race-admin-login@example.test",fixtureUser("catalogue-race-admin@example.test","!",role("ADMIN"),null));
        registerAndVerify("catalogue-race-guest@example.test");String guest=loginBearer("catalogue-race-guest@example.test");
        var created=json.readTree(mvc.perform(post("/api/v1/management/services").header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(Map.of("branchId",fixture[0],"name","Contended service","category","Other","unit","item","price",10))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long service=created.path("id").asLong();
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",reservation);
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var writer=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                jdbc.queryForList("SELECT id FROM hotel.services WHERE id=? FOR SHARE",service);held.countDown();
                try{assertTrue(release.await(10,TimeUnit.SECONDS));}catch(InterruptedException ex){throw new IllegalStateException(ex);}
                jdbc.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,1,10)",reservation,service);return null;
            }));
            assertTrue(held.await(10,TimeUnit.SECONDS));
            var deletion=pool.submit(()->mvc.perform(delete("/api/v1/management/services/"+service).header("Authorization",admin).param("expectedVersion","0")).andReturn().getResponse());
            waitUntil("catalogue deletion did not wait for the UC18 offering lock","SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT * FROM hotel.services%'");
            release.countDown();writer.get(15,TimeUnit.SECONDS);var response=deletion.get(15,TimeUnit.SECONDS);
            assertEquals(409,response.getStatus());assertEquals("SERVICE_ALREADY_USED",json.readTree(response.getContentAsString()).path("code").asText());
        }finally{release.countDown();pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.services WHERE id=?",Integer.class,service));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.service_usages WHERE service_id=?",Integer.class,service));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='services' AND entity_id=? AND action='SERVICE_DELETED'",Integer.class,service));
    }

    @Test
    void serviceCataloguePreservesUsagePricesAndOnlyDeletesNeverUsedServices() throws Exception {
        long[] fixture=stayFixture("Service catalogue",1);
        String admin=linkedBearer("catalogue-admin-login@example.test",fixtureUser("catalogue-admin@example.test","!",role("ADMIN"),null));
        String staff=linkedBearer("catalogue-staff-login@example.test",fixtureUser("catalogue-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        registerAndVerify("catalogue-guest@example.test");String guest=loginBearer("catalogue-guest@example.test");
        String url="/api/v1/management/services";
        String body=json.writeValueAsString(Map.of("branchId",fixture[0],"name","Laundry","category","Laundry","unit","item","price",25));
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.name").exists()).andExpect(jsonPath("$.errors.price").exists());
        var created=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.active").value(true)).andReturn().getResponse().getContentAsString());
        long service=created.path("id").asLong();
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(body.replace("Laundry"," laundry ")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.name").exists());
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',actual_checkin=clock_timestamp() WHERE id=?",reservation);
        String usages="/api/reservations/"+reservation+"/services";
        mvc.perform(post(usages).header("Authorization",staff).contentType("application/json").content("{\"serviceId\":"+service+",\"quantity\":1}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.unitPrice").value(25));
        mvc.perform(put(url+"/"+service+"/price").header("Authorization",admin).contentType("application/json").content("{\"price\":40,\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(post(usages).header("Authorization",staff).contentType("application/json").content("{\"serviceId\":"+service+",\"quantity\":1}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.unitPrice").value(40));
        assertEquals(List.of(25,40),jdbc.queryForList("SELECT unit_price::integer FROM hotel.service_usages WHERE reservation_id=? ORDER BY id",Integer.class,reservation));
        mvc.perform(delete(url+"/"+service).header("Authorization",admin).param("expectedVersion","1"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SERVICE_ALREADY_USED"));
        mvc.perform(post(url+"/"+service+"/stop").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get(usages+"/catalogue").header("Authorization",staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem((int)service))));
        mvc.perform(post(usages).header("Authorization",staff).contentType("application/json").content("{\"serviceId\":"+service+",\"quantity\":1}"))
                .andExpect(status().isNotFound());
        assertEquals(List.of(25,40),jdbc.queryForList("SELECT unit_price::integer FROM hotel.service_usages WHERE reservation_id=? ORDER BY id",Integer.class,reservation));
        var unusedBody=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(body);
        unusedBody.put("name","Unused");
        var unused=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(unusedBody.toString()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long unusedId=unused.path("id").asLong();
        mvc.perform(delete(url+"/"+unusedId).header("Authorization",admin).param("expectedVersion","0")).andExpect(status().isNoContent());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.services WHERE id=?",Integer.class,unusedId));
        mvc.perform(get(url).header("Authorization",admin).param("branchId",Long.toString(fixture[0])).param("category","laundry"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(service));
        mvc.perform(put(url+"/"+service+"/price").header("Authorization",admin).contentType("application/json").content("{\"price\":-1,\"expectedVersion\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url+"/"+service+"/price").header("Authorization",admin).contentType("application/json").content("{\"price\":50,\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_SERVICE_VERSION"));
        assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='services' AND entity_id=?",Integer.class,service));
    }

    @Test
    void branchManagementValidatesUniqueNamesVersionsAndAdminAuthority() throws Exception {
        String admin=linkedBearer("branch-admin-login@example.test",fixtureUser("branch-admin@example.test","!",role("ADMIN"),null));
        registerAndVerify("branch-guest@example.test");String guest=loginBearer("branch-guest@example.test");
        String url="/api/v1/management/branches",name="Branch "+UUID.randomUUID();
        String body=json.writeValueAsString(Map.of("name",name,"address","Address","city","City","phone","0901234567","checkinTime","14:00","checkoutTime","12:00"));
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.name").exists()).andExpect(jsonPath("$.errors.checkinTime").exists());
        var created=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.roomCount").value(0)).andReturn().getResponse().getContentAsString());
        long id=created.path("id").asLong();
        mvc.perform(get(url+"/"+id).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value(name));
        String duplicate=json.writeValueAsString(Map.of("name","  "+name.toUpperCase(java.util.Locale.ROOT)+"  ","address","Address","city","City","phone","0901234567","checkinTime","14:00","checkoutTime","12:00"));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(duplicate))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.name").exists());
        String update=json.writeValueAsString(Map.of("name",name,"address","Updated address","city","Hue","phone","0907654321","checkinTime","15:00","checkoutTime","11:00","expectedVersion",0));
        mvc.perform(put(url+"/"+id).header("Authorization",admin).contentType("application/json").content(update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.address").value("Updated address"));
        mvc.perform(put(url+"/"+id).header("Authorization",admin).contentType("application/json").content(update))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_BRANCH_VERSION"));
        mvc.perform(get(url).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[*].id",org.hamcrest.Matchers.hasItem((int)id)));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='branches' AND entity_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.branches WHERE lower(btrim(name))=lower(?)",Integer.class,name));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(body.replace("14:00","invalid"))).andExpect(status().isBadRequest());
    }

    @Test
    void branchDeactivationRetainsHistoryIsIdempotentAndBlocksLiveStays() throws Exception {
        String admin=maintenanceAdmin("branch-deactivation");long[] idle=stayFixture("Branch deactivation idle",1);
        String url="/api/v1/management/branches/"+idle[0]+"/deactivate";
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.version").value(1));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='branches' AND entity_id=? AND action='BRANCH_DEACTIVATED'",Integer.class,idle[0]));
        assertNull(jdbc.queryForObject("SELECT deleted_at FROM hotel.branches WHERE id=?",java.sql.Timestamp.class,idle[0]),"deactivation is a soft state change");
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.branches WHERE id=?",Integer.class,idle[0]));

        long[] pending=stayFixture("Branch deactivation pending",1);
        registerAndVerify("branch-deactivation-guest@example.test");String guest=loginBearer("branch-deactivation-guest@example.test");
        LocalDate arrival=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(4);
        String code=guestHold(guest,pending[1],arrival,arrival.plusDays(1));
        String pendingUrl="/api/v1/management/branches/"+pending[0]+"/deactivate";
        long before=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        mvc.perform(post(pendingUrl).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_HAS_ACTIVE_RESERVATIONS"));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,pending[0]));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        long reservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN',check_in=current_date-2,check_out=current_date-1,hold_expires_at=NULL WHERE id=?",reservation);
        mvc.perform(post(pendingUrl).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_HAS_ACTIVE_RESERVATIONS"));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,pending[0]));
        assertEquals(before,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE code=?",Integer.class,code));
    }

    /** OC-30.02 / UC30 2a: the 409 lists exactly the reservations that block, under the same condition. */
    @Test
    void branchDeactivationListsExactlyTheReservationsThatBlockIt() throws Exception {
        long[] fixture=stayFixture("Branch blocking list",8);long branch=fixture[0],type=fixture[1];
        long adminUser=fixtureUser("branch-blocking-admin@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("branch-blocking-admin-login@example.test",adminUser);
        String manager=linkedBearer("branch-blocking-manager-login@example.test",fixtureUser("branch-blocking-manager@example.test","!",role("MANAGER"),branch));
        String staff=linkedBearer("branch-blocking-staff-login@example.test",fixtureUser("branch-blocking-staff@example.test","!",role("RECEPTIONIST"),branch));
        long customer=jdbc.queryForObject("INSERT INTO hotel.customers(full_name,email) VALUES('Blocking guest','branch-blocking-guest@example.test') RETURNING id",Long.class);
        java.util.function.BiFunction<String,String,Long> reservation=(status,dates)->jdbc.queryForObject(
                "INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,hold_expires_at) VALUES(?,?,?,"+dates+",?::hotel.reservation_status,"
                +("PENDING_PAYMENT".equals(status)?"clock_timestamp()+interval '10 minutes'":"NULL")+") RETURNING id",
                Long.class,"BLOCK-"+UUID.randomUUID().toString().substring(0,18),branch,customer,status);
        String today="(clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";
        long inHouse=reservation.apply("CHECKED_IN",today+"-2,"+today+"+1");      // arrived before today, still staying
        long arrivingToday=reservation.apply("CONFIRMED",today+","+today+"+2");
        long upcoming=reservation.apply("CONFIRMED",today+"+3,"+today+"+4");
        long liveHold=reservation.apply("PENDING_PAYMENT",today+"+4,"+today+"+5");
        List<Long> notBlocking=new java.util.ArrayList<>();
        long expiredHold=reservation.apply("PENDING_PAYMENT",today+"+5,"+today+"+6");
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=clock_timestamp()-interval '1 minute' WHERE id=?",expiredHold);notBlocking.add(expiredHold);
        notBlocking.add(reservation.apply("CONFIRMED",today+"-1,"+today+"+1")); // arrival day passed without check-in: UC20 no-show scope
        notBlocking.add(reservation.apply("CANCELLED",today+"+2,"+today+"+3"));
        notBlocking.add(reservation.apply("NO_SHOW",today+"-1,"+today+"+1"));
        notBlocking.add(reservation.apply("CHECKED_OUT",today+"-3,"+today+"-1"));
        String url="/api/v1/management/branches/"+branch+"/deactivate";
        // Admin scope only.
        for(String other:List.of(manager,staff))
            mvc.perform(post(url).header("Authorization",other).contentType("application/json").content("{\"expectedVersion\":0}")).andExpect(status().isForbidden());
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        String body=mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_HAS_ACTIVE_RESERVATIONS"))
                .andExpect(jsonPath("$.message").exists()).andExpect(jsonPath("$.affectedBookingCount").value(4))
                .andReturn().getResponse().getContentAsString();
        var listed=json.readTree(body).path("affectedBookings");
        assertEquals(List.of(inHouse,arrivingToday,upcoming,liveHold),
                java.util.stream.StreamSupport.stream(listed.spliterator(),false).map(n->n.path("id").asLong()).toList(),"ordered by arrival date");
        assertEquals("IN_HOUSE",listed.get(0).path("blockReason").asText());assertEquals("CHECKED_IN",listed.get(0).path("status").asText());
        assertEquals("UPCOMING",listed.get(1).path("blockReason").asText());assertEquals("CONFIRMED",listed.get(2).path("status").asText());
        assertEquals("PENDING_PAYMENT",listed.get(3).path("status").asText());assertFalse(listed.get(3).path("holdExpiresAt").isNull());
        assertEquals(jdbc.queryForObject("SELECT code FROM hotel.reservations WHERE id=?",String.class,upcoming),listed.get(2).path("code").asText());
        assertEquals(jdbc.queryForObject("SELECT check_in::text FROM hotel.reservations WHERE id=?",String.class,inHouse),listed.get(0).path("checkIn").asText());
        for(var node:listed)assertFalse(notBlocking.contains(node.path("id").asLong()));
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,branch));
        assertEquals(0,jdbc.queryForObject("SELECT version FROM hotel.branches WHERE id=?",Integer.class,branch));
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class),"a refused deactivation writes no audit");
        // expectedVersion is still checked first.
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":3}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_BRANCH_VERSION")).andExpect(jsonPath("$.affectedBookings").doesNotExist());

        // Once served, a booking being created concurrently is still caught: the deactivation waits for it and lists it.
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_OUT' WHERE id=?",inHouse);
        jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE id IN (?,?,?)",arrivingToday,upcoming,liveHold);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(9);
        var created=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var booking=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                long id=jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?)",
                        Long.class,customer,branch,from,from.plusDays(1),type,"BLOCK-RACE-"+UUID.randomUUID().toString().substring(0,12));
                created.countDown();
                try{assertTrue(release.await(10,TimeUnit.SECONDS));}catch(InterruptedException ex){throw new IllegalStateException(ex);}
                return id;
            }));
            assertTrue(created.await(10,TimeUnit.SECONDS));
            var deactivation=pool.submit(()->mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                    .andReturn().getResponse());
            waitUntil("deactivation did not wait for the booking transaction",
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%FROM hotel.branches b WHERE b.id=%FOR UPDATE OF b%'");
            release.countDown();
            long raced=booking.get(15,TimeUnit.SECONDS);var response=deactivation.get(15,TimeUnit.SECONDS);
            assertEquals(409,response.getStatus());
            var raceList=json.readTree(response.getContentAsString());
            assertEquals(1,raceList.path("affectedBookingCount").asInt());assertEquals(raced,raceList.path("affectedBookings").get(0).path("id").asLong());
            assertTrue(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,branch));
            jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE id=?",raced);
        }finally{release.countDown();pool.shutdownNow();}
        // Nothing blocks any more: soft deactivation succeeds with one audit and keeps every reservation.
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.version").value(1));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='branches' AND entity_id=? AND action='BRANCH_DEACTIVATED' AND actor_id=?",Integer.class,branch,adminUser));
        assertEquals(10,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,branch));
    }

    /** P2: total and list come from one statement; above 200 the list is capped while the total stays complete. */
    @Test
    void branchDeactivationTotalAndListAgreeAboveTheListLimitAndAcrossAHoldExpiry() throws Exception {
        long[] fixture=stayFixture("Branch blocking limit",1);long branch=fixture[0];
        String admin=linkedBearer("branch-limit-admin-login@example.test",fixtureUser("branch-limit-admin@example.test","!",role("ADMIN"),null));
        long customer=jdbc.queryForObject("INSERT INTO hotel.customers(full_name,email) VALUES('Limit guest','branch-limit-guest@example.test') RETURNING id",Long.class);
        String prefix="LIM-"+UUID.randomUUID().toString().substring(0,8)+"-",today="(clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";
        jdbc.update("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status) SELECT ?||g,?,?,"+today+"+(g%30),"+today+"+(g%30)+1,'CONFIRMED' FROM generate_series(1,205) g",
                prefix,branch,customer);
        jdbc.update("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status) SELECT ?||'X'||g,?,?,"+today+"+1,"+today+"+2,'CANCELLED' FROM generate_series(1,3) g",
                prefix,branch,customer);
        String url="/api/v1/management/branches/"+branch+"/deactivate";
        var body=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_HAS_ACTIVE_RESERVATIONS")).andExpect(jsonPath("$.message").exists())
                .andReturn().getResponse().getContentAsString());
        assertEquals(205,body.path("affectedBookingCount").asInt(),"the total counts every blocking reservation");
        var listed=java.util.stream.StreamSupport.stream(body.path("affectedBookings").spliterator(),false).map(n->n.path("id").asLong()).toList();
        assertEquals(jdbc.queryForList("SELECT id FROM hotel.reservations WHERE branch_id=? AND status='CONFIRMED' ORDER BY check_in,id LIMIT 200",Long.class,branch),listed,
                "the list keeps the first 200 by arrival date");
        assertTrue(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,branch));

        // Expiry boundary: only a payment hold blocks. Every refusal reports the same total as its list; once it expires, deactivation succeeds.
        jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE branch_id=? AND status='CONFIRMED'",branch);
        long hold=jdbc.queryForObject("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,hold_expires_at) VALUES(?,?,?,"+today+"+1,"+today+"+2,'PENDING_PAYMENT',clock_timestamp()+interval '1500 milliseconds') RETURNING id",
                Long.class,prefix+"HOLD",branch,customer);
        int refused=0;boolean deactivated=false;long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(!deactivated && System.nanoTime()<deadline){
            var response=mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":0}")).andReturn().getResponse();
            if(response.getStatus()==200){deactivated=true;break;}
            assertEquals(409,response.getStatus());var refusal=json.readTree(response.getContentAsString());
            assertEquals(1,refusal.path("affectedBookingCount").asInt());assertEquals(1,refusal.path("affectedBookings").size(),"total and list agree");
            assertEquals(hold,refusal.path("affectedBookings").get(0).path("id").asLong());refused++;
        }
        assertTrue(refused>0,"the live hold blocked at first");assertTrue(deactivated,"the expired hold no longer blocks");
        assertFalse(jdbc.queryForObject("SELECT active FROM hotel.branches WHERE id=?",Boolean.class,branch));
        assertEquals(209,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,branch));
    }

    @Test
    void roomCatalogueCreateAndEditPersistsPositiveBasePriceVersionAndAudit() throws Exception {
        long[] fixture=stayFixture("Room catalogue CRUD",1);String admin=maintenanceAdmin("room-catalogue-crud");String url="/api/v1/room-catalogue";
        String invalid="{\"name\":\"Zero price\",\"capacity\":2,\"basePrice\":0,\"images\":[]}";
        mvc.perform(post(url+"/branches/"+fixture[0]+"/room-types").header("Authorization",admin).contentType("application/json").content(invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.basePrice").exists());
        var typeRequest=new java.util.LinkedHashMap<String,Object>();typeRequest.put("name","Managed room type");typeRequest.put("description","Initial");typeRequest.put("capacity",2);
        typeRequest.put("basePrice",150);typeRequest.put("areaM2",25);typeRequest.put("bedType","Queen");typeRequest.put("amenities","WiFi");typeRequest.put("viewDescription","City");typeRequest.put("images",List.of());
        var created=json.readTree(mvc.perform(post(url+"/branches/"+fixture[0]+"/room-types").header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(typeRequest)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.target.version").value(0)).andExpect(jsonPath("$.roomType.basePrice").value(150)).andReturn().getResponse().getContentAsString());
        long type=created.path("target").path("id").asLong();typeRequest.put("basePrice",175);typeRequest.put("capacity",3);typeRequest.put("expectedVersion",0);
        mvc.perform(put(url+"/room-types/"+type).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(typeRequest)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.target.version").value(1)).andExpect(jsonPath("$.roomType.capacity").value(3)).andExpect(jsonPath("$.roomType.basePrice").value(175));
        mvc.perform(put(url+"/room-types/"+type).header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(typeRequest)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_ROOM_CATALOGUE"));
        var roomCreated=json.readTree(mvc.perform(post(url+"/branches/"+fixture[0]+"/rooms").header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(new com.Hotel.Module_Phong.entity.RoomCatalogue.RoomDraft("201",2,type,"City",null))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.target.version").value(0)).andReturn().getResponse().getContentAsString());
        long room=roomCreated.path("target").path("id").asLong();
        mvc.perform(put(url+"/rooms/"+room).header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(new com.Hotel.Module_Phong.entity.RoomCatalogue.RoomDraft("202",3,type,"Garden",0L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.target.version").value(1)).andExpect(jsonPath("$.room.roomNumber").value("202"));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_types' AND entity_id=?",Integer.class,type));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='rooms' AND entity_id=?",Integer.class,room));
        assertEquals(new java.math.BigDecimal("175.00"),jdbc.queryForObject("SELECT base_price FROM hotel.room_types WHERE id=?",java.math.BigDecimal.class,type));
        assertEquals("READY",jdbc.queryForObject("SELECT cleaning::text FROM hotel.rooms WHERE id=?",String.class,room));
    }

    @Test
    void serviceCatalogueMapsLegacyLabelsToCanonicalGroupsAndFiltersByGroup() throws Exception {
        long[] fixture=stayFixture("Service groups",1);String admin=maintenanceAdmin("service-groups");String url="/api/v1/management/services";
        Map<String,String> labels=Map.of("FOOD_AND_BEVERAGE","Food","LAUNDRY","Laundry","MINIBAR","Minibar","TRANSPORTATION","Transport","OTHER","Khac");
        java.util.ArrayList<Long> ids=new java.util.ArrayList<>();int index=0;
        for(var entry:labels.entrySet()){
            String body=json.writeValueAsString(Map.of("branchId",fixture[0],"name","Group "+index++,"category",entry.getValue(),"unit","item","price",25));
            var created=json.readTree(mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(body))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.serviceGroup").value(entry.getKey())).andReturn().getResponse().getContentAsString());
            ids.add(created.path("id").asLong());
        }
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(Map.of("branchId",fixture[0],"name","Invalid group","category","LODGING","unit","item","price",10))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.category").exists());
        for(var entry:labels.entrySet())mvc.perform(get(url).header("Authorization",admin).param("branchId",Long.toString(fixture[0])).param("category",entry.getKey()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].serviceGroup").value(entry.getKey()));
        assertEquals(5,jdbc.queryForObject("SELECT count(*) FROM hotel.services WHERE branch_id=? AND service_group IN ('FOOD_AND_BEVERAGE','LAUNDRY','MINIBAR','TRANSPORTATION','OTHER')",Integer.class,fixture[0]));
        assertEquals(5,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='services' AND entity_id IN (?,?,?,?,?) AND action='SERVICE_CREATED'",Integer.class,ids.toArray()));
    }

    /** OC-26.01: a name is unique per branch and canonical service_group, whatever legacy category label a row carries. */
    @Test
    void serviceNamesAreUniqueWithinBranchAndCanonicalGroupAcrossLegacyLabelsAndConcurrentRequests() throws Exception {
        long[] fixture=stayFixture("Service unique group",1),other=stayFixture("Service unique other branch",1);
        String admin=maintenanceAdmin("service-unique-group");String url="/api/v1/management/services";
        long legacy=jdbc.queryForObject("INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price) VALUES(?,'Giặt ủi','LAUNDRY','Giặt áo','cái',35000) RETURNING id",Long.class,fixture[0]);
        java.util.function.Function<Map<String,Object>,String> body=values->{try{return json.writeValueAsString(values);}catch(Exception ex){throw new IllegalStateException(ex);}};
        for(String name:List.of("Giặt áo","  GIặT áo  "))
            mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
                    .content(body.apply(Map.of("branchId",fixture[0],"name",name,"category","LAUNDRY","unit","cái","price",40000))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errors.name").exists());
        // The legacy label itself maps to the same group and is refused too.
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
                .content(body.apply(Map.of("branchId",fixture[0],"name","Giặt áo","category","Giặt ủi","unit","cái","price",40000))))
                .andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.services WHERE branch_id=? AND lower(btrim(name))=lower('Giặt áo')",Integer.class,fixture[0]));
        // Another branch, or another group of the same branch, may use the name.
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
                .content(body.apply(Map.of("branchId",other[0],"name","Giặt áo","category","LAUNDRY","unit","cái","price",40000))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.serviceGroup").value("LAUNDRY"));
        mvc.perform(post(url).header("Authorization",admin).contentType("application/json")
                .content(body.apply(Map.of("branchId",fixture[0],"name","Giặt áo","category","OTHER","unit","cái","price",40000))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.serviceGroup").value("OTHER"));
        // The legacy row keeps its id and label.
        assertEquals("Giặt ủi",jdbc.queryForObject("SELECT category FROM hotel.services WHERE id=?",String.class,legacy));
        // Two simultaneous requests: the database index lets exactly one through.
        String race=body.apply(Map.of("branchId",fixture[0],"name","Ủi quần","category","LAUNDRY","unit","cái","price",20000));
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{
            var statuses=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<2;i++)statuses.add(pool.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));
                return mvc.perform(post(url).header("Authorization",admin).contentType("application/json").content(race)).andReturn().getResponse().getStatus();}));
            start.countDown();
            var results=new java.util.ArrayList<Integer>();for(var status:statuses)results.add(status.get(20,TimeUnit.SECONDS));
            java.util.Collections.sort(results);assertEquals(List.of(201,409),results);
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.services WHERE branch_id=? AND service_group='LAUNDRY' AND name='Ủi quần'",Integer.class,fixture[0]));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update(
                "INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price) VALUES(?,'Laundry','LAUNDRY',' giặt áo','cái',1)",fixture[0]));
    }

    private static String rowsDigest(JdbcTemplate db,String table){
        return db.queryForObject("SELECT md5(coalesce(string_agg(t::text,'|' ORDER BY t.id),'')) FROM hotel."+table+" t",String.class);
    }

    /** OC-26.01 upgrade: legacy-labelled services keep ids, usages and invoices; V37 adds the group-level index. */
    @Test
    void serviceGroupUniquenessUpgradesLegacyLabelsAndStopsOnConflictsWithoutTouchingData() throws Exception {
        jdbc.execute("CREATE DATABASE service_group_upgrade TEMPLATE template0 LC_COLLATE 'C' LC_CTYPE 'C'");
        var source=new DriverManagerDataSource(PG.getJdbcUrl("postgres","service_group_upgrade"),"postgres","");
        var db=new JdbcTemplate(source);
        Flyway.configure().dataSource(source).schemas("hotel").target("34").load().migrate();
        long one=db.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES('Legacy one','A','C') RETURNING id",Long.class);
        long two=db.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES('Legacy two','A','C') RETURNING id",Long.class);
        long laundry=db.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Giặt ủi','Giặt áo','cái',35000) RETURNING id",Long.class,one);
        long minibar=db.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Minibar','Giặt áo','chai',15000) RETURNING id",Long.class,one);
        long elsewhere=db.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Giặt ủi','Giặt áo','cái',30000) RETURNING id",Long.class,two);
        long customer=db.queryForObject("INSERT INTO hotel.customers(full_name) VALUES('Legacy guest') RETURNING id",Long.class);
        long stay=db.queryForObject("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status) VALUES('LEGACY-SVC',?,?,current_date-2,current_date-1,'CHECKED_IN') RETURNING id",Long.class,one,customer);
        db.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,2,35000)",stay,laundry);
        long invoice=db.queryForObject("INSERT INTO hotel.invoices(reservation_id,invoice_number,room_amount,service_amount,total) VALUES(?,'INV-LEGACY-SVC',0,70000,70000) RETURNING id",Long.class,stay);
        db.update("INSERT INTO hotel.invoice_lines(invoice_id,line_type,description,quantity,unit_price,amount) VALUES(?,'SERVICE','Giặt áo',2,35000,70000)",invoice);
        db.update("UPDATE hotel.invoices SET status='CLOSED',closed_at=now() WHERE id=?",invoice);
        db.update("UPDATE hotel.reservations SET status='CHECKED_OUT' WHERE id=?",stay);
        String catalogue="SELECT md5(string_agg(concat_ws(',',id,branch_id,category,name,unit,current_price,active,version,deleted_at),'|' ORDER BY id)) FROM hotel.services";
        String services=db.queryForObject(catalogue,String.class),usages=rowsDigest(db,"service_usages"),invoices=rowsDigest(db,"invoices"),lines=rowsDigest(db,"invoice_lines");

        var flyway=Flyway.configure().dataSource(source).schemas("hotel").load();
        flyway.migrate();
        assertEquals("43",flyway.info().current().getVersion().getVersion());
        assertEquals(usages,rowsDigest(db,"service_usages"));assertEquals(invoices,rowsDigest(db,"invoices"));assertEquals(lines,rowsDigest(db,"invoice_lines"));
        assertEquals(List.of(laundry,minibar,elsewhere),db.queryForList("SELECT id FROM hotel.services ORDER BY id",Long.class));
        assertEquals("LAUNDRY",db.queryForObject("SELECT service_group FROM hotel.services WHERE id=?",String.class,laundry));
        assertEquals("Giặt ủi",db.queryForObject("SELECT category FROM hotel.services WHERE id=?",String.class,laundry));
        assertEquals("MINIBAR",db.queryForObject("SELECT service_group FROM hotel.services WHERE id=?",String.class,minibar));
        assertEquals(services,db.queryForObject(catalogue,String.class),"only the additive service_group column was filled");
        // The V37 index folds accented Vietnamese capitals even in C, without dropping the accents.
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update(
                "INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price) VALUES(?,'LAUNDRY','LAUNDRY','GIẶT ÁO','cái',1)",one));
        db.update("INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price) VALUES(?,'LAUNDRY','LAUNDRY','Giat ao','cái',1)",one);
        db.update("INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price) VALUES(?,'OTHER','OTHER','Giặt áo','cái',1)",one);

        // Create name conflicts through three historical category spellings before V33 fills service_group.
        jdbc.execute("CREATE DATABASE service_group_conflict TEMPLATE template0 LC_COLLATE 'C' LC_CTYPE 'C'");
        var conflictSource=new DriverManagerDataSource(PG.getJdbcUrl("postgres","service_group_conflict"),"postgres","");
        var conflictDb=new JdbcTemplate(conflictSource);
        Flyway.configure().dataSource(conflictSource).schemas("hotel").target("34").load().migrate();
        long branch=conflictDb.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES('Conflict','A','C') RETURNING id",Long.class);
        long oldLabel=conflictDb.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Giặt ủi','Giặt áo','cái',35000) RETURNING id",Long.class,branch);
        long newLabel=conflictDb.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'LAUNDRY','giặt áo ','cái',40000) RETURNING id",Long.class,branch);
        long upperLabel=conflictDb.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Laundry','GIẶT ÁO','cái',45000) RETURNING id",Long.class,branch);
        // A second pair where one duplicate was already stopped (active=false) after being used: stopping is not a reconciliation.
        long water=conflictDb.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price) VALUES(?,'Minibar','Nuoc suoi','chai',10000) RETURNING id",Long.class,branch);
        long stoppedWater=conflictDb.queryForObject("INSERT INTO hotel.services(branch_id,category,name,unit,current_price,active) VALUES(?,'Mini bar','NUOC SUOI','chai',12000,false) RETURNING id",Long.class,branch);
        long conflictCustomer=conflictDb.queryForObject("INSERT INTO hotel.customers(full_name) VALUES('Conflict guest') RETURNING id",Long.class);
        long conflictStay=conflictDb.queryForObject("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status) VALUES('CONFLICT-SVC',?,?,current_date-1,current_date+1,'CHECKED_IN') RETURNING id",Long.class,branch,conflictCustomer);
        conflictDb.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,1,35000)",conflictStay,oldLabel);
        conflictDb.update("INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price) VALUES(?,?,1,12000)",conflictStay,stoppedWater);
        String conflictUsages=rowsDigest(conflictDb,"service_usages");
        Flyway.configure().dataSource(conflictSource).schemas("hotel").target("38").load().migrate();
        String readme=Files.readString(Path.of("README.md")).replace("\r\n","\n");
        int queryStart=readme.indexOf("WITH service_names AS (");
        int queryEnd=readme.indexOf("\n```",queryStart);
        assertTrue(queryStart>=0 && queryEnd>queryStart,"README must document how to find conflicts before V37");
        String preflight=readme.substring(queryStart,queryEnd);
        assertEquals(Set.of(List.of(oldLabel,newLabel,upperLabel),List.of(water,stoppedWater)),
                Set.copyOf(conflictDb.query(preflight,(rs,row)->List.of((Long[])rs.getArray("service_ids").getArray()))));

        var conflictFlyway=Flyway.configure().dataSource(conflictSource).schemas("hotel").load();
        var failure=assertThrows(org.flywaydb.core.api.FlywayException.class,conflictFlyway::migrate);
        String message=rootMessage(failure);
        assertTrue(message.contains("uq_services_group_name")&&message.contains("service_group=LAUNDRY"),message);
        assertTrue(message.contains(oldLabel+" category='Giặt ủi' active=t usages=1")&&message.contains(newLabel+" category='LAUNDRY' active=t usages=0")
                &&message.contains(upperLabel+" category='Laundry' active=t usages=0"),message);
        assertTrue(message.contains("service_group=MINIBAR")&&message.contains(stoppedWater+" category='Mini bar' active=f usages=1"),message);
        assertTrue(message.contains("until it returns no conflicts")&&message.contains("active=false does not resolve"),message);
        assertEquals("38",conflictFlyway.info().current().getVersion().getVersion());
        var serviceIds=List.of(oldLabel,newLabel,upperLabel,water,stoppedWater);
        assertEquals(serviceIds,conflictDb.queryForList("SELECT id FROM hotel.services ORDER BY id",Long.class));
        assertEquals(List.of("Giặt áo","giặt áo ","GIẶT ÁO","Nuoc suoi","NUOC SUOI"),conflictDb.queryForList("SELECT name FROM hotel.services ORDER BY id",String.class));
        // Stopping the remaining active duplicate does not unblock the upgrade either: inactive rows are still compared.
        conflictDb.update("UPDATE hotel.services SET active=false WHERE id=?",newLabel);
        message=rootMessage(assertThrows(org.flywaydb.core.api.FlywayException.class,conflictFlyway::migrate));
        assertTrue(message.contains(newLabel+" category='LAUNDRY' active=f usages=0")&&message.contains(stoppedWater+" category='Mini bar' active=f usages=1"),message);
        assertEquals("38",conflictFlyway.info().current().getVersion().getVersion());
        conflictDb.update("UPDATE hotel.services SET active=true WHERE id=?",newLabel);
        assertEquals(conflictUsages,rowsDigest(conflictDb,"service_usages"));
        assertEquals(0,conflictDb.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname='hotel' AND indexname='uq_services_group_name'",Integer.class));
        // Renaming only one of the three laundry rows still leaves the other two in conflict.
        conflictDb.update("UPDATE hotel.services SET name='Giặt áo nhanh',version=version+1 WHERE id=?",newLabel);
        conflictDb.update("UPDATE hotel.services SET name='Nuoc suoi (ngung ban)',version=version+1 WHERE id=?",stoppedWater);
        assertEquals(List.of(List.of(oldLabel,upperLabel)),
                conflictDb.query(preflight,(rs,row)->List.of((Long[])rs.getArray("service_ids").getArray())));
        assertThrows(FlywayException.class,conflictFlyway::migrate);
        assertEquals("38",conflictFlyway.info().current().getVersion().getVersion());
        conflictDb.update("UPDATE hotel.services SET name='Giặt áo chuyên sâu',version=version+1 WHERE id=?",upperLabel);
        assertTrue(conflictDb.queryForList(preflight).isEmpty());
        conflictFlyway.migrate();
        assertEquals("43",conflictFlyway.info().current().getVersion().getVersion());
        assertEquals(conflictUsages,rowsDigest(conflictDb,"service_usages"));
        assertEquals(serviceIds,conflictDb.queryForList("SELECT id FROM hotel.services ORDER BY id",Long.class));
        assertFalse(conflictDb.queryForObject("SELECT active FROM hotel.services WHERE id=?",Boolean.class,stoppedWater),"the stopped service stays stopped");
    }

    private static String rootMessage(Throwable failure){
        var text=new StringBuilder();for(Throwable t=failure;t!=null;t=t.getCause())text.append(t.getMessage()).append('\n');return text.toString();
    }

    @Test
    void noShowRefusesDisabledMockBeforeWritesAndConcurrentWorkersDoNotRefundTwice() throws Exception {
        long[] fixture=stayFixture("No-show race",1);
        registerAndVerify("no-show-race@example.test");String guest=loginBearer("no-show-race@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',check_in=current_date-1,check_out=current_date+1,hold_expires_at=NULL WHERE id=?",id);
        jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.NoShowService.class);
        var mock=applicationContext.getBean(com.Hotel.config.MockPaymentPolicy.class);
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        try{ReflectionTestUtils.setField(mock,"enabled",false);
            var error=assertThrows(com.Hotel.Module_DatPhong.entity.BookingReadException.class,()->service.process(id));assertEquals("MOCK_PAYMENT_DISABLED",error.code());
        }finally{ReflectionTestUtils.setField(mock,"enabled",true);}
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{var futures=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();for(int i=0;i<2;i++)futures.add(pool.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return service.process(id);}));
            start.countDown();int processed=0;for(var future:futures)if(future.get(20,TimeUnit.SECONDS))processed++;assertEquals(1,processed);
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("UPDATE hotel.no_show_outcomes SET fee=1 WHERE reservation_id=?",id));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("INSERT INTO hotel.refunds(reservation_id,payment_id,amount,status,idempotency_key) SELECT ?,payment_id,1,'PENDING',? FROM hotel.refunds WHERE reservation_id=? LIMIT 1",id,UUID.randomUUID().toString(),id));
    }

    @Test
    void noShowProcessesQrCashAndUnpaidOnceAndHonorsExtendedDeadline() throws Exception {
        long[] fixture=stayFixture("No-show processing",4);
        registerAndVerify("no-show@example.test");String guest=loginBearer("no-show@example.test");
        String staff=linkedBearer("no-show-staff-login@example.test",fixtureUser("no-show-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.NoShowService.class);
        var repository=applicationContext.getBean(com.Hotel.Module_DatPhong.repository.NoShowRepository.class);
        for(String method:List.of("MOCK_QR","CASH","UNPAID","EXTENDED")) {
            String code=guestHold(guest,fixture[1],from,from.plusDays(2));
            long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
            jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',check_in=current_date-1,check_out=current_date+1,hold_expires_at=NULL WHERE id=?",id);
            jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
            if(!Set.of("UNPAID","EXTENDED").contains(method))jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,?::hotel.payment_method,'PAID',?)",id,method,UUID.randomUUID().toString());
            if("EXTENDED".equals(method)) {
                jdbc.update("UPDATE hotel.reservations SET arrival_deadline=clock_timestamp()+interval '1 hour' WHERE id=?",id);
                assertFalse(service.process(id));assertFalse(repository.due().contains(id));
                jdbc.update("UPDATE hotel.reservations SET arrival_deadline=clock_timestamp()-interval '1 hour' WHERE id=?",id);
                jdbc.update("DELETE FROM hotel.reservation_nights n USING hotel.reservation_details d,hotel.reservations r WHERE n.reservation_detail_id=d.id AND d.reservation_id=r.id AND r.id=? AND n.stay_date=r.check_in",id);
                var error=assertThrows(com.Hotel.Module_DatPhong.entity.BookingReadException.class,()->service.process(id));
                assertEquals("NO_SHOW_PRICE_SNAPSHOT_MISSING",error.code());
                assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));continue;
            }
            assertTrue(repository.due().contains(id));assertTrue(service.process(id));assertFalse(service.process(id));
            assertEquals("NO_SHOW",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
            assertEquals(100,jdbc.queryForObject("SELECT fee::integer FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='RESERVATION_NO_SHOW'",Integer.class,id));
            if("UNPAID".equals(method)) {
                assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
                assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
                assertEquals(0,jdbc.queryForObject("SELECT retained::integer FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
            } else {
                long refund=jdbc.queryForObject("SELECT id FROM hotel.refunds WHERE reservation_id=?",Long.class,id);
                assertEquals(100,jdbc.queryForObject("SELECT amount::integer FROM hotel.refunds WHERE id=?",Integer.class,refund));
                assertEquals("CASH".equals(method)?"PENDING":"DONE",jdbc.queryForObject("SELECT status FROM hotel.refunds WHERE id=?",String.class,refund));
                if("CASH".equals(method))mvc.perform(post("/api/reservations/"+id+"/refunds/"+refund+"/confirm-cash").header("Authorization",staff)
                        .contentType("application/json").content("{\"cashReturned\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
            }
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=? AND event_key=?",Integer.class,id,"NO_SHOW:"+id));
        }
    }

    @Test
    void noShowRestoreKeepsFeeAndCashRefundHistoryAndRestoresOnlyRemainingInventory() throws Exception {
        long[] fixture=stayFixture("No-show restoration",2),other=stayFixture("No-show restoration other branch",1);
        long actor=fixtureUser("no-show-restore-staff@example.test","!",role("RECEPTIONIST"),fixture[0]);
        String staff=linkedBearer("no-show-restore-login@example.test",actor);
        String outsider=linkedBearer("no-show-restore-other-login@example.test",fixtureUser("no-show-restore-other@example.test","!",role("RECEPTIONIST"),other[0]));
        registerAndVerify("no-show-restore-guest@example.test");String guest=loginBearer("no-show-restore-guest@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(7);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',check_in=current_date-1,check_out=current_date+1,hold_expires_at=NULL WHERE id=?",id);
        jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'CASH','PAID',?)",id,UUID.randomUUID().toString());
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,fixture[1]));
        var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.NoShowService.class);
        assertTrue(service.process(id));assertFalse(service.process(id));
        assertEquals("NO_SHOW",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,fixture[1]));
        long refund=jdbc.queryForObject("SELECT id FROM hotel.refunds WHERE reservation_id=?",Long.class,id);
        mvc.perform(post("/api/reservations/"+id+"/refunds/"+refund+"/confirm-cash").header("Authorization",staff)
                .contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
        String restoreUrl="/api/v1/reception/reservations/"+code+"/no-show/restore";
        mvc.perform(post(restoreUrl).header("Authorization",staff).contentType("application/json").content("{\"reason\":\"\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(restoreUrl).header("Authorization",outsider).contentType("application/json").content("{\"reason\":\"Guest returned\"}"))
                .andExpect(status().isNotFound());
        String body="{\"reason\":\"Guest returned and room remains available\"}";
        mvc.perform(post(restoreUrl).header("Authorization",staff).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(post(restoreUrl).header("Authorization",staff).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_RESERVATION_STATE"));
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,fixture[1]));
        assertEquals(100,jdbc.queryForObject("SELECT fee::integer FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertEquals(100,jdbc.queryForObject("SELECT retained::integer FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertEquals(100,jdbc.queryForObject("SELECT refund_total::integer FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertEquals("DONE",jdbc.queryForObject("SELECT status FROM hotel.refunds WHERE id=?",String.class,refund));
        assertEquals(200,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.payments WHERE reservation_id=? AND status='PAID'",Integer.class,id));
        assertEquals(100,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.refunds WHERE reservation_id=? AND status='DONE'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE action='RESERVATION_NO_SHOW_RESTORED' AND entity_id=? AND actor_id=?",Integer.class,id,actor));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
    }

    /** OC-20.02 under D-2026-12-03-01: N first nights per room type, per line, snapshotted at booking. */
    @Test
    void noShowFeeFollowsTheRoomTypeRuleBookedOnEachLineAndDefaultsToTheFirstNight() throws Exception {
        long[] fixture=stayFixture("No-show room-type policy",4);long branch=fixture[0],typeA=fixture[1];
        long typeB=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'No-show suite',2,200) RETURNING id",Long.class,branch);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'NS1')",branch,typeB);
        long adminUser=fixtureUser("no-show-policy-admin@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("no-show-policy-admin-login@example.test",adminUser);
        String staff=linkedBearer("no-show-policy-staff-login@example.test",fixtureUser("no-show-policy-staff@example.test","!",role("RECEPTIONIST"),branch));
        registerAndVerify("no-show-policy-guest@example.test");String guest=loginBearer("no-show-policy-guest@example.test");
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.customers c JOIN hotel.users u ON u.id=c.user_id WHERE u.email='no-show-policy-guest@example.test'",Long.class);
        String url="/api/v1/management/room-types/"+typeA+"/no-show-policy";
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        java.util.function.BiFunction<String,Integer,Long> book=(items,unused)->jdbc.queryForObject(
                "SELECT hotel.make_reservation(?,?,?,?,?::jsonb,?,false,'ONLINE',NULL)",Long.class,customer,branch,from,from.plusDays(3),items,UUID.randomUUID().toString());
        String onlyA="[{\"room_type_id\":"+typeA+",\"quantity\":1}]";

        // Configuration: Admin only, explicit 1..365 nights, unconfigured reads as the default first night.
        mvc.perform(get(url).header("Authorization",admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.feeNights").value(1)).andExpect(jsonPath("$.configured").value(false));
        mvc.perform(put(url).header("Authorization",staff).contentType("application/json").content("{\"feeNights\":2}")).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",guest).contentType("application/json").content("{\"feeNights\":2}")).andExpect(status().isForbidden());
        for(String invalid:List.of("{}","{\"feeNights\":0}","{\"feeNights\":366}"))
            mvc.perform(put(url).header("Authorization",admin).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/management/room-types/999999999/no-show-policy").header("Authorization",admin)).andExpect(status().isNotFound());
        long beforeDefault=book.apply(onlyA,0);
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json").content("{\"feeNights\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.feeNights").value(2)).andExpect(jsonPath("$.configured").value(true));
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json").content("{\"feeNights\":2}")).andExpect(status().isOk());
        long multi=book.apply("[{\"room_type_id\":"+typeA+",\"quantity\":2},{\"room_type_id\":"+typeB+",\"quantity\":1}]",0);
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json").content("{\"feeNights\":3}")).andExpect(status().isOk());
        long unpaid=book.apply(onlyA,0);
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_types' AND entity_id=? AND action='NO_SHOW_POLICY_CHANGED' AND actor_id=?",Integer.class,typeA,adminUser));
        // Snapshots: booked lines keep their rule; the no-show rule is independent of the UC10/11 cancellation policy.
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,beforeDefault));
        assertEquals(2,jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?",Integer.class,multi,typeA));
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?",Integer.class,multi,typeB));
        assertEquals(3,jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,unpaid));
        assertEquals(List.of(24,20),jdbc.queryForObject("SELECT ARRAY[free_before_hours,late_fee_percent::integer] FROM hotel.room_cancellation_policies WHERE room_type_id=?",
                (rs,row)->List.of((Object[])rs.getArray(1).getArray()).stream().map(o->((Number)o).intValue()).toList(),typeA));
        assertEquals(20,jdbc.queryForObject("SELECT cancellation_fee_percent::integer FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?",Integer.class,multi,typeA));
        mvc.perform(put("/api/v1/management/room-types/"+typeA+"/cancellation-policy").header("Authorization",admin).contentType("application/json")
                .content("{\"freeBeforeHours\":48,\"lateFeePercent\":50}")).andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.feeNights").value(3));

        // Due: confirmed, arrival yesterday, three booked nights; the second and third nights of type A cost more.
        for(long id:List.of(beforeDefault,multi,unpaid)){
            jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',check_in=current_date-1,check_out=current_date+2,hold_expires_at=NULL WHERE id=?",id);
            jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
            jdbc.update("UPDATE hotel.reservation_nights n SET nightly_price=CASE n.stay_date-(current_date-1) WHEN 1 THEN 150 WHEN 2 THEN 175 ELSE n.nightly_price END FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=? AND d.room_type_id=?",id,typeA);
        }
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,300,'CASH','PAID',?)",beforeDefault,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,1000,'MOCK_QR','PAID',?)",multi,UUID.randomUUID().toString());
        var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.NoShowService.class);
        var repository=applicationContext.getBean(com.Hotel.Module_DatPhong.repository.NoShowRepository.class);
        int processed=0;
        for(int run=0;run<2;run++)for(long id:repository.due())if(List.of(beforeDefault,multi,unpaid).contains(id)&&service.process(id))processed++;
        assertEquals(3,processed,"a second scan processes nothing again");
        for(long id:List.of(beforeDefault,multi,unpaid))assertFalse(service.process(id));

        java.util.function.Function<Long,List<Integer>> outcome=id->jdbc.queryForObject("SELECT ARRAY[fee::integer,retained::integer,refund_total::integer] FROM hotel.no_show_outcomes WHERE reservation_id=?",
                (rs,row)->List.of((Object[])rs.getArray(1).getArray()).stream().map(o->((Number)o).intValue()).toList(),id);
        // Default (no rule booked): first night 100 of the CASH 300; the 200 refund waits for the receptionist.
        assertEquals(List.of(100,100,200),outcome.apply(beforeDefault));
        assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM hotel.refunds WHERE reservation_id=?",String.class,beforeDefault));
        // Configured: type A 2 rooms x (100+150) under its booked rule 2, type B default first night 200; refund capped by the 1000 collected.
        assertEquals(List.of(700,700,300),outcome.apply(multi));
        assertEquals(300,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.refunds WHERE reservation_id=? AND status='DONE'",Integer.class,multi));
        // Unpaid: rule 3 booked after the change gives 100+150+175; the fee is recorded, nothing is collected or refunded.
        assertEquals(List.of(425,0,0),outcome.apply(unpaid));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,unpaid));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,unpaid));
        for(long id:List.of(beforeDefault,multi,unpaid)){
            assertEquals("NO_SHOW",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='RESERVATION_NO_SHOW'",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE event_key=?",Integer.class,"NO_SHOW:"+id));
        }
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,multi));
        assertEquals(2,jdbc.queryForObject("""
                SELECT count(*) FROM hotel.audit_logs a,jsonb_array_elements(a.after_data->'feeBasis') e
                WHERE a.entity_id=? AND a.action='RESERVATION_NO_SHOW'
                  AND ((e->>'roomTypeId')::bigint=? AND (e->>'ruleNights')::int=2 AND (e->>'chargedNights')::int=2
                    OR (e->>'roomTypeId')::bigint=? AND e->>'ruleNights' IS NULL AND (e->>'defaultFirstNight')::boolean)
                """,Integer.class,multi,typeA,typeB));
        assertTrue(jdbc.queryForObject("SELECT message FROM hotel.reservation_notice_requests WHERE event_key=?",String.class,"NO_SHOW:"+multi).contains("2 đêm đầu theo loại phòng"));

        // OC-20.03 restore keeps the configured fee and its refund history.
        String code=jdbc.queryForObject("SELECT code FROM hotel.reservations WHERE id=?",String.class,multi);
        mvc.perform(post("/api/v1/reception/reservations/"+code+"/no-show/restore").header("Authorization",staff).contentType("application/json")
                .content("{\"reason\":\"Guest arrived late\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertEquals(List.of(700,700,300),outcome.apply(multi));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,multi));
        assertFalse(repository.due().contains(multi),"a restored reservation is not scanned again");

        // Reset returns new bookings to the default; the booked snapshot of earlier lines is unchanged.
        mvc.perform(delete(url).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false)).andExpect(jsonPath("$.feeNights").value(1));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_types' AND entity_id=? AND action='NO_SHOW_POLICY_REMOVED'",Integer.class,typeA));
        assertEquals(3,jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,unpaid));
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,book.apply(onlyA,0)));
    }

    /** A same-type change keeps the rule booked on the line (even none); a newly added type takes the current rule. */
    @Test
    void reservationChangeKeepsTheBookedNoShowRuleForAnUnchangedRoomType() throws Exception {
        long[] fixture=stayFixture("No-show rule change",2);
        long other=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'No-show change other',2,100) RETURNING id",Long.class,fixture[0]);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'NC1')",fixture[0],other);
        registerAndVerify("no-show-rule-change@example.test");String guest=loginBearer("no-show-rule-change@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(8);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,id));
        jdbc.update("INSERT INTO hotel.room_no_show_policies(room_type_id,fee_nights) VALUES(?,2),(?,4)",fixture[1],other);
        change(guest,code,changeTarget(fixture[1],from,3));
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,id),
                "the unchanged room type keeps the default it was booked with");
        var both=new com.Hotel.Module_DatPhong.entity.ReservationChange.Target(from,from.plusDays(3),2,List.of(
                new com.Hotel.Module_DatPhong.entity.ReservationChange.Item(fixture[1],1),new com.Hotel.Module_DatPhong.entity.ReservationChange.Item(other,1)));
        change(guest,code,both);
        assertNull(jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?",Integer.class,id,fixture[1]));
        assertEquals(4,jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?",Integer.class,id,other));
    }

    /**
     * P1: a UC09 change already refunded part of the payment. The no-show fee is recorded in full, only the money still
     * held is retained, refund_total stays cumulative and the reservation leaves CONFIRMED and releases its rooms.
     */
    @Test
    void noShowAfterAChangeRefundRetainsOnlyTheMoneyStillHeldAndKeepsTheEarlierRefund() throws Exception {
        registerAndVerify("no-show-after-change@example.test");String guest=loginBearer("no-show-after-change@example.test");
        var service=applicationContext.getBean(com.Hotel.Module_DatPhong.service.NoShowService.class);
        var repository=applicationContext.getBean(com.Hotel.Module_DatPhong.repository.NoShowRepository.class);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        java.util.function.Function<Long,List<Integer>> outcome=id->jdbc.queryForObject("SELECT ARRAY[fee::integer,retained::integer,refund_total::integer] FROM hotel.no_show_outcomes WHERE reservation_id=?",
                (rs,row)->List.of((Object[])rs.getArray(1).getArray()).stream().map(o->((Number)o).intValue()).toList(),id);
        // method, booked rule (null = default first night), expected [fee, retained, refundTotal], expected extra no-show refund
        record Case(String method,Integer rule,List<Integer> expected,int extraRefund){}
        for(var c:List.of(new Case("QR",2,List.of(400,300,300),0),new Case("CASH",2,List.of(400,300,300),0),new Case("QR",null,List.of(200,200,400),100))){
            long[] fixture=stayFixture("No-show after change "+c.method()+" "+c.rule(),1);long type=fixture[1];
            String staff=linkedBearer("nsac-staff-"+c.method()+c.rule()+"@example.test",fixtureUser("nsac-user-"+c.method()+c.rule()+"@example.test","!",role("RECEPTIONIST"),fixture[0]));
            if(c.rule()!=null)jdbc.update("INSERT INTO hotel.room_no_show_policies(room_type_id,fee_nights) VALUES(?,?)",type,c.rule());
            String code=guestHold(guest,type,from,from.plusDays(6)),payments="/api/reservations/"+code+"/payments";
            var selected=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json")
                    .content("{\"method\":\""+c.method()+"\",\"plan\":\"FULL\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            String intent=selected.path("intent").path("id").asText();long id=selected.path("reservationId").asLong();
            if("QR".equals(c.method()))mvc.perform(post(payments+"/"+intent+"/confirm-qr").header("Authorization",guest)).andExpect(status().isOk());
            else mvc.perform(post(payments+"/"+intent+"/collect-cash").header("Authorization",staff).contentType("application/json").content("{\"cashReceived\":true}")).andExpect(status().isOk());
            assertEquals(600,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.payments WHERE reservation_id=? AND status='PAID'",Integer.class,id));
            // UC09: six nights become three; 300 is refunded (QR at once, CASH waits for the receptionist).
            var changed=change(guest,code,changeTarget(type,from,3));
            long changeRefund=changed.path("refunds").get(0).path("id").asLong();
            assertEquals(300,changed.path("refunds").get(0).path("amount").asInt());
            assertEquals("QR".equals(c.method())?"DONE":"PENDING",changed.path("refunds").get(0).path("status").asText());
            if(c.rule()!=null)assertEquals(c.rule(),jdbc.queryForObject("SELECT no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,id));
            // Due since yesterday; the first two booked nights carry a 200 price snapshot (the fee basis exceeds the money still held).
            jdbc.update("UPDATE hotel.reservations SET check_in=current_date-1,check_out=current_date+2,hold_expires_at=NULL WHERE id=?",id);
            jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
            jdbc.update("UPDATE hotel.reservation_nights n SET nightly_price=200 FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=? AND n.stay_date<=current_date",id);
            assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,type));
            assertTrue(repository.due().contains(id));
            assertTrue(service.process(id));assertFalse(service.process(id),"a repeated run does nothing");
            assertFalse(repository.due().contains(id));
            assertEquals("NO_SHOW",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,type),"rooms are released");
            assertEquals(c.expected(),outcome.apply(id));
            assertEquals(1+(c.extraRefund()>0?1:0),jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
            assertEquals(c.extraRefund(),jdbc.queryForObject("SELECT coalesce(sum(f.amount),0)::integer FROM hotel.no_show_refunds l JOIN hotel.refunds f ON f.id=l.refund_id WHERE l.reservation_id=?",Integer.class,id));
            assertEquals("QR".equals(c.method())?"DONE":"PENDING",jdbc.queryForObject("SELECT status FROM hotel.refunds WHERE id=?",String.class,changeRefund),"the change refund is kept as recorded");
            assertEquals(List.of(600,300),jdbc.queryForObject("SELECT ARRAY[(after_data->>'paid')::numeric::integer,(after_data->>'priorRefunds')::numeric::integer] FROM hotel.audit_logs WHERE entity_id=? AND action='RESERVATION_NO_SHOW'",
                    (rs,row)->List.of((Object[])rs.getArray(1).getArray()).stream().map(o->((Number)o).intValue()).toList(),id));
            assertTrue(jdbc.queryForObject("SELECT message FROM hotel.reservation_notice_requests WHERE event_key=?",String.class,"NO_SHOW:"+id).contains("(gồm 300"));
            if("CASH".equals(c.method())){
                // The pending change refund is still payable under the no-show obligation and is confirmed only once.
                for(int i=0;i<2;i++)mvc.perform(post("/api/reservations/"+id+"/refunds/"+changeRefund+"/confirm-cash").header("Authorization",staff)
                        .contentType("application/json").content("{\"cashReturned\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
                assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='CHANGE_CASH_REFUND'",Integer.class,id));
                assertEquals(300,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.refunds WHERE reservation_id=? AND status='DONE'",Integer.class,id));
                assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update(
                        "INSERT INTO hotel.refunds(reservation_id,payment_id,amount,status,idempotency_key) SELECT ?,payment_id,1,'PENDING',? FROM hotel.refunds WHERE id=?",
                        id,UUID.randomUUID().toString(),changeRefund),"refund_total still caps every refund of the reservation");
            }
            // OC-20.03: restoring keeps the fee, the retained money and every refund.
            mvc.perform(post("/api/v1/reception/reservations/"+code+"/no-show/restore").header("Authorization",staff).contentType("application/json")
                    .content("{\"reason\":\"Guest arrived after the change\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
            assertEquals(c.expected(),outcome.apply(id));
            assertEquals(1+(c.extraRefund()>0?1:0),jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
            assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,current_date)",Integer.class,type));
            assertFalse(service.process(id));
        }

        // Genuinely inconsistent money (refunds above what is still collected) is still refused without writes.
        long[] fixture=stayFixture("No-show inconsistent refunds",1);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED',check_in=current_date-1,check_out=current_date+1,hold_expires_at=NULL WHERE id=?",id);
        jdbc.update("UPDATE hotel.reservation_nights n SET stay_date=n.stay_date-(?::date-(current_date-1)) FROM hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",from,id);
        long payment=jdbc.queryForObject("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'CASH','PAID',?) RETURNING id",Long.class,id,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO hotel.refunds(reservation_id,payment_id,amount,status,idempotency_key) VALUES(?,?,150,'DONE',?)",id,payment,UUID.randomUUID().toString());
        jdbc.update("UPDATE hotel.payments SET status='REFUNDED' WHERE id=?",payment);
        var error=assertThrows(com.Hotel.Module_DatPhong.entity.BookingReadException.class,()->service.process(id));
        assertEquals("NO_SHOW_REFUND_CONFLICT",error.code());
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.no_show_outcomes WHERE reservation_id=?",Integer.class,id));
    }

    @Test
    void lateArrivalExtensionChecksBranchStateVersionAndReplaysWithoutAnotherAudit() throws Exception {
        long[] fixture=stayFixture("Late arrival",1),otherFixture=stayFixture("Other late arrival branch",1);
        registerAndVerify("late-arrival@example.test");String guest=loginBearer("late-arrival@example.test");
        String staff=linkedBearer("late-staff-login@example.test",fixtureUser("late-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        String wrong=linkedBearer("late-other-login@example.test",fixtureUser("late-other@example.test","!",role("RECEPTIONIST"),otherFixture[0]));
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        var deadline=from.plusDays(1).atTime(1,0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        String url="/api/reservations/"+id+"/arrival-deadline",body=json.writeValueAsString(Map.of("deadline",deadline.toString(),"expectedVersion",0,"reason","Guest called about late arrival"));
        var initial=mvc.perform(get(url).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
                .andReturn().getResponse().getContentAsString();
        assertEquals(from.atTime(23,59).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(),Instant.parse(json.readTree(initial).path("deadline").asText()));
        mvc.perform(get(url).header("Authorization",wrong)).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",wrong).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",staff).contentType("application/json").content(body)).andExpect(status().isConflict());
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        for(int i=0;i<2;i++)mvc.perform(put(url).header("Authorization",staff).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertEquals(deadline,jdbc.queryForObject("SELECT arrival_deadline FROM hotel.reservations WHERE id=?",java.sql.Timestamp.class,id).toInstant());
        mvc.perform(get(url).header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='ARRIVAL_DEADLINE_EXTENDED'",Integer.class,id));
        String stale=json.writeValueAsString(Map.of("deadline",deadline.plusSeconds(3600).toString(),"expectedVersion",0));
        mvc.perform(put(url).header("Authorization",staff).contentType("application/json").content(stale)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_RESERVATION_VERSION"));
    }

    @Test
    void concurrentBookingConfirmationConsumesLastPromotionUseOnlyOnce() throws Exception {
        long[] fixture=stayFixture("Last promotion use",2);
        registerAndVerify("placement-race-a@example.test");registerAndVerify("placement-race-b@example.test");
        String[] guests={loginBearer("placement-race-a@example.test"),loginBearer("placement-race-b@example.test")};
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String promo="RACE-"+UUID.randomUUID().toString().substring(0,20);
        jdbc.update("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at,max_uses) VALUES(?,'Last use','FIXED',10,now()-interval '1 day',now()+interval '1 day',1)",promo);
        var request=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Request(
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(1),1,List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1))),
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Guest("Guest","race@example.test","0901234567"),"",promo,com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.FULL);
        var bodies=new String[2];
        for(int i=0;i<2;i++){
            var quote=json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",guests[i]).contentType("application/json").content(json.writeValueAsString(request)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            bodies[i]=json.writeValueAsString(Map.of("request",request,"quoteToken",quote.path("quoteToken").asText()));
        }
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<2;i++){final int index=i;futures.add(pool.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post("/api/v1/bookings/confirm")
                    .header("Authorization",guests[index]).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(bodies[index])).andReturn().getResponse().getStatus();}));}
            start.countDown();var statuses=new java.util.ArrayList<Integer>();for(var future:futures)statuses.add(future.get(20,TimeUnit.SECONDS));statuses.sort(Integer::compareTo);
            assertEquals(List.of(201,409),statuses);
        }finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,fixture[0]));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages u JOIN hotel.promotions p ON p.id=u.promotion_id WHERE p.code=? AND u.reversed_at IS NULL",Integer.class,promo));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
    }

    @Test
    void bookingContactFailureRollsBackReservationInventoryPromotionAndNotification() throws Exception {
        long[] fixture=stayFixture("Placement rollback",1);
        registerAndVerify("placement-rollback@example.test");String guest=loginBearer("placement-rollback@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String promo="ROLL-"+UUID.randomUUID().toString().substring(0,20);
        jdbc.update("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at) VALUES(?,'Rollback','FIXED',10,now()-interval '1 day',now()+interval '1 day')",promo);
        var request=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Request(
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(1),1,List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1))),
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Guest("Rollback","rollback-occupant@example.test","0901234567"),"",promo,com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.PAY_AT_HOTEL);
        var quote=json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String body=json.writeValueAsString(Map.of("request",request,"quoteToken",quote.path("quoteToken").asText())),key=UUID.randomUUID().toString();
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        jdbc.execute("CREATE FUNCTION hotel.reject_contact_fixture() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.email='rollback-occupant@example.test' THEN RAISE EXCEPTION 'injected contact failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_contact_fixture BEFORE INSERT ON hotel.reservation_guest_contacts FOR EACH ROW EXECUTE FUNCTION hotel.reject_contact_fixture()");
        try{mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isInternalServerError());}
        finally{jdbc.execute("DROP TRIGGER reject_contact_fixture ON hotel.reservation_guest_contacts");jdbc.execute("DROP FUNCTION hotel.reject_contact_fixture()");}
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,fixture[0]));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages u JOIN hotel.promotions p ON p.id=u.promotion_id WHERE p.code=?",Integer.class,promo));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE request_id=?::uuid",Integer.class,key));
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
        mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isCreated());
    }

    @Test
    void advanceBookingValidatesGuestAndRechecksPriceWithoutRecordingPayment() throws Exception {
        long[] fixture=stayFixture("Advance placement",3);
        registerAndVerify("placement-advance@example.test");String guest=loginBearer("placement-advance@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        var draft=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(2),2,
                List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1)));
        var contact=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Guest("Occupant","stay@example.test","0901234567");
        var bad=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Request(draft,null,"",null,com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.FULL);
        mvc.perform(post("/api/v1/bookings/preview").header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(bad)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors['guest.fullName']").exists());
        for(var mode:List.of(com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.FULL,com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.DEPOSIT)) {
            var request=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Request(draft,contact,"",null,mode);
            var quote=json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(request)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertEquals(mode==com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.DEPOSIT?60:200,quote.path("plannedAmount").asInt());
            String body=json.writeValueAsString(Map.of("request",request,"quoteToken",quote.path("quoteToken").asText()));
            jdbc.update("UPDATE hotel.room_types SET base_price=150 WHERE id=?",fixture[1]);
            mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BOOKING_QUOTE_CHANGED"));
            jdbc.update("UPDATE hotel.room_types SET base_price=100 WHERE id=?",fixture[1]);
            var receipt=json.readTree(mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_PAYMENT")).andReturn().getResponse().getContentAsString());
            long id=receipt.path("reservationId").asLong();
            assertTrue(jdbc.queryForObject("SELECT hold_expires_at BETWEEN clock_timestamp()+interval '14 minutes' AND clock_timestamp()+interval '16 minutes' FROM hotel.reservations WHERE id=?",Boolean.class,id));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
            mvc.perform(get("/api/v1/bookings/mine/"+receipt.path("code").asText()).header("Authorization",guest)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.guest.fullName").value("Occupant")).andExpect(jsonPath("$.guest.email").value("stay@example.test"));
        }
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,fixture[0]));
    }

    @Test
    void bookingConfirmationSnapshotsContactDiscountAndReplaysWithoutConsumingAnotherUse() throws Exception {
        long[] fixture=stayFixture("Full booking confirmation",2);
        registerAndVerify("placement@example.test");String guest=loginBearer("placement@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String promo="PLACE-"+UUID.randomUUID().toString().substring(0,20);
        jdbc.update("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at,max_uses) VALUES(?,'Placement','FIXED',50,now()-interval '1 day',now()+interval '1 day',1)",promo);
        var request=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Request(
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(2),2,
                        List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1))),
                new com.Hotel.Module_DatPhong.entity.BookingPlacement.Guest("Actual occupant","occupant@example.test","0901234567"),"Quiet room",promo,
                com.Hotel.Module_DatPhong.entity.BookingPlacement.PaymentMode.PAY_AT_HOTEL);
        var quote=json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(150)).andReturn().getResponse().getContentAsString());
        String body=json.writeValueAsString(Map.of("request",request,"quoteToken",quote.path("quoteToken").asText())),key=UUID.randomUUID().toString();
        long id=0;
        for(int i=0;i<2;i++){
            var receipt=json.readTree(mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",key)
                    .contentType("application/json").content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andReturn().getResponse().getContentAsString());id=receipt.path("reservationId").asLong();
        }
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,id));
        assertEquals("Actual occupant",jdbc.queryForObject("SELECT full_name FROM hotel.reservation_guest_contacts WHERE reservation_id=?",String.class,id));
        assertEquals(50,jdbc.queryForObject("SELECT original_discount_amount::integer FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,id));
        mvc.perform(post("/api/v1/bookings/confirm").header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString())
                .contentType("application/json").content(body)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROMOTION_LIMIT_REACHED"));
    }

    @Test
    void promotionPreviewChecksScopeAndLimitsWithoutConsumingUsageOrCreatingBooking() throws Exception {
        long[] fixture=stayFixture("Promotion preview",2);
        registerAndVerify("promo-preview@example.test");String guest=loginBearer("promo-preview@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code="PREVIEW-"+UUID.randomUUID().toString().substring(0,20);
        long promo=jdbc.queryForObject("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at,min_nights) VALUES(?,'Preview','PERCENT',25,now()-interval '1 day',now()+interval '1 day',2) RETURNING id",Long.class,code);
        var draft=new com.Hotel.Module_DatPhong.entity.BookingPlacement.Draft(fixture[0],from,from.plusDays(2),2,
                List.of(new com.Hotel.Module_DatPhong.entity.BookingPlacement.Item(fixture[1],1)));
        String body=json.writeValueAsString(Map.of("draft",draft,"promotionCode",code));
        long reservations=jdbc.queryForObject("SELECT count(*) FROM hotel.reservations",Long.class);
        long usages=jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages",Long.class);
        for(int i=0;i<2;i++)mvc.perform(post("/api/v1/bookings/promotion-preview").header("Authorization",guest).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value(200)).andExpect(jsonPath("$.promotion.discount").value(50))
                .andExpect(jsonPath("$.promotion.total").value(150));
        long excluded=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'Excluded',2,100) RETURNING id",Long.class,fixture[0]);
        jdbc.update("INSERT INTO hotel.promotion_room_types(promotion_id,room_type_id) VALUES(?,?)",promo,excluded);
        mvc.perform(post("/api/v1/bookings/promotion-preview").header("Authorization",guest).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.promotion.code").value("PROMOTION_ROOM_TYPE"))
                .andExpect(jsonPath("$.promotion.total").value(200));
        jdbc.update("DELETE FROM hotel.promotion_room_types WHERE promotion_id=?",promo);
        jdbc.update("UPDATE hotel.promotions SET ends_at=now()-interval '1 second' WHERE id=?",promo);
        mvc.perform(post("/api/v1/bookings/promotion-preview").header("Authorization",guest).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.promotion.code").value("PROMOTION_EXPIRED"));
        assertEquals(reservations,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations",Long.class));
        assertEquals(usages,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages",Long.class));
    }

    @Test
    void promotionAudienceBoundariesAndZeroTotalFullOrDepositConfirmationAreConsistent() throws Exception {
        long[] fixture=stayFixture("Promotion audience and zero total",2);
        String email="promo-audience@example.test";registerAndVerify(email);String owner=loginBearer(email);
        UUID account=accounts.findByEmail(email).orElseThrow().getId();
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.account_user_links l JOIN hotel.customers c ON c.user_id=l.user_id WHERE l.account_id=?",Long.class,account);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(8);
        var draft=new BookingPlacement.Draft(fixture[0],from,from.plusDays(1),1,List.of(new BookingPlacement.Item(fixture[1],1)));
        Map<String,String> codes=new java.util.LinkedHashMap<>();
        for(String scope:List.of("ALL_CUSTOMERS","FIRST_TIME_CUSTOMERS","RETURNING_CUSTOMERS","FREQUENT_CUSTOMERS","VIP")){
            String code="AUD-"+scope.substring(0,Math.min(scope.length(),14))+"-"+UUID.randomUUID().toString().substring(0,8);
            codes.put(scope,code);
            jdbc.update("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at,customer_scope) VALUES(?,?,'PERCENT',100,clock_timestamp()-interval '1 day',clock_timestamp()+interval '2 days',?)",
                    code,scope,scope);
        }
        java.util.function.Function<String,com.fasterxml.jackson.databind.JsonNode> preview=scope->{
            try{
                var request=new BookingPlacement.Request(draft,new BookingPlacement.Guest("Audience Guest",email,"0901234567"),"",codes.get(scope),BookingPlacement.PaymentMode.FULL);
                return json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",owner).contentType("application/json")
                        .content(json.writeValueAsString(request))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("promotion");
            }catch(Exception ex){throw new RuntimeException(ex);}
        };
        assertTrue(preview.apply("ALL_CUSTOMERS").path("valid").asBoolean());
        assertTrue(preview.apply("FIRST_TIME_CUSTOMERS").path("valid").asBoolean());
        assertEquals("PROMOTION_CUSTOMER_SCOPE",preview.apply("RETURNING_CUSTOMERS").path("code").asText());
        assertEquals("PROMOTION_CUSTOMER_SCOPE",preview.apply("FREQUENT_CUSTOMERS").path("code").asText());
        assertEquals("PROMOTION_CUSTOMER_SCOPE",preview.apply("VIP").path("code").asText());
        for(int i=0;i<1;i++)jdbc.update("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,quoted_total) VALUES(?,?,?,current_date-3,current_date-2,'CHECKED_OUT',100)",
                "AUDIENCE-STAY-"+UUID.randomUUID().toString().substring(0,12),fixture[0],customer);
        assertTrue(preview.apply("RETURNING_CUSTOMERS").path("valid").asBoolean(),"one completed stay is returning");
        assertFalse(preview.apply("FREQUENT_CUSTOMERS").path("valid").asBoolean(),"one completed stay is not frequent");
        for(int i=0;i<1;i++)jdbc.update("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,quoted_total) VALUES(?,?,?,current_date-5,current_date-4,'CHECKED_OUT',100)",
                "AUDIENCE-STAY-"+UUID.randomUUID().toString().substring(0,12),fixture[0],customer);
        assertTrue(preview.apply("RETURNING_CUSTOMERS").path("valid").asBoolean(),"two completed stays remain returning");
        assertFalse(preview.apply("FREQUENT_CUSTOMERS").path("valid").asBoolean(),"two completed stays are below the frequent threshold");
        jdbc.update("INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status,quoted_total) VALUES(?,?,?,current_date-7,current_date-6,'CHECKED_OUT',100)",
                "AUDIENCE-STAY-"+UUID.randomUUID().toString().substring(0,12),fixture[0],customer);
        assertEquals("PROMOTION_CUSTOMER_SCOPE",preview.apply("FIRST_TIME_CUSTOMERS").path("code").asText());
        assertEquals("PROMOTION_CUSTOMER_SCOPE",preview.apply("RETURNING_CUSTOMERS").path("code").asText());
        assertTrue(preview.apply("FREQUENT_CUSTOMERS").path("valid").asBoolean(),"three completed stays are frequent");
        jdbc.update("UPDATE hotel.customers SET vip=true WHERE id=?",customer);
        assertTrue(preview.apply("VIP").path("valid").asBoolean());

        for(var mode:List.of(BookingPlacement.PaymentMode.FULL,BookingPlacement.PaymentMode.DEPOSIT)){
            var request=new BookingPlacement.Request(draft,new BookingPlacement.Guest("Zero Total Guest",email,"0901234567"),"",codes.get("ALL_CUSTOMERS"),mode);
            var quote=json.readTree(mvc.perform(post("/api/v1/bookings/preview").header("Authorization",owner).contentType("application/json")
                    .content(json.writeValueAsString(request))).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.plannedAmount").value(0)).andReturn().getResponse().getContentAsString());
            UUID key=UUID.randomUUID();String url="/api/v1/bookings/confirm";
            String confirmation=json.writeValueAsString(Map.of("request",request,"quoteToken",quote.path("quoteToken").asText()));
            String first=mvc.perform(post(url).header("Authorization",owner).header("Idempotency-Key",key.toString()).contentType("application/json").content(confirmation))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CONFIRMED")).andReturn().getResponse().getContentAsString();
            var receipt=json.readTree(first);long reservation=receipt.path("reservationId").asLong();
            assertTrue(receipt.path("holdExpiresAt").isNull(),"zero-total confirmation has no temporary payment hold");
            assertEquals(mode.name(),jdbc.queryForObject("SELECT booking_payment_mode FROM hotel.reservations WHERE id=?",String.class,reservation));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,reservation));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=? AND status IN ('PENDING','UNPAID')",Integer.class,reservation));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages WHERE reservation_id=?",Integer.class,reservation));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_confirmation_requests WHERE reservation_id=?",Integer.class,reservation));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE reservation_id=? AND request_kind='CONFIRM'",Integer.class,reservation));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='reservations' AND entity_id=? AND action='CUSTOMER_BOOKING_CONFIRMED'",Integer.class,reservation));
            String replay=mvc.perform(post(url).header("Authorization",owner).header("Idempotency-Key",key.toString()).contentType("application/json").content(confirmation))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            assertEquals(first,replay,"same confirmation key returns the frozen receipt");
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=?",Integer.class,reservation),
                    "replay does not create a payment for a zero-total reservation");
        }
    }

    private com.Hotel.Module_DatPhong.entity.ReservationChange.Target changeTarget(long type,LocalDate from,int nights) {
        return new com.Hotel.Module_DatPhong.entity.ReservationChange.Target(from,from.plusDays(nights),1,
                List.of(new com.Hotel.Module_DatPhong.entity.ReservationChange.Item(type,1)));
    }
    private com.fasterxml.jackson.databind.JsonNode changeQuote(String bearer,String code,com.Hotel.Module_DatPhong.entity.ReservationChange.Target target) throws Exception {
        return json.readTree(mvc.perform(post("/api/v1/bookings/mine/"+code+"/change-preview").header("Authorization",bearer)
                .contentType("application/json").content(json.writeValueAsString(target))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private String changeBody(com.fasterxml.jackson.databind.JsonNode quote) throws Exception {
        return json.writeValueAsString(Map.of("target",quote.path("target"),"expectedVersion",quote.path("version").asLong(),"quoteToken",quote.path("quoteToken").asText()));
    }
    private com.fasterxml.jackson.databind.JsonNode change(String bearer,String code,com.Hotel.Module_DatPhong.entity.ReservationChange.Target target) throws Exception {
        String body=changeBody(changeQuote(bearer,code,target));
        return json.readTree(mvc.perform(post("/api/v1/bookings/mine/"+code+"/change").header("Authorization",bearer)
                .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void unpaidChangeReplacesNightsRefreshesHoldAndReplaysTheInitialHoldPayload() throws Exception {
        long[] fixture=stayFixture("Unpaid change",1);
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=48,late_fee_percent=50 WHERE room_type_id=?",fixture[1]);
        registerAndVerify("change-unpaid@example.test");registerAndVerify("change-unpaid-other@example.test");
        String guest=loginBearer("change-unpaid@example.test"),other=loginBearer("change-unpaid-other@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String initial="{\"maLoaiPhong\":\"hotel:%d\",\"soLuongPhong\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\",\"soKhach\":1}".formatted(fixture[1],from,from.plusDays(2));
        String holdKey=UUID.randomUUID().toString();
        String code=mvc.perform(post("/api/v1/bookings/hold").header("Authorization",guest).header("Idempotency-Key",holdKey).contentType("application/json").content(initial))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.room_cancellation_policies SET late_fee_percent=25 WHERE room_type_id=?",fixture[1]);
        var selection=json.readTree(mvc.perform(post("/api/reservations/"+code+"/payments").header("Authorization",guest)
                .contentType("application/json").content("{\"method\":\"QR\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=clock_timestamp()+interval '1 minute' WHERE id=?",id);
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        var target=changeTarget(fixture[1],from.plusDays(1),3);
        var quote=changeQuote(guest,code,target);
        assertEquals(300,quote.path("total").asInt());
        assertEquals(50,quote.path("rooms").get(0).path("cancellationPolicy").path("lateFeePercent").asInt());
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        mvc.perform(post("/api/v1/bookings/mine/"+code+"/change-preview").header("Authorization",other).contentType("application/json").content(json.writeValueAsString(target)))
                .andExpect(status().isNotFound());
        String key=UUID.randomUUID().toString(),body=changeBody(quote),url="/api/v1/bookings/mine/"+code+"/change";
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING_PAYMENT")).andExpect(jsonPath("$.quote.total").value(300));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isOk());
        assertTrue(jdbc.queryForObject("SELECT hold_expires_at BETWEEN clock_timestamp()+interval '14 minutes' AND clock_timestamp()+interval '16 minutes' FROM hotel.reservations WHERE id=?",Boolean.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from.plusDays(2)));
        assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE d.reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes WHERE reservation_id=?",Integer.class,id));
        assertEquals(50,jdbc.queryForObject("SELECT cancellation_fee_percent::integer FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,id));
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT state FROM hotel.payment_intents WHERE id=?::uuid",String.class,selection.path("intent").path("id").asText()));
        assertEquals("FAILED",jdbc.queryForObject("SELECT status::text FROM hotel.payments WHERE id=?",String.class,selection.path("intent").path("paymentId").asLong()));
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization",guest).header("Idempotency-Key",holdKey).contentType("application/json").content(initial))
                .andExpect(status().isCreated()).andExpect(content().string(code));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("UPDATE hotel.reservation_changes SET after_data='{}' WHERE reservation_id=?",id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
    }

    @Test
    void changeInvalidatesUncollectedCashAndRejectsInvalidTargets() throws Exception {
        long[] fixture=stayFixture("Uncollected cash change",1);
        registerAndVerify("change-uncollected@example.test");String guest=loginBearer("change-uncollected@example.test");
        String staff=linkedBearer("change-uncollected-staff-login@example.test",fixtureUser("change-uncollected-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2)),payments="/api/reservations/"+code+"/payments";
        var selection=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json").content("{\"method\":\"CASH\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String preview="/api/v1/bookings/mine/"+code+"/change-preview";
        for(String invalid:List.of("{\"checkIn\":\""+from+"\",\"checkOut\":\""+from+"\",\"guestCount\":1,\"items\":[]}",
                json.writeValueAsString(changeTarget(Long.MAX_VALUE,from,1)),json.writeValueAsString(changeTarget(fixture[1],from,91))))
            mvc.perform(post(preview).header("Authorization",guest).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
        var result=change(guest,code,changeTarget(fixture[1],from,1));
        assertEquals(0,result.path("quote").path("refundNew").asInt());assertEquals(0,result.path("refunds").size());
        mvc.perform(post(payments+"/"+selection.path("intent").path("id").asText()+"/collect-cash").header("Authorization",staff)
                .contentType("application/json").content("{\"cashReceived\":true}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CASH_OBLIGATION_REQUIRED"));
        assertEquals("FAILED",jdbc.queryForObject("SELECT status::text FROM hotel.payments WHERE id=?",String.class,selection.path("intent").path("paymentId").asLong()));
    }

    @Test
    void paidChangeRefundsQrThenCollectsOnlyTheSupplementAfterASecondIncrease() throws Exception {
        long[] fixture=stayFixture("Paid QR change",1);
        registerAndVerify("change-qr@example.test");String guest=loginBearer("change-qr@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        String payments="/api/reservations/"+code+"/payments";
        var selected=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json").content("{\"method\":\"QR\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(post(payments+"/"+selected.path("intent").path("id").asText()+"/confirm-qr").header("Authorization",guest)).andExpect(status().isOk());
        var lower=change(guest,code,changeTarget(fixture[1],from,1));
        assertEquals(100,lower.path("quote").path("refundNew").asInt());assertEquals("DONE",lower.path("refunds").get(0).path("status").asText());
        var higher=change(guest,code,changeTarget(fixture[1],from,2));
        assertEquals(100,higher.path("quote").path("balanceDue").asInt());
        var supplement=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json").content("{\"method\":\"QR\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.intent.amount").value(100)).andReturn().getResponse().getContentAsString());
        String confirm=payments+"/"+supplement.path("intent").path("id").asText()+"/confirm-qr";
        for(int i=0;i<2;i++)mvc.perform(post(confirm).header("Authorization",guest)).andExpect(status().isOk()).andExpect(jsonPath("$.remainingAmount").value(0));
        long id=supplement.path("reservationId").asLong();
        assertEquals(300,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.payments WHERE reservation_id=? AND status='PAID'",Integer.class,id));
        assertEquals(100,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.refunds WHERE reservation_id=? AND status='DONE'",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes WHERE reservation_id=?",Integer.class,id));
        assertEquals("CONFIRMED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
    }

    @Test
    void changeKeepsCashRefundPendingAndReservesItWhenCollectingANewBalance() throws Exception {
        long[] fixture=stayFixture("Paid cash change",1);
        registerAndVerify("change-cash@example.test");String guest=loginBearer("change-cash@example.test");
        String staff=linkedBearer("change-cash-staff-login@example.test",fixtureUser("change-cash-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2)),payments="/api/reservations/"+code+"/payments";
        var first=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json").content("{\"method\":\"CASH\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(post(payments+"/"+first.path("intent").path("id").asText()+"/collect-cash").header("Authorization",staff).contentType("application/json").content("{\"cashReceived\":true}"))
                .andExpect(status().isOk());
        var lower=change(guest,code,changeTarget(fixture[1],from,1));
        long refund=lower.path("refunds").get(0).path("id").asLong(),id=first.path("reservationId").asLong();
        assertEquals("PENDING",lower.path("refunds").get(0).path("status").asText());
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",staff)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        var higher=change(guest,code,changeTarget(fixture[1],from,2));assertEquals(100,higher.path("quote").path("balanceDue").asInt());
        var next=json.readTree(mvc.perform(post(payments).header("Authorization",guest).contentType("application/json").content("{\"method\":\"CASH\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.intent.amount").value(100)).andReturn().getResponse().getContentAsString());
        mvc.perform(post(payments+"/"+next.path("intent").path("id").asText()+"/collect-cash").header("Authorization",staff).contentType("application/json").content("{\"cashReceived\":true}"))
                .andExpect(status().isOk());
        for(int i=0;i<2;i++)mvc.perform(post("/api/reservations/"+id+"/refunds/"+refund+"/confirm-cash").header("Authorization",staff)
                .contentType("application/json").content("{\"cashReturned\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
        assertEquals(300,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.payments WHERE reservation_id=? AND status='PAID'",Integer.class,id));
        assertEquals(100,jdbc.queryForObject("SELECT sum(amount)::integer FROM hotel.refunds WHERE reservation_id=? AND status='DONE'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='CHANGE_CASH_REFUND'",Integer.class,id));
    }

    @Test
    void changeKeepsOriginalDiscountAcrossTheCapAndSupportsSeveralRoomTypes() throws Exception {
        long[] fixture=stayFixture("Change promo",1);
        registerAndVerify("change-promo@example.test");String guest=loginBearer("change-promo@example.test");
        long customer=jdbc.queryForObject("SELECT c.id FROM hotel.customers c JOIN hotel.users u ON u.id=c.user_id WHERE u.email='change-promo@example.test'",Long.class);
        long small=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'Small',2,20) RETURNING id",Long.class,fixture[0]);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'S1'),(?,?,'S2')",fixture[0],small,fixture[0],small);
        String promo="CHANGE-"+UUID.randomUUID().toString().substring(0,20),code=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at,max_uses) VALUES(?,'Booked discount','FIXED',100,now()-interval '1 day',now()+interval '1 day',1)",promo);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        long id=jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?,false,'ONLINE',?)",
                Long.class,customer,fixture[0],from,from.plusDays(2),fixture[1],code,promo);
        jdbc.update("UPDATE hotel.promotions SET active=false WHERE code=?",promo);
        var lower=change(guest,code,changeTarget(small,from,1));
        assertEquals(20,lower.path("quote").path("discount").asInt());assertEquals(0,lower.path("quote").path("total").asInt());
        assertEquals("CONFIRMED",lower.path("status").asText());
        var multi=new com.Hotel.Module_DatPhong.entity.ReservationChange.Target(from,from.plusDays(1),5,List.of(
                new com.Hotel.Module_DatPhong.entity.ReservationChange.Item(fixture[1],1),new com.Hotel.Module_DatPhong.entity.ReservationChange.Item(small,2)));
        var higher=change(guest,code,multi);
        assertEquals(140,higher.path("quote").path("subtotal").asInt());assertEquals(100,higher.path("quote").path("discount").asInt());
        assertEquals(40,higher.path("quote").path("total").asInt());
        assertEquals(100,jdbc.queryForObject("SELECT original_discount_amount::integer FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_details WHERE reservation_id=?",Integer.class,id));
        assertEquals(5,jdbc.queryForObject("SELECT guest_count FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages WHERE reservation_id=? AND reversed_at IS NULL",Integer.class,id));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("UPDATE hotel.reservations SET original_discount_amount=20 WHERE id=?",id));
    }

    @Test
    void changeRejectsExpiredHoldsStalePricesAndDisabledMockWithoutMutations() throws Exception {
        long[] fixture=stayFixture("Change rejection",2);
        registerAndVerify("change-reject@example.test");String guest=loginBearer("change-reject@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        var target=changeTarget(fixture[1],from,1);
        var quote=changeQuote(guest,code,target);long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        jdbc.update("UPDATE hotel.room_types SET base_price=150 WHERE id=?",fixture[1]);
        String url="/api/v1/bookings/mine/"+code+"/change";
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(changeBody(quote)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHANGE_QUOTE_CHANGED"));
        jdbc.update("UPDATE hotel.room_types SET base_price=100 WHERE id=?",fixture[1]);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        quote=changeQuote(guest,code,target);
        var mock=applicationContext.getBean(com.Hotel.config.MockPaymentPolicy.class);
        try {ReflectionTestUtils.setField(mock,"enabled",false);
            mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(changeBody(quote)))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_PAYMENT_DISABLED"));
        } finally {ReflectionTestUtils.setField(mock,"enabled",true);}
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes WHERE reservation_id=?",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT check_out-check_in FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
        jdbc.update("UPDATE hotel.reservations SET status='PENDING_PAYMENT',hold_expires_at=clock_timestamp()-interval '1 minute' WHERE id=?",id);
        mvc.perform(post("/api/v1/bookings/mine/"+code+"/change-preview").header("Authorization",guest).contentType("application/json").content(json.writeValueAsString(target)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));
    }

    @Test
    void competingChangesAcquireInventoryOnceAndReplayOnlyTheirOwnRequest() throws Exception {
        long[] fixture=stayFixture("Competing changes",2);
        long targetType=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'Only one',2,150) RETURNING id",Long.class,fixture[0]);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'Only')",fixture[0],targetType);
        registerAndVerify("change-race-a@example.test");registerAndVerify("change-race-b@example.test");
        String[] guests={loginBearer("change-race-a@example.test"),loginBearer("change-race-b@example.test")};
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String[] codes={guestHold(guests[0],fixture[1],from,from.plusDays(1)),guestHold(guests[1],fixture[1],from,from.plusDays(1))};
        String[] bodies={changeBody(changeQuote(guests[0],codes[0],changeTarget(targetType,from,1))),changeBody(changeQuote(guests[1],codes[1],changeTarget(targetType,from,1)))};
        String[] keys={UUID.randomUUID().toString(),UUID.randomUUID().toString()};
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);int winner=-1;
        try {var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<2;i++){final int index=i;futures.add(pool.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));
                return mvc.perform(post("/api/v1/bookings/mine/"+codes[index]+"/change").header("Authorization",guests[index]).header("Idempotency-Key",keys[index])
                        .contentType("application/json").content(bodies[index])).andReturn().getResponse().getStatus();}));}
            start.countDown();var statuses=new java.util.ArrayList<Integer>();
            for(int i=0;i<2;i++){int response=futures.get(i).get(20,TimeUnit.SECONDS);statuses.add(response);if(response==200)winner=i;}
            statuses.sort(Integer::compareTo);assertEquals(List.of(200,409),statuses);
        }finally{pool.shutdownNow();}
        assertTrue(winner>=0);String url="/api/v1/bookings/mine/"+codes[winner]+"/change";
        mvc.perform(post(url).header("Authorization",guests[winner]).header("Idempotency-Key",keys[winner]).contentType("application/json").content(bodies[winner]))
                .andExpect(status().isOk());
        mvc.perform(post(url).header("Authorization",guests[1-winner]).header("Idempotency-Key",keys[winner]).contentType("application/json").content(bodies[winner]))
                .andExpect(status().isNotFound());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes c JOIN hotel.reservations r ON r.id=c.reservation_id WHERE r.branch_id=?",Integer.class,fixture[0]));
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,targetType,from));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
    }

    @Test
    void changeRefundFailureRollsBackDeletedNightsNewRoomsAuditAndNotice() throws Exception {
        long[] fixture=stayFixture("Change rollback",1);
        registerAndVerify("change-rollback@example.test");String guest=loginBearer("change-rollback@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        long detail=jdbc.queryForObject("SELECT id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,id);
        String body=changeBody(changeQuote(guest,code,changeTarget(fixture[1],from,1))),key=UUID.randomUUID().toString(),url="/api/v1/bookings/mine/"+code+"/change";
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        jdbc.execute("CREATE FUNCTION hotel.test_reject_change_refund() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.reservation_id="+id+
                " THEN RAISE EXCEPTION 'Injected change refund failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER zz_test_reject_change_refund BEFORE INSERT ON hotel.refunds FOR EACH ROW EXECUTE FUNCTION hotel.test_reject_change_refund()");
        try{mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isInternalServerError());}
        finally{jdbc.execute("DROP TRIGGER zz_test_reject_change_refund ON hotel.refunds");jdbc.execute("DROP FUNCTION hotel.test_reject_change_refund()");}
        assertEquals(detail,jdbc.queryForObject("SELECT id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_nights WHERE reservation_detail_id=?",Integer.class,detail));
        assertEquals(200,jdbc.queryForObject("SELECT quoted_total::integer FROM hotel.reservations WHERE id=?",Integer.class,id));
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_changes WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=?",Integer.class,id));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isOk());
    }

    @Test
    void customerCanCancelWithoutSupplyingAnOptionalReason() throws Exception {
        long[] fixture=stayFixture("Optional cancellation reason",1);
        registerAndVerify("optional-cancel@example.test");String guest=loginBearer("optional-cancel@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1)),key=UUID.randomUUID().toString(),url="/api/v1/bookings/mine/"+code+"/cancel";
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json")
                .content("{\"expectedFee\":0,\"expectedRefundTotal\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value(""));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json")
                .content("{\"reason\":\"   \",\"expectedFee\":0,\"expectedRefundTotal\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json")
                .content(cancellationBody("Different reason",0,0))).andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_cancellations c JOIN hotel.reservations r ON r.id=c.reservation_id WHERE r.code=?",Integer.class,code));
    }

    @Test
    void cancellationAllocatesOriginalMethodsAndCashNeedsBranchReceptionistActualReturn() throws Exception {
        long[] fixture=stayFixture("Cancellation refund",2);
        registerAndVerify("cancel-mixed@example.test");registerAndVerify("cancel-mixed-other@example.test");
        String guest=loginBearer("cancel-mixed@example.test"),other=loginBearer("cancel-mixed-other@example.test");
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=240,late_fee_percent=50 WHERE room_type_id=?",fixture[1]);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",id);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,80,'CASH','PAID',?)",id,UUID.randomUUID().toString());
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,120,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        String url="/api/v1/bookings/mine/"+code+"/cancel",key=UUID.randomUUID().toString();
        String body=cancellationBody("Change of plans",100,100);
        mvc.perform(post(url).header("Authorization",other).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isNotFound());
        var cancelled=mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.retained").value(100))
                .andExpect(jsonPath("$.refunds[0].method").value("CASH")).andExpect(jsonPath("$.refunds[0].status").value("PENDING"))
                .andExpect(jsonPath("$.refunds[0].amount").value(80))
                .andExpect(jsonPath("$.refunds[1].method").value("MOCK_QR")).andExpect(jsonPath("$.refunds[1].status").value("DONE"))
                .andExpect(jsonPath("$.refunds[1].amount").value(20)).andReturn();
        long cashRefund=json.readTree(cancelled.getResponse().getContentAsString()).path("refunds").get(0).path("id").asLong();
        long qrRefund=json.readTree(cancelled.getResponse().getContentAsString()).path("refunds").get(1).path("id").asLong();
        assertEquals(2,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        String reception=linkedBearer("cancel-staff-login@example.test",fixtureUser("cancel-staff@example.test","!",role("RECEPTIONIST"),fixture[0]));
        long[] elsewhere=stayFixture("Cancellation other branch",1);
        String wrong=linkedBearer("cancel-wrong-login@example.test",fixtureUser("cancel-wrong@example.test","!",role("RECEPTIONIST"),elsewhere[0]));
        String cashUrl="/api/reservations/"+id+"/refunds/"+cashRefund+"/confirm-cash";
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",reception)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].refundId").value(cashRefund));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",wrong)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",guest)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",reception).param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reservations/"+id+"/refunds").header("Authorization",reception)).andExpect(status().isOk());
        mvc.perform(post(cashUrl).header("Authorization",guest).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(cashUrl).header("Authorization",wrong).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(cashUrl).header("Authorization",reception).contentType("application/json").content("{\"cashReturned\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations/"+id+"/refunds/"+qrRefund+"/confirm-cash").header("Authorization",reception)
                .contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_CASH_REFUND"));
        for(int i=0;i<2;i++)mvc.perform(post(cashUrl).header("Authorization",reception).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization",reception)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refunds.length()").value(2))
                .andExpect(jsonPath("$.refunds[0].status").value("DONE"));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='CANCELLATION_CASH_REFUND'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_id=? AND action='CUSTOMER_CANCELLATION'",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=?",Integer.class,id));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                ()->jdbc.update("UPDATE hotel.reservation_cancellations SET refund_total=999 WHERE reservation_id=?",id));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                ()->jdbc.update("INSERT INTO hotel.refunds(reservation_id,payment_id,amount,status,idempotency_key) SELECT ?,payment_id,1,'PENDING',? FROM hotel.refunds WHERE id=?",
                        id,UUID.randomUUID().toString(),qrRefund));
        dispatcher.dispatchOnce();
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=? AND status='SENT'",Integer.class,id));
        assertTrue(mailTo("cancel-mixed@example.test","Tiền giữ lại").contains(code));
    }

    @Test
    void unpaidCancellationReleasesPaymentAndPromotionExactlyOnceUnderConcurrentRetry() throws Exception {
        long[] fixture=stayFixture("Concurrent cancellation",1);
        registerAndVerify("cancel-repeat@example.test");String guest=loginBearer("cancel-repeat@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(3);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        long promo=jdbc.queryForObject("""
                INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at) VALUES(?,'Cancellation fixture','FIXED',1,now()-interval '1 day',now()+interval '1 day') RETURNING id
                """,Long.class,"CANCEL-"+UUID.randomUUID().toString().substring(0,20));
        jdbc.update("INSERT INTO hotel.promotion_usages(promotion_id,reservation_id,customer_id,discount_amount) SELECT ?,id,customer_id,0 FROM hotel.reservations WHERE id=?",promo,id);
        mvc.perform(post("/api/reservations/"+id+"/payments").header("Authorization",guest).contentType("application/json")
                .content("{\"method\":\"QR\",\"plan\":\"FULL\"}")).andExpect(status().isOk());
        String url="/api/v1/bookings/mine/"+code+"/cancel",key=UUID.randomUUID().toString(),body=cancellationBody("No longer travelling",0,0);
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<2;i++)futures.add(pool.submit(()->{assertTrue(start.await(10,TimeUnit.SECONDS));return mvc.perform(post(url)
                    .header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body)).andReturn().getResponse().getStatus();}));
            start.countDown();for(var future:futures)assertEquals(200,future.get(20,TimeUnit.SECONDS));
        } finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_cancellations WHERE reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages WHERE reservation_id=? AND reversed_at IS NOT NULL",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payment_intents WHERE reservation_id=? AND state='ACTIVE'",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.payments WHERE reservation_id=? AND status='PENDING'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
    }

    @Test
    void cancellationRefusesStaleQuoteMissingPolicyAndDisabledMockBeforeAnyBusinessWrite() throws Exception {
        long[] fixture=stayFixture("Rejected cancellation",2);
        jdbc.update("DELETE FROM hotel.room_cancellation_policies WHERE room_type_id=?",fixture[1]);
        registerAndVerify("cancel-reject@example.test");String guest=loginBearer("cancel-reject@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String missing=guestHold(guest,fixture[1],from,from.plusDays(1));
        long missingId=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,missing);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'CASH','PAID',?)",missingId,UUID.randomUUID().toString());
        mvc.perform(post("/api/v1/bookings/mine/"+missing+"/cancel").header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString())
                .contentType("application/json").content(cancellationBody("Missing policy",0,100)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCELLATION_POLICY_REQUIRED"));
        jdbc.update("INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent) VALUES(?,0,50)",fixture[1]);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        String url="/api/v1/bookings/mine/"+code+"/cancel";
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                .content(cancellationBody("Stale quote",50,50))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANCELLATION_QUOTE_CHANGED"));
        var mock=applicationContext.getBean(com.Hotel.config.MockPaymentPolicy.class);
        try {
            ReflectionTestUtils.setField(mock,"enabled",false);
            mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                    .content(cancellationBody("Mock disabled",0,100))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MOCK_PAYMENT_DISABLED"));
        } finally {ReflectionTestUtils.setField(mock,"enabled",true);}
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_cancellations WHERE reservation_id IN (?,?)",Integer.class,id,missingId));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id IN (?,?)",Integer.class,id,missingId));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id IN (?,?)",Integer.class,id,missingId));
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
        assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
    }

    @Test
    void failedRefundRollsBackCancellationInventoryPromotionAuditAndNotification() throws Exception {
        long[] fixture=stayFixture("Cancellation rollback",1);
        registerAndVerify("cancel-rollback@example.test");String guest=loginBearer("cancel-rollback@example.test");
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=0,late_fee_percent=50 WHERE room_type_id=?",fixture[1]);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String code=guestHold(guest,fixture[1],from,from.plusDays(1));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        long promo=jdbc.queryForObject("""
                INSERT INTO hotel.promotions(code,name,kind,amount,starts_at,ends_at) VALUES(?,'Rollback fixture','FIXED',1,now()-interval '1 day',now()+interval '1 day') RETURNING id
                """,Long.class,"ROLLBACK-"+UUID.randomUUID().toString().substring(0,20));
        jdbc.update("INSERT INTO hotel.promotion_usages(promotion_id,reservation_id,customer_id,discount_amount) SELECT ?,id,customer_id,0 FROM hotel.reservations WHERE id=?",promo,id);
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        jdbc.execute("CREATE FUNCTION hotel.test_reject_cancel_refund() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.reservation_id="+id+
                " THEN RAISE EXCEPTION 'Injected refund failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER zz_test_reject_cancel_refund BEFORE INSERT ON hotel.refunds FOR EACH ROW EXECUTE FUNCTION hotel.test_reject_cancel_refund()");
        String url="/api/v1/bookings/mine/"+code+"/cancel",key=UUID.randomUUID().toString(),body=cancellationBody("Rollback fixture",0,100);
        try {
            mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("DROP TRIGGER zz_test_reject_cancel_refund ON hotel.refunds");
            jdbc.execute("DROP FUNCTION hotel.test_reject_cancel_refund()");
        }
        assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status::text FROM hotel.reservations WHERE id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,fixture[1],from));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_cancellations WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservation_notice_requests WHERE reservation_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.promotion_usages WHERE reservation_id=? AND reversed_at IS NOT NULL",Integer.class,id));
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        mvc.perform(post(url).header("Authorization",guest).header("Idempotency-Key",key).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refundTotal").value(100));
    }

    @Test
    void roomDetailRechecksAvailabilityAndReturnsMetadataReviewsAndAlternatives() throws Exception {
        long[] fixture=stayFixture("Room detail",1);
        long alternative=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,'Alternative',2,200) RETURNING id",Long.class,fixture[0]);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'Alt')",fixture[0],alternative);
        jdbc.update("UPDATE hotel.room_types SET description='Description',area_m2=30,bed_type='Double',amenities='WiFi, Pool',images=ARRAY['/room.jpg'],view_description='Sea' WHERE id=?",fixture[1]);
        registerAndVerify("detail-reader@example.test");
        String guest=loginBearer("detail-reader@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(8),to=from.plusDays(2);
        String url="/api/v1/room-types/hotel:"+fixture[1];
        mvc.perform(get(url).param("ngayNhan",from.toString()).param("ngayTra",to.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.roomType.description").value("Description"))
                .andExpect(jsonPath("$.roomType.amenities[1]").value("Pool"))
                .andExpect(jsonPath("$.roomType.images[0]").value("/room.jpg"))
                .andExpect(jsonPath("$.quote.total").value(200)).andExpect(jsonPath("$.reviews.total").value(0));
        String held=guestHold(guest,fixture[1],from,to);
        mvc.perform(get(url).param("ngayNhan",from.toString()).param("ngayTra",to.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.quote.available").value(0))
                .andExpect(jsonPath("$.suggestions[0].roomTypeId").value(alternative));
        long customer=jdbc.queryForObject("SELECT customer_id FROM hotel.reservations WHERE code=?",Long.class,held);
        jdbc.update("""
                WITH r AS (INSERT INTO hotel.reservations(code,branch_id,customer_id,check_in,check_out,status)
                    SELECT ?||'-'||n,?,?,current_date-3,current_date-2,'CHECKED_OUT'::hotel.reservation_status
                    FROM generate_series(1,12)n RETURNING id)
                INSERT INTO hotel.reviews(reservation_id,room_type_id,score,content) SELECT id,?,4,'Previous stay' FROM r
                """,UUID.randomUUID().toString().substring(0,20),fixture[0],customer,fixture[1]);
        mvc.perform(get(url).param("ngayNhan",from.toString()).param("ngayTra",to.toString()).param("reviewPage","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reviews.total").value(12))
                .andExpect(jsonPath("$.reviews.items.length()").value(2)).andExpect(jsonPath("$.reviews.averageScore").value(4))
                .andExpect(jsonPath("$.reviews.items[0].locationScore").doesNotExist())
                .andExpect(jsonPath("$.reviews.items[0].amenitiesScore").doesNotExist());
        jdbc.update("UPDATE hotel.reviews SET cleanliness=3,location_score=2,service_score=4,amenities_score=5 WHERE room_type_id=?",fixture[1]);
        for(String column:List.of("location_score","amenities_score"))
            for(int invalid:new int[]{0,6})assertThrows(org.springframework.dao.DataAccessException.class,
                ()->jdbc.update("UPDATE hotel.reviews SET "+column+"=? WHERE room_type_id=?",invalid,fixture[1]));
        mvc.perform(get(url).param("ngayNhan",from.toString()).param("ngayTra",to.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reviews.items[0].cleanliness").value(3))
                .andExpect(jsonPath("$.reviews.items[0].locationScore").value(2))
                .andExpect(jsonPath("$.reviews.items[0].serviceScore").value(4))
                .andExpect(jsonPath("$.reviews.items[0].amenitiesScore").value(5))
                .andExpect(jsonPath("$.reviews.averageScore").value(4));
        mvc.perform(get(url).param("ngayNhan","invalid").param("ngayTra",to.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("ngayNhan",from.toString())).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("ngayNhan",from.toString()).param("ngayTra",to.toString()).param("reviewPage","0"))
                .andExpect(status().isBadRequest());
        assertEquals(13,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,fixture[0]),"reads create no reservations");
    }

    @Test
    void reviewApiRequiresConfiguredContentPolicyAndSelectsOnlyPurchasedRoomTypes() throws Exception {
        long[] f=stayFixture("Review API",1);
        registerAndVerify("review-api-owner@example.test");String owner=loginBearer("review-api-owner@example.test");
        var policy=applicationContext.getBean(com.Hotel.Module_DanhGia.config.ReviewPolicySettings.class);
        policy.setMaxCommentCharacters(null);policy.setForbiddenTerms(null);
        try {
            LocalDate day=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
            String single=guestHold(owner,f[1],day,day.plusDays(1));
            jdbc.update("UPDATE hotel.reservations SET status='CHECKED_OUT',check_in=current_date-2,check_out=current_date-1,hold_expires_at=NULL WHERE code=?",single);
            String singleUrl="/api/v1/bookings/mine/"+single+"/review";
            mvc.perform(get(singleUrl).header("Authorization",owner))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REVIEW_NOT_FOUND"));
            registerAndVerify("review-read-stranger@example.test");
            String reviewStranger=loginBearer("review-read-stranger@example.test");
            mvc.perform(get(singleUrl).header("Authorization",reviewStranger)).andExpect(status().isForbidden());
            mvc.perform(post(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":5,\"content\":\"Great stay\"}"))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("REVIEW_POLICY_REQUIRED"));
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reviews v JOIN hotel.reservations r ON r.id=v.reservation_id WHERE r.code=?",Integer.class,single));
            policy.setMaxCommentCharacters(20);policy.setForbiddenTerms(List.of("badword"));
            var singleReview=json.readTree(mvc.perform(post(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":5,\"content\":\"Great stay\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.roomTypeId").value(f[1]))
                    .andExpect(jsonPath("$.score").value(5)).andReturn().getResponse().getContentAsString());
            mvc.perform(get(singleUrl).header("Authorization",owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(singleReview.path("id").asLong()))
                    .andExpect(jsonPath("$.score").value(5));
            mvc.perform(post(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":4,\"content\":\"Duplicate\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_ALREADY_EXISTS"));
            mvc.perform(put(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":4,\"content\":\"Edited\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(singleReview.path("id").asLong()))
                    .andExpect(jsonPath("$.score").value(4)).andExpect(jsonPath("$.roomTypeId").value(f[1]));
            mvc.perform(get(singleUrl).header("Authorization",owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.score").value(4));
            mvc.perform(put(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":4,\"content\":\"A very long review text\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REVIEW_TOO_LONG"));
            mvc.perform(put(singleUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"score\":4,\"content\":\"This has badword\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INAPPROPRIATE_REVIEW_CONTENT"));

            long bookedType=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?, 'Review booked type', 2, 100) RETURNING id",Long.class,f[0]);
            long unbookedType=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?, 'Review unbooked type', 2, 100) RETURNING id",Long.class,f[0]);
            String multi=guestHold(owner,f[1],day,day.plusDays(1));
            long multiReservation=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,multi);
            jdbc.update("UPDATE hotel.reservations SET status='CHECKED_OUT',check_in=current_date-2,check_out=current_date-1,hold_expires_at=NULL WHERE id=?",multiReservation);
            jdbc.update("INSERT INTO hotel.reservation_details(reservation_id,room_type_id,quantity,nightly_average,subtotal) VALUES(?,?,1,100,100)",multiReservation,bookedType);
            String multiUrl="/api/v1/bookings/mine/"+multi+"/review";
            mvc.perform(post(multiUrl).header("Authorization",owner).contentType("application/json").content("{\"score\":5,\"content\":\"Nice\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REVIEW_ROOM_TYPE_REQUIRED"));
            mvc.perform(post(multiUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"roomTypeId\":"+unbookedType+",\"score\":5,\"content\":\"Nice\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ROOM_TYPE_NOT_BOOKED"));
            var multiReview=json.readTree(mvc.perform(post(multiUrl).header("Authorization",owner).contentType("application/json")
                    .content("{\"roomTypeId\":"+bookedType+",\"score\":5,\"content\":\"Nice\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.roomTypeId").value(bookedType))
                    .andReturn().getResponse().getContentAsString());
            assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='reviews' AND entity_id IN (?,?) AND action IN ('CUSTOMER_REVIEW_CREATED','CUSTOMER_REVIEW_UPDATED')",Integer.class,
                    singleReview.path("id").asLong(),multiReview.path("id").asLong()));
        } finally {
            policy.setMaxCommentCharacters(null);policy.setForbiddenTerms(null);
        }
    }

    @Test
    void cancellationPreviewUsesBookedPolicyActualCollectionsAndOwnedReadOnlySnapshot() throws Exception {
        long[] fixture=stayFixture("Cancellation preview",3);
        jdbc.update("DELETE FROM hotel.room_cancellation_policies WHERE room_type_id=?",fixture[1]);
        registerAndVerify("cancel-preview@example.test");registerAndVerify("cancel-preview-other@example.test");
        String owner=loginBearer("cancel-preview@example.test"),other=loginBearer("cancel-preview-other@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        String old=guestHold(owner,fixture[1],from,from.plusDays(2));
        String root="/api/v1/bookings/mine/";
        mvc.perform(get(root+old+"/cancellation-preview").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amounts.newRefund").value(0));
        long oldId=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,old);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,60,'CASH','PAID',?)",oldId,UUID.randomUUID().toString());
        mvc.perform(get(root+old+"/cancellation-preview").header("Authorization",owner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCELLATION_POLICY_REQUIRED"));
        jdbc.update("INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent) VALUES(?,240,25)",fixture[1]);
        String code=guestHold(owner,fixture[1],from,from.plusDays(2));
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,200,'MOCK_QR','PAID',?)",id,UUID.randomUUID().toString());
        // Changing today's policy does not change this booking's 25% snapshot.
        jdbc.update("UPDATE hotel.room_cancellation_policies SET late_fee_percent=100 WHERE room_type_id=?",fixture[1]);
        long audits=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        var response=mvc.perform(get(root+code+"/cancellation-preview").header("Authorization",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amounts.fee").value(50))
                .andExpect(jsonPath("$.amounts.newRefund").value(150)).andReturn();
        assertEquals(from.atTime(14,0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(),
                java.time.Instant.parse(json.readTree(response.getResponse().getContentAsString()).path("checkinAt").asText()));
        mvc.perform(get(root+code+"/cancellation-preview").header("Authorization",other)).andExpect(status().isNotFound());
        mvc.perform(get(root+"missing/cancellation-preview").header("Authorization",owner)).andExpect(status().isNotFound());
        assertEquals(audits,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.refunds WHERE reservation_id IN (?,?)",Integer.class,id,oldId));
        jdbc.update("UPDATE hotel.reservations SET status='CANCELLED' WHERE id=?",id);
        mvc.perform(get(root+code+"/cancellation-preview").header("Authorization",owner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESERVATION_NOT_CANCELLABLE"));
    }

    @Test
    void policyChangeWaitsForAnInFlightHoldAndKeepsItsOriginalSnapshot() throws Exception {
        long[] fixture=stayFixture("Policy concurrent hold",2);
        registerAndVerify("policy-hold@example.test");String guest=loginBearer("policy-hold@example.test");
        String admin=linkedBearer("policy-hold-admin-login@example.test",fixtureUser("policy-hold-admin@example.test","!",role("ADMIN"),null));
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=48,late_fee_percent=50 WHERE room_type_id=?",fixture[1]);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(5);
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var hold=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                jdbc.queryForList("SELECT pg_advisory_xact_lock(7101,?::integer)",fixture[1]);
                held.countDown();
                try {
                    assertTrue(release.await(10,TimeUnit.SECONDS));
                    return guestHold(guest,fixture[1],from,from.plusDays(1));
                } catch(Exception ex){throw new IllegalStateException(ex);}
            }));
            assertTrue(held.await(10,TimeUnit.SECONDS));
            var change=pool.submit(()->mvc.perform(put("/api/v1/management/room-types/"+fixture[1]+"/cancellation-policy")
                    .header("Authorization",admin).contentType("application/json").content("{\"freeBeforeHours\":72,\"lateFeePercent\":25}"))
                    .andReturn().getResponse().getStatus());
            waitUntil("policy writer did not wait for the booking advisory lock",
                    "SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND NOT granted AND classid=7101 AND objid="+fixture[1]);
            release.countDown();
            String old=hold.get(15,TimeUnit.SECONDS);assertEquals(200,change.get(15,TimeUnit.SECONDS));
            String current=guestHold(guest,fixture[1],from,from.plusDays(1));
            assertEquals(50,jdbc.queryForObject("SELECT cancellation_fee_percent::integer FROM hotel.reservation_details d JOIN hotel.reservations r ON r.id=d.reservation_id WHERE r.code=?",Integer.class,old));
            assertEquals(25,jdbc.queryForObject("SELECT cancellation_fee_percent::integer FROM hotel.reservation_details d JOIN hotel.reservations r ON r.id=d.reservation_id WHERE r.code=?",Integer.class,current));
        } finally {release.countDown();pool.shutdownNow();}
    }

    @Test
    void policyConfigurationRequiresAdminAndExplicitValuesAndNeverChangesBookedSnapshots() throws Exception {
        long[] fixture=stayFixture("Policy snapshots",3);
        long adminUser=fixtureUser("policy-admin@example.test","!",role("ADMIN"),null);
        String admin=linkedBearer("policy-admin-login@example.test",adminUser);
        registerAndVerify("policy-customer@example.test");
        String guest=loginBearer("policy-customer@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);
        String old=guestHold(guest,fixture[1],from,from.plusDays(1));
        String url="/api/v1/management/room-types/"+fixture[1]+"/cancellation-policy";
        mvc.perform(put(url).header("Authorization",guest).contentType("application/json")
                .content("{\"freeBeforeHours\":48,\"lateFeePercent\":50}")).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json")
                .content("{\"freeBeforeHours\":48,\"lateFeePercent\":50}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.freeBeforeHours").value(48));
        String current=guestHold(guest,fixture[1],from,from.plusDays(1));
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json")
                .content("{\"freeBeforeHours\":72,\"lateFeePercent\":25}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/bookings/mine/"+old).header("Authorization",guest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].cancellationPolicy.freeBeforeHours").value(24))
                .andExpect(jsonPath("$.rooms[0].cancellationPolicy.lateFeePercent").value(20));
        mvc.perform(get("/api/v1/bookings/mine/"+current).header("Authorization",guest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].cancellationPolicy.freeBeforeHours").value(48))
                .andExpect(jsonPath("$.rooms[0].cancellationPolicy.lateFeePercent").value(50));
        mvc.perform(get("/api/v1/room-types/hotel:"+fixture[1]).param("ngayNhan",from.toString()).param("ngayTra",from.plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancellationPolicy.freeBeforeHours").value(72));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='room_types' AND entity_id=? AND action='CANCELLATION_POLICY_CHANGED' AND actor_id=?",Integer.class,fixture[1],adminUser));
        mvc.perform(put(url).header("Authorization",admin).contentType("application/json")
                .content("{\"freeBeforeHours\":1,\"lateFeePercent\":101}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void guestHistoryIsPaginatedFilteredOwnedAndReadOnlyIncludingInactiveBranches() throws Exception {
        long[] fixture=stayFixture("Guest history",14);
        registerAndVerify("history-owner@example.test");registerAndVerify("history-other@example.test");
        String owner=loginBearer("history-owner@example.test"),other=loginBearer("history-other@example.test");
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(15),to=from.plusDays(2);
        var codes=new java.util.ArrayList<String>();
        for(int i=0;i<12;i++)codes.add(guestHold(owner,fixture[1],from,to));
        String otherCode=guestHold(other,fixture[1],from,to);
        String url="/api/v1/bookings/mine";
        mvc.perform(get(url).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(12)).andExpect(jsonPath("$.pageSize").value(10))
                .andExpect(jsonPath("$.items.length()").value(10)).andExpect(jsonPath("$.items[0].code").value(codes.get(11)));
        mvc.perform(get(url).param("page","2").header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get(url).param("keyword",codes.get(3)).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].code").value(codes.get(3)));
        mvc.perform(get(url+"/"+otherCode).header("Authorization",owner)).andExpect(status().isNotFound());
        mvc.perform(get(url+"/"+codes.get(0)).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].quantity").value(1)).andExpect(jsonPath("$.nights.length()").value(2))
                .andExpect(jsonPath("$.actions[0]").value("PAYMENT"));
        mvc.perform(post("/api/reservations/"+codes.get(0)+"/payments").header("Authorization",owner)
                .contentType("application/json").content("{\"method\":\"CASH\",\"plan\":\"FULL\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization",owner).param("status","CONFIRMED").param("from",from.toString()).param("to",from.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(url+"/"+codes.get(0)).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.payments[0].status").value("UNPAID"));
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=clock_timestamp()-interval '1 second' WHERE code=?",codes.get(1));
        mvc.perform(get(url+"/"+codes.get(1)).header("Authorization",owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.actions",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("PAYMENT"))));
        jdbc.update("UPDATE hotel.branches SET active=false WHERE id=?",fixture[0]);
        long audit=jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class);
        mvc.perform(get(url).header("Authorization",owner)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(12));
        mvc.perform(get(url+"/"+codes.get(0)).header("Authorization",owner)).andExpect(status().isOk());
        assertEquals(audit,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs",Long.class));
        for(String page:List.of("0","not-a-number"))mvc.perform(get(url).header("Authorization",owner).param("page",page)).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",owner).param("status","UNKNOWN")).andExpect(status().isBadRequest());
        mvc.perform(get(url).header("Authorization",owner).param("from",to.toString()).param("to",from.toString())).andExpect(status().isBadRequest());
        jdbc.update("UPDATE hotel.account SET token_version=token_version+1 WHERE email='history-owner@example.test'");
        mvc.perform(get(url).header("Authorization",owner)).andExpect(status().isForbidden());
    }

    private long[] stayFixture(String name, int rooms) {
        long branch = jdbc.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES(?,'A','C') RETURNING id", Long.class, name);
        long type = jdbc.queryForObject("""
                INSERT INTO hotel.room_types(branch_id,name,capacity,base_price) VALUES(?,?,2,100) RETURNING id
                """, Long.class, branch, name);
        long[] ids = new long[rooms + 2];
        ids[0] = branch; ids[1] = type;
        for (int i = 0; i < rooms; i++) {
            ids[i + 2] = jdbc.queryForObject("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,?) RETURNING id",
                    Long.class, branch, type, "R" + i);
        }
        return ids;
    }

    private com.fasterxml.jackson.databind.JsonNode searchResult(String token, long type, LocalDate from, LocalDate to,
                                                                 int adults, Integer rooms) throws Exception {
        var request = get("/api/v1/bookings/search").header("Authorization", token)
                .param("ngayNhan", from.toString()).param("ngayTra", to.toString())
                .param("soNguoiLon", String.valueOf(adults)).param("soTreEm", "0");
        if (rooms != null) request.param("soLuongPhong", rooms.toString());
        String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        if (!body.startsWith("[")) return null;
        for (var node : json.readTree(body)) {
            if (("hotel:" + type).equals(node.path("id").asText())) return node;
        }
        return null;
    }

    @Test
    void publicSearchFiltersByBranchTypeAmenitiesViewAndQuotedTotalWithoutHoldingRooms() throws Exception {
        long[] first=stayFixture("Public Search",2);
        long[] other=stayFixture("Public Search other",1);
        long cheaper=jdbc.queryForObject("""
                INSERT INTO hotel.room_types(branch_id,name,capacity,base_price,amenities,view_description)
                VALUES(?,'Budget',2,150,'WiFi','City') RETURNING id
                """,Long.class,first[0]);
        jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number) VALUES(?,?,'Budget-1')",first[0],cheaper);
        jdbc.update("UPDATE hotel.room_types SET base_price=500,amenities='WiFi, Pool',view_description='Sea View' WHERE id=?",first[1]);
        LocalDate from=LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(60);
        LocalDate to=from.plusDays(2);
        jdbc.update("""
                INSERT INTO hotel.pricing_rules(room_type_id,name,starts_on,ends_on,priority,nightly_price)
                VALUES(?,'Public quote',?,?,1,50)
                """,first[1],from,from);
        java.util.function.Supplier<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> search=() ->
                get("/api/v1/bookings/search").param("ngayNhan",from.toString()).param("ngayTra",to.toString())
                .param("soNguoiLon","1").param("soTreEm","0").param("soLuongPhong","1")
                .param("chiNhanhId",Long.toString(first[0]));
        mvc.perform(search.get()).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("hotel:"+cheaper))
                .andExpect(jsonPath("$[0].tongGiaKyO").value(300))
                .andExpect(jsonPath("$[1].id").value("hotel:"+first[1]))
                .andExpect(jsonPath("$[1].tongGiaKyO").value(550))
                .andExpect(jsonPath("$[1].chiNhanhId").value(first[0]))
                .andExpect(jsonPath("$[1].branchId").value(first[0]))
                .andExpect(jsonPath("$[1].branchName").value(jdbc.queryForObject("SELECT name FROM hotel.branches WHERE id=?",String.class,first[0])));
        mvc.perform(search.get().param("maLoaiPhong","hotel:"+first[1]).param("tienNghi","wifi","pool")
                .param("huongNhin","SEA").param("tongGiaToiThieu","550").param("tongGiaToiDa","550"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("hotel:"+first[1]));
        mvc.perform(search.get().param("maLoaiPhong","hotel:"+other[1]))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(search.get().param("tienNghi","Not provided"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(search.get().param("tongGiaToiThieu","600").param("tongGiaToiDa","500"))
                .andExpect(status().isBadRequest());
        mvc.perform(search.get().param("maLoaiPhong","legacy"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/bookings/search").param("ngayNhan",from.toString()).param("ngayTra",to.toString())
                .param("soNguoiLon","1").param("soTreEm","-1")).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.reservations WHERE branch_id=?",Integer.class,first[0]));
        // Search is public; creating a hold still requires an authenticated customer.
        mvc.perform(post("/api/v1/bookings/hold").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void searchPricesEveryNightFiltersByRoomCountAndMatchesHold() throws Exception {
        long[] fixture = stayFixture("Search", 2);
        long type = fixture[1];
        registerAndVerify("search@example.test");
        String token = loginBearer("search@example.test");
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        LocalDate end = start.plusDays(3);
        jdbc.update("""
                INSERT INTO hotel.pricing_rules(room_type_id,name,starts_on,ends_on,priority,nightly_price)
                VALUES(?,'Peak',?,?,1,150)
                """, type, start.plusDays(1), start.plusDays(1));

        var two = searchResult(token, type, start, end, 2, 2);
        assertEquals(0, new java.math.BigDecimal("700").compareTo(two.path("tongGiaKyO").decimalValue()));
        assertEquals(0, new java.math.BigDecimal("100").compareTo(two.path("giaTienCoBan").decimalValue()));
        assertEquals(fixture[0], two.path("branchId").asLong());
        assertEquals(jdbc.queryForObject("SELECT name FROM hotel.branches WHERE id=?", String.class, fixture[0]),
                two.path("branchName").asText());
        assertEquals(2, two.path("soLuongPhong").asInt());
        assertEquals(3, two.path("soDem").asInt());
        assertEquals(2, two.path("tongSoPhong").asInt());
        assertEquals(List.of(start.toString(), start.plusDays(1).toString(), start.plusDays(2).toString()),
                List.of(two.path("giaTheoDem").get(0).path("ngay").asText(), two.path("giaTheoDem").get(1).path("ngay").asText(),
                        two.path("giaTheoDem").get(2).path("ngay").asText()));
        assertEquals(List.of(100, 150, 100), List.of(two.path("giaTheoDem").get(0).path("gia").asInt(),
                two.path("giaTheoDem").get(1).path("gia").asInt(), two.path("giaTheoDem").get(2).path("gia").asInt()));
        // Without soLuongPhong the minimum fitting count is priced: 3 guests need 2 rooms of capacity 2.
        assertEquals(2, searchResult(token, type, start, end, 3, null).path("soLuongPhong").asInt());
        assertNull(searchResult(token, type, start, end, 3, 1), "1 room cannot hold 3 guests");
        assertNull(searchResult(token, type, start, end, 2, 3), "only 2 rooms exist");

        // One night short: a room blocked on the middle night removes the 2-room offer only.
        jdbc.queryForObject("SELECT hotel.maintenance_block(?,?,?,'test')", Long.class, fixture[2], start.plusDays(1), start.plusDays(2));
        assertNull(searchResult(token, type, start, end, 2, 2));
        var one = searchResult(token, type, start, end, 2, 1);
        assertEquals(1, one.path("tongSoPhong").asInt());
        assertEquals(0, new java.math.BigDecimal("350").compareTo(one.path("tongGiaKyO").decimalValue()));

        String code = mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"maLoaiPhong\":\"hotel:%d\",\"soLuongPhong\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\",\"soKhach\":2}"
                        .formatted(type, start, end))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertEquals(0, one.path("tongGiaKyO").decimalValue().compareTo(jdbc.queryForObject(
                "SELECT quoted_total FROM hotel.reservations WHERE code=?", java.math.BigDecimal.class, code)));
        assertNull(searchResult(token, type, start, end, 2, 1),
                "The last room is held for payment and must disappear from search immediately.");

        for (String query : List.of("ngayNhan=%1$s&ngayTra=%1$s&soNguoiLon=1&soTreEm=0",
                "ngayNhan=%2$s&ngayTra=%1$s&soNguoiLon=1&soTreEm=0",
                "ngayNhan=%1$s&ngayTra=%2$s&soNguoiLon=1&soTreEm=0&soLuongPhong=0",
                "ngayNhan=%1$s&ngayTra=%2$s&soNguoiLon=0&soTreEm=0",
                "ngayNhan=not-a-date&ngayTra=%2$s&soNguoiLon=1&soTreEm=0")) {
            mvc.perform(get("/api/v1/bookings/search?" + query.formatted(start, end)).header("Authorization", token))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void concurrentHoldsWithTheSameKeyCreateOneReservation() throws Exception {
        long type = stayFixture("Replay", 2)[1];
        registerAndVerify("replay@example.test");
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(4);
        var request = new BookingRequestDTO("hotel:" + type, 1, start, start.plusDays(1), null, 2);
        UUID key = UUID.randomUUID();
        var go = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { go.await(); return canonical.hold(request, "replay@example.test", key); });
            var second = pool.submit(() -> { go.await(); return canonical.hold(request, "replay@example.test", key); });
            go.countDown();
            assertEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE request_id=?", Integer.class, key));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM hotel.reservations r JOIN hotel.reservation_details d ON d.reservation_id=r.id
                WHERE d.room_type_id=?
                """, Integer.class, type));
        assertThrows(IllegalArgumentException.class, () -> canonical.hold(request, "replay@example.test", null));
    }

    // ---- #13 account e-mails go through the outbox ----
    @Test
    void passwordResetQueuesEmailAndRetriesWhenSmtpIsDown() throws Exception {
        doThrow(new org.springframework.mail.MailSendException("smtp down")).when(mail).send(any(SimpleMailMessage.class));
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("""
                {"hoTen":"Queued","email":"queued@example.test","soDienThoai":"0901234567",
                 "matKhau":"SampleOnly123","nhapLaiMatKhau":"SampleOnly123"}
                """)).andExpect(status().isCreated());
        Account queued = accounts.findByEmail("queued@example.test").orElseThrow();
        assertEquals("DA_KICH_HOAT", queued.getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?", Integer.class, queued.getId()));
        auth.forgotPassword(queued.getEmail());
        String outbox = "SELECT %s FROM hotel.account_email_outbox WHERE account_id=?";
        dispatcher.dispatchOnce();
        assertEquals("PENDING", jdbc.queryForObject(outbox.formatted("status"), String.class, queued.getId()));
        assertEquals(1, jdbc.queryForObject(outbox.formatted("attempts"), Integer.class, queued.getId()));
        assertEquals("SEND_ERROR", jdbc.queryForObject(outbox.formatted("last_error"), String.class, queued.getId()));
        assertEquals("DA_KICH_HOAT", accounts.findById(queued.getId()).orElseThrow().getTrangThai());
        // The stored row carries identifiers only: no address, link or token text.
        assertEquals(List.of("id", "account_id", "purpose", "token_id", "status", "attempts", "next_attempt_at",
                "locked_until", "last_error", "created_at", "sent_at"), jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_schema='hotel' AND table_name='account_email_outbox'
                ORDER BY ordinal_position
                """, String.class));

        reset(mail);
        // Backoff is PostgreSQL time: move the retry into the past instead of waiting for it.
        jdbc.update("UPDATE hotel.account_email_outbox SET next_attempt_at=clock_timestamp()-interval '1 second' WHERE account_id=?", queued.getId());
        dispatcher.dispatchOnce();
        assertEquals("SENT", jdbc.queryForObject(outbox.formatted("status"), String.class, queued.getId()));
        String token = mailTo("queued@example.test", "reset-password").split("token=")[1].split("\\s")[0];
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json").content(
                "{\"token\":\"" + token + "\",\"matKhauMoi\":\"AnotherPass123\",\"nhapLaiMatKhauMoi\":\"AnotherPass123\"}"))
                .andExpect(status().isOk());

        var dto = json.readValue("""
                {"hoTen":"Rolled","email":"rolled@example.test","soDienThoai":"0901234567",
                 "matKhau":"SampleOnly123","nhapLaiMatKhau":"SampleOnly123"}
                """, com.Hotel.Module_TaiKhoan.dto.RegistrationRequestDTO.class);
        new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(status -> {
            auth.registerUser(dto);
            status.setRollbackOnly();
        });
        assertTrue(accounts.findByEmail("rolled@example.test").isEmpty());
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM hotel.account_email_outbox o LEFT JOIN hotel.account a ON a.id=o.account_id
                WHERE a.id IS NULL OR a.email='rolled@example.test'
                """, Integer.class));
    }

    // ---- Admin rights and session are re-checked under the write lock ----
    private static final long ADMIN_CHANGE_LOCK = 7_201_000_001L;

    private void waitUntil(String condition, String sql) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject(sql, Integer.class) == 0) {
            assertTrue(System.nanoTime() < deadline, condition);
            Thread.sleep(10);
        }
    }

    /** Runs {@code write} while another transaction holds the Admin lock, applies {@code revoke}, then releases. */
    private <T> T whileAdminLockIsHeld(java.util.concurrent.Callable<T> write, Runnable revoke) throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var holder = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions)
                    .execute(status -> {
                        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", ADMIN_CHANGE_LOCK);
                        held.countDown();
                        try {
                            assertTrue(release.await(10, TimeUnit.SECONDS));
                        } catch (InterruptedException ex) {
                            throw new IllegalStateException(ex);
                        }
                        return null;
                    }));
            assertTrue(held.await(10, TimeUnit.SECONDS));
            var pending = pool.submit(write);
            waitUntil("the write never waited for the Admin lock",
                    "SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND NOT granted");
            revoke.run();
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            return pending.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void adminWriteWaitingForTheLockIsRefusedWhenTheCallerLosesAccess() throws Exception {
        Account actor = account("waiting-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        account("standing-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        Account target = account("waiting-target@example.test", "ROLE_USER", "DA_KICH_HOAT");
        String statusUrl = "/api/v1/admin/accounts/" + target.getId() + "/status";
        var revocations = new java.util.LinkedHashMap<String, String>();
        revocations.put("role removed", "UPDATE hotel.account SET vai_tro='ROLE_USER' WHERE id=?");
        revocations.put("account locked", "UPDATE hotel.account SET trang_thai='BI_KHOA' WHERE id=?");
        revocations.put("session revoked", "UPDATE hotel.account SET token_version=token_version+1 WHERE id=?");
        for (var revocation : revocations.entrySet()) {
            jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_ADMIN', trang_thai='DA_KICH_HOAT' WHERE id=?", actor.getId());
            String bearer = bearer(actor); // valid when the request passes the filter
            var response = whileAdminLockIsHeld(() -> mvc.perform(patch(statusUrl).header("Authorization", bearer)
                            .contentType("application/json").content("{\"trangThai\":\"BI_KHOA\"}")).andReturn().getResponse(),
                    () -> jdbc.update(revocation.getValue(), actor.getId()));
            assertEquals(403, response.getStatus(), revocation.getKey());
            assertEquals("ADMIN_ACCESS_REVOKED", json.readTree(response.getContentAsString()).path("code").asText());
            assertEquals("DA_KICH_HOAT", accounts.findById(target.getId()).orElseThrow().getTrangThai());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=?",
                    Integer.class, target.getId()), revocation.getKey());
        }

        // Role change: the caller is demoted while the change waits.
        jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_ADMIN', trang_thai='DA_KICH_HOAT' WHERE id=?", actor.getId());
        var waiting = session(actor);
        String code = whileAdminLockIsHeld(() -> {
            try {
                accountService.updateAccountRole(target.getId(), "ROLE_RECEPTIONIST", waiting);
                return "OK";
            } catch (com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException ex) {
                return ex.code();
            }
        }, () -> jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_USER', token_version=token_version+1 WHERE id=?",
                actor.getId()));
        assertEquals("ADMIN_ACCESS_REVOKED", code);
        assertEquals("ROLE_USER", accounts.findById(target.getId()).orElseThrow().getVaiTro());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=?",
                Integer.class, target.getId()));

        // Control: a caller that keeps its rights writes and is recorded as the actor.
        jdbc.update("UPDATE hotel.account SET vai_tro='ROLE_ADMIN' WHERE id=?", actor.getId());
        mvc.perform(patch(statusUrl).header("Authorization", bearer(actor)).contentType("application/json")
                .content("{\"trangThai\":\"BI_KHOA\"}")).andExpect(status().isOk());
        assertEquals(actor.getId(), jdbc.queryForObject(
                "SELECT actor_account_id FROM hotel.account_audit_logs WHERE target_account_id=?", UUID.class, target.getId()));
    }

    // ---- A successful reset invalidates every reset link of the account ----
    private com.Hotel.Module_TaiKhoan.dto.ResetPasswordRequestDTO resetRequest(String token, String password) {
        var request = new com.Hotel.Module_TaiKhoan.dto.ResetPasswordRequestDTO();
        request.setToken(token);
        request.setMatKhauMoi(password);
        request.setNhapLaiMatKhauMoi(password);
        return request;
    }

    private List<String> resetLinks(UUID account) {
        return jdbc.queryForList("""
                SELECT token FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD' ORDER BY token
                """, String.class, account);
    }

    @Test
    void passwordResetInvalidatesEveryEarlierLinkAndItsQueuedEmail() throws Exception {
        registerAndVerify("links@example.test");
        Account account = accounts.findByEmail("links@example.test").orElseThrow();
        String before = loginBearer("links@example.test");
        auth.forgotPassword("links@example.test");
        dispatcher.dispatchOnce();
        String first = mailTo("links@example.test", "reset-password").split("token=")[1].split("\\s")[0];
        auth.forgotPassword("links@example.test"); // a second link whose e-mail is still queued
        String second = resetLinks(account.getId()).stream().filter(t -> !t.equals(first)).findFirst().orElseThrow();
        String queued = """
                SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='RESET_PASSWORD' AND status='PENDING'
                """;
        assertEquals(1, jdbc.queryForObject(queued, Integer.class, account.getId()));
        VerificationToken verification = token(account, "VERIFY_EMAIL"); // another purpose is not touched

        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json").content(
                "{\"token\":\"%s\",\"matKhauMoi\":\"Changed123\",\"nhapLaiMatKhauMoi\":\"Changed123\"}".formatted(first)))
                .andExpect(status().isOk());
        assertEquals(List.of(), resetLinks(account.getId()));
        assertEquals(0, jdbc.queryForObject(queued, Integer.class, account.getId()));
        assertTrue(tokens.findById(verification.getId()).isPresent());
        assertEquals(1, accounts.findById(account.getId()).orElseThrow().getTokenVersion());
        mvc.perform(post("/api/v1/auth/reset-password").contentType("application/json").content(
                "{\"token\":\"%s\",\"matKhauMoi\":\"Other1234\",\"nhapLaiMatKhauMoi\":\"Other1234\"}".formatted(second)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", before)).andExpect(status().isForbidden());

        reset(mail);
        dispatcher.dispatchOnce();
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, atLeastOnce()).send(sent.capture());
        var toAccount = sent.getAllValues().stream().filter(m -> List.of(m.getTo()).contains("links@example.test")).toList();
        assertEquals(1, toAccount.size());
        assertTrue(toAccount.get(0).getText().contains("phiên đăng nhập"));
        assertFalse(toAccount.get(0).getText().contains(second));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=? AND action='PASSWORD_RESET'",Integer.class,account.getId()));
        String payload=jdbc.queryForObject("SELECT after_data::text FROM hotel.account_audit_logs WHERE target_account_id=? AND action='PASSWORD_RESET'",String.class,account.getId());
        assertFalse(payload.contains("Changed123"));assertFalse(payload.contains(first));
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"email\":\"links@example.test\",\"matKhau\":\"Changed123\"}")).andExpect(status().isOk());
    }

    @Test
    void concurrentResetsWithTwoLinksChangeThePasswordOnce() throws Exception {
        registerAndVerify("race-reset@example.test");
        Account account = accounts.findByEmail("race-reset@example.test").orElseThrow();
        auth.forgotPassword("race-reset@example.test");
        auth.forgotPassword("race-reset@example.test");
        List<String> links = resetLinks(account.getId());
        assertEquals(2, links.size());
        var go = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var results = new java.util.ArrayList<java.util.concurrent.Future<String>>();
            for (int i = 0; i < 2; i++) {
                var request = resetRequest(links.get(i), "Parallel" + i + "Pass");
                results.add(pool.submit(() -> {
                    go.await();
                    try {
                        auth.resetPassword(request);
                        return "OK";
                    } catch (IllegalArgumentException ex) {
                        return "REJECTED";
                    }
                }));
            }
            go.countDown();
            var outcome = List.of(results.get(0).get(10, TimeUnit.SECONDS), results.get(1).get(10, TimeUnit.SECONDS));
            assertEquals(1, outcome.stream().filter("OK"::equals).count(), outcome.toString());
            assertTrue(outcome.contains("REJECTED"), outcome.toString());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, accounts.findById(account.getId()).orElseThrow().getTokenVersion());
        assertEquals(List.of(), resetLinks(account.getId()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='PASSWORD_CHANGED'
                """, Integer.class, account.getId()));
    }

    @Test
    void resetLinkRequestedWhileAResetCommitsStaysValid() throws Exception {
        registerAndVerify("serial-reset@example.test");
        Account account = accounts.findByEmail("serial-reset@example.test").orElseThrow();
        auth.forgotPassword("serial-reset@example.test");
        String used = resetLinks(account.getId()).get(0);
        var inReset = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var resetter = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions)
                    .execute(status -> {
                        auth.resetPassword(resetRequest(used, "Serial123Pass"));
                        inReset.countDown();
                        try {
                            assertTrue(commit.await(10, TimeUnit.SECONDS));
                        } catch (InterruptedException ex) {
                            throw new IllegalStateException(ex);
                        }
                        return null;
                    }));
            assertTrue(inReset.await(10, TimeUnit.SECONDS));
            var requester = pool.submit(() -> { auth.forgotPassword("serial-reset@example.test"); return null; });
            // The new request waits for the account row held by the reset.
            waitUntil("forgot-password did not wait for the account lock", """
                    SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock'
                    """);
            commit.countDown();
            resetter.get(10, TimeUnit.SECONDS);
            requester.get(10, TimeUnit.SECONDS);
        } finally {
            commit.countDown();
            pool.shutdownNow();
        }
        List<String> left = resetLinks(account.getId());
        assertEquals(1, left.size());
        assertNotEquals(used, left.get(0));
        auth.resetPassword(resetRequest(left.get(0), "Another123Pass"));
        assertEquals(2, accounts.findById(account.getId()).orElseThrow().getTokenVersion());
    }

    // ---- Verification links are checked against their deadline when sent ----
    @Test
    void verificationLinkIsNotSentAfterItsDeadlineButIsRetriedBefore() throws Exception {
        for (String email : List.of("late-verify@example.test", "edge-verify@example.test")) registered(email);
        Account late = accounts.findByEmail("late-verify@example.test").orElseThrow();
        Account edge = accounts.findByEmail("edge-verify@example.test").orElseThrow();
        String outbox = "SELECT %s FROM hotel.account_email_outbox WHERE account_id=?";
        java.util.function.Function<Account, java.time.Instant> deadline = a -> jdbc.queryForObject(
                "SELECT ngay_het_han FROM hotel.verification_token WHERE account_id=? AND loai_token='VERIFY_EMAIL'",
                java.sql.Timestamp.class, a.getId()).toLocalDateTime().atZone(java.time.ZoneId.systemDefault()).toInstant();
        // Only these two rows are due while the clock is moved.
        jdbc.update("UPDATE hotel.account_email_outbox SET next_attempt_at=now()+interval '30 days' WHERE status='PENDING' AND account_id NOT IN (?,?)",
                late.getId(), edge.getId());
        jdbc.update("UPDATE hotel.account_email_outbox SET next_attempt_at=now()+interval '30 days' WHERE account_id=?", edge.getId());
        Object originalDispatcher = ReflectionTestUtils.getField(dispatcher, "clock");
        Object originalAuth = ReflectionTestUtils.getField(auth, "clock");
        try {
            // One minute before the deadline SMTP is down: the valid link stays queued for a retry.
            ReflectionTestUtils.setField(dispatcher, "clock",
                    java.time.Clock.fixed(deadline.apply(late).minusSeconds(60), java.time.ZoneOffset.UTC));
            doThrow(new org.springframework.mail.MailSendException("smtp down")).when(mail).send(any(SimpleMailMessage.class));
            dispatcher.dispatchOnce();
            assertEquals("PENDING", jdbc.queryForObject(outbox.formatted("status"), String.class, late.getId()));
            assertEquals("SEND_ERROR", jdbc.queryForObject(outbox.formatted("last_error"), String.class, late.getId()));
            reset(mail);

            // The retry runs after the deadline: the request ends without sending a dead link. The backoff is
            // database time, so the row is made due in the database and the link deadline moved with the clock.
            jdbc.update("UPDATE hotel.account_email_outbox SET next_attempt_at=clock_timestamp()-interval '1 second' WHERE account_id=?",
                    late.getId());
            ReflectionTestUtils.setField(dispatcher, "clock",
                    java.time.Clock.fixed(deadline.apply(late).plusSeconds(1), java.time.ZoneOffset.UTC));
            dispatcher.dispatchOnce();
            assertEquals("FAILED", jdbc.queryForObject(outbox.formatted("status"), String.class, late.getId()));
            assertEquals("TOKEN_EXPIRED", jdbc.queryForObject(outbox.formatted("last_error"), String.class, late.getId()));
            org.mockito.ArgumentMatcher<SimpleMailMessage> toLate = m -> List.of(m.getTo()).contains("late-verify@example.test");
            verify(mail, never()).send(argThat(toLate));
            // The verification API rejects the same token at the same instant.
            String lateToken = jdbc.queryForObject("SELECT token FROM hotel.verification_token WHERE account_id=?",
                    String.class, late.getId());
            ReflectionTestUtils.setField(auth, "clock",
                    java.time.Clock.fixed(deadline.apply(late).plusSeconds(1), java.time.ZoneOffset.UTC));
            mvc.perform(get("/api/v1/auth/verify").param("token", lateToken)).andExpect(status().isBadRequest());

            // Exactly at the deadline the link is still valid for both the worker and the API.
            jdbc.update("UPDATE hotel.account_email_outbox SET next_attempt_at=now() WHERE account_id=?", edge.getId());
            java.time.Instant edgeDeadline = deadline.apply(edge);
            ReflectionTestUtils.setField(dispatcher, "clock", java.time.Clock.fixed(edgeDeadline, java.time.ZoneOffset.UTC));
            dispatcher.dispatchOnce();
            assertEquals("SENT", jdbc.queryForObject(outbox.formatted("status"), String.class, edge.getId()));
            String edgeToken = mailTo("edge-verify@example.test", "auth/verify").split("token=")[1].trim();
            ReflectionTestUtils.setField(auth, "clock", java.time.Clock.fixed(edgeDeadline, java.time.ZoneOffset.UTC));
            mvc.perform(get("/api/v1/auth/verify").param("token", edgeToken)).andExpect(status().isOk());
        } finally {
            ReflectionTestUtils.setField(dispatcher, "clock", originalDispatcher);
            ReflectionTestUtils.setField(auth, "clock", originalAuth);
        }
    }

    // ---- One stay-length limit for canonical search and hold ----
    @Test
    void stayLengthLimitAppliesToSearchAndHoldBeforeAnyWrite() throws Exception {
        long type = stayFixture("Long stay", 1)[1];
        registerAndVerify("long-stay@example.test");
        String token = loginBearer("long-stay@example.test");
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);
        LocalDate atLimit = start.plusDays(90);
        LocalDate beyond = start.plusDays(91);

        assertEquals(90, searchResult(token, type, start, atLimit, 1, null).path("soDem").asInt());
        mvc.perform(get("/api/v1/bookings/search").header("Authorization", token).param("ngayNhan", start.toString())
                .param("ngayTra", beyond.toString()).param("soNguoiLon", "1").param("soTreEm", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("STAY_TOO_LONG")));

        String tooLong = "{\"maLoaiPhong\":\"hotel:%d\",\"soLuongPhong\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\",\"soKhach\":1}"
                .formatted(type, start, beyond);
        String allowed = tooLong.replace(beyond.toString(), atLimit.toString());
        // The Idempotency-Key contract is checked first, then the stay length, before any write.
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).contentType("application/json").content(tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Idempotency-Key")));
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).header("Idempotency-Key", key)
                .contentType("application/json").content(tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("STAY_TOO_LONG")));
        String reservations = """
                SELECT count(*) FROM hotel.reservations r JOIN hotel.reservation_details d ON d.reservation_id=r.id
                WHERE d.room_type_id=?
                """;
        assertEquals(0, jdbc.queryForObject(reservations, Integer.class, type));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE request_id=?::uuid",
                Integer.class, key));

        // The refused key was never stored, so it can be used for a valid stay; replays return the same code.
        String code = mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).header("Idempotency-Key", key)
                .contentType("application/json").content(allowed)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).header("Idempotency-Key", key)
                .contentType("application/json").content(allowed)).andExpect(status().isCreated())
                .andExpect(content().string(code));
        // A used key is bound to its payload: another payload is 409, also when it exceeds the limit.
        mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).header("Idempotency-Key", key)
                .contentType("application/json").content(tooLong))
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Idempotency-Key")));
        assertEquals(1, jdbc.queryForObject(reservations, Integer.class, type));
        assertEquals(90, jdbc.queryForObject("""
                SELECT check_out - check_in FROM hotel.reservations WHERE code=?
                """, Integer.class, code));
    }

    @Test
    void profileFieldsAndPasswordChangeFollowUc04AndRevokeOtherSessions() throws Exception {
        registerAndVerify("profile-password@example.test");
        String before=loginBearer("profile-password@example.test");
        mvc.perform(put("/api/v1/accounts/me").header("Authorization",before).contentType("application/json")
                .content("{\"hoTen\":\"Updated Guest\",\"soDienThoai\":\"0901234567\",\"diaChi\":\"Hue\",\"quocTich\":\"Viet Nam\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.diaChi").value("Hue"))
                .andExpect(jsonPath("$.data.quocTich").value("Viet Nam"));
        assertEquals("Hue",jdbc.queryForObject("""
                SELECT c.address FROM hotel.customers c JOIN hotel.users u ON u.id=c.user_id
                WHERE u.email='profile-password@example.test'
                """,String.class));
        mvc.perform(post("/api/v1/auth/forgot-password").contentType("application/json")
                .content("{\"email\":\"profile-password@example.test\"}")).andExpect(status().isOk());
        String change="{\"matKhauCu\":\"%s\",\"matKhauMoi\":\"ChangedPassword123\",\"nhapLaiMatKhauMoi\":\"ChangedPassword123\"}";
        mvc.perform(post("/api/v1/accounts/me/password").header("Authorization",before).contentType("application/json")
                .content(change.formatted("WrongPassword123"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",before)).andExpect(status().isOk());
        String body=mvc.perform(post("/api/v1/accounts/me/password").header("Authorization",before).contentType("application/json")
                .content(change.formatted("SampleOnly123"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String after="Bearer "+json.readTree(body).path("data").path("token").asText();
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",before)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",after)).andExpect(status().isOk());
        assertEquals(0,jdbc.queryForObject("""
                SELECT count(*) FROM hotel.verification_token t JOIN hotel.account a ON a.id=t.account_id
                WHERE a.email='profile-password@example.test' AND loai_token='RESET_PASSWORD'
                """,Integer.class));
        mvc.perform(post("/api/v1/accounts/me/password").header("Authorization",after).contentType("application/json")
                .content(change.formatted("ChangedPassword123"))).andExpect(status().isBadRequest());
        dispatcher.dispatchOnce();
        assertTrue(mailTo("profile-password@example.test","Mật khẩu").contains("phiên đăng nhập"));
    }

    @Test
    void verifiedEmailChangeUpdatesLinkedIdentitiesOnlyAfterTheNewLinkIsUsed() throws Exception {
        registerAndVerify("email-old@example.test");
        String bearer=loginBearer("email-old@example.test");
        Account account=accounts.findByEmail("email-old@example.test").orElseThrow();
        String url="/api/v1/accounts/me/email";
        mvc.perform(post(url).header("Authorization",bearer).contentType("application/json")
                .content("{\"emailMoi\":\"email-new@example.test\",\"matKhauHienTai\":\"WrongPassword123\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='EMAIL_CHANGE'",Integer.class,account.getId()));
        for(String email:List.of("email-abandoned@example.test","email-new@example.test")) {
            mvc.perform(post(url).header("Authorization",bearer).contentType("application/json")
                    .content("{\"emailMoi\":\""+email+"\",\"matKhauHienTai\":\"SampleOnly123\"}"))
                    .andExpect(status().isAccepted());
        }
        assertTrue(accounts.findByEmail("email-old@example.test").isPresent());
        assertTrue(accounts.findByEmail("email-new@example.test").isEmpty());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='EMAIL_CHANGE'",Integer.class,account.getId()));
        dispatcher.dispatchOnce();
        String text=mailTo("email-new@example.test","verify-email-change");
        String token=text.split("token=")[1].split("\\s")[0];
        mvc.perform(get("/api/v1/auth/verify").param("token",token)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/auth/verify-email-change").param("token",token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/verify-email-change").param("token",token)).andExpect(status().isBadRequest());
        assertTrue(accounts.findByEmail("email-old@example.test").isEmpty());
        assertEquals("email-new@example.test",jdbc.queryForObject("""
                SELECT u.email FROM hotel.users u JOIN hotel.account_user_links l ON l.user_id=u.id WHERE l.account_id=?
                """,String.class,account.getId()));
        assertEquals("email-new@example.test",jdbc.queryForObject("""
                SELECT c.email FROM hotel.customers c JOIN hotel.account_user_links l ON l.user_id=c.user_id WHERE l.account_id=?
                """,String.class,account.getId()));
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",bearer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/me").header("Authorization",loginBearer("email-new@example.test")))
                .andExpect(status().isOk());
    }

    // ---- A verification e-mail survives an Admin lock followed by an unlock ----
    @Test
    void emailChangeRejectsConcurrentClaimsExpiredLinksAndLockedAccounts() throws Exception {
        List<String> emails=List.of("email-claim-a@example.test","email-claim-b@example.test");
        List<String> links=new java.util.ArrayList<>();
        for(String email:emails) {
            registerAndVerify(email);
            mvc.perform(post("/api/v1/accounts/me/email").header("Authorization",loginBearer(email)).contentType("application/json")
                    .content("{\"emailMoi\":\"email-shared@example.test\",\"matKhauHienTai\":\"SampleOnly123\"}"))
                    .andExpect(status().isAccepted());
            links.add(jdbc.queryForObject("""
                    SELECT t.token FROM hotel.verification_token t JOIN hotel.account a ON a.id=t.account_id
                    WHERE a.email=? AND t.loai_token='EMAIL_CHANGE'
                    """,String.class,email));
        }
        var pool=Executors.newFixedThreadPool(2);
        try {
            var ready=new CountDownLatch(2); var start=new CountDownLatch(1);
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(String link:links) futures.add(pool.submit(() -> {
                ready.countDown(); assertTrue(start.await(10,TimeUnit.SECONDS));
                return mvc.perform(get("/api/v1/auth/verify-email-change").param("token",link))
                        .andReturn().getResponse().getStatus();
            }));
            assertTrue(ready.await(10,TimeUnit.SECONDS)); start.countDown();
            List<Integer> statuses=new java.util.ArrayList<>();
            for(var future:futures) statuses.add(future.get(10,TimeUnit.SECONDS));
            statuses.sort(Integer::compareTo); assertEquals(List.of(200,409),statuses);
        } finally { pool.shutdownNow(); }
        String remaining=accounts.findByEmail(emails.get(0)).isPresent()?emails.get(0):emails.get(1);
        String bearer=loginBearer(remaining);
        Account account=accounts.findByEmail(remaining).orElseThrow();
        for(boolean locked:List.of(false,true)) {
            mvc.perform(post("/api/v1/accounts/me/email").header("Authorization",bearer).contentType("application/json")
                    .content("{\"emailMoi\":\"email-ineligible@example.test\",\"matKhauHienTai\":\"SampleOnly123\"}"))
                    .andExpect(status().isAccepted());
            String link=jdbc.queryForObject("SELECT token FROM hotel.verification_token WHERE account_id=? AND loai_token='EMAIL_CHANGE'",String.class,account.getId());
            if(locked) jdbc.update("UPDATE hotel.account SET trang_thai='BI_KHOA' WHERE id=?",account.getId());
            else jdbc.update("UPDATE hotel.verification_token SET ngay_het_han=? WHERE token=?",LocalDateTime.now().minusMinutes(1),link);
            mvc.perform(get("/api/v1/auth/verify-email-change").param("token",link)).andExpect(status().isBadRequest());
            assertEquals(remaining,accounts.findById(account.getId()).orElseThrow().getEmail());
            assertTrue(accounts.findByEmail("email-ineligible@example.test").isEmpty());
        }
    }

    @Test
    void serviceUsageSnapshotsPricesAuditsCorrectionsAndHonoursBranchAndStayState() throws Exception {
        long[] fixture = stayFixture("Services API",1);
        long[] other = stayFixture("Services API other",1);
        long role=role("RECEPTIONIST");
        String staff=linkedBearer("service-staff-login@example.test",fixtureUser("service-staff@example.test","!",role,fixture[0]));
        String outsider=linkedBearer("service-other-login@example.test",fixtureUser("service-other@example.test","!",role,other[0]));
        registerAndVerify("service-guest@example.test");
        String guest=loginBearer("service-guest@example.test");
        long customer=jdbc.queryForObject("""
                SELECT c.id FROM hotel.customers c JOIN hotel.users u ON u.id=c.user_id WHERE u.email='service-guest@example.test'
                """,Long.class);
        long reservation=jdbc.queryForObject("""
                SELECT hotel.make_reservation(?,?,current_date,current_date+2,
                    jsonb_build_array(jsonb_build_object('room_type_id',?::bigint,'quantity',1)),?)
                """,Long.class,customer,fixture[0],fixture[1],UUID.randomUUID().toString());
        long service=jdbc.queryForObject("""
                INSERT INTO hotel.services(branch_id,category,name,service_group,current_price) VALUES(?,'Laundry','Laundry','LAUNDRY',25) RETURNING id
                """,Long.class,fixture[0]);
        String url="/api/reservations/"+reservation+"/services";
        String add="{\"serviceId\":"+service+",\"quantity\":2,\"note\":\"two items\"}";
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(add))
                .andExpect(status().isConflict());
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_IN' WHERE id=?",reservation);
        mvc.perform(post(url).header("Authorization",guest).contentType("application/json").content(add))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization",outsider).contentType("application/json").content(add))
                .andExpect(status().isForbidden());
        mvc.perform(get(url+"/catalogue").header("Authorization",staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(service));
        String body=mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(add))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.unitPrice").value(25))
                .andReturn().getResponse().getContentAsString();
        long usage=json.readTree(body).path("id").asLong();
        jdbc.update("UPDATE hotel.services SET current_price=99,active=false WHERE id=?",service);
        mvc.perform(post(url).header("Authorization",staff).contentType("application/json").content(add))
                .andExpect(status().isNotFound());
        mvc.perform(put(url+"/"+usage).header("Authorization",staff).contentType("application/json")
                .content("{\"quantity\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url+"/"+usage).header("Authorization",staff).contentType("application/json")
                .content("{\"quantity\":3,\"reason\":\"Correction\",\"note\":\"three items\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quantity").value(3))
                .andExpect(jsonPath("$.unitPrice").value(25));
        assertEquals(new java.math.BigDecimal("75.00"),jdbc.queryForObject(
                "SELECT quantity*unit_price FROM hotel.service_usages WHERE id=?",java.math.BigDecimal.class,usage));
        mvc.perform(post(url+"/"+usage+"/void").header("Authorization",staff).contentType("application/json")
                .content("{\"reason\":\"Customer did not use service\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.voidReason").value("Customer did not use service"));
        assertEquals(3,jdbc.queryForObject("SELECT count(*) FROM hotel.audit_logs WHERE entity_name='service_usages' AND entity_id=?",Integer.class,usage));
        mvc.perform(put(url+"/"+usage).header("Authorization",staff).contentType("application/json")
                .content("{\"quantity\":4,\"reason\":\"Correction\"}"))
                .andExpect(status().isConflict());
        jdbc.update("UPDATE hotel.reservations SET status='CHECKED_OUT' WHERE id=?",reservation);
        mvc.perform(post(url+"/"+usage+"/void").header("Authorization",staff).contentType("application/json")
                .content("{\"reason\":\"Correction\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get(url).header("Authorization",staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].unitPrice").value(25));
    }

    @Test
    void resendVerificationReplacesOldLinksWithoutActivatingOrUnlockingAccounts() throws Exception {
        Account pending = registered("resend-pending@example.test");
        String old = verificationToken(pending);
        mvc.perform(post("/api/v1/auth/resend-verification").contentType("application/json")
                .content("{\"email\":\"resend-pending@example.test\"}"))
                .andExpect(status().isOk());
        String fresh = verificationToken(pending);
        assertNotEquals(old, fresh);
        assertEquals("CHO_XAC_THUC", accounts.findById(pending.getId()).orElseThrow().getTrangThai());
        assertEquals(List.of("PENDING"), verifyOutbox(pending));
        mvc.perform(get("/api/v1/auth/verify").param("token", old)).andExpect(status().isBadRequest());
        long ttl = java.time.Duration.between(LocalDateTime.now(), jdbc.queryForObject(
                "SELECT ngay_het_han FROM hotel.verification_token WHERE token=?",
                java.sql.Timestamp.class, fresh).toLocalDateTime()).toSeconds();
        assertTrue(ttl >= 86300 && ttl <= 86400);
        mvc.perform(get("/api/v1/auth/verify").param("token", fresh)).andExpect(status().isOk());
        Account locked = registered("resend-locked@example.test");
        jdbc.update("UPDATE hotel.account SET trang_thai='BI_KHOA' WHERE id=?", locked.getId());
        String lockedToken = verificationToken(locked);
        for (String address : List.of("resend-locked@example.test", "resend-pending@example.test", "unknown-resend@example.test")) {
            mvc.perform(post("/api/v1/auth/resend-verification").contentType("application/json")
                    .content("{\"email\":\"" + address + "\"}"))
                    .andExpect(status().isOk());
        }
        assertEquals(lockedToken, verificationToken(locked));
        assertEquals("BI_KHOA", accounts.findById(locked.getId()).orElseThrow().getTrangThai());
    }

    @Test
    void unlockFencesAnExpiredFinalVerificationClaimAndQueuesAFreshDelivery() throws Exception {
        Account admin = account("final-lease-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        Account pending = registered("final-lease-pending@example.test");
        accountService.updateAccountStatus(pending.getId(), "BI_KHOA", session(admin));
        UUID old = verifyRow(pending);
        jdbc.update("""
                UPDATE hotel.account_email_outbox SET attempts=5, locked_until=clock_timestamp()-interval '1 second'
                WHERE id=?
                """, old);
        accountService.updateAccountStatus(pending.getId(), "DA_KICH_HOAT", session(admin));
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "PENDING"), verifyOutbox(pending));
        dispatcher.dispatchOnce();
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(pending));
        assertEquals(5, jdbc.queryForObject("SELECT attempts FROM hotel.account_email_outbox WHERE id=?", Integer.class, old));
        assertEquals(1, mailsTo("final-lease-pending@example.test"));
    }

    private Account registered(String email) throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("""
                {"hoTen":"Held","email":"%s","soDienThoai":"0901234567",
                 "matKhau":"SampleOnly123","nhapLaiMatKhau":"SampleOnly123"}
                """.formatted(email))).andExpect(status().isCreated());
        Account account = accounts.findByEmail(email).orElseThrow();
        // Legacy pending accounts still accept their existing verification links.
        jdbc.update("UPDATE hotel.account SET trang_thai='CHO_XAC_THUC' WHERE id=?", account.getId());
        UUID tokenId = UUID.randomUUID();
        jdbc.update("INSERT INTO hotel.verification_token(id,account_id,token,loai_token,ngay_het_han) VALUES(?, ?, ?, 'VERIFY_EMAIL', ?)",
                tokenId, account.getId(), UUID.randomUUID().toString(), LocalDateTime.now().plusHours(24));
        jdbc.update("INSERT INTO hotel.account_email_outbox(id,account_id,purpose,token_id,next_attempt_at) VALUES(?,?,'VERIFY_EMAIL',?,clock_timestamp())",
                UUID.randomUUID(), account.getId(), tokenId);
        return accounts.findById(account.getId()).orElseThrow();
    }

    private List<String> verifyOutbox(Account account) {
        return jdbc.queryForList("""
                SELECT status || coalesce(':' || last_error, '') FROM hotel.account_email_outbox
                WHERE account_id=? AND purpose='VERIFY_EMAIL' ORDER BY created_at, id
                """, String.class, account.getId());
    }

    private long mailsTo(String email) {
        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, atLeast(0)).send(message.capture());
        return message.getAllValues().stream().filter(m -> List.of(m.getTo()).contains(email)).count();
    }

    private String verificationToken(Account account) {
        return jdbc.queryForObject("SELECT token FROM hotel.verification_token WHERE account_id=? AND loai_token='VERIFY_EMAIL'",
                String.class, account.getId());
    }

    @Test
    void verificationEmailHeldByAnAdminLockIsSentAfterTheUnlock() throws Exception {
        Account admin = account("unlock-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");

        // Locked while the e-mail is queued; the worker runs during the lock; unlocked while the token is valid.
        Account held = registered("held-verify@example.test");
        String link = verificationToken(held);
        accountService.updateAccountStatus(held.getId(), "BI_KHOA", session(admin));
        dispatcher.dispatchOnce();
        assertEquals(0, mailsTo("held-verify@example.test"));
        assertEquals(1, verifyOutbox(held).size());
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED"), verifyOutbox(held));
        accountService.updateAccountStatus(held.getId(), "DA_KICH_HOAT", session(admin));
        assertEquals("CHO_XAC_THUC", accounts.findById(held.getId()).orElseThrow().getTrangThai());
        assertEquals(link, verificationToken(held), "the existing token is reused");
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "PENDING"), verifyOutbox(held), "a new row; the FAILED one stays");
        dispatcher.dispatchOnce();
        assertEquals(1, mailsTo("held-verify@example.test"));
        assertTrue(mailTo("held-verify@example.test", "auth/verify").contains(link));
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(held));
        assertEquals("CHO_XAC_THUC", accounts.findById(held.getId()).orElseThrow().getTrangThai(), "pending until the link is used");
        mvc.perform(get("/api/v1/auth/verify").param("token", link)).andExpect(status().isOk());
        assertEquals("DA_KICH_HOAT", accounts.findById(held.getId()).orElseThrow().getTrangThai());
        assertEquals(List.of(), verifyOutbox(held), "using the token removes its outbox rows");

        // Unlock fences the queued row and sends a fresh delivery once.
        Account paused = registered("paused-verify@example.test");
        accountService.updateAccountStatus(paused.getId(), "BI_KHOA", session(admin));
        accountService.updateAccountStatus(paused.getId(), "DA_KICH_HOAT", session(admin));
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "PENDING"), verifyOutbox(paused));
        dispatcher.dispatchOnce();
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(paused));
        assertEquals(1, mailsTo("paused-verify@example.test"));

        // Token expired at unlock: the account stays pending, nothing is queued or sent (OC-01.03 is backlog).
        Account expired = registered("expired-verify@example.test");
        String expiredLink = verificationToken(expired);
        accountService.updateAccountStatus(expired.getId(), "BI_KHOA", session(admin));
        dispatcher.dispatchOnce();
        jdbc.update("UPDATE hotel.verification_token SET ngay_het_han=? WHERE account_id=?",
                LocalDateTime.now().minusMinutes(1), expired.getId());
        accountService.updateAccountStatus(expired.getId(), "DA_KICH_HOAT", session(admin));
        assertEquals("CHO_XAC_THUC", accounts.findById(expired.getId()).orElseThrow().getTrangThai());
        assertEquals(expiredLink, verificationToken(expired));
        assertEquals(List.of("FAILED:ACCOUNT_LOCKED"), verifyOutbox(expired));
        dispatcher.dispatchOnce();
        assertEquals(0, mailsTo("expired-verify@example.test"));

        // Already sent before the lock: the unlock does not send it again.
        Account sent = registered("sent-verify@example.test");
        dispatcher.dispatchOnce();
        assertEquals(List.of("SENT"), verifyOutbox(sent));
        accountService.updateAccountStatus(sent.getId(), "BI_KHOA", session(admin));
        accountService.updateAccountStatus(sent.getId(), "DA_KICH_HOAT", session(admin));
        dispatcher.dispatchOnce();
        assertEquals(List.of("SENT"), verifyOutbox(sent));
        assertEquals(1, mailsTo("sent-verify@example.test"));
        assertEquals("CHO_XAC_THUC", accounts.findById(sent.getId()).orElseThrow().getTrangThai());
    }

    private UUID verifyRow(Account account) {
        return jdbc.queryForObject("SELECT id FROM hotel.account_email_outbox WHERE account_id=? AND purpose='VERIFY_EMAIL'",
                UUID.class, account.getId());
    }

    private void afterRender(java.util.function.BiConsumer<String, Object> hook) {
        ReflectionTestUtils.setField(dispatcher, "afterRender", hook);
    }

    @Test
    void unlockRacingTheWorkerNeverLosesTheVerificationEmail() throws Exception {
        Account admin = account("race-unlock-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT");
        java.util.function.BiConsumer<String, Object> none = (table, key) -> {};
        try {
            // 1. The unlock commits after the worker rendered "locked" and before it stored the result:
            //    the late FAILED is not stored, the worker renders again under the same claim and sends.
            Account first = registered("race-unlock-1@example.test");
            accountService.updateAccountStatus(first.getId(), "BI_KHOA", session(admin));
            UUID firstRow = verifyRow(first);
            boolean[] unlocked = {false};
            afterRender((table, key) -> {
                if (firstRow.equals(key) && !unlocked[0]) {
                    unlocked[0] = true;
                    accountService.updateAccountStatus(first.getId(), "DA_KICH_HOAT", session(admin));
                }
            });
            dispatcher.dispatchOnce();
            afterRender(none);
            assertTrue(unlocked[0]);
            assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(first));
            assertEquals(1, mailsTo("race-unlock-1@example.test"));
            assertTrue(mailTo("race-unlock-1@example.test", "auth/verify").contains(verificationToken(first)));
            assertEquals("CHO_XAC_THUC", accounts.findById(first.getId()).orElseThrow().getTrangThai());

            // 2. The worker's result waits for the account row held by an unlock in progress, then sees it.
            Account second = registered("race-unlock-2@example.test");
            accountService.updateAccountStatus(second.getId(), "BI_KHOA", session(admin));
            UUID secondRow = verifyRow(second);
            var rendered = new CountDownLatch(1);
            var proceed = new CountDownLatch(1);
            var inUnlock = new CountDownLatch(1);
            var commit = new CountDownLatch(1);
            afterRender((table, key) -> {
                if (secondRow.equals(key) && rendered.getCount() > 0) {
                    rendered.countDown();
                    try {
                        assertTrue(proceed.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
            });
            var pool = Executors.newFixedThreadPool(2);
            try {
                var worker = pool.submit(() -> dispatcher.dispatchOnce());
                assertTrue(rendered.await(10, TimeUnit.SECONDS));
                var unlock = pool.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactions)
                        .execute(status -> {
                            accountService.updateAccountStatus(second.getId(), "DA_KICH_HOAT", session(admin));
                            inUnlock.countDown();
                            try {
                                assertTrue(commit.await(10, TimeUnit.SECONDS));
                            } catch (InterruptedException ex) {
                                throw new IllegalStateException(ex);
                            }
                            return null;
                        }));
                assertTrue(inUnlock.await(10, TimeUnit.SECONDS));
                proceed.countDown();
                waitUntil("the worker did not wait for the account row", """
                        SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock'
                        """);
                commit.countDown();
                unlock.get(10, TimeUnit.SECONDS);
                worker.get(10, TimeUnit.SECONDS);
            } finally {
                proceed.countDown();
                commit.countDown();
                pool.shutdownNow();
                afterRender(none);
            }
            assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(second));
            assertEquals(1, mailsTo("race-unlock-2@example.test"));
            assertEquals("CHO_XAC_THUC", accounts.findById(second.getId()).orElseThrow().getTrangThai());

            // 3. Reverse order: the worker stores FAILED while the unlock waits; the unlock then sees it and
            //    queues the e-mail again with the same token.
            Account third = registered("race-unlock-3@example.test");
            String link = verificationToken(third);
            accountService.updateAccountStatus(third.getId(), "BI_KHOA", session(admin));
            whileAdminLockIsHeld(() -> accountService.updateAccountStatus(third.getId(), "DA_KICH_HOAT", session(admin)),
                    () -> {
                        dispatcher.dispatchOnce();
                        assertEquals(List.of("FAILED:ACCOUNT_LOCKED"), verifyOutbox(third));
                    });
            assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "PENDING"), verifyOutbox(third));
            dispatcher.dispatchOnce();
            assertEquals(List.of("FAILED:ACCOUNT_LOCKED", "SENT"), verifyOutbox(third));
            assertEquals(1, mailsTo("race-unlock-3@example.test"));
            assertTrue(mailTo("race-unlock-3@example.test", "auth/verify").contains(link));
            assertEquals("CHO_XAC_THUC", accounts.findById(third.getId()).orElseThrow().getTrangThai());
            assertEquals(link, verificationToken(third));
        } finally {
            afterRender(none);
        }
    }

    // ---- A stored hold stays replayable after the stay-length limit is lowered ----
    @Test
    void holdReplayIsKeptWhenTheStayLimitIsLoweredAndOnlyNewHoldsAreLimited() throws Exception {
        long type = stayFixture("Lowered limit", 2)[1];
        registerAndVerify("lowered-limit@example.test");
        String token = loginBearer("lowered-limit@example.test");
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(2);
        String body = "{\"maLoaiPhong\":\"hotel:%d\",\"soLuongPhong\":1,\"ngayNhan\":\"%s\",\"ngayTra\":\"%s\",\"soKhach\":1}";
        java.util.function.IntFunction<String> nights = n -> body.formatted(type, start, start.plusDays(n));
        java.util.function.BiFunction<String, String, org.springframework.test.web.servlet.ResultActions> hold = (key, content) -> {
            try {
                return mvc.perform(post("/api/v1/bookings/hold").header("Authorization", token).header("Idempotency-Key", key)
                        .contentType("application/json").content(content));
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        };
        String reservations = """
                SELECT count(*) FROM hotel.reservations r JOIN hotel.reservation_details d ON d.reservation_id=r.id
                WHERE d.room_type_id=?
                """;
        String holdRequests = """
                SELECT count(*) FROM hotel.booking_hold_requests h
                JOIN hotel.reservation_details d ON d.reservation_id=h.reservation_id WHERE d.room_type_id=?
                """;
        var policy = applicationContext.getBean(com.Hotel.Module_DatPhong.service.StayLengthPolicy.class);
        Object original = ReflectionTestUtils.getField(policy, "maxNights");
        try {
            // Created under the old limit (90 nights).
            String key = UUID.randomUUID().toString();
            String code = hold.apply(key, nights.apply(60)).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            assertEquals(1, jdbc.queryForObject(reservations, Integer.class, type));
            assertEquals(1, jdbc.queryForObject(holdRequests, Integer.class, type));

            ReflectionTestUtils.setField(policy, "maxNights", 30);
            // Same customer, key and payload: the stored code, although 60 nights now exceeds the limit.
            hold.apply(key, nights.apply(60)).andExpect(status().isCreated()).andExpect(content().string(code));
            // Same key, other payload: 409 whether the other payload fits the new limit or not.
            hold.apply(key, nights.apply(10)).andExpect(status().isConflict())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("Idempotency-Key")));
            hold.apply(key, nights.apply(61)).andExpect(status().isConflict())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("Idempotency-Key")));
            assertEquals(1, jdbc.queryForObject(reservations, Integer.class, type));
            assertEquals(1, jdbc.queryForObject(holdRequests, Integer.class, type));

            // A new hold is limited before pricing, inventory and any write; its key is not stored.
            String fresh = UUID.randomUUID().toString();
            hold.apply(fresh, nights.apply(31)).andExpect(status().isBadRequest())
                    .andExpect(content().string(org.hamcrest.Matchers.startsWith("STAY_TOO_LONG")));
            assertEquals(1, jdbc.queryForObject(reservations, Integer.class, type));
            assertEquals(1, jdbc.queryForObject(holdRequests, Integer.class, type));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.booking_hold_requests WHERE request_id=?::uuid",
                    Integer.class, fresh));
            String second = hold.apply(fresh, nights.apply(30)).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            assertNotEquals(code, second);
            assertEquals(2, jdbc.queryForObject(reservations, Integer.class, type));
            assertEquals(2, jdbc.queryForObject(holdRequests, Integer.class, type));
            assertEquals(60, jdbc.queryForObject("SELECT check_out - check_in FROM hotel.reservations WHERE code=?",
                    Integer.class, code));
        } finally {
            ReflectionTestUtils.setField(policy, "maxNights", original);
        }
    }
@Test
    void changePasswordChecksCurrentPasswordRevokesSessionsAndResetLinks() throws Exception {
        String email = "compat-profile-change@example.test";
        registerAndVerify(email);
        String before = loginBearer(email);
        Account account = accounts.findByEmail(email).orElseThrow();
        auth.forgotPassword(email);
        assertTrue(jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",
                Integer.class, account.getId()) > 0);

        mvc.perform(put("/api/v1/accounts/me/password").header("Authorization", before).contentType("application/json")
                .content("{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"ChangedPass123\",\"nhapLaiMatKhauMoi\":\"ChangedPass123\"}"))
                .andExpect(status().isOk());
        Account changed = accounts.findById(account.getId()).orElseThrow();
        assertEquals(account.getTokenVersion() + 1, changed.getTokenVersion());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=? AND loai_token='RESET_PASSWORD'",
                Integer.class, account.getId()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=? AND purpose='PASSWORD_CHANGED'",
                Integer.class, account.getId()));
        mvc.perform(get("/api/v1/accounts/me").header("Authorization", before)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"matKhau\":\"SampleOnly123\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"matKhau\":\"ChangedPass123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.token").isNotEmpty());
    }

    @Test
    void changePasswordRejectsBadInputAndCountsIncorrectCurrentPasswords() throws Exception {
        String email = "compat-profile-invalid@example.test";
        registerAndVerify(email);
        String token = loginBearer(email);
        Account original = accounts.findByEmail(email).orElseThrow();
        String url = "/api/v1/accounts/me/password";
        for (String invalid : List.of(
                "{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"short1\",\"nhapLaiMatKhauMoi\":\"short1\"}",
                "{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"OnlyLetters\",\"nhapLaiMatKhauMoi\":\"OnlyLetters\"}",
                "{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"Mismatch123\"}",
                "{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"SampleOnly123\",\"nhapLaiMatKhauMoi\":\"SampleOnly123\"}")) {
            mvc.perform(put(url).header("Authorization", token).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        for (int attempt = 1; attempt <= 5; attempt++) {
            mvc.perform(put(url).header("Authorization", token).contentType("application/json")
                    .content("{\"matKhauHienTai\":\"Incorrect123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"NewPass123\"}"))
                    .andExpect(status().isBadRequest());
            assertEquals(attempt, accounts.findById(original.getId()).orElseThrow().getSoLanDangNhapSai());
        }
        Account after = accounts.findById(original.getId()).orElseThrow();
        assertNotNull(after.getThoiGianKhoa());
        assertEquals(original.getMatKhau(), after.getMatKhau());
        assertEquals(original.getTokenVersion(), after.getTokenVersion());
        mvc.perform(put(url).header("Authorization", token).contentType("application/json")
                .content("{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"NewPass123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void changePasswordRequiresAuthenticationAndRejectsRevokedSessionUnderLock() throws Exception {
        mvc.perform(put("/api/v1/accounts/me/password").contentType("application/json")
                .content("{\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"NewPass123\"}"))
                .andExpect(status().isForbidden());
        String email = "compat-profile-revoked@example.test";
        registerAndVerify(email);
        String bearer = loginBearer(email);
        var session = jwt.readSession(bearer.substring(7));
        Account original = accounts.findByEmail(email).orElseThrow();
        jdbc.update("UPDATE hotel.account SET token_version=token_version+1 WHERE id=?", original.getId());
        assertThrows(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class, () ->
                auth.changePassword(session, new com.Hotel.Module_TaiKhoan.dto.ChangePasswordRequestDTO(
                        "SampleOnly123", "NewPass123", "NewPass123")));
        assertEquals(original.getMatKhau(), accounts.findById(original.getId()).orElseThrow().getMatKhau());
    }

    @Test
    void changePasswordCannotChangeAnotherAccountOrAnAccountWithoutLocalPassword() throws Exception {
        registerAndVerify("compat-profile-owner@example.test");
        registerAndVerify("compat-profile-other@example.test");
        String before = loginBearer("compat-profile-owner@example.test");
        Account other = accounts.findByEmail("compat-profile-other@example.test").orElseThrow();
        mvc.perform(put("/api/v1/accounts/me/password").header("Authorization", before).contentType("application/json")
                .content("{\"email\":\"compat-profile-other@example.test\",\"matKhauHienTai\":\"SampleOnly123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"NewPass123\"}"))
                .andExpect(status().isOk());
        assertEquals(other.getMatKhau(), accounts.findById(other.getId()).orElseThrow().getMatKhau());
        Account google = account("compat-profile-google@example.test", "ROLE_USER", "DA_KICH_HOAT");
        mvc.perform(put("/api/v1/accounts/me/password").header("Authorization", bearer(google)).contentType("application/json")
                .content("{\"matKhauHienTai\":\"Anything123\",\"matKhauMoi\":\"NewPass123\",\"nhapLaiMatKhauMoi\":\"NewPass123\"}"))
                .andExpect(status().isBadRequest());
    }


    @Test
    void historyRoomPaymentsAreScopedFilteredAndPaginated() throws Exception {
        long[] fixture=stayFixture("History Branch",6);
        String email="compat-history-owner@example.test";
        registerAndVerify(email); registerAndVerify("compat-history-other@example.test");
        String bearer=loginBearer(email);
        LocalDate from=LocalDate.now().plusDays(20);
        var codes=new java.util.ArrayList<String>();
        for(int i=0;i<5;i++) codes.add(canonical.hold(new BookingRequestDTO("hotel:"+fixture[1],1,from,from.plusDays(2),"",2),email,UUID.randomUUID()));
        for(int i=1;i<5;i++) {
            long rid=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,codes.get(i));
            jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED' WHERE id=?",rid);
            if(i==1) continue;
            java.math.BigDecimal total=jdbc.queryForObject("SELECT quoted_total FROM hotel.reservations WHERE id=?",java.math.BigDecimal.class,rid);
            java.math.BigDecimal amount=i==3?total.divide(java.math.BigDecimal.valueOf(2)):total;
            long payment=jdbc.queryForObject("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key,paid_at) VALUES(?,?,'CASH','PAID',?,now()) RETURNING id",Long.class,rid,amount,"history:"+UUID.randomUUID());
            if(i==4) {
                for(int part=0;part<2;part++) jdbc.update("INSERT INTO hotel.refunds(payment_id,reservation_id,amount,status,idempotency_key,completed_at) VALUES(?,?,?,'DONE',?,now())",payment,rid,total.divide(java.math.BigDecimal.valueOf(2)),"history-refund:"+UUID.randomUUID());
            }
        }
        var result=mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(5)).andReturn();
        var body=json.readTree(result.getResponse().getContentAsString());
        var states=new java.util.HashSet<String>();
        for(var item:body.path("items")) { states.add(item.path("paymentStatus").asText()); assertTrue(item.path("remainingAmount").decimalValue().signum()>=0); }
        assertEquals(java.util.Set.of("PENDING","UNPAID","PAID","PARTIAL","REFUNDED"),states);
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer).param("paymentStatus","PAID"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].code").value(codes.get(2)));
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer).param("search",codes.get(3)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].paymentStatus").value("PARTIAL"));
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer).param("size","2").param("page","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(5)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",loginBearer("compat-history-other@example.test")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/bookings/history")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer).param("size","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",bearer).param("paymentStatus","FAKE")).andExpect(status().isBadRequest());
    }

    @Test
    void historyExpiredHoldsStayVisibleAndDoNotClaimPaymentIsDue() throws Exception {
        long[] fixture=stayFixture("Expired History",1);
        String email="compat-history-expired@example.test";registerAndVerify(email);
        LocalDate from=LocalDate.now().plusDays(30);
        String code=canonical.hold(new BookingRequestDTO("hotel:"+fixture[1],1,from,from.plusDays(1),"",1),email,UUID.randomUUID());
        jdbc.update("UPDATE hotel.reservations SET hold_expires_at=now()-interval '1 minute' WHERE code=?",code);
        mvc.perform(get("/api/v1/bookings/history").header("Authorization",loginBearer(email)).param("status","EXPIRED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].reservationStatus").value("EXPIRED"))
            .andExpect(jsonPath("$.items[0].paymentStatus").value("NOT_DUE")).andExpect(jsonPath("$.items[0].remainingAmount").value(0));
    }

    @Test
    void historyServiceRequestsPersistAndCancellationPreservesHistory() throws Exception {
        long[] fixture=stayFixture("Service History",1);
        registerAndVerify("compat-history-service@example.test");registerAndVerify("compat-history-service-other@example.test");
        String owner=loginBearer("compat-history-service@example.test"),other=loginBearer("compat-history-service-other@example.test");
        String request="{\"amenityId\":\"pool\",\"branchId\":"+fixture[0]+",\"date\":\""+LocalDate.now().plusDays(5)+"\",\"time\":\"15:00\",\"guests\":3,\"note\":\"Family visit\"}";
        var created=mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",owner).contentType("application/json").content(request))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.paymentStatus").value("NOT_REQUESTED")).andExpect(jsonPath("$.paidAmount").doesNotExist()).andReturn();
        String id=json.readTree(created.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",owner).contentType("application/json").content(request)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",other)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(post("/api/v1/amenity-bookings/"+id+"/cancel").header("Authorization",other)).andExpect(status().isBadRequest());
        for(int retry=0;retry<2;retry++) mvc.perform(post("/api/v1/amenity-bookings/"+id+"/cancel").header("Authorization",owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",owner).param("status","CANCELLED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",owner).contentType("application/json").content(request)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",owner).param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void amenityRequestsAreReviewedWithinStaffBranchAndVisibleToGuest() throws Exception {
        long[] branch=stayFixture("Amenity Review",1);
        long[] elsewhere=stayFixture("Amenity Elsewhere",1);
        registerAndVerify("amenity-review-guest@example.test");
        String guest=loginBearer("amenity-review-guest@example.test");
        String reception=linkedBearer("amenity-review-reception@example.test",
            fixtureUser("amenity-review-reception@example.test","!",role("RECEPTIONIST"),branch[0]));
        String other=linkedBearer("amenity-review-other@example.test",
            fixtureUser("amenity-review-other@example.test","!",role("RECEPTIONIST"),elsewhere[0]));
        String admin=linkedBearer("amenity-review-admin@example.test",
            fixtureUser("amenity-review-admin@example.test","!",role("ADMIN"),null));
        String request="{\"amenityId\":\"pool\",\"branchId\":"+branch[0]+",\"date\":\""+LocalDate.now().plusDays(5)+"\",\"time\":\"15:00\",\"guests\":2}";
        var result=mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",guest)
            .contentType("application/json").content(request)).andExpect(status().isCreated()).andReturn();
        String id=json.readTree(result.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(get("/api/v1/amenity-bookings/staff").header("Authorization",guest)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/amenity-bookings/staff").header("Authorization",other)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/amenity-bookings/staff").header("Authorization",admin).param("status","PENDING"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].booking.id").value(id));
        String confirm="{\"action\":\"CONFIRM\",\"note\":\"See you soon\"}";
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+id+"/decision").header("Authorization",other)
            .contentType("application/json").content(confirm)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+id+"/decision").header("Authorization",reception)
            .contentType("application/json").content(confirm)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",guest).param("status","CONFIRMED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].decisionNote").value("See you soon"));
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+id+"/decision").header("Authorization",reception)
            .contentType("application/json").content(confirm)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+id+"/decision").header("Authorization",reception)
            .contentType("application/json").content("{\"action\":\"COMPLETE\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        result=mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",guest)
            .contentType("application/json").content(request.replace("pool","bar"))).andExpect(status().isCreated()).andReturn();
        String rejected=json.readTree(result.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+rejected+"/decision").header("Authorization",reception)
            .contentType("application/json").content("{\"action\":\"REJECT\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/amenity-bookings/staff/"+rejected+"/decision").header("Authorization",reception)
            .contentType("application/json").content("{\"action\":\"REJECT\",\"note\":\"Fully booked\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",guest).param("status","REJECTED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].decisionNote").value("Fully booked"));
    }

    @Test
    void historyServiceInputAndIdentityAreValidated() throws Exception {
        long[] fixture=stayFixture("Service Validation",1);
        registerAndVerify("compat-history-validation@example.test");String token=loginBearer("compat-history-validation@example.test");
        String valid="{\"amenityId\":\"restaurant\",\"branchId\":"+fixture[0]+",\"date\":\""+LocalDate.now().plusDays(5)+"\",\"time\":\"15:00\",\"guests\":2}";
        mvc.perform(post("/api/v1/amenity-bookings").contentType("application/json").content(valid)).andExpect(status().isForbidden());
        for(String invalid:List.of(valid.replace("restaurant","unknown"),valid.replace("\"guests\":2","\"guests\":0"),
                valid.replace(LocalDate.now().plusDays(5).toString(),LocalDate.now().minusDays(1).toString()),
                valid.replace("\"branchId\":"+fixture[0],"\"branchId\":999999999"))) {
            mvc.perform(post("/api/v1/amenity-bookings").header("Authorization",token).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/amenity-bookings/mine").header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/amenity-bookings/options").header("Authorization",token)).andExpect(status().isOk());
    }


    private UUID registerRoleRequest(String email, String role, Long branch) throws Exception {
        var body=json.createObjectNode().put("hoTen","Role applicant").put("email",email)
            .put("soDienThoai","0901234567").put("matKhau","SampleOnly123")
            .put("nhapLaiMatKhau","SampleOnly123").put("role",role).put("reason","Bộ phận khách sạn, đề nghị cấp quyền");
        if (branch!=null) body.put("branchId",branch);
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content(body.toString()))
            .andExpect(status().isCreated());
        return accounts.findByEmail(email).orElseThrow().getId();
    }
    private void verifyRoleRequest(UUID id) throws Exception {
        assertEquals("DA_KICH_HOAT", accounts.findById(id).orElseThrow().getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?", Integer.class, id));
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder roleLogin(String email, String role) {
        return post("/api/v1/auth/login").contentType("application/json").content(
            "{\"email\":\""+email+"\",\"matKhau\":\"SampleOnly123\",\"role\":\""+role+"\"}");
    }
    @Test
    void roleRegistrationApprovesRealStaffAndAdminWithoutEmailVerification() throws Exception {
        long branch=stayFixture("role-approval",0)[0];
        String admin=bearer(account("compat-role-reviewer@example.test","ROLE_ADMIN","DA_KICH_HOAT"));
        for (String role:List.of("RECEPTIONIST","MANAGER","HOUSEKEEPING","ADMIN")) {
            String email="role-approved-"+role.toLowerCase()+"@example.test";
            UUID id=registerRoleRequest(email,role,"ADMIN".equals(role)?null:branch);
            assertEquals("ROLE_APPLICANT",accounts.findById(id).orElseThrow().getVaiTro());
            verifyRoleRequest(id);
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.account_user_links WHERE account_id=?",Integer.class,id));
            mvc.perform(roleLogin(email,role)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REGISTRATION_PENDING")).andExpect(jsonPath("$.data.token").doesNotExist());
            // An applicant cannot use an independently issued JWT to bypass pending approval.
            mvc.perform(get("/api/v1/accounts/me").header("Authorization",bearer(accounts.findById(id).orElseThrow())))
                .andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",admin)
                .contentType("application/json").content("{\"approve\":true,\"note\":\"Đã kiểm tra công tác\"}"))
                .andExpect(status().isOk());
            mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",admin)
                .contentType("application/json").content("{\"approve\":true}")).andExpect(status().isConflict());
            var response=mvc.perform(roleLogin(email,role)).andExpect(status().isOk()).andReturn();
            String token="Bearer "+json.readTree(response.getResponse().getContentAsString()).path("data").path("token").asText();
            var profile=mvc.perform(get("/api/v1/accounts/me").header("Authorization",token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hotelRole").value(role));
            if (!"ADMIN".equals(role)) profile.andExpect(jsonPath("$.data.branchId").value(branch));
            mvc.perform(get("/api/v1/admin/role-requests").header("Authorization",token))
                .andExpect("ADMIN".equals(role)?status().isOk():status().isForbidden());
            mvc.perform(get("/api/v1/admin/accounts").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[?(@.email == \'"+email+"\')].hotelRole").value(org.hamcrest.Matchers.hasItem(role)));
            mvc.perform(roleLogin(email,"GUEST")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LOGIN_ROLE_MISMATCH"));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.account_audit_logs WHERE target_account_id=? AND action='ROLE_REGISTRATION_APPROVED'",Integer.class,id));
        }
    }

    @Test
    void adminCanApproveLegacyStaffStillWaitingForEmailVerification() throws Exception {
        long branch = stayFixture("legacy-staff-approval", 0)[0];
        UUID id = registerRoleRequest("legacy-staff-approval@example.test", "RECEPTIONIST", branch);
        jdbc.update("UPDATE hotel.account SET trang_thai='CHO_XAC_THUC' WHERE id=?", id);
        UUID tokenId = UUID.randomUUID();
        jdbc.update("INSERT INTO hotel.verification_token(id,account_id,token,loai_token,ngay_het_han) VALUES(?, ?, ?, 'VERIFY_EMAIL', ?)",
                tokenId, id, UUID.randomUUID().toString(), LocalDateTime.now().plusHours(24));
        jdbc.update("INSERT INTO hotel.account_email_outbox(id,account_id,purpose,token_id,next_attempt_at) VALUES(?,?,'VERIFY_EMAIL',?,clock_timestamp())",
                UUID.randomUUID(), id, tokenId);
        String admin = bearer(account("legacy-staff-approval-admin@example.test", "ROLE_ADMIN", "DA_KICH_HOAT"));
        mvc.perform(post("/api/v1/admin/role-requests/" + id + "/review").header("Authorization", admin)
                .contentType("application/json").content("{\"approve\":true}"))
                .andExpect(status().isOk());
        assertEquals("DA_KICH_HOAT", accounts.findById(id).orElseThrow().getTrangThai());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.verification_token WHERE account_id=?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM hotel.account_email_outbox WHERE account_id=?", Integer.class, id));
        mvc.perform(roleLogin("legacy-staff-approval@example.test", "RECEPTIONIST")).andExpect(status().isOk());
    }
    @Test
    void roleRegistrationGuestChoiceAndWrongRoleDoNotIssueTokens() throws Exception {
        registerAndVerify("compat-role-guest@example.test");
        mvc.perform(roleLogin("compat-role-guest@example.test","GUEST")).andExpect(status().isOk());
        mvc.perform(roleLogin("compat-role-guest@example.test","ADMIN")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("LOGIN_ROLE_MISMATCH")).andExpect(jsonPath("$.data.token").doesNotExist());
        mvc.perform(roleLogin("compat-role-guest@example.test","ROOT")).andExpect(status().isBadRequest());
        // Wrong credentials must be rejected before reporting a role mismatch.
        mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content("{\"email\":\"compat-role-guest@example.test\",\"matKhau\":\"WrongOnly123\",\"role\":\"ADMIN\"}"))
            .andExpect(status().isBadRequest());
        assertEquals(1,accounts.findByEmail("compat-role-guest@example.test").orElseThrow().getSoLanDangNhapSai());
    }
    @Test
    void roleRegistrationRejectsAndRestrictsReview() throws Exception {
        long branch=stayFixture("role-reject",0)[0];
        UUID id=registerRoleRequest("compat-role-rejected@example.test","RECEPTIONIST",branch);
        verifyRoleRequest(id);
        registerAndVerify("compat-role-review-guest@example.test");
        String guest=loginBearer("compat-role-review-guest@example.test");
        mvc.perform(get("/api/v1/admin/role-requests").header("Authorization",guest)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",guest)
            .contentType("application/json").content("{\"approve\":true}")).andExpect(status().isForbidden());
        String admin=bearer(account("compat-role-reject-admin@example.test","ROLE_ADMIN","DA_KICH_HOAT"));
        mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",admin)
            .contentType("application/json").content("{\"approve\":false}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",admin)
            .contentType("application/json").content("{\"approve\":false,\"note\":\"Thông tin công tác chưa hợp lệ\"}"))
            .andExpect(status().isOk());
        mvc.perform(roleLogin("compat-role-rejected@example.test","RECEPTIONIST")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("REGISTRATION_REJECTED"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM hotel.account_user_links WHERE account_id=?",Integer.class,id));
    }
    @Test
    void roleRegistrationValidatesBranchAndRollsBackConflictingHotelIdentity() throws Exception {
        long branch=stayFixture("role-branch",0)[0];
        String base="{\"hoTen\":\"A\",\"email\":\"compat-role-invalid@example.test\",\"soDienThoai\":\"0901234567\",\"matKhau\":\"SampleOnly123\",\"nhapLaiMatKhau\":\"SampleOnly123\",";
        for (String fields:List.of("\"role\":\"ADMIN\"","\"role\":\"RECEPTIONIST\",\"reason\":\"work\"",
            "\"role\":\"ADMIN\",\"branchId\":"+branch+",\"reason\":\"work\"","\"role\":\"ROOT\",\"reason\":\"work\"")) {
            mvc.perform(post("/api/v1/auth/register").contentType("application/json").content(base+fields+"}"))
                .andExpect(status().isBadRequest());
        }
        assertFalse(accounts.existsByEmail("compat-role-invalid@example.test"));
        UUID id=registerRoleRequest("compat-role-conflict@example.test","MANAGER",branch);verifyRoleRequest(id);
        fixtureUser("compat-role-conflict@example.test","!",role("MANAGER"),branch);
        String admin=bearer(account("compat-role-conflict-admin@example.test","ROLE_ADMIN","DA_KICH_HOAT"));
        mvc.perform(post("/api/v1/admin/role-requests/"+id+"/review").header("Authorization",admin)
            .contentType("application/json").content("{\"approve\":true}")).andExpect(status().isConflict());
        assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM hotel.role_registration_requests WHERE account_id=?",String.class,id));
        assertEquals("ROLE_APPLICANT",accounts.findById(id).orElseThrow().getVaiTro());
    }


    @Test
    void guestReviewsRequireCompletedOwnedStayAndManagerScope() throws Exception {
        var reviewSettings=applicationContext.getBean(com.Hotel.Module_DanhGia.config.ReviewPolicySettings.class);
        var savedLimit=reviewSettings.getMaxCommentCharacters();
        var savedTerms=reviewSettings.getForbiddenTerms();
        reviewSettings.setMaxCommentCharacters(500);
        reviewSettings.setForbiddenTerms(List.of("blocked-review-test-term"));
        try {
        long[] branch=stayFixture("Review Branch",3);
        long[] other=stayFixture("Other Review Branch",1);
        String email="compat-review-owner@example.test";
        registerAndVerify(email); registerAndVerify("compat-review-stranger@example.test");
        String token=loginBearer(email), stranger=loginBearer("compat-review-stranger@example.test");
        LocalDate from=LocalDate.now().plusDays(12);
        String code=canonical.hold(new BookingRequestDTO("hotel:"+branch[1],1,from,from.plusDays(1),"",2),email,UUID.randomUUID());
        long id=jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?",Long.class,code);
        String path="/api/v1/reviews/reservations/"+id;
        String payload="{\"rating\":5,\"comment\":\"  Phong sach, nhan vien tot  \"}";
        mvc.perform(post(path).contentType("application/json").content(payload)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization",stranger).contentType("application/json").content(payload))
            .andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization",token).contentType("application/json").content(payload))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STAY_NOT_COMPLETED"));
        jdbc.update("UPDATE hotel.reservations SET check_in=current_date-3,check_out=current_date-1,status='CHECKED_OUT' WHERE id=?",id);
        mvc.perform(post(path).header("Authorization",token).contentType("application/json").content("{\"rating\":0}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization",token).contentType("application/json")
                .content("{\"rating\":5,\"comment\":\""+ "x".repeat(501)+"\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization",token).contentType("application/json").content(payload))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.rating").value(5))
            .andExpect(jsonPath("$.comment").value("Phong sach, nhan vien tot"));
        mvc.perform(post(path).header("Authorization",token).contentType("application/json").content(payload))
            .andExpect(status().isCreated());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM hotel.reviews WHERE reservation_id=?",Integer.class,id));
        mvc.perform(post(path).header("Authorization",token).contentType("application/json").content("{\"rating\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_REVIEWED"));
        mvc.perform(get("/api/v1/reviews/mine").header("Authorization",token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].code").value(code));
        mvc.perform(get("/api/v1/reviews/mine").header("Authorization",stranger))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/reviews").header("Authorization",token)).andExpect(status().isForbidden());
        long managerRole=role("MANAGER");
        String hash=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("fixture-only");
        String manager=linkedBearer("compat-review-manager@example.test",fixtureUser("compat-review-manager@example.test",hash,managerRole,branch[0]));
        String otherManager=linkedBearer("compat-review-other-manager@example.test",fixtureUser("compat-review-other-manager@example.test",hash,managerRole,other[0]));
        mvc.perform(get("/api/v1/reviews").header("Authorization",manager))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/reviews").header("Authorization",otherManager))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        var admin=account("compat-review-admin@example.test","ROLE_ADMIN","DA_KICH_HOAT");
        mvc.perform(get("/api/v1/reviews").header("Authorization",bearer(admin)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code=='"+code+"')]").exists());
        } finally {
            reviewSettings.setMaxCommentCharacters(savedLimit);
            reviewSettings.setForbiddenTerms(savedTerms);
        }
    }


    @Test
    void upgradesOriginalTeamV39AndBootstrapsFreshDeveloperDatabaseWithoutLosingData() throws Exception {
        try (var connection=PG.getPostgresDatabase().getConnection(); var statement=connection.createStatement()) {
            statement.execute("CREATE DATABASE su_hotel_dev_test");
            statement.execute("CREATE DATABASE su_hotel_dev");
        }
        var source=new org.postgresql.ds.PGSimpleDataSource();
        source.setURL(PG.getJdbcUrl("postgres","su_hotel_dev_test"));
        var old=org.flywaydb.core.Flyway.configure().dataSource(source).schemas("hotel").target("39").load();
        old.migrate();
        var local=new org.springframework.jdbc.core.JdbcTemplate(source);
        assertEquals("39",old.info().current().getVersion().getVersion());
        assertNull(local.queryForObject("SELECT to_regclass('hotel.amenity_bookings')",String.class));
        assertNull(local.queryForObject("SELECT to_regclass('hotel.role_registration_requests')",String.class));
        var teamHistory=local.queryForList("SELECT version,script,checksum FROM hotel.flyway_schema_history WHERE success ORDER BY installed_rank");
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var seed=new com.Hotel.config.LocalDevelopmentSeed(local,new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(),"DemoHotel123");
        tx.executeWithoutResult(status->seed.run(null));
        var hash=local.queryForObject("SELECT mat_khau FROM hotel.account WHERE email='khach@example.com'",String.class);
        long rooms=local.queryForObject("SELECT count(*) FROM hotel.rooms",Long.class);
        long accountCount=local.queryForObject("SELECT count(*) FROM hotel.account",Long.class);
        var migrated=org.flywaydb.core.Flyway.configure().dataSource(source).schemas("hotel").load();
        migrated.migrate();migrated.validate();
        assertEquals(teamHistory,local.queryForList("SELECT version,script,checksum FROM hotel.flyway_schema_history WHERE success AND (version IS NULL OR version::numeric<=39) ORDER BY installed_rank"));
        assertNotNull(local.queryForObject("SELECT to_regclass('hotel.amenity_bookings')",String.class));
        assertNotNull(local.queryForObject("SELECT to_regclass('hotel.role_registration_requests')",String.class));
        assertEquals("43",migrated.info().current().getVersion().getVersion());
        assertEquals(rooms,local.queryForObject("SELECT count(*) FROM hotel.rooms",Long.class));
        assertEquals(accountCount,local.queryForObject("SELECT count(*) FROM hotel.account",Long.class));
        tx.executeWithoutResult(status->seed.run(null));
        assertEquals(hash,local.queryForObject("SELECT mat_khau FROM hotel.account WHERE email='khach@example.com'",String.class));
        assertEquals(accountCount,local.queryForObject("SELECT count(*) FROM hotel.account",Long.class));

        var fresh=new org.postgresql.ds.PGSimpleDataSource();
        fresh.setURL(PG.getJdbcUrl("postgres","su_hotel_dev"));
        org.flywaydb.core.Flyway.configure().dataSource(fresh).schemas("hotel").load().migrate();
        var freshJdbc=new org.springframework.jdbc.core.JdbcTemplate(fresh);
        var freshTx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(fresh));
        var freshSeed=new com.Hotel.config.LocalDevelopmentSeed(freshJdbc,new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(),"DemoHotel123");
        freshTx.executeWithoutResult(status->freshSeed.run(null));
        assertEquals(5L,freshJdbc.queryForObject("SELECT count(*) FROM hotel.account",Long.class));
        assertEquals(3L,freshJdbc.queryForObject("SELECT count(*) FROM hotel.branches",Long.class));
        assertEquals(180L,freshJdbc.queryForObject("SELECT count(*) FROM hotel.rooms",Long.class));
        assertEquals(5L,freshJdbc.queryForObject("SELECT count(DISTINCT floor) FROM hotel.rooms",Long.class));
        assertEquals(java.util.List.of(60L,60L,60L),freshJdbc.queryForList("SELECT count(*) FROM hotel.rooms GROUP BY branch_id ORDER BY branch_id",Long.class));
    }

    @Test
    void serverDemoSeedCreatesFiveSharedRolesWithoutChangingExistingDataOnRestart() throws Exception {
        long branch = stayFixture("Server Demo Branch", 0)[0];
        long roomsBefore = jdbc.queryForObject("SELECT count(*) FROM hotel.rooms", Long.class);
        long branchesBefore = jdbc.queryForObject("SELECT count(*) FROM hotel.branches", Long.class);
        var seed = new com.Hotel.config.ServerDemoAccountSeed(jdbc,
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(), "ServerDemo2026");
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> seed.run(null));
        String hash = jdbc.queryForObject("SELECT mat_khau FROM hotel.account WHERE email='demo-admin@suhotel.test'", String.class);
        assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("ServerDemo2026", hash));
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM hotel.account WHERE email LIKE 'demo-%@suhotel.test'", Integer.class));
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM hotel.account_user_links l JOIN hotel.account a ON a.id=l.account_id WHERE a.email LIKE 'demo-%@suhotel.test'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM hotel.customers WHERE email='demo-khach@suhotel.test'", Integer.class));
        assertEquals(3, jdbc.queryForObject("""
                SELECT count(*) FROM hotel.account a JOIN hotel.account_user_links l ON l.account_id=a.id
                JOIN hotel.users u ON u.id=l.user_id WHERE a.email LIKE 'demo-%@suhotel.test' AND u.branch_id=?
                """, Integer.class, branch));
        assertEquals(roomsBefore, jdbc.queryForObject("SELECT count(*) FROM hotel.rooms", Long.class));
        assertEquals(branchesBefore, jdbc.queryForObject("SELECT count(*) FROM hotel.branches", Long.class));
        tx.executeWithoutResult(status -> new com.Hotel.config.ServerDemoAccountSeed(jdbc,
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(), "DifferentDemo2026").run(null));
        assertEquals(hash, jdbc.queryForObject("SELECT mat_khau FROM hotel.account WHERE email='demo-admin@suhotel.test'", String.class));
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM hotel.account WHERE email LIKE 'demo-%@suhotel.test'", Integer.class));
        for (String[] login : new String[][]{
                {"demo-khach@suhotel.test", "GUEST"}, {"demo-letan@suhotel.test", "RECEPTIONIST"},
                {"demo-quanly@suhotel.test", "MANAGER"}, {"demo-donphong@suhotel.test", "HOUSEKEEPING"},
                {"demo-admin@suhotel.test", "ADMIN"}}) {
            mvc.perform(post("/api/v1/auth/login").contentType("application/json").content(
                    "{\"email\":\"" + login[0] + "\",\"matKhau\":\"ServerDemo2026\",\"role\":\"" + login[1] + "\"}"))
                    .andExpect(status().isOk());
        }

        try (var connection = PG.getPostgresDatabase().getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE su_hotel_render_empty_test");
        }
        var emptyDs = new org.postgresql.ds.PGSimpleDataSource();
        emptyDs.setURL(PG.getJdbcUrl("postgres", "su_hotel_render_empty_test"));
        org.flywaydb.core.Flyway.configure().dataSource(emptyDs).schemas("hotel").load().migrate();
        var emptyJdbc = new org.springframework.jdbc.core.JdbcTemplate(emptyDs);
        var emptyTx = new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(emptyDs));
        var emptySeed = new com.Hotel.config.ServerDemoAccountSeed(emptyJdbc, new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(), "");
        emptyTx.executeWithoutResult(status -> emptySeed.run(null));
        assertEquals(3L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.branches", Long.class));
        assertEquals(9L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.room_types", Long.class));
        assertEquals(180L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.rooms", Long.class));
        assertEquals(9L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.services", Long.class));
        assertEquals(1L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.promotions WHERE code='WELCOME10'", Long.class));
        assertEquals(10L, emptyJdbc.queryForObject("SELECT count(*) FROM hotel.account", Long.class));
    }

    @Test
    void cashRefundsWorkAcrossAdminManagerAndReceptionistIncludingCheckoutSurplus() throws Exception {
        long[] branchA = stayFixture("Refund Role Branch A", 2);
        long[] branchB = stayFixture("Refund Role Branch B", 1);

        String admin = linkedBearer("refund-admin-login@example.test",
                fixtureUser("refund-admin@example.test", "!", role("ADMIN"), null));
        String managerA = linkedBearer("refund-manager-a-login@example.test",
                fixtureUser("refund-manager-a@example.test", "!", role("MANAGER"), branchA[0]));
        String managerB = linkedBearer("refund-manager-b-login@example.test",
                fixtureUser("refund-manager-b@example.test", "!", role("MANAGER"), branchB[0]));
        String staffA = linkedBearer("refund-staff-a-login@example.test",
                fixtureUser("refund-staff-a@example.test", "!", role("RECEPTIONIST"), branchA[0]));

        registerAndVerify("refund-role-guest@example.test");
        String guest = loginBearer("refund-role-guest@example.test");
        LocalDate from = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(6);

        // 1. Cancellation CASH refund on Branch A — Manager A & Admin can list, filter, and confirm; Manager B is blocked.
        String cancelCode = guestHold(guest, branchA[1], from, from.plusDays(1));
        long cancelId = jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?", Long.class, cancelCode);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED', hold_expires_at=NULL WHERE id=?", cancelId);
        jdbc.update("INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,100,'CASH','PAID',?)",
                cancelId, UUID.randomUUID().toString());
        jdbc.update("UPDATE hotel.room_cancellation_policies SET free_before_hours=24,late_fee_percent=0 WHERE room_type_id=?", branchA[1]);
        var cancelled = mvc.perform(post("/api/v1/bookings/mine/" + cancelCode + "/cancel")
                        .header("Authorization", guest).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType("application/json").content(cancellationBody("Guest cancelled", 0, 100)))
                .andExpect(status().isOk()).andReturn();
        long cancelRefundId = json.readTree(cancelled.getResponse().getContentAsString()).path("refunds").get(0).path("id").asLong();

        // Admin sees all branches (without branchId) and can filter by branchId + search query.
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", admin).param("q", cancelCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.pendingCount").value(1))
                .andExpect(jsonPath("$.items[0].refundId").value(cancelRefundId))
                .andExpect(jsonPath("$.items[0].source").value("CANCELLATION"))
                .andExpect(jsonPath("$.items[0].branchId").value(branchA[0]));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", admin).param("branchId", String.valueOf(branchB[0])))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));

        // Manager A sees Branch A's queue; Manager B sees 0 and gets 403 if requesting Branch A or confirming Branch A's refund.
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", managerA).param("q", cancelCode))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", managerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", managerB).param("branchId", String.valueOf(branchA[0])))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/reservations/" + cancelId + "/refunds/" + cancelRefundId + "/confirm-cash")
                        .header("Authorization", managerB).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isForbidden());

        // Manager A confirms the cancellation cash refund; status=DONE filter shows it with completedBy.
        mvc.perform(post("/api/reservations/" + cancelId + "/refunds/" + cancelRefundId + "/confirm-cash")
                        .header("Authorization", managerA).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", admin).param("status", "DONE").param("q", cancelCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.doneCount").value(1))
                .andExpect(jsonPath("$.items[0].status").value("DONE"))
                .andExpect(jsonPath("$.items[0].completedBy").isNotEmpty());

        // 2. Checkout surplus CASH refund on Branch A — checkout-context lookup, request by Manager A, confirm by Admin/Receptionist.
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        String stayCode = guestHold(guest, branchA[1], today, today.plusDays(1));
        long stayId = jdbc.queryForObject("SELECT id FROM hotel.reservations WHERE code=?", Long.class, stayCode);
        jdbc.update("UPDATE hotel.reservations SET status='CONFIRMED', hold_expires_at=NULL WHERE id=?", stayId);
        long overpaidId = jdbc.queryForObject(
                "INSERT INTO hotel.payments(reservation_id,amount,method,status,obligation_key) VALUES(?,180,'CASH','PAID',?) RETURNING id",
                Long.class, stayId, UUID.randomUUID().toString());
        mvc.perform(post("/api/reservations/" + stayId + "/checkin").header("Authorization", staffA)
                        .contentType("application/json")
                        .content("{\"roomIds\":[" + branchA[2] + "],\"guest\":{\"fullName\":\"Stay Guest\",\"identificationInfo\":\"CCCD998877\"}}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/reception/refunds/checkout-context").header("Authorization", managerB).param("code", stayCode))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reception/refunds/checkout-context").header("Authorization", managerA).param("code", stayCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationStatus").value("CHECKED_IN"))
                .andExpect(jsonPath("$.surplusAmount").value(80))
                .andExpect(jsonPath("$.unallocatedSurplus").value(80))
                .andExpect(jsonPath("$.payments[0].paymentId").value(overpaidId));

        var createdRefund = mvc.perform(post("/api/reservations/" + stayId + "/checkout/refunds")
                        .header("Authorization", managerA).contentType("application/json")
                        .content("{\"paymentId\":" + overpaidId + ",\"amount\":80,\"method\":\"CASH\",\"idempotencyKey\":\"MGR-CHK-REFUND-1\",\"reason\":\"Hoàn tiền dư khi trả phòng\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        long checkoutRefundId = json.readTree(createdRefund.getResponse().getContentAsString()).path("id").asLong();

        // Pending checkout cash refund appears in /api/v1/reception/refunds as source=CHECKOUT and can be confirmed by Admin via unified confirm-cash!
        mvc.perform(get("/api/v1/reception/refunds").header("Authorization", staffA).param("q", stayCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].refundId").value(checkoutRefundId))
                .andExpect(jsonPath("$.items[0].source").value("CHECKOUT"));

        mvc.perform(post("/api/reservations/" + stayId + "/refunds/" + checkoutRefundId + "/confirm-cash")
                        .header("Authorization", admin).contentType("application/json").content("{\"cashReturned\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));

        // Receptionist can now complete checkout cleanly with zero remaining/refund balance!
        mvc.perform(post("/api/reservations/" + stayId + "/checkout").header("Authorization", staffA))
                .andExpect(status().isOk());
    }
}
