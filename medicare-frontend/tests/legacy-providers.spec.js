import { expect, test } from '@playwright/test';

const email = 'patient@example.test';
const user = { id: 9, role: 'PATIENT', email, fullName: 'Bệnh nhân fixture' };

test('Google sign-in carries the server challenge with the browser credential', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route(url => ['/api/doctors', '/api/specialties'].includes(url.pathname), route => route.fulfill({ json: [] }));
    await page.route(url => ['/api/appointments/me', '/api/notifications'].includes(url.pathname),
        route => route.fulfill({ json: { content: [], totalPages: 0 } }));
    await page.route('https://accounts.google.com/gsi/client**', route => route.fulfill({
        contentType: 'application/javascript',
        body: `window.google = { accounts: { id: {
            initialize(settings) { this.settings = settings; },
            renderButton(container, options) {
                const button = document.createElement('button');
                button.textContent = 'Google fixture';
                button.dataset.providerText = options.text;
                button.onclick = () => this.settings.callback({ credential: 'token-' + this.settings.nonce });
                container.append(button);
            }, cancel() {}
        } } };`
    }));
    await page.route('**/api/auth/google/nonce', route => route.fulfill({ json: { nonce: 'nonce-fixture', proof: 'proof-fixture' } }));
    await page.route('**/api/auth/google', async route => {
        expect(route.request().postDataJSON()).toEqual({ idToken: 'token-nonce-fixture', proof: 'proof-fixture' });
        await route.fulfill({ json: { accessToken: 'google-browser-fixture', user } });
    });
    await page.goto('/login');
    const normalLogin = page.locator('form button[type=submit]');
    const divider = page.getByText('hoặc', { exact: true });
    const google = page.getByRole('button', { name: 'Google fixture' });
    await expect(google).toHaveAttribute('data-provider-text', 'continue_with');
    expect((await normalLogin.boundingBox()).y).toBeLessThan((await divider.boundingBox()).y);
    expect((await divider.boundingBox()).y).toBeLessThan((await google.boundingBox()).y);
    await google.click();
    await expect(page).toHaveURL(/\/$/);
    expect(await page.evaluate(() => localStorage.getItem('token'))).toBe('google-browser-fixture');
    expect(errors).toEqual([]);
});

test('patient registration submits the form and returns to login', async ({ page }) => {
    await page.route('**/api/auth/register', async route => {
        const payload = route.request().postDataJSON();
        expect(payload).toMatchObject({ email, fullName: user.fullName });
        await route.fulfill({ status: 201, json: {} });
    });
    await page.route('**/api/auth/google/nonce', route => route.fulfill({ status: 503, json: {} }));
    await page.goto('/register');
    await page.locator('form input[type=text]').first().fill(user.fullName);
    await page.locator('form input[type=email]').fill(email);
    await page.locator('form input[type=password]').fill('Registration-fixture-123!');
    await page.locator('form button[type=submit]').click();
    await expect(page).toHaveURL(/\/login$/);
});

test('password reset browser flow submits email, OTP and the reset token', async ({ page }) => {
    const resetToken = 'b'.repeat(43);
    const password = 'Synthetic-reset-password!';
    await page.route('**/api/auth/forgot-password', async route => {
        expect(route.request().postDataJSON()).toEqual({ email });
        await route.fulfill({ json: {} });
    });
    await page.route('**/api/auth/verify-otp', async route => {
        expect(route.request().postDataJSON()).toEqual({ email, otp: '123456' });
        await route.fulfill({ json: { resetToken, expiresIn: 600 } });
    });
    await page.route('**/api/auth/reset-password', async route => {
        expect(route.request().postDataJSON()).toEqual({ email, resetToken, newPassword: password, confirmPassword: password });
        await route.fulfill({ json: {} });
    });
    await page.goto('/forgot-password');
    await page.locator('input[type=email]').fill(email);
    await page.locator('button[type=submit]').click();
    await page.getByPlaceholder('000000').fill('123456');
    await page.locator('button[type=submit]').click();
    await page.getByLabel('Mật khẩu mới', { exact: true }).fill(password);
    await page.getByLabel('Xác nhận mật khẩu mới', { exact: true }).fill(password);
    await page.getByRole('button', { name: 'Đặt lại mật khẩu' }).click();
    await expect(page).toHaveURL(/\/login/);
});

test('AI Assistant renders the authenticated API answer', async ({ page }) => {
    const question = 'Tôi xem lịch khám ở đâu?';
    await page.addInitScript(account => {
        localStorage.setItem('token', 'ai-browser-fixture');
        localStorage.setItem('user', JSON.stringify(account));
    }, user);
    await page.route('**/api/ai/ask', async route => {
        expect(route.request().headers().authorization).toBe('Bearer ai-browser-fixture');
        expect(route.request().postDataJSON().question).toBe(question);
        await route.fulfill({ json: { answer: 'Mở trang Lịch sử khám.', grounded: true, sources: [] } });
    });
    await page.goto('/ai-assistant');
    await page.locator('main textarea').fill(question);
    await page.locator('main button[type=submit]').click();
    await expect(page.getByText('Mở trang Lịch sử khám.')).toBeVisible();
});
