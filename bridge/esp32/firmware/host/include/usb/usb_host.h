// ESP-IDF's USB host library, as much of it as usb_link.c uses; ../fake_usb.c is a unit that is not one.
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include "esp_err.h"
#include "freertos/FreeRTOS.h"
typedef struct fake_client *usb_host_client_handle_t;
typedef struct fake_dev *usb_device_handle_t;
typedef struct { uint16_t idVendor, idProduct; } usb_device_desc_t;
typedef struct { uint8_t bNumInterfaces; } usb_config_desc_t;
typedef struct { uint16_t wMaxPacketSize; } usb_ep_desc_t;
#define USB_EP_DESC_GET_MPS(d) ((d)->wMaxPacketSize)
typedef struct __attribute__((packed)) { uint8_t bmRequestType, bRequest; uint16_t wValue, wIndex, wLength; } usb_setup_packet_t;
typedef enum { USB_TRANSFER_STATUS_COMPLETED, USB_TRANSFER_STATUS_ERROR, USB_TRANSFER_STATUS_CANCELED, USB_TRANSFER_STATUS_NO_DEVICE } usb_transfer_status_t;
typedef struct usb_transfer_s {
    uint8_t *data_buffer; size_t data_buffer_size; int num_bytes, actual_num_bytes; usb_device_handle_t device_handle;
    uint8_t bEndpointAddress; usb_transfer_status_t status; uint32_t timeout_ms; void (*callback)(struct usb_transfer_s *); void *context;
} usb_transfer_t;
typedef enum { USB_HOST_CLIENT_EVENT_NEW_DEV, USB_HOST_CLIENT_EVENT_DEV_GONE } usb_host_client_event_t;
typedef struct { usb_host_client_event_t event; } usb_host_client_event_msg_t;
typedef struct { bool is_synchronous; int max_num_event_msg; struct { void (*client_event_callback)(const usb_host_client_event_msg_t *, void *); void *callback_arg; } async; } usb_host_client_config_t;
typedef struct { bool skip_phy_setup; int intr_flags; } usb_host_config_t;
#define ESP_INTR_FLAG_LEVEL1 0
#define USB_HOST_LIB_EVENT_FLAGS_NO_CLIENTS 1
esp_err_t usb_host_install(const usb_host_config_t *);
esp_err_t usb_host_lib_handle_events(TickType_t, uint32_t *);
esp_err_t usb_host_lib_set_root_port_power(bool);
esp_err_t usb_host_device_free_all(void);
esp_err_t usb_host_device_addr_list_fill(int, uint8_t *, int *);
esp_err_t usb_host_client_register(const usb_host_client_config_t *, usb_host_client_handle_t *);
esp_err_t usb_host_client_handle_events(usb_host_client_handle_t, TickType_t);
esp_err_t usb_host_device_open(usb_host_client_handle_t, uint8_t, usb_device_handle_t *);
esp_err_t usb_host_device_close(usb_host_client_handle_t, usb_device_handle_t);
esp_err_t usb_host_get_device_descriptor(usb_device_handle_t, const usb_device_desc_t **);
esp_err_t usb_host_get_active_config_descriptor(usb_device_handle_t, const usb_config_desc_t **);
const usb_ep_desc_t *usb_parse_endpoint_descriptor_by_address(const usb_config_desc_t *, uint8_t, uint8_t, uint8_t, int *);
esp_err_t usb_host_interface_claim(usb_host_client_handle_t, usb_device_handle_t, uint8_t, uint8_t);
esp_err_t usb_host_interface_release(usb_host_client_handle_t, usb_device_handle_t, uint8_t);
esp_err_t usb_host_transfer_alloc(size_t, int, usb_transfer_t **);
esp_err_t usb_host_transfer_free(usb_transfer_t *);
esp_err_t usb_host_transfer_submit(usb_transfer_t *);
esp_err_t usb_host_transfer_submit_control(usb_host_client_handle_t, usb_transfer_t *);
esp_err_t usb_host_endpoint_halt(usb_device_handle_t, uint8_t);
esp_err_t usb_host_endpoint_flush(usb_device_handle_t, uint8_t);
