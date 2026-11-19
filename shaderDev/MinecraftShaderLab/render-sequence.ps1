param(
    [Parameter(Mandatory=$true)][string]$Session,
    [Parameter(Mandatory=$true)][string]$Manifest,
    [string]$Output = ''
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
Add-Type -AssemblyName System.Drawing

$labSession = [IO.File]::ReadAllText([IO.Path]::GetFullPath($Session)) | ConvertFrom-Json
if ($labSession.state -ne 'ready') { throw 'The debug session is not ready.' }
$labSessionUri = [Uri]$labSession.baseUrl
if (!$labSessionUri.IsLoopback -or $labSessionUri.Scheme -ne 'http') { throw 'Only a local Shader Lab session is supported.' }
$labManifestPath = [IO.Path]::GetFullPath($Manifest)
$labManifest = [IO.File]::ReadAllText($labManifestPath) | ConvertFrom-Json
$labAllowedKeys = @('name','width','height','columns','uniforms','frames','camera','state','scene','entity','target','soloLayers','mutedLayers')
foreach ($labProperty in $labManifest.PSObject.Properties) {
    if ($labProperty.Name -notin $labAllowedKeys) { throw "Unknown manifest field: $($labProperty.Name)" }
}
$labSequenceName = [string]$labManifest.name
if ($labSequenceName -notmatch '^[a-zA-Z0-9_-]{1,48}$') { throw 'name must contain only ASCII letters, digits, underscores or hyphens.' }
$labWidth = if ($null -eq $labManifest.width) { 800 } else { [int]$labManifest.width }
$labHeight = if ($null -eq $labManifest.height) { 600 } else { [int]$labManifest.height }
$labColumns = if ($null -eq $labManifest.columns) { 3 } else { [int]$labManifest.columns }
$labFrames = @($labManifest.frames)
if ($labWidth -lt 16 -or $labWidth -gt 4096 -or $labHeight -lt 16 -or $labHeight -gt 4096) { throw 'Frame dimensions must be in [16, 4096].' }
if ($labWidth * $labHeight -gt 8388608) { throw 'A frame can contain at most 8 million pixels.' }
if ($labColumns -lt 1 -or $labColumns -gt 4 -or $labFrames.Count -lt 1 -or $labFrames.Count -gt 12) { throw 'columns must be in [1, 4], with 1 to 12 frames.' }
if ($labWidth * $labHeight * $labFrames.Count -gt 33554432) { throw 'A sequence can render at most 32 million pixels.' }

$labOutputPath = if ($Output) { [IO.Path]::GetFullPath($Output) } else {
    Join-Path $PSScriptRoot ('build/sequences/' + $labSequenceName + '-' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fff'))
}
if (Test-Path -LiteralPath $labOutputPath) {
    if ((Get-ChildItem -LiteralPath $labOutputPath -Force | Measure-Object).Count -ne 0) { throw "Output directory must be empty: $labOutputPath" }
} else { New-Item -ItemType Directory -Force -Path $labOutputPath | Out-Null }

$labClient = Join-Path $PSScriptRoot 'debug-client.ps1'
$labStatus = (& $labClient -Session $Session -Command status) | ConvertFrom-Json
if (!$labStatus.ok -or !$labStatus.result.loaded) { throw 'Load a valid preview before rendering a sequence.' }
$labFramesOut = New-Object 'System.Collections.Generic.List[object]'
$labFont = [Drawing.Font]::new([Drawing.FontFamily]::GenericSansSerif, 12)
$labLabelBrush = [Drawing.SolidBrush]::new([Drawing.Color]::White)
$labBackgroundBrush = [Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(255, 23, 29, 37))
$labImages = New-Object 'System.Collections.Generic.List[Drawing.Image]'
$labGraphics = $null
$labSheet = $null
try {
    foreach ($labFrame in $labFrames) {
        foreach ($labProperty in $labFrame.PSObject.Properties) {
            if ($labProperty.Name -notin @('name','time','camera','uniforms','state','scene','entity','target','soloLayers','mutedLayers')) { throw "Unknown frame field: $($labProperty.Name)" }
        }
        $labLabel = [string]$labFrame.name
        if ($labLabel -notmatch '^[a-zA-Z0-9_-]{1,40}$') { throw 'Each frame name must contain only ASCII letters, digits, underscores or hyphens.' }
        $labFrameTime = if ($null -eq $labFrame.time) { [double]::NaN } else { [double]$labFrame.time }
        if ([double]::IsNaN($labFrameTime) -or [double]::IsInfinity($labFrameTime) -or $labFrameTime -lt 0) { throw "Frame $labLabel needs a non-negative finite time in seconds." }
        $labConfigure = @{ clearOverrides = $true }
        foreach ($labKey in @('camera','state','scene','entity','target','soloLayers','mutedLayers')) {
            if ($null -ne $labManifest.$labKey) { $labConfigure[$labKey] = $labManifest.$labKey }
            if ($null -ne $labFrame.$labKey) { $labConfigure[$labKey] = $labFrame.$labKey }
        }
        $labUniforms = @{}
        if ($null -ne $labManifest.uniforms) { foreach ($labItem in $labManifest.uniforms.PSObject.Properties) { $labUniforms[$labItem.Name] = $labItem.Value } }
        if ($null -ne $labFrame.uniforms) { foreach ($labItem in $labFrame.uniforms.PSObject.Properties) { $labUniforms[$labItem.Name] = $labItem.Value } }
        if ($labUniforms.Count -gt 0) { $labConfigure.uniforms = $labUniforms }
        $labConfigureBody = $labConfigure | ConvertTo-Json -Depth 20 -Compress
        $labConfigured = (& $labClient -Session $Session -Command configure -Body $labConfigureBody) | ConvertFrom-Json
        if (!$labConfigured.ok) { throw "Could not configure frame ${labLabel}: $($labConfigured.error.message)" }

        $labRenderBody = @{width=$labWidth;height=$labHeight;time=$labFrameTime;attachments=$false} | ConvertTo-Json -Compress
        $labRendered = (& $labClient -Session $Session -Command render -Body $labRenderBody) | ConvertFrom-Json
        if (!$labRendered.ok) { throw "Could not render frame ${labLabel}: $($labRendered.error.message)" }
        $labCapture = Join-Path $labOutputPath ($labLabel + '.png')
        Copy-Item -LiteralPath $labRendered.result.capture -Destination $labCapture
        $labFramesOut.Add([ordered]@{
            name = $labLabel
            timeSeconds = $labFrameTime
            camera = $labRendered.result.camera
            sequence = $labRendered.result.sequence
            uniforms = $labRendered.result.uniforms
            capture = $labCapture
            sha256 = $labRendered.result.sha256
            customGpuMs = $labRendered.result.customGpuMs
            geometryGpuMs = $labRendered.result.geometryGpuMs
        })
        $labImages.Add([Drawing.Image]::FromFile($labCapture))
    }

    $labCellHeight = $labHeight + 36
    $labRows = [int][Math]::Ceiling($labFrames.Count / [double]$labColumns)
    $labSheet = [Drawing.Bitmap]::new($labColumns * $labWidth, $labRows * $labCellHeight)
    $labGraphics = [Drawing.Graphics]::FromImage($labSheet)
    $labGraphics.Clear([Drawing.Color]::FromArgb(255, 23, 29, 37))
    $labGraphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    for ($labIndex = 0; $labIndex -lt $labFrames.Count; $labIndex++) {
        $labX = ($labIndex % $labColumns) * $labWidth
        $labY = [int][Math]::Floor($labIndex / [double]$labColumns) * $labCellHeight
        $labGraphics.FillRectangle($labBackgroundBrush, $labX, $labY, $labWidth, 36)
        $labGraphics.DrawString(("{0}  |  t={1:0.###} s" -f $labFrames[$labIndex].name, $labFrames[$labIndex].time), $labFont, $labLabelBrush, [float]($labX + 10), [float]($labY + 8))
        $labGraphics.DrawImage($labImages[$labIndex], $labX, $labY + 36, $labWidth, $labHeight)
    }
    $labOverviewPath = Join-Path $labOutputPath 'overview.png'
    $labSheet.Save($labOverviewPath, [Drawing.Imaging.ImageFormat]::Png)
    $labReport = [ordered]@{
        protocol = 1
        name = $labSequenceName
        shader = $labStatus.result.descriptor
        gpu = $labStatus.result.gpu
        opengl = $labStatus.result.opengl
        width = $labWidth
        height = $labHeight
        frames = $labFramesOut
        overview = $labOverviewPath
    }
    $labReportPath = Join-Path $labOutputPath 'report.json'
    [IO.File]::WriteAllText($labReportPath, ($labReport | ConvertTo-Json -Depth 20), [Text.UTF8Encoding]::new($false))
    Write-Output ($labReport | ConvertTo-Json -Depth 20)
} finally {
    if ($labGraphics) { $labGraphics.Dispose() }
    if ($labSheet) { $labSheet.Dispose() }
    foreach ($labImage in $labImages) { $labImage.Dispose() }
    $labFont.Dispose()
    $labLabelBrush.Dispose()
    $labBackgroundBrush.Dispose()
}
