# Run from this repository only. No shell evaluation of the .env file, no global environment changes.
[CmdletBinding()]
param([switch]$CheckModel, [switch]$ReviewDemo)
$ErrorActionPreference = 'Stop'
if ($CheckModel -eq $ReviewDemo) { throw 'Select exactly one of -CheckModel or -ReviewDemo' }
$root = Split-Path -Parent $PSScriptRoot
$settings = @{}
foreach ($item in [IO.File]::ReadLines((Join-Path $root '.env'))) {
    if ($item -match '^\s*(#|$)') { continue }
    if ($item -notmatch '^(TCD_API_BASE|MSWEA_MODEL_NAME|TCD_PYTHON|CLOUDROUTER_API_KEY)=(.*)$') {
        throw 'Unexpected entry in .env'
    }
    if ($settings.ContainsKey($Matches[1])) { throw 'Duplicate configuration entry' }
    $settings[$Matches[1]] = $Matches[2].Trim()
}
$endpoint = 'https://console.cloudrouter.com.cn/v1'
if ($settings.TCD_API_BASE -cne $endpoint -or $settings.MSWEA_MODEL_NAME -cnotmatch '^openai/[a-zA-Z0-9._-]+$' -or
    $settings.CLOUDROUTER_API_KEY -cnotmatch '^sk-[A-Za-z0-9_-]{12,}$') { throw 'Invalid CloudRouter configuration' }
if ($CheckModel) {
    $http = [Net.Http.HttpClientHandler]::new()
    $http.AllowAutoRedirect = $false
    $client = [Net.Http.HttpClient]::new($http)
    try {
        $client.Timeout = [TimeSpan]::FromSeconds(15)
        $client.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $settings.CLOUDROUTER_API_KEY)
        $response = $client.GetAsync("$endpoint/models").GetAwaiter().GetResult()
        if (!$response.IsSuccessStatusCode) { throw "Model catalog HTTP $([int]$response.StatusCode)" }
        $models = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
        $present = $models.data.id -ccontains $settings.MSWEA_MODEL_NAME.Substring(7)
        Write-Output "Authenticated. Requested model listed: $present"
    } finally { $client.Dispose() }
    return
}

# Recreate the comparison locally, then expose only the synthetic path and the three labels to the review process.
$python = [IO.Path]::GetFullPath($settings.TCD_PYTHON, $root)
if (!(Test-Path -LiteralPath $python -PathType Leaf)) { throw 'Configure TCD_PYTHON in .env first' }
$info = [Diagnostics.ProcessStartInfo]::new()
$info.FileName = 'java'
$info.WorkingDirectory = $root
$info.UseShellExecute = $false
$cp = 'target/classes' + [IO.Path]::PathSeparator + 'target/lib/*'
foreach ($arg in @('-Dfile.encoding=UTF-8','-cp',$cp,'benchmarks/cve-2021-29425/CommonsIoReview.java','--review')) {
    $info.ArgumentList.Add($arg)
}
$info.Environment['TCD_PYTHON'] = $python
$info.Environment['OPENAI_API_KEY'] = $settings.CLOUDROUTER_API_KEY
$info.Environment['MSWEA_MODEL_NAME'] = $settings.MSWEA_MODEL_NAME
$info.Environment['TCD_API_BASE'] = $endpoint
$proc = [Diagnostics.Process]::Start($info)
try {
    $proc.WaitForExit()
    if ($proc.ExitCode -ne 0) { throw 'Review failed. Static evidence is independent of the model.' }
} finally { $proc.Dispose() }
