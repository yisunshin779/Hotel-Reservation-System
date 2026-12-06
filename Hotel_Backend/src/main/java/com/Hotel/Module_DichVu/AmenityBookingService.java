package com.Hotel.Module_DichVu;

import java.time.*;
import java.util.*;
import com.Hotel.Module_TaiKhoan.repository.AccountRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.exception.AccountConflictException;
import com.Hotel.common.HistoryPage;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AmenityBookingService {
    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final ManagementIdentityRepository identities;
    private final Clock clock;
    private static final Set<String> CATALOG=Set.of("pool","restaurant","bar","sport");
    public AmenityBookingService(JdbcTemplate jdbc,AccountRepository accounts,ManagementIdentityRepository identities,Clock clock) {
        this.jdbc=jdbc; this.accounts=accounts; this.identities=identities; this.clock=clock;
    }
    public record Request(@NotBlank String amenityId,@NotNull Long branchId,
        @NotNull LocalDate date,@NotNull LocalTime time,@Min(1) @Max(20) int guests,
        @Size(max=300) String note) {}
    public record Entry(UUID id,String code,String amenityId,long branchId,String branchName,
        LocalDate date,LocalTime time,int guests,String note,String status,String paymentStatus,Instant createdAt,String decisionNote) {}
    public record StaffEntry(Entry booking,String customerName,String customerEmail) {}
    public record Branch(long id,String name) {}
    public List<Branch> branches() {
        return jdbc.query("SELECT id,name FROM hotel.branches WHERE active AND deleted_at IS NULL ORDER BY id",
            (r,n)->new Branch(r.getLong("id"),r.getString("name")));
    }
    private void owner(JwtTokenProvider.Session session) {
        var account=accounts.lockById(session.accountId()).orElseThrow(()->new AccountAccessDeniedException("SESSION_REVOKED","Vui lòng đăng nhập lại."));
        if (!"DA_KICH_HOAT".equals(account.getTrangThai()) || !session.matches(account.getTokenVersion()))
            throw new AccountAccessDeniedException("SESSION_REVOKED","Phiên đăng nhập đã hết hiệu lực.");
    }
    private static final String SELECT="""
        SELECT s.*,b.name AS branch_name FROM hotel.amenity_bookings s JOIN hotel.branches b ON b.id=s.branch_id
        """;
    private final org.springframework.jdbc.core.RowMapper<Entry> mapper=(r,n)->new Entry(
        r.getObject("id",UUID.class),r.getString("code"),r.getString("amenity_id"),r.getLong("branch_id"),
        r.getString("branch_name"),r.getDate("booking_date").toLocalDate(),r.getTime("booking_time").toLocalTime(),
        r.getInt("guests"),r.getString("note"),r.getString("status"),"NOT_REQUESTED",r.getTimestamp("created_at").toInstant(),r.getString("decision_note"));
    private ManagementIdentityRepository.Operator staff(String email,JwtTokenProvider.Session session) {
        return identities.requireReservationOperator(email,session.accountId(),session.version());
    }
    @Transactional
    public HistoryPage<StaffEntry> staffList(String email,JwtTokenProvider.Session session,int page,int size,String status) {
        var actor=staff(email,session);
        if(page<0 || size<1 || size>100 || !Set.of("ALL","PENDING","CONFIRMED","COMPLETED","CANCELLED","REJECTED").contains(status))
            throw new IllegalArgumentException("Bộ lọc đơn dịch vụ không hợp lệ.");
        String where=" WHERE (?='ALL' OR s.status=?)"+(actor.branchId()==null?"":" AND s.branch_id=?");
        var args=new ArrayList<Object>(List.of(status,status));
        if(actor.branchId()!=null)args.add(actor.branchId());
        long total=jdbc.queryForObject("SELECT count(*) FROM hotel.amenity_bookings s"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var items=jdbc.query("SELECT s.*,b.name AS branch_name,a.ho_ten AS customer_name,a.email AS customer_email FROM hotel.amenity_bookings s JOIN hotel.branches b ON b.id=s.branch_id JOIN hotel.account a ON a.id=s.account_id"+where+" ORDER BY CASE WHEN s.status='PENDING' THEN 0 ELSE 1 END,s.created_at DESC,s.id DESC LIMIT ? OFFSET ?",
            (r,n)->new StaffEntry(mapper.mapRow(r,n),r.getString("customer_name"),r.getString("customer_email")),args.toArray());
        return new HistoryPage<>(items,total,page,size);
    }
    @Transactional
    public Entry decide(String email,JwtTokenProvider.Session session,UUID id,String action,String note) {
        var actor=staff(email,session);
        if(action==null || !Set.of("CONFIRM","REJECT","COMPLETE").contains(action))throw new IllegalArgumentException("Thao tác không hợp lệ.");
        String explanation=note==null?"":note.trim();
        if(explanation.length()>300 || ("REJECT".equals(action) && explanation.isBlank()))
            throw new IllegalArgumentException("Cần ghi lý do từ chối (tối đa 300 ký tự).");
        var rows=jdbc.query(SELECT+" WHERE s.id=?"+(actor.branchId()==null?"":" AND s.branch_id=?")+" FOR UPDATE OF s",mapper,
            actor.branchId()==null?new Object[]{id}:new Object[]{id,actor.branchId()});
        if(rows.isEmpty())throw new AccountAccessDeniedException("FORBIDDEN","Không tìm thấy đơn dịch vụ trong phạm vi chi nhánh.");
        var current=rows.get(0);
        String expected="COMPLETE".equals(action)?"CONFIRMED":"PENDING";
        if(!expected.equals(current.status()))throw new AccountConflictException("AMENITY_STATUS_CHANGED","Trạng thái đơn đã thay đổi. Hãy tải lại danh sách.");
        if("COMPLETE".equals(action))jdbc.update("UPDATE hotel.amenity_bookings SET status='COMPLETED',completed_at=clock_timestamp() WHERE id=?",id);
        else jdbc.update("UPDATE hotel.amenity_bookings SET status=?,decision_note=?,reviewed_by=?,reviewed_at=clock_timestamp() WHERE id=?",
            "CONFIRM".equals(action)?"CONFIRMED":"REJECTED",explanation,actor.id(),id);
        return jdbc.queryForObject(SELECT+" WHERE s.id=?",mapper,id);
    }
    @Transactional
    public Entry create(JwtTokenProvider.Session session,Request request) {
        owner(session);
        if (!CATALOG.contains(request.amenityId())) throw new IllegalArgumentException("Dịch vụ không tồn tại.");
        var dateTime=LocalDateTime.of(request.date(),request.time());
        if (!dateTime.isAfter(LocalDateTime.ofInstant(clock.instant(),ZoneId.of("Asia/Ho_Chi_Minh"))))
            throw new IllegalArgumentException("Vui lòng chọn thời gian trong tương lai.");
        if (request.time().getSecond()!=0 || request.time().getNano()!=0) throw new IllegalArgumentException("Giờ sử dụng phải chính xác đến phút.");
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.branches WHERE id=? AND active AND deleted_at IS NULL)",Boolean.class,request.branchId())))
            throw new IllegalArgumentException("Chi nhánh không còn nhận lịch.");
        UUID id=UUID.randomUUID();
        var inserted=jdbc.query("""
            INSERT INTO hotel.amenity_bookings(id,code,account_id,branch_id,amenity_id,booking_date,booking_time,guests,note)
            VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING RETURNING id
            """,(r,n)->r.getObject(1,UUID.class),id,"DV-"+id.toString().replace("-",""),session.accountId(),request.branchId(),
            request.amenityId(),request.date(),request.time(),request.guests(),request.note()==null?"":request.note().trim());
        if (inserted.isEmpty()) throw new AccountConflictException("DUPLICATE_SERVICE_BOOKING","Bạn đã gửi yêu cầu cho dịch vụ và khung giờ này.");
        return jdbc.queryForObject(SELECT+" WHERE s.id=? AND s.account_id=?",mapper,id,session.accountId());
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public HistoryPage<Entry> mine(UUID account,int page,int size,String search,String status) {
        if (page<0 || size<1 || size>100 || !Set.of("ALL","PENDING","CONFIRMED","COMPLETED","CANCELLED","REJECTED").contains(status))
            throw new IllegalArgumentException("Bộ lọc lịch dịch vụ không hợp lệ.");
        String where=" WHERE s.account_id=? AND (?='ALL' OR s.status=?) AND (s.code ILIKE ? OR b.name ILIKE ? OR s.amenity_id ILIKE ? OR (CASE s.amenity_id WHEN 'pool' THEN 'Bể bơi' WHEN 'restaurant' THEN 'Nhà hàng' WHEN 'bar' THEN 'Bar & lounge' ELSE 'Sân thể thao' END) ILIKE ?)";
        String term="%"+search.trim()+"%";
        Object[] args={account,status,status,term,term,term,term};
        long total=jdbc.queryForObject("SELECT count(*) FROM hotel.amenity_bookings s JOIN hotel.branches b ON b.id=s.branch_id"+where,Long.class,args);
        var values=new ArrayList<Object>(Arrays.asList(args)); values.add(size);values.add((long)page*size);
        return new HistoryPage<>(jdbc.query(SELECT+where+" ORDER BY s.created_at DESC,s.id DESC LIMIT ? OFFSET ?",mapper,values.toArray()),total,page,size);
    }
    @Transactional
    public Entry cancel(JwtTokenProvider.Session session,UUID id) {
        owner(session);
        var own=jdbc.query(SELECT+" WHERE s.id=? AND s.account_id=? FOR UPDATE OF s",mapper,id,session.accountId());
        if (own.isEmpty()) throw new IllegalArgumentException("Không tìm thấy lịch dịch vụ của bạn.");
        if (!Set.of("PENDING","CANCELLED").contains(own.get(0).status()))
            throw new AccountConflictException("SERVICE_CANCELLATION_REQUIRES_SUPPORT","Lịch đã xác nhận cần liên hệ chi nhánh để hủy.");
        jdbc.update("UPDATE hotel.amenity_bookings SET status='CANCELLED',cancelled_at=coalesce(cancelled_at,clock_timestamp()) WHERE id=? AND account_id=?",id,session.accountId());
        return jdbc.queryForObject(SELECT+" WHERE s.id=? AND s.account_id=?",mapper,id,session.accountId());
    }
}
