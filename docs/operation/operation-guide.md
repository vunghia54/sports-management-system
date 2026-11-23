# HƯỚNG DẪN TRIỂN KHAI VÀ VẬN HÀNH HỆ THỐNG (OPERATION GUIDE – THỰC HÀNH 8)

**Dự án:** Hệ thống Quản lý Thi đấu Thể thao (Sports Management System – Microservices)  
**Học phần:** Phát triển phần mềm hướng dịch vụ (PTPMHDV 2026)  

---

## 1. Yêu cầu Môi trường (Prerequisites)

Để đóng gói, triển khai và vận hành toàn bộ hệ thống trên một máy tính mới hoặc môi trường kiểm thử, cần chuẩn bị:

| Công cụ / Phần mềm | Phiên bản yêu cầu | Mục đích sử dụng | Lệnh kiểm tra |
|---|---|---|---|
| **Java JDK** | Java `17` trở lên | Biên dịch mã nguồn và đóng gói file JAR qua Maven Wrapper | `java -version` |
| **Apache Maven** | Đi kèm Maven Wrapper (`mvnw` / `mvnw.cmd` - Maven `3.9.16`) | Không cần cài rời nếu dùng `./mvnw` hoặc `.\mvnw.cmd` | `.\mvnw.cmd -version` |
| **Docker Engine / Docker Desktop** | Docker `24.0+` | Đóng gói Docker Image và vận hành Container | `docker --version` |
| **Docker Compose** | Docker Compose `v2.x+` (hoặc `v5.x`) | Điều phối khởi động đồng thời 13 containers, network và volume | `docker compose version` |
| **Python 3** *(Tùy chọn)* | Python `3.8+` | Chạy kịch bản nạp dữ liệu mẫu tự động (`seed_all_soa_data.py`) | `python --version` |
| **Tài nguyên phần cứng** | RAM khả dụng tối thiểu `6 GB` (`8 GB` khuyến nghị), ổ cứng trống `5 GB` | Chạy đồng thời 11 JVM containers + PostgreSQL + RabbitMQ | — |

### Các cổng (Ports) cần đảm bảo chưa bị chiếm dụng trên máy Host:
- `8080` (`api-gateway` – Giao diện Web & Cổng API tập trung)
- `8761` (`service-registry` – Netflix Eureka Dashboard)
- `8081`, `8091` (`tournament-service` – Instance 1 & Instance 2)
- `8082` (`match-service`), `8083` (`auth-service`), `8084` (`notification-service`)
- `8085` (`team-service`), `8086` (`athlete-service`), `8087` (`result-service`), `8088` (`ranking-service`)
- `5432` (`postgres-db`), `5672` & `15672` (`rabbitmq`)

---

## 2. Cấu hình Biến môi trường (`.env`)

Hệ thống tách toàn bộ thông tin nhạy cảm (mật khẩu cơ sở dữ liệu, khóa bí mật ký JWT, cấu hình CORS) ra khỏi mã nguồn và quản lý qua file `.env` tại thư mục gốc của dự án.

### Bước 1: Tạo file `.env` từ file mẫu `.env.example`

- **Trên Windows (PowerShell):**
  ```powershell
  Copy-Item .env.example .env
  ```
- **Trên Linux / macOS (Bash):**
  ```bash
  cp .env.example .env
  ```

### Bước 2: Cập nhật giá trị trong file `.env`

Mở file `.env` và thiết lập các giá trị (đặc biệt `JWT_SECRET` bắt buộc có độ dài tối thiểu **32 ký tự** để thuật toán HMAC-SHA256 khởi động hợp lệ):

```dotenv
# 1. Khóa bí mật ký/xác thực JWT (BẮT BUỘC >= 32 ký tự)
JWT_SECRET=<replace-with-random-secret-key-at-least-32-characters-long>

# 2. Thông tin xác thực PostgreSQL (Database-per-Service)
DB_USERNAME=sports
DB_PASSWORD=<replace-with-local-postgres-password>

# 3. Thông tin xác thực RabbitMQ Broker
RABBITMQ_USERNAME=guest
RABBITMQ_PASSWORD=<replace-with-rabbitmq-password>

# 4. Danh sách Origin được phép gọi API Gateway (không dùng wildcard '*')
CORS_ALLOWED_ORIGINS=http://localhost:8080

# 5. Tự động tạo 6 tài khoản Demo khi khởi động auth-service (admin, organizer1, referee1, manager1, user1)
APP_DEMO_SEED_USERS=true
APP_DEMO_ENABLED=false
```

> **Lưu ý bảo mật:** File `.env` đã được khai báo trong `.gitignore`. Tuyệt đối không commit file `.env` chứa khóa thật lên Git repository.

---

## 3. Quy trình Đóng gói JAR và Build Docker Image

Do các `Dockerfile` của 10 module sử dụng chỉ thị `COPY --chown=spring:spring <service>/target/*.jar app.jar` để tận dụng bộ nhớ đệm Maven trên máy host và giảm thời gian build, **bắt buộc đóng gói Maven trước khi build Docker Image trên máy mới**.

### Bước 1: Biên dịch và đóng gói toàn bộ 10 Microservices ra file JAR

- **Chạy kèm toàn bộ 99 Unit/Integration Tests:**
  ```powershell
  .\mvnw.cmd clean test package
  ```
- **Hoặc đóng gói nhanh (bỏ qua bước chạy unit test):**
  ```powershell
  .\mvnw.cmd clean package -DskipTests
  ```

Sau khi lệnh hoàn tất (`BUILD SUCCESS`), kiểm tra mỗi thư mục `<service>/target/` đã có file `<service>-0.0.1-SNAPSHOT.jar`.

### Bước 2: Kiểm tra cú pháp cấu hình Docker Compose

```powershell
docker compose config
```

### Bước 3: Build toàn bộ Docker Images

```powershell
docker compose build
```

---

## 4. Khởi động Toàn bộ Hệ thống bằng Docker Compose

### 4.1. Khởi động bằng một lệnh duy nhất
Tại thư mục gốc của repository (nơi chứa `docker-compose.yml`), chạy lệnh:

```powershell
docker compose up -d --build
```

Docker Compose sẽ tự động thực hiện theo đúng thứ tự phụ thuộc (`depends_on` + `condition: service_healthy`):
1. Tạo mạng cầu nối `sports-net` và Docker named volume `postgres_data`.
2. Khởi động `postgres-db` (`sports-postgres`) và thực thi `docker/init-multiple-dbs.sql` để tạo 8 cơ sở dữ liệu độc lập (`auth_db`, `tournament_db`, `team_db`, `athlete_db`, `match_db`, `result_db`, `ranking_db`, `notification_db`).
3. Khởi động `rabbitmq` (`sports-rabbitmq`) và `service-registry` (`sports-service-registry` tại cổng `8761`).
4. Sau khi `postgres-db`, `rabbitmq` và `service-registry` đạt trạng thái `healthy`, đồng loạt khởi động 9 container dịch vụ nghiệp vụ (trong đó `tournament-service` chạy 2 instance ở cổng `8081` và `8091`) cùng `api-gateway` (`8080`).

### 4.2. Kiểm tra trạng thái các Container

```powershell
docker compose ps
```

Tất cả 13 containers phải ở trạng thái `Up (healthy)`.

### 4.3. (Tùy chọn) Nạp bộ dữ liệu mẫu giải đấu thể thao

```powershell
python seed_all_soa_data.py
# Hoặc trên Windows:
.\khoi_dong_du_lieu.bat
```

---

## 5. Kiểm tra Eureka Service Registry

1. **Qua trình duyệt Web (Eureka Dashboard):**
   - Mở địa chỉ: `http://localhost:8761`
   - Kiểm tra mục **Instances currently registered with Eureka**: phải hiển thị đầy đủ **9 ứng dụng** (`API-GATEWAY`, `AUTH-SERVICE`, `TOURNAMENT-SERVICE`, `TEAM-SERVICE`, `ATHLETE-SERVICE`, `MATCH-SERVICE`, `RESULT-SERVICE`, `RANKING-SERVICE`, `NOTIFICATION-SERVICE`), trong đó `TOURNAMENT-SERVICE` có **2 instances** (`tournament-service:8081` và `tournament-service:8091`) ở trạng thái `UP`.

2. **Qua REST API của Eureka Server (PowerShell / curl):**
   ```powershell
   Invoke-RestMethod -Uri "http://localhost:8761/eureka/apps" -Headers @{ Accept = "application/json" } |
       Select-Object -ExpandProperty applications |
       Select-Object -ExpandProperty application |
       ForEach-Object {
           $instances = ($_.instance | ForEach-Object { "$($_.instanceId) [$($_.status)]" }) -join ", "
           "{0,-22} -> {1}" -f $_.name, $instances
       }
   ```

3. **Qua API Gateway Discovery Route Endpoint:**
   ```powershell
   Invoke-RestMethod -Uri "http://localhost:8080/api/v1/gateway/routes"
   ```

---

## 6. Kiểm tra Sức khỏe Dịch vụ với Spring Boot Actuator

Toàn bộ 10 module (11 container ứng dụng) đều được tích hợp `spring-boot-starter-actuator` và cấu hình mở duy nhất `health,info` với `show-details=never`.

### Kiểm tra từng dịch vụ bằng PowerShell:

```powershell
$endpoints = @(
    @{ Name = "service-registry";      Url = "http://localhost:8761/actuator/health" },
    @{ Name = "api-gateway";           Url = "http://localhost:8080/actuator/health" },
    @{ Name = "tournament-service-1";  Url = "http://localhost:8081/actuator/health" },
    @{ Name = "tournament-service-2";  Url = "http://localhost:8091/actuator/health" },
    @{ Name = "match-service";         Url = "http://localhost:8082/actuator/health" },
    @{ Name = "auth-service";          Url = "http://localhost:8083/actuator/health" },
    @{ Name = "notification-service";  Url = "http://localhost:8084/actuator/health" },
    @{ Name = "team-service";          Url = "http://localhost:8085/actuator/health" },
    @{ Name = "athlete-service";       Url = "http://localhost:8086/actuator/health" },
    @{ Name = "result-service";        Url = "http://localhost:8087/actuator/health" },
    @{ Name = "ranking-service";       Url = "http://localhost:8088/actuator/health" }
)

foreach ($ep in $endpoints) {
    $resp = Invoke-WebRequest -Uri $ep.Url -UseBasicParsing
    Write-Host ("{0,-22} | HTTP {1} | Body: {2}" -f $ep.Name, $resp.StatusCode, $resp.Content)
}
```

Kết quả chuẩn khi tất cả dịch vụ khỏe mạnh:
```json
{"status":"UP"}
```

---

## 7. Kiểm tra API Nghiệp vụ & Giao tiếp Consumer $\rightarrow$ Provider

### 7.1. Kiểm tra cân bằng tải từ `Match Service` sang 2 Instance `Tournament Service`
```powershell
1..6 | ForEach-Object {
    $res = Invoke-RestMethod -Uri "http://localhost:8082/api/v1/matches/discovery/tournament-instance"
    "Request #$_ -> Handled by: $($res.providerInstance.instanceId) (Port: $($res.providerInstance.instancePort))"
}
```

### 7.2. Kiểm tra luồng Đăng nhập $\rightarrow$ Tạo Giải đấu $\rightarrow$ Tạo Trận đấu (Consumer gọi Provider)
```powershell
# 1. Đăng nhập tài khoản Ban tổ chức (ROLE_ORGANIZER)
$login = Invoke-RestMethod -Uri "http://localhost:8080/api/v1/auth/login" -Method Post -ContentType "application/json" -Body '{"username":"organizer1","password":"organizer123"}'
$headers = @{ Authorization = "Bearer $($login.accessToken)" }

# 2. Tra cứu danh sách giải đấu qua API Gateway
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/tournaments" -Method Get

# 3. Kiểm tra trường hợp tạo trận đấu với Tournament ID không tồn tại (999999)
# Kết quả mong đợi: HTTP 400 Bad Request ("Tournament does not exist with id: 999999")
Invoke-WebRequest -Uri "http://localhost:8082/api/v1/matches" -Method Post -Headers $headers -ContentType "application/json" -Body '{"tournamentId":999999,"competitionId":1,"round":"Test","participant1Id":1,"participant2Id":2,"status":"SCHEDULED"}'
```

---

## 8. Quản lý và Theo dõi Log (Log Management)

Docker Compose thu thập toàn bộ luồng `stdout`/`stderr` (SLF4J / Logback) của từng container:

```powershell
# 1. Xem log của toàn bộ hệ thống (100 dòng gần nhất)
docker compose logs --tail=100

# 2. Theo dõi log thời gian thực (real-time) của Consumer (match-service)
docker compose logs -f match-service

# 3. Theo dõi log của cả 2 instance Provider (tournament-service & tournament-service-2)
docker compose logs -f tournament-service tournament-service-2

# 4. Xem log của Eureka Server và PostgreSQL
docker compose logs --tail=50 service-registry postgres-db

# 5. Lọc các dòng log ghi nhận Service Discovery hoặc lỗi trong match-service
docker compose logs match-service | Select-String -Pattern "SERVICE DISCOVERY|Exception|ERROR|WARN"
```

---

## 9. Vận hành: Dừng, Khởi động lại Từng Dịch vụ và Tắt Hệ thống

### 9.1. Dừng và khởi động lại một dịch vụ đơn lẻ (Kiểm thử Failover & Recovery)

```powershell
# Dừng Instance 1 của Tournament Service (:8081) -> Instance 2 (:8091) vẫn tiếp tục phục vụ
docker compose stop tournament-service

# Dừng toàn bộ cả 2 Instance của Tournament Service -> Match Service trả về HTTP 503 có kiểm soát
docker compose stop tournament-service tournament-service-2

# Khởi động lại cả 2 Instance của Tournament Service
docker compose start tournament-service tournament-service-2

# Hoặc restart nhanh một dịch vụ bất kỳ
docker compose restart match-service
```

### 9.2. Khởi động lại container Cơ sở dữ liệu (Kiểm thử bảo toàn dữ liệu)

```powershell
docker compose restart postgres-db
```

### 9.3. Dừng và khởi động lại toàn bộ hệ thống (Bảo toàn Volume dữ liệu)

```powershell
# Dừng và xóa các container nhưng GIỮ NGUYÊN Docker Volume (postgres_data)
docker compose down

# Khởi động lại toàn bộ hệ thống (dữ liệu cũ trong postgres_data vẫn còn nguyên)
docker compose up -d
```

> **CẢNH BÁO QUAN TRỌNG:**  
> **KHÔNG** sử dụng lệnh `docker compose down -v` khi muốn bảo toàn dữ liệu, bởi cờ `-v` (`--volumes`) sẽ xóa sạch named volume `postgres_data` chứa dữ liệu của 8 cơ sở dữ liệu PostgreSQL.

---

## 10. Kiểm tra Dữ liệu Trực tiếp trong PostgreSQL Container

```powershell
# 1. Liệt kê 8 cơ sở dữ liệu thuộc quyền sở hữu của 8 Microservices
docker exec sports-postgres psql -U sports -d postgres -c "\l"

# 2. Kiểm tra dữ liệu bảng tournaments trong tournament_db
docker exec sports-postgres psql -U sports -d tournament_db -c "SELECT id, name, status, organizer_username FROM tournaments ORDER BY id;"

# 3. Kiểm tra dữ liệu bảng matches trong match_db
docker exec sports-postgres psql -U sports -d match_db -c "SELECT id, tournament_id, competition_id, round, participant1, participant2, status FROM matches ORDER BY id;"
```

---

## 11. Các Lỗi Thường Gặp và Cách Khắc Phục (Troubleshooting)

| STT | Triệu chứng lỗi | Nguyên nhân | Cách khắc phục |
| :-: |---|---|---|
| **1** | `COPY failed: no source files were specified` khi chạy `docker compose build` | Chưa chạy Maven để đóng gói file `.jar` trong thư mục `<service>/target/` trước khi build Docker image. | Chạy `.\mvnw.cmd clean package -DskipTests` tại thư mục gốc rồi chạy lại `docker compose up -d --build`. |
| **2** | Service dừng ngay khi khởi động kèm log `JWT_SECRET must be configured and at least 32 bytes` | Chưa tạo file `.env` hoặc biến `JWT_SECRET` ngắn hơn 32 ký tự. | Copy `.env.example` sang `.env` và đặt chuỗi `JWT_SECRET` dài tối thiểu 32 ký tự. |
| **3** | Container báo lỗi `Connection refused: localhost/127.0.0.1:8761` hoặc `:5432` | Cấu hình nhầm `localhost` để gọi giữa các container trong Docker. | Trong Docker Compose phải dùng tên DNS của service trên mạng `sports-net`: `http://service-registry:8761/eureka/`, `postgres-db:5432`, `rabbitmq:5672`. |
| **4** | `Bind for 0.0.0.0:5432 failed: port is already allocated` (hoặc cổng `8080`–`8091`) | Có tiến trình PostgreSQL local hoặc container cũ đang chiếm cổng trên máy host. | Dừng tiến trình chiếm cổng hoặc kiểm tra bằng `docker ps -a` / `netstat -ano \| findstr :5432`. |
| **5** | Vừa khởi động lại `tournament-service` nhưng gọi ngay lập tức vẫn nhận `503 Service Unavailable` | Độ trễ tự nhiên của chu kỳ đăng ký Eureka Heartbeat (`5s`) và bộ nhớ đệm `Spring Cloud LoadBalancer` (`cache.ttl=3s`). | Đợi khoảng `5–10 giây` để instance mới hoàn tất đăng ký `UP` trên Eureka và Consumer cập nhật danh bạ. |
| **6** | Mất toàn bộ dữ liệu sau khi tắt hệ thống | Người vận hành chạy nhầm lệnh `docker compose down -v` làm xóa named volume `postgres_data`. | Chỉ sử dụng `docker compose stop` hoặc `docker compose down` (không có `-v`). |
