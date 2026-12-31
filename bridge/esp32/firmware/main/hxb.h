// HXpad bridge on an ESP32: the HX Stomp's two bulk endpoints over TLS, and nothing else. The wire format is core/.../Bridge.kt.
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include "esp_err.h"

#define HXB_VENDOR      0x0E41
#define HXB_PRODUCT     0x4246
#ifndef HXB_PORT                    // the tests on a computer (../host) use another, so a bridge running there is left alone
#define HXB_PORT        4246        // the unit's USB product id, as a decimal
#endif
#ifndef HXB_BIND
#define HXB_BIND        INADDR_ANY
#endif
#define HXB_WIRE_VERSION 1
#define HXB_TRANSFER    512         // the IN transfer size, and the "mtu" the app is told (UsbLink.mtu on a computer)
#define HXB_NONCE       32
#define HXB_MAX_SEND    640
#define HXB_MAX_FRAME   4096        // the protocol allows 65535; the unit's transfers are 512 at most
#define HXB_MAX_UNPROVED 1024       // BridgeWire.MAX_UNPROVED: the most a frame holds before the code is proved
// What ABOUT says. Not a number with dots on purpose: the app compares it with the computer's Bridge releases and would offer
// an update to an older one (BridgeVersion.newer); this one it leaves alone.
#define HXB_ABOUT       "ESP32.1"

// ---- frame types (BridgeWire in Bridge.kt)
enum {
    F_HELLO = 0x01, F_CHALLENGE = 0x02, F_PROOF = 0x03, F_READY = 0x04, F_REFUSED = 0x05,
    F_OUT = 0x10, F_IN = 0x11, F_PING = 0x12, F_PONG = 0x13, F_CLOSE = 0x14, F_GONE = 0x15,
    F_ABOUT = 0x16,
};
enum { NO_VERSION = 1, NO_CODE = 2, NO_BUSY = 3, NO_UNIT = 4 };

#define PING_MS    1000
#define SILENCE_MS 6000

// ---- pairing.c: the code, kept in NVS
esp_err_t pairing_init(void);                       // loads the code, makes one the first time
const char *pairing_symbols(void);                  // 25 characters, no dashes
void pairing_text(char out[30]);                    // as the app shows it: five groups of five
void pairing_id(char out[13]);                      // 12 hex digits: safe to announce
// HMAC-SHA-256 keyed by the code, as PairingCode.proof in Bridge.kt
bool pairing_proof(bool server, const uint8_t client_nonce[HXB_NONCE], const uint8_t server_nonce[HXB_NONCE],
                   const uint8_t fingerprint[32], uint8_t out[32]);
bool pairing_selftest(void);                        // the proof for a fixed code, against the value the app's tests fix
bool pairing_same(const uint8_t *a, const uint8_t *b, size_t n);    // in constant time

// ---- tls_identity.c: a key and a self-signed certificate, new at each start
typedef struct mbedtls_ssl_config mbedtls_ssl_config;
esp_err_t tls_identity_init(void);
void tls_identity_apply(mbedtls_ssl_config *conf);
const uint8_t *tls_identity_fingerprint(void);      // SHA-256 of the certificate's DER

// ---- wire.c: frames over a TLS session
typedef struct mbedtls_ssl_context mbedtls_ssl_context;
typedef struct { uint8_t type; uint16_t len; uint8_t data[HXB_MAX_FRAME]; } hxb_frame_t;
typedef struct { uint8_t hdr[3]; size_t have; size_t need; size_t skip; bool in_body; } hxb_reader_t;
// 1: a whole frame is in *f; 0: not yet (the socket's receive timeout passed); -1: the connection is gone, or a frame longer
// than it may be: over max before the proof, an OUT over HXB_MAX_FRAME after it. Another long frame after the proof is read
// and dropped, as a frame of a type this end does not know is passed over.
int wire_poll(mbedtls_ssl_context *ssl, hxb_reader_t *r, hxb_frame_t *f, size_t max);
// 0: sent; -1: the connection is gone, or took nothing for SILENCE_MS
int wire_send(mbedtls_ssl_context *ssl, uint8_t type, const uint8_t *data, size_t len);

// ---- usb_link.c: the unit, as the host side of the two bulk endpoints
typedef struct { uint16_t len; uint8_t data[512]; } hxb_in_t;
esp_err_t usb_link_start(void);
bool usb_link_ready(void);                          // the unit is attached and its interface 0 is claimed
int usb_link_mtu(void);                             // the IN transfer size, 512 as on a computer (the packets are 64 bytes at full speed)
bool usb_link_pop(hxb_in_t *item);                  // the next IN transfer, if one has come
bool usb_link_overflowed(void);                     // IN transfers came faster than the network took them
void usb_link_flush(void);
// One OUT transfer; blocks until it is done. A unit whose USB stopped can hold it for seconds: still(ctx) is then called again
// and again, on the caller's task, for it to go on saying that it is there.
esp_err_t usb_link_write(const uint8_t *data, size_t len, void (*still)(void *ctx), void *ctx);
const char *usb_link_why(void);                     // what the last failure was, for the app

// ---- bridge.c: the server
esp_err_t bridge_start(void);
bool bridge_connected(void);

// ---- diag.c: the first step, on the serial port: did the unit enumerate, did it answer (a build of its own, HXB_DIAG)
void diag_run(void);
size_t diag_packet(uint8_t out[36], uint8_t flags, uint8_t seq, uint16_t mtu);
bool diag_answered(const uint8_t *in, size_t len);

// ---- wifi.c
esp_err_t wifi_start(void);
bool wifi_has_ip(void);
bool wifi_setup_mode(void);
void wifi_forget_and_restart(void);

// ---- led.c: one LED, one button
typedef enum { LED_SETUP, LED_NO_WIFI, LED_NO_UNIT, LED_READY, LED_IN_USE } hxb_state_t;
void led_start(void);
void led_set(hxb_state_t s);
