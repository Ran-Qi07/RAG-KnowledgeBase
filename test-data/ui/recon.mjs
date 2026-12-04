/** 快速侦察登录页 DOM（调试用） */
import { chromium } from 'playwright';
const browser = await chromium.launch({ headless: true, channel: 'msedge' });
const page = await browser.newPage();
await page.goto('http://localhost:5173');
await page.waitForLoadState('networkidle');
await page.getByRole('tab', { name: '注册' }).click();
await page.waitForTimeout(800);
await page.screenshot({ path: 'D:/RAG项目/test-data/ui/recon.png', fullPage: true });
const buttons = await page.locator('button').allTextContents();
const inputs = await page.locator('input').evaluateAll((els) => els.map((e) => e.getAttribute('placeholder')));
console.log('buttons:', JSON.stringify(buttons));
console.log('placeholders:', JSON.stringify(inputs));
await browser.close();
