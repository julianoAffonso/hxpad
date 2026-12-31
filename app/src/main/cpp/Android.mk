# The unit's USB audio (uac.h), built by ndkBuild: it comes with the NDK, so nothing else is installed.
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := hxuac
LOCAL_SRC_FILES := uac.c uac_jni.c
LOCAL_CFLAGS := -std=gnu11 -O2 -Wall -Wextra -Werror
include $(BUILD_SHARED_LIBRARY)
