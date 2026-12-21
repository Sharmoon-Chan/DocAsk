import assert from 'node:assert/strict';
import test from 'node:test';
import { describeIngestionStatus, ingestionProgressText } from '../src/types/ingestion.ts';

test('a successful job uses the active document count, including a rollback to zero', () => {
  const success = { indexStatus: 'SUCCEEDED' };
  assert.equal(ingestionProgressText({ ...success, chunksTotal: 23 }), '已完成 23 / 23 个片段');
  assert.equal(ingestionProgressText({ ...success, chunksTotal: null }), '已完成');
  assert.equal(describeIngestionStatus('SUCCEEDED', 23).label, '可检索');
  assert.equal(describeIngestionStatus('SUCCEEDED', 0).label, '未索引');
  assert.equal(ingestionProgressText({ ...success, chunksTotal: 0 }), '当前索引中没有本篇片段');
});

test('pending and failed jobs keep their own stage, progress and error', () => {
  assert.equal(ingestionProgressText({ indexStatus: 'QUEUED', chunksTotal: null }), '等待处理');
  assert.equal(ingestionProgressText({ indexStatus: 'RUNNING', chunksDone: 2, chunksTotal: 7 }),
    '正在索引 · 已完成 2 / 7 个片段');
  assert.equal(ingestionProgressText({ indexStatus: 'FAILED', indexErrorMessage: '文件已变更' }), '文件已变更');
  assert.equal(describeIngestionStatus(null), null);
});
