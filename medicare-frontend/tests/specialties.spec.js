import { expect, test } from '@playwright/test';

const specialties = [
    { id: 1, name: 'Nội khoa', description: 'Khám nội khoa.' },
    { id: 2, name: 'Tim mạch', description: 'Tư vấn và theo dõi huyết áp, nhịp tim và các vấn đề tim mạch định kỳ.' },
    { id: 3, name: 'Nhi khoa', description: 'Theo dõi sức khỏe và phát triển của trẻ.' },
    { id: 4, name: 'Đã ngừng hoạt động', active: false },
];

test('specialty cards share API counts, icons and alignment across both pages', async ({ page }) => {
    await page.route('**/api/specialties', route => route.fulfill({ json: specialties }));
    await page.route('**/api/doctors', route => route.fulfill({ json: [
        { id: 1, fullName: 'Bác sĩ An', specialtyId: 1, active: true },
        { id: 2, fullName: 'Bác sĩ Bình', specialtyId: 2, active: true },
        { id: 3, fullName: 'Bác sĩ Hòa', specialtyId: 2, active: true },
    ] }));
    const cards = page.locator('.dd-specialty-card');
    const bounds = () => cards.evaluateAll(elements => elements.map(element => {
        const { x, y, width, height } = element.getBoundingClientRect();
        return { x, y, width, height, cta: element.querySelector('.dd-specialty-cta').getBoundingClientRect().top };
    }));
    for (const route of ['/', '/specialties']) {
        await page.setViewportSize({ width: 1440, height: 960 });
        await page.goto(route);
        await expect(cards).toHaveCount(3);
        await expect(cards.locator('.dd-specialty-count')).toHaveText(['1 bác sĩ', '2 bác sĩ', '0 bác sĩ']);
        expect(await cards.locator('.dd-specialty-symbol svg').evaluateAll(elements => elements.map(element => element.dataset.icon)))
            .toEqual(['stethoscope', 'heartPulse', 'baby']);
        const [first, second, third] = await bounds();
        expect(second.x).toBeGreaterThan(first.x);
        expect(third.x).toBeGreaterThan(second.x);
        for (const other of [second, third]) {
            expect(Math.abs(other.width - first.width)).toBeLessThan(1);
            expect(other.height).toBe(first.height);
            expect(other.cta).toBe(first.cta);
        }
        await page.setViewportSize({ width: 768, height: 900 });
        const tablet = await bounds();
        expect(tablet[1].x).toBeGreaterThan(tablet[0].x);
        expect(tablet[2].y).toBeGreaterThan(tablet[0].y);
        await page.setViewportSize({ width: 390, height: 844 });
        const mobile = await bounds();
        expect(mobile[1].x).toBe(mobile[0].x);
        expect(mobile[2].y).toBeGreaterThan(mobile[1].y);
    }
});

test('home specialty section loads, handles an API failure, and retries to an empty state', async ({ page }) => {
    await page.route('**/api/doctors', route => route.fulfill({ json: [] }));
    let release;
    const firstResponse = new Promise(resolve => { release = resolve; });
    let requests = 0;
    await page.route('**/api/specialties', async route => {
        if (++requests === 1) {
            await firstResponse;
            return route.fulfill({ status: 503, json: {} });
        }
        return route.fulfill({ json: [] });
    });
    await page.goto('/');
    await expect(page.getByText('Đang tải chuyên khoa…')).toBeAttached();
    release();
    await expect(page.getByRole('alert')).toContainText('Không thể tải danh sách chuyên khoa');
    await page.getByRole('button', { name: 'Thử lại' }).click();
    await expect(page.getByText('Chưa có chuyên khoa đang hoạt động.')).toBeVisible();
    await expect(page.locator('.dd-specialty-card')).toHaveCount(0);
});
