idf_component_register(
    SRCS "main.c" "pairing.c" "tls_identity.c" "wire.c" "usb_link.c" "bridge.c" "wifi.c" "led.c"
    INCLUDE_DIRS "."
    PRIV_REQUIRES nvs_flash esp_wifi esp_netif esp_event esp_timer esp_http_server mbedtls lwip esp_driver_gpio)
