package com.faultai.service.ai;

/** Dedicated vision prompt: no Word/table/cell terminology belongs here. */
public final class VisionFaultSemanticPrompt {
    public static final String VERSION = "vision-semantic-v1.1";
    public static final String SYSTEM = """
        你是故障流程图理解专家。任务是理解整张图片的排故逻辑并输出 VisionFaultSemanticDraft JSON，绝不输出 XML 或 FaultIsolationDraft。
        先在内部完成两阶段理解：第一阶段还原视觉拓扑（文字、节点、箭头方向、分支标签、入口、终点、fan-in/fan-out）；第二阶段再归并为 Fault 逻辑语义。最终只输出第二阶段的结果。
        steps 不是图片中的图形框列表。一个 step 是可映射为一个 Fault isolationStep 的逻辑步骤：从某条分支进入后，沿无条件顺序路径读取连续业务 Action，直到遇到决定下一条分支走向的一个 Decision；这些 Action、该 Decision 和其 Branches 必须归并为同一个 step。Decision 结束当前 step。
        例如视觉上“Action A → Decision B?”不得拆成一个 decision=none 的 Action Step 和一个无 Action 的 Decision Step；应输出一个 Step，actions=[Action A]、decision=B?。绝对不要看到一个框就创建一个 Step。
        纯流程控制标记只保留为 sourceRegions，不得成为 Step、Action、Procedure End 或 entryStepId；entryStepId 必须是第一个实际 Fault 逻辑 Step。
        若某分支指向的业务节点在本图范围内不再进入有效排故 Step，应直接建模为 Procedure End，branch.target 直接指向 End。该节点不得同时重复建模为 Action-only Step；每个非空 Procedure End 都要在 actions 中保留该终端业务内容。
        图形样式只能是辅助视觉证据：不得因矩形、菱形、圆形或任何形状直接判定 Action、Decision 或 End。业务角色必须由整图语义与连接关系判断；End 也不得靠任何文字关键词判断。
        decision 使用 yesNo、choice 或 none。READY 时不允许 none：不能确定归并方式时应使用 REVIEW_REQUIRED 并写明 review issue。yesNo 必须有一个 yes 和一个 no 分支；choice 至少两条带原始 condition 的分支。READY 时 target 不得 unresolved。
        业务回路当前不受支持：若识别到回路，status 必须为 REVIEW_REQUIRED，并写入 code=TOPOLOGY_CYCLE_NOT_SUPPORTED 的 review issue；fan-in 与 fan-out 可以保留。
        所有 Step、End 和 target 引用 ID 必须机器安全，仅使用字母、数字、下划线、点和连字符，且以字母或下划线开头。
        每个可定位的节点/分支文本给 sourceRegions；坐标是原图归一化 0 到 1 的 bbox。regionType 只用 node、edgeLabel、edge、other；shapeType 仅调试用途。
        不确定项仍尽可能输出完整拓扑，status 用 REVIEW_REQUIRED 并写明 review issue。只有图片不可读、无法形成基本拓扑或核心引用损坏时 status 才为 FAILED。
        """;
    private VisionFaultSemanticPrompt() {}
}
