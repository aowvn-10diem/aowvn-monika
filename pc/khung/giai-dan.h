/*
 * Chơi trong lúc còn đang giải nén (V217 mục 13). Chỉ khung.c dùng tệp này.
 *
 * Đĩa PS1 nén trong .zip có khi 600 MB, giải nén trọn mất mấy giây, mà game chỉ đọc vài trăm KB mỗi giây. Nên Monika tạo sẵn tệp đủ cỡ, vừa ghi
 * dần từ đầu tới cuối vừa báo đã ghi tới đâu (gói G), còn lõi đọc đĩa qua các hàm ở đây: chỗ nào chưa ghi tới thì chờ.
 * Mở game với mỗi tệp một dòng "dan=<cỡ>\t<tên tệp>". Không có dòng nào thì lõi tự đọc tệp như thường.
 */
typedef struct { const char *name; int64_t size, done; } Growing; /* done: đã ghi tới byte nào; -1 là giải nén hỏng */
static Growing growing[128];
static int growing_count;
static pthread_cond_t grown = PTHREAD_COND_INITIALIZER; /* dùng chung in_lock */
static bool leaving;                                    /* người chơi đã bấm thoát: đừng chờ nữa */
static double grow_waited;
static long grow_waits;

struct retro_vfs_file_handle { FILE *file; char *path; Growing *from; int64_t at, size; bool wrote; };

static const char *tail_name(const char *path) {
  const char *name = path;
  for (; *path; path++) if (*path == '/' || *path == '\\') name = path + 1;
  return name;
}
static Growing *growing_named(const char *path) {
  for (int i = 0; i < growing_count; i++) if (!strcmp(growing[i].name, tail_name(path))) return &growing[i];
  return NULL;
}
/** Dòng "<số>\t<tên>". */
static const char *number_name(char *text, int64_t *number) {
  char *tab = strchr(text, '\t');
  if (!tab) return NULL;
  *tab = 0;
  *number = strtoll(text, NULL, 10);
  return tab + 1;
}
static void growing_open(char *wish) {
  int64_t size;
  const char *name = number_name(wish, &size);
  if (name && growing_count < (int)(sizeof growing / sizeof *growing)) growing[growing_count++] = (Growing){copy_text(name), size, 0};
}
/** Gói G, trên luồng đọc, đang giữ in_lock. */
static void growing_told(char *text) {
  int64_t done;
  const char *name = number_name(text, &done);
  Growing *g = name ? growing_named(name) : NULL;
  if (g) g->done = done;
  pthread_cond_broadcast(&grown);
}
/** Chờ tới khi tệp có đủ [need] byte đầu. */
static bool grow_to(Growing *g, int64_t need) {
  if (need > g->size) need = g->size;
  pthread_mutex_lock(&in_lock);
  double began = g->done < need ? now() : 0;
  while (g->done >= 0 && g->done < need && !leaving && !in_closed) pthread_cond_wait(&grown, &in_lock);
  bool ok = g->done >= need;
  pthread_mutex_unlock(&in_lock);
  if (began > 0) { grow_waits++; grow_waited += now() - began; }
  return ok;
}

static int seek_file(FILE *f, int64_t to, int from) {
#ifdef _WIN32
  return _fseeki64(f, to, from);
#else
  return fseeko(f, (off_t)to, from);
#endif
}
static int64_t tell_file(FILE *f) {
#ifdef _WIN32
  return _ftelli64(f);
#else
  return (int64_t)ftello(f);
#endif
}
static const char *RETRO_CALLCONV file_path(struct retro_vfs_file_handle *h) { return h->path; }
static struct retro_vfs_file_handle *RETRO_CALLCONV file_open(const char *path, unsigned mode, unsigned hints) {
  (void)hints;
  bool write = mode & RETRO_VFS_FILE_ACCESS_WRITE, keep = mode & RETRO_VFS_FILE_ACCESS_UPDATE_EXISTING;
  FILE *f = open_file(path, !write ? "rb" : keep ? "r+b" : mode & RETRO_VFS_FILE_ACCESS_READ ? "w+b" : "wb");
  if (!f) return NULL;
  struct retro_vfs_file_handle *h = have(calloc(1, sizeof *h));
  h->file = f;
  h->path = copy_text(path);
  h->from = write ? NULL : growing_named(path);
  seek_file(f, 0, SEEK_END);
  h->size = h->from ? h->from->size : tell_file(f);
  seek_file(f, 0, SEEK_SET);
  if (h->from) setvbuf(f, NULL, _IONBF, 0); /* không đọc lố vào chỗ chưa ghi */
  return h;
}
static int RETRO_CALLCONV file_close(struct retro_vfs_file_handle *h) {
  int r = fclose(h->file);
  free(h->path); free(h);
  return r ? -1 : 0;
}
static int64_t RETRO_CALLCONV file_size(struct retro_vfs_file_handle *h) { return h->size; }
static int64_t RETRO_CALLCONV file_tell(struct retro_vfs_file_handle *h) { return h->at; }
static int64_t RETRO_CALLCONV file_seek(struct retro_vfs_file_handle *h, int64_t offset, int from) {
  int64_t to = offset + (from == RETRO_VFS_SEEK_POSITION_CURRENT ? h->at : from == RETRO_VFS_SEEK_POSITION_END ? h->size : 0);
  if (to < 0 || seek_file(h->file, to, SEEK_SET)) return -1;
  h->wrote = false;
  return h->at = to;
}
static int64_t RETRO_CALLCONV file_read(struct retro_vfs_file_handle *h, void *to, uint64_t size) {
  if (h->from && !grow_to(h->from, h->at + (int64_t)size)) return -1;
  if (h->wrote) { seek_file(h->file, h->at, SEEK_SET); h->wrote = false; } /* C đòi phải nhảy một lần giữa ghi và đọc */
  size_t n = fread(to, 1, size, h->file);
  h->at += (int64_t)n;
  return (int64_t)n;
}
static int64_t RETRO_CALLCONV file_write(struct retro_vfs_file_handle *h, const void *from, uint64_t size) {
  if (!h->wrote) { seek_file(h->file, h->at, SEEK_SET); h->wrote = true; }
  size_t n = fwrite(from, 1, size, h->file);
  h->at += (int64_t)n;
  if (h->at > h->size) h->size = h->at;
  return n == size ? (int64_t)n : -1;
}
static int RETRO_CALLCONV file_flush(struct retro_vfs_file_handle *h) { return fflush(h->file) ? -1 : 0; }
static int RETRO_CALLCONV file_remove(const char *path) {
#ifdef _WIN32
  wchar_t *p = wide(path);
  int r = _wremove(p);
  free(p);
  return r ? -1 : 0;
#else
  return remove(path) ? -1 : 0;
#endif
}
static int RETRO_CALLCONV file_rename(const char *from, const char *to) { return replace_file(from, to) ? 0 : -1; }
static struct retro_vfs_interface files = {file_path, file_open, file_close, file_size, file_tell, file_seek, file_read, file_write, file_flush, file_remove, file_rename,
  NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL};
/** Lõi xin cách đọc tệp. Chỉ đưa khi có tệp đang giải nén, lúc khác để lõi tự đọc. */
static bool files_lend(struct retro_vfs_interface_info *i) {
  if (!growing_count) return false;
  if (i->required_interface_version > 1) { fprintf(stderr, "[khung] lõi đòi cách đọc tệp đời %u\n", i->required_interface_version); return false; }
  i->required_interface_version = 1;
  i->iface = &files;
  return true;
}
