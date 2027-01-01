import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { createQaWebProxy } from './vnpay-web-qa-proxy.mjs';

const ORIGIN = 'https://medicare-fixture.tail-test.ts.net';
const RETURN = '/patient/payment/return';
const SIGN_IN = '/tester/sign-in';

async function listen(server) {
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    return server.address().port;
}

async function fixture(t) {
    const token = randomBytes(32).toString('base64url');
    const calls = [];
    let time = 0;
    const upstream = createServer((req, res) => {
        calls.push({ url: req.url, headers: req.headers, method: req.method });
        res.writeHead(200, { 'Content-Type': 'application/json', 'Set-Cookie': 'ignored=1' });
        res.end('{"status":"fixture"}');
    });
    const upstreamPort = await listen(upstream);
    const dist = fileURLToPath(new URL('../medicare-frontend/dist', import.meta.url));
    const proxy = createQaWebProxy({ origin: ORIGIN, tokenHash: createHash('sha256').update(token).digest('hex'), dist,
        upstreamPort, ttl: 2, now: () => time });
    const port = await listen(proxy);
    t.after(async () => Promise.all([proxy, upstream].map(server => new Promise(done => server.close(done)))));
    const send = (route, init) => fetch(`http://127.0.0.1:${port}${route}`, { redirect: 'manual', ...init });
    const login = async (route = SIGN_IN) => send(route, { method: 'POST', headers: { Origin: ORIGIN }, body: new URLSearchParams({ token }) });
    const session = async () => (await login()).headers.get('set-cookie').split(';')[0];
    return { send, login, session, calls, advance: ms => { time += ms; } };
}

test('public landing is static and unauthenticated routes, assets and APIs are gated', async t => {
    const { send, calls } = await fixture(t);
    const landing = await send('/');
    assert.equal(landing.status, 200);
    assert.match(await landing.text(), /MediCare Sandbox/);
    assert.equal((await send('/patient')).headers.get('location'), SIGN_IN);
    assert.equal((await send('/assets/example.js')).status, 401);
    assert.equal((await send('/api/appointments/me')).status, 401);
    assert.equal(calls.length, 0);
});

test('tester session uses a secure host-only cookie and serves the production SPA', async t => {
    const { login, send } = await fixture(t);
    const response = await login();
    assert.equal(response.status, 303);
    const cookie = response.headers.get('set-cookie');
    assert.match(cookie, /^__Host-medicare_qa=[\w-]+; Path=\/; Secure; HttpOnly; SameSite=Lax; Max-Age=2$/);
    const app = await send('/login', { headers: { Cookie: cookie.split(';')[0] } });
    assert.equal(app.status, 200);
    const source = (await app.text()).match(/src="(\/assets\/[^" ]+\.js)"/)?.[1];
    assert.ok(source, 'production JS bundle must exist');
    assert.equal((await send(source, { headers: { Cookie: cookie.split(';')[0] } })).status, 200);
});

test('cross-site login, logout and API mutations fail, valid JWT survives the proxy', async t => {
    const { send, session, calls } = await fixture(t);
    const cookie = await session();
    for (const route of [SIGN_IN, '/tester/sign-out', '/api/appointments/1/deposit/checkout']) {
        assert.equal((await send(route, { method: 'POST', headers: { Origin: 'https://unrelated.test', Cookie: cookie } })).status, 403);
    }
    assert.equal((await send('/api/appointments', { method: 'POST', headers: { Cookie: cookie } })).status, 403);
    assert.equal(calls.length, 0);
    const result = await send('/api/appointments?fixture=%2F', { method: 'POST', headers: {
        Origin: ORIGIN, Cookie: cookie, Authorization: 'Bearer synthetictest.jwt.token', 'Idempotency-Key': 'fixture-retry-1', 'Content-Type': 'application/json'
    }, body: '{"slotId":1}' });
    assert.equal(result.status, 200);
    assert.equal(calls[0].url, '/api/appointments?fixture=%2F');
    assert.equal(calls[0].headers.authorization, 'Bearer synthetictest.jwt.token');
    assert.equal(calls[0].headers['idempotency-key'], 'fixture-retry-1');
    assert.equal(calls[0].headers.cookie, undefined);
    assert.equal(result.headers.get('set-cookie'), null);
});

test('cross-site return can read the SPA, and an expired session resumes on a clean fixed path', async t => {
    const { send, session, login, advance, calls } = await fixture(t);
    const cookie = await session();
    const open = () => send(`${RETURN}?vnp_ResponseCode=00`, { headers: { Cookie: cookie, 'Sec-Fetch-Site': 'cross-site' } });
    let result = await open();
    assert.equal(result.status, 200);
    assert.equal(result.headers.get('referrer-policy'), 'no-referrer');
    advance(2001);
    assert.equal((await send('/api/appointments/me', { headers: { Cookie: cookie } })).status, 401);
    result = await open();
    assert.equal(result.headers.get('location'), `${SIGN_IN}?return=payment`);
    assert.equal((await login(`${SIGN_IN}?return=payment`)).headers.get('location'), RETURN);
    assert.equal((await login(`${SIGN_IN}?return=https://unrelated.test`)).headers.get('location'), '/login');
    assert.equal(calls.length, 0);
});

test('tester still cannot access operational or noncanonical paths, and logout revokes the session', async t => {
    const { send, session, calls } = await fixture(t);
    const Cookie = await session();
    for (const path of ['/swagger-ui/index.html', '/v3/api-docs', '/actuator/health', '/debug', '/@vite/client',
        '/api/payments/vnpay/ipn', '/api/admin/deposit-payments/1/%72econcile', '/api/auth/google', '/assets/example.js.map']) {
        assert.equal((await send(path, { headers: { Cookie } })).status, 404, path);
    }
    const logout = await send('/tester/sign-out', { method: 'POST', headers: { Cookie, Origin: ORIGIN } });
    assert.match(logout.headers.get('set-cookie'), /Max-Age=0/);
    assert.equal((await send('/api/appointments/me', { headers: { Cookie } })).status, 401);
    assert.equal(calls.length, 0);
});
