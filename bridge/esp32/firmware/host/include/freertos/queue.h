#pragma once
#include <stddef.h>
#include "FreeRTOS.h"
typedef struct hq *QueueHandle_t;
QueueHandle_t xQueueCreate(int length, size_t item);
BaseType_t xQueueSend(QueueHandle_t q, const void *item, TickType_t wait);
BaseType_t xQueueReceive(QueueHandle_t q, void *item, TickType_t wait);
void xQueueReset(QueueHandle_t q);
