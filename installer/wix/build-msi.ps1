# 用 WiX 生成带「是否创建桌面快捷方式」勾选项的 MSI。
#
# 用法：
#   pwsh -NoProfile -File .\installer\wix\build-msi.ps1 [-Version 1.34.0] [-SkipBuild]
#
# 产物：release\CFComic-<Version>.msi
param(
    [string]$Version = "1.34.0",
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$proj = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$wix = "D:\ZYcomic-harness\tools\wix"
$appImage = Join-Path $proj "desktop\app\build\compose\binaries\main\app\CFComic"
$outDir = Join-Path $proj "release"
$work = Join-Path $proj "installer\wix\build"
$icon = Join-Path $proj "installer\wix\cfcomic.ico"
if (-not (Test-Path $icon)) {
    $icon = Join-Path $proj "desktop\app\build\compose\default-resources\1.12.2\default-icon-windows.ico"
}

if (-not (Test-Path $wix)) { throw "找不到 WiX 工具目录：$wix" }

if (-not $SkipBuild -or -not (Test-Path (Join-Path $appImage "CFComic.exe"))) {
    Write-Host "== 构建应用程序目录（createDistributable）=="
    $env:ANDROID_HOME = "D:\android-sdk"
    $gradle = "C:\Users\13545\.gradle\wrapper\dists\gradle-9.3.1-bin\4x6qtr7zfonkkmutt1zxgyswz\gradle-9.3.1\bin\gradle.bat"
    & $gradle -p $proj :desktop:app:createDistributable --console=plain
    if ($LASTEXITCODE -ne 0) { throw "createDistributable 失败：$LASTEXITCODE" }
}

if (-not (Test-Path $icon)) { throw "找不到图标：$icon" }

New-Item -ItemType Directory -Force $work, $outDir | Out-Null
$filesWxs = Join-Path $work "Files.wxs"
$productWxs = Join-Path $PSScriptRoot "Product.wxs"

Write-Host "== 收集文件（heat）=="
& "$wix\heat.exe" dir $appImage -cg AppFiles -gg -g1 -sfrag -srd -dr INSTALLDIR -var var.SourceDir -platform x64 -out $filesWxs *> (Join-Path $work "heat.log")
if ($LASTEXITCODE -ne 0) { throw "heat 失败：$LASTEXITCODE" }

# per-user 安装下 ICE38 要求组件的 KeyPath 是 HKCU 注册表值；
# heat 生成的是文件 KeyPath，这里统一去掉并补一个 HKCU 值。
$xml = Get-Content $filesWxs -Raw
$xml = $xml -replace 'KeyPath="yes"', ''
$pattern = '<Component Id="(cmp[^"]+)"([^>]*)>(.*?)</Component>'
$replacement = '<Component Id="$1"$2>$3<RegistryValue Root="HKCU" Key="Software\CFComic\Components" Name="$1" Type="integer" Value="1" KeyPath="yes" /></Component>'
$xml = [regex]::Replace($xml, $pattern, $replacement, [System.Text.RegularExpressions.RegexOptions]::Singleline)
Set-Content -Path $filesWxs -Value $xml -Encoding UTF8

Write-Host "== 编译（candle）=="
& "$wix\candle.exe" -nologo -arch x64 -codepage:65001 -ext WixUIExtension `
    "-dSourceDir=$appImage" "-dIconPath=$icon" "-dProductVersion=$Version" `
    -out (Join-Path $work "product.wixobj") $productWxs *> (Join-Path $work "candle-product.log")
if ($LASTEXITCODE -ne 0) { throw "candle(Product) 失败：$LASTEXITCODE" }

& "$wix\candle.exe" -nologo -arch x64 -codepage:65001 -ext WixUIExtension `
    "-dSourceDir=$appImage" "-dIconPath=$icon" "-dProductVersion=$Version" `
    -out (Join-Path $work "files.wixobj") $filesWxs *> (Join-Path $work "candle-files.log")
if ($LASTEXITCODE -ne 0) { throw "candle(Files) 失败：$LASTEXITCODE" }

Write-Host "== 链接（light）=="
$msi = Join-Path $outDir "CFComic-$Version.msi"
if (Test-Path $msi) { Remove-Item $msi -Force }
& "$wix\light.exe" -nologo -ext WixUIExtension -sice:ICE91 -sice:ICE61 -sice:ICE64 `
    -out $msi `
    (Join-Path $work "product.wixobj") (Join-Path $work "files.wixobj") `
    -b $PSScriptRoot *> (Join-Path $work "light.log")
if ($LASTEXITCODE -ne 0) {
    Get-Content (Join-Path $work "light.log") | Select-String 'error' | Select-Object -First 10 | ForEach-Object { $_.Line }
    throw "light 失败：$LASTEXITCODE"
}

Write-Host "== 完成 =="
Get-Item $msi | Select-Object FullName, Length, LastWriteTime | Format-List
