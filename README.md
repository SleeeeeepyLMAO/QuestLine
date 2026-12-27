<img src="docs/icon.svg" width="72" alt="">

# QuestLine

Your iPhone's texts, calls and notifications inside a Meta Quest 3 or 3S. Works over Bluetooth, with nothing to install on the iPhone.

![Messages screen](docs/messages.webp)

- **Texts:** read and reply, start new ones, group chats, your own quick replies, contact names and photos
- **Calls:** rings in the headset too, answer, decline, hold, keypad, recent calls
- **Contacts:** scroll A to Z, then text, call or FaceTime
- **Notifications:** every other iPhone app, with clearing and per-app mute
- **FaceTime from VR:** open a friend's FaceTime link inside QuestLine. They hear your headset mic and see a card with your letter, then your game when you share your screen
- **Web link calls:** the same thing for friends without an iPhone, in their browser
- **Private:** texts, contacts and history stay on the headset. The internet is only used for headset calls

## Beta

Regular phone calls ring in the headset, but their sound stays on the iPhone. On a Quest 3, the iPhone's voice link drops right after it opens. The likely reason is that the only kind an app can ask for uses an older format that newer iPhones refuse.

FaceTime uses Apple's own web page. Apple doesn't offer screen sharing there, so QuestLine sends the game as the camera picture. It isn't an official integration and Apple could change the page at any time.

Web link calls connect people directly, with the free [PeerJS](https://peerjs.com) server making the introduction. For heavy use, run your own.

iPhones share only recent texts over Bluetooth, so older ones aren't there on day one. QuestLine keeps every text it gets after that. Group chats need Show Notifications, because that's the only place the iPhone names the group. Before the first reply in a group, you check its member list.

Some Horizon OS versions keep pop-ups from sideloaded apps in the notification tray. QuestLine's settings have two fallbacks, and Meta's own phone notifications work alongside it.

## Install

Turn on Developer Mode on the headset, download `QuestLine.apk` from the [`docs`](docs) folder, and install it. Then pair your iPhone from inside the app. On the iPhone, go to Settings > Bluetooth, tap the (i) next to your Quest, and turn on **Show Notifications** and **Sync Contacts**.

## Build

Android SDK 34 and JDK 17: `gradle assembleRelease`. Tests: `gradle testReleaseUnitTest`.

Not made or endorsed by Apple or Meta.
