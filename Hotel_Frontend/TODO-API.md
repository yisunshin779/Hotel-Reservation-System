# Tình trạng nối API — 04/12/2026

Nhánh tích hợp: `integration/group-backend-20261204`. Backend nhóm tại `83023ec`, giữ giao diện Sứ Hotel và bổ sung các luồng vận hành thực tế.

## Các luồng đang dùng backend

| Màn hình | Vai trò | API / hành vi |
| --- | --- | --- |
| Đăng nhập, đăng ký, hồ sơ, duyệt vai trò | Theo quyền tài khoản | JWT, xác thực email, liên kết danh tính nghiệp vụ; đăng ký nội bộ chờ Admin duyệt |
| /rooms, /rooms/:id | Công khai | GET /api/v1/bookings/search và /api/v1/room-types/hotel:{id}; phòng còn chỗ theo kỳ ở, mô tả, tiện nghi, ảnh, chính sách và đánh giá thật |
| /search, /book | Khách | Tìm phòng theo chi nhánh; preview → confirm, ưu đãi, toàn bộ/cọc/trả tại khách sạn; quoteToken và Idempotency-Key |
| /pay/:code | Chủ đơn | Chi tiết, số tiền từ server, QR chuyển khoản thủ công, CASH, đổi ngày/hạng phòng, xem phí trước khi hủy, yêu cầu hỗ trợ |
| /my-bookings, /feedback | Chủ đơn | Lịch sử, bộ lọc, đánh giá đã gửi, liên kết chi tiết kỳ nghỉ |
| Đánh giá chi tiết trong đơn | Chủ đơn đủ điều kiện | GET/POST/PUT /api/v1/bookings/mine/{code}/review; điểm tổng, sạch sẽ, vị trí, phục vụ, tiện nghi; tạo trong 30 ngày, sửa trong 7 ngày |
| Hóa đơn trong đơn | Chủ đơn đã trả phòng | GET /api/v1/bookings/mine/{code}/invoice/export; tải hóa đơn đã đóng |
| /dashboard/reservations | Lễ tân, Admin | Danh sách /api/v1/reception/reservations; lọc mã/tên/điện thoại/ngày/trạng thái; Admin lọc chi nhánh; mở đơn, sửa liên hệ/ghi chú, thu tiền mặt, đổi/hủy, khôi phục no-show |
| Nhận/trả phòng tại đơn lễ tân | Lễ tân, Admin | Xác minh giấy tờ, chọn phòng backend trả về, nhận phòng, tính bill, ghi nhận tiền mặt, đóng đơn, tải hóa đơn |
| Dịch vụ trong kỳ ở | Lễ tân, Admin | /api/reservations/{id}/services; chọn danh mục, thêm, sửa số lượng hoặc hủy dòng có lý do; vào bill checkout |
| /dashboard/walk-in | Lễ tân | Tìm khách cũ hoặc tạo Customer mới, kiểm tra tồn/giá, ưu đãi và xác nhận đơn tại quầy; không tự tạo Account |
| /dashboard/support | Lễ tân | Hộp thư yêu cầu, đọc/trả lời, đóng yêu cầu; khách xem phản hồi và mở lại trong 7 ngày |
| /dashboard/refunds | Lễ tân, Quản lý, Admin | Khoản hoàn CASH (hủy, đổi đơn, no-show, trả phòng dư tiền); lọc chi nhánh (Admin), trạng thái, mã/khách; tra cứu công nợ đơn lập phiếu hoàn dư và xác nhận chi trả tiền mặt thực tế |
| /dashboard/housekeeping | Dọn phòng, Lễ tân xem | DIRTY → CLEANING → READY; gửi expectedStatus/expectedVersion. Dọn phòng có thể báo sự cố khi đang vệ sinh phòng trống |
| /dashboard/maintenance | Lễ tân, Admin | Lịch khóa, tạo bảo trì có kiểm tra tồn/khách đang ở, kết thúc sớm khi đang hiệu lực; lễ tân nhận báo cáo sự cố |
| /dashboard/rooms | Manager, Admin | Danh mục phòng/hạng phòng: thêm, sửa thông tin/ảnh/tiện nghi, ngừng sử dụng; Manager chỉ chi nhánh được phân công |
| /dashboard/pricing | Admin | Mùa giá: tạo/sửa/ngừng, lịch giá từng đêm; khuyến mãi: tạo/sửa/tạm ngưng/áp dụng lại, điều kiện và giới hạn lượt |
| /dashboard/branches | Admin | Thêm/sửa/ngừng chi nhánh; từ chối ngừng nếu còn đơn cần phục vụ |
| /dashboard/services | Admin | Tạo danh mục dịch vụ tính phí, cập nhật đơn giá, ngừng cung cấp |
| /dashboard/reports | Manager, Admin | Báo cáo doanh thu/công suất/đơn/ưu đãi, Excel; Manager giới hạn chi nhánh |
| /dashboard/reviews, /dashboard/accounts | Theo quyền | Danh sách đánh giá theo chi nhánh/toàn hệ thống; quản lý tài khoản và yêu cầu vai trò |
| Đặt lịch tiện ích | Khách | Lịch pool/restaurant/bar/sport riêng, lưu theo tài khoản trong amenity_bookings; chưa thu tiền cho lịch yêu cầu |

## Ràng buộc tích hợp

- Bật `VITE_USE_MOCK_AUTH=false`. Dùng dữ liệu/id server; không biến ID mock hn/dn/hcm hoặc 1/2/3 thành ID nghiệp vụ.
- API lịch sử tương thích là `GET /api/v1/bookings/history`, page từ 0. API nhóm `/mine` giữ nguyên page từ 1; không thay hai hợp đồng cho nhau.
- Ghi chú/liên hệ, danh mục, giá/khuyến mãi và bảo trì dùng expectedVersion. Khi bị từ chối do dữ liệu cũ, tải lại trước khi sửa tiếp.
- Đổi đơn và hủy đơn phải xem lại báo giá/phí. Giữ đúng yêu cầu và khóa khi gửi lại sau lỗi mạng; không báo thành công trước khi server trả kết quả.
- Thu/hoàn CASH yêu cầu đánh dấu đã nhận/chi trả thực tế. UI không gọi mock QR để giả ghi nhận tiền.
- Các API management của backend chỉ cho Admin. Menu và route tuân theo quyền này; Manager chỉ có báo cáo, đánh giá và danh mục phòng thuộc chi nhánh.
- Trang phòng công khai liệt kê các hạng còn phù hợp với ngày/số khách đang chọn. Khi backend chưa có ảnh, dùng ảnh minh họa có ghi chú.
- `/branches` và nội dung giới thiệu/tiện ích vẫn là nội dung marketing mẫu; chọn chi nhánh và đặt phòng nghiệp vụ dùng ID thật từ backend.

## Các phần chưa có màn hình hoặc cần tích hợp ngoài

- Điều chỉnh hóa đơn hồi tố, đổi phòng trong thời gian đang lưu trú, quản trị audit/nhân sự chuyên sâu.
- Google Sign-In cần client ID/widget. Thông báo trong ứng dụng chưa có API chung; hiện dùng email và hộp thư hỗ trợ.
- Chưa có webhook/đối soát ngân hàng tự động; QR chỉ hướng dẫn chuyển khoản. Không coi bấm kiểm tra trạng thái là đã nhận tiền.
- Xóa vĩnh viễn danh mục không đưa vào giao diện; dùng ngừng áp dụng/sử dụng để giữ lịch sử.

## Cấu hình và kiểm chứng

Xem [README gốc](../README.md) để chạy bộ dev chung, demo và lưu ý Flyway: giữ nguyên migration nhóm V8–V39, bổ sung V40/V41 cho giao diện. Database theo lịch sử tích hợp cũ cần chuyển dữ liệu riêng. Không đổi lịch sử Flyway của DB đang dùng nhánh backend nhóm trực tiếp.

Các lượt thử trình duyệt dùng backend/database riêng, không tạo giao dịch thử trong su_hotel_local. Phạm vi gồm công khai/khách/lễ tân/Admin/Manager/dọn phòng, tạo và đổi đơn, hỗ trợ, cash thu/hoàn, walk-in, nhận/trả phòng, dịch vụ, sự cố/bảo trì, giá/ưu đãi/chi nhánh, đánh giá và hóa đơn.

Đã bổ sung hồi quy backend cho phản hồi hỗ trợ rỗng (đúng chủ đơn/chi nhánh) và đọc đánh giá trước/sau tạo/sửa. Hai lỗi 500 phát hiện khi nối UI được xử lý ở JdbcSupportRepository và ReviewService.
