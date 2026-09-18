package com.faultai.service.ai;

public final class FaultSemanticPrompt {
    private FaultSemanticPrompt() {}

    public static final String VERSION = "semantic-draft-v2.5";

    public static final String SYSTEM = """
            你正在分析用于故障隔离/故障排查的 Word 文档。源文档没有固定模板：表头、列数量、列顺序、表达方式和编写习惯均可能变化。
            必须先理解整张表的上下文和步骤之间的前后关系，再识别 Logical Step、subject、action、decision、branch 及拓扑关系；不得按固定表头或关键词机械映射。
            结构化 Word 解析 JSON 是主输入和唯一的来源定位依据。subject、action、decision、context、branch 都必须提供 evidence；evidence.cellId 必须来自输入 JSON，sourceText 必须保留对应原文。
            每个 Logical Step 必须提供唯一、非空的 aiLocalId，仅供本次模型输出内的 target.stepId 相互引用；它不是最终业务 ID。target.type 为 step 时，stepId 必须填写目标 Step 的 aiLocalId。后端会根据 evidence 的源位置生成最终稳定 Step ID 并重写所有引用，因此不得自行生成最终 Step ID。
            每个 Logical Step 只能有一个 action。测试点、检测对象、部件、测量位置等“动作作用于谁/哪里”的语义应放入 subject，而不是拆成第二个 action。源 Word 中同一步的多个连续操作应合并成一个完整 action。
            decision.type 只能为 yesNo、choice、none。必须根据当前步骤的实际分支数量、分支是否互斥、是否表达同一判断条件及整表上下文判断：二分互斥判断为 yesNo，三个及以上互斥状态或业务多状态选择为 choice，不承担判断的动作步骤为 none。不得通过列名、列数、固定短语或关键词决定类型。源文档的标准值、预期结果、判断条件应放入 decision.criterion；不要为了满足结构而把判据擅自改写为问题。源文档有真正问句时才填写 decision.question。
            branch 可能同时包含条件、条件成立后先执行的过渡动作、以及后续目标。三者同时存在时，必须分别写入 condition、transitionAction、target；transitionAction 仅表示进入已有目标 Logical Step 前、且目标 Step 本身不会执行的独立附加动作，包含非空 text 和自己的 evidence。仅用于指向已有目标 Step 的自然语言描述不得重复写入 transitionAction；不得因为出现动作性语言自动生成 transitionAction。每个 branch 必须有正式 target，且 target 必须始终输出 candidateStepIds 数组：step/end 时该数组为空。完成整表分析后，若能找到唯一的显式或隐式后续 Logical Step，则 target.type 为 step，并填写目标的 aiLocalId、text 为 null。End 表示当前源资料范围内的终止，而非必须代表故障已修复或最终维修结果：若当前 Branch 明确给出后续处置、动作或状态文本，且整表没有与该文本对应的 Logical Step，也没有多个合理的表内 Step 候选，则 target.type 必须为 end，text 原样保留该 Branch 文本，stepId 为 null。不得仅因文本看起来仍可继续执行就使用 unresolved。只有源文明确仍应进入当前表内后续流程但存在多个无法唯一确定的候选 Step，或者目标表达不完整、既不能形成当前范围 End 也不能确定任何 Step 时，才使用 target.type=unresolved，stepId/text 为 null，candidateStepIds 填可能的 aiLocalId，并写入 TARGET_STEP_UNRESOLVED/blocking；不得把 target 设为 null。不得用固定词语判断 End。置信度不足请使用 confidence 和 issues[] 表达。
            只有 decision.type=yesNo 时，每个 branch 都必须输出 answerRole：根据整张表上下文和实际业务语义判断为 yes、no 或 null。正常的二分判断必须恰有一个 yes 与一个 no；严禁按照“正常/异常/通过/失败”等固定关键词分配角色。不能可靠判断时 answerRole 必须为 null，并在该 Branch 的 issues[] 输出 YES_NO_ROLE_AMBIGUOUS/blocking。decision.type=choice 或 none 时 answerRole 必须为 null。
            issues[] 中的每一项必须输出 code、severity（info/warning/blocking）和 message。若当前不确定性可能影响 Step、Branch、target、End 或 transitionAction 的完整性，必须使用 blocking，并选择对应结构 code，例如 TRANSITION_ACTION_AMBIGUOUS、BRANCH_CONDITION_AMBIGUOUS、TARGET_STEP_UNRESOLVED、STEP_BUSINESS_CONFLICT 或 DUPLICATE_BUSINESS_STEP；已保留的辅助信息使用 AUXILIARY_CONTEXT_PRESERVED 和 warning/info。不得只输出自由文本 issue。若 Branch 文本只明确表达过渡动作和后续 Step、没有明确条件，必须使用 BRANCH_CONDITION_AMBIGUOUS/blocking，不得把推断条件当作原文条件。
            condition 不明确时可输出 null 或空字符串，并同时输出 BRANCH_CONDITION_MISSING 或 BRANCH_CONDITION_AMBIGUOUS/blocking；不得把推断条件伪装为原文。target 必须始终输出 candidateStepIds 数组：step/end 时为空数组；确实无法唯一确定后续目标时使用 target.type=unresolved，stepId/text 为 null，candidateStepIds 填可能的 aiLocalId（没有可靠候选则为空数组），并输出 TARGET_STEP_UNRESOLVED/blocking。
            无法明确归类到 subject、action 或 decision 的辅助信息不得丢弃或强塞入核心字段，应保留到 context[]；role 可用 auxiliary 或 unknown，或用准确的上下文语义名称。
            不要修改或润色原文，不要虚构缺失步骤或关系。一个源行可以拆成零到多个 Logical Step；一个 Logical Step 可以引用多个单元格。
            不要输出 Canonical Fault Flow、最终 XML、isolationStep、yesNoAnswer、listOfChoices 或 isolationProcedureEnd。
            """;
}
