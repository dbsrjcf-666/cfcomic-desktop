# CFComic 桌面启动器安装脚本
#
# 作用：
#   1. 在桌面 / 开始菜单创建快捷方式，指向打包产物里的 CFComic.exe
#   2. 生成一个**浅路径**的启动器 exe（默认 <LauncherDir>\CFComic.exe），双击即启动
#
# 重新打包后重跑一次即可（快捷方式与启动器都指向最新产物）。
#
# 用法：
#   pwsh -File desktop\install.ps1
#   pwsh -File desktop\install.ps1 -LauncherDir 'D:\Tools\ZYComic'
#   pwsh -File desktop\install.ps1 -NoLauncher

param(
    [string]$Source = '',
    [string]$LauncherDir = 'D:\ZYComic',
    # 指定后会把整个可分发包复制到这个目录（自包含安装目录），并让启动器指向它
    [string]$InstallDir = '',
    [switch]$NoDesktop,
    [switch]$NoStartMenu,
    [switch]$NoLauncher
)

$ErrorActionPreference = 'Stop'

# 默认产物位置：<仓库>/desktop/app/build/compose/binaries/main/app/CFComic/CFComic.exe
if ([string]::IsNullOrWhiteSpace($Source)) {
    $Source = Join-Path $PSScriptRoot 'app\build\compose\binaries\main\app\CFComic\CFComic.exe'
}

if (-not (Test-Path $Source)) {
    throw "找不到打包产物: $Source`n请先运行 desktop\ci.ps1 或 :desktop:app:createDistributable"
}

$exe = (Resolve-Path $Source).Path
$exeDir = Split-Path $exe -Parent

if (-not [string]::IsNullOrWhiteSpace($InstallDir)) {
    if (Test-Path $InstallDir) {
        Write-Host "清空旧安装目录: $InstallDir"
        Remove-Item $InstallDir -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
    Write-Host "复制运行文件（约 166 MB）…"
    Copy-Item (Join-Path $exeDir '*') -Destination $InstallDir -Recurse -Force
    $exe = (Resolve-Path (Join-Path $InstallDir 'CFComic.exe')).Path
    $exeDir = Split-Path $exe -Parent
    $LauncherDir = $InstallDir
    Write-Host "已安装到: $InstallDir"
}

Write-Host "目标程序: $exe"

$shell = New-Object -ComObject WScript.Shell

function New-Shortcut([string]$Path, [string]$Name) {
    $linkPath = Join-Path $Path "$Name.lnk"
    $link = $shell.CreateShortcut($linkPath)
    $launcherExe = Join-Path $LauncherDir 'CFComic.exe'
    $link.TargetPath = if (-not $NoLauncher -and (Test-Path $launcherExe)) { $launcherExe } else { $exe }
    $link.WorkingDirectory = $exeDir
    $link.IconLocation = "$exe,0"
    $link.Description = 'CFComic（漫画 + 小说）桌面版'
    $link.Save()
    Write-Host "  快捷方式: $linkPath"
}

if (-not $NoDesktop) {
    $desktop = [Environment]::GetFolderPath('Desktop')
    New-Shortcut $desktop 'CFComic'
}

if (-not $NoStartMenu) {
    $programs = [Environment]::GetFolderPath('Programs')
    New-Shortcut $programs 'CFComic'
}

if (-not $NoLauncher) {
    New-Item -ItemType Directory -Force -Path $LauncherDir | Out-Null

    # 用 .NET 自带的 csc 编一个极小的启动器：双击即启动，不弹控制台
    $csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
    if (-not (Test-Path $csc)) {
        $csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework\v4.0.30319\csc.exe'
    }
    if (-not (Test-Path $csc)) {
        throw "找不到 csc.exe，无法生成启动器（可以用 -NoLauncher 跳过）"
    }

    $escapedExe = $exe.Replace('\', '\\')
    $escapedDir = $exeDir.Replace('\', '\\')
    $code = @"
using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

class Launcher
{
    const string Target = @"$exe";
    const string WorkDir = @"$exeDir";

    [STAThread]
    static void Main()
    {
        try
        {
            if (!File.Exists(Target))
            {
                MessageBox.Show("找不到 CFComic 主程序：\n" + Target + "\n\n请重新打包后重跑 install.ps1。",
                    "CFComic", MessageBoxButtons.OK, MessageBoxIcon.Error);
                return;
            }
            var info = new ProcessStartInfo(Target)
            {
                WorkingDirectory = WorkDir,
                UseShellExecute = true
            };
            Process.Start(info);
        }
        catch (Exception ex)
        {
            MessageBox.Show("启动失败：" + ex.Message, "CFComic", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
"@

    # 先从主程序抽图标，稍后嵌进启动器
    $iconPath = Join-Path $LauncherDir 'CFComic.ico'
    if (-not (Test-Path $iconPath)) {
        try {
            Add-Type -AssemblyName System.Drawing
            $icon = [System.Drawing.Icon]::ExtractAssociatedIcon($exe)
            $stream = [System.IO.File]::Create($iconPath)
            $icon.Save($stream)
            $stream.Close()
        } catch { }
    }

    $tmp = Join-Path $env:TEMP ("zycomic-launcher-" + [guid]::NewGuid().ToString('N') + ".cs")
    Set-Content -Path $tmp -Value $code -Encoding UTF8
    $out = Join-Path $LauncherDir 'CFComic.exe'
    $iconArg = if (Test-Path $iconPath) { "/win32icon:$iconPath" } else { '' }
    & $csc /nologo /target:winexe /optimize+ /out:$out /reference:System.Windows.Forms.dll $iconArg $tmp | Out-Null
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue

    if (Test-Path $out) {

        Write-Host "  启动器: $out"
    }
}

Write-Host ""
Write-Host "完成。以后双击桌面「CFComic」或 $LauncherDir\CFComic.exe 即可启动。"
