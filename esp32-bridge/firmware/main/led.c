#include "hxb.h"
#include "driver/gpio.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "sdkconfig.h"

// One LED says what the bridge is doing; one button (BOOT) says what to do:
//   hold 3 s ........ forget the Wi-Fi and start the board's own network (setup)
// LED: fast blink = setup network up; one short blink a second = no Wi-Fi yet; two = Wi-Fi but no unit; steady = unit ready; off-on-off... fast double = an app is connected
static volatile hxb_state_t state = LED_NO_WIFI;
void led_set(hxb_state_t s) { state = s; }

static void set(int on) { if (CONFIG_HXB_LED_GPIO >= 0) gpio_set_level(CONFIG_HXB_LED_GPIO, on); }

static void task(void *arg)
{
    int64_t held = 0;
    for (int tick = 0;; tick++) {       // 100 ms a tick, ten to a cycle
        int c = tick % 10;
        switch (state) {
        case LED_SETUP:   set(tick & 1); break;                         // 5 blinks a second
        case LED_NO_WIFI: set(c == 0); break;                           // a short blink
        case LED_NO_UNIT: set(c == 0 || c == 2); break;                 // two short blinks
        case LED_READY:   set(1); break;                                // steady
        case LED_IN_USE:  set(c != 0 && c != 5); break;                 // mostly on, two gaps
        }
        if (CONFIG_HXB_BUTTON_GPIO >= 0 && gpio_get_level(CONFIG_HXB_BUTTON_GPIO) == 0) {
            if (!held) held = esp_timer_get_time();
            else if (esp_timer_get_time() - held > 3000000) { wifi_forget_and_restart(); held = 0; }
        } else held = 0;
        vTaskDelay(pdMS_TO_TICKS(100));
    }
}

void led_start(void)
{
    if (CONFIG_HXB_LED_GPIO >= 0) { gpio_reset_pin(CONFIG_HXB_LED_GPIO); gpio_set_direction(CONFIG_HXB_LED_GPIO, GPIO_MODE_OUTPUT); }
    if (CONFIG_HXB_BUTTON_GPIO >= 0) { gpio_reset_pin(CONFIG_HXB_BUTTON_GPIO); gpio_set_direction(CONFIG_HXB_BUTTON_GPIO, GPIO_MODE_INPUT); gpio_set_pull_mode(CONFIG_HXB_BUTTON_GPIO, GPIO_PULLUP_ONLY); }
    xTaskCreate(task, "led", 2048, NULL, 2, NULL);
}
