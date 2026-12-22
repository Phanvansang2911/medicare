# MediCare - Hệ thống đặt lịch khám bệnh trực tuyến

## 📝 Giới thiệu
MediCare là đồ án xây dựng hệ thống đặt lịch khám bệnh cho phòng khám đa khoa. Hệ thống giúp bệnh nhân chủ động đặt lịch, giảm thời gian chờ đợi và giúp bác sĩ quản lý ca làm việc, lịch hẹn một cách dễ dàng.

## 🚀 Công nghệ sử dụng
*   **Backend:** Java 17, Spring Boot 3, Spring Security (JWT), Hibernate/JPA.
*   **Frontend:** ReactJS (Vite), Tailwind CSS, Axios, React Router.
*   **Database:** MySQL 8.
*   **Tính năng phụ:** Spring Mail (Gửi email qua Mailtrap).

## ✨ Chức năng chính
*   **Bệnh nhân:** Đăng ký/đăng nhập, kiểm tra triệu chứng (Symptom Checker), tìm bác sĩ, đặt/đổi/hủy lịch hẹn, xem lịch sử khám.
*   **Bác sĩ:** Quản lý ca làm việc linh hoạt (thêm/sửa/xóa), xem danh sách lịch hẹn, xác nhận, check-in, hoàn thành hoặc đánh dấu vắng mặt.
*   **Quản trị viên:** Quản lý tài khoản bác sĩ, xem báo cáo thống kê, quản lý toàn bộ lịch khám của phòng khám.
*   **Hệ thống:** Chống trùng lịch (Optimistic Locking + Unique Constraint), Máy trạng thái (State Machine), Gửi email thông báo tự động.

## 🛠️ Hướng dẫn cài đặt và chạy dự án

### 1. Chuẩn bị Database
*   Tạo database trong MySQL: `CREATE DATABASE medicare CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`
*   Cấu hình lại thông tin kết nối DB bằng biến môi trường.

### 2. Chạy Backend (Spring Boot)
*   Mở thư mục gốc bằng IntelliJ IDEA.
*   Đợi Maven tải dependencies.
*   Chạy file `MedicareApplication.java`.
*   Backend sẽ chạy ở cổng `http://localhost:8080`.

### 3. Chạy Frontend (ReactJS)
*   Mở Terminal, di chuyển vào thư mục `medicare-frontend`.
*   Cài đặt thư viện: `npm install`
*   Chạy dự án: `npm run dev`
*   Truy cập `http://localhost:5173`.

## 🔑 Tài khoản Test
*   **Quản trị viên (Admin):** `admin@medicare.local` / `admin12345`
*   **Bác sĩ:** `bacsi.test@gmail.com` / `12345678`
*   **Bệnh nhân:** `benhnhan1@gmail.com` / `12345678`

---
*Đồ án được thực hiện bởi Phan Văn Sáng.*

## Forgot Password and Gmail SMTP
### Features
- Email-based password recovery.
- Six-digit OTP valid for five minutes.
- HMAC-SHA256 protection for stored OTP values.
- OTP resend cooldown of 60 seconds.
- Maximum five failed OTP attempts per active OTP window.
- Email-based and IP-based rate limiting.
- Single-use reset token valid for ten minutes.
- BCrypt password hashing.
- JWT invalidation after successful password reset.
- Vietnamese password recovery interface.
- Real email delivery through Gmail SMTP.
Password recovery supports active local PATIENT and DOCTOR
accounts. Google-linked accounts, administrators, receptionists
and locked accounts are excluded.
### Database migrations
Back up the target database before applying migrations.
Apply these migrations in order if not already applied:
1. `db/manual/V20261222_01__password_reset_otp.sql`
2. `db/manual/V20261222_02__user_token_version.sql`
Do not execute the second migration again if the
`token_version` column already exists.
### Environment variables
| Variable | Purpose |
| --- | --- |
| JWT_SECRET | Existing JWT signing secret |
| MEDICARE_PASSWORD_RESET_SECRET | Base64 OTP HMAC secret, at least 32 random bytes |
| MAIL_USERNAME | Gmail sender address |
| MAIL_PASSWORD | Google App Password |
| MAIL_HOST | Defaults to smtp.gmail.com |
| MAIL_PORT | Defaults to 587 |
| MAIL_TEST_CONNECTION | Optional SMTP startup test |
Keep existing database environment variables configured.
Never commit real credentials, App Passwords, JWT secrets,
OTP secrets or database backups.
### Gmail SMTP setup
1. Enable two-step verification on the sender Google account.
2. Create a Google App Password.
3. Configure MAIL_USERNAME and MAIL_PASSWORD.
4. Use SMTP port 587 with STARTTLS.
5. Optionally enable MAIL_TEST_CONNECTION.
Google App Passwords:
https://myaccount.google.com/apppasswords
Gmail SMTP is suitable for development and demonstrations.
For production, consider a transactional email provider.
### Generate an OTP secret
Generate the secret only if it does not already exist.
Reuse the same secret across application restarts.
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
        $secret = [Convert]::ToBase64String($bytes)
        [Environment]::SetEnvironmentVariable(
            "MEDICARE_PASSWORD_RESET_SECRET", $secret, "User"
        )
        $env:MEDICARE_PASSWORD_RESET_SECRET = $secret
    }
    finally {
        $rng.Dispose()
        Remove-Variable secret -ErrorAction SilentlyContinue
    }
### Password recovery API
| Method | Endpoint | Request fields |
| --- | --- | --- |
| POST | /api/auth/forgot-password | email |
| POST | /api/auth/verify-otp | email, otp |
| POST | /api/auth/reset-password | email, resetToken, newPassword, confirmPassword |
The forgot-password endpoint returns a generic response
to reduce account enumeration through response messages.
Successful OTP verification returns a single-use reset token.
### Frontend
The password recovery page is available at `/forgot-password`.
1. Enter the registered email address.
2. Receive and verify the OTP.
3. Enter and confirm the new password.
4. Return to the login page.
5. Sign in with the new password.
### Regression tests
Use Java 17 and the Maven wrapper.
    .\mvnw.cmd "-Dtest=JwtAuthFilterTest,GoogleAuthServiceTest,JwtServiceVersionTest,PasswordResetOtpHasherTest,PasswordResetRateLimiterTest,PasswordResetServiceTest" "-Dspring.datasource.url=jdbc:mysql://127.0.0.1:1/blocked" "-Dspring.jpa.hibernate.ddl-auto=none" "-Dspring.sql.init.mode=never" test
Validated during development:
- 51 selected backend unit and regression tests.
- Password recovery API end-to-end test.
- JWT invalidation after password reset.
- Real Gmail OTP delivery.
- Browser password recovery flow.
- Frontend production build.
### Current limitations
- Rate limiting is stored in application memory.
- Rate limits reset when the application restarts.
- Distributed deployments require shared rate-limit storage.
- Google-linked accounts are not eligible for password recovery.
- OTP email delivery uses a bounded asynchronous executor.
- Notification outbox requires separate Gmail regression testing.
- SMTP delivery failures may require requesting a new OTP.
