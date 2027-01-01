# VNPAY Sandbox — Backend integration

Phase 3 adds the Sandbox PAY 2.1.0 checkout, authenticated provider callbacks and durable QueryDr/refund work to the existing deposit core. PAYOS records retain their original identity. Payment credentials belong in the backend environment.

## Configuration

| Variable | Default or purpose |
|---|---|
| `MEDICARE_DEPOSIT_ENABLED` | `false`. Enables new holds. Existing holds can finish checkout and provider reconciliation even after the flag is disabled. |
| `VNPAY_MERCHANT_CODE` | Sandbox `vnp_TmnCode`, eight alphanumeric characters. |
| `VNPAY_HASH_SECRET` | Sandbox hash secret. Set it via the deployment secret store or process environment. |
| `VNPAY_PAYMENT_URL` | `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html`. The backend accepts only this endpoint. |
| `VNPAY_TRANSACTION_URL` | `https://sandbox.vnpayment.vn/merchant_webapi/api/transaction`. HTTP redirects are disabled. |
| `VNPAY_RETURN_URL` | HTTPS browser destination with a path distinct from the IPN. The backend does not add payment handling to the browser return. |
| `VNPAY_IPN_URL` | Public HTTPS URL with path `/api/payments/vnpay/ipn`. Register this URL for the Sandbox merchant. It is not a PAY query parameter. |
| `VNPAY_API_IP` | Source IP supplied to VNPAY in server-side requests. Required by QueryDr and refund. |
| `VNPAY_CONNECT_TIMEOUT`, `VNPAY_READ_TIMEOUT` | `3s`, `7s`. |
| `VNPAY_RECONCILIATION_ENABLED` | `false`. Opt-in QueryDr for unresolved payment attempts. |
| `VNPAY_RECONCILIATION_INTERVAL`, `VNPAY_RECONCILIATION_WINDOW` | `30s`, `24h` past the hold expiry. An admin can queue a lookup after the automatic window. |
| `VNPAY_REFUND_WORKER_ENABLED` | `false`. Opt-in refund requests and follow-up queries for the same Sandbox merchant. |
| `VNPAY_REFUND_POLL_INTERVAL`, `VNPAY_REFUND_LEASE` | `1m`, `30s`. The lease is bounded below by connect plus read timeout and a safety margin. |
| `VNPAY_BATCH_SIZE` | `20`, bounded to 1–100. |
| `MEDICARE_VNPAY_WORKER_POLL_MS` | `5000`. Scheduler scan interval. |

Incomplete credentials leave the application bootable. Checkout responds with HTTP `503 PAYMENT_UNAVAILABLE` for an owned appointment. Worker flags and valid Sandbox API configuration are both required for outbound work. Restrict proxy access logging for the IPN route to the path without the query string. The checked-in tests use synthetic keys, URLs and payment references.

## API and financial workflow

| API | Contract |
|---|---|
| `POST /api/appointments/{id}/deposit/checkout` | Authenticated patient owner. Empty request. Returns `200` with `appointmentId`, `transactionReference`, `checkoutUrl`, `amountVnd`, `expiresAt` and `serverTime`. Concurrent calls return the open attempt. The stored hold expiry is preserved. PAY timestamps use GMT+7 and the URL expiry has second precision. |
| `GET /api/payments/vnpay/ipn` | Public only for GET. Uses the signed VNPAY query string, with duplicate decoded keys rejected. Protocol replies include `00` recorded, `02` already recorded, `01` unknown order, `04` amount mismatch, `97` invalid checksum/merchant, and `99` invalid or unresolved processing. |
| `GET /api/appointments/{id}/deposit` | Authenticated patient owner. Read appointment and financial states after browser return. |
| `GET /api/admin/deposit-payments/{id}` | Admin financial detail, including IDs of attempts/refund requests and event history. |
| `POST /api/admin/deposit-payments/{id}/reconcile` | Admin only. Body `{"targetType":"PAYMENT_ATTEMPT","targetId":123}` or type `REFUND`. Returns `202` when queued for an opted-in worker. A refund lookup requires an existing dispatch. |

PAY signs sorted form-encoded parameters with HMAC-SHA512. QueryDr and refund use their own pipe-delimited field order and signed replies. PAY converts VND to the gateway representation by multiplying by 100. Callback processing requires both PAY success codes and the persisted merchant and transaction reference. A verified wrong-amount credit is retained for full refund of the actual credit and replies `04`. IPN and QueryDr use the same receipt service and unique gateway transaction reference. An old failure or repeated callback does not reverse a verified successful receipt.

The refund claim commits its request ID, token, and lease before HTTP dispatch. Only a signed response with the matching merchant, order, full amount, refund type and distinct refund transaction number can finalize a refund. Signed acknowledgement/pending states `05` and `06`, timeout, uncertain status and lost results enter `RECONCILING`. The lookup worker can finalize an authenticated result matching the known refund transaction number. A payment lookup or an uncorrelated refund number after a lost response cannot prove completion. Such rows stay in reconciliation for merchant-side review. An explicit refusal is recorded as `FAILED`; no uncertain or declined refund is automatically resubmitted. Worker leases prevent duplicate sends and stale work cannot overwrite a newer result.

## Setup and validation

1. Prepare an isolated MySQL 8 instance as documented in [Phase 2](DEPOSIT_CORE_PHASE2.md). Verify the server UUID, port and target schema at each migration. On the verified export apply the two Phase 2 migrations, then [Phase 3 VNPAY](../db/manual/V20261226_03__vnpay_sandbox.sql) and [manual reconciliation](../db/manual/V20261226_04__vnpay_manual_reconciliation.sql). Start the backend with Hibernate validation.
2. Use a pre-existing VNPAY Sandbox merchant and HTTPS host you control. Register the IPN path on that merchant and use a distinct browser return URL. Configure the variables in the backend environment. Supply only the Sandbox keys through the environment, not the repository or chat.
3. With the Sandbox flags enabled, use a test patient to quote, hold and create checkout. Use VNPAY's Sandbox instruments. Verify IPN delivery, the receipt and `PENDING` appointment state through the read API. For a cancelled fixture, observe `REQUESTED`, then the provider result and refund state. For a missing IPN use QueryDr from the admin reconciliation endpoint.
4. For local deterministic QA use the signed fixtures and mock HTTP described below. External Sandbox verification requires the public HTTPS IPN and the actual Sandbox merchant configuration.

| Suite | Command and database |
|---|---|
| Protocol and new signed/mock integration, then Phase 2 core | `mvn "-Dtest=VnpayGatewayContractTest,VnpaySandboxMySqlTest,DepositCoreMySqlTest,DepositHoldServiceTest" test` on guarded `medicare_phase2_core` with `validate`. |
| Upgrade and retained PAYOS fixture | `mvn "-Dtest=DepositUpgradeMySqlTest" test` on guarded `medicare_phase2_upgrade` with `validate`. |
| Phase 2 regression | `mvn "-Dtest=*,!Deposit*,!Vnpay*" test` on guarded `medicare_phase2_legacy`. |

References: [VNPAY PAY](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html), [VNPAY integration introduction](https://sandbox.vnpayment.vn/apis/docs/gioi-thieu/), [VNPAY QueryDr and refund](https://sandbox.vnpayment.vn/apis/docs/truy-van-hoan-tien/querydr%26refund.html).
