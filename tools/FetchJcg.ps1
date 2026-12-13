# PowerShell 7, repository root. Fetch only pinned benchmark texts, never execute them.
$ErrorActionPreference = 'Stop'
$root = 'target/jcg-4737aac8'
if (!(Test-Path -LiteralPath $root)) { New-Item -ItemType Directory -Path $root | Out-Null }
foreach ($group in 'VirtualCalls','NonVirtualCalls','Java8InterfaceMethods','Java8Invokedynamics','DynamicProxies','Reflection','StaticInitializers','JVMCalls') {
    $artifact = Join-Path $root ($group + '.md')
    if (!(Test-Path -LiteralPath $artifact)) {
        Invoke-WebRequest -Uri ('https://raw.githubusercontent.com/opalj/JCG/4737aac8c2652acded1c4505961b6af52d06ceeb/jcg_testcases/src/main/resources/java/' + $group + '.md') -OutFile $artifact -TimeoutSec 16 -UseBasicParsing
    }
    $hash = (Get-FileHash -LiteralPath $artifact).Hash.ToLowerInvariant()
    if ((Get-Content -LiteralPath 'benchmarks/jcg/SHA256SUMS') -cnotcontains ($hash + '  ' + $group + '.md')) {
        throw "Checksum mismatch: $group"
    }
    Write-Output "$group OK"
}
