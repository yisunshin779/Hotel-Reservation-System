package com.Hotel.config;

import java.util.List;
import java.util.UUID;

import com.Hotel.Module_Report.security.ReportIdentityService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in, idempotent demo identities for a shared server. Inventory and existing users are untouched. */
@Component
@ConditionalOnProperty(name = "hotel.demo.accounts-enabled", havingValue = "true")
public class ServerDemoAccountSeed implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ServerDemoAccountSeed.class);
    private static final List<DemoAccount> ACCOUNTS = List.of(
            new DemoAccount("demo-khach@suhotel.test", "Khách demo", "GUEST"),
            new DemoAccount("demo-letan@suhotel.test", "Lễ tân demo", "RECEPTIONIST"),
            new DemoAccount("demo-quanly@suhotel.test", "Quản lý demo", "MANAGER"),
            new DemoAccount("demo-donphong@suhotel.test", "Dọn phòng demo", "HOUSEKEEPING"),
            new DemoAccount("demo-admin@suhotel.test", "Admin demo", "ADMIN"));

    private record DemoAccount(String email, String name, String role) {
        boolean needsBranch() { return !"GUEST".equals(role) && !"ADMIN".equals(role); }
        String accountRole() { return "ADMIN".equals(role) ? "ROLE_ADMIN" : "ROLE_USER"; }
    }

    private record Existing(String accountRole, String status, String hotelRole, boolean usable, Long branchId) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String password;

    public ServerDemoAccountSeed(JdbcTemplate jdbc, @Qualifier("passwordEncoder") PasswordEncoder passwords,
                                 @Value("${hotel.demo.password:}") String password) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (password == null || !password.matches("(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{12,}")) {
            throw new IllegalStateException("Set HOTEL_DEMO_PASSWORD to at least 12 Latin letters/digits, including a letter and a digit.");
        }
        jdbc.execute("SELECT pg_advisory_xact_lock(hashtext('su-hotel-server-demo-accounts'))");
        Long branch = jdbc.queryForObject("SELECT min(id) FROM hotel.branches WHERE active AND deleted_at IS NULL", Long.class);
        for (DemoAccount demo : ACCOUNTS) {
            if (demo.needsBranch() && branch == null) continue;
            List<Existing> rows = jdbc.query("""
                    SELECT a.vai_tro, a.trang_thai, r.code,
                        u.active AND u.deleted_at IS NULL AND (u.branch_id IS NULL OR (b.active AND b.deleted_at IS NULL)) AS usable,
                        u.branch_id
                    FROM hotel.account a
                    LEFT JOIN hotel.account_user_links l ON l.account_id=a.id
                    LEFT JOIN hotel.users u ON u.id=l.user_id
                    LEFT JOIN hotel.roles r ON r.id=u.role_id
                    LEFT JOIN hotel.branches b ON b.id=u.branch_id
                    WHERE lower(a.email)=?
                    """, (rs, index) -> new Existing(rs.getString(1), rs.getString(2), rs.getString(3),
                    rs.getBoolean(4), rs.getObject(5, Long.class)), demo.email());
            if (!rows.isEmpty()) {
                Existing existing = rows.get(0);
                if (rows.size() != 1 || !demo.role().equals(existing.hotelRole())
                        || !demo.accountRole().equals(existing.accountRole())
                        || !"DA_KICH_HOAT".equals(existing.status()) || !existing.usable()
                        || (demo.needsBranch() && existing.branchId() == null)) {
                    throw new IllegalStateException("Existing demo identity requires review: " + demo.email());
                }
                continue;
            }
            Boolean businessIdentityExists = jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM hotel.users WHERE lower(email)=?)", Boolean.class, demo.email());
            if (Boolean.TRUE.equals(businessIdentityExists)) {
                throw new IllegalStateException("Existing hotel identity requires review: " + demo.email());
            }
            jdbc.update("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING", demo.role(), demo.role());
            UUID accountId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO hotel.account(id,ho_ten,email,so_dien_thoai,mat_khau,auth_provider,vai_tro,trang_thai,token_version,thoi_gian_tao)
                    VALUES(?,?,?,'0912345678',?,'LOCAL',?,'DA_KICH_HOAT',0,now())
                    """, accountId, demo.name(), demo.email(), passwords.encode(password), demo.accountRole());
            Long userId = jdbc.queryForObject("""
                    INSERT INTO hotel.users(email,full_name,phone,password_hash,role_id,branch_id)
                    SELECT ?,?,'0912345678',?,id,? FROM hotel.roles WHERE code=? RETURNING id
                    """, Long.class, demo.email(), demo.name(), ReportIdentityService.JWT_ONLY,
                    demo.needsBranch() ? branch : null, demo.role());
            jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)", accountId, userId);
            if ("GUEST".equals(demo.role())) {
                jdbc.update("INSERT INTO hotel.customers(user_id,full_name,email,phone) VALUES(?,?,?,'0912345678')",
                        userId, demo.name(), demo.email());
            }
            log.info("Created server demo account for {}: {}", demo.role(), demo.email());
        }
        if (branch == null) {
            log.warn("No active branch: receptionist, manager and housekeeping demo accounts will be created after a branch is added and the backend restarts.");
        }
    }
}
