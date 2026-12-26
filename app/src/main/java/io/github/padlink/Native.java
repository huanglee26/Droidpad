package io.github.padlink;

/** Linux input calls in jni/padlink.c. Only works in the Shizuku helper process. */
final class Native {
    static { System.loadLibrary("padlink"); }

    static final int INFO = 2 + 64 * 4, EVENTS = 64 * 3;

    static native int openPad();
    static native boolean writePad(int fd, int buttons, int lt, int rt, int lx, int ly, int rx, int ry);
    static native int openController(String path, int[] info);
    static native String name(int fd);
    static native int read(int fd, int[] out);
    static native void close(int fd);
}
