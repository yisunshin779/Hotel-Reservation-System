import java.sql.*;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Explicit local demo accounts only. Existing accounts are never promoted or overwritten. */
public class SeedLocalDemoAccounts {
    public static void main(String[] args) throws Exception {
        String password=System.getenv("HOTEL_LOCAL_DEMO_PASSWORD");
        if(password==null || !password.matches("(?=.*[A-Za-z])(?=.*\\d)[A-Za-z\\d]{8,}"))
            throw new IllegalArgumentException("Set HOTEL_LOCAL_DEMO_PASSWORD to 8+ Latin letters and digits");
        try(var c=DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5433/su_hotel_local","hotel_admin",System.getenv("PGPASSWORD"))) {
            c.setAutoCommit(false);
            try {
                try(var s=c.createStatement()) { s.execute("SELECT pg_advisory_xact_lock(hashtext('hrs-local-demo-accounts'))"); }
                long branch;
                try(var s=c.createStatement();var r=s.executeQuery("SELECT min(id) FROM hotel.branches WHERE active AND deleted_at IS NULL")) {
                    r.next();branch=r.getLong(1);if(r.wasNull())throw new IllegalStateException("Seed local inventory first");
                }
                var encoder=new BCryptPasswordEncoder();
                for(var spec:new String[][]{
                    {"khach@example.com","Khách hàng demo","GUEST"},
                    {"letan@example.com","Lễ tân demo","RECEPTIONIST"},
                    {"admin@example.com","Quản trị demo","ADMIN"},
                    {"manager@example.com","Quản lý demo","MANAGER"},
                    {"housekeeping@example.com","Dọn phòng demo","HOUSEKEEPING"}}) {
                    try(var p=c.prepareStatement("SELECT a.id,r.code,a.vai_tro FROM hotel.account a LEFT JOIN hotel.account_user_links l ON l.account_id=a.id LEFT JOIN hotel.users u ON u.id=l.user_id LEFT JOIN hotel.roles r ON r.id=u.role_id WHERE lower(a.email)=?")) {
                        p.setString(1,spec[0]);
                        try(var r=p.executeQuery()) {
                            if(r.next()) {
                                if(!spec[2].equals(r.getString(2)) || ("ADMIN".equals(spec[2]) && !"ROLE_ADMIN".equals(r.getString(3))))
                                    throw new IllegalStateException("Existing account has different role; no changes made: "+spec[0]);
                                System.out.println("Existing demo account preserved: "+spec[0]);continue;
                            }
                        }
                    }
                    try(var p=c.prepareStatement("SELECT count(*) FROM hotel.users WHERE lower(email)=?")) {
                        p.setString(1,spec[0]);try(var r=p.executeQuery()){r.next();if(r.getInt(1)>0)throw new IllegalStateException("Existing hotel identity needs review: "+spec[0]);}
                    }
                    UUID account=UUID.randomUUID();
                    try(var p=c.prepareStatement("INSERT INTO hotel.account(id,ho_ten,email,mat_khau,auth_provider,vai_tro,trang_thai,so_lan_dang_nhap_sai,token_version,thoi_gian_tao) VALUES(?,?,?,?,'LOCAL',?,'DA_KICH_HOAT',0,0,now())")) {
                        p.setObject(1,account);p.setString(2,spec[1]);p.setString(3,spec[0]);p.setString(4,encoder.encode(password));
                        p.setString(5,"ADMIN".equals(spec[2])?"ROLE_ADMIN":"ROLE_USER");p.executeUpdate();
                    }
                    try(var p=c.prepareStatement("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING")) {
                        p.setString(1,spec[2]);p.setString(2,spec[2]);p.executeUpdate();
                    }
                    long user;
                    try(var p=c.prepareStatement("INSERT INTO hotel.users(email,full_name,password_hash,role_id,branch_id,email_verified_at) SELECT ?,?,'!LOCAL_DEMO_JWT_ONLY',id,?,now() FROM hotel.roles WHERE code=? RETURNING id")) {
                        p.setString(1,spec[0]);p.setString(2,spec[1]);
                        if("ADMIN".equals(spec[2])||"GUEST".equals(spec[2]))p.setNull(3,Types.BIGINT);else p.setLong(3,branch);
                        p.setString(4,spec[2]);try(var r=p.executeQuery()){r.next();user=r.getLong(1);}
                    }
                    try(var p=c.prepareStatement("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)")) {
                        p.setObject(1,account);p.setLong(2,user);p.executeUpdate();
                    }
                    if("GUEST".equals(spec[2]))try(var p=c.prepareStatement("INSERT INTO hotel.customers(user_id,full_name,email) VALUES(?,?,?)")) {
                        p.setLong(1,user);p.setString(2,spec[1]);p.setString(3,spec[0]);p.executeUpdate();
                    }
                    System.out.println("Created local demo "+spec[2]+": "+spec[0]);
                }
                c.commit();
            } catch(Exception failure) {c.rollback();throw failure;}
        }
    }
}
