# ĐẶC TẢ HỢP ĐỒNG GIAO TIẾP LIÊN DỊCH VỤ (API & EVENT CONTRACT — BÀI KIỂM TRA SỐ 2)

**Đề tài:** Xây dựng và phát triển hệ thống quản lý thi đấu thể thao theo kiến trúc hướng dịch vụ  
**Phạm vi:** Bài kiểm tra số 2 (Tích hợp dịch vụ TH6 • Service Registry TH7 • Triển khai & Vận hành TH8)

---

## 1. Quy ước chung cho giao tiếp liên dịch vụ (Service-to-Service)

1. **Khám phá dịch vụ qua Eureka Service ID (không hardcode IP/Port):**
   - Toàn bộ các Consumer gọi Provider thông qua `RestClient` gắn `@LoadBalanced` với địa chỉ logic dạng `http://<service-id>` (ví dụ: `http://tournament-service`, `http://match-service`, `http://ranking-service`, `http://team-service`, `http://athlete-service`, `http://result-service`).
   - Tuyệt đối **không** truy cập trực tiếp chéo vào cơ sở dữ liệu của dịch vụ khác (mỗi dịch vụ sở hữu database và tài khoản PostgreSQL `<service>_user` riêng biệt).
2. **Headers tiêu chuẩn chuyển tiếp giữa Consumer và Provider:**
   - `Authorization: Bearer <jwt_token>` — chuyển tiếp nguyên vẹn danh tính người dùng (`Token Propagation`), hoặc token đồng bộ nội bộ ngắn hạn `ROLE_INTERNAL_RESULT_SYNC` (khi `result-service` khóa trạng thái `FINISHED` sang `match-service`).
   - `X-Request-Id: <uuid>` — sinh tại `api-gateway` (hoặc giữ nguyên mã từ client) và tự động đính kèm qua `RestClient` interceptor để tương quan log xuyên suốt nhiều dịch vụ.
   - `X-Instance-Id: <service>:<port>` — trả về từ Provider (ví dụ `tournament-service:8081` hoặc `tournament-service:8091`) phục vụ kiểm chứng cân bằng tải và failover.
3. **Giới hạn thời gian chờ (Timeout) & Thử lại có giới hạn (Bounded Retry):**
   - Cấu hình tại các lớp `RestClientConfig`: `connectTimeout = 2000 ms` (`SERVICES_CONNECT_TIMEOUT_MS`), `readTimeout = 10000 ms` (`SERVICES_READ_TIMEOUT_MS`), thử lại tối đa **2 lần** trước khi trả lỗi `503 Service Unavailable`.

---

## 2. Hợp đồng Provider API: `TOURNAMENT-SERVICE` (`:8081`, `:8091`)

### 2.1. Tra cứu chi tiết Giải đấu theo ID
- **Endpoint:** `GET http://tournament-service/api/v1/tournaments/{id}`
- **Consumer tiêu biểu:** `match-service` (`TournamentClient`), `result-service`, `ranking-service`, `api-gateway`
- **Phản hồi thành công (`200 OK`):**
  - Header: `X-Instance-Id: tournament-service:8081` *(hoặc `tournament-service:8091`)*
  ```json
  {
    "id": 1,
    "name": "Giải Bóng Đá Vô Địch Quốc Gia V.League 1 - 2026",
    "description": "Giải đấu bóng đá chuyên nghiệp cấp câu lạc bộ",
    "registrationStartDate": "2026-10-01",
    "registrationEndDate": "2026-11-01",
    "startDate": "2026-11-05",
    "endDate": "2026-12-20",
    "location": "Sân vận động Hàng Đẫy",
    "status": "ONGOING",
    "organizerUsername": "organizer1"
  }
  ```
- **Phản hồi khi không tìm thấy (`404 Not Found`):**
  ```json
  {
    "timestamp": "2026-11-18T02:20:15.102Z",
    "status": 404,
    "error": "Not Found",
    "message": "Tournament not found with id: 999999",
    "path": "/api/v1/tournaments/999999",
    "errors": null
  }
  ```

### 2.2. Tra cứu Nội dung thi đấu & Thể thức (`Competition` & `Format`)
- **Endpoints:**
  - `GET http://tournament-service/api/v1/competitions/{id}`
  - `GET http://tournament-service/api/v1/competitions/{id}/format`
  - `GET http://tournament-service/api/v1/competitions/{id}/rule`
- **Ý nghĩa tích hợp:** Là nguồn dữ liệu duy nhất (*Single Source of Truth*) về thể thức (`ROUND_ROBIN`, `GROUP_STAGE`, `KNOCKOUT`) và điểm thắng/hòa/thua cho `match-service` (khi xếp lịch) và `ranking-service` (khi tính bảng xếp hạng).

### 2.3. Tra cứu định danh Instance phục vụ kiểm chứng Service Discovery
- **Endpoint:** `GET http://tournament-service/api/v1/instance-info`
- **Phản hồi (`200 OK`):**
  ```json
  {
    "serviceName": "TOURNAMENT-SERVICE",
    "instanceId": "tournament-service:8081",
    "port": 8081,
    "status": "UP"
  }
  ```

---

## 3. Hợp đồng Consumer API: `MATCH-SERVICE` (`:8082`) & `RESULT-SERVICE` (`:8087`)

### 3.1. Tạo trận đấu mới (Tích hợp đồng bộ kiểm tra Provider qua Eureka)
- **Endpoint:** `POST /api/v1/matches` (qua `api-gateway:8080` hoặc `match-service:8082`)
- **Phân quyền:** `ROLE_ORGANIZER` (sở hữu giải) hoặc `ROLE_ADMIN`
- **Luồng gọi liên dịch vụ bên trong `match-service`:**
  1. Gọi `GET http://tournament-service/api/v1/tournaments/{tournamentId}` xác minh giải đấu tồn tại, kiểm tra quyền sở hữu `organizerUsername` và kiểm tra `matchTime` nằm trong khoảng `[startDate, endDate]`.
  2. Gọi `GET http://tournament-service/api/v1/competitions/{competitionId}` xác minh nội dung thuộc đúng giải đấu.
  3. Kiểm tra 2 `Participant` đã được duyệt (`APPROVED`) và kiểm tra xung đột lịch thi đấu 120 phút (sân, trọng tài, đội).
- **Request Body:**
  ```json
  {
    "tournamentId": 1,
    "competitionId": 1,
    "round": "Vòng 1",
    "participant1Id": 1,
    "participant2Id": 2,
    "matchTime": "2026-11-20T19:00:00",
    "location": "SVĐ Mỹ Đình",
    "refereeUsername": "referee1",
    "status": "SCHEDULED"
  }
  ```
- **Bảng ánh xạ mã phản hồi và xử lý lỗi tích hợp:**

| Tình huống | Phản hồi từ Provider | Hành vi xử lý tại Consumer (`match-service`) | Mã HTTP trả cho Client |
|---|:-:|---|:-:|
| Giải đấu & đội hợp lệ, không trùng lịch | `200 OK` | Lưu trận đấu vào `match_db`, đính kèm header `X-Tournament-Provider-Instance` | **`201 Created`** |
| `tournamentId` không tồn tại | `404 Not Found` | `TournamentClient` bắt `404` -> trả `false`; `MatchService` từ chối tạo trận với thông báo nghiệp vụ rõ ràng | **`400 Bad Request`** |
| Trùng ca thi đấu sân / trọng tài / đội (< 120 phút) | `200 OK` | Phát hiện xung đột lịch trong `match_db` | **`409 Conflict`** |
| Thiếu/hết hạn JWT hoặc sai vai trò | — | Chặn ngay tại `JwtAuthenticationFilter` / `@PreAuthorize` | **`401` / `403`** |
| Toàn bộ instance `TOURNAMENT-SERVICE` dừng hoặc quá timeout (`2s`/`10s`) | Connection Refused / Timeout | Thử lại tối đa 2 lần, ghi `WARN` kèm `requestId` vào log và trả JSON lỗi chuẩn (không lộ stack trace) | **`503 Service Unavailable`** |

### 3.2. Ghi nhận và Xác nhận Kết quả Trận đấu (`result-service` -> `match-service` + `ranking-service`)
- **Bước 1 — Trọng tài bắt đầu trận:** `PATCH /api/v1/matches/{id}` (`{"status": "ONGOING"}`, vai trò `ROLE_REFEREE` được phân công).
- **Bước 2 — Trọng tài nhập tỷ số:** `POST /api/v1/results` -> `result-service` gọi `GET http://match-service/api/v1/matches/{matchId}` kiểm tra trận đang `ONGOING` và đã tới giờ thi đấu -> lưu kết quả trạng thái `PENDING_CONFIRMATION` (`201 Created`).
- **Bước 3 — Ban tổ chức xác nhận chính thức:** `PUT /api/v1/results/{id}/confirm` (`ROLE_ORGANIZER` / `ROLE_ADMIN`):
  1. `result-service` chuyển trạng thái kết quả sang `CONFIRMED`.
  2. Gọi đồng bộ `PUT http://match-service/api/v1/matches/{matchId}` với quyền nội bộ `ROLE_INTERNAL_RESULT_SYNC` kèm tỷ số -> `match-service` chuyển trận sang `FINISHED` (ngăn người dùng đặt `FINISHED` trực tiếp bằng tay — trả `403 Forbidden` nếu gọi trực tiếp).
  3. Gọi đồng bộ `http://ranking-service` tính toán và cập nhật lại bảng xếp hạng. Nếu một đích tạm thời lỗi, `ResultSyncRecoveryWorker` tự động thử đồng bộ lại theo chu kỳ với backoff.

---

## 4. Hợp đồng Sự kiện Bất đồng bộ qua RabbitMQ (`MatchFinishedEvent`)

- **Cơ chế xuất bản an toàn giao dịch:** `match-service` sử dụng `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` — chỉ gửi message lên RabbitMQ sau khi trạng thái `FINISHED` đã commit thành công xuống `match_db`.
- **Cấu hình Broker:**
  - **Exchange:** `sports.exchange` (`TopicExchange`, `durable = true`)
  - **Routing Key:** `match.finished`
  - **Queue:** `sports.notification.queue` (`durable = true`, message `delivery_mode = 2` bền vững trên volume `rabbitmq_data`)
- **Producer:** `match-service`
- **Consumer:** `notification-service` (`NotificationConsumer` kiểm tra chống trùng idempotent theo `type = MATCH_FINISHED` + `referenceId = matchId` trước khi lưu vào `notification_db`).
- **Payload JSON mẫu:**
  ```json
  {
    "matchId": 27,
    "tournamentId": 12,
    "competitionId": 12,
    "participant1": "CLB Hà Nội",
    "participant2": "CLB Thể Công Viettel",
    "scoreParticipant1": 3,
    "scoreParticipant2": 1,
    "penaltyScore1": null,
    "penaltyScore2": null,
    "winner": "CLB Hà Nội",
    "finishedAt": "2026-11-18T02:28:40"
  }
  ```

---

## 5. Định dạng Phản hồi Lỗi Thống nhất (`ErrorResponse`)

Toàn bộ 8 dịch vụ nghiệp vụ chuẩn hóa cấu trúc JSON lỗi qua `GlobalExceptionHandler` (không bao giờ trả stack trace Java thô cho client):

```json
{
  "timestamp": "2026-11-18T02:25:10.412Z",
  "status": 503,
  "error": "Service Unavailable",
  "message": "Tournament Service (TOURNAMENT-SERVICE) is temporarily unavailable via Service Discovery",
  "path": "/api/v1/matches",
  "errors": null
}
```
