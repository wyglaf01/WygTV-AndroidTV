# WygTV on Google Play

Everything for the Google Play (Android TV) version of WygTV. The app ID on Play is `com.wygtv.tv`.

## The Play build

`GOOGLE_PLAY=1 gradle :app:bundleRelease` builds the upload bundle (`.aab`). It is the normal WygTV with:

- **No in-app updater.** Play forbids apps that update themselves, so the "install unknown apps"
  permission, the updater's receivers and APK provider are taken out (`app/src/play/AndroidManifest.xml`)
  and Settings has no "Check for updates" (`Brand.STORE`). Play installs updates.
- **Target API 36**, which Play requires for new apps and updates. The GitHub (sideloaded) builds stay
  at API 28 for now. The Play manifest keeps the app behaving the same on the newer target: Back keeps
  working the old way, Back up still writes to Download/WygTV, Settings > External player can still
  list video apps, and subtitle files don't ask for a file permission Android 13+ never grants.
- **Signed with the permanent WygTV key**, which Play uses as the *upload key*.

The **Google Play** workflow (`.github/workflows/google-play.yml`, Actions > Google Play > Run workflow)
rebuilds the current WygTV Beta's commit as `wygtv-play-<version>` (an `.aab` for Play and an `.apk` to
try on a TV first). It checks the Android TV rules on every build: Leanback launcher, TV banner, no
touchscreen required, not debuggable, no install permission, target API 36, 16 KB native-library
alignment. Turn on **upload** to send the bundle to a Play track once the `PLAY_SERVICE_ACCOUNT_JSON`
secret exists (see below).

## Store listing (`listing/en-US/`)

| Play Console field | File |
|---|---|
| App name (30 max) | `title.txt` |
| Short description (80 max) | `short_description.txt` |
| Full description (4000 max) | `full_description.txt` |
| App icon 512×512 | `graphics/icon-512.png` |
| Feature graphic 1024×500 | `graphics/feature-graphic-1024x500.jpg` |
| Android TV banner 1280×720 | `graphics/tv-banner-1280x720.jpg` |
| Android TV screenshots 1920×1080 | `graphics/tv-screenshots/*.jpg` |

The screenshots show only the demo playlist (public test streams and Creative Commons films) and
made-up playlist names. **Never put real channel names, network logos or movie/series posters in Play
screenshots**: that is the most common reason IPTV players are rejected.

Other Play Console answers:

- **Category:** Video Players & Editors. **Tags:** Video player, TV.
- **Privacy policy:** https://wyglaf01.github.io/WygTV-AndroidTV/privacy.html
- **App access:** "All functionality needs a playlist the user adds. To test, choose Add an M3U
  playlist link and enter https://wyglaf01.github.io/WygTV-AndroidTV/demo.m3u (public test streams
  and Creative Commons films). No login needed."
- **Ads:** No ads.
- **Content rating (IARC questionnaire):** category "All other app types". Answer No to violence,
  sexuality, bad language, drugs, gambling and user interaction or sharing. If asked whether users can
  reach unfiltered internet content, answer Yes (people add their own streams).
- **Target audience:** 18 and over (keeps the app out of the Families policy). Not designed for children.
- **News app:** No. **Government app:** No. **Financial features:** none. **Health:** none.
- **Data safety:** "Does your app collect or share any of the required user data types?" **No.**
  Everything (playlists, logins, favorites, history) stays on the device and the developer has no
  server; looking up titles with movie databases sends no personal data. "Is all user data encrypted in
  transit?" **No** (many playlists use plain http). Users delete their data by deleting a playlist or
  uninstalling.
- **Devices:** Android TV (opt in under Advanced settings > Form factors), plus phones/tablets if wanted.

## Play policy risks for an IPTV player

1. **Intellectual property / piracy.** Google removes IPTV apps that look like they offer pirated TV.
   WygTV is safer because it ships no channels or playlists, recommends no providers, and says so
   in the listing. Keep it that way: no built-in playlists (the Free TV idea stays out of the Play
   build), no provider names or "free channels" wording, no copyrighted logos or posters in
   screenshots, and nothing in the app or website that links to sellers of IPTV subscriptions.
2. **App access.** Reviewers can't test an empty player and reject it as "broken". Always give them
   the demo playlist link above.
3. **Android TV quality review.** TV apps get an extra review: everything must work with the D-pad,
   the banner must show in the launcher, and the app must not crash or need a touchscreen. Rejections
   here are by email with the reason; fix and upload again.
4. **Device and network abuse.** The Play build must never download or install APKs. It doesn't (the
   updater is removed and the workflow fails the build if the install permission comes back).
5. **Payments.** Don't add a "Buy me a coffee" or other donation/payment link inside the Play app.
   The website can keep it.
6. **Trademarks.** HDHomeRun, Tablo and Xtream Codes are named only to say what WygTV works with.
   Don't use their logos.

## What only Eddie can do

1. **Create a Google Play developer account** at https://play.google.com/console/signup with your
   Google account: personal account, $25 one-time fee, identity verification (ID + phone), which can
   take a few days. New personal accounts must run a **closed test with at least 12 testers for 14
   days** before Play lets the app go to production.
2. **Create the app** in Play Console: name "WygTV Player", app, free, then fill in the store
   listing and the questions above.
3. **Upload the first bundle by hand.** Run Actions > Google Play > Run workflow, download
   `wygtv-play-<version>.aab` from the run, and upload it to Testing > Internal testing. When Play asks
   about **Play App Signing**, keep the default (Google generates and holds the app signing key; your
   WygTV key becomes the upload key). Note: phones/TVs that have the GitHub version must uninstall it
   once before installing from Play, because the two are signed differently.
4. **Optional, for one-tap uploads from GitHub:** in Google Cloud Console
   (https://console.cloud.google.com) create a project, enable the **Google Play Android Developer
   API**, create a **service account**, and add a **JSON key** for it. In Play Console > Users and
   permissions, invite the service account's email and give it access to WygTV (Release apps to
   testing tracks; Manage production releases if you want production uploads). Then add the whole JSON
   file as the repo secret **PLAY_SERVICE_ACCOUNT_JSON** (GitHub repo > Settings > Secrets and
   variables > Actions). After that, run the Google Play workflow with **upload** on.
