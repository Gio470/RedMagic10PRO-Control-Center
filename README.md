# Redmagic Control Center

Root hardware and system control for the **RedMagic 10 Pro (NX789J)** on stock **RedMagicOS**.

Controls the fan, LEDs, shoulder triggers, Magic Key and haptics as root, and tweaks system apps
through an Xposed module. For Evolution X, use
[Redmagic Tools](https://github.com/Gio470/Redmagic10Pro-tools-Evolution-X-).

## Before you start

The app writes to hardware nodes as root and is tested on one phone, the RedMagic 10 Pro. Uninstalling does not undo system changes such as disabled packages or display density. Turn those off in the app first.

Don't run it together with Redmagic Tools. Both control the fan and the lights.

## Features

### Home

- **Phone**: a 3D model of the phone, its fan turning and its lights lit as they are, beside live
  temperature and fan dials.
- **System status**: checks for a RedMagic 10 Pro, root access and the Xposed module.
- **Processor**: load, a graph of recent readings, and each CPU cluster's clock.
- **Memory**: RAM and swap.

### Hardware

- **Fan**: speed 0–5, Quiet / Balanced / Turbo curves and automatic fan control.
- **Magic Key**: slider actions such as camera, Game Space, sound mode, flashlight, voice recorder or an app.
- **Triggers**: shoulder triggers as media and volume keys, with an optional tap-to-unlock.
- **Game trigger mapping**: per-game L/R touch targets for portrait and landscape, with single touch, long press and rapid fire. Uses RedMagicOS's own trigger service.
- **Haptics**: trigger feedback strength.
- **Fan LED / Logo LED / Trigger LED**: colours, animations and brightness, previewed live
  (the preview doesn't show brightness).
- **Game Mode**: fan and LED settings applied while a chosen game is open.
- **Call lighting**: LEDs for incoming and connected calls; can pause the fan.
- **Charging mode**: fan and LED behaviour while plugged in.

### Software

- **System theme**: recolours the whole phone's Material You palette.
- **Display density**: change screen density; reverts unless you confirm.
- **Optimization**: Cache Cleaner and GMS Optimizer.
- **Block system updates**: keeps ZTE's updater from removing root.

### Xposed module

- **Floating windows**: fixes and a limit for small windows.
- **Icon pack**: one icon pack everywhere, with a root-only switch for the launcher's mono icons.
- **GameAssist**: tweaks for RedMagic's game space.
- **Volume Step Control**: volume steps per button press.
- **Launcher recents**: hides a launcher's home card in recents.

To turn it on:

1. Install the app.
2. Enable **RedMagic Control** in LSPosed, with the default scope.
3. Reboot. The hooks install at boot and can't be added later.

The System status card shows whether the module loaded this boot.

### Settings

Theme, dynamic or custom colour, pure black, motion, edge blur, docked or floating navigation bar,
the liquid-glass bar with Dynamic tint and its playground, card blur, connected cards, coloured
cards, background animations, interface sounds in eight styles, touch vibration, °C/°F,
diagnostics, refresh intervals, the setup guide and an About page with credits.

## Screenshots

From 1.0.0. The look has changed since.

<p align="center">
  <img src="Screenshot_20261009_180302.jpg" width="19%" alt="Home" />
  <img src="Screenshot_20261009_180315.jpg" width="19%" alt="Hardware" />
  <img src="Screenshot_20261009_180326.jpg" width="19%" alt="Software" />
  <img src="Screenshot_20261009_181304.jpg" width="19%" alt="Settings" />
  <img src="Screenshot_20261009_181812.jpg" width="19%" alt="Xposed" />
</p>

## Credits

- **[austineyoung2000/Redmagic-Control-Center](https://github.com/austineyoung2000/Redmagic-Control-Center)**: the original project this grew from.
- **[austineyoung2000/Redmagic-11-Toolbox](https://github.com/austineyoung2000/Redmagic-11-Toolbox)**: game trigger mapping, profile storage, vendor behaviour and the LED dimming method.
- **[Gio470/FixRedMagicWindow](https://github.com/Gio470/FixRedMagicWindow)**: the floating window hooks.
- **[RichardLuo0/global-icon-pack-android](https://github.com/RichardLuo0/global-icon-pack-android)**: the global icon pack.
- **[Mahmud0808/ColorBlendr](https://github.com/Mahmud0808/ColorBlendr)**: system theme recolouring.
- **[RohitKushvaha01/TaskManager](https://github.com/RohitKushvaha01/TaskManager)**: processor and memory readings.
- **[sameerasw/essentials](https://github.com/sameerasw/essentials)**: edge blur and the floating back bar.
- **[Rouyashiki/YukiSU](https://github.com/Rouyashiki/YukiSU)**: motion intensity presets.
- **[khanhnguyen9872/NubiaToolkit](https://github.com/khanhnguyen9872/NubiaToolkit)**: hardware node reference.
- **[MorpheApp/morphe-manager](https://github.com/MorpheApp/morphe-manager) · [alesimula/Murine-launcher](https://github.com/alesimula/Murine-launcher) · [Gio470/NPatch](https://github.com/Gio470/NPatch)**: UI patterns, background animations, the card drawer and the glass bottom bar.
- **[ReSukiSU/ReSukiSU](https://github.com/ReSukiSU/ReSukiSU)**: the key point slider and card style (GPL-3.0).
- **[Mahmud0808/Iconify](https://github.com/Mahmud0808/Iconify)**: the model for Settings and the setup guide.
- **[Colorata/WallMan](https://gitlab.com/colorata/wallman)**: the idea for the tilting icon.
- **[Font Awesome Free](https://github.com/FortAwesome/Font-Awesome)**: icons (CC BY 4.0, font SIL OFL 1.1; licence ships in the APK).
- **[REDMAGIC wallpapers](https://global.redmagic.gg/blogs/news/get-all-your-redmagic-wallpapers)**: the picture on the 3D phone's screen. It belongs to REDMAGIC and is not under this project's licence.

## Changelog

See [CHANGELOG.md](CHANGELOG.md).

## Licence

GNU General Public License v3.0. See [LICENSE](LICENSE).

One file is not covered by it: `app/src/main/assets/phone3d/screen.jpg` is a REDMAGIC wallpaper and stays REDMAGIC's. See the notice beside it.
