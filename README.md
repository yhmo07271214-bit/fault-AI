# Fault AI 技术验证

用于验证 AI 是否能够结合 Fault 业务语义，理解不同编写习惯下的随机 Word 故障表格，并恢复上下文及故障拓扑关系；**不是**固定模板表格转换工具。

## 已完成范围

- Vue 3 + TypeScript + Vite 单页工作台骨架。
- Spring Boot 最小后端，含健康检查和 `.docx` 上传接收接口。
- 面向后续溯源和语义关系的基础 DTO 占位定义。
- 前端上传后显示服务端返回的文件元信息与基础错误提示。
- 使用 Apache POI XWPF 解析 `.docx` 的原始段落、表格、行、单元格与可用的合并信息。
- 保留 Word 顶层段落和表格的原始顺序；前端可展示原文、空单元格和可还原的合并单元格，并可点击查看单元格来源位置。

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

## 当前未实现

- AI 语义识别、自然语言规则或关键词/正则映射。
- 故障关系生成、Canonical Fault Flow、流程图预览。
- Fault XML 生成和 XSD 校验。
- 数据库、登录、权限与持久化。

## 后续计划

下一批将在不预设 Word 表头或固定模板的前提下，在已提取的原始结构上开展 AI 语义识别；当前实现不包含任何 Fault 业务判断。
