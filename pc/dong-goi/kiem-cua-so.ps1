# Mở đúng tệp .exe giao cho người dùng rồi kiểm cửa sổ: không tràn màn hình ở từng tỉ lệ, thanh tiêu đề đúng màu app,
# F11 phủ kín màn hình, kéo đi chỗ khác thì lần sau mở lại đúng chỗ đó. Ảnh từng bước ghi vào -Ra.
param([string]$App, [string]$DuLieu, [string]$Rom, [string]$Ra)

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class CuaSo {
  public struct Khung { public int Trai, Tren, Phai, Duoi; }
  [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr h, int id, out Khung k, int co);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Khung k);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr sau, int x, int y, int w, int c, uint co);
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
function Khung($p) { $k = [CuaSo+Khung]::new(); [void][CuaSo]::DwmGetWindowAttribute($p.MainWindowHandle, 9, [ref]$k, 16); $k } # viền thấy được, không tính bóng
function Chup($ten) {
  $b = $man.Bounds
  $anh = [System.Drawing.Bitmap]::new($b.Width, $b.Height)
  [System.Drawing.Graphics]::FromImage($anh).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
  $anh.Save("$Ra\$ten.png")
  $anh
}
function Mo($tiLe) {
  $env:LOCALAPPDATA = $DuLieu
  $env:JAVA_TOOL_OPTIONS = "-Dsun.java2d.uiScale=$tiLe"
  $p = Start-Process "$App\MonikaPC.exe" -PassThru -RedirectStandardError "$Ra\loi-java.txt" -RedirectStandardOutput "$Ra\in-ra.txt"
  Remove-Item Env:JAVA_TOOL_OPTIONS
  for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Milliseconds 500
    if ($p.HasExited) { throw "App tự tắt, mã $($p.ExitCode)" }
    # Trình mở app của jpackage tự chạy lại chính nó, nên cửa sổ nằm ở tiến trình con.
    $co = Get-Process MonikaPC -ErrorAction Ignore | Where-Object MainWindowTitle -eq 'AowVN Monika' | Select-Object -First 1
    if ($co) { Start-Sleep 6; $co.Refresh(); return $co }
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
  $p = Mo $tiLe
  $k = Khung $p
  $anh = Chup "ti-le-$tiLe"
  $trong = $k.Trai -ge $dung.Left -and $k.Tren -ge $dung.Top -and $k.Phai -le $dung.Right + 1 -and $k.Duoi -le $dung.Bottom + 1
  Kiem $trong "tỉ lệ $tiLe, cửa sổ $($k.Trai),$($k.Tren) tới $($k.Phai),$($k.Duoi) nằm trong màn hình"
  $mau = $anh.GetPixel([int](($k.Trai + $k.Phai) / 2), $k.Tren + 6)
  Kiem ($mau.R -eq 0x1E -and $mau.G -eq 0x1D -and $mau.B -eq 0x1F) "tỉ lệ $tiLe, thanh tiêu đề màu $($mau.Name), cần ff1e1d1f"
  # Bằng chứng tỉ lệ có tác dụng thật: ở 100% cửa sổ đủ rộng nên thanh trái rộng 212 điểm, từ 125% thì thu gọn dưới 170 điểm.
  # Lấy điểm ngay dưới thanh tiêu đề: chỗ đó luôn trống, còn thấp hơn thì có thể trúng thẻ game cùng màu với thanh trái.
  $cot = $anh.GetPixel($k.Trai + 190, $k.Tren + 37).Name
  Kiem ($cot -eq $(if ($tiLe -eq '1') { 'ff1e1d1f' } else { 'ff141315' })) "tỉ lệ $tiLe, điểm cách mép trái 190 có màu $cot"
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

if ($script:loi) { Write-Host "LỖI: $($script:loi -join '; ')"; exit 1 }
Write-Host 'ĐẠT: cửa sổ'
