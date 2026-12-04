/**
 * 浏览器端冒烟测试（开发验证用，不属于业务代码）。
 * 前置：MySQL/Redis/ES 运行，backend(8080)、rag-ai(8000)、web(5173) 已启动。
 *
 * 覆盖：
 *  1. 普通用户通过 UI 注册 → 登录 → 新建会话 → 提问 → 流式回答 → 引用展示；
 *  2. 管理员登录 → 强制修改初始密码弹窗出现。
 */
import { chromium } from 'playwright';

const BASE = 'http://localhost:5173';
const failures = [];
const consoleErrors = [];

function check(name, ok, detail = '') {
  console.log(`[${ok ? 'PASS' : 'FAIL'}] ${name}${detail ? ' - ' + detail : ''}`);
  if (!ok) failures.push(name);
}

// 使用系统 Edge（channel: msedge），避免额外下载 Chromium；headless 下同样可测试
const browser = await chromium.launch({ headless: true, channel: 'msedge' });

try {
  // ================= 普通用户流程 =================
  const userContext = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await userContext.newPage();
  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text());
  });

  await page.goto(BASE);
  await page.waitForLoadState('networkidle');
  check('登录页加载', await page.getByText('企业知识库问答系统').isVisible());

  // 注册新用户
  const username = `ui_${Date.now().toString(36)}`;
  await page.getByRole('tab', { name: '注册' }).click();
  await page.getByPlaceholder('用户名（3~32 位）').fill(username);
  await page.getByPlaceholder('密码（至少 6 位）').fill('test123456');
  await page.getByRole('button', { name: /注\s*册/ }).click();
  await page.waitForTimeout(1500);

  // 切回登录并登录
  await page.getByRole('tab', { name: '登录' }).click();
  await page.getByPlaceholder('用户名', { exact: true }).fill(username);
  await page.getByPlaceholder('密码', { exact: true }).fill('test123456');
  await page.getByRole('button', { name: /登\s*录/ }).click();
  await page.waitForURL(BASE + '/', { timeout: 15000 });
  check('普通用户登录成功', await page.getByText('新建会话').isVisible());

  // 新建会话：选第一个已发布知识库
  await page.getByRole('button', { name: '新建会话' }).click();
  await page.getByRole('combobox').click();
  await page.locator('.ant-select-item-option').first().click();
  await page.waitForTimeout(1500);
  check('创建会话并激活', await page.getByText(/当前知识库：/).isVisible());

  // 提问
  await page.getByPlaceholder(/输入你的问题/).fill('一线城市出差住宿标准是多少？');
  await page.getByRole('button', { name: /发\s*送/ }).click();

  // 等待流式回答包含关键数字（最长 180 秒，覆盖模型生成时间）
  let answered = false;
  for (let i = 0; i < 90; i++) {
    const body = await page.locator('body').innerText();
    if (body.includes('500')) { answered = true; break; }
    await page.waitForTimeout(2000);
  }
  check('流式回答包含知识库内容（500元）', answered);

  // 引用展示
  const citationToggle = page.getByText(/参考来源/);
  await citationToggle.waitFor({ timeout: 10000 });
  await citationToggle.click();
  await page.waitForTimeout(800);
  check('引用面板展示文档名', await page.getByText('差旅管理制度.txt').first().isVisible());

  // 历史消息：刷新后仍在
  await page.reload();
  await page.waitForLoadState('networkidle');
  await page.waitForTimeout(1500);
  const historyText = await page.locator('body').innerText();
  check('刷新后历史会话仍可找回', historyText.includes('500'));

  await page.screenshot({ path: 'D:/RAG项目/test-data/ui/chat.png', fullPage: true });
  await userContext.close();

  // ================= 管理员强制改密弹窗 =================
  const adminContext = await browser.newContext();
  const adminPage = await adminContext.newPage();
  await adminPage.goto(BASE);
  await adminPage.waitForLoadState('networkidle');
  await adminPage.getByPlaceholder('用户名', { exact: true }).fill('admin');
  await adminPage.getByPlaceholder('密码', { exact: true }).fill('123456');
  await adminPage.getByRole('button', { name: /登\s*录/ }).click();
  await adminPage.getByText('首次登录请修改初始密码').waitFor({ timeout: 15000 });
  check('管理员首次登录强制改密弹窗', true);
  await adminPage.screenshot({ path: 'D:/RAG项目/test-data/ui/admin_forced_pwd.png' });
  await adminContext.close();
} finally {
  await browser.close();
}

if (consoleErrors.length) {
  console.log('\n浏览器控制台错误：');
  consoleErrors.slice(0, 10).forEach((e) => console.log('  -', e));
}

if (failures.length) {
  console.log(`\n===== 失败 ${failures.length} 项 =====`);
  process.exit(1);
}
console.log('\n===== UI 冒烟测试全部通过 =====');
