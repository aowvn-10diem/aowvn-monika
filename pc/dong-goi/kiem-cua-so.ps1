# Mở đúng tệp .exe giao cho người dùng rồi kiểm cửa sổ: màn chào hiện ngay, góc bo tròn, không tràn màn hình ở từng tỉ lệ, kéo thanh
# tiêu đề, xếp sát mép, phóng to, F11 phủ kín màn hình, kéo đi chỗ khác thì lần sau mở lại đúng chỗ đó. Ảnh từng bước ghi vào -Ra.
param([string]$App, [string]$DuLieu, [string]$Rom, [string]$Ra)

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class CuaSo {
  public struct Khung { public int Trai, Tren, Phai, Duoi; }
  [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr h);
  [DllImport("user32.dll")] public static extern bool IsWindowArranged(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint viec, int x, int y, uint them, IntPtr nua);
  [DllImport("user32.dll")] public static extern void keybd_event(byte phim, byte ma, uint viec, IntPtr nua);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Khung k);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr sau, int x, int y, int w, int c, uint co);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int kieu);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
}
'@
New-Item -ItemType Directory -Force $Ra | Out-Null
$caiDat = "$DuLieu\AowVN Monika PC\cai-dat.properties"
$man = [System.Windows.Forms.Screen]::PrimaryScreen
$dung = $man.WorkingArea
$script:loi = @()
Write-Host "Màn hình $($man.Bounds), vùng dùng được $dung"

function Kiem($dat, $ten) { Write-Host "$(if ($dat) { 'ĐẠT' } else { 'LỖI' }): $ten"; if (-not $dat) { $script:loi += $ten } }
# Phần nhìn thấy: bỏ lề bóng đổ 14 dp (FRAME_MARGIN trong FrameUi.kt), trừ khi cửa sổ đang phóng to hay xếp sát mép.
function Khung($p, $tiLe = 1) {
  $k = [CuaSo+Khung]::new(); $h = $p.MainWindowHandle
  [void][CuaSo]::GetWindowRect($h, [ref]$k)
  if (-not [CuaSo]::IsZoomed($h) -and -not [CuaSo]::IsWindowArranged($h)) { $le = [int](14 * [double]$tiLe); $k.Trai += $le; $k.Tren += $le; $k.Phai -= $le; $k.Duoi -= $le }
  $k
}
function Chu($k) { "$($k.Trai),$($k.Tren) tới $($k.Phai),$($k.Duoi)" }
# In ảnh nhỏ vào nhật ký để xem được ngay, khỏi tải artifact: dòng "ANH|tên|phần|", ghép các phần rồi giải base64 ra tệp .webp.
function InAnh($ten) { python "$PSScriptRoot\in-anh.py" "$Ra\$ten.png" $ten }
function Chuot($x, $y, $viec = 0) { [void][CuaSo]::SetCursorPos($x, $y); if ($viec) { [CuaSo]::mouse_event($viec, 0, 0, 0, [IntPtr]::Zero) }; Start-Sleep -Milliseconds 60 }
function Bam($x, $y) { Chuot $x $y; Chuot $x $y 2; Chuot $x $y 4 }
function PhimWin($phim) { foreach ($v in 1, 3) { $ds = if ($v -eq 1) { 0x5B, $phim } else { $phim, 0x5B }; foreach ($f in $ds) { [CuaSo]::keybd_event($f, 0, $v, [IntPtr]::Zero); Start-Sleep -Milliseconds 60 } } }
function LaXanh($m) { $m.G -gt 200 -and $m.R -lt 90 -and $m.B -lt 90 }

# Nền xanh lá phủ kín màn hình: qua góc bo và bóng đổ phải thấy được nó.
$nen = Start-Process python -PassThru -ArgumentList "`"$PSScriptRoot\in-anh.py`"", '--nen'
Start-Sleep 2
function Chup($ten) {
  $b = $man.Bounds
  $anh = [System.Drawing.Bitmap]::new($b.Width, $b.Height)
  [System.Drawing.Graphics]::FromImage($anh).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
  $anh.Save("$Ra\$ten.png")
  $anh
}
function Mo($tiLe, [switch]$Do) {
  $env:LOCALAPPDATA = $DuLieu
  # Máy CI không có card đồ họa nên app vẽ bằng CPU và bỏ tranh động. Lần đo màn chào thì bắt vẽ như máy có card.
  $env:JAVA_TOOL_OPTIONS = "-Dsun.java2d.uiScale=$tiLe$(if ($Do) { ' -Dskiko.renderApi=DIRECT3D' })"
  $p = Start-Process "$App\MonikaPC.exe" -PassThru -RedirectStandardError "$Ra\loi-java.txt" -RedirectStandardOutput "$Ra\in-ra.txt"
  Remove-Item Env:JAVA_TOOL_OPTIONS
  $dongHo = [System.Diagnostics.Stopwatch]::StartNew()
  if ($Do) {
    # Tranh chào của máy Java: giữa màn hình phải có gì đó khác nền xanh trước khi cửa sổ thật hiện.
    $diem = [System.Drawing.Bitmap]::new(1, 1); $ve = [System.Drawing.Graphics]::FromImage($diem)
    while ($dongHo.ElapsedMilliseconds -lt 20000) {
      $ve.CopyFromScreen([int]($man.Bounds.Width / 2), [int]($man.Bounds.Height / 2), 0, 0, [System.Drawing.Size]::new(1, 1))
      if (-not (LaXanh $diem.GetPixel(0, 0))) { break }
      Start-Sleep -Milliseconds 20
    }
    $script:thayChao = $dongHo.ElapsedMilliseconds
    $script:coCuaSo = [bool](Get-Process MonikaPC -ErrorAction Ignore | Where-Object MainWindowTitle -eq 'AowVN Monika')
    [void](Chup 'chao-dau')
  }
  for ($i = 0; $i -lt 300; $i++) {
    Start-Sleep -Milliseconds 100
    if ($p.HasExited) { throw "App tự tắt, mã $($p.ExitCode)" }
    # Trình mở app của jpackage tự chạy lại chính nó, nên cửa sổ nằm ở tiến trình con.
    $co = Get-Process MonikaPC -ErrorAction Ignore | Where-Object MainWindowTitle -eq 'AowVN Monika' | Select-Object -First 1
    if ($co) {
      if ($Do) { $script:thayCuaSo = $dongHo.ElapsedMilliseconds; Start-Sleep -Milliseconds 100; [void](Chup 'chao') }
      Start-Sleep 6; $co.Refresh(); return $co
    }
  }
  # Không mở được: ghi đủ dấu vết để biết app đang kẹt ở đâu.
  [void](Chup "khong-mo-duoc-$tiLe")
  Get-Process | Where-Object MainWindowTitle | ForEach-Object { Write-Host "Cửa sổ đang mở: $($_.ProcessName): $($_.MainWindowTitle)" }
  Get-Content "$Ra\loi-java.txt", "$Ra\in-ra.txt" -TotalCount 60 | Write-Host
  $java = Get-Process MonikaPC | Sort-Object WorkingSet64 | Select-Object -Last 1
  & "$env:JAVA_HOME\bin\jstack.exe" $java.Id | Select-String -Pattern '^"(main|AWT-EventQueue|DefaultDispatcher)' -Context 0, 25 | Select-Object -First 4 | Out-Host
  $p.Kill($true)
  throw 'Không thấy cửa sổ của app sau 30 giây'
}
function Dong($p) { [void]$p.CloseMainWindow(); if (-not $p.WaitForExit(10000)) { $p.Kill($true); $script:loi += 'bấm nút đóng mà app không tắt' } }
function CaiDat($them) {
  New-Item -ItemType Directory -Force (Split-Path $caiDat) | Out-Null
  Set-Content $caiDat (@("thuMucGame=$($Rom.Replace('\', '/'))", 'giaoDien=DARK') + $them) -Encoding ascii
}

foreach ($tiLe in '1', '1.25', '1.5', '2') {
  CaiDat @()
  $p = Mo $tiLe -Do:($tiLe -eq '1')
  $k = Khung $p $tiLe
  $anh = Chup "ti-le-$tiLe"
  # Cỡ quy đổi theo tỉ lệ có thể lệch một điểm ảnh.
  $trong = $k.Trai -ge $dung.Left - 1 -and $k.Tren -ge $dung.Top - 1 -and $k.Phai -le $dung.Right + 1 -and $k.Duoi -le $dung.Bottom + 1
  Kiem $trong "tỉ lệ $tiLe, cửa sổ $(Chu $k) nằm trong màn hình"
  $mau = $anh.GetPixel([int](($k.Trai + $k.Phai) / 2), $k.Tren + 6)
  Kiem ($mau.Name -eq 'ff141315') "tỉ lệ $tiLe, thanh tiêu đề màu $($mau.Name), cần ff141315"
  # Bằng chứng tỉ lệ có tác dụng thật: ở 100% cửa sổ đủ rộng nên thanh trái rộng 212 điểm, từ 125% thì thu gọn dưới 170 điểm.
  $cot = $anh.GetPixel($k.Trai + 190, $k.Tren + 37).Name
  Kiem ($cot -eq $(if ($tiLe -eq '1') { 'ff1e1d1f' } else { 'ff141315' })) "tỉ lệ $tiLe, điểm cách mép trái 190 có màu $cot"
  # Bốn góc: điểm ngoài cùng thấy nền xanh phía sau, vào trong một chút là màu app.
  $r = [int](14 * [double]$tiLe)
  $goc = foreach ($g in @($k.Trai, $k.Tren, 1, 1), @(($k.Phai - 1), $k.Tren, -1, 1), @($k.Trai, ($k.Duoi - 1), 1, -1), @(($k.Phai - 1), ($k.Duoi - 1), -1, -1)) {
    (LaXanh $anh.GetPixel($g[0] + $g[2], $g[1] + $g[3])) -and -not (LaXanh $anh.GetPixel($g[0] + $g[2] * $r, $g[1] + $g[3] * $r))
  }
  Kiem ($goc -notcontains $false) "tỉ lệ $tiLe, bốn góc bo tròn: $($goc -join ', ')"
  if ($tiLe -eq '1') {
    Write-Host "Màn chào hiện sau $($script:thayChao) ms, cửa sổ sau $($script:thayCuaSo) ms"
    Kiem (-not $script:coCuaSo) 'màn chào hiện trước khi cửa sổ sẵn sàng'
    $chao = [System.Drawing.Bitmap]::new("$Ra\chao.png")
    $giua = $chao.GetPixel([int](($k.Trai + $k.Phai) / 2), [int]($k.Tren + ($k.Duoi - $k.Tren) * 0.41)) # mặt mèo tay cầm, gần như trắng
    Kiem ($giua.R -gt 220 -and $giua.G -gt 205 -and $giua.B -gt 205) "màn chào trong cửa sổ, giữa tranh màu $($giua.Name)"
    InAnh 'chao-dau'; InAnh 'chao'
  }
  if ($tiLe -in '1', '1.5') { InAnh "ti-le-$tiLe" }
  Dong $p
}

# Để cửa sổ ở chỗ khác, mở lại phải đúng chỗ và cỡ đó.
CaiDat @()
$p = Mo '1'
[void][CuaSo]::SetWindowPos($p.MainWindowHandle, [IntPtr]::Zero, 90, 40, 700, 520, 0x14)
Start-Sleep 2
$a = [CuaSo+Khung]::new(); [void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$a)
Dong $p
Get-Content $caiDat | Write-Host
$p = Mo '1'
$b = [CuaSo+Khung]::new(); [void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$b)
Kiem ($a.Trai -eq $b.Trai -and $a.Tren -eq $b.Tren -and $a.Phai -eq $b.Phai -and $a.Duoi -eq $b.Duoi) "nhớ chỗ: trước $($a.Trai),$($a.Tren),$($a.Phai),$($a.Duoi), sau $($b.Trai),$($b.Tren),$($b.Phai),$($b.Duoi)"
[void](Chup 'mo-lai')

[void][CuaSo]::SetForegroundWindow($p.MainWindowHandle)
Start-Sleep 1

# Khung tự vẽ vẫn phải kéo, xếp sát mép và phóng to như cửa sổ thường của Windows.
$k = Khung $p; $x = [int](($k.Trai + $k.Phai) / 2); $y = $k.Tren + 15
Chuot $x $y; Chuot $x $y 2
foreach ($i in 1..10) { Chuot ($x + 6 * $i) ($y + 5 * $i) }
Chuot ($x + 60) ($y + 50) 4; Start-Sleep 1
$moi = Khung $p
Kiem ([Math]::Abs($moi.Trai - $k.Trai - 60) -le 2 -and [Math]::Abs($moi.Tren - $k.Tren - 50) -le 2) "kéo thanh tiêu đề: từ $(Chu $k) sang $(Chu $moi)"
PhimWin 0x25; Start-Sleep 2
$dongHo = [System.Diagnostics.Stopwatch]::StartNew()
do { $xep = Khung $p; $anh = Chup 'xep-sat-mep'; $gocXep = $anh.GetPixel($xep.Trai + 1, $xep.Tren + 1); Start-Sleep -Milliseconds 200 } while ((LaXanh $gocXep) -and $dongHo.ElapsedMilliseconds -lt 5000)
Kiem ([CuaSo]::IsWindowArranged($p.MainWindowHandle) -and $xep.Trai -eq $dung.Left -and $xep.Tren -eq $dung.Top -and $xep.Duoi -eq $dung.Bottom) "phím Windows + trái: cửa sổ $(Chu $xep)"
Kiem (-not (LaXanh $gocXep)) "xếp sát mép thì góc vuông, không có lề: góc màu $($gocXep.Name) sau $($dongHo.ElapsedMilliseconds) ms"
if (LaXanh $gocXep) { InAnh 'xep-sat-mep' }
[System.Windows.Forms.SendKeys]::SendWait('{ESC}'); Start-Sleep 1
[void][CuaSo]::ShowWindow($p.MainWindowHandle, 9); [void][CuaSo]::SetForegroundWindow($p.MainWindowHandle); Start-Sleep 1
$k = Khung $p
Bam ($k.Phai - 66) ($k.Tren + 15); Start-Sleep 2
$anh = Chup 'phong-to'
Kiem ([CuaSo]::IsZoomed($p.MainWindowHandle)) 'bấm nút phóng to'
Kiem ($anh.GetPixel($dung.Left, $dung.Top).Name -eq 'ff1e1d1f' -and $anh.GetPixel($dung.Right - 1, $dung.Bottom - 1).Name -eq 'ff141315') "phóng to phủ kín vùng dùng được, góc $($anh.GetPixel($dung.Left, $dung.Top).Name)"
Bam ($dung.Right - 66) ($dung.Top + 15); Start-Sleep 2
$lai = Khung $p
Kiem ((Chu $lai) -eq (Chu $k)) "bấm lần nữa thì thu lại: $(Chu $lai)"
$a = $null; $a = [CuaSo+Khung]::new(); [void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$a)
[System.Windows.Forms.SendKeys]::SendWait('^4')
Start-Sleep 1
[void](Chup 'cai-dat')
[System.Windows.Forms.SendKeys]::SendWait('^1{F11}')
Start-Sleep 3
[void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$b)
[void](Chup 'toan-man-hinh')
Kiem ($b.Trai -le 0 -and $b.Tren -le 0 -and $b.Phai -ge $man.Bounds.Width -and $b.Duoi -ge $man.Bounds.Height) "F11: khung $($b.Trai),$($b.Tren),$($b.Phai),$($b.Duoi)"
[System.Windows.Forms.SendKeys]::SendWait('{ESC}')
Start-Sleep 2
[void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$b)
Kiem ($a.Trai -eq $b.Trai -and $a.Phai -eq $b.Phai -and $a.Duoi -eq $b.Duoi) "Esc trả lại cửa sổ cũ: $($b.Trai),$($b.Tren),$($b.Phai),$($b.Duoi)"
$k = Khung $p; $anh = Chup 'sau-f11'
Kiem ((LaXanh $anh.GetPixel($k.Phai - 2, $k.Tren + 1)) -and (LaXanh $anh.GetPixel($k.Phai + 12, $k.Tren + 200))) "ra khỏi toàn màn hình vẫn bo góc và trong suốt quanh cửa sổ: $($anh.GetPixel($k.Phai + 12, $k.Tren + 200).Name)"
Dong $p

# Trang chủ với bài thật từ aow.vn. Mạng hay trang web hỏng không phải lỗi của app nên chỉ ghi chú, không làm đỏ.
# Chưa chọn gì trong Cài đặt: bản chính chủ phải tự hiện bài.
CaiDat @()
$p = Mo '1'
Start-Sleep 8
$anh = Chup 'trang-chu'
$mau = @{}
for ($x = 240; $x -lt 1000; $x += 5) { for ($y = 60; $y -lt 380; $y += 5) { $mau[$anh.GetPixel($x, $y).ToArgb()] = 1 } }
$bai = Get-ChildItem "$DuLieu\AowVN Monika PC\bo-dem" -Filter 'feed-*.json' -ErrorAction Ignore
$hinh = Get-ChildItem "$DuLieu\AowVN Monika PC\bo-dem\anh" -ErrorAction Ignore
Write-Host "GHI CHÚ: Trang chủ tải $(@($bai).Count) danh sách, $(@($hinh).Count) ảnh, vùng thẻ lớn có $($mau.Count) màu"
Get-Content "$DuLieu\AowVN Monika PC\nhat-ky\bai-viet.txt", "$Ra\loi-java.txt" -ErrorAction Ignore | Select-Object -First 20 | Write-Host
if (-not $bai) { curl.exe -sSL -m 20 -A MonikaPC -o NUL -w 'curl: HTTP %{http_code}, %{num_redirects} lần chuyển, tới %{url_effective}, %{size_download} byte\n' 'https://www.aow.vn/feeds/posts/summary?alt=json&max-results=3' 2>&1 | Write-Host }
Dong $p

# Người dùng chọn khung gốc trong Cài đặt thì mọi thứ về như cũ.
CaiDat @('khungBoGoc=false')
$p = Mo '1'
$anh = Chup 'khung-goc'; $k = [CuaSo+Khung]::new(); [void][CuaSo]::GetWindowRect($p.MainWindowHandle, [ref]$k)
Write-Host "Khung gốc: $(Chu $k), $(Get-Content "$DuLieu\AowVN Monika PC\nhat-ky\cua-so.txt")"
Kiem ($anh.GetPixel($k.Trai + 30, $k.Tren + 60).Name -in 'ff1e1d1f', 'ff141315') 'khung gốc của Windows vẫn dùng được'
Dong $p
$nen.Kill()

if ($script:loi) { Write-Host "LỖI: $($script:loi -join '; ')"; exit 1 }
Write-Host 'ĐẠT: cửa sổ'
