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
            new DemoAccount("demo-khach@suhotel.test", "Khách demo", "GUEST", true),
            new DemoAccount("demo-letan@suhotel.test", "Lễ tân demo", "RECEPTIONIST", true),
            new DemoAccount("demo-quanly@suhotel.test", "Quản lý demo", "MANAGER", true),
            new DemoAccount("demo-donphong@suhotel.test", "Dọn phòng demo", "HOUSEKEEPING", true),
            new DemoAccount("demo-admin@suhotel.test", "Admin demo", "ADMIN", true),
            new DemoAccount("khach@example.com", "Khách hàng Demo", "GUEST", false),
            new DemoAccount("letan@example.com", "Lễ tân Demo", "RECEPTIONIST", false),
            new DemoAccount("manager@example.com", "Quản lý Demo", "MANAGER", false),
            new DemoAccount("housekeeping@example.com", "Dọn phòng Demo", "HOUSEKEEPING", false),
            new DemoAccount("admin@example.com", "Admin Demo", "ADMIN", false));

    private record DemoAccount(String email, String name, String role, boolean strict) {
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
        String effectivePassword = (password == null || password.isBlank()) ? "DemoHotel123" : password;
        if (!effectivePassword.matches("(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{8,}")) {
            throw new IllegalStateException("Set HOTEL_DEMO_PASSWORD to at least 8 Latin letters/digits, including a letter and a digit.");
        }
        jdbc.execute("SELECT pg_advisory_xact_lock(hashtext('su-hotel-server-demo-accounts'))");
        seedBranchesAndRoomsIfEmpty();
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
                    if (demo.strict()) throw new IllegalStateException("Existing demo identity requires review: " + demo.email());
                    log.warn("Skipping non-strict demo identity because email already exists with custom state: {}", demo.email());
                }
                continue;
            }
            Boolean businessIdentityExists = jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM hotel.users WHERE lower(email)=?)", Boolean.class, demo.email());
            if (Boolean.TRUE.equals(businessIdentityExists)) {
                if (demo.strict()) throw new IllegalStateException("Existing hotel identity requires review: " + demo.email());
                log.warn("Skipping non-strict demo identity because hotel.users email already exists: {}", demo.email());
                continue;
            }
            jdbc.update("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING", demo.role(), demo.role());
            UUID accountId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO hotel.account(id,ho_ten,email,so_dien_thoai,mat_khau,auth_provider,vai_tro,trang_thai,token_version,thoi_gian_tao)
                    VALUES(?,?,?,'0912345678',?,'LOCAL',?,'DA_KICH_HOAT',0,now())
                    """, accountId, demo.name(), demo.email(), passwords.encode(effectivePassword), demo.accountRole());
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

    private void seedBranchesAndRoomsIfEmpty() {
        Long existingBranches = jdbc.queryForObject("SELECT count(*) FROM hotel.branches WHERE deleted_at IS NULL", Long.class);
        if (existingBranches != null && existingBranches > 0) return;

        String[][] branchSpecs = {
                {"Hà Nội Central", "12 Hàng Bài, Hoàn Kiếm, Hà Nội", "Hà Nội", "024 3825 0001"},
                {"Đà Nẵng Beach", "88 Võ Nguyên Giáp, Sơn Trà, Đà Nẵng", "Đà Nẵng", "0236 3912 002"},
                {"Sài Gòn Riverside", "45 Lê Lợi, Quận 1, TP.HCM", "TP.HCM", "028 3822 0003"}
        };
        Object[][] typeSpecs = {
                {"Standard", 2, new java.math.BigDecimal("850000"), new java.math.BigDecimal("25"), "Giường đôi Queen", "Hướng phố / Nội khu",
                        "Phòng gọn gàng, ấm áp, đầy đủ tiện nghi cho chuyến đi ngắn hoặc công tác.", "Wifi tốc độ cao, Điều hòa, Smart TV, Ấm đun siêu tốc, Bàn làm việc",
                        "https://images.unsplash.com/photo-1611892440504-42a792e24d32?auto=format&fit=crop&w=1200&q=85",
                        "https://images.unsplash.com/photo-1590490360182-c33d57733427?auto=format&fit=crop&w=1200&q=85"},
                {"Deluxe", 3, new java.math.BigDecimal("1350000"), new java.math.BigDecimal("32"), "Giường đôi King", "Hướng thành phố / Biển",
                        "Không gian rộng rãi, tầm nhìn thoáng đẹp, phù hợp cặp đôi và gia đình nhỏ.", "Wifi tốc độ cao, Điều hòa, Bồn tắm nằm, Minibar, Ban công thoáng",
                        "https://images.unsplash.com/photo-1616594039964-ae9021a400a0?auto=format&fit=crop&w=1200&q=85",
                        "https://images.unsplash.com/photo-1566665797739-1674de7a421a?auto=format&fit=crop&w=1200&q=85"},
                {"Suite", 4, new java.math.BigDecimal("2800000"), new java.math.BigDecimal("60"), "Giường Super King & Sofa", "Toàn cảnh Panorama",
                        "Hạng phòng cao cấp nhất với phòng khách riêng biệt và tầm nhìn toàn cảnh.", "Phòng khách riêng, Bồn tắm sang trọng, Máy pha cà phê Espresso, Lounge ưu tiên, Wifi tốc độ cao",
                        "https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?auto=format&fit=crop&w=1200&q=85",
                        "https://images.unsplash.com/photo-1578683010236-d716f9a3f461?auto=format&fit=crop&w=1200&q=85"}
        };
        for (String[] bSpec : branchSpecs) {
            Long bid = jdbc.queryForObject(
                    "INSERT INTO hotel.branches(name,address,city,phone) VALUES(?,?,?,?) RETURNING id",
                    Long.class, bSpec[0], bSpec[1], bSpec[2], bSpec[3]);
            long[] tids = new long[typeSpecs.length];
            for (int type = 0; type < typeSpecs.length; type++) {
                Object[] ts = typeSpecs[type];
                tids[type] = jdbc.queryForObject(
                        "INSERT INTO hotel.room_types(branch_id,name,capacity,base_price,area_m2,bed_type,view_description,description,amenities,images) VALUES(?,?,?,?,?,?,?,?,?,ARRAY[?,?]) RETURNING id",
                        Long.class, bid, ts[0], ts[1], ts[2], ts[3], ts[4], ts[5], ts[6], ts[7], ts[8], ts[9]);
            }
            for (int floor = 1; floor <= 5; floor++) {
                for (int n = 1; n <= 12; n++) {
                    long typeId = n <= 6 ? tids[0] : n <= 10 ? tids[1] : tids[2];
                    String view = n <= 6 ? "Hướng phố / Nội khu" : n <= 10 ? "Hướng thành phố / Biển" : "Toàn cảnh Panorama";
                    String roomNo = String.format("%d%02d", floor, n);
                    jdbc.update(
                            "INSERT INTO hotel.rooms(branch_id,room_type_id,room_number,floor,view_direction) VALUES(?,?,?,?,?) ON CONFLICT(branch_id,room_number) DO NOTHING",
                            bid, typeId, roomNo, floor, view);
                }
            }
            jdbc.update("""
                    INSERT INTO hotel.services(branch_id,category,service_group,name,unit,current_price)
                    VALUES(?,'Giặt ủi','LAUNDRY','Giặt áo','cái',35000),
                          (?,'Minibar','MINIBAR','Nước suối','chai',15000),
                          (?,'Ẩm thực','FOOD_AND_BEVERAGE','Bữa sáng buffet','suất',250000)
                    """, bid, bid, bid);
        }
        Long promoExists = jdbc.queryForObject("SELECT count(*) FROM hotel.promotions WHERE code='WELCOME10'", Long.class);
        if (promoExists != null && promoExists == 0) {
            jdbc.update("""
                    INSERT INTO hotel.promotions(code,name,kind,amount,max_discount,starts_at,ends_at,max_uses,per_customer_limit)
                    VALUES('WELCOME10','Ưu đãi chào mừng 10%','PERCENT',10,500000,now()-interval '1 day',now()+interval '1 year',1000,5)
                    """);
        }
        log.info("Seeded initial 3 branches, 9 room types, 180 rooms (5 floors x 60 rooms/branch), sample services and WELCOME10 promotion.");
    }
}
