; 静默安装引擎：界面由 ui/ 画，这里只负责复制、快捷方式、注册表与卸载。
; AppVersion、SourceDir、UninstallerExe、OutputDir 由 :desktop:packageInstaller 传入。
#define AppName "岱宗盒子"
#define AppExe AppName + ".exe"
#define AppUserModelId "XJTU.DaizongBox"
; 旧版 MSI 的 upgradeUuid，用来找到并卸掉它
#define LegacyUpgradeCode "{528A294E-23EE-4307-A37A-1A71BB591FA0}"

[Setup]
AppId=DaizongBox
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName}
AppPublisher=XJTU ToolBox
AppPublisherURL=https://github.com/xjtu-dzhz/dzhz
VersionInfoVersion={#AppVersion}
DefaultDirName={localappdata}\Programs\DaizongBox
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
Compression=lzma2/max
SolidCompression=yes
LZMAUseSeparateProcess=yes
CloseApplications=no
UsePreviousTasks=no
UninstallDisplayName={#AppName}
UninstallDisplayIcon={app}\{#AppExe}
OutputDir={#OutputDir}
OutputBaseFilename=engine
SetupIconFile=..\icons\windows.ico
SetupLogging=yes

[Tasks]
Name: "desktopicon"; Description: "桌面快捷方式"
Name: "autostart"; Description: "开机自启"; Flags: unchecked

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#UninstallerExe}"; DestDir: "{app}"; DestName: "uninstall.exe"; Flags: ignoreversion

; 启动归档由应用自己生成，不在安装记录里：换版本后旧的用不了，卸载时也要带走
[InstallDelete]
Type: files; Name: "{app}\app\startup.jsa*"

[UninstallDelete]
Type: files; Name: "{app}\app\startup.jsa*"

[Icons]
; 系统通知按 AppUserModelID 找到这条快捷方式，名字和图标都取自它
Name: "{userprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"; AppUserModelID: "{#AppUserModelId}"
Name: "{userdesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; AppUserModelID: "{#AppUserModelId}"; Tasks: desktopicon

[Registry]
; 通知点击走 xjtu:// 打开
Root: HKCU; Subkey: "Software\Classes\xjtu"; ValueType: string; ValueData: "URL:{#AppName}"; Flags: uninsdeletekey
Root: HKCU; Subkey: "Software\Classes\xjtu"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKCU; Subkey: "Software\Classes\xjtu\DefaultIcon"; ValueType: string; ValueData: """{app}\{#AppExe}"",0"
Root: HKCU; Subkey: "Software\Classes\xjtu\shell\open\command"; ValueType: string; ValueData: """{app}\{#AppExe}"" ""%1"""
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "DaizongBox"; ValueData: """{app}\{#AppExe}"" --background"; Tasks: autostart

[Code]
function MsiEnumRelatedProducts(UpgradeCode: String; Reserved, Index: Cardinal; ProductCode: String): Cardinal;
  external 'MsiEnumRelatedProductsW@msi.dll stdcall';

{ 旧版装在另一个目录，不卸掉会并排留两份 }
function RemoveLegacyMsi: String;
var
  Code: String;
  ExitCode, Guard: Integer;
begin
  Result := '';
  for Guard := 1 to 8 do
  begin
    Code := StringOfChar(' ', 39);
    if MsiEnumRelatedProducts('{#LegacyUpgradeCode}', 0, 0, Code) <> 0 then
      Break;
    Code := Copy(Code, 1, 38);
    Log('Removing legacy MSI ' + Code);
    if not Exec(ExpandConstant('{sys}\msiexec.exe'), '/x ' + Code + ' /qn /norestart', '', SW_HIDE, ewWaitUntilTerminated, ExitCode)
      or ((ExitCode <> 0) and (ExitCode <> 3010) and (ExitCode <> 1605)) then
    begin
      Result := '旧版卸载失败（' + IntToStr(ExitCode) + '）';
      Break;
    end;
  end;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := RemoveLegacyMsi;
end;

{ jar 名带哈希，升级后删掉新 cfg 里不再引用的 }
procedure RemoveStaleJars;
var
  Found: TFindRec;
  Dir: String;
  Cfg: AnsiString;
begin
  Dir := ExpandConstant('{app}\app\');
  if not LoadStringFromFile(Dir + '{#AppName}.cfg', Cfg) then
    Exit;
  if FindFirst(Dir + '*.jar', Found) then
  try
    repeat
      if Pos('\' + Found.Name, String(Cfg)) = 0 then
        DeleteFile(Dir + Found.Name);
    until not FindNext(Found);
  finally
    FindClose(Found);
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssPostInstall then
  begin
    RemoveStaleJars;
    { 系统设置里的「卸载」打开自绘界面；QuietUninstallString 仍是引擎自己的静默卸载 }
    RegWriteStringValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Uninstall\DaizongBox_is1',
      'UninstallString', '"' + ExpandConstant('{app}\uninstall.exe') + '"');
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usPostUninstall then
    { 自启可能是在应用里打开的，不在安装记录里 }
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'DaizongBox');
end;
