package io.github.padlink;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What to do, in order, until Shizuku works. Plain text and logic, no Android classes. */
final class ShizukuSteps {
    /** What the button of a step opens. */
    enum Go { NONE, STORE, SECURITY, ABOUT, DEVELOPER, SHIZUKU, ALLOW, OVERLAY }

    static final class Step {
        final String title, text, button;
        final Go go;
        /** null when the app can't tell. */
        final Boolean done;
        Step(String title, String text, String button, Go go, Boolean done) {
            this.title = title; this.text = text; this.button = button; this.go = go; this.done = done;
        }
    }

    /** What the app can find out about this phone. */
    static final class Phone {
        String maker = "";
        int android = 14;
        boolean installed, developer, running, allowed, overlay;
        boolean is(String... names) {
            for (String n : names) if (maker.toLowerCase(Locale.ROOT).contains(n)) return true;
            return false;
        }
        boolean samsung() { return is("samsung"); }
        boolean xiaomi() { return is("xiaomi", "redmi", "poco"); }
        boolean oppo() { return is("oppo", "realme", "oneplus"); }
        boolean ready() { return running && allowed && overlay; }
    }

    static List<Step> list(Phone p) {
        List<Step> all = new ArrayList<>();
        Boolean guess = p.running ? true : null;   // once Shizuku runs, everything before it worked
        all.add(new Step("Install Shizuku", "It is free on the Play Store, by Xingchen & Rikka.",
                "Open the Play Store", Go.STORE, p.installed || p.running));
        if (p.samsung()) all.add(new Step("Turn off Auto Blocker",
                "Go to Settings > Security and privacy > Auto Blocker and switch it off. It blocks Wireless debugging.\n\n"
                        + "On newer Samsung phones it turns itself back on after about 30 minutes. If a later step is greyed out, check it again.",
                "Open security settings", Go.SECURITY, guess));
        all.add(new Step("Turn on Developer options",
                p.samsung() ? "Go to Settings > About phone > Software information. Tap Build number 7 times, then enter your PIN."
                        : p.xiaomi() ? "Go to Settings > About phone. Tap OS version (or MIUI version) 7 times, then enter your PIN."
                        : p.oppo() ? "Go to Settings > About device > Version. Tap Build number 7 times, then enter your PIN."
                        : "Go to Settings > About phone (sometimes under My phone or System). Tap Build number 7 times, then enter your PIN.",
                "Open About phone", Go.ABOUT, p.developer || p.running));
        if (p.android < 11) {
            all.add(new Step("Start Shizuku from a computer",
                    "This phone has Android " + p.android + ", which can't start Shizuku by itself. In Developer options turn on USB debugging "
                            + "and connect the phone to a computer. In Shizuku, open Start by connecting to a computer and follow its steps.",
                    "Open Shizuku", Go.SHIZUKU, p.running));
        } else {
            all.add(new Step("Turn on Wireless debugging",
                    "Connect to Wi-Fi first. In Developer options, scroll to Wireless debugging and switch it on. "
                            + "When asked, tick Always allow on this network and tap Allow."
                            + (p.xiaomi() ? "\n\nAlso turn on USB debugging (Security settings) in the same list. Without it, Shizuku can't help other apps." : "")
                            + (p.oppo() ? "\n\nAlso turn on Disable permission monitoring in the same list, if it is there." : ""),
                    "Open Developer options", Go.DEVELOPER, guess));
            all.add(new Step("Pair Shizuku (only once)",
                    "1. Open Shizuku. Under Start via Wireless debugging, tap Pairing. Allow its notifications if it asks.\n"
                            + "2. Go back to Developer options and tap the words Wireless debugging, not the switch.\n"
                            + "3. Tap Pair device with pairing code. Leave the 6-digit code on the screen.\n"
                            + "4. Pull down the notifications, tap Enter pairing code under Shizuku, type the code and send it.",
                    "Open Shizuku", Go.SHIZUKU, guess));
            all.add(new Step("Start Shizuku",
                    "Go back to Shizuku and tap Start. It should say that Shizuku is running.",
                    "Open Shizuku", Go.SHIZUKU, p.running));
        }
        all.add(new Step("Let PadLink use Shizuku", p.running ? "Tap the button, then choose Allow all the time." : "Once Shizuku is running, a button for this appears here.",
                p.running ? "Allow PadLink" : "", Go.ALLOW, p.running && p.allowed));
        all.add(new Step("Let PadLink appear over games", "Find PadLink in the list and switch it on. This is for the controls and the small button over your game.",
                "Open the setting", Go.OVERLAY, p.overlay));
        return all;
    }

    /** The first step that surely or possibly still has to be done, or -1. */
    static int next(List<Step> all) {
        for (int i = 0; i < all.size(); i++) if (!Boolean.TRUE.equals(all.get(i).done)) return i;
        return -1;
    }

    static String restart(Phone p) {
        return "Shizuku stops when the phone restarts. Open Shizuku and tap Start again. You don't need to pair again.\n\n"
                + (p.android >= 11 ? "If that fails, connect to Wi-Fi and turn on Wireless debugging first." : "Connect it to the computer again.")
                + (p.android >= 13 ? " Shizuku's settings also offer Start on boot, for Wi-Fi networks you always allow." : "");
    }

    static String trouble(Phone p) {
        return "Wireless debugging is greyed out: " + (p.samsung() ? "Auto Blocker is on again. Switch it off.\n\n" : "connect to Wi-Fi first.\n\n")
                + "No place to enter the code: allow Shizuku's notifications, and keep the code on the screen while you pull them down.\n\n"
                + "The code doesn't work: it changes each time. Use the one on the screen now.\n\n"
                + "Shizuku stops while you play: allow it to use the battery without limits in its app settings"
                + (p.xiaomi() ? ", and turn on Autostart" : "") + ".";
    }
}
