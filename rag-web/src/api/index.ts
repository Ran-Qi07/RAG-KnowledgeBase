/**
 * 后端 API 集中定义。
 */
import client from './client';
import type {
  AdminUser, ChatMessage, Conversation, DocumentChunk, KbDocument,
  KnowledgeBase, PageResult, Result, UserInfo,
} from '../types';

// ---------------- 认证 ----------------

/** 登录前先取一次 CSRF Cookie */
export const fetchCsrf = () => client.get<Result<string>>('/auth/csrf');

export const login = (username: string, password: string) =>
  client.post<Result<UserInfo>>('/auth/login', { username, password });

export const register = (username: string, password: string, nickname?: string) =>
  client.post<Result<UserInfo>>('/auth/register', { username, password, nickname });

export const logout = () => client.post<Result<void>>('/auth/logout');

export const fetchMe = () => client.get<Result<UserInfo>>('/auth/me');

export const changePassword = (oldPassword: string, newPassword: string) =>
  client.post<Result<void>>('/auth/password', { oldPassword, newPassword });

// ---------------- 知识库（用户端） ----------------

export const fetchPublishedKbs = () =>
  client.get<Result<KnowledgeBase[]>>('/kb/published');

// ---------------- 知识库（用户自助） ----------------

/** 问答可选知识库：共享已发布 + 我的 */
export const fetchAvailableKbs = () =>
  client.get<Result<KnowledgeBase[]>>('/kb/available');

/** 我的知识库分页 */
export const fetchMyKbs = (page = 1, keyword?: string, size = 10) =>
  client.get<Result<PageResult<KnowledgeBase>>>('/kb/mine', { params: { page, keyword, size } });

export const createMyKb = (data: Partial<KnowledgeBase>) =>
  client.post<Result<KnowledgeBase>>('/kb', data);

export const updateMyKb = (id: number, data: Partial<KnowledgeBase>) =>
  client.put<Result<void>>(`/kb/${id}`, data);

export const deleteMyKb = (id: number) =>
  client.delete<Result<void>>(`/kb/${id}`);

// ---------------- 会话 ----------------

export const fetchConversations = () =>
  client.get<Result<PageResult<Conversation>>>('/conversations', { params: { size: 100 } });

export const createConversation = (knowledgeBaseId: number, title?: string) =>
  client.post<Result<Conversation>>('/conversations', { knowledgeBaseId, title });

export const renameConversation = (id: number, title: string) =>
  client.put<Result<void>>(`/conversations/${id}/title`, { title });

export const deleteConversation = (id: number) =>
  client.delete<Result<void>>(`/conversations/${id}`);

export const fetchMessages = (conversationId: number) =>
  client.get<Result<ChatMessage[]>>(`/conversations/${conversationId}/messages`);

// ---------------- 反馈 ----------------

export const submitFeedback = (messageId: number, score: 1 | -1, comment?: string) =>
  client.post<Result<void>>('/feedback', { messageId, score, comment });

// ---------------- 管理端：知识库 ----------------

export const adminFetchKbs = (page = 1, keyword?: string) =>
  client.get<Result<PageResult<KnowledgeBase>>>('/admin/kb', { params: { page, keyword } });

export const adminCreateKb = (data: Partial<KnowledgeBase>) =>
  client.post<Result<KnowledgeBase>>('/admin/kb', data);

export const adminUpdateKb = (id: number, data: Partial<KnowledgeBase>) =>
  client.put<Result<void>>(`/admin/kb/${id}`, data);

export const adminChangeKbStatus = (id: number, status: string) =>
  client.put<Result<void>>(`/admin/kb/${id}/status`, null, { params: { status } });

export const adminDeleteKb = (id: number) =>
  client.delete<Result<void>>(`/admin/kb/${id}`);

// ---------------- 文档管理（用户端与管理端共用，权限由后端判定） ----------------

export const uploadKbDocuments = (kbId: number, files: File[]) => {
  const form = new FormData();
  files.forEach((f) => form.append('files', f));
  return client.post<Result<{ accepted: KbDocument[]; skipped: { fileName: string; reason: string }[] }>>(
    `/kb/${kbId}/documents/upload`, form,
    { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 300000 });
};

export const fetchKbDocuments = (kbId: number, page = 1) =>
  client.get<Result<PageResult<KbDocument>>>(`/kb/${kbId}/documents`, { params: { page } });

/** 在线新建文本文档 */
export const createTextDocument = (kbId: number, title: string, content: string) =>
  client.post<Result<KbDocument>>(`/kb/${kbId}/documents/text`, { title, content });

export const retryKbDocument = (kbId: number, docId: number) =>
  client.post<Result<void>>(`/kb/${kbId}/documents/${docId}/retry`);

export const deleteKbDocument = (kbId: number, docId: number) =>
  client.delete<Result<void>>(`/kb/${kbId}/documents/${docId}`);

export const fetchDocumentChunks = (kbId: number, docId: number) =>
  client.get<Result<DocumentChunk[]>>(`/kb/${kbId}/documents/${docId}/chunks`);

/** 原文下载地址（GET，浏览器直接打开，自动携带 Session Cookie） */
export const documentDownloadUrl = (kbId: number, docId: number) =>
  `/api/kb/${kbId}/documents/${docId}/download`;

// ---------------- 管理端：用户 ----------------

export const adminFetchUsers = (page = 1, keyword?: string) =>
  client.get<Result<PageResult<AdminUser>>>('/admin/users', { params: { page, keyword } });

export const adminChangeUserStatus = (id: number, status: string) =>
  client.put<Result<void>>(`/admin/users/${id}/status`, null, { params: { status } });

export const adminResetUserPassword = (id: number) =>
  client.post<Result<string>>(`/admin/users/${id}/reset-password`);
