#pragma once
#include "FreeRTOS.h"
BaseType_t xTaskCreate(void (*f)(void *), const char *name, int stack, void *arg, int priority, void *handle);
void vTaskDelay(TickType_t ms);
void vTaskDelete(void *task);
