import { createServer, request } from 'node:http';
import { pathToFileURL } from 'node:url';

const LOOPBACK = '127.0.0.1';
const IPN = '/api/payments/vnpay/ipn';
const MAX_QUERY = 4096;
const MAX_REPLY = 4096;
const UPSTREAM_TIMEOUT_MS = 5000;

export function createIpnProxy(upstreamPort) {
    if (!Number.isInteger(upstreamPort) || upstreamPort < 1024 || upstreamPort > 65535 || upstreamPort === 3306) {
        throw new RangeError('Use a valid local Spring Boot QA port');
    }

    function reply(res, status, body, headers = {}) {
        if (res.destroyed || res.writableEnded) return;
        res.writeHead(status, {
            'Content-Type': 'application/json; charset=utf-8',
            'Cache-Control': 'no-store',
            'Referrer-Policy': 'no-referrer',
            'X-Content-Type-Options': 'nosniff',
            Connection: 'close',
            ...headers
        });
        res.end(body);
    }

    const proxy = createServer({
        maxHeaderSize: 8192, headersTimeout: 5000, requestTimeout: 7500, connectionsCheckingInterval: 1000
    }, (req, res) => {
        const target = req.url;
        const separator = target.indexOf('?');
        const rawPath = separator === -1 ? target : target.slice(0, separator);
        if (rawPath !== IPN) return reply(res, 404, '{"error":"Not found"}');
        if (req.method !== 'GET') return reply(res, 405, '{"error":"GET required"}', { Allow: 'GET' });
        if (target.length > IPN.length + 1 + MAX_QUERY) return reply(res, 414, '{"error":"URI too long"}');
        if (/[^\x21-\x7e]|#/.test(target) || req.headers['transfer-encoding'] !== undefined
            || (req.headers['content-length'] !== undefined && req.headers['content-length'] !== '0')) {
            return reply(res, 400, '{"error":"Invalid request"}');
        }

        // Keep the original request target and create new HTTP framing to the fixed local origin.
        const upstream = request({ hostname: LOOPBACK, port: upstreamPort, path: target, method: 'GET', agent: false }, source => {
            if (source.statusCode !== 200 || !/^application\/json(?:;|$)/i.test(source.headers['content-type'] ?? '')) {
                source.destroy();
                return reply(res, 502, '{"error":"Invalid IPN response"}');
            }
            const chunks = [];
            let length = 0;
            source.on('data', chunk => {
                length += chunk.length;
                if (length > MAX_REPLY) {
                    reply(res, 502, '{"error":"IPN response too large"}');
                    source.destroy();
                } else chunks.push(chunk);
            });
            source.on('end', () => reply(res, 200, Buffer.concat(chunks)));
            source.on('error', () => reply(res, 502, '{"error":"IPN response interrupted"}'));
        });
        const deadline = setTimeout(() => {
            reply(res, 504, '{"error":"IPN upstream timed out"}');
            upstream.destroy();
        }, UPSTREAM_TIMEOUT_MS);
        res.once('close', () => { clearTimeout(deadline); upstream.destroy(); });
        upstream.on('error', () => reply(res, 502, '{"error":"IPN upstream unavailable"}'));
        upstream.end();
    });

    proxy.on('checkContinue', (_req, res) => reply(res, 417, '{"error":"Expect not accepted"}'));
    proxy.on('checkExpectation', (_req, res) => reply(res, 417, '{"error":"Expect not accepted"}'));
    proxy.on('upgrade', (_req, socket) => socket.destroy());
    proxy.on('connect', (_req, socket) => socket.destroy());
    proxy.maxConnections = 64;
    return proxy;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    const [major, minor] = process.versions.node.split('.').map(Number);
    if (major !== 24 || minor < 24) {
        console.error('Use a patched Node 24 LTS runtime (24.24.0 or later in the 24.x line)');
        process.exitCode = 1;
    } else {
        const proxy = createIpnProxy(18085);
        proxy.on('error', () => { console.error('IPN proxy could not bind to 127.0.0.1:18086'); process.exitCode = 1; });
        proxy.listen(18086, LOOPBACK, () => console.log('IPN proxy listening on 127.0.0.1:18086'));
    }
}
