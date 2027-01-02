# Đọc chữ trên ảnh bằng bộ nhận chữ có sẵn của Windows: powershell -File doc-chu.ps1 <ảnh.png>. In JSON, mỗi dòng chữ kèm khung của từng từ.
# Máy CI chỉ có tiếng Anh nên dấu tiếng Việt hay sai: bên gọi phải so gần đúng.
param([string]$Anh)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType = WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Foundation, ContentType = WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' } | Select-Object -First 1
function Cho($viec, $kieu) { $t = $asTask.MakeGenericMethod($kieu).Invoke($null, @($viec)); $t.Wait(); $t.Result }
$tep = Cho ([Windows.Storage.StorageFile]::GetFileFromPathAsync((Resolve-Path $Anh).Path)) ([Windows.Storage.StorageFile])
$dong = Cho ($tep.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
$giai = Cho ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($dong)) ([Windows.Graphics.Imaging.BitmapDecoder])
$hinh = Cho ($giai.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
$may = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
if (-not $may) { Write-Error 'Máy này không có bộ nhận chữ'; exit 2 }
$kq = Cho ($may.RecognizeAsync($hinh)) ([Windows.Media.Ocr.OcrResult])
$ra = @($kq.Lines | ForEach-Object { , @($_.Words | ForEach-Object { , @($_.Text, [int]$_.BoundingRect.X, [int]$_.BoundingRect.Y, [int]$_.BoundingRect.Width, [int]$_.BoundingRect.Height) }) })
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
ConvertTo-Json -InputObject $ra -Depth 5 -Compress
