package com.Hotel.Module_TaiKhoan.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.Hotel.Module_TaiKhoan.dto.AccountProfileResponseDTO;
import com.Hotel.Module_TaiKhoan.dto.UpdateProfileRequestDTO;
import com.Hotel.Module_TaiKhoan.entity.Account;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.exception.AccountConflictException;
import com.Hotel.Module_TaiKhoan.repository.AccountRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.config.SchemaCapabilities;

@Service
public class AccountService {
    static final String ADMIN = "ROLE_ADMIN";
    static final String ACTIVE = "DA_KICH_HOAT";
    static final String LOCKED = "BI_KHOA";
    static final String PENDING = "CHO_XAC_THUC";
    /** 403 code: the caller lost Admin rights, was locked, or its session was revoked before the write. */
    public static final String ADMIN_ACCESS_REVOKED = "ADMIN_ACCESS_REVOKED";
    /** Serializes every change that can remove an active Admin (pg_advisory_xact_lock key). */
    private static final long ADMIN_CHANGE_LOCK = com.Hotel.Module_TaiKhoan.repository.StaffAccountRepository.ADMIN_CHANGE_LOCK;

    private final AccountRepository accountRepository;
    private final JdbcTemplate jdbc;
    private final SchemaCapabilities schema;
    private final AccountEmailOutbox outbox;
    private final Clock clock;

    public AccountService(AccountRepository accountRepository, JdbcTemplate jdbc, SchemaCapabilities schema,
                          AccountEmailOutbox outbox, Clock clock) {
        this.accountRepository = accountRepository;
        this.jdbc = jdbc;
        this.schema = schema;
        this.outbox = outbox;
        this.clock = clock;
    }

    public AccountProfileResponseDTO getCurrentProfile(String email) {
        Account account = accountRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thông tin tài khoản."));
        return selfProfile(account);
    }

    /**
     * UC04 / OC-04.01. A linked account also updates the linked hotel.users and customers rows in the
     * same transaction, so booking and stay modules read the same contact data.
     */
    @Transactional
    public AccountProfileResponseDTO updateCurrentProfile(String email, UpdateProfileRequestDTO request) {
        Account account = accountRepository.lockByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thông tin tài khoản."));

        String name = request.getHoTen().trim();
        account.setHoTen(name);

        String phone = (request.getSoDienThoai() == null || request.getSoDienThoai().isBlank())
                ? null : request.getSoDienThoai().trim();
        account.setSoDienThoai(phone);
        if (request.getDiaChi()!=null) account.setDiaChi(request.getDiaChi().trim());
        if (request.getQuocTich()!=null) account.setQuocTich(request.getQuocTich().trim());

        String cccd = (request.getCccd() == null || request.getCccd().isBlank())
                ? null : request.getCccd().trim();

        if (cccd != null && accountRepository.existsByCccdAndIdNot(cccd, account.getId())) {
            throw new IllegalArgumentException("Số CCCD này đã được sử dụng bởi một tài khoản khác.");
        }
        account.setCccd(cccd);

        Account saved = accountRepository.saveAndFlush(account);
        Long linkedUser = linkedUser(account.getId());
        if (linkedUser != null) {
            jdbc.update("UPDATE hotel.users SET full_name = ?, phone = ? WHERE id = ?", name, phone, linkedUser);
            jdbc.update("""
                    UPDATE hotel.customers SET full_name = ?, phone = ?, address = ?, nationality = ?
                    WHERE user_id = ? AND deleted_at IS NULL
                    """, name, phone, account.getDiaChi(), account.getQuocTich(), linkedUser);
        }
        return selfProfile(saved);
    }

    public List<AccountProfileResponseDTO> getAllAccounts() {
        return accountRepository.findAll()
                .stream()
                .map(this::selfProfile)
                .toList();
    }

    /** Applies the linked business role and branch scope atomically with the login role. */
    @Transactional
    public AccountProfileResponseDTO updateAccountRole(UUID targetAccountId,String newRole,JwtTokenProvider.Session actor) {
        return updateAccountRole(targetAccountId,newRole,null,actor);
    }

    @Transactional
    public AccountProfileResponseDTO updateAccountRole(UUID targetAccountId,String newRole,Long requestedBranch,JwtTokenProvider.Session actor) {
        lockAdminChanges();
        UUID actorId=requireActingAdmin(actor);
        if(!List.of("ROLE_USER","ROLE_RECEPTIONIST","ROLE_HOUSEKEEPING","ROLE_ADMIN").contains(newRole))
            throw new IllegalArgumentException("Unsupported account role.");
        Account target=accountRepository.lockById(targetAccountId)
                .orElseThrow(()->new IllegalArgumentException("Account does not exist."));
        if(target.getId().equals(actorId))throw new IllegalStateException("An administrator cannot change their own role.");

        if ("ROLE_APPLICANT".equals(target.getVaiTro()))
            throw new AccountConflictException("USE_REGISTRATION_REVIEW","Duyet yeu cau dang ky vai tro truoc khi cap quyen.");
        Long linked=linkedUser(target.getId());
        if(linked!=null){
            var linkedRole=jdbc.query("""
                SELECT r.code,u.branch_id FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id
                WHERE u.id=? FOR UPDATE OF u
                """,(rs,row)->new AbstractMap.SimpleImmutableEntry<>(rs.getString(1),rs.getObject(2,Long.class)),linked)
                .stream().findFirst().orElseThrow(()->new AccountConflictException("LINKED_USER_MISSING","Linked business account no longer exists."));
            String currentBusinessRole=linkedRole.getKey();Long currentBranch=linkedRole.getValue();
            if(!List.of("ADMIN","RECEPTIONIST","HOUSEKEEPING").contains(currentBusinessRole)){
                if(newRole.equals(target.getVaiTro())&&requestedBranch==null)return selfProfile(target);
                throw new AccountConflictException("ROLE_MANAGED_BY_HOTEL_USERS","This linked customer role cannot be changed through staff role management.");
            }
            String desiredBusinessRole=switch(newRole){
                case "ROLE_ADMIN" -> "ADMIN";
                case "ROLE_RECEPTIONIST" -> "RECEPTIONIST";
                case "ROLE_HOUSEKEEPING" -> "HOUSEKEEPING";
                default -> throw new AccountConflictException("STAFF_ROLE_REQUIRED","A linked staff account must remain Admin, receptionist or housekeeping.");
            };
            Long desiredBranch;
            if("ADMIN".equals(desiredBusinessRole)){
                if(requestedBranch!=null)throw new AccountConflictException("ADMIN_BRANCH_NOT_ALLOWED","Chain Admin accounts cannot be assigned to a branch.");
                desiredBranch=null;
            }else{
                if(target.getVaiTro().equals(newRole)&&currentBusinessRole.equals(desiredBusinessRole)&&requestedBranch==null)
                    return selfProfile(target);
                if(requestedBranch==null)
                    throw new AccountConflictException("ACTIVE_BRANCH_REQUIRED","Select an active branch for every role change to receptionist or housekeeping staff.");
                desiredBranch=requestedBranch;
                if(desiredBranch==null || jdbc.query("SELECT id FROM hotel.branches WHERE id=? AND active AND deleted_at IS NULL FOR SHARE",
                        (rs,row)->rs.getLong(1),desiredBranch).isEmpty())
                    throw new AccountConflictException("ACTIVE_BRANCH_REQUIRED","Select an active branch for receptionist or housekeeping staff.");
            }
            if(target.getVaiTro().equals(newRole)&&currentBusinessRole.equals(desiredBusinessRole)&&Objects.equals(currentBranch,desiredBranch))
                return selfProfile(target);
            if(ADMIN.equals(target.getVaiTro())&&ACTIVE.equals(target.getTrangThai())&& !"ROLE_ADMIN".equals(newRole))
                requireAnotherActiveAdmin(target.getId());

            String before=jdbc.queryForObject("SELECT jsonb_build_object('role',r.code,'branchId',u.branch_id)::text FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?",String.class,linked);
            Long roleId=jdbc.query("SELECT id FROM hotel.roles WHERE code=? FOR SHARE",(rs,row)->rs.getLong(1),desiredBusinessRole).stream().findFirst()
                    .orElseThrow(()->new AccountConflictException("STAFF_ROLE_NOT_CONFIGURED","Required business role is not configured."));
            jdbc.update("UPDATE hotel.users SET role_id=?,branch_id=? WHERE id=?",roleId,desiredBranch,linked);
            String after=jdbc.queryForObject("SELECT jsonb_build_object('role',r.code,'branchId',u.branch_id)::text FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id WHERE u.id=?",String.class,linked);
            Long actorUser=linkedUser(actorId);
            jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?, 'STAFF_ROLE_SCOPE_CHANGED','users',?,?::jsonb,?::jsonb,?::inet)",
                    actorUser,linked,before,after,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
            String oldRole=target.getVaiTro();target.setVaiTro(newRole);target.revokeTokens();
            Account saved=accountRepository.saveAndFlush(target);
            audit(actorId,target.getId(),"ACCOUNT_ROLE_CHANGED","vai_tro",oldRole,newRole);
            return selfProfile(saved);
        }
        if(List.of("ROLE_RECEPTIONIST","ROLE_HOUSEKEEPING").contains(newRole))
            throw new AccountConflictException("STAFF_LINK_REQUIRED","A branch-scoped staff role requires a linked hotel.users staff profile; provision the employee before changing this account role.");
        if(requestedBranch!=null)
            throw new AccountConflictException("BRANCH_SCOPE_REQUIRES_STAFF_LINK","A branch can only be assigned to a linked hotel.users staff profile.");
        if(newRole.equals(target.getVaiTro()))return selfProfile(target);
        if(ADMIN.equals(target.getVaiTro())&&ACTIVE.equals(target.getTrangThai()))requireAnotherActiveAdmin(target.getId());
        String before=target.getVaiTro();target.setVaiTro(newRole);target.revokeTokens();
        Account saved=accountRepository.saveAndFlush(target);
        audit(actorId,target.getId(),"ACCOUNT_ROLE_CHANGED","vai_tro",before,newRole);
        return selfProfile(saved);
    }

    /**
     * OC-27.02 lock and unlock. Both revoke earlier tokens; unlock restores the pre-lock status. An account that
     * returns to CHO_XAC_THUC gets its verification e-mail back while its token is valid (see
     * {@link #resumeVerificationEmail}); it stays pending until the token is used.
     */
    @Transactional
    public AccountProfileResponseDTO updateAccountStatus(UUID targetAccountId, String newStatus, JwtTokenProvider.Session actor) {
        lockAdminChanges();
        UUID actorId = requireActingAdmin(actor);
        Account target = accountRepository.lockById(targetAccountId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản với ID này."));

        if (target.getId().equals(actorId)) {
            throw new IllegalStateException("Bạn không thể tự khóa hoặc thay đổi trạng thái của chính mình.");
        }
        String before = target.getTrangThai();
        boolean unlock = ACTIVE.equals(newStatus);
        if (unlock ? !LOCKED.equals(before) : LOCKED.equals(before)) {
            if (newStatus.equals(before)) {
                return AccountProfileResponseDTO.fromEntity(target);
            }
            throw new AccountConflictException("INVALID_ACCOUNT_STATUS_CHANGE",
                    "Chỉ có thể mở khóa tài khoản đang bị khóa.");
        }
        if (!unlock && ADMIN.equals(target.getVaiTro()) && ACTIVE.equals(before)) {
            requireAnotherActiveAdmin(target.getId());
        }

        String after = unlock ? statusBeforeLastLock(target.getId()) : LOCKED;
        target.setTrangThai(after);
        if (unlock) {
            // Admin kích hoạt lại tài khoản -> xóa luôn bộ đếm khóa Brute-force (nếu có)
            target.setSoLanDangNhapSai(0);
            target.setThoiGianKhoa(null);
        }
        target.revokeTokens();
        Account saved = accountRepository.saveAndFlush(target);
        if (unlock && PENDING.equals(after)) {
            resumeVerificationEmail(target.getId());
        }
        audit(actorId, target.getId(), unlock ? "ACCOUNT_UNLOCKED" : "ACCOUNT_LOCKED", "trang_thai", before, after);
        return selfProfile(saved);
    }

    /**
     * While an account is BI_KHOA, the worker ends its verification e-mail FAILED/ACCOUNT_LOCKED instead of
     * sending it. On unlock to CHO_XAC_THUC, the newest VERIFY_EMAIL token is reused when it is still valid
     * (same deadline rule as the verification API). Pending claims are fenced as FAILED/ACCOUNT_LOCKED;
     * if the token has no SENT row, a fresh delivery is queued. This also covers a final claim whose lease
     * expires during unlock. Earlier rows are never revived and attempt numbers never decrease.
     * An expired token queues nothing; OC-01.03 can issue a new verification link.
     *
     * <p>Lock order: account (already locked FOR UPDATE by the caller), then the token, then its outbox rows.
     * The worker share-locks the account before storing ACCOUNT_LOCKED, so whichever commits first is seen
     * by the other.
     */
    private void resumeVerificationEmail(UUID account) {
        var token = jdbc.query("""
                SELECT id, ngay_het_han FROM hotel.verification_token
                WHERE account_id = ? AND loai_token = 'VERIFY_EMAIL'
                ORDER BY ngay_het_han DESC, id LIMIT 1 FOR UPDATE
                """, (rs, row) -> java.util.Map.entry((UUID) rs.getObject("id"),
                        rs.getTimestamp("ngay_het_han").toLocalDateTime()), account)
                .stream().findFirst().orElse(null);
        if (token == null
                || AuthService.isExpired(token.getValue(), LocalDateTime.now(clock.withZone(ZoneId.systemDefault())))) {
            return;
        }
        List<String> rows = jdbc.queryForList("""
                SELECT status FROM hotel.account_email_outbox WHERE token_id = ? FOR UPDATE
                """, String.class, token.getKey());
        // Fence pending claims before unlocking. A final claim may expire immediately after this
        // transaction; keeping it PENDING would make the next worker exhaust it without delivery.
        // Preserve attempt numbers and create a fresh row instead of reviving an old claim.
        jdbc.update("""
                UPDATE hotel.account_email_outbox SET status = 'FAILED', locked_until = NULL,
                    last_error = 'ACCOUNT_LOCKED'
                WHERE token_id = ? AND purpose = 'VERIFY_EMAIL' AND status = 'PENDING'
                """, token.getKey());
        if (!rows.contains("SENT")) {
            outbox.enqueue(account, AccountEmailOutbox.Purpose.VERIFY_EMAIL, token.getKey());
        }
    }

    void lockAdminChanges() {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", ADMIN_CHANGE_LOCK);
    }

    /**
     * Re-checks the caller after the advisory lock: the request-time filter check can be stale when the
     * change waited for another Admin change. The caller's row is read FOR SHARE, so a concurrent password
     * reset, lock or role change of the caller either commits first (and is seen here) or waits for this
     * transaction. Lock order on this path: advisory lock, caller row (share), target row (update).
     */
    UUID requireActingAdmin(JwtTokenProvider.Session actor) {
        if (actor == null || actor.accountId() == null) {
            throw revoked();
        }
        var current = jdbc.query("""
                SELECT vai_tro, trang_thai, token_version FROM hotel.account WHERE id = ? FOR SHARE
                """, (rs, row) -> ADMIN.equals(rs.getString("vai_tro")) && ACTIVE.equals(rs.getString("trang_thai"))
                        && actor.matches(rs.getInt("token_version")), actor.accountId());
        if (current.isEmpty() || !current.get(0)) {
            throw revoked();
        }
        return actor.accountId();
    }

    private static AccountAccessDeniedException revoked() {
        return new AccountAccessDeniedException(ADMIN_ACCESS_REVOKED,
                "Quyền quản trị hoặc phiên đăng nhập của bạn không còn hiệu lực. Vui lòng đăng nhập lại.");
    }

    private void requireAnotherActiveAdmin(UUID excluded) {
        Integer others = jdbc.queryForObject("""
                SELECT count(*) FROM hotel.account
                WHERE vai_tro = 'ROLE_ADMIN' AND trang_thai = 'DA_KICH_HOAT' AND id <> ?
                """, Integer.class, excluded);
        if (others == null || others == 0) {
            throw new AccountConflictException("LAST_ACTIVE_ADMIN",
                    "Không thể khóa hoặc hạ quyền Admin đang hoạt động cuối cùng.");
        }
    }

    /** A pending account that was locked returns to pending, so unlocking never skips e-mail verification. */
    private String statusBeforeLastLock(UUID account) {
        return jdbc.query("""
                SELECT before_data->>'trang_thai' FROM hotel.account_audit_logs
                WHERE target_account_id = ? AND action = 'ACCOUNT_LOCKED'
                ORDER BY recorded_at DESC, id DESC LIMIT 1
                """, (rs, row) -> rs.getString(1), account).stream()
                .filter(PENDING::equals).findFirst().orElse(ACTIVE);
    }

    private void audit(UUID actor, UUID target, String action, String field, String before, String after) {
        jdbc.update("""
                INSERT INTO hotel.account_audit_logs(actor_account_id, target_account_id, action, before_data, after_data,ip)
                VALUES (?, ?, ?, jsonb_build_object(?::text, ?::text), jsonb_build_object(?::text, ?::text),?::inet)
                """, actor, target, action, field, before, field, after,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }

    private AccountProfileResponseDTO selfProfile(Account account) {
        var profile = AccountProfileResponseDTO.fromEntity(account);
        Long user = linkedUser(account.getId());
        if (user != null) {
            jdbc.query("SELECT r.code, u.branch_id FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id "
                    + "WHERE u.id=? AND u.active AND u.deleted_at IS NULL AND (u.locked_until IS NULL OR u.locked_until<=now())",
                    (rs, row) -> {
                        profile.setHotelIdentity(rs.getString("code"), rs.getObject("branch_id", Long.class));
                        return true;
                    }, user);
        }
        return profile;
    }

    private Long linkedUser(UUID account) {
        if (!schema.hasAccountLinks()) {
            return null;
        }
        return jdbc.query("SELECT user_id FROM hotel.account_user_links WHERE account_id = ?",
                (rs, row) -> rs.getLong(1), account).stream().findFirst().orElse(null);
    }
}
