import { createHmac } from 'node:crypto';
import { resolve } from 'node:path';
import { chromium, expect } from '@playwright/test';
import { createServer, preview } from 'vite';

const env = process.env;
const api = `http://127.0.0.1:${env.PHASE5_API_PORT}/api`;
const frontend = 'http://127.0.0.1:4195';
const payment = `/patient/appointments/${env.PHASE5_APPOINTMENT_ID}/payment`;
if (!/^\d+$/.test(env.PHASE5_API_PORT ?? '') || !/^\d+$/.test(env.PHASE5_APPOINTMENT_ID ?? '')) {
    throw new Error('Run from the guarded MySQL integration test.');
}
env.VITE_API_BASE_URL = api;
const evidenceDir = env.MEDICARE_PHASE6_SMOKE_EVIDENCE;
const binding = { host: '127.0.0.1', port: 4195, strictPort: true };
const vite = evidenceDir ? await preview({ build: { outDir: resolve(evidenceDir, 'build') },
    preview: { ...binding, proxy: { '/api': new URL(api).origin } } })
    : await createServer({ server: { ...binding, ws: false } });
let browser;
try {
    if (!evidenceDir) await vite.listen();
    browser = await chromium.launch({ channel: env.PLAYWRIGHT_CHANNEL || 'msedge' });
    const page = await browser.newPage();
    page.setDefaultTimeout(12000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    await page.route('https://sandbox.vnpayment.vn/**', route => route.fulfill({
        body: '<h1>VNPAY test fixture</h1>', contentType: 'text/html'
    }));
    await page.goto(`${frontend}${payment}`);
    await expect(page).toHaveURL(/\/login\?returnTo=/);
    const login = async email => {
        await page.locator('input[type=email]').fill(email);
        await page.locator('input[type=password]').fill(env.PHASE5_FIXTURE_PASSWORD);
        await page.locator('button[type=submit]').click();
    };
    const logout = async () => {
        await page.setViewportSize({ width: 1280, height: 720 });
        await page.getByRole('button', { name: 'Đăng xuất' }).click();
        await expect.poll(() => page.evaluate(() => localStorage.getItem('token'))).toBeNull();
    };
    const verifyAppointment = async () => {
        const appointment = page.getByRole('region', { name: 'Thông tin lịch khám' });
        for (const value of [/^Fixture \d+$/, '06/05/2032', '13:00–13:30']) {
            await expect(appointment.getByText(value, { exact: true })).toBeVisible();
        }
    };
    await login(env.PHASE5_FIXTURE_EMAIL);
    await expect(page).toHaveURL(`${frontend}${payment}`);
    await verifyAppointment();
    const pay = page.getByRole('button', { name: 'Thanh toán qua VNPAY' });
    await expect(pay).toBeVisible();
    await page.screenshot({ path: evidenceDir ? resolve(evidenceDir, 'smoke-payment-desktop.png') : '../target/phase5-payment-desktop.png', fullPage: true });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.screenshot({ path: evidenceDir ? resolve(evidenceDir, 'smoke-payment-mobile.png') : '../target/phase5-payment-mobile.png', fullPage: true });
    await pay.click();
    await expect(page).toHaveURL(/^https:\/\/sandbox\.vnpayment\.vn\/paymentv2/);
    const ref = new URL(page.url()).searchParams.get('vnp_TxnRef');
    await page.goto(`${frontend}/patient/payment/return?vnp_ResponseCode=00`);
    await expect(page.getByText('Đang xác minh thanh toán với hệ thống.')).toBeVisible();
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toHaveCount(0);

    const params = new URLSearchParams({
        vnp_TmnCode: env.PHASE5_MERCHANT, vnp_TxnRef: ref, vnp_TransactionNo: env.PHASE5_TRANSACTION_NO,
        vnp_Amount: '5000000', vnp_ResponseCode: '00', vnp_TransactionStatus: '00',
        vnp_PayDate: '20310506090101', vnp_OrderInfo: 'Dat coc'
    });
    params.sort();
    const signed = createHmac('sha512', env.PHASE5_GATEWAY_KEY).update(params.toString()).digest('hex');
    const sendIpn = async hash => {
        const response = await page.request.get(`${api}/payments/vnpay/ipn?${params}&vnp_SecureHash=${hash}`);
        expect(response.ok()).toBeTruthy();
        return (await response.json()).RspCode;
    };
    expect(await sendIpn('0'.repeat(128))).toBe('97');
    expect(await sendIpn(signed)).toBe('00');
    expect(await sendIpn(signed)).toBe('02');
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toBeVisible();
    await page.reload();
    await verifyAppointment();
    await expect(page.getByText(/Đã ghi nhận đặt cọc/)).toBeVisible();
    await page.getByRole('link', { name: /lịch sử khám/i }).last().click();
    await expect(page.getByRole('button', { name: 'Hủy lịch' })).toBeEnabled();
    await page.getByRole('button', { name: 'Hủy lịch' }).click();
    await page.getByLabel('Lý do hủy').fill('Hủy fixture Phase 5');
    await page.getByRole('button', { name: 'Xác nhận hủy' }).click();
    await expect(page.getByText(/Chờ hoàn tiền/)).toBeVisible();
    await logout();
    for (const [email, route] of [[env.PHASE5_DOCTOR_EMAIL, '/doctor'], [env.PHASE5_RECEPTION_EMAIL, '/reception'], [env.PHASE5_ADMIN_EMAIL, '/admin']]) {
        await page.goto(`${frontend}/login`);
        await login(email);
        await expect(page).toHaveURL(`${frontend}${route}`);
        if (route !== '/admin') {
            await page.goto(`${frontend}${payment}`);
            await expect(page).toHaveURL(`${frontend}/`);
            await logout();
        }
    }
    await page.getByRole('button', { name: 'Quản lý Lịch khám' }).click();
    const row = page.getByRole('row').filter({ hasText: `Fixture ${env.PHASE5_FIXTURE_EMAIL.match(/\d+/)[0]}` });
    await row.getByRole('button', { name: /Xem khoản cọc/ }).click();
    await expect(page.getByText(new RegExp(`Tham chiếu ${env.PHASE5_TRANSACTION_NO} · APPLIED · Chờ hoàn tiền`))).toBeVisible();
    expect(errors).toEqual([]);
    console.log(`PASS: ${evidenceDir ? 'production build' : 'Vite dev'}, four real JWT roles, signed fixture IPN, payment refresh, refund request, receipt, desktop/mobile, zero browser errors`);
} finally {
    await browser?.close();
    if (evidenceDir) await new Promise((done, reject) => vite.httpServer.close(error => error ? reject(error) : done()));
    else await vite.close();
}
