// Bản giả cho test trên máy tính: log ra stderr khi MONIKA_LOG=1, và giữ lại dòng cuối để test đọc.
#pragma once
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <string>
enum { ANDROID_LOG_VERBOSE = 2, ANDROID_LOG_DEBUG, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR, ANDROID_LOG_FATAL };
int __android_log_vprint(int level, const char* tag, const char* fmt, va_list args);
int __android_log_print(int level, const char* tag, const char* fmt, ...) __attribute__((format(printf, 3, 4)));
