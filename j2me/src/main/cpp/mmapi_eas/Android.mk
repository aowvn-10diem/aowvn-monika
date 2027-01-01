LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE := mmapi_eas

LOCAL_SRC_FILES = \
	eas_file.cpp \
	eas_player.cpp \
	eas_player_jni.cpp \
	eas_util.cpp \


LOCAL_CFLAGS += -O2 \

LOCAL_C_INCLUDES := $(LOCAL_PATH) \

LOCAL_ARM_MODE := arm

LOCAL_SHARED_LIBRARIES := mmapi_common

LOCAL_STATIC_LIBRARIES := sonivox

# V212: NDK r27 bỏ hỗ trợ dựng armv7 không NEON; minSdk 26 nên máy armv7 thực tế đều có NEON.

# Don't strip debug builds
ifeq ($(NDK_DEBUG),1)
    cmd-strip :=
endif

include $(BUILD_SHARED_LIBRARY)

$(call import-module,prefab/oboe)