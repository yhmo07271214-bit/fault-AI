import type { ReviewTask } from '../review/reviewTaskAggregator'

export type ReviewResolutionMode = 'HUMAN_CONFIRMABLE' | 'STRUCTURAL_CORRECTION_REQUIRED' | 'CORRECTION_THEN_CONFIRM' | 'BLOCKED'

export interface ReviewResolutionPolicy { mode: ReviewResolutionMode; label: string }

/** Every known Fault Draft review code has an explicit closure policy. Unknown codes stay open. */
const POLICIES: Record<string, ReviewResolutionPolicy> = {
  BRANCH_CONDITION_AMBIGUOUS: { mode: 'HUMAN_CONFIRMABLE', label: '可由人工确认当前流程表达' },
  BRANCH_CONDITION_MISSING: { mode: 'HUMAN_CONFIRMABLE', label: '可由人工确认当前流程表达' },
  TARGET_UNRESOLVED: { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '需要连接正确的后续目标' },
  TARGET_STEP_UNRESOLVED: { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '需要连接正确的后续目标' },
  CHOICE_TEXT_MISSING: { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '需要补充分支文本' },
  TOPOLOGY_CYCLE: { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '需要移除不支持的业务循环' },
  TOPOLOGY_CYCLE_NOT_SUPPORTED: { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '需要移除不支持的业务循环' },
  QUESTION_MISSING: { mode: 'CORRECTION_THEN_CONFIRM', label: '需要补充或校正判断内容' },
  YES_NO_ROLE_AMBIGUOUS: { mode: 'CORRECTION_THEN_CONFIRM', label: '需要校正 Yes / No 分支' },
  UNMAPPED_BRANCH_ADDITIONAL_ACTION: { mode: 'CORRECTION_THEN_CONFIRM', label: '需要处理附加分支动作' },
  ACTION_ONLY_STEP_REQUIRES_REVIEW: { mode: 'CORRECTION_THEN_CONFIRM', label: '需要校正纯动作步骤' },
  TRANSITION_ACTION_AMBIGUOUS: { mode: 'BLOCKED', label: '过渡动作语义仍不明确，当前版本不提供自动完成规则。' },
  TRANSITION_ACTION_UNRESOLVED: { mode: 'BLOCKED', label: '过渡动作尚未解析，当前版本不提供自动完成规则。' },
  STEP_BUSINESS_CONFLICT: { mode: 'BLOCKED', label: '步骤业务语义存在冲突，当前版本不提供自动完成规则。' },
  DUPLICATE_BUSINESS_STEP: { mode: 'BLOCKED', label: '检测到重复业务步骤，当前版本不提供自动完成规则。' },
  TOPOLOGY_ACTION_INCOMPLETE: { mode: 'BLOCKED', label: '流程动作结构不完整，当前版本不提供自动完成规则。' },
  UNCLASSIFIED_SEMANTIC_ISSUE: { mode: 'BLOCKED', label: '识别问题无法安全归类，需保留待复核。' },
}

const BLOCKED: ReviewResolutionPolicy = { mode: 'BLOCKED', label: '该复核项尚无自动完成规则，请检查当前流程后保留待复核状态。' }

export function getReviewResolutionPolicy(task: ReviewTask): ReviewResolutionPolicy {
  const policies = task.issues.map((issue) => POLICIES[issue.code] ?? BLOCKED)
  if (policies.some((policy) => policy.mode === 'BLOCKED')) return BLOCKED
  if (policies.some((policy) => policy.mode === 'CORRECTION_THEN_CONFIRM')) return { mode: 'CORRECTION_THEN_CONFIRM', label: '需要完成相关校正后再确认' }
  if (policies.some((policy) => policy.mode === 'STRUCTURAL_CORRECTION_REQUIRED')) return { mode: 'STRUCTURAL_CORRECTION_REQUIRED', label: '请先完成相关流程校正' }
  return { mode: 'HUMAN_CONFIRMABLE', label: '可由人工确认当前流程表达' }
}

export function knownReviewResolutionPolicies() { return { ...POLICIES } }
