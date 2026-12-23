#include "hxb.h"
#include <string.h>
#include "esp_log.h"
#include "nvs.h"
#include "psa/crypto.h"

static const char *TAG = "pairing";
// Crockford's base 32, as PairingCode in Bridge.kt: no I, L, O or U
static const char ALPHABET[] = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
static char symbols[26];

static bool valid(const char *s)
{
    if (strlen(s) != 25) return false;
    for (int i = 0; i < 25; i++) if (!strchr(ALPHABET, s[i])) return false;
    return true;
}

esp_err_t pairing_init(void)
{
    nvs_handle_t h;
    esp_err_t e = nvs_open("hxpad", NVS_READWRITE, &h);
    if (e != ESP_OK) return e;
    size_t n = sizeof symbols;
    if (nvs_get_str(h, "code", symbols, &n) == ESP_OK && valid(symbols)) { nvs_close(h); return ESP_OK; }
    // the first start (or an NVS that was erased): a new code, from the chip's random number generator, 5 bits a symbol
    uint8_t r[25];
    if (psa_generate_random(r, sizeof r) != PSA_SUCCESS) { nvs_close(h); return ESP_FAIL; }
    for (int i = 0; i < 25; i++) symbols[i] = ALPHABET[r[i] & 31];
    symbols[25] = 0;
    e = nvs_set_str(h, "code", symbols);
    if (e == ESP_OK) e = nvs_commit(h);
    nvs_close(h);
    ESP_LOGI(TAG, "a new pairing code was made (it is not logged: see tools/provision.py)");
    return e;
}

const char *pairing_symbols(void) { return symbols; }

void pairing_text(char out[30])
{
    int o = 0;
    for (int i = 0; i < 25; i++) { if (i && i % 5 == 0) out[o++] = '-'; out[o++] = symbols[i]; }
    out[o] = 0;
}

static bool mac_k(const uint8_t *k, const char *label, const uint8_t *a, const uint8_t *b, const uint8_t *c, uint8_t out[32])
{
    uint8_t msg[64 + 3 * HXB_NONCE];
    size_t n = strlen(label);
    memcpy(msg, label, n); msg[n++] = 0;
    if (a) { memcpy(msg + n, a, HXB_NONCE); n += HXB_NONCE; }
    if (b) { memcpy(msg + n, b, HXB_NONCE); n += HXB_NONCE; }
    if (c) { memcpy(msg + n, c, 32); n += 32; }
    psa_key_attributes_t at = PSA_KEY_ATTRIBUTES_INIT;
    psa_set_key_type(&at, PSA_KEY_TYPE_HMAC);
    psa_set_key_usage_flags(&at, PSA_KEY_USAGE_SIGN_MESSAGE);
    psa_set_key_algorithm(&at, PSA_ALG_HMAC(PSA_ALG_SHA_256));
    psa_key_id_t key;
    if (psa_import_key(&at, k, 25, &key) != PSA_SUCCESS) return false;
    size_t olen = 0;
    psa_status_t s = psa_mac_compute(key, PSA_ALG_HMAC(PSA_ALG_SHA_256), msg, n, out, 32, &olen);
    psa_destroy_key(key);
    return s == PSA_SUCCESS && olen == 32;
}

static bool mac(const char *label, const uint8_t *a, const uint8_t *b, const uint8_t *c, uint8_t out[32])
{
    return mac_k((const uint8_t *)symbols, label, a, b, c, out);
}

void pairing_id(char out[13])
{
    uint8_t m[32] = {0};
    mac("hxpad bridge 1 id", NULL, NULL, NULL, m);
    for (int i = 0; i < 6; i++) { out[2 * i] = "0123456789abcdef"[m[i] >> 4]; out[2 * i + 1] = "0123456789abcdef"[m[i] & 15]; }
    out[12] = 0;
}

bool pairing_proof(bool server, const uint8_t cn[HXB_NONCE], const uint8_t sn[HXB_NONCE], const uint8_t fp[32], uint8_t out[32])
{
    return mac(server ? "hxpad bridge 1 server" : "hxpad bridge 1 client", cn, sn, fp, out);
}

bool pairing_same(const uint8_t *a, const uint8_t *b, size_t n)
{
    uint8_t d = 0;
    for (size_t i = 0; i < n; i++) d |= a[i] ^ b[i];
    return d == 0;
}

// The same fixed code and nonces as bridge/src/test/.../PairingVectorTest.kt, whose expected values came from Python's hmac:
// a board that gets these wrong would be refused by every app, so it says so at the start.
bool pairing_selftest(void)
{
    static const uint8_t key[26] = "0123456789ABCDEFGHJKMNPQR";     // 25 symbols and the string's end
    static const uint8_t server[32] = { 0x86,0x11,0xe1,0xb7,0x1d,0x5c,0x41,0xfd,0x47,0x4c,0x88,0x09,0x0f,0x0c,0x2f,0xc3,
                                        0x7f,0xa9,0x8c,0x1e,0x97,0x8b,0x52,0xcc,0xc7,0x3f,0xc7,0x17,0x6a,0x84,0xeb,0x65 };
    uint8_t cn[HXB_NONCE], sn[HXB_NONCE], fp[32], out[32];
    for (int i = 0; i < 32; i++) { cn[i] = i; sn[i] = 32 + i; fp[i] = 64 + i; }
    return mac_k(key, "hxpad bridge 1 server", cn, sn, fp, out) && memcmp(out, server, 32) == 0;
}
