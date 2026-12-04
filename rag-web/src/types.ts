/** 与后端约定一致的类型定义 */

/** 统一响应体 */
export interface Result<T> {
  code: number;
  message: string;
  data: T;
}

/** 当前登录用户 */
export interface UserInfo {
  id: number;
  username: string;
  nickname: string;
  role: 'ADMIN' | 'USER';
  mustChangePassword: boolean;
}

/** 知识库 */
export interface KnowledgeBase {
  id: number;
  /** 所有者：null 表示管理员创建的共享库 */
  ownerId?: number | null;
  /** 所有者用户名（共享库为空） */
  ownerName?: string | null;
  name: string;
  description: string;
  status: 'DRAFT' | 'PUBLISHED' | 'DISABLED';
  vectorTopK: number;
  bm25TopK: number;
  rerankTopN: number;
  scoreThreshold: number;
  indexVersion: number;
  documentCount: number;
  updatedAt: string;
}

/** 会话 */
export interface Conversation {
  id: number;
  title: string;
  knowledgeBaseId: number;
  knowledgeBaseName: string;
  archived: boolean;
  updatedAt: string;
}

/** 引用片段 */
export interface Citation {
  refIndex: number;
  chunkId: string;
  documentId: number | null;
  documentName: string | null;
  pageNo: number | null;
  section: string | null;
  snippet: string | null;
  cited: boolean;
}

/** 消息 */
export interface ChatMessage {
  id: number;
  role: 'USER' | 'ASSISTANT';
  content: string;
  status: 'COMPLETED' | 'PARTIAL' | 'FAILED';
  createdAt: string;
  citations?: Citation[];
}

/** 文档 */
export interface KbDocument {
  id: number;
  kbId: number;
  fileName: string;
  fileType: string;
  fileSize: number;
  status: string;
  failReason: string | null;
  chunkCount: number;
  version: number;
  createdAt: string;
}

/** 文档分块 */
export interface DocumentChunk {
  chunkId: string;
  chunkIndex: number;
  pageNo: number | null;
  section: string | null;
  content: string;
}

/** 管理员视图用户 */
export interface AdminUser {
  id: number;
  username: string;
  nickname: string;
  role: string;
  status: string;
  createdAt: string;
}

/** MyBatis-Plus 分页结果 */
export interface PageResult<T> {
  records: T[];
  total: number;
  current: number;
  size: number;
}
