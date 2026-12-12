# Compare all labelled queries and validate the detached evidence, without loading sample classes.
param(
    [Parameter(Mandatory = $true)][string] $RunDirectory,
    [string] $Reference = (Join-Path $PSScriptRoot '../benchmarks/juliet/results.csv')
)
$ErrorActionPreference = 'Stop'
$rows = @(Import-Csv -LiteralPath (Join-Path $RunDirectory 'results.csv'))
$proofs = @(Get-Content -LiteralPath (Join-Path $RunDirectory 'evidence.jsonl') -Encoding UTF8)
$expected = @(Import-Csv -LiteralPath $Reference)
if ($rows.Count -ne 284 -or $proofs.Count -ne 284 -or $expected.Count -ne 284) { throw 'Expected 284 queries' }
$seen = @{}
for ($i = 0; $i -lt $rows.Count; $i++) {
    $row = $rows[$i]
    $id = "$($row.type)/$($row.flow)/$($row.role)"
    if ($seen.ContainsKey($id)) { throw "Duplicate query: $id" }
    $seen[$id] = $true
    foreach ($key in $expected[$i].PSObject.Properties.Name) {
        if ($expected[$i].$key -cne $row.$key) { throw "Reference mismatch: $id $key" }
    }
    $p = ConvertFrom-Json -InputObject $proofs[$i]
    if ($p.source -cne $row.source -or $p.target -cne $row.target -or
        $p.knownSite.line -ne [int]$row.line -or $p.knownSite.condition -cne $row.condition -or
        $p.siteStatus -cne $row.siteStatus -or $p.limits.Count -ne 0 -or
        $row.observedMethod -cne $row.expectedMethod -or $p.pathCount -ne $p.paths.Count -or
        ($p.paths.Count -gt 0) -ne ($row.expectedMethod -eq 'true')) { throw "Evidence mismatch: $id" }
    foreach ($witness in $p.paths) {
        if ($witness.methodSignatures[0] -cne $row.source -or $witness.methodSignatures[-1] -cne $row.target -or
            $witness.siteCheck.reason -cne $row.reason -or $witness.siteCheck.line -ne [int]$row.line) {
            throw "Path mismatch: $id"
        }
    }
}
Write-Output "Matched all $($seen.Count) reference queries and their evidence."
$rows | Group-Object role,siteStatus | Select-Object Count, Name
