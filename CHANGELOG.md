# Changelog

What changed in each version of Blacklevel Home (the TV launcher) and Blacklevel Remote (the Mac menu bar app). The full notes for each release, with downloads and how to update, are on [GitHub Releases](https://github.com/itsonlyjames/blacklevel/releases) and in `release/<version>/NOTES.md`.

## Unreleased

### Blacklevel Home (TV)

- **Added:** while music plays, the idle screen shows what's playing instead of the word clock: Liner notes, Wash or Spin, or a shuffle of them each time, every song, hour or day. Set it up in **Customise → Music**.
- **Added:** press ▲ from the apps to focus Now playing, and OK to show it full screen.

## 1.4.6

### Blacklevel Remote (Mac)

- **Added:** while the menu is open, the arrow keys move on the TV and Return selects, like the pad. Keys still go to a text field while you're typing in one.

## 1.4.5

### Blacklevel Home (TV)

- **Fixed:** the app name no longer flashes as Home loads. In the icon views, the focused app's name faded in again each time an HDMI input connected or a device name arrived.

## 1.4.4

### Blacklevel Home (TV)

- **Fixed:** the APK is attested again. 1.4.3's new banner was re-encoded differently on the Mac than in CI, so CI's rebuild didn't match and 1.4.3's APK went unattested. PNGs now ship exactly as committed.

## 1.4.3

### Both apps

- **Changed:** a new icon, Level: a line of light with the dark below it, drawn from the same palette as the home screen.

### Blacklevel Remote (Mac)

- **Added:** an app icon, in Finder, Launchpad and System Settings.
- **Changed:** the menu bar icon is a TV with the level line across its screen instead of the system TV symbol. It still shows whether the TV is on: when it is, the screen above the line lights up.

### Blacklevel Home (TV)

- **Changed:** the banner in the TV's app list and settings shows the new icon instead of a plain dark tile.

## 1.4.2

### Both apps

- **Added:** release tags and `SHA256SUMS.txt` are signed with the key in `docs/allowed_signers`, and the APK is rebuilt from the tag in CI and attested when it matches.

### Blacklevel Remote (Mac)

- **Changed:** screenshot progress and errors show next to the camera button instead of at the top of the menu.

## 1.4.1

### Both apps

- **Changed:** the updaters refuse a release without `SHA256SUMS.txt` or a checksum line for the download, and only download from `https://github.com`.
- **Added:** each release's files get a GitHub provenance attestation when it's published (`gh attestation verify <file> --repo itsonlyjames/blacklevel`).

### Blacklevel Home (TV)

- **Added:** Google's screensaver (ambient mode) no longer starts over the home screen, so the word clock or the dim stays up. **Customise → Idle → Google screensaver → As set on the TV** brings it back. Other apps keep it either way. (Listed for 1.4.0, but not in its build.)
- **Changed:** plain HTTP is allowed only to the TV's own API at `127.0.0.1`; an error reply from GitHub now stops an update with its status.
- **Fixed:** the word clock rounded ahead in the last minutes of each five.

### Blacklevel Remote (Mac)

- **Changed:** a screenshot address from the TV is only fetched if it's on the TV; dropped an App Transport Security key macOS already ignored.

## 1.4.0

### Blacklevel Home (TV)

- **Added:** a word clock for when the home screen's left alone. The time to the nearest five minutes in warm lit words on a fixed grid of letters ("IT IS TWENTY FIVE TO SEVEN"), the unlit letters barely there; words fade across slowly when the time changes. Any button brings the home screen back as you left it, and that press does nothing else. Set it up in **Customise → Idle**: dim or word clock, after 1, 5 or 15 minutes, minute dots, brightness, and **Show now**.
- **Added:** Tiles, a third way to show the app row (**Customise → Apps → Show as**): each app's icon as a rounded square with its name in small capitals beneath, the focused one lifted.
- **Added:** Atmosphere. The room behind the home screen takes on a soft light from the app you're on, and the focus line takes the app's colour. Set the **Light** and its **Strength** in **Customise → Atmosphere**.
- **Changed:** Home and Customise, and the names in the icons' headline, now take turns instead of crossfading, so their words never sit over each other. The focused app name steps forward a touch.
- **Changed:** the idle delay moved from **Customise → Screen → Dim when idle** to **Customise → Idle → After**. Your choice carries over.
- **Fixed:** pressing Home while already on the home screen replayed the whole entrance. Now it just goes back to the first app, closing Customise if it's open.
- **Fixed:** going Home from an HDMI input could flash the input ("SHIELD HDMI 2") as now playing for a moment. The TV's own input player is left out of now playing, since it only plays while it's on screen.

## 1.3.0

Now playing across from the clock, apps as icons, Customise in sections, calmer motion. The Mac remote highlights the input on screen.

## 1.2.1

The inputs row updates as HDMI devices come and go; the Mac remote's text boxes let go when you're done typing.

## 1.2.0 and earlier

See [GitHub Releases](https://github.com/itsonlyjames/blacklevel/releases).
