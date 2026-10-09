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
