<#
.SYNOPSIS
    Imports the CrossDesk custom self-signed code-signing public certificate into
    the local machine's Trusted Root and Trusted Publisher certificate stores.

.DESCRIPTION
    Extracts the public certificate directly from a signed CrossDesk binary
    (no private key / .pfx needed) or loads an exported .cer file, then imports
    it idempotently into Cert:\LocalMachine\Root and
    Cert:\LocalMachine\TrustedPublisher.

.EXAMPLE
    .\trust_custom_cert.ps1
    .\trust_custom_cert.ps1 -BinaryPath "D:\AppGallery\CrossDesk\CrossDesk.exe"
    .\trust_custom_cert.ps1 -CertPath ".\crossdesk-win.cer"
#>
[CmdletBinding()]
param(
    [string]$BinaryPath = "",
    [string]$CertPath = ""
)

$ErrorActionPreference = "Stop"

function Test-IsAdministrator {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Resolve-DefaultBinaryPath {
    $candidates = @(
        "D:\AppGallery\CrossDesk\CrossDesk.exe",
        (Join-Path $env:ProgramFiles "CrossDesk\CrossDesk.exe"),
        (Join-Path ${env:ProgramFiles(x86)} "CrossDesk\CrossDesk.exe")
    )
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            return $candidate
        }
    }
    return ""
}

if ([string]::IsNullOrWhiteSpace($CertPath) -and [string]::IsNullOrWhiteSpace($BinaryPath)) {
    $BinaryPath = Resolve-DefaultBinaryPath
    if ([string]::IsNullOrWhiteSpace($BinaryPath)) {
        throw "No CrossDesk.exe found automatically. Pass -BinaryPath <path-to-signed-exe> or -CertPath <path-to-cer>."
    }
}

if (-not (Test-IsAdministrator)) {
    $relaunchArgs = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$PSCommandPath`"")
    if (-not [string]::IsNullOrWhiteSpace($BinaryPath)) {
        $relaunchArgs += @("-BinaryPath", "`"$BinaryPath`"")
    }
    if (-not [string]::IsNullOrWhiteSpace($CertPath)) {
        $relaunchArgs += @("-CertPath", "`"$CertPath`"")
    }
    Write-Host "Requesting Administrator privileges to import the certificate into LocalMachine stores..."
    $proc = Start-Process -FilePath "powershell.exe" -ArgumentList $relaunchArgs -Verb RunAs -PassThru -Wait
    exit $proc.ExitCode
}

$cert = $null
if (-not [string]::IsNullOrWhiteSpace($CertPath)) {
    if (-not (Test-Path -LiteralPath $CertPath)) {
        throw "Certificate file not found: $CertPath"
    }
    $cert = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2($CertPath)
} else {
    if (-not (Test-Path -LiteralPath $BinaryPath)) {
        throw "Signed binary not found: $BinaryPath"
    }
    $sig = Get-AuthenticodeSignature -LiteralPath $BinaryPath
    if (-not $sig -or -not $sig.SignerCertificate) {
        throw "No Authenticode signer certificate found on: $BinaryPath"
    }
    $cert = $sig.SignerCertificate
}

Write-Host "Certificate Subject   : $($cert.Subject)"
Write-Host "Certificate Thumbprint: $($cert.Thumbprint)"
Write-Host "Valid Period          : $($cert.NotBefore) .. $($cert.NotAfter)"

$tempCer = Join-Path $env:TEMP "crossdesk-trust-$($cert.Thumbprint).cer"
try {
    [System.IO.File]::WriteAllBytes(
        $tempCer,
        $cert.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Cert)
    )

    foreach ($storePath in @("Cert:\LocalMachine\Root", "Cert:\LocalMachine\TrustedPublisher")) {
        $existing = Get-ChildItem -Path $storePath | Where-Object { $_.Thumbprint -eq $cert.Thumbprint } | Select-Object -First 1
        if ($existing) {
            Write-Host "[OK] Already present in $storePath"
        } else {
            Import-Certificate -FilePath $tempCer -CertStoreLocation $storePath | Out-Null
            Write-Host "[OK] Imported into $storePath"
        }
    }
} finally {
    if (Test-Path -LiteralPath $tempCer) {
        Remove-Item -LiteralPath $tempCer -Force -ErrorAction SilentlyContinue
    }
}

if (-not [string]::IsNullOrWhiteSpace($BinaryPath) -and (Test-Path -LiteralPath $BinaryPath)) {
    $verified = Get-AuthenticodeSignature -LiteralPath $BinaryPath
    Write-Host "Authenticode verification for ${BinaryPath}: Status=$($verified.Status)"
    if ($verified.Status -ne "Valid") {
        throw "Certificate import completed, but Authenticode status is still $($verified.Status): $($verified.StatusMessage)"
    }
}

Write-Host "Done: local machine now trusts this CrossDesk code-signing certificate."
