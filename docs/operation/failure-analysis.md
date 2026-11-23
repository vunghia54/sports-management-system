# PHÂN TÍCH SỰ CỐ, NHẬT KÝ (LOG) VÀ KHẢ NĂNG PHỤC HỒI (FAILURE ANALYSIS – TH8)

**Dự án:** Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – Microservices)  
**Phạm vi phân tích:** Luồng giao tiếp Consumer (`match-service`) $\rightarrow$ Eureka Registry (`service-registry`) $\rightarrow$ Provider (`tournament-service` x2 instances) và PostgreSQL (`postgres-db`).  
**Nguồn log thực tế:** [`docs/evidence/06-provider-stop.txt`](../evidence/06-provider-stop.txt) và [`docs/evidence/09-service-logs.txt`](../evidence/09-service-logs.txt).  

---

## 1. Phân tích Sự cố 1 — Toàn bộ Provider `TOURNAMENT-SERVICE` ngừng hoạt động (DEP03B)

| Thuộc tính | Chi tiết ghi nhận thực tế |
|---|---|
| **Thời điểm xảy ra lỗi** | `2026-11-23T10:50:30+07:00` |
| **Dịch vụ dừng sự cố** | `sports-tournament-service-1` (`:8081`) và `sports-tournament-service-2` (`:8091`) |
| **Dịch vụ bị ảnh hưởng** | `match-service` (`sports-match-service:8082`) khi xử lý nghiệp vụ tạo trận đấu `POST /api/v1/matches` |
| **Log ghi nhận tại `match-service`** | `2026-11-23T10:50:30.567+07:00  WARN 1 --- [match-service] [nio-8082-exec-3] o.s.c.l.core.RoundRobinLoadBalancer      : No servers available for service: tournament-service`<br/>`2026-11-23T10:50:30.570+07:00  WARN 1 --- [match-service] [nio-8082-exec-3] o.s.c.l.core.RoundRobinLoadBalancer      : No servers available for service: tournament-service` |
| **Nguyên nhân kỹ thuật** | `TournamentClient.getTournamentById(Long)` gọi `http://tournament-service/api/v1/tournaments/{id}` thông qua `@LoadBalanced RestClient`. Do cả 2 container Provider đã dừng và bị loại khỏi danh bạ Eureka, `RoundRobinLoadBalancer` không tìm thấy server khả dụng nào cho service ID `tournament-service`, ném ngoại lệ ở cả 2 lần thử (`attempt <= 2`). |
| **HTTP Response trả về Client** | **HTTP `503 Service Unavailable`**<br/>`{"status":503,"message":"Tournament Service (TOURNAMENT-SERVICE) is unavailable when verifying Tournament ID: 1","errors":null}` |
| **Tác động dữ liệu nghiệp vụ** | **Không phát sinh dữ liệu sai:** Trước khi gọi lỗi có `1` trận đấu trong `match_db`; sau khi yêu cầu thất bại, số trận đấu vẫn là `1` (`noCorruptedMatchSaved: true`). `match-service` tuyệt đối không tự đánh dấu tạo trận thành công khi chưa xác minh được giải đấu từ `tournament-service`. |
| **Khả năng phục hồi & Giải pháp** | Khi chạy `docker compose start tournament-service tournament-service-2`, 2 instance tự khởi động, gửi Heartbeat lên `service-registry` (`:8761`) và xuất hiện lại với status `UP`. Sau tối đa `3–10 giây` (chu kỳ `eureka.client.registry-fetch-interval-seconds=3` và `spring.cloud.loadbalancer.cache.ttl=3s`), `match-service` tự động gọi lại thành công (`201 Created`, Match ID `3` tại `2026-11-23T10:51:08+07:00`) mà **không cần khởi động lại `match-service`**. |

---

## 2. Phân tích Sự cố 2 — Dừng 1 trong 2 Instance Provider (Failover – DEP03A)

| Thuộc tính | Chi tiết ghi nhận thực tế |
|---|---|
| **Thời điểm thực hiện** | `2026-11-23T10:50:20+07:00` |
| **Thao tác sự cố** | Dừng đơn lẻ `sports-tournament-service-1` (`:8081`), giữ nguyên `sports-tournament-service-2` (`:8091`) |
| **Nguyên nhân & Cơ chế xử lý** | `service-registry` xóa instance `tournament-service:8081` khỏi danh sách `TOURNAMENT-SERVICE` (nhờ cấu hình `enable-self-preservation=false`, `eviction-interval-timer-in-ms=3000`). `match-service` cập nhật cache LoadBalancer (`cache.ttl=3s`) và chuyển toàn bộ request xác minh giải đấu sang `tournament-service:8091`. Ngoài ra, hàm `TournamentClient.getTournamentById` có cơ chế retry giới hạn 2 lần (`attempt = 1..2`), giúp tránh lỗi thoáng qua nếu một request rơi đúng vào khoảnh khắc chuyển tiếp cache. |
| **Kết quả quan sát** | `POST /api/v1/matches` vẫn tạo thành công Match ID `2` (`201 Created`) qua `tournament-service:8091`. Tính sẵn sàng của nghiệp vụ lập lịch thi đấu được duy trì liên tục. |

---

## 3. Phân tích Sự cố 3 — Giải đấu không tồn tại (Provider trả `404 Not Found`)

| Thuộc tính | Chi tiết ghi nhận thực tế |
|---|---|
| **Thời điểm kiểm tra** | `2026-11-23T10:50:16+07:00` |
| **Tình huống** | Client gửi `POST /api/v1/matches` với `tournamentId = 999999` |
| **Cơ chế xử lý lỗi** | `TournamentClient.getTournamentById(999999)` nhận `404 Not Found` từ `tournament-service`, ánh xạ thành `TournamentNotFoundException` (trả `null` cho `MatchService`, không retry vô ích). `MatchService.requireTournamentMap` kiểm tra `null` và ném `ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tournament ID: 999999")`. |
| **HTTP Response** | **HTTP `400 Bad Request`**: `{"status":400,"message":"Invalid tournament ID: 999999","errors":null}` |
| **Ý nghĩa** | Phân biệt rõ lỗi dữ liệu đầu vào (`400 Bad Request`) với lỗi hạ tầng Provider mất kết nối (`503 Service Unavailable`), không làm phát sinh bản ghi mồ côi trong `match_db`. |

---

## 4. Phân tích Sự cố 4 — Khởi động lại Container Database (`postgres-db`) & Toàn hệ thống (DEP05 & DEP06)

| Thuộc tính | Chi tiết ghi nhận thực tế |
|---|---|
| **Thời điểm thực hiện** | DEP05: `2026-11-23T10:51:15+07:00` \| DEP06: `2026-11-23T10:53:17+07:00` |
| **Log tại `postgres-db`** | `2026-11-23 03:51:21.770 UTC [1] LOG: starting PostgreSQL 15.20 ...`<br/>`2026-11-23 03:51:21.802 UTC [1] LOG: database system is ready to accept connections` |
| **Log tại `service-registry`** | Ghi nhận lần lượt toàn bộ 10 instances (`API-GATEWAY`, `AUTH-SERVICE`, `TOURNAMENT-SERVICE` x2, `RANKING-SERVICE`, `ATHLETE-SERVICE`, `TEAM-SERVICE`, `MATCH-SERVICE`, `NOTIFICATION-SERVICE`, `RESULT-SERVICE`) đăng ký lại với `status UP (replication=false)`. |
| **Ảnh hưởng & Phục hồi** | Trong vài giây `postgres-db` restart, các kết nối cũ trong HikariCP connection pool bị ngắt; ngay khi PostgreSQL mở cổng `5432` trở lại, HikariCP tự tạo lại connection mới và `/actuator/health` của cả 11 container trở lại `UP`. Toàn bộ dữ liệu `Giai Bong Da Sinh Vien TH8 (6162)` (`id=1`) và trận đấu `Vong 1 - Bang A` (`id=1`) được bảo toàn 100% nhờ named volume `postgres_data`. |

---

## 5. Phân tích các Lỗi Cấu hình & Kiểm thử Đã Phát hiện và Khắc phục Trong Quá Trình Triển khai TH8

1. **Lỗi thiếu `Actuator` và bị `SecurityConfig` chặn `401 Unauthorized`:**
   - *Nguyên nhân:* Trước TH8, cả 10 module chưa có `spring-boot-starter-actuator`, và 8 Business Services chặn toàn bộ URL không nằm trong whitelist bằng `.anyRequest().authenticated()`.
   - *Giải pháp:* Bổ sung `spring-boot-starter-actuator` vào 10 `pom.xml`, cấu hình `management.endpoints.web.exposure.include=health,info` + `show-details=never`, và mở `.permitAll()` riêng cho `/actuator/health`, `/actuator/health/**`, `/actuator/info` trong 8 lớp `SecurityConfig.java`.
2. **Lỗi `JwtSecretStartupValidationTest` khi môi trường shell đang set sẵn biến `JWT_SECRET`:**
   - *Nguyên nhân:* Test `jwtTokenProvider_failsFastWhenJwtSecretMissing` kiểm tra ứng dụng từ chối khởi động khi không cấu hình `jwt.secret`. Nếu shell hệ điều hành đang export biến môi trường `JWT_SECRET`, Spring Boot tự động ánh xạ `jwt.secret=${JWT_SECRET}` khiến test thấy có secret hợp lệ và fail assertion.
   - *Giải pháp:* Đảm bảo không export `JWT_SECRET` toàn cục khi chạy bộ test Maven (`Remove-Item Env:\JWT_SECRET`) và tách cấu hình runtime qua file `.env` dành riêng cho Docker Compose.
3. **Lỗi thiếu `healthcheck` ứng dụng và xung đột container legacy trong Docker:**
   - *Nguyên nhân:* `docker-compose.yml` cũ chỉ có `healthcheck` cho `postgres-db` và dùng `condition: service_started` cho `service-registry`, khiến các Business Services khởi động trước khi Eureka Server sẵn sàng nhận đăng ký; đồng thời có 2 container dừng thủ công từ trước (`sports-postgres`, `sports-rabbitmq`) trùng tên.
   - *Giải pháp:* Thêm `healthcheck` cho `rabbitmq`, `service-registry`, `api-gateway` và toàn bộ 9 container nghiệp vụ dùng `/actuator/health`; dùng `depends_on: condition: service_healthy`; đổi tên 2 container legacy để giữ an toàn dữ liệu cũ mà không xung đột tên Compose mới.
4. **Bảo mật Log & Endpoint quản trị:**
   - Rà soát log thực tế trong `09-service-logs.txt`: không có mật khẩu DB, không có `JWT_SECRET`, không có dữ liệu PII/CCCD vận động viên bị in ra log hệ thống; `/actuator/health` không lộ cấu hình nội bộ (`show-details=never`).
