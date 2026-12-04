/**
 * 管理后台：知识库管理、文档管理（抽屉）、用户管理。
 * 仅 ADMIN 角色可访问（前端路由守卫 + 后端 /api/admin/** 双重校验）。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Badge, Button, Form, Input, InputNumber, message, Modal, Popconfirm,
  Space, Table, Tabs, Tag, Typography,
} from 'antd';
import {
  ArrowLeftOutlined, PlusOutlined, ReloadOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import {
  adminChangeKbStatus, adminChangeUserStatus, adminCreateKb, adminDeleteKb,
  adminFetchKbs, adminFetchUsers, adminResetUserPassword, adminUpdateKb,
} from '../../api';
import type { AdminUser, KnowledgeBase } from '../../types';
import DocumentManager from '../../components/DocumentManager';

const { Text } = Typography;

const KB_STATUS: Record<string, { color: string; text: string }> = {
  DRAFT: { color: 'default', text: '草稿' },
  PUBLISHED: { color: 'success', text: '已发布' },
  DISABLED: { color: 'warning', text: '已停用' },
};

export default function AdminPage() {
  const navigate = useNavigate();
  return (
    <div style={{ padding: 24, maxWidth: 1200, margin: '0 auto' }}>
      <Space style={{ marginBottom: 16 }}>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/')}>返回问答</Button>
        <Text strong style={{ fontSize: 18 }}>管理后台</Text>
      </Space>
      <Tabs items={[
        { key: 'kb', label: '知识库管理', children: <KbManagement /> },
        { key: 'users', label: '用户管理', children: <UserManagement /> },
      ]} />
    </div>
  );
}

// ==================== 知识库管理 ====================

function KbManagement() {
  const [kbs, setKbs] = useState<KnowledgeBase[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);
  const [editKb, setEditKb] = useState<Partial<KnowledgeBase> | null>(null);
  const [docKb, setDocKb] = useState<KnowledgeBase | null>(null);
  const [form] = Form.useForm();

  const load = useCallback(async (p = page) => {
    setLoading(true);
    try {
      const res = await adminFetchKbs(p);
      setKbs(res.data.data.records);
      setTotal(res.data.data.total);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [page]);

  useEffect(() => { load(1); }, []); // eslint-disable-line

  const openEdit = (kb?: KnowledgeBase) => {
    setEditKb(kb || {});
    form.setFieldsValue(kb || { vectorTopK: 20, bm25TopK: 20, rerankTopN: 8, scoreThreshold: 0 });
  };

  const handleSave = async () => {
    const values = await form.validateFields();
    try {
      if (editKb?.id) {
        await adminUpdateKb(editKb.id, values);
      } else {
        await adminCreateKb(values);
      }
      message.success('保存成功');
      setEditKb(null);
      load();
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  const handleStatus = async (id: number, status: string) => {
    try {
      await adminChangeKbStatus(id, status);
      message.success('操作成功');
      load();
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  return (
    <>
      <Space style={{ marginBottom: 12 }}>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => openEdit()}>新建知识库</Button>
        <Button icon={<ReloadOutlined />} onClick={() => load()}>刷新</Button>
      </Space>
      <Table
        rowKey="id" loading={loading} dataSource={kbs}
        pagination={{ total, current: page, pageSize: 10, onChange: (p) => { setPage(p); load(p); } }}
        columns={[
          { title: 'ID', dataIndex: 'id', width: 60 },
          { title: '名称', dataIndex: 'name' },
          {
            title: '所有者', dataIndex: 'ownerName', width: 110,
            render: (name: string | null) => name
              ? <Tag>{name}</Tag>
              : <Tag color="blue">共享库</Tag>,
          },
          { title: '描述', dataIndex: 'description', ellipsis: true },
          { title: '文档数', dataIndex: 'documentCount', width: 80 },
          {
            title: '状态', dataIndex: 'status', width: 90,
            render: (s: string) => <Badge status={KB_STATUS[s]?.color as never} text={KB_STATUS[s]?.text} />,
          },
          {
            title: '操作', width: 320,
            render: (_, kb) => (
              <Space wrap>
                <Button size="small" onClick={() => setDocKb(kb)}>文档管理</Button>
                <Button size="small" onClick={() => openEdit(kb)}>编辑</Button>
                {kb.status !== 'PUBLISHED' && (
                  <Button size="small" type="primary" onClick={() => handleStatus(kb.id, 'PUBLISHED')}>发布</Button>
                )}
                {kb.status === 'PUBLISHED' && (
                  <Button size="small" onClick={() => handleStatus(kb.id, 'DISABLED')}>停用</Button>
                )}
                <Popconfirm
                  title="删除知识库？"
                  description="知识库下全部文档与索引将被一并删除，不可恢复。"
                  onConfirm={async () => {
                    try {
                      await adminDeleteKb(kb.id);
                      message.success('已删除');
                      load();
                    } catch (e) {
                      message.error((e as Error).message);
                    }
                  }}
                >
                  <Button size="small" danger>删除</Button>
                </Popconfirm>
              </Space>
            ),
          },
        ]}
      />

      {/* 新建/编辑弹窗 */}
      <Modal
        title={editKb?.id ? '编辑知识库' : '新建共享知识库'}
        open={!!editKb} onOk={handleSave} onCancel={() => setEditKb(null)} destroyOnHidden
      >
        <Form form={form} layout="vertical">
          <Form.Item name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]}>
            <Input maxLength={128} />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea maxLength={512} rows={2} />
          </Form.Item>
          <Space>
            <Form.Item name="vectorTopK" label="向量召回数"><InputNumber min={1} max={100} /></Form.Item>
            <Form.Item name="bm25TopK" label="BM25召回数"><InputNumber min={1} max={100} /></Form.Item>
            <Form.Item name="rerankTopN" label="精排保留数"><InputNumber min={1} max={20} /></Form.Item>
            <Form.Item name="scoreThreshold" label="分数阈值"><InputNumber min={0} max={1} step={0.05} /></Form.Item>
          </Space>
        </Form>
      </Modal>

      {/* 文档管理抽屉（用户/管理端共用组件） */}
      <DocumentManager kb={docKb} onClose={() => { setDocKb(null); load(); }} />
    </>
  );
}

// ==================== 用户管理 ====================

function UserManagement() {
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async (p = 1) => {
    setLoading(true);
    try {
      const res = await adminFetchUsers(p);
      setUsers(res.data.data.records);
      setTotal(res.data.data.total);
      setPage(p);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(1); }, [load]);

  return (
    <Table
      rowKey="id" loading={loading} dataSource={users}
      pagination={{ total, current: page, pageSize: 10, onChange: (p) => load(p) }}
      columns={[
        { title: 'ID', dataIndex: 'id', width: 60 },
        { title: '用户名', dataIndex: 'username' },
        { title: '昵称', dataIndex: 'nickname' },
        {
          title: '角色', dataIndex: 'role', width: 90,
          render: (r: string) => <Tag color={r === 'ADMIN' ? 'gold' : 'default'}>{r === 'ADMIN' ? '管理员' : '用户'}</Tag>,
        },
        {
          title: '状态', dataIndex: 'status', width: 90,
          render: (s: string) => <Badge status={s === 'ENABLED' ? 'success' : 'error'} text={s === 'ENABLED' ? '正常' : '停用'} />,
        },
        { title: '注册时间', dataIndex: 'createdAt', width: 170 },
        {
          title: '操作', width: 220,
          render: (_, u) => u.role === 'ADMIN' ? <Text type="secondary">-</Text> : (
            <Space>
              <Button size="small" onClick={async () => {
                try {
                  await adminChangeUserStatus(u.id, u.status === 'ENABLED' ? 'DISABLED' : 'ENABLED');
                  message.success('操作成功');
                  load(page);
                } catch (e) {
                  message.error((e as Error).message);
                }
              }}>
                {u.status === 'ENABLED' ? '停用' : '启用'}
              </Button>
              <Popconfirm title="重置为随机临时密码？" onConfirm={async () => {
                try {
                  const res = await adminResetUserPassword(u.id);
                  Modal.info({ title: '临时密码（仅显示一次）', content: res.data.data });
                } catch (e) {
                  message.error((e as Error).message);
                }
              }}>
                <Button size="small">重置密码</Button>
              </Popconfirm>
            </Space>
          ),
        },
      ]}
    />
  );
}
