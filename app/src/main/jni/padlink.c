// Runs in the Shizuku helper process. Creates a virtual Xbox 360 controller with uinput, and reads
// real controllers from /dev/input while keeping them hidden from games (EVIOCGRAB).
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

#define PHYS "padlink/virtual"
#define FN(name) JNIEXPORT JNICALL Java_io_github_padlink_Native_##name
#define HAS(bits, n) ((bits)[(n) / 8] >> ((n) % 8) & 1)
#define AXES 64

static const int KEYS[] = {BTN_A, BTN_B, BTN_X, BTN_Y, BTN_TL, BTN_TR, BTN_SELECT, BTN_START, BTN_MODE, BTN_THUMBL, BTN_THUMBR};
// Same order as KEYS: bits of PadState.buttons
static const int BITS[] = {1, 2, 4, 8, 1 << 4, 1 << 5, 1 << 8, 1 << 9, 1 << 10, 1 << 11, 1 << 12};
#define KEY_COUNT ((int) (sizeof KEYS / sizeof *KEYS))

static void axis(struct uinput_user_dev *d, int code, int min, int max, int fuzz, int flat) {
    d->absmin[code] = min; d->absmax[code] = max; d->absfuzz[code] = fuzz; d->absflat[code] = flat;
}

/** Returns a file descriptor, or a negative errno. */
jint FN(openPad)(JNIEnv *env, jclass c) {
    (void) env; (void) c;
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -errno;
    struct uinput_user_dev d;
    memset(&d, 0, sizeof d);
    strcpy(d.name, "Microsoft X-Box 360 pad");
    d.id.bustype = BUS_USB; d.id.vendor = 0x045e; d.id.product = 0x028e; d.id.version = 0x0110;
    axis(&d, ABS_X, -32768, 32767, 16, 128); axis(&d, ABS_Y, -32768, 32767, 16, 128);
    axis(&d, ABS_RX, -32768, 32767, 16, 128); axis(&d, ABS_RY, -32768, 32767, 16, 128);
    axis(&d, ABS_Z, 0, 255, 0, 0); axis(&d, ABS_RZ, 0, 255, 0, 0);
    axis(&d, ABS_HAT0X, -1, 1, 0, 0); axis(&d, ABS_HAT0Y, -1, 1, 0, 0);
    static const int abs[] = {ABS_X, ABS_Y, ABS_RX, ABS_RY, ABS_Z, ABS_RZ, ABS_HAT0X, ABS_HAT0Y};
    int bad = ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0 || ioctl(fd, UI_SET_EVBIT, EV_ABS) < 0;
    for (int i = 0; i < KEY_COUNT; i++) bad |= ioctl(fd, UI_SET_KEYBIT, KEYS[i]) < 0;
    for (int i = 0; i < 8; i++) bad |= ioctl(fd, UI_SET_ABSBIT, abs[i]) < 0;
    bad |= ioctl(fd, UI_SET_PHYS, PHYS) < 0;
    if (bad || write(fd, &d, sizeof d) != (ssize_t) sizeof d || ioctl(fd, UI_DEV_CREATE) < 0) {
        int e = errno ? errno : EIO;
        close(fd);
        return -e;
    }
    return fd;
}

static void put(struct input_event *e, int *n, int type, int code, int value) {
    memset(&e[*n], 0, sizeof *e);
    e[*n].type = type; e[*n].code = code; e[*n].value = value;
    (*n)++;
}

jboolean FN(writePad)(JNIEnv *env, jclass c, jint fd, jint b, jint lt, jint rt, jint lx, jint ly, jint rx, jint ry) {
    (void) env; (void) c;
    struct input_event e[KEY_COUNT + 9];
    int n = 0;
    for (int i = 0; i < KEY_COUNT; i++) put(e, &n, EV_KEY, KEYS[i], (b & BITS[i]) != 0);
    put(e, &n, EV_ABS, ABS_X, lx); put(e, &n, EV_ABS, ABS_Y, -ly);
    put(e, &n, EV_ABS, ABS_RX, rx); put(e, &n, EV_ABS, ABS_RY, -ry);
    put(e, &n, EV_ABS, ABS_Z, lt); put(e, &n, EV_ABS, ABS_RZ, rt);
    put(e, &n, EV_ABS, ABS_HAT0X, !!(b & 1 << 16) - !!(b & 1 << 15));   // right - left
    put(e, &n, EV_ABS, ABS_HAT0Y, !!(b & 1 << 14) - !!(b & 1 << 13));   // down - up
    put(e, &n, EV_SYN, SYN_REPORT, 0);
    return write(fd, e, sizeof *e * n) == (ssize_t) (sizeof *e * n);
}

/**
 * Opens one /dev/input file if it is a real game controller and hides it from other apps.
 * info gets vendor, product, then has/min/max/value for each axis. Returns -1 when it isn't one.
 */
jint FN(openController)(JNIEnv *env, jclass c, jstring path, jintArray info) {
    (void) c;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p) return -1;
    int fd = open(p, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (fd < 0) return -1;
    unsigned char keys[KEY_MAX / 8 + 1] = {0}, abs[ABS_MAX / 8 + 1] = {0};
    char phys[64] = "";
    struct input_id id = {0};
    ioctl(fd, EVIOCGBIT(EV_KEY, sizeof keys), keys);
    ioctl(fd, EVIOCGBIT(EV_ABS, sizeof abs), abs);
    ioctl(fd, EVIOCGPHYS(sizeof phys - 1), phys);
    ioctl(fd, EVIOCGID, &id);
    int pad = (HAS(keys, BTN_GAMEPAD) || HAS(keys, BTN_JOYSTICK)) && HAS(abs, ABS_X) && HAS(abs, ABS_Y);
    if (!pad || strcmp(phys, PHYS) == 0 || ioctl(fd, EVIOCGRAB, 1) < 0) { close(fd); return -1; }
    jint out[2 + AXES * 4] = {id.vendor, id.product};
    for (int a = 0; a < AXES; a++) {
        struct input_absinfo i;
        if (!HAS(abs, a) || ioctl(fd, EVIOCGABS(a), &i) < 0) continue;
        jint *o = out + 2 + a * 4;
        o[0] = 1; o[1] = i.minimum; o[2] = i.maximum; o[3] = i.value;
    }
    (*env)->SetIntArrayRegion(env, info, 0, 2 + AXES * 4, out);
    return fd;
}

jstring FN(name)(JNIEnv *env, jclass c, jint fd) {
    (void) c;
    char name[128] = "";
    ioctl(fd, EVIOCGNAME(sizeof name - 1), name);
    for (char *p = name; *p; p++) if ((unsigned char) *p > 126) *p = '?';   // JNI strings need valid text
    return (*env)->NewStringUTF(env, name);
}

/** Waits up to half a second. Returns how many (type, code, value) triples were read, or -1 when unplugged. */
jint FN(read)(JNIEnv *env, jclass c, jint fd, jintArray out) {
    (void) c;
    struct pollfd p = {.fd = fd, .events = POLLIN};
    int ready = poll(&p, 1, 500);
    if (ready < 0) return errno == EINTR ? 0 : -1;
    if (ready == 0) return 0;
    struct input_event e[64];
    ssize_t size = read(fd, e, sizeof e);
    if (size < 0) return errno == EAGAIN || errno == EINTR ? 0 : -1;
    if (size == 0) return -1;
    int n = (int) (size / (ssize_t) sizeof *e);
    jint v[64 * 3];
    for (int i = 0; i < n; i++) { v[i * 3] = e[i].type; v[i * 3 + 1] = e[i].code; v[i * 3 + 2] = e[i].value; }
    (*env)->SetIntArrayRegion(env, out, 0, n * 3, v);
    return n;
}

void FN(close)(JNIEnv *env, jclass c, jint fd) { (void) env; (void) c; close(fd); }
