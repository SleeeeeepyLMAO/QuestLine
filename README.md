<img src="docs/icon.svg" width="72" alt="">

# QuestLine

Free calls, chats and screen sharing between Meta Quest 3 and 3S headsets, while you play.

![A call with a shared game](docs/call.webp)

- **Calls:** ring a friend or a whole group, with up to 8 people talking at once. Everyone is a circle with their letter and a ring that moves with their voice
- **Screen sharing:** show your game with its sound, in Smooth (720p), Balanced (900p) or Sharp (1080p)
- **Chats:** text one friend or a group of up to 50. Send photos, screenshots, videos and GIFs from the headset's gallery, search GIFs on KLIPY, or a voice message. React, reply, edit, unsend, search, pin and mute
- **Friends:** add people by username, see which game they're in and press Join to open the same one. Only people you accept can text or call you
- **Small window:** a compact version with mute, share and leave. It can open by itself when a game starts
- **Profile pictures:** from your files or the headset's camera
- **Accounts:** a username and password, with a recovery code. Google and Microsoft sign-in show up when the server has them switched on
- **Mute in a game:** press volume down, then up
- **Test bot:** press the version number under You seven times. The Developer page makes a bot that texts, calls, repeats what you say and shares a test picture
- **iPhone Connection (beta):** texts, notifications and FaceTime from a paired iPhone, over Bluetooth

## Install

Turn on Developer Mode on the headset, then get `QuestLine.apk` from the [download page](https://sleeeeeepylmao.github.io/QuestLine/docs/).

## Good to know

- Calls go straight between headsets and are encrypted. Messages are stored on the server so everyone in a chat gets them, and they aren't end-to-end encrypted. [What QuestLine keeps](https://sleeeeeepylmao.github.io/QuestLine/docs/privacy.html)
- In a call, everyone sends their screen to everyone watching. The more people watching, the smaller the picture gets.
- Pop-ups over games use Meta's Horizon Platform SDK, which needs a Meta app ID. Without one, QuestLine falls back to normal Android notifications, and Quest often keeps those in the tray.
- In the iPhone part, regular phone calls ring in the headset but their sound stays on the iPhone.

- Two versions come from the same code. `full` is the one on the website. `store` leaves out everything the Meta Horizon Store doesn't allow: the iPhone part, usage access and overlay access.
- To show your game by itself, QuestLine needs Usage access. Without it, only games started from its Games page show.

## Run your own server

The server is a [Supabase](https://supabase.com) project. Everything it needs is in [`backend`](backend).

1. `supabase link`, then `supabase db push`
2. `supabase functions deploy account --no-verify-jwt`
3. Put the project's address and its public (anon) key in `docs/server.json`. The app reads that file when it starts.

4. Pictures go in a storage bucket named `faces`, which the migrations create.

`backend/test.mjs` checks accounts, friends, groups, calls and limits against a local copy started with `supabase start`.

## Build

Android SDK 34 and JDK 17: `gradle assembleFullRelease` or `gradle assembleStoreRelease`. Tests: `gradle testFullReleaseUnitTest`.

Not made or endorsed by Apple or Meta.
