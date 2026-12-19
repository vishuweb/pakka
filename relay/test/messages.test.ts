import { describe, expect, it } from 'vitest';
import { TG_HELP, TG_LINK_FAILED, tgAlert, tgResolved, tgWelcome } from '../src/messages.ts';
import { FAULT_TYPES, HOME_LABELS } from '../src/types.ts';

const FOOT = '<i>Not an emergency service: call 112\nElderline 14567 (8 am–8 pm)</i>';

/** Only <b>, <i> and <s> are used, every tag is closed in order, and no other < or > is left. */
function wellFormed(html: string): boolean {
  const open: string[] = [];
  for (const m of html.matchAll(/<(\/?)([a-z]+)>/g)) {
    if (!['b', 'i', 's'].includes(m[2]!)) return false;
    if (m[1]) { if (open.pop() !== m[2]) return false; } else open.push(m[2]!);
  }
  return open.length === 0 && !/[<>]/.test(html.replace(/<\/?[bis]>/g, ''));
}

describe('Telegram layout (owner picked A: headline, short lines)', () => {
  it('an AC alert at night reads headline, what happened, when, whom to call, footer', () => {
    expect(tgAlert('MAA', 'AC_NOT_RESPONDING', true)).toBe(
      '<b>Maa ka AC jawab nahi de raha</b>\nPakka ko AC se jawab nahi mila.\n\n' +
      'Yeh raat mein hua tha. Pakka raat mein khabar nahi bhejta.\n\n<b>Maa ko call karein.</b>\n\n' + FOOT,
    );
  });

  it('the night line is there only for a night alert', () => {
    expect(tgAlert('PAPA', 'POWER_RESTORE_FAILED', false)).toBe(
      '<b>Bijli aane ke baad Papa ka AC wapas nahi chala</b>\nBijli wapas aayi. Pakka ne AC chalana chaha, par AC se jawab nahi mila.\n\n' +
      '<b>Papa ko call karein.</b>\n\n' + FOOT,
    );
  });

  it('every alert, for every home label, is well formed and carries the 112 line', () => {
    for (const label of HOME_LABELS) for (const type of FAULT_TYPES) for (const night of [false, true]) {
      const m = tgAlert(label, type, night);
      expect(wellFormed(m), m).toBe(true);
      expect(m.endsWith(FOOT)).toBe(true);
      expect(m.startsWith('<b>')).toBe(true);
      expect(m.includes('raat mein hua tha')).toBe(night);
    }
  });

  it('the linked message says what will and won\'t come', () => {
    expect(tgWelcome('MAA')).toBe(
      '<b>Maa ka Pakka jud gaya</b>\nYahan khabar tabhi aayegi jab:\n• AC, TV ya Pakka mein kharabi ho\n' +
      '• aur Maa ne us khabar ke liye haan kaha ho\n\nKoi awaaz, video ya photo kabhi nahi aati.\n\n' + FOOT,
    );
    expect(tgWelcome('GHAR')).toContain('• aur Pakka pe us khabar ke liye haan kaha gaya ho\n');
  });

  it('help, a failed link and a resolved alert keep the same layout', () => {
    expect(TG_HELP).toBe('<b>Yeh bot sirf Pakka ki khabar bhejta hai</b>\nJodne ke liye Pakka pe dikhaya QR scan kijiye.\n\n' + FOOT);
    expect(TG_LINK_FAILED).toBe(
      '<b>Yeh code nahi chala</b>\nCode ek hi baar aur 24 ghante tak chalta hai. Pakka pe naya QR banwaiye.\n\n' + FOOT,
    );
    expect(tgResolved('NANI', 'AC_NOT_RESPONDING')).toBe('<s>Nani ka AC jawab nahi de raha</s>\n<b>Yeh khabar band ho gayi.</b>\n\n' + FOOT);
    for (const label of HOME_LABELS) {
      for (const m of [tgWelcome(label), TG_HELP, TG_LINK_FAILED, ...FAULT_TYPES.map((t) => tgResolved(label, t))]) {
        expect(wellFormed(m), m).toBe(true);
        expect(m.endsWith(FOOT)).toBe(true);
      }
    }
  });
});
