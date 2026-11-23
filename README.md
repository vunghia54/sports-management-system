# Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – SOA / Microservices)

Hệ thống Quản lý Thi đấu Thể thao đa môn được xây dựng theo **kiến trúc Hướng dịch vụ (SOA / Microservices)** trên nền **Spring Boot 4.1.1 (Java 17+)**, áp dụng mô hình **Database-per-Service (8 CSDL PostgreSQL độc lập)**, giao tiếp đồng bộ qua **Spring Cloud LoadBalancer + Netflix Eureka**, giao tiếp bất đồng bộ hướng sự kiện qua **RabbitMQ**, xác thực **JWT HMAC-SHA256** kết hợp phân quyền **RBAC 5 vai trò + Resource Ownership**, giám sát sức khỏe với **Spring Boot Actuator**, và đóng gói triển khai toàn hệ thống bằng **Docker & Docker Compose**.

![Sơ đồ Kiến trúc Triển khai Hệ thống Quản lý Thi đấu Thể thao](docs/deployment/deployment-architecture.png)

---

## 1. Mô tả Nghiệp vụ & Luồng Xử lý Chính

Hệ thống số hóa toàn bộ vòng đời tổ chức giải đấu thể thao gồm nhiều nội dung và môn thi khác nhau (Bóng đá, Bóng rổ, Bóng chuyền, Cầu lông, Esports, v.v.):

```text
[1. Đăng ký] ──▶ [2. Duyệt hồ sơ] ──▶ [3. Xếp lịch] ──▶ [4. Kết quả] ──▶ [5. Xếp hạng] ──▶ [6. Thông báo]
(TEAM_MANAGER)     (ORGANIZER)         (ORGANIZER)     (REFEREE -> ORG)    (RANKING-SVC)    (RABBITMQ/NOTIF)
```

1. **Quản lý danh mục & thiết lập giải (`tournament-service` – Provider trọng tâm, chạy 2 instances `:8081` & `:8091`):**
   - Admin/Organizer khởi tạo môn thể thao (`Sport`), giải đấu (`Tournament`), nội dung thi đấu (`Competition`), quy định số lượng/hạn chót (`CompetitionRule`) và **thể thức thi đấu duy nhất** (`CompetitionFormat`: `KNOCKOUT`, `ROUND_ROBIN`, `GROUP_STAGE`, `HYBRID`).
   - Sau khi nội dung đã phát sinh trận đấu, việc sửa `format` / `rule` bị khóa (`409 Conflict`) để giữ tính nhất quán.
2. **Quản lý Vận động viên & Đội tuyển (`athlete-service`, `team-service`):**
   - `ROLE_TEAM_MANAGER` quản lý hồ sơ VĐV (CCCD duy nhất, trạng thái sức khỏe `QUALIFIED` / `INJURED` / `SUSPENDED`) và đội hình; PII nhạy cảm (`identityCardNumber`, `phone`, `email`, `dateOfBirth`, `ownerUsername`) được ẩn với người không có quyền.
   - Khi thêm thành viên vào đội, `team-service` gọi `athlete-service` qua Eureka Service Discovery để xác thực VĐV tồn tại, trạng thái `QUALIFIED` và quyền sở hữu (`ownerUsername` khớp).
3. **Đăng ký & Duyệt tham dự (`match-service` – Consumer trọng tâm):**
   - `TEAM_MANAGER` gửi đơn đăng ký (`POST /api/v1/registrations`). `match-service` gọi `tournament-service`, `team-service` và `athlete-service` qua Eureka để kiểm tra quyền sở hữu, hạn đăng ký, loại môn, trạng thái sức khỏe `QUALIFIED` của toàn đội và chống trùng VĐV giữa các đội trong cùng nội dung.
   - `ORGANIZER` sở hữu giải duyệt đơn (`PUT /api/v1/registrations/{id}/approve`) $\rightarrow$ tự động sinh `Participant`.
4. **Lập lịch thi đấu & Giao tiếp Consumer $\rightarrow$ Provider (`match-service` $\rightarrow$ `tournament-service`):**
   - Khi tạo trận đấu (`POST /api/v1/matches`) hoặc xếp lịch tự động (`POST /api/v1/matches/generate-schedule`), `match-service` gọi `http://tournament-service/api/v1/tournaments/{id}` và `/api/v1/competitions/{id}/format` thông qua **Eureka Service Discovery + Spring Cloud LoadBalancer** (phân phối Round-Robin giữa 2 instance `8081` và `8091`).
   - Nếu `tournamentId` không tồn tại (`404`), `match-service` chặn tạo trận và trả `400 Bad Request`. Nếu toàn bộ Provider không khả dụng, `match-service` trả `503 Service Unavailable` có kiểm soát, tuyệt đối không sinh dữ liệu sai.
5. **Điều hành, Kết quả & Bảng xếp hạng (`match-service`, `result-service`, `ranking-service`):**
   - Trọng tài được phân công (`refereeUsername`) chuyển trận từ `SCHEDULED`/`POSTPONED` sang `ONGOING` và ghi nhận nháp kết quả (`PENDING_CONFIRMATION`).
   - Ban tổ chức sở hữu giải hoặc Admin xác nhận kết quả (`PUT /api/v1/results/{id}/confirm`). Với thể thức `KNOCKOUT`, tỉ số hòa bắt buộc có điểm luân lưu phân định thắng thua.
   - Sau khi `CONFIRMED`, `result-service` sử dụng token nội bộ `ROLE_INTERNAL_RESULT_SYNC` chuyển trận sang `FINISHED` và kích hoạt `ranking-service` tính lại BXH (`ROUND_ROBIN` / `GROUP_STAGE`); mọi lỗi kết nối tạm thời đều được lưu tác vụ đồng bộ bền vững (`RankingSyncTask` & `ResultSyncRecoveryWorker`) để tự động phục hồi.
6. **Thông báo sự kiện (`match-service` $\rightarrow$ `RabbitMQ` $\rightarrow$ `notification-service`):**
   - Sau khi transaction xác nhận kết thúc trận hoàn tất (`@TransactionalEventListener(AFTER_COMMIT)`), `match-service` phát `MatchFinishedEvent` (gồm tỉ số chính thức và luân lưu) qua exchange `sports.exchange` (routing key `match.finished`) tới queue `sports.notification.queue`.
   - `notification-service` chống trùng theo `matchId` và lưu trạng thái đã đọc riêng cho từng người dùng (`notification_reads`).

---

## 2. Phân quyền 5 Vai trò (RBAC + Resource Ownership)

| Vai trò | Cách cấp quyền | Phạm vi nghiệp vụ chính |
|---|---|---|
| `ROLE_ADMIN` | Seed hệ thống / Admin gán | Toàn quyền CRUD, cấp/đổi 5 vai trò hợp lệ qua `PUT /api/v1/auth/users/{id}/role`, đặt lại mật khẩu user, sửa/xóa danh mục môn thể thao (`PUT`/`DELETE /api/v1/sports/{id}`), xóa kết quả/đội. |
| `ROLE_ORGANIZER` | Do Admin cấp | Tạo & quản lý giải đấu do mình sở hữu (`organizerUsername`), cấu hình nội dung/luật/thể thức, tạo môn thể thao mới (`POST`), duyệt đăng ký, xếp lịch, xác nhận/mở lại kết quả thuộc giải mình quản lý. |
| `ROLE_REFEREE` | Do Admin cấp | Bắt đầu trận đấu được phân công (`SCHEDULED`/`POSTPONED` $\rightarrow$ `ONGOING`), nhập/sửa nháp kết quả khi chưa xác nhận; không được đặt `FINISHED` trực tiếp hoặc tính BXH. |
| `ROLE_TEAM_MANAGER` | Đăng ký công khai / Admin cấp | Tạo và quản lý đội tuyển & VĐV của mình, thêm VĐV thuộc quyền sở hữu vào đội, gửi hoặc rút đơn đăng ký tham dự giải đấu. |
| `ROLE_VIEWER` | Mặc định khi đăng ký công khai | Tra cứu công khai giải đấu, lịch thi đấu, kết quả, bảng xếp hạng; xem & đánh dấu đã đọc thông báo cá nhân. |

---

## 3. Kiến trúc 10 Microservices & Database-per-Service

| STT | Module Maven | Container Name (Docker) | Service ID (Eureka) | Cổng (Host:Container) | CSDL PostgreSQL | Số Instance | Chức năng chính |
| :-: |---|---|---| :-: |---| :-: |---|
| 1 | `service-registry` | `sports-service-registry` | `SERVICE-REGISTRY` | `8761:8761` | — (In-memory) | 1 | Máy chủ Netflix Eureka Server đăng ký & khám phá dịch vụ |
| 2 | `api-gateway` | `sports-api-gateway` | `API-GATEWAY` | `8080:8080` | — (Stateless) | 1 | Định tuyến động API qua `lb://`, giới hạn CORS & phục vụ giao diện Web |
| 3 | `auth-service` | `sports-auth-service` | `AUTH-SERVICE` | `8083:8083` | `auth_db` | 1 | Đăng ký, đăng nhập, đổi mật khẩu, quản trị người dùng, phát JWT |
| 4 | `tournament-service` | `sports-tournament-service-1`<br/>`sports-tournament-service-2` | `TOURNAMENT-SERVICE` | `8081:8081`<br/>`8091:8091` | `tournament_db` | **2** | Giải đấu, Môn thể thao, Nội dung, Luật & Thể thức (Load Balancing & Failover) |
| 5 | `team-service` | `sports-team-service` | `TEAM-SERVICE` | `8085:8085` | `team_db` | 1 | Đội tuyển và thành viên đội (xác thực qua `athlete-service`, `match-service`) |
| 6 | `athlete-service` | `sports-athlete-service` | `ATHLETE-SERVICE` | `8086:8086` | `athlete_db` | 1 | Hồ sơ VĐV, bảo vệ PII/CCCD, kiểm tra ràng buộc xóa |
| 7 | `match-service` | `sports-match-service` | `MATCH-SERVICE` | `8082:8082` | `match_db` | 1 | Đăng ký thi đấu, `Participant`, xếp lịch, gọi `tournament-service` & phát sự kiện RabbitMQ |
| 8 | `result-service` | `sports-result-service` | `RESULT-SERVICE` | `8087:8087` | `result_db` | 1 | Ghi nhận, xác nhận kết quả & hàng đợi đồng bộ `RankingSyncTask` bền vững |
| 9 | `ranking-service` | `sports-ranking-service` | `RANKING-SERVICE` | `8088:8088` | `ranking_db` | 1 | Tính điểm, hiệu số, thứ hạng BXH từ kết quả `CONFIRMED` |
| 10 | `notification-service` | `sports-notification-service` | `NOTIFICATION-SERVICE` | `8084:8084` | `notification_db` | 1 | Nhận sự kiện RabbitMQ và quản lý thông báo + trạng thái đã đọc theo user |
| — | Hạ tầng CSDL | `sports-postgres` | DNS: `postgres-db` | `5432:5432` | 8 DBs (`postgres_data`) | 1 | PostgreSQL 15 Alpine khởi tạo 8 DB qua `docker/init-multiple-dbs.sql` |
| — | Hạ tầng Broker | `sports-rabbitmq` | DNS: `rabbitmq` | `5672:5672`, `15672:15672` | — | 1 | RabbitMQ 3 Management Alpine (`sports.exchange` $\rightarrow$ `sports.notification.queue`) |

---

## 4. Hướng dẫn Triển khai Từ Đầu Trên Máy Mới (Step-by-Step Deployment Guide)

> **Lưu ý quan trọng:** Repository **không** lưu trữ sẵn các file `.jar` đã biên dịch hoặc file `.env` chứa khóa bí mật trên Git. Khi tải mã nguồn về một máy mới, vui lòng thực hiện tuần tự từ **Bước 1 đến Bước 5** dưới đây.

### Yêu cầu cài đặt trước:
- **Java JDK 17+** (`java -version`)
- **Docker Desktop / Docker Engine** kèm **Docker Compose v2+** (`docker --version`, `docker compose version`)
- *(Tùy chọn)* **Python 3.8+** nếu muốn chạy script nạp dữ liệu mẫu tự động (`python --version`)

### Bước 1: Sao chép và cấu hình file biến môi trường `.env`

Tại thư mục gốc của dự án, sao chép file mẫu [`.env.example`](.env.example) thành `.env`:

```powershell
# Trên Windows PowerShell:
Copy-Item .env.example .env

# Hoặc trên Linux / macOS:
cp .env.example .env
```

Mở file `.env` và đặt giá trị thực tế cho `JWT_SECRET` (bắt buộc tối thiểu **32 ký tự**) và `DB_PASSWORD`:

```dotenv
JWT_SECRET=<replace-with-random-secret-key-at-least-32-characters-long>
DB_USERNAME=sports
DB_PASSWORD=<replace-with-local-postgres-password>
RABBITMQ_USERNAME=guest
RABBITMQ_PASSWORD=<replace-with-rabbitmq-password>
CORS_ALLOWED_ORIGINS=http://localhost:8080
APP_DEMO_SEED_USERS=true
APP_DEMO_ENABLED=false
```

### Bước 2: Biên dịch và đóng gói toàn bộ 10 Microservices ra file JAR bằng Maven Wrapper

Do các `Dockerfile` của từng dịch vụ sử dụng lệnh `COPY --chown=spring:spring <service>/target/*.jar app.jar`, bạn **bắt buộc** đóng gói JAR trước khi build Docker Image:

```powershell
# Trên Windows PowerShell (đóng gói nhanh toàn bộ 10 module):
.\mvnw.cmd clean package -DskipTests

# Hoặc chạy kèm toàn bộ 99 Unit/Integration Tests:
.\mvnw.cmd clean test package

# Trên Linux / macOS:
./mvnw clean package -DskipTests
```

### Bước 3: Build Docker Image và Khởi động Toàn bộ Hệ thống bằng Docker Compose

```powershell
docker compose up -d --build
```

 Kiểm tra trạng thái 13 containers (PostgreSQL, RabbitMQ, Eureka Server, API Gateway và 9 container dịch vụ nghiệp vụ):

```powershell
docker compose ps
```

### Bước 4: Kiểm tra Sức khỏe Hệ thống (Actuator Health Check & Eureka Registry)

1. **Kiểm tra Eureka Dashboard:** Mở trình duyệt tại `http://localhost:8761` (hoặc gọi `GET http://localhost:8761/eureka/apps`) để xác nhận toàn bộ các dịch vụ đã đăng ký trạng thái `UP` (trong đó `TOURNAMENT-SERVICE` có 2 instances `8081` và `8091`).
2. **Kiểm tra Spring Boot Actuator Health Endpoint (`/actuator/health`) trên từng dịch vụ:**
   ```powershell
   8761,8080,8081,8091,8082,8083,8084,8085,8086,8087,8088 | ForEach-Object {
       $r = Invoke-WebRequest -Uri "http://localhost:$_/actuator/health" -UseBasicParsing
       "Port $_ -> HTTP $($r.StatusCode) : $($r.Content)"
   }
   ```
   Tất cả các cổng đều trả về `HTTP 200 : {"status":"UP"}`.

### Bước 5: (Tùy chọn) Nạp Bộ Dữ liệu Mẫu và Truy cập Giao diện Web

```powershell
python seed_all_soa_data.py
# Hoặc trên Windows:
.\khoi_dong_du_lieu.bat
```

- **Giao diện Web Quản trị (API Gateway):** `http://localhost:8080`
- **Eureka Server Dashboard:** `http://localhost:8761`
- **API Gateway Discovery Routes:** `http://localhost:8080/api/v1/gateway/routes`
- **RabbitMQ Management UI:** `http://localhost:15672` (`guest` / `guest`)

### Tài khoản Demo (tự động khởi tạo khi `APP_DEMO_SEED_USERS=true`)

| Username | Mật khẩu | Vai trò | Ghi chú |
|---|---|---|---|
| `admin` | `admin123` | `ROLE_ADMIN` | Quản trị hệ thống |
| `organizer1` | `organizer123` | `ROLE_ORGANIZER` | Ban tổ chức giải đấu 1 |
| `organizer2` | `organizer123` | `ROLE_ORGANIZER` | Ban tổ chức giải đấu 2 |
| `referee1` | `referee123` | `ROLE_REFEREE` | Trọng tài quốc gia |
| `manager1` | `manager123` | `ROLE_TEAM_MANAGER` | Lãnh đội / HLV trưởng |
| `user1` | `user123` | `ROLE_VIEWER` | Khán giả / người xem |

---

## 5. Các Lệnh Vận hành, Xem Log, Kiểm thử Sự cố và Bảo toàn Dữ liệu (TH8)

```powershell
# 1. Xem log thời gian thực của Consumer (match-service) và Provider (tournament-service)
docker compose logs -f match-service tournament-service tournament-service-2

# 2. Kiểm tra cân bằng tải Round-Robin từ Match Service sang 2 instance Tournament Service
1..6 | ForEach-Object { (Invoke-RestMethod http://localhost:8082/api/v1/matches/discovery/tournament-instance).providerInstance }

# 3. Kiểm thử dừng 1 instance Provider (Failover sang instance còn lại)
docker compose stop tournament-service
Invoke-RestMethod http://localhost:8082/api/v1/matches/discovery/tournament-instance

# 4. Kiểm thử dừng toàn bộ Provider (Match Service trả về HTTP 503 có kiểm soát)
docker compose stop tournament-service tournament-service-2

# 5. Khởi động lại Provider và kiểm tra tự động đăng ký lại vào Eureka
docker compose start tournament-service tournament-service-2

# 6. Khởi động lại Database và kiểm tra bảo toàn dữ liệu trên Volume postgres_data
docker compose restart postgres-db

# 7. Tắt toàn bộ hệ thống mà KHÔNG xóa dữ liệu trong Docker Volume (KHÔNG dùng cờ -v)
docker compose down
```

---

## 6. Danh mục Tài liệu Thiết kế, Vận hành, Kiểm thử & Báo cáo (TH1 – TH8 & KT2)

### Tài liệu Triển khai & Vận hành (Bài thực hành số 8 & Bài kiểm tra số 2):
- **Kiểm tra hiện trạng ban đầu (Audit):** [`docs/deployment/initial-audit.md`](docs/deployment/initial-audit.md)
- **Thiết kế kiến trúc triển khai:** [`docs/deployment/deployment-design.md`](docs/deployment/deployment-design.md)
- **Sơ đồ kiến trúc triển khai (PNG):** [`docs/deployment/deployment-architecture.png`](docs/deployment/deployment-architecture.png)
- **Hướng dẫn cài đặt & vận hành hệ thống:** [`docs/operation/operation-guide.md`](docs/operation/operation-guide.md)
- **Phân tích sự cố, log & khả năng phục hồi:** [`docs/operation/failure-analysis.md`](docs/operation/failure-analysis.md)
- **Kịch bản & kết quả kiểm thử triển khai (DEP01–DEP06):** [`docs/test/deployment-test-cases.md`](docs/test/deployment-test-cases.md) & [`docs/test/test-results/`](docs/test/test-results/)
- **Báo cáo tổng hợp Bài thực hành số 8:** [`docs/report/TH8_Report.md`](docs/report/TH8_Report.md)
- **Hồ sơ sẵn sàng Bài kiểm tra số 2:** [`docs/report/KT2_Readiness.md`](docs/report/KT2_Readiness.md)
- **Thư mục bằng chứng thực thi (Evidence):** [`docs/evidence/`](docs/evidence/)

### Tài liệu Kế thừa từ TH1 – TH7:
- **Báo cáo tổng hợp TH1–TH7:** [`BAO_CAO_THUC_HANH_1_DEN_7.md`](BAO_CAO_THUC_HANH_1_DEN_7.md) & [`KET_QUA_SUA_LOI.md`](KET_QUA_SUA_LOI.md)
- **Thiết kế Microservices & Eureka Registry (TH7):** [`docs/architecture/microservices-design.md`](docs/architecture/microservices-design.md), [`docs/service-registry/registry-design.md`](docs/service-registry/registry-design.md), [`docs/service-registry/service-list.md`](docs/service-registry/service-list.md)
- **Hợp đồng & Kiểm thử Tích hợp (TH6):** [`integration/api-contract.md`](integration/api-contract.md), [`integration/integration-design.md`](integration/integration-design.md), [`integration/test-results.md`](integration/test-results.md)
- **Thiết kế Bảo mật 5 Vai trò (TH5):** [`security-design/api-security-design.md`](security-design/api-security-design.md), [`security-design/role-permission-matrix.md`](security-design/role-permission-matrix.md)
