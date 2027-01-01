# MediCare — Clinic Management & Online Appointment System

**MediCare** là hệ thống quản lý phòng khám đa khoa và đặt lịch khám trực tuyến theo kiến trúc **Monolith (Spring Boot + ReactJS/Vite + MySQL 8.0)**, hỗ trợ 4 vai trò nghiệp vụ (**Patient**, **Doctor**, **Receptionist**, **Admin**), quy trình đặt cọc giữ chỗ tích hợp **VNPAY Sandbox** (xác minh IPN phía backend), **Google Sign-In**, khôi phục mật khẩu bằng **Email OTP (Gmail SMTP)** và trợ lý tra cứu **Gemini AI Assistant**.

---

## 1. Công nghệ sử dụng (Tech Stack)

| Tầng | Công nghệ |
|---|---|
| **Backend** | Java 17, Spring Boot 3.3, Spring Security, JWT (HMAC-SHA256 + `token_version`), Spring Data JPA / Hibernate (`ddl-auto=validate`), Spring Mail, Maven |
| **Database** | MySQL 8.0 (InnoDB, UTC storage, nghiệp vụ `Asia/Ho_Chi_Minh`, Optimistic Locking + Unique Active Slot Constraint) |
| **Frontend** | React 19, Vite 8, React Router 7, Tailwind CSS 3, Axios, `@react-oauth/google` |
| **Tích hợp** | VNPAY Sandbox (HMAC-SHA512 Checkout & IPN), Google OAuth ID Token (`NimbusJwtDecoder`), Gmail SMTP (OTP HMAC-SHA256), Google Gemini API |
| **Kiểm thử & Công cụ** | JUnit 5, Spring Boot Test, Isolated MySQL Integration Tests, Playwright E2E, ESLint, Node.js Edge/IPN Security Proxies |

---

## 2. Chức năng theo 4 vai trò

- **Bệnh nhân (`PATIENT`):**
  - Đăng ký, đăng nhập mật khẩu, **Google Sign-In** (kèm server-issued nonce), quên mật khẩu qua **Email OTP** (6 số, hiệu lực 5 phút, HMAC-SHA256, giới hạn số lần nhập sai & cooldown).
  - Quản lý hồ sơ cá nhân, tìm kiếm bác sĩ và chuyên khoa, xem lịch làm việc trống theo slot.
  - Đặt lịch khám có giữ chỗ đặt cọc **50.000 VND** (giữ slot 15 phút, đặt trước tối thiểu 150 phút, đổi lịch đã đặt cọc trước tối thiểu 135 phút).
  - Thanh toán đặt cọc qua **VNPAY Sandbox**, theo dõi trạng thái xác minh từ backend, xem lịch sử khám, hủy/đổi lịch theo chính sách hiện có, nhận thông báo và tra cứu với **Gemini AI Assistant**.
- **Bác sĩ (`DOCTOR`):**
  - Dashboard bác sĩ, quản lý hồ sơ bác sĩ, thiết lập lịch làm việc & ngày nghỉ.
  - Theo dõi lịch hẹn, xác nhận hoặc từ chối lịch khám.
  - Quản lý hàng đợi khám theo ngày, gọi lượt và hoàn tất khám.
- **Lễ tân (`RECEPTIONIST`):**
  - Dashboard lễ tân, theo dõi danh sách lịch khám trong ngày.
  - Check-in bệnh nhân, cấp số thứ tự và phối hợp quản lý hàng đợi với bác sĩ.
- **Quản trị viên (`ADMIN`):**
  - Dashboard tổng quan, quản lý tài khoản bác sĩ và lịch khám toàn phòng khám.
  - Tra cứu khoản đặt cọc, `payment_attempt`, `receipt`, yêu cầu hoàn tiền (`refund`) và chuỗi lịch sử sự kiện thanh toán (`deposit_payment_events`).

---

## 3. Kiến trúc hệ thống

```mermaid
flowchart LR
    U[Browser / Mobile] --> FE[React + Vite SPA]
    FE -->|REST API + JWT| BE[Spring Boot Monolith]
    BE --> DB[(MySQL 8.0)]
    BE --> SMTP[Gmail SMTP / OTP]
    BE --> GOOGLE[Google JWKS / OAuth]
    BE --> GEMINI[Gemini API]
    BE -->|Signed Checkout URL| VNPAY[VNPAY Sandbox]
    VNPAY -->|GET IPN Callback| PROXY[IPN Edge Proxy]
    PROXY -->|GET /api/payments/vnpay/ipn| BE
```

---

## 4. Sơ đồ dữ liệu (ERD theo Schema MySQL thực tế)

```mermaid
erDiagram
    users ||--o| patients : "1:1"
    users ||--o| doctors : "1:1"
    users ||--o{ notifications : "receives"
    users ||--o{ password_reset_otp : "requests"
    specialties ||--o{ doctors : "categorizes"

    doctors ||--o{ schedules : "defines"
    doctors ||--o{ doctor_schedules : "configures"
    doctors ||--o{ schedule_exceptions : "overrides"
    doctors ||--o{ days_off : "takes"
    doctors ||--o{ slots : "generates"
    schedules ||--o{ slots : "produces"

    patients ||--o{ appointments : "books"
    doctors ||--o{ appointments : "handles"
    slots ||--o{ appointments : "reserved_by"
    appointments ||--o{ appointment_status_history : "logs"

    appointments ||--o| visits : "checks_in"
    visits ||--o| queue_tickets : "issues"
    doctors ||--o{ queue_daily_counters : "counts"

    appointments ||--o| deposit_payments : "requires"
    deposit_payments ||--o{ deposit_payment_attempts : "tracks"
    deposit_payments ||--o{ deposit_payment_events : "audits"
    deposit_payment_attempts ||--o{ deposit_receipts : "verifies"
    deposit_receipts ||--o| deposit_refunds : "refunds"
```

*(Ngoài các bảng quan hệ chính trên, schema còn có `booking_idempotency` chống trùng request đặt lịch và `notification_outbox` cho hàng đợi thông báo.)*

---

## 5. Luồng đặt lịch & Thanh toán đặt cọc VNPAY (IPN)

### 5.1. Luồng đặt lịch & giữ chỗ

```mermaid
flowchart TD
    A[Patient chọn bác sĩ & slot] --> B[Backend trả Deposit Quote 50.000 VND]
    B --> C[Tạo Appointment PENDING_PAYMENT + Giữ slot 15 phút]
    C --> D{Thanh toán trong 15 phút?}
    D -->|Hết hạn| E[Scheduler giải phóng slot -> EXPIRED]
    D -->|Thanh toán VNPAY| F[Backend xác minh IPN HMAC-SHA512]
    F --> G[Ghi DepositReceipt APPLIED duy nhất]
    G --> H[Appointment chuyển PENDING_PAYMENT -> PENDING]
    H --> I[Bác sĩ xác nhận -> CONFIRMED -> Check-in -> Hoàn tất]
```

### 5.2. Trình tự thanh toán VNPAY & Xác minh IPN

```mermaid
sequenceDiagram
    participant P as Patient Browser
    participant BE as Spring Boot Backend
    participant DB as MySQL 8.0
    participant VN as VNPAY Sandbox

    P->>BE: POST /api/patient/appointments (Idempotency-Key)
    BE->>DB: Lock slot + Create PENDING_PAYMENT & DepositPayment (HOLD_CREATED)
    BE-->>P: Appointment + Deposit Hold (15m)
    P->>BE: POST /api/patient/appointments/{id}/deposit/checkout
    BE->>DB: Create DepositPaymentAttempt (ATTEMPT_CREATED)
    BE-->>P: Signed VNPAY Checkout URL (HMAC-SHA512)
    P->>VN: Thanh toán trên cổng VNPAY Sandbox
    VN->>BE: GET /api/payments/vnpay/ipn (Signed Params)
    BE->>BE: Verify HMAC-SHA512, TmnCode, Amount, TxnRef
    BE->>DB: Idempotent insert DepositReceipt (APPLIED) + Deposit PAID + Appointment PENDING
    BE-->>VN: RspCode=00
    VN-->>P: Browser Redirect (/patient/payment/return)
    P->>BE: GET trạng thái thực từ Backend (không tin query trên trình duyệt)
    BE-->>P: Trạng thái thanh toán chính thức
```

---

## 6. Giao diện ứng dụng (Phase 6A Final UI/UX Polish)

| Trang chủ | Danh sách bác sĩ |
|---|---|
| ![Trang chủ](docs/screenshots/home.png) | ![Danh sách bác sĩ](docs/screenshots/doctors.png) |

| Đặt lịch khám | Thanh toán đặt cọc |
|---|---|
| ![Đặt lịch khám](docs/screenshots/booking.png) | ![Thanh toán đặt cọc](docs/screenshots/payment.png) |

| Hàng đợi bác sĩ | Dashboard lễ tân |
|---|---|
| ![Hàng đợi bác sĩ](docs/screenshots/doctor-queue.png) | ![Dashboard lễ tân](docs/screenshots/reception.png) |

| Quản trị Admin | Tra cứu biên lai đặt cọc |
|---|---|
| ![Quản trị Admin](docs/screenshots/admin.png) | ![Tra cứu biên lai đặt cọc](docs/screenshots/receipt.png) |

---

## 7. Hướng dẫn cài đặt & Chạy dự án

### Yêu cầu môi trường
- **JDK 17**
- **Maven 3.9+** (hoặc dùng `./mvnw` / `mvnw.cmd`)
- **MySQL 8.0**
- **Node.js 20+** (Node 24.24+ nếu chạy các proxy trong `tools/`)

### Bước 1: Tạo Database & Áp dụng Migration
1. Tạo schema:
   ```sql
   CREATE DATABASE medicare CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   ```
2. Áp dụng các script SQL trong `db/manual/` theo đúng thứ tự ngày/phiên bản (`V20261212_01` đến `V20261226_04`). Xem chi tiết kiểm tra trước/sau và kế hoạch backup/rollback tại [docs/MIGRATION_AND_ROLLBACK_PLAN.md](docs/MIGRATION_AND_ROLLBACK_PLAN.md) và [docs/DEPOSIT_PHASE5_RUNBOOK.md](docs/DEPOSIT_PHASE5_RUNBOOK.md).

### Bước 2: Cấu hình biến môi trường
- Sao chép [.env.example](.env.example) (cho Backend) và [medicare-frontend/.env.example](medicare-frontend/.env.example) (cho Frontend), sau đó nạp giá trị cục bộ của bạn vào shell hoặc file `.env` (không commit secret vào Git).
- Các biến tích hợp chính:
  - **Database & Auth:** `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`
  - **Google Sign-In:** `GOOGLE_CLIENT_ID` (backend runtime) và `VITE_GOOGLE_CLIENT_ID` (frontend build time)
  - **Gmail SMTP / OTP:** `MAIL_USERNAME`, `MAIL_PASSWORD`
  - **Gemini AI:** `GEMINI_API_KEY` (tùy chọn `GEMINI_FILE_SEARCH_STORE`, `GEMINI_MODEL`)
  - **VNPAY Sandbox:** `MEDICARE_DEPOSIT_ENABLED`, `VNPAY_MERCHANT_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAYMENT_URL`, `VNPAY_RETURN_URL`, `VNPAY_IPN_URL`
  - **Outbound Workers (giữ OFF mặc định):** `VNPAY_RECONCILIATION_ENABLED=false`, `VNPAY_REFUND_WORKER_ENABLED=false`

### Bước 3: Chạy Backend
```powershell
mvn.cmd spring-boot:run
# Hoặc build JAR production:
mvn.cmd -DskipTests package
java -Duser.timezone=Asia/Ho_Chi_Minh -jar target/medicare-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

### Bước 4: Chạy Frontend
```powershell
cd medicare-frontend
npm install
npm run dev       # Development: http://localhost:5173
npm run build     # Production build: medicare-frontend/dist
```

---

## 8. Kết quả kiểm thử & Giới hạn nghiệm thu

### Kết quả kiểm thử tự động (Verified)
- **Backend (JUnit 5 + Isolated MySQL 8.0):** **424 / 424 PASS** (`0` fail, `0` skipped) — gồm `371` ca legacy/business/security/concurrency + `52` ca Deposit Core & VNPAY + `1` ca Upgrade & Legacy PAYOS preservation (`DepositUpgradeMySqlTest`).
- **Frontend (Playwright E2E + ESLint):** **23 / 23 PASS** (`0` fail, `0` skipped), ESLint PASS, Vite production build PASS.
- **Responsive UI/UX Verification:** **126 / 126 checks** trên 21 màn hình tại 6 viewport (`360`, `390`, `768`, `1024`, `1440`, `1920 px`).
- **VNPAY Edge/IPN Proxy Unit Tests (`tools/`):** **10 / 10 PASS**.
- **Backup & Restore Rehearsal (Isolated MySQL):** **PASS** (khớp 23/23 bảng và dữ liệu legacy PAYOS).

### Trạng thái nghiệm thu tích hợp bên ngoài (Trung thực)
| Tích hợp | Trạng thái | Ghi chú |
|---|---|---|
| **VNPAY Sandbox PAY (E2E thực tế)** | **PASS** | Nghiệm thu thực tế ngày `29/12/2026` (Appointment `#431`, Deposit `#418`, Attempt `#345`, Receipt `#346`, `50.000 VND`, IPN xác minh thành công, không dùng tiền thật). |
| **VNPAY QueryDr & Refund** | **Chưa nghiệm thu external** | Đã triển khai backend và kiểm thử nội bộ bằng mock/fixture HTTP. Chủ dự án chủ động dừng nghiệm thu external; giữ 2 outbound workers **OFF**. |
| **VNPAY Live (Production)** | **Không nghiệm thu** | Dự án cá nhân/portfolio, không thực hiện giao dịch tiền thật. |
| **Google Sign-In / Gmail SMTP / Gemini AI** | **Fixture & Unit/E2E PASS** | Đầy đủ mã nguồn và kiểm thử fixture; hoạt động trực tiếp khi nạp credentials hợp lệ tại môi trường local/demo. |

### Cách chạy test
```powershell
# Backend unit & legacy tests (với datasource test cô lập)
mvn.cmd -Dtest="*,!Deposit*,!Vnpay*" test

# Backend Deposit Core, VNPAY & Upgrade MySQL tests (cần MySQL test cô lập)
mvn.cmd -Dtest=DepositUpgradeMySqlTest test
mvn.cmd -Dtest=DepositCoreMySqlTest,DepositHoldServiceTest,VnpayGatewayContractTest,VnpaySandboxMySqlTest test

# Frontend lint & Playwright E2E
cd medicare-frontend
npm run lint
npx playwright test

# VNPAY Proxy unit tests
node --test tools/vnpay-ipn-proxy.test.mjs tools/vnpay-web-qa-proxy.test.mjs
```

---

## 9. Các quyết định bảo mật & toàn vẹn dữ liệu chính

1. **Backend là nguồn sự thật duy nhất cho thanh toán:** Không tin query parameters trên browser return URL; trạng thái `PAID` chỉ được ghi nhận qua IPN đã xác minh chữ ký **HMAC-SHA512**, kiểm tra đúng `vnp_TmnCode`, số tiền (`amount_vnd`) và `vnp_TxnRef`.
2. **Chống ghi nhận trùng & chống trùng slot:** Kết hợp Idempotency Key (`booking_idempotency`), Optimistic Locking (`version`), generated column `active_slot_id` + unique index chống cấp trùng slot, và unique constraint trên `deposit_receipts` (`applied_deposit_id`) đảm bảo mỗi khoản đặt cọc chỉ có tối đa 1 biên lai `APPLIED`.
3. **Bảo vệ biên mạng Sandbox:** Không mở trực tiếp Spring Boot, MySQL, Swagger, Actuator hay Vite dev server ra Internet; IPN proxy chỉ chấp nhận đúng `GET /api/payments/vnpay/ipn`, gắn `Cache-Control: no-store` và `Referrer-Policy: no-referrer` (chi tiết tại [docs/DEPOSIT_PHASE5_SECURITY_GATE.md](docs/DEPOSIT_PHASE5_SECURITY_GATE.md)).
4. **Xác thực an toàn:** JWT gắn `token_version` hỗ trợ thu hồi phiên khi đổi/đặt lại mật khẩu; Google Sign-In xác minh chữ ký JWKS + server nonce chống replay; Email OTP lưu dạng băm HMAC-SHA256 có thời hạn và giới hạn thử sai.

---

*Dự án cá nhân được phát triển bởi **Phan Văn Sáng**.*
