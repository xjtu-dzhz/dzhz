#Requires -Version 7
# 静默安装 → 覆盖安装 → 静默卸载，逐步核对结果。会真的改当前用户的安装状态，本机已装岱宗盒子时不要跑。
param([Parameter(Mandatory)][string]$Setup)
$ErrorActionPreference = 'Stop'

# 目录名随机，只清理自己建的；用 8.3 短路径装，覆盖「登记的路径和进程路径写法不同」
$root = (New-Item (Join-Path $env:TEMP "DaizongBoxSmoke-$([guid]::NewGuid().ToString('N'))") -ItemType Directory).FullName
$dir = Join-Path (New-Object -ComObject Scripting.FileSystemObject).GetFolder($root).ShortPath 'app'
Write-Host $dir
$uninstallKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\DaizongBox_is1'
$startMenu = Join-Path ([Environment]::GetFolderPath('Programs')) '岱宗盒子.lnk'
$desktop = Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) '岱宗盒子.lnk'

function Assert([bool]$Condition, [string]$What) {
    if (-not $Condition) { throw "不符合预期：$What" }
    Write-Host "  ok  $What"
}

function Invoke-Setup([string]$Path, [string[]]$Arguments) {
    $process = Start-Process -FilePath $Path -ArgumentList $Arguments -PassThru
    # 先取句柄，否则进程退出后读不到 ExitCode
    $null = $process.Handle
    if (-not $process.WaitForExit(300000)) { $process.Kill(); throw "$Path 超时" }
    if ($process.ExitCode -ne 0) { Get-Content "$env:TEMP\dzhz-setup-error.log" -ErrorAction SilentlyContinue }
    Assert ($process.ExitCode -eq 0) "$(Split-Path $Path -Leaf) 退出码 $($process.ExitCode)"
}

if (Test-Path $uninstallKey) { throw '当前用户已装岱宗盒子，不覆盖它' }

Write-Host '不装进有其他文件的目录'
New-Item "$dir\other.txt" -ItemType File -Force | Out-Null
$refused = Start-Process -FilePath $Setup -ArgumentList @('/S', "`"/D=$dir`"") -PassThru
$null = $refused.Handle
$refused.WaitForExit()
Assert ($refused.ExitCode -eq 1 -and -not (Test-Path $uninstallKey)) '拒绝并且什么都没装'
Remove-Item $dir -Recurse -Force

Write-Host '安装'
Invoke-Setup $Setup @('/S', "`"/D=$dir`"")
Assert (Test-Path "$dir\岱宗盒子.exe") '启动器'
Assert (Test-Path "$dir\runtime\bin\server\jvm.dll") '运行时'
Assert (Test-Path "$dir\uninstall.exe") '卸载程序'
Assert (Test-Path $startMenu) '开始菜单快捷方式'
Assert (Test-Path $desktop) '桌面快捷方式'
$entry = Get-ItemProperty $uninstallKey
Assert ($entry.UninstallString -eq "`"$dir\uninstall.exe`"") '卸载登记指向自绘界面'
Assert ($entry.DisplayName -eq '岱宗盒子') '应用名'
Assert ((Get-ItemProperty 'HKCU:\Software\Classes\xjtu\shell\open\command').'(default)' -like "*$dir*") 'xjtu:// 协议'

Write-Host '覆盖安装'
Remove-Item $desktop
Set-Content "$dir\app\stale-0000.jar" 'stale'
Invoke-Setup $Setup @('/S')
Assert (-not (Test-Path $desktop)) '删掉的桌面快捷方式不补回来'
Assert (-not (Test-Path "$dir\app\stale-0000.jar")) '清掉旧 jar'
Assert ((Get-ItemProperty $uninstallKey).InstallLocation.TrimEnd('\') -eq $dir) '沿用原目录'

Write-Host '启动归档'
Assert (Test-Path "$dir\app\startup.classlist") '带了类清单'
$appLog = Join-Path $root 'app.log'
Start-Process "$dir\岱宗盒子.exe" -RedirectStandardOutput $appLog -RedirectStandardError "$appLog.err"
$deadline = (Get-Date).AddMinutes(5)
while (-not (Test-Path "$dir\app\startup.jsa.stamp") -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 2 }
if (-not (Test-Path "$dir\app\startup.jsa")) {
    Get-ChildItem "$dir\app\startup*" | ForEach-Object { Write-Host "  $($_.Name) $($_.Length)" }
    Get-CimInstance Win32_Process -Filter "Name='岱宗盒子.exe'" |
        ForEach-Object { Write-Host "  进程 $($_.ProcessId) 父 $($_.ParentProcessId) 内存 $([int]($_.WorkingSetSize / 1MB))MB CPU $([int]($_.UserModeTime / 1e7))s" }
    Get-Content $appLog, "$appLog.err", "$dir\app\startup.jsa.log" -Tail 60 -ErrorAction SilentlyContinue | ForEach-Object { Write-Host "  | $_" }
}
Assert (Test-Path "$dir\app\startup.jsa") '第一次打开后在后台生成'
Start-Process "$dir\岱宗盒子.exe" '--quit' -Wait
Start-Sleep -Seconds 3
# 生成了不等于用上了：路径、修改时间对不上时 JVM 会不声不响地弃用，要看主类到底从哪里加载
$log = Join-Path $root 'classes.log'
Push-Location $root
$env:JAVA_TOOL_OPTIONS = '-Xlog:class+load:file=classes.log'
Start-Process "$dir\岱宗盒子.exe" -WorkingDirectory $root
$env:JAVA_TOOL_OPTIONS = $null
Pop-Location
Start-Sleep -Seconds 8
Assert ([bool](Select-String -Path $log -Pattern 'com\.xjtu\.toolbox\.desktop\.MainKt source: shared objects file')) '再次打开时主类来自归档'
Start-Process "$dir\岱宗盒子.exe" '--quit' -Wait
Start-Sleep -Seconds 3
Remove-Item $log, $appLog, "$appLog.err" -ErrorAction SilentlyContinue

Write-Host '应用开着时覆盖安装'
Start-Process "$dir\岱宗盒子.exe"
Start-Sleep -Seconds 8
$running = @(Get-Process -Name '岱宗盒子')
Assert ($running.Count -gt 0) '应用在运行'
$registered = (Get-ItemProperty $uninstallKey).InstallLocation.TrimEnd('\')
if ($running | Where-Object { (Split-Path $_.Path) -eq $registered }) { Write-Warning '登记路径与进程路径写法相同，本次没覆盖短路径场景' }
Invoke-Setup $Setup @('/S')
Assert (@($running | Where-Object { -not $_.HasExited }).Count -eq 0) '先关掉了正在运行的应用'
Assert (-not (Test-Path "$dir\app\startup.jsa")) '换版本时清掉旧归档'

Write-Host '卸载'
Rename-Item "$dir\unins000.exe" 'unins000.bak'
$failed = Start-Process "$dir\uninstall.exe" -ArgumentList '/S' -PassThru
$null = $failed.Handle
$failed.WaitForExit()
Assert ($failed.ExitCode -eq 1 -and (Test-Path "$dir\uninstall.exe")) '卸不了时返回 1，卸载程序还在'
Rename-Item "$dir\unins000.bak" 'unins000.exe'
Invoke-Setup "$dir\uninstall.exe" @('/S')
Assert (-not (Test-Path $uninstallKey)) '卸载登记已删'
Start-Sleep -Seconds 4
Assert (-not (Test-Path $dir)) '安装目录已删'
Assert (-not (Test-Path $startMenu)) '开始菜单快捷方式已删'
Assert (-not (Test-Path 'HKCU:\Software\Classes\xjtu')) 'xjtu:// 协议已删'
Remove-Item $root -Recurse -Force
Write-Host '通过'
