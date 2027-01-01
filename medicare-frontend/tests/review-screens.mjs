// Visual review only. Responses are intercepted in this browser and never enter the application or database.
import { copyFile, mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { chromium } from '@playwright/test';
import { preview } from 'vite';

const doctor = { id: 5, fullName: 'Nguyễn Minh Anh', degree: 'BS. CKI', specialtyId: 1, specialtyName: 'Nội khoa',
    description: 'Khám và tư vấn các bệnh lý nội khoa.', email: 'doctor@example.test', active: true };
const specialties = [{ id: 1, name: 'Nội khoa' }, { id: 2, name: 'Tim mạch' }, { id: 3, name: 'Nhi khoa' }];
const date = '2031-04-05';
const expiresAt = '2031-04-05T03:15:00Z';
const patient = { fullName: 'Trần Minh Hà', email: 'patient@example.test', phone: '0900000000' };
const appointment = { id: 456, appointmentId: 456, doctorId: 5, doctorName: doctor.fullName,
    patientName: patient.fullName, patientPhone: patient.phone, specialtyName: 'Nội khoa', slotDate: date,
    startTime: '10:00', endTime: '10:30', reason: 'Khám định kỳ', status: 'PENDING', depositId: 1,
    deposit: { status: 'PAID', amountVnd: 50000, currency: 'VND' } };
const slots = [{ id: 10, status: 'AVAILABLE', startTime: '10:00', endTime: '10:30' },
    { id: 11, status: 'AVAILABLE', startTime: '10:30', endTime: '11:00' }];
const success = { appointmentId: 456, appointmentStatus: 'PENDING', depositStatus: 'PAID',
    attemptStatus: 'SUCCEEDED', doctorName: doctor.fullName, slotDate: date,
    startTime: '10:00', endTime: '10:30', amountVnd: 50000, currency: 'VND', refunds: [], actions: {} };
const checkout = { ...success, appointmentStatus: 'PENDING_PAYMENT', depositStatus: 'PENDING', attemptStatus: null,
    holdExpiresAt: expiresAt, serverTime: '2031-04-05T03:00:00Z', actions: { cancel: true } };
const queue = { content: [{ ticketId: 2, visitId: 2, queueNumber: 1, queueStatus: 'WAITING',
    patientName: patient.fullName, appointmentId: appointment.id }], totalPages: 1 };
const clinic = { content: [appointment], totalElements: 1, totalPages: 1 };
const doctors = [doctor, { ...doctor, id: 6, fullName: 'Phạm Thu Lan', specialtyId: 2, specialtyName: 'Tim mạch' },
    { ...doctor, id: 7, fullName: 'Lê Hoàng Nam', specialtyId: 3, specialtyName: 'Nhi khoa' }];

const screens = [
    ['home', 'Trang chủ', '/', null],
    ['login', 'Đăng nhập', '/login', null],
    ['register', 'Đăng ký', '/register', null],
    ['otp', 'Xác thực OTP', '/forgot-password', null],
    ['specialties', 'Chuyên khoa', '/specialties', null],
    ['doctors', 'Danh sách bác sĩ', '/doctors', null],
    ['doctor-profile', 'Chi tiết bác sĩ', '/doctors/5', null],
    ['patient', 'Tổng quan bệnh nhân', '/', 'PATIENT'],
    ['booking', 'Đặt lịch khám', '/patient', 'PATIENT'],
    ['payment', 'Thanh toán VNPAY', '/patient/appointments/456/payment', 'PATIENT'],
    ['payment-return', 'Kết quả thanh toán', '/patient/payment/return', 'PATIENT'],
    ['history', 'Lịch sử khám', '/patient/history', 'PATIENT'],
    ['profile', 'Hồ sơ cá nhân', '/profile', 'PATIENT'],
    ['assistant', 'Trợ lý AI', '/ai-assistant', 'PATIENT'],
    ['doctor-home', 'Tổng quan bác sĩ', '/', 'DOCTOR'],
    ['doctor-appointments', 'Lịch hẹn bác sĩ', '/doctor', 'DOCTOR'],
    ['doctor-schedules', 'Ca làm việc', '/doctor/schedules', 'DOCTOR'],
    ['doctor-queue', 'Hàng đợi khám', '/doctor/queue', 'DOCTOR'],
    ['reception', 'Quầy tiếp nhận', '/reception', 'RECEPTIONIST'],
    ['admin', 'Tổng quan quản trị', '/admin', 'ADMIN'],
    ['receipt', 'Chi tiết giao dịch', '/admin', 'ADMIN'],
];

const finalReview = process.argv.includes('--final');
const polishReview = process.argv.includes('--polish');
const earlierReview = resolve(polishReview ? '../target/phase6a-final/gallery' : '../target/phase6a-review');
const finalRoot = resolve(polishReview ? '../target/phase6a-polish' : '../target/phase6a-final');
const root = finalReview ? resolve(finalRoot, 'gallery') : earlierReview;
const stages = process.argv.includes('--after-only') ? ['after'] : ['before', 'after'];
const viewports = { desktop: { width: 1440, height: 960 }, mobile: { width: 390, height: 844 } };
const extraWidths = [360, 768, 1024, 1920];
const errors = [];
const layoutChecks = [];
await mkdir(root, { recursive: true });
const browser = await chromium.launch({ channel: 'msedge' });

async function checkWidth(page, screen, width) {
    const dimensions = await page.evaluate(async () => {
        let previous;
        let stable = 0;
        for (let frame = 0; frame < 12 && stable < 3; frame++) {
            await new Promise(done => requestAnimationFrame(done));
            const current = { viewport: innerWidth, document: document.documentElement.scrollWidth };
            stable = previous?.viewport === current.viewport && previous?.document === current.document ? stable + 1 : 0;
            previous = current;
        }
        return previous;
    });
    const passed = dimensions.viewport === width && dimensions.document <= width;
    layoutChecks.push({ screen, width, viewport: dimensions.viewport, document: dimensions.document, passed });
    return passed;
}

async function checkKeyboard(page, screen, width) {
    if (screen === 'home' && width === 390) {
        await page.keyboard.press('Tab');
        const skip = page.getByRole('link', { name: 'Đến nội dung chính' });
        if (!await skip.evaluate(element => element === document.activeElement && getComputedStyle(element).clipPath === 'none')) {
            throw new Error('Skip link is not visibly focused on first Tab.');
        }
        await page.keyboard.press('Enter');
        if (!await page.locator('#main-content').evaluate(element => element === document.activeElement)) throw new Error('Skip link did not move focus to main.');
        const menu = page.getByRole('button', { name: 'Mở menu' });
        const size = await menu.boundingBox();
        if (!size || size.width < 44 || size.height < 44) throw new Error('Mobile menu touch target is smaller than 44 px.');
        await menu.focus();
        await page.keyboard.press('Enter');
        const firstLink = page.getByRole('navigation', { name: 'Điều hướng chính' }).getByRole('link').first();
        await firstLink.waitFor();
        await page.waitForFunction(() => document.activeElement === document.querySelector('#mc-nav-links a'));
        if (!await firstLink.evaluate(element => element === document.activeElement && getComputedStyle(element).outlineStyle !== 'none')) {
            throw new Error('Opening mobile navigation did not visibly focus the first link.');
        }
        await page.keyboard.press('Escape');
        if (await menu.getAttribute('aria-expanded') !== 'false' || !await menu.evaluate(element => element === document.activeElement)) {
            throw new Error('Escape did not close mobile navigation and restore focus.');
        }
    }
    if (screen === 'admin') {
        const opener = page.getByRole('button', { name: 'Thêm Bác sĩ mới' });
        await opener.focus();
        await page.keyboard.press('Enter');
        const dialog = page.getByRole('dialog', { name: 'Thêm Bác sĩ mới' });
        await dialog.waitFor();
        await page.keyboard.press('Tab');
        if (!await dialog.evaluate(element => element.contains(document.activeElement) && element.getBoundingClientRect().width <= innerWidth)) {
            throw new Error('Focus or layout escapes the admin form modal.');
        }
        await page.keyboard.press('Escape');
        await dialog.waitFor({ state: 'hidden' });
        if (!await opener.evaluate(element => element === document.activeElement)) throw new Error('Modal did not return focus to its opener.');
    }
}

async function capture(stage) {
    const outDir = finalReview ? resolve(finalRoot, 'build') : resolve(`../target/phase6a-${stage}`);
    const server = await preview({ build: { outDir },
        preview: { host: '127.0.0.1', port: 4192, strictPort: true } });
    try {
        for (const [device, viewport] of Object.entries(viewports)) {
            for (const [name, label, path, role] of screens) {
                const page = await browser.newPage({ viewport, locale: 'vi-VN', timezoneId: 'Asia/Ho_Chi_Minh', reducedMotion: 'reduce' });
                const issues = [];
                page.on('pageerror', error => issues.push(error.message));
                page.on('console', message => { if (message.type() === 'error') issues.push(message.text()); });
                try {
                    if (role) await page.addInitScript(({ role, user, returned }) => {
                        localStorage.setItem('token', 'visual-fixture');
                        localStorage.setItem('user', JSON.stringify({ id: 1, role, ...user }));
                        if (returned) sessionStorage.setItem('medicare.vnpay.return', JSON.stringify({ id: 456, owner: '1' }));
                    }, { role, user: role === 'DOCTOR' ? doctor : patient, returned: name === 'payment-return' });
                    await page.route(url => url.pathname.startsWith('/api/'), route => {
                        const payloads = {
                            '/doctors': doctors, '/doctors/5': doctor, '/specialties': specialties,
                            '/appointments/me': clinic, '/appointments/456/deposit': name === 'payment' ? checkout : success,
                            '/patients/me': patient, '/doctors/me': doctor, '/doctor/appointments': [appointment],
                            '/doctor/schedules': [{ id: 1, dayOfWeek: 1, startTime: '08:00', endTime: '12:00', effectiveFrom: date }],
                            '/notifications': { content: [{ id: 1, title: 'Lịch khám mới', message: 'Kiểm tra lịch hẹn hôm nay', createdAt: '2031-04-05T03:00:00Z' }] },
                            '/v2/doctor/queue': queue, '/v2/reception/queue': queue, '/v2/reception/appointments': clinic,
                            '/admin/doctors': doctors, '/admin/appointments': clinic, '/auth/forgot-password': {},
                            '/doctors/5/slots': slots, '/appointments/deposit-quote': { required: true, amountVnd: 50000, currency: 'VND', holdSeconds: 900, quoteVersion: 'visual' },
                            '/admin/deposit-payments/1': { depositId: 1, provider: 'VNPAY', payment: success,
                                attempts: [{ attemptId: 2, status: 'SUCCEEDED' }], refunds: [], events: [],
                                receipts: [{ receiptId: 346, attemptId: 2, amountVnd: 50000, gatewayTransactionNo: '00555', disposition: 'APPLIED' }] },
                        };
                        const resource = new URL(route.request().url()).pathname.slice(4);
                        return route.fulfill({ json: payloads[resource] ?? [] });
                    });
                    await page.goto(`http://127.0.0.1:4192${path}`);
                    const main = page.locator('main.medicare-main');
                    await main.getByRole('heading').first().waitFor({ timeout: 7000 });
                    if (name === 'otp') {
                        await page.getByRole('textbox', { name: 'Địa chỉ email' }).fill(patient.email);
                        await page.getByRole('button', { name: 'Gửi mã xác thực' }).click();
                        await page.getByLabel('Mã xác thực gồm 6 chữ số').waitFor();
                    }
                    if (name === 'booking') {
                        await main.locator('select').nth(0).selectOption('1');
                        await main.locator('select').nth(1).selectOption('5');
                        await main.getByRole('button', { name: '10:00' }).click();
                        await main.getByText(/Giữ chỗ 15 phút/).waitFor();
                    }
                    if (name === 'receipt') {
                        await main.getByRole('button', { name: 'Quản lý Lịch khám' }).click();
                        await main.getByRole('button', { name: 'Xem khoản cọc #1' }).click();
                        await main.getByText(/Tham chiếu 00555/).waitFor();
                    }
                    await page.waitForLoadState('networkidle');
                    await page.evaluate(async () => {
                        await document.fonts.ready;
                        window.scrollTo(0, 0);
                    });
                    await page.screenshot({ path: resolve(root, `${stage}-${device}-${name}.png`), fullPage: true, animations: 'disabled' });
                    if (!await checkWidth(page, name, viewport.width)) issues.push(`viewport overflow at ${viewport.width}px`);
                    if (finalReview && device === 'desktop') {
                        for (const width of extraWidths) {
                            await page.setViewportSize({ width, height: 900 });
                            if (!await checkWidth(page, name, width)) issues.push(`viewport overflow at ${width}px`);
                        }
                        await page.setViewportSize(viewport);
                    }
                    if (finalReview) await checkKeyboard(page, name, viewport.width);
                    if (issues.length) errors.push({ stage, device, name, issues });
                    console.log(`${stage} ${device} ${label}: ${issues.length ? issues.join(' | ') : 'OK'}`);
                } catch (error) {
                    errors.push({ stage, device, name, issues: [error.message.split('\n')[0]] });
                    console.error(`${stage} ${device} ${label}: ${error.message.split('\n')[0]}`);
                } finally {
                    await page.close();
                }
            }
        }
    } finally {
        await new Promise((done, reject) => server.httpServer.close(err => err ? reject(err) : done()));
    }
}

try {
    if (finalReview) {
        for (const [name] of screens) for (const device of Object.keys(viewports)) {
            const file = `before-${device}-${name}.png`;
            const earlierFile = polishReview ? `after-${device}-${name}.png` : file;
            await copyFile(resolve(earlierReview, earlierFile), resolve(root, file));
        }
        await capture('after');
    } else for (const stage of stages) await capture(stage);
} finally {
    await browser.close();
}

await writeFile(resolve(root, 'checks.json'), JSON.stringify(errors, null, 2));
if (finalReview) await writeFile(resolve(root, 'viewport-checks.json'), JSON.stringify(layoutChecks, null, 2));
const gallery = screens.map(([name, label]) => `<section><h2>${label}</h2><div>${Object.keys(viewports).flatMap(device =>
    ['before', 'after'].map(stage => {
        const file = `${stage}-${device}-${name}.png`;
        const caption = `${stage === 'before' ? 'Trước' : 'Sau'} · ${device === 'mobile' ? 'Điện thoại' : 'Máy tính'}`;
        return `<a href="${file}"><strong>${caption}</strong><img src="${file}" loading="lazy" alt="${label} ${caption}"></a>`;
    })).join('')}</div></section>`).join('');
await writeFile(resolve(root, 'index.html'), `<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>MediCare Phase 6A</title><style>body{font:16px system-ui;background:#f4f8fa;color:#142c3d;margin:32px}section{margin-block:28px}section div{display:grid;grid-template-columns:repeat(auto-fit,minmax(215px,1fr));gap:12px}a{display:grid;align-content:start;background:white;padding:8px;border:1px solid #dbe6ec;border-radius:9px;color:#1754ad;overflow:hidden}img{width:100%;height:340px;object-fit:cover;object-position:top;margin-top:8px}</style><h1>MediCare Phase 6A</h1><p>Ảnh chụp từ production build với dữ liệu kiểm thử Playwright. Mở từng ảnh để xem toàn màn hình.</p>${gallery}</html>`);
if (errors.some(error => error.stage === 'after')) process.exitCode = 1;
