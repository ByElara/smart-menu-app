#Requires -Version 7.0

param(
    [switch]$EnableSemantic,
    [ValidateRange(1, 65535)][int]$Port = 18091,
    [string]$JavaPath,
    [string]$JarPath
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../..").Path
$keyName = 'DASHSCOPE_API_KEY'
$childInfo = $null
$backend = $null
$exitCode = 1

try {
    if (-not $IsWindows) { throw 'This launcher requires Windows.' }
    if (-not $JavaPath -and $env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin/java.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { $JavaPath = $candidate }
    }
    if (-not $JavaPath) {
        $java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        $JavaPath = $java.Source
    }
    if (-not $JavaPath) { $JavaPath = 'C:/Program Files/Android/openjdk/jdk-21.0.8/bin/java.exe' }
    if (-not (Test-Path -LiteralPath $JavaPath -PathType Leaf)) { throw 'Java was not found. Set JAVA_HOME or pass -JavaPath.' }
    $JavaPath = (Resolve-Path -LiteralPath $JavaPath).Path

    if (-not $JarPath) { $JarPath = Join-Path $root 'backend/build/libs/menu-backend-0.1.0.jar' }
    if (-not (Test-Path -LiteralPath $JarPath -PathType Leaf)) { throw 'Backend JAR was not found. Build it with backend/gradlew.bat bootJar.' }
    $JarPath = (Resolve-Path -LiteralPath $JarPath).Path

    $dbUrl = $env:MENU_DB_URL
    if (-not $dbUrl) { $dbUrl = 'jdbc:postgresql://127.0.0.1:55432/menu_qwen_live_call_20261201' }
    $dbAddress = [regex]::Match($dbUrl, '^jdbc:postgresql://(?<host>127\.0\.0\.1|localhost|\[::1\]):(?<port>\d{1,5})/[^/?#\s]+(?:\?[^#\s]*)?$')
    $dbPort = [int]$dbAddress.Groups['port'].Value
    if (-not $dbAddress.Success -or $dbPort -lt 1 -or $dbPort -gt 65535) {
        throw 'MENU_DB_URL must identify a local PostgreSQL database with a loopback address and explicit port.'
    }
    $dbHost = $dbAddress.Groups['host'].Value.Trim('[', ']')
    $connection = [Net.Sockets.TcpClient]::new()
    try {
        [void]$connection.ConnectAsync($dbHost, $dbPort).WaitAsync([TimeSpan]::FromSeconds(3)).GetAwaiter().GetResult()
    } catch {
        throw 'Local PostgreSQL is unreachable. Start the database and check MENU_DB_URL.'
    } finally {
        $connection.Dispose()
    }

    $childInfo = [Diagnostics.ProcessStartInfo]::new()
    $childInfo.FileName = $JavaPath
    $childInfo.WorkingDirectory = $root
    $childInfo.UseShellExecute = $false
    $childInfo.ArgumentList.Add('-jar')
    $childInfo.ArgumentList.Add($JarPath)
    [void]$childInfo.Environment.Remove($keyName)
    $childInfo.Environment['SPRING_PROFILES_ACTIVE'] = 'local-menu,ocr-paddle'
    [void]$childInfo.Environment.Remove('MENU_SEMANTIC_FIXTURE_FILE')
    $childInfo.Environment['MENU_HTTP_ADDRESS'] = '127.0.0.1'
    $childInfo.Environment['MENU_HTTP_PORT'] = [string]$Port
    $childInfo.Environment['MENU_DB_ENABLED'] = 'true'
    $childInfo.Environment['MENU_DB_URL'] = $dbUrl
    if (-not $env:MENU_DB_USER) { $childInfo.Environment['MENU_DB_USER'] = 'menu_bootstrap' }
    if (-not $env:MENU_DB_PASSWORD) {
        $databasePassword = Join-Path $root '.deps/bootstrap-db.password'
        if (-not (Test-Path -LiteralPath $databasePassword -PathType Leaf)) { throw 'Local database password is missing. Set MENU_DB_PASSWORD for this session.' }
        $childInfo.Environment['MENU_DB_PASSWORD'] = (Get-Content -LiteralPath $databasePassword -Raw).Trim()
    }

    $childInfo.Environment['MENU_IMPORT_ENABLED'] = 'true'
    $childInfo.Environment['MENU_RECOGNITION_ENABLED'] = 'true'
    if (-not $env:MENU_IMPORT_STORAGE_ROOT) {
        $childInfo.Environment['MENU_IMPORT_STORAGE_ROOT'] = Join-Path $root '.deps/local-backend-objects'
    }
    $identityPath = Join-Path $root '.deps/central-local-session.json'
    if (-not $env:MENU_DEV_SESSIONS -and (Test-Path -LiteralPath $identityPath -PathType Leaf)) {
        try { $identity = Get-Content -LiteralPath $identityPath -Raw | ConvertFrom-Json }
        catch { throw 'Local development session configuration could not be read.' }
        $childInfo.Environment['MENU_DEV_SESSIONS'] = ConvertTo-Json -Compress -InputObject @(@{
            token = $identity.token
            actorId = $identity.actorId
            storeId = $identity.storeId
            menuId = $identity.menuId
        })
        Remove-Variable identity
    }
    if (-not $env:MENU_PADDLE_OCR_PORT) { $childInfo.Environment['MENU_PADDLE_OCR_PORT'] = '18087' }
    if (-not $env:MENU_OCR_TIMEOUT_SECONDS) { $childInfo.Environment['MENU_OCR_TIMEOUT_SECONDS'] = '70' }

    $childInfo.Environment['DASHSCOPE_BASE_URL'] = 'https://ws-qgyefay4nu4luni2.cn-beijing.maas.aliyuncs.com/compatible-mode/v1'
    $childInfo.Environment['MENU_SEMANTIC_MODEL'] = 'qwen3.7-flash-2026-07-15'
    $childInfo.Environment['MENU_SEMANTIC_TIMEOUT_SECONDS'] = '30'
    $childInfo.Environment['MENU_SEMANTIC_MAX_OUTPUT_TOKENS'] = '1500'
    $childInfo.Environment['MENU_SEMANTIC_ENABLED'] = if ($EnableSemantic) { 'true' } else { 'false' }
    if (-not $EnableSemantic) { [void]$childInfo.Environment.Remove('MENU_SEMANTIC_ALLOWED_SHA256') }

    try {
        if ($EnableSemantic) {
            . "$PSScriptRoot/qwen-credential-native.ps1"
            [SmartMenuApp.Windows.QwenCredential]::InjectIntoChild([SmartMenuApp.Windows.QwenCredential]::Target, $childInfo)
        }
        $backend = [Diagnostics.Process]::Start($childInfo)
    } finally {
        # .NET needs a temporary managed value for the child environment. Drop launcher copies after process creation.
        [void]$childInfo.Environment.Remove($keyName)
        [void]$childInfo.Environment.Remove('MENU_DB_PASSWORD')
        [void]$childInfo.Environment.Remove('MENU_DEV_SESSIONS')
    }
    $backend.WaitForExit()
    $exitCode = $backend.ExitCode
} catch {
    [Console]::Error.WriteLine('Backend launch failed. ' + $_.Exception.GetBaseException().Message)
} finally {
    if ($null -ne $childInfo) {
        [void]$childInfo.Environment.Remove($keyName)
        [void]$childInfo.Environment.Remove('MENU_DB_PASSWORD')
        [void]$childInfo.Environment.Remove('MENU_DEV_SESSIONS')
    }
    if ($null -ne $backend) {
        try { if (-not $backend.HasExited) { $backend.Kill(); $backend.WaitForExit() } }
        finally { $backend.Dispose() }
    }
}
exit $exitCode
