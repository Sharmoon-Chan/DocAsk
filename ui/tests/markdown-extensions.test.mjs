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
    'Normal **strong** and *italic*', '** leading**', '__trailing __', '***nested***',
    'snake__case__name', '**outer **inner** end**', '**尾部 *斜体***']) {
    assert.equal(parser.parse(source), standard.parse(source), source);
  }
});

test('shared Markdown configuration keeps raw HTML escaped', () => {
  assert.equal(parser.parseInline('<span>text</span>'), '&lt;span&gt;text&lt;/span&gt;');
});

test('code delimiters inside emphasis cannot consume the closing marker', () => {
  for (const marker of ['**', '__']) {
    const expression = `a${marker}b`;
    assert.equal(parser.parseInline(`${marker}行内 \`${expression}\` 公式${marker}`),
      `<strong>行内 <code>${expression}</code> 公式</strong>`);
    assert.equal(parser.parseInline(`先看 ${marker}行内 \`\`${expression} \` c\`\`。${marker}JDK`),
      `先看 <strong>行内 <code>${expression} \` c</code>。</strong>JDK`);
  }
});

test('the closing marker skips link destinations and escaped punctuation', () => {
  assert.equal(parser.parseInline('**参考 [文档](https://example.org/a**b) 说明。**JDK'),
    '<strong>参考 <a href="https://example.org/a**b">文档</a> 说明。</strong>JDK');
  assert.equal(parser.parseInline('**转义 \\*\\*。**JDK'), '<strong>转义 **。</strong>JDK');
});
