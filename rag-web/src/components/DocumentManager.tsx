/**
 * 文档管理抽屉（用户端与管理端共用）。
 *
 * 功能：
 *  - 拖拽上传文件（pdf/docx/xlsx/pptx/txt/md/html）；
 *  - 在线新建文本文档（标题 + 正文）；
 *  - 处理状态自动轮询、失败重试、删除；
 *  - 查看文档内容（分块预览）、下载原文件。
 *
 * 权限由后端 KbAccessService 统一判定：所有者 / 管理员可管理；
 * 其余用户请求会得到 404。
 */
import { useCallback, useEffect, useState } from 'react';
import {
  Button, Drawer, Form, Input, List, message, Modal, Popconfirm, Space,
  Table, Tag, Typography, Upload,
} from 'antd';
import {
  CloudUploadOutlined, DownloadOutlined, EditOutlined, EyeOutlined, ReloadOutlined,
} from '@ant-design/icons';
import {
  createTextDocument, deleteKbDocument, documentDownloadUrl, fetchDocumentChunks,
  fetchKbDocuments, retryKbDocument, uploadKbDocuments,
} from '../api';
import type { DocumentChunk, KbDocument, KnowledgeBase } from '../types';

const { Text } = Typography;

/** 文档状态对应的颜色与中文 */
const DOC_STATUS: Record<string, { color: string; text: string }> = {
  PENDING: { color: 'default', text: '待处理' },
  PARSING: { color: 'processing', text: '解析中' },
  CHUNKING: { color: 'processing', text: '切分中' },
  EMBEDDING: { color: 'processing', text: '向量化中' },
  INDEXING: { color: 'processing', text: '建索引中' },
  COMPLETED: { color: 'success', text: '已完成' },
  FAILED: { color: 'error', text: '失败' },
};

interface Props {
  /** 要管理的知识库，null 表示关闭 */
  kb: KnowledgeBase | null;
  onClose: () => void;
}

export default function DocumentManager({ kb, onClose }: Props) {
  const [docs, setDocs] = useState<KbDocument[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [loading, setLoading] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [textModalOpen, setTextModalOpen] = useState(false);
  const [chunks, setChunks] = useState<DocumentChunk[] | null>(null);
  const [textForm] = Form.useForm();

  /** 加载文档列表 */
  const load = useCallback(async (p = 1) => {
    if (!kb) return;
    setLoading(true);
    try {
      const res = await fetchKbDocuments(kb.id, p);
      setDocs(res.data.data.records);
      setTotal(res.data.data.total);
      setPage(p);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [kb]);

  useEffect(() => {
    if (kb) load(1);
  }, [kb, load]);

  // 有处理中的文档时每 3 秒自动刷新状态
  useEffect(() => {
    if (!kb || !docs.some((d) => !['COMPLETED', 'FAILED'].includes(d.status))) return;
    const timer = setInterval(() => load(page), 3000);
    return () => clearInterval(timer);
  }, [docs, kb, load, page]);

  /** 上传文件（AntD 会对每个文件调用一次 beforeUpload，仅在最后一个文件时批量提交） */
  const handleUpload = async (files: File[]) => {
    if (!kb || files.length === 0) return;
    setUploading(true);
    try {
      const res = await uploadKbDocuments(kb.id, files);
      const { accepted, skipped } = res.data.data;
      message.success(`已受理 ${accepted.length} 个文件`);
      skipped.forEach((s) => message.warning(`${s.fileName}: ${s.reason}`));
      load(1);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setUploading(false);
    }
  };

  /** 在线新建文本文档 */
  const handleCreateText = async () => {
    if (!kb) return;
    const values = await textForm.validateFields();
    try {
      await createTextDocument(kb.id, values.title, values.content);
      message.success('文档已创建，正在异步处理');
      setTextModalOpen(false);
      textForm.resetFields();
      load(1);
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  /** 查看分块内容 */
  const showChunks = async (docId: number) => {
    if (!kb) return;
    try {
      const res = await fetchDocumentChunks(kb.id, docId);
      setChunks(res.data.data);
    } catch (e) {
      message.error((e as Error).message);
    }
  };

  return (
    <Drawer
      title={`文档管理 - ${kb?.name ?? ''}`} width={900}
      open={!!kb} onClose={onClose} destroyOnHidden
    >
      {/* 上传与新建入口 */}
      <Space style={{ marginBottom: 12 }}>
        <Button icon={<EditOutlined />} onClick={() => setTextModalOpen(true)}>
          新建文档
        </Button>
        <Button icon={<ReloadOutlined />} onClick={() => load(page)}>刷新</Button>
      </Space>

      <Upload.Dragger
        multiple disabled={uploading}
        beforeUpload={(file, fileList) => {
          // AntD 对每个文件各调用一次 beforeUpload，只在本次批量选择的最后一个文件时触发一次上传
          if (file === fileList[fileList.length - 1]) {
            handleUpload(fileList as unknown as File[]);
          }
          return false;
        }}
        showUploadList={false}
        accept=".pdf,.docx,.xlsx,.pptx,.txt,.md,.html,.htm"
      >
        <p><CloudUploadOutlined style={{ fontSize: 36, color: '#1677ff' }} /></p>
        <p>点击或拖拽文件上传（pdf / docx / xlsx / pptx / txt / md / html）</p>
      </Upload.Dragger>

      <Table
        rowKey="id" style={{ marginTop: 16 }} loading={loading} dataSource={docs}
        pagination={{ total, current: page, pageSize: 10, onChange: (p) => load(p) }}
        columns={[
          { title: '文件名', dataIndex: 'fileName', ellipsis: true },
          { title: '类型', dataIndex: 'fileType', width: 70 },
          {
            title: '大小', dataIndex: 'fileSize', width: 90,
            render: (s: number) => s > 1048576 ? `${(s / 1048576).toFixed(1)}MB` : `${Math.ceil(s / 1024)}KB`,
          },
          {
            title: '状态', dataIndex: 'status', width: 120,
            render: (s: string, doc) => (
              <Space direction="vertical" size={0}>
                <Tag color={DOC_STATUS[s]?.color}>{DOC_STATUS[s]?.text || s}</Tag>
                {s === 'FAILED' && doc.failReason && (
                  <Text type="danger" style={{ fontSize: 11 }} ellipsis={{ tooltip: doc.failReason }}>
                    {doc.failReason}
                  </Text>
                )}
              </Space>
            ),
          },
          { title: '分块数', dataIndex: 'chunkCount', width: 80 },
          {
            title: '操作', width: 300,
            render: (_, doc) => (
              <Space wrap>
                <Button size="small" icon={<EyeOutlined />}
                        onClick={() => showChunks(doc.id)}
                        disabled={doc.chunkCount === 0 && doc.status !== 'COMPLETED'}>
                  查看
                </Button>
                <Button size="small" icon={<DownloadOutlined />}
                        onClick={() => window.open(documentDownloadUrl(kb!.id, doc.id), '_blank')}>
                  下载
                </Button>
                {doc.status === 'FAILED' && (
                  <Button size="small" onClick={async () => {
                    try {
                      await retryKbDocument(kb!.id, doc.id);
                      load(page);
                    } catch (e) {
                      message.error((e as Error).message);
                    }
                  }}>重试</Button>
                )}
                <Popconfirm title="删除该文档及其索引？" onConfirm={async () => {
                  try {
                    await deleteKbDocument(kb!.id, doc.id);
                    message.success('已删除');
                    load(page);
                  } catch (e) {
                    message.error((e as Error).message);
                  }
                }}>
                  <Button size="small" danger>删除</Button>
                </Popconfirm>
              </Space>
            ),
          },
        ]}
      />

      {/* 新建文本文档弹窗 */}
      <Modal
        title="新建文档" open={textModalOpen}
        onOk={handleCreateText} onCancel={() => setTextModalOpen(false)}
        destroyOnHidden width={680} forceRender
      >
        <Form form={textForm} layout="vertical">
          <Form.Item name="title" label="文档标题" rules={[
            { required: true, message: '请输入标题' },
            { max: 100, message: '标题最长 100 字' },
          ]}>
            <Input placeholder="例如：差旅报销说明" />
          </Form.Item>
          <Form.Item name="content" label="文档内容" rules={[{ required: true, message: '请输入内容' }]}>
            <Input.TextArea rows={12} placeholder="直接粘贴或输入知识内容，提交后自动解析、分块并建立索引" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 分块预览弹窗 */}
      <Modal
        title={`文档内容预览（共 ${chunks?.length ?? 0} 块）`}
        open={!!chunks} footer={null} width={760}
        onCancel={() => setChunks(null)}
      >
        <List
          size="small" style={{ maxHeight: 480, overflow: 'auto' }}
          dataSource={chunks || []}
          renderItem={(c) => (
            <List.Item>
              <div style={{ width: '100%' }}>
                <Space size={4}>
                  <Tag>#{c.chunkIndex}</Tag>
                  {c.pageNo && <Tag>第{c.pageNo}页</Tag>}
                  {c.section && <Tag>{c.section}</Tag>}
                </Space>
                <div style={{ whiteSpace: 'pre-wrap', fontSize: 12, marginTop: 4, color: '#555' }}>
                  {c.content}
                </div>
              </div>
            </List.Item>
          )}
        />
      </Modal>
    </Drawer>
  );
}
