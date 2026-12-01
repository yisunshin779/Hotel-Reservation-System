# Sứ Hotel Frontend

React + TypeScript + Vite.

## Chạy

    npm install
    npm run dev

Frontend cần chạy tại http://localhost:5173 theo cấu hình CORS backend.

## Nối backend

Sao chép .env.example thành .env.local (không commit), rồi restart Vite.
VITE_USE_MOCK_AUTH=false bật các màn hình Account, tìm/giữ phòng, thanh toán, tra cứu đơn,
nhận/trả phòng, hóa đơn, dọn phòng và báo cáo. VITE_API_BASE_URL mặc định http://localhost:8080/api.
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
