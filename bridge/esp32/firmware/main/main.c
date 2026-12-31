#include "hxb.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "psa/crypto.h"
#include "sdkconfig.h"

static const char *TAG = "hxpad";

void app_main(void)
{
    esp_err_t e = nvs_flash_init();
    if (e == ESP_ERR_NVS_NO_FREE_PAGES || e == ESP_ERR_NVS_NEW_VERSION_FOUND) { nvs_flash_erase(); e = nvs_flash_init(); }
    ESP_ERROR_CHECK(e);
#if CONFIG_HXB_DIAG
    diag_run();                 // the USB and the serial port, nothing else: no Wi-Fi, no code; does not return
#endif
    if (psa_crypto_init() != PSA_SUCCESS) { ESP_LOGE(TAG, "the crypto did not start"); abort(); }
    led_start();
    ESP_ERROR_CHECK(pairing_init());
    if (!pairing_selftest()) ESP_LOGE(TAG, "PAIRING SELF-TEST FAILED: the proofs this board makes are not the app's; no app will pair");
    else ESP_LOGI(TAG, "pairing self-test ok");
    ESP_ERROR_CHECK(tls_identity_init());
    ESP_ERROR_CHECK(usb_link_start());
    ESP_ERROR_CHECK(wifi_start());
    ESP_ERROR_CHECK(bridge_start());
    ESP_LOGI(TAG, "HXpad bridge is up. The pairing code is the one tools/provision.py printed; the app finds this bridge by itself, or type its address.");
    for (;;) {
        led_set(wifi_setup_mode() ? LED_SETUP : !wifi_has_ip() ? LED_NO_WIFI : bridge_connected() ? LED_IN_USE : usb_link_ready() ? LED_READY : LED_NO_UNIT);
        vTaskDelay(pdMS_TO_TICKS(200));
    }
}
