# HỆ THỐNG QUẢN LÝ THI ĐẤU THỂ THAO THEO KIẾN TRÚC HƯỚNG DỊCH VỤ — BẢN NỘP CUỐI

- **Học phần:** Phát triển phần mềm hướng dịch vụ (2026)
- **Nhóm thực hiện:** Nhóm 12 — Vũ Trung Nghĩa (MSSV: `2024603532`)
- **Nội dung:** Tổng hợp Bài thực hành 1 → 10, báo cáo trình bày theo cấu trúc **Bài kiểm tra số 2**
- **Báo cáo chính:** [`docs/report.pdf`](docs/report.pdf) (bản gốc [`docs/report.md`](docs/report.md))

---

## 1. Cấu trúc thư mục (theo mục III.3.2 của đề Bài kiểm tra số 2)

```text
Nhom12/
├── source-code/                         # Mã nguồn + Dockerfile multi-stage
│   ├── service-registry/                # Eureka Server (:8761)
│   ├── api-gateway/                     # Gateway + giao diện SPA (:8080)
│   ├── auth-service/                    # BCrypt, JWT, 5 vai trò (:8083 → auth_db)
│   ├── tournament-service/              # Provider #1, chạy 2 instance (:8081, :8091 → tournament_db)
│   ├── team-service/                    # Đội tuyển (:8085 → team_db)
│   ├── athlete-service/                 # Vận động viên (:8086 → athlete_db)
│   ├── match-service/                   # Consumer chính, Circuit Breaker, Idempotency (:8082 → match_db)
│   ├── result-service/                  # Kết quả, đồng bộ bù (:8087 → result_db)
│   ├── ranking-service/                 # Provider #2 – bảng xếp hạng (:8088 → ranking_db)
│   ├── notification-service/            # Consumer RabbitMQ (:8084 → notification_db)
│   ├── framework-comparison/            # TH2: Consumer Node.js/Express
│   ├── test_th7_service_discovery.ps1   # TH7: chạy bằng JAR (cần mvnw package trước)
│   └── pom.xml, mvnw, mvnw.cmd
├── docker/                              # Tạo 8 DB, 8 user riêng, Prometheus/Grafana
├── data/seed-data.json                  # Dữ liệu mẫu
├── seed_all_soa_data.py                 # Nạp dữ liệu mẫu qua Gateway
├── docker-compose.yml                   # Toàn hệ thống: 13 container + db-init
├── .env.example                         # Biến môi trường mẫu (không chứa bí mật thật)
├── test_th8_deployment.ps1              # TH8: DEP01–DEP06, SPORT01–SPORT04
├── test_th9_th10_resilience.ps1         # TH9–10: 9 kịch bản lỗi/chậm/phục hồi
├── docs/
│   ├── report.pdf, report.md            # Báo cáo bản cuối
│   ├── architecture/                    # integration-architecture.png, deployment-architecture.png
│   ├── api/api-contract.md
│   ├── testing/                         # integration-test, service-discovery-test, operation-test, resilience-test
│   ├── evidence/                        # Ảnh, log, kết quả JSON (TH6–TH10)
│   └── thuc-hanh/                       # Hồ sơ chi tiết từng bài TH1–TH10
├── postman/                             # collection.json + bộ chi tiết TH1/3, TH5, TH6, TH7, TH9–10
└── README.md
```

---

## 2. Build và triển khai bằng Docker Compose

```powershell
Copy-Item .env.example .env
```

Mở `.env` và điền `JWT_SECRET` (≥ 32 ký tự), `DB_PASSWORD`. Muốn có sẵn tài khoản demo thì đặt `APP_DEMO_ENABLED=true`, `APP_DEMO_SEED_USERS=true`. Không nộp/chia sẻ file `.env`.

```powershell
docker compose up -d --build
```

```powershell
docker compose ps -a
```

Chờ tới khi 13 container `Up (healthy)` và `db-init` `Exited (0)`. Nạp dữ liệu mẫu (tùy chọn):

```powershell
python seed_all_soa_data.py
```

| Thành phần | Địa chỉ |
|---|---|
| Giao diện Web (qua Gateway) | `http://localhost:8080` — `admin/admin123`, `organizer1/organizer123`, `referee1/referee123`, `manager1/manager123`, `user1/user123` |
| Eureka Dashboard | `http://localhost:8761` |
| RabbitMQ Management | `http://localhost:15672` |
| Health check | `http://localhost:<port>/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` |

Dừng hệ thống, giữ dữ liệu trong volume:

```powershell
docker compose down
```

Consumer Express của TH2 (tùy chọn):

```powershell
docker compose --profile th2-demo up -d --build express-consumer
```

---

## 3. Chạy kiểm thử

```powershell
Push-Location source-code; .\mvnw.cmd test; Pop-Location
```

Kết quả chạy ngày 29/11/2026: **127/127 test PASS**.

```powershell
npx newman run postman/collection.json
```

```powershell
powershell -ExecutionPolicy Bypass -File .\test_th8_deployment.ps1
```

```powershell
powershell -ExecutionPolicy Bypass -File .\test_th9_th10_resilience.ps1
```

Script TH9–10 cần bật `APP_TEST_FAULT_INJECTION_ENABLED=true` trong `.env` để mô phỏng Provider chậm; mặc định tắt.

---

## 4. Đối chiếu barem Bài kiểm tra số 2

| Mục | Điểm | Vị trí trong gói nộp |
|---|:-:|---|
| Câu 1 — Lý thuyết | 2,0 | `docs/report.pdf` — Phần A |
| 2.1 — Kiến trúc | 1,0 | Phần B mục 2, `docs/architecture/*.png` |
| 2.2 — Tích hợp dịch vụ | 2,0 | Phần B mục 3, `source-code/match-service/.../client/TournamentClient.java`, `docs/api/api-contract.md`, `docs/testing/integration-test.md` |
| 2.3 — Service Registry | 1,5 | Phần B mục 4, `source-code/service-registry`, `docs/testing/service-discovery-test.md` |
| 2.4 — Container hóa | 2,0 | Phần B mục 5, `source-code/*/Dockerfile`, `docker-compose.yml`, `.env.example` |
| 2.5 — Vận hành, sự cố | 1,5 | Phần B mục 6, `docs/testing/operation-test.md`, `docs/testing/resilience-test.md`, `docs/evidence/` |
| Demo video | 40% | Phụ lục B của báo cáo (đối chiếu 8 nội dung mục III.3.3) |
| TH1–TH10 | — | Phụ lục A của báo cáo (ma trận đối chiếu) |
