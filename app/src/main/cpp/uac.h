/* The HX Stomp's USB audio read and written through usbfs, with no sound driver of the system's: eight channels each way,
 * 24 bits in places of 4 bytes, 48 kHz, one packet each 125 us on OUT 0x03 and IN 0x83. The interfaces are claimed and set
 * by the caller (UsbReamp.kt), the recording one before the playback one; here only the packets go. */
#ifndef HXPAD_UAC_H
#define HXPAD_UAC_H

enum {
    UAC_CHANNELS = 8,
    UAC_RATE = 48000,
    UAC_LEAD = UAC_RATE / 5,        /* silence played, and recording thrown away, before the signal */
    UAC_CHUNK = 480,                /* what listening is told at a time: 10 ms */
    UAC_CLIENT_FAILED = -10000,     /* the caller's own callback failed */
    UAC_OUTPUT_STUCK = -10001,      /* the system takes what is to be played and none of it leaves: only plugging in again helps */
};

typedef struct {
    void *ctx;
    /* asked as it goes; not 0: fade out and end with -ECANCELED */
    int (*stopped)(void *ctx);
    /* listening only: channels 5 and 6, UAC_CHUNK samples of each; 1 goes on, 0 ends, under 0 is a failure */
    int (*heard)(void *ctx, const float *five, const float *six);
} uac_client;

/* gaps: times the system had nothing left to record into, or to play: the sound has a hole there, and no packet says so.
 * lost: samples the unit recorded in the time this took that never came, which no packet says either */
typedef struct { int packets_in, bad_in, empty_in, frames_in, frames_out, bad_out, gaps_in, gaps_out, lost; } uac_stats;

/* With wanted > 0: plays dry (nd samples) on channels 5 and 6 and keeps wanted samples of channels 1 and 2 in left and right.
 * With wanted 0: plays nothing but silence and tells channels 5 and 6 to heard. 0 when done, else a negative errno. All it
 * allocates is freed before it returns, whatever happens. */
int uac_stream(int fd, const float *dry, int nd, float *left, float *right, int wanted, const uac_client *client, uac_stats *stats);

/* Hands an interface back to the system's driver. */
int uac_reattach(int fd, int interface);

#endif
