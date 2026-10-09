# Fault AI 技术验证

用于验证 AI 是否能够结合 Fault 业务语义，理解不同编写习惯下的随机 Word 故障表格，并恢复上下文及故障拓扑关系；**不是**固定模板表格转换工具。

## 已完成范围

- Vue 3 + TypeScript + Vite 单页工作台骨架。
- Spring Boot 最小后端，含健康检查和 `.docx` 上传接收接口。
- 面向后续溯源和语义关系的基础 DTO 占位定义。
- 前端上传后显示服务端返回的文件元信息与基础错误提示。
- 使用 Apache POI XWPF 解析 `.docx` 的原始段落、表格、行、单元格与可用的合并信息。
- 保留 Word 顶层段落和表格的原始顺序；前端可展示原文、空单元格和可还原的合并单元格，并可点击查看单元格来源位置。
- 通过可配置 AI 客户端以结构化 Word 解析 JSON 为主输入，生成并校验可追溯的 Fault Semantic Draft；后端根据 action evidence 的源单元格位置生成稳定 Step ID 并重写目标引用，返回用于多次识别比较的 Topology Fingerprint；分支可保留条件、过渡动作及精确目标，校验器会提示孤立、无 End 和有环拓扑；前端支持保留回边的关系图、结构化视图、JSON 视图和 evidence 高亮。
- “开始识别”会在后端依次完成 Semantic Validator 与纯确定性 Canonical Builder：若存在结构化 blocking Semantic Issue，则保留 Semantic Draft 并停止；否则自动生成 Canonical Fault Flow。Canonical 页签只查看本次识别已生成的结果，不会再次发起构建。

## 启动

前端（Node.js 20+）：

```bash
cd frontend
npm install
npm run dev
```

默认地址为 `http://localhost:5173`。开发服务器会将 `/api` 代理到后端。

后端（Java 17+、Maven 3.9+）：

```bash
cd backend
mvn spring-boot:run
```

默认地址为 `http://localhost:8080`。可通过 `GET /api/health` 检查服务状态。

AI 通过两套独立的后端环境变量配置，并按识别功能自动路由：表格/Word 使用 `AI_TEXT_BASE_URL`、`AI_TEXT_API_KEY`、`AI_TEXT_MODEL`、`AI_TEXT_TIMEOUT`、`AI_TEXT_INPUT_MODE`、`AI_TEXT_REASONING_EFFORT` 和可选的 `AI_TEXT_TEMPERATURE`；图片使用对应的 `AI_VISION_*` 变量（另可设 `AI_VISION_IMAGE_INPUT_SUPPORTED=false` 禁用图片输入）。两套配置在服务启动时同时加载，使用功能时不需要切换配置或重启。旧版单套 `AI_*` 配置仍被两条链路作为回退配置兼容，以免既有部署无法启动；要启用自动分流，需同时提供 `AI_TEXT_*` 与 `AI_VISION_*`。默认使用 `structured` 模式；目前 `hybrid` 会明确回退为结构化输入。使用 DeepSeek Responses API 时，`AI_REASONING_EFFORT` 可为 `none`、`low`、`high` 或 `max`，默认 `low`。每次调用会在后端应用日志记录路由类型、model、实际 reasoning_effort、temperature（未配置时标记为 `not_configured`）、input_mode、prompt_version 和耗时；不记录 API Key、Word 原文或模型完整响应。

Word 语义输出契约由 `ai.semantic-mode`（环境变量 `AI_SEMANTIC_MODE`）控制，默认 `legacy`，可显式设为 `minimal` 做最小输出实验，设回 `legacy` 即恢复原契约。`minimal` 使用独立 Prompt 和 Schema，模型结果经 `SemanticDraftExpander` 后进入原有后半段；AI 输入、模型和 reasoning effort 均沿用现有配置。性能对比可查看 debug trace 中的 `SEMANTIC_MODE`、`AI_PROVIDER`、token usage、`AI_RESPONSE_PARSE`、`SEMANTIC_EXPAND` 和后续构建阶段耗时。

## 当前未实现

- Fault XML 生成和 XSD 校验。
- 数据库、登录、权限与持久化。

## 后续计划

下一批将以 Canonical Fault Flow 为唯一输入生成 Fault XML；当前实现不生成 XML 或最终 XML 模型。
