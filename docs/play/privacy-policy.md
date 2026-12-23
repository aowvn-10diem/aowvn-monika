# Privacy Policy — Aow Monika

> Published at https://monika.aow.vn/chinh-sach-rieng-tu.html#en (branch `trang-web`). Change both together.

AowVN Monika is a free Android app by the aow.vn community. This page explains what data the app uses, why, how long it is kept and how to ask for deletion.

Effective date: 23 December 2026.

## The two versions of the app

| Feature | Google Play version | Version downloaded from this site or GitHub |
|---|---|---|
| AowVN account sign-in with Google | Not available | Optional |
| Error reports | Sent only when you tap send | Sent automatically on errors (can be turned off in Settings) or when you tap send |
| aow.vn articles, in-app browser | Not available | Available |
| Downloading games, files and engine packs; installing APKs | No game downloads, no APK installs. Game cores are delivered by Google Play | Available, when you choose to |

## Data that stays on your device

Your game library, the game files you choose, save files and backups, settings and reading history. We do not upload your game files or save files to AowVN servers.

If Android backup is enabled, some settings and small app data may be backed up by Android to your Google account or moved to a new device. AowVN and RetroAchievements sign-in files are excluded.

## Data that is sent

### Error reports

When the app or a game fails (crash, black screen, freeze, out of memory), the report sent to the AowVN server contains:

- app version, time, error type and the signature of the installed build (to tell official builds apart);
- device maker, model, Android version, processor type and graphics hardware;
- device state at the time: memory, free space, network type, volume and audio output, installed engine packs;
- the app's technical log and the actions taken just before the error;
- the name of the running game (usually taken from the file name), if the error happened during play.

Before sending, the app tries to mask private paths, sign-in tokens, secret keys and email addresses. Reports do not include your name or account.

When you report a game problem yourself, the report also contains the description you type and a game screenshot if you attach one. Please do not put personal information in the description.

The version from outside Google Play sends error reports automatically by default. You can turn this off in Settings. The Google Play version never sends them automatically.

### AowVN account (only outside Google Play)

If you sign in with Google through aow.vn, the app stores your user ID, name, email, profile picture and sign-in token on your device. Google Firebase stores your points, check-in streak, name, email and the translation reviews you write. **Reviews are public**: others can see your name, picture, text and time. If your Google account has no name, the part of your email before @ is shown as your name. You can edit your review inside the app; to delete it, email us as described under "Requesting deletion". The sign-out button removes the sign-in data from your device.

### On-screen text translation (optional)

Text recognition uses Google ML Kit and runs on your device: images and text are not sent to Google for recognition. ML Kit may send Google technical information such as device type, app version, per-installation identifiers and performance metrics for diagnostics and usage analytics ([Google's disclosure](https://developers.google.com/ml-kit/android-data-disclosure)).

To translate, the recognized text is sent directly to the service you choose (Google Cloud Translation or an AI service you configure) using your own API key. If you turn on AI image reading, the game screen image is sent to that service. API keys are encrypted on your device.

### RetroAchievements (optional)

When you sign in, the app sends your username and Web API key directly to retroachievements.org. When you enable achievements in a game, your password is sent once to obtain a sign-in token and is not stored. While you play, the app sends your username, token, game hash and unlocked achievements. None of this passes through AowVN servers.

### Connections to other services

- Box art comes from the libretro-thumbnails repository on GitHub, with thumbnails.libretro.com as a backup. The list of game names for each system comes from the libretro-database repository on GitHub, with jsDelivr and thumbnails.libretro.com as backups. Cheat codes come from the libretro-database repository on GitHub or jsDelivr. The game name is part of the address used to download box art and cheat files.
- The donation screen in the version from outside Google Play connects to vietqr.io to create a QR code for the chosen amount and to list banking apps; no user ID is sent.
- The version from outside Google Play also downloads configuration, articles, updates, engine packs and files you choose from AowVN servers, aow.vn, GitHub, libretro's server, Pixeldrain and file hosting sites or ad-blocking lists.
- Some games (for example Java games) may connect to the internet on their own.
- Links to Facebook, Discord and other sites follow the policies of those services.

As with any internet connection, servers receive your IP address. The error report server runs on Cloudflare. Data sent to it is encrypted in transit (HTTPS).

## What the app does not do

- No ads, and we do not sell your data.
- We do not add tracking tools to profile you. The Google components mentioned above (ML Kit, Google Play) work under Google's policies.
- No access to contacts or camera.
- The Google Play version does not request microphone, location, Bluetooth or all-files access.

## Permissions

| Permission | Purpose |
|---|---|
| Both versions: internet, network state, notifications, vibration, wake lock, foreground work, resuming work after restart | Network access, progress notices, touch feedback, finishing work in progress |
| Outside Play only: read and write files, all-files access | Reading the games you choose, writing saves |
| Outside Play only: install apps, list installed apps, create shortcuts | Installing APKs you choose, opening external emulators, pinning game shortcuts |
| Outside Play only: background data transfer | Downloading and extracting games while you do something else |
| Outside Play only: microphone, location, Bluetooth | For some old Java games. Android asks when a game needs them and you can refuse. The app does not send audio or location to AowVN servers |

## How long data is kept

- **On your device:** removed when you uninstall the app or clear its data. Files you put in shared storage remain.
- **Error reports on the server:** deleted 30 days after the same error was last reported. Exception: a small number of older reports, or reports held in a backup store during a server fault, are kept for up to 60 days.
- **Public technical summaries:** to track fixes, we may post an anonymous summary on GitHub (error type, version, time, failing component). It contains no game name, device model or images; it may include graphics hardware, free storage space and the technical code location of the error. Some summaries are kept longer than 30 days.
- **AowVN account data:** kept until you ask us to delete it.

## Requesting deletion

Email [Aowvn@proton.me](mailto:Aowvn@proton.me). We delete the data within 24 hours of receiving your request.

- **Error reports:** because reports are anonymous, include your device model, the approximate date and time of the error and the game name.
- **AowVN account:** write from the email address you use to sign in and say what to delete.

Data already sent to other services (RetroAchievements, translation services, Google) is managed by those services. Sign out of RetroAchievements in the Achievements section to remove its sign-in data from your device.

## Children

AowVN Monika is not directed to children under 13.

## Changes and contact

When features change, we update this page and its effective date.

Contact: [Aowvn@proton.me](mailto:Aowvn@proton.me). Source code: [github.com/aowvn-10diem/aowvn-monika](https://github.com/aowvn-10diem/aowvn-monika).
