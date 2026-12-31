/* what uac.c takes of Linux's header, for the test on a computer that has none */
#pragma once
struct usbdevfs_iso_packet_desc { unsigned int length, actual_length, status; };
struct usbdevfs_urb {
    unsigned char type, endpoint;
    int status;
    unsigned int flags;
    void *buffer;
    int buffer_length, actual_length, start_frame, number_of_packets, error_count;
    unsigned int signr;
    void *usercontext;
    struct usbdevfs_iso_packet_desc iso_frame_desc[];
};
struct usbdevfs_ioctl { int ifno, ioctl_code; void *data; };
#define USBDEVFS_URB_TYPE_ISO 0
#define USBDEVFS_URB_ISO_ASAP 2
#define USBDEVFS_SUBMITURB 1001UL
#define USBDEVFS_DISCARDURB 1002UL
#define USBDEVFS_REAPURBNDELAY 1003UL
#define USBDEVFS_IOCTL 1004UL
#define USBDEVFS_CONNECT 1005
