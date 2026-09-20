/** Location of original content used as evidence by future processing. */
export interface SourceLocation {
  tableIndex?: number | null
  rowIndex?: number | null
  columnIndex?: number | null
  columnName?: string | null
  sourceText?: string | null
}

/** A semantic unit reserved for a later AI recognition stage. */
export interface SemanticObject {
  id: string
  type: string
  text: string
  source?: SourceLocation | null
  confidence?: number | null
}

/** An evidence-backed edge reserved for a later relationship stage. */
export interface FaultRelation {
  sourceId: string
  relationType: string
  targetId: string
  sourceEvidence?: SourceLocation | null
}

export interface UploadedFile {
  uploadId: string
  originalFilename: string
  size: number
  contentType?: string | null
}

export interface ParagraphBlock {
  blockId: string
  type: 'paragraph'
  order: number
  text: string
}

export interface RawMergeInfo {
  gridSpan?: number | null
  verticalMerge?: string | null
  horizontalMerge?: string | null
}

export interface TableCell {
  cellId: string
  rowIndex: number
  columnIndex: number
  text: string
  paragraphs: string[]
  rowSpan: number
  colSpan: number
  merged: boolean
  rawMerge?: RawMergeInfo | null
}

export interface TableRow {
  rowIndex: number
  cells: TableCell[]
}

export interface TableBlock {
  blockId: string
  type: 'table'
  order: number
  tableIndex: number
  rowCount: number
  columnCount: number
  rows: TableRow[]
}

export type DocumentBlock = ParagraphBlock | TableBlock

export interface ParsedDocument {
  documentId: string
  fileName: string
  fileSize: number
  tableCount: number
  blocks: DocumentBlock[]
}

export interface Evidence {
  cellId: string
  sourceText: string
}

export interface SemanticIssue {
  code: string
  severity: 'info' | 'warning' | 'blocking'
  message: string
}

export interface SemanticIssueSummary extends SemanticIssue {
  stepId: string | null
  branchIndex: number | null
  sourceRefs: Evidence[]
}

export interface DocumentSummary {
  faultCode: string | null
  faultDescription: string | null
}

export interface SemanticAction {
  text: string
  evidence: Evidence[]
}

export interface SemanticSubject {
  text: string
  evidence: Evidence[]
}

export interface SemanticDecision {
  type: 'yesNo' | 'choice' | 'none'
  question: string | null
  criterion: string | null
  evidence: Evidence[]
}

export interface SemanticContext {
  role: string
  text: string
  evidence: Evidence[]
}

export interface BranchTarget {
  type: 'step' | 'end' | 'unresolved'
  stepId: string | null
  text: string | null
  candidateStepIds: string[]
}

export interface SemanticBranch {
  condition: string | null
  answerRole: 'yes' | 'no' | null
  transitionAction: SemanticAction | null
  target: BranchTarget
  evidence: Evidence[]
  confidence: number | null
  issues: SemanticIssue[]
}

export interface LogicalStep {
  id: string
  aiLocalId: string | null
  sourceStepLabel: string | null
  subject: SemanticSubject | null
  action: SemanticAction
  decision: SemanticDecision
  branches: SemanticBranch[]
  context: SemanticContext[]
  confidence: number | null
  issues: SemanticIssue[]
}

export interface FaultSemanticDraft {
  documentSummary: DocumentSummary
  steps: LogicalStep[]
  issues: SemanticIssue[]
}

export interface RecognitionResponse {
  draft: FaultSemanticDraft
  usedInputMode: string
  inputModeNote: string
  rawModelResponse: string
  semanticTopologyFingerprint: string
  semanticStatus: 'READY' | 'REVIEW_REQUIRED'
  faultIsolationDraft: FaultIsolationDraft | null
  faultIsolationDraftStatus: 'READY' | 'REVIEW_REQUIRED' | 'FAILED'
  faultIsolationDraftIssues: string[]
  canonicalFlow: CanonicalFaultFlow | null
  canonicalStatus: 'READY' | 'REVIEW_REQUIRED' | 'FAILED'
  canonicalIssues: string[]
  semanticIssues: SemanticIssueSummary[]
  requestId: string
  debugLogFileName: string | null
  timing: RecognitionTiming | null
}

export interface VisionSourceRegion { id: string; x: number; y: number; width: number; height: number; regionType: 'node' | 'edgeLabel' | 'edge' | 'other'; sourceText: string | null; shapeType: string | null }
export interface VisionSemanticAction { text: string; sourceRegions: string[] }
export interface VisionSemanticDecision { type: 'yesNo' | 'choice' | 'none'; question: string | null; criterion: string | null; sourceRegions: string[] }
export interface VisionBranchTarget { type: 'step' | 'end' | 'unresolved'; refId: string | null }
export interface VisionSemanticBranch { condition: string | null; answerRole: 'yes' | 'no' | null; transitionAction: VisionSemanticAction | null; target: VisionBranchTarget; sourceRegions: string[] }
export interface VisionSemanticStep { id: string; subject: string | null; actions: VisionSemanticAction[]; decision: VisionSemanticDecision; branches: VisionSemanticBranch[]; sourceRegions: string[] }
export interface VisionProcedureEnd { id: string; text: string | null; actions: VisionSemanticAction[]; sourceRegions: string[] }
export interface VisionReviewIssue { code: string; severity: 'info' | 'warning' | 'blocking'; message: string; sourceRegions: string[] }
export interface VisionFaultSemanticDraft { documentSummary: string | null; entryStepId: string | null; steps: VisionSemanticStep[]; procedureEnds: VisionProcedureEnd[]; sourceRegions: VisionSourceRegion[]; reviewIssues: VisionReviewIssue[]; status: 'READY' | 'REVIEW_REQUIRED' | 'FAILED' }
export interface VisionRecognitionResponse { requestId: string; sourceType: 'IMAGE'; visionSemantic: VisionFaultSemanticDraft; faultIsolationDraft: FaultIsolationDraft | null; outputMode: string; rawModelResponse: string; debugLogFileName: string | null; timing: RecognitionTiming | null }

export interface RecognitionTiming {
  totalBackendMs: number
  inputPreparationMs: number
  promptBuildMs: number
  aiProviderTotalMs: number
  aiResponseParseMs: number
  semanticStableIdMs: number
  semanticValidationMs: number
  faultDraftBuildMs: number
  canonicalBuildMs: number
  responseBuildMs: number
  localProcessingAfterAiMs: number
  aiProviderRatio: number
}

export interface RecognitionFrontendTiming {
  frontendApiWaitMs: number
  graphMappingMs: number
  graphLayoutMs: number
  frontendPostResponseMs: number
  userPerceivedTotalMs: number
}

export interface FaultDraftReviewIssue {
  code: string
  message: string
  sourceSemanticStepId: string | null
  branchIndex: number | null
  sourceRefs: Evidence[]
  relatedText: string | null
  candidateTargetIds: string[]
}

export interface FaultActionDraft {
  text: string
  sourceRefs: Evidence[]
}

export interface FaultQuestionDraft {
  text: string | null
  sourceType: 'EXPLICIT_QUESTION' | 'CRITERION' | 'MISSING'
  sourceRefs: Evidence[]
}

export interface FaultAnswerLinkDraft {
  sourceCondition: string | null
  targetRefId: string | null
  targetType: 'STEP' | 'END' | 'UNRESOLVED'
  candidateStepIds: string[]
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: FaultDraftReviewIssue[]
  sourceRefs: Evidence[]
}

export interface FaultAnswerDraft {
  type: 'YES_NO' | 'CHOICES'
  yesAnswer: FaultAnswerLinkDraft | null
  noAnswer: FaultAnswerLinkDraft | null
  choices: FaultAnswerLinkDraft[]
}

export interface IsolationStepDraft {
  id: string
  sourceSemanticStepId: string
  actions: FaultActionDraft[]
  question: FaultQuestionDraft | null
  answer: FaultAnswerDraft | null
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: FaultDraftReviewIssue[]
  sourceRefs: Evidence[]
}

export interface IsolationProcedureEndDraft {
  id: string
  sourceSemanticStepId: string
  sourceBranchIndex: number | null
  heading: string
  actions: FaultActionDraft[]
  sourceRefs: Evidence[]
}

export interface FaultUnmappedItem {
  type: string
  sourceSemanticStepId: string
  text: string | null
  sourceRefs: Evidence[]
}

export interface FaultDraftSourceMapEntry {
  faultDraftId: string
  sourceSemanticStepId: string
  sourceBranchIndex: number | null
  sourceRefs: Evidence[]
}

export interface FaultIsolationDraft {
  documentSummary: DocumentSummary
  entryStepId: string
  isolationSteps: IsolationStepDraft[]
  procedureEnds: IsolationProcedureEndDraft[]
  unmappedItems: FaultUnmappedItem[]
  reviewIssues: FaultDraftReviewIssue[]
  sourceMap: FaultDraftSourceMapEntry[]
  status: 'READY' | 'REVIEW_REQUIRED'
  fingerprint: string
}

export interface CanonicalComponent {
  type: string
  text: string
  sourceRefs: Evidence[]
}

export interface CanonicalAction {
  text: string
  components: CanonicalComponent[]
}

export interface CanonicalDecision {
  type: 'yesNo' | 'choice'
  questionText: string
  sourceQuestion: string | null
  criterion: string | null
}

export interface CanonicalTarget {
  type: 'step' | 'end' | 'unresolved'
  id: string | null
  candidateTargets: string[]
}

export interface CanonicalBranch {
  id: string
  condition: string | null
  target: CanonicalTarget
  sourceRefs: Evidence[]
  confidence: number | null
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: SemanticIssueSummary[]
}

export interface CanonicalDerivation {
  type: string
  baseStepId: string
  sourceBranchId: string
  transitionAction: string
  sourceRefs: Evidence[]
}

export interface CanonicalStep {
  id: string
  sourceLogicalStepId: string
  derived: boolean
  derivation: CanonicalDerivation | null
  action: CanonicalAction
  decision: CanonicalDecision
  branches: CanonicalBranch[]
  sourceRefs: Evidence[]
  confidence: number | null
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: SemanticIssueSummary[]
}

export interface CanonicalEnd {
  id: string
  actionText: string
  components: CanonicalComponent[]
  sourceBranchId: string
  sourceRefs: Evidence[]
}

export interface CanonicalSourceMapEntry {
  canonicalId: string
  sourceLogicalStepId: string
  sourceBranchId: string | null
  sourceRefs: Evidence[]
}

export interface CanonicalFaultFlow {
  documentSummary: DocumentSummary
  entryStepId: string
  steps: CanonicalStep[]
  ends: CanonicalEnd[]
  issues: string[]
  sourceMap: CanonicalSourceMapEntry[]
  fingerprint: string
  status: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: SemanticIssueSummary[]
}

export type FaultXmlGenerationStatus = 'NOT_GENERATED' | 'GENERATED' | 'STALE'

export interface FaultXmlCompileResponse {
  status: 'GENERATED' | 'BLOCKED' | 'FAILED'
  xmlScope: 'ISOLATION_MAIN_PROCEDURE'
  xml: string | null
  issues: string[]
}
