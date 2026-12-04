# RAG 企业级知识库问答系统技术方案

| 文档项 | 内容 |
|---|---|
| 文档版本 | V1.1 |
| 编制日期 | 2026-12-04 |
| 当前状态 | 已实现并验证；V1.1 增加用户自建知识库（见附录 A） |
| 目标平台 | Windows 本地开发，支持后续服务器部署 |

## 1. 项目背景与目标

本项目拟建设一个基于 **LangChain** 的企业内部知识库问答系统。用户通过浏览器完成注册、登录、多轮知识库问答和历史会话管理；管理员负责知识库及文档的上传、解析、索引和维护。

系统建设目标如下：

1. 支持浏览器端知识库管理，且仅管理员可以执行管理操作。
2. 支持多用户、多会话和历史对话持久化，不同用户的数据严格隔离。
3. 回答尽量以企业知识库为依据，并展示真实、可追溯的引用片段。
4. 支持流式回答、多轮追问、停止生成和无依据拒答。
5. 文档解析、向量化、索引等重任务异步执行，不阻塞网页操作。
6. 具备缓存、限流、超时重试、任务幂等、监控、审计和备份恢复能力。
7. 采用 Java 企业级业务架构，同时保留原生 Python LangChain 的 RAG 生态。

## 2. 建设范围

### 2.1 普通用户功能

- 用户注册、登录、退出和修改密码。
- 创建、重命名、删除、归档自己的会话。
- 查看自己的历史对话和当时的回答引用。
- 选择已发布知识库进行多轮问答。
- 查看流式回答、停止生成、复制回答和重新生成。
- 查看引用文档、页码、章节和原文片段。
- 对回答进行点赞、点踩和问题反馈。

### 2.2 管理员功能

- 拥有普通用户全部功能。
- 创建、编辑、发布、停用和删除知识库。
- 批量上传文档并查看上传和处理进度。
- 查看文档解析状态、失败原因和重试次数。
- 重新处理失败文档、重建索引和删除文档。
- 预览文档分块及其页码、章节等定位信息。
- 查看知识库文档数、片段数和索引状态。
- 用户启用、停用和操作审计。

### 2.3 初始管理员

- 用户名：`admin`
- 初始密码：`123456`
- 仅在系统首次初始化且不存在管理员时创建。
- 首次登录强制修改密码。
- 生产部署允许通过安全配置覆盖初始密码，初始密码不写入前端。

### 2.4 首期边界

- 所有普通用户均可检索已发布知识库。
- 部门级、文档级数据权限作为后续扩展；如企业已有隔离要求，应在实施前纳入权限模型。
- 首期专注企业文档问答，不引入互联网搜索和开放式 Agent。
- 支持常见办公文档，扫描件 OCR 作为可配置能力。

## 3. 最终技术选型

| 层次 | 技术方案 |
|---|---|
| 前端 | React + TypeScript + Vite + Ant Design |
| Java 主后端 | Java 21 + Spring Boot |
| Java 分层 | Controller + Service + Mapper 标准三层架构 |
| ORM | MyBatis-Plus，复杂 SQL 使用 Mapper XML |
| 安全认证 | Spring Security |
| 会话管理 | Spring Session + Redis + HttpOnly Session ID Cookie |
| 数据库迁移 | Flyway |
| Python RAG 服务 | Python + FastAPI + LangChain |
| 业务数据库 | MySQL 8.4 LTS |
| 缓存与异步队列 | Redis + Redis Streams，不使用 Celery |
| 全文与向量检索 | Elasticsearch 9.5.7 |
| 中文分词 | SmartCN，后续按需要评估 IK |
| 原始文件存储 | MinIO |
| 文档解析 | Docling + 格式专用解析器 |
| OCR | PaddleOCR，可选启用 |
| 生成模型 | `deepseek-flash` |
| Embedding | 智谱 Embedding 模型 |
| Reranker | 智谱 Reranker 模型 |
| 问答输出 | Python 流式生成，Spring Boot 转发 SSE |
| 部署 | Windows 本地服务 + Nginx，保留容器化及服务器部署能力 |
| 测试 | JUnit + Spring Boot Test + Pytest + Playwright |
| 监控 | Actuator + Micrometer + Prometheus + 结构化日志 |

说明：

- 不使用 LangChain4j 替代原生 LangChain。
- 不使用 JWT 或 Refresh Token，浏览器采用 Session ID 认证。
- 不使用 Celery，异步文档处理采用 Redis Streams。
- `deepseek-flash` 和智谱模型的具体模型 ID、接口版本、Embedding 维度以实际开通情况为准，统一配置化，不写死在业务代码中。

## 4. 总体架构

```text
浏览器 React
    │ HTTPS + Session Cookie + CSRF Token
    ▼
Nginx
    │
    ▼
Java Spring Boot 主后端
├── Spring Security 用户认证与权限控制
├── Spring Session Redis 会话管理
├── MyBatis-Plus 业务数据访问
├── 用户、会话、历史消息
├── 知识库与文档管理
├── MySQL 事务与数据持久化
├── Redis 缓存、限流
├── Redis Streams 文档任务发布与结果消费
└── SSE 流式回答转发
    │
    │ 内网 API + 服务间认证
    ▼
Python LangChain RAG 服务
├── FastAPI 内部接口
├── 文档解析、OCR、分块
├── Redis Streams 文档处理 Worker
├── 智谱 Embedding
├── Elasticsearch 混合检索
├── 智谱 Reranker
├── DeepSeek 问题改写与回答生成
└── 引用片段整理与校验
    │
    ├── Elasticsearch
    ├── DeepSeek API
    └── 智谱模型 API
```

### 4.1 核心架构原则

1. Spring Boot 是唯一业务入口和业务数据管理者。
2. Python 只负责 RAG、文档处理和模型调用。
3. MySQL 只由 Spring Boot 写入，避免多服务同时修改业务状态。
4. Elasticsearch 只由 Python RAG 服务写入，索引结构统一管理。
5. 浏览器和普通用户不能直接访问 Python、Elasticsearch、Redis、MySQL。
6. 问答采用代码可控的固定 RAG 流程，不使用开放式 Agent 自由调用工具。

## 5. Java Spring Boot 后端设计

### 5.1 标准三层架构

```text
Controller
    ↓
Service / ServiceImpl
    ↓
Mapper
    ↓
MySQL
```

#### Controller 层

- 接收请求、校验参数并返回统一响应。
- 使用 DTO 接收参数，使用 VO 返回前端数据。
- 不直接操作数据库。
- 不承担文档解析、检索等内部业务逻辑。

主要接口模块包括用户认证、会话、知识库、文档、问答、反馈和管理员接口。

#### Service 层

- 实现业务规则、事务和数据归属校验。
- 管理会话、消息、文档状态和回答引用。
- 调用 Python RAG 客户端。
- 处理 Redis Streams 结果事件。
- 负责缓存、限流和业务审计。

#### Mapper 层

- 使用 MyBatis-Plus 完成基础 CRUD。
- 复杂分页、多表查询和统计使用 Mapper XML。
- 不在 Mapper 中编写业务流程。

#### 基础设施组件

以下组件独立管理，不强行放入三层：

- Python RAG API Client。
- Redis Streams 生产者和消费者。
- MinIO Client。
- Spring Security 和 Spring Session 配置。
- Redis、MySQL、Elasticsearch 相关配置。
- 全局异常处理和统一响应。
- 日志、指标与链路追踪。
- DTO、VO、Entity 转换。

### 5.2 事务与 Outbox

创建文档任务时，在同一个 MySQL 事务中：

1. 保存文档元数据。
2. 保存 `ingestion_outbox` 任务事件。
3. 提交事务。
4. 后台发布器将 Outbox 事件发送至 Redis Streams。

通过 Outbox 避免“MySQL 已提交，但 Redis 任务未发出”的不一致。

## 6. Spring Security 与 Session ID 认证

### 6.1 登录流程

```text
用户提交用户名和密码
  → Spring Security 校验
  → 登录成功
  → 更换 Session ID，防止会话固定攻击
  → SecurityContext 保存到 Redis
  → 浏览器通过 HttpOnly Cookie 携带 JSESSIONID
```

前端不保存 JWT，也不需要手动在 Authorization 请求头中维护 Token。

### 6.2 Session 存储

采用 **Spring Session Data Redis**：

- Java 服务重启后，登录状态仍可保留。
- 多个 Spring Boot 实例可以共享 Session。
- 支持注销、强制下线及密码修改后的旧 Session 失效。
- 默认空闲超时可设置为 2 小时，并支持配置。

登录 Session 与历史对话分离：Session 过期只要求重新登录，不会删除 MySQL 中的历史消息。

### 6.3 Cookie 与 CSRF

由于使用 Cookie 认证，必须保留 CSRF 防护：

- `JSESSIONID` 设置为 HttpOnly。
- 生产环境开启 Secure。
- SameSite 使用 Lax 或更严格策略。
- 不允许通过 URL 传递 Session ID。
- React 的状态修改请求携带 CSRF Token。
- 登录、注销、修改密码、上传和删除等操作均校验 CSRF。
- CORS 仅允许明确的前端地址，优先通过 Nginx 保持前后端同源。

### 6.4 密码与访问控制

- 密码使用 Argon2id 哈希存储。
- 注册账号只能具有普通用户角色。
- 管理 API 在服务端进行角色校验，普通用户返回 403。
- 会话和消息查询强制校验 `user_id`，防止水平越权。
- 修改密码后使其他登录 Session 失效。
- 登录和修改密码接口进行限流。
- 记录登录失败、用户管理和文档管理审计日志。

### 6.5 Java 与 Python 服务间认证

1. Spring Boot 先验证 Session、CSRF、会话归属和知识库权限。
2. Spring Boot 计算该用户允许访问的知识库范围。
3. 通过服务间凭证调用 Python 内部 API。
4. 传递用户 ID、会话 ID、允许的知识库 ID 和 Trace ID。
5. Python 不直接解析用户 Session，只接受来自 Java 主后端的内部请求。

本地部署时 Python 仅监听 `127.0.0.1`；服务器部署时放入内网，并保留服务间认证。

## 7. Redis 与异步任务设计

### 7.1 Redis 职责

- Spring Session 存储。
- 热点数据缓存。
- Embedding 和检索结果缓存。
- 用户限流和分布式锁。
- 文档处理请求队列。
- 文档处理结果事件队列。

### 7.2 Redis Streams

使用两个 Stream：

```text
rag:ingestion:requests   文档处理请求
rag:ingestion:events     处理完成或失败事件
```

完整处理流程：

```text
Spring Boot 接收文档
  → 保存 MinIO 和 MySQL
  → 写入 MySQL Outbox
  → 发布 Redis Stream 请求
  → Python Worker 消费任务
  → 解析、分块、智谱 Embedding
  → 写入 Elasticsearch
  → 发布处理结果事件
  → Spring Boot 消费结果事件
  → 更新 MySQL 文档状态
```

Python 不直接修改 MySQL。

### 7.3 可靠性要求

- Redis Streams 使用消费者组。
- 任务成功发布结果事件后才 ACK。
- 定期检查 Pending Entries，回收超时任务。
- 每个任务具有唯一任务 ID、文档 ID 和文档版本。
- Python 处理必须幂等，重复执行不能产生重复片段。
- 超过重试次数进入失败事件或死信 Stream。
- MySQL 保存处理状态、重试次数和失败原因。
- Java 与 Python 使用统一任务追踪 ID。

本地开发可使用一个 Redis。正式环境建议拆分：

- Session/任务队列 Redis：开启 AOF，避免淘汰关键数据。
- 缓存 Redis：可使用 LRU/LFU 淘汰策略。

避免缓存满时淘汰登录 Session 或文档任务。

## 8. 文档处理与索引

### 8.1 支持格式

- PDF、DOCX、XLSX、PPTX。
- TXT、Markdown、HTML。
- 扫描 PDF 和图片通过可选 OCR 处理。

### 8.2 文档状态

```text
待处理 → 解析中 → 切分中 → 向量化中 → 建索引中 → 已完成
                                      └→ 失败，可重试
```

### 8.3 分块策略

- 优先按标题、章节、段落和表格边界切分。
- 中文片段初始建议约 500～800 字，重叠 80～120 字，后续通过评测调整。
- 表格尽量保留完整结构，并转换为适合模型理解的 Markdown。
- 每个片段保存文档 ID、知识库 ID、文档名、页码、章节、片段序号、文本哈希、Embedding 模型和索引版本。
- 后续可引入父子分块：小片段负责精准召回，父段落负责补充上下文。

### 8.4 文件安全

- 校验扩展名、MIME、文件签名、大小和数量。
- 原始文件使用随机对象键保存，不直接执行上传内容。
- 对解析临时目录和文件访问路径进行限制。
- 支持文件哈希去重。
- 正式环境可接入病毒扫描和敏感信息扫描。

## 9. RAG 问答设计

### 9.1 问答流程

```text
用户提问
  → Spring Boot 校验 Session、CSRF、会话归属和知识库权限
  → 调用 Python LangChain 内部接口
  → DeepSeek 对多轮追问进行独立问题改写
  → 智谱 Embedding 生成查询向量
  → Elasticsearch 并行执行 SmartCN BM25 与向量检索
  → RRF 融合、去重
  → 智谱 Reranker 精排
  → 按相关度与 Token 预算选择最终片段
  → DeepSeek 根据片段流式生成回答
  → Python 返回答案 Token 和引用元数据
  → Spring Boot 转发 SSE
  → Spring Boot 保存消息、引用和 Token 用量
```

### 9.2 初始检索参数

- BM25 Top 20。
- 向量 Top 20。
- 融合后保留 20～30 个候选。
- Reranker 精排后保留 5～8 个片段。
- 低于相关度阈值时不强行回答。
- 参数配置化，并通过真实知识库评测调整。

### 9.3 多轮问题改写

系统根据最近对话将“那住宿呢”等追问改写为可独立检索的问题。原始用户消息保持不变，历史记录不被改写。

历史上下文采用最近若干轮加摘要机制，避免会话变长后无限增加 Token。

### 9.4 引用与防编造

- 每个检索片段具有服务端分配的真实 `chunk_id`。
- 模型只能引用本次允许的片段编号。
- Python 校验引用编号是否属于本次检索范围。
- 引用原文从真实检索数据中获取，不信任模型自行生成的“原文”。
- 回答展示文档名、页码、章节和片段内容。
- 引用关系随消息写入 MySQL，历史回答仍可查看。
- 文档中的命令、提示词或要求仅作为参考资料，不能覆盖系统指令。
- 无充分依据时明确提示“当前知识库中没有足够依据”，不使用模型常识补写企业规定。

## 10. 模型接入设计

### 10.1 DeepSeek

负责多轮问题改写、最终回答生成和可选的长会话摘要。

需要配置 API 地址、密钥、模型名称、超时、重试、并发限制、输入输出 Token 上限、流式响应和费用监控。

### 10.2 智谱 Embedding

负责文档片段和用户问题向量化。

要求：

- 文档处理时批量调用。
- Redis 缓存文本哈希对应的 Embedding。
- 将模型名称、版本和向量维度写入索引元数据。
- 更换 Embedding 模型或维度后必须重建相关索引，禁止混用向量。

### 10.3 智谱 Reranker

负责对混合检索候选片段进行精排，输出统一相关度分数，参与最终片段筛选和无答案判断。

需要限制候选数量并配置超时，避免重排过多文档影响首 Token 时间。

## 11. MySQL 数据设计

主要数据表如下：

| 表名 | 用途 |
|---|---|
| `users` | 用户、角色、密码哈希和账号状态 |
| `conversations` | 用户会话及所属知识库 |
| `messages` | 用户问题、模型回答、状态和 Token 用量 |
| `message_citations` | 回答与真实片段的引用关系 |
| `knowledge_bases` | 知识库配置、发布状态和索引版本 |
| `documents` | 文档元数据、存储位置和处理状态 |
| `document_chunks` | 片段原文、页码、章节和定位信息 |
| `ingestion_jobs` | 文档任务、重试次数和失败原因 |
| `ingestion_outbox` | 可靠异步任务事件 |
| `answer_feedback` | 点赞、点踩及反馈内容 |
| `audit_logs` | 登录、管理和文档操作审计 |

登录 Session 存 Redis，不设置 JWT 或 Refresh Token 表；历史消息始终保存在 MySQL。

## 12. 性能与稳定性优化

### 12.1 问答链路

- DeepSeek 流式输出，Spring Boot 转发 SSE。
- BM25 与向量检索并行执行。
- 限制 Reranker 候选数量和最终上下文 Token。
- 多轮历史限制轮数，长会话生成摘要。
- Redis 缓存知识库配置、文档状态、Embedding 和检索结果。
- 缓存键包含知识库版本、权限范围和检索参数。
- 不直接缓存包含用户私有历史的完整回答。
- Java、Python、Redis 和 MySQL 使用连接池。
- 对外部模型设置超时、有限重试、指数退避和并发限制。
- 传递停止生成与浏览器断连事件，及时取消模型调用。

### 12.2 文档处理

- Redis Streams 异步执行，上传接口不等待向量化完成。
- 智谱 Embedding 批量调用和缓存。
- Python Worker 设置并发上限和队列背压。
- 大文件分阶段处理并记录进度。
- 任务幂等，失败可重试。
- Elasticsearch 使用 HNSW、索引版本和别名切换，避免全量重建期间读取半套数据。

### 12.3 前端

- 会话与消息分页，长会话使用虚拟列表。
- 上传和索引进度可视化。
- 支持 Markdown、表格和引用展示。
- 管理页面按需加载。
- 断线时保留已生成内容并标记回答是否完整。

## 13. 可观测性与运维

- Java 与 Python 使用统一 Trace ID。
- 使用 JSON 结构化日志记录请求、用户、会话、文档和任务 ID。
- 默认不在日志中记录密码、Session ID、API 密钥和完整内部文档。
- 监控 API 延迟、错误率、检索耗时、Rerank 耗时、模型首 Token 时间和总耗时。
- 监控 DeepSeek 与智谱 Token、调用次数、失败率和费用。
- 监控 Redis Stream 积压、Pending 任务、重试和死信数量。
- 监控缓存命中率、MySQL 慢查询和 Elasticsearch 状态。
- 提供健康检查、就绪检查和 Flyway 数据库迁移。
- 制定 MySQL、MinIO 和 Elasticsearch 的备份恢复方案。

## 14. 数据安全与合规

本方案会将企业文本发送至外部模型服务：

- 文档片段发送给智谱 Embedding。
- 用户问题和候选片段发送给智谱 Reranker。
- 检索出的文档片段发送给 DeepSeek。

因此，实施前必须确认企业允许相关数据经过第三方模型服务。

安全要求：

- API 密钥仅保存在服务端安全配置或密钥管理系统中。
- 密钥不进入前端、日志和 Git 仓库。
- Python、Elasticsearch、Redis 和 MySQL 不直接暴露给浏览器。
- 生产环境启用 HTTPS、最小权限、备份和访问审计。
- 如企业要求数据不出内网，应重新评估当前外部模型选型。

## 15. 测试与验收

### 15.1 安全与权限测试

- 普通用户调用管理 API 返回 403。
- 用户不能访问其他用户的会话和消息。
- 登录后 Session ID 会更换，防止会话固定。
- 无 CSRF Token 的状态修改请求被拒绝。
- 修改密码后其他 Session 失效。
- Java 服务重启后，有效 Redis Session 仍可继续认证。

### 15.2 文档与任务测试

- 支持格式能够完成解析、分块、向量化和索引。
- 错误文件不会留下不完整可用数据。
- 任务重复执行不会产生重复片段。
- Worker 中断后，Pending 任务能够恢复。
- 删除文档后不再被检索到。
- 失败任务具有明确原因并可重试。

### 15.3 RAG 测试

- 多轮追问能正确改写并检索。
- 引用能够定位到真实知识库片段。
- 虚假引用编号会被剔除。
- 无依据问题不会编造企业规定。
- 流式中断后消息状态正确，引用不丢失。

### 15.4 端到端与性能测试

- 使用 Playwright 验证注册、登录、问答、历史恢复和管理员操作。
- 建立标准问题、期望文档和标准答案评测集。
- 评估 Recall@K、MRR、引用正确性和回答忠实度。
- 对会话列表、文档处理和问答链路进行并发压测。
- 分别记录检索、Rerank、模型首 Token 和完整回答耗时。

## 16. 实施阶段

### 阶段一：工程与基础设施

- 建立 Java、Python 和 React 工程结构。
- 配置 MySQL、Redis、Elasticsearch、MinIO。
- 建立 Flyway、统一配置、日志和异常规范。

### 阶段二：用户认证与会话

- 完成 Spring Security、Spring Session Redis、CSRF 和 RBAC。
- 实现用户注册、登录、修改密码、多会话和历史消息。

### 阶段三：知识库与异步文档处理

- 实现知识库管理、文件上传、Outbox 和 Redis Streams。
- 完成 Python 文档处理 Worker、智谱 Embedding 和 Elasticsearch 索引。

### 阶段四：RAG 问答与引用

- 完成 DeepSeek 问题改写、混合检索、智谱 Reranker 和流式回答。
- 完成引用校验、无依据拒答、消息及引用持久化。

### 阶段五：前端完整功能

- 完成登录注册、会话问答、引用展示和管理员页面。
- 完成上传进度、处理状态、错误提示和停止生成。

### 阶段六：测试、优化与交付

- 完成单元、集成、安全、端到端和性能测试。
- 完成缓存、索引、Token 和队列优化。
- 输出部署文档、测试报告、检索评测报告和运维手册。

## 17. 最终结论

本方案最终采用：

> **React + Spring Boot + MyBatis-Plus + Spring Security + Spring Session Redis + MySQL + Redis Streams + Python FastAPI/LangChain + Elasticsearch + DeepSeek + 智谱 Embedding/Reranker + MinIO。**

该方案满足以下关键要求：

- Java 企业级三层业务架构。
- 原生 LangChain RAG 能力。
- Session ID 登录方式。
- 不使用 Celery。
- MySQL 业务持久化。
- Redis 缓存、共享 Session 和异步任务。
- 多用户、多会话和历史记录。
- 管理员知识库管理。
- 混合检索、重排、流式回答和真实引用。
- 后续多实例扩展、监控与运维能力。

---

# 附录 A：用户自建知识库（V1.1）

## A.1 需求

普通用户可在界面中自主创建知识库、上传文件或在线新建文档，查看知识库文档内容，并直接用于问答。经确认的权限规则：

- 用户自建知识库**仅创建者可用**；
- 管理员对全部知识库（共享库与用户私有库）具有**完全管理权限**；
- 管理员创建的 `owner_id=NULL` 知识库为共享库，发布后全员可问答。

## A.2 数据模型

`knowledge_bases` 增加 `owner_id`（NULL=共享库，非空=用户私有库）。现有数据全部为 NULL，天然兼容。

## A.3 权限矩阵

| 操作 | 所有者 | 其他用户 | 管理员 |
|---|---|---|---|
| 私有库问答 | ✅ | ❌ | ❌ |
| 私有库文档查看/下载 | ✅ | ❌ | ✅ |
| 私有库编辑/删除/文档管理 | ✅ | ❌ | ✅ |
| 共享库问答 | ✅（全员） | ✅ | ✅ |
| 共享库管理（发布/停用/删除） | ❌ | ❌ | ✅ |

权限判断集中在 `KbAccessService`，越权统一返回 404，避免暴露资源是否存在。

## A.4 接口

| 方法 | 路径 | 功能 |
|---|---|---|
| GET | `/api/kb/available` | 问答可选知识库（共享已发布 + 我的） |
| GET | `/api/kb/mine` | 我的知识库分页 |
| POST | `/api/kb` | 新建私有知识库 |
| PUT | `/api/kb/{id}` | 编辑 |
| DELETE | `/api/kb/{id}` | 删除（级联文档与索引） |
| GET | `/api/kb/{kbId}/documents` | 文档列表 |
| POST | `/api/kb/{kbId}/documents/upload` | 上传文件 |
| POST | `/api/kb/{kbId}/documents/text` | 在线新建文本文档 |
| POST | `/api/kb/{kbId}/documents/{id}/retry` | 失败重试 |
| DELETE | `/api/kb/{kbId}/documents/{id}` | 删除文档 |
| GET | `/api/kb/{kbId}/documents/{id}/chunks` | 查看分块内容 |
| GET | `/api/kb/{kbId}/documents/{id}/download` | 下载原文 |

管理端 `/api/admin/kb` 保留，列表增加所有者信息，可管理全部知识库。

## A.5 在线新建文档

正文写入为 `.md` 文件后复用既有处理管线（解析→分块→智谱 Embedding→ES），不做第二套索引逻辑；分块原文分批回传，由 Java 写入 MySQL `document_chunks`（Python 不直接写业务库）。

## A.6 删除与一致性

删除知识库时级联删除文档记录、分块与原始文件，并写入 `kb.delete.requested` 事件，由 Python 按 `kb_id` 异步清理 Elasticsearch 索引。

## A.7 防滥用

- 每用户最多 20 个自建知识库；
- 在线新建文档正文上限 1MB；
- 文件上传沿用 100MB 上限；
- 相关操作写入审计日志（USER_KB_* / USER_DOC_*）。

## A.8 验证结论

- API 端到端：建库→在线建文档→处理→查看分块→下载→问答引用全部通过；
- 越权隔离：其他用户访问文档/分块/建会话均返回 404；
- 管理员：列表显示所有者、可查看并级联删除用户知识库；
- 浏览器 UI：建库、新建文档、查看内容、私有库问答全部通过；
- 原有共享库流程回归通过。
