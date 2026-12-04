# RAG 企业级知识库问答系统

基于 **Java Spring Boot + Python LangChain** 的企业内部文档问答系统。
用户通过浏览器注册登录、多会话问答并查看真实引用；管理员可管理知识库与文档。

详细设计见 [RAG企业级知识库问答系统技术方案.md](./RAG企业级知识库问答系统技术方案.md)。

---

## 1. 项目结构

```text
D:\RAG项目\
├── rag-backend\   Java 21 + Spring Boot 主后端（业务、权限、会话、任务调度、SSE 转发）
├── rag-ai\        Python + FastAPI + LangChain（文档处理、检索、重排、模型调用）
├── rag-web\       React + TypeScript + Ant Design 前端
├── test-data\     E2E 测试脚本与测试文档（非业务代码）
└── README.md
```

## 2. 技术栈

| 模块 | 技术 |
|---|---|
| 主后端 | Java 21、Spring Boot 3.5、Spring Security、Spring Session Redis、MyBatis-Plus、Flyway |
| 业务数据库 | MySQL（库名 `rag_db`，启动时自动建表） |
| 缓存/队列 | Redis（Session、缓存、Redis Streams 任务队列） |
| AI 服务 | Python 3.14、FastAPI、LangChain、DeepSeek、智谱 Embedding/Reranker |
| 检索 | Elasticsearch 9.5.7（SmartCN 中文分词 + HNSW 向量检索 + RRF 混合检索） |
| 前端 | React 18、TypeScript、Vite、Ant Design 5 |
| 文件存储 | 本地磁盘（`rag-backend/data/files`），预留 MinIO 扩展 |

## 3. 启动步骤

### 3.1 前置服务（本机已配置）

| 服务 | 启动方式 | 地址 |
|---|---|---|
| MySQL | Windows 服务 | `127.0.0.1:3306` |
| Redis | `Get-Service Redis \| Start-Service`（管理员） | `127.0.0.1:6379` |
| Elasticsearch | `Get-Service elasticsearch-service-x64 \| Start-Service`（管理员） | `https://127.0.0.1:9200` |

### 3.2 一键启动（推荐）

双击或在命令行执行：

```bat
D:\RAG项目\start-all.cmd
```

会分别打开后端、AI、前端三个窗口。也可以按下面的步骤手动启动。

### 3.3 启动 Java 主后端（端口 8080）

```bat
cd D:\RAG项目\rag-backend
mvn spring-boot:run
```

首次启动自动完成：Flyway 建表、创建初始管理员 `admin/123456`。

### 3.4 启动 Python AI 服务（端口 8000）

```bat
cd D:\RAG项目\rag-ai
.venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

### 3.5 启动前端（端口 5173）

```bat
cd D:\RAG项目\rag-web
npm run dev
```

**浏览器访问：http://localhost:5173**

## 4. 默认账号

| 账号 | 密码 | 说明 |
|---|---|---|
| `admin` | `123456` | 管理员，首次登录强制修改密码 |

普通用户在登录页自行注册，只能问答，不能进入管理后台。

## 5. 配置位置

| 配置 | 文件 | 说明 |
|---|---|---|
| MySQL 账号密码 | `rag-backend/src/main/resources/application.yml` | 支持环境变量覆盖 |
| DeepSeek / 智谱 Key | `rag-ai/.env` | 含密钥，已加入 .gitignore，**禁止提交** |
| Elasticsearch 凭据 | `rag-ai/.env` 与 `D:\ElasticsearchTools\` | rag_app 受限账号 |
| 检索参数 | 知识库管理页按库配置；默认值在 `application.yml` | 向量 20 / BM25 20 / 精排 8 |

> 服务间认证令牌 `RAG_INTERNAL_TOKEN` / `INTERNAL_TOKEN` 两边必须一致，生产环境务必修改。

## 6. 功能清单

- 注册、登录、退出、修改密码（Argon2id 哈希；Session 存 Redis；CSRF 防护）
- 多用户、多会话、历史消息与引用快照永久保存
- **用户自助知识库**：普通用户可在「我的知识库」新建/编辑/删除自己的知识库，
  上传文件或在线输入正文新建文档，查看文档分块内容、下载原文，并直接用于问答
  （私有库仅创建者可用；管理员可完全管理）
- 管理员：知识库增删改、发布/停用（共享库）；文档批量上传、处理进度、失败重试、
  删除、分块预览；用户启停与重置密码
- 提问 → 多轮改写 → 混合检索（BM25+向量）→ RRF → 智谱精排 → DeepSeek 流式回答
- 回答带 `[n]` 引用编号，前端展示文档名/页码/章节/原文片段；无依据时明确拒答
- 异步文档处理：MySQL Outbox + Redis Streams，任务不丢、失败可重试
- 回答反馈（赞/踩）、操作审计

## 7. 验证方式

### 自动端到端测试（需三个服务已启动）

```bat
cd D:\RAG项目\test-data
D:\RAG项目\rag-ai\.venv\Scripts\python.exe -I e2e_test.py        :: 共享库全链路
D:\RAG项目\rag-ai\.venv\Scripts\python.exe -I e2e_user_kb.py     :: 用户自建库 + 越权隔离
```

浏览器 UI 测试（Playwright + 系统 Edge）：

```bat
cd D:\RAG项目\test-data\ui
node ui_smoke.mjs      :: 登录/问答/引用/历史恢复
node ui_user_kb.mjs    :: 界面建库/新建文档/查看内容/私有库问答
```

### 手工验证

1. 浏览器打开 http://localhost:5173，用 `admin/123456` 登录并修改密码；
2. 管理后台 → 新建知识库 → 上传 `test-data\差旅管理制度.txt` → 等待状态"已完成" → 发布；
3. 返回问答页新建会话 → 提问"一线城市出差住宿标准是多少？"；
4. 检查回答中包含 `[1]` 引用，并展开"参考来源"查看文档页码与原文。

用户自助知识库验证：

1. 注册并登录普通用户 → 顶栏「我的知识库」→ 新建知识库；
2. 进入「文档管理」→ 上传文件，或点「新建文档」输入标题+正文；
3. 等待状态"已完成" → 点「查看」浏览分块内容，点「下载」获取原文；
4. 返回问答 → 新建会话时选择自己的知识库 → 提问并查看引用。

## 8. 常见问题

- **问答报"RAG 服务不可用"**：检查 8000 端口与 `rag-ai/.env` 中 Key。
- **文档一直是 PENDING**：检查 Redis 是否运行、AI 服务消费日志是否报错。
- **请求返回 403**：CSRF Token 失效，刷新页面（前端会自动重新获取）。
- **修改 API Key 后**：重启 AI 服务；更换 Embedding 模型或维度后必须清空 `rag-chunks` 索引重建。
- **早期文档点"查看"为空**：分块回写 MySQL 的功能是后加的，修复前入库的文档没有分块记录（问答不受影响）。
  重新上传该文档即可；后续可增加"重建索引"按钮统一处理。
