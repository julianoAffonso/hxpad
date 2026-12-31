// The firmware's own server and USB code, on a computer, over the loopback. With --diag, the diagnostic build's loop instead.
#include <signal.h>
#include <string.h>
#include <unistd.h>
#include "hxb.h"
#include "esp_log.h"
#include "psa/crypto.h"

int main(int argc, char **argv)
{
    signal(SIGPIPE, SIG_IGN);                       // lwIP has no signals: a write to a closed socket only fails
    if (argc > 1 && !strcmp(argv[1], "--diag")) diag_run();
    if (psa_crypto_init() != PSA_SUCCESS) return 1;
    ESP_ERROR_CHECK(pairing_init());
    if (!pairing_selftest()) { ESP_LOGE("host", "PAIRING SELF-TEST FAILED"); return 1; }
    ESP_ERROR_CHECK(tls_identity_init());
    ESP_ERROR_CHECK(usb_link_start());
    ESP_ERROR_CHECK(bridge_start());
    for (;;) pause();
}
