#Requires -Version 7.0

$ErrorActionPreference = 'Stop'
$secureKey = $null
try {
    . "$PSScriptRoot/qwen-credential-native.ps1"
    $target = [SmartMenuApp.Windows.QwenCredential]::Target
    if ([SmartMenuApp.Windows.QwenCredential]::Exists($target)) {
        $answer = Read-Host 'A credential already exists. Replace it? [y/N]'
        if ($answer -notin @('y', 'yes')) {
            [Console]::Error.WriteLine('Credential setup canceled.')
            exit 1
        }
    }

    $secureKey = Read-Host 'Enter the Model Studio API Key' -AsSecureString
    [SmartMenuApp.Windows.QwenCredential]::Write($target, $secureKey)
    if (-not [SmartMenuApp.Windows.QwenCredential]::Test($target)) { throw 'Credential could not be verified.' }
    'Credential configured'
} catch {
    [Console]::Error.WriteLine('Credential setup failed. ' + $_.Exception.GetBaseException().Message)
    exit 1
} finally {
    if ($null -ne $secureKey) { $secureKey.Dispose() }
}
