# MotionFrame

**A motion-activated photo frame for old Android tablets, powered by your self-hosted [Immich](https://immich.app) library.**
The front camera notices when someone walks into the room and wakes the screen; when the room has been empty for a
while, the screen goes to sleep. No Google services, no cloud, no Gradle.

*Suomeksi: [docs/README.fi.md](docs/README.fi.md)*

Built and tested on a Samsung Galaxy Tab S 10.5 (SM-T805, Android 6.0.1). It should run on other Android 6+ devices
with a camera.

## Features

**Photos**
- Photos from an Immich share link (`/share/...` or `/s/...`), no API key needed
- Works with the old `assets` list, the album API and the newer timeline API
- Local cache: photos keep showing when the server is down
- New photos in the share appear automatically, removed ones disappear

**Slideshow**
- Cross-fade and **Ken Burns** motion
- **Portrait pairs:** two portrait photos side by side on a landscape screen
- **On this day:** photos taken on this day in earlier years are favored and get a badge
- **Favor new photos:** photos just added to the share are shown more often
- Photo details: date, place and people (from Immich metadata)
- Clock, date, **weather** (Open-Meteo) and **calendar** (iCal) on a glass panel

**Themes**
- A short animation over the photos on the hour (or every 30 min, or on wake), drawn in code: no GIFs or videos
- Holidays by country: New Year with a midnight countdown, Christmas with snow that settles and Santa's sleigh,
  Valentine's Day, Easter, Halloween, national days with the country's waving flag, and local traditions such as
  Midsummer, May Day, Thanksgiving, Bonfire Night, St Patrick's Day, carnival, Día de Muertos and Lunar New Year
- Religious festivals: Diwali, Holi, Hanukkah (tonight's number of candles) and Eid al-Fitr
- Birthdays (with age) and your own days
- Seasons (northern or southern hemisphere from the location) and a light snowfall while it really snows outside

**Motion and screen**
- Motion detection with the front camera, also while the screen is off (brightness-normalized frame difference,
  so light changes alone do not trigger it)
- Standby after a configurable time; every motion restarts the timer
- **Automatic brightness** from the light sensor
- **Night schedule:** at night motion does not wake the screen

**Control**
- **Kiosk mode** (device owner): no lock screen, no status bar, the app is the home screen and starts at boot
- iPadOS-style **settings** (hold a finger on the photo), in English and Finnish
- **Home Assistant:** webhook events and an HTTP control API
- **Web remote** on the local network
- **Updates over the network** from an [apkdock](https://github.com/jaku00/apkdock) server

## Requirements

| | |
|---|---|
| Tablet | Android 6.0+ with a camera. The device should stay on a charger, because the camera is always on. |
| Immich | A share link to an album, without a password. Android 6 does not trust newer Let's Encrypt roots; MotionFrame bundles its own root certificates, but a local `http://` address is the most reliable. |
| Computer | Windows with [SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) (adb) for the first installation |

## Quick start

1. **USB debugging on the tablet:** Settings → About device → tap *Build number* 7 times → Developer options → *USB debugging*.
2. **Folder:** copy `scripts/windows` to a folder of your choice and unpack Platform-Tools into its `platform-tools` subfolder.
   Put `MotionFrame.apk` (from [Releases](../../releases)) in the same folder.
3. **Factory reset** (recommended): device owner mode requires a device without accounts. During setup connect to
   Wi-Fi, but skip the Google and Samsung accounts and the screen lock.
4. Run in order:

| Script | What it does |
|---|---|
| `01_diagnostics.bat` | Device info, accounts and package list into `logs\` (changes nothing) |
| `02_debloat.bat` | Removes the packages in `debloat-sm-t805.txt`, tunes animations, reboots |
| `03_install.bat` | Installs the APK, grants permissions and makes the app device owner |
| `04_update.bat` | Updates over USB |
| `05_screenshot.bat` | Screenshot and log |
| `06_test.bat` | Update + screenshots of the settings |

> `02_debloat.bat` removes apps for the user only (`pm uninstall -k --user 0`); the system partition is not touched,
> and a factory reset brings everything back. The list is made for the SM-T805: review it before using it elsewhere.

After the first installation, open the settings (hold a finger on the screen) and enter the Immich share link.

## Settings

| Section | Settings |
|---|---|
| Slideshow | Photo duration, shuffle, Ken Burns, portrait pairs |
| Photos & Immich | Share link, refresh interval, on this day, favor new photos |
| On screen | Clock, photo details, weather and location, iCal calendar |
| Motion detection | Sensitivity (with a live motion meter), camera, standby delay |
| Display & night | Automatic brightness, night schedule |
| Home automation | Home Assistant webhook, web remote and port |
| Updates | apkdock address, device name, check interval, installed and available version, install |
| System | Language (device / English / Suomi), device management, IP address, Wi-Fi, Android settings |

### Personal defaults at build time

A locally built APK can carry your own defaults in `app/assets/local.properties` (**not in git**); they are stored
as settings on the first start, so later CI-built updates keep them:

```properties
shareUrl=http://192.168.1.10:2283/share/SHARE-KEY
placeName=Helsinki
lat=60.1699
lon=24.9384
```

Template: [`app/assets/local.properties.example`](app/assets/local.properties.example).

## Updates over the network

1. **GitHub Actions** builds a signed APK on demand (*Actions → Release APK → Run workflow*, version e.g. `2.2.1`)
   and publishes it as a release.
2. **[apkdock](https://github.com/jaku00/apkdock)** (a small Docker container, e.g. on a Synology NAS) follows the
   releases of this repository.
3. **The tablet** checks apkdock at a configurable interval (default 6 h). *Settings → Updates* shows the available
   version and its changes; **Install update** installs it with kiosk privileges, without confirmation dialogs.

Actions needs two repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | The signing key, base64. PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("motionframe.keystore")) \| Set-Clipboard` |
| `KEYSTORE_PASSWORD` | The key password |

The version `X.Y.Z` becomes the internal version code `X·10000 + Y·100 + Z`; an update must be higher than the
installed version.

## Home Assistant

MotionFrame sends events to a webhook and accepts commands over HTTP (default port `8080`).

**Events** (JSON POST to the webhook): `motion` (at most every 30 s), `screen_on`, `screen_off`

```json
{"event": "motion", "device": "Living room", "images": 128}
```

**Control API** (commands as `POST`; with an access key set, send `Authorization: Bearer KEY`):

| Path | Action |
|---|---|
| `/api/status` | Status as JSON (screen, last motion, motion score, photo count) |
| `/api/wake` | Wake the screen |
| `/api/sleep` | Standby |
| `/api/next` | Next photo |
| `/api/sync` | Refresh photos from Immich |
| `/api/theme` | Play today's theme; `?id=<theme>` plays a preview (e.g. `newyear`, `christmas`, `birthday`) |

Example: use the tablet as a motion sensor and wake it with the doorbell.

```yaml
# configuration.yaml
rest_command:
  motionframe_wake:
    url: http://TABLET-IP:8080/api/wake
    method: post
    # only if an access key is set in the tablet settings:
    # headers:
    #   Authorization: !secret motionframe_bearer   # "Bearer KEY" in secrets.yaml

automation:
  - alias: MotionFrame - motion in the living room
    trigger:
      - platform: webhook
        webhook_id: motionframe
        allowed_methods: [POST]
        local_only: true
    condition: "{{ trigger.json.event == 'motion' }}"
    action:
      - service: input_datetime.set_datetime
        target: { entity_id: input_datetime.living_room_last_motion }
        data: { timestamp: "{{ now().timestamp() }}" }

  - alias: MotionFrame - wake on doorbell
    trigger:
      - platform: state
        entity_id: binary_sensor.doorbell
        to: "on"
    action:
      - service: rest_command.motionframe_wake
```

Webhook address for the tablet settings: `http://HOMEASSISTANT:8123/api/webhook/motionframe`

## Themes

*Settings → Themes.* The country (automatic from the device region) decides which local holidays and national day
are shown; *Holidays of all cultures* shows the others too. When the screen is asleep at the full hour, the
animation plays when someone comes in during the same hour. Nothing plays during the night schedule, except the
New Year countdown: the tablet wakes itself at 23:59 on 31 December.

**Own days** go into one field, separated by semicolons:

```
12.3 Anna; 24.12.1990 Matti; 20.8 !Our wedding day
```

`12.3 Anna` is a birthday, a year adds the age ("Matti turns 36 today!"), and `!` shows fireworks with your own
text. ISO dates (`1990-12-24`) work too.

Dates: Easter, carnival, Midsummer and Thanksgiving are calculated; Hanukkah uses the arithmetic Hebrew calendar;
Eid al-Fitr uses the tabular Islamic calendar and is shown for a few days because the moon sighting can differ by
a day. Lunar New Year (to 2040), Diwali (to 2038) and Holi (to 2035) come from tables in `Holidays.java`.

**Adding a theme:** add a date rule in `Holidays.all()`, an effect class in `ThemeView` (a subclass of `Fx` with
`step()` and `paint()`), and the name and greeting strings (`th_<id>`, `g_<id>`) in both `strings.xml` files.

## Web remote

With *Web remote* on, `http://TABLET-IP:8080/` shows a settings page (in the browser's language) where every setting
can be changed and the screen woken or put to sleep. Set an *access key* if other people use the same network: the
page then asks for it once and remembers it in a cookie.

## Security

Updates are installed only when the APK is this app, signed with the same key and newer. The local HTTP server
accepts commands only as POST from its own page or a non-browser client, refuses foreign host names (DNS
rebinding), protects the settings form with a token and can require an access key. Details: [SECURITY.md](SECURITY.md).
The last crash is shown in Settings → System, so problems can be reported without a USB cable.

## Building

No Gradle and no AndroidX: the app uses the Android framework only, so a build needs just

- JDK 17 or newer
- Android build-tools **30.0.3** (Linux): `build-tools_r30.0.3-linux.zip`
- Android platform **23**: `platform-23_r03.zip` (`android.jar`)

```bash
cd app
./build.sh /path/to/build-tools/android-11 /path/to/platforms/android-6.0/android.jar
# -> app/build/MotionFrame.apk
```

`build.sh` compiles resources (aapt2) and Java (`--release 8`), strips `MethodParameters` attributes (the old d8 does
not understand the JDK 21 format, see `strip_mp.py`), dexes (d8) and signs (apksigner).

> **Keep the signing key** (`app/motionframe.keystore`, created on the first build, not in git). Updates must be
> signed with the same key; otherwise the app has to be uninstalled and device owner mode only comes back with a
> factory reset.

The Java package and application id stay `fi.zukovits.kuvakehys` (the project's original Finnish name): changing the
application id would make Android treat it as a different app.

## Code layout

```
app/src/fi/zukovits/kuvakehys/
  SlideshowActivity   slideshow, Ken Burns, portrait pairs, glass panels, light sensor
  MotionService       foreground service: camera, motion detection, wake/standby, night schedule, HA webhook
  ImmichSync          share link photos and metadata into the cache
  Playlist            weighted order (on this day, new photos)
  Meta                photo metadata (<id>.json)
  Info                weather (Open-Meteo) and calendar (iCal)
  Updater             updates from apkdock (PackageInstaller)
  CrashLog            remembers the last crash (Settings - System, /api/status)
  Holidays            which theme belongs to which day (calendar maths, national days, own days)
  ThemeView           theme animations (particles, flags, fireworks, snow)
  WebServer           HTTP API and web remote
  SettingsActivity    iPadOS-style settings
  IosViews            switch, slider, motion meter and icons
  Prefs               settings schema (shared by the device and the web page)
  L                   language selection
  Net                 HTTP and the bundled Mozilla root certificates for Android 6
app/res/values/strings.xml       English texts
app/res/values-fi/strings.xml    Finnish texts
```

### Motion detection in short

A camera preview frame (the smallest supported size) is read about three times per second. The Y channel is reduced
to a 32×24 grid and normalized against the mean brightness, so auto exposure or the screen's own light do not
trigger it. Motion is reported when enough cells change in two consecutive measurements. The 2.5 seconds after a photo
change or wake-up are ignored.

## Translations

Add `app/res/values-<language>/strings.xml` with the texts of `app/res/values/strings.xml` translated, and add the
language to the `language` choice in `Prefs.java`. Pull requests are welcome.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| *No photos yet* | Read the Immich line on the screen. `Network is unreachable` = no Wi-Fi. `0 photos` = the share is empty or the link is wrong. |
| The screen does not turn off | Device management is not active: check *System*. Without it the screen only turns off by the system timeout. |
| The screen wakes by itself | Lower the sensitivity and watch the *Motion now* meter in an empty room. |
| Device owner fails | The device has accounts. Remove them or factory reset before `03_install.bat`. |
| No weather | Set the latitude and longitude, or check the log: `05_screenshot.bat` → `logs\05_log.txt`. |

## Credits and inspiration

- [Immich](https://immich.app), the self-hosted photo library
- [ImmichFrame](https://github.com/immichFrame/ImmichFrame) and [Immich Kiosk](https://github.com/damongolding/immich-kiosk): ideas for portrait pairs, Ken Burns, night mode and weather
- [Open-Meteo](https://open-meteo.com), open weather data
- Root certificates: Mozilla's CA list via [certifi](https://github.com/certifi/python-certifi) (MPL 2.0)

MotionFrame is not affiliated with Immich.

## License

[MIT](LICENSE) © 2026 Janek Zukovits.
Exception: `app/assets/cacert.pem` (Mozilla's root certificate list) is licensed under [MPL 2.0](https://mozilla.org/MPL/2.0/).
