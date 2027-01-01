# MediCare — Kế hoạch Backup, Migration & Rollback cho Database chính (`3306`)

> **Trạng thái:** Chỉ dùng cho bước chuẩn bị Phase 6B. **KHÔNG** tự động áp dụng lên MySQL port `3306` khi chưa có phê duyệt riêng của chủ dự án.

---

## 1. Xác minh đã hoàn tất trên môi trường cô lập (Phase 6B)

- **Backup & Restore Rehearsal (MySQL 8.0.46 cô lập, port `13311`):**
  - Dump nhất quán bằng `mysqldump --single-transaction --routines --triggers`.
  - Restore toàn vẹn sang schema mới `medicare_phase6b_restore_check`: khớp **23/23 bảng** và bảo toàn **100% bản ghi PAYOS legacy**.
- **Upgrade & Legacy Preservation (`DepositUpgradeMySqlTest`):**
  - Xác nhận Hibernate `ddl-auto=validate` vượt qua sau khi áp đủ chuỗi migration.
  - Bảo toàn đầy đủ `provider='PAYOS'`, `order_code`, `payment_link_id`, `transaction_reference`, `active_slot_id` và khởi tạo `version=0`.

---

## 2. Thứ tự Migration chuẩn (`db/manual/`)

Kiểm tra schema đích trước khi chạy:
```sql
SELECT VERSION(), @@hostname, @@port, @@server_uuid, DATABASE(), @@datadir;
SHOW TABLES LIKE 'deposit_payments';
SHOW CREATE TABLE appointments;
```

1. **Chỉ chạy nếu schema đích CHƯA có bảng `deposit_payments`** (baseline cũ trước 20/12):
   - `db/manual/V20261220_02__deposit_hold.sql`
   - *(Bỏ qua bước này nếu schema đích đã có `deposit_payments` và `PENDING_PAYMENT`.)*
2. **Chạy lần lượt theo đúng thứ tự:**
   1. `db/manual/V20261226_01__deposit_core.sql`
   2. `db/manual/V20261226_02__deposit_version_defaults.sql`
   3. `db/manual/V20261226_03__vnpay_sandbox.sql`
   4. `db/manual/V20261226_04__vnpay_manual_reconciliation.sql`

> Giữ `MEDICARE_DEPOSIT_ENABLED=false`, `VNPAY_RECONCILIATION_ENABLED=false`, `VNPAY_REFUND_WORKER_ENABLED=false` trong suốt quá trình migrate.

---

## 3. Quy trình Backup & Kiểm chứng Restore trước khi áp lên port `3306`

1. Dừng mọi tiến trình ứng dụng đang ghi vào schema `medicare` trên port `3306`.
2. Tạo backup nhất quán (lưu ngoài thư mục Git, ví dụ `C:\Users\LENOVO\Backups\medicare\`):
   ```powershell
   $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
   $backupFile = "C:\Users\LENOVO\Backups\medicare\medicare-3306-$stamp.sql"
   New-Item -ItemType Directory -Path (Split-Path $backupFile) -Force | Out-Null
   & 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe' `
     --protocol=TCP -h 127.0.0.1 -P 3306 -u root -p `
     --single-transaction --routines --triggers medicare `
     --result-file=$backupFile
   Get-FileHash -Algorithm SHA256 -Path $backupFile
   ```
3. Kiểm chứng restore file backup trên một schema cô lập trước khi chạy DDL trên `medicare`:
   - Tạo schema tạm (trên instance QA cô lập hoặc schema riêng), nạp lại `$backupFile`, đối chiếu số bảng và số dòng các bảng chính (`users`, `doctors`, `patients`, `slots`, `appointments`, `deposit_payments`).

---

## 4. Kiểm tra hậu kiểm sau Migration

```sql
-- 1. Kiểm tra cột expires_at và version defaults
SHOW COLUMNS FROM appointments WHERE Field IN ('expires_at', 'version', 'status');
SHOW COLUMNS FROM slots WHERE Field = 'version';
SHOW COLUMNS FROM deposit_payments WHERE Field IN ('order_code', 'policy_snapshot', 'version');

-- 2. Kiểm tra 4 bảng mới của Deposit Core & VNPAY
SHOW TABLES LIKE 'deposit_%';

-- 3. Xác nhận không mất dữ liệu legacy PAYOS và lịch hẹn cũ
SELECT COUNT(*) AS total_appointments FROM appointments;
SELECT provider, COUNT(*) FROM deposit_payments GROUP BY provider;
```

Sau đó khởi động backend với `spring.jpa.hibernate.ddl-auto=validate`, `MEDICARE_DEPOSIT_ENABLED=false` và 2 VNPAY workers OFF để xác nhận ứng dụng khởi động sạch.

---

## 5. Kế hoạch Rollback

Vì MySQL DDL có **implicit commit** (không thể `ROLLBACK` transaction DDL):
1. Nếu bất kỳ script nào thất bại giữa chừng, **dừng ngay**, giữ ứng dụng ở chế độ bảo trì, lưu lại thông báo lỗi và kiểm tra trạng thái thực tế qua `INFORMATION_SCHEMA`.
2. **Không** chạy lại script mù quáng khi trạng thái bảng đang ở giữa chừng.
3. Phục hồi từ bản backup đã kiểm chứng SHA-256 ở Bước 3 vào schema sạch (hoặc phục hồi toàn bộ schema `medicare` trong cửa sổ bảo trì), đối chiếu lại số bảng và số dòng trước khi mở lại ứng dụng.
