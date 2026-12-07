> Chạy frontend cùng backend/database mới trên máy khác: xem [hướng dẫn tại thư mục gốc](../README.md). Không cần sao chép cấu hình hoặc dữ liệu riêng từ máy tác giả.

# Sứ Hotel Frontend

React + TypeScript + Vite.

## Chạy

    npm install
    npm run dev

Frontend dùng proxy /api của Vite để gọi backend tại 127.0.0.1:8080; có thể mở bằng http://localhost:5173 hoặc http://127.0.0.1:5173.

## Nối backend

Sao chép .env.example thành .env.local (không commit), rồi restart Vite.
VITE_USE_MOCK_AUTH=false bật các màn hình Account, tìm/giữ phòng, thanh toán, tra cứu đơn,
nhận/trả phòng, hóa đơn, dọn phòng và báo cáo. VITE_API_BASE_URL mặc định /api. Chỉ đặt URL tuyệt đối khi triển khai API ở máy chủ riêng và đã cấu hình CORS.
Đăng xuất tài khoản demo cũ và đăng nhập bằng tài khoản backend.

Backend cần HOTEL_CANONICAL_BOOKING_ENABLED=true, database operational đã migrate tới V13,
và liên kết tài khoản nghiệp vụ hợp lệ. Xem README trong Hotel_Backend.
Vai trò nghiệp vụ trong profile giúp frontend đưa lễ tân/dọn phòng/quản lý đến đúng màn hình;
quyền thực tế vẫn do backend kiểm tra.

Đăng ký cần xác minh email. Giữ lại mã đơn để tra cứu ở Đơn của tôi.
Thanh toán QR hiện là mô phỏng; tiền mặt được ghi nhận riêng bởi nhân viên.
Dữ liệu giới thiệu phòng và một số module chưa có API vẫn là dữ liệu mẫu;
xem TODO-API.md để biết phạm vi chi tiết.

## Chế độ demo

Đặt VITE_USE_MOCK_AUTH=true và restart Vite để dùng luồng mock.
Tài khoản demo: khach@example.com, letan@example.com, admin@example.com; mật khẩu 12345678.

## Build

    npm run build

## Khi đăng nhập báo lỗi kết nối

Chạy backend và PostgreSQL trước khi đăng nhập. Với máy đã chuẩn bị bộ công cụ local, từ thư mục gốc repo chạy:

    .\Hotel_Backend\scripts\start-local.ps1

Chờ backend khởi động xong tại cổng 8080. Script giữ dữ liệu trong .local/runtime và dùng hộp thư thử tại http://localhost:8025.
Sau khi sửa .env.local, restart Vite. Môi trường local nên đặt VITE_API_BASE_URL=/api để tránh khác origin giữa localhost và 127.0.0.1.
Nếu dùng URL API tuyệt đối, origin của trang frontend phải khớp HOTEL_FRONTEND_BASE_URL.

Kiểm thử thông báo lỗi (Node hỗ trợ chạy TypeScript trực tiếp, ví dụ Node 26):

    node --test tests/api-errors.test.mjs
## Mẫu chuyển khoản QR ngân hàng

Màn hình thanh toán live hiển thị QR chuyển khoản tới tài khoản nhận tiền cấu hình trong .env.local qua VITE_TRANSFER_BANK_BIN, VITE_TRANSFER_BANK_NAME, VITE_TRANSFER_ACCOUNT_NUMBER và VITE_TRANSFER_ACCOUNT_NAME. Các giá trị này được đưa vào frontend và hiển thị cho khách; không đặt mật khẩu hay khóa API tại đây.
QR được tạo tại trình duyệt bằng payload NAPAS247, kèm số tiền VND từ API (toàn bộ hoặc cọc 30%) và nội dung HRS <reservationId>. Số tài khoản được giữ dạng chuỗi để bảo toàn số 0 đầu. Có nút sao chép và tải ảnh QR. Đơn hết hạn không hiển thị QR.
Luồng chuyển khoản thật chỉ tạo thông tin chuyển tiền và đọc trạng thái đơn; không gọi endpoint confirm-qr mô phỏng. Chưa có webhook ngân hàng hoặc luồng đối soát chuyển khoản thật của nhân viên, vì vậy chuyển tiền chưa tự ghi PAID hay xác nhận giữ phòng. Giới hạn này cũng hiển thị trên màn hình; cần hoàn thiện đối soát trước khi vận hành nhận tiền cho đặt phòng thật.
Luồng tiền mặt vẫn dùng API CASH hiện có. Luồng demo với VITE_USE_MOCK_AUTH=true giữ nguyên hành vi mô phỏng.

Kiểm tra lỗi API và QR (Node 26):

    node --test tests/api-errors.test.mjs tests/vietqr.test.mjs

Bài kiểm tra QR bao gồm tài khoản có số 0 đầu, số tiền, mã tham chiếu, checksum, dữ liệu không hợp lệ và đọc lại ảnh QR bằng bộ giải mã độc lập.
## Lịch sử đặt phòng và dịch vụ

Trong menu Chuyến đi của bạn, Đơn của tôi mở danh sách phòng theo tài khoản, có bộ lọc trạng thái đặt phòng/thanh toán, phân trang, sao chép mã và mở chi tiết/thanh toán trực tiếp. Tra cứu bằng mã vẫn nằm trong mục mở rộng dưới danh sách.
Lịch dịch vụ của tôi lấy dữ liệu từ backend. Đặt lịch mới cần chọn chi nhánh, được lưu qua /api/v1/amenity-bookings và xem lại sau khi đăng nhập trên thiết bị khác. Hủy yêu cầu đang PENDING chuyển thành CANCELLED và giữ lịch sử. Lễ tân xem và duyệt yêu cầu của chi nhánh mình tại Đơn đặt tiện ích; Admin xem toàn hệ thống. Nhân viên có thể xác nhận, từ chối kèm lý do hoặc đánh dấu hoàn thành; khách thấy kết quả trong Đơn của tôi. Danh mục Dịch vụ tính phí là luồng ghi vào hóa đơn kỳ ở riêng. Dữ liệu cũ trong localStorage vẫn hiển thị riêng dưới mục Lịch cũ trên thiết bị này; chế độ demo tiếp tục lưu trên trình duyệt.
Thanh toán phòng dựa vào giao dịch PAID và hoàn tiền DONE, dùng tổng hóa đơn CLOSED nếu đã có. QR chuyển khoản thật chưa tự đối soát nên không được tự gắn PAID. Yêu cầu dịch vụ chưa có báo giá/thu tiền; hiển thị Chưa phát sinh thanh toán, không hiển thị giả giá 0 hoặc đã thu tiền.
Backend cần Flyway V40. Các API lịch sử không nhận accountId/userId từ phía khách để chọn chủ đơn.

## Demo phân quyền bằng backend thật trên máy local

Khởi động stack local, nạp inventory nếu còn trống, rồi từ thư mục gốc repo chạy:

    .\Hotel_Backend\scripts\seed-local-demo-accounts.ps1

Công cụ chỉ kết nối su_hotel_local trên 127.0.0.1:5433 và không sửa/tăng quyền tài khoản có sẵn. Nó tạo tài khoản Account đã kích hoạt, danh tính nghiệp vụ và liên kết một-một; nhân viên thuộc chi nhánh active đầu tiên. Khách có hồ sơ customer. Basic không được cấp mật khẩu demo; dùng JWT qua màn hình đăng nhập.
Tài khoản: khach@example.com (khách), letan@example.com (lễ tân), admin@example.com (admin), manager@example.com (quản lý), housekeeping@example.com (dọn phòng). Mật khẩu mẫu chung: DemoHotel123. Nếu mật khẩu đã đổi, nhập mật khẩu mới thủ công; chạy lại công cụ không đặt lại mật khẩu.
Trong .env.local đặt VITE_USE_MOCK_AUTH=false và VITE_SHOW_DEMO_ACCOUNTS=true để hiện nút điền nhanh khi mở bằng localhost/127.0.0.1. Nút chỉ điền thông tin; backend vẫn kiểm tra mật khẩu, JWT và vai trò. Bản triển khai mặc định tắt các nút này. Tài khoản tự đăng ký chọn vai trò; khách dùng được ngay, vai trò nội bộ cần Admin duyệt trước khi đăng nhập. Tài khoản demo server chung được liệt kê trong README backend, dùng mật khẩu cấu hình riêng trên Render.

## Đăng nhập và đăng ký theo vai trò

Chọn Khách hàng / Lễ tân / Quản lý / Dọn phòng / Admin trước khi nhập thông tin. POST /api/v1/auth/login nhận role (GUEST, RECEPTIONIST, MANAGER, HOUSEKEEPING, ADMIN); backend kiểm tra mật khẩu rồi đối chiếu quyền thực tế trước khi cấp JWT. role có thể bỏ qua để tương thích client cũ, nhưng không cấp thêm quyền.

POST /api/v1/auth/register nhận thêm role, branchId (nhân viên), reason (mọi vai trò nội bộ). Khách xác thực email và được tạo hồ sơ đặt phòng như cũ. Người đăng ký nội bộ mang ROLE_APPLICANT, phải xác thực email và được duyệt; không có hồ sơ nghiệp vụ hoặc JWT sử dụng được trong lúc chờ. Email xác thực dùng outbox hiện có (local xem tại http://localhost:8025).

Admin mở Dashboard → Quản lý tài khoản → Yêu cầu đăng ký vai trò để xem chi nhánh/thông tin công tác, duyệt hoặc từ chối kèm lý do. Quyền nghiệp vụ, chi nhánh, liên kết tài khoản và nhật ký duyệt được ghi trong một transaction. Tài khoản chưa xác thực email, chi nhánh ngừng hoạt động hoặc email đã có hồ sơ nghiệp vụ trùng sẽ không được tự động cấp quyền. Yêu cầu đã xử lý không được duyệt lại. Backend cần Flyway V41.
