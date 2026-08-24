# Scroll Break

An Android app that takes the infinite-scroll surfaces away from Instagram, and leaves the rest alone.

It does not block Instagram. Messages, profiles and search keep working. It blocks the rabbit hole.

<p align="center">
  <img src="docs/screenshots/blocks.png" width="240" alt="Blocks screen">
  <img src="docs/screenshots/verify.png" width="240" alt="Guided check">
  <img src="docs/screenshots/timer.png" width="240" alt="Unlock timer">
  <img src="docs/screenshots/menu.png" width="240" alt="Navigation menu">
</p>

## What it does

Three blocks, each switchable on its own:

| Block | What happens |
|---|---|
| **Reels** | Opening the Reels tab takes you back to the Instagram home |
| **Stories** | The Stories viewer closes as soon as it opens |
| **Feed** | Once you scroll past the first few posts, the list jumps back to the top — without refreshing |

The feed is the delicate case. Scrolling back up by *pushing* past the top would trigger Instagram's pull-to-refresh, which loads more content and defeats the point. The app jumps straight to position zero instead, and where the list does not support that it steps up gradually, stopping the moment it reaches the top.

## The unlock timer

Turning a block off means waiting out a countdown and then confirming. The duration is configurable — 5 seconds to 5 minutes — with a deliberately asymmetric rule:

- making the timer **longer** takes effect immediately;
- making it **shorter** takes effect after 30 minutes.

Shortening is the move you would make in the moment of temptation, and that is exactly when the timer still needs to hold. Lengthening only strengthens the commitment, so delaying it would be pointless friction.

Each new shortening restarts the 30-minute wait rather than adding to it, and the wait never grows beyond 30 minutes no matter how drastically you shorten. Without the restart you could step down gradually — 30s to 10s, then 10s to 5s — and weaken the block faster than intended.

## When Instagram changes

Detection relies on the internal names of Instagram's screens, which change with app updates. Rather than failing silently, the app notices and says so:

- a block is marked **"Working"** only if it has actually been seen to fire on the installed version of Instagram; after an Instagram update it goes back to **"Needs checking"**;
- if the service can no longer read any interface element at all, that is reported as a definite failure, not a suspicion;
- the **Check blocks** screen runs a guided test: you open the screen in question while the app watches without intervening. If it fails to recognise the screen, it offers the candidate identifiers it saw, addable with one tap.

That last part means the app can be repaired from the phone — no computer, no new build. To tell a screen's own elements apart from the ones present everywhere (navigation bar, headers), the app counts how many screens each identifier appears on and discards the most common ones: using those as recognisers would fire the block everywhere.

## Privacy

Everything happens on the device. **The app declares no permissions at all** — not even internet access, so it cannot transmit anything by construction. It does not record what you watch, only the technical names of the interface elements used to recognise the screen.

It does need the accessibility permission, and that is scoped to Instagram alone. The filter is applied by Android itself, so with any other app the service never even receives the events.

## Languages

English, Italian, French, Spanish, German. Adding one takes three steps, documented in [`AppLanguage.kt`](app/src/main/java/com/andreabozzali/scrollbreak/AppLanguage.kt).

## Building

Requires JDK 17 or newer and the Android SDK (platform 35).

```bash
./gradlew installDebug
```

For a signed release build, copy `keystore.properties.example` to `keystore.properties` and fill in your keystore details. Without that file the project still builds — the release comes out unsigned rather than failing.

```bash
./gradlew assembleRelease
```

## Limitations

Instagram offers no API for this, so detection leans on the accessibility tree and on the app's internal identifiers. These were derived from real inspections of the interface and can change between versions — which is precisely why the guided check and the "Working" / "Needs checking" states exist.

**Developed and tested on:** Nothing Phone (3a), Android 16, Instagram 443.0.0.48.82.

**Requires** Android 9 or newer. The scroll detection uses an API added in Android 9, which sets the floor.

### Will it work on your phone?

Most likely, yes. The identifiers the app looks for come from Instagram's own APK, not from the phone, so a given Instagram version looks the same on every device. What actually varies is elsewhere:

- **Your Instagram version.** This matters more than your phone. A newer Instagram may have renamed things; that is what the guided check is for.
- **Manufacturer behaviour.** Some vendors — Xiaomi, Samsung and Huawei are the usual suspects — disable accessibility services after a reboot or an app update, or need the app exempted from battery optimisation. Nothing OS is close to stock Android, so this project has only been exercised on the easy case.
- **Instagram's own experiments.** Instagram varies its interface by account and region, so two people on the same version may not see identical screens.

If a block does not fire on your device, run **Check blocks**: it will tell you whether the screen is recognised and offer the identifiers it saw, so you can fix it without touching the code.

## How this was built

Written with the assistance of Claude (Sonnet and Opus) under my supervision. Every design decision, the behaviour of each block and the shape of the interface were reviewed and tested by me on a real device against the real Instagram app.

## Licence

MIT — see [LICENSE](LICENSE).
