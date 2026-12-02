# WygOTA: Google Play store listing

Copy each block into Play Console > WygOTA > Grow users > Store presence > Main store listing.
Graphics are in `play/wygota/graphics/` (redraw them with `python3 play/wygota/make_graphics.py`).

## App name (30 characters max)
```
WygOTA: Antenna TV
```

## Short description (80 characters max)
```
Free antenna TV with a TV guide. Needs an HDHomeRun or similar network tuner.
```

## Full description (4000 characters max)
```
WygOTA turns your TV antenna into a live TV experience on Android TV, Google TV, Fire TV and tablets.

REQUIRED: To use WygOTA you need an HDHomeRun or comparable network TV tuner, connected to an antenna and installed and working on your home network. WygOTA does not work without one.

Connect a SiliconDust HDHomeRun tuner on your home network, and WygOTA shows every local channel your antenna picks up, with a TV guide, favorites and closed captions. There are no accounts, no subscriptions and no ads.

WHAT YOU GET
• Live TV from your antenna, in full screen, with fast channel changing (CH+ / CH-, or Up and Down)
• A TV guide with the shows on now and coming up, free from your tuner
• Live TV screen with a menu, a live preview and guide rows side by side
• Favorites and your own channel groups
• Hide channels you never watch
• Closed captions: CC1, CC3 (often a second language) and digital CEA-708 captions
• Dolby Digital (AC-3) audio, which many broadcasters use
• Starts on your last channel, if you want it to
• Several tuners at once; each appears under its own name
• Themes
• Back up and restore your settings

EASY SETUP
WygOTA opens straight to adding your tuner. It finds HDHomeRun tuners on your network by itself, or you can type the tuner's address.

WHAT YOU NEED
• An HDHomeRun or comparable network TV tuner, installed and working, connected to an antenna and on the same home network as your TV
• Channels already scanned in the tuner's own app

WygOTA is made for the TV remote (D-pad), and also works with touch on tablets.

WygOTA is an independent app. It is not made by or affiliated with SiliconDust. HDHomeRun is a trademark of SiliconDust USA Inc. WygOTA does not include any channels; it plays the free broadcasts your own antenna receives.
```

## Category and tags
- App or game: **App**
- Category: **Entertainment** (Video Players & Editors also fits)
- Tags: Live TV, TV guide, Video player

## Contact details
- Email: your developer email (required, shown publicly)
- Website: https://wyglaf01.github.io/WygTV-AndroidTV/

## Privacy policy URL
```
https://wyglaf01.github.io/WygTV-AndroidTV/privacy-wygota.html
```

## Graphics
| Play Console field | File | Size |
|---|---|---|
| App icon | `graphics/icon-512.png` | 512 x 512 |
| Feature graphic | `graphics/feature-graphic-1024x500.png` | 1024 x 500 |
| Android TV banner | `graphics/tv-banner-1280x720.png` | 1280 x 720 |
| Android TV screenshots | take on your TV (see the steps file) | 1920 x 1080 or 1280 x 720, at least 1 |
| Phone screenshots | at least 2 are required by Play; a tablet or TV screen shot is fine | 16:9 |

## App content answers (Policy > App content)
- **Ads:** No, the app has no ads.
- **App access:** All functionality is available without special access. In the instructions box write:
  "WygOTA needs an HDHomeRun antenna tuner on the same local network. Without one, the app opens on the tuner setup screen. No account or login is needed."
- **Content rating:** fill the IARC questionnaire as a "Utility, Productivity, Communication or Other" app that streams user-provided content: no violence, no user-to-user chat, no purchases, no location sharing. Answer Yes to "Does the app let users access unrestricted internet or broadcast content?" if asked (live broadcast TV), which is honest and usually gives Teen / PEGI 12.
- **Target audience:** 13 and over (not designed for children).
- **News app:** No.
- **Data safety:** "Does your app collect or share any of the required user data types?" **No.** Data is not collected: everything (tuner addresses, favorites, settings) stays on the device, and the app connects only to the tuner, SiliconDust's own guide service, and optional TV guide links the user adds. Encryption in transit: some tuner traffic is plain HTTP on the home network, so answer **No** to "Is all of the user data collected by your app encrypted in transit?" only if Play insists; with "No data collected" it is not asked.
- **Government app / Financial features / Health:** No.
