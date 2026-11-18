# 共享代码同步脚本
#
# 拆分后 core/common、i18n、i18n-sy、source-api/src 在两个工程里各有一份副本。
# 改完其中一边后，用这个脚本把改动同步到另一边，避免两端行为不一致。
#
# 用法：
#   pwsh scripts\sync-shared.ps1                       # 从手机端同步到桌面端（默认）
#   pwsh scripts\sync-shared.ps1 -From desktop         # 从桌面端同步到手机端
#   pwsh scripts\sync-shared.ps1 -WhatIf               # 只显示会改哪些文件，不实际写

param(
    [ValidateSet('android', 'desktop')]
    [string]$From = 'android',
    [switch]$WhatIf
)

$ErrorActionPreference = 'Stop'

$desktopRoot = Split-Path $PSScriptRoot -Parent
$androidRoot = Join-Path (Split-Path $desktopRoot -Parent) 'ZYComic-Android'

if (-not (Test-Path $androidRoot)) {
    throw "找不到手机端工程：$androidRoot"
}

$shared = @(
    'core\common',
    'i18n',
    'i18n-sy',
    'source-api\src'
)

$sourceRoot, $targetRoot = if ($From -eq 'android') { $androidRoot, $desktopRoot } else { $desktopRoot, $androidRoot }

Write-Host "同步方向: $sourceRoot  ->  $targetRoot" -ForegroundColor Cyan
$args = @('/E', '/XD', 'build', '.gradle', '.kotlin', '/NFL', '/NDL', '/NJH', '/NJS', '/NP')
if ($WhatIf) { $args += '/L' }

foreach ($rel in $shared) {
    $src = Join-Path $sourceRoot $rel
    $dst = Join-Path $targetRoot $rel
    if (-not (Test-Path $src)) {
        Write-Host "跳过（源不存在）: $rel" -ForegroundColor Yellow
        continue
    }
    Write-Host "同步: $rel" -ForegroundColor Green
    $null = & robocopy $src $dst @args
    if ($LASTEXITCODE -ge 8) { throw "robocopy 失败: $rel（退出码 $LASTEXITCODE）" }
}

Write-Host "完成。建议两边各跑一次单测确认。" -ForegroundColor Cyan
