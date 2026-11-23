# BÁO CÁO KIỂM TRA HIỆN TRẠNG DỰ ÁN (INITIAL REPOSITORY AUDIT – THỰC HÀNH 8)

**Dự án:** Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – Microservices)  
**Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)  
**Thời điểm kiểm tra:** 23/11/2026  

---

## 1. Tổng quan hiện trạng Repository trước khi thực hiện TH8

Qua rà soát toàn bộ mã nguồn thực tế trong repository `sports-management-system-main`:

1. **Cấu trúc Maven Multi-Module (`pom.xml`):**
   - Dự án sử dụng **Spring Boot `4.1.1`**, **Spring Cloud `2025.1.4`**, mục tiêu biên dịch **Java `17`** (`<java.version>17</java.version>`), đi kèm Maven Wrapper (`mvnw`, `mvnw.cmd` với Apache Maven `3.9.16`).
   - Gồm **10 module độc lập**:
     1. `service-registry` (Port `8761` – Netflix Eureka Server)
     2. `api-gateway` (Port `8080` – Dynamic Routing + LoadBalancer + Static Web UI)
     3. `auth-service` (Port `8083` – JWT Authentication & RBAC 5 vai trò, CSDL `auth_db`)
     4. `tournament-service` (Port `8081` & `8091` – Multi-instance Provider quản lý Giải đấu/Môn/Nội dung/Luật/Thể thức, CSDL `tournament_db`)
     5. `team-service` (Port `8085` – Quản lý Đội tuyển & Thành viên, CSDL `team_db`)
     6. `athlete-service` (Port `8086` – Quản lý Hồ sơ VĐV & Bảo vệ PII, CSDL `athlete_db`)
     7. `match-service` (Port `8082` – Consumer trung tâm quản lý Đăng ký/Participant/Lịch thi đấu & Producer RabbitMQ, CSDL `match_db`)
     8. `result-service` (Port `8087` – Ghi nhận/Xác nhận kết quả & Đồng bộ trạng thái bền vững, CSDL `result_db`)
     9. `ranking-service` (Port `8088` – Tính toán Bảng xếp hạng tự động theo thể thức, CSDL `ranking_db`)
     10. `notification-service` (Port `8084` – Consumer RabbitMQ nhận sự kiện `MatchFinishedEvent` & Lưu thông báo theo người dùng, CSDL `notification_db`)

2. **Tình trạng kế thừa từ TH1 – TH7:**
   - Các chức năng RESTful API, Bean Validation, GlobalExceptionHandler, phân quyền 5 vai trò RBAC + Resource Ownership, JWT HMAC-SHA256 (`nimbus-jose-jwt`), giao tiếp Consumer/Provider qua `@LoadBalanced RestClient`, Eureka Service Discovery và RabbitMQ Event-Driven đã được xây dựng hoàn chỉnh ở TH1–TH7.
   - Đã có 99 unit/integration tests trong `src/test/java` của các module.

3. **Các khoảng trống cần hoàn thiện cho Bài thực hành số 8 (TH8) & Bài kiểm tra số 2 (KT2):**
   - **Spring Boot Actuator (`spring-boot-starter-actuator`):** Chưa được khai báo trong bất kỳ file `pom.xml` nào của 10 module; chưa có cấu hình `management.endpoints.web.exposure.include=health,info` và `management.endpoint.health.show-details=never` trong `application.properties`; chưa mở quyền truy cập công khai có kiểm soát cho `/actuator/health` và `/actuator/info` trong 8 lớp `SecurityConfig.java`.
   - **Dockerfile:** Đã có cho 10 module với `FROM eclipse-temurin:17-jre-alpine` và `COPY <service>/target/*.jar app.jar`, nhưng đang chạy bằng quyền `root` mặc định và cần chạy `mvnw clean package` trước khi build image trên máy mới.
   - **Docker Compose (`docker-compose.yml`):** Đã có khung 11 container ứng dụng + PostgreSQL + RabbitMQ + network `sports-net` + volume `postgres_data`, nhưng:
     - Còn thuộc tính `version: '3.8'` gây cảnh báo obsolete trên Docker Compose v2/v5.
     - Thiếu `healthcheck` cho `rabbitmq`, `service-registry`, `api-gateway` và các Business Services (mới chỉ có `healthcheck` ở `postgres-db`).
     - Thiếu `restart: unless-stopped` policy trên các container.
     - Thiếu truyền biến `APP_DEMO_SEED_USERS` cho `auth-service` khi chạy Docker Compose khiến tài khoản mẫu phục vụ kiểm thử/demo không tự nạp nếu người dùng không khai báo thêm.
   - **Tài liệu TH8 & KT2 theo cấu trúc yêu cầu:** Chưa có các thư mục và tài liệu bắt buộc của TH8 (`docs/deployment/`, `docs/operation/`, `docs/test/`, `docs/report/`, `docs/evidence/`).

---

## 2. Bảng Phân Loại Tình Trạng Chi Tiết (Nhiệm vụ 1.2)

| Hạng mục | File liên quan | Hiện trạng | Vấn đề | Hướng giải quyết |
|---|---|---|---|---|
| **1. Cấu trúc Maven Multi-Module** | `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties` | `DONE` | Cấu trúc 10 module rõ ràng, tương thích Java 17+ và Spring Boot 4.1.1. Tuy nhiên chưa có file JAR đóng gói sẵn trong `target/`. | Chạy `.\mvnw.cmd clean package` để kiểm chứng biên dịch, chạy 99 unit/integration tests và đóng gói đầy đủ 10 executable JAR. |
| **2. Spring Boot Actuator Dependency** | `*/pom.xml` (cả 10 module) | `MISSING` | Chưa có dependency `spring-boot-starter-actuator` trong bất kỳ module nào. | Bổ sung `spring-boot-starter-actuator` vào tất cả 10 file `pom.xml` (giữ nguyên phiên bản Spring Boot 4.1.1). |
| **3. Cấu hình Actuator Health Endpoint** | `*/src/main/resources/application.properties` (10 module) | `MISSING` | Chưa cấu hình `management.endpoints.web.exposure.include=health,info` và `management.endpoint.health.show-details=never`. | Bổ sung cấu hình Actuator chuẩn TH8 vào toàn bộ 10 file `application.properties`, đảm bảo chỉ mở `health,info` và ẩn chi tiết nhạy cảm (`show-details=never`). |
| **4. Phân quyền Security cho Actuator Health** | `*/config/SecurityConfig.java`, `*/security/SecurityConfig.java` (8 Business Services) | `MISSING` | Các service có Spring Security đang chặn `.anyRequest().authenticated()`, dẫn tới `GET /actuator/health` bị trả về `401 Unauthorized`. | Mở `.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()` trong cả 8 lớp `SecurityConfig.java`, giữ bảo mật cho mọi endpoint khác. |
| **5. Eureka Server (Service Registry)** | `service-registry/pom.xml`, `service-registry/src/main/resources/application.properties` | `PARTIAL` | Eureka Server đã cấu hình cổng `8761`, tắt self-preservation để hỗ trợ kiểm thử failover nhanh, nhưng `eureka.instance.hostname=localhost` đang cố định và chưa có Actuator. | Cho phép cấu hình `eureka.instance.hostname=${EUREKA_INSTANCE_HOSTNAME:localhost}` và tích hợp Actuator `/actuator/health`. |
| **6. Eureka Client & Service Discovery** | `match-service/.../TournamentClient.java`, `team-service/.../AthleteClient.java`, `result-service/.../MatchAndRankingClient.java`, `ranking-service/.../RankingProviderClient.java`, `api-gateway/.../GatewayRoutingController.java` | `DONE` | Consumer gọi Provider qua tên dịch vụ logic (`http://tournament-service`, `http://match-service`, v.v.) kết hợp `@LoadBalanced RestClient.Builder`, không hardcode IP/port của instance. | Giữ nguyên kiến trúc Service Discovery hiện có; bổ sung `spring-cloud-starter-loadbalancer` tường minh vào `tournament-service/pom.xml` và kiểm chứng trong môi trường Docker network. |
| **7. Multi-Instance & Load Balancing** | `tournament-service/src/main/resources/application.properties`, `docker-compose.yml` | `DONE` | `tournament-service` đã thiết kế chạy 2 instance (`8081` và `8091`) cùng Service ID `TOURNAMENT-SERVICE` và cùng kết nối `tournament_db`, có API `/api/v1/instance-info` và header `X-Instance-Id`. | Kiểm thử thực tế phân phối tải 20 requests và failover dừng 1 instance / dừng cả 2 instance trong Docker Compose. |
| **8. Dockerfile các dịch vụ** | `*/Dockerfile` (10 module) | `PARTIAL` | Đã có 10 Dockerfile dùng `eclipse-temurin:17-jre-alpine` và `COPY <service>/target/*.jar app.jar`, không chứa secret. Tuy nhiên container đang chạy dưới user `root` và yêu cầu phải build JAR trước. | Bổ sung user non-root (`spring:spring`) vào cả 10 Dockerfile để tăng cường bảo mật container; tài liệu hóa rõ quy trình 2 bước (`mvnw clean package` -> `docker compose up -d --build`). |
| **9. Docker Compose & Network** | `docker-compose.yml` | `PARTIAL` | Đã khai báo `postgres-db`, `rabbitmq`, `service-registry`, `api-gateway` và 9 container nghiệp vụ (gồm 2 instance `tournament-service`) trên mạng `sports-net`. Tuy nhiên thiếu `healthcheck` cho RabbitMQ & các ứng dụng, thiếu `restart` policy, còn thuộc tính `version: '3.8'`, và có 2 container cũ (`sports-postgres`, `sports-rabbitmq`) tạo thủ công từ trước đang dừng. | Chuẩn hóa `docker-compose.yml`: bỏ `version: '3.8'`, thêm `healthcheck` (dùng `/actuator/health` và `rabbitmq-diagnostics`), thêm `restart: unless-stopped`, truyền `APP_DEMO_SEED_USERS`, đổi tên 2 container standalone cũ sang `*-legacy` (không xóa volume) để tránh xung đột tên. |
| **10. Database-per-Service & Docker Volume** | `docker/init-multiple-dbs.sql`, `docker-compose.yml` | `DONE` | `init-multiple-dbs.sql` khởi tạo 8 database độc lập (`auth_db`, `tournament_db`, `team_db`, `athlete_db`, `match_db`, `result_db`, `ranking_db`, `notification_db`); volume `postgres_data` gắn vào `/var/lib/postgresql/data`. | Xác minh thực tế 8 database trong PostgreSQL container và kiểm thử bảo toàn dữ liệu qua `docker compose restart` / `docker compose down` + `up -d` (DEP05, DEP06). |
| **11. Quản lý Biến môi trường & Bảo mật Git** | `.env.example`, `.gitignore`, `*/application.properties` | `PARTIAL` | Đã tách `JWT_SECRET`, `DB_PASSWORD`, `CORS_ALLOWED_ORIGINS` ra khỏi code và ignore `.env` trong `.gitignore`. Tuy nhiên `.env.example` chưa liệt kê đầy đủ các biến tuỳ chọn (`DB_USERNAME`, `APP_DEMO_SEED_USERS`, `SPRING_RABBITMQ_*`). | Mở rộng `.env.example` đầy đủ các biến môi trường với giá trị mẫu an toàn; đồng bộ placeholder trong `match-service` và `notification-service`. |
| **12. Tài liệu Kiến trúc, Vận hành, Kiểm thử & Báo cáo TH8/KT2** | `docs/deployment/*`, `docs/operation/*`, `docs/test/*`, `docs/report/*`, `docs/evidence/*`, `README.md` | `MISSING` | Đã có tài liệu TH1–TH7 nhưng chưa có bộ tài liệu chuẩn của TH8 (`deployment-design.md`, `deployment-architecture.png`, `operation-guide.md`, `failure-analysis.md`, `deployment-test-cases.md`, `TH8_Report.md`, `KT2_Readiness.md`) và minh chứng chạy Docker thực tế. | Xây dựng đầy đủ sơ đồ PNG, bộ tài liệu thiết kế triển khai, hướng dẫn vận hành, kịch bản & kết quả kiểm thử DEP01–DEP06 thực tế, báo cáo TH8 và bảng đối chiếu sẵn sàng KT2. |
