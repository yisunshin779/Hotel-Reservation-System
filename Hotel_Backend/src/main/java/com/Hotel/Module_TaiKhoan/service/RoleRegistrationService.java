package com.Hotel.Module_TaiKhoan.service;

import java.util.List;
import java.util.UUID;
import com.Hotel.Module_TaiKhoan.dto.RegistrationRequestDTO;
import com.Hotel.Module_TaiKhoan.entity.Account;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.exception.AccountConflictException;
import com.Hotel.Module_TaiKhoan.repository.AccountRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_Report.security.ReportIdentityService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoleRegistrationService {
    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final AccountService accountService;
    public RoleRegistrationService(JdbcTemplate jdbc, AccountRepository accounts, AccountService accountService) {
        this.jdbc=jdbc; this.accounts=accounts; this.accountService=accountService;
    }
    public record Branch(long id, String name, String city) {}
    public record Request(UUID accountId, String fullName, String email, String phone, String requestedRole,
                          Long branchId, String branchName, String reason, String status, String accountStatus,
                          String createdAt, String reviewNote) {}
    public List<Branch> branches() {
        return jdbc.query("SELECT id,name,city FROM hotel.branches WHERE active AND deleted_at IS NULL ORDER BY id",
            (r,n)->new Branch(r.getLong(1),r.getString(2),r.getString(3)));
    }
    public void validate(RegistrationRequestDTO request) {
        if ("GUEST".equals(request.getRole())) return;
        if (request.getReason()==null || request.getReason().isBlank())
            throw new IllegalArgumentException("Vui lòng nhập thông tin công tác và lý do yêu cầu vai trò.");
        if ("ADMIN".equals(request.getRole())) {
            if (request.getBranchId()!=null) throw new IllegalArgumentException("Vai trò Admin áp dụng toàn hệ thống, không chọn chi nhánh.");
        } else if (request.getBranchId()==null || branches().stream().noneMatch(b->b.id()==request.getBranchId())) {
            throw new IllegalArgumentException("Vui lòng chọn chi nhánh đang hoạt động.");
        }
    }
    public void create(Account account, RegistrationRequestDTO request) {
        if ("GUEST".equals(request.getRole())) return;
        jdbc.update("INSERT INTO hotel.role_registration_requests(account_id,requested_role,branch_id,reason) VALUES(?,?,?,?)",
            account.getId(),request.getRole(),request.getBranchId(),request.getReason().trim());
    }
    public void requireApproved(Account account) {
        if (!"ROLE_APPLICANT".equals(account.getVaiTro())) return;
        var rows=jdbc.query("SELECT status,review_note FROM hotel.role_registration_requests WHERE account_id=?",
            (r,n)->new String[]{r.getString(1),r.getString(2)},account.getId());
        if (!rows.isEmpty() && "REJECTED".equals(rows.get(0)[0]))
            throw new AccountAccessDeniedException("REGISTRATION_REJECTED",
                "Yêu cầu cấp quyền đã bị từ chối. "+rows.get(0)[1]);
        throw new AccountAccessDeniedException("REGISTRATION_PENDING",
            "Yêu cầu đăng ký vai trò đang chờ Admin phê duyệt.");
    }
    public void checkLoginRole(Account account, String selectedRole) {
        requireApproved(account);
        if (selectedRole==null) return; // Compatibility for existing API clients.
        String actual=account.getVaiTro().replace("ROLE_","");
        if (!"ADMIN".equals(actual)) {
            var roles=jdbc.query("""
                SELECT r.code,u.active AND u.deleted_at IS NULL AND (u.locked_until IS NULL OR u.locked_until<=now())
                    AND (u.branch_id IS NULL OR (b.active AND b.deleted_at IS NULL)) AS usable
                FROM hotel.account_user_links l JOIN hotel.users u ON u.id=l.user_id
                JOIN hotel.roles r ON r.id=u.role_id LEFT JOIN hotel.branches b ON b.id=u.branch_id
                WHERE l.account_id=?
                """,(r,n)->new String[]{r.getString(1),r.getBoolean(2)?"yes":"no"},account.getId());
            if (!roles.isEmpty()) {
                if (!"yes".equals(roles.get(0)[1]))
                    throw new AccountAccessDeniedException("STAFF_INACTIVE","Hồ sơ nghiệp vụ hoặc chi nhánh đã bị khóa.");
                actual=roles.get(0)[0];
            } else if ("USER".equals(actual)) actual="GUEST";
        }
        if (!selectedRole.equals(actual))
            throw new AccountAccessDeniedException("LOGIN_ROLE_MISMATCH",
                "Tài khoản không có vai trò đã chọn. Vui lòng chọn đúng vai trò để đăng nhập.");
    }
    public List<Request> requests() {
        return jdbc.query("""
            SELECT r.*,a.ho_ten,a.email,a.so_dien_thoai,a.trang_thai,b.name AS branch_name
            FROM hotel.role_registration_requests r JOIN hotel.account a ON a.id=r.account_id
            LEFT JOIN hotel.branches b ON b.id=r.branch_id ORDER BY r.created_at DESC
            """,(r,n)->new Request(r.getObject("account_id",UUID.class),r.getString("ho_ten"),r.getString("email"),
                r.getString("so_dien_thoai"),r.getString("requested_role"),r.getObject("branch_id",Long.class),
                r.getString("branch_name"),r.getString("reason"),r.getString("status"),
                r.getString("trang_thai"),r.getString("created_at"),r.getString("review_note")));
    }
    @Transactional
    public void review(UUID id, boolean approve, String note, JwtTokenProvider.Session actor) {
        accountService.lockAdminChanges();
        UUID reviewer=accountService.requireActingAdmin(actor);
        Account target=accounts.lockById(id).orElseThrow(()->new IllegalArgumentException("Không tìm thấy tài khoản."));
        if (reviewer.equals(id)) throw new IllegalArgumentException("Không thể tự duyệt yêu cầu của chính mình.");
        var rows=jdbc.query("SELECT requested_role,branch_id,status FROM hotel.role_registration_requests WHERE account_id=? FOR UPDATE",
            (r,n)->new Object[]{r.getString(1),r.getObject(2,Long.class),r.getString(3)},id);
        if (rows.isEmpty() || !"PENDING".equals(rows.get(0)[2]))
            throw new AccountConflictException("REQUEST_ALREADY_REVIEWED","Yêu cầu không còn chờ duyệt.");
        if (!"ROLE_APPLICANT".equals(target.getVaiTro()))
            throw new AccountConflictException("REQUEST_ACCOUNT_CHANGED","Vai trò tài khoản đã thay đổi; cần kiểm tra lại.");
        if (approve) {
            if (!"DA_KICH_HOAT".equals(target.getTrangThai()) && !"CHO_XAC_THUC".equals(target.getTrangThai()))
                throw new IllegalArgumentException("Không thể duyệt tài khoản đã bị khóa.");
            String role=(String)rows.get(0)[0]; Long branch=(Long)rows.get(0)[1];
            if (branch!=null && jdbc.query("SELECT id FROM hotel.branches WHERE id=? AND active AND deleted_at IS NULL FOR SHARE",
                    (r,n)->r.getLong(1),branch).isEmpty())
                throw new IllegalArgumentException("Chi nhánh không còn hoạt động.");
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.users WHERE lower(email)=lower(?))",
                    Boolean.class,target.getEmail())))
                throw new AccountConflictException("HOTEL_IDENTITY_EXISTS","Email đã có hồ sơ nghiệp vụ; cần liên kết thủ công sau khi kiểm tra.");
            jdbc.update("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING",role,role);
            Long user=jdbc.queryForObject("""
                INSERT INTO hotel.users(email,full_name,phone,password_hash,role_id,branch_id)
                SELECT ?,?,?,?,id,? FROM hotel.roles WHERE code=? RETURNING id
                """,Long.class,target.getEmail(),target.getHoTen(),target.getSoDienThoai(),ReportIdentityService.JWT_ONLY,branch,role);
            jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)",id,user);
            target.setTrangThai("DA_KICH_HOAT");
            target.setVaiTro("ADMIN".equals(role)?"ROLE_ADMIN":"ROLE_USER");
            target.revokeTokens(); accounts.saveAndFlush(target);
            jdbc.update("DELETE FROM hotel.verification_token WHERE account_id=? AND loai_token='VERIFY_EMAIL'", id);
        } else if (note==null || note.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập lý do từ chối.");
        }
        String status=approve?"APPROVED":"REJECTED";
        jdbc.update("UPDATE hotel.role_registration_requests SET status=?,reviewed_by=?,review_note=?,reviewed_at=now() WHERE account_id=?",
            status,reviewer,note==null?"":note.trim(),id);
        jdbc.update("""
            INSERT INTO hotel.account_audit_logs(actor_account_id,target_account_id,action,before_data,after_data)
            VALUES(?,?,?,jsonb_build_object('status','PENDING'),jsonb_build_object('status',?::text,'role',?::text))
            """,reviewer,id,"ROLE_REGISTRATION_"+status,status,rows.get(0)[0]);
    }
}
