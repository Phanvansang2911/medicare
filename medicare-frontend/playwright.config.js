import { defineConfig } from '@playwright/test';
import process from 'node:process';

const port = Number(process.env.PLAYWRIGHT_PORT || 4174);
const baseURL = `http://127.0.0.1:${port}`;

export default defineConfig({
    testDir: './tests',
    outputDir: '../target/phase4-playwright',
    use: { baseURL, channel: process.env.PLAYWRIGHT_CHANNEL || 'msedge', screenshot: 'only-on-failure' },
    webServer: {
        command: `npm run dev -- --host 127.0.0.1 --port ${port} --strictPort`,
        url: baseURL,
        env: { VITE_API_BASE_URL: '/api', VITE_GOOGLE_CLIENT_ID: 'browser-fixture.apps.googleusercontent.com' },
        reuseExistingServer: false,
    },
});
