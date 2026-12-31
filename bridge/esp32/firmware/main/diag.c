#include "hxb.h"
#include <string.h>
#include "esp_log.h"
#include "esp_system.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"

// Step 1: does the HX Stomp work on this board's full speed port? A yes or a no on the serial port, with no Wi-Fi and no app.
// The first exchange is the one a session of the app begins with (core/.../Wire.kt, Streams.kt): a stream's SYN to the unit's
// editor, which the unit answers with its own. The stream is closed at once (FIN). Nothing is read from the unit's presets and
// nothing is written to them. ../host checks these bytes against the app's own.
static const char *TAG = "diag";
#define LOCAL  0x1000       // Session.kt's editor channel
#define REMOTE 0x03ED
#define SYN    0x01
#define FIN    0x02
#define BEATS  0x20

static void word(uint8_t *p, uint32_t w) { p[0] = w; p[1] = w >> 8; p[2] = w >> 16; p[3] = w >> 24; }

size_t diag_packet(uint8_t out[36], uint8_t flags, uint8_t seq, uint16_t mtu)
{
    bool syn = flags & SYN;
    size_t body = syn ? 12 : 8, o = 8;
    word(out, ((uint32_t)(syn ? 2 : 1) << 28) | (2u << 26) | body);
    word(out + 4, LOCAL | ((uint32_t)(REMOTE & 0x3FF) << 16));
    if (syn) { word(out + o, (uint32_t)mtu << 16); o += 4; }
    word(out + o, ((uint32_t)flags << 24) | ((uint32_t)seq << 8));
    word(out + o + 4, 0x1000);                 // the receive window announced
    return 8 + body;
}

// whether this IN transfer holds the unit's SYN for our stream
bool diag_answered(const uint8_t *in, size_t len)
{
    for (size_t off = 0; off + 8 <= len; ) {
        uint32_t w0 = in[off] | in[off + 1] << 8 | in[off + 2] << 16 | (uint32_t)in[off + 3] << 24;
        uint16_t src = in[off + 4] | in[off + 5] << 8, dst = in[off + 6] | in[off + 7] << 8;
        size_t n = w0 & 0xFFFF;
        if (off + 8 + n > len) return false;
        if (w0 >> 28 == 2 && n >= 12 && (src & 0xFF) == (REMOTE & 0xFF) && dst == LOCAL && (in[off + 15] & SYN)) return true;
        off += (8 + n + 3) & ~(size_t)3;
    }
    return false;
}

static bool exchange(void)
{
    uint8_t p[36];
    usb_link_flush();
    size_t n = diag_packet(p, SYN | BEATS, 1, HXB_TRANSFER);
    esp_err_t e = usb_link_write(p, n, NULL, NULL);
    if (e != ESP_OK) { ESP_LOGE(TAG, "the SYN could not be written: %s", esp_err_to_name(e)); return false; }
    ESP_LOGI(TAG, "sent the SYN (%d bytes), waiting for the unit's", (int)n);
    bool yes = false;
    for (int i = 0; i < 300 && !yes; i++) {         // 3 s
        hxb_in_t it;
        while (usb_link_pop(&it)) {
            ESP_LOGI(TAG, "IN transfer of %d bytes", it.len);
            ESP_LOG_BUFFER_HEX(TAG, it.data, it.len < 64 ? it.len : 64);
            if (diag_answered(it.data, it.len)) yes = true;
        }
        vTaskDelay(pdMS_TO_TICKS(10));
    }
    n = diag_packet(p, FIN, 2, HXB_TRANSFER);
    if (usb_link_write(p, n, NULL, NULL) != ESP_OK) ESP_LOGW(TAG, "the stream could not be closed (the unit drops it by itself in about 4 s)");
    return yes;
}

void diag_run(void)
{
    ESP_LOGI(TAG, "HXpad bridge, DIAGNOSTIC build: USB only, no Wi-Fi. Connect the HX Stomp and turn it on.");
    ESP_ERROR_CHECK(usb_link_start());
    bool was = false, answered = false;
    for (int t = 0;; t++) {                         // half a second a turn
        bool now = usb_link_ready();
        if (now && !was) { vTaskDelay(pdMS_TO_TICKS(500)); answered = exchange(); t = 0; }
        was = now;
        if (t % 10 == 0) {
            if (now) ESP_LOGI(TAG, "RESULT: enumerated=YES answered=%s", answered ? "YES" : "NO");
            else if (t >= 10) ESP_LOGI(TAG, "RESULT: enumerated=NO (%s)", usb_link_why());
        }
        vTaskDelay(pdMS_TO_TICKS(500));
    }
}
