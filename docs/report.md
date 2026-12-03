# BÁO CÁO TỔNG KẾT BÀI TẬP LỚN (BẢN CUỐI) — PHÁT TRIỂN PHẦN MỀM HƯỚNG DỊCH VỤ

- **Học phần:** Phát triển phần mềm hướng dịch vụ (2026) — Chuẩn đầu ra: CĐR L2
- **Đề tài Bài tập lớn:** Xây dựng và phát triển hệ thống quản lý thi đấu thể thao theo kiến trúc hướng dịch vụ (**VN Sports SOA**)
- **Phạm vi:** Tổng hợp kết quả **Bài thực hành 1 → 10**, trình bày theo **đúng cấu trúc báo cáo của Bài kiểm tra số 2** (Câu 1 lý thuyết + 7 phần thực nghiệm, mục III.3.1 của đề)
- **Nhóm thực hiện:** Nhóm 12
- **Thành viên thực hiện:** Vũ Trung Nghĩa — MSSV: `2024603532`
- **Ngày chốt bản cuối:** 29/11/2026

> **Cách đọc báo cáo:** Mỗi mục ghi rõ **phần đã có từ bài thực hành nào** và **phần được bổ sung/hoàn thiện ở bản cuối**. Mọi ảnh minh chứng đều có chú thích, giải thích nội dung và kết quả. Video demo cá nhân đã được quay theo 8 nội dung ở mục III.3.3 của đề (đối chiếu tại Phụ lục B).

---

## BẢNG ĐỐI CHIẾU NGUỒN GỐC CÁC PHẦN (TH1 → TH10 → BẢN CUỐI)

| Bài | Nội dung chính của bài thực hành | Kết quả đưa vào hệ thống | Xuất hiện ở mục |
|---|---|---|---|
| **TH1** | RESTful Service bằng Spring Boot, CRUD, HTTP status, Postman | Cấu trúc `Controller → Service → Repository` cho 8 service nghiệp vụ; endpoint `/hello`, `/instance-info`; CRUD đầy đủ; tìm kiếm, thống kê, phân trang | B.1, B.2.2, Phụ lục A |
| **TH2** | Giao tiếp REST đồng bộ, message bất đồng bộ, đa framework | `RestClient` gọi liên dịch vụ; RabbitMQ `sports.exchange` → `notification-service`; Consumer thứ hai viết bằng **Node.js/Express** + bảng so sánh framework | B.3, Phụ lục A |
| **TH3** | REST nâng cao: PATCH, validation, lỗi thống nhất, search/filter/sort/pagination, OpenAPI, versioning | `PATCH`, Bean Validation, `ErrorResponse` thống nhất 8 service (`timestamp,status,error,message,path,errors`), Swagger `/v3/api-docs`, quy ước `/api/v1` + thiết kế v2 | B.3.2, Phụ lục A |
| **TH4** | JPA/PostgreSQL, Database-per-Service, transaction, REST thay truy cập chéo DB | 8 CSDL riêng, 8 tài khoản `<service>_user`; rollback + publish `AFTER_COMMIT`; hồ sơ `data-and-service-design.md` | B.2.2, B.5 |
| **TH5** | Bảo mật: BCrypt, JWT, RBAC, ownership, 401/403, bảo vệ API nội bộ | 5 vai trò RBAC; JWT HS256 TTL 3600s; kiểm tra quyền sở hữu; scope nội bộ `ROLE_INTERNAL_RESULT_SYNC` | B.3, Phụ lục A |
| **TH6** | Tích hợp & tiêu thụ dịch vụ: Consumer gọi Provider, API contract, xử lý lỗi | Quy trình *đăng ký → duyệt → xếp lịch → ghi/xác nhận kết quả → BXH → thông báo*; contract; xử lý 404/không khả dụng/timeout | **B.2, B.3** |
| **TH7** | Microservices & Eureka Service Registry | Eureka `:8761`; 9 ứng dụng/10 instance; `@LoadBalanced` gọi bằng Service ID; `tournament-service` ×2 chia tải 10/10 | **B.4** |
| **TH8** | Docker, Docker Compose, cấu hình, health check, log, phục hồi | 10 Dockerfile multi-stage; Compose 13 container + `db-init`; mạng `sports-net`; volume; DEP01–DEP06, SPORT01–SPORT04 | **B.5, B.6** |
| **TH9–10** | Kiểm thử, giám sát dịch vụ, quản lý giao tiếp | Resilience4j Circuit Breaker + fallback; timeout `504` không retry; `Idempotency-Key`; tách Liveness/Readiness; `X-Correlation-Id` xuyên 3 service; tự phục hồi đồng bộ BXH | **B.3.3, B.6** |
| **Bản cuối** | Chốt hồ sơ nộp | Gộp toàn bộ mã nguồn mới nhất (đã có TH9–10) vào cấu trúc thư mục mục III.3.2; cập nhật báo cáo theo cấu hình thực tế; chạy lại toàn bộ bộ JUnit | Toàn bộ |

---

## PHẦN A. TRẢ LỜI CÂU HỎI LÝ THUYẾT (CÂU 1 — 2,0 ĐIỂM)

### Câu 1.1 (0,5đ): Provider/Consumer; các bước Consumer gọi Provider; xử lý khi Provider lỗi

**1. Phân biệt Provider Service và Consumer Service**

| Tiêu chí | Provider Service | Consumer Service |
|---|---|---|
| Vai trò | Sở hữu nghiệp vụ và dữ liệu gốc của một miền, công bố khả năng qua API có hợp đồng (request, response, mã HTTP) | Chủ động gọi API của dịch vụ khác để kiểm tra điều kiện, tra cứu hoặc phối hợp hoàn tất nghiệp vụ |
| Dữ liệu | Là nơi duy nhất được ghi/đọc trực tiếp CSDL của mình | **Không** truy cập CSDL của Provider; chỉ dùng dữ liệu nhận qua API |
| Ví dụ trong đề tài | `tournament-service` cung cấp `GET /api/v1/tournaments/{id}` từ `tournament_db` | `match-service` gọi API trên để xác minh giải đấu trước khi tạo trận |

Vai trò này **tương đối theo từng luồng**: `match-service` là Consumer của `tournament-service` nhưng là Provider cho `result-service` (khi chuyển trận sang `FINISHED`).

**2. Các bước cơ bản khi Consumer gọi API của Provider**

1. **Kiểm tra đầu vào cục bộ** (ví dụ `tournamentId` không rỗng) và chuẩn bị ngữ cảnh: chuyển tiếp `Authorization: Bearer <JWT>` và mã truy vết `X-Request-Id`/`X-Correlation-Id`.
2. **Phân giải địa chỉ Provider** bằng Service Discovery: `http://tournament-service` → một instance đang `UP` (`tournament-service:8081` hoặc `:8091`).
3. **Gửi HTTP request có giới hạn thời gian** (`connectTimeout = 2000ms`, `readTimeout = 3000ms` trong cụm Docker).
4. **Kiểm tra mã trạng thái và dữ liệu trả về**, ánh xạ JSON sang DTO theo API contract, sau đó mới thực hiện nghiệp vụ của Consumer (ghi `match_db`).

**3. Xử lý khi Provider không phản hồi hoặc trả lỗi**

- **Lỗi nghiệp vụ (`400`, `404`, `401/403`)**: **không retry** vì gọi lại vẫn cho kết quả cũ; chuyển thành phản hồi nghiệp vụ rõ ràng. Ví dụ Provider trả `404` → `match-service` trả `400 "Tournament does not exist"`. Lỗi này **không tính** vào Circuit Breaker.
- **Lỗi hạ tầng tạm thời (không kết nối được)**: retry **tối đa 1 lần** cho thao tác đọc `GET` để LoadBalancer chuyển sang instance còn sống; hết lượt → `503` kèm `ErrorResponse`, log `WARN` có mã truy vết.
- **Provider chậm (timeout)**: cắt ở `3000ms`, trả **`504`**, **không retry** (retry khi Provider đang chậm chỉ nhân đôi tải và thời gian chờ).
- **Provider lỗi kéo dài**: **Circuit Breaker** (Resilience4j) chuyển `OPEN` khi tỷ lệ lỗi ≥ 50% → từ chối ngay (`503` trong ~2ms) thay vì chờ timeout; thao tác đọc không quan trọng có **fallback** (`200 DEGRADED_FALLBACK`), còn thao tác ghi thì **fail-fast**, tuyệt đối không tạo dữ liệu khi chưa xác minh được Provider.
- **Tác vụ sau xác nhận không được mất**: lưu trạng thái đồng bộ vào DB (`syncStatus=FAILED`) rồi worker nền tự đồng bộ bù khi Provider phục hồi (ví dụ `ranking-service`).

### Câu 1.2 (0,5đ): Service Registry & Service Discovery; Eureka khác API Gateway; vì sao gọi bằng Service ID

**1. Vai trò**
- **Service Registry** là danh bạ động các instance đang chạy (Service ID, host, port, trạng thái). Instance tự đăng ký khi khởi động, gửi heartbeat 5 giây/lần và bị loại khỏi danh bạ sau 10 giây mất heartbeat.
- **Service Discovery** là cơ chế Consumer/Gateway tra danh bạ **tại thời điểm chạy** để lấy danh sách instance khả dụng, kết hợp cân bằng tải Round-Robin.

**2. Phân biệt Eureka Server và API Gateway**

| Tiêu chí | Eureka Server (`service-registry :8761`) | API Gateway (`api-gateway :8080`) |
|---|---|---|
| Bản chất | Thành phần điều khiển: **biết dịch vụ ở đâu** | Cổng vào duy nhất: **nhận và chuyển tiếp request** |
| Đối tượng giao tiếp | Chỉ các microservice và Gateway (đăng ký, heartbeat, tải danh bạ) | Trình duyệt, Postman, ứng dụng bên ngoài |
| Dữ liệu nghiệp vụ có đi qua không | **Không** — Consumer hỏi địa chỉ rồi gọi thẳng Provider | **Có** — reverse proxy tới `lb://<service-id>` |
| Trách nhiệm thêm | Theo dõi vòng đời instance, loại instance chết | CORS, Security Headers/CSP, sinh `X-Request-Id`, timeout, phục vụ giao diện SPA |
| Khi gián đoạn | Các service vẫn gọi nhau ngắn hạn nhờ cache danh bạ cục bộ | Toàn bộ truy cập từ bên ngoài bị gián đoạn |

Gateway là **người dùng** của Eureka: nó cũng tra danh bạ để định tuyến. Hai thành phần bổ trợ, không thay thế nhau.

**3. Vì sao gọi Provider bằng Service ID**
- IP/port container thay đổi mỗi lần khởi động lại, scale hoặc di chuyển; hardcode thì phải sửa cấu hình và build lại Consumer.
- Một Service ID có thể có nhiều instance: `TOURNAMENT-SERVICE` có `:8081` và `:8091`; gọi `http://tournament-service` cho phép chia tải 50/50 và **tự chuyển sang instance còn sống** khi một instance dừng — đã kiểm chứng ở mục B.4.

### Câu 1.3 (0,5đ): Docker Image và Docker Container; vai trò Dockerfile và Docker Compose

| Đặc điểm | Docker Image | Docker Container |
|---|---|---|
| Bản chất | Khuôn mẫu **chỉ đọc, bất biến**, gồm nhiều layer (OS tối giản, JRE 17, `app.jar`) | **Thực thể đang chạy** tạo từ Image, có thêm lớp ghi tạm thời |
| Tài nguyên | Nằm tĩnh trên đĩa/registry, không chiếm CPU/RAM | Có tiến trình, RAM, CPU, network namespace riêng |
| Quan hệ | Như *class* | Như *object*: từ **1 image** `tournament-service` nhóm chạy **2 container** (`:8081`, `:8091`) |

- **Dockerfile** (cấp từng dịch vụ): công thức build image lặp lại được ở mọi máy. 10 module dùng **multi-stage**: stage 1 `maven:3.9-eclipse-temurin-17-alpine` build `app.jar`; stage 2 chỉ chép `app.jar` sang `eclipse-temurin:17-jre-alpine`, chạy bằng user không đặc quyền `appuser`.
- **Docker Compose** (cấp toàn hệ thống): một file khai báo toàn bộ **13 container + 1 container `db-init`**: mạng `sports-net` (DNS theo tên service), biến môi trường từ `.env`, volume `postgres_data`/`rabbitmq_data`, thứ tự khởi động bằng `depends_on` + `service_healthy`/`service_completed_successfully`. Một lệnh `docker compose up -d --build` dựng toàn hệ thống, `docker compose down` gỡ toàn bộ.

### Câu 1.4 (0,5đ): Container status ≠ Application health ≠ Business availability; vai trò Health Check, Log, Volume

**1. Ba cấp độ trạng thái**
- **Container status** (`Up`/`Restarting`/`Exited`): Docker chỉ biết tiến trình PID 1 còn sống. `Up` **chưa chắc** ứng dụng đã phục vụ được (JVM đang khởi động, hoặc treo).
- **Application health** (`/actuator/health` = `UP`, Docker `healthy`): ứng dụng đã lắng nghe cổng và kết nối được hạ tầng **của chính nó** (DB, RabbitMQ). Bản cuối tách thêm **liveness** (JVM còn sống) và **readiness** (đủ điều kiện nhận traffic: DB/RabbitMQ sẵn sàng).
- **Business availability**: hoàn thành được một chức năng đầu-cuối qua nhiều dịch vụ. *Ví dụ thực nghiệm:* dừng cả 2 instance `tournament-service` → container `match-service` vẫn `Up`, `/actuator/health` vẫn `UP`, **nhưng** nghiệp vụ "Tạo trận đấu" trả `503` vì Provider vắng mặt. Vì vậy **container chạy không đồng nghĩa nghiệp vụ hoạt động tốt**.

**2. Vai trò trong vận hành**
- **Health Check**: Compose dùng để trì hoãn service phụ thuộc tới khi PostgreSQL/RabbitMQ/Eureka thật sự sẵn sàng; giám sát dùng để phát hiện service treo; readiness giúp không đẩy traffic vào instance chưa sẵn sàng.
- **Log**: container chạy ngầm nên log `stdout` là nguồn chẩn đoán chính. Gắn `X-Request-Id`/`X-Correlation-Id` vào mọi dòng log để lần theo một request qua `api-gateway → match-service → tournament-service`.
- **Docker Volume**: lớp ghi của container mất khi container bị xóa. Volume `postgres_data`, `rabbitmq_data` nằm ngoài vòng đời container nên 8 CSDL và hàng đợi RabbitMQ được giữ nguyên sau `restart` và cả `down` → `up` (kiểm chứng DEP05, DEP06).

---

## PHẦN B. BÁO CÁO THỰC NGHIỆM TRÊN ĐỀ TÀI BÀI TẬP LỚN (CÂU 2 — 8,0 ĐIỂM)

### 1. Giới thiệu hệ thống

- **Tên đề tài:** Xây dựng và phát triển hệ thống quản lý thi đấu thể thao theo kiến trúc hướng dịch vụ.
- **Mục tiêu:** Tin học hóa quy trình tổ chức giải đấu (bóng đá, bóng rổ, bóng chuyền, cầu lông, esports): quản lý môn thi, giải đấu, nội dung và thể thức; hồ sơ vận động viên và đội tuyển; đăng ký và xét duyệt; xếp lịch tự động có kiểm tra trùng lịch; trọng tài ghi tỷ số, ban tổ chức xác nhận; tự tính bảng xếp hạng và gửi thông báo.
- **Chức năng chính theo vai trò (TH5):** `ADMIN` quản trị người dùng/vai trò; `ORGANIZER` tạo và quản lý giải của mình, duyệt đăng ký, xếp lịch, xác nhận kết quả; `REFEREE` ghi tỷ số trận được phân công; `TEAM_MANAGER` quản lý đội, VĐV và đăng ký dự giải; `VIEWER` tra cứu công khai lịch, kết quả, bảng xếp hạng.
- **Công nghệ sử dụng:**
  - Backend: Java 17, Spring Boot 4.1.1, Spring Security + JWT (HS256, BCrypt), Spring Data JPA, Spring Cloud 2025.1.4 (Eureka Server/Client, LoadBalancer, Gateway Server WebMVC), **Resilience4j 2.3.0**.
  - Giao tiếp và dữ liệu: REST (`@LoadBalanced RestClient`), **RabbitMQ 4** (topic exchange), **PostgreSQL 17** (8 CSDL — Database-per-Service).
  - Đa framework (TH2): Consumer Node.js + Express (`source-code/framework-comparison/express-tournament-consumer`).
  - Triển khai, giám sát, kiểm thử: Docker multi-stage, Docker Compose v2, Spring Boot Actuator, Micrometer/Prometheus/Grafana (profile tùy chọn), JUnit 5 + MockMvc, Postman/Newman, script PowerShell kiểm thử sự cố.
  - Giao diện: SPA (HTML/CSS/JS) phục vụ qua API Gateway tại `http://localhost:8080`.

---

### 2. Thiết kế kiến trúc (Barem 2.1 — 1,0 điểm)

> **Kế thừa:** TH4 (Database-per-Service, ERD), TH6 (Consumer/Provider), TH7 (Eureka), TH8 (sơ đồ triển khai). **Bổ sung ở bản cuối:** đánh dấu các cơ chế quản lý giao tiếp TH9–10 vào bảng dịch vụ và bảng Consumer/Provider.

#### 2.1. Sơ đồ kiến trúc tích hợp

![Sơ đồ kiến trúc tích hợp: API Gateway, Eureka, 8 dịch vụ nghiệp vụ, RabbitMQ và 8 CSDL riêng](architecture/integration-architecture.png)

> **Hình 1 — Kiến trúc tích hợp (`architecture/integration-architecture.png`).**
>
> - **Cổng vào và khám phá dịch vụ:** mọi request từ SPA/Postman đi qua `API-GATEWAY :8080`, nơi sinh mã truy vết và định tuyến `lb://<service-id>` theo danh bạ tải từ `SERVICE-REGISTRY :8761` mỗi 3 giây.
> - **Giao tiếp đồng bộ:** `MATCH-SERVICE` là Consumer trung tâm, gọi `http://tournament-service` (2 instance), `http://team-service`, `http://athlete-service`. Khi xác nhận kết quả, `RESULT-SERVICE` gọi `match-service` (chuyển `FINISHED`) và `ranking-service` (tính lại BXH).
> - **Giao tiếp bất đồng bộ:** sau khi commit `FINISHED`, `match-service` phát `MatchFinishedEvent` lên `sports.exchange`; `notification-service` nghe hàng đợi bền vững `sports.notification.queue`.
> - **Dữ liệu cô lập:** mỗi service một CSDL và một tài khoản PostgreSQL riêng; chỉ 2 instance của cùng `tournament-service` dùng chung `tournament_db`.
> - **Bổ sung TH9–10 (không vẽ lại trên hình):** lời gọi `match-service → tournament-service` được bọc Circuit Breaker `tournamentService`; `POST /api/v1/matches` có `Idempotency-Key`; `result-service` có `ResultSyncRecoveryWorker`.

#### 2.2. Bảng mô tả dịch vụ

| STT | Dịch vụ (cổng) | Chức năng chính | API tiêu biểu | Database (user) | Consumer / Provider | Phụ thuộc |
| :-: |---|---|---|---|---|---|
| 1 | `service-registry` (`8761`) | Eureka Server: đăng ký, heartbeat 5s, loại instance sau 10s | `GET /eureka/apps` | Không (in-memory) | Hạ tầng | — |
| 2 | `api-gateway` (`8080`) | Cổng vào duy nhất, SPA, CSP, `X-Request-Id`, định tuyến `lb://`, timeout 10s, không tự retry `503` | `/api/v1/**`, `GET /api/v1/gateway/routes` | Không (stateless) | Consumer của 8 service | Registry + 8 service |
| 3 | `auth-service` (`8083`) | Đăng ký, đăng nhập BCrypt, cấp JWT (TTL 3600s), 5 vai trò | `POST /api/v1/auth/login`, `/register`, `GET /auth/users/paged` | `auth_db` (`auth_user`) | Provider | Registry, PostgreSQL |
| 4 | `tournament-service` (`8081`, `8091`) | Môn thể thao, giải đấu, nội dung, điều lệ, thể thức; **2 instance** | `GET/POST /api/v1/tournaments`, `GET /tournaments/{id}`, `GET /competitions/{id}/format`, `GET /instance-info` | `tournament_db` (`tournament_user`, dùng chung 2 instance) | **Provider #1** (chính); Consumer khi kiểm tra ràng buộc xóa | Registry, PostgreSQL, match, ranking |
| 5 | `team-service` (`8085`) | Đội tuyển, thành viên đội, kiểm tra thể lực/quyền sở hữu VĐV | `GET/POST /api/v1/teams`, `POST /teams/{id}/members` | `team_db` (`team_user`) | Consumer + Provider | Registry, PostgreSQL, athlete, match |
| 6 | `athlete-service` (`8086`) | Hồ sơ VĐV, CCCD duy nhất, trạng thái `QUALIFIED/INJURED/SUSPENDED`, bảo vệ PII | `GET/POST /api/v1/athletes`, `GET /athletes/paged` | `athlete_db` (`athlete_user`) | Provider + Consumer | Registry, PostgreSQL, team, match |
| 7 | `match-service` (`8082`) | Đăng ký dự giải, duyệt, xếp lịch, kiểm tra trùng ca 120 phút, phát sự kiện kết thúc trận; **Circuit Breaker, Idempotency-Key** | `POST /api/v1/registrations`, `POST /api/v1/matches`, `PATCH /matches/{id}`, `GET /matches/discovery/tournament-instance[/safe]` | `match_db` (`match_user`) | **Consumer chính** + Event Producer | Registry, PostgreSQL, RabbitMQ, tournament, team, athlete |
| 8 | `result-service` (`8087`) | Trọng tài ghi tỷ số nháp, BTC xác nhận, điều phối đồng bộ trận/BXH; worker tự đồng bộ bù | `POST /api/v1/results`, `PUT /results/{id}/confirm`, `GET /results/by-matches` | `result_db` (`result_user`) | **Consumer điều phối** + Provider | Registry, PostgreSQL, match, tournament, ranking |
| 9 | `ranking-service` (`8088`) | Tính và lưu bảng xếp hạng | `GET /api/v1/rankings/competition/{id}`, `POST .../recalculate` | `ranking_db` (`ranking_user`) | **Provider #2** + Consumer | Registry, PostgreSQL, tournament, match, result |
| 10 | `notification-service` (`8084`) | Tiêu thụ sự kiện RabbitMQ, chống trùng theo `matchId`, trạng thái đã đọc | `GET /api/v1/notifications[/paged]` | `notification_db` (`notification_user`) | Async Consumer + Provider | Registry, PostgreSQL, RabbitMQ |

#### 2.3. Quan hệ Consumer – Provider và quy trình nghiệp vụ liên dịch vụ

| Luồng | Consumer | Provider | Cơ chế | Mục đích |
|---|---|---|---|---|
| Tạo trận đấu | `match-service` | `tournament-service` (×2) | REST đồng bộ qua Service ID, CB + timeout | Xác minh giải đấu tồn tại trước khi ghi `match_db` |
| Đăng ký/xếp đội | `match-service`, `team-service` | `team-service`, `athlete-service` | REST đồng bộ | Kiểm tra đội, VĐV hợp lệ |
| Xác nhận kết quả | `result-service` | `match-service`, `ranking-service` | REST đồng bộ + worker đồng bộ bù | Chuyển trận `FINISHED`, tính lại BXH |
| Thông báo | `notification-service` | `match-service` (publisher) | RabbitMQ (pub/sub) | Gửi thông báo, tách khỏi luồng chính |
| Truy cập ngoài | `api-gateway` | 8 service | REST `lb://` | Cổng vào duy nhất |

**Quy trình nghiệp vụ chọn để demo:** *Tổ chức giải → Đội đăng ký → BTC duyệt → Xếp lịch (match gọi tournament) → Trọng tài ghi tỷ số → BTC xác nhận (result gọi match + ranking) → BXH cập nhật → thông báo qua RabbitMQ.*

---

### 3. Tích hợp dịch vụ (Barem 2.2 — 2,0 điểm)

> **Kế thừa:** TH2 (RestClient, RabbitMQ, Express consumer), TH3 (`ErrorResponse`), TH6 (quy trình, contract, xử lý lỗi). **Bổ sung TH9–10/bản cuối:** tách `504` timeout khỏi `503`, Circuit Breaker, fallback đọc, `Idempotency-Key`, `202 Accepted` + đồng bộ bù khi `ranking-service` lỗi.

#### 3.1. Sơ đồ tuần tự quy trình tích hợp

![Sơ đồ tuần tự: tạo trận qua tournament-service, xác nhận kết quả qua match-service, ranking-service và RabbitMQ](evidence/screenshots/integration-flow.png)

> **Hình 2 — Luồng tích hợp (`evidence/screenshots/integration-flow.png`).** Hai kiểu giao tiếp được chọn theo bản chất tác vụ:
>
> 1. **REST đồng bộ** cho bước cần nhất quán ngay: tạo trận phải có xác nhận giải đấu hợp lệ; xác nhận tỷ số phải chuyển trận sang `FINISHED` và cập nhật BXH.
> 2. **RabbitMQ bất đồng bộ** cho thông báo: sự kiện chỉ được phát **sau khi commit** (`@TransactionalEventListener(AFTER_COMMIT)`), nên `notification-service` tạm dừng cũng không làm hỏng việc xác nhận kết quả; message nằm an toàn trong hàng đợi bền vững.

#### 3.2. API contract và cách Consumer gọi Provider

Contract đầy đủ: [`api/api-contract.md`](api/api-contract.md) (Provider API, Consumer API, sự kiện `MatchFinishedEvent`, `ErrorResponse`). Tóm tắt hợp đồng chính:

| API | Phía | Thành công | Lỗi được định nghĩa |
|---|---|---|---|
| `GET /api/v1/tournaments/{id}` | Provider `tournament-service` | `200` + JSON giải đấu, header `X-Instance-Id` | `404` không tồn tại |
| `POST /api/v1/matches` (header `Idempotency-Key` tùy chọn) | Consumer `match-service` | `201` (`X-Idempotency-Status: CREATED`); gửi lại cùng khóa + cùng payload → `200 REPLAYED` | `400` giải không tồn tại; `409` trùng lịch hoặc dùng lại khóa cho payload khác; `503` Provider không khả dụng/CB mở; `504` Provider chậm |
| `PUT /api/v1/results/{id}/confirm` | Consumer `result-service` | `200` đồng bộ xong | `202` đã xác nhận nhưng BXH đang chờ đồng bộ bù |
| `MatchFinishedEvent` | Producer `match-service` → `notification-service` | Lưu thông báo theo `matchId` | Trùng `matchId` → bỏ qua (idempotent) |

Cách gọi trong `source-code/match-service/.../client/TournamentClient.java`:
- **Không truy cập chéo DB:** `match-service` chỉ có quyền trên `match_db` (`match_user`); PostgreSQL từ chối nếu mở `tournament_db` (SPORT03).
- **Gọi bằng Service ID:** `services.tournament.url=http://tournament-service` + `RestClient.Builder` gắn `@LoadBalanced`.
- **Truyền ngữ cảnh:** chuyển tiếp `Authorization` của người dùng; `RestClientConfig` tự chèn `X-Request-Id` từ MDC.
- **Kiểm tra kết quả trả về:** đọc HTTP status, ánh xạ JSON sang `Map`/DTO, chỉ ghi `match_db` khi Provider xác nhận hợp lệ.

#### 3.3. Xử lý các tình huống lỗi khi tích hợp (≥ 2 tình huống theo đề — thực hiện 5)

| # | Tình huống | Cơ chế xử lý tại Consumer | Kết quả kiểm thử thực tế |
|:-:|---|---|---|
| 1 | Provider trả **`404`** (giải không tồn tại) | `onStatus(404)` → `TournamentNotFoundException`, không retry, **không tính lỗi cho CB** | `400 Bad Request`, `34ms`, CB vẫn `CLOSED`, `failedCalls=0` (`SC2-404`) |
| 2 | Provider **dừng/không kết nối được** | Retry tối đa 1 lần với `GET` (sang instance khác), hết lượt → `503` + `ErrorResponse` | `503 Service Unavailable`, `match-service` vẫn `UP` (DEP03) |
| 3 | Provider **phản hồi chậm** 5000ms | `readTimeout=3000ms`, **không retry**, `504` | `504` sau `3016ms`, **không ghi rác DB** (`dbDelta=0`) (`SC4-SLOW`) |
| 4 | Provider **lỗi kéo dài** (cả 2 instance dừng) | Circuit Breaker `OPEN` → fail-fast; endpoint đọc `/safe` trả fallback | Fail-fast `15ms` qua Gateway (`2ms` nội bộ), `/safe` = `200 DEGRADED_FALLBACK` (`SC3A-CB`) |
| 5 | **Gửi trùng request** tạo trận | `Idempotency-Key` + băm SHA-256 payload | `201 CREATED` → `200 REPLAYED` (cùng ID) → `409`; DB chỉ tăng 1 bản ghi (`SC1-SC5-IDEM`) |

Đoạn mã cốt lõi (rút gọn) cho tình huống 1:

```java
ResponseEntity<Void> response = requestSpec.retrieve()
        .onStatus(status -> status.value() == 404, (req, res) -> {
            throw new TournamentNotFoundException();   // lỗi nghiệp vụ: không retry, CB bỏ qua
        })
        .toBodilessEntity();
```

Log thực tế tình huống 3 (`evidence/th9-th10/sc4-slow-timeout-logs.txt`):

```text
tournament-service-2-1 | [th9-sc4-slow-193343] TournamentController : [TEST_FAULT_INJECTION] Delaying /api/v1/tournaments/1 by 5000ms
match-service-1        | [th9-sc4-slow-193343] TournamentClient     : [TIMEOUT] Provider http://tournament-service timed out loading tournamentId=1 (no retry on slow timeout)
match-service-1        | [th9-sc4-slow-193343] GlobalExceptionHandler : HTTP 504 returned: Tournament Service (TOURNAMENT-SERVICE) timed out while loading tournamentId=1
```

> Endpoint mô phỏng chậm chỉ bật trong môi trường kiểm thử (`APP_TEST_FAULT_INJECTION_ENABLED=false` mặc định; test `Th9Th10FaultInjectionTest` xác nhận production trả `404`).

![Giao diện hiển thị thông báo lỗi 503 kèm Mã yêu cầu X-Request-Id khi dừng Provider](evidence/screenshots/05-503-error-toast-request-id.png)

> **Hình 3 — Lỗi tích hợp nhìn từ người dùng (`05-503-error-toast-request-id.png`).** Khi dừng `tournament-service`, giao diện báo lỗi tiếng Việt kèm **Mã yêu cầu** (`X-Request-Id`) để đối chiếu với log backend; trang không bị treo và không lộ stack trace.

#### 3.4. Minh chứng kiểm thử tích hợp

| Bộ kiểm thử | Kết quả | File |
|---|---|---|
| Newman TH6 – luồng tích hợp đầy đủ (`ONGOING → POST /results → confirm → FINISHED → notification` đúng `matchId`) | **30/30 request, 30/30 assertion PASS** | `postman/integration-tests.json`, [`testing/integration-test.md`](testing/integration-test.md) |
| Newman TH9–10 – API/Business/Negative/Monitoring | **27/27 request, 50/50 assertion PASS** | `postman/th9-th10-testing-resilience.json`, `evidence/th9-th10/newman-th9-th10.json` |
| Express consumer (TH2) – 200/404/400/503/504 | **6/6 test PASS**; chạy thật `503` khi tắt Provider, `504` sau `3067ms` | `docs/thuc-hanh/ket-qua-chay.md` |

---

### 4. Service Registry (Barem 2.3 — 1,5 điểm)

> **Kế thừa:** TH7 (Eureka, `@LoadBalanced`, 2 instance). **Bổ sung TH8–10/bản cuối:** chạy trong Docker, truyền `Authorization` + mã truy vết qua LoadBalancer, header `X-Instance-Id`, tắt auto-retry `503` của Gateway (`JdkClientHttpRequestFactory`) để fail-fast thật sự.

#### 4.1. Cấu hình Eureka Server và Eureka Client

- **Eureka Server** (`source-code/service-registry`): `@EnableEurekaServer`, cổng `8761`, `register-with-eureka=false`, `fetch-registry=false`, tắt self-preservation trong môi trường thực nghiệm, `eviction-interval-timer-in-ms=3000`.
- **Eureka Client** (8 service nghiệp vụ + Gateway): `EUREKA_SERVER_URL=http://service-registry:8761/eureka/`, `lease-renewal-interval-in-seconds=5`, `lease-expiration-duration-in-seconds=10`, `registry-fetch-interval-seconds=3`.
- **Không hardcode IP/port trong mã giao tiếp:** Consumer dùng `http://tournament-service`; Gateway dùng `lb://<service-id>`. Instance `8081`/`8091` chỉ xuất hiện trong cấu hình triển khai, không có trong mã gọi.

![Eureka Dashboard: 9 ứng dụng UP, TOURNAMENT-SERVICE có 2 instance](evidence/test-results/dep01-eureka-dashboard.png)

> **Hình 4 — Eureka Dashboard (`dep01-eureka-dashboard.png`).** Bảng *Instances currently registered with Eureka* có **9 ứng dụng `UP`** (Eureka không tự đăng ký); `TOURNAMENT-SERVICE` hiện **`UP (2)`** với `tournament-service:8081` và `tournament-service:8091`, sẵn sàng nhận traffic cân bằng tải.

#### 4.2. Kết quả kiểm thử Service Discovery

Chi tiết: [`testing/service-discovery-test.md`](testing/service-discovery-test.md).

| Kịch bản | Thao tác | Kết quả | Kết luận |
|---|---|---|---|
| Consumer gọi bằng Service ID + cân bằng tải (SPORT01, SC7-PERF) | 20 request `GET /api/v1/matches/discovery/tournament-instance` | **10 → `:8081`, 10 → `:8091`** (50/50), `avg 32ms`, `p95 37ms` | ĐẠT |
| Dừng 1 instance (failover) | `docker compose stop tournament-service`, gửi 10 request | **10/10 `200`** qua `:8091`, nghiệp vụ không gián đoạn | ĐẠT |
| Dừng cả 2 instance (DEP03) | Dừng `tournament-service` + `tournament-service-2` | Consumer trả `503` có kiểm soát; CB chuyển `OPEN` sau 4 lời gọi | ĐẠT |
| Khởi động lại Provider (DEP04, SC6-REC) | `docker compose start ...` (**không** restart `match-service`) | Instance tự đăng ký lại sau ~16–24s; readiness `UP`; CB `OPEN → HALF_OPEN → CLOSED`; Consumer gọi lại `200` | ĐẠT |
| Newman TH7 | `postman/service-discovery-tests.json` | **27/27 request, 32/32 assertion PASS** | ĐẠT |

---

### 5. Triển khai hệ thống (Barem 2.4 — 2,0 điểm)

> **Kế thừa:** TH8. **Bổ sung bản cuối:** `docker-compose.yml` trỏ build vào `source-code/` theo cấu trúc nộp bài, thêm biến timeout/fault-injection của TH9–10 vào `.env.example`, profile `th2-demo` cho Express consumer.

#### 5.1. Sơ đồ triển khai

![Sơ đồ triển khai Docker Compose: mạng sports-net, 13 container, db-init và named volumes](architecture/deployment-architecture.png)

> **Hình 5 — Kiến trúc triển khai (`architecture/deployment-architecture.png`).**
>
> - **Dockerfile:** 10 module build multi-stage (Maven + BuildKit cache `~/.m2` → JRE 17 alpine, user `appuser`, `-Xms64m -Xmx224m`).
> - **Network:** tất cả container trong mạng bridge `sports-net`, gọi nhau bằng tên DNS (`postgres-db:5432`, `rabbitmq:5672`, `service-registry:8761`).
> - **Database qua biến môi trường:** URL, user, mật khẩu từng service lấy từ `.env` (`DB_PASSWORD`, `<SERVICE>_DB_PASSWORD`…); `.env` không nộp, chỉ nộp `.env.example`.
> - **Volume:** `postgres_data` (8 CSDL) và `rabbitmq_data` (hàng đợi bền vững, `hostname: rabbitmq` cố định để không mất queue sau `down/up`).
> - **Khởi tạo DB:** `init-multiple-dbs.sql` tạo 8 CSDL; container `db-init` chạy `create-service-db-users.sh` tạo 8 user riêng và thu hồi quyền chéo (idempotent, chạy được cả trên volume cũ).

#### 5.2. Các lệnh triển khai

```powershell
Copy-Item .env.example .env      # điền JWT_SECRET (>= 32 ký tự), DB_PASSWORD
docker compose up -d --build     # build image và khởi động toàn hệ thống
docker compose ps -a             # 13 container Up (healthy), db-init Exited (0)
docker compose down              # dừng và gỡ container/network, GIỮ volume
```

#### 5.3. Minh chứng khởi động và giao tiếp liên container

![docker compose ps: 13 container Up (healthy), db-init Exited (0)](evidence/test-results/dep01-compose-ps.png)

> **Hình 6 — `docker compose ps` (`dep01-compose-ps.png`).** Sau một lệnh `docker compose up -d --build`, PostgreSQL, RabbitMQ, Eureka, Gateway và 9 container nghiệp vụ khởi động theo đúng chuỗi `depends_on` và đều `Up (healthy)`; `db-init` thoát mã `0` (đã tạo user thành công).

![Giao diện SPA: trận đấu chuyển sang Đã kết thúc sau khi xác nhận kết quả](evidence/screenshots/04a-match-finished.png)

> **Hình 7 — Giao tiếp liên container qua nghiệp vụ thật (`04a-match-finished.png`).** Sau khi BTC xác nhận tỷ số, trận tự chuyển **Đã kết thúc**: chuỗi *trình duyệt → api-gateway → result-service → match-service → ranking-service → rabbitmq → notification-service* chạy thông suốt bên trong `sports-net` (luồng SPORT02).

| Kiểm tra (TH8) | Kết quả | Minh chứng |
|---|---|---|
| DEP01 – Khởi động toàn hệ thống, đăng ký Eureka | 13/13 healthy, 9 app/10 instance UP | `dep01-compose-ps.png`, `dep01-eureka-apps.json` |
| SPORT02 – Luồng E2E trên container | Trận `FINISHED`, BXH cập nhật, notification nhận sự kiện | `sport02-e2e-flow.json`, `sport02-rabbitmq-logs.txt` |
| SPORT03 – Cô lập tài khoản DB | `team_user` mở `athlete_db` → `permission denied`; 8/8 DB đúng chủ | `sport03-db-user-isolation.json` |
| **Tổng TH8** (`test_th8_deployment.ps1`) | **10/10 PASS** (DEP01–DEP06, SPORT01–SPORT04) | `evidence/test-results/summary.json` |

---

### 6. Vận hành hệ thống (Barem 2.5 — 1,5 điểm)

> **Kế thừa:** TH8 (Actuator, log, restart, volume). **Bổ sung TH9–10:** tách Liveness/Readiness, mở `metrics`, chặn endpoint nhạy cảm, `X-Correlation-Id` xuyên 3 service, kiểm thử sự cố trên **2 Provider khác nhau**.

#### 6.1. Spring Boot Actuator

- Expose `health,info,metrics,prometheus`, `show-details=never`.
- `/actuator/health/liveness`: chỉ `livenessState` (tránh restart nhầm khi DB chập chờn).
- `/actuator/health/readiness`: theo phụ thuộc thật — `match`, `notification`: `readinessState,db,rabbit`; các service có DB: `readinessState,db`; Gateway/Registry: `readinessState`.

| Cổng | Service | liveness | readiness | info | metrics | `/env` |
|:-:|---|:-:|:-:|:-:|:-:|:-:|
| 8761 | service-registry | 200 | 200 | 200 | 200 | 404 (chặn) |
| 8080 | api-gateway | 200 | 200 | 200 | 200 | 404 (chặn) |
| 8081 / 8091 | tournament-service ×2 | 200 | 200 | 200 | 200 | 401 (chặn) |
| 8082 | match-service | 200 | 200 | 200 | 200 | 401 (chặn) |
| 8083 | auth-service | 200 | 200 | 200 | 200 | 403 (chặn) |
| 8084–8088 | notification, team, athlete, result, ranking | 200 | 200 | 200 | 200 | 401 (chặn) |

> **Bảng trên là kết quả thật của `SC7-PROBES`** (`evidence/th9-th10/sc7-actuator-probes.json`): **11/11 cổng Java** trả `200`, endpoint nhạy cảm bị chặn. Ngoài ra `GET /actuator/health` (DEP02) trả `{"status":"UP"}` trên 11/11 cổng (`evidence/test-results/dep02-actuator-health.json`).

#### 6.2. Theo dõi và đọc log (≥ 2 dịch vụ)

**Truy vết một request qua 3 service bằng cùng mã `th9-corr-193343`** (`evidence/th9-th10/sc7-correlation-logs.txt`):

```text
tournament-service-1 | [th9-corr-193343] RequestIdFilter : [API_TRACE] method=GET uri=/api/v1/instance-info status=200 durationMs=2
match-service-1      | [th9-corr-193343] RequestIdFilter : [API_TRACE] method=GET uri=/api/v1/matches/discovery/tournament-instance status=200 durationMs=10
api-gateway-1        | [th9-corr-193343] GatewayRoutingController : Gateway routed GET ... -> match-service status=200 durationMs=36
```

**Xác định lỗi qua log khi Provider dừng** (`evidence/test-results/dep03-match-service.log`, `evidence/th9-th10/sc3a-circuit-breaker-logs.txt`):

```text
match-service-1 | WARN TournamentClient : Provider http://tournament-service discovery failed via Eureka/LoadBalancer: No instances available for tournament-service
match-service-1 | WARN GlobalExceptionHandler : HTTP 503 returned: Tournament Service (TOURNAMENT-SERVICE) has no available instances in Eureka Registry
match-service-1 | [th9-sc3a-call2-193343] ResilienceConfig : [CIRCUIT_BREAKER] tournamentService state transition: State transition from CLOSED to OPEN
match-service-1 | [th9-sc3a-call3-193343] ResilienceConfig : [CIRCUIT_BREAKER_OPEN] tournamentService rejected call (fail-fast)
```

> **Cách đọc:** lấy *Mã yêu cầu* người dùng thấy trên giao diện → `docker compose logs | Select-String "<mã>"` → thấy ngay request dừng ở `TournamentClient` vì không còn instance → kiểm tra `docker compose ps` để biết `tournament-service` đã dừng.

#### 6.3. Bảng test case vận hành và kết quả

| Mã | Kịch bản | Thao tác | Kết quả mong đợi | Kết quả thực tế | Trạng thái |
|---|---|---|---|---|:-:|
| DEP02 | Health check | `GET /actuator/health` 11 cổng | `200 UP` | 11/11 `UP` | PASS |
| DEP03 | Dừng Provider | `docker compose stop tournament-service tournament-service-2` | Consumer trả lỗi có kiểm soát, không treo | `503` + log `WARN`, `match-service` vẫn `UP` | PASS |
| DEP04 | Khởi động lại Provider | `docker compose start ...` | Tự đăng ký lại, gọi lại thành công | `healthy` sau `24.3s`, `200 OK` | PASS |
| DEP05 | Dữ liệu sau `restart` | Tạo giải → `docker compose restart postgres-db tournament-service auth-service` | Giải vẫn còn | Còn nguyên qua REST và `psql` | PASS |
| DEP06 | Dữ liệu sau `down` → `up` | `docker compose down` (giữ volume) → `up -d` | User, giải, message RabbitMQ còn | Giữ nguyên 100% | PASS |
| SC3A-CB | Provider #1 sập kéo dài | Dừng `tournament-service` ×2, gọi liên tiếp | CB `OPEN`, fail-fast < 150ms | `OPEN`, `notPermitted=4`, `15ms`; `/safe` = `200 DEGRADED_FALLBACK` | PASS |
| SC6-REC | Provider #1 phục hồi | Bật lại 2 instance, chờ 15s | Readiness `UP`, CB `CLOSED`, gọi được | `readiness=200` cả 2, CB `CLOSED`, `200` (`30ms`) | PASS |
| SC3B-RANK | Provider #2 sập khi xác nhận kết quả | Dừng `ranking-service` → `PUT /results/38/confirm` → bật lại | Không mất kết quả; tự đồng bộ khi phục hồi | `202`; DB `CONFIRMED/FAILED` → worker → `CONFIRMED/SYNCED` (attempt 2) | PASS |
| SC5 | Toàn vẹn dữ liệu sau chuỗi sự cố | So sánh DB trước/sau | Không bản ghi mồ côi | `tournaments=5`, `matches=20`, `results=15`, `notifications=15` | PASS |

Chi tiết các bước: [`testing/operation-test.md`](testing/operation-test.md) và [`testing/resilience-test.md`](testing/resilience-test.md) (14 trường theo mẫu TH9–10).

#### 6.4. Phân tích sự cố

**Sự cố 1 — Toàn bộ instance `tournament-service` dừng hoặc treo**
- **Nguyên nhân:** dừng cả 2 instance cùng lúc khi bảo trì (thay vì lần lượt), sai biến môi trường kết nối `tournament_db`, hoặc thiếu RAM (`OOMKilled`, mã thoát `137`).
- **Ảnh hưởng:** các nghiệp vụ gọi đồng bộ sang Provider (tạo trận, xem danh sách giải) không thực hiện được. Trước TH9–10, Gateway còn tự retry `503` sau 1 giây nên mỗi lỗi mất `~1019ms` và nhân đôi lưu lượng lỗi. Các phân hệ độc lập (đăng nhập, VĐV, thông báo) **vẫn hoạt động** nhờ cô lập DB và timeout.
- **Xử lý:** (1) chẩn đoán bằng mã yêu cầu + `docker compose ps`/`logs`; (2) `docker compose up -d tournament-service tournament-service-2`, chờ readiness và Eureka `UP (2)`; (3) phòng ngừa: luôn ≥ 2 instance, cập nhật cuốn chiếu; Circuit Breaker để fail-fast (`1019ms → 15ms`, giảm 98,5%); tắt auto-retry `503` ở Gateway.

**Sự cố 2 — `ranking-service` dừng đúng lúc BTC xác nhận kết quả**
- **Nguyên nhân:** Provider #2 không khả dụng trong lúc `result-service` cần tính lại BXH.
- **Ảnh hưởng nếu không xử lý:** hoặc mất kết quả đã xác nhận, hoặc trận `FINISHED` nhưng BXH sai lệch.
- **Xử lý đã cài đặt:** `result-service` commit kết quả trước, đánh dấu `syncStatus=FAILED`, trả `202 Accepted`; `ResultSyncRecoveryWorker` (chu kỳ 15s, backoff, tối đa 5 lần) tự đồng bộ khi Provider sống lại → `SYNCED`. Đây là nhất quán cuối cùng (*eventual consistency*), không cần giao dịch phân tán.

---

### 7. Đánh giá và kết luận

#### 7.1. Kết quả đạt được

- Hệ thống **10 module** (Registry, Gateway, 8 service nghiệp vụ) + Consumer Express, tích hợp bằng **REST qua Service Discovery** và **sự kiện RabbitMQ**, đúng nguyên tắc **Database-per-Service** (8 CSDL, 8 user tách quyền).
- Triển khai bằng **một lệnh** `docker compose up -d --build`; dữ liệu bền vững qua restart và `down/up`.
- Giao tiếp có kiểm soát: timeout, retry có giới hạn, Circuit Breaker, fallback, `Idempotency-Key`, đồng bộ bù.
- Tổng hợp kiểm thử:

| Bộ kiểm thử | Kết quả |
|---|---|
| JUnit 5 + MockMvc (10 module) — **chạy lại ngày 29/11/2026 trên mã nguồn bản cuối** | **127/127 test PASS (0 failure, 0 error, 0 skipped)** |
| Newman TH1/TH3 CRUD | 20/20 request, 20/20 assertion |
| Newman TH5 Security | 45/45 request, 46/46 assertion |
| Newman TH6 Integration | 30/30 request, 30/30 assertion |
| Newman TH7 Service Discovery | 27/27 request, 32/32 assertion |
| Newman TH9–10 | 27/27 request, 50/50 assertion |
| Live TH8 (`test_th8_deployment.ps1`) | 10/10 kịch bản PASS |
| Live TH9–10 (`test_th9_th10_resilience.ps1`) | 9/9 kịch bản PASS |
| Express consumer TH2 (`npm test`) | 6/6 PASS |

#### 7.2. Vấn đề phát sinh khi tích hợp, triển khai, vận hành và cách giải quyết

| Vấn đề | Nguyên nhân | Cách nhóm giải quyết |
|---|---|---|
| Lỗi lọt vào "cửa sổ trễ" khi một instance vừa dừng | Eureka/LoadBalancer cần vài giây để loại instance chết | `connectTimeout=2s` + retry 1 lần cho `GET` để rơi sang instance còn sống |
| Gateway tự retry `503`, làm chậm fail-fast (~1019ms) | Apache HttpClient 5 mặc định retry và sleep 1s | Chuyển sang `JdkClientHttpRequestFactory`, timeout tường minh → `15ms` |
| Script khởi tạo DB không chạy trên volume cũ | `/docker-entrypoint-initdb.d` chỉ chạy khi volume rỗng | Tách container `db-init` idempotent |
| Mất hàng đợi RabbitMQ sau `down/up` | Node name phụ thuộc hostname ngẫu nhiên | Cố định `hostname: rabbitmq` |
| Postman cũ hardcode ID, ngày cố định → demo dễ lỗi | Phụ thuộc dữ liệu máy người viết | Viết lại collection tự tạo dữ liệu, ngày động, assert đúng nghiệp vụ |
| Retry khi Provider chậm làm tăng gấp đôi thời gian chờ | Retry mọi loại lỗi | Không retry timeout và `404`; trả `504` riêng |

#### 7.3. Vấn đề còn tồn tại

- Khóa tài khoản/đổi quyền **chưa thu hồi ngay** JWT đã cấp (token còn hiệu lực tới khi hết hạn 3600s).
- Phát sự kiện RabbitMQ chưa dùng **Outbox**: nếu broker lỗi đúng lúc phát, event có thể bị bỏ qua (đã ghi log).
- Một số API danh sách (`athlete`, `team`, `registration`) phân trang trong bộ nhớ, chưa đẩy xuống DB.
- Sơ đồ kiến trúc tích hợp chưa vẽ riêng các thành phần TH9–10 (đã mô tả bằng chữ ở mục 2.1).

#### 7.4. Hướng cải tiến

- Danh sách đen token/phiên ngắn + refresh token để thu hồi quyền tức thời.
- Transactional Outbox + publisher confirm cho RabbitMQ.
- Pageable ở tầng JPA cho toàn bộ API danh sách.
- Log tập trung (Loki/ELK) và distributed tracing (Micrometer Tracing/OpenTelemetry).
- Mở rộng Circuit Breaker/Bulkhead cho các lời gọi `team-service`, `athlete-service`, `ranking-service`.

---

## PHỤ LỤC A. MA TRẬN ĐỐI CHIẾU TH1 → TH10

| Bài | Yêu cầu chính của đề | Mã nguồn / tài liệu trong gói nộp | Minh chứng | Kết quả |
|---|---|---|---|:-:|
| TH1 | REST service, CRUD, HTTP status, hello/info, ≥1 mở rộng (tìm kiếm/phân trang/thống kê) | `source-code/*/controller`, `docs/thuc-hanh/03-API-DOCS-CAI-DAT-DEMO-KIEM-THU.md` | `postman/th1-th3-crud.json` (20/20), `docs/thuc-hanh/th1-th3-test-results.md` | ĐẠT |
| TH2 | REST đồng bộ, xử lý lỗi/timeout, message bất đồng bộ, Spring Boot + framework thứ hai, so sánh | `TournamentClient`, RabbitMQ producer/consumer, `source-code/framework-comparison/express-tournament-consumer` | `docs/thuc-hanh/ket-qua-chay.md`, `so-sanh-framework.md` (Express 18ms vs Spring 44,9s khởi động) | ĐẠT |
| TH3 | PATCH, ≥4 validation, lỗi thống nhất, search/filter/sort/pagination, Swagger, versioning | `ErrorResponse` 8 service, `/v3/api-docs`, `docs/thuc-hanh/rest-api-design.md` (v1→v2) | `postman/th1-th3-crud.json` | ĐẠT (v2 ở mức thiết kế — đề không bắt buộc cài) |
| TH4 | JPA/PostgreSQL, ERD, dữ liệu thuộc từng service, transaction/rollback, REST liên dịch vụ | 8 CSDL, `docker/create-service-db-users.sh`, `docs/thuc-hanh/data-and-service-design.md`, `02-KIEN-TRUC-SOA-ERD-SEQUENCE.md` | `RabbitMQContractAndAfterCommitTest` (rollback), SPORT03 | ĐẠT |
| TH5 | BCrypt/JWT, RBAC + ownership, 401/403, bảo vệ API nội bộ, kiểm thử truy cập trái phép | `auth-service`, `SecurityConfig` các service, `docs/thuc-hanh/security-design/` | `postman/th5-security.json` (45/45, có JWT hết hạn) | ĐẠT |
| TH6 | Consumer gọi Provider, contract, nghiệp vụ xuyên suốt, ≥2 lỗi, timeout, sequence | `match-service`, `result-service`, `docs/api/api-contract.md`, `docs/thuc-hanh/integration/` | `postman/integration-tests.json` (30/30) | ĐẠT |
| TH7 | Eureka, đăng ký/discovery bằng Service ID, 2 instance, ≥20 request, failover/phục hồi | `service-registry`, `@LoadBalanced`, `docs/thuc-hanh/service-registry/` | `postman/service-discovery-tests.json` (27/27), `evidence/test-results/th7-service-discovery-run.txt` (10/10) | ĐẠT |
| TH8 | Dockerfile, Compose, network, volume, env, Actuator, log, DEP01–DEP06 | 10 `Dockerfile`, `docker-compose.yml`, `.env.example`, `docs/thuc-hanh/deployment/`, `operation/` | `test_th8_deployment.ps1` 10/10, `evidence/test-results/` | ĐẠT |
| TH9–10 | Kế hoạch kiểm thử, test case 14 trường, 7 kịch bản bắt buộc, giám sát, quản lý giao tiếp, sự cố 2 Provider, cải tiến trước/sau | `ResilienceConfig`, `IdempotencyService`, `RequestIdFilter`, `docs/testing/resilience-test.md` | `test_th9_th10_resilience.ps1` 9/9, Newman 27/27, `evidence/th9-th10/` | ĐẠT |

---

## PHỤ LỤC B. ĐỐI CHIẾU NỘI DUNG VIDEO DEMO (MỤC III.3.3 CỦA ĐỀ)

| # | Nội dung bắt buộc | Thao tác/lệnh dùng trong video | Mục báo cáo |
|:-:|---|---|---|
| 1 | Giới thiệu kiến trúc và quy trình nghiệp vụ | Hình 1, Hình 2; quy trình *xếp lịch → ghi/xác nhận kết quả → BXH → thông báo* | B.2, B.3.1 |
| 2 | Khởi động hệ thống bằng Docker Compose | `docker compose up -d --build`, `docker compose ps -a` | B.5 |
| 3 | Kiểm tra dịch vụ đã đăng ký Eureka | `http://localhost:8761` | B.4 |
| 4 | Quy trình có Consumer gọi Provider | `POST /api/v1/matches` (match → tournament), `PUT /results/{id}/confirm` | B.3 |
| 5 | Tình huống lỗi khi tích hợp | Giải không tồn tại (`404 → 400`), dừng Provider (`503`), CB `OPEN` | B.3.3 |
| 6 | `/actuator/health` và xem log | `curl http://localhost:8082/actuator/health`, `docker compose logs -f match-service tournament-service` | B.6.1, B.6.2 |
| 7 | Dừng một dịch vụ, quan sát, khởi động lại | `docker compose stop tournament-service tournament-service-2` → quan sát → `docker compose start ...` | B.4.2, B.6.3 |
| 8 | Dữ liệu còn sau khi khởi động lại | `docker compose restart postgres-db ...` hoặc `down` → `up -d`, truy vấn lại giải đã tạo | B.6.3 (DEP05, DEP06) |

---

## PHỤ LỤC C. CẤU TRÚC THƯ MỤC NỘP VÀ HƯỚNG DẪN CHẠY NHANH

```text
Nhom12/
├── source-code/            # 10 module Spring Boot + Dockerfile, Express consumer (TH2), pom.xml, mvnw
├── docker/                 # init 8 DB, tạo 8 user, cấu hình Prometheus/Grafana
├── data/seed-data.json     # dữ liệu mẫu
├── docker-compose.yml      # toàn hệ thống (build từ ./source-code)
├── .env.example            # biến môi trường mẫu (không chứa bí mật thật)
├── .gitignore
├── test_th8_deployment.ps1, test_th9_th10_resilience.ps1   # kiểm thử triển khai & sự cố
├── docs/
│   ├── report.pdf / report.md          # báo cáo này
│   ├── architecture/                   # integration-architecture.png, deployment-architecture.png
│   ├── api/api-contract.md
│   ├── testing/                        # integration-test, service-discovery-test, operation-test, resilience-test
│   ├── evidence/                       # ảnh, log, JSON kết quả (TH6–TH10)
│   └── thuc-hanh/                      # hồ sơ chi tiết TH1–TH10
├── postman/                            # collection.json + bộ chi tiết TH1/3, TH5, TH6, TH7, TH9–10
└── README.md
```

Không nộp Docker image (dung lượng lớn) — image được build lại từ `Dockerfile` bằng `docker compose up -d --build`. Không nộp `.env`.
