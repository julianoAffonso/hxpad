#include "uac.h"

#include <errno.h>
#include <linux/usbdevice_fs.h>
#include <math.h>
#include <poll.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>

/* the system's calls, which the test on a computer stands in for (app/src/test/cpp) */
#ifndef UAC_IOCTL
#define UAC_IOCTL ioctl
#define UAC_POLL poll
#define UAC_CLOCK clock_gettime
#define UAC_SLEEP nanosleep
#endif

enum {
    FRAME = UAC_CHANNELS * 4,
    MAX_PACKET = 224,
    NOMINAL = 6,                /* samples in a packet at 48 kHz */
    /* Short requests and many of them. A tablet's USB controller (MUSB in the Chuwi Hi10 XPro, measured on 31 December 2026) lost
     * 4 to 11 % of the sound with 12 requests of 4 ms, and 0.5 to 2 % with these. */
    PACKETS = 8,                /* in one request: 1 ms */
    REQUESTS = 32,              /* each way: 32 ms of recording with the system */
    PRIMED = REQUESTS / 2,      /* playback kept queued ahead */
    FADE = 480,                 /* 10 ms */
    FADED = 4800,               /* samples after a stop, for the fade to be out before the sound is let go */
    SILENT_MS = 2000,
    STUCK_MS = 500,             /* the recording goes on and nothing played has left: the output is stuck */
};

typedef struct { struct usbdevfs_urb *u; uint8_t *bytes; int busy, out; } Request;

static int64_t now_ms(void) {
    struct timespec t = { 0, 0 };
    UAC_CLOCK(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

/* 0 or more, or -errno */
static int call(int fd, unsigned long what, void *arg) {
    int r;
    do r = UAC_IOCTL(fd, what, arg); while (r < 0 && errno == EINTR);
    return r < 0 ? -errno : r;
}

static int submit(int fd, Request *x) {
    int r = call(fd, USBDEVFS_SUBMITURB, x->u);
    if (r < 0) return r;
    x->busy = 1;
    return 0;
}

static int reap(int fd, Request **done) {
    struct usbdevfs_urb *u = NULL;
    int r = call(fd, USBDEVFS_REAPURBNDELAY, &u);
    if (r < 0) return r;
    *done = u->usercontext;
    (*done)->busy = 0;
    return 0;
}

typedef struct { const float *dry; int nd, wanted, fade; int64_t sent; } Playing;

/* what is played next, size[p] samples in each packet, into a request that is free */
static int play(int fd, Request *q, const int *size, Playing *g) {
    int off = 0;
    for (int p = 0; p < PACKETS; p++) {
        int32_t *s = (int32_t *)(q->bytes + off);
        memset(s, 0, size[p] * FRAME);
        for (int f = 0; f < size[p]; f++, g->sent++) {
            int64_t at = g->sent - UAC_LEAD;
            float v = g->wanted > 0 && at >= 0 && at < g->nd ? g->dry[at] : 0;
            if (g->fade >= 0) { v *= g->fade < FADE ? 1 - g->fade / (float)FADE : 0; g->fade++; }
            if (v > 0.99f) v = 0.99f;
            if (v < -0.99f) v = -0.99f;
            int32_t w = (int32_t)lrintf(v * 8388607.0f) * 256;
            s[f * UAC_CHANNELS + 4] = w;
            s[f * UAC_CHANNELS + 5] = w;
        }
        q->u->iso_frame_desc[p].length = size[p] * FRAME;
        q->u->iso_frame_desc[p].actual_length = 0;
        q->u->iso_frame_desc[p].status = 0;
        off += size[p] * FRAME;
    }
    q->u->buffer_length = off;
    return submit(fd, q);
}

int uac_reattach(int fd, int interface) {
    struct usbdevfs_ioctl c = { .ifno = interface, .ioctl_code = USBDEVFS_CONNECT, .data = NULL };
    return call(fd, USBDEVFS_IOCTL, &c);
}

int uac_stream(int fd, const float *dry, int nd, float *left, float *right, int wanted, const uac_client *client, uac_stats *stats) {
    Request all[2 * REQUESTS];
    Request *in = all, *out = all + REQUESTS;
    float five[UAC_CHUNK], six[UAC_CHUNK];
    uac_stats st;
    int err = 0, done = 0, held = 0, played = 0;
    int usual[PACKETS];
    Playing g = { dry, nd, wanted, -1, 0 };
    int64_t got = 0, start = now_ms(), last = start, first = -1, before = 0;
    int64_t longest = 1500 + ((int64_t)wanted + UAC_LEAD) * 1100 / UAC_RATE;

    for (int p = 0; p < PACKETS; p++) usual[p] = NOMINAL;
    memset(all, 0, sizeof all);
    memset(&st, 0, sizeof st);
    for (int i = 0; i < 2 * REQUESTS && !err; i++) {
        Request *x = &all[i];
        x->out = i >= REQUESTS;
        x->u = calloc(1, sizeof(struct usbdevfs_urb) + PACKETS * sizeof(struct usbdevfs_iso_packet_desc));
        x->bytes = calloc(PACKETS, MAX_PACKET);
        if (!x->u || !x->bytes) { err = -ENOMEM; break; }
        x->u->type = USBDEVFS_URB_TYPE_ISO;
        x->u->flags = USBDEVFS_URB_ISO_ASAP;
        x->u->endpoint = x->out ? 0x03 : 0x83;
        x->u->buffer = x->bytes;
        x->u->number_of_packets = PACKETS;
        x->u->usercontext = x;
        int length = x->out ? NOMINAL * FRAME : MAX_PACKET;
        for (int p = 0; p < PACKETS; p++) x->u->iso_frame_desc[p].length = length;
        x->u->buffer_length = length * PACKETS;
    }
    for (int i = 0; i < REQUESTS && !err; i++) err = submit(fd, &in[i]);
    for (int i = 0; i < PRIMED && !err; i++) { err = submit(fd, &out[i]); if (!err) g.sent += NOMINAL * PACKETS; }

    while (!err && !done) {
        if (wanted > 0 && now_ms() - start > longest) { err = -ETIME; break; }
        struct pollfd ready = { fd, POLLOUT, 0 };
        UAC_POLL(&ready, 1, 100);

        /* all that is done is taken at once: with nothing left to the system, it went without */
        Request *turn[2 * REQUESTS];
        int count = 0, ins = 0, outs = 0, queued = 0;
        for (int i = 0; i < REQUESTS; i++) queued += out[i].busy;
        while (count < 2 * REQUESTS) {
            Request *x = NULL;
            int r = reap(fd, &x);
            if (r == -EAGAIN) break;
            if (r < 0) { err = r; break; }
            turn[count++] = x;
            if (x->out) {
                outs++; played++;
                for (int p = 0; p < PACKETS; p++) if (x->u->iso_frame_desc[p].status) st.bad_out++;
            } else ins++;
        }
        if (err) break;
        if (!count) { if (now_ms() - last > SILENT_MS) err = -ETIMEDOUT; continue; }
        last = now_ms();
        if (ins == REQUESTS) st.gaps_in++;
        if (queued && outs == queued && (wanted == 0 || g.sent < (int64_t)nd + UAC_LEAD)) st.gaps_out++;
        if (wanted > 0 && !played && last - start > STUCK_MS) { err = UAC_OUTPUT_STUCK; break; }
        if (g.fade < 0 && client->stopped(client->ctx)) g.fade = 0;

        for (int t = 0; t < count && !err && !done; t++) {
            Request *x = turn[t];
            if (x->out) continue;
            int size[PACKETS];
            for (int p = 0; p < PACKETS && !err && !done; p++) {
                struct usbdevfs_iso_packet_desc *d = &x->u->iso_frame_desc[p];
                int n = d->status || d->actual_length > MAX_PACKET ? 0 : (int)(d->actual_length / FRAME);
                st.packets_in++;
                if (d->status) st.bad_in++; else if (!n) st.empty_in++;
                /* the unit's clock leads: as many are played as came, and the usual number when none did */
                size[p] = n ? n : NOMINAL;
                const int32_t *s = (const int32_t *)(x->bytes + p * MAX_PACKET);
                for (int f = 0; f < n && !err && !done; f++, got++) {
                    int64_t at = got - UAC_LEAD;
                    if (at < 0) continue;
                    if (wanted > 0) {
                        if (at < wanted) { left[at] = s[f * UAC_CHANNELS] / 2147483648.0f; right[at] = s[f * UAC_CHANNELS + 1] / 2147483648.0f; }
                        if (at + 1 >= wanted) done = 1;
                    } else if (g.fade < 0) {
                        five[held] = s[f * UAC_CHANNELS + 4] / 2147483648.0f;
                        six[held] = s[f * UAC_CHANNELS + 5] / 2147483648.0f;
                        if (++held < UAC_CHUNK) continue;
                        held = 0;
                        int more = client->heard(client->ctx, five, six);
                        if (more < 0) err = more; else if (!more) done = 1;
                    }
                }
            }
            if (err || done) break;

            Request *q = NULL;
            for (int i = 0; i < REQUESTS && !q; i++) if (!out[i].busy) q = &out[i];
            if (q && (err = play(fd, q, size, &g))) break;
            for (int p = 0; p < PACKETS; p++) {
                x->u->iso_frame_desc[p].length = MAX_PACKET;
                x->u->iso_frame_desc[p].actual_length = 0;
                x->u->iso_frame_desc[p].status = 0;
            }
            err = submit(fd, x);
            if (!err && g.fade > FADED) err = -ECANCELED;
        }
        /* recording that was lost on the way asked for no playback: without this the queue runs dry for good */
        int waiting = 0;
        for (int i = 0; i < REQUESTS; i++) waiting += out[i].busy;
        for (int i = 0; i < REQUESTS && waiting < PRIMED && !err && !done; i++) if (!out[i].busy) { err = play(fd, &out[i], usual, &g); waiting++; }
        /* the unit records 48 samples a millisecond: what is not here by the clock was lost */
        if (first < 0) { first = last; before = got; }
        int64_t missing = (last - first) * (UAC_RATE / 1000) - (got - before);
        st.lost = missing > 0 ? (int)missing : 0;
    }

    /* every request is taken back before its memory goes */
    for (int i = 0; i < 2 * REQUESTS; i++) if (all[i].busy) call(fd, USBDEVFS_DISCARDURB, all[i].u);
    int64_t until = now_ms() + 1000;
    for (;;) {
        int waiting = 0;
        for (int i = 0; i < 2 * REQUESTS; i++) waiting += all[i].busy;
        if (!waiting || now_ms() >= until) break;
        Request *x = NULL;
        int r = reap(fd, &x);
        if (r == -EAGAIN) { struct timespec nap = { 0, 2000000 }; UAC_SLEEP(&nap, NULL); }
        else if (r < 0) break;
    }
    /* usbfs writes to these only while a request is reaped, and none is after this: the connection is closed by the caller.
     * So nothing is kept, not even for one that never came back. */
    for (int i = 0; i < 2 * REQUESTS; i++) { free(all[i].u); free(all[i].bytes); }

    st.frames_in = (int)got;
    st.frames_out = (int)g.sent;
    if (stats) *stats = st;
    return err;
}
