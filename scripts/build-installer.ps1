# 一键构建 Windows 安装包
#
# 做的事：测试 -> 绿色版 -> MSI（WiX，带「是否创建桌面快捷方式」勾选项）-> 安装到 installed\
#
# 用法：
#   pwsh scripts\build-installer.ps1
#   pwsh scripts\build-installer.ps1 -SkipTests -Install
#
# 需要：JDK 21、Android SDK（共享模块含 Android 目标）、WiX（默认从 tools\wix 找）

param(
    [switch]$SkipTests,
    [switch]$Install,
    [string]$WixPath = 'D:\ZYcomic-harness\tools\wix',
    [string]$Version = '1.34.0'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$gradle = if ($env:GRADLE_BIN) { $env:GRADLE_BIN } else { Join-Path $root 'gradlew.bat' }

if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = 'D:\android-sdk' }
if ((Test-Path $WixPath) -and ($env:PATH -notlike "*$WixPath*")) {
    $env:PATH = "$WixPath;$env:PATH"
}

function Invoke-Gradle([string[]]$Tasks) {
    & $gradle -p $root @Tasks '--console=plain'
    if ($LASTEXITCODE -ne 0) { throw "Gradle 失败: $($Tasks -join ' ')" }
}

if (-not $SkipTests) {
    Write-Host '==> 跑测试' -ForegroundColor Cyan
    Invoke-Gradle @(':desktop:app:test')
}

Write-Host '==> 生成绿色版' -ForegroundColor Cyan
Invoke-Gradle @(':desktop:app:createDistributable')

Write-Host '==> 打 MSI（带桌面快捷方式勾选项）' -ForegroundColor Cyan
& pwsh -NoProfile -File (Join-Path $root 'installer\wix\build-msi.ps1') -Version $Version -SkipBuild
if ($LASTEXITCODE -ne 0) { throw 'MSI 构建失败' }

$msi = Join-Path $root "release\CFComic-$Version.msi"
if (-not (Test-Path $msi)) { throw "没有找到 MSI 产物：$msi" }
Write-Host "安装包: $msi" -ForegroundColor Green

if ($Install) {
    Write-Host '==> 安装到 installed\' -ForegroundColor Cyan
    & (Join-Path $root 'desktop\install.ps1') -InstallDir (Join-Path $root 'installed')
}

Write-Host '完成。' -ForegroundColor Cyan
