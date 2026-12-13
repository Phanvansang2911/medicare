# MediCare V2 — Sprint 2 / Step 5: end-to-end checklist

Backend checkpoint before Step 5: `296bac7`, Maven regression: 134/134 PASS.

## Preconditions

- Use a **development database only**; NEVER run `test` (`create-drop`) against a valuable database.
- Back up the development database and apply manual migrations in order: booking idempotency, notification outbox, visit/queue check-in, doctor visit workflow. Review each SQL file first.
- Backend runs with `dev` / normal profile, NOT `test`; `localhost:8080`. Frontend: `npm run dev` under `medicare-frontend` (`localhost:5173`).
- Accounts: one PATIENT, one DOCTOR, one **authorized provisioned** RECEPTIONIST. Public sign-up always creates PATIENT; do not change roles through public API.
- Appointment confirmation and check-in require clinically valid dates/times; use a confirmed appointment with the visit date matching the check-in date.
- Frontend authorization guards are UX only; the backend still checks JWT roles.

## Manual E2E

1. Log in PATIENT; book a future slot and ensure the appointment is PENDING. Avoid reusing idempotency keys for another booking.
2. Log in DOCTOR; open `/doctor` and confirm appointment. Verify CONFIRMED in the appointment list.
3. Log in RECEPTIONIST; should redirect to `/reception`; filter the appointment date; check-in confirmed appointment **on its actual visit day**. Verify Queue Number, Visit, and ARRIVED status.
4. Receptionist: open the Hàng đợi tab, select doctor, verify ticket WAITING and patient name.
5. Log in DOCTOR; open `/doctor/queue`, choose the visit date, click `Gọi số tiếp theo`. Verify the ticket is CALLED; a second call must not allocate another active ticket.
6. Click `Bắt đầu khám`; verify SERVING. Enter a nonempty note, click `Hoàn thành khám`; verify DONE and refresh confirms the final state.
7. Reopen `/doctor` or patient's history; confirm Appointment COMPLETED and audit history reflects the transition.
8. Role-negative: PATIENT cannot use RECEPTIONIST or DOCTOR endpoints. RECEPTIONIST cannot call doctor endpoints. Check HTTP 403 in the Network tab.
9. Double click / concurrent requests: a second receptionist check-in must be rejected; a second doctor complete must be rejected, without extra Visit or Ticket rows.
10. Inspect notification outbox after Doctor confirmation. If the SMTP worker is enabled only in development, verify its sending status separately.

## Required acceptance evidence

- `npm run build` PASS, `npm run lint` PASS (or report pre-existing errors accurately), `mvnw clean test` still 134/134 PASS.
- Browser/Network: screenshot or written status codes for steps 2–9. Do not claim E2E PASS until these requests succeed with a real development database.
- `git diff --check` and selective commit of only Step 5 frontend files.

Note: Test-fixture dates in automated integration tests are often days in the future. A developer demo needs a real-world check-in date matching the appointment. Do not bypass server time/business rules to fake a PASS.
