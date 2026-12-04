@echo off
rem ============================================================
rem 一键启动 RAG 系统三个进程（每个进程独立窗口）
rem 前置条件：MySQL、Redis、Elasticsearch 服务已启动
rem ============================================================
chcp 65001 >nul
echo 正在启动 RAG 系统...

start "RAG 后端 (8080)" cmd /k "cd /d D:\RAG项目\rag-backend && mvn spring-boot:run"
start "RAG AI 服务 (8000)" cmd /k "cd /d D:\RAG项目\rag-ai && .venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000"
start "RAG 前端 (5173)" cmd /k "cd /d D:\RAG项目\rag-web && npm run dev"

echo.
echo 三个窗口已启动，等待后端约 20 秒后访问: http://localhost:5173
