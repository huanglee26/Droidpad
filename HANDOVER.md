# Handover notes

For the next AI or developer working on PadLink. Last updated 29 December 2026 (evening).

## What the owner wants
- An Android app that works as an Xbox, PlayStation or Switch style controller over Bluetooth or Wi-Fi.
- The touchpad also works as a mouse, with gestures.
- A button that shows a full Windows-style keyboard.
- Layouts tuned for different types of games.
- Auto-update, and these notes.
- Controller buttons that act as keyboard keys, for PC games without controller support.
- Controller buttons that touch the screen, for phone games without controller support.
- A virtual Xbox controller for games on the phone itself, and gyro controls.
- Playing from a different network than the PC, with saved PCs, a guest PIN, and the PC app starting with Windows.
- A generic or USB-C controller plugged into the phone, passed on so Xbox-only PC games accept it.

The repo is called Droidpad; the app is still called PadLink. The owner works from a phone, so installable builds
matter more than source code.

## State
| Part | State |
|---|---|
| Android build | Works on GitHub Actions |
| Touch, layouts, gestures, keyboard | Pass simulated checks on 8 screen sizes; feel not confirmed on a phone |
| Keyboard keys for controller buttons | Passes simulated checks; never tried in a real game. The key picker screen was never seen on a phone |
| Moving controls, switching game type while playing | Pass simulated checks on 8 screen sizes; never tried on a phone |
| No-look layout for AR glasses | Passes simulated checks; never tried with glasses on |
| Wi-Fi | Tested against the real PC app, and the owner confirmed it works on 29 December (build 25 was out) |
| Mobile layout: floating sticks, swipe to aim | Passes simulated checks; reach, speed and dead zones never felt on a phone. The owner asked for it because the console-style layouts were hard to use |
| Virtual Xbox controller and mouse on Windows | Tested on every push on a real Windows 11 machine, through XInput |
| Bluetooth channel to the PC app | Both ends pass a joint check over TCP; the Windows Bluetooth calls never ran with a real phone |
| Pairing, guests, start with Windows | Attack checks in `net_test.py`; startup and reconnect tested on Windows 11. The setup screen itself was never seen on a phone |
| Another network | Wi-Fi mode through Tailscale. Address checks are tested; never tried over a real Tailscale link |
| Bluetooth | Pairs and connects to an ROG Ally X (Windows 11). Mouse and keyboard work; the plain gamepad isn't seen by Steam |
| Auto-update | Never run on a phone |
| Rhythm layout | Passes simulated checks; timing never measured with a real game |
| Screen taps | The finger sequence passes a strict simulated check; injection is tested on every push on real Android 11 and 16 (emulator). The in-game editor never ran on a phone. The owner asked for it for phone games, with an Infinix GT NX controller in mind |
| This phone mode (Shizuku) | Compiles; app side and mapping pass simulated checks. The native uinput code has never run on a phone |
| Gyro aiming | Maths checked; directions and speed never felt on a phone |
| Real controller through the phone | Mapping and setup pass simulated checks; never tried with a real controller |

### Bluetooth and Steam
The owner tested build 3 or later on an ROG Ally X with Steam: connected, mouse and keyboard fine, no controller.
Why Steam skips the plain gamepad isn't known; nobody has checked `joy.cpl`. `Bridge` avoids the question: a second
Bluetooth channel feeds `PadLink-PC.exe`, which creates a real Xbox 360 controller. While it is connected, the plain
gamepad stays neutral so nothing is pressed twice.

Earlier connection fixes, from build 3:
- `PadService`, a foreground service. Android drops the gamepad role when the app isn't in front, and a pairing pop-up is enough.
- The phone calls `connect()` after pairing, and retries.
- A new session no longer collides with one that is still closing.

If it still fails, ask for the text from **Connection details** in the app, plus phone model and target device.
Computers remember what a phone could do when it was first paired, so unpair on both sides before each test.
On Windows, `joy.cpl` shows whether the gamepad arrives.

## Limits to know
- **No direct link to consoles.** Switch firmware 12 and later needs a rooted phone (see the JoyCon Droid docs).
  Xbox and PlayStation are believed to need licensed hardware; this wasn't tested.
- **Bluetooth is a generic gamepad.** Games that only accept Xbox controllers need Steam Input, or Wi-Fi mode.
- **Bluetooth in and out at once doesn't work.** Android stops receiving from Bluetooth controllers while acting as one.
- **Some anti-cheat systems may reject virtual controllers.** Don't try to work around that.
- **Some phones have no Bluetooth gamepad support at all.** That is up to the maker.

## Code map
App code is in `app/src/main/java/io/github/padlink`. Plain Java. Shizuku is the only library.

| File | Job |
|---|---|
| `MainActivity` | Setup screen, permissions, update banner, connection log |
| `PadActivity` | Full-screen controller, tilt steering, vibration |
| `PadView` | Drawing, touches, touchpad gestures, sticky modifier keys |
| `PadLayout` | Position of every control, by style and game type. No Android classes |
| `LayoutEdits`, `LayoutStore`, `LayoutEditActivity` | Controls the user moved or resized: the data, saving it, and the editor opened from the setup screen |
| `KeyBinds`, `KeyPlayer`, `KeyBindActivity` | Buttons as keyboard keys: the sets and mapping, the timer for mouse and wheel, and the screen to edit them |
| `WelcomeActivity` | Says what the app does; opens once by itself |
| `ShizukuSteps`, `ShizukuGuideActivity` | The step-by-step Shizuku setup, with steps per phone brand |
| `TapMap`, `TapPlayer`, `TapEditView` | Screen taps: the spots, turning the controller into fingers, and the editor over the game |
| `Fingers`, `TouchInjector` | In the helper: the exact touch events, and sending them as the shell user |
| `PadState` | One snapshot of buttons, sticks, mouse totals and keys |
| `GameService`, `PhoneLink` | This phone mode: overlay, notification, and the app's end of the helper |
| `PhoneHelper`, `Native`, `jni/padlink.c` | Runs as the shell user through Shizuku: uinput output, `/dev/input` reading |
| `RawPad` | Raw Linux input to Android's key and axis numbers |
| `Gyro`, `Motion`, `Tilt` | Sensors to aiming and steering |
| `ControllerInput` | Reads a controller connected to the phone |
| `ControllerMap`, `Learner` | Button mapping, and the logic behind `ControllerSetupActivity`. No Android classes |
| `Link` | Base for connections; also keeps the log |
| `BluetoothLink`, `HidReport` | Bluetooth HID: report 1 gamepad, 2 mouse, 3 keyboard |
| `Bridge` | Bluetooth channel to the PC app, same packets as Wi-Fi with a length byte in front |
| `WifiLink`, `Proto` | Encrypted UDP to the PC, port 47820. Greets every known address, first answer wins |
| `Pairing`, `Secure`, `SavedPc` | Pairing with a PIN, encryption, remembered PCs |
| `Updater` | Finds and installs newer GitHub releases |
| `server/padlink_server.py` | Source of `PadLink-PC.exe`: ViGEm controller, SendInput mouse and keys |

## Rules that are easy to break
- `Proto.java` and `padlink_server.py` must match. When the packet changes, raise the version in **both**.
- Mouse movement is sent as running totals, so a lost packet loses nothing. Don't change it to differences.
- Changing the HID descriptor means every paired device must be unpaired and paired again. Tell the owner.
- `Link.current` is shared by both screens. `PadActivity` may only close the link it was opened for.
- Moved controls are saved per style and game type, as distances from the usual place, under ids made by `PadLayout.id`.
  Changing an id, or a control's usual place, shifts what people saved.
- The strip at the top between the shoulder buttons holds the status and menu button. `PadLayout.place` keeps controls out.
- Keyboard keys are made on the phone and sent as ordinary keyboard and mouse input, so the PC app needs nothing special.
  `KeyPlayer` adds to the running mouse totals and must never take that back, or the pointer jumps. Saved sets list codes in
  `PadState` bit order.
- The Mobile layout has two touch areas (`AREA_L`, `AREA_R`) under the buttons. A button always wins a touch. The stick belongs
  to the finger, not the layout: see "floating sticks" in `PadView`. Swiping turns finger speed into stick push on a timer.
- No-look is for the owner's AR glasses: they can't see the phone. The owner wants it minimal: no boxes, only labels and
  thin dividing lines. Keep zones large, without gaps, and anchored to the
  phone's edges; anything that interrupts play needs a long press. `PadView` learns each thumb's drift until the layout reloads.
- Screen taps: a real finger on the screen cancels the injected ones until they are placed again. That is Android's rule. Never
  leave a finger down when stopping (`PhoneHelper.quit`). Don't hide the injection from games or work around their checks.
- Rhythm: input goes out before vibration and drawing. A second finger on a held lane makes a 16 ms gap, which polled games need to
  see a new press. Lane order is `PadLayout.LANES`; each lane keeps its button, and so its key, at every number of lanes.
- `PadState` button bits are also written out in `jni/padlink.c`.
- `PhoneHelper` and `PhoneLink` talk with hand-written binder messages. Keep the order of fields the same in both.
- The PC test must run on Windows 11. Windows Server can't create Xbox controllers, and repeated failures hang it.
- Releases must stay tagged `build-N` with `PadLink.apk` attached, and `versionCode` must equal N. The updater depends on it.
- Never lower the run number (for example by replacing the workflow file with a new one); phones would stop seeing updates.

## Check, then release
1. Run `tools/checks/run.sh`. It compiles the real app code against stand-in Android classes, presses every control on
   every layout, simulates Bluetooth pairing, and runs Wi-Fi against the real helper.
2. Look at the screenshots in `build/checks/shots`.
3. Push to `main`. GitHub runs the same checks, builds the APK and publishes a release. Phones then offer it as an update.

The owner wants to give the go-ahead before each release. Every push to `main` reaches the owner's phone, so use a branch for unfinished work.
A new Android API call needs a matching stub in `tools/checks/stub`. The stubs prove that code compiles and that logic
works, not that Android behaves that way.

## Security
- `app/test.keystore` is public, so its signature proves nothing. Updates are only as safe as write access to this repo.
  Before wider release, move to a private key in GitHub secrets. Everyone must then reinstall once.
- Network link, version 5: pairing is a P-256 exchange with the PIN sent under the shared key; it yields a 32-byte secret
  per phone. Each connection derives fresh AES-256-GCM keys from that secret and two nonces. Counters reject replays.
  `Secure.java` and the top of `padlink_server.py` must stay identical in every step.
- Known limit: someone actively in the middle *during pairing* could learn the PIN and pair. A PAKE would close that.
- Guests: the PC enforces controller only, and never saves them. Don't move that check to the phone.
- Secrets are in the app's private preferences and in `%LOCALAPPDATA%\PadLink\settings.json`.
- `PadLink-PC.exe` asks before changing Windows Firewall, then allows only itself, UDP 47820, from private and Tailscale
  addresses. Windows' own question appears once per program; closing it leaves a silent block rule, which this replaces.
- The PC app ignores public addresses. Remote play goes through Tailscale. Keep both.

## Ideas not started
Pinch to resize while moving controls, vibration in This phone mode, self-update for the PC app, a stronger pairing (PAKE),
Linux helper support.
