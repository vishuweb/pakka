# Pakka: on-device AI that runs an elderly parent's AC, TV and fan by Hindi voice, and checks that each AC command landed

**iQOO Builders Cup – India Edition · Track: Smart Living**

> [!IMPORTANT]
> ### 📄 [View the pitch deck (PDF) →](docs/Pakka-pitch-deck.pdf)
> 13 slides: the problem, how Pakka works, pairing without an IR receiver, business and the prototype status on 20 Dec.

> [!NOTE]
> ### 📱 [Download the prototype APK (v0.1.0) →](https://github.com/vishuweb/pakka/releases/download/v0.1.0/app-release.apk)
> Android 11 or later, arm64. On a phone without an IR blaster it opens in demo mode with a virtual AC, and every result is labelled "Simulated result". Install steps and what works are on the [release page](https://github.com/vishuweb/pakka/releases/tag/v0.1.0).

> The parent taps a bedside button and says *"So raha hoon"*. A phone docked facing the AC turns the TV off, sets the fan to 2, and sets the AC to 26 °C and has it switched off at 4 am. Then it **listens for that AC's own beep, or reads its display when it is lit,** to confirm the AC received the command, and checks the TV by sound. If something didn't work, it retries. It alerts the child in another city only if it still can't fix the problem and the parent has agreed to alerts.

---

## The problem

**In short:** nearly 1 in 4 Indians over 60 live alone or without their children (LASI). The appliances that keep them cool and comfortable, such as the AC, TV and fan, are run by remotes full of symbols and menus. The heat they protect against is increasingly deadly for older people. Today's "smart" fixes need Wi-Fi, extra hardware and apps, and none of them can tell whether a command actually worked. When something goes wrong, the fix is a phone call to a child in another city.

### 1. More parents are growing old without their children at home

- About **1 in 4** Indians over 60 live alone or with only their spouse or others, not with a child (LASI).
- Older people made up **10.5% of India's population in 2022**, and that share is projected to nearly double by 2050 ([Down To Earth](https://www.downtoearth.org.in/climate-change/protecting-indias-geriatric-population-from-the-rising-heat-burden)).
- When the children work in another city, there's nobody at home to fix a setting that went wrong.

### 2. Remotes are designed for people who read manuals

- AC remotes pack every function, including mode, fan, swing, sleep and timers, into small buttons and symbols. One Indian home guide notes it's *"all the more confusing when these settings are embossed as symbols"* ([Gharpedia](https://gharpedia.com/blog/how-to-use-ac-remote-control)).
- Sleep mode and the timer are the settings that make a night both comfortable and cheaper. Sleep mode gradually raises the set temperature by about 0.5–1 °C an hour. Yet the timer is *"consistently among the most underused features in Indian homes"* ([Digit](https://www.digit.in/news/home-appliances/electricity-bill-too-high-before-blaming-your-ac-check-these-5-hidden-remote-settings-first.html)).
- **Anecdote, but typical:** after failing to make sense of "sleep", one older person decided the AC remote *"is good for just switching on and switching off"* ([blog](https://sriramv.com/2020/06/19/struggles-with-ac-remote/)).
- **The result:** the AC runs at full cold all night, or stays off in the heat.

### 3. Heat is dangerous for older people, especially at night and when alone

- In 10 Indian cities, daily deaths among older people rose **14.7%** during extreme heat.
- India saw a **55% rise in heat-related deaths among people over 65** between 2000–04 and 2017–21.
- People living alone or with limited support often **delay seeking help**, which leads to higher mortality.
- Persistent night-time heat hinders recovery and rest ([Down To Earth](https://www.downtoearth.org.in/climate-change/protecting-indias-geriatric-population-from-the-rising-heat-burden)).
- So a cool night that **actually happens** is a safety issue, not just a comfort.

### 4. Power cuts undo whatever was set

- Power cuts can hit during the hottest weeks. In the 2023 Uttar Pradesh heatwave, outages left people without fans or air conditioners ([PBS/AP](https://www.pbs.org/newshour/world/seniors-advised-to-stay-indoors-amid-sweltering-heat-wave-in-northern-india)).
- Some ACs don't switch back on by themselves when power returns ([Mi support](https://www.mi.com/my/support/faq/details/KA-594357)).
- Restarting too soon can stress the compressor: guides advise waiting at least 5 minutes ([Cooling Insights](https://coolinginsights.com/problems/ac-not-starting-after-power-cut)).
- Timer settings should be rechecked after load-shedding ([NoBroker](https://www.nobroker.in/ac-services/how-to-set-timer-in-ac-remote-acgd)).
- An older person woken by heat at 2 am after a power cut has to find the remote in the dark and set everything again.

### 5. Worry about the bill leads to too little cooling, or the wrong kind

- High electricity costs push families to use cooling *"only sparingly"*, even during heatwaves ([ThePrint](https://theprint.in/india/high-electricity-costs-leave-many-families-in-india-unable-to-afford-cooling-during-heatwaves/2936237/)).
- The settings that save money, sleep mode and an off-timer, are exactly the ones people find hardest to use (section 2).

### 6. TV and fan remotes are a daily frustration

- TV is company for many older people, but it has a remote for the TV and another for the set-top box.
- On an Indian forum, one person notes that choosing the right input for the set-top box *"deters senior citizens"*, and that their mother worries she'll damage the TV by pressing the wrong button ([HiFiVision](https://hifivision.com/goto/post?id=1004197)).
- Carers describe the same daily cycle: a wrong button, the picture goes, then a phone call for help ([Carers UK forum](https://forum.carersuk.org/t/technical-advice/65375)).
- BLDC ceiling fans add yet another remote: most can't be controlled from a wall regulator at all ([Bajaj Electricals](https://www.bajajelectricals.com/blogs/fans/best-bldc-ceiling-fan-india)).

### 7. Smartphones and voice assistants don't close the gap

- Reported summaries of HelpAge India data say about **66% of elders find digital tools "too confusing" and 51% fear making mistakes** ([summary](https://www.academicjobs.com/in/research-publication-news/digital-literacy-indian-seniors-pune-nature-study-academicjobs-11535)).
- In rural India, many older couples **share one smartphone** ([Sage, 2025](https://journals.sagepub.com/doi/10.1177/20501579251378548)).
- Voice assistants help, but they aren't built for older users:
  - In a month-long in-home study, older adults' errors with voice assistants often **escalated when they tried to correct them** ([Mahmood et al., 2024](https://arxiv.org/abs/2403.02421)).
  - Speech-recognition errors are significantly higher for people with dementia ([arXiv, 2026](https://arxiv.org/pdf/2602.23436)).

### 8. Today's smart-home fixes can't confirm anything

- **No feedback.** IR is one-way, so a hub *"does not know if the AC actually received the signal it sent"*. The app shows what it thinks happened, not what actually happened ([BuildTrack](https://www.buildtrack.in/blog/?p=515)).
- **Breaks when the old remote is used.** Sensibo warns that using the AC's own buttons loses sync and leads to incorrect commands, and advises not using them ([Sensibo](https://support.sensibo.com/troubleshooting/window-portable-ac-device-app-do-not-match)). In shared homes, someone uses the original remote, and a scheduled "on" can then switch the AC **off** ([Home Assistant forum](https://community.home-assistant.io/t/ac-current-state-when-manually-changed-using-original-remote/1423)).
- **A beep isn't proof.**
  - Users report an AC that beeps on "off" but stays on ([Home Assistant forum](https://community.home-assistant.io/t/daikin-ac-atxc35b-ftxc35b-broadlink-rm4-smartir-bip-on-off-command-but-ac-doesnt-turn-off/1023258)).
  - LG ACs beep five times for an unsupported function ([LG](https://www.lg.com/levant_en/support/product-help/CT40005031-20153196112349)).
  - GE documents two beeps for a failed press ([GE](https://products.geappliances.com/appliance/gea-support-search-content?contentId=23876)).
- **Setup and hardware.**
  - Indian smart IR hubs cost about ₹800–1,300 ([price guide](https://smarthousegears.com/articles/best-smart-ir-blaster-universal-remote-indian-homes)) and need 2.4 GHz Wi-Fi and a clear view of the AC ([Smart House Gears](https://smarthousegears.com/articles/how-to-make-ac-smart-india)).
  - Voice IR speakers need Wi-Fi, a Google account and app setup ([GSMArena](https://www.gsmarena.com/xiaomi_smart_speaker_ir_control_review-news-55557.php)).
  - Through Google Home, a Tuya IR AC can appear as on/off only, with no temperature control ([Home Assistant forum](https://community.home-assistant.io/t/how-to-control-dumb-ac-air-conditioner-and-fans-via-tuya-ir-rf-remote-from-ha/597119)).
  - A generic IR blaster may only switch an Atomberg fan on and off ([user report](https://groups.google.com/g/tachopbeltton/c/hNhCF5Ay614)).

### 9. The child becomes the help desk

- **Anecdotes, but familiar to anyone with ageing parents:**
  - One adult child's father lives alone and isn't skilled with a smartphone, and the child worries he could fall and not be able to get help ([Blind](https://www.teamblind.com/post/remote-healthcare-for-aging-parents-qqhnejfc)).
  - Another lives 90 minutes away, and her mother called one evening wanting her to drop everything and come help with the TV remote ([AgingCare](https://www.agingcare.com/questions/amp/462707)).
- Without a way to know whether something at home actually worked, the child either worries or keeps calling.

### What this adds up to

| Problem | What happens today | What Pakka changes |
|---|---|---|
| Menus and symbols | AC on full all night, or off in the heat | One phrase sets the temperature and the off-time (AC sleep mode is planned) |
| Heat risk when alone | A missed command goes unnoticed | Every AC command is checked by beep or display, and retried |
| Power cuts | AC stays off, or the timer is lost | Waits, restores the setting and timer, and confirms |
| TV and set-top box | Wrong input or mute, then a phone call | *"TV theek karo"* turns the TV on and ends mute, checked by sound |
| Smart hubs | Wi-Fi, a hub, apps, no confirmation, broken by the old remote | Control works offline with no hub or Wi-Fi (an old IR phone, a stand and a bed button); only alerts need data. The old remote keeps working |
| Voice assistants | Corrections spiral, open-ended talk | A button, a short phrase, read-back, and a second tap for "yes" |
| The child as help desk | Worry and repeated calls | Alerts only for failures the parent has agreed to share |

## Who it's for

| | |
|---|---|
| **User** | A parent aged 60+ with an ordinary split AC, a TV and set-top box, and often a remote-controlled BLDC fan, who isn't comfortable with apps |
| **Payer** | Their adult child in another city, who sets Pakka up on a visit home with their old IR phone, a stand, a large Bluetooth bed button (about ₹300) and a 15-minute checklist |

## What Pakka does

This section describes what the build does. What has been tested on real hardware so far is listed under [Prototype status](#prototype-status-round-2-20-dec).

<p align="center">
  <img src="docs/pakka-flow.svg" width="100%" alt="Pakka flow: the parent presses the bed button or the on-screen button and says 'So raha hoon'; Pakka plans the steps on the phone; it reads the plan back and sends only if the parent presses again within 10 seconds; the IR blaster sends; if the AC's beep or display, or the TV's sound, confirms a step, Pakka says what it checked; a step that can't be checked (the fan, a channel, chup mode, or a TV whose sound didn't change) is reported as sent, with no retry and no alert; if the AC doesn't answer, it retries once; if it still fails, it says so and alerts the child, only for alert types the parent said yes to, held till 6 am at night; each result comes with a privacy receipt.">
</p>

- **No app or menu for the parent.** Pakka is used by voice and one button: a big bedside button, or the large amber button on the dock's screen, which does the same. There's no menu or setting to navigate.
- **One tap, then speak.** Saying words is optional: if the parent doesn't speak within 4 seconds, Pakka offers a default, *"AC 26 pe chalaun?"* by day or *"Sone wala AC lagaun?"* from 8 pm to 6 am, and a second tap within 10 seconds of the question means yes. With no second tap, nothing is sent. This helps stroke survivors, people who take their dentures out at night, and any time speech recognition fails.
- **The old remote still works.** At the final, Pakka reads the AC's display before changing it, instead of assuming what the AC is set to, and asks if it can't read it. This build plans from the last setting it confirmed and reads the display only after sending. AC remotes resend every setting at once, so Pakka keeps the temperature and mode it knows, changes what was asked, and uses the values from setup for settings the display doesn't show (such as swing).
- **A beep isn't proof, and not every beep means "OK".** ACs use different beep patterns. On LG units, five beeps mean the function isn't supported, and GE documents two beeps for a failed button press. Pakka learns this AC's "OK" beep during setup, treats a different pattern as a failure, checks the display as well, and retries if they don't agree.
- **Power-cut recovery.** The docked phone notices when its charger loses power. When power returns:
  - If the AC has auto-restart, Pakka hears its restart beep and doesn't resend anything.
  - If it doesn't (some ACs don't switch back on by themselves), Pakka waits about 5 minutes so the compressor isn't restarted too soon. Then it restores the last setting and the off-time, and confirms by beep. The camera is never used without a tap.
  - At night this happens silently, because the parent approved it during setup.
- **TV and set-top box.** TV off at bedtime and the volume, checked by the TV's sound, and up to 5 favourite set-top box channels chosen at setup, reported as sent. *"TV theek karo"* runs a rescue: the TV on (only where it has a separate on code), then volume up, which also ends mute, checked by sound. Input and the set-top box aren't changed yet. Pakka never mutes the TV in order to speak.
- **BLDC ceiling fans.** Most BLDC fans are controlled only by remote, not by a wall regulator, and they are a fast-growing share of fans sold in India. Pakka sends their IR codes (Atomberg uses the NEC protocol), so *"pankha 2 pe"* (speeds 1 to 5) and the fan on or off are one phrase away. Fan commands are reported as sent, not as done; confirming by the fan's beep comes later.
- **Night mode, 10 pm to 6 am:**
  - Pakka speaks only when the parent taps the button.
  - It never asks the parent to get up.
  - It retries a failed step at most once.
  - It holds alerts to the child until morning.
- **Privacy receipt.** Each result on the dock screen comes with a summary line: how long the mic was on, how many camera frames were read and deleted, and whether anything was sent.

## Why existing tools fall short

Problems that users and vendors report with today's IR remotes and hubs:

| Reported problem | Where it's reported | What Pakka does |
|---|---|---|
| IR is one-way, so a hub can't tell whether the AC received a command. The app shows the last command sent, not what actually happened | [BuildTrack](https://www.buildtrack.in/blog/?p=515) | Checks each AC command by that AC's own beep or its display, and checks TV actions by sound |
| Using the AC's physical remote breaks sync, and the vendor's advice is to stop using the physical buttons | [Sensibo support](https://support.sensibo.com/troubleshooting/window-portable-ac-device-app-do-not-match), [Home Assistant forum](https://community.home-assistant.io/t/ac-current-state-when-manually-changed-using-original-remote/1423) | At the final, re-reads the display before any change. This build plans from the last setting the AC confirmed |
| An AC beeps on a command but doesn't act on it | [Home Assistant forum (Daikin)](https://community.home-assistant.io/t/daikin-ac-atxc35b-ftxc35b-broadlink-rm4-smartir-bip-on-off-command-but-ac-doesnt-turn-off/1023258) | Checks the display as well as the beep, and retries |
| Some ACs don't turn back on after a power cut, and restarting too soon can stress the compressor | [Mi support](https://www.mi.com/my/support/faq/details/KA-594357), [Cooling Insights](https://coolinginsights.com/problems/ac-not-starting-after-power-cut) | Waits, restores the last setting and timer, and confirms |
| Sleep mode and the timer are among the most underused features in Indian homes | [Digit](https://www.digit.in/news/home-appliances/electricity-bill-too-high-before-blaming-your-ac-check-these-5-hidden-remote-settings-first.html) | One phrase sets the temperature and the off-time: *"So raha hoon"* |
| Smart IR hubs in India need 2.4 GHz Wi-Fi and a clear view of the AC | [Smart House Gears](https://smarthousegears.com/articles/how-to-make-ac-smart-india) | No Wi-Fi needed for control; setup checks the phone's position with a beep test |
| Voice IR speakers (such as Xiaomi's Smart Speaker IR Control, ₹4,999–5,999) control an AC through Google Assistant and the Mi Home app. That needs Wi-Fi, a Google account and app setup, and nothing confirms the AC received the command | [GSMArena review](https://www.gsmarena.com/xiaomi_smart_speaker_ir_control_review-news-55557.php), [Mi India](https://mi.com/in/xiaomi-smart-speaker-ir-control) | Control works offline with no hub or Wi-Fi (only alerts need data), and checks every AC command by its beep or display |
| Through Google Home, a Tuya IR AC can show up as an on/off-only device with no temperature control, and generic IR blasters may only switch an Atomberg fan on and off | [Home Assistant forum](https://community.home-assistant.io/t/how-to-control-dumb-ac-air-conditioner-and-fans-via-tuya-ir-rf-remote-from-ha/597119), [user report](https://groups.google.com/g/tachopbeltton/c/hNhCF5Ay614) | Sends the full AC state, and the fan's speed and power codes |
| AC "error" beeps sound like "OK" beeps to a simple detector: LG units beep five times for an unsupported function, and GE documents two beeps for a failed button press | [LG support](https://www.lg.com/levant_en/support/product-help/CT40005031-20153196112349), [GE Appliances](https://products.geappliances.com/appliance/gea-support-search-content?contentId=23876) | Learns this AC's own "OK" beep and treats other patterns as failures |

## Design choices backed by research

| Finding | Source | Pakka's design |
|---|---|---|
| In a month-long in-home study, older adults' errors with voice assistants often escalated when they tried to correct them | [Mahmood et al., 2024](https://arxiv.org/abs/2403.02421) | No open-ended correction loop: Pakka reads its plan back, and a second tap means "yes" |
| Elaborate feedback on what was executed lowered cognitive load in voice interfaces | [RIT thesis](https://repository.rit.edu/theses/12745) | Speaks what actually happened: *"AC pe 26 hai, pakka. 4 baje band hoga"* when the display shows it, or *"AC ne beep kiya, 26 bheja hai"* when only the beep came back |
| In 10 Indian cities, daily deaths among older people rose 14.7% during extreme heat, and those living alone often delay seeking help | [Down To Earth](https://www.downtoearth.org.in/climate-change/protecting-indias-geriatric-population-from-the-rising-heat-burden) | A cool night that actually happens, and power-cut recovery |
| Most BLDC fans are remote-only, and BLDC fans are a fast-growing share of fans sold in India | [Bajaj Electricals](https://www.bajajelectricals.com/blogs/fans/best-bldc-ceiling-fan-india), [market estimate](https://www.multibagg.ai/market-pulse/articles/ipo/bldc-fans-market-share-fy2031-rhp-cmxcxa38p000xnxmjxp2k3ftp) | Fan control widens Pakka beyond the roughly 1 in 10 Indian homes that have an AC ([Business Today](https://www.businesstoday.in/india/story/only-1-in-10-indian-households-has-an-ac-why-indias-appliance-market-has-a-long-runway-557625-2026-09-24)) |

## Pairing without an IR receiver

Phones can send IR but can't receive it, so a phone can't learn codes from a remote. Pakka works out which code the AC understands by listening to the AC instead.

1. **Timed sweep.** Pakka sends candidate codes back to back. Each one is a separate `transmit()` call encoding the same comfortable setting (COOL, 25–26 °C, auto fan). Because each send is synchronous, Pakka knows exactly when each code finished, so **the moment the AC beeps tells it which code matched**.
2. **Probability model.** Pakka keeps a probability for each candidate code family, plus one for "this AC isn't supported". It updates them using this AC's own beep, which is recorded during setup, and its measured rates of missed and false beeps. Pakka stops once one candidate reaches 99% probability, and reports "abhi supported nahi" if "not supported" reaches 95%.
3. **Confirm alone.** Pakka sends the winning code by itself with a one-degree change and checks the AC's response. In this build that is the AC's own beep, twice in a row; checking the display too (for example, 25 → 26 °C) comes at the final. An IR send can fail without any error being reported, so a code is never accepted on the sweep's evidence alone.
4. **Safety.** Codes that toggle power are never sent. Pairing is meant to be done in the daytime with family present, Pakka announces each probe aloud, and it puts the AC back to its earlier power and temperature afterwards.

**Simulation** (40 equally likely code families, a noisy beep detector with missed and false beeps, and frame timings from IRremoteESP8266, with some frame lengths estimated). A "probe" is one IR burst of up to 2 seconds:

| Method | Average probes | Average time | Slowest 10% of runs | Wrong pairings |
|---|---|---|---|---|
| One code at a time (classic universal remote) | 31.5 | 41 s | 68 s | 0.8% |
| Groups of codes | 11.8 | 25 s | 38 s | 1.0% |
| **Timed sweep (beep timing) + probability model (Pakka)** | **5.6** | **~20 s** | **25 s** | **0.8%** |

These are simulated figures. Every method uses the same stop rule (99% for one code, or 95% for "not supported") and runs until it stops, so all three end up about equally accurate. Pakka's gain is speed: about half the average time of trying one code at a time, and 25 s instead of 68 s for the slowest 10% of runs. Probe counts don't compare across rows, because in the simulation Pakka's first probe is the sweep, which sends all 40 simulated code families (the prototype has nine). An earlier version of this table showed 37.7% wrong pairings for one code at a time; that came from a 30-probe limit in the simulation, which often stopped before the right code was sent. In the simulation, the timed sweep packs back-to-back frames into bursts of up to 2 seconds. Some phone IR drivers reject long patterns, so the prototype sends one code per `transmit()` call, which adds a few milliseconds of overhead per code.

**Measured so far:** one pairing run on a real LG AC, from a Xiaomi Mi 10i, took 38.6 s. That is a single run, so it isn't yet a comparison with the simulated figures.

**Prior art, stated honestly:**
- One For All remotes have an auto-search mode in which the remote steps through codes while the user watches the AC.
- A Philips patent application (WO2010097744A1) narrows down code sets from how the user reacts.
- vivo's Smart Remote asks the user to pick a brand and press a test button.
- Netatmo identifies the AC automatically, but its hardware has an IR receiver.
- tado holds a patent on confirming commands by the AC's beep.

Pakka's difference is that **a phone with no IR receiver senses the AC's response itself**, with no human watching, and uses the timing of the beep plus a calibrated probability model to decide.

**Coverage:** the prototype sends nine 38 kHz AC protocols ported from the open-source [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) library: LG (two variants), Voltas (two variants), Daikin (280-bit), Coolix, Midea, Gree and Samsung. ACs whose power button is a toggle are left out for now, because Pakka never sends an AC a code that toggles its power. ACs whose protocol isn't among these nine should get "abhi supported nahi" rather than a wrong pairing: Pakka accepts a code only at 99% confidence, and says not supported at 95% confidence that none fits (designed this way, not yet tested on an unsupported AC). Tested on a real AC so far: one LG. The build also sends codes for LG, Samsung and Sony TVs, the Tata Play set-top box and the Atomberg fan; none of these has been tested on a real device yet.

## What the phone does

<p align="center">
  <img src="docs/pakka-architecture.svg" width="100%" alt="Pakka architecture: on the phone, a press opens a short mic window; fixed Hindi phrases (Vosk) or, on 8 GB phones, Gemma 4 E2B plan the command within fixed safety limits; Pakka reads the plan back and sends only after a second press; the IR blaster sends to the AC, TV, set-top box and fan; Pakka checks by the AC's own beep, the AC display digits or the TV's sound, retries once and tells the parent. Only alerts need data: a queue on the phone, a relay and a Telegram bot to the child.">
</p>

| Phone part | Job in Pakka |
|---|---|
| **IR blaster** | Sends the full AC state, plus TV, set-top box and fan commands |
| **Microphone** | One tap to give a command; checks for this AC's own beep and for TV sound |
| **Camera** | On only from a tap until about 15 s after the command. Each frame is cropped to the AC display area fixed at setup, read on the phone and deleted at once; the receipt shows how many |
| **On-device AI** | Gemma 4 E2B through LiteRT-LM handles free-form Hinglish on phones that report at least 7 GB of RAM. It hears the audio on the CPU. It tries the GPU first, then the CPU, then a text-only CPU mode in which spoken commands use the fixed phrases. Measured on a realme NARZO 70 Pro (MediaTek Dimensity 7050, 8 GB): the model loads on the GPU in 4–8 s (58 s for the initial load, which includes checking the file), and a typed request took 7.8–9.7 s, so 8 of 14 reached the 8 s limit Pakka had then; it now waits up to 15 s, while the dock shows that it is working. Past the limit Pakka sends nothing: it asks again, and for speech it offers the one-tap choice. Common commands such as "AC 22 kar do" don't need the model: the fixed phrases answer at once. In those runs it also chose a wrong setting 4 times in 11 (for example 29 °C for "kamra bahut garam hai"), which is why every plan is read back before anything is sent. The model is a separate download of about 2.5 GB, never inside the app. It can only call a few safe tools with fixed options, it reads its plan back before acting, and hard limits apply (18–30 °C). A small fixed-phrase recogniser runs on any IR phone. The prototype doesn't use Gemma's vision: Pakka's own 7-segment reader reads the AC display |
| **Display** | A dock screen kept on, on black: a bedside clock, the device being set and its result in large warm-white text, one amber button, and dim red at night |

**AC, TV and fan control works offline; only alerts need data.** Not an emergency service: call 112.

## Privacy and consent

- **The parent consents, not the child.** At setup Pakka explains itself in Hindi, and the parent approves each alert type with their own tap. At the final, the parent also repeats back in their own words what it does. Without this consent, Pakka works as a talking remote only: no alerts and nothing sent anywhere.
- **The parent approves every alert type.** The child gets fault alerts only. In this build they arrive on Telegram, through the team's alert relay, and two types are raised: "AC not responding" and "Power came back, but the AC did not restart". An alert never carries voice, video, a history, or when the parent was last active.
- **Camera:** used only after a tap. Before the first use, Pakka explains why it needs the camera and shows the parent the exact frame it captures. The camera never points at the TV or the bed. Placing the phone face-down ("chup" mode) turns off both the mic and the camera.
- **No audio is stored**, and there is no always-on listening.

## Final on the iQOO 16

On the iQOO 16, Gemma 4 takes **the voice command and the display photo together**, on the phone. For example: "kal raat jaisa kar do, par 2 baje band". The same flow on an ordinary IR phone falls back to fixed phrases.

## Prototype status (Round 2, 20 Dec)

**Try it:** install the APK, press the big button and say "AC 24 kar do" (or say nothing, then press again for yes). Pakka reads the plan back, sends only after a second press within 10 s, then listens for the AC's beep. To see a failure in demo mode: hold a top corner for 3 s, tap Version 7 times, then Developer > Unplug. Pakka retries once and tells the parent; with alerts set up, the child gets a Telegram alert.

| | |
|---|---|
| **Tested on one real LG AC, from a Xiaomi Mi 10i** | The read-back and the yes press; pairing by beep timing (38.6 s, one run); the AC's beep on a set command and on an off command; a failure with the phone's IR window covered (no beep after two sends, and the parent is told) |
| **Also tested** | Telegram alerts through the relay; Gemma 4 E2B on a realme NARZO 70 Pro (8 GB), where a typed request took 8–10 s |
| **Simulated** | The pairing speed-up figures in "Pairing without an IR receiver" above |
| **Not tested yet** | A TV, set-top box or fan; any other AC; reading an AC's display with the camera; the usability test with people aged 60+ |

The evaluation plan below is what we set out to measure, with where each test stands; the rows above are what was done by the Round 2 deadline.

### Screenshots

From the screen recordings of the Mi 10i in the demo, on the real LG AC (not mock-ups).

<table><tr><td align="center" width="16%"><img src="docs/screenshots/01-listening.png" alt="Ready: press, then speak" width="100%"><br><sub>Ready: press, then speak</sub></td><td align="center" width="16%"><img src="docs/screenshots/02-read-back.png" alt="The plan, read back before anything is sent" width="100%"><br><sub>The plan, read back before anything is sent</sub></td><td align="center" width="16%"><img src="docs/screenshots/03-beep-heard.png" alt=""AC ne beep kiya": the AC's beep was heard" width="100%"><br><sub>"AC ne beep kiya": the AC's beep was heard</sub></td><td align="center" width="16%"><img src="docs/screenshots/04-no-answer.png" alt="No beep after two sends: the parent is told what to do" width="100%"><br><sub>No beep after two sends: the parent is told what to do</sub></td><td align="center" width="16%"><img src="docs/screenshots/05-pairing.png" alt="Set-up: finding the AC's code by its beep" width="100%"><br><sub>Set-up: finding the AC's code by its beep</sub></td><td align="center" width="16%"><img src="docs/screenshots/06-paired.png" alt="Paired with the LG" width="100%"><br><sub>Paired with the LG</sub></td></tr></table>

<p align="center"><img src="docs/screenshots/07-telegram-alert.png" width="46%" alt="The child's Telegram: 'Maa ka AC jawab nahi de raha', then 'Maa ko call karein' and the call-112 line"><br><sub>The alert on the child's Telegram when the AC doesn't answer (from a test on 20 Dec). It says: Maa's AC is not responding; call Maa.</sub></p>

## Tech stack

| Part | What it uses |
|---|---|
| **App** | Kotlin 2.4, Jetpack Compose (Material 3), Android 11+ (min SDK 30, target SDK 36), arm64 only. Gradle with a version catalog, Java 17 |
| **IR** | Android's `ConsumerIrManager` (the phone's IR blaster). AC frames come from `ir-codec`, a pure Kotlin port of nine 38 kHz AC protocols from [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266); TV, set-top box and fan codes are in `core` |
| **Speech in** | [Vosk](https://alphacephei.com/vosk/) small Hindi model for the fixed phrases, and Silero VAD through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) to tell when the parent stops speaking. Both run on the phone |
| **Free-form requests** | Gemma 4 E2B through Google's [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), on the phone, only on phones that report at least 7 GB of RAM (8 GB phones). An optional 2.5 GB download, checked by size and SHA-256 |
| **Speech out** | 121 pre-recorded Hindi voice clips, played on the phone (no text-to-speech service) |
| **Checking the AC** | Pakka's own code: a beep detector tuned to this AC's beep at setup, and a 7-segment digit reader on CameraX frames, both in `core` |
| **Alert relay** | TypeScript on [Hono](https://hono.dev/), run on Cloudflare Workers with D1, or on a laptop with Node and SQLite. Sends fixed-text alerts through the Telegram Bot API. Tested with Vitest |
| **Tests** | JUnit 5 and kotlinx-coroutines-test: 95 test files across `core`, `ir-codec` and the app. Most of the logic is in `core`, which has no Android dependency, so it runs on any JVM |

## Repo structure

```
pakka/
├── android/                      the app (Gradle project)
│   ├── app/                      Android: dock screen, setup, mic, camera, IR, alerts
│   │   └── src/main/kotlin/app/pakka/
│   │       ├── dock/             the bedside screen, and the service that runs each command
│   │       ├── setup/            setup: AC, TV, set-top box, fan, alerts
│   │       ├── pairing/          pairing an AC by beep timing, and recording its beep
│   │       ├── speech/           Vosk listener and voice-activity detection
│   │       ├── llm/              Gemma 4 E2B through LiteRT-LM, and its download
│   │       ├── camera/           display crop and the camera frames it reads
│   │       ├── ir/               the phone's IR blaster
│   │       ├── tts/              the recorded Hindi voice lines
│   │       ├── alerts/           the queue's link to the relay
│   │       ├── power/            power-cut detection and recovery
│   │       ├── demo/             the virtual AC for phones without an IR blaster
│   │       ├── tv/, fan/         TV, set-top box and fan control
│   │       └── ui/               Compose screens and theme
│   ├── core/                     pure Kotlin, no Android: the logic, unit tested on the JVM
│   │   └── src/main/kotlin/app/pakka/core/
│   │       ├── nlu/              fixed phrases, plan building, read-back, model output checks
│   │       ├── pairing/          timed sweep, probability model, stop rules
│   │       ├── verify/, audio/   beep detection and the result of each check
│   │       ├── vision/           7-segment digit reader
│   │       ├── ir/               TV, set-top box and fan codes, IR pattern limits
│   │       ├── input/            press, yes window and the no-words offer
│   │       ├── safety/, night/   temperature limits, rate limits, night rules
│   │       ├── power/            power-cut restore steps
│   │       ├── alerts/           alert queue, consent, retry timing
│   │       └── privacy/          chup mode and the privacy receipt
│   └── third_party/ir-codec/     AC protocols ported from IRremoteESP8266 (its licence is kept)
├── relay/                        the alert relay: Telegram, status page, Workers or Node
│   ├── src/                      routes, storage (D1, SQLite, memory) and message text
│   └── test/                     Vitest tests
├── scripts/                      fetch_models.py (the speech models, pinned and checked)
└── docs/                         pitch deck PDF, diagrams and screenshots
```

**Build from source:** run `python scripts/fetch_models.py` once (it downloads the Vosk Hindi model, Silero VAD and sherpa-onnx, which the repo doesn't hold), then `./gradlew :app:assembleDebug` in `android/`. Run the tests with `./gradlew test`, and the relay's with `npm test` in `relay/`.

## Evaluation plan, and where it stands

| What we test | Numbers we report | On 20 Dec |
|---|---|---|
| Pairing: simulator (40 and 80 code families, labelled simulated), a virtual AC in the app with a hidden protocol, and one borrowed AC (10 pairing runs in one evening session). More ACs, and setup by a non-technical relative, at the final | Probes and seconds to pair (distribution), wrong pairings, false and missed beep rates, with n and the number of AC models | Simulator: done (40 families, figures above). Virtual AC: in the app's demo mode. Real AC: one LG, one pairing run (38.6 s), not the 10 planned |
| IR reach: a TV at 1 m and 3 m, and a placement check on the borrowed AC. The full grid (angles, ceiling bounce, fan and TV running) needs a receiver or more AC time, so it comes at the final | Success rate with 95% intervals | Not done: no TV tested yet |
| Daytime usability test with 5–8 people aged 60+, including lying down and with dentures out (no night trials in December) | Task success and wrong-action rate, with confidence intervals per speaker | Not done |
| Phone runs on battery: 6 pairs of 5-minute idle and active blocks (scripted actions), current and voltage sampled once a second | Energy per action in joules (95% CI), p50/p95 latency, temperature rise | No results to report yet |

**Ethics:**
- We run this as a usability test and will ask the institute's ethics committee whether it needs review.
- An information sheet is read aloud in Hindi, the participant repeats it back, and a witness is present.
- No audio is ever published, and recordings are deleted by 31 January.

## How it reaches homes

- **"Maa ka remote" handover:** when a child upgrades their phone, the old IR phone shows a QR code and a 15-minute setup checklist, so it can be set up on the next visit home. No installer is needed: the only purchases are a phone stand and a bed button (about ₹300).
- **Pricing:** the talking remote is free. Alerts to the child cost ₹99/month.
- **Validation:** a pre-launch waitlist with 40 adult children (no payment taken) and short interviews.
- **Pitch to iQOO:** an upgrade-cycle story that gives a retired IR phone a second life.

## Day-1 checks

1. **Done:** third-party apps can use the IR blaster on vivo/iQOO phones. **Still to do:** log `getCarrierFrequencies()`, and find the longest IR pattern the phone accepts (from its kernel and driver, then one long frame on the borrowed AC).
2. Measure Gemma 4 E2B load time and audio latency on a Snapdragon phone (image input is for the final). So far it is measured on a MediaTek phone, the realme above.
3. Set the OriginOS options so Pakka isn't killed in the background: autostart, background power use, recents lock.

## Team

- Vishal Kannaujiya, IIT (ISM) Dhanbad
- Shivansh Gautam, IIT (ISM) Dhanbad
