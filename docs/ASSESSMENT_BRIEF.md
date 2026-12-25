\# Bài test Backend Junior: Website đặt vé sự kiện  ## Bối cảnh Xây dựng website bán vé sự kiện. Số vé có hạn, nhiều người có thể đặt cùng lúc.  ## Công nghệ bắt buộc | Thành phần | Công nghệ | |---|---| | Backend | Java, Golang hoặc Ruby (framework tùy chọn) | | API | RESTful, có tài liệu OpenAPI/Swagger | | Frontend | React, Vue hoặc Angular | | Database | PostgreSQL hoặc MySQL | | Xác thực, phân quyền | Keycloak (OpenID Connect, JWT) | | Cache | Redis | | Message queue | Kafka hoặc RabbitMQ | | Triển khai | Docker, Docker Compose | | Quản lý mã nguồn | Git |  ## Xác thực với Keycloak&#x20;

- Đăng ký, đăng nhập, đăng xuất qua Keycloak (Authorization Code Flow + PKCE)
- Frontend gọi API kèm `Authorization: Bearer <access_token>`, tự refresh khi token hết hạn
- Backend kiểm tra chữ ký, issuer, audience, thời hạn của token
- 2 role: `ADMIN` và `USER`
- Thiếu hoặc sai token trả 401, không đủ quyền trả 403
- Backend xác định user từ token, không nhận `userId` do client gửi lên
- Backend không lưu mật khẩu
- Có file export realm, tự import khi chạy Docker Compose, kèm sẵn 1 admin và 2 user test

&#x20; \## Yêu cầu chức năng  ### Admin&#x20;

- Tạo, sửa sự kiện (tên, mô tả, thời gian, địa điểm, giá vé, tổng số vé)
- Xem số vé đã bán, đang giữ, còn lại

&#x20; \### User&#x20;

- Xem danh sách sự kiện (có phân trang, tìm theo tên) và chi tiết sự kiện
- Chọn số lượng và giữ vé trong 5 phút
- Thanh toán (giả lập) hoặc hủy lượt giữ vé
- Xem vé đã đặt

&#x20; \## Quy tắc nghiệp vụ&#x20;

- Không được bán vượt tổng số vé
- Mỗi user tối đa 4 vé cho một sự kiện (tính cả vé đang giữ)
- Quá 5 phút chưa thanh toán: lượt giữ hết hạn, vé được trả lại
- Không thể thanh toán lượt đã hết hạn hoặc đã hủy
- Xác nhận thanh toán nhiều lần không được tạo vé trùng
- Admin không được giảm tổng số vé xuống dưới số đã bán và đang giữ
- User không xem hoặc thao tác được lượt giữ vé, vé của người khác
- Validate dữ liệu đầu vào

&#x20; \## Yêu cầu kỹ thuật&#x20;

- Redis: cache danh sách và chi tiết sự kiện, làm mới khi dữ liệu thay đổi
- Kafka/RabbitMQ: bắn event khi đặt vé thành công, có consumer gửi thông báo (giả lập bằng log), không xử lý trùng

&#x20; \## Giao diện&#x20;

- Các màn hình: danh sách sự kiện, chi tiết, thanh toán (có đếm ngược), vé của tôi, quản trị sự kiện
- Hiển thị lỗi rõ ràng (hết vé, quá giới hạn, hết hạn)
- Chặn bấm lặp khi request đang xử lý
- Tải lại trang vẫn đếm ngược đúng theo giờ server
- Không chấm thẩm mỹ
