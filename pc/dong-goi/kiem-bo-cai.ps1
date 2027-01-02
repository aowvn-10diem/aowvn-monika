# Dựng bộ cài rồi dùng như người dùng: bấm từng bước để cài bản cũ, nâng cấp khi app đang mở, gỡ. Save phải còn nguyên.
param([string]$App, [string]$PhienBan, [string]$Ra, [string]$Anh)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes, System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Collections.Generic; using System.Runtime.InteropServices; using System.Text;
public static class CuaSoCai {
  delegate bool Moi(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(Moi m, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint tin, IntPtr w, IntPtr l);
  public static Dictionary<IntPtr, string> TatCa() {
    var ra = new Dictionary<IntPtr, string>();
    EnumWindows((h, l) => { var s = new StringBuilder(300); if (IsWindowVisible(h) && GetWindowText(h, s, 300) > 0) ra[h] = s.ToString(); return true; }, IntPtr.Zero);
    return ra;
  }
}
'@
New-Item -ItemType Directory -Force $Ra, $Anh | Out-Null
$loi = @()
function Kiem($dat, $ten) { Write-Host "$(if ($dat) { 'ĐẠT' } else { 'LỖI' }): $ten"; if (-not $dat) { $script:loi += $ten } }
function Dung($banSo, $noiRa, $nen) {
  $iscc = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
  if (-not (Test-Path $iscc)) { throw 'Máy dựng không có Inno Setup 6' }
  & $iscc /Qp "/DPhienBan=$banSo" "/DNguon=$App" "/DBieuTuong=$PWD\pc\build\monika.ico" "/DNen=$nen" "/O$noiRa" "$PSScriptRoot\cai-dat.iss" | Out-Host
  if ($LASTEXITCODE) { throw "Không dựng được bộ cài $banSo" }
  "$noiRa\MonikaPC-$banSo-cai-dat.exe"
}
function Chup($ten) {
  $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $a = [System.Drawing.Bitmap]::new($b.Width, $b.Height)
  [System.Drawing.Graphics]::FromImage($a).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
  $a.Save("$Anh\$ten.png")
}
function CuaSoApp { Get-Process MonikaPC -ErrorAction Ignore | Where-Object MainWindowTitle -eq 'AowVN Monika' | Select-Object -First 1 }
function ChoApp { for ($i = 0; $i -lt 60; $i++) { $p = CuaSoApp; if ($p) { Start-Sleep 4; return $p }; Start-Sleep -Milliseconds 500 } }
function Chay($tep, $noi) {
  $them = if ($noi) { "/DIR=`"$noi`"" } else { '/NORESTART' }
  (Start-Process $tep -ArgumentList '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', $them -Wait -PassThru).ExitCode
}
function ThongTin { Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*' -ErrorAction Ignore | Where-Object DisplayName -eq 'AowVN Monika' }

# Bấm qua từng trang như người dùng, ghi lại mọi chữ hiện ra.
function BamCai($tep) {
  Start-Process $tep | Out-Null
  $moi = [System.Windows.Automation.Condition]::TrueCondition
  $chu = [ordered]@{}; $trang = 0; $xong = $false
  for ($i = 0; $i -lt 240; $i++) {
    Start-Sleep -Milliseconds 500
    $ma = [CuaSoCai]::TatCa().GetEnumerator() | Where-Object Value -like 'Cài đặt AowVN Monika*' | Select-Object -First 1
    if (-not $ma) { if ($trang) { $xong = $true; break } elseif ($i -gt 60) { break } else { continue } }
    try {
      $cua = [System.Windows.Automation.AutomationElement]::FromHandle($ma.Key)
      $o = @($cua.FindAll('Descendants', $moi) | Where-Object { -not $_.Current.IsOffscreen })
      $o | ForEach-Object { if ($_.Current.Name) { $chu[$_.Current.Name] = 1 } }
      $nut = $o | Where-Object { $_.Current.IsEnabled -and $_.Current.NativeWindowHandle -and $_.Current.Name -match '^(Tiếp tục|Cài đặt|Hoàn tất)( >)?$' } | Select-Object -First 1
      if ($nut) {
        $trang++; Chup "bo-cai-$trang"
        Write-Host "Trang $trang, bấm: $($nut.Current.Name)"
        # Nút của Inno Setup không hiện là nút với UI Automation, nên gửi thẳng lệnh bấm của Windows (BM_CLICK).
        [void][CuaSoCai]::SetForegroundWindow($ma.Key)
        [void][CuaSoCai]::PostMessage([IntPtr]$nut.Current.NativeWindowHandle, 0xF5, [IntPtr]::Zero, [IntPtr]::Zero)
        Start-Sleep 1
      }
    } catch { Write-Host "Trang vừa đổi: $($_.Exception.Message)" }
  }
  $chu.Keys | ForEach-Object { Write-Host "  chữ: $_" }
  if (-not $xong) { # ghi đủ dấu vết rồi cài lặng lẽ để các bước sau vẫn kiểm được
    Chup 'bo-cai-ket'
    [CuaSoCai]::TatCa().Values | ForEach-Object { Write-Host "  cửa sổ đang mở: $_" }
    if ($cua) { $cua.FindAll('Descendants', $moi) | ForEach-Object { $c = $_.Current; Write-Host "  $($c.ControlType.ProgrammaticName) $($c.ClassName) bật=$($c.IsEnabled) khuất=$($c.IsOffscreen) mã=$($c.NativeWindowHandle) $($c.Name)" } }
    Get-Process '*cai-dat*' -ErrorAction Ignore | Stop-Process -Force
    [void](Chay $tep); Start-Process "$cho\MonikaPC.exe"
  }
  Kiem $xong "bấm $trang lần thì cài xong và bộ cài tự đóng"
  $anh = @($chu.Keys | Where-Object { $_ -match '\b(Setup|Next|Install|Finish|Cancel|Back|Browse|folder|Please|Launch|Select|will|click|version)\b' })
  Kiem (-not $anh) "bộ cài toàn chữ Việt $($anh -join ' | ')"
}

$cho = "$env:LOCALAPPDATA\Programs\AowVN Monika PC"
$cu = Dung '0.0.1' "$env:RUNNER_TEMP\bo-cai-cu" 'zip/1'
$moi = Dung $PhienBan $Ra 'lzma2/max'
Write-Host "Bộ cài: $([math]::Round((Get-Item $moi).Length / 1MB)) MB"

$loiTat = "$([Environment]::GetFolderPath('Programs'))\AowVN Monika.lnk", "$([Environment]::GetFolderPath('Desktop'))\AowVN Monika.lnk"
$save = "$env:LOCALAPPDATA\AowVN Monika PC\save\Zelda.srm"
New-Item -ItemType Directory -Force (Split-Path $save) | Out-Null
Set-Content $save 'save của người chơi' -Encoding utf8

Write-Host '== Cài mới'
BamCai $cu
Kiem ((ThongTin).DisplayVersion -eq '0.0.1') 'Windows thấy bản 0.0.1 trong danh sách ứng dụng của riêng người dùng'
Kiem (-not ($loiTat | Where-Object { -not (Test-Path $_) })) 'có lối tắt ở menu Start và màn hình nền'
$p = ChoApp
Kiem ($p -and $p.Path -eq "$cho\MonikaPC.exe") "cài xong app tự mở từ $($p.Path)"
Chup 'app-da-cai'

Write-Host '== Gỡ khi app đang mở thì phải dừng, không gỡ dở'
[void](Chay "$cho\unins000.exe")
Kiem ((Test-Path "$cho\MonikaPC.exe") -and (Test-Path "$cho\app\MonikaPC.cfg") -and (ThongTin)) 'app đang mở nên chưa gỡ gì'

Write-Host '== Nâng cấp khi app đang mở'
Set-Content "$cho\app\thu-vien-cu.jar" 'cũ'
$ma = Chay $moi
Kiem ($ma -eq 0) "nâng cấp xong, mã $ma"
Kiem (@(ThongTin).Count -eq 1 -and (ThongTin).DisplayVersion -eq $PhienBan) "chỉ còn một bản, là $PhienBan"
Kiem (-not (Test-Path "$cho\app\thu-vien-cu.jar")) 'dọn thư viện của bản cũ'
$khac = Compare-Object (Get-ChildItem $App -Recurse -File | ForEach-Object { $_.FullName.Substring($App.Length) }) (Get-ChildItem $cho -Recurse -File | Where-Object Name -notmatch '^unins|\.jsa$|^kho-lop.*\.txt$' | ForEach-Object { $_.FullName.Substring($cho.Length) })
Kiem (-not $khac) "đủ tệp như bản .zip $($khac | Select-Object -First 5 | Out-String)"
Kiem ((Test-Path "$cho\app\monika.jsa") -and (Test-Path "$cho\app\game.jsa") -and (Test-Path "$cho\app\kho-lop.txt")) 'bộ cài dựng kho lớp Java ngay tại chỗ cài'
Start-Process $loiTat[0]
$p = ChoApp
Kiem ([bool]$p) 'mở được bản mới bằng lối tắt'
if ($p) { [void]$p.CloseMainWindow(); [void]$p.WaitForExit(10000) }
Get-Process MonikaPC -ErrorAction Ignore | Wait-Process -Timeout 10 -ErrorAction Ignore

Write-Host '== Gỡ'
[void](Chay "$cho\unins000.exe")
Kiem (-not (Test-Path $cho)) "gỡ sạch thư mục cài $(Get-ChildItem $cho -Recurse -ErrorAction Ignore | Select-Object -First 5)"
Kiem (-not (ThongTin) -and -not ($loiTat | Where-Object { Test-Path $_ })) 'không còn lối tắt và mục trong danh sách ứng dụng'
Kiem ((Get-Content $save -Encoding utf8) -eq 'save của người chơi') 'save còn nguyên sau khi nâng cấp và gỡ'

Write-Host '== Nơi cài đã có thư mục app hoặc runtime của người dùng thì phải từ chối'
foreach ($ten in 'app', 'runtime') {
  $rieng = "D:\Đồ của tôi $ten"
  New-Item -ItemType Directory -Force "$rieng\$ten" | Out-Null
  Set-Content "$rieng\$ten\tep-cua-toi.txt" 'của tôi' -Encoding utf8
  $ma = Chay $moi $rieng
  $con = @(Get-ChildItem $rieng -Recurse -File)
  Kiem ($ma -ne 0 -and -not (ThongTin)) "có sẵn $ten thì không cài, mã $ma"
  Kiem ($con.Count -eq 1 -and (Get-Content $con[0].FullName -Encoding utf8) -eq 'của tôi') "tệp trong $ten còn nguyên, không lẫn tệp nào của Monika"
}

Write-Host '== Cài, nâng cấp và gỡ ở nơi tự chọn, cạnh tệp của người dùng'
$rieng = 'D:\Trò chơi của tôi'
New-Item -ItemType Directory -Force "$rieng\game" | Out-Null
Set-Content "$rieng\game\tep-cua-toi.txt" 'của tôi' -Encoding utf8
Kiem ((Chay $cu $rieng) -eq 0 -and (Test-Path "$rieng\MonikaPC.exe")) 'cài vào nơi tự chọn'
Set-Content "$rieng\app\thu-vien-cu.jar" 'cũ'
Kiem ((Chay $moi) -eq 0 -and (ThongTin).DisplayVersion -eq $PhienBan) 'nâng cấp ở nơi tự chọn'
Kiem (-not (Test-Path "$rieng\app\thu-vien-cu.jar") -and (Test-Path "$rieng\MonikaPC.exe") -and -not (Test-Path $cho)) 'bản mới vào đúng nơi đã chọn, đã dọn thư viện cũ'
[void](Chay "$rieng\unins000.exe")
$con = @(Get-ChildItem $rieng -Recurse -File)
Kiem ($con.Count -eq 1 -and $con[0].Name -eq 'tep-cua-toi.txt' -and -not (ThongTin)) 'gỡ xong chỉ còn tệp của người dùng'
Kiem ((Get-Content $save -Encoding utf8) -eq 'save của người chơi') 'save vẫn còn nguyên'

if ($loi) { Write-Host "LỖI: $($loi -join '; ')"; exit 1 }
Write-Host 'ĐẠT: bộ cài'
