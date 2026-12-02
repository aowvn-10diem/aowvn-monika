# Dọn issue `crash-moi`: đóng 3 nhóm không cần tag

Ngày lập: 01/12/2026 · Cập nhật: 02/12/2026 (sau lượt duyệt, sửa 4 điểm) · Nhánh: `loi/script-quet-a102`
· Script: `scripts/quet-luat-don.py` · Test: `scripts/test-quet-luat-don.py`

## 1. Vì sao có script này

Phiên Lỗi đã làm tay **3 lần** cùng một việc: lấy danh sách issue `crash-moi` đang mở, đọc thân issue do
bot sinh, phân loại rồi đóng những nhóm không cần chẩn đoán. Làm tay dễ sai hai chỗ:
đóng nhầm issue theo dõi **#549** và đóng nhầm báo cáo từ bản chính thức.

Theo AGENTS.md (việc lặp ≥ 2 lần phải thành script), việc này giờ gói trong một lệnh.

## 2. Phạm vi: **không** phải luật A102 đầy đủ

Luật A102 cần **hai** điều kiện: bản vá đã ở bản **chính thức** (tag) **và** số lượt quan sát không tăng
(`docs/loi/desmume-con-lai-1911.md:33`, `docs/loi/nhom-con-lai-1911.md:56`,
`docs/loi/comment-cho-duyet-1911.md:20`). Script này **không kiểm tag** (`git tag --contains`) và
**không kiểm số lượt** — nó chỉ đọc thân issue. Vì vậy **không** được gọi nó là "script A102":
nó chỉ áp **3 nhóm không cần tag**.

| Nhóm | Dấu hiệu trong thân issue (khối chữ ký bot) | Hành động |
|---|---|---|
| `khong-chinh-thuc` | đúng `Chính thức: không` | đóng `not planned`, comment mẫu "bản không chính thức" |
| `killed` | `Loại: killed` | đóng `not planned`, comment gom về **#549** |
| `noexit` | `Loại: noexit` | đóng `not planned`, comment "thiếu dữ liệu thoát" |
| `giu-mo` | còn lại, **kể cả `Chính thức: không rõ`** | **không đóng**, để đội Lỗi chẩn đoán |

Thứ tự xét: `Chính thức: không` (đúng một mình) trước, rồi `killed`, rồi `noexit`, còn lại là `giu-mo`.

**`Chính thức: không rõ` là `giu-mo`.** Khi báo cáo không kèm chứng thư, bot ghi
`Chính thức: không rõ (báo cáo không kèm chứng thư)` — cố tình **không đoán**
(`scripts/crash-issue-bot.py`, hàm `describe()`). Script cũng không đoán: chỉ chuỗi `không` đứng một mình
mới là "không chính thức"; `không rõ` ⇒ giữ mở, kể cả khi `Loại: killed`/`noexit`
(chưa rõ bản dựng thì để người xem, đóng sai nguy hiểm hơn để mở).

Luôn bỏ qua:

- **#549** — issue theo dõi tập trung nhóm `lowmem`/`killed`, không bao giờ đóng.
- Issue **không có khối chữ ký** (`<!-- aow-crash-v100 ... -->` … `<!-- /aow-crash-v100 -->`):
  không phải báo cáo do bot sinh, script không đoán.

## 3. Cách chạy

```powershell
chcp 65001; [Console]::OutputEncoding=[Text.Encoding]::UTF8
python scripts/quet-luat-don.py                 # mặc định: chỉ in bảng, KHÔNG đụng issue
python scripts/test-quet-luat-don.py            # 9 ca offline, không gọi gh thật
```

Đóng thật (chỉ khi đã đọc bảng và đồng ý):

```powershell
$env:CONFIRM_LUAT_DON="1"; python scripts/quet-luat-don.py --apply
```

## 4. Chốt an toàn

1. **Mặc định chỉ đọc.** Không có `--apply` thì script chỉ in bảng; test `test_4` khoá tính chất này
   (đúng **một** lời gọi `gh issue list`, không `view`, không `close`).
2. **Bắt buộc `CONFIRM_LUAT_DON=1`.** Thiếu biến này, `--apply` trả mã 2 và **không gọi `gh` lần nào** (`test_5`).
3. **Ghim repo.** Mọi lệnh `gh` đều thêm `--repo aowvn-10diem/aowvn-monika` (`chay_gh()`, hằng `REPO`),
   nên chạy ở thư mục nào cũng không đóng nhầm issue của repo khác (`test_8` kiểm tận argv của `subprocess`).
4. **Đọc lại state trước khi đóng.** Trước mỗi lệnh `close`, script gọi `gh issue view <số> --json state`;
   issue đã bị người khác đóng thì in `BỎ QUA #<số> — đã đóng trong lúc quét` và **không comment lần hai**
   (`con_mo()`, `test_9`).
5. **Không đóng bản chính thức.** Hàm `duoc_dong()` từ chối mọi issue ghi `Chính thức: có` mà loại không phải
   `killed`/`noexit` — kể cả khi phân loại sai nhóm.
6. **#549 và issue thiếu khối chữ ký** bị loại ở cả bước lập kế hoạch lẫn bước đóng.
7. **In rõ từng issue đã đóng** (`ĐÃ ĐÓNG #<số> — <nhóm>`) và **in tổng**; nếu một lần đóng lỗi thì ghi
   `LỖI #<số>` và trả mã 1 để không ai tưởng đã xong.

## 5. Ví dụ đầu ra (dry-run thật, 02/12/2026)

```text
Chế độ: DRY-RUN (chỉ đọc)

| Issue | Nhóm | Lõi | Loại | Chính thức | Hành động |
|---|---|---|---|---|---|
| #385 | giu-mo | kirikiroid2-yuri | native | ? | GIỮ MỞ (cần chẩn đoán) |
| #549 | bo-qua | - | - | - | bỏ qua (issue theo dõi) |
| #705 | giu-mo | melondsds | anr | có | GIỮ MỞ (cần chẩn đoán) |
| #709 | giu-mo | unknown | op-fail | có | GIỮ MỞ (cần chẩn đoán) |
| #714 | giu-mo | desmume | java | có | GIỮ MỞ (cần chẩn đoán) |
| #726 | giu-mo | citra | anr | có | GIỮ MỞ (cần chẩn đoán) |

Tổng: 6 issue mở. bo-qua=1, giu-mo=5. Sẽ đóng 0 issue khi chạy --apply.
```

`?` ở cột "Chính thức" là issue cũ (#385) không có trường `Chính thức:` — script không suy đoán, coi là giữ mở.
Cùng lệnh chạy từ thư mục khác (`C:\Users\Admin\AppData\Local\Temp`) vẫn ra đúng 6 issue của
`aowvn-10diem/aowvn-monika`, nhờ `--repo`.

## 6. Script **không** làm gì

- **Không đóng theo bản phát hành (A102).** Không kiểm `git tag --contains <sha>`, không so số lượt
  quan sát. Việc "bản vá đã vào bản chính thức + lượt không tăng ⇒ đóng" **vẫn phải làm tay hoặc bằng
  script khác**; đừng dùng script này cho việc đó.
- **Không chẩn đoán nhóm `giu-mo`.** `anr`, `native`, `core-error`, `op-fail`, `java`… vẫn cần người đọc
  chữ ký, đối chiếu bản phát hành và bản vá. Script cố tình không tự đóng nhóm này.
- **Không sửa nhãn, không gộp issue, không đóng #549**, không đụng milestone.
- **Không kiểm chứng `Chính thức: không`** với chứng thư thật; nó tin đúng những gì bot ghi trong thân issue.
  Nếu bot ghi sai thì script đóng sai — vì vậy luôn chạy dry-run trước.
- **Không tự chạy trong CI.** Đây là công cụ tay có chốt xác nhận.

## 7. Test

`scripts/test-quet-luat-don.py` chạy offline, thay `gh` bằng `unittest.mock`, gồm **9 ca**:

| Ca | Nội dung |
|---|---|
| 1 | Phân loại đúng 4 nhóm (kể cả issue thiếu trường `Chính thức`) |
| 2 | Bỏ qua #549 dù nó là `killed` |
| 3 | Bỏ qua issue thiếu khối chữ ký |
| 4 | Dry-run không phát sinh lệnh `close`/`view` nào |
| 5 | `--apply` thiếu `CONFIRM_LUAT_DON` → từ chối, không gọi `gh` |
| 6 | `--apply` đủ confirm → đóng đúng 3 nhóm, đúng mẫu comment, đúng `not planned` |
| 7 | `Chính thức: không rõ (…)` ⇒ `giu-mo`, không đóng (cả khi `Loại: killed`) |
| 8 | Mọi argv gửi cho `gh` đều có `--repo aowvn-10diem/aowvn-monika` |
| 9 | Issue đã bị đóng giữa lúc quét ⇒ bỏ qua, không comment đóng lần hai |
