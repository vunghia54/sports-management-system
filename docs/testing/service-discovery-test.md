# BÁO CÁO KIỂM THỬ SERVICE REGISTRY, CÂN BẰNG TẢI & CHỊU LỖI (SERVICE DISCOVERY TEST — MỤC 2.3)

**Phạm vi đánh giá:** Barem mục `2.3` (1,5 điểm) — Triển khai Netflix Eureka Server, đăng ký dịch vụ tự động, gọi Provider qua Service ID kết hợp cân bằng tải 2 instance và kiểm thử Failover / tự phục hồi.  
**Bộ kiểm thử & Minh chứng:**
- Collection Postman: [`../../postman/service-discovery-tests.json`](../../postman/service-discovery-tests.json) -> kết quả Newman [`../evidence/test-results/service-discovery-th7-newman.json`](../evidence/test-results/service-discovery-th7-newman.json) (**`28/28` requests, `32/32` assertions PASSED**).
- Kịch bản tự động trên Docker Compose (`SPORT01`, `DEP03`, `DEP04`): [`../evidence/test-results/sport01-loadbalancing-failover.json`](../evidence/test-results/sport01-loadbalancing-failover.json).

---

## 1. Minh chứng đăng ký dịch vụ trên Eureka Server (`:8761`)

![Giao diện quản trị Eureka Server Dashboard hiển thị toàn bộ Microservices ở trạng thái UP](../evidence/test-results/dep01-eureka-dashboard.png)

> **Giải thích & phân tích ảnh chụp Eureka Dashboard (`dep01-eureka-dashboard.png`):**
> - Máy chủ `service-registry` chạy độc lập tại cổng `8761` với cấu hình `register-with-eureka=false` và `fetch-registry=false` (không tự đăng ký chính mình thành dịch vụ nghiệp vụ).
> - Toàn bộ **9 ứng dụng** (`API-GATEWAY`, `ATHLETE-SERVICE`, `AUTH-SERVICE`, `MATCH-SERVICE`, `NOTIFICATION-SERVICE`, `RANKING-SERVICE`, `RESULT-SERVICE`, `TEAM-SERVICE`, `TOURNAMENT-SERVICE`) đều tự động đăng ký với trạng thái **`UP`**.
> - Riêng `TOURNAMENT-SERVICE` hiển thị **`UP (2)`** gồm đúng 2 instance chạy song song từ cùng một codebase nhưng khác cổng và định danh: `tournament-service:8081` và `tournament-service:8091`, cùng chia sẻ cơ sở dữ liệu `tournament_db`.

---

## 2. Cơ chế Khám phá Dịch vụ (Service Discovery) không hardcode IP/Port

![Sơ đồ tuần tự đăng ký Heartbeat và cân bằng tải Round-Robin qua Eureka](../evidence/screenshots/discovery-flow.png)

> **Phân tích kỹ thuật từ mã nguồn thực tế:**
> - Trong `source-code/match-service/src/main/resources/application.properties` và `docker-compose.yml`, địa chỉ Provider được cấu hình bằng tên logic `SERVICES_TOURNAMENT_URL=http://tournament-service` (hoàn toàn không chứa địa chỉ IP hay cổng vật lý `8081`/`8091`).
> - Bean `@LoadBalanced RestClient.Builder` trong `RestClientConfig.java` kích hoạt `Spring Cloud LoadBalancer`: mỗi khi `TournamentClient` gọi `http://tournament-service/api/v1/tournaments/{id}`, bộ cân bằng tải tra cứu danh bạ cục bộ lấy từ Eureka (cập nhật mỗi `3s`) và xoay vòng tuần tự (`RoundRobinLoadBalancer`) giữa các instance đang `UP`.

---

## 3. Bảng kết quả kiểm thử Service Discovery, Load Balancing & Failover

| Mã TC | Kịch bản kiểm thử | Thao tác thực nghiệm | Kết quả kỳ vọng | Kết quả thực tế ghi nhận | Trạng thái |
| :-: |---|---|---|---| :-: |
| **SD-01** | Đăng ký tự động toàn hệ thống vào Eureka | Khởi chạy cụm Docker Compose, truy vấn `GET http://localhost:8761/eureka/apps` | Đủ 9 ứng dụng `UP`; `TOURNAMENT-SERVICE` có `2` instance `UP` | `9` Application `UP` (`10` instance tổng cộng), `tournament-service:8081` và `:8091` đều `UP` | **PASS** |
| **SD-02** | Consumer gọi Provider bằng Service ID | Gửi `POST /api/v1/matches` qua `match-service` | Không dùng IP/port tĩnh, tạo trận `201 Created`, có header `X-Tournament-Provider-Instance` | `201 Created`, header phản hồi ghi nhận instance thực tế đã xử lý | **PASS** |
| **SD-03** | Cân bằng tải Round-Robin qua 2 instance (`SPORT01`) | Gửi liên tiếp **20 request** tới `GET /api/v1/matches/discovery/tournament-instance` | Phân phối đều cho 2 instance `:8081` và `:8091` | `{"tournament-service:8081": 10, "tournament-service:8091": 10}` (đạt tỷ lệ chuẩn **50% – 50%**) | **PASS** |
| **SD-04** | Chịu lỗi khi dừng 1 instance Provider (Failover) | Chạy `docker compose stop tournament-service` (dừng `:8081`), đợi Eureka eviction rồi gửi tiếp **10 request** | Hệ thống không gián đoạn; `100%` lưu lượng tự chuyển sang `:8091` | **`10/10` request trả `200 OK`** qua `tournament-service:8091` (`0` request lỗi) | **PASS** |
| **SD-05** | Dừng toàn bộ cả 2 instance Provider (`DEP03`) | Chạy tiếp `docker compose stop tournament-service-2` (không còn instance nào `UP`), gọi Consumer | Consumer không treo vô hạn, trả `503 Service Unavailable` kèm thông báo chuẩn | Trả `503 Service Unavailable` sau tối đa giới hạn timeout/retry, ghi log `WARN` rõ nguyên nhân | **PASS** |
| **SD-06** | Khởi động lại Provider & tự phục hồi (`DEP04`) | Chạy `docker compose start tournament-service tournament-service-2` (**không** khởi động lại `match-service`) | Provider tự gửi Heartbeat đăng ký lại lên Eureka; Consumer tự gọi lại thành công | Cả 2 container đạt `healthy` sau `~16–24s`, tự lên lại `UP (2)` trên Eureka, Consumer trả `200 OK` ngay | **PASS** |

---

## 4. Dữ liệu JSON thực tế từ bài kiểm thử `SPORT01` (`sport01-loadbalancing-failover.json`)

```json
{
  "loadBalancing20Requests": {
    "tournament-service:8091": 10,
    "tournament-service:8081": 10
  },
  "failoverAfterStopping8081": {
    "totalRequests": 10,
    "handledBy8091": 10,
    "failedRequests": 0
  },
  "recoveredTwoInstancesSeconds": 16.9
}
```

> **Nhận xét về khoảng trễ cập nhật danh bạ (Registry Propagation Delay):**
> Thực nghiệm cho thấy từ lúc container `tournament-service` dừng đột ngột đến khi Eureka loại bỏ hoàn toàn lease hết hạn (`lease-expiration-duration-in-seconds=10`, `eviction-interval-timer-in-ms=3000`) và bộ đệm của `Spring Cloud LoadBalancer` làm mới (`3s`) tồn tại khoảng trễ ngắn vài giây. Để giảm thiểu lỗi cho các request rơi đúng vào cửa sổ vài giây này, nhóm đã cấu hình cơ chế thử lại tối đa 2 lần trong `TournamentClient` kết hợp `connectTimeout = 2000ms` giúp tự động nhảy sang instance còn sống ngay lập tức.
