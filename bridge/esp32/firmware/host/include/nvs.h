// the NVS of the tests: the pairing code comes from the environment (HXB_CODE), nothing is kept
#pragma once
#include <string.h>
#include <stdlib.h>
#include "esp_err.h"
typedef int nvs_handle_t;
#define NVS_READONLY 0
#define NVS_READWRITE 1
static inline esp_err_t nvs_open(const char *n, int m, nvs_handle_t *h) { (void)n; (void)m; *h = 1; return ESP_OK; }
static inline esp_err_t nvs_get_str(nvs_handle_t h, const char *k, char *out, size_t *n) { (void)h; const char *v = strcmp(k, "code") ? NULL : getenv("HXB_CODE"); if (!v || strlen(v) >= *n) return ESP_FAIL; strcpy(out, v); return ESP_OK; }
static inline esp_err_t nvs_set_str(nvs_handle_t h, const char *k, const char *v) { (void)h; (void)k; (void)v; return ESP_OK; }
static inline esp_err_t nvs_commit(nvs_handle_t h) { (void)h; return ESP_OK; }
static inline void nvs_close(nvs_handle_t h) { (void)h; }
