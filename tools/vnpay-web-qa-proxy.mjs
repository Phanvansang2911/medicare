import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { createServer, request } from 'node:http';
import { resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const LOOPBACK = '127.0.0.1';
const RETURN = '/patient/payment/return';
const GATE = '/tester/sign-in';
const COOKIE = '__Host-medicare_qa';
const BODY_LIMIT = 32768;
const RESULT_LIMIT = 2 * 1024 * 1024;
const LANDING = `<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>MediCare Sandbox</title><main><h1>MediCare Sandbox</h1><p>Môi trường kiểm thử đặt lịch và đặt cọc khám bệnh.</p><a href="${GATE}">Khu vực tester</a></main></html>`;
const MIME = { js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml', png: 'image/png', jpg: 'image/jpeg',
    jpeg: 'image/jpeg', webp: 'image/webp', avif: 'image/avif', ico: 'image/x-icon', woff2: 'font/woff2', woff: 'font/woff' };

function apiAllowed(method, path) {
    if (method === 'GET') return /^\/api\/(?:specialties|doctors(?:\/[1-9]\d*(?:\/slots)?)?|appointments\/(?:me|deposit-quote|[1-9]\d*\/(?:deposit|history))|admin\/(?:appointments|doctors|deposit-payments\/[1-9]\d*))$/.test(path);
    if (method === 'POST') return /^\/api\/(?:auth\/login|appointments(?:\/[1-9]\d*\/deposit\/checkout)?|admin\/deposit-payments\/[1-9]\d*\/reconcile)$/.test(path);
    return method === 'PATCH' && /^\/api\/appointments\/[1-9]\d*\/(cancel|reschedule)$/.test(path);
}

function reply(res, code, body = '', headers = {}) {
    if (res.destroyed || res.writableEnded) return;
    res.writeHead(code, { 'Cache-Control': 'no-store', 'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff', 'X-Frame-Options': 'DENY', Connection: 'close', ...headers });
    res.end(body);
}

function reject(res, code) {
    reply(res, code, JSON.stringify({ error: code }), { 'Content-Type': 'application/json' });
}

async function bodyOf(req) {
    let length = 0;
    const chunks = [];
    for await (const chunk of req) {
        length += chunk.length;
        if (length > BODY_LIMIT) throw new Error('Request too large');
        chunks.push(chunk);
    }
    return Buffer.concat(chunks);
}

function forward(req, res, upstreamPort, payload) {
    const headers = { Accept: 'application/json' };
    if (payload.length) {
        headers['Content-Type'] = 'application/json';
        headers['Content-Length'] = payload.length;
    }
    if (/^Bearer [\w.-]{1,4096}$/.test(req.headers.authorization ?? '')) headers.Authorization = req.headers.authorization;
    if (/^[a-zA-Z0-9-]{1,128}$/.test(req.headers['idempotency-key'] ?? '')) headers['Idempotency-Key'] = req.headers['idempotency-key'];
    const upstream = request({ hostname: LOOPBACK, port: upstreamPort, path: req.url, method: req.method, headers, agent: false }, source => {
        const type = source.headers['content-type'] ?? '';
        if ((source.statusCode >= 300 && source.statusCode < 400) || (type && !/^application\/(?:json|problem\+json)(?:;|$)/i.test(type))) {
            reject(res, 502);
            source.destroy();
            return;
        }
        const chunks = [];
        let length = 0;
        source.on('data', chunk => {
            length += chunk.length;
            if (length > RESULT_LIMIT) { reject(res, 502); source.destroy(); }
            else chunks.push(chunk);
        });
        source.on('end', () => reply(res, source.statusCode, Buffer.concat(chunks), { 'Content-Type': 'application/json' }));
        source.on('error', () => reject(res, 502));
    });
    const timer = setTimeout(() => { reject(res, 504); upstream.destroy(); }, 8000);
    res.once('close', () => { clearTimeout(timer); upstream.destroy(); });
    upstream.on('error', () => reject(res, 502));
    upstream.end(payload);
}

export function createQaWebProxy({ origin, tokenHash, dist, upstreamPort = 18085, ttl = 3600, now = Date.now }) {
    if (!/^https:\/\/[a-z\d][a-z\d.-]*\.ts\.net$/.test(origin ?? '') && origin !== 'http://127.0.0.1:18087') throw new Error('Set the exact QA web origin');
    if (!/^[a-f\d]{64}$/.test(tokenHash ?? '')) throw new Error('Set QA_TESTER_TOKEN_SHA256');
    if (!Number.isInteger(upstreamPort) || upstreamPort < 1024 || upstreamPort > 65535 || upstreamPort === 3306) throw new Error('Invalid QA backend port');
    const hash = Buffer.from(tokenHash, 'hex');
    const cookieAttrs = 'Path=/; Secure; HttpOnly; SameSite=Lax';
    const html = { 'Content-Type': 'text/html; charset=utf-8' };
    const sessions = new Map();
    let failed = 0;
    let resetAt = 0;

    const server = createServer({ maxHeaderSize: 8192, headersTimeout: 5000, requestTimeout: 8000, connectionsCheckingInterval: 1000 }, async (req, res) => {
        try {
            const path = req.url.split('?')[0];
            if (req.url.length > 4096 || /[^\x21-\x7e]|#/.test(req.url) || !/^\/[a-z\d/._-]*$/i.test(path) || path.includes('//')) return reject(res, 404);
            const read = req.method === 'GET' || req.method === 'HEAD';
            if (req.headers['transfer-encoding'] !== undefined || Number(req.headers['content-length'] ?? 0) > BODY_LIMIT || (read && Number(req.headers['content-length'] ?? 0) !== 0)) return reject(res, 413);
            if (!read && req.headers.origin !== origin) return reject(res, 403);
            const cookies = (req.headers.cookie ?? '').split(';').map(value => value.trim()).filter(value => value.startsWith(`${COOKIE}=`));
            const session = cookies.length === 1 ? cookies[0].slice(COOKIE.length + 1) : '';
            for (const [key, expires] of sessions) if (expires <= now()) sessions.delete(key);

            if (path === GATE && read) {
                const isReturn = req.url === `${GATE}?return=payment`;
                const action = isReturn ? `${GATE}?return=payment` : GATE;
                return reply(res, 200, `<!doctype html><html lang="vi"><meta charset="utf-8"><title>MediCare Sandbox</title><main><h1>Truy cập tester</h1><form method="post" action="${action}"><label>Mã truy cập <input type="password" name="token" required autocomplete="off"></label> <button>Tiếp tục</button></form></main></html>`,
                    { ...html, 'Referrer-Policy': 'same-origin', 'Content-Security-Policy': "default-src 'none'; form-action 'self'; frame-ancestors 'none'" });
            }
            if (path === GATE && req.method === 'POST') {
                if (req.headers['content-type']?.split(';')[0] !== 'application/x-www-form-urlencoded') return reject(res, 415);
                const fields = new URLSearchParams((await bodyOf(req)).toString('utf8'));
                if (now() >= resetAt) { failed = 0; resetAt = now() + 60000; }
                if (failed >= 10) return reject(res, 429);
                const token = fields.getAll('token');
                if (token.length !== 1 || !timingSafeEqual(createHash('sha256').update(token[0]).digest(), hash)) {
                    failed++;
                    return reject(res, 401);
                }
                sessions.delete(session);
                if (sessions.size >= 32) return reject(res, 503);
                const next = randomBytes(32).toString('base64url');
                sessions.set(next, now() + ttl * 1000);
                return reply(res, 303, '', { Location: req.url === `${GATE}?return=payment` ? RETURN : '/login',
                    'Set-Cookie': `${COOKIE}=${next}; ${cookieAttrs}; Max-Age=${ttl}` });
            }
            if (path === '/tester/sign-out' && req.method === 'POST') {
                sessions.delete(session);
                return reply(res, 303, '', { Location: '/', 'Set-Cookie': `${COOKIE}=; ${cookieAttrs}; Max-Age=0` });
            }
            if (path === '/' && read && !sessions.has(session)) return reply(res, 200, LANDING, html);

            if (path.startsWith('/api/')) {
                if (!apiAllowed(req.method, path)) return reject(res, 404);
                if (!sessions.has(session)) return reject(res, 401);
                if (!read && Number(req.headers['content-length'] ?? 0) && req.headers['content-type']?.split(';')[0] !== 'application/json') return reject(res, 415);
                return forward(req, res, upstreamPort, read ? Buffer.alloc(0) : await bodyOf(req));
            }

            if (!read) return reject(res, 404);
            const route = /^(?:\/|\/login|\/patient(?:\/history|\/payment\/return|\/appointments\/[1-9]\d*\/payment)?|\/admin)$/.test(path);
            const asset = /^\/(?:assets\/)?[a-z\d_-]+\.([a-z\d]+)$/i.exec(path);
            if (!route && (!asset || !Object.hasOwn(MIME, asset[1]))) return reject(res, 404);
            if (!sessions.has(session)) {
                if (!route) return reject(res, 401);
                return reply(res, 303, '', { Location: path === RETURN ? `${GATE}?return=payment` : GATE });
            }
            const content = await readFile(resolve(dist, route ? 'index.html' : path.slice(1)));
            reply(res, 200, content, route ? html : { 'Content-Type': MIME[asset[1]] });
        } catch (error) {
            reject(res, error.code === 'ENOENT' ? 404 : 400);
        }
    });
    server.on('checkContinue', (_req, res) => reject(res, 417));
    server.on('checkExpectation', (_req, res) => reject(res, 417));
    server.on('upgrade', (_req, socket) => socket.destroy());
    server.on('connect', (_req, socket) => socket.destroy());
    server.maxConnections = 64;
    return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    const [major, minor] = process.versions.node.split('.').map(Number);
    if (major !== 24 || minor < 24) throw new Error('Use patched Node 24 LTS, at least 24.24.0');
    const dist = fileURLToPath(new URL('../medicare-frontend/dist', import.meta.url));
    await readFile(resolve(dist, 'index.html'));
    const proxy = createQaWebProxy({ origin: process.env.QA_WEB_ORIGIN, tokenHash: process.env.QA_TESTER_TOKEN_SHA256, dist });
    proxy.on('error', () => { console.error('Web QA proxy could not bind to loopback'); process.exitCode = 1; });
    proxy.listen(18087, LOOPBACK, () => console.log('Web QA proxy listening at 127.0.0.1:18087'));
}
