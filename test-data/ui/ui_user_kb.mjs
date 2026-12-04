/**
 * 用户自建知识库 UI 冒烟测试（Playwright + 系统 Edge）。
 *
 * 覆盖：
 *  1. 普通用户通过界面新建知识库；
 *  2. 在知识库中"新建文档"（标题+正文），等待异步处理完成；
 *  3. 查看文档分块内容；
 *  4. 回到问答页，用自建知识库新建会话、提问并展示引用。
 */
import { chromium } from 'playwright';

const BASE = 'http://localhost:5173';
const failures = [];
const consoleErrors = [];

function check(name, ok, detail = '') {
  console.log(`[${ok ? 'PASS' : 'FAIL'}] ${name}${detail ? ' - ' + detail : ''}`);
  if (!ok) failures.push(name);
}

const KB_NAME = `UI个人知识库-${Date.now().toString(36)}`;
const DOC_TITLE = '周报提交规范';
const DOC_CONTENT = `周报管理制度
全体员工应在每周五下午5点前提交本周工作周报。
周报需包含：本周完成事项、风险与阻塞、下周工作计划。
周报发送至部门负责人邮箱，并抄送本人直属主管。`;

const browser = await chromium.launch({ headless: true, channel: 'msedge' });

try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await context.newPage();
  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text());
  });

  // ---------- 注册并登录 ----------
  const username = `uikb_${Date.now().toString(36)}`;
  await page.goto(BASE);
  await page.waitForLoadState('networkidle');
  await page.getByRole('tab', { name: /注\s*册/ }).click();
  await page.getByPlaceholder('用户名（3~32 位）').fill(username);
  await page.getByPlaceholder('密码（至少 6 位）').fill('test123456');
  await page.getByRole('button', { name: /注\s*册/ }).click();
  await page.waitForTimeout(1200);
  await page.getByRole('tab', { name: /登\s*录/ }).click();
  await page.getByPlaceholder('用户名', { exact: true }).fill(username);
  await page.getByPlaceholder('密码', { exact: true }).fill('test123456');
  await page.getByRole('button', { name: /登\s*录/ }).click();
  await page.waitForURL(BASE + '/', { timeout: 15000 });

  // ---------- 打开"我的知识库"并新建 ----------
  await page.getByRole('button', { name: '我的知识库' }).click();
  await page.waitForURL(BASE + '/kb', { timeout: 10000 });
  await page.getByRole('button', { name: '新建知识库' }).first().click();
  const kbModal = page.locator('.ant-modal-content').last();
  await kbModal.getByPlaceholder('例如：部门制度资料').fill(KB_NAME);
  await kbModal.locator('.ant-modal-footer .ant-btn-primary').click();
  await page.waitForTimeout(1500);
  check('界面新建知识库', await page.getByText(KB_NAME).first().isVisible());

  // ---------- 文档管理：在线新建文档 ----------
  const kbRow = page.getByRole('row').filter({ hasText: KB_NAME });
  await kbRow.getByRole('button', { name: '文档管理' }).click();
  await page.getByRole('button', { name: '新建文档' }).click();
  const docModal = page.locator('.ant-modal-content').last();
  await docModal.locator('#title').fill(DOC_TITLE);
  await docModal.locator('#content').fill(DOC_CONTENT);
  await docModal.locator('.ant-modal-footer .ant-btn-primary').click();

  // 等待异步处理完成（最多 180 秒）
  let completed = false;
  for (let i = 0; i < 60; i++) {
    const drawerText = await page.locator('.ant-drawer-body').innerText();
    if (drawerText.includes('已完成')) { completed = true; break; }
    await page.waitForTimeout(3000);
  }
  check('在线新建文档并完成处理', completed);

  // ---------- 查看文档内容 ----------
  const docRow = page.getByRole('row').filter({ hasText: DOC_TITLE });
  await docRow.getByRole('button', { name: /查\s*看/ }).click();
  await page.waitForTimeout(800);
  const contentModal = page.locator('.ant-modal-content').last();
  check('查看文档内容包含原文', (await contentModal.innerText()).includes('周五'));
  await page.screenshot({ path: 'D:/RAG项目/test-data/ui/user_kb_content.png' });
  await contentModal.locator('.ant-modal-close').click();
  await page.locator('.ant-drawer-close').click();

  // ---------- 返回问答：用私有库提问 ----------
  await page.getByRole('button', { name: '返回问答' }).click();
  await page.getByRole('button', { name: '新建会话' }).click();
  await page.getByRole('combobox').click();
  await page.locator('.ant-select-item-option').filter({ hasText: KB_NAME }).click();
  await page.waitForTimeout(1500);
  check('会话绑定自建知识库', (await page.locator('body').innerText()).includes(`当前知识库：${KB_NAME}`));

  await page.getByPlaceholder(/输入你的问题/).fill('周报最晚什么时候提交？');
  await page.getByRole('button', { name: /发\s*送/ }).click();
  let answered = false;
  for (let i = 0; i < 90; i++) {
    const body = await page.locator('body').innerText();
    if (body.includes('周五')) { answered = true; break; }
    await page.waitForTimeout(2000);
  }
  check('自建知识库问答命中原文', answered);
  check('回答展示引用来源', (await page.locator('body').innerText()).includes('参考来源'));
  await page.screenshot({ path: 'D:/RAG项目/test-data/ui/user_kb_chat.png' });

  await context.close();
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
console.log('\n===== 用户自建知识库 UI 测试全部通过 =====');
