package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_TaiKhoan.entity.Account;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.exception.AccountConflictException;
import com.Hotel.Module_TaiKhoan.repository.AccountRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuestReviewService {
    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final com.Hotel.Module_DanhGia.service.ReviewService reviews;
    public GuestReviewService(JdbcTemplate jdbc, AccountRepository accounts, com.Hotel.Module_DanhGia.service.ReviewService reviews) {
        this.jdbc=jdbc; this.accounts=accounts; this.reviews=reviews;
    }

    public record Review(String id, String reservationId, String code, String guestName, String roomTypeName,
                         int rating, String comment, Instant at, String branchName) {}
    private static final String SELECT = """
        SELECT v.id,v.reservation_id,r.code,c.full_name,b.name AS branch_name,v.score,v.content,v.created_at,
          coalesce((SELECT string_agg(t.name, ', ' ORDER BY t.id) FROM hotel.reservation_details d
                    JOIN hotel.room_types t ON t.id=d.room_type_id WHERE d.reservation_id=r.id),'') AS room_types
        FROM hotel.reviews v JOIN hotel.reservations r ON r.id=v.reservation_id
        JOIN hotel.customers c ON c.id=r.customer_id JOIN hotel.branches b ON b.id=r.branch_id
        """;
    private static Review map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Review(rs.getString("id"),rs.getString("reservation_id"),rs.getString("code"),
            rs.getString("full_name"),rs.getString("room_types"),rs.getInt("score"),
            rs.getString("content")==null?"":rs.getString("content"),rs.getTimestamp("created_at").toInstant(),rs.getString("branch_name"));
    }
    private Account account(JwtTokenProvider.Session session, boolean lock) {
        return (lock?accounts.lockById(session.accountId()):accounts.findById(session.accountId()))
            .filter(a -> "DA_KICH_HOAT".equals(a.getTrangThai()) && session.matches(a.getTokenVersion()))
            .orElseThrow(() -> new AccountAccessDeniedException("SESSION_REVOKED","Vui lòng đăng nhập lại."));
    }
    @Transactional
    public Review create(JwtTokenProvider.Session session, long id, int rating, String comment) {
        account(session,true);
        String content=comment==null?"":comment.trim();
        if (rating<1 || rating>5 || content.length()>500)
            throw new IllegalArgumentException("Chọn từ 1 đến 5 sao; nhận xét tối đa 500 ký tự.");
        var owned=jdbc.query("""
            SELECT r.status::text FROM hotel.reservations r
            JOIN hotel.customers c ON c.id=r.customer_id AND c.deleted_at IS NULL
            JOIN hotel.users u ON u.id=c.user_id AND u.active AND u.deleted_at IS NULL
            JOIN hotel.account_user_links l ON l.user_id=u.id
            WHERE r.id=? AND l.account_id=? FOR UPDATE OF r
            """,(rs,n)->rs.getString(1),id,session.accountId());
        if (owned.isEmpty()) throw new AccountAccessDeniedException("REVIEW_NOT_OWNED","Bạn không thể đánh giá đơn này.");
        if (!"CHECKED_OUT".equals(owned.get(0)))
            throw new AccountConflictException("STAY_NOT_COMPLETED","Bạn có thể đánh giá sau khi đã trả phòng.");
        var existing=jdbc.query(SELECT+" WHERE r.id=?",(rs,n)->map(rs),id);
        if (!existing.isEmpty()) {
            var review=existing.get(0);
            if (review.rating()==rating && review.comment().equals(content)) return review;
            throw new AccountConflictException("ALREADY_REVIEWED","Bạn đã gửi đánh giá cho kỳ nghỉ này.");
        }
        var type=jdbc.query("SELECT room_type_id FROM hotel.reservation_details WHERE reservation_id=? ORDER BY id LIMIT 1",
                (rs,n)->rs.getLong(1),id);
        if (type.isEmpty()) throw new IllegalArgumentException("Không tìm thấy hạng phòng của đơn.");
        String code=jdbc.queryForObject("SELECT code FROM hotel.reservations WHERE id=?",String.class,id);
        reviews.submit(session,code,new com.Hotel.Module_DanhGia.service.ReviewService.Write(type.get(0),rating,null,null,null,null,content),
                com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
        return jdbc.queryForObject(SELECT+" WHERE r.id=?",(rs,n)->map(rs),id);
    }
    @Transactional(readOnly=true)
    public List<Review> mine(JwtTokenProvider.Session session) {
        account(session,false);
        return jdbc.query(SELECT+"""
            WHERE EXISTS (SELECT 1 FROM hotel.account_user_links l WHERE l.user_id=c.user_id AND l.account_id=?)
            ORDER BY v.created_at DESC,v.id DESC
            """,(rs,n)->map(rs),session.accountId());
    }
    @Transactional(readOnly=true)
    public List<Review> managed(JwtTokenProvider.Session session) {
        var actor=account(session,false);
        if ("ROLE_ADMIN".equals(actor.getVaiTro()))
            return jdbc.query(SELECT+" ORDER BY v.created_at DESC,v.id DESC LIMIT 200",(rs,n)->map(rs));
        var branches=jdbc.query("""
            SELECT u.branch_id FROM hotel.account_user_links l JOIN hotel.users u ON u.id=l.user_id
            JOIN hotel.roles role ON role.id=u.role_id WHERE l.account_id=? AND role.code='MANAGER'
            AND u.active AND u.deleted_at IS NULL AND (u.locked_until IS NULL OR u.locked_until<=now())
            AND u.branch_id IS NOT NULL
            """,(rs,n)->rs.getLong(1),session.accountId());
        if (branches.isEmpty()) throw new AccountAccessDeniedException("REVIEW_ACCESS_DENIED","Chỉ quản lý mới được xem đánh giá của khách.");
        return jdbc.query(SELECT+" WHERE r.branch_id=? ORDER BY v.created_at DESC,v.id DESC LIMIT 200",(rs,n)->map(rs),branches.get(0));
    }
}
