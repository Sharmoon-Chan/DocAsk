package com.kama.jchatmind.agent;

/** A malformed provider answer must not become a successful user message. */
public final class InvalidAnswerFormatException extends RuntimeException {
    /** Controlled diagnostics only: never put model text, source bodies or provider errors in run events. */
    enum Reason {
        INVALID_DELIVERY("请按sourceAnswer协议修正正式答复。"),
        INVALID_JSON("工具参数必须是合法JSON对象，不要拼接额外正文。"),
        UNKNOWN_FIELD("知识交付只使用answer、sources、coverage或insufficient；非知识交互只传notice。删除其他字段。"),
        INVALID_COVERAGE("coverage只能是full或partial；不需要时省略，不要传null。"),
        INVALID_INSUFFICIENT("insufficient只能是布尔值；不足时仅传true并省略其他字段。"),
        INVALID_NOTICE("非知识交互只传notice:clarify、out_of_scope或unsupported_action，省略其他所有字段；知识问题仍按证据回答。"),
        MIXED_INSUFFICIENT("insufficient:true不能同时包含answer、sources或coverage。"),
        EMPTY_ANSWER("正常交付必须有1到12000字符的answer，并在陈述后绑定来源。"),
        INVALID_SOURCES("sources必须有一到三项，每项只有字符串citationId和evidenceQuote。"),
        UNKNOWN_SOURCE("所选citationId必须来自本轮合法检索结果，不能自编或借用旧轮ID。"),
        SOURCE_UNAUTHORIZED("所选来源已经不在获准范围内，不可继续使用。"),
        QUOTE_MISMATCH("evidenceQuote必须是对应命中片段里的连续原文，不改写、不拼接。"),
        RAW_CITATION("不要自行写[1]等数字引用；在对应陈述后写{{cite:完整citationId}}。"),
        MISSING_CITATION("answer必须至少包含一个{{cite:完整citationId}}，绑定所选来源。"),
        INVALID_CITATION("引用标记格式必须为{{cite:完整citationId}}，且ID必须在sources中。"),
        UNSELECTED_CITATION("正文引用了未选入sources的检索片段。请仅依据本次提供的已选原文重新回答。"),
        HIDDEN_CITATION("引用标记应放在可见正文或表格单元格内，不放在代码、链接或转义文本中。"),
        INVALID_TOOL_BATCH("先完成检索，再单独调用一次sourceAnswer；不要混用结束工具或其他工具。"),
        RETRIEVAL_REQUIRED("资料不足信号需要先实际完成本轮检索。"),
        MISSING_DELIVERY("通过sourceAnswer交付，不要仅写content。知识答案使用answer与sources；无关或含糊请求只传notice，固定提示不需检索。"),
        MISSING_SCOPE("跨资源保证缺少作用范围证据；补充关系检索，或只回答有依据的部分并标partial。");

        private final String repairHint;
        Reason(String repairHint) { this.repairHint = repairHint; }
        String repairHint() { return repairHint; }
    }

    private final Reason reason;

    public InvalidAnswerFormatException() {
        this("Model answer contains an invalid tool parameter boundary");
    }

    InvalidAnswerFormatException(String message) {
        super(message);
        this.reason = switch (message) {
            case "Model answer references a source that could not be verified",
                 "Every requested citation must be verified" -> Reason.UNKNOWN_SOURCE;
            case "Model answer quotes text that is not in the retrieved source" -> Reason.QUOTE_MISMATCH;
            case "Evidence answer must choose sources or insufficient, not both" -> Reason.MIXED_INSUFFICIENT;
            case "Evidence answer must select at least one retrieved source",
                 "Evidence answer may select at most three sources" -> Reason.INVALID_SOURCES;
            case "Evidence answer requires a current authorized source registry",
                 "Every source must remain authorized" -> Reason.SOURCE_UNAUTHORIZED;
            case "Full cross-resource delivery needs selected original scope evidence; retrieve it or use partial coverage" -> Reason.MISSING_SCOPE;
            case "Only distinct, registered tool calls are allowed",
                 "Source-only runs cannot execute other tools",
                 "Retrieve or execute first; deliver an answer in a separate round" -> Reason.INVALID_TOOL_BATCH;
            default -> Reason.INVALID_DELIVERY;
        };
    }

    InvalidAnswerFormatException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    Reason reason() { return reason; }
}
