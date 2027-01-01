import { chromium, expect } from '@playwright/test';
import { createHash, randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { fileURLToPath } from 'node:url';
import { createQaWebProxy } from '../../tools/vnpay-web-qa-proxy.mjs';

const origin = 'http://127.0.0.1:18087';
const token = randomBytes(32).toString('base64url');
const proxy = createQaWebProxy({ origin, tokenHash: createHash('sha256').update(token).digest('hex'),
    dist: fileURLToPath(new URL('../dist', import.meta.url)) });
const provider = createServer((_req, res) => {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', Connection: 'close' });
    res.end(`<a href="${origin}/patient/payment/return?vnp_ResponseCode=00">Quay lại MediCare</a>`);
});
proxy.listen(18087, '127.0.0.1');
await once(proxy, 'listening');
provider.listen(0, 'localhost');
await once(provider, 'listening');
let browser;
try {
    browser = await chromium.launch({ channel: 'msedge' });
    const page = await browser.newPage();
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto(origin + '/');
    await expect(page.getByRole('heading', { name: 'MediCare Sandbox', exact: true })).toBeVisible();
    await page.getByRole('link', { name: 'Khu vực tester' }).click();
    await page.getByLabel('Mã truy cập').fill(token);
    const submit = page.waitForResponse(response => response.url().endsWith('/tester/sign-in') && response.request().method() === 'POST');
    await page.getByRole('button', { name: 'Tiếp tục' }).click();
    expect((await submit).status()).toBe(303);
    await expect(page).toHaveURL(origin + '/login');
    await expect(page.locator('input[type=email]')).toBeVisible();
    const cookie = (await page.context().cookies()).find(c => c.name === '__Host-medicare_qa');
    expect(cookie).toMatchObject({ secure: true, httpOnly: true, sameSite: 'Lax' });
    const available = await page.evaluate(async () => {
        const response = await fetch('/api/specialties');
        return response.ok && Array.isArray(await response.json());
    });
    expect(available).toBe(true);

    // localhost and 127.0.0.1 are different sites; both can be tested on loopback.
    await page.goto(`http://localhost:${provider.address().port}/fixture-return`);
    const [response] = await Promise.all([
        page.waitForResponse(r => new URL(r.url()).pathname === '/patient/payment/return', { timeout: 8000 }),
        page.getByRole('link', { name: 'Quay lại MediCare' }).click()
    ]);
    expect(response.status()).toBe(200);
    expect(await response.request().headerValue('sec-fetch-site')).toBe('cross-site');
    await expect(page).toHaveURL(/127\.0\.0\.1:18087\/login/);
    expect(errors).toEqual([]);
    console.log('PASS browser: landing, Secure/HttpOnly/Lax cookie, production SPA, real QA API and simulated cross-site return');
} finally {
    await browser?.close();
    await Promise.all([proxy, provider].map(server => new Promise(done => server.close(done))));
}
