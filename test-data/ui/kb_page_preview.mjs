/** 截取 /kb 页面当前布局（调试用） */
import { chromium } from 'playwright';

const BASE = 'http://localhost:5173';
const browser = await chromium.launch({ headless: true, channel: 'msedge' });
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });

await page.goto(BASE);
await page.waitForLoadState('networkidle');
const username = `preview_${Date.now().toString(36)}`;
await page.getByRole('tab', { name: /注\s*册/ }).click();
await page.getByPlaceholder('用户名（3~32 位）').fill(username);
await page.getByPlaceholder('密码（至少 6 位）').fill('test123456');
await page.getByRole('button', { name: /注\s*册/ }).click();
await page.waitForTimeout(1000);
await page.getByRole('tab', { name: /登\s*录/ }).click();
await page.getByPlaceholder('用户名', { exact: true }).fill(username);
await page.getByPlaceholder('密码', { exact: true }).fill('test123456');
await page.getByRole('button', { name: /登\s*录/ }).click();
await page.waitForURL(BASE + '/', { timeout: 15000 });
await page.getByRole('button', { name: '我的知识库' }).click();
await page.waitForURL(BASE + '/kb', { timeout: 10000 });
await page.waitForTimeout(1200);
await page.screenshot({ path: 'D:/RAG项目/test-data/ui/kb_page.png', fullPage: true });
await browser.close();
console.log('saved kb_page.png');
