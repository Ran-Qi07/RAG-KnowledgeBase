/**
 * 路由与页面骨架。
 * 路由规则：
 *  /login        登录注册页
 *  /             问答主页（需登录）
 *  /admin/*      管理后台（需管理员）
 */
import { Navigate, Route, Routes } from 'react-router-dom';
import { Spin } from 'antd';
import { useAuth } from './auth/AuthContext';
import LoginPage from './pages/LoginPage';
import ChatPage from './pages/ChatPage';
import MyKnowledgeBasesPage from './pages/MyKnowledgeBasesPage';
import AdminPage from './pages/admin/AdminPage';

export default function App() {
  const { user, loading } = useAuth();

  if (loading) {
    return <div style={{ display: 'flex', justifyContent: 'center', marginTop: 200 }}><Spin size="large" /></div>;
  }

  return (
    <Routes>
      <Route path="/login" element={user ? <Navigate to="/" replace /> : <LoginPage />} />
      <Route path="/" element={user ? <ChatPage /> : <Navigate to="/login" replace />} />
      <Route
        path="/kb"
        element={user ? <MyKnowledgeBasesPage /> : <Navigate to="/login" replace />}
      />
      <Route
        path="/admin/*"
        element={
          user
            ? (user.role === 'ADMIN' ? <AdminPage /> : <Navigate to="/" replace />)
            : <Navigate to="/login" replace />
        }
      />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
