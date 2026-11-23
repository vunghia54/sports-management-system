# THIẾT KẾ KIẾN TRÚC TRIỂN KHAI VÀ VẬN HÀNH MICROSERVICES (THỰC HÀNH 8 & KIỂM TRA 2)

**Dự án:** Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – Microservices)  
**Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)  
**Sơ đồ kiến trúc triển khai:** [`deployment-architecture.png`](deployment-architecture.png)  

---

## 1. Tổng quan Kiến trúc Triển khai (Deployment Architecture Overview)

Ở Bài thực hành số 8, toàn bộ hệ thống **Sports Management System** đã phát triển qua các Bài thực hành 1–7 được chuyển sang mô hình triển khai container hóa hoàn chỉnh bằng **Docker** và điều phối bằng **Docker Compose** trên một mạng ảo nội bộ thống nhất (`sports-net` – Bridge Network).

![Sơ đồ Kiến trúc Triển khai Hệ thống Quản lý Thi đấu Thể thao](deployment-architecture.png)

### Các lớp thành phần trong kiến trúc triển khai:

1. **Tầng Client & Công cụ Kiểm thử (External Clients):**
   - **Web Browser (SPA Frontend):** Truy cập giao diện quản trị giải đấu qua `http://localhost:8080`.
   - **Postman / PowerShell / Python Automated Runner:** Gửi HTTP REST request kiểm thử qua `API Gateway (:8080)` hoặc kiểm tra trực tiếp từng container qua cổng host đã ánh xạ (`8761`, `8081`–`8088`, `8091`).

2. **Tầng Cổng giao tiếp & Khám phá dịch vụ (Gateway & Discovery Layer):**
   - **`api-gateway` (`sports-api-gateway`, Port `8080:8080`):** Điểm tiếp nhận yêu cầu tập trung (Single Entry Point), kiểm soát CORS (`CORS_ALLOWED_ORIGINS`), phục vụ tĩnh giao diện Web và định tuyến động tới các Business Services qua tên dịch vụ Eureka (`http://<service-id>/api/v1/**`) kết hợp **Spring Cloud LoadBalancer**.
   - **`service-registry` (`sports-service-registry`, Port `8761:8761`):** Máy chủ **Netflix Eureka Server** độc lập quản lý đăng ký (Registration), nhịp tim (Heartbeat `5s`), loại bỏ instance lỗi (Eviction `3s`/`10s`) và phân phối danh bạ cho toàn bộ Microservices trong mạng `sports-net`.

3. **Tầng Dịch vụ Nghiệp vụ (Business Microservices Layer – 8 Services / 9 Containers):**
   - Mỗi dịch vụ nghiệp vụ được đóng gói thành một Docker image độc lập chạy trên nền `eclipse-temurin:17-jre-alpine` với tài khoản non-root (`spring:spring`).
   - Đặc biệt, **`tournament-service`** được triển khai **2 container instances song song** (`sports-tournament-service-1` ở cổng `8081` và `sports-tournament-service-2` ở cổng `8091`) cùng đăng ký dưới một Service ID duy nhất là **`TOURNAMENT-SERVICE`** để đảm bảo cân bằng tải (Round-Robin Load Balancing) và chịu lỗi (Failover).

4. **Tầng Giao tiếp Bất đồng bộ (Asynchronous Messaging Layer):**
   - **`rabbitmq` (`sports-rabbitmq`, Port `5672:5672`, Management UI `15672:15672`):** Message Broker tiếp nhận sự kiện `MatchFinishedEvent` từ `match-service` (sau khi transaction DB commit thành công qua `@TransactionalEventListener(AFTER_COMMIT)`) tại Topic Exchange `sports.exchange` (routing key `match.finished`) và phân phối tới queue `sports.notification.queue` cho `notification-service`.

5. **Tầng Lưu trữ Bền vững (Database-per-Service & Docker Volume Layer):**
   - **`postgres-db` (`sports-postgres`, Port `5432:5432`):** Máy chủ PostgreSQL 15 Alpine quản lý **8 cơ sở dữ liệu logic tách biệt hoàn toàn** theo đúng nguyên tắc **Database-per-Service** (được khởi tạo tự động qua script `/docker-entrypoint-initdb.d/init-multiple-dbs.sql`).
   - **Named Docker Volume (`postgres_data`):** Gắn kết trực tiếp vào `/var/lib/postgresql/data`, đảm bảo dữ liệu của cả 8 database không bị mất khi dừng, khởi động lại hoặc tạo lại container.

6. **Tầng Giám sát Sức khỏe & Nhật ký (Observability – Actuator & Docker Logs):**
   - Tất cả 10 module Spring Boot đều tích hợp **`spring-boot-starter-actuator`**, mở endpoint `GET /actuator/health` và `GET /actuator/info` với `show-details: never` (bảo mật thông tin cấu hình nội bộ).
   - Docker Compose sử dụng chính `/actuator/health` làm `healthcheck` cho từng container ứng dụng kết hợp chính sách `restart: unless-stopped`.

---

## 2. Bảng Phân Tích Chi Tiết Các Microservices (Nhiệm vụ 2.1 & Yêu cầu 8.3 TH8)

Bảng dưới đây tổng hợp đầy đủ các thông số kiến trúc triển khai theo đúng mẫu yêu cầu của Bài thực hành số 8 và Bài kiểm tra số 2:

| Service (Compose / Module) | Service ID (Eureka) | Responsibility (Chức năng & Trách nhiệm) | Database sở hữu | Consumer (Dịch vụ gọi nó) | Provider (Dịch vụ nó gọi) | Cổng (Host:Container) | Số instance |
|---|---|---|---|---|---| :-: | :-: |
| **`service-registry`** | `SERVICE-REGISTRY` | Máy chủ Netflix Eureka Server quản lý đăng ký, heartbeat và danh bạ khám phá dịch vụ tập trung. | Không (In-memory Registry) | Toàn bộ 9 Microservices & API Gateway | Không | `8761:8761` | **1** |
| **`api-gateway`** | `API-GATEWAY` | Cổng giao tiếp duy nhất (Single Entry Point), kiểm soát CORS, phục vụ giao diện Web SPA và định tuyến động qua Eureka + LoadBalancer. | Không (Stateless) | Client / Browser / Postman | Toàn bộ 8 Business Services (`http://<service-id>`) | `8080:8080` | **1** |
| **`auth-service`** | `AUTH-SERVICE` | Đăng ký, đăng nhập, mã hóa mật khẩu BCrypt, cấp phát JWT HMAC-SHA256, quản lý người dùng & phân quyền 5 vai trò RBAC. | **`auth_db`** (Bảng `users`) | Client, `API-GATEWAY` | Không | `8083:8083` | **1** |
| **`tournament-service`** *(2 containers)* | `TOURNAMENT-SERVICE` | **Provider trọng tâm:** Quản lý Môn thể thao (`Sport`), Giải đấu (`Tournament`), Nội dung (`Competition`), Luật (`CompetitionRule`), Thể thức (`CompetitionFormat`) & Dashboard tổng hợp. | **`tournament_db`** (`sports`, `tournaments`, `competitions`, `competition_rules`, `competition_formats`) | **`MATCH-SERVICE`**, `RESULT-SERVICE`, `RANKING-SERVICE`, `API-GATEWAY` | `MATCH-SERVICE`, `RANKING-SERVICE` *(khi tổng hợp Dashboard / kiểm tra khóa sửa)* | `8081:8081`<br/>`8091:8091` | **2** |
| **`match-service`** | `MATCH-SERVICE` | **Consumer trọng tâm & Async Producer:** Quản lý Đăng ký thi đấu (`Registration`), Danh sách tham dự (`Participant`), Lập lịch & Điều hành trận đấu (`Match`); phát sự kiện `MatchFinishedEvent`. | **`match_db`** (`registrations`, `participants`, `matches`) | `API-GATEWAY`, `RESULT-SERVICE`, `RANKING-SERVICE`, `TEAM-SERVICE`, `ATHLETE-SERVICE`, `TOURNAMENT-SERVICE` | **`TOURNAMENT-SERVICE`**, `TEAM-SERVICE`, `ATHLETE-SERVICE`, `RESULT-SERVICE`, `RabbitMQ` | `8082:8082` | **1** |
| **`team-service`** | `TEAM-SERVICE` | Quản lý Đội tuyển (`Team`) và Thành viên đội (`TeamMember`), kiểm tra quyền sở hữu đội và ràng buộc xóa. | **`team_db`** (`teams`, `team_members`) | `API-GATEWAY`, `MATCH-SERVICE`, `ATHLETE-SERVICE` | `ATHLETE-SERVICE`, `MATCH-SERVICE` | `8085:8085` | **1** |
| **`athlete-service`** | `ATHLETE-SERVICE` | Quản lý Hồ sơ Vận động viên (`Athlete`), trạng thái sức khỏe, kiểm tra CCCD duy nhất và ẩn dữ liệu cá nhân nhạy cảm (PII Projection). | **`athlete_db`** (`athletes`) | `API-GATEWAY`, `TEAM-SERVICE`, `MATCH-SERVICE` | `TEAM-SERVICE`, `MATCH-SERVICE` *(kiểm tra ràng buộc trước khi xóa)* | `8086:8086` | **1** |
| **`result-service`** | `RESULT-SERVICE` | Ghi nhận kết quả nháp (Trọng tài), xác nhận kết quả chính thức (BTC), đồng bộ trạng thái trận `FINISHED` và kích hoạt tính lại BXH bền vững (`RankingSyncTask`). | **`result_db`** (`results`, `result_details`, `ranking_sync_tasks`) | `API-GATEWAY`, `MATCH-SERVICE`, `RANKING-SERVICE` | `MATCH-SERVICE`, `RANKING-SERVICE`, `TOURNAMENT-SERVICE` | `8087:8087` | **1** |
| **`ranking-service`** | `RANKING-SERVICE` | Tính toán và lưu trữ Bảng xếp hạng (`Ranking`, `RankingItem`) theo điểm số, hiệu số, số bàn thắng và tách bảng tự động cho `GROUP_STAGE`. | **`ranking_db`** (`rankings`, `ranking_items`) | `API-GATEWAY`, `RESULT-SERVICE`, `TOURNAMENT-SERVICE` | `TOURNAMENT-SERVICE`, `MATCH-SERVICE`, `RESULT-SERVICE` | `8088:8088` | **1** |
| **`notification-service`** | `NOTIFICATION-SERVICE` | **Async Consumer:** Lắng nghe queue `sports.notification.queue` từ RabbitMQ, chống trùng theo `matchId` và quản lý trạng thái đã đọc riêng cho từng người dùng. | **`notification_db`** (`notifications`, `notification_reads`) | `API-GATEWAY`, `RabbitMQ` (`MatchFinishedEvent`) | Không | `8084:8084` | **1** |

### Lý do triển khai 2 instances cho `tournament-service`:
- Trong nghiệp vụ quản lý thi đấu thể thao, `TOURNAMENT-SERVICE` là **Provider cốt lõi** phục vụ lượng lớn yêu cầu đọc thông tin giải đấu, nội dung, luật và thể thức từ cả người dùng cuối lẫn các dịch vụ nội bộ (`match-service` gọi mỗi khi đăng ký thi đấu, tạo trận đấu, tự động xếp lịch; `result-service` và `ranking-service` gọi khi xác nhận kết quả và tính bảng xếp hạng).
- Việc triển khai 2 instance (`sports-tournament-service-1` ở cổng `8081` và `sports-tournament-service-2` ở cổng `8091`) cùng kết nối vào `tournament_db` giúp hệ thống:
  1. Phân tải tự động theo thuật toán **Round-Robin** thông qua `Spring Cloud LoadBalancer`.
  2. Duy trì tính sẵn sàng cao (**High Availability / Failover**): Khi 1 instance gặp sự cố hoặc dừng để bảo trì, instance còn lại tiếp tục phục vụ 100% yêu cầu mà không làm gián đoạn quy trình tạo trận đấu tại `match-service`.

---

## 3. Cơ chế Service Discovery và Giao tiếp Consumer – Provider trong Docker Network

### 3.1. Phân giải tên dịch vụ trong Docker Network (`sports-net`)
Toàn bộ các container được đặt trong cùng một mạng cầu nối `sports-net` (`driver: bridge`). Các container **tuyệt đối không sử dụng `localhost`** để gọi nhau:

- **Kết nối tới Eureka Server:** Tất cả các Eureka Client sử dụng biến môi trường:
  ```text
  EUREKA_SERVER_URL=http://service-registry:8761/eureka/
  ```
- **Kết nối tới PostgreSQL:** Từng Business Service kết nối tới database riêng qua hostname `postgres-db`:
  ```text
  SPRING_DATASOURCE_URL=jdbc:postgresql://postgres-db:5432/<service>_db
  ```
- **Kết nối tới RabbitMQ:** `match-service` và `notification-service` kết nối qua hostname `rabbitmq:5672`.

### 3.2. Luồng giao tiếp trọng tâm: `Match Service (Consumer)` $\rightarrow$ `Eureka` $\rightarrow$ `Tournament Service (Provider)`

```mermaid
sequenceDiagram
    autonumber
    participant Client as Client / Postman
    participant GW as API Gateway (:8080)
    participant Match as Match Service (:8082)<br/>[Consumer]
    participant Eureka as Eureka Server (:8761)<br/>[Service Registry]
    participant Tour1 as Tournament Service 1 (:8081)<br/>[Provider Instance 1]
    participant Tour2 as Tournament Service 2 (:8091)<br/>[Provider Instance 2]
    participant TourDB as PostgreSQL (tournament_db)
    participant MatchDB as PostgreSQL (match_db)

    Tour1->>Eureka: Đăng ký TOURNAMENT-SERVICE (tournament-service:8081)
    Tour2->>Eureka: Đăng ký TOURNAMENT-SERVICE (tournament-service:8091)
    Match->>Eureka: Đăng ký MATCH-SERVICE & Fetch Registry (mỗi 3s)

    Client->>GW: POST /api/v1/matches (Bearer JWT, tournamentId=1)
    GW->>Match: Định tuyến lb://match-service/api/v1/matches
    Note over Match: TournamentClient dùng @LoadBalanced RestClient<br/>gọi http://tournament-service/api/v1/tournaments/1
    Match->>Tour1: GET /api/v1/tournaments/1 (Authorization: Bearer JWT)
    Tour1->>TourDB: SELECT * FROM tournaments WHERE id = 1
    TourDB-->>Tour1: Bản ghi Tournament #1
    Tour1-->>Match: 200 OK (Header: X-Instance-Id: tournament-service:8081)
    Match->>MatchDB: INSERT INTO matches (...)
    MatchDB-->>Match: Match Created
    Match-->>GW: 201 Created (Header: X-Tournament-Provider-Instance: tournament-service:8081)
    GW-->>Client: 201 Created
```

- **Không Hardcode IP/Port:** Trong `match-service`, cấu hình `services.tournament.url` được đặt là `http://tournament-service`. Bean `@LoadBalanced RestClient.Builder` tự động truy vấn danh sách instance đang `UP` của `TOURNAMENT-SERVICE` từ Eureka Registry và luân phiên chọn `sports-tournament-service-1:8081` hoặc `sports-tournament-service-2:8091`.
- **Kiểm soát lỗi chặt chẽ (Không sinh dữ liệu sai):**
  - Nếu `Tournament Service` trả về `404 Not Found` (giải đấu không tồn tại), `Match Service` lập tức hủy thao tác tạo trận và trả về `400 Bad Request` (`"Tournament does not exist with id: ..."`), không ghi bản ghi rác vào `match_db`.
  - Nếu cả 2 instance của `Tournament Service` đều ngừng hoạt động, `TournamentClient` bắt ngoại lệ kết nối và trả về `503 Service Unavailable` (`"Tournament Service (TOURNAMENT-SERVICE) is temporarily unavailable via Service Discovery"`), không tự ý đánh dấu thành công và không làm lộ stack trace nội bộ.

---

## 4. Thiết kế Cơ sở dữ liệu, Docker Volume và Biến môi trường

### 4.1. Kiến trúc Database-per-Service trên PostgreSQL
Container `postgres-db` (`postgres:15-alpine`) thực thi script `./docker/init-multiple-dbs.sql` ngay khi khởi tạo lần đầu để tạo 8 database độc lập:

1. `auth_db` – Sở hữu bởi `auth-service`
2. `tournament_db` – Sở hữu bởi `tournament-service` (dùng chung nhất quán giữa Instance 1 `:8081` và Instance 2 `:8091`)
3. `team_db` – Sở hữu bởi `team-service`
4. `athlete_db` – Sở hữu bởi `athlete-service`
5. `match_db` – Sở hữu bởi `match-service`
6. `result_db` – Sở hữu bởi `result-service`
7. `ranking_db` – Sở hữu bởi `ranking-service`
8. `notification_db` – Sở hữu bởi `notification-service`

Không có bất kỳ dịch vụ nào truy cập trực tiếp vào database của dịch vụ khác.

### 4.2. Bảo toàn dữ liệu với Named Volume (`postgres_data`)
- Toàn bộ thư mục dữ liệu vật lý `/var/lib/postgresql/data` của PostgreSQL được ánh xạ vào Docker named volume `postgres_data`.
- Khi thực hiện `docker compose restart postgres-db`, `docker compose stop`/`start`, hoặc `docker compose down` rồi `docker compose up -d` (không có cờ `-v`), dữ liệu trong cả 8 database vẫn được giữ nguyên 100%.

### 4.3. Quản lý Cấu hình và Bí mật qua Biến môi trường (`.env`)
- Các thông tin nhạy cảm và thông số môi trường (`JWT_SECRET`, `DB_USERNAME`, `DB_PASSWORD`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `CORS_ALLOWED_ORIGINS`, `APP_DEMO_SEED_USERS`) được tách hoàn toàn khỏi mã nguồn Java và Dockerfile.
- File `.env` chứa giá trị thực tế được liệt kê trong `.gitignore` để không bao giờ bị đưa lên Git; repository chỉ cung cấp file mẫu `.env.example`.

---

## 5. Thiết kế Giám sát Sức khỏe (Actuator Health Check) và Quản lý Thứ tự Khởi động

1. **Cấu hình Actuator an toàn trên cả 10 dịch vụ:**
   ```properties
   management.endpoints.web.exposure.include=health,info
   management.endpoint.health.show-details=never
   ```
   - Chỉ công khai 2 endpoint `/actuator/health` và `/actuator/info`.
   - Đặt `show-details=never` để trả về đúng `{"status":"UP"}` (hoặc `{"status":"DOWN"}`), tuyệt đối không làm lộ cấu hình DB, thông tin ổ đĩa hay biến môi trường.
2. **Kết hợp `depends_on` và `healthcheck` ở mức ứng dụng:**
   - `postgres-db` kiểm tra sẵn sàng bằng `pg_isready -U sports -d tournament_db`.
   - `rabbitmq` kiểm tra sẵn sàng bằng `rabbitmq-diagnostics -q ping`.
   - `service-registry` và tất cả các Microservices kiểm tra sẵn sàng bằng `wget -qO- http://localhost:<port>/actuator/health || exit 1`.
   - Các Business Services chỉ khởi động sau khi `postgres-db`, `service-registry` (và `rabbitmq` đối với `match-service`, `notification-service`) đã đạt trạng thái `service_healthy`.
