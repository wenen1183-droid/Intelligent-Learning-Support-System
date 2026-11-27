# =====================================================================
# _m5s2_a_config.ps1 —— M5 第二步模块A：豆包 Seedream 5.0 Pro 配置进系统
# 密钥仅写入数据库 llm_model（后端管理接口），不写入任何代码文件
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'

function New-WebSession() { New-Object Microsoft.PowerShell.Commands.WebRequestSession }

function Read-BodyUtf8($response) {
    if ($null -eq $response) { return '' }
    if ($response.RawContentStream) {
        $response.RawContentStream.Position = 0
        $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
        return $sr.ReadToEnd()
    }
    return [string]$response.Content
}

function Login-Account($account, $password) {
    $sess = New-WebSession
    $body = [Text.Encoding]::UTF8.GetBytes(('{"account":"' + $account + '","password":"' + $password + '"}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
        -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
    try { $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET `
        -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing } catch {}
    $csrf = ''
    foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) {
        if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break }
    }
    return @{ sess = $sess; token = $token; csrf = $csrf }
}

function Invoke-Api($ctx, $method, $path, $obj) {
    $headers = @{ Authorization = ('Bearer ' + $ctx.token) }
    if ($ctx.csrf) { $headers['X-CSRF-Token'] = $ctx.csrf }
    $body = $null
    if ($null -ne $obj) { $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 8)) }
    try {
        $resp = Invoke-WebRequest -Uri ($base + $path) -Method $method -Body $body `
            -ContentType 'application/json; charset=utf-8' -Headers $headers -WebSession $ctx.sess -UseBasicParsing
        $text = Read-BodyUtf8 $resp
        return @{ http = [int]$resp.StatusCode; json = ($text | ConvertFrom-Json) }
    } catch {
        $code = 0; $txt = ''
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            $stream = $_.Exception.Response.GetResponseStream()
            $sr = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
            $txt = $sr.ReadToEnd()
        } else { throw }
        $j = $null
        try { $j = ($txt | ConvertFrom-Json) } catch {}
        return @{ http = $code; json = $j }
    }
}

$admin = Login-Account 'admin' 'Admin@2026'
$teacher = Login-Account 'tg_teacher1' 'TgTest2026'

# 1) 若已存在同名配置则先删除（幂等重跑）
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
foreach ($m in @($r.json.data)) {
    if ($m.name -eq '豆包·Seedream 5.0 Pro') {
        $null = Invoke-Api $admin 'DELETE' ('/api/v1/admin/llm-models/' + $m.id) $null
        Write-Host ('已删除旧配置 id=' + $m.id)
    }
}

# 2) 配置豆包图像模型（密钥经管理接口写入数据库，前端永远只见脱敏值）
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{
    name = '豆包·Seedream 5.0 Pro'
    provider = 'openai-compatible'
    baseUrl = 'https://ark.cn-beijing.volces.com/api/v3'
    apiKey = 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ'
    modelId = 'doubao-seedream-5-0-pro-260628'
    scene = 'IMAGE'
    remark = '火山方舟 Ark 图像生成（V2.11 M5 第二步接入，OpenAI images 兼容协议）'
}
if ($r.http -ne 200) { Write-Host ('创建失败 HTTP ' + $r.http); Write-Host ($r.json | ConvertTo-Json -Depth 5); exit 1 }
$imgModelId = $r.json.data.id
Write-Host ('A1 配置创建成功 id=' + $imgModelId)

# 3) 管理列表密钥脱敏检查
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
$opt = $null
foreach ($m in @($r.json.data)) { if ($m.id -eq $imgModelId) { $opt = $m } }
$noPlain = ($opt.PSObject.Properties.Name -notcontains 'apiKey') -and ($opt.apiKeyMasked -match '\*')
Write-Host ('A2 管理列表无明文密钥（脱敏=' + $opt.apiKeyMasked + '）：' + $noPlain)

# 4) 教师端知识图解 status 应变为图像模型已配置
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
$imgOpts = @($r.json.data.imageModelOptions | Where-Object { $_.id -eq $imgModelId })
Write-Host ('A3 教师侧 imageModelConfigured=' + $r.json.data.imageModelConfigured)
Write-Host ('A4 教师侧可见模型选项（仅名称与ID）：name=' + $imgOpts[0].name + ' hasKeyField=' + ($imgOpts[0].PSObject.Properties.Name -contains 'apiKey'))

if ($noPlain -and $r.json.data.imageModelConfigured -eq $true -and $imgOpts.Count -eq 1) {
    Write-Host '===== 模块A 完成 PASS ====='
} else {
    Write-Host '===== 模块A FAIL ====='
    exit 1
}
