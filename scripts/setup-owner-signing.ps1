# Run only on the owner's trusted Windows PC; never in CI or shared cloud.
param(
    [Parameter(Mandatory=$true)][string]$KeyDirectory,
    [Parameter(Mandatory=$true)][string]$BackupDirectory
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$Repo = 'ivan-s-2001/klips'
$gh = (Get-Command gh -ErrorAction Stop).Source
$keytool = (Get-Command keytool -ErrorAction Stop).Source
function Assert-NativeSuccess([string]$Description) {
    if ($LASTEXITCODE -ne 0) { throw "$Description failed." }
}
function Send-Secret([string]$Name,[string]$Value) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $gh
    $psi.Arguments = "secret set $Name --repo $Repo"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $process = [System.Diagnostics.Process]::Start($psi)
    try {
        $process.StandardInput.Write($Value)
        $process.StandardInput.Close()
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "GitHub secret $Name was not stored." }
    } finally { $process.Dispose() }
}
$owner = (& $gh api user --jq '.login').Trim()
Assert-NativeSuccess 'GitHub account check'
if ($owner -ne 'ivan-s-2001') { throw 'Sign in as the repository owner before continuing.' }
$repoInfo = & $gh repo view $Repo --json nameWithOwner,isPrivate | ConvertFrom-Json
Assert-NativeSuccess 'Repository check'
if ($repoInfo.nameWithOwner -ne $Repo -or -not $repoInfo.isPrivate) { throw 'Expected the original private repository.' }
$names = @(& $gh secret list --repo $Repo --json name --jq '.[].name')
Assert-NativeSuccess 'Check existing GitHub secrets'
if ($names -contains 'KLIPS_KEYSTORE_BASE64' -or $names -contains 'KLIPS_KEYSTORE_PASSWORD') {
    throw 'Signing secrets already exist. Never replace the stable signing key automatically.'
}
$keyDir = (Resolve-Path -LiteralPath $KeyDirectory).Path
$backupDir = (Resolve-Path -LiteralPath $BackupDirectory).Path
$repoRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
foreach ($dir in @($keyDir,$backupDir)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) { throw 'Select existing private directories.' }
    if ($dir.StartsWith($repoRoot,[StringComparison]::OrdinalIgnoreCase) -or $dir.StartsWith('\\') -or $dir -match '(?i)OneDrive|Dropbox|Google Drive') {
        throw 'Do not store signing keys in a repository, network share or synced directory.'
    }
}
if ([IO.Path]::GetPathRoot($keyDir) -eq [IO.Path]::GetPathRoot($backupDir)) { throw 'Choose a different physical backup drive.' }
$key = Join-Path $keyDir 'klips-release.p12'
$backup = Join-Path $backupDir 'klips-release.p12'
if ((Test-Path -LiteralPath $key) -or (Test-Path -LiteralPath $backup)) { throw 'Existing signing key detected; not overwriting.' }
Write-Host 'Use private directories on trusted encrypted drives. Save your password in your own password manager; do not send it to anyone.'
if ((Read-Host 'Type CREATE to create a permanent key and store it as GitHub Actions secrets') -cne 'CREATE') { throw 'Cancelled.' }
$secure1 = Read-Host 'Keystore password (minimum 18 characters)' -AsSecureString
$secure2 = Read-Host 'Repeat password' -AsSecureString
$b1 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure1)
$b2 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure2)
try {
    $pass = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b1)
    $repeat = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b2)
    if ($pass.Length -lt 18 -or $pass -cne $repeat) { throw 'Password too short or passwords differ.' }
    $env:KLIPS_LOCAL_KEY_PASS = $pass
    & $keytool -genkeypair -storetype PKCS12 -keystore $key -storepass:env KLIPS_LOCAL_KEY_PASS -keypass:env KLIPS_LOCAL_KEY_PASS -alias klips-release -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Klips Android Release'
    Assert-NativeSuccess 'Generate signing key'
    Copy-Item -LiteralPath $key -Destination $backup -ErrorAction Stop
    if ((Get-FileHash -LiteralPath $key -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash) { throw 'Backup verification failed.' }
    & $keytool -list -keystore $backup -storetype PKCS12 -storepass:env KLIPS_LOCAL_KEY_PASS -alias klips-release
    Assert-NativeSuccess 'Verify backup and public certificate'
    $encoded = [Convert]::ToBase64String([IO.File]::ReadAllBytes($key))
    Send-Secret 'KLIPS_KEYSTORE_BASE64' $encoded
    Send-Secret 'KLIPS_KEYSTORE_PASSWORD' $pass
    Write-Host 'Signing key and backup verified. Both Actions secrets stored. Do not lose or replace the key. No APK released.'
} finally {
    Remove-Item Env:KLIPS_LOCAL_KEY_PASS -ErrorAction SilentlyContinue
    $pass = $null; $repeat = $null; $encoded = $null
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b1)
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b2)
    $secure1.Dispose(); $secure2.Dispose()
}
