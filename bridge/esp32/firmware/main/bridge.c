#include "hxb.h"
#include <errno.h>
#include <string.h>
#include "esp_log.h"
#include "esp_system.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "lwip/sockets.h"
#include "mbedtls/net_sockets.h"
#include "mbedtls/ssl.h"
#include "psa/crypto.h"

// The server side of Bridge.kt / BridgeServer.kt, on the board: TLS, the pairing proof, then the two bulk endpoints carried
// frame by frame. Nothing here reads what the frames hold.
static const char *TAG = "bridge";
#define MAX_UNPROVED 4          // a handshake takes some 40 KB, which the PSRAM holds (BridgeServer.kt lets 8 in)
#define PROOF_MS 10000          // how long a connection has, from its start, to prove the code: as proofMs in BridgeServer.kt
#define POLL_MS 5               // how long a read waits before the loop looks at what the unit has said

static SemaphoreHandle_t lock;
static volatile bool busy;
static volatile int64_t busy_heard_ms;
static volatile bool busy_drop;
static int unproved;
static char busy_who[96];

static int64_t now_ms(void) { return esp_timer_get_time() / 1000; }
bool bridge_connected(void) { return busy; }

static void refuse(mbedtls_ssl_context *ssl, uint8_t why, const char *said)
{
    uint8_t b[1 + 160];
    size_t n = strlen(said); if (n > 160) n = 160;
    b[0] = why; memcpy(b + 1, said, n);
    wire_send(ssl, F_REFUSED, b, 1 + n);
}

// The socket under the TLS session. Until the proof it has a time of its own to end: a socket's receive timeout starts again
// with every byte, and mbedTLS asks for a record's next byte by itself, so only here is there a look between two of them.
typedef struct { mbedtls_net_context net; int64_t until; } link_t;       // until: 0 once the code is proved
static bool late(const link_t *l) { return l->until && now_ms() > l->until; }
static int link_recv(void *ctx, unsigned char *buf, size_t len) { link_t *l = ctx; return late(l) ? MBEDTLS_ERR_NET_RECV_FAILED : mbedtls_net_recv(&l->net, buf, len); }
static int link_send(void *ctx, const unsigned char *buf, size_t len) { link_t *l = ctx; return late(l) ? MBEDTLS_ERR_NET_SEND_FAILED : mbedtls_net_send(&l->net, buf, len); }

static void set_timeout(int fd, int ms)
{
    struct timeval tv = { .tv_sec = ms / 1000, .tv_usec = (ms % 1000) * 1000 };
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof tv);
}

// GONE, in the words BridgeServer.kt says it
static void gone(mbedtls_ssl_context *ssl)
{
    char said[160];
    snprintf(said, sizeof said, "the unit left the bridge's USB (%s)", usb_link_why());
    wire_send(ssl, F_GONE, (const uint8_t *)said, strlen(said));
}

// PING, a second after the last one
static int ping(mbedtls_ssl_context *ssl)
{
    uint8_t p[8]; int64_t us = esp_timer_get_time();
    for (int i = 0; i < 8; i++) p[i] = us >> (56 - 8 * i);
    return wire_send(ssl, F_PING, p, 8);
}

// While a write to the unit is held up nothing else of the session runs: the app is still told that the bridge is there, or it
// would give up before it could be told what happened to the unit.
typedef struct { mbedtls_ssl_context *ssl; int64_t *last_sent; } held_t;
static void still(void *ctx)
{
    held_t *h = ctx;
    int64_t t = now_ms();
    busy_heard_ms = t;                  // this client is waiting for us, not gone silent
    if (t - *h->last_sent >= PING_MS) { *h->last_sent = t; ping(h->ssl); }
}

// the bridge's frames, once the client has proved the code
static void pump(mbedtls_ssl_context *ssl, int fd, hxb_frame_t *f, hxb_reader_t *rd, const char *who)
{
    int64_t started = now_ms(), last_sent = started, last_heard = started;
    uint32_t frames = 0;
    const char *ended = "left";
    set_timeout(fd, POLL_MS);
    for (;;) {
        int r = wire_poll(ssl, rd, f, HXB_MAX_FRAME);
        if (r < 0) { ended = "the connection dropped"; break; }
        int64_t t = now_ms();
        if (r == 1) {
            last_heard = t; busy_heard_ms = t;
            if (f->type == F_OUT) {
                held_t h = { ssl, &last_sent };
                esp_err_t e = usb_link_write(f->data, f->len, still, &h);
                last_heard = busy_heard_ms = now_ms();          // what the app sent meanwhile is still to be read
                if (e != ESP_OK) {
                    gone(ssl);
                    ended = "the unit went away"; break;
                }
                frames++;
            } else if (f->type == F_PING) { if (wire_send(ssl, F_PONG, f->data, f->len) < 0) { ended = "the connection dropped"; break; } }
            else if (f->type == F_CLOSE) break;
        }
        hxb_in_t it;
        while (usb_link_pop(&it)) { if (wire_send(ssl, F_IN, it.data, it.len) < 0) { ended = "the connection dropped"; goto done; } last_sent = now_ms(); frames++; }
        if (usb_link_overflowed()) { wire_send(ssl, F_CLOSE, (const uint8_t *)"the bridge could not keep up", 28); ended = "the network was too slow for the unit"; break; }
        if (!usb_link_ready()) { gone(ssl); ended = "the unit went away"; break; }
        t = now_ms();
        if (t - last_sent >= PING_MS) {
            if (ping(ssl) < 0) { ended = "the connection dropped"; break; }
            last_sent = t;
        }
        if (t - last_heard > SILENCE_MS) { ended = "went silent"; break; }
        if (busy_drop) { ended = "another device took its place"; break; }
    }
done:
    ESP_LOGI(TAG, "disconnected: %s %s after %d s, %u transfers (heap free %u, lowest %u)", who, ended, (int)((now_ms() - started) / 1000), (unsigned)frames,
             (unsigned)esp_get_free_heap_size(), (unsigned)esp_get_minimum_free_heap_size());
}

static void serve(int fd, const char *from)
{
    mbedtls_ssl_config conf; mbedtls_ssl_context ssl; link_t link = { .until = now_ms() + PROOF_MS };
    mbedtls_ssl_config_init(&conf); mbedtls_ssl_init(&ssl); mbedtls_net_init(&link.net); link.net.fd = fd;
    hxb_frame_t *f = malloc(sizeof *f);
    hxb_reader_t rd = {0};
    bool counted = true, mine = false;
    if (!f) goto out;
    if (mbedtls_ssl_config_defaults(&conf, MBEDTLS_SSL_IS_SERVER, MBEDTLS_SSL_TRANSPORT_STREAM, MBEDTLS_SSL_PRESET_DEFAULT) != 0) goto out;
    mbedtls_ssl_conf_min_tls_version(&conf, MBEDTLS_SSL_VERSION_TLS1_2);
    tls_identity_apply(&conf);
    if (mbedtls_ssl_setup(&ssl, &conf) != 0) goto out;
    mbedtls_ssl_set_bio(&ssl, &link, link_send, link_recv, NULL);
    int one = 1; setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof one);
    setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &one, sizeof one);
    set_timeout(fd, 500);                       // the handshake and the proof look at their time this often: see link_t
    int rc;
    while ((rc = mbedtls_ssl_handshake(&ssl)) != 0) if (rc != MBEDTLS_ERR_SSL_WANT_READ && rc != MBEDTLS_ERR_SSL_WANT_WRITE) goto out;

    int p;
    while ((p = wire_poll(&ssl, &rd, f, HXB_MAX_UNPROVED)) == 0) { }         // ends: past its time the socket fails
    if (p < 0 || f->type != F_HELLO || f->len < 1 + HXB_NONCE) goto out;
    // 2 (install a firmware) and 3 (update the bridge) are refused here too: this bridge does neither. The app reads the
    // number out of this sentence (BridgeWire.versionSaid): keep it word for word.
    if (f->data[0] != HXB_WIRE_VERSION) { ESP_LOGW(TAG, "refused %s: it asks for protocol %d", from, f->data[0]); refuse(&ssl, NO_VERSION, "this bridge speaks version 1 of the protocol: update the bridge or the app"); goto out; }
    uint8_t theirs[HXB_NONCE], mine_n[HXB_NONCE], expect[32], reply[1 + HXB_NONCE + 32];
    memcpy(theirs, f->data + 1, HXB_NONCE);
    char name[41] = {0};
    size_t nl = f->len - 1 - HXB_NONCE; if (nl > 40) nl = 40;
    for (size_t i = 0; i < nl; i++) { uint8_t c = f->data[1 + HXB_NONCE + i]; name[i] = (c >= ' ' && c != 0x7f) ? c : '?'; }
    if (!name[0]) strcpy(name, "a device");
    char who[96]; snprintf(who, sizeof who, "%s (%s)", name, from);
    if (psa_generate_random(mine_n, sizeof mine_n) != PSA_SUCCESS) goto out;
    reply[0] = HXB_WIRE_VERSION; memcpy(reply + 1, mine_n, HXB_NONCE);
    if (!pairing_proof(true, theirs, mine_n, tls_identity_fingerprint(), reply + 1 + HXB_NONCE)) goto out;
    if (wire_send(&ssl, F_CHALLENGE, reply, sizeof reply) < 0) goto out;
    while ((p = wire_poll(&ssl, &rd, f, HXB_MAX_UNPROVED)) == 0) { }
    if (p < 0) goto out;
    if (f->type != F_PROOF || f->len != 32 || !pairing_proof(false, theirs, mine_n, tls_identity_fingerprint(), expect) || !pairing_same(f->data, expect, 32)) {
        ESP_LOGW(TAG, "refused %s: wrong pairing code", from);
        refuse(&ssl, NO_CODE, "the pairing code is not this bridge's");
        goto out;
    }
    xSemaphoreTake(lock, portMAX_DELAY);
    unproved--; counted = false;
    link.until = 0;
    if (busy && now_ms() - busy_heard_ms > 2 * PING_MS + 500) {       // one that went silent is taken for gone
        busy_drop = true;
        xSemaphoreGive(lock);
        for (int i = 0; i < 30 && busy; i++) vTaskDelay(pdMS_TO_TICKS(100));
        xSemaphoreTake(lock, portMAX_DELAY);
    }
    bool taken = busy;
    if (!taken) { busy = true; busy_drop = false; busy_heard_ms = now_ms(); mine = true; snprintf(busy_who, sizeof busy_who, "%s", who); }
    char other[sizeof busy_who]; memcpy(other, busy_who, sizeof other);
    xSemaphoreGive(lock);
    if (taken) {
        char said[160];
        snprintf(said, sizeof said, "another device is using the bridge: %s", other);
        ESP_LOGW(TAG, "refused %s: %s is connected", who, other);
        refuse(&ssl, NO_BUSY, said);
        goto out;
    }
    if (!usb_link_ready()) {
        ESP_LOGW(TAG, "refused %s: %s", who, usb_link_why());
        refuse(&ssl, NO_UNIT, usb_link_why());
        goto out;
    }
    usb_link_flush();
    uint8_t m[2] = { usb_link_mtu() >> 8, usb_link_mtu() & 0xFF };
    if (wire_send(&ssl, F_READY, m, 2) < 0) goto out;
    if (wire_send(&ssl, F_ABOUT, (const uint8_t *)HXB_ABOUT, strlen(HXB_ABOUT)) < 0) goto out;
    busy_heard_ms = now_ms();
    ESP_LOGI(TAG, "connected: %s", who);
    pump(&ssl, fd, f, &rd, who);
out:
    if (counted) { xSemaphoreTake(lock, portMAX_DELAY); unproved--; xSemaphoreGive(lock); }
    if (mine) { xSemaphoreTake(lock, portMAX_DELAY); busy = false; xSemaphoreGive(lock); }
    mbedtls_ssl_close_notify(&ssl);
    mbedtls_ssl_free(&ssl); mbedtls_ssl_config_free(&conf);
    close(fd);
    free(f);
}

typedef struct { int fd; char from[16]; } job_t;
static void serve_task(void *arg)
{
    job_t j = *(job_t *)arg; free(arg);
    serve(j.fd, j.from);
    vTaskDelete(NULL);
}

static void accept_task(void *arg)
{
    int ls = socket(AF_INET, SOCK_STREAM, IPPROTO_IP);
    int one = 1; setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
    struct sockaddr_in a = { .sin_family = AF_INET, .sin_port = htons(HXB_PORT), .sin_addr.s_addr = htonl(HXB_BIND) };
    if (bind(ls, (struct sockaddr *)&a, sizeof a) != 0 || listen(ls, 2) != 0) { ESP_LOGE(TAG, "cannot listen on %d", HXB_PORT); vTaskDelete(NULL); }
    ESP_LOGI(TAG, "listening on port %d", HXB_PORT);
    for (;;) {
        struct sockaddr_in c; socklen_t cl = sizeof c;
        int fd = accept(ls, (struct sockaddr *)&c, &cl);
        if (fd < 0) { vTaskDelay(pdMS_TO_TICKS(100)); continue; }
        xSemaphoreTake(lock, portMAX_DELAY);
        bool room = unproved < MAX_UNPROVED;
        if (room) unproved++;
        xSemaphoreGive(lock);
        job_t *j = room ? malloc(sizeof *j) : NULL;
        if (!j) { if (room) { xSemaphoreTake(lock, portMAX_DELAY); unproved--; xSemaphoreGive(lock); } close(fd); continue; }
        j->fd = fd;
        inet_ntoa_r(c.sin_addr, j->from, sizeof j->from);
        if (xTaskCreate(serve_task, "hx_client", 12288, j, 5, NULL) != pdPASS) { xSemaphoreTake(lock, portMAX_DELAY); unproved--; xSemaphoreGive(lock); close(fd); free(j); }
    }
}

esp_err_t bridge_start(void)
{
    lock = xSemaphoreCreateMutex();
    xTaskCreate(accept_task, "hx_accept", 4096, NULL, 5, NULL);
    return ESP_OK;
}
