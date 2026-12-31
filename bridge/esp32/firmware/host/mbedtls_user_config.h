// as the board's sdkconfig: TLS 1.2 only
#undef MBEDTLS_SSL_PROTO_TLS1_3
// ... and the sockets come from ESP-IDF's port, which is built only with this off
#undef MBEDTLS_NET_C
