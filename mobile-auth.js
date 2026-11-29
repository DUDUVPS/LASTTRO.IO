const crypto = require('node:crypto');

const codes = new Map();
const CODE_LIFETIME_MS = 60_000;

function validChallenge(challenge) {
  return typeof challenge === 'string' && /^[A-Za-z0-9_-]{43}$/.test(challenge);
}

function issueCode(email, challenge, now = Date.now()) {
  if (!validChallenge(challenge)) throw new Error('Desafio de login invalido.');
  for (const [code, entry] of codes) {
    if (entry.expiresAt <= now) codes.delete(code);
  }
  const code = crypto.randomBytes(32).toString('base64url');
  codes.set(code, { email, challenge, expiresAt: now + CODE_LIFETIME_MS });
  return code;
}

function exchangeCode(code, verifier, now = Date.now()) {
  if (typeof code !== 'string' || typeof verifier !== 'string' || !/^[A-Za-z0-9_-]{43,128}$/.test(verifier)) return null;
  const entry = codes.get(code);
  if (!entry || entry.expiresAt <= now) {
    codes.delete(code);
    return null;
  }
  const digest = crypto.createHash('sha256').update(verifier).digest('base64url');
  const expected = Buffer.from(entry.challenge);
  if (!crypto.timingSafeEqual(Buffer.from(digest), expected)) return null;
  codes.delete(code);
  return entry.email;
}

module.exports = { validChallenge, issueCode, exchangeCode };
