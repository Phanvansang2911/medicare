import { expect, test } from '@playwright/test';

async function signedIn(page, role) {
    await page.evaluate(currentRole => {
        localStorage.setItem('token', 'clinic-browser-fixture');
        localStorage.setItem('user', JSON.stringify({ id: 10, role: currentRole, fullName: 'Tài khoản fixture' }));
    }, role);
}

test('legacy clinic screens confirm, check in, call and complete a visit', async ({ page }) => {
    let status = 'PENDING';
    let queueStatus;
    const calls = [];
    const appointment = { id: 12, appointmentId: 12, doctorId: 5, doctorName: 'Bác sĩ fixture',
        patientName: 'Bệnh nhân fixture', startTime: '10:00', endTime: '10:30' };
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
        const path = new URL(route.request().url()).pathname;
        const method = route.request().method();
        const reply = json => route.fulfill({ json });
        if (method !== 'GET' && !path.startsWith('/api/auth/')) calls.push(path);
        switch (path) {
            case '/api/doctor/appointments': return reply([{ ...appointment, status }]);
            case '/api/doctor/appointments/12/confirm': status = 'CONFIRMED'; return reply({});
            case '/api/v2/reception/appointments': return reply({ content: [{ ...appointment, status }], totalPages: 1 });
            case '/api/v2/reception/appointments/12/check-in': status = 'ARRIVED'; queueStatus = 'WAITING'; return reply({ queueNumber: 1 });
            case '/api/v2/doctor/queue':
            case '/api/v2/reception/queue':
                return reply({ content: [{ ticketId: 8, visitId: 17, queueStatus, queueNumber: 1, patientName: appointment.patientName }], totalPages: 1 });
            case '/api/v2/doctor/queue/call-next': queueStatus = 'CALLED'; return reply({});
            case '/api/v2/doctor/visits/17/start': queueStatus = 'SERVING'; return reply({});
            case '/api/v2/doctor/visits/17/complete':
                expect(route.request().postDataJSON()).toEqual({ doctorNote: 'Ghi chú khám fixture' });
                queueStatus = 'DONE'; return reply({});
            case '/api/notifications': return reply({ content: [] });
            default: return reply([]);
        }
    });
    await page.goto('/login');
    await signedIn(page, 'DOCTOR');
    await page.goto('/doctor');
    await page.getByRole('button', { name: 'Xác nhận', exact: true }).click();
    await expect(page.getByText('Đã xác nhận', { exact: true })).toBeVisible();
    await signedIn(page, 'RECEPTIONIST');
    await page.goto('/reception');
    await page.getByRole('button', { name: 'Check-in', exact: true }).click();
    await page.getByRole('dialog', { name: 'Tiếp nhận bệnh nhân' })
        .getByRole('button', { name: 'Xác nhận tiếp nhận' }).click();
    await expect(page.getByText(/Tiếp nhận thành công/)).toBeVisible();
    await signedIn(page, 'DOCTOR');
    await page.goto('/doctor/queue');
    await page.getByRole('button', { name: 'Gọi số tiếp theo' }).click();
    await page.getByRole('button', { name: 'Bắt đầu khám' }).click();
    await page.getByLabel('Ghi chú kết quả khám').fill('Ghi chú khám fixture');
    await page.getByRole('button', { name: 'Hoàn thành khám' }).click();
    await page.getByRole('dialog', { name: 'Hoàn thành lượt khám' })
        .getByRole('button', { name: 'Xác nhận hoàn thành' }).click();
    await expect(page.getByText('Hoàn tất', { exact: true })).toBeVisible();
    expect(calls).toEqual([
        '/api/doctor/appointments/12/confirm', '/api/v2/reception/appointments/12/check-in',
        '/api/v2/doctor/queue/call-next', '/api/v2/doctor/visits/17/start', '/api/v2/doctor/visits/17/complete'
    ]);
});

test('admin welcome shows the account name with opaque text', async ({ page }) => {
    await page.goto('/login');
    await signedIn(page, 'ADMIN');
    await page.goto('/');
    const name = page.getByRole('heading', { level: 1 }).getByText('Tài khoản fixture', { exact: true });
    await expect(name).toBeVisible();
    await expect(name).not.toHaveCSS('color', 'rgba(0, 0, 0, 0)');
    await expect(page.getByRole('link', { name: 'Vào trang Quản trị' })).toHaveAttribute('href', '/admin');
});

test('doctor queue keeps the API conflict after fetching the updated queue', async ({ page }) => {
    let requested = false;
    const conflict = 'Bệnh nhân này vừa được gọi. Vui lòng kiểm tra hàng đợi.';
    await page.route(url => url.pathname.startsWith('/api/v2/doctor/queue'), route => {
        if (route.request().method() === 'POST') {
            requested = true;
            return route.fulfill({ status: 409, json: { message: conflict } });
        }
        return route.fulfill({ json: { content: [{ ticketId: 9, visitId: 9, queueNumber: 2,
            patientName: requested ? 'Danh sách đã cập nhật' : 'Bệnh nhân fixture',
            queueStatus: requested ? 'CALLED' : 'WAITING' }] } });
    });
    await page.goto('/login');
    await signedIn(page, 'DOCTOR');
    await page.goto('/doctor/queue');
    await page.getByRole('button', { name: 'Gọi số tiếp theo' }).click();
    await expect(page.getByRole('cell', { name: 'Danh sách đã cập nhật' })).toBeVisible();
    await expect(page.getByRole('alert')).toHaveText(conflict);
});

test('doctor account reads profile, work schedule and notifications', async ({ page }) => {
    await page.route(url => url.pathname.startsWith('/api/'), async route => {
        const path = new URL(route.request().url()).pathname;
        const payload = {
            '/api/doctors/me': { fullName: 'Bác sĩ hồ sơ fixture', email: 'doctor@example.test' },
            '/api/doctor/schedules': [{ id: 1, dayOfWeek: 1, startTime: '09:15:00', endTime: '10:45:00', effectiveFrom: '2031-01-01' }],
            '/api/notifications': { content: [{ id: 8, title: 'Thông báo fixture', message: 'Có lịch mới', createdAt: '2031-01-01T00:00:00Z' }] }
        };
        await route.fulfill({ json: payload[path] ?? [] });
    });
    await page.goto('/login');
    await signedIn(page, 'DOCTOR');
    await page.goto('/profile');
    await expect(page.getByRole('heading', { name: 'Bác sĩ hồ sơ fixture', exact: true })).toBeVisible();
    await page.goto('/doctor/schedules');
    await expect(page.getByText(/09:15.*10:45/)).toBeVisible();
    await page.goto('/');
    await expect(page.getByText('Thông báo fixture', { exact: true })).toBeVisible();
});
