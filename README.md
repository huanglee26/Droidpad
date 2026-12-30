# PadLink

Turns an Android phone (9 or newer) into a game controller with Xbox, PlayStation and Switch layouts.

| Mode | Works with | Setup on the other device |
|---|---|---|
| Wi-Fi | Windows PC games | Run PadLink-PC.exe |
| Bluetooth | Windows PC games | Pair, then run PadLink-PC.exe |
| Bluetooth | Android, Android TV, other computers | None, just pair |
| This phone | Android games on the same phone | The free Shizuku app |

It does not connect directly to Xbox, PlayStation or Switch consoles.

## Get the APK
Push this folder to a GitHub repo. The **Build APK** action runs by itself and puts `PadLink.apk` under Releases.
Or open the folder in Android Studio and press Run.

The app checks this repo's releases when it opens and offers newer builds. The PC helper doesn't update itself;
the app says so when the two don't match.

## Wi-Fi
1. On the PC, open `PadLink-PC.exe`. The first time, it offers to install the ViGEmBus controller driver.
2. When it offers to let phones through Windows Firewall, choose **Yes**. If you skipped that, press W in its window.
3. On the phone, tap **Find my PC**, enter the PIN, then **Start controller**.

The PlayStation layout appears as a DualShock 4; the others appear as an Xbox 360 controller.
If a game ignores the DualShock 4, run the helper with `--xbox`. Use `--test` to print input only.

## Pairing over the network
Add a PC once with **Find my PC** and the PIN that `PadLink-PC.exe` shows. After that it is in the list, at any address.
The link is encrypted, so typing is private.

- **PIN**: for your own phones. Controller, mouse and keyboard, remembered until you press F in the PC window.
- **Guest PIN**: for friends. Controller only, and it ends when PadLink-PC closes.
- **S** in the PC window turns starting with Windows on or off.

Pair on a network you trust. Someone already tampering with that network at that moment could get in between; afterwards
they can't.

## From another network
PadLink works over [Tailscale](https://tailscale.com), a free private network app, on any Wi-Fi or mobile data. Turn it on
on the phone and the PC, connect to the PC once, and PadLink remembers both addresses.

Don't open a port on your router for PadLink; `PadLink-PC.exe` ignores public internet addresses. To see the game from
afar, use Steam Link or Moonlight.

## Game types
**Standard** has every button. **Shooter** has bigger sticks and a large fire button. **Racing** has analog pedals
and optional tilt steering (no right stick). **Fighting** has a big D-pad and eight arcade buttons, and **Retro**
an oversized D-pad and face buttons (no sticks in either).

**Mobile** works like a phone game. The left half of the screen moves and the right half aims: a stick appears wherever
your thumb lands, and follows it. The action buttons sit around a big fire button, and sliding off that button aims while
you shoot. Turn on **Swipe to aim** if you prefer dragging the view, as in most phone shooters. With *Keyboard keys* it
then moves the real mouse.

**No-look** is for AR glasses, or any time your eyes are on another screen. Hold the phone sideways with index fingers on
the four large buttons along the top edge. The right thumb rests on A, B, X and Y, which fill the corner without gaps, and
the zone slowly shifts to where your thumb really lands. Sticks start wherever a thumb lands. The
bottom edge below each stick clicks it (L3 and R3), and the same thumb can slide on to steer, for sprinting.
Double-tapping and holding a stick clicks it too. Home, the keyboard and the slider button need half a second, so a stray touch does nothing.

**Rhythm** is for music games. Two, four or six lanes fill the screen; tap anywhere in one, or slide across them. Small
buttons above them work the game's menus. Two fingers can take turns on the same lane. With *Keyboard keys* the lanes are
D F J K, with S and L outside them for six. Hold the slider button for half a second to change the number of lanes.
Use 5 GHz Wi-Fi or Bluetooth close by, and set the game's own timing offset once.

The slider button at the top of the controller switches game type while you play, without disconnecting.

## Move and resize controls
Tap the slider button and **Move and resize**, or use the button in the app. Drag a control to move it; tap one and use
− and + to resize it. A red outline means two controls overlap. Each layout and game type keeps its own changes.
**Reset** puts everything back.

## Games without controller support
Under **Buttons act as**, choose **Keyboard keys**. Every button then presses a key or mouse button on the PC, sticks act
as WASD, arrow keys or the mouse, and the buttons on screen show what they send. It works over Wi-Fi and Bluetooth, also
with a real controller connected to the phone.

**Choose keys** changes any button. Start from *WASD and mouse* or *Arrow keys*, and make a set for each game. The slider
button on the controller switches between keys and controller while you play. Guests can't use it, because a guest PIN
only allows the controller.

## Games on this phone
Creates a virtual Xbox 360 controller that every game on the phone can see. No root, but it needs
[Shizuku](https://shizuku.rikka.app), started with Wireless debugging (again after each restart). **Set up Shizuku, step by
step** in the app walks you through it and shows what is done.
Play with see-through touch controls over the game, or with a real controller: PadLink reads it, hides it from games
and passes it on as the Xbox one. Stop it from the notification or the app.

### Phone games without controller support
Under **This phone**, choose **Screen taps**. Buttons of a controller connected to the phone then touch the screen for you.
Tap **Start**, open the game and tap the small PadLink button at the top. Press a controller button and drag its circle onto
the game's button; move a stick to place *Move* or *Aim*. **Done** starts playing. There are five sets, for different games.
Some online games don't allow this and may ban accounts, so check their rules first.

## Gyro aiming
Turn the phone to aim, with the right stick or, on a PC, the mouse. It can be limited to while the left trigger is held.

## Use a real controller through the phone
Plug a USB-C controller into the phone, or pair a Bluetooth one in Android's settings, then start PadLink as usual.
In Wi-Fi mode with the Xbox layout, the PC sees an Xbox 360 controller whatever the real one is.
If buttons are mixed up, use **Set up controller buttons**. Keep PadLink on screen: Android only sends controller
input to the app in front. In Bluetooth mode only USB-C controllers work, because Android can't receive from a
Bluetooth controller while it is acting as one.

## Touchpad as a mouse
Works over Wi-Fi and Bluetooth. Drag to move, tap to click, two-finger tap to right-click,
two-finger drag to scroll, tap then drag to hold the left button. On the PlayStation layout,
hold still for half a second for the PAD button.
Pinch zooms, three-finger tap is a middle click, three-finger swipes open all windows (up), show the desktop (down)
or switch apps (sideways), and four-finger sideways swipes switch desktops. These send Windows shortcuts. Turn it off in the app, or with `--pad-only` on the PC.
Windows blocks it in programs running as administrator unless the helper also runs as administrator.

## Keyboard
The keyboard button opens a full PC keyboard with a touchpad above it. Tap Shift, Ctrl or Alt once and it
stays down for the next key, or hold it. Tap Win for the Start menu, or hold it for shortcuts such as Win+D.
Key presses are encrypted over both Bluetooth and Wi-Fi.

After changing the mouse and keyboard option, remove the Bluetooth pairing on both devices and pair again.

## Bluetooth
Start, choose **Pair a new device**, then pair from the other device's Bluetooth settings.
On Windows, also run `PadLink-PC.exe`: the phone connects to it over Bluetooth and games see an Xbox 360 controller.
Without it, Windows only gets a generic gamepad, plus the mouse and keyboard.
If the two devices were paired before, unpair on both first: computers remember what a phone could do when it was paired.
On Windows, check it in `joy.cpl`. **Connection details** in the app shows a log to copy when something fails.

`app/test.keystore` is a public test key. Make your own before publishing the app.
