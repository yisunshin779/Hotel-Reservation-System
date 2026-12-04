# Tình trạng nối API — 04/12/2026

Nhánh tích hợp: integration/group-backend-20261204; gộp backend nhóm 83023ec và giữ giao diện/chức năng hiện tại.

## Các luồng đã nối

Bật bằng VITE_USE_MOCK_AUTH=false; cùng một JWT được gửi tới API Account và các module nghiệp vụ.

| Màn hình | API | Ghi chú |
| --- | --- | --- |
| Auth / hồ sơ / quản lý tài khoản | /api/v1/auth, /api/v1/accounts, /api/v1/admin/accounts | Vai trò nghiệp vụ và chi nhánh liên kết được trả thêm trong hồ sơ cá nhân |
| Tìm phòng | GET /api/v1/bookings/search | Giá theo đêm, sức chứa, tồn phòng, số phòng; gửi chiNhanhId để lọc từ backend. DTO bổ sung branchId và branchName |
| Đặt phòng | POST /api/v1/bookings/preview, /confirm | Báo giá/khuyến mãi/đặt cọc/trả tại khách sạn; confirm gửi quoteToken và UUID Idempotency-Key, giữ khóa khi thử lại |
| Chi tiết đơn | GET /api/v1/bookings/mine/{code} | Chi nhánh, ngày ở, loại phòng, liên hệ người ở, yêu cầu đặc biệt |
| Tra cứu và thanh toán | GET/POST /api/reservations/{code}/payments | Dùng giá/trạng thái/hạn giữ từ server; chọn toàn bộ hoặc cọc; CASH hoặc hướng dẫn chuyển khoản QR thủ công; không tự đánh dấu đã trả tiền |
| Hủy giữ phòng | POST /api/reservations/{code}/cancel | Chỉ đơn chưa thanh toán; không giả lập hoàn tiền |
| Nhận phòng | POST /api/reservations/{id}/checkin/identity, /checkin | Nhập giấy tờ và chọn phòng server trả về; id số lấy từ PaymentSummary |
| Trả phòng | GET /checkout/preview, POST /checkout/payment, POST /checkout | Xem bill, xác nhận đã nhận tiền mặt, ghi nhận với obligationKey và đóng đơn |
| Hóa đơn | GET /checkout/invoice/export | Tải HTML do backend xuất sau trả phòng |
| Dọn phòng | GET /api/v1/housekeeping/rooms, PUT /{id}/cleaning-status | Chỉ HOUSEKEEPING đúng chi nhánh; gửi expectedStatus và expectedVersion; tải lại khi xung đột |
| Báo cáo | GET /api/reports/options, /{type}/by-period, /promotions, /export | Theo quyền và chi nhánh, chọn ngày, nhóm ngày/tuần/tháng, Excel |

## Cấu hình cần có

Frontend: sao chép .env.example thành .env.local và restart Vite. File local không commit.
Backend: HOTEL_CANONICAL_BOOKING_ENABLED=true; database operational đã áp dụng migrations tới V41 của bản tích hợp (giữ V14 amenity history và V15 role requests).
Nhân viên phải có liên kết hotel.account_user_links tới hotel.users với đúng vai trò/chi nhánh.
Tài khoản cũ cần đối chiếu liên kết theo README backend; không tự gắn tài khoản chỉ vì trùng email.
Giao diện QR là hướng dẫn chuyển khoản thủ công; chưa có webhook/đối soát ngân hàng tự động. Không gọi confirm-qr giả lập để ghi nhận tiền. Backend vẫn giữ các endpoint mock phục vụ test riêng.
Backend và frontend đều cần bản tích hợp này vì search DTO và profile có thêm trường phục vụ giao diện.

## Còn thiếu hoặc chưa nối

- Đã có lịch sử đơn của khách qua GET /api/v1/bookings/history (hợp đồng giao diện cũ, page từ 0) và lịch dịch vụ qua GET /api/v1/amenity-bookings/mine; có phân trang, bộ lọc và chỉ trả dữ liệu chủ tài khoản. Danh sách đơn lễ tân chưa nối.
- Chưa có API thông báo trong ứng dụng. Worker mới gửi email; chuông mock được ẩn khi dùng backend.
- Đổi phòng: có API nhưng chưa có danh sách phòng đang gán cho đơn để chọn phòng cũ.
- Hoàn tiền và điều chỉnh hóa đơn: có API; chưa có màn hình chọn giao dịch gốc/kiểm tra hoàn tiền. Trả phòng có dư tiền sẽ yêu cầu xử lý hoàn tiền trước.
- Chưa nối Google Sign-In/link tài khoản Google (cần cấu hình client và widget).
- Catalog phòng và chi nhánh giới thiệu vẫn là dữ liệu mẫu. Sơ đồ phòng và quản lý giá/khuyến mãi chỉ có luồng demo, tạm chặn trong chế độ backend. Đánh giá sau lưu trú đã lưu thật vào bảng hotel.reviews sẵn có: khách viết ở đơn CHECKED_OUT, xem lại sau tải trang; quản lý xem theo chi nhánh, admin xem toàn hệ thống. Đánh giá mẫu trong trang giới thiệu hạng phòng vẫn là nội dung demo, chưa lấy từ danh sách đánh giá nội bộ. Đặt lịch dịch vụ ở chế độ backend đã lưu theo tài khoản trong V14; hỗ trợ chọn chi nhánh, xem lịch sử và hủy yêu cầu đang chờ xác nhận. Lịch cũ trong trình duyệt hiển thị riêng, không tự nhận là lịch của khách sạn. Dịch vụ chưa có luồng thu tiền/đối soát, trạng thái thanh toán là NOT_REQUESTED. Chi tiết phòng chuyển CTA tới tìm phòng thật.

## Đánh giá sau lưu trú — cập nhật 04/12/2026

- POST /api/v1/reviews/reservations/{id}: { rating: 1..5, comment: tối đa 500 ký tự }. Chỉ chủ đơn đã CHECKED_OUT, checkout không ở tương lai và còn trong 30 ngày được gửi. API tương thích gọi ReviewService mới, áp dụng chính sách nội dung của backend. Mỗi đơn một đánh giá; gửi lại cùng nội dung trả đánh giá đã lưu, nội dung khác trả 409.
- GET /api/v1/reviews/mine: đánh giá của tài khoản hiện tại.
- GET /api/v1/reviews: tối đa 200 đánh giá mới nhất. Admin xem toàn hệ thống; manager chỉ xem chi nhánh được liên kết. Khách bị từ chối.
- Menu Chuyến đi của bạn → Đánh giá kỳ nghỉ mở trang riêng /feedback, chỉ hiển thị kỳ nghỉ đã trả phòng và đánh giá đã gửi. Khi chưa có kỳ nghỉ phù hợp, trang giải thích điều kiện và dẫn về Đơn của tôi. Nút Viết đánh giá cũng nằm ở từng đơn đã trả phòng trong lịch sử.
- Màn hình quản lý: /dashboard/reviews. V33 bổ sung các tiêu chí đánh giá của backend; giao diện hiện gửi điểm tổng và nhận xét. Profile development cấu hình giới hạn 500 ký tự và bộ lọc nội dung mẫu; deployment cần chính sách được duyệt.
- Không dùng các ID mock như hn/dn/hcm hay 1/2/3 để tạo đơn backend.

## Kiểm tra

Build frontend và kiểm thử hợp đồng AccountBookingIntegrationTest; xem kết quả chạy thực tế trong thông báo bàn giao.
Database vận hành của nhóm chưa được tác động. Các API quản lý chi nhánh, giá/khuyến mãi, bảo trì, hỗ trợ, đổi/hủy đơn có phí, đánh giá chi tiết và walk-in đã có ở backend mới nhưng cần màn hình riêng để khai thác đầy đủ. Xem README backend cho hợp đồng.

GET /api/v1/bookings/mine mới của nhóm vẫn giữ nguyên, page từ 1. Không thay /history bằng /mine mà không chuyển kiểu dữ liệu và phân trang.
