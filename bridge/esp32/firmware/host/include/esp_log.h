#pragma once
#include <stdio.h>
#include "esp_err.h"
#define LOG_(l, t, ...) do { fprintf(stderr, l " %s: ", t); fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } while (0)
#define ESP_LOGE(t, ...) LOG_("E", t, __VA_ARGS__)
#define ESP_LOGW(t, ...) LOG_("W", t, __VA_ARGS__)
#define ESP_LOGI(t, ...) LOG_("I", t, __VA_ARGS__)
#define ESP_LOG_BUFFER_HEX(t, p, n) do { const unsigned char *p_ = (const unsigned char *)(p); fprintf(stderr, "I %s:", t); for (int i_ = 0; i_ < (n); i_++) fprintf(stderr, " %02x", p_[i_]); fputc('\n', stderr); } while (0)
