# Pakka: on-device AI that runs an elderly parent's AC and TV by Hindi voice, and confirms each command landed

**iQOO Builders Cup – India Edition · Track: Smart Living**

> The parent taps a bedside button and says *"So raha hoon"*. A phone docked facing the AC turns the TV off and sets the AC to 26 °C, sleep mode, off at 4 am. Then it **listens for that AC's own beep or reads its display** to confirm each step. If something didn't work, it retries, and it alerts the child in another city only if it still can't fix the problem and the parent has agreed to alerts.

---

## The problem

Nearly **1 in 4 Indians over 60 live alone or without their children** (LASI).

- **Remotes are hard to use.** AC remotes have tiny buttons and timer menus, so many parents run the AC cold all night or switch it off in the heat.
- **Existing fixes don't fit.** Alexa needs Wi-Fi, an Echo and an IR hub, and phone remote apps need menus.
- **No feedback.** IR is one-way, so none of these can tell whether a 2 am command actually reached the AC.

## Who it's for

| | |
|---|---|
| **User** | A parent aged 60+ with an ordinary split AC and TV, who isn't comfortable with apps |
| **Payer** | Their adult child in another city, who sets Pakka up on a visit home using their old IR phone and a 15-minute checklist |

## What Pakka does

```mermaid
flowchart LR
    A[Tap bed button<br/>'So raha hoon'] --> B[On-device AI plans<br/>TV off · AC 26° · sleep · off 4 am]
    B --> C[Reads AC display first<br/>doesn't undo the parent's own remote]
    C --> D[IR blaster sends]
    D --> E{Confirmed?<br/>that AC's beep · display · TV sound}
    E -- yes --> F[Speaks + big digits<br/>'26 kar diya, 4 baje band hoga']
    E -- no --> G[Retry once]
    G --> E
    G -- still failing --> H[Alert to child, only if the parent agreed<br/>held till morning at night]
```

- **One tap, then speak.** Saying words is optional: if the parent doesn't speak within 4 seconds, Pakka asks *"Sone wala AC lagaun?"*, and a second tap means yes. This helps stroke survivors, people who take their dentures out at night, and any time speech recognition fails.
- **Respects the parent's own remote.** Before changing the AC, Pakka reads its display. If it can't read the display, it asks. It changes only what was asked.
- **Night mode, 10 pm to 6 am:**
  - Pakka speaks only when the parent taps the button.
  - It never asks the parent to get up.
  - It retries a failed step at most once.
  - It holds alerts to the child until morning.
- **TV:** turning it off at bedtime, volume, and 5 favourite channels chosen at setup. TV actions are confirmed by sound. Pakka never mutes the TV in order to speak.
- **Privacy receipt.** Every command ends with a summary on the dock screen: *"mic 4 s · 1 frame deleted · nothing sent"*.

## Pairing without an IR receiver

Phones can send IR but can't receive it, so a phone can't learn codes from a remote. Pakka works out which code the AC understands by listening to the AC instead.

1. **Timed sweep.** Pakka sends candidate codes back to back. Each one is a separate `transmit()` call encoding the same comfortable setting (COOL, 25–26 °C, auto fan). Because each send is synchronous, Pakka knows exactly when each code finished, so **the moment the AC beeps tells it which code matched**.
2. **Probability model.** Pakka keeps a probability for each candidate code family, plus one for "this AC isn't supported". It updates them using this AC's own beep, which is recorded during setup, and its measured rates of missed and false beeps. Pakka stops once one candidate reaches 99% probability, and reports "abhi supported nahi" if "not supported" reaches 95%.
3. **Confirm alone.** Pakka sends the winning code by itself and checks the AC's response (for example, 25 → 26 °C on its display). An IR send can fail without any error being reported, so a code is never accepted on the sweep's evidence alone.
4. **Safety.** Codes that toggle power are never sent. Pairing happens in the daytime with family present, Pakka announces each probe aloud, and it puts the AC back to its earlier power and temperature afterwards.

**Simulation** (40 code families, 5% false beeps, 10% missed beeps; frame timings from IRremoteESP8266, with some frame lengths estimated):

| Method | Average probes | Average time | Wrong pairings |
|---|---|---|---|
| One code at a time (classic universal remote) | 23.6 | 31 s | 37.7% |
| Groups of codes | 11.8 | 25 s | 1.0% |
| **Timed sweep + probability model (Pakka)** | **5.6** | **~20 s** | **0.8%** |

These are simulated figures. In the prototype we will report measured ones.

**Prior art, stated honestly:**
- One For All remotes have an auto-search mode in which the remote steps through codes while the user watches the AC.
- A Philips patent application (WO2010097744A1) narrows down code sets from how the user reacts.
- vivo's Smart Remote asks the user to pick a brand and press a test button.
- Netatmo identifies the AC automatically, but its hardware has an IR receiver.
- tado holds a patent on confirming commands by the AC's beep.

Pakka's difference is that **a phone with no IR receiver senses the AC's response itself**, with no human watching, and uses the timing of the beep plus a calibrated probability model to decide.

**Coverage:** Pakka starts with 38 kHz AC families in the open-source [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) library (LG, Daikin, Samsung, Hitachi, Gree, Midea). Brands the library doesn't cover (for example Lloyd and Godrej) get "abhi supported nahi" rather than a wrong pairing.

## What the phone does

| Phone part | Job in Pakka |
|---|---|
| **IR blaster** | Sends the full AC, TV and set-top box state |
| **Microphone** | One tap to give a command; checks for this AC's own beep and for TV sound |
| **Camera** | One frame per tap, cropped to the AC display area fixed at setup, read on the phone and then deleted |
| **On-device AI** | Gemma 4 E2B through LiteRT-LM (text and vision on the GPU, audio on the CPU) handles free-form Hinglish. It can only call a few safe tools with fixed options, it reads its plan back before acting, and hard limits apply (18–30 °C). A small fixed-phrase recogniser runs on any IR phone |
| **Display** | A dock screen kept on with a black background, showing one large dim-amber number at a time |

**AC and TV control works offline; only alerts need data.** Pakka is not an emergency service: call 112.

## Privacy and consent

- **The parent consents, not the child.** At setup Pakka explains itself in Hindi, and the parent repeats back in their own words what it does. If the parent can't do this, Pakka works as a talking remote only: no alerts, no camera, nothing sent anywhere.
- **The parent approves every alert type.** The child's app shows fault alerts only, such as "AC not responding". It never shows voice, video, a history, or when the parent was last active.
- **Camera:** used only after a tap. Before the first use, Pakka explains why it needs the camera and shows the parent the exact frame it captures. The camera never points at the TV or the bed. Placing the phone face-down ("chup" mode) turns off both the mic and the camera.
- **No audio is stored**, and there is no always-on listening.

## Final on the iQOO 16

On the iQOO 16, Gemma 4 takes **the voice command and the display photo together**, on the phone. For example: "kal raat jaisa kar do, par 2 baje band". The same flow on an ordinary IR phone falls back to fixed phrases.

## Evaluation plan (prototype, Dec 16–20)

| What we test | Numbers we report |
|---|---|
| Pairing: simulator (40 and 80 code families), an ESP32 "mystery AC" box (buzzer, 7-segment display, hidden protocol, mute switch), and 5 real ACs paired in daytime by a non-technical relative | Probes and seconds to pair (distribution), wrong pairings, false and missed beep rates, setup minutes |
| IR bench | Command success against distance, angle and bounce off the ceiling, with a fan and the TV running |
| Daytime usability test with 5–8 people aged 60+, including lying down and with dentures out (no night trials in December) | Task success and wrong-action rate, with confidence intervals per speaker |
| Phone runs on battery, scripted 30–50 actions, compared against an idle baseline | Energy per action in joules (95% CI), p50/p95 latency, temperature rise over 30 minutes |

**Ethics:**
- We run this as a usability test and will ask the institute's ethics committee whether it needs review.
- An information sheet is read aloud in Hindi, the participant repeats it back, and a witness is present.
- No audio is ever published, and recordings are deleted by 31 January.

## How it reaches homes

- **"Maa ka remote" handover:** when a child upgrades their phone, the old IR phone shows a QR code and a 15-minute setup checklist, so it can be set up on the next visit home. Installation costs nothing.
- **Pricing:** the talking remote is free. Alerts to the child cost ₹99/month.
- **Validation:** a pre-launch waitlist with 40 adult children (no payment taken) and short interviews.
- **Pitch to iQOO:** an upgrade-cycle story that gives a retired IR phone a second life.

## Day-1 checks

1. On a vivo/iQOO phone, check `hasIrEmitter()` and `getCarrierFrequencies()`, and use the ESP32 to find the longest IR pattern the phone actually emits.
2. Measure Gemma 4 E2B audio and image latency on a Snapdragon phone.
3. Set the OriginOS options so Pakka isn't killed in the background: autostart, background power use, recents lock.

## Team

- Vishal Kannaujiya, IIT (ISM) Dhanbad
- *(teammates)*
