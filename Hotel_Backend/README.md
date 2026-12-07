# Backend hệ thống đặt phòng khách sạn

Xem [hướng dẫn chạy và trạng thái bàn giao](../README.md). Migration nhóm V8–V39 được giữ nguyên; giao diện bổ sung V40 (lịch dịch vụ) và V41 (yêu cầu vai trò). Sau các bước nâng cấp nghiệp vụ bên dưới, chạy tiếp đến V41 trước khi bật ứng dụng tích hợp. Database theo lịch sử tích hợp cũ cần chuyển dữ liệu riêng; xem cảnh báo trong README gốc.

Backend dùng Java 17, Spring Boot và PostgreSQL. Xem tiến độ, ma trận API và kết quả kiểm thử trong [báo cáo rà soát 23/11/2026](docs/backend_review_2026-11-23.md).

## Đăng ký và email trên Render

Khách đăng ký xong có thể đăng nhập ngay. Yêu cầu đăng ký nhân viên vẫn cần Admin duyệt, không cần xác thực email trước khi duyệt. Khách cũ còn ở trạng thái `CHO_XAC_THUC` được kích hoạt khi đăng nhập đúng mật khẩu; Admin có thể duyệt yêu cầu nhân viên cũ. Liên kết xác thực đã phát hành trước đây vẫn được chấp nhận để không làm hỏng email cũ.

Quên mật khẩu vẫn gửi liên kết dùng một lần, có hiệu lực 30 phút. Trên Render Free, cấu hình dịch vụ email qua HTTPS (Resend): xác minh tên miền gửi trong Resend, tạo API key có quyền gửi, rồi đặt `HOTEL_RESEND_API_KEY` và `HOTEL_MAIL_FROM` (ví dụ `Sứ Hotel <no-reply@ten-mien-da-xac-minh>` ) trong **Environment của backend trên Render**. Đặt `HOTEL_FRONTEND_BASE_URL` thành URL Vercel thực tế và giữ `HOTEL_NOTIFICATIONS_ENABLED=true`; sau đó redeploy backend và thử “Quên mật khẩu” với một tài khoản đang hoạt động. Không đưa API key vào Vercel hoặc Git. Nếu chưa đặt API key, backend tiếp tục dùng SMTP để phát email tại local qua Mailpit. Một tài khoản Resend chưa xác minh tên miền chỉ gửi thử giới hạn, chưa gửi được tới khách bất kỳ.

## Tài khoản demo trên server chung

Trong **Environment của backend Render**, đặt `HOTEL_DEMO_ACCOUNTS_ENABLED=true` và `HOTEL_DEMO_PASSWORD` thành mật khẩu riêng có ít nhất 12 ký tự Latin và số. Redeploy backend một lần. Seed tạo năm tài khoản dùng chung trong database server, không tạo thêm chi nhánh/phòng và không thay đổi tài khoản hay mật khẩu đã tồn tại:

| Vai trò | Email |
| --- | --- |
| Khách | `demo-khach@suhotel.test` |
| Lễ tân | `demo-letan@suhotel.test` |
| Quản lý | `demo-quanly@suhotel.test` |
| Dọn phòng | `demo-donphong@suhotel.test` |
| Admin | `demo-admin@suhotel.test` |

Ba tài khoản nhân viên được gắn vào chi nhánh đang hoạt động có ID nhỏ nhất. Nếu database chưa có chi nhánh hoạt động, seed chỉ tạo Khách và Admin; tạo chi nhánh trong trang Admin rồi restart backend để tạo ba tài khoản còn lại. Sau khi seed xong, có thể tắt `HOTEL_DEMO_ACCOUNTS_ENABLED`; tài khoản đã tạo vẫn còn trong database. Email `.test` chỉ dùng đăng nhập demo, không nhận được thư đặt lại mật khẩu. Hãy khóa hoặc xóa các tài khoản demo sau buổi báo cáo.

| Phạm vi | Dữ liệu và xác thực hiện tại |
| --- | --- |
| Account và Booking | JWT từ `hotel.account`. Chế độ canonical ghi đơn vào `hotel.reservations` và trả mã UUID. Chế độ cũ ghi vào `hotel.reservation`. |
| Payment và lưu trú | HTTP Basic hoặc Bearer đã liên kết với `hotel.users` khi bật chế độ canonical. Payment nhận UUID hoặc bigint. API lưu trú dùng bigint. |
| Report | HTTP Basic hoặc Bearer đã liên kết khi bật chế độ canonical. Quyền Admin hoặc Manager. Manager chỉ xem chi nhánh của mình. |

## Bật luồng Booking canonical

1. Áp dụng Flyway đến V38, xử lý tên dịch vụ trùng theo mục «Đối soát tên dịch vụ trước V39», rồi áp dụng V39 trên database đã được kiểm tra. V14 bổ sung hồ sơ/đổi email; V15 bổ sung mô tả hướng nhìn và ảnh loại phòng; V16 bổ sung cấu hình và snapshot chính sách hủy; V36 đặt mặc định tạm thời và xử lý các đơn cũ thiếu snapshot; V37 xếp thông báo hết hạn giữ phòng cho khách cùng giao dịch hủy; V38 thêm chính sách phí no-show theo loại phòng và snapshot vào dòng đơn; V39 thêm unique index tên dịch vụ theo chi nhánh và nhóm chuẩn. V12 gắn lựa chọn thanh toán với việc hủy đơn và thêm trạng thái retry cho outbox. V13 thêm thu hồi phiên JWT, audit Account, hàng chờ duyệt liên kết và outbox email Account. Backend dừng khi khởi động nếu bật canonical mà thiếu V11, có `hotel.account` mà thiếu V13, hoặc có bảng Payment/outbox nghiệp vụ mà thiếu V12. Ở chế độ vận hành (`HOTEL_SCHEMA_MODE=operational`, mặc định), backend còn dừng nếu thiếu hẳn một bảng mà Payment hoặc Checkout dùng, gồm `payment_intents`, `booking_confirmation_requests`, `invoice_delivery_requests`; thông báo nêu bảng và script tạo nó (`06_stay_contracts.sql`, `07_payment.sql`, đều nằm trong V8). Các kiểm tra đọc catalog (bảng, hàm `release_payment_selections`, thân `cancel_reservation` và `expire_holds`, các cột worker của hai outbox), nên vẫn chặn khi Flyway tắt và DB được migrate bằng CLI. Canonical cũng yêu cầu metadata V15, snapshot V16, trigger mặc định chính sách hủy V36, `expire_holds` ghi thông báo V37, bảng/trigger chính sách no-show V38 và index `uq_services_group_name` V39 đang được bật. Chỉ profile `report-demo` đặt `report-only`: DB báo cáo (`01_schema.sql` và dữ liệu báo cáo) được miễn các bảng Payment/Checkout, nhưng đối tượng đã có vẫn được kiểm tra và không được bật canonical; vì vậy `report-only` không bị buộc V37–V39. Đặt `HOTEL_CANONICAL_BOOKING_ENABLED=true` để chuyển search và hold sang cùng nguồn dữ liệu mà Payment sử dụng.
2. Khi khách đăng ký bằng email hoặc Google, backend tạo danh tính `GUEST`, hồ sơ khách và liên kết trong cùng giao dịch nếu email tương ứng còn trống trong `hotel.users`. Đăng ký bằng email không cần link xác thực; mật khẩu tiếp tục do Account quản lý. Danh tính mới chỉ xác thực nghiệp vụ bằng Bearer.
3. Với người dùng đã tồn tại, sau khi xác minh danh tính và quyền, tạo liên kết một-một trong `hotel.account_user_links`. Việc trùng email tự nó không tạo liên kết. Kiểm tra hồ sơ `customers` cho khách và chi nhánh cho nhân viên.
4. Dùng `GET /api/v1/bookings/search` để lấy mã loại phòng `hotel:<id>`. Tham số tùy chọn `soLuongPhong` lọc theo số phòng cần đặt. Kết quả có `tongGiaKyO` và `giaTheoDem` tính theo giá từng đêm, cùng cách tính với hold. Gửi mã đó tới `POST /api/v1/bookings/hold`. `soKhach` mặc định là 1. Header `Idempotency-Key` dạng UUID là bắt buộc: thiếu hoặc sai trả 400, gửi lại cùng nội dung trả cùng mã đơn, cùng khóa với nội dung khác trả 409. Search và hold dùng chung giới hạn `HOTEL_BOOKING_MAX_NIGHTS` (mặc định 90 đêm, là mặc định kỹ thuật vì repo chưa quy định giới hạn nghiệp vụ). Vượt giới hạn trả 400 với nội dung bắt đầu bằng `STAY_TOO_LONG`, trước khi truy vấn tồn, tính giá hoặc ghi giữ chỗ. Với hold, thứ tự là: khóa và cấu trúc nội dung, hồ sơ khách, tra replay theo khách và khóa, rồi mới đến giới hạn số đêm. Giới hạn chỉ áp cho hold mới: gửi lại đúng nội dung với khóa đã dùng vẫn trả mã đơn đã lưu sau khi giới hạn bị giảm; khóa đã dùng với nội dung khác trả 409 kể cả khi nội dung đó vượt giới hạn.
5. Dùng mã UUID trả về với `/api/reservations/{id}/payments`. Dùng `reservationId` bigint trong phản hồi Payment cho API lưu trú. `POST /api/reservations/{id}/cancel` cho phép chủ đơn hủy giữ chỗ chưa thu tiền, kể cả gửi lại cùng thao tác. Hủy đơn đã xác nhận hoặc đã trả tiền cần quy trình riêng.
6. Sau checkout, nhân viên `HOUSEKEEPING` đúng chi nhánh đọc phòng qua `GET /api/v1/housekeeping/rooms` (lọc tùy chọn `?cleaningStatus=DIRTY`) hoặc `GET /api/v1/housekeeping/rooms/{id}`; mỗi phòng có `version` (`hotel.rooms.version`). Sau đó gọi `PUT /api/v1/housekeeping/rooms/{id}/cleaning-status` lần lượt với `{"expectedStatus":"DIRTY","expectedVersion":<version>,"cleaningStatus":"CLEANING"}` và `{"expectedStatus":"CLEANING","expectedVersion":<version mới>,"cleaningStatus":"READY"}`. `expectedVersion` là bắt buộc. Phản hồi có `version` mới và `changed`. API chỉ cập nhật phòng trống, trả 409 `INVALID_CLEANING_TRANSITION` khi nhảy bước, 409 `STALE_CLEANING_STATUS` khi trạng thái hoặc phiên bản khác giá trị gửi lên (kể cả yêu cầu của lượt lưu trú trước khi phòng lại `DIRTY`), trả `changed=false` khi gửi lại đúng bước vừa áp dụng, và ghi audit (trạng thái và phiên bản trước/sau) khi thay đổi.

V11 giữ lại đơn cũ và các nguồn danh tính để chuyển tiếp. Chuyển đơn lịch sử và liên kết tài khoản cũ cần đối chiếu chủ đơn, giá, chi nhánh và quyền. Cần giữ chế độ mặc định trên môi trường cũ đến khi các liên kết cần thiết đã được xác minh.

### Đối soát tên dịch vụ trước V39

Chạy Flyway đến V38 trước khi đối soát. Với Flyway CLI, dùng `-target=38 migrate` để dừng trước V39. Cột `service_group` có từ V35. V39 so sánh tên trong từng chi nhánh và nhóm chuẩn, bỏ khoảng trắng đầu/cuối và quy đổi chữ hoa ASCII và tiếng Việt kể cả khi locale là `C`. Dấu tiếng Việt vẫn được giữ. Dịch vụ đã ngưng vẫn được so sánh nếu chưa xóa (`deleted_at IS NULL`). Chạy truy vấn chỉ đọc sau trên DB đã nâng đến V38.

```sql
WITH service_names AS (
    SELECT branch_id, service_group, id, active,
           lower(translate(btrim(name),
               'ABCDEFGHIJKLMNOPQRSTUVWXYZĐÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴ',
               'abcdefghijklmnopqrstuvwxyzđàáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ')) AS normalized_name
    FROM hotel.services
    WHERE deleted_at IS NULL
)
SELECT branch_id, service_group, normalized_name,
       array_agg(id ORDER BY id) AS service_ids, array_agg(active ORDER BY id) AS active
FROM service_names
GROUP BY branch_id, service_group, normalized_name
HAVING count(*) > 1;
```

Nếu còn xung đột, V39 dừng và liệt kê ID, nhãn nhóm, trạng thái hoạt động và số lần sử dụng. Trong mỗi nhóm trùng, giữ tối đa một bản ghi với tên đang xung đột và đổi tên các bản ghi còn lại theo tên đã được nghiệp vụ duyệt (`UPDATE hotel.services SET name='<tên đã duyệt>', version=version+1 WHERE id=<id>`). Việc đổi tên giữ nguyên ID, `service_usages` và hóa đơn. Chỉ dịch vụ chưa từng dùng mới có thể xóa qua OC-26.04. Ngưng dịch vụ vẫn để tên đó trong danh mục. Chạy lại truy vấn sau khi sửa từng nhóm và chỉ áp dụng V39 khi truy vấn trả về 0 dòng.

Nếu DB đã áp dụng một bản V39 trước khi bổ sung chuẩn hóa tiếng Việt, đối chiếu checksum và định nghĩa index trước khi nâng cấp. DB đó cần migration bổ sung để đổi cách chuẩn hóa và dựng lại index sau khi đối soát dữ liệu.

## Chạy và kiểm thử

- Dùng [mẫu biến môi trường](.env.example) để cấu hình tiến trình. Mọi lần chạy backend cần khóa JWT ngẫu nhiên ít nhất 32 byte UTF-8. Giữ phòng theo luồng cũ cần Redis.
- Với DB trống hoặc DB có dữ liệu, làm theo [hướng dẫn Flyway](docs/backend_review_2026-11-23.md#c-database-và-triển-khai). Profile production dùng Hibernate `validate`.
- Từ thư mục này, chạy `mvn test` hoặc `.\mvnw.cmd test`. Riêng `StayIntegrationTest` cần `HOTEL_TEST_DB_URL` trỏ đến PostgreSQL riêng có database tên `hotel_lifecycle_test`. Suite xóa schema `hotel` trong database đó rồi dựng lại từ `01`, `02`, `05`–`08` và V12 trước khi Spring khởi động, vì khởi động ở chế độ vận hành cần đủ bảng Payment/Checkout. Các suite Payment, Invoice Adjustment, Report (chế độ `report-only`), Account/Booking và notification dùng PostgreSQL nhúng.
- Lần chạy `mvn -o '-Dhotel.build.directory=.local/backend-repair-build' clean package` sau đợt sửa bổ sung 24/11/2026 (mục J của báo cáo) đạt 159 test, 0 thất bại, 0 lỗi, 0 bỏ qua (mốc trước đợt bổ sung: 142; trước đợt 24/11: 124). Kịch bản tích hợp đi từ đăng ký và xác minh email tới đặt phòng, thanh toán, check-in, hóa đơn đóng, dọn phòng `DIRTY → CLEANING → READY` và email xác nhận, hóa đơn. Luồng kiểm thử dùng mail sender giả lập và thanh toán tiền mặt ghi nhận trong hệ thống.
- Email được gửi qua outbox bởi worker nền (`HOTEL_NOTIFICATIONS_ENABLED`), theo cơ chế ít nhất một lần. Mọi mốc thời gian điều phối hàng đợi (hạn gửi khi xếp hàng, kiểm tra đến hạn, claim, gia hạn lease, backoff, `sent_at`, tuổi hàng chờ) lấy từ PostgreSQL (`clock_timestamp()`), nên nhiều instance lệch đồng hồ vẫn thống nhất về lease. Worker lấy từng message ngay trước khi xử lý, gia hạn lease chỉ khi vẫn sở hữu claim và lease chưa hết, rồi mới gọi SMTP. `HOTEL_NOTIFICATIONS_MAX_ATTEMPTS` là số lần claim tối đa của một message; lỗi render, lỗi SMTP và lease hết mà không có kết quả đều tính một lượt. Message đã dùng hết lượt và hết lease chuyển `FAILED`/`ATTEMPTS_EXHAUSTED` và không bị claim lại. Email xác minh của tài khoản đang bị khóa được đóng `FAILED`/`ACCOUNT_LOCKED`; khi Admin mở khóa về `CHO_XAC_THUC` và token còn hạn, email được xếp lại với token hiện có. Lease (`HOTEL_NOTIFICATIONS_LEASE_SECONDS`, mặc định 300) phải dài hơn tổng timeout SMTP, nếu không backend dừng khi khởi động. Link xác minh và đặt lại mật khẩu đã quá hạn khi tới lượt gửi được đóng với `FAILED`/`TOKEN_EXPIRED`. JWT phát hành trước khi đặt lại mật khẩu, đổi vai trò, khóa hoặc mở khóa bị từ chối. Danh sách hợp đồng thay đổi và bảng theo dõi #1–#19 nằm ở [mục F–G của báo cáo rà soát](docs/backend_review_2026-11-23.md#f-hợp-đồng-thay-đổi-cho-người-gọi).
- Nếu IDE tự build vào `target/`, chạy Maven với `-Dhotel.build.directory=<thư mục khác>` để tránh class do trình biên dịch IDE ghi đè.

## Cấu hình bổ sung ngày 24/11/2026

| Biến | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `HOTEL_PAYMENT_MOCK_ENABLED` | `true`; `false` trong profile `production` | Cho phép ghi thanh toán và hoàn tiền giả lập `MOCK_QR`, `MOCK_CARD`. Khi tắt, mọi thao tác ghi giả lập trả 409 `MOCK_PAYMENT_DISABLED` trước khi ghi payment, refund, trạng thái đơn, audit hoặc outbox. Tiền mặt và đọc dữ liệu lịch sử không đổi. |
| `HOTEL_BOOKING_MAX_NIGHTS` | `90` | Số đêm tối đa cho search và hold canonical (phải ≥ 1). |
| `HOTEL_SMTP_CONNECT_TIMEOUT_MS`, `HOTEL_SMTP_READ_TIMEOUT_MS`, `HOTEL_SMTP_WRITE_TIMEOUT_MS` | `10000` mỗi biến | Timeout hữu hạn của JavaMail (`mail.smtp.connectiontimeout`, `timeout`, `writetimeout`). |
| `HOTEL_NOTIFICATIONS_LEASE_SECONDS` | `300` | Lease của một message trong outbox; phải lớn hơn tổng ba timeout SMTP. Lease tính theo giờ PostgreSQL. |
| `HOTEL_SCHEMA_MODE` | `operational`; `report-only` trong profile `report-demo` | `operational`: khởi động cần đủ bảng Payment/Checkout và V12. `report-only`: DB chỉ phục vụ báo cáo, không được bật cùng canonical. Giá trị khác làm khởi động thất bại. |

## Tài liệu nghiệp vụ

OC-30.01 đã triển khai qua V23 trong `Module_ChiNhanh`: `GET /api/v1/management/branches` và `/{id}` trả thông tin,
số phòng/trạng thái/version. `POST /api/v1/management/branches` và `PUT /{id}` nhận
`{name,address,city,phone,checkinTime,checkoutTime,expectedVersion?}`; PUT bắt buộc expectedVersion hiện tại.
Chỉ Admin chuỗi được thao tác; service kiểm tra lại danh tính và quyền trong giao dịch qua module tài khoản.
Tên chuẩn hóa khoảng trắng/hoa thường phải duy nhất, cập nhật tên chính nó hợp lệ. Lỗi theo trường trả errors;
phiên bản cũ trả 409 `STALE_BRANCH_VERSION`. Tạo/sửa ghi audit trước/sau, không sửa trạng thái hoạt động.
OC-30.02 đã có `POST /api/v1/management/branches/{id}/deactivate` với expectedVersion. Đây là ngưng mềm; chặn khi chi nhánh còn CHECKED_IN hoặc đơn CONFIRMED/PENDING_PAYMENT còn hạn có ngày nhận từ hôm nay theo múi giờ chi nhánh. Trigger V35 đồng bộ việc tạo đơn với ngưng chi nhánh; giữ lịch sử và không ghi audit lặp.

UC20.02 V22 đã có xử lý tự động theo báo cáo. `HOTEL_NO_SHOW_ENABLED=true` mặc định; job chỉ chạy khi
schema ở chế độ operational và `HOTEL_CANONICAL_BOOKING_ENABLED=true`. Có thể đặt `HOTEL_NO_SHOW_ENABLED=false`
để tạm dừng. Chu kỳ kỹ thuật `HOTEL_NO_SHOW_SCAN_MS=60000`.
Job kiểm tra deadline bằng giờ PostgreSQL, mỗi đơn một giao dịch, khóa SKIP LOCKED; chỉ xử lý CONFIRMED chưa
check-in và chưa có kết quả no-show. Phí mặc định theo báo cáo là giá đã chốt của đêm đầu nhân số phòng.
Không tạo khoản thu cho đơn chưa thực thu. Nhả tồn, hoàn lượt mã, kết quả phí, hoàn qua UC11 và thông báo cùng giao dịch.
Hoàn CASH chờ lễ tân, MOCK giả lập ngay; kết quả no-show giữ bất biến. D06 đã chốt khôi phục giữ nguyên phí và
lịch sử hoàn; `POST /api/v1/reception/reservations/{code}/no-show/restore` đã kiểm tra tồn rồi khôi phục trạng thái.
Không cấu hình mức phí khác vì báo cáo chỉ nêu chính sách mặc định đêm đầu.

UC20.01 đã có `PUT /api/reservations/{id}/arrival-deadline` nhận `{deadline,expectedVersion,reason?}`, dành cho lễ tân đúng chi nhánh. `deadline` là thời điểm ISO có múi giờ; mặc định là 23:59 ngày nhận theo múi giờ chi nhánh. Theo D05, hạn mới phải sau hạn cũ, còn trong tương lai và trước giờ checkout chi nhánh. Service tăng version và audit; chưa chạy test trong lượt cập nhật này.

UC07 canonical dùng `POST /api/v1/bookings/preview` với `{draft,guest,specialRequests,promotionCode,paymentMode}` và `/confirm` với `{request,quoteToken}` cùng UUID `Idempotency-Key`. Preview/confirm cùng tính giá, tồn và audience khuyến mãi; xác nhận kiểm tra lại snapshot trong giao dịch. `PAY_AT_HOTEL` xác nhận ngay; `FULL`/`DEPOSIT` tổng dương giữ chỗ 15 phút để thanh toán UC08; tổng sau giảm bằng 0 xác nhận ngay, không tạo Payment hoặc hold theo D-2026-12-02-09. Người ở tách khỏi hồ sơ và xác minh giấy tờ UC16.

UC07/UC25 hỗ trợ `customerScope`: `ALL_CUSTOMERS`, `FIRST_TIME_CUSTOMERS` (0 đơn CHECKED_OUT), `RETURNING_CUSTOMERS` (1–2), `FREQUENT_CUSTOMERS` (từ 3), `VIP` (`customers.vip=true`). V35 lưu audience; preview và confirm dùng cùng điều kiện, mã đã sử dụng không đổi audience. `/api/v1/bookings/promotion-preview` là API chỉ đọc, không giữ tồn hoặc lượt mã.

### Bổ sung theo báo cáo BTL ngày 01/12/2026

Checkpoint ngày 01/12: branch làm việc khi đó là `implementation/report-requirements` trên nền `fc71475`. Các cập nhật tiếp theo, gồm V35/V36 và các thay đổi OC mới nhất, nằm trên branch `fix/quang_anh`.
File tiến độ ngoài repo tại `pttkht/docs/backend_implementation_status_2026-11-14_updated.docx`
được cập nhật cùng bản sao trong thư mục `docs` của backend. Các số liệu test 24/11 ở trên là lịch sử;
kết quả đợt mới được ghi riêng khi kiểm thử hoàn tất.

Migration mới V14 bổ sung địa chỉ, quốc tịch và email chờ xác minh theo UC04. Không thay V8–V13.

V15 bổ sung `room_types.view_description` và `images` theo UC05/UC06/UC22. Search canonical
đã hỗ trợ GET công khai và các tham số tùy chọn `chiNhanhId`, `maLoaiPhong` (`hotel:<id>`),
`tienNghi` (lặp tham số để chọn nhiều tiện nghi), `huongNhin`, `tongGiaToiThieu`, `tongGiaToiDa`.
Hai tham số giá lọc tổng giá kỳ ở của số phòng được báo, tính theo `nightly_rate` từng đêm.
Kết quả sắp theo tổng giá tăng dần, cùng giá thì theo ID loại phòng; có thêm `chiNhanhId`, `tenChiNhanh`.
Không có kết quả trả `[]`. Search không giữ phòng; POST hold vẫn yêu cầu đăng nhập và Idempotency-Key.
Các bộ lọc này thuộc chế độ canonical; không thay dữ liệu đặt phòng legacy.

UC06 dùng `GET /api/v1/room-types/hotel:<id>` công khai, bắt buộc `ngayNhan`, `ngayTra`;
tùy chọn `soNguoiLon`, `soTreEm`, `soLuongPhong`, `reviewPage`. API trả metadata, chính sách hiện hành,
giá từng đêm, tồn và gợi ý cùng chi nhánh khi hết phòng; đánh giá từ đơn đã checkout, 10 đánh giá/trang.

UC09 dùng `GET /api/v1/bookings/mine` với Bearer của chủ đơn: 10 đơn/trang, mới nhất trước,
tùy chọn `status`, `from`, `to` (ngày nhận phòng), `keyword`, `page`. `GET /api/v1/bookings/mine/{code}`
trả chi tiết, snapshot chính sách, payment/refund, dịch vụ và gán phòng. Đơn của người khác trả 404.
OC-09.02 đã nối chi tiết đơn và các actions theo quyền/trạng thái: PAYMENT, CANCEL, CHANGE, SUPPORT, REVIEW/EDIT_REVIEW khi D11 được cấu hình, và INVOICE khi hóa đơn đã CLOSED. Có GET JSON và export HTML UTF-8; receipt API chưa có kiểm thử riêng nên status vẫn một phần.

UC10/11 policy được nhóm tạm chốt theo ủy quyền tại D-2026-12-02-11, để người dùng xem xét sau. V36 đặt mặc định cho loại phòng hiện có và mới: miễn phí đến đúng thời điểm trước giờ nhận 24 giờ; sau mốc đó, phí hủy bằng 20% tổng giá phòng sau giảm, phân bổ theo subtotal từng loại phòng và làm tròn tổng phí đến hai chữ số. Admin có thể cấu hình từng loại phòng qua `PUT /api/v1/management/room-types/{id}/cancellation-policy` với `{freeBeforeHours,lateFeePercent}`; GET cùng URL đọc cấu hình. Thay đổi chỉ áp dụng lần đặt mới; trigger snapshot V16 giữ chính sách đã chốt trên đơn.

V36 gán chính sách miễn phí (0 giờ, 0%) cho đơn PENDING_PAYMENT/CONFIRMED cũ thiếu snapshot, không áp hồi tố phí mới; lịch sử đã checkout/hủy/no-show không bị sửa. Loại phòng mới nhận mặc định 24 giờ/20%. No-show UC20 là chính sách riêng, không dùng mức phí hủy này.

`GET /api/v1/bookings/mine/{code}/cancellation-preview` trả báo phí chỉ đọc cho chủ đơn đang PENDING_PAYMENT hoặc CONFIRMED. Đúng mốc 24 giờ vẫn miễn; sau mốc, áp tỷ lệ trên tổng giá phòng sau giảm. Phí giữ lại không vượt tiền đã thu; đơn chưa thu không tạo khoản nợ. Refund DONE/PENDING hiện có được tính một lần; nếu tổng nghĩa vụ hoàn cũ vượt số được hoàn, API dừng với lỗi để đối soát. Lễ tân/Admin có thể miễn phí tại quầy khi gửi lý do; audit lưu phí chính sách và phần miễn. Đây là quy tắc triển khai tạm thời do nhóm tự chốt, không phải nguyên văn báo cáo và có thể được xem xét lại.

V17 bổ sung kết quả hủy bất biến và outbox thông báo sự kiện đặt phòng. Canonical cần migrate đến V17.
`POST /api/v1/bookings/mine/{code}/cancel` nhận header `Idempotency-Key` UUID và body
`{reason,expectedFee,expectedRefundTotal}` lấy từ báo phí. Backend khóa đơn và tính lại tiền;
báo phí đổi trả 409 `CANCELLATION_QUOTE_CHANGED`. Hủy, nhả tồn, hoàn lượt mã giảm, tạo khoản hoàn,
audit và thông báo cùng giao dịch. Gửi lại đúng khóa/nội dung trả kết quả cũ và trạng thái hoàn mới nhất.
Không dùng API này để hủy đơn đã check-in/check-out/no-show hoặc đơn đã hủy bởi yêu cầu khác.

Khoản hoàn được phân bổ theo ID khoản thu gốc, tính cả PENDING/DONE đã có để tránh dành tiền lần hai.
QR hoàn DONE giả lập ngay; CASH chờ PENDING. Nếu cần ghi hoàn giả lập khi mock bị tắt, toàn bộ hủy trả 409
`MOCK_PAYMENT_DISABLED` trước mọi thay đổi nghiệp vụ. Không có tiền thực thu thì không tạo refund.
`GET /api/v1/reception/refunds?page=1` trả khoản hoàn tiền mặt khi hủy còn chờ của chi nhánh, 20/trang.
`GET /api/reservations/{id}/refunds` xem kết quả hủy và các khoản hoàn;
`POST /api/reservations/{id}/refunds/{refundId}/confirm-cash` nhận `{cashReturned:true}`, yêu cầu lễ tân đúng
chi nhánh. Xác nhận lặp không hoàn lần hai. Email hủy và xác nhận đã hoàn dùng cùng worker có lease/retry.
UC11 dùng chung ReservationRefundService cho hủy, đổi đơn và no-show; phân bổ theo tiền thực thu/phương thức thu gốc, trừ refund PENDING/DONE, CASH chờ lễ tân xác nhận còn MOCK hoàn giả lập ngay. No-show dùng chính sách đêm đầu riêng UC20; hủy dùng D-2026-12-02-11.

UC10.02 đã nối preview/xác nhận đổi đơn. Theo D03/D04, mức giảm đã chốt được giữ và giới hạn tối đa bằng giá phòng mới; đơn trả tại khách sạn chưa thu vẫn CONFIRMED; tổng sau giảm bằng 0 không tạo Payment; nếu thực thu vượt giá mới thì hoàn phần thực thu vượt. Báo giá dùng giá từng đêm mới, kiểm tra tồn/version/quoteToken và audit; còn kiểm thử hồi quy.

V18 thêm lịch sử đổi đơn, snapshot số tiền giảm gốc và request hold ban đầu. V19 sửa lý do hủy thành
tùy chọn đúng UC10; có thể bỏ `reason` hoặc gửi rỗng khi hủy. Canonical kiểm tra các snapshot/guard này khi khởi động.

`POST /api/v1/bookings/mine/{code}/change-preview` nhận body:
```json
{"checkIn":"2026-12-10","checkOut":"2026-12-12","guestCount":2,"items":[{"roomTypeId":1,"quantity":1}]}
```
`roomTypeId` là ID số trong mã `hotel:<id>`, phải cùng chi nhánh đơn. Có thể gửi nhiều loại phòng;
số người phải phù hợp tổng sức chứa. Preview chỉ đọc, tính giá từng đêm hiện hành và cộng lại tồn đơn cũ
trong kỳ trùng nhau. Xác nhận bằng `POST /api/v1/bookings/mine/{code}/change`, header `Idempotency-Key` UUID,
body `{target:<nội dung preview>,expectedVersion:<version>,quoteToken:<quoteToken>}` lấy từ preview.
Token báo giá kiểm tra cả đêm giá, chính sách và số tiền đã thu/dành hoàn. Báo giá hoặc phiên bản thay đổi trả 409
`CHANGE_QUOTE_CHANGED`; không còn phòng trả 409 `INSUFFICIENT_INVENTORY`, đơn cũ giữ nguyên.

Xác nhận khóa đơn và các loại phòng theo thứ tự, ghi tồn cũ/mới, lịch sử, audit, khoản hoàn và thông báo
trong cùng giao dịch. Gửi lại đúng yêu cầu trả kết quả cũ và trạng thái hoàn hiện tại. Request hold ban đầu vẫn
replay đúng sau khi đã đổi đơn. Cùng loại phòng giữ snapshot chính sách cũ; loại mới dùng chính sách hiện hành
được trình bày ở báo giá. Mức giảm gốc được giữ qua nhiều lần đổi, kể cả khi lần trước bị trần bởi giá phòng thấp hơn.

Phân bổ và tạo khoản hoàn của hủy/đổi đều qua `ReservationRefundService` (UC11), dùng phương thức thu gốc.
JDBC chỉ ghi trạng thái/lịch sử; không tự quyết định khoản hoàn. Khoản PENDING và DONE cùng dành hạn mức trước
khi tính hoàn mới hoặc khoản cần thu bổ sung. Lựa chọn QR/tiền mặt chưa thu của giá cũ bị vô hiệu hóa.
UC08 cho phép thu phần còn thiếu của đơn đã xác nhận; `FULL` là toàn bộ số dư, `DEPOSIT` là phần còn thiếu
để đạt mức cọc. Check-in trừ cả khoản hoàn đang chờ khi kiểm tra tiền cọc; checkout vẫn yêu cầu hoàn xong trước khi đóng.

Ba điểm đổi đơn đã được người dùng chốt và triển khai: giữ giảm giá đã chốt (tối đa giá mới), đơn chưa thu vẫn CONFIRMED, tổng sau giảm bằng 0 không tạo Payment, và hoàn phần thực thu vượt giá mới. OC-10.02 còn một phần vì chưa chạy kiểm thử hồi quy.

D-2026-12-02-11 chốt tạm theo ủy quyền: miễn phí đến 24 giờ trước giờ nhận, sau đó phí 20% tổng giá phòng sau giảm; V36 gán miễn phí cho đơn hoạt động cũ thiếu snapshot. Chính sách được ghi trong Issues and Decisions để người dùng xem xét; đây không phải nguyên văn báo cáo hay phê duyệt mức phí. No-show UC20 vẫn độc lập.

| OC | Endpoint | Hành vi |
| --- | --- | --- |
| OC-01.03 | `POST /api/v1/auth/resend-verification` | `{email}`; chỉ cấp lại link cho tài khoản chờ xác thực, vô hiệu link cũ, giữ trạng thái tài khoản. |
| OC-04.01 | `PUT /api/v1/accounts/me` | Bổ sung `diaChi`, `quocTich`; đồng bộ khách đã liên kết. |
| OC-04.02 | `POST /api/v1/accounts/me/password` | `{matKhauCu,matKhauMoi,nhapLaiMatKhauMoi}`; trả `data` gồm JWT thay thế; JWT và link reset cũ bị thu hồi. |
| OC-04.03 | `POST /api/v1/accounts/me/email` | `{emailMoi,matKhauHienTai}`; HTTP 202, gửi link tới email mới; chưa đổi email hiện hành. |
| OC-04.04 | `GET /api/v1/auth/verify-email-change?token=...` | Xác minh một lần; đổi `Account.email` và email của users/customers đã liên kết trong cùng giao dịch; đăng nhập lại sau khi đổi. Cách đồng bộ được người dùng xác nhận ngày 01/12. |
| OC-18.01 | `POST /api/reservations/{id}/services` | `{serviceId,quantity,usedAt?,note?}`; HTTP 201, chốt đơn giá dịch vụ tại thời điểm ghi. |
| OC-18.02 | `PUT /api/reservations/{id}/services/{usage}` | `{quantity,usedAt?,note?,reason}`; giữ nguyên đơn giá đã chốt, ghi audit trước/sau. |
| OC-18.02 | `POST /api/reservations/{id}/services/{usage}/void` | `{reason}`; hủy khoản phát sinh bằng `voided_at`, giữ lịch sử và ghi audit. |

`GET /api/reservations/{id}/services/catalogue` trả danh mục đang cung cấp tại chi nhánh đơn;
`GET /api/reservations/{id}/services` trả các khoản dịch vụ, gồm khoản đã hủy.
Các API này kiểm tra lễ tân đúng chi nhánh; thao tác ghi khóa đơn và chỉ cho phép `CHECKED_IN`,
dùng cùng khóa đơn với checkout. Không nhận đơn giá do client tự gửi.

Mở khóa tài khoản chờ xác minh nay chặn các claim email cũ và tạo hàng gửi mới khi token còn hạn,
chưa gửi thành công. `PaymentHoldExpiryJob` không được khởi tạo ở `report-only`, dù bật expiry.
Kiểm tra schema operational bao gồm các bảng phụ thuộc tồn phòng, danh mục, người ở và audit.

- [Payment](src/main/java/com/Hotel/Module_Payment/README.md)
- [Check-in, đổi phòng, check-out và hóa đơn](src/main/java/com/Hotel/Module_CheckInCheckOut/README.md)
- [Truy vết hợp đồng lưu trú](docs/stay_contracts.md)
- [Report và hướng dẫn chạy demo](src/main/java/com/Hotel/Module_Report/README.md)

Các báo cáo DOCX ngày 14/11 và 21/11 trong `docs/` ghi lại tiến độ tại thời điểm lập báo cáo.

UC26 quản lý danh mục dịch vụ theo V24. V35 thêm ServiceGroup chuẩn: FOOD_AND_BEVERAGE, LAUNDRY, MINIBAR, TRANSPORTATION, OTHER; nhóm Giặt ủi/Minibar được ánh xạ tương ứng, nhóm cũ không nhận diện chuyển OTHER. Snapshot dịch vụ đã dùng và hóa đơn lịch sử giữ nguyên.

UC29 (V25): GET /api/v1/management/audit-logs nhận from/to dạng ISO instant, actorId/action/entity, page=1, limit=50 (1..1000); /export xuất CSV theo cùng bộ lọc, /{id} xem chi tiết đã che bí mật. ID có tiền tố business: hoặc account: cho hai nguồn lịch sử. V25 chặn UPDATE/DELETE/TRUNCATE trên cả hai bảng audit. Chưa coi UC29 hoàn tất: còn rà soát IP/người thực hiện và payload của các nguồn ghi nghiệp vụ cũ.

V26 bổ sung SecurityAuditService và repository ghi theo các trường cho phép; AuditedLoginService gọi audit sau giao dịch xác thực. LOCAL/GOOGLE qua endpoint đăng nhập và HTTP Basic chuyển tiếp ghi LOGIN_SUCCESS/LOGIN_FAILED; request đăng nhập lỗi validation cũng được ghi một lần. SecurityAuditFilter trong các chain ghi ACCESS_DENIED, chỉ lưu mẫu route/nhóm API và IP kết nối trực tiếp. Không lưu mật khẩu, token, header, body hay query. Email đăng nhập chưa xác định không được gán thành người thực hiện; account_audit_logs cho phép đích null và có ip. Các nguồn audit mới chỉ hoạt động khi canonical-enabled=true; schema canonical bắt buộc V26. Reset mật khẩu ghi PASSWORD_RESET cùng giao dịch đổi mật khẩu/thu hồi phiên/outbox; audit lỗi thì rollback tất cả.

UC07.01 đã hỗ trợ audience khuyến mãi theo D-2026-12-02-05; FIRST_TIME/RETURNING/FREQUENT dựa trên số đơn CHECKED_OUT trước giao dịch, VIP dựa trên `customers.vip`. Preview và confirm cùng kiểm tra điều kiện; chưa chạy kiểm chứng API riêng sau thay đổi.

UC25 (V27) nằm trong Module_KhuyenMai, theo PromotionController → PromotionService → Promotion/PromotionCondition → repository interface/JDBC. Admin chuỗi dùng GET /api/v1/management/promotions và /{id}; POST tạo mã ACTIVE; PUT /{id} gửi {expectedVersion,data}; PUT /{id}/status gửi {expectedVersion,status: ACTIVE hoặc SUSPENDED}; DELETE /{id}?expectedVersion= chỉ xóa mã chưa từng sử dụng.

PromotionData gồm code, name, kind (PERCENT/FIXED), amount, maxDiscount, startsAt/endsAt dạng ISO instant, maxUses, perCustomerLimit và condition `{minOrder,minNights,roomTypeIds,customerScope}`. Giá trị nhóm khách hợp lệ: ALL_CUSTOMERS, FIRST_TIME_CUSTOMERS, RETURNING_CUSTOMERS, FREQUENT_CUSTOMERS, VIP. Khóa audience sau lần dùng đầu; preview/confirm dùng cùng bộ điều kiện.

uses là số lượt chưa hoàn; historicalUses là mọi lượt từng dùng. Khi đã có lịch sử, chỉ được đổi thời hạn và tổng lượt; không sửa mã/tên/mức/loại giảm, lượt mỗi khách hoặc điều kiện. Khóa promotion FOR UPDATE chung với UC07 rồi đọc lại lịch sử; expectedVersion chống ghi đè cấu hình. Đơn cũ giữ nguyên discount_amount/original_discount_amount. Audit trước/sau, actor và IP nằm cùng giao dịch cập nhật. Canonical bắt buộc cột version của V27.

UC24 (V28): Module_GiaPhong theo PriceController → PriceManagementService → SeasonalPriceRule/PriceRoomType và repository interface/JDBC. API /api/v1/management/room-types/{roomType}/seasonal-prices: GET giá cơ bản/quy tắc, POST tạo {name,startsOn,endsOn,nightlyPrice,priority}, PUT /{id} với {expectedVersion,data}, POST /{id}/stop với {expectedVersion}, GET /calendar?year=&month=. Admin chuỗi chọn đúng RoomType; giá phải dương và các khoảng cùng ưu tiên không chồng nhau (409 kèm conflicts).

Người dùng đã chốt ngày bắt đầu bằng kết thúc là hợp lệ, tính cả hai đầu khoảng. Lịch tháng dùng quy tắc ACTIVE có ưu tiên cao nhất cho từng ngày, không có thì dùng giá cơ bản. Theo sơ đồ trạng thái, sửa bản ACTIVE vô hiệu hóa bản cũ và tạo bản mới với replacesRuleId; bản đã ngưng/hết hạn được giữ làm lịch sử. Mọi thay đổi/audit before-after/actor/IP nằm cùng giao dịch; tạo bản mới lỗi thì bản cũ được rollback. Giá trong reservation_nights và đơn đã chốt giữ nguyên.

PriceExpiryJob chỉ có ở canonical + operational, mặc định HOTEL_PRICING_EXPIRY_ENABLED=true, HOTEL_PRICING_EXPIRY_SCAN_MS=60000. Job dùng ngày theo timezone chi nhánh, qua hết endsOn mới chuyển EXPIRED; mỗi lượt tối đa 100 quy tắc, khóa SKIP LOCKED, audit hệ thống một lần. Lịch tháng phản ánh các quy tắc ACTIVE tại thời điểm xem; lịch sử giá đã chốt nằm trong đơn. V28 thêm version, replaces_rule_id và expired_at; canonical yêu cầu metadata này. Job không có ở report-only.

UC23 (V29): Module_BaoTri theo MaintenanceController → MaintenanceService → MaintenancePlan/MaintenancePeriod/MaintenanceRoom → repository interface/JDBC. Admin chuỗi hoặc lễ tân đúng chi nhánh dùng GET /api/v1/maintenance/rooms/{room} để xem lịch sử, POST /api/v1/maintenance/locks với {roomId,startsOn,endsOn,reason}, POST /locks/{id}/close với {expectedVersion} để mở sớm khoảng đang hiệu lực.

API tính cả ngày kết thúc theo OC23; DB vẫn lưu ends_on loại trừ bằng ngày kế tiếp. Dữ liệu cũ giữ nguyên quy ước DB. Trước khi khóa: kiểm tra phòng hoạt động, trùng khoảng và khách đang sử dụng trong khoảng; lịch tương lai sau kỳ ở được phép. Khóa các Reservation cha theo id trước advisory 7101 của loại phòng rồi khóa Room; đọc lại tồn theo cùng available_count của UC07/Stay, gồm giữ chỗ chưa hết hạn và chuyển loại phòng. Thiếu tồn trả 409 với deficitDates/affectedBookings; trùng lịch trả conflicts. Bước khóa cha gồm cả pending trông như đã hết hạn để chờ giao dịch xác nhận đang chạy.

Bắt đầu bảo trì và đóng sớm/hết hạn đặt Room.cleaning=DIRTY, tăng room version. UC21 từ chối dọn khi khoảng đã bắt đầu còn chưa đóng; chọn phòng check-in cũng chặn khoảng hết hạn đang chờ đóng. Sau đóng, DIRTY → CLEANING → READY hoàn tất mới sẵn sàng. Thử đóng lại bản đã đóng trả lỗi và giữ nguyên trạng thái phòng, kể cả phòng đã dọn xong. V29 bổ sung version/started_at/closed_by/close_kind, giữ lịch sử và chặn xóa/sửa ngày, lý do gốc. Audit trước/sau/actor/IP cùng giao dịch; lỗi audit rollback cả việc đóng và trạng thái phòng.

MaintenanceLifecycleJob mặc định bật (HOTEL_MAINTENANCE_LIFECYCLE_ENABLED=true, HOTEL_MAINTENANCE_SCAN_MS=60000), chỉ được tạo trong canonical + operational. Mỗi lịch một giao dịch theo ngày chi nhánh; tới ngày bắt đầu chỉ áp dụng khi phòng trống, lịch có khách tiếp tục chờ; qua hết ngày kết thúc thì đóng lịch về DIRTY. Lịch đã đóng có tính bất biến, công việc lặp không đổi trạng thái hay ghi audit lần hai. Canonical yêu cầu metadata/guard V29. Bộ Stay legacy vẫn dùng được với layout V8/V12.

UC21 (V30): bảng `GET /api/v1/housekeeping/rooms` cho buồng phòng và lễ tân đúng chi nhánh, hỗ trợ `floor`, `status` (READY/OCCUPIED/PENDING_CLEANING/CLEANING/MAINTENANCE) và `cleaningStatus`; ưu tiên Chờ dọn. PUT `/{id}/cleaning-status` vẫn chỉ buồng phòng, cần expectedStatus/expectedVersion/cleaningStatus. Chỉ actor đã thực hiện bước mới được thử lại bước đó an toàn; actor khác dùng version cũ nhận 409 và phải tải lại.

POST `/api/v1/housekeeping/rooms/{room}/issues` nhận `{note}` bắt buộc; buồng phòng chỉ báo khi phòng chi nhánh mình đang CLEANING, trống và không bảo trì. Lưu RoomIssue và audit trong cùng giao dịch, không đổi trạng thái phòng hoặc tự tạo lịch bảo trì. Lễ tân tiếp nhận qua GET `/api/v1/reception/room-issues?afterId=0&limit=50` rồi quyết định UC23; phản hồi có items/nextAfterId/hasMore. Cursor theo id, thứ tự insert được giữ đến commit theo chi nhánh để không bỏ sót báo cáo đang ghi. Chưa thêm trạng thái xử lý, email hay cơ chế gửi ngoài REST vì báo cáo không mô tả các luồng đó. RoomIssueRepository, HousekeepingRoomRepository và RoomStatusLogRepository/JDBC tách khỏi application service theo sơ đồ UC21. V30 thêm lịch sử sự cố chỉ cho thêm; canonical cần bảng và guard đang bật.

UC12 có GET/POST/PUT `/api/v1/bookings/mine/{code}/review`; chỉ chủ đơn CHECKED_OUT được tạo trong 30 ngày và sửa trong 7 ngày từ lần gửi đầu. Mỗi Reservation có tối đa một review. Đơn một loại tự gắn loại đó; đơn nhiều loại yêu cầu khách chọn loại đã đặt theo D12. Điểm tổng và bốn tiêu chí nằm trong 1–5; review mới/cập nhật ghi audit cùng giao dịch.

ReviewContentPolicy đếm Unicode code point, chuẩn hóa NFKC, so khớp cụm từ literal không phân biệt hoa thường. Theo D11, `hotel.reviews.max-comment-characters` và `hotel.reviews.forbidden-terms` bắt buộc cấu hình; không có giá trị mặc định và API POST/PUT trả REVIEW_POLICY_REQUIRED khi thiếu. D11 chỉ bật ghi đánh giá sau khi cấu hình được duyệt; API đã nối nhưng chưa có kiểm thử riêng.

V31 bổ sung `reviews.location_score` và `amenities_score` theo hai tiêu chí vị trí/tiện nghi của UC12; cùng với cleanliness/service_score tạo đủ bốn tiêu chí. Hai cột mới nullable để giữ đúng việc đánh giá cũ chưa có dữ liệu; điểm có giá trị phải 1–5. API UC06 trả thêm `locationScore`/`amenitiesScore`, không tự suy điểm từ điểm tổng hoặc hai tiêu chí cũ. Điểm trung bình hiện có vẫn tính từ score tổng. Canonical yêu cầu hai cột và các CHECK constraint V31; DB legacy/report-only không bị buộc thêm V31 nếu không bật canonical.

UC15 phần đọc: GET `/api/v1/reception/reservations` cho RECEPTIONIST đúng chi nhánh hoặc ADMIN chuỗi. Bộ lọc: `branchId`, `code`, `name`, `phone`, `email`, `status`, `checkInFrom`, `checkInTo`, `checkOutFrom`, `checkOutTo`, `page` (từ 1); các ngày dạng ISO, hai đầu khoảng được tính. Phân trang cố định 20 đơn; mới nhất trước theo created_at/id. Tên/liên hệ được tìm ở cả người đặt và người ở; `%`/`_` được tìm như ký tự thường, không mở rộng wildcard. Lễ tân yêu cầu chi nhánh khác nhận 403; Admin có thể xem tất cả hoặc lọc chi nhánh.

GET `/{code}` trả detail, customer, version, readOnly và actions theo quyền/trạng thái. Actions gồm EDIT_NOTES, CANCEL, CHANGE, RECORD_PAYMENT, CHECK_IN khi đủ điều kiện; trạng thái kết thúc chỉ đọc. Admin xem toàn chuỗi; Receptionist bị giới hạn chi nhánh. Đổi đơn dùng UC10, thu tiền dùng UC08/UC19, check-in dùng UC16; các ghi chú và contact khách ở có endpoint riêng.

OC-15.05: POST `/api/v1/reception/reservations/{code}/cancellation-preview` với `{waiveFee:false}` hoặc `{waiveFee:true,waiverReason:"..."}`. Kết quả có `cancellation.amounts` là số tiền áp dụng và `policyFee` là phí trước miễn. POST `/{code}/cancel` với `{reason,waiveFee,waiverReason,expectedFee,expectedRefundTotal}` và UUID header `Idempotency-Key`. Lý do miễn bắt buộc khi miễn, tối đa 500 ký tự; không gửi lý do miễn nếu chưa chọn miễn. Theo D01/D11, mọi đơn đã thu tiền phải có snapshot chính sách; V36 grandfather đơn PENDING_PAYMENT/CONFIRMED cũ thiếu snapshot thành 0% phí, còn đơn mới dùng chính sách đã chụp. Miễn phí tại quầy vẫn cần lý do.

ADMIN/Lễ tân đúng phạm vi dùng lại ReservationCancellationService/UC10 và ReservationRefundService/UC11 theo Interaction Use của UC15. Khóa parent rồi đọc lại; cùng một giao dịch hủy/nhả tồn/hoàn lượt khuyến mãi/lưu kết quả/phân bổ hoàn/audit/outbox. Audit `STAFF_CANCELLATION` giữ người/IP, trạng thái trước/sau, requestId, lý do, phí gốc và miễn phí; không ghi thành thao tác của khách. Kết quả hủy cùng audit bất biến là căn cứ replay, không thêm bảng ngoài thiết kế: cùng actor/key/payload trả kết quả hủy đã chốt (trạng thái hoàn có thể tiến triển), khác payload/actor hoặc nguồn hủy bị từ chối. QR hoàn DONE giả lập, CASH PENDING dùng hàng chờ/xác nhận có sẵn. Dữ liệu cũ đã thu nhưng thiếu dòng phòng không được hiện action CANCEL tại UC09/UC15; báo phí từ chối thiếu chính sách.

OC-15.04: POST /api/v1/reception/reservations/{code}/payments nhận amount, method (CASH/MOCK_QR/MOCK_CARD), businessKey, received=true và independentObligation. Với Payment có sẵn, dùng obligationKey trả trong chi tiết đơn; giữ đúng số tiền/phương thức, cập nhật chính bản ghi UNPAID/PENDING sang PAID. Chỉ xác nhận independentObligation khi đây là khoản thu độc lập chưa có nghĩa vụ tương ứng. PAID cùng key/payload thử lại không thu lần hai. Sổ thu dùng chung UC08/UC19 và hoàn tất intent ACTIVE khi thu thành công.

D16 người dùng chốt: đơn PENDING_PAYMENT còn hạn chỉ thu khi tổng thực thu ròng đạt cọc 30%, rồi CONFIRMED và xếp thông báo trong cùng giao dịch. CONFIRMED theo số dư phòng; CHECKED_IN theo BillingService gồm dịch vụ/phụ phí/thuế. Vượt số dư hoặc audit lỗi rollback. API chi tiết UC15 trả collection.minimumAmount/maximumAmount và RECORD_PAYMENT khi hợp lệ. ADMIN/Lễ tân đúng chi nhánh, xác minh session/quyền trong giao dịch; mock tuân cờ môi trường. Audit COUNTER_PAYMENT_COLLECTED ghi actor/IP, trạng thái trước/sau và khoản thu.

UC15 action CHECK_IN chuyển tới API UC16 sau khi kiểm tra CONFIRMED, ngày nhận chi nhánh, thanh toán ròng, đối chiếu khách và phòng. Theo D17, ADMIN được check-in toàn chuỗi; RECEPTIONIST chỉ đúng chi nhánh. API UC16 kiểm tra lại khi ghi; GET chi tiết không tự xác minh giấy tờ hoặc gán phòng.

OC-13.01: POST /api/v1/bookings/mine/{code}/support nhận type (SERVICE/PAYMENT/ROOM/OTHER), title và content; khách phải sở hữu đơn. Tạo NEW với id riêng, không sửa Reservation. Title bắt buộc/tối đa 180 ký tự theo schema, content bắt buộc. Đơn có yêu cầu cùng loại chưa RESOLVED trả 409 OPEN_SUPPORT_REQUEST_EXISTS kèm existingRequestId để gợi ý dùng yêu cầu cũ; khóa Reservation chống tạo trùng đồng thời. GET cùng đường dẫn trả yêu cầu của chủ đơn. UC09 thêm action SUPPORT.

UC13.02 đã có POST `/api/v1/reception/support-requests/{id}/replies` cho lễ tân đúng chi nhánh, GET lịch sử phản hồi theo quyền, lưu từng SupportReply, audit và outbox email cùng giao dịch. Phản hồi đầu chuyển NEW/REOPENED sang PROCESSING theo D14; RESOLVED từ chối phản hồi.

OC-13.03: POST /api/v1/reception/support-requests/{id}/close cho lễ tân đúng chi nhánh; đóng thành RESOLVED bằng giờ PostgreSQL. Gọi lại khi đã đóng không sửa resolvedAt hoặc gia hạn cửa sổ mở lại. POST /api/v1/bookings/mine/support/{id}/reopen nhận {reason}, chỉ chủ đơn khi RESOLVED và còn trong 7 ngày (tính cả đúng mốc), chuyển PROCESSING theo sơ đồ trình tự UC13. Giữ mốc giải quyết gần nhất; audit trước/sau, lý do, người/IP cùng giao dịch, không đổi Reservation.

Support updates cursor trả event tạo/đóng/mở lại và phản hồi của khách sạn; event chỉ hiện sau commit, thứ tự theo chi nhánh để cursor không bỏ sót. D14 chốt phản hồi đầu chuyển NEW/REOPENED sang PROCESSING; email được gửi qua outbox.

OC-15.03 có PATCH `/api/v1/reception/reservations/{code}/notes` riêng và PATCH `/{code}/guest-contact` sửa tên/email/điện thoại theo expectedVersion. Đổi tên trước check-in làm mất hiệu lực xác minh UC16; sau check-in khóa tên, chỉ cho sửa email/điện thoại. Audit không lưu giấy tờ tùy thân; chưa chạy kiểm thử API riêng.

OC-29.01 bổ sung IP nguồn ghi cũ: AuditRequestMetadata (Infrastructure) lấy remoteAddr của HTTP request hiện tại, không tin X-Forwarded-For/Forwarded. Không có request thì null; không gán IP giả cho job hoặc lịch sử. Đã nối các audit Payment/Stay/Refund dùng chung, quyền/trạng thái Account, mật khẩu/email, chi nhánh, danh mục dịch vụ, xác nhận/đổi/hủy đơn, chính sách hủy, gia hạn đến muộn và dịch vụ phát sinh. Không thay actor đã được xác thực ở business service, không ghi token/header/mật khẩu từ request. Audit vẫn cùng giao dịch nghiệp vụ và lịch sử cũ không đổi. Các nguồn đã truyền IP tường minh giữ nguyên. OC-29.01 còn một phần đến khi đối chiếu đầy đủ độ phủ dữ liệu truy vết.

Giữ phòng canonical ghi CUSTOMER_HOLD_CREATED qua BookingHoldAuditRepository trong cùng giao dịch tạo mới. Có actor đã liên kết Customer, IP trực tiếp và snapshot kỳ ở/số khách/tổng/dòng phòng; không ghi token hoặc thông tin khách tự do. Nhánh replay không ghi lại audit; audit thất bại rollback đơn, tồn giữ và request key. Log MAKE_RESERVATION của routine DB vẫn giữ nguyên như sự kiện hệ thống, không sửa lịch sử. OC-29.01 vẫn một phần đến khi kiểm chứng toàn bộ nguồn truy vết.

UC27 phần danh sách trả accountRole và role/status/branch của hotel.users tách biệt, không trả hash/token/Google subject/giấy tờ; thao tác đọc không sửa liên kết. Các thao tác tạo nhân viên, đổi vai trò và gửi lại password-link được mô tả ở dưới.

UC27 tạo nhân viên: POST `/api/v1/management/accounts` nhận fullName/email/phone/role/branchId, chỉ Admin chuỗi. role chỉ RECEPTIONIST/HOUSEKEEPING/ADMIN; theo D18, hai vai trò đầu cần chi nhánh hoạt động, Admin không gắn chi nhánh. Tạo Account/users/link, password-link UC03, outbox và audit trong một giao dịch; không ghép email trùng tự động.

UC27 đổi vai trò theo D19: staff role RECEPTIONIST/HOUSEKEEPING chỉ áp dụng cho Account đã liên kết với `hotel.users`; Account chưa liên kết không được nâng thành staff và không tự ghép theo email. Mỗi lần đổi sang RECEPTIONIST/HOUSEKEEPING phải gửi branchId hoạt động, kể cả đổi giữa hai vai trò; cùng role bỏ branchId là no-op với linked staff, gửi branchId để điều chuyển. Đổi sang ADMIN phải bỏ branchId. Account và hotel.users cập nhật trong một giao dịch, token bị thu hồi và audit hai nguồn; Admin cuối cùng vẫn được bảo vệ.

UC27 gửi lại password-link theo UC03: POST `/api/v1/management/accounts/{id}/password-link`, chỉ Admin chuỗi; phản hồi 202 khi email được xếp. Account phải hoạt động và có mật khẩu nội bộ. Cấp lại không tự đổi mật khẩu hoặc thu hồi phiên; link 30 phút dùng một lần, đặt thành công vô hiệu RESET_PASSWORD cũ và thu hồi phiên. Token, outbox và audit cùng giao dịch; không trả/audit token/hash/mật khẩu. API đã compile; chưa chạy kiểm thử riêng sau thay đổi.

UC14 phần dùng chung UC07: theo class image42 và sequence image112 của báo cáo, SharedBookingService đã nhận phần quote và tạo core Reservation từ UC07. BookingPlacementService vẫn xác thực khách, chuẩn hóa dữ liệu, kiểm tra replay/fingerprint/quoteToken; sau đó gọi SharedBookingService để dùng cùng RoomSearchRepository, StayLengthPolicy, PromotionRepository, chính sách hủy, khóa tồn 7101 và hotel.make_reservation. SharedBookingRepository/JDBC đối chiếu snapshot giá/chính sách và lưu contact/mode/receipt; BookingPlacementRepository chỉ lưu metadata chống lặp và audit của xác nhận online. Tạo core bắt buộc giao dịch ngoài; outbox xác nhận đơn CONFIRMED cùng giao dịch khi có email. Đã kiểm thử hồi quy canonical 106/106 đạt, BUILD SUCCESS. Luồng quầy UC14 được mô tả bên dưới; V32 đã xử lý email snapshot tùy chọn, UC07 vẫn yêu cầu email ở validator.

UC14 luồng quầy: GET /api/v1/reception/walk-in/customers?phone=...&email=... tìm Customer hiện có, không trả giấy tờ. POST /api/v1/reception/walk-in/preview nhận draft như UC07 (branchId phải là chi nhánh Lễ tân hoặc 0; checkIn null mặc định hôm nay), chọn customerId hoặc newGuest {fullName,email?,phone,identityDocument}; contact có thể khai báo riêng để chốt liên hệ kỳ ở, không sửa hồ sơ danh tính. Các trường còn lại: specialRequests,promotionCode,paymentMode FULL/DEPOSIT/PAY_AT_HOTEL,amountCollected,method CASH/MOCK_QR/MOCK_CARD,received,checkInNow. POST /confirm nhận {request,quoteToken} cùng UUID Idempotency-Key. Customer chỉ được tạo trong giao dịch chốt sau khi báo giá/tồn hợp lệ; không tạo users/Account/email giả. Chốt WALK_IN CONFIRMED không hạn giữ, chỉ ghi Payment nếu thực thu dương và xác nhận received; chọn kế hoạch FULL/DEPOSIT dùng mức UC07 hiện có, PAY_AT_HOTEL chưa thu vẫn xác nhận. Dùng SharedBookingService và PaymentService UC08; request cùng key/cùng người replay receipt, đổi payload/người hoặc ngoài chi nhánh bị từ chối; Customer/đơn/tồn/thu tiền/outbox/audit cùng rollback. V32 bỏ NOT NULL email snapshot và schema gate kiểm tra cấu trúc khi canonical bật. checkInNow trả checkInUrl UC16 để chuyển bước sau chốt; giấy tờ Customer không tự trở thành stay_guests đã xác minh. Đã kiểm thử canonical 114/114 và schema 28/28 đạt qua hai lượt chạy cuối, BUILD SUCCESS. OC-14.01 đã thực hiện.

Checkpoint fix/quang_anh ngày 01/12/2026: UC22 còn đang triển khai. API ngưng phòng/loại phòng đã nối, V33 loại trừ phòng inactive khỏi khoản trừ bảo trì trong tồn; V34 bổ sung version loại phòng. Draft và repository tạo/sửa đã có, chưa nối đủ application service/controller cho OC-22.01. D13 giá cơ bản dương và D20 kiểm tra tồn khi ngưng phòng đã được người dùng xác nhận. Hai lỗi fixture trùng email trong lượt kiểm thử đầu đã sửa; bản checkpoint mới chưa chạy lại đầy đủ regression. Các log/debug cục bộ không đưa vào git. Bản ghi này phản ánh trạng thái ngày 01/12; trạng thái hiện hành nằm trong docs/backend_implementation_status_2026-11-14_updated.docx.


Implementation update 2026-12-03. Migrate through V38, reconcile duplicate service names, and apply V39 before enabling canonical booking. The report-only profile does not require V37–V39. The 2026-12-02 note below is kept as history.

Implementation update 2026-12-02: apply Flyway through V36__cancellation_policy_defaults.sql (including V35__open_oc_business_rules.sql) before enabling canonical booking and the provisional UC10/11 cancellation policy. Canonical booking is enabled by default; set HOTEL_CANONICAL_BOOKING_ENABLED=false only for a temporary read-only legacy mode, where UUID hold writes are rejected and legacy expiry mutation is disabled. The report-demo profile explicitly disables canonical booking.

## Chọn database cho bộ local Windows

`start-local.ps1` đọc tùy chọn `DatabaseName` từ `.local/runtime/secrets.json` (file riêng của máy, không commit). Có thể chọn `su_hotel_dev` để tạo database dev mới theo migration hiện tại và nhận dữ liệu mẫu development. Nếu không khai báo, công cụ giữ tên mặc định `su_hotel_local`; database có lịch sử migration tích hợp cũ vẫn cần chuyển dữ liệu riêng như cảnh báo trong README gốc. Đổi cấu hình khi backend đã dừng rồi khởi động lại; việc chọn database mới không chuyển hoặc xóa dữ liệu ở database cũ.

Thanh toán quá hạn: đồng hồ về 0 sẽ ẩn QR và hiện **Tìm phòng khác / Xem đơn của tôi**. Sau khi expiry job hủy đơn, API vẫn trả `expired=true` dựa vào audit `HOLD_TIMEOUT`; tải lại trang vẫn giữ lựa chọn đặt lại và lịch sử hiện trạng thái **Hết hạn**. Đơn khách tự hủy được phân biệt riêng. Bộ quét hết hạn mặc định chạy mỗi 60 giây; API kiểm tra hạn trước khi nhận thanh toán.
