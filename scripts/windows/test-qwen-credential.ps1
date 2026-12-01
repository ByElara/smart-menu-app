#Requires -Version 7.0

$ErrorActionPreference = 'Stop'
try {
    . "$PSScriptRoot/qwen-credential-native.ps1"
    if (-not [SmartMenuApp.Windows.QwenCredential]::Test([SmartMenuApp.Windows.QwenCredential]::Target)) {
        [Console]::Error.WriteLine('Credential not found. Run setup-qwen-credential.ps1 under this Windows account.')
        exit 1
    }
    'Credential available'
} catch {
    [Console]::Error.WriteLine('Credential check failed. ' + $_.Exception.GetBaseException().Message)
    exit 1
}
