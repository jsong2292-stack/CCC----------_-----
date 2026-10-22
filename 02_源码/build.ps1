# ============================================================
#  CCC产品可视化管理信息库 —— 源码重新组装脚本
#  用法（Windows PowerShell）：
#      powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
#  作用：把本目录下的 4 个源码片段按原顺序拼回一个单文件 HTML
#       head-body.html  +  <script id="appData">/*APP_DATA_START*/ data.json /*APP_DATA_END*/</script>
#       + app-script.html  +  tail.html
#  输出：..\01_成品\CCC产品可视化管理信息库.html
# ============================================================
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$out  = Join-Path $here '..\01_成品\CCC产品可视化管理信息库.html'
$utf8 = New-Object System.Text.UTF8Encoding($false)

$fs = [System.IO.File]::Create($out)
try{
    function Write-Text([string]$s){
        $bytes = $utf8.GetBytes($s)
        $fs.Write($bytes, 0, $bytes.Length)
    }
    function Write-File([string]$path){
        $in = [System.IO.File]::OpenRead($path)
        try{
            $buf = New-Object byte[] 1048576
            while(($n = $in.Read($buf, 0, $buf.Length)) -gt 0){ $fs.Write($buf, 0, $n) }
        } finally { $in.Close() }
    }

    Write-Text ([System.IO.File]::ReadAllText((Join-Path $here 'head-body.html'), [System.Text.Encoding]::UTF8))
    Write-Text '<script id="appData" type="application/json">'
    Write-Text '/*APP_DATA_START*/'
    Write-File (Join-Path $here 'data.json')
    Write-Text '/*APP_DATA_END*/</script>'
    Write-Text "`n"
    Write-Text ([System.IO.File]::ReadAllText((Join-Path $here 'app-script.html'), [System.Text.Encoding]::UTF8))
    Write-File (Join-Path $here 'tail.html')
} finally { $fs.Close() }

Write-Host ("组装完成：" + (Resolve-Path $out))
Write-Host ("文件大小：" + (Get-Item $out).Length + " 字节")