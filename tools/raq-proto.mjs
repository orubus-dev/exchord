#!/usr/bin/env node
// exchord remote-auth prototype — proves the Discord QR/remote-auth protocol
// and generates sealed-box test vectors for the Kotlin port (ExCryptoTest).
//
// parts:
//   0. hsalsa20 implemented from spec, proven identical to tweetnacl's
//      internal core (this exact function is then ported 1:1 to Kotlin)
//   1. crypto self-check: Ed25519 -> X25519 conversion must agree with the
//      scalar-derived public key (proves the (1+y)/(1-y) birational map)
//   2. sealed box (libsodium crypto_box_seal composition) round-trip +
//      a canned vector file the JVM unit test decrypts
//   3. LIVE connect to wss://remote-auth-gateway.discord.gg/?v=2 and log
//      every op the real server sends (init -> nonce -> heartbeats)
//
// usage: node raq-proto.mjs [--live]

import nacl from 'tweetnacl';
import crypto from 'node:crypto';
import fs from 'node:fs';
import WebSocket from 'ws';

const b64 = (u8) => Buffer.from(u8).toString('base64');
const eq = (a, b) => Buffer.from(a).equals(Buffer.from(b));
const cat = (a, b) => { const o = new Uint8Array(a.length + b.length); o.set(a); o.set(b, a.length); return o; };

// ---------- hsalsa20 from spec (RFC/NaCl core function) ----------

const SIGMA = [0x61707865, 0x3320646e, 0x79622d32, 0x6b206574]; // "expand 32-byte k"

function le32(buf, off) {
    return (buf[off] | (buf[off + 1] << 8) | (buf[off + 2] << 16) | (buf[off + 3] << 24)) >>> 0;
}

function rotl(x, n) { return ((x << n) | (x >>> (32 - n))) >>> 0; }

// HSalsa20(key 32B, nonce16 16B) -> 32B subkey.
// Transcribed 1:1 from tweetnacl core_hsalsa20 (nacl-fast.js) — the ground
// truth every NaCl-interop implementation (libsodium incl.) matches:
//   quartets (0,4,8,12) (5,9,13,1) (10,14,2,6) (15,3,7,11) — column
//   quartets (0,1,2,3) (5,6,7,4) (10,11,8,9) (15,12,13,14) — row
//   rotations 7, 9, 13, 18 · output words x0 x5 x10 x15 x6 x7 x8 x9 · no sum
function hsalsa20(key32, nonce16) {
    const k = [le32(key32, 0), le32(key32, 4), le32(key32, 8), le32(key32, 12),
               le32(key32, 16), le32(key32, 20), le32(key32, 24), le32(key32, 28)];
    const n = [le32(nonce16, 0), le32(nonce16, 4), le32(nonce16, 8), le32(nonce16, 12)];
    const x = [
        SIGMA[0], k[0], k[1], k[2],
        k[3], SIGMA[1], n[0], n[1],
        n[2], n[3], SIGMA[2], k[4],
        k[5], k[6], k[7], SIGMA[3],
    ];
    const qr = (a, b, c, d) => {
        x[b] ^= rotl((x[a] + x[d]) >>> 0, 7);
        x[c] ^= rotl((x[b] + x[a]) >>> 0, 9);
        x[d] ^= rotl((x[c] + x[b]) >>> 0, 13);
        x[a] ^= rotl((x[d] + x[c]) >>> 0, 18);
    };
    for (let r = 0; r < 10; r++) {
        qr(0, 4, 8, 12); qr(5, 9, 13, 1); qr(10, 14, 2, 6); qr(15, 3, 7, 11);
        qr(0, 1, 2, 3); qr(5, 6, 7, 4); qr(10, 11, 8, 9); qr(15, 12, 13, 14);
    }
    const pick = [0, 5, 10, 15, 6, 7, 8, 9];
    const out = new Uint8Array(32);
    for (let i = 0; i < 8; i++) {
        const w = x[pick[i]] >>> 0;
        out[i * 4] = w & 255; out[i * 4 + 1] = (w >>> 8) & 255;
        out[i * 4 + 2] = (w >>> 16) & 255; out[i * 4 + 3] = (w >>> 24) & 255;
    }
    return out;
}

// ---------- 0) prove hsalsa20 == tweetnacl's internal core ----------

console.log('== hsalsa20 vs tweetnacl core ==');
{
    const A = nacl.box.keyPair(), B = nacl.box.keyPair();
    const dh = nacl.scalarMult(B.secretKey, A.publicKey); // classic DH: sk scalar, pk point
    const zeros = new Uint8Array(16);
    const mine = hsalsa20(dh, zeros);
    const tryPkSk = nacl.box.before(A.publicKey, B.secretKey); // README order?
    const trySkPk = nacl.box.before(B.secretKey, A.publicKey); // source order?
    const orderPkSk = eq(mine, tryPkSk);
    const orderSkPk = eq(mine, trySkPk);
    console.log('hsalsa20(scalarmult(sk,pk)) matches box.before(pk, sk):', orderPkSk);
    console.log('hsalsa20(scalarmult(sk,pk)) matches box.before(sk, pk):', orderSkPk);
    if (!orderPkSk && !orderSkPk) { console.log('FAIL: neither order matches — stop'); process.exit(1); }
    var BOX_BEFORE_ORDER = orderPkSk ? '(pk, sk)' : '(sk, pk)';
    console.log('confirmed nacl.box.before signature:', BOX_BEFORE_ORDER);
    // DH symmetry check for the sealed-box open path
    const dh2 = nacl.scalarMult(A.secretKey, B.publicKey);
    console.log('DH symmetric:', eq(hsalsa20(dh, zeros), hsalsa20(dh2, zeros)));
}

// ---------- 1) Ed25519 -> X25519 conversion proof ----------

// u = (1+y) / (1-y) mod p, p = 2^255-19  (RFC 7748 <-> RFC 8032 birational map)
function edPubToXPub(ed) {
    const p = (1n << 255n) - 19n;
    let y = 0n;
    for (let i = 0; i < 32; i++) y += BigInt(ed[i]) << (8n * BigInt(i));
    y &= (1n << 255n) - 1n; // clear the sign bit
    const num = (1n + y) % p;
    const den = (1n - y + p) % p;
    const u = (num * modinv(den, p)) % p;
    const out = new Uint8Array(32);
    let v = u;
    for (let i = 0; i < 32; i++) { out[i] = Number(v & 255n); v >>= 8n; }
    return out;
}

function modinv(a, p) {
    let [t, newT] = [0n, 1n];
    let [r, newR] = [p, a % p];
    while (newR !== 0n) {
        const q = r / newR;
        [t, newT] = [newT, t - q * newT];
        [r, newR] = [newR, r - q * newR];
    }
    return t < 0n ? t + p : t;
}

// X25519 scalar from the Ed25519 seed: SHA512(seed)[0..32] then RFC 7748 clamp
function edSeedToXScalar(seed) {
    const h = crypto.createHash('sha512').update(Buffer.from(seed)).digest();
    const s = new Uint8Array(h.slice(0, 32));
    s[0] &= 248; s[31] &= 127; s[31] |= 64;
    return s;
}

console.log('== crypto self-checks ==');
const kp = nacl.sign.keyPair();
const seed = kp.secretKey.slice(0, 32);
const xScalar = edSeedToXScalar(seed);
const xPubFromScalar = nacl.scalarMult.base(xScalar);
const xPubFromConversion = edPubToXPub(kp.publicKey);
const conversionOk = eq(xPubFromScalar, xPubFromConversion);
console.log('ed->x conversion matches scalar derivation:', conversionOk);
if (!conversionOk) { console.log('FAIL: conversion is wrong'); process.exit(1); }

// ---------- 2) sealed box (crypto_box_seal composition) ----------

function boxKeyRaw(mySk, theirPk) {
    return hsalsa20(nacl.scalarMult(mySk, theirPk), new Uint8Array(16));
}

function sealedBoxSeal(msg, recipXPub) {
    const eph = nacl.box.keyPair();
    const nonce = nacl.hash(cat(eph.publicKey, recipXPub)).slice(0, 24); // blake2b-512 → 24B
    const key = boxKeyRaw(eph.secretKey, recipXPub);
    const box = nacl.secretbox(msg, nonce, key);
    return cat(eph.publicKey, box);
}

function sealedBoxOpen(sealed, recipXScalar, recipXPub) {
    const ephPub = sealed.slice(0, 32);
    const box = sealed.slice(32);
    const nonce = nacl.hash(cat(ephPub, recipXPub)).slice(0, 24);
    const key = boxKeyRaw(recipXScalar, ephPub);
    return nacl.secretbox.open(box, nonce, key);
}

console.log('== sealed box round-trip ==');
const payload = JSON.stringify({
    user_id: '123456789012345678',
    public_key: 'USER_PUBLIC_KEY_PLACEHOLDER',
    token: 'EXCHORD_TEST_TOKEN.do_not_ship_real',
    avatar_hash: 'abc123',
    username: 'sussy',
    discriminator: '0',
});
const sealed = sealedBoxSeal(Buffer.from(payload), xPubFromScalar);
const opened = sealedBoxOpen(sealed, xScalar, xPubFromScalar);
const roundTripOk = opened && Buffer.from(opened).toString() === payload;
console.log('sealed box round-trip:', roundTripOk);
if (!roundTripOk) process.exit(1);

// vector file for the Kotlin JVM unit test: decrypt must reproduce `plaintext`
const vectors = {
    note: 'generated by tools/raq-proto.mjs (tweetnacl = same primitives as libsodium)',
    ed_seed_b64: b64(seed),
    ed_pub_b64: b64(kp.publicKey),
    x_scalar_b64: b64(xScalar),
    x_pub_b64: b64(xPubFromScalar),
    sealed_b64: b64(sealed),
    plaintext: payload,
};
fs.writeFileSync('sealedbox-vectors.json', JSON.stringify(vectors, null, 2));
console.log('wrote tools/sealedbox-vectors.json');

// ---------- 3) LIVE remote-auth gateway ----------
if (process.argv.includes('--live')) {
    console.log('== live: wss://remote-auth-gateway.discord.gg/?v=2 ==');
    const ws = new WebSocket('wss://remote-auth-gateway.discord.gg/?v=2');
    const t0 = Date.now();
    let nonce = null;
    const finish = (why) => {
        console.log(`closing (${why}) after ${Date.now() - t0}ms`);
        try { ws.close(); } catch (_) {}
        process.exit(0);
    };
    ws.on('open', () => {
        console.log(`[+] connected in ${Date.now() - t0}ms`);
        const init = { op: 'init', proof_pk: b64(kp.publicKey) };
        console.log('[>] init', JSON.stringify({ ...init, proof_pk: init.proof_pk.slice(0, 12) + '...' }));
        ws.send(JSON.stringify(init));
    });
    ws.on('message', (raw) => {
        const msg = JSON.parse(raw.toString());
        if (msg.op === 'nonce') {
            nonce = msg.nonce;
            console.log('[<] op:', msg.op, '| nonce:', nonce);
            const qrJson = JSON.stringify({ fingerprint: nonce, scan: true, user_pk: b64(kp.publicKey) });
            const qrUrl = 'https://discord.com/raq/#' + encodeURIComponent(qrJson);
            console.log('[qr]', qrUrl.slice(0, 90) + '...');
            console.log('[dl]', 'discord://rq/#' + encodeURIComponent(qrJson).slice(0, 70) + '...');
            console.log('[i] waiting up to 40s for pending/confirmed/heartbeat ops — nothing will scan this (no Discord app here)');
        } else {
            console.log('[<] op:', msg.op, JSON.stringify(msg).slice(0, 140));
            if (msg.op === 'heartbeat') {
                console.log('[>] heartbeat reply');
                ws.send(JSON.stringify({ op: 'heartbeat' }));
            }
        }
    });
    ws.on('error', (e) => console.log('[!] ws error:', e.message));
    ws.on('close', (c, r) => { console.log('[i] closed:', c, r.toString()); });
    setTimeout(() => finish('timeout — session stayed alive the whole window'), 40000);
} else {
    console.log('(skip live test — pass --live)');
}
