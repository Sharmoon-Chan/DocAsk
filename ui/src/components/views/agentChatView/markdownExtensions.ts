import type { XMarkdownProps } from "@ant-design/x-markdown";
import type { TokenizerObject } from "marked";

// 中文句号后紧接英文字母时（如 **结论：不一定。**JDK），CommonMark 不识别闭符。
// 只接管独立的双符号，内部的斜体、行内代码等仍交给 marked 解析。
const cjkStrong: TokenizerObject = {
  emStrong(source, maskedSource, previous = "") {
    const marker = /^(?:\*\*|__)(?=\S)/.exec(source)?.[0];
    if (!marker || source[2] === marker[0]) return false;
    if (marker === "__" && /[a-z0-9]/i.test(previous)) return false;

    const masked = maskedSource.slice(-source.length);
    const delimiters = /`+|\*\*|__/g;
    delimiters.lastIndex = 2;
    let match;
    while ((match = delimiters.exec(source))) {
      const index = match.index;
      if (match[0].startsWith("`")) {
        const code = this.codespan(source.slice(index));
        if (code) delimiters.lastIndex = index + code.raw.length;
        continue;
      }
      if (match[0] !== marker || !masked.startsWith(marker, index)) continue;
      if (/\s/.test(source[index - 1]) || source[index - 1] === marker[0] || source[index + 2] === marker[0]) return false;
      const text = source.slice(2, index);
      return { type: "strong", raw: source.slice(0, index + 2), text, tokens: this.lexer.inlineTokens(text) };
    }
    return false;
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
  tokenizer: cjkStrong,
  renderer: {
    html: ({ text }) => escapeHtml(text),
  },
};
