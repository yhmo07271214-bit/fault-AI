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
  tableCount: number
  blocks: DocumentBlock[]
}

export interface Evidence {
  cellId: string
  sourceText: string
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
  type: 'step' | 'end'
  stepId: string | null
  text: string | null
}

export interface SemanticBranch {
  condition: string
  transitionAction: SemanticAction | null
  target: BranchTarget
  evidence: Evidence[]
  confidence: number | null
  issues: string[]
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
  issues: string[]
}

export interface FaultSemanticDraft {
  documentSummary: DocumentSummary
  steps: LogicalStep[]
  issues: string[]
}

export interface RecognitionResponse {
  draft: FaultSemanticDraft
  usedInputMode: string
  inputModeNote: string
  rawModelResponse: string
  semanticTopologyFingerprint: string
}
