import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { resolve } from 'node:path';
import { test } from 'node:test';
import { chromium } from 'playwright-core';

const output = resolve(process.argv[2] ?? 'dist-public');
const session = { id: 'session', agentId: 'demo', title: '离线回放' };
const run = { runId: 'run', triggeringMessageId: 'question', interrupted: false, submittedAt: new Date().toISOString() };
const question = { id: 'question', sessionId: session.id, role: 'user', content: '示例问题' };
const answer = {
  id: 'answer', sessionId: session.id, role: 'assistant', content: '**行内 `a**b` 公式。**JDK',
  metadata: { runId: run.runId, toolCalls: [{ id: 'source', name: 'sourceAnswer', arguments: '{}' }] },
};
const events = ['KnowledgeTool', 'KnowledgeTool', 'sourceAnswer'].map((toolName, index) => ({
  type: 'TOOL_CALL', status: 'SUCCEEDED', sequence: index + 1, startedAt: run.submittedAt, durationMs: 10, toolName,
}));

async function openChat(browser, state) {
  const page = await browser.newPage({ offline: true, serviceWorkers: 'block' });
  page.setDefaultTimeout(7000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.addInitScript(() => {
    window.EventSource = class extends EventTarget {
      constructor() {
        super();
        window.stream = this;
        setTimeout(() => this.dispatchEvent(new Event('init')), 0);
      }
      close() {}
    };
  });
  await page.route('**/*', async route => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const success = data => route.fulfill({ json: { code: 200, data } });
    if (request.method() !== 'GET') {
      errors.push(request.method() + ' ' + pathname);
      return route.abort();
    }
    if (pathname === '/chat/session') return route.fulfill({ path: resolve(output, 'index.html') });
    if (/^\/(assets\/[\w-]+\.(?:js|css)|exobrain\.svg)$/.test(pathname)) {
      return route.fulfill({ path: resolve(output, pathname.slice(1)) });
    }
    const summary = { ...run, status: state.status, answerMessageId: state.status === 'SUCCEEDED' ? answer.id : null };
    switch (pathname) {
      case '/api/demo/agents': return success({ agents: [{ id: 'demo', name: '测试助手' }] });
      case '/api/demo/chat-sessions': return success({ chatSessions: [session] });
      case '/api/demo/chat-sessions/session': return success({ chatSession: session });
      case '/api/demo/chat-messages/session/session':
        return success({ chatMessages: state.status === 'SUCCEEDED' ? [question, state.answer ?? answer] : [question] });
      case '/api/demo/documents/source/content': return success(state.document);
      case '/api/demo/chat-sessions/session/runs':
        state.lists++;
        return success({ runs: [summary] });
      case '/api/demo/runs/run':
        state.reads++;
        if (state.fail) return route.fulfill({ status: 503, json: { code: 503 } });
        if (state.stale) return success({ summary: { ...summary, status: 'RUNNING' }, events: events.slice(0, 2) });
        await state.hold;
        return success({ summary, events });
      default:
        errors.push(pathname);
        return route.abort();
    }
  });
  await page.goto('https://docask.invalid/chat/session');
  await page.getByText('连接正常', { exact: true }).waitFor();
  const summary = page.locator('summary').filter({ hasText: '执行过程' });
  await summary.waitFor();
  const emit = type => page.evaluate(({ type, answer }) => {
    const data = JSON.stringify({ type, metadata: { runId: 'run' }, payload: { message: answer } });
    window.stream.dispatchEvent(new MessageEvent('message', { data }));
  }, { type, answer });
  return { page, summary, emit, errors };
}

test('offline public chat: summary, composer and timeline stay in sync', async suite => {
  const browser = await chromium.launch({ channel: 'chrome', headless: true });
  suite.after(() => browser.close());

  await suite.test('an early AI_DONE waits for the terminal summary and reads events only once', async () => {
    const gate = Promise.withResolvers();
    const state = { status: 'RUNNING', reads: 0, lists: 0, hold: gate.promise };
    const { page, summary, emit, errors } = await openChat(browser, state);
    const stop = page.getByRole('button', { name: '停止本次回答' });
    await stop.waitFor();
    await emit('AI_GENERATED_CONTENT');
    await page.locator('article strong code').getByText('a**b', { exact: true }).waitFor();
    const early = page.waitForResponse(response => response.url().endsWith('/session/runs'));
    await emit('AI_DONE');
    await early;
    assert.equal(await stop.isVisible(), true);
    assert.equal(state.reads, 0);
    state.status = 'SUCCEEDED';
    await summary.getByText('已完成', { exact: true }).waitFor();
    assert.equal(await stop.count(), 0);
    assert.doesNotMatch(await summary.innerText(), /次工具调用/);
    gate.resolve();
    await summary.getByText('3 次工具调用', { exact: true }).waitFor();
    await summary.click();
    await page.locator('ol li').filter({ hasText: '工具调用 · sourceAnswer' }).waitFor();
    await summary.click();
    await emit('AI_DONE');
    assert.equal(state.reads, 1);
    assert.deepEqual(errors, []);
    await page.close();
  });

  await suite.test('a terminal history stays readable on reconnect without polling its details again', async () => {
    const state = { status: 'SUCCEEDED', reads: 0, lists: 0 };
    const { page, summary, errors } = await openChat(browser, state);
    await summary.getByText('3 次工具调用', { exact: true }).waitFor();
    const refresh = page.waitForResponse(response => response.url().endsWith('/session/runs'));
    await page.evaluate(() => window.stream.dispatchEvent(new Event('init')));
    await refresh;
    await summary.click();
    await page.locator('ol li').filter({ hasText: '工具调用 · sourceAnswer' }).waitFor();
    assert.equal(state.reads, 1);
    assert.equal(await page.getByRole('button', { name: '停止本次回答' }).count(), 0);
    assert.deepEqual(errors, []);
    await page.close();
  });

  await suite.test('a stale running timeline is not reported as a final count', async () => {
    const state = { status: 'SUCCEEDED', reads: 0, lists: 0, stale: true };
    const { page, summary, errors } = await openChat(browser, state);
    await summary.getByText('1 次工具调用（可能不完整）', { exact: true }).waitFor();
    assert.equal(state.reads, 1);
    await summary.click();
    state.stale = false;
    await page.getByRole('button', { name: '重试读取执行过程' }).click();
    await summary.getByText('3 次工具调用', { exact: true }).waitFor();
    assert.equal(state.reads, 2);
    assert.deepEqual(errors, []);
    await page.close();
  });

  await suite.test('wrapped source fits the drawer without changing the highlighted lines', async () => {
    const excerpt = 'JDK 8：'.repeat(48) + '\n' + 'very_long_token'.repeat(24);
    const content = '\n' + excerpt + '\n';
    const source = {
      documentId: 'source', documentName: 'source.md', startLine: 2, endLine: 3,
      sourceHash: createHash('sha256').update(content).digest('hex'),
    };
    const state = {
      status: 'SUCCEEDED', reads: 0, lists: 0,
      document: { documentId: source.documentId, filename: source.documentName, content: '\uFEFF' + content.replaceAll('\n', '\r\n') },
      answer: { ...answer, metadata: { ...answer.metadata, citations: [{ label: 1, source, excerpt }] } },
    };
    const { page, errors } = await openChat(browser, state);
    await page.locator('section[aria-label="回答来源"] button[aria-expanded]').click();
    await page.getByRole('button', { name: '打开来源 1：source.md' }).click();
    const pre = page.locator('pre[aria-label="Markdown 源码"]');
    const mark = pre.locator('mark');
    const toggle = page.getByRole('button', { name: '自动换行' });
    await mark.waitFor();
    for (const width of [1366, 390, 320, 412]) {
      await page.setViewportSize({ width, height: 844 });
      await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      assert.equal(await toggle.getAttribute('aria-pressed'), 'true');
      assert.equal(await pre.evaluate(node => node.scrollWidth - node.clientWidth), 0, String(width));
      assert.equal(await mark.textContent(), excerpt);
    }
    await toggle.click();
    assert.ok(await pre.evaluate(node => { node.scrollLeft = 60; return node.scrollLeft > 0; }));
    await toggle.click();
    assert.equal(await pre.evaluate(node => node.scrollLeft), 0);
    assert.equal(await pre.textContent(), content);
    assert.equal(await mark.textContent(), excerpt);
    assert.deepEqual(errors, []);
    await page.close();
  });

  await suite.test('detail failure does not lock the composer; retry only refreshes this timeline', async () => {
    const state = { status: 'RUNNING', reads: 0, lists: 0, fail: true };
    const { page, summary, emit, errors } = await openChat(browser, state);
    await page.getByRole('button', { name: '停止本次回答' }).waitFor();
    state.status = 'SUCCEEDED';
    await emit('AI_DONE');
    const fallback = summary.getByText('1 次工具调用（可能不完整）', { exact: true });
    await fallback.waitFor();
    assert.match(await fallback.getAttribute('title'), /可能不完整/);
    await page.getByLabel('问题输入框').fill('下一条草稿');
    assert.equal(await page.getByRole('button', { name: '发送', exact: true }).isEnabled(), true);
    await summary.click();
    const lists = state.lists;
    assert.equal(state.reads, 1);
    state.fail = false;
    await page.getByRole('button', { name: '重试读取执行过程' }).click();
    await summary.getByText('3 次工具调用', { exact: true }).waitFor();
    assert.equal(await fallback.count(), 0);
    assert.equal(state.reads, 2);
    assert.equal(state.lists, lists);
    assert.equal(await page.getByLabel('问题输入框').inputValue(), '下一条草稿');
    assert.deepEqual(errors, []);
    await page.close();
  });
});
