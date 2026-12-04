package com.Hotel.Module_DatPhong.dto;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;

/**
 * DTO vận chuyển các tiêu chí tìm kiếm phòng từ Client.
 */
public record SearchRequestDTO(
    LocalDate ngayNhan,
    LocalDate ngayTra,
    int soNguoiLon,
    int soTreEm,
    // Số phòng cần đặt. Để trống: số phòng tối thiểu đủ sức chứa (giữ hành vi cũ của search canonical).
    Integer soLuongPhong,
    Long chiNhanhId,
    String maLoaiPhong,
    BigDecimal tongGiaToiThieu,
    BigDecimal tongGiaToiDa,
    List<String> tienNghi,
    String huongNhin
) {
    /**
     * Compact Constructor: Khối mã này tự động chạy ngay khi Record được khởi tạo
     * để kiểm tra tính hợp lệ của dữ liệu (Validation) trước khi tạo ra đối tượng.
     */
    public SearchRequestDTO {
        if (ngayNhan == null || ngayTra == null) {
            throw new IllegalArgumentException("Ngày nhận và ngày trả phòng không được để trống.");
        }
        if (ngayNhan.isAfter(ngayTra) || ngayNhan.isEqual(ngayTra)) {
            throw new IllegalArgumentException("Ngày nhận phòng phải diễn ra trước ngày trả.");
        }
        if (ngayNhan.isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Không thể tìm kiếm phòng cho ngày trong quá khứ.");
        }
        if (soNguoiLon < 1) {
            throw new IllegalArgumentException("Phải có ít nhất 1 người lớn để đặt phòng.");
        }
        if (soLuongPhong != null && soLuongPhong < 1) {
            throw new IllegalArgumentException("Số phòng phải từ 1 trở lên.");
        }
        if (soTreEm < 0 || (long) soNguoiLon + soTreEm > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Số người lưu trú không hợp lệ.");
        }
        if (chiNhanhId != null && chiNhanhId < 1) throw new IllegalArgumentException("Chi nhánh không hợp lệ.");
        if ((tongGiaToiThieu != null && tongGiaToiThieu.signum() < 0)
                || (tongGiaToiDa != null && tongGiaToiDa.signum() < 0)
                || (tongGiaToiThieu != null && tongGiaToiDa != null && tongGiaToiThieu.compareTo(tongGiaToiDa) > 0)) {
            throw new IllegalArgumentException("Khoảng tổng giá kỳ ở không hợp lệ.");
        }
        tienNghi = tienNghi == null ? List.of() : tienNghi;
        if (tienNghi.stream().anyMatch(item -> item == null || item.isBlank()))
            throw new IllegalArgumentException("Tiện nghi không hợp lệ.");
        tienNghi = List.copyOf(tienNghi);
        if (maLoaiPhong != null && !maLoaiPhong.matches("hotel:[1-9][0-9]*"))
            throw new IllegalArgumentException("Mã loại phòng phải lấy từ kết quả tìm kiếm hiện tại.");
        if (maLoaiPhong != null) {
            try { Long.parseLong(maLoaiPhong.substring(6)); }
            catch (NumberFormatException ex) { throw new IllegalArgumentException("Mã loại phòng không hợp lệ."); }
        }
    }

}
