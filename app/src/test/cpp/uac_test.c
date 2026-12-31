/* uac.c against a made-up unit on a made-up usbfs: tools/uac_test.sh. The made-up unit sends back on 1/2 what it is given on
 * 5/6, DELAY samples later, and on 5/6 a count of its samples, as an instrument's input would. */
#include <assert.h>
#include <math.h>
#include <errno.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <linux/usbdevice_fs.h>
#include "uac.h"

#define DELAY 100
#define HISTORY (1 << 21)

static struct {
    struct usbdevfs_urb *queue[2][32], *done[64];       /* 0 out, 1 in */
    int queued[2], ready;
    int64_t ms, in_frames, out_frames;
    float played[HISTORY];
    int calls, fail_call, fail_errno, tick, stall_at, unplug_at, mute, empty_every, bad_at, lose_every, lose_out;
    int dry, alive, allocations, fail_alloc, discards, connected, failed_late;
} u;

static void reset(void) { memset(&u, 0, sizeof u); u.stall_at = u.unplug_at = u.bad_at = -1; }

int fake_clock(int which, struct timespec *t) { (void)which; t->tv_sec = u.ms / 1000; t->tv_nsec = (u.ms % 1000) * 1000000; return 0; }
int fake_nanosleep(const struct timespec *t, struct timespec *rest) { (void)rest; u.ms += t->tv_nsec / 1000000; return 0; }
void *fake_calloc(size_t n, size_t size) { if (++u.allocations == u.fail_alloc) return NULL; u.alive++; return calloc(n, size); }
void fake_free(void *p) { if (p) u.alive--; free(p); }

static void finish(int in) {
    if (!u.queued[in]) return;
    struct usbdevfs_urb *q = u.queue[in][0];
    memmove(u.queue[in], u.queue[in] + 1, --u.queued[in] * sizeof q);
    unsigned offset = 0;
    for (int p = 0; p < q->number_of_packets; p++) {
        struct usbdevfs_iso_packet_desc *d = &q->iso_frame_desc[p];
        if (in) {
            int n = u.empty_every && (u.in_frames == 0 || p % u.empty_every == 0) && p % 8 == 0 ? 0 : 6;
            int32_t *s = (int32_t *)((uint8_t *)q->buffer + p * 224);
            for (int f = 0; f < n; f++, u.in_frames++) {
                memset(s + f * 8, 0, 32);
                int64_t from = u.in_frames - DELAY;
                float v = from >= 0 && from < u.out_frames ? u.played[from % HISTORY] : 0;
                s[f * 8] = (int32_t)(v * 2147483392.0f);
                s[f * 8 + 1] = (int32_t)(v * -2147483392.0f);
                s[f * 8 + 4] = (int32_t)(u.in_frames % 1000) * 65536;
                s[f * 8 + 5] = -s[f * 8 + 4];
            }
            d->actual_length = n * 32;
            d->status = p == 0 && u.tick == u.bad_at ? 71 : 0;
        } else {
            const int32_t *s = (const int32_t *)((uint8_t *)q->buffer + offset);
            int n = d->length / 32;
            for (int f = 0; f < n; f++, u.out_frames++) {
                for (int c = 0; c < 8; c++) if (c != 4 && c != 5) assert(s[f * 8 + c] == 0);
                assert(s[f * 8 + 4] == s[f * 8 + 5]);
                u.played[u.out_frames % HISTORY] = s[f * 8 + 4] / 2147483648.0f;
            }
            offset += d->length;
            d->actual_length = d->length;
            d->status = 0;
        }
    }
    if (!in) assert((int)offset == q->buffer_length);
    u.done[u.ready++] = q;
}

/* 1 ms of the bus: one request each way is done, unless this controller loses it: then the unit went on and nobody says so */
int fake_poll(struct pollfd *p, unsigned n, int ms) {
    (void)p; (void)n; (void)ms;
    u.tick++;
    if (u.mute) { u.ms += 100; return 0; }
    u.ms += 1;
    if (u.tick == u.stall_at) { while (u.queued[0] || u.queued[1]) { finish(0); finish(1); } u.ms += 80; return 1; }
    if (!u.lose_out) finish(0);
    if (u.lose_every && u.tick % u.lose_every == 0) u.in_frames += 48; else finish(1);
    if (!u.queued[0] && u.out_frames) u.dry++;
    return 1;
}

int fake_ioctl(int fd, unsigned long what, void *arg) {
    assert(fd == 7);
    if (++u.calls == u.fail_call) { u.failed_late = what == USBDEVFS_DISCARDURB || u.discards; errno = u.fail_errno; return -1; }
    if (u.unplug_at >= 0 && u.tick >= u.unplug_at && (what != USBDEVFS_REAPURBNDELAY || !u.ready) && what != USBDEVFS_DISCARDURB) { errno = ENODEV; return -1; }
    if (what == USBDEVFS_SUBMITURB) {
        struct usbdevfs_urb *q = arg;
        int in = q->endpoint == 0x83;
        assert(in || q->endpoint == 0x03);
        for (int i = 0; i < u.queued[in]; i++) assert(u.queue[in][i] != q);
        u.queue[in][u.queued[in]++] = q;
    } else if (what == USBDEVFS_REAPURBNDELAY) {
        if (!u.ready) { errno = EAGAIN; return -1; }
        *(struct usbdevfs_urb **)arg = u.done[0];
        memmove(u.done, u.done + 1, --u.ready * sizeof u.done[0]);
    } else if (what == USBDEVFS_DISCARDURB) {
        u.discards++;
        for (int in = 0; in < 2; in++) for (int i = 0; i < u.queued[in]; i++) if (u.queue[in][i] == arg) {
            memmove(u.queue[in] + i, u.queue[in] + i + 1, (--u.queued[in] - i) * sizeof u.queue[0][0]);
            u.done[u.ready++] = arg;
            return 0;
        }
        errno = EINVAL; return -1;
    } else if (what == USBDEVFS_IOCTL) {
        struct usbdevfs_ioctl *c = arg;
        assert(c->ioctl_code == USBDEVFS_CONNECT);
        u.connected = c->ifno;
    }
    return 0;
}

static struct { int stop_after, asked, chunks, end_after, fail_at, wrong; int64_t next; } c;
static int stopped(void *x) { (void)x; return c.stop_after && ++c.asked > c.stop_after; }
static int heard(void *x, const float *five, const float *six) {
    (void)x;
    for (int i = 0; i < UAC_CHUNK; i++) {
        int count = (int)(five[i] * 32768.0f + 0.5f);
        if (six[i] != -five[i] || (c.next >= 0 && count != c.next % 1000)) c.wrong++;
        c.next = count + 1;
    }
    if (++c.chunks == c.fail_at) return UAC_CLIENT_FAILED;
    return c.chunks < c.end_after;
}

enum { ND = 24000, WANTED = 36000 };
static float dry[ND], left[WANTED], right[WANTED];
static const uac_client client = { NULL, stopped, heard };

static int run(int wanted, uac_stats *st) { memset(left, 0, sizeof left); memset(right, 0, sizeof right); memset(st, 0, sizeof *st); return uac_stream(7, dry, ND, left, right, wanted, &client, st); }

#define CHECK(x, ...) do { if (!(x)) { printf("FAIL %s:%d %s: ", __func__, __LINE__, #x); printf(__VA_ARGS__); printf("\n"); exit(1); } } while (0)

static void comes_back(int empty_every) {
    reset(); memset(&c, 0, sizeof c); u.empty_every = empty_every;
    uac_stats st;
    int r = run(WANTED, &st);
    CHECK(r == 0, "%d", r);
    CHECK(st.gaps_in == 0 && st.gaps_out == 0 && st.bad_in == 0 && st.bad_out == 0 && (empty_every || st.lost < 48 * 3), "gaps %d %d, lost %d", st.gaps_in, st.gaps_out, st.lost);
    CHECK(u.alive == 0, "%d left allocated", u.alive);
    /* where the signal begins in what was kept: a few ms, the same at both ends */
    int at = 0;
    while (at < WANTED && left[at] == 0) at++;
    CHECK(at < 2400, "begins at %d", at);
    for (int i = 0; i < ND; i += 977) if (i + at < WANTED && !empty_every) CHECK(fabs((double)(left[at + i] - dry[i])) < 2e-3, "sample %d: %f %f", i, left[at + i], dry[i]);
    CHECK(right[at + 500] == -left[at + 500], "channel 2");
    /* an empty packet is still played for, with the usual number (the last request's 8 packets are not answered) */
    if (empty_every) CHECK(st.empty_in > 100 && st.frames_out - st.frames_in >= 6 * st.empty_in + 768 - 48, "empty %d, out %d, in %d", st.empty_in, st.frames_out, st.frames_in);
}

static void stop_fades(void) {
    reset(); memset(&c, 0, sizeof c); c.stop_after = 60;
    uac_stats st;
    int r = run(WANTED, &st);
    CHECK(r == -ECANCELED, "%d", r);
    CHECK(u.alive == 0, "%d", u.alive);
    CHECK(st.frames_in < WANTED, "went to the end");
    CHECK(u.played[(u.out_frames - 1) % HISTORY] == 0, "cut, not faded");
}

static void every_failure_is_said_and_leaves_nothing(void) {
    reset(); memset(&c, 0, sizeof c);
    uac_stats st;
    run(12000, &st);
    int calls = u.calls;
    for (int k = 1; k <= calls; k++) {
        reset(); u.fail_call = k; u.fail_errno = EIO;
        int r = run(12000, &st);
        CHECK(u.alive == 0, "call %d: %d left", k, u.alive);
        /* one that only takes back what is being let go of may fail after the work was done */
        CHECK(r == -EIO || (r == 0 && u.failed_late), "call %d of %d: %d", k, calls, r);
    }
    for (int k = 1; k <= 128; k++) {
        reset(); u.fail_alloc = k;
        int r = run(12000, &st);
        CHECK(r == -ENOMEM && u.alive == 0 && u.calls == 0, "allocation %d: %d, %d left, %d calls", k, r, u.alive, u.calls);
    }
}

static void gaps_are_counted(void) {
    reset(); memset(&c, 0, sizeof c); u.stall_at = 80;
    uac_stats st;
    int r = run(WANTED, &st);
    CHECK(r == 0, "%d", r);
    CHECK(st.gaps_in == 1, "in %d", st.gaps_in);
    CHECK(st.gaps_out == 1, "out %d", st.gaps_out);
    CHECK(st.lost >= 48 * 40 && st.lost <= 48 * 85, "lost %d", st.lost);
    reset(); u.bad_at = 70;
    run(WANTED, &st);
    CHECK(st.bad_in == 1, "%d", st.bad_in);
}

/* as the Chuwi's controller does: 1 ms in 16 never comes, and no packet is marked */
static void what_is_lost_is_counted_and_playing_goes_on(void) {
    reset(); memset(&c, 0, sizeof c); u.lose_every = 16;
    uac_stats st;
    int r = run(WANTED, &st);
    CHECK(r == 0 && st.bad_in == 0 && st.gaps_in == 0, "%d, bad %d, gaps %d", r, st.bad_in, st.gaps_in);
    int64_t all = st.frames_in / 15;
    CHECK(st.lost > all * 9 / 10 && st.lost < all * 11 / 10, "lost %d of %d", st.lost, st.frames_in);
    CHECK(st.gaps_out == 0 && u.dry == 0, "played out %d times, %d dry", st.gaps_out, u.dry);
    reset(); u.lose_out = 1;
    r = run(WANTED, &st);
    CHECK(r == UAC_OUTPUT_STUCK && u.alive == 0, "%d", r);
}

static void unplugged_and_silent(void) {
    uac_stats st;
    reset(); memset(&c, 0, sizeof c); u.unplug_at = 50;
    int r = run(WANTED, &st);
    CHECK(r == -ENODEV && u.alive == 0, "%d %d", r, u.alive);
    reset(); u.mute = 1;
    r = run(WANTED, &st);
    CHECK(r == -ETIMEDOUT && u.alive == 0 && st.frames_in == 0, "%d %d", r, u.alive);
}

static void listening_gives_the_input(void) {
    uac_stats st;
    reset(); memset(&c, 0, sizeof c); c.next = -1; c.end_after = 120;
    int r = run(0, &st);
    CHECK(r == 0 && c.chunks == 120 && !c.wrong && u.alive == 0, "%d chunks %d wrong %d", r, c.chunks, c.wrong);
    CHECK(st.frames_in >= UAC_LEAD + 120 * UAC_CHUNK, "%d", st.frames_in);
    for (int i = 0; i < HISTORY; i++) CHECK(u.played[i] == 0, "something was played at %d", i);
    reset(); memset(&c, 0, sizeof c); c.next = -1; c.end_after = 120; c.fail_at = 3;
    r = run(0, &st);
    CHECK(r == UAC_CLIENT_FAILED && u.alive == 0, "%d", r);
}

static void driver_comes_back(void) {
    reset();
    CHECK(uac_reattach(7, 1) == 0 && u.connected == 1, "%d", u.connected);
    reset(); u.fail_call = 1; u.fail_errno = EBUSY;
    CHECK(uac_reattach(7, 1) == -EBUSY, "not said");
}

int main(void) {
    for (int i = 0; i < ND; i++) dry[i] = (float)((i * 37 % 101) - 50) / 250.0f;
    comes_back(0);
    comes_back(5);
    stop_fades();
    every_failure_is_said_and_leaves_nothing();
    gaps_are_counted();
    what_is_lost_is_counted_and_playing_goes_on();
    unplugged_and_silent();
    listening_gives_the_input();
    driver_comes_back();
    puts("uac: all passed");
    return 0;
}
