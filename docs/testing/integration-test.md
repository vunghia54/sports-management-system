# BÁO CÁO KIỂM THỬ TÍCH HỢP VÀ TIÊU THỤ DỊCH VỤ (INTEGRATION TEST — MỤC 2.2)

**Phạm vi đánh giá:** Barem mục `2.2` (2,0 điểm) — Kế thừa Bài thực hành số 6 và hoàn thiện trên cụm Microservices + Docker Compose.  
**Bộ kiểm thử tự động:** [`../../postman/integration-tests.json`](../../postman/integration-tests.json) & kết quả chạy thật [`../evidence/test-results/integration-th6-newman.json`](../evidence/test-results/integration-th6-newman.json) (**`30/30` requests, `30/30` assertions PASSED, `0` lỗi**).

---

## 1. Luồng nghiệp vụ tích hợp được kiểm thử

Hệ thống kiểm chứng trọn vẹn quy trình nghiệp vụ xuyên suốt **6 dịch vụ** kết hợp cả **REST đồng bộ (S2S)** và **Event-Driven bất đồng bộ (RabbitMQ)** mà không có bất kỳ truy vấn chéo database nào:

![Sơ đồ tuần tự luồng xác nhận kết quả và phát sự kiện MATCH_FINISHED](../evidence/screenshots/integration-flow.png)

> **Giải thích hình minh họa & phân tích luồng tích hợp:**
> 1. **Giai đoạn tạo lịch (`POST /api/v1/matches`):** `match-service` (Consumer) nhận yêu cầu kèm JWT của `organizer1`, tự động chuyển tiếp header `Authorization` và `X-Request-Id` sang `tournament-service` (`GET /api/v1/tournaments/{id}` và `/competitions/{id}`) qua Service ID để kiểm tra giải đấu tồn tại, quyền sở hữu và thời gian hợp lệ trước khi ghi vào `match_db`.
> 2. **Giai đoạn thi đấu & xác nhận kết quả (`PUT /api/v1/results/{id}/confirm`):** Để đảm bảo tính toàn vẹn nghiệp vụ, Ban tổ chức **không được phép** sửa tay trận đấu sang `FINISHED` (`PUT /api/v1/matches/{id}` trả `403 Forbidden`). Trọng tài được phân công phải bắt đầu trận (`ONGOING`) và nhập tỷ số (`POST /api/v1/results` -> `PENDING_CONFIRMATION`); khi Ban tổ chức xác nhận kết quả, `result-service` mới dùng token nội bộ `ROLE_INTERNAL_RESULT_SYNC` gọi `match-service` khóa trạng thái `FINISHED` và gọi `ranking-service` tính lại bảng xếp hạng.
> 3. **Giai đoạn phát sự kiện sau commit (`AFTER_COMMIT`):** Ngay sau khi giao dịch cập nhật `FINISHED` commit thành công trong `match_db`, `match-service` xuất bản `MatchFinishedEvent` lên `sports.exchange` (`routingKey = match.finished`). `notification-service` tiêu thụ bất đồng bộ từ `sports.notification.queue`, kiểm tra chống trùng theo `matchId` và lưu thông báo cho người dùng.

---

## 2. Bảng kịch bản và kết quả kiểm thử tích hợp thực tế

| Mã TC | Tình huống kiểm thử | Consumer -> Provider | Dữ liệu đầu vào | Kỳ vọng | Kết quả thực tế (Newman / JUnit) | Đánh giá |
| :-: |---|---|---|---|---| :-: |
| **INT-01** | Đăng nhập RBAC 3 vai trò | Client -> `auth-service` | `organizer1`, `manager1`, `referee1` | `200 OK`, trả JWT HS256 (`expiresIn=3600`) | `200 OK`, cấp đủ 3 Bearer token đúng quyền | **PASS** |
| **INT-02** | Khởi tạo dữ liệu động liên dịch vụ | `team-service` -> `athlete-service`; `match-service` -> `tournament-service`, `team-service` | Tạo Sport, Giải đấu, Nội dung, 2 Đội, 2 VĐV, đăng ký & duyệt tham gia | `201 Created` / `200 OK`, kiểm tra VĐV `QUALIFIED` trước khi duyệt đội | Toàn bộ 17 bước khởi tạo động đạt `200`/`201`, sinh 2 `Participant` hợp lệ | **PASS** |
| **INT-03** | Tạo trận đấu thành công qua tích hợp S2S | `match-service` -> `tournament-service` | `POST /api/v1/matches` với `tournamentId` hợp lệ | `201 Created`, header `X-Tournament-Provider-Instance` có giá trị | `201 Created`, xác thực giải đấu qua Eureka thành công | **PASS** |
| **INT-04** | **Lỗi tích hợp 1:** Giải đấu không tồn tại (`404` từ Provider) | `match-service` -> `tournament-service` | `POST /api/v1/matches` với `tournamentId = 999999` | Provider trả `404`; Consumer bắt lỗi và trả `400 Bad Request` rõ nghĩa | `400 Bad Request`: `"Tournament does not exist with id: 999999"` (không crash, không lộ stack trace) | **PASS** |
| **INT-05** | **Lỗi tích hợp 2:** Provider không khả dụng / dừng toàn bộ | `match-service` -> `tournament-service` (dừng cả 2 instance) | `POST /api/v1/matches` hoặc `GET /discovery/tournament-instance` | Thử lại có giới hạn (2 lần, connect timeout `2s`), trả `503 Service Unavailable` | `503 Service Unavailable` kèm mã `X-Request-Id` trên cả API và giao diện Web | **PASS** |
| **INT-06** | **Lỗi bảo mật:** Gọi API không có JWT Token | Client -> `match-service` | `POST /api/v1/matches` (bỏ header `Authorization`) | `401 Unauthorized` | `401 Unauthorized` ngay tại `JwtAuthenticationFilter` | **PASS** |
| **INT-07** | **Bảo vệ quy trình:** Cấm đặt trực tiếp `FINISHED` | Client (`organizer1`) -> `match-service` | `PUT /api/v1/matches/{id}` với `"status": "FINISHED"` | `403 Forbidden` (bắt buộc đi qua `result-service`) | `403 Forbidden` đúng quy tắc nghiệp vụ | **PASS** |
| **INT-08** | Luồng xác nhận kết quả -> `FINISHED` + BXH + RabbitMQ | `result-service` -> `match-service` -> RabbitMQ -> `notification-service` | `PATCH ONGOING` -> `POST /results` (`3-1`) -> `PUT /results/{id}/confirm` | Match chuyển `FINISHED`, BXH cộng 3 điểm, có Notification `MATCH_FINISHED` khớp `matchId` | `200 OK`, `status="FINISHED"`, `notification-service` tạo bản ghi `referenceId == testMatchId` | **PASS** |

---

## 3. Minh chứng xử lý lỗi Provider không khả dụng trên Giao diện Web

![Thông báo lỗi 503 kèm Mã yêu cầu X-Request-Id trên giao diện khi dừng Provider](../evidence/screenshots/05-503-error-toast-request-id.png)

> **Phân tích minh chứng giao diện khi Provider dừng (`503 Service Unavailable`):**
> - Khi cả hai instance của `tournament-service` bị dừng chủ động, người dùng thao tác trên giao diện Web (`http://localhost:8080`) không gặp hiện tượng trang trắng hay treo vô hạn.
> - Hàm `apiCall()` tại `api-gateway` nhận phản hồi `503` trong giới hạn timeout và hiển thị thông báo tiếng Việt thân thiện kèm **`Mã yêu cầu` (`X-Request-Id`)**, khớp chính xác với mã trong log của `api-gateway` và `match-service` để quản trị viên tra cứu nguyên nhân tức thì.
