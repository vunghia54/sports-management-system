# HỒ SƠ ĐỐI CHIẾU MỨC ĐỘ SẴN SÀNG BÀI KIỂM TRA SỐ 2 (KT2 READINESS)

**Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)  
**Đề tài:** Hệ thống Quản lý Thi đấu Thể thao theo Kiến trúc Hướng dịch vụ (**Sports Management System**)  
**Tài liệu đối chiếu:** `Kiem tra 2.pdf` (Câu 2 – Thực nghiệm trên đề tài bài tập lớn: Mục `2.1` đến `2.5`)  

---

## 1. Bảng Đối Chiếu Chi Tiết Theo Từng Tiêu Chí 2.1 – 2.5

### Tiêu chí 2.1 — Phân tích và thiết kế kiến trúc tích hợp, triển khai (1,0 điểm)

| Yêu cầu trong `Kiem tra 2.pdf` | Trạng thái | Đường dẫn mã nguồn / Tài liệu | Bằng chứng thực tế | Phần còn thiếu / Lưu ý |
|---|---|---|---|---|
| Xác định các Microservices hiện có, Consumer/Provider, trách nhiệm & CSDL tương ứng | **ĐẠT** | [`docs/deployment/deployment-design.md`](../deployment/deployment-design.md)<br/>[`docs/architecture/microservices-design.md`](../architecture/microservices-design.md) | Bảng 10 dịch vụ nêu rõ Service ID, trách nhiệm, 8 DB PostgreSQL độc lập, Consumer/Provider, cổng và số instance | Đầy đủ |
| Chỉ ra quy trình nghiệp vụ giao tiếp giữa nhiều dịch vụ | **ĐẠT** | [`integration/integration-design.md`](../../integration/integration-design.md)<br/>[`docs/deployment/deployment-design.md`](../deployment/deployment-design.md) | Quy trình trọng tâm `Match Service (Consumer)` $\rightarrow$ `Tournament Service (Provider)` khi tạo trận đấu và luồng E2E 8 service | Đầy đủ |
| Sơ đồ kiến trúc tích hợp và triển khai (PNG) | **ĐẠT** | [`docs/deployment/deployment-architecture.png`](../deployment/deployment-architecture.png)<br/>[`docs/architecture/architecture-after.png`](../architecture/architecture-after.png) | Ảnh PNG thực tế thể hiện Client, Gateway, Eureka, 9 container nghiệp vụ (2 Tournament instances), 8 DB + Volume, RabbitMQ, Actuator | Đầy đủ |

### Tiêu chí 2.2 — Triển khai tích hợp và tiêu thụ dịch vụ (2,0 điểm)

| Yêu cầu trong `Kiem tra 2.pdf` | Trạng thái | Đường dẫn mã nguồn / Tài liệu | Bằng chứng thực tế | Phần còn thiếu / Lưu ý |
|---|---|---|---|---|
| Consumer gọi Provider qua API, kiểm tra đầu vào & kết quả trả về | **ĐẠT** | [`match-service/.../TournamentClient.java`](../../match-service/src/main/java/com/sports/management/match/client/TournamentClient.java)<br/>[`match-service/.../MatchController.java`](../../match-service/src/main/java/com/sports/management/match/controller/MatchController.java)<br/>[`match-service/.../MatchService.java`](../../match-service/src/main/java/com/sports/management/match/service/MatchService.java) | [`docs/evidence/03-match-tournament-success.json`](../evidence/03-match-tournament-success.json) (`POST /api/v1/matches` $\rightarrow$ `201 Created`) | Đầy đủ |
| Xử lý tối thiểu 2 tình huống lỗi (`404` không tìm thấy và Provider không khả dụng `503`), không truy cập trực tiếp DB Provider | **ĐẠT** | [`TournamentClient.java`](../../match-service/src/main/java/com/sports/management/match/client/TournamentClient.java#L112-L146)<br/>[`MatchController.java`](../../match-service/src/main/java/com/sports/management/match/controller/MatchController.java#L559-L579) | [`04-provider-error.json`](../evidence/04-provider-error.json) (`HTTP 400: Invalid tournament ID: 999999`)<br/>[`06-provider-stop.txt`](../evidence/06-provider-stop.txt) (`HTTP 503` khi Provider dừng) | Đầy đủ; hoàn toàn tách biệt `match_db` và `tournament_db` |
| API contract & minh chứng kiểm thử | **ĐẠT** | [`integration/api-contract.md`](../../integration/api-contract.md)<br/>[`Sports_Management_System_SOA.postman_collection.json`](../../Sports_Management_System_SOA.postman_collection.json) | [`integration/test-results.md`](../../integration/test-results.md) & [`docs/test/deployment-test-cases.md`](../test/deployment-test-cases.md) | Đầy đủ |

### Tiêu chí 2.3 — Triển khai Microservices và Service Registry (1,5 điểm)

| Yêu cầu trong `Kiem tra 2.pdf` | Trạng thái | Đường dẫn mã nguồn / Tài liệu | Bằng chứng thực tế | Phần còn thiếu / Lưu ý |
|---|---|---|---|---|
| Triển khai Eureka Server và đăng ký toàn bộ các dịch vụ nghiệp vụ | **ĐẠT** | [`service-registry/`](../../service-registry/)<br/>[`docs/service-registry/registry-design.md`](../service-registry/registry-design.md) | [`docs/evidence/02-eureka-dashboard.json`](../evidence/02-eureka-dashboard.json) (9 Service IDs, 10 instances `UP`) | Chưa có ảnh chụp PNG giao diện web `:8761` (đã có JSON `/eureka/apps` thực tế; cần chụp khi quay video demo) |
| Consumer gọi Provider bằng Service ID (`http://tournament-service`), không hardcode IP/port | **ĐẠT** | [`match-service/src/main/resources/application.properties`](../../match-service/src/main/resources/application.properties)<br/>[`match-service/.../RestClientConfig.java`](../../match-service/src/main/java/com/sports/management/match/config/RestClientConfig.java) | [`03-match-tournament-success.json`](../evidence/03-match-tournament-success.json) (20 requests chia 10 `:8081` / 10 `:8091`) | Đầy đủ |
| Kiểm thử dừng 1 instance / dừng toàn bộ Provider và khởi động lại | **ĐẠT** | [`test_th8_deployment.ps1`](../../test_th8_deployment.ps1) | [`06-provider-stop.txt`](../evidence/06-provider-stop.txt) & [`07-provider-restart.json`](../evidence/07-provider-restart.json) | Đầy đủ |

### Tiêu chí 2.4 — Container hóa và triển khai toàn hệ thống (2,0 điểm)

| Yêu cầu trong `Kiem tra 2.pdf` | Trạng thái | Đường dẫn mã nguồn / Tài liệu | Bằng chứng thực tế | Phần còn thiếu / Lưu ý |
|---|---|---|---|---|
| Dockerfile cho tất cả dịch vụ & Service Registry, build image thành công | **ĐẠT** | `*/Dockerfile` (10 file, non-root user `spring:spring`) | Build thành công toàn bộ 11 application containers trong `docker compose up -d --build` | Lưu ý cần chạy `.\mvnw.cmd clean package -DskipTests` trước khi build Docker trên máy mới |
| `docker-compose.yml`, network `sports-net`, DB qua biến môi trường, `.env.example`, Volume `postgres_data` | **ĐẠT** | [`docker-compose.yml`](../../docker-compose.yml)<br/>[`.env.example`](../../.env.example)<br/>[`.gitignore`](../../.gitignore)<br/>[`docker/init-multiple-dbs.sql`](../../docker/init-multiple-dbs.sql) | [`01-docker-compose-status.txt`](../evidence/01-docker-compose-status.txt) (13/13 containers `healthy`)<br/>[`DEP01-postgres-databases.txt`](../test/test-results/DEP01-postgres-databases.txt) (8 DBs) | Đầy đủ; `.env` không commit lên Git |

### Tiêu chí 2.5 — Vận hành, giám sát và kiểm thử sự cố (1,5 điểm)

| Yêu cầu trong `Kiem tra 2.pdf` | Trạng thái | Đường dẫn mã nguồn / Tài liệu | Bằng chứng thực tế | Phần còn thiếu / Lưu ý |
|---|---|---|---|---|
| Cấu hình Spring Boot Actuator `/actuator/health` trên các dịch vụ | **ĐẠT** | `*/pom.xml`, `*/application.properties`, `*/SecurityConfig.java` | [`05-actuator-health.json`](../evidence/05-actuator-health.json) (11/11 endpoints trả `HTTP 200`, `status: "UP"`) | Đầy đủ |
| Theo dõi & đọc log của ít nhất 2 dịch vụ (`match-service`, `tournament-service`) | **ĐẠT** | [`docs/evidence/09-service-logs.txt`](../evidence/09-service-logs.txt) | Log thực tế trích xuất từ `docker compose logs` của `match-service`, `tournament-service` (x2), `service-registry`, `postgres-db` | Đầy đủ |
| Kiểm thử dừng/khởi động lại dịch vụ, bảo toàn dữ liệu sau restart DB & toàn hệ thống | **ĐẠT** | [`docs/test/deployment-test-cases.md`](../test/deployment-test-cases.md) | [`08-database-persistence.json`](../evidence/08-database-persistence.json) (`DEP05`) & [`DEP06-full-system-restart.json`](../test/test-results/DEP06-full-system-restart.json) (`DEP06`) | Đầy đủ |
| Phân tích sự cố: nguyên nhân, ảnh hưởng, cách xử lý | **ĐẠT** | [`docs/operation/failure-analysis.md`](../operation/failure-analysis.md) | Phân tích chi tiết 4 tình huống sự cố thực tế và log `RoundRobinLoadBalancer` | Đầy đủ |

---

## 2. Những Hạng Mục Cần Sinh Viên Chuẩn Bị Thêm Khi Nộp Bài Kiểm Tra Số 2

1. **Trả lời Câu 1 – Lý thuyết (2,0 điểm):** Sinh viên tự viết phần trả lời lý thuyết (1.1–1.4) vào báo cáo nộp KT2 dựa trên các khái niệm đã đối chiếu với hệ thống Sports Management System (Consumer `match-service` / Provider `tournament-service`, Eureka vs API Gateway, Docker Image vs Container, `container status` vs `application health` vs `business availability`).
2. **Ảnh chụp màn hình (GUI Screenshots) & Quay Video Demo cá nhân (40% điểm KT2):**
   - Chụp ảnh màn hình trực tiếp khi hệ thống đang chạy: `http://localhost:8761` (Eureka Dashboard), `docker compose ps`, kết quả Postman/Web UI tại `http://localhost:8080`, `/actuator/health` và cửa sổ log `docker compose logs`.
   - Xuất bản báo cáo nộp KT2 sang `report.pdf` (kết hợp từ [`TH8_Report.md`](TH8_Report.md) và [`BAO_CAO_THUC_HANH_1_DEN_7.md`](../../BAO_CAO_THUC_HANH_1_DEN_7.md)) theo đúng cấu trúc 7 phần mục 3.1 của `Kiem tra 2.pdf`.
3. **Kịch bản Demo 8 bước (theo mục 3.3 của `Kiem tra 2.pdf`):** Sử dụng trực tiếp các lệnh trong [`docs/operation/operation-guide.md`](../operation/operation-guide.md) hoặc chạy [`test_th8_deployment.ps1`](../../test_th8_deployment.ps1) để trình diễn trong 10–15 phút.
