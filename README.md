<img src="docs/icon.svg" width="72" alt="">

# QuestLine

Your iPhone's texts, calls and notifications inside a Meta Quest 3 or 3S. Works over Bluetooth, with nothing to install on the iPhone.

![Messages screen](docs/messages.webp)

- **Texts:** read and reply, start new ones, your own quick replies, contact names
- **Calls:** rings in the headset too, answer, decline, hold, keypad, recent calls
- **Notifications:** every other iPhone app, with clearing and per-app mute
- **Private:** the app has no internet access, and history stays on the headset

## Beta

Call sound stays on the iPhone for now. On a Quest 3, the iPhone's voice link drops right after it opens. The likely reason is that the only kind an app can ask for uses an older format that newer iPhones refuse. Texting and notifications are new and not yet confirmed on a real headset.

## Install

Turn on Developer Mode on the headset, download `QuestLine.apk` from the [`docs`](docs) folder, and install it. Then pair your iPhone from inside the app. On the iPhone, go to Settings > Bluetooth, tap the (i) next to your Quest, and turn on **Show Notifications** and **Sync Contacts**.

## Build

Android SDK 34 and JDK 17: `gradle assembleRelease`. Tests: `gradle testReleaseUnitTest`.

Not made or endorsed by Apple or Meta.
