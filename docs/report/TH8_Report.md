# BÁO CÁO BÀI THỰC HÀNH SỐ 8: TRIỂN KHAI VÀ VẬN HÀNH DỊCH VỤ (MICROSERVICES)

**Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)  
**Đề tài:** Hệ thống Quản lý Thi đấu Thể thao theo Kiến trúc Hướng dịch vụ (**Sports Management System**)  
**Ngày hoàn thành & kiểm chứng:** 23/11/2026  

---

## 1. Giới thiệu Đề tài

### 1.1. Bối cảnh và mục tiêu Bài thực hành số 8
**Hệ thống Quản lý Thi đấu Thể thao (Sports Management System)** là bài tập lớn xuyên suốt từ Bài thực hành số 1 đến Bài thực hành số 8, số hóa toàn bộ quy trình tổ chức giải đấu đa môn (Bóng đá, Bóng rổ, Bóng chuyền, Cầu lông, Esports): quản lý danh mục môn thể thao & giải đấu, hồ sơ vận động viên, đội tuyển, đăng ký thi đấu, lập lịch trận đấu, ghi nhận & xác nhận kết quả, tự động tính bảng xếp hạng và gửi thông báo sự kiện.

Ở Bài thực hành số 8, thay vì chạy rời rạc trên máy lập trình viên (`mvn spring-boot:run` hoặc cấu hình `.run/` của IntelliJ), hệ thống được nâng cấp lên trạng thái **triển khai và vận hành độc lập bằng Docker và Docker Compose**, bổ sung khả năng giám sát sức khỏe ứng dụng qua **Spring Boot Actuator**, theo dõi nhật ký tập trung qua **Docker Logs**, bảo toàn dữ liệu qua **Docker Volume**, và kiểm thử các tình huống sự cố/phục hồi thực tế (`DEP01`–`DEP06`).

### 1.2. Phân biệt phần kế thừa từ TH1–TH7 và phần bổ sung ở TH8

| Giai đoạn | Thành phần đã hoàn thiện trước TH8 (Kế thừa TH1–TH7) | Nội dung được bổ sung / nâng cấp trong TH8 |
|---|---|---|
| **TH1 – TH5** | 8 Business Services (`auth`, `tournament`, `team`, `athlete`, `match`, `result`, `ranking`, `notification`), RESTful API `/api/v1/**`, JPA/Hibernate (Database-per-Service), Bean Validation, GlobalExceptionHandler, JWT HMAC-SHA256 & RBAC 5 vai trò. | Mở quyền truy cập có kiểm soát cho `/actuator/health`, `/actuator/health/**`, `/actuator/info` trong 8 lớp `SecurityConfig.java`, giữ nguyên toàn bộ quy tắc bảo mật API nghiệp vụ. |
| **TH6** | Giao tiếp đồng bộ `Match Service (Consumer)` $\rightarrow$ `Tournament Service (Provider)` qua `TournamentClient`, xử lý lỗi `404`/`503`, giao tiếp bất đồng bộ `RabbitMQ` (`sports.exchange` $\rightarrow$ `sports.notification.queue`), `Dockerfile` và `docker-compose.yml` khung ban đầu. | Nâng cấp cả 10 `Dockerfile` chạy dưới user non-root (`spring:spring`), chuẩn hóa `docker-compose.yml` (thêm `healthcheck` ứng dụng & RabbitMQ, `restart: unless-stopped`, truyền đầy đủ biến môi trường & `APP_DEMO_SEED_USERS`), mở rộng `.env.example`. |
| **TH7** | `service-registry` (Netflix Eureka Server `:8761`), `api-gateway` (`:8080`), 2 instances `tournament-service` (`:8081` & `:8091`), gọi dịch vụ qua `@LoadBalanced RestClient` theo Service ID (`http://tournament-service`). | Cho phép cấu hình `EUREKA_INSTANCE_HOSTNAME` & `SERVER_PORT` linh hoạt trong Docker network, bổ sung `spring-cloud-starter-loadbalancer` tường minh cho `tournament-service`, kiểm chứng cân bằng tải 20 requests và failover trong Docker Compose. |
| **TH8 (Mới)** | *(Chưa có trước TH8)* | Tích hợp **`spring-boot-starter-actuator`** trên cả 10 module (`show-details: never`); thiết kế `deployment-architecture.png` & `deployment-design.md`; xây dựng script `test_th8_deployment.ps1`; kiểm thử thực tế `DEP01`–`DEP06`; phân tích sự cố/log (`failure-analysis.md`); hướng dẫn vận hành (`operation-guide.md`) và cập nhật `README.md`. |

---

## 2. Kiến trúc Microservices Hiện tại

Hệ thống gồm **10 module Maven** đóng gói thành **11 container Spring Boot** kết hợp **2 container hạ tầng** (tổng cộng **13 containers**):

1. **`service-registry` (`SERVICE-REGISTRY`, `:8761`):** Máy chủ Netflix Eureka Server quản lý danh bạ và heartbeat của các dịch vụ.
2. **`api-gateway` (`API-GATEWAY`, `:8080`):** Cổng giao tiếp tập trung, phục vụ Web UI tĩnh, lọc CORS và định tuyến động qua Service ID.
3. **`auth-service` (`AUTH-SERVICE`, `:8083`, `auth_db`):** Xác thực BCrypt, cấp phát JWT HMAC-SHA256 và phân quyền 5 vai trò.
4. **`tournament-service` (`TOURNAMENT-SERVICE`, `:8081` & `:8091`, `tournament_db`):** **Provider trọng tâm** (chạy **2 instances**), quản lý Môn thể thao, Giải đấu, Nội dung, Luật và Thể thức thi đấu.
5. **`team-service` (`TEAM-SERVICE`, `:8085`, `team_db`):** Quản lý Đội tuyển và Thành viên đội.
6. **`athlete-service` (`ATHLETE-SERVICE`, `:8086`, `athlete_db`):** Quản lý Hồ sơ Vận động viên và bảo vệ dữ liệu cá nhân (PII).
7. **`match-service` (`MATCH-SERVICE`, `:8082`, `match_db`):** **Consumer trọng tâm & RabbitMQ Producer**, quản lý Đăng ký, `Participant`, Lịch thi đấu; gọi `TOURNAMENT-SERVICE` để xác minh giải đấu trước khi tạo trận đấu.
8. **`result-service` (`RESULT-SERVICE`, `:8087`, `result_db`):** Ghi nhận, xác nhận kết quả trận đấu và đồng bộ trạng thái bền vững (`RankingSyncTask`).
9. **`ranking-service` (`RANKING-SERVICE`, `:8088`, `ranking_db`):** Tính toán Bảng xếp hạng tự động (`ROUND_ROBIN` và `GROUP_STAGE`).
10. **`notification-service` (`NOTIFICATION-SERVICE`, `:8084`, `notification_db`):** **Async Consumer** lắng nghe sự kiện `MatchFinishedEvent` từ RabbitMQ.

---

## 3. Thiết kế Kiến trúc Triển khai

Kiến trúc triển khai chi tiết và bảng trách nhiệm từng service (Service, Responsibility, Database, Consumer, Provider, Số instance) được trình bày đầy đủ tại [`docs/deployment/deployment-design.md`](../deployment/deployment-design.md).

![Sơ đồ Kiến trúc Triển khai Hệ thống Quản lý Thi đấu Thể thao](../deployment/deployment-architecture.png)

*Hình 1: Sơ đồ kiến trúc triển khai Docker Compose (`sports-net`), Eureka Discovery, luồng Consumer `match-service` $\rightarrow$ 2 instance Provider `tournament-service`, 8 CSDL PostgreSQL trên Volume `postgres_data`, RabbitMQ và Spring Boot Actuator.*

---

## 4. Container hóa Dịch vụ (Dockerfile & Maven Build)

### 4.1. Chiến lược đóng gói Maven & Dockerfile
- Tất cả 10 module sử dụng **Java 17** (`<java.version>17</java.version>`) trên nền **Spring Boot 4.1.1** và **Spring Cloud 2025.1.4**.
- Mỗi module có một `Dockerfile` riêng dựa trên base image nhẹ `eclipse-temurin:17-jre-alpine`, tạo nhóm và người dùng không có quyền root (`spring:spring`), sao chép file JAR đã đóng gói từ `<service>/target/*.jar` và khởi chạy bằng `ENTRYPOINT ["java", "-jar", "app.jar"]`.
- Không đưa bất kỳ file `.env`, mật khẩu database hay `JWT_SECRET` vào bên trong Docker image.

### 4.2. Kết quả biên dịch & đóng gói Maven tại thư mục gốc
- **Lệnh thực thi:** `.\mvnw.cmd clean test package` (sau đó xác minh lại toàn repo bằng `.\mvnw.cmd test -q`, không export biến `JWT_SECRET` toàn cục để đảm bảo `JwtSecretStartupValidationTest` kiểm chứng đúng cơ chế fail-fast).
- **Kết quả:** Toàn bộ 10 module biên dịch thành công (`BUILD SUCCESS`), sinh đủ 10 executable JAR (`47 MB` – `95 MB`) trong `<module>/target/*-0.0.1-SNAPSHOT.jar`, đạt **99/99** unit/integration tests (`0` failures, `0` errors, `0` skipped: `api-gateway` 12, `auth-service` 16, `tournament-service` 11, `team-service` 8, `athlete-service` 4, `match-service` 20, `result-service` 11, `ranking-service` 13, `notification-service` 4, `service-registry` 0).

---

## 5. Docker Compose và Network (`sports-net`)

File [`docker-compose.yml`](../../docker-compose.yml) điều phối toàn bộ **13 containers** trên mạng bridge riêng tên **`sports-net`**:

- **Phân giải DNS nội bộ (không dùng `localhost` giữa các container):**
  - Eureka Server URL trong các container: `http://service-registry:8761/eureka/`
  - Kết nối PostgreSQL: `jdbc:postgresql://postgres-db:5432/<service>_db`
  - Kết nối RabbitMQ: `SPRING_RABBITMQ_HOST=rabbitmq` (`5672`)
  - Giao tiếp liên dịch vụ qua Service ID: `http://tournament-service`, `http://team-service`, `http://athlete-service`, `http://match-service`, `http://result-service`, `http://ranking-service`.
- **Kiểm soát thứ tự khởi động bằng `healthcheck` + `condition: service_healthy`:**
  - `postgres-db` kiểm tra bằng `pg_isready -U sports -d tournament_db`.
  - `rabbitmq` kiểm tra bằng `rabbitmq-diagnostics -q ping`.
  - `service-registry`, `api-gateway` và 9 container nghiệp vụ kiểm tra bằng `wget -qO- http://localhost:<port>/actuator/health || exit 1`.
  - Toàn bộ 13 containers đều áp dụng chính sách `restart: unless-stopped`.

---

## 6. Cấu hình PostgreSQL, Database-per-Service và Docker Volume

- **8 cơ sở dữ liệu tách biệt hoàn toàn:** File [`docker/init-multiple-dbs.sql`](../../docker/init-multiple-dbs.sql) tạo `auth_db`, `tournament_db`, `team_db`, `athlete_db`, `match_db`, `result_db`, `ranking_db`, `notification_db` cho tài khoản `sports`.
- **Tính nhất quán đa instance:** Cả 2 instance `sports-tournament-service-1` (`:8081`) và `sports-tournament-service-2` (`:8091`) cùng kết nối tới `tournament_db`, đảm bảo dữ liệu giải đấu luôn nhất quán khi LoadBalancer phân phối request.
- **Bảo toàn dữ liệu với Named Volume:** Volume `postgres_data` được gắn vào `/var/lib/postgresql/data`. Đã xác minh thực tế qua `docker exec sports-postgres psql -U sports -d postgres -c "\l"` (chi tiết tại [`DEP01-postgres-databases.txt`](../test/test-results/DEP01-postgres-databases.txt)).
- **Quản lý biến môi trường:** Đã cung cấp file mẫu [`.env.example`](../../.env.example) không chứa giá trị bí mật thật và đưa `.env` vào [`.gitignore`](../../.gitignore).

---

## 7. Service Registry và Service Discovery

- Kiểm tra thực tế qua `GET http://localhost:8761/eureka/apps` ([`02-eureka-dashboard.json`](../evidence/02-eureka-dashboard.json)) xác nhận đầy đủ **9 Service ID** (`API-GATEWAY`, `AUTH-SERVICE`, `TOURNAMENT-SERVICE`, `TEAM-SERVICE`, `ATHLETE-SERVICE`, `MATCH-SERVICE`, `RESULT-SERVICE`, `RANKING-SERVICE`, `NOTIFICATION-SERVICE`), tổng cộng **10 instance** ở trạng thái `UP` (riêng `TOURNAMENT-SERVICE` có `tournament-service:8081` và `tournament-service:8091`).
- Kiểm tra **20 requests** liên tiếp từ `match-service` (`GET http://localhost:8082/api/v1/matches/discovery/tournament-instance`) cho kết quả phân phối **10 lần `:8081` (50%) / 10 lần `:8091` (50%)** ([`03-match-tournament-success.json`](../evidence/03-match-tournament-success.json)).

---

## 8. Spring Boot Actuator và Quản lý Log

- **Cấu hình Actuator trên cả 10 module (`pom.xml` + `application.properties` + `SecurityConfig.java`):**
  ```properties
  management.endpoints.web.exposure.include=health,info
  management.endpoint.health.show-details=never
  ```
- Kết quả gọi `GET /actuator/health` trên cả 11 container Spring Boot tại thời điểm `2026-11-23T10:50:06+07:00`: **11/11** trả về `HTTP 200`, body `{"groups":["liveness","readiness"],"status":"UP"}`, ẩn toàn bộ chi tiết nhạy cảm ([`05-actuator-health.json`](../evidence/05-actuator-health.json)).
- Đã thu thập và phân tích log thực tế của `match-service`, `tournament-service` (Instance 1 & 2), `service-registry` và `postgres-db` bằng `docker compose logs` tại [`09-service-logs.txt`](../evidence/09-service-logs.txt).

---

## 9. Kết quả Kiểm thử DEP01 – DEP06 và Tình huống Đặc thù Thể thao

Toàn bộ kiểm thử được thực thi trực tiếp trên cụm 13 containers bằng [`test_th8_deployment.ps1`](../../test_th8_deployment.ps1) (tài liệu chi tiết tại [`docs/test/deployment-test-cases.md`](../test/deployment-test-cases.md)):

| Mã TC | Mô tả tình huống | Kết quả thực tế quan sát | Trạng thái |
| :-: |---|---| :-: |
| **DEP01** | Khởi động Docker Compose, kiểm tra 13 containers, 8 DB PostgreSQL & 9 Service IDs trên Eureka | 13/13 containers `(healthy)`; đủ 8 DB; 10 instances `UP` trên Eureka | **PASS** |
| **DEP02** | Gọi `GET /actuator/health` tới toàn bộ 11 container Spring Boot | 11/11 trả `HTTP 200`, `status: "UP"` | **PASS** |
| **SP-INT01** | Tạo giải đấu, đội, 20 requests LB và tạo Match ID `1` qua `match-service` $\rightarrow$ `tournament-service` | LB chia đều 10/10; Match ID `1` trả `201 Created` (`X-Tournament-Provider-Instance: tournament-service:8091`) | **PASS** |
| **SP-INT02** | Tạo Match với `tournamentId = 999999` không tồn tại | Chặn tạo trận, trả `400 Bad Request` (`"Invalid tournament ID: 999999"`) | **PASS** |
| **DEP03A** | *(Đặc thù thể thao)* Dừng 1 instance `tournament-service` (`:8081`), giữ `:8091` | `match-service` tự failover sang `tournament-service:8091`, tạo Match ID `2` (`201 Created`) | **PASS** |
| **DEP03B** | Dừng cả 2 instance `tournament-service`, gửi `POST /api/v1/matches` | Trả `503 Service Unavailable`, log `No servers available for service: tournament-service`, không lưu Match sai (`1 == 1`) | **PASS** |
| **DEP04** | Khởi động lại 2 instance `tournament-service` và gọi lại `match-service` | Tự đăng ký lại Eureka `UP`, tạo Match ID `3` thành công (`201 Created`) | **PASS** |
| **DEP05** | Restart container `postgres-db` và truy vấn lại Tournament ID `1` & Match ID `1` | Dữ liệu trước và sau restart khớp 100% (`tournamentPreserved: true`, `matchPreserved: true`) | **PASS** |
| **DEP06** | Chạy `docker compose down` (không `-v`) rồi `docker compose up -d` | 11/11 Spring Boot containers đạt `UP` sau `91.9s`; dữ liệu Tournament & Match còn nguyên 100% | **PASS** |

---

## 10. Phân tích Sự cố và Phục hồi

Chi tiết phân tích log theo thời điểm xảy ra lỗi, dịch vụ bị ảnh hưởng, nguyên nhân kỹ thuật, HTTP response, tác động dữ liệu và cơ chế phục hồi được trình bày tại [`docs/operation/failure-analysis.md`](../operation/failure-analysis.md).

---

## 11. Đánh giá Kết quả & Minh chứng Thực tế

### 11.1. Minh chứng đã thu thập (Text / JSON / Logs thực tế)
- [`docs/evidence/01-docker-compose-status.txt`](../evidence/01-docker-compose-status.txt) — Trạng thái 13 containers `(healthy)` từ `docker compose ps`.
- [`docs/evidence/02-eureka-dashboard.json`](../evidence/02-eureka-dashboard.json) — Danh sách 9 Service IDs (10 instances) `UP` từ `/eureka/apps`.
- [`docs/evidence/03-match-tournament-success.json`](../evidence/03-match-tournament-success.json) — Kết quả tạo Match ID `1` (`201 Created`) và thống kê 20 requests Round-Robin (`10/10`).
- [`docs/evidence/04-provider-error.json`](../evidence/04-provider-error.json) — Xử lý lỗi `400 Bad Request` khi `tournamentId = 999999` không tồn tại.
- [`docs/evidence/05-actuator-health.json`](../evidence/05-actuator-health.json) — Kết quả `GET /actuator/health` trên cả 11 container Spring Boot.
- [`docs/evidence/06-provider-stop.txt`](../evidence/06-provider-stop.txt) — Bằng chứng Failover (`DEP03A`), lỗi `503` khi dừng toàn bộ Provider (`DEP03B`) và log `RoundRobinLoadBalancer`.
- [`docs/evidence/07-provider-restart.json`](../evidence/07-provider-restart.json) — Bằng chứng tự đăng ký lại và tạo Match ID `3` sau khi restart Provider (`DEP04`).
- [`docs/evidence/08-database-persistence.json`](../evidence/08-database-persistence.json) — Đối chiếu dữ liệu trước/sau khi restart `postgres-db` (`DEP05`).
- [`docs/evidence/09-service-logs.txt`](../evidence/09-service-logs.txt) — Log khởi động và vận hành thực tế của `match-service`, `tournament-service`, `service-registry`, `postgres-db`.

### 11.2. CHƯA CÓ MINH CHỨNG (Ảnh chụp màn hình GUI)
- Do toàn bộ quá trình kiểm thử được thực hiện qua CLI tự động không mở trình duyệt đồ họa, các ảnh chụp màn hình giao diện (`.png`) của **Eureka Dashboard trên trình duyệt (`http://localhost:8761`)**, **Postman GUI** và **Docker Desktop UI** hiện **CHƯA CÓ MINH CHỨNG** dưới dạng file ảnh chụp màn hình GUI. Khi trình diễn hoặc nộp bản PDF cuối cùng, sinh viên có thể chụp bổ sung từ hệ thống đang chạy theo hướng dẫn trong mục Demo.

---

## 12. Hạn chế và Hướng phát triển

1. **Giới hạn hiện tại (phù hợp phạm vi TH8):**
   - `Dockerfile` sử dụng JAR build từ host (`mvnw clean package`) trước khi `docker compose up -d --build` để tối ưu tốc độ build, chưa dùng multi-stage Maven bên trong Docker.
   - Chưa cấu hình HTTPS/TLS nội bộ hoặc Circuit Breaker (Resilience4j) cho Consumer (thuộc phạm vi nâng cao của TH9–TH10).
   - Chưa tích hợp Prometheus/Grafana giám sát tập trung (nhóm mở rộng).
2. **Hướng phát triển tiếp theo:**
   - Bổ sung Resilience4j Circuit Breaker & Rate Limiter tại `match-service` và `api-gateway` (TH10).
   - Tích hợp Prometheus thu thập `/actuator/prometheus` và Grafana Dashboard (mở rộng).
   - Bổ sung kịch bản backup/restore định kỳ (`pg_dump` / `pg_restore`) cho 8 database trên volume `postgres_data`.

---

## 13. Kết luận

Hệ thống **Quản lý Thi đấu Thể thao (Sports Management System)** đã hoàn thiện đầy đủ các yêu cầu của **Bài thực hành số 8**: đóng gói toàn bộ 10 module thành Docker image non-root, điều phối 13 containers qua `docker-compose.yml` trên mạng `sports-net`, bảo toàn dữ liệu 8 database qua volume `postgres_data`, tích hợp Spring Boot Actuator `/actuator/health`, quản lý biến môi trường an toàn qua `.env.example`, và kiểm chứng thành công toàn bộ 6 kịch bản `DEP01`–`DEP06` cùng kịch bản đặc thù đa instance của hệ thống thể thao.
