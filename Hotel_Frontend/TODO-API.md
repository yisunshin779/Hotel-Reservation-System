# Tình trạng nối API — 30/11/2026

Nhánh tích hợp: integration/backend-sync-20261130; gộp backend fc71475 với frontend main 96536dc.

## Các luồng đã nối

Bật bằng VITE_USE_MOCK_AUTH=false; cùng một JWT được gửi tới API Account và các module nghiệp vụ.

| Màn hình | API | Ghi chú |
| --- | --- | --- |
| Auth / hồ sơ / quản lý tài khoản | /api/v1/auth, /api/v1/accounts, /api/v1/admin/accounts | Vai trò nghiệp vụ và chi nhánh liên kết được trả thêm trong hồ sơ cá nhân |
| Tìm phòng | GET /api/v1/bookings/search | Giá theo đêm, sức chứa, tồn phòng, số phòng; lọc chi nhánh trên kết quả. DTO bổ sung branchId và branchName |
| Giữ phòng | POST /api/v1/bookings/hold | Idempotency-Key giữ nguyên khi thử lại cùng yêu cầu; dùng hotel:<id> từ kết quả tìm kiếm |
| Tra cứu và thanh toán | GET/POST /api/reservations/{code}/payments | Dùng giá/trạng thái/hạn giữ từ server; chọn toàn bộ hoặc cọc; CASH hoặc QR mô phỏng |
| Hủy giữ phòng | POST /api/reservations/{code}/cancel | Chỉ đơn chưa thanh toán; không giả lập hoàn tiền |
| Nhận phòng | POST /api/reservations/{id}/checkin/identity, /checkin | Nhập giấy tờ và chọn phòng server trả về; id số lấy từ PaymentSummary |
| Trả phòng | GET /checkout/preview, POST /checkout/payment, POST /checkout | Xem bill, xác nhận đã nhận tiền mặt, ghi nhận với obligationKey và đóng đơn |
| Hóa đơn | GET /checkout/invoice/export | Tải HTML do backend xuất sau trả phòng |
| Dọn phòng | GET /api/v1/housekeeping/rooms, PUT /{id}/cleaning-status | Chỉ HOUSEKEEPING đúng chi nhánh; gửi expectedStatus và expectedVersion; tải lại khi xung đột |
| Báo cáo | GET /api/reports/options, /{type}/by-period, /promotions, /export | Theo quyền và chi nhánh, chọn ngày, nhóm ngày/tuần/tháng, Excel |

## Cấu hình cần có

Frontend: sao chép .env.example thành .env.local và restart Vite. File local không commit.
Backend: HOTEL_CANONICAL_BOOKING_ENABLED=true; database operational đã áp dụng migrations tới V13.
Nhân viên phải có liên kết hotel.account_user_links tới hotel.users với đúng vai trò/chi nhánh.
Tài khoản cũ cần đối chiếu liên kết theo README backend; không tự gắn tài khoản chỉ vì trùng email.
QR là mô phỏng, không phải cổng thanh toán thật; backend có thể tắt bằng HOTEL_PAYMENT_MOCK_ENABLED=false.
Backend và frontend đều cần bản tích hợp này vì search DTO và profile có thêm trường phục vụ giao diện.

## Còn thiếu hoặc chưa nối

- Đã có lịch sử đơn của khách qua GET /api/v1/bookings/mine và lịch dịch vụ qua GET /api/v1/amenity-bookings/mine; có phân trang, bộ lọc và chỉ trả dữ liệu chủ tài khoản. Danh sách đơn lễ tân chưa nối.
- Chưa có API thông báo trong ứng dụng. Worker mới gửi email; chuông mock được ẩn khi dùng backend.
- Đổi phòng: có API nhưng chưa có danh sách phòng đang gán cho đơn để chọn phòng cũ.
- Hoàn tiền và điều chỉnh hóa đơn: có API; chưa có màn hình chọn giao dịch gốc/kiểm tra hoàn tiền. Trả phòng có dư tiền sẽ yêu cầu xử lý hoàn tiền trước.
- Chưa nối Google Sign-In/link tài khoản Google (cần cấu hình client và widget).
- Catalog phòng và chi nhánh giới thiệu vẫn là dữ liệu mẫu. Sơ đồ phòng, quản lý giá/khuyến mãi và đánh giá chỉ có luồng demo, tạm chặn trong chế độ backend để tránh báo thành công giả. Đặt lịch dịch vụ ở chế độ backend đã lưu theo tài khoản trong V14; hỗ trợ chọn chi nhánh, xem lịch sử và hủy yêu cầu đang chờ xác nhận. Lịch cũ trong trình duyệt hiển thị riêng, không tự nhận là lịch của khách sạn. Dịch vụ chưa có luồng thu tiền/đối soát, trạng thái thanh toán là NOT_REQUESTED. Chi tiết phòng chuyển CTA tới tìm phòng thật.
- Không dùng các ID mock như hn/dn/hcm hay 1/2/3 để tạo đơn backend.

## Kiểm tra

Build frontend và kiểm thử hợp đồng AccountBookingIntegrationTest; xem kết quả chạy thực tế trong thông báo bàn giao.
Chưa xác nhận luồng trên database vận hành của nhóm.
