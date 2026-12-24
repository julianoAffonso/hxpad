#include "hxb.h"
#include <string.h>
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "usb/usb_host.h"

// The HX Stomp as the board sees it: a vendor interface 0 with a bulk OUT endpoint (0x01) and a bulk IN endpoint (0x81), as
// UsbLink in the Mac/Linux/Windows bridge uses them. The board knows nothing of what is said on them.
static const char *TAG = "usb";
#define EP_OUT 0x01
#define EP_IN  0x81

static usb_host_client_handle_t client;
static usb_device_handle_t dev;
static usb_transfer_t *in_xfer, *out_xfer;
// The two transfers belong to usb_client, which makes and frees them; a client's task uses them only while it holds this, and
// never waits holding it: the callbacks it would wait for come on usb_client.
static SemaphoreHandle_t xfer_lock;
static volatile bool in_busy, out_busy;     // with the host library: not to be touched, nor freed
static volatile bool out_ok;                // how the last OUT transfer ended, copied while it was there
static QueueHandle_t in_queue;
static SemaphoreHandle_t out_done;
static volatile bool ready, gone, overflow;
static volatile int mtu;
static const char *why = "no HX Stomp on the board's USB port";
static uint8_t new_addr;
static volatile bool want_open;

static void in_cb(usb_transfer_t *t)
{
    if (t->status == USB_TRANSFER_STATUS_COMPLETED) {
        if (t->actual_num_bytes > 0) {
            hxb_in_t it;
            it.len = t->actual_num_bytes > sizeof it.data ? sizeof it.data : t->actual_num_bytes;
            memcpy(it.data, t->data_buffer, it.len);
            if (xQueueSend(in_queue, &it, 0) != pdTRUE) overflow = true;
        }
    } else if (t->status == USB_TRANSFER_STATUS_NO_DEVICE || t->status == USB_TRANSFER_STATUS_CANCELED) {
        gone = true;
        in_busy = false;
        return;
    } else if (t->status != USB_TRANSFER_STATUS_STALL && t->status != USB_TRANSFER_STATUS_TIMED_OUT) {
        gone = true; why = "the unit stopped answering on USB";
        in_busy = false;
        return;
    }
    xSemaphoreTake(xfer_lock, portMAX_DELAY);       // against usb_link_flush, which starts the reading again after an overflow
    bool again = ready && !gone && !overflow;
    if (again && usb_host_transfer_submit(t) != ESP_OK) { again = false; gone = true; why = "the unit stopped answering on USB"; }
    in_busy = again;
    xSemaphoreGive(xfer_lock);
}

static void out_cb(usb_transfer_t *t)
{
    out_ok = t->status == USB_TRANSFER_STATUS_COMPLETED && t->actual_num_bytes == t->num_bytes;
    out_busy = false;
    xSemaphoreGive(out_done);
}

static void close_unit(void)
{
    xSemaphoreTake(xfer_lock, portMAX_DELAY);
    ready = false;                      // from here no other task touches a transfer
    xSemaphoreGive(xfer_lock);
    if (dev) {
        usb_host_endpoint_halt(dev, EP_IN); usb_host_endpoint_flush(dev, EP_IN);
        usb_host_endpoint_halt(dev, EP_OUT); usb_host_endpoint_flush(dev, EP_OUT);
        // what was flushed comes back through the callbacks, on this task: until then the interface is not let go
        for (int i = 0; i < 50 && (in_busy || out_busy); i++) usb_host_client_handle_events(client, pdMS_TO_TICKS(10));
        usb_host_interface_release(client, dev, 0);
        usb_host_device_close(client, dev);
        dev = NULL;
    }
    // one the host library did not give back is left to it: lost memory, not memory written after it is freed
    if (in_busy || out_busy) ESP_LOGE(TAG, "a transfer did not come back");
    if (in_xfer && !in_busy) usb_host_transfer_free(in_xfer);
    if (out_xfer && !out_busy) usb_host_transfer_free(out_xfer);
    in_xfer = NULL; out_xfer = NULL;
    in_busy = false; out_busy = false;
}

static void open_unit(uint8_t addr)
{
    if (usb_host_device_open(client, addr, &dev) != ESP_OK) { dev = NULL; return; }
    const usb_device_desc_t *dd;
    const usb_config_desc_t *cd;
    if (usb_host_get_device_descriptor(dev, &dd) != ESP_OK || dd->idVendor != HXB_VENDOR || dd->idProduct != HXB_PRODUCT) {
        // not the unit (a hub, a keyboard): let it go; the host library goes on with it by itself
        usb_host_device_close(client, dev); dev = NULL; return;
    }
    if (usb_host_get_active_config_descriptor(dev, &cd) != ESP_OK) { why = "the unit gave no configuration"; close_unit(); return; }
    int off = 0;
    const usb_ep_desc_t *ein = usb_parse_endpoint_descriptor_by_address(cd, 0, 0, EP_IN, &off);
    const usb_ep_desc_t *eout = usb_parse_endpoint_descriptor_by_address(cd, 0, 0, EP_OUT, &off);
    if (!ein || !eout) { why = "the unit has no bulk endpoints on interface 0 at this USB speed"; ESP_LOGE(TAG, "%s", why); close_unit(); return; }
    int in_mps = USB_EP_DESC_GET_MPS(ein);
    ESP_LOGI(TAG, "HX Stomp: bulk IN packet %d bytes, bulk OUT packet %d bytes", in_mps, USB_EP_DESC_GET_MPS(eout));
    if (usb_host_interface_claim(client, dev, 0, 0) != ESP_OK) { why = "interface 0 of the unit could not be claimed"; close_unit(); return; }
    // An IN transfer is a whole number of packets and ends on a short packet, as libusb's bulk transfer does on the computer: 512
    // bytes, which is 8 packets at full speed and 1 at high speed. (One packet per transfer would leave the bus idle between
    // submissions: about 64 KB/s at full speed.)
    if (usb_host_transfer_alloc(HXB_TRANSFER, 0, &in_xfer) != ESP_OK || usb_host_transfer_alloc(HXB_MAX_FRAME, 0, &out_xfer) != ESP_OK) { why = "out of memory"; close_unit(); return; }
    in_xfer->device_handle = dev; in_xfer->bEndpointAddress = EP_IN; in_xfer->num_bytes = HXB_TRANSFER; in_xfer->callback = in_cb; in_xfer->timeout_ms = 0;
    out_xfer->device_handle = dev; out_xfer->bEndpointAddress = EP_OUT; out_xfer->callback = out_cb; out_xfer->timeout_ms = 5000;
    xQueueReset(in_queue);
    gone = false; overflow = false; mtu = HXB_TRANSFER;       // what the app tells the unit its transfers are, as with the cable
    why = "";
    ready = true;                       // before the first transfer: its callback goes on only when it is
    in_busy = true;
    if (usb_host_transfer_submit(in_xfer) != ESP_OK) { in_busy = false; why = "the unit's IN endpoint could not be read"; close_unit(); return; }
}

static void client_event_cb(const usb_host_client_event_msg_t *m, void *arg)
{
    if (m->event == USB_HOST_CLIENT_EVENT_NEW_DEV) { new_addr = m->new_dev.address; want_open = true; }
    else if (m->event == USB_HOST_CLIENT_EVENT_DEV_GONE) { gone = true; }
}

static void lib_task(void *arg)
{
    for (;;) {
        uint32_t flags;
        usb_host_lib_handle_events(portMAX_DELAY, &flags);
        if (flags & USB_HOST_LIB_EVENT_FLAGS_NO_CLIENTS) usb_host_device_free_all();
    }
}

static void client_task(void *arg)
{
    const usb_host_client_config_t cfg = { .is_synchronous = false, .max_num_event_msg = 5, .async = { .client_event_callback = client_event_cb, .callback_arg = NULL } };
    ESP_ERROR_CHECK(usb_host_client_register(&cfg, &client));
    for (;;) {
        usb_host_client_handle_events(client, pdMS_TO_TICKS(100));
        if (want_open) { want_open = false; if (!dev) open_unit(new_addr); }
        if (gone && dev) {
            ESP_LOGW(TAG, "the unit left");
            if (!why[0]) why = "the HX Stomp left the board's USB port";
            close_unit();
        }
    }
}

esp_err_t usb_link_start(void)
{
    in_queue = xQueueCreate(32, sizeof(hxb_in_t));
    out_done = xSemaphoreCreateBinary();
    xfer_lock = xSemaphoreCreateMutex();
    if (!in_queue || !out_done || !xfer_lock) return ESP_ERR_NO_MEM;
    const usb_host_config_t cfg = { .skip_phy_setup = false, .intr_flags = ESP_INTR_FLAG_LEVEL1 };
    esp_err_t e = usb_host_install(&cfg);
    if (e != ESP_OK) return e;
    xTaskCreate(lib_task, "usb_lib", 4096, NULL, 5, NULL);
    xTaskCreate(client_task, "usb_client", 6144, NULL, 5, NULL);
    return ESP_OK;
}

bool usb_link_ready(void) { return ready && !gone; }
int usb_link_mtu(void) { return mtu; }
const char *usb_link_why(void) { return why[0] ? why : "the unit is not answering"; }
bool usb_link_overflowed(void) { return overflow; }
bool usb_link_pop(hxb_in_t *item) { return xQueueReceive(in_queue, item, 0) == pdTRUE; }
// a session begins with nothing stale: what came while nobody listened is dropped, and reading goes on if overflow had stopped it
void usb_link_flush(void)
{
    xQueueReset(in_queue);
    xSemaphoreTake(xfer_lock, portMAX_DELAY);
    bool stopped = overflow && !in_busy;
    overflow = false;
    if (stopped && ready && !gone && in_xfer) in_busy = usb_host_transfer_submit(in_xfer) == ESP_OK;
    xSemaphoreGive(xfer_lock);
}

esp_err_t usb_link_write(const uint8_t *data, size_t len)
{
    if (len > HXB_MAX_FRAME) return ESP_ERR_INVALID_SIZE;
    esp_err_t e = ESP_ERR_INVALID_STATE;
    xSemaphoreTake(xfer_lock, portMAX_DELAY);
    if (usb_link_ready() && out_xfer && !out_busy) {
        memcpy(out_xfer->data_buffer, data, len);
        out_xfer->num_bytes = len;
        xSemaphoreTake(out_done, 0);
        out_busy = true;
        e = usb_host_transfer_submit(out_xfer);
        if (e != ESP_OK) out_busy = false;
    }
    xSemaphoreGive(xfer_lock);
    if (e != ESP_OK) return e;
    // the transfer is not touched again from here: the unit may leave, and usb_client free it, during the wait
    if (xSemaphoreTake(out_done, pdMS_TO_TICKS(6000)) != pdTRUE) return ESP_ERR_TIMEOUT;
    return out_ok ? ESP_OK : ESP_FAIL;
}
