import assert from 'node:assert/strict';
import test from 'node:test';
import { createSessionRunReader, isTerminalRunStatus, sessionRun } from '../src/components/views/agentChatView/runState.ts';

const earlier = { runId: 'earlier', status: 'SUCCEEDED', interrupted: false };
const running = { runId: 'current', status: 'RUNNING', interrupted: false };

test('reconnecting restores only a queued or running session, not an earlier terminal run', () => {
  for (const status of ['RUNNING', 'QUEUED']) {
    const active = { ...running, status };
    assert.equal(sessionRun([earlier, active], null), active);
    assert.equal(isTerminalRunStatus(status), false);
  }
  assert.equal(sessionRun([earlier, { ...running, interrupted: true }], null), undefined);
});

test('an early completion notification cannot finish the wrong or still-running turn', () => {
  assert.equal(sessionRun([earlier], running.runId), undefined);
  assert.equal(sessionRun([earlier, running], 'unrelated'), undefined);
  assert.equal(sessionRun([earlier, running], running.runId), running);
  assert.equal(isTerminalRunStatus(undefined), false);
  assert.equal(isTerminalRunStatus('UNKNOWN'), false);
});

test('all terminal summaries identify the active turn without needing an event timeline', () => {
  for (const status of ['SUCCEEDED', 'FAILED', 'INTERRUPTED', 'CANCELLED']) {
    const terminal = { ...running, status };
    assert.equal(sessionRun([earlier, terminal], running.runId), terminal);
    assert.equal(isTerminalRunStatus(status), true);
    assert.equal(sessionRun([earlier, terminal], null), undefined);
  }
});

function pendingReads() {
  const requests = [];
  const reader = createSessionRunReader(() => {
    const request = Promise.withResolvers();
    requests.push(request);
    return request.promise;
  });
  return { reader, requests };
}

test('a slow poll is not duplicated, and completion supersedes a stale running response', async () => {
  const { reader, requests } = pendingReads();
  const poll = reader.read();
  assert.equal(await reader.read(), undefined);
  assert.equal(requests.length, 1);
  const completion = reader.read(true);
  const terminal = { ...running, status: 'SUCCEEDED' };
  requests[1].resolve({ runs: [terminal] });
  assert.deepEqual(await completion, { runs: [terminal] });
  requests[0].resolve({ runs: [running] });
  assert.equal(await poll, undefined);
});

test('an old error cannot supersede a newer read, and a list error is not an empty list', async () => {
  const { reader, requests } = pendingReads();
  const previous = reader.read();
  const current = reader.read(true);
  requests[0].reject(new Error('stale'));
  assert.equal(await previous, undefined);
  assert.equal(await reader.read(), undefined);
  requests[1].reject(new Error('暂时无法读取执行记录'));
  assert.deepEqual(await current, { error: '暂时无法读取执行记录' });
  const retry = reader.read();
  requests[2].resolve({ runs: [] });
  assert.deepEqual(await retry, { runs: [] });
});

test('switching sessions or submitting a question discards pending results', async () => {
  const { reader, requests } = pendingReads();
  const previous = reader.read();
  reader.invalidate();
  const next = reader.read();
  requests[0].resolve({ runs: [earlier] });
  requests[1].resolve({ runs: [running] });
  assert.equal(await previous, undefined);
  assert.deepEqual(await next, { runs: [running] });
});
