/* uac.c is built with this first: the system's calls and its memory go to uac_test.c */
#pragma once
#include <poll.h>
#include <stdlib.h>
#include <time.h>
#include <errno.h>
#ifndef ETIME
#define ETIME 62
#endif
int fake_ioctl(int fd, unsigned long what, void *arg);
int fake_poll(struct pollfd *p, unsigned n, int ms);
int fake_clock(int which, struct timespec *t);
int fake_nanosleep(const struct timespec *t, struct timespec *rest);
void *fake_calloc(size_t n, size_t size);
void fake_free(void *p);
#define UAC_IOCTL fake_ioctl
#define UAC_POLL fake_poll
#define UAC_CLOCK fake_clock
#define UAC_SLEEP fake_nanosleep
#define calloc fake_calloc
#define free fake_free
