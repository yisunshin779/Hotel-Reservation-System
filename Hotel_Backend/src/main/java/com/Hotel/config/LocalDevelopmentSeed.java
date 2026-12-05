package com.Hotel.config;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in seed for isolated local databases. Existing accounts and inventory are preserved. */
@Component
@Profile("development")
@ConditionalOnProperty(name="hotel.dev.seed-enabled",havingValue="true")
public class LocalDevelopmentSeed implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String password;
    public LocalDevelopmentSeed(JdbcTemplate jdbc,@org.springframework.beans.factory.annotation.Qualifier("passwordEncoder") PasswordEncoder passwords,
            @org.springframework.beans.factory.annotation.Value("${hotel.dev.demo-password:DemoHotel123}") String password) {
        this.jdbc=jdbc;this.passwords=passwords;this.password=password;
    }
    @Override @Transactional public void run(ApplicationArguments args) {
        String database=jdbc.queryForObject("SELECT current_database()",String.class);
        if (!java.util.Set.of("su_hotel_dev","su_hotel_local","su_hotel_dev_test").contains(database))
            throw new IllegalStateException("Demo seed is restricted to isolated su_hotel_dev / su_hotel_local databases.");
        if(password==null || !password.matches("(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{8,}"))
            throw new IllegalStateException("Development demo password must contain at least 8 letters/digits.");
        jdbc.execute("SELECT pg_advisory_xact_lock(hashtext('su-hotel-development-seed'))");
        for(String role:java.util.List.of("GUEST","RECEPTIONIST","MANAGER","ADMIN","HOUSEKEEPING"))
            jdbc.update("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING",role,role);
        String[][] branchSpecs={
            {"Ha Noi Central","12 Hàng Bài, Hoàn Kiếm, Hà Nội","Hà Nội","024 3825 0001"},
            {"Da Nang Beach","88 Võ Nguyên Giáp, Sơn Trà, Đà Nẵng","Đà Nẵng","0236 3912 002"},
            {"Sai Gon Riverside","45 Lê Lợi, Quận 1, TP.HCM","TP.HCM","028 3822 0003"}
        };
        Object[][] typeSpecs={
            {"Standard",2,new java.math.BigDecimal("850000"),new java.math.BigDecimal("25"),"Giường đôi Queen","Hướng phố / Nội khu",
                "Phòng gọn gàng, ấm áp, đầy đủ tiện nghi cho chuyến đi ngắn hoặc công tác.","Wifi tốc độ cao, Điều hòa, Smart TV, Ấm đun siêu tốc, Bàn làm việc"},
            {"Deluxe",3,new java.math.BigDecimal("1350000"),new java.math.BigDecimal("32"),"Giường đôi King","Hướng thành phố / Biển",
                "Không gian rộng rãi, tầm nhìn thoáng đẹp, phù hợp cặp đôi và gia đình nhỏ.","Wifi tốc độ cao, Điều hòa, Bồn tắm nằm, Minibar, Ban công thoáng"},
            {"Suite",4,new java.math.BigDecimal("2800000"),new java.math.BigDecimal("60"),"Giường Super King & Sofa","Toàn cảnh Panorama",
                "Hạng phòng cao cấp nhất với phòng khách riêng biệt và tầm nhìn toàn cảnh.","Phòng khách riêng, Bồn tắm sang trọng, Máy pha cà phê Espresso, Lounge ưu tiên, Wifi tốc độ cao"}
        };
        if (jdbc.queryForObject("SELECT count(*) FROM hotel.rooms",Long.class)==0) {
            if(jdbc.queryForObject("SELECT count(*) FROM hotel.branches",Long.class)>0)
                throw new IllegalStateException("Partial inventory exists. Seed skipped; inspect the database.");
            for (var bSpec:branchSpecs) {
                long bid=jdbc.queryForObject("INSERT INTO hotel.branches(name,address,city,phone) VALUES(?,?,?,?) RETURNING id",
                    Long.class,bSpec[0],bSpec[1],bSpec[2],bSpec[3]);
                long[] tids=new long[typeSpecs.length];
                for(int type=0;type<typeSpecs.length;type++){
                    var ts=typeSpecs[type];
                    tids[type]=jdbc.queryForObject(
                        "INSERT INTO hotel.room_types(branch_id,name,capacity,base_price,area_m2,bed_type,view_description,description,amenities) VALUES(?,?,?,?,?,?,?,?,?) RETURNING id",
                        Long.class,bid,ts[0],ts[1],ts[2],ts[3],ts[4],ts[5],ts[6],ts[7]);
                }
                seedStandardFloorPlan(bid,tids[0],tids[1],tids[2]);
            }
        } else {
            // Upgrade earlier 18-room local sample branches idempotently to the 5-floor, 60-room Sứ Hotel layout.
            var existingBranches=jdbc.query("SELECT id,name,city FROM hotel.branches WHERE active AND deleted_at IS NULL ORDER BY id",
                (rs,n)->new Object[]{rs.getLong(1),rs.getString(2),rs.getString(3)});
            for (var eb:existingBranches) {
                long bid=(Long)eb[0];
                String bName=((String)eb[1]).toLowerCase(java.util.Locale.ROOT);
                String bCity=((String)eb[2]).toLowerCase(java.util.Locale.ROOT);
                String[] matched=bName.contains("nẵng")||bName.contains("nang")||bCity.contains("nẵng")||bCity.contains("nang") ? branchSpecs[1]
                    : bName.contains("gòn")||bName.contains("gon")||bCity.contains("hcm") ? branchSpecs[2] : branchSpecs[0];
                jdbc.update("UPDATE hotel.branches SET address=CASE WHEN address='Local development sample' THEN ? ELSE address END, phone=coalesce(nullif(phone,''),?) WHERE id=?",
                    matched[1],matched[3],bid);
                Long[] tids=new Long[typeSpecs.length];
                boolean allTypesPresent=true;
                for(int type=0;type<typeSpecs.length;type++){
                    var ts=typeSpecs[type];
                    var found=jdbc.queryForList("SELECT id FROM hotel.room_types WHERE branch_id=? AND name=? AND deleted_at IS NULL",Long.class,bid,ts[0]);
                    if(found.isEmpty()){allTypesPresent=false;break;}
                    tids[type]=found.get(0);
                    jdbc.update("""
                        UPDATE hotel.room_types
                        SET area_m2=coalesce(area_m2,?),
                            bed_type=coalesce(nullif(bed_type,''),?),
                            view_description=coalesce(nullif(view_description,''),?),
                            description=CASE WHEN description IN ('Sample inventory for local development','Phòng tiêu chuẩn','Phòng cao cấp','Phòng suite') THEN ? ELSE description END,
                            amenities=CASE WHEN amenities IS NULL OR amenities IN ('','Wifi, Air conditioning') THEN ? ELSE amenities END
                        WHERE id=?
                        """,ts[3],ts[4],ts[5],ts[6],ts[7],tids[type]);
                }
                if(allTypesPresent && jdbc.queryForObject("SELECT count(*) FROM hotel.rooms WHERE branch_id=? AND deleted_at IS NULL",Long.class,bid)<60){
                    long activeBookings=jdbc.queryForObject(
                        "SELECT count(*) FROM hotel.reservations WHERE branch_id=? AND status IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN')",Long.class,bid);
                    if(activeBookings==0){
                        jdbc.update("""
                            UPDATE hotel.rooms r SET room_type_id=?,view_direction=coalesce(nullif(view_direction,''),'Hướng phố / Nội khu')
                            WHERE r.branch_id=? AND r.room_number IN ('201','202','203','204','205','206','301','302','303','304','305','306')
                              AND NOT EXISTS(SELECT 1 FROM hotel.room_assignments a WHERE a.room_id=r.id)
                            """,tids[0],bid);
                    }
                    seedStandardFloorPlan(bid,tids[0],tids[1],tids[2]);
                }
            }
        }
        Long branch=jdbc.queryForObject("SELECT min(id) FROM hotel.branches WHERE active AND deleted_at IS NULL",Long.class);
        if(branch==null)throw new IllegalStateException("No active branch is available for development staff.");
        for(String[] spec:new String[][]{{"khach@example.com","Guest demo","GUEST"},{"letan@example.com","Reception demo","RECEPTIONIST"},
                {"admin@example.com","Admin demo","ADMIN"},{"manager@example.com","Manager demo","MANAGER"},{"housekeeping@example.com","Housekeeping demo","HOUSEKEEPING"}}) {
            var existing=jdbc.query("SELECT a.id,r.code FROM hotel.account a LEFT JOIN hotel.account_user_links l ON l.account_id=a.id LEFT JOIN hotel.users u ON u.id=l.user_id LEFT JOIN hotel.roles r ON r.id=u.role_id WHERE lower(a.email)=?",
                (rs,n)->new String[]{rs.getString(1),rs.getString(2)},spec[0]);
            if(!existing.isEmpty()){
                if(!spec[2].equals(existing.get(0)[1]))throw new IllegalStateException("Existing demo identity has a different role: "+spec[0]);
                continue;
            }
            if(jdbc.queryForObject("SELECT count(*) FROM hotel.users WHERE lower(email)=?",Long.class,spec[0])>0)
                throw new IllegalStateException("Existing business identity requires review: "+spec[0]);
            UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO hotel.account(id,ho_ten,email,so_dien_thoai,mat_khau,auth_provider,vai_tro,trang_thai,token_version,thoi_gian_tao) VALUES(?,?,?,'0912345678',?,'LOCAL',?,'DA_KICH_HOAT',0,now())",
                id,spec[1],spec[0],passwords.encode(password),"ADMIN".equals(spec[2])?"ROLE_ADMIN":"ROLE_USER");
            long uid=jdbc.queryForObject("INSERT INTO hotel.users(email,full_name,phone,password_hash,role_id,branch_id,email_verified_at) SELECT ?,?,'0912345678','!linked-jwt-only!',id,?,now() FROM hotel.roles WHERE code=? RETURNING id",
                Long.class,spec[0],spec[1],java.util.Set.of("GUEST","ADMIN").contains(spec[2])?null:branch,spec[2]);
            jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)",id,uid);
            if("GUEST".equals(spec[2]))jdbc.update("INSERT INTO hotel.customers(user_id,full_name,email,phone) VALUES(?,?,?,'0912345678')",uid,spec[1],spec[0]);
        }
    }
    private void seedStandardFloorPlan(long branchId,long standardId,long deluxeId,long suiteId) {
        // 5 floors x 12 rooms = 60 rooms per branch: 01..06 Standard, 07..10 Deluxe, 11..12 Suite.
        for(int floor=1;floor<=5;floor++){
            for(int n=1;n<=12;n++){
                long typeId=n<=6?standardId:n<=10?deluxeId:suiteId;
                String view=n<=6?"Hướng phố / Nội khu":n<=10?"Hướng thành phố / Biển":"Toàn cảnh Panorama";
                String roomNo=String.format("%d%02d",floor,n);
                jdbc.update("""
                    INSERT INTO hotel.rooms(branch_id,room_type_id,room_number,floor,view_direction)
                    VALUES(?,?,?,?,?)
                    ON CONFLICT(branch_id,room_number) DO UPDATE
                    SET view_direction=coalesce(nullif(hotel.rooms.view_direction,''),EXCLUDED.view_direction)
                    """,branchId,typeId,roomNo,floor,view);
            }
        }
    }
}
