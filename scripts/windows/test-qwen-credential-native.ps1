#Requires -Version 7.0

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/qwen-credential-native.ps1"
$target = 'SmartMenuApp/Tests/Qwen/' + [Guid]::NewGuid().ToString('N')
$keyName = [SmartMenuApp.Windows.QwenCredential]::EnvironmentName
$synthetic = 'synthetic-test-only-' + [Guid]::NewGuid().ToString('N')
$secure = ConvertTo-SecureString $synthetic -AsPlainText -Force
$child = $null
$info = [Diagnostics.ProcessStartInfo]::new()
$info.FileName = Join-Path $PSHOME 'pwsh.exe'
$info.UseShellExecute = $false

try {
    if ([SmartMenuApp.Windows.QwenCredential]::Exists($target)) { throw 'Test target already exists.' }
    [SmartMenuApp.Windows.QwenCredential]::Write($target, $secure)
    if (-not [SmartMenuApp.Windows.QwenCredential]::Test($target)) { throw 'Test credential could not be read.' }

    $expected = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($synthetic)))
    $info.Environment['SMART_MENU_EXPECTED_TEST_DIGEST'] = $expected
    foreach ($argument in '-NoProfile', '-NonInteractive', '-Command', @'
$value = $env:DASHSCOPE_API_KEY
if (!$value) { exit 2 }
$hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($value)))
if ($hash -cne $env:SMART_MENU_EXPECTED_TEST_DIGEST) { exit 3 }
exit 0
'@) { $info.ArgumentList.Add($argument) }

    try {
        [SmartMenuApp.Windows.QwenCredential]::InjectIntoChild($target, $info)
        $child = [Diagnostics.Process]::Start($info)
    } finally {
        [void]$info.Environment.Remove($keyName)
    }
    if (-not $child.WaitForExit(10000) -or $child.ExitCode -ne 0) { throw 'Test child could not inherit the isolated credential.' }
    if ($info.Environment.ContainsKey($keyName)) { throw 'Test child launch data retained a credential.' }
    if (-not [SmartMenuApp.Windows.QwenCredential]::Delete($target) -or [SmartMenuApp.Windows.QwenCredential]::Exists($target)) {
        throw 'Test credential deletion could not be verified.'
    }
    'Credential API write, read, child injection and delete passed (synthetic credential only).'
} finally {
    $secure.Dispose()
    Remove-Variable synthetic -ErrorAction SilentlyContinue
    if ($null -ne $child) {
        if (-not $child.HasExited) { $child.Kill(); $child.WaitForExit() }
        $child.Dispose()
    }
    if ([SmartMenuApp.Windows.QwenCredential]::Exists($target)) { [void][SmartMenuApp.Windows.QwenCredential]::Delete($target) }
}
