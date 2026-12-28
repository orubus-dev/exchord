// probe: does the remote-auth gateway accept browser-looking headers from a datacenter IP?
import WebSocket from 'ws';
import crypto from 'node:crypto';

const kp = crypto.generateKeyPairSync('ed25519');
const pubRaw = kp.publicKey.export({ type: 'spki', format: 'der' }).subarray(-32); // last 32 bytes = raw ed25519 pub
const b64 = (u8) => Buffer.from(u8).toString('base64');

const attempts = [
    { name: 'plain', headers: {} },
    { name: 'browser', headers: {
        'Origin': 'https://discord.com',
        'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
        'Accept-Language': 'en-US,en;q=0.9',
    } },
];
let i = 0;
function attempt() {
    if (i >= attempts.length) { console.log('[i] all attempts exhausted'); process.exit(0); }
    const a = attempts[i++];
    console.log(`== attempt: ${a.name} ==`);
    const ws = new WebSocket('wss://remote-auth-gateway.discord.gg/?v=2', { headers: a.headers, timeout: 15000 });
    const t0 = Date.now();
    ws.on('unexpected-response', (req, res) => {
        console.log(`[!] ${a.name}: HTTP ${res.statusCode} (headers: ${JSON.stringify(res.headers).slice(0, 160)})`);
        try { ws.terminate(); } catch (_) {}
        setTimeout(attempt, 500);
    });
    ws.on('open', () => {
        console.log(`[+] ${a.name}: connected in ${Date.now() - t0}ms — sending init`);
        ws.send(JSON.stringify({ op: 'init', proof_pk: b64(pubRaw) }));
    });
    ws.on('message', (raw) => {
        console.log(`[<] ${a.name}:`, raw.toString().slice(0, 200));
        // keep the session alive for a few seconds to see heartbeat behavior
        setTimeout(() => { try { ws.close(); } catch (_) {} }, 5000);
    });
    ws.on('close', () => setTimeout(attempt, 500));
    ws.on('error', (e) => { console.log(`[!] ${a.name}: ${e.message}`); });
}
attempt();
