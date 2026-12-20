import type { XMarkdownProps } from "@ant-design/x-markdown";
import type { TokenizerExtension } from "marked";

// 中文句号后紧接英文字母时（如 **结论：不一定。**JDK），CommonMark 不识别闭符。
// 只接管独立的双符号，内部的斜体、行内代码等仍交给 marked 解析。
const cjkStrong: TokenizerExtension = {
  name: "cjkStrong",
  level: "inline",
  start(source) {
    const index = source.search(/\*\*|__/);
    return index < 0 ? undefined : index;
  },
  tokenizer(source) {
    const match = /^(\*\*|__)(?=\S)([\s\S]+?)(?<=\S)\1/.exec(source);
    if (!match) return;
    const [raw, marker, text] = match;
    const symbol = marker[0];
    if (text.startsWith(symbol) || text.endsWith(symbol) || source[raw.length] === symbol) return;
    return { type: "strong", raw, text, tokens: this.lexer.inlineTokens(text) };
  },
};

function escapeHtml(text: string): string {
  return text.replace(/[&<>"']/g, (character) => ({
    "&": "&amp;",
    "<": "&lt;",
    ">": "&gt;",
    '"': "&quot;",
    "'": "&#39;",
  })[character]!);
}

export const MARKDOWN_CONFIG: XMarkdownProps["config"] = {
  gfm: true,
  extensions: [cjkStrong],
  renderer: {
    html: ({ text }) => escapeHtml(text),
  },
};
