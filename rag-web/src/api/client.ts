/**
 * Axios 客户端封装。
 * 关键点：
 *  1. withCredentials 携带 Session Cookie；
 *  2. 从 XSRF-TOKEN Cookie 读取 CSRF Token，自动放入 X-XSRF-TOKEN 请求头；
 *  3. 401 统一跳转登录页。
 */
import axios from 'axios';

/** 读取指定 Cookie 值 */
function getCookie(name: string): string {
  const match = document.cookie.match(new RegExp('(^| )' + name + '=([^;]*)'));
  return match ? decodeURIComponent(match[2]) : '';
}

const client = axios.create({
  baseURL: '/api',
  withCredentials: true,
  timeout: 30000,
});

// 请求拦截：修改类请求自动携带 CSRF Token
client.interceptors.request.use((config) => {
  if (config.method && !['get', 'head', 'options'].includes(config.method)) {
    const token = getCookie('XSRF-TOKEN');
    if (token) {
      config.headers['X-XSRF-TOKEN'] = token;
    }
  }
  return config;
});

// 响应拦截：统一错误提示 + 401 跳登录
client.interceptors.response.use(
  (response) => {
    const body = response.data;
    // 业务错误码非 0 视为失败
    if (body && typeof body.code === 'number' && body.code !== 0) {
      return Promise.reject(new Error(body.message || '请求失败'));
    }
    return response;
  },
  (error) => {
    if (error.response?.status === 401) {
      // 未登录或会话过期：跳回登录页
      if (!window.location.pathname.startsWith('/login')) {
        window.location.href = '/login';
      }
    }
    const message = error.response?.data?.message || error.message || '网络异常';
    return Promise.reject(new Error(message));
  },
);

export default client;

/** 供 SSE 请求使用：手动获取 CSRF Token（fetch 不走 axios 拦截器） */
export function csrfHeader(): Record<string, string> {
  const token = getCookie('XSRF-TOKEN');
  return token ? { 'X-XSRF-TOKEN': token } : {};
}
