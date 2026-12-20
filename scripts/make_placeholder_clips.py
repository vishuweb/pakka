"""Placeholder voice clips for the dock, and the script the team records from.

Every clip the app can say gets a short synthetic tone in android/app/src/main/res/raw/ so the
app builds and the action pipeline can be timed before the real recordings exist. A placeholder
lasts about as long as the spoken line (0.3 s per word), so the yes window opens at a realistic
moment. Replace each file with the recording of the same name (.ogg or .wav; the extension does
not matter, the name does). Lines and fragments follow the copy deck.

    python scripts/make_placeholder_clips.py            # write placeholders that don't exist yet
    python scripts/make_placeholder_clips.py --force    # overwrite every placeholder
    python scripts/make_placeholder_clips.py --script recording-script.md   # list what to record
"""
import argparse
import math
import struct
import wave
from pathlib import Path

RAW = Path(__file__).resolve().parent.parent / "android" / "app" / "src" / "main" / "res" / "raw"
RATE = 8_000

# name -> (Hindi, Hinglish). Phrases are p_<id>; the core's read-back IDs come first.
PHRASES = {
    "ac": ("एसी", "AC"),
    "ac_band": ("एसी बंद", "AC band"),
    "sone_wala": ("सोने वाला", "sone wala"),
    "mode_dry": ("ड्राई मोड", "dry mode"),
    "mode_fan": ("फ़ैन मोड", "fan mode"),
    "band": ("बंद", "band"),
    "ghante_baad": ("घंटे बाद", "ghante baad"),
    "pankha": ("पंखा", "pankha"),
    "pankha_band": ("पंखा बंद", "pankha band"),
    "pankha_chalu": ("पंखा चालू", "pankha chalu"),
    "tv_band": ("टीवी बंद", "TV band"),
    "tv_chalu": ("टीवी चालू", "TV chalu"),
    "awaaz_zyada": ("आवाज़ ज़्यादा", "awaaz zyada"),
    "awaaz_kam": ("आवाज़ कम", "awaaz kam"),
    "channel": ("चैनल", "channel"),
    "tv_theek": ("टीवी ठीक करना", "TV theek karna"),
    "haan_ho_to_button": ("हाँ हो तो बटन फिर दबाइए।", "Haan ho to button phir dabaiye."),
    "sleep_nahi": ("इस एसी में सोने वाला मोड नहीं है।", "Is AC mein sone wala mode nahi hai."),
    "off_time_nahi": ("इस बार 4 बजे बंद नहीं होगा।", "Is baar 4 baje band nahi hoga."),
    "samajh_nahi": ("समझ नहीं आया।", "Samajh nahi aaya."),
    "kaunsa": ("एसी, टीवी या पंखा? बटन दबाकर फिर बोलिए।", "AC, TV ya pankha? Button dabakar phir boliye."),
    "temp_range": ("एसी 18 से 30 के बीच ही चलता है।", "AC 18 se 30 ke beech hi chalta hai."),
    "off_time_range": ("बंद करने का समय आधे घंटे से 10 घंटे के बीच ही हो सकता है।",
                       "Band karne ka samay aadhe ghante se 10 ghante ke beech hi ho sakta hai."),
    "help_scope": ("यहाँ से सिर्फ़ एसी, टीवी और पंखा चलते हैं। इमरजेंसी में 112 पे फ़ोन कीजिए। बुज़ुर्गों की हेल्पलाइन, एल्डरलाइन, 14567 है।",
                   "Yahan se sirf AC, TV aur pankha chalte hain. Emergency mein 112 pe phone kijiye. Buzurgon ki helpline, Elderline, 14567 hai."),
    # Fragments of the other voice lines (V02-V25).
    "earcon_listen": ("(दो सुरों की धुन, बोलना नहीं)", "(two-note tone, not speech)"),
    "sone_wala_ac_lagaun": ("सोने वाला एसी लगाऊँ?", "Sone wala AC lagaun?"),
    "pe_chalaun": ("पे चलाऊँ?", "pe chalaun?"),
    "theek_hai_kuch_nahi": ("ठीक है, कुछ नहीं बदला।", "Theek hai, kuch nahi badla."),
    "ek_baar_aur": ("एक बार और।", "Ek baar aur."),
    "ac_pe": ("एसी पे", "AC pe"),
    "hai_pakka": ("है, पक्का।", "hai, pakka."),
    "band_hoga": ("बंद होगा।", "band hoga."),
    "ac_ne_beep_kiya": ("एसी ने बीप किया।", "AC ne beep kiya."),
    "bheja_hai": ("भेजा है।", "bheja hai."),
    "pankhe_ko": ("पंखे को", "Pankhe ko"),
    "tv_band_ho_gaya": ("टीवी बंद हो गया।", "TV band ho gaya."),
    "tv_awaaz_aa_rahi": ("टीवी की आवाज़ आ रही है।", "TV ki awaaz aa rahi hai."),
    "tv_ko": ("टीवी को", "TV ko"),
    "tv_awaaz_nahi": ("टीवी की आवाज़ नहीं आ रही।", "TV ki awaaz nahi aa rahi."),
    "ac_ne_jawab_nahi": ("एसी ने जवाब नहीं दिया।", "AC ne jawab nahi diya."),
    "do_baar_bheja": ("दो बार भेजा।", "Do baar bheja."),
    "remote_se": ("रिमोट से", "Remote se"),
    "kar_lijiye": ("कर लीजिए।", "kar lijiye."),
    "naam": ("(बच्चे का नाम, सेटअप पे रिकॉर्ड होता है)", "(the child's name, recorded at setup)"),
    "ko_bata_diya": ("को बता दिया है।", "ko bata diya hai."),
    "ko_khabar_jayegi": ("को ख़बर जाएगी।", "ko khabar jayegi."),
    "remote_paas_ho_to": ("रिमोट पास हो तो उससे कर लीजिए।", "Remote paas ho to usse kar lijiye."),
    "subah": ("सुबह", "Subah"),
    "ac_screen_nahi_dikh": ("एसी का स्क्रीन नहीं दिख रहा। एसी अभी चल रहा है?", "AC ka screen nahi dikh raha. AC abhi chal raha hai?"),
    "bijli_aa_gayi": ("बिजली आ गई।", "Bijli aa gayi."),
    "paanch_minute_baad_ac": ("5 मिनट बाद एसी", "5 minute baad AC"),
    "pe_chalega": ("पे चलेगा।", "pe chalega."),
    "chup_on": ("चुप। माइक और कैमरा बंद।", "Chup. Mic aur camera band."),
    "chup_off": ("माइक और कैमरा चालू।", "Mic aur camera chalu."),
    "mic_band_hai": ("माइक बंद है।", "Mic band hai."),
    "mic_band_isliye": ("माइक बंद है, इसलिए पक्का नहीं।", "Mic band hai, isliye pakka nahi."),
    "ek_pal_rukiye": ("एक पल रुकिए।", "Ek pal rukiye."),
    "setup_baaki": ("अभी सेटअप बाक़ी है।", "Abhi setup baaki hai."),
    "ko_phone_kijiye": ("को फ़ोन कीजिए।", "ko phone kijiye."),
    "button_battery_kam": ("बटन की बैटरी कम है।", "Button ki battery kam hai."),
    "ko_bataiye": ("को बताइए।", "ko bataiye."),
    "kya_ac_kharab": ("क्या एसी ख़राब होने पर", "Kya AC kharab hone par"),
    "ko_batate_rahein": ("को बताते रहें?", "ko batate rahein?"),
    "theek_hai_ab": ("ठीक है, अब", "Theek hai, ab"),
    "ko_kuch_nahi_jayega": ("को कुछ नहीं जाएगा।", "ko kuch nahi jayega."),
    # D5, V36 after V05 on a second miss: a draft for the Hindi review.
    "tasveer_chhuiye": ("स्क्रीन पर तस्वीर छूइए।", "Screen par tasveer chhuiye."),
}

HINDI_NUMBERS = [
    "एक", "दो", "तीन", "चार", "पाँच", "छह", "सात", "आठ", "नौ", "दस", "ग्यारह", "बारह", "तेरह", "चौदह", "पंद्रह",
    "सोलह", "सत्रह", "अठारह", "उन्नीस", "बीस", "इक्कीस", "बाईस", "तेईस", "चौबीस", "पच्चीस", "छब्बीस", "सत्ताईस",
    "अट्ठाईस", "उनतीस", "तीस",
]

# Clock hours as said in the read-back: subah 04-11, dopahar 12-15, shaam 16-19, raat 20-03.
PARTS = {"subah": ("सुबह", range(4, 12)), "dopahar": ("दोपहर", [12, 1, 2, 3]),
         "shaam": ("शाम", range(4, 8)), "raat": ("रात", [8, 9, 10, 11, 12, 1, 2, 3])}


def clips():
    """(resource name, Hindi, Hinglish, seconds)."""
    out = []
    for pid, (hi, en) in PHRASES.items():
        out.append((f"p_{pid}", hi, en, 0.3 * max(1, len(en.split()))))
    for n in range(1, 31):
        out.append((f"n{n}", HINDI_NUMBERS[n - 1], str(n), 0.45))
    for part, (hi, hours) in PARTS.items():
        for h in hours:
            out.append((f"h_{part}_{h}", f"{hi} {h} बजे", f"{part} {h} baje", 0.9))
    return out


def tone(path: Path, seconds: float, name: str):
    """A soft placeholder: one 120 ms tone, then silence for the rest; the earcon gets two notes."""
    n = int(RATE * seconds)
    notes = [(660, 0.0), (880, 0.16)] if name == "p_earcon_listen" else [(440 + (sum(map(ord, name)) % 12) * 40, 0.0)]
    s = [0.0] * n
    for f, start in notes:
        a = int(start * RATE)
        for i in range(int(0.12 * RATE)):
            if a + i < n:
                env = math.sin(math.pi * i / (0.12 * RATE))
                s[a + i] += 0.25 * env * math.sin(2 * math.pi * f * i / RATE)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, v)) * 32767)) for v in s))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--script", help="write the recording list (Markdown) to this path")
    args = ap.parse_args()
    if args.script:
        lines = ["| File | Hindi | Hinglish |", "|---|---|---|"]
        lines += [f"| `{name}` | {hi} | {en} |" for name, hi, en, _ in clips()]
        Path(args.script).write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"wrote {args.script}")
        return
    RAW.mkdir(parents=True, exist_ok=True)
    made = 0
    for name, _, _, sec in clips():
        existing = list(RAW.glob(name + ".*"))
        if existing and not args.force:
            continue
        for e in existing:
            e.unlink()
        tone(RAW / f"{name}.wav", sec, name)
        made += 1
    print(f"{made} placeholders written to {RAW}")


if __name__ == "__main__":
    main()
