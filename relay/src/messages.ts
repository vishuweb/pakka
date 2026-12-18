import type { FaultType, HomeLabel } from './types.ts';

/** On every message and page. */
export const FOOTER = 'Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).';

export const RESOLVED = 'Theek ho gaya.';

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

/** The bot's reply once a chat is linked: says what it will and won't send. */
export function welcome(label: HomeLabel): string {
  const who = LABEL_NAME[label];
  return `${who} ka Pakka jud gaya. Yahan sirf tab khabar aayegi jab AC, TV ya Pakka mein kharabi ho aur ${who} ne haan kaha ho. ` +
    `Koi awaaz, video ya photo kabhi nahi aati. ${FOOTER}`;
}

export const LINK_FAILED = `Yeh code nahi chala: woh ek hi baar aur 24 ghante tak chalta hai. Pakka pe naya QR banwaiye. ${FOOTER}`;

export const BOT_HELP = `Yeh bot sirf Pakka ki khabar bhejta hai. Jodne ke liye Pakka pe dikhaya QR scan kijiye. ${FOOTER}`;
