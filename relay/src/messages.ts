import type { FaultType, HomeLabel } from './types.ts';

/** On every message and page. */
export const FOOTER = 'Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).';

/** An alert that was closed: by the child's "Ho gaya", the parent saying no to that type, or the home being removed. It never claims a repair. */
export const RESOLVED = 'Yeh khabar band ho gayi.';

export const LABEL_NAME: Record<HomeLabel, string> = {
  MAA: 'Maa', PAPA: 'Papa', NANI: 'Nani', NANA: 'Nana', DADI: 'Dadi', DADA: 'Dada', GHAR: 'Ghar',
};

export const FAULT_TEXT: Record<FaultType, string> = {
  AC_NOT_RESPONDING: 'AC jawab nahi de raha',
  TV_NOT_RESPONDING: 'TV jawab nahi de raha',
  POWER_RESTORE_FAILED: 'Bijli ke baad AC nahi chala',
  DOCK_UNPLUGGED: 'Pakka charger se hata hai',
};

export const callLine = (label: HomeLabel): string =>
  label === 'GHAR' ? 'Ghar pe call karein.' : `${LABEL_NAME[label]} ko call karein.`;

/** The whole push message: fixed text built from enums only. */
export function messageFor(label: HomeLabel, type: FaultType, night: boolean): string {
  return `Pakka: ${FAULT_TEXT[type]}${night ? ' (raat mein)' : ''}. ${callLine(label)} ${FOOTER}`;
}

// Telegram's layout (owner picked A, 19 Dec): a bold headline, what happened, when, whom to call, then the footer in
// italics. Telegram HTML; every word is fixed text and the home's label, so nothing a caller sends reaches a message.

const html = (s: string): string => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

const TG_FOOTER = '<i>Not an emergency service: call 112\nElderline 14567 (8 am–8 pm)</i>';

const headline = (label: HomeLabel, type: FaultType): string => {
  const who = LABEL_NAME[label];
  switch (type) {
    case 'AC_NOT_RESPONDING': return `${who} ka AC jawab nahi de raha`;
    case 'TV_NOT_RESPONDING': return `${who} ka TV jawab nahi de raha`;
    case 'POWER_RESTORE_FAILED': return `Bijli aane ke baad ${who} ka AC wapas nahi chala`;
    case 'DOCK_UNPLUGGED': return `${who} ke Pakka ka charger nikal gaya`;
  }
};

const WHAT_HAPPENED: Record<FaultType, string> = {
  AC_NOT_RESPONDING: 'Pakka ko AC se jawab nahi mila.',
  TV_NOT_RESPONDING: 'Pakka ko TV se jawab nahi mila.',
  POWER_RESTORE_FAILED: 'Bijli wapas aayi. Pakka ne AC chalana chaha, par AC se jawab nahi mila.',
  DOCK_UNPLUGGED: 'Phone ab battery par chal raha hai.',
};

/** The alert as Telegram shows it. A night alert was held on the dock until 06:00 or later, so it says it happened at night. */
export function tgAlert(label: HomeLabel, type: FaultType, night: boolean): string {
  return `<b>${html(headline(label, type))}</b>\n${html(WHAT_HAPPENED[type])}\n\n` +
    (night ? 'Yeh raat mein hua tha. Pakka raat mein khabar nahi bhejta.\n\n' : '') +
    `<b>${html(callLine(label))}</b>\n\n${TG_FOOTER}`;
}

/** What a closed alert becomes when Telegram won't delete it (after 48 h): the headline struck through and [RESOLVED]. */
export function tgResolved(label: HomeLabel, type: FaultType): string {
  return `<s>${html(headline(label, type))}</s>\n<b>${html(RESOLVED)}</b>\n\n${TG_FOOTER}`;
}

/** The reply once a chat is linked: what will come, and what never will. */
export function tgWelcome(label: HomeLabel): string {
  const who = LABEL_NAME[label];
  const yes = label === 'GHAR' ? 'aur Pakka pe us khabar ke liye haan kaha gaya ho' : `aur ${who} ne us khabar ke liye haan kaha ho`;
  return `<b>${html(who)} ka Pakka jud gaya</b>\nYahan khabar tabhi aayegi jab:\n• AC, TV ya Pakka mein kharabi ho\n• ${html(yes)}\n\n` +
    `Koi awaaz, video ya photo kabhi nahi aati.\n\n${TG_FOOTER}`;
}

export const TG_HELP = `<b>Yeh bot sirf Pakka ki khabar bhejta hai</b>\nJodne ke liye Pakka pe dikhaya QR scan kijiye.\n\n${TG_FOOTER}`;

export const TG_LINK_FAILED =
  `<b>Yeh code nahi chala</b>\nCode ek hi baar aur 24 ghante tak chalta hai. Pakka pe naya QR banwaiye.\n\n${TG_FOOTER}`;
