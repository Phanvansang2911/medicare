import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { connect } from 'node:net';
import { after, before, test } from 'node:test';
import { createIpnProxy } from './vnpay-ipn-proxy.mjs';

const IPN = '/api/payments/vnpay/ipn';
const received = [];
let upstream, proxy, port;

async function listen(server) {
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    return server.address().port;
}

before(async () => {
    upstream = createServer((req, res) => {
        received.push({ method: req.method, url: req.url, headers: req.headers });
        if (req.url === `${IPN}?timeout=1`) return;
        res.writeHead(200, { 'Content-Type': 'application/json', 'Set-Cookie': 'fixture=not-forwarded' });
        res.end(req.url === `${IPN}?large=1` ? 'x'.repeat(4097) : '{"RspCode":"97"}');
    });
    proxy = createIpnProxy(await listen(upstream));
    port = await listen(proxy);
});

after(async () => {
    await Promise.all([proxy, upstream].map(server => new Promise(resolve => server.close(resolve))));
});

async function send(method, target, headers = '') {
    const conn = connect(port, '127.0.0.1');
    conn.setTimeout(6500, () => conn.destroy(new Error('No proxy response')));
    await once(conn, 'connect');
    conn.write(`${method} ${target} HTTP/1.1\r\nHost: local\r\nConnection: close\r\n${headers}\r\n`);
    let value = '';
    for await (const chunk of conn) value += chunk.toString('utf8');
    return { status: Number(value.split(' ')[1]), value };
}

test('forwards the exact raw query, keeps application response and strips client identity headers', async () => {
    const target = `${IPN}?vnp_a=%2f%2F+%20&vnp_a=two&vnp_empty=&vnp_t=z%26x`;
    const response = await send('GET', target, 'Authorization: Bearer fixture\r\nCookie: ignored=1\r\nX-Forwarded-For: 192.0.2.1\r\n');
    assert.equal(response.status, 200);
    assert.match(response.value, /"RspCode":"97"/);
    assert.match(response.value, /Cache-Control: no-store/i);
    assert.doesNotMatch(response.value, /set-cookie:|vnp_a|Bearer/i);
    const upstreamRequest = received.at(-1);
    assert.equal(upstreamRequest.url, target);
    assert.equal(upstreamRequest.method, 'GET');
    for (const key of ['authorization', 'cookie', 'x-forwarded-for']) assert.equal(upstreamRequest.headers[key], undefined);
});

test('denies all alternative methods on the IPN path', async () => {
    const beforeCount = received.length;
    for (const method of ['POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS', 'TRACE']) {
        const response = await send(method, IPN);
        assert.equal(response.status, 405, method);
        assert.match(response.value, /Allow: GET/i);
    }
    assert.equal(received.length, beforeCount);
});

test('denies application endpoints and noncanonical or encoded paths without normalizing', async () => {
    const beforeCount = received.length;
    for (const target of ['/', '/api/auth/login', '/api/admin/appointments', '/swagger-ui/index.html', '/v3/api-docs',
        '/actuator/health', '/debug', '/@vite/client', `${IPN}/`, `${IPN};p=1`, `${IPN}/..`,
        '/api/payments/./vnpay/ipn', '/api/payments//vnpay/ipn', '/api/payments/vnpay/%69pn',
        '/api/payments/vnpay%2fipn', '/api/payments/vnpay/%2569pn', '/api/payments/vnpay%5cipn',
        '/api/payments/vnpay/ipn%3fignored', `/x/..${IPN}`, `http://local${IPN}`]) {
        assert.equal((await send('GET', target)).status, 404, target);
    }
    assert.equal(received.length, beforeCount);
});

test('rejects request bodies, expect, oversized queries and oversized upstream replies', async () => {
    const beforeCount = received.length;
    assert.equal((await send('GET', IPN, 'Content-Length: 1\r\n')).status, 400);
    assert.equal((await send('GET', IPN, 'Transfer-Encoding: chunked\r\n')).status, 400);
    assert.equal((await send('GET', IPN, 'Expect: 100-continue\r\nContent-Length: 1\r\n')).status, 417);
    assert.equal((await send('GET', `${IPN}?${'x'.repeat(4097)}`)).status, 414);
    assert.equal(received.length, beforeCount);
    assert.equal((await send('GET', `${IPN}?large=1`)).status, 502);
});

test('closes a stalled upstream with a bounded timeout and no request data in the response', async () => {
    const response = await send('GET', `${IPN}?timeout=1`);
    assert.equal(response.status, 504);
    assert.doesNotMatch(response.value, /timeout=1/);
});
