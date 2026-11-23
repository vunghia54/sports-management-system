# KỊCH BẢN VÀ KẾT QUẢ KIỂM THỬ TRIỂN KHAI & VẬN HÀNH (THỰC HÀNH 8)

**Dự án:** Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – Microservices)  
**Môi trường kiểm thử:** Docker Compose Cluster (`13 containers` trên mạng `sports-net` + PostgreSQL Volume `postgres_data`)  
**Kịch bản tự động:** [`test_th8_deployment.ps1`](../../test_th8_deployment.ps1)  
**Thư mục kết quả thô & bằng chứng:** [`test-results/`](test-results/) và [`docs/evidence/`](../evidence/)  

---

## 1. Bảng Tổng Hợp Kết Quả Kiểm Thử (DEP01 – DEP06 & Tích hợp Hệ thống Thể thao)

| Mã TC | Nhóm / Tình huống kiểm thử | Thao tác thực hiện trên Docker Compose | Kết quả mong đợi | Kết quả thực tế quan sát được | Trạng thái | Bằng chứng |
| :-: |---|---|---|---| :-: |---|
| **DEP01** | **Khởi động toàn hệ thống, Eureka & 8 Database** | Chạy `docker compose up -d --build`, kiểm tra `docker compose ps`, danh sách DB trong `sports-postgres`, và `/eureka/apps`. | Toàn bộ 13 containers ở trạng thái `healthy`; 8 DB độc lập được tạo; 9 ứng dụng (10 instances) đăng ký `UP` trên Eureka. | 13/13 containers đạt `(healthy)`; `psql \l` xác nhận đủ 8 DB (`auth_db`, `tournament_db`, `team_db`, `athlete_db`, `match_db`, `result_db`, `ranking_db`, `notification_db`); Eureka hiển thị đủ 9 Service IDs (riêng `TOURNAMENT-SERVICE` có 2 instances `:8081` và `:8091`). | **PASS** | [`01-docker-compose-status.txt`](../evidence/01-docker-compose-status.txt), [`02-eureka-dashboard.json`](../evidence/02-eureka-dashboard.json), [`DEP01-postgres-databases.txt`](test-results/DEP01-postgres-databases.txt) |
| **DEP02** | **Kiểm tra Spring Boot Actuator Health Check** | Gọi `GET http://localhost:<port>/actuator/health` trên cả 11 container Spring Boot (`8761`, `8080`, `8081`, `8091`, `8082`–`8088`). | Tất cả trả về HTTP `200 OK`, `status: "UP"`, không lộ thông tin nhạy cảm (`show-details: never`). | 11/11 endpoint đều trả về HTTP `200`, nội dung `{"groups":["liveness","readiness"],"status":"UP"}`. | **PASS** | [`05-actuator-health.json`](../evidence/05-actuator-health.json), [`DEP02-actuator-health.json`](test-results/DEP02-actuator-health.json) |
| **SP-INT01** | **Tích hợp Consumer $\rightarrow$ Provider hợp lệ & Load Balancing** | Đăng nhập `organizer1` & `manager1`, tạo giải đấu `Giai Bong Da Sinh Vien TH8 (6162)` (`id=1`), đội tuyển, gửi 20 requests discovery và tạo trận đấu `POST /api/v1/matches`. | `match-service` phân giải `http://tournament-service` qua Eureka; 20 requests chia đều cho `:8081` & `:8091`; tạo trận trả `201 Created` kèm `X-Tournament-Provider-Instance`. | 20 requests phân phối **10 lần `:8081` / 10 lần `:8091`**; tạo trận đấu ID `1` trả về HTTP `201 Created`, header `X-Tournament-Provider-Instance: tournament-service:8091`. | **PASS** | [`03-match-tournament-success.json`](../evidence/03-match-tournament-success.json) |
| **SP-INT02** | **Tích hợp lỗi: Tournament ID không tồn tại (`404` $\rightarrow$ `400`)** | Gửi `POST /api/v1/matches` với `tournamentId = 999999` không tồn tại trong `tournament_db`. | Provider trả `404`, Consumer chặn tạo trận, không ghi bản ghi rác vào `match_db` và trả `400 Bad Request`. | Trả về HTTP `400`, body `{"status":400,"message":"Invalid tournament ID: 999999","errors":null}`. | **PASS** | [`04-provider-error.json`](../evidence/04-provider-error.json) |
| **DEP03A** | **Đặc thù thể thao: Dừng 1 instance `Tournament Service` (Failover)** | Chạy `docker compose stop tournament-service` (dừng `:8081`), giữ `tournament-service-2` (`:8091`), sau đó gửi `POST /api/v1/matches`. | Hệ thống vẫn hoạt động bình thường nhờ instance `:8091` còn lại, tạo được trận đấu mới. | `discoverTournamentInstance` và `POST /api/v1/matches` đều định tuyến sang `tournament-service:8091` và tạo thành công Match ID `2` (`201 Created`). | **PASS** | [`06-provider-stop.txt`](../evidence/06-provider-stop.txt), [`DEP03-provider-stop.json`](test-results/DEP03-provider-stop.json) |
| **DEP03B** | **Dừng toàn bộ Business Provider (`Tournament Service`)** | Chạy `docker compose stop tournament-service-2` (không còn instance nào của `TOURNAMENT-SERVICE`), sau đó gửi `POST /api/v1/matches`. | `match-service` trả về `503 Service Unavailable`, ghi log rõ nguyên nhân và **không tạo Match sai** khi chưa xác minh được giải đấu. | Trả về HTTP `503`, body `{"status":503,"message":"Tournament Service (TOURNAMENT-SERVICE) is unavailable when verifying Tournament ID: 1"}`; số lượng Match giữ nguyên (`1 == 1`); log ghi `No servers available for service: tournament-service`. | **PASS** | [`06-provider-stop.txt`](../evidence/06-provider-stop.txt), [`DEP03-provider-stop.json`](test-results/DEP03-provider-stop.json) |
| **DEP04** | **Khởi động lại Provider & Phục hồi giao tiếp** | Chạy `docker compose start tournament-service tournament-service-2`, đợi container `healthy` và đồng bộ Eureka, rồi gọi lại `POST /api/v1/matches`. | Cả 2 instance tự đăng ký lại vào Eureka (`UP`), Consumer tự phục hồi khả năng gọi Provider mà không cần restart Consumer. | `match-service` phát hiện lại `tournament-service:8091` và tạo thành công Match ID `3` (`201 Created`, `X-Tournament-Provider-Instance: tournament-service:8091`). | **PASS** | [`07-provider-restart.json`](../evidence/07-provider-restart.json), [`DEP04-provider-restart.json`](test-results/DEP04-provider-restart.json) |
| **DEP05** | **Restart Database Container & Bảo toàn dữ liệu** | Truy vấn Tournament ID `1` và Match ID `1`; chạy `docker compose restart postgres-db`; sau đó truy vấn lại qua API Gateway. | Dữ liệu giải đấu và trận đấu còn nguyên vẹn 100%, các service tự phục hồi kết nối HikariCP tới PostgreSQL. | Dữ liệu trước và sau `restart postgres-db` khớp hoàn toàn (`tournamentPreserved: true`, `matchPreserved: true`). | **PASS** | [`08-database-persistence.json`](../evidence/08-database-persistence.json), [`DEP05-db-restart-persistence.json`](test-results/DEP05-db-restart-persistence.json) |
| **DEP06** | **Khởi động lại toàn bộ hệ thống (không xóa Volume)** | Chạy `docker compose down` (không dùng `-v`), sau đó `docker compose up -d`; kiểm tra container, Eureka và dữ liệu cũ. | Toàn bộ 13 containers khởi động lại khỏe mạnh, đăng ký Eureka và giữ nguyên dữ liệu giải đấu/trận đấu đã tạo. | Toàn bộ 11 Spring Boot containers đạt `/actuator/health = UP` sau `91.9s`; Tournament ID `1` (`Giai Bong Da Sinh Vien TH8 (6162)`) và Match ID `1` (`Vong 1 - Bang A`) còn nguyên (`dataPreserved100Percent: true`). | **PASS** | [`DEP06-full-system-restart.json`](test-results/DEP06-full-system-restart.json), [`09-service-logs.txt`](../evidence/09-service-logs.txt) |

---

## 2. Kết Quả Kiểm Thử Actuator Chi Tiết (DEP02 — Thời điểm 2026-11-23T10:50:06+07:00)

| Service Name | Container Name | Endpoint | HTTP Status | Response Body | Trạng thái |
|---|---|---| :-: |---| :-: |
| `service-registry` | `sports-service-registry` | `http://localhost:8761/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `api-gateway` | `sports-api-gateway` | `http://localhost:8080/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `tournament-service (1)` | `sports-tournament-service-1` | `http://localhost:8081/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `tournament-service (2)` | `sports-tournament-service-2` | `http://localhost:8091/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `match-service` | `sports-match-service` | `http://localhost:8082/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `auth-service` | `sports-auth-service` | `http://localhost:8083/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `notification-service` | `sports-notification-service` | `http://localhost:8084/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `team-service` | `sports-team-service` | `http://localhost:8085/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `athlete-service` | `sports-athlete-service` | `http://localhost:8086/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `result-service` | `sports-result-service` | `http://localhost:8087/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |
| `ranking-service` | `sports-ranking-service` | `http://localhost:8088/actuator/health` | `200` | `{"groups":["liveness","readiness"],"status":"UP"}` | **PASS** |

---

## 3. Phân Phối Tải 20 Requests (`Match Service` $\rightarrow$ `Tournament Service`)

Thực hiện gọi liên tiếp 20 lần `GET http://localhost:8082/api/v1/matches/discovery/tournament-instance` trong môi trường Docker network `sports-net` (chi tiết tại [`03-match-tournament-success.json`](../evidence/03-match-tournament-success.json)):

- **Lần 1, 3, 5, 7, 9, 11, 13, 15, 17, 19 (10 lần):** Xử lý bởi `tournament-service:8081` (`50%`) — `200 OK`
- **Lần 2, 4, 6, 8, 10, 12, 14, 16, 18, 20 (10 lần):** Xử lý bởi `tournament-service:8091` (`50%`) — `200 OK`
- **Kết luận:** Spring Cloud `RoundRobinLoadBalancer` hoạt động chính xác bên trong mạng nội bộ Docker mà không cần hardcode IP hay port của từng container Provider.
