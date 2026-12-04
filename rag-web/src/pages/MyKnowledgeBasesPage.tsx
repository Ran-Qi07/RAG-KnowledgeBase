/**
 * 我的知识库页面（所有登录用户可用）。
 *
 * 功能：新建、编辑、删除自己的知识库；
 * 进入文档管理抽屉后可上传文件、在线新建文档、查看文档内容与下载原文。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button, Empty, Form, Input, InputNumber, message, Modal, Popconfirm,
  Space, Table, Tag, Typography,
} from 'antd';
import {
  ArrowLeftOutlined, DeleteOutlined, EditOutlined, FolderOpenOutlined, PlusOutlined,
} from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import {
  createMyKb, deleteMyKb, fetchMyKbs, updateMyKb,
} from '../api';
import type { KnowledgeBase } from '../types';
import DocumentManager from '../components/DocumentManager';

const { Text } = Typography;

export default function MyKnowledgeBasesPage() {
  const navigate = useNavigate();
  const [kbs, setKbs] = useState<KnowledgeBase[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);
  const [editKb, setEditKb] = useState<Partial<KnowledgeBase> | null>(null);
  const [docKb, setDocKb] = useState<KnowledgeBase | null>(null);
  const [form] = Form.useForm();

  const load = useCallback(async (p = 1) => {
    setLoading(true);
    try {
      const res = await fetchMyKbs(p);
      setKbs(res.data.data.records);
      setTotal(res.data.data.total);
      setPage(p);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(1); }, [load]);

  const openEdit = (kb?: KnowledgeBase) => {
    setEditKb(kb || {});
    form.setFieldsValue(kb || {
      vectorTopK: 20, bm25TopK: 20, rerankTopN: 8, scoreThreshold: 0,
    });
  };

  const handleSave = async () => {
    const values = await form.validateFields();
    try {
      if (editKb?.id) {
        await updateMyKb(editKb.id, values);
        message.success('已保存');
      } else {
        await createMyKb(values);
        message.success('知识库已创建，可以上传文档或直接新建文档');
      }
      setEditKb(null);
      load(page);
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  const handleDelete = async (id: number) => {
    try {
      await deleteMyKb(id);
      message.success('已删除知识库及其全部文档');
      load(1);
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  return (
    <div style={{ padding: 24, maxWidth: 1100, margin: '0 auto' }}>
      {/* 页头：左侧返回与标题，右侧主操作按钮（常规后台页面布局） */}
      <div style={{
        display: 'flex', alignItems: 'center', justifyContent: 'space-between',
        flexWrap: 'wrap', gap: 12, marginBottom: 16,
      }}>
        <Space wrap>
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/')}>返回问答</Button>
          <Text strong style={{ fontSize: 18 }}>我的知识库</Text>
          <Text type="secondary">创建后在问答页新建会话时即可选择</Text>
        </Space>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => openEdit()}>
          新建知识库
        </Button>
      </div>

      {kbs.length === 0 && !loading ? (
        <Empty description="还没有知识库，点击右上角「新建知识库」创建第一个">
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openEdit()}>
            新建知识库
          </Button>
        </Empty>
      ) : (
        <Table
          rowKey="id" loading={loading} dataSource={kbs}
          pagination={{ total, current: page, pageSize: 10, onChange: (p) => load(p) }}
          columns={[
            { title: '名称', dataIndex: 'name' },
            { title: '描述', dataIndex: 'description', ellipsis: true },
            { title: '文档数', dataIndex: 'documentCount', width: 90 },
            {
              title: '状态', dataIndex: 'status', width: 100,
              render: (s: string) => (
                <Tag color={s === 'PUBLISHED' ? 'success' : s === 'DISABLED' ? 'warning' : 'default'}>
                  {s === 'PUBLISHED' ? '可用' : s === 'DISABLED' ? '已停用' : '草稿'}
                </Tag>
              ),
            },
            { title: '更新时间', dataIndex: 'updatedAt', width: 170 },
            {
              title: '操作', width: 300,
              render: (_, kb) => (
                <Space>
                  <Button size="small" type="primary" ghost icon={<FolderOpenOutlined />}
                          onClick={() => setDocKb(kb)}>
                    文档管理
                  </Button>
                  <Button size="small" icon={<EditOutlined />} onClick={() => openEdit(kb)}>
                    编辑
                  </Button>
                  <Popconfirm
                    title="删除该知识库？"
                    description="知识库下的全部文档与索引将被一并删除，不可恢复。"
                    onConfirm={() => handleDelete(kb.id)}
                  >
                    <Button size="small" danger icon={<DeleteOutlined />}>删除</Button>
                  </Popconfirm>
                </Space>
              ),
            },
          ]}
        />
      )}

      {/* 新建/编辑知识库弹窗 */}
      <Modal
        title={editKb?.id ? '编辑知识库' : '新建知识库'}
        open={!!editKb} onOk={handleSave} onCancel={() => setEditKb(null)}
        destroyOnHidden
      >
        <Form form={form} layout="vertical">
          <Form.Item name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]}>
            <Input maxLength={128} placeholder="例如：部门制度资料" />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea maxLength={512} rows={2} placeholder="用途说明（可选）" />
          </Form.Item>
          <Space wrap>
            <Form.Item name="vectorTopK" label="向量召回数">
              <InputNumber min={1} max={100} />
            </Form.Item>
            <Form.Item name="bm25TopK" label="BM25召回数">
              <InputNumber min={1} max={100} />
            </Form.Item>
            <Form.Item name="rerankTopN" label="精排保留数">
              <InputNumber min={1} max={20} />
            </Form.Item>
            <Form.Item name="scoreThreshold" label="分数阈值">
              <InputNumber min={0} max={1} step={0.05} />
            </Form.Item>
          </Space>
        </Form>
      </Modal>

      {/* 文档管理抽屉 */}
      <DocumentManager
        kb={docKb}
        onClose={() => {
          setDocKb(null);
          load(page);
        }}
      />
    </div>
  );
}
