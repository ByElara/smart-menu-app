#Requires -Version 7.0

$ErrorActionPreference = 'Stop'
try {
    . "$PSScriptRoot/qwen-credential-native.ps1"
    $target = [SmartMenuApp.Windows.QwenCredential]::Target
    if (-not [SmartMenuApp.Windows.QwenCredential]::Exists($target)) {
        'Credential was not found'
        exit 0
    }

    $answer = Read-Host 'Delete the Smart Menu App credential for this Windows account? [y/N]'
    if ($answer -notin @('y', 'yes') -or (Read-Host 'Type DELETE to confirm') -cne 'DELETE') {
        'Credential deletion canceled'
        exit 0
    }

    if ([SmartMenuApp.Windows.QwenCredential]::Delete($target)) { 'Credential removed' }
    else { 'Credential was not found' }
} catch {
    [Console]::Error.WriteLine('Credential removal failed. ' + $_.Exception.GetBaseException().Message)
    exit 1
}
