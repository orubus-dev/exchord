// full remote-auth client-side sequence over tor — logs every op the real
// server sends: hello -> init -> nonce -> (QR wait) -> heartbeats
import WebSocket from 'ws';
import { SocksProxyAgent } from 'socks-proxy-agent';
import crypto from 'node:crypto';
import nacl from 'tweetnacl';

const agent = new SocksProxyAgent('socks5h://127.0.0.1:9050');

// ed25519 pair (tweetnacl — same primitives the Kotlin port uses)
const kp = nacl.sign.keyPair();
const proofPk = Buffer.from(kp.publicKey).toString('base64');

const ws = new WebSocket('wss://remote-auth-gateway.discord.gg/?v=2', { agent, timeout: 25000 });
const t0 = Date.now();
let heartbeatTimer = null;
let nonce = null;

ws.on('open', () => console.log(`[+] ws open @${Date.now() - t0}ms`));
ws.on('unexpected-response', (req, res) => { console.log('[!] HTTP', res.statusCode); process.exit(1); });
ws.on('message', (raw) => {
    const el = Date.now() - t0;
    let msg; try { msg = JSON.parse(raw.toString()); } catch { console.log('[<] raw:', raw.toString().slice(0, 200)); return; }
    console.log(`[<] @${el}ms op=${msg.op} ${JSON.stringify(msg).slice(0, 200)}`);

    if (msg.op === 'hello') {
        // documented client sequence: identify ourselves right after hello
        console.log('[>] init proof_pk=' + proofPk.slice(0, 16) + '...');
        ws.send(JSON.stringify({ op: 'init', proof_pk: proofPk }));
        heartbeatTimer = setInterval(() => {
            console.log('[>] heartbeat (keepalive)');
            ws.send(JSON.stringify({ op: 'heartbeat' }));
        }, msg.heartbeat_interval || 41250);
    }

    if (msg.op === 'nonce') {
        nonce = msg.nonce;
        console.log('[i] FINGERPRINT/NONCE =', nonce);
        const qrJson = JSON.stringify({ fingerprint: nonce, scan: true, user_pk: proofPk });
        console.log('[QR] https://discord.com/raq/#' + encodeURIComponent(qrJson));
        console.log('[DL] discord://rq/#' + encodeURIComponent(qrJson));
        console.log('[i] now waiting for: pending (scan) -> confirmed (accept) -> payload (token)');
    }

    if (msg.op === 'pending') console.log('[i] USER SCANNED — username hint:', msg.user_fragment || msg.username);
    if (msg.op === 'confirmed') console.log('[i] USER CONFIRMED — awaiting encrypted payload');
    if (msg.op === 'payload') {
        console.log('[i] ENCRYPTED PAYLOAD ARRIVED:', String(msg.encrypted_user_payload).slice(0, 40) + '...');
        // sealed-box decrypt with our key — the Kotlin ExCrypto does exactly this
        const sealed = new Uint8Array(Buffer.from(msg.encrypted_user_payload, 'base64'));
        // x25519 scalar from ed25519 seed
        const h = crypto.createHash('sha512').update(Buffer.from(kp.secretKey.slice(0, 32))).digest();
        const xScalar = new Uint8Array(h.slice(0, 32));
        xScalar[0] &= 248; xScalar[31] &= 127; xScalar[31] |= 64;
        // import in node for scalarmult
        const xPair = nacl.box.keyPair.fromSecretKey(xScalar);
        const ephPub = sealed.slice(0, 32);
        const box = sealed.slice(32);
        const cat = (a, b) => { const o = new Uint8Array(a.length + b.length); o.set(a); o.set(b, a.length); return o; };
        const nonceB = nacl.hash(cat(ephPub, xPair.publicKey)).slice(0, 24);
        const key = nacl.box.before(xPair.publicKey, xPair.secretKey) === undefined ? null : nacl.box.before(xPair.secretKey, ephPub);
        const pt = nacl.secretbox.open(box, nonceB, key);
        console.log('[i] DECRYPTED PAYLOAD:', pt ? Buffer.from(pt).toString() : '(decrypt failed — but nothing scanned this session anyway)');
        clearInterval(heartbeatTimer);
        setTimeout(() => process.exit(0), 1000);
    }
    if (msg.op === 'cancel') { console.log('[i] session cancelled'); clearInterval(heartbeatTimer); }
});
ws.on('close', (c, r) => { console.log(`[i] closed @${Date.now() - t0}ms code=${c}`); clearInterval(heartbeatTimer); });
ws.on('error', (e) => console.log('[!]', e.message));
setTimeout(() => { console.log('[i] timeout — full window elapsed with session alive'); process.exit(0); }, 120000);
