# ESP-IDF 5.5 has the USB host library in it; in 6 it is the component espressif/usb, which the component manager brings
if(IDF_VERSION_MAJOR LESS 6)
    set(usb usb)
endif()
idf_component_register(
    SRCS "main.c" "pairing.c" "tls_identity.c" "wire.c" "usb_link.c" "bridge.c" "wifi.c" "led.c" "diag.c"
    INCLUDE_DIRS "."
    EMBED_TXTFILES "setup.html" "qr.js"
    PRIV_REQUIRES nvs_flash esp_wifi esp_netif esp_event esp_timer esp_http_server mbedtls lwip esp_driver_gpio ${usb})
# without the component manager (IDF_COMPONENT_MANAGER=0, mDNS given in EXTRA_COMPONENT_DIRS) its requirement is named here
idf_build_get_property(managed IDF_COMPONENT_MANAGER)
if(NOT managed EQUAL 1)
    idf_component_optional_requires(PRIVATE espressif__mdns mdns)
endif()
