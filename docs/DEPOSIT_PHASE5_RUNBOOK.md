# MediCare đặt cọc — Migration và nghiệm thu Sandbox

## Migration

1. Dừng các tiến trình ghi vào schema đích trong cửa sổ bảo trì. Xác minh phiên bản MySQL, hostname, port, UUID, schema và datadir bằng `SELECT VERSION(), @@hostname, @@port, @@server_uuid, DATABASE(), @@datadir;`. Trong QA, chỉ dùng instance cô lập và dữ liệu giả. Git checkout hiện tại dùng `ddl-auto=validate` cho backend triển khai.
2. Tạo backup nhất quán cả schema lẫn dữ liệu của schema được phê duyệt bằng công cụ backup MySQL, lưu ở vị trí hạn chế truy cập và ghi lại UUID, phiên bản, thời điểm và checksum của artifact. Thử phục hồi backup vào schema cô lập trước khi lên lịch thay đổi. Tránh đưa backup chứa dữ liệu thật vào Git hoặc môi trường QA.
3. Kiểm tra `SHOW CREATE TABLE appointments`, `appointment_status_history`, `slots` và, nếu tồn tại, `deposit_payments`. Kiểm tra ngưỡng trạng thái lịch cũ, generated column `active_slot_id`, unique index `uq_appointments_active_slot` và các khóa ngoại. Bản export Phase 1.1 đã có `PENDING_PAYMENT`, `idx_appt_slot_fk` và `deposit_payments`.
4. Với baseline cũ khớp điều kiện script `V20261220_02` (chưa có `deposit_payments`, còn `uk_appointment_slot` và `uq_appointments_active_slot`), chạy `V20261220_02__deposit_hold.sql` trước. Bỏ qua bước này với bản export đã có DDL hold. Dừng nếu metadata cho thấy cấu trúc lai hoặc script đã áp dụng một phần.
5. Chạy theo thứ tự `V20261226_01__deposit_core.sql`, `V20261226_02__deposit_version_defaults.sql`, `V20261226_03__vnpay_sandbox.sql`, `V20261226_04__vnpay_manual_reconciliation.sql`. Xác minh đúng server và schema trước mỗi script. Ghi nhận checkpoint sau mỗi script. Giữ `MEDICARE_DEPOSIT_ENABLED`, `VNPAY_RECONCILIATION_ENABLED` và `VNPAY_REFUND_WORKER_ENABLED` ở `false` trong khi migrate.
6. Đối chiếu số hàng và khóa tham chiếu trước/sau. Kiểm tra `appointments.expires_at` có `DATETIME(6)` và nullable, các cột version có mặc định 0 và `NOT NULL`, enum có `PENDING_PAYMENT`, generated column và index chống trùng còn hoạt động. Kiểm tra foreign key, unique merchant reference, unique receipt áp dụng và unique refund theo receipt. Xác minh lịch cũ còn tồn tại và giao dịch PAYOS vẫn giữ provider, order code và reference.
7. Khởi động backend với Hibernate `validate`, feature flag OFF và các worker OFF. Smoke test lịch cũ, rồi bật feature flag trên môi trường Sandbox cô lập khi đã sẵn sàng kiểm thử.

MySQL DDL có implicit commit. Khi một bước lỗi, giữ ứng dụng ở chế độ bảo trì, lưu lỗi, xác định chính xác statement đã commit bằng `INFORMATION_SCHEMA` và đối chiếu backup. Chỉ chạy tiếp từ điểm đã xác minh sau khi duyệt cách khôi phục. Nếu chưa xác định được trạng thái chính xác, phục hồi backup vào schema riêng, kiểm tra đầy đủ rồi chuyển datasource theo quy trình bảo trì đã phê duyệt. Các script trên không có cơ chế chạy lại an toàn cho mọi trạng thái trung gian.

## Kiểm thử nội bộ

Chuẩn bị schema `medicare_phase2_core` như [Phase 2](DEPOSIT_CORE_PHASE2.md), cài dependencies frontend và có Edge hoặc một Chromium channel được Playwright hỗ trợ. Cổng frontend thử nghiệm `4195` phải còn trống. Test Java khởi động backend loopback trên cổng do hệ điều hành cấp và dùng guard MySQL trước khi Hibernate khởi tạo. Trong PowerShell đã cấu hình datasource test:

```powershell
$env:MEDICARE_BROWSER_E2E = 'true'
mvn.cmd '-Dtest=VnpaySandboxMySqlTest#browserCheckoutUsesRealJwtIpnAndMysql' test
Remove-Item Env:MEDICARE_BROWSER_E2E
```

Browser gọi API thật với JWT. Trang gateway do Playwright giả lập, còn IPN ký fixture đi qua endpoint xác minh thật. Test kiểm tra receipt, appointment và refund trong MySQL test. Log và ảnh nằm trong `target/phase5-browser.log`, `target/phase5-payment-desktop.png` và `target/phase5-payment-mobile.png`. Lượt `npx.cmd playwright test` trong `medicare-frontend` kiểm thử riêng frontend với HTTP giả lập.

## Chuẩn bị VNPAY Sandbox trên Windows

### Biên mạng và điều kiện mở IPN

- Dùng Java 17 với profile `prod`, `ddl-auto=validate` và `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` dành riêng cho MySQL QA. Dùng JWT secret mới dành riêng cho Sandbox. Bind Spring Boot vào loopback nếu proxy cùng máy, hoặc vào mạng riêng chỉ cho proxy truy cập. Giữ MySQL trên loopback hoặc mạng QA riêng. Chỉ dùng tài khoản và dữ liệu fixture.
- Dùng hai hostname HTTPS. Hostname **IPN public** chỉ chuyển tiếp đúng `GET /api/payments/vnpay/ipn`. Từ chối các method khác, đường dẫn có hậu tố hoặc slash thừa, và mọi route khác ở proxy. Chuyển nguyên query tới backend, chặn request có body tại route này và tắt cache. Thiết lập giới hạn request, timeout và rate limit phù hợp với lượt retry của VNPAY. Cấm truy cập trực tiếp Tomcat và MySQL từ Internet.
- Hostname **dành cho tester** phục vụ `medicare-frontend/dist` từ static server và proxy các API cần cho kịch bản qua cùng origin. Giới hạn truy cập bằng VPN, danh sách IP của tester hoặc cổng truy cập có xác thực. Bảo đảm trình duyệt tester vẫn truy cập được return URL sau khi chuyển từ VNPAY. Dùng `VITE_API_BASE_URL=/api` lúc build, SPA fallback cho `/patient/payment/return` và tắt cache cho API. Chặn Swagger, OpenAPI, actuator/debug và OAuth hoặc upload nếu không nằm trong kịch bản. Profile `prod` đã tắt Swagger/OpenAPI ở ứng dụng. Vite dev server và cổng backend nằm ngoài cấu hình public.
- Đặt `Cache-Control: no-store` cho IPN, API xác thực và response tài chính, cùng `Referrer-Policy: no-referrer` trên trang return. Áp dụng các header ở proxy/static host. Access log chỉ ghi method, path không query, status, thời lượng và correlation ID; không ghi raw request, `$request_uri`, `$args`, `Referer`, `Authorization` hoặc body. Kiểm tra cùng chính sách ở CDN/WAF, log lỗi và APM.
- Trước khi bật route, kiểm tra cấu hình ở môi trường riêng và ghi nhận phiên bản proxy. Xác minh GET chính xác tới được Spring, các path/method còn lại bị từ chối, request hợp lệ giữ nguyên query, IPN và response tài chính không được cache, và query mẫu vô hại không xuất hiện trong log ở cả hai hostname. Dùng TLS với chứng chỉ hợp lệ. Chỉ mở cho đợt Sandbox sau khi hai biên truy cập và các điều kiện trong [security gate](DEPOSIT_PHASE5_SECURITY_GATE.md) đã được xác nhận.

### Proxy loopback và ngrok

Proxy [vnpay-ipn-proxy.mjs](../tools/vnpay-ipn-proxy.mjs) dùng thư viện HTTP chuẩn của Node và không cần cài npm dependencies. Chạy bằng bản vá LTS hiện hành của nhánh Node 24, tối thiểu **24.24.0** theo advisory đã rà soát. Bản 24.14.0 chỉ dùng cho kiểm chứng cục bộ trước khi cập nhật runtime. Proxy so khớp raw path trước khi forward, giới hạn query 4 KiB, không chuyển tiếp body hoặc header phía client và dùng upstream timeout 5 giây. Proxy chỉ ghi thông báo khởi động hoặc lỗi bind cố định. [Node security releases](https://nodejs.org/en/blog/vulnerability/december-2026-security-releases)

Trong PowerShell tại repository, cấu hình `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` và `CORS_ALLOWED_ORIGINS` cho QA trước. Xác minh UUID, port, schema và datadir của MySQL theo phần migration. Tắt access log của backend trong phiên QA này. Khởi động Spring Boot bằng Java 17 ở một cửa sổ riêng:

```powershell
$env:SPRING_PROFILES_ACTIVE = 'prod'
$env:MEDICARE_DEPOSIT_ENABLED = 'false'
$env:VNPAY_RECONCILIATION_ENABLED = 'false'
$env:VNPAY_REFUND_WORKER_ENABLED = 'false'
java -jar target/medicare-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=18085 --server.tomcat.accesslog.enabled=false --spring.mvc.log-request-details=false
```

Trong cửa sổ PowerShell thứ hai, dùng executable Node đã vá. Nếu `node` trong PATH vẫn là bản cũ, dùng đường dẫn đầy đủ tới bản portable đã xác minh hoặc cài bản vá Node 24 LTS từ nguồn chính thức. Proxy lắng nghe tại `127.0.0.1:18086` và chỉ kết nối Spring Boot tại `127.0.0.1:18085`. Cổng `18085` và MySQL nằm ngoài tunnel.

```powershell
$node = (Resolve-Path target/phase5b-node24/package/bin/node.exe).Path # Bản portable QA trên máy này
& $node --version
& $node --test tools/vnpay-ipn-proxy.test.mjs
& $node tools/vnpay-ipn-proxy.mjs
```

Mở [ngrok Dashboard → Domains](https://dashboard.ngrok.com/domains) để lấy dev domain được gán cho tài khoản mà chưa cần chạy tunnel. Đối chiếu gói và quota đang dùng trong dashboard. Free có một dev domain cố định qua lần khởi động lại. Ba endpoint không đồng nghĩa với ba hostname độc lập. Giữ domain ngrok này riêng cho IPN. [ngrok Domains](https://ngrok.com/docs/gateway/domains) · [Free plan limits](https://ngrok.com/docs/pricing-limits/free-plan-limits)

Trên ngrok Dashboard, giữ Traffic Inspector ở chế độ metadata, tắt Full Capture và tắt export có thể chứa query hoặc payload. Ngrok kết thúc TLS ở cloud với luồng này, nên ngrok vẫn xử lý request trong quá trình chuyển tiếp. Overlay trong repository tắt local inspection UI và flag `--inspect=false` tắt inspection tại agent endpoint. Hai thao tác đó không thay thế cấu hình retention trên dashboard. [ngrok inspection and retention](https://ngrok.com/docs/obs/traffic-inspection/http-requests)

Chỉ chạy lệnh `http` sau khi được phê duyệt mở IPN. Dùng đúng hostname vừa đọc từ dashboard. Hai tùy chọn `--config` tách riêng đã qua `config check` trên ngrok 3.39.17:

```powershell
$ngrok = Join-Path $env:LOCALAPPDATA 'Microsoft\WinGet\Links\ngrok.exe'
$config = Join-Path $env:LOCALAPPDATA 'ngrok\ngrok.yml'
$overlay = (Resolve-Path tools/ngrok-ipn-agent.yml).Path
& $ngrok config check --config $config --config $overlay
# Chỉ sau khi được phê duyệt mở IPN
$ipnOrigin = 'https://<dev-domain-trong-dashboard>'
& $ngrok http http://127.0.0.1:18086 --url $ipnOrigin --inspect=false --config $config --config $overlay
```

Sau khi được phép mở, dùng request kiểm tra vô hại từ ngoài mạng để xác nhận IPN trả JSON từ Spring, host này chặn route khác và full capture vẫn OFF. Kiểm tra cảnh báo trình duyệt của gói Free bằng cách phân biệt browser GET với callback server-to-server. Chưa coi callback VNPAY là đạt trước khi thấy delivery thật. Khi kết thúc, dùng `Ctrl+C` cho ngrok trước, rồi proxy và Java. Tắt flag/worker, shutdown đúng MySQL QA đã xác minh và xóa secret khỏi môi trường phiên làm việc.

### URL cho merchant

| Trường | Giá trị dự kiến |
|---|---|
| Website URL | `https://<hostname-web-riêng>/` hoặc landing HTTPS tĩnh trên hostname đó nếu VNPAY chấp nhận. Nếu merchant cần xem website, thống nhất cách review hoặc phục vụ landing chỉ đọc. Giữ các route app và `/api` sau cổng truy cập tester. |
| VNPAY IPN URL | `https://<dev-domain-ngrok>/api/payments/vnpay/ipn` |
| VNPAY Return URL | `https://<hostname-web-riêng>/patient/payment/return` |

Hostname web dùng production build, một cổng HTTPS riêng và quyền truy cập dành cho tester. Dùng cùng origin dành cho API QA, giữ phiên truy cập của tester qua lần chuyển trang VNPAY và đặt `Referrer-Policy: no-referrer` cho return. Domain ngrok Free đang dành cho callback không được dùng để phục vụ website hoặc browser return. Định dạng URL trên là mẫu, cần điền hai hostname thực đã xác nhận trước khi đăng ký merchant.

### Web QA riêng qua Tailscale Funnel

Windows dùng gói WinGet `Tailscale.Tailscale`. Chủ tài khoản cài client, đăng nhập bằng trình duyệt và xác nhận gói Personal miễn phí. Sau khi máy đã join, đọc `DNSName` của chính máy trong Tailscale Admin Console hoặc `tailscale status --json`. Giữ máy trong cùng tailnet để giữ hostname. Funnel dùng tên `*.ts.net`, cần MagicDNS, HTTPS và quyền node `funnel` trong policy. Chỉ cấp quyền cho máy QA khi chuẩn bị bật. Tên máy có thể xuất hiện công khai trong chứng chỉ HTTPS, nên chọn tên không chứa thông tin cá nhân. [Tailscale Windows](https://tailscale.com/docs/install/windows) · [Funnel](https://tailscale.com/docs/features/tailscale-funnel)

```powershell
winget install --id Tailscale.Tailscale -e --source winget
# Đăng nhập trong Tailscale. Chưa chạy lệnh funnel.
```

[Gateway web QA](../tools/vnpay-web-qa-proxy.mjs) chỉ bind `127.0.0.1:18087`, phục vụ landing tĩnh cho khách và production SPA cho tester. Origin đã xác thực có các API tối thiểu cho nghiệp vụ cọc, chuyển nguyên JWT Bearer và idempotency key, giữ cookie tester ở gateway. API IPN, Swagger, OpenAPI, actuator, Vite và các route không được liệt kê không được proxy. Mỗi phiên tester hết hạn sau một giờ, lưu trong RAM và hết hiệu lực khi dừng gateway. Mutation yêu cầu `Origin` đúng hostname. Cookie `Secure`, `HttpOnly`, `SameSite=Lax` và tiền tố `__Host-` hỗ trợ browser return top-level GET từ VNPAY. Khi phiên hết hạn tại return, gateway giữ route đích cố định và bỏ query thanh toán trước khi đăng nhập lại. JWT của ứng dụng vẫn được kiểm tra riêng.

Dùng mã truy cập tester ngẫu nhiên có entropy cao, giữ trong password manager. Gateway chỉ nhận SHA-256 của mã qua môi trường. Với smoke cục bộ, đặt `QA_WEB_ORIGIN` bằng `http://127.0.0.1:18087`. Khi có hostname thật, thay bằng `https://<DNSName-cua-may-QA>` trước khi khởi động lại gateway. Chỉ đặt origin đã xác nhận, không thêm wildcard.

```powershell
$qaToken = Read-Host 'Mã truy cập tester' -AsSecureString
$qaText = [System.Net.NetworkCredential]::new('', $qaToken).Password
$sha = [System.Security.Cryptography.SHA256]::Create()
$env:QA_TESTER_TOKEN_SHA256 = [BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($qaText))).Replace('-', '').ToLowerInvariant()
$sha.Dispose()
Remove-Variable qaToken,qaText,sha
$env:QA_WEB_ORIGIN = 'http://127.0.0.1:18087'
$node = (Resolve-Path target/phase5b-node24/package/bin/node.exe).Path
& $node --test tools/vnpay-web-qa-proxy.test.mjs
& $node tools/vnpay-web-qa-proxy.mjs
```

Build frontend từ `medicare-frontend` với `VITE_API_BASE_URL=/api` và Google client ID để trống cho phiên QA cọc. Kiểm chứng landing, gate, return và route bị cấm trên loopback trước. Khi cổng `18087` còn trống và backend QA đã chạy ở `18085`, có thể dùng `& $node medicare-frontend/tests/web-qa-gateway.mjs` để chạy Edge smoke với production bundle, API QA thật và điều hướng return chéo site mô phỏng. Xin phê duyệt riêng trước khi chạy `tailscale funnel --bg http://127.0.0.1:18087`. Khi được phép, kiểm tra từ ngoài tailnet rằng khách chỉ thấy landing và form tester, SPA/API yêu cầu phiên, return giữ phiên qua lần chuyển trang và query không xuất hiện trong log. Khi kết thúc có thể dừng Funnel bằng `tailscale funnel --https=443 off` và dừng gateway bằng `Ctrl+C`.

Khi `DNSName` đã được xác nhận, Website URL là `https://<DNSName-cua-may-QA>/`, Return URL là `https://<DNSName-cua-may-QA>/patient/payment/return`, IPN là `https://amaze-striking-wheat.ngrok-free.dev/api/payments/vnpay/ipn`. Sử dụng lệnh ngrok đã ghi ở phần IPN để khởi động lại tunnel IPN vào `18086` khi cần đăng ký hoặc kiểm thử.

### Merchant và phiên kiểm thử

1. Mở [cổng VNPAY Sandbox](https://sandbox.vnpayment.vn/) và dùng mục đăng ký merchant thử nghiệm hoặc tài khoản Sandbox có sẵn. Xác nhận tài khoản được cấp quyền PAY và kiểm tra riêng quyền QueryDr/refund trong thông tin merchant. Lấy `vnp_TmnCode` và hash secret từ kênh quản trị do VNPAY cung cấp.
2. Chuẩn bị hai URL HTTPS trên hạ tầng bạn kiểm soát. Browser return trỏ đến `https://<frontend>/patient/payment/return`. Đăng ký `https://<api>/api/payments/vnpay/ipn` cho merchant Sandbox. Reverse proxy phải giữ nguyên query string khi chuyển tiếp IPN GET và bỏ query string khỏi access log. Triển khai frontend từ production build, cấu hình SPA fallback cho route return và chỉ cho phép origin frontend cần thiết ở API. Dùng backend và MySQL Sandbox cô lập. Localhost không nhận được IPN gửi từ VNPAY.
3. Dùng cùng cửa sổ PowerShell để thiết lập môi trường backend và chạy ứng dụng. Điền giá trị trực tiếp tại prompt hoặc dùng kho bí mật của môi trường triển khai.

```powershell
$env:VNPAY_MERCHANT_CODE = Read-Host 'Mã merchant Sandbox'
$sandboxSecret = Read-Host 'Hash secret Sandbox' -AsSecureString
$env:VNPAY_HASH_SECRET = [System.Net.NetworkCredential]::new('', $sandboxSecret).Password
Remove-Variable sandboxSecret
$env:VNPAY_RETURN_URL = Read-Host 'HTTPS browser return URL'
$env:VNPAY_IPN_URL = Read-Host 'HTTPS public IPN URL'
$env:VNPAY_API_IP = Read-Host 'IP yêu cầu API VNPAY theo cấu hình merchant'
$env:SPRING_PROFILES_ACTIVE = 'prod'
$env:MEDICARE_DEPOSIT_ENABLED = 'false'
$env:VNPAY_RECONCILIATION_ENABLED = 'false'
$env:VNPAY_REFUND_WORKER_ENABLED = 'false'
```

Các biến thuộc tiến trình PowerShell và được backend con kế thừa. Không đặt secret trong `VITE_*`, `.env` của frontend, Git, command line của JVM hoặc log. Chỉ dùng các endpoint Sandbox mặc định trong [hướng dẫn backend](VNPAY_SANDBOX_PHASE3.md).

4. Xác minh lại datasource và schema thử nghiệm, rồi khởi động backend Java 17 với `ddl-auto=validate` và cả ba flag OFF. Sau khi qua smoke test và được phép bắt đầu Sandbox, đặt `MEDICARE_DEPOSIT_ENABLED=true` và khởi động lại. Đăng nhập bằng bệnh nhân giả, chọn slot, đọc báo giá, giữ chỗ và checkout. Dùng công cụ thanh toán thử nghiệm do merchant Sandbox cung cấp. Sau browser return, kiểm tra frontend đọc trạng thái backend. Đối chiếu IPN với attempt, receipt `APPLIED`, số tiền khớp và lịch chuyển `PENDING`.
5. Khi merchant hỗ trợ QueryDr, bật `VNPAY_RECONCILIATION_ENABLED` và khởi động lại backend cô lập. Dùng admin yêu cầu đối soát giao dịch cần xác minh và so sánh kết quả với receipt. Khi thử hoàn, hủy lịch đủ điều kiện, kiểm tra `REQUESTED`, rồi chỉ bật `VNPAY_REFUND_WORKER_ENABLED` trong phiên thử. Kiểm tra kết quả cuối có chữ ký và liên kết đúng yêu cầu. Giữ `RECONCILING` khi chỉ có xác nhận đã nhận hoặc kết quả còn thiếu bằng chứng.
6. Sau nghiệm thu, dừng backend và frontend Sandbox, tắt cả ba flag, gỡ route public khi không còn dùng, dừng MySQL cô lập và xóa hash secret khỏi tiến trình PowerShell bằng `Remove-Item Env:VNPAY_HASH_SECRET`. Chỉ gửi xác nhận đã cấu hình, URL test đã sẵn sàng và quyền merchant được cấp. Giữ bí mật và thông tin giao dịch nhạy cảm trong môi trường của bạn.
