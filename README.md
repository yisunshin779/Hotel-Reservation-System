# Sứ Hotel — Hotel Reservation System

Bản tích hợp `integration/group-backend-20261204` giữ giao diện Sứ Hotel hiện tại và ghép backend nhóm tại commit `83023ec`.

## Chạy trên máy thành viên khác

Cài Git và Docker Desktop (bật Linux containers). Tại thư mục gốc repo, chạy trong PowerShell:

```powershell
Copy-Item .env.dev.example .env.dev
docker compose --env-file .env.dev -f compose.dev.yaml up --build -d
docker compose --env-file .env.dev -f compose.dev.yaml ps
```

Chỉ cần sao chép file env lần đầu; các lần sau giữ file đã cấu hình. Lần đầu cần mạng để tải image, Maven và npm dependencies. Backend tự chạy Flyway rồi tạo dữ liệu dev nếu database còn mới.

- Website: http://localhost:5173
- Hộp thư xác thực/reset mật khẩu local: http://localhost:8025
- Backend: http://localhost:8080
- PostgreSQL dev: localhost:5434, database `su_hotel_dev`, user `hotel_admin`; mật khẩu trong `.env.dev`.

Các cổng 5173, 8080, 8025, 5434 phải còn trống. Nếu đang chạy app bằng bộ local Windows, dừng app đó trước khi chạy Docker. Database Docker dùng volume riêng, không lấy database ở cổng 5433 của máy này.

| Vai trò | Email demo |
| --- | --- |
| Khách hàng | khach@example.com |
| Lễ tân | letan@example.com |
| Quản lý | manager@example.com |
| Dọn phòng | housekeeping@example.com |
| Admin | admin@example.com |

Mật khẩu mặc định: `DemoHotel123` (đổi bằng `HOTEL_LOCAL_DEMO_PASSWORD` trước lần chạy đầu). Seed tạo 3 chi nhánh, 9 hạng phòng, 54 phòng; chỉ bật trong profile development. Seed giữ tài khoản/phòng đã có và không reset mật khẩu khi restart.

```powershell
# Xem lỗi khởi động
docker compose --env-file .env.dev -f compose.dev.yaml logs --tail=100 backend frontend
# Dừng, giữ nguyên dữ liệu
docker compose --env-file .env.dev -f compose.dev.yaml down
# Sau khi pull thay đổi mới, build lại
docker compose --env-file .env.dev -f compose.dev.yaml up --build -d
```

Không dùng `down -v` nếu cần giữ dữ liệu. Không commit `.env.dev`, `.env.local` hay thư mục `.local`. Bộ compose và tài khoản mẫu dành riêng cho phát triển; môi trường triển khai cần cấu hình riêng.

## Nâng cấp database đang có

Database của frontend cũ dùng `V14__amenity_booking_history.sql` và `V15__role_registration_requests.sql`. Bản tích hợp giữ nguyên hai migration này; các migration V14–V39 của nhánh backend nhóm được chuyển thành V16–V41. Database local theo lịch sử V15 này có thể migrate tiếp đến V41 sau khi sao lưu.

**Nếu máy đã chạy V14–V39 trực tiếp từ nhánh backend nhóm**, lịch sử Flyway khác bản tích hợp. Hãy dùng database dev mới, riêng biệt (bộ Docker ở trên), hoặc lập phương án chuyển dữ liệu có đối chiếu trước khi đổi backend. Không chạy Flyway repair, sửa checksum, sửa lịch sử migration hoặc xóa dữ liệu để bỏ qua lỗi. Xem thêm [README backend](Hotel_Backend/README.md).

## API và kiểm tra

Luồng đặt phòng hiện dùng preview → confirm của backend mới, có báo giá server, mã ưu đãi và chống tạo đơn trùng khi gửi lại. Lịch sử và đánh giá hiện tại vẫn giữ giao diện cũ; đánh giá áp dụng điều kiện backend mới (đã trả phòng, còn trong 30 ngày).

[Ma trận API giao diện và phần chưa có màn hình](Hotel_Frontend/TODO-API.md).

```powershell
cd Hotel_Frontend
npm ci
npm run build
node --test tests/*.test.mjs
cd ../Hotel_Backend
./mvnw.cmd -B -ntp test
```

Các kiểm thử integration dùng PostgreSQL nhúng tách biệt. Không trỏ test vào database có dữ liệu cần giữ.

Chuyển khoản QR trên giao diện là hướng dẫn chuyển khoản thủ công; chỉ ghi nhận đã thu tiền sau đối soát. Khai báo tài khoản nhận trong `.env.dev` nếu cần hiển thị QR. Xác thực Google và cổng thanh toán thật cần cấu hình riêng.

Bộ local Windows đã thiết lập trên máy hiện tại: [hướng dẫn backend](Hotel_Backend/README.md). Máy mới nên dùng compose để không phụ thuộc công cụ trong `.local/runtime`.

[Module Report](Hotel_Backend/src/main/java/com/Hotel/Module_Report/README.md) · [Rà soát backend và Flyway](Hotel_Backend/docs/backend_review_2026-11-23.md)


## Kiểm chứng bản tích hợp 04/12/2026

- Backend: 341 kiểm thử đạt, gồm nâng database V15 → V41, tạo database dev trống, seed lặp lại và giữ tài khoản/phòng/mật khẩu.
- Frontend: build và lint các file thay đổi đạt; 14 kiểm thử API errors/QR đạt.
- Đã chạy bản đóng gói trên PostgreSQL local, giữ nguyên tài khoản, phòng, đơn, lịch dịch vụ và yêu cầu vai trò cũ sau nâng cấp.
- Trình duyệt dùng API thật: đăng nhập 5 vai trò; lọc chi nhánh; báo giá/ưu đãi/đặt cọc; tạo đơn; đọc chi tiết/lịch sử; hủy giữ phòng; kiểm tra giao diện mobile. Giả lập mất phản hồi sau khi server tạo đơn: gửi lại đúng key/quote, chỉ phát sinh 1 đơn.
- Đăng ký → email vào hộp thư local → xác thực → đăng nhập và tạo hồ sơ khách đã kiểm tra thực tế.
- Compose đã kiểm tra cấu hình YAML; chưa chạy toàn bộ container trên máy hiện tại vì máy chưa có Docker. Cần xác nhận lượt khởi động Docker đầu tiên trên máy thành viên dùng Docker Desktop.

Các màn hình vận hành mở rộng đã nối: danh sách đơn và thu/hoàn tiền tại quầy; đặt walk-in; hộp thư hỗ trợ; danh mục phòng/hạng phòng; bảo trì và báo sự cố; giá/khuyến mãi; chi nhánh; dịch vụ và hóa đơn. Menu được giới hạn theo đúng quyền backend. Khách xem phòng/đánh giá thật, đổi hoặc hủy có báo phí, gửi hỗ trợ, đánh giá đủ tiêu chí và tải hóa đơn trong chi tiết đơn.

Chi tiết từng màn hình, quyền và phần còn cần tích hợp ngoài nằm trong [ma trận API](Hotel_Frontend/TODO-API.md).


Lượt kiểm tra các màn hình mở rộng: build/lint frontend và 14 test API/QR đạt; 150 kiểm thử tích hợp backend đạt, sau đó chạy lại hai hồi quy hỗ trợ/đánh giá sau bản vá cuối. Trình duyệt đã kiểm tra các luồng mới trên database dev riêng, gồm gửi lại thu tiền khi mất phản hồi, đổi/hủy có phí, hỗ trợ hai chiều, walk-in, bill dịch vụ, checkout, sự cố/bảo trì, giá/ưu đãi/chi nhánh, đánh giá và hóa đơn. Database ứng dụng đang dùng không chứa các giao dịch thử này.
