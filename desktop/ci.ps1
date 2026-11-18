# 本地复现 .github/workflows/desktop.yml 的构建步骤。
#
# 用法（在仓库根或任意目录）：
#   pwsh -File desktop/ci.ps1                 # 自检 + 双目标编译
#   pwsh -File desktop/ci.ps1 -Package        # 额外打 Windows 分发包
#   pwsh -File desktop/ci.ps1 -Gradle C:\path\to\gradle.bat   # 指定 Gradle（本机 wrapper 下载不通时用）
#
# 退出码：0 全部通过；非 0 表示某一步失败（与 CI 一致，失败即停）。

param(
    [switch]$Package,
    [string]$Gradle = ''
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path $PSScriptRoot -Parent

if (-not $Gradle) {
    $wrapper = Join-Path $repoRoot 'gradlew.bat'
    if (-not (Test-Path $wrapper)) {
        throw "找不到 gradlew.bat：$wrapper"
    }
    $Gradle = $wrapper
}

if (-not $env:ANDROID_HOME) {
    foreach ($candidate in @('D:\android-sdk', "$env:LOCALAPPDATA\Android\Sdk")) {
        if (Test-Path $candidate) {
            $env:ANDROID_HOME = $candidate
            break
        }
    }
}

function Invoke-Step {
    param([string]$Name, [string[]]$Arguments)

    Write-Host ""
    Write-Host "== $Name ==" -ForegroundColor Cyan
    & $Gradle @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "步骤失败（exit $LASTEXITCODE）：$Name"
    }
}

Push-Location $repoRoot
try {
    Write-Host "仓库: $repoRoot"
    Write-Host "Gradle: $Gradle"
    Write-Host "ANDROID_HOME: $env:ANDROID_HOME"

    Invoke-Step -Name '离线自检（加密/DTO/SQLite/下载存储，不联网）' -Arguments @(
        ':desktop:cli:offlineCheck', '--console=plain'
    )

    Invoke-Step -Name '共享层双目标编译（jvm + android）' -Arguments @(
        ':desktop:core:compileKotlinJvm', ':desktop:core:compileDebugKotlinAndroid', '--console=plain'
    )

    Invoke-Step -Name '界面测试（Compose UI，不联网）' -Arguments @(
        ':desktop:app:test', '--console=plain'
    )

    if ($Package) {
        Invoke-Step -Name '打包 Windows 分发包' -Arguments @(
            ':desktop:app:createDistributable', '--console=plain'
        )

        $artifact = Join-Path $repoRoot 'desktop/app/build/compose/binaries/main/app/CFComic/CFComic.exe'
        if (-not (Test-Path $artifact)) {
            throw "打包完成但找不到产物：$artifact"
        }
        $size = (Get-ChildItem (Split-Path $artifact) -Recurse -File | Measure-Object Length -Sum).Sum / 1MB
        Write-Host ("产物: {0} ({1:N1} MB)" -f $artifact, $size) -ForegroundColor Green

        # 用打包后的精简运行时再自检一次：jpackage 的模块裁剪问题（如缺 java.sql）
        # 只有真的跑起来才会暴露。
        Write-Host ""
        Write-Host "== 打包版自检（精简运行时） ==" -ForegroundColor Cyan
        $proc = Start-Process -FilePath $artifact -ArgumentList '--selftest' -PassThru -Wait
        if ($proc.ExitCode -ne 0) {
            throw "打包版自检失败（exit $($proc.ExitCode)），报告见 %APPDATA%\ZYComic\selftest.txt"
        }
        Write-Host "打包版自检通过（exit 0）" -ForegroundColor Green
    }

    Write-Host ""
    Write-Host "全部通过" -ForegroundColor Green
} catch {
    Write-Host ""
    Write-Host "失败: $_" -ForegroundColor Red
    exit 1
} finally {
    Pop-Location
}
