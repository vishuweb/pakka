import { FAULT_TEXT, FOOTER, LABEL_NAME, callLine } from './messages.ts';
import type { Alert, HomeLabel } from './types.ts';

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const IST = 5.5 * HOUR;

export type When = 'abhi' | 'aaj' | 'raat mein' | 'kal' | 'pehle';

const istDay = (t: number) => Math.floor((t + IST) / DAY);

/**
 * Coarse on purpose: an exact time would tell the child when the parent was awake. A fault the dock held overnight
 * is "raat mein" on the day it arrives.
 */
export function coarseWhen(created: number, now: number, night: boolean): When {
  const days = istDay(now) - istDay(created);
  if (days >= 2) return 'pehle';
  if (days === 1) return 'kal';
  if (night) return 'raat mein';
  return now - created < HOUR ? 'abhi' : 'aaj';
}

const esc = (s: string) => s.replace(/[&<>"']/g, (ch) => `&#${ch.charCodeAt(0)};`);

const STYLE = `body{font:18px/1.45 system-ui,sans-serif;margin:0 auto;max-width:30rem;padding:1rem;color:#1a1a1a;background:#fafaf7}
h1{font-size:1.5rem;margin:.25rem 0 1rem}.lan{background:#ffe9a8;padding:.5rem .75rem;border-radius:.5rem;font-weight:600}
.fault{border:2px solid #b3261e;border-radius:.75rem;padding:.75rem 1rem;margin:0 0 1rem;background:#fff}
.fault h2{font-size:1.25rem;margin:0 0 .25rem;color:#b3261e}.fault p{margin:.25rem 0 .75rem}
.row{display:flex;gap:.5rem;flex-wrap:wrap;margin:.75rem 0}
a.btn,button{display:inline-block;font:inherit;padding:.6rem 1rem;border-radius:.5rem;border:2px solid #1a1a1a;background:#fff;color:#1a1a1a;text-decoration:none}
button{background:#1a1a1a;color:#fff}.small{font-size:.9rem;color:#444}footer{margin-top:1.5rem;color:#333}`;

function shell(title: string, body: string, lanMode: boolean): string {
  return `<!doctype html>
<html lang="hi">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<meta name="referrer" content="no-referrer">
${lanMode ? '<meta http-equiv="refresh" content="10">\n' : ''}<title>${esc(title)}</title>
<style>${STYLE}</style>
</head>
<body>
${lanMode ? '<p class="lan">LAN mode: yeh page isi Wi-Fi pe chalta hai.</p>\n' : ''}${body}
<footer>
<div class="row"><a class="btn" href="tel:14567">Elderline 14567</a><a class="btn" href="tel:112">112</a></div>
<p>${esc(FOOTER)}</p>
</footer>
</body>
</html>
`;
}

export interface PageInput {
  label: HomeLabel;
  open: Alert[];
  now: number;
  /** The child token from the URL, for the "Ho gaya" form. */
  token: string;
  lanMode: boolean;
  /** Subscribe link for the ntfy fallback, when it is on. */
  ntfyUrl: string | null;
}

/** The child's view: open faults only, no history, no times beyond coarse words. Never says "all OK". */
export function renderPage(p: PageInput): string {
  const name = LABEL_NAME[p.label];
  const faults = p.open.map((a) => `<section class="fault">
<h2>${esc(FAULT_TEXT[a.type])}</h2>
<p>Kab: ${esc(coarseWhen(a.created, p.now, a.night))}. ${esc(callLine(p.label))}</p>
<form method="post" action="/c/${esc(p.token)}/handled/${esc(a.id)}"><button type="submit">Ho gaya</button></form>
</section>`).join('\n');
  const who = p.label === 'GHAR' ? 'ghar walon' : name;
  const empty = `<p>Koi kharabi nahi batayi gayi. Khabar tabhi aati hai jab kuch kharab ho aur ${esc(who)} ne haan kaha ho.</p>`;
  const ntfy = p.ntfyUrl
    ? `\n<p class="small">Telegram nahi hai? ntfy app mein yeh topic jodiye: <a href="${esc(p.ntfyUrl)}">${esc(p.ntfyUrl)}</a></p>`
    : '';
  return shell(`${name} ka Pakka`, `<h1>${esc(name)} ka Pakka</h1>\n${faults || empty}${ntfy}`, p.lanMode);
}

export function notFoundPage(lanMode: boolean): string {
  return shell('Pakka', '<h1>Yeh link nahi chalta</h1>\n<p>Pakka pe naya QR banwaiye.</p>', lanMode);
}
