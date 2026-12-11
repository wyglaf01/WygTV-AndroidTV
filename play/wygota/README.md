# Publishing WygOTA on Google Play

WygOTA (`com.wygtv.ota`) is a second app in the same Play Console developer account as WygTV.
The Play build is WygOTA with `GOOGLE_PLAY=1`: release (not debuggable), targetSdk 36, Android TV
ready (Leanback launcher, banner, touchscreen not required), and **no in-app updater**: no
"Check for updates", no install permission, no GitHub update check. Google Play updates it.

The GitHub version (`wygota-latest` release, Downloader link) keeps its own updater and is unchanged.
The two are signed differently, so someone switching from the GitHub version to the Play version
uninstalls the GitHub one first (settings can move with Back up / Restore).

## Files
- `listing.md`: every store listing text, category, App content answers and Data safety answers.
- `graphics/`: 512x512 icon, 1024x500 feature graphic, 1280x720 Android TV banner.
- `make_graphics.py`: redraws the graphics.
- Privacy policy: https://wyglaf01.github.io/WygTV-AndroidTV/privacy-wygota.html (`docs/privacy-wygota.html`).
- Workflow: `.github/workflows/wygota-play.yml` ("WygOTA for Google Play").

## Eddie's steps (one time)

1. **Add the 2 upload key secrets** from `wygota-signing/add-these-secrets.md` (project files) at
   https://github.com/wyglaf01/WygTV-AndroidTV/settings/secrets/actions/new :
   `WYGOTA_UPLOAD_KEY_PASSWORD` and `WYGOTA_UPLOAD_KEYSTORE_B64`.
2. **Build the bundle:** Actions > "WygOTA for Google Play" > Run workflow (branch `app`, track `none`
   the first time). Download `wygota-play-<version>` from the run; it holds the `.aab`.
3. **Create the app in Play Console:** Home > Create app. Name "WygOTA: Antenna TV", App, Free,
   accept the declarations. (Same developer account as WygTV, no new fee.)
4. **Set up the app** (Dashboard > "Set up your app"): paste the answers from `listing.md` for
   privacy policy, app access, ads, content rating, target audience, data safety, news, government apps.
5. **Store listing:** paste name, short and full description; upload icon, feature graphic, the TV
   banner, at least 2 phone screenshots and at least 1 Android TV screenshot (see below).
6. **Android TV:** Test and release > Advanced settings > Form factors > + Add form factor >
   Android TV, opt in, and accept. Android TV apps get a separate Google review for TV quality.
7. **Play App Signing:** the first time you upload, choose "Use Google-generated key" (recommended).
   The key in `wygota-signing/` is then only the upload key.
8. **First release:** Test and release > Testing > Internal testing > Create release > upload the
   `.aab` > Save > Review > Roll out. Add your Google account as a tester and install it on your TV.
9. **Personal account?** Personal developer accounts made after Nov 2023 must run a **closed test
   with 12+ testers for 14 days** before production unlocks. If WygOTA's Dashboard shows
   "Run a closed test", do that (Testing > Closed testing), with the same testers as WygTV if you like.
10. **Production:** Test and release > Production > Create release (or promote the tested release) > Send for review.

### Screenshots
Play needs 16:9 screenshots (1920x1080 is best). Easiest on a Google TV / Android TV: install the
internal test build, open WygOTA's TV guide and Live TV screens, and take a screenshot (on many TVs:
hold Power then pick Screenshot, or use the "Button Mapper" app), then share it to your phone or
Google Photos. A tablet screenshot in landscape works for the phone slot.

## Optional: upload from GitHub straight to Play
After the first manual upload (Play requires the first one by hand):
1. Google Cloud Console: create a service account, make a JSON key.
2. Play Console > Users and permissions > Invite new users > the service account's email, give it
   "Release apps to testing tracks" (and "Release to production" if wanted) for WygOTA.
3. Add the JSON file's whole content as the GitHub secret `WYGOTA_PLAY_SERVICE_ACCOUNT_JSON`.
4. Run "WygOTA for Google Play" with track `internal` (or another). It uploads the bundle as a draft
   release; open Play Console and press Review and roll out.

## Updating WygOTA on Play later
Merge to `app` as usual (that refreshes `wygota-latest`), then run "WygOTA for Google Play". It rebuilds
that exact commit with the same version number, so the Play version code always goes up.
