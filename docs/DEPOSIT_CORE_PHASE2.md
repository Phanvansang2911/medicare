# Backend Deposit Core

Phase 2 implements the booking hold, verified receipt ledger and refund intent. The HTTP API reads payment status and manages appointments. The VNPAY Sandbox adapter, checkout, IPN and outbound reconciliation and refunds belong to Phase 3.

## MySQL setup and migrations

Use Java 17 and MySQL 8. The verified baseline is the 19-table Workbench structure export, which already includes the legacy hold DDL. For a fresh Phase 2 test installation, create an empty disposable schema, review the export and remove its destructive `DROP TABLE` statements before importing. Reject scripts containing schema switching, database creation or row data. Verify `@@port`, `@@datadir`, `@@server_uuid` and `DATABASE()` on the chosen connection before import and each migration.

For an upgrade rehearsal, build another copy of that schema and insert [the synthetic legacy fixture](../src/test/resources/db/deposit-upgrade-fixture.sql) before applying the migrations. A server that has only the pre-hold schema needs to be brought to the verified hold structure first. The historical `V20261220_02__deposit_hold.sql` has a different index precondition and must not be replayed on the verified export.

Apply the two new migration files in order with the application stopped over the schema transition:

1. [Deposit core](../db/manual/V20261226_01__deposit_core.sql) separates the hold and confirmation deadlines, stores the policy snapshot and adds the four ledger tables.
2. [Version defaults](../db/manual/V20261226_02__deposit_version_defaults.sql) initializes only missing optimistic-lock counters to zero and gives them a non-null default. Existing version values and PAYOS references are retained.

Keep booking deposits disabled while reviewing existing deposit rows. Legacy PAYOS rows stay readable, expire or can be cancelled according to their state, but are never handled by the VNPAY receipt path. An older paid row without a verified receipt records a review event instead of issuing an unsupported outbound refund. Once any new financial rows exist, retain the migrations and use the booking flag to halt new holds if needed.

## Test isolation

Run a separate loopback-only MySQL instance, such as port 13306, with a disposable data directory. The single-schema test users are `p2_core`, `p2_upgrade` and `p2_legacy`, limited to `medicare_phase2_core`, `medicare_phase2_upgrade` and `medicare_phase2_legacy` respectively. Use generated local credentials. Test code verifies the actual server UUID, port, MySQL version and schema before Spring initializes Hibernate. The normal test profile has a disabled datasource fallback.

For each group set `MEDICARE_TEST_DB_URL`, `MEDICARE_TEST_DB_USERNAME`, `MEDICARE_TEST_DB_PASSWORD`, and `MEDICARE_TEST_DB_SERVER_UUID` for its schema and account. Example URL for the core suite is `jdbc:mysql://127.0.0.1:13306/medicare_phase2_core?useSSL=false&connectionTimeZone=UTC&allowPublicKeyRetrieval=true`.

| Schema | Command | Hibernate |
|---|---|---|
| `medicare_phase2_core` | `mvn "-Dtest=DepositCoreMySqlTest,DepositHoldServiceTest" test` | `validate` |
| `medicare_phase2_upgrade` | `mvn "-Dtest=DepositUpgradeMySqlTest" test` | `validate` |
| `medicare_phase2_legacy` | `mvn "-Dtest=*,!Deposit*" test` | Existing context tests use `create-drop` only here |

The core and upgrade schemas are built with the SQL migrations. The disposable legacy schema is reserved for the existing Hibernate-generated regression tests.

## API and state

| Operation | Contract |
|---|---|
| `GET /api/appointments/deposit-quote?slotId=123` | Patient quote. Returns `required`, `amountVnd`, `currency`, `holdSeconds`, `minimumLeadSeconds`, `policyVersion`, `quoteVersion` and `serverTime`. |
| `POST /api/appointments` | Existing booking endpoint and `Idempotency-Key` header. Send `slotId`, `reason` and the active `quoteVersion` for a new hold. Returns HTTP 201, appointment and optional deposit summary. Replaying a key returns the same appointment. |
| `GET /api/appointments/{id}/deposit` | Owner-only deposit details, last attempt status, refund summaries and currently allowed actions. |
| `GET /api/appointments/me` | Existing paged result with optional deposit summaries. |
| `PATCH /api/appointments/{id}/cancel`, `PATCH /api/appointments/{id}/reschedule` | Existing DTOs. Hold cancellation closes the hold. A valid paid reschedule keeps the deposit. |
| `GET /api/admin/deposit-payments/{id}` | Admin-only read of payment details and event history. |

`PENDING_PAYMENT` ends in `PENDING` only once a receipt is applied, or in `CANCELLED`/`EXPIRED` if it closes first. Only subsequent doctor confirmation reaches `CONFIRMED`. Financial outcomes remain on the deposit, attempt, receipt and refund records. A refund intent remains `REQUESTED` in this phase. The checkout and payment evidence services are internal and callable only from the service package; tests exercise them with fixtures.

The local transaction lock order is patient, booking marker, existing appointment, destination doctor, slots in ID order, then deposit and ledger. Arrival and visit/queue handling continue through the existing clinical workflow. Downstream gateway work must run outside these transactions.

## File inventory

Paths below are relative to the repository or the Java package shown.

| Area | Files |
|---|---|
| SQL and documentation | `db/manual/V20261226_01__deposit_core.sql`, `db/manual/V20261226_02__deposit_version_defaults.sql`, `docs/DEPOSIT_CORE_PHASE2.md` |
| Configuration and APIs | `src/main/resources/application-test.yml`; `config/DepositClockConfig.java`, `config/DepositProperties.java`, `controller/AdminDepositController.java`, `controller/PatientAppointmentController.java`, `dto/AppointmentCreateRequest.java`, `dto/AppointmentResponse.java`, `dto/DepositDetailsResponse.java`, `dto/DepositQuoteResponse.java`, `exception/BusinessException.java`, `exception/GlobalExceptionHandler.java` |
| Entities and repositories | `entity/Appointment.java`, `entity/Slot.java`, `entity/DepositPayment.java`, `entity/DepositPaymentAttempt.java`, `entity/DepositPaymentEvent.java`, `entity/DepositPolicySnapshot.java`, `entity/DepositReceipt.java`, `entity/DepositRefund.java`; `repository/AppointmentRepository.java`, `repository/DoctorRepository.java`, `repository/SlotRepository.java`, `repository/DepositPaymentRepository.java`, `repository/DepositPaymentAttemptRepository.java`, `repository/DepositPaymentEventRepository.java`, `repository/DepositReceiptRepository.java`, `repository/DepositRefundRepository.java` |
| Services | `service/AppointmentService.java`, `service/AppointmentExpiryProcessor.java`, `service/AppointmentSlots.java`, `service/BookingIdempotencyService.java`, `service/DepositHoldService.java`, `service/DepositPaymentService.java`, `service/DepositReadService.java` |
| Deposit and service tests | `service/DepositCoreMySqlTest.java`, `service/DepositHoldServiceTest.java`, `service/AppointmentExpiryProcessorTest.java`, `service/AppointmentMutationLockTest.java`, `service/AppointmentRescheduleServiceTest.java`, `integration/DepositUpgradeMySqlTest.java`, `src/test/resources/db/deposit-upgrade-fixture.sql` |
| Regression datasource guard | `integration/IsolatedMySqlTest.java`, `integration/AppointmentConcurrencyIntegrationTest.java`, `integration/DoctorProfileIntegrationTest.java`, `integration/DoctorVisitWorkflowIntegrationTest.java`, `integration/QueueManagementIntegrationTest.java`, `integration/ReceptionCheckInIntegrationTest.java`, `integration/ReceptionistDashboardIntegrationTest.java`, `controller/AiChatControllerSecurityTest.java`, `MedicareApplicationTests.java` |

The pre-existing `AppointmentStatus.java`, `PatientRepository.java`, `DepositStatus.java` and `V20261220_02__deposit_hold.sql` remain part of the working tree. Phase 2 uses their existing definitions.
