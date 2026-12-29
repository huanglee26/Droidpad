package io.github.padlink;

import java.util.List;

/** Checks that the Shizuku guide always points at the right next step. */
final class Guide {
    private static String titles(ShizukuSteps.Phone p) {
        StringBuilder t = new StringBuilder();
        for (ShizukuSteps.Step s : ShizukuSteps.list(p)) {
            t.append(s.title).append(';');
            T.ok(!s.text.isEmpty() && (s.button.isEmpty() || s.go != ShizukuSteps.Go.NONE), "step " + s.title);
        }
        return t.toString();
    }

    private static String next(ShizukuSteps.Phone p) {
        List<ShizukuSteps.Step> all = ShizukuSteps.list(p);
        int n = ShizukuSteps.next(all);
        return n < 0 ? "" : all.get(n).title;
    }

    static void run() {
        ShizukuSteps.Phone p = new ShizukuSteps.Phone();
        p.maker = "samsung samsung";
        T.ok(titles(p).contains("Auto Blocker") && next(p).equals("Install Shizuku"), "Samsung starts with installing");
        p.installed = true; T.ok(next(p).equals("Turn off Auto Blocker"), "then Auto Blocker");
        p.maker = "INFINIX Infinix"; T.ok(!titles(p).contains("Auto Blocker") && next(p).equals("Turn on Developer options"), "others skip it");
        p.developer = true; T.ok(next(p).equals("Turn on Wireless debugging"), "then debugging");
        p.running = true; T.ok(next(p).equals("Let PadLink use Shizuku"), "running means earlier steps worked");
        p.allowed = true; T.ok(next(p).equals("Let PadLink appear over games") && !p.ready(), "then the overlay");
        p.overlay = true; T.ok(next(p).isEmpty() && p.ready(), "ready");
        p.running = false; T.ok(!next(p).isEmpty() && !p.ready(), "after a restart it isn't ready");
        p.android = 10; T.ok(titles(p).contains("from a computer") && !titles(p).contains("Wireless"), "Android 10 needs a computer");
        p.android = 13; p.maker = "Xiaomi POCO"; boolean extra = false;
        for (ShizukuSteps.Step s : ShizukuSteps.list(p)) extra |= s.text.contains("USB debugging (Security settings)");
        T.ok(extra, "Xiaomi's extra switch");
    }
}
