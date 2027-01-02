; Bộ cài Monika PC (Inno Setup 6): cài cho riêng người dùng, không cần quyền quản trị. Workflow monika-pc.yml gọi:
; ISCC /DPhienBan=0.1.0 /DNguon=<thư mục MonikaPC> /DBieuTuong=<monika.ico> /O<thư mục ra> cai-dat.iss
; Save và cài đặt của app nằm ở %LOCALAPPDATA%\AowVN Monika PC, ngoài thư mục cài, nên nâng cấp hay gỡ đều không đụng tới.
#ifndef Nen
  #define Nen "lzma2/max"
#endif

[Setup]
; Không bao giờ đổi AppId: Windows dựa vào đây để biết bản mới là bản nâng cấp.
AppId={{4346F133-95B8-4F44-BB31-DAC73CE66FE9}
AppName=AowVN Monika
AppVersion={#PhienBan}
AppVerName=AowVN Monika {#PhienBan}
AppPublisher=AowVN
AppPublisherURL=https://www.aow.vn
VersionInfoVersion={#PhienBan}
DefaultDirName={autopf}\AowVN Monika PC
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
DisableProgramGroupPage=yes
DisableReadyPage=yes
CloseApplications=force
RestartApplications=no
WizardStyle=modern
SetupIconFile={#BieuTuong}
UninstallDisplayIcon={app}\MonikaPC.exe
UninstallDisplayName=AowVN Monika
OutputBaseFilename=MonikaPC-{#PhienBan}-cai-dat
Compression={#Nen}
SolidCompression=yes

[Languages]
Name: "vi"; MessagesFile: "compiler:Default.isl"

[LangOptions]
LanguageName=Tiếng Việt
LanguageID=$042A

[Tasks]
Name: "desktop"; Description: "Tạo lối tắt trên màn hình nền"

[InstallDelete]
; Dọn thư viện của bản cũ để không lẫn với bản mới. Chỉ khi đúng là thư mục của Monika.
Type: filesandordirs; Name: "{app}\app"; Check: CoBanCu
Type: filesandordirs; Name: "{app}\runtime"; Check: CoBanCu

[UninstallDelete]
; Kho lớp Java do --ghi-kho tạo ra sau khi chép tệp, hoặc do app ghi lại khi bị dời chỗ.
Type: files; Name: "{app}\app\*.jsa*"
Type: files; Name: "{app}\app\kho-lop*.txt"

[Files]
Source: "{#Nguon}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\AowVN Monika"; Filename: "{app}\MonikaPC.exe"
Name: "{autodesktop}\AowVN Monika"; Filename: "{app}\MonikaPC.exe"; Tasks: desktop

[Run]
; Dựng kho lớp Java ngay tại chỗ cài (ClassArchive.kt), nhờ vậy lần mở đầu tiên cũng nhanh. Hỏng thì app vẫn chạy, chỉ mở chậm hơn.
Filename: "{app}\MonikaGame.exe"; Parameters: "--ghi-kho"; StatusMsg: "Đang chuẩn bị để Monika mở nhanh..."; Flags: runhidden
Filename: "{app}\MonikaPC.exe"; Description: "Mở AowVN Monika"; Flags: nowait postinstall skipifsilent

[Messages]
SetupAppTitle=Cài đặt
SetupWindowTitle=Cài đặt %1
UninstallAppTitle=Gỡ cài đặt
UninstallAppFullTitle=Gỡ cài đặt %1
InformationTitle=Thông tin
ConfirmTitle=Xác nhận
ErrorTitle=Lỗi
ExitSetupTitle=Dừng cài đặt
ExitSetupMessage=Chưa cài xong. Nếu dừng bây giờ thì app sẽ không được cài.%n%nBạn có muốn dừng không?
ButtonBack=< &Quay lại
ButtonNext=&Tiếp tục >
ButtonInstall=&Cài đặt
ButtonOK=Đồng ý
ButtonCancel=Hủy
ButtonYes=&Có
ButtonYesToAll=Có &tất cả
ButtonNo=&Không
ButtonNoToAll=Không tất &cả
ButtonFinish=&Hoàn tất
ButtonBrowse=C&họn...
ButtonWizardBrowse=C&họn...
ButtonNewFolder=Tạo thư &mục mới
ClickNext=Bấm Tiếp tục để cài, hoặc Hủy để thoát.
BrowseDialogTitle=Chọn thư mục
BrowseDialogLabel=Chọn một thư mục trong danh sách rồi bấm Đồng ý.
NewFolderName=Thư mục mới
WizardSelectDir=Chọn nơi cài
SelectDirDesc=Cài [name] vào đâu?
SelectDirLabel3=[name] sẽ được cài vào thư mục dưới đây.
SelectDirBrowseLabel=Bấm Tiếp tục nếu đồng ý. Muốn cài chỗ khác thì bấm Chọn.
DiskSpaceGBLabel=Cần ít nhất [gb] GB còn trống.
DiskSpaceMBLabel=Cần ít nhất [mb] MB còn trống.
DiskSpaceWarningTitle=Không đủ chỗ trống
DiskSpaceWarning=Cần ít nhất %1 KB để cài, nhưng ổ đã chọn chỉ còn %2 KB.%n%nBạn vẫn muốn tiếp tục?
DirExistsTitle=Thư mục đã có
DirExists=Thư mục sau đã có sẵn:%n%n%1%n%nBạn vẫn muốn cài vào đó?
WizardSelectTasks=Lối tắt
SelectTasksDesc=Bạn có muốn tạo thêm lối tắt không?
SelectTasksLabel2=Chọn lối tắt muốn tạo rồi bấm nút bên dưới.
WizardPreparing=Chuẩn bị cài
PreparingDesc=Đang chuẩn bị cài [name] vào máy.
ApplicationsFound=Các ứng dụng sau đang dùng tệp cần thay. Nên để bộ cài tự đóng chúng. Nếu đang chơi game thì hãy lưu game trước.
ApplicationsFound2=Các ứng dụng sau đang dùng tệp cần thay. Nên để bộ cài tự đóng chúng. Nếu đang chơi game thì hãy lưu game trước.
CloseApplications=&Tự đóng các ứng dụng này
DontCloseApplications=&Không đóng
CannotContinue=Không thể cài tiếp. Bấm Hủy để thoát.
ErrorCloseApplications=Chưa đóng được hết các ứng dụng. Hãy tự đóng chúng rồi tiếp tục.
WizardInstalling=Đang cài
InstallingLabel=Vui lòng chờ trong lúc cài [name].
FinishedHeadingLabel=Đã cài xong [name]
FinishedLabelNoIcons=Đã cài xong [name].
FinishedLabel=Đã cài xong [name]. Bạn có thể mở app từ menu Start.
ClickFinish=Bấm Hoàn tất để đóng cửa sổ này.
StatusClosingApplications=Đang đóng ứng dụng...
StatusCreateDirs=Đang tạo thư mục...
StatusExtractFiles=Đang chép tệp...
StatusCreateIcons=Đang tạo lối tắt...
StatusCreateRegistryEntries=Đang ghi thông tin cài đặt...
StatusSavingUninstall=Đang ghi thông tin gỡ cài đặt...
StatusRunProgram=Đang hoàn tất...
StatusRollback=Đang trả lại như cũ...
ConfirmUninstall=Gỡ %1 khỏi máy?%n%nSave, cài đặt và game của bạn vẫn được giữ lại.
UninstallStatusLabel=Vui lòng chờ trong lúc gỡ %1.
StatusUninstalling=Đang gỡ %1...
WizardUninstalling=Đang gỡ
UninstalledAll=Đã gỡ %1. Save, cài đặt và game của bạn vẫn còn trên máy.
UninstalledMost=Đã gỡ %1, nhưng còn vài tệp chưa xóa được. Bạn có thể tự xóa chúng.

[Code]
function CoBanCu: Boolean;
begin
  Result := FileExists(ExpandConstant('{app}\MonikaPC.exe'));
end;

{ Bản nâng cấp dọn app và runtime, nên không bao giờ cài vào nơi hai thư mục này là của người dùng. }
function LoiNoiCai: String;
begin
  Result := '';
  if not CoBanCu and (DirExists(ExpandConstant('{app}\app')) or DirExists(ExpandConstant('{app}\runtime'))) then
    Result := 'Thư mục này đang có đồ của bạn (app hoặc runtime). Hãy chọn thư mục khác để Monika không đụng tới chúng.';
end;

function NextButtonClick(CurPageID: Integer): Boolean;
begin
  Result := WizardSilent or (CurPageID <> wpSelectDir) or (LoiNoiCai = '');
  if not Result then
    MsgBox(LoiNoiCai, mbError, MB_OK);
end;

{ Chặn cả khi cài lặng lẽ, lúc đó không có trang chọn thư mục. }
function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := LoiNoiCai;
end;

{ Windows không cho ghi vào tệp .exe đang chạy. }
function DangMo: Boolean;
var
  Tep: TFileStream;
begin
  Result := False;
  if CoBanCu then
  try
    Tep := TFileStream.Create(ExpandConstant('{app}\MonikaPC.exe'), fmOpenReadWrite or fmShareDenyNone);
    Tep.Free;
  except
    Result := True;
  end;
end;

function InitializeUninstall: Boolean;
begin
  while DangMo do
    if SuppressibleMsgBox('AowVN Monika đang mở. Hãy đóng app rồi bấm thử lại.', mbError, MB_RETRYCANCEL, IDCANCEL) = IDCANCEL then
    begin
      Result := False;
      Exit;
    end;
  Result := True;
end;
