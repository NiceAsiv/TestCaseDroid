# Run from this repository only. No shell evaluation of the .env file, no global environment changes.
[CmdletBinding()]
param([switch]$CheckModel, [switch]$ReviewDemo, [switch]$ReviewSolr, [switch]$ReviewTimestamp,
      [ValidateSet('dev','holdout')][string]$Evaluate, [switch]$Conflicts)
$ErrorActionPreference = 'Stop'
if (([int]$CheckModel.IsPresent + [int]$ReviewDemo.IsPresent + [int]$ReviewSolr.IsPresent + [int]$ReviewTimestamp.IsPresent + [int]$PSBoundParameters.ContainsKey('Evaluate')) -ne 1) {
    throw 'Select exactly one of -CheckModel, -ReviewDemo, -ReviewSolr, -ReviewTimestamp or -Evaluate'
}
$root = Split-Path -Parent $PSScriptRoot
if ($Conflicts -and !$Evaluate) { throw 'Use -Conflicts with -Evaluate dev or holdout' }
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

# The key belongs to this child only. Never put credentials in command arguments or reports.
$python = [IO.Path]::GetFullPath($settings.TCD_PYTHON, $root)
if (!(Test-Path -LiteralPath $python -PathType Leaf)) { throw 'Configure TCD_PYTHON in .env first' }
$info = [Diagnostics.ProcessStartInfo]::new()
$info.FileName = 'java'
$info.WorkingDirectory = $root
$info.UseShellExecute = $false
$cp = 'target/classes' + [IO.Path]::PathSeparator + 'target/lib/*'
if ($Evaluate) {
    $runId = $Evaluate + '-' + [Guid]::NewGuid().ToString('N')
    $bench = 'target/test-classes' + [IO.Path]::PathSeparator + $cp
    $javaArgs = @('-Dfile.encoding=UTF-8','-cp',$bench,
        'TestCaseDroid.analysis.evidence.AgentEvidenceBench')
    if ($Conflicts) { $javaArgs += '--conflicts' }
    $javaArgs += @($Evaluate,$runId)
    Write-Output "Live DeepSeek evaluation: target/agent-eval-$runId"
} elseif ($ReviewSolr -or $ReviewTimestamp) {
    $project = 'target/solr-core-8.11.0.jar'
    $fixture = 'benchmarks/solr-history'
    if ($settings.MSWEA_MODEL_NAME -cne 'openai/deepseek-v4.1-flash') { throw 'Expected DeepSeek v4.1 Flash' }
    if ((Get-FileHash -LiteralPath (Join-Path $root $project)).Hash -ne '1D4E5D702A6FF1814295A22C59E1FB17D334E5598315F8D593D9073460E2C028') {
        throw 'Expected the public Solr 8.11.0 comparison artifact'
    }
    $out = 'target/solr-deepseek-' + [Guid]::NewGuid().ToString('N')
    $info.RedirectStandardOutput = $true
    $info.StandardOutputEncoding = [Text.Encoding]::UTF8
    $javaArgs = @('-Dfile.encoding=UTF-8', '-cp',$cp,'TestCaseDroid.TestCaseDroidApplication',
        '--path',$project,'--agentIfNeeded')
    if ($ReviewSolr) {
        $javaArgs += @('--sbom',"$fixture/8.11.0/dependencies.cdx.json",
            '--cve','CVE-2021-44228','--advisoryFile',"$fixture/reviewed-subset.json",
            '--advisoryReport',"$out.json")
        $subject = 'CVE-2021-44228'
    } else {
        $javaArgs += @('--reachability','cg','--runtimeDependent','--maxDepth','3','--maxPaths','5',
            '--sourceMethodSig','<org.apache.solr.logging.LogWatcher: org.apache.solr.common.SolrDocumentList getHistory(long,java.util.concurrent.atomic.AtomicBoolean)>',
            '--targetMethodSig','<org.apache.solr.logging.log4j2.Log4j2Watcher: long getTimestamp(org.apache.logging.log4j.core.LogEvent)>',
            '--reachOutput',"$out.json")
        $subject = 'ordinary timestamp dispatch (not a CVE method)'
    }
    Write-Output "Live CloudRouter request: deepseek-v4.1-flash / Solr 8.11.0 / $subject"
} else {
    $javaArgs = @('-Dfile.encoding=UTF-8','-cp',$cp,'benchmarks/cve-2021-29425/CommonsIoReview.java','--review')
}
foreach ($arg in $javaArgs) {
    $info.ArgumentList.Add($arg)
}
$info.Environment['TCD_PYTHON'] = $python
$info.Environment['OPENAI_API_KEY'] = $settings.CLOUDROUTER_API_KEY
$info.Environment['MSWEA_MODEL_NAME'] = $settings.MSWEA_MODEL_NAME
$info.Environment['TCD_API_BASE'] = $endpoint
$proc = [Diagnostics.Process]::Start($info)
try {
    if ($info.RedirectStandardOutput) {
        $summary = $proc.StandardOutput.ReadToEnd()
        Write-Output $summary
    }
    $proc.WaitForExit()
    if ($proc.ExitCode -ne 0) { throw 'Review failed. Static evidence is independent of the model.' }
    if ($info.RedirectStandardOutput) {
        $tools = if ($ReviewSolr) { @('advisory','downstream','static_evidence','runtime_evidence') }
                 else { @('scope','methods','trace','investigation') }
        $audit = ($summary.Trim() -split '\r?\n')[-1]
        foreach ($tool in $tools) {
            if ($audit -cnotmatch ('\b' + $tool + '\b')) { throw 'Missing Java tool audit; review not confirmed.' }
        }
        $receipt = [ordered]@{
            modelRequested = $settings.MSWEA_MODEL_NAME
            subject = $subject
            completedUtc = [DateTime]::UtcNow.ToString('o')
            evidenceSha256 = (Get-FileHash -LiteralPath (Join-Path $root "$out.json")).Hash
            javaReview = @($summary.Trim() -split '\r?\n' | Where-Object { $_ -notmatch '^(Evidence:|Downstream:|(?:dot|pic) output folder)' })
        }
        $receipt | ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 -LiteralPath (Join-Path $root "$out.receipt.json")
        Write-Output "Local review receipt: $out.receipt.json"
    }
} finally { $proc.Dispose() }
