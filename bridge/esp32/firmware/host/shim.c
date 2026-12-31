#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>
#include "esp_timer.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"

// A queue of fixed-size items; a semaphore is one with items of no size and room for one.
struct hq { pthread_mutex_t m; pthread_cond_t c; size_t item; int cap, n, head; unsigned char *data; };

int64_t esp_timer_get_time(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000000LL + t.tv_nsec / 1000; }

QueueHandle_t xQueueCreate(int length, size_t item)
{
    struct hq *q = calloc(1, sizeof *q);
    pthread_mutex_init(&q->m, NULL); pthread_cond_init(&q->c, NULL);
    q->item = item; q->cap = length; q->data = calloc(length, item ? item : 1);
    return q;
}
static int wait_on(struct hq *q, TickType_t ms, struct timespec *until)
{
    if (ms == 0) return 0;
    if (ms == portMAX_DELAY) return pthread_cond_wait(&q->c, &q->m) == 0;
    return pthread_cond_timedwait(&q->c, &q->m, until) == 0;
}
static struct timespec after(TickType_t ms)
{
    struct timeval now; gettimeofday(&now, NULL);
    long long ns = now.tv_usec * 1000LL + (ms == portMAX_DELAY ? 0 : ms) * 1000000LL;
    return (struct timespec){ now.tv_sec + ns / 1000000000LL, ns % 1000000000LL };
}
BaseType_t xQueueSend(QueueHandle_t q, const void *item, TickType_t ms)
{
    struct timespec until = after(ms);
    pthread_mutex_lock(&q->m);
    while (q->n == q->cap) if (!wait_on(q, ms, &until)) { pthread_mutex_unlock(&q->m); return pdFALSE; }
    if (q->item) memcpy(q->data + (size_t)((q->head + q->n) % q->cap) * q->item, item, q->item);
    q->n++;
    pthread_cond_broadcast(&q->c); pthread_mutex_unlock(&q->m);
    return pdTRUE;
}
BaseType_t xQueueReceive(QueueHandle_t q, void *item, TickType_t ms)
{
    struct timespec until = after(ms);
    pthread_mutex_lock(&q->m);
    while (q->n == 0) if (!wait_on(q, ms, &until)) { pthread_mutex_unlock(&q->m); return pdFALSE; }
    if (q->item) memcpy(item, q->data + (size_t)q->head * q->item, q->item);
    q->head = (q->head + 1) % q->cap; q->n--;
    pthread_cond_broadcast(&q->c); pthread_mutex_unlock(&q->m);
    return pdTRUE;
}
void xQueueReset(QueueHandle_t q) { pthread_mutex_lock(&q->m); q->n = 0; q->head = 0; pthread_cond_broadcast(&q->c); pthread_mutex_unlock(&q->m); }
SemaphoreHandle_t xSemaphoreCreateBinary(void) { return xQueueCreate(1, 0); }
SemaphoreHandle_t xSemaphoreCreateMutex(void) { SemaphoreHandle_t s = xQueueCreate(1, 0); xQueueSend(s, NULL, 0); return s; }
BaseType_t xSemaphoreTake(SemaphoreHandle_t s, TickType_t ms) { return xQueueReceive(s, NULL, ms); }
BaseType_t xSemaphoreGive(SemaphoreHandle_t s) { return xQueueSend(s, NULL, 0); }

typedef struct { void (*f)(void *); void *arg; } start_t;
static void *run(void *p) { start_t s = *(start_t *)p; free(p); s.f(s.arg); return NULL; }
BaseType_t xTaskCreate(void (*f)(void *), const char *name, int stack, void *arg, int priority, void *handle)
{
    (void)name; (void)stack; (void)priority; (void)handle;
    start_t *s = malloc(sizeof *s); s->f = f; s->arg = arg;
    pthread_t t;
    if (pthread_create(&t, NULL, run, s)) { free(s); return pdFALSE; }
    pthread_detach(t);
    return pdPASS;
}
void vTaskDelay(TickType_t ms) { usleep(ms * 1000); }
void vTaskDelete(void *task) { (void)task; pthread_exit(NULL); }
