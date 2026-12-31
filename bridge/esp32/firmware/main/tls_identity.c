#include "hxb.h"
#include <string.h>
#include "esp_log.h"
#include "mbedtls/ssl.h"
#include "mbedtls/x509_crt.h"
#include "mbedtls/pk.h"
#include "mbedtls/version.h"
#include "psa/crypto.h"
// ESP-IDF 5.5 has mbedTLS 3.6, ESP-IDF 6 has 4.x: the key is made and the certificate written differently in each
#if MBEDTLS_VERSION_MAJOR < 4
#include "mbedtls/ecp.h"
#endif

static const char *TAG = "tls";
static mbedtls_pk_context pk;
static mbedtls_x509_crt crt;
static uint8_t fingerprint[32];

#if MBEDTLS_VERSION_MAJOR < 4
static int rng(void *ctx, unsigned char *out, size_t n) { return psa_generate_random(out, n) == PSA_SUCCESS ? 0 : -1; }

static int make_key(void)
{
    mbedtls_pk_init(&pk);
    int rc = mbedtls_pk_setup(&pk, mbedtls_pk_info_from_type(MBEDTLS_PK_ECKEY));
    return rc ? rc : mbedtls_ecp_gen_key(MBEDTLS_ECP_DP_SECP256R1, mbedtls_pk_ec(pk), rng, NULL);
}
#else
static int make_key(void)
{
    psa_key_attributes_t at = PSA_KEY_ATTRIBUTES_INIT;
    psa_set_key_type(&at, PSA_KEY_TYPE_ECC_KEY_PAIR(PSA_ECC_FAMILY_SECP_R1));
    psa_set_key_bits(&at, 256);
    psa_set_key_usage_flags(&at, PSA_KEY_USAGE_SIGN_HASH | PSA_KEY_USAGE_SIGN_MESSAGE);
    psa_set_key_algorithm(&at, PSA_ALG_ECDSA(PSA_ALG_ANY_HASH));
    psa_key_id_t id;
    if (psa_generate_key(&at, &id) != PSA_SUCCESS) return -1;
    mbedtls_pk_init(&pk);
    return mbedtls_pk_wrap_psa(&pk, id);
}
#endif

// A new P-256 key and a self-signed certificate, as BridgeTls.server() makes them: nobody checks the name or the dates, the
// pairing code's proof over the fingerprint is what makes it trusted. The key is made anew at each start and stays in RAM.
esp_err_t tls_identity_init(void)
{
    if (make_key() != 0) return ESP_FAIL;

    mbedtls_x509write_cert w;
    mbedtls_x509write_crt_init(&w);
    uint8_t serial[8];
    psa_generate_random(serial, sizeof serial);
    serial[0] &= 0x7F;
    mbedtls_x509write_crt_set_version(&w, MBEDTLS_X509_CRT_VERSION_3);
    int rc = mbedtls_x509write_crt_set_serial_raw(&w, serial, sizeof serial);
    if (rc == 0) rc = mbedtls_x509write_crt_set_validity(&w, "20250101000000", "20491231235959");
    if (rc == 0) rc = mbedtls_x509write_crt_set_subject_name(&w, "CN=HXpad bridge");
    if (rc == 0) rc = mbedtls_x509write_crt_set_issuer_name(&w, "CN=HXpad bridge");
    mbedtls_x509write_crt_set_subject_key(&w, &pk);
    mbedtls_x509write_crt_set_issuer_key(&w, &pk);
    mbedtls_x509write_crt_set_md_alg(&w, MBEDTLS_MD_SHA256);
    static unsigned char der[512];
    #if MBEDTLS_VERSION_MAJOR < 4
    if (rc == 0) rc = mbedtls_x509write_crt_der(&w, der, sizeof der, rng, NULL);
#else
    if (rc == 0) rc = mbedtls_x509write_crt_der(&w, der, sizeof der);
#endif
    mbedtls_x509write_crt_free(&w);
    if (rc <= 0) { ESP_LOGE(TAG, "certificate: -0x%04x", -rc); return ESP_FAIL; }
    const unsigned char *start = der + sizeof der - rc;       // mbedtls writes a DER from the end of the buffer
    mbedtls_x509_crt_init(&crt);
    if (mbedtls_x509_crt_parse_der(&crt, start, rc) != 0) return ESP_FAIL;
    size_t hl;
    if (psa_hash_compute(PSA_ALG_SHA_256, start, rc, fingerprint, sizeof fingerprint, &hl) != PSA_SUCCESS) return ESP_FAIL;
    ESP_LOGI(TAG, "certificate made (%d bytes)", rc);
    return ESP_OK;
}

void tls_identity_apply(mbedtls_ssl_config *conf)
{
#if MBEDTLS_VERSION_MAJOR < 4
    mbedtls_ssl_conf_rng(conf, rng, NULL);
#endif
    mbedtls_ssl_conf_own_cert(conf, &crt, &pk);
}
const uint8_t *tls_identity_fingerprint(void) { return fingerprint; }
