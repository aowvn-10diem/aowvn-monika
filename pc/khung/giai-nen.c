/*
 * Giải nén tệp .zip nhanh cho Monika (V217 mục 15). Máy Java giải nén từng khúc nhỏ rồi chép qua lại; ở đây tệp nén và tệp ra đều được ánh xạ
 * thẳng vào bộ nhớ nên libdeflate giải một mạch. Là tiến trình riêng: tệp nén hỏng hay ổ mạng đứt giữa chừng chỉ làm hỏng tiến trình này.
 *
 * Đọc ở stdin, chữ UTF-8: dòng đầu là đường dẫn tệp .zip, mỗi dòng sau là <thứ tự trong mục lục>\t<cỡ>\t<crc32>\t<tệp ra>.
 * Thoát 0 là mọi tệp đã ra đủ và đúng mã kiểm. Mã khác thì Monika tự giải nén bằng cách cũ, nên gặp gì lạ cứ thoát.
 */
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "libdeflate.h"

enum { MOST = 4096, THREADS = 4 };
typedef struct { const uint8_t *at; uint64_t size; } View;
typedef struct { const uint8_t *packed; uint64_t packed_size, size; uint32_t crc; unsigned method; const char *to; } Job;

static _Noreturn void quit(const char *why) { fprintf(stderr, "[giai-nen] %s\n", why); fflush(stderr); _Exit(1); }

#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#include <windows.h>
static wchar_t *wide(const char *text) {
  int n = MultiByteToWideChar(CP_UTF8, 0, text, -1, NULL, 0);
  wchar_t *out = n > 0 ? malloc((size_t)n * sizeof *out) : NULL;
  if (!out) quit("đường dẫn lạ");
  MultiByteToWideChar(CP_UTF8, 0, text, -1, out, n);
  return out;
}
static View map_in(const char *path) {
  HANDLE file = CreateFileW(wide(path), GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_FLAG_SEQUENTIAL_SCAN, NULL);
  LARGE_INTEGER size;
  if (file == INVALID_HANDLE_VALUE || !GetFileSizeEx(file, &size) || !size.QuadPart) quit("không mở được tệp nén");
  HANDLE map = CreateFileMappingW(file, NULL, PAGE_READONLY, 0, 0, NULL);
  const uint8_t *at = map ? MapViewOfFile(map, FILE_MAP_READ, 0, 0, 0) : NULL;
  if (!at) quit("không ánh xạ được tệp nén");
  return (View){at, (uint64_t)size.QuadPart};
}
/** Tạo tệp đúng cỡ; thiếu chỗ trên đĩa thì biết ngay ở đây. */
static uint8_t *map_out(const char *path, uint64_t size, HANDLE *file) {
  LARGE_INTEGER end = {.QuadPart = (LONGLONG)size};
  *file = CreateFileW(wide(path), GENERIC_READ | GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
  if (*file == INVALID_HANDLE_VALUE || !SetFilePointerEx(*file, end, NULL, FILE_BEGIN) || !SetEndOfFile(*file)) quit("không tạo được tệp ra");
  if (!size) return NULL;
  HANDLE map = CreateFileMappingW(*file, NULL, PAGE_READWRITE, 0, 0, NULL);
  uint8_t *at = map ? MapViewOfFile(map, FILE_MAP_WRITE, 0, 0, 0) : NULL;
  if (!at) quit("không ánh xạ được tệp ra");
  CloseHandle(map);
  return at;
}
static void unmap_out(uint8_t *at, uint64_t size, HANDLE file) { (void)size; if (at) UnmapViewOfFile(at); CloseHandle(file); }
#else
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
typedef int HANDLE;
static View map_in(const char *path) {
  int file = open(path, O_RDONLY);
  struct stat about;
  if (file < 0 || fstat(file, &about) || !about.st_size) quit("không mở được tệp nén");
  const uint8_t *at = mmap(NULL, (size_t)about.st_size, PROT_READ, MAP_SHARED, file, 0);
  if (at == MAP_FAILED) quit("không ánh xạ được tệp nén");
  return (View){at, (uint64_t)about.st_size};
}
static uint8_t *map_out(const char *path, uint64_t size, HANDLE *file) {
  *file = open(path, O_RDWR | O_CREAT | O_TRUNC, 0644);
  if (*file < 0 || (size && posix_fallocate(*file, 0, (off_t)size))) quit("không tạo được tệp ra");
  if (!size) return NULL;
  uint8_t *at = mmap(NULL, (size_t)size, PROT_READ | PROT_WRITE, MAP_SHARED, *file, 0);
  if (at == MAP_FAILED) quit("không ánh xạ được tệp ra");
  return at;
}
static void unmap_out(uint8_t *at, uint64_t size, HANDLE file) { if (at) munmap(at, (size_t)size); close(file); }
#endif

/* ---- Mục lục của tệp .zip. Mọi số đều do tệp nói ra nên phải kiểm trước khi dùng ---- */
static View zip;
static uint64_t number(uint64_t at, int bytes) {
  if (at > zip.size || zip.size - at < (uint64_t)bytes) quit("mục lục bị cắt cụt");
  uint64_t v = 0;
  for (int i = bytes; i--;) v = v << 8 | zip.at[at + (uint64_t)i];
  return v;
}
/** Chỗ đầu mục lục, và phần thừa đứng trước tệp .zip (tệp tự bung) mà mọi con số chỉ chỗ trong mục lục không tính tới. */
static uint64_t directory(uint64_t *extra) {
  if (zip.size < 22) quit("không phải tệp .zip");
  uint64_t end = zip.size - 22, lowest = end > 0xFFFF ? end - 0xFFFF : 0;
  while (number(end, 4) != 0x06054B50 || end + 22 + number(end + 20, 2) != zip.size) if (end-- == lowest) quit("không thấy mục lục");
  uint64_t size = number(end + 12, 4), from = number(end + 16, 4), stop = end;
  if ((size == 0xFFFFFFFF || from == 0xFFFFFFFF || number(end + 10, 2) == 0xFFFF) && end >= 20 && number(end - 20, 4) == 0x07064B50) {
    stop = number(end - 12, 8);
    if (number(stop, 4) != 0x06064B50) quit("mục lục zip64 lạ");
    size = number(stop + 40, 8);
    from = number(stop + 48, 8);
  }
  if (size > stop || from > stop - size) quit("mục lục nằm ngoài tệp");
  *extra = stop - size - from;
  return stop - size;
}
/** Số thật của một mục lớn hơn 4 GB nằm ở phần phụ, chỉ gồm những số mà chỗ chính ghi toàn bit 1. */
static void wide_numbers(uint64_t at, uint64_t end, uint64_t *size, uint64_t *packed, uint64_t *where) {
  while (at + 4 <= end) {
    uint64_t kind = number(at, 2), next = at + 4 + number(at + 2, 2);
    at += 4;
    if (kind == 1) {
      uint64_t *all[] = {size, packed, where};
      for (int i = 0; i < 3; i++) if (*all[i] == 0xFFFFFFFF) { if (at + 8 > next) quit("phần zip64 thiếu số"); *all[i] = number(at, 8); at += 8; }
      return;
    }
    at = next;
  }
}

static Job jobs[MOST];
static int job_count;
static atomic_int job_next;

static void unpack(const Job *job) {
  HANDLE file;
  uint8_t *out = map_out(job->to, job->size, &file);
  if (job->method == 0) {
    if (job->packed_size != job->size) quit("mục không nén mà hai cỡ khác nhau");
    if (out) memcpy(out, job->packed, job->size);
  } else if (out) {
    struct libdeflate_decompressor *inflate = libdeflate_alloc_decompressor();
    if (!inflate || libdeflate_deflate_decompress(inflate, job->packed, job->packed_size, out, job->size, NULL) != LIBDEFLATE_SUCCESS) quit("dữ liệu nén hỏng");
    libdeflate_free_decompressor(inflate);
  }
  if (libdeflate_crc32(0, out, out ? job->size : 0) != job->crc) quit("sai mã kiểm");
  unmap_out(out, job->size, file);
}
static void *work(void *unused) {
  (void)unused;
  for (int i; (i = atomic_fetch_add(&job_next, 1)) < job_count;) unpack(&jobs[i]);
  return NULL;
}

/** Một dòng ở stdin, cấp mới mỗi lần; NULL là hết. */
static char *row(void) {
  size_t n = 0, room = 256;
  char *text = malloc(room);
  int c = 0;
  while (text && (c = getchar()) != EOF && c != '\n') { text[n++] = (char)c; if (n == room) text = realloc(text, room *= 2); }
  if (!text) quit("hết bộ nhớ");
  text[n] = 0;
  return c == EOF && !n ? NULL : text;
}

int main(void) {
#ifdef _WIN32
  _setmode(_fileno(stdin), _O_BINARY);
  SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOGPFAULTERRORBOX); /* hỏng thì im lặng thoát, không hiện hộp báo của Windows */
#endif
  char *path = row();
  if (!path) quit("thiếu tên tệp nén");
  zip = map_in(path);
  uint64_t extra, at = directory(&extra);
  long entry = 0;
  for (char *line; (line = row());) {
    char *rest;
    long want = strtol(line, &rest, 10);
    uint64_t size = strtoull(rest, &rest, 10);
    uint32_t crc = (uint32_t)strtoul(rest, &rest, 10);
    if (*rest != '\t' || want < entry || job_count == MOST) quit("lời dặn lạ");
    for (;; entry++) {
      if (number(at, 4) != 0x02014B50) quit("mục lục ngắn hơn lời dặn");
      uint64_t names = at + 46, after_name = names + number(at + 28, 2), after = after_name + number(at + 30, 2);
      uint64_t next = after + number(at + 32, 2);
      if (entry < want) { at = next; continue; }
      uint64_t packed = number(at + 20, 4), full = number(at + 24, 4), where = number(at + 42, 4);
      wide_numbers(after_name, after, &full, &packed, &where);
      unsigned method = (unsigned)number(at + 10, 2);
      if (number(at + 8, 2) & 1 || (method != 0 && method != 8)) quit("kiểu nén này phải giải bằng cách cũ");
      if (full != size || number(at + 16, 4) != crc) quit("mục lục khác với lời dặn");
      if (where > zip.size || (where += extra) > zip.size || number(where, 4) != 0x04034B50) quit("không thấy ruột của mục");
      uint64_t data = where + 30 + number(where + 26, 2) + number(where + 28, 2);
      if (data > zip.size || packed > zip.size - data) quit("ruột nằm ngoài tệp");
      jobs[job_count++] = (Job){zip.at + data, packed, full, crc, method, rest + 1};
      at = next;
      entry++;
      break;
    }
  }
  pthread_t threads[THREADS];
  int n = job_count < THREADS ? job_count : THREADS;
  for (int i = 1; i < n; i++) if (pthread_create(&threads[i], NULL, work, NULL)) quit("không mở được luồng");
  work(NULL);
  for (int i = 1; i < n; i++) pthread_join(threads[i], NULL);
  return 0;
}
