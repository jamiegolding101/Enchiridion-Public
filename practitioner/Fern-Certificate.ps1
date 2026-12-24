# The phone receives only the public certificate. Keep this computer's private
# key encrypted for this Windows user, outside the project and cloud folders.
param([string] $PublicFile, [switch] $ForServer)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
$folder = Join-Path $env:LOCALAPPDATA 'Enchiridion\FernPractice'
$path = Join-Path $folder 'wifi-070.dpapi'
$scope = [System.Security.Cryptography.DataProtectionScope]::CurrentUser
if ($ForServer -and $PublicFile) { throw 'Select only one certificate operation.' }
if (-not $ForServer -and !$PublicFile) { throw 'Choose an output for the Android public certificate.' }
if (!(Test-Path -LiteralPath $path)) {
    if ($ForServer) { throw 'Build the Wi-Fi owner app on this computer first.' }
    [IO.Directory]::CreateDirectory($folder) | Out-Null
    $rsa = [System.Security.Cryptography.RSA]::Create(2048)
    try {
        $request = [System.Security.Cryptography.X509Certificates.CertificateRequest]::new(
            'CN=fern.test', $rsa, [System.Security.Cryptography.HashAlgorithmName]::SHA256,
            [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
        $names = [System.Security.Cryptography.X509Certificates.SubjectAlternativeNameBuilder]::new()
        $names.AddDnsName('fern.test')
        $request.CertificateExtensions.Add($names.Build())
        $now = [DateTimeOffset]::UtcNow
        $certificate = $request.CreateSelfSigned($now.AddHours(-1), $now.AddYears(1))
        $bytes = $certificate.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Pfx, '')
        $protectedBytes = [System.Security.Cryptography.ProtectedData]::Protect($bytes, $null, $scope)
        $stream = [IO.File]::Open($path, [IO.FileMode]::CreateNew)
        try { $stream.Write($protectedBytes, 0, $protectedBytes.Length) } finally { $stream.Dispose() }
    } finally {
        if ($bytes) { [Array]::Clear($bytes, 0, $bytes.Length) }
        if ($certificate) { $certificate.Dispose() }
        $rsa.Dispose()
    }
}
$identity = [System.Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($path), $null, $scope)
try {
    $cert = [System.Security.Cryptography.X509Certificates.X509Certificate2]::new($identity, '',
        [System.Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet)
    if (!$cert.HasPrivateKey -or $cert.NotAfter -le [DateTime]::Now) { throw 'Refresh the Fern identity and rebuild both phones.' }
    if ($ForServer) {
        # The launcher reads a child-process pipe. Never print key material in a terminal.
        if (![Console]::IsOutputRedirected) { throw 'Use the Fern launcher.' }
        $output = [Console]::OpenStandardOutput()
        $output.Write($identity, 0, $identity.Length)
        $output.Flush()
    } else {
        [IO.File]::WriteAllBytes($PublicFile, $cert.RawData)
    }
} finally {
    if ($cert) { $cert.Dispose() }
    [Array]::Clear($identity, 0, $identity.Length)
}
