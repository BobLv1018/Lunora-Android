#requires -Version 7
# Offline APK verification. No installation, credentials or access to devices.
param(
    [Parameter(Mandatory)][string]$Apk,
    [ValidateSet('com.kugou.android','com.luna.music')][string]$PackageId = 'com.luna.music',
    [ValidateSet('auto', 'mobile', 'tv')][string]$Target = 'auto',
    [string]$BuildTools = '',
    [string]$CertificateSha256 = '',
    [string[]]$Architectures = @('arm64-v8a', 'armeabi-v7a', 'x86_64')
)
$ErrorActionPreference = 'Stop'
$Apk = (Resolve-Path -LiteralPath $Apk).Path
if (!$BuildTools) {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    $BuildTools = (Get-ChildItem -LiteralPath "$sdk/build-tools" -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
        Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1).FullName
}
$exe = if ($IsWindows) { '.exe' } else { '' }
$scriptExt = if ($IsWindows) { '.bat' } else { '' }
$certificate = & "$BuildTools/apksigner$scriptExt" verify --verbose --print-certs $Apk
if ($LASTEXITCODE) { throw 'APK signature verification failed' }
# Newer build tools report a certificate per scheme (V2 Signer, V3 Signer).
# Require one signer and the same SHA-256 across every reported scheme.
$counts = @($certificate | ForEach-Object {
    if ($_ -match '^Number of signers: (\d+)$') { [int]$Matches[1] }
})
if ($counts.Count -ne 1 -or $counts[0] -ne 1) { throw 'Expected a single APK signer' }
$signers = @($certificate | ForEach-Object {
    if ($_ -match '^(?:V\d+(?:\.\d+)? )?Signer(?: #\d+)?:? certificate SHA-256 digest: ([a-f0-9]{64})$') { $Matches[1] }
} | Sort-Object -Unique)
if ($signers.Count -ne 1 -or ($CertificateSha256 -and $signers[0] -ne $CertificateSha256)) {
    throw 'Unexpected signing certificate'
}
& "$BuildTools/zipalign$exe" -c -P 16 4 $Apk
if ($LASTEXITCODE) { throw 'APK ZIP alignment check failed' }
$info = & "$BuildTools/aapt2$exe" dump badging $Apk
if ($LASTEXITCODE -or !$info[0].StartsWith("package: name='$PackageId' ") -or $info -notcontains "application-label:'Lunora'") {
    throw 'Unexpected app ID or launcher label'
}
if ($info -match 'moe\.shizuku\.manager\.permission') { throw 'Obsolete island permission present' }
if (!($info -match "^launchable-activity: name='com.lladlam.melox.MainActivity'") -or
    [bool]($info -match '^leanback-launchable-activity:') -ne ($Target -ne 'mobile')) {
    throw "Wrong launcher for $Target"
}
foreach ($flag in @('android.hardware.touchscreen', 'android.software.leanback')) {
    if ($Target -eq 'mobile' -and $flag -eq 'android.software.leanback') {
        if ($info -match "^\s*uses-feature(-not-required)?: name='android\.software\.leanback'") {
            throw 'Mobile build must omit the TV feature'
        }
        continue
    }
    $required = if ($flag -eq 'android.hardware.touchscreen') { $Target -eq 'mobile' } else { $Target -eq 'tv' }
    $name = if ($required) { 'uses-feature' } else { 'uses-feature-not-required' }
    if (!($info -match "^\s*${name}: name='$([regex]::Escape($flag))'")) { throw "Wrong $flag for $Target" }
}

function Test-NativeLibraryLayout($entry, $abi) {
    # ELF headers are little-endian on all supported Android ABIs. Read the
    # prefix only. Program headers immediately follow the ELF file header.
    $header = [byte[]]::new(65536)
    $stream = $entry.Open()
    $length = 0
    try {
        while ($length -lt $header.Length) {
            $n = $stream.Read($header, $length, $header.Length - $length)
            if ($n -eq 0) { break }
            $length += $n
        }
    } finally { $stream.Dispose() }
    $machines = @{ 'arm64-v8a' = 183; 'armeabi-v7a' = 40; 'x86_64' = 62 }
    $wide = $abi -ne 'armeabi-v7a'
    if ($length -lt 64 -or [BitConverter]::ToUInt32($header, 0) -ne 0x464c457f -or
        $header[4] -ne (1 + [int]$wide) -or $header[5] -ne 1 -or
        [BitConverter]::ToUInt16($header, 18) -ne $machines[$abi]) {
        throw "Wrong ELF architecture in $($entry.FullName)"
    }
    if (!$wide) { return }
    $start = [BitConverter]::ToUInt64($header, 32)
    $size = [BitConverter]::ToUInt16($header, 54)
    $count = [BitConverter]::ToUInt16($header, 56)
    if ($size -lt 56 -or $start -gt $length -or $start + $size * $count -gt $length) {
        throw "Unexpected ELF program header in $($entry.FullName)"
    }
    $loads = 0
    for ($i = 0; $i -lt $count; $i++) {
        $at = [int]$start + $i * $size
        if ([BitConverter]::ToUInt32($header, $at) -ne 1) { continue }
        $loads++
        if ([BitConverter]::ToUInt64($header, $at + 48) -lt 16384) {
            throw "PT_LOAD below 16 KB in $($entry.FullName)"
        }
    }
    if (!$loads) { throw "Missing load segments in $($entry.FullName)" }
}

$requiredLibraries = 'libandroidx.graphics.path.so', 'libc++_shared.so', 'libffmpegJNI.so',
    'libmelox_ja_g2p.so', 'libmelox_output.so', 'libmelox_usb_audio.so', 'liboboe.so',
    'libonnxruntime.so', 'libonnxruntime4j_jni.so', 'libquickjs-android-wrapper.so'
$archive = [IO.Compression.ZipFile]::OpenRead($Apk)
try {
    $libs = @($archive.Entries | Where-Object { $_.FullName -match '^lib/[^/]+/[^/]+\.so$' })
    $abis = @($libs | ForEach-Object { $_.FullName.Split('/')[1] } | Sort-Object -Unique)
    if (!$abis.Count -or (Compare-Object $Architectures $abis)) { throw "Unexpected packaged ABI list $abis" }
    foreach ($abi in $abis) {
        $files = @($libs | Where-Object { $_.FullName.StartsWith("lib/$abi/") })
        foreach ($filename in $requiredLibraries) {
            if ($files.Name -cnotcontains $filename) { throw "Missing $filename for $abi" }
        }
        foreach ($entry in $files) { Test-NativeLibraryLayout $entry $abi }
    }
} finally { $archive.Dispose() }

[PSCustomObject]@{
    APK = $Apk
    Package = $info[0]
    Certificate = $signers[0]
    Target = $Target
    ABI = $abis -join ', '
    Libraries = $libs.Count
    SHA256 = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash.ToLowerInvariant()
}
