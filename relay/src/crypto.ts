/** No I, O, 0 or 1, so a code read aloud or off a screen can't be misread. 32 symbols: a byte mod 32 is unbiased. */
const LINK_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function b64url(bytes: Uint8Array): string {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** 256 random bits, 43 characters. */
export const newToken = (randomBytes: (n: number) => Uint8Array): string => b64url(randomBytes(32));

export const newId = (randomBytes: (n: number) => Uint8Array): string => b64url(randomBytes(16));

/** ntfy topics are readable by anyone who knows the name, so the name is 128 random bits. */
export const newTopic = (randomBytes: (n: number) => Uint8Array): string => 'pakka-' + b64url(randomBytes(16));

export function newLinkCode(randomBytes: (n: number) => Uint8Array): string {
  return Array.from(randomBytes(8), (b) => LINK_ALPHABET[b % 32]).join('');
}

export async function sha256(s: string): Promise<string> {
  const d = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)));
  return Array.from(d, (b) => b.toString(16).padStart(2, '0')).join('');
}

/** Compares in time that doesn't depend on where the strings differ. */
export function safeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export const TOKEN_RE = /^[A-Za-z0-9_-]{43}$/;
export const LINK_CODE_RE = /^[A-HJ-NP-Z2-9]{8}$/;
