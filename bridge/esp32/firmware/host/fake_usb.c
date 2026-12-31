#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "freertos/queue.h"
#include "freertos/task.h"
#include "usb/usb_host.h"

// A unit that is not one, under usb_link.c. It echoes each OUT transfer as an IN transfer; a stream's SYN is answered with a
// SYN of its own (unless HXB_MUTE is set). An OUT transfer that says one of these words makes it misbehave:
//   !unplug   leaves the bus, and is back 1.5 s later
//   !stall    that write does not end until a control request arrives (a unit whose USB stopped, woken by GET_STATUS)
//   !hang     that write never ends and no request helps: only powering the port again brings the unit back
//   !flood    sends 100 IN transfers at once, more than the board queues
struct fake_client { void (*cb)(const usb_host_client_event_msg_t *, void *); };
struct fake_dev { int unused; };
static struct fake_client the_client;
static struct fake_dev the_dev;
static const usb_device_desc_t dd = { 0x0E41, 0x4246 };
static const usb_config_desc_t cd = { 1 };
static const usb_ep_desc_t ep = { 64 };

static pthread_mutex_t m = PTHREAD_MUTEX_INITIALIZER;
static QueueHandle_t done, events;                          // finished transfers, and the device leaving
static usb_transfer_t *waiting_in, *stuck_out;
static struct { int len; unsigned char data[512]; } pending[128];
static int head, count;
static bool present = true, hung;

static void finish(usb_transfer_t *t, usb_transfer_status_t s, int n) { t->status = s; t->actual_num_bytes = n; xQueueSend(done, &t, 0); }
static void feed(void)          // with m held: the oldest answer into the IN transfer that waits
{
    if (!waiting_in || !count) return;
    usb_transfer_t *t = waiting_in; waiting_in = NULL;
    memcpy(t->data_buffer, pending[head].data, pending[head].len);
    int n = pending[head].len; head = (head + 1) % 128; count--;
    finish(t, USB_TRANSFER_STATUS_COMPLETED, n);
}
static void answer(const unsigned char *p, int n)
{
    if (count < 128 && n <= 512) { int i = (head + count++) % 128; pending[i].len = n; memcpy(pending[i].data, p, n); }
}
static void leave(void)         // with m held
{
    present = false; count = 0;
    if (waiting_in) { finish(waiting_in, USB_TRANSFER_STATUS_NO_DEVICE, 0); waiting_in = NULL; }
    usb_host_client_event_msg_t e = { USB_HOST_CLIENT_EVENT_DEV_GONE };
    xQueueSend(events, &e, 0);
}
static void back(void *arg) { (void)arg; vTaskDelay(1500); pthread_mutex_lock(&m); present = true; pthread_mutex_unlock(&m); vTaskDelete(NULL); }

esp_err_t usb_host_install(const usb_host_config_t *c) { (void)c; done = xQueueCreate(16, sizeof(usb_transfer_t *)); events = xQueueCreate(8, sizeof(usb_host_client_event_msg_t)); return ESP_OK; }
esp_err_t usb_host_lib_handle_events(TickType_t t, uint32_t *flags) { (void)t; vTaskDelay(1000); *flags = 0; return ESP_OK; }
esp_err_t usb_host_device_free_all(void) { return ESP_OK; }
esp_err_t usb_host_client_register(const usb_host_client_config_t *c, usb_host_client_handle_t *h) { the_client.cb = c->async.client_event_callback; *h = &the_client; return ESP_OK; }

esp_err_t usb_host_client_handle_events(usb_host_client_handle_t h, TickType_t wait)
{
    usb_host_client_event_msg_t e;
    while (xQueueReceive(events, &e, 0)) h->cb(&e, NULL);
    usb_transfer_t *t;
    for (TickType_t w = wait > 5 ? 5 : wait; xQueueReceive(done, &t, w); w = 0) t->callback(t);
    return ESP_OK;
}
esp_err_t usb_host_lib_set_root_port_power(bool on)
{
    pthread_mutex_lock(&m);
    fprintf(stderr, "fake: port power %s\n", on ? "on" : "off");
    present = on; if (on) { hung = false; count = 0; }
    pthread_mutex_unlock(&m);
    return ESP_OK;
}
esp_err_t usb_host_device_addr_list_fill(int len, uint8_t *list, int *n) { pthread_mutex_lock(&m); *n = present && len ? 1 : 0; if (*n) list[0] = 1; pthread_mutex_unlock(&m); return ESP_OK; }
esp_err_t usb_host_device_open(usb_host_client_handle_t h, uint8_t a, usb_device_handle_t *d) { (void)h; (void)a; *d = &the_dev; return present ? ESP_OK : ESP_FAIL; }
esp_err_t usb_host_device_close(usb_host_client_handle_t h, usb_device_handle_t d) { (void)h; (void)d; return ESP_OK; }
esp_err_t usb_host_get_device_descriptor(usb_device_handle_t d, const usb_device_desc_t **o) { (void)d; *o = &dd; return ESP_OK; }
esp_err_t usb_host_get_active_config_descriptor(usb_device_handle_t d, const usb_config_desc_t **o) { (void)d; *o = &cd; return ESP_OK; }
const usb_ep_desc_t *usb_parse_endpoint_descriptor_by_address(const usb_config_desc_t *c, uint8_t i, uint8_t a, uint8_t addr, int *off) { (void)c; (void)i; (void)a; (void)addr; (void)off; return &ep; }
esp_err_t usb_host_interface_claim(usb_host_client_handle_t h, usb_device_handle_t d, uint8_t i, uint8_t a) { (void)h; (void)d; (void)i; (void)a; return ESP_OK; }
esp_err_t usb_host_interface_release(usb_host_client_handle_t h, usb_device_handle_t d, uint8_t i) { (void)h; (void)d; (void)i; return ESP_OK; }
esp_err_t usb_host_transfer_alloc(size_t n, int iso, usb_transfer_t **o) { (void)iso; *o = calloc(1, sizeof **o); (*o)->data_buffer = malloc(n); (*o)->data_buffer_size = n; return ESP_OK; }
esp_err_t usb_host_transfer_free(usb_transfer_t *t) { free(t->data_buffer); free(t); return ESP_OK; }

esp_err_t usb_host_transfer_submit(usb_transfer_t *t)
{
    pthread_mutex_lock(&m);
    esp_err_t r = present ? ESP_OK : ESP_FAIL;
    if (r == ESP_OK && (t->bEndpointAddress & 0x80)) { waiting_in = t; feed(); }
    else if (r == ESP_OK) {
        const unsigned char *p = t->data_buffer; int n = t->num_bytes;
#define SAYS(w) (n == (int)strlen(w) && !memcmp(p, w, n))
        if (SAYS("!unplug")) { finish(t, USB_TRANSFER_STATUS_COMPLETED, n); leave(); xTaskCreate(back, "back", 0, NULL, 0, NULL); }
        else if (SAYS("!stall")) stuck_out = t;
        else if (SAYS("!hang")) { stuck_out = t; hung = true; }
        else {
            finish(t, USB_TRANSFER_STATUS_COMPLETED, n);
            if (SAYS("!flood")) for (int i = 0; i < 100; i++) { unsigned char b = i; answer(&b, 1); }
            else if (n >= 20 && p[3] == 0x28 && !p[2] && !p[1]) {           // a SYN: the unit's own, from the other side
                fprintf(stderr, "fake: SYN ");
                for (int i = 0; i < n; i++) fprintf(stderr, "%02x", p[i]);
                fputc('\n', stderr);
                if (!getenv("HXB_MUTE")) { unsigned char s[36]; memcpy(s, p, n < 36 ? n : 36); memcpy(s + 4, p + 6, 2); memcpy(s + 6, p + 4, 2); answer(s, n); }
            } else answer(p, n);
            feed();
        }
    }
    pthread_mutex_unlock(&m);
    return r;
}
esp_err_t usb_host_transfer_submit_control(usb_host_client_handle_t h, usb_transfer_t *t)
{
    (void)h;
    pthread_mutex_lock(&m);
    fprintf(stderr, "fake: control request %02x %d\n", t->data_buffer[0], t->data_buffer[1]);
    if (!hung) {
        finish(t, USB_TRANSFER_STATUS_COMPLETED, t->num_bytes);
        if (stuck_out) { finish(stuck_out, USB_TRANSFER_STATUS_COMPLETED, stuck_out->num_bytes); stuck_out = NULL; }
    } else finish(t, USB_TRANSFER_STATUS_ERROR, 0);
    pthread_mutex_unlock(&m);
    return ESP_OK;
}
esp_err_t usb_host_endpoint_halt(usb_device_handle_t d, uint8_t e) { (void)d; (void)e; return ESP_OK; }
esp_err_t usb_host_endpoint_flush(usb_device_handle_t d, uint8_t e)
{
    (void)d;
    pthread_mutex_lock(&m);
    if ((e & 0x80) && waiting_in) { finish(waiting_in, USB_TRANSFER_STATUS_CANCELED, 0); waiting_in = NULL; }
    if (!(e & 0x80) && stuck_out) { finish(stuck_out, USB_TRANSFER_STATUS_CANCELED, 0); stuck_out = NULL; }
    pthread_mutex_unlock(&m);
    return ESP_OK;
}
