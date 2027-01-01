import { expect, test } from '@playwright/test';
import { checkoutDestination, loginDestination } from '../src/utils/deposit.js';

const expires = '2031-04-05T03:15:00Z';
const now = '2031-04-05T03:00:00Z';
const appointment = { id: 456, doctorId: 5, doctorName: 'Nguyễn An', specialtyName: 'Nội khoa',
    slotDate: '2031-04-05', startTime: '10:00', endTime: '10:30', status: 'PENDING_PAYMENT',
    reason: 'Khám định kỳ', deposit: { amountVnd: 50000, currency: 'VND', status: 'PENDING', holdExpiresAt: expires } };
const defaultDetail = { appointmentId: 456, appointmentStatus: 'PENDING_PAYMENT', depositStatus: 'PENDING',
    doctorName: 'Nguyễn An', slotDate: '2031-04-05', startTime: '10:00:00', endTime: '10:30:00',
    amountVnd: 50000, currency: 'VND', holdExpiresAt: expires, serverTime: now, refunds: [],
    actions: { cancel: true, reschedule: false } };

async function fixture(page, options = {}) {
    const state = { detail: { ...defaultDetail }, calls: [], ...options };
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.addInitScript(({ role }) => {
        if (!localStorage.getItem('user')) {
            localStorage.setItem('token', 'browser-test-token');
            localStorage.setItem('user', JSON.stringify({ role, id: 1, email: 'patient@example.test', fullName: 'Bệnh nhân mẫu' }));
        }
    }, { role: options.role || 'PATIENT' });
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
        const path = new URL(route.request().url()).pathname.replace(/^\/api/, '');
        const method = route.request().method();
        state.calls.push({ path, method, key: route.request().headers()['idempotency-key'] });
        const reply = (json, status = 200) => route.fulfill({ json, status });
        if (path === '/specialties') return reply([{ id: 1, name: 'Nội khoa' }]);
        if (path === '/doctors') return reply([{ id: 5, fullName: 'Nguyễn An' }]);
        if (path === '/doctors/5/slots') return reply([{ id: 10, status: 'AVAILABLE', startTime: '10:00' }]);
        if (path === '/appointments/deposit-quote') return reply({ required: !state.off, amountVnd: 50000,
            currency: 'VND', holdSeconds: 900, quoteVersion: state.version || 'q1' });
        if (path === '/appointments' && method === 'POST') {
            expect(route.request().postDataJSON().quoteVersion).toBe(state.off ? undefined : state.version || 'q1');
            if (state.failBooking) { state.failBooking = false; return route.abort(); }
            if (state.changeQuote) { state.changeQuote = false; state.version = 'q2'; return reply({ code: 'QUOTE_CHANGED', message: 'Báo giá đã đổi' }, 409); }
            return reply(state.off ? { ...appointment, status: 'PENDING', deposit: null } : appointment, 201);
        }
        if (path === '/appointments/me') return reply({ content: [state.off ? { ...appointment, deposit: null, status: state.legacyStatus || 'PENDING' } : { ...appointment, status: state.detail.appointmentStatus }] });
        if (path === '/appointments/456/deposit') {
            if (state.readError) return reply({ message: 'Không tìm thấy khoản cọc' }, state.readError);
            return reply(state.detail);
        }
        if (path === '/appointments/456/deposit/checkout') {
            if (state.unavailableCheckout) return reply({ code: 'PAYMENT_UNAVAILABLE' }, 503);
            if (state.checkoutError) { state.checkoutError = false; return route.abort(); }
            return reply({ checkoutUrl: 'https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?vnp_TxnRef=fixture' });
        }
        if (path === '/appointments/456/cancel') {
            state.legacyStatus = 'CANCELLED';
            const paid = state.detail.depositStatus === 'PAID';
            state.detail = { ...state.detail, appointmentStatus: 'CANCELLED', depositStatus: paid ? 'PAID' : 'CANCELLED',
                refunds: paid ? [{ id: 1, status: 'REQUESTED', amountVnd: 50000 }] : [] };
            return reply({});
        }
        if (path === '/appointments/456/reschedule') {
            if (state.rescheduleError) { state.rescheduleError = false; return reply({ message: 'Khung giờ không còn trống' }, 409); }
            return reply({});
        }
        if (path === '/admin/appointments') return reply({ content: [{ ...appointment, depositId: 1 }] });
        if (path === '/admin/doctors') return reply([]);
        if (path === '/admin/deposit-payments/1') return reply({ depositId: 1, provider: 'VNPAY', payment: state.detail,
            attempts: [{ attemptId: 2, status: 'PENDING' }], events: [], receipts: [{ receiptId: 5, attemptId: 2,
                amountVnd: 50000, gatewayTransactionNo: '00555', disposition: 'LATE', refundStatus: 'REQUESTED', verifiedAt: now }] });
        if (path.endsWith('/reconcile')) {
            expect(route.request().postDataJSON()).toEqual({ targetType: 'PAYMENT_ATTEMPT', targetId: 2 });
            return reply({}, 202);
        }
        if (path === '/doctor/appointments') return reply([
            { ...appointment, patientName: 'Bệnh nhân giữ chỗ' },
            { ...appointment, id: 457, status: 'PENDING', patientName: 'Bệnh nhân đã đặt' }
        ]);
        if (path === '/v2/reception/appointments') return reply({ content: [
            { ...appointment, appointmentId: 456, patientName: 'Bệnh nhân giữ chỗ' },
            { ...appointment, appointmentId: 457, status: 'CONFIRMED', patientName: 'Bệnh nhân đã đặt' }
        ], totalPages: 1 });
        return reply([]);
    });
    return { state, errors };
}

async function selectSlot(page) {
    await page.goto('/patient');
    await page.locator('select').nth(0).selectOption('1');
    await page.locator('select').nth(1).selectOption('5');
    await page.getByRole('button', { name: '10:00' }).click();
    await page.locator('textarea').fill('Khám định kỳ');
}

test('checkout destination and post-login route allowlists', () => {
    expect(checkoutDestination('https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?k=1')).toBeTruthy();
    expect(checkoutDestination('https://sandbox.vnpaytest.vn/paymentv2/vpcpay.html?k=1')).toBeTruthy();
    for (const url of [
        'http://sandbox.vnpayment.vn/paymentv2/vpcpay.html',
        'http://sandbox.vnpaytest.vn/paymentv2/vpcpay.html',
        'https://sandbox.vnpayment.vn.example.test/paymentv2/vpcpay.html',
        'https://sandbox.vnpaytest.vn.example.test/paymentv2/vpcpay.html',
        'https://other.sandbox.vnpaytest.vn/paymentv2/vpcpay.html',
        'https://sandbox.vnpaytest.vn:443/paymentv2/vpcpay.html',
        'https://sandbox.vnpaytest.vn:444/paymentv2/vpcpay.html',
        'https://sandbox.vnpaytest.vn/redirect?next=https://unrelated.test',
        'https://sandbox.vnpaytest.vn@unrelated.test/paymentv2/vpcpay.html',
        'https://sandbox.vnpaytest.vn/paymentv2/vpcpay.html?k=1#redirect',
        'https://sandbox.vnpayment.vn/other'
    ]) expect(checkoutDestination(url)).toBeNull();
    expect(loginDestination('//external.test')).toBe('/');
    expect(loginDestination('/patient/appointments/456/payment')).toBe('/patient/appointments/456/payment');
});

test('booking with deposit, lost response, retries and duplicate clicks', async ({ page }) => {
    const { state, errors } = await fixture(page, { failBooking: true });
    await selectSlot(page);
    await expect(page.getByText(/Giữ chỗ 15 phút/)).toBeVisible();
    const submit = page.getByRole('button', { name: /xác nhận đặt lịch/i });
    await submit.click();
    await expect(page.getByText('Có lỗi xảy ra khi đặt lịch.')).toBeVisible();
    await submit.evaluate(button => { button.click(); button.click(); });
    await expect(page).toHaveURL(/456\/payment/);
    const requests = state.calls.filter(call => call.method === 'POST' && call.path === '/appointments');
    expect(requests).toHaveLength(2);
    expect(requests[0].key).toBe(requests[1].key);
    expect(errors).toEqual([]);
});

test('legacy booking and changed quote', async ({ page }) => {
    const { state } = await fixture(page, { changeQuote: true });
    await selectSlot(page);
    await page.getByRole('button', { name: /xác nhận đặt lịch/i }).click();
    await expect(page.getByText('Báo giá đã đổi')).toBeVisible();
    await expect(page.getByText(/Giữ chỗ 15 phút/)).toBeVisible();
    state.off = true;
    await selectSlot(page);
    await page.getByRole('button', { name: /xác nhận đặt lịch/i }).click();
    await expect(page).toHaveURL(/patient\/history/);
    await expect(page.getByText('Chi tiết đặt cọc')).toHaveCount(0);
});

test('checkout retry, return before IPN, forged status, refresh and history', async ({ page }) => {
    const { state, errors } = await fixture(page, { checkoutError: true });
    await page.route('https://sandbox.vnpayment.vn/**', route => route.fulfill({ body: '<h1>Checkout fixture</h1>', contentType: 'text/html' }));
    await page.goto('/patient/appointments/456/payment');
    const pay = page.getByRole('button', { name: 'Thanh toán qua VNPAY' });
    await expect(pay).toBeVisible();
    for (const value of ['#456', 'Nguyễn An', '05/04/2031', '10:00–10:30']) {
        await expect(page.getByText(value, { exact: true })).toBeVisible();
    }
    await page.screenshot({ path: '../target/phase4-payment-desktop.png', fullPage: true, animations: 'disabled' });
    await pay.click();
    await expect(page.getByRole('alert')).toBeVisible();
    await pay.click();
    await expect(page).toHaveURL(/sandbox.vnpayment.vn/);
    state.detail = { ...state.detail, attemptStatus: 'PENDING' };
    await page.goto('/patient/payment/return?vnp_ResponseCode=00');
    await expect(page.getByText('Đang xác minh thanh toán với hệ thống.')).toBeVisible();
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toHaveCount(0);
    await page.reload();
    await expect(page.getByText(/Thời gian giữ chỗ còn/)).toBeVisible();
    state.detail = { ...state.detail, appointmentStatus: 'PENDING', depositStatus: 'PAID', attemptStatus: 'SUCCEEDED' };
    await page.getByRole('button', { name: 'Kiểm tra lại' }).click();
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toBeVisible();
    await page.goto('/patient/history');
    await page.getByRole('link', { name: 'Chi tiết đặt cọc' }).click();
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toBeVisible();
    expect(errors).toEqual([]);
});

test('payment highlights the amount and an urgent hold, then recovers from an unavailable gateway', async ({ page }) => {
    const { state } = await fixture(page, { unavailableCheckout: true,
        detail: { ...defaultDetail, serverTime: '2031-04-05T03:14:30Z' } });
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto('/patient/appointments/456/payment');
    const amount = page.locator('.mc-payment-amount');
    await expect(amount).toHaveText(/50[.]000/);
    await expect(amount).toHaveCSS('font-size', '32px');
    await expect(page.getByText('Sắp hết thời gian giữ chỗ.')).toBeVisible();
    const pay = page.getByRole('button', { name: 'Thanh toán qua VNPAY' });
    await pay.click();
    await expect(page.getByText('VNPAY chưa sẵn sàng')).toBeVisible();
    await expect(pay).toBeDisabled();
    await expect(page.getByText('Thanh toán thành công')).toHaveCount(0);
    state.unavailableCheckout = false;
    await page.getByRole('button', { name: 'Kiểm tra lại' }).click();
    await expect(pay).toBeEnabled();
    await expect(page.getByRole('button', { name: 'Hủy giữ chỗ' })).toBeVisible();
});

test('legacy appointment can be rescheduled and cancelled without deposit calls', async ({ page }) => {
    const { state } = await fixture(page, { off: true });
    await page.goto('/patient/history');
    await page.getByRole('button', { name: 'Đổi lịch' }).click();
    await page.getByRole('button', { name: '10:00' }).click();
    await page.getByRole('button', { name: /xác nhận đổi/i }).click();
    await expect(page.getByRole('button', { name: /xác nhận đổi/i })).toHaveCount(0);
    await page.getByRole('button', { name: 'Hủy lịch' }).click();
    await page.getByLabel('Lý do hủy').fill('Hủy lịch fixture');
    await page.getByRole('button', { name: 'Xác nhận hủy' }).click();
    await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
    expect(state.calls.filter(call => call.method === 'PATCH').map(call => call.path))
        .toEqual(['/appointments/456/reschedule', '/appointments/456/cancel']);
    expect(state.calls.filter(call => call.path.includes('/deposit'))).toHaveLength(0);
});

test('mobile failure, expiry and hold cancellation', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    const { state } = await fixture(page, { detail: { ...defaultDetail, attemptStatus: 'FAILED' } });
    await page.goto('/patient/appointments/456/payment');
    await expect(page.getByRole('button', { name: /thử thanh toán lại/i })).toBeVisible();
    await page.screenshot({ path: '../target/phase4-payment-mobile.png', fullPage: true, animations: 'disabled' });
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    state.detail = { ...defaultDetail, appointmentStatus: 'EXPIRED', depositStatus: 'EXPIRED', serverTime: expires };
    await page.getByRole('button', { name: 'Kiểm tra lại' }).click();
    await expect(page.getByText(/Hết hạn giữ chỗ/)).toBeVisible();
    await expect(page.getByRole('button', { name: /qua VNPAY/ })).toHaveCount(0);
    state.detail = { ...defaultDetail };
    await page.getByRole('button', { name: 'Kiểm tra lại' }).click();
    await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
    await page.getByLabel('Lý do hủy').fill('Hủy fixture');
    await page.getByRole('button', { name: 'Xác nhận hủy' }).click();
    await expect(page.getByRole('region', { name: 'Khoản cọc' }).getByText('Đã hủy', { exact: true })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Thông tin lịch khám' }).getByText('Đã hủy', { exact: true })).toBeVisible();
});

test('backend controls paid rescheduling and refund requests', async ({ page }) => {
    const { state } = await fixture(page, { rescheduleError: true, detail: { ...defaultDetail,
        depositStatus: 'PAID', appointmentStatus: 'PENDING', actions: { cancel: true, reschedule: true } } });
    await page.goto('/patient/history');
    await expect(page.getByRole('button', { name: 'Đổi lịch' })).toBeEnabled();
    await page.getByRole('button', { name: 'Đổi lịch' }).click();
    await page.getByRole('button', { name: '10:00' }).click();
    const confirm = page.getByRole('button', { name: /xác nhận đổi/i });
    await confirm.click();
    await expect(page.getByRole('dialog').getByRole('alert')).toContainText('không còn trống');
    await expect(confirm).toBeEnabled();
    await confirm.click();
    await expect(confirm).toHaveCount(0);
    expect(state.calls.filter(call => call.path.endsWith('/checkout'))).toHaveLength(0);
    await page.getByRole('button', { name: 'Hủy lịch' }).click();
    await page.getByLabel('Lý do hủy').fill('Hủy fixture');
    await page.getByRole('button', { name: 'Xác nhận hủy' }).click();
    await expect(page.getByText(/Chờ hoàn tiền/)).toBeVisible();
});

test('ownership errors and session return routing', async ({ page }) => {
    const { state } = await fixture(page, { readError: 404 });
    await page.goto('/patient/appointments/456/payment');
    await expect(page.getByRole('alert')).toContainText('Không tìm thấy khoản cọc');
    state.readError = 401;
    await page.getByRole('button', { name: 'Kiểm tra lại' }).click();
    await expect(page).toHaveURL(/login\?returnTo=/);
    await page.evaluate(() => {
        sessionStorage.setItem('medicare.vnpay.return', JSON.stringify({ id: 456, owner: '1' }));
        localStorage.setItem('user', JSON.stringify({ id: 2, role: 'PATIENT', email: 'other@example.test' }));
    });
    await page.goto('/patient/payment/return?vnp_ResponseCode=00');
    await expect(page).toHaveURL(/patient\/history/);
});

test('countdown expiry reloads financial state from the server', async ({ page }) => {
    const { state } = await fixture(page, { detail: { ...defaultDetail, serverTime: '2031-04-05T03:14:59Z' } });
    await page.goto('/patient/appointments/456/payment');
    await expect(page.getByText(/Thời gian giữ chỗ còn/)).toBeVisible();
    state.detail = { ...defaultDetail, serverTime: expires, appointmentStatus: 'EXPIRED', depositStatus: 'EXPIRED' };
    await expect(page.getByText(/Hết hạn giữ chỗ/)).toBeVisible();
    expect(state.calls.filter(call => call.path === '/appointments/456/deposit').length).toBeGreaterThanOrEqual(2);
});

for (const [role, path] of [['DOCTOR', '/doctor'], ['RECEPTIONIST', '/reception']]) {
    test(`${role} does not expose hold actions`, async ({ page }) => {
        await fixture(page, { role });
        await page.goto(path);
        await expect(page.getByText('Bệnh nhân đã đặt')).toBeVisible();
        await expect(page.getByText('Bệnh nhân giữ chỗ')).toHaveCount(0);
        await expect(page.getByRole('button', { name: role === 'DOCTOR' ? 'Xác nhận' : 'Check-in', exact: true })).toHaveCount(1);
    });
}

test('admin can queue reconciliation', async ({ page }) => {
    await fixture(page, { role: 'ADMIN' });
    await page.goto('/admin');
    await page.getByRole('button', { name: 'Quản lý Lịch khám' }).click();
    await page.getByLabel('Mã khoản cọc').fill('1');
    await page.getByRole('button', { name: 'Tra cứu' }).click();
    await expect(page.getByText(/Tham chiếu 00555 · LATE · Chờ hoàn tiền/)).toBeVisible();
    await page.getByRole('button', { name: 'Xem khoản cọc #1' }).click();
    await expect(page.getByText(/Khoản thu #5/)).toBeVisible();
    await page.getByRole('button', { name: 'Đối soát lượt thanh toán' }).click();
    await expect(page.getByText('Đã xếp yêu cầu đối soát.')).toBeVisible();
});
