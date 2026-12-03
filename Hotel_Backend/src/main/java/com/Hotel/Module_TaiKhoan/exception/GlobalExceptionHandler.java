package com.Hotel.Module_TaiKhoan.exception;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = {"com.Hotel.Module_TaiKhoan", "com.Hotel.Module_DatPhong", "com.Hotel.Module_ChiNhanh", "com.Hotel.Module_DichVu", "com.Hotel.Module_NhatKy", "com.Hotel.Module_KhuyenMai", "com.Hotel.Module_GiaPhong", "com.Hotel.Module_BaoTri", "com.Hotel.Module_HoTro", "com.Hotel.Module_DanhGia", "com.Hotel.Module_Phong"})
public class GlobalExceptionHandler {
    @ExceptionHandler(com.Hotel.Module_TaiKhoan.entity.StaffAccountException.class)
    public ResponseEntity<?> staffAccount(com.Hotel.Module_TaiKhoan.entity.StaffAccountException ex){
        return ResponseEntity.badRequest().body(Map.of("code","INVALID_STAFF_ACCOUNT","message",ex.getMessage(),"errors",Map.of(ex.field(),ex.getMessage())));
    }
    @ExceptionHandler(com.Hotel.Module_HoTro.entity.SupportRequest.SupportException.class)
    public ResponseEntity<?> support(com.Hotel.Module_HoTro.entity.SupportRequest.SupportException ex){var body=new java.util.LinkedHashMap<String,Object>();body.put("code",ex.code());body.put("message",ex.getMessage());body.put("errors",ex.errors());if(ex.existingRequestId()!=null)body.put("existingRequestId",ex.existingRequestId());return ResponseEntity.status(ex.status()).body(body);}
    @ExceptionHandler(com.Hotel.Module_DanhGia.entity.ReviewException.class)
    public ResponseEntity<?> review(com.Hotel.Module_DanhGia.entity.ReviewException ex){return ResponseEntity.status(ex.status()).body(Map.of("code",ex.code(),"message",ex.getMessage()));}
    @ExceptionHandler(com.Hotel.Module_BaoTri.entity.MaintenanceException.class)
    public ResponseEntity<?> maintenance(com.Hotel.Module_BaoTri.entity.MaintenanceException ex){var body=new java.util.LinkedHashMap<String,Object>();body.put("status","error");body.put("code",ex.code());body.put("message",ex.getMessage());body.putAll(ex.details());return ResponseEntity.status(ex.status()).body(body);}
    @ExceptionHandler(com.Hotel.Module_GiaPhong.entity.PriceManagementException.class)
    public ResponseEntity<?> priceManagement(com.Hotel.Module_GiaPhong.entity.PriceManagementException ex){return ResponseEntity.status(ex.status()).body(Map.of("status","error","code",ex.code(),"message",ex.getMessage(),"errors",ex.errors(),"conflicts",ex.conflicts()));}
    @ExceptionHandler(com.Hotel.Module_KhuyenMai.entity.PromotionManagementException.class)
    public ResponseEntity<?> promotionManagement(com.Hotel.Module_KhuyenMai.entity.PromotionManagementException ex){return ResponseEntity.status(ex.status()).body(Map.of("status","error","code",ex.code(),"message",ex.getMessage(),"errors",ex.errors()));}
    @ExceptionHandler(com.Hotel.Module_NhatKy.entity.AuditReadException.class)
    public ResponseEntity<?> auditRead(com.Hotel.Module_NhatKy.entity.AuditReadException ex){return ResponseEntity.status(ex.status()).body(Map.of("status","error","message",ex.getMessage()));}
    @ExceptionHandler(com.Hotel.Module_DichVu.entity.CatalogueValidationException.class)
    public ResponseEntity<?> catalogueValidation(com.Hotel.Module_DichVu.entity.CatalogueValidationException ex){return ResponseEntity.status(ex.status()).body(Map.of("status","error","message",ex.getMessage(),"errors",ex.errors()));}
    @ExceptionHandler(com.Hotel.Module_ChiNhanh.entity.BranchValidationException.class)
    public ResponseEntity<?> branchValidation(com.Hotel.Module_ChiNhanh.entity.BranchValidationException ex){return ResponseEntity.status(ex.status()).body(Map.of("status","error","message",ex.getMessage(),"errors",ex.errors()));}
    @ExceptionHandler(com.Hotel.Module_DatPhong.entity.BookingValidationException.class)
    public ResponseEntity<?> bookingValidation(com.Hotel.Module_DatPhong.entity.BookingValidationException ex){
        return ResponseEntity.badRequest().body(Map.of("status","error","message",ex.getMessage(),"errors",ex.errors()));
    }
    @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class,org.springframework.web.bind.MissingRequestHeaderException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,org.springframework.validation.BindException.class})
    public ResponseEntity<?> invalidQuery(Exception ex){
        return ResponseEntity.badRequest().body(Map.of("status","error","message","Tham số tra cứu không hợp lệ."));
    }
    /** Same status/code/message as bookingRead, plus the reservations that block OC-30.02. */
    @ExceptionHandler(com.Hotel.Module_ChiNhanh.entity.BranchDeactivationBlockedException.class)
    public ResponseEntity<?> branchDeactivationBlocked(com.Hotel.Module_ChiNhanh.entity.BranchDeactivationBlockedException ex){
        var body=new java.util.LinkedHashMap<String,Object>();
        body.put("status","error");body.put("code",ex.code());body.put("message",ex.getMessage());
        body.put("affectedBookings",ex.reservations());body.put("affectedBookingCount",ex.total());
        return ResponseEntity.status(ex.status()).body(body);
    }
    @ExceptionHandler(com.Hotel.Module_DatPhong.entity.BookingReadException.class)
    public ResponseEntity<?> bookingRead(com.Hotel.Module_DatPhong.entity.BookingReadException ex){
        return ResponseEntity.status(ex.status()).body(Map.of("status","error","code",ex.code(),"message",ex.getMessage()));
    }

    /**
     * 1. Bắt lỗi từ @Valid (MethodArgumentNotValidException)
     * Xảy ra khi Frontend gửi DTO vi phạm các luật như @NotBlank, @Email, @Pattern...
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        
        // Duyệt qua tất cả các trường bị lỗi và lấy tin nhắn (message) đã định nghĩa trong DTO
        ex.getBindingResult().getAllErrors().forEach((error) -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.put(fieldName, errorMessage);
        });

        // Đóng gói thành JSON chuẩn
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("message", "Dữ liệu đầu vào không hợp lệ");
        response.put("errors", errors); // Frontend sẽ dựa vào object errors này để báo đỏ từng ô input

        return new ResponseEntity<>(response, HttpStatus.BAD_REQUEST); // Trả về HTTP 400
    }

    /**
     * 2. Bắt lỗi logic nghiệp vụ (IllegalArgumentException & IllegalStateException)
     * Xảy ra khi AuthService chủ động ném lỗi (vd: Mật khẩu không khớp, Email đã tồn tại)
     */
    @ExceptionHandler(AccountConflictException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(AccountConflictException ex) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("code", ex.code());
        response.put("message", ex.getMessage());
        return new ResponseEntity<>(response, HttpStatus.CONFLICT);
    }

    @ExceptionHandler(AccountAccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccountAccessDeniedException ex) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("code", ex.code());
        response.put("message", ex.getMessage());
        return new ResponseEntity<>(response, HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> handleBusinessLogicExceptions(RuntimeException ex) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        
        // Lấy đúng câu thông báo tiếng Việt mà bạn đã viết trong AuthService
        response.put("message", ex.getMessage()); 

        return new ResponseEntity<>(response, HttpStatus.BAD_REQUEST); // Trả về HTTP 400
    }

    /**
     * 3. Bắt các lỗi hệ thống không lường trước được (Exception chung)
     * Tránh việc sập server hoặc rò rỉ mã nguồn ra ngoài
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGlobalException(Exception ex) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "error");
        response.put("message", "Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau.");
        
        // Trong môi trường Dev, bạn có thể print log ra console để debug
        ex.printStackTrace(); 

        return new ResponseEntity<>(response, HttpStatus.INTERNAL_SERVER_ERROR); // Trả về HTTP 500
    }

}
