import type {
  Evidence,
  FaultAnswerLinkDraft,
  FaultDraftReviewIssue,
  FaultIsolationDraft,
  IsolationStepDraft,
} from '../types/fault'
import type { FaultEditorIdentityState } from '../editor/faultEditorIdentity'

export type FaultDraftGraphNodeKind = 'action' | 'question' | 'end' | 'unresolved-placeholder'
export type FaultDraftGraphEdgeKind = 'internal' | 'branch'
export interface FaultVisualAnchor {
  id: string
  nodeId: string
  edgeId?: string
  role: 'SOURCE' | 'TARGET'
  side: 'TOP' | 'BOTTOM' | 'LEFT' | 'RIGHT'
  x: number
  y: number
  order?: number
}

export interface FaultDraftGraphNode {
  id: string
  kind: FaultDraftGraphNodeKind
  title: string
  detail: string
  belongToStepId: string | null
  sourceRefs: Evidence[]
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: FaultDraftReviewIssue[]
  sourceType?: string
  candidateStepIds?: string[]
  actionEditorId?: string
  actionIndex?: number
  questionEditorId?: string
  endId?: string
  isStepEntry?: boolean
  x: number
  y: number
  level: number
  component: number
}

export interface FaultDraftGraphEdge {
  id: string
  kind: FaultDraftGraphEdgeKind
  from: string
  to: string
  label: string
  sourceCondition: string | null
  sourceRefs: Evidence[]
  reviewStatus: 'READY' | 'REVIEW_REQUIRED'
  reviewIssues: FaultDraftReviewIssue[]
  backEdge: boolean
  backRoute: number
  /** Stable branch metadata for external layout/ports; it is display-only. */
  branchOrder?: number
  branchKey?: string
  branchId?: string
  sourceStepId?: string
  /** Visible, display-only anchors. They intentionally differ from hidden ELK ports. */
  sourceAnchor?: FaultVisualAnchor
  targetAnchor?: FaultVisualAnchor
  /** Original ELK section coordinates retained only for layout diagnostics/adaptation. */
  elkRoutePoints?: Array<{ x: number; y: number }>
  /** UI-only routing metadata; it is never written back to FaultIsolationDraft. */
  routePoints?: Array<{ x: number; y: number }>
  labelPoint?: { x: number; y: number }
}

export interface FaultDraftGraph {
  nodes: FaultDraftGraphNode[]
  edges: FaultDraftGraphEdge[]
  width: number
  height: number
  reviewIssueCount: number
}

export interface FaultDraftGraphSummary {
  draftSteps: number
  draftEnds: number
  actionNodes: number
  questionNodes: number
  endNodes: number
  uniqueStepIds: number
  uniqueReviewIssues: number
  cycleEdges: FaultDraftGraphEdge[]
}

export interface FaultDraftGraphPerformance {
  graph: FaultDraftGraph
  graphMappingMs: number
  graphLayoutMs: number
}

type BareNode = Omit<FaultDraftGraphNode, 'x' | 'y' | 'level' | 'component'>
type BareEdge = Omit<FaultDraftGraphEdge, 'backEdge' | 'backRoute'>

const STEP_REVIEW_CODES = new Set(['QUESTION_MISSING', 'ACTION_ONLY_STEP_REQUIRES_REVIEW'])

/** The business identity of a review item, regardless of which Draft collection contains it. */
export function faultDraftReviewIssueKey(issue: FaultDraftReviewIssue) {
  return [issue.code, issue.sourceSemanticStepId ?? '', issue.branchIndex ?? '', issue.relatedText ?? ''].join('|')
}

export function uniqueFaultDraftReviewIssues(draft: FaultIsolationDraft) {
  const allIssues = [
    ...draft.reviewIssues,
    ...draft.isolationSteps.flatMap((step) => [
      ...step.reviewIssues,
      ...(step.answer?.type === 'YES_NO'
        ? [step.answer.yesAnswer, step.answer.noAnswer]
          .filter((answer): answer is FaultAnswerLinkDraft => Boolean(answer))
          .flatMap((answer) => answer.reviewIssues)
        : step.answer?.choices.flatMap((answer) => answer.reviewIssues) ?? []),
    ]),
  ]
  return uniqueIssues(allIssues)
}

/** Pure, deterministic projection of FaultIsolationDraft into display-only business components. */
export function mapFaultDraftToGraph(draft: FaultIsolationDraft, identities?: FaultEditorIdentityState): FaultDraftGraph {
  return mapFaultDraftToGraphWithTiming(draft, identities).graph
}

/** Uses the same deterministic projection while exposing UI-only timing metrics. */
export function mapFaultDraftToGraphWithTiming(draft: FaultIsolationDraft, identities?: FaultEditorIdentityState): FaultDraftGraphPerformance {
  const mappingStartedAt = performance.now()
  // Phase A: this registry is global to the complete Draft. A fan-in or a cycle
  // may add another edge, but can never create another Action/Question/End node.
  const nodes = new Map<string, BareNode>()
  const edges: BareEdge[] = []
  const firstComponentByStep = new Map<string, string>()

  for (const step of draft.isolationSteps) ensureStepComponents(step, nodes, edges, firstComponentByStep, identities)
  for (const end of draft.procedureEnds) {
    const id = `END::${end.id}`
    if (!nodes.has(id)) nodes.set(id, {
      id, kind: 'end', title: 'End', detail: end.actions.map((action) => action.text).join('\n') || end.heading || '未填写 End',
      belongToStepId: null, sourceRefs: end.sourceRefs, reviewStatus: 'READY', reviewIssues: [], endId: end.id,
    })
  }

  // Phase B: all reference edges are built only after the registry is complete.
  for (const step of draft.isolationSteps) {
    const questionEditorId = identities?.stepQuestionIds[step.id] ?? step.id
    const questionId = step.question ? `Q::${questionEditorId}` : null
    const branchIds = identities?.questionBranchIds[questionEditorId] ?? []
    if (!step.answer || !questionId) continue
    if (step.answer.type === 'YES_NO') {
      addBranch(step, questionId, branchIds[0] ?? `${step.id}::YES`, 'YES', 'Yes', 0, step.answer.yesAnswer, nodes, edges, firstComponentByStep)
      addBranch(step, questionId, branchIds[1] ?? `${step.id}::NO`, 'NO', 'No', 1, step.answer.noAnswer, nodes, edges, firstComponentByStep)
    } else {
      step.answer.choices.forEach((choice, index) => addBranch(
        step, questionId, branchIds[index] ?? `${step.id}::CHOICE::${index}`, `CHOICE::${index}`, choice.sourceCondition || '选项待确认', index, choice, nodes, edges, firstComponentByStep,
      ))
    }
  }

  const layoutStartedAt = performance.now()
  const graph = layout(nodes, edges)
  const graphLayoutMs = performance.now() - layoutStartedAt
  const result = { ...graph, reviewIssueCount: uniqueFaultDraftReviewIssues(draft).length }
  return { graph: result, graphMappingMs: Math.max(0, performance.now() - mappingStartedAt - graphLayoutMs), graphLayoutMs }
}

export function summarizeFaultDraftGraph(draft: FaultIsolationDraft, graph = mapFaultDraftToGraph(draft)): FaultDraftGraphSummary {
  return {
    draftSteps: draft.isolationSteps.length,
    draftEnds: draft.procedureEnds.length,
    actionNodes: graph.nodes.filter((node) => node.kind === 'action').length,
    questionNodes: graph.nodes.filter((node) => node.kind === 'question').length,
    endNodes: graph.nodes.filter((node) => node.kind === 'end').length,
    uniqueStepIds: new Set(draft.isolationSteps.map((step) => step.id)).size,
    uniqueReviewIssues: graph.reviewIssueCount,
    cycleEdges: graph.edges.filter((edge) => edge.backEdge && edge.kind === 'branch'),
  }
}

function ensureStepComponents(
  step: IsolationStepDraft,
  nodes: Map<string, BareNode>,
  edges: BareEdge[],
  firstComponentByStep: Map<string, string>,
  identities?: FaultEditorIdentityState,
) {
  const nodeIssues = uniqueIssues(step.reviewIssues.filter((issue) => STEP_REVIEW_CODES.has(issue.code)))
  const nodeReviewStatus = nodeIssues.length ? 'REVIEW_REQUIRED' : 'READY'
  const actionIds = step.actions.map((action, index) => {
    const actionEditorId = identities?.stepActionIds[step.id]?.[index] ?? `${step.id}::${index}`
    const id = `ACT::${actionEditorId}`
    if (!nodes.has(id)) nodes.set(id, {
      id, kind: 'action', title: 'Action', detail: action.text, belongToStepId: step.id,
      sourceRefs: action.sourceRefs, reviewStatus: nodeReviewStatus, reviewIssues: nodeIssues, actionEditorId, actionIndex: index, isStepEntry: index === 0,
    })
    return id
  })
  const question = step.question
  const questionEditorId = identities?.stepQuestionIds[step.id] ?? step.id
  const questionId = question ? `Q::${questionEditorId}` : null
  if (question && questionId && !nodes.has(questionId)) nodes.set(questionId, {
    id: questionId, kind: 'question', title: 'Question', detail: question.text ?? '未填写问题',
    belongToStepId: step.id, sourceRefs: question.sourceRefs,
    reviewStatus: nodeReviewStatus, reviewIssues: nodeIssues, sourceType: question.sourceType, questionEditorId, isStepEntry: actionIds.length === 0,
  })

  // A reference to a Step always resolves through this single, stable component.
  // An IsolationStep is a DTO container, never a visible graph component.
  // Empty internal steps are cleaned by the editor or reported by validation.
  if (actionIds[0] ?? questionId) firstComponentByStep.set(step.id, actionIds[0] ?? questionId!)
  for (let index = 0; index + 1 < actionIds.length; index++) {
    edges.push(internalEdge(step, index, index + 1, actionIds[index], actionIds[index + 1]))
  }
  if (actionIds.length && questionId) edges.push(internalEdge(step, actionIds.length - 1, 'QUESTION', actionIds[actionIds.length - 1], questionId))
}

function internalEdge(step: IsolationStepDraft, fromIndex: number, toIndex: number | 'QUESTION', from: string, to: string): BareEdge {
  return {
    id: `EDGE::INTERNAL::${step.id}::${fromIndex}::${toIndex}`, kind: 'internal', from, to, label: '', sourceCondition: null,
    sourceRefs: step.sourceRefs, reviewStatus: 'READY', reviewIssues: [],
  }
}

function addBranch(
  step: IsolationStepDraft,
  from: string,
  branchId: string,
  branchKey: string,
  label: string,
  branchOrder: number,
  branch: FaultAnswerLinkDraft | null,
  nodes: Map<string, BareNode>,
  edges: BareEdge[],
  firstComponentByStep: Map<string, string>,
) {
  if (!branch) return
  let to: string | undefined
  if (branch.targetType === 'STEP' && branch.targetRefId) to = firstComponentByStep.get(branch.targetRefId)
  if (branch.targetType === 'END' && branch.targetRefId) to = `END::${branch.targetRefId}`
  if (branch.targetType === 'UNRESOLVED') {
    to = `UNRESOLVED::${step.id}::${branchKey}`
    const reviewIssues = uniqueIssues(branch.reviewIssues)
    if (!nodes.has(to)) nodes.set(to, {
      id: to, kind: 'unresolved-placeholder', title: '⚠ 后续目标待确认',
      detail: branch.candidateStepIds.length ? `候选目标：${branch.candidateStepIds.join('、')}` : 'UI ONLY · 未提供候选目标',
      belongToStepId: step.id, sourceRefs: branch.sourceRefs, reviewStatus: 'REVIEW_REQUIRED',
      reviewIssues, candidateStepIds: branch.candidateStepIds,
    })
  }
  if (!to || !nodes.has(to)) return
  const reviewIssues = uniqueIssues(branch.reviewIssues)
  edges.push({
    id: `EDGE::BRANCH::${branchId}`, kind: 'branch', from, to, label, sourceCondition: branch.sourceCondition,
    branchId, branchOrder, branchKey, sourceStepId: step.id,
    sourceRefs: branch.sourceRefs,
    reviewStatus: reviewIssues.length || branch.reviewStatus === 'REVIEW_REQUIRED' ? 'REVIEW_REQUIRED' : 'READY',
    reviewIssues,
  })
}

function uniqueIssues(issues: FaultDraftReviewIssue[]) {
  const unique = new Map<string, FaultDraftReviewIssue>()
  issues.forEach((issue) => unique.set(faultDraftReviewIssueKey(issue), issue))
  return [...unique.values()]
}

function layout(nodes: Map<string, BareNode>, bareEdges: BareEdge[]): Omit<FaultDraftGraph, 'reviewIssueCount'> {
  const ids = [...nodes.keys()].sort()
  const successors = new Map(ids.map((id) => [id, [] as string[]]))
  bareEdges.forEach((edge) => successors.get(edge.from)?.push(edge.to))
  const components = stronglyConnectedComponents(ids, successors)
  const componentOf = new Map<string, number>()
  components.forEach((members, index) => members.forEach((id) => componentOf.set(id, index)))
  const componentSuccessors = new Map(components.map((_, index) => [index, new Set<number>()]))
  const incoming = new Map(components.map((_, index) => [index, 0]))
  bareEdges.forEach((edge) => {
    const from = componentOf.get(edge.from)!
    const to = componentOf.get(edge.to)!
    if (from !== to && !componentSuccessors.get(from)!.has(to)) {
      componentSuccessors.get(from)!.add(to)
      incoming.set(to, (incoming.get(to) ?? 0) + 1)
    }
  })
  const levels = new Map<number, number>()
  const remaining = new Map(incoming)
  const ready = components.map((_, index) => index).filter((index) => remaining.get(index) === 0).sort(componentOrder(components))
  ready.forEach((component) => levels.set(component, 0))
  for (let cursor = 0; cursor < ready.length; cursor += 1) {
    const component = ready[cursor]
    for (const next of componentSuccessors.get(component) ?? []) {
      levels.set(next, Math.max(levels.get(next) ?? 0, (levels.get(component) ?? 0) + 1))
      remaining.set(next, (remaining.get(next) ?? 1) - 1)
      if (remaining.get(next) === 0) ready.push(next)
    }
  }
  const rows = new Map<number, number[]>()
  components.forEach((_, index) => rows.set(levels.get(index) ?? 0, [...(rows.get(levels.get(index) ?? 0) ?? []), index]))
  rows.forEach((componentIds) => componentIds.sort(componentOrder(components)))
  // Deterministic barycenter sweeps preserve the initial branch order where possible,
  // while moving targets near their neighbours to avoid needless X crossings.
  const componentEdges = bareEdges.map((edge) => ({ from: componentOf.get(edge.from)!, to: componentOf.get(edge.to)! })).filter((edge) => edge.from !== edge.to)
  const orderedLevelsForCrossing = [...rows.keys()].sort((left, right) => left - right)
  for (let pass = 0; pass < 3; pass++) {
    for (let index = 1; index < orderedLevelsForCrossing.length; index++) {
      const previous = orderedLevelsForCrossing[index - 1]; const level = orderedLevelsForCrossing[index]
      const previousOrder = new Map((rows.get(previous) ?? []).map((component, order) => [component, order]))
      const current = rows.get(level) ?? []
      current.sort((left, right) => neighbourAverage(componentEdges.filter((edge) => (levels.get(edge.from) === previous && edge.to === left)).map((edge) => previousOrder.get(edge.from)))
        - neighbourAverage(componentEdges.filter((edge) => (levels.get(edge.from) === previous && edge.to === right)).map((edge) => previousOrder.get(edge.from))))
    }
    for (let index = orderedLevelsForCrossing.length - 2; index >= 0; index--) {
      const next = orderedLevelsForCrossing[index + 1]; const level = orderedLevelsForCrossing[index]
      const nextOrder = new Map((rows.get(next) ?? []).map((component, order) => [component, order]))
      const current = rows.get(level) ?? []
      current.sort((left, right) => neighbourAverage(componentEdges.filter((edge) => (levels.get(edge.to) === next && edge.from === left)).map((edge) => nextOrder.get(edge.to)))
        - neighbourAverage(componentEdges.filter((edge) => (levels.get(edge.to) === next && edge.from === right)).map((edge) => nextOrder.get(edge.to))))
    }
  }
  // Internal Action → Action / Question links stay visually close. A branch into
  // another Step receives a larger vertical gap so the Step grouping reads
  // naturally without introducing a business-level Step container.
  const levelY = new Map<number, number>()
  const orderedLevels = [...rows.keys()].sort((left, right) => left - right)
  orderedLevels.forEach((level, index) => {
    if (index === 0) { levelY.set(level, 96); return }
    const previous = orderedLevels[index - 1]
    const internalBetweenRows = bareEdges.some((edge) => edge.kind === 'internal'
      && levels.get(componentOf.get(edge.from)!) === previous
      && levels.get(componentOf.get(edge.to)!) === level)
    levelY.set(level, levelY.get(previous)! + (internalBetweenRows ? 138 : 224))
  })
  const positioned: FaultDraftGraphNode[] = []
  let maxColumns = 1
  for (const [level, componentIds] of [...rows.entries()].sort(([a], [b]) => a - b)) {
    let column = 0
    componentIds.forEach((component) => {
      [...components[component]].sort((left, right) => {
        const leftNode = nodes.get(left)!; const rightNode = nodes.get(right)!
        if (leftNode.belongToStepId && leftNode.belongToStepId === rightNode.belongToStepId && leftNode.kind === 'action' && rightNode.kind === 'action') return (leftNode.actionIndex ?? 0) - (rightNode.actionIndex ?? 0)
        return left.localeCompare(right)
      }).forEach((id, memberIndex) => {
        const node = nodes.get(id)!
        positioned.push({ ...node, component, level, x: 145 + (column + memberIndex) * 244, y: levelY.get(level)! })
      })
      column += Math.max(1, components[component].length) + 0.35
    })
    maxColumns = Math.max(maxColumns, Math.ceil(column))
  }
  const byId = new Map(positioned.map((node) => [node.id, node]))
  let backRoute = 0
  const edges = bareEdges.map((edge) => {
    const from = byId.get(edge.from)!
    const to = byId.get(edge.to)!
    const backEdge = from.component === to.component || to.level <= from.level
    return { ...edge, backEdge, backRoute: backEdge ? backRoute++ : -1 }
  })
  const maxNodeY = Math.max(96, ...positioned.map((node) => node.y))
  return { nodes: positioned, edges, width: Math.max(680, maxColumns * 244 + 110), height: Math.max(340, maxNodeY + 150, backRoute * 30 + 110) }
}

function componentOrder(components: string[][]) {
  return (left: number, right: number) => componentKey(components[left]).localeCompare(componentKey(components[right]))
}
function neighbourAverage(values: Array<number | undefined>) {
  const ordered = values.filter((value): value is number => value !== undefined)
  return ordered.length ? ordered.reduce((sum, value) => sum + value, 0) / ordered.length : Number.POSITIVE_INFINITY
}
function componentKey(members: string[]) { return [...members].sort().join('\u0000') }
function stronglyConnectedComponents(ids: string[], successors: Map<string, string[]>) {
  const index = new Map<string, number>(); const low = new Map<string, number>(); const stack: string[] = []; const active = new Set<string>(); const result: string[][] = []; let next = 0
  const visit = (id: string) => {
    index.set(id, next); low.set(id, next++); stack.push(id); active.add(id)
    for (const target of successors.get(id) ?? []) {
      if (!index.has(target)) { visit(target); low.set(id, Math.min(low.get(id)!, low.get(target)!)) }
      else if (active.has(target)) low.set(id, Math.min(low.get(id)!, index.get(target)!))
    }
    if (low.get(id) === index.get(id)) {
      const component: string[] = []; let member = ''
      do { member = stack.pop()!; active.delete(member); component.push(member) } while (member !== id)
      result.push(component)
    }
  }
  ids.forEach((id) => { if (!index.has(id)) visit(id) })
  return result
}
