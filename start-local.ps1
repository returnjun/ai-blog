<#
.SYNOPSIS
    打包并在本机启动个人网站后端。首次创建站主账号时加 -BootstrapAdmin。
.EXAMPLE
    .\start-local.ps1 -BootstrapAdmin
.EXAMPLE
    .\start-local.ps1 -Maven 'C:\tools\apache-maven\bin\mvn.cmd' -Port 8091
#>
[CmdletBinding()]
param(
    [switch] $BootstrapAdmin,
    [ValidateRange(1, 65535)] [int] $Port = 8091,
    [string] $Maven
)

$ErrorActionPreference = 'Stop'

function Read-PrivateValue([string] $Prompt) {
    $secret = Read-Host -Prompt $Prompt -AsSecureString
    try {
        if ($secret.Length -eq 0) { throw "$Prompt 不能为空。" }
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
        try {
            return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        }
    } finally {
        $secret.Dispose()
    }
}

function Find-Maven([string] $Requested) {
    if ($Requested) {
        if (Test-Path -LiteralPath $Requested -PathType Container) {
            $Requested = Join-Path $Requested 'bin\mvn.cmd'
        }
        if (Test-Path -LiteralPath $Requested -PathType Leaf) {
            return (Resolve-Path -LiteralPath $Requested).Path
        }
        return (Get-Command -Name $Requested -CommandType Application -ErrorAction Stop).Source
    }

    $wrapper = Join-Path $PSScriptRoot 'mvnw.cmd'
    if (Test-Path -LiteralPath $wrapper) { return $wrapper }
    $installed = Get-Command -Name mvn.cmd -CommandType Application -ErrorAction SilentlyContinue
    $candidates = @()
    if ($installed) { $candidates += $installed.Source }
    $cacheRoot = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.m2\wrapper\dists'
    if (Test-Path -LiteralPath $cacheRoot -PathType Container) {
        $distDirs = Get-ChildItem -LiteralPath $cacheRoot -Directory |
            Where-Object { $_.Name -match '^apache-maven-\d+\.\d+\.\d+$' } |
            Sort-Object { [version]($_.Name.Substring('apache-maven-'.Length)) } -Descending
        foreach ($dist in $distDirs) {
            foreach ($bundle in (Get-ChildItem -LiteralPath $dist.FullName -Directory)) {
                $cached = Join-Path $bundle.FullName 'bin\mvn.cmd'
                if (Test-Path -LiteralPath $cached -PathType Leaf) { $candidates += $cached }
            }
        }
    }
    $compatible = $null
    foreach ($candidate in $candidates) {
        $banner = (& $candidate --version | Out-String) -replace '\x1B\[[0-9;]*m', ''
        if ($LASTEXITCODE -eq 0 -and $banner -match 'Apache Maven (\d+\.\d+\.\d+)') {
            $version = [version]$Matches[1]
            if ($version -ge [version]'3.9.0') { return $candidate }
            if (!$compatible -and $version -ge [version]'3.6.3') { $compatible = $candidate }
        }
    }
    if ($compatible) { return $compatible }
    throw '请安装 Maven 3.9.x 或用 -Maven 指定其 bin\mvn.cmd 路径。'
}

# Java 17 JDK 同时用于 Maven 编译和应用运行。
$originalJava = $env:JAVA_HOME
$originalDb = $env:PERSONAL_SITE_DB_PASSWORD
$originalAdminName = $env:PERSONAL_SITE_ADMIN_USERNAME
$originalAdminPassword = $env:PERSONAL_SITE_ADMIN_PASSWORD
Push-Location -LiteralPath $PSScriptRoot
try {
    if ($env:JAVA_HOME) {
        $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    } else {
        $java = (Get-Command java.exe -CommandType Application -ErrorAction Stop).Source
    }
    if (!(Test-Path -LiteralPath $java -PathType Leaf)) { throw 'JAVA_HOME 未指向 JDK，请配置 Java 17。' }
    # Java 将版本信息写至标准错误；Windows PowerShell 5.1 在读该输出时需要保留文本。
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $javaProperties = (& $java '-XshowSettings:properties' '-version' 2>&1 | Out-String)
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    if ($javaProperties -notmatch '(?m)^\s*java\.specification\.version\s*=\s*17\s*$' -or
        $javaProperties -notmatch '(?m)^\s*java\.home\s*=\s*(.+?)[ \t]*\r?$') {
        throw '请将 JAVA_HOME 指向 Java 17 JDK。'
    }
    $env:JAVA_HOME = $Matches[1]
    $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    if (!(Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) { throw '需要完整 Java 17 JDK 进行编译。' }

    $mavenCmd = Find-Maven $Maven
    & $mavenCmd -pl blog-app -am '-DskipTests' clean package
    if ($LASTEXITCODE -ne 0) { throw "Maven 打包失败，退出码 $LASTEXITCODE。" }
    $jar = Join-Path $PSScriptRoot 'blog-app\target\blog-app.jar'
    if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw '打包结束后未找到 blog-app.jar。' }

    if ([string]::IsNullOrEmpty($env:PERSONAL_SITE_DB_PASSWORD)) {
        $env:PERSONAL_SITE_DB_PASSWORD = Read-PrivateValue '本机 MySQL 密码'
    }
    if ($BootstrapAdmin) {
        if ([string]::IsNullOrWhiteSpace($env:PERSONAL_SITE_ADMIN_USERNAME)) {
            $env:PERSONAL_SITE_ADMIN_USERNAME = (Read-Host '首个管理员登录名').Trim()
        }
        if ([string]::IsNullOrWhiteSpace($env:PERSONAL_SITE_ADMIN_USERNAME)) { throw '管理员登录名不能为空。' }
        if ([string]::IsNullOrEmpty($env:PERSONAL_SITE_ADMIN_PASSWORD)) {
            $env:PERSONAL_SITE_ADMIN_PASSWORD = Read-PrivateValue '首个管理员密码（至少 12 字符，UTF-8 不超过 72 字节）'
        }
    } else {
        [Environment]::SetEnvironmentVariable('PERSONAL_SITE_ADMIN_USERNAME', $null, 'Process')
        [Environment]::SetEnvironmentVariable('PERSONAL_SITE_ADMIN_PASSWORD', $null, 'Process')
    }
    Write-Host "后端站点设置接口 http://127.0.0.1:$Port/api/v1/settings"
    Write-Host '独立前端请在 blog-front 目录运行 npm start。按 Ctrl+C 停止后端。'
    & $java '-Dfile.encoding=UTF-8' -jar $jar "--server.port=$Port" '--server.address=127.0.0.1' '--spring.profiles.active=dev'
    if ($LASTEXITCODE -ne 0) { throw "应用退出，退出码 $LASTEXITCODE。" }
} finally {
    [Environment]::SetEnvironmentVariable('JAVA_HOME', $originalJava, 'Process')
    [Environment]::SetEnvironmentVariable('PERSONAL_SITE_DB_PASSWORD', $originalDb, 'Process')
    [Environment]::SetEnvironmentVariable('PERSONAL_SITE_ADMIN_USERNAME', $originalAdminName, 'Process')
    [Environment]::SetEnvironmentVariable('PERSONAL_SITE_ADMIN_PASSWORD', $originalAdminPassword, 'Process')
    Pop-Location
}
