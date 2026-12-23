# The Node service calls this helper through private pipes. Keep keys out of
# command arguments, console messages and temporary plaintext files.
param([Parameter(Mandatory)][ValidateSet('Protect', 'Unprotect')][string] $Action)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
$scope = [System.Security.Cryptography.DataProtectionScope]::CurrentUser
$bytes = [Convert]::FromBase64String([Console]::In.ReadToEnd())
try {
    if ($Action -eq 'Protect') {
        if ($bytes.Length -ne 32) { throw 'Invalid key length.' }
        $result = [System.Security.Cryptography.ProtectedData]::Protect($bytes, $null, $scope)
    } else {
        $result = [System.Security.Cryptography.ProtectedData]::Unprotect($bytes, $null, $scope)
        if ($result.Length -ne 32) { throw 'Invalid protected key.' }
    }
    [Console]::Out.Write([Convert]::ToBase64String($result))
} finally {
    [Array]::Clear($bytes, 0, $bytes.Length)
    if ($result) { [Array]::Clear($result, 0, $result.Length) }
}
