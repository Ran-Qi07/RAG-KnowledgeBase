/**
 * 登录 / 注册页。
 */
import { useState } from 'react';
import { Button, Card, Form, Input, Tabs, message } from 'antd';
import { LockOutlined, UserOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { register as apiRegister } from '../api';
import { useAuth } from '../auth/AuthContext';

export default function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const [loading, setLoading] = useState(false);
  const [tab, setTab] = useState('login');

  const handleLogin = async (values: { username: string; password: string }) => {
    setLoading(true);
    try {
      await login(values.username, values.password);
      message.success('登录成功');
      navigate('/');
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleRegister = async (values: { username: string; password: string; nickname?: string }) => {
    setLoading(true);
    try {
      await apiRegister(values.username, values.password, values.nickname);
      message.success('注册成功，请登录');
      setTab('login');
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div style={{
      minHeight: '100vh', display: 'flex', alignItems: 'center', justifyContent: 'center',
      background: 'linear-gradient(135deg, #1f3a5f 0%, #3a6ea5 100%)',
    }}>
      <Card style={{ width: 400 }} title="企业知识库问答系统">
        <Tabs activeKey={tab} onChange={setTab} centered items={[
          {
            key: 'login',
            label: '登录',
            children: (
              <Form onFinish={handleLogin} layout="vertical">
                <Form.Item name="username" rules={[{ required: true, message: '请输入用户名' }]}>
                  <Input prefix={<UserOutlined />} placeholder="用户名" size="large" />
                </Form.Item>
                <Form.Item name="password" rules={[{ required: true, message: '请输入密码' }]}>
                  <Input.Password prefix={<LockOutlined />} placeholder="密码" size="large" />
                </Form.Item>
                <Button type="primary" htmlType="submit" block size="large" loading={loading}>
                  登录
                </Button>
              </Form>
            ),
          },
          {
            key: 'register',
            label: '注册',
            children: (
              <Form onFinish={handleRegister} layout="vertical">
                <Form.Item name="username" rules={[
                  { required: true, message: '请输入用户名' },
                  { min: 3, max: 32, message: '长度 3~32 位' },
                ]}>
                  <Input prefix={<UserOutlined />} placeholder="用户名（3~32 位）" size="large" />
                </Form.Item>
                <Form.Item name="nickname">
                  <Input placeholder="昵称（可选）" size="large" />
                </Form.Item>
                <Form.Item name="password" rules={[
                  { required: true, message: '请输入密码' },
                  { min: 6, max: 64, message: '长度 6~64 位' },
                ]}>
                  <Input.Password prefix={<LockOutlined />} placeholder="密码（至少 6 位）" size="large" />
                </Form.Item>
                <Button type="primary" htmlType="submit" block size="large" loading={loading}>
                  注册
                </Button>
              </Form>
            ),
          },
        ]} />
      </Card>
    </div>
  );
}
