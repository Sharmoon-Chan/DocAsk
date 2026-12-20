import assert from 'node:assert/strict';
import test from 'node:test';
import { Marked } from 'marked';
import { MARKDOWN_CONFIG } from '../src/components/views/agentChatView/markdownExtensions.ts';

const parser = new Marked(MARKDOWN_CONFIG);

test('strong emphasis can close between Chinese punctuation and Latin text', () => {
  for (const marker of ['**', '__']) {
    assert.equal(parser.parseInline(`${marker}结论：不一定。${marker}JDK 8 中…`),
      '<strong>结论：不一定。</strong>JDK 8 中…');
  }
});

test('emphasis preserves nested markup, code, whitespace boundaries and ordinary English', () => {
  const standard = new Marked();
  for (const source of ['**a *b* c**', '`**结论。**JDK`', '```txt\n**literal**\n```',
    'Normal **strong** and *italic*', '** leading**', '__trailing __', '***nested***']) {
    assert.equal(parser.parse(source), standard.parse(source), source);
  }
});

test('shared Markdown configuration keeps raw HTML escaped', () => {
  assert.equal(parser.parseInline('<span>text</span>'), '&lt;span&gt;text&lt;/span&gt;');
});
