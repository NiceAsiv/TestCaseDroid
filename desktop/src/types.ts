export interface Method {
  signature: string
  methodName: string
  compactLabel: string
  concrete: boolean
  mainMethod: boolean
}
export interface Klass {
  className: string
  shortName: string
  packageName: string
  methods: Method[]
}
export interface Example {
  sourceMethodSignature: string
  targetMethodSignature: string
  recommendedAlgorithm: string
  title: string
}
export interface GraphNode {
  id: string
  label: string
  group: string
  kind: string
  fanIn: number
  fanOut: number
  details: Record<string, unknown>
  recursive: boolean
}
export interface Graph {
  nodes: GraphNode[]
  edges: { source: string; target: string; kind: string; callSite?: string }[]
}
export interface Path {
  siteCheck?: { status: string; reason: string; line: number; condition: string }
  index: number
  argumentOrigins: string[]
  statementTrace: string[]
  methodSignatures: string[]
  summary: string
}
export interface Evidence {
  downstreamSha256?: string
  triage: {
    route: 'STATIC_ONLY' | 'AGENT_REVIEW'
    gaps: string[]
    boundaries?: string[]
    preferredPath: number
    advisory?: string
    runtimeDependent: boolean
  }
  reviewEvidence?: {
    jarSha256: string
    component?: {
      status: string
      purl?: string
      name?: string
      version?: string
      componentCount: number
      sbomSha256: string
    }
    invocation?: { status: string; frameCount: number; matchingPaths?: number[]; reportSha256: string }
    coverage?: {
      status: string
      line: number
      methodCovered?: boolean
      xmlSha256: string
      coveredInstructions?: number
      missedInstructions?: number
    }
  }
  siteStatus?: string
  status: string
  limits: string[]
  paths: Path[]
  mode: string
}
export interface Flow {
  methodSignature: string
  rawJimple: string
  cyclomaticComplexity: number
  deadStoreCount: number
  units: {
    index: number
    sourceLine: number
    statement: string
    liveIn: string[]
    liveOut: string[]
    defUseLinks: string[]
    deadStore: boolean
  }[]
}
declare global {
  interface Window {
    studio: {
      query<T>(request: Record<string, unknown>): Promise<T>
      open(
        kind: 'jar' | 'dir' | 'sbom' | 'jacoco' | 'invocation' | 'advisoryFile' | 'caseSbom',
      ): Promise<string | undefined>
      stop(): Promise<void>
      save(type: string, data: string): Promise<boolean>
    }
  }
}
export function short(signature: string) {
  return signature.match(/: \S+ (.*)>$/)?.[1].replaceAll(/(?:\w+\.)+(\w+)/g, '$1') || signature
}
export function owner(signature: string) {
  return signature.match(/^<([^:]+):/)?.[1] || ''
}
