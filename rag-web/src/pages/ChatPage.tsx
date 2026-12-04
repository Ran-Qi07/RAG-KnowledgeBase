/**
 * 问答主页面。
 * 布局：左侧会话列表，右侧消息区 + 输入框。
 * 流式问答：fetch POST + ReadableStream 手动解析 SSE（EventSource 不支持 POST）。
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import {
  Alert, Button, Collapse, Dropdown, Empty, Form, Input, List, message, Modal,
  Popconfirm, Select, Space, Spin, Tag, Typography,
} from 'antd';
import {
  DeleteOutlined, DislikeOutlined, EditOutlined, FolderOpenOutlined, LikeOutlined,
  LogoutOutlined, PlusOutlined, SendOutlined, SettingOutlined, StopOutlined, UserOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import {
  changePassword, createConversation, deleteConversation, fetchAvailableKbs,
  fetchConversations, fetchMessages, renameConversation, submitFeedback,
} from '../api';
import { csrfHeader } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import type { ChatMessage, Citation, Conversation, KnowledgeBase } from '../types';

const { Text, Paragraph } = Typography;

export default function ChatPage() {
  const { user, logout, refresh } = useAuth();
  const navigate = useNavigate();

  // ---------- 状态 ----------
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeId, setActiveId] = useState<number | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [kbs, setKbs] = useState<KnowledgeBase[]>([]);
  const [input, setInput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [newModalOpen, setNewModalOpen] = useState(false);
  const [pwdModalOpen, setPwdModalOpen] = useState(false);
  const abortRef = useRef<AbortController | null>(null);
  const listEndRef = useRef<HTMLDivElement>(null);

  // ---------- 数据加载 ----------
  const loadConversations = useCallback(async () => {
    const res = await fetchConversations();
    setConversations(res.data.data.records);
  }, []);

  const loadMessages = useCallback(async (conversationId: number) => {
    const res = await fetchMessages(conversationId);
    setMessages(res.data.data);
  }, []);

  useEffect(() => {
    loadConversations();
    fetchAvailableKbs().then((res) => setKbs(res.data.data));
  }, [loadConversations]);

  // 加载会话列表后自动选中最近一次会话，实现"重新登录即可找回历史对话"
  useEffect(() => {
    if (!activeId && conversations.length > 0) {
      setActiveId(conversations[0].id);
    }
  }, [conversations, activeId]);

  useEffect(() => {
    if (activeId) loadMessages(activeId);
  }, [activeId, loadMessages]);

  // 新消息滚动到底部
  useEffect(() => {
    listEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages]);

  // 初始管理员强制改密
  useEffect(() => {
    if (user?.mustChangePassword) setPwdModalOpen(true);
  }, [user]);

  // ---------- 会话操作 ----------
  const handleCreateConversation = async (kbId: number) => {
    const res = await createConversation(kbId);
    setNewModalOpen(false);
    await loadConversations();
    setActiveId(res.data.data.id);
  };

  const handleRename = (conv: Conversation) => {
    let title = conv.title;
    Modal.confirm({
      title: '重命名会话',
      content: <Input defaultValue={conv.title} onChange={(e) => { title = e.target.value; }} />,
      onOk: async () => {
        await renameConversation(conv.id, title);
        loadConversations();
      },
    });
  };

  const handleDelete = async (id: number) => {
    await deleteConversation(id);
    if (activeId === id) {
      setActiveId(null);
      setMessages([]);
    }
    loadConversations();
  };

  // ---------- 流式问答（核心） ----------
  const handleSend = async () => {
    const question = input.trim();
    if (!question || !activeId || streaming) return;
    setInput('');
    setStreaming(true);

    // 乐观渲染：先插入用户消息与空的助手消息
    const tempUser: ChatMessage = {
      id: Date.now(), role: 'USER', content: question, status: 'COMPLETED', createdAt: '',
    };
    const tempAssistant: ChatMessage = {
      id: Date.now() + 1, role: 'ASSISTANT', content: '', status: 'COMPLETED', createdAt: '',
    };
    setMessages((prev) => [...prev, tempUser, tempAssistant]);

    const controller = new AbortController();
    abortRef.current = controller;

    try {
      const response = await fetch('/api/chat/stream', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json', ...csrfHeader() },
        body: JSON.stringify({ conversationId: activeId, question }),
        signal: controller.signal,
      });

      if (!response.ok || !response.body) {
        const err = await response.json().catch(() => null);
        throw new Error(err?.message || `请求失败(${response.status})`);
      }

      // 逐行解析 SSE：data: {...}\n\n
      const reader = response.body.getReader();
      const decoder = new TextDecoder('utf-8');
      let buffer = '';

      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });

        const lines = buffer.split('\n');
        buffer = lines.pop() || '';
        for (const line of lines) {
          if (!line.startsWith('data:')) continue;
          const payload = line.slice(5).trim();
          if (!payload) continue;
          try {
            handleSseEvent(JSON.parse(payload), tempAssistant.id);
          } catch { /* 忽略无法解析的行 */ }
        }
      }
    } catch (e) {
      if ((e as Error).name === 'AbortError') {
        message.info('已停止生成');
      } else {
        message.error((e as Error).message);
        setMessages((prev) => prev.map((m) =>
          m.id === tempAssistant.id ? { ...m, content: m.content || '回答生成失败', status: 'FAILED' } : m));
      }
    } finally {
      setStreaming(false);
      abortRef.current = null;
      // 流结束后从服务器刷新一次，拿到真实消息 ID 与引用
      if (activeId) loadMessages(activeId);
      loadConversations();
    }
  };

  /** 处理单个 SSE 事件（Java 后端把 JSON 事件放在 data 里，事件名在 JSON 外的 SSE name 中，
   *  这里兼容两种：优先按 Spring SseEmitter 的 event 行解析不到时按内容判断） */
  const handleSseEvent = (data: Record<string, unknown>, assistantId: number) => {
    // Spring SseEmitter 的 data 是对象 JSON；事件名不随 data 传递，按字段判断类型
    if (typeof data.content === 'string' && !('messageId' in data)) {
      // token 事件：追加文本
      setMessages((prev) => prev.map((m) =>
        m.id === assistantId ? { ...m, content: m.content + data.content } : m));
    } else if (Array.isArray(data)) {
      // citations 事件（data 本身是数组时）
      setMessages((prev) => prev.map((m) =>
        m.id === assistantId ? { ...m, citations: data as unknown as Citation[] } : m));
    } else if ('messageId' in data) {
      // done 事件
      setMessages((prev) => prev.map((m) =>
        m.id === assistantId
          ? { ...m, id: data.messageId as number, status: (data.status as ChatMessage['status']) || 'COMPLETED' }
          : m));
    } else if ('message' in data) {
      // error 事件
      setMessages((prev) => prev.map((m) =>
        m.id === assistantId
          ? { ...m, content: m.content || String(data.message), status: 'FAILED' }
          : m));
    }
  };

  const handleStop = () => abortRef.current?.abort();

  const handleFeedback = async (msg: ChatMessage, score: 1 | -1) => {
    try {
      await submitFeedback(msg.id, score);
      message.success(score === 1 ? '感谢反馈' : '已记录，我们会改进');
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  const activeConversation = conversations.find((c) => c.id === activeId);

  return (
    <div style={{ height: '100vh', display: 'flex', flexDirection: 'column' }}>
      {/* 顶栏 */}
      <div style={{
        height: 52, padding: '0 16px', display: 'flex', alignItems: 'center',
        justifyContent: 'space-between', borderBottom: '1px solid #f0f0f0', background: '#fff',
      }}>
        <Text strong style={{ fontSize: 16 }}>企业知识库问答系统</Text>
        <Space>
          {/* 所有登录用户均可管理自己的知识库 */}
          <Button icon={<FolderOpenOutlined />} onClick={() => navigate('/kb')}>我的知识库</Button>
          {user?.role === 'ADMIN' && (
            <Button icon={<SettingOutlined />} onClick={() => navigate('/admin')}>管理后台</Button>
          )}
          <Dropdown menu={{
            items: [
              { key: 'pwd', icon: <EditOutlined />, label: '修改密码', onClick: () => setPwdModalOpen(true) },
              { key: 'logout', icon: <LogoutOutlined />, label: '退出登录', onClick: () => logout() },
            ],
          }}>
            <Button icon={<UserOutlined />}>{user?.nickname || user?.username}</Button>
          </Dropdown>
        </Space>
      </div>

      <div style={{ flex: 1, display: 'flex', overflow: 'hidden' }}>
        {/* 会话列表 */}
        <div style={{ width: 260, borderRight: '1px solid #f0f0f0', display: 'flex', flexDirection: 'column' }}>
          <div style={{ padding: 12 }}>
            <Button type="primary" block icon={<PlusOutlined />} onClick={() => {
              if (kbs.length === 0) {
                message.warning('暂无可用知识库，请联系管理员发布');
                return;
              }
              setNewModalOpen(true);
            }}>
              新建会话
            </Button>
          </div>
          <List
            style={{ flex: 1, overflow: 'auto', padding: '0 8px' }}
            dataSource={conversations}
            renderItem={(conv) => (
              <div
                onClick={() => !streaming && setActiveId(conv.id)}
                style={{
                  padding: '8px 12px', marginBottom: 4, borderRadius: 6, cursor: 'pointer',
                  background: conv.id === activeId ? '#e6f4ff' : 'transparent',
                  display: 'flex', justifyContent: 'space-between', alignItems: 'center',
                }}
              >
                <div style={{ flex: 1, overflow: 'hidden' }}>
                  <div style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                    {conv.title}
                  </div>
                  <Text type="secondary" style={{ fontSize: 12 }}>{conv.knowledgeBaseName}</Text>
                </div>
                <Dropdown menu={{
                  items: [
                    { key: 'rename', label: '重命名', onClick: () => handleRename(conv) },
                    {
                      key: 'delete', label: (
                        <Popconfirm title="删除该会话及其全部消息？" onConfirm={() => handleDelete(conv.id)}>
                          <span>删除</span>
                        </Popconfirm>
                      ),
                    },
                  ],
                }}>
                  <Button size="small" type="text" icon={<DeleteOutlined />} onClick={(e) => e.stopPropagation()} />
                </Dropdown>
              </div>
            )}
          />
        </div>

        {/* 消息区 */}
        <div style={{ flex: 1, display: 'flex', flexDirection: 'column' }}>
          <div style={{ flex: 1, overflow: 'auto', padding: 24, background: '#fafafa' }}>
            {!activeId && (
              <Empty description="请选择或新建一个会话开始问答" style={{ marginTop: 120 }} />
            )}
            {messages.map((msg) => (
              <div key={msg.id} style={{
                display: 'flex', justifyContent: msg.role === 'USER' ? 'flex-end' : 'flex-start',
                marginBottom: 16,
              }}>
                <div style={{
                  maxWidth: '75%', padding: '10px 14px', borderRadius: 8,
                  background: msg.role === 'USER' ? '#1677ff' : '#fff',
                  color: msg.role === 'USER' ? '#fff' : 'inherit',
                  boxShadow: '0 1px 2px rgba(0,0,0,0.06)',
                }}>
                  {/* 消息正文：助手回答渲染 Markdown（react-markdown 默认不渲染原始 HTML，安全）；
                      用户提问保留换行的纯文本 */}
                  <div style={{ lineHeight: 1.7 }}>
                    {msg.role === 'ASSISTANT' ? (
                      msg.content
                        ? (
                          <div className="markdown-body">
                            <ReactMarkdown remarkPlugins={[remarkGfm]}>{msg.content}</ReactMarkdown>
                          </div>
                        )
                        : (streaming ? <Spin size="small" /> : '')
                    ) : (
                      <div style={{ whiteSpace: 'pre-wrap' }}>{msg.content}</div>
                    )}
                  </div>

                  {msg.status === 'PARTIAL' && <Tag color="orange" style={{ marginTop: 6 }}>回答不完整</Tag>}
                  {msg.status === 'FAILED' && <Tag color="red" style={{ marginTop: 6 }}>生成失败</Tag>}

                  {/* 引用列表 */}
                  {msg.citations && msg.citations.length > 0 && (
                    <Collapse
                      ghost size="small" style={{ marginTop: 8 }}
                      items={[{
                        key: 'citations',
                        label: `参考来源（${msg.citations.filter((c) => c.cited).length} 条引用）`,
                        children: (
                          <List
                            size="small"
                            dataSource={msg.citations}
                            renderItem={(c) => (
                              <List.Item>
                                <div>
                                  <Space size={4} wrap>
                                    <Tag color={c.cited ? 'blue' : 'default'}>[{c.refIndex}]</Tag>
                                    <Text strong>{c.documentName}</Text>
                                    {c.pageNo && <Tag>第{c.pageNo}页</Tag>}
                                    {c.section && <Tag>{c.section}</Tag>}
                                    {!c.cited && <Tag color="default">检索到未引用</Tag>}
                                  </Space>
                                  <Paragraph
                                    type="secondary" style={{ fontSize: 12, marginTop: 4, marginBottom: 0 }}
                                    ellipsis={{ rows: 3, expandable: true, symbol: '展开' }}
                                  >
                                    {c.snippet}
                                  </Paragraph>
                                </div>
                              </List.Item>
                            )}
                          />
                        ),
                      }]}
                    />
                  )}

                  {/* 反馈按钮 */}
                  {msg.role === 'ASSISTANT' && msg.id > 0 && msg.status === 'COMPLETED' && (
                    <Space style={{ marginTop: 6 }}>
                      <Button size="small" type="text" icon={<LikeOutlined />}
                              onClick={() => handleFeedback(msg, 1)} />
                      <Button size="small" type="text" icon={<DislikeOutlined />}
                              onClick={() => handleFeedback(msg, -1)} />
                    </Space>
                  )}
                </div>
              </div>
            ))}
            <div ref={listEndRef} />
          </div>

          {/* 输入区 */}
          <div style={{ padding: 16, borderTop: '1px solid #f0f0f0', background: '#fff' }}>
            {activeConversation && (
              <Text type="secondary" style={{ fontSize: 12 }}>
                当前知识库：{activeConversation.knowledgeBaseName}
              </Text>
            )}
            <Space.Compact style={{ width: '100%', marginTop: 8 }}>
              <Input.TextArea
                value={input}
                onChange={(e) => setInput(e.target.value)}
                placeholder={activeId ? '输入你的问题，Enter 发送，Shift+Enter 换行' : '请先选择会话'}
                disabled={!activeId || streaming}
                autoSize={{ minRows: 1, maxRows: 6 }}
                onPressEnter={(e) => {
                  if (!e.shiftKey) {
                    e.preventDefault();
                    handleSend();
                  }
                }}
              />
              {streaming ? (
                <Button danger icon={<StopOutlined />} onClick={handleStop}>停止</Button>
              ) : (
                <Button type="primary" icon={<SendOutlined />} disabled={!activeId} onClick={handleSend}>
                  发送
                </Button>
              )}
            </Space.Compact>
          </div>
        </div>
      </div>

      {/* 新建会话弹窗 */}
      <Modal
        title="新建会话" open={newModalOpen} footer={null}
        onCancel={() => setNewModalOpen(false)} destroyOnHidden
      >
        <Select
          style={{ width: '100%' }} placeholder="选择知识库" size="large"
          options={kbs.map((kb) => ({ value: kb.id, label: `${kb.name}（${kb.documentCount ?? 0} 个文档）` }))}
          onChange={handleCreateConversation}
        />
      </Modal>

      {/* 修改密码弹窗 */}
      <ChangePasswordModal
        open={pwdModalOpen}
        forced={!!user?.mustChangePassword}
        onClose={async () => {
          setPwdModalOpen(false);
          await refresh();
        }}
      />
    </div>
  );
}

/** 修改密码弹窗（初始管理员强制修改时不允许关闭） */
function ChangePasswordModal({ open, forced, onClose }: {
  open: boolean; forced: boolean; onClose: () => void;
}) {
  const [form] = Form.useForm();
  const [loading, setLoading] = useState(false);

  const handleOk = async () => {
    const values = await form.validateFields();
    setLoading(true);
    try {
      await changePassword(values.oldPassword, values.newPassword);
      message.success('密码修改成功');
      form.resetFields();
      onClose();
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      title={forced ? '首次登录请修改初始密码' : '修改密码'}
      open={open} onOk={handleOk} onCancel={forced ? undefined : onClose}
      closable={!forced} maskClosable={false} confirmLoading={loading}
    >
      {forced && (
        <Alert type="warning" showIcon style={{ marginBottom: 16 }}
               message="为了账号安全，必须修改初始密码后才能继续使用系统" />
      )}
      <Form form={form} layout="vertical">
        <Form.Item name="oldPassword" label="原密码" rules={[{ required: true, message: '请输入原密码' }]}>
          <Input.Password placeholder={forced ? '初始密码 123456' : '请输入原密码'} />
        </Form.Item>
        <Form.Item name="newPassword" label="新密码" rules={[
          { required: true, message: '请输入新密码' },
          { min: 6, max: 64, message: '长度 6~64 位' },
        ]}>
          <Input.Password placeholder="至少 6 位" />
        </Form.Item>
      </Form>
    </Modal>
  );
}
