#include "hxb.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "esp_event.h"
#include "esp_http_server.h"
#include "esp_log.h"
#include "esp_mac.h"
#include "esp_netif.h"
#include "esp_system.h"
#include "esp_wifi.h"
#include "lwip/sockets.h"
#include "mdns.h"
#include "nvs.h"
#include "sdkconfig.h"

static const char *TAG = "wifi";
static volatile bool have_ip, setup, ap_up;
static volatile bool have_saved;
static httpd_handle_t page;
static esp_netif_t *sta_if, *ap_if;
static char hostname[24];

bool wifi_has_ip(void) { return have_ip || ap_up; }
bool wifi_setup_mode(void) { return setup; }

static bool saved(char ssid[33], char pass[65])
{
    nvs_handle_t h;
    if (nvs_open("hxpad", NVS_READONLY, &h) != ESP_OK) return false;
    size_t a = 33, b = 65;
    bool ok = nvs_get_str(h, "ssid", ssid, &a) == ESP_OK && ssid[0];
    if (ok && nvs_get_str(h, "pass", pass, &b) != ESP_OK) pass[0] = 0;
    nvs_close(h);
    return ok;
}

void wifi_forget_and_restart(void)
{
    nvs_handle_t h;
    if (nvs_open("hxpad", NVS_READWRITE, &h) == ESP_OK) { nvs_erase_key(h, "ssid"); nvs_erase_key(h, "pass"); nvs_commit(h); nvs_close(h); }
    esp_restart();
}

// the board's own network: WPA2, and its passphrase is the pairing code, so whoever is on it already knows the code
static void start_ap(void)
{
    if (ap_up) return;
    wifi_config_t c = {0};
    snprintf((char *)c.ap.ssid, sizeof c.ap.ssid, "HXpad-Bridge-%s", hostname + strlen("hxpad-bridge-"));
    c.ap.ssid_len = strlen((char *)c.ap.ssid);
    memcpy(c.ap.password, pairing_symbols(), 25);
    c.ap.channel = CONFIG_HXB_AP_CHANNEL;
    c.ap.max_connection = 2;
    c.ap.authmode = WIFI_AUTH_WPA2_PSK;
    esp_wifi_set_mode(WIFI_MODE_APSTA);
    esp_wifi_set_config(WIFI_IF_AP, &c);
    ap_up = true;
    ESP_LOGI(TAG, "own network \"%s\" is up (address 192.168.4.1)", c.ap.ssid);
}

// whether who asks came in by the board's own network and not by the house's: with both up, the page answers on both
static bool on_own(httpd_req_t *r)
{
    struct sockaddr_storage to; socklen_t n = sizeof to;
    if (getsockname(httpd_req_to_sockfd(r), (struct sockaddr *)&to, &n) != 0) return false;
    uint32_t ip = 0;
    if (to.ss_family == AF_INET) ip = ((struct sockaddr_in *)&to)->sin_addr.s_addr;
    else if (to.ss_family == AF_INET6) memcpy(&ip, (uint8_t *)&((struct sockaddr_in6 *)&to)->sin6_addr + 12, 4);      // an IPv4 one inside it
    return ip == ESP_IP4TOADDR(192, 168, 4, 1);
}

extern const char setup_html[] asm("_binary_setup_html_start");

static esp_err_t form(httpd_req_t *r)
{
    httpd_resp_set_type(r, "text/html; charset=utf-8");
    httpd_resp_set_hdr(r, "Cache-Control", "no-store");
    return httpd_resp_sendstr(r, setup_html);
}

extern const char qr_js[] asm("_binary_qr_js_start");
static esp_err_t script(httpd_req_t *r) { httpd_resp_set_type(r, "text/javascript; charset=utf-8"); return httpd_resp_sendstr(r, qr_js); }

// what the QR codes say. This page is served on the board's own network alone, and that one's password is the code: whoever
// reads this has it already
static esp_err_t me(httpd_req_t *r)
{
    const char *c = pairing_symbols();
    char line[96];
    snprintf(line, sizeof line, "{\"s\":\"HXpad-Bridge-%s\",\"c\":\"%.5s-%.5s-%.5s-%.5s-%.5s\"}", hostname + strlen("hxpad-bridge-"), c, c + 5, c + 10, c + 15, c + 20);
    httpd_resp_set_type(r, "application/json");
    httpd_resp_set_hdr(r, "Cache-Control", "no-store");
    return ap_up && on_own(r) ? httpd_resp_sendstr(r, line) : httpd_resp_send_err(r, HTTPD_403_FORBIDDEN, "only on the board's own network");
}

// a network's name is any 32 bytes: it goes as hex, and the page alone makes text of it
static void hex(char *to, const uint8_t *from, size_t n)
{
    for (size_t i = 0; i < n; i++) sprintf(to + 2 * i, "%02x", from[i]);
    to[2 * n] = 0;
}

#define SEEN 24
// {"failed":"<hex>","nets":[{"n":"<hex>","r":-50,"k":1},…]}: the strongest first, each name once. [failed] is the saved network
// that could not be joined, which is why this page is up. The search takes the radio from whoever is on the page for some 2 s.
static esp_err_t nets(httpd_req_t *r)
{
    if (!on_own(r)) return httpd_resp_send_err(r, HTTPD_403_FORBIDDEN, "only on the board's own network");
    char name[65], line[128];
    httpd_resp_set_type(r, "application/json");
    httpd_resp_set_hdr(r, "Cache-Control", "no-store");
    wifi_scan_config_t cfg = { .scan_time.active = { .min = 60, .max = 120 } };
    esp_err_t e = ESP_FAIL;
    // refused while a connection is being tried: that ends by itself
    for (int i = 0; i < 4 && (e = esp_wifi_scan_start(&cfg, true)) != ESP_OK; i++) { esp_wifi_disconnect(); vTaskDelay(pdMS_TO_TICKS(500)); }
    uint16_t n = SEEN;
    wifi_ap_record_t *seen = calloc(SEEN, sizeof *seen);
    if (e != ESP_OK || !seen || esp_wifi_scan_get_ap_records(&n, seen) != ESP_OK) {
        free(seen); esp_wifi_clear_ap_list();
        ESP_LOGW(TAG, "the search for networks failed: %s", esp_err_to_name(e));
        return httpd_resp_send_err(r, HTTPD_500_INTERNAL_SERVER_ERROR, "no search");
    }
    char was[33] = {0}, pass[65] = {0};
    if (!have_saved || !saved(was, pass)) was[0] = 0;
    hex(name, (const uint8_t *)was, strlen(was));
    snprintf(line, sizeof line, "{\"failed\":\"%s\",\"nets\":[", name);
    httpd_resp_sendstr_chunk(r, line);
    bool first = true;
    for (int i = 0; i < n; i++) {
        size_t len = strnlen((char *)seen[i].ssid, 32);
        bool again = len == 0;                                  // a hidden one has no name to choose
        for (int k = 0; k < i && !again; k++) again = !strcmp((char *)seen[k].ssid, (char *)seen[i].ssid);
        if (again) continue;
        hex(name, seen[i].ssid, len);
        snprintf(line, sizeof line, "%s{\"n\":\"%s\",\"r\":%d,\"k\":%d}", first ? "" : ",", name, seen[i].rssi, seen[i].authmode != WIFI_AUTH_OPEN);
        httpd_resp_sendstr_chunk(r, line);
        first = false;
    }
    free(seen);
    ESP_LOGI(TAG, "setup page: %d networks seen", n);
    httpd_resp_sendstr_chunk(r, "]}");
    return httpd_resp_sendstr_chunk(r, NULL);
}

static void unescape(char *s)
{
    char *o = s;
    for (; *s; s++) {
        if (*s == '+') *o++ = ' ';
        else if (*s == '%' && s[1] && s[2]) { char h[3] = { s[1], s[2], 0 }; *o++ = (char)strtol(h, NULL, 16); s += 2; }
        else *o++ = *s;
    }
    *o = 0;
}

static esp_err_t save(httpd_req_t *r)
{
    if (!on_own(r)) return httpd_resp_send_err(r, HTTPD_403_FORBIDDEN, "only on the board's own network");
    char body[320] = {0};               // each character of either may come as three (%C3)
    int n = httpd_req_recv(r, body, sizeof body - 1);
    if (n <= 0) return ESP_FAIL;
    char ssid[3 * 32 + 1] = {0}, pass[3 * 64 + 1] = {0};
    if (httpd_query_key_value(body, "s", ssid, sizeof ssid) != ESP_OK || !ssid[0]) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "no network");
    httpd_query_key_value(body, "p", pass, sizeof pass);
    unescape(ssid); unescape(pass);
    if (strlen(ssid) > 32 || strlen(pass) > 64) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "too long");
    nvs_handle_t h;
    if (nvs_open("hxpad", NVS_READWRITE, &h) != ESP_OK) return ESP_FAIL;
    nvs_set_str(h, "ssid", ssid); nvs_set_str(h, "pass", pass); nvs_commit(h); nvs_close(h);
    httpd_resp_sendstr(r, "Saved. The bridge restarts and joins that network.");
    vTaskDelay(pdMS_TO_TICKS(500));
    esp_restart();
    return ESP_OK;
}

// The board's own network and no other: what was saved is forgotten, which is also how a new board starts. Nobody is thrown off.
static esp_err_t own(httpd_req_t *r)
{
    if (!on_own(r)) return httpd_resp_send_err(r, HTTPD_403_FORBIDDEN, "only on the board's own network");
    nvs_handle_t h;
    if (nvs_open("hxpad", NVS_READWRITE, &h) != ESP_OK) return httpd_resp_send_err(r, HTTPD_500_INTERNAL_SERVER_ERROR, "not saved");
    nvs_erase_key(h, "ssid"); nvs_erase_key(h, "pass");
    esp_err_t e = nvs_commit(h);
    nvs_close(h);
    if (e != ESP_OK) return httpd_resp_send_err(r, HTTPD_500_INTERNAL_SERVER_ERROR, "not saved");
    have_saved = false;                 // supervise looks for the old one no more
    esp_wifi_disconnect();
    ESP_LOGI(TAG, "own network only, as asked on the page");
    return httpd_resp_sendstr(r, "ok");
}

static void start_setup_page(void)
{
    if (page) return;
    httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
    cfg.stack_size = 6144;
    cfg.max_open_sockets = 2;               // lwIP has 10 in all: the bridge's connections come first
    cfg.lru_purge_enable = true;
    if (httpd_start(&page, &cfg) != ESP_OK) { page = NULL; return; }
    httpd_uri_t g = { .uri = "/", .method = HTTP_GET, .handler = form };
    httpd_uri_t p = { .uri = "/wifi", .method = HTTP_POST, .handler = save };
    httpd_uri_t l = { .uri = "/scan", .method = HTTP_GET, .handler = nets };
    httpd_register_uri_handler(page, &g);
    httpd_register_uri_handler(page, &l);
    httpd_uri_t o = { .uri = "/own", .method = HTTP_POST, .handler = own };
    httpd_register_uri_handler(page, &p);
    httpd_register_uri_handler(page, &o);
    httpd_uri_t q = { .uri = "/qr.js", .method = HTTP_GET, .handler = script };
    httpd_uri_t m = { .uri = "/me", .method = HTTP_GET, .handler = me };
    httpd_register_uri_handler(page, &q);
    httpd_register_uri_handler(page, &m);
}

static void announce(const char *ip)
{
    char id[13], a[20];
    pairing_id(id);
    snprintf(a, sizeof a, "%s", ip);
    static bool added;
    mdns_txt_item_t txt[3] = { { "v", "1" }, { "id", id }, { "a", a } };
    if (!added) {
        mdns_init();
        mdns_hostname_set(hostname);
        mdns_instance_name_set("HXpad Bridge");
        mdns_service_add("HXpad Bridge", "_hxpad", "_tcp", HXB_PORT, txt, 3);
        added = true;
    } else {
        mdns_service_txt_item_set("_hxpad", "_tcp", "a", a);
    }
}

static void on_event(void *arg, esp_event_base_t base, int32_t id, void *data)
{
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_START) esp_wifi_connect();
    // with the board's own network up, a search without end would keep taking the radio away from whoever is on it: see supervise
    else if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) { have_ip = false; if (!ap_up) esp_wifi_connect(); }
    else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        have_ip = true;
        char ip[16]; esp_ip4addr_ntoa(&((ip_event_got_ip_t *)data)->ip_info.ip, ip, sizeof ip);
        ESP_LOGI(TAG, "joined the network, address %s", ip);
        announce(ip);
    }
}

static void own_network(void)
{
    setup = true;
    start_ap();
    announce("192.168.4.1");
    start_setup_page();                     // it has no password of its own: up only while the board's own network is
}

// Every 5 s, for a board that has a house network saved: 30 s without it and its own network goes up; it is looked for every
// 30 s while nobody is on the board's own; once it is back and nobody is there, the own network (and its page) goes down.
static void supervise(void *arg)
{
    int lost = 0;
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(5000));
        wifi_sta_list_t on = {0};
        if (ap_up && esp_wifi_ap_get_sta_list(&on) != ESP_OK) on.num = 0;
        if (have_ip) {
            lost = 0;
            if (ap_up && on.num == 0) {
                if (page) { httpd_stop(page); page = NULL; }
                esp_wifi_set_mode(WIFI_MODE_STA);
                ap_up = false; setup = false;
                ESP_LOGI(TAG, "back on the house network: the board's own goes down");
            }
            continue;
        }
        lost += 5;
        if (!ap_up && lost >= 30) own_network();
        else if (have_saved && ap_up && on.num == 0 && lost % 30 == 0) esp_wifi_connect();
    }
}

esp_err_t wifi_start(void)
{
    uint8_t mac[6]; esp_read_mac(mac, ESP_MAC_WIFI_STA);
    snprintf(hostname, sizeof hostname, "hxpad-bridge-%02x%02x", mac[4], mac[5]);
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    sta_if = esp_netif_create_default_wifi_sta();
    ap_if = esp_netif_create_default_wifi_ap();
    esp_netif_set_hostname(sta_if, hostname);
    wifi_init_config_t init = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&init));
    ESP_ERROR_CHECK(esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, on_event, NULL));
    ESP_ERROR_CHECK(esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, on_event, NULL));
    esp_wifi_set_storage(WIFI_STORAGE_RAM);
    char ssid[33] = {0}, pass[65] = {0};
    have_saved = saved(ssid, pass);
    if (have_saved) {
        wifi_config_t c = {0};
        // both fields may be full, with no NUL: a name of 32 characters, a key of 64 digits
        _Static_assert(sizeof c.sta.ssid == 32 && sizeof c.sta.password == 64, "what is saved must fit");
        memcpy(c.sta.ssid, ssid, strnlen(ssid, sizeof c.sta.ssid));
        memcpy(c.sta.password, pass, strnlen(pass, sizeof c.sta.password));
        ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
        ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &c));
        ESP_ERROR_CHECK(esp_wifi_start());
        esp_wifi_set_ps(WIFI_PS_NONE);              // latency over power
        for (int i = 0; i < 300 && !have_ip; i++) vTaskDelay(pdMS_TO_TICKS(100));
        if (have_ip) { xTaskCreate(supervise, "wifi", 4096, NULL, 3, NULL); return ESP_OK; }
        ESP_LOGW(TAG, "that network did not answer in 30 s: the board's own network goes up as well");
    } else {
        ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_AP));
        ESP_ERROR_CHECK(esp_wifi_start());
        esp_wifi_set_ps(WIFI_PS_NONE);
    }
    own_network();
    if (have_saved) xTaskCreate(supervise, "wifi", 4096, NULL, 3, NULL);
    return ESP_OK;
}
