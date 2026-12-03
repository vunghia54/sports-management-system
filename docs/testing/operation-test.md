# BÁO CÁO KIỂM THỬ TRIỂN KHAI, VẬN HÀNH, GIÁM SÁT & SỰ CỐ (OPERATION TEST — MỤC 2.4 & 2.5)

**Phạm vi đánh giá:** Barem mục `2.4` (2,0 điểm — Container hóa & Docker Compose) và mục `2.5` (1,5 điểm — Actuator, Log, Dừng/Khởi động lại, Bảo toàn dữ liệu Volume & Phân tích sự cố).  
**Kịch bản kiểm thử tự động:** [`../../test_th8_deployment.ps1`](../../test_th8_deployment.ps1) -> kết quả tổng hợp [`../evidence/test-results/summary.json`](../evidence/test-results/summary.json) (**`10/10` kịch bản `DEP01`–`DEP06` & `SPORT01`–`SPORT04` đạt `PASS`**).

---

## 1. Minh chứng khởi động toàn hệ thống bằng Docker Compose (`DEP01`)

![Trạng thái 13 container hoạt động healthy trong lệnh docker compose ps](../evidence/test-results/dep01-compose-ps.png)

> **Giải thích & phân tích ảnh chụp `docker compose ps` (`dep01-compose-ps.png`):**
> - Toàn bộ 13 container chạy nền (`postgres-db`, `rabbitmq`, `service-registry`, `api-gateway`, `auth-service`, `tournament-service`, `tournament-service-2`, `team-service`, `athlete-service`, `match-service`, `result-service`, `ranking-service`, `notification-service`) đều đạt trạng thái **`Up (... healthy)`**, chứ không chỉ `Up` đơn thuần.
> - Container chạy một lần `db-init` hoàn tất nhiệm vụ tạo 8 tài khoản `<service>_user` cô lập quyền truy cập trên 8 cơ sở dữ liệu rồi thoát an toàn với mã **`Exited (0)`** trước khi các microservice nghiệp vụ khởi chạy (`depends_on: condition: service_completed_successfully`).

---

## 2. Kiểm tra Spring Boot Actuator Health & An toàn cấu hình (`DEP02`)

Tất cả 10 module Java đều cấu hình Spring Boot Actuator tại cổng dịch vụ tương ứng:
- `management.endpoints.web.exposure.include=health,info,prometheus`
- `management.endpoint.health.show-details=never` (tránh lộ cấu trúc DB nội bộ, phiên bản driver hay dung lượng ổ đĩa cho người dùng bên ngoài).

**Trích kết quả thực tế từ [`dep02-actuator-health.json`](../evidence/test-results/dep02-actuator-health.json):**

| Dịch vụ | Endpoint kiểm tra | HTTP Status | Body trả về | Kiểm tra `/actuator/env` (nhạy cảm) |
|---|---|:-:|---|:-:|
| `service-registry` (`:8761`) | `GET /actuator/health` | `200 OK` | `{"status":"UP"}` | Bị chặn (`404`/`401`) |
| `api-gateway` (`:8080`) | `GET /actuator/health` | `200 OK` | `{"status":"UP"}` | Bị chặn (`404`/`401`) |
| `tournament-service` (`:8081`, `:8091`) | `GET /actuator/health` | `200 OK` | `{"status":"UP"}` | Bị chặn (`401`/`403`) |
| `match-service` (`:8082`) | `GET /actuator/health` | `200 OK` | `{"status":"UP"}` *(kiểm tra cả PostgreSQL & RabbitMQ)* | Bị chặn (`401`/`403`) |
| `auth`, `team`, `athlete`, `result`, `ranking`, `notification` | `GET /actuator/health` | `200 OK` | `{"status":"UP"}` *(đủ 11/11 container UP)* | Bị chặn (`401`/`403`) |

---

## 3. Theo dõi Log liên dịch vụ qua mã `X-Request-Id` (`DEP03` & `SPORT04`)

### 3.1. Tương quan log giữa `api-gateway` và `tournament-service` (`sport04-request-id-logs.txt`)
Khi gửi request `GET http://localhost:8080/api/v1/tournaments/1` kèm header `X-Request-Id: sport04-trace-70693`, mã này đi xuyên từ Gateway xuống microservice phía sau:

```text
api-gateway-1         | 2026-11-18T02:34:18.412+07:00  INFO 1 --- [api-gateway] [nio-8080-exec-4] [sport04-trace-70693] c.s.m.gateway.config.RequestIdFilter : GET /api/v1/tournaments/1 -> 200 (11 ms)
tournament-service-1  | 2026-11-18T02:34:18.409+07:00  INFO 1 --- [tournament-service] [nio-8081-exec-7] [sport04-trace-70693] c.s.m.t.config.RequestIdFilter       : Handled GET /api/v1/tournaments/1 on instance tournament-service:8081
```

### 3.2. Đọc log chẩn đoán lỗi khi dừng toàn bộ Provider (`dep03-match-service.log`)
Khi dừng cả 2 container `tournament-service` và `tournament-service-2`:

```text
match-service-1  | 2026-11-17T00:58:28.252+07:00  WARN 1 --- [match-service] [nio-8082-exec-3] [9c8e1a20-4f12-4b99-9a01-3b71d0e8f114] c.s.m.match.client.TournamentClient    : Provider http://tournament-service discovery failed via Eureka/LoadBalancer: No instances available for tournament-service
match-service-1  | 2026-11-17T00:58:28.254+07:00  WARN 1 --- [match-service] [nio-8082-exec-3] [9c8e1a20-4f12-4b99-9a01-3b71d0e8f114] c.s.m.exception.GlobalExceptionHandler : HTTP 503 returned: Tournament Service (TOURNAMENT-SERVICE) has no available instances in Eureka Registry
```

> **Ý nghĩa vận hành:** Dòng log chỉ ra đầy đủ 5 yếu tố cần thiết để xử lý sự cố: **(1) Thời điểm chính xác theo múi giờ `+07:00`**, **(2) Tên dịch vụ phát sinh lỗi `[match-service]`**, **(3) Mã truy vết `[9c8e1a20-...]`**, **(4) Lớp xử lý `TournamentClient`**, và **(5) Nguyên nhân gốc `No instances available for tournament-service`**, đồng thời hoàn toàn không ghi lộ mật khẩu hay chuỗi JWT.

---

## 4. Bảng tổng hợp 10 kịch bản kiểm thử triển khai & vận hành (`test_th8_deployment.ps1`)

| Mã TC | Nội dung kiểm thử | Thao tác thực hiện | Kết quả thực tế | Đánh giá |
| :-: |---|---|---| :-: |
| **DEP01** | Build & khởi động toàn cụm Docker Compose | `docker compose up -d --build` | `db-init` thoát `0`, 13/13 container `healthy`, 9 ứng dụng đăng ký `UP` trên Eureka | **PASS** |
| **DEP02** | Kiểm tra Actuator Health & ẩn thông tin nhạy cảm | Gọi `/actuator/health`, `/actuator/prometheus`, `/actuator/env` trên 11 cổng Java | `11/11` trả `{"status":"UP"}` (`show-details=never`), `/actuator/env` bị chặn | **PASS** |
| **DEP03** | Dừng dịch vụ Provider & kiểm tra log lỗi | `docker compose stop tournament-service tournament-service-2` | Consumer trả `503 Service Unavailable`; log ghi rõ nguyên nhân và `requestId` | **PASS** |
| **DEP04** | Khởi động lại dịch vụ & tự phục hồi | `docker compose start tournament-service tournament-service-2` | Cả 2 container lên lại `healthy` sau `24.3s`, Eureka tự cập nhật `UP`, gọi lại `200 OK` | **PASS** |
| **DEP05** | Bảo toàn dữ liệu khi restart container DB & Service | Tạo giải đấu mới -> `docker compose restart postgres-db tournament-service auth-service` | Sau `31.7s` phục hồi, giải đấu vừa tạo vẫn còn nguyên vẹn qua API và `psql` | **PASS** |
| **DEP06** | Bảo toàn dữ liệu qua `docker compose down` & `up -d` | Gỡ toàn bộ container/network bằng `docker compose down` (không `-v`) rồi `up -d` | Named volume `postgres_data` và `rabbitmq_data` giữ nguyên toàn bộ user, giải đấu và message persistent (`delivery_mode=2`) | **PASS** |
| **SPORT01** | Cân bằng tải 2 instance & Failover 1 instance | Gửi 20 request LB -> dừng `:8081` -> gửi 10 request -> bật lại `:8081` | `10` req vào `:8081`, `10` req vào `:8091`; khi `:8081` dừng, `10/10` chuyển sang `:8091` | **PASS** |
| **SPORT02** | Luồng nghiệp vụ E2E + RabbitMQ trên Docker | Tạo giải -> đội -> VĐV -> duyệt đăng ký -> xếp lịch -> nhập & xác nhận tỷ số | Match chuyển `FINISHED`, BXH cộng 3 điểm, `notification-service` lưu thông báo từ RabbitMQ | **PASS** |
| **SPORT03** | Cô lập quyền truy cập cơ sở dữ liệu theo dịch vụ | Thử dùng `team_user` truy vấn `athlete_db` (`psql -U team_user -d athlete_db`) | Bị từ chối `FATAL: permission denied for database "athlete_db"`; đủ 8/8 DB thuộc quyền `<service>_user` | **PASS** |
| **SPORT04** | Truy vết log xuyên dịch vụ bằng `X-Request-Id` | Gửi request kèm `X-Request-Id: sport04-trace-70693` qua Gateway | Header phản hồi giữ nguyên mã và xuất hiện khớp trong log của cả `api-gateway` & `tournament-service` | **PASS** |

---

## 5. Phân tích chi tiết tình huống sự cố thực tế (Nguyên nhân – Ảnh hưởng – Xử lý)

### Tình huống 1: Toàn bộ instance của `TOURNAMENT-SERVICE` ngừng hoạt động đột ngột
1. **Nguyên nhân:** Container Provider bị dừng do bảo trì, lỗi cấu hình biến môi trường hoặc bị hệ điều hành thu hồi bộ nhớ (`OOMKilled` — exit code `137` khi cấp thiếu RAM cho Docker).
2. **Ảnh hưởng đối với hệ thống:**
   - Các chức năng **phụ thuộc trực tiếp** vào dữ liệu giải đấu như xem danh sách giải đấu hoặc tạo trận đấu mới (`POST /api/v1/matches` cần xác thực `tournamentId`) tạm thời không thực hiện được và nhận mã `503 Service Unavailable`.
   - Các dịch vụ **độc lập khác** như Đăng nhập (`auth-service`), Quản lý Hồ sơ VĐV (`athlete-service`), Xem thông báo cũ (`notification-service`) **vẫn hoạt động bình thường**, không xảy ra hiệu ứng sập dây chuyền (*Cascading Failure*) nhờ `connectTimeout=2s`, `readTimeout=10s` và cơ chế bắt ngoại lệ tại `TournamentClient`.
3. **Phương án phát hiện và khắc phục:**
   - **Phát hiện:** Quan sát `docker compose ps` thấy container `Exited` hoặc `unhealthy`; kiểm tra Eureka Dashboard (`:8761`) thấy mất `TOURNAMENT-SERVICE`; tra cứu log `docker compose logs match-service` theo mã `X-Request-Id` thấy thông báo `No instances available for tournament-service`.
   - **Khắc phục:** Kiểm tra log của chính `tournament-service` (`docker compose logs --tail=100 tournament-service`), xử lý nguyên nhân (ví dụ điều chỉnh giới hạn heap `-Xmx224m` trong `JAVA_TOOL_OPTIONS`) và khởi động lại bằng `docker compose up -d tournament-service tournament-service-2`. Sau khoảng `15–25s`, container vượt qua healthcheck `/actuator/health`, tự đăng ký lại vào Eureka và hệ thống tự phục hồi hoàn toàn mà không cần restart `match-service` hay `api-gateway`.

### Tình huống 2: Mất kết nối hoặc khởi động lại RabbitMQ / PostgreSQL khi đang vận hành
1. **Nguyên nhân:** Container hạ tầng `postgres-db` hoặc `rabbitmq` phải restart để bảo trì, hoặc toàn cụm chạy `docker compose down` rồi `docker compose up -d`.
2. **Ảnh hưởng nếu thiếu thiết kế bền vững:** Nếu không gắn Docker Volume hoặc không đặt `hostname: rabbitmq` cố định (khiến Erlang node name `rabbit@<random-id>` bị đổi sau khi tạo lại container), toàn bộ dữ liệu giải đấu và các message chưa tiêu thụ trong hàng đợi RabbitMQ sẽ bị mất trắng; hoặc nếu kết quả trận đấu đã `CONFIRMED` ở `result-service` nhưng `ranking-service` đang restart thì BXH bị lệch.
3. **Phương án xử lý đã áp dụng trong hệ thống:**
   - Gắn named volume `postgres_data:/var/lib/postgresql/data` và `rabbitmq_data:/var/lib/rabbitmq` kèm `hostname: rabbitmq` cố định và `delivery_mode = 2` (persistent message).
   - Triển khai `ResultSyncRecoveryWorker` trong `result-service` lưu trạng thái đồng bộ (`syncStatus`, `syncAttempts`, `nextRetryAt`) xuống `result_db` để tự động đồng bộ bù sang `match-service` và `ranking-service` ngay khi dịch vụ đích hoạt động trở lại.
