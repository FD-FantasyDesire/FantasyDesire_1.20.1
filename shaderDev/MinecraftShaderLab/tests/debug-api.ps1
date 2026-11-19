param([string]$Root = (Split-Path $PSScriptRoot -Parent))
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
Add-Type -AssemblyName System.Drawing
$labTestRoot = Join-Path $Root ('build/api-tests/' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,6))
New-Item -ItemType Directory -Force $labTestRoot | Out-Null
$labSessionPath = Join-Path $labTestRoot 'session.json'
$labChecks = New-Object 'System.Collections.Generic.List[string]'
$labClient = [Net.Http.HttpClient]::new()
$labClient.Timeout = [TimeSpan]::FromSeconds(40)
$labSession = $null
$labHelper = $null
function Assert-Lab([bool]$Condition, [string]$Message) {
    if (!$Condition) { throw $Message }
    $labChecks.Add($Message)
}
function Invoke-Lab([string]$Path, $Body = $null, [int]$Expected = 200, [bool]$Auth = $true) {
    $method = if ($null -eq $Body) { [Net.Http.HttpMethod]::Get } else { [Net.Http.HttpMethod]::Post }
    $request = [Net.Http.HttpRequestMessage]::new($method, ($labSession.baseUrl + $Path))
    if ($Auth) { $request.Headers.Add('X-ShaderLab-Token', $labSession.token) }
    if ($null -ne $Body) { $request.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 12 -Compress), [Text.Encoding]::UTF8, 'application/json') }
    try {
        $response = $labClient.SendAsync($request).GetAwaiter().GetResult()
        try {
            $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ([int]$response.StatusCode -ne $Expected) { throw "Unexpected HTTP status $($response.StatusCode) for ${Path}: $text" }
            return $text | ConvertFrom-Json
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
try {
    # 与双击入口相同的 Windows PowerShell 5.1；子进程及其 GL 窗口均不显示。
    $labHelper = Start-Process -FilePath "$env:SystemRoot/System32/WindowsPowerShell/v1.0/powershell.exe" -WindowStyle Hidden -PassThru -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"' + $Root + '/run.ps1"'),'-DebugServer','-SessionFile',('"' + $labSessionPath + '"')) -RedirectStandardOutput "$labTestRoot/server.out.log" -RedirectStandardError "$labTestRoot/server.err.log"
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    while (!(Test-Path -LiteralPath $labSessionPath)) {
        if ($labHelper.HasExited) { throw "Debug server exited; see $labTestRoot/server.err.log" }
        if ([DateTime]::UtcNow -gt $deadline) { throw 'Debug server startup timed out' }
        Start-Sleep -Milliseconds 100
    }
    $labSession = [IO.File]::ReadAllText($labSessionPath) | ConvertFrom-Json
    Assert-Lab ($labSession.state -eq 'ready' -and !$labSession.visible) 'Hidden server publishes ready session'
    $unauthorized = Invoke-Lab '/v1/status' $null 403 $false
    Assert-Lab (!$unauthorized.ok -and $unauthorized.error.kind -eq 'forbidden') 'Missing token is rejected'
    $state = (Invoke-Lab '/v1/status').result
    Assert-Lab ($state.loaded -and !$state.visible -and $state.paused) 'Status exposes loaded deterministic renderer without visible windows'
    $clientState = (& "$Root/debug-client.ps1" -Session $labSessionPath -Command status) | ConvertFrom-Json
    Assert-Lab ($clientState.ok -and $clientState.result.pid -eq $labSession.pid) 'CLI client reads the same hidden session'
    $noFrame = Invoke-Lab '/v1/frame.png' $null 404
    Assert-Lab ($noFrame.error.kind -eq 'no_frame') 'PNG endpoint reports no frame before render'

    $procedural = (Invoke-Lab '/v1/procedural' @{enabled=$true;mode='only';shape='ring';color='#43D9D0';alpha=0.65;radius=2.4;lifetime=1.2;startTime=0;seed=73;segments=48;instances=1}).result
    $proceduralA = (Invoke-Lab '/v1/render' @{width=320;height=240;time=0.45}).result
    $proceduralB = (Invoke-Lab '/v1/render' @{width=320;height=240;time=0.45}).result
    Assert-Lab ($procedural.procedural.customShaderRequired -eq $false -and $procedural.procedural.builtinShaderUsed -and $procedural.proceduralOnly) 'Procedural API selects the built-in vertex-color path without a user effect shader'
    Assert-Lab ($proceduralA.sha256 -eq $proceduralB.sha256 -and $proceduralB.procedural.vertices -eq 48*6 -and $proceduralB.builtinVertexGpuMs -ge 0) 'Seeded ring is deterministic and reports generated geometry and GPU draw time'
    $proceduralInvalid = Invoke-Lab '/v1/procedural' @{segments=3} 400
    Assert-Lab (!$proceduralInvalid.ok -and (Invoke-Lab '/v1/status').result.procedural.segments -eq 48) 'Invalid procedural settings preserve the prior configuration'
    $proceduralBadColor = Invoke-Lab '/v1/procedural' @{color='##43D9D0'} 400
    Assert-Lab (!$proceduralBadColor.ok -and (Invoke-Lab '/v1/status').result.procedural.color -eq '43D9D0') 'Procedural color accepts exactly six hex digits with at most one prefix'
    $proceduralBenchmark = (Invoke-Lab '/v1/benchmark' @{width=320;height=240;times=@(0.45);samples=2;warmup=1}).result.measurements[0]
    Assert-Lab ($proceduralBenchmark.builtinVertexGpuMs.Count -eq 2 -and $proceduralBenchmark.proceduralGenerationCpuMs.Count -eq 2 -and $proceduralBenchmark.proceduralUploadCpuMs.Count -eq 2) 'Benchmark separates procedural generation, upload and GPU samples'
    Invoke-Lab '/v1/procedural' @{enabled=$false} | Out-Null

    foreach ($name in @('surface','entity','sky','depth','fantasy-rift','fantasy-void','fantasy-frost')) {
        $loaded = (Invoke-Lab '/v1/load' @{path="examples/$name.preview.json"}).result
        $rendered = (Invoke-Lab '/v1/render' @{width=640;height=480;time=2.75;attachments=($name -eq 'depth')}).result
        Assert-Lab ($loaded.loaded -and (Test-Path -LiteralPath $rendered.capture) -and $rendered.sha256.Length -eq 64) "GPU capture via API: $name"
        if ($name -eq 'depth') {
            Assert-Lab ((Get-Item -LiteralPath $rendered.depth.terrain.raw).Length -eq 640*480*4) 'Depth float32 dump size matches framebuffer'
            $terrain = [IO.File]::ReadAllBytes($rendered.depth.terrain.raw)
            $scene = [IO.File]::ReadAllBytes($rendered.depth.scene.raw)
            $occluded = 0
            for ($i=0; $i -lt $terrain.Length; $i+=4) { if ([BitConverter]::ToSingle($scene,$i) -lt [BitConverter]::ToSingle($terrain,$i)-0.000001) { $occluded++ } }
            Assert-Lab ($occluded -gt 20) 'Depth snapshots retain entity occlusion'
        }
    }
    Invoke-Lab '/v1/load' @{path='examples/surface.preview.json'} | Out-Null
    $first = (Invoke-Lab '/v1/render' @{time=1.25;width=320;height=240}).result
    $second = (Invoke-Lab '/v1/render' @{time=1.25;width=320;height=240}).result
    Assert-Lab ($first.sha256 -eq $second.sha256) 'Fixed time and camera produce identical PNG hashes'
    $configured = (Invoke-Lab '/v1/configure' @{uniforms=@{Pulse=1.0};camera=@{yaw=80;pitch=12}}).result
    $changed = (Invoke-Lab '/v1/render' @{}).result
    Assert-Lab ($changed.sha256 -ne $first.sha256 -and $configured.camera.yaw -eq 80) 'Camera and uniform commands affect actual pixels'
    $pulse = @($changed.uniforms | Where-Object { $_.name -eq 'Pulse' })[0]
    Assert-Lab ($pulse.uploaded[0] -eq 1.0) 'Status reads back the uploaded GPU uniform'
    $invalid = Invoke-Lab '/v1/configure' @{time=99;camera=@{distance=0}} 400
    $after = (Invoke-Lab '/v1/status').result
    Assert-Lab (!$invalid.ok -and $after.time -eq 1.25) 'Invalid configure request leaves prior state intact'
    Invoke-Lab '/v1/render' @{width=99999} 422 | Out-Null
    $resized = (Invoke-Lab '/v1/render' @{width=537;height=311;time=2}).result
    Assert-Lab ($resized.width -eq 537 -and $resized.height -eq 311) 'Framebuffer resize works through API'
    $requestFile = Join-Path $labTestRoot 'request with spaces.json'
    [IO.File]::WriteAllText($requestFile, '{"width":320,"height":240,"time":3.5}', [Text.UTF8Encoding]::new($false))
    $cliFrame = (& "$Root/debug-client.ps1" -Session $labSessionPath -Command render -InputFile $requestFile) | ConvertFrom-Json
    & "$Root/debug-client.ps1" -Session $labSessionPath -Command frame -Output "$labTestRoot/client frame.png" | Out-Null
    Assert-Lab ($cliFrame.ok -and $cliFrame.result.time -eq 3.5 -and (Test-Path -LiteralPath "$labTestRoot/client frame.png")) 'CLI accepts request files and exports PNG without shell JSON escaping'

    $fixture = Join-Path $labTestRoot 'fixture'
    New-Item -ItemType Directory -Force $fixture | Out-Null
    $utf8 = [Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllText("$fixture/test.vsh", "#version 150`nin vec3 Position;`nin vec2 UV0;out vec2 uv;`nvoid main(){gl_Position=vec4(Position,1);uv=UV0;}`n", $utf8)
    $validFragment = "#version 150`nin vec2 uv;out vec4 fragColor;`nvoid main(){fragColor=vec4(uv,0.3,1);}`n"
    [IO.File]::WriteAllText("$fixture/test.fsh", $validFragment, $utf8)
    [IO.File]::WriteAllText("$fixture/test.json", '{"vertex":"test","fragment":"test","attributes":["Position","UV0"],"samplers":[],"uniforms":[]}', $utf8)
    [IO.File]::WriteAllText("$fixture/test.preview.json", '{"shader":"test.json","target":"screen","state":{"depthTest":false,"depthWrite":false,"cull":false}}', $utf8)
    $valid = (Invoke-Lab '/v1/load' @{path="$fixture/test.preview.json"}).result
    $goodFrame = (Invoke-Lab '/v1/render' @{time=0}).result
    [IO.File]::WriteAllText("$fixture/test.fsh", ($validFragment + 'BROKEN_SHADER'), $utf8)
    $failed = Invoke-Lab '/v1/reload' @{} 422
    $retained = (Invoke-Lab '/v1/status').result
    $retainedFrame = (Invoke-Lab '/v1/render' @{time=0}).result
    Assert-Lab ($failed.error.kind -eq 'load_error' -and $retained.generation -eq $valid.generation -and $retainedFrame.sha256 -eq $goodFrame.sha256) 'Compile error is structured and preserves last valid pixels'
    [IO.File]::WriteAllText("$fixture/test.fsh", $validFragment.Replace('0.3','0.7'), $utf8)
    $repaired = (Invoke-Lab '/v1/reload' @{}).result
    $repairedFrame = (Invoke-Lab '/v1/render' @{time=0}).result
    Assert-Lab ($repaired.generation -gt $valid.generation -and $repairedFrame.sha256 -ne $goodFrame.sha256) 'Repair reload replaces the program and rendered pixels'
    $imageRequest = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get, ($labSession.baseUrl+'/v1/frame.png'))
    $imageRequest.Headers.Add('X-ShaderLab-Token',$labSession.token)
    $imageResponse = $labClient.SendAsync($imageRequest).GetAwaiter().GetResult()
    try {
        $imageBytes = $imageResponse.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
        $digest = [Security.Cryptography.SHA256]::Create()
        try { $hash = [BitConverter]::ToString($digest.ComputeHash($imageBytes)).Replace('-','').ToLowerInvariant() } finally { $digest.Dispose() }
        Assert-Lab ($hash -eq $repairedFrame.sha256) 'PNG endpoint returns the actual captured framebuffer'
    } finally { $imageResponse.Dispose(); $imageRequest.Dispose() }
    # 真实双阶段体积：覆盖奇数尺寸、缩小纹理绑定和最后阶段的实际 uniform。
    $volumeVertex = @'
#version 150
in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
void main(){gl_Position=ProjMat*ModelViewMat*vec4(Position,1);}
'@
    $volumeFragment = @'
#version 150
uniform sampler2D AuraSampler;
uniform vec2 RenderSize;
uniform int ResolvePass;
out vec4 fragColor;
void main(){
    vec2 uv=gl_FragCoord.xy/RenderSize;
    fragColor=ResolvePass==1?texture(AuraSampler,uv):vec4(uv*0.4,0.2,0.5);
}
'@
    [IO.File]::WriteAllText("$fixture/volume.vsh",$volumeVertex,$utf8)
    [IO.File]::WriteAllText("$fixture/volume.fsh",$volumeFragment,$utf8)
    [IO.File]::WriteAllText("$fixture/volume.json",'{"vertex":"volume","fragment":"volume","attributes":["Position"],"blend":{"srcrgb":"one","dstrgb":"1-srcalpha","srcalpha":"one","dstalpha":"1-srcalpha"},"samplers":[{"name":"AuraSampler"}],"uniforms":[{"name":"ModelViewMat","type":"matrix4x4","count":16,"values":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]},{"name":"ProjMat","type":"matrix4x4","count":16,"values":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]},{"name":"RenderSize","type":"float","count":2,"values":[1,1]},{"name":"ResolvePass","type":"int","count":1,"values":[0]}]}',$utf8)
    $volumePreview='{"shader":"volume.json","target":"volume","volumeScale":0.5,"textures":{"AuraSampler":"@volume_color"},"scene":{"terrain":false,"entity":false},"camera":{"distance":1.5,"yaw":45,"pitch":0}}'
    [IO.File]::WriteAllText("$fixture/volume.preview.json",$volumePreview,$utf8)
    Invoke-Lab '/v1/load' @{path="$fixture/volume.preview.json"} | Out-Null
    $volumeFrame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    $renderSize=@($volumeFrame.uniforms | Where-Object name -eq 'RenderSize')[0].uploaded
    $resolve=@($volumeFrame.uniforms | Where-Object name -eq 'ResolvePass')[0].uploaded
    Assert-Lab ($volumeFrame.volumeScale -eq 0.5 -and $renderSize[0] -eq 537 -and $renderSize[1] -eq 311 -and $resolve[0] -eq 1) 'Reduced volume resolves at full odd-sized viewport without GPU errors'
    $volumeSame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($volumeSame.sha256 -eq $volumeFrame.sha256) 'Reduced volume target is cleared and deterministic'
    [IO.File]::WriteAllText("$fixture/volume.preview.json",$volumePreview.Replace('"volumeScale":0.5','"volumeScale":0.1'),$utf8)
    Invoke-Lab '/v1/reload' @{} 422 | Out-Null
    $volumeRetained=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($volumeRetained.sha256 -eq $volumeFrame.sha256) 'Invalid volume scale preserves previous program and render state'
    # screen 使用相同离屏契约，验证实际像素、奇数尺寸和 pass 切换。
    [IO.File]::WriteAllText("$fixture/volume.vsh","#version 150`nin vec3 Position;void main(){gl_Position=vec4(Position.xy,0,1);}`n",$utf8)
    $screenPreview=$volumePreview.Replace('"target":"volume"','"target":"screen"')
    [IO.File]::WriteAllText("$fixture/screen.preview.json",$screenPreview,$utf8)
    Invoke-Lab '/v1/load' @{path="$fixture/screen.preview.json"} | Out-Null
    $screenFrame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    $screenResolve=@($screenFrame.uniforms | Where-Object name -eq 'ResolvePass')[0].uploaded
    $screenSize=@($screenFrame.uniforms | Where-Object name -eq 'RenderSize')[0].uploaded
    Assert-Lab ($screenFrame.volumeScale -eq 0.5 -and $screenResolve[0] -eq 1 -and $screenSize[0] -eq 537 -and $screenSize[1] -eq 311) 'Reduced screen resolves at full odd-sized viewport'
    $screenSame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($screenSame.sha256 -eq $screenFrame.sha256) 'Reduced screen clears its intermediate target deterministically'
    $screenImage=[Drawing.Bitmap]::new($screenFrame.capture)
    try {
        $screenLeft=$screenImage.GetPixel(80,155); $screenRight=$screenImage.GetPixel(450,155)
        Assert-Lab ($screenRight.R -gt $screenLeft.R+50 -and $screenLeft.B -gt 40) 'Screen resolve samples the actual low-resolution color attachment'
    } finally { $screenImage.Dispose() }
    [IO.File]::WriteAllText("$fixture/screen.preview.json",$screenPreview.Replace('"volumeScale":0.5','"volumeScale":1'),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    $screenDirect=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0}).result
    $screenDirectPass=@($screenDirect.uniforms | Where-Object name -eq 'ResolvePass')[0].uploaded
    Assert-Lab ($screenDirect.volumeScale -eq 1 -and $screenDirectPass[0] -eq -1) 'Full-resolution screen declares the direct pass without sampling the intermediate target'
    Invoke-Lab '/v1/load' @{path='examples/surface.preview.json'} | Out-Null
    $normalAgain=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1.25}).result
    Assert-Lab ($normalAgain.sha256 -eq $first.sha256 -and $normalAgain.volumeScale -eq 1) 'Switching away from reduced volume restores ordinary rendering'
    $sequenceManifestPath=Join-Path $labTestRoot 'sequence manifest.json'
    $sequenceOutputPath=Join-Path $labTestRoot 'sequence output'
    $sequenceManifest=@{
        name='api-review'
        width=320
        height=240
        columns=2
        camera=@{yaw=35;pitch=25;distance=9;fov=60}
        uniforms=@{Pulse=0.25}
        frames=@(
            @{name='pulse-low';time=0.4},
            @{name='pulse-high';time=1.6;uniforms=@{Pulse=1.0}}
        )
    }
    [IO.File]::WriteAllText($sequenceManifestPath,($sequenceManifest|ConvertTo-Json -Depth 12),$utf8)
    $sequenceOutput=& "$Root/render-sequence.ps1" -Session $labSessionPath -Manifest $sequenceManifestPath -Output $sequenceOutputPath
    $sequenceReport=$sequenceOutput|ConvertFrom-Json
    $sequenceLowUniform=@($sequenceReport.frames[0].uniforms|Where-Object name -eq 'Pulse')[0]
    $sequenceHighUniform=@($sequenceReport.frames[1].uniforms|Where-Object name -eq 'Pulse')[0]
    $sequenceFirst=[Drawing.Bitmap]::new((Join-Path $sequenceOutputPath 'pulse-low.png'))
    $sequenceSecond=[Drawing.Bitmap]::new((Join-Path $sequenceOutputPath 'pulse-high.png'))
    $sequenceOverview=[Drawing.Image]::FromFile((Join-Path $sequenceOutputPath 'overview.png'))
    try {
        $differentPixels=0
        for($y=20;$y -lt 220;$y+=20){for($x=20;$x -lt 300;$x+=20){if($sequenceFirst.GetPixel($x,$y).ToArgb() -ne $sequenceSecond.GetPixel($x,$y).ToArgb()){$differentPixels++}}}
        Assert-Lab ($sequenceReport.frames.Count -eq 2 -and $sequenceReport.frames[0].timeSeconds -eq 0.4 -and $sequenceLowUniform.uploaded[0] -eq 0.25 -and $sequenceHighUniform.uploaded[0] -eq 1.0 -and $differentPixels -gt 0) 'Render sequence applies per-frame time and uniform overrides to real GPU captures'
        Assert-Lab ($sequenceOverview.Width -eq 640 -and $sequenceOverview.Height -eq 276 -and (Test-Path -LiteralPath (Join-Path $sequenceOutputPath 'report.json'))) 'Render sequence exports a labeled comparison sheet and machine-readable report'
    } finally {$sequenceFirst.Dispose();$sequenceSecond.Dispose();$sequenceOverview.Dispose()}
    # 有限几何先写浮点附件；检查共享默认值、实例前缀、重载与资源清空。
    $geometryVertex=@'
#version 150
in vec3 Position;
uniform int InstanceCount;
void main(){
    int slot=gl_VertexID/6;
    gl_Position=slot<InstanceCount?vec4(Position.xy*vec2(0.22,0.4)+vec2(float(slot)*0.7-0.35,0),0,1):vec4(2,2,2,1);
}
'@
    $geometryFragment=@'
#version 150
uniform float Gain;
#moj_import <brightness.glsl>
out vec4 fragColor;
void main(){fragColor=vec4(Gain*brightness,0,0,0);}
'@
    [IO.File]::WriteAllText("$fixture/brightness.glsl",'const float brightness=1.0;',$utf8)
    [IO.File]::WriteAllText("$fixture/geometry.vsh",$geometryVertex,$utf8)
    [IO.File]::WriteAllText("$fixture/geometry.fsh",$geometryFragment,$utf8)
    [IO.File]::WriteAllText("$fixture/geometry.json",'{"vertex":"geometry","fragment":"geometry","attributes":["Position"],"blend":{"srcrgb":"one","dstrgb":"one"},"samplers":[],"uniforms":[{"name":"InstanceCount","type":"int","count":1,"values":[2]},{"name":"Gain","type":"float","count":1,"values":[0.9]}]}',$utf8)
    [IO.File]::WriteAllText("$fixture/composite.vsh",'#version 150'+"`nin vec3 Position;void main(){gl_Position=vec4(Position.xy,0,1);}",$utf8)
    [IO.File]::WriteAllText("$fixture/composite.fsh",'#version 150'+"`nuniform sampler2D GeometrySampler;uniform vec2 ScreenSize;out vec4 fragColor;void main(){fragColor=vec4(texture(GeometrySampler,gl_FragCoord.xy/ScreenSize).rgb,1);}",$utf8)
    [IO.File]::WriteAllText("$fixture/composite.json",'{"vertex":"composite","fragment":"composite","attributes":["Position"],"samplers":[{"name":"GeometrySampler"}],"uniforms":[{"name":"ScreenSize","type":"float","count":2,"values":[1,1]},{"name":"InstanceCount","type":"int","count":1,"values":[1]},{"name":"Gain","type":"float","count":1,"values":[0.3]}]}',$utf8)
    $geometryPreview='{"shader":"composite.json","target":"screen","textures":{"GeometrySampler":"@geometry_color"},"geometry":{"shader":"geometry.json","copies":2,"quadsPerInstance":1},"state":{"depthTest":false,"depthWrite":false,"cull":false}}'
    [IO.File]::WriteAllText("$fixture/geometry.preview.json",$geometryPreview,$utf8)
    $geometryLoaded=(Invoke-Lab '/v1/load' @{path="$fixture/geometry.preview.json"}).result
    $geometryFrame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    $geometryImage=[Drawing.Bitmap]::new($geometryFrame.capture)
    try {
        Assert-Lab ($geometryLoaded.geometryLoaded -and $geometryImage.GetPixel(174,155).R -ge 75 -and $geometryImage.GetPixel(174,155).R -le 78 -and $geometryImage.GetPixel(362,155).R -eq 0) 'Geometry inherits main defaults and draws only the requested instance prefix'
    } finally { $geometryImage.Dispose() }
    Assert-Lab (@($geometryLoaded.watched|Where-Object { $_ -like '*brightness.glsl' }).Count -eq 1) 'Geometry include dependencies participate in reload watching'
    Invoke-Lab '/v1/configure' @{uniforms=@{InstanceCount=2;Gain=0.6}}|Out-Null
    $geometryBoth=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    $geometryImage=[Drawing.Bitmap]::new($geometryBoth.capture)
    try { Assert-Lab ($geometryImage.GetPixel(174,155).R -ge 152 -and $geometryImage.GetPixel(362,155).R -ge 152) 'Geometry receives shared overrides and draws the second instance' } finally { $geometryImage.Dispose() }
    $geometrySame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($geometrySame.sha256 -eq $geometryBoth.sha256) 'Geometry float target clears deterministically between frames'
    Invoke-Lab '/v1/configure' @{target='quad'} 400|Out-Null
    [IO.File]::WriteAllText("$fixture/geometry.fsh",$geometryFragment+'BROKEN_SHADER',$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    $geometryRetained=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($geometryRetained.geometryLoaded -and $geometryRetained.generation -eq $geometryLoaded.generation -and $geometryRetained.sha256 -eq $geometryBoth.sha256) 'Failed geometry compilation retains both programs and pixels'
    [IO.File]::WriteAllText("$fixture/geometry.fsh",$geometryFragment,$utf8)
    [IO.File]::WriteAllText("$fixture/brightness.glsl",'const float brightness=2.0;',$utf8)
    Invoke-Lab '/v1/reload' @{}|Out-Null
    $geometryReload=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($geometryReload.generation -gt $geometryLoaded.generation -and $geometryReload.sha256 -ne $geometryFrame.sha256) 'Geometry include repair reload changes real pixels'
    [IO.File]::WriteAllText("$fixture/geometry.preview.json",$geometryPreview.Replace('"copies":2','"copies":1.5'),$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    $geometryInvalid=(Invoke-Lab '/v1/render' @{width=537;height=311;time=0}).result
    Assert-Lab ($geometryInvalid.sha256 -eq $geometryReload.sha256) 'Invalid geometry allocation preserves the valid layer'
    $benchmark=(Invoke-Lab '/v1/benchmark' @{width=320;height=240;times=@(0.1,0.2);samples=3;warmup=1}).result
    Assert-Lab ($benchmark.measurements.Count -eq 2 -and $benchmark.measurements[0].customGpuMs.Count -eq 3 -and $benchmark.geometryLoaded -and $benchmark.frame -eq $geometryInvalid.frame) 'Benchmark returns repeated GPU samples without creating captures'
    $benchmarkFrame=& "$Root/debug-client.ps1" -Session $labSessionPath -Command frame -Output "$labTestRoot/benchmark cached.png"
    Assert-Lab ((Get-FileHash -LiteralPath $benchmarkFrame).Hash.ToLowerInvariant() -eq $geometryInvalid.sha256) 'Benchmark preserves the last captured PNG'
    Invoke-Lab '/v1/benchmark' @{times=@(100,-1)} 400|Out-Null
    Invoke-Lab '/v1/benchmark' @{times=@(0,1);samples=1.5} 400|Out-Null
    Invoke-Lab '/v1/benchmark' @{times=@(0..63);samples=16} 400|Out-Null
    $benchmarkAfter=(Invoke-Lab '/v1/status').result
    Assert-Lab ($benchmarkAfter.time -eq 0.2) 'Invalid benchmark is fully validated before changing time'
    $ordinary=(Invoke-Lab '/v1/load' @{path='examples/surface.preview.json'}).result
    Assert-Lab (!$ordinary.geometryLoaded) 'Loading an ordinary project releases the geometry layer'

    # 固定尺寸数据 pass：RGBA32F 保留大坐标、共享时间与参数，失败保留上一版。
    $dataFragment=@'
#version 150
uniform float Gain;
uniform float Clock;
uniform float Offset;
out vec4 fragColor;
void main(){fragColor=vec4(4096.125+Gain+Offset,Clock,gl_FragCoord.x,1);}
'@
    [IO.File]::WriteAllText("$fixture/data.fsh",$dataFragment,$utf8)
    $dataDescriptor='{"vertex":"composite","fragment":"data","attributes":["Position"],"samplers":[],"uniforms":[{"name":"Gain","type":"float","count":1,"values":[0.9]},{"name":"Clock","type":"float","count":1,"values":[0]},{"name":"Offset","type":"float","count":1,"values":[0]}]}'
    [IO.File]::WriteAllText("$fixture/data.json",$dataDescriptor,$utf8)
    [IO.File]::WriteAllText("$fixture/data-composite.fsh",'#version 150'+"`nuniform sampler2D DataSampler;uniform float Gain;uniform float Clock;out vec4 fragColor;void main(){vec4 d=texelFetch(DataSampler,ivec2(1,0),0);fragColor=vec4(d.x-4096.125,d.y*0.25,d.z/3,1);}",$utf8)
    [IO.File]::WriteAllText("$fixture/data-composite.json",'{"vertex":"composite","fragment":"data-composite","attributes":["Position"],"samplers":[{"name":"DataSampler"}],"uniforms":[{"name":"Gain","type":"float","count":1,"values":[0.3]},{"name":"Clock","type":"float","count":1,"values":[0]}]}',$utf8)
    $dataPreview='{"shader":"data-composite.json","target":"screen","textures":{"DataSampler":"@data_color"},"bindings":{"Clock":"seconds"},"dataPass":{"shader":"data.json","width":3,"height":2},"state":{"depthTest":false,"depthWrite":false,"cull":false}}'
    [IO.File]::WriteAllText("$fixture/data.preview.json",$dataPreview,$utf8)
    $dataLoaded=(Invoke-Lab '/v1/load' @{path="$fixture/data.preview.json"}).result
    $dataFrame=(Invoke-Lab '/v1/render' @{width=537;height=311;time=2}).result
    $dataImage=[Drawing.Bitmap]::new($dataFrame.capture)
    try {
        $pixel=$dataImage.GetPixel(250,155)
        Assert-Lab ($dataLoaded.dataPassLoaded -and $pixel.R -ge 75 -and $pixel.R -le 78 -and $pixel.G -ge 127 -and $pixel.G -le 128 -and $pixel.B -ge 127 -and $pixel.B -le 128) 'Data pass uses fixed texel coordinates, full float precision, shared defaults and time'
    } finally { $dataImage.Dispose() }
    Invoke-Lab '/v1/configure' @{uniforms=@{Offset=0.1}}|Out-Null
    $dataOnly=(Invoke-Lab '/v1/render' @{width=320;height=240;time=2}).result
    $dataImage=[Drawing.Bitmap]::new($dataOnly.capture)
    try { Assert-Lab ($dataImage.GetPixel(150,120).R -ge 101 -and $dataImage.GetPixel(150,120).R -le 103) 'Inputs declared only in the data shader remain configurable without inactive main JSON slots' } finally { $dataImage.Dispose() }
    Invoke-Lab '/v1/configure' @{uniforms=@{Offset=0}}|Out-Null
    Invoke-Lab '/v1/configure' @{uniforms=@{Gain=0.6}}|Out-Null
    $dataOverride=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
    $dataImage=[Drawing.Bitmap]::new($dataOverride.capture)
    try { Assert-Lab ($dataImage.GetPixel(150,120).R -ge 152 -and $dataImage.GetPixel(150,120).G -ge 63 -and $dataImage.GetPixel(150,120).G -le 64) 'Data pass follows shared overrides and time across output resize' } finally { $dataImage.Dispose() }
    $dataSame=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
    Assert-Lab ($dataSame.sha256 -eq $dataOverride.sha256) 'Data target is cleared and deterministic'
    Invoke-Lab '/v1/configure' @{target='quad'} 400|Out-Null
    foreach($invalidData in @($dataPreview.Replace('"width":3','"width":0'),$dataPreview.Replace('"width":3','"width":1.5'),$dataPreview.Replace('"height":2','"height":257'),$dataPreview.Replace('"@data_color"','"@scene_color"'))) {
        [IO.File]::WriteAllText("$fixture/data.preview.json",$invalidData,$utf8)
        Invoke-Lab '/v1/reload' @{} 422|Out-Null
        $retainedData=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
        Assert-Lab ($retainedData.generation -eq $dataLoaded.generation -and $retainedData.sha256 -eq $dataOverride.sha256) 'Invalid data dimensions or missing data input preserve both programs'
    }
    [IO.File]::WriteAllText("$fixture/data.preview.json",$dataPreview,$utf8)
    [IO.File]::WriteAllText("$fixture/data.json",$dataDescriptor.Replace('"samplers":[]','"samplers":[{"name":"DataSampler"}]'),$utf8)
    [IO.File]::WriteAllText("$fixture/data.fsh",$dataFragment.Replace('uniform float Gain;','uniform sampler2D DataSampler;uniform float Gain;').Replace('4096.125+Gain+Offset','4096.125+Gain+Offset+texelFetch(DataSampler,ivec2(0),0).x'),$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    $feedbackRetained=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
    Assert-Lab ($feedbackRetained.sha256 -eq $dataOverride.sha256) 'Data framebuffer feedback is rejected before drawing and preserves the valid pass'
    [IO.File]::WriteAllText("$fixture/data.json",$dataDescriptor,$utf8)
    [IO.File]::WriteAllText("$fixture/data.fsh",$dataFragment+'BROKEN_SHADER',$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    $retainedData=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
    Assert-Lab ($retainedData.sha256 -eq $dataOverride.sha256) 'Failed data compilation retains the working float attachment'
    [IO.File]::WriteAllText("$fixture/data.fsh",$dataFragment.Replace('Clock,','Clock*0.5,'),$utf8)
    Invoke-Lab '/v1/reload' @{}|Out-Null
    $repairedData=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1}).result
    Assert-Lab ($repairedData.generation -gt $dataLoaded.generation -and $repairedData.sha256 -ne $dataOverride.sha256) 'Data repair reload replaces the program and real pixels'
    $ordinary=(Invoke-Lab '/v1/load' @{path='examples/surface.preview.json'}).result
    $ordinaryFrame=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1.25}).result
    Assert-Lab (!$ordinary.dataPassLoaded -and $ordinaryFrame.sha256 -eq $first.sha256) 'Switching to an ordinary shader releases data resources and restores rendering'

    # 通用 OBJ：组选择、负索引、四边形三角化、连续副本 ID 与透明导出。
    $objVertex = "#version 150`nin vec3 Position;in vec2 UV0;out vec2 uv;void main(){gl_Position=vec4(Position.xy+vec2(float(gl_VertexID/6)*0.8-0.4,0),0,1);uv=UV0;}`n"
    $objFragment = "#version 150`nin vec2 uv;out vec4 fragColor;void main(){fragColor=vec4(uv,0,1);}`n"
    $objSource = "v -0.2 -0.2 0`nv 0.2 -0.2 0`nv 0.2 0.2 0`nv -0.2 0.2 0`nvt 0 0`nvt 1 0`nvt 1 1`nvt 0 1`ng ignored`nf 1 2 3`ng emblem`nf -4/1 -3/2 -2/3 -1/4`n"
    $objPreview = '{"shader":"obj.json","target":"quad","mesh":{"model":"model.obj","group":"emblem","copies":2},"state":{"depthTest":false,"depthWrite":false,"cull":false},"scene":{"terrain":false,"entity":false,"background":false}}'
    [IO.File]::WriteAllText("$fixture/obj.vsh",$objVertex,$utf8)
    [IO.File]::WriteAllText("$fixture/obj.fsh",$objFragment,$utf8)
    [IO.File]::WriteAllText("$fixture/obj.json",'{"vertex":"obj","fragment":"obj","attributes":["Position","UV0"],"samplers":[],"uniforms":[]}',$utf8)
    [IO.File]::WriteAllText("$fixture/model.obj",$objSource,$utf8)
    [IO.File]::WriteAllText("$fixture/obj.preview.json",$objPreview,$utf8)
    $objLoaded=(Invoke-Lab '/v1/load' @{path="$fixture/obj.preview.json"}).result
    $objFrame=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0}).result
    $objImage=[Drawing.Bitmap]::new($objFrame.capture)
    try {
        Assert-Lab ($objImage.GetPixel(96,120).A -eq 255 -and $objImage.GetPixel(224,120).A -eq 255 -and $objImage.GetPixel(160,120).A -eq 0) 'OBJ group, negative indices, quad triangulation and batch IDs draw two separated models'
        Assert-Lab ($objImage.GetPixel(96,105).G -lt $objImage.GetPixel(96,135).G -and $objImage.GetPixel(96,120).R -gt 110) 'OBJ UVs retain Minecraft vertical origin and interpolate across triangles'
        Assert-Lab ($objImage.GetPixel(0,0).A -eq 0 -and !$objFrame.scene.background) 'Background switch exports actual transparent PNG pixels'
    } finally { $objImage.Dispose() }
    foreach ($badObj in @($objSource.Replace('-4/1','-99/1'),$objSource.Replace('v -0.2','v NaN'),$objSource.Replace('g emblem','g missing'))) {
        [IO.File]::WriteAllText("$fixture/model.obj",$badObj,$utf8)
        Invoke-Lab '/v1/reload' @{} 422 | Out-Null
        $retainedObj=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0}).result
        Assert-Lab ($retainedObj.generation -eq $objLoaded.generation -and $retainedObj.sha256 -eq $objFrame.sha256) 'Invalid OBJ preserves previous mesh, render state and pixels'
    }
    [IO.File]::WriteAllText("$fixture/model.obj",$objSource.Replace('v 0.2','v 0.3'),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    $objRepair=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0}).result
    Assert-Lab ($objRepair.generation -gt $objLoaded.generation -and $objRepair.sha256 -ne $objFrame.sha256) 'OBJ repair reload replaces the mesh and real pixels'
    Invoke-Lab '/v1/configure' @{scene=@{background=$true}} | Out-Null
    $opaqueObj=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0}).result
    Assert-Lab ($opaqueObj.scene.background -and $opaqueObj.sha256 -ne $objRepair.sha256) 'API restores the ordinary background after transparent export'
    # 原生分层编排：GPU 像素、局部时间、隔离、无状态拖动、事务重载。
    $layerDir = Join-Path $fixture 'layered-impact'
    Copy-Item -LiteralPath "$Root/examples/layered-impact" -Destination $layerDir -Recurse
    $layerPath = Join-Path $layerDir 'main.preview.json'
    $layerOriginal = [IO.File]::ReadAllText($layerPath)
    $layers = (Invoke-Lab '/v1/load' @{path=$layerPath}).result
    Assert-Lab ($layers.sequence.layers.Count -eq 4) 'Sequence loads independent reusable component clips'
    Invoke-Lab '/v1/configure' @{scene=@{background=$false};clearOverrides=$true} | Out-Null
    $composite = (Invoke-Lab '/v1/render' @{width=320;height=240;time=0.75}).result
    $repeatComposite = (Invoke-Lab '/v1/render' @{width=320;height=240;time=0.75}).result
    Assert-Lab ($composite.sha256 -eq $repeatComposite.sha256) 'Composite is deterministic at fixed timeline time'
    foreach($id in @('flash','shock','sparks')) {
        Invoke-Lab '/v1/configure' @{clearOverrides=$true;soloLayers=@($id)} | Out-Null
        $isolated = (Invoke-Lab '/v1/render' @{width=320;height=240;time=0.75}).result
        Assert-Lab ($isolated.sha256 -ne $composite.sha256 -and @($isolated.sequence.layers | Where-Object active).Count -eq 1) "Solo isolates actual pixels: $id"
    }
    Invoke-Lab '/v1/configure' @{soloLayers=@('missing');time=20} 400 | Out-Null
    $retainedSelection=(Invoke-Lab '/v1/status').result
    Assert-Lab ($retainedSelection.time -eq 0.75 -and ($retainedSelection.sequence.layers | Where-Object id -eq 'sparks').solo) 'Invalid layer selection leaves time and selection unchanged'
    Invoke-Lab '/v1/configure' @{clearOverrides=$true;mutedLayers=@('flash','charge','shock','sparks')} | Out-Null
    $empty=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.75}).result
    Invoke-Lab '/v1/configure' @{clearOverrides=$true} | Out-Null
    $ended=(Invoke-Lab '/v1/render' @{width=320;height=240;time=1.8}).result
    Assert-Lab ($ended.sha256 -eq $empty.sha256 -and $ended.sha256 -ne $composite.sha256) 'Ended clips leave no residual pixels; mute suppresses every layer'
    $scrubbed=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.75}).result
    Assert-Lab ($scrubbed.sha256 -eq $composite.sha256) 'Backward scrubbing restores identical component motion and curves'
    $layerObject=$layerOriginal | ConvertFrom-Json
    $layerObject.sequence.loop=$true
    [IO.File]::WriteAllText($layerPath,($layerObject | ConvertTo-Json -Depth 20),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    Invoke-Lab '/v1/configure' @{scene=@{background=$false}} | Out-Null
    $looped=(Invoke-Lab '/v1/render' @{width=320;height=240;time=2.55}).result
    Assert-Lab ($looped.sha256 -eq $composite.sha256) 'Loop maps global time to the same local clip ages'
    $componentPath=Join-Path $layerDir 'ring.fsh'
    $componentOriginal=[IO.File]::ReadAllText($componentPath)
    [IO.File]::WriteAllText($componentPath,$componentOriginal+' BROKEN_SHADER',$utf8)
    Invoke-Lab '/v1/reload' @{} 422 | Out-Null
    $failedLayers=(Invoke-Lab '/v1/render' @{width=320;height=240;time=2.55}).result
    Assert-Lab ($failedLayers.sha256 -eq $looped.sha256 -and $failedLayers.generation -eq $looped.generation) 'Failed child compile retains the entire previous composition'
    [IO.File]::WriteAllText($componentPath,$componentOriginal.Replace('mask*Gain','mask*Gain*0.25'),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    Invoke-Lab '/v1/configure' @{scene=@{background=$false}} | Out-Null
    $fixedLayers=(Invoke-Lab '/v1/render' @{width=320;height=240;time=2.55}).result
    Assert-Lab ($fixedLayers.sha256 -ne $looped.sha256) 'Repaired component replaces its pixels without modifying other materials'
    foreach($invalid in @('nested','badcurve','unknown','overflow')) {
        $bad=$layerOriginal | ConvertFrom-Json
        if($invalid -eq 'nested'){$bad.sequence.layers[0].preview='main.preview.json'}
        if($invalid -eq 'badcurve'){$bad.sequence.layers[0].curves.Radius.keys[1].time=0}
        if($invalid -eq 'unknown'){$bad.sequence | Add-Member NoteProperty surprise 1}
        if($invalid -eq 'overflow'){$bad.sequence.layers[0].duration=2}
        [IO.File]::WriteAllText($layerPath,($bad | ConvertTo-Json -Depth 20),$utf8)
        Invoke-Lab '/v1/reload' @{} 422 | Out-Null
        $invalidRetained=(Invoke-Lab '/v1/render' @{width=320;height=240;time=2.55}).result
        Assert-Lab ($invalidRetained.sha256 -eq $fixedLayers.sha256) "Invalid sequence retains all previous resources: $invalid"
    }
    # 核实列表顺序确实影响 alpha 叠加，而非把各层分别截图后冒充合成。
    [IO.File]::WriteAllText("$layerDir/flat.fsh", "#version 150`nuniform vec3 Tint;out vec4 fragColor;void main(){fragColor=vec4(Tint,0.5);}", $utf8)
    $flatDescriptor=[IO.File]::ReadAllText("$layerDir/core.json") | ConvertFrom-Json
    $flatDescriptor.fragment='flat';$flatDescriptor.blend.srcrgb='srcalpha';$flatDescriptor.blend.dstrgb='1-srcalpha'
    [IO.File]::WriteAllText("$layerDir/flat.json",($flatDescriptor|ConvertTo-Json -Depth 12),$utf8)
    [IO.File]::WriteAllText("$layerDir/flat.preview.json",'{"shader":"flat.json","target":"screen","state":{"depthTest":false,"depthWrite":false,"cull":false}}',$utf8)
    $flat=$layerOriginal | ConvertFrom-Json
    $flat.sequence.loop=$false
    $flat.sequence.layers=@(@{id='red';preview='flat.preview.json';start=0;duration=1;uniforms=@{Tint=@(1,0,0)}},@{id='blue';preview='flat.preview.json';start=0;duration=1;uniforms=@{Tint=@(0,0,1)}})
    [IO.File]::WriteAllText($layerPath,($flat|ConvertTo-Json -Depth 16),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    Invoke-Lab '/v1/configure' @{scene=@{background=$false}} | Out-Null
    $ordered=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    $flatImage=[Drawing.Bitmap]::new($ordered.capture)
    try { $pixel=$flatImage.GetPixel(160,120);Assert-Lab ($pixel.B -gt $pixel.R+50 -and $pixel.R -gt 50) 'Alpha layers share the same output in authored order' } finally {$flatImage.Dispose()}
    [Array]::Reverse($flat.sequence.layers)
    [IO.File]::WriteAllText($layerPath,($flat|ConvertTo-Json -Depth 16),$utf8)
    Invoke-Lab '/v1/reload' @{} | Out-Null
    Invoke-Lab '/v1/configure' @{scene=@{background=$false}} | Out-Null
    $reversed=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    Assert-Lab ($reversed.sha256 -ne $ordered.sha256) 'Reordering alpha layers changes real composite pixels'
    # 最终合成读取独立 HDR 累积附件；验证 >1 的真实数值、回滚、resize 与资源切换。
    [IO.File]::WriteAllText("$layerDir/hdr.fsh", "#version 150`nout vec4 fragColor;void main(){fragColor=vec4(2.0,0.25,0.0,1.0);}", $utf8)
    $hdrDescriptor=[IO.File]::ReadAllText("$layerDir/flat.json") | ConvertFrom-Json
    $hdrDescriptor.fragment='hdr';$hdrDescriptor.blend.srcrgb='one';$hdrDescriptor.blend.dstrgb='one'
    [IO.File]::WriteAllText("$layerDir/hdr.json",($hdrDescriptor|ConvertTo-Json -Depth 12),$utf8)
    [IO.File]::WriteAllText("$layerDir/hdr.preview.json",'{"shader":"hdr.json","target":"screen","state":{"depthTest":false,"depthWrite":false,"cull":false}}',$utf8)
    $finishSource="#version 150`nuniform sampler2D Scene;out vec4 fragColor;void main(){vec3 c=texelFetch(Scene,ivec2(gl_FragCoord.xy),0).rgb;fragColor=vec4((c.r-1.0)/4.0,c.g*0.5,0,1);}`n"
    [IO.File]::WriteAllText("$layerDir/finish.fsh",$finishSource,$utf8)
    $finishDescriptor=[IO.File]::ReadAllText("$layerDir/core.json")|ConvertFrom-Json
    $finishDescriptor.fragment='finish';$finishDescriptor.samplers=@(@{name='Scene'});$finishDescriptor.blend.srcrgb='one';$finishDescriptor.blend.dstrgb='zero'
    [IO.File]::WriteAllText("$layerDir/finish.json",($finishDescriptor|ConvertTo-Json -Depth 16),$utf8)
    $finishPreview='{"shader":"finish.json","target":"screen","state":{"depthTest":false,"depthWrite":false,"cull":false},"textures":{"Scene":"@scene_color"}}'
    [IO.File]::WriteAllText("$layerDir/finish.preview.json",$finishPreview,$utf8)
    $hdr=$layerOriginal|ConvertFrom-Json
    $hdr.sequence.loop=$false
    $hdr.sequence|Add-Member NoteProperty postprocess 'finish.preview.json'
    $hdr.sequence.layers=@(@{id='one';preview='hdr.preview.json';start=0;duration=1},@{id='two';preview='hdr.preview.json';start=0;duration=1})
    [IO.File]::WriteAllText($layerPath,($hdr|ConvertTo-Json -Depth 16),$utf8)
    $hdrLoaded=(Invoke-Lab '/v1/reload' @{}).result
    Invoke-Lab '/v1/configure' @{scene=@{background=$false};clearOverrides=$true}|Out-Null
    $hdrFrame=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    $hdrImage=[Drawing.Bitmap]::new($hdrFrame.capture)
    try {$pixel=$hdrImage.GetPixel(160,120);Assert-Lab ($pixel.R -ge 185 -and $pixel.R -le 195 -and $pixel.G -ge 60 -and $pixel.G -le 68 -and $hdrFrame.sequence.postprocess) 'Final pass sees unclamped HDR sum 4.0 and independent color channels'} finally {$hdrImage.Dispose()}
    [IO.File]::WriteAllText("$layerDir/finish.fsh",$finishSource+' BROKEN',$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    $hdrRetained=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    Assert-Lab ($hdrRetained.sha256 -eq $hdrFrame.sha256 -and $hdrRetained.generation -eq $hdrLoaded.generation) 'Invalid final shader retains previous layers, HDR target and final pixels'
    [IO.File]::WriteAllText("$layerDir/finish.fsh",$finishSource,$utf8)
    [IO.File]::WriteAllText("$layerDir/finish.preview.json",$finishPreview.Replace('"depthWrite":false','"depthWrite":true'),$utf8)
    Invoke-Lab '/v1/reload' @{} 422|Out-Null
    Assert-Lab ((Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result.sha256 -eq $hdrFrame.sha256) 'Invalid final depth state preserves previous composition transactionally'
    [IO.File]::WriteAllText("$layerDir/finish.preview.json",$finishPreview,$utf8)
    Invoke-Lab '/v1/reload' @{}|Out-Null
    Invoke-Lab '/v1/configure' @{scene=@{background=$false}}|Out-Null
    Invoke-Lab '/v1/render' @{width=480;height=270;time=0.5}|Out-Null
    $hdrResized=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    Assert-Lab ($hdrResized.sha256 -eq $hdrFrame.sha256) 'HDR composition resize reallocates independent targets and restores identical pixels'
    Invoke-Lab '/v1/load' @{path='examples/surface.preview.json'}|Out-Null
    $plainAfterHdr=(Invoke-Lab '/v1/render' @{width=320;height=240;time=0.5}).result
    Assert-Lab ($null -eq $plainAfterHdr.sequence -and $plainAfterHdr.sha256 -ne $hdrFrame.sha256) 'Leaving HDR composition releases children and returns to ordinary preview'

    Invoke-Lab '/v1/load' @{path='examples/layered-impact/main.preview.json'} | Out-Null
    $reviewDir=Join-Path $labTestRoot 'layered-review'
    & "$Root/render-sequence.ps1" -Session $labSessionPath -Manifest "$Root/examples/layered-impact/review.json" -Output $reviewDir | Out-Null
    $layerReview=[IO.File]::ReadAllText("$reviewDir/report.json") | ConvertFrom-Json
    Assert-Lab ($layerReview.frames.Count -eq 9 -and (Test-Path "$reviewDir/overview.png")) 'Review exporter captures timeline and isolated layers in one contact sheet'
    Invoke-Lab '/v1/shutdown' @{} | Out-Null
    Assert-Lab ($labHelper.WaitForExit(10000)) 'Shutdown exits the hidden helper'
    $stopped = [IO.File]::ReadAllText($labSessionPath) | ConvertFrom-Json
    Assert-Lab ($stopped.state -eq 'stopped') 'Session descriptor records stopped state'
    $report = @{result='PASS';checks=@($labChecks.ToArray());artifacts=$labTestRoot}
    [IO.File]::WriteAllText("$labTestRoot/report.json", ($report | ConvertTo-Json -Depth 8), $utf8)
    $report | ConvertTo-Json -Depth 8
} finally {
    if ($labHelper -and !$labHelper.HasExited) {
        if ($labSession) { try { Invoke-Lab '/v1/shutdown' @{} | Out-Null } catch {} }
        if (!$labHelper.WaitForExit(5000)) {
            if ($labSession) { Stop-Process -Id $labSession.pid -ErrorAction SilentlyContinue }
            $labHelper.Kill()
        }
    }
    $labClient.Dispose()
}
