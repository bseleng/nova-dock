#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#define COUNT(array) (sizeof(array) / sizeof((array)[0]))
#define EFFECT_COUNT 8

struct effect {
    uint16_t strong, weak, length, delay;
    int64_t starts, ends;
    bool playing;
};

struct pad {
    int fd;
    struct effect effects[EFFECT_COUNT];
};

static const struct { unsigned code; unsigned mask; } buttons[] = {
    {BTN_START, 0x0004}, {BTN_SELECT, 0x0008}, {BTN_SOUTH, 0x0010}, {BTN_EAST, 0x0020},
    {BTN_NORTH, 0x0040}, {BTN_WEST, 0x0080}, {BTN_TL, 0x1000}, {BTN_TR, 0x2000},
    {BTN_THUMBL, 0x4000}, {BTN_THUMBR, 0x8000}, {BTN_MODE, 0x10000}
};

// Match Android's generic axes for the right stick, triggers and d-pad.
static const struct uinput_abs_setup axes[] = {
    {.code = ABS_X, .absinfo = {.minimum = -32768, .maximum = 32767}},
    {.code = ABS_Y, .absinfo = {.minimum = -32768, .maximum = 32767}},
    {.code = ABS_Z, .absinfo = {.minimum = -32768, .maximum = 32767}},
    {.code = ABS_RZ, .absinfo = {.minimum = -32768, .maximum = 32767}},
    {.code = ABS_BRAKE, .absinfo = {.maximum = 1023}},
    {.code = ABS_GAS, .absinfo = {.maximum = 1023}},
    {.code = ABS_HAT0X, .absinfo = {.minimum = -1, .maximum = 1}},
    {.code = ABS_HAT0Y, .absinfo = {.minimum = -1, .maximum = 1}}
};

static int prepare(int fd)
{
    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0 || ioctl(fd, UI_SET_EVBIT, EV_ABS) < 0
            || ioctl(fd, UI_SET_EVBIT, EV_FF) < 0 || ioctl(fd, UI_SET_FFBIT, FF_RUMBLE) < 0) return -1;
    for (size_t i = 0; i < COUNT(buttons); ++i) {
        if (ioctl(fd, UI_SET_KEYBIT, buttons[i].code) < 0) return -1;
    }
    for (size_t i = 0; i < COUNT(axes); ++i) {
        if (ioctl(fd, UI_SET_ABSBIT, axes[i].code) < 0 || ioctl(fd, UI_ABS_SETUP, &axes[i]) < 0) return -1;
    }

    // On Nova this host device stays on the Android input path with EV_FF intact.
    struct uinput_setup setup = {
        .id = {.bustype = BUS_HOST, .product = 0x64fc, .version = 1},
        .name = "Nova Dock 8BitDo",
        .ff_effects_max = EFFECT_COUNT
    };
    if (ioctl(fd, UI_DEV_SETUP, &setup) < 0) return -1;
    return ioctl(fd, UI_DEV_CREATE);
}

static int upload(struct pad *pad, unsigned request)
{
    struct uinput_ff_upload upload = {.request_id = request};
    if (ioctl(pad->fd, UI_BEGIN_FF_UPLOAD, &upload) < 0) return -errno;
    int id = upload.effect.id;
    upload.retval = -EINVAL;
    if (id >= 0 && id < EFFECT_COUNT && upload.effect.type == FF_RUMBLE) {
        struct effect *effect = &pad->effects[id];
        effect->strong = upload.effect.u.rumble.strong_magnitude;
        effect->weak = upload.effect.u.rumble.weak_magnitude;
        effect->length = upload.effect.replay.length;
        effect->delay = upload.effect.replay.delay;
        upload.retval = 0;
    }
    return ioctl(pad->fd, UI_END_FF_UPLOAD, &upload) < 0 ? -errno : 0;
}

static int erase(struct pad *pad, unsigned request)
{
    struct uinput_ff_erase erase = {.request_id = request};
    if (ioctl(pad->fd, UI_BEGIN_FF_ERASE, &erase) < 0) return -errno;
    if (erase.effect_id < EFFECT_COUNT) pad->effects[erase.effect_id] = (struct effect) {0};
    return ioctl(pad->fd, UI_END_FF_ERASE, &erase) < 0 ? -errno : 0;
}

static int handle(struct pad *pad, const struct input_event *event, int64_t now)
{
    if (event->type == EV_UINPUT && event->code == UI_FF_UPLOAD) return upload(pad, event->value);
    if (event->type == EV_UINPUT && event->code == UI_FF_ERASE) return erase(pad, event->value);
    if (event->type == EV_FF && event->code < EFFECT_COUNT) {
        struct effect *effect = &pad->effects[event->code];
        effect->playing = event->value > 0;
        effect->starts = now + effect->delay;
        effect->ends = effect->length == 0 ? INT64_MAX : effect->starts + (int64_t) effect->length * event->value;
    }
    return 0;
}

JNIEXPORT jlong JNICALL Java_local_nova_dock_GipPad_open(JNIEnv *env, jclass type)
{
    (void)env;
    (void)type;
    struct pad *pad = calloc(1, sizeof(*pad));
    if (pad == NULL) return 0;
    pad->fd = open("/dev/uinput", O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (pad->fd < 0 || prepare(pad->fd) < 0) {
        __android_log_print(ANDROID_LOG_ERROR, "NovaDockGip", "Virtual controller setup failed: errno=%d", errno);
        if (pad->fd >= 0) close(pad->fd);
        free(pad);
        return 0;
    }
    return (jlong) (intptr_t) pad;
}

JNIEXPORT jint JNICALL Java_local_nova_dock_GipPad_update(JNIEnv *env, jclass type, jlong address,
        jint keys, jint lx, jint ly, jint rx, jint ry, jint lt, jint rt)
{
    (void)env;
    (void)type;
    const struct pad *pad = (const struct pad *) (intptr_t) address;
    int xhat = !!(keys & 0x0800) - !!(keys & 0x0400);
    int yhat = !!(keys & 0x0200) - !!(keys & 0x0100);
    const int values[] = {lx, ly, rx, ry, lt, rt, xhat, yhat};
    struct input_event events[COUNT(buttons) + COUNT(axes) + 1];
    size_t count = 0;
    for (size_t i = 0; i < COUNT(buttons); ++i) {
        events[count++] = (struct input_event) {.type = EV_KEY, .code = buttons[i].code, .value = !!(keys & buttons[i].mask)};
    }
    for (size_t i = 0; i < COUNT(axes); ++i) {
        events[count++] = (struct input_event) {.type = EV_ABS, .code = axes[i].code, .value = values[i]};
    }
    events[count++] = (struct input_event) {.type = EV_SYN, .code = SYN_REPORT};
    size_t length = count * sizeof(*events);
    ssize_t written = TEMP_FAILURE_RETRY(write(pad->fd, events, length));
    return written < 0 ? -errno : (size_t) written == length ? 0 : -EIO;
}

JNIEXPORT jint JNICALL Java_local_nova_dock_GipPad_motors(JNIEnv *env, jclass type, jlong address)
{
    (void)env;
    (void)type;
    struct pad *pad = (struct pad *) (intptr_t) address;
    struct timespec time;
    if (clock_gettime(CLOCK_MONOTONIC, &time) != 0) return -errno;
    int64_t now = (int64_t) time.tv_sec * 1000 + time.tv_nsec / 1000000;

    struct input_event events[16];
    ssize_t length = TEMP_FAILURE_RETRY(read(pad->fd, events, sizeof(events)));
    if (length < 0 && errno != EAGAIN) return -errno;
    if (length > 0) {
        for (size_t i = 0; i < (size_t) length / sizeof(*events); ++i) {
            int result = handle(pad, &events[i], now);
            if (result < 0) return result;
        }
    }

    unsigned strong = 0, weak = 0;
    for (size_t i = 0; i < EFFECT_COUNT; ++i) {
        const struct effect *effect = &pad->effects[i];
        if (!effect->playing || now < effect->starts || now >= effect->ends) continue;
        if (effect->strong > strong) strong = effect->strong;
        if (effect->weak > weak) weak = effect->weak;
    }
    unsigned left = (strong * 100 + 65534) / 65535;
    unsigned right = (weak * 100 + 65534) / 65535;
    return (jint) (left | (right << 8));
}

JNIEXPORT void JNICALL Java_local_nova_dock_GipPad_close(JNIEnv *env, jclass type, jlong address)
{
    (void)env;
    (void)type;
    struct pad *pad = (struct pad *) (intptr_t) address;
    ioctl(pad->fd, UI_DEV_DESTROY);
    close(pad->fd);
    free(pad);
}
