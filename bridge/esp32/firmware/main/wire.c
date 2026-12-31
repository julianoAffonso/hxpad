#include "hxb.h"
#include <string.h>
#include "esp_timer.h"
#include "mbedtls/ssl.h"

int wire_poll(mbedtls_ssl_context *ssl, hxb_reader_t *r, hxb_frame_t *f, size_t max)
{
    for (;;) {
        uint8_t *dst; size_t want;
        if (r->skip) { dst = f->data; want = r->skip < sizeof f->data ? r->skip : sizeof f->data; }
        else if (!r->in_body) { dst = r->hdr + r->have; want = 3 - r->have; }
        else { dst = f->data + r->have; want = r->need - r->have; }
        if (want > 0) {
            int n = mbedtls_ssl_read(ssl, dst, want);
            if (n == MBEDTLS_ERR_SSL_WANT_READ || n == MBEDTLS_ERR_SSL_WANT_WRITE || n == MBEDTLS_ERR_SSL_TIMEOUT) return 0;
            if (n <= 0) return -1;
            if (r->skip) { r->skip -= n; continue; }
            r->have += n;
            if (r->have < (r->in_body ? r->need : 3)) continue;
        }
        if (!r->in_body) {
            f->type = r->hdr[0];
            size_t len = ((size_t)r->hdr[1] << 8) | r->hdr[2];
            if (len > max) {
                if (max < HXB_MAX_FRAME || f->type == F_OUT) return -1;
                r->have = 0; r->skip = len;
                continue;
            }
            f->len = len;
            r->need = f->len; r->have = 0; r->in_body = true;
            if (f->len > 0) continue;
        }
        r->have = 0; r->in_body = false;
        return 1;
    }
}

int wire_send(mbedtls_ssl_context *ssl, uint8_t type, const uint8_t *data, size_t len)
{
    uint8_t b[3 + HXB_MAX_SEND];        // what the bridge sends is small: an IN transfer (512 at most), a refusal, a ping
    if (len > HXB_MAX_SEND) return -1;
    b[0] = type; b[1] = len >> 8; b[2] = len & 0xFF;
    if (len) memcpy(b + 3, data, len);
    size_t sent = 0, total = 3 + len;
    int64_t until = esp_timer_get_time() + SILENCE_MS * 1000LL;       // a client that takes nothing for this long is gone
    while (sent < total) {      // one frame in one write when the stack allows: one TLS record
        int n = mbedtls_ssl_write(ssl, b + sent, total - sent);
        if (n == MBEDTLS_ERR_SSL_WANT_WRITE || n == MBEDTLS_ERR_SSL_WANT_READ) {       // the socket's send timeout: its buffer is full
            if (esp_timer_get_time() > until) return -1;
            continue;
        }
        if (n <= 0) return -1;
        sent += n;
    }
    return 0;
}
